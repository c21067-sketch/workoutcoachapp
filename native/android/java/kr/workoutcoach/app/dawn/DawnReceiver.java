package kr.workoutcoach.app.dawn;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 새벽 알람(아침 알림 시각)과 휴대폰 재시작·앱 업데이트를 받습니다. */
public class DawnReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String a = intent == null ? null : intent.getAction();
        if (DawnCore.ACT_MORNING.equals(a) || DawnCore.ACT_RETRY.equals(a)) {
            final PendingResult pr = goAsync();
            DawnCore.runMorning(context, DawnCore.ACT_RETRY.equals(a), () -> {
                try { pr.finish(); } catch (Exception ignored) {}
            });
        } else if (Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) {
            DawnCore.scheduleAll(context);
        }
    }
}
