package kr.workoutcoach.app.widget;

import android.annotation.SuppressLint;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import kr.workoutcoach.app.MainActivity;

/**
 * 위젯 1시간 새로 고침: 앱을 닫아 둔 동안 휴대폰이 앱의 index.html을 화면 없이 열어(window.__WCBG)
 * 저장된 기록으로 컨디션 지수를 앱과 같은 코드로 다시 계산하고, 날씨를 앱과 같은 곳(기상청 키가 있으면 기상청, 없으면 Open-Meteo)에서 새로 받아 위젯에 넘겨요.
 * · 위치는 앱이 마지막으로 저장한 위치(정한 장소 또는 지난번 GPS 위치)만 써요. 새 권한을 묻지 않아요.
 * · 앱이 화면에 떠 있으면 건너뛰어요(앱이 직접 위젯을 새로 씀). 받는 동안 앱이 더 새 값을 넘겼으면 그 값을 덮지 않아요.
 * · 인터넷이 안 되면 날씨는 지난 값을 그대로 두고(위젯은 6시간 지난 날씨를 비워요), 컨디션만 다시 계산해요.
 */
public final class CoachWidgetBg {
    static final int JOB_ID = 7703;
    static final String PREFS = "coach_widget";
    private static final long TIMEOUT = 60000L;
    private static final String SHIM = "window.__WCBG=1;(function(){var B=window.WCBG,Q={},n=0;window.__wcbgHttp=function(id,r){var q=Q[id];delete Q[id];if(!q)return;try{if(typeof r==='string')r=JSON.parse(r)}catch(e){r={err:'bad'}}if(!r||r.err)q[1](new Error(r&&r.err||'net'));else q[0](r)};function http(o){return new Promise(function(res,rej){var id=++n;Q[id]=[res,rej];try{B.http(id,JSON.stringify(o||{}))}catch(e){delete Q[id];rej(e)}})}function np(x,m,o){return x==='CapacitorHttp'&&m==='request'?http(o):Promise.reject(new Error('no-plugin'))}window.Capacitor={isNativePlatform:function(){return true},getPlatform:function(){return 'android'},isPluginAvailable:function(x){return x==='CapacitorHttp'},nativePromise:np,Plugins:{CapacitorHttp:{request:http}}}})();";

    private static WebView cur = null;
    private static Runnable curFinish = null;

    public interface Done { void on(String msg); }

    private CoachWidgetBg() {}

    static boolean anyWidget(Context c) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            for (Class<?> k : new Class<?>[]{CoachWidgetWide.class, CoachWidgetSmall.class, CoachWidgetQuad.class}) {
                int[] ids = m.getAppWidgetIds(new ComponentName(c, k));
                if (ids != null && ids.length > 0) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    /** 홈 화면에 위젯이 하나라도 있으면 1시간 작업을 걸고, 없으면 꺼요(이미 걸려 있으면 그대로) */
    public static void schedule(Context c) {
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        if (!anyWidget(c)) { js.cancel(JOB_ID); return; }
        try {
            List<JobInfo> all = js.getAllPendingJobs();
            for (JobInfo j : all) if (j.getId() == JOB_ID && j.getIntervalMillis() == 3600000L) return;
            JobInfo ji = new JobInfo.Builder(JOB_ID, new ComponentName(c, CoachWidgetJob.class))
                    .setPeriodic(3600000L, 15 * 60000L)
                    .setPersisted(true)
                    .build();
            js.schedule(ji);
        } catch (Exception ignored) {}
    }

    static void note(Context c, String msg) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putLong("bgAt", System.currentTimeMillis()).putString("bgMsg", msg).apply();
    }

    /** 작업이 멈추라고 할 때: 열어 둔 화면 없는 페이지를 닫아요 */
    static void abort() {
        new Handler(Looper.getMainLooper()).post(() -> { if (curFinish != null) curFinish.run(); });
    }

