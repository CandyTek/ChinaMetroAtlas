package cc.shinichi.bigimageviewpager;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.http.SslError;
import android.net.http.SslCertificate;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebViewDatabase;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public class UpdateMapActivity extends Activity {
    private City city;
    private WebView webView;
    private TextView status;
    private EditText address;
    private Button retry;
    private ProgressBar progressBar;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private Future<?> download;
    private boolean busy;
    private boolean searching;
    private boolean pageFailed;
    private boolean manualMode;
    private boolean browserDownloadPending;
    private int pageGeneration;
    private int automaticNavigations;
    private volatile boolean destroyed;
    private String findMapScript;
    private String captureScript;
    private String renderScript;
    private AlertDialog certificatePrompt;
    private final CertificateConsent certificateConsent = new CertificateConsent();
    private final List<CertificateRequest> pendingCertificateRequests = new ArrayList<>();

    private static final class CertificateRequest {
        final SslErrorHandler handler;
        final String url;
        final CertificateConsent.Key key;

        CertificateRequest(SslErrorHandler handler, String url, CertificateConsent.Key key) {
            this.handler = handler; this.url = url; this.key = key;
        }
    }

    @Override
    @SuppressLint("SetJavaScriptEnabled")
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        city = City.fromId(getIntent().getStringExtra("city"));
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(Color.WHITE);
        LinearLayout actions = new LinearLayout(this);
        addButton(actions, R.string.close_update, this::finish);
        retry = addButton(actions, R.string.retry_update, this::startUpdate);
        addButton(actions, R.string.official_home, () -> browse(city.homeUrl(), true));
        addButton(actions, R.string.save_page, () -> {
            if (!busy) new AlertDialog.Builder(this).setMessage(getString(R.string.confirm_capture, city.label))
                    .setPositiveButton(R.string.save_map, (d, w) -> captureMap(city.selector))
                    .setNegativeButton(android.R.string.cancel, null).show();
        });
        HorizontalScrollView actionScroll = new HorizontalScrollView(this);
        actionScroll.addView(actions);
        layout.addView(actionScroll);
        LinearLayout navigation = new LinearLayout(this);
        address = new EditText(this);
        address.setSingleLine(true);
        address.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        address.setText(city.sourceUrl);
        navigation.addView(address, new LinearLayout.LayoutParams(0, -2, 1f));
        addButton(navigation, R.string.go_to_url, () -> {
            String url = address.getText().toString().trim();
            if (!url.matches("(?i)^https?://.*")) url = "https://" + url;
            if (!MapUrlPolicy.isPageUrl(url)) { Toast.makeText(this, R.string.invalid_url, Toast.LENGTH_SHORT).show(); return; }
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(), 0);
            address.clearFocus();
            browse(url, true);
        });
        layout.addView(navigation);
        TextView help = new TextView(this);
        help.setText(getString(R.string.manual_save_help, city.label));
        help.setTextColor(Color.DKGRAY);
        layout.addView(help);
        status = new TextView(this);
        status.setTextColor(Color.BLACK);
        int padding = (int) (8 * getResources().getDisplayMetrics().density);
        status.setPadding(padding, padding, padding, padding);
        layout.addView(status);
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        layout.addView(progressBar, new LinearLayout.LayoutParams(-1, -2));
        WebViewMetricsCleanup.onWebViewOpened();
        webView = new WebView(this);
        layout.addView(webView, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(layout);
        WebSettings settings = webView.getSettings();
        // Several official sites redirect mobile user agents to a homepage without the map.
        java.util.regex.Matcher chrome = java.util.regex.Pattern.compile("Chrome/([0-9.]+)")
                .matcher(settings.getUserAgentString());
        String version = chrome.find() ? chrome.group(1) : "120.0.0.0";
        settings.setUserAgentString("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"
                + version + " Safari/537.36");
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        // Ningbo is HTTP and some official pages embed HTTP map resources.
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        webView.setOnLongClickListener(view -> {
            WebView.HitTestResult hit = webView.getHitTestResult();
            if (hit != null && (hit.getType() == WebView.HitTestResult.IMAGE_TYPE
                    || hit.getType() == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)) {
                String url = hit.getExtra();
                if (url != null) {
                    new AlertDialog.Builder(this).setItems(new String[]{getString(R.string.save_city_map, city.label)},
                            (dialog, which) -> saveImage(url)).show();
                    return true;
                }
            }
            if (!busy) {
                new AlertDialog.Builder(this).setItems(new String[]{getString(R.string.save_city_map, city.label)},
                        (dialog, which) -> captureMap(city.selector)).show();
                return true;
            }
            return false;
        });
        webView.setDownloadListener((url, agent, disposition, mime, length) -> {
            if (!busy && MapUrlPolicy.isAllowed(url)) new AlertDialog.Builder(this)
                    .setMessage(getString(R.string.confirm_save_image, city.label))
                    .setPositiveButton(R.string.save_map, (dialog, which) -> saveImage(url))
                    .setNegativeButton(android.R.string.cancel, null).show();
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView view, int progress) {
                if (destroyed || busy || searching || pageFailed) return;
                progressBar.setIndeterminate(false);
                progressBar.setProgress(progress);
                status.setText(getString(R.string.city_page_progress, city.label, progress));
            }
        });
        webView.setWebViewClient(new WebViewClient() {
            @Override @SuppressWarnings("deprecation")
            public boolean shouldOverrideUrlLoading(WebView view, String url) { return navigate(url); }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return navigate(request.getUrl().toString());
            }
            @Override public void onPageStarted(WebView view, String url, Bitmap favicon) {
                pageGeneration++;
                handler.removeCallbacksAndMessages(null);
                pageFailed = false;
                searching = false;
                address.setText(url);
                if (!busy) showPageProgress();
            }
            @Override public void onPageFinished(WebView view, String url) {
                if (destroyed || busy || pageFailed) return;
                if (browserDownloadPending && MapUrlPolicy.isAutomaticPage(city, url)) {
                    searching = true;
                    progressBar.setIndeterminate(true);
                    int generation = pageGeneration;
                    handler.postDelayed(() -> {
                        if (destroyed || busy || pageFailed || generation != pageGeneration) return;
                        browserDownloadPending = false;
                        downloadMap(url);
                    }, 1500);
                    return;
                }
                if (manualMode || !MapUrlPolicy.isAutomaticPage(city, url)) { showManualHelp(); return; }
                searching = true;
                progressBar.setIndeterminate(true);
                status.setText(R.string.map_link_searching);
                findMap(pageGeneration, 0);
            }
            @Override @SuppressWarnings("deprecation")
            public void onReceivedError(WebView view, int code, String description, String url) {
                if (url != null && url.equals(view.getUrl())) showFailure(R.string.map_update_failed);
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) showFailure(R.string.map_update_failed);
            }
            @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
                if (request.isForMainFrame()) showFailure(R.string.map_update_failed);
            }
            @Override
            @SuppressLint("WebViewClientOnReceivedSslError")
            public void onReceivedSslError(WebView view, SslErrorHandler sslHandler, SslError error) {
                handleCertificateError(sslHandler, error);
            }
        });
        try {
            findMapScript = readScript("find-map.js");
            captureScript = readScript("prepare-map-capture.js");
            renderScript = readScript("vendor/html2canvas-1.4.1.min.js") + "\n" + readScript("render-map.js");
            startUpdate();
        } catch (IOException error) {
            Log.w("MapUpdate", "Unable to load extraction scripts", error);
            showFailure(R.string.map_update_failed);
        }
    }

    private Button addButton(LinearLayout parent, int text, Runnable action) {
        Button button = new Button(this);
        button.setText(text);
        button.setOnClickListener(view -> action.run());
        parent.addView(button);
        return button;
    }

    private boolean navigate(String url) {
        if (busy) return true;
        if (url != null && (url.startsWith("blob:") || url.startsWith("data:image/"))) { saveImage(url); return true; }
        return !MapUrlPolicy.isPageUrl(url);
    }

    private String readScript(String name) throws IOException {
        try (InputStream input = getAssets().open(name); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096]; int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            return output.toString("UTF-8");
        }
    }

    private void startUpdate() {
        if (busy) return;
        automaticNavigations = 0;
        browserDownloadPending = false;
        manualMode = city.mode == City.Mode.MANUAL;
        if (city.mode == City.Mode.API) {
            resolveXianMap();
        } else if (city.mode == City.Mode.DIRECT) {
            address.setText(city.sourceUrl);
            downloadMap(city.sourceUrl);
        } else {
            browse(city.sourceUrl, manualMode);
            if (city.mode == City.Mode.MANUAL) new AlertDialog.Builder(this)
                    .setTitle(city.label).setMessage(R.string.hefei_manual_hint)
                    .setPositiveButton(android.R.string.ok, null).show();
        }
    }

    private void resolveXianMap() {
        beginSave(R.string.map_link_searching);
        progressBar.setIndeterminate(true);
        String agent = webView.getSettings().getUserAgentString();
        download = executor.submit(() -> {
            try {
                String url = XianMapSource.resolve(agent, () -> destroyed);
                runOnUiThread(() -> {
                    if (destroyed || isFinishing()) return;
                    busy = false;
                    downloadMap(url);
                });
            } catch (Exception error) {
                failSave(error);
            }
        });
    }

    @SuppressLint("WebViewClientOnReceivedSslError")
    private void handleCertificateError(SslErrorHandler request, SslError error) {
        if (destroyed || isFinishing() || !MapUrlPolicy.canAskAboutCertificate(error.getUrl())) {
            request.cancel();
            if (!destroyed && error.getUrl() != null && error.getUrl().equals(webView.getUrl())) showFailure(R.string.certificate_blocked);
            return;
        }
        Bundle certificateState = SslCertificate.saveState(error.getCertificate());
        byte[] encoded = certificateState == null ? null : certificateState.getByteArray("x509-certificate");
        int problems = 0;
        for (int problem = 0; problem <= SslError.SSL_INVALID; problem++) {
            if (error.hasError(problem)) problems |= 1 << problem;
        }
        CertificateConsent.Key key = CertificateConsent.key(error.getUrl(), encoded, problems);
        if (certificateConsent.allows(key)) {
            request.proceed();
            return;
        }
        // Queue other hosts/certificates instead of silently canceling their requests
        // while another warning is visible. Each distinct decision gets its own prompt.
        pendingCertificateRequests.add(new CertificateRequest(request, error.getUrl(), key));
        showCertificatePrompt();
    }

    private void showCertificatePrompt() {
        if (destroyed || isFinishing() || certificatePrompt != null || pendingCertificateRequests.isEmpty()) return;
        CertificateRequest current = pendingCertificateRequests.get(0);
        certificatePrompt = new AlertDialog.Builder(this)
                .setTitle(R.string.certificate_warning_title)
                .setMessage(getString(R.string.certificate_warning_message, current.url))
                .setCancelable(false)
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> decideCertificate(current, false))
                .setPositiveButton(R.string.continue_visit, (dialog, which) -> decideCertificate(current, true))
                .setOnDismissListener(dialog -> {
                    certificatePrompt = null;
                    showCertificatePrompt();
                })
                .show();
    }

    @SuppressLint("WebViewClientOnReceivedSslError")
    private void decideCertificate(CertificateRequest current, boolean proceed) {
        if (destroyed || isFinishing()) { cancelCertificateRequests(); return; }
        if (proceed) certificateConsent.accept(current.key);
        List<CertificateRequest> requests = new ArrayList<>();
        for (CertificateRequest pending : pendingCertificateRequests) {
            if (pending == current || (current.key != null && current.key.equals(pending.key))) requests.add(pending);
        }
        pendingCertificateRequests.removeAll(requests);
        for (CertificateRequest pending : requests) {
            if (proceed) pending.handler.proceed();
            else pending.handler.cancel();
        }
        if (!proceed) showFailure(R.string.certificate_blocked);
    }

    private void cancelCertificateRequests() {
        for (CertificateRequest pending : pendingCertificateRequests) pending.handler.cancel();
        pendingCertificateRequests.clear();
    }

    private void browse(String url, boolean manual) {
        if (busy || !MapUrlPolicy.isPageUrl(url)) return;
        manualMode = manual;
        if (manual) browserDownloadPending = false;
        pageGeneration++;
        handler.removeCallbacksAndMessages(null);
        pageFailed = false;
        searching = false;
        retry.setEnabled(false);
        showPageProgress();
        webView.loadUrl(url);
    }

    private void showPageProgress() {
        progressBar.setVisibility(View.VISIBLE);
        progressBar.setIndeterminate(false);
        progressBar.setProgress(0);
        status.setText(getString(R.string.city_page_progress, city.label, 0));
    }

    private void showManualHelp() {
        searching = false;
        progressBar.setIndeterminate(false);
        progressBar.setVisibility(View.GONE);
        status.setText(getString(R.string.manual_save_help, city.label));
        retry.setEnabled(true);
    }

    private void findMap(int generation, int attempt) {
        if (destroyed || busy || pageFailed || generation != pageGeneration || manualMode) return;
        try {
            JSONObject config = new JSONObject();
            config.put("id", city.id); config.put("selector", city.selector);
            webView.evaluateJavascript(findMapScript.replace("__CONFIG__", config.toString()), result -> {
                if (destroyed || busy || pageFailed || generation != pageGeneration) return;
                try {
                    JSONObject action = new JSONObject(result);
                    String type = action.optString("type");
                    if ("download".equals(type) && MapUrlPolicy.isAllowed(action.optString("url"))) {
                        downloadMap(action.optString("url")); return;
                    }
                    if ("navigate".equals(type) && MapUrlPolicy.isAutomaticPage(city, action.optString("url"))
                            && automaticNavigations++ < 4) {
                        browse(action.optString("url"), false); return;
                    }
                    if ("capture".equals(type)) { captureMap(action.optString("selector")); return; }
                } catch (Exception ignored) { /* The map may still be loading. */ }
                if (attempt < 40) handler.postDelayed(() -> findMap(generation, attempt + 1), 500);
                else showFailure(R.string.map_link_missing);
            });
        } catch (Exception error) { showFailure(R.string.map_link_missing); }
    }

    private void saveImage(String url) {
        if (busy) return;
        manualMode = true;
        if (MapUrlPolicy.isAllowed(url)) { downloadMap(url); return; }
        // Blob/data images are already rendered by WebView. Capture them without reading
        // their entire base64 representation across the JavaScript bridge.
        webView.evaluateJavascript("(function(u){for(var i=0;i<document.images.length;i++){var n=document.images[i];if(n.src===u||n.currentSrc===u){n.id='metro-manual-image';return true;}}return false;})(" + JSONObject.quote(url) + ")", result -> {
            if (!destroyed && !busy) captureMap("true".equals(result) ? "#metro-manual-image" : city.selector);
        });
    }

    private void beginSave(int message) {
        busy = true;
        browserDownloadPending = false;
        retry.setEnabled(false);
        handler.removeCallbacksAndMessages(null);
        progressBar.setVisibility(View.VISIBLE);
        progressBar.setIndeterminate(false);
        progressBar.setProgress(0);
        status.setText(message);
    }

    private void downloadMap(String url) {
        if (busy) return;
        beginSave(R.string.map_download_start);
        String userAgent = webView.getSettings().getUserAgentString();
        String cookie = CookieManager.getInstance().getCookie(url);
        String referer = MapUrlPolicy.isPageUrl(webView.getUrl()) ? webView.getUrl() : city.homeUrl();
        Context appContext = getApplicationContext();
        download = executor.submit(() -> {
            try {
                int[] last = {-1};
                MapStorage.download(appContext, city, url, referer, userAgent, cookie, () -> destroyed,
                        (received, expected) -> {
                            int percent = DownloadProgress.percent(received, expected);
                            if (last[0] == percent) return;
                            last[0] = percent;
                            runOnUiThread(() -> {
                                if (destroyed || isFinishing() || !busy) return;
                                progressBar.setProgress(percent);
                                status.setText(getString(R.string.map_download_progress, percent));
                            });
                        });
                finishSave();
            } catch (Exception error) { failSave(error); }
        });
    }

    private void captureMap(String selector) {
        if (busy || destroyed) return;
        beginSave(R.string.map_rendering);
        progressBar.setIndeterminate(true);
        MapCapture.capture(webView, captureScript, renderScript, selector, executor, () -> destroyed, new MapCapture.Callback() {
            @Override public void onRenderedFile(File file) {
                if (destroyed) { file.delete(); return; }
                progressBar.setIndeterminate(false);
                progressBar.setProgress(90);
                download = executor.submit(() -> {
                    try { MapStorage.saveRenderedFile(getApplicationContext(), city, file, () -> destroyed); finishSave(); }
                    catch (Exception error) { failSave(error); }
                });
            }
            @Override public void onCaptured(Bitmap bitmap) {
                if (destroyed) { bitmap.recycle(); return; }
                progressBar.setIndeterminate(false);
                progressBar.setProgress(90);
                download = executor.submit(() -> {
                    try { MapStorage.saveBitmap(getApplicationContext(), city, bitmap, () -> destroyed); finishSave(); }
                    catch (Exception error) { failSave(error); }
                    finally { bitmap.recycle(); }
                });
            }
            @Override public void onFailure() { failSave(new IOException("Unable to render map")); }
        });
    }

    private void finishSave() {
        runOnUiThread(() -> {
            if (destroyed || isFinishing()) return;
            progressBar.setIndeterminate(false);
            progressBar.setProgress(100);
            Toast.makeText(this, getString(R.string.city_map_updated, city.label), Toast.LENGTH_SHORT).show();
            finish();
        });
    }

    private void failSave(Throwable error) {
        Log.w("MapUpdate", "Unable to save " + city.id + " map", error);
        runOnUiThread(() -> {
            if (destroyed || isFinishing()) return;
            busy = false;
            showFailure(R.string.map_update_failed);
            if (city.mode == City.Mode.DIRECT && !MapUrlPolicy.isPageUrl(webView.getUrl())) {
                // Some hosts require a browser-created session before serving the image.
                browserDownloadPending = true;
                browse(city.sourceUrl, false);
            } else if (city.mode == City.Mode.API && !MapUrlPolicy.isPageUrl(webView.getUrl())) {
                browse(city.sourceUrl, true);
            }
        });
    }

    private void showFailure(int message) {
        if (destroyed || isFinishing() || busy) return;
        pageFailed = true;
        manualMode = true;
        handler.removeCallbacksAndMessages(null);
        status.setText(getString(message) + "\n" + getString(R.string.manual_save_help, city.label));
        progressBar.setIndeterminate(false);
        progressBar.setVisibility(View.GONE);
        retry.setEnabled(true);
    }

    @Override @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (!busy && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        cancelCertificateRequests();
        if (certificatePrompt != null) certificatePrompt.dismiss();
        certificateConsent.clear();
        if (download != null) download.cancel(true);
        // Let queued chunk writers observe cancellation and remove their temporary files.
        executor.shutdown();
        handler.removeCallbacksAndMessages(null);
        clearAndDestroyWebView();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    private void clearAndDestroyWebView() {
        if (webView == null) return;
        webView.stopLoading();
        webView.setWebChromeClient(null);
        webView.setWebViewClient(new WebViewClient());
        webView.clearCache(true);
        webView.clearHistory();
        webView.clearFormData();
        webView.clearSslPreferences();
        WebStorage.getInstance().deleteAllData();
        WebViewDatabase database = WebViewDatabase.getInstance(getApplicationContext());
        database.clearFormData();
        database.clearHttpAuthUsernamePassword();
        CookieManager cookies = CookieManager.getInstance();
        cookies.removeAllCookies(removed -> cookies.flush());
        if (webView.getParent() instanceof ViewGroup) ((ViewGroup) webView.getParent()).removeView(webView);
        webView.removeAllViews();
        webView.destroy();
        webView = null;
        WebViewMetricsCleanup.onWebViewClosed(getApplicationContext());
    }
}
