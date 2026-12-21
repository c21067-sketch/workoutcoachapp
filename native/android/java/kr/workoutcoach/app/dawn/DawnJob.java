package kr.workoutcoach.app.dawn;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** 30분마다 헬스 커넥트에 새 운동이 들어왔는지 봅니다. */
public class DawnJob extends JobService {
    @Override
    public boolean onStartJob(final JobParameters params) {
        DawnCore.runPostCheck(this, () -> jobFinished(params, false));
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
