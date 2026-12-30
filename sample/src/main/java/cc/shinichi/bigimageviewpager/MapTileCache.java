package cc.shinichi.bigimageviewpager;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Process;
import android.system.Os;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import ar.com.hjg.pngj.FilterType;
import ar.com.hjg.pngj.ImageInfo;
import ar.com.hjg.pngj.ImageLineByte;
import ar.com.hjg.pngj.PngReaderByte;
import ar.com.hjg.pngj.PngWriter;

/**
 * An optional, disposable index of independently decodable PNG tiles. The original
 * is always authoritative. Nothing in this class runs on the UI thread.
 */
final class MapTileCache {
    static final int EDGE = 768;
    private static final String ROOT = "map-tiles-v1";
    private static final long TOTAL = 160L << 20;
    private static final long PER_FILE = 80L << 20;
    private static final ExecutorService BUILDER = Executors.newSingleThreadExecutor();
    private static final Map<String, MapTileCache> pending = new HashMap<>();
    // Only the most recently opened map may retain a validation bitmap while indexing.
    private static volatile Preview interim;
    private final File source, directory;
    private final int width, height;
    private long written;

    private MapTileCache(File source, File directory, int width, int height) {
        this.source = source;
        this.directory = directory;
        this.width = width;
        this.height = height;
    }

    private static String key(File file) throws Exception {
        // Atomic map replacement changes the inode even when time and size happen to match.
        return file.getName() + "-" + Os.stat(file.getPath()).st_ino + "-" + file.length() + "-" + file.lastModified();
    }

    private static boolean supported(int width, int height) {
        long pixels = (long) width * height;
        return pixels >= 12_000_000L && pixels <= 300_000_000L && Math.max(width, height) <= 32768;
    }

    static boolean indexed(File cacheDir, File source) {
        if (!source.isFile()) return false;
        try {
            return new File(new File(new File(cacheDir, ROOT), key(source)), "ready").isFile();
        } catch (Exception ignored) { return false; }
    }

    static int previewSample(int width, int height) {
        // Limit the temporary bitmap to 10% of the heap even for 32-bit RGBA input.
        long budget = supported(width, height) ? Math.min(12_500_000L, Runtime.getRuntime().maxMemory() / 40) : 65_536L;
        int sample = 2;
        while ((long) width * height / sample / sample > budget) sample *= 2;
        return sample;
    }

    static MapTileCache prepare(File cacheDir, File source, int width, int height) {
        if (!supported(width, height)) return null;
        try {
            File root = new File(cacheDir, ROOT);
            String name = key(source);
            File dir = new File(root, name);
            String path = dir.getPath();
            MapTileCache cache = new MapTileCache(source, dir, width, height);
            if (cache.complete()) {
                dir.setLastModified(System.currentTimeMillis());
                return cache;
            }
            synchronized (pending) {
                MapTileCache building = pending.get(path);
                if (building != null) return building;
                pending.put(path, cache);
                BUILDER.execute(() -> {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                    try {
                        if (!cache.complete() && source.isFile() && name.equals(key(source))) cache.build();
                    } catch (Exception | OutOfMemoryError error) {
                        Log.w("MapTiles", "Using original map", error);
                    } finally {
                        synchronized (pending) {
                            pending.remove(path);
                            if (interim != null && interim.cache == cache) interim = null;
                        }
                    }
                });
            }
            return cache;
        } catch (Exception ignored) {
            return null;
        }
    }

    private boolean complete() { return new File(directory, "ready").isFile(); }

    // During the first few seconds, serve the overview and moderate zoom levels from
    // a single sampled decode. The builder releases it when full-resolution tiles are ready.
    private static final class Preview {
        final MapTileCache cache;
        final Bitmap bitmap;
        final int sample;

        Preview(MapTileCache cache, Bitmap bitmap, int sample) {
            this.cache = cache;
            this.bitmap = bitmap;
            this.sample = sample;
        }
    }

    void preview(Bitmap bitmap, int sample) {
        synchronized (pending) {
            if (pending.get(directory.getPath()) == this) interim = new Preview(this, bitmap, sample);
        }
    }

    int initialSample(Rect rect, int sample) {
        return isOverview(rect, sample) && !complete() ? Math.min(sample, previewSample(width, height)) : sample;
    }

    private File tile(int x, int y) { return new File(directory, x + "-" + y + ".png"); }

    private boolean isOverview(Rect rect, int sample) {
        return sample > 1 && rect.width() == width && rect.height() == height;
    }

