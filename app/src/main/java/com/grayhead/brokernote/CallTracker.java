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
        TextView title = Ui.text(c, who.title(), 17, Ui.INK, true);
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

        Runnable factOnly = () -> {
            if (done[0]) return;
            done[0] = true;
            LogQueue.add(c, who.row(when, head));
            Overlay.close(card);
        };
        btns.addView(Ui.button(c, "저장", v -> {
            if (done[0]) return;
            done[0] = true;
            StringBuilder sb = new StringBuilder(head);
            String s = summary.getText().toString().trim();
            String m = memo.getText().toString().trim();
            if (!s.isEmpty()) sb.append("\n").append(s);
            if (!m.isEmpty()) sb.append("\n메모: ").append(m);
            LogQueue.add(c, who.row(when, sb.toString()));
            Overlay.close(card);
        }), new LinearLayout.LayoutParams(0, -2, 1f));
        btns.addView(Ui.button(c, "닫기 (통화만 기록)", v -> factOnly.run()));

        // 5분 동안 아무것도 안 하면 통화 사실만 기록하고 닫음
        Overlay.postDelayed(() -> {
            if (!done[0] && memo.getText().length() == 0) factOnly.run();
        }, 5 * 60 * 1000);

        if (!Store.geminiOn(c)) {
            status.setText("갤럭시 AI 요약은 전화앱 요약 화면에서 '공유 → 신동아부동산'으로 넣을 수 있습니다.");
            return card;
        }

        // 녹음 찾기 → 요약
        new Thread(() -> {
            Recordings.Found f = null;
            if (c.checkSelfPermission(Recordings.permission()) == PackageManager.PERMISSION_GRANTED) {
                for (int i = 0; i < 8 && f == null; i++) {   // 녹음 파일 저장이 끝날 때까지 최대 약 24초 대기
                    f = Recordings.find(c, start, end);
                    if (f == null) try { Thread.sleep(3000); } catch (InterruptedException ignored) {}
                }
            }
            if (f == null) {
                Overlay.post(() -> status.setText(
                        c.checkSelfPermission(Recordings.permission()) == PackageManager.PERMISSION_GRANTED
                                ? "녹음 파일을 찾지 못했습니다. 메모만 남길 수 있습니다."
                                : "녹음 요약을 쓰려면 설정에서 '통화 녹음 읽기'를 허용해 주세요."));
                return;
            }
            if (f.size > Recordings.MAX_BYTES) {
                Overlay.post(() -> status.setText("통화가 길어 녹음 요약을 건너뜁니다."));
                return;
            }
            Overlay.post(() -> status.setText("녹음 요약 중… (10~30초)"));
            try {
                JSONObject body = new JSONObject();
                body.put("action", "summarize");
                body.put("mime", f.mime);
                body.put("context", who.context());
                body.put("audio", Recordings.base64(c, f.uri));
                String text = Api.post(c, body, 120000).optString("summary");
                Overlay.post(() -> {
                    status.setText("녹음 요약 (고쳐서 저장할 수 있습니다)");
                    summary.setText(text);
                    summary.setVisibility(View.VISIBLE);
                });
            } catch (Exception e) {
                Overlay.post(() -> status.setText("요약 실패: " + e.getMessage()));
            }
        }).start();
        return card;
    }
}
