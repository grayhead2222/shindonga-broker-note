package com.grayhead.brokernote;

import android.Manifest;
import android.app.Activity;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 설정 화면: 연결(주소·비밀키) · 팝업 데이터 동기화 · 팝업 권한 */
public class SettingsActivity extends Activity {

    private static final int REQ_PERMS = 11, REQ_ROLE = 12, REQ_AUDIO = 13, REQ_SMS = 14, REQ_NOTI = 15;
    private static final int INK = 0xFF1D2433, SUB = 0xFF6B7385, BRAND = 0xFF1F4E8C, OK = 0xFF1E9E63, WARN = 0xFFB42318;

    private TextView syncStatus, overlayStatus, phoneStatus, roleStatus, audioStatus, smsStatus, notiStatus, fullStatus, batteryStatus;
    private EditText appUrl, appKey;

    private int dp(float v) { return PopupManager.dp(this, v); }

    private TextView tv(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout card(LinearLayout parent, String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFFFFFFF);
        bg.setCornerRadius(dp(14));
        c.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        parent.addView(c, lp);
        if (title != null) {
            TextView t = tv(title, 16, INK, true);
            t.setPadding(0, 0, 0, dp(6));
            c.addView(t);
        }
        return c;
    }

    private Button button(LinearLayout parent, String label, boolean primary, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, primary ? 17 : 14);
        if (primary) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(BRAND);
            bg.setCornerRadius(dp(12));
            b.setBackground(bg);
            b.setTextColor(0xFFFFFFFF);
            b.setPadding(0, dp(14), 0, dp(14));
        }
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        parent.addView(b, lp);
        return b;
    }

    /** 권한 한 줄: 설명 + 상태 + 버튼 */
    private TextView permRow(LinearLayout parent, String title, String desc, String btn, View.OnClickListener l) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(8), 0, dp(4));
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(tv(title, 15, INK, true), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView status = tv("", 13, SUB, true);
        top.addView(status);
        row.addView(top);
        row.addView(tv(desc, 13, SUB, false));
        Button b = new Button(this);
        b.setText(btn);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        row.addView(b);
        parent.addView(row);
        return status;
    }

    private EditText field(LinearLayout parent, String label, String hint, boolean secret) {
        TextView t = tv(label, 13, SUB, false);
        t.setPadding(0, dp(8), 0, dp(2));
        parent.addView(t);
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        e.setSingleLine(true);
        e.setInputType(secret
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        parent.addView(e, new LinearLayout.LayoutParams(-1, -2));
        return e;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BRAND);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFFF4F5F7);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(18), dp(16), dp(40));
        scroll.addView(root);

        root.addView(tv("신동아부동산", 24, INK, true));
        root.addView(tv("서빙고 신동아아파트 매물·계약 관리 (설정)", 14, SUB, false));

        // ① 열기 + 동기화
        LinearLayout main = card(root, null);
        button(main, "중개노트 화면으로", true, v -> { startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)); finish(); });
        syncStatus = tv("", 13, SUB, false);
        syncStatus.setPadding(0, dp(10), 0, 0);
        main.addView(syncStatus);
        button(main, "팝업 데이터 지금 받기", false, v -> {
            syncStatus.setText("받는 중…");
            Sync.runAsync(this, (ok, msg) -> {
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                refresh();
            });
        });
        button(main, "팝업 미리보기", false, v -> previewPopup());

        // 카드 위치: 삼성 전화 팝업과 겹치지 않게 고르기
        main.addView(tv("신동아 카드 위치 (카드를 손가락으로 끌어 옮겨도 그 위치를 기억합니다)", 13, SUB, false));
        LinearLayout posRow = new LinearLayout(this);
        posRow.setPadding(0, dp(4), 0, dp(4));
        String[][] pos = {{"위쪽", "0.08"}, {"가운데", "0.36"}, {"아래쪽", "0.58"}};
        for (String[] p : pos) {
            Button b = new Button(this);
            b.setText(p[0]);
            b.setAllCaps(false);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            b.setOnClickListener(v -> {
                Store.put(this, PopupManager.CARD_Y, p[1]);
                Toast.makeText(this, "카드 위치: " + p[0] + " — 미리보기로 확인해 보세요", Toast.LENGTH_SHORT).show();
                previewPopup();
            });
            posRow.addView(b, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        main.addView(posRow);

        // ② 팝업 권한
        LinearLayout perms = card(root, "전화 팝업 설정");
        perms.addView(tv("기본 전화앱은 그대로 쓰고, 등록된 번호로 전화가 오면 화면 위에 카드가 뜹니다. 2번(또는 3번)과 4번 알림을 켜 주세요. 1번 팝업은 삼성 전화 화면에 가려질 수 있어 4번 알림으로도 함께 보여줍니다.", 13, SUB, false));
        overlayStatus = permRow(perms, "1. 다른 앱 위에 표시", "전화 화면 위에 카드를 띄우는 권한", "설정 열기", v ->
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        phoneStatus = permRow(perms, "2. 전화 상태 · 통화 기록 · 전화 받기", "수신 번호 확인과, 카드의 [받기]·[거절] 버튼에 씁니다 (번호 확인·받기에만 사용)", "권한 요청", v ->
                requestPermissions(new String[]{Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CALL_LOG, Manifest.permission.ANSWER_PHONE_CALLS}, REQ_PERMS));
        roleStatus = permRow(perms, "3. 발신자 표시 및 스팸 앱", "이 앱을 발신자 표시 앱으로 지정합니다. 전화는 막지 않습니다. 삼성 기본 '스팸 차단' 표시 대신 이 앱이 쓰입니다", "지정하기", v -> {
            RoleManager rm = getSystemService(RoleManager.class);
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
                startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING), REQ_ROLE);
            } else {
                Toast.makeText(this, "이 휴대폰에서는 지원하지 않습니다. 2번 권한을 사용해 주세요", Toast.LENGTH_LONG).show();
            }
        });

        notiStatus = permRow(perms, "4. 전화 수신 정보 알림 (권장)", "삼성 전화 화면이 팝업을 가릴 때도 화면 위쪽 알림으로 세대·계약 정보를 보여줍니다. 잠금화면 표시 여부는 아래 스위치로 정합니다", "알림 허용", v -> {
            CallNotify.ensureChannel(this);
            if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTI);
            } else {
                startActivity(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                        .putExtra(Settings.EXTRA_CHANNEL_ID, CallNotify.CHANNEL));
            }
        });

        fullStatus = permRow(perms, "7. 전체 화면 알림 (잠금화면 카드)", "화면이 잠겨 있거나 꺼져 있을 때 수신 카드를 휴대폰이 직접 띄우게 합니다. 1번 권한이 뒤에서 막혀도 동작합니다", "허용하기", v -> {
            try {
                if (android.os.Build.VERSION.SDK_INT >= 34)
                    startActivity(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + getPackageName())));
                else Toast.makeText(this, "이 휴대폰은 따로 허용할 필요가 없습니다", Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
            }
        });
        batteryStatus = permRow(perms, "8. 배터리 사용 '제한 없음'", "삼성이 앱을 '절전/잠자는 앱'으로 넣으면 뒤에서 팝업 권한이 막힙니다. 앱 정보 → 배터리 → '제한 없음'으로 바꿔 주세요", "앱 정보 열기", v ->
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));

        android.widget.Switch lockSw = new android.widget.Switch(this);
        lockSw.setText("잠금화면에서도 알림 내용(이름·동호수·계약) 보기");
        lockSw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        lockSw.setTextColor(INK);
        lockSw.setPadding(0, dp(6), 0, dp(4));
        lockSw.setChecked(!"0".equals(Store.get(this, CallNotify.LOCK_DETAIL)));
        lockSw.setOnCheckedChangeListener((b, on) -> Store.put(this, CallNotify.LOCK_DETAIL, on ? "1" : "0"));
        perms.addView(lockSw);
        android.widget.Switch fullSw = new android.widget.Switch(this);
        fullSw.setText("잠금·화면 꺼짐일 때 삼성 전화는 전체 화면으로 (3번 지정 시)");
        fullSw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        fullSw.setTextColor(INK);
        fullSw.setPadding(0, dp(6), 0, dp(4));
        fullSw.setChecked(Store.fullCallScreen(this));
        fullSw.setOnCheckedChangeListener((b, on) -> Store.put(this, Store.FULL_CALL, on ? "1" : "0"));
        perms.addView(fullSw);
        perms.addView(tv("휴대폰 사용 중에는 카드를 바로 띄워야 해서 삼성 전화가 팝업으로 뜹니다. 업데이트 후에는 3번·7번이 켜져 있는지 확인해 주세요.", 12, SUB, false));
        perms.addView(tv("끄면 잠금화면에는 '등록 번호 전화'만 보이고, 잠금을 풀어야 내용이 보입니다.", 12, SUB, false));

        // 상담기록 자동 연동
        LinearLayout logs = card(root, "상담기록 연동");
        logs.addView(tv("등록된 번호와 통화가 끝나면 '통화 종료' 카드가 뜹니다. 녹음 요약·메모를 넣어 [저장]하거나, [닫기]를 누르면 통화 사실(일시·수신/발신·통화시간)만 기록됩니다. 등록된 번호와 주고받은 문자도 상담기록에 저장됩니다(아래 6번·문자 자동 저장). (위 2번 권한 필요)", 13, SUB, false));
        android.widget.Switch gem = new android.widget.Switch(this);
        gem.setText("Gemini 자동 요약 사용 (끄면 메모만 받고, 요약은 갤럭시 AI '공유'로 넣기)");
        gem.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        gem.setTextColor(INK);
        gem.setPadding(0, dp(10), 0, dp(4));
        gem.setChecked(Store.geminiOn(this));
        gem.setOnCheckedChangeListener((b, on) -> Store.put(this, Store.GEMINI_ON, on ? "1" : "0"));
        logs.addView(gem);
        logs.addView(tv("갤럭시 AI 요약 넣기: 삼성 전화앱 → 통화 기록 → 녹음 → 요약 화면에서 공유 → '신동아부동산 상담기록'을 고르면 방금 통화한 사람으로 자동 선택됩니다.", 13, SUB, false));
        audioStatus = permRow(logs, "5. 통화 녹음 읽기", "삼성 통화 자동녹음 파일을 찾아 요약합니다 (요약은 구글 시트에 등록한 Gemini 키로 처리)", "권한 요청", v ->
                requestPermissions(new String[]{Recordings.permission()}, REQ_AUDIO));
        if ("nosms".equals(BuildConfig.FLAVOR)) {
            smsStatus = new TextView(this);
            logs.addView(tv("이 버전(본폰용)에는 문자 저장 기능이 없습니다. 구글 플레이 프로텍트가 문자 권한이 있는 직접 설치 앱을 막기 때문입니다.", 13, SUB, false));
        } else {
            smsStatus = permRow(logs, "6. 문자 받기·읽기", "등록된 번호의 받은 문자·보낸 문자를 확인합니다 (다른 번호 문자는 읽지 않음)", "권한 요청", v ->
                requestPermissions(new String[]{Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS}, REQ_SMS));
            android.widget.Switch smsSw = new android.widget.Switch(this);
            smsSw.setText("문자 자동 저장 (끄면 저장할지 물어봄)");
            smsSw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            smsSw.setTextColor(INK);
            smsSw.setPadding(0, dp(6), 0, dp(4));
            smsSw.setChecked(Store.smsAuto(this));
            smsSw.setOnCheckedChangeListener((b, on) -> Store.put(this, Store.SMS_AUTO, on ? "1" : "0"));
            logs.addView(smsSw);
            logs.addView(tv("등록된 번호의 문자만 저장합니다. 모르는 번호·광고·인증번호 문자는 저장하지 않습니다.", 12, SUB, false));
        }

        // 폰 연락처 가져오기
        LinearLayout imp = card(root, "폰 연락처에서 가져오기");
        imp.addView(tv("이름에 '10동 1203호 임차인 아들'처럼 동호수가 적힌 연락처를 골라 시트 '연락처' 탭에 복사합니다. 폰 연락처는 읽기만 하고 바꾸지 않습니다.", 13, SUB, false));
        button(imp, "연락처 목록 보기", false, v -> startActivity(new Intent(this, ContactImportActivity.class)));

        // ③ 연결 설정
        LinearLayout conf = card(root, "연결 설정");
        conf.addView(tv("구글 시트 Apps Script 웹앱 주소(액세스: 모든 사용자)와 비밀키를 넣어 주세요. 비밀키는 시트 메뉴 '중개노트 > 비밀키 새로 만들기'로 만듭니다.", 13, SUB, false));
        appUrl = field(conf, "웹앱 주소", "https://script.google.com/macros/s/…/exec", false);
        appKey = field(conf, "비밀키", "32자리 비밀키", true);
        appUrl.setText(Store.get(this, Store.POPUP_URL));
        appKey.setText(Store.getSecret(this, Store.POPUP_KEY));
        button(conf, "저장하고 연결", false, v -> {
            String u = appUrl.getText().toString().trim();
            int qi = u.indexOf('?');
            if (qi > 0) u = u.substring(0, qi);   // 주소 뒤에 붙은 ?key= 등은 떼고 저장
            Store.put(this, Store.POPUP_URL, u);
            Store.putSecret(this, Store.POPUP_KEY, appKey.getText().toString().trim());
            syncStatus.setText("연결 확인 중…");
            Sync.runAsync(this, (ok, msg) -> {
                Toast.makeText(this, ok ? "연결되었습니다. " + msg : msg, Toast.LENGTH_LONG).show();
                refresh();
                if (ok) { startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)); finish(); }
            });
        });

        TextView foot = tv("고객 정보는 이 휴대폰 안에 암호화되어 저장되며, 6시간마다 자동으로 새로 받습니다.", 12, SUB, false);
        foot.setPadding(dp(4), dp(14), dp(4), 0);
        root.addView(foot);

        setContentView(scroll);
        SyncJobService.schedule(this);
        AutoContacts.scheduleWatch(this);
        SmsScanner.scheduleWatch(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        Sync.syncIfStale(this, 60L * 60 * 1000);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        refresh();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        refresh();
    }

    private void mark(TextView t, boolean on) {
        t.setText(on ? "켜짐 ✓" : "꺼짐");
        t.setTextColor(on ? OK : WARN);
    }

    private void refresh() {
        mark(overlayStatus, PopupManager.canOverlay(this));
        mark(notiStatus, CallNotify.enabled(this));
        mark(fullStatus, CallNotify.fullScreenAllowed(this));
        mark(batteryStatus, PopupManager.batteryFree(this));
        mark(phoneStatus, checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED);
        mark(audioStatus, checkSelfPermission(Recordings.permission()) == PackageManager.PERMISSION_GRANTED);
        if (!"nosms".equals(BuildConfig.FLAVOR)) mark(smsStatus, checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED);
        RoleManager rm = getSystemService(RoleManager.class);
        mark(roleStatus, rm != null && rm.isRoleHeld(RoleManager.ROLE_CALL_SCREENING));

        long last = Store.getLong(this, Store.LAST_SYNC);
        String err = Store.get(this, Store.LAST_ERROR);
        String s = last == 0 ? "팝업 데이터: 아직 받지 않았습니다"
                : "팝업 데이터: 연락처 " + Phonebook.size(this) + "개 · 마지막 받음 "
                  + new SimpleDateFormat("M/d HH:mm", Locale.KOREA).format(new Date(last));
        int pend = LogQueue.pending(this);
        if (pend > 0) s += "\n상담기록 전송 대기: " + pend + "건 (인터넷 연결 시 자동 전송)";
        if (!err.isEmpty()) s += "\n최근 오류: " + err;
        String inc = Store.get(this, "diag_last_incoming");
        int waitN = SummaryRetry.count(this);
        String retryd = Store.get(this, "diag_retry");
        s += "\n요약 대기: " + waitN + "건" + (retryd.isEmpty() ? "" : " · 최근 재시도 " + retryd);
        String gaveUp = Store.get(this, "diag_retry_gaveup");
        if (!gaveUp.isEmpty()) s += "\n" + gaveUp;
        String smsd = Store.get(this, "diag_sms");
        if (!smsd.isEmpty()) s += "\n최근 문자: " + smsd;
        String autod = Store.get(this, "diag_auto");
        if (!autod.isEmpty()) s += "\n새 연락처 자동: " + autod;
        String sumd = Store.get(this, "diag_summary");
        if (!sumd.isEmpty()) s += "\n최근 녹음 요약: " + sumd;
        String fgs = Store.get(this, "diag_fgs");
        if (!fgs.isEmpty()) s += "\n" + fgs;
        if (inc.contains("errored"))
            s += "\n\n⚠ 삼성이 '다른 앱 위에 표시'를 뒤에서 막고 있습니다(앱을 설치·업데이트할 때마다 다시 막힘).\n앱 정보 → 오른쪽 위 ⋮ → '제한된 설정 허용' → '다른 앱 위에 표시'를 껐다 켜 주세요. (아래 8번 '앱 정보 열기')";
        s += "\n\n최근 수신 전화 감지: " + (inc.isEmpty() ? "아직 감지된 전화 없음 (2번 또는 3번 권한을 확인해 주세요)" : inc);
        syncStatus.setText(s);
    }

    private void previewPopup() {
        String n = Phonebook.anyNumber(this);
        JSONArray entries = n == null ? null : Phonebook.lookup(this, n);
        if (entries == null) {
            Toast.makeText(this, "팝업 데이터를 먼저 받아 주세요", Toast.LENGTH_LONG).show();
            return;
        }
        PopupManager.show(getApplicationContext(), n, entries);
    }
}
