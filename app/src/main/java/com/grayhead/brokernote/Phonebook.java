package com.grayhead.brokernote;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

/** 전화번호 → 팝업에 보여줄 정보. 메모리에 한 번 올려두고 씁니다. */
public final class Phonebook {
    private Phonebook() {}

    private static JSONObject people;

    static synchronized void invalidate() { people = null; }

    private static synchronized JSONObject load(Context c) {
        if (people == null) {
            String text = Store.readFile(c, Store.BOOK_FILE);
            try {
                people = text == null ? new JSONObject() : new JSONObject(text).optJSONObject("people");
                if (people == null) people = new JSONObject();
            } catch (Exception e) {
                people = new JSONObject();
            }
        }
        return people;
    }

    static String normalize(String raw) {
        if (raw == null) return "";
        String d = raw.replaceAll("[^0-9]", "");
        if (d.startsWith("82") && d.length() >= 11) d = "0" + d.substring(2);
        return d;
    }

    /** 등록된 번호면 항목 목록, 아니면 null */
    static JSONArray lookup(Context c, String raw) {
        String n = normalize(raw);
        if (n.length() < 9) return null;
        JSONArray a = load(c).optJSONArray(n);
        return (a == null || a.length() == 0) ? null : a;
    }

    /** 미리보기용: 저장된 첫 번째 번호 */
    static String anyNumber(Context c) {
        JSONObject p = load(c);
        java.util.Iterator<String> it = p.keys();
        return it.hasNext() ? it.next() : null;
    }

    static int size(Context c) { return load(c).length(); }

    /** 이름·번호·동호수(예: 5-1203, 5동1203)로 찾기 */
    static java.util.List<String> search(Context c, String q, int limit) {
        java.util.List<String> out = new java.util.ArrayList<>();
        String nq = q == null ? "" : q.replaceAll("[\\s\\-.동호]", "");
        if (nq.isEmpty()) return out;
        JSONObject p = load(c);
        java.util.Iterator<String> it = p.keys();
        while (it.hasNext() && out.size() < limit) {
            String num = it.next();
            JSONArray a = p.optJSONArray(num);
            boolean hit = num.contains(nq);
            for (int i = 0; !hit && a != null && i < a.length(); i++) {
                JSONObject e = a.optJSONObject(i);
                if (e == null) continue;
                if (e.optString("name").replace(" ", "").contains(nq)) hit = true;
                if (e.optString("unit").replace("-", "").equals(nq)) hit = true;
            }
            if (hit) out.add(num);
        }
        return out;
    }
}
