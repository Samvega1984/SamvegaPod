package de.danoeh.antennapod.playback.service.internal;

import android.content.Context;
import android.util.Log;
import androidx.annotation.Nullable;
import de.danoeh.antennapod.event.MessageEvent;
import de.danoeh.antennapod.model.feed.Chapter;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.model.feed.FeedPreferences;
import de.danoeh.antennapod.playback.service.R;
import org.greenrobot.eventbus.EventBus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public final class SkipUtils {
    private static final String TAG = "SkipUtils";

    private SkipUtils() {
    }

    /**
     * Returns the position to start playback at, taking into account the configured skip intro time.
     * Uses media's saved position if > 0.
     */
    public static long skipIntroIfNecessary(Context context, FeedMedia media) {
        if (media.getItem() == null || media.getItem().getFeed() == null
                || media.getItem().getFeed().getPreferences() == null) {
            return media.getPosition();
        }
        int skipIntro = media.getItem().getFeed().getPreferences().getFeedSkipIntro();
        long duration = media.getDuration();
        long startPosition = media.getPosition();
        if (skipIntro > 0 && media.getPosition() < skipIntro * 1000L
                && (skipIntro * 1000L < duration || duration <= 0)) {
            startPosition = skipIntro * 1000L;
        }
        if (startPosition != media.getPosition()) {
            Log.d(TAG, "skipIntro " + media.getEpisodeTitle());
            EventBus.getDefault().post(new MessageEvent(
                    context.getResources().getQuantityString(R.plurals.pref_feed_skip_intro_snackbar,
                            (int) (startPosition / 1000), (int) (startPosition / 1000))));
        }
        return startPosition;
    }

    /**
     * Returns true and notifies the user if the ending should be
     * skipped given the current position, duration and playback speed.
     */
    public static boolean skipEndingIfNecessary(Context context, FeedMedia media,
                                                long previousPosition, long position,
                                                long duration, float speed) {
        if (media.getItem() == null || media.getItem().getFeed() == null
                || media.getItem().getFeed().getPreferences() == null) {
            return false;
        }
        FeedPreferences preferences = media.getItem().getFeed().getPreferences();
        int skipEnd = preferences.getFeedSkipEnding();
        long skipEndMs = skipEnd * 1000L;
        long remainingTime = duration - position;
        long skipThreshold = duration - skipEndMs;
        boolean approachingSkipEnd = remainingTime > skipEndMs
                && (remainingTime - skipEndMs) < (speed * 1000);
        boolean crossedSkipEnd = previousPosition >= 0
                && previousPosition < skipThreshold
                && position >= skipThreshold;
        if (skipEnd > 0
                && skipEndMs < duration
                && position < duration
                && (approachingSkipEnd || crossedSkipEnd)) {
            Log.d(TAG, "skipEndingIfNecessary: Skipping remaining " + (duration - position));
            EventBus.getDefault().post(
                    new MessageEvent(
                            context.getResources().getQuantityString(
                                    R.plurals.pref_feed_skip_ending_snackbar, skipEnd, skipEnd)));
            return true;
        }
        return false;
    }

    public static final class ChapterSkipTarget {
        public final long matchedChapterStart;
        public final long targetPositionMs;
        public final String matchedChapterTitle;

        public ChapterSkipTarget(long matchedChapterStart, long targetPositionMs, String matchedChapterTitle) {
            this.matchedChapterStart = matchedChapterStart;
            this.targetPositionMs = targetPositionMs;
            this.matchedChapterTitle = matchedChapterTitle;
        }
    }

    public static List<String> parseSkipKeywords(@Nullable String rawKeywords) {
        if (rawKeywords == null || rawKeywords.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String[] parts = rawKeywords.split("[,;\\n]");
        List<String> keywords = new ArrayList<>();
        for (String part : parts) {
            String trimmed = part.trim().toLowerCase(Locale.ROOT);
            if (!trimmed.isEmpty()) {
                keywords.add(trimmed);
            }
        }
        return keywords;
    }

    @Nullable
    public static ChapterSkipTarget findChapterSkipTarget(
            @Nullable List<Chapter> chapters,
            long positionMs,
            long durationMs,
            @Nullable String rawKeywords) {
        List<String> keywords = parseSkipKeywords(rawKeywords);
        if (keywords.isEmpty() || chapters == null || chapters.isEmpty()) {
            return null;
        }
        int currentIdx = Chapter.getAfterPosition(chapters, (int) positionMs);
        if (currentIdx < 0) {
            return null;
        }
        Chapter current = chapters.get(currentIdx);
        if (!chapterTitleMatches(current, keywords)) {
            return null;
        }
        int nextIdx = currentIdx + 1;
        while (nextIdx < chapters.size() && chapterTitleMatches(chapters.get(nextIdx), keywords)) {
            nextIdx++;
        }
        long targetMs = nextIdx < chapters.size() ? chapters.get(nextIdx).getStart() : durationMs;
        if (targetMs <= positionMs) {
            return null;
        }
        return new ChapterSkipTarget(current.getStart(), targetMs, current.getTitle());
    }

    private static boolean chapterTitleMatches(Chapter chapter, List<String> keywords) {
        String title = chapter.getTitle();
        if (title == null || title.isEmpty()) {
            return false;
        }
        String lowerTitle = title.toLowerCase(Locale.ROOT);
        for (String keyword : keywords) {
            String pattern = keyword.length() <= 3
                    ? "(?<![\\p{L}\\p{N}])" + Pattern.quote(keyword) + "(?![\\p{L}\\p{N}])"
                    : "(?<![\\p{L}\\p{N}])" + Pattern.quote(keyword);
            if (Pattern.compile(pattern).matcher(lowerTitle).find()) {
                return true;
            }
        }
        return false;
    }
}
