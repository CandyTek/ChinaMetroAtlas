package cc.shinichi.bigimageviewpager;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.widget.Button;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.rc.updater.Updater;

import java.text.DateFormat;
import java.util.Date;

public final class SettingsActivity extends ThemedActivity {
    private StrategySync sync;
    private Button checkRules;
    private Button frequency;
    private String[] intervals;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        findViewById(R.id.back).setOnClickListener(v -> finish());
        String[] themes = getResources().getStringArray(R.array.theme_choices);
        Button theme = findViewById(R.id.theme);
        theme.setText(getString(R.string.current_theme, themes[themeChoice()]));
        theme.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle(R.string.theme)
                .setSingleChoiceItems(themes, themeChoice(), (dialog, which) -> {
                    dialog.dismiss();
                    selectTheme(which);
                }).show());
        sync = App.strategies(this);
        Switch auto = findViewById(R.id.auto_rules);
        auto.setChecked(sync.enabled());
        auto.setOnCheckedChangeListener((button, checked) -> {
            sync.setEnabled(checked);
            if (checked) sync.onPendingCheck(result -> updateStatus());
        });
        checkRules = findViewById(R.id.check_rules);
        checkRules.setOnClickListener(v -> {
            checkRules.setEnabled(false);
            checkRules.setText(R.string.checking);
            sync.check(true, result -> {
                if (isFinishing() || isDestroyed()) return;
                checkRules.setText(R.string.check_rules);
                checkRules.setEnabled(true);
                updateStatus();
                String message = result == StrategySync.Result.UPDATED
                        ? getString(R.string.rules_updated, sync.catalog().version)
                        : getString(result == StrategySync.Result.CURRENT ? R.string.rules_current : R.string.rules_failed);
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            });
        });
        ((TextView) findViewById(R.id.version)).setText(Updater.installed(this));
        findViewById(R.id.check_app).setOnClickListener(v -> Updater.check(this));
        intervals = new String[]{getString(R.string.daily), getString(R.string.weekly), getString(R.string.never)};
        frequency = findViewById(R.id.frequency);
        frequency.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(R.string.startup_check)
                .setSingleChoiceItems(intervals, Updater.frequency().ordinal(), (d, which) -> {
                    Updater.setFrequency(Updater.Frequency.values()[which]);
                    d.dismiss();
                    updateStatus();
                }).show());
        bindOption(R.id.preview, "app_update_preview");
        bindOption(R.id.fallback, "app_update_fallback");
        findViewById(R.id.project).setOnClickListener(v -> App.open(this, "https://github.com/" + App.REPO));
    }

    @SuppressWarnings("deprecation")
    private void bindOption(int viewId, String key) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        Switch option = findViewById(viewId);
        option.setChecked(prefs.getBoolean(key, false));
        option.setOnCheckedChangeListener((button, checked) -> prefs.edit().putBoolean(key, checked).apply());
    }

    @Override protected void onResume() {
        super.onResume();
        updateStatus();
        sync.onPendingCheck(result -> updateStatus());
    }

    private void updateStatus() {
        if (isFinishing() || isDestroyed()) return;
        String status = getString(R.string.rules_version, sync.catalog().version);
        if (sync.lastSuccess() > 0) {
            String time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                    .format(new Date(sync.lastSuccess()));
            status += "\n" + getString(R.string.last_check, time);
        }
        ((TextView) findViewById(R.id.rules_status)).setText(status);
        frequency.setText(getString(R.string.startup_interval, intervals[Updater.frequency().ordinal()]));
    }
}
