package cc.shinichi.bigimageviewpager;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Rect;
import android.system.ErrnoException;
import android.system.Os;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URL;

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

    static void migrateLegacyMap(Context context) {
        File legacy = new File(context.getFilesDir(), "subway-map.img");
        File target = mapFile(context, City.GUANGZHOU);
        if (legacy.isFile() && !target.exists()) {
            File parent = target.getParentFile();
            if (parent != null && (parent.isDirectory() || parent.mkdirs())) legacy.renameTo(target);
        }
    }

    /** Stream to disk, validate with the viewer's decoder, then atomically replace the old map. */
    static void download(Context context, City city, String url, String referer, String userAgent, String cookie,
                         Cancellation cancelled, ProgressListener progress) throws IOException {
        File temporary = File.createTempFile("map-download-", ".part", context.getFilesDir());
        try {
            downloadTo(temporary, url, referer, userAgent, cookie, cancelled, progress);
            commit(context, city, temporary, cancelled);
        } finally {
            temporary.delete();
        }
    }

    static void saveBitmap(Context context, City city, Bitmap bitmap, Cancellation cancelled) throws IOException {
        File temporary = File.createTempFile("map-render-", ".part", context.getFilesDir());
        try {
            checkCancelled(cancelled);
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) throw new IOException("Cannot encode map");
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
        validateImage(temporary);
        File target = mapFile(context, city);
        File directory = target.getParentFile();
        if (directory == null || (!directory.isDirectory() && !directory.mkdirs())) throw new IOException("Cannot create map directory");
        checkCancelled(cancelled);
        try { Os.rename(temporary.getAbsolutePath(), target.getAbsolutePath()); }
        catch (ErrnoException error) { throw new IOException("Cannot save map", error); }
    }

    private static void downloadTo(File file, String initialUrl, String referer, String userAgent, String cookie,
                                   Cancellation cancelled, ProgressListener progress) throws IOException {
        String url = initialUrl;
        for (int redirects = 0; redirects < 6; redirects++) {
            checkCancelled(cancelled);
            if (!MapUrlPolicy.isAllowed(url)) throw new IOException("Untrusted map URL");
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
    private static void validateImage(File file) throws IOException {
        BitmapRegionDecoder decoder = BitmapRegionDecoder.newInstance(file.getAbsolutePath(), false);
        if (decoder == null) throw new IOException("Invalid map image");
        try {
            // Reject error pages and thumbnails without allocating the full bitmap.
            if (decoder.getWidth() < 800 || decoder.getHeight() < 600) {
                throw new IOException("Map image too small");
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            int sample = 1;
            while (Math.max(decoder.getWidth(), decoder.getHeight()) / sample > 256) sample *= 2;
            options.inSampleSize = sample;
            Bitmap preview = decoder.decodeRegion(new Rect(0, 0, decoder.getWidth(), decoder.getHeight()), options);
            if (preview == null) throw new IOException("Cannot decode map");
            preview.recycle();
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
