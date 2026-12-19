package com.grayhead.brokernote;

import android.content.Context;

import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** 구글 시트 웹앱에 POST (비밀키 포함). Apps Script의 302 응답 주소는 GET으로 따라감 */
final class Api {
    private Api() {}

    /** GET ?api=…&key=… (화면 코드 받기 등) */
    static JSONObject get(Context c, String api, int readTimeoutMs) throws Exception {
        String base = Store.get(c, Store.POPUP_URL).trim();
        String key = Store.getSecret(c, Store.POPUP_KEY).trim();
        if (base.isEmpty() || key.isEmpty()) throw new Exception("설정에서 웹앱 주소와 비밀키를 먼저 입력해 주세요");
        String next = base + (base.contains("?") ? "&" : "?") + "api=" + api + "&key=" + java.net.URLEncoder.encode(key, "UTF-8");
        String text = null;
        for (int hop = 0; text == null && next != null && hop < 5; hop++) {
            HttpURLConnection g = (HttpURLConnection) new URL(next).openConnection();
            g.setInstanceFollowRedirects(false);
            g.setConnectTimeout(20000);
            g.setReadTimeout(readTimeoutMs);
            int gc = g.getResponseCode();
            if (gc >= 300 && gc < 400) { next = g.getHeaderField("Location"); g.disconnect(); continue; }
            if (gc != 200) { g.disconnect(); throw new Exception("서버 응답 오류 (" + gc + ")"); }
            try (InputStream in = g.getInputStream()) { text = new String(Store.readAll(in), StandardCharsets.UTF_8); }
            g.disconnect();
        }
        if (text == null) throw new Exception("서버에서 응답을 받지 못했습니다");
        if (text.trim().startsWith("<")) throw new Exception("웹앱을 최신 코드로 '새 버전' 배포했는지, 액세스가 '모든 사용자'인지 확인해 주세요");
        JSONObject res = new JSONObject(text);
        if (!res.optBoolean("ok")) {
            String err = res.optString("error");
            throw new Exception("key".equals(err) ? "비밀키가 맞지 않습니다" : err);
        }
        return res;
    }

    static JSONObject post(Context c, JSONObject body, int readTimeoutMs) throws Exception {
        String base = Store.get(c, Store.POPUP_URL).trim();
        String key = Store.getSecret(c, Store.POPUP_KEY).trim();
        if (base.isEmpty() || key.isEmpty()) throw new Exception("설정에서 웹앱 주소와 비밀키를 먼저 입력해 주세요");
        body.put("key", key);
        byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);

        HttpURLConnection con = (HttpURLConnection) new URL(base).openConnection();
        con.setInstanceFollowRedirects(false);
        con.setConnectTimeout(20000);
        con.setReadTimeout(readTimeoutMs);
        con.setDoOutput(true);
        con.setRequestMethod("POST");
        con.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        con.setFixedLengthStreamingMode(data.length);
        try (OutputStream o = con.getOutputStream()) { o.write(data); }
        int code = con.getResponseCode();
        String next = null;
        String text = null;
        if (code >= 300 && code < 400) next = con.getHeaderField("Location");
        else if (code == 200) try (InputStream in = con.getInputStream()) { text = new String(Store.readAll(in), StandardCharsets.UTF_8); }
        con.disconnect();

        for (int hop = 0; text == null && next != null && hop < 4; hop++) {
            HttpURLConnection g = (HttpURLConnection) new URL(next).openConnection();
            g.setInstanceFollowRedirects(false);
            g.setConnectTimeout(20000);
            g.setReadTimeout(readTimeoutMs);
            int gc = g.getResponseCode();
            if (gc >= 300 && gc < 400) { next = g.getHeaderField("Location"); g.disconnect(); continue; }
            if (gc != 200) { g.disconnect(); throw new Exception("서버 응답 오류 (" + gc + ")"); }
            try (InputStream in = g.getInputStream()) { text = new String(Store.readAll(in), StandardCharsets.UTF_8); }
            g.disconnect();
        }
        if (text == null) throw new Exception("서버 응답 오류 (" + code + ")");
        if (text.trim().startsWith("<")) throw new Exception("웹앱을 최신 코드로 '새 버전' 배포했는지 확인해 주세요");
        JSONObject res = new JSONObject(text);
        if (!res.optBoolean("ok")) {
            String err = res.optString("error");
            throw new Exception("key".equals(err) ? "비밀키가 맞지 않습니다" : err);
        }
        return res;
    }
}
