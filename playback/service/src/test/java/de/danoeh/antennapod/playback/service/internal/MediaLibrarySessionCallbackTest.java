package de.danoeh.antennapod.playback.service.internal;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import androidx.media.utils.MediaConstants;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.CommandButton;
import androidx.media3.session.LibraryResult;
import androidx.media3.session.MediaLibraryService;
import androidx.media3.session.MediaSession;
import androidx.media3.session.SessionError;
import com.google.common.collect.ImmutableList;
import de.danoeh.antennapod.model.feed.Chapter;
import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.net.download.serviceinterface.AutoDownloadManager;
import de.danoeh.antennapod.net.sync.serviceinterface.SynchronizationQueue;
import de.danoeh.antennapod.net.sync.serviceinterface.SynchronizationQueueStub;
import de.danoeh.antennapod.playback.base.ArtworkContentProvider;
import de.danoeh.antennapod.playback.base.MediaItemAdapter;
import de.danoeh.antennapod.storage.database.DBWriter;
import de.danoeh.antennapod.storage.database.FeedDatabaseWriter;
import de.danoeh.antennapod.storage.database.PodDBAdapter;
import de.danoeh.antennapod.storage.preferences.PlaybackPreferences;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@RunWith(RobolectricTestRunner.class)
public class MediaLibrarySessionCallbackTest {
    private static final String EPISODE_TITLE = "Episode Title";
    private Context context;
    private MediaLibrarySessionCallback callback;
    private final MediaSession session = mock(MediaSession.class);
    private final MediaLibraryService.MediaLibrarySession librarySession =
            mock(MediaLibraryService.MediaLibrarySession.class);
    private final MediaSession.ControllerInfo controllerInfo = mock(MediaSession.ControllerInfo.class);

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        UserPreferences.init(context);
        PlaybackPreferences.init(context);
        PodDBAdapter.init(context);
        PodDBAdapter.deleteDatabase();
        SynchronizationQueue.setInstance(new SynchronizationQueueStub());
        AutoDownloadManager.setInstance(mock(AutoDownloadManager.class));
        callback = new MediaLibrarySessionCallback(context);
    }

    @After
    public void tearDown() {
        PodDBAdapter.tearDownTests();
    }

    @Test
    public void onSetMediaItemsStub() throws Exception {
        long mediaId = seedEpisode().getId();
        MediaItem browseItem = MediaItemAdapter.fromMediaIdStub(mediaId);
        MediaSession.MediaItemsWithStartPosition result = callback.onSetMediaItems(
                session, controllerInfo, Collections.singletonList(browseItem), C.INDEX_UNSET, C.TIME_UNSET)
                .get(5, TimeUnit.SECONDS);
        assertEquals(1, result.mediaItems.size());
        assertEquals(String.valueOf(mediaId), result.mediaItems.get(0).mediaId);
        assertEquals(EPISODE_TITLE, result.mediaItems.get(0).mediaMetadata.title);
    }

    @Test
    public void onSetMediaItemsStubWithStartPosition() throws Exception {
        long mediaId = seedEpisode().getId();
        MediaItem browseItem = MediaItemAdapter.fromMediaIdStub(mediaId);
        MediaSession.MediaItemsWithStartPosition result = callback.onSetMediaItems(
                session, controllerInfo, Collections.singletonList(browseItem), 0, 30000)
                .get(5, TimeUnit.SECONDS);
        assertEquals(1, result.mediaItems.size());
        assertEquals(30000, result.startPositionMs);
    }

    @Test
    public void onPlaybackResumption() throws Exception {
        FeedMedia media = seedEpisode();
        PlaybackPreferences.writeMediaPlaying(media);
        MediaSession.MediaItemsWithStartPosition result = callback.onPlaybackResumption(session, controllerInfo)
                .get(5, TimeUnit.SECONDS);
        assertEquals(1, result.mediaItems.size());
        assertEquals(String.valueOf(media.getId()), result.mediaItems.get(0).mediaId);
    }

    @Test
    public void onAndroidAutoVoiceSearchQuery() throws Exception {
        long mediaId = seedEpisode().getId();
        MediaItem searchItem = MediaItem.EMPTY.buildUpon()
                .setRequestMetadata(new MediaItem.RequestMetadata.Builder().setSearchQuery(EPISODE_TITLE).build())
                .build();
        MediaSession.MediaItemsWithStartPosition result = callback.onSetMediaItems(session, controllerInfo,
                Collections.singletonList(searchItem), C.INDEX_UNSET, C.TIME_UNSET).get(5, TimeUnit.SECONDS);
        assertEquals(1, result.mediaItems.size());
        assertEquals(String.valueOf(mediaId), result.mediaItems.get(0).mediaId);

        // No match: nothing to play
        searchItem = MediaItem.EMPTY.buildUpon()
                .setRequestMetadata(new MediaItem.RequestMetadata.Builder().setSearchQuery("Unrelated").build())
                .build();
        result = callback.onSetMediaItems(session, controllerInfo,
                Collections.singletonList(searchItem), C.INDEX_UNSET, C.TIME_UNSET).get(5, TimeUnit.SECONDS);
        assertEquals(0, result.mediaItems.size());

        // Empty query ("play something"): fall back to playing something rather than nothing, per
        // Android Auto/Assistant voice action guidelines.
        searchItem = MediaItem.EMPTY.buildUpon()
                .setRequestMetadata(new MediaItem.RequestMetadata.Builder().setSearchQuery("").build())
                .build();
        result = callback.onSetMediaItems(session, controllerInfo,
                Collections.singletonList(searchItem), C.INDEX_UNSET, C.TIME_UNSET).get(5, TimeUnit.SECONDS);
        assertEquals(1, result.mediaItems.size());
        assertEquals(String.valueOf(mediaId), result.mediaItems.get(0).mediaId);
    }

    @Test
    @UnstableApi
    public void onGetLibraryRootUsesIntegerContentStyleExtras() throws Exception {
        LibraryResult<MediaItem> result = callback.onGetLibraryRoot(librarySession, controllerInfo, null)
                .get(5, TimeUnit.SECONDS);
        assertNotNull(result.params);
        Bundle extras = result.params.extras;
        assertEquals(MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                extras.getInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_BROWSABLE));
        assertEquals(MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                extras.getInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_PLAYABLE));
        assertTrue(extras.getBoolean(MediaConstants.BROWSER_SERVICE_EXTRAS_KEY_SEARCH_SUPPORTED));
    }

    @Test
    public void rootTabsDefaultToSubscriptionsFirstAndRespectCustomOrder() throws Exception {
        LibraryResult<ImmutableList<MediaItem>> defaults = callback.onGetChildren(
                librarySession, controllerInfo, MediaLibrarySessionCallback.MEDIA_ID_ROOT, 0, 20, null)
                .get(5, TimeUnit.SECONDS);
        assertNotNull(defaults.value);
        assertEquals(4, defaults.value.size());
        assertEquals(MediaLibrarySessionCallback.MEDIA_ID_SUBSCRIPTIONS, defaults.value.get(0).mediaId);
        assertEquals(MediaLibrarySessionCallback.MEDIA_ID_QUEUE, defaults.value.get(1).mediaId);
        assertEquals(MediaLibrarySessionCallback.MEDIA_ID_DOWNLOADS, defaults.value.get(2).mediaId);
        assertEquals(MediaLibrarySessionCallback.MEDIA_ID_EPISODES, defaults.value.get(3).mediaId);

        UserPreferences.setAndroidAutoTabOrder(
                Arrays.asList(UserPreferences.AA_TAB_EPISODES, UserPreferences.AA_TAB_CONTINUE_LISTENING,
                        UserPreferences.AA_TAB_HOME),
                Arrays.asList(UserPreferences.AA_TAB_FAVORITES, UserPreferences.AA_TAB_INBOX,
                        UserPreferences.AA_TAB_SUBSCRIPTIONS, UserPreferences.AA_TAB_QUEUE,
                        UserPreferences.AA_TAB_DOWNLOADS));
        LibraryResult<ImmutableList<MediaItem>> custom = callback.onGetChildren(
                librarySession, controllerInfo, MediaLibrarySessionCallback.MEDIA_ID_ROOT, 0, 20, null)
                .get(5, TimeUnit.SECONDS);
        assertNotNull(custom.value);
        assertEquals(5, custom.value.size());
        assertEquals(MediaLibrarySessionCallback.MEDIA_ID_FAVORITES, custom.value.get(0).mediaId);
        assertEquals(MediaLibrarySessionCallback.MEDIA_ID_INBOX, custom.value.get(1).mediaId);
        assertEquals(MediaLibrarySessionCallback.MEDIA_ID_SUBSCRIPTIONS, custom.value.get(2).mediaId);
    }

    @Test
    public void subscriptionsRespectGridToggleCustomOrderAndUnplayedSubtitles() throws Exception {
        Feed feedA = seedFeedWithEpisodes("Alpha Show", "a", 1, false);
        Feed feedB = seedFeedWithEpisodes("Beta Show", "b", 2, false);
        Feed feedC = seedFeedWithEpisodes("Gamma Show", "c", 1, true);

        UserPreferences.setAndroidAutoSubscriptionsGrid(true);
        LibraryResult<ImmutableList<MediaItem>> rootGrid = callback.onGetChildren(
                librarySession, controllerInfo, MediaLibrarySessionCallback.MEDIA_ID_ROOT, 0, 20, null)
                .get(5, TimeUnit.SECONDS);
        assertEquals(MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                rootGrid.value.get(0).mediaMetadata.extras.getInt(
                        MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_BROWSABLE));

        UserPreferences.setAndroidAutoSubscriptionsGrid(false);
        LibraryResult<ImmutableList<MediaItem>> rootList = callback.onGetChildren(
                librarySession, controllerInfo, MediaLibrarySessionCallback.MEDIA_ID_ROOT, 0, 20, null)
                .get(5, TimeUnit.SECONDS);
        assertEquals(MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                rootList.value.get(0).mediaMetadata.extras.getInt(
                        MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_BROWSABLE));

        UserPreferences.setAndroidAutoSubscriptionOrderMode(UserPreferences.AA_SUB_ORDER_ALPHABETICAL);
        ImmutableList<MediaItem> alpha = callback.onGetChildren(
                librarySession, controllerInfo, MediaLibrarySessionCallback.MEDIA_ID_SUBSCRIPTIONS, 0, 20, null)
                .get(5, TimeUnit.SECONDS).value;
        assertEquals("Alpha Show", alpha.get(0).mediaMetadata.title.toString());
        assertEquals("1 unplayed", alpha.get(0).mediaMetadata.subtitle.toString());
        assertEquals("2 unplayed", alpha.get(1).mediaMetadata.subtitle.toString());
        assertEquals("All played", alpha.get(2).mediaMetadata.subtitle.toString());

        UserPreferences.setAndroidAutoCustomSubscriptionOrder(Arrays.asList(feedC.getId(), feedA.getId(), feedB.getId()));
        UserPreferences.setAndroidAutoSubscriptionOrderMode(UserPreferences.AA_SUB_ORDER_CUSTOM);
        ImmutableList<MediaItem> custom = callback.onGetChildren(
                librarySession, controllerInfo, MediaLibrarySessionCallback.MEDIA_ID_SUBSCRIPTIONS, 0, 20, null)
                .get(5, TimeUnit.SECONDS).value;
        assertEquals("Gamma Show", custom.get(0).mediaMetadata.title.toString());
        assertEquals("Alpha Show", custom.get(1).mediaMetadata.title.toString());
        assertEquals("Beta Show", custom.get(2).mediaMetadata.title.toString());
    }

    @Test
    public void episodeBrowseMetadataIncludesCompletionDownloadDurationAndFiltersPlayed() throws Exception {
        Feed feed = new Feed("https://example.com/meta.xml", null, "Meta Podcast");
        feed.setItems(new ArrayList<>());

        FeedItem unplayed = new FeedItem();
        unplayed.setItemIdentifier("ep-unplayed");
        unplayed.setTitle("Unplayed");
        unplayed.setPubDate(new Date(1700000000000L));
        unplayed.setNew();
        unplayed.addTag(FeedItem.TAG_FAVORITE);
        FeedMedia unplayedMedia = new FeedMedia(unplayed, "https://example.com/1.mp3", 100, "audio/mpeg");
        unplayedMedia.setDuration(600000);
        unplayedMedia.setPosition(0);
        unplayed.setMedia(unplayedMedia);
        unplayed.setFeed(feed);

        FeedItem partial = new FeedItem();
        partial.setItemIdentifier("ep-partial");
        partial.setTitle("Partial");
        partial.setPubDate(new Date(1700000001000L));
        partial.setPlayed(false);
        FeedMedia partialMedia = new FeedMedia(partial, "https://example.com/2.mp3", 100, "audio/mpeg");
        partialMedia.setDuration(600000);
        partialMedia.setPosition(300000);
        partial.setMedia(partialMedia);
        partial.setFeed(feed);

        FeedItem played = new FeedItem();
        played.setItemIdentifier("ep-played");
        played.setTitle("Played");
        played.setPubDate(new Date(1700000002000L));
        played.setPlayed(true);
        FeedMedia playedMedia = new FeedMedia(played, "https://example.com/3.mp3", 100, "audio/mpeg");
        playedMedia.setDuration(600000);
        playedMedia.setPosition(600000);
        played.setMedia(playedMedia);
        played.setFeed(feed);

        feed.getItems().add(unplayed);
        feed.getItems().add(partial);
        feed.getItems().add(played);
        Feed saved = FeedDatabaseWriter.updateFeed(context, feed, false);
        for (FeedItem savedItem : saved.getItems()) {
            if ("Unplayed".equals(savedItem.getTitle())) {
                DBWriter.addFavoriteItems(Collections.singletonList(savedItem)).get(5, TimeUnit.SECONDS);
            }
        }

        UserPreferences.setAndroidAutoHidePlayedEpisodes(false);
        ImmutableList<MediaItem> all = callback.onGetChildren(
                librarySession, controllerInfo,
                MediaItemAdapter.MEDIA_ID_FEED_PREFIX + saved.getId(), 0, 20, null)
                .get(5, TimeUnit.SECONDS).value;
        assertEquals(3, all.size());
        MediaItem playedItem = findByTitle(all, "Played");
        MediaItem partialItem = findByTitle(all, "Partial");
        MediaItem unplayedItem = findByTitle(all, "Unplayed");
        assertEquals(MediaConstants.DESCRIPTION_EXTRAS_VALUE_COMPLETION_STATUS_FULLY_PLAYED,
                playedItem.mediaMetadata.extras.getInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_COMPLETION_STATUS));
        assertEquals(1.0,
                playedItem.mediaMetadata.extras.getDouble(MediaConstants.DESCRIPTION_EXTRAS_KEY_COMPLETION_PERCENTAGE),
                0.01);
        assertEquals(MediaConstants.DESCRIPTION_EXTRAS_VALUE_COMPLETION_STATUS_PARTIALLY_PLAYED,
                partialItem.mediaMetadata.extras.getInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_COMPLETION_STATUS));
        assertEquals(0.5,
                partialItem.mediaMetadata.extras.getDouble(MediaConstants.DESCRIPTION_EXTRAS_KEY_COMPLETION_PERCENTAGE),
                0.01);
        assertEquals(MediaConstants.DESCRIPTION_EXTRAS_VALUE_COMPLETION_STATUS_NOT_PLAYED,
                unplayedItem.mediaMetadata.extras.getInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_COMPLETION_STATUS));
        assertEquals(MediaItemAdapter.STATUS_NOT_DOWNLOADED,
                unplayedItem.mediaMetadata.extras.getLong(MediaItemAdapter.EXTRA_DOWNLOAD_STATUS));
        assertEquals(Long.valueOf(600000L), unplayedItem.mediaMetadata.durationMs);
        assertFalse(unplayedItem.mediaMetadata.subtitle.toString().contains("Meta Podcast"));

        ImmutableList<MediaItem> inbox = callback.onGetChildren(
                librarySession, controllerInfo, MediaLibrarySessionCallback.MEDIA_ID_INBOX, 0, 20, null)
                .get(5, TimeUnit.SECONDS).value;
        assertEquals(1, inbox.size());
        assertEquals("Unplayed", inbox.get(0).mediaMetadata.title.toString());

        ImmutableList<MediaItem> favorites = callback.onGetChildren(
                librarySession, controllerInfo, MediaLibrarySessionCallback.MEDIA_ID_FAVORITES, 0, 20, null)
                .get(5, TimeUnit.SECONDS).value;
        assertEquals(1, favorites.size());
        assertEquals("Unplayed", favorites.get(0).mediaMetadata.title.toString());

        UserPreferences.setAndroidAutoHidePlayedEpisodes(true);
        ImmutableList<MediaItem> filtered = callback.onGetChildren(
                librarySession, controllerInfo,
                MediaItemAdapter.MEDIA_ID_FEED_PREFIX + saved.getId(), 0, 20, null)
                .get(5, TimeUnit.SECONDS).value;
        assertEquals(2, filtered.size());
    }

    @Test
    public void voiceAndBrowseSearchPrioritizeSubscribedPodcasts() throws Exception {
        Feed feed = new Feed("https://example.com/mindful.xml", null, "Mindful Dharma");
        feed.setItems(new ArrayList<>());
        FeedItem olderPlayed = new FeedItem();
        olderPlayed.setItemIdentifier("old");
        olderPlayed.setTitle("Old Talk");
        olderPlayed.setPubDate(new Date(1700000000000L));
        olderPlayed.setPlayed(true);
        olderPlayed.setMedia(new FeedMedia(olderPlayed, "https://example.com/old.mp3", 10, "audio/mpeg"));
        olderPlayed.setFeed(feed);

        FeedItem newestUnplayed = new FeedItem();
        newestUnplayed.setItemIdentifier("new");
        newestUnplayed.setTitle("Fresh Reflection");
        newestUnplayed.setPubDate(new Date(1700000010000L));
        newestUnplayed.setPlayed(false);
        newestUnplayed.setMedia(new FeedMedia(newestUnplayed, "https://example.com/new.mp3", 10, "audio/mpeg"));
        newestUnplayed.setFeed(feed);

        feed.getItems().add(olderPlayed);
        feed.getItems().add(newestUnplayed);
        FeedDatabaseWriter.updateFeed(context, feed, false);

        MediaItem searchItem = MediaItem.EMPTY.buildUpon()
                .setRequestMetadata(new MediaItem.RequestMetadata.Builder().setSearchQuery("Mindful Dharma").build())
                .build();
        MediaSession.MediaItemsWithStartPosition voiceResult = callback.onSetMediaItems(
                session, controllerInfo, Collections.singletonList(searchItem), C.INDEX_UNSET, C.TIME_UNSET)
                .get(5, TimeUnit.SECONDS);
        assertEquals(1, voiceResult.mediaItems.size());
        assertEquals("Fresh Reflection", voiceResult.mediaItems.get(0).mediaMetadata.title.toString());

        ImmutableList<MediaItem> browseResults = callback.onGetSearchResult(
                librarySession, controllerInfo, "Mindful", 0, 20, null)
                .get(5, TimeUnit.SECONDS).value;
        assertEquals(1, browseResults.size());
        assertTrue(browseResults.get(0).mediaId.startsWith(MediaItemAdapter.MEDIA_ID_FEED_PREFIX));
    }

    @Test
    @UnstableApi
    public void onConnectBuildsCustomLayoutWithSlotsAndLiveSpeed() {
        when(controllerInfo.getControllerVersion()).thenReturn(1);
        when(controllerInfo.getPackageName()).thenReturn("com.google.android.projection.gearhead");
        UserPreferences.setFullNotificationButtons(
                Collections.singletonList(UserPreferences.NOTIFICATION_BUTTON_SKIP));
        UserPreferences.setAndroidAutoNowPlayingButtons(Arrays.asList(
                UserPreferences.AA_BUTTON_PLAYBACK_SPEED,
                UserPreferences.AA_BUTTON_FAVORITE,
                UserPreferences.AA_BUTTON_PREVIOUS_CHAPTER,
                UserPreferences.AA_BUTTON_NEXT_CHAPTER,
                UserPreferences.AA_BUTTON_VOICE_BOOST,
                UserPreferences.AA_BUTTON_SKIP_EPISODE));
        MediaLibrarySessionCallback speedCallback = new MediaLibrarySessionCallback(context) {
            @Override
            protected float getCurrentPlaybackSpeed() {
                return 1.5f;
            }

            @Override
            protected boolean hasMultipleChapters() {
                return true;
            }

            @Override
            protected boolean isCurrentItemFavorite() {
                return true;
            }

            @Override
            protected boolean isVoiceBoostActive() {
                return true;
            }
        };
        MediaSession.ConnectionResult autoResult = speedCallback.onConnect(session, controllerInfo);
        ImmutableList<CommandButton> autoButtons = autoResult.mediaButtonPreferences;
        assertEquals(CommandButton.SLOT_BACK, autoButtons.get(0).slots.get(0));
        assertEquals(CommandButton.SLOT_FORWARD, autoButtons.get(1).slots.get(0));
        assertEquals(8, autoButtons.size());
        assertTrue(autoButtons.get(2).displayName.toString().contains("1.5x"));
        assertEquals("Unfavorite", autoButtons.get(3).displayName.toString());
        assertEquals("Previous chapter", autoButtons.get(4).displayName.toString());
        assertEquals("Next chapter", autoButtons.get(5).displayName.toString());
        assertEquals("Voice boost: On", autoButtons.get(6).displayName.toString());
        assertEquals("Skip episode", autoButtons.get(7).displayName.toString());

        MediaSession.ControllerInfo phoneController = mock(MediaSession.ControllerInfo.class);
        when(phoneController.getControllerVersion()).thenReturn(1);
        when(phoneController.getPackageName()).thenReturn(context.getPackageName());
        MediaSession.ConnectionResult phoneResult = speedCallback.onConnect(session, phoneController);
        assertEquals(4, phoneResult.mediaButtonPreferences.size());
        assertEquals("Next chapter", phoneResult.mediaButtonPreferences.get(2).displayName.toString());
        assertEquals("Skip episode", phoneResult.mediaButtonPreferences.get(3).displayName.toString());
    }

    @Test
    public void browseAndSearchPaginateAndUseArtworkContentProvider() throws Exception {
        Feed feedA = seedFeedWithEpisodes("Pod Alpha", "pa", 1, false);
        feedA.setImageUrl("https://example.com/a.jpg");
        Feed feedB = seedFeedWithEpisodes("Pod Beta", "pb", 1, false);
        feedB.setImageUrl("https://example.com/b.jpg");
        Feed feedC = seedFeedWithEpisodes("Pod Gamma", "pc", 1, false);
        feedC.setImageUrl("https://example.com/c.jpg");

        DBWriter.addQueueItem(context, feedA.getItems().get(0)).get(5, TimeUnit.SECONDS);
        DBWriter.addQueueItem(context, feedB.getItems().get(0)).get(5, TimeUnit.SECONDS);
        DBWriter.addQueueItem(context, feedC.getItems().get(0)).get(5, TimeUnit.SECONDS);

        UserPreferences.setAndroidAutoSubscriptionOrderMode(UserPreferences.AA_SUB_ORDER_ALPHABETICAL);
        ImmutableList<MediaItem> subPage0 = callback.onGetChildren(
                librarySession, controllerInfo, MediaLibrarySessionCallback.MEDIA_ID_SUBSCRIPTIONS, 0, 2, null)
                .get(5, TimeUnit.SECONDS).value;
        ImmutableList<MediaItem> subPage1 = callback.onGetChildren(
                librarySession, controllerInfo, MediaLibrarySessionCallback.MEDIA_ID_SUBSCRIPTIONS, 1, 2, null)
                .get(5, TimeUnit.SECONDS).value;
        assertEquals(2, subPage0.size());
        assertEquals(1, subPage1.size());
        assertEquals("Pod Alpha", subPage0.get(0).mediaMetadata.title.toString());
        assertEquals("Pod Gamma", subPage1.get(0).mediaMetadata.title.toString());

        ImmutableList<MediaItem> queuePage0 = callback.onGetChildren(
                librarySession, controllerInfo, MediaLibrarySessionCallback.MEDIA_ID_QUEUE, 0, 2, null)
                .get(5, TimeUnit.SECONDS).value;
        ImmutableList<MediaItem> queuePage1 = callback.onGetChildren(
                librarySession, controllerInfo, MediaLibrarySessionCallback.MEDIA_ID_QUEUE, 1, 2, null)
                .get(5, TimeUnit.SECONDS).value;
        assertEquals(2, queuePage0.size());
        assertEquals(1, queuePage1.size());

        ImmutableList<MediaItem> searchPage0 = callback.onGetSearchResult(
                librarySession, controllerInfo, "Pod", 0, 2, null)
                .get(5, TimeUnit.SECONDS).value;
        assertEquals(2, searchPage0.size());

        MediaItem feedItem = MediaItemAdapter.fromFeed(context, feedA, "1 unplayed");
        assertNull(feedItem.mediaMetadata.artworkData);
        assertNotNull(feedItem.mediaMetadata.artworkUri);
        assertEquals("content", feedItem.mediaMetadata.artworkUri.getScheme());
        assertEquals(context.getPackageName() + ".artwork", feedItem.mediaMetadata.artworkUri.getAuthority());
        assertEquals("https://example.com/a.jpg",
                feedItem.mediaMetadata.artworkUri.getQueryParameter(ArtworkContentProvider.PARAM_URL));

        FeedMedia browseMedia = feedA.getItems().get(0).getMedia();
        MediaItem episodeItem = MediaItemAdapter.fromPlayable(context, browseMedia, true);
        assertNull(episodeItem.mediaMetadata.artworkData);
        assertNotNull(episodeItem.mediaMetadata.artworkUri);
        assertEquals("content", episodeItem.mediaMetadata.artworkUri.getScheme());

        assertNull(ArtworkContentProvider.buildArtworkUri(context, null));
        assertNull(ArtworkContentProvider.buildArtworkUri(context, "file:///tmp/cover.jpg"));
        assertNull(ArtworkContentProvider.buildArtworkUri(context, "content://other/img"));
        Uri validUri = ArtworkContentProvider.buildArtworkUri(context, "https://example.com/cover.png");
        assertNotNull(validUri);
        assertEquals("https://example.com/cover.png", validUri.getQueryParameter(ArtworkContentProvider.PARAM_URL));
    }

    @Test
    public void buildNowPlayingSubtitleIncludesActiveChapterTitle() {
        Feed feed = new Feed("https://example.com/ch.xml", null, "Chapter Show");
        FeedItem item = new FeedItem(1, "Ep", "id1", "https://example.com/ep", null, FeedItem.UNPLAYED, feed);
        FeedMedia media = new FeedMedia(item, "https://example.com/ep.mp3", 100, "audio/mpeg");
        assertEquals("Chapter Show", MediaItemAdapter.buildNowPlayingSubtitle(media, 0));

        media.setChapters(Arrays.asList(
                new Chapter(0, "Intro", null, null),
                new Chapter(60000, "Main Topic", null, null)));
        assertEquals("Chapter Show • Main Topic", MediaItemAdapter.buildNowPlayingSubtitle(media, 1));
        assertEquals("Chapter Show", MediaItemAdapter.buildNowPlayingSubtitle(media, -1));
    }

    @Test
    public void homeTabGroupsAndDeduplicatesAndChaptersPlaybackSeeksToStart() throws Exception {
        Feed feed = seedFeedWithEpisodes("Home Show", "hm", 3, false);
        FeedItem ep0 = feed.getItems().get(0);
        FeedItem ep1 = feed.getItems().get(1);
        FeedItem ep2 = feed.getItems().get(2);

        ep0.getMedia().setPosition(15000);
        ep0.getMedia().setDuration(60000);
        PlaybackPreferences.writeMediaPlaying(ep0.getMedia());
        DBWriter.addQueueItem(context, ep0).get(5, TimeUnit.SECONDS);
        DBWriter.addQueueItem(context, ep1).get(5, TimeUnit.SECONDS);

        ImmutableList<MediaItem> homeItems = callback.onGetChildren(
                librarySession, controllerInfo, MediaLibrarySessionCallback.MEDIA_ID_HOME, 0, 20, null)
                .get(5, TimeUnit.SECONDS).value;
        assertEquals(3, homeItems.size());
        assertEquals("Continue listening", homeItems.get(0).mediaMetadata.extras.getString(
                MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE));
        assertEquals(String.valueOf(ep0.getMedia().getId()), homeItems.get(0).mediaId);
        assertEquals("Up next", homeItems.get(1).mediaMetadata.extras.getString(
                MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE));
        assertEquals(String.valueOf(ep1.getMedia().getId()), homeItems.get(1).mediaId);
        assertEquals("Latest unplayed", homeItems.get(2).mediaMetadata.extras.getString(
                MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE));
        assertEquals(String.valueOf(ep2.getMedia().getId()), homeItems.get(2).mediaId);

        MediaItem chapterItem = MediaItemAdapter.fromChapter(
                context, ep0.getMedia().getId(),
                new Chapter(60000, "Deep Dive", null, null), 1, "https://example.com/ch.jpg");
        assertTrue(chapterItem.mediaId.startsWith(MediaItemAdapter.MEDIA_ID_CHAPTER_PREFIX));
        assertEquals("Deep Dive", chapterItem.mediaMetadata.title.toString());
        assertEquals("01:00", chapterItem.mediaMetadata.subtitle.toString());

        MediaSession.MediaItemsWithStartPosition chapterResult = callback.onSetMediaItems(
                session, controllerInfo, Collections.singletonList(chapterItem), 0, C.TIME_UNSET)
                .get(5, TimeUnit.SECONDS);
        assertEquals(1, chapterResult.mediaItems.size());
        assertEquals(String.valueOf(ep0.getMedia().getId()), chapterResult.mediaItems.get(0).mediaId);
        assertEquals(60000L, chapterResult.startPositionMs);
    }

    @Test
    public void subscriptionsGroupByTagWhenEnabled() throws Exception {
        Feed taggedFeed = seedFeedWithEpisodes("Tech Cast", "tc", 1, false);
        taggedFeed.getPreferences().getTags().add("Tech");
        DBWriter.setFeedPreferences(taggedFeed.getPreferences()).get(5, TimeUnit.SECONDS);
        Feed untaggedFeed = seedFeedWithEpisodes("Loose Cast", "lc", 1, false);
        assertNotNull(untaggedFeed);

        UserPreferences.setAndroidAutoGroupSubscriptionsByTag(true);
        ImmutableList<MediaItem> grouped = callback.onGetChildren(
                librarySession, controllerInfo, MediaLibrarySessionCallback.MEDIA_ID_SUBSCRIPTIONS, 0, 20, null)
                .get(5, TimeUnit.SECONDS).value;
        assertEquals(2, grouped.size());
        MediaItem techItem = findByTitle(grouped, "Tech Cast");
        MediaItem otherItem = findByTitle(grouped, "Loose Cast");
        assertEquals("Tech", techItem.mediaMetadata.extras.getString(
                MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE));
        assertEquals("Other", otherItem.mediaMetadata.extras.getString(
                MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE));
    }

    @Test
    public void voiceSearchIntentRoutingAndStructuredExtras() throws Exception {
        assertEquals(MediaLibrarySessionCallback.VoiceIntent.QUEUE,
                MediaLibrarySessionCallback.resolveVoiceSearchIntent("Play my queue", null));
        assertEquals(MediaLibrarySessionCallback.VoiceIntent.FAVORITES,
                MediaLibrarySessionCallback.resolveVoiceSearchIntent("play favorites", null));
        assertEquals(MediaLibrarySessionCallback.VoiceIntent.DOWNLOADS,
                MediaLibrarySessionCallback.resolveVoiceSearchIntent("downloaded podcasts", null));
        assertEquals(MediaLibrarySessionCallback.VoiceIntent.INBOX,
                MediaLibrarySessionCallback.resolveVoiceSearchIntent("play latest episodes", null));
        assertEquals(MediaLibrarySessionCallback.VoiceIntent.RESUME,
                MediaLibrarySessionCallback.resolveVoiceSearchIntent("continue listening", null));
        assertEquals(MediaLibrarySessionCallback.VoiceIntent.NONE,
                MediaLibrarySessionCallback.resolveVoiceSearchIntent("Mindful Dharma", null));

        Bundle artistExtras = new Bundle();
        artistExtras.putString(MediaStore.EXTRA_MEDIA_ARTIST, "Voice Show");
        assertEquals(MediaLibrarySessionCallback.VoiceIntent.NONE,
                MediaLibrarySessionCallback.resolveVoiceSearchIntent("", artistExtras));
        assertEquals("Voice Show",
                MediaLibrarySessionCallback.extractStructuredVoiceQuery("", artistExtras));

        Feed feed = seedFeedWithEpisodes("Voice Show", "vs", 2, false);
        FeedItem ep0 = feed.getItems().get(0);
        FeedItem ep1 = feed.getItems().get(1);
        DBWriter.addQueueItem(context, ep0).get(5, TimeUnit.SECONDS);
        DBWriter.addFavoriteItems(Collections.singletonList(ep1)).get(5, TimeUnit.SECONDS);

        MediaItem queueVoice = MediaItem.EMPTY.buildUpon()
                .setRequestMetadata(new MediaItem.RequestMetadata.Builder()
                        .setSearchQuery("Play my queue").build())
                .build();
        MediaSession.MediaItemsWithStartPosition queueRes = callback.onSetMediaItems(
                session, controllerInfo, Collections.singletonList(queueVoice), C.INDEX_UNSET, C.TIME_UNSET)
                .get(5, TimeUnit.SECONDS);
        assertEquals(1, queueRes.mediaItems.size());
        assertEquals(String.valueOf(ep0.getMedia().getId()), queueRes.mediaItems.get(0).mediaId);

        MediaItem favVoice = MediaItem.EMPTY.buildUpon()
                .setRequestMetadata(new MediaItem.RequestMetadata.Builder()
                        .setSearchQuery("favorites").build())
                .build();
        MediaSession.MediaItemsWithStartPosition favRes = callback.onSetMediaItems(
                session, controllerInfo, Collections.singletonList(favVoice), C.INDEX_UNSET, C.TIME_UNSET)
                .get(5, TimeUnit.SECONDS);
        assertEquals(1, favRes.mediaItems.size());
        assertEquals(String.valueOf(ep1.getMedia().getId()), favRes.mediaItems.get(0).mediaId);

        MediaItem structuredVoice = MediaItem.EMPTY.buildUpon()
                .setRequestMetadata(new MediaItem.RequestMetadata.Builder()
                        .setSearchQuery("")
                        .setExtras(artistExtras)
                        .build())
                .build();
        MediaSession.MediaItemsWithStartPosition structuredRes = callback.onSetMediaItems(
                session, controllerInfo, Collections.singletonList(structuredVoice), C.INDEX_UNSET, C.TIME_UNSET)
                .get(5, TimeUnit.SECONDS);
        assertEquals(1, structuredRes.mediaItems.size());
    }

    @Test
    @UnstableApi
    public void missingAndMalformedFeedIdsAndMissingMediaHandledSafely() throws Exception {
        LibraryResult<ImmutableList<MediaItem>> missingFeedChildren = callback.onGetChildren(
                librarySession, controllerInfo, MediaItemAdapter.MEDIA_ID_FEED_PREFIX + "999999", 0, 20, null)
                .get(5, TimeUnit.SECONDS);
        assertNotNull(missingFeedChildren.value);
        assertTrue(missingFeedChildren.value.isEmpty());

        LibraryResult<ImmutableList<MediaItem>> malformedFeedChildren = callback.onGetChildren(
                librarySession, controllerInfo, MediaItemAdapter.MEDIA_ID_FEED_PREFIX + "abc", 0, 20, null)
                .get(5, TimeUnit.SECONDS);
        assertNotNull(malformedFeedChildren.value);
        assertTrue(malformedFeedChildren.value.isEmpty());

        LibraryResult<MediaItem> missingFeedItem = callback.onGetItem(
                librarySession, controllerInfo, MediaItemAdapter.MEDIA_ID_FEED_PREFIX + "999999")
                .get(5, TimeUnit.SECONDS);
        assertEquals(SessionError.ERROR_BAD_VALUE, missingFeedItem.resultCode);

        List<String> items = Arrays.asList("a", "b", "c");
        assertTrue(MediaLibrarySessionCallback.paginate(items, Integer.MAX_VALUE, 50).isEmpty());

        Feed feed = new Feed("https://example.com/clamp.xml", null, "Clamp Show");
        feed.setItems(new ArrayList<>());
        FeedItem item = new FeedItem();
        item.setItemIdentifier("clamp-ep");
        item.setTitle("Clamp Ep");
        FeedMedia media = new FeedMedia(item, "https://example.com/clamp.mp3", 100, "audio/mpeg");
        media.setDuration(60_000);
        item.setMedia(media);
        item.setFeed(feed);
        feed.getItems().add(item);
        FeedMedia savedMedia = FeedDatabaseWriter.updateFeed(context, feed, false).getItems().get(0).getMedia();
        MediaItem chapterItem = MediaItemAdapter.fromChapter(
                context, savedMedia.getId(),
                new Chapter(900_000, "Past End", null, null), 0, null);
        MediaSession.MediaItemsWithStartPosition chapterResult = callback.onSetMediaItems(
                session, controllerInfo, Collections.singletonList(chapterItem), 0, C.TIME_UNSET)
                .get(5, TimeUnit.SECONDS);
        assertEquals(1, chapterResult.mediaItems.size());
        assertEquals(60_000L, chapterResult.startPositionMs);

        MediaItem missingMedia = MediaItemAdapter.fromMediaIdStub(999_999L);
        MediaSession.MediaItemsWithStartPosition missingMediaResult = callback.onSetMediaItems(
                session, controllerInfo, Collections.singletonList(missingMedia), 0, C.TIME_UNSET)
                .get(5, TimeUnit.SECONDS);
        assertTrue(missingMediaResult.mediaItems.isEmpty());
    }

    @Test
    @UnstableApi
    public void onGetLibraryRootRoutesByLibraryParamsHintsAndAssistantPackage() throws Exception {
        MediaLibraryService.LibraryParams offlineParams = new MediaLibraryService.LibraryParams.Builder()
                .setOffline(true).build();
        assertEquals(MediaLibrarySessionCallback.MEDIA_ID_DOWNLOADS,
                callback.onGetLibraryRoot(librarySession, controllerInfo, offlineParams)
                        .get(5, TimeUnit.SECONDS).value.mediaId);

        MediaLibraryService.LibraryParams recentParams = new MediaLibraryService.LibraryParams.Builder()
                .setRecent(true).build();
        assertEquals(MediaLibrarySessionCallback.MEDIA_ID_CONTINUE_LISTENING,
                callback.onGetLibraryRoot(librarySession, controllerInfo, recentParams)
                        .get(5, TimeUnit.SECONDS).value.mediaId);

        MediaLibraryService.LibraryParams suggestedParams = new MediaLibraryService.LibraryParams.Builder()
                .setSuggested(true).build();
        assertEquals(MediaLibrarySessionCallback.MEDIA_ID_HOME,
                callback.onGetLibraryRoot(librarySession, controllerInfo, suggestedParams)
                        .get(5, TimeUnit.SECONDS).value.mediaId);

        MediaSession.ControllerInfo gsaController = mock(MediaSession.ControllerInfo.class);
        when(gsaController.getPackageName()).thenReturn("com.google.android.googlequicksearchbox");
        assertEquals(MediaLibrarySessionCallback.MEDIA_ID_CONTINUE_LISTENING,
                callback.onGetLibraryRoot(librarySession, gsaController, null)
                        .get(5, TimeUnit.SECONDS).value.mediaId);
    }

    @Test
    public void expandedVoiceIntentPhrasesAndPlaylistExtras() {
        assertEquals(MediaLibrarySessionCallback.VoiceIntent.RESUME,
                MediaLibrarySessionCallback.resolveVoiceSearchIntent("play a podcast", null));
        assertEquals(MediaLibrarySessionCallback.VoiceIntent.RESUME,
                MediaLibrarySessionCallback.resolveVoiceSearchIntent("start a podcast", null));
        assertEquals(MediaLibrarySessionCallback.VoiceIntent.RESUME,
                MediaLibrarySessionCallback.resolveVoiceSearchIntent("play podcasts", null));
        assertEquals(MediaLibrarySessionCallback.VoiceIntent.RESUME,
                MediaLibrarySessionCallback.resolveVoiceSearchIntent("play SamvegaPod", null));
        assertEquals(MediaLibrarySessionCallback.VoiceIntent.RESUME,
                MediaLibrarySessionCallback.resolveVoiceSearchIntent("resume podcast", null));
        assertEquals(MediaLibrarySessionCallback.VoiceIntent.RESUME,
                MediaLibrarySessionCallback.resolveVoiceSearchIntent("play something", null));
        assertEquals(MediaLibrarySessionCallback.VoiceIntent.QUEUE,
                MediaLibrarySessionCallback.resolveVoiceSearchIntent("listen to my queue", null));
        assertEquals(MediaLibrarySessionCallback.VoiceIntent.INBOX,
                MediaLibrarySessionCallback.resolveVoiceSearchIntent("play latest episodes", null));

        Bundle playlistExtras = new Bundle();
        playlistExtras.putString(MediaStore.EXTRA_MEDIA_PLAYLIST, "My Favorites");
        assertEquals(MediaLibrarySessionCallback.VoiceIntent.FAVORITES,
                MediaLibrarySessionCallback.resolveVoiceSearchIntent("open playlist", playlistExtras));
    }

    @Test
    public void naturalLanguageAndFuzzyPodcastMatchingAndFallbackCleanup() throws Exception {
        Feed mindful = seedFeedWithEpisodes("Mindful Dharma", "md", 1, false);
        Feed hardcore = seedFeedWithEpisodes("Dan Carlin's Hardcore History", "hh", 1, false);

        FeedMedia naturalMatch = MediaLibrarySessionCallback.findVoiceSearchMedia(
                "play the latest episode of Mindful Dharma on SamvegaPod", null);
        assertNotNull(naturalMatch);
        assertEquals(mindful.getItems().get(0).getMedia().getId(), naturalMatch.getId());

        FeedMedia fuzzyMatch = MediaLibrarySessionCallback.findVoiceSearchMedia(
                "Dan Carlins Hardcore History podcast", null);
        assertNotNull(fuzzyMatch);
        assertEquals(hardcore.getItems().get(0).getMedia().getId(), fuzzyMatch.getId());

        Bundle albumExtras = new Bundle();
        albumExtras.putString(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE);
        albumExtras.putString(MediaStore.EXTRA_MEDIA_ALBUM, "Dan Carlins Hardcore History");
        albumExtras.putString(MediaStore.EXTRA_MEDIA_ARTIST, "Someone Else");
        FeedMedia structuredMatch = MediaLibrarySessionCallback.findVoiceSearchMedia(
                "play something from Dan Carlin on SamvegaPod", albumExtras);
        assertNotNull(structuredMatch);
        assertEquals(hardcore.getItems().get(0).getMedia().getId(), structuredMatch.getId());

        assertEquals("Mindful Dharma", MediaLibrarySessionCallback.getBestFallbackSearchQuery(
                "play the latest episode of Mindful Dharma on SamvegaPod", null));

        ImmutableList<MediaItem> browseFuzzy = callback.onGetSearchResult(
                librarySession, controllerInfo, "Dan Carlins Hardcore History podcast", 0, 20, null)
                .get(5, TimeUnit.SECONDS).value;
        assertEquals(1, browseFuzzy.size());
        assertEquals(MediaItemAdapter.MEDIA_ID_FEED_PREFIX + hardcore.getId(), browseFuzzy.get(0).mediaId);
    }

    @Test
    public void onAddMediaItemsResolvesSearchQueryAndResumeFallsBackToQueue() throws Exception {
        Feed feed = seedFeedWithEpisodes("Queue Fallback Show", "qf", 1, false);
        FeedItem queued = feed.getItems().get(0);
        DBWriter.addQueueItem(context, queued).get(5, TimeUnit.SECONDS);

        FeedMedia resumed = MediaLibrarySessionCallback.findVoiceSearchMedia("start a podcast", null);
        assertNotNull(resumed);
        assertEquals(queued.getMedia().getId(), resumed.getId());

        MediaItem searchItem = MediaItem.EMPTY.buildUpon()
                .setRequestMetadata(new MediaItem.RequestMetadata.Builder()
                        .setSearchQuery("Queue Fallback Show").build())
                .build();
        List<MediaItem> resolved = callback.onAddMediaItems(
                session, controllerInfo, Collections.singletonList(searchItem))
                .get(5, TimeUnit.SECONDS);
        assertEquals(1, resolved.size());
        assertEquals(String.valueOf(queued.getMedia().getId()), resolved.get(0).mediaId);
    }

    private MediaItem findByTitle(List<MediaItem> items, String title) {
        for (MediaItem item : items) {
            if (item.mediaMetadata.title != null && title.equals(item.mediaMetadata.title.toString())) {
                return item;
            }
        }
        throw new AssertionError("Missing item with title: " + title);
    }

    private Feed seedFeedWithEpisodes(String title, String key, int count, boolean played) {
        Feed feed = new Feed("https://example.com/" + key + ".xml", null, title);
        feed.setItems(new ArrayList<>());
        for (int i = 0; i < count; i++) {
            FeedItem item = new FeedItem();
            item.setItemIdentifier(key + "-" + i);
            item.setTitle(title + " Episode " + i);
            item.setPubDate(new Date(1700000000000L + i * 1000L));
            item.setPlayed(played);
            item.setMedia(new FeedMedia(item, "https://example.com/" + key + i + ".mp3", 10, "audio/mpeg"));
            item.setFeed(feed);
            feed.getItems().add(item);
        }
        return FeedDatabaseWriter.updateFeed(context, feed, false);
    }

    private FeedMedia seedEpisode() {
        Feed feed = new Feed("url", null, null);
        feed.setItems(new ArrayList<>());
        FeedItem item = new FeedItem();
        item.setItemIdentifier("id");
        item.setTitle(EPISODE_TITLE);
        item.setMedia(new FeedMedia(item, "http://example.com", 2, "mime"));
        item.setFeed(feed);
        feed.getItems().add(item);
        return FeedDatabaseWriter.updateFeed(context, feed, false).getItems().get(0).getMedia();
    }
}
