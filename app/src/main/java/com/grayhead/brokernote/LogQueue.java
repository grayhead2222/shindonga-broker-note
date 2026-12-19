package com.grayhead.brokernote;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

/** 상담기록 저장. 인터넷이 안 되면 휴대폰에 쌓아 두었다가 다음에 보냄 */
final class LogQueue {
    private LogQueue() {}
    private static final String FILE = "pending_logs.enc";
    private static final Object LOCK = new Object();
    private static final java.util.concurrent.atomic.AtomicBoolean FLUSHING = new java.util.concurrent.atomic.AtomicBoolean(false);

    static void add(Context ctx, JSONObject row) {
        final Context c = ctx.getApplicationContext();
        synchronized (LOCK) {
            JSONArray a = load(c);
            a.put(row);
            save(c, a);
        }
        new Thread(() -> {
            int sent = flushBlocking(c);
            if (sent > 0) new Handler(Looper.getMainLooper()).post(() ->
                    Toast.makeText(c, "상담기록에 저장했습니다", Toast.LENGTH_SHORT).show());
        }).start();
    }

    static void flushAsync(Context ctx) {
        final Context c = ctx.getApplicationContext();
        new Thread(() -> flushBlocking(c)).start();
    }

    static int pending(Context c) { synchronized (LOCK) { return load(c).length(); } }

    /** 보낸 건수 (동시에 두 번 보내지 않도록 한 번에 하나만 실행) */
    static int flushBlocking(Context c) {
        if (!FLUSHING.compareAndSet(false, true)) return 0;
        try { return flushInner(c); } finally { FLUSHING.set(false); }
    }

    private static int flushInner(Context c) {
        int sent = 0;
        while (true) {
            JSONObject row;
            synchronized (LOCK) {
                JSONArray a = load(c);
                if (a.length() == 0) return sent;
                row = a.optJSONObject(0);
            }
            try {
                JSONObject body = new JSONObject();
                body.put("action", "log");
                body.put("row", row);
                Api.post(c, body, 30000);
            } catch (Exception e) {
                Store.put(c, Store.LAST_ERROR, "상담기록 전송 대기: " + e.getMessage());
                return sent;
            }
            synchronized (LOCK) {
                JSONArray a = load(c), b = new JSONArray();
                for (int i = 1; i < a.length(); i++) b.put(a.opt(i));
                save(c, b);
            }
            sent++;
        }
    }

    private static JSONArray load(Context c) {
        String s = Store.readFile(c, FILE);
        try { return s == null ? new JSONArray() : new JSONArray(s); } catch (Exception e) { return new JSONArray(); }
    }

    private static void save(Context c, JSONArray a) {
        try { Store.writeFile(c, FILE, a.toString()); } catch (Exception ignored) {}
    }
}
