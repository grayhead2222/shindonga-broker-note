package com.grayhead.brokernote;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 앱을 열면 바로 중개노트 화면.
 * 화면 코드(Index.html)는 시트의 Apps Script에서 받아 앱이 직접 그리고(구글 안내 막대 없음),
 * 데이터는 비밀키를 붙여 시트와 주고받습니다. 화면 코드는 휴대폰에 저장해 두어 다음에 빨리 열립니다.
 */
public class MainActivity extends Activity {

    static final String EXTRA_QUERY = "query";
    private static final int BRAND = 0xFF1F4E8C;
    private static final String UI_CACHE = "ui_cache.enc";
    private static final String BASE = "https://shindonga.app/";

    private WebView web;
    private ProgressBar progress;
    private String loadedFor = "";

    private int dp(float v) { return PopupManager.dp(this, v); }

    private TextView barButton(String label, View.OnClickListener l) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setPadding(dp(12), dp(6), dp(12), dp(6));
        b.setOnClickListener(l);
        return b;
    }

    /** 화면(JS)에서 부르는 통로: 시트 함수 호출을 대신 전달 */
    private class Bridge {
        /** 마지막으로 받은 시트 자료(암호화 저장) — 앱을 열면 이것부터 바로 보여줌 */
        @JavascriptInterface
        public String cachedAll() {
            String c = Store.readFile(MainActivity.this, "db_cache.bin");
            return c == null ? "" : c;
        }

        @JavascriptInterface
        public void call(String id, String fn, String argsJson) {
            new Thread(() -> {
                boolean ok;
                String payload;
                try {
                    JSONObject body = new JSONObject();
                    body.put("action", "rpc");
                    body.put("fn", fn);
                    body.put("args", new JSONArray(argsJson == null ? "[]" : argsJson));
                    Object r = Api.post(MainActivity.this, body, 60000).opt("result");
                    payload = r == null || r == JSONObject.NULL ? "null"
                            : (r instanceof String ? JSONObject.quote((String) r) : r.toString());
                    ok = true;
                    if ("getAll".equals(fn)) {
                        try { Store.writeFile(MainActivity.this, "db_cache.bin", payload); } catch (Exception ignore) { }
                    }
                } catch (Exception e) {
                    payload = JSONObject.quote(e.getMessage() == null ? e.toString() : e.getMessage());
                    ok = false;
                }
                final String js = "window.__bridgeDone(" + JSONObject.quote(id) + "," + ok + "," + payload + ")";
                runOnUiThread(() -> { if (web != null) web.evaluateJavascript(js, null); });
                if (ok && !"getAll".equals(fn)) Sync.runAsync(MainActivity.this, null);   // 저장하면 팝업 데이터도 바로 갱신
            }).start();
        }
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BRAND);
        SyncJobService.schedule(this);
        AutoContacts.scheduleWatch(this);
        SmsScanner.scheduleWatch(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(BRAND);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(10), dp(2), dp(4), dp(2));
        TextView title = new TextView(this);
        title.setText("신동아부동산");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        bar.addView(barButton("⟳ 새로고침", v -> loadUi(null, true)));
        bar.addView(barButton("⚙ 설정", v -> startActivity(new Intent(this, SettingsActivity.class))));
        root.addView(bar, new LinearLayout.LayoutParams(-1, dp(40)));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        root.addView(progress, new LinearLayout.LayoutParams(-1, dp(3)));

        web = new WebView(this);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setSupportMultipleWindows(false);
        ws.setTextZoom(100);
        web.addJavascriptInterface(new Bridge(), "AndroidBridge");
        web.setWebChromeClient(new WebChromeClient() {   // confirm() 창과 진행 표시
            @Override public void onProgressChanged(WebView v, int p) {
                progress.setProgress(p);
                progress.setVisibility(p >= 100 ? View.GONE : View.VISIBLE);
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                Uri u = req.getUrl();
                String scheme = u.getScheme() == null ? "" : u.getScheme();
                if (scheme.equals("app")) { loadUi(null, true); return true; }
                if (scheme.equals("tel") || scheme.equals("sms") || scheme.equals("mailto")) {
                    try { startActivity(new Intent(scheme.equals("tel") ? Intent.ACTION_DIAL : Intent.ACTION_VIEW, u)); }
                    catch (ActivityNotFoundException ignored) {}
                    return true;
                }
                if (scheme.startsWith("http") && !u.toString().startsWith(BASE)) {   // 외부 링크는 브라우저로
                    try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (ActivityNotFoundException ignored) {}
                    return true;
                }
                return false;
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        if (!openFromIntent(getIntent())) startActivity(new Intent(this, SettingsActivity.class));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        openFromIntent(intent);
    }

    private boolean configured() {
        return !Store.get(this, Store.POPUP_URL).trim().isEmpty() && !Store.getSecret(this, Store.POPUP_KEY).trim().isEmpty();
    }

    /** 설정이 있으면 화면을 열고 true (팝업에서 넘어온 unit=, q= 바로가기 포함) */
    private boolean openFromIntent(Intent intent) {
        if (!configured()) return false;
        JSONObject params = new JSONObject();
        String extra = intent == null ? null : intent.getStringExtra(EXTRA_QUERY);
        if (extra != null && extra.contains("=")) {
            String[] kv = extra.split("=", 2);
            try { params.put(kv[0], kv[1]); } catch (Exception ignored) {}
        }
        loadUi(params, false);
        return true;
    }

    /** 화면 코드: 저장본으로 먼저 빨리 열고, 새 버전이 있으면 받아서 다시 그림 */
    private void loadUi(JSONObject params, boolean forceNetwork) {
        final JSONObject p = params == null ? new JSONObject() : params;
        loadedFor = Store.get(this, Store.POPUP_URL) + "|" + Store.get(this, Store.POPUP_KEY);
        final String cached = Store.readFile(this, UI_CACHE);
        if (cached != null && !forceNetwork) show(cached, p);
        else showMessage("화면을 불러오는 중…", false);
        new Thread(() -> {
            try {
                String html = Api.get(this, "ui", 30000).optString("html");
                if (html.isEmpty()) throw new Exception("화면 코드를 받지 못했습니다");
                boolean changed = !html.equals(cached);
                if (changed) Store.writeFile(this, UI_CACHE, html);
                if (changed || cached == null || forceNetwork) runOnUiThread(() -> show(html, p));
            } catch (Exception e) {
                if (cached == null || forceNetwork) {
                    final String msg = e.getMessage();
                    runOnUiThread(() -> {
                        if (cached != null) show(cached, p);
                        else showMessage("화면을 불러오지 못했습니다.<br>" + escape(msg), true);
                    });
                }
            }
        }).start();
    }

    private void show(String html, JSONObject params) {
        String inject = "<script>window.APP_PARAMS=" + params.toString() + ";</script>";
        int i = html.indexOf("<head>");
        String page = i >= 0 ? html.substring(0, i + 6) + inject + html.substring(i + 6) : inject + html;
        web.loadDataWithBaseURL(BASE, page, "text/html", "utf-8", null);
    }

    private void showMessage(String msg, boolean retry) {
        String html = "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head>"
                + "<body style='font-family:sans-serif;padding:32px;color:#1d2433'><p>" + msg + "</p>"
                + (retry ? "<p><a href='app://retry' style='color:#1f4e8c;font-weight:bold'>다시 시도</a> · 오른쪽 위 ⚙ 설정에서 주소와 비밀키를 확인해 주세요.</p>" : "")
                + "</body></html>";
        web.loadDataWithBaseURL(BASE, html, "text/html", "utf-8", null);
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    @Override
    protected void onResume() {
        super.onResume();
        String now = Store.get(this, Store.POPUP_URL) + "|" + Store.get(this, Store.POPUP_KEY);
        if (configured() && !now.equals(loadedFor)) {   // 설정에서 주소·키를 바꾸고 돌아온 경우
            if (!loadedFor.isEmpty()) deleteFile("db_cache.bin");
            loadUi(null, true);
        }
        else if (web != null) web.evaluateJavascript("window.appResume&&appResume()", null);   // 통화 후 돌아오면 새 상담기록 반영
        Sync.syncIfStale(this, 30L * 1000);
        AutoContacts.runIfStale(this);
        SummaryRetry.runIfStale(this);
        LogQueue.flushAsync(this);
        SmsScanner.scanSentAsync(this);
    }

    /** 앱을 나갈 때마다 팝업 데이터를 새로 받음 */
    @Override
    protected void onPause() {
        super.onPause();
        Sync.syncIfStale(this, 20L * 1000);
    }

    @Override
    public void onBackPressed() {
        if (web != null) {
            web.evaluateJavascript("(function(){if(window.appBack)return appBack()?1:0;var b=document.getElementById('bg');if(b&&b.classList.contains('on')){closeSheet();return 1}return 0})()",
                    v -> { if (!"1".equals(v)) exitOrWarn(); });
        } else exitOrWarn();
    }

    /** 홈 화면에서 뒤로가기: 2초 안에 한 번 더 눌러야 종료 (실수로 앱이 꺼지지 않게) */
    private long lastBack = 0;
    private void exitOrWarn() {
        long now = System.currentTimeMillis();
        if (now - lastBack < 2000) { MainActivity.super.onBackPressed(); return; }
        lastBack = now;
        android.widget.Toast.makeText(this, "한 번 더 누르면 종료됩니다", android.widget.Toast.LENGTH_SHORT).show();
    }
}
