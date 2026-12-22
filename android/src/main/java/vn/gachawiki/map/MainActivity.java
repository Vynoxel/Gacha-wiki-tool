package vn.gachawiki.map;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONObject;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {
    static final String[] TAB_LABELS = {"Bản đồ", "Nhân vật", "Đội hình", "Kho đồ", "Cẩm nang"};
    static final int[] TAB_ICONS = {R.drawable.ic_map, R.drawable.ic_person, R.drawable.ic_team, R.drawable.ic_bag, R.drawable.ic_book};
    static final int[] TAB_PAGES = {R.id.pageMap, R.id.pageWiki, R.id.pageTeams, R.id.pageWiki, R.id.pageGuide};

    MapData data;
    MapView map;
    TextView status, appTitle;
    SharedPreferences prefs;
    Net.Images icons;
    final Set<String> done = new HashSet<>(); // collected point ids
    final List<MapData.Label> cells = new ArrayList<>(); // what the map sheet lists now
    String query = "";
    int mapIndex = 0, group = 0, loadSeq = 0; // loadSeq drops results of a map the user already switched away from
    WikiPage wiki;
    LinearLayout teamsList;

    final BaseAdapter adapter = new BaseAdapter() {
        public int getCount() { return cells.size(); }
        public Object getItem(int i) { return cells.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int i, View v, ViewGroup parent) {
            MapData.Label l = cells.get(i);
            int got = 0;
            for (MapData.Pt p : l.points) if (done.contains(String.valueOf(p.id))) got++;
            return labelCell(MainActivity.this, l, icons, map.shown.contains(l), got);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);
        findViewById(R.id.root).setOnApplyWindowInsetsListener((v, in) -> { // Android 15 draws edge-to-edge: keep clear of system bars
            v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(), in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in.consumeSystemWindowInsets();
        });
        Net.assets = getAssets();
        prefs = getSharedPreferences("map", MODE_PRIVATE);
        done.addAll(prefs.getStringSet("done", new HashSet<>()));
        int heapKb = (int) (Runtime.getRuntime().maxMemory() / 1024);
        icons = new Net.Images(heapKb / 5, -1);

        map = findViewById(R.id.map);
        map.tiles = new Net.Images(heapKb / 4, 0);
        map.icons = icons;
        map.done = done;
        map.onTap = this::showPoint;
        status = findViewById(R.id.status);
        View panel = findViewById(R.id.panel), chevron = findViewById(R.id.chevron);
        findViewById(R.id.toggle).setOnClickListener(v -> {
            if (data == null) { load(); return; } // also the way to retry after an error
            boolean open = panel.getVisibility() != View.VISIBLE;
            panel.setVisibility(open ? View.VISIBLE : View.GONE);
            chevron.setRotation(open ? 180 : 0);
        });
        GridView list = findViewById(R.id.list);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> {
            if (!map.shown.remove(cells.get(pos))) map.shown.add(cells.get(pos));
            map.invalidate();
            refreshSheet();
        });
        ((Switch) findViewById(R.id.hideDone)).setOnCheckedChangeListener((b, on) -> { map.hideDone = on; map.invalidate(); });
        ((EditText) findViewById(R.id.search)).addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) { query = fold(s.toString().trim()); refreshSheet(); }
        });
        TextView picker = findViewById(R.id.mapPicker);
        picker.setText(MapData.MAP_NAMES[0] + "  ▾");
        picker.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setSingleChoiceItems(MapData.MAP_NAMES, mapIndex, (d, pos) -> {
                    d.dismiss();
                    if (pos == mapIndex) return;
                    mapIndex = pos;
                    picker.setText(MapData.MAP_NAMES[pos] + "  ▾");
                    load();
                }).show());

        wiki = new WikiPage(this, findViewById(R.id.pageWiki), icons, new Net.Images(24 * 1024, -1)); // a few splash arts
        wiki.owned.addAll(prefs.getStringSet("owned", new HashSet<>()));
        wiki.onOwnedChanged = () -> { saveOwned(); renderTeams("", 0); };
        teamsList = findViewById(R.id.teamsList);
        EditText uid = findViewById(R.id.uid);
        uid.setText(prefs.getString("uid", ""));
        findViewById(R.id.uidGo).setOnClickListener(v -> analyzeUid(uid.getText().toString().trim()));

        appTitle = findViewById(R.id.appTitle);
        appTitle.setText(appName());
        findViewById(R.id.settings).setOnClickListener(v -> settings());
        buildNav();
        load();
    }

    String appName() { return prefs.getString("title", getString(R.string.app_name)); }

    /** In-app name. The home-screen label is fixed per install by Android, so it is set at build time (app_name.txt). */
    void settings() {
        EditText name = new EditText(this);
        name.setText(appName());
        name.setSingleLine(true);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(30)});
        LinearLayout box = Ui.column(this);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), 0);
        box.addView(name);
        box.addView(Ui.text(this, "Tên dưới biểu tượng ngoài màn hình chính chỉ đổi được khi build lại app.", 13, Ui.MUTED, false), Ui.gap(this, 8));
        new AlertDialog.Builder(this)
                .setTitle("Đổi tên app")
                .setView(box)
                .setPositiveButton("Lưu", (d, w) -> {
                    String n = name.getText().toString().trim();
                    if (n.isEmpty()) prefs.edit().remove("title").apply(); else prefs.edit().putString("title", n).apply();
                    appTitle.setText(appName());
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    void buildNav() {
        LinearLayout nav = findViewById(R.id.nav);
        for (int i = 0; i < TAB_LABELS.length; i++) {
            int tab = i;
            View item = navItem(this, i);
            item.setOnClickListener(v -> {
                for (int p : TAB_PAGES) findViewById(p).setVisibility(View.GONE);
                findViewById(TAB_PAGES[tab]).setVisibility(View.VISIBLE);
                selectNav(nav, tab);
                if (tab == 1) wiki.show("characters");
                if (tab == 3) wiki.show("weapons");
                if (tab == 2 && teamsList.getChildCount() == 0) renderTeams("", 0);
                LinearLayout guide = findViewById(R.id.guide);
                if (tab == 4 && guide.getChildCount() == 0) wiki.guide(guide, WikiPage.asset(this, "guide.html"));
            });
            nav.addView(item, new LinearLayout.LayoutParams(0, Ui.FILL, 1));
        }
        nav.getChildAt(0).performClick();
    }

    static View navItem(Context c, int tab) {
        LinearLayout item = Ui.column(c);
        item.setGravity(Gravity.CENTER);
        ImageView img = new ImageView(c);
        img.setImageResource(TAB_ICONS[tab]);
        item.addView(img, new LinearLayout.LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24)));
        TextView t = Ui.text(c, TAB_LABELS[tab], 11, Ui.MUTED, true);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(0, Ui.dp(c, 2), 0, 0);
        item.addView(t);
        return item;
    }

    static void selectNav(LinearLayout nav, int tab) {
        for (int i = 0; i < nav.getChildCount(); i++) {
            LinearLayout item = (LinearLayout) nav.getChildAt(i);
            int color = i == tab ? Ui.TEXT : 0xFF7E7C82;
            item.setSelected(i == tab);
            ((ImageView) item.getChildAt(0)).setColorFilter(color);
            ((TextView) item.getChildAt(1)).setTextColor(color);
        }
    }

    // ---- Đội hình --------------------------------------------------------------------------------------

    void saveOwned() { prefs.edit().putStringSet("owned", new HashSet<>(wiki.owned)).apply(); } // must store a copy

    void renderTeams(String note, int color) {
        Map<Integer, Integer> roster = new HashMap<>(); // levels as Enka last reported them, 0 = unknown
        for (String id : wiki.owned) roster.put(Integer.parseInt(id), prefs.getInt("lv" + id, 0));
        wiki.renderTeams(teamsList, roster, note, color);
    }

    void analyzeUid(String uid) {
        if (!uid.matches("[0-9]{9,10}")) { renderTeams("UID gồm 9 hoặc 10 chữ số.", Ui.RED); return; }
        prefs.edit().putString("uid", uid).apply();
        renderTeams("Đang đọc hồ sơ…", Ui.MUTED);
        Net.POOL.execute(() -> {
            try {
                JSONObject body = new JSONObject(Net.text("https://enka.network/api/uid/" + uid + "/"));
                Map<Integer, Integer> shown = Teams.ownedFromEnka(body);
                String who = body.getJSONObject("playerInfo").optString("nickname");
                runOnUiThread(() -> {
                    SharedPreferences.Editor e = prefs.edit();
                    for (Map.Entry<Integer, Integer> x : shown.entrySet()) {
                        wiki.owned.add(String.valueOf(x.getKey()));
                        e.putInt("lv" + x.getKey(), x.getValue());
                    }
                    e.apply();
                    saveOwned();
                    renderTeams(shown.isEmpty() ? who + " chưa trưng bày nhân vật nào trong hồ sơ game."
                            : "Đã thêm " + shown.size() + " nhân vật trưng bày của " + who + ". Nhân vật khác thì bấm \"Tôi có\" ở trang của họ.", Ui.BODY);
                });
            } catch (Exception e) {
                String m = String.valueOf(e.getMessage());
                String msg = m.contains("400") ? "UID sai định dạng." : m.contains("404") ? "Không tìm thấy UID này."
                        : m.contains("424") ? "Game đang bảo trì, thử lại sau nhé."
                        : m.contains("429") ? "Hỏi quá nhiều lần, đợi một lát rồi thử lại."
                        : "Không đọc được hồ sơ. Kiểm tra mạng rồi thử lại.";
                runOnUiThread(() -> renderTeams(msg, Ui.RED));
            }
        });
    }

    // ---- Bản đồ ----------------------------------------------------------------------------------------

    void load() {
        int seq = ++loadSeq, id = MapData.MAP_IDS[mapIndex];
        data = null;
        map.data = null;
        map.shown.clear();
        map.invalidate();
        group = 0;
        refreshSheet();
        status.setText("Đang tải bản đồ…");
        Net.POOL.execute(() -> {
            try {
                MapData d = MapData.load(id, Net::open);
                runOnUiThread(() -> {
                    if (seq != loadSeq) return;
                    data = d;
                    map.setData(d);
                    refreshSheet();
                });
            } catch (Exception e) {
                runOnUiThread(() -> { if (seq == loadSeq) status.setText("Không tải được. Chạm để thử lại"); });
            }
        });
    }

    static String fold(String s) {
        return Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{Mn}", "").replace('đ', 'd');
    }

    /** Group row and icon grid; while searching, the grid covers every group. */
    void refreshSheet() {
        LinearLayout groups = findViewById(R.id.groups);
        groups.removeAllViews();
        cells.clear();
        if (data != null) {
            status.setText(map.shown.isEmpty() ? "Bạn cần tìm gì?" : "Đang hiện " + map.shown.size() + " mục");
            for (int i = 0; i < data.groups.size(); i++) {
                int n = i;
                MapData.Group g = data.groups.get(i);
                View c = Ui.choice(this, g.name, query.isEmpty() && i == group, 0);
                c.setOnClickListener(v -> {
                    group = n;
                    ((EditText) findViewById(R.id.search)).setText(""); // also refreshes
                });
                groups.addView(c);
                for (MapData.Label l : g.labels)
                    if (query.isEmpty() ? i == group : fold(g.name + " " + l.name).contains(query)) cells.add(l);
            }
        }
        adapter.notifyDataSetChanged();
    }

    static View labelCell(Context c, MapData.Label l, Net.Images icons, boolean on, int got) {
        LinearLayout col = Ui.column(c);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(Ui.dp(c, 4), Ui.dp(c, 8), Ui.dp(c, 4), Ui.dp(c, 8));
        if (on) col.setBackground(Ui.round(c, Ui.SURFACE2, 14));
        ImageView img = new ImageView(c);
        img.setAlpha(on ? 1f : 0.75f);
        Ui.load(img, icons, l.icon);
        col.addView(img, new LinearLayout.LayoutParams(Ui.dp(c, 44), Ui.dp(c, 44)));
        TextView n = Ui.text(c, l.name, 11, on ? Ui.TEXT : Ui.BODY, on);
        n.setLines(2);
        n.setEllipsize(android.text.TextUtils.TruncateAt.END);
        n.setGravity(Gravity.CENTER_HORIZONTAL);
        n.setPadding(0, Ui.dp(c, 4), 0, 0);
        col.addView(n, new LinearLayout.LayoutParams(Ui.FILL, Ui.WRAP));
        int all = l.points.size();
        TextView count = Ui.text(c, got == 0 ? String.valueOf(all) : got + "/" + all, 11, got == all ? Ui.GREEN : Ui.MUTED, false);
        count.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(count);
        return col;
    }

    void showPoint(MapData.Pt p) {
        String id = String.valueOf(p.id);
        boolean isDone = done.contains(id);
        new AlertDialog.Builder(this)
                .setTitle(p.label.name)
                .setMessage(isDone ? "Bạn đã nhặt điểm này." : "Bạn chưa nhặt điểm này.")
                .setPositiveButton(isDone ? "Bỏ đánh dấu" : "Đã nhặt", (d, w) -> {
                    if (isDone) done.remove(id); else done.add(id);
                    prefs.edit().putStringSet("done", new HashSet<>(done)).apply(); // must store a copy
                    map.invalidate();
                    adapter.notifyDataSetChanged();
                })
                .setNegativeButton("Đóng", null)
                .show();
    }
}
