package com.grayhead.brokernote;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 폰 연락처(읽기 전용)에서 이름에 동호수가 적힌 연락처를 골라 시트 '연락처' 탭으로 보냅니다.
 * 예) "10동 1203호 임차인 아들" → 동 10, 호 1203, 역할 임차인, 관계 아들
 * 폰 연락처는 읽기만 하고 절대 바꾸지 않습니다 (쓰기 권한 없음).
 */
public class ContactImportActivity extends Activity {

    private static final int REQ = 21;
    private static final Pattern UNIT = Pattern.compile("(?:신동아\\s*)?(\\d{1,2})\\s*동\\s*(\\d{3,4})\\s*호?|(\\d{1,2})\\s*[-/]\\s*(\\d{3,4})");
    private static final Set<Integer> DONGS = new HashSet<>(java.util.Arrays.asList(1, 2, 3, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16));
    private static final Set<Integer> DONG8 = new HashSet<>(java.util.Arrays.asList(1, 6, 8, 10, 13, 14));
    private static final String[] RELATIONS = {"아들", "딸", "부인", "아내", "와이프", "남편", "어머니", "엄마", "모친", "아버지", "아빠", "부친",
            "며느리", "사위", "가족", "동생", "형", "누나", "언니", "오빠", "대리인", "자녀", "손자", "손녀", "친구", "지인", "부모님"};

    static final class Item {
        String dong, ho, name = "", role = "", rel = "", phone, raw, note = "";
        boolean valid, exists;
        CheckBox box;
    }

    private final List<Item> items = new ArrayList<>();
    private LinearLayout list;
    private TextView summary;
    private Button send;

