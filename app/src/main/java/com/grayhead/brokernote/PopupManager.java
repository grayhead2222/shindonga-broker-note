package com.grayhead.brokernote;

import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

/** 전화 수신 시 화면 위에 뜨는 카드 */
public final class PopupManager {
    private PopupManager() {}

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static View current;
    private static String lastNumber = "";
    private static long lastAt = 0;
    private static final Runnable AUTO_CLOSE = PopupManager::dismiss;

    /** 전화를 받은 뒤(통화 중) 정보 카드를 다시 띄움: 울리는 동안 전화 화면에 가려졌던 경우 대비 */
    static void onAnswered(Context ctx) {
        final Context c = ctx.getApplicationContext();
        MAIN.postDelayed(() -> {
            String n = lastNumber;
            if (n == null || n.isEmpty() || System.currentTimeMillis() - lastAt > 3 * 60 * 1000) return;
            JSONArray entries = Phonebook.lookup(c, n);
            if (entries == null) return;
            if (canOverlay(c) && startIncomingActivity(c, n, entries)) {
                diag(c, "통화 중 카드 창 시도");
                MAIN.postDelayed(() -> { if (!IncomingActivity.isOpen()) { CallNotify.show(c, n, entries); diag(c, "통화 중 알림 배너"); } }, 1500);
            } else {
                // 위에표시가 막혀 있으면: 알림을 새로 올려 통화 화면 위쪽에 배너로 다시 내려오게 함
                CallNotify.show(c, n, entries);
                diag(c, "통화 중 알림 배너 다시 표시");
            }
        }, 1200);
    }

    /** 수신 번호가 등록된 번호면 팝업 (두 경로에서 동시에 와도 한 번만) */
    static void onIncoming(Context ctx, String rawNumber) {
        final Context c = ctx.getApplicationContext();
        final String n = Phonebook.normalize(rawNumber);
        CallReceiver.ringing = true;   // 수신 중 (통화 선별 경로가 먼저 와도 받기 버튼이 보이게)
        MAIN.post(() -> {
            long now = System.currentTimeMillis();
            if (n.equals(lastNumber) && now - lastAt < 15000) return;
            lastNumber = n; lastAt = now;
            JSONArray entries = Phonebook.lookup(c, n);
            String result;
            if (entries == null) result = "등록되지 않은 번호 (팝업 데이터 " + Phonebook.size(c) + "개 중 없음)";
            else result = "등록된 번호 · 위에표시=" + (canOverlay(c) ? "허용" : "막힘(" + overlayMode(c) + ")")
                    + " · 전체화면알림=" + (CallNotify.fullScreenAllowed(c) ? "허용" : "꺼짐")
                    + " · 배터리=" + (batteryFree(c) ? "제한없음" : "최적화됨");
            Store.put(c, "diag_last_incoming", new java.text.SimpleDateFormat("M/d HH:mm:ss", java.util.Locale.KOREA)
                    .format(new java.util.Date()) + "  " + formatPhone(n) + "\n→ " + result);
            if (entries != null) show(c, n, entries);
            Sync.syncIfStale(c, 10L * 60 * 1000);
        });
    }

    static final String CARD_Y = "card_y";   // 카드 위치 (화면 높이 대비 0~0.85, 비어 있으면 기본값)

    /** 저장된 카드 위치(px). 설정에서 고르거나 손가락으로 옮긴 위치를 기억 */
    static int cardY(Context c, float def) {
        float r = def;
        try { String v = Store.get(c, CARD_Y); if (!v.isEmpty()) r = Float.parseFloat(v); } catch (Exception ignored) {}
        r = Math.max(0f, Math.min(0.85f, r));
        return (int) (c.getResources().getDisplayMetrics().heightPixels * r);
    }

    static void saveCardY(Context c, int px) {
        float h = c.getResources().getDisplayMetrics().heightPixels;
        if (h > 0) Store.put(c, CARD_Y, String.format(java.util.Locale.US, "%.3f", Math.max(0f, Math.min(0.85f, px / h))));
    }

