package vn.gachawiki.map;

import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.Html;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Characters, weapons and artifacts from assets/wiki.json (built by tools/build_wiki.js): grid, detail pages, team rows, guide. */
final class WikiPage {
    static final String OWNED = "\u0001owned"; // filter value for "Đã có"
    static final List<String> ORDER = Arrays.asList("Hỏa", "Thủy", "Lôi", "Băng", "Phong", "Nham", "Thảo",
            "Kiếm Đơn", "Trọng Kiếm", "Vũ Khí Cán Dài", "Pháp Khí", "Cung");

    final Context ctx;
    final View page;
    final EditText search;
    final LinearLayout chips;
    final Net.Images icons, splashes;
    private JSONObject wiki;
    private final Map<String, JSONObject> byName = new HashMap<>(); // kind + name -> entry
    private final Map<Integer, JSONObject> byId = new HashMap<>(); // characters
    JSONArray items = new JSONArray();
    String kind = "", chip = "", query = ""; // chip: "" = all
    final List<JSONObject> shown = new ArrayList<>();
    final Set<String> owned = new HashSet<>(); // character ids marked "Tôi có"
    Runnable onOwnedChanged = () -> { };

    final BaseAdapter adapter = new BaseAdapter() {
        public int getCount() { return shown.size(); }
        public Object getItem(int i) { return shown.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int i, View v, ViewGroup parent) { return cell(shown.get(i)); }
    };

