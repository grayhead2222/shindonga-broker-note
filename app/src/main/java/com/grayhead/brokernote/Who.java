package com.grayhead.brokernote;

import org.json.JSONArray;
import org.json.JSONObject;

/** 전화번호에 해당하는 사람 요약 (상담기록의 동·호·대상) */
final class Who {
    String name = "", role = "", dong = "", ho = "", py = "";

    static Who of(JSONArray entries) {
        Who w = new Who();
        if (entries == null) return w;
        JSONObject pick = null;
        for (int i = 0; i < entries.length(); i++) {
            JSONObject e = entries.optJSONObject(i);
            if (e == null) continue;
            if (pick == null) pick = e;
            if (!e.optString("unit").isEmpty()) { pick = e; break; }
        }
        if (pick == null) return w;
        w.name = pick.optString("name");
        w.role = pick.optString("role");
        w.py = pick.optString("py");
        String unit = pick.optString("unit");
        int i = unit.indexOf('-');
        if (i > 0) { w.dong = unit.substring(0, i); w.ho = unit.substring(i + 1); }
        return w;
    }

    String target() { return (role + " " + name).trim(); }

    String where() { return dong.isEmpty() ? "" : dong + "동 " + ho + "호"; }

    String title() {
        String s = name.isEmpty() ? (role.isEmpty() ? "등록된 연락처" : role) : name + (role.isEmpty() ? "" : " · " + role);
        if (!where().isEmpty()) s += " · " + where();
        return s;
    }

    /** Gemini 요약에 넘길 상대방 정보 */
    String context() {
        String s = target();
        if (!where().isEmpty()) s += ", " + where() + (py.isEmpty() ? "" : " (" + py + ")");
        return s;
    }

    static String newId() {
        return "G" + Long.toString(System.currentTimeMillis(), 36) + Integer.toString((int) (Math.random() * 1296), 36);
    }

    JSONObject row(String when, String content) { return row(newId(), when, content); }

    /** 같은 ID로 다시 보내면 시트의 같은 줄이 고쳐짐 (요약이 나중에 도착할 때 사용) */
    JSONObject row(String id, String when, String content) {
        JSONObject r = new JSONObject();
        try {
            // 고유번호: 같은 기록이 두 번 전송돼도 시트에는 한 줄만 남음
            r.put("ID", id);
            r.put("일시", when);
            r.put("동", dong);
            r.put("호", ho);
            r.put("대상", target());
            r.put("내용", content);
        } catch (Exception ignored) {}
        return r;
    }
}
