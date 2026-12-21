package kr.workoutcoach.app;

import android.os.Bundle;

import com.getcapacitor.BridgeActivity;

import kr.workoutcoach.app.live.CoachAwake;
import kr.workoutcoach.app.live.CoachSpeech;
import kr.workoutcoach.app.widget.CoachWidgetPlugin;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        // 홈 화면 위젯과 웹앱을 잇는 앱 내부 플러그인
        registerPlugin(CoachWidgetPlugin.class);
        // 라이브 코칭: 음성 안내(내장 음성 엔진)와 화면 켜 두기
        registerPlugin(CoachSpeech.class);
        registerPlugin(CoachAwake.class);
        super.onCreate(savedInstanceState);
    }
}
