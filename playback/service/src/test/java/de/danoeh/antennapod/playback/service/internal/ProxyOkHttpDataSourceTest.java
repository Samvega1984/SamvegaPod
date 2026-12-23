package de.danoeh.antennapod.playback.service.internal;

import android.net.Uri;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.datasource.TransferListener;
import de.danoeh.antennapod.model.download.ProxyConfig;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(RobolectricTestRunner.class)
@OptIn(markerClass = UnstableApi.class)
public class ProxyOkHttpDataSourceTest {

    @Test
    public void isProxyEnabledReflectsConfig() {
        assertFalse(ExoPlayerUtils.isProxyEnabled(null));
        assertFalse(ExoPlayerUtils.isProxyEnabled(new ProxyConfig(Proxy.Type.DIRECT, "127.0.0.1", 8080, null, null)));
        assertFalse(ExoPlayerUtils.isProxyEnabled(new ProxyConfig(Proxy.Type.HTTP, "", 8080, null, null)));
        assertTrue(ExoPlayerUtils.isProxyEnabled(new ProxyConfig(Proxy.Type.HTTP, "127.0.0.1", 8080, null, null)));
        assertTrue(ExoPlayerUtils.isProxyEnabled(new ProxyConfig(Proxy.Type.SOCKS, "127.0.0.1", 1080, null, null)));
    }

    @Test
    public void routesRequestThroughHttpProxyWithHeadersAndReadsPartialBody() throws Exception {
        AtomicReference<String> requestLine = new AtomicReference<>();
        Map<String, String> receivedHeaders = Collections.synchronizedMap(new HashMap<>());
        String payload = "hello-proxy";

        try (ServerSocket serverSocket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            int port = serverSocket.getLocalPort();
            Thread serverThread = new Thread(() -> {
                try (Socket client = serverSocket.accept()) {
                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII));
                    requestLine.set(reader.readLine());
                    String line;
                    while ((line = reader.readLine()) != null && !line.isEmpty()) {
                        int colon = line.indexOf(':');
                        if (colon > 0) {
                            receivedHeaders.put(
                                    line.substring(0, colon).trim().toLowerCase(Locale.ROOT),
                                    line.substring(colon + 1).trim());
                        }
                    }
                    byte[] body = payload.getBytes(StandardCharsets.UTF_8);
                    String response = "HTTP/1.1 206 Partial Content\r\n"
                            + "Content-Length: " + body.length + "\r\n"
                            + "Content-Range: bytes 10-20/100\r\n"
                            + "ETag: \"abc\"\r\n"
                            + "Connection: close\r\n\r\n";
                    OutputStream out = client.getOutputStream();
                    out.write(response.getBytes(StandardCharsets.US_ASCII));
                    out.write(body);
                    out.flush();
                } catch (Exception ignored) {
                    return;
                }
            });
            serverThread.start();

            OkHttpClient client = new OkHttpClient.Builder()
                    .proxy(new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", port)))
                    .protocols(Collections.singletonList(Protocol.HTTP_1_1))
                    .build();

            ProxyOkHttpDataSource dataSource = new ProxyOkHttpDataSource.Factory(client)
                    .setUserAgent("SamvegaPod-Test/1.0")
                    .setDefaultRequestProperties(Collections.singletonMap("Authorization", "Bearer token"))
                    .createDataSource();

            DataSpec dataSpec = new DataSpec.Builder()
                    .setUri(Uri.parse("http://example.test/audio.mp3"))
                    .setPosition(10)
                    .setLength(11)
                    .setHttpRequestHeaders(Collections.singletonMap("If-Range", "\"abc\""))
                    .build();

            long openedLength = dataSource.open(dataSpec);
            byte[] buffer = new byte[32];
            int totalRead = 0;
            int read;
            while ((read = dataSource.read(buffer, totalRead, buffer.length - totalRead)) != C.RESULT_END_OF_INPUT) {
                totalRead += read;
            }
            assertEquals(11L, openedLength);
            assertEquals(206, dataSource.getResponseCode());
            assertEquals("http://example.test/audio.mp3", dataSource.getUri().toString());
            assertEquals("\"abc\"", dataSource.getResponseHeaders().get("ETag").get(0));
            assertEquals(payload, new String(buffer, 0, totalRead, StandardCharsets.UTF_8));
            dataSource.close();

            serverThread.join(5000);
        }

        assertEquals("GET http://example.test/audio.mp3 HTTP/1.1", requestLine.get());
        assertEquals("bytes=10-20", receivedHeaders.get("range"));
        assertEquals("\"abc\"", receivedHeaders.get("if-range"));
        assertEquals("SamvegaPod-Test/1.0", receivedHeaders.get("user-agent"));
        assertEquals("Bearer token", receivedHeaders.get("authorization"));
    }

    @Test
    public void endsTransferWhenSkipFullyFailsOnShort200Response() throws Exception {
        byte[] body = "short".getBytes(StandardCharsets.UTF_8);
        AtomicBoolean transferStarted = new AtomicBoolean(false);
        AtomicBoolean transferEnded = new AtomicBoolean(false);

        try (ServerSocket serverSocket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            int port = serverSocket.getLocalPort();
            Thread serverThread = new Thread(() -> {
                try (Socket client = serverSocket.accept()) {
                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII));
                    String line;
                    while ((line = reader.readLine()) != null && !line.isEmpty()) {
                        continue;
                    }
                    String response = "HTTP/1.1 200 OK\r\n"
                            + "Content-Length: " + body.length + "\r\n"
                            + "Connection: close\r\n\r\n";
                    OutputStream out = client.getOutputStream();
                    out.write(response.getBytes(StandardCharsets.US_ASCII));
                    out.write(body);
                    out.flush();
                } catch (Exception ignored) {
                    return;
                }
            });
            serverThread.start();

            OkHttpClient client = new OkHttpClient.Builder()
                    .proxy(new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", port)))
                    .protocols(Collections.singletonList(Protocol.HTTP_1_1))
                    .build();

            ProxyOkHttpDataSource dataSource = new ProxyOkHttpDataSource.Factory(client).createDataSource();
            dataSource.addTransferListener(new TransferListener() {
                @Override
                public void onTransferInitializing(DataSource source, DataSpec dataSpec, boolean isNetwork) {
                }

                @Override
                public void onTransferStart(DataSource source, DataSpec dataSpec, boolean isNetwork) {
                    transferStarted.set(true);
                }

                @Override
                public void onBytesTransferred(DataSource source, DataSpec dataSpec, boolean isNetwork,
                                               int bytesTransferred) {
                }

                @Override
                public void onTransferEnd(DataSource source, DataSpec dataSpec, boolean isNetwork) {
                    transferEnded.set(true);
                }
            });

            DataSpec dataSpec = new DataSpec.Builder()
                    .setUri(Uri.parse("http://example.test/audio.mp3"))
                    .setPosition(100)
                    .build();

            try {
                dataSource.open(dataSpec);
                fail("Expected HttpDataSourceException");
            } catch (HttpDataSource.HttpDataSourceException expected) {
                assertTrue(transferStarted.get());
                assertTrue(transferEnded.get());
            }

            serverThread.join(5000);
        }
    }
}
