package de.danoeh.antennapod.net.sync.service;

import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.net.sync.serviceinterface.EpisodeAction;
import de.danoeh.antennapod.net.sync.serviceinterface.SyncProviderType;
import de.danoeh.antennapod.storage.preferences.SynchronizationSettings;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class SynchronizationQueueImplTest {
    private List<EpisodeAction> recordedActions;
    private SynchronizationQueueImpl queue;

    @Before
    public void setUp() {
        SynchronizationSettings.init(RuntimeEnvironment.getApplication());
        SynchronizationSettings.setSelectedSyncProvider(SyncProviderType.GPODDER_NET.getIdentifier());
        recordedActions = new ArrayList<>();
        queue = new SynchronizationQueueImpl(RuntimeEnvironment.getApplication()) {
            @Override
            public void enqueueEpisodeAction(EpisodeAction action) {
                recordedActions.add(action);
            }
        };
    }

    @After
    public void tearDown() {
        SynchronizationSettings.setSelectedSyncProvider(null);
    }

    private FeedMedia createMedia(String feedUrl, int feedState, int positionMs, int durationMs) {
        Feed feed = new Feed(feedUrl, null, "Test Feed");
        feed.setState(feedState);
        FeedItem item = new FeedItem(1, "Episode 1", "guid-1", "https://example.com/ep1",
                null, FeedItem.UNPLAYED, feed);
        FeedMedia media = new FeedMedia(item, "https://example.com/ep1.mp3", 0, "audio/mpeg");
        media.setPosition(positionMs);
        media.setDuration(durationMs);
        item.setMedia(media);
        return media;
    }

    @Test
    public void enqueuesCompletedPlayActionWithNegativeStartPosition() throws JSONException {
        FeedMedia media = createMedia("https://example.com/feed.xml", Feed.STATE_SUBSCRIBED, 0, 120_000);

        queue.enqueueEpisodePlayed(media, -1, true);

        assertEquals(1, recordedActions.size());
        EpisodeAction action = recordedActions.get(0);
        JSONObject json = action.writeToJsonObject();
        assertEquals(EpisodeAction.PLAY, action.getAction());
        assertEquals(120, json.getInt("started"));
        assertEquals(120, action.getPosition());
        assertEquals(120, json.getInt("total"));
    }

    @Test
    public void enqueuesCompletedPlayActionWithExplicitStartPosition() throws JSONException {
        FeedMedia media = createMedia("https://example.com/feed.xml", Feed.STATE_SUBSCRIBED, 15_000, 120_000);

        queue.enqueueEpisodePlayed(media, 15_000, true);

        assertEquals(1, recordedActions.size());
        EpisodeAction action = recordedActions.get(0);
        JSONObject json = action.writeToJsonObject();
        assertEquals(EpisodeAction.PLAY, action.getAction());
        assertEquals(15, json.getInt("started"));
        assertEquals(120, action.getPosition());
        assertEquals(120, json.getInt("total"));
    }

    @Test
    public void skipsIncompleteActionWithNegativeOrNotAdvancedStartPosition() {
        FeedMedia media = createMedia("https://example.com/feed.xml", Feed.STATE_SUBSCRIBED, 10_000, 120_000);

        queue.enqueueEpisodePlayed(media, -1, false);
        queue.enqueueEpisodePlayed(media, 20_000, false);

        assertTrue(recordedActions.isEmpty());
    }

    @Test
    public void ignoresNullMediaLocalFeedAndUnsubscribedFeed() {
        queue.enqueueEpisodePlayed(null, -1, true);

        FeedMedia localMedia = createMedia(Feed.PREFIX_LOCAL_FOLDER + "local", Feed.STATE_SUBSCRIBED, 0, 120_000);
        queue.enqueueEpisodePlayed(localMedia, -1, true);

        FeedMedia unsubscribedMedia = createMedia(
                "https://example.com/feed.xml", Feed.STATE_NOT_SUBSCRIBED, 0, 120_000);
        queue.enqueueEpisodePlayed(unsubscribedMedia, -1, true);

        assertTrue(recordedActions.isEmpty());
    }
}
