package de.danoeh.antennapod.playback.service.internal;

import androidx.annotation.NonNull;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Timeline;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.util.Util;
import com.google.common.collect.ImmutableList;

@UnstableApi
public final class UpNextQueueTimeline extends Timeline {
    private final Timeline baseTimeline;
    private final ImmutableList<MediaItem> upcomingItems;

    public UpNextQueueTimeline(@NonNull Timeline baseTimeline, @NonNull ImmutableList<MediaItem> upcomingItems) {
        this.baseTimeline = baseTimeline;
        this.upcomingItems = upcomingItems;
    }

    private boolean isExtended() {
        return baseTimeline.getWindowCount() == 1
                && baseTimeline.getPeriodCount() == 1
                && !upcomingItems.isEmpty();
    }

    @Override
    public int getWindowCount() {
        return isExtended() ? 1 + upcomingItems.size() : baseTimeline.getWindowCount();
    }

    @NonNull
    @Override
    public Window getWindow(int windowIndex, @NonNull Window window, long defaultPositionProjectionUs) {
        if (!isExtended()) {
            return baseTimeline.getWindow(windowIndex, window, defaultPositionProjectionUs);
        }
        if (windowIndex == 0) {
            baseTimeline.getWindow(0, window, defaultPositionProjectionUs);
            window.firstPeriodIndex = 0;
            window.lastPeriodIndex = 0;
            return window;
        }
        MediaItem item = upcomingItems.get(windowIndex - 1);
        Long durationMs = item.mediaMetadata.durationMs;
        long durationUs = durationMs != null && durationMs > 0 ? Util.msToUs(durationMs) : C.TIME_UNSET;
        return window.set(
                item.mediaId,
                item,
                null,
                C.TIME_UNSET,
                C.TIME_UNSET,
                C.TIME_UNSET,
                true,
                false,
                null,
                0,
                durationUs,
                windowIndex,
                windowIndex,
                0);
    }

    @Override
    public int getPeriodCount() {
        return isExtended() ? 1 + upcomingItems.size() : baseTimeline.getPeriodCount();
    }

    @NonNull
    @Override
    public Period getPeriod(int periodIndex, @NonNull Period period, boolean setIds) {
        if (!isExtended()) {
            return baseTimeline.getPeriod(periodIndex, period, setIds);
        }
        if (periodIndex == 0) {
            return baseTimeline.getPeriod(0, period, setIds);
        }
        MediaItem item = upcomingItems.get(periodIndex - 1);
        Object id = setIds ? item.mediaId : null;
        Long durationMs = item.mediaMetadata.durationMs;
        long durationUs = durationMs != null && durationMs > 0 ? Util.msToUs(durationMs) : C.TIME_UNSET;
        return period.set(id, id, periodIndex, durationUs, 0);
    }

    @Override
    public int getIndexOfPeriod(@NonNull Object uid) {
        if (!isExtended()) {
            return baseTimeline.getIndexOfPeriod(uid);
        }
        int baseIndex = baseTimeline.getIndexOfPeriod(uid);
        if (baseIndex != C.INDEX_UNSET) {
            return baseIndex;
        }
        for (int i = 0; i < upcomingItems.size(); i++) {
            if (uid.equals(upcomingItems.get(i).mediaId)) {
                return 1 + i;
            }
        }
        return C.INDEX_UNSET;
    }

    @NonNull
    @Override
    public Object getUidOfPeriod(int periodIndex) {
        if (!isExtended() || periodIndex == 0) {
            return baseTimeline.getUidOfPeriod(periodIndex);
        }
        return upcomingItems.get(periodIndex - 1).mediaId;
    }
}
