package kr.workoutcoach.app.widget;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.os.Bundle;

/** 홈 화면 위젯: 건강 지표 4개(2×2) — 컨디션 · 야외 지수 · 바디 배터리 · 안정시 심박 */
public class CoachWidgetQuad extends AppWidgetProvider {
    @Override
    public void onUpdate(Context ctx, AppWidgetManager m, int[] ids) {
        CoachWidgetBg.schedule(ctx); // 1시간 날씨·컨디션 새로 고침(이미 걸려 있으면 그대로)
        for (int id : ids) CoachWidgetRender.updateQuad(ctx, m, id);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context ctx, AppWidgetManager m, int id, Bundle o) {
        CoachWidgetRender.updateQuad(ctx, m, id);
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
