package cc.shinichi.bigimageviewpager;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import android.system.Os;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.platform.app.InstrumentationRegistry;

import org.json.JSONObject;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

import static org.junit.Assert.*;

public final class BrowserSessionTest {
    private final Context app = ApplicationProvider.getApplicationContext();
    @Rule public final TemporaryFolder temp = new TemporaryFolder(app.getCacheDir());

    private File create(String path) throws IOException {
        File file = new File(temp.getRoot(), path);
        File parent = file.getParentFile();
        assertTrue(parent.isDirectory() || parent.mkdirs());
        try (FileOutputStream out = new FileOutputStream(file)) { out.write(7); }
        return file;
    }

    @Test public void onlyDiscardsWebProfileAndInterruptedSaves() throws Exception {
        File data = temp.getRoot();
        File[] retained = {
                create("files/maps/guangzhou.img"), create("files/subway-map.img"),
                create("no_backup/" + CityCatalog.FILE), create("shared_prefs/map-rules.xml"),
                create("shared_prefs/user.xml"), create("databases/user.db"),
                create("cache/rc-updater/update.apk"), create("files/other.part"),
                create("files/map-render-saved.img")
        };
        File[] discarded = {
                create("app_webview/BrowserMetrics-spare.pma"),
                create("app_webview/Default/Cache/some/data"),
                create("cache/WebView/Default/Cache/temp"),
                create("no_backup/.webview/BrowserMetrics-spare.pma"),
                create("shared_prefs/WebViewChromiumPrefs.xml"),
                create("shared_prefs/AwOriginVisitLoggerPrefs.xml.bak"),
                create("databases/http_auth.db"), create("databases/http_auth.db-journal"),
                create("files/map-download-123.part"), create("files/map-render-456.part")
        };
        Os.symlink(new File(data, "files/maps").getPath(), new File(data, "app_webview/linked").getPath());
        for (int i = 0; i < 2; i++) {
            BrowserSession.removeBrowserFiles(data, new File(data, "cache"),
                    new File(data, "no_backup"), new File(data, "files"));
        }
        for (File file : retained) assertEquals(file.getName(), 1L, file.length());
        for (File file : discarded) assertFalse(file.getName(), file.exists());
        assertFalse(new File(data, "app_webview").exists());
    }

    @Test public void onlyRemovesDisposableGraphicsCaches() throws Exception {
        File gl = create("code_cache/com.android.opengl.shaders_cache");
        File skia = create("code_cache/com.android.skia.shaders_cache");
        File compiled = create("code_cache/compiled/base.odex");
        File unrelated = create("code_cache/other.shaders_cache");
        BrowserSession.removeShaders(gl.getParentFile());
        assertFalse(gl.exists());
        assertFalse(skia.exists());
        assertEquals(1L, compiled.length());
        assertEquals(1L, unrelated.length());
    }

    /** Opt in with -e liveQingdao true. A real HTML response simulates a stale image URL. */
    @Test public void failedDirectImageFallsBackToOfficialPage() throws Exception {
        org.junit.Assume.assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("liveQingdao")));
        City original = App.strategies(app).catalog().get("qingdao");
        City test = new City(new JSONObject(original.scriptConfig)
                .put("id", "test_qd_fallback").put("sourceUrl", original.homeUrl()));
        File map = MapStorage.mapFile(app, test);
        assertFalse("A previous test map already exists", map.exists());
        File profile = new File(app.getApplicationInfo().dataDir, "app_webview");
        try (ActivityScenario<MainActivity2> scenario = ActivityScenario.launch(MainActivity2.class)) {
            scenario.onActivity(activity -> activity.startActivityForResult(new Intent(activity, UpdateMapActivity.class)
                    .putExtra("city", test.scriptConfig), 1));
            long deadline = SystemClock.elapsedRealtime() + 65_000;
            while (!map.exists() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100);
            assertTrue("No map from the official homepage", map.isFile());
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(map.getAbsolutePath(), bounds);
            assertTrue(bounds.outWidth >= 800 && bounds.outHeight >= 600);
            android.util.Log.i("MapTest", "Qingdao fallback " + bounds.outWidth + "x" + bounds.outHeight
                    + " bytes=" + map.length());
            deadline = SystemClock.elapsedRealtime() + 10_000;
            while (profile.exists() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100);
            assertFalse("WebView profile left behind", profile.exists());
        } finally { map.delete(); }
    }

    @Test public void viewerCannotCleanWhileBrowserOwnsSession() throws Exception {
        // File locks on old Android are per process. Exercise a real :map activity.
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        assertFalse(BrowserSession.isDownloadProcess(app));
        String city = new JSONObject().put("id", "session_test").put("label", "测试")
                .put("mode", "manual").put("sourceUrl", "https://metro.example.invalid/").toString();
        File profile = new File(app.getApplicationInfo().dataDir, "app_webview");
        try (ActivityScenario<MainActivity2> scenario = ActivityScenario.launch(MainActivity2.class)) {
            scenario.onActivity(activity -> activity.startActivityForResult(
                    new Intent(activity, UpdateMapActivity.class).putExtra("city", city), 1));
            long deadline = SystemClock.elapsedRealtime() + 15_000;
            while (!profile.isDirectory() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100);
            assertTrue("WebView did not open", profile.isDirectory());
            File part = File.createTempFile("map-download-", ".part", app.getFilesDir());
            try {
                assertFalse("Live profile must be protected", BrowserSession.cleanIfIdle(app));
                assertTrue(part.exists());
                assertTrue(profile.isDirectory());
                // Chromium may create its profile before this activity has a window.
                // Wait for the actual back button, so that we never dismiss the viewer.
                boolean clicked = false;
                deadline = SystemClock.elapsedRealtime() + 10_000;
                while (!clicked && SystemClock.elapsedRealtime() < deadline) {
                    AccessibilityNodeInfo root = instrumentation.getUiAutomation().getRootInActiveWindow();
                    if (root != null && app.getPackageName().contentEquals(String.valueOf(root.getPackageName()))) {
                        for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(
                                app.getString(R.string.close_update))) {
                            if (node.isClickable() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                                clicked = true;
                                break;
                            }
                        }
                    }
                    if (!clicked) SystemClock.sleep(100);
                }
                assertTrue("Could not close map page", clicked);
                deadline = SystemClock.elapsedRealtime() + 10_000;
                while ((profile.exists() || part.exists()) && SystemClock.elapsedRealtime() < deadline) {
                    SystemClock.sleep(100);
                }
                assertFalse("WebView profile left behind", profile.exists());
                assertFalse("Abandoned partial file left behind", part.exists());
            } finally { part.delete(); }
        }
    }
}
