package cc.shinichi.bigimageviewpager;

import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.SystemClock;

import androidx.test.core.app.ApplicationProvider;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;

import java.util.Arrays;

import ar.com.hjg.pngj.ImageInfo;
import ar.com.hjg.pngj.ImageLineByte;
import ar.com.hjg.pngj.PngWriter;

import static org.junit.Assert.*;

public final class MapTileCacheTest {
    private final Context app = ApplicationProvider.getApplicationContext();
    @Rule public final TemporaryFolder temp = new TemporaryFolder(app.getCacheDir());

    @Test public void failedOrCancelledSaveDoesNotReplaceExistingMap() throws Exception {
        Context context = new ContextWrapper(app) {
            @Override public File getFilesDir() { return temp.getRoot(); }
            @Override public File getCacheDir() { return temp.getRoot(); }
        };
        City city = new City(new JSONObject().put("id", "saved").put("label", "测试")
                .put("mode", "manual").put("sourceUrl", "https://example.org/"));
        Bitmap bitmap = Bitmap.createBitmap(1080, 820, Bitmap.Config.ARGB_8888);
        try {
            bitmap.eraseColor(Color.BLUE);
            MapStorage.saveBitmap(context, city, bitmap, () -> false);
            File saved = MapStorage.mapFile(context, city);
            long identity = android.system.Os.stat(saved.getPath()).st_ino;
            File invalid = temp.newFile("invalid.part");
            try (FileOutputStream out = new FileOutputStream(invalid)) { out.write(new byte[1024]); }
            assertThrows(IOException.class, () -> MapStorage.saveRenderedFile(context, city, invalid, () -> false));
            assertFalse(invalid.exists());
            assertEquals(identity, android.system.Os.stat(saved.getPath()).st_ino);
            assertThrows(InterruptedIOException.class, () -> MapStorage.saveBitmap(context, city, bitmap, () -> true));
            assertEquals(identity, android.system.Os.stat(saved.getPath()).st_ino);
            bitmap.eraseColor(Color.RED);
            MapStorage.saveBitmap(context, city, bitmap, () -> false);
            assertNotEquals(identity, android.system.Os.stat(saved.getPath()).st_ino);
        } finally { bitmap.recycle(); }
    }

    @Test public void streamedTilesPreserveEdgesAndTransparencyAndSupportEviction() throws Exception {
        final int width = 4101, height = 3001, edge = MapTileCache.EDGE;
        File file = temp.newFile("map.img");
        ImageInfo info = new ImageInfo(width, height, 8, true);
        PngWriter writer = new PngWriter(file, info, true);
        try {
            ImageLineByte row = new ImageLineByte(info);
            byte[] bytes = row.getScanlineByte();
            for (int y = 0; y < height; y++) {
                if (y == 0 || y == edge) {
                    Arrays.fill(bytes, (byte) 0);
                    for (int x = 0; x < width; x++) {
                        bytes[x * 4 + (x < edge ? 0 : 1)] = -1;
                        bytes[x * 4 + 3] = y < edge ? -1 : (byte) 128;
                    }
                }
                writer.writeRow(row);
            }
            writer.end();
        } finally { writer.close(); }

        assertNull(MapTileCache.prepare(temp.getRoot(), file, 400, 400));
        MapTileCache cache = MapTileCache.prepare(temp.getRoot(), file, width, height);
        assertNotNull(cache);
        Rect last = new Rect(edge * 5, edge * 3, width, height);
        File root = new File(temp.getRoot(), "map-tiles-v1");
        long deadline = SystemClock.elapsedRealtime() + 20_000;
        File[] dirs;
        do {
            SystemClock.sleep(50);
            dirs = root.listFiles();
        } while ((dirs == null || dirs.length == 0 || !new File(dirs[0], "ready").isFile())
                && SystemClock.elapsedRealtime() < deadline);
        assertNotNull(dirs);
        assertEquals(1, dirs.length);
        assertTrue(new File(dirs[0], "ready").isFile());

        Bitmap tile = cache.read(last, 1);
        assertNotNull(tile);
        assertEquals(last.width(), tile.getWidth());
        assertEquals(last.height(), tile.getHeight());
        assertEquals(0x8000ff00, tile.getPixel(last.width() - 1, last.height() - 1));
        tile.recycle();

        Bitmap adjacent = cache.read(new Rect(0, 0, edge * 2, edge * 2), 2);
        assertNotNull(adjacent);
        assertEquals(Color.RED, adjacent.getPixel(0, 0));
        assertEquals(Color.GREEN, adjacent.getPixel(edge - 1, 0));
        assertEquals(0x80ff0000, adjacent.getPixel(0, edge - 1));
        assertEquals(0x8000ff00, adjacent.getPixel(edge - 1, edge - 1));
        adjacent.recycle();

        assertTrue(new File(dirs[0], "0-0.png").delete());
        assertNull(cache.read(new Rect(0, 0, edge, edge), 1));
        assertNull(cache.read(new Rect(0, 0, edge * 2, edge * 2), 2));
        assertTrue(file.isFile());
    }
}
