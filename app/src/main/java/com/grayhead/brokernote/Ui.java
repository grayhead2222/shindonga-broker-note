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
    static final int INK = 0xFF1D2433, SUB = 0xFF5B6476, BRAND = 0xFF1F4E8C, GOLD = 0xFFD4AF37;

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
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFFFFFFF);
        bg.setCornerRadius(dp(c, 18));
        bg.setStroke(dp(c, 2), BRAND);
        card.setBackground(bg);
        card.setElevation(dp(c, 12));
        return card;
    }

    static TextView tag(Context c, String s) {
        TextView tag = text(c, s, 12, 0xFFFFFFFF, true);
        GradientDrawable tb = new GradientDrawable();
        tb.setColor(BRAND);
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
        e.setMinLines(lines);
        e.setMaxLines(8);
        e.setGravity(android.view.Gravity.TOP);
        return e;
    }

    static Button button(Context c, String label, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }
}
