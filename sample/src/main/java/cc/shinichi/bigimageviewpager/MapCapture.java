package cc.shinichi.bigimageviewpager;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.webkit.WebView;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.Executor;

final class MapCapture {
    private static final long SCRIPT_DELAY_MS = 1300;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    interface Callback {
        void onCaptured(Bitmap bitmap);
        void onRenderedFile(File file);
        void onFailure();
    }

    static void capture(WebView view, String script, String renderScript, String selector, String renderer, Executor executor,
                        MapStorage.Cancellation cancelled, Callback callback) {
        // Let the live map finish its initial layout before cloning it for rendering.
        view.postDelayed(() -> {
            if (cancelled.isCancelled()) return;
            if ("svg".equals(renderer) || "routes".equals(renderer) || "export".equals(renderer)) {
                String javascript = renderScript.replace("__RENDERER__", JSONObject.quote(renderer))
                        .replace("__PIXEL_BUDGET__", Long.toString(pixelBudget(view.getContext())))
                        .replace("__SELECTOR__", JSONObject.quote(selector));
                view.evaluateJavascript(javascript, ignored -> pollRender(view, 0, executor, cancelled, callback));
                return;
            }
            view.evaluateJavascript(script.replace("__INCLUDE_PARENT__", Boolean.toString("parent".equals(renderer)))
                    .replace("__SELECTOR__", JSONObject.quote(selector)), result -> {
                if (cancelled.isCancelled()) return;
                try {
                    JSONObject bounds = new JSONObject(result);
                    double width = bounds.getDouble("width"), height = bounds.getDouble("height");
                    // Wait for the cloned map's fonts/images and the new viewport to settle.
                    waitForImages(view, width, height, 0, cancelled, callback);
                } catch (Exception error) { callback.onFailure(); }
            });
        }, SCRIPT_DELAY_MS);
    }

    static long pixelBudget(Context context) {
        Runtime runtime = Runtime.getRuntime();
        long available = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory());
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        long limit = manager != null && manager.isLowRamDevice() ? 3_000_000L : 12_000_000L;
        return Math.max(1, Math.min(limit, available / 12));
    }

    private static void clearRender(WebView view) {
        view.evaluateJavascript("if(window.__metroRender)window.__metroRender.dispose();", null);
    }

    private static void pollRender(WebView view, int attempt, Executor executor,
                                   MapStorage.Cancellation cancelled, Callback callback) {
        if (cancelled.isCancelled()) return;
        view.evaluateJavascript("(function(){var r=window.__metroRender;return r?{status:r.status,length:r.data.length}:null;}())", result -> {
            if (cancelled.isCancelled()) return;
            try {
                JSONObject info = new JSONObject(result);
                if ("ready".equals(info.getString("status"))) {
                    int length = info.getInt("length");
                    if (length <= 0 || length > 90_000_000 || length % 4 != 0) throw new IllegalStateException("Invalid PNG size");
                    File directory = view.getContext().getFilesDir();
                    executor.execute(() -> {
                        File file = null;
                        try {
                            if (cancelled.isCancelled()) return;
                            file = File.createTempFile("map-render-", ".part", directory);
                            RenderTransfer transfer = new RenderTransfer(view, executor, cancelled, callback, file, length);
                            MAIN.post(() -> transfer.read(0));
                        } catch (Exception error) {
                            if (file != null) file.delete();
                            MAIN.post(() -> { if (!cancelled.isCancelled()) { clearRender(view); callback.onFailure(); } });
                        }
                    });
                } else if ("pending".equals(info.getString("status")) && attempt < 240) {
                    view.postDelayed(() -> pollRender(view, attempt + 1, executor, cancelled, callback), 250);
                } else throw new IllegalStateException("JavaScript rendering failed");
            } catch (Exception error) { clearRender(view); callback.onFailure(); }
        });
    }

    /** Transfer bounded chunks; never allocate a full-size Java bitmap or base64 string. */
    private static final class RenderTransfer {
        final WebView view;
        final Executor executor;
        final MapStorage.Cancellation cancelled;
        final Callback callback;
        final File file;
        final int length;
        RenderTransfer(WebView view, Executor executor, MapStorage.Cancellation cancelled,
                       Callback callback, File file, int length) {
            this.view = view; this.executor = executor; this.cancelled = cancelled;
            this.callback = callback; this.file = file; this.length = length;
        }
        void read(int offset) {
            if (cancelled.isCancelled()) { file.delete(); return; }
            int end = Math.min(offset + 131072, length);
            view.evaluateJavascript("window.__metroRender?window.__metroRender.data.substring(" + offset + "," + end + "):null", result -> {
                if (cancelled.isCancelled()) { file.delete(); return; }
                executor.execute(() -> {
                    try {
                        if (cancelled.isCancelled()) { file.delete(); return; }
                        // Base64 contains no JSON escapes, only the surrounding quotes.
                        if (result == null || result.length() != end - offset + 2 || result.charAt(0) != '"') {
                            throw new IllegalStateException("Incomplete PNG transfer");
                        }
                        byte[] bytes = Base64.decode(result.substring(1, result.length() - 1), Base64.NO_WRAP);
                        try (FileOutputStream output = new FileOutputStream(file, true)) {
                            output.write(bytes);
                            if (end == length) output.getFD().sync();
                        }
                        MAIN.post(() -> {
                            if (cancelled.isCancelled()) { file.delete(); return; }
                            if (end < length) read(end);
                            else { clearRender(view); callback.onRenderedFile(file); }
                        });
                    } catch (Exception error) {
                        file.delete();
                        MAIN.post(() -> { if (!cancelled.isCancelled()) { clearRender(view); callback.onFailure(); } });
                    }
                });
            });
        }
    }

    private static void waitForImages(WebView view, double width, double height, int attempt,
                                      MapStorage.Cancellation cancelled, Callback callback) {
        view.postDelayed(() -> {
            if (cancelled.isCancelled()) return;
            view.evaluateJavascript("(function(){for(var i=0;i<document.images.length;i++){if(!document.images[i].complete)return false;}return !document.fonts||document.fonts.status==='loaded';}())", result -> {
                if (cancelled.isCancelled()) return;
                if (!"true".equals(result)) {
                    if (attempt < 24) waitForImages(view, width, height, attempt + 1, cancelled, callback);
                    else callback.onFailure();
                    return;
                }
                draw(view, width, height, cancelled, callback);
            });
        }, attempt == 0 ? 1200 : 250);
    }

    @SuppressWarnings("deprecation")
    private static void draw(WebView view, double width, double height,
                             MapStorage.Cancellation cancelled, Callback callback) {
        if (cancelled.isCancelled()) return;
        Bitmap bitmap = null;
        try {
            CaptureSize size = CaptureSize.calculate(width, height, pixelBudget(view.getContext()));
            bitmap = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            canvas.drawColor(Color.WHITE);
            view.scrollTo(0, 0);
            float pageScale = view.getScale();
            if (pageScale <= 0) throw new IllegalStateException("Map layout unavailable");
            canvas.scale((float) (size.width / (width * pageScale)), (float) (size.height / (height * pageScale)));
            view.draw(canvas);
        } catch (Exception | OutOfMemoryError error) {
            if (bitmap != null) bitmap.recycle();
            callback.onFailure();
            return;
        }
        callback.onCaptured(bitmap);
    }
}
