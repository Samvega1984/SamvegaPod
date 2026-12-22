package de.danoeh.antennapod.ui.screen.playback;

import de.danoeh.antennapod.model.feed.Transcript;
import de.danoeh.antennapod.model.feed.TranscriptSegment;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;

public class TranscriptSearchTest {

    @Test
    public void findsMatchesCaseInsensitivelyAcrossWordsAndSpeakers() {
        Transcript transcript = new Transcript();
        transcript.addSegment(new TranscriptSegment(0, 5_000, "Welcome to the show", "Alice"));
        transcript.addSegment(new TranscriptSegment(5_000, 10_000, "Today we discuss Podcasts", "Bob"));
        transcript.addSegment(new TranscriptSegment(10_000, 15_000, "Great topic indeed", "alice"));

        assertEquals(Arrays.asList(0, 2), TranscriptAdapter.findMatchingSegmentIndices(transcript, "ALICE"));
        assertEquals(Collections.singletonList(1), TranscriptAdapter.findMatchingSegmentIndices(transcript, "podcast"));
        assertEquals(Collections.emptyList(), TranscriptAdapter.findMatchingSegmentIndices(transcript, "missing"));
        assertEquals(Collections.emptyList(), TranscriptAdapter.findMatchingSegmentIndices(transcript, "   "));
        assertEquals(Collections.emptyList(), TranscriptAdapter.findMatchingSegmentIndices(null, "alice"));
    }
}
