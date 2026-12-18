package com.grayhead.brokernote;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import android.util.Base64;

import java.io.InputStream;

/** 삼성 통화 자동녹음 파일 찾기 (내장 저장공간 Recordings/Call 등) */
final class Recordings {
    private Recordings() {}

    /** 녹음 파일 읽기 권한 (안드로이드 13 이상은 READ_MEDIA_AUDIO) */
    static String permission() {
        return android.os.Build.VERSION.SDK_INT >= 33 ? android.Manifest.permission.READ_MEDIA_AUDIO
                : android.Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    static final long MAX_BYTES = 18L * 1024 * 1024;   // Gemini 한 번에 보낼 수 있는 크기 이내

    static final class Found {
        Uri uri; String mime; long size; String name;
    }

    /** 통화 종료 시각(endMs) 전후에 새로 생긴 통화 녹음 파일 */
    static Found find(Context c, long startMs, long endMs) {
        Uri col = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        String[] proj = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.MIME_TYPE, MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.RELATIVE_PATH, MediaStore.Audio.Media.DATE_ADDED};
        long fromSec = (startMs / 1000) - 30;
        String sel = MediaStore.Audio.Media.DATE_ADDED + ">=?";
        try (Cursor cur = c.getContentResolver().query(col, proj, sel, new String[]{String.valueOf(fromSec)},
                MediaStore.Audio.Media.DATE_ADDED + " DESC")) {
            if (cur == null) return null;
            while (cur.moveToNext()) {
                String path = cur.getString(4) == null ? "" : cur.getString(4);
                String name = cur.getString(1) == null ? "" : cur.getString(1);
                String p = (path + "/" + name).toLowerCase();
                boolean isCall = p.contains("call") || p.contains("통화") || p.contains("record/call");
                if (!isCall) continue;
                long added = cur.getLong(5) * 1000;
                if (added > endMs + 5 * 60 * 1000) continue;
                Found f = new Found();
                f.uri = ContentUris.withAppendedId(col, cur.getLong(0));
                f.mime = cur.getString(2) == null ? "audio/mp4" : cur.getString(2);
                if (f.mime.equals("audio/x-m4a") || f.mime.equals("audio/m4a")) f.mime = "audio/mp4";
                f.size = cur.getLong(3);
                f.name = name;
                return f;
            }
        } catch (Exception ignored) {}
        return null;
    }

    static String base64(Context c, Uri uri) throws Exception {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new Exception("녹음 파일을 열 수 없습니다");
            return Base64.encodeToString(Store.readAll(in), Base64.NO_WRAP);
        }
    }
}
