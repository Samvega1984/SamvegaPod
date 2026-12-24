package de.danoeh.antennapod.ui.screen.playback;

import android.content.Context;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.BackgroundColorSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.elevation.SurfaceColors;
import de.danoeh.antennapod.R;
import de.danoeh.antennapod.databinding.TranscriptItemBinding;
import de.danoeh.antennapod.event.playback.PlaybackPositionEvent;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.model.feed.Transcript;
import de.danoeh.antennapod.model.feed.TranscriptSegment;
import de.danoeh.antennapod.ui.common.Converter;
import de.danoeh.antennapod.ui.common.ThemeUtils;
import de.danoeh.antennapod.ui.transcript.TranscriptViewholder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.apache.commons.lang3.ObjectUtils;
import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;
import org.jsoup.internal.StringUtil;

public class TranscriptAdapter extends RecyclerView.Adapter<TranscriptViewholder> {
    private final SegmentClickListener segmentClickListener;
    private final Context context;
    private FeedMedia media;
    private int prevHighlightPosition = -1;
    private int highlightPosition = -1;
    private boolean inMultiselectMode = false;
    private final HashSet<Integer> selectedPositions = new HashSet<>();
    private String searchQuery = "";
    private int activeSearchSegmentIndex = -1;

    public static List<Integer> findMatchingSegmentIndices(@Nullable Transcript transcript, @Nullable String query) {
        if (transcript == null || query == null) {
            return Collections.emptyList();
        }
        String normalized = query.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return Collections.emptyList();
        }
        List<Integer> matches = new ArrayList<>();
        int count = transcript.getSegmentCount();
        for (int i = 0; i < count; i++) {
            TranscriptSegment seg = transcript.getSegmentAt(i);
            String words = seg.getWords() != null ? seg.getWords().toLowerCase(Locale.ROOT) : "";
            String speaker = seg.getSpeaker() != null ? seg.getSpeaker().toLowerCase(Locale.ROOT) : "";
            if (words.contains(normalized) || speaker.contains(normalized)) {
                matches.add(i);
            }
        }
        return matches;
    }

    public void setSearchQuery(@Nullable String query, int activeMatchSegmentIndex) {
        this.searchQuery = query != null ? query.trim().toLowerCase(Locale.ROOT) : "";
        this.activeSearchSegmentIndex = activeMatchSegmentIndex;
        notifyDataSetChanged();
    }

    public TranscriptAdapter(Context context, SegmentClickListener segmentClickListener) {
        this.context = context;
        this.segmentClickListener = segmentClickListener;
    }

    @NonNull
    @Override
    public TranscriptViewholder onCreateViewHolder(@NonNull ViewGroup viewGroup, int viewType) {
        return new TranscriptViewholder(TranscriptItemBinding.inflate(LayoutInflater.from(context), viewGroup, false));
    }

    public void setMedia(FeedMedia media) {
        if (media == null) {
            return;
        }
        this.media = media;
        notifyDataSetChanged();
    }

    public void setMultiselectMode(boolean multiselectMode) {
        if (this.inMultiselectMode == multiselectMode) {
            return;
        }
        this.inMultiselectMode = multiselectMode;
        if (!multiselectMode) {
            selectedPositions.clear();
        }
        notifyDataSetChanged();
    }

    public boolean isMultiselectMode() {
        return inMultiselectMode;
    }

    @Override
    public void onBindViewHolder(@NonNull TranscriptViewholder holder, int position) {
        if (media == null || media.getTranscript() == null) {
            return;
        }

        TranscriptSegment seg = media.getTranscript().getSegmentAt(position);
        holder.viewContent.setOnClickListener(v -> {
            if (segmentClickListener != null)  {
                segmentClickListener.onTranscriptClicked(position, seg);
            }
        });

        holder.viewContent.setOnLongClickListener(v -> {
            if (segmentClickListener != null) {
                segmentClickListener.onTranscriptLongClicked(position, seg);
            }
            return true;
        });

        String timecode = Converter.getDurationStringLong((int) seg.getStartTime());
        CharSequence displayWords = formatSegmentWords(seg.getWords(), position);
        if (!StringUtil.isBlank(seg.getSpeaker())) {
            if (position > 0 && seg.getSpeaker()
                    .equals(media.getTranscript().getSegmentAt(position - 1).getSpeaker())) {
                holder.viewTimecode.setVisibility(View.GONE);
                holder.viewContent.setText(displayWords);
            } else {
                holder.viewTimecode.setVisibility(View.VISIBLE);
                holder.viewTimecode.setText(timecode + " • " + seg.getSpeaker());
                holder.viewContent.setText(displayWords);
            }
        } else {
            Set<String> speakers = media.getTranscript().getSpeakers();
            if (speakers.isEmpty() && (position % 5 == 0)) {
                holder.viewTimecode.setVisibility(View.VISIBLE);
                holder.viewTimecode.setText(timecode);
            } else {
                holder.viewTimecode.setVisibility(View.GONE);
            }
            holder.viewContent.setText(displayWords);
        }

        boolean matchesSearch = segmentMatchesSearch(seg);
        if (inMultiselectMode) {
            highlightViewHolder(holder, selectedPositions.contains(position));
        } else if (matchesSearch) {
            highlightViewHolder(holder, position == activeSearchSegmentIndex || position == highlightPosition);
            holder.viewContent.setAlpha(1.0f);
            holder.viewTimecode.setAlpha(1.0f);
        } else {
            highlightViewHolder(holder, position == highlightPosition);
        }
    }

    private boolean segmentMatchesSearch(TranscriptSegment seg) {
        if (searchQuery.isEmpty()) {
            return false;
        }
        String words = seg.getWords() != null ? seg.getWords().toLowerCase(Locale.ROOT) : "";
        String speaker = seg.getSpeaker() != null ? seg.getSpeaker().toLowerCase(Locale.ROOT) : "";
        return words.contains(searchQuery) || speaker.contains(searchQuery);
    }

    private CharSequence formatSegmentWords(@Nullable String rawWords, int position) {
        String words = rawWords != null ? rawWords : "";
        if (searchQuery.isEmpty() || words.isEmpty()) {
            return words;
        }
        String lower = words.toLowerCase(Locale.ROOT);
        int matchIdx = lower.indexOf(searchQuery);
        if (matchIdx < 0) {
            return words;
        }
        int colorAttr = position == activeSearchSegmentIndex
                ? R.attr.colorPrimaryContainer : R.attr.colorSecondaryContainer;
        int highlightColor = ThemeUtils.getColorFromAttr(context, colorAttr);
        SpannableString spannable = new SpannableString(words);
        while (matchIdx >= 0 && matchIdx < words.length()) {
            int endIdx = Math.min(words.length(), matchIdx + searchQuery.length());
            if (endIdx > matchIdx) {
                spannable.setSpan(new BackgroundColorSpan(highlightColor),
                        matchIdx, endIdx, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            matchIdx = lower.indexOf(searchQuery, endIdx);
        }
        return spannable;
    }

    private void highlightViewHolder(TranscriptViewholder holder, boolean highlight) {
        if (highlight) {
            float density = context.getResources().getDisplayMetrics().density;
            holder.viewContent.setBackgroundColor(SurfaceColors.getColorForElevation(context, 32 * density));
            holder.viewContent.setAlpha(1.0f);
            holder.viewTimecode.setAlpha(1.0f);
            holder.viewContent.setAlpha(1.0f);
        } else {
            holder.viewContent.setBackgroundColor(ContextCompat.getColor(context, android.R.color.transparent));
            holder.viewContent.setAlpha(0.5f);
            holder.viewTimecode.setAlpha(0.5f);
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onEventMainThread(PlaybackPositionEvent event) {
        if (media == null || media.getTranscript() == null) {
            return;
        }
        int index = media.getTranscript().findSegmentIndexBefore(event.getPosition());
        if (index < 0 || index >= media.getTranscript().getSegmentCount()) {
            return;
        }
        if (prevHighlightPosition != highlightPosition) {
            prevHighlightPosition = highlightPosition;
        }
        if (index != highlightPosition) {
            highlightPosition = index;
            if (prevHighlightPosition >= 0) {
                notifyItemChanged(prevHighlightPosition);
            }
            notifyItemChanged(highlightPosition);
        }
    }

    @Override
    public int getItemCount() {
        if (media == null) {
            return 0;
        }

        if (media.getTranscript() == null) {
            return 0;
        }
        return media.getTranscript().getSegmentCount();
    }

    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onAttachedToRecyclerView(recyclerView);
        EventBus.getDefault().register(this);
    }

    @Override
    public void onDetachedFromRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onDetachedFromRecyclerView(recyclerView);
        EventBus.getDefault().unregister(this);
    }

    public void toggleSelection(int pos) {
        if (selectedPositions.contains(pos)) {
            selectedPositions.remove(pos);
        } else {
            selectedPositions.add(pos);
        }
        notifyItemChanged(pos);
    }

    public void selectAll() {
        if (media == null || media.getTranscript() == null) {
            return;
        }
        selectedPositions.clear();
        int count = getItemCount();
        for (int i = 0; i < count; i++) {
            selectedPositions.add(i);
        }
        notifyDataSetChanged();
    }

    public String getSelectedText() {
        if (!inMultiselectMode || media == null || media.getTranscript() == null) {
            return null;
        }
        Transcript transcript = media.getTranscript();
        StringBuilder ss = new StringBuilder();
        String lastSpeaker = null;
        if (selectedPositions.isEmpty()) {
            return "";
        }
        List<Integer> sortedPositions = new ArrayList<>(selectedPositions);
        Collections.sort(sortedPositions);
        int prevIndex = -2;
        for (int index : sortedPositions) {
            if (index < 0 || index >= transcript.getSegmentCount()) {
                continue;
            }
            if (prevIndex != -2 && index != prevIndex + 1) {
                ss.append("\n[...]\n");
            }
            TranscriptSegment seg = transcript.getSegmentAt(index);
            if (!StringUtil.isBlank(seg.getSpeaker())) {
                if (ObjectUtils.notEqual(lastSpeaker, seg.getSpeaker())) {
                    ss.append("\n").append(seg.getSpeaker()).append(" : ");
                    lastSpeaker = seg.getSpeaker();
                }
            } else {
                lastSpeaker = null;
            }
            if (!TextUtils.isEmpty(ss) && ss.charAt(ss.length() - 1) != ' ') {
                ss.append(' ');
            }
            ss.append(seg.getWords());
            prevIndex = index;
        }

        return ss.toString().strip();
    }

    public interface SegmentClickListener {
        void onTranscriptClicked(int position, TranscriptSegment seg);

        void onTranscriptLongClicked(int position, TranscriptSegment seg);
    }
}
