package cc.shinichi.bigimageviewpager;

import android.app.job.JobParameters;
import android.app.job.JobService;

public final class StrategyJob extends JobService {
    private JobParameters active;

    @Override public boolean onStartJob(JobParameters params) {
        active = params;
        App.strategies(this).check(false, result -> {
            if (active == params) {
                active = null;
                if (result != StrategySync.Result.SKIPPED) jobFinished(params, false);
            }
        });
        return active != null;
    }

    @Override public boolean onStopJob(JobParameters params) {
        active = null;
        return false;
    }
}
