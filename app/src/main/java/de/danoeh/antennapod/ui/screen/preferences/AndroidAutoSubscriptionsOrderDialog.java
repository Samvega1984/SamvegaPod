package de.danoeh.antennapod.ui.screen.preferences;

import android.content.Context;
import androidx.annotation.NonNull;
import de.danoeh.antennapod.R;
import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import de.danoeh.antennapod.ui.preferences.screen.ReorderDialog;
import de.danoeh.antennapod.ui.preferences.screen.ReorderDialogItem;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class AndroidAutoSubscriptionsOrderDialog extends ReorderDialog {
    private final List<Feed> feeds;
    private final Runnable onSettingsChanged;

    public AndroidAutoSubscriptionsOrderDialog(Context context, List<Feed> feeds, Runnable onSettingsChanged) {
        super(context);
        this.feeds = sortByCurrentOrder(feeds);
        this.onSettingsChanged = onSettingsChanged;
        dialogItems.clear();
        dialogItems.addAll(buildItems(this.feeds));
    }

    @Override
    protected int getTitle() {
        return R.string.pref_aa_custom_subscription_order_title;
    }

    @NonNull
    @Override
    protected List<ReorderDialogItem> getInitialItems() {
        return new ArrayList<>();
    }

    @Override
    protected void onReset() {
        UserPreferences.setAndroidAutoCustomSubscriptionOrder(Collections.emptyList());
        if (UserPreferences.AA_SUB_ORDER_CUSTOM.equals(UserPreferences.getAndroidAutoSubscriptionOrderMode())) {
            UserPreferences.setAndroidAutoSubscriptionOrderMode(UserPreferences.AA_SUB_ORDER_APP_DEFAULT);
        }
        if (onSettingsChanged != null) {
            onSettingsChanged.run();
        }
    }

    @Override
    protected void onConfirmed() {
        List<Long> orderedIds = new ArrayList<>();
        for (String tag : getTagsWithoutHeaders()) {
            orderedIds.add(Long.parseLong(tag));
        }
        UserPreferences.setAndroidAutoCustomSubscriptionOrder(orderedIds);
        UserPreferences.setAndroidAutoSubscriptionOrderMode(UserPreferences.AA_SUB_ORDER_CUSTOM);
        if (onSettingsChanged != null) {
            onSettingsChanged.run();
        }
    }

    private static List<Feed> sortByCurrentOrder(List<Feed> input) {
        List<Feed> sorted = new ArrayList<>();
        for (Feed feed : input) {
            if (feed.getState() == Feed.STATE_SUBSCRIBED) {
                sorted.add(feed);
            }
        }
        List<Long> customOrder = UserPreferences.getAndroidAutoCustomSubscriptionOrder();
        if (customOrder.isEmpty()) {
            customOrder = UserPreferences.getCustomSubscriptionOrder();
        }
        Map<Long, Integer> indexMap = new HashMap<>();
        for (int i = 0; i < customOrder.size(); i++) {
            indexMap.put(customOrder.get(i), i);
        }
        Collections.sort(sorted, (lhs, rhs) -> {
            Integer lhsIdx = indexMap.get(lhs.getId());
            Integer rhsIdx = indexMap.get(rhs.getId());
            int cmp = Integer.compare(
                    lhsIdx != null ? lhsIdx : Integer.MAX_VALUE,
                    rhsIdx != null ? rhsIdx : Integer.MAX_VALUE);
            if (cmp != 0) {
                return cmp;
            }
            String lhsTitle = lhs.getTitle() != null ? lhs.getTitle() : "";
            String rhsTitle = rhs.getTitle() != null ? rhs.getTitle() : "";
            return lhsTitle.compareToIgnoreCase(rhsTitle);
        });
        return sorted;
    }

    private static List<ReorderDialogItem> buildItems(List<Feed> orderedFeeds) {
        List<ReorderDialogItem> items = new ArrayList<>();
        for (Feed feed : orderedFeeds) {
            String title = feed.getTitle() != null ? feed.getTitle() : "";
            items.add(new ReorderDialogItem(ReorderDialogItem.ViewType.Section,
                    String.valueOf(feed.getId()), title));
        }
        return items;
    }
}
