package kr.workoutcoach.app.live;

import android.view.WindowManager;

import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/** 라이브 코칭 중에는 화면이 꺼지지 않게 합니다. 웹앱은 'KeepAwake' 이름으로 부릅니다. */
@CapacitorPlugin(name = "KeepAwake")
public class CoachAwake extends Plugin {
    private void set(boolean on, PluginCall call) {
        if (getActivity() == null) { call.resolve(); return; }
        getActivity().runOnUiThread(() -> {
            if (on) getActivity().getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else getActivity().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            call.resolve();
        });
    }

    @PluginMethod
    public void keepAwake(PluginCall call) { set(true, call); }

    @PluginMethod
    public void allowSleep(PluginCall call) { set(false, call); }
}
