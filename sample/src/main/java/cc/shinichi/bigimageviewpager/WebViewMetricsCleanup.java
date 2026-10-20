package cc.shinichi.bigimageviewpager;

import android.content.Context;
import android.os.FileObserver;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;

/** Removes only Chromium's unused metrics spare while the map updater is closed. */
final class WebViewMetricsCleanup {
    private static final String SPARE_FILE = "BrowserMetrics-spare.pma";
    private static final Handler HANDLER = new Handler(Looper.getMainLooper());
    private static FileObserver observer;
    private static int openWebViews;
    private static int generation;

    private WebViewMetricsCleanup() {}

    // These lifecycle methods run on the main thread; observer events are posted there too.
    static void onWebViewOpened() {
        openWebViews++;
        stopWatching();
    }

    static void onWebViewClosed(Context context) {
        if (openWebViews > 0) openWebViews--;
        cleanWhenIdle(context);
    }

    @SuppressWarnings("deprecation")
    static void cleanWhenIdle(Context context) {
        if (openWebViews != 0) return;
        stopWatching();
        File directory = new File(context.getNoBackupFilesDir(), ".webview");
        if (!directory.isDirectory()) return;
        File spare = new File(directory, SPARE_FILE);
        int currentGeneration = generation;
        // Chromium may finish creating its spare after WebView.destroy(). Observe completed
        // writes/moves so a single immediate delete does not miss that delayed creation.
        observer = new FileObserver(directory.getAbsolutePath(), FileObserver.CLOSE_WRITE | FileObserver.MOVED_TO) {
            @Override
            public void onEvent(int event, String path) {
                if (!SPARE_FILE.equals(path)) return;
                HANDLER.post(() -> {
                    if (openWebViews == 0 && generation == currentGeneration) deleteSpare(spare);
                });
            }
        };
        observer.startWatching();
        deleteSpare(spare);
    }

    private static void stopWatching() {
        generation++;
        if (observer != null) {
            observer.stopWatching();
            observer = null;
        }
        HANDLER.removeCallbacksAndMessages(null);
    }

    private static void deleteSpare(File spare) {
        // Never truncate a mapped file or recursively delete WebView's data directory.
        // The spare is not the active BrowserMetrics file.
        if (spare.isFile() && !spare.delete()) {
            Log.w("MapUpdate", "Unable to delete WebView metrics spare");
        }
    }
}
