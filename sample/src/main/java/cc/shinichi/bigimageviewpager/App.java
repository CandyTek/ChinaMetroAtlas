package cc.shinichi.bigimageviewpager;

import android.app.Application;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import com.rc.updater.Updater;

import java.util.Collections;

public class App extends Application {
    static final String REPO = "CandyTek/ChinaMetroAtlas";
    private StrategySync strategies;

    @Override public void onCreate() {
        super.onCreate();
        if (BrowserSession.isDownloadProcess(this)) return;
        Updater.init(this, REPO, "sample-release", "lite", BuildConfig.VERSION_NAME, App::open,
                Collections.singletonMap("lite", R.string.standard_edition));
        strategies = new StrategySync(this);
        BrowserSession.cleanAfterStart(this);
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN && strategies != null) BrowserSession.onUiHidden(this);
    }

    static StrategySync strategies(Context context) {
        return ((App) context.getApplicationContext()).strategies;
    }

    static void open(Context context, String url) {
        try {
            context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, R.string.no_browser, Toast.LENGTH_SHORT).show();
        }
    }
}
