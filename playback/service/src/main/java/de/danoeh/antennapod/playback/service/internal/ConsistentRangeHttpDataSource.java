package de.danoeh.antennapod.playback.service.internal;

import android.net.Uri;
import android.text.TextUtils;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.datasource.HttpUtil;
import androidx.media3.datasource.TransferListener;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@OptIn(markerClass = UnstableApi.class)
public class ConsistentRangeHttpDataSource implements HttpDataSource {
    private static final String HEADER_ETAG = "ETag";
    private static final String HEADER_LAST_MODIFIED = "Last-Modified";
    private static final String HEADER_CONTENT_RANGE = "Content-Range";
    private static final String HEADER_CONTENT_LENGTH = "Content-Length";
    private static final String HEADER_IF_RANGE = "If-Range";

    private final HttpDataSource upstream;
    private final ConcurrentHashMap<String, String> redirectCache;
    private final ConcurrentHashMap<String, StreamVersion> versionCache;
    @Nullable
    private final CacheEvictor cacheEvictor;

    public interface CacheEvictor {
        void evict(String cacheKey);
    }

    public static final class StreamVersion {
        @Nullable
        public final String etag;
        @Nullable
        public final String lastModified;
        public final long totalLength;

        public StreamVersion(@Nullable String etag, @Nullable String lastModified, long totalLength) {
            this.etag = etag;
            this.lastModified = lastModified;
            this.totalLength = totalLength;
        }

        @Nullable
        public String getIfRangeValue() {
            if (!TextUtils.isEmpty(etag) && !isWeakEtag(etag)) {
                return etag;
            }
            if (!TextUtils.isEmpty(lastModified)) {
                return lastModified;
            }
            return null;
        }

        public boolean matches(@Nullable String newEtag, @Nullable String newLastModified, long newTotalLength) {
            if (!TextUtils.isEmpty(etag) && !TextUtils.isEmpty(newEtag) && !etag.equals(newEtag)) {
                return false;
            }
            if (totalLength != C.LENGTH_UNSET
                    && newTotalLength != C.LENGTH_UNSET
                    && totalLength != newTotalLength) {
                return false;
            }
            if (TextUtils.isEmpty(etag)
                    && TextUtils.isEmpty(newEtag)
                    && !TextUtils.isEmpty(lastModified)
                    && !TextUtils.isEmpty(newLastModified)
                    && !lastModified.equals(newLastModified)) {
                return false;
            }
            return true;
        }

        public StreamVersion merge(@Nullable String newEtag, @Nullable String newLastModified, long newTotalLength) {
            String mergedEtag = !TextUtils.isEmpty(etag) ? etag : newEtag;
            String mergedLastModified = !TextUtils.isEmpty(lastModified) ? lastModified : newLastModified;
            long mergedTotalLength = totalLength != C.LENGTH_UNSET ? totalLength : newTotalLength;
            return new StreamVersion(mergedEtag, mergedLastModified, mergedTotalLength);
        }

        private static boolean isWeakEtag(String value) {
            return value.startsWith("W/") || value.startsWith("w/");
        }
    }

    public ConsistentRangeHttpDataSource(
            @NonNull HttpDataSource upstream,
            @NonNull ConcurrentHashMap<String, String> redirectCache,
            @NonNull ConcurrentHashMap<String, StreamVersion> versionCache,
            @Nullable CacheEvictor cacheEvictor) {
        this.upstream = upstream;
        this.redirectCache = redirectCache;
        this.versionCache = versionCache;
        this.cacheEvictor = cacheEvictor;
    }

    @Override
    public void addTransferListener(@NonNull TransferListener transferListener) {
        upstream.addTransferListener(transferListener);
    }

    @Override
    public long open(@NonNull DataSpec dataSpec) throws HttpDataSourceException {
        String originalUrl = dataSpec.uri.toString();
        String cacheKey = dataSpec.key != null ? dataSpec.key : originalUrl;
        String pinnedUrl = originalUrl.startsWith("http") ? redirectCache.get(cacheKey) : null;
        StreamVersion expectedVersion = versionCache.get(cacheKey);
        String ifRangeValue = dataSpec.position > 0 && expectedVersion != null
                ? expectedVersion.getIfRangeValue()
                : null;

        DataSpec requestSpec = buildRequestSpec(dataSpec, pinnedUrl, ifRangeValue);
        long result;
        try {
            result = upstream.open(requestSpec);
        } catch (InvalidResponseCodeException e) {
            if (pinnedUrl != null && isExpiredRedirectCode(e.responseCode)) {
                redirectCache.remove(cacheKey);
                closeQuietly();
                requestSpec = buildRequestSpec(dataSpec, null, ifRangeValue);
                result = upstream.open(requestSpec);
            } else {
                throw e;
            }
        }

        updatePinAndVersion(cacheKey, requestSpec, expectedVersion);
        return result;
    }

    @Override
    public int read(@NonNull byte[] buffer, int offset, int length) throws HttpDataSourceException {
        return upstream.read(buffer, offset, length);
    }

    @Override
    @Nullable
    public Uri getUri() {
        return upstream.getUri();
    }

    @Override
    @NonNull
    public Map<String, List<String>> getResponseHeaders() {
        return upstream.getResponseHeaders();
    }

    @Override
    public int getResponseCode() {
        return upstream.getResponseCode();
    }

    @Override
    public void setRequestProperty(@NonNull String name, @NonNull String value) {
        upstream.setRequestProperty(name, value);
    }

    @Override
    public void clearRequestProperty(@NonNull String name) {
        upstream.clearRequestProperty(name);
    }

