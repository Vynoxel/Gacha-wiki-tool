package vn.gachawiki.map;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Design tokens and small view factories. The chrome is neutral; colour comes from artwork and elements. */
final class Ui {
    static final int BG = 0xFF121214, SURFACE = 0xFF1D1D20, SURFACE2 = 0xFF2A2A2E; // as res/values/colors.xml
    static final int TEXT = 0xFFF4F2EE, BODY = 0xFFD0CED2, MUTED = 0xFFA3A1A6, GREEN = 0xFF8FD19E, RED = 0xFFF0958C;
    static final int FILL = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static GradientDrawable round(Context c, int fill, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    static int rarityColor(int r) {
        return r >= 5 ? 0xFFDDA052 : r == 4 ? 0xFFA88BD8 : r == 3 ? 0xFF6E9CC9 : 0xFF85858C;
    }

    static int elementColor(String e) {
        switch (e == null ? "" : e) {
            case "Hỏa": return 0xFFF07A5A;
            case "Thủy": return 0xFF55A8F0;
            case "Lôi": return 0xFFB38AE8;
            case "Băng": return 0xFF94D9E6;
            case "Phong": return 0xFF6CCFB0;
            case "Nham": return 0xFFE0B552;
            case "Thảo": return 0xFF93C859;
            default: return 0;
        }
    }

    /** a over b, amount 0..1 of a; opaque. */
    static int mix(int a, int b, float amount) {
        return Color.rgb(Math.round(Color.red(a) * amount + Color.red(b) * (1 - amount)),
                Math.round(Color.green(a) * amount + Color.green(b) * (1 - amount)),
                Math.round(Color.blue(a) * amount + Color.blue(b) * (1 - amount)));
    }

    static String stars(int r) { return "★★★★★".substring(0, Math.max(1, Math.min(5, r))); }

    static SpannableStringBuilder append(SpannableStringBuilder s, CharSequence text, int color) {
        int start = s.length();
        s.append(text);
        s.setSpan(new ForegroundColorSpan(color), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    static TextView text(Context c, CharSequence s, float sp, int color, boolean strong) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(c.getResources().getFont(strong ? R.font.bevn_semibold : R.font.bevn_regular));
        return t;
    }

    static TextView oneLine(TextView t) {
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    static TextView heading(Context c, String s) { return text(c, s, 18, TEXT, true); }

    /** Text choice in a row of choices: the chosen one is filled, the others are bare. 44dp tall to be easy to hit. */
    static View choice(Context c, String s, boolean on, int dot) {
        SpannableStringBuilder b = new SpannableStringBuilder();
        if (dot != 0) append(b, "●  ", on ? mix(dot, 0xFF000000, 0.75f) : dot);
        b.append(s);
        TextView t = text(c, b, 14, on ? BG : MUTED, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 13), 0, dp(c, 13), 0);
        if (on) t.setBackground(round(c, TEXT, 17));
        FrameLayout f = new FrameLayout(c);
        f.setPadding(0, dp(c, 7), 0, dp(c, 7));
        f.addView(t, new FrameLayout.LayoutParams(WRAP, dp(c, 34)));
        f.setSelected(on);
        return f;
    }

    static void clip(View v, float radiusDp) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View x, Outline o) { o.setRoundRect(0, 0, x.getWidth(), x.getHeight(), dp(x.getContext(), radiusDp)); }
        });
        v.setClipToOutline(true);
    }

    /** Show url in img; safe when img is recycled for another url before the download ends. */
    static void load(ImageView img, Net.Images cache, String url) {
        img.setTag(url);
        img.setImageBitmap(cache.get(url, () -> {
            Bitmap b = cache.cache.get(url);
            if (url.equals(img.getTag()) && b != null) img.setImageBitmap(b);
        }));
    }

    /** Square picture on its element colour; 0 = neutral, so the picture itself carries the colour. */
    static ImageView picture(Context c, Net.Images cache, String url, int tint, float radiusDp) {
        ImageView img = new ImageView(c) {
            @Override protected void onMeasure(int w, int h) { super.onMeasure(w, w); }
        };
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        img.setBackgroundColor(tint == 0 ? SURFACE2 : mix(tint, SURFACE, 0.3f));
        clip(img, radiusDp);
        load(img, cache, url);
        return img;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams gap(Context c, float topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(FILL, WRAP);
        p.topMargin = dp(c, topDp);
        return p;
    }

    static LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, WRAP, 1); }

    /** count equal columns per line, with gapDp between them; short lines keep their column width. */
    static void grid(LinearLayout into, java.util.List<? extends View> cells, int count, float gapDp, float topDp) {
        Context c = into.getContext();
        for (int i = 0; i < cells.size(); i += count) {
            LinearLayout line = new LinearLayout(c);
            for (int j = 0; j < count; j++) {
                LinearLayout.LayoutParams p = weight();
                if (j > 0) p.leftMargin = dp(c, gapDp);
                line.addView(i + j < cells.size() ? cells.get(i + j) : new View(c), p);
            }
            into.addView(line, gap(c, topDp));
        }
    }
}
