package de.danoeh.antennapod.playback.service.internal;

import android.content.Context;
import android.net.Uri;
import android.text.TextUtils;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.database.StandaloneDatabaseProvider;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSourceInputStream;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.datasource.cache.CacheDataSource;
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor;
import androidx.media3.datasource.cache.SimpleCache;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.SeekParameters;
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.mp3.Mp3Extractor;
import de.danoeh.antennapod.model.download.ProxyConfig;
import de.danoeh.antennapod.net.common.AntennapodHttpClient;
import de.danoeh.antennapod.net.common.NetworkUtils;
import de.danoeh.antennapod.net.common.UserAgentInterceptor;
import de.danoeh.antennapod.playback.base.MediaItemAdapter;
import de.danoeh.antennapod.playback.service.R;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import de.danoeh.antennapod.ui.chapters.ChapterUtils;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.Proxy;
import java.util.Collections;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@OptIn(markerClass = UnstableApi.class)
public class ExoPlayerUtils {
    private static final String TAG = "ExoPlayerUtils";
    private static volatile SimpleCache simpleCache;

    static boolean isProxyEnabled(@Nullable ProxyConfig proxyConfig) {
        return proxyConfig != null
                && proxyConfig.type != Proxy.Type.DIRECT
                && !TextUtils.isEmpty(proxyConfig.host);
    }