    @Override
    public void clearAllRequestProperties() {
        upstream.clearAllRequestProperties();
    }

    @Override
    public void close() throws HttpDataSourceException {
        upstream.close();
    }

    private DataSpec buildRequestSpec(DataSpec dataSpec, @Nullable String targetUrl, @Nullable String ifRangeValue) {
        DataSpec.Builder builder = dataSpec.buildUpon();
        if (targetUrl != null && !targetUrl.equals(dataSpec.uri.toString())) {
            builder.setUri(Uri.parse(targetUrl));
        }
        if (ifRangeValue != null && !hasHeaderIgnoreCase(dataSpec.httpRequestHeaders, HEADER_IF_RANGE)) {
            Map<String, String> headers = new HashMap<>(dataSpec.httpRequestHeaders);
            headers.put(HEADER_IF_RANGE, ifRangeValue);
            builder.setHttpRequestHeaders(headers);
        }
        return builder.build();
    }

    private void updatePinAndVersion(
            String cacheKey, DataSpec requestSpec, @Nullable StreamVersion expectedVersion) {
        Uri resolvedUri = upstream.getUri();
        if (resolvedUri != null) {
            String resolvedUrl = resolvedUri.toString();
            if (resolvedUrl.startsWith("http")) {
                redirectCache.put(cacheKey, resolvedUrl);
            }
        }

        int responseCode = upstream.getResponseCode();
        Map<String, List<String>> headers = upstream.getResponseHeaders();
        String etag = getHeaderIgnoreCase(headers, HEADER_ETAG);
        String lastModified = getHeaderIgnoreCase(headers, HEADER_LAST_MODIFIED);
        long totalLength = extractTotalLength(headers, responseCode, requestSpec.position);

        boolean mismatch = expectedVersion != null && !expectedVersion.matches(etag, lastModified, totalLength);
        boolean ifRangeFallback = requestSpec.position > 0
                && responseCode == 200
                && expectedVersion != null
                && expectedVersion.getIfRangeValue() != null;

        if (mismatch || ifRangeFallback) {
            if (cacheEvictor != null) {
                cacheEvictor.evict(cacheKey);
            }
            versionCache.put(cacheKey, new StreamVersion(etag, lastModified, totalLength));
        } else if (expectedVersion == null) {
            if (!TextUtils.isEmpty(etag) || !TextUtils.isEmpty(lastModified) || totalLength != C.LENGTH_UNSET) {
                versionCache.put(cacheKey, new StreamVersion(etag, lastModified, totalLength));
            }
        } else {
            versionCache.put(cacheKey, expectedVersion.merge(etag, lastModified, totalLength));
        }
    }

    private static long extractTotalLength(Map<String, List<String>> headers, int responseCode, long requestPosition) {
        String contentRange = getHeaderIgnoreCase(headers, HEADER_CONTENT_RANGE);
        if (!TextUtils.isEmpty(contentRange)) {
            long documentSize = HttpUtil.getDocumentSize(contentRange);
            if (documentSize != C.LENGTH_UNSET) {
                return documentSize;
            }
        }
        if (responseCode == 200 && requestPosition == 0) {
            String contentLength = getHeaderIgnoreCase(headers, HEADER_CONTENT_LENGTH);
            if (!TextUtils.isEmpty(contentLength)) {
                try {
                    return Long.parseLong(contentLength.trim());
                } catch (NumberFormatException e) {
                    return C.LENGTH_UNSET;
                }
            }
        }
        return C.LENGTH_UNSET;
    }

    private static boolean isExpiredRedirectCode(int responseCode) {
        return responseCode == 403 || responseCode == 404 || responseCode == 410;
    }

    private static boolean hasHeaderIgnoreCase(Map<String, String> headers, String targetName) {
        for (String name : headers.keySet()) {
            if (targetName.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static String getHeaderIgnoreCase(Map<String, List<String>> headers, String targetName) {
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (targetName.equalsIgnoreCase(entry.getKey())) {
                List<String> values = entry.getValue();
                if (values != null && !values.isEmpty()) {
                    return values.get(0);
                }
            }
        }
        return null;
    }

    private void closeQuietly() {
        try {
            upstream.close();
        } catch (IOException ignored) {
            return;
        }
    }

    public static final class Factory implements HttpDataSource.Factory {
        private final HttpDataSource.Factory upstreamFactory;
        private final ConcurrentHashMap<String, String> redirectCache;
        private final ConcurrentHashMap<String, StreamVersion> versionCache;
        @Nullable
        private final CacheEvictor cacheEvictor;

        public Factory(
                @NonNull HttpDataSource.Factory upstreamFactory,
                @NonNull ConcurrentHashMap<String, String> redirectCache,
                @NonNull ConcurrentHashMap<String, StreamVersion> versionCache,
                @Nullable CacheEvictor cacheEvictor) {
            this.upstreamFactory = upstreamFactory;
            this.redirectCache = redirectCache;
            this.versionCache = versionCache;
            this.cacheEvictor = cacheEvictor;
        }

        @NonNull
        @Override
        public Factory setDefaultRequestProperties(@NonNull Map<String, String> defaultRequestProperties) {
            upstreamFactory.setDefaultRequestProperties(defaultRequestProperties);
            return this;
        }

        @NonNull
        @Override
        public ConsistentRangeHttpDataSource createDataSource() {
            return new ConsistentRangeHttpDataSource(
                    upstreamFactory.createDataSource(), redirectCache, versionCache, cacheEvictor);
        }
    }
}
