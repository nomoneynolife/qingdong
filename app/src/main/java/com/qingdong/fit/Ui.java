package com.qingdong.fit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;

public final class Ui {
    private Ui() {}

    public static int color(String hex) { return Color.parseColor(hex); }
    public static final int BG = color("#07111F");
    public static final int SURFACE = color("#101E31");
    public static final int SURFACE_2 = color("#172A42");
    public static final int MINT = color("#63E6BE");
    public static final int MINT_DARK = color("#123F38");
    public static final int TEXT = color("#F4F8FC");
    public static final int MUTED = color("#93A7BD");
    public static final int ORANGE = color("#FFB86B");
    public static final int RED = color("#FF7A7A");

    public static int dp(Context c, int value) {
        return Math.round(value * c.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable shape(int fill, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        float radius = radiusDp;
        d.setCornerRadius(radius);
        if (strokeColor != 0 && strokeDp > 0) d.setStroke(strokeDp, strokeColor);
        return d;
    }

    public static TextView text(Context c, String value, int size, int color, boolean bold) {
        TextView tv = new TextView(c);
        tv.setText(value);
        tv.setTextSize(size);
        tv.setTextColor(color);
        tv.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return tv;
    }

    public static TextView label(Context c, String value) {
        return text(c, value, 12, MUTED, false);
    }

    public static TextView value(Context c, String value) {
        return text(c, value, 23, TEXT, true);
    }

    public static LinearLayout vertical(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout horizontal(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout card(Context c) {
        LinearLayout l = vertical(c);
        l.setBackground(shape(SURFACE, 22, 0, 0));
        int p = dp(c, 18);
        l.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 14);
        l.setLayoutParams(lp);
        return l;
    }

    public static LinearLayout statCard(Context c, String label, String value, String unit, int accent) {
        LinearLayout l = vertical(c);
        l.setBackground(shape(SURFACE, 20, 0, 0));
        int p = dp(c, 16);
        l.setPadding(p, p, p, p);
        l.addView(label(c, label));
        LinearLayout row = horizontal(c);
        row.setGravity(Gravity.BOTTOM);
        TextView v = text(c, value, 24, TEXT, true);
        TextView u = text(c, unit, 12, accent, true);
        u.setPadding(dp(c, 4), 0, 0, dp(c, 3));
        row.addView(v);
        row.addView(u);
        l.addView(row);
        return l;
    }

    public static Button button(Context c, String text, boolean primary) {
        Button b = new Button(c);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setTextColor(primary ? BG : TEXT);
        b.setBackground(shape(primary ? MINT : SURFACE_2, 18, 0, 0));
        b.setStateListAnimator(null);
        b.setMinHeight(dp(c, 52));
        b.setPadding(dp(c, 18), 0, dp(c, 18), 0);
        return b;
    }

    public static EditText input(Context c, String hint) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setTextColor(TEXT);
        e.setHintTextColor(MUTED);
        e.setTextSize(17);
        e.setSingleLine(true);
        e.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        e.setBackground(shape(SURFACE_2, 14, color("#29405D"), 1));
        return e;
    }

    public static TextView spacer(Context c, int height) {
        TextView s = text(c, "", 1, TEXT, false);
        s.setHeight(dp(c, height));
        return s;
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(color("#22364F"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 1)));
        lp.topMargin = dp(c, 12);
        lp.bottomMargin = dp(c, 12);
        v.setLayoutParams(lp);
        return v;
    }

    public static void applyInsets(View view) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT_WATCH) {
            view.setOnApplyWindowInsetsListener((v, insets) -> {
                int left = 0, top = 0, right = 0, bottom = 0;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    android.graphics.Insets bars = insets.getInsets(
                            android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                    left = bars.left; top = bars.top; right = bars.right; bottom = bars.bottom;
                } else {
                    left = insets.getSystemWindowInsetLeft();
                    top = insets.getSystemWindowInsetTop();
                    right = insets.getSystemWindowInsetRight();
                    bottom = insets.getSystemWindowInsetBottom();
                }
                v.setPadding(left, top, right, bottom);
                return insets;
            });
            view.requestApplyInsets();
        }
    }

    public static String oneDecimal(double value) {
        return String.format(Locale.CHINA, "%.1f", value);
    }
}
