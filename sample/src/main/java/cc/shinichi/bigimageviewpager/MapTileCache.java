package cc.shinichi.bigimageviewpager;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Short-lived, lossless random access to one map. Nothing here writes to disk. */
final class MapTileCache {
    static final int EDGE = 768;
    private static final long LIMIT = Math.min(24L << 20, Runtime.getRuntime().maxMemory() / 12);
    private static final ExecutorService BUILDER = Executors.newSingleThreadExecutor();

    private final int width, height;
    private final PngBands png = new PngBands();
    private final CountDownLatch indexed = new CountDownLatch(1);
    private volatile boolean indexingJpeg;
    private volatile JpegBands jpeg;
    private volatile boolean closed;

    private MapTileCache(int width, int height) {
        this.width = width;
        this.height = height;
    }

    static MapTileCache prepare(File file, int width, int height) {
        long pixels = (long) width * height;
        if (pixels < 12_000_000L || pixels > 300_000_000L || Math.max(width, height) > 32768) return null;
        MapTileCache cache = new MapTileCache(width, height);
        BUILDER.execute(() -> cache.build(file));
        return cache;
    }

    private void build(File file) {
        if (closed) return;
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        long start = SystemClock.elapsedRealtime();
        long bytes = 0;
        try {
            BitmapFactory.Options info = new BitmapFactory.Options();
            info.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), info);
            if (info.outWidth != width || info.outHeight != height) return;
            if ("image/png".equals(info.outMimeType)) bytes = png.build(file, width, height, LIMIT);
            else if ("image/jpeg".equals(info.outMimeType)) {
                indexingJpeg = true;
                jpeg = JpegBands.index(file, width, height, LIMIT, () -> closed);
                if (jpeg != null) bytes = file.length();
            }
        } catch (Exception | OutOfMemoryError error) {
            if (!closed) Log.w("MapTiles", "Using the original map", error);
        } finally {
            if (closed) jpeg = null;
            indexingJpeg = false;
            indexed.countDown();
            if (BuildConfig.DEBUG) Log.i("MapTiles", file.getName() + " bytes=" + bytes
                    + " ms=" + (SystemClock.elapsedRealtime() - start) + " closed=" + closed);
        }
    }

    void close() {
        closed = true;
        indexed.countDown();
        png.close();
        jpeg = null;
    }

    boolean covers(Rect rect) {
        return !closed && (jpeg != null || png.covers(rect.bottom));
    }

    Bitmap read(Rect rect, int sample) {
        if (closed) return null;
        try {
            // Never delay the overview. Give a detail request a chance to use the
            // index when zooming just before the initial scan finishes.
            if (indexingJpeg && rect.height() < height) indexed.await(180, TimeUnit.MILLISECONDS);
            JpegBands ready = jpeg;
            return ready == null ? png.read(rect, sample) : ready.read(rect, sample);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } catch (RuntimeException | OutOfMemoryError error) {
            return null;
        }
    }
}
