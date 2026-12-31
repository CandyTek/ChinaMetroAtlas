package cc.shinichi.bigimageviewpager;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.platform.app.InstrumentationRegistry;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public final class StrategySyncTest {
    private final Context app = ApplicationProvider.getApplicationContext();
    private final AtomicInteger fetches = new AtomicInteger();
    private final SharedPreferences prefs = app.getSharedPreferences("test-strategies", Context.MODE_PRIVATE);
    private File cache;
    private JSONObject data;

    @Before public void prepare() throws Exception {
        cache = File.createTempFile("test-catalog", ".json", app.getCacheDir());
        assertTrue(cache.delete());
        prefs.edit().clear().commit();
        try (InputStream stream = app.getAssets().open(CityCatalog.FILE)) {
            data = new JSONObject(new String(CityCatalog.read(stream), StandardCharsets.UTF_8));
        }
    }

    @After public void cleanup() {
        cache.delete();
        prefs.edit().clear().commit();
    }

    private StrategySync create() {
        return new StrategySync(app, prefs, cache, () -> {
            fetches.incrementAndGet();
            if (data == null) throw new IOException("Offline");
            return data.toString().getBytes(StandardCharsets.UTF_8);
        });
    }

    private StrategySync.Result check(StrategySync sync, boolean manual) throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<StrategySync.Result> value = new AtomicReference<>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> sync.check(manual, result -> {
            value.set(result);
            done.countDown();
        }));
        assertTrue(done.await(5, TimeUnit.SECONDS));
        return value.get();
    }

    @Test public void savesNewerCatalogAndPreservesItIfNetworkOrValidationFails() throws Exception {
        StrategySync sync = create();
        int v = sync.catalog().version;
        City snapshot = sync.catalog().get("guangzhou");
        data.put("version", v + 1);
        JSONArray cities = data.getJSONArray("cities");
        for (int i = 0; i < cities.length(); i++) {
            JSONObject city = cities.getJSONObject(i);
            if (city.getString("id").equals("guangzhou")) city.put("sourceUrl", "https://new.example.org/");
        }
        assertEquals(StrategySync.Result.UPDATED, check(sync, false));
        assertNotEquals(snapshot.sourceUrl, sync.catalog().get("guangzhou").sourceUrl);
        assertEquals("https://new.example.org/", create().catalog().get("guangzhou").sourceUrl);
        assertEquals(StrategySync.Result.SKIPPED, check(sync, false));
        assertEquals(1, fetches.get());
        assertEquals(StrategySync.Result.CURRENT, check(sync, true));
        data.put("version", v);
        assertEquals(StrategySync.Result.FAILED, check(sync, true));
        data.put("version", v + 2);
        cities.remove(cities.length() - 1);
        assertEquals(StrategySync.Result.FAILED, check(sync, true));
        data.put("schema", 99);
        assertEquals(StrategySync.Result.FAILED, check(sync, true));
        data = null;
        assertEquals(StrategySync.Result.FAILED, check(sync, true));
        assertEquals(v + 1, create().catalog().version);
        try (FileOutputStream broken = new FileOutputStream(cache)) { broken.write(0); }
        assertEquals(v, create().catalog().version);
        assertFalse(cache.exists());
    }

    @Test public void migratingTheFeedPreservesPreferencesAndClearsOnlyOldChecksAndCache() throws Exception {
        File directory = new File(app.getCacheDir(), cache.getName() + "-migration");
        assertTrue(directory.mkdir());
        File old = new File(directory, "map-strategies.json");
        File current = new File(directory, CityCatalog.FILE);
        assertTrue(old.createNewFile());
        try {
            prefs.edit().putBoolean("auto", false).putLong("success", System.currentTimeMillis())
                    .putLong("attempt", System.currentTimeMillis()).commit();
            StrategySync migrated = new StrategySync(app, prefs, current,
                    () -> data.toString().getBytes(StandardCharsets.UTF_8));
            assertFalse(migrated.enabled());
            assertFalse(old.exists());
            assertEquals(0, migrated.lastSuccess());
            assertFalse(prefs.contains("attempt"));
            prefs.edit().putBoolean("auto", true).commit();
            assertEquals(StrategySync.Result.CURRENT, check(migrated, false));
            assertEquals(StrategySync.Result.SKIPPED, check(create(), false));
        } finally {
            current.delete();
            old.delete();
            directory.delete();
        }
    }

    @Test public void manualWorksEvenWhenDisabledAndConcurrentChecksShareARequest() throws Exception {
        prefs.edit().putBoolean("auto", false).commit();
        StrategySync sync = create();
        assertEquals(StrategySync.Result.SKIPPED, check(sync, false));
        assertEquals(0, fetches.get());
        CountDownLatch done = new CountDownLatch(2);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            sync.check(true, result -> done.countDown());
            sync.check(true, result -> done.countDown());
        });
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals(1, fetches.get());
    }

    @Test public void newCityAndChangedModeSurviveRestartWithoutReplacingBundledMaps() throws Exception {
        StrategySync sync = create();
        City previous = sync.catalog().get("guangzhou");
        int count = sync.catalog().cities.size();
        data.put("version", sync.catalog().version + 1);
        JSONArray cities = data.getJSONArray("cities");
        for (int i = 0; i < cities.length(); i++) {
            if (cities.getJSONObject(i).getString("id").equals("guangzhou")) {
                cities.put(i, new JSONObject().put("id", "guangzhou").put("label", "广州").put("mileageKm", 780)
                        .put("mode", "direct").put("sourceUrl", "https://example.org/updated.png"));
            }
        }
        cities.put(new JSONObject().put("id", "newcity").put("label", "新城").put("mileageKm", 1200)
                .put("mode", "manual").put("sourceUrl", "https://example.org/"));
        assertEquals(StrategySync.Result.UPDATED, check(sync, true));
        CityCatalog restored = create().catalog();
        assertEquals(count + 1, restored.cities.size());
        assertEquals("newcity", restored.cities.get(0).id);
        assertEquals(City.Mode.MANUAL, restored.get("newcity").mode);
        assertEquals(City.Mode.DIRECT, restored.get("guangzhou").mode);
        assertEquals(previous.mapFileName(), restored.get("guangzhou").mapFileName());
    }
}
