package de.danoeh.antennapod.playback.service;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.KeyEvent;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.core.content.ContextCompat;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaButtonReceiver;
import androidx.media3.session.PlaybackPendingIntentBuilder;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.playback.base.PlayerStatus;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.database.DBWriter;
import de.danoeh.antennapod.storage.preferences.PlaybackPreferences;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import de.danoeh.antennapod.ui.appstartintent.MediaButtonStarter;
import de.danoeh.antennapod.ui.episodes.PlaybackSpeedUtils;
import de.danoeh.antennapod.ui.widget.WidgetUpdater;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;

import java.util.Collections;
import java.util.Date;
import java.util.concurrent.ExecutionException;

@OptIn(markerClass = UnstableApi.class)
public class Media3MediaButtonReceiver extends MediaButtonReceiver {
    private static final String TAG = "Media3MediaButtonRecv";

    @Override
    public void onReceive(Context context, @Nullable Intent intent) {
        KeyEvent keyEvent = intent != null ? intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT) : null;
        if (keyEvent == null || !Intent.ACTION_MEDIA_BUTTON.equals(intent.getAction())
                || keyEvent.getAction() != KeyEvent.ACTION_DOWN || keyEvent.getRepeatCount() != 0) {
            super.onReceive(context, intent);
            return;
        }
        int keyCode = keyEvent.getKeyCode();
        Log.d(TAG, "onReceive: " + KeyEvent.keyCodeToString(keyCode)
                + ", isPlaying=" + PlaybackServiceInterface.isPlaying);

        boolean fromWidget = MediaButtonStarter.MEDIA_BUTTON_SOURCE_WIDGET.equals(
                intent.getStringExtra(MediaButtonStarter.EXTRA_MEDIA_BUTTON_SOURCE));
        if (fromWidget && isWidgetActionKey(keyCode)) {
            Media3PlaybackService activeService = Media3PlaybackService.getActiveInstance();
            if (activeService != null && activeService.handleWidgetMediaButton(keyCode)) {
                return;
            }
            PendingResult pendingResult = goAsync();
            Completable.fromAction(() -> handleBackgroundWidgetAction(context, keyCode))
                    .subscribeOn(Schedulers.io())
                    .doFinally(pendingResult::finish)
                    .subscribe(() -> { }, error -> Log.e(TAG, "Unable to handle widget button", error));
            return;
        }

        if (keyCode == KeyEvent.KEYCODE_MEDIA_STOP
                && Media3PlaybackService.getActiveInstance() == null
                && PlaybackPreferences.getCurrentlyPlayingFeedMediaId() == PlaybackPreferences.NO_MEDIA_PLAYING) {
            PendingResult pendingResult = goAsync();
            Completable.fromAction(() -> WidgetUpdater.updateWidget(context,
                            new WidgetUpdater.WidgetState(PlayerStatus.STOPPED)))
                    .subscribeOn(Schedulers.io())
                    .doFinally(pendingResult::finish)
                    .subscribe(() -> { }, error -> Log.e(TAG, "Unable to update widget", error));
            return;
        }

        if (PlaybackServiceInterface.isPlaying) {
            Intent serviceIntent = new Intent(intent);
            serviceIntent.setComponent(new ComponentName(context, Media3PlaybackService.class));
            try {
                context.startService(serviceIntent);
            } catch (IllegalStateException e) {
                Log.e(TAG, "Unable to start service", e);
            }
            return;
        }

        if (!isPlayKey(keyCode)
                || PlaybackPreferences.getCurrentlyPlayingFeedMediaId() != PlaybackPreferences.NO_MEDIA_PLAYING) {
            super.onReceive(context, intent);
            return;
        }

