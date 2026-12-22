package de.danoeh.antennapod.playback.service;

import android.app.Application;
import android.app.PendingIntent;
import android.content.Intent;
import android.view.KeyEvent;
import androidx.media3.common.Player;
import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.net.download.serviceinterface.AutoDownloadManager;
import de.danoeh.antennapod.net.sync.serviceinterface.SynchronizationQueue;
import de.danoeh.antennapod.net.sync.serviceinterface.SynchronizationQueueStub;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.database.FeedDatabaseWriter;
import de.danoeh.antennapod.storage.database.PodDBAdapter;
import de.danoeh.antennapod.storage.preferences.PlaybackPreferences;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import de.danoeh.antennapod.ui.appstartintent.MediaButtonStarter;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowPendingIntent;

import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutionException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

@RunWith(RobolectricTestRunner.class)
public class Media3MediaButtonReceiverTest {
    private Application app;
    private SynchronizationQueue previousSyncQueue;
    private AutoDownloadManager previousAutoDownloadManager;
    private FeedItem ep1;
    private FeedItem ep2;

    @Before
    public void setUp() {
        app = RuntimeEnvironment.getApplication();
        UserPreferences.init(app);
        UserPreferences.setRewindSecs(10);
        UserPreferences.setFastForwardSecs(30);
        UserPreferences.setFollowQueue(true);
        PlaybackPreferences.init(app);
        PlaybackPreferences.writeNoMediaPlaying();
        PodDBAdapter.init(app);
        PodDBAdapter.deleteDatabase();
        PodDBAdapter adapter = PodDBAdapter.getInstance();
        adapter.open();
        adapter.close();
        previousSyncQueue = SynchronizationQueue.getInstance();
        SynchronizationQueue.setInstance(new SynchronizationQueueStub());
        previousAutoDownloadManager = AutoDownloadManager.getInstance();
        AutoDownloadManager.setInstance(mock(AutoDownloadManager.class));

        Feed feed = new Feed("https://example.com/feed.xml", null, "Test Feed");
        feed.setState(Feed.STATE_SUBSCRIBED);
        FeedItem item1 = createItem("Ep 1", "guid-1", 1000, feed, 40_000, 60_000);
        FeedItem item2 = createItem("Ep 2", "guid-2", 2000, feed, 0, 120_000);
        feed.setItems(Arrays.asList(item1, item2));
        List<FeedItem> stored = FeedDatabaseWriter.updateFeed(app, feed, false).getItems();
        for (FeedItem item : stored) {
            if ("guid-1".equals(item.getItemIdentifier())) {
                ep1 = item;
            } else if ("guid-2".equals(item.getItemIdentifier())) {
                ep2 = item;
            }
        }
        setQueue(Arrays.asList(ep1, ep2));
        PlaybackPreferences.writeMediaPlaying(ep1.getMedia());
        Shadows.shadowOf(app).clearStartedServices();
    }

    @After
    public void tearDown() {
        AutoDownloadManager.setInstance(previousAutoDownloadManager);
        SynchronizationQueue.setInstance(previousSyncQueue);
        PlaybackPreferences.writeNoMediaPlaying();
        PodDBAdapter.deleteDatabase();
    }

    private static FeedItem createItem(String title, String guid, long dateMs, Feed feed, int posMs, int durMs) {
        FeedItem item = new FeedItem(0, title, guid, "https://example.com/" + guid,
                new Date(dateMs), FeedItem.UNPLAYED, feed);
        FeedMedia media = new FeedMedia(item, "https://example.com/" + guid + ".mp3", 0, "audio/mpeg");
        media.setPosition(posMs);
        media.setDuration(durMs);
        item.setMedia(media);
        return item;
    }

    private void setQueue(List<FeedItem> queueItems) {
        PodDBAdapter adapter = PodDBAdapter.getInstance();
        adapter.open();
        adapter.setQueue(queueItems);
        adapter.close();
    }

    @Test
    public void rewindUpdatesPositionAndClampsAtZero() throws ExecutionException, InterruptedException {
        Media3MediaButtonReceiver.handleBackgroundWidgetAction(app, KeyEvent.KEYCODE_MEDIA_REWIND);
        assertEquals(30_000, DBReader.getFeedMedia(ep1.getMedia().getId()).getPosition());

        UserPreferences.setRewindSecs(60);
        Media3MediaButtonReceiver.handleBackgroundWidgetAction(app, KeyEvent.KEYCODE_MEDIA_REWIND);
        assertEquals(0, DBReader.getFeedMedia(ep1.getMedia().getId()).getPosition());
    }

