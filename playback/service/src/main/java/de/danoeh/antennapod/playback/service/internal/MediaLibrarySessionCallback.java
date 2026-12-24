package de.danoeh.antennapod.playback.service.internal;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.Log;
import android.view.KeyEvent;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;
import androidx.core.util.Pair;
import androidx.media.utils.MediaConstants;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.CommandButton;
import androidx.media3.session.LibraryResult;
import androidx.media3.session.MediaLibraryService;
import androidx.media3.session.MediaSession;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionCommands;
import androidx.media3.session.SessionError;
import androidx.media3.session.SessionResult;
import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.SettableFuture;
import de.danoeh.antennapod.model.feed.Chapter;
import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedCounter;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedItemFilter;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.model.feed.FeedOrder;
import de.danoeh.antennapod.model.feed.FeedPreferences;
import de.danoeh.antennapod.model.feed.SortOrder;
import de.danoeh.antennapod.playback.base.MediaItemAdapter;
import de.danoeh.antennapod.playback.base.RewindAfterPauseUtils;
import de.danoeh.antennapod.ui.appstartintent.MediaButtonStarter;
import de.danoeh.antennapod.ui.chapters.ChapterUtils;
import de.danoeh.antennapod.ui.episodes.ImageResourceUtils;
import de.danoeh.antennapod.playback.service.Media3PlaybackService;
import de.danoeh.antennapod.playback.service.R;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.database.NavDrawerData;
import de.danoeh.antennapod.storage.preferences.PlaybackPreferences;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import de.danoeh.antennapod.event.playback.SleepTimerUpdatedEvent;
import org.greenrobot.eventbus.EventBus;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public class MediaLibrarySessionCallback implements MediaLibraryService.MediaLibrarySession.Callback {
    private static final String TAG = "M3SessionCallback";
    public static final String MEDIA_ID_ROOT = "root";
    public static final String MEDIA_ID_HOME = "home";
    public static final String MEDIA_ID_QUEUE = "queue";
    public static final String MEDIA_ID_DOWNLOADS = "downloads";
    public static final String MEDIA_ID_EPISODES = "episodes";
    public static final String MEDIA_ID_SUBSCRIPTIONS = "subscriptions";
    public static final String MEDIA_ID_INBOX = "inbox";
    public static final String MEDIA_ID_FAVORITES = "favorites";
    public static final String MEDIA_ID_CONTINUE_LISTENING = "continue_listening";
    public static final String MEDIA_ID_CURRENT_CHAPTERS = "current_chapters";
    private static final int CONTINUE_LISTENING_NUM_EPISODES = 8;
    private static final ImmutableList<String> BROWSABLE_MEDIA_IDS = ImmutableList.of(
            MEDIA_ID_ROOT, MEDIA_ID_HOME, MEDIA_ID_QUEUE, MEDIA_ID_DOWNLOADS, MEDIA_ID_EPISODES,
            MEDIA_ID_SUBSCRIPTIONS, MEDIA_ID_INBOX, MEDIA_ID_FAVORITES,
            MEDIA_ID_CONTINUE_LISTENING, MEDIA_ID_CURRENT_CHAPTERS);

    public enum VoiceIntent {
        NONE, QUEUE, FAVORITES, DOWNLOADS, INBOX, RESUME
    }

    protected static final SessionCommand SESSION_COMMAND_REWIND
            = new SessionCommand("rewind", Bundle.EMPTY);
    protected static final SessionCommand SESSION_COMMAND_FAST_FORWARD
            = new SessionCommand("fast_forward", Bundle.EMPTY);
    public static final SessionCommand SESSION_COMMAND_PLAYBACK_SPEED
            = new SessionCommand("playback_speed", Bundle.EMPTY);
    protected static final SessionCommand SESSION_COMMAND_NEXT_CHAPTER
            = new SessionCommand("next_chapter", Bundle.EMPTY);
    protected static final SessionCommand SESSION_COMMAND_PREVIOUS_CHAPTER
            = new SessionCommand("previous_chapter", Bundle.EMPTY);
    protected static final SessionCommand SESSION_COMMAND_TOGGLE_FAVORITE
            = new SessionCommand("toggle_favorite", Bundle.EMPTY);
    protected static final SessionCommand SESSION_COMMAND_TOGGLE_VOICE_BOOST
            = new SessionCommand("toggle_voice_boost", Bundle.EMPTY);
    protected static final SessionCommand SESSION_COMMAND_SKIP_EPISODE
            = new SessionCommand("skip_episode", Bundle.EMPTY);
    public static final SessionCommand SESSION_COMMAND_SKIP_SILENCE
            = new SessionCommand("skip_silence", Bundle.EMPTY);
    public static final SessionCommand SESSION_COMMAND_SET_SLEEP_TIMER
            = new SessionCommand("set_sleep_timer", Bundle.EMPTY);
    public static final SessionCommand SESSION_COMMAND_DISABLE_SLEEP_TIMER
            = new SessionCommand("disable_sleep_timer", Bundle.EMPTY);
    public static final SessionCommand SESSION_COMMAND_EXTEND_SLEEP_TIMER
            = new SessionCommand("extend_sleep_timer", Bundle.EMPTY);
    public static final SessionCommand SESSION_COMMAND_AUDIO_EFFECTS_CHANGED
            = new SessionCommand("audio_effects_changed", Bundle.EMPTY);

    private static final String EXTRA_VALUE = "value";

    public static Bundle createBundle(boolean value) {
        Bundle args = new Bundle();
        args.putBoolean(EXTRA_VALUE, value);
        return args;
    }

    public static Bundle createBundle(long value) {
        Bundle args = new Bundle();
        args.putLong(EXTRA_VALUE, value);
        return args;
    }

    public static boolean getBoolean(Bundle args, boolean defaultValue) {
        return args != null ? args.getBoolean(EXTRA_VALUE, defaultValue) : defaultValue;
    }

    public static long getLong(Bundle args, long defaultValue) {
        return args != null ? args.getLong(EXTRA_VALUE, defaultValue) : defaultValue;
    }

    private final Context context;

    public MediaLibrarySessionCallback(Context context) {
        this.context = context;
    }

    @Override
    @NonNull
    @UnstableApi
    public MediaSession.ConnectionResult onConnect(@NonNull MediaSession session,
                                                   @NonNull MediaSession.ControllerInfo controller) {
        SessionCommands sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                .buildUpon()
                .add(SESSION_COMMAND_REWIND)
                .add(SESSION_COMMAND_FAST_FORWARD)
                .add(SESSION_COMMAND_PLAYBACK_SPEED)
                .add(SESSION_COMMAND_PREVIOUS_CHAPTER)
                .add(SESSION_COMMAND_NEXT_CHAPTER)
                .add(SESSION_COMMAND_TOGGLE_FAVORITE)
                .add(SESSION_COMMAND_TOGGLE_VOICE_BOOST)
                .add(SESSION_COMMAND_SKIP_EPISODE)
                .add(SESSION_COMMAND_SKIP_SILENCE)
                .add(SESSION_COMMAND_SET_SLEEP_TIMER)
                .add(SESSION_COMMAND_DISABLE_SLEEP_TIMER)
                .add(SESSION_COMMAND_EXTEND_SLEEP_TIMER)
                .add(SESSION_COMMAND_AUDIO_EFFECTS_CHANGED)
                .build();
        Player.Commands.Builder playerCommands = new Player.Commands.Builder()
                .addAllCommands();
        if (controller.getControllerVersion() != MediaSession.ControllerInfo.LEGACY_CONTROLLER_VERSION
                && !context.getPackageName().equals(controller.getPackageName())) {
            playerCommands.removeAll(Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM);
        }
        return new MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .setMediaButtonPreferences(buildCustomLayout(isAndroidAutoController(controller)))
                .setAvailablePlayerCommands(playerCommands.build())
                .build();
    }

    @Override
    @UnstableApi
    public void onPostConnect(@NonNull MediaSession session, @NonNull MediaSession.ControllerInfo controller) {
        boolean isAuto = isAndroidAutoController(controller);
        session.setMediaButtonPreferences(controller, buildCustomLayout(isAuto));
        if (isAuto) {
            onAndroidAutoControllerConnected();
        }
    }

    @UnstableApi
    public void refreshNotification(MediaLibraryService.MediaLibrarySession session) {
        session.setMediaButtonPreferences(buildCustomLayout(false));
        for (MediaSession.ControllerInfo controller : session.getConnectedControllers()) {
            session.setMediaButtonPreferences(controller, buildCustomLayout(isAndroidAutoController(controller)));
        }
    }

    public static boolean isAndroidAutoControllerPackage(@Nullable String packageName) {
        return Media3PlaybackService.isAndroidAutoControllerPackage(packageName);
    }

    public static boolean isAndroidAutoController(@Nullable MediaSession.ControllerInfo controller) {
        return controller != null && isAndroidAutoControllerPackage(controller.getPackageName());
    }

    protected float getCurrentPlaybackSpeed() {
        return UserPreferences.getPlaybackSpeed();
    }

    protected boolean hasMultipleChapters() {
        return false;
    }

    protected boolean isCurrentItemFavorite() {
        return false;
    }

    protected boolean isVoiceBoostActive() {
        return UserPreferences.isVoiceBoostEnabled();
    }

    protected void onAndroidAutoControllerConnected() {
    }

    @UnstableApi
    private ImmutableList<CommandButton> buildCustomLayout(boolean forAndroidAuto) {
        ImmutableList.Builder<CommandButton> buttons = ImmutableList.builder();

        buttons.add(new CommandButton.Builder(CommandButton.ICON_REWIND)
                .setSlots(CommandButton.SLOT_BACK)
                .setSessionCommand(SESSION_COMMAND_REWIND)
                .setDisplayName(context.getString(R.string.rewind_label))
                .build());

        buttons.add(new CommandButton.Builder(CommandButton.ICON_FAST_FORWARD)
                .setSlots(CommandButton.SLOT_FORWARD)
                .setSessionCommand(SESSION_COMMAND_FAST_FORWARD)
                .setDisplayName(context.getString(R.string.fast_forward_label))
                .build());

        if (forAndroidAuto) {
            for (String buttonKey : UserPreferences.getAndroidAutoNowPlayingButtons()) {
                CommandButton button = buildAndroidAutoOverflowButton(buttonKey);
                if (button != null) {
                    buttons.add(button);
                }
            }
            return buttons.build();
        }

        if (UserPreferences.showPlaybackSpeedOnFullNotification()) {
            buttons.add(buildPlaybackSpeedButton());
        }

        if (hasMultipleChapters() || UserPreferences.showNextChapterOnFullNotification()) {
            buttons.add(buildNextChapterButton());
        }

        if (UserPreferences.showSkipOnFullNotification()) {
            buttons.add(buildSkipEpisodeButton());
        }

        if (UserPreferences.showSleepTimerOnFullNotification()) {
            buttons.add(buildSleepTimerButton());
        }

        return buttons.build();
    }

    @Nullable
    @UnstableApi
    private CommandButton buildAndroidAutoOverflowButton(String buttonKey) {
        switch (buttonKey) {
            case UserPreferences.AA_BUTTON_PLAYBACK_SPEED:
                return buildPlaybackSpeedButton();
            case UserPreferences.AA_BUTTON_FAVORITE: {
                boolean isFavorite = isCurrentItemFavorite();
                return new CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                        .setSlots(CommandButton.SLOT_OVERFLOW)
                        .setSessionCommand(SESSION_COMMAND_TOGGLE_FAVORITE)
                        .setCustomIconResId(isFavorite
                                ? R.drawable.ic_notification_star
                                : R.drawable.ic_notification_star_border)
                        .setDisplayName(context.getString(isFavorite
                                ? R.string.aa_favorite_remove
                                : R.string.aa_favorite_add))
                        .build();
            }
            case UserPreferences.AA_BUTTON_PREVIOUS_CHAPTER:
                if (!hasMultipleChapters()) {
                    return null;
                }
                return new CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                        .setSlots(CommandButton.SLOT_OVERFLOW)
                        .setSessionCommand(SESSION_COMMAND_PREVIOUS_CHAPTER)
                        .setCustomIconResId(R.drawable.ic_notification_previous_chapter)
                        .setDisplayName(context.getString(R.string.aa_previous_chapter))
                        .build();
            case UserPreferences.AA_BUTTON_NEXT_CHAPTER:
                if (!hasMultipleChapters()) {
                    return null;
                }
                return buildNextChapterButton();
            case UserPreferences.AA_BUTTON_VOICE_BOOST: {
                boolean active = isVoiceBoostActive();
                return new CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                        .setSlots(CommandButton.SLOT_OVERFLOW)
                        .setSessionCommand(SESSION_COMMAND_TOGGLE_VOICE_BOOST)
                        .setCustomIconResId(R.drawable.ic_notification_voice_boost)
                        .setDisplayName(context.getString(active
                                ? R.string.aa_voice_boost_on
                                : R.string.aa_voice_boost_off))
                        .build();
            }
            case UserPreferences.AA_BUTTON_SKIP_EPISODE:
                return buildSkipEpisodeButton();
            case UserPreferences.AA_BUTTON_SLEEP_TIMER:
                return buildSleepTimerButton();
            default:
                return null;
        }
    }

    @UnstableApi
    private CommandButton buildPlaybackSpeedButton() {
        String speedText = new DecimalFormat("0.##").format(getCurrentPlaybackSpeed()) + "x";
        return new CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                .setSlots(CommandButton.SLOT_OVERFLOW)
                .setSessionCommand(SESSION_COMMAND_PLAYBACK_SPEED)
                .setCustomIconResId(R.drawable.ic_notification_playback_speed)
                .setDisplayName(context.getString(R.string.aa_speed_label, speedText))
                .build();
    }

    @UnstableApi
    private CommandButton buildNextChapterButton() {
        return new CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                .setSlots(CommandButton.SLOT_OVERFLOW)
                .setSessionCommand(SESSION_COMMAND_NEXT_CHAPTER)
                .setCustomIconResId(R.drawable.ic_notification_next_chapter)
                .setDisplayName(context.getString(R.string.next_chapter))
                .build();
    }

    @UnstableApi
    private CommandButton buildSkipEpisodeButton() {
        return new CommandButton.Builder(CommandButton.ICON_NEXT)
                .setSlots(CommandButton.SLOT_OVERFLOW)
                .setSessionCommand(SESSION_COMMAND_SKIP_EPISODE)
                .setDisplayName(context.getString(R.string.skip_episode_label))
                .build();
    }

    @UnstableApi
    private CommandButton buildSleepTimerButton() {
        SleepTimerUpdatedEvent sleepEvent = EventBus.getDefault().getStickyEvent(SleepTimerUpdatedEvent.class);
        boolean sleepTimerActive = sleepEvent != null && !sleepEvent.isCancelled() && !sleepEvent.isOver();
        int sleepIcon = sleepTimerActive ? R.drawable.ic_notification_sleep_off : R.drawable.ic_notification_sleep;
        SessionCommand sleepCommand = sleepTimerActive
                ? SESSION_COMMAND_DISABLE_SLEEP_TIMER : SESSION_COMMAND_SET_SLEEP_TIMER;
        return new CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                .setSlots(CommandButton.SLOT_OVERFLOW)
                .setSessionCommand(sleepCommand)
                .setCustomIconResId(sleepIcon)
                .setDisplayName(context.getString(R.string.sleep_timer_label))
                .build();
    }

    @Override
    @UnstableApi
    public boolean onMediaButtonEvent(@NonNull MediaSession session,
            @NonNull MediaSession.ControllerInfo controllerInfo, @NonNull Intent intent) {
        KeyEvent keyEvent = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
        if (keyEvent != null && keyEvent.getAction() == KeyEvent.ACTION_DOWN
                && keyEvent.getRepeatCount() == 0) {
            boolean fromWidget = MediaButtonStarter.MEDIA_BUTTON_SOURCE_WIDGET.equals(
                    intent.getStringExtra(MediaButtonStarter.EXTRA_MEDIA_BUTTON_SOURCE));
            int keyCode = keyEvent.getKeyCode();
            if (keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) {
                session.getPlayer().seekForward();
                return true;
            } else if (keyCode == KeyEvent.KEYCODE_MEDIA_REWIND) {
                session.getPlayer().seekBack();
                return true;
            } else if (fromWidget && keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) {
                session.getPlayer().seekToNextMediaItem();
                return true;
            }
        }
        return false;
    }

    @Override
    @NonNull
    @UnstableApi
    public ListenableFuture<SessionResult> onCustomCommand(@NonNull MediaSession session,
                                                           @NonNull MediaSession.ControllerInfo controller,
                                                           @NonNull SessionCommand customCommand,
                                                           @NonNull Bundle args) {
        if (customCommand.customAction.equals(SESSION_COMMAND_REWIND.customAction)) {
            session.getPlayer().seekBack();
            return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
        } else if (customCommand.customAction.equals(SESSION_COMMAND_FAST_FORWARD.customAction)) {
            session.getPlayer().seekForward();
            return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
        } else if (customCommand.customAction.equals(SESSION_COMMAND_SKIP_EPISODE.customAction)) {
            session.getPlayer().seekToNextMediaItem();
            return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
        }
        return Futures.immediateFuture(new SessionResult(SessionError.ERROR_NOT_SUPPORTED));
    }

    @Override
    @NonNull
    @UnstableApi
    public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onSetMediaItems(
            @NonNull MediaSession mediaSession, @NonNull MediaSession.ControllerInfo controller,
            @NonNull List<MediaItem> mediaItems, int startIndex, long startPositionMs) {
        int index = startIndex == C.INDEX_UNSET ? 0 : startIndex;
        if (mediaItems.isEmpty()) {
            return Futures.immediateFuture(new MediaSession.MediaItemsWithStartPosition(
                    mediaItems, index, startPositionMs));
        }
        MediaItem requestedItem = mediaItems.get(index);
        String mediaIdStr = requestedItem.mediaId;
        if (mediaIdStr != null && mediaIdStr.startsWith(MediaItemAdapter.MEDIA_ID_CHAPTER_PREFIX)) {
            return resolveChapterPlaybackItem(mediaIdStr, index, startPositionMs);
        }
        String searchQuery = requestedItem.requestMetadata.searchQuery;
        Bundle requestExtras = requestedItem.requestMetadata.extras;
        if (searchQuery != null || hasVoiceSearchExtras(requestExtras)) {
            SettableFuture<MediaSession.MediaItemsWithStartPosition> future = SettableFuture.create();
            Maybe.fromCallable(() -> findVoiceSearchMedia(searchQuery, requestExtras))
                    .subscribeOn(Schedulers.io())
                    .subscribe(media -> {
                        long startPosition = SkipUtils.skipIntroIfNecessary(context, media);
                        startPosition = RewindAfterPauseUtils.calculatePositionWithRewind(
                                (int) startPosition, media.getLastPlayedTimeStatistics());
                        future.set(new MediaSession.MediaItemsWithStartPosition(
                                Collections.singletonList(MediaItemAdapter.fromPlayable(context, media, false)),
                                0, startPosition));
                    }, error -> {
                        Log.e(TAG, "Voice search failed", error);
                        future.set(new MediaSession.MediaItemsWithStartPosition(
                                Collections.emptyList(), index, startPositionMs));
                    },
                        () -> future.set(new MediaSession.MediaItemsWithStartPosition(
                                Collections.emptyList(), index, startPositionMs)));
            return future;
        }
        SettableFuture<MediaSession.MediaItemsWithStartPosition> future = SettableFuture.create();
        Single.fromCallable(
                () -> {
                    List<MediaItem> updatedItems = onAddMediaItems(mediaSession, controller, mediaItems).get();
                    if (updatedItems.isEmpty() || index < 0 || index >= updatedItems.size()) {
                        return new Pair<List<MediaItem>, FeedMedia>(Collections.emptyList(), null);
                    }
                    long mediaId = Long.parseLong(updatedItems.get(index).mediaId);
                    FeedMedia mediaDetails = DBReader.getFeedMedia(mediaId);
                    return new Pair<>(updatedItems, mediaDetails);
                })
                .subscribeOn(Schedulers.io())
                .subscribe(result -> {
                    if (result.second == null || result.first.isEmpty()) {
                        future.set(new MediaSession.MediaItemsWithStartPosition(
                                Collections.emptyList(), index, startPositionMs));
                        return;
                    }
                    long startPosition = startPositionMs;
                    if (startPosition == C.TIME_UNSET) {
                        startPosition = SkipUtils.skipIntroIfNecessary(context, result.second);
                        startPosition = RewindAfterPauseUtils.calculatePositionWithRewind(
                                (int) startPosition, result.second.getLastPlayedTimeStatistics());
                    }
                    future.set(new MediaSession.MediaItemsWithStartPosition(result.first, index, startPosition));
                }, error -> {
                    Log.e(TAG, "Failed to load media", error);
                    future.set(new MediaSession.MediaItemsWithStartPosition(
                            Collections.emptyList(), index, startPositionMs));
                });
        return future;
    }

    @Override
    @NonNull
    public ListenableFuture<List<MediaItem>> onAddMediaItems(@NonNull MediaSession mediaSession,
            @NonNull MediaSession.ControllerInfo controller, @NonNull List<MediaItem> mediaItems) {

        if (mediaItems.isEmpty()) {
            return Futures.immediateFuture(Collections.emptyList());
        }

        SettableFuture<List<MediaItem>> future = SettableFuture.create();
        Single.fromCallable(() -> enrichMediaItems(mediaItems))
                .subscribeOn(Schedulers.io())
                .subscribe(
                        items -> future.set(items.isEmpty() ? Collections.emptyList() : items),
                        error -> {
                            Log.e(TAG, "Failed to load media items", error);
                            future.set(Collections.emptyList());
                        }
                );
        return future;
    }

    @UnstableApi
    @Override
    @NonNull
    public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onPlaybackResumption(
            @NonNull MediaSession mediaSession, @NonNull MediaSession.ControllerInfo controller) {
        Log.d(TAG, "onPlaybackResumption() called");
        return playbackResumption(false);
    }

    @UnstableApi
    private ListenableFuture<MediaSession.MediaItemsWithStartPosition> playbackResumption(
            boolean fallbackToRecentEpisode) {
        SettableFuture<MediaSession.MediaItemsWithStartPosition> future = SettableFuture.create();
        Maybe.fromCallable(() -> findResumableMedia(fallbackToRecentEpisode))
                .subscribeOn(Schedulers.io())
                .subscribe(
                        media -> {
                            long startPosition = SkipUtils.skipIntroIfNecessary(context, media);
                            startPosition = RewindAfterPauseUtils.calculatePositionWithRewind(
                                    (int) startPosition, media.getLastPlayedTimeStatistics());
                            Log.d(TAG, "onPlaybackResumption: resuming id=" + media.getId()
                                    + ", title=" + (media.getItem() != null ? media.getItem().getTitle() : "null")
                                    + ", startPosition=" + startPosition);
                            MediaSession.MediaItemsWithStartPosition result =
                                    new MediaSession.MediaItemsWithStartPosition(
                                            Collections.singletonList(
                                                    MediaItemAdapter.fromPlayable(context, media, false)),
                                            0, startPosition);
                            future.set(result);
                        },
                        future::setException,
                        () -> {
                            Log.d(TAG, "onPlaybackResumption: nothing to resume");
                            future.set(new MediaSession.MediaItemsWithStartPosition(
                                    Collections.emptyList(), C.INDEX_UNSET, C.TIME_UNSET));
                        }
                );
        return future;
    }

    @Override
    @NonNull
    @UnstableApi
    public ListenableFuture<LibraryResult<MediaItem>> onGetLibraryRoot(
            @NonNull MediaLibraryService.MediaLibrarySession session, @NonNull MediaSession.ControllerInfo browser,
            @Nullable MediaLibraryService.LibraryParams params) {
        Bundle rootExtras = new Bundle();
        rootExtras.putBoolean(MediaConstants.BROWSER_SERVICE_EXTRAS_KEY_SEARCH_SUPPORTED, true);
        rootExtras.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM);
        rootExtras.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM);
        final MediaLibraryService.LibraryParams libraryParams = new MediaLibraryService.LibraryParams.Builder()
                .setExtras(rootExtras).build();
        if (params != null && params.isOffline) {
            return Futures.immediateFuture(LibraryResult.ofItem(
                    createBrowsableMediaItem(MEDIA_ID_DOWNLOADS), libraryParams));
        }
        if (params != null && params.isRecent) {
            return Futures.immediateFuture(LibraryResult.ofItem(
                    createBrowsableMediaItem(MEDIA_ID_CONTINUE_LISTENING), libraryParams));
        }
        if (params != null && params.isSuggested) {
            return Futures.immediateFuture(LibraryResult.ofItem(
                    createBrowsableMediaItem(MEDIA_ID_HOME), libraryParams));
        }
        if ("com.google.android.googlequicksearchbox".equals(browser.getPackageName())) {
            // Android Auto "for you" screen
            return Futures.immediateFuture(LibraryResult.ofItem(
                    createBrowsableMediaItem(MEDIA_ID_CONTINUE_LISTENING), libraryParams));
        }
        return Futures.immediateFuture(LibraryResult.ofItem(createBrowsableMediaItem(MEDIA_ID_ROOT), libraryParams));
    }

    @Override
    @NonNull
    public ListenableFuture<LibraryResult<MediaItem>> onGetItem(
            @NonNull MediaLibraryService.MediaLibrarySession session,
            @NonNull MediaSession.ControllerInfo browser, @NonNull String mediaId) {
        if (BROWSABLE_MEDIA_IDS.contains(mediaId) || mediaId.startsWith(MediaItemAdapter.MEDIA_ID_FEED_PREFIX)) {
            SettableFuture<LibraryResult<MediaItem>> future = SettableFuture.create();
            Maybe.fromCallable(() -> createBrowsableMediaItem(mediaId))
                    .subscribeOn(Schedulers.io())
                    .subscribe(item -> future.set(LibraryResult.ofItem(item, null)),
                            future::setException,
                            () -> future.set(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)));
            return future;
        }
        return MediaLibraryService.MediaLibrarySession.Callback.super.onGetItem(session, browser, mediaId);
    }

    @Override
    @NonNull
    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetChildren(
            @NonNull MediaLibraryService.MediaLibrarySession session, @NonNull MediaSession.ControllerInfo browser,
            @NonNull String parentId, int page, int pageSizeRequest,
            @Nullable MediaLibraryService.LibraryParams params) {
        final int pageSize = Math.min(100, pageSizeRequest); // Safety limit when calling application wants too much
        SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();

        switch (parentId) {
            case MEDIA_ID_ROOT:
                Single.fromCallable(() -> {
                    ImmutableList.Builder<MediaItem> builder = ImmutableList.builder();
                    for (String tabId : UserPreferences.getAndroidAutoVisibleTabs()) {
                        MediaItem tabItem = createBrowsableMediaItem(tabId);
                        if (tabItem != null) {
                            builder.add(tabItem);
                        }
                    }
                    return builder.build();
                })
                        .subscribeOn(Schedulers.io())
                        .subscribe(items -> future.set(LibraryResult.ofItemList(items, params)),
                                future::setException);
                return future;
            case MEDIA_ID_HOME:
                Single.fromCallable(() -> paginate(loadHomeItems(), page, pageSize))
                        .subscribeOn(Schedulers.io())
                        .subscribe(items -> future.set(LibraryResult.ofItemList(items, params)),
                                error -> {
                                    Log.e(TAG, "Failed to load home", error);
                                    future.set(LibraryResult.ofItemList(ImmutableList.of(), params));
                                });
                return future;
            case MEDIA_ID_CURRENT_CHAPTERS:
                Single.fromCallable(() -> paginate(loadCurrentChaptersMediaItems(), page, pageSize))
                        .subscribeOn(Schedulers.io())
                        .subscribe(items -> future.set(LibraryResult.ofItemList(items, params)),
                                error -> {
                                    Log.e(TAG, "Failed to load chapters", error);
                                    future.set(LibraryResult.ofItemList(ImmutableList.of(), params));
                                });
                return future;
            case MEDIA_ID_SUBSCRIPTIONS:
                Single.fromCallable(() -> paginate(loadSubscriptionItems(), page, pageSize))
                        .subscribeOn(Schedulers.io())
                        .subscribe(
                                items -> future.set(LibraryResult.ofItemList(items, params)),
                                future::setException);
                return future;
            case MEDIA_ID_CONTINUE_LISTENING:
                Single.fromCallable(() -> paginate(loadContinueListeningBrowseItems(), page, pageSize))
                        .subscribeOn(Schedulers.io())
                        .subscribe(
                                items -> future.set(LibraryResult.ofItemList(items, params)),
                                error -> {
                                    Log.e(TAG, "Failed to load continue listening", error);
                                    future.set(LibraryResult.ofItemList(ImmutableList.of(), params));
                                }
                        );
                return future;
            default: // Episodes lists
                Single.fromCallable(() -> {
                    boolean hidePlayed = UserPreferences.isAndroidAutoHidePlayedEpisodes();
                    if (parentId.startsWith(MediaItemAdapter.MEDIA_ID_FEED_PREFIX)) {
                        long feedId = parseFeedId(parentId);
                        if (feedId < 0) {
                            return ImmutableList.<MediaItem>of();
                        }
                        Feed feed = DBReader.getFeed(feedId, false, 0, 0);
                        if (feed == null) {
                            return ImmutableList.<MediaItem>of();
                        }
                        FeedItemFilter filter = feed.getItemFilter() != null
                                ? feed.getItemFilter() : FeedItemFilter.unfiltered();
                        if (hidePlayed) {
                            filter = applyHidePlayed(filter);
                        }
                        List<FeedItem> feedItems = DBReader.getFeedItemList(
                                feed, filter, feed.getSortOrder(), page * pageSize, pageSize);
                        return MediaItemAdapter.fromItemList(context, feedItems, true);
                    }
                    List<FeedItem> episodes = switch (parentId) {
                        case MEDIA_ID_QUEUE -> paginate(DBReader.getQueue(), page, pageSize);
                        case MEDIA_ID_DOWNLOADS -> {
                            FeedItemFilter filter = new FeedItemFilter(FeedItemFilter.DOWNLOADED);
                            yield DBReader.getEpisodes(page * pageSize, pageSize,
                                    hidePlayed ? applyHidePlayed(filter) : filter,
                                    UserPreferences.getDownloadsSortedOrder());
                        }
                        case MEDIA_ID_EPISODES -> {
                            FeedItemFilter filter = new FeedItemFilter(UserPreferences.getPrefFilterAllEpisodes());
                            yield DBReader.getEpisodes(page * pageSize, pageSize,
                                    hidePlayed ? applyHidePlayed(filter) : filter,
                                    UserPreferences.getAllEpisodesSortOrder());
                        }
                        case MEDIA_ID_INBOX -> {
                            FeedItemFilter filter = new FeedItemFilter(FeedItemFilter.NEW);
                            yield DBReader.getEpisodes(page * pageSize, pageSize,
                                    hidePlayed ? applyHidePlayed(filter) : filter,
                                    UserPreferences.getInboxSortedOrder());
                        }
                        case MEDIA_ID_FAVORITES -> {
                            FeedItemFilter filter = new FeedItemFilter(FeedItemFilter.IS_FAVORITE);
                            yield DBReader.getEpisodes(page * pageSize, pageSize,
                                    hidePlayed ? applyHidePlayed(filter) : filter,
                                    SortOrder.DATE_NEW_OLD);
                        }
                        default -> throw new IllegalArgumentException("Unknown parentId: " + parentId);
                    };
                    return MediaItemAdapter.fromItemList(context, episodes, false);
                })
                        .subscribeOn(Schedulers.io())
                        .subscribe(items -> future.set(LibraryResult.ofItemList(items, params)),
                                future::setException);
                return future;
        }
    }

    @Override
    @NonNull
    public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetSearchResult(
            @NonNull MediaLibraryService.MediaLibrarySession session, @NonNull MediaSession.ControllerInfo browser,
            @NonNull String query, int page, int pageSize, @Nullable MediaLibraryService.LibraryParams params) {
        final int boundedPageSize = Math.min(100, pageSize);
        SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future = SettableFuture.create();
        Single.fromCallable(() -> paginate(searchBrowseItems(query), page, boundedPageSize))
                .subscribeOn(Schedulers.io())
                .subscribe(items -> future.set(LibraryResult.ofItemList(items, params)),
                        future::setException);
        return future;
    }

    static <T> ImmutableList<T> paginate(List<T> items, int page, int pageSize) {
        if (page < 0 || pageSize <= 0) {
            return ImmutableList.of();
        }
        long fromIndexLong = (long) page * pageSize;
        if (fromIndexLong >= items.size()) {
            return ImmutableList.of();
        }
        int fromIndex = (int) fromIndexLong;
        int toIndex = (int) Math.min(items.size(), fromIndexLong + pageSize);
        return ImmutableList.copyOf(items.subList(fromIndex, toIndex));
    }

    @Override
    @NonNull
    public ListenableFuture<LibraryResult<Void>> onSearch(@NonNull MediaLibraryService.MediaLibrarySession session,
              @NonNull MediaSession.ControllerInfo browser, @NonNull String query,
              @Nullable MediaLibraryService.LibraryParams params) {
        if (query.isEmpty()) {
            session.notifySearchResultChanged(browser, query, 0, params);
            return Futures.immediateFuture(LibraryResult.ofVoid());
        }
        Single.fromCallable(() -> searchBrowseItems(query))
                .subscribeOn(Schedulers.io())
                .subscribe(
                        items -> session.notifySearchResultChanged(browser, query, items.size(), params),
                        error -> {
                            Log.e(TAG, "Search failed", error);
                            session.notifySearchResultChanged(browser, query, 0, params);
                        });
        return Futures.immediateFuture(LibraryResult.ofVoid());
    }

    @UnstableApi
    @WorkerThread
    private ListenableFuture<MediaSession.MediaItemsWithStartPosition> resolveChapterPlaybackItem(
            String chapterMediaId, int fallbackIndex, long fallbackStartPositionMs) {
        SettableFuture<MediaSession.MediaItemsWithStartPosition> future = SettableFuture.create();
        Maybe.fromCallable(() -> {
            String remainder = chapterMediaId.substring(MediaItemAdapter.MEDIA_ID_CHAPTER_PREFIX.length());
            int colon = remainder.indexOf(':');
            if (colon <= 0 || colon >= remainder.length() - 1) {
                return null;
            }
            long mediaId = Long.parseLong(remainder.substring(0, colon));
            long chapterStartMs = Math.max(0L, Long.parseLong(remainder.substring(colon + 1)));
            FeedMedia media = DBReader.getFeedMedia(mediaId);
            if (media == null) {
                return null;
            }
            if (media.getDuration() > 0) {
                chapterStartMs = Math.min(chapterStartMs, media.getDuration());
            }
            return new Pair<>(media, chapterStartMs);
        })
                .subscribeOn(Schedulers.io())
                .subscribe(pair -> future.set(new MediaSession.MediaItemsWithStartPosition(
                                Collections.singletonList(MediaItemAdapter.fromPlayable(context, pair.first, false)),
                                0, pair.second)),
                        error -> {
                            Log.e(TAG, "Failed to load chapter media", error);
                            future.set(new MediaSession.MediaItemsWithStartPosition(
                                    Collections.emptyList(), fallbackIndex, fallbackStartPositionMs));
                        },
                        () -> future.set(new MediaSession.MediaItemsWithStartPosition(
                                Collections.emptyList(), fallbackIndex, fallbackStartPositionMs)));
        return future;
    }

    @WorkerThread
    @Nullable
    public static FeedMedia findVoiceSearchMedia(@Nullable String searchQuery, @Nullable Bundle extras) {
        VoiceIntent intent = resolveVoiceSearchIntent(searchQuery, extras);
        if (intent == VoiceIntent.RESUME) {
            return findResumableMedia(true);
        }
        if (intent != VoiceIntent.NONE) {
            FeedMedia media = findVoiceIntentMedia(intent);
            if (media == null && (intent == VoiceIntent.QUEUE || intent == VoiceIntent.INBOX)) {
                return findResumableMedia(true);
            }
            return media;
        }
        List<String> candidates = extractVoiceSearchCandidates(searchQuery, extras);
        if (candidates.isEmpty()) {
            return findResumableMedia(true);
        }
        for (String candidate : candidates) {
            FeedMedia media = findBestVoiceSearchMedia(candidate);
            if (media != null) {
                return media;
            }
        }
        return null;
    }

    @WorkerThread
    @Nullable
    private static FeedMedia findResumableMedia(boolean fallbackToRecentEpisode) {
        FeedMedia media = DBReader.getFeedMedia(PlaybackPreferences.getCurrentlyPlayingFeedMediaId());
        if (media == null) {
            Log.d(TAG, "onPlaybackResumption: trying paused queue now");
            List<FeedItem> recentQueue = DBReader.getPausedQueue(1);
            if (!recentQueue.isEmpty()) {
                media = recentQueue.get(0).getMedia();
            }
        }
        if (media == null && fallbackToRecentEpisode) {
            for (FeedItem item : DBReader.getQueue()) {
                if (item.getMedia() != null) {
                    return item.getMedia();
                }
            }
            media = findFirstPlayable(new FeedItemFilter(FeedItemFilter.UNPLAYED));
        }
        if (media == null && fallbackToRecentEpisode) {
            Log.d(TAG, "onPlaybackResumption: trying recent episodes now");
            media = findFirstPlayable(FeedItemFilter.unfiltered());
        }
        return media;
    }

    private static boolean hasVoiceSearchExtras(@Nullable Bundle extras) {
        if (extras == null) {
            return false;
        }
        return !TextUtils.isEmpty(extras.getString(MediaStore.EXTRA_MEDIA_ARTIST))
                || !TextUtils.isEmpty(extras.getString(MediaStore.EXTRA_MEDIA_ALBUM))
                || !TextUtils.isEmpty(extras.getString(MediaStore.EXTRA_MEDIA_TITLE))
                || !TextUtils.isEmpty(extras.getString(MediaStore.EXTRA_MEDIA_PLAYLIST))
                || !TextUtils.isEmpty(extras.getString(MediaStore.EXTRA_MEDIA_GENRE));
    }

    static VoiceIntent resolveVoiceSearchIntent(@Nullable String searchQuery, @Nullable Bundle extras) {
        if (extras != null) {
            String playlist = extras.getString(MediaStore.EXTRA_MEDIA_PLAYLIST);
            if (!TextUtils.isEmpty(playlist)) {
                VoiceIntent playlistIntent = mapNormalizedVoiceIntent(normalizeVoiceQuery(playlist));
                if (playlistIntent != VoiceIntent.NONE && playlistIntent != VoiceIntent.RESUME) {
                    return playlistIntent;
                }
            }
        }
        if (searchQuery == null && !hasVoiceSearchExtras(extras)) {
            return VoiceIntent.NONE;
        }
        if (searchQuery != null && searchQuery.trim().isEmpty()) {
            return hasVoiceSearchExtras(extras) ? VoiceIntent.NONE : VoiceIntent.RESUME;
        }
        if (searchQuery == null) {
            return VoiceIntent.NONE;
        }
        return mapNormalizedVoiceIntent(normalizeVoiceQuery(searchQuery));
    }

    private static VoiceIntent mapNormalizedVoiceIntent(String normalized) {
        switch (normalized) {
            case "":
            case "samvegapod":
            case "something":
            case "anything":
            case "podcast":
            case "podcasts":
            case "episode":
            case "episodes":
            case "audio":
            case "continue":
            case "resume":
            case "current":
            case "continue listening":
            case "listening":
                return VoiceIntent.RESUME;
            case "queue":
            case "up next":
            case "playlist":
            case "next":
                return VoiceIntent.QUEUE;
            case "favorite":
            case "favorites":
            case "starred":
                return VoiceIntent.FAVORITES;
            case "download":
            case "downloads":
            case "downloaded":
            case "offline":
                return VoiceIntent.DOWNLOADS;
            case "inbox":
            case "new":
            case "latest":
            case "recent":
                return VoiceIntent.INBOX;
            default:
                return VoiceIntent.NONE;
        }
    }

    private static String normalizeVoiceQuery(String raw) {
        String normalized = raw.toLowerCase(Locale.ROOT).trim().replaceAll("\\s+", " ");
        String[] prefixes = {
                "play ", "start ", "listen to ", "open ", "pull up ", "put on ",
                "my ", "the ", "a ", "an ", "some ", "any ",
                "podcast ", "podcasts ", "episodes ", "episode "
        };
        String[] suffixes = {
                " on samvegapod", " in samvegapod", " with samvegapod", " using samvegapod",
                " from samvegapod", " podcasts", " podcast", " episodes", " episode",
                " the", " my", " a", " an", " some", " any"
        };
        boolean stripped;
        do {
            stripped = false;
            for (String prefix : prefixes) {
                if (normalized.startsWith(prefix)) {
                    normalized = normalized.substring(prefix.length()).trim();
                    stripped = true;
                }
            }
            for (String suffix : suffixes) {
                if (normalized.endsWith(suffix)) {
                    normalized = normalized.substring(0, normalized.length() - suffix.length()).trim();
                    stripped = true;
                }
            }
        } while (stripped);
        return normalized;
    }

    static String cleanMediaSearchQuery(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        String cleaned = raw.trim().replaceAll("\\s+", " ");
        String[] prefixes = {
                "play ", "start ", "listen to ", "open ", "pull up ", "put on ",
                "latest episode of ", "newest episode of ", "new episode of ",
                "most recent episode of ", "last episode of ", "an episode of ",
                "episode of ", "episodes of ", "the ", "podcast "
        };
        String[] suffixes = {
                " on samvegapod", " in samvegapod", " with samvegapod", " using samvegapod",
                " from samvegapod", " podcasts", " podcast", " episodes", " episode"
        };
        boolean stripped;
        do {
            stripped = false;
            String lower = cleaned.toLowerCase(Locale.ROOT);
            for (String prefix : prefixes) {
                if (lower.startsWith(prefix)) {
                    cleaned = cleaned.substring(prefix.length()).trim();
                    lower = cleaned.toLowerCase(Locale.ROOT);
                    stripped = true;
                }
            }
            for (String suffix : suffixes) {
                if (lower.endsWith(suffix)) {
                    cleaned = cleaned.substring(0, cleaned.length() - suffix.length()).trim();
                    lower = cleaned.toLowerCase(Locale.ROOT);
                    stripped = true;
                }
            }
        } while (stripped);
        return cleaned;
    }

    static List<String> extractVoiceSearchCandidates(@Nullable String searchQuery, @Nullable Bundle extras) {
        LinkedHashSet<String> candidates = new LinkedHashSet<>();
        if (extras != null) {
            String focus = extras.getString(MediaStore.EXTRA_MEDIA_FOCUS);
            if (MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE.equals(focus)) {
                addIfNotEmpty(candidates, extras.getString(MediaStore.EXTRA_MEDIA_ALBUM));
            } else if (MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE.equals(focus)) {
                addIfNotEmpty(candidates, extras.getString(MediaStore.EXTRA_MEDIA_ARTIST));
            } else if (MediaStore.Audio.Playlists.ENTRY_CONTENT_TYPE.equals(focus)) {
                addIfNotEmpty(candidates, extras.getString(MediaStore.EXTRA_MEDIA_PLAYLIST));
            } else if (!TextUtils.isEmpty(focus)) {
                addIfNotEmpty(candidates, extras.getString(MediaStore.EXTRA_MEDIA_TITLE));
            }
            addIfNotEmpty(candidates, extras.getString(MediaStore.EXTRA_MEDIA_TITLE));
            addIfNotEmpty(candidates, extras.getString(MediaStore.EXTRA_MEDIA_ALBUM));
            addIfNotEmpty(candidates, extras.getString(MediaStore.EXTRA_MEDIA_ARTIST));
            addIfNotEmpty(candidates, extras.getString(MediaStore.EXTRA_MEDIA_PLAYLIST));
        }
        String cleanedQuery = cleanMediaSearchQuery(searchQuery);
        addIfNotEmpty(candidates, cleanedQuery);
        addIfNotEmpty(candidates, searchQuery);
        return new ArrayList<>(candidates);
    }

    @Nullable
    public static String getBestFallbackSearchQuery(@Nullable String searchQuery, @Nullable Bundle extras) {
        List<String> candidates = extractVoiceSearchCandidates(searchQuery, extras);
        return candidates.isEmpty() ? null : candidates.get(0);
    }

    private static void addIfNotEmpty(Set<String> target, @Nullable String value) {
        if (value != null) {
            String trimmed = value.trim();
            if (!trimmed.isEmpty()) {
                target.add(trimmed);
            }
        }
    }

    @Nullable
    static String extractStructuredVoiceQuery(@Nullable String searchQuery, @Nullable Bundle extras) {
        if (extras != null && (searchQuery == null || searchQuery.trim().isEmpty())) {
            String title = extras.getString(MediaStore.EXTRA_MEDIA_TITLE);
            if (!TextUtils.isEmpty(title)) {
                return title.trim();
            }
            String album = extras.getString(MediaStore.EXTRA_MEDIA_ALBUM);
            if (!TextUtils.isEmpty(album)) {
                return album.trim();
            }
            String artist = extras.getString(MediaStore.EXTRA_MEDIA_ARTIST);
            if (!TextUtils.isEmpty(artist)) {
                return artist.trim();
            }
            String playlist = extras.getString(MediaStore.EXTRA_MEDIA_PLAYLIST);
            if (!TextUtils.isEmpty(playlist)) {
                return playlist.trim();
            }
        }
        return searchQuery != null ? searchQuery.trim() : null;
    }

    @WorkerThread
    @Nullable
    private static FeedMedia findVoiceIntentMedia(VoiceIntent intent) {
        switch (intent) {
            case QUEUE:
                for (FeedItem item : DBReader.getQueue()) {
                    if (item.getMedia() != null) {
                        return item.getMedia();
                    }
                }
                return null;
            case FAVORITES: {
                FeedMedia match = findFirstPlayable(
                        new FeedItemFilter(FeedItemFilter.IS_FAVORITE, FeedItemFilter.UNPLAYED));
                return match != null ? match : findFirstPlayable(new FeedItemFilter(FeedItemFilter.IS_FAVORITE));
            }
            case DOWNLOADS: {
                FeedMedia match = findFirstPlayable(
                        new FeedItemFilter(FeedItemFilter.DOWNLOADED, FeedItemFilter.UNPLAYED));
                return match != null ? match : findFirstPlayable(new FeedItemFilter(FeedItemFilter.DOWNLOADED));
            }
            case INBOX: {
                FeedMedia match = findFirstPlayable(new FeedItemFilter(FeedItemFilter.NEW));
                return match != null ? match : findFirstPlayable(new FeedItemFilter(FeedItemFilter.UNPLAYED));
            }
            case RESUME:
            case NONE:
            default:
                return null;
        }
    }

    @WorkerThread
    @Nullable
    private static FeedMedia findFirstPlayable(FeedItemFilter filter) {
        List<FeedItem> items = DBReader.getEpisodes(0, 10, filter, SortOrder.DATE_NEW_OLD);
        for (FeedItem item : items) {
            if (item.getMedia() != null) {
                return item.getMedia();
            }
        }
        return null;
    }

    @WorkerThread
    private ImmutableList<MediaItem> loadContinueListeningItems(int limit) {
        List<FeedItem> result = new ArrayList<>();
        Set<Long> seenIds = new HashSet<>();
        FeedMedia current = DBReader.getFeedMedia(PlaybackPreferences.getCurrentlyPlayingFeedMediaId());
        if (current != null && current.getItem() != null && seenIds.add(current.getItem().getId())) {
            result.add(current.getItem());
        }
        for (FeedItem item : DBReader.getPausedQueue(limit)) {
            if (item.getMedia() != null && item.getMedia().getPosition() > 0 && seenIds.add(item.getId())) {
                result.add(item);
            }
        }
        List<FeedItem> paused = DBReader.getEpisodes(0, limit,
                new FeedItemFilter(FeedItemFilter.PAUSED), SortOrder.DATE_NEW_OLD);
        for (FeedItem item : paused) {
            if (item.getMedia() != null && item.getMedia().getPosition() > 0 && seenIds.add(item.getId())) {
                result.add(item);
            }
        }
        if (result.size() > limit) {
            result = result.subList(0, limit);
        }
        return MediaItemAdapter.fromItemList(context, result);
    }

    @WorkerThread
    private ImmutableList<MediaItem> loadContinueListeningBrowseItems() {
        ImmutableList.Builder<MediaItem> builder = ImmutableList.builder();
        if (currentMediaHasMultipleChapters()) {
            builder.add(createBrowsableMediaItem(MEDIA_ID_CURRENT_CHAPTERS));
        }
        builder.addAll(loadContinueListeningItems(CONTINUE_LISTENING_NUM_EPISODES));
        return builder.build();
    }

    @WorkerThread
    private ImmutableList<MediaItem> loadHomeItems() {
        ImmutableList.Builder<MediaItem> builder = ImmutableList.builder();
        Set<String> seenMediaIds = new HashSet<>();
        if (currentMediaHasMultipleChapters()) {
            builder.add(createBrowsableMediaItem(MEDIA_ID_CURRENT_CHAPTERS));
        }
        String continueGroup = context.getString(R.string.aa_group_continue_listening);
        for (MediaItem item : loadContinueListeningItems(4)) {
            if (seenMediaIds.add(item.mediaId)) {
                builder.add(MediaItemAdapter.withGroupTitle(item, continueGroup));
            }
        }
        String upNextGroup = context.getString(R.string.aa_group_up_next);
        int upNextAdded = 0;
        for (MediaItem item : MediaItemAdapter.fromItemList(context, DBReader.getQueue())) {
            if (upNextAdded >= 5) {
                break;
            }
            if (seenMediaIds.add(item.mediaId)) {
                builder.add(MediaItemAdapter.withGroupTitle(item, upNextGroup));
                upNextAdded++;
            }
        }
        String latestGroup = context.getString(R.string.aa_group_latest);
        List<FeedItem> latest = DBReader.getEpisodes(0, 10,
                new FeedItemFilter(FeedItemFilter.UNPLAYED), SortOrder.DATE_NEW_OLD);
        int latestAdded = 0;
        for (MediaItem item : MediaItemAdapter.fromItemList(context, latest)) {
            if (latestAdded >= 5) {
                break;
            }
            if (seenMediaIds.add(item.mediaId)) {
                builder.add(MediaItemAdapter.withGroupTitle(item, latestGroup));
                latestAdded++;
            }
        }
        return builder.build();
    }

    @WorkerThread
    private boolean currentMediaHasMultipleChapters() {
        List<Chapter> chapters = getCurrentMediaChapters();
        return chapters != null && chapters.size() > 1;
    }

    @WorkerThread
    @Nullable
    private List<Chapter> getCurrentMediaChapters() {
        FeedMedia media = DBReader.getFeedMedia(PlaybackPreferences.getCurrentlyPlayingFeedMediaId());
        if (media == null) {
            return null;
        }
        List<Chapter> cached = ChapterUtils.getCachedChapters(media);
        return cached != null ? cached : media.getChapters();
    }

    @WorkerThread
    private ImmutableList<MediaItem> loadCurrentChaptersMediaItems() {
        FeedMedia media = DBReader.getFeedMedia(PlaybackPreferences.getCurrentlyPlayingFeedMediaId());
        if (media == null) {
            return ImmutableList.of();
        }
        List<Chapter> chapters = ChapterUtils.getCachedChapters(media);
        if (chapters == null) {
            chapters = media.getChapters();
        }
        if (chapters == null || chapters.isEmpty()) {
            return ImmutableList.of();
        }
        String fallbackArtwork = ImageResourceUtils.getEpisodeListImageLocation(media);
        if (TextUtils.isEmpty(fallbackArtwork) && media.getItem() != null && media.getItem().getFeed() != null) {
            fallbackArtwork = media.getItem().getFeed().getImageUrl();
        }
        ImmutableList.Builder<MediaItem> builder = ImmutableList.builder();
        for (int i = 0; i < chapters.size(); i++) {
            Chapter chapter = chapters.get(i);
            String artworkUrl = !TextUtils.isEmpty(chapter.getImageUrl()) ? chapter.getImageUrl() : fallbackArtwork;
            builder.add(MediaItemAdapter.fromChapter(context, media.getId(), chapter, i, artworkUrl));
        }
        return builder.build();
    }

    @WorkerThread
    private ImmutableList<MediaItem> loadSubscriptionItems() {
        String orderMode = UserPreferences.getAndroidAutoSubscriptionOrderMode();
        FeedOrder feedOrder = resolveFeedOrder(orderMode);
        NavDrawerData drawerData = DBReader.getNavDrawerData(
                null, feedOrder, FeedCounter.SHOW_UNPLAYED, Feed.STATE_SUBSCRIBED);
        List<Feed> feeds = new ArrayList<>(drawerData.feeds);
        if (UserPreferences.AA_SUB_ORDER_CUSTOM.equals(orderMode)) {
            List<Long> customOrder = UserPreferences.getAndroidAutoCustomSubscriptionOrder();
            Map<Long, Integer> indexMap = new HashMap<>();
            for (int i = 0; i < customOrder.size(); i++) {
                indexMap.put(customOrder.get(i), i);
            }
            Collections.sort(feeds, (lhs, rhs) -> {
                Integer lhsIdx = indexMap.get(lhs.getId());
                Integer rhsIdx = indexMap.get(rhs.getId());
                int cmp = Integer.compare(
                        lhsIdx != null ? lhsIdx : Integer.MAX_VALUE,
                        rhsIdx != null ? rhsIdx : Integer.MAX_VALUE);
                if (cmp != 0) {
                    return cmp;
                }
                String lhsTitle = lhs.getTitle() != null ? lhs.getTitle() : "";
                String rhsTitle = rhs.getTitle() != null ? rhs.getTitle() : "";
                return lhsTitle.compareToIgnoreCase(rhsTitle);
            });
        }
        if (UserPreferences.isAndroidAutoGroupSubscriptionsByTag()) {
            Map<String, List<Feed>> grouped = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            String untaggedGroup = context.getString(R.string.aa_untagged_group);
            List<Feed> untagged = new ArrayList<>();
            for (Feed feed : feeds) {
                FeedPreferences prefs = feed.getPreferences();
                boolean hasUserTag = false;
                if (prefs != null && prefs.getTags() != null) {
                    for (String tag : prefs.getTags()) {
                        if (!TextUtils.isEmpty(tag)
                                && !FeedPreferences.TAG_ROOT.equals(tag)
                                && !FeedPreferences.TAG_UNTAGGED.equals(tag)) {
                            grouped.computeIfAbsent(tag, ignored -> new ArrayList<>()).add(feed);
                            hasUserTag = true;
                        }
                    }
                }
                if (!hasUserTag) {
                    untagged.add(feed);
                }
            }
            ImmutableList.Builder<MediaItem> builder = ImmutableList.builder();
            for (Map.Entry<String, List<Feed>> entry : grouped.entrySet()) {
                for (Feed feed : entry.getValue()) {
                    Integer unplayed = drawerData.feedCounters.get(feed.getId());
                    int count = unplayed != null ? unplayed : 0;
                    MediaItem item = MediaItemAdapter.fromFeed(context, feed, formatUnplayedSubtitle(count));
                    builder.add(MediaItemAdapter.withGroupTitle(item, entry.getKey()));
                }
            }
            for (Feed feed : untagged) {
                Integer unplayed = drawerData.feedCounters.get(feed.getId());
                int count = unplayed != null ? unplayed : 0;
                MediaItem item = MediaItemAdapter.fromFeed(context, feed, formatUnplayedSubtitle(count));
                builder.add(MediaItemAdapter.withGroupTitle(item, untaggedGroup));
            }
            return builder.build();
        }
        ImmutableList.Builder<MediaItem> builder = ImmutableList.builder();
        for (Feed feed : feeds) {
            Integer unplayed = drawerData.feedCounters.get(feed.getId());
            int count = unplayed != null ? unplayed : 0;
            String subtitle = formatUnplayedSubtitle(count);
            builder.add(MediaItemAdapter.fromFeed(context, feed, subtitle));
        }
        return builder.build();
    }

    private FeedOrder resolveFeedOrder(String orderMode) {
        switch (orderMode) {
            case UserPreferences.AA_SUB_ORDER_RECENT:
                return FeedOrder.MOST_RECENT_EPISODE;
            case UserPreferences.AA_SUB_ORDER_UNPLAYED:
                return FeedOrder.COUNTER;
            case UserPreferences.AA_SUB_ORDER_ALPHABETICAL:
                return FeedOrder.ALPHABETICAL;
            case UserPreferences.AA_SUB_ORDER_MOST_PLAYED:
                return FeedOrder.MOST_PLAYED;
            case UserPreferences.AA_SUB_ORDER_CUSTOM:
            case UserPreferences.AA_SUB_ORDER_APP_DEFAULT:
            default:
                return UserPreferences.getFeedOrder();
        }
    }

    private String formatUnplayedSubtitle(int count) {
        if (count > 0) {
            return context.getResources().getQuantityString(R.plurals.aa_unplayed_count, count, count);
        }
        return context.getString(R.string.aa_all_played);
    }

    private FeedItemFilter applyHidePlayed(FeedItemFilter filter) {
        if (filter.showUnplayed) {
            return filter;
        }
        return new FeedItemFilter(filter.without(FeedItemFilter.PLAYED), FeedItemFilter.UNPLAYED);
    }

    @WorkerThread
    @Nullable
    private static FeedMedia findBestVoiceSearchMedia(String searchQuery) {
        List<Feed> matchingFeeds = DBReader.searchFeeds(searchQuery, FeedItemFilter.unfiltered());
        FeedMedia fromFeed = findFirstPlayableInSubscribedFeeds(matchingFeeds);
        if (fromFeed != null) {
            return fromFeed;
        }
        List<Feed> fuzzyFeeds = findFuzzySubscribedFeeds(searchQuery);
        fromFeed = findFirstPlayableInSubscribedFeeds(fuzzyFeeds);
        if (fromFeed != null) {
            return fromFeed;
        }
        List<FeedItem> results = DBReader.searchFeedItems(0, searchQuery, FeedItemFilter.unfiltered());
        FeedMedia firstMatch = null;
        for (FeedItem result : results) {
            if (result.getMedia() != null) {
                if (!result.isPlayed()) {
                    return result.getMedia();
                }
                if (firstMatch == null) {
                    firstMatch = result.getMedia();
                }
            }
        }
        return firstMatch;
    }

    @WorkerThread
    @Nullable
    private static FeedMedia findFirstPlayableInSubscribedFeeds(List<Feed> feeds) {
        for (Feed feed : feeds) {
            if (feed.getState() != Feed.STATE_SUBSCRIBED) {
                continue;
            }
            List<FeedItem> unplayed = DBReader.getFeedItemList(
                    feed, new FeedItemFilter(FeedItemFilter.UNPLAYED), SortOrder.DATE_NEW_OLD, 0, 10);
            for (FeedItem item : unplayed) {
                if (item.getMedia() != null) {
                    return item.getMedia();
                }
            }
            List<FeedItem> latest = DBReader.getFeedItemList(
                    feed, FeedItemFilter.unfiltered(), SortOrder.DATE_NEW_OLD, 0, 10);
            for (FeedItem item : latest) {
                if (item.getMedia() != null) {
                    return item.getMedia();
                }
            }
        }
        return null;
    }

    private static String normalizeForFuzzyMatch(@Nullable String raw) {
        if (TextUtils.isEmpty(raw)) {
            return "";
        }
        String normalized = raw.toLowerCase(Locale.ROOT)
                .replace("&", " and ")
                .replace("'", "")
                .replace("’", "")
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .trim()
                .replaceAll("\\s+", " ");
        if (normalized.startsWith("the ")) {
            normalized = normalized.substring(4).trim();
        }
        return normalized;
    }

    @WorkerThread
    private static List<Feed> findFuzzySubscribedFeeds(String searchQuery) {
        String normQuery = normalizeForFuzzyMatch(searchQuery);
        if (normQuery.isEmpty()) {
            return Collections.emptyList();
        }
        String[] tokens = normQuery.split(" ");
        List<Pair<Integer, Feed>> scored = new ArrayList<>();
        for (Feed feed : DBReader.getFeedList()) {
            if (feed.getState() != Feed.STATE_SUBSCRIBED) {
                continue;
            }
            String normTitle = normalizeForFuzzyMatch(feed.getTitle());
            String normAuthor = normalizeForFuzzyMatch(feed.getAuthor());
            int score = -1;
            if (!normTitle.isEmpty()) {
                if (normTitle.equals(normQuery)) {
                    score = 0;
                } else if (normTitle.startsWith(normQuery)) {
                    score = 1;
                } else if (normTitle.contains(normQuery)) {
                    score = 2;
                } else if (containsAllTokens(normTitle + " " + normAuthor, tokens)) {
                    score = 3;
                }
            }
            if (score < 0 && !normAuthor.isEmpty() && normAuthor.contains(normQuery)) {
                score = 4;
            }
            if (score >= 0) {
                scored.add(new Pair<>(score, feed));
            }
        }
        Collections.sort(scored, Comparator
                .comparingInt((Pair<Integer, Feed> pair) -> pair.first)
                .thenComparingInt(pair -> pair.second.getTitle() != null
                        ? pair.second.getTitle().length() : Integer.MAX_VALUE));
        List<Feed> result = new ArrayList<>(scored.size());
        for (Pair<Integer, Feed> pair : scored) {
            result.add(pair.second);
        }
        return result;
    }

    private static boolean containsAllTokens(String haystack, String[] tokens) {
        if (haystack.isEmpty() || tokens.length == 0) {
            return false;
        }
        for (String token : tokens) {
            if (!token.isEmpty() && !haystack.contains(token)) {
                return false;
            }
        }
        return true;
    }

    @WorkerThread
    private ImmutableList<MediaItem> searchBrowseItems(String query) {
        String cleaned = cleanMediaSearchQuery(query);
        String effectiveQuery = !cleaned.isEmpty() ? cleaned : query;
        ImmutableList.Builder<MediaItem> builder = ImmutableList.builder();
        Set<Long> seenFeedIds = new HashSet<>();
        List<Feed> matchingFeeds = DBReader.searchFeeds(effectiveQuery, FeedItemFilter.unfiltered());
        for (Feed feed : matchingFeeds) {
            if (feed.getState() == Feed.STATE_SUBSCRIBED && seenFeedIds.add(feed.getId())) {
                builder.add(MediaItemAdapter.fromFeed(context, feed, feed.getAuthor()));
            }
        }
        for (Feed feed : findFuzzySubscribedFeeds(effectiveQuery)) {
            if (seenFeedIds.add(feed.getId())) {
                builder.add(MediaItemAdapter.fromFeed(context, feed, feed.getAuthor()));
            }
        }
        List<FeedItem> items = DBReader.searchFeedItems(0, effectiveQuery, FeedItemFilter.unfiltered());
        builder.addAll(MediaItemAdapter.fromItemList(context, items));
        return builder.build();
    }

    @WorkerThread
    private List<MediaItem> enrichMediaItems(List<MediaItem> mediaItems) {
        ImmutableList.Builder<MediaItem> builder = ImmutableList.builder();
        for (MediaItem item : mediaItems) {
            String searchQuery = item.requestMetadata.searchQuery;
            Bundle requestExtras = item.requestMetadata.extras;
            if (searchQuery != null || hasVoiceSearchExtras(requestExtras)) {
                FeedMedia media = findVoiceSearchMedia(searchQuery, requestExtras);
                if (media != null) {
                    builder.add(MediaItemAdapter.fromPlayable(context, media, false));
                }
                continue;
            }
            try {
                long mediaId = Long.parseLong(item.mediaId);
                FeedMedia media = DBReader.getFeedMedia(mediaId);
                if (media == null) {
                    Log.e(TAG, "Media not found for ID: " + mediaId);
                    continue;
                }
                builder.add(MediaItemAdapter.fromPlayable(context, media, false));
            } catch (NumberFormatException e) {
                Log.e(TAG, "Invalid media ID: " + item.mediaId, e);
            }
        }
        return builder.build();
    }

    private Bundle listPlayableExtras() {
        Bundle extras = new Bundle();
        extras.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM);
        return extras;
    }

    private static long parseFeedId(String id) {
        if (!id.startsWith(MediaItemAdapter.MEDIA_ID_FEED_PREFIX)) {
            return -1L;
        }
        try {
            return Long.parseLong(id.substring(MediaItemAdapter.MEDIA_ID_FEED_PREFIX.length()));
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    @Nullable
    @WorkerThread
    private MediaItem createBrowsableMediaItem(String id) {
        if (id.startsWith(MediaItemAdapter.MEDIA_ID_FEED_PREFIX)) {
            long feedId = parseFeedId(id);
            if (feedId < 0) {
                return null;
            }
            Feed feed = DBReader.getFeed(feedId, false, 0, 0);
            return feed != null ? MediaItemAdapter.fromFeed(context, feed) : null;
        }
        switch (id) {
            case MEDIA_ID_ROOT:
                return MediaItemAdapter.from(context, MEDIA_ID_ROOT,
                        context.getString(R.string.app_name), R.drawable.ic_notification, null);
            case MEDIA_ID_HOME:
                return MediaItemAdapter.from(context, MEDIA_ID_HOME,
                        context.getString(R.string.aa_home_label), R.drawable.ic_feed_black,
                        null, listPlayableExtras());
            case MEDIA_ID_CURRENT_CHAPTERS: {
                List<Chapter> chapters = getCurrentMediaChapters();
                int count = chapters != null ? chapters.size() : 0;
                return MediaItemAdapter.from(context, MEDIA_ID_CURRENT_CHAPTERS,
                        context.getString(R.string.aa_current_chapters_label), R.drawable.ic_playlist_play_black,
                        context.getResources().getQuantityString(R.plurals.num_chapters, count, count),
                        listPlayableExtras());
            }
            case MEDIA_ID_QUEUE: {
                int numEpisodes = DBReader.getTotalEpisodeCount(new FeedItemFilter(FeedItemFilter.QUEUED));
                return MediaItemAdapter.from(context, MEDIA_ID_QUEUE,
                        context.getString(R.string.queue_label), R.drawable.ic_playlist_play_black,
                        context.getResources().getQuantityString(R.plurals.num_episodes, numEpisodes, numEpisodes),
                        listPlayableExtras());
            }
            case MEDIA_ID_DOWNLOADS: {
                int numEpisodes = DBReader.getTotalEpisodeCount(new FeedItemFilter(FeedItemFilter.DOWNLOADED));
                return MediaItemAdapter.from(context, MEDIA_ID_DOWNLOADS,
                        context.getString(R.string.downloads_label), R.drawable.ic_download_black,
                        context.getResources().getQuantityString(R.plurals.num_episodes, numEpisodes, numEpisodes),
                        listPlayableExtras());
            }
            case MEDIA_ID_EPISODES: {
                int numEpisodes = DBReader.getTotalEpisodeCount(new FeedItemFilter());
                return MediaItemAdapter.from(context, MEDIA_ID_EPISODES,
                        context.getString(R.string.episodes_label), R.drawable.ic_feed_black,
                        context.getResources().getQuantityString(R.plurals.num_episodes, numEpisodes, numEpisodes),
                        listPlayableExtras());
            }
            case MEDIA_ID_INBOX: {
                int numEpisodes = DBReader.getTotalEpisodeCount(new FeedItemFilter(FeedItemFilter.NEW));
                return MediaItemAdapter.from(context, MEDIA_ID_INBOX,
                        context.getString(R.string.inbox_label), R.drawable.ic_inbox_black,
                        context.getResources().getQuantityString(R.plurals.num_episodes, numEpisodes, numEpisodes),
                        listPlayableExtras());
            }
            case MEDIA_ID_FAVORITES: {
                int numEpisodes = DBReader.getTotalEpisodeCount(new FeedItemFilter(FeedItemFilter.IS_FAVORITE));
                return MediaItemAdapter.from(context, MEDIA_ID_FAVORITES,
                        context.getString(R.string.aa_favorites_label), R.drawable.ic_star_black,
                        context.getResources().getQuantityString(R.plurals.num_episodes, numEpisodes, numEpisodes),
                        listPlayableExtras());
            }
            case MEDIA_ID_SUBSCRIPTIONS: {
                Bundle extras = new Bundle();
                int style = UserPreferences.isAndroidAutoSubscriptionsGrid()
                        ? MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                        : MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM;
                extras.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, style);
                return MediaItemAdapter.from(context, MEDIA_ID_SUBSCRIPTIONS,
                        context.getString(R.string.subscriptions_label), R.drawable.ic_subscriptions_black,
                        null, extras);
            }
            case MEDIA_ID_CONTINUE_LISTENING:
                return MediaItemAdapter.from(context, MEDIA_ID_CONTINUE_LISTENING,
                        context.getString(R.string.current_playing_episode), R.drawable.ic_play_48dp_black,
                        null, listPlayableExtras());
            default:
                throw new IllegalArgumentException("ID not known: " + id);
        }
    }
}