        PendingResult pendingResult = goAsync();
        Single.fromCallable(() -> DBReader.getPausedQueue(1))
                .subscribeOn(Schedulers.io())
                .doFinally(pendingResult::finish)
                .subscribe(resumable -> {
                    Log.d(TAG, "Resumable: " + resumable.size());
                    if (!resumable.isEmpty()) {
                        handleIntentAndMaybeStartTheService(context, intent);
                    }
                }, error -> Log.e(TAG, "Unable to load media for resumption", error));
    }

    static void handleBackgroundWidgetAction(Context context, int keyCode)
            throws ExecutionException, InterruptedException {
        FeedMedia media = DBReader.getFeedMedia(PlaybackPreferences.getCurrentlyPlayingFeedMediaId());
        if (media == null) {
            WidgetUpdater.updateWidget(context, new WidgetUpdater.WidgetState(PlayerStatus.STOPPED));
            return;
        }
        if (keyCode == KeyEvent.KEYCODE_MEDIA_REWIND) {
            int newPosition = Math.max(0, media.getPosition() - UserPreferences.getRewindSecs() * 1000);
            updateMediaPosition(media, newPosition);
            WidgetUpdater.updateWidget(context, new WidgetUpdater.WidgetState(
                    media, PlayerStatus.PAUSED, newPosition, media.getDuration(),
                    PlaybackSpeedUtils.getCurrentPlaybackSpeed(media)));
        } else if (keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) {
            int target = media.getPosition() + UserPreferences.getFastForwardSecs() * 1000;
            if (media.getDuration() > 0 && target >= media.getDuration()) {
                advanceAfterBackgroundSkipOrEnd(context, media, true);
            } else {
                updateMediaPosition(media, target);
                WidgetUpdater.updateWidget(context, new WidgetUpdater.WidgetState(
                        media, PlayerStatus.PAUSED, target, media.getDuration(),
                        PlaybackSpeedUtils.getCurrentPlaybackSpeed(media)));
            }
        } else if (keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) {
            advanceAfterBackgroundSkipOrEnd(context, media, false);
        }
    }

    private static void updateMediaPosition(FeedMedia media, int newPosition)
            throws ExecutionException, InterruptedException {
        media.setPosition(newPosition);
        if (media.getLastPlayedTimeHistory() == null) {
            media.setLastPlayedTimeHistory(new Date(0));
        }
        DBWriter.setFeedMediaPlaybackInformation(media).get();
    }

    private static void advanceAfterBackgroundSkipOrEnd(Context context, FeedMedia media, boolean ended)
            throws ExecutionException, InterruptedException {
        FeedItem item = media.getItem();
        FeedItem nextItem = item != null
                ? Media3PlaybackService.findNextInQueue(item, UserPreferences.isFollowQueue(), !ended)
                : null;
        if (item != null) {
            boolean markPlayed = ended || !UserPreferences.shouldSkipKeepEpisode();
            if (markPlayed) {
                DBWriter.markItemsPlayed(FeedItem.PLAYED, ended, Collections.singletonList(item)).get();
                DBWriter.removeQueueItem(context, ended, item).get();
            }
        }
        if (nextItem != null && nextItem.getMedia() != null) {
            FeedMedia nextMedia = nextItem.getMedia();
            PlaybackPreferences.writeMediaPlaying(nextMedia);
            boolean followQueue = UserPreferences.isFollowQueue();
            WidgetUpdater.updateWidget(context, new WidgetUpdater.WidgetState(
                    nextMedia,
                    followQueue ? PlayerStatus.PLAYING : PlayerStatus.PAUSED,
                    nextMedia.getPosition(),
                    nextMedia.getDuration(),
                    PlaybackSpeedUtils.getCurrentPlaybackSpeed(nextMedia)));
            if (followQueue) {
                Bundle extras = new Bundle();
                extras.putString(MediaButtonStarter.EXTRA_MEDIA_BUTTON_SOURCE,
                        MediaButtonStarter.MEDIA_BUTTON_SOURCE_WIDGET);
                Intent playIntent = PlaybackPendingIntentBuilder.createMediaButtonIntent(
                        context, Player.COMMAND_PLAY_PAUSE, extras, null, Media3PlaybackService.class);
                ContextCompat.startForegroundService(context, playIntent);
            }
        } else {
            PlaybackPreferences.writeNoMediaPlaying();
            WidgetUpdater.updateWidget(context, new WidgetUpdater.WidgetState(PlayerStatus.STOPPED));
        }
    }

    private static boolean isWidgetActionKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_MEDIA_REWIND
                || keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
                || keyCode == KeyEvent.KEYCODE_MEDIA_NEXT;
    }

    private static boolean isPlayKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_MEDIA_PLAY
                || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                || keyCode == KeyEvent.KEYCODE_HEADSETHOOK;
    }
}
