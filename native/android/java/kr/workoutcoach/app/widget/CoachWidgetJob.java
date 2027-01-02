package kr.workoutcoach.app.widget;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** 1시간마다(휴대폰 절전에 따라 조금 늦을 수 있어요) 위젯의 컨디션 지수와 날씨를 새로 고쳐요 */
public class CoachWidgetJob extends JobService {
    @Override
    public boolean onStartJob(final JobParameters p) {
        if (!CoachWidgetBg.anyWidget(this)) {
            CoachWidgetBg.schedule(this); // 위젯이 없으면 작업을 꺼요
            return false;
        }
        CoachWidgetBg.run(this, msg -> jobFinished(p, false));
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters p) {
        CoachWidgetBg.abort();
        return false;
    }
}
