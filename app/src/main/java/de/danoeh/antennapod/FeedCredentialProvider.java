package de.danoeh.antennapod;

import android.text.TextUtils;
import androidx.annotation.Nullable;
import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedPreferences;
import de.danoeh.antennapod.net.common.BasicAuthorizationInterceptor;
import de.danoeh.antennapod.storage.database.DBReader;
import okhttp3.HttpUrl;

import java.util.List;

public class FeedCredentialProvider implements BasicAuthorizationInterceptor.CredentialProvider {
    @Nullable
    @Override
    public String getCredentials(String url) {
        return findCredentials(url, DBReader.getFeedList());
    }

    @Nullable
    static String findCredentials(String url, List<Feed> feeds) {
        if (TextUtils.isEmpty(url)) {
            return null;
        }
        HttpUrl target = HttpUrl.parse(url);
        if (target == null) {
            return null;
        }
        for (Feed feed : feeds) {
            FeedPreferences prefs = feed.getPreferences();
            if (!hasCredentials(prefs)) {
                continue;
            }
            if (url.equals(feed.getImageUrl())) {
                return formatCredentials(prefs);
            }
        }
        for (Feed feed : feeds) {
            FeedPreferences prefs = feed.getPreferences();
            if (!hasCredentials(prefs)) {
                continue;
            }
            if (matchesOrigin(target, feed.getDownloadUrl()) || matchesOrigin(target, feed.getImageUrl())) {
                return formatCredentials(prefs);
            }
        }
        return null;
    }

    private static boolean hasCredentials(@Nullable FeedPreferences prefs) {
        return prefs != null
                && (!TextUtils.isEmpty(prefs.getUsername()) || !TextUtils.isEmpty(prefs.getPassword()));
    }

    private static String formatCredentials(FeedPreferences prefs) {
        String username = prefs.getUsername() != null ? prefs.getUsername() : "";
        String password = prefs.getPassword() != null ? prefs.getPassword() : "";
        return username + ":" + password;
    }

    private static boolean matchesOrigin(HttpUrl target, @Nullable String candidateUrl) {
        if (TextUtils.isEmpty(candidateUrl)) {
            return false;
        }
        HttpUrl candidate = HttpUrl.parse(candidateUrl);
        return candidate != null
                && target.scheme().equals(candidate.scheme())
                && target.host().equalsIgnoreCase(candidate.host())
                && target.port() == candidate.port();
    }
}
