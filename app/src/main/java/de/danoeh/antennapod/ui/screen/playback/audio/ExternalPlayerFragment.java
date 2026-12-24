package de.danoeh.antennapod.ui.screen.playback.audio;

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.util.Log;
import android.view.GestureDetector;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import com.bumptech.glide.Glide;
import com.bumptech.glide.request.RequestOptions;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.card.MaterialCardView;
import de.danoeh.antennapod.R;
import de.danoeh.antennapod.activity.MainActivity;
import de.danoeh.antennapod.event.PlayerStatusEvent;
import de.danoeh.antennapod.event.playback.PlaybackPositionEvent;
import de.danoeh.antennapod.event.playback.PlaybackServiceEvent;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.model.playback.MediaType;
import de.danoeh.antennapod.playback.service.PlaybackController;
import de.danoeh.antennapod.playback.service.PlaybackServiceInterface;
import de.danoeh.antennapod.playback.service.PlaybackServiceStarter;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.database.DBWriter;
import de.danoeh.antennapod.storage.preferences.PlaybackPreferences;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import de.danoeh.antennapod.ui.episodes.ImageResourceUtils;
import de.danoeh.antennapod.ui.screen.playback.PlayButton;
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.schedulers.Schedulers;
import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

/**
 * Fragment which is supposed to be displayed outside of the MediaplayerActivity.
 */
public class ExternalPlayerFragment extends Fragment {
    public static final String TAG = "ExternalPlayerFragment";
    private static final int SWIPE_DISTANCE_THRESHOLD_DP = 48;
    private static final int SWIPE_VELOCITY_THRESHOLD = 100;

    private MaterialCardView miniPlayerCard;
    private ImageView imgvCover;
    private TextView txtvTitle;
    private ImageButton butFastForward;
    private PlayButton butPlay;
    private TextView feedName;
    private ProgressBar progressBar;
    private Disposable disposable;
    private FeedMedia currentMedia;

    public ExternalPlayerFragment() {
        super();
    }

    @Override
    @SuppressLint("ClickableViewAccessibility")
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        View root = inflater.inflate(R.layout.external_player_fragment, container, false);
        miniPlayerCard = root.findViewById(R.id.miniPlayerCard);
        imgvCover = root.findViewById(R.id.imgvCover);
        txtvTitle = root.findViewById(R.id.txtvTitle);
        butFastForward = root.findViewById(R.id.butFastForward);
        butPlay = root.findViewById(R.id.butPlay);
        feedName = root.findViewById(R.id.txtvAuthor);
        progressBar = root.findViewById(R.id.episodeProgress);

