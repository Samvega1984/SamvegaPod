package de.danoeh.antennapod.playback.service;

import android.content.Intent;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.os.Bundle;
import android.util.Log;
import android.view.KeyEvent;
import android.webkit.URLUtil;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.car.app.connection.CarConnection;
import androidx.core.util.Pair;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.media3.common.C;
import androidx.media3.common.DeviceInfo;
import androidx.media3.common.ForwardingPlayer;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.util.Util;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.DefaultMediaNotificationProvider;
import androidx.media3.session.MediaLibraryService;
import androidx.media3.session.MediaSession;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionResult;
import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import de.danoeh.antennapod.event.MessageEvent;
import de.danoeh.antennapod.event.FeedItemEvent;
import de.danoeh.antennapod.event.FeedListUpdateEvent;
import de.danoeh.antennapod.event.PlayerErrorEvent;
import de.danoeh.antennapod.event.QueueEvent;
import de.danoeh.antennapod.event.StreamingConfirmationEvent;
import de.danoeh.antennapod.event.settings.AndroidAutoSettingsChangedEvent;
import de.danoeh.antennapod.event.settings.SkipIntroEndingChangedEvent;
import de.danoeh.antennapod.event.settings.SpeedPresetChangedEvent;
import de.danoeh.antennapod.event.settings.VolumeAdaptionChangedEvent;
import de.danoeh.antennapod.event.PlayerStatusEvent;
import de.danoeh.antennapod.event.playback.BufferUpdateEvent;
import de.danoeh.antennapod.event.playback.PlaybackPositionEvent;
import de.danoeh.antennapod.event.playback.PlaybackServiceEvent;
import de.danoeh.antennapod.event.playback.SleepTimerUpdatedEvent;
import de.danoeh.antennapod.event.playback.SpeedChangedEvent;
import de.danoeh.antennapod.model.feed.Chapter;
import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.model.feed.FeedPreferences;
import de.danoeh.antennapod.model.feed.VolumeAdaptionSetting;
import de.danoeh.antennapod.net.common.NetworkUtils;
import de.danoeh.antennapod.net.download.serviceinterface.FeedUpdateManager;
import de.danoeh.antennapod.net.sync.serviceinterface.SynchronizationQueue;
import de.danoeh.antennapod.playback.base.MediaItemAdapter;
import de.danoeh.antennapod.playback.base.PlayerStatus;
import de.danoeh.antennapod.playback.base.RewindAfterPauseUtils;
import de.danoeh.antennapod.playback.cast.CastPlayerWrapper;
import de.danoeh.antennapod.playback.service.internal.ExoPlayerUtils;
import de.danoeh.antennapod.playback.service.internal.MediaLibrarySessionCallback;
import de.danoeh.antennapod.playback.service.internal.PlayableUtils;
import de.danoeh.antennapod.playback.service.internal.SkipUtils;
import de.danoeh.antennapod.playback.service.internal.SleepTimer;
import de.danoeh.antennapod.playback.service.internal.UpNextQueueTimeline;
import de.danoeh.antennapod.playback.service.internal.ChapterSleepTimer;
import de.danoeh.antennapod.playback.service.internal.ClockSleepTimer;
import de.danoeh.antennapod.playback.service.internal.EpisodeSleepTimer;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.database.DBWriter;
import de.danoeh.antennapod.storage.database.LongList;
import de.danoeh.antennapod.storage.preferences.PlaybackPreferences;
import de.danoeh.antennapod.storage.preferences.SleepTimerPreferences;
import de.danoeh.antennapod.storage.preferences.SleepTimerType;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import de.danoeh.antennapod.ui.appstartintent.MainActivityStarter;
import de.danoeh.antennapod.ui.chapters.ChapterUtils;
import de.danoeh.antennapod.ui.episodes.PlaybackSpeedUtils;
import de.danoeh.antennapod.ui.notifications.NotificationUtils;
import de.danoeh.antennapod.ui.widget.WidgetUpdater;
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.schedulers.Schedulers;
import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.TimeUnit;

public class Media3PlaybackService extends MediaLibraryService {
    private static final String TAG = "M3PlaybackService";
    private static final long POSITION_SAVE_INTERVAL_MS = 5000;
    static final long AA_AUTO_REFRESH_COOLDOWN_MS = TimeUnit.MINUTES.toMillis(15);
    static final int MAX_TRANSIENT_STREAM_RETRIES = 2;
    private static final int UP_NEXT_TIMELINE_LIMIT = 15;
    private static volatile Media3PlaybackService activeInstance = null;
    private ExoPlayer exoPlayer;
    private Player player;
    private MediaLibrarySession mediaSession;
    private FeedMedia currentPlayable;
    private String pendingStreamMediaId;
    private boolean allowStreamingThisTime = false;
    private Disposable mediaLoaderDisposable;
    private Disposable positionObserverDisposable;
    private Disposable queueLoaderDisposable;
    private Disposable upNextLoaderDisposable;
    private Disposable streamRetryDisposable;
    private Disposable chapterArtworkDisposable;
    private volatile ImmutableList<MediaItem> upNextMediaItems = ImmutableList.of();
    private final CopyOnWriteArraySet<Player.Listener> timelineListeners = new CopyOnWriteArraySet<>();
    private int transientStreamRetryCount = 0;
    private int lastChapterArtworkIndex = -1;
    private long lastSkipEndingCheckPosition = C.TIME_UNSET;
    private long lastAutoSkippedChapterStart = -1;
    private boolean rewindAfterPausePending = false;
    private long lastPositionSaveTime = 0;
    private String playedMediaId = null;
    private int playbackStartPosition = -1;
    private int playedDurationCountedUntil = -1;
    private SleepTimer sleepTimer;
    private static final int INVALID_AUDIO_SESSION_ID = 0;
    @Nullable
    private LoudnessEnhancer loudnessEnhancer = null;
    @Nullable
    private Equalizer voiceBoostEqualizer = null;
    private int currentAudioSessionId = INVALID_AUDIO_SESSION_ID;
    private int failedLoudnessSessionId = INVALID_AUDIO_SESSION_ID;
    private int failedEqualizerSessionId = INVALID_AUDIO_SESSION_ID;
    @Nullable
    private Boolean carVoiceBoostOverride = null;
    private boolean wasAutoConnected = false;
    private float volumeAdaptionFactor = 1.0f;
    private LiveData<Integer> carConnectionLiveData;
    private volatile int carConnectionType = CarConnection.CONNECTION_TYPE_NOT_CONNECTED;
    private final Observer<Integer> carConnectionObserver = type -> {
        carConnectionType = type != null ? type : CarConnection.CONNECTION_TYPE_NOT_CONNECTED;
        boolean nowConnected = isAndroidAutoConnected();
        if (nowConnected != wasAutoConnected) {
            handleCarConnectionStateChanged(nowConnected);
        }
    };

