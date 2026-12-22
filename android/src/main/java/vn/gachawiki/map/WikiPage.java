package vn.gachawiki.map;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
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
import android.widget.Toast;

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
    Runnable onOwnedChanged = () -> { }, onLogout = () -> { };
    JSONObject daily; // HoYoLAB's daily notes, when signed in
    long dailyAt;
    private JSONObject profile; // Enka.Network's answer for the player's UID
    private final Map<Integer, JSONObject> mine = new HashMap<>(); // showcased characters: id -> build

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

    void open(JSONObject o, String kind) { open(o, kind, ""); }

    void open(JSONObject o, String kind, String tab) {
        Dialog d = new Dialog(ctx, R.style.DetailTheme);
        View v = detailView(o, kind, tab, d::dismiss);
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
        if (!o.optString("w").isEmpty()) Ui.append(sub, "   " + o.optString("w"), Ui.BODY);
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
        List<String> all = new ArrayList<>(Arrays.asList("Build", "Đội hình", "Kỹ năng", "Nguyên liệu", "Hồ sơ"));
        if (mine.containsKey(o.optInt("id"))) all.add(0, MINE);
        for (String t : all)
            tabs.addView(tab(t, t.equals(current), () -> castTab(o, tabs, into, t)));
        into.removeAllViews();
        switch (current) {
            case MINE: mineTab(o, mine.get(o.optInt("id")), into); break;
            case "Build": buildTab(o, into, 0); break;
            case "Đội hình": teamsTab(o, into); break;
            case "Kỹ năng":
                paragraphs(into, "Thiên phú", o.optJSONArray("sk"));
                paragraphs(into, "Cung mệnh", o.optJSONArray("cs"));
                break;
            case "Nguyên liệu":
                materials(into, "Lên cấp 90", o.optJSONArray("m"));
                materials(into, "Thiên phú 10/10/10", o.optJSONArray("tm"));
                break;
            default:
                stats(into, "Cấp 90", o.optString("st"));
                section(into, "Hồ sơ");
                for (String[] k : new String[][]{{"rg", "Vùng"}, {"a", "Thuộc"}, {"b", "Sinh nhật"}, {"v", "Ra mắt"}})
                    if (!o.optString(k[0]).isEmpty()) pair(into, k[1], o.optString(k[0]));
        }
        if (into.getChildCount() == 0) prose(into, "Chưa có dữ liệu cho mục này.", 8);
    }

    static final String[][] PIECES = {{"sands", "Cát"}, {"goblet", "Ly"}, {"circlet", "Nón"}};
    static final String[][] TALENTS = {{"Burst", "Nộ"}, {"Skill", "Kỹ năng"}, {"Normal Attack", "Đánh thường"}};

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
        List<View> sets = new ArrayList<>();
        JSONArray a = b.optJSONArray("a");
        for (int i = 0; a != null && i < Math.min(4, a.length()); i++) sets.add(setCell(a.optJSONArray(i)));
        Ui.grid(into, sets, 4, 8, 12);

        section(into, "Vũ khí");
        List<View> arms = new ArrayList<>();
        JSONArray w = b.optJSONArray("w");
        for (int i = 0; w != null && i < Math.min(4, w.length()); i++) {
            JSONObject x = find("weapons", w.optString(i));
            if (x != null) arms.add(itemCell(x, x.optString("n"), () -> open(x, "weapons")));
        }
        Ui.grid(into, arms, 4, 8, 12);

        section(into, "Chỉ số chính");
        LinearLayout ms = new LinearLayout(ctx);
        for (String[] p : PIECES) {
            LinearLayout c = Ui.column(ctx);
            c.addView(Ui.text(ctx, p[1], 13, Ui.MUTED, false));
            JSONArray v = b.optJSONObject("ms") == null ? null : b.optJSONObject("ms").optJSONArray(p[0]);
            TextView t = Ui.text(ctx, v == null ? "" : shortStat(join(v, "\n")), 14, Ui.TEXT, true);
            t.setPadding(0, Ui.dp(ctx, 2), Ui.dp(ctx, 10), 0);
            c.addView(t);
            ms.addView(c, Ui.weight());
        }
        into.addView(ms, Ui.gap(ctx, 10));
        JSONArray ss = b.optJSONArray("ss");
        if (ss != null) { section(into, "Chỉ số phụ"); prose(into, shortStat(join(ss, "  ›  ")), 6); }

        JSONArray tp = b.optJSONArray("tp"), names = new JSONArray();
        for (int i = 0; tp != null && i < tp.length(); i++) {
            String x = tp.optString(i);
            for (String[] k : TALENTS) if (k[0].equals(x)) x = k[1];
            names.put(x);
        }
        if (names.length() > 0) { section(into, "Nâng thiên phú"); prose(into, join(names, "  ›  "), 6); }
    }

    /** Stat names as players say them. */
    static String shortStat(String s) {
        return s.replace("Hiệu Quả Nạp Nguyên Tố", "Nạp").replace("Tinh Thông Nguyên Tố", "Tinh thông").replace("Tỷ Lệ Bạo Kích", "Tỷ lệ bạo")
                .replace("ST Bạo Kích", "ST bạo").replace("Tăng ST Nguyên Tố", "ST").replace("Tấn Công%", "Tấn công %");
    }

    /** One set = 4 pieces; several = any two of them, 2 pieces each, listed on tap. */
    View setCell(JSONArray opt) {
        JSONObject first = null;
        for (int i = 0; i < opt.length() && first == null; i++) first = find("artifacts", opt.optString(i));
        JSONObject x = first;
        if (opt.length() == 1 && x != null) return itemCell(x, x.optString("n"), () -> open(x, "artifacts"));
        return itemCell(x == null ? new JSONObject() : x, "Ghép 2 + 2", () -> new AlertDialog.Builder(ctx)
                .setTitle("Chọn 2 bộ").setItems(join(opt, "\n").split("\n"), null).setPositiveButton("Đóng", null).show());
    }

    View itemCell(JSONObject x, String name, Runnable click) {
        LinearLayout c = Ui.column(ctx);
        c.addView(Ui.picture(ctx, icons, x.optString("i"), 0, 12));
        TextView n = Ui.text(ctx, name, 11, Ui.BODY, false);
        n.setMaxLines(2);
        n.setPadding(0, Ui.dp(ctx, 5), 0, 0);
        c.addView(n);
        c.setOnClickListener(v -> click.run());
        return c;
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
        if (daily != null) dailyCard(into);
        if (profile != null) profileCard(into);
        else if (roster.isEmpty()) prose(into, "Nhập UID hoặc đăng nhập để xem đội của bạn", 4);
        String title = "";
        for (Teams.Team t : Teams.suggest(data(), roster, 12)) {
            String s = t.missing > 0 ? "Thiếu 1 người" : t.subs > 0 ? "Thay người" : "Đủ đội";
            if (!s.equals(title)) section(into, title = s); // suggest() is already ordered this way
            into.addView(faces(t.slots, false), Ui.gap(ctx, 14));
        }
        section(into, "Mạnh nhất bản này");
        for (Teams.Team t : Teams.all(data(), "SS")) into.addView(faces(t.slots, true), Ui.gap(ctx, 14));
        section(into, "Toàn 4★");
        for (Teams.Team t : Teams.all(data(), "B")) into.addView(faces(t.slots, true), Ui.gap(ctx, 14));
    }

    // ---- Tài khoản (Enka.Network) ----------------------------------------------------------------------

    static final String MINE = "Của tôi";

    void setProfile(JSONObject p) {
        profile = p;
        mine.clear();
        JSONArray a = p.optJSONArray("avatarInfoList"); // missing when the player hides character details
        for (int i = 0; a != null && i < a.length(); i++) mine.put(a.optJSONObject(i).optInt("avatarId"), a.optJSONObject(i));
    }

    void dailyCard(LinearLayout into) {
        section(into, "Hôm nay");
        long left = Long.parseLong(daily.optString("resin_recovery_time", "0")) - (System.currentTimeMillis() - dailyAt) / 1000;
        int back = 0;
        JSONArray ex = daily.optJSONArray("expeditions");
        for (int i = 0; ex != null && i < ex.length(); i++) if ("Finished".equals(ex.optJSONObject(i).optString("status"))) back++;
        List<View> facts = new ArrayList<>();
        facts.add(fact(daily.optString("current_resin"), "Nhựa / " + daily.optString("max_resin")));
        facts.add(fact(daily.optString("finished_task_num") + "/" + daily.optString("total_task_num"), "Ủy thác"));
        facts.add(fact(back + "/" + (ex == null ? 0 : ex.length()), "Thám hiểm về"));
        facts.add(fact(daily.optString("current_home_coin"), "Tiền Động Tiên"));
        Ui.grid(into, facts, 4, 8, 10);
        prose(into, left <= 0 ? "Nhựa đã đầy" : "Nhựa đầy sau " + left / 3600 + " giờ " + left % 3600 / 60 + " phút", 10);
        TextView out = Ui.text(ctx, "Đăng xuất HoYoLAB", 14, Ui.MUTED, true);
        out.setGravity(Gravity.CENTER_VERTICAL);
        out.setMinHeight(Ui.dp(ctx, 44));
        out.setOnClickListener(v -> onLogout.run());
        into.addView(out);
    }

    void profileCard(LinearLayout into) {
        JSONObject p = profile.optJSONObject("playerInfo");
        section(into, p.optString("nickname"));
        List<View> facts = new ArrayList<>();
        String abyss = p.has("towerFloorIndex") ? p.optInt("towerFloorIndex") + "-" + p.optInt("towerLevelIndex") : "–";
        for (String[] f : new String[][]{{p.optString("level"), "Hạng"}, {p.optString("worldLevel", "0"), "Thế giới"}, {abyss, "La Hoàn"}, {p.optString("finishAchievementNum", "0"), "Thành tựu"}})
            facts.add(fact(f[0], f[1]));
        Ui.grid(into, facts, 4, 8, 10);
        List<View> cells = new ArrayList<>();
        JSONArray show = p.optJSONArray("showAvatarInfoList");
        for (int i = 0; show != null && i < show.length(); i++) {
            int id = show.optJSONObject(i).optInt("avatarId");
            JSONObject c = character(id), m = mine.get(id);
            if (c == null) continue;
            LinearLayout col = Ui.column(ctx);
            col.addView(portrait(c, 14, false));
            col.addView(Ui.text(ctx, "Lv" + show.optJSONObject(i).optInt("level") + (m == null ? "" : "  C" + constellation(m)), 12, Ui.BODY, true), Ui.gap(ctx, 6));
            col.setContentDescription(c.optString("n"));
            col.setOnClickListener(v -> open(c, "characters", m == null ? "" : MINE));
            cells.add(col);
        }
        Ui.grid(into, cells, 4, 8, 14);
        if (mine.isEmpty()) prose(into, "Trong game, bật \"Hiển thị chi tiết nhân vật\" ở hồ sơ để xem vũ khí và di vật.", 12);
    }

    static int constellation(JSONObject m) { JSONArray t = m.optJSONArray("talentIdList"); return t == null ? 0 : t.length(); }

    View fact(String value, String name) {
        LinearLayout c = Ui.column(ctx);
        c.addView(Ui.text(ctx, value, 20, Ui.TEXT, true));
        c.addView(Ui.text(ctx, name, 12, Ui.MUTED, false));
        return c;
    }

    static final Map<String, String> PROPS = new HashMap<>();
    static {
        String[] p = {"HP", "HP", "HP_PERCENT", "HP %", "ATTACK", "Tấn công", "ATTACK_PERCENT", "Tấn công %", "DEFENSE", "Phòng ngự", "DEFENSE_PERCENT", "Phòng ngự %",
                "CRITICAL", "Tỷ lệ bạo", "CRITICAL_HURT", "ST bạo", "CHARGE_EFFICIENCY", "Nạp", "ELEMENT_MASTERY", "Tinh thông", "HEAL_ADD", "Trị liệu",
                "PHYSICAL_ADD_HURT", "ST vật lý", "FIRE_ADD_HURT", "ST Hỏa", "WATER_ADD_HURT", "ST Thủy", "ELEC_ADD_HURT", "ST Lôi", "ICE_ADD_HURT", "ST Băng",
                "WIND_ADD_HURT", "ST Phong", "ROCK_ADD_HURT", "ST Nham", "GRASS_ADD_HURT", "ST Thảo"};
        for (int i = 0; i < p.length; i += 2) PROPS.put("FIGHT_PROP_" + p[i], p[i + 1]);
    }

    static String prop(String id, double v) {
        String n = PROPS.containsKey(id) ? PROPS.get(id) : id;
        boolean flat = id.endsWith("_HP") || id.endsWith("_ATTACK") || id.endsWith("_DEFENSE") || id.endsWith("_MASTERY");
        return n.replace(" %", "") + " " + (flat ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.1f%%", v));
    }

    /** What this character wears in the player's account, next to what the build guide asks for. */
    void mineTab(JSONObject o, JSONObject m, LinearLayout into) {
        JSONObject f = m.optJSONObject("fightPropMap");
        List<View> facts = new ArrayList<>();
        Object[][] keys = {{"2000", "HP", 0}, {"2001", "Tấn công", 0}, {"2002", "Phòng ngự", 0}, {"28", "Tinh thông", 0}, {"20", "Tỷ lệ bạo", 1}, {"22", "ST bạo", 1}, {"23", "Nạp", 1}};
        for (Object[] k : keys) {
            double v = f == null ? 0 : f.optDouble((String) k[0], 0);
            facts.add(fact(k[2].equals(1) ? String.format(Locale.ROOT, "%.1f%%", v * 100) : String.valueOf(Math.round(v)), (String) k[1]));
        }
        facts.add(fact("C" + constellation(m), "Cung mệnh"));
        Ui.grid(into, facts, 4, 8, 12);

        Map<String, Integer> sets = new java.util.LinkedHashMap<>();
        LinearLayout relics = Ui.column(ctx);
        JSONArray eq = m.optJSONArray("equipList");
        for (int i = 0; eq != null && i < eq.length(); i++) {
            JSONObject flat = eq.optJSONObject(i).optJSONObject("flat"), arm = eq.optJSONObject(i).optJSONObject("weapon");
            String icon = "https://enka.network/ui/" + flat.optString("icon") + ".png";
            if (arm != null) {
                JSONObject w = byIcon("weapons", icon), affix = arm.optJSONObject("affixMap");
                int refine = affix == null || affix.length() == 0 ? 1 : affix.optInt(affix.keys().next()) + 1;
                section(into, "Vũ khí");
                View r = itemRow(icon, w == null ? "" : w.optString("n"), "Lv" + arm.optInt("level") + "  R" + refine);
                if (w != null) r.setOnClickListener(v -> open(w, "weapons"));
                into.addView(r, Ui.gap(ctx, 12));
                continue;
            }
            JSONObject set = byIcon("artifacts", "https://enka.network/ui/UI_RelicIcon_" + flat.optString("setId") + "_4.png");
            if (set != null) sets.merge(set.optString("n"), 1, Integer::sum);
            JSONObject main = flat.optJSONObject("reliquaryMainstat");
            StringBuilder subs = new StringBuilder();
            JSONArray ss = flat.optJSONArray("reliquarySubstats");
            for (int j = 0; ss != null && j < ss.length(); j++)
                subs.append(j > 0 ? ",  " : "").append(prop(ss.optJSONObject(j).optString("appendPropId"), ss.optJSONObject(j).optDouble("statValue")));
            relics.addView(itemRow(icon, main == null ? "" : prop(main.optString("mainPropId"), main.optDouble("statValue")), subs.toString()), Ui.gap(ctx, 12));
        }
        if (relics.getChildCount() == 0) return;
        section(into, "Thánh di vật");
        List<String> worn = new ArrayList<>();
        for (Map.Entry<String, Integer> s : sets.entrySet()) if (s.getValue() >= 2) worn.add((s.getValue() >= 4 ? "4 " : "2 ") + s.getKey());
        JSONArray bd = o.optJSONArray("bd"), best = bd == null || bd.length() != 1 ? null : bd.optJSONArray(0).optJSONObject(1).optJSONArray("a");
        String want = best == null || best.length() == 0 || best.optJSONArray(0).length() != 1 ? "" : best.optJSONArray(0).optString(0);
        boolean right = worn.contains("4 " + want);
        SpannableStringBuilder line = new SpannableStringBuilder(worn.isEmpty() ? "Chưa đủ bộ nào" : String.join(" + ", worn));
        if (right) Ui.append(line, "  ✓ bộ tốt nhất", Ui.GREEN); else if (!want.isEmpty()) line.append("\nNên dùng: 4 ").append(want);
        prose(into, line, 4);
        into.addView(relics);
    }

    JSONObject byIcon(String kind, String icon) {
        JSONArray a = data().optJSONArray(kind);
        for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i).optString("i").equals(icon)) return a.optJSONObject(i);
        return null;
    }

    View itemRow(String icon, String title, String note) {
        LinearLayout r = Ui.row(ctx);
        r.addView(Ui.picture(ctx, icons, icon, 0, 12), new LinearLayout.LayoutParams(Ui.dp(ctx, 52), Ui.dp(ctx, 52)));
        LinearLayout t = Ui.column(ctx);
        t.setPadding(Ui.dp(ctx, 14), 0, 0, 0);
        t.addView(Ui.text(ctx, title, 15, Ui.TEXT, true));
        t.addView(Ui.text(ctx, note, 13, Ui.MUTED, false));
        r.addView(t, Ui.weight());
        return r;
    }

    /** Weapon or artifact page. */
    void itemContent(JSONObject o, LinearLayout into) {
        if (!o.optString("w").isEmpty()) stats(into, "Cấp tối đa", o.optString("st").replaceAll(" \\(Lv\\.\\d+\\)$", ""));
        for (String[] k : new String[][]{{"ef1", "1 món"}, {"ef2", "2 món"}, {"ef4", "4 món"}})
            if (!o.optString(k[0]).isEmpty()) { section(into, k[1]); prose(into, o.optString(k[0]), 6); }
        JSONArray ef = o.optJSONArray("ef");
        if (ef != null) { section(into, ef.optString(0)); prose(into, ef.optString(1), 6); }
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
        materials(into, "Nguyên liệu", o.optJSONArray("m"));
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
            long q = m.optJSONArray(i).optLong(1);
            c.addView(Ui.text(ctx, q >= 1000000 ? String.format(Locale.GERMANY, "%.1fM", q / 1e6) : q >= 10000 ? q / 1000 + "K" : String.valueOf(q), 14, Ui.TEXT, true), Ui.gap(ctx, 4));
            c.setContentDescription(n);
            c.setOnClickListener(v -> Toast.makeText(ctx, n, Toast.LENGTH_SHORT).show());
            cells.add(c);
        }
        Ui.grid(into, cells, 5, 8, 12);
    }

    void paragraphs(LinearLayout into, String title, JSONArray a) {
        if (a == null || a.length() == 0) return;
        section(into, title);
        for (int i = 0; i < a.length(); i++) { // names only; tap one to read it
            TextView n = Ui.text(ctx, a.optJSONArray(i).optString(0), 15, Ui.TEXT, false);
            n.setGravity(Gravity.CENTER_VERTICAL);
            n.setMinHeight(Ui.dp(ctx, 48));
            n.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_expand, 0);
            into.addView(n);
            TextView d = Ui.text(ctx, a.optJSONArray(i).optString(1).trim(), 14, Ui.MUTED, false);
            d.setLineSpacing(Ui.dp(ctx, 3), 1);
            d.setPadding(0, 0, 0, Ui.dp(ctx, 12));
            d.setVisibility(View.GONE);
            into.addView(d);
            n.setOnClickListener(v -> d.setVisibility(d.getVisibility() == View.GONE ? View.VISIBLE : View.GONE));
        }
    }

    static String join(JSONArray a, String sep) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < a.length(); i++) b.append(i > 0 ? sep : "").append(a.optString(i));
        return b.toString();
    }

    // ---- Cẩm nang --------------------------------------------------------------------------------------

    /** guide.txt, one item per line: "# heading", "@ character | role", "= number | meaning", "- line". */
    void guide(LinearLayout into, String text) {
        List<View> cells = new ArrayList<>();
        int columns = 4;
        for (String l : (text.trim() + "\n#").split("\n")) { // the extra "#" flushes the last grid
            String[] p = l.substring(1).trim().split(" \\| ");
            if (l.startsWith("#")) {
                Ui.grid(into, cells, columns, columns == 4 ? 8 : 12, 14);
                cells.clear();
                if (!p[0].isEmpty()) section(into, p[0]);
            } else if (l.startsWith("-")) {
                into.addView(Ui.text(ctx, p[0], 15, Ui.BODY, false), Ui.gap(ctx, 10));
            } else {
                boolean face = l.startsWith("@");
                columns = face ? 4 : 2;
                LinearLayout c = Ui.column(ctx);
                if (face) {
                    JSONObject o = find("characters", p[0]);
                    c.addView(portrait(o, 14, true));
                    c.setContentDescription(p[0]);
                    c.setOnClickListener(v -> open(o, "characters"));
                    c.addView(Ui.text(ctx, p[1], 12, Ui.BODY, false), Ui.gap(ctx, 6));
                } else {
                    c.addView(Ui.text(ctx, p[0], 30, Ui.TEXT, true));
                    c.addView(Ui.text(ctx, p[1], 13, Ui.MUTED, false));
                }
                cells.add(c);
            }
        }
        prose(into, "Dữ liệu: HoYoLAB, genshin-db, genshin-builds.com, Enka.Network", 36);
    }
}
