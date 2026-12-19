package kr.workoutcoach.app.widget;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.os.Bundle;

/** 홈 화면 위젯: 건강 지표 4개(2×2) — 컨디션 · 야외 지수 · 바디 배터리 · 안정시 심박 */
public class CoachWidgetQuad extends AppWidgetProvider {
    @Override
    public void onUpdate(Context ctx, AppWidgetManager m, int[] ids) {
        for (int id : ids) CoachWidgetRender.updateQuad(ctx, m, id);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context ctx, AppWidgetManager m, int id, Bundle o) {
        CoachWidgetRender.updateQuad(ctx, m, id);
    }
}
