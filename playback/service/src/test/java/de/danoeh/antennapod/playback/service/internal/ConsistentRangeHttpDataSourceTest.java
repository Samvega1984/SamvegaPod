package de.danoeh.antennapod.playback.service.internal;

import android.net.Uri;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.datasource.TransferListener;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

@RunWith(RobolectricTestRunner.class)
@OptIn(markerClass = UnstableApi.class)
public class ConsistentRangeHttpDataSourceTest {
    private static final String ORIGINAL_URL = "https://feed.example/episode.mp3";
    private static final String REDIRECTED_URL = "https://cdn.example/episode-v1.mp3";

    private ConcurrentHashMap<String, String> redirectCache;
    private ConcurrentHashMap<String, ConsistentRangeHttpDataSource.StreamVersion> versionCache;
    private List<String> evictedKeys;
    private FakeHttpDataSource fakeUpstream;
    private ConsistentRangeHttpDataSource dataSource;

    @Before
    public void setUp() {
        redirectCache = new ConcurrentHashMap<>();
        versionCache = new ConcurrentHashMap<>();
        evictedKeys = new ArrayList<>();
        fakeUpstream = new FakeHttpDataSource();
        dataSource = new ConsistentRangeHttpDataSource(
                fakeUpstream, redirectCache, versionCache, evictedKeys::add);
    }

    @Test
    public void pinsRedirectFromFirstGetWithoutHead() throws Exception {
        fakeUpstream.enqueue(FakeResponse.success(
                200,
                Uri.parse(REDIRECTED_URL),
                headers("ETag", "\"v1\"", "Content-Length", "1000"),
                1000));
        fakeUpstream.enqueue(FakeResponse.success(
                206,
                Uri.parse(REDIRECTED_URL),
                headers("ETag", "\"v1\"", "Content-Range", "bytes 100-999/1000"),
                900));

        dataSource.open(new DataSpec(Uri.parse(ORIGINAL_URL)));
        dataSource.open(new DataSpec.Builder().setUri(Uri.parse(ORIGINAL_URL)).setPosition(100).build());

        assertEquals(2, fakeUpstream.requests.size());
        assertEquals(ORIGINAL_URL, fakeUpstream.requests.get(0).uri.toString());
        assertEquals(REDIRECTED_URL, fakeUpstream.requests.get(1).uri.toString());
        assertEquals(DataSpec.HTTP_METHOD_GET, fakeUpstream.requests.get(0).httpMethod);
        assertEquals(DataSpec.HTTP_METHOD_GET, fakeUpstream.requests.get(1).httpMethod);
        assertEquals(0, evictedKeys.size());
    }

    @Test
    public void expiredPinnedRedirectFallsBackToOriginalUrl() throws Exception {
        redirectCache.put(ORIGINAL_URL, REDIRECTED_URL);
        fakeUpstream.enqueue(FakeResponse.error(403, REDIRECTED_URL));
        fakeUpstream.enqueue(FakeResponse.success(
                200,
                Uri.parse("https://cdn.example/episode-v2.mp3"),
                headers("ETag", "\"v1\"", "Content-Length", "1000"),
                1000));

        dataSource.open(new DataSpec(Uri.parse(ORIGINAL_URL)));

        assertEquals(2, fakeUpstream.requests.size());
        assertEquals(REDIRECTED_URL, fakeUpstream.requests.get(0).uri.toString());
        assertEquals(ORIGINAL_URL, fakeUpstream.requests.get(1).uri.toString());
        assertEquals("https://cdn.example/episode-v2.mp3", redirectCache.get(ORIGINAL_URL));
    }

    @Test
    public void attachesIfRangeWithStrongEtagAndFallsBackToLastModifiedForWeakEtag() throws Exception {
        fakeUpstream.enqueue(FakeResponse.success(
                200,
                Uri.parse(ORIGINAL_URL),
                headers("ETag", "\"strong-1\"", "Last-Modified", "Mon, 01 Jan 2024 00:00:00 GMT",
                        "Content-Length", "500"),
                500));
        fakeUpstream.enqueue(FakeResponse.success(
                206,
                Uri.parse(ORIGINAL_URL),
                headers("ETag", "\"strong-1\"", "Content-Range", "bytes 50-499/500"),
                450));

        dataSource.open(new DataSpec(Uri.parse(ORIGINAL_URL)));
        dataSource.open(new DataSpec.Builder().setUri(Uri.parse(ORIGINAL_URL)).setPosition(50).build());

        assertNull(fakeUpstream.requests.get(0).httpRequestHeaders.get("If-Range"));
        assertEquals("\"strong-1\"", fakeUpstream.requests.get(1).httpRequestHeaders.get("If-Range"));

        redirectCache.clear();
        versionCache.clear();
        fakeUpstream.enqueue(FakeResponse.success(
                200,
                Uri.parse(ORIGINAL_URL),
                headers("ETag", "W/\"weak-1\"", "Last-Modified", "Tue, 02 Jan 2024 00:00:00 GMT",
                        "Content-Length", "500"),
                500));
        fakeUpstream.enqueue(FakeResponse.success(
                206,
                Uri.parse(ORIGINAL_URL),
                headers("ETag", "W/\"weak-1\"", "Content-Range", "bytes 50-499/500"),
                450));

        dataSource.open(new DataSpec(Uri.parse(ORIGINAL_URL)));
        dataSource.open(new DataSpec.Builder().setUri(Uri.parse(ORIGINAL_URL)).setPosition(50).build());

        assertEquals("Tue, 02 Jan 2024 00:00:00 GMT",
                fakeUpstream.requests.get(3).httpRequestHeaders.get("If-Range"));
    }