    // A full PNG scan can take longer than reading all the visible close-up tiles combined.
    void rememberOverview(Rect rect, int sample, Bitmap bitmap) {
        if (!isOverview(rect, sample) || !directory.isDirectory()) return;
        File temp = new File(directory, "overview.part");
        try {
            try (FileOutputStream out = new FileOutputStream(temp)) {
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) return;
            }
            if (temp.length() <= 4L << 20) temp.renameTo(new File(directory, "overview-" + sample + ".png"));
        } catch (IOException | RuntimeException ignored) {
            // The OS may evict a cache at any time.
        } finally { temp.delete(); }
    }

    /** A missing, evicted or unsupported cache must never make the user re-download. */
    Bitmap read(Rect rect, int sample) {
        if (isOverview(rect, sample)) {
            File file = new File(directory, "overview-" + sample + ".png");
            if (file.isFile()) {
                Bitmap overview = BitmapFactory.decodeFile(file.getPath());
                if (overview != null) return overview;
            }
        }
        Bitmap output = null;
        try {
            Preview preview = interim;
            if (preview != null && preview.cache == this && sample >= preview.sample) {
                output = Bitmap.createBitmap((rect.width() + sample - 1) / sample,
                        (rect.height() + sample - 1) / sample, Bitmap.Config.ARGB_8888);
                int step = preview.sample;
                Rect crop = new Rect(rect.left / step, rect.top / step,
                        Math.min(preview.bitmap.getWidth(), (rect.right + step - 1) / step),
                        Math.min(preview.bitmap.getHeight(), (rect.bottom + step - 1) / step));
                new Canvas(output).drawBitmap(preview.bitmap, crop, new Rect(0, 0, output.getWidth(), output.getHeight()),
                        new Paint(Paint.FILTER_BITMAP_FLAG));
                rememberOverview(rect, sample, output);
                return output;
            }
            if (sample > 16) return null;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            if (sample == 1 && rect.left % EDGE == 0 && rect.top % EDGE == 0
                    && rect.width() <= EDGE && rect.height() <= EDGE) {
                File path = tile(rect.left, rect.top);
                if (!path.isFile()) return null;
                output = BitmapFactory.decodeFile(path.getPath(), options);
                if (output == null || (output.getWidth() == rect.width() && output.getHeight() == rect.height())) return output;
                output.recycle();
            }
            // A complete band is usable while the rest of the image is still being indexed.
            if (!complete() && !tile((rect.right - 1) / EDGE * EDGE, (rect.bottom - 1) / EDGE * EDGE).isFile()) {
                return null;
            }
            output = Bitmap.createBitmap((rect.width() + sample - 1) / sample,
                    (rect.height() + sample - 1) / sample, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(output);
            for (int y = rect.top / EDGE * EDGE; y < rect.bottom; y += EDGE) {
                for (int x = rect.left / EDGE * EDGE; x < rect.right; x += EDGE) {
                    File file = tile(x, y);
                    Bitmap part = file.isFile() ? BitmapFactory.decodeFile(file.getPath(), options) : null;
                    if (part == null) {
                        output.recycle();
                        return null;
                    }
                    canvas.drawBitmap(part, (x - rect.left) / (float) sample, (y - rect.top) / (float) sample, null);
                    part.recycle();
                }
            }
            rememberOverview(rect, sample, output);
            return output;
        } catch (RuntimeException | OutOfMemoryError error) {
            if (output != null) output.recycle();
            return null;
        }
    }

    private void build() throws Exception {
        File root = directory.getParentFile();
        if (root == null || (!root.isDirectory() && !root.mkdirs()) || root.getUsableSpace() < TOTAL) return;
        BitmapFactory.Options info = new BitmapFactory.Options();
        info.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(source.getPath(), info);
        boolean png = "image/png".equals(info.outMimeType);
        if (!png && !"image/jpeg".equals(info.outMimeType)) return;
        prune(root, TOTAL);
        if (!directory.isDirectory() && !directory.mkdirs()) return;
        try {
            if (png) buildPng();
            else buildJpeg();
            if (written > 0 && directory.getName().equals(key(source))) {
                new File(directory, "ready").createNewFile();
                prune(root, TOTAL);
            }
        } finally {
            if (!complete()) remove(directory);
        }
    }

    // One scanline pass, including for maps much larger than the Android heap.
    private void buildPng() throws IOException {
        PngReaderByte reader = new PngReaderByte(source);
        try {
            ImageInfo input = reader.imgInfo;
            if (input.bitDepth != 8 || input.indexed || input.greyscale || reader.interlaced
                    || input.cols != width || input.rows != height) return;
            int columns = (width + EDGE - 1) / EDGE;
            for (int y = 0; y < height; y += EDGE) {
                PngWriter[] writers = new PngWriter[columns];
                ImageLineByte[] rows = new ImageLineByte[columns];
                int band = Math.min(EDGE, height - y);
                try {
                    for (int i = 0; i < columns; i++) {
                        ImageInfo out = new ImageInfo(Math.min(EDGE, width - EDGE * i), band, 8, input.alpha);
                        rows[i] = new ImageLineByte(out);
                        writers[i] = new PngWriter(tempTile(i * EDGE, y), out, true);
                        writers[i].setFilterType(FilterType.FILTER_NONE);
                        writers[i].setCompLevel(1);
                    }
                    for (int j = 0; j < band; j++) {
                        byte[] row = reader.readRowByte().getScanlineByte();
                        for (int i = 0; i < columns; i++) {
                            byte[] part = rows[i].getScanlineByte();
                            System.arraycopy(row, i * EDGE * input.channels, part, 0, part.length);
                            writers[i].writeRow(rows[i]);
                        }
                    }
                    for (int i = 0; i < columns; i++) {
                        writers[i].end();
                        publish(i * EDGE, y);
                    }
                } finally {
                    for (PngWriter writer : writers) if (writer != null) writer.close();
                }
            }
            reader.end();
        } finally {
            reader.close();
        }
    }

    @SuppressWarnings("deprecation")
    private void buildJpeg() throws IOException {
        // Decode a horizontal band once, not once per column. Keep allocations bounded.
        if ((long) width * EDGE * 4 > Math.min(48L << 20, Runtime.getRuntime().maxMemory() / 8)) return;
        BitmapRegionDecoder decoder = BitmapRegionDecoder.newInstance(source.getPath(), false);
        try {
            // The centre is the most likely first zoom target.
            int rows = (height + EDGE - 1) / EDGE;
            for (int i = 0; i < rows; i++) {
                int y = (rows / 2 + (i % 2 == 0 ? i / 2 : -(i + 1) / 2)) * EDGE;
                Bitmap band = decoder.decodeRegion(new Rect(0, y, width, Math.min(height, y + EDGE)), null);
                if (band == null) throw new IOException("Cannot decode tile band");
                try {
                    for (int x = 0; x < width; x += EDGE) {
                        Bitmap part = Bitmap.createBitmap(band, x, 0, Math.min(width - x, EDGE), band.getHeight());
                        File file = tempTile(x, y);
                        try (FileOutputStream stream = new FileOutputStream(file)) {
                            if (!part.compress(Bitmap.CompressFormat.PNG, 100, stream)) throw new IOException("Tile write failed");
                        } finally {
                            if (part != band) part.recycle();
                        }
                        publish(x, y);
                    }
                } finally { band.recycle(); }
            }
        } finally { decoder.recycle(); }
    }

    private File tempTile(int x, int y) { return new File(directory, x + "-" + y + ".part"); }

    private void publish(int x, int y) throws IOException {
        File file = tempTile(x, y);
        written += file.length();
        if (written > PER_FILE || file.length() == 0) throw new IOException("Tile cache limit");
        if (!file.renameTo(tile(x, y))) throw new IOException("Cannot publish tile");
    }

    private static void remove(File dir) {
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) f.delete();
        dir.delete();
    }

    private void prune(File root, long budget) {
        File[] directories = root.listFiles();
        if (directories == null) return;
        Arrays.sort(directories, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (File dir : directories) {
            // Keep one generation per city, even when there is still plenty of cache space.
            String name = dir.getName();
            int marker = name.indexOf(".img-");
            if (marker > 0) {
                File map = new File(source.getParentFile(), name.substring(0, marker + 4));
                try {
                    if (!map.isFile() || !name.equals(key(map))) {
                        remove(dir);
                        continue;
                    }
                } catch (Exception ignored) { /* Fall back to the byte limit. */ }
            }
            File[] files = dir.listFiles();
            if (files == null) continue;
            long size = 0;
            for (File file : files) size += file.length();
            if (size > budget || !new File(dir, "ready").exists()) remove(dir);
            else budget -= size;
        }
    }
}
