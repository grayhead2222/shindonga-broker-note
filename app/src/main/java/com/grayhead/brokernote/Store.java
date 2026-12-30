package com.grayhead.brokernote;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** 설정값과 팝업 데이터를 휴대폰 안에 암호화해 저장합니다 (Android Keystore AES-GCM). */
public final class Store {
    private Store() {}

    static final String POPUP_URL = "popup_url";   // 웹앱 주소 (화면·팝업 데이터 공용)
    static final String POPUP_KEY = "popup_key";
    static final String LAST_SYNC = "last_sync";
    static final String LAST_COUNT = "last_count";
    static final String LAST_ERROR = "last_error";
    static final String BOOK_FILE = "phonebook.enc";
    static final String GEMINI_ON = "gemini_on";            // "0"이면 Gemini 자동 요약 끔
    static final String LAST_CALL_NUMBER = "last_call_number";
    static final String LAST_CALL_DATE = "last_call_date";
    static final String LAST_CALL_HEAD = "last_call_head";

    static boolean geminiOn(Context c) { return !"0".equals(get(c, GEMINI_ON)); }

    private static final String ALIAS = "brokernote_key";

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    static String get(Context c, String k) { return prefs(c).getString(k, ""); }
    static long getLong(Context c, String k) { return prefs(c).getLong(k, 0L); }
    static void put(Context c, String k, String v) { prefs(c).edit().putString(k, v).apply(); }
    static void putLong(Context c, String k, long v) { prefs(c).edit().putLong(k, v).apply(); }

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias(ALIAS)) {
            KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder(ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build());
            return g.generateKey();
        }
        return ((KeyStore.SecretKeyEntry) ks.getEntry(ALIAS, null)).getSecretKey();
    }

    private static byte[] encrypt(String text) throws Exception {
        Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
        ci.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv = ci.getIV();
        byte[] ct = ci.doFinal(text.getBytes(StandardCharsets.UTF_8));
        byte[] out = new byte[1 + iv.length + ct.length];
        out[0] = (byte) iv.length;
        System.arraycopy(iv, 0, out, 1, iv.length);
        System.arraycopy(ct, 0, out, 1 + iv.length, ct.length);
        return out;
    }

    private static String decrypt(byte[] data) throws Exception {
        int n = data[0];
        byte[] iv = new byte[n];
        System.arraycopy(data, 1, iv, 0, n);
        Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
        ci.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
        byte[] pt = ci.doFinal(data, 1 + n, data.length - 1 - n);
        return new String(pt, StandardCharsets.UTF_8);
    }

    /** 비밀키처럼 민감한 설정값 */
    static void putSecret(Context c, String k, String v) {
        try {
            put(c, k, v == null || v.isEmpty() ? "" : Base64.encodeToString(encrypt(v), Base64.NO_WRAP));
        } catch (Exception e) {
            put(c, k, "");
        }
    }

    static String getSecret(Context c, String k) {
        String s = get(c, k);
        if (s.isEmpty()) return "";
        try { return decrypt(Base64.decode(s, Base64.NO_WRAP)); } catch (Exception e) { return ""; }
    }

    static void writeFile(Context c, String name, String text) throws Exception {
        byte[] data = encrypt(text);
        try (FileOutputStream o = c.getApplicationContext().openFileOutput(name, Context.MODE_PRIVATE)) {
            o.write(data);
        }
    }

    static String readFile(Context c, String name) {
        try (FileInputStream in = c.getApplicationContext().openFileInput(name)) {
            return decrypt(readAll(in));
        } catch (Exception e) {
            return null;
        }
    }

    static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int r;
        while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
        return bo.toByteArray();
    }

    static final String FULL_CALL = "full_call_screen";
    static final String SMS_AUTO = "sms_auto";            // "0"이면 문자 저장 전에 물어봄
    static boolean smsAuto(android.content.Context c) { return !"0".equals(get(c, SMS_AUTO)); }
    /** 3번 경로: 삼성 전체 화면 전화를 유지하고 카드는 조금 늦게 (기본 켬) */
    static boolean fullCallScreen(android.content.Context c) { return !"0".equals(get(c, FULL_CALL)); }
}