    @UnstableApi
    @Override
    public void onCreate() {
        super.onCreate();
        EventBus.getDefault().register(this);
        DefaultMediaNotificationProvider notificationProvider = new DefaultMediaNotificationProvider(this,
                session -> R.id.notification_playing,
                NotificationUtils.CHANNEL_ID_PLAYING, R.string.notification_channel_playing);
        notificationProvider.setSmallIcon(R.drawable.ic_notification);
        setMediaNotificationProvider(notificationProvider);

        exoPlayer = ExoPlayerUtils.buildPlayer(this);
        exoPlayer.setTrackSelectionParameters(exoPlayer.getTrackSelectionParameters().buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build());
        exoPlayer.addListener(new Player.Listener() {
            @Override
            public void onAudioSessionIdChanged(int audioSessionId) {
                currentAudioSessionId = audioSessionId;
                releaseAudioEffects();
                failedLoudnessSessionId = INVALID_AUDIO_SESSION_ID;
                failedEqualizerSessionId = INVALID_AUDIO_SESSION_ID;
                if (player != null) {
                    applyVolumeAdaption(1.0f);
                }
                applyVoiceBoost();
            }

            @Override
            public void onSurfaceSizeChanged(int width, int height) {
                exoPlayer.setTrackSelectionParameters(exoPlayer.getTrackSelectionParameters().buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, width == 0 || height == 0).build());
            }
        });
        Player maybeCastPlayer = CastPlayerWrapper.wrap(exoPlayer, this);
        player = new ForwardingPlayer(maybeCastPlayer) {
            @Override
            @NonNull
            public Player.Commands getAvailableCommands() {
                return super.getAvailableCommands()
                        .buildUpon()
                        .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                        .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                        .add(Player.COMMAND_SEEK_TO_NEXT)
                        .remove(Player.COMMAND_SET_REPEAT_MODE)
                        .remove(Player.COMMAND_SET_SHUFFLE_MODE)
                        .build();
            }

            @Override
            public void setRepeatMode(int repeatMode) {
                // Ignored, some car stereos set this via Bluetooth, which would make episodes loop forever
            }

            @Override
            public void setShuffleModeEnabled(boolean shuffleModeEnabled) {
                // Ignored, some car stereos set this via Bluetooth
            }

            @Override
            public void play() {
                if (handleStreamingConfirmation()) {
                    return;
                } else if (shouldBlockForStreamingConfirmation()) {
                    showStreamingConfirmation(currentPlayable);
                    return;
                }

                if (currentPlayable != null && !getPlayWhenReady() && rewindAfterPausePending) {
                    rewindAfterPausePending = false;
                    long savedPosition = getCurrentPosition();
                    long startPosition = RewindAfterPauseUtils.calculatePositionWithRewind(
                            (int) savedPosition, currentPlayable.getLastPlayedTimeStatistics());
                    if (startPosition != savedPosition) {
                        seekTo(startPosition);
                    }
                }
                super.play();
            }

            @Override
            public void setPlaybackSpeed(float speed) {
                super.setPlaybackSpeed(speed);
                PlaybackPreferences.setCurrentlyPlayingTemporaryPlaybackSpeed(speed);
                EventBus.getDefault().post(new SpeedChangedEvent(speed));
                if (mediaSession != null) {
                    sessionCallback.refreshNotification(mediaSession);
                }
            }

            @Override
            public void seekBack() {
                seekTo(Math.max(0, getCurrentPosition() - UserPreferences.getRewindSecs() * 1000L));
            }

            @Override
            public void seekForward() {
                long duration = getDuration();
                long target = getCurrentPosition() + UserPreferences.getFastForwardSecs() * 1000L;

                if (duration > 0 && target >= duration) {
                    handlePlaybackEnded();
                    return;
                }

                seekTo(target);
            }

            @Override
            public void seekToNextMediaItem() {
                if (isRequestOfOtherApp()) {
                    // Some controllers (e.g. Gadgetbridge) call this directly, bypassing
                    // onMediaButtonEvent, so the remap needs to apply here too.
                    performHardwareButtonAction(UserPreferences.getHardwareForwardButton());
                    return;
                }
                skipToNextInQueue();
            }

            @Override
            public void seekToNext() {
                performHardwareButtonAction(UserPreferences.getHardwareForwardButton());
            }

            @Override
            public void seekToPreviousMediaItem() {
                if (isRequestOfOtherApp()) {
                    performHardwareButtonAction(UserPreferences.getHardwarePreviousButton());
                    return;
                }
                super.seekToPreviousMediaItem();
            }

            @Override
            public void seekToPrevious() {
                performHardwareButtonAction(UserPreferences.getHardwarePreviousButton());
            }

            @Override
            public void addListener(@NonNull Player.Listener listener) {
                super.addListener(listener);
                timelineListeners.add(listener);
            }

            @Override
            public void removeListener(@NonNull Player.Listener listener) {
                timelineListeners.remove(listener);
                super.removeListener(listener);
            }

            @NonNull
            @Override
            public Timeline getCurrentTimeline() {
                Timeline base = super.getCurrentTimeline();
                return upNextMediaItems.isEmpty() ? base : new UpNextQueueTimeline(base, upNextMediaItems);
            }

            @Override
            public int getMediaItemCount() {
                int baseCount = super.getMediaItemCount();
                return baseCount == 1 && !upNextMediaItems.isEmpty()
                        ? 1 + upNextMediaItems.size()
                        : baseCount;
            }

            @NonNull
            @Override
            public MediaItem getMediaItemAt(int index) {
                if (super.getMediaItemCount() == 1 && index > 0 && index <= upNextMediaItems.size()) {
                    return upNextMediaItems.get(index - 1);
                }
                return super.getMediaItemAt(index);
            }

            @Override
            public void seekToDefaultPosition(int mediaItemIndex) {
                if (super.getMediaItemCount() == 1
                        && mediaItemIndex > 0 && mediaItemIndex <= upNextMediaItems.size()) {
                    playUpNextQueueIndex(mediaItemIndex - 1);
                    return;
                }
                super.seekToDefaultPosition(mediaItemIndex);
            }

            @Override
            public void seekTo(int mediaItemIndex, long positionMs) {
                if (super.getMediaItemCount() == 1
                        && mediaItemIndex > 0 && mediaItemIndex <= upNextMediaItems.size()) {
                    playUpNextQueueIndex(mediaItemIndex - 1);
                    return;
                }
                super.seekTo(mediaItemIndex, positionMs);
            }

            private void performHardwareButtonAction(int action) {
                switch (action) {
                    case KeyEvent.KEYCODE_MEDIA_NEXT:
                        skipToNextInQueue();
                        break;
                    case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                        seekTo(0);
                        break;
                    case KeyEvent.KEYCODE_MEDIA_REWIND:
                        seekBack();
                        break;
                    case UserPreferences.HARDWARE_BUTTON_NEXT_CHAPTER:
                        if (currentPlayable != null
                                && currentPlayable.getChapters() != null
                                && currentPlayable.getChapters().size() > 1) {
                            seekToNextChapter();
                        } else {
                            seekForward();
                        }
                        break;
                    case UserPreferences.HARDWARE_BUTTON_PREVIOUS_CHAPTER:
                        if (currentPlayable != null
                                && currentPlayable.getChapters() != null
                                && currentPlayable.getChapters().size() > 1) {
                            seekToPreviousChapter();
                        } else {
                            seekBack();
                        }
                        break;
                    case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                    default:
                        seekForward();
                        break;
                }
            }

            private void skipToNextInQueue() {
                if (currentPlayable != null) {
                    saveCurrentPosition();
                    startNextInQueue(currentPlayable, true, false);
                }
            }

            @Override
            public void seekTo(long positionMs) {
                super.seekTo(positionMs);
                lastSkipEndingCheckPosition = positionMs;
                if (currentPlayable != null && currentPlayable.getChapters() != null) {
                    int idx = Chapter.getAfterPosition(currentPlayable.getChapters(), (int) positionMs);
                    lastAutoSkippedChapterStart = idx >= 0
                            ? currentPlayable.getChapters().get(idx).getStart() : -1;
                }
                EventBus.getDefault().post(
                        new PlaybackPositionEvent((int) positionMs, (int) player.getDuration()));
                updateChapterArtwork();
                if (currentPlayable != null) {
                    updateWidget(positionMs);
                }
            }
        };
        player.addListener(playerListener);
        mediaSession = new MediaLibraryService.MediaLibrarySession.Builder(this, player, sessionCallback)
                .setSessionActivity(new MainActivityStarter(this).withOpenPlayer().getPendingIntent())
                .build();
        carConnectionLiveData = new CarConnection(this).getType();
        carConnectionLiveData.observeForever(carConnectionObserver);
        activeInstance = this;
        if (isCasting()) {
            keepServiceRunningWhileCasting();
            loadCurrentMediaWhileCasting();
        }
    }

    static Media3PlaybackService getActiveInstance() {
        return activeInstance;
    }

    boolean handleWidgetMediaButton(int keyCode) {
        if (player == null || currentPlayable == null) {
            return false;
        }
        if (keyCode == KeyEvent.KEYCODE_MEDIA_REWIND) {
            player.seekBack();
            return true;
        } else if (keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) {
            player.seekForward();
            return true;
        } else if (keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) {
            player.seekToNextMediaItem();
            return true;
        }
        return false;
    }

    private void updateWidget() {
        updateWidget(player != null ? player.getContentPosition() : FeedMedia.INVALID_TIME);
    }

    private void updateWidget(long positionMs) {
        WidgetUpdater.WidgetState widgetState;
        if (currentPlayable != null && player != null) {
            widgetState = new WidgetUpdater.WidgetState(currentPlayable,
                    PlaybackServiceInterface.isPlaying ? PlayerStatus.PLAYING : PlayerStatus.PAUSED,
                    (int) positionMs, (int) player.getDuration(),
                    player.getPlaybackParameters().speed);
        } else {
            widgetState = new WidgetUpdater.WidgetState(PlayerStatus.STOPPED);
        }
        Schedulers.io().scheduleDirect(() ->
                WidgetUpdater.updateWidget(Media3PlaybackService.this, widgetState));
    }

    @UnstableApi
    private boolean isRequestOfOtherApp() {
        MediaSession.ControllerInfo controller = mediaSession.getControllerForCurrentRequest();
        // Skip buttons of the app itself (player screen, notification, widget) are not remapped
        return controller != null && !getPackageName().equals(controller.getPackageName());
    }

    private void loadCurrentMediaWhileCasting() {
        long mediaId = PlaybackPreferences.getCurrentlyPlayingFeedMediaId();
        if (mediaId == PlaybackPreferences.NO_MEDIA_PLAYING) {
            return;
        }
        PlaybackController.bindToMedia3Service(this, controller -> {
            if (player.getCurrentMediaItem() != null || exoPlayer.getMediaItemCount() > 0 || !isCasting()) {
                return;
            }
            controller.setPlayWhenReady(false);
            controller.setMediaItem(MediaItemAdapter.fromMediaIdStub(mediaId));
            controller.prepare();
        });
    }

    /**
     * When freshly binding to the service to start playback (while chromecast is already connected),
     * the service gets started but casting does not transition to PLAYING fast enough. So when unbinding,
     * the service gets destroyed again and releases the session, which stops casting again.
     * This method manually starts the service, to be used when connected to chromecast.
     */
    private void keepServiceRunningWhileCasting() {
        try {
            startService(new Intent(this, Media3PlaybackService.class));
        } catch (IllegalStateException e) {
            Log.e(TAG, "Unable to keep service running while casting", e);
        }
    }

    MediaLibrarySessionCallback sessionCallback = new MediaLibrarySessionCallback(this) {
        @Override
        protected float getCurrentPlaybackSpeed() {
            return player != null ? player.getPlaybackParameters().speed : UserPreferences.getPlaybackSpeed();
        }

        @Override
        protected boolean hasMultipleChapters() {
            return currentPlayable != null
                    && currentPlayable.getChapters() != null
                    && currentPlayable.getChapters().size() > 1;
        }

        @Override
        protected boolean isCurrentItemFavorite() {
            return currentPlayable != null
                    && currentPlayable.getItem() != null
                    && currentPlayable.getItem().isTagged(FeedItem.TAG_FAVORITE);
        }

        @Override
        protected boolean isVoiceBoostActive() {
            return resolveEffectiveVoiceBoost(
                    UserPreferences.isVoiceBoostEnabled(),
                    UserPreferences.isAndroidAutoCarVoiceBoostEnabled(),
                    isAndroidAutoConnected(),
                    carVoiceBoostOverride);
        }

        @Override
        protected void onAndroidAutoControllerConnected() {
            if (!wasAutoConnected) {
                handleCarConnectionStateChanged(true);
            } else {
                refreshAudioEffectsAndButtons();
            }
        }

        @Override
        @NonNull
        @UnstableApi
        public ListenableFuture<SessionResult> onCustomCommand(@NonNull MediaSession session,
                @NonNull MediaSession.ControllerInfo controller,
                @NonNull SessionCommand customCommand,
                @NonNull Bundle args) {
            if (customCommand.customAction.equals(SESSION_COMMAND_PLAYBACK_SPEED.customAction)) {
                setNextPlaybackSpeed();
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            } else if (customCommand.customAction.equals(SESSION_COMMAND_PREVIOUS_CHAPTER.customAction)) {
                seekToPreviousChapter();
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            } else if (customCommand.customAction.equals(SESSION_COMMAND_NEXT_CHAPTER.customAction)) {
                seekToNextChapter();
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            } else if (customCommand.customAction.equals(SESSION_COMMAND_TOGGLE_FAVORITE.customAction)) {
                toggleCurrentItemFavorite();
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            } else if (customCommand.customAction.equals(SESSION_COMMAND_TOGGLE_VOICE_BOOST.customAction)) {
                toggleVoiceBoostFromCar();
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            } else if (customCommand.customAction.equals(SESSION_COMMAND_SKIP_SILENCE.customAction)) {
                boolean enabled = MediaLibrarySessionCallback.getBoolean(args, false);
                PlaybackPreferences.setCurrentlyPlayingTemporarySkipSilence(enabled);
                exoPlayer.setSkipSilenceEnabled(enabled);
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            } else if (customCommand.customAction.equals(SESSION_COMMAND_SET_SLEEP_TIMER.customAction)) {
                startSleepTimer(SleepTimerPreferences.timerMillisOrEpisodes());
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            } else if (customCommand.customAction.equals(SESSION_COMMAND_DISABLE_SLEEP_TIMER.customAction)) {
                disableSleepTimer();
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            } else if (customCommand.customAction.equals(SESSION_COMMAND_EXTEND_SLEEP_TIMER.customAction)) {
                extendSleepTimer(MediaLibrarySessionCallback.getLong(args, 0));
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            } else if (customCommand.customAction.equals(SESSION_COMMAND_AUDIO_EFFECTS_CHANGED.customAction)) {
                refreshAudioEffectsAndButtons();
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            }
            return super.onCustomCommand(session, controller, customCommand, args);
        }
    };

    @UnstableApi
    private final Player.Listener playerListener = new Player.Listener() {
        private boolean wasTemporarilySuspended = false;
        private long transientSuppressionStartTime = 0;

        @Override
        public void onPlaybackSuppressionReasonChanged(int playbackSuppressionReason) {
            if (playbackSuppressionReason
                    == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS) {
                if (player.getPlayWhenReady()) {
                    wasTemporarilySuspended = true;
                    transientSuppressionStartTime = System.currentTimeMillis();
                }
            } else if (playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
                    && wasTemporarilySuspended && currentPlayable != null && player.getPlayWhenReady()) {
                wasTemporarilySuspended = false;
                long savedPosition = player.getCurrentPosition();
                long startPosition = RewindAfterPauseUtils.calculatePositionWithRewind(
                        (int) savedPosition, transientSuppressionStartTime);
                if (startPosition != savedPosition) {
                    player.seekTo(startPosition);
                }
            } else {
                wasTemporarilySuspended = false;
            }
        }

        @Override
        public void onPlaybackStateChanged(int playbackState) {
            if (playbackState == Player.STATE_BUFFERING) {
                EventBus.getDefault().post(BufferUpdateEvent.started());
                PlaybackServiceInterface.isPlaying = player.getPlayWhenReady(); // Immediately show as playing
                updatePlaybackPreferences();
            } else {
                EventBus.getDefault().post(BufferUpdateEvent.ended());
            }
            if ((playbackState == Player.STATE_READY && player.getPlayWhenReady())
                    || playbackState == Player.STATE_ENDED) {
                saveCurrentPosition();
            }
            if (playbackState == Player.STATE_ENDED && currentPlayable != null) {
                handlePlaybackEnded();
            }
        }

        @Override
        public void onPositionDiscontinuity(@NonNull Player.PositionInfo oldPosition,
                                            @NonNull Player.PositionInfo newPosition, int reason) {
            if ((reason != Player.DISCONTINUITY_REASON_SEEK && reason != Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT)
                    || currentPlayable == null || oldPosition.mediaItem == null || newPosition.mediaItem == null
                    || !oldPosition.mediaItem.mediaId.equals(newPosition.mediaItem.mediaId)
                    || !String.valueOf(currentPlayable.getId()).equals(newPosition.mediaItem.mediaId)) {
                return;
            }
            checkpointPlayedDuration((int) oldPosition.positionMs);
            playedDurationCountedUntil = (int) newPosition.positionMs;
            lastSkipEndingCheckPosition = newPosition.positionMs;
            if (!PlaybackServiceInterface.isPlaying) {
                saveCurrentPosition();
            }
        }

        @Override
        public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
            if (!playWhenReady) {
                cancelStreamRetry();
            }
            PlaybackServiceInterface.isPlaying = !Util.shouldShowPlayButton(player);
            updatePlaybackPreferences();
        }

        @Override
        public void onIsPlayingChanged(boolean isPlaying) {
            PlaybackServiceInterface.isPlaying = !Util.shouldShowPlayButton(player);
            if (isPlaying && player.getCurrentMediaItem() != null) {
                playedMediaId = player.getCurrentMediaItem().mediaId;
                saveCurrentPosition();
            }
            if (PlaybackServiceInterface.isPlaying) {
                transientStreamRetryCount = 0;
                cancelStreamRetry();
                rewindAfterPausePending = false;
                lastPositionSaveTime = System.currentTimeMillis();
                setupPositionObserver();
            } else {
                cancelPositionObserver();
                saveCurrentPosition();
                if (currentPlayable != null) {
                    rewindAfterPausePending = true;
                    SynchronizationQueue.getInstance().enqueueEpisodePlayed(currentPlayable,
                            playbackStartPosition, false);
                }
            }
            updateWidget();
            updatePlaybackPreferences();

            // Auto-enable sleep timer when playback starts
            if (PlaybackServiceInterface.isPlaying && sleepTimer == null && SleepTimerPreferences.autoEnable()) {
                int currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
                if (SleepTimerPreferences.isInTimeRange(
                        SleepTimerPreferences.autoEnableFrom(),
                        SleepTimerPreferences.autoEnableTo(),
                        currentHour)) {
                    startSleepTimer(SleepTimerPreferences.timerMillisOrEpisodes());
                }
            }
        }

        @Override
        public void onDeviceInfoChanged(@NonNull DeviceInfo deviceInfo) {
            if (deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE) {
                keepServiceRunningWhileCasting();
                loadCurrentMediaWhileCasting();
            }
        }

        @Override
        public void onMediaItemTransition(@Nullable MediaItem mediaItem, int reason) {
            transientStreamRetryCount = 0;
            cancelStreamRetry();
            if (chapterArtworkDisposable != null) {
                chapterArtworkDisposable.dispose();
            }
            lastChapterArtworkIndex = -1;
            lastSkipEndingCheckPosition = C.TIME_UNSET;
            lastAutoSkippedChapterStart = -1;
            if (mediaItem == null) {
                if (currentPlayable != null
                        && CastPlayerWrapper.hasPlaybackJustFinished(Media3PlaybackService.this)) {
                    handlePlaybackEnded();
                } else {
                    currentPlayable = null;
                    clearUpNextTimeline();
                    updateWidget();
                }
            } else {
                ensureCurrentMediaLoaded();
            }
        }

        @Override
        public void onPlayerError(@NonNull PlaybackException error) {
            if (isAndroidAutoConnected()
                    && currentPlayable != null
                    && needsStreaming(currentPlayable)
                    && isTransientNetworkError(error)
                    && transientStreamRetryCount < MAX_TRANSIENT_STREAM_RETRIES) {
                long delayMs = computeStreamRetryDelayMs(transientStreamRetryCount);
                transientStreamRetryCount++;
                Log.w(TAG, "Transient streaming error on Android Auto; retrying in "
                        + delayMs + "ms (attempt " + transientStreamRetryCount + ")");
                cancelStreamRetry();
                streamRetryDisposable = Completable.timer(delayMs, TimeUnit.MILLISECONDS)
                        .observeOn(AndroidSchedulers.mainThread())
                        .subscribe(() -> {
                            if (player != null && currentPlayable != null && player.getPlayWhenReady()) {
                                player.prepare();
                                player.play();
                            }
                        }, retryError -> Log.e(TAG, "Stream retry failed", retryError));
                return;
            }
            PlaybackServiceInterface.isPlaying = false;
            EventBus.getDefault().post(new PlayerErrorEvent(
                    ExoPlayerUtils.translateErrorReason(error, Media3PlaybackService.this)));
            EventBus.getDefault().post(new PlayerStatusEvent());
        }
    };

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        super.onStartCommand(intent, flags, startId);
        return resolveStartCommandReturnValue(isCasting());
    }

    static int resolveStartCommandReturnValue(boolean casting) {
        return casting ? START_STICKY : START_NOT_STICKY;
    }

    @Nullable
    @Override
    public MediaLibrarySession onGetSession(@NonNull MediaSession.ControllerInfo controllerInfo) {
        return mediaSession;
    }

    @UnstableApi
    @Override
    public void onDestroy() {
        activeInstance = null;
        if (carConnectionLiveData != null) {
            carConnectionLiveData.removeObserver(carConnectionObserver);
            carConnectionLiveData = null;
        }
        PlaybackServiceInterface.isPlaying = false;
        cancelPositionObserver();
        if (sleepTimer != null) {
            sleepTimer.stop();
            sleepTimer = null;
        }
        EventBus.getDefault().unregister(this);
        if (mediaLoaderDisposable != null) {
            mediaLoaderDisposable.dispose();
            mediaLoaderDisposable = null;
        }
        if (queueLoaderDisposable != null) {
            queueLoaderDisposable.dispose();
            queueLoaderDisposable = null;
        }
        if (upNextLoaderDisposable != null) {
            upNextLoaderDisposable.dispose();
            upNextLoaderDisposable = null;
        }
        cancelStreamRetry();
        upNextMediaItems = ImmutableList.of();
        if (chapterArtworkDisposable != null) {
            chapterArtworkDisposable.dispose();
            chapterArtworkDisposable = null;
        }
        saveCurrentPosition();
        if (loudnessEnhancer != null) {
            loudnessEnhancer.release();
            loudnessEnhancer = null;
        }
        if (voiceBoostEqualizer != null) {
            voiceBoostEqualizer.release();
            voiceBoostEqualizer = null;
        }
        if (player != null) {
            player.removeListener(playerListener);
            player.release();
        }
        ExoPlayerUtils.releaseCache();
        if (mediaSession != null) {
            mediaSession.release();
        }
        super.onDestroy();
    }

    private void setupPositionObserver() {
        if (positionObserverDisposable != null) {
            positionObserverDisposable.dispose();
        }
        lastSkipEndingCheckPosition = player != null ? player.getCurrentPosition() : C.TIME_UNSET;

        positionObserverDisposable = Observable.interval(1, TimeUnit.SECONDS)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(
                        ignored -> {
                            if (currentPlayable == null || player == null) {
                                return;
                            }
                            long position = player.getCurrentPosition();
                            long duration = player.getDuration();
                            float speed = player.getPlaybackParameters().speed;
                            if (duration > 0) {
                                EventBus.getDefault().post(
                                        new PlaybackPositionEvent((int) position, (int) duration));
                                WidgetUpdater.WidgetState widgetState = new WidgetUpdater.WidgetState(currentPlayable,
                                        Util.shouldShowPlayButton(player) ? PlayerStatus.PAUSED : PlayerStatus.PLAYING,
                                        (int) position, (int) duration, speed);
                                Schedulers.io().scheduleDirect(() ->
                                        WidgetUpdater.updateWidget(this, widgetState));
                                long currentTime = System.currentTimeMillis();
                                if (currentTime - lastPositionSaveTime >= POSITION_SAVE_INTERVAL_MS) {
                                    saveCurrentPosition();
                                    lastPositionSaveTime = currentTime;
                                }
                                long previousPosition = lastSkipEndingCheckPosition;
                                lastSkipEndingCheckPosition = position;
                                if (SkipUtils.skipEndingIfNecessary(this, currentPlayable, previousPosition,
                                        position, duration, speed)) {
                                    lastSkipEndingCheckPosition = duration;
                                    player.seekTo(duration);
                                } else {
                                    SkipUtils.ChapterSkipTarget skipTarget = SkipUtils.findChapterSkipTarget(
                                            currentPlayable.getChapters(), position, duration,
                                            UserPreferences.getChapterSkipKeywords());
                                    if (skipTarget != null
                                            && skipTarget.matchedChapterStart != lastAutoSkippedChapterStart) {
                                        lastAutoSkippedChapterStart = skipTarget.matchedChapterStart;
                                        player.seekTo(skipTarget.targetPositionMs);
                                        EventBus.getDefault().post(new MessageEvent(getString(
                                                R.string.chapter_auto_skipped_snackbar,
                                                skipTarget.matchedChapterTitle)));
                                    }
                                }
                            }
                            updateChapterArtwork();
                        }, error -> Log.e(TAG, "Position observer error", error));
    }

    private void cancelPositionObserver() {
        if (positionObserverDisposable != null) {
            positionObserverDisposable.dispose();
            positionObserverDisposable = null;
        }
        lastSkipEndingCheckPosition = C.TIME_UNSET;
    }

    @OptIn(markerClass = UnstableApi.class)
    private void ensureCurrentMediaLoaded() {
        if (player == null || player.getCurrentMediaItem() == null) {
            return;
        }
        if (MediaItemAdapter.MEDIA_ID_CONFIRM_STREAMING.equals(player.getCurrentMediaItem().mediaId)) {
            return;
        }
        pendingStreamMediaId = null;
        try {
            long mediaId = Long.parseLong(player.getCurrentMediaItem().mediaId);
            if (currentPlayable == null || currentPlayable.getId() != mediaId) {
                if (mediaLoaderDisposable != null) {
                    mediaLoaderDisposable.dispose();
                }
                mediaLoaderDisposable = Single.fromCallable(() -> {
                    long previousMediaId = PlaybackPreferences.getCurrentlyPlayingFeedMediaId();
                    if (previousMediaId != PlaybackPreferences.NO_MEDIA_PLAYING && previousMediaId != mediaId) {
                        updateDatabaseAfterPlayback(DBReader.getFeedMedia(previousMediaId), -1, false, false, true);
                    }
                    return DBReader.getFeedMedia(mediaId);
                })
                        .subscribeOn(Schedulers.io())
                        .observeOn(AndroidSchedulers.mainThread())
                        .subscribe(media -> {
                            if (player == null || confirmStreamingIfNeeded(media)) {
                                return;
                            }
                            media.setPosition((int) player.getCurrentPosition());
                            if (media.getItem() != null && !media.getItem().isTagged(FeedItem.TAG_QUEUE)) {
                                if (isAndroidAutoConnected()
                                        && UserPreferences.AA_EPISODE_TAP_QUEUE_TOP.equals(
                                                UserPreferences.getAndroidAutoEpisodeTapBehavior())) {
                                    DBWriter.addQueueItemAt(this, media.getItem().getId(), 0);
                                } else {
                                    DBWriter.addQueueItem(this, media.getItem());
                                }
                            }
                            switchToPlayable(media);
                            loadChaptersOfCurrentPlayable();
                        },
                                error -> Log.e(TAG, "Failed to load current media", error));

            }
        } catch (NumberFormatException e) {
            Log.e(TAG, "Invalid media ID: " + (player != null && player.getCurrentMediaItem() != null
                    ? player.getCurrentMediaItem().mediaId
                    : "null"), e);
        }
    }

    private void updateChapterArtwork() {
        if (currentPlayable == null
                || player == null
                || player.getCurrentMediaItem() == null
                || !String.valueOf(currentPlayable.getId()).equals(player.getCurrentMediaItem().mediaId)
                || isCasting()) {
            return;
        }
        int chapterIndex = currentPlayable.getChapters() != null
                ? Chapter.getAfterPosition(currentPlayable.getChapters(), (int) player.getCurrentPosition()) : -1;
        if (chapterIndex == lastChapterArtworkIndex) {
            return;
        }
        lastChapterArtworkIndex = chapterIndex;
        MediaItem currentItem = player.getCurrentMediaItem();
        FeedMedia playable = currentPlayable;
        boolean includeChapterArtwork = UserPreferences.getUseEpisodeCoverSetting();
        if (chapterArtworkDisposable != null) {
            chapterArtworkDisposable.dispose();
        }
        chapterArtworkDisposable = Single
                .fromCallable(() -> MediaItemAdapter.withChapterArtwork(
                        this, currentItem, playable, chapterIndex, includeChapterArtwork))
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(updatedItem -> {
                    if (!isCasting()) {
                        player.replaceMediaItem(player.getCurrentMediaItemIndex(), updatedItem);
                    }
                }, error -> Log.e(TAG, "Failed to update chapter artwork", error));
    }

    private boolean isAndroidAutoConnected() {
        if (carConnectionType != CarConnection.CONNECTION_TYPE_NOT_CONNECTED) {
            return true;
        }
        if (mediaSession != null) {
            for (MediaSession.ControllerInfo controller : mediaSession.getConnectedControllers()) {
                if (isAndroidAutoControllerPackage(controller.getPackageName())) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean isAndroidAutoControllerPackage(@Nullable String packageName) {
        return packageName != null
                && ("com.google.android.projection.gearhead".equals(packageName)
                        || "com.google.android.googlequicksearchbox".equals(packageName)
                        || packageName.startsWith("com.google.android.apps.automotive.")
                        || packageName.startsWith("android.car."));
    }

    static boolean isTransientNetworkError(@Nullable PlaybackException error) {
        return error != null && isTransientNetworkErrorCode(error.errorCode);
    }

    static boolean isTransientNetworkErrorCode(int errorCode) {
        return errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
                || errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                || errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED
                || errorCode == PlaybackException.ERROR_CODE_TIMEOUT;
    }

    static long computeStreamRetryDelayMs(int attemptIndex) {
        return attemptIndex <= 0 ? 2000L : 5000L;
    }

    private void cancelStreamRetry() {
        if (streamRetryDisposable != null) {
            streamRetryDisposable.dispose();
            streamRetryDisposable = null;
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    private void clearUpNextTimeline() {
        if (upNextLoaderDisposable != null) {
            upNextLoaderDisposable.dispose();
            upNextLoaderDisposable = null;
        }
        if (!upNextMediaItems.isEmpty()) {
            upNextMediaItems = ImmutableList.of();
            notifyTimelineChanged();
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    private void refreshUpNextQueueTimeline() {
        final FeedMedia active = currentPlayable;
        if (upNextLoaderDisposable != null) {
            upNextLoaderDisposable.dispose();
        }
        if (active == null || active.getItem() == null) {
            clearUpNextTimeline();
            return;
        }
        final long activeItemId = active.getItemId();
        upNextLoaderDisposable = Single.fromCallable(() -> {
            List<FeedItem> queue = DBReader.getQueue();
            int startIdx = 0;
            for (int i = 0; i < queue.size(); i++) {
                if (queue.get(i).getId() == activeItemId) {
                    startIdx = i + 1;
                    break;
                }
            }
            ImmutableList.Builder<MediaItem> builder = ImmutableList.builder();
            int added = 0;
            for (int i = startIdx; i < queue.size() && added < UP_NEXT_TIMELINE_LIMIT; i++) {
                FeedMedia media = queue.get(i).getMedia();
                if (media != null && (media.localFileAvailable() || media.getStreamUrl() != null)) {
                    builder.add(MediaItemAdapter.fromPlayable(this, media, true));
                    added++;
                }
            }
            return builder.build();
        })
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(items -> {
                    upNextMediaItems = items;
                    notifyTimelineChanged();
                }, error -> Log.e(TAG, "Failed to refresh up next timeline", error));
    }

    @OptIn(markerClass = UnstableApi.class)
    private void notifyTimelineChanged() {
        if (player == null) {
            return;
        }
        Timeline timeline = player.getCurrentTimeline();
        for (Player.Listener listener : timelineListeners) {
            listener.onTimelineChanged(timeline, Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED);
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    private void playUpNextQueueIndex(int upcomingIndex) {
        ImmutableList<MediaItem> snapshot = upNextMediaItems;
        if (upcomingIndex < 0 || upcomingIndex >= snapshot.size()) {
            return;
        }
        String mediaIdStr = snapshot.get(upcomingIndex).mediaId;
        long targetMediaId;
        try {
            targetMediaId = Long.parseLong(mediaIdStr);
        } catch (NumberFormatException e) {
            Log.e(TAG, "Invalid upcoming media ID: " + mediaIdStr, e);
            return;
        }
        if (queueLoaderDisposable != null) {
            queueLoaderDisposable.dispose();
        }
        final FeedMedia previous = currentPlayable;
        final int startPosition = playbackStartPosition;
        saveCurrentPosition();
        queueLoaderDisposable = Maybe.fromCallable(() -> {
            if (previous != null) {
                updateDatabaseAfterPlayback(previous, startPosition, false, false, true);
            }
            FeedMedia nextMedia = DBReader.getFeedMedia(targetMediaId);
            if (nextMedia == null) {
                return null;
            }
            return new Pair<>(nextMedia, MediaItemAdapter.fromPlayable(this, nextMedia, false));
        })
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(pair -> {
                    if (player == null || confirmStreamingIfNeeded(pair.first)) {
                        return;
                    }
                    switchToPlayable(pair.first);
                    long startPositionMs = SkipUtils.skipIntroIfNecessary(this, pair.first);
                    startPositionMs = RewindAfterPauseUtils.calculatePositionWithRewind(
                            (int) startPositionMs, pair.first.getLastPlayedTimeStatistics());
                    player.setPlayWhenReady(true);
                    player.setMediaItem(pair.second, startPositionMs);
                    player.prepare();
                    loadChaptersOfCurrentPlayable();
                }, error -> Log.e(TAG, "Failed to play upcoming queue item", error));
    }

    static boolean shouldAutoRefreshOnAutoConnect(boolean enabled, boolean autoConnected,
                                                  long lastRefreshMs, long nowMs, long cooldownMs) {
        return enabled && autoConnected && (lastRefreshMs <= 0L || nowMs - lastRefreshMs >= cooldownMs);
    }

    @OptIn(markerClass = UnstableApi.class)
    private void handleCarConnectionStateChanged(boolean connected) {
        wasAutoConnected = connected;
        if (!connected) {
            carVoiceBoostOverride = null;
        }
        refreshAudioEffectsAndButtons();
        if (connected) {
            maybeAutoRefreshFeedsOnCarConnect();
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    private void refreshAudioEffectsAndButtons() {
        volumeAdaptionFactor = resolveEffectiveVolumeAdaption(
                currentPlayable,
                UserPreferences.getGlobalVolumeAdaption(),
                UserPreferences.getAndroidAutoCarVolumeAdaption(),
                isAndroidAutoConnected()).getAdaptionFactor();
        applyVolumeAdaption(1.0f);
        applyVoiceBoost();
        if (mediaSession != null) {
            sessionCallback.refreshNotification(mediaSession);
        }
    }

    private void maybeAutoRefreshFeedsOnCarConnect() {
        FeedUpdateManager updateManager = FeedUpdateManager.getInstance();
        long nowMs = System.currentTimeMillis();
        if (updateManager != null && shouldAutoRefreshOnAutoConnect(
                UserPreferences.isAndroidAutoAutoRefreshOnConnect(),
                true,
                UserPreferences.getAndroidAutoLastRefreshTime(),
                nowMs,
                AA_AUTO_REFRESH_COOLDOWN_MS)) {
            UserPreferences.setAndroidAutoLastRefreshTime(nowMs);
            updateManager.runOnce(this);
        }
    }

    static boolean shouldBypassMobileStreamingConfirmation(boolean allowOnAuto, boolean autoConnected) {
        return allowOnAuto && autoConnected;
    }

    @OptIn(markerClass = UnstableApi.class)
    private boolean confirmStreamingIfNeeded(FeedMedia media) {
        if (needsStreaming(media)
                && !NetworkUtils.isStreamingAllowed()
                && !shouldBypassMobileStreamingConfirmation(
                        UserPreferences.isAndroidAutoAllowMobileStreaming(), isAndroidAutoConnected())
                && !allowStreamingThisTime && !isCasting()) {
            showStreamingConfirmation(media);
            return true;
        }
        allowStreamingThisTime = false;
        return false;
    }

    @OptIn(markerClass = UnstableApi.class)
    private void switchToPlayable(FeedMedia media) {
        currentPlayable = media;
        rewindAfterPausePending = false;
        playbackStartPosition = Math.max(currentPlayable.getPosition(), 0);
        playedDurationCountedUntil = playbackStartPosition;

        float speed = PlaybackSpeedUtils.getCurrentPlaybackSpeed(currentPlayable);
        player.setPlaybackSpeed(speed);
        boolean enabled = PlaybackSpeedUtils.getCurrentSkipSilencePreference(currentPlayable)
                == FeedPreferences.SkipSilence.AGGRESSIVE;
        PlaybackPreferences.setCurrentlyPlayingTemporarySkipSilence(enabled);
        exoPlayer.setSkipSilenceEnabled(enabled);
        volumeAdaptionFactor = resolveEffectiveVolumeAdaption(
                currentPlayable,
                UserPreferences.getGlobalVolumeAdaption(),
                UserPreferences.getAndroidAutoCarVolumeAdaption(),
                isAndroidAutoConnected()).getAdaptionFactor();
        applyVolumeAdaption(1.0f);
        applyVoiceBoost();
        updatePlaybackPreferences();
        if (mediaSession != null) {
            sessionCallback.refreshNotification(mediaSession);
        }
        WidgetUpdater.WidgetState widgetState = new WidgetUpdater.WidgetState(currentPlayable,
                PlaybackServiceInterface.isPlaying ? PlayerStatus.PLAYING : PlayerStatus.PAUSED,
                currentPlayable.getPosition(), currentPlayable.getDuration(), speed);
        Schedulers.io().scheduleDirect(() -> WidgetUpdater.updateWidget(this, widgetState));
        refreshUpNextQueueTimeline();
    }

    @OptIn(markerClass = UnstableApi.class)
    private void loadChaptersOfCurrentPlayable() {
        if (mediaLoaderDisposable != null) {
            mediaLoaderDisposable.dispose();
        }
        List<Chapter> cachedChapters = ChapterUtils.getCachedChapters(currentPlayable);
        if (cachedChapters != null) {
            currentPlayable.setChapters(cachedChapters);
            lastChapterArtworkIndex = -1;
            updateChapterArtwork();
            notifyBrowseTreeChanged(
                    MediaLibrarySessionCallback.MEDIA_ID_CURRENT_CHAPTERS,
                    MediaLibrarySessionCallback.MEDIA_ID_HOME,
                    MediaLibrarySessionCallback.MEDIA_ID_CONTINUE_LISTENING);
            if (mediaSession != null) {
                sessionCallback.refreshNotification(mediaSession);
            }
            return;
        }
        FeedMedia media = currentPlayable;
        mediaLoaderDisposable = Completable.fromAction(() -> ChapterUtils.loadChapters(media, this, false))
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(() -> {
                    if (currentPlayable == media) {
                        lastChapterArtworkIndex = -1;
                        updateChapterArtwork();
                        notifyBrowseTreeChanged(
                                MediaLibrarySessionCallback.MEDIA_ID_CURRENT_CHAPTERS,
                                MediaLibrarySessionCallback.MEDIA_ID_HOME,
                                MediaLibrarySessionCallback.MEDIA_ID_CONTINUE_LISTENING);
                        if (mediaSession != null) {
                            sessionCallback.refreshNotification(mediaSession);
                        }
                    }
                }, error -> Log.e(TAG, "Failed to load chapters", error));
    }

    private void updatePlaybackPreferences() {
        int statusBefore = PlaybackPreferences.getCurrentPlayerStatus();
        long mediaBefore = PlaybackPreferences.getCurrentlyPlayingFeedMediaId();
        if (currentPlayable != null) {
            PlaybackPreferences.writeMediaPlaying(currentPlayable);
        }
        int status = PlaybackServiceInterface.isPlaying ? PlaybackPreferences.PLAYER_STATUS_PLAYING
                : PlaybackPreferences.PLAYER_STATUS_PAUSED;
        PlaybackPreferences.setCurrentPlayerStatus(status);
        if (status != statusBefore || (currentPlayable != null && currentPlayable.getId() != mediaBefore)) {
            EventBus.getDefault().post(new PlayerStatusEvent());
        }
    }

    private void saveCurrentPosition() {
        if (currentPlayable == null || player == null) {
            return;
        }
        try {
            if (player.getCurrentMediaItem() == null
                    || currentPlayable.getId() != Long.parseLong(player.getCurrentMediaItem().mediaId)
                    || !player.getCurrentMediaItem().mediaId.equals(playedMediaId)) {
                return;
            }
        } catch (NumberFormatException e) {
            return;
        }
        if (player.isCurrentMediaItemSeekable() && player.getDuration() > 0) {
            currentPlayable.setDuration((int) player.getDuration());
        }
        long position = player.getCurrentPosition();
        long timestamp = System.currentTimeMillis();
        checkpointPlayedDuration((int) position);
        PlayableUtils.saveCurrentPosition(currentPlayable, (int) position, timestamp);
    }

    private void checkpointPlayedDuration(int position) {
        if (playedDurationCountedUntil < 0) {
            return;
        }
        if (position > playedDurationCountedUntil) {
            currentPlayable.incrementPlayedDuration(position - playedDurationCountedUntil);
        }
        playedDurationCountedUntil = position;
    }

    private void updateDatabaseAfterPlayback(FeedMedia media, int startPosition,
                                             boolean ended, boolean skipped, boolean playingNext) {
        if (media == null) {
            return;
        }

        FeedItem item = media.getItem();
        int smartMarkAsPlayedSecs = UserPreferences.getSmartMarkAsPlayedSecs();
        boolean almostEnded = media.getDuration() > 0
                && media.getPosition() >= media.getDuration() - smartMarkAsPlayedSecs * 1000;

        boolean markAsPlayed = ended || almostEnded || (skipped && !UserPreferences.shouldSkipKeepEpisode());
        SynchronizationQueue.getInstance().enqueueEpisodePlayed(media, startPosition, markAsPlayed);
        if (item != null) {
            if (markAsPlayed) {
                DBWriter.markItemsPlayed(FeedItem.PLAYED, ended || almostEnded, Collections.singletonList(item), false);
                DBWriter.removeQueueItem(this, ended, item);
                // Reload, the feed preferences might have changed since the media was loaded
                Feed feed = DBReader.getFeed(item.getFeedId(), false, 0, 0);
                if (feed == null || feed.getPreferences() == null) {
                    feed = item.getFeed();
                }
                FeedPreferences.AutoDeleteAction action = feed.getPreferences().getCurrentAutoDelete();
                boolean autoDeleteEnabledGlobally = UserPreferences.isAutoDelete()
                        && (!item.getFeed().isLocalFeed() || UserPreferences.isAutoDeleteLocal());
                boolean shouldAutoDelete = action == FeedPreferences.AutoDeleteAction.ALWAYS
                        || (action == FeedPreferences.AutoDeleteAction.GLOBAL && autoDeleteEnabledGlobally);
                if (shouldAutoDelete && (!item.isTagged(FeedItem.TAG_FAVORITE)
                        || !UserPreferences.shouldFavoriteKeepEpisode())) {
                    DBWriter.deleteFeedMediaOfItem(this, media);
                }
            }
        }
        if (ended || ((skipped || playingNext) && String.valueOf(media.getId()).equals(playedMediaId))) {
            DBWriter.addItemToPlaybackHistory(media);
        }
    }

    private void setNextPlaybackSpeed() {
        if (player == null) {
            return;
        }
        List<Float> selectedSpeeds = UserPreferences.getPlaybackSpeedArray();
        if (selectedSpeeds.size() <= 1) {
            return;
        }

        float currentSpeed = player.getPlaybackParameters().speed;
        int speedPosition = selectedSpeeds.indexOf(currentSpeed);
        float newSpeed;

        if (speedPosition == selectedSpeeds.size() - 1 || speedPosition == -1) {
            newSpeed = selectedSpeeds.get(0);
        } else {
            newSpeed = selectedSpeeds.get(speedPosition + 1);
        }

        player.setPlaybackSpeed(newSpeed);
    }

    @UnstableApi
    private void seekToPreviousChapter() {
        if (currentPlayable == null || player == null) {
            return;
        }
        List<Chapter> chapters = currentPlayable.getChapters();
        if (chapters == null || chapters.isEmpty()) {
            player.seekTo(0);
            return;
        }
        long currentPosition = player.getCurrentPosition();
        int currentIdx = Chapter.getAfterPosition(chapters, (int) currentPosition);
        if (currentIdx < 0) {
            player.seekTo(0);
            return;
        }
        long currentStart = chapters.get(currentIdx).getStart();
        if (currentPosition - currentStart > 3000) {
            player.seekTo(currentStart);
        } else if (currentIdx > 0) {
            player.seekTo(chapters.get(currentIdx - 1).getStart());
        } else {
            player.seekTo(0);
        }
    }

    @UnstableApi
    private void toggleCurrentItemFavorite() {
        if (currentPlayable == null || currentPlayable.getItem() == null) {
            return;
        }
        FeedItem item = currentPlayable.getItem();
        DBWriter.toggleFavoriteItem(item);
        if (mediaSession != null) {
            sessionCallback.refreshNotification(mediaSession);
        }
    }

    @UnstableApi
    private void toggleVoiceBoostFromCar() {
        boolean currentlyActive = resolveEffectiveVoiceBoost(
                UserPreferences.isVoiceBoostEnabled(),
                UserPreferences.isAndroidAutoCarVoiceBoostEnabled(),
                isAndroidAutoConnected(),
                carVoiceBoostOverride);
        boolean nextState = !currentlyActive;
        if (isAndroidAutoConnected()) {
            carVoiceBoostOverride = nextState;
        } else {
            UserPreferences.setVoiceBoostEnabled(nextState);
        }
        applyVoiceBoost();
        if (mediaSession != null) {
            sessionCallback.refreshNotification(mediaSession);
        }
    }

    static boolean shouldSkipEpisodeOnNextChapter(@Nullable List<Chapter> chapters, int currentPositionMs) {
        if (chapters == null) {
            return false;
        }
        if (chapters.isEmpty()) {
            return true;
        }
        int nextChapter = Chapter.getAfterPosition(chapters, currentPositionMs) + 1;
        return nextChapter >= chapters.size();
    }

    @UnstableApi
    private void seekToNextChapter() {
        if (currentPlayable == null || player == null) {
            return;
        }
        List<Chapter> chapters = currentPlayable.getChapters();
        if (chapters == null) {
            return;
        }

        int currentPosition = (int) player.getCurrentPosition();
        if (shouldSkipEpisodeOnNextChapter(chapters, currentPosition)) {
            if (currentPlayable.getItem() != null) {
                startNextInQueue(currentPlayable, true, false);
            }
            return;
        }

        int nextChapter = Chapter.getAfterPosition(chapters, currentPosition) + 1;
        player.seekTo(chapters.get(nextChapter).getStart());
    }

    private boolean shouldBlockForStreamingConfirmation() {
        return currentPlayable != null
                && (player.getPlaybackState() == Player.STATE_READY
                    || player.getPlaybackState() == Player.STATE_BUFFERING)
                && needsStreaming(currentPlayable)
                && !NetworkUtils.isStreamingAllowed()
                && !shouldBypassMobileStreamingConfirmation(
                        UserPreferences.isAndroidAutoAllowMobileStreaming(), isAndroidAutoConnected())
                && !isCasting();
    }

    private boolean handleStreamingConfirmation() {
        if (pendingStreamMediaId != null && player.getCurrentMediaItem() != null
                && MediaItemAdapter.MEDIA_ID_CONFIRM_STREAMING.equals(player.getCurrentMediaItem().mediaId)) {
            final String mediaId = pendingStreamMediaId;
            pendingStreamMediaId = null;
            allowStreamingThisTime = true;
            MediaItem mediaItem = new MediaItem.Builder()
                    .setMediaId(mediaId)
                    .build();
            PlaybackController.bindToMedia3Service(
                    Media3PlaybackService.this, controller -> {
                        controller.setMediaItem(mediaItem);
                        controller.prepare();
                        controller.play();
                    });
            return true;
        }
        return false;
    }

    @UnstableApi
    private void showStreamingConfirmation(FeedMedia media) {
        pendingStreamMediaId = String.valueOf(media.getId());
        currentPlayable = null;
        MediaItem confirmItem = MediaItemAdapter.buildStreamingConfirmationItem(this,
                R.raw.no_streaming,
                getString(R.string.confirm_mobile_streaming_notification_title),
                getString(R.string.confirm_mobile_streaming_notification_message));
        player.setMediaItem(confirmItem);
        player.setPlayWhenReady(false);
        player.prepare();
        PlaybackServiceInterface.isPlaying = false;
        EventBus.getDefault().post(new StreamingConfirmationEvent());
        EventBus.getDefault().post(new PlayerStatusEvent());
    }

    private static boolean needsStreaming(FeedMedia media) {
        return !media.localFileAvailable() && !URLUtil.isContentUrl(media.getStreamUrl());
    }

    @UnstableApi
    private void handlePlaybackEnded() {
        FeedMedia media = currentPlayable;
        currentPlayable = null; // To avoid position updater saving position after we already reset it
        if (sleepTimer != null && sleepTimer.isActive()) {
            sleepTimer.episodeFinishedPlayback();
            if (!sleepTimer.shouldContinueToNextEpisode()) {
                sleepTimer = null;
                int startPosition = playbackStartPosition;
                Completable.fromAction(() -> updateDatabaseAfterPlayback(media, startPosition, true, false, false))
                        .subscribeOn(Schedulers.io())
                        .subscribe(() -> { }, error -> Log.e(TAG, Log.getStackTraceString(error)));
                PlaybackServiceInterface.isPlaying = false;
                player.setPlayWhenReady(false);
                player.stop();
                player.clearMediaItems();
                PlaybackPreferences.writeNoMediaPlaying();
                updateWidget();
                EventBus.getDefault().post(
                        new PlaybackServiceEvent(PlaybackServiceEvent.Action.SERVICE_SHUT_DOWN));
                EventBus.getDefault().post(new PlayerStatusEvent());
                return;
            }
        }
        startNextInQueue(media, false, true);
    }

    private boolean isCasting() {
        return player.getDeviceInfo().playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE;
    }

    /**
     * Loads the next item, and starts it if continuous playback is enabled.
     */
    @UnstableApi
    private void startNextInQueue(FeedMedia media, boolean wasSkipped, boolean ended) {
        if (queueLoaderDisposable != null) {
            queueLoaderDisposable.dispose();
        }
        if (media == null) {
            return;
        }
        FeedItem item = media.getItem();
        if (item == null) {
            return;
        }
        int startPosition = playbackStartPosition;
        queueLoaderDisposable = Maybe.fromCallable(() -> {
            FeedItem nextItem = findNextInQueue(item, UserPreferences.isFollowQueue(), wasSkipped);
            boolean hasNext = nextItem != null && nextItem.getMedia() != null;
            updateDatabaseAfterPlayback(media, startPosition, ended, wasSkipped, hasNext);
            if (hasNext) {
                return new Pair<>(nextItem.getMedia(),
                        MediaItemAdapter.fromPlayable(Media3PlaybackService.this, nextItem.getMedia(), false));
            }
            return null;
        })
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(
                        pair -> {
                            final FeedMedia nextMedia = pair.first;
                            final MediaItem nextMediaItem = pair.second;
                            if (player == null || confirmStreamingIfNeeded(nextMedia)) {
                                return;
                            }
                            switchToPlayable(nextMedia);
                            player.setPlayWhenReady(UserPreferences.isFollowQueue());
                            player.setMediaItem(nextMediaItem, SkipUtils.skipIntroIfNecessary(this, nextMedia));
                            player.prepare();
                            loadChaptersOfCurrentPlayable();
                        },
                        error -> Log.e(TAG, "Failed to load next queue item", error),
                        () -> {
                            currentPlayable = null;
                            PlaybackServiceInterface.isPlaying = false;
                            player.setPlayWhenReady(false);
                            player.stop();
                            player.clearMediaItems();
                            PlaybackPreferences.writeNoMediaPlaying();
                            updateWidget();
                            EventBus.getDefault().post(new PlayerStatusEvent());
                            EventBus.getDefault().post(
                                    new PlaybackServiceEvent(PlaybackServiceEvent.Action.SERVICE_SHUT_DOWN));
                            if (wasSkipped) {
                                EventBus.getDefault().post(new MessageEvent(getString(R.string.no_following_in_queue)));
                            }
                        });
    }

    @Nullable
    static FeedItem findNextInQueue(FeedItem currentItem, boolean followQueue, boolean wasSkipped) {
        FeedItem nextItem = DBReader.getNextInQueue(currentItem);
        if (nextItem != null) {
            return nextItem;
        }
        if (!followQueue && !wasSkipped) {
            return null;
        }
        LongList queueIds = DBReader.getQueueIDList();
        if (queueIds.contains(currentItem.getId()) || queueIds.size() == 0) {
            return null;
        }
        for (FeedItem candidate : DBReader.getQueue()) {
            if (candidate.getMedia() != null) {
                return candidate;
            }
        }
        return null;
    }

    @UnstableApi
    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onSleepTimerUpdated(SleepTimerUpdatedEvent event) {
        if (event.isOver()) {
            Log.d(TAG, "Sleep timer expired, pausing playback");
            if (player != null) {
                applyVolumeAdaption(1.0f);
                player.pause();
            }
            if (sleepTimer != null && sleepTimer.isActive()) {
                sleepTimer.stop();
            }
            sleepTimer = null;
            if (mediaSession != null) {
                sessionCallback.refreshNotification(mediaSession);
            }
        } else if (event.isCancelled()) {
            if (sleepTimer != null && !sleepTimer.isActive()) {
                sleepTimer = null;
            }
            applyVolumeAdaption(1.0f);
            if (mediaSession != null) {
                sessionCallback.refreshNotification(mediaSession);
            }
        } else if (!event.wasJustEnabled()) {
            long millisLeft = event.getMillisTimeLeft();
            if (millisLeft < SleepTimer.NOTIFICATION_THRESHOLD && millisLeft > 0) {
                float volume = (float) millisLeft / SleepTimer.NOTIFICATION_THRESHOLD;
                applyVolumeAdaption(Math.max(0.1f, volume));
            } else {
                applyVolumeAdaption(1.0f);
            }
        }
    }

    @UnstableApi
    private void startSleepTimer(long timeOrEpisodes) {
        if (sleepTimer != null) {
            sleepTimer.stop();
        }
        if (SleepTimerPreferences.getSleepTimerType() == SleepTimerType.EPISODES) {
            sleepTimer = new EpisodeSleepTimer(this);
        } else if (SleepTimerPreferences.getSleepTimerType() == SleepTimerType.CHAPTERS) {
            sleepTimer = new ChapterSleepTimer(this,
                    () -> currentPlayable != null ? currentPlayable.getChapters() : null);
        } else {
            sleepTimer = new ClockSleepTimer(this);
        }
        sleepTimer.start(timeOrEpisodes);
        if (mediaSession != null) {
            sessionCallback.refreshNotification(mediaSession);
        }
    }

    private void disableSleepTimer() {
        if (sleepTimer != null) {
            sleepTimer.stop();
            sleepTimer = null;
        } else if (!BuildConfig.DEBUG) {
            // Unblock user in case we somehow got into an inconsistent state
            EventBus.getDefault().postSticky(SleepTimerUpdatedEvent.cancelled());
        }
        if (player != null) {
            applyVolumeAdaption(1.0f);
        }
    }

    private void extendSleepTimer(long additionalTime) {
        if (sleepTimer != null && sleepTimer.isActive()) {
            long currentLeft = sleepTimer.getTimeLeft().getDisplayValue();
            sleepTimer.updateRemainingTime(currentLeft + additionalTime);
            EventBus.getDefault().postSticky(SleepTimerUpdatedEvent.updated(sleepTimer.getTimeLeft()));
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    @SuppressWarnings("unused")
    public void volumeAdaptionChanged(VolumeAdaptionChangedEvent event) {
        if (currentPlayable != null && currentPlayable.getItem() != null
                && currentPlayable.getItem().getFeed() != null
                && currentPlayable.getItem().getFeed().getId() == event.getFeedId()) {
            currentPlayable.getItem().getFeed().getPreferences()
                    .setVolumeAdaptionSetting(event.getVolumeAdaptionSetting());
            volumeAdaptionFactor = resolveEffectiveVolumeAdaption(
                    currentPlayable,
                    UserPreferences.getGlobalVolumeAdaption(),
                    UserPreferences.getAndroidAutoCarVolumeAdaption(),
                    isAndroidAutoConnected()).getAdaptionFactor();
            applyVolumeAdaption(1.0f);
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    @SuppressWarnings("unused")
    public void skipIntroEndingChanged(SkipIntroEndingChangedEvent event) {
        if (currentPlayable == null || currentPlayable.getItem() == null || currentPlayable.getItem().getFeed() == null
                || currentPlayable.getItem().getFeedId() != event.getFeedId()) {
            return;
        }
        currentPlayable.getItem().getFeed().getPreferences().setFeedSkipIntro(event.getSkipIntro());
        currentPlayable.getItem().getFeed().getPreferences().setFeedSkipEnding(event.getSkipEnding());
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    @SuppressWarnings("unused")
    @OptIn(markerClass = UnstableApi.class)
    public void speedPresetChanged(SpeedPresetChangedEvent event) {
        if (player == null || exoPlayer == null
                || currentPlayable == null || currentPlayable.getItem() == null
                || currentPlayable.getItem().getFeedId() != event.getFeedId()) {
            return;
        }
        player.setPlaybackSpeed(event.getSpeed() == FeedPreferences.SPEED_USE_GLOBAL
                ? UserPreferences.getPlaybackSpeed() : event.getSpeed());
        boolean skipSilence = event.getSkipSilence() == FeedPreferences.SkipSilence.GLOBAL
                ? UserPreferences.isSkipSilence() : event.getSkipSilence() == FeedPreferences.SkipSilence.AGGRESSIVE;
        PlaybackPreferences.setCurrentlyPlayingTemporarySkipSilence(skipSilence);
        exoPlayer.setSkipSilenceEnabled(skipSilence);
    }

    private void notifyBrowseTreeChanged(String... parentIds) {
        if (mediaSession == null) {
            return;
        }
        for (String parentId : parentIds) {
            mediaSession.notifyChildrenChanged(parentId, Integer.MAX_VALUE, null);
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    @SuppressWarnings("unused")
    public void queueUpdated(QueueEvent event) {
        notifyBrowseTreeChanged(
                MediaLibrarySessionCallback.MEDIA_ID_QUEUE,
                MediaLibrarySessionCallback.MEDIA_ID_HOME,
                MediaLibrarySessionCallback.MEDIA_ID_CONTINUE_LISTENING,
                MediaLibrarySessionCallback.MEDIA_ID_ROOT);
        refreshUpNextQueueTimeline();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    @SuppressWarnings("unused")
    public void feedListUpdated(FeedListUpdateEvent event) {
        notifyBrowseTreeChanged(
                MediaLibrarySessionCallback.MEDIA_ID_SUBSCRIPTIONS,
                MediaLibrarySessionCallback.MEDIA_ID_ROOT);
    }

    @UnstableApi
    @Subscribe(threadMode = ThreadMode.MAIN)
    @SuppressWarnings("unused")
    public void androidAutoSettingsChanged(AndroidAutoSettingsChangedEvent event) {
        carVoiceBoostOverride = null;
        notifyBrowseTreeChanged(
                MediaLibrarySessionCallback.MEDIA_ID_ROOT,
                MediaLibrarySessionCallback.MEDIA_ID_HOME,
                MediaLibrarySessionCallback.MEDIA_ID_SUBSCRIPTIONS,
                MediaLibrarySessionCallback.MEDIA_ID_QUEUE,
                MediaLibrarySessionCallback.MEDIA_ID_DOWNLOADS,
                MediaLibrarySessionCallback.MEDIA_ID_EPISODES,
                MediaLibrarySessionCallback.MEDIA_ID_INBOX,
                MediaLibrarySessionCallback.MEDIA_ID_FAVORITES,
                MediaLibrarySessionCallback.MEDIA_ID_CONTINUE_LISTENING,
                MediaLibrarySessionCallback.MEDIA_ID_CURRENT_CHAPTERS);
        refreshAudioEffectsAndButtons();
    }

    @OptIn(markerClass = UnstableApi.class)
    @Subscribe(threadMode = ThreadMode.MAIN)
    @SuppressWarnings("unused")
    public void feedItemsUpdated(FeedItemEvent event) {
        notifyBrowseTreeChanged(
                MediaLibrarySessionCallback.MEDIA_ID_QUEUE,
                MediaLibrarySessionCallback.MEDIA_ID_HOME,
                MediaLibrarySessionCallback.MEDIA_ID_DOWNLOADS,
                MediaLibrarySessionCallback.MEDIA_ID_EPISODES,
                MediaLibrarySessionCallback.MEDIA_ID_INBOX,
                MediaLibrarySessionCallback.MEDIA_ID_FAVORITES,
                MediaLibrarySessionCallback.MEDIA_ID_SUBSCRIPTIONS,
                MediaLibrarySessionCallback.MEDIA_ID_CONTINUE_LISTENING,
                MediaLibrarySessionCallback.MEDIA_ID_CURRENT_CHAPTERS,
                MediaLibrarySessionCallback.MEDIA_ID_ROOT);
        Set<Long> feedIds = new HashSet<>();
        for (FeedItem item : event.items) {
            if (feedIds.add(item.getFeedId())) {
                notifyBrowseTreeChanged(MediaItemAdapter.MEDIA_ID_FEED_PREFIX + item.getFeedId());
            }
        }
        if (currentPlayable == null) {
            return;
        }
        int index = FeedItemEvent.indexOfItemWithId(event.items, currentPlayable.getItemId());
        if (index >= 0) {
            FeedItem updatedItem = event.items.get(index);
            if (currentPlayable.getItem() != null) {
                boolean updatedFav = updatedItem.isTagged(FeedItem.TAG_FAVORITE);
                if (updatedFav != currentPlayable.getItem().isTagged(FeedItem.TAG_FAVORITE)) {
                    if (updatedFav) {
                        currentPlayable.getItem().addTag(FeedItem.TAG_FAVORITE);
                    } else {
                        currentPlayable.getItem().removeTag(FeedItem.TAG_FAVORITE);
                    }
                    if (mediaSession != null) {
                        sessionCallback.refreshNotification(mediaSession);
                    }
                }
            }
            if (currentPlayable.localFileAvailable() && updatedItem.getMedia() != null
                    && !updatedItem.getMedia().localFileAvailable()) {
                if (player != null) {
                    player.stop();
                    player.clearMediaItems();
                }
                currentPlayable = null;
                PlaybackPreferences.writeNoMediaPlaying();
                updateWidget();
                EventBus.getDefault().post(new PlayerStatusEvent());
            }
        }
    }

    static boolean isValidAudioSessionId(int audioSessionId) {
        return audioSessionId > INVALID_AUDIO_SESSION_ID;
    }

    private void releaseAudioEffects() {
        if (loudnessEnhancer != null) {
            try {
                loudnessEnhancer.release();
            } catch (Exception e) {
                Log.d(TAG, e.toString());
            }
            loudnessEnhancer = null;
        }
        if (voiceBoostEqualizer != null) {
            try {
                voiceBoostEqualizer.release();
            } catch (Exception e) {
                Log.d(TAG, e.toString());
            }
            voiceBoostEqualizer = null;
        }
    }

    private void initLoudnessEnhancer(int audioSessionId) {
        if (!VolumeAdaptionSetting.isBoostSupported()
                || !isValidAudioSessionId(audioSessionId)
                || audioSessionId == failedLoudnessSessionId) {
            return;
        }
        LoudnessEnhancer oldEnhancer = this.loudnessEnhancer;
        try {
            LoudnessEnhancer newEnhancer = new LoudnessEnhancer(audioSessionId);
            if (oldEnhancer != null) {
                newEnhancer.setEnabled(oldEnhancer.getEnabled());
                if (oldEnhancer.getEnabled()) {
                    newEnhancer.setTargetGain((int) oldEnhancer.getTargetGain());
                }
                oldEnhancer.release();
            }
            this.loudnessEnhancer = newEnhancer;
        } catch (Exception e) {
            Log.d(TAG, e.toString());
            if (oldEnhancer != null) {
                try {
                    oldEnhancer.release();
                } catch (Exception releaseError) {
                    Log.d(TAG, releaseError.toString());
                }
            }
            this.loudnessEnhancer = null;
            this.failedLoudnessSessionId = audioSessionId;
        }
    }

    static boolean resolveEffectiveVoiceBoost(boolean appVoiceBoost, boolean carAutoVoiceBoost,
                                                boolean carConnected, @Nullable Boolean carOverride) {
        if (carConnected) {
            if (carOverride != null) {
                return carOverride;
            }
            return carAutoVoiceBoost || appVoiceBoost;
        }
        return appVoiceBoost;
    }

    static VolumeAdaptionSetting resolveEffectiveVolumeAdaption(
            @Nullable FeedMedia playable, VolumeAdaptionSetting globalSetting) {
        return resolveEffectiveVolumeAdaption(playable, globalSetting, null, false);
    }

    static VolumeAdaptionSetting resolveEffectiveVolumeAdaption(
            @Nullable FeedMedia playable,
            VolumeAdaptionSetting globalSetting,
            @Nullable VolumeAdaptionSetting carVolumeAdaption,
            boolean carConnected) {
        if (playable != null && playable.getItem() != null
                && playable.getItem().getFeed() != null
                && playable.getItem().getFeed().getPreferences() != null) {
            VolumeAdaptionSetting feedSetting = playable.getItem().getFeed()
                    .getPreferences().getVolumeAdaptionSetting();
            if (feedSetting != null && feedSetting != VolumeAdaptionSetting.OFF) {
                return feedSetting;
            }
        }
        if (carConnected && carVolumeAdaption != null) {
            return carVolumeAdaption;
        }
        return globalSetting != null ? globalSetting : VolumeAdaptionSetting.OFF;
    }

    static short computeVoiceBoostGain(int centerFreqMilliHz, short minLevel, short maxLevel) {
        int freqHz = centerFreqMilliHz / 1000;
        int gainMb;
        if (freqHz < 200) {
            gainMb = -200;
        } else if (freqHz < 500) {
            gainMb = 0;
        } else if (freqHz < 1000) {
            gainMb = 150;
        } else if (freqHz <= 4000) {
            gainMb = 350;
        } else if (freqHz <= 8000) {
            gainMb = 150;
        } else {
            gainMb = -100;
        }
        return (short) Math.max(minLevel, Math.min(maxLevel, gainMb));
    }

    private void initVoiceBoostEqualizer(int audioSessionId) {
        if (!isValidAudioSessionId(audioSessionId) || audioSessionId == failedEqualizerSessionId) {
            return;
        }
        Equalizer oldEq = this.voiceBoostEqualizer;
        try {
            Equalizer newEq = new Equalizer(0, audioSessionId);
            if (oldEq != null) {
                oldEq.release();
            }
            this.voiceBoostEqualizer = newEq;
        } catch (Exception e) {
            Log.d(TAG, e.toString());
            if (oldEq != null) {
                try {
                    oldEq.release();
                } catch (Exception releaseError) {
                    Log.d(TAG, releaseError.toString());
                }
            }
            this.voiceBoostEqualizer = null;
            this.failedEqualizerSessionId = audioSessionId;
        }
    }

    private void applyVoiceBoost() {
        boolean enabled = resolveEffectiveVoiceBoost(
                UserPreferences.isVoiceBoostEnabled(),
                UserPreferences.isAndroidAutoCarVoiceBoostEnabled(),
                isAndroidAutoConnected(),
                carVoiceBoostOverride);
        if (!enabled) {
            Equalizer existing = this.voiceBoostEqualizer;
            if (existing != null) {
                try {
                    existing.setEnabled(false);
                } catch (Exception e) {
                    Log.d(TAG, e.toString());
                }
            }
            return;
        }
        if (this.voiceBoostEqualizer == null) {
            initVoiceBoostEqualizer(currentAudioSessionId);
        }
        Equalizer eq = this.voiceBoostEqualizer;
        if (eq == null) {
            return;
        }
        try {
            short[] range = eq.getBandLevelRange();
            short minLevel = range[0];
            short maxLevel = range[1];
            short numBands = eq.getNumberOfBands();
            for (short band = 0; band < numBands; band++) {
                int centerFreq = eq.getCenterFreq(band);
                eq.setBandLevel(band, computeVoiceBoostGain(centerFreq, minLevel, maxLevel));
            }
            eq.setEnabled(true);
        } catch (Exception e) {
            Log.d(TAG, e.toString());
        }
    }

    private void applyVolumeAdaption(float baseVolume) {
        if (player == null) {
            return;
        }
        float v = baseVolume * volumeAdaptionFactor;
        if (v > 1) {
            player.setVolume(1.0f);
            if (loudnessEnhancer == null) {
                initLoudnessEnhancer(currentAudioSessionId);
            }
            try {
                if (loudnessEnhancer != null) {
                    loudnessEnhancer.setEnabled(true);
                    loudnessEnhancer.setTargetGain((int) (1000 * (v - 1)));
                }
            } catch (Exception e) {
                Log.d(TAG, e.toString());
            }
        } else {
            player.setVolume(v);
            try {
                if (loudnessEnhancer != null) {
                    loudnessEnhancer.setEnabled(false);
                }
            } catch (Exception e) {
                Log.d(TAG, e.toString());
            }
        }
    }
}
