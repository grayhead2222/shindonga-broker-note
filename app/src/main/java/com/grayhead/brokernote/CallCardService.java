package com.grayhead.brokernote;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import org.json.JSONArray;

/**
 * 발신자 표시 앱(3번) 경로로 전화가 들어오면 잠깐 앞으로 나와 있는 서비스.
 * 카드를 바로 띄우면 삼성이 '앱 사용 중'으로 보고 전화를 작은 팝업으로 띄우므로,
 * 삼성 전체 화면 전화가 먼저 뜨게 기다렸다가(약 1.3초) 카드를 띄움. 통화가 끝나면 스스로 멈춤.
 */
public class CallCardService extends Service {
    static final String CH = "call_card_fg";
    private static final int ID = 7099;
    private final Handler h = new Handler(Looper.getMainLooper());

    static boolean start(Context c, String number) {
        try {
            Intent i = new Intent(c, CallCardService.class).putExtra("number", number);
            c.startForegroundService(i);
            return true;
        } catch (Exception e) {
            Store.put(c, "diag_fgs", "앞으로 나오기 실패: " + e.getClass().getSimpleName());
            return false;
        }
    }

    static void stop(Context c) {
        try { c.stopService(new Intent(c, CallCardService.class)); } catch (Exception ignored) {}
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && nm.getNotificationChannel(CH) == null) {
            NotificationChannel ch = new NotificationChannel(CH, "수신 카드 준비", NotificationManager.IMPORTANCE_MIN);
            ch.setDescription("전화가 울리는 동안 카드를 띄우려고 잠깐 표시됩니다");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Notification n = new Notification.Builder(this, CH)
                .setSmallIcon(R.drawable.ic_launcher_fg)
                .setContentTitle("신동아부동산")
                .setContentText("수신 정보 확인 중")
                .setOngoing(true)
                .build();
        try {
            if (android.os.Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(ID, n);
        } catch (Exception e) {
            Store.put(this, "diag_fgs", "앞으로 나오기 실패: " + e.getClass().getSimpleName());
            stopSelf();
            return START_NOT_STICKY;
        }
        final String number = intent == null ? "" : intent.getStringExtra("number");
        final Context c = getApplicationContext();
        h.removeCallbacksAndMessages(null);
        h.postDelayed(() -> {
            JSONArray entries = Phonebook.lookup(c, number);
            if (entries != null) PopupManager.show(c, number, entries);
        }, 1300);
        h.postDelayed(this::stopSelf, 3 * 60 * 1000);   // 안전장치: 3분 뒤 자동 종료
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        h.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
