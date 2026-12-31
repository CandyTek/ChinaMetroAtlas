package cc.shinichi.bigimageviewpager;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PointF;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.FrameLayout;

import cc.shinichi.library.view.subsampling.SubsamplingScaleImageView;

/** Keep system insets on the controls, leaving the full viewport for the map. */
@SuppressWarnings("deprecation")
final class ViewerBars {
    private final Window window;
    private final View header, tools, zoom, legacyShade;
    private final SubsamplingScaleImageView map;
    private final int sidePadding, normalNavigationColor;
    private final boolean night;
    private final PointF mapPoint = new PointF();

    ViewerBars(Activity activity) {
        window = activity.getWindow();
        header = activity.findViewById(R.id.header);
        tools = activity.findViewById(R.id.map_tools);
        zoom = activity.findViewById(R.id.zoom_tools);
        map = activity.findViewById(R.id.map);
        sidePadding = header.getPaddingLeft();
        normalNavigationColor = window.getNavigationBarColor();
        night = (activity.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;

        if (Build.VERSION.SDK_INT >= 29) window.setNavigationBarContrastEnforced(false);
        legacyShade = Build.VERSION.SDK_INT < 26 ? new View(activity) : null;
        if (legacyShade != null) ((FrameLayout) header.getParent()).addView(legacyShade);
        activity.findViewById(android.R.id.content).setOnApplyWindowInsetsListener(this::applyInsets);
        map.getViewTreeObserver().addOnGlobalLayoutListener(this::updatePanAllowance);
        if (night && Build.VERSION.SDK_INT >= 26) {
            map.getViewTreeObserver().addOnPreDrawListener(this::updateKeyContrast);
        }
    }

    void update() {
        boolean viewing = map.getVisibility() == View.VISIBLE;
        window.setNavigationBarColor(viewing ? Color.TRANSPARENT : normalNavigationColor);
        // Keep the same inset behaviour when switching to a city without a saved map.
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        if (!night && Build.VERSION.SDK_INT >= 23) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (viewing && !night && Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        if (header.getVisibility() == View.GONE) flags |= View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
        window.getDecorView().setSystemUiVisibility(flags);
        window.getDecorView().requestApplyInsets();
    }

    private WindowInsets applyInsets(View content, WindowInsets insets) {
        boolean viewing = map.getVisibility() == View.VISIBLE;
        boolean fullscreen = header.getVisibility() == View.GONE;
        int left = insets.getSystemWindowInsetLeft();
        int right = insets.getSystemWindowInsetRight();
        int bottom = insets.getSystemWindowInsetBottom();
        int top = fullscreen ? 0 : insets.getSystemWindowInsetTop();
        content.setPadding(viewing ? 0 : left, top, viewing ? 0 : right, viewing ? 0 : bottom);
        header.setPadding(sidePadding + (viewing ? left : 0), 0, sidePadding + (viewing ? right : 0), 0);
        tools.setPadding(left, 0, right, bottom);
        if (legacyShade != null) shadeLegacyKeys(viewing && !fullscreen, left, right, bottom);
        return insets;
    }

    private void updatePanAllowance() {
        // Measure to the button row, excluding the temporary gesture hint above it.
        int covered = tools.getVisibility() == View.VISIBLE
                ? map.getBottom() - tools.getTop() - zoom.getTop() + zoom.getPaddingTop() : 0;
        map.setBottomPanAllowance(Math.max(0, Math.min(covered, map.getHeight() / 2)));
    }

    // In night mode the navigation keys can cross from a dark margin onto the light map.
    @TargetApi(26)
    private boolean updateKeyContrast() {
        if (!map.isReady() || header.getVisibility() != View.VISIBLE || !map.isShown()) return true;
        int left = tools.getPaddingLeft(), right = tools.getPaddingRight(), bottom = tools.getPaddingBottom();
        float x = map.getWidth() / 2f, y = map.getHeight() / 2f;
        if (bottom > 0) y = map.getHeight() - bottom / 2f;
        else if (left > 0) x = left / 2f;
        else if (right > 0) x = map.getWidth() - right / 2f;
        else return true;
        if (map.viewToSourceCoord(x, y, mapPoint) == null) return true;
        boolean onMap = mapPoint.x >= 0 && mapPoint.x < map.getSWidth()
                && mapPoint.y >= 0 && mapPoint.y < map.getSHeight();
        View decor = window.getDecorView();
        int flags = decor.getSystemUiVisibility();
        if (onMap != ((flags & View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR) != 0)) {
            decor.setSystemUiVisibility(flags ^ View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        return true;
    }

    // Android 5–7 has white-only keys. Insets identify physical edges, even in RTL locales.
    @SuppressLint("RtlHardcoded")
    private void shadeLegacyKeys(boolean visible, int left, int right, int bottom) {
        legacyShade.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) return;
        int side = Math.max(left, right);
        int edge = left > right ? Gravity.LEFT : Gravity.RIGHT;
        legacyShade.setLayoutParams(new FrameLayout.LayoutParams(bottom > 0 ? -1 : side,
                bottom > 0 ? bottom : -1, bottom > 0 ? Gravity.BOTTOM : edge));
        GradientDrawable.Orientation direction = bottom > 0 ? GradientDrawable.Orientation.TOP_BOTTOM :
                left > right ? GradientDrawable.Orientation.RIGHT_LEFT : GradientDrawable.Orientation.LEFT_RIGHT;
        legacyShade.setBackground(new GradientDrawable(direction, new int[]{Color.TRANSPARENT, 0x90000000, 0x99000000}));
    }
}
