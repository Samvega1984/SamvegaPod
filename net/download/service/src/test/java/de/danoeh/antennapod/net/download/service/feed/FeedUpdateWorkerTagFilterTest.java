package de.danoeh.antennapod.net.download.service.feed;

import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedPreferences;
import de.danoeh.antennapod.model.feed.VolumeAdaptionSetting;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class FeedUpdateWorkerTagFilterTest {

    @Test
    public void filtersFeedsToSelectedTag() {
        Feed tagged = feedWithTag("News");
        Feed other = feedWithTag("Science");
        Feed untagged = new Feed("https://example.com/u.xml", null, "Untagged");
        List<Feed> list = new ArrayList<>(Arrays.asList(tagged, other, untagged));

        FeedUpdateWorker.filterFeedsForTag(list, "News");

        assertEquals(1, list.size());
        assertEquals(tagged, list.get(0));
    }

    @Test
    public void keepsAllFeedsForRootOrNullTag() {
        Feed a = feedWithTag("News");
        Feed b = feedWithTag("Science");
        List<Feed> list = new ArrayList<>(Arrays.asList(a, b));

        FeedUpdateWorker.filterFeedsForTag(list, FeedPreferences.TAG_ROOT);
        assertEquals(2, list.size());

        FeedUpdateWorker.filterFeedsForTag(list, null);
        assertEquals(2, list.size());

        FeedUpdateWorker.filterFeedsForTag(list, "");
        assertEquals(2, list.size());
    }

    private Feed feedWithTag(String tag) {
        Feed feed = new Feed("https://example.com/" + tag + ".xml", null, tag);
        FeedPreferences prefs = new FeedPreferences(0,
                FeedPreferences.AutoDownloadSetting.GLOBAL,
                FeedPreferences.AutoDeleteAction.GLOBAL,
                VolumeAdaptionSetting.OFF,
                FeedPreferences.NewEpisodesAction.GLOBAL,
                null, null);
        prefs.getTags().add(tag);
        feed.setPreferences(prefs);
        return feed;
    }
}
