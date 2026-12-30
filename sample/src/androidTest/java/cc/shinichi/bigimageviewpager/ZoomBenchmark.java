package cc.shinichi.bigimageviewpager;

import android.content.Context;
import android.graphics.PointF;
import android.os.SystemClock;
import android.util.Log;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import cc.shinichi.library.view.subsampling.SubsamplingScaleImageView;

import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/** Run explicitly after selecting an offline map on the test device. Timings include the animation. */
public final class ZoomBenchmark {
    private static SubsamplingScaleImageView viewer(MainActivity2 activity) {
        return activity.findViewById(R.id.map);
    }

    @Test public void zoom() {
        Context app = ApplicationProvider.getApplicationContext();
        String id = app.getSharedPreferences(MainActivity2.class.getName(), Context.MODE_PRIVATE)
                .getString("city", City.DEFAULT_ID);
        City city = App.strategies(app).catalog().get(id);
        assumeTrue("Select a downloaded city first", MapStorage.mapFile(app, city).isFile());

        long start = SystemClock.elapsedRealtime();
        try (ActivityScenario<MainActivity2> scenario = ActivityScenario.launch(MainActivity2.class)) {
            AtomicBoolean ready = new AtomicBoolean();
            while (!ready.get() && SystemClock.elapsedRealtime() - start < 45_000) {
                scenario.onActivity(activity -> ready.set(viewer(activity).isImageLoaded()));
                if (!ready.get()) SystemClock.sleep(10);
            }
            assertTrue("Overview did not load", ready.get());
            Log.i("MetroBench", id + " overview ms=" + (SystemClock.elapsedRealtime() - start));
            boolean levels = "true".equals(InstrumentationRegistry.getArguments().getString("levels"));
            if (levels) SystemClock.sleep(300); // Wait for the launch transition and final window bounds.
            float[] positions = levels ? new float[]{.5f, .5f, .5f, .5f, .5f, .5f}
                    : new float[]{.5f, .82f, .5f, .22f, .82f, .5f};
            int step = 0;
            for (float p : positions) {
                final int factor = levels ? 2 << step++ : Integer.MAX_VALUE;
                ready.set(false);
                if (!levels) {
                    scenario.onActivity(activity -> viewer(activity).resetScaleAndCenter());
                    SystemClock.sleep(300);
                }
                start = SystemClock.elapsedRealtime();
                scenario.onActivity(activity -> {
                    SubsamplingScaleImageView view = viewer(activity);
                    PointF target = new PointF(p * view.getSWidth(), p * view.getSHeight());
                    float scale = Math.min(view.getMaxScale(), view.getMinScale() * factor);
                    view.animateScaleAndCenter(scale, target).withDuration(280).start();
                });
                while (!ready.get() && SystemClock.elapsedRealtime() - start < 20_000) {
                    scenario.onActivity(activity -> {
                        SubsamplingScaleImageView view = viewer(activity);
                        float requested = Math.min(view.getMaxScale(), view.getMinScale() * factor);
                        ready.set(view.getScale() >= requested - .01f && view.isViewportLoaded());
                    });
                    if (!ready.get()) SystemClock.sleep(8);
                }
                Log.i("MetroBench", id + (levels ? " factor=" + factor : " p=" + p) + " ready=" + ready.get()
                        + " ms=" + (SystemClock.elapsedRealtime() - start));
                if (!ready.get()) scenario.onActivity(activity -> {
                    SubsamplingScaleImageView view = viewer(activity);
                    Log.e("MetroBench", "scale=" + view.getScale() + " min=" + view.getMinScale()
                            + " viewportLoaded=" + view.isViewportLoaded());
                });
                assertTrue("Visible detail did not load", ready.get());
            }
        }
    }
}