        float swipeDistanceThreshold = SWIPE_DISTANCE_THRESHOLD_DP * getResources().getDisplayMetrics().density;
        miniPlayerCard.setOnClickListener(v -> {
            Log.d(TAG, "layoutInfo was clicked");
            if (currentMedia != null && getActivity() instanceof MainActivity) {
                v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
                ((MainActivity) getActivity()).getBottomSheet().setState(BottomSheetBehavior.STATE_EXPANDED);
            }
        });
        GestureDetector gestureDetector = new GestureDetector(requireContext(),
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onDown(@NonNull MotionEvent e) {
                        return true;
                    }

                    @Override
                    public boolean onSingleTapUp(@NonNull MotionEvent e) {
                        miniPlayerCard.performClick();
                        return true;
                    }

                    @Override
                    public boolean onFling(@Nullable MotionEvent e1, @NonNull MotionEvent e2,
                                           float velocityX, float velocityY) {
                        if (e1 == null) {
                            return false;
                        }
                        float diffX = e2.getX() - e1.getX();
                        float diffY = e2.getY() - e1.getY();
                        if (Math.abs(diffX) > Math.abs(diffY)
                                && Math.abs(diffX) > swipeDistanceThreshold
                                && Math.abs(velocityX) > SWIPE_VELOCITY_THRESHOLD) {
                            if (diffX < 0) {
                                performFastForward(miniPlayerCard);
                            } else {
                                performRewind(miniPlayerCard);
                            }
                            return true;
                        }
                        return false;
                    }
                });
        miniPlayerCard.setOnTouchListener((v, event) -> gestureDetector.onTouchEvent(event));

        butFastForward.setOnClickListener(this::performFastForward);
        butPlay.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            if (PlaybackServiceInterface.isPlaying
                    && PlaybackPreferences.getCurrentPlayerStatus() == PlaybackPreferences.PLAYER_STATUS_PLAYING) {
                PlaybackController.bindToMedia3Service(getContext(), controller -> controller.pause());
            } else {
                new PlaybackServiceStarter(getContext(), currentMedia).start();
                if (currentMedia != null
                        && currentMedia.getMediaType() == MediaType.VIDEO
                        && getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).getBottomSheet().setState(BottomSheetBehavior.STATE_EXPANDED);
                }
            }
        });
        return root;
    }

    private void performFastForward(View v) {
        final FeedMedia media = currentMedia;
        if (media == null || getContext() == null) {
            return;
        }
        v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
        PlaybackController.bindToMedia3Service(getContext(), controller -> {
            if (controller.getCurrentMediaItem() != null) {
                controller.seekForward();
            } else {
                int target = media.getPosition() + UserPreferences.getFastForwardSecs() * 1000;
                if (media.getDuration() > 0) {
                    target = Math.min(media.getDuration(), target);
                }
                seekWithoutPlaybackService(media, target);
            }
        });
    }

    private void performRewind(View v) {
        final FeedMedia media = currentMedia;
        if (media == null || getContext() == null) {
            return;
        }
        v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
        PlaybackController.bindToMedia3Service(getContext(), controller -> {
            if (controller.getCurrentMediaItem() != null) {
                controller.seekBack();
            } else {
                seekWithoutPlaybackService(media, Math.max(0,
                        media.getPosition() - UserPreferences.getRewindSecs() * 1000));
            }
        });
    }

    private void seekWithoutPlaybackService(FeedMedia media, int position) {
        media.setPosition(position);
        DBWriter.setFeedMediaPlaybackInformation(media);
        EventBus.getDefault().post(new PlaybackPositionEvent(media.getPosition(), media.getDuration()));
    }

    @Override
    public void onStart() {
        super.onStart();
        loadMediaInfo();
        EventBus.getDefault().register(this);
    }

    @Override
    public void onStop() {
        super.onStop();
        EventBus.getDefault().unregister(this);
        if (disposable != null) {
            disposable.dispose();
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onPlayerStatusEvent(PlayerStatusEvent event) {
        loadMediaInfo();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onPositionObserverUpdate(PlaybackPositionEvent event) {
        if (progressBar == null || event.getPosition() == FeedMedia.INVALID_TIME || event.getDuration() <= 0) {
            return;
        }
        progressBar.setProgress((int) ((double) event.getPosition() / event.getDuration() * 100));
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onPlaybackServiceChanged(PlaybackServiceEvent event) {
        if (event.action == PlaybackServiceEvent.Action.SERVICE_SHUT_DOWN
                && getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).setPlayerVisible(false);
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        Log.d(TAG, "Fragment is about to be destroyed");
        if (disposable != null) {
            disposable.dispose();
        }
    }

    private void loadMediaInfo() {
        Log.d(TAG, "Loading media info");

        if (disposable != null) {
            disposable.dispose();
        }
        disposable = Maybe.fromCallable(
                        () -> DBReader.getFeedMedia(PlaybackPreferences.getCurrentlyPlayingFeedMediaId()))
                .subscribeOn(Schedulers.computation())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(this::updateUi,
                        error -> Log.e(TAG, Log.getStackTraceString(error)),
                        () -> {
                            if (getActivity() instanceof MainActivity) {
                                ((MainActivity) getActivity()).setPlayerVisible(false);
                            }
                        });
    }

    private void updateUi(FeedMedia media) {
        if (media == null || !(getActivity() instanceof MainActivity)) {
            return;
        }
        currentMedia = media;
        ((MainActivity) getActivity()).setPlayerVisible(true);
        txtvTitle.setText(media.getEpisodeTitle());
        feedName.setText(media.getFeedTitle());
        onPositionObserverUpdate(new PlaybackPositionEvent(media.getPosition(), media.getDuration()));
        boolean isPlaying = PlaybackServiceInterface.isPlaying
                && PlaybackPreferences.getCurrentPlayerStatus() == PlaybackPreferences.PLAYER_STATUS_PLAYING;
        butPlay.setIsShowPlay(!isPlaying);

        RequestOptions options = new RequestOptions()
                .placeholder(R.color.non_square_icon_background)
                .error(R.color.non_square_icon_background)
                .centerCrop()
                .dontAnimate();

        Glide.with(this)
                .load(ImageResourceUtils.getEpisodeListImageLocation(media))
                .error(Glide.with(this)
                        .load(ImageResourceUtils.getFallbackImageLocation(media))
                        .apply(options))
                .apply(options)
                .into(imgvCover);
    }
}
