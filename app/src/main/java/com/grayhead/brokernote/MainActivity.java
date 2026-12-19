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
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** 앱을 열면 바로 중개노트 화면 (구글 시트 웹앱을 비밀키로 열어 앱 안에 표시) */
public class MainActivity extends Activity {

    static final String EXTRA_QUERY = "query";
    private static final int BRAND = 0xFF1F4E8C;

    private WebView web;
    private ProgressBar progress;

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

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BRAND);
        SyncJobService.schedule(this);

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
        bar.addView(barButton("⟳ 새로고침", v -> { if (web != null) web.reload(); }));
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
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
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
                if (scheme.equals("tel") || scheme.equals("sms") || scheme.equals("mailto")) {
                    try { startActivity(new Intent(scheme.equals("tel") ? Intent.ACTION_DIAL : Intent.ACTION_VIEW, u)); }
                    catch (ActivityNotFoundException ignored) {}
                    return true;
                }
                return false;   // 구글 웹앱 내부 이동은 앱 안에서
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        if (!openFromIntent(getIntent())) {
            startActivity(new Intent(this, SettingsActivity.class));
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        openFromIntent(intent);
    }

    /** 설정이 있으면 화면을 열고 true */
    private boolean openFromIntent(Intent intent) {
        String base = Store.get(this, Store.POPUP_URL).trim();
        String key = Store.getSecret(this, Store.POPUP_KEY).trim();
        if (base.isEmpty() || key.isEmpty()) return false;
        String extra = intent == null ? null : intent.getStringExtra(EXTRA_QUERY);
        Uri.Builder b = Uri.parse(base).buildUpon().appendQueryParameter("key", key);
        if (extra != null && extra.contains("=")) {
            String[] kv = extra.split("=", 2);
            b.appendQueryParameter(kv[0], kv[1]);
        }
        loadedFor = Store.get(this, Store.POPUP_URL) + "|" + Store.get(this, Store.POPUP_KEY);
        web.loadUrl(b.build().toString());
        return true;
    }

    private String loadedFor = "";

    @Override
    protected void onResume() {
        super.onResume();
        // 설정에서 주소·비밀키를 바꾸고 돌아오면 다시 열기
        String now = Store.get(this, Store.POPUP_URL) + "|" + Store.get(this, Store.POPUP_KEY);
        if (!now.equals(loadedFor)) openFromIntent(getIntent());
        Sync.syncIfStale(this, 30L * 1000);
        LogQueue.flushAsync(this);
        SmsScanner.scanSentAsync(this);
    }

    /** 앱 화면에서 저장한 내용이 바로 팝업에 반영되도록, 앱을 나갈 때마다 팝업 데이터를 새로 받음 */
    @Override
    protected void onPause() {
        super.onPause();
        Sync.syncIfStale(this, 20L * 1000);
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
