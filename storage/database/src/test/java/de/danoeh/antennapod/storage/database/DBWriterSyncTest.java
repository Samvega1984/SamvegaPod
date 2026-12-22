package de.danoeh.antennapod.storage.database;

import android.content.Context;
import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.net.sync.serviceinterface.SynchronizationQueue;
import de.danoeh.antennapod.net.sync.serviceinterface.SynchronizationQueueStub;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutionException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class DBWriterSyncTest {
    private Context context;
    private SynchronizationQueue previousQueue;
    private List<FeedMedia> enqueuedPlayed;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        UserPreferences.init(context);
        PodDBAdapter.init(context);
        PodDBAdapter.deleteDatabase();
        PodDBAdapter adapter = PodDBAdapter.getInstance();
        adapter.open();
        adapter.close();
        previousQueue = SynchronizationQueue.getInstance();
        enqueuedPlayed = new ArrayList<>();
        SynchronizationQueue.setInstance(new SynchronizationQueueStub() {
            @Override
            public void enqueueEpisodePlayed(FeedMedia media, int startPosition, boolean completed) {
                assertEquals(-1, startPosition);
                assertTrue(completed);
                enqueuedPlayed.add(media);
            }
        });
    }

    @After
    public void tearDown() {
        SynchronizationQueue.setInstance(previousQueue);
        PodDBAdapter.deleteDatabase();
    }

    private Feed createStoredFeed() {
        Feed feed = new Feed("https://example.com/feed.xml", null, "Test Feed");
        feed.setState(Feed.STATE_SUBSCRIBED);
        FeedItem unplayedWithMedia = new FeedItem(0, "Unplayed", "guid-1", "https://example.com/1",
                new Date(1000), FeedItem.UNPLAYED, feed);
        FeedMedia unplayedMedia = new FeedMedia(unplayedWithMedia, "https://example.com/1.mp3", 0, "audio/mpeg");
        unplayedWithMedia.setMedia(unplayedMedia);

        FeedItem alreadyPlayed = new FeedItem(0, "Played", "guid-2", "https://example.com/2",
                new Date(2000), FeedItem.PLAYED, feed);
        FeedMedia playedMedia = new FeedMedia(alreadyPlayed, "https://example.com/2.mp3", 0, "audio/mpeg");
        alreadyPlayed.setMedia(playedMedia);

        FeedItem withoutMedia = new FeedItem(0, "No media", "guid-3", "https://example.com/3",
                new Date(3000), FeedItem.UNPLAYED, feed);

        feed.setItems(Arrays.asList(unplayedWithMedia, alreadyPlayed, withoutMedia));
        return FeedDatabaseWriter.updateFeed(context, feed, false);
    }

    @Test
    public void markItemsPlayedEnqueuesOnlyNewlyPlayedItemsWithMedia()
            throws ExecutionException, InterruptedException {
        Feed feed = createStoredFeed();

        DBWriter.markItemsPlayed(FeedItem.PLAYED, true, feed.getItems()).get();

        assertEquals(1, enqueuedPlayed.size());
        assertEquals("https://example.com/1.mp3", enqueuedPlayed.get(0).getDownloadUrl());
    }

    @Test
    public void markItemsPlayedWithSyncDisabledDoesNotEnqueue() throws ExecutionException, InterruptedException {
        Feed feed = createStoredFeed();

        DBWriter.markItemsPlayed(FeedItem.PLAYED, true, feed.getItems(), false).get();

        assertTrue(enqueuedPlayed.isEmpty());
    }

    @Test
    public void markItemsUnplayedDoesNotEnqueue() throws ExecutionException, InterruptedException {
        Feed feed = createStoredFeed();

        DBWriter.markItemsPlayed(FeedItem.UNPLAYED, false, Collections.singletonList(feed.getItems().get(1))).get();

        assertTrue(enqueuedPlayed.isEmpty());
    }
}
