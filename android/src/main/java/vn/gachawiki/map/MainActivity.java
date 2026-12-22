package vn.gachawiki.map;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.Html;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class MainActivity extends Activity {
    MapData data;
    MapView map;
    TextView status;
    SharedPreferences prefs;
    final Set<String> done = new HashSet<>(); // collected point ids
    final Set<String> expanded = new HashSet<>(); // group names opened in the list
    final List<Object> rows = new ArrayList<>(); // Group or Label, as shown in the list
    String query = "";
    int mapIndex = 0, loadSeq = 0; // loadSeq drops results of a map the user already switched away from
    final Adapter adapter = new Adapter();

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
        float density = getResources().getDisplayMetrics().density;
        map = findViewById(R.id.map);
        map.tiles = new Net.Images((int) (Runtime.getRuntime().maxMemory() / 1024 / 4), 0);
        map.icons = new Net.Images(8 * 1024, (int) (28 * density));
        map.done = done;
        map.onTap = this::showPoint;

        status = findViewById(R.id.status);
        status.setOnClickListener(v -> { if (data == null) load(); }); // tap to retry after an error
        ListView list = findViewById(R.id.list);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> onRowClick(rows.get(pos)));

        View panel = findViewById(R.id.panel);
        findViewById(R.id.toggle).setOnClickListener(v -> panel.setVisibility(panel.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        CheckBox hide = findViewById(R.id.hideDone);
        hide.setOnCheckedChangeListener((b, on) -> { map.hideDone = on; map.invalidate(); });
        ((EditText) findViewById(R.id.search)).addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) { query = fold(s.toString().trim()); rebuildRows(); }
        });
        Spinner picker = findViewById(R.id.mapPicker);
        picker.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, MapData.MAP_NAMES));
        picker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { if (pos != mapIndex || data == null) { mapIndex = pos; load(); } }
            public void onNothingSelected(AdapterView<?> p) { }
        });

        WikiPage wiki = new WikiPage(this, findViewById(R.id.wikiSearch), findViewById(R.id.wikiInfo), findViewById(R.id.wikiChips), findViewById(R.id.wikiList),
                new Net.Images(8 * 1024, (int) (44 * density)));
        View wikiPage = findViewById(R.id.pageWiki);
        View[] pages = {findViewById(R.id.pageMap), wikiPage, wikiPage, wikiPage, findViewById(R.id.pageTeams), findViewById(R.id.pageGuide)};
        int[] tabs = {R.id.tabMap, R.id.tabChars, R.id.tabWeapons, R.id.tabArtifacts, R.id.tabTeams, R.id.tabGuide};
        String[] kinds = {null, "characters", "weapons", "artifacts", null, null};
        TextView teamsText = findViewById(R.id.teamsText);
        EditText uid = findViewById(R.id.uid);
        uid.setText(prefs.getString("uid", ""));
        findViewById(R.id.uidGo).setOnClickListener(v -> analyzeUid(uid.getText().toString().trim(), wiki, teamsText));
        for (int i = 0; i < tabs.length; i++) {
            int tab = i;
            findViewById(tabs[i]).setOnClickListener(v -> {
                for (View pg : pages) pg.setVisibility(View.GONE);
                pages[tab].setVisibility(View.VISIBLE);
                if (kinds[tab] != null) wiki.show(kinds[tab]);
                if (tab == 4 && teamsText.length() == 0) teamsText.setText(metaList(wiki.data()));
            });
        }
        ((TextView) findViewById(R.id.guideText)).setText(Html.fromHtml(WikiPage.asset(this, "guide.html"), Html.FROM_HTML_MODE_COMPACT));
    }

    static String metaList(org.json.JSONObject w) {
        StringBuilder b = new StringBuilder("ĐỘI HÌNH META · " + w.optString("metaSource") + "\nNhập UID để xem bạn ráp được đội nào.\n");
        org.json.JSONArray teams = w.optJSONArray("teams");
        for (int i = 0; i < teams.length(); i++) {
            org.json.JSONObject t = teams.optJSONObject(i);
            b.append("\n").append(t.optString("tier")).append(" · ").append(t.optString("name")).append("\n   ");
            org.json.JSONArray m = t.optJSONArray("m");
            for (int j = 0; j < m.length(); j++) b.append(j > 0 ? ", " : "").append(m.optJSONObject(j).optString("n"));
        }
        return b.toString();
    }

    void analyzeUid(String uid, WikiPage wiki, TextView out) {
        if (!uid.matches("[0-9]{9,10}")) { out.setText("UID phải gồm 9–10 chữ số.\n\n" + metaList(wiki.data())); return; }
        prefs.edit().putString("uid", uid).apply();
        out.setText("Đang đọc hồ sơ UID " + uid + " từ Enka.Network…");
        Net.POOL.execute(() -> {
            String text;
            try {
                org.json.JSONObject body = new org.json.JSONObject(Net.text("https://enka.network/api/uid/" + uid + "/"));
                org.json.JSONObject p = body.optJSONObject("playerInfo");
                java.util.Map<Integer, Integer> owned = Teams.ownedFromEnka(body);
                org.json.JSONObject w = wiki.data();
                StringBuilder b = new StringBuilder(p.optString("nickname") + " · AR " + p.optInt("level") + " · Cấp thế giới " + p.optInt("worldLevel"));
                b.append("\nNhân vật trưng bày (").append(owned.size()).append("): ");
                org.json.JSONArray cs = w.optJSONArray("characters");
                int n = 0;
                for (int i = 0; i < cs.length(); i++) {
                    org.json.JSONObject c = cs.optJSONObject(i);
                    if (owned.containsKey(c.optInt("id"))) b.append(n++ > 0 ? ", " : "").append(c.optString("n")).append(" Lv").append(owned.get(c.optInt("id")));
                }
                b.append("\n(Game chỉ cho xem các nhân vật bạn đặt ở mục Trưng Bày Nhân Vật trong hồ sơ, tối đa 12. Đặt đúng các nhân vật mạnh nhất để gợi ý chính xác hơn.)\n\nĐỘI GỢI Ý  ✅ đủ người · 🟡 thay người cùng nguyên tố · 🔸 thiếu 1 người\n");
                java.util.List<String> sug = Teams.suggest(w, owned, 10);
                if (sug.isEmpty()) b.append("\nChưa ráp được đội meta nào: các đội cần có nhân vật chủ lực (người đầu tiên trong đội) và thiếu tối đa 2 người.\n");
                for (String s : sug) b.append("\n").append(s).append("\n");
                text = b + "\n" + metaList(w);
            } catch (Exception e) {
                String m = String.valueOf(e.getMessage());
                text = m.contains("400") ? "UID sai định dạng." : m.contains("404") ? "Không tìm thấy UID này."
                        : m.contains("424") ? "Game đang bảo trì hoặc Enka.Network đang cập nhật, thử lại sau."
                        : m.contains("429") ? "Hỏi quá nhiều lần, đợi một lát rồi thử lại."
                        : "Không đọc được hồ sơ: " + m;
            }
            String result = text;
            runOnUiThread(() -> out.setText(result));
        });
    }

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
                    status.setText(String.format(Locale.GERMANY, "%,d điểm. Chạm vào mục để hiện trên bản đồ.", d.total));
                    rebuildRows();
                });
            } catch (Exception e) {
                runOnUiThread(() -> { if (seq == loadSeq) status.setText("Lỗi tải dữ liệu: " + e.getMessage() + "\nChạm để thử lại."); });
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
                .setMessage(p.label.group)
                .setPositiveButton(isDone ? "Bỏ đánh dấu" : "✔ Đánh dấu đã nhặt", (d, w) -> {
                    if (isDone) done.remove(id); else done.add(id);
                    prefs.edit().putStringSet("done", new HashSet<>(done)).apply(); // must store a copy
                    map.invalidate();
                    adapter.notifyDataSetChanged();
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    class Adapter extends BaseAdapter {
        public int getCount() { return rows.size(); }
        public Object getItem(int i) { return rows.get(i); }
        public long getItemId(int i) { return i; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int i) { return rows.get(i) instanceof MapData.Group ? 0 : 1; }

        public View getView(int i, View v, ViewGroup parent) {
            float dp = getResources().getDisplayMetrics().density;
            Object row = rows.get(i);
            if (row instanceof MapData.Group) {
                TextView t = v != null ? (TextView) v : new TextView(MainActivity.this);
                t.setTypeface(Typeface.DEFAULT_BOLD);
                t.setPadding(0, (int) (10 * dp), 0, (int) (10 * dp));
                MapData.Group g = (MapData.Group) row;
                boolean open = !query.isEmpty() || expanded.contains(g.name);
                t.setText((open ? "▼  " : "▶  ") + g.name);
                return t;
            }
            LinearLayout r = (LinearLayout) v;
            if (r == null) {
                r = new LinearLayout(MainActivity.this);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setPadding((int) (8 * dp), (int) (4 * dp), 0, (int) (4 * dp));
                CheckBox cb = new CheckBox(MainActivity.this);
                cb.setClickable(false); // the row handles the click
                cb.setFocusable(false);
                r.addView(cb);
                r.addView(new ImageView(MainActivity.this), (int) (24 * dp), (int) (24 * dp));
                TextView name = new TextView(MainActivity.this);
                name.setPadding((int) (8 * dp), 0, 0, 0);
                r.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                r.addView(new TextView(MainActivity.this));
            }
            MapData.Label l = (MapData.Label) row;
            int got = 0;
            for (MapData.Pt p : l.points) if (done.contains(String.valueOf(p.id))) got++;
            ((CheckBox) r.getChildAt(0)).setChecked(map.shown.contains(l));
            Bitmap icon = map.icons.get(l.icon, () -> { notifyDataSetChanged(); map.invalidate(); });
            ((ImageView) r.getChildAt(1)).setImageBitmap(icon);
            ((TextView) r.getChildAt(2)).setText(l.name);
            ((TextView) r.getChildAt(3)).setText(got + "/" + l.points.size());
            return r;
        }
    }
}
