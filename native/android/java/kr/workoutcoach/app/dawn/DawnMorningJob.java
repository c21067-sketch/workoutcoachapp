package kr.workoutcoach.app.dawn;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;
import android.os.PersistableBundle;

/** 새벽 알람 뒤의 실제 작업: 헬스 커넥트 + 가민 읽기 → 알림 · 위젯. 네트워크를 쓸 수 있게 급한 작업으로 돌려요. */
public class DawnMorningJob extends JobService {
    static final int JOB_ID = 7703;

    static boolean start(Context c, boolean retry) {
        if (Build.VERSION.SDK_INT < 31) return false;
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return false;
            PersistableBundle b = new PersistableBundle();
            b.putInt("retry", retry ? 1 : 0);
            JobInfo.Builder jb = new JobInfo.Builder(JOB_ID, new ComponentName(c, DawnMorningJob.class))
                    .setExpedited(true)
                    .setExtras(b);
            // 가민에서 받으려면 인터넷이 필요해요. 도즈(절전) 중에도 이 작업에는 네트워크를 열어 주도록 조건을 걸어요.
            if (GarminDawn.enabled(c)) jb.setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
            JobInfo ji;
            try { ji = jb.build(); } catch (Exception e) { ji = new JobInfo.Builder(JOB_ID, new ComponentName(c, DawnMorningJob.class)).setExpedited(true).setExtras(b).build(); }
            return js.schedule(ji) == JobScheduler.RESULT_SUCCESS;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public boolean onStartJob(final JobParameters params) {
        final boolean retry = params.getExtras().getInt("retry", 0) == 1;
        DawnCore.runMorning(this, retry, () -> jobFinished(params, false));
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }
}
