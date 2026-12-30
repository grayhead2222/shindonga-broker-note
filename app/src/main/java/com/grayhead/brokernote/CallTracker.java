package com.grayhead.brokernote;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.CallLog;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 통화가 끝나면 통화 기록을 확인해, 등록된 번호면 '통화 종료 카드'를 띄움.
 * - 녹음 파일이 있으면 Gemini로 요약(서버 경유)해서 카드에 채움
 * - [저장] → 요약·메모 포함 기록 / [닫기] 또는 무응답 → 통화 사실만 기록
 */
final class CallTracker {
    private CallTracker() {}

    private static long lastHandledCallDate = 0;

    /** 백그라운드 스레드에서 호출 */
    static void onCallEnded(Context ctx) {
        final Context c = ctx.getApplicationContext();
        if (c.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) return;

        String number = null; int type = 0; long date = 0; long dur = 0;
        try (Cursor cur = c.getContentResolver().query(CallLog.Calls.CONTENT_URI,
                new String[]{CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION},
                null, null, CallLog.Calls.DATE + " DESC")) {
            if (cur != null && cur.moveToFirst()) {
                number = cur.getString(0); type = cur.getInt(1); date = cur.getLong(2); dur = cur.getLong(3);
            }
        } catch (Exception ignored) {}
        if (number == null || date == 0 || date == lastHandledCallDate) return;
        if (System.currentTimeMillis() - (date + dur * 1000) > 10 * 60 * 1000) return;   // 오래된 기록은 무시
        if (dur <= 0) return;                                                            // 연결 안 된 전화(부재중 등)는 기록 안 함
        lastHandledCallDate = date;

        JSONArray entries = Phonebook.lookup(c, number);
        if (entries == null) return;
        final Who who = Who.of(entries);
        final String dir = type == CallLog.Calls.OUTGOING_TYPE ? "발신" : "수신";
        final String durText = dur >= 60 ? (dur / 60) + "분 " + (dur % 60) + "초" : dur + "초";
        final String when = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA).format(new Date(date));
        final String head = "[통화 " + dir + " " + durText + "]";
        final long start = date, end = date + dur * 1000;
        final String fNumber = Phonebook.normalize(number);

        Store.put(c, Store.LAST_CALL_NUMBER, fNumber);            // 갤럭시 AI 요약 공유 시 이 통화로 연결
        Store.putLong(c, Store.LAST_CALL_DATE, date);
        Store.put(c, Store.LAST_CALL_HEAD, head);

