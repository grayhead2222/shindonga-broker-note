package com.grayhead.brokernote;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 삼성 전화앱 '공유' → 신동아부동산: 갤럭시 AI 통화 요약을 상담기록에 저장 */
public class ShareActivity extends Activity {

    private RadioGroup people;
    private final List<String> shown = new ArrayList<>();
    private String autoNumber = null;
    private long callDate = 0;
    private String callHead = "";

    private int dp(float v) { return Ui.dp(this, v); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Ui.useLight();
        getWindow().setStatusBarColor(Ui.BRAND);
        Intent in = getIntent();
        String shared = in == null ? null : in.getStringExtra(Intent.EXTRA_TEXT);
        if (shared == null) shared = "";
        String subject = in == null ? null : in.getStringExtra(Intent.EXTRA_SUBJECT);

        // 1) 공유된 글 안의 전화번호  2) 3시간 이내 마지막 통화
        Matcher m = Pattern.compile("(01[016789]|02|0[3-9]\\d)[-\\s.]?\\d{3,4}[-\\s.]?\\d{4}").matcher(shared + " " + (subject == null ? "" : subject));
        while (m.find() && autoNumber == null) {
            if (Phonebook.lookup(this, m.group()) != null) autoNumber = Phonebook.normalize(m.group());
        }
        long last = Store.getLong(this, Store.LAST_CALL_DATE);
        boolean recent = last > 0 && System.currentTimeMillis() - last < 3L * 60 * 60 * 1000;
        if (autoNumber == null && recent) autoNumber = Store.get(this, Store.LAST_CALL_NUMBER);
        if (recent && autoNumber != null && autoNumber.equals(Store.get(this, Store.LAST_CALL_NUMBER))) {
            callDate = last;
            callHead = Store.get(this, Store.LAST_CALL_HEAD);
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFFF4F5F7);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(18), dp(16), dp(30));
        scroll.addView(root);

        root.addView(Ui.text(this, "통화 요약 저장", 22, Ui.INK, true));
        root.addView(Ui.text(this, "갤럭시 AI 요약을 신동아부동산 상담기록에 넣습니다.", 13, Ui.SUB, false));

        TextView who = Ui.text(this, "누구와의 통화인가요?", 15, Ui.INK, true);
        who.setPadding(0, dp(16), 0, dp(4));
        root.addView(who);
        EditText search = Ui.edit(this, "다른 사람 찾기: 이름, 번호, 동호수(5-1203)", 1);
        search.setSingleLine(true);
        root.addView(search);
        people = new RadioGroup(this);
        root.addView(people);

        TextView lbl = Ui.text(this, "요약 내용 (고칠 수 있습니다)", 15, Ui.INK, true);
        lbl.setPadding(0, dp(14), 0, dp(4));
        root.addView(lbl);
        EditText content = Ui.edit(this, "요약", 6);
        content.setText(shared.trim());
        content.setBackgroundColor(0xFFFFFFFF);
        content.setPadding(dp(10), dp(10), dp(10), dp(10));
        root.addView(content);

        LinearLayout btns = new LinearLayout(this);
        btns.setPadding(0, dp(12), 0, 0);
        btns.addView(Ui.button(this, "상담기록에 저장", v -> {
            int id = people.getCheckedRadioButtonId();
            if (id < 0 || id >= shown.size()) {
                Toast.makeText(this, "누구와의 통화인지 골라 주세요", Toast.LENGTH_LONG).show();
                return;
            }
            String num = shown.get(id);
            Who w = Who.of(Phonebook.lookup(this, num));
            long when = num.equals(Store.get(this, Store.LAST_CALL_NUMBER)) && callDate > 0 ? callDate : System.currentTimeMillis();
            String head = num.equals(Store.get(this, Store.LAST_CALL_NUMBER)) && !callHead.isEmpty()
                    ? callHead.replace("]", " · 갤럭시 AI 요약]") : "[통화 요약(갤럭시 AI)]";
            String text = content.getText().toString().trim();
            LogQueue.add(this, w.row(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA).format(new Date(when)),
                    head + (text.isEmpty() ? "" : "\n" + text)));
            finish();
        }), new LinearLayout.LayoutParams(0, -2, 1f));
        btns.addView(Ui.button(this, "취소", v -> finish()));
        root.addView(btns);

        setContentView(scroll);

        showPeople(null);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) { showPeople(s.toString()); }
        });
    }

    /** 자동으로 찾은 사람 + 검색 결과를 선택 목록으로 */
    private void showPeople(String query) {
        LinkedHashSet<String> nums = new LinkedHashSet<>();
        if (autoNumber != null && Phonebook.lookup(this, autoNumber) != null) nums.add(autoNumber);
        if (query != null && !query.trim().isEmpty()) nums.addAll(Phonebook.search(this, query, 8));
        people.removeAllViews();
        shown.clear();
        int i = 0;
        for (String n : nums) {
            JSONArray e = Phonebook.lookup(this, n);
            if (e == null) continue;
            RadioButton rb = new RadioButton(this);
            rb.setId(i++);
            Who w = Who.of(e);
            String label = w.title() + "\n" + PopupManager.formatPhone(n);
            if (n.equals(autoNumber)) label += (callDate > 0 ? "  · 방금 통화" : "  · 요약에 나온 번호");
            rb.setText(label);
            rb.setTextSize(15);
            rb.setTextColor(Ui.INK);
            rb.setPadding(0, dp(6), 0, dp(6));
            people.addView(rb);
            shown.add(n);
        }
        if (!shown.isEmpty() && people.getCheckedRadioButtonId() < 0 && shown.get(0).equals(autoNumber)) people.check(0);
        if (shown.isEmpty()) {
            TextView t = Ui.text(this, query == null || query.trim().isEmpty()
                    ? "최근 통화한 등록 번호가 없습니다. 위에서 이름이나 번호로 찾아 주세요."
                    : "찾는 사람이 없습니다.", 13, Ui.SUB, false);
            people.addView(t);
        }
    }
}
