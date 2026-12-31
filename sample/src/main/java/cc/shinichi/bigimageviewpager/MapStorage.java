package cc.shinichi.bigimageviewpager;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Rect;
import android.system.ErrnoException;
import android.system.Os;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;

final class MapStorage {
    private static final long MAX_BYTES = 64L * 1024 * 1024;

    interface Cancellation {
        boolean isCancelled();
    }

    interface ProgressListener {
        void onProgress(long received, long expected);
    }

    private MapStorage() {}

    static File mapFile(Context context, City city) {
        return new File(new File(context.getFilesDir(), "maps"), city.mapFileName());
    }

    static String version(File map) {
        // Atomic replacement changes the inode even for a same-size image in the same second.
        long inode = 0;
        try { inode = Os.stat(map.getPath()).st_ino; }
        catch (ErrnoException ignored) { /* The viewer handles a missing file. */ }
        return map.getName() + ":" + inode + ":" + map.lastModified() + ":" + map.length();
    }

    private static File legacyMap(Context context) {
        return new File(context.getFilesDir(), "subway-map.img");
    }

    static void migrateLegacyMap(Context context) {
        File legacy = legacyMap(context);
        File target = new File(new File(context.getFilesDir(), "maps"), City.DEFAULT_ID + ".img");
        if (legacy.isFile() && !target.exists()) {
            File parent = target.getParentFile();
            if (parent != null && (parent.isDirectory() || parent.mkdirs())) legacy.renameTo(target);
        }
    }

    static boolean deleteMap(Context context, City city, String expectedVersion) {
        File map = mapFile(context, city);
        // A replacement downloaded while the confirmation was open was never confirmed.
        if (!map.isFile() || !version(map).equals(expectedVersion)) return false;
        if (City.DEFAULT_ID.equals(city.id)) {
            // An older Guangzhou file must not be migrated back on the next launch.
            File legacy = legacyMap(context);
            if (legacy.isFile() && !legacy.delete()) return false;
        }
        return map.delete();
    }

    /** Stream to disk, validate with the viewer's decoder, then atomically replace the old map. */
    static void download(Context context, City city, String url, String referer, String userAgent, String cookie,
                         Cancellation cancelled, ProgressListener progress, Runnable onRendering) throws IOException {
        File temporary = File.createTempFile("map-download-", ".part", context.getFilesDir());
        try {
            boolean pdf = city.mode == City.Mode.PDF && city.sourceUrl.equals(url);
            downloadTo(temporary, url, referer, userAgent, cookie, cancelled, progress, pdf);
            if (pdf) {
                checkCancelled(cancelled);
                onRendering.run();
                Bitmap image = PdfMap.render(context, temporary);
                try { saveBitmap(context, city, image, cancelled); }
                finally { image.recycle(); }
            } else {
                commit(context, city, temporary, cancelled);
            }
        } finally {
            temporary.delete();
        }
    }

