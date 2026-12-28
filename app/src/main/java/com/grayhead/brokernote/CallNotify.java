package com.grayhead.brokernote;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 전화가 오면 '알림'으로도 세대 정보를 보여줌.
 * 삼성 전화 화면은 다른 앱의 화면 위 팝업을 숨길 수 있지만, 알림은 가려지지 않고 잠금화면에도 표시됨.
 * 잠금화면에는 "등록된 번호 전화"만 보이고, 잠금을 풀면 자세한 내용이 보임.
 */
final class CallNotify {
    private CallNotify() {}

    static final String CHANNEL = "incoming_info2";
    static final String LOCK_DETAIL = "lock_detail";   // "0"이면 잠금화면에는 요약만
    private static int lastId = 0;

    static void ensureChannel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null || nm.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "전화 수신 정보", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("등록된 번호로 전화가 오면 세대·계약 정보를 알려줍니다");
        ch.setSound(null, null);          // 전화 벨소리와 겹치지 않게 소리 없음
        ch.enableVibration(false);
        nm.createNotificationChannel(ch);
        if (nm.getNotificationChannel("incoming_info") != null) nm.deleteNotificationChannel("incoming_info");   // 예전 채널 정리
    }

    /** 전체 화면 알림 허용 여부 (안드로이드 14부터 따로 허용 필요) */
    static boolean fullScreenAllowed(Context c) {
        if (android.os.Build.VERSION.SDK_INT < 34) return true;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        return nm != null && nm.canUseFullScreenIntent();
    }

    static boolean enabled(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null || !nm.areNotificationsEnabled()) return false;
        ensureChannel(c);
        NotificationChannel ch = nm.getNotificationChannel(CHANNEL);
        return ch == null || ch.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    /** 표시했으면 true */
    static boolean show(Context c, String number, JSONArray entries) {
        if (!enabled(c)) return false;
        String title = "", text = "", unit = "";
        StringBuilder big = new StringBuilder();
        StringBuilder logsText = new StringBuilder();
        for (int i = 0; i < entries.length() && i < 3; i++) {
            JSONObject e = entries.optJSONObject(i);
            if (e == null) continue;
            String u = e.optString("unit");
            if (unit.isEmpty() && !u.isEmpty()) unit = u;
            String where = u.isEmpty() ? "" : u.replace("-", "동 ") + "호";
            String nm = e.optString("name");
            String t = (nm.isEmpty() ? e.optString("role") : nm + " · " + e.optString("role"))
                    + (where.isEmpty() ? "" : " · " + where)
                    + (e.optString("py").isEmpty() ? "" : " (" + e.optString("py") + ")");
            if (i == 0) { title = t; text = e.optString("line"); }
            else big.append("\n").append(t);
            if (i == 0 && !e.optString("line").isEmpty()) big.append(e.optString("line"));
            JSONArray logs = e.optJSONArray("logs");
            if (i == 0 && logs != null) for (int j = 0; j < logs.length() && j < 2; j++) {
                big.append("\n• ").append(logs.optString(j));
                logsText.append(logsText.length() == 0 ? "" : "\n").append("• ").append(logs.optString(j));
            }
            if (i > 0) logsText.append(logsText.length() == 0 ? "" : "\n").append("또: ").append(t);
        }
        Intent open = new Intent(c, MainActivity.class);
        open.putExtra(MainActivity.EXTRA_QUERY, unit.isEmpty() ? "q=" + number : "unit=" + unit);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 1, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        // 전체 화면 알림: 잠금·화면 꺼짐일 때 휴대폰이 직접 수신 카드(IncomingActivity)를 띄움.
        // '다른 앱 위에 표시' 권한이 뒤에서 막혀도 동작하는 공식 경로
        Intent fs = new Intent(c, IncomingActivity.class);
        fs.putExtra("number", number);
        fs.putExtra("entries", entries.toString());
        fs.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent fsPi = PendingIntent.getActivity(c, 2, fs, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification pub = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_fg)
                .setContentTitle("신동아부동산 등록 번호 전화")
                .setContentText(PopupManager.formatPhone(number))
                .build();
        android.widget.RemoteViews rv = new android.widget.RemoteViews(c.getPackageName(), R.layout.noti_caller);
        rv.setTextViewText(R.id.n_tag, "신동아부동산 · " + PopupManager.formatPhone(number));
        rv.setTextViewText(R.id.n_title, title.isEmpty() ? PopupManager.formatPhone(number) : title);
        rv.setTextViewText(R.id.n_line, text);
        rv.setViewVisibility(R.id.n_line, text.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
        rv.setTextViewText(R.id.n_logs, logsText.toString());
        rv.setViewVisibility(R.id.n_logs, logsText.length() == 0 ? android.view.View.GONE : android.view.View.VISIBLE);

        // 접힌 상태·배너용 짧은 모양 (펼치지 않아도 핵심이 보이게)
        android.widget.RemoteViews sm = new android.widget.RemoteViews(c.getPackageName(), R.layout.noti_caller_small);
        sm.setTextViewText(R.id.s_title, title.isEmpty() ? PopupManager.formatPhone(number) : title);
        String smLine = !text.isEmpty() ? text : (logsText.length() > 0 ? logsText.toString().split("\n")[0] : PopupManager.formatPhone(number));
        sm.setTextViewText(R.id.s_line, smLine);

        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_fg)
                .setColor(Ui.BRAND)
                .setContentTitle(title.isEmpty() ? PopupManager.formatPhone(number) : title)
                .setContentText(text.isEmpty() ? PopupManager.formatPhone(number) : text)
                .setStyle(new Notification.DecoratedCustomViewStyle())   // 큰 글씨 전용 모양
                .setCustomContentView(sm)
                .setCustomBigContentView(rv)
                .setCustomHeadsUpContentView(sm)
                .setSubText(PopupManager.formatPhone(number))
                .setCategory(Notification.CATEGORY_STATUS)
                .setVisibility("0".equals(Store.get(c, LOCK_DETAIL)) ? Notification.VISIBILITY_PRIVATE : Notification.VISIBILITY_PUBLIC)
                .setShowWhen(true)
                .setOnlyAlertOnce(false)
                .setPublicVersion(pub)
                .setContentIntent(fsPi)            // 알림을 누르면 통화 화면 위에 작은 카드 창 (직접 누른 창은 삼성이 막지 않음)
                .setFullScreenIntent(fsPi, true)
                .setAutoCancel(true)
                .setTimeoutAfter(10 * 60 * 1000)
                .addAction(new Notification.Action.Builder(null, "중개노트에서 보기", pi).build())
                .build();
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        try {
            if (lastId != 0) nm.cancel(lastId);
            lastId = 7100 + (int) (System.currentTimeMillis() % 100000);   // 전화마다 새 알림 → 매번 화면 위쪽에 내려옴
            nm.notify(lastId, n);
            Store.put(c, "noti_last_id", String.valueOf(lastId));
            return true;
        } catch (Exception e) { return false; }
    }

    static void cancel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        int id = lastId;
        if (id == 0) try { id = Integer.parseInt(Store.get(c, "noti_last_id")); } catch (Exception ignored) {}
        if (id != 0) nm.cancel(id);
    }
}
