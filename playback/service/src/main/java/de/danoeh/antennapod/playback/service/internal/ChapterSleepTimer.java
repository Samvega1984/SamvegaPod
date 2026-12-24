package de.danoeh.antennapod.playback.service.internal;

import android.content.Context;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import de.danoeh.antennapod.event.playback.PlaybackPositionEvent;
import de.danoeh.antennapod.event.playback.SleepTimerUpdatedEvent;
import de.danoeh.antennapod.model.feed.Chapter;
import de.danoeh.antennapod.model.playback.TimerValue;
import de.danoeh.antennapod.storage.preferences.PlaybackPreferences;
import org.greenrobot.eventbus.EventBus;

import java.util.List;
import java.util.concurrent.TimeUnit;

public class ChapterSleepTimer extends ClockSleepTimer {
    private final ChapterProvider chapterProvider;
    private long targetChapterEndMs = C.TIME_UNSET;
    private boolean targetIsEndOfEpisode = false;
    private boolean targetResolvedFromChapters = false;
    private long targetMediaId = PlaybackPreferences.NO_MEDIA_PLAYING;

    public interface ChapterProvider {
        @Nullable
        List<Chapter> getChapters();
    }

    public ChapterSleepTimer(final Context context, ChapterProvider chapterProvider) {
        super(context);
        this.chapterProvider = chapterProvider;
    }

    @Override
    public TimerValue getTimeLeft() {
        TimerValue value = super.getTimeLeft();
        return new TimerValue(value.getDisplayValue(), TimeUnit.DAYS.toMillis(value.getDisplayValue()));
    }

    @Override
    public void updateRemainingTime(long waitingTimeOrEpisodes) {
        super.updateRemainingTime(waitingTimeOrEpisodes);
        targetChapterEndMs = C.TIME_UNSET;
        targetIsEndOfEpisode = false;
        targetResolvedFromChapters = false;
        targetMediaId = PlaybackPreferences.NO_MEDIA_PLAYING;
    }

    @Override
    public void playbackPositionUpdate(PlaybackPositionEvent event) {
        long chaptersLeft = getTimeLeft().getDisplayValue();
        if (chaptersLeft <= 0 || event.getDuration() <= 0) {
            return;
        }
        long currentMediaId = PlaybackPreferences.getCurrentlyPlayingFeedMediaId();
        if (currentMediaId != targetMediaId) {
            targetMediaId = currentMediaId;
            targetChapterEndMs = C.TIME_UNSET;
            targetIsEndOfEpisode = false;
            targetResolvedFromChapters = false;
        }
        if (targetChapterEndMs == C.TIME_UNSET || !targetResolvedFromChapters) {
            List<Chapter> chapters = chapterProvider.getChapters();
            if (chapters != null && !chapters.isEmpty()) {
                targetResolvedFromChapters = true;
                int currentIdx = Chapter.getAfterPosition(chapters, event.getPosition());
                long targetIdx = Math.max(0, currentIdx) + chaptersLeft;
                if (targetIdx < chapters.size()) {
                    targetChapterEndMs = chapters.get((int) targetIdx).getStart();
                    targetIsEndOfEpisode = false;
                } else {
                    targetChapterEndMs = event.getDuration();
                    targetIsEndOfEpisode = true;
                }
            } else if (targetChapterEndMs == C.TIME_UNSET) {
                targetChapterEndMs = event.getDuration();
                targetIsEndOfEpisode = true;
            }
        }

        long remainingMs = targetChapterEndMs - event.getPosition();
        if (!targetIsEndOfEpisode && remainingMs <= 0) {
            EventBus.getDefault().postSticky(SleepTimerUpdatedEvent.updated(new TimerValue(0, 0)));
            stop();
            return;
        }
        if (remainingMs > 0 && remainingMs < NOTIFICATION_THRESHOLD) {
            EventBus.getDefault().postSticky(SleepTimerUpdatedEvent.updated(
                    new TimerValue(chaptersLeft, remainingMs)));
            notifyAboutExpiry();
        } else if (remainingMs > 0) {
            EventBus.getDefault().postSticky(SleepTimerUpdatedEvent.updated(
                    new TimerValue(chaptersLeft, TimeUnit.DAYS.toMillis(chaptersLeft))));
        }
    }

    @Override
    public boolean isEndingThisEpisode(long episodeRemainingMillis) {
        return targetIsEndOfEpisode;
    }

    @Override
    public void episodeFinishedPlayback() {
        updateRemainingTime(getTimeLeft().getDisplayValue() - 1);
        if (getTimeLeft().getDisplayValue() > 0) {
            EventBus.getDefault().postSticky(SleepTimerUpdatedEvent.updated(getTimeLeft()));
        }
    }

    @Override
    public boolean shouldContinueToNextEpisode() {
        boolean cont = getTimeLeft().getDisplayValue() > 0;
        if (!cont) {
            stop();
        }
        return cont;
    }
}
