package de.danoeh.antennapod.playback.service.internal;

import android.content.Context;
import androidx.media3.common.C;
import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.model.feed.FeedPreferences;
import de.danoeh.antennapod.model.feed.VolumeAdaptionSetting;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class SkipUtilsTest {
    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
    }

    private FeedMedia createMediaWithSkipEnding(int skipEndingSeconds) {
        Feed feed = new Feed("https://example.com/feed.xml", null, "Test Feed");
        FeedPreferences prefs = new FeedPreferences(1, FeedPreferences.AutoDownloadSetting.GLOBAL,
                FeedPreferences.AutoDeleteAction.GLOBAL, VolumeAdaptionSetting.OFF,
                FeedPreferences.NewEpisodesAction.GLOBAL, null, null);
        prefs.setFeedSkipEnding(skipEndingSeconds);
        feed.setPreferences(prefs);

        FeedItem item = new FeedItem(1, "Episode 1", "guid-1", "https://example.com/ep1",
                null, FeedItem.UNPLAYED, feed);
        FeedMedia media = new FeedMedia(item, "https://example.com/ep1.mp3", 0, "audio/mpeg");
        item.setMedia(media);
        return media;
    }

    @Test
    public void skipsWhenApproachingSkipEnding() {
        FeedMedia media = createMediaWithSkipEnding(10);

        assertTrue(SkipUtils.skipEndingIfNecessary(context, media, 48_500, 49_500, 60_000, 1.0f));
    }

    @Test
    public void skipsWhenSilenceSkippingJumpsAcrossThreshold() {
        FeedMedia media = createMediaWithSkipEnding(10);

        assertTrue(SkipUtils.skipEndingIfNecessary(context, media, 45_000, 55_000, 60_000, 1.0f));
    }

    @Test
    public void doesNotSkipWhenAlreadyPastThreshold() {
        FeedMedia media = createMediaWithSkipEnding(10);

        assertFalse(SkipUtils.skipEndingIfNecessary(context, media, 55_000, 56_000, 60_000, 1.0f));
    }

    @Test
    public void doesNotSkipWhenPreviousPositionUnsetAndPastThreshold() {
        FeedMedia media = createMediaWithSkipEnding(10);

        assertFalse(SkipUtils.skipEndingIfNecessary(context, media, C.TIME_UNSET, 55_000, 60_000, 1.0f));
    }

    @Test
    public void doesNotSkipWhenAtEnd() {
        FeedMedia media = createMediaWithSkipEnding(10);

        assertFalse(SkipUtils.skipEndingIfNecessary(context, media, 45_000, 60_000, 60_000, 1.0f));
    }

    @Test
    public void doesNotSkipWhenDisabledOrExceedsDuration() {
        FeedMedia disabled = createMediaWithSkipEnding(0);
        assertFalse(SkipUtils.skipEndingIfNecessary(context, disabled, 45_000, 55_000, 60_000, 1.0f));

        FeedMedia longerThanDuration = createMediaWithSkipEnding(60);
        assertFalse(SkipUtils.skipEndingIfNecessary(context, longerThanDuration, 45_000, 55_000, 60_000, 1.0f));
    }
}
