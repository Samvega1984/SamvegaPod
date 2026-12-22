package de.danoeh.antennapod.ui.chapters;

import android.content.Context;
import android.net.Uri;
import androidx.test.core.app.ApplicationProvider;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.net.common.AntennapodHttpClient;
import org.apache.commons.io.FileUtils;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
public class ChapterUtilsCacheTest {
    private static final String STREAM_URL = "content://de.danoeh.antennapod.test/episode";
    private static final AtomicInteger nextMediaId = new AtomicInteger(1000);

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private Context context;
    private File fixture;

    @Before
    public void setUp() throws Exception {
        context = ApplicationProvider.getApplicationContext();
        fixture = new File(getClass().getClassLoader().getResource("auphonic.mp3").toURI());
    }

    @After
    public void tearDown() {
        ChapterUtils.setCachedStreamOpener(null);
    }

    @Test
    public void repeatedLoadsOpenStreamOnce() {
        long id = nextMediaId.getAndIncrement();
        AtomicInteger opens = registerStream(id);

        for (int i = 0; i < 5; i++) {
            FeedMedia media = createMedia(id, null, STREAM_URL + id, 0);
            ChapterUtils.loadChapters(media, context, false);
            assertEquals(4, media.getChapters().size());
        }
        assertEquals(1, opens.get());
    }

    @Test
    public void cachedChaptersAreOnlyReturnedAfterLoading() {
        long id = nextMediaId.getAndIncrement();
        AtomicInteger opens = registerStream(id);
        assertNull(ChapterUtils.getCachedChapters(createMedia(id, null, STREAM_URL + id, 0)));

        ChapterUtils.loadChapters(createMedia(id, null, STREAM_URL + id, 0), context, false);

        assertEquals(4, ChapterUtils.getCachedChapters(createMedia(id, null, STREAM_URL + id, 0)).size());
        assertNull(ChapterUtils.getCachedChapters(createMedia(id, fixture.getAbsolutePath(), STREAM_URL + id, 1)));
        assertEquals(1, opens.get());
    }

    @Test
    public void forceRefreshOpensStreamAgain() {
        long id = nextMediaId.getAndIncrement();
        AtomicInteger opens = registerStream(id);

        ChapterUtils.loadChapters(createMedia(id, null, STREAM_URL + id, 0), context, false);
        FeedMedia refreshed = createMedia(id, null, STREAM_URL + id, 0);
        ChapterUtils.loadChapters(refreshed, context, true);
        assertEquals(4, refreshed.getChapters().size());
        assertEquals(2, opens.get());

        ChapterUtils.loadChapters(createMedia(id, null, STREAM_URL + id, 0), context, false);
        assertEquals(2, opens.get());
    }

    @Test
    public void differentEpisodeIsLoaded() {
        long id1 = nextMediaId.getAndIncrement();
        long id2 = nextMediaId.getAndIncrement();
        AtomicInteger opens1 = registerStream(id1);
        AtomicInteger opens2 = registerStream(id2);

        ChapterUtils.loadChapters(createMedia(id1, null, STREAM_URL + id1, 0), context, false);
        FeedMedia other = createMedia(id2, null, STREAM_URL + id2, 0);
        ChapterUtils.loadChapters(other, context, false);

        assertEquals(4, other.getChapters().size());
        assertEquals(1, opens1.get());
        assertEquals(1, opens2.get());
    }

    @Test
    public void failedLoadIsNotCached() throws Exception {
        long id = nextMediaId.getAndIncrement();
        File localFile = new File(temporaryFolder.getRoot(), "episode.mp3");

        FeedMedia failed = createMedia(id, localFile.getAbsolutePath(), STREAM_URL + id, 1);
        ChapterUtils.loadChapters(failed, context, false);
        assertEquals(0, failed.getChapters().size());

        FileUtils.copyFile(fixture, localFile);
        FeedMedia retried = createMedia(id, localFile.getAbsolutePath(), STREAM_URL + id, 1);
        ChapterUtils.loadChapters(retried, context, false);
        assertEquals(4, retried.getChapters().size());
    }

