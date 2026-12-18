package com.grayhead.brokernote;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** 구글 시트(Apps Script 팝업용 배포)에서 팝업 데이터를 받아 암호화 저장 */
public final class Sync {
    private Sync() {}

    public interface Done { void done(boolean ok, String message); }

    private static volatile boolean running = false;

    static void runAsync(Context ctx, Done cb) {
        final Context c = ctx.getApplicationContext();
        if (running) { if (cb != null) cb.done(false, "이미 동기화 중입니다"); return; }
        running = true;
        new Thread(() -> {
            String msg;
            boolean ok = false;
            try {
                msg = runBlocking(c);
                ok = true;
            } catch (Exception e) {
                msg = e.getMessage() == null ? e.toString() : e.getMessage();
                Store.put(c, Store.LAST_ERROR, msg);
            } finally {
                running = false;
            }
            final boolean fOk = ok; final String fMsg = msg;
            if (cb != null) new Handler(Looper.getMainLooper()).post(() -> cb.done(fOk, fMsg));
        }).start();
    }

    /** 마지막 동기화가 오래됐으면 조용히 다시 받기 */
    static void syncIfStale(Context c, long maxAgeMs) {
        if (System.currentTimeMillis() - Store.getLong(c, Store.LAST_SYNC) > maxAgeMs) runAsync(c, null);
    }

    static String runBlocking(Context c) throws Exception {
        String base = Store.get(c, Store.POPUP_URL).trim();
        String key = Store.getSecret(c, Store.POPUP_KEY).trim();
        if (base.isEmpty() || key.isEmpty()) throw new Exception("팝업 데이터 주소와 비밀키를 먼저 입력해 주세요");
        String url = base + (base.contains("?") ? "&" : "?") + "api=phonebook&key=" + URLEncoder.encode(key, "UTF-8");

        String body = null;
        for (int hop = 0; hop < 5 && url != null; hop++) {   // Apps Script는 다른 주소로 한 번 넘겨줌
            HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
            con.setInstanceFollowRedirects(false);
            con.setConnectTimeout(15000);
            con.setReadTimeout(30000);
            int code = con.getResponseCode();
            if (code >= 300 && code < 400) {
                url = con.getHeaderField("Location");
                con.disconnect();
                continue;
            }
            if (code != 200) throw new Exception("서버 응답 오류 (" + code + ")");
            try (InputStream in = con.getInputStream()) {
                body = new String(Store.readAll(in), StandardCharsets.UTF_8);
            }
            con.disconnect();
            break;
        }
        if (body == null) throw new Exception("서버에서 응답을 받지 못했습니다");
        if (body.trim().startsWith("<")) throw new Exception("팝업 데이터 주소가 맞는지 확인해 주세요 (\"모든 사용자\" 배포 주소여야 합니다)");

        JSONObject json = new JSONObject(body);
        if (!json.optBoolean("ok")) {
            if ("key".equals(json.optString("error"))) throw new Exception("비밀키가 맞지 않습니다");
            throw new Exception("데이터를 받지 못했습니다");
        }
        Store.writeFile(c, Store.BOOK_FILE, body);
        Phonebook.invalidate();
        int count = json.optInt("count");
        Store.putLong(c, Store.LAST_SYNC, System.currentTimeMillis());
        Store.put(c, Store.LAST_COUNT, String.valueOf(count));
        Store.put(c, Store.LAST_ERROR, "");
        return "연락처 " + count + "개를 받았습니다";
    }
}
