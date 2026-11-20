package com.webgdl.mapa;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Piezas de interfaz hechas en código: tarjetas oscuras y botones grandes para usar en el auto. */
final class Ui {
    static final int CARD = 0xF21A1E23, TEXT = 0xFFFFFFFF, SUB = 0xFFB6BEC6, ACCENT = 0xFF4FC3F7,
            BLUE = 0xFF1565C0, GREEN = 0xFF1E7B3C, RED = 0xFFC62828, GRAY = 0xFF37404A;

    final Context c;
    final float d;
    Ui(Context c) { this.c = c; d = c.getResources().getDisplayMetrics().density; }
    int dp(float v) { return Math.round(v * d); }

    GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusDp * d);
        return g;
    }
    RippleDrawable ripple(int color, float radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(0x50FFFFFF), round(color, radiusDp), round(0xFFFFFFFF, radiusDp));
    }
    LinearLayout card(int orientation, int color) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(orientation);
        l.setBackground(round(color, 14));
        l.setElevation(6 * d);
        l.setClickable(true);
        return l;
    }
    TextView label(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setIncludeFontPadding(false);
        return t;
    }
    TextView oneLine(TextView t) { t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END); return t; }
    TextView button(String s, int color, View.OnClickListener l) {
        TextView t = label(s, 19, TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(ripple(color, 12));
        t.setPadding(dp(18), 0, dp(18), 0);
        t.setMinHeight(dp(58));
        t.setSingleLine(true);
        t.setOnClickListener(l);
        return t;
    }
    ImageView icon(int res, int padDp, View.OnClickListener l) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setPadding(dp(padDp), dp(padDp), dp(padDp), dp(padDp));
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (l != null) {
            v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x50FFFFFF), null, round(0xFFFFFFFF, 30)));
            v.setOnClickListener(l);
        }
        return v;
    }
    ImageView fab(int res, View.OnClickListener l) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setPadding(dp(17), dp(17), dp(17), dp(17));
        v.setBackground(ripple(CARD, 33));
        v.setElevation(6 * d);
        v.setOnClickListener(l);
        return v;
    }
    static LinearLayout.LayoutParams lp(int w, int h, float weight) { return new LinearLayout.LayoutParams(w, h, weight); }

    /** Fila genérica: icono, título, subtítulo y texto a la derecha. */
    static final class Row {
        int icon; String title, sub, right; Object tag;
        Row(int icon, String title, String sub, String right, Object tag) {
            this.icon = icon; this.title = title; this.sub = sub; this.right = right; this.tag = tag;
        }
    }
    final class RowAdapter extends BaseAdapter {
        final List<Row> rows = new ArrayList<>();
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View v, ViewGroup parent) {
            LinearLayout l;
            if (v == null) {
                l = new LinearLayout(c);
                l.setGravity(Gravity.CENTER_VERTICAL);
                l.setMinimumHeight(dp(66));
                l.setPadding(dp(14), dp(8), dp(14), dp(8));
                ImageView iv = new ImageView(c);
                l.addView(iv, lp(dp(34), dp(34), 0));
                LinearLayout col = new LinearLayout(c);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setPadding(dp(14), 0, dp(8), 0);
                TextView t1 = label("", 19, TEXT, false);
                t1.setMaxLines(2); t1.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(t1);
                col.addView(oneLine(label("", 15, SUB, false)));
                l.addView(col, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                l.addView(label("", 16, SUB, false));
            } else l = (LinearLayout) v;
            Row r = rows.get(i);
            ImageView iv = (ImageView) l.getChildAt(0);
            if (r.icon != 0) { iv.setImageResource(r.icon); iv.setVisibility(View.VISIBLE); } else iv.setVisibility(View.INVISIBLE);
            LinearLayout col = (LinearLayout) l.getChildAt(1);
            ((TextView) col.getChildAt(0)).setText(r.title);
            TextView s = (TextView) col.getChildAt(1);
            if (r.sub == null || r.sub.isEmpty()) s.setVisibility(View.GONE); else { s.setVisibility(View.VISIBLE); s.setText(r.sub); }
            ((TextView) l.getChildAt(2)).setText(r.right == null ? "" : r.right);
            return l;
        }
    }
}
