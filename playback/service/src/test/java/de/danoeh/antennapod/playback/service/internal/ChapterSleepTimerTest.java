package de.danoeh.antennapod.playback.service.internal;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import de.danoeh.antennapod.event.playback.PlaybackPositionEvent;
import de.danoeh.antennapod.event.playback.SleepTimerUpdatedEvent;
import de.danoeh.antennapod.model.feed.Chapter;
import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.storage.preferences.PlaybackPreferences;
import de.danoeh.antennapod.storage.preferences.SleepTimerPreferences;
import org.greenrobot.eventbus.EventBus;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowSensor;
import org.robolectric.shadows.ShadowSensorManager;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class ChapterSleepTimerTest {
    private ChapterSleepTimer timer;
    private List<Chapter> chapters;

    @Before
    public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        PlaybackPreferences.init(context);
        PlaybackPreferences.writeNoMediaPlaying();
        SleepTimerPreferences.init(context);
        SleepTimerPreferences.setShakeToReset(false);
        SleepTimerPreferences.setVibrate(false);
        SensorManager sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        ShadowSensorManager shadowSensorManager = Shadows.shadowOf(sensorManager);
        shadowSensorManager.addSensor(ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER));
        chapters = Arrays.asList(
                new Chapter(0, "Intro", null, null),
                new Chapter(60_000, "Topic 1", null, null),
                new Chapter(120_000, "Outro", null, null));
        timer = new ChapterSleepTimer(context, () -> chapters);
    }

    @After
    public void tearDown() {
        if (EventBus.getDefault().isRegistered(timer)) {
            EventBus.getDefault().unregister(timer);
        }
        EventBus.getDefault().removeStickyEvent(SleepTimerUpdatedEvent.class);
        PlaybackPreferences.writeNoMediaPlaying();
    }

    @Test
    public void expiresAtStartOfNextChapterForOneChapterTimer() {
        timer.start(1);

        timer.playbackPositionUpdate(new PlaybackPositionEvent(10_000, 180_000));
        assertTrue(timer.isActive());

        timer.playbackPositionUpdate(new PlaybackPositionEvent(60_000, 180_000));
        assertFalse(timer.isActive());
        SleepTimerUpdatedEvent sticky = EventBus.getDefault().getStickyEvent(SleepTimerUpdatedEvent.class);
        assertNotNull(sticky);
        assertTrue(sticky.isCancelled());
    }

    @Test
    public void skipsFirstBoundaryForTwoChapterTimer() {
        timer.start(2);

        timer.playbackPositionUpdate(new PlaybackPositionEvent(10_000, 180_000));
        timer.playbackPositionUpdate(new PlaybackPositionEvent(60_000, 180_000));
        assertTrue(timer.isActive());

        timer.playbackPositionUpdate(new PlaybackPositionEvent(120_000, 180_000));
        assertFalse(timer.isActive());
    }

    @Test
    public void postsFadeOutRemainingTimeWithinThreshold() {
        timer.start(1);

        timer.playbackPositionUpdate(new PlaybackPositionEvent(55_000, 180_000));
        assertTrue(timer.isActive());
        SleepTimerUpdatedEvent sticky = EventBus.getDefault().getStickyEvent(SleepTimerUpdatedEvent.class);
        assertNotNull(sticky);
        assertEquals(5_000, sticky.getMillisTimeLeft());
        assertEquals(1, sticky.getDisplayTimeLeft());
    }

    @Test
    public void fallsBackToEpisodeEndOnLastChapterOrWithoutChapters() {
        timer.start(1);
        timer.playbackPositionUpdate(new PlaybackPositionEvent(130_000, 180_000));
        assertTrue(timer.isEndingThisEpisode(50_000));
        timer.episodeFinishedPlayback();
        assertFalse(timer.shouldContinueToNextEpisode());
        assertFalse(timer.isActive());

        timer = new ChapterSleepTimer(RuntimeEnvironment.getApplication(), Collections::emptyList);
        timer.start(1);
        timer.playbackPositionUpdate(new PlaybackPositionEvent(10_000, 180_000));
        assertTrue(timer.isEndingThisEpisode(170_000));
        timer.episodeFinishedPlayback();
        assertFalse(timer.shouldContinueToNextEpisode());
    }

    @Test
    public void resetsChapterTargetWhenCurrentlyPlayingMediaChanges() {
        Feed feed = new Feed("https://example.com/feed.xml", null, "Show");
        feed.setId(1L);
        FeedItem item1 = new FeedItem(1L, "Ep 1", "id1", null, null, FeedItem.UNPLAYED, feed);
        FeedMedia media1 = new FeedMedia(10L, item1, 0, 0, 100, "audio/mpeg", null, "https://example.com/1.mp3",
                0L, null, 0, 0);
        item1.setMedia(media1);
        FeedItem item2 = new FeedItem(2L, "Ep 2", "id2", null, null, FeedItem.UNPLAYED, feed);
        FeedMedia media2 = new FeedMedia(20L, item2, 0, 0, 100, "audio/mpeg", null, "https://example.com/2.mp3",
                0L, null, 0, 0);
        item2.setMedia(media2);

        PlaybackPreferences.writeMediaPlaying(media1);
        timer.start(1);
        timer.playbackPositionUpdate(new PlaybackPositionEvent(10_000, 180_000));
        assertTrue(timer.isActive());

        PlaybackPreferences.writeMediaPlaying(media2);
        chapters = Arrays.asList(
                new Chapter(0, "New Intro", null, null),
                new Chapter(90_000, "New Topic", null, null));

        timer.playbackPositionUpdate(new PlaybackPositionEvent(60_000, 180_000));
        assertTrue(timer.isActive());

        timer.playbackPositionUpdate(new PlaybackPositionEvent(90_000, 180_000));
        assertFalse(timer.isActive());
    }

    @Test
    public void resolvesChapterTargetWhenChaptersFinishLoadingAfterStart() {
        chapters = null;
        timer.start(1);
        timer.playbackPositionUpdate(new PlaybackPositionEvent(10_000, 180_000));
        assertTrue(timer.isEndingThisEpisode(170_000));
        assertTrue(timer.isActive());

        chapters = Arrays.asList(
                new Chapter(0, "Intro", null, null),
                new Chapter(60_000, "Topic 1", null, null),
                new Chapter(120_000, "Outro", null, null));
        timer.playbackPositionUpdate(new PlaybackPositionEvent(20_000, 180_000));
        assertFalse(timer.isEndingThisEpisode(160_000));
        assertTrue(timer.isActive());

        timer.playbackPositionUpdate(new PlaybackPositionEvent(60_000, 180_000));
        assertFalse(timer.isActive());
    }

    @Test
    public void handlesLargeChapterCountWithoutIntegerOverflow() {
        timer.start((long) Integer.MAX_VALUE + 5L);
        timer.playbackPositionUpdate(new PlaybackPositionEvent(10_000, 180_000));
        assertTrue(timer.isEndingThisEpisode(170_000));
        assertTrue(timer.isActive());
    }
}
