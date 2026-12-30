package com.grayhead.brokernote;

import android.content.Context;
import android.content.pm.PackageManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 녹음 요약이 실패한 통화를 휴대폰 안(암호화 파일)에 남겨 두고,
 * 앱을 열 때·6시간마다 다시 요약해서 시트의 원래 상담기록 줄에 붙임.
 */
final class SummaryRetry {
    private SummaryRetry() {}
    private static final String FILE = "summary_retry.bin";
    private static final long DAY = 24L * 60 * 60 * 1000;
    private static final long GIVE_UP_AFTER = 3 * DAY;        // 3일 넘게 실패하면 포기
    private static final long NOT_FOUND_GIVE_UP = 6L * 60 * 60 * 1000;   // 녹음 파일이 6시간 넘게 없으면 포기
    private static final int PER_RUN = 5;                      // 한 번에 최대 5건 (Gemini 사용량)
    private static volatile boolean running = false;

    private static synchronized JSONArray load(Context c) {
        try { String s = Store.readFile(c, FILE); return s == null || s.isEmpty() ? new JSONArray() : new JSONArray(s); }
        catch (Exception e) { return new JSONArray(); }
    }
    private static synchronized void save(Context c, JSONArray a) {
        try { Store.writeFile(c, FILE, a.toString()); } catch (Exception ignored) {}
    }
    private static String stamp() { return new SimpleDateFormat("M/d HH:mm", Locale.KOREA).format(new Date()); }

    static int count(Context c) { return load(c).length(); }

    /** 요약 실패한 통화를 대기 목록에 넣음 (같은 ID면 갱신) */
    static synchronized void add(Context c, String id, JSONObject baseRow, String head, String memo,
                                 String context, String title, long start, long end) {
        try {
            JSONArray a = load(c), out = new JSONArray();
            JSONObject old = null;
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                if (id.equals(o.optString("id"))) old = o; else out.put(o);
            }
            JSONObject o = old != null ? old : new JSONObject();
            o.put("id", id); o.put("row", baseRow); o.put("head", head);
            o.put("memo", memo == null ? "" : memo); o.put("ctx", context); o.put("title", title);
            o.put("start", start); o.put("end", end);
            if (old == null) o.put("added", System.currentTimeMillis());
            out.put(o);
            save(c, out);
        } catch (Exception ignored) {}
    }

    /** 카드에서 나중에 메모를 저장하면 대기 목록의 메모도 맞춤 */
    static synchronized void setMemo(Context c, String id, String memo) {
        try {
            JSONArray a = load(c);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                if (id.equals(o.optString("id"))) { o.put("memo", memo == null ? "" : memo); save(c, a); return; }
            }
        } catch (Exception ignored) {}
    }

    static synchronized void remove(Context c, String id) {
        try {
            JSONArray a = load(c), out = new JSONArray();
            for (int i = 0; i < a.length(); i++) if (!id.equals(a.getJSONObject(i).optString("id"))) out.put(a.getJSONObject(i));
            if (out.length() != a.length()) save(c, out);
        } catch (Exception ignored) {}
    }

    static String content(String head, String sum, String memo) {
        StringBuilder sb = new StringBuilder(head);
        if (sum != null && !sum.trim().isEmpty()) sb.append("\n").append(sum.trim());
        if (memo != null && !memo.trim().isEmpty()) sb.append("\n메모: ").append(memo.trim());
        return sb.toString();
    }

    /** 앱을 열 때 등: 30분에 한 번만 */
    static void runIfStale(Context c) {
        if (System.currentTimeMillis() - Store.getLong(c, "summary_retry_at") > 30 * 60 * 1000) runAsync(c);
    }

    static void runAsync(Context ctx) {
        final Context c = ctx.getApplicationContext();
        if (running || !Store.geminiOn(c) || count(c) == 0) return;
        running = true;
        new Thread(() -> { try { runBlocking(c); } catch (Exception ignored) {} finally { running = false; } }).start();
    }

    private static void runBlocking(Context c) throws Exception {
        if (c.checkSelfPermission(Recordings.permission()) != PackageManager.PERMISSION_GRANTED) return;
        Store.putLong(c, "summary_retry_at", System.currentTimeMillis());
        JSONArray a = load(c);
        int ok = 0, fail = 0, tried = 0;
        StringBuilder gaveUp = new StringBuilder();
        String lastErr = "";
        long now = System.currentTimeMillis();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            String id = o.optString("id"), title = o.optString("title");
            long age = now - o.optLong("added", now);
            if (tried >= PER_RUN) break;
            Recordings.Found f = Recordings.find(c, o.optLong("start"), o.optLong("end"));
            if (f == null) {
                if (age > NOT_FOUND_GIVE_UP) { remove(c, id); gaveUp.append("\n · ").append(title).append(" (녹음 파일 없음)"); }
                continue;
            }
            if (f.size > Recordings.MAX_BYTES) { remove(c, id); gaveUp.append("\n · ").append(title).append(" (녹음이 김)"); continue; }
            tried++;
            try {
                JSONObject body = new JSONObject();
                body.put("action", "summarize");
                body.put("mime", f.mime);
                body.put("context", o.optString("ctx"));
                body.put("audio", Recordings.base64(c, f.uri));
                String text = Api.post(c, body, 200000).optString("summary");
                if (text == null || text.trim().isEmpty()) throw new Exception("빈 요약");
                JSONObject row = new JSONObject(o.getJSONObject("row").toString());
                row.put("내용", content(o.optString("head"), text, o.optString("memo")));
                LogQueue.add(c, row);   // 같은 ID → 시트의 원래 줄이 고쳐짐
                remove(c, id);
                ok++;
            } catch (Exception e) {
                fail++;
                lastErr = e.getMessage() == null ? "" : e.getMessage();
                if (age > GIVE_UP_AFTER) { remove(c, id); gaveUp.append("\n · ").append(title).append(" (3일째 실패)"); }
                if (lastErr.contains("혼잡")) break;   // 붐빌 땐 다음 차례에
            }
        }
        String msg = stamp() + "  다시 요약 " + ok + "건 성공" + (fail > 0 ? " · " + fail + "건 실패(" + lastErr + ")" : "")
                + " · 남은 대기 " + count(c) + "건";
        Store.put(c, "diag_retry", msg);
        if (gaveUp.length() > 0) Store.put(c, "diag_retry_gaveup", stamp() + " 요약 포기:" + gaveUp);
    }
}
