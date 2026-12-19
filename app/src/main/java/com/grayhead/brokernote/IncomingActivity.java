package com.grayhead.brokernote;

import android.app.Activity;
import android.app.KeyguardManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.json.JSONArray;

/** 화면이 잠겨 있을 때 잠금화면 위에 수신 정보 카드를 띄우는 투명 화면 */
public class IncomingActivity extends Activity {

    private static IncomingActivity current;
    private final Handler h = new Handler(Looper.getMainLooper());

    static void closeIfOpen() {
        IncomingActivity a = current;
        if (a != null) a.finish();
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        getWindow().setBackgroundDrawable(new ColorDrawable(0x66000000));
        current = this;

        String number = getIntent().getStringExtra("number");
        JSONArray entries;
        try { entries = new JSONArray(getIntent().getStringExtra("entries")); } catch (Exception e) { finish(); return; }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.TRANSPARENT);
        root.setOnClickListener(v -> finish());
        LinearLayout card = PopupManager.buildCard(this, number == null ? "" : number, entries, this::finish, q -> {
            KeyguardManager km = getSystemService(KeyguardManager.class);
            if (km != null && km.isKeyguardLocked()) {
                km.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
                    @Override public void onDismissSucceeded() { PopupManager.openUi(getApplicationContext(), q); }
                });
            } else PopupManager.openUi(getApplicationContext(), q);
        });
        card.setClickable(true);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL);
        int m = Ui.dp(this, 14);
        lp.setMargins(m, 0, m, 0);
        root.addView(card, lp);
        setContentView(root);
        h.postDelayed(this::finish, 90_000);
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (current == this) current = null;
        super.onDestroy();
    }
}