    /** 3번(발신자 표시 앱) 경로: 앞으로 나와 있는 서비스를 켜 두고, 삼성 전체 화면 전화가 뜬 뒤 카드를 띄움 */
    static void onIncomingDeferred(Context ctx, String rawNumber) {
        final Context c = ctx.getApplicationContext();
        final String n = Phonebook.normalize(rawNumber);
        CallReceiver.ringing = true;
        long now = System.currentTimeMillis();
        if (n.equals(lastNumber) && now - lastAt < 15000) return;
        JSONArray entries = Phonebook.lookup(c, n);
        if (entries == null) { onIncoming(ctx, rawNumber); return; }   // 미등록 번호는 기존 경로(기록만)
        if (!CallCardService.start(c, n)) { onIncoming(ctx, rawNumber); return; }   // 실패하면 바로 카드
        lastNumber = n; lastAt = now;   // 이후 전화 상태 알림 경로에서 중복 표시 안 함
        Store.put(c, "diag_last_incoming", new java.text.SimpleDateFormat("M/d HH:mm:ss", java.util.Locale.KOREA)
                .format(new java.util.Date()) + "  " + formatPhone(n) + "\n→ 등록된 번호(3번 경로) · 전체 화면 전화 뒤 1.3초 후 카드");
    }

    static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    private static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** 수신 전화 카드 (화면 위 팝업과 잠금화면용 화면에서 같이 씀) — 테마에 맞는 색, 읽기 편한 크기 */
    static LinearLayout buildCard(Context c, String number, JSONArray entries, Runnable onClose,
                                  java.util.function.Consumer<String> onOpen) {
        final boolean viewOnly = c instanceof IncomingActivity && IncomingActivity.lockedView;   // 잠금화면: 보기 전용
        LinearLayout card = Ui.card(c);
        card.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 10));

        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.tag(c, "신동아부동산"));
        TextView num = text(c, "  " + formatPhone(number), 12, Ui.SUB, false);
        head.addView(num, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView close = text(c, "✕", 18, Ui.SUB, false);
        close.setPadding(dp(c, 10), 0, dp(c, 2), 0);
        close.setOnClickListener(v -> onClose.run());
        head.addView(close);
        card.addView(head);

        String firstUnit = "";
        for (int i = 0; i < entries.length(); i++) {
            JSONObject e = entries.optJSONObject(i);
            if (e == null) continue;
            String unit = e.optString("unit");
            if (firstUnit.isEmpty() && !unit.isEmpty()) firstUnit = unit;

            LinearLayout box = new LinearLayout(c);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(0, dp(c, i == 0 ? 8 : 6), 0, 0);
            String where = unit.isEmpty() ? "" : unit.replace("-", "동 ") + "호";
            String nm = e.optString("name");
            String title = (nm.isEmpty() ? e.optString("role") : nm + " · " + e.optString("role"))
                    + (where.isEmpty() ? "" : " · " + where)
                    + (e.optString("py").isEmpty() ? "" : " (" + e.optString("py") + ")");
            TextView t = text(c, title, i == 0 ? 16 : 14, Ui.INK, true);
            box.addView(t);
            if (!e.optString("line").isEmpty()) {
                TextView ln = text(c, e.optString("line"), 13, Ui.SUB, false);
                ln.setMaxLines(2);
                box.addView(ln);
            }
            JSONArray logs = e.optJSONArray("logs");
            if (logs != null) {
                for (int j = 0; j < logs.length() && j < 2; j++) {
                    TextView lg = text(c, "• " + logs.optString(j), 12.5f, Ui.INK, false);
                    lg.setMaxLines(1);
                    lg.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    box.addView(lg);
                }
            }
            card.addView(box);
            if (i >= 2) break;
        }

        // 울리는 중이면 카드에서 바로 받기·거절 (카드를 닫지 않아도 됨)
        if (CallReceiver.ringing && c.checkSelfPermission(android.Manifest.permission.ANSWER_PHONE_CALLS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            LinearLayout call = new LinearLayout(c);
            call.setPadding(0, dp(c, 10), 0, 0);
            Button ans = Ui.button(c, "📞 받기", v -> {
                try { c.getSystemService(android.telecom.TelecomManager.class).acceptRingingCall(); }
                catch (Exception e) { Toast.makeText(c, "받기 실패: 전화 화면에서 받아 주세요", Toast.LENGTH_SHORT).show(); }
                onClose.run();
            }, true);
            ((GradientDrawable) ans.getBackground()).setColor(0xFF2E9D5B);
            LinearLayout.LayoutParams alp = Ui.gap(c, 1f);
            if (viewOnly) { alp.height = dp(c, 52); ans.setTextSize(17); }
            call.addView(ans, alp);
            Button rej = Ui.button(c, "거절", v -> {
                boolean ok = false;
                try { ok = c.getSystemService(android.telecom.TelecomManager.class).endCall(); } catch (Exception ignored) {}
                if (!ok) Toast.makeText(c, "전화 화면에서 거절해 주세요", Toast.LENGTH_SHORT).show();
                onClose.run();
            }, true);
            ((GradientDrawable) rej.getBackground()).setColor(0xFFC0392B);
            if (viewOnly) rej.setTextSize(17);
            call.addView(rej, new LinearLayout.LayoutParams(0, dp(c, viewOnly ? 52 : 40), 1f));
            card.addView(call);
        }

        LinearLayout btns = new LinearLayout(c);
        btns.setPadding(0, dp(c, 8), 0, 0);
        final String fUnit = firstUnit;
        btns.addView(Ui.button(c, "중개노트에서 보기", v -> {
            String q = fUnit.isEmpty() ? "q=" + number : "unit=" + fUnit;
            onClose.run();
            onOpen.accept(q);
        }, true), Ui.gap(c, 1f));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, dp(c, 40));
        btns.addView(Ui.button(c, "닫기", v -> onClose.run()), cl);
        card.addView(btns);
        return card;
    }

    /** 다른 앱 위에 표시 권한 (일부 기종은 화면 뒤에서 canDrawOverlays가 잘못 false를 돌려줘 AppOps로도 확인) */
    static boolean canOverlay(Context c) {
        if (Settings.canDrawOverlays(c)) return true;
        try {
            android.app.AppOpsManager ops = (android.app.AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
            int mode = ops.unsafeCheckOpNoThrow(android.app.AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW,
                    android.os.Process.myUid(), c.getPackageName());
            return mode == android.app.AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    static String overlayMode(Context c) {
        try {
            android.app.AppOpsManager ops = (android.app.AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
            int m = ops.unsafeCheckOpNoThrow(android.app.AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, android.os.Process.myUid(), c.getPackageName());
            return m == 0 ? "allowed" : m == 1 ? "ignored" : m == 2 ? "errored" : m == 3 ? "default" : String.valueOf(m);
        } catch (Exception e) { return "?"; }
    }

    static boolean batteryFree(Context c) {
        android.os.PowerManager pm = (android.os.PowerManager) c.getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(c.getPackageName());
    }

    private static boolean startIncomingActivity(Context c, String number, JSONArray entries) {
        try {
            android.content.Intent i = new android.content.Intent(c, IncomingActivity.class);
            i.putExtra("number", number);
            i.putExtra("entries", entries.toString());
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP);
            c.startActivity(i);
            return true;
        } catch (Exception e) {
            diag(c, "전용 화면 실패: " + e.getMessage());
            return false;
        }
    }

    static void show(Context c, String number, JSONArray entries) {
        dismiss();
        diag(c, "위에표시=" + (canOverlay(c) ? "허용" : "막힘(" + overlayMode(c) + ")"));
        android.app.KeyguardManager km = (android.app.KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE);
        final boolean locked = km != null && km.isKeyguardLocked();
        android.os.PowerManager pm = (android.os.PowerManager) c.getSystemService(Context.POWER_SERVICE);
        // 화면이 꺼져 있었으면(잠금이 걸리기 전 몇 초 포함) 잠금과 똑같이 처리
        final boolean screenOff = (pm != null && !pm.isInteractive()) || CallReceiver.screenWasOff();
        if (locked || screenOff) {
            // 잠금·화면 꺼짐: 알림(전체 화면 알림)을 바로 올려야 휴대폰이 카드를 띄워 줌. 카드가 뜨면 알림은 지움
            diag(c, CallNotify.show(c, number, entries) ? (locked ? "잠금화면 알림+카드" : "화면 꺼짐 알림+카드") : "알림 꺼짐(설정 4번)");
            if (canOverlay(c)) startIncomingActivity(c, number, entries);
            return;
        }
        // 사용 중: 카드 창을 먼저, 1.5초 안에 안 뜨면 알림으로
        boolean started = canOverlay(c) && startIncomingActivity(c, number, entries);
        if (started) diag(c, "카드 창 시도");
        MAIN.postDelayed(() -> {
            if (IncomingActivity.isOpen()) { diag(c, "카드 창 표시됨"); return; }
            diag(c, CallNotify.show(c, number, entries) ? "카드 창 안 뜸 → 알림 표시" : "알림 꺼짐(설정 4번)");
        }, started ? 1500 : 0);
    }

    static void showOverlayOnly(Context c, String number, JSONArray entries) {
        dismissOverlay();
        if (!canOverlay(c)) {   // 뒤에서 권한이 막힌 상태면 시스템 오류만 나므로 전용 화면으로
            diag(c, "위에표시 막힘 → 전용 화면 시도");
            startIncomingActivity(c, number, entries);
            return;
        }
        LinearLayout card = buildCard(c, number, entries, PopupManager::dismiss, q -> openUi(c, q));
        WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        // 위쪽(삼성 전화 알림 배너)과 아래쪽(받기·거절 버튼)을 피해 화면 가운데쯤에 표시. 끌어서 옮길 수 있음
        lp.gravity = Gravity.TOP;
        lp.x = 0;
        lp.y = cardY(c, 0.24f);
        lp.horizontalMargin = 0.03f;

        // 위아래로 끌어서 옮길 수 있게
        card.setOnTouchListener(new View.OnTouchListener() {
            float startY; int startLp;
            @Override public boolean onTouch(View v, MotionEvent ev) {
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: startY = ev.getRawY(); startLp = lp.y; return true;
                    case MotionEvent.ACTION_MOVE:
                        lp.y = Math.max(0, startLp + (int) (ev.getRawY() - startY));
                        try { wm.updateViewLayout(v, lp); } catch (Exception ignored) {}
                        return true;
                    case MotionEvent.ACTION_UP: saveCardY(c, lp.y); return false;   // 옮긴 위치 기억
                    default: return false;
                }
            }
        });

        try {
            wm.addView(card, lp);
            current = card;
            MAIN.removeCallbacks(AUTO_CLOSE);
            MAIN.postDelayed(AUTO_CLOSE, 90_000);
            diag(c, "화면 위 팝업 표시");
            final View shown = card;
            MAIN.postDelayed(() -> { if (shown == current && !shown.isShown()) diag(c, "(전화 화면에 가려짐)"); }, 1500);
        } catch (Exception e) {
            diag(c, "화면 위 팝업 실패(" + e.getClass().getSimpleName() + ") → 전용 화면으로 표시");
            startIncomingActivity(c, number, entries);
        }
    }

    private static void diag(Context c, String msg) {
        String prev = Store.get(c, "diag_last_incoming");
        Store.put(c, "diag_last_incoming", prev + " · " + msg);
    }

    static void dismissOverlay() {
        MAIN.removeCallbacks(AUTO_CLOSE);
        if (current == null) return;
        try { ((WindowManager) current.getContext().getSystemService(Context.WINDOW_SERVICE)).removeView(current); } catch (Exception ignored) {}
        current = null;
    }

    static void dismiss() {
        IncomingActivity.closeIfOpen();
        MAIN.removeCallbacks(AUTO_CLOSE);
        if (current == null) return;
        try {
            WindowManager wm = (WindowManager) current.getContext().getSystemService(Context.WINDOW_SERVICE);
            wm.removeView(current);
        } catch (Exception ignored) {}
        current = null;
    }

    /** 앱 안의 중개노트 화면으로 이동 (query 예: "unit=5-1203", "q=01012345678") */
    static void openUi(Context c, String query) {
        Intent i = new Intent(c, MainActivity.class);
        i.putExtra(MainActivity.EXTRA_QUERY, query);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try { c.startActivity(i); }
        catch (Exception e) { Toast.makeText(c, "앱을 열 수 없습니다", Toast.LENGTH_LONG).show(); }
    }

    static String formatPhone(String n) {
        if (n.length() == 11) return n.substring(0, 3) + "-" + n.substring(3, 7) + "-" + n.substring(7);
        if (n.length() == 10 && n.startsWith("02")) return "02-" + n.substring(2, 6) + "-" + n.substring(6);
        if (n.length() == 10) return n.substring(0, 3) + "-" + n.substring(3, 6) + "-" + n.substring(6);
        return n;
    }
}
