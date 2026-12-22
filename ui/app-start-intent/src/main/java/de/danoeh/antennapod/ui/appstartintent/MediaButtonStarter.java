package de.danoeh.antennapod.ui.appstartintent;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;

import androidx.annotation.OptIn;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaSessionService;
import androidx.media3.session.PlaybackPendingIntentBuilder;

public abstract class MediaButtonStarter {
    private static final String MEDIA3_PLAYBACK_SERVICE =
            "de.danoeh.antennapod.playback.service.Media3PlaybackService";
    private static final String MEDIA3_MEDIA_BUTTON_RECEIVER =
            "de.danoeh.antennapod.playback.service.Media3MediaButtonReceiver";
    public static final String EXTRA_MEDIA_BUTTON_SOURCE = "media_button_source";
    public static final String MEDIA_BUTTON_SOURCE_WIDGET = "widget";

    public static Intent createIntent(Context context, int eventCode) {
        KeyEvent event = new KeyEvent(KeyEvent.ACTION_DOWN, eventCode);
        Intent startingIntent = new Intent(Intent.ACTION_MEDIA_BUTTON);
        startingIntent.setPackage(context.getPackageName());
        startingIntent.putExtra(Intent.EXTRA_KEY_EVENT, event);
        return startingIntent;
    }

    @OptIn(markerClass = UnstableApi.class)
    public static PendingIntent createPendingIntent(Context context, @Player.Command int command) {
        if (command == Player.COMMAND_SEEK_BACK
                || command == Player.COMMAND_SEEK_FORWARD
                || command == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM) {
            int keyCode;
            if (command == Player.COMMAND_SEEK_BACK) {
                keyCode = KeyEvent.KEYCODE_MEDIA_REWIND;
            } else if (command == Player.COMMAND_SEEK_FORWARD) {
                keyCode = KeyEvent.KEYCODE_MEDIA_FAST_FORWARD;
            } else {
                keyCode = KeyEvent.KEYCODE_MEDIA_NEXT;
            }
            Intent intent = createIntent(context, keyCode)
                    .setComponent(new ComponentName(context, MEDIA3_MEDIA_BUTTON_RECEIVER))
                    .putExtra(EXTRA_MEDIA_BUTTON_SOURCE, MEDIA_BUTTON_SOURCE_WIDGET);
            return PendingIntent.getBroadcast(context, command, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        }
        Bundle extras = new Bundle();
        extras.putString(EXTRA_MEDIA_BUTTON_SOURCE, MEDIA_BUTTON_SOURCE_WIDGET);
        return new PlaybackPendingIntentBuilder(context, command, getMedia3ServiceClass())
                .setStartAsForegroundService(command == Player.COMMAND_PLAY_PAUSE)
                .setExtras(extras)
                .build();
    }

    @SuppressWarnings("unchecked")
    private static Class<? extends MediaSessionService> getMedia3ServiceClass() {
        try {
            return (Class<? extends MediaSessionService>) Class.forName(MEDIA3_PLAYBACK_SERVICE);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }
}
