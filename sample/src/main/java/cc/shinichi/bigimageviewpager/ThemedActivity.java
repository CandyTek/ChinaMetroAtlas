package cc.shinichi.bigimageviewpager;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.preference.PreferenceManager;

/** Override only the night qualifier. Keep density, locale and font size from the system. */
@SuppressWarnings("deprecation")
abstract class ThemedActivity extends Activity {
    private static final String THEME = "theme";
    // Keep in the same order as R.array.theme_choices.
    private static final int SYSTEM = 0, LIGHT = 1, DARK = 2;
    private int themeChoice;

    private static SharedPreferences preferences(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }

    private static int readTheme(Context context) {
        int choice = preferences(context).getInt(THEME, SYSTEM);
        return choice == LIGHT || choice == DARK ? choice : SYSTEM;
    }

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        themeChoice = readTheme(base);
        if (themeChoice != SYSTEM) {
            Configuration config = new Configuration();
            config.uiMode = themeChoice == LIGHT ? Configuration.UI_MODE_NIGHT_NO : Configuration.UI_MODE_NIGHT_YES;
            applyOverrideConfiguration(config);
        }
    }

    final int themeChoice() { return themeChoice; }

    final void selectTheme(int choice) {
        if (choice == themeChoice) return;
        preferences(this).edit().putInt(THEME, choice).apply();
        recreate();
    }

    final boolean themeChanged() {
        return themeChoice != readTheme(this);
    }
}
