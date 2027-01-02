package kr.workoutcoach.app.widget;

import android.content.Context;
import android.content.Intent;

import androidx.activity.result.ActivityResult;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;

import org.json.JSONObject;

import app.capgo.plugin.health.DawnRead;
import kr.workoutcoach.app.dawn.DawnCore;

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
        // 최근 앱 목록에서 다시 열 때(휴대폰이 예전 인텐트를 다시 줄 때)는 위젯을 누른 것이 아니라 다시 열지 않아요
        if ((intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return null;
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
        CoachWidgetBg.schedule(ctx);
        call.resolve();
    }

    @PluginMethod
    public void consumeLaunch(PluginCall call) {
        JSObject o = new JSObject();
        if (pendingTab != null) o.put("tab", pendingTab);
        pendingTab = null;
        call.resolve(o);
    }

    /* ---------- 새벽 동기화 ---------- */
    private void dawnResolve(PluginCall call) {
        final Context ctx = getContext();
        DawnRead.status(ctx, json -> {
            JSObject o = new JSObject();
            try {
                JSONObject st = new JSONObject(json);
                JSONObject inf = DawnCore.info(ctx);
                java.util.Iterator<String> it = st.keys();
                while (it.hasNext()) { String k = it.next(); o.put(k, st.get(k)); }
                it = inf.keys();
                while (it.hasNext()) { String k = it.next(); o.put(k, inf.get(k)); }
            } catch (Exception e) { o.put("err", String.valueOf(e.getMessage())); }
            call.resolve(o);
        });
    }

    @PluginMethod
    public void dawnStatus(PluginCall call) { dawnResolve(call); }

    @PluginMethod
    public void dawnPerm(PluginCall call) {
        try {
            startActivityForResult(call, DawnRead.permissionIntent(getContext()), "dawnPermDone");
        } catch (Exception e) {
            call.reject("헬스 커넥트 권한 화면을 열지 못했어요: " + e.getMessage());
        }
    }

    @ActivityCallback
    private void dawnPermDone(PluginCall call, ActivityResult result) {
        if (call == null) return;
        getContext().getSharedPreferences("coach_dawn", Context.MODE_PRIVATE).edit()
                .putInt("permCode", result == null ? -99 : result.getResultCode())
                .putLong("permAt", System.currentTimeMillis()).apply();
        dawnResolve(call);
    }

    /** 헬스 커넥트에서 직접 켜기: 이 앱 권한 화면을 열고, 안 되면 헬스 커넥트 설정 첫 화면 */
    @PluginMethod
    public void dawnSettings(PluginCall call) {
        try {
            startActivityForResult(call, DawnRead.settingsIntent(getContext(), true), "dawnSettingsDone");
        } catch (Exception e) {
            try {
                startActivityForResult(call, DawnRead.settingsIntent(getContext(), false), "dawnSettingsDone");
            } catch (Exception e2) {
                call.reject("헬스 커넥트 설정을 열지 못했어요: " + e2.getMessage());
            }
        }
    }

    @ActivityCallback
    private void dawnSettingsDone(PluginCall call, ActivityResult result) {
        if (call == null) return;
        dawnResolve(call);
    }

    @PluginMethod
    public void dawnPlan(PluginCall call) {
        String json = call.getString("json");
        if (json == null || json.length() > 60000) { call.reject("json"); return; }
        DawnCore.savePlan(getContext(), json);
        call.resolve(new JSObject().put("ok", true));
    }

    private static long num(String v) { try { return v == null ? 0L : (long) Double.parseDouble(v); } catch (Exception e) { return 0L; } }

    /** 웹앱의 가민 키를 새벽 작업용으로 이 폰의 키 저장소에 암호화해 둬요(on=false면 지움) */
    @PluginMethod
    public void dawnGarmin(PluginCall call) {
        try {
            if (Boolean.TRUE.equals(call.getBoolean("on", false)))
                kr.workoutcoach.app.dawn.GarminDawn.save(getContext(), call.getString("key", ""), call.getString("base", ""),
                        call.getString("jwt", ""), num(call.getString("jwtExp", "0")), call.getString("ua", ""));
            else kr.workoutcoach.app.dawn.GarminDawn.clear(getContext());
            call.resolve(new JSObject().put("ok", true));
        } catch (Exception e) {
            call.reject("가민 키를 저장하지 못했어요: " + e.getMessage());
        }
    }

    /** 헬스 커넥트(삼성 헬스) 연결 해제: 이 앱의 헬스 커넥트 권한을 모두 거둬요 */
    @PluginMethod
    public void hcRevoke(PluginCall call) {
        DawnRead.revokeAll(getContext(), json -> {
            try { call.resolve(new JSObject(json)); } catch (Exception e) { call.resolve(new JSObject().put("ok", false)); }
        });
    }

    @PluginMethod
    public void dawnRun(PluginCall call) {
        final Context ctx = getContext();
        DawnCore.testMorning(ctx, () -> dawnResolve(call));
    }
}
