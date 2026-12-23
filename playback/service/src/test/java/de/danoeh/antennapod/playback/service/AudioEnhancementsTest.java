package de.danoeh.antennapod.playback.service;

import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.model.feed.FeedPreferences;
import de.danoeh.antennapod.model.feed.VolumeAdaptionSetting;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AudioEnhancementsTest {

    @Test
    public void computeVoiceBoostGainShapesSpeechBandsAndClamps() {
        assertEquals(-200, Media3PlaybackService.computeVoiceBoostGain(100_000, (short) -1500, (short) 1500));
        assertEquals(0, Media3PlaybackService.computeVoiceBoostGain(300_000, (short) -1500, (short) 1500));
        assertEquals(150, Media3PlaybackService.computeVoiceBoostGain(750_000, (short) -1500, (short) 1500));
        assertEquals(350, Media3PlaybackService.computeVoiceBoostGain(2_000_000, (short) -1500, (short) 1500));
        assertEquals(150, Media3PlaybackService.computeVoiceBoostGain(6_000_000, (short) -1500, (short) 1500));
        assertEquals(-100, Media3PlaybackService.computeVoiceBoostGain(12_000_000, (short) -1500, (short) 1500));

        assertEquals(200, Media3PlaybackService.computeVoiceBoostGain(2_000_000, (short) -100, (short) 200));
        assertEquals(-100, Media3PlaybackService.computeVoiceBoostGain(100_000, (short) -100, (short) 200));
    }

    @Test
    public void resolveEffectiveVolumeAdaptionPrefersFeedOverrideOverGlobal() {
        Feed feed = new Feed("https://example.com/feed.xml", null, "Test Feed");
        FeedPreferences prefs = new FeedPreferences(1, FeedPreferences.AutoDownloadSetting.GLOBAL,
                FeedPreferences.AutoDeleteAction.GLOBAL, VolumeAdaptionSetting.OFF,
                FeedPreferences.NewEpisodesAction.GLOBAL, null, null);
        feed.setPreferences(prefs);
        FeedItem item = new FeedItem(1, "Ep", "g1", "https://example.com/ep", null, FeedItem.UNPLAYED, feed);
        FeedMedia media = new FeedMedia(item, "https://example.com/ep.mp3", 0, "audio/mpeg");

        assertEquals(VolumeAdaptionSetting.MEDIUM_BOOST,
                Media3PlaybackService.resolveEffectiveVolumeAdaption(media, VolumeAdaptionSetting.MEDIUM_BOOST));

        prefs.setVolumeAdaptionSetting(VolumeAdaptionSetting.HEAVY_BOOST);
        assertEquals(VolumeAdaptionSetting.HEAVY_BOOST,
                Media3PlaybackService.resolveEffectiveVolumeAdaption(media, VolumeAdaptionSetting.LIGHT_BOOST));
        assertEquals(VolumeAdaptionSetting.LIGHT_BOOST,
                Media3PlaybackService.resolveEffectiveVolumeAdaption(null, VolumeAdaptionSetting.LIGHT_BOOST));
    }

    @Test
    public void resolveEffectiveVoiceBoostHandlesCarAutoEnableAndOverride() {
        assertFalse(Media3PlaybackService.resolveEffectiveVoiceBoost(false, false, false, null));
        assertTrue(Media3PlaybackService.resolveEffectiveVoiceBoost(true, false, false, null));
        assertFalse(Media3PlaybackService.resolveEffectiveVoiceBoost(false, true, false, null));
        assertTrue(Media3PlaybackService.resolveEffectiveVoiceBoost(false, true, true, null));
        assertFalse(Media3PlaybackService.resolveEffectiveVoiceBoost(false, true, true, Boolean.FALSE));
        assertTrue(Media3PlaybackService.resolveEffectiveVoiceBoost(false, false, true, Boolean.TRUE));
        assertFalse(Media3PlaybackService.resolveEffectiveVoiceBoost(false, false, false, Boolean.TRUE));
    }

    @Test
    public void resolveEffectiveVolumeAdaptionAppliesCarProfileAndRespectsFeedOverride() {
        Feed feed = new Feed("https://example.com/car.xml", null, "Car Feed");
        FeedPreferences prefs = new FeedPreferences(1, FeedPreferences.AutoDownloadSetting.GLOBAL,
                FeedPreferences.AutoDeleteAction.GLOBAL, VolumeAdaptionSetting.OFF,
                FeedPreferences.NewEpisodesAction.GLOBAL, null, null);
        feed.setPreferences(prefs);
        FeedItem item = new FeedItem(1, "Ep", "g1", "https://example.com/ep", null, FeedItem.UNPLAYED, feed);
        FeedMedia media = new FeedMedia(item, "https://example.com/ep.mp3", 0, "audio/mpeg");

        assertEquals(VolumeAdaptionSetting.OFF,
                Media3PlaybackService.resolveEffectiveVolumeAdaption(
                        media, VolumeAdaptionSetting.OFF, VolumeAdaptionSetting.MEDIUM_BOOST, false));
        assertEquals(VolumeAdaptionSetting.MEDIUM_BOOST,
                Media3PlaybackService.resolveEffectiveVolumeAdaption(
                        media, VolumeAdaptionSetting.OFF, VolumeAdaptionSetting.MEDIUM_BOOST, true));
        assertEquals(VolumeAdaptionSetting.LIGHT_BOOST,
                Media3PlaybackService.resolveEffectiveVolumeAdaption(
                        media, VolumeAdaptionSetting.LIGHT_BOOST, null, true));

        prefs.setVolumeAdaptionSetting(VolumeAdaptionSetting.HEAVY_BOOST);
        assertEquals(VolumeAdaptionSetting.HEAVY_BOOST,
                Media3PlaybackService.resolveEffectiveVolumeAdaption(
                        media, VolumeAdaptionSetting.OFF, VolumeAdaptionSetting.LIGHT_BOOST, true));
    }
}
