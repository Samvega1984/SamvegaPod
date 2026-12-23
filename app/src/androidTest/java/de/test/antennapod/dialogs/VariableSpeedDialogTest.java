package de.test.antennapod.dialogs;

import android.content.Intent;
import android.graphics.Rect;
import android.view.View;
import androidx.test.espresso.UiController;
import androidx.test.espresso.ViewAction;
import androidx.test.espresso.intent.rule.IntentsTestRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import de.danoeh.antennapod.R;
import de.danoeh.antennapod.activity.MainActivity;
import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.model.feed.FeedPreferences;
import de.danoeh.antennapod.model.feed.VolumeAdaptionSetting;
import de.danoeh.antennapod.storage.database.PodDBAdapter;
import de.danoeh.antennapod.storage.preferences.PlaybackPreferences;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import de.danoeh.antennapod.ui.screen.playback.VariableSpeedDialog;
import de.test.antennapod.EspressoTestUtils;
import org.hamcrest.Matcher;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Date;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom;
import static androidx.test.espresso.matcher.ViewMatchers.isChecked;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static de.test.antennapod.EspressoTestUtils.waitForViewGlobally;
import static org.hamcrest.Matchers.allOf;
import static org.junit.Assert.assertFalse;

@RunWith(AndroidJUnit4.class)
public class VariableSpeedDialogTest {

    @Rule
    public IntentsTestRule<MainActivity> activityRule = new IntentsTestRule<>(MainActivity.class, false, false);

    @Before
    public void setUp() {
        EspressoTestUtils.clearPreferences();
        EspressoTestUtils.clearDatabase();
        activityRule.launchActivity(new Intent());
    }

    @Test
    public void testFeedSkipSilenceIsNotSavedAsGlobal() throws Exception {
        Feed feed = new Feed("http://example.com/feed", null, "Feed");
        FeedItem item = new FeedItem(0, "Item", "item", "http://example.com/item", new Date(),
                FeedItem.UNPLAYED, feed);
        FeedMedia media = new FeedMedia(item, "http://example.com/episode.mp3", 0, "audio/mp3");
        item.setMedia(media);
        feed.setItems(new ArrayList<>());
        feed.getItems().add(item);
        FeedPreferences preferences = new FeedPreferences(0, FeedPreferences.AutoDownloadSetting.GLOBAL,
                FeedPreferences.AutoDeleteAction.GLOBAL, VolumeAdaptionSetting.OFF,
                FeedPreferences.NewEpisodesAction.GLOBAL, null, null);
        preferences.setFeedPlaybackSpeed(1.0f);
        preferences.setFeedSkipSilence(FeedPreferences.SkipSilence.AGGRESSIVE);
        feed.setPreferences(preferences);
        PodDBAdapter adapter = PodDBAdapter.getInstance();
        adapter.open();
        adapter.setCompleteFeed(feed);
        adapter.close();
        PlaybackPreferences.writeMediaPlaying(media);
        UserPreferences.setSkipSilence(false);

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> new VariableSpeedDialog()
                .show(activityRule.getActivity().getSupportFragmentManager(), null));
        waitForViewGlobally(withId(R.id.speed_seek_bar), 5000);
        onView(withId(R.id.skipSilence)).perform(new ViewAction() {
            @Override
            public Matcher<View> getConstraints() {
                return isAssignableFrom(View.class);
            }

            @Override
            public String getDescription() {
                return "request view rectangle on screen";
            }

            @Override
            public void perform(UiController uiController, View view) {
                view.requestRectangleOnScreen(new Rect(0, 0, view.getWidth(), view.getHeight()), true);
                uiController.loopMainThreadUntilIdle();
            }
        });
        waitForViewGlobally(allOf(withId(R.id.skipSilence), isChecked()), 5000);

        assertFalse(UserPreferences.isSkipSilence());
    }
}
