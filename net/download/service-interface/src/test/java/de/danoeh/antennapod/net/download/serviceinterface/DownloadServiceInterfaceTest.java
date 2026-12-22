package de.danoeh.antennapod.net.download.serviceinterface;

import de.danoeh.antennapod.model.download.DownloadStatus;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DownloadServiceInterfaceTest {

    @Test
    public void tracksActiveDownloadByMediaIdAfterUrlChanges() {
        DownloadServiceInterface service = new DownloadServiceInterfaceStub();
        FeedItem item = new FeedItem();
        FeedMedia media = new FeedMedia(item, "https://example.com/ep1.mp3?token=old", 100, "audio/mpeg");
        media.setId(42L);
        item.setMedia(media);

        Map<String, DownloadStatus> byUrl = new HashMap<>();
        byUrl.put("https://example.com/ep1.mp3?token=old", new DownloadStatus(DownloadStatus.STATE_RUNNING, 37));
        Map<Long, DownloadStatus> byMediaId = new HashMap<>();
        byMediaId.put(42L, new DownloadStatus(DownloadStatus.STATE_RUNNING, 37));
        service.setCurrentDownloads(byUrl, byMediaId);

        media.updateFromOther(new FeedMedia(item, "https://example.com/ep1.mp3?token=new", 100, "audio/mpeg"));
        assertTrue(service.isDownloadingEpisode(media));
        assertEquals(37, service.getProgress(media));
        assertFalse(service.isDownloadingEpisode(media.getDownloadUrl()));
    }

    @Test
    public void handlesNullMediaAndUrlsSafely() {
        DownloadServiceInterface service = new DownloadServiceInterfaceStub();
        assertFalse(service.isDownloadingEpisode((FeedMedia) null));
        assertFalse(service.isDownloadingEpisode((String) null));
        assertFalse(service.isEpisodeQueued((FeedMedia) null));
        assertFalse(service.isEpisodeQueued((String) null));
        assertEquals(-1, service.getProgress((FeedMedia) null));
    }
}
