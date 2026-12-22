package de.danoeh.antennapod.playback.service;

import android.app.Service;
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
}
