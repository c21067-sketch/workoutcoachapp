package kr.workoutcoach.app.live;

import android.os.Bundle;
import android.speech.tts.TextToSpeech;

import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.util.Locale;

/**
 * 라이브 자세 코칭의 음성 안내. 안드로이드 WebView에는 Web Speech(speechSynthesis)가 없어서
 * 휴대폰에 내장된 음성 엔진(TextToSpeech)으로 읽어 줍니다. 웹앱은 'TextToSpeech' 이름으로 부릅니다.
 */
@CapacitorPlugin(name = "TextToSpeech")
public class CoachSpeech extends Plugin {
    private TextToSpeech tts;
    private boolean ready = false;
    private int seq = 0;

    @Override
    public void load() {
        tts = new TextToSpeech(getContext(), status -> {
            ready = status == TextToSpeech.SUCCESS;
            if (ready) tts.setLanguage(Locale.KOREAN);
        });
    }

    @PluginMethod
    public void speak(PluginCall call) {
        String text = call.getString("text", "");
        if (tts == null || !ready) { call.reject("음성 엔진이 준비되지 않았어요"); return; }
        if (text == null || text.trim().isEmpty()) { call.resolve(); return; }
        String lang = call.getString("lang", "ko-KR");
        try { tts.setLanguage(Locale.forLanguageTag(lang)); } catch (Exception ignored) {}
        Float rate = call.getFloat("rate", 1.0f), pitch = call.getFloat("pitch", 1.0f), vol = call.getFloat("volume", 1.0f);
        tts.setSpeechRate(rate == null ? 1.0f : rate);
        tts.setPitch(pitch == null ? 1.0f : pitch);
        Bundle b = new Bundle();
        b.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, vol == null ? 1.0f : Math.max(0f, Math.min(1f, vol)));
        int mode = call.getInt("queueStrategy", 0) == 1 ? TextToSpeech.QUEUE_ADD : TextToSpeech.QUEUE_FLUSH;
        int r = tts.speak(text, mode, b, "cs" + (seq++));
        if (r == TextToSpeech.ERROR) call.reject("읽지 못했어요"); else call.resolve();
    }

    @PluginMethod
    public void stop(PluginCall call) {
        if (tts != null) tts.stop();
        call.resolve();
    }

    @Override
    protected void handleOnDestroy() {
        if (tts != null) { tts.stop(); tts.shutdown(); tts = null; }
        super.handleOnDestroy();
    }
}
