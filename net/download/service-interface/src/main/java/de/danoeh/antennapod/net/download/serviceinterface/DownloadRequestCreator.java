package de.danoeh.antennapod.net.download.serviceinterface;

import android.util.Log;
import android.webkit.URLUtil;
import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;

import java.io.File;
import java.io.IOException;

/**
 * Creates download requests that can be sent to the DownloadService.
 */
public class DownloadRequestCreator {
    private static final String TAG = "DownloadRequestCreat";
    private static final String FEED_DOWNLOADPATH = "cache/";
    private static final String MEDIA_DOWNLOADPATH = "media/";

    public static DownloadRequestBuilder create(Feed feed) {
        File dest = new File(getFeedfilePath(), getFeedfileName(feed));
        if (dest.exists()) {
            boolean deleted = dest.delete();
            Log.d(TAG, "deleted" + dest.getPath() + ": " + deleted);
        }
        Log.d(TAG, "Requesting download of url " + feed.getDownloadUrl());

        String username = (feed.getPreferences() != null) ? feed.getPreferences().getUsername() : null;
        String password = (feed.getPreferences() != null) ? feed.getPreferences().getPassword() : null;

        return new DownloadRequestBuilder(dest.toString(), feed)
                .withAuthentication(username, password)
                .lastModified(feed.getLastModified());
    }

    public static DownloadRequestBuilder create(FeedMedia media) {
        boolean partiallyDownloadedFileExists = false;
        File dest;
        if (media.getLocalFileUrl() != null) {
            File existingFile = new File(media.getLocalFileUrl());
            if (existingFile.exists() && isInCurrentDataFolder(existingFile)) {
                partiallyDownloadedFileExists = true;
                dest = existingFile;
            } else {
                if (existingFile.exists() && !media.isDownloaded()) {
                    FileUtils.deleteQuietly(existingFile);
                }
                dest = new File(getMediafilePath(media), getMediafilename(media));
            }
        } else {
            dest = new File(getMediafilePath(media), getMediafilename(media));
        }

        if (dest.exists() && !partiallyDownloadedFileExists) {
            dest = findUnusedFile(dest);
        }
        Log.d(TAG, "Requesting download of url " + media.getDownloadUrl());

        String username = (media.getItem().getFeed().getPreferences() != null)
                ? media.getItem().getFeed().getPreferences().getUsername() : null;
        String password = (media.getItem().getFeed().getPreferences() != null)
                ? media.getItem().getFeed().getPreferences().getPassword() : null;

        return new DownloadRequestBuilder(dest.toString(), media)
                .withAuthentication(username, password);
    }

    private static boolean isInCurrentDataFolder(File file) {
        File dataFolder = UserPreferences.getDataFolder(null);
        if (dataFolder == null) {
            return false;
        }
        try {
            String filePath = file.getCanonicalPath();
            String folderPath = dataFolder.getCanonicalPath();
            if (!folderPath.endsWith(File.separator)) {
                folderPath = folderPath + File.separator;
            }
            return filePath.startsWith(folderPath);
        } catch (IOException e) {
            String filePath = file.getAbsolutePath();
            String folderPath = dataFolder.getAbsolutePath();
            if (!folderPath.endsWith(File.separator)) {
                folderPath = folderPath + File.separator;
            }
            return filePath.startsWith(folderPath);
        }
    }

    private static File findUnusedFile(File dest) {
        // find different name
        File newDest = null;
        for (int i = 1; i < Integer.MAX_VALUE; i++) {
            String newName = FilenameUtils.getBaseName(dest
                    .getName())
                    + "-"
                    + i
                    + FilenameUtils.EXTENSION_SEPARATOR
                    + FilenameUtils.getExtension(dest.getName());
            Log.d(TAG, "Testing filename " + newName);
            newDest = new File(dest.getParent(), newName);
            if (!newDest.exists()) {
                Log.d(TAG, "File doesn't exist yet. Using " + newName);
                break;
            }
        }
        return newDest;
    }

    private static String getFeedfilePath() {
        return UserPreferences.getDataFolder(FEED_DOWNLOADPATH).toString() + "/";
    }

    private static String getFeedfileName(Feed feed) {
        String filename = feed.getDownloadUrl();
        if (feed.getTitle() != null && !feed.getTitle().isEmpty()) {
            filename = feed.getTitle();
        }
        return "feed-" + FileNameGenerator.generateFileName(filename) + feed.getId();
    }

    private static String getMediafilePath(FeedMedia media) {
        String mediaPath = MEDIA_DOWNLOADPATH
                + FileNameGenerator.generateFileName(media.getItem().getFeed().getTitle());
        return UserPreferences.getDataFolder(mediaPath).toString() + "/";
    }

    private static String getMediafilename(FeedMedia media) {
        String titleBaseFilename = "";

        // Try to generate the filename by the item title
        if (media.getItem() != null && media.getItem().getTitle() != null) {
            String title = media.getItem().getTitle();
            titleBaseFilename = FileNameGenerator.generateFileName(title);
        }

        String urlBaseFilename = URLUtil.guessFileName(media.getDownloadUrl(), null, media.getMimeType());

        String baseFilename;
        if (!titleBaseFilename.equals("")) {
            baseFilename = titleBaseFilename;
        } else {
            baseFilename = urlBaseFilename;
        }
        final int filenameMaxLength = 220;
        if (baseFilename.length() > filenameMaxLength) {
            baseFilename = baseFilename.substring(0, filenameMaxLength);
        }
        return baseFilename + FilenameUtils.EXTENSION_SEPARATOR + media.getId()
                + FilenameUtils.EXTENSION_SEPARATOR + FilenameUtils.getExtension(urlBaseFilename);
    }
}