    @OptIn(markerClass = UnstableApi.class)
    public static ExoPlayer buildPlayer(Context context) {
        if (simpleCache == null) {
            simpleCache = new SimpleCache(new File(context.getCacheDir(), "streaming"),
                    new LeastRecentlyUsedCacheEvictor(100 * 1024 * 1024),
                    new StandaloneDatabaseProvider(context));
        }
        ApMediaSourceFactory mediaSourceFactory = new ApMediaSourceFactory(context, simpleCache);
        ChapterUtils.setCachedStreamOpener(mediaSourceFactory.createCachedStreamOpener());
        return new ExoPlayer.Builder(context)
                .setLoadControl(new DefaultLoadControl.Builder()
                        .setBufferDurationsMs(
                                (int) TimeUnit.HOURS.toMillis(1),
                                (int) TimeUnit.HOURS.toMillis(3),
                                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS)
                        .setBackBuffer((int) TimeUnit.MINUTES.toMillis(5), true)
                        .build())
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                        .build(), true)
                .setMediaSourceFactory(mediaSourceFactory)
                .setSeekParameters(SeekParameters.EXACT)
                .setHandleAudioBecomingNoisy(UserPreferences.isPauseOnHeadsetDisconnect())
                .build();
    }

    public static void releaseCache() {
        ChapterUtils.setCachedStreamOpener(null);
        if (simpleCache != null) {
            simpleCache.release();
            simpleCache = null;
        }
    }

    public static String translateErrorReason(@NonNull PlaybackException error, Context context) {
        if (NetworkUtils.wasDownloadBlocked(error)) {
            return context.getString(R.string.download_error_blocked);
        }

        Throwable cause = error.getCause();
        if (cause instanceof HttpDataSource.HttpDataSourceException) {
            if (cause.getCause() != null) {
                cause = cause.getCause();
            }
        }
        if (cause != null && "Source error".equals(cause.getMessage())) {
            cause = cause.getCause();
        }
        if (cause != null && cause.getMessage() != null) {
            return cause.getMessage();
        } else if (error.getMessage() != null && cause != null) {
            return error.getMessage() + ": " + cause.getClass().getSimpleName();
        } else {
            return "Unknown error";
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    public static class ApMediaSourceFactory implements MediaSource.Factory {
        private LoadErrorHandlingPolicy loadErrorHandlingPolicy;
        private DrmSessionManagerProvider drmSessionManagerProvider;
        private final DefaultExtractorsFactory extractorsFactory;
        private final DefaultMediaSourceFactory defaultFactory;
        private final Context context;
        private final SimpleCache simpleCache;
        private final ConcurrentHashMap<String, String> redirectCache = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, ConsistentRangeHttpDataSource.StreamVersion> versionCache =
                new ConcurrentHashMap<>();
        private OkHttpClient proxyHttpClient;
        private ProxyConfig cachedProxyConfig;

        public ApMediaSourceFactory(Context context, SimpleCache simpleCache) {
            super();
            this.context = context;
            this.simpleCache = simpleCache;
            this.extractorsFactory = new DefaultExtractorsFactory();
            this.extractorsFactory.setConstantBitrateSeekingEnabled(true);
            this.extractorsFactory.setMp3ExtractorFlags(Mp3Extractor.FLAG_DISABLE_ID3_METADATA);
            this.defaultFactory = new DefaultMediaSourceFactory(context, extractorsFactory);
        }

        @NonNull
        @Override
        public MediaSource.Factory setDrmSessionManagerProvider(
                @NonNull DrmSessionManagerProvider drmSessionManagerProvider) {
            this.drmSessionManagerProvider = drmSessionManagerProvider;
            return this;
        }

        @NonNull
        @Override
        public MediaSource.Factory setLoadErrorHandlingPolicy(@NonNull LoadErrorHandlingPolicy policy) {
            this.loadErrorHandlingPolicy = policy;
            return this;
        }

        @NonNull
        @Override
        public MediaSource createMediaSource(@NonNull MediaItem mediaItem) {
            defaultFactory.setDataSourceFactory(buildDataSourceFactory(mediaItem));
            if (loadErrorHandlingPolicy != null) {
                defaultFactory.setLoadErrorHandlingPolicy(loadErrorHandlingPolicy);
            }
            if (drmSessionManagerProvider != null) {
                defaultFactory.setDrmSessionManagerProvider(drmSessionManagerProvider);
            }
            return defaultFactory.createMediaSource(mediaItem);
        }

        private DataSource.Factory buildDataSourceFactory(MediaItem mediaItem) {
            String authHeader = mediaItem.requestMetadata.extras != null
                    ? mediaItem.requestMetadata.extras.getString(
                            MediaItemAdapter.KEY_AUTHORIZATION_HEADER)
                    : null;
            DataSource.Factory upstreamFactory = buildUpstreamDataSourceFactory(authHeader);
            String uri = mediaItem.localConfiguration != null
                    ? mediaItem.localConfiguration.uri.toString() : "";
            if (uri.startsWith("http")) {
                return new CacheDataSource.Factory()
                        .setCache(simpleCache)
                        .setUpstreamDataSourceFactory(upstreamFactory);
            }
            return upstreamFactory;
        }

        private DataSource.Factory buildUpstreamDataSourceFactory(@Nullable String authHeader) {
            ProxyConfig proxyConfig = UserPreferences.getProxyConfig();
            HttpDataSource.Factory httpDataSourceFactory;
            if (isProxyEnabled(proxyConfig)) {
                httpDataSourceFactory = new ProxyOkHttpDataSource.Factory(getProxyHttpClient(proxyConfig))
                        .setUserAgent(UserAgentInterceptor.USER_AGENT);
            } else {
                httpDataSourceFactory = new DefaultHttpDataSource.Factory()
                        .setUserAgent(UserAgentInterceptor.USER_AGENT)
                        .setAllowCrossProtocolRedirects(true)
                        .setKeepPostFor302Redirects(true);
            }
            if (authHeader != null) {
                httpDataSourceFactory.setDefaultRequestProperties(
                        Collections.singletonMap("Authorization", authHeader));
            }
            HttpDataSource.Factory consistentHttpFactory = new ConsistentRangeHttpDataSource.Factory(
                    httpDataSourceFactory,
                    redirectCache,
                    versionCache,
                    cacheKey -> {
                        try {
                            simpleCache.removeResource(cacheKey);
                        } catch (Exception e) {
                            Log.w(TAG, "Failed to evict stale cache entry: " + cacheKey, e);
                        }
                    });
            return new DefaultDataSource.Factory(context, consistentHttpFactory);
        }

        private synchronized OkHttpClient getProxyHttpClient(ProxyConfig proxyConfig) {
            if (proxyHttpClient == null || !proxyConfigEquals(cachedProxyConfig, proxyConfig)) {
                proxyHttpClient = AntennapodHttpClient.newBuilder()
                        .protocols(Collections.singletonList(Protocol.HTTP_1_1))
                        .cache(null)
                        .build();
                cachedProxyConfig = proxyConfig;
            }
            return proxyHttpClient;
        }

        private static boolean proxyConfigEquals(@Nullable ProxyConfig a, @Nullable ProxyConfig b) {
            if (a == b) {
                return true;
            }
            if (a == null || b == null) {
                return false;
            }
            return a.type == b.type
                    && a.port == b.port
                    && Objects.equals(a.host, b.host)
                    && Objects.equals(a.username, b.username)
                    && Objects.equals(a.password, b.password);
        }

        ChapterUtils.CachedStreamOpener createCachedStreamOpener() {
            return new ChapterUtils.CachedStreamOpener() {
                @Override
                public InputStream open(String url) throws IOException {
                    CacheDataSource.Factory factory = new CacheDataSource.Factory().setCache(simpleCache);
                    if (NetworkUtils.isInitialized() && !NetworkUtils.isStreamingAllowed()) {
                        factory.setUpstreamDataSourceFactory(null).setCacheWriteDataSinkFactory(null);
                    } else {
                        factory.setUpstreamDataSourceFactory(buildUpstreamDataSourceFactory(null));
                    }
                    DataSourceInputStream stream = new DataSourceInputStream(
                            factory.createDataSource(), new DataSpec(Uri.parse(url)));
                    stream.open();
                    return stream;
                }

                @Override
                public boolean isCached(String url) {
                    try {
                        return simpleCache.getCachedLength(url, 0, 1) > 0;
                    } catch (Exception e) {
                        return false;
                    }
                }
            };
        }

        @NonNull
        @Override
        public int[] getSupportedTypes() {
            return defaultFactory.getSupportedTypes();
        }
    }
}
