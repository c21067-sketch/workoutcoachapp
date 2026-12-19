package kr.workoutcoach.app.widget;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.os.Bundle;

/** 홈 화면 위젯: 오늘의 코치(4×2) */
public class CoachWidgetWide extends AppWidgetProvider {
    @Override
    public void onUpdate(Context ctx, AppWidgetManager m, int[] ids) {
        for (int id : ids) CoachWidgetRender.update(ctx, m, id, true);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context ctx, AppWidgetManager m, int id, Bundle o) {
        CoachWidgetRender.update(ctx, m, id, true);
    }
}
