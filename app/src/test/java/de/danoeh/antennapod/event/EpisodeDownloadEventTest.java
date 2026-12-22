package de.danoeh.antennapod.event;

import de.danoeh.antennapod.model.download.DownloadStatus;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public class EpisodeDownloadEventTest {

    @Test
    public void matchesItemByMediaIdAfterUrlChanges() {
        FeedItem item = new FeedItem();
        FeedMedia media = new FeedMedia(item, "https://example.com/ep1.mp3?token=old", 100, "audio/mpeg");
        media.setId(42L);
        item.setMedia(media);

        Map<String, DownloadStatus> byUrl = new HashMap<>();
        byUrl.put("https://example.com/ep1.mp3?token=old", new DownloadStatus(DownloadStatus.STATE_RUNNING, 37));
        Map<Long, DownloadStatus> byMediaId = new HashMap<>();
        byMediaId.put(42L, new DownloadStatus(DownloadStatus.STATE_RUNNING, 37));

        media.updateFromOther(new FeedMedia(item, "https://example.com/ep1.mp3?token=new", 100, "audio/mpeg"));

        EpisodeDownloadEvent event = new EpisodeDownloadEvent(byUrl, byMediaId);
        List<Integer> matches = event.getMatchingIndices(Collections.singletonList(item));
        assertEquals(Collections.singletonList(0), matches);
    }
}
