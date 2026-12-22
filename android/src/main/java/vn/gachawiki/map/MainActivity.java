package vn.gachawiki.map;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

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
    static final Set<String> done = new HashSet<>(); // collected point ids; one set for the app and the floating map
    final List<MapData.Label> cells = new ArrayList<>(); // what the map sheet lists now
    String query = "";
    int mapIndex = 0, group = 0, loadSeq = 0; // loadSeq drops results of a map the user already switched away from
    WikiPage wiki;
    LinearLayout teamsList;
    boolean wantFloat; // waiting for the overlay permission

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
        map.onTap = p -> { toggleDone(this, p); map.invalidate(); adapter.notifyDataSetChanged(); };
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
        try {
            if (prefs.contains("profile")) wiki.setProfile(new JSONObject(prefs.getString("profile", "")));
        } catch (org.json.JSONException e) {
            prefs.edit().remove("profile").apply();
        }
        EditText uid = findViewById(R.id.uid);
        uid.setText(prefs.getString("uid", ""));
        findViewById(R.id.uidGo).setOnClickListener(v -> analyzeUid(uid.getText().toString().trim()));

        findViewById(R.id.loginGo).setOnClickListener(v -> {
            if (Hoyolab.session() == null) { startActivityForResult(new Intent(this, LoginActivity.class), 1); return; }
            Hoyolab.logout();
            wiki.daily = null;
            paintLogin(false);
            renderTeams("Đã đăng xuất.", Ui.MUTED);
        });
        paintLogin(Hoyolab.session() != null);

        appTitle = findViewById(R.id.appTitle);
        appTitle.setText(appName());
        findViewById(R.id.settings).setOnClickListener(v -> settings());
        findViewById(R.id.floatGo).setOnClickListener(v -> floatMap());
        buildNav();
        load();
    }

    @Override protected void onResume() {
        super.onResume();
        map.invalidate(); // points may have been ticked in the floating map
        adapter.notifyDataSetChanged();
        if (wantFloat && Settings.canDrawOverlays(this)) floatMap();
        wantFloat = false;
    }

    /** Hand the current view to FloatService, then go to the game. Asks for the overlay permission the first time. */
    void floatMap() {
        if (data == null) return;
        if (!Settings.canDrawOverlays(this)) {
            wantFloat = true;
            Toast.makeText(this, "Bật quyền cho " + getString(R.string.app_name) + " rồi quay lại", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            return;
        }
        FloatService.data = data;
        FloatService.shown = new HashSet<>(map.shown);
        FloatService.tiles = map.tiles;
        FloatService.icons = icons;
        FloatService.hideDone = map.hideDone;
        FloatService.scale = map.scale;
        FloatService.centerX = map.offX + map.getWidth() / map.scale / 2;
        FloatService.centerY = map.offY + (map.getHeight() - findViewById(R.id.sheet).getHeight()) / map.scale / 2;
        startForegroundService(new Intent(this, FloatService.class));
        Intent game = getPackageManager().getLaunchIntentForPackage("com.miHoYo.GenshinImpact");
        if (game != null) startActivity(game); else moveTaskToBack(true);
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
                if (tab == 2 && System.currentTimeMillis() - synced > 5 * 60000) sync(); // rarely: HoYoLAB counts requests
                LinearLayout guide = findViewById(R.id.guide);
                if (tab == 4 && guide.getChildCount() == 0) wiki.guide(guide, WikiPage.asset(this, "guide.txt"));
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

    long synced; // last time the account was asked for

    void paintLogin(boolean in) { ((TextView) findViewById(R.id.loginGo)).setText(in ? "Đăng xuất HoYoLAB" : "Đăng nhập HoYoLAB"); }

    @Override protected void onActivityResult(int request, int result, Intent intent) {
        if (request == 1 && result == RESULT_OK) sync();
    }

    /** The signed-in account: whole roster, resin, UID (whose Enka profile then gives the gear). */
    void sync() {
        String cookie = Hoyolab.session();
        paintLogin(cookie != null);
        if (cookie == null) return;
        synced = System.currentTimeMillis();
        renderTeams("Đang đọc tài khoản…", Ui.MUTED);
        Net.POOL.execute(() -> {
            try {
                Hoyolab.Account a = Hoyolab.load(Hoyolab.http(cookie), Hoyolab.user(cookie));
                runOnUiThread(() -> {
                    if (Hoyolab.session() == null) return; // signed out meanwhile
                    wiki.daily = a.daily;
                    wiki.dailyAt = System.currentTimeMillis();
                    if (!a.characters.isEmpty()) {
                        wiki.owned.clear(); // the real roster replaces hand-made ticks
                        SharedPreferences.Editor e = prefs.edit();
                        for (Map.Entry<Integer, Integer> x : a.characters.entrySet()) {
                            wiki.owned.add(String.valueOf(x.getKey()));
                            e.putInt("lv" + x.getKey(), x.getValue());
                        }
                        e.apply();
                        saveOwned();
                    }
                    ((EditText) findViewById(R.id.uid)).setText(a.uid);
                    warning = a.warning;
                    analyzeUid(a.uid);
                });
            } catch (Exception e) {
                String msg = e instanceof Hoyolab.ApiError ? ((Hoyolab.ApiError) e).advice()
                        : e instanceof java.io.IOException ? "Không kết nối được HoYoLAB." : String.valueOf(e.getMessage());
                boolean expired = e instanceof Hoyolab.ApiError && (((Hoyolab.ApiError) e).code == 10001 || ((Hoyolab.ApiError) e).code == -100);
                runOnUiThread(() -> {
                    if (expired) { Hoyolab.logout(); paintLogin(false); }
                    renderTeams(msg, Ui.RED);
                });
            }
        });
    }

    String warning = ""; // from the account, shown until the next sync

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
                    SharedPreferences.Editor e = prefs.edit().putString("profile", body.toString());
                    wiki.setProfile(body);
                    for (Map.Entry<Integer, Integer> x : shown.entrySet()) {
                        wiki.owned.add(String.valueOf(x.getKey()));
                        e.putInt("lv" + x.getKey(), x.getValue());
                    }
                    e.apply();
                    saveOwned();
                    renderTeams(!warning.isEmpty() ? warning : shown.isEmpty() ? who + " chưa trưng bày nhân vật nào" : "", Ui.BODY);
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
                View c = groupTab(this, g, icons, query.isEmpty() && i == group);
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
        FrameLayout top = new FrameLayout(c);
        top.addView(img, new FrameLayout.LayoutParams(Ui.dp(c, 44), Ui.dp(c, 44), Gravity.CENTER_HORIZONTAL));
        if (got > 0) top.addView(Ui.text(c, got + "/" + l.points.size(), 10, got == l.points.size() ? Ui.GREEN : Ui.TEXT, true),
                new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.END | Gravity.TOP));
        col.addView(top, new LinearLayout.LayoutParams(Ui.FILL, Ui.WRAP));
        TextView n = Ui.text(c, l.name, 11, on ? Ui.TEXT : Ui.BODY, on);
        n.setLines(2);
        n.setGravity(Gravity.CENTER_HORIZONTAL);
        n.setPadding(0, Ui.dp(c, 4), 0, 0);
        col.addView(n, new LinearLayout.LayoutParams(Ui.FILL, Ui.WRAP));
        return col;
    }

    static void toggleDone(Context c, MapData.Pt p) {
        String id = String.valueOf(p.id);
        if (!done.remove(id)) done.add(id);
        c.getSharedPreferences("map", MODE_PRIVATE).edit().putStringSet("done", new HashSet<>(done)).apply(); // must store a copy
    }

    /** A group is its first icon; only the open one spells out its name. */
    static View groupTab(Context c, MapData.Group g, Net.Images icons, boolean on) {
        LinearLayout r = Ui.row(c);
        ImageView img = new ImageView(c);
        Ui.load(img, icons, g.labels.get(0).icon);
        img.setAlpha(on ? 1f : 0.6f);
        r.addView(img, new LinearLayout.LayoutParams(Ui.dp(c, 28), Ui.dp(c, 28)));
        r.setPadding(Ui.dp(c, 9), Ui.dp(c, 6), Ui.dp(c, 9), Ui.dp(c, 6));
        if (on) {
            TextView t = Ui.text(c, g.name, 14, Ui.TEXT, true);
            t.setPadding(Ui.dp(c, 8), 0, Ui.dp(c, 4), 0);
            r.addView(t);
            r.setBackground(Ui.round(c, Ui.SURFACE2, 20));
        }
        r.setContentDescription(g.name);
        r.setSelected(on);
        return r;
    }
}
