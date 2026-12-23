package de.danoeh.antennapod.ui.glide;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.bumptech.glide.Priority;
import com.bumptech.glide.load.data.DataFetcher;
import com.bumptech.glide.load.model.GlideUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;
import okio.BufferedSource;
import okio.Okio;
import okio.Source;
import okio.Timeout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class ResizingOkHttpStreamFetcherTest {

    @Test
    public void cleansUpTempFilesAfterSuccessfulSmallImageLoad() throws Exception {
        Set<File> before = listResizeTempFiles();
        byte[] payload = new byte[]{1, 2, 3, 4, 5};
        ResizingOkHttpStreamFetcher fetcher = new ResizingOkHttpStreamFetcher(
                responseClient(ResponseBody.create(payload, MediaType.parse("image/jpeg"))),
                new GlideUrl("https://example.com/cover.jpg"));

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<InputStream> received = new AtomicReference<>();
        AtomicReference<Exception> failed = new AtomicReference<>();
        fetcher.loadData(Priority.NORMAL, new DataFetcher.DataCallback<InputStream>() {
            @Override
            public void onDataReady(@Nullable InputStream data) {
                received.set(data);
                latch.countDown();
            }

            @Override
            public void onLoadFailed(@NonNull Exception e) {
                failed.set(e);
                latch.countDown();
            }
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        assertNotNull(received.get());
        assertNull(failed.get());
        assertEquals(payload.length, received.get().readAllBytes().length);
        fetcher.cleanup();
        assertNoNewTempFiles(before);
    }

    @Test
    public void cleansUpTempFilesOnCancelAfterLoad() throws Exception {
        Set<File> before = listResizeTempFiles();
        byte[] payload = new byte[]{9, 8, 7, 6};
        ResizingOkHttpStreamFetcher fetcher = new ResizingOkHttpStreamFetcher(
                responseClient(ResponseBody.create(payload, MediaType.parse("image/jpeg"))),
                new GlideUrl("https://example.com/cancel.jpg"));

        CountDownLatch latch = new CountDownLatch(1);
        fetcher.loadData(Priority.NORMAL, new DataFetcher.DataCallback<InputStream>() {
            @Override
            public void onDataReady(@Nullable InputStream data) {
                latch.countDown();
            }

            @Override
            public void onLoadFailed(@NonNull Exception e) {
                latch.countDown();
            }
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        fetcher.cancel();
        fetcher.cleanup();
        assertNoNewTempFiles(before);
    }

    @Test
    public void cleansUpTempFilesWhenStreamReadThrows() throws Exception {
        Set<File> before = listResizeTempFiles();
        Source failingSource = new Source() {
            @Override
            public long read(@NonNull Buffer sink, long byteCount) throws IOException {
                throw new IOException("boom");
            }

            @NonNull
            @Override
            public Timeout timeout() {
                return Timeout.NONE;
            }

            @Override
            public void close() {
            }
        };
        ResponseBody failingBody = new ResponseBody() {
            @Override
            public MediaType contentType() {
                return MediaType.parse("image/jpeg");
            }

            @Override
            public long contentLength() {
                return -1;
            }

            @NonNull
            @Override
            public BufferedSource source() {
                return Okio.buffer(failingSource);
            }
        };
        ResizingOkHttpStreamFetcher fetcher = new ResizingOkHttpStreamFetcher(
                responseClient(failingBody),
                new GlideUrl("https://example.com/fail.jpg"));

        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean failed = new AtomicBoolean(false);
        fetcher.loadData(Priority.NORMAL, new DataFetcher.DataCallback<InputStream>() {
            @Override
            public void onDataReady(@Nullable InputStream data) {
                latch.countDown();
            }

            @Override
            public void onLoadFailed(@NonNull Exception e) {
                failed.set(true);
                latch.countDown();
            }
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        assertTrue(failed.get());
        fetcher.cleanup();
        assertNoNewTempFiles(before);
    }

    private static Set<File> listResizeTempFiles() {
        File tmpDir = new File(System.getProperty("java.io.tmpdir"));
        File[] files = tmpDir.listFiles((dir, name) -> name.startsWith("resize_") && name.endsWith(".tmp"));
        return files == null ? Collections.emptySet() : new HashSet<>(Arrays.asList(files));
    }

    private static void assertNoNewTempFiles(Set<File> before) {
        Set<File> after = new HashSet<>(listResizeTempFiles());
        after.removeAll(before);
        assertTrue("Leaked temp files: " + after, after.isEmpty());
    }

    private static OkHttpClient responseClient(ResponseBody body) {
        return new OkHttpClient.Builder()
                .addInterceptor(chain -> new Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body)
                        .build())
                .build();
    }
}
