package de.danoeh.antennapod.ui.screen.preferences;

import android.content.Context;
import android.text.TextUtils;
import android.widget.Toast;
import androidx.annotation.NonNull;
import de.danoeh.antennapod.R;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import de.danoeh.antennapod.ui.preferences.screen.ReorderDialog;
import de.danoeh.antennapod.ui.preferences.screen.ReorderDialogItem;

import java.util.ArrayList;
import java.util.List;

public class AndroidAutoTabsDialog extends ReorderDialog {
    private static final String TAG_SHOWN = "shown";
    private static final String TAG_HIDDEN = "hidden";
    private final Runnable onSettingsChanged;

    public AndroidAutoTabsDialog(Context context, Runnable onSettingsChanged) {
        super(context);
        this.onSettingsChanged = onSettingsChanged;
    }

    @Override
    protected int getTitle() {
        return R.string.pref_aa_tabs_title;
    }

    @NonNull
    @Override
    protected List<ReorderDialogItem> getInitialItems() {
        List<ReorderDialogItem> items = new ArrayList<>();
        items.add(new ReorderDialogItem(ReorderDialogItem.ViewType.Header,
                TAG_SHOWN, context.getString(R.string.section_shown)));
        for (String tab : UserPreferences.getAndroidAutoVisibleTabs()) {
            items.add(new ReorderDialogItem(ReorderDialogItem.ViewType.Section,
                    tab, getTabLabel(context, tab)));
        }
        items.add(new ReorderDialogItem(ReorderDialogItem.ViewType.Header,
                TAG_HIDDEN, context.getString(R.string.section_hidden)));
        for (String tab : UserPreferences.getAndroidAutoHiddenTabs()) {
            items.add(new ReorderDialogItem(ReorderDialogItem.ViewType.Section,
                    tab, getTabLabel(context, tab)));
        }
        return items;
    }

    @Override
    protected boolean onItemMove(int fromPosition, int toPosition) {
        if (toPosition == 0 || fromPosition == 0) {
            return false;
        }
        return super.onItemMove(fromPosition, toPosition);
    }

    @Override
    protected void onReset() {
        UserPreferences.resetAndroidAutoTabOrder();
        if (onSettingsChanged != null) {
            onSettingsChanged.run();
        }
    }

    @Override
    protected void onConfirmed() {
        List<String> hiddenTabs = getTagsAfterHeader(TAG_HIDDEN);
        List<String> allTabs = getTagsWithoutHeaders();
        List<String> visibleTabs = new ArrayList<>(allTabs);
        visibleTabs.removeAll(hiddenTabs);
        UserPreferences.setAndroidAutoTabOrder(hiddenTabs, allTabs);
        if (visibleTabs.size() > 4) {
            Toast.makeText(context, R.string.pref_aa_tabs_limit_hint, Toast.LENGTH_LONG).show();
        }
        if (onSettingsChanged != null) {
            onSettingsChanged.run();
        }
    }

    static String getTabLabel(Context context, String tab) {
        switch (tab) {
            case UserPreferences.AA_TAB_HOME:
                return context.getString(R.string.aa_home_label);
            case UserPreferences.AA_TAB_SUBSCRIPTIONS:
                return context.getString(R.string.subscriptions_label);
            case UserPreferences.AA_TAB_QUEUE:
                return context.getString(R.string.queue_label);
            case UserPreferences.AA_TAB_DOWNLOADS:
                return context.getString(R.string.downloads_label);
            case UserPreferences.AA_TAB_EPISODES:
                return context.getString(R.string.episodes_label);
            case UserPreferences.AA_TAB_INBOX:
                return context.getString(R.string.inbox_label);
            case UserPreferences.AA_TAB_FAVORITES:
                return context.getString(R.string.aa_favorites_label);
            case UserPreferences.AA_TAB_CONTINUE_LISTENING:
                return context.getString(R.string.current_playing_episode);
            default:
                return tab;
        }
    }

    static String getTabsSummary(Context context) {
        List<String> labels = new ArrayList<>();
        for (String tab : UserPreferences.getAndroidAutoVisibleTabs()) {
            labels.add(getTabLabel(context, tab));
        }
        return TextUtils.join(" • ", labels);
    }
}
