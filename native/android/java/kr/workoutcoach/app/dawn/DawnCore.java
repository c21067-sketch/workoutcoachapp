package kr.workoutcoach.app.dawn;

import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

import app.capgo.plugin.health.DawnRead;
import kr.workoutcoach.app.R;

/**
 * 새벽 동기화: 앱이 꺼져 있어도 아침 알림 시각에 헬스 커넥트에서 어젯밤 수면·HRV·안정시 심박을 읽어
 * 아침 알림과 홈 화면 위젯을 새로 씁니다. 30분마다 새 운동이 들어왔는지도 봅니다.
 * 웹앱(index.html)은 앞으로 7일의 계획 문구와 기준값을 plan(JSON)으로 넘겨 둡니다.
 */
public final class DawnCore {
    static final String PREFS = "coach_dawn";
    static final String ACT_MORNING = "kr.workoutcoach.app.DAWN_MORNING";
    static final String ACT_RETRY = "kr.workoutcoach.app.DAWN_RETRY";
    static final int JOB_POST = 7701;
    static final int NOTI_MORNING = 7101;
    static final int NOTI_POST = 7300;
    static final String CH_MORNING = "coach-morning";
    static final String CH_POST = "coach-post";
    static final String EXTRA_TAB = "kr.workoutcoach.app.WIDGET_TAB";
    private static final int MAX_RETRY = 3;

    private DawnCore() {}

