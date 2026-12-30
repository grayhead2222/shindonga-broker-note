package com.grayhead.brokernote;

import android.Manifest;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.CallLog;
import android.provider.ContactsContract;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 폰 연락처에 "10동 1203호 임차인"처럼 새로 저장된 번호를 앱 연락처로 자동으로 가져오고,
 * 그 번호와의 최근 7일 통화를 상담기록에 넣고, 녹음이 있으면 요약까지 붙임. 폰 연락처는 읽기만 함.
 */
final class AutoContacts {
    private AutoContacts() {}
    static final int JOB_ID = 2027;
    private static final String SEEN = "auto_contacts_seen";
    private static final long DAYS7 = 7L * 24 * 60 * 60 * 1000;
    private static final int MAX_SUMMARIES = 5;
    private static volatile boolean running = false;

    /** 폰 연락처가 바뀌면 30초~2분 뒤 실행되도록 등록 (실행될 때마다 다시 등록) */
    static void scheduleWatch(Context c) {
        try {
            if (c.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return;
            JobScheduler js = c.getSystemService(JobScheduler.class);
            if (js == null || js.getPendingJob(JOB_ID) != null) return;
            js.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(c, ContactsJobService.class))
                    .addTriggerContentUri(new JobInfo.TriggerContentUri(ContactsContract.Contacts.CONTENT_URI,
                            JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                    .setTriggerContentUpdateDelay(30_000)
                    .setTriggerContentMaxDelay(120_000)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .build());
        } catch (Exception ignored) {}
    }

    static void runAsync(Context ctx, Runnable done) {
        final Context c = ctx.getApplicationContext();
        if (running) { if (done != null) done.run(); return; }
        running = true;
        new Thread(() -> {
            try { runBlocking(c); }
            catch (Exception e) { Store.put(c, "diag_auto", stamp() + "  새 연락처 확인 실패: " + e.getMessage()); }
            finally { running = false; if (done != null) done.run(); }
        }).start();
    }

    /** 앱을 열 때 등: 10분에 한 번만 */
    static void runIfStale(Context c) {
        if (System.currentTimeMillis() - Store.getLong(c, "auto_contacts_at") > 10 * 60 * 1000) runAsync(c, null);
    }

    private static String stamp() { return new SimpleDateFormat("M/d HH:mm", Locale.KOREA).format(new Date()); }

    private static void runBlocking(Context c) throws Exception {
        if (c.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return;
        Store.putLong(c, "auto_contacts_at", System.currentTimeMillis());
        String seenRaw = Store.get(c, SEEN);
        boolean firstRun = seenRaw.isEmpty();
        Set<String> seen = new HashSet<>();
        for (String s : seenRaw.split(",")) if (!s.isEmpty()) seen.add(s);

        // 1) 폰 연락처에서 동호수가 들어간 이름 찾기
        List<ContactImportActivity.Item> fresh = new ArrayList<>();
        Set<String> all = new HashSet<>();
        try (Cursor cur = c.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER},
                null, null, null)) {
            while (cur != null && cur.moveToNext()) {
                ContactImportActivity.Item it = ContactImportActivity.parse(cur.getString(0), cur.getString(1));
                if (it == null || !it.valid || it.phone.length() < 9 || !all.add(it.phone)) continue;
                if (seen.contains(it.phone)) continue;
                if (Phonebook.lookup(c, it.phone) != null) continue;   // 이미 앱에 있는 번호
                fresh.add(it);
            }
        }
        // 처음 한 번은 예전 연락처를 한꺼번에 넣지 않도록, 최근 7일 안에 통화한 번호만
        if (firstRun) {
            List<ContactImportActivity.Item> keep = new ArrayList<>();
            for (ContactImportActivity.Item it : fresh) if (!recentCalls(c, it.phone).isEmpty()) keep.add(it);
            fresh = keep;
        }
        all.addAll(seen);
        if (fresh.isEmpty()) { Store.put(c, SEEN, String.join(",", all)); return; }

        // 2) 앱 연락처 탭에 넣기 (시트에서 번호 중복은 건너뜀)
        JSONArray rows = new JSONArray();
        for (ContactImportActivity.Item it : fresh) {
            JSONObject r = new JSONObject();
            r.put("동", it.dong); r.put("호", it.ho); r.put("이름", it.name); r.put("역할", it.role);
            r.put("관계", it.rel); r.put("연락처", it.phone); r.put("메모", "폰 연락처 이름: " + it.raw + " (자동 가져옴)");
            rows.put(r);
        }
        JSONObject body = new JSONObject();
        body.put("action", "importContacts");
        body.put("rows", rows);
        JSONObject res = Api.post(c, body, 120000);
        Store.put(c, SEEN, String.join(",", all));
        try { Sync.runBlocking(c); } catch (Exception ignored) {}   // 다음 전화부터 카드가 뜨게

        // 3) 최근 7일 통화를 상담기록에 + 4) 녹음이 있으면 요약
        int logged = 0, summarized = 0;
        boolean canSum = Store.geminiOn(c) && c.checkSelfPermission(Recordings.permission()) == PackageManager.PERMISSION_GRANTED;
        for (ContactImportActivity.Item it : fresh) {
            JSONArray entries = Phonebook.lookup(c, it.phone);
            Who who = entries != null ? Who.of(entries) : null;
            if (who == null || who.dong.isEmpty()) {
                who = new Who(); who.dong = it.dong; who.ho = it.ho; who.name = it.name; who.role = it.role;
            }
            for (long[] call : recentCalls(c, it.phone)) {
                long date = call[0], dur = call[1]; boolean out = call[2] == 1;
                String durText = dur >= 60 ? (dur / 60) + "분 " + (dur % 60) + "초" : dur + "초";
                String head = "[통화 " + (out ? "발신" : "수신") + " " + durText + "] (연락처 저장 후 기록)";
                String when = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA).format(new Date(date));
                String id = "GR" + Long.toString(date, 36) + it.phone.substring(it.phone.length() - 4);   // 두 번 실행돼도 한 줄
                LogQueue.add(c, who.row(id, when, head));
                logged++;
                if (canSum && summarized < MAX_SUMMARIES) {
                    Recordings.Found f = Recordings.find(c, date, date + dur * 1000);
                    if (f != null && f.size <= Recordings.MAX_BYTES) {
                        try {
                            JSONObject sb = new JSONObject();
                            sb.put("action", "summarize");
                            sb.put("mime", f.mime);
                            sb.put("context", who.context());
                            sb.put("audio", Recordings.base64(c, f.uri));
                            String text = Api.post(c, sb, 200000).optString("summary");
                            if (text == null || text.trim().isEmpty()) throw new Exception("빈 요약");
                            LogQueue.add(c, who.row(id, when, head + "\n" + text.trim()));
                            summarized++;
                        } catch (Exception e) {
                            SummaryRetry.add(c, id, who.row(id, when, ""), head, "", who.context(), who.title(), date, date + dur * 1000);
                        }
                    }
                }
            }
        }
        Store.put(c, "diag_auto", stamp() + "  새 연락처 " + res.optInt("added", fresh.size()) + "건 가져옴 · 지난 통화 "
                + logged + "건 기록 · 요약 " + summarized + "건");
    }

    /** 이 번호와 최근 7일 안에 연결된 통화: {시각, 통화초, 발신이면 1} */
    private static List<long[]> recentCalls(Context c, String phone) {
        List<long[]> out = new ArrayList<>();
        if (c.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) return out;
        long from = System.currentTimeMillis() - DAYS7;
        try (Cursor cur = c.getContentResolver().query(CallLog.Calls.CONTENT_URI,
                new String[]{CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.TYPE},
                CallLog.Calls.DATE + ">=?", new String[]{String.valueOf(from)}, CallLog.Calls.DATE + " ASC")) {
            while (cur != null && cur.moveToNext()) {
                if (!phone.equals(Phonebook.normalize(cur.getString(0)))) continue;
                long dur = cur.getLong(2);
                if (dur <= 0) continue;
                out.add(new long[]{cur.getLong(1), dur, cur.getInt(3) == CallLog.Calls.OUTGOING_TYPE ? 1 : 0});
            }
        } catch (Exception ignored) {}
        return out;
    }
}
