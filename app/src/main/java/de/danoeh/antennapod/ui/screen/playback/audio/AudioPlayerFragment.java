package de.danoeh.antennapod.ui.screen.playback.audio;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.util.Log;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.cardview.widget.CardView;
import androidx.fragment.app.Fragment;
import androidx.interpolator.view.animation.FastOutSlowInInterpolator;
import androidx.media3.session.MediaController;
import androidx.viewpager2.adapter.FragmentStateAdapter;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.button.MaterialButtonToggleGroup;

import de.danoeh.antennapod.playback.service.PlaybackController;
import de.danoeh.antennapod.playback.service.PlaybackServiceInterface;
import de.danoeh.antennapod.playback.service.PlaybackServiceStarter;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.database.DBWriter;
import de.danoeh.antennapod.storage.preferences.PlaybackPreferences;
import de.danoeh.antennapod.ui.chapters.ChapterUtils;
import de.danoeh.antennapod.ui.common.ThemeUtils;
import de.danoeh.antennapod.ui.episodes.PlaybackSpeedUtils;
import de.danoeh.antennapod.ui.episodes.TimeSpeedConverter;
import de.danoeh.antennapod.ui.screen.chapter.ChaptersFragment;
import de.danoeh.antennapod.ui.screen.playback.MediaPlayerErrorDialog;
import de.danoeh.antennapod.ui.screen.playback.PlayButton;
import de.danoeh.antennapod.ui.screen.playback.SleepTimerDialog;
import de.danoeh.antennapod.ui.screen.playback.TranscriptDialogFragment;
import de.danoeh.antennapod.ui.screen.playback.VariableSpeedDialog;
import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.Collections;
import java.util.List;

import de.danoeh.antennapod.R;
import de.danoeh.antennapod.activity.MainActivity;
import de.danoeh.antennapod.ui.common.Converter;
import de.danoeh.antennapod.ui.screen.feed.preferences.SkipPreferenceDialog;
import de.danoeh.antennapod.event.FeedItemEvent;
import de.danoeh.antennapod.event.PlayerErrorEvent;
import de.danoeh.antennapod.event.PlayerStatusEvent;
import de.danoeh.antennapod.event.playback.BufferUpdateEvent;
import de.danoeh.antennapod.event.playback.PlaybackPositionEvent;
import de.danoeh.antennapod.event.playback.PlaybackServiceEvent;
import de.danoeh.antennapod.event.playback.SleepTimerUpdatedEvent;
import de.danoeh.antennapod.event.playback.SpeedChangedEvent;
import de.danoeh.antennapod.ui.episodes.FavoriteAnimation;
import de.danoeh.antennapod.ui.episodeslist.FeedItemMenuHandler;
import de.danoeh.antennapod.model.feed.Chapter;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.playback.cast.CastEnabledActivity;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.schedulers.Schedulers;

/**
 * Shows the audio player.
 */
