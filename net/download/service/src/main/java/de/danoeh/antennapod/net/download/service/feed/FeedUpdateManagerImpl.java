package de.danoeh.antennapod.net.download.service.feed;

import android.content.Context;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.OutOfQuotaPolicy;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import de.danoeh.antennapod.event.FeedUpdateRunningEvent;
import de.danoeh.antennapod.net.common.NetworkUtils;
import de.danoeh.antennapod.event.MessageEvent;
import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedPreferences;
import de.danoeh.antennapod.net.download.service.R;
import de.danoeh.antennapod.net.download.serviceinterface.FeedUpdateManager;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import org.greenrobot.eventbus.EventBus;

import java.util.concurrent.TimeUnit;

public class FeedUpdateManagerImpl extends FeedUpdateManager {
    public static final String WORK_TAG_FEED_UPDATE = "feedUpdate";
    private static final String WORK_ID_FEED_UPDATE = "de.danoeh.antennapod.core.service.FeedUpdateWorker";
    private static final String WORK_ID_FEED_UPDATE_MANUAL = "feedUpdateManual";
    public static final String EXTRA_FEED_ID = "feed_id";
    public static final String EXTRA_FEED_TAG = "feed_tag";
    public static final String EXTRA_NEXT_PAGE = "next_page";
    public static final String EXTRA_EVEN_ON_MOBILE = "even_on_mobile";
    public static final String EXTRA_MANUAL = "manual";
    private static final String TAG = "AutoUpdateManager";
    private static long lastManualRefreshTime = 0;
    private static long lastManualRefreshFeedId = -1;
    private static String lastManualRefreshTag = null;
    private static final long REFRESH_COOLDOWN_MS = 20_000;

    /**
     * Start / restart periodic auto feed refresh
     * @param context Context
     */
    public void restartUpdateAlarm(Context context, boolean replace) {
        if (UserPreferences.isAutoUpdateDisabled()) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_ID_FEED_UPDATE);
        } else {
            PeriodicWorkRequest workRequest = new PeriodicWorkRequest.Builder(
                    FeedUpdateWorker.class, 1, TimeUnit.HOURS)
                    .setConstraints(new Constraints.Builder()
                        .setRequiredNetworkType(UserPreferences.isAllowMobileFeedRefresh()
                            ? NetworkType.CONNECTED : NetworkType.UNMETERED).build())
                    .build();
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_ID_FEED_UPDATE,
                    replace ? ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE
                            : ExistingPeriodicWorkPolicy.KEEP, workRequest);
        }
    }

    public void runOnce(Context context) {
        runOnce(context, null, false);
    }

    public void runOnce(Context context, Feed feed) {
        runOnce(context, feed, false);
    }

    public void runOnce(Context context, Feed feed, boolean nextPage) {
        enqueueManualUpdate(context, feed, null, nextPage);
    }

    @Override
    public void runOnceForTag(Context context, @Nullable String tag) {
        if (tag == null || tag.isEmpty() || FeedPreferences.TAG_ROOT.equals(tag)) {
            runOnce(context);
            return;
        }
        enqueueManualUpdate(context, null, tag, false);
    }

    private void enqueueManualUpdate(Context context, @Nullable Feed feed,
                                     @Nullable String tag, boolean nextPage) {
        lastManualRefreshTime = System.currentTimeMillis();
        lastManualRefreshFeedId = feed != null ? feed.getId() : -1;
        lastManualRefreshTag = tag;
        OneTimeWorkRequest.Builder workRequest = new OneTimeWorkRequest.Builder(FeedUpdateWorker.class)
                .setInitialDelay(0L, TimeUnit.MILLISECONDS)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .addTag(WORK_TAG_FEED_UPDATE);
        if (feed == null || !feed.isLocalFeed()) {
            workRequest.setConstraints(new Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED).build());
        }
        Data.Builder builder = new Data.Builder();
        builder.putBoolean(EXTRA_EVEN_ON_MOBILE, true);
        builder.putBoolean(EXTRA_MANUAL, true);
        if (feed != null) {
            builder.putLong(EXTRA_FEED_ID, feed.getId());
            builder.putBoolean(EXTRA_NEXT_PAGE, nextPage);
        }
        if (tag != null && !tag.isEmpty() && !FeedPreferences.TAG_ROOT.equals(tag)) {
            builder.putString(EXTRA_FEED_TAG, tag);
        }
        workRequest.setInputData(builder.build());
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_ID_FEED_UPDATE_MANUAL,
                ExistingWorkPolicy.REPLACE, workRequest.build());
    }

    public void runOnceOrAsk(@NonNull Context context) {
        runOnceOrAsk(context, null);
    }

    public void runOnceOrAsk(@NonNull Context context, @Nullable Feed feed) {
        runOnceOrAskInternal(context, feed, null);
    }

    @Override
    public void runOnceOrAskForTag(@NonNull Context context, @Nullable String tag) {
        if (tag == null || tag.isEmpty() || FeedPreferences.TAG_ROOT.equals(tag)) {
            runOnceOrAsk(context);
            return;
        }
        runOnceOrAskInternal(context, null, tag);
    }

    private void runOnceOrAskInternal(@NonNull Context context, @Nullable Feed feed, @Nullable String tag) {
        long feedId = feed != null ? feed.getId() : -1;
        boolean sameTag = (tag == null && lastManualRefreshTag == null)
                || (tag != null && tag.equals(lastManualRefreshTag));
        if (System.currentTimeMillis() - lastManualRefreshTime < REFRESH_COOLDOWN_MS
                && lastManualRefreshFeedId == feedId
                && sameTag) {
            EventBus.getDefault().post(new MessageEvent(context.getString(R.string.please_wait_before_refreshing)));
            EventBus.getDefault().postSticky(new FeedUpdateRunningEvent(false));
            return;
        }
        Log.d(TAG, "Run auto update immediately in background.");
        if (feed != null && feed.isLocalFeed()) {
            enqueueManualUpdate(context, feed, tag, false);
        } else if (!NetworkUtils.networkAvailable()) {
            EventBus.getDefault().post(new MessageEvent(context.getString(R.string.download_error_no_connection)));
            EventBus.getDefault().postSticky(new FeedUpdateRunningEvent(false));
        } else if (NetworkUtils.isFeedRefreshAllowed()) {
            enqueueManualUpdate(context, feed, tag, false);
        } else {
            confirmMobileRefresh(context, feed, tag);
        }
    }

    private void confirmMobileRefresh(final Context context, @Nullable Feed feed, @Nullable String tag) {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.feed_refresh_title)
                .setPositiveButton(R.string.confirm_mobile_streaming_button_once,
                        (dialog, which) -> enqueueManualUpdate(context, feed, tag, false))
                .setNeutralButton(R.string.confirm_mobile_streaming_button_always, (dialog, which) -> {
                    UserPreferences.setAllowMobileFeedRefresh(true);
                    enqueueManualUpdate(context, feed, tag, false);
                })
                .setOnCancelListener((d) -> {
                    EventBus.getDefault().postSticky(new FeedUpdateRunningEvent(false));
                })
                .setNegativeButton(R.string.no, (dialog, which) -> {
                    EventBus.getDefault().postSticky(new FeedUpdateRunningEvent(false));
                });
        if (NetworkUtils.isNetworkRestricted() && NetworkUtils.isVpnOverWifi()) {
            builder.setMessage(R.string.confirm_mobile_feed_refresh_dialog_message_vpn);
        } else {
            builder.setMessage(R.string.confirm_mobile_feed_refresh_dialog_message);
        }
        builder.show();
    }
}
