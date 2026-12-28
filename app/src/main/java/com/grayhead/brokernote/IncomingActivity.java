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
    static volatile boolean lockedView = false;   // 잠금화면 보기 전용 카드인지 (버튼 숨김)
    private final Handler h = new Handler(Looper.getMainLooper());

    static boolean isOpen() { return current != null; }

    static void closeIfOpen() {
        IncomingActivity a = current;
        if (a != null) a.finish();
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        // 화면 전체를 덮지 않는 작은 창: 위쪽 발신자 정보와 아래쪽 받기·거절 버튼은 그대로 보이고 눌림
        android.view.Window w = getWindow();
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        KeyguardManager kg = getSystemService(KeyguardManager.class);
        // 잠금 상태이거나, 화면이 꺼진 채 울려서 삼성 전체 화면 전화가 뜬 경우 → 누르면 닫히는 카드
        lockedView = (kg != null && kg.isKeyguardLocked()) || CallReceiver.screenWasOff();
        w.addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        // 잠금화면: 카드가 떠 있으면 삼성 전화 화면이 눌리지 않으므로
        // 화면 어디든 누르면(카드 포함) 카드를 바로 닫고, 손대지 않아도 6초 뒤 자동으로 닫음
        if (lockedView) w.addFlags(android.view.WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH);
        w.setLayout(android.view.WindowManager.LayoutParams.MATCH_PARENT, android.view.WindowManager.LayoutParams.WRAP_CONTENT);
        final android.view.WindowManager.LayoutParams wl = w.getAttributes();
        wl.gravity = Gravity.TOP;
        wl.y = PopupManager.cardY(this, 0.44f);   // 기본: 발신자 이름(위)과 받기 버튼(아래) 사이, 설정·끌기로 바꾼 위치 기억
        w.setAttributes(wl);
        current = this;

        String number = getIntent().getStringExtra("number");
        JSONArray entries;
        try { entries = new JSONArray(getIntent().getStringExtra("entries")); } catch (Exception e) { finish(); return; }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout card = PopupManager.buildCard(this, number == null ? "" : number, entries, this::finish, q -> {
            KeyguardManager km = getSystemService(KeyguardManager.class);
            if (km != null && km.isKeyguardLocked()) {
                km.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
                    @Override public void onDismissSucceeded() { PopupManager.openUi(getApplicationContext(), q); }
                });
            } else PopupManager.openUi(getApplicationContext(), q);
        });
        card.setClickable(true);
        // 위아래로 끌어서 옮길 수 있게
        if (!lockedView) card.setOnTouchListener(new android.view.View.OnTouchListener() {
            float sy; int y0;
            @Override public boolean onTouch(android.view.View v, android.view.MotionEvent ev) {
                switch (ev.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN: sy = ev.getRawY(); y0 = wl.y; return true;
                    case android.view.MotionEvent.ACTION_MOVE:
                        wl.y = Math.max(0, y0 + (int) (ev.getRawY() - sy));
                        getWindow().setAttributes(wl);
                        return true;
                    case android.view.MotionEvent.ACTION_UP: PopupManager.saveCardY(IncomingActivity.this, wl.y); return false;
                    default: return false;
                }
            }
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2);
        int m = Ui.dp(this, 12);
        lp.setMargins(m, 0, m, 0);
        root.addView(card, lp);
        setContentView(root);
        w.setLayout(android.view.WindowManager.LayoutParams.MATCH_PARENT, android.view.WindowManager.LayoutParams.WRAP_CONTENT);
        w.setAttributes(wl);
        h.postDelayed(this::finish, lockedView && CallReceiver.ringing ? 6_000 : 90_000);
        if (lockedView) root.setOnClickListener(v -> finish());
        if (lockedView) card.setOnClickListener(v -> finish());
    }

    @Override
    protected void onResume() {
        super.onResume();
        CallNotify.cancel(this);   // 카드가 떴으면 위쪽 알림은 필요 없음
    }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent ev) {
        if (lockedView && ev.getActionMasked() == android.view.MotionEvent.ACTION_OUTSIDE) { finish(); return true; }
        return super.onTouchEvent(ev);
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (current == this) current = null;
        super.onDestroy();
    }
}
