package de.danoeh.antennapod.net.download.service.episode.autodownload;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class AutomaticDownloadAlgorithmTest {

    @Test
    public void unlimitedCacheReturnsAllAutoDownloadableEpisodes() {
        assertEquals(5, AutomaticDownloadAlgorithm.computeEpisodeSpaceLeft(true, -1, 100, 0, 5));
        assertEquals(0, AutomaticDownloadAlgorithm.computeEpisodeSpaceLeft(true, -1, 10, 0, 0));
    }

    @Test
    public void clampsNegativeSpaceLeftToZero() {
        assertEquals(0, AutomaticDownloadAlgorithm.computeEpisodeSpaceLeft(false, 5, 10, 2, 4));
    }

    @Test
    public void neverExceedsAutoDownloadableEpisodes() {
        assertEquals(3, AutomaticDownloadAlgorithm.computeEpisodeSpaceLeft(false, 20, 5, 2, 3));
        assertEquals(3, AutomaticDownloadAlgorithm.computeEpisodeSpaceLeft(false, 10, 10, 4, 3));
        assertEquals(2, AutomaticDownloadAlgorithm.computeEpisodeSpaceLeft(false, 10, 10, 2, 5));
    }
}
