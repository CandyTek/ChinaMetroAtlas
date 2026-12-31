package cc.shinichi.bigimageviewpager;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.PointF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.rc.updater.Updater;

import java.io.File;
import java.text.DateFormat;
import java.util.Date;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import cc.shinichi.library.view.subsampling.ImageSource;
import cc.shinichi.library.view.subsampling.ImageViewState;
import cc.shinichi.library.view.subsampling.SubsamplingScaleImageView;

public class MainActivity2 extends Activity {
    private static final String IMAGE_STATE = "image_state";
    private static final String MAP_VERSION = "map_version";
    private static final int SAVE_MAP = 1;
    // A zoom centred on a tile corner needs four independent regions at once.
    private static final ExecutorService IMAGE_WORKERS = Executors.newFixedThreadPool(
            Runtime.getRuntime().availableProcessors() >= 4 && Runtime.getRuntime().maxMemory() >= (256L << 20)
                    ? 4 : 3);

    private SubsamplingScaleImageView imageView;
    private String loadedVersion;
    private String restoredVersion;
    private ImageViewState restoredState;
    private City city;
    private boolean fullscreen;
    private boolean showingMap;
    private boolean toolsInHeader;
    private Dialog chooser;
    private boolean justSaved;
    private final Runnable clearSavedMessage = () -> {
        justSaved = false;
        if (showingMap && !isDestroyed()) showSavedDate();
    };

