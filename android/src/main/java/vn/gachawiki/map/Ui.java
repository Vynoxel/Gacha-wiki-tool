package vn.gachawiki.map;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Design tokens and small view factories shared by every page. Colors match res/values/colors.xml. */
final class Ui {
    static final int BG = 0xFF0E1320, SURFACE = 0xFF181F30, SURFACE2 = 0xFF222B40, STROKE = 0xFF2E3852;
    static final int GOLD = 0xFFE8C27A, TEXT = 0xFFECEFF6, MUTED = 0xFF98A2B6, GREEN = 0xFF7BD88F, RED = 0xFFFF8A80;
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static GradientDrawable round(Context c, int fill, float radiusDp, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, radiusDp));
        if (stroke != 0) g.setStroke(dp(c, 1), stroke);
        return g;
    }

    static int rarityColor(int r) {
        return r >= 5 ? 0xFFE3A64B : r == 4 ? 0xFFB394F0 : r == 3 ? 0xFF6FA8E0 : 0xFF8C96A8;
    }

    /** Icon tile background, like the in-game rarity frames: dark at the top, brighter at the bottom. */
    static GradientDrawable rarityBg(Context c, int r, float radiusDp) {
        int[] colors = r >= 5 ? new int[]{0xFF5E3F24, 0xFFB47E3A} : r == 4 ? new int[]{0xFF3F3466, 0xFF8467C2}
                : r == 3 ? new int[]{0xFF2C4166, 0xFF4E7AB4} : new int[]{0xFF343B4C, 0xFF59627A};
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    static int elementColor(String e) {
        switch (e == null ? "" : e) {
            case "Hỏa": return 0xFFFF7B5C;
            case "Thủy": return 0xFF4FB3FF;
            case "Lôi": return 0xFFC08CFF;
            case "Băng": return 0xFF9BE7F2;
            case "Phong": return 0xFF6FDCB9;
            case "Nham": return 0xFFF3C65A;
            case "Thảo": return 0xFF9BD65A;
            default: return MUTED;
        }
    }

    static String stars(int r) { return "★★★★★".substring(0, Math.max(1, Math.min(5, r))); }

    static SpannableStringBuilder append(SpannableStringBuilder s, CharSequence text, int color) {
        int start = s.length();
        s.append(text);
        s.setSpan(new ForegroundColorSpan(color), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    static TextView text(Context c, CharSequence s, float sp, int color, boolean medium) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (medium) t.setTypeface(MEDIUM);
        return t;
    }

    /** Section label: small, gold, spaced capitals. */
    static TextView label(Context c, String s) {
        TextView t = text(c, s.toUpperCase(), 12, GOLD, true);
        t.setLetterSpacing(0.08f);
        return t;
    }

    /** Toggle pill used for filters. */
    static TextView pill(Context c, String s, boolean on, int accent) {
        TextView t = text(c, s, 13, on ? BG : (accent != 0 ? accent : TEXT), true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 14), dp(c, 7), dp(c, 14), dp(c, 7));
        t.setBackground(on ? round(c, accent != 0 ? accent : GOLD, 20, 0) : round(c, SURFACE2, 20, STROKE));
        return t;
    }

    /** Rounded card container with comfortable padding. */
    static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(round(c, SURFACE, 16, 0));
        l.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        return l;
    }

    static LinearLayout.LayoutParams gap(Context c, float topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(c, topDp);
        return p;
    }
}
