package kr.workoutcoach.app;

import android.os.Bundle;

import com.getcapacitor.BridgeActivity;

import kr.workoutcoach.app.widget.CoachWidgetPlugin;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        // 홈 화면 위젯과 웹앱을 잇는 앱 내부 플러그인
        registerPlugin(CoachWidgetPlugin.class);
        super.onCreate(savedInstanceState);
    }
}
