package cc.shinichi.bigimageviewpager;

import android.content.Context;
import android.content.res.Configuration;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public final class CityGridTest {
    private final Context app = ApplicationProvider.getApplicationContext();

    @Test public void welcomeAndDialogKeepOrderAndTouchTargetsAcrossFontSizes() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            for (boolean dialog : new boolean[]{false, true}) {
                check(360, 640, 1f, dialog);
                check(320, 568, 1.5f, dialog);
                check(412, 864, 2f, dialog);
                check(720, 360, 1f, dialog);
            }
        });
    }

    private void check(int widthDp, int heightDp, float scale, boolean dialog) {
        Configuration config = new Configuration(app.getResources().getConfiguration());
        config.screenWidthDp = widthDp;
        config.screenHeightDp = heightDp;
        config.fontScale = scale;
        config.orientation = heightDp < widthDp ? Configuration.ORIENTATION_LANDSCAPE : Configuration.ORIENTATION_PORTRAIT;
        Context ctx = new ContextThemeWrapper(app.createConfigurationContext(config), R.style.AppTheme);
        View root = LayoutInflater.from(ctx).inflate(R.layout.cities, null);
        if (!dialog) root.setId(R.id.welcome);
        List<City> cities = App.strategies(app).catalog().cities;
        AtomicReference<City> selected = new AtomicReference<>();
        new CityGrid(root).fill(cities, cities.get(0), selected::set);
        float density = ctx.getResources().getDisplayMetrics().density;
        int width = (dialog ? Math.min(528, widthDp - 36) : Math.min(560, widthDp)) - 32;
        root.measure(View.MeasureSpec.makeMeasureSpec(Math.round(width * density), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        root.layout(0, 0, root.getMeasuredWidth(), root.getMeasuredHeight());

        LinearLayout grid = root.findViewById(R.id.grid);
        int count = 0;
        for (int i = 0; i < grid.getChildCount(); i++) {
            ViewGroup row = (ViewGroup) grid.getChildAt(i);
            for (int j = 0; j < row.getChildCount() && count < cities.size(); j++, count++) {
                ViewGroup cell = (ViewGroup) row.getChildAt(j);
                City city = cities.get(count);
                Button button = (Button) cell.getChildAt(0);
                String message = widthDp + "dp font=" + scale + " dialog=" + dialog + " city=" + city.id;
                assertEquals(message, city.label, button.getText().toString());
                assertEquals(message, 1, button.getLineCount());
                boolean saved = MapStorage.mapFile(ctx, city).length() > 0;
                String spoken = city.label + (saved ? "，" + ctx.getString(R.string.available) : "");
                assertEquals(message, spoken, button.getContentDescription().toString());
                assertEquals(message, count == 0, button.isSelected());
                assertTrue(message, button.getHeight() >= Math.round(48 * density));
                assertTrue(message, button.getWidth() >= Math.round(48 * density));
                assertTrue(message, Math.abs(cell.getWidth() - ((ViewGroup) grid.getChildAt(0)).getChildAt(j).getWidth()) <= 1);
                button.callOnClick();
                assertSame(message, city, selected.get());
            }
        }
        assertEquals(cities.size(), count);
    }
}
