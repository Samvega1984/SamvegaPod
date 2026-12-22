package de.danoeh.antennapod.playback.service.internal;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import de.danoeh.antennapod.event.playback.PlaybackPositionEvent;
import de.danoeh.antennapod.event.playback.SleepTimerUpdatedEvent;
import de.danoeh.antennapod.storage.preferences.SleepTimerPreferences;
import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowSensor;
import org.robolectric.shadows.ShadowSensorManager;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class EpisodeSleepTimerTest {
    private EpisodeSleepTimer timer;
    private ShadowSensorManager shadowSensorManager;
    private List<SleepTimerUpdatedEvent> events;

    @Subscribe
    public void onSleepTimerUpdated(SleepTimerUpdatedEvent event) {
        events.add(event);
    }

    @Before
    public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        SleepTimerPreferences.init(context);
        SleepTimerPreferences.setShakeToReset(true);
        SensorManager sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        shadowSensorManager = Shadows.shadowOf(sensorManager);
        shadowSensorManager.addSensor(ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER));
        events = new ArrayList<>();
        EventBus.getDefault().register(this);
        timer = new EpisodeSleepTimer(context);
    }

    @After
    public void tearDown() {
        if (EventBus.getDefault().isRegistered(timer)) {
            EventBus.getDefault().unregister(timer);
        }
        if (EventBus.getDefault().isRegistered(this)) {
            EventBus.getDefault().unregister(this);
        }
        EventBus.getDefault().removeStickyEvent(SleepTimerUpdatedEvent.class);
    }

    @Test
    public void ignoresPositionAtOrPastDurationAndUnknownDuration() {
        timer.start(1);
        events.clear();

        timer.playbackPositionUpdate(new PlaybackPositionEvent(60_000, 60_000));
        timer.playbackPositionUpdate(new PlaybackPositionEvent(65_000, 60_000));
        timer.playbackPositionUpdate(new PlaybackPositionEvent(0, 0));

        assertTrue(events.isEmpty());
        assertEquals(0, shadowSensorManager.getListeners().size());
        assertTrue(timer.isActive());
        assertTrue(EventBus.getDefault().isRegistered(timer));
    }

    @Test
    public void postsRemainingTimeAndRegistersShakeListenerNearEnd() {
        timer.start(1);
        events.clear();

        timer.playbackPositionUpdate(new PlaybackPositionEvent(55_000, 60_000));

        assertEquals(1, events.size());
        assertFalse(events.get(0).isOver());
        assertEquals(5_000, events.get(0).getMillisTimeLeft());
        assertEquals(1, shadowSensorManager.getListeners().size());
        SleepTimerUpdatedEvent sticky = EventBus.getDefault().getStickyEvent(SleepTimerUpdatedEvent.class);
        assertNotNull(sticky);
        assertEquals(5_000, sticky.getMillisTimeLeft());
    }

    @Test
    public void finishesLastEpisodeCleanlyAndUnregistersListeners() {
        timer.start(1);
        timer.playbackPositionUpdate(new PlaybackPositionEvent(55_000, 60_000));
        assertEquals(1, shadowSensorManager.getListeners().size());
        events.clear();

        timer.episodeFinishedPlayback();
        boolean shouldContinue = timer.shouldContinueToNextEpisode();

        assertFalse(shouldContinue);
        assertFalse(timer.isActive());
        assertFalse(EventBus.getDefault().isRegistered(timer));
        assertEquals(0, shadowSensorManager.getListeners().size());
        assertTrue(events.stream().anyMatch(SleepTimerUpdatedEvent::isCancelled));
    }

    @Test
    public void continuesWhenMultipleEpisodesRemain() {
        timer.start(2);

        timer.episodeFinishedPlayback();
        boolean shouldContinue = timer.shouldContinueToNextEpisode();

        assertTrue(shouldContinue);
        assertTrue(timer.isActive());
        assertTrue(EventBus.getDefault().isRegistered(timer));
        SleepTimerUpdatedEvent sticky = EventBus.getDefault().getStickyEvent(SleepTimerUpdatedEvent.class);
        assertNotNull(sticky);
        assertEquals(1, sticky.getDisplayTimeLeft());
    }
}
