package de.danoeh.antennapod.playback.service.internal;

import android.net.Uri;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.BaseDataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.datasource.HttpUtil;
import okhttp3.Call;
import okhttp3.Headers;
import okhttp3.HttpUrl;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@OptIn(markerClass = UnstableApi.class)
public class ProxyOkHttpDataSource extends BaseDataSource implements HttpDataSource {
    private static final int SKIP_BUFFER_SIZE = 4096;
    private static final byte[] EMPTY_BYTES = new byte[0];

    private final Call.Factory callFactory;
    @Nullable
    private final String userAgent;
    @Nullable
    private final RequestProperties defaultRequestProperties;
    private final RequestProperties requestProperties;

    @Nullable
    private DataSpec dataSpec;
    @Nullable
    private Response response;
    @Nullable
    private InputStream responseByteStream;
    private boolean opened;
    private long bytesToRead;
    private long bytesRead;

    public ProxyOkHttpDataSource(
            @NonNull Call.Factory callFactory,
            @Nullable String userAgent,
            @Nullable RequestProperties defaultRequestProperties) {
        super(true);
        this.callFactory = callFactory;
        this.userAgent = userAgent;
        this.defaultRequestProperties = defaultRequestProperties;
        this.requestProperties = new RequestProperties();
    }

    @Override
    @Nullable
    public Uri getUri() {
        if (response != null) {
            return Uri.parse(response.request().url().toString());
        }
        return dataSpec != null ? dataSpec.uri : null;
    }

    @Override
    public int getResponseCode() {
        return response == null ? -1 : response.code();
    }

    @Override
    @NonNull
    public Map<String, List<String>> getResponseHeaders() {
        return response == null ? Collections.emptyMap() : response.headers().toMultimap();
    }

    @Override
    public void setRequestProperty(@NonNull String name, @NonNull String value) {
        requestProperties.set(name, value);
    }

    @Override
    public void clearRequestProperty(@NonNull String name) {
        requestProperties.remove(name);
    }

    @Override
    public void clearAllRequestProperties() {
        requestProperties.clear();
    }

    @Override
    public long open(@NonNull DataSpec dataSpec) throws HttpDataSourceException {
        this.dataSpec = dataSpec;
        this.bytesRead = 0;
        this.bytesToRead = 0;
        transferInitializing(dataSpec);

        Request request = makeRequest(dataSpec);
        Response response;
        try {
            response = callFactory.newCall(request).execute();
        } catch (IOException e) {
            throw HttpDataSourceException.createForIOException(
                    e, dataSpec, HttpDataSourceException.TYPE_OPEN);
        }
        this.response = response;
        int responseCode = response.code();
        Headers responseHeaders = response.headers();
        ResponseBody responseBody = response.body();
        this.responseByteStream = responseBody.byteStream();
        long contentLength = responseBody.contentLength();

        if (!response.isSuccessful()) {
            if (responseCode == 416) {
                long documentSize = HttpUtil.getDocumentSize(responseHeaders.get("Content-Range"));
                if (dataSpec.position == documentSize) {
                    closeConnectionQuietly();
                    opened = true;
                    transferStarted(dataSpec);
                    return dataSpec.length != C.LENGTH_UNSET ? dataSpec.length : 0;
                }
            }
            byte[] errorResponseBody = readErrorBody(responseByteStream);
            String responseMessage = response.message();
            Map<String, List<String>> headerFields = responseHeaders.toMultimap();
            closeConnectionQuietly();
            IOException cause = responseCode == 416
                    ? new IOException("Read position out of range")
                    : null;
            throw new InvalidResponseCodeException(
                    responseCode, responseMessage, cause, headerFields, dataSpec, errorResponseBody);
        }

        long bytesToSkip = responseCode == 200 && dataSpec.position != 0 ? dataSpec.position : 0;
        if (dataSpec.length != C.LENGTH_UNSET) {
            bytesToRead = dataSpec.length;
        } else {
            bytesToRead = contentLength != C.LENGTH_UNSET ? (contentLength - bytesToSkip) : C.LENGTH_UNSET;
        }

        opened = true;
        transferStarted(dataSpec);

        try {
            skipFully(bytesToSkip, dataSpec);
        } catch (HttpDataSourceException e) {
            opened = false;
            transferEnded();
            closeConnectionQuietly();
            throw e;
        }

        return bytesToRead;
    }

    @Override
    public int read(@NonNull byte[] buffer, int offset, int length) throws HttpDataSourceException {
        if (length == 0) {
            return 0;
        }
        try {
            if (bytesToRead != C.LENGTH_UNSET) {
                long bytesRemaining = bytesToRead - bytesRead;
                if (bytesRemaining == 0) {
                    return C.RESULT_END_OF_INPUT;
                }
                length = (int) Math.min(length, bytesRemaining);
            }
            if (responseByteStream == null) {
                return C.RESULT_END_OF_INPUT;
            }
            int read = responseByteStream.read(buffer, offset, length);
            if (read == -1) {
                return C.RESULT_END_OF_INPUT;
            }
            bytesRead += read;
            bytesTransferred(read);
            return read;
        } catch (IOException e) {
            DataSpec currentSpec = dataSpec;
            if (currentSpec != null) {
                throw HttpDataSourceException.createForIOException(
                        e, currentSpec, HttpDataSourceException.TYPE_READ);
            }
            throw new HttpDataSourceException(
                    e, new DataSpec(Uri.EMPTY), PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                    HttpDataSourceException.TYPE_READ);
        }
    }

