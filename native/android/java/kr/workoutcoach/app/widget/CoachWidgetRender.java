package kr.workoutcoach.app.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONObject;

import java.util.Calendar;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import kr.workoutcoach.app.MainActivity;
import kr.workoutcoach.app.R;

/** 두 위젯(오늘의 코치 4×2, 컨디션 2×2)을 그리는 곳. 앱과 같은 색·글자 크기를 씁니다. */
public final class CoachWidgetRender {
    static final String EXTRA_TAB = "kr.workoutcoach.app.WIDGET_TAB";
    private static final String PREFS = "coach_widget";
    private static final String KEY = "json";
    private static final String[] WD = {"일", "월", "화", "수", "목", "금", "토"};

    private CoachWidgetRender() {}

    /** 앱 화면과 같은 색 묶음 */
    static final class Pal {
        boolean dark; boolean system;
        int card, line, tx, tx2, tx3, acc, good, warn, crit, chip, track;
        static Pal of(Context ctx, String pref) {
            Pal p = new Pal();
            p.system = "system".equals(pref);
            if (p.system) {
                int m = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
                p.dark = m != Configuration.UI_MODE_NIGHT_NO;
            } else {
                p.dark = !"light".equals(pref);
            }
            if (p.dark) {
                p.card = 0xFF0E1217; p.line = 0xFF1F2731; p.tx = 0xFFEEF3F6; p.tx2 = 0xFFA3AEB9; p.tx3 = 0xFF6C7884;
                p.acc = 0xFFC6F432; p.good = 0xFF3FB950; p.warn = 0xFFE3A008; p.crit = 0xFFF85149; p.chip = 0xFF161C23; p.track = 0xFF222A33;
            } else {
                p.card = 0xFFFFFFFF; p.line = 0xFFE3E8EE; p.tx = 0xFF0F172A; p.tx2 = 0xFF475467; p.tx3 = 0xFF6B7787;
                p.acc = 0xFF4D7C0F; p.good = 0xFF1A7F37; p.warn = 0xFFB26B00; p.crit = 0xFFCF222E; p.chip = 0xFFF1F4F8; p.track = 0xFFE6EBF0;
            }
            return p;
        }
        int lv(String lv) {
            if ("good".equals(lv)) return good;
            if ("warn".equals(lv)) return warn;
            if ("crit".equals(lv)) return crit;
            return tx3;
        }
    }