    @Test
    public void fastForwardUpdatesPosition() throws ExecutionException, InterruptedException {
        UserPreferences.setFastForwardSecs(10);

        Media3MediaButtonReceiver.handleBackgroundWidgetAction(app, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD);

        assertEquals(50_000, DBReader.getFeedMedia(ep1.getMedia().getId()).getPosition());
        assertEquals(ep1.getMedia().getId(), PlaybackPreferences.getCurrentlyPlayingFeedMediaId());
    }

    @Test
    public void fastForwardPastEndMarksPlayedRemovesFromQueueAndClearsWhenEmpty()
            throws ExecutionException, InterruptedException {
        setQueue(Collections.singletonList(ep1));

        Media3MediaButtonReceiver.handleBackgroundWidgetAction(app, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD);

        assertTrue(DBReader.getFeedItem(ep1.getId()).isPlayed());
        assertEquals(0, DBReader.getQueueIDList().size());
        assertEquals(PlaybackPreferences.NO_MEDIA_PLAYING, PlaybackPreferences.getCurrentlyPlayingFeedMediaId());
    }

    @Test
    public void nextWithoutFollowQueueAdvancesWithoutStartingService()
            throws ExecutionException, InterruptedException {
        UserPreferences.setFollowQueue(false);

        Media3MediaButtonReceiver.handleBackgroundWidgetAction(app, KeyEvent.KEYCODE_MEDIA_NEXT);

        assertEquals(ep2.getMedia().getId(), PlaybackPreferences.getCurrentlyPlayingFeedMediaId());
        assertNull(Shadows.shadowOf(app).getNextStartedService());
    }

    @Test
    public void nextWithFollowQueueAdvancesAndStartsService()
            throws ExecutionException, InterruptedException {
        UserPreferences.setFollowQueue(true);

        Media3MediaButtonReceiver.handleBackgroundWidgetAction(app, KeyEvent.KEYCODE_MEDIA_NEXT);

        assertEquals(ep2.getMedia().getId(), PlaybackPreferences.getCurrentlyPlayingFeedMediaId());
        Intent started = Shadows.shadowOf(app).getNextStartedService();
        assertNotNull(started);
        assertNotNull(started.getComponent());
        assertEquals(Media3PlaybackService.class.getName(), started.getComponent().getClassName());
    }

    @Test
    public void nextWhenQueueEmptyWritesNoMediaPlaying() throws ExecutionException, InterruptedException {
        setQueue(Collections.singletonList(ep1));

        Media3MediaButtonReceiver.handleBackgroundWidgetAction(app, KeyEvent.KEYCODE_MEDIA_NEXT);

        assertEquals(PlaybackPreferences.NO_MEDIA_PLAYING, PlaybackPreferences.getCurrentlyPlayingFeedMediaId());
    }

    @Test
    public void mediaButtonStarterUsesBroadcastForSeekAndSkipAndForegroundServiceForPlayPause() {
        PendingIntent rewind = MediaButtonStarter.createPendingIntent(app, Player.COMMAND_SEEK_BACK);
        PendingIntent ff = MediaButtonStarter.createPendingIntent(app, Player.COMMAND_SEEK_FORWARD);
        PendingIntent skip = MediaButtonStarter.createPendingIntent(app, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM);
        PendingIntent playPause = MediaButtonStarter.createPendingIntent(app, Player.COMMAND_PLAY_PAUSE);

        ShadowPendingIntent shadowRewind = Shadows.shadowOf(rewind);
        ShadowPendingIntent shadowFf = Shadows.shadowOf(ff);
        ShadowPendingIntent shadowSkip = Shadows.shadowOf(skip);
        ShadowPendingIntent shadowPlayPause = Shadows.shadowOf(playPause);

        assertTrue(shadowRewind.isBroadcastIntent());
        assertTrue(shadowFf.isBroadcastIntent());
        assertTrue(shadowSkip.isBroadcastIntent());
        assertEquals(Media3MediaButtonReceiver.class.getName(),
                shadowRewind.getSavedIntent().getComponent().getClassName());
        assertEquals(Media3MediaButtonReceiver.class.getName(),
                shadowFf.getSavedIntent().getComponent().getClassName());
        assertEquals(Media3MediaButtonReceiver.class.getName(),
                shadowSkip.getSavedIntent().getComponent().getClassName());

        assertFalse(shadowPlayPause.isBroadcastIntent());
        assertTrue(shadowPlayPause.isForegroundServiceIntent());
    }
}
