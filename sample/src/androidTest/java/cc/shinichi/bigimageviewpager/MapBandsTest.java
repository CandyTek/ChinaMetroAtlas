package cc.shinichi.bigimageviewpager;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.util.Log;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

@SuppressWarnings("deprecation")
public final class MapBandsTest {
    private final Context app = ApplicationProvider.getApplicationContext();
    @Rule public final TemporaryFolder temp = new TemporaryFolder(app.getCacheDir());

    private File image(Bitmap.CompressFormat format) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(1557, 1239, Bitmap.Config.ARGB_8888);
        File file = temp.newFile();
        try (FileOutputStream out = new FileOutputStream(file)) {
            Canvas canvas = new Canvas(bitmap);
            canvas.drawColor(format == Bitmap.CompressFormat.PNG ? Color.TRANSPARENT : Color.WHITE);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setTextSize(30);
            paint.setStrokeWidth(9);
            for (int y = 0; y < bitmap.getHeight(); y += 41) {
                paint.setColor(Color.rgb(y % 251, y % 89, y % 199));
                canvas.drawText("Line " + y, y % 281, y, paint);
                canvas.drawLine(7, y, 1549, y + 69, paint);
            }
            assertTrue(bitmap.compress(format, 94, out));
        } finally { bitmap.recycle(); }
        return file;
    }

    @Test public void jpegMatchesNativeDecoder() throws Exception {
        File file = image(Bitmap.CompressFormat.JPEG);
        compare(file);
        assertNull(JpegBands.index(file, 1557, 1239, 5, () -> false));
        assertNull(JpegBands.index(file, 1557, 1239, 1 << 20, () -> true));
        try (RandomAccessFile corrupt = new RandomAccessFile(file, "rw")) {
            corrupt.setLength(file.length() / 2);
        }
        assertNull(JpegBands.index(file, 1557, 1239, 1 << 20, () -> false));
    }

    @Test public void pngMatchesNativeDecoder() throws Exception {
        File file = image(Bitmap.CompressFormat.PNG);
        compare(file);
        assertEquals(0, new PngBands().build(file, 1557, 1239, 32));
    }

    @Test public void checkInstalledMapsWhenRequested() throws Exception {
        String cities = InstrumentationRegistry.getArguments().getString("compare");
        assumeTrue(cities != null);
        for (String id : cities.split(":")) {
            City city = App.strategies(app).catalog().get(id);
            assertEquals(id, city.id);
            compare(MapStorage.mapFile(app, city));
        }
    }

    private void compare(File file) throws Exception {
        BitmapFactory.Options info = new BitmapFactory.Options();
        info.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), info);
        int w = info.outWidth, h = info.outHeight;
        int limit = 24 << 20;
        JpegBands jpeg = null;
        PngBands png = new PngBands();
        if ("image/jpeg".equals(info.outMimeType)) {
            jpeg = JpegBands.index(file, w, h, limit, () -> false);
            assertNotNull("JPEG index " + file.getName(), jpeg);
        } else {
            assertTrue("PNG index " + file.getName(), png.build(file, w, h, limit) > 0);
        }
        BitmapRegionDecoder source = BitmapRegionDecoder.newInstance(file.getPath(), false);
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Rect[] rects = {
                    new Rect(0, 0, 361, 279), new Rect(29, 189, 617, 421),
                    new Rect(w / 2 - 251, h / 2 - 227, w / 2 + 247, h / 2 + 220),
                    new Rect(w - 513, h - 325, w, h),
                    new Rect(119, 370, 887, 1138)
            };
            for (Rect rect : rects) {
                Bitmap expected = source.decodeRegion(rect, options);
                Bitmap actual = jpeg == null ? png.read(rect, 1) : jpeg.read(rect, 1);
                String where = file.getName() + " " + rect;
                assertNotNull(where, actual);
                assertEquals(where, expected.getWidth(), actual.getWidth());
                assertEquals(where, expected.getHeight(), actual.getHeight());
                if (!expected.sameAs(actual)) {
                    for (int y = 0; y < rect.height(); y++) {
                        for (int x = 0; x < rect.width(); x++) {
                            int a = expected.getPixel(x,y), b = actual.getPixel(x,y);
                            if (a != b) fail(where + " at " + x + "," + y + " "
                                    + Integer.toHexString(a) + " vs " + Integer.toHexString(b));
                        }
                    }
                }
                expected.recycle();
                actual.recycle();
            }
            Log.i("MetroCompare", file.getName() + " pixel comparison passed");
        } finally {
            source.recycle();
            png.close();
        }
    }
}