    static void save(Context ctx, String json) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, json).apply();
    }

    /** 새벽 동기화가 남긴 오늘 아침 데이터(수면·HRV·안정시 심박). 오늘 것이 아니면 null */
    static JSONObject night(Context ctx, Calendar now) {
        String s = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("night", null);
        if (s == null) return null;
        try {
            JSONObject n = new JSONObject(s);
            return ymd(now).equals(n.optString("day")) ? n : null;
        } catch (Exception e) { return null; }
    }

    static String nightLine(JSONObject n) {
        if (n == null) return "";
        StringBuilder b = new StringBuilder();
        if (n.has("sleepMin")) { long m = n.optLong("sleepMin"); b.append("수면 ").append(m / 60).append("시간").append(m % 60 > 0 ? " " + (m % 60) + "분" : ""); }
        if (n.has("hrv")) b.append(b.length() > 0 ? " · " : "").append("HRV ").append(Math.round(n.optDouble("hrv"))).append("ms");
        if (n.has("rhr")) b.append(b.length() > 0 ? " · " : "").append("안정시 ").append(n.optLong("rhr"));
        return b.length() > 0 ? "어젯밤 " + b : "";
    }

    static JSONObject load(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String s = sp.getString(KEY, null);
        if (s == null) return null;
        try { return new JSONObject(s); } catch (Exception e) { return null; }
    }

    static void refreshAll(Context ctx) {
        AppWidgetManager m = AppWidgetManager.getInstance(ctx);
        for (int id : m.getAppWidgetIds(new ComponentName(ctx, CoachWidgetWide.class))) update(ctx, m, id, true);
        for (int id : m.getAppWidgetIds(new ComponentName(ctx, CoachWidgetSmall.class))) update(ctx, m, id, false);
        for (int id : m.getAppWidgetIds(new ComponentName(ctx, CoachWidgetQuad.class))) updateQuad(ctx, m, id);
    }

    /** 날짜 문자열(yyyy-MM-dd) 사이 날 수. 읽지 못하면 큰 값 */
    static int daysSince(String day, Calendar now) {
        try {
            String[] a = day.split("-");
            Calendar c = Calendar.getInstance();
            c.clear();
            c.set(Integer.parseInt(a[0]), Integer.parseInt(a[1]) - 1, Integer.parseInt(a[2]), 12, 0, 0);
            Calendar n = Calendar.getInstance();
            n.clear();
            n.set(now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH), 12, 0, 0);
            return (int) Math.round((n.getTimeInMillis() - c.getTimeInMillis()) / 86400000.0);
        } catch (Exception e) {
            return 9999;
        }
    }

    static String when(int dd) {
        return dd <= 0 ? "" : dd == 1 ? " · 어제" : " · " + dd + "일 전";
    }

    /** 지표 4개(2×2): 컨디션 · 지금 날씨 · 바디 배터리 고리 + 최근 안정시 심박 */
    static void updateQuad(Context ctx, AppWidgetManager m, int id) {
        RemoteViews v;
        int cell = quadCell(m, id);
        try {
            v = buildQuad(ctx, load(ctx), id, cell);
        } catch (Exception e) {
            v = buildQuad(ctx, null, id, cell);
        }
        m.updateAppWidget(id, v);
    }

    /** 칸 하나에 들어갈 그림 크기(dp): 위젯 크기에서 여백과 아래 글자 줄을 뺀 값. 크기를 모르면 64dp */
    static int quadCell(AppWidgetManager m, int id) {
        try {
            Bundle o = m.getAppWidgetOptions(id);
            int w = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0);
            int h = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0);
            if (w <= 0 || h <= 0) return 64;
            int c = Math.min((w - 16) / 2 - 4, (h - 16) / 2 - 4 - 17);
            return Math.max(44, Math.min(110, c));
        } catch (Exception e) {
            return 64;
        }
    }

    static RemoteViews buildQuad(Context ctx, JSONObject d, int id, int cellDp) {
        RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.cw_quad);
        Calendar now = Calendar.getInstance();
        Pal p = Pal.of(ctx, d == null ? "dark" : d.optString("theme", "dark"));
        float dens = Math.min(2.75f, ctx.getResources().getDisplayMetrics().density);
        // 그림은 칸 크기에 맞춰 그려요(너무 크면 위젯으로 넘기는 양이 커져서 180px까지만, 그 위는 칸이 늘려 보여 줘요)
        int px = Math.max(Math.round(44 * dens), Math.min(180, Math.round(cellDp * dens)));
        int[] lbl = {R.id.cw_q1l, R.id.cw_q2l, R.id.cw_q3l, R.id.cw_q4l};
        if (!p.system) {
            v.setInt(R.id.cw_root, "setBackgroundResource", p.dark ? R.drawable.cw_bg_dark : R.drawable.cw_bg_light);
            for (int x : lbl) v.setTextColor(x, p.tx2);
        }
        boolean fresh = d != null && ymd(now).equals(d.optString("day"));

        // 1. 컨디션(앱 코치 탭의 고리)
        String lv = fresh ? d.optString("lv", "info") : "info";
        int sc = fresh && !d.isNull("score") ? d.optInt("score", -1) : -1;
        String c1 = sc >= 0 ? String.valueOf(sc) : !fresh ? "—" : "good".equals(lv) ? "좋음" : "warn".equals(lv) ? "주의" : "crit".equals(lv) ? "휴식" : "—";
        int p1 = sc >= 0 ? sc : fresh ? ("good".equals(lv) ? 88 : "warn".equals(lv) ? 55 : "crit".equals(lv) ? 25 : 0) : 0;
        v.setImageViewBitmap(R.id.cw_q1, ring(px, dens, p1, p.lv(lv), p, c1, null));
        v.setTextViewText(R.id.cw_q1l, "컨디션");

        // 2. 지금 날씨: 기온과 특이사항(비·눈·뇌우, 곧 올 비·눈, 미세먼지 나쁨, 강한 바람 / 없으면 하늘 상태). 6시간 지난 날씨는 비워 둠
        JSONObject wx = d == null ? null : d.optJSONObject("wx");
        long wAt = wx == null ? 0 : wx.optLong("at", 0);
        boolean wxOk = wx != null && wAt > 0 && now.getTimeInMillis() - wAt < 6 * 3600000L && wx.has("t") && !wx.isNull("t");
        String kind = wxOk ? wx.optString("kind", "none") : "none";
        int kc = kindColor(kind, p);
        v.setImageViewBitmap(R.id.cw_q2, weather(px, wxOk ? wx : null, kc, p, now.getTimeInMillis()));
        String note = wxOk ? wx.optString("note", "") : "";
        v.setTextViewText(R.id.cw_q2l, note.isEmpty() ? "날씨" : note);
        if (wxOk && !"none".equals(kind)) v.setTextColor(R.id.cw_q2l, kc);
        else if (!p.system) v.setTextColor(R.id.cw_q2l, p.tx2);

        // 3. 라이브 자세 코칭(바디 배터리는 컨디션 지수와 겹쳐서 바꿨어요): 누르면 앱의 라이브 화면이 바로 열려요. 카메라는 시작을 눌러야 켜져요
        boolean tiny = cellDp < 56; // 가장 작게 줄인 위젯: 아래 글자를 짧게
        v.setImageViewBitmap(R.id.cw_q3, pose(px, p));
        v.setTextViewText(R.id.cw_q3l, tiny ? "자세" : "자세 코칭");

        // 4. 최근 안정시 심박(7일 안의 가장 최근 값)
        JSONObject rh = d == null ? null : d.optJSONObject("rhr");
        int rd = rh == null ? 9999 : daysSince(rh.optString("day", ""), now);
        int rv = rh != null && rd <= 7 ? rh.optInt("v", -1) : -1;
        JSONObject nt = night(ctx, now);
        if (nt != null && nt.has("rhr") && (rv <= 0 || rd > 0)) { rv = (int) nt.optLong("rhr"); rd = 0; }
        v.setImageViewBitmap(R.id.cw_q4, heart(px, dens, rv, p));
        v.setTextViewText(R.id.cw_q4l, rv > 0 && rd > 0 ? (tiny ? (rd == 1 ? "어제" : rd + "일 전") : "안정시" + when(rd)) : (tiny ? "심박" : "안정시 심박"));

        // 칸 밖(여백)은 예전처럼 홈, 칸마다는 그 정보로 바로(칸마다 다른 주소라 서로 덮어쓰지 않아요)
        v.setOnClickPendingIntent(R.id.cw_root, open(ctx, "home", 30000 + id));
        String[] go = {"w:cond", "w:wx", "w:pose", "w:rhr"};
        int[] cells = {R.id.cw_c1, R.id.cw_c2, R.id.cw_c3, R.id.cw_c4};
        for (int i = 0; i < 4; i++) v.setOnClickPendingIntent(cells[i], open(ctx, go[i], 50000 + id * 4 + i));
        return v;
    }

    /** 라이브 자세 코칭: 강조색이 옅게 도는 원 안에 카메라 그림과 ‘라이브’ */
    static Bitmap pose(int px, Pal p) {
        Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(Color.argb(p.dark ? 40 : 34, Color.red(p.acc), Color.green(p.acc), Color.blue(p.acc)));
        c.drawCircle(px / 2f, px / 2f, px / 2f - 1, bg);
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Math.max(2f, px * 0.025f));
        ring.setColor(Color.argb(p.dark ? 150 : 170, Color.red(p.acc), Color.green(p.acc), Color.blue(p.acc)));
        c.drawCircle(px / 2f, px / 2f, px / 2f - ring.getStrokeWidth(), ring);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTextSize(px * 0.32f);
        c.drawText("📷", px / 2f, px * 0.55f, tp);
        tp.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        tp.setColor(p.acc);
        tp.setTextSize(px * 0.13f);
        c.drawText("라이브", px / 2f, px * 0.80f, tp);
        return b;
    }

    /** 특이사항 종류별 색: 비·곧 비는 파랑, 눈은 하늘색, 뇌우는 보라, 미세먼지·바람은 주의색 */
    static int kindColor(String k, Pal p) {
        switch (k) {
            case "rain": case "soon": return p.dark ? 0xFF58A6FF : 0xFF0969DA;
            case "snow": return p.dark ? 0xFF9AD8FF : 0xFF1B7FB8;
            case "storm": return p.dark ? 0xFFC297FF : 0xFF8250DF;
            case "dust": case "wind": return p.warn;
            default: return p.tx3;
        }
    }

    /** 지금 날씨: 옅은 원 안에 날씨 그림 · 기온 · 체감(날씨가 90분 넘게 지났으면 몇 시간 전인지) */
    static Bitmap weather(int px, JSONObject wx, int kc, Pal p, long now) {
        Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        boolean tint = wx != null && !"none".equals(wx.optString("kind", "none"));
        bg.setColor(tint ? Color.argb(p.dark ? 52 : 34, Color.red(kc), Color.green(kc), Color.blue(kc)) : p.track);
        c.drawCircle(px / 2f, px / 2f, px / 2f - 1, bg);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextAlign(Paint.Align.CENTER);
        if (wx == null) {
            tp.setColor(p.tx3);
            tp.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            tp.setTextSize(px * 0.34f);
            c.drawText("—", px / 2f, px / 2f - (tp.descent() + tp.ascent()) / 2f, tp);
            return b;
        }
        String ic = wx.optString("ic", "");
        if (!ic.isEmpty()) {
            tp.setTextSize(px * 0.19f);
            c.drawText(ic, px / 2f, px * 0.31f, tp);
        }
        tp.setColor(p.tx);
        tp.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        String t = wx.optInt("t") + "°";
        tp.setTextSize(px * (t.length() <= 3 ? 0.31f : 0.26f));
        c.drawText(t, px / 2f + px * 0.02f, px * 0.63f, tp);
        tp.setTypeface(Typeface.DEFAULT);
        tp.setColor(p.tx3);
        tp.setTextSize(px * 0.115f);
        long age = now - wx.optLong("at", now);
        String sub = age > 90 * 60000L ? (age / 3600000L) + "시간 전 날씨"
                : wx.has("feels") && !wx.isNull("feels") && wx.optInt("feels") != wx.optInt("t") ? "체감 " + wx.optInt("feels") + "°" : "";
        if (!sub.isEmpty()) c.drawText(sub, px / 2f, px * 0.81f, tp);
        return b;
    }

    /** 안정시 심박: 옅은 빨간 원 안에 하트와 숫자(bpm) */
    static Bitmap heart(int px, float dens, int bpm, Pal p) {
        Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        boolean has = bpm > 0;
        bg.setColor(has ? Color.argb(p.dark ? 46 : 30, Color.red(p.crit), Color.green(p.crit), Color.blue(p.crit)) : p.track);
        c.drawCircle(px / 2f, px / 2f, px / 2f - 1, bg);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextAlign(Paint.Align.CENTER);
        if (!has) {
            tp.setColor(p.tx3);
            tp.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            tp.setTextSize(px * 0.34f);
            c.drawText("—", px / 2f, px / 2f - (tp.descent() + tp.ascent()) / 2f, tp);
            return b;
        }
        tp.setColor(p.crit);
        tp.setTextSize(px * 0.20f);
        c.drawText("♥", px / 2f, px * 0.32f, tp);
        tp.setColor(p.tx);
        tp.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        tp.setTextSize(px * 0.30f);
        c.drawText(String.valueOf(bpm), px / 2f, px * 0.64f, tp);
        tp.setTypeface(Typeface.DEFAULT);
        tp.setColor(p.tx3);
        tp.setTextSize(px * 0.13f);
        c.drawText("bpm", px / 2f, px * 0.82f, tp);
        return b;
    }

    static void update(Context ctx, AppWidgetManager m, int id, boolean wide) {
        JSONObject d = load(ctx);
        RemoteViews rv;
        Bitmap[] art = new Bitmap[2]; // 크기별 화면이 같은 그림을 함께 쓰도록(전송 크기 절약)
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                Map<SizeF, RemoteViews> map = new HashMap<>();
                if (wide) {
                    map.put(new SizeF(200f, 60f), build(ctx, d, true, 0, id, art));
                    map.put(new SizeF(200f, 145f), build(ctx, d, true, 1, id, art));
                    map.put(new SizeF(200f, 190f), build(ctx, d, true, 2, id, art));
                } else {
                    map.put(new SizeF(90f, 90f), build(ctx, d, false, 0, id, art));
                    map.put(new SizeF(90f, 160f), build(ctx, d, false, 1, id, art));
                }
                rv = new RemoteViews(map);
            } else {
                Bundle o = m.getAppWidgetOptions(id);
                int h = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0);
                int lvl = wide ? (h == 0 || h >= 190 ? 2 : h >= 145 ? 1 : 0) : (h == 0 || h >= 160 ? 1 : 0);
                rv = build(ctx, d, wide, lvl, id, art);
            }
        } catch (Exception e) {
            rv = build(ctx, null, wide, 1, id, new Bitmap[2]);
        }
        m.updateAppWidget(id, rv);
    }

    private static PendingIntent open(Context ctx, String tab, int code) {
        Intent i = new Intent(ctx, MainActivity.class);
        i.setAction("kr.workoutcoach.app.WIDGET_OPEN." + tab);
        i.putExtra(EXTRA_TAB, tab);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static long mondayStart(Calendar now) {
        Calendar c = (Calendar) now.clone();
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        int dow = c.get(Calendar.DAY_OF_WEEK); // 일=1 … 토=7
        c.add(Calendar.DAY_OF_MONTH, -((dow + 5) % 7));
        return c.getTimeInMillis();
    }

    private static String ymd(Calendar c) {
        return String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    static String km(double v) {
        if (v >= 100) return String.format(Locale.US, "%d", Math.round(v));
        /* 소수점 둘째 자리까지, 끝자리 0은 지움(12.25 → 12.25, 12.20 → 12.2) */
        String s = String.format(Locale.US, "%.2f", v);
        if (s.indexOf('.') >= 0) s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s;
    }

    static String dur(long s) {
        if (s <= 0) return "0분";
        long h = s / 3600, mi = (s % 3600) / 60;
        if (h > 0) return h + "시간 " + mi + "분";
        return Math.max(1, mi) + "분";
    }

    static String ago(long t, Calendar now) {
        if (t <= 0) return "";
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        long diff = now.getTimeInMillis() - t;
        Calendar d0 = (Calendar) now.clone();
        d0.set(Calendar.HOUR_OF_DAY, 0); d0.set(Calendar.MINUTE, 0); d0.set(Calendar.SECOND, 0); d0.set(Calendar.MILLISECOND, 0);
        long days = (d0.getTimeInMillis() - t) / 86400000L + (t < d0.getTimeInMillis() ? 1 : 0);
        String hm = String.format(Locale.US, "%d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
        if (diff < 0) return hm;
        if (diff < 3600000L) return Math.max(1, diff / 60000L) + "분 전";
        if (days <= 0) return "오늘 " + hm;
        if (days == 1) return "어제 " + hm;
        if (days < 7) return days + "일 전";
        return (c.get(Calendar.MONTH) + 1) + "월 " + c.get(Calendar.DAY_OF_MONTH) + "일";
    }

    static RemoteViews build(Context ctx, JSONObject d, boolean wide, int size, int id, Bitmap[] art) {
        String pkg = ctx.getPackageName();
        RemoteViews v = new RemoteViews(pkg, wide ? R.layout.cw_wide : R.layout.cw_small);
        Calendar now = Calendar.getInstance();
        String theme = d == null ? "dark" : d.optString("theme", "dark");
        Pal p = Pal.of(ctx, theme);
        float dens = Math.min(2.75f, ctx.getResources().getDisplayMetrics().density);

        // 바탕·글자색: ‘기기 설정 따르기’면 리소스(밤/낮 자동), 아니면 앱에서 고른 색으로 고정
        if (!p.system) {
            v.setInt(R.id.cw_root, "setBackgroundResource", p.dark ? R.drawable.cw_bg_dark : R.drawable.cw_bg_light);
            int[] t1 = {R.id.cw_say, R.id.cw_week_km};
            int[] t2 = {R.id.cw_week_sub, R.id.cw_last};
            int[] t3 = {R.id.cw_date, R.id.cw_upd, R.id.cw_week_label};
            for (int x : t1) v.setTextColor(x, p.tx);
            for (int x : t2) v.setTextColor(x, p.tx2);
            for (int x : t3) v.setTextColor(x, p.tx3);
            if (wide) {
                v.setInt(R.id.cw_div, "setBackgroundColor", p.line);
                v.setInt(R.id.cw_last, "setBackgroundResource", p.dark ? R.drawable.cw_chip_dark : R.drawable.cw_chip_light);
            }
        }

        String today = ymd(now);
        long wk0 = mondayStart(now);
        boolean has = d != null;
        boolean fresh = has && today.equals(d.optString("day"));
        boolean weekFresh = has && d.optLong("wk0") == wk0;
        String lv = fresh ? d.optString("lv", "info") : "info";
        int lc = p.lv(lv);
        int sc = has && fresh && !d.isNull("score") ? d.optInt("score", -1) : -1;
        String label = fresh ? d.optString("label", "") : "";
        String say;
        if (!has) say = "앱을 한 번 열면 오늘의 코칭이 여기에 보여요";
        else if (!fresh) {
            String nl = nightLine(night(ctx, now));
            say = nl.isEmpty() ? "앱을 열면 오늘 코칭을 새로 알려 드려요" : nl + " · 앱을 열면 오늘 코칭을 알려 드려요";
        }
        else say = d.optString("say", "");

        String nm = has ? d.optString("name", "") : "";
        v.setTextViewText(R.id.cw_date, (now.get(Calendar.MONTH) + 1) + "월 " + now.get(Calendar.DAY_OF_MONTH) + "일 " + WD[now.get(Calendar.DAY_OF_WEEK) - 1] + "요일" + (wide && !nm.isEmpty() ? " · " + nm + " 님" : ""));
        v.setTextViewText(R.id.cw_say, say);

        String state;
        if (sc >= 0) state = "컨디션 " + sc + (label.isEmpty() ? "" : " · " + label);
        else if (!label.isEmpty()) state = label;
        else state = has ? "오늘 상태 확인 전" : "운동 코치";
        v.setTextViewText(R.id.cw_state, state);
        if (fresh && !"info".equals(lv)) v.setTextColor(R.id.cw_state, lc);
        else if (!p.system) v.setTextColor(R.id.cw_state, p.tx2);

        long at = has ? d.optLong("at", 0) : 0;
        if (at > 0) {
            Calendar a = Calendar.getInstance();
            a.setTimeInMillis(at);
            boolean sameDay = ymd(a).equals(today);
            v.setTextViewText(R.id.cw_upd, sameDay ? String.format(Locale.US, "%d:%02d", a.get(Calendar.HOUR_OF_DAY), a.get(Calendar.MINUTE)) : (a.get(Calendar.MONTH) + 1) + "/" + a.get(Calendar.DAY_OF_MONTH));
        } else v.setTextViewText(R.id.cw_upd, "");

        // 컨디션 고리(앱 코치 탭의 고리와 같은 모양)
        int ringPx = Math.round((wide ? 56 : 68) * dens);
        String center = sc >= 0 ? String.valueOf(sc) : !fresh ? "–" : "good".equals(lv) ? "좋음" : "warn".equals(lv) ? "주의" : "crit".equals(lv) ? "휴식" : "–";
        int pct = sc >= 0 ? sc : fresh ? ("good".equals(lv) ? 88 : "warn".equals(lv) ? 55 : "crit".equals(lv) ? 25 : 0) : 0;
        if (art[0] == null) art[0] = ring(ringPx, dens, pct, lc, p, center, sc >= 0 ? "컨디션" : null);
        v.setImageViewBitmap(R.id.cw_ring, art[0]);

        // 이번 주
        JSONObject wk = has && weekFresh ? d.optJSONObject("week") : null;
        double wkm = wk == null ? 0 : wk.optDouble("km", 0);
        long wsec = wk == null ? 0 : wk.optLong("sec", 0);
        int wn = wk == null ? 0 : wk.optInt("n", 0);
        int wload = wk == null ? 0 : wk.optInt("load", 0);
        if (wide) {
            v.setTextViewText(R.id.cw_week_km, km(wkm) + " km");
            String sub = wn == 0 ? (has && !weekFresh ? "앱을 열면 새 주 기록이 보여요" : "아직 기록이 없어요")
                    : dur(wsec) + " · " + wn + "회" + (wload > 0 ? " · 부하 " + wload : "");
            v.setTextViewText(R.id.cw_week_sub, sub);
            int bw = Math.round(118 * dens), bh = Math.round(46 * dens);
            double[] days = new double[7];
            if (wk != null && d.optJSONArray("days") != null) for (int i = 0; i < 7; i++) days[i] = d.optJSONArray("days").optDouble(i, 0);
            int ti = (now.get(Calendar.DAY_OF_WEEK) + 5) % 7;
            if (art[1] == null) art[1] = bars(bw, bh, dens, days, ti, p);
            v.setImageViewBitmap(R.id.cw_bars, art[1]);

            JSONObject last = has ? d.optJSONObject("last") : null;
            if (size >= 2 && last != null) {
                StringBuilder sb = new StringBuilder();
                sb.append(last.optString("icon", "🏅")).append("  ").append(last.optString("name", "최근 운동"));
                double lk = last.optDouble("km", 0);
                if (lk > 0) sb.append(" · ").append(km(lk)).append("km");
                else if (last.optLong("dur", 0) > 0) sb.append(" · ").append(dur(last.optLong("dur", 0)));
                String ag = ago(last.optLong("t", 0), now);
                if (!ag.isEmpty()) sb.append(" · ").append(ag);
                v.setTextViewText(R.id.cw_last, sb.toString());
                v.setViewVisibility(R.id.cw_last, View.VISIBLE);
                v.setOnClickPendingIntent(R.id.cw_last, open(ctx, "acts", 20000 + id));
            } else {
                v.setViewVisibility(R.id.cw_last, View.GONE);
            }
            v.setViewVisibility(R.id.cw_div, size >= 1 ? View.VISIBLE : View.GONE);
            v.setViewVisibility(R.id.cw_weekrow, size >= 1 ? View.VISIBLE : View.GONE);
        } else {
            v.setTextViewText(R.id.cw_week_km, "이번 주 " + km(wkm) + "km");
            v.setTextViewText(R.id.cw_week_sub, wn > 0 ? dur(wsec) + " · " + wn + "회" : "");
            v.setViewVisibility(R.id.cw_say, size >= 1 ? View.VISIBLE : View.GONE);
            v.setViewVisibility(R.id.cw_week_sub, View.GONE);
        }
        v.setOnClickPendingIntent(R.id.cw_root, open(ctx, "home", 10000 + id));
        return v;
    }

    /** 점수 고리: 바탕 테두리 + 단계 색 호 + 가운데 숫자 */
    static Bitmap ring(int px, float dens, int pct, int col, Pal p, String center, String sub) {
        Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float sw = Math.max(4f, px * 0.1f);
        RectF r = new RectF(sw / 2 + 1, sw / 2 + 1, px - sw / 2 - 1, px - sw / 2 - 1);
        Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
        pt.setStyle(Paint.Style.STROKE);
        pt.setStrokeWidth(sw);
        pt.setStrokeCap(Paint.Cap.ROUND);
        pt.setColor(p.track);
        c.drawArc(r, 0, 360, false, pt);
        if (pct > 0) {
            pt.setColor(col);
            c.drawArc(r, -90, Math.max(4f, Math.min(100, pct) * 3.6f), false, pt);
        }
        if (center != null) {
            Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
            tp.setTextAlign(Paint.Align.CENTER);
            tp.setColor(p.tx);
            tp.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            float base = sub != null ? 0.30f : center.length() <= 2 ? 0.34f : center.length() <= 3 ? 0.24f : center.length() <= 4 ? 0.17f : 0.14f;
            tp.setTextSize(px * base);
            float cy = px / 2f - (tp.descent() + tp.ascent()) / 2f - (sub != null ? px * 0.06f : 0);
            c.drawText(center, px / 2f, cy, tp);
            if (sub != null) {
                tp.setTypeface(Typeface.DEFAULT);
                tp.setColor(p.tx3);
                tp.setTextSize(px * 0.13f);
                c.drawText(sub, px / 2f, cy + px * 0.19f, tp);
            }
        }
        return b;
    }

    /** 이번 주 요일별 막대(월~일). 오늘은 강조색, 지난 날은 옅게, 남은 날은 점으로 */
    static Bitmap bars(int w, int h, float dens, double[] v, int today, Pal p) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint lp = new Paint(Paint.ANTI_ALIAS_FLAG);
        lp.setTextAlign(Paint.Align.CENTER);
        lp.setTextSize(9.5f * dens);
        String[] L = {"월", "화", "수", "목", "금", "토", "일"};
        double max = 0;
        for (double x : v) max = Math.max(max, x);
        float labelH = 12f * dens, top = 2f * dens, base = h - labelH - 2f * dens;
        float slot = w / 7f, bw = Math.min(slot * 0.46f, 9f * dens);
        Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int i = 0; i < 7; i++) {
            float cx = slot * i + slot / 2f;
            boolean isT = i == today;
            lp.setColor(isT ? p.tx : p.tx3);
            lp.setTypeface(isT ? Typeface.create(Typeface.DEFAULT, Typeface.BOLD) : Typeface.DEFAULT);
            c.drawText(L[i], cx, h - 2f * dens, lp);
            if (i > today) {
                bp.setColor(p.track);
                c.drawCircle(cx, base - 2f * dens, 2f * dens, bp);
                continue;
            }
            float hh = max > 0 && v[i] > 0 ? (float) Math.max(4f * dens, (base - top) * (v[i] / max)) : 3f * dens;
            if (v[i] > 0) bp.setColor(isT ? p.acc : Color.argb(150, Color.red(p.acc), Color.green(p.acc), Color.blue(p.acc)));
            else bp.setColor(p.track);
            c.drawRoundRect(new RectF(cx - bw / 2, base - hh, cx + bw / 2, base), bw / 2, bw / 2, bp);
        }
        return b;
    }
}