        Overlay.post(PopupManager::dismiss);   // 수신 팝업은 닫기
        Overlay.enqueue(c, cc -> buildCard(cc, who, head, when, start, end, fNumber));
    }

    private static View buildCard(Context c, Who who, String head, String when, long start, long end, String number) {
        final boolean[] done = {false};
        LinearLayout card = Ui.card(c);

        LinearLayout top = new LinearLayout(c);
        top.addView(Ui.tag(c, "통화 종료"));
        top.addView(Ui.text(c, "  " + PopupManager.formatPhone(number), 13, Ui.SUB, false));
        card.addView(top);
        TextView title = Ui.text(c, who.title(), 16, Ui.INK, true);
        title.setPadding(0, Ui.dp(c, 8), 0, 0);
        card.addView(title);
        card.addView(Ui.text(c, head.replace("[", "").replace("]", "") + " · " + when.substring(5), 13, Ui.SUB, false));

        TextView status = Ui.text(c, "녹음 파일 찾는 중…", 13, Ui.BRAND, false);
        status.setPadding(0, Ui.dp(c, 8), 0, 0);
        card.addView(status);
        EditText summary = Ui.edit(c, "녹음 요약", 3);
        summary.setVisibility(View.GONE);
        card.addView(summary);
        EditText memo = Ui.edit(c, "메모 (선택)", 2);
        card.addView(memo);

        LinearLayout btns = new LinearLayout(c);
        btns.setPadding(0, Ui.dp(c, 6), 0, 0);
        card.addView(btns);

        final String rowId = Who.newId();               // 이 통화 기록의 고유번호 (요약이 늦게 와도 같은 줄을 고침)
        final String[] sumText = {""};                  // 도착한 요약
        final String[] memoAtSave = {""};
        final boolean[] summarizing = {false};

        // 저장 내용 만들기: 통화 사실 + 요약 + 메모
        java.util.function.Function<String, String> content = (sum) -> {
            StringBuilder sb = new StringBuilder(head);
            if (sum != null && !sum.trim().isEmpty()) sb.append("\n").append(sum.trim());
            if (!memoAtSave[0].isEmpty()) sb.append("\n메모: ").append(memoAtSave[0]);
            return sb.toString();
        };
        Runnable saveNow = () -> {
            if (done[0]) return;
            done[0] = true;
            memoAtSave[0] = memo.getText().toString().trim();
            String s = summary.getVisibility() == View.VISIBLE ? summary.getText().toString() : sumText[0];
            sumText[0] = s;
            LogQueue.add(c, who.row(rowId, when, content.apply(s)));
            SummaryRetry.setMemo(c, rowId, memoAtSave[0]);
            Overlay.close(card);
            if (summarizing[0]) Overlay.toast(c, "녹음 요약이 끝나면 이 기록에 자동으로 더해집니다");
        };
        btns.addView(Ui.button(c, "저장", v -> saveNow.run(), true), Ui.gap(c, 1f));
        btns.addView(Ui.button(c, "닫기", v -> saveNow.run()), new LinearLayout.LayoutParams(-2, Ui.dp(c, 40)));

        // 5분 동안 아무것도 안 하면 지금 내용으로 기록하고 닫음
        Overlay.postDelayed(() -> {
            if (!done[0] && memo.getText().length() == 0) saveNow.run();
        }, 5 * 60 * 1000);

        if (!Store.geminiOn(c)) {
            status.setText("갤럭시 AI 요약은 전화앱 요약 화면에서 '공유 → 신동아부동산'으로 넣을 수 있습니다.");
            return card;
        }

        TextView retry = Ui.text(c, "↻ 다시 요약", 14, Ui.BRAND, true);
        retry.setPadding(0, Ui.dp(c, 6), 0, 0);
        retry.setVisibility(View.GONE);
        card.addView(retry, card.indexOfChild(status) + 1);

        final Recordings.Found[] rec = {null};
        final Runnable[] summarize = {null};
        summarize[0] = () -> new Thread(() -> {
            summarizing[0] = true;
            Overlay.post(() -> retry.setVisibility(View.GONE));
            Recordings.Found f = rec[0];
            if (f == null && c.checkSelfPermission(Recordings.permission()) == PackageManager.PERMISSION_GRANTED) {
                for (int i = 0; i < 8 && f == null; i++) {   // 녹음 파일 저장이 끝날 때까지 최대 약 24초 대기
                    f = Recordings.find(c, start, end);
                    if (f == null) try { Thread.sleep(3000); } catch (InterruptedException ignored) {}
                }
                rec[0] = f;
            }
            if (f == null) {
                summarizing[0] = false;
                Store.put(c, "diag_summary", new java.text.SimpleDateFormat("M/d HH:mm", java.util.Locale.KOREA).format(new java.util.Date()) + "  " + who.title() + " → 녹음 파일 못 찾음"
                        + (c.checkSelfPermission(Recordings.permission()) == PackageManager.PERMISSION_GRANTED ? " (나중에 다시 찾아봄)" : ""));
                if (c.checkSelfPermission(Recordings.permission()) == PackageManager.PERMISSION_GRANTED)
                    SummaryRetry.add(c, rowId, who.row(rowId, when, ""), head, memoAtSave[0], who.context(), who.title(), start, end);
                Overlay.post(() -> status.setText(
                        c.checkSelfPermission(Recordings.permission()) == PackageManager.PERMISSION_GRANTED
                                ? "녹음 파일을 찾지 못했습니다. 메모만 남길 수 있습니다."
                                : "녹음 요약을 쓰려면 설정에서 '통화 녹음 읽기'를 허용해 주세요."));
                return;
            }
            if (f.size > Recordings.MAX_BYTES) {
                summarizing[0] = false;
                Store.put(c, "diag_summary", who.title() + " → 녹음이 길어 건너뜀");
                Overlay.post(() -> status.setText("통화가 길어 녹음 요약을 건너뜁니다."));
                return;
            }
            Overlay.post(() -> status.setText("녹음 요약 중… (10~60초) · 먼저 저장해도 됩니다"));
            String text = null, err = null;
            for (int t = 0; t < 2 && text == null; t++) {   // 혼잡하면 20초 뒤 한 번 더
                try {
                    JSONObject body = new JSONObject();
                    body.put("action", "summarize");
                    body.put("mime", f.mime);
                    body.put("context", who.context());
                    body.put("audio", Recordings.base64(c, f.uri));
                    text = Api.post(c, body, 200000).optString("summary");   // 혼잡 재시도까지 기다림 (최대 약 3분)
                } catch (Exception e) {
                    err = e.getMessage();
                    if (t == 0 && err != null && err.contains("혼잡")) {
                        final String e1 = err;
                        Overlay.post(() -> status.setText("Gemini가 혼잡해 20초 뒤 다시 시도합니다…"));
                        try { Thread.sleep(20000); } catch (InterruptedException ignored) {}
                    } else break;
                }
            }
            summarizing[0] = false;
            String stamp = new java.text.SimpleDateFormat("M/d HH:mm", java.util.Locale.KOREA).format(new java.util.Date());
            Store.put(c, "diag_summary", stamp + "  " + who.title() + " → " + (text != null
                    ? "요약 성공(" + text.length() + "자)" + (done[0] ? " · 저장된 기록에 더함" : " · 카드에 표시")
                    : "요약 실패: " + err));
            if (text != null) SummaryRetry.remove(c, rowId);
            else SummaryRetry.add(c, rowId, who.row(rowId, when, ""), head, memoAtSave[0], who.context(), who.title(), start, end);
            if (text != null) {
                final String tx = text;
                sumText[0] = tx;
                if (done[0]) {
                    // 이미 저장한 기록이면 같은 줄에 요약을 더해서 다시 저장
                    LogQueue.add(c, who.row(rowId, when, content.apply(tx)));
                    Overlay.post(() -> Overlay.toast(c, "녹음 요약을 상담기록에 더했습니다"));
                } else Overlay.post(() -> {
                    status.setText("녹음 요약 (고쳐서 저장할 수 있습니다)");
                    summary.setText(tx);
                    summary.setVisibility(View.VISIBLE);
                });
            } else {
                final String msg = err;
                Overlay.post(() -> {
                    if (done[0]) Overlay.toast(c, "녹음 요약 실패 — 나중에 앱을 열면 다시 시도합니다");
                    status.setText("요약 실패: " + msg + "\n(저장해 두면 나중에 자동으로 다시 요약합니다)");
                    retry.setVisibility(View.VISIBLE);
                });
            }
        }).start();
        retry.setOnClickListener(v -> { if (!summarizing[0]) summarize[0].run(); });
        summarize[0].run();
        return card;
    }
}
