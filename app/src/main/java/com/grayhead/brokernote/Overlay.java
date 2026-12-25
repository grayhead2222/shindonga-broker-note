package com.grayhead.brokernote;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import java.util.ArrayDeque;

/** 통화 종료 카드·문자 저장 카드를 한 번에 하나씩 차례로 띄웁니다 (입력 가능한 카드) */
final class Overlay {
    private Overlay() {}

    interface Card { View build(Context c); }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ArrayDeque<Card> QUEUE = new ArrayDeque<>();
    private static View current;
    private static Context appCtx;

    static void enqueue(Context ctx, Card card) {
        appCtx = ctx.getApplicationContext();
        MAIN.post(() -> {
            QUEUE.add(card);
            if (current == null) showNext();
        });
    }

    private static void showNext() {
        Card next = QUEUE.poll();
        if (next == null) return;
        View v;
        try { v = next.build(appCtx); } catch (Exception e) { showNext(); return; }
        WindowManager wm = (WindowManager) appCtx.getSystemService(Context.WINDOW_SERVICE);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP;
        lp.y = Ui.dp(appCtx, 60);
        lp.horizontalMargin = 0.03f;
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN;
        try {
            wm.addView(v, lp);
            current = v;
        } catch (Exception e) {
            current = null;
            showNext();
        }
    }

    /** 지금 카드를 닫고 다음 카드 표시 */
    static void close(View v) {
        MAIN.post(() -> {
            if (v == null || v != current) return;
            try { ((WindowManager) appCtx.getSystemService(Context.WINDOW_SERVICE)).removeView(v); } catch (Exception ignored) {}
            current = null;
            showNext();
        });
    }

    static void post(Runnable r) { MAIN.post(r); }
    static void postDelayed(Runnable r, long ms) { MAIN.postDelayed(r, ms); }
    static void toast(android.content.Context c, String msg) {
        MAIN.post(() -> android.widget.Toast.makeText(c.getApplicationContext(), msg, android.widget.Toast.LENGTH_LONG).show());
    }
}