    @Test
    public void evictsCacheOnEtagChange() throws Exception {
        fakeUpstream.enqueue(FakeResponse.success(
                200,
                Uri.parse(ORIGINAL_URL),
                headers("ETag", "\"v1\"", "Content-Length", "1000"),
                1000));
        fakeUpstream.enqueue(FakeResponse.success(
                206,
                Uri.parse(ORIGINAL_URL),
                headers("ETag", "\"v2\"", "Content-Range", "bytes 100-999/1000"),
                900));

        dataSource.open(new DataSpec(Uri.parse(ORIGINAL_URL)));
        dataSource.open(new DataSpec.Builder().setUri(Uri.parse(ORIGINAL_URL)).setPosition(100).build());

        assertEquals(Collections.singletonList(ORIGINAL_URL), evictedKeys);
        assertEquals("\"v2\"", versionCache.get(ORIGINAL_URL).etag);
    }

    @Test
    public void evictsCacheOnContentRangeTotalLengthChange() throws Exception {
        fakeUpstream.enqueue(FakeResponse.success(
                200,
                Uri.parse(ORIGINAL_URL),
                headers("Content-Length", "1000"),
                1000));
        fakeUpstream.enqueue(FakeResponse.success(
                206,
                Uri.parse(ORIGINAL_URL),
                headers("Content-Range", "bytes 100-1049/1050"),
                950));

        dataSource.open(new DataSpec(Uri.parse(ORIGINAL_URL)));
        dataSource.open(new DataSpec.Builder().setUri(Uri.parse(ORIGINAL_URL)).setPosition(100).build());

        assertEquals(Collections.singletonList(ORIGINAL_URL), evictedKeys);
        assertEquals(1050L, versionCache.get(ORIGINAL_URL).totalLength);
    }

    @Test
    public void evictsCacheOn200FallbackForRangeRequestWithIfRange() throws Exception {
        fakeUpstream.enqueue(FakeResponse.success(
                200,
                Uri.parse(ORIGINAL_URL),
                headers("ETag", "\"v1\"", "Content-Length", "1000"),
                1000));
        fakeUpstream.enqueue(FakeResponse.success(
                200,
                Uri.parse(ORIGINAL_URL),
                headers("Content-Length", "1000"),
                1000));

        dataSource.open(new DataSpec(Uri.parse(ORIGINAL_URL)));
        dataSource.open(new DataSpec.Builder().setUri(Uri.parse(ORIGINAL_URL)).setPosition(100).build());

        assertEquals(Collections.singletonList(ORIGINAL_URL), evictedKeys);
    }

    @Test
    public void doesNotEvictCacheWhenVersionMatches() throws Exception {
        fakeUpstream.enqueue(FakeResponse.success(
                200,
                Uri.parse(ORIGINAL_URL),
                headers("ETag", "\"v1\"", "Content-Length", "1000"),
                1000));
        fakeUpstream.enqueue(FakeResponse.success(
                206,
                Uri.parse(ORIGINAL_URL),
                headers("ETag", "\"v1\"", "Content-Range", "bytes 200-999/1000"),
                800));

        dataSource.open(new DataSpec(Uri.parse(ORIGINAL_URL)));
        dataSource.open(new DataSpec.Builder().setUri(Uri.parse(ORIGINAL_URL)).setPosition(200).build());

        assertEquals(0, evictedKeys.size());
    }

    private static Map<String, List<String>> headers(String... pairs) {
        Map<String, List<String>> map = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put(pairs[i], Collections.singletonList(pairs[i + 1]));
        }
        return map;
    }

    private static final class FakeResponse {
        final int code;
        final Uri uri;
        final Map<String, List<String>> headers;
        final long length;
        final boolean throwError;

        private FakeResponse(int code, Uri uri, Map<String, List<String>> headers, long length, boolean throwError) {
            this.code = code;
            this.uri = uri;
            this.headers = headers;
            this.length = length;
            this.throwError = throwError;
        }

        static FakeResponse success(int code, Uri uri, Map<String, List<String>> headers, long length) {
            return new FakeResponse(code, uri, headers, length, false);
        }

        static FakeResponse error(int code, String url) {
            return new FakeResponse(code, Uri.parse(url), Collections.emptyMap(), C.LENGTH_UNSET, true);
        }
    }

    private static final class FakeHttpDataSource implements HttpDataSource {
        final List<DataSpec> requests = new ArrayList<>();
        private final Deque<FakeResponse> responses = new ArrayDeque<>();
        private FakeResponse current;

        void enqueue(FakeResponse response) {
            responses.add(response);
        }

        @Override
        public void addTransferListener(@NonNull TransferListener transferListener) {
        }

        @Override
        public long open(@NonNull DataSpec dataSpec) throws HttpDataSourceException {
            requests.add(dataSpec);
            current = responses.removeFirst();
            if (current.throwError) {
                throw new InvalidResponseCodeException(
                        current.code, "Error", null, current.headers, dataSpec, new byte[0]);
            }
            return current.length;
        }

        @Override
        public int read(@NonNull byte[] buffer, int offset, int length) {
            return C.RESULT_END_OF_INPUT;
        }

        @Override
        @Nullable
        public Uri getUri() {
            return current != null ? current.uri : null;
        }

        @Override
        @NonNull
        public Map<String, List<String>> getResponseHeaders() {
            return current != null ? current.headers : Collections.emptyMap();
        }

        @Override
        public int getResponseCode() {
            return current != null ? current.code : -1;
        }

        @Override
        public void setRequestProperty(@NonNull String name, @NonNull String value) {
        }

        @Override
        public void clearRequestProperty(@NonNull String name) {
        }

        @Override
        public void clearAllRequestProperties() {
        }

        @Override
        public void close() {
        }
    }
}
