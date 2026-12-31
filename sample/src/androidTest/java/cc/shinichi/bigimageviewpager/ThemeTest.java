package cc.shinichi.bigimageviewpager;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;

import static org.junit.Assert.*;

public final class ThemeTest {
    @Test public void statusBarMatchesEachHeaderInBothThemes() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
            for (int mode : new int[]{Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES}) {
                Configuration config = new Configuration();
                config.uiMode = mode;
                Context base = app.createConfigurationContext(config);
                checkHeader(base, R.style.AppTheme_Map, R.layout.activity_main, mode);
                checkHeader(base, R.style.AppTheme, R.layout.activity_settings, mode);
                checkHeader(base, R.style.AppTheme, R.layout.activity_update_map, mode);
            }
        });
    }

    private void checkHeader(Context base, int theme, int layout, int mode) {
        Context context = new ContextThemeWrapper(base, theme);
        View header = LayoutInflater.from(context).inflate(layout, null).findViewById(R.id.header);
        TypedValue value = new TypedValue();
        assertTrue(context.getTheme().resolveAttribute(android.R.attr.statusBarColor, value, true));
        assertEquals(((ColorDrawable) header.getBackground()).getColor(), value.data);
        if (Build.VERSION.SDK_INT >= 23) {
            boolean darkIcons = context.getTheme().resolveAttribute(android.R.attr.windowLightStatusBar, value, true)
                    && value.data != 0;
            assertEquals(mode == Configuration.UI_MODE_NIGHT_NO, darkIcons);
        }
    }
}