    @Override @SuppressWarnings("deprecation")
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        MapStorage.migrateLegacyMap(this);
        setContentView(R.layout.activity_main);
        findViewById(R.id.hero).setClipToOutline(true);
        Configuration config = getResources().getConfiguration();
        toolsInHeader = config.orientation == Configuration.ORIENTATION_LANDSCAPE
                && config.screenWidthDp >= 420 + 170 * config.fontScale;
        if (toolsInHeader) {
            LinearLayout header = findViewById(R.id.header);
            View tools = findViewById(R.id.zoom_tools);
            ((ViewGroup) tools.getParent()).removeView(tools);
            tools.setElevation(0);
            header.addView(tools, header.indexOfChild(findViewById(R.id.update)),
                    new LinearLayout.LayoutParams(-2, -2));
        }
        findViewById(R.id.header).addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (b > t && b - t != oldB - oldT) {
                setTopMargin(findViewById(R.id.empty), b - t);
                if (!fullscreen) setTopMargin(imageView, b - t);
            }
        });
        imageView = findViewById(R.id.map);
        imageView.setExecutor(IMAGE_WORKERS);
        imageView.setMaxScale(5f);
        imageView.setDoubleTapZoomDuration(280);
        imageView.setMaxTileSize(3072);
        imageView.setDetailTileSize(MapTileCache.EDGE);
        imageView.setRegionDecoderClass(MapRegionDecoder.class);
        imageView.setOnClickListener(view -> setFullscreen(!fullscreen));
        imageView.setOnLongClickListener(view -> {
            new AlertDialog.Builder(this)
                    .setItems(new String[]{getString(R.string.update_map), getString(R.string.switch_city)},
                            (dialog, which) -> { if (which == 0) openUpdater(); else chooseCity(); })
                    .show();
            return true;
        });
        imageView.setOnImageEventListener(new SubsamplingScaleImageView.DefaultOnImageEventListener() {
            @Override public void onReady() {
                findViewById(R.id.loading).setVisibility(View.GONE);
                if (!toolsInHeader && !fullscreen && !getPreferences(MODE_PRIVATE).getBoolean("gestures_seen", false)) {
                    View guide = findViewById(R.id.guide);
                    guide.setVisibility(View.VISIBLE);
                    guide.postDelayed(() -> guide.setVisibility(View.GONE), 4500);
                    getPreferences(MODE_PRIVATE).edit().putBoolean("gestures_seen", true).apply();
                }
            }
            @Override public void onImageLoadError(Exception error) { showEmpty(true); }
            @Override public void onTileLoadError(Exception error) {
                if (!imageView.isReady()) showEmpty(true);
            }
        });
        findViewById(R.id.guide).setVisibility(View.GONE);
        findViewById(R.id.switch_city).setOnClickListener(view -> chooseCity());
        findViewById(R.id.download).setOnClickListener(view -> openUpdater());
        findViewById(R.id.update).setOnClickListener(view -> openUpdater());
        findViewById(R.id.settings).setOnClickListener(view -> startActivity(new Intent(this, SettingsActivity.class)));
        findViewById(R.id.fit_map).setOnClickListener(view -> imageView.resetScaleAndCenter());
        findViewById(R.id.zoom_in).setOnClickListener(view -> zoom(2f));
        findViewById(R.id.zoom_out).setOnClickListener(view -> zoom(.5f));
        findViewById(R.id.fullscreen).setOnClickListener(view -> setFullscreen(true));
        View welcome = findViewById(R.id.welcome);
        if (config.screenWidthDp > 560) welcome.getLayoutParams().width = dp(560);
        if (state != null) {
            Object saved = state.getSerializable(IMAGE_STATE);
            if (saved instanceof ImageViewState) restoredState = (ImageViewState) saved;
            restoredVersion = state.getString(MAP_VERSION);
            fullscreen = state.getBoolean("fullscreen");
        }
        StrategySync sync = App.strategies(this);
        sync.schedule();
        sync.check(false, result -> {
            if (result == StrategySync.Result.UPDATED && !isFinishing() && !isDestroyed()) loadCityMap();
        });
        Updater.auto(this);
    }

    private void zoom(float factor) {
        if (!imageView.isReady()) return;
        float scale = Math.min(imageView.getMaxScale(), imageView.getScale() * factor);
        PointF center = imageView.getCenter();
        if (scale <= imageView.getMinScale()) imageView.resetScaleAndCenter();
        else if (center != null) imageView.animateScaleAndCenter(scale, center).withDuration(200).start();
    }

    @Override protected void onResume() {
        super.onResume();
        loadCityMap();
    }

    private void loadCityMap() {
        String id = getPreferences(MODE_PRIVATE).getString("city", City.DEFAULT_ID);
        city = App.strategies(this).catalog().get(id);
        File map = MapStorage.mapFile(this, city);
        if (!map.isFile() || map.length() == 0) {
            showEmpty(false);
            return;
        }
        showMapControls(true);
        ((TextView) findViewById(R.id.city)).setText(city.label);
        findViewById(R.id.switch_city).setContentDescription(getString(R.string.city_picker_title, city.label));
        showSavedDate();
        imageView.setContentDescription(getString(R.string.map_label, city.label));
        String version = MapStorage.version(map);
        if (!version.equals(loadedVersion)) {
            findViewById(R.id.loading).setVisibility(View.VISIBLE);
            loadedVersion = version;
            imageView.setImage(ImageSource.uri(map.getAbsolutePath()),
                    version.equals(restoredVersion) ? restoredState : null);
            restoredState = null;
        }
    }

    private void showMapControls(boolean show) {
        showingMap = show;
        for (int id : new int[]{R.id.empty, R.id.title, R.id.brand}) {
            findViewById(id).setVisibility(show ? View.GONE : View.VISIBLE);
        }
        for (int id : new int[]{R.id.map, R.id.switch_city, R.id.update}) {
            findViewById(id).setVisibility(show ? View.VISIBLE : View.GONE);
        }
        setFullscreen(show && fullscreen);
    }

    private void showEmpty(boolean broken) {
        if (isFinishing() || isDestroyed()) return;
        if (loadedVersion != null) imageView.recycle();
        loadedVersion = null;
        showMapControls(false);
        findViewById(R.id.loading).setVisibility(View.GONE);
        boolean manual = city.mode == City.Mode.MANUAL;
        ((TextView) findViewById(R.id.selected_title)).setText(getString(R.string.city_title, city.label));
        ((TextView) findViewById(R.id.offline_hint)).setText(broken ? R.string.broken_map :
                manual ? R.string.manual_hint : R.string.offline_hint);
        ((Button) findViewById(R.id.download)).setText(getString(manual ? R.string.manual_city : R.string.download_city, city.label));
        fillCities(findViewById(R.id.welcome));
    }

    private void showSavedDate() {
        TextView date = findViewById(R.id.date);
        date.removeCallbacks(clearSavedMessage);
        if (justSaved) {
            date.setText(R.string.saved_offline);
            date.postDelayed(clearSavedMessage, 3000);
        } else {
            File file = MapStorage.mapFile(this, city);
            date.setText(getString(R.string.saved_date,
                    DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(file.lastModified()))));
        }
    }

    @SuppressWarnings("deprecation")
    private void openUpdater() {
        startActivityForResult(new Intent(this, UpdateMapActivity.class)
                .putExtra("city", city.scriptConfig), SAVE_MAP);
    }

    @Override @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == SAVE_MAP) BrowserSession.cleanAfterReturn(getApplicationContext());
        if (requestCode == SAVE_MAP && resultCode == RESULT_OK) {
            justSaved = true;
            restoredState = null;
        }
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private void setTopMargin(View view, int height) {
        FrameLayout.LayoutParams bounds = (FrameLayout.LayoutParams) view.getLayoutParams();
        if (bounds.topMargin == height) return;
        bounds.topMargin = height;
        view.setLayoutParams(bounds);
    }

    private void chooseCity() {
        ScrollView scroll = new ScrollView(this);
        scroll.setPadding(dp(16), 0, dp(16), dp(16));
        scroll.setBackgroundResource(R.drawable.city_sheet);
        getLayoutInflater().inflate(R.layout.cities, scroll);
        fillCities(scroll);
        chooser = new Dialog(this);
        chooser.requestWindowFeature(Window.FEATURE_NO_TITLE);
        chooser.setContentView(scroll);
        chooser.setCanceledOnTouchOutside(true);
        Window window = chooser.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(android.graphics.Color.TRANSPARENT));
        window.setLayout(Math.min(dp(528), getResources().getDisplayMetrics().widthPixels - dp(36)),
                ViewGroup.LayoutParams.WRAP_CONTENT);
        chooser.show();
    }

    private void fillCities(View root) {
        LinearLayout grid = root.findViewById(R.id.grid);
        grid.removeAllViews();
        Configuration config = getResources().getConfiguration();
        int columns = config.fontScale > 1.6f ? 2 : config.screenWidthDp < 356 || config.fontScale > 1.25f ? 3 : 4;
        LinearLayout row = null;
        int i = 0;
        boolean anySaved = false;
        for (City option : App.strategies(this).catalog().cities) {
            if (i % columns == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setWeightSum(columns);
                grid.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            boolean selected = city.id.equals(option.id);
            boolean saved = MapStorage.mapFile(this, option).length() > 0;
            anySaved |= saved;
            Button button = new Button(this);
            button.setText(option.label);
            button.setContentDescription(option.label + (saved ? "，" + getString(R.string.available) : ""));
            button.setTextSize(16);
            button.setTextColor(getResources().getColor(selected ? R.color.teal : R.color.ink));
            button.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
            button.setBackgroundResource(R.drawable.city);
            button.setPadding(dp(3), dp(6), dp(3), dp(6));
            button.setMinHeight(dp(52));
            button.setSelected(selected);
            button.setOnClickListener(view -> {
                if (chooser != null) chooser.dismiss();
                getPreferences(MODE_PRIVATE).edit().putString("city", option.id).apply();
                restoredState = null;
                justSaved = false;
                loadCityMap();
                ((ScrollView) findViewById(R.id.empty)).smoothScrollTo(0, 0);
            });
            FrameLayout cell = new FrameLayout(this);
            cell.addView(button, new FrameLayout.LayoutParams(-1, -2));
            if (saved) {
                View dot = new View(this);
                dot.setBackgroundResource(R.drawable.saved);
                FrameLayout.LayoutParams mark = new FrameLayout.LayoutParams(dp(7), dp(7), Gravity.TOP | Gravity.END);
                mark.setMargins(dp(7), dp(7), dp(7), 0);
                cell.addView(dot, mark);
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
            params.setMargins(dp(4), dp(4), dp(4), dp(4));
            row.addView(cell, params);
            i++;
        }
        root.findViewById(R.id.legend).setVisibility(anySaved ? View.VISIBLE : View.GONE);
    }

    @SuppressWarnings("deprecation")
    private void setFullscreen(boolean hide) {
        boolean refit = fullscreen != hide && imageView.isReady()
                && imageView.getScale() <= imageView.getMinScale() * 1.001f;
        fullscreen = hide;
        findViewById(R.id.header).setVisibility(hide ? View.GONE : View.VISIBLE);
        findViewById(R.id.zoom_tools).setVisibility(hide || !showingMap ? View.GONE : View.VISIBLE);
        findViewById(R.id.map_tools).setVisibility(hide || !showingMap || toolsInHeader ? View.GONE : View.VISIBLE);
        FrameLayout.LayoutParams bounds = (FrameLayout.LayoutParams) imageView.getLayoutParams();
        bounds.topMargin = hide ? 0 : Math.max(dp(64), findViewById(R.id.header).getHeight());
        bounds.bottomMargin = hide || toolsInHeader ? 0 : dp(82);
        imageView.setLayoutParams(bounds);
        if (refit) imageView.post(() -> { if (imageView.isReady()) imageView.resetScaleAndCenter(); });
        getWindow().getDecorView().setSystemUiVisibility(hide ?
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY : View.SYSTEM_UI_FLAG_VISIBLE);
    }

    @Override @SuppressWarnings("deprecation") public void onBackPressed() {
        if (fullscreen) setFullscreen(false);
        else super.onBackPressed();
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        ImageViewState state = imageView.isReady() && imageView.getScale() > imageView.getMinScale() * 1.001f
                ? imageView.getState() : null;
        if (state != null) outState.putSerializable(IMAGE_STATE, state);
        outState.putString(MAP_VERSION, loadedVersion);
        outState.putBoolean("fullscreen", fullscreen);
        super.onSaveInstanceState(outState);
    }

    @Override protected void onDestroy() {
        if (chooser != null) chooser.dismiss();
        findViewById(R.id.date).removeCallbacks(clearSavedMessage);
        imageView.recycle();
        super.onDestroy();
    }
}
