package de.danoeh.antennapod.ui.screen.feed;

import android.view.LayoutInflater;
import android.view.View;
import androidx.appcompat.app.AppCompatActivity;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import com.google.android.material.appbar.AppBarLayout;
import de.danoeh.antennapod.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class FeedItemListLayoutTest {
    private static final int WIDTH = 1080;
    private static final int HEIGHT = 2000;
    private static final int STATUS_BAR_HEIGHT = 120;

    @Test
    public void feedItemListFillsBottomWithoutGapWhenCollapsed() {
        verifyCollapsingHeaderLayout(R.layout.feed_item_list_fragment, R.id.swipeRefresh);
    }

    @Test
    public void feedInfoFillsBottomWithoutGapWhenCollapsed() {
        verifyCollapsingHeaderLayout(R.layout.feedinfo, R.id.scrollView);
    }

    private void verifyCollapsingHeaderLayout(int layoutResId, int scrollingChildId) {
        try (ActivityController<AppCompatActivity> controller = Robolectric.buildActivity(AppCompatActivity.class)) {
            AppCompatActivity activity = controller.create().get();
            activity.setTheme(R.style.Theme_AntennaPod_Light);
            View root = LayoutInflater.from(activity).inflate(layoutResId, null, false);
            activity.setContentView(root);
            controller.start().resume().visible();

            CoordinatorLayout coordinator = (CoordinatorLayout) root;
            AppBarLayout appBar = root.findViewById(R.id.appBar);
            View collapsingToolbar = root.findViewById(R.id.collapsing_toolbar);
            View imgvBackground = root.findViewById(R.id.imgvBackground);
            View toolbar = root.findViewById(R.id.toolbar);
            View headerContainer = root.findViewById(R.id.header);
            View scrollingChild = root.findViewById(scrollingChildId);

            assertTrue(appBar.getFitsSystemWindows());
            assertTrue(collapsingToolbar.getFitsSystemWindows());
            assertTrue(imgvBackground.getFitsSystemWindows());

            WindowInsetsCompat insets = new WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR_HEIGHT, 0, 0))
                    .build();
            ViewCompat.dispatchApplyWindowInsets(coordinator, insets);
            measureAndLayout(coordinator);

            assertEquals(0, appBar.getTop());
            assertEquals(STATUS_BAR_HEIGHT, toolbar.getTop());
            assertEquals(STATUS_BAR_HEIGHT, headerContainer.getTop());
            assertTrue(headerContainer.getPaddingTop() > 0);

            CoordinatorLayout.LayoutParams appBarParams = (CoordinatorLayout.LayoutParams) appBar.getLayoutParams();
            AppBarLayout.Behavior appBarBehavior = (AppBarLayout.Behavior) appBarParams.getBehavior();
            assertNotNull(appBarBehavior);
            appBarBehavior.setTopAndBottomOffset(-appBar.getTotalScrollRange());
            measureAndLayout(coordinator);

            CoordinatorLayout.LayoutParams childParams =
                    (CoordinatorLayout.LayoutParams) scrollingChild.getLayoutParams();
            assertNotNull(childParams.getBehavior());
            childParams.getBehavior().onDependentViewChanged(coordinator, scrollingChild, appBar);

            assertEquals(HEIGHT, scrollingChild.getBottom());
        }
    }

    private static void measureAndLayout(View root) {
        int widthSpec = View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY);
        int heightSpec = View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY);
        root.measure(widthSpec, heightSpec);
        root.layout(0, 0, WIDTH, HEIGHT);
    }
}
