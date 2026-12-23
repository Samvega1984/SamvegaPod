package de.danoeh.antennapod.storage.database;

import de.danoeh.antennapod.model.feed.Feed;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class CustomFeedOrderTest {

    @Test
    public void ordersByCustomListThenAlphabetically() {
        Feed feedA = createFeed(1L, "Alpha");
        Feed feedB = createFeed(2L, "Beta");
        Feed feedC = createFeed(3L, "Gamma");
        Feed feedD = createFeed(4L, "Delta");
        List<Feed> feeds = Arrays.asList(feedA, feedB, feedC, feedD);

        Collections.sort(feeds, DBReader.buildCustomFeedOrderComparator(Arrays.asList(3L, 1L)));

        assertEquals(3L, feeds.get(0).getId());
        assertEquals(1L, feeds.get(1).getId());
        assertEquals(2L, feeds.get(2).getId());
        assertEquals(4L, feeds.get(3).getId());
    }

    @Test
    public void handlesNullTitlesForUnorderedFeeds() {
        Feed feedNull = createFeed(1L, null);
        Feed feedZ = createFeed(2L, "Zeta");
        List<Feed> feeds = Arrays.asList(feedNull, feedZ);

        Collections.sort(feeds, DBReader.buildCustomFeedOrderComparator(Collections.emptyList()));

        assertEquals(2L, feeds.get(0).getId());
        assertEquals(1L, feeds.get(1).getId());
    }

    private static Feed createFeed(long id, String title) {
        Feed feed = new Feed("https://example.com/feed" + id + ".xml", null, title);
        feed.setId(id);
        return feed;
    }
}
