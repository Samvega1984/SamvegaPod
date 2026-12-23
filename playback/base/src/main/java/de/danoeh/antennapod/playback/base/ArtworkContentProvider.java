package de.danoeh.antennapod.playback.base;

import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.bumptech.glide.Glide;
import com.bumptech.glide.request.FutureTarget;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.concurrent.TimeUnit;

public class ArtworkContentProvider extends ContentProvider {
    public static final String PATH_IMAGE = "image";
    public static final String PARAM_URL = "url";

    @Nullable
    public static Uri buildArtworkUri(@NonNull Context context, @Nullable String sourceUrl) {
        if (!isSupportedHttpUrl(sourceUrl)) {
            return null;
        }
        return new Uri.Builder()
                .scheme(ContentResolver.SCHEME_CONTENT)
                .authority(context.getPackageName() + ".artwork")
                .appendPath(PATH_IMAGE)
                .appendQueryParameter(PARAM_URL, sourceUrl)
                .build();
    }

    private static boolean isSupportedHttpUrl(@Nullable String url) {
        if (TextUtils.isEmpty(url)) {
            return false;
        }
        Uri parsed = Uri.parse(url);
        String scheme = parsed.getScheme();
        return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
    }

    private boolean isValidArtworkUri(@Nullable Uri uri) {
        if (uri == null) {
            return false;
        }
        if (uri.getPathSegments().size() != 1 || !PATH_IMAGE.equals(uri.getPathSegments().get(0))) {
            return false;
        }
        return isSupportedHttpUrl(uri.getQueryParameter(PARAM_URL));
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Nullable
    @Override
    public String getType(@NonNull Uri uri) {
        return isValidArtworkUri(uri) ? "image/*" : null;
    }

    @Nullable
    @Override
    public ParcelFileDescriptor openFile(@NonNull Uri uri, @NonNull String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) {
            throw new SecurityException("Only read mode is allowed");
        }
        if (!isValidArtworkUri(uri)) {
            throw new FileNotFoundException("Invalid artwork URI");
        }
        Context context = getContext();
        if (context == null) {
            throw new FileNotFoundException("Provider context unavailable");
        }
        String url = uri.getQueryParameter(PARAM_URL);
        File file = fetchFromGlide(context, url, true, 2);
        if (file == null || !file.exists()) {
            file = fetchFromGlide(context, url, false, 5);
        }
        if (file == null || !file.exists()) {
            throw new FileNotFoundException("Artwork unavailable");
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Nullable
    private File fetchFromGlide(@NonNull Context context, @NonNull String url,
                                boolean cacheOnly, long timeoutSeconds) {
        FutureTarget<File> future = null;
        try {
            future = Glide.with(context)
                    .downloadOnly()
                    .onlyRetrieveFromCache(cacheOnly)
                    .load(url)
                    .submit();
            return future.get(timeoutSeconds, TimeUnit.SECONDS);
        } catch (Exception e) {
            if (future != null) {
                Glide.with(context).clear(future);
            }
            return null;
        }
    }

    @Nullable
    @Override
    public Cursor query(@NonNull Uri uri, @Nullable String[] projection, @Nullable String selection,
                        @Nullable String[] selectionArgs, @Nullable String sortOrder) {
        return null;
    }

    @Nullable
    @Override
    public Uri insert(@NonNull Uri uri, @Nullable ContentValues values) {
        return null;
    }

    @Override
    public int delete(@NonNull Uri uri, @Nullable String selection, @Nullable String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(@NonNull Uri uri, @Nullable ContentValues values,
                      @Nullable String selection, @Nullable String[] selectionArgs) {
        return 0;
    }
}