    /** page: R.id.pageWiki. */
    WikiPage(Context ctx, View page, Net.Images icons, Net.Images splashes) {
        this.ctx = ctx;
        this.page = page;
        this.icons = icons;
        this.splashes = splashes;
        chips = page.findViewById(R.id.wikiChips);
        GridView list = page.findViewById(R.id.wikiList);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> open(shown.get(pos), kind));
        search = page.findViewById(R.id.wikiSearch);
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
        if (wiki == null) {
            try {
                setData(new JSONObject(asset(ctx, "wiki.json")));
            } catch (org.json.JSONException e) {
                throw new RuntimeException(e);
            }
        }
        return wiki;
    }

    void setData(JSONObject w) {
        wiki = w;
        for (String k : new String[]{"characters", "weapons", "artifacts"}) {
            JSONArray a = w.optJSONArray(k);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                byName.put(k + o.optString("n"), o);
                if (o.has("id")) byId.put(o.optInt("id"), o);
            }
        }
    }

    JSONObject find(String kind, String name) { data(); return byName.get(kind + name); }

    JSONObject character(int id) { data(); return byId.get(id); }

    // ---- Lưới ------------------------------------------------------------------------------------------

    void show(String kind) {
        this.kind = kind;
        items = data().optJSONArray(kind);
        chip = "";
        boolean cast = kind.equals("characters");
        ((TextView) page.findViewById(R.id.wikiTitle)).setText(cast ? "Nhân vật" : "Kho đồ");
        search.setHint(cast ? "Tìm tên, vùng, 5 sao" : "Tìm tên, 5 sao");
        LinearLayout kinds = page.findViewById(R.id.wikiKinds);
        kinds.setVisibility(cast ? View.GONE : View.VISIBLE);
        kinds.removeAllViews();
        for (String[] k : new String[][]{{"weapons", "Vũ khí"}, {"artifacts", "Thánh di vật"}}) kinds.addView(tab(k[1], kind.equals(k[0]), () -> show(k[0])));
        search.setText(""); // also runs filter()
    }

    /** Text tab with an underline when selected. */
    View tab(String label, boolean on, Runnable click) {
        LinearLayout t = Ui.column(ctx);
        t.setPadding(0, 0, Ui.dp(ctx, 22), 0);
        TextView x = Ui.text(ctx, label, 16, on ? Ui.TEXT : Ui.MUTED, true);
        x.setGravity(Gravity.CENTER_VERTICAL);
        t.addView(x, new LinearLayout.LayoutParams(Ui.WRAP, Ui.dp(ctx, 42)));
        View line = new View(ctx);
        if (on) line.setBackground(Ui.round(ctx, Ui.TEXT, 2));
        t.addView(line, new LinearLayout.LayoutParams(Ui.FILL, Ui.dp(ctx, 3)));
        t.setPadding(0, 0, Ui.dp(ctx, 22), Ui.dp(ctx, 12));
        t.setSelected(on);
        t.setOnClickListener(v -> click.run());
        return t;
    }

    void buildChips() {
        chips.removeAllViews();
        String field = kind.equals("characters") ? "e" : kind.equals("weapons") ? "w" : "";
        if (field.isEmpty()) return;
        List<String> values = new ArrayList<>(Collections.singletonList(""));
        if (field.equals("e")) values.add(OWNED);
        for (String v : ORDER) for (int i = 0; i < items.length(); i++) if (items.optJSONObject(i).optString(field).equals(v)) { values.add(v); break; }
        for (String v : values) {
            String label = v.isEmpty() ? "Tất cả" : v.equals(OWNED) ? "Đã có" : v.equals("Vũ Khí Cán Dài") ? "Cán Dài" : v;
            View c = Ui.choice(ctx, label, v.equals(chip), Ui.elementColor(v));
            c.setOnClickListener(x -> { chip = v; filter(); });
            chips.addView(c);
        }
    }

    void filter() {
        buildChips();
        shown.clear();
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            String key = MainActivity.fold(String.join(" ", o.optString("n"), o.optString("e"), o.optString("w"), o.optString("rg"), o.optInt("r") + " sao", o.optString("t")));
            boolean chipOk = chip.isEmpty() || (chip.equals(OWNED) ? isOwned(o) : chip.equals(o.optString("e")) || chip.equals(o.optString("w")));
            if (key.contains(query) && chipOk) shown.add(o);
        }
        Collator vi = Collator.getInstance(new Locale("vi")); // "Bàn" before "Bi", unlike compareTo
        shown.sort((a, b) -> a.optInt("r") != b.optInt("r") ? b.optInt("r") - a.optInt("r") : vi.compare(a.optString("n"), b.optString("n")));
        adapter.notifyDataSetChanged();
    }

    boolean isOwned(JSONObject o) { return o.has("id") && owned.contains(String.valueOf(o.optInt("id"))); }

    /** Portrait on its element colour, with a rarity edge and a tick when owned. */
    FrameLayout portrait(JSONObject o, float radiusDp, boolean tick) {
        FrameLayout f = new FrameLayout(ctx);
        f.addView(Ui.picture(ctx, icons, o.optString("i"), Ui.elementColor(o.optString("e")), 0), new FrameLayout.LayoutParams(Ui.FILL, Ui.WRAP));
        View edge = new View(ctx);
        edge.setBackgroundColor(Ui.rarityColor(o.optInt("r")));
        f.addView(edge, new FrameLayout.LayoutParams(Ui.FILL, Ui.dp(ctx, 3), Gravity.BOTTOM));
        if (tick && isOwned(o)) {
            TextView t = Ui.text(ctx, "✓", 12, Ui.BG, true);
            t.setGravity(Gravity.CENTER);
            t.setBackground(Ui.round(ctx, Ui.GREEN, 10));
            FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(Ui.dp(ctx, 20), Ui.dp(ctx, 20), Gravity.END);
            p.setMargins(0, Ui.dp(ctx, 6), Ui.dp(ctx, 6), 0);
            f.addView(t, p);
        }
        Ui.clip(f, radiusDp);
        return f;
    }

    View cell(JSONObject o) {
        LinearLayout c = Ui.column(ctx);
        c.addView(portrait(o, 14, true));
        TextView n = Ui.text(ctx, o.optString("n"), 13, Ui.TEXT, true);
        if (kind.equals("characters")) Ui.oneLine(n); else n.setLines(2);
        n.setPadding(Ui.dp(ctx, 2), Ui.dp(ctx, 6), 0, 0);
        c.addView(n);
        return c;
    }

    // ---- Chi tiết --------------------------------------------------------------------------------------

    void open(JSONObject o, String kind) {
        Dialog d = new Dialog(ctx, R.style.DetailTheme);
        View v = detailView(o, kind, "", d::dismiss);
        d.setContentView(v);
        d.getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        v.setOnApplyWindowInsetsListener((x, in) -> { // the artwork runs under the status bar, the controls do not
            ((ViewGroup.MarginLayoutParams) x.findViewById(R.id.back).getLayoutParams()).topMargin = in.getSystemWindowInsetTop() + Ui.dp(ctx, 8);
            View bar = x.findViewById(R.id.bar);
            bar.getLayoutParams().height = in.getSystemWindowInsetTop() + Ui.dp(ctx, 60);
            bar.setPadding(bar.getPaddingLeft(), in.getSystemWindowInsetTop(), bar.getPaddingRight(), 0);
            x.requestLayout();
            x.setPadding(0, 0, 0, in.getSystemWindowInsetBottom());
            return in.consumeSystemWindowInsets();
        });
        d.show();
    }

    static String splash(String icon) { return icon.replace("UI_AvatarIcon_", "UI_Gacha_AvatarImg_"); } // as tools/build_offline.py

    View detailView(JSONObject o, String kind, String firstTab, Runnable close) {
        boolean cast = kind.equals("characters");
        int tint = Ui.elementColor(o.optString("e"));
        LinearLayout body = Ui.column(ctx);

        FrameLayout hero = new FrameLayout(ctx);
        hero.setBackgroundColor(tint == 0 ? Ui.SURFACE2 : Ui.mix(tint, Ui.BG, 0.38f));
        ImageView art = new ImageView(ctx);
        art.setScaleType(cast ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        if (!cast) art.setPadding(0, Ui.dp(ctx, 56), 0, Ui.dp(ctx, 96));
        Ui.load(art, cast ? splashes : icons, cast ? splash(o.optString("i")) : o.optString("i"));
        hero.addView(art, new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL));
        View fade = new View(ctx);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{Ui.BG & 0xFFFFFF, (Ui.BG & 0xFFFFFF) | 0xCC000000, Ui.BG}));
        hero.addView(fade, new FrameLayout.LayoutParams(Ui.FILL, Ui.dp(ctx, 190), Gravity.BOTTOM));

        LinearLayout foot = new LinearLayout(ctx);
        foot.setGravity(Gravity.BOTTOM);
        LinearLayout who = Ui.column(ctx);
        TextView name = Ui.text(ctx, o.optString("n"), 30, Ui.TEXT, true);
        name.setIncludeFontPadding(false);
        who.addView(name);
        SpannableStringBuilder sub = new SpannableStringBuilder();
        Ui.append(sub, Ui.stars(o.optInt("r")), Ui.rarityColor(o.optInt("r")));
        String e = Ui.elementColor(o.optString("e")) == 0 ? "" : o.optString("e");
        if (!e.isEmpty()) Ui.append(sub, "   " + e, Ui.elementColor(e));
        for (String k : new String[]{"w", "rg"}) if (!o.optString(k).isEmpty()) Ui.append(sub, "   " + o.optString(k), Ui.BODY);
        TextView line = Ui.text(ctx, sub, 13, Ui.BODY, false);
        line.setPadding(0, Ui.dp(ctx, 6), 0, 0);
        who.addView(line);
        foot.addView(who, Ui.weight());
        if (cast) foot.addView(ownToggle(String.valueOf(o.optInt("id"))), new LinearLayout.LayoutParams(Ui.WRAP, Ui.dp(ctx, 44)));
        foot.setPadding(Ui.dp(ctx, 20), 0, Ui.dp(ctx, 16), Ui.dp(ctx, 12));
        hero.addView(foot, new FrameLayout.LayoutParams(Ui.FILL, Ui.WRAP, Gravity.BOTTOM));
        body.addView(hero, new LinearLayout.LayoutParams(Ui.FILL, Ui.dp(ctx, cast ? 400 : 320)));

        LinearLayout content = Ui.column(ctx);
        content.setPadding(Ui.dp(ctx, 20), 0, Ui.dp(ctx, 20), Ui.dp(ctx, 40));
        if (cast) {
            HorizontalScrollView scroll = new HorizontalScrollView(ctx);
            scroll.setHorizontalScrollBarEnabled(false);
            LinearLayout tabs = new LinearLayout(ctx);
            tabs.setPadding(Ui.dp(ctx, 20), Ui.dp(ctx, 4), 0, 0);
            scroll.addView(tabs);
            body.addView(scroll);
            castTab(o, tabs, content, firstTab.isEmpty() ? "Build" : firstTab);
        } else {
            itemContent(o, content);
        }
        body.addView(content);

        ScrollView sv = new ScrollView(ctx);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(body);
        FrameLayout root = new FrameLayout(ctx);
        root.setBackgroundColor(Ui.BG);
        root.addView(sv);
        // once the artwork has scrolled away, a solid bar with the name sits behind the back button
        TextView bar = Ui.oneLine(Ui.text(ctx, o.optString("n"), 17, Ui.TEXT, true));
        bar.setId(R.id.bar);
        bar.setBackgroundColor(Ui.BG);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(ctx, 68), 0, Ui.dp(ctx, 20), 0);
        bar.setVisibility(View.GONE);
        root.addView(bar, new FrameLayout.LayoutParams(Ui.FILL, Ui.dp(ctx, 60)));
        sv.setOnScrollChangeListener((v, x, y, ox, oy) -> bar.setVisibility(y > hero.getHeight() - bar.getLayoutParams().height - Ui.dp(ctx, 60) ? View.VISIBLE : View.GONE));
        ImageView back = new ImageView(ctx);
        back.setId(R.id.back);
        back.setImageResource(R.drawable.ic_back);
        back.setScaleType(ImageView.ScaleType.CENTER);
        back.setBackground(Ui.round(ctx, 0x99121214, 22));
        back.setContentDescription("Quay lại");
        back.setOnClickListener(v -> close.run());
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(Ui.dp(ctx, 44), Ui.dp(ctx, 44));
        bp.setMargins(Ui.dp(ctx, 12), Ui.dp(ctx, 8), 0, 0);
        root.addView(back, bp);
        return root;
    }

    View ownToggle(String id) {
        TextView t = Ui.text(ctx, "", 14, Ui.TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(ctx, 16), 0, Ui.dp(ctx, 16), 0);
        Runnable paint = () -> {
            boolean on = owned.contains(id);
            t.setText(on ? "✓ Đã có" : "Tôi có");
            t.setTextColor(on ? Ui.GREEN : Ui.BG);
            t.setBackground(Ui.round(ctx, on ? 0xE6262C29 : Ui.TEXT, 12));
        };
        t.setOnClickListener(v -> {
            if (!owned.remove(id)) owned.add(id);
            paint.run();
            onOwnedChanged.run();
            filter();
        });
        paint.run();
        return t;
    }

    void castTab(JSONObject o, LinearLayout tabs, LinearLayout into, String current) {
        tabs.removeAllViews();
        for (String t : new String[]{"Build", "Đội hình", "Kỹ năng", "Nguyên liệu", "Hồ sơ"})
            tabs.addView(tab(t, t.equals(current), () -> castTab(o, tabs, into, t)));
        into.removeAllViews();
        switch (current) {
            case "Build": buildTab(o, into, 0); break;
            case "Đội hình": teamsTab(o, into); break;
            case "Kỹ năng":
                paragraphs(into, "Thiên phú", o.optJSONArray("sk"));
                paragraphs(into, "Cung mệnh", o.optJSONArray("cs"));
                break;
            case "Nguyên liệu":
                materials(into, "Đột phá lên cấp 90", o.optJSONArray("m"));
                materials(into, "Ba thiên phú lên cấp 10", o.optJSONArray("tm"));
                break;
            default:
                stats(into, "Chỉ số ở cấp 90", o.optString("st"));
                section(into, "Thông tin");
                for (String[] k : new String[][]{{"t", "Danh hiệu"}, {"a", "Thuộc"}, {"b", "Sinh nhật"}, {"k", "Cung mệnh"}, {"v", "Ra mắt ở bản"}})
                    if (!o.optString(k[0]).isEmpty()) pair(into, k[1], o.optString(k[0]));
                prose(into, o.optString("d"), 16);
        }
        if (into.getChildCount() == 0) prose(into, "Chưa có dữ liệu cho mục này.", 8);
    }

    static final String[][] PIECES = {{"sands", "Cát"}, {"goblet", "Ly"}, {"circlet", "Nón"}};
    static final String[][] TALENTS = {{"Burst", "Kỹ Năng Nộ"}, {"Skill", "Kỹ Năng Nguyên Tố"}, {"Normal Attack", "Tấn Công Thường"}};

    /** which: index into the builds; only the Traveler has more than one (one per element). */
    void buildTab(JSONObject o, LinearLayout into, int which) {
        JSONArray bd = o.optJSONArray("bd");
        if (bd == null || bd.length() == 0) return;
        if (bd.length() > 1) {
            HorizontalScrollView sc = new HorizontalScrollView(ctx);
            sc.setHorizontalScrollBarEnabled(false);
            LinearLayout r = new LinearLayout(ctx);
            for (int i = 0; i < bd.length(); i++) {
                int n = i;
                String el = bd.optJSONArray(i).optString(0).replace("Nhà Lữ Hành ", "");
                View c = Ui.choice(ctx, el, i == which, Ui.elementColor(el));
                c.setOnClickListener(v -> { into.removeAllViews(); buildTab(o, into, n); });
                r.addView(c);
            }
            sc.addView(r);
            into.addView(sc);
        }
        JSONObject b = bd.optJSONArray(which).optJSONObject(1);

        section(into, "Thánh di vật");
        JSONArray a = b.optJSONArray("a");
        for (int i = 0; a != null && i < a.length(); i++) artifactOption(into, a.optJSONArray(i), i == 0);

        section(into, "Chỉ số chính");
        LinearLayout ms = new LinearLayout(ctx);
        for (String[] p : PIECES) {
            LinearLayout c = Ui.column(ctx);
            c.addView(Ui.text(ctx, p[1], 13, Ui.MUTED, false));
            JSONArray v = b.optJSONObject("ms") == null ? null : b.optJSONObject("ms").optJSONArray(p[0]);
            TextView t = Ui.text(ctx, v == null ? "" : join(v, "\n"), 14, Ui.TEXT, true);
            t.setPadding(0, Ui.dp(ctx, 2), Ui.dp(ctx, 10), 0);
            c.addView(t);
            ms.addView(c, Ui.weight());
        }
        into.addView(ms, Ui.gap(ctx, 10));
        ranked(into, "Chỉ số phụ, ưu tiên từ trên xuống", b.optJSONArray("ss"));

        section(into, "Vũ khí");
        JSONArray w = b.optJSONArray("w");
        for (int i = 0; w != null && i < w.length(); i++) {
            JSONObject x = find("weapons", w.optString(i));
            if (x == null) prose(into, w.optString(i), 10);
            else into.addView(itemRow(x, "weapons", x.optString("st").replace(" (Lv.90)", "")), Ui.gap(ctx, 12));
        }

        JSONArray tp = b.optJSONArray("tp"), names = new JSONArray();
        for (int i = 0; tp != null && i < tp.length(); i++) {
            String x = tp.optString(i);
            for (String[] k : TALENTS) if (k[0].equals(x)) x = k[1];
            names.put(x);
        }
        ranked(into, "Thiên phú nên nâng trước", names);
        TextView src = Ui.text(ctx, "Theo " + data().optString("buildSource"), 12, Ui.MUTED, false);
        into.addView(src, Ui.gap(ctx, 24));
    }

    /** One set = 4 pieces; several = any two of them, 2 pieces each. The first option also says what the set does. */
    void artifactOption(LinearLayout into, JSONArray opt, boolean best) {
        if (opt.length() == 1) {
            JSONObject x = find("artifacts", opt.optString(0));
            if (x == null) prose(into, opt.optString(0), 12);
            else into.addView(itemRow(x, "artifacts", best ? x.optString("ef4") : "4 món"), Ui.gap(ctx, 12));
            return;
        }
        LinearLayout r = Ui.row(ctx);
        List<String> names = new ArrayList<>();
        int pics = 0;
        for (int i = 0; i < opt.length(); i++) {
            JSONObject x = find("artifacts", opt.optString(i));
            names.add(opt.optString(i));
            if (x == null || ++pics > 2) continue;
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(ctx, 26), Ui.dp(ctx, 26));
            p.rightMargin = Ui.dp(ctx, pics == 2 ? 14 : 4);
            r.addView(Ui.picture(ctx, icons, x.optString("i"), 0, 7), p);
        }
        if (pics == 1) ((LinearLayout.LayoutParams) r.getChildAt(0).getLayoutParams()).rightMargin = Ui.dp(ctx, 44);
        LinearLayout t = Ui.column(ctx);
        t.addView(Ui.text(ctx, "Ghép 2 + 2 món", 15, Ui.TEXT, true));
        t.addView(Ui.text(ctx, String.join(", ", names), 13, Ui.MUTED, false));
        r.addView(t, Ui.weight());
        into.addView(r, Ui.gap(ctx, 12));
    }

    /** Picture, name, note; opens the entry. */
    View itemRow(JSONObject x, String kind, String note) {
        LinearLayout r = Ui.row(ctx);
        r.addView(Ui.picture(ctx, icons, x.optString("i"), 0, 12), new LinearLayout.LayoutParams(Ui.dp(ctx, 56), Ui.dp(ctx, 56)));
        LinearLayout t = Ui.column(ctx);
        t.setPadding(Ui.dp(ctx, 14), 0, 0, 0);
        t.addView(Ui.text(ctx, x.optString("n"), 15, Ui.TEXT, true));
        if (!note.isEmpty()) t.addView(Ui.text(ctx, note, 13, Ui.MUTED, false));
        r.addView(t, Ui.weight());
        r.setOnClickListener(v -> open(x, kind));
        return r;
    }

    void teamsTab(JSONObject o, LinearLayout into) {
        JSONArray tt = o.optJSONArray("tt");
        for (int i = 0; tt != null && i < tt.length(); i++) {
            List<Teams.Slot> slots = new ArrayList<>();
            JSONArray m = tt.optJSONArray(i).optJSONArray(1);
            for (int j = 0; j < m.length(); j++) {
                JSONObject c = m.optString(j).equals("Nhà Lữ Hành") ? character(Teams.TRAVELER_A) : find("characters", m.optString(j));
                if (c != null) slots.add(new Teams.Slot(c.optInt("id"), c.optInt("id")));
            }
            into.addView(faces(slots, true), Ui.gap(ctx, i == 0 ? 8 : 24));
        }
        if (tt != null) prose(into, "Dấu ✓ là nhân vật bạn đã có.", 20);
    }

    /** Four portraits with names. Empty places are dimmed; stand-ins say who they replace. */
    View faces(List<Teams.Slot> slots, boolean tick) {
        List<View> cells = new ArrayList<>();
        for (Teams.Slot s : slots) {
            JSONObject c = character(s.missing() ? s.want : s.id);
            if (c == null) continue;
            LinearLayout col = Ui.column(ctx);
            View p = portrait(c, 14, tick);
            if (s.missing()) p.setAlpha(0.3f);
            col.addView(p);
            boolean traveler = s.want == Teams.TRAVELER_A || s.want == Teams.TRAVELER_B;
            TextView n = Ui.oneLine(Ui.text(ctx, traveler ? "Lữ Hành" : c.optString("n"), 12, s.missing() ? Ui.MUTED : Ui.TEXT, true));
            n.setPadding(0, Ui.dp(ctx, 6), 0, 0);
            col.addView(n);
            if (s.missing()) col.addView(Ui.text(ctx, "Chưa có", 11, Ui.RED, false));
            else if (s.substituted()) col.addView(Ui.oneLine(Ui.text(ctx, "thay " + character(s.want).optString("n"), 11, Ui.MUTED, false)));
            col.setOnClickListener(v -> open(c, "characters"));
            cells.add(col);
        }
        LinearLayout box = Ui.column(ctx);
        Ui.grid(box, cells, 4, 8, 0);
        return box;
    }

    /** Teams tab. note: optional message (profile name, loading, error). */
    void renderTeams(LinearLayout into, Map<Integer, Integer> roster, String note, int noteColor) {
        into.removeAllViews();
        if (!note.isEmpty()) into.addView(Ui.text(ctx, note, 14, noteColor, false), Ui.gap(ctx, 14));
        section(into, "Đội bạn ráp được");
        List<Teams.Team> mine = roster.isEmpty() ? new ArrayList<>() : Teams.suggest(data(), roster, 12);
        if (roster.isEmpty()) prose(into, "Nhập UID để lấy các nhân vật đang trưng bày, hoặc vào từng nhân vật và bấm \"Tôi có\".", 4);
        else if (mine.isEmpty()) prose(into, "Với " + roster.size() + " nhân vật hiện tại thì chưa ráp được đội nào. Đánh dấu thêm nhân vật bạn có nhé.", 4);
        else prose(into, "Chọn từ " + roster.size() + " nhân vật bạn có.", 2);
        for (Teams.Team t : mine) {
            LinearLayout head = Ui.row(ctx);
            head.addView(Ui.text(ctx, "Đội " + (t.slots.get(0).id == Teams.TRAVELER_A || t.slots.get(0).id == Teams.TRAVELER_B ? "Nhà Lữ Hành" : character(t.slots.get(0).id).optString("n")), 15, Ui.TEXT, true), Ui.weight());
            head.addView(Ui.text(ctx, t.missing > 0 ? "Thiếu 1 người" : t.subs > 0 ? "Thay " + t.subs + " người" : "Đủ đội", 13,
                    t.missing > 0 ? Ui.RED : t.subs > 0 ? Ui.MUTED : Ui.GREEN, true));
            into.addView(head, Ui.gap(ctx, 20));
            into.addView(faces(t.slots, false), Ui.gap(ctx, 8));
        }
        section(into, "Mạnh nhất hiện tại");
        prose(into, "Hạng SS, theo " + data().optString("metaSource"), 2);
        for (Teams.Team t : Teams.all(data(), "SS")) into.addView(faces(t.slots, true), Ui.gap(ctx, 18));
        section(into, "Dễ ráp cho người mới");
        for (Teams.Team t : Teams.all(data(), "B")) into.addView(faces(t.slots, true), Ui.gap(ctx, 16));
    }

    /** Weapon or artifact page. */
    void itemContent(JSONObject o, LinearLayout into) {
        if (!o.optString("w").isEmpty()) stats(into, "Chỉ số ở cấp cao nhất", o.optString("st").replaceAll(" \\(Lv\\.\\d+\\)$", ""));
        for (String[] k : new String[][]{{"ef1", "Hiệu ứng 1 món"}, {"ef2", "Hiệu ứng 2 món"}, {"ef4", "Hiệu ứng 4 món"}})
            if (!o.optString(k[0]).isEmpty()) { section(into, k[1]); prose(into, o.optString(k[0]), 6); }
        JSONArray ef = o.optJSONArray("ef");
        if (ef != null) { section(into, ef.optString(0)); prose(into, ef.optString(1), 6); prose(into, "Ở tinh luyện 1", 4); }
        JSONArray who = o.optJSONArray("who");
        if (who != null) {
            section(into, "Hợp nhất với");
            List<View> cells = new ArrayList<>();
            for (int i = 0; i < who.length(); i++) {
                JSONObject c = find("characters", who.optString(i));
                if (c == null) continue;
                LinearLayout col = Ui.column(ctx);
                col.addView(portrait(c, 14, true));
                TextView n = Ui.oneLine(Ui.text(ctx, c.optString("n"), 12, Ui.TEXT, true));
                n.setPadding(0, Ui.dp(ctx, 6), 0, 0);
                col.addView(n);
                col.setOnClickListener(v -> open(c, "characters"));
                cells.add(col);
            }
            Ui.grid(into, cells, 4, 8, 12);
        }
        materials(into, "Nguyên liệu đột phá", o.optJSONArray("m"));
        JSONArray pc = o.optJSONArray("pc");
        if (pc != null) {
            section(into, "Các món");
            for (int i = 0; i < pc.length(); i++) pair(into, pc.optJSONArray(i).optString(0), pc.optJSONArray(i).optString(1));
        }
        prose(into, o.optString("d"), 24);
    }

    // ---- Mảnh dùng chung -------------------------------------------------------------------------------

    void section(LinearLayout into, String title) { into.addView(Ui.heading(ctx, title), Ui.gap(ctx, into.getChildCount() == 0 ? 6 : 32)); }

    void prose(LinearLayout into, CharSequence s, float top) {
        if (s.length() == 0) return;
        TextView t = Ui.text(ctx, s, 14, Ui.MUTED, false);
        t.setLineSpacing(Ui.dp(ctx, 3), 1);
        into.addView(t, Ui.gap(ctx, top));
    }

    void pair(LinearLayout into, String k, String v) {
        LinearLayout r = new LinearLayout(ctx);
        r.addView(Ui.text(ctx, k, 14, Ui.MUTED, false), new LinearLayout.LayoutParams(Ui.dp(ctx, 128), Ui.WRAP));
        r.addView(Ui.text(ctx, v, 14, Ui.TEXT, false), Ui.weight());
        into.addView(r, Ui.gap(ctx, 10));
    }

    void ranked(LinearLayout into, String title, JSONArray v) {
        if (v == null || v.length() == 0) return;
        section(into, title);
        for (int i = 0; i < v.length(); i++) {
            LinearLayout r = new LinearLayout(ctx);
            r.addView(Ui.text(ctx, String.valueOf(i + 1), 14, Ui.MUTED, true), new LinearLayout.LayoutParams(Ui.dp(ctx, 24), Ui.WRAP));
            r.addView(Ui.text(ctx, v.optString(i), 14, Ui.TEXT, false), Ui.weight());
            into.addView(r, Ui.gap(ctx, 6));
        }
    }

    static final Pattern STAT = Pattern.compile("^(.*?)\\s+([\\d.,]+%?)$");

    /** "HP 10875 · Tấn công 225" as big numbers over small names. */
    void stats(LinearLayout into, String title, String st) {
        section(into, title);
        List<View> cells = new ArrayList<>();
        for (String x : st.split(" · ")) {
            Matcher m = STAT.matcher(x);
            LinearLayout c = Ui.column(ctx);
            c.addView(Ui.text(ctx, m.matches() ? m.group(2) : x, 22, Ui.TEXT, true));
            if (m.matches()) c.addView(Ui.text(ctx, m.group(1), 13, Ui.MUTED, false));
            cells.add(c);
        }
        Ui.grid(into, cells, 2, 12, 10);
    }

    void materials(LinearLayout into, String title, JSONArray m) {
        if (m == null || m.length() == 0) return;
        section(into, title);
        List<View> cells = new ArrayList<>();
        for (int i = 0; i < m.length(); i++) {
            String n = m.optJSONArray(i).optString(0);
            LinearLayout c = Ui.column(ctx);
            c.addView(Ui.picture(ctx, icons, data().optJSONObject("matIcon").optString(n), 0, 12));
            TextView q = Ui.text(ctx, String.format(Locale.GERMANY, "%,d", m.optJSONArray(i).optLong(1)), 14, Ui.TEXT, true);
            q.setPadding(0, Ui.dp(ctx, 5), 0, 0);
            c.addView(q);
            TextView t = Ui.text(ctx, n, 11, Ui.MUTED, false);
            t.setMaxLines(2);
            c.addView(t);
            cells.add(c);
        }
        Ui.grid(into, cells, 4, 10, 14);
    }

    void paragraphs(LinearLayout into, String title, JSONArray a) {
        if (a == null || a.length() == 0) return;
        section(into, title);
        for (int i = 0; i < a.length(); i++) {
            into.addView(Ui.text(ctx, a.optJSONArray(i).optString(0), 15, Ui.TEXT, true), Ui.gap(ctx, i == 0 ? 10 : 20));
            prose(into, a.optJSONArray(i).optString(1).trim(), 4);
        }
    }

    static String join(JSONArray a, String sep) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < a.length(); i++) b.append(i > 0 ? sep : "").append(a.optString(i));
        return b.toString();
    }

    // ---- Cẩm nang --------------------------------------------------------------------------------------

    /** guide.html, one element per line: h3 = heading, li / p = text. Characters it names get their portrait. */
    void guide(LinearLayout into, String html) {
        for (String l : html.split("\n")) {
            if (l.startsWith("<h3>")) { section(into, l.replaceAll("<[^>]+>", "")); continue; }
            if (!l.startsWith("<li>") && !l.startsWith("<p>")) continue;
            List<JSONObject> cast = l.startsWith("<li>") ? castIn(l) : new ArrayList<>();
            TextView t = Ui.text(ctx, Html.fromHtml(l.replaceAll("</?(li|p)>", ""), Html.FROM_HTML_MODE_COMPACT), 15, Ui.BODY, false);
            t.setLineSpacing(Ui.dp(ctx, 4), 1);
            LinearLayout r = new LinearLayout(ctx);
            if (!cast.isEmpty()) {
                for (JSONObject c : cast) {
                    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(ctx, 56), Ui.WRAP);
                    p.rightMargin = Ui.dp(ctx, cast.size() == 1 ? 14 : 8);
                    View v = portrait(c, 12, true);
                    v.setOnClickListener(x -> open(c, "characters"));
                    r.addView(v, p);
                }
                into.addView(r, Ui.gap(ctx, 18));
            }
            if (cast.size() == 1) r.addView(t, Ui.weight()); // one face: beside its text
            else into.addView(t, Ui.gap(ctx, cast.isEmpty() ? 14 : 8));
        }
    }

    /** Characters in bold if any, else every character named; in text order, at most 5. */
    List<JSONObject> castIn(String html) {
        StringBuilder bold = new StringBuilder();
        for (Matcher m = Pattern.compile("<b>(.*?)</b>").matcher(html); m.find(); ) bold.append(m.group(1)).append(" | ");
        for (String text : new String[]{bold.toString().replace("Nhà Lữ Hành", "Aether"), html.replace("Nhà Lữ Hành", "Aether")}) {
            Map<Integer, JSONObject> at = new java.util.TreeMap<>();
            JSONArray cs = data().optJSONArray("characters");
            for (int i = 0; i < cs.length(); i++) {
                Matcher m = Pattern.compile("(?<!\\p{L})" + Pattern.quote(cs.optJSONObject(i).optString("n")) + "(?!\\p{L})").matcher(text);
                if (m.find()) at.put(m.start(), cs.optJSONObject(i));
            }
            List<JSONObject> out = new ArrayList<>(at.values());
            if (!out.isEmpty()) return out.subList(0, Math.min(5, out.size()));
        }
        return new ArrayList<>();
    }
}
