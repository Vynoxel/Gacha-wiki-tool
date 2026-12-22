package vn.gachawiki.map;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.text.Editable;
import android.text.Html;
import android.text.InputFilter;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {
    static final String[] TAB_TITLES = {"Bản đồ", "Nhân vật", "Vũ khí", "Thánh di vật", "Đội hình", "Cẩm nang"};
    static final String[] TAB_LABELS = {"Bản đồ", "Nhân vật", "Vũ khí", "Di vật", "Đội hình", "Cẩm nang"};
    static final int[] TAB_ICONS = {R.drawable.ic_map, R.drawable.ic_person, R.drawable.ic_sword, R.drawable.ic_flower, R.drawable.ic_team, R.drawable.ic_book};
    static final String[] KINDS = {null, "characters", "weapons", "artifacts", null, null};

    MapData data;
    MapView map;
    TextView status, appTitle, pageTitle;
    SharedPreferences prefs;
    final Set<String> done = new HashSet<>(); // collected point ids
    final Set<String> expanded = new HashSet<>(); // group names opened in the list
    final List<Object> rows = new ArrayList<>(); // Group or Label, as shown in the list
    String query = "";
    int mapIndex = 0, loadSeq = 0; // loadSeq drops results of a map the user already switched away from
    final Adapter adapter = new Adapter();
    WikiPage wiki;
    LinearLayout teamsList;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);
        View root = findViewById(R.id.root);
        root.setOnApplyWindowInsetsListener((v, in) -> { // Android 15 draws edge-to-edge: keep clear of system bars
            v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(), in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in.consumeSystemWindowInsets();
        });

        Net.assets = getAssets();
        prefs = getSharedPreferences("map", MODE_PRIVATE);
        done.addAll(prefs.getStringSet("done", new HashSet<>()));
        appTitle = findViewById(R.id.appTitle);
        pageTitle = findViewById(R.id.pageTitle);
        appTitle.setText(appName().toUpperCase());
        findViewById(R.id.settings).setOnClickListener(v -> settings());

        map = findViewById(R.id.map);
        map.tiles = new Net.Images((int) (Runtime.getRuntime().maxMemory() / 1024 / 4), 0);
        map.icons = new Net.Images(8 * 1024, Ui.dp(this, 28));
        map.done = done;
        map.onTap = this::showPoint;

        status = findViewById(R.id.status);
        status.setOnClickListener(v -> { if (data == null) load(); }); // tap to retry after an error
        ListView list = findViewById(R.id.list);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> onRowClick(rows.get(pos)));

        View panel = findViewById(R.id.panel);
        findViewById(R.id.toggle).setOnClickListener(v -> panel.setVisibility(panel.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        Switch hide = findViewById(R.id.hideDone);
        hide.setOnCheckedChangeListener((b, on) -> { map.hideDone = on; map.invalidate(); });
        ((EditText) findViewById(R.id.search)).addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) { query = fold(s.toString().trim()); rebuildRows(); }
        });
        Spinner picker = findViewById(R.id.mapPicker);
        picker.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, MapData.MAP_NAMES) {
            @Override public View getView(int pos, View v, ViewGroup parent) { return style(super.getView(pos, v, parent)); }
            @Override public View getDropDownView(int pos, View v, ViewGroup parent) { return style(super.getDropDownView(pos, v, parent)); }
            View style(View v) {
                TextView t = (TextView) v;
                t.setTextColor(Ui.TEXT);
                t.setTypeface(Ui.MEDIUM);
                return t;
            }
        });
        picker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { if (pos != mapIndex || data == null) { mapIndex = pos; load(); } }
            public void onNothingSelected(AdapterView<?> p) { }
        });

        wiki = new WikiPage(this, findViewById(R.id.wikiSearch), findViewById(R.id.wikiInfo), findViewById(R.id.wikiChips), findViewById(R.id.wikiList),
                new Net.Images(16 * 1024, Ui.dp(this, 56))); // ~150 list icons at 56dp
        wiki.owned.addAll(prefs.getStringSet("owned", new HashSet<>()));
        wiki.onOwnedChanged = this::saveOwned;
        teamsList = findViewById(R.id.teamsList);
        TextView mineGo = findViewById(R.id.mineGo);
        mineGo.setOnClickListener(v -> showBlocks(ownedBlocks(wiki.data(), ownedLevels(), null)));
        mineGo.setText("Gợi ý theo nhân vật tôi có (" + wiki.owned.size() + ")");
        EditText uid = findViewById(R.id.uid);
        uid.setText(prefs.getString("uid", ""));
        findViewById(R.id.uidGo).setOnClickListener(v -> analyzeUid(uid.getText().toString().trim()));
        ((TextView) findViewById(R.id.guideText)).setText(Html.fromHtml(WikiPage.asset(this, "guide.html"), Html.FROM_HTML_MODE_COMPACT));
        buildNav(findViewById(R.id.nav));
    }

    void saveOwned() {
        prefs.edit().putStringSet("owned", new HashSet<>(wiki.owned)).apply(); // must store a copy
        ((TextView) findViewById(R.id.mineGo)).setText("Gợi ý theo nhân vật tôi có (" + wiki.owned.size() + ")");
    }

    /** Marked characters, with the levels Enka last reported (0 = unknown). */
    Map<Integer, Integer> ownedLevels() {
        Map<Integer, Integer> m = new java.util.HashMap<>();
        for (String id : wiki.owned) m.put(Integer.parseInt(id), prefs.getInt("lv" + id, 0));
        return m;
    }

    /** Suggestion cards for an owned roster. header: optional card shown first (the Enka profile). */
    static List<Object[]> ownedBlocks(JSONObject w, Map<Integer, Integer> owned, Object[] header) {
        List<Object[]> out = new ArrayList<>();
        if (header != null) out.add(header);
        if (owned.isEmpty()) {
            out.add(new Object[]{"", 0, "Chưa đánh dấu nhân vật nào", Ui.append(new SpannableStringBuilder(),
                    "Mở tab Nhân vật, chọn nhân vật bạn có và bấm \"Tôi có\". Hoặc nhập UID để tự đánh dấu các nhân vật đang trưng bày.", Ui.MUTED)});
        } else {
            List<String> sug = Teams.suggest(w, owned, 15);
            if (sug.isEmpty()) out.add(new Object[]{"", 0, "Chưa ráp được đội nào",
                    Ui.append(new SpannableStringBuilder(), "Mỗi đội cần có nhân vật chủ lực (người đầu tiên) và thiếu tối đa 2 người. Đánh dấu thêm nhân vật để có gợi ý.", Ui.MUTED)});
            else out.add(new Object[]{"", 0, "Đội gợi ý cho " + owned.size() + " nhân vật", Ui.append(new SpannableStringBuilder(),
                    "Xếp theo: đủ người trước, rồi đội meta (SS) trước đội gợi ý theo nhân vật (A).", Ui.MUTED)});
            for (String s : sug) out.add(suggestionBlock(s));
        }
        out.addAll(metaBlocks(w));
        return out;
    }

    String appName() { return prefs.getString("title", getString(R.string.app_name)); }

    /** In-app name. The home-screen label is fixed per install by Android, so it is set at build time (appName in gradle.properties). */
    void settings() {
        EditText name = new EditText(this);
        name.setText(appName());
        name.setSingleLine(true);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(30)});
        name.setTextColor(Ui.TEXT);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 22), Ui.dp(this, 4), Ui.dp(this, 22), 0);
        box.addView(Ui.label(this, "Tên app"));
        box.addView(name);
        TextView note = Ui.text(this, "Tên này hiện ở đầu app. Tên dưới biểu tượng trên màn hình chính do Android cố định lúc cài, "
                + "đổi bằng cách build lại với appName trong gradle.properties.", 12, Ui.MUTED, false);
        note.setPadding(0, Ui.dp(this, 8), 0, 0);
        box.addView(note);
        new AlertDialog.Builder(this)
                .setTitle("Cài đặt")
                .setView(box)
                .setPositiveButton("Lưu", (d, w) -> {
                    String n = name.getText().toString().trim();
                    if (n.isEmpty()) prefs.edit().remove("title").apply(); else prefs.edit().putString("title", n).apply();
                    appTitle.setText(appName().toUpperCase());
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    void buildNav(LinearLayout nav) {
        View[] pages = {findViewById(R.id.pageMap), findViewById(R.id.pageWiki), findViewById(R.id.pageWiki), findViewById(R.id.pageWiki),
                findViewById(R.id.pageTeams), findViewById(R.id.pageGuide)};
        List<LinearLayout> items = new ArrayList<>();
        for (int i = 0; i < TAB_LABELS.length; i++) {
            int tab = i;
            LinearLayout item = navItem(this, TAB_ICONS[i], TAB_LABELS[i]);
            item.setOnClickListener(v -> {
                for (View pg : pages) pg.setVisibility(View.GONE);
                pages[tab].setVisibility(View.VISIBLE);
                for (int j = 0; j < items.size(); j++) selectNav(items.get(j), j == tab);
                pageTitle.setText(TAB_TITLES[tab]);
                if (KINDS[tab] != null) wiki.show(KINDS[tab]);
                if (tab == 4 && teamsList.getChildCount() == 0) showBlocks(wiki.owned.isEmpty() ? metaBlocks(wiki.data()) : ownedBlocks(wiki.data(), ownedLevels(), null));
            });
            items.add(item);
            nav.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        }
        items.get(0).performClick();
    }

    static LinearLayout navItem(Context c, int icon, String label) {
        LinearLayout item = new LinearLayout(c);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setContentDescription(label);
        item.setBackground(c.getDrawable(android.R.drawable.list_selector_background));
        ImageView img = new ImageView(c);
        img.setImageResource(icon);
        img.setPadding(Ui.dp(c, 16), Ui.dp(c, 4), Ui.dp(c, 16), Ui.dp(c, 4));
        item.addView(img, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(c, 32)));
        TextView t = Ui.text(c, label, 11, Ui.MUTED, true);
        t.setPadding(0, Ui.dp(c, 3), 0, 0);
        item.addView(t);
        selectNav(item, false);
        return item;
    }

    static void selectNav(LinearLayout item, boolean on) {
        Context c = item.getContext();
        ImageView img = (ImageView) item.getChildAt(0);
        img.setColorFilter(on ? Ui.GOLD : Ui.MUTED);
        img.setBackground(on ? Ui.round(c, 0x33E8C27A, 16, 0) : null); // pill behind the active icon
        ((TextView) item.getChildAt(1)).setTextColor(on ? Ui.GOLD : Ui.MUTED);
    }

    // ---- Đội hình -------------------------------------------------------------------------------------

    /** {badge, badgeColor, title, body} cards. badge may be "". */
    void showBlocks(List<Object[]> blocks) {
        teamsList.removeAllViews();
        for (Object[] b : blocks) teamsList.addView(teamCard(this, (String) b[0], (Integer) b[1], (CharSequence) b[2], (CharSequence) b[3]), Ui.gap(this, 12));
    }

    static View teamCard(Context c, String badge, int badgeColor, CharSequence title, CharSequence body) {
        LinearLayout card = Ui.card(c);
        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        if (!badge.isEmpty()) {
            TextView b = Ui.text(c, badge, 11, Ui.BG, true);
            b.setLetterSpacing(0.05f);
            b.setBackground(Ui.round(c, badgeColor, 8, 0));
            b.setPadding(Ui.dp(c, 8), Ui.dp(c, 3), Ui.dp(c, 8), Ui.dp(c, 3));
            head.addView(b);
        }
        TextView t = Ui.text(c, title, 16, Ui.TEXT, true);
        t.setPadding(badge.isEmpty() ? 0 : Ui.dp(c, 10), 0, 0, 0);
        head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        card.addView(head);
        if (body.length() > 0) {
            TextView v = Ui.text(c, body, 14, 0xFFC9CFDC, false);
            v.setLineSpacing(Ui.dp(c, 3), 1);
            v.setPadding(0, Ui.dp(c, 8), 0, 0);
            card.addView(v);
        }
        return card;
    }

    static int tierColor(String tier) { return "SS".equals(tier) ? Ui.GOLD : "S".equals(tier) ? 0xFFB394F0 : 0xFF8C96A8; }

    static List<Object[]> metaBlocks(JSONObject w) {
        List<Object[]> out = new ArrayList<>();
        out.add(new Object[]{"", 0, "Đội hình meta", Ui.append(new SpannableStringBuilder(), "Nguồn: " + w.optString("metaSource")
                + "\nNhập UID ở trên để xem bạn ráp được đội nào.", Ui.MUTED)});
        JSONArray teams = w.optJSONArray("teams");
        for (int i = 0; i < teams.length(); i++) {
            JSONObject t = teams.optJSONObject(i);
            JSONArray m = t.optJSONArray("m");
            StringBuilder b = new StringBuilder();
            for (int j = 0; j < m.length(); j++) b.append(j > 0 ? "  ·  " : "").append(m.optJSONObject(j).optString("n"));
            out.add(new Object[]{t.optString("tier"), tierColor(t.optString("tier")), t.optString("name"), b.toString()});
        }
        return out;
    }

    /** Teams.suggest() text -> card: status badge from its first symbol, body lines coloured by kind. */
    static Object[] suggestionBlock(String s) {
        String[] lines = s.split("\n");
        String head = lines[0];
        String badge = head.startsWith("✅") ? "ĐỦ ĐỘI" : head.startsWith("🟡") ? "THAY NGƯỜI" : "THIẾU 1";
        int color = head.startsWith("✅") ? Ui.GREEN : head.startsWith("🟡") ? Ui.GOLD : Ui.RED;
        SpannableStringBuilder body = new SpannableStringBuilder();
        for (int i = 1; i < lines.length; i++) {
            String l = lines[i].trim();
            if (i > 1) body.append("\n");
            Ui.append(body, l, l.startsWith("↻") ? Ui.GOLD : l.startsWith("✗") ? Ui.RED : 0xFFC9CFDC);
        }
        return new Object[]{badge, color, head.substring(head.indexOf(' ') + 1), body};
    }

    void analyzeUid(String uid) {
        if (!uid.matches("[0-9]{9,10}")) {
            List<Object[]> b = metaBlocks(wiki.data());
            b.add(0, new Object[]{"LỖI", Ui.RED, "UID phải gồm 9–10 chữ số", ""});
            showBlocks(b);
            return;
        }
        prefs.edit().putString("uid", uid).apply();
        List<Object[]> loading = new ArrayList<>();
        loading.add(new Object[]{"", 0, "Đang đọc hồ sơ UID " + uid + "…", Ui.append(new SpannableStringBuilder(), "qua Enka.Network", Ui.MUTED)});
        showBlocks(loading);
        Net.POOL.execute(() -> {
            List<Object[]> out = new ArrayList<>();
            try {
                JSONObject body = new JSONObject(Net.text("https://enka.network/api/uid/" + uid + "/"));
                JSONObject p = body.optJSONObject("playerInfo");
                Map<Integer, Integer> shown = Teams.ownedFromEnka(body);
                JSONObject w = wiki.data();
                SpannableStringBuilder info = new SpannableStringBuilder();
                Ui.append(info, "AR " + p.optInt("level") + "  ·  Cấp thế giới " + p.optInt("worldLevel") + "\n\n", Ui.GOLD);
                JSONArray cs = w.optJSONArray("characters");
                int n = 0;
                for (int i = 0; i < cs.length(); i++) {
                    JSONObject c = cs.optJSONObject(i);
                    if (!shown.containsKey(c.optInt("id"))) continue;
                    if (n++ > 0) info.append("  ·  ");
                    Ui.append(info, c.optString("n"), Ui.elementColor(c.optString("e")));
                    Ui.append(info, " " + shown.get(c.optInt("id")), Ui.MUTED);
                }
                Ui.append(info, "\n\nCác nhân vật trưng bày (tối đa 12) đã được tự đánh dấu \"Tôi có\". Đánh dấu thêm ở tab Nhân vật để gợi ý theo toàn bộ tài khoản.", Ui.MUTED);
                Object[] header = {"", 0, p.optString("nickname"), info};
                runOnUiThread(() -> {
                    SharedPreferences.Editor e = prefs.edit();
                    for (Map.Entry<Integer, Integer> x : shown.entrySet()) {
                        wiki.owned.add(String.valueOf(x.getKey()));
                        e.putInt("lv" + x.getKey(), x.getValue());
                    }
                    e.apply();
                    saveOwned();
                    showBlocks(ownedBlocks(w, ownedLevels(), header));
                });
                return;
            } catch (Exception e) {
                String m = String.valueOf(e.getMessage());
                String msg = m.contains("400") ? "UID sai định dạng." : m.contains("404") ? "Không tìm thấy UID này."
                        : m.contains("424") ? "Game đang bảo trì hoặc Enka.Network đang cập nhật, thử lại sau."
                        : m.contains("429") ? "Hỏi quá nhiều lần, đợi một lát rồi thử lại."
                        : "Không đọc được hồ sơ: " + m;
                out.add(new Object[]{"LỖI", Ui.RED, msg, ""});
            }
            runOnUiThread(() -> showBlocks(out));
        });
    }

    // ---- Bản đồ ---------------------------------------------------------------------------------------

    void load() {
        int seq = ++loadSeq, id = MapData.MAP_IDS[mapIndex];
        data = null;
        map.data = null;
        map.shown.clear();
        map.invalidate();
        rebuildRows();
        status.setText("Đang tải dữ liệu…");
        Net.POOL.execute(() -> {
            try {
                MapData d = MapData.load(id);
                runOnUiThread(() -> {
                    if (seq != loadSeq) return;
                    data = d;
                    map.setData(d);
                    status.setText(String.format(Locale.GERMANY, "%,d điểm · chạm mục để hiện", d.total));
                    rebuildRows();
                });
            } catch (Exception e) {
                runOnUiThread(() -> { if (seq == loadSeq) status.setText("Lỗi tải dữ liệu: " + e.getMessage() + " · chạm để thử lại"); });
            }
        });
    }

    static String fold(String s) {
        return Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{Mn}", "").replace('đ', 'd');
    }

    void rebuildRows() {
        rows.clear();
        if (data != null) {
            for (MapData.Group g : data.groups) {
                List<MapData.Label> match = new ArrayList<>();
                for (MapData.Label l : g.labels) if (fold(g.name + " " + l.name).contains(query)) match.add(l);
                if (match.isEmpty()) continue;
                rows.add(g);
                if (!query.isEmpty() || expanded.contains(g.name)) rows.addAll(match);
            }
        }
        adapter.notifyDataSetChanged();
    }

    void onRowClick(Object row) {
        if (row instanceof MapData.Group) {
            String name = ((MapData.Group) row).name;
            if (!expanded.remove(name)) expanded.add(name);
            rebuildRows();
        } else {
            MapData.Label l = (MapData.Label) row;
            if (!map.shown.remove(l)) map.shown.add(l);
            map.invalidate();
            adapter.notifyDataSetChanged();
        }
    }

    void showPoint(MapData.Pt p) {
        String id = String.valueOf(p.id);
        boolean isDone = done.contains(id);
        new AlertDialog.Builder(this)
                .setTitle(p.label.name)
                .setMessage(p.label.group + (isDone ? " · đã nhặt" : ""))
                .setPositiveButton(isDone ? "Bỏ đánh dấu" : "✓ Đã nhặt", (d, w) -> {
                    if (isDone) done.remove(id); else done.add(id);
                    prefs.edit().putStringSet("done", new HashSet<>(done)).apply(); // must store a copy
                    map.invalidate();
                    adapter.notifyDataSetChanged();
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    /** Map category rows: group headers and label cards. Static parts take a Context so screenshot tests can draw them. */
    static View groupRow(Context c, View v, MapData.Group g, boolean open) {
        TextView t = v instanceof TextView ? (TextView) v : Ui.label(c, "");
        t.setPadding(Ui.dp(c, 4), Ui.dp(c, 12), 0, Ui.dp(c, 4));
        t.setText((open ? "▾  " : "▸  ") + g.name.toUpperCase() + "   " + g.labels.size());
        return t;
    }

    static View labelRow(Context c, View v, MapData.Label l, Bitmap icon, boolean on, int got) {
        LinearLayout r = v instanceof LinearLayout ? (LinearLayout) v : null;
        if (r == null) {
            r = new LinearLayout(c);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(Ui.dp(c, 10), Ui.dp(c, 8), Ui.dp(c, 14), Ui.dp(c, 8));
            FrameLayout tile = new FrameLayout(c);
            tile.setBackground(Ui.round(c, Ui.SURFACE2, 10, 0));
            tile.setPadding(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4));
            tile.addView(new ImageView(c), new FrameLayout.LayoutParams(Ui.dp(c, 28), Ui.dp(c, 28)));
            r.addView(tile);
            TextView name = Ui.text(c, "", 15, Ui.TEXT, true);
            name.setPadding(Ui.dp(c, 12), 0, 0, 0);
            r.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            r.addView(Ui.text(c, "", 13, Ui.MUTED, false));
            TextView check = Ui.text(c, "", 14, Ui.BG, true);
            check.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22));
            lp.leftMargin = Ui.dp(c, 12);
            r.addView(check, lp);
        }
        r.setBackground(Ui.round(c, on ? 0xFF262F45 : Ui.SURFACE, 14, on ? Ui.GOLD : 0));
        ((ImageView) ((FrameLayout) r.getChildAt(0)).getChildAt(0)).setImageBitmap(icon);
        ((TextView) r.getChildAt(1)).setText(l.name);
        TextView count = (TextView) r.getChildAt(2);
        count.setText(got + "/" + l.points.size());
        count.setTextColor(got == l.points.size() ? Ui.GREEN : Ui.MUTED);
        TextView check = (TextView) r.getChildAt(3);
        check.setText(on ? "✓" : "");
        check.setBackground(on ? Ui.round(c, Ui.GOLD, 11, 0) : Ui.round(c, 0, 11, Ui.STROKE));
        return r;
    }

    class Adapter extends BaseAdapter {
        public int getCount() { return rows.size(); }
        public Object getItem(int i) { return rows.get(i); }
        public long getItemId(int i) { return i; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int i) { return rows.get(i) instanceof MapData.Group ? 0 : 1; }

        public View getView(int i, View v, ViewGroup parent) {
            Object row = rows.get(i);
            if (row instanceof MapData.Group) {
                MapData.Group g = (MapData.Group) row;
                return groupRow(MainActivity.this, v, g, !query.isEmpty() || expanded.contains(g.name));
            }
            MapData.Label l = (MapData.Label) row;
            int got = 0;
            for (MapData.Pt p : l.points) if (done.contains(String.valueOf(p.id))) got++;
            Bitmap icon = map.icons.get(l.icon, () -> { notifyDataSetChanged(); map.invalidate(); });
            return labelRow(MainActivity.this, v, l, icon, map.shown.contains(l), got);
        }
    }
}
