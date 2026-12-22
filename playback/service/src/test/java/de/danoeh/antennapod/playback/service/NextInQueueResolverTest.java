package de.danoeh.antennapod.playback.service;

import android.content.Context;
import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.storage.database.FeedDatabaseWriter;
import de.danoeh.antennapod.storage.database.PodDBAdapter;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

@RunWith(RobolectricTestRunner.class)
public class NextInQueueResolverTest {
    private List<FeedItem> storedItems;

    @Before
    public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        UserPreferences.init(context);
        PodDBAdapter.init(context);
        PodDBAdapter.deleteDatabase();
        PodDBAdapter adapter = PodDBAdapter.getInstance();
        adapter.open();
        adapter.close();

        Feed feed = new Feed("https://example.com/feed.xml", null, "Test Feed");
        feed.setState(Feed.STATE_SUBSCRIBED);
        FeedItem item1 = createItem("Ep 1", "guid-1", 1000, feed, true);
        FeedItem item2 = createItem("Ep 2", "guid-2", 2000, feed, true);
        FeedItem item3 = createItem("Ep 3", "guid-3", 3000, feed, true);
        FeedItem itemNoMedia = createItem("No Media", "guid-4", 4000, feed, false);
        feed.setItems(Arrays.asList(item1, item2, item3, itemNoMedia));
        storedItems = FeedDatabaseWriter.updateFeed(context, feed, false).getItems();
    }

    @After
    public void tearDown() {
        PodDBAdapter.deleteDatabase();
    }

    private static FeedItem createItem(String title, String guid, long dateMs, Feed feed, boolean withMedia) {
        FeedItem item = new FeedItem(0, title, guid, "https://example.com/" + guid,
                new Date(dateMs), FeedItem.UNPLAYED, feed);
        if (withMedia) {
            item.setMedia(new FeedMedia(item, "https://example.com/" + guid + ".mp3", 0, "audio/mpeg"));
        }
        return item;
    }

    private void setQueue(List<FeedItem> queueItems) {
        PodDBAdapter adapter = PodDBAdapter.getInstance();
        adapter.open();
        adapter.setQueue(queueItems);
        adapter.close();
    }

    private FeedItem itemByGuid(String guid) {
        for (FeedItem item : storedItems) {
            if (guid.equals(item.getItemIdentifier())) {
                return item;
            }
        }
        throw new AssertionError("Missing item " + guid);
    }

    @Test
    public void returnsNextItemWhenCurrentIsInQueue() {
        FeedItem ep1 = itemByGuid("guid-1");
        FeedItem ep2 = itemByGuid("guid-2");
        setQueue(Arrays.asList(ep1, ep2));

        FeedItem next = Media3PlaybackService.findNextInQueue(ep1, true, false);

        assertNotNull(next);
        assertEquals(ep2.getId(), next.getId());
    }

    @Test
    public void returnsNullWhenCurrentIsLastInQueue() {
        FeedItem ep1 = itemByGuid("guid-1");
        FeedItem ep2 = itemByGuid("guid-2");
        setQueue(Arrays.asList(ep1, ep2));

        assertNull(Media3PlaybackService.findNextInQueue(ep2, true, false));
    }

    @Test
    public void fallsBackToFirstItemWithMediaWhenCurrentRemovedAndFollowQueueEnabled() {
        FeedItem removed = itemByGuid("guid-1");
        FeedItem noMedia = itemByGuid("guid-4");
        FeedItem ep2 = itemByGuid("guid-2");
        setQueue(Arrays.asList(noMedia, ep2));

        FeedItem next = Media3PlaybackService.findNextInQueue(removed, true, false);

        assertNotNull(next);
        assertEquals(ep2.getId(), next.getId());
    }

    @Test
    public void returnsNullWhenCurrentRemovedAndFollowQueueDisabledAndNotSkipped() {
        FeedItem removed = itemByGuid("guid-1");
        FeedItem ep2 = itemByGuid("guid-2");
        setQueue(Collections.singletonList(ep2));

        assertNull(Media3PlaybackService.findNextInQueue(removed, false, false));
    }

    @Test
    public void fallsBackToFirstItemWhenCurrentRemovedAndWasSkipped() {
        FeedItem removed = itemByGuid("guid-1");
        FeedItem ep2 = itemByGuid("guid-2");
        setQueue(Collections.singletonList(ep2));

        FeedItem next = Media3PlaybackService.findNextInQueue(removed, false, true);

        assertNotNull(next);
        assertEquals(ep2.getId(), next.getId());
    }

    @Test
    public void returnsNullWhenQueueIsEmpty() {
        FeedItem removed = itemByGuid("guid-1");
        setQueue(Collections.emptyList());

        assertNull(Media3PlaybackService.findNextInQueue(removed, true, true));
    }
}
