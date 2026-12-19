package kr.workoutcoach.app.widget;

import android.content.Context;
import android.content.Intent;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * 웹앱(index.html)과 홈 화면 위젯을 잇는 앱 내부 플러그인.
 * update: 앱이 계산한 오늘의 요약(JSON)을 저장하고 위젯을 다시 그립니다.
 * consumeLaunch: 위젯을 눌러 앱이 열렸을 때 열어야 할 탭을 한 번만 돌려줍니다.
 */
@CapacitorPlugin(name = "CoachWidget")
public class CoachWidgetPlugin extends Plugin {
    private static String pendingTab = null;

    @Override
    public void load() {
        if (getActivity() != null) takeTab(getActivity().getIntent());
    }

    @Override
    protected void handleOnNewIntent(Intent intent) {
        super.handleOnNewIntent(intent);
        String t = takeTab(intent);
        if (t != null && hasListeners("widgetOpen")) {
            pendingTab = null;
            JSObject o = new JSObject();
            o.put("tab", t);
            notifyListeners("widgetOpen", o);
        }
    }

    private static String takeTab(Intent intent) {
        if (intent == null) return null;
        String t = intent.getStringExtra(CoachWidgetRender.EXTRA_TAB);
        if (t == null || t.isEmpty()) return null;
        intent.removeExtra(CoachWidgetRender.EXTRA_TAB);
        pendingTab = t;
        return t;
    }

    @PluginMethod
    public void update(PluginCall call) {
        String json = call.getString("json");
        if (json == null || json.length() > 20000) {
            call.reject("json");
            return;
        }
        Context ctx = getContext();
        CoachWidgetRender.save(ctx, json);
        CoachWidgetRender.refreshAll(ctx);
        call.resolve();
    }

    @PluginMethod
    public void consumeLaunch(PluginCall call) {
        JSObject o = new JSObject();
        if (pendingTab != null) o.put("tab", pendingTab);
        pendingTab = null;
        call.resolve(o);
    }
}
