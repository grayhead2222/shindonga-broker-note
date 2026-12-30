package com.grayhead.brokernote;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 문자 저장 여부를 묻는 카드 + 보낸 문자함 확인 */
final class SmsScanner {
    private SmsScanner() {}

    static final String LAST_SENT_SCAN = "sms_last_sent_scan";

    static void ask(Context ctx, String number, String body, long when, boolean sent) {
        final Context c = ctx.getApplicationContext();
        if (body == null || body.trim().isEmpty()) return;
        JSONArray entries = Phonebook.lookup(c, number);
        if (entries == null) return;
        final Who who = Who.of(entries);
        final String whenText = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA).format(new Date(when));
        final String head = sent ? "[문자 발신]" : "[문자 수신]";
        final String text = body.trim();
        String digits = number == null ? "" : number.replaceAll("\\D", "");
        final String rowId = "GS" + Long.toString(when / 1000, 36) + (digits.length() >= 4 ? digits.substring(digits.length() - 4) : digits);   // 같은 문자는 한 줄만
        if (!markSeen(c, rowId)) return;   // 이미 처리한 문자 (도착 때 처리 + 문자함 다시 확인)
        if (Store.smsAuto(c)) {
            LogQueue.add(c, who.row(rowId, whenText, head + " " + text));
            Store.put(c, "diag_sms", new SimpleDateFormat("M/d HH:mm", Locale.KOREA).format(new Date()) + "  " + who.title() + " → " + (sent ? "보낸" : "받은") + " 문자 자동 저장");
            return;
        }

        Overlay.enqueue(c, cc -> {
            LinearLayout card = Ui.card(cc);
            LinearLayout top = new LinearLayout(cc);
            top.addView(Ui.tag(cc, sent ? "보낸 문자" : "받은 문자"));
            top.addView(Ui.text(cc, "  " + whenText.substring(5), 13, Ui.SUB, false));
            card.addView(top);
            TextView title = Ui.text(cc, who.title(), 16, Ui.INK, true);
            title.setPadding(0, Ui.dp(cc, 8), 0, Ui.dp(cc, 4));
            card.addView(title);
            TextView msg = Ui.text(cc, text, 14, Ui.INK, false);
            msg.setMaxLines(8);
            card.addView(msg);
            card.addView(Ui.text(cc, "상담기록에 저장할까요?", 13, Ui.BRAND, true));
            LinearLayout btns = new LinearLayout(cc);
            btns.setPadding(0, Ui.dp(cc, 6), 0, 0);
            btns.addView(Ui.button(cc, "저장", v -> {
                LogQueue.add(cc, who.row(rowId, whenText, head + " " + text));
                Overlay.close(card);
            }), new LinearLayout.LayoutParams(0, -2, 1f));
            btns.addView(Ui.button(cc, "저장 안 함", v -> Overlay.close(card)));
            card.addView(btns);
            return card;
        });
    }

    static final int JOB_ID = 2028;
    static final String LAST_INBOX_SCAN = "sms_last_inbox_scan";
    private static final String SEEN = "sms_seen";

    /** 처음 보는 문자면 true (최근 300건만 기억) */
    private static synchronized boolean markSeen(Context c, String id) {
        String raw = Store.get(c, SEEN);
        java.util.List<String> list = new java.util.ArrayList<>(java.util.Arrays.asList(raw.isEmpty() ? new String[0] : raw.split(",")));
        if (list.contains(id)) return false;
        list.add(id);
        while (list.size() > 300) list.remove(0);
        Store.put(c, SEEN, String.join(",", list));
        return true;
    }
    /** 보낸 문자함이 바뀌면 10초~1분 뒤 확인하도록 등록 (앱을 열지 않아도 보낸 문자가 기록됨) */
    static void scheduleWatch(Context c) {
        try {
            if (c.checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) return;
            android.app.job.JobScheduler js = c.getSystemService(android.app.job.JobScheduler.class);
            if (js == null || js.getPendingJob(JOB_ID) != null) return;
            js.schedule(new android.app.job.JobInfo.Builder(JOB_ID, new android.content.ComponentName(c, SmsJobService.class))
                    .addTriggerContentUri(new android.app.job.JobInfo.TriggerContentUri(Uri.parse("content://sms"),
                            android.app.job.JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                    .setTriggerContentUpdateDelay(10_000)
                    .setTriggerContentMaxDelay(60_000)
                    .build());
        } catch (Exception ignored) {}
    }

    /** 마지막 확인 이후 보낸·받은 문자 중 등록된 번호와 주고받은 것 */
    static void scanSentAsync(Context ctx) {
        final Context c = ctx.getApplicationContext();
        if (c.checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) return;
        new Thread(() -> {
            long since = Store.getLong(c, LAST_SENT_SCAN);
            long now = System.currentTimeMillis();
            if (since == 0) { Store.putLong(c, LAST_SENT_SCAN, now); return; }   // 처음엔 예전 문자는 건너뜀
            long newest = since;
            try (Cursor cur = c.getContentResolver().query(Uri.parse("content://sms/sent"),
                    new String[]{"address", "body", "date"}, "date>?", new String[]{String.valueOf(since)}, "date ASC")) {
                while (cur != null && cur.moveToNext()) {
                    long d = cur.getLong(2);
                    newest = Math.max(newest, d);
                    ask(c, cur.getString(0), cur.getString(1), d, true);
                }
            } catch (Exception ignored) {}
            Store.putLong(c, LAST_SENT_SCAN, Math.max(newest, since));

            // 받은 문자함: 도착할 때 놓친 문자 채우기 (읽기만 함 — '안 읽음' 상태는 그대로)
            long sinceIn = Store.getLong(c, LAST_INBOX_SCAN);
            if (sinceIn == 0) { Store.putLong(c, LAST_INBOX_SCAN, now); return; }   // 처음엔 예전 문자는 건너뜀
            long newestIn = sinceIn;
            try (Cursor cur = c.getContentResolver().query(Uri.parse("content://sms/inbox"),
                    new String[]{"address", "body", "date", "date_sent"}, "date>?", new String[]{String.valueOf(sinceIn)}, "date ASC")) {
                while (cur != null && cur.moveToNext()) {
                    long d = cur.getLong(2), ds = cur.getLong(3);
                    newestIn = Math.max(newestIn, d);
                    ask(c, cur.getString(0), cur.getString(1), ds > 0 ? ds : d, false);   // 도착 때와 같은 시각 → 같은 고유번호
                }
            } catch (Exception ignored) {}
            Store.putLong(c, LAST_INBOX_SCAN, Math.max(newestIn, sinceIn));
        }).start();
    }
}
