package cc.shinichi.bigimageviewpager;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.AtomicFile;
import android.util.Log;

import org.json.JSONException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** App-wide rule snapshot, independent of APK checks and the user's saved maps. */
final class StrategySync {
    static final String PATH = "sample/src/main/assets/" + CityCatalog.FILE;
    private static final String RAW = "https://raw.githubusercontent.com/" + App.REPO + "/main/" + PATH;
    private static final String API = "https://api.github.com/repos/" + App.REPO + "/contents/" + PATH + "?ref=main";
    private static final int JOB_ID = 1639;
    private static final long DAY = 86_400_000L;
    private static final String TAG = "MapStrategies";
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();

    interface Source { byte[] fetch() throws IOException; }
    enum Result { UPDATED, CURRENT, FAILED, SKIPPED }
    interface Callback { void done(Result result); }

    private final Context context;
    private final SharedPreferences prefs;
    private final AtomicFile cache;
    private final Source source;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Callback> waiting = new ArrayList<>();
    private boolean running;
    private volatile CityCatalog current;

    StrategySync(Context app) {
        this(app, app.getSharedPreferences("map-rules", Context.MODE_PRIVATE),
                new File(app.getNoBackupFilesDir(), CityCatalog.FILE), StrategySync::download);
    }

    StrategySync(Context app, SharedPreferences prefs, File file, Source source) {
        context = app;
        this.prefs = prefs;
        this.source = source;
        cache = new AtomicFile(file);
        // A successful v1 check says nothing about this feed. Keep the user's
        // update preference but allow the first v2 sync to happen immediately.
        if (!CityCatalog.FILE.equals(prefs.getString("feed", null))) {
            if (CityCatalog.FILE.equals(file.getName())) {
                new AtomicFile(new File(file.getParentFile(), "map-strategies.json")).delete();
            }
            prefs.edit().putString("feed", CityCatalog.FILE).remove("success").remove("attempt").apply();
        }
        try (InputStream input = app.getAssets().open(CityCatalog.FILE)) {
            current = CityCatalog.parse(CityCatalog.read(input));
        } catch (IOException | JSONException e) {
            throw new IllegalStateException("Invalid bundled map strategies", e);
        }
        try (InputStream input = cache.openRead()) {
            CityCatalog saved = CityCatalog.parse(CityCatalog.read(input));
            if (saved.canReplace(current)) current = saved;
        } catch (java.io.FileNotFoundException ignored) {
            // First launch.
        } catch (IOException | JSONException | RuntimeException e) {
            Log.w(TAG, "Using bundled strategies", e);
            cache.delete();
            prefs.edit().remove("success").remove("attempt").apply();
        }
    }

    CityCatalog catalog() { return current; }
    boolean enabled() { return prefs.getBoolean("auto", true); }
    long lastSuccess() { return prefs.getLong("success", 0); }

    void onPendingCheck(Callback callback) {
        if (running) waiting.add(callback);
    }

    void setEnabled(boolean value) {
        prefs.edit().putBoolean("auto", value).apply();
        schedule();
        if (value) check(false, null);
    }

    void schedule() {
        JobScheduler scheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler == null) return;
        try {
            if (!enabled()) {
                scheduler.cancel(JOB_ID);
                return;
            }
            for (JobInfo job : scheduler.getAllPendingJobs()) if (job.getId() == JOB_ID) return;
            scheduler.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(context, StrategyJob.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true).setPeriodic(DAY).build());
        } catch (RuntimeException error) {
            // Some ROMs restrict background jobs. Foreground checks remain usable.
            Log.w(TAG, "Could not schedule strategy sync", error);
        }
    }

    private boolean recent(long time, long interval) {
        long age = System.currentTimeMillis() - time;
        return time != 0 && age >= 0 && age < interval;
    }

    /** Main thread only. A manual request joins an already running automatic check. */
    void check(boolean manual, Callback callback) {
        if (!manual && (!enabled() || recent(lastSuccess(), DAY)
                || (!running && recent(prefs.getLong("attempt", 0), 3_600_000L)))) {
            if (callback != null) callback.done(Result.SKIPPED);
            return;
        }
        if (callback != null) waiting.add(callback);
        if (running) return;
        running = true;
        prefs.edit().putLong("attempt", System.currentTimeMillis()).apply();
        WORKER.execute(() -> {
            Result result;
            try {
                result = install(source.fetch());
                prefs.edit().putLong("success", System.currentTimeMillis()).apply();
            } catch (IOException | JSONException | RuntimeException error) {
                Log.w(TAG, "Keeping offline strategies", error);
                result = Result.FAILED;
            }
            Result completed = result;
            main.post(() -> {
                running = false;
                List<Callback> callbacks = new ArrayList<>(waiting);
                waiting.clear();
                for (Callback item : callbacks) item.done(completed);
            });
        });
    }

    private Result install(byte[] data) throws JSONException, IOException {
        CityCatalog next = CityCatalog.parse(data);
        if (next.version == current.version) return Result.CURRENT;
        if (!next.canReplace(current)) throw new IOException("Incomplete or older strategies");
        FileOutputStream output = cache.startWrite();
        try {
            output.write(data);
            output.getFD().sync();
            cache.finishWrite(output);
        } catch (IOException | RuntimeException error) {
            cache.failWrite(output);
            throw error;
        }
        current = next;
        return Result.UPDATED;
    }

    private static byte[] download() throws IOException {
        try { return fetch(RAW); }
        catch (IOException error) { return fetch(API); }
    }

    private static byte[] fetch(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(10000);
            connection.setRequestProperty("User-Agent", "ChinaMetroAtlas/" + BuildConfig.VERSION_NAME);
            connection.setRequestProperty("Accept", "application/vnd.github.raw+json");
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new IOException("GitHub HTTP " + connection.getResponseCode());
            }
            try (InputStream input = connection.getInputStream()) {
                return CityCatalog.read(input);
            }
        } finally { connection.disconnect(); }
    }
}
