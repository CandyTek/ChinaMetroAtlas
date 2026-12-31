package cc.shinichi.bigimageviewpager;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Point;
import android.graphics.Rect;
import android.net.Uri;
import android.os.SystemClock;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;

import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import cc.shinichi.library.view.subsampling.ImageSource;
import cc.shinichi.library.view.subsampling.SubsamplingScaleImageView;
import cc.shinichi.library.view.subsampling.decoder.ImageRegionDecoder;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public final class ViewerTest {
    /** Opt in for small maps such as Changchun's progressive JPEG, which has no band index. */
    @Test public void installedMapTilesMatchFullDecode() throws Exception {
        String id = InstrumentationRegistry.getArguments().getString("compareOriginal");
        assumeTrue(id != null);
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        City city = App.strategies(app).catalog().get(id);
        assertEquals(id, city.id);
        File file = MapStorage.mapFile(app, city);
        MapRegionDecoder viewer = new MapRegionDecoder();
        try {
            Point size = viewer.init(app, Uri.fromFile(file));
            assertTrue("Use a small map for the full reference bitmap", (long) size.x * size.y < 12_000_000L);
            Bitmap full = BitmapFactory.decodeFile(file.getPath());
            assertNotNull(full);
            try {
                assertEquals(new Point(full.getWidth(), full.getHeight()), size);
                int edge = MapTileCache.EDGE;
                for (int y = 0; y < size.y; y += edge) {
                    for (int x = 0; x < size.x; x += edge) {
                        Rect rect = new Rect(x, y, Math.min(x + edge, size.x), Math.min(y + edge, size.y));
                        Bitmap expected = Bitmap.createBitmap(full, x, y, rect.width(), rect.height());
                        Bitmap actual = viewer.decodeRegion(rect, 1);
                        assertTrue(id + " " + rect, expected.sameAs(actual));
                        expected.recycle();
                        actual.recycle();
                    }
                }
            } finally { full.recycle(); }
        } finally { viewer.recycle(); }
    }

    @Test public void replacingMapNeverWaitsForOldTileOrShowsItsResult() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch closed = new CountDownLatch(1);
        AtomicReference<SubsamplingScaleImageView> viewer = new AtomicReference<>();
        ImageRegionDecoder blocked = new ImageRegionDecoder() {
            @Override public Point init(Context context, Uri uri) { return new Point(4096, 4096); }
            @Override public boolean isReady() { return closed.getCount() != 0; }
            @Override public void recycle() { closed.countDown(); }
            @Override public Bitmap decodeRegion(Rect region, int sample) {
                started.countDown();
                try { release.await(5, TimeUnit.SECONDS); }
                catch (InterruptedException error) { throw new RuntimeException(error); }
                return Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
            }
        };
        instrumentation.runOnMainSync(() -> {
            SubsamplingScaleImageView view = new SubsamplingScaleImageView(instrumentation.getTargetContext());
            viewer.set(view);
            view.layout(0, 0, 512, 512);
            view.setMaxTileSize(2048);
            view.setRegionDecoderFactory(() -> blocked);
            view.setImage(ImageSource.uri("file:///test-blocking-decoder"));
        });
        try {
            assertTrue(started.await(4, TimeUnit.SECONDS));
            long start = SystemClock.elapsedRealtime();
            instrumentation.runOnMainSync(() -> viewer.get().setImage(
                    ImageSource.bitmap(Bitmap.createBitmap(123, 234, Bitmap.Config.ARGB_8888))));
            assertTrue("UI blocked by old decode", SystemClock.elapsedRealtime() - start < 500);
            assertEquals("Decoder closed during a read", 1, closed.getCount());
        } finally { release.countDown(); }
        assertTrue(closed.await(4, TimeUnit.SECONDS));
        instrumentation.waitForIdleSync();
        instrumentation.runOnMainSync(() -> {
            assertEquals(123, viewer.get().getSWidth());
            assertEquals(234, viewer.get().getSHeight());
            assertTrue(viewer.get().isImageLoaded());
            viewer.get().recycle();
        });
    }
}
