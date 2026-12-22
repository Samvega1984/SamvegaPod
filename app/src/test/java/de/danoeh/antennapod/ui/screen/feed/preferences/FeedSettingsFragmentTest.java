package de.danoeh.antennapod.ui.screen.feed.preferences;

import android.view.View;
import android.widget.FrameLayout;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import de.danoeh.antennapod.R;
import de.danoeh.antennapod.model.feed.Feed;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class FeedSettingsFragmentTest {
    private static final String EXTRA_FEED_ID = "de.danoeh.antennapod.extra.feedId";

    @Test
    public void stackedSettingsFragmentsAttachPreferenceFragmentsToOwnChildManager() {
        try (ActivityController<FragmentActivity> controller = Robolectric.buildActivity(FragmentActivity.class)) {
            FragmentActivity activity = controller.create().get();
            activity.setTheme(R.style.Theme_AntennaPod_Light);
            FrameLayout container = new FrameLayout(activity);
            int containerId = View.generateViewId();
            container.setId(containerId);
            activity.setContentView(container);
            controller.start().resume().visible();

            Feed feedA = new Feed("https://example.com/a.xml", null, "Feed A");
            feedA.setId(1L);
            Feed feedB = new Feed("https://example.com/b.xml", null, "Feed B");
            feedB.setId(2L);

            FragmentManager fm = activity.getSupportFragmentManager();
            FeedSettingsFragment first = FeedSettingsFragment.newInstance(feedA);
            fm.beginTransaction()
                    .add(containerId, first, "first")
                    .commitNow();

            FeedSettingsFragment second = FeedSettingsFragment.newInstance(feedB);
            fm.beginTransaction()
                    .hide(first)
                    .add(containerId, second, "second")
                    .commitNow();

            Fragment firstChild = first.getChildFragmentManager().findFragmentByTag("settings_fragment");
            Fragment secondChild = second.getChildFragmentManager().findFragmentByTag("settings_fragment");

            assertTrue(firstChild instanceof FeedSettingsPreferenceFragment);
            assertTrue(secondChild instanceof FeedSettingsPreferenceFragment);
            assertNotNull(firstChild.getArguments());
            assertNotNull(secondChild.getArguments());
            assertEquals(1L, firstChild.getArguments().getLong(EXTRA_FEED_ID));
            assertEquals(2L, secondChild.getArguments().getLong(EXTRA_FEED_ID));
            assertNull(fm.findFragmentByTag("settings_fragment"));
        }
    }
}
