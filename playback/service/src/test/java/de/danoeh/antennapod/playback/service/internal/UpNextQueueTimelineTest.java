package de.danoeh.antennapod.playback.service.internal;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Timeline;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.util.Util;
import com.google.common.collect.ImmutableList;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@UnstableApi
public class UpNextQueueTimelineTest {
    @Test
    public void extendsSingleWindowTimelineWithUpcomingItems() {
        MediaItem current = itemWithDuration("10", 60_000L);
        Timeline base = singleWindowTimeline(current, 60_000L);
        ImmutableList<MediaItem> upcoming = ImmutableList.of(
                itemWithDuration("11", 120_000L),
                itemWithDuration("12", 180_000L),
                itemWithDuration("13", 0L));

        UpNextQueueTimeline timeline = new UpNextQueueTimeline(base, upcoming);
        assertEquals(4, timeline.getWindowCount());
        assertEquals(4, timeline.getPeriodCount());

        Timeline.Window window = new Timeline.Window();
        timeline.getWindow(0, window);
        assertEquals("10", window.mediaItem.mediaId);
        assertEquals(0, window.firstPeriodIndex);
        assertEquals(0, window.lastPeriodIndex);

        timeline.getWindow(1, window);
        assertEquals("11", window.mediaItem.mediaId);
        assertEquals(Util.msToUs(120_000L), window.durationUs);

        timeline.getWindow(2, window);
        assertEquals("12", window.mediaItem.mediaId);
        assertEquals(Util.msToUs(180_000L), window.durationUs);

        timeline.getWindow(3, window);
        assertEquals("13", window.mediaItem.mediaId);
        assertEquals(C.TIME_UNSET, window.durationUs);

        assertEquals(0, timeline.getIndexOfPeriod("10"));
        assertEquals(1, timeline.getIndexOfPeriod("11"));
        assertEquals(3, timeline.getIndexOfPeriod("13"));
        assertEquals(C.INDEX_UNSET, timeline.getIndexOfPeriod("999"));
        assertEquals("10", timeline.getUidOfPeriod(0));
        assertEquals("12", timeline.getUidOfPeriod(2));
    }

    @Test
    public void delegatesTransparentlyWhenUpcomingEmpty() {
        MediaItem current = itemWithDuration("10", 60_000L);
        Timeline base = singleWindowTimeline(current, 60_000L);
        UpNextQueueTimeline timeline = new UpNextQueueTimeline(base, ImmutableList.of());
        assertEquals(1, timeline.getWindowCount());
        assertEquals(1, timeline.getPeriodCount());
        assertEquals("10", timeline.getUidOfPeriod(0));
    }

    @Test
    public void doesNotExtendWhenBasePeriodCountIsNotOne() {
        MediaItem current = itemWithDuration("10", 60_000L);
        ImmutableList<MediaItem> upcoming = ImmutableList.of(itemWithDuration("11", 120_000L));

        UpNextQueueTimeline zeroPeriods = new UpNextQueueTimeline(
                singleWindowTimelineWithPeriods(current, 60_000L, 0), upcoming);
        assertEquals(1, zeroPeriods.getWindowCount());
        assertEquals(0, zeroPeriods.getPeriodCount());

        UpNextQueueTimeline twoPeriods = new UpNextQueueTimeline(
                singleWindowTimelineWithPeriods(current, 60_000L, 2), upcoming);
        assertEquals(1, twoPeriods.getWindowCount());
        assertEquals(2, twoPeriods.getPeriodCount());
    }

    private static MediaItem itemWithDuration(String id, long durationMs) {
        MediaMetadata.Builder metadata = new MediaMetadata.Builder().setTitle("Ep " + id);
        if (durationMs > 0) {
            metadata.setDurationMs(durationMs);
        }
        return new MediaItem.Builder()
                .setMediaId(id)
                .setMediaMetadata(metadata.build())
                .build();
    }

    private static Timeline singleWindowTimeline(MediaItem item, long durationMs) {
        return singleWindowTimelineWithPeriods(item, durationMs, 1);
    }

    private static Timeline singleWindowTimelineWithPeriods(MediaItem item, long durationMs, int periodCount) {
        return new Timeline() {
            @Override
            public int getWindowCount() {
                return 1;
            }

            @Override
            public Window getWindow(int windowIndex, Window window, long defaultPositionProjectionUs) {
                return window.set(item.mediaId, item, null, C.TIME_UNSET, C.TIME_UNSET, C.TIME_UNSET,
                        true, false, null, 0, Util.msToUs(durationMs), 0, Math.max(0, periodCount - 1), 0);
            }

            @Override
            public int getPeriodCount() {
                return periodCount;
            }

            @Override
            public Period getPeriod(int periodIndex, Period period, boolean setIds) {
                Object id = setIds ? item.mediaId : null;
                return period.set(id, id, 0, Util.msToUs(durationMs), 0);
            }

            @Override
            public int getIndexOfPeriod(Object uid) {
                return item.mediaId.equals(uid) ? 0 : C.INDEX_UNSET;
            }

            @Override
            public Object getUidOfPeriod(int periodIndex) {
                return item.mediaId;
            }
        };
    }
}
