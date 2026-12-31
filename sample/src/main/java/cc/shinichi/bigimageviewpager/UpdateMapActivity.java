package cc.shinichi.bigimageviewpager;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.http.SslError;
import android.net.http.SslCertificate;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.ContextThemeWrapper;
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
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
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

public class UpdateMapActivity extends ThemedActivity {
    private City primary, city;
    private WebView webView;
    private View automatic, manualControls, restart;
    private Button manualButton, backupButton;
    private TextView progressTitle;
    private String userAgent = desktopAgent("120.0.0.0");
    private TextView status;
    private EditText address;
    private Button retry;
    private ProgressBar progressBar;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Handler timeout = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private Future<?> download;
    private boolean busy;
    private boolean searching;
    private boolean pageFailed;
    private boolean manualMode;
    private boolean browserDownloadPending;
    private boolean fallbackTried;
    private int pageGeneration;
    private int automaticNavigations;
    private volatile boolean destroyed;
    private boolean entered;
    private String findMapScript;
    private String captureScript;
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
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            // Use the exact validated rules that the user saw, even if a sync finishes meanwhile.
            primary = new City(new JSONObject(getIntent().getStringExtra("city")));
            city = primary.backup != null && savedInstanceState != null && savedInstanceState.getBoolean("backup")
                    ? primary.backup : primary;
            BrowserSession.enter(this);
            entered = true;
        } catch (Exception error) {
            Log.w("MapUpdate", "Cannot start map session", error);
            Toast.makeText(this, R.string.map_update_failed, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        setContentView(R.layout.activity_update_map);
        ((TextView) findViewById(R.id.screen_title)).setText(getString(
                MapStorage.mapFile(this, city).isFile() ? R.string.update_city : R.string.download_city, city.label));
        automatic = findViewById(R.id.automatic);
        manualControls = findViewById(R.id.manual_controls);
        manualButton = findViewById(R.id.manual);
        manualButton.setOnClickListener(v -> openManual());
        backupButton = findViewById(R.id.backup);
        if (primary.backup != null) {
            backupButton.setText(getString(R.string.backup_map, primary.backupProvider));
            backupButton.setOnClickListener(v -> {
                if (busy || city != primary) return;
                // Only an explicit tap can contact a different provider. Discard the
                // previous page and outstanding callbacks before changing origins.
                clearAndDestroyWebView();
                city = primary.backup;
                startUpdate();
            });
        }
        findViewById(R.id.back).setOnClickListener(v -> finish());
        retry = findViewById(R.id.retry);
        retry.setOnClickListener(v -> startUpdate());
        restart = findViewById(R.id.restart);
        restart.setOnClickListener(v -> startUpdate());
        findViewById(R.id.home).setOnClickListener(v -> browse(primary.homeUrl(), true));
        findViewById(R.id.save).setOnClickListener(v -> {
            if (!busy) new AlertDialog.Builder(this).setMessage(getString(R.string.confirm_capture, city.label))
                    .setPositiveButton(R.string.save_map, (d, w) -> captureMap(city.selector))
                    .setNegativeButton(android.R.string.cancel, null).show();
        });
        address = findViewById(R.id.address);
        address.setText(city.sourceUrl);
        address.setOnEditorActionListener((view, action, event) -> { go(); return true; });
        findViewById(R.id.go).setOnClickListener(v -> go());
        progressTitle = findViewById(R.id.progress_title);
        status = findViewById(R.id.status);
        progressBar = findViewById(R.id.progress);
        startUpdate();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("backup", city != primary);
        super.onSaveInstanceState(state);
    }

    private void go() {
        String url = address.getText().toString().trim();
        if (!url.matches("(?i)^https?://.*")) url = "https://" + url;
        if (!MapUrlPolicy.isPageUrl(url)) {
            Toast.makeText(this, R.string.invalid_url, Toast.LENGTH_SHORT).show();
            return;
        }
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(), 0);
        address.clearFocus();
        browse(url, true);
    }

    private void showBrowser(boolean visible) {
        if (webView != null) webView.setImportantForAccessibility(visible
                ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if (visible || busy) timeout.removeCallbacksAndMessages(null);
        manualControls.setVisibility(visible ? View.VISIBLE : View.GONE);
        restart.setVisibility(visible ? View.VISIBLE : View.GONE);
        automatic.setVisibility(visible ? View.GONE : View.VISIBLE);
        manualButton.setVisibility(busy ? View.GONE : View.VISIBLE);
        backupButton.setVisibility(View.GONE);
        retry.setVisibility(View.GONE);
        progressTitle.setText(getString(R.string.request_map, city.label));
    }

    private void openManual() {
        if (busy) return;
        boolean usePage = webView != null && !pageFailed && MapUrlPolicy.isPageUrl(webView.getUrl());
        if (!usePage) {
            browse((pageFailed && city == primary) || city.mode == City.Mode.DIRECT || city.mode == City.Mode.PDF
                    ? city.homeUrl() : city.sourceUrl, true);
            return;
        }
        pageGeneration++;
        handler.removeCallbacksAndMessages(null);
        browserDownloadPending = false;
        manualMode = true;
        webView.getSettings().setBlockNetworkImage(false);
        showManualHelp();
    }

    private static String desktopAgent(String version) {
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"
                + version + " Safari/537.36";
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void ensureBrowser() {
        if (webView != null) return;
        BrowserSession.beforeFirstWebView();
        if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true);
        // Keep map colours independent of the app theme. Android 5's WebView loads
        // its strings into the base resources, outside the activity's night override.
        webView = new WebView(new ContextThemeWrapper(getBaseContext(), android.R.style.Theme_Material_Light_NoActionBar));
        ((FrameLayout) findViewById(R.id.page)).addView(webView, 0, new FrameLayout.LayoutParams(-1, -1));
        WebSettings settings = webView.getSettings();
        // Several official sites redirect mobile user agents to a homepage without the map.
        java.util.regex.Matcher chrome = java.util.regex.Pattern.compile("Chrome/([0-9.]+)")
                .matcher(settings.getUserAgentString());
        String version = chrome.find() ? chrome.group(1) : "120.0.0.0";
        userAgent = desktopAgent(version);
        settings.setUserAgentString(userAgent);
        // Fixed-coordinate labels must use the diagram's own font sizes. Users can
        // still pinch to enlarge the entire site and the saved map.
        if (city.mode == City.Mode.RENDER) settings.setTextZoom(100);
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
                if (destroyed || busy || pageFailed || !MapUrlPolicy.isPageUrl(url)) return;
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
                if (manualMode) {
                    showManualHelp();
                    if (city.mode == City.Mode.MANUAL && !city.selector.isEmpty() && city.sourceUrl.equals(url)) {
                        revealManualMap(pageGeneration, 0);
                    }
                    return;
                }
                if (!MapUrlPolicy.isAutomaticPage(city, url)) { showFailure(R.string.map_link_missing); return; }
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
        } catch (IOException error) {
            Log.w("MapUpdate", "Unable to load extraction scripts", error);
        }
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
        String host = java.net.URI.create(city.sourceUrl).getHost();
        ((TextView) findViewById(R.id.source)).setText(city == primary ? getString(R.string.source_site, host)
                : getString(R.string.backup_source, primary.backupProvider, host));
        manualButton.setText(city == primary ? getString(R.string.manual_open)
                : getString(R.string.backup_manual, primary.backupProvider));
        ((TextView) findViewById(R.id.help)).setText(manualHelp());
        timeout.removeCallbacksAndMessages(null);
        pageFailed = false;
        pageGeneration++;
        handler.removeCallbacksAndMessages(null);
        automaticNavigations = 0;
        browserDownloadPending = false;
        fallbackTried = false;
        manualMode = city.mode == City.Mode.MANUAL;
        if (city.mode == City.Mode.API) {
            resolveMetadata();
        } else if (city.mode == City.Mode.DIRECT || city.mode == City.Mode.PDF) {
            address.setText(city.sourceUrl);
            downloadMap(city.sourceUrl);
        } else {
            if (!manualMode) startBrowserTimeout();
            browse(city.sourceUrl, manualMode);
        }
    }

    private void startBrowserTimeout() {
        if (city.backup != null) {
            timeout.postDelayed(() -> {
                if (!destroyed && !busy && !manualMode && !pageFailed) backupButton.setVisibility(View.VISIBLE);
            }, 6000);
        }
        timeout.postDelayed(() -> {
            if (destroyed || busy || manualMode || pageFailed) return;
            webView.stopLoading();
            showFailure(R.string.map_link_missing);
        }, 45_000);
    }

    private void resolveMetadata() {
        beginSave(R.string.map_link_searching);
        progressBar.setIndeterminate(true);
        download = executor.submit(() -> {
            try {
                JSONObject response = MetadataSource.fetch(city, userAgent, () -> destroyed);
                String url = MetadataSource.parse(city, response);
                if (url == null) {
                    if (destroyed) return;
                    runOnUiThread(() -> { if (!destroyed) status.setText(R.string.map_rendering); });
                    Bitmap map = NetworkDiagram.render(response, MapCapture.pixelBudget(getApplicationContext()));
                    try {
                        MapStorage.saveBitmap(getApplicationContext(), city, map, () -> destroyed);
                        finishSave();
                    } finally {
                        map.recycle();
                    }
                    return;
                }
                runOnUiThread(() -> {
                    if (destroyed || isFinishing()) return;
                    busy = false;
                    downloadMap(url);
                });
            } catch (Exception | OutOfMemoryError error) {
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
        ensureBrowser();
        manualMode = manual;
        // First-image rules only need the DOM URL. Avoid fetching large diagrams and
        // unrelated timetables in the WebView before downloading the original.
        webView.getSettings().setBlockNetworkImage(!manual && ("first".equals(city.imageSource)
                || (city.mode == City.Mode.DIRECT && !city.selector.isEmpty())));
        showBrowser(manual);
        if (manual) browserDownloadPending = false;
        pageGeneration++;
        handler.removeCallbacksAndMessages(null);
        pageFailed = false;
        searching = false;
        showPageProgress();
        webView.loadUrl(url);
    }

    private void showPageProgress() {
        if (manualMode) return;
        progressBar.setVisibility(View.VISIBLE);
        progressBar.setIndeterminate(false);
        progressBar.setProgress(0);
        status.setText(getString(R.string.city_page_progress, city.label, 0));
    }

    private String manualHelp() {
        return city.hint.isEmpty() ? getString(R.string.manual_save_help, city.label) : city.hint;
    }

    // Bring the official image into view once. Never start a manual download on the user's behalf.
    private void revealManualMap(int generation, int attempt) {
        if (destroyed || busy || pageFailed || generation != pageGeneration || !manualMode
                || !city.sourceUrl.equals(webView.getUrl()) || webView.getScrollY() != 0) return;
        webView.evaluateJavascript("(function(s){var n=document.querySelector(s);"
                + "if(!n||n.naturalWidth<800||!n.getBoundingClientRect().width)return false;"
                + "n.scrollIntoView({block:'center'});return true;})(" + JSONObject.quote(city.selector) + ")", result -> {
            if (!destroyed && "false".equals(result) && attempt < 20) {
                handler.postDelayed(() -> revealManualMap(generation, attempt + 1), 500);
            }
        });
    }

    private void showManualHelp() {
        searching = false;
        progressBar.setIndeterminate(false);
        progressBar.setVisibility(View.GONE);
        ((TextView) findViewById(R.id.help)).setText(manualHelp());
        showBrowser(true);
    }

    private void findMap(int generation, int attempt) {
        if (destroyed || busy || pageFailed || generation != pageGeneration || manualMode) return;
        if (!MapUrlPolicy.isAutomaticPage(city, webView.getUrl())) {
            showFailure(R.string.map_link_missing);
            return;
        }
        try {
            webView.evaluateJavascript(findMapScript.replace("__CONFIG__", city.scriptConfig), result -> {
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
                    if ("capture".equals(type) && city.mode == City.Mode.RENDER) { captureMap(city.selector); return; }
                    if ("export".equals(type) && city.mode == City.Mode.EMBEDDED) {
                        String button = new JSONObject(city.scriptConfig).getString("exportButton");
                        captureMap(button, "export");
                        return;
                    }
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
        showBrowser(false);
        handler.removeCallbacksAndMessages(null);
        progressBar.setVisibility(View.VISIBLE);
        progressBar.setIndeterminate(false);
        progressBar.setProgress(0);
        status.setText(message);
    }

    private void downloadMap(String url) {
        if (busy) return;
        beginSave(R.string.map_download_start);
        String cookie = webView == null ? null : CookieManager.getInstance().getCookie(url);
        String referer = webView != null && MapUrlPolicy.isPageUrl(webView.getUrl()) ? webView.getUrl() : city.homeUrl();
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
                        }, () -> runOnUiThread(() -> {
                            if (destroyed || isFinishing()) return;
                            progressBar.setIndeterminate(true);
                            status.setText(R.string.map_rendering);
                        }));
                finishSave();
            } catch (Exception | OutOfMemoryError error) { failSave(error); }
        });
    }

    private void captureMap(String selector) {
        captureMap(selector, selector.equals(city.selector) ? city.renderer : "");
    }

    private void captureMap(String selector, String renderer) {
        if (busy || destroyed) return;
        String renderScript = null;
        try {
            if (captureScript == null) captureScript = readScript("prepare-map-capture.js");
            if ("export".equals(renderer)) {
                renderScript = readScript("export-map.js").replace("__SELECTOR__", JSONObject.quote(selector));
            }
            if ("svg".equals(renderer) || "routes".equals(renderer)
                    || "canvas".equals(renderer) || "labels".equals(renderer)) {
                renderScript = readScript("render-map.js")
                        .replace("__PIXEL_BUDGET__", Long.toString(MapCapture.pixelBudget(this)))
                        .replace("__CONFIG__", city.scriptConfig);
                if ("routes".equals(renderer) || "labels".equals(renderer)) {
                    renderScript = readScript("vendor/html2canvas-1.4.1.min.js") + "\n" + renderScript;
                }
            }
        } catch (IOException error) {
            showFailure(R.string.map_update_failed);
            return;
        }
        beginSave(R.string.map_rendering);
        progressBar.setIndeterminate(true);
        MapCapture.capture(webView, captureScript, renderScript, selector, renderer, executor, () -> destroyed, new MapCapture.Callback() {
            @Override public void onRenderedFile(File file) {
                if (destroyed) { file.delete(); return; }
                progressBar.setIndeterminate(false);
                progressBar.setProgress(90);
                download = executor.submit(() -> {
                    try { MapStorage.saveRenderedFile(getApplicationContext(), city, file, () -> destroyed); finishSave(); }
                    catch (Exception | OutOfMemoryError error) { failSave(error); }
                });
            }
            @Override public void onCaptured(Bitmap bitmap) {
                if (destroyed) { bitmap.recycle(); return; }
                progressBar.setIndeterminate(false);
                progressBar.setProgress(90);
                download = executor.submit(() -> {
                    try { MapStorage.saveBitmap(getApplicationContext(), city, bitmap, () -> destroyed); finishSave(); }
                    catch (Exception | OutOfMemoryError error) { failSave(error); }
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
            setResult(RESULT_OK);
            finish();
        });
    }

    private void failSave(Throwable error) {
        if (destroyed) return;
        Log.w("MapUpdate", "Unable to save " + city.id + " map", error);
        runOnUiThread(() -> {
            if (destroyed || isFinishing()) return;
            busy = false;
            if (city.mode == City.Mode.DIRECT && !manualMode && !fallbackTried) {
                // An official page can name a newer image even when the old URL is gone.
                fallbackTried = true;
                browserDownloadPending = city.selector.isEmpty();
                startBrowserTimeout();
                browse(browserDownloadPending ? city.sourceUrl : city.homeUrl(), false);
            } else {
                showFailure(R.string.map_update_failed);
            }
        });
    }

    private void showFailure(int message) {
        if (destroyed || isFinishing() || busy) return;
        pageFailed = true;
        timeout.removeCallbacksAndMessages(null);
        handler.removeCallbacksAndMessages(null);
        if (manualMode && webView != null) {
            showBrowser(true);
            ((TextView) findViewById(R.id.help)).setText(message);
            return;
        }
        showBrowser(false);
        progressTitle.setText(R.string.failed_title);
        status.setText(message);
        progressBar.setIndeterminate(false);
        progressBar.setVisibility(View.GONE);
        retry.setVisibility(View.VISIBLE);
        if (city.backup != null) backupButton.setVisibility(View.VISIBLE);
    }

    @Override @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (!busy && manualMode && webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        timeout.removeCallbacksAndMessages(null);
        cancelCertificateRequests();
        if (certificatePrompt != null) certificatePrompt.dismiss();
        certificateConsent.clear();
        if (download != null) download.cancel(true);
        executor.shutdown();
        handler.removeCallbacksAndMessages(null);
        clearAndDestroyWebView();
        super.onDestroy();
        if (entered) BrowserSession.leave(isChangingConfigurations());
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
        CookieManager cookies = CookieManager.getInstance();
        cookies.removeAllCookies(removed -> cookies.flush());
        if (webView.getParent() instanceof ViewGroup) ((ViewGroup) webView.getParent()).removeView(webView);
        webView.removeAllViews();
        webView.destroy();
        webView = null;
    }
}
