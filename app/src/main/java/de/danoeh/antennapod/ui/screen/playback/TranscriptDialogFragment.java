package de.danoeh.antennapod.ui.screen.playback;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.DialogFragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.LinearSmoothScroller;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import de.danoeh.antennapod.R;
import de.danoeh.antennapod.databinding.TranscriptDialogBinding;
import de.danoeh.antennapod.event.MessageEvent;
import de.danoeh.antennapod.event.PlayerStatusEvent;
import de.danoeh.antennapod.event.playback.PlaybackPositionEvent;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.model.feed.Transcript;
import de.danoeh.antennapod.model.feed.TranscriptSegment;
import de.danoeh.antennapod.playback.service.PlaybackController;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.preferences.PlaybackPreferences;
import de.danoeh.antennapod.ui.transcript.TranscriptUtils;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.schedulers.Schedulers;
import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.util.Collections;
import java.util.List;

public class TranscriptDialogFragment extends DialogFragment
        implements TranscriptAdapter.SegmentClickListener {
    public static final String TAG = "TranscriptFragment";
    private TranscriptDialogBinding viewBinding;
    private Disposable disposable;
    private Transcript transcript;
    private TranscriptAdapter adapter = null;
    private boolean doInitialScroll = true;
    private LinearLayoutManager layoutManager;
    private long loadedMediaId = -1;
    private List<Integer> matchingIndices = Collections.emptyList();
    private int currentMatchPointer = -1;

    @Override
    public void onResume() {
        if (getDialog() != null && getDialog().getWindow() != null) {
            ViewGroup.LayoutParams params = getDialog().getWindow().getAttributes();
            params.width = WindowManager.LayoutParams.MATCH_PARENT;
            getDialog().getWindow().setAttributes((WindowManager.LayoutParams) params);
        }
        super.onResume();
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        viewBinding = TranscriptDialogBinding.inflate(getLayoutInflater());
        layoutManager = new LinearLayoutManager(getContext());
        viewBinding.transcriptList.setLayoutManager(layoutManager);

        adapter = new TranscriptAdapter(getContext(), this);
        viewBinding.transcriptList.setAdapter(adapter);
        viewBinding.transcriptList.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                super.onScrollStateChanged(recyclerView, newState);
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    viewBinding.followAudioCheckbox.setChecked(false);
                }
            }
        });

        viewBinding.toolbar.inflateMenu(R.menu.transcript);
        viewBinding.toolbar.setOnMenuItemClickListener(this::onMenuItemClick);
        setupSearchBar();

        viewBinding.followAudioCheckbox.setChecked(true);
        viewBinding.progLoading.setVisibility(View.VISIBLE);
        doInitialScroll = true;

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setView(viewBinding.getRoot())
                .setNegativeButton(R.string.close_label, null)
                .create();
        setMultiselectMode(false);
        return dialog;
    }

    private void setMultiselectMode(boolean multiselectMode) {
        adapter.setMultiselectMode(multiselectMode);
        viewBinding.toolbar.getMenu().findItem(R.id.action_copy).setVisible(multiselectMode);
        viewBinding.toolbar.getMenu().findItem(R.id.action_cancel_copy).setVisible(multiselectMode);
        viewBinding.toolbar.getMenu().findItem(R.id.action_select_all).setVisible(multiselectMode);
        viewBinding.toolbar.getMenu().findItem(R.id.action_refresh).setVisible(!multiselectMode);
        viewBinding.toolbar.getMenu().findItem(R.id.action_search).setVisible(!multiselectMode);
        viewBinding.followAudioCheckbox.setChecked(!multiselectMode);
    }

    private void setupSearchBar() {
        viewBinding.searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateSearchMatches(s != null ? s.toString() : "", true);
            }
        });
        viewBinding.searchPrevButton.setOnClickListener(v -> navigateSearchMatch(-1));
        viewBinding.searchNextButton.setOnClickListener(v -> navigateSearchMatch(1));
        viewBinding.searchClearButton.setOnClickListener(v -> {
            viewBinding.searchInput.setText("");
            viewBinding.searchBar.setVisibility(View.GONE);
        });
        updateSearchCountUi();
    }

    private void toggleSearchBar() {
        if (viewBinding.searchBar.getVisibility() == View.VISIBLE) {
            viewBinding.searchInput.setText("");
            viewBinding.searchBar.setVisibility(View.GONE);
        } else {
            viewBinding.searchBar.setVisibility(View.VISIBLE);
            viewBinding.searchInput.requestFocus();
            updateSearchCountUi();
        }
    }

    private void updateSearchMatches(String query, boolean jumpToFirst) {
        matchingIndices = TranscriptAdapter.findMatchingSegmentIndices(transcript, query);
        if (matchingIndices.isEmpty()) {
            currentMatchPointer = -1;
            adapter.setSearchQuery(query, -1);
        } else {
            if (jumpToFirst || currentMatchPointer < 0 || currentMatchPointer >= matchingIndices.size()) {
                currentMatchPointer = 0;
            }
            int segmentIndex = matchingIndices.get(currentMatchPointer);
            adapter.setSearchQuery(query, segmentIndex);
            viewBinding.followAudioCheckbox.setChecked(false);
            layoutManager.scrollToPositionWithOffset(segmentIndex, 0);
        }
        updateSearchCountUi();
    }

    private void navigateSearchMatch(int delta) {
        if (matchingIndices.isEmpty()) {
            return;
        }
        currentMatchPointer = (currentMatchPointer + delta + matchingIndices.size()) % matchingIndices.size();
        int segmentIndex = matchingIndices.get(currentMatchPointer);
        String query = viewBinding.searchInput.getText() != null ? viewBinding.searchInput.getText().toString() : "";
        adapter.setSearchQuery(query, segmentIndex);
        viewBinding.followAudioCheckbox.setChecked(false);
        layoutManager.scrollToPositionWithOffset(segmentIndex, 0);
        updateSearchCountUi();
    }

    private void updateSearchCountUi() {
        boolean hasMatches = !matchingIndices.isEmpty();
        int displayIndex = hasMatches ? (currentMatchPointer + 1) : 0;
        viewBinding.searchMatchCount.setText(displayIndex + " / " + matchingIndices.size());
        viewBinding.searchPrevButton.setEnabled(hasMatches);
        viewBinding.searchNextButton.setEnabled(hasMatches);
    }

    private void copySelectedText() {
        String selectedText = adapter.getSelectedText();
        ClipboardManager clipboardManager = ContextCompat.getSystemService(requireContext(), ClipboardManager.class);
        if (clipboardManager != null) {
            clipboardManager.setPrimaryClip(ClipData.newPlainText(getString(R.string.transcript), selectedText));
        }
        if (Build.VERSION.SDK_INT <= 32) {
            EventBus.getDefault().post(new MessageEvent(getString(R.string.copied_to_clipboard)));
        }
    }

    @Override
    public void onTranscriptClicked(int pos, TranscriptSegment segment) {
        if (adapter.isMultiselectMode()) {
            adapter.toggleSelection(pos);
        } else {
            long startTime = segment.getStartTime();
            long endTime = segment.getEndTime();

            scrollToPosition(pos);
            PlaybackController.bindToMedia3Service(getActivity(), controller -> {
                if (!(controller.getCurrentPosition() >= startTime
                        && controller.getCurrentPosition() <= endTime)) {
                    controller.seekTo(startTime);
                } else if (controller.isPlaying()) {
                    controller.pause();
                } else {
                    controller.play();
                }
            });
            adapter.notifyItemChanged(pos);
            viewBinding.followAudioCheckbox.setChecked(true);
        }
    }

    @Override
    public void onTranscriptLongClicked(int position, TranscriptSegment seg) {
        if (!adapter.isMultiselectMode()) {
            setMultiselectMode(true);
            adapter.toggleSelection(position);
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        EventBus.getDefault().register(this);
        loadMediaInfo(false);
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onPlayerStatusEvent(PlayerStatusEvent event) {
        if (PlaybackPreferences.getCurrentlyPlayingFeedMediaId() != loadedMediaId) {
            loadMediaInfo(false);
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onEventMainThread(PlaybackPositionEvent event) {
        if (transcript == null) {
            return;
        }
        int pos = transcript.findSegmentIndexBefore(event.getPosition());
        scrollToPosition(pos);
    }

    private void loadMediaInfo(boolean forceRefresh) {
        if (forceRefresh) {
            loadedMediaId = -1;
        }
        if (disposable != null) {
            disposable.dispose();
        }
        disposable = Maybe.<FeedMedia>create(emitter -> {
            FeedMedia loadedMedia = DBReader.getFeedMedia(PlaybackPreferences.getCurrentlyPlayingFeedMediaId());
            if (loadedMedia != null) {
                Transcript loadedTranscript = TranscriptUtils.loadTranscript(loadedMedia, forceRefresh);
                loadedMedia.setTranscript(loadedTranscript);
                emitter.onSuccess(loadedMedia);
            } else {
                emitter.onComplete();
            }
        })
        .subscribeOn(Schedulers.computation())
        .observeOn(AndroidSchedulers.mainThread())
        .subscribe(this::onMediaChanged,
                error -> Log.e(TAG, Log.getStackTraceString(error)));
    }

    private void onMediaChanged(FeedMedia media) {
        if (media == null) {
            return;
        }
        this.transcript = media.getTranscript();
        this.doInitialScroll = true;
        loadedMediaId = media.getId();

        if (!media.hasTranscript()) {
            if (getContext() != null) {
                Toast.makeText(getContext(), R.string.no_transcript_label, Toast.LENGTH_LONG).show();
            }
            dismissAllowingStateLoss();
            return;
        }

        viewBinding.progLoading.setVisibility(View.GONE);
        adapter.setMedia(media);
        if (viewBinding.searchBar.getVisibility() == View.VISIBLE && viewBinding.searchInput.getText() != null) {
            updateSearchMatches(viewBinding.searchInput.getText().toString(), false);
        }
    }

    public void scrollToPosition(int pos) {
        if (pos < 0 || getContext() == null) {
            return;
        }
        if (!viewBinding.followAudioCheckbox.isChecked() && !doInitialScroll) {
            return;
        }
        doInitialScroll = false;

        int targetPos = Math.max(0, pos - 1);
        boolean quickScroll = Math.abs(layoutManager.findFirstVisibleItemPosition() - pos) > 5;
        if (layoutManager.findFirstVisibleItemPosition() < targetPos
                && !viewBinding.transcriptList.canScrollVertically(1)) {
            return;
        }
        if (quickScroll) {
            viewBinding.transcriptList.scrollToPosition(targetPos);
            // Additionally, smooth scroll, so that currently active segment is on top of screen
        }
        LinearSmoothScroller smoothScroller = new LinearSmoothScroller(getContext()) {
            @Override
            protected int getVerticalSnapPreference() {
                return LinearSmoothScroller.SNAP_TO_START;
            }

            protected float calculateSpeedPerPixel(DisplayMetrics displayMetrics) {
                return (quickScroll ? 200 : 1000) / (float) displayMetrics.densityDpi;
            }
        };
        smoothScroller.setTargetPosition(targetPos);
        layoutManager.startSmoothScroll(smoothScroller);
    }

    @Override
    public void onStop() {
        super.onStop();
        if (disposable != null) {
            disposable.dispose();
        }
        EventBus.getDefault().unregister(this);
    }

    private boolean onMenuItemClick(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_search) {
            toggleSearchBar();
            return true;
        } else if (id == R.id.action_refresh) {
            viewBinding.progLoading.setVisibility(View.VISIBLE);
            loadMediaInfo(true);
            return true;
        } else if (id == R.id.action_copy) {
            copySelectedText();
            setMultiselectMode(false);
            return true;
        } else if (id == R.id.action_cancel_copy) {
            setMultiselectMode(false);
            return true;
        } else if (id == R.id.action_select_all) {
            adapter.selectAll();
            return true;
        }
        return false;
    }
}