    static SharedPreferences sp(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    public static JSONObject plan(Context c) {
        try { return new JSONObject(sp(c).getString("plan", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    public static void savePlan(Context c, String json) {
        sp(c).edit().putString("plan", json).apply();
        scheduleAll(c);
    }

    static String ymd(Calendar k) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(k.getTime());
    }

    /** 다음 새벽 실행 시각: 아침 알림이 켜져 있으면 그 시각, 꺼져 있으면 6시(위젯만 갱신) */
    static long nextMorning(Context c, boolean skipToday) {
        JSONObject p = plan(c);
        String t = p.optBoolean("noti", false) ? p.optString("time", "07:00") : "06:00";
        int h = 7, m = 0;
        try { String[] a = t.split(":"); h = Integer.parseInt(a[0]); m = Integer.parseInt(a[1]); } catch (Exception ignored) {}
        Calendar k = Calendar.getInstance();
        k.set(Calendar.HOUR_OF_DAY, h); k.set(Calendar.MINUTE, m); k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0);
        String done = sp(c).getString("doneDay", "");
        if (k.getTimeInMillis() <= System.currentTimeMillis() + 30000 || skipToday || ymd(k).equals(done)) k.add(Calendar.DAY_OF_MONTH, 1);
        return k.getTimeInMillis();
    }

    private static PendingIntent alarmPi(Context c, String action, int code) {
        Intent i = new Intent(c, DawnReceiver.class).setAction(action);
        return PendingIntent.getBroadcast(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static boolean exact(AlarmManager am) {
        return Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
    }

    private static void setAlarm(Context c, long at, String action, int code) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = alarmPi(c, action, code);
        try {
            if (exact(am)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        }
    }

    private static void cancelAlarm(Context c, String action, int code) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(alarmPi(c, action, code));
    }

    /** 계획에 맞춰 새벽 알람과 새 운동 확인 작업을 걸거나 끕니다 */
    public static void scheduleAll(Context c) {
        JSONObject p = plan(c);
        boolean on = p.optBoolean("on", false);
        if (on) {
            long at = nextMorning(c, false);
            sp(c).edit().putLong("nextAt", at).apply();
            setAlarm(c, at, ACT_MORNING, 7711);
        } else {
            cancelAlarm(c, ACT_MORNING, 7711);
            cancelAlarm(c, ACT_RETRY, 7712);
            sp(c).edit().putLong("nextAt", 0).apply();
        }
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        if (on && p.optBoolean("post", false)) {
            if (sp(c).getLong("postSince", 0) == 0) sp(c).edit().putLong("postSince", System.currentTimeMillis()).apply();
            boolean has = false;
            for (JobInfo j : js.getAllPendingJobs()) if (j.getId() == JOB_POST) has = true;
            if (!has) {
                JobInfo ji = new JobInfo.Builder(JOB_POST, new ComponentName(c, DawnJob.class))
                        .setPeriodic(30 * 60 * 1000L)
                        .setPersisted(true)
                        .build();
                try { js.schedule(ji); } catch (Exception ignored) {}
            }
        } else {
            js.cancel(JOB_POST);
            sp(c).edit().putLong("postSince", 0).apply();
        }
    }

    static PendingIntent openApp(Context c, String tab, int code) {
        Intent i = c.getPackageManager().getLaunchIntentForPackage(c.getPackageName());
        if (i == null) i = new Intent();
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        i.putExtra(EXTRA_TAB, tab);
        return PendingIntent.getActivity(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void channel(Context c, String id, String name, String desc) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(id) != null) return;
        NotificationChannel ch = new NotificationChannel(id, name, NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription(desc);
        nm.createNotificationChannel(ch);
    }

    static void notify(Context c, int id, String ch, String title, String body, String tab) {
        if (CH_MORNING.equals(ch)) channel(c, ch, "아침 코치 브리핑", "오늘의 컨디션과 훈련 안내");
        else channel(c, ch, "운동 분석 완료", "새 운동이 들어오면 알려 줘요");
        NotificationCompat.Builder b = new NotificationCompat.Builder(c, ch)
                .setSmallIcon(R.drawable.cw_noti)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setContentIntent(openApp(c, tab, 40000 + id));
        try { NotificationManagerCompat.from(c).notify(id, b.build()); } catch (SecurityException ignored) {}
    }

    static String hm(long min) {
        long h = min / 60, m = min % 60;
        return h > 0 ? h + "시간" + (m > 0 ? " " + m + "분" : "") : m + "분";
    }

    /** 오늘 날짜의 계획 문구 */
    static JSONObject itemFor(JSONObject p, String day) {
        JSONArray a = p.optJSONArray("items");
        if (a == null) return null;
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i);
            if (x != null && day.equals(x.optString("day"))) return x;
        }
        return null;
    }

    /** 새벽 실행: 어젯밤 데이터를 읽고 위젯과 알림을 씁니다. done은 다 끝나면 부릅니다 */
    static void runMorning(Context c, boolean retry, Runnable done) {
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try { runMorningBlocking(app, retry, false); } catch (Exception ignored) {}
            finally { done.run(); }
        }).start();
    }

    /** 설정의 '지금 해 보기': 예약은 건드리지 않고 지금 읽어 알림 한 번 */
    public static void testMorning(Context c, Runnable done) {
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try { runMorningBlocking(app, false, true); } catch (Exception ignored) {}
            finally { done.run(); }
        }).start();
    }

    /** 헬스 커넥트를 읽고, 가민 키가 있으면 가민에서도 받아 합친 뒤 알림 · 위젯을 써요(가민 값이 있으면 가민 값을 먼저 써요) */
    static void runMorningBlocking(Context c, boolean retry, boolean test) throws Exception {
        final String[] hc = {null};
        final java.util.concurrent.CountDownLatch l = new java.util.concurrent.CountDownLatch(1);
        DawnRead.readNight(c, j -> { hc[0] = j; l.countDown(); });
        try { l.await(12, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        JSONObject n;
        try { n = new JSONObject(hc[0] == null ? "{}" : hc[0]); } catch (Exception e) { n = new JSONObject(); }
        String today = ymd(Calendar.getInstance());
        if (!n.has("day")) n.put("day", today);
        if (GarminDawn.enabled(c)) {
            try {
                JSONObject g = GarminDawn.fetch(c, today);
                boolean any = false;
                for (String k : new String[]{"sleepMin", "hrv", "rhr"}) if (g.has(k)) { n.put(k, g.get(k)); any = true; }
                for (String k : new String[]{"hrvWk", "hrvLo", "hrvHi"}) if (g.has(k)) n.put(k, g.get(k));
                if (any) { if (n.has("err")) n.put("hcErr", n.optString("err")); n.remove("err"); n.put("src", n.has("fail") ? "garmin" : "garmin+hc"); }
            } catch (Exception e) {
                n.put("gErr", GarminDawn.why(e));
            }
        }
        handleNight(c, n.toString(), retry, test);
    }

    private static void handleNight(Context c, String json, boolean retry, boolean test) throws Exception {
        JSONObject n = new JSONObject(json);
        JSONObject p = plan(c);
        Calendar now = Calendar.getInstance();
        String today = ymd(now);
        boolean has = n.has("sleepMin") || n.has("hrv");
        boolean gOn = GarminDawn.enabled(c);
        // 가민 키가 있으면 헬스 커넥트가 없거나 권한이 없어도 실패로 보지 않아요(가민 값만으로 알림을 써요)
        boolean err = n.has("err") && !gOn;
        SharedPreferences.Editor e = sp(c).edit();
        e.putLong("lastRun", System.currentTimeMillis());
        String srcTxt = n.optString("src", "").startsWith("garmin") ? " (가민)" : has ? " (헬스 커넥트)" : "";
        // 단계별 결과: 헬스 커넥트 · 가민
        String hcTxt = n.has("err") || n.has("hcErr") ? "헬스 커넥트 안 씀(" + n.optString("err", n.optString("hcErr")) + ")"
                : n.optJSONArray("fail") != null && n.optJSONArray("fail").length() >= 3 ? "헬스 커넥트 읽기 권한 없음"
                : "헬스 커넥트 읽음";
        String gTxt = !gOn ? "" : n.has("gErr") ? " · 가민 실패: " + n.optString("gErr")
                : n.optString("src", "").startsWith("garmin") ? " · 가민 받음" : " · 가민: 아직 어젯밤 기록 없음";
        e.putString("lastMsg", (err ? "헬스 커넥트를 읽지 못함: " + n.optString("err") : has ? "어젯밤 데이터 반영" + srcTxt : "아직 어젯밤 데이터 없음") + " · " + hcTxt + gTxt + (retry ? " (다시 확인)" : ""));
        e.putString("night", json);
        e.apply();

        // 위젯: 어젯밤 데이터를 함께 그려요
        if (has || n.has("rhr")) {
            c.getSharedPreferences("coach_widget", Context.MODE_PRIVATE).edit().putString("night", json).apply();
            refreshWidgets(c);
        }

        String line = nightLine(n);
        JSONObject base = p.optJSONObject("base");
        StringBuilder notes = new StringBuilder();
        if (n.has("sleepMin") && n.optLong("sleepMin") < 360) notes.append("잠이 6시간보다 짧았어요. ");
        if (n.has("hrvLo") && (n.has("hrvWk") || n.has("hrv"))) {
            // 가민에서 받은 날: 가민처럼 주간 평균을 가민 평소 범위와 비교해요(앱의 HRV 판정과 같은 기준)
            double lo = n.optDouble("hrvLo"), hi = n.optDouble("hrvHi"), v = n.has("hrvWk") ? n.optDouble("hrvWk") : n.optDouble("hrv");
            if (lo > 0 && v < lo)
                notes.append("HRV ").append(n.has("hrvWk") ? "주간 평균 " : "").append(Math.round(v)).append("ms가 가민 평소 범위(").append(Math.round(lo)).append("~").append(Math.round(hi)).append("ms)보다 낮아요. ");
        } else if (base != null && n.has("hrv")) {
            double lo = base.optDouble("hrvLo", 0), hi = base.optDouble("hrvHi", 0);
            if (lo > 0 && n.optDouble("hrv") < lo)
                notes.append("HRV가 ").append(base.optString("lab", "평소 범위")).append("(").append(Math.round(lo)).append("~").append(Math.round(hi)).append("ms)보다 낮아요. ");
        }
        if (base != null && n.has("rhr")) {
            double rb = base.optDouble("rhr", 0);
            if (rb > 0 && n.optDouble("rhr") >= rb + 7)
                notes.append("안정시 심박이 평소(").append(Math.round(rb)).append(")보다 높아요. ");
        }
        boolean flag = notes.length() > 0;

        if (!p.optBoolean("noti", false) && !test) {
            sp(c).edit().putString("doneDay", today).apply();
            scheduleNext(c);
            return;
        }
        JSONObject it = itemFor(p, today);
        String title, body;
        String plan = it == null ? "앱을 열면 오늘 어떤 강도로 운동할지 알려 드려요." : it.optString("body", "");
        boolean race = it != null && it.optBoolean("race");
        boolean hard = it != null && it.optBoolean("hard");
        boolean rest = it != null && it.optBoolean("rest");
        if (has) {
            if (flag && !race && hard) title = "🟠 회복 신호가 있어요 → 오늘 계획은 강도를 낮춰요";
            else if (flag && !race && !rest) title = "🟠 회복 신호가 있어요 → 오늘은 가볍게";
            else title = it != null ? it.optString("title", "🌅 오늘의 컨디션") : "🌅 어젯밤 기록이 들어왔어요";
            body = line + " " + notes + plan;
            if (retry) title = title + " (어젯밤 데이터 반영)";
        } else if (retry && !test) {
            // 다시 봤는데도 없으면 알림을 또 띄우지 않아요
            int r = sp(c).getInt("retry", 0);
            if (r < MAX_RETRY) { sp(c).edit().putInt("retry", r + 1).apply(); setAlarm(c, System.currentTimeMillis() + 40 * 60000L, ACT_RETRY, 7712); }
            else { sp(c).edit().putString("doneDay", today).apply(); scheduleNext(c); }
            return;
        } else {
            title = it != null ? it.optString("title", "🌅 오늘의 컨디션") : "🌅 오늘의 컨디션을 확인해요";
            String miss = gOn && n.has("gErr") ? "가민에서 어젯밤 기록을 받지 못했어요(" + n.optString("gErr") + "). 40분 뒤 다시 받아 볼게요. "
                    : gOn ? "어젯밤 수면·HRV가 아직 가민에 안 올라왔어요. 가민 커넥트 앱이 동기화되면 다시 알려 드려요. "
                    : "어젯밤 수면·HRV가 아직 헬스 커넥트에 안 들어왔어요. 워치 앱이 동기화되면 다시 알려 드려요. ";
            body = (err ? "헬스 커넥트를 읽지 못해서 지난 데이터 기준이에요. " : miss) + plan;
        }
        if (test) { notify(c, NOTI_MORNING, CH_MORNING, "[시험] " + title, body.trim(), "home"); return; }
        notify(c, NOTI_MORNING, CH_MORNING, title, body.trim(), "home");
        if (!has && !err) {
            sp(c).edit().putInt("retry", 0).apply();
            setAlarm(c, System.currentTimeMillis() + 40 * 60000L, ACT_RETRY, 7712);
        } else {
            sp(c).edit().putString("doneDay", today).apply();
        }
        scheduleNext(c);
    }

    static void scheduleNext(Context c) {
        JSONObject p = plan(c);
        if (!p.optBoolean("on", false)) return;
        long at = nextMorning(c, ymd(Calendar.getInstance()).equals(sp(c).getString("doneDay", "")));
        sp(c).edit().putLong("nextAt", at).apply();
        setAlarm(c, at, ACT_MORNING, 7711);
    }

    static String nightLine(JSONObject n) {
        StringBuilder s = new StringBuilder();
        if (n.has("sleepMin")) s.append("수면 ").append(hm(n.optLong("sleepMin")));
        if (n.has("hrv")) s.append(s.length() > 0 ? " · " : "").append("HRV ").append(Math.round(n.optDouble("hrv"))).append("ms");
        if (n.has("rhr")) s.append(s.length() > 0 ? " · " : "").append("안정시 심박 ").append(n.optLong("rhr"));
        return s.length() > 0 ? "어젯밤 " + s + "." : "";
    }

    static void refreshWidgets(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        for (String cls : new String[]{"CoachWidgetWide", "CoachWidgetSmall", "CoachWidgetQuad"}) {
            ComponentName cn = new ComponentName(c.getPackageName(), "kr.workoutcoach.app.widget." + cls);
            int[] ids = m.getAppWidgetIds(cn);
            if (ids == null || ids.length == 0) continue;
            Intent i = new Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setComponent(cn);
            i.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids);
            c.sendBroadcast(i);
        }
    }

    static String kindKo(String t) {
        if (t == null) return "운동";
        switch (t) {
            case "running": case "street_running": case "trail_running": return "러닝";
            case "treadmill_running": return "트레드밀 러닝";
            case "road_biking": case "mountain_biking": case "gravel_cycling": return "사이클";
            case "indoor_cycling": return "실내 사이클";
            case "lap_swimming": case "open_water_swimming": return "수영";
            case "strength_training": return "근력 운동";
            case "rucking": return "러킹";
            case "runningTreadmill": return "트레드밀 러닝";
            case "cycling": return "사이클";
            case "bikingStationary": return "실내 사이클";
            case "walking": return "걷기";
            case "hiking": return "하이킹";
            case "swimming": case "swimmingPool": case "swimmingOpenWater": return "수영";
            case "strengthTraining": case "traditionalStrengthTraining": case "weightlifting": return "근력 운동";
            case "crossTraining": return "HIIT";
            case "yoga": return "요가";
            case "soccer": return "축구";
            case "climbing": return "클라이밍";
            default: return "운동";
        }
    }

    /** 주기 작업: 새 운동이 들어왔으면 알려요 */
    static void runPostCheck(Context c, Runnable done) {
        final Context app = c.getApplicationContext();
        JSONObject p = plan(app);
        if (!p.optBoolean("on", false) || !p.optBoolean("post", false)) { done.run(); return; }
        long since = sp(app).getLong("postSince", 0);
        if (since == 0) { sp(app).edit().putLong("postSince", System.currentTimeMillis()).apply(); done.run(); return; }
        DawnRead.readSessions(app, since, json -> {
            try {
                JSONObject o = new JSONObject(json);
                JSONArray a = o.optJSONArray("list");
                if (a == null) a = new JSONArray();
                // 가민 키가 있으면 가민 활동 목록도 봐요(헬스 커넥트가 없어도 새 운동을 알 수 있게). 같은 운동은 시작 시각 5분 안이면 하나로 봐요.
                if (GarminDawn.enabled(app)) {
                    try {
                        JSONArray g = GarminDawn.activitiesSince(app, since);
                        JSONArray m = new JSONArray();
                        for (int i = 0; i < g.length(); i++) m.put(g.getJSONObject(i));
                        for (int i = 0; i < a.length(); i++) {
                            JSONObject h = a.getJSONObject(i);
                            boolean dup = false;
                            for (int k = 0; k < g.length(); k++) if (Math.abs(g.getJSONObject(k).optLong("start") - h.optLong("start")) < 5 * 60000L) dup = true;
                            if (!dup) m.put(h);
                        }
                        java.util.List<JSONObject> s = new java.util.ArrayList<>();
                        for (int i = 0; i < m.length(); i++) s.add(m.getJSONObject(i));
                        java.util.Collections.sort(s, (x, y) -> Long.compare(y.optLong("end"), x.optLong("end")));
                        a = new JSONArray();
                        for (JSONObject x : s) a.put(x);
                    } catch (Exception ignored) {}
                }
                if (a != null && a.length() > 0) {
                    JSONObject x = a.getJSONObject(0);
                    long end = x.optLong("end"), start = x.optLong("start");
                    long maxEnd = since;
                    for (int i = 0; i < a.length(); i++) maxEnd = Math.max(maxEnd, a.getJSONObject(i).optLong("end"));
                    sp(app).edit().putLong("postSince", maxEnd).apply();
                    // 6시간보다 오래된 운동은 알리지 않아요(밀린 동기화)
                    if (System.currentTimeMillis() - end < 6 * 3600000L) {
                        String name = x.optString("title", "");
                        if (name.isEmpty()) name = kindKo(x.optString("type"));
                        long min = Math.max(1, (end - start) / 60000);
                        String hhmm = new SimpleDateFormat("HH:mm", Locale.KOREA).format(new Date(end));
                        String more = a.length() > 1 ? " 외 " + (a.length() - 1) + "건" : "";
                        notify(app, NOTI_POST, CH_POST, "✅ 새 운동이 들어왔어요",
                                name + " · " + hm(min) + " (" + hhmm + " 끝)" + more + ". 눌러서 RPE를 넣으면 코칭 3줄과 공유 카드를 바로 보여 드려요.", "post");
                    }
                }
            } catch (Exception ignored) {
            } finally { done.run(); }
        });
    }

    /** 웹앱에 보여 줄 상태 */
    public static JSONObject info(Context c) {
        JSONObject o = new JSONObject();
        try {
            SharedPreferences s = sp(c);
            o.put("on", plan(c).optBoolean("on", false));
            o.put("nextAt", s.getLong("nextAt", 0));
            o.put("lastRun", s.getLong("lastRun", 0));
            o.put("lastMsg", s.getString("lastMsg", ""));
            o.put("permCode", s.getInt("permCode", 0));
            o.put("garmin", GarminDawn.info(c));
            o.put("permAt", s.getLong("permAt", 0));
            o.put("night", s.getString("night", ""));
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            o.put("exact", am != null && exact(am));
        } catch (Exception ignored) {}
        return o;
    }
}
