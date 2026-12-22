package de.danoeh.antennapod.event;

import androidx.annotation.Nullable;
import de.danoeh.antennapod.model.download.DownloadStatus;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class EpisodeDownloadEvent {
    private final Map<String, DownloadStatus> map;
    private final Map<Long, DownloadStatus> mediaIdMap;

    public EpisodeDownloadEvent(Map<String, DownloadStatus> map) {
        this(map, Collections.emptyMap());
    }

    public EpisodeDownloadEvent(Map<String, DownloadStatus> map, Map<Long, DownloadStatus> mediaIdMap) {
        this.map = map;
        this.mediaIdMap = mediaIdMap;
    }

    public Set<String> getUrls() {
        return map.keySet();
    }

    public Set<Long> getMediaIds() {
        return mediaIdMap.keySet();
    }

    public boolean containsMedia(@Nullable FeedMedia media) {
        if (media == null) {
            return false;
        }
        return mediaIdMap.containsKey(media.getId())
                || (media.getDownloadUrl() != null && map.containsKey(media.getDownloadUrl()));
    }

    public List<Integer> getMatchingIndices(List<FeedItem> items) {
        List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            FeedItem item = items.get(i);
            if (item != null && containsMedia(item.getMedia())) {
                indices.add(i);
            }
        }
        return indices;
    }

    public static int indexOfItemWithDownloadUrl(List<FeedItem> items, String downloadUrl) {
        for (int i = 0; i < items.size(); i++) {
            FeedItem item = items.get(i);
            if (item != null && item.getMedia() != null && item.getMedia().getDownloadUrl().equals(downloadUrl)) {
                return i;
            }
        }
        return -1;
    }
}
