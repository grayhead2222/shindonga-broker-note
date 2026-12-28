package com.grayhead.brokernote;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.telephony.TelephonyManager;

/** 전화가 울릴 때 → 정보 팝업, 통화가 끝났을 때 → 통화 종료 카드 */
public class CallReceiver extends BroadcastReceiver {
    static volatile boolean screenOffAtRing = false;
    static volatile long ringAt = 0;
    static volatile boolean ringing = false;   // 지금 울리는 중인지 (카드에 받기·거절 버튼 표시용)

    /** 이번 전화가 울리기 시작할 때 화면이 꺼져 있었나 */
    static boolean screenWasOff() { return screenOffAtRing && System.currentTimeMillis() - ringAt < 90_000; }

    @Override
    @SuppressWarnings("deprecation")
    public void onReceive(Context context, Intent intent) {
        if (!TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(intent.getAction())) return;
        String state = intent.getStringExtra(TelephonyManager.EXTRA_STATE);
        if (state == null) return;
        String lastState = Store.get(context, "call_last_state");
        if (lastState.isEmpty()) lastState = TelephonyManager.EXTRA_STATE_IDLE;

        ringing = TelephonyManager.EXTRA_STATE_RINGING.equals(state);
        if (TelephonyManager.EXTRA_STATE_RINGING.equals(state)) {
            if (!TelephonyManager.EXTRA_STATE_RINGING.equals(lastState)) {
                // 울리기 시작한 순간 화면이 꺼져 있었는지 기억 (꺼져 있었으면 삼성 전화가 전체 화면으로 뜸)
                android.os.PowerManager pm = (android.os.PowerManager) context.getSystemService(Context.POWER_SERVICE);
                screenOffAtRing = pm != null && !pm.isInteractive();
                ringAt = System.currentTimeMillis();
            }
            String number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER);
            if (number != null && !number.isEmpty()) PopupManager.onIncoming(context, number);   // 번호 없는 첫 알림은 무시
        } else if (TelephonyManager.EXTRA_STATE_OFFHOOK.equals(state)) {
            IncomingActivity.closeIfOpen();   // 전화를 받으면 잠금화면 카드는 닫고
            PopupManager.onAnswered(context); // 통화 화면 위에 정보 카드를 다시 띄움
        } else if (TelephonyManager.EXTRA_STATE_IDLE.equals(state)
                && !TelephonyManager.EXTRA_STATE_IDLE.equals(lastState)) {
            CallNotify.cancel(context);   // 통화가 끝나면 수신 정보 알림 정리
            IncomingActivity.closeIfOpen();   // 카드 창도 닫기
            CallCardService.stop(context);
            final PendingResult pr = goAsync();
            final Context c = context.getApplicationContext();
            new Thread(() -> {
                try {
                    Thread.sleep(2500);   // 통화 기록이 저장될 때까지 잠깐 대기
                    CallTracker.onCallEnded(c);
                    SmsScanner.scanSentAsync(c);
                } catch (Exception ignored) {
                } finally {
                    pr.finish();
                }
            }).start();
        }
        Store.put(context, "call_last_state", state);
    }
}
