package de.danoeh.antennapod.playback.base;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.format.DateUtils;
import de.danoeh.antennapod.net.common.HttpCredentialEncoder;
import android.util.Log;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RawRes;
import androidx.media.utils.MediaConstants;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import com.bumptech.glide.Glide;
import com.google.common.collect.ImmutableList;
import de.danoeh.antennapod.model.feed.Chapter;
import de.danoeh.antennapod.model.feed.EmbeddedChapterImage;
import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.model.feed.FeedPreferences;
import de.danoeh.antennapod.system.utils.ThreadUtils;
import de.danoeh.antennapod.ui.episodes.ImageResourceUtils;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class MediaItemAdapter {
    private static final String TAG = "MediaItemAdapter";
    private static final long CHAPTER_ARTWORK_TIMEOUT_MS = 2000;
    public static final String MEDIA_ID_FEED_PREFIX = "FeedId:";
    public static final String MEDIA_ID_CHAPTER_PREFIX = "Chapter:";
    public static final String MEDIA_ID_CONFIRM_STREAMING = "confirm_streaming";
    public static final String KEY_STREAM_URL = "stream_url";
    public static final String KEY_ARTWORK_URL = "artwork_url";
    public static final String KEY_AUTHORIZATION_HEADER = "authorization_header";
    public static final String EXTRA_DOWNLOAD_STATUS = "android.media.extra.DOWNLOAD_STATUS";
    public static final long STATUS_NOT_DOWNLOADED = 0L;
    public static final long STATUS_DOWNLOADED = 2L;

    /**
     * Create a basic media item without attached metadata.
     * Should be used when initiating playback from outside the service.
     */
    public static MediaItem fromMediaIdStub(long mediaId) {
        MediaMetadata.Builder metadataBuilder = new MediaMetadata.Builder();
        metadataBuilder.setIsPlayable(true);
        metadataBuilder.setIsBrowsable(false);
        return new MediaItem.Builder()
                .setMediaId(String.valueOf(mediaId))
                .setMediaMetadata(metadataBuilder.build())
                .build();
    }

    /**
     * Create a media item and load all its metadata, including cover art using Glide.
     * Do NOT use this method on the main thread.
     */
    public static MediaItem fromPlayable(Context context, FeedMedia playable, boolean forBrowse) {
        return fromPlayable(context, playable, forBrowse, false);
    }

    public static MediaItem fromPlayable(Context context, FeedMedia playable,
                                         boolean forBrowse, boolean hideFeedTitle) {
        ThreadUtils.assertNotMainThread();
        MediaMetadata.Builder metadataBuilder = new MediaMetadata.Builder();
        metadataBuilder.setTitle(playable.getEpisodeTitle());
        metadataBuilder.setIsPlayable(true);
        metadataBuilder.setIsBrowsable(false);
        metadataBuilder.setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE);
        metadataBuilder.setArtist(playable.getFeedTitle());
        if (forBrowse) {
            metadataBuilder.setSubtitle(buildBrowseSubtitle(context, playable, hideFeedTitle));
        } else {
            metadataBuilder.setSubtitle(playable.getFeedTitle());
        }
        int duration = playable.getDuration();
        if (duration > 0) {
            metadataBuilder.setDurationMs((long) duration);
        }
        if (!forBrowse) {
            int iconSize = (int) (128 * context.getResources().getDisplayMetrics().density);
            Bitmap bitmap = loadArtworkBitmap(context, playable, iconSize);
            if (bitmap != null) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                bitmap.compress(Bitmap.CompressFormat.JPEG, 80, bos);
                // media3 prefers artworkData over artworkUri for local playback.
                // Chromecast ignores artworkData and needs artworkUri.
                metadataBuilder.setArtworkData(bos.toByteArray(), MediaMetadata.PICTURE_TYPE_FRONT_COVER);
            }
        }
        String artworkLocation = ImageResourceUtils.getEpisodeListImageLocation(playable);
        if (forBrowse) {
            String browseArtworkUrl = artworkLocation;
            if (TextUtils.isEmpty(browseArtworkUrl) && playable.getItem() != null
                    && playable.getItem().getFeed() != null) {
                browseArtworkUrl = playable.getItem().getFeed().getImageUrl();
            }
            Uri providerUri = ArtworkContentProvider.buildArtworkUri(context, browseArtworkUrl);
            if (providerUri != null) {
                metadataBuilder.setArtworkUri(providerUri);
            }
        } else if (artworkLocation != null && artworkLocation.startsWith("http")) {
            metadataBuilder.setArtworkUri(Uri.parse(artworkLocation));
        }
        Bundle extras = new Bundle();
        extras.putString(KEY_STREAM_URL, playable.getStreamUrl());
        extras.putLong(EXTRA_DOWNLOAD_STATUS,
                playable.localFileAvailable() ? STATUS_DOWNLOADED : STATUS_NOT_DOWNLOADED);
        FeedItem item = playable.getItem();
        int position = Math.max(0, playable.getPosition());
        if (item != null && item.isPlayed()) {
            extras.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_COMPLETION_STATUS,
                    MediaConstants.DESCRIPTION_EXTRAS_VALUE_COMPLETION_STATUS_FULLY_PLAYED);
            extras.putDouble(MediaConstants.DESCRIPTION_EXTRAS_KEY_COMPLETION_PERCENTAGE, 1.0);
        } else if (position > 0 && duration > 0) {
            double progress = Math.min(1.0, Math.max(0.0, (double) position / duration));
            extras.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_COMPLETION_STATUS,
                    MediaConstants.DESCRIPTION_EXTRAS_VALUE_COMPLETION_STATUS_PARTIALLY_PLAYED);
            extras.putDouble(MediaConstants.DESCRIPTION_EXTRAS_KEY_COMPLETION_PERCENTAGE, progress);
        } else {
            extras.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_COMPLETION_STATUS,
                    MediaConstants.DESCRIPTION_EXTRAS_VALUE_COMPLETION_STATUS_NOT_PLAYED);
            extras.putDouble(MediaConstants.DESCRIPTION_EXTRAS_KEY_COMPLETION_PERCENTAGE, 0.0);
        }
        metadataBuilder.setExtras(extras);
        String localPlaybackUri;
        if (playable.localFileAvailable()) {
            localPlaybackUri = playable.getLocalFileUrl();
        } else {
            localPlaybackUri = playable.getStreamUrl();
        }
        Bundle requestExtras = new Bundle();
        if (!playable.localFileAvailable()) {
            if (playable.getItem() != null && playable.getItem().getFeed() != null) {
                FeedPreferences prefs = playable.getItem().getFeed().getPreferences();
                if (prefs != null && !TextUtils.isEmpty(prefs.getUsername())
                        && !TextUtils.isEmpty(prefs.getPassword())) {
                    requestExtras.putString(KEY_AUTHORIZATION_HEADER,
                            HttpCredentialEncoder.encode(prefs.getUsername(), prefs.getPassword(), "ISO-8859-1"));
                }
            }
        }
        return new MediaItem.Builder()
                .setUri(localPlaybackUri != null ? Uri.parse(localPlaybackUri) : null)
                .setMediaId(String.valueOf(playable.getId()))
                .setMediaMetadata(metadataBuilder.build())
                .setRequestMetadata(new MediaItem.RequestMetadata.Builder()
                        .setExtras(requestExtras)
                        .build())
                .build();
    }

    public static String buildNowPlayingSubtitle(@NonNull FeedMedia playable, int chapterIndex) {
        String base = playable.getFeedTitle();
        List<Chapter> chapters = playable.getChapters();
        if (chapters != null && chapterIndex >= 0 && chapterIndex < chapters.size()) {
            String chapterTitle = chapters.get(chapterIndex).getTitle();
            if (!TextUtils.isEmpty(chapterTitle)) {
                return !TextUtils.isEmpty(base) ? base + " • " + chapterTitle : chapterTitle;
            }
        }
        return base != null ? base : "";
    }

    public static MediaItem withChapterArtwork(Context context, MediaItem item,
                                               FeedMedia playable, int chapterIndex) {
        return withChapterArtwork(context, item, playable, chapterIndex, true);
    }

    public static MediaItem withChapterArtwork(Context context, MediaItem item,
                                               FeedMedia playable, int chapterIndex,
                                               boolean includeChapterArtwork) {
        ThreadUtils.assertNotMainThread();
        MediaMetadata.Builder metadataBuilder = item.mediaMetadata.buildUpon()
                .setSubtitle(buildNowPlayingSubtitle(playable, chapterIndex));
        if (!includeChapterArtwork) {
            return item.buildUpon().setMediaMetadata(metadataBuilder.build()).build();
        }
        int iconSize = (int) (128 * context.getResources().getDisplayMetrics().density);
        Bitmap bitmap = loadChapterArtworkBitmap(context, playable, chapterIndex, iconSize);
        if (bitmap == null) {
            bitmap = loadArtworkBitmap(context, playable, iconSize);
        }
        String artworkLocation = ImageResourceUtils.getEpisodeListImageLocation(playable);
        Uri artworkUri = artworkLocation != null && artworkLocation.startsWith("http")
                ? Uri.parse(artworkLocation) : null;
        Bundle extras = item.mediaMetadata.extras != null ? new Bundle(item.mediaMetadata.extras) : new Bundle();
        if (artworkUri != null) {
            extras.putString(KEY_ARTWORK_URL, artworkUri.toString());
        } else {
            extras.remove(KEY_ARTWORK_URL);
        }
        metadataBuilder.setArtworkData(null, null)
                .setArtworkUri(artworkUri)
                .setExtras(extras);
        if (bitmap != null) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bitmap.compress(Bitmap.CompressFormat.JPEG, 80, bos);
            metadataBuilder.setArtworkData(bos.toByteArray(), MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                    .setArtworkUri(null);
        }
        return item.buildUpon().setMediaMetadata(metadataBuilder.build()).build();
    }

    private static Bitmap loadChapterArtworkBitmap(Context context, FeedMedia playable,
                                                   int chapterIndex, int iconSize) {
        List<Chapter> chapters = playable.getChapters();
        if (chapters == null || chapterIndex < 0 || chapterIndex >= chapters.size()
                || TextUtils.isEmpty(chapters.get(chapterIndex).getImageUrl())) {
            return null;
        }
        try {
            return Glide.with(context)
                    .asBitmap()
                    .load(EmbeddedChapterImage.getModelFor(playable, chapterIndex))
                    .submit(iconSize, iconSize)
                    .get(CHAPTER_ARTWORK_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (Exception exception) {
            Log.e(TAG, "Skipping to load chapter artwork bitmap: " + exception.getMessage());
            return null;
        }
    }

    private static Bitmap loadArtworkBitmap(Context context, FeedMedia playable, int iconSize) {
        try {
            String imageLocation = ImageResourceUtils.getEpisodeListImageLocation(playable);
            return Glide.with(context)
                    .asBitmap()
                    .onlyRetrieveFromCache(imageLocation != null && imageLocation.startsWith("http"))
                    .load(imageLocation)
                    .submit(iconSize, iconSize)
                    .get(500, TimeUnit.MILLISECONDS);
        } catch (Exception tr1) {
            // fall through to try feed image
        }
        if (playable.getItem() == null || playable.getItem().getFeed() == null) {
            return null;
        }
        String fallback = playable.getItem().getFeed().getImageUrl();
        if (fallback == null) {
            return null;
        }
        try {
            return Glide.with(context)
                    .asBitmap()
                    .onlyRetrieveFromCache(fallback.startsWith("http"))
                    .load(fallback)
                    .submit(iconSize, iconSize)
                    .get(500, TimeUnit.MILLISECONDS);
        } catch (Exception tr2) {
            Log.e(TAG, "Skipping to load artwork bitmap: " + tr2.getMessage());
        }
        return null;
    }

    private static String buildBrowseSubtitle(Context context, FeedMedia playable, boolean hideFeedTitle) {
        FeedItem item = playable.getItem();
        String prefix = null;
        if (hideFeedTitle) {
            if (item != null && item.getPubDate() != null) {
                prefix = DateUtils.formatDateTime(context, item.getPubDate().getTime(),
                        DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH);
            }
        } else {
            prefix = playable.getFeedTitle();
        }
        String timePart = null;
        int duration = playable.getDuration();
        int position = Math.max(0, playable.getPosition());
        boolean isPlayed = item != null && item.isPlayed();
        if (!isPlayed && position > 0 && duration > position) {
            timePart = context.getString(R.string.aa_time_left, formatDurationCompact(duration - position));
        } else if (duration > 0) {
            timePart = formatDurationCompact(duration);
        }
        if (!TextUtils.isEmpty(prefix) && !TextUtils.isEmpty(timePart)) {
            return prefix + " • " + timePart;
        } else if (!TextUtils.isEmpty(prefix)) {
            return prefix;
        } else if (!TextUtils.isEmpty(timePart)) {
            return timePart;
        }
        return playable.getFeedTitle();
    }

    private static String formatDurationCompact(long durationMs) {
        long totalMinutes = Math.max(1, Math.round(durationMs / 60000.0));
        if (totalMinutes >= 60) {
            long hours = totalMinutes / 60;
            long minutes = totalMinutes % 60;
            return minutes == 0 ? hours + "h" : hours + "h " + minutes + "m";
        }
        return totalMinutes + " min";
    }

    public static MediaItem fromFeed(Context context, Feed feed) {
        return fromFeed(context, feed, null);
    }

    public static MediaItem fromFeed(Context context, Feed feed, @Nullable String subtitleOverride) {
        MediaMetadata.Builder metadataBuilder = new MediaMetadata.Builder();
        metadataBuilder.setTitle(feed.getTitle());

        Uri providerUri = ArtworkContentProvider.buildArtworkUri(context, feed.getImageUrl());
        if (providerUri != null) {
            metadataBuilder.setArtworkUri(providerUri);
        }
        metadataBuilder.setSubtitle(subtitleOverride != null ? subtitleOverride : feed.getAuthor());
        metadataBuilder.setIsBrowsable(true);
        metadataBuilder.setIsPlayable(false);
        Bundle extras = new Bundle();
        extras.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM);
        metadataBuilder.setExtras(extras);
        return new MediaItem.Builder()
                .setMediaId(MEDIA_ID_FEED_PREFIX + feed.getId())
                .setMediaMetadata(metadataBuilder.build())
                .build();
    }

    public static MediaItem from(Context context, String id, String title,
                                 @DrawableRes int iconResId, @Nullable String subtitle) {
        return from(context, id, title, iconResId, subtitle, null);
    }

    public static MediaItem from(Context context, String id, String title,
                                 @DrawableRes int iconResId, @Nullable String subtitle,
                                 @Nullable Bundle extras) {
        Uri iconUri = new Uri.Builder()
                .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
                .authority(context.getResources().getResourcePackageName(iconResId))
                .appendPath(context.getResources().getResourceTypeName(iconResId))
                .appendPath(context.getResources().getResourceEntryName(iconResId))
                .build();

        MediaMetadata.Builder metadataBuilder = new MediaMetadata.Builder();
        metadataBuilder.setTitle(title);
        metadataBuilder.setArtworkUri(iconUri);
        if (subtitle != null) {
            metadataBuilder.setSubtitle(subtitle);
        }
        if (extras != null) {
            metadataBuilder.setExtras(extras);
        }
        metadataBuilder.setIsBrowsable(true);
        metadataBuilder.setIsPlayable(false);
        return new MediaItem.Builder()
                .setMediaId(id)
                .setMediaMetadata(metadataBuilder.build())
                .build();
    }

    public static MediaItem buildStreamingConfirmationItem(Context context,
                                                              @RawRes int audioResId,
                                                              String title, String description) {
        Uri uri = new Uri.Builder()
                .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
                .authority(context.getResources().getResourcePackageName(audioResId))
                .appendPath(context.getResources().getResourceTypeName(audioResId))
                .appendPath(context.getResources().getResourceEntryName(audioResId))
                .build();
        MediaMetadata metadata = new MediaMetadata.Builder()
                .setTitle(title)
                .setDescription(description)
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .build();
        return new MediaItem.Builder()
                .setMediaId(MEDIA_ID_CONFIRM_STREAMING)
                .setUri(uri)
                .setMediaMetadata(metadata)
                .build();
    }

    public static MediaItem withGroupTitle(@NonNull MediaItem item, @Nullable String groupTitle) {
        if (TextUtils.isEmpty(groupTitle)) {
            return item;
        }
        Bundle extras = item.mediaMetadata.extras != null ? new Bundle(item.mediaMetadata.extras) : new Bundle();
        extras.putString(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, groupTitle);
        MediaMetadata metadata = item.mediaMetadata.buildUpon().setExtras(extras).build();
        return item.buildUpon().setMediaMetadata(metadata).build();
    }

    public static MediaItem fromChapter(@NonNull Context context, long mediaId,
                                        @NonNull Chapter chapter, int index,
                                        @Nullable String artworkUrl) {
        String title = !TextUtils.isEmpty(chapter.getTitle())
                ? chapter.getTitle()
                : "Chapter " + (index + 1);
        MediaMetadata.Builder metadataBuilder = new MediaMetadata.Builder()
                .setTitle(title)
                .setSubtitle(formatChapterTimestamp(chapter.getStart()))
                .setIsPlayable(true)
                .setIsBrowsable(false);
        Uri providerUri = ArtworkContentProvider.buildArtworkUri(context, artworkUrl);
        if (providerUri != null) {
            metadataBuilder.setArtworkUri(providerUri);
        }
        return new MediaItem.Builder()
                .setMediaId(MEDIA_ID_CHAPTER_PREFIX + mediaId + ":" + Math.max(0L, chapter.getStart()))
                .setMediaMetadata(metadataBuilder.build())
                .build();
    }

    private static String formatChapterTimestamp(long startMs) {
        return DateUtils.formatElapsedTime(Math.max(0L, startMs) / 1000L);
    }

    public static ImmutableList<MediaItem> fromItemList(Context context, List<FeedItem> feedItems) {
        return fromItemList(context, feedItems, false);
    }

    public static ImmutableList<MediaItem> fromItemList(Context context, List<FeedItem> feedItems,
                                                        boolean hideFeedTitle) {
        ImmutableList.Builder<MediaItem> itemsBuilder = ImmutableList.builder();
        for (FeedItem item : feedItems) {
            FeedMedia media = item.getMedia();
            if (media != null && (media.localFileAvailable() || media.getStreamUrl() != null)) {
                itemsBuilder.add(fromPlayable(context, media, true, hideFeedTitle));
            }
        }
        return itemsBuilder.build();
    }
}
