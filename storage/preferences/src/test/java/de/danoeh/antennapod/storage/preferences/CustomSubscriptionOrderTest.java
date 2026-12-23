package de.danoeh.antennapod.storage.preferences;

import de.danoeh.antennapod.model.feed.FeedOrder;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
public class CustomSubscriptionOrderTest {

    @Test
    public void feedOrderCustomRoundTripsFromOrdinal() {
        assertEquals(FeedOrder.CUSTOM, FeedOrder.fromOrdinal(FeedOrder.CUSTOM.id));
    }

    @Test
    public void mergeCustomSubscriptionOrderReplacesFullOrderWhenUnfiltered() {
        List<Long> existing = Arrays.asList(1L, 2L, 3L);
        List<Long> visible = Arrays.asList(3L, 1L, 2L);
        assertEquals(Arrays.asList(3L, 1L, 2L),
                UserPreferences.mergeCustomSubscriptionOrder(existing, visible));
    }

    @Test
    public void mergeCustomSubscriptionOrderPreservesHiddenPositionsWhenFiltered() {
        List<Long> existing = Arrays.asList(1L, 2L, 3L, 4L, 5L);
        List<Long> visible = Arrays.asList(4L, 2L);
        assertEquals(Arrays.asList(1L, 4L, 3L, 2L, 5L),
                UserPreferences.mergeCustomSubscriptionOrder(existing, visible));
    }

    @Test
    public void mergeCustomSubscriptionOrderPlacesNewFeedAtDraggedPosition() {
        List<Long> existing = Arrays.asList(1L, 2L, 3L);
        List<Long> visible = Arrays.asList(4L, 1L, 2L);
        assertEquals(Arrays.asList(4L, 1L, 3L, 2L),
                UserPreferences.mergeCustomSubscriptionOrder(existing, visible));
    }

    @Test
    public void mergeCustomSubscriptionOrderAdoptsVisibleWhenExistingEmpty() {
        List<Long> visible = Arrays.asList(10L, 20L, 30L);
        assertEquals(visible,
                UserPreferences.mergeCustomSubscriptionOrder(Collections.emptyList(), visible));
    }
}