    @Test
    public void switchingBetweenEpisodesReusesLruCache() {
        long id1 = nextMediaId.getAndIncrement();
        long id2 = nextMediaId.getAndIncrement();
        AtomicInteger opens1 = registerStream(id1);
        AtomicInteger opens2 = registerStream(id2);

        ChapterUtils.loadChapters(createMedia(id1, null, STREAM_URL + id1, 0), context, false);
        ChapterUtils.loadChapters(createMedia(id2, null, STREAM_URL + id2, 0), context, false);
        FeedMedia reloaded = createMedia(id1, null, STREAM_URL + id1, 0);
        ChapterUtils.loadChapters(reloaded, context, false);

        assertEquals(4, reloaded.getChapters().size());
        assertEquals(1, opens1.get());
        assertEquals(1, opens2.get());
    }

    @Test
    public void remoteHttpEpisodeUsesCachedStreamOpener() {
        long id = nextMediaId.getAndIncrement();
        String url = "http://example.test/episode" + id + ".mp3";
        AtomicInteger opens = new AtomicInteger();
        ChapterUtils.setCachedStreamOpener(new ChapterUtils.CachedStreamOpener() {
            @Override
            public InputStream open(String requestedUrl) throws FileNotFoundException {
                if (!url.equals(requestedUrl)) {
                    return null;
                }
                opens.incrementAndGet();
                return new FileInputStream(fixture);
            }

            @Override
            public boolean isCached(String requestedUrl) {
                return url.equals(requestedUrl);
            }
        });

        FeedMedia media = createMedia(id, null, url, 0);
        ChapterUtils.loadChapters(media, context, false);

        assertEquals(4, media.getChapters().size());
        assertEquals(1, opens.get());
    }

    @Test
    public void remoteHttpEpisodeSkipsMediaFetchWhenPodcastIndexChaptersPresent() throws Exception {
        AntennapodHttpClient.setCacheDirectory(temporaryFolder.newFolder("http-cache"));
        AntennapodHttpClient.reinit();

        String json = "{\"chapters\":["
                + "{\"startTime\":0,\"title\":\"Intro\"},"
                + "{\"startTime\":60,\"title\":\"Main\"}"
                + "]}";
        AtomicInteger mediaOpens = new AtomicInteger();
        ChapterUtils.setCachedStreamOpener(new ChapterUtils.CachedStreamOpener() {
            @Override
            public InputStream open(String requestedUrl) throws FileNotFoundException {
                mediaOpens.incrementAndGet();
                return new FileInputStream(fixture);
            }

            @Override
            public boolean isCached(String requestedUrl) {
                return true;
            }
        });

        try (ServerSocket serverSocket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            int port = serverSocket.getLocalPort();
            Thread serverThread = new Thread(() -> {
                try (Socket client = serverSocket.accept()) {
                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII));
                    String line = reader.readLine();
                    while (line != null && !line.isEmpty()) {
                        line = reader.readLine();
                    }
                    byte[] body = json.getBytes(StandardCharsets.UTF_8);
                    String response = "HTTP/1.1 200 OK\r\n"
                            + "Content-Type: application/json\r\n"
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

            long id = nextMediaId.getAndIncrement();
            FeedMedia media = createMedia(id, null, "http://example.test/episode" + id + ".mp3", 0);
            media.getItem().setPodcastIndexChapterUrl("http://127.0.0.1:" + port + "/chapters.json");
            ChapterUtils.loadChapters(media, context, false);

            serverThread.join(5000);
            assertEquals(2, media.getChapters().size());
            assertEquals(0, mediaOpens.get());
        }
    }

    private AtomicInteger registerStream(long id) {
        AtomicInteger opens = new AtomicInteger();
        shadowOf(context.getContentResolver()).registerInputStreamSupplier(Uri.parse(STREAM_URL + id), () -> {
            opens.incrementAndGet();
            try {
                return new FileInputStream(fixture);
            } catch (FileNotFoundException e) {
                throw new UncheckedIOException(e);
            }
        });
        return opens;
    }

    private static FeedMedia createMedia(long id, String localFileUrl, String downloadUrl, long downloadDate) {
        FeedItem item = new FeedItem();
        item.setId(id);
        FeedMedia media = new FeedMedia(id, item, 0, 0, 0, "audio/mpeg",
                localFileUrl, downloadUrl, downloadDate, null, 0, 0);
        item.setMedia(media);
        return media;
    }
}
