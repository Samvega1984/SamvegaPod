package de.danoeh.antennapod.ui.glide;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.bumptech.glide.Priority;
import com.bumptech.glide.integration.okhttp3.OkHttpStreamFetcher;
import com.bumptech.glide.load.data.DataFetcher;
import com.bumptech.glide.load.model.GlideUrl;
import okhttp3.Call;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

public class ResizingOkHttpStreamFetcher extends OkHttpStreamFetcher {
    private static final String TAG = "ResizingOkHttpStreamFet";
    private static final int MAX_DIMENSIONS = 1500;
    private static final int MAX_FILE_SIZE = 1024 * 1024; // 1 MB

    private FileInputStream stream;
    private File tempIn;
    private File tempOut;
    private volatile boolean cancelled = false;

    public ResizingOkHttpStreamFetcher(Call.Factory client, GlideUrl url) {
        super(client, url);
    }

    @Override
    public void loadData(@NonNull Priority priority, @NonNull DataFetcher.DataCallback<? super InputStream> callback) {
        super.loadData(priority, new DataFetcher.DataCallback<InputStream>() {
            @Override
            public void onDataReady(@Nullable InputStream data) {
                if (data == null || cancelled) {
                    IOUtils.closeQuietly(data);
                    if (data == null) {
                        callback.onDataReady(null);
                    }
                    return;
                }
                boolean copied = false;
                File localIn = null;
                File localOut = null;
                try {
                    localIn = File.createTempFile("resize_", null);
                    synchronized (ResizingOkHttpStreamFetcher.this) {
                        if (cancelled) {
                            FileUtils.deleteQuietly(localIn);
                            IOUtils.closeQuietly(data);
                            return;
                        }
                        tempIn = localIn;
                    }
                    try (OutputStream outputStream = new FileOutputStream(localIn)) {
                        IOUtils.copy(data, outputStream);
                        copied = true;
                    } finally {
                        IOUtils.closeQuietly(data);
                    }

                    if (cancelled) {
                        deleteTempFiles();
                        return;
                    }

                    if (localIn.length() <= MAX_FILE_SIZE) {
                        try {
                            FileInputStream localStream = new FileInputStream(localIn);
                            synchronized (ResizingOkHttpStreamFetcher.this) {
                                if (cancelled) {
                                    IOUtils.closeQuietly(localStream);
                                    deleteTempFiles();
                                    return;
                                }
                                stream = localStream;
                            }
                            callback.onDataReady(localStream); // Just deliver the original, non-scaled image
                        } catch (FileNotFoundException fileNotFoundException) {
                            deleteTempFiles();
                            callback.onLoadFailed(fileNotFoundException);
                        }
                        return;
                    }

                    BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inJustDecodeBounds = true;
                    FileInputStream in = new FileInputStream(localIn);
                    BitmapFactory.decodeStream(in, null, options);
                    IOUtils.closeQuietly(in);

                    if (options.outWidth == -1 || options.outHeight == -1) {
                        throw new IOException("Not a valid image");
                    }
                    double sampleSize = (double) Math.max(options.outHeight, options.outWidth) / MAX_DIMENSIONS;
                    options.inSampleSize = Math.max(1,
                            (int) Math.pow(2d, Math.floor(Math.log(sampleSize) / Math.log(2d))));

                    options.inJustDecodeBounds = false;
                    in = new FileInputStream(localIn);
                    Bitmap bitmap = BitmapFactory.decodeStream(in, null, options);
                    IOUtils.closeQuietly(in);
                    if (bitmap == null) {
                        throw new IOException("Unable to decode image");
                    }

                    localOut = File.createTempFile("resize_", null);
                    synchronized (ResizingOkHttpStreamFetcher.this) {
                        if (cancelled) {
                            bitmap.recycle();
                            FileUtils.deleteQuietly(localOut);
                            deleteTempFiles();
                            return;
                        }
                        tempOut = localOut;
                    }

                    Bitmap.CompressFormat format = Build.VERSION.SDK_INT < 30
                            ? Bitmap.CompressFormat.WEBP : Bitmap.CompressFormat.WEBP_LOSSY;

                    int quality = 100;
                    while (true) {
                        try (FileOutputStream out = new FileOutputStream(localOut)) {
                            bitmap.compress(format, quality, out);
                        }

                        if (localOut.length() > 3 * MAX_FILE_SIZE && quality >= 45) {
                            quality -= 40;
                        } else if (localOut.length() > 2 * MAX_FILE_SIZE && quality >= 25) {
                            quality -= 20;
                        } else if (localOut.length() > MAX_FILE_SIZE && quality >= 15) {
                            quality -= 10;
                        } else if (localOut.length() > MAX_FILE_SIZE && quality >= 10) {
                            quality -= 5;
                        } else {
                            break;
                        }
                    }
                    bitmap.recycle();

                    if (cancelled) {
                        deleteTempFiles();
                        return;
                    }

                    FileInputStream localStream = new FileInputStream(localOut);
                    long originalSize = localIn.length();
                    synchronized (ResizingOkHttpStreamFetcher.this) {
                        if (cancelled) {
                            IOUtils.closeQuietly(localStream);
                            deleteTempFiles();
                            return;
                        }
                        stream = localStream;
                        FileUtils.deleteQuietly(localIn);
                        tempIn = null;
                    }
                    callback.onDataReady(localStream);
                    Log.d(TAG, "Compressed image from " + originalSize / 1024
                            + " to " + localOut.length() / 1024 + " kB (quality: " + quality + "%)");
                } catch (Throwable e) {
                    e.printStackTrace();
                    synchronized (ResizingOkHttpStreamFetcher.this) {
                        if (localOut != null) {
                            FileUtils.deleteQuietly(localOut);
                            if (tempOut == localOut) {
                                tempOut = null;
                            }
                        }
                    }
                    if (!cancelled && copied && localIn != null && localIn.exists() && localIn.length() > 0) {
                        try {
                            FileInputStream localStream = new FileInputStream(localIn);
                            synchronized (ResizingOkHttpStreamFetcher.this) {
                                if (cancelled) {
                                    IOUtils.closeQuietly(localStream);
                                    deleteTempFiles();
                                    return;
                                }
                                stream = localStream;
                            }
                            callback.onDataReady(localStream); // Just deliver the original, non-scaled image
                        } catch (FileNotFoundException fileNotFoundException) {
                            deleteTempFiles();
                            fileNotFoundException.printStackTrace();
                            callback.onLoadFailed(fileNotFoundException);
                        }
                    } else {
                        deleteTempFiles();
                        callback.onLoadFailed(e instanceof Exception ? (Exception) e : new IOException(e));
                    }
                }
            }

            @Override
            public void onLoadFailed(@NonNull Exception e) {
                deleteTempFiles();
                callback.onLoadFailed(e);
            }
        });
    }

    @Override
    public void cancel() {
        cancelled = true;
        super.cancel();
        deleteTempFiles();
    }

    private synchronized void deleteTempFiles() {
        if (tempIn == null || FileUtils.deleteQuietly(tempIn)) {
            tempIn = null;
        }
        if (tempOut == null || FileUtils.deleteQuietly(tempOut)) {
            tempOut = null;
        }
    }

    @Override
    public void cleanup() {
        synchronized (this) {
            cancelled = true;
            IOUtils.closeQuietly(stream);
            stream = null;
            FileUtils.deleteQuietly(tempIn);
            tempIn = null;
            FileUtils.deleteQuietly(tempOut);
            tempOut = null;
        }
        super.cleanup();
    }
}
