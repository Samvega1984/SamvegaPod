package de.danoeh.antennapod.ui.screen.playback;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.snackbar.Snackbar;
import de.danoeh.antennapod.R;
import de.danoeh.antennapod.event.settings.SpeedPresetChangedEvent;
import de.danoeh.antennapod.event.settings.VolumeAdaptionChangedEvent;
import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.VolumeAdaptionSetting;
import de.danoeh.antennapod.storage.database.DBWriter;
import de.danoeh.antennapod.ui.common.ThemeUtils;
import de.danoeh.antennapod.event.playback.SpeedChangedEvent;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.model.feed.FeedPreferences;
import de.danoeh.antennapod.playback.service.PlaybackController;
import de.danoeh.antennapod.playback.service.internal.MediaLibrarySessionCallback;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.preferences.PlaybackPreferences;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import de.danoeh.antennapod.ui.episodes.PlaybackSpeedUtils;
import de.danoeh.antennapod.ui.common.ItemOffsetDecoration;
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.schedulers.Schedulers;
import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class VariableSpeedDialog extends BottomSheetDialogFragment {
    private static final String TAG = "VariableSpeedDialog";
    private SpeedSelectionAdapter adapter;
    private final List<Float> selectedSpeeds;
    private float pendingDeleteSpeed = -1;
    private PlaybackSpeedSeekBar speedSeekBar;
    private Chip addCurrentSpeedChip;
    private CheckBox skipSilenceCheckbox;
    private CheckBox voiceBoostCheckbox;
    private MaterialButtonToggleGroup scopeToggle;
    private View volumeBoostContainer;
    private ChipGroup volumeBoostChipGroup;
    @Nullable
    private Feed currentFeed;
    private boolean updatingUi = false;
    private Disposable disposable;

    public VariableSpeedDialog() {
        DecimalFormatSymbols format = new DecimalFormatSymbols(Locale.US);
        format.setDecimalSeparator('.');
        selectedSpeeds = new ArrayList<>(UserPreferences.getPlaybackSpeedArray());
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getDialog() instanceof BottomSheetDialog dialog) {
            dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        }
        EventBus.getDefault().register(this);
        loadMediaInfo();
    }

    @Override
    public void onStop() {
        super.onStop();
        EventBus.getDefault().unregister(this);
        if (disposable != null) {
            disposable.dispose();
        }
    }

    private void loadMediaInfo() {
        if (disposable != null) {
            disposable.dispose();
        }
        disposable = Maybe.fromCallable(
                        () -> DBReader.getFeedMedia(PlaybackPreferences.getCurrentlyPlayingFeedMediaId()))
                .subscribeOn(Schedulers.computation())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(media -> {
                    currentFeed = media.getItem() != null ? media.getItem().getFeed() : null;
                    boolean hasPodcastPrefs = currentFeed != null && currentFeed.getPreferences() != null;
                    updatingUi = true;
                    scopeToggle.setVisibility(hasPodcastPrefs ? View.VISIBLE : View.GONE);
                    if (hasPodcastPrefs) {
                        FeedPreferences prefs = currentFeed.getPreferences();
                        boolean hasCustomOverride = prefs.getFeedPlaybackSpeed() != FeedPreferences.SPEED_USE_GLOBAL
                                || prefs.getFeedSkipSilence() != FeedPreferences.SkipSilence.GLOBAL
                                || prefs.getVolumeAdaptionSetting() != VolumeAdaptionSetting.OFF;
                        scopeToggle.check(hasCustomOverride ? R.id.scope_podcast : R.id.scope_global);
                    } else {
                        scopeToggle.check(R.id.scope_global);
                    }
                    updatingUi = false;
                    refreshControlsForScope(media);
                }, error -> Log.e(TAG, Log.getStackTraceString(error)),
                        () -> {
                            currentFeed = null;
                            updatingUi = true;
                            scopeToggle.setVisibility(View.GONE);
                            scopeToggle.check(R.id.scope_global);
                            updatingUi = false;
                            refreshControlsForScope(null);
                        });

    }

    private boolean isPodcastScopeSelected() {
        return currentFeed != null
                && currentFeed.getPreferences() != null
                && scopeToggle.getVisibility() == View.VISIBLE
                && scopeToggle.getCheckedButtonId() == R.id.scope_podcast;
    }

    private void refreshControlsForScope(@Nullable FeedMedia media) {
        updatingUi = true;
        Feed feed = currentFeed;
        if (isPodcastScopeSelected() && feed != null && feed.getPreferences() != null) {
            FeedPreferences prefs = feed.getPreferences();
            float speed = prefs.getFeedPlaybackSpeed() != FeedPreferences.SPEED_USE_GLOBAL
                    ? prefs.getFeedPlaybackSpeed() : UserPreferences.getPlaybackSpeed();
            updateSpeed(new SpeedChangedEvent(speed));
            boolean skipSilence = prefs.getFeedSkipSilence() == FeedPreferences.SkipSilence.GLOBAL
                    ? UserPreferences.isSkipSilence()
                    : prefs.getFeedSkipSilence() == FeedPreferences.SkipSilence.AGGRESSIVE;
            updateSkipSilence(skipSilence);
            updateVolumeBoostChip(prefs.getVolumeAdaptionSetting());
        } else {
            updateSpeed(new SpeedChangedEvent(PlaybackSpeedUtils.getCurrentPlaybackSpeed(media)));
            updateSkipSilence(PlaybackSpeedUtils.getCurrentSkipSilencePreference(media)
                    == FeedPreferences.SkipSilence.AGGRESSIVE);
            updateVolumeBoostChip(UserPreferences.getGlobalVolumeAdaption());
        }
        voiceBoostCheckbox.setChecked(UserPreferences.isVoiceBoostEnabled());
        updatingUi = false;
    }

    private void updateVolumeBoostChip(VolumeAdaptionSetting setting) {
        int chipId = switch (setting) {
            case LIGHT_BOOST -> R.id.chip_boost_light;
            case MEDIUM_BOOST -> R.id.chip_boost_medium;
            case HEAVY_BOOST -> R.id.chip_boost_heavy;
            default -> R.id.chip_boost_off;
        };
        volumeBoostChipGroup.check(chipId);
    }

    private static VolumeAdaptionSetting chipIdToVolumeAdaption(int chipId) {
        if (chipId == R.id.chip_boost_light) {
            return VolumeAdaptionSetting.LIGHT_BOOST;
        } else if (chipId == R.id.chip_boost_medium) {
            return VolumeAdaptionSetting.MEDIUM_BOOST;
        } else if (chipId == R.id.chip_boost_heavy) {
            return VolumeAdaptionSetting.HEAVY_BOOST;
        }
        return VolumeAdaptionSetting.OFF;
    }

    private void applySpeedSelection(float speed) {
        Feed feed = currentFeed;
        if (isPodcastScopeSelected() && feed != null && feed.getPreferences() != null) {
            FeedPreferences prefs = feed.getPreferences();
            prefs.setFeedPlaybackSpeed(speed);
            DBWriter.setFeedPreferences(prefs);
            EventBus.getDefault().post(new SpeedPresetChangedEvent(
                    prefs.getFeedPlaybackSpeed(), feed.getId(), prefs.getFeedSkipSilence()));
        } else if (getContext() != null) {
            UserPreferences.setPlaybackSpeed(speed);
            PlaybackController.bindToMedia3Service(getContext(),
                    controller -> controller.setPlaybackSpeed(speed));
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void updateSpeed(SpeedChangedEvent event) {
        speedSeekBar.updateSpeed(event.getNewSpeed());
        addCurrentSpeedChip.setText(String.format(Locale.getDefault(), "%1$.2f", event.getNewSpeed()));
    }

    public void updateSkipSilence(boolean skipSilence) {
        skipSilenceCheckbox.setChecked(skipSilence);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View root = View.inflate(getContext(), R.layout.speed_select_dialog, null);
        scopeToggle = root.findViewById(R.id.speed_scope_toggle);
        scopeToggle.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked || updatingUi || currentFeed == null || currentFeed.getPreferences() == null) {
                return;
            }
            if (checkedId == R.id.scope_global) {
                FeedPreferences prefs = currentFeed.getPreferences();
                boolean speedOrSilenceChanged = prefs.getFeedPlaybackSpeed() != FeedPreferences.SPEED_USE_GLOBAL
                        || prefs.getFeedSkipSilence() != FeedPreferences.SkipSilence.GLOBAL;
                boolean volumeChanged = prefs.getVolumeAdaptionSetting() != VolumeAdaptionSetting.OFF;
                if (speedOrSilenceChanged || volumeChanged) {
                    prefs.setFeedPlaybackSpeed(FeedPreferences.SPEED_USE_GLOBAL);
                    prefs.setFeedSkipSilence(FeedPreferences.SkipSilence.GLOBAL);
                    prefs.setVolumeAdaptionSetting(VolumeAdaptionSetting.OFF);
                    DBWriter.setFeedPreferences(prefs);
                    if (speedOrSilenceChanged) {
                        EventBus.getDefault().post(new SpeedPresetChangedEvent(
                                prefs.getFeedPlaybackSpeed(), currentFeed.getId(), prefs.getFeedSkipSilence()));
                    }
                    if (volumeChanged) {
                        EventBus.getDefault().post(new VolumeAdaptionChangedEvent(
                                VolumeAdaptionSetting.OFF, currentFeed.getId()));
                    }
                }
                updatingUi = true;
                if (speedOrSilenceChanged) {
                    updateSpeed(new SpeedChangedEvent(UserPreferences.getPlaybackSpeed()));
                    updateSkipSilence(UserPreferences.isSkipSilence());
                }
                updateVolumeBoostChip(UserPreferences.getGlobalVolumeAdaption());
                updatingUi = false;
            } else if (checkedId == R.id.scope_podcast) {
                refreshControlsForScope(null);
            }
        });
        speedSeekBar = root.findViewById(R.id.speed_seek_bar);
        speedSeekBar.setProgressChangedListener(this::applySpeedSelection);
        RecyclerView selectedSpeedsGrid = root.findViewById(R.id.selected_speeds_grid);
        selectedSpeedsGrid.setLayoutManager(new GridLayoutManager(getContext(), 3));
        selectedSpeedsGrid.addItemDecoration(new ItemOffsetDecoration(getContext(), 4));
        adapter = new SpeedSelectionAdapter();
        adapter.setHasStableIds(true);
        selectedSpeedsGrid.setAdapter(adapter);

        addCurrentSpeedChip = root.findViewById(R.id.add_current_speed_chip);
        addCurrentSpeedChip.setCloseIconVisible(true);
        addCurrentSpeedChip.setCloseIconResource(R.drawable.ic_add);
        addCurrentSpeedChip.setOnCloseIconClickListener(v -> addCurrentSpeed());
        addCurrentSpeedChip.setCloseIconContentDescription(getString(R.string.add_preset));
        addCurrentSpeedChip.setOnClickListener(v -> addCurrentSpeed());

        volumeBoostContainer = root.findViewById(R.id.volume_boost_container);
        volumeBoostChipGroup = root.findViewById(R.id.volume_boost_chip_group);
        volumeBoostContainer.setVisibility(VolumeAdaptionSetting.isBoostSupported() ? View.VISIBLE : View.GONE);
        volumeBoostChipGroup.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (updatingUi || checkedIds.isEmpty()) {
                return;
            }
            VolumeAdaptionSetting setting = chipIdToVolumeAdaption(checkedIds.get(0));
            if (isPodcastScopeSelected()) {
                FeedPreferences prefs = currentFeed.getPreferences();
                prefs.setVolumeAdaptionSetting(setting);
                DBWriter.setFeedPreferences(prefs);
                EventBus.getDefault().post(new VolumeAdaptionChangedEvent(setting, currentFeed.getId()));
            } else if (getContext() != null) {
                UserPreferences.setGlobalVolumeAdaption(setting);
                PlaybackController.bindToMedia3Service(getContext(), mediaController ->
                        mediaController.sendCustomCommand(
                                MediaLibrarySessionCallback.SESSION_COMMAND_AUDIO_EFFECTS_CHANGED,
                                Bundle.EMPTY));
            }
        });

        voiceBoostCheckbox = root.findViewById(R.id.voiceBoost);
        voiceBoostCheckbox.setChecked(UserPreferences.isVoiceBoostEnabled());
        voiceBoostCheckbox.setOnClickListener(v -> {
            boolean isChecked = voiceBoostCheckbox.isChecked();
            UserPreferences.setVoiceBoostEnabled(isChecked);
            if (getContext() != null) {
                PlaybackController.bindToMedia3Service(getContext(), mediaController ->
                        mediaController.sendCustomCommand(
                                MediaLibrarySessionCallback.SESSION_COMMAND_AUDIO_EFFECTS_CHANGED,
                                Bundle.EMPTY));
            }
        });

        skipSilenceCheckbox = root.findViewById(R.id.skipSilence);
        skipSilenceCheckbox.setChecked(UserPreferences.isSkipSilence());
        skipSilenceCheckbox.setOnClickListener(v -> {
            boolean isChecked = skipSilenceCheckbox.isChecked();
            if (isPodcastScopeSelected()) {
                FeedPreferences prefs = currentFeed.getPreferences();
                prefs.setFeedSkipSilence(isChecked
                        ? FeedPreferences.SkipSilence.AGGRESSIVE : FeedPreferences.SkipSilence.OFF);
                DBWriter.setFeedPreferences(prefs);
                EventBus.getDefault().post(new SpeedPresetChangedEvent(
                        prefs.getFeedPlaybackSpeed(), currentFeed.getId(), prefs.getFeedSkipSilence()));
            } else if (getContext() != null) {
                UserPreferences.setSkipSilence(isChecked);
                PlaybackController.bindToMedia3Service(getContext(), mediaController ->
                        mediaController.sendCustomCommand(MediaLibrarySessionCallback.SESSION_COMMAND_SKIP_SILENCE,
                                MediaLibrarySessionCallback.createBundle(isChecked)));
            }
        });
        return root;
    }

    private void addCurrentSpeed() {
        float newSpeed = speedSeekBar.getCurrentSpeed();
        if (selectedSpeeds.contains(newSpeed)) {
            Snackbar.make(addCurrentSpeedChip,
                    getString(R.string.preset_already_exists, newSpeed), Snackbar.LENGTH_LONG).show();
        } else {
            selectedSpeeds.add(newSpeed);
            Collections.sort(selectedSpeeds);
            UserPreferences.setPlaybackSpeedArray(selectedSpeeds);
            adapter.notifyDataSetChanged();
        }
    }

    public class SpeedSelectionAdapter extends RecyclerView.Adapter<SpeedSelectionAdapter.ViewHolder> {

        @Override
        @NonNull
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            Chip chip = new Chip(parent.getContext());
            chip.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            chip.setChipStrokeWidth(0);
            return new ViewHolder(chip);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            float speed = selectedSpeeds.get(position);

            holder.chip.setText(String.format(Locale.getDefault(), "%1$.2f", speed));
            if (pendingDeleteSpeed == speed) {
                holder.chip.setChipBackgroundColor(ColorStateList.valueOf(
                        ThemeUtils.getColorFromAttr(holder.chip.getContext(), R.attr.colorErrorContainer)));
                int onError = ThemeUtils.getColorFromAttr(holder.chip.getContext(), R.attr.colorOnErrorContainer);
                holder.chip.setTextColor(onError);
                holder.chip.setChipIconResource(R.drawable.ic_delete);
                holder.chip.setChipIconTint(ColorStateList.valueOf(onError));
            } else {
                holder.chip.setChipBackgroundColor(ColorStateList.valueOf(
                        ThemeUtils.getColorFromAttr(holder.chip.getContext(), R.attr.colorSecondaryContainer)));
                holder.chip.setChipIcon(null);
                holder.chip.setTextColor(ThemeUtils.getColorFromAttr(
                        holder.chip.getContext(), R.attr.colorOnSecondaryContainer));
            }
            holder.chip.setOnLongClickListener(v -> {
                if (pendingDeleteSpeed == speed) {
                    pendingDeleteSpeed = -1;
                } else {
                    pendingDeleteSpeed = speed;
                }
                notifyDataSetChanged();
                return true;
            });
            holder.chip.setOnClickListener(v -> {
                if (pendingDeleteSpeed == speed) {
                    selectedSpeeds.remove(speed);
                    UserPreferences.setPlaybackSpeedArray(selectedSpeeds);
                    pendingDeleteSpeed = -1;
                    notifyDataSetChanged();
                    return;
                }
                applySpeedSelection(speed);
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    if (isAdded()) {
                        dismissAllowingStateLoss();
                    }
                }, 200);
            });
        }

        @Override
        public int getItemCount() {
            return selectedSpeeds.size();
        }

        @Override
        public long getItemId(int position) {
            return selectedSpeeds.get(position).hashCode();
        }

        public class ViewHolder extends RecyclerView.ViewHolder {
            Chip chip;

            ViewHolder(Chip itemView) {
                super(itemView);
                chip = itemView;
            }
        }
    }
}
