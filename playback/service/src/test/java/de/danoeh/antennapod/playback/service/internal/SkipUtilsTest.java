package de.danoeh.antennapod.playback.service.internal;

import android.content.Context;
import androidx.media3.common.C;
import de.danoeh.antennapod.model.feed.Chapter;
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

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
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

    @Test
    public void parsesSkipKeywordsWithMixedSeparators() {
        List<String> parsed = SkipUtils.parseSkipKeywords(" Sponsor , AD; Promo\n\nOutro  ");
        assertEquals(Arrays.asList("sponsor", "ad", "promo", "outro"), parsed);
        assertTrue(SkipUtils.parseSkipKeywords("  , ; ").isEmpty());
    }

    @Test
    public void findsChapterSkipTargetAcrossConsecutiveAndTrailingMatches() {
        List<Chapter> chapters = Arrays.asList(
                new Chapter(0, "Intro", null, null),
                new Chapter(10_000, "Sponsor Read", null, null),
                new Chapter(30_000, "Ad Break", null, null),
                new Chapter(50_000, "Main Topic", null, null),
                new Chapter(100_000, "Outro", null, null));

        assertNull(SkipUtils.findChapterSkipTarget(chapters, 5_000, 120_000, "sponsor, ad, outro"));
        assertNull(SkipUtils.findChapterSkipTarget(chapters, 15_000, 120_000, "   "));

        SkipUtils.ChapterSkipTarget adSkip = SkipUtils.findChapterSkipTarget(
                chapters, 15_000, 120_000, "sponsor, ad");
        assertNotNull(adSkip);
        assertEquals(10_000, adSkip.matchedChapterStart);
        assertEquals(50_000, adSkip.targetPositionMs);
        assertEquals("Sponsor Read", adSkip.matchedChapterTitle);

        SkipUtils.ChapterSkipTarget outroSkip = SkipUtils.findChapterSkipTarget(
                chapters, 102_000, 120_000, "outro");
        assertNotNull(outroSkip);
        assertEquals(100_000, outroSkip.matchedChapterStart);
        assertEquals(120_000, outroSkip.targetPositionMs);
    }

    @Test
    public void doesNotFalseMatchShortKeywordsInsideOtherWords() {
        List<Chapter> chapters = Arrays.asList(
                new Chapter(0, "Radio Headlines", null, null),
                new Chapter(20_000, "Reading & Leadership Advice", null, null),
                new Chapter(40_000, "Download Stats", null, null),
                new Chapter(60_000, "Reintroduce the Topic", null, null),
                new Chapter(80_000, "Ad Break", null, null),
                new Chapter(100_000, "[Ad]", null, null),
                new Chapter(120_000, "Mid-Ad", null, null),
                new Chapter(140_000, "Sponsored by Acme", null, null),
                new Chapter(160_000, "Main Show", null, null));

        assertNull(SkipUtils.findChapterSkipTarget(chapters, 5_000, 180_000, "ad, sponsor, intro"));
        assertNull(SkipUtils.findChapterSkipTarget(chapters, 25_000, 180_000, "ad, sponsor, intro"));
        assertNull(SkipUtils.findChapterSkipTarget(chapters, 45_000, 180_000, "ad, sponsor, intro"));
        assertNull(SkipUtils.findChapterSkipTarget(chapters, 65_000, 180_000, "ad, sponsor, intro"));

        SkipUtils.ChapterSkipTarget adSkip = SkipUtils.findChapterSkipTarget(
                chapters, 85_000, 180_000, "ad");
        assertNotNull(adSkip);
        assertEquals(140_000, adSkip.targetPositionMs);

        SkipUtils.ChapterSkipTarget sponsorSkip = SkipUtils.findChapterSkipTarget(
                chapters, 145_000, 180_000, "sponsor");
        assertNotNull(sponsorSkip);
        assertEquals(160_000, sponsorSkip.targetPositionMs);
    }
}