public class AudioPlayerFragment extends Fragment implements
        ChapterSeekBar.OnSeekBarChangeListener, MaterialToolbar.OnMenuItemClickListener {
    public static final String TAG = "AudioPlayerFragment";
    public static final int POS_COVER = 0;
    public static final int POS_DESCRIPTION = 1;
    private static final int NUM_CONTENT_FRAGMENTS = 2;

    private TextView txtvPlaybackSpeed;
    private ViewPager2 pager;
    private TextView txtvPosition;
    private TextView txtvLength;
    private ChapterSeekBar sbPosition;
    private ImageButton butRev;
    private TextView txtvRev;
    private PlayButton butPlay;
    private ImageButton butFF;
    private TextView txtvFF;
    private ImageButton butSkip;
    private MaterialToolbar toolbar;
    private View sheetDragHandle;
    private MaterialButtonToggleGroup playerPageToggle;
    private ImageButton actionChapters;
    private ImageButton actionSleepTimer;
    private ImageButton actionTranscript;
    private ImageButton actionShare;
    private ProgressBar progressIndicator;
    private CardView cardViewSeek;
    private TextView txtvSeek;

    private FeedMedia currentMedia;
    private Disposable disposable;
    private boolean showTimeLeft;
    private boolean seekedToChapterStart = false;
    private int currentChapterIndex = -1;
    private int lastScrubChapterIndex = -1;
    private boolean updatingPageToggle = false;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        super.onCreateView(inflater, container, savedInstanceState);
        View root = inflater.inflate(R.layout.audioplayer_fragment, container, false);
        root.setOnTouchListener((v, event) -> true); // Avoid clicks going through player to fragments below
        toolbar = root.findViewById(R.id.toolbar);
        toolbar.setTitle("");
        toolbar.setNavigationOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).getBottomSheet().setState(BottomSheetBehavior.STATE_COLLAPSED);
            }
        });
        toolbar.setOnMenuItemClickListener(this);
        toolbar.inflateMenu(R.menu.mediaplayer);

        ExternalPlayerFragment externalPlayerFragment = new ExternalPlayerFragment();
        getChildFragmentManager().beginTransaction()
                .replace(R.id.playerFragment, externalPlayerFragment, ExternalPlayerFragment.TAG)
                .commit();

        txtvPlaybackSpeed = root.findViewById(R.id.txtvPlaybackSpeed);
        sbPosition = root.findViewById(R.id.sbPosition);
        txtvPosition = root.findViewById(R.id.txtvPosition);
        txtvLength = root.findViewById(R.id.txtvLength);
        butRev = root.findViewById(R.id.butRev);
        txtvRev = root.findViewById(R.id.txtvRev);
        butPlay = root.findViewById(R.id.butPlay);
        butFF = root.findViewById(R.id.butFF);
        txtvFF = root.findViewById(R.id.txtvFF);
        butSkip = root.findViewById(R.id.butSkip);
        progressIndicator = root.findViewById(R.id.progLoading);
        cardViewSeek = root.findViewById(R.id.cardViewSeek);
        txtvSeek = root.findViewById(R.id.txtvSeek);
        sheetDragHandle = root.findViewById(R.id.sheetDragHandle);
        playerPageToggle = root.findViewById(R.id.playerPageToggle);
        actionChapters = root.findViewById(R.id.actionChapters);
        actionSleepTimer = root.findViewById(R.id.actionSleepTimer);
        actionTranscript = root.findViewById(R.id.actionTranscript);
        actionShare = root.findViewById(R.id.actionShare);

        setupLengthTextView();
        setupControlButtons();
        setupQuickActions();
        final ImageButton butPlaybackSpeed = root.findViewById(R.id.butPlaybackSpeed);
        butPlaybackSpeed.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            new VariableSpeedDialog().show(getChildFragmentManager(), null);
        });
        sbPosition.setOnSeekBarChangeListener(this);

        pager = root.findViewById(R.id.pager);
        pager.setAdapter(new AudioPlayerPagerAdapter(this));
        //noinspection WrongConstant
        pager.setOffscreenPageLimit(NUM_CONTENT_FRAGMENTS);
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                if (!updatingPageToggle && playerPageToggle != null) {
                    updatingPageToggle = true;
                    playerPageToggle.check(position == POS_DESCRIPTION ? R.id.tabNotes : R.id.tabCover);
                    updatingPageToggle = false;
                }
                pager.post(() -> {
                    if (getActivity() != null) {
                        // By the time this is posted, the activity might be closed again.
                        ((MainActivity) getActivity()).getBottomSheet().updateScrollingChild();
                    }
                });
            }
        });
        playerPageToggle.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked || updatingPageToggle) {
                return;
            }
            group.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            updatingPageToggle = true;
            scrollToPage(checkedId == R.id.tabNotes ? POS_DESCRIPTION : POS_COVER, true);
            updatingPageToggle = false;
        });

        return root;
    }

    private void setupQuickActions() {
        actionChapters.setOnClickListener(v -> {
            if (!isAdded()) {
                return;
            }
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            new ChaptersFragment().show(getChildFragmentManager(), ChaptersFragment.TAG);
        });
        actionSleepTimer.setOnClickListener(v -> {
            if (!isAdded()) {
                return;
            }
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            new SleepTimerDialog().show(getChildFragmentManager(), "SleepTimerDialog");
        });
        actionTranscript.setOnClickListener(v -> {
            if (!isAdded() || currentMedia == null || getActivity() == null) {
                return;
            }
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            new TranscriptDialogFragment().show(
                    getActivity().getSupportFragmentManager(), TranscriptDialogFragment.TAG);
        });
        actionShare.setOnClickListener(v -> {
            if (currentMedia == null || currentMedia.getItem() == null) {
                return;
            }
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            FeedItemMenuHandler.onMenuItemClicked(this, R.id.share_item, currentMedia.getItem());
        });
    }

    private void setChapterDividers() {
        if (currentMedia == null) {
            return;
        }

        float[] dividerPos = null;

        if (currentMedia.getChapters() != null && !currentMedia.getChapters().isEmpty()) {
            List<Chapter> chapters = currentMedia.getChapters();
            int duration = currentMedia.getDuration();
            if (duration > 0) {
                dividerPos = new float[chapters.size()];
                for (int i = 0; i < chapters.size(); i++) {
                    dividerPos[i] = chapters.get(i).getStart() / (float) duration;
                }
            }
        }

        sbPosition.setDividerPos(dividerPos);
    }

    private void setupControlButtons() {
        butRev.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            final FeedMedia media = currentMedia;
            PlaybackController.bindToMedia3Service(getContext(), controller -> {
                if (controller.getCurrentMediaItem() != null) {
                    controller.seekBack();
                } else if (media != null) {
                    seekWithoutPlaybackService(media,
                            Math.max(0, media.getPosition() - UserPreferences.getRewindSecs() * 1000));
                }
            });
        });
        butRev.setOnLongClickListener(v -> {
            if (UserPreferences.isLongPressSkipChapter() && seekToAdjacentChapter(false)) {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                return true;
            }
            SkipPreferenceDialog.showSkipPreference(getContext(),
                    SkipPreferenceDialog.SkipDirection.SKIP_REWIND, txtvRev);
            return true;
        });
        butPlay.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            if (PlaybackServiceInterface.isPlaying
                    && PlaybackPreferences.getCurrentPlayerStatus() == PlaybackPreferences.PLAYER_STATUS_PLAYING) {
                PlaybackController.bindToMedia3Service(getContext(), MediaController::pause);
            } else {
                new PlaybackServiceStarter(getContext(), currentMedia).start();
            }
        });
        butFF.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            final FeedMedia media = currentMedia;
            PlaybackController.bindToMedia3Service(getContext(), controller -> {
                if (controller.getCurrentMediaItem() != null) {
                    controller.seekForward();
                } else if (media != null) {
                    int target = media.getPosition() + UserPreferences.getFastForwardSecs() * 1000;
                    if (media.getDuration() > 0) {
                        target = Math.min(media.getDuration(), target);
                    }
                    seekWithoutPlaybackService(media, target);
                }
            });
        });
        butFF.setOnLongClickListener(v -> {
            if (UserPreferences.isLongPressSkipChapter() && seekToAdjacentChapter(true)) {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                return true;
            }
            SkipPreferenceDialog.showSkipPreference(getContext(),
                    SkipPreferenceDialog.SkipDirection.SKIP_FORWARD, txtvFF);
            return true;
        });
        butSkip.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            PlaybackController.bindToMedia3Service(getContext(), MediaController::seekToNextMediaItem);
        });
    }

    private boolean seekToAdjacentChapter(boolean forward) {
        FeedMedia media = currentMedia;
        if (media == null || media.getChapters() == null || media.getChapters().size() <= 1) {
            return false;
        }
        List<Chapter> chapters = media.getChapters();
        int currentPosition = media.getPosition();
        int currentIdx = Chapter.getAfterPosition(chapters, currentPosition);
        long targetMs;
        if (forward) {
            int nextIdx = currentIdx + 1;
            if (nextIdx >= chapters.size()) {
                return false;
            }
            targetMs = chapters.get(nextIdx).getStart();
        } else {
            if (currentIdx < 0) {
                return false;
            }
            long currentStart = chapters.get(currentIdx).getStart();
            if (currentPosition - currentStart > 3000) {
                targetMs = currentStart;
            } else {
                targetMs = chapters.get(Math.max(0, currentIdx - 1)).getStart();
            }
        }
        PlaybackController.bindToMedia3Service(getContext(), controller -> {
            if (controller.getCurrentMediaItem() != null) {
                controller.seekTo(targetMs);
            } else {
                seekWithoutPlaybackService(media, (int) targetMs);
            }
        });
        return true;
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onItemsUpdate(FeedItemEvent event) {
        if (currentMedia == null) {
            return;
        }
        if (FeedItemEvent.indexOfItemWithId(event.items, currentMedia.getItemId()) != -1) {
            AudioPlayerFragment.this.loadMediaInfo();
        }
        if (event.items.isEmpty()) {
            // The unread update event is sometimes abused to trigger UI updates
            updatePosition(new PlaybackPositionEvent(currentMedia.getPosition(),
                    currentMedia.getDuration()));
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onPlaybackServiceChanged(PlaybackServiceEvent event) {
        if (event.action == PlaybackServiceEvent.Action.SERVICE_SHUT_DOWN
                && getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).getBottomSheet().setState(BottomSheetBehavior.STATE_COLLAPSED);
        }
    }

    private void setupLengthTextView() {
        showTimeLeft = UserPreferences.shouldShowRemainingTime();
        txtvLength.setOnClickListener(v -> {
            if (currentMedia == null) {
                return;
            }
            showTimeLeft = !showTimeLeft;
            UserPreferences.setShowRemainTimeSetting(showTimeLeft);
            updatePosition(new PlaybackPositionEvent(currentMedia.getPosition(),
                    currentMedia.getDuration()));
        });
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void updatePlaybackSpeedButton(SpeedChangedEvent event) {
        String speedStr = new DecimalFormat("0.00").format(event.getNewSpeed());
        txtvPlaybackSpeed.setText(speedStr);
    }

    private void loadMediaInfo() {
        if (disposable != null) {
            disposable.dispose();
        }
        disposable = Maybe.<FeedMedia>create(emitter -> {
            FeedMedia media = DBReader.getFeedMedia(PlaybackPreferences.getCurrentlyPlayingFeedMediaId());
            if (media != null) {
                media.setChapters(ChapterUtils.getCachedChapters(media));
                emitter.onSuccess(media);
            } else {
                emitter.onComplete();
            }
        })
        .subscribeOn(Schedulers.computation())
        .observeOn(AndroidSchedulers.mainThread())
        .subscribe(media -> {
            currentMedia = media;
            updateUi();
            if (media.getChapters() == null) {
                loadChapters(media);
            }
        }, error -> Log.e(TAG, Log.getStackTraceString(error)));
    }

    private void loadChapters(FeedMedia media) {
        disposable = Completable.fromAction(() -> ChapterUtils.loadChapters(media, getContext(), false))
                .subscribeOn(Schedulers.computation())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(() -> {
                    if (currentMedia == media) {
                        updateUi();
                    }
                }, error -> Log.e(TAG, Log.getStackTraceString(error)));
    }

    private void updateUi() {
        if (currentMedia == null) {
            return;
        }
        updatePosition(new PlaybackPositionEvent(currentMedia.getPosition(), currentMedia.getDuration()));
        updatePlaybackSpeedButton(new SpeedChangedEvent(PlaybackSpeedUtils.getCurrentPlaybackSpeed(currentMedia)));
        setChapterDividers();
        setupOptionsMenu();
        boolean isPlaying = PlaybackServiceInterface.isPlaying
                && PlaybackPreferences.getCurrentPlayerStatus() == PlaybackPreferences.PLAYER_STATUS_PLAYING;
        butPlay.setIsShowPlay(!isPlaying);
        boolean hasChapters = currentMedia.getChapters() != null && !currentMedia.getChapters().isEmpty();
        actionChapters.setAlpha(hasChapters ? 1.0f : 0.4f);
        boolean hasTranscript = currentMedia.getItem() != null && currentMedia.getItem().hasTranscript();
        actionTranscript.setAlpha(hasTranscript ? 1.0f : 0.4f);
        SleepTimerUpdatedEvent sticky = EventBus.getDefault().getStickyEvent(SleepTimerUpdatedEvent.class);
        updateSleepTimerUi(sticky != null && !sticky.isCancelled() && !sticky.isOver());
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onPlayerStatusEvent(PlayerStatusEvent event) {
        loadMediaInfo();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    @SuppressWarnings("unused")
    public void sleepTimerUpdate(SleepTimerUpdatedEvent event) {
        boolean timerActive = !event.isCancelled() && !event.isOver();
        updateSleepTimerUi(timerActive);
        if (event.isCancelled() || event.wasJustEnabled() || event.isOver()) {
            AudioPlayerFragment.this.loadMediaInfo();
        }
    }

    private void updateSleepTimerUi(boolean timerActive) {
        if (toolbar != null && toolbar.getMenu() != null) {
            MenuItem setItem = toolbar.getMenu().findItem(R.id.set_sleeptimer_item);
            MenuItem disableItem = toolbar.getMenu().findItem(R.id.disable_sleeptimer_item);
            if (setItem != null) {
                setItem.setVisible(!timerActive);
            }
            if (disableItem != null) {
                disableItem.setVisible(timerActive);
            }
        }
        if (actionSleepTimer != null && getContext() != null) {
            actionSleepTimer.setImageResource(timerActive ? R.drawable.ic_sleep_off : R.drawable.ic_sleep);
            int tintAttr = timerActive ? R.attr.colorPrimary : R.attr.colorOnSurfaceVariant;
            actionSleepTimer.setImageTintList(
                    ColorStateList.valueOf(ThemeUtils.getColorFromAttr(getContext(), tintAttr)));
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        loadMediaInfo();
        EventBus.getDefault().register(this);
        txtvRev.setText(NumberFormat.getInstance().format(UserPreferences.getRewindSecs()));
        txtvFF.setText(NumberFormat.getInstance().format(UserPreferences.getFastForwardSecs()));
    }

    @Override
    public void onStop() {
        super.onStop();
        progressIndicator.setVisibility(View.GONE);
        EventBus.getDefault().unregister(this);
        if (disposable != null) {
            disposable.dispose();
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    @SuppressWarnings("unused")
    public void bufferUpdate(BufferUpdateEvent event) {
        if (event.hasStarted()) {
            progressIndicator.setVisibility(View.VISIBLE);
        } else if (event.hasEnded()) {
            progressIndicator.setVisibility(View.GONE);
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void updatePosition(PlaybackPositionEvent event) {
        if (txtvPosition == null || txtvLength == null || sbPosition == null) {
            return;
        }

        float playbackSpeed = currentMedia != null ? PlaybackSpeedUtils.getCurrentPlaybackSpeed(currentMedia) : 1.0f;
        TimeSpeedConverter converter = new TimeSpeedConverter(playbackSpeed);
        int convertedPosition = converter.convert(event.getPosition());
        int convertedDuration = converter.convert(event.getDuration());
        int remainingTime = converter.convert(Math.max(event.getDuration() - event.getPosition(), 0));
        if (currentMedia != null) {
            currentChapterIndex = Chapter.getAfterPosition(currentMedia.getChapters(), event.getPosition());
        }
        Log.d(TAG, "currentPosition " + Converter.getDurationStringLong(convertedPosition));
        if (convertedPosition == FeedMedia.INVALID_TIME || convertedDuration == FeedMedia.INVALID_TIME) {
            Log.w(TAG, "Could not react to position observer update because of invalid time");
            return;
        }
        txtvPosition.setText(Converter.getDurationStringLong(convertedPosition));
        txtvPosition.setContentDescription(getString(R.string.position,
                Converter.getDurationStringLocalized(getContext(), convertedPosition)));
        showTimeLeft = UserPreferences.shouldShowRemainingTime();
        if (showTimeLeft) {
            txtvLength.setContentDescription(getString(R.string.remaining_time,
                    Converter.getDurationStringLocalized(getContext(), remainingTime)));
            txtvLength.setText(((remainingTime > 0) ? "-" : "") + Converter.getDurationStringLong(remainingTime));
        } else {
            txtvLength.setContentDescription(getString(R.string.chapter_duration,
                    Converter.getDurationStringLocalized(getContext(), convertedDuration)));
            txtvLength.setText(Converter.getDurationStringLong(convertedDuration));
        }

        if (!sbPosition.isPressed() && event.getDuration() > 0) {
            float progress = ((float) event.getPosition()) / event.getDuration();
            sbPosition.setProgress((int) (progress * sbPosition.getMax()));
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void mediaPlayerError(PlayerErrorEvent event) {
        MediaPlayerErrorDialog.show(getActivity(), event);
    }

    @Override
    public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
        if (currentMedia == null || txtvLength == null) {
            return;
        }

        if (fromUser) {
            int max = seekBar.getMax();
            if (max <= 0) {
                return;
            }
            float prog = progress / ((float) max);
            float playbackSpeed = PlaybackSpeedUtils.getCurrentPlaybackSpeed(currentMedia);
            TimeSpeedConverter converter = new TimeSpeedConverter(playbackSpeed);
            int duration = currentMedia.getDuration();
            int rawPosition = (int) (prog * duration);
            int displayPosition = converter.convert(rawPosition);
            int newChapterIndex = Chapter.getAfterPosition(currentMedia.getChapters(), rawPosition);
            if (newChapterIndex > -1) {
                if (sbPosition.isPressed() && newChapterIndex != lastScrubChapterIndex) {
                    lastScrubChapterIndex = newChapterIndex;
                    seekBar.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                }
                if (!sbPosition.isPressed() && currentChapterIndex != newChapterIndex) {
                    currentChapterIndex = newChapterIndex;
                    int chapterStart = (int) currentMedia.getChapters().get(currentChapterIndex).getStart();
                    displayPosition = converter.convert(chapterStart);
                    seekedToChapterStart = true;
                    PlaybackController.bindToMedia3Service(getContext(), controller ->
                            controller.seekTo(chapterStart));
                    sbPosition.highlightCurrentChapter();
                }
                txtvSeek.setText(currentMedia.getChapters().get(newChapterIndex).getTitle()
                                + "\n" + Converter.getDurationStringLong(displayPosition));
            } else {
                txtvSeek.setText(Converter.getDurationStringLong(displayPosition));
            }
        }
    }

    @Override
    public void onStartTrackingTouch(SeekBar seekBar) {
        lastScrubChapterIndex = currentChapterIndex;
        // interrupt position Observer, restart later
        cardViewSeek.setScaleX(.8f);
        cardViewSeek.setScaleY(.8f);
        cardViewSeek.animate()
                .setInterpolator(new FastOutSlowInInterpolator())
                .alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(200)
                .start();
    }

    @Override
    public void onStopTrackingTouch(SeekBar seekBar) {
        lastScrubChapterIndex = -1;
        if (seekedToChapterStart) {
            seekedToChapterStart = false;
        } else if (currentMedia != null) {
            int max = seekBar.getMax();
            if (max > 0) {
                final float prog = seekBar.getProgress() / ((float) max);
                final FeedMedia media = currentMedia;
                PlaybackController.bindToMedia3Service(getContext(), controller -> {
                    if (controller.getCurrentMediaItem() != null) {
                        long duration = controller.getDuration();
                        if (duration > 0) {
                            controller.seekTo((long) (duration * prog));
                        } else if (media.getDuration() > 0) {
                            controller.seekTo((long) (media.getDuration() * prog));
                        }
                    } else {
                        seekWithoutPlaybackService(media, (int) (media.getDuration() * prog));
                    }
                });
            }
        }
        cardViewSeek.setScaleX(1f);
        cardViewSeek.setScaleY(1f);
        cardViewSeek.animate()
                .setInterpolator(new FastOutSlowInInterpolator())
                .alpha(0f).scaleX(.8f).scaleY(.8f)
                .setDuration(200)
                .start();
    }

    private void seekWithoutPlaybackService(FeedMedia media, int position) {
        media.setPosition(position);
        DBWriter.setFeedMediaPlaybackInformation(media);
        EventBus.getDefault().post(new PlaybackPositionEvent(media.getPosition(), media.getDuration()));
    }

    public void setupOptionsMenu() {
        if (currentMedia == null || currentMedia.getItem() == null) {
            return;
        }
        FeedItemMenuHandler.onPrepareMenu(toolbar.getMenu(),
                Collections.singletonList(currentMedia.getItem()));
        FavoriteAnimation.animateIfNewlyFavorite(toolbar, R.id.remove_from_favorites_item, currentMedia.getItem());
        if (getActivity() instanceof CastEnabledActivity) {
            ((CastEnabledActivity) getActivity()).requestCastButton(toolbar.getMenu());
        }
    }

    @Override
    public boolean onMenuItemClick(MenuItem item) {
        if (currentMedia == null) {
            return false;
        }

        final @Nullable FeedItem feedItem = currentMedia.getItem();
        if (feedItem != null && FeedItemMenuHandler.onMenuItemClicked(this, item.getItemId(), feedItem)) {
            return true;
        }

        final int itemId = item.getItemId();
        if (itemId == R.id.disable_sleeptimer_item || itemId == R.id.set_sleeptimer_item) {
            new SleepTimerDialog().show(getChildFragmentManager(), "SleepTimerDialog");
            return true;
        } else if (itemId == R.id.transcript_item) {
            if (getActivity() != null) {
                new TranscriptDialogFragment().show(
                        getActivity().getSupportFragmentManager(), TranscriptDialogFragment.TAG);
            }
            return true;
        }
        return false;
    }

    public void updateVideoPlayer() {
        Fragment cover = getChildFragmentManager().findFragmentByTag("f" + POS_COVER);
        if (cover instanceof CoverFragment) {
            ((CoverFragment) cover).updateVideoPlayer();
        }
    }

    public void fadePlayerToToolbar(float slideOffset) {
        View view = getView();
        if (view == null) {
            return;
        }
        float playerFadeProgress = Math.max(0.0f, Math.min(0.2f, slideOffset - 0.2f)) / 0.2f;
        View player = view.findViewById(R.id.playerFragment);
        player.setAlpha(1 - playerFadeProgress);
        player.setVisibility(playerFadeProgress > 0.99f ? View.INVISIBLE : View.VISIBLE);
        float toolbarFadeProgress = Math.max(0.0f, Math.min(0.2f, slideOffset - 0.6f)) / 0.2f;
        int toolbarVisibility = toolbarFadeProgress < 0.01f ? View.INVISIBLE : View.VISIBLE;
        toolbar.setAlpha(toolbarFadeProgress);
        toolbar.setVisibility(toolbarVisibility);
        if (sheetDragHandle != null) {
            sheetDragHandle.setAlpha(0.4f * toolbarFadeProgress);
            sheetDragHandle.setVisibility(toolbarVisibility);
        }
        if (playerPageToggle != null) {
            playerPageToggle.setAlpha(toolbarFadeProgress);
            playerPageToggle.setVisibility(toolbarVisibility);
        }
    }

    private static class AudioPlayerPagerAdapter extends FragmentStateAdapter {
        private static final String TAG = "AudioPlayerPagerAdapter";

        public AudioPlayerPagerAdapter(@NonNull Fragment fragment) {
            super(fragment);
        }

        @NonNull
        @Override
        public Fragment createFragment(int position) {
            Log.d(TAG, "getItem(" + position + ")");

            switch (position) {
                case POS_COVER:
                    return new CoverFragment();
                default:
                case POS_DESCRIPTION:
                    return new ItemDescriptionFragment();
            }
        }

        @Override
        public int getItemCount() {
            return NUM_CONTENT_FRAGMENTS;
        }
    }

    public void scrollToPage(int page, boolean smoothScroll) {
        if (pager == null) {
            return;
        }

        pager.setCurrentItem(page, smoothScroll);

        Fragment visibleChild = getChildFragmentManager().findFragmentByTag("f" + POS_DESCRIPTION);
        if (visibleChild instanceof ItemDescriptionFragment) {
            ((ItemDescriptionFragment) visibleChild).scrollToTop();
        }
    }

    public void scrollToPage(int page) {
        scrollToPage(page, false);
    }
}