    /** 메인 스레드에서 불러요. done은 꼭 한 번 불려요 */
    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    static void run(Context ctx, Done done) {
        final Context app = ctx.getApplicationContext();
        if (MainActivity.FG) { note(app, "앱이 열려 있어 건너뜀"); done.on("fg"); return; }
        if (cur != null) { done.on("busy"); return; }
        final Handler h = new Handler(Looper.getMainLooper());
        final long started = System.currentTimeMillis();
        final WebView w;
        try {
            w = new WebView(app);
        } catch (Throwable t) {
            note(app, "화면 없는 페이지를 열지 못함: " + t.getClass().getSimpleName());
            done.on("nowebview");
            return;
        }
        cur = w;
        final boolean[] fin = {false};
        final String[] result = {null};
        final Runnable finish = () -> {
            if (fin[0]) return;
            fin[0] = true;
            String msg = apply(app, result[0], started);
            note(app, msg);
            try { w.stopLoading(); } catch (Throwable ignored) {}
            try { w.removeJavascriptInterface("WCBG"); } catch (Throwable ignored) {}
            try { w.destroy(); } catch (Throwable ignored) {}
            cur = null;
            curFinish = null;
            done.on(msg);
        };
        curFinish = () -> { if (result[0] == null) result[0] = "{\"ok\":0,\"err\":\"멈춤\"}"; finish.run(); };

        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setGeolocationEnabled(false);
        s.setBlockNetworkImage(true);
        s.setMediaPlaybackRequiresUserGesture(true);

        w.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void http(final int id, final String json) {
                new Thread(() -> {
                    String r = fetch(json);
                    h.post(() -> {
                        if (fin[0]) return;
                        try { w.evaluateJavascript("window.__wcbgHttp(" + id + "," + JSONObject.quote(r) + ")", null); } catch (Throwable ignored) {}
                    });
                }).start();
            }

            @JavascriptInterface
            public String night() {
                return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("night", "");
            }

            @JavascriptInterface
            public void done(final String json) {
                h.post(() -> { if (result[0] == null) result[0] = json; finish.run(); });
            }
        }, "WCBG");

        w.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return serve(app, r.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return true; // 다른 주소로 옮겨 가지 않아요
            }
        });
        try { w.resumeTimers(); } catch (Throwable ignored) {}
        h.postDelayed(() -> { if (!fin[0]) { if (result[0] == null) result[0] = "{\"ok\":0,\"err\":\"시간 초과\"}"; finish.run(); } }, TIMEOUT);
        // 앱과 같은 주소(https://localhost)로 열어야 앱이 저장한 기록·설정을 같이 읽어요
        w.loadUrl("https://localhost/");
    }

    /** 결과를 위젯에 넣어요. 돌려주는 글은 상태 기록용 */
    private static String apply(Context c, String res, long started) {
        try {
            if (res == null) return "결과 없음";
            JSONObject o = new JSONObject(res);
            if (o.optInt("ok", 0) != 1) return "계산 실패: " + o.optString("err", "");
            String json = o.optString("json", "");
            if (json.isEmpty() || json.length() > 20000) return "결과가 비었거나 너무 큼";
            JSONObject had = CoachWidgetRender.load(c);
            if (had != null && had.optLong("at", 0) > started) return "앱이 더 새 값을 넘겨 그대로 둠";
            if (MainActivity.FG) return "그사이 앱이 열려 그대로 둠";
            CoachWidgetRender.save(c, json);
            CoachWidgetRender.refreshAll(c);
            String wx = o.optBoolean("wxNew", false) ? "날씨 새로 받음" : o.optString("wxErr", "").isEmpty() ? "날씨는 아직 새것이라 그대로" : "날씨 못 받음(지난 값 유지): " + o.optString("wxErr");
            String nt = o.optString("night", "");
            return "위젯 새로 고침 · 컨디션 다시 계산 · " + wx + (nt.isEmpty() ? "" : " · 어젯밤 값 반영(" + nt + ")");
        } catch (Exception e) {
            return "결과를 읽지 못함";
        }
    }

    private static WebResourceResponse empty(int code) {
        Map<String, String> hd = new HashMap<>();
        return new WebResourceResponse("text/plain", "utf-8", code, code == 404 ? "Not Found" : "Blocked", hd, new ByteArrayInputStream(new byte[0]));
    }

    private static String mime(String p) {
        String l = p.toLowerCase();
        if (l.endsWith(".html")) return "text/html";
        if (l.endsWith(".js") || l.endsWith(".mjs")) return "application/javascript";
        if (l.endsWith(".css")) return "text/css";
        if (l.endsWith(".json") || l.endsWith(".webmanifest")) return "application/json";
        if (l.endsWith(".png")) return "image/png";
        if (l.endsWith(".svg")) return "image/svg+xml";
        if (l.endsWith(".woff2")) return "font/woff2";
        if (l.endsWith(".wasm")) return "application/wasm";
        return "application/octet-stream";
    }

    /** https://localhost/… 는 앱 안에 들어 있는 파일(assets/public)로 답하고, 그 밖의 주소는 막아요 */
    static WebResourceResponse serve(Context c, Uri u) {
        try {
            if (u == null || !"https".equals(u.getScheme()) || !"localhost".equals(u.getHost())) return empty(403);
            String p = u.getPath();
            if (p == null || p.isEmpty() || "/".equals(p)) p = "/index.html";
            if (p.contains("..")) return empty(403);
            InputStream in = c.getAssets().open("public" + p);
            if (!p.equals("/index.html")) return new WebResourceResponse(mime(p), null, in);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[65536];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            in.close();
            String html = new String(bo.toByteArray(), StandardCharsets.UTF_8);
            int i = html.indexOf("<head>");
            String tag = "<script>" + SHIM + "</script>";
            html = i >= 0 ? html.substring(0, i + 6) + tag + html.substring(i + 6) : tag + html;
            return new WebResourceResponse("text/html", "utf-8", new ByteArrayInputStream(html.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return empty(404);
        }
    }

    /** 앱의 CapacitorHttp와 같은 모양으로 답해요: {status, headers, data(글)} / 실패는 {err} */
    static String fetch(String json) {
        HttpURLConnection k = null;
        try {
            JSONObject o = new JSONObject(json);
            String url = o.optString("url", "");
            if (!url.startsWith("https://")) return new JSONObject().put("err", "https만 허용").toString();
            String method = o.optString("method", "GET").toUpperCase();
            k = (HttpURLConnection) new URL(url).openConnection();
            k.setRequestMethod(method);
            k.setInstanceFollowRedirects(true);
            k.setUseCaches(false);
            k.setConnectTimeout(Math.max(3000, Math.min(20000, o.optInt("connectTimeout", 15000))));
            k.setReadTimeout(Math.max(3000, Math.min(30000, o.optInt("readTimeout", 15000))));
            JSONObject hd = o.optJSONObject("headers");
            if (hd != null) {
                Iterator<String> it = hd.keys();
                while (it.hasNext()) { String key = it.next(); k.setRequestProperty(key, hd.optString(key)); }
            }
            if (o.has("data") && !"GET".equals(method)) {
                Object d = o.opt("data");
                byte[] body = (d instanceof String ? (String) d : String.valueOf(d)).getBytes(StandardCharsets.UTF_8);
                k.setDoOutput(true);
                if (hd == null || !hd.has("Content-Type")) k.setRequestProperty("Content-Type", "application/json");
                OutputStream os = k.getOutputStream();
                os.write(body);
                os.close();
            }
            int st = k.getResponseCode();
            InputStream in = st >= 400 ? k.getErrorStream() : k.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            if (in != null) {
                byte[] b = new byte[16384];
                int n, tot = 0;
                while ((n = in.read(b)) > 0) { bo.write(b, 0, n); tot += n; if (tot > 3 * 1024 * 1024) break; }
                in.close();
            }
            JSONObject h = new JSONObject();
            for (Map.Entry<String, List<String>> e : k.getHeaderFields().entrySet()) {
                if (e.getKey() == null || e.getValue() == null || e.getValue().isEmpty()) continue;
                h.put(e.getKey(), e.getValue().get(0));
            }
            return new JSONObject().put("status", st).put("headers", h).put("data", new String(bo.toByteArray(), StandardCharsets.UTF_8)).toString();
        } catch (Exception e) {
            try { return new JSONObject().put("err", e.getClass().getSimpleName()).toString(); } catch (Exception x) { return "{\"err\":\"net\"}"; }
        } finally {
            if (k != null) try { k.disconnect(); } catch (Exception ignored) {}
        }
    }

    /** 앱에 보여 줄 상태(지난 실행 시각·결과) */
    public static JSONObject info(Context c) {
        JSONObject o = new JSONObject();
        try {
            SharedPreferences s = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            o.put("at", s.getLong("bgAt", 0));
            o.put("msg", s.getString("bgMsg", ""));
            o.put("on", anyWidget(c));
        } catch (Exception ignored) {}
        return o;
    }
}
