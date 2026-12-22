package vn.gachawiki.map;

import android.app.Dialog;
import android.content.Context;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Character / weapon / artifact list from assets/wiki.json (built by tools/build_wiki.js). */
final class WikiPage {
    final Context ctx;
    final TextView info;
    final LinearLayout chips; // filter pills: element (characters) or weapon type (weapons)
    final Net.Images icons, big;
    JSONObject wiki;
    JSONArray items = new JSONArray();
    String kind = "", chipField = "", chip = ""; // field filtered on, and its selected value ("" = all)
    final List<JSONObject> shown = new ArrayList<>();
    String query = "";
    static final String OWNED = "\u0001owned"; // chip value for "Đã có"
    java.util.Set<String> owned = new java.util.HashSet<>(); // character ids marked "Tôi có"
    Runnable onOwnedChanged = () -> { };
    final BaseAdapter adapter = new BaseAdapter() {
        public int getCount() { return shown.size(); }
        public Object getItem(int i) { return shown.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int i, View v, ViewGroup parent) { return row(shown.get(i), (LinearLayout) v); }
    };

    WikiPage(Context ctx, EditText search, TextView info, LinearLayout chips, ListView list, Net.Images icons) {
        this.ctx = ctx;
        this.info = info;
        this.chips = chips;
        this.icons = icons;
        this.big = new Net.Images(6 * 1024, Ui.dp(ctx, 88));
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> open(shown.get(pos)));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) { query = MainActivity.fold(s.toString().trim()); filter(); }
        });
    }

    static String asset(Context c, String name) {
        try (InputStream in = c.getAssets().open(name); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } catch (Exception e) {
            throw new RuntimeException(e); // assets ship inside the APK, so this is a build bug
        }
    }

    JSONObject data() {
        try {
            if (wiki == null) wiki = new JSONObject(asset(ctx, "wiki.json"));
            return wiki;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    void show(String kind) {
        try {
            items = data().getJSONArray(kind);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        this.kind = kind;
        chipField = kind.equals("characters") ? "e" : kind.equals("weapons") ? "w" : "";
        chip = "";
        filter();
    }

    /** One-line summary, also what search matches against ("5 sao" finds 5★). */
    static String summary(JSONObject o) {
        StringBuilder b = new StringBuilder(Ui.stars(o.optInt("r")));
        for (String k : new String[]{"e", "w", "rg"}) if (!o.optString(k).isEmpty()) b.append(" · ").append(o.optString(k));
        return b.toString();
    }

    /** Same as summary(), coloured: rarity stars, element in its colour, the rest muted. */
    static CharSequence summaryStyled(JSONObject o) {
        SpannableStringBuilder s = new SpannableStringBuilder();
        Ui.append(s, Ui.stars(o.optInt("r")), Ui.rarityColor(o.optInt("r")));
        String e = o.optString("e");
        if (!e.isEmpty() && !e.equals("Không")) Ui.append(Ui.append(s, "  ·  ", Ui.MUTED), e, Ui.elementColor(e));
        for (String k : new String[]{"w", "rg"}) if (!o.optString(k).isEmpty()) Ui.append(s, "  ·  " + o.optString(k), Ui.MUTED);
        return s;
    }

    static final List<String> ORDER = java.util.Arrays.asList("", "Hỏa", "Thủy", "Lôi", "Băng", "Phong", "Nham", "Thảo",
            "Kiếm Đơn", "Trọng Kiếm", "Vũ Khí Cán Dài", "Pháp Khí", "Cung");

    void buildChips() {
        chips.removeAllViews();
        if (chipField.isEmpty()) return;
        List<String> values = new ArrayList<>();
        values.add("");
        for (int i = 0; i < items.length(); i++) {
            String v = items.optJSONObject(i).optString(chipField);
            if (!v.isEmpty() && !v.equals("Không") && !values.contains(v)) values.add(v); // "Không": Traveler/Manekin, no element
        }
        values.sort((x, y) -> Integer.compare(ORDER.indexOf(x), ORDER.indexOf(y))); // game order; unknown values last
        if (kind.equals("characters")) values.add(1, OWNED);

        for (String v : values) {
            int accent = chipField.equals("e") && !v.isEmpty() ? Ui.elementColor(v) : 0;
            String text = v.isEmpty() ? "Tất cả" : v.equals(OWNED) ? "✓ Đã có " + owned.size() : v;
            TextView p = Ui.pill(ctx, text, v.equals(chip), v.equals(OWNED) ? Ui.GREEN : accent);
            p.setOnClickListener(x -> { chip = v; filter(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(ctx, 8);
            chips.addView(p, lp);
        }
    }

    void filter() {
        buildChips(); // redraw so the selected pill shows as filled
        shown.clear();
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            String key = MainActivity.fold(o.optString("n") + " " + summary(o) + " " + o.optInt("r") + " sao " + o.optString("t"));
            boolean chipOk = chip.isEmpty() || (chip.equals(OWNED) ? isOwned(o) : chip.equals(o.optString(chipField)));
            if (key.contains(query) && chipOk) shown.add(o);
        }
        // rarity first, then name: 5★ on top
        java.text.Collator vi = java.text.Collator.getInstance(new Locale("vi")); // "Bàn" before "Bi", unlike compareTo
        shown.sort((a, b) -> a.optInt("r") != b.optInt("r") ? b.optInt("r") - a.optInt("r") : vi.compare(a.optString("n"), b.optString("n")));
        String noun = kind.equals("characters") ? "nhân vật" : kind.equals("weapons") ? "vũ khí" : "bộ thánh di vật";
        info.setText(String.format(Locale.ROOT, "%d %s  ·  dữ liệu %s", shown.size(), noun, data().optString("source")));
        adapter.notifyDataSetChanged();
    }

    boolean isOwned(JSONObject o) { return kind.equals("characters") && owned.contains(String.valueOf(o.optInt("id"))); }

    /** Icon on its rarity frame. */
    FrameLayout tile(JSONObject o, int sizeDp, Net.Images cache) {
        FrameLayout f = new FrameLayout(ctx);
        f.setBackground(Ui.rarityBg(ctx, o.optInt("r"), sizeDp / 4f));
        ImageView img = new ImageView(ctx);
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        String url = o.optString("i");
        img.setImageBitmap(cache.get(url, () -> img.setImageBitmap(cache.cache.get(url))));
        f.addView(img, new FrameLayout.LayoutParams(Ui.dp(ctx, sizeDp), Ui.dp(ctx, sizeDp)));
        return f;
    }

    View row(JSONObject o, LinearLayout r) {
        if (r == null) {
            r = new LinearLayout(ctx);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setBackground(Ui.round(ctx, Ui.SURFACE, 16, 0));
            r.setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 10), Ui.dp(ctx, 14), Ui.dp(ctx, 10));
            r.addView(new FrameLayout(ctx));
            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(Ui.dp(ctx, 14), 0, 0, 0);
            col.addView(Ui.text(ctx, "", 16, Ui.TEXT, true));
            TextView sub = Ui.text(ctx, "", 13, Ui.MUTED, false);
            sub.setPadding(0, Ui.dp(ctx, 3), 0, 0);
            col.addView(sub);
            r.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            r.addView(Ui.text(ctx, "›", 24, Ui.MUTED, false));
        }
        r.removeViewAt(0);
        r.addView(tile(o, 56, icons), 0);
        LinearLayout col = (LinearLayout) r.getChildAt(1);
        SpannableStringBuilder name = new SpannableStringBuilder(o.optString("n"));
        if (isOwned(o)) Ui.append(name, "  ✓", Ui.GREEN);
        ((TextView) col.getChildAt(0)).setText(name);
        ((TextView) col.getChildAt(1)).setText(summaryStyled(o));
        return r;
    }

    void open(JSONObject o) {
        Dialog d = new Dialog(ctx, android.R.style.Theme_Material_NoActionBar);
        d.setContentView(detailView(o, d::dismiss));
        d.show();
    }

    /** Full-screen detail page: hero header, then one card per section. */
    View detailView(JSONObject o, Runnable close) {
        LinearLayout page = new LinearLayout(ctx);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Ui.BG);
        page.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 8), Ui.dp(ctx, 16), Ui.dp(ctx, 24));

        TextView back = Ui.text(ctx, "‹  Quay lại", 15, Ui.GOLD, true);
        back.setPadding(0, Ui.dp(ctx, 12), Ui.dp(ctx, 16), Ui.dp(ctx, 12));
        back.setOnClickListener(v -> close.run());
        page.addView(back);

        LinearLayout hero = new LinearLayout(ctx);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.addView(tile(o, 88, big));
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(ctx, 16), 0, 0, 0);
        col.addView(Ui.text(ctx, o.optString("n"), 24, Ui.TEXT, true));
        if (!o.optString("t").isEmpty()) col.addView(Ui.text(ctx, o.optString("t"), 14, Ui.MUTED, false));
        TextView sum = Ui.text(ctx, summaryStyled(o), 14, Ui.MUTED, false);
        sum.setPadding(0, Ui.dp(ctx, 6), 0, 0);
        col.addView(sum);
        hero.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        page.addView(hero, Ui.gap(ctx, 4));
        if (kind.equals("characters") && o.has("id")) {
            String id = String.valueOf(o.optInt("id"));
            TextView mine = new TextView(ctx);
            Runnable paint = () -> {
                boolean on = owned.contains(id);
                mine.setText(on ? "✓  Đã có trong tài khoản" : "＋  Tôi có nhân vật này");
                mine.setTextColor(on ? Ui.BG : Ui.TEXT);
                mine.setBackground(on ? Ui.round(ctx, Ui.GREEN, 14, 0) : Ui.round(ctx, Ui.SURFACE2, 14, Ui.STROKE));
            };
            mine.setTextSize(15);
            mine.setTypeface(Ui.MEDIUM);
            mine.setGravity(Gravity.CENTER);
            mine.setPadding(0, Ui.dp(ctx, 12), 0, Ui.dp(ctx, 12));
            mine.setOnClickListener(v -> {
                if (!owned.remove(id)) owned.add(id);
                paint.run();
                onOwnedChanged.run();
                adapter.notifyDataSetChanged();
            });
            paint.run();
            page.addView(mine, Ui.gap(ctx, 14));
        }

        List<CharSequence[]> sec = new ArrayList<>();
        JSONArray bd = o.optJSONArray("bd");
        for (int i = 0; bd != null && i < bd.length(); i++) sec.add(build(bd.optJSONArray(i).optString(0), bd.optJSONArray(i).optJSONObject(1)));
        JSONArray tt = o.optJSONArray("tt");
        if (tt != null && tt.length() > 0) sec.add(new CharSequence[]{"Đội hình đề xuất", teamsText(tt)});
        add(sec, "Chỉ số", o.optString("st"));
        if (!o.optString("ef1").isEmpty()) add(sec, "Hiệu ứng 1 món", o.optString("ef1"));
        if (!o.optString("ef2").isEmpty()) add(sec, "Hiệu ứng 2 món", o.optString("ef2"));
        if (!o.optString("ef4").isEmpty()) add(sec, "Hiệu ứng 4 món", o.optString("ef4"));
        JSONArray ef = o.optJSONArray("ef");
        if (ef != null) add(sec, "Hiệu ứng · " + ef.optString(0) + " (tinh luyện 1)", ef.optString(1));
        JSONArray who = o.optJSONArray("who");
        if (who != null) add(sec, "Nhân vật nên dùng (lựa chọn số 1)", join(who, ", "));
        list(sec, "Các món", o.optJSONArray("pc"), false);
        list(sec, "Nguyên liệu đột phá (tổng)", o.optJSONArray("m"), true);
        list(sec, "Nguyên liệu thiên phú (3 kỹ năng lên Lv.10)", o.optJSONArray("tm"), true);
        list(sec, "Thiên phú", o.optJSONArray("sk"), false);
        list(sec, "Cung mệnh", o.optJSONArray("cs"), false);
        SpannableStringBuilder about = new SpannableStringBuilder();
        for (String[] k : new String[][]{{"a", "Thuộc"}, {"b", "Sinh nhật"}, {"k", "Cung mệnh"}, {"v", "Ra mắt ở phiên bản"}})
            if (!o.optString(k[0]).isEmpty()) Ui.append(Ui.append(about, (about.length() > 0 ? "\n" : "") + k[1] + "   ", Ui.MUTED), o.optString(k[0]), Ui.TEXT);
        if (about.length() > 0) sec.add(new CharSequence[]{"Thông tin", about});
        if (!o.optString("d").isEmpty()) add(sec, "Mô tả", o.optString("d"));

        for (CharSequence[] s : sec) {
            LinearLayout card = Ui.card(ctx);
            card.addView(Ui.label(ctx, s[0].toString()));
            TextView body = Ui.text(ctx, s[1], 14, Ui.TEXT, false);
            body.setLineSpacing(Ui.dp(ctx, 3), 1);
            body.setPadding(0, Ui.dp(ctx, 8), 0, 0);
            body.setTextIsSelectable(true);
            card.addView(body);
            page.addView(card, Ui.gap(ctx, 12));
        }
        ScrollView sv = new ScrollView(ctx);
        sv.setBackgroundColor(Ui.BG);
        sv.addView(page);
        return sv;
    }

    static final String[][] PIECES = {{"sands", "Cát Thời Gian"}, {"goblet", "Ly Không Gian"}, {"circlet", "Nón Lý Trí"}};
    static final String[][] TALENTS = {{"Burst", "Kỹ Năng Nộ"}, {"Skill", "Kỹ Năng Nguyên Tố"}, {"Normal Attack", "Tấn Công Thường"}};

    /** Recommended build from tools/builds.json. Artifact options: one set = 4 pieces, several = 2+2 from them. */
    CharSequence[] build(String label, JSONObject b) {
        SpannableStringBuilder t = new SpannableStringBuilder();
        JSONArray a = b.optJSONArray("a");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONArray opt = a.optJSONArray(i);
            List<String> sets = new ArrayList<>();
            for (int j = 0; j < opt.length(); j++) sets.add(opt.optString(j));
            Ui.append(t, (i > 0 ? "\n" : "") + (i + 1) + "  ", Ui.GOLD);
            if (sets.size() == 1) Ui.append(Ui.append(t, "4 món  ", Ui.MUTED), sets.get(0), Ui.TEXT);
            else Ui.append(Ui.append(t, "2+2 món  ", Ui.MUTED), String.join(" / ", sets), Ui.TEXT);
        }
        JSONObject ms = b.optJSONObject("ms");
        boolean first = true;
        for (String[] p : PIECES) {
            JSONArray v = ms == null ? null : ms.optJSONArray(p[0]);
            if (v == null || v.length() == 0) continue;
            Ui.append(t, (first ? "\n\n" : "\n") + p[1] + "   ", Ui.MUTED).append(join(v, " / "));
            first = false;
        }
        JSONArray ss = b.optJSONArray("ss");
        if (ss != null && ss.length() > 0) Ui.append(t, "\nChỉ số phụ   ", Ui.MUTED).append(join(ss, " › "));
        JSONArray w = b.optJSONArray("w");
        if (w != null && w.length() > 0) Ui.append(t, "\n\nVũ khí   ", Ui.MUTED).append(join(w, ", "));
        JSONArray tp = b.optJSONArray("tp");
        if (tp != null && tp.length() > 0) {
            List<String> names = new ArrayList<>();
            for (int i = 0; i < tp.length(); i++) {
                String x = tp.optString(i);
                for (String[] k : TALENTS) if (k[0].equals(x)) x = k[1];
                names.add(x);
            }
            Ui.append(t, "\nThiên phú   ", Ui.MUTED).append(String.join(" › ", names));
        }
        Ui.append(t, "\n\nNguồn: " + data().optString("buildSource"), Ui.MUTED);
        return new CharSequence[]{"Gợi ý build" + (label.isEmpty() ? "" : " · " + label), t};
    }

    /** [[team name, [member names]], ...]; members you marked "Tôi có" in green. */
    CharSequence teamsText(JSONArray tt) {
        java.util.Map<String, Boolean> mine = new java.util.HashMap<>();
        JSONArray cs = data().optJSONArray("characters");
        for (int i = 0; i < cs.length(); i++) mine.put(cs.optJSONObject(i).optString("n"), owned.contains(String.valueOf(cs.optJSONObject(i).optInt("id"))));
        SpannableStringBuilder b = new SpannableStringBuilder();
        for (int i = 0; i < tt.length(); i++) {
            JSONArray t = tt.optJSONArray(i), m = t.optJSONArray(1);
            Ui.append(b, (i > 0 ? "\n\n" : "") + t.optString(0) + "\n", Ui.GOLD);
            for (int j = 0; j < m.length(); j++) {
                String n = m.optString(j);
                boolean have = Boolean.TRUE.equals(mine.get(n)) || n.equals("Nhà Lữ Hành");
                Ui.append(b, (j > 0 ? "  ·  " : "") + n, have ? Ui.GREEN : Ui.TEXT);
            }
        }
        Ui.append(b, "\n\nTên xanh: nhân vật bạn đã đánh dấu \"Tôi có\".", Ui.MUTED);
        return b;
    }

    static String join(JSONArray a, String sep) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < a.length(); i++) b.append(i > 0 ? sep : "").append(a.optString(i));
        return b.toString();
    }

    static void add(List<CharSequence[]> sec, String title, CharSequence body) {
        if (body != null && body.length() > 0) sec.add(new CharSequence[]{title, body});
    }

    /** pairs: [[name, count], ...] as "name ×count" lines, or [[title, text], ...] as titled paragraphs. */
    static void list(List<CharSequence[]> sec, String title, JSONArray pairs, boolean counts) {
        if (pairs == null || pairs.length() == 0) return;
        SpannableStringBuilder b = new SpannableStringBuilder();
        for (int i = 0; i < pairs.length(); i++) {
            JSONArray p = pairs.optJSONArray(i);
            if (i > 0) b.append(counts ? "\n" : "\n\n");
            if (counts) Ui.append(b.append(p.optString(0)), String.format(Locale.GERMANY, "  ×%,d", p.optLong(1)), Ui.GOLD);
            else Ui.append(Ui.append(b, p.optString(0), Ui.GOLD).append("\n"), p.optString(1).trim(), 0xFFC9CFDC);
        }
        sec.add(new CharSequence[]{title, b});
    }
}
