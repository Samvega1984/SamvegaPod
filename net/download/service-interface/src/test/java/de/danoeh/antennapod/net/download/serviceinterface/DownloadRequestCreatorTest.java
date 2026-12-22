package de.danoeh.antennapod.net.download.serviceinterface;

import de.danoeh.antennapod.model.download.DownloadRequest;
import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.File;
import java.io.IOException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class DownloadRequestCreatorTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Before
    public void setUp() {
        UserPreferences.init(RuntimeEnvironment.getApplication());
    }

    private FeedMedia createMedia() {
        Feed feed = new Feed("https://example.com/feed.xml", null, "TestFeed");
        FeedItem item = new FeedItem(1, "Episode1", "guid-1", "https://example.com/ep1",
                null, FeedItem.UNPLAYED, feed);
        FeedMedia media = new FeedMedia(1, item, 0, 0, 0, "audio/mpeg", null,
                "https://example.com/ep1.mp3", 0, null, 0, 0);
        item.setMedia(media);
        return media;
    }

    @Test
    public void resumesPartialFileInsideCurrentDataFolder() throws IOException {
        File currentFolder = temporaryFolder.newFolder("current");
        UserPreferences.setDataFolder(currentFolder.getAbsolutePath());

        File mediaDir = new File(currentFolder, "media/TestFeed");
        assertTrue(mediaDir.mkdirs());
        File partialFile = new File(mediaDir, "partial.mp3");
        assertTrue(partialFile.createNewFile());

        FeedMedia media = createMedia();
        media.setLocalFileUrl(partialFile.getAbsolutePath());
        media.setDownloaded(false, 0);

        DownloadRequest request = DownloadRequestCreator.create(media).build();

        assertEquals(partialFile.getAbsolutePath(), request.getDestination());
        assertTrue(partialFile.exists());
    }

    @Test
    public void startsNewDownloadInNewDataFolderAndDeletesStalePartialFile() throws IOException {
        File oldFolder = temporaryFolder.newFolder("old");
        File newFolder = temporaryFolder.newFolder("new");

        File oldMediaDir = new File(oldFolder, "media/TestFeed");
        assertTrue(oldMediaDir.mkdirs());
        File oldPartialFile = new File(oldMediaDir, "partial.mp3");
        assertTrue(oldPartialFile.createNewFile());

        UserPreferences.setDataFolder(newFolder.getAbsolutePath());

        FeedMedia media = createMedia();
        media.setLocalFileUrl(oldPartialFile.getAbsolutePath());
        media.setDownloaded(false, 0);

        DownloadRequest request = DownloadRequestCreator.create(media).build();
        String expectedPrefix = newFolder.getCanonicalPath() + File.separator;

        assertTrue(new File(request.getDestination()).getCanonicalPath().startsWith(expectedPrefix));
        assertFalse(oldPartialFile.exists());
    }

    @Test
    public void doesNotTreatPrefixCollidingFolderAsCurrentDataFolder() throws IOException {
        File currentFolder = temporaryFolder.newFolder("data");
        File siblingFolder = temporaryFolder.newFolder("data2");

        File siblingMediaDir = new File(siblingFolder, "media/TestFeed");
        assertTrue(siblingMediaDir.mkdirs());
        File siblingPartialFile = new File(siblingMediaDir, "partial.mp3");
        assertTrue(siblingPartialFile.createNewFile());

        UserPreferences.setDataFolder(currentFolder.getAbsolutePath());

        FeedMedia media = createMedia();
        media.setLocalFileUrl(siblingPartialFile.getAbsolutePath());
        media.setDownloaded(false, 0);

        DownloadRequest request = DownloadRequestCreator.create(media).build();
        String expectedPrefix = currentFolder.getCanonicalPath() + File.separator;

        assertTrue(new File(request.getDestination()).getCanonicalPath().startsWith(expectedPrefix));
        assertFalse(siblingPartialFile.exists());
    }
}
