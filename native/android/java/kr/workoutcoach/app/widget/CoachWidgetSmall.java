package kr.workoutcoach.app.widget;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.os.Bundle;

/** 홈 화면 위젯: 컨디션(2×2) */
public class CoachWidgetSmall extends AppWidgetProvider {
    @Override
    public void onUpdate(Context ctx, AppWidgetManager m, int[] ids) {
        CoachWidgetBg.schedule(ctx); // 1시간 날씨·컨디션 새로 고침(이미 걸려 있으면 그대로)
        for (int id : ids) CoachWidgetRender.update(ctx, m, id, false);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context ctx, AppWidgetManager m, int id, Bundle o) {
        CoachWidgetRender.update(ctx, m, id, false);
    }

    @Override
    public void onEnabled(Context ctx) {
        CoachWidgetBg.schedule(ctx);
    }

    @Override
    public void onDisabled(Context ctx) {
        CoachWidgetBg.schedule(ctx); // 남은 위젯이 없으면 작업을 꺼요
    }
}