    static void saveBitmap(Context context, City city, Bitmap bitmap, Cancellation cancelled) throws IOException {
        File temporary = File.createTempFile("map-render-", ".part", context.getFilesDir());
        try {
            checkCancelled(cancelled);
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                boolean encoded = city.mode == City.Mode.PDF ? PdfMap.encode(bitmap, output)
                        : bitmap.compress(Bitmap.CompressFormat.PNG, 100, output);
                if (!encoded) throw new IOException("Cannot encode map");
                output.getFD().sync();
            }
            commit(context, city, temporary, cancelled);
        } finally { temporary.delete(); }
    }

    static void saveRenderedFile(Context context, City city, File temporary, Cancellation cancelled) throws IOException {
        try { commit(context, city, temporary, cancelled); }
        finally { temporary.delete(); }
    }

    private static void commit(Context context, City city, File temporary, Cancellation cancelled) throws IOException {
        checkCancelled(cancelled);
        File target = mapFile(context, city);
        // A second download of the same bytes must not invalidate the open map.
        if (target.isFile() && target.length() == temporary.length()
                && identical(target, temporary, cancelled)) return;
        File directory = target.getParentFile();
        if (directory == null || (!directory.isDirectory() && !directory.mkdirs())) throw new IOException("Cannot create map directory");
        validateAndReplace(temporary, target, cancelled);
    }

    private static boolean identical(File first, File second, Cancellation cancelled) throws IOException {
        try (FileInputStream a = new FileInputStream(first); FileInputStream b = new FileInputStream(second)) {
            byte[] left = new byte[65536], right = new byte[left.length];
            for (;;) {
                checkCancelled(cancelled);
                int count = a.read(left);
                if (count != b.read(right)) return false;
                if (count < 0) return true;
                if (!Arrays.equals(left, right)) return false;
            }
        }
    }

    private static void downloadTo(File file, String initialUrl, String referer, String userAgent, String cookie,
                                   Cancellation cancelled, ProgressListener progress, boolean httpsOnly) throws IOException {
        String url = initialUrl;
        for (int redirects = 0; redirects < 6; redirects++) {
            checkCancelled(cancelled);
            if (!MapUrlPolicy.isAllowed(url) || (httpsOnly && !url.startsWith("https://"))) {
                throw new IOException("Untrusted map URL");
            }
            HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
            try {
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(20_000);
                connection.setReadTimeout(20_000);
                connection.setUseCaches(false);
                connection.setRequestProperty("User-Agent", userAgent);
                connection.setRequestProperty("Referer", referer);
                connection.setRequestProperty("Cache-Control", "no-cache");
                connection.setRequestProperty("Accept-Encoding", "identity");
                // A CDN redirect must not receive the original host's cookies.
                if (cookie != null && !cookie.isEmpty() && new URL(url).getHost().equalsIgnoreCase(new URL(initialUrl).getHost())) {
                    connection.setRequestProperty("Cookie", cookie);
                }
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) throw new IOException("Missing redirect URL");
                    url = new URL(new URL(url), location).toString();
                    continue;
                }
                if (status != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + status);
                long declaredSize = DownloadProgress.parseContentLength(connection.getHeaderField("Content-Length"));
                if (declaredSize > MAX_BYTES) throw new IOException("Map too large");
                long expected = DownloadProgress.expectedBytes(declaredSize);
                long size = 0;
                progress.onProgress(0, expected);
                try (InputStream input = connection.getInputStream();
                     FileOutputStream output = new FileOutputStream(file)) {
                    byte[] buffer = new byte[16 * 1024];
                    while (true) {
                        checkCancelled(cancelled);
                        int count = input.read(buffer);
                        if (count < 0) break;
                        size += count;
                        if (size > MAX_BYTES) throw new IOException("Map too large");
                        output.write(buffer, 0, count);
                        progress.onProgress(size, expected);
                    }
                    output.getFD().sync();
                }
                if (size == 0 || (declaredSize > 0 && size != declaredSize)) {
                    throw new IOException("Incomplete map download");
                }
                return;
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Too many redirects");
    }

    @SuppressWarnings("deprecation")
    private static void validateAndReplace(File file, File target, Cancellation cancelled) throws IOException {
        if (file.length() > MAX_BYTES) throw new IOException("Map too large");
        BitmapRegionDecoder decoder = BitmapRegionDecoder.newInstance(file.getAbsolutePath(), false);
        if (decoder == null) throw new IOException("Invalid map image");
        try {
            // Reject error pages and thumbnails without allocating the full bitmap.
            if (decoder.getWidth() < 800 || decoder.getHeight() < 600) {
                throw new IOException("Map image too small");
            }
            if (Math.max(decoder.getWidth(), decoder.getHeight()) > 65535
                    || (long) decoder.getWidth() * decoder.getHeight() > 500_000_000L) {
                throw new IOException("Map dimensions too large");
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            int width = decoder.getWidth(), height = decoder.getHeight();
            // This process validates downloads only. The viewer owns all zoom data in RAM.
            options.inSampleSize = 1;
            while (Math.max(width, height) / options.inSampleSize > 512) options.inSampleSize *= 2;
            Rect bounds = new Rect(0, 0, width, height);
            Bitmap preview;
            try {
                preview = decoder.decodeRegion(bounds, options);
            } catch (OutOfMemoryError lowMemory) {
                while (Math.max(width, height) / options.inSampleSize > 256) options.inSampleSize *= 2;
                preview = decoder.decodeRegion(bounds, options);
            }
            if (preview == null) throw new IOException("Cannot decode map");
            preview.recycle();
            checkCancelled(cancelled);
            try { Os.rename(file.getAbsolutePath(), target.getAbsolutePath()); }
            catch (ErrnoException error) { throw new IOException("Cannot save map", error); }
        } finally {
            decoder.recycle();
        }
    }

    private static void checkCancelled(Cancellation cancelled) throws InterruptedIOException {
        if (cancelled.isCancelled() || Thread.currentThread().isInterrupted()) {
            throw new InterruptedIOException();
        }
    }
}
