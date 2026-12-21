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

        WikiPage wiki = new WikiPage(this, findViewById(R.id.wikiSearch), findViewById(R.id.wikiInfo), findViewById(R.id.wikiList),
                new Net.Images(8 * 1024, (int) (44 * density)));
        View[] pages = {findViewById(R.id.pageMap), findViewById(R.id.pageWiki), findViewById(R.id.pageWiki), findViewById(R.id.pageGuide)};
        int[] tabs = {R.id.tabMap, R.id.tabChars, R.id.tabWeapons, R.id.tabGuide};
        for (int i = 0; i < tabs.length; i++) {
            int tab = i;
            findViewById(tabs[i]).setOnClickListener(v -> {
                for (View pg : pages) pg.setVisibility(View.GONE);
                pages[tab].setVisibility(View.VISIBLE);
                if (tab == 1 || tab == 2) wiki.show(tab == 1 ? "characters" : "weapons");
            });
        }
        ((TextView) findViewById(R.id.guideText)).setText(Html.fromHtml(WikiPage.asset(this, "guide.html"), Html.FROM_HTML_MODE_COMPACT));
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
