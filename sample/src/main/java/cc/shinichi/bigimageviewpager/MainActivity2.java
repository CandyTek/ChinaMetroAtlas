package cc.shinichi.bigimageviewpager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.io.File;

import cc.shinichi.library.view.subsampling.ImageSource;
import cc.shinichi.library.view.subsampling.ImageViewState;
import cc.shinichi.library.view.subsampling.SubsamplingScaleImageView;

public class MainActivity2 extends Activity {
    private static final String IMAGE_STATE = "image_state";
    private static final String MAP_VERSION = "map_version";

    private SubsamplingScaleImageView imageView;
    private String loadedVersion;
    private String restoredVersion;
    private ImageViewState restoredState;
    private AlertDialog updatePrompt;
    private City city;
    private Button cityButton;

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MapStorage.migrateLegacyMap(this);
        city = City.fromId(getPreferences(MODE_PRIVATE).getString("city", City.GUANGZHOU.id));
        FrameLayout layout = new FrameLayout(this);
        layout.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout toolbar = new LinearLayout(this);
        cityButton = new Button(this);
        cityButton.setOnClickListener(view -> chooseCity());
        toolbar.addView(cityButton);
        Button update = new Button(this);
        update.setText(R.string.update_map);
        update.setOnClickListener(view -> openUpdater());
        toolbar.addView(update);
        imageView = new SubsamplingScaleImageView(this);
        imageView.setBackgroundColor(Color.BLACK);
        imageView.setMaxScale(5f);
        imageView.setMaxTileSize(1024);
        imageView.setOnLongClickListener(view -> {
            new AlertDialog.Builder(this)
                    .setItems(new String[]{getString(R.string.update_map), getString(R.string.switch_city)},
                            (dialog, which) -> { if (which == 0) openUpdater(); else chooseCity(); })
                    .show();
            return true;
        });
        imageView.setOnImageEventListener(new SubsamplingScaleImageView.DefaultOnImageEventListener() {
            @Override
            public void onImageLoadError(Exception error) {
                loadedVersion = null;
                showUpdateRequired();
            }
        });
        layout.addView(imageView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));
        layout.addView(toolbar);
        setContentView(layout);
        if (savedInstanceState != null) {
            Object state = savedInstanceState.getSerializable(IMAGE_STATE);
            if (state instanceof ImageViewState) restoredState = (ImageViewState) state;
            restoredVersion = savedInstanceState.getString(MAP_VERSION);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadCityMap();
    }

    private void loadCityMap() {
        cityButton.setText(city.label + " ▾");
        File map = MapStorage.mapFile(this, city);
        if (!map.isFile() || map.length() == 0) {
            imageView.recycle();
            loadedVersion = null;
            showUpdateRequired();
            return;
        }
        String version = city.id + ":" + map.lastModified() + ":" + map.length();
        if (!version.equals(loadedVersion)) {
            imageView.setImage(ImageSource.uri(map.getAbsolutePath()),
                    version.equals(restoredVersion) ? restoredState : null);
            restoredState = null;
            loadedVersion = version;
        }
    }

    private void openUpdater() {
        startActivity(new Intent(this, UpdateMapActivity.class).putExtra("city", city.id));
    }

    private void chooseCity() {
        if (updatePrompt != null) updatePrompt.dismiss();
        String[] labels = new String[City.values().length];
        for (int i = 0; i < labels.length; i++) labels[i] = City.values()[i].label;
        new AlertDialog.Builder(this).setTitle(R.string.switch_city)
                .setSingleChoiceItems(labels, city.ordinal(), (dialog, which) -> {
                    city = City.values()[which];
                    getPreferences(MODE_PRIVATE).edit().putString("city", city.id).apply();
                    restoredState = null;
                    loadedVersion = null;
                    dialog.dismiss();
                    loadCityMap();
                }).setOnCancelListener(dialog -> loadCityMap()).show();
    }

    private void showUpdateRequired() {
        if (isFinishing() || isDestroyed() || (updatePrompt != null && updatePrompt.isShowing())) return;
        updatePrompt = new AlertDialog.Builder(this)
                .setTitle(R.string.map_required_title)
                .setMessage(getString(R.string.city_map_required, city.label))
                .setCancelable(false)
                .setPositiveButton(R.string.update_map, (dialog, which) -> openUpdater())
                .setNegativeButton(R.string.exit_app, (dialog, which) -> finish())
                .setNeutralButton(R.string.switch_city, (dialog, which) -> chooseCity())
                .show();
    }

    @Override
    protected void onPause() {
        if (updatePrompt != null) updatePrompt.dismiss();
        updatePrompt = null;
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        ImageViewState state = imageView.getState();
        if (state != null) outState.putSerializable(IMAGE_STATE, state);
        outState.putString(MAP_VERSION, loadedVersion);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onDestroy() {
        imageView.recycle();
        super.onDestroy();
    }
}
