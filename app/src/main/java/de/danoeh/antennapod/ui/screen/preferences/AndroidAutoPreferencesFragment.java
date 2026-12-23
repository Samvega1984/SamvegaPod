package de.danoeh.antennapod.ui.screen.preferences;

import android.os.Bundle;
import android.util.Log;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import de.danoeh.antennapod.R;
import de.danoeh.antennapod.event.settings.AndroidAutoSettingsChangedEvent;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import de.danoeh.antennapod.ui.preferences.screen.AnimatedPreferenceFragment;
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.schedulers.Schedulers;
import org.greenrobot.eventbus.EventBus;

import java.util.List;

public class AndroidAutoPreferencesFragment extends AnimatedPreferenceFragment {
    private static final String TAG = "AndroidAutoPrefsFrag";
    private static final String PREF_AA_TABS = "prefAndroidAutoTabs";
    private Disposable feedsDisposable;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        addPreferencesFromResource(R.xml.preferences_android_auto);
        setupPreferences();
        updateSummaries();
    }

    @Override
    public void onStart() {
        super.onStart();
        ((PreferenceActivity) getActivity()).getSupportActionBar().setTitle(R.string.android_auto_pref);
    }

    @Override
    public void onDestroy() {
        if (feedsDisposable != null) {
            feedsDisposable.dispose();
            feedsDisposable = null;
        }
        super.onDestroy();
    }

    private void setupPreferences() {
        Preference tabsPref = findPreference(PREF_AA_TABS);
        tabsPref.setOnPreferenceClickListener(preference -> {
            new AndroidAutoTabsDialog(requireContext(), this::notifyChanged).show();
            return true;
        });

        Preference buttonsPref = findPreference(UserPreferences.PREF_AA_NOW_PLAYING_BUTTONS);
        buttonsPref.setOnPreferenceClickListener(preference -> {
            new AndroidAutoButtonsDialog(requireContext(), this::notifyChanged).show();
            return true;
        });

        Preference customOrderPref = findPreference(UserPreferences.PREF_AA_CUSTOM_SUBSCRIPTION_ORDER);
        customOrderPref.setOnPreferenceClickListener(preference -> {
            if (feedsDisposable != null) {
                feedsDisposable.dispose();
            }
            feedsDisposable = Single.fromCallable(DBReader::getFeedList)
                    .subscribeOn(Schedulers.io())
                    .observeOn(AndroidSchedulers.mainThread())
                    .subscribe(feeds -> {
                        if (isAdded()) {
                            new AndroidAutoSubscriptionsOrderDialog(
                                    requireContext(), feeds, this::notifyChanged).show();
                        }
                    }, error -> Log.e(TAG, Log.getStackTraceString(error)));
            return true;
        });

        Preference orderModePref = findPreference(UserPreferences.PREF_AA_SUBSCRIPTION_ORDER_MODE);
        orderModePref.setOnPreferenceChangeListener((preference, newValue) -> {
            if (newValue instanceof String) {
                UserPreferences.setAndroidAutoSubscriptionOrderMode((String) newValue);
                EventBus.getDefault().post(new AndroidAutoSettingsChangedEvent());
            }
            return true;
        });

        Preference.OnPreferenceChangeListener notifyListener = (preference, newValue) -> {
            EventBus.getDefault().post(new AndroidAutoSettingsChangedEvent());
            return true;
        };
        findPreference(UserPreferences.PREF_AA_SUBSCRIPTIONS_GRID).setOnPreferenceChangeListener(notifyListener);
        findPreference(UserPreferences.PREF_AA_HIDE_PLAYED_EPISODES).setOnPreferenceChangeListener(notifyListener);
        findPreference(UserPreferences.PREF_AA_ALLOW_MOBILE_STREAMING).setOnPreferenceChangeListener(notifyListener);
        findPreference(UserPreferences.PREF_AA_CAR_VOICE_BOOST).setOnPreferenceChangeListener(notifyListener);
        findPreference(UserPreferences.PREF_AA_CAR_VOLUME_ADAPTION).setOnPreferenceChangeListener(notifyListener);
        findPreference(UserPreferences.PREF_AA_AUTO_REFRESH_ON_CONNECT).setOnPreferenceChangeListener(notifyListener);
    }

    private void notifyChanged() {
        updateSummaries();
        EventBus.getDefault().post(new AndroidAutoSettingsChangedEvent());
    }

    private void updateSummaries() {
        Preference tabsPref = findPreference(PREF_AA_TABS);
        tabsPref.setSummary(AndroidAutoTabsDialog.getTabsSummary(requireContext()));

        Preference buttonsPref = findPreference(UserPreferences.PREF_AA_NOW_PLAYING_BUTTONS);
        buttonsPref.setSummary(AndroidAutoButtonsDialog.getButtonsSummary(requireContext()));

        ListPreference orderModePref = findPreference(UserPreferences.PREF_AA_SUBSCRIPTION_ORDER_MODE);
        orderModePref.setValue(UserPreferences.getAndroidAutoSubscriptionOrderMode());

        Preference customOrderPref = findPreference(UserPreferences.PREF_AA_CUSTOM_SUBSCRIPTION_ORDER);
        List<Long> customIds = UserPreferences.getAndroidAutoCustomSubscriptionOrder();
        if (customIds.isEmpty()) {
            customOrderPref.setSummary(R.string.pref_aa_custom_subscription_order_sum);
        } else {
            customOrderPref.setSummary(getString(R.string.pref_aa_custom_subscription_order_count, customIds.size()));
        }
    }
}
