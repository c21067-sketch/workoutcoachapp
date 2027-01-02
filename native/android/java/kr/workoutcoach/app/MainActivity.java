package kr.workoutcoach.app;

import android.os.Bundle;

import com.getcapacitor.BridgeActivity;

import kr.workoutcoach.app.live.CoachAwake;
import kr.workoutcoach.app.live.CoachSpeech;
import kr.workoutcoach.app.widget.CoachWidgetBg;
import kr.workoutcoach.app.widget.CoachWidgetPlugin;

public class MainActivity extends BridgeActivity {
    /** 앱 화면이 지금 떠 있는지(위젯 1시간 새로 고침은 앱이 떠 있으면 건너뛰어요) */
    public static volatile boolean FG = false;

    @Override
    public void onResume() {
        super.onResume();
        FG = true;
    }

    @Override
    public void onPause() {
        FG = false;
        super.onPause();
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        // 홈 화면 위젯과 웹앱을 잇는 앱 내부 플러그인
        registerPlugin(CoachWidgetPlugin.class);
        // 라이브 코칭: 음성 안내(내장 음성 엔진)와 화면 켜 두기
        registerPlugin(CoachSpeech.class);
        registerPlugin(CoachAwake.class);
        super.onCreate(savedInstanceState);
        // 홈 화면에 위젯이 있으면 1시간마다 날씨·컨디션을 새로 고치는 작업을 걸어 둬요
        CoachWidgetBg.schedule(this);
    }
}
