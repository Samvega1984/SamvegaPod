package de.danoeh.antennapod;

import de.danoeh.antennapod.model.feed.Feed;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

@RunWith(RobolectricTestRunner.class)
public class FeedCredentialProviderTest {

    @Test
    public void exactImageUrlMatchTakesPrecedenceOverOrigin() {
        Feed feedA = new Feed("https://shared.example.com/feedA.xml", null, "Feed A", "userA", "passA");
        feedA.setImageUrl("https://shared.example.com/images/a.png");

        Feed feedB = new Feed("https://shared.example.com/feedB.xml", null, "Feed B", "userB", "passB");
        feedB.setImageUrl("https://cdn.example.net/b.png");

        List<Feed> feeds = Arrays.asList(feedA, feedB);

        assertEquals("userB:passB", FeedCredentialProvider.findCredentials("https://cdn.example.net/b.png", feeds));
    }

    @Test
    public void matchesSameOriginAsFeedDownloadUrl() {
        Feed feed = new Feed("https://PODCAST.example.com/rss.xml", null, "Feed", "alice", "secret");
        List<Feed> feeds = Collections.singletonList(feed);

        assertEquals("alice:secret",
                FeedCredentialProvider.findCredentials("https://podcast.example.com/images/cover.png", feeds));
    }

    @Test
    public void doesNotMatchDifferentHostSchemeOrPort() {
        Feed feed = new Feed("https://podcast.example.com/rss.xml", null, "Feed", "alice", "secret");
        List<Feed> feeds = Collections.singletonList(feed);

        assertNull(FeedCredentialProvider.findCredentials("https://other.example.com/images/cover.png", feeds));
        assertNull(FeedCredentialProvider.findCredentials("http://podcast.example.com/images/cover.png", feeds));
        assertNull(FeedCredentialProvider.findCredentials("https://podcast.example.com:8443/images/cover.png", feeds));
    }

    @Test
    public void ignoresFeedsWithoutCredentials() {
        Feed feedWithoutAuth = new Feed("https://podcast.example.com/rss.xml", null, "Feed", null, null);
        feedWithoutAuth.setImageUrl("https://podcast.example.com/images/cover.png");
        Feed feedWithEmptyAuth = new Feed("https://podcast.example.com/rss2.xml", null, "Feed 2", "", "");
        feedWithEmptyAuth.setImageUrl("https://podcast.example.com/images/cover.png");

        List<Feed> feeds = Arrays.asList(feedWithoutAuth, feedWithEmptyAuth);

        assertNull(FeedCredentialProvider.findCredentials("https://podcast.example.com/images/cover.png", feeds));
    }
}