    @Override
    public void close() {
        if (opened) {
            opened = false;
            transferEnded();
            closeConnectionQuietly();
        }
    }

    private Request makeRequest(DataSpec dataSpec) throws HttpDataSourceException {
        HttpUrl url = HttpUrl.parse(dataSpec.uri.toString());
        if (url == null) {
            throw new HttpDataSourceException(
                    "Malformed URL",
                    dataSpec,
                    PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK,
                    HttpDataSourceException.TYPE_OPEN);
        }

        Request.Builder builder = new Request.Builder().url(url);
        Map<String, String> headers = new HashMap<>();
        if (defaultRequestProperties != null) {
            headers.putAll(defaultRequestProperties.getSnapshot());
        }
        headers.putAll(requestProperties.getSnapshot());
        headers.putAll(dataSpec.httpRequestHeaders);

        boolean hasUserAgent = false;
        for (Map.Entry<String, String> property : headers.entrySet()) {
            builder.header(property.getKey(), property.getValue());
            if ("User-Agent".equalsIgnoreCase(property.getKey())) {
                hasUserAgent = true;
            }
        }
        if (userAgent != null && !hasUserAgent) {
            builder.header("User-Agent", userAgent);
        }

        String rangeHeader = HttpUtil.buildRangeRequestHeader(dataSpec.position, dataSpec.length);
        if (rangeHeader != null) {
            builder.addHeader("Range", rangeHeader);
        }
        if (!dataSpec.isFlagSet(DataSpec.FLAG_ALLOW_GZIP)) {
            builder.addHeader("Accept-Encoding", "identity");
        }

        RequestBody requestBody = null;
        if (dataSpec.httpBody != null) {
            requestBody = RequestBody.create(dataSpec.httpBody);
        } else if (dataSpec.httpMethod == DataSpec.HTTP_METHOD_POST) {
            requestBody = RequestBody.create(EMPTY_BYTES);
        }
        builder.method(dataSpec.getHttpMethodString(), requestBody);
        return builder.build();
    }

    private void skipFully(long bytesToSkip, DataSpec dataSpec) throws HttpDataSourceException {
        if (bytesToSkip == 0) {
            return;
        }
        InputStream stream = this.responseByteStream;
        if (stream == null) {
            throw new HttpDataSourceException(
                    dataSpec,
                    PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                    HttpDataSourceException.TYPE_OPEN);
        }
        byte[] skipBuffer = new byte[SKIP_BUFFER_SIZE];
        try {
            while (bytesToSkip > 0) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedIOException();
                }
                int readLength = (int) Math.min(bytesToSkip, skipBuffer.length);
                int read = stream.read(skipBuffer, 0, readLength);
                if (read == -1) {
                    throw new HttpDataSourceException(
                            dataSpec,
                            PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                            HttpDataSourceException.TYPE_OPEN);
                }
                bytesToSkip -= read;
                bytesTransferred(read);
            }
        } catch (HttpDataSourceException e) {
            throw e;
        } catch (IOException e) {
            throw HttpDataSourceException.createForIOException(
                    e, dataSpec, HttpDataSourceException.TYPE_OPEN);
        }
    }

    private byte[] readErrorBody(@Nullable InputStream stream) {
        if (stream == null) {
            return EMPTY_BYTES;
        }
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[SKIP_BUFFER_SIZE];
            int read;
            while ((read = stream.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        } catch (IOException e) {
            return EMPTY_BYTES;
        }
    }

    private void closeConnectionQuietly() {
        if (responseByteStream != null) {
            try {
                responseByteStream.close();
            } catch (IOException ignored) {
                responseByteStream = null;
            }
            responseByteStream = null;
        }
        if (response != null) {
            response.close();
            response = null;
        }
    }

    public static final class Factory implements HttpDataSource.Factory {
        private final Call.Factory callFactory;
        private final RequestProperties defaultRequestProperties;
        @Nullable
        private String userAgent;

        public Factory(@NonNull Call.Factory callFactory) {
            this.callFactory = callFactory;
            this.defaultRequestProperties = new RequestProperties();
        }

        @NonNull
        public Factory setUserAgent(@Nullable String userAgent) {
            this.userAgent = userAgent;
            return this;
        }

        @NonNull
        @Override
        public Factory setDefaultRequestProperties(@NonNull Map<String, String> defaultRequestProperties) {
            this.defaultRequestProperties.clearAndSet(defaultRequestProperties);
            return this;
        }

        @NonNull
        @Override
        public ProxyOkHttpDataSource createDataSource() {
            return new ProxyOkHttpDataSource(callFactory, userAgent, defaultRequestProperties);
        }
    }
}
