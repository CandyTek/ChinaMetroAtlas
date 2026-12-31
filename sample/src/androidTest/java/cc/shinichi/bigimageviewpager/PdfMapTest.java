package cc.shinichi.bigimageviewpager;

import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.os.Build;

import androidx.test.core.app.ApplicationProvider;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.*;

public final class PdfMapTest {
    private final Context app = ApplicationProvider.getApplicationContext();
    @Rule public final TemporaryFolder temp = new TemporaryFolder(app.getCacheDir());
    private final Context isolated = new ContextWrapper(app) {
        @Override public File getFilesDir() { return temp.getRoot(); }
    };

    private File routeMap() throws IOException {
        File pdf = temp.newFile("network.pdf");
        PdfDocument doc = new PdfDocument();
        try (FileOutputStream out = new FileOutputStream(pdf)) {
            PdfDocument.Page page = doc.startPage(new PdfDocument.PageInfo.Builder(320, 240, 1).create());
            Paint paint = new Paint();
            paint.setColor(Color.RED);
            page.getCanvas().drawRect(80, 40, 240, 200, paint);
            doc.finishPage(page);
            page = doc.startPage(new PdfDocument.PageInfo.Builder(320, 240, 2).create());
            page.getCanvas().drawColor(Color.BLUE);
            doc.finishPage(page);
            doc.writeTo(out);
        } finally { doc.close(); }
        return pdf;
    }

    @Test public void rendersFirstPageOnWhiteAndKeepsOnlyTheWebP() throws Exception {
        City city = new City(new JSONObject().put("mode", "pdf").put("label", "测试").put("id", "pdf_test")
                .put("sourceUrl", "https://example.org/network.pdf"));
        File file = MapStorage.mapFile(isolated, city), pdf = routeMap();
        Bitmap image = PdfMap.render(isolated, pdf);
        int width = image.getWidth(), height = image.getHeight();
        try {
            // The available heap can limit the render scale, never the encoded resolution.
            assertTrue(width >= 800 && width <= 1280 && height >= 600 && height <= 960);
            assertEquals(4d / 3d, (double) width / height, .003);
            assertEquals(Color.WHITE, image.getPixel(2, 2));
            assertEquals(Color.RED, image.getPixel(width / 2, height / 2));
            MapStorage.saveBitmap(isolated, city, image, () -> false);
            String version = MapStorage.version(file);
            assertThrows(IOException.class, () -> MapStorage.saveBitmap(isolated, city, image, () -> true));
            assertEquals(version, MapStorage.version(file));
        } finally { image.recycle(); }
        assertTrue(pdf.delete());
        assertArrayEquals(new String[]{"maps"}, temp.getRoot().list());
        assertArrayEquals(new String[]{"pdf_test.img"}, file.getParentFile().list());
        byte[] header = new byte[(int) Math.min(file.length(), 4096)];
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) { in.readFully(header); }
        String format = new String(header, StandardCharsets.ISO_8859_1);
        assertTrue(format.startsWith("RIFF") && format.startsWith("WEBP", 8));
        assertTrue(format.contains(Build.VERSION.SDK_INT >= 29 ? "VP8L" : "VP8 "));
        Bitmap saved = BitmapFactory.decodeFile(file.getAbsolutePath());
        try {
            assertEquals(width, saved.getWidth());
            assertEquals(height, saved.getHeight());
            int middle = saved.getPixel(width / 2, height / 2);
            assertTrue(Color.red(middle) > 245 && Color.green(middle) < 10 && Color.blue(middle) < 10);
            assertTrue(Color.green(saved.getPixel(1, 1)) > 245);
        } finally { saved.recycle(); }
    }

    @Test public void canRetryAfterAnHtmlErrorPageOrTruncatedPdf() throws Exception {
        File pdf = temp.newFile("error.pdf");
        for (String invalid : new String[]{"<html>not a PDF</html>", "%PDF-1.4\n1 0 obj\n"}) {
            try (FileOutputStream out = new FileOutputStream(pdf)) {
                out.write(invalid.getBytes(StandardCharsets.US_ASCII));
            }
            assertThrows(IOException.class, () -> PdfMap.render(isolated, pdf));
        }
        Bitmap retry = PdfMap.render(isolated, routeMap());
        try { assertEquals(Color.RED, retry.getPixel(retry.getWidth() / 2, retry.getHeight() / 2)); }
        finally { retry.recycle(); }
    }
}
