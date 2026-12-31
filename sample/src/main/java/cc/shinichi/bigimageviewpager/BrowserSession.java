package cc.shinichi.bigimageviewpager;

import android.app.ActivityManager;
import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;
import android.webkit.WebView;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * WebView owns databases, mapped metrics files and caches that outlive WebView.destroy().
 * Only :map may start Chromium. Hold an OS lock for that process's entire lifetime.
 * The viewer can reclaim the profile only after the kernel has released the lock.
 */
final class BrowserSession {
    private static final String TAG = "MapSession";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ScheduledExecutorService CLEANER = Executors.newSingleThreadScheduledExecutor();
    private static RandomAccessFile session;
    private static int activities;
    private static boolean initialized;
    private static boolean privateProcess;

    private BrowserSession() {}

    static boolean isDownloadProcess(Context context) {
        String name = context.getPackageName() + ":map";
        if (Build.VERSION.SDK_INT >= 28) return name.equals(Application.getProcessName());
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> processes = manager == null ? null : manager.getRunningAppProcesses();
        if (processes != null) {
            for (ActivityManager.RunningAppProcessInfo process : processes) {
                if (process.pid == Process.myPid()) return name.equals(process.processName);
            }
        }
        return false;
    }

    private static File mutex(Context context) {
        return new File(context.getNoBackupFilesDir(), "map-session.lock");
    }

    // Called only by the private download activity, before loading any site or writing a part.
    static synchronized void enter(Context context) throws IOException {
        MAIN.removeCallbacks(EXIT);
        if (session == null) {
            privateProcess = isDownloadProcess(context);
            RandomAccessFile file = new RandomAccessFile(mutex(context), "rw");
            try {
                file.getChannel().lock();
                session = file;
            } catch (IOException | RuntimeException e) {
                file.close();
                throw e;
            }
        }
        activities++;
    }

    static void beforeFirstWebView() {
        if (!initialized) {
            WebView.enableSlowWholeDocumentDraw();
            initialized = true;
        }
    }

    private static final Runnable EXIT = () -> {
        // Never exit the viewer or a process with a live activity. No other component
        // runs in :map. Delay until Android has delivered the activity result.
        if (privateProcess && activities == 0) Process.killProcess(Process.myPid());
    };

    static void leave(boolean changingConfiguration) {
        if (activities > 0) activities--;
        if (!changingConfiguration && activities == 0 && privateProcess) MAIN.postDelayed(EXIT, 500);
    }

    static void cleanAfterStart(Context app) {
        CLEANER.execute(() -> {
            remove(new File(app.getCacheDir(), "map-tiles-v1"));
            cleanIfIdle(app);
        });
    }

    static void cleanAfterReturn(Context app) {
        CLEANER.schedule(() -> {
            if (!cleanIfIdle(app)) CLEANER.schedule(() -> cleanIfIdle(app), 2, TimeUnit.SECONDS);
        }, 1, TimeUnit.SECONDS);
    }

    static void onUiHidden(Context app) {
        CLEANER.execute(() -> cleanIfIdle(app, true));
    }

    static boolean cleanIfIdle(Context context) {
        return cleanIfIdle(context, false);
    }

    private static synchronized boolean cleanIfIdle(Context context, boolean hidden) {
        if (session != null) return false;
        try (RandomAccessFile file = new RandomAccessFile(mutex(context), "rw");
             FileLock lock = file.getChannel().tryLock()) {
            if (lock == null) return false;
            removeBrowserFiles(new File(context.getApplicationInfo().dataDir), context.getCacheDir(),
                    context.getNoBackupFilesDir(), context.getFilesDir());
            if (hidden) {
                // Android may put these disposable app-local files in device-protected storage.
                // Never purge the rest of code_cache (including any compiled code).
                removeShaders(context.getCodeCacheDir());
                if (Build.VERSION.SDK_INT >= 24) {
                    Context protectedContext = context.createDeviceProtectedStorageContext();
                    if (protectedContext != null) removeShaders(protectedContext.getCodeCacheDir());
                }
            }
            return true;
        } catch (IOException | RuntimeException e) {
            // Older versions of Android throw EAGAIN instead of returning a null lock.
            if (e.getCause() instanceof ErrnoException
                    && ((ErrnoException) e.getCause()).errno == OsConstants.EAGAIN) return false;
            Log.w(TAG, "Browser cleanup deferred", e);
            return false;
        }
    }

    static void removeShaders(File directory) {
        if (directory == null) return;
        for (String name : new String[]{"com.android.opengl.shaders_cache", "com.android.skia.shaders_cache"}) {
            File cache = new File(directory, name);
            if (cache.isFile()) cache.delete();
        }
    }

    static void removeBrowserFiles(File data, File cache, File noBackup, File files) {
        remove(new File(data, "app_webview"));
        remove(new File(cache, "WebView"));
        remove(new File(noBackup, ".webview"));
        for (String name : new String[]{"WebViewChromiumPrefs", "AwOriginVisitLoggerPrefs"}) {
            remove(new File(data, "shared_prefs/" + name + ".xml"));
            remove(new File(data, "shared_prefs/" + name + ".xml.bak"));
        }
        for (String db : new String[]{"http_auth.db", "webview.db", "webviewCache.db"}) {
            for (String suffix : new String[]{"", "-journal", "-shm", "-wal"}) {
                remove(new File(data, "databases/" + db + suffix));
            }
        }
        File[] parts = files.listFiles((dir, name) -> name.endsWith(".part")
                && (name.startsWith("map-download-") || name.startsWith("map-render-")));
        if (parts != null) for (File part : parts) if (part.isFile()) part.delete();
    }

    // Names are hard-coded above. Do not descend through symlinks or wipe all of cache.
    private static void remove(File path) {
        try {
            if (OsConstants.S_ISDIR(Os.lstat(path.getPath()).st_mode)) {
                File[] children = path.listFiles();
                if (children != null) for (File child : children) remove(child);
            }
            if (!path.delete() && path.exists()) Log.w(TAG, "Cleanup deferred for " + path.getName());
        } catch (ErrnoException ignored) {
            // Most of the paths are absent, including on devices that have never used WebView.
        }
    }
}
