package de.danoeh.antennapod.ui.screen;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import de.danoeh.antennapod.R;
import de.danoeh.antennapod.ui.screen.subscriptions.SingleChoiceBottomSheet;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class ModernTouchscreenLayoutsTest {
    @Test
    public void floatingMiniPlayerLayoutInflatesWithExpectedControls() {
        withThemedActivity(activity -> {
            View root = LayoutInflater.from(activity).inflate(R.layout.external_player_fragment, null, false);
            assertTrue(root.findViewById(R.id.miniPlayerCard) instanceof MaterialCardView);
            assertNotNull(root.findViewById(R.id.imgvCover));
            assertNotNull(root.findViewById(R.id.txtvTitle));
            assertNotNull(root.findViewById(R.id.txtvAuthor));
            assertNotNull(root.findViewById(R.id.butFastForward));
            assertNotNull(root.findViewById(R.id.butPlay));
            assertNotNull(root.findViewById(R.id.episodeProgress));
            int expectedHeight = activity.getResources().getDimensionPixelSize(R.dimen.external_player_height);
            int minExpectedPx = Math.round(72f * activity.getResources().getDisplayMetrics().density);
            assertTrue(expectedHeight >= minExpectedPx);
        });
    }

    @Test
    public void fullAudioPlayerLayoutKeepsRelativeContentAndAddsQuickActions() {
        withThemedActivity(activity -> {
            View root = LayoutInflater.from(activity).inflate(R.layout.audioplayer_fragment, null, false);
            assertTrue(root.findViewById(R.id.playerContent) instanceof RelativeLayout);
            assertNotNull(root.findViewById(R.id.sheetDragHandle));
            assertTrue(root.findViewById(R.id.playerPageToggle) instanceof MaterialButtonToggleGroup);
            assertNotNull(root.findViewById(R.id.tabCover));
            assertNotNull(root.findViewById(R.id.tabNotes));
            assertNotNull(root.findViewById(R.id.butPlay));
            assertNotNull(root.findViewById(R.id.actionChapters));
            assertNotNull(root.findViewById(R.id.actionSleepTimer));
            assertNotNull(root.findViewById(R.id.actionTranscript));
            assertNotNull(root.findViewById(R.id.actionShare));
        });
    }

    @Test
    public void episodeListItemHasWiderDragHandle() {
        withThemedActivity(activity -> {
            View root = LayoutInflater.from(activity).inflate(R.layout.feeditemlist_item, null, false);
            View dragHandle = root.findViewById(R.id.drag_handle);
            assertNotNull(dragHandle);
            int minWidthPx = Math.round(32f * activity.getResources().getDisplayMetrics().density);
            assertTrue(dragHandle.getLayoutParams().width >= minWidthPx);
        });
    }

    @Test
    public void subscriptionsLayoutsExposeQuickChipsCardsAndBadges() {
        withThemedActivity(activity -> {
            View fragmentRoot = LayoutInflater.from(activity).inflate(R.layout.fragment_subscriptions, null, false);
            assertNotNull(fragmentRoot.findViewById(R.id.quickControlsScroll));
            assertNotNull(fragmentRoot.findViewById(R.id.subscriptionsQuickControls));
            assertTrue(fragmentRoot.findViewById(R.id.chipSort) instanceof Chip);
            assertTrue(fragmentRoot.findViewById(R.id.chipFilter) instanceof Chip);
            assertTrue(fragmentRoot.findViewById(R.id.chipLayoutToggle) instanceof Chip);
            assertTrue(fragmentRoot.findViewById(R.id.chipCounter) instanceof Chip);
            View grid = fragmentRoot.findViewById(R.id.subscriptions_grid);
            int minBottomPaddingPx = Math.round(96f * activity.getResources().getDisplayMetrics().density);
            assertTrue(grid.getPaddingBottom() >= minBottomPaddingPx);

            View gridItem = LayoutInflater.from(activity).inflate(R.layout.subscription_grid_item, null, false);
            View outer = gridItem.findViewById(R.id.outerContainer);
            assertTrue(outer instanceof MaterialCardView);
            float expectedRadius = 16f * activity.getResources().getDisplayMetrics().density;
            assertEquals(expectedRadius, ((MaterialCardView) outer).getRadius(), 1f);

            View listItem = LayoutInflater.from(activity).inflate(R.layout.subscription_list_item, null, false);
            TextView pill = listItem.findViewById(R.id.countViewPill);
            assertNotNull(pill);
            assertNotNull(pill.getBackground());
        });
    }

    @Test
    public void singleChoiceBottomSheetInvokesCallbackAndDismisses() {
        withThemedActivity(activity -> {
            String[] items = {"Alphabetical", "Most recent", "Custom order"};
            AtomicInteger selected = new AtomicInteger(-1);
            BottomSheetDialog dialog = SingleChoiceBottomSheet.show(
                    activity, "Sort", items, 1, selected::set);

            assertTrue(dialog.isShowing());
            TextView title = dialog.findViewById(R.id.sheetTitle);
            assertNotNull(title);
            assertEquals("Sort", title.getText().toString());
            LinearLayout container = dialog.findViewById(R.id.sheetItemsContainer);
            assertNotNull(container);
            assertEquals(3, container.getChildCount());
            assertEquals(View.VISIBLE, container.getChildAt(1).findViewById(R.id.itemCheck).getVisibility());
            assertEquals(View.INVISIBLE, container.getChildAt(0).findViewById(R.id.itemCheck).getVisibility());

            container.getChildAt(2).performClick();
            assertEquals(2, selected.get());
            assertFalse(dialog.isShowing());
        });
    }

    private interface ActivityConsumer {
        void accept(AppCompatActivity activity);
    }

    private void withThemedActivity(ActivityConsumer consumer) {
        try (ActivityController<AppCompatActivity> controller = Robolectric.buildActivity(AppCompatActivity.class)) {
            AppCompatActivity activity = controller.create().get();
            activity.setTheme(R.style.Theme_AntennaPod_Light);
            consumer.accept(activity);
        }
    }
}
