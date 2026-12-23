package de.danoeh.antennapod.playback.service;

import android.app.Service;
import androidx.media3.common.PlaybackException;
import java.util.concurrent.TimeUnit;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class Media3PlaybackServiceAutoTest {

    @Test
    public void identifiesAndroidAutoControllerPackages() {
        assertTrue(Media3PlaybackService.isAndroidAutoControllerPackage("com.google.android.projection.gearhead"));
        assertTrue(Media3PlaybackService.isAndroidAutoControllerPackage("com.google.android.googlequicksearchbox"));
        assertTrue(Media3PlaybackService.isAndroidAutoControllerPackage("com.google.android.apps.automotive.media"));
        assertTrue(Media3PlaybackService.isAndroidAutoControllerPackage("android.car.media"));
        assertFalse(Media3PlaybackService.isAndroidAutoControllerPackage("com.example.other"));
        assertFalse(Media3PlaybackService.isAndroidAutoControllerPackage(null));
    }

    @Test
    public void bypassesMobileStreamingOnlyWhenConnectedAndEnabled() {
        assertTrue(Media3PlaybackService.shouldBypassMobileStreamingConfirmation(true, true));
        assertFalse(Media3PlaybackService.shouldBypassMobileStreamingConfirmation(true, false));
        assertFalse(Media3PlaybackService.shouldBypassMobileStreamingConfirmation(false, true));
        assertFalse(Media3PlaybackService.shouldBypassMobileStreamingConfirmation(false, false));
    }

    @Test
    public void returnsStartNotStickyUnlessCasting() {
        assertEquals(Service.START_NOT_STICKY, Media3PlaybackService.resolveStartCommandReturnValue(false));
        assertEquals(Service.START_STICKY, Media3PlaybackService.resolveStartCommandReturnValue(true));
    }

    @Test
    public void shouldAutoRefreshOnAutoConnectRespectsCooldownAndState() {
        long cooldown = TimeUnit.MINUTES.toMillis(15);
        long now = 1_700_000_000_000L;
        assertTrue(Media3PlaybackService.shouldAutoRefreshOnAutoConnect(true, true, 0L, now, cooldown));
        assertFalse(Media3PlaybackService.shouldAutoRefreshOnAutoConnect(
                true, true, now - TimeUnit.MINUTES.toMillis(5), now, cooldown));
        assertTrue(Media3PlaybackService.shouldAutoRefreshOnAutoConnect(
                true, true, now - cooldown, now, cooldown));
        assertFalse(Media3PlaybackService.shouldAutoRefreshOnAutoConnect(false, true, 0L, now, cooldown));
        assertFalse(Media3PlaybackService.shouldAutoRefreshOnAutoConnect(true, false, 0L, now, cooldown));
    }

    @Test
    public void identifiesTransientNetworkErrorsAndRetryDelays() {
        assertTrue(Media3PlaybackService.isTransientNetworkErrorCode(
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED));
        assertTrue(Media3PlaybackService.isTransientNetworkErrorCode(
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT));
        assertTrue(Media3PlaybackService.isTransientNetworkErrorCode(
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED));
        assertTrue(Media3PlaybackService.isTransientNetworkErrorCode(
                PlaybackException.ERROR_CODE_TIMEOUT));
        assertFalse(Media3PlaybackService.isTransientNetworkErrorCode(
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED));
        assertFalse(Media3PlaybackService.isTransientNetworkError(null));
        assertEquals(2000L, Media3PlaybackService.computeStreamRetryDelayMs(0));
        assertEquals(5000L, Media3PlaybackService.computeStreamRetryDelayMs(1));
    }
}
