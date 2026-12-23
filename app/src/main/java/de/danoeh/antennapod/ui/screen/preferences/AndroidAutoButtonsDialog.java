package de.danoeh.antennapod.ui.screen.preferences;

import android.content.Context;
import android.text.TextUtils;
import androidx.annotation.NonNull;
import de.danoeh.antennapod.R;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import de.danoeh.antennapod.ui.preferences.screen.ReorderDialog;
import de.danoeh.antennapod.ui.preferences.screen.ReorderDialogItem;

import java.util.ArrayList;
import java.util.List;

public class AndroidAutoButtonsDialog extends ReorderDialog {
    private static final String TAG_SHOWN = "shown";
    private static final String TAG_HIDDEN = "hidden";
    private final Runnable onSettingsChanged;

    public AndroidAutoButtonsDialog(Context context, Runnable onSettingsChanged) {
        super(context);
        this.onSettingsChanged = onSettingsChanged;
    }

    @Override
    protected int getTitle() {
        return R.string.pref_aa_buttons_title;
    }

    @NonNull
    @Override
    protected List<ReorderDialogItem> getInitialItems() {
        List<ReorderDialogItem> items = new ArrayList<>();
        items.add(new ReorderDialogItem(ReorderDialogItem.ViewType.Header,
                TAG_SHOWN, context.getString(R.string.section_shown)));
        for (String button : UserPreferences.getAndroidAutoNowPlayingButtons()) {
            items.add(new ReorderDialogItem(ReorderDialogItem.ViewType.Section,
                    button, getButtonLabel(context, button)));
        }
        items.add(new ReorderDialogItem(ReorderDialogItem.ViewType.Header,
                TAG_HIDDEN, context.getString(R.string.section_hidden)));
        for (String button : UserPreferences.getAndroidAutoHiddenNowPlayingButtons()) {
            items.add(new ReorderDialogItem(ReorderDialogItem.ViewType.Section,
                    button, getButtonLabel(context, button)));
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
        UserPreferences.resetAndroidAutoNowPlayingButtons();
        if (onSettingsChanged != null) {
            onSettingsChanged.run();
        }
    }

    @Override
    protected void onConfirmed() {
        List<String> hidden = getTagsAfterHeader(TAG_HIDDEN);
        List<String> visible = new ArrayList<>(getTagsWithoutHeaders());
        visible.removeAll(hidden);
        UserPreferences.setAndroidAutoNowPlayingButtons(visible);
        if (onSettingsChanged != null) {
            onSettingsChanged.run();
        }
    }

    static String getButtonLabel(Context context, String button) {
        switch (button) {
            case UserPreferences.AA_BUTTON_PLAYBACK_SPEED:
                return context.getString(R.string.playback_speed);
            case UserPreferences.AA_BUTTON_FAVORITE:
                return context.getString(R.string.aa_favorite_add);
            case UserPreferences.AA_BUTTON_PREVIOUS_CHAPTER:
                return context.getString(R.string.aa_previous_chapter);
            case UserPreferences.AA_BUTTON_NEXT_CHAPTER:
                return context.getString(R.string.next_chapter);
            case UserPreferences.AA_BUTTON_VOICE_BOOST:
                return context.getString(R.string.pref_voice_boost_title);
            case UserPreferences.AA_BUTTON_SKIP_EPISODE:
                return context.getString(R.string.skip_episode_label);
            case UserPreferences.AA_BUTTON_SLEEP_TIMER:
                return context.getString(R.string.sleep_timer_label);
            default:
                return button;
        }
    }

    static String getButtonsSummary(Context context) {
        List<String> labels = new ArrayList<>();
        for (String button : UserPreferences.getAndroidAutoNowPlayingButtons()) {
            labels.add(getButtonLabel(context, button));
        }
        return TextUtils.join(" • ", labels);
    }
}