    private int dp(float v) { return Ui.dp(this, v); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Ui.useLight();
        getWindow().setStatusBarColor(Ui.BRAND);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFFF4F5F7);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(18), dp(16), dp(30));
        scroll.addView(root);
        root.addView(Ui.text(this, "폰 연락처에서 가져오기", 22, Ui.INK, true));
        root.addView(Ui.text(this, "이름에 동호수가 적힌 연락처를 시트의 '연락처' 탭으로 복사합니다. 폰 연락처는 읽기만 하고 바꾸지 않습니다.", 13, Ui.SUB, false));
        summary = Ui.text(this, "", 14, Ui.BRAND, true);
        summary.setPadding(0, dp(12), 0, dp(4));
        root.addView(summary);

        LinearLayout tools = new LinearLayout(this);
        tools.addView(Ui.button(this, "전체 선택", v -> setAll(true)));
        tools.addView(Ui.button(this, "전체 해제", v -> setAll(false)));
        root.addView(tools);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);

        send = Ui.button(this, "선택한 연락처 보내기", v -> sendSelected());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        root.addView(send, lp);
        setContentView(scroll);

        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) load();
        else {
            summary.setText("연락처 읽기 권한을 허용해 주세요.");
            requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, REQ);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) load();
        else summary.setText("권한이 없어 연락처를 읽을 수 없습니다.");
    }

    static Item parse(String displayName, String number) {
        if (displayName == null) return null;
        Matcher m = UNIT.matcher(displayName);
        if (!m.find()) return null;
        Item it = new Item();
        it.dong = m.group(1) != null ? m.group(1) : m.group(3);
        it.ho = m.group(2) != null ? m.group(2) : m.group(4);
        it.raw = displayName;
        it.phone = Phonebook.normalize(number);
        String rest = (displayName.substring(0, m.start()) + " " + displayName.substring(m.end())).replaceAll("[()\\[\\],·]", " ").trim();
        List<String> names = new ArrayList<>();
        List<String> rels = new ArrayList<>();
        for (String w : rest.split("\\s+")) {
            if (w.isEmpty()) continue;
            String role = roleOf(w);
            if (role != null) {
                if (it.role.isEmpty()) it.role = role;
                String left = w.replaceAll("임차인|세입자|임대인|집주인|소유주|소유자|매수인|매도인|임차|임대|주인|매수|매도|전세|월세", "");
                if (!left.isEmpty()) w = left; else continue;
            }
            boolean isRel = false;
            for (String r : RELATIONS) if (w.equals(r) || w.endsWith(r)) { isRel = true; break; }
            if (isRel) rels.add(w); else names.add(w);
        }
        it.rel = String.join(" ", rels);
        it.name = String.join(" ", names);
        int d = Integer.parseInt(it.dong), h = Integer.parseInt(it.ho), fl = h / 100, ln = h % 100;
        // 4호 라인 없음: 7호라인 동 1·2·3·5·6·7호, 9호라인 동 1·2·3·5·6·7·8·9호
        boolean lineOk = ln >= 1 && ln != 4 && ln <= (DONG8.contains(d) ? 9 : 7);
        it.valid = DONGS.contains(d) && fl >= 1 && fl <= 13 && lineOk;
        if (!it.valid) it.note = "동호수 확인 필요";
        return it;
    }

    static String roleOf(String w) {
        if (w.contains("임차") || w.contains("세입") || w.contains("전세") || w.contains("월세")) return "임차인";
        if (w.contains("임대")) return "임대인";
        if (w.contains("집주인") || w.contains("주인") || w.contains("소유")) return "소유자";
        if (w.contains("매수")) return "매수인";
        if (w.contains("매도")) return "매도인";
        return null;
    }

    private void load() {
        summary.setText("연락처 읽는 중…");
        new Thread(() -> {
            List<Item> found = new ArrayList<>();
            Set<String> dup = new HashSet<>();
            try (Cursor c = getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER},
                    null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC")) {
                while (c != null && c.moveToNext()) {
                    Item it = parse(c.getString(0), c.getString(1));
                    if (it == null || it.phone.length() < 9) continue;
                    if (!dup.add(it.phone)) continue;   // 같은 번호는 한 번만
                    JSONArray e = Phonebook.lookup(this, it.phone);
                    if (e != null) {
                        it.exists = true;
                        JSONObject o = e.optJSONObject(0);
                        String where = o == null ? "" : o.optString("unit").replace("-", "동 ");
                        it.note = "이미 등록된 번호" + (where.isEmpty() ? "" : " (" + where + "호)");
                    }
                    found.add(it);
                }
            } catch (Exception ignored) {}
            runOnUiThread(() -> show(found));
        }).start();
    }

    private void show(List<Item> found) {
        items.clear();
        items.addAll(found);
        list.removeAllViews();
        for (Item it : items) {
            CheckBox cb = new CheckBox(this);
            String who = (it.name + " " + it.role + " " + it.rel).trim().replaceAll("\\s+", " ");
            cb.setText(it.dong + "동 " + it.ho + "호 · " + (who.isEmpty() ? "관련 연락처" : who)
                    + "\n" + PopupManager.formatPhone(it.phone) + (it.note.isEmpty() ? "" : "  ⚠ " + it.note)
                    + "\n원래 이름: " + it.raw);
            cb.setTextSize(14);
            cb.setTextColor(it.valid && !it.exists ? Ui.INK : Ui.SUB);
            cb.setChecked(it.valid && !it.exists);
            cb.setPadding(0, dp(6), 0, dp(6));
            cb.setOnCheckedChangeListener((b, on) -> updateCount());
            it.box = cb;
            list.addView(cb);
        }
        updateCount();
    }

    private void setAll(boolean on) {
        for (Item it : items) if (it.box != null) it.box.setChecked(on && !it.exists);
        updateCount();
    }

    private int selected() {
        int n = 0;
        for (Item it : items) if (it.box != null && it.box.isChecked()) n++;
        return n;
    }

    private void updateCount() {
        int ok = 0, ex = 0, bad = 0;
        for (Item it : items) { if (it.exists) ex++; else if (!it.valid) bad++; else ok++; }
        summary.setText("동호수가 적힌 연락처 " + items.size() + "개 (새로 넣을 것 " + ok + " · 이미 등록 " + ex + " · 동호수 확인 " + bad + ")");
        send.setText("선택한 " + selected() + "건 시트로 보내기");
    }

    private void sendSelected() {
        List<JSONObject> rows = new ArrayList<>();
        for (Item it : items) {
            if (it.box == null || !it.box.isChecked()) continue;
            JSONObject r = new JSONObject();
            try {
                r.put("동", it.dong); r.put("호", it.ho); r.put("이름", it.name); r.put("역할", it.role);
                r.put("관계", it.rel); r.put("연락처", it.phone); r.put("메모", "폰 연락처 이름: " + it.raw);
            } catch (Exception ignored) {}
            rows.add(r);
        }
        if (rows.isEmpty()) { Toast.makeText(this, "선택한 연락처가 없습니다", Toast.LENGTH_SHORT).show(); return; }
        send.setEnabled(false);
        send.setText("보내는 중…");
        new Thread(() -> {
            int added = 0, skipped = 0;
            String err = null;
            try {
                for (int i = 0; i < rows.size(); i += 200) {
                    JSONArray part = new JSONArray();
                    for (int j = i; j < Math.min(rows.size(), i + 200); j++) part.put(rows.get(j));
                    JSONObject body = new JSONObject();
                    body.put("action", "importContacts");
                    body.put("rows", part);
                    JSONObject res = Api.post(this, body, 120000);
                    added += res.optInt("added");
                    skipped += res.optInt("skipped");
                }
            } catch (Exception e) { err = e.getMessage(); }
            final int fa = added, fs = skipped; final String fe = err;
            runOnUiThread(() -> {
                if (fe != null) {
                    Toast.makeText(this, "보내기 실패: " + fe + (fa > 0 ? " (" + fa + "건은 저장됨)" : ""), Toast.LENGTH_LONG).show();
                    send.setEnabled(true);
                    updateCount();
                    return;
                }
                Toast.makeText(this, fa + "건 저장" + (fs > 0 ? ", 중복 " + fs + "건 건너뜀" : "") + ". 팝업 데이터를 새로 받습니다.", Toast.LENGTH_LONG).show();
                Sync.runAsync(this, (ok, msg) -> { load(); send.setEnabled(true); });
            });
        }).start();
    }
}
