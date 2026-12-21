package kr.workoutcoach.app.dawn;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * 새벽 동기화의 가민 직접 받기.
 * 웹앱에 넣어 둔 가민 Personal API 키를 안드로이드 키 저장소(Keystore)로 암호화해 이 폰에만 두고,
 * 앱이 꺼져 있을 때 가민에서 오늘 날짜의 수면 · HRV · 안정시 심박을 받아 옵니다(웹앱과 같은 주소 · 같은 값).
 */
public final class GarminDawn {
    private static final String PREFS = "coach_dawn_g";
    private static final String ALIAS = "coach_dawn_garmin";
    private static final String TOKEN_PATH = "/personalapitoken-service/personal-api/personal-api-key/token";
    private static final String DEF_BASE = "https://personal.connectapi.garmin.com";

    private GarminDawn() {}

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) return ((KeyStore.SecretKeyEntry) ks.getEntry(ALIAS, null)).getSecretKey();
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return kg.generateKey();
    }

    private static String enc(String plain) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv = c.getIV(), ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP);
    }

    private static String dec(String s) throws Exception {
        if (s == null || !s.contains(":")) return null;
        String[] p = s.split(":", 2);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(p[0], Base64.NO_WRAP)));
        return new String(c.doFinal(Base64.decode(p[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
    }

    /** 키 저장(빈 값이면 지움) */
    public static void save(Context c, String apiKey, String base) throws Exception {
        if (apiKey == null || apiKey.trim().isEmpty()) { clear(c); return; }
        String b = base == null || !base.startsWith("https://") ? DEF_BASE : base.replaceAll("/+$", "");
        sp(c).edit().putString("k", enc(apiKey.trim())).putString("base", b).remove("jwt").remove("jwtExp").apply();
    }

    public static void clear(Context c) { sp(c).edit().clear().apply(); }

    public static boolean enabled(Context c) { return sp(c).getString("k", null) != null; }

    public static JSONObject info(Context c) {
        JSONObject o = new JSONObject();
        try {
            SharedPreferences s = sp(c);
            o.put("on", enabled(c));
            o.put("lastOk", s.getLong("lastOk", 0));
            o.put("lastErr", s.getString("lastErr", ""));
        } catch (Exception ignored) {}
        return o;
    }

    private static String read(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n, tot = 0;
        while ((n = in.read(buf)) > 0) { b.write(buf, 0, n); tot += n; if (tot > 4_000_000) break; }
        in.close();
        return b.toString("UTF-8");
    }

    private static String token(Context c, boolean force) throws Exception {
        SharedPreferences s = sp(c);
        long exp = s.getLong("jwtExp", 0);
        if (!force && exp > System.currentTimeMillis() + 5 * 60000L) {
            String t = dec(s.getString("jwt", null));
            if (t != null) return t;
        }
        String apiKey = dec(s.getString("k", null));
        if (apiKey == null) throw new IllegalStateException("가민 키가 없어요");
        HttpURLConnection h = (HttpURLConnection) new URL(s.getString("base", DEF_BASE) + TOKEN_PATH).openConnection();
        h.setRequestMethod("POST");
        h.setConnectTimeout(10000);
        h.setReadTimeout(15000);
        h.setDoOutput(true);
        h.setRequestProperty("Authorization", "ApiKey " + apiKey);
        h.setRequestProperty("Accept", "text/plain, application/json");
        try (OutputStream os = h.getOutputStream()) { os.write(new byte[0]); }
        int st = h.getResponseCode();
        String body = read(st < 400 ? h.getInputStream() : h.getErrorStream()).trim();
        h.disconnect();
        if (st >= 400) throw new IllegalStateException(st == 401 || st == 403 ? "가민이 키를 거부했어요(만료 확인)" : "가민 토큰 오류 HTTP " + st);
        String tok = body;
        if (body.startsWith("{")) {
            JSONObject j = new JSONObject(body);
            tok = j.optString("access_token", j.optString("accessToken", j.optString("token", "")));
        }
        tok = tok.replaceAll("^\"|\"$", "");
        if (tok.split("\\.").length != 3) throw new IllegalStateException("가민 토큰 형식을 이해하지 못했어요");
        long e = System.currentTimeMillis() + 3600_000L;
        try {
            String pl = new String(Base64.decode(tok.split("\\.")[1], Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING), StandardCharsets.UTF_8);
            long x = new JSONObject(pl).optLong("exp", 0);
            if (x > 0) e = x * 1000L;
        } catch (Exception ignored) {}
        s.edit().putString("jwt", enc(tok)).putLong("jwtExp", e).apply();
        return tok;
    }

    private static Object get(Context c, String path, boolean retried) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(sp(c).getString("base", DEF_BASE) + path).openConnection();
        h.setConnectTimeout(10000);
        h.setReadTimeout(15000);
        h.setRequestProperty("Authorization", "Bearer " + token(c, false));
        h.setRequestProperty("Accept", "application/json");
        int st = h.getResponseCode();
        if (st == 401 && !retried) { h.disconnect(); token(c, true); return get(c, path, true); }
        if (st == 204 || st == 404) { h.disconnect(); return null; }
        String body = read(st < 400 ? h.getInputStream() : h.getErrorStream()).trim();
        h.disconnect();
        if (st >= 400) throw new IllegalStateException("가민 HTTP " + st);
        if (body.isEmpty()) return null;
        return body.startsWith("[") ? new JSONArray(body) : new JSONObject(body);
    }

    private static JSONArray list(Object js, String... keys) {
        if (js instanceof JSONArray) return (JSONArray) js;
        if (js instanceof JSONObject) {
            JSONObject o = (JSONObject) js;
            for (String k : keys) if (o.optJSONArray(k) != null) return o.optJSONArray(k);
            for (String k : new String[]{"data", "content", "payload", "items"}) if (o.optJSONArray(k) != null) return o.optJSONArray(k);
        }
        return new JSONArray();
    }

    private static double num(JSONObject o, String k) {
        if (o == null || o.isNull(k)) return 0;
        double v = o.optDouble(k, 0);
        return Double.isNaN(v) ? 0 : v;
    }

    /** day(yyyy-MM-dd)의 수면(분) · 지난밤 HRV · 주간 HRV · 평소 범위 · 안정시 심박 */
    public static JSONObject fetch(Context c, String day) throws Exception {
        JSONObject out = new JSONObject();
        String err = null;
        // 수면
        try {
            Object js = get(c, "/sleep-service/sleep/dailySleepSummariesByDate?startDate=" + day + "&endDate=" + day, false);
            JSONArray L = list(js, "dailySleepDTOs", "sleeps", "sleepSummaries");
            if (L.length() == 0 && js instanceof JSONObject) { L = new JSONArray(); L.put(js); }
            double best = 0;
            for (int i = 0; i < L.length(); i++) {
                JSONObject w = L.optJSONObject(i);
                if (w == null) continue;
                JSONObject d = w.optJSONObject("dailySleepDTO");
                if (d != null) w = d;
                String cd = w.optString("calendarDate", day);
                if (!cd.isEmpty() && !cd.startsWith(day)) continue;
                best = Math.max(best, num(w, "sleepTimeSeconds"));
            }
            if (best >= 20 * 60) out.put("sleepMin", Math.round(best / 60));
        } catch (Exception e) { err = e.getMessage(); }
        // HRV
        try {
            Object js = get(c, "/hrv-service/hrv/daily/" + day + "/" + day, false);
            JSONArray L = list(js, "hrvSummaries");
            for (int i = 0; i < L.length(); i++) {
                JSONObject w = L.optJSONObject(i);
                if (w == null) continue;
                JSONObject s = w.optJSONObject("hrvSummary");
                if (s == null) s = w;
                if (!s.optString("calendarDate", day).startsWith(day)) continue;
                JSONObject b = s.optJSONObject("baseline");
                if (num(s, "lastNightAvg") > 0) out.put("hrv", num(s, "lastNightAvg"));
                if (num(s, "weeklyAvg") > 0) out.put("hrvWk", num(s, "weeklyAvg"));
                if (b != null && num(b, "balancedLow") > 0) { out.put("hrvLo", num(b, "balancedLow")); out.put("hrvHi", num(b, "balancedUpper")); }
            }
        } catch (Exception e) { if (err == null) err = e.getMessage(); }
        // 안정시 심박(오늘 하루 요약)
        try {
            Object js = get(c, "/usersummary-service/v2/dailysummaries?startDate=" + day + "&endDate=" + day, false);
            JSONArray L = list(js, "dailySummaries");
            for (int i = 0; i < L.length(); i++) {
                JSONObject w = L.optJSONObject(i);
                if (w == null) continue;
                JSONObject hr = w.optJSONObject("heartRate");
                double v = hr != null && num(hr, "restingValue") > 0 ? num(hr, "restingValue") : num(w, "restingHeartRate");
                if (v >= 25 && v <= 140) out.put("rhr", Math.round(v));
            }
        } catch (Exception e) { if (err == null) err = e.getMessage(); }
        SharedPreferences.Editor ed = sp(c).edit();
        if (out.length() > 0) ed.putLong("lastOk", System.currentTimeMillis()).putString("lastErr", "");
        else if (err != null) ed.putString("lastErr", err);
        ed.apply();
        if (out.length() == 0 && err != null) throw new IllegalStateException(err);
        return out;
    }
}
