package com.grayhead.brokernote;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 팝업 카드용 공통 화면 조각 */
final class Ui {
    private Ui() {}
    static final int GOLD = 0xFFD4AF37;
    // 휴대폰 테마(밝게/어둡게)에 따라 바뀌는 색 — card()를 부를 때 맞춰짐
    static int INK = 0xFF1D2433, SUB = 0xFF5B6476, BRAND = 0xFF1F4E8C;
    static int CARD = 0xFFFFFFFF, STROKE = 0xFF1F4E8C, TAG = 0xFF1F4E8C, BTN = 0xFFEEF2FA;
    static boolean dark;

    /** 밝은 바탕으로 고정된 전체 화면(공유·연락처 가져오기)용 */
    static void useLight() { dark = false; setColors(); }

    static void applyTheme(Context c) {
        int m = c.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        dark = m == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        setColors();
    }

    private static void setColors() {
        if (dark) { INK = 0xFFF3F5F9; SUB = 0xFFB4BDCC; BRAND = 0xFF8DB3F5; CARD = 0xFF1F2533; STROKE = 0xFF5A7DB8; TAG = 0xFF2E5FA8; BTN = 0xFF2C3446; }
        else      { INK = 0xFF1D2433; SUB = 0xFF5B6476; BRAND = 0xFF1F4E8C; CARD = 0xFFFFFFFF; STROKE = 0xFF1F4E8C; TAG = 0xFF1F4E8C; BTN = 0xFFEEF2FA; }
    }

    static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static LinearLayout card(Context c) {
        applyTheme(c);
        LinearLayout card = new LinearLayout(c);
        card.setForceDarkAllowed(false);   // 삼성 '앱 다크 모드'가 색을 멋대로 뒤집지 않게
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CARD);
        bg.setCornerRadius(dp(c, 18));
        bg.setStroke(dp(c, 2), STROKE);
        card.setBackground(bg);
        card.setElevation(dp(c, 12));
        return card;
    }

    static TextView tag(Context c, String s) {
        TextView tag = text(c, s, 11, 0xFFFFFFFF, true);
        GradientDrawable tb = new GradientDrawable();
        tb.setColor(TAG);
        tb.setCornerRadius(dp(c, 8));
        tag.setBackground(tb);
        tag.setPadding(dp(c, 8), dp(c, 3), dp(c, 8), dp(c, 3));
        return tag;
    }

    static EditText edit(Context c, String hint, int lines) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        e.setTextColor(INK);
        e.setHintTextColor(SUB);
        e.setBackgroundTintList(android.content.res.ColorStateList.valueOf(SUB));
        e.setMinLines(lines);
        e.setMaxLines(8);
        e.setGravity(android.view.Gravity.TOP);
        return e;
    }

    static Button button(Context c, String label, View.OnClickListener l) { return button(c, label, l, false); }

    /** 테마와 상관없이 잘 보이는 둥근 버튼 (primary: 진한 파랑 바탕 + 흰 글씨) */
    static Button button(Context c, String label, View.OnClickListener l, boolean primary) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTextColor(primary ? 0xFFFFFFFF : INK);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(primary ? TAG : BTN);
        bg.setCornerRadius(dp(c, 12));
        b.setBackground(bg);
        b.setStateListAnimator(null);
        b.setMinHeight(dp(c, 40)); b.setMinimumHeight(dp(c, 40));
        b.setPadding(dp(c, 14), 0, dp(c, 14), 0);
        b.setOnClickListener(l);
        return b;
    }

    static LinearLayout.LayoutParams gap(Context c, float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(weight > 0 ? 0 : -2, dp(c, 40), weight);
        lp.setMargins(0, 0, dp(c, 8), 0);
        return lp;
    }
}
