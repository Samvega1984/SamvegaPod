package de.danoeh.antennapod.net.common;

import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class BasicAuthorizationInterceptorTest {
    private static final String IMAGE_URL = "https://podcast.example.com/images/cover.png";
    private static final String REDIRECT_URL = "https://cdn.other.example.org/cover.png";

    @After
    public void tearDown() {
        BasicAuthorizationInterceptor.setCredentialProvider(null);
    }

    @Test
    public void retriesWithIsoEncodedCredentialsFromProvider() throws IOException {
        String expectedAuth = HttpCredentialEncoder.encode("user", "p\u00e4ss", "ISO-8859-1");
        List<String> authHeaders = new ArrayList<>();
        BasicAuthorizationInterceptor.setCredentialProvider(url -> {
            assertEquals(IMAGE_URL, url);
            return "user:p\u00e4ss";
        });

        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(new BasicAuthorizationInterceptor())
                .addInterceptor(chain -> {
                    Request req = chain.request();
                    String auth = req.header("Authorization");
                    authHeaders.add(auth);
                    int code = expectedAuth.equals(auth)
                            ? HttpURLConnection.HTTP_OK
                            : HttpURLConnection.HTTP_UNAUTHORIZED;
                    return buildResponse(req, code);
                })
                .build();

        try (Response response = client.newCall(new Request.Builder().url(IMAGE_URL).build()).execute()) {
            assertEquals(HttpURLConnection.HTTP_OK, response.code());
        }
        assertEquals(2, authHeaders.size());
    }

    @Test
    public void retriesWithUtf8CredentialsWhenIsoRejected() throws IOException {
        String expectedAuth = HttpCredentialEncoder.encode("user", "p\u00e4ss", "UTF-8");
        List<String> authHeaders = new ArrayList<>();
        BasicAuthorizationInterceptor.setCredentialProvider(url -> "user:p\u00e4ss");

        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(new BasicAuthorizationInterceptor())
                .addInterceptor(chain -> {
                    Request req = chain.request();
                    String auth = req.header("Authorization");
                    authHeaders.add(auth);
                    int code = expectedAuth.equals(auth)
                            ? HttpURLConnection.HTTP_OK
                            : HttpURLConnection.HTTP_UNAUTHORIZED;
                    return buildResponse(req, code);
                })
                .build();

        try (Response response = client.newCall(new Request.Builder().url(IMAGE_URL).build()).execute()) {
            assertEquals(HttpURLConnection.HTTP_OK, response.code());
        }
        assertEquals(3, authHeaders.size());
        assertEquals(expectedAuth, authHeaders.get(2));
    }

    @Test
    public void returnsUnauthorizedWhenProviderReturnsNull() throws IOException {
        List<Request> seenRequests = new ArrayList<>();
        BasicAuthorizationInterceptor.setCredentialProvider(url -> null);

        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(new BasicAuthorizationInterceptor())
                .addInterceptor(chain -> {
                    Request req = chain.request();
                    seenRequests.add(req);
                    return buildResponse(req, HttpURLConnection.HTTP_UNAUTHORIZED);
                })
                .build();

        try (Response response = client.newCall(new Request.Builder().url(IMAGE_URL).build()).execute()) {
            assertEquals(HttpURLConnection.HTTP_UNAUTHORIZED, response.code());
        }
        assertEquals(1, seenRequests.size());
    }

    @Test
    public void queriesProviderWithRedirectedUrl() throws IOException {
        List<String> queriedUrls = new ArrayList<>();
        BasicAuthorizationInterceptor.setCredentialProvider(url -> {
            queriedUrls.add(url);
            return null;
        });

        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(new BasicAuthorizationInterceptor())
                .addInterceptor(chain -> {
                    Request redirected = chain.request().newBuilder().url(REDIRECT_URL).build();
                    return buildResponse(redirected, HttpURLConnection.HTTP_UNAUTHORIZED);
                })
                .build();

        try (Response response = client.newCall(new Request.Builder().url(IMAGE_URL).build()).execute()) {
            assertEquals(HttpURLConnection.HTTP_UNAUTHORIZED, response.code());
        }
        assertTrue(queriedUrls.contains(REDIRECT_URL));
        assertEquals(1, queriedUrls.size());
    }

    private static Response buildResponse(Request request, int code) {
        return new Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(code == HttpURLConnection.HTTP_OK ? "OK" : "Unauthorized")
                .body(ResponseBody.create(new byte[0], null))
                .build();
    }
}
