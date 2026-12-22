package vn.gachawiki.map;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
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

/** Character / weapon list from assets/wiki.json (built by tools/build_wiki.js). */
final class WikiPage {
    final Activity act;
    final TextView info;
    final LinearLayout chips; // filter buttons: element (characters) or weapon type (weapons)
    String chipField = "", chip = ""; // field filtered on, and its selected value ("" = all)
    final Net.Images icons;
    JSONObject wiki;
    JSONArray items = new JSONArray();
    final List<JSONObject> shown = new ArrayList<>();
    String query = "";
    final BaseAdapter adapter = new BaseAdapter() {
        public int getCount() { return shown.size(); }
        public Object getItem(int i) { return shown.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int i, View v, ViewGroup parent) { return row(shown.get(i), (LinearLayout) v); }
    };

    WikiPage(Activity act, EditText search, TextView info, LinearLayout chips, ListView list, Net.Images icons) {
        this.act = act;
        this.info = info;
        this.chips = chips;
        this.icons = icons;
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> detail(shown.get(pos)));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) { query = MainActivity.fold(s.toString().trim()); filter(); }
        });
    }

    static String asset(Activity a, String name) {
        try (InputStream in = a.getAssets().open(name); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } catch (Exception e) {
            throw new RuntimeException(e); // assets ship inside the APK, so this is a build bug
        }
    }

    JSONObject data() {
        try {
            if (wiki == null) wiki = new JSONObject(asset(act, "wiki.json"));
            return wiki;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    void show(String kind) {
        try {
            data();
            items = wiki.getJSONArray(kind);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        chipField = kind.equals("characters") ? "e" : kind.equals("weapons") ? "w" : "";
        chip = "";
        buildChips();
        filter();
    }

    static String stars(int r) { return "★★★★★".substring(0, Math.max(1, Math.min(5, r))); }

    /** One-line summary, also what search matches against ("5 sao" finds 5★). */
    static String summary(JSONObject o) {
        StringBuilder b = new StringBuilder(stars(o.optInt("r")));
        for (String k : new String[]{"e", "w", "rg"}) if (!o.optString(k).isEmpty()) b.append(" · ").append(o.optString(k));
        return b.toString();
    }

    void buildChips() {
        chips.removeAllViews();
        if (chipField.isEmpty()) return;
        List<String> values = new ArrayList<>();
        values.add("");
        for (int i = 0; i < items.length(); i++) {
            String v = items.optJSONObject(i).optString(chipField);
            if (!v.isEmpty() && !v.equals("Không") && !values.contains(v)) values.add(v); // "Không": Traveler/Manekin, no element
        }
        for (String v : values) {
            android.widget.Button b = new android.widget.Button(act, null, android.R.attr.buttonStyleSmall);
            b.setText(v.isEmpty() ? "Tất cả" : v);
            b.setOnClickListener(x -> { chip = v; filter(); });
            chips.addView(b);
        }
    }

    void filter() {
        for (int i = 0; i < chips.getChildCount(); i++) { // highlight the chosen chip
            android.widget.Button b = (android.widget.Button) chips.getChildAt(i);
            b.setAlpha(b.getText().toString().equals(chip.isEmpty() ? "Tất cả" : chip) ? 1f : 0.5f);
        }
        shown.clear();
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            String key = MainActivity.fold(o.optString("n") + " " + summary(o) + " " + o.optInt("r") + " sao " + o.optString("t"));
            if (key.contains(query) && (chip.isEmpty() || chip.equals(o.optString(chipField)))) shown.add(o);
        }
        // rarity first, then name: 5★ on top
        shown.sort((a, b) -> a.optInt("r") != b.optInt("r") ? b.optInt("r") - a.optInt("r") : a.optString("n").compareTo(b.optString("n")));
        info.setText(String.format(Locale.ROOT, "%d kết quả · dữ liệu %s · chạm để xem chi tiết", shown.size(), wiki.optString("source")));
        adapter.notifyDataSetChanged();
    }

    View row(JSONObject o, LinearLayout r) {
        float dp = act.getResources().getDisplayMetrics().density;
        if (r == null) {
            r = new LinearLayout(act);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, (int) (6 * dp), 0, (int) (6 * dp));
            r.addView(new ImageView(act), (int) (44 * dp), (int) (44 * dp));
            TextView t = new TextView(act);
            t.setPadding((int) (10 * dp), 0, 0, 0);
            r.addView(t);
        }
        ((ImageView) r.getChildAt(0)).setImageBitmap(icons.get(o.optString("i"), adapter::notifyDataSetChanged));
        SpannableStringBuilder s = new SpannableStringBuilder(o.optString("n"));
        s.setSpan(new StyleSpan(Typeface.BOLD), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.append("\n").append(summary(o));
        ((TextView) r.getChildAt(1)).setText(s);
        return r;
    }

    void detail(JSONObject o) {
        SpannableStringBuilder s = new SpannableStringBuilder();
        line(s, null, summary(o) + (o.optString("t").isEmpty() ? "" : "\n" + o.optString("t")));
        line(s, "Chỉ số", o.optString("st"));
        if (!o.optString("a").isEmpty()) line(s, "Thuộc", o.optString("a"));
        if (!o.optString("b").isEmpty()) line(s, "Sinh nhật", o.optString("b"));
        if (!o.optString("k").isEmpty()) line(s, "Tên cung mệnh", o.optString("k"));
        if (!o.optString("d").isEmpty()) line(s, "Mô tả", o.optString("d"));
        if (!o.optString("ef1").isEmpty()) line(s, "Hiệu ứng 1 món", o.optString("ef1"));
        if (!o.optString("ef2").isEmpty()) line(s, "Hiệu ứng 2 món", o.optString("ef2"));
        if (!o.optString("ef4").isEmpty()) line(s, "Hiệu ứng 4 món", o.optString("ef4"));
        list(s, "Các món", o.optJSONArray("pc"), false);
        JSONArray ef = o.optJSONArray("ef");
        if (ef != null) line(s, "Hiệu ứng (tinh luyện 1): " + ef.optString(0), ef.optString(1));
        list(s, "Nguyên liệu đột phá (tổng)", o.optJSONArray("m"), true);
        list(s, "Nguyên liệu thiên phú (3 kỹ năng lên Lv.10)", o.optJSONArray("tm"), true);
        list(s, "Thiên phú", o.optJSONArray("sk"), false);
        list(s, "Cung mệnh", o.optJSONArray("cs"), false);
        JSONArray bd = o.optJSONArray("bd");
        for (int i = 0; bd != null && i < bd.length(); i++) build(s, bd.optJSONArray(i).optString(0), bd.optJSONArray(i).optJSONObject(1));
        JSONArray who = o.optJSONArray("who");
        if (who != null) line(s, "Nhân vật nên dùng (lựa chọn số 1)", join(who, ", "));
        line(s, null, "Phiên bản ra mắt: " + o.optString("v"));

        TextView t = new TextView(act);
        float dp = act.getResources().getDisplayMetrics().density;
        t.setPadding((int) (20 * dp), (int) (8 * dp), (int) (20 * dp), (int) (8 * dp));
        t.setTextIsSelectable(true);
        t.setText(s);
        ScrollView sv = new ScrollView(act);
        sv.addView(t);
        new AlertDialog.Builder(act).setTitle(o.optString("n")).setView(sv).setPositiveButton("Đóng", null).show();
    }

    static final String[][] PIECES = {{"sands", "Cát Thời Gian"}, {"goblet", "Ly Không Gian"}, {"circlet", "Nón Lý Trí"}};
    static final String[][] TALENTS = {{"Burst", "Kỹ Năng Nộ"}, {"Skill", "Kỹ Năng Nguyên Tố"}, {"Normal Attack", "Tấn Công Thường"}};

    /** Recommended build from tools/builds.json. Artifact options: one set = 4 pieces, several = 2+2 from them. */
    void build(SpannableStringBuilder s, String label, JSONObject b) {
        StringBuilder t = new StringBuilder();
        JSONArray a = b.optJSONArray("a");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONArray opt = a.optJSONArray(i);
            List<String> sets = new ArrayList<>();
            for (int j = 0; j < opt.length(); j++)
                sets.add(opt.optString(j));
            t.append(i + 1).append(". ").append(sets.size() == 1 ? "4 món " + sets.get(0) : "2 món + 2 món, chọn từ: " + String.join(", ", sets)).append("\n");
        }
        JSONObject ms = b.optJSONObject("ms");
        for (String[] p : PIECES) {
            JSONArray v = ms == null ? null : ms.optJSONArray(p[0]);
            if (v != null && v.length() > 0) t.append("\n").append(p[1]).append(": ").append(join(v, " / "));
        }
        JSONArray ss = b.optJSONArray("ss");
        if (ss != null && ss.length() > 0) t.append("\nChỉ số phụ ưu tiên: ").append(join(ss, " > "));
        JSONArray w = b.optJSONArray("w");
        if (w != null && w.length() > 0) t.append("\nVũ khí: ").append(join(w, ", "));
        JSONArray tp = b.optJSONArray("tp");
        if (tp != null && tp.length() > 0) {
            List<String> names = new ArrayList<>();
            for (int i = 0; i < tp.length(); i++) {
                String x = tp.optString(i);
                for (String[] k : TALENTS) if (k[0].equals(x)) x = k[1];
                names.add(x);
            }
            t.append("\nNâng thiên phú: ").append(String.join(" > ", names));
        }
        line(s, "Gợi ý build" + (label.isEmpty() ? "" : " · " + label) + " (" + wiki.optString("buildSource") + ")", t.toString().trim());
    }

    static String join(JSONArray a, String sep) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < a.length(); i++) b.append(i > 0 ? sep : "").append(a.optString(i));
        return b.toString();
    }

    static void line(SpannableStringBuilder s, String title, String body) {
        if (title != null) {
            int start = s.length();
            s.append(title);
            s.setSpan(new StyleSpan(Typeface.BOLD), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.append("\n");
        }
        s.append(body).append("\n\n");
    }

    /** pairs: [[name, count], ...] as "name ×count" lines, or [[title, text], ...] as titled paragraphs. */
    static void list(SpannableStringBuilder s, String title, JSONArray pairs, boolean counts) {
        if (pairs == null || pairs.length() == 0) return;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < pairs.length(); i++) {
            JSONArray p = pairs.optJSONArray(i);
            if (counts) b.append("• ").append(p.optString(0)).append(String.format(Locale.GERMANY, " ×%,d", p.optLong(1))).append("\n");
            else b.append("▸ ").append(p.optString(0)).append("\n").append(p.optString(1).trim()).append("\n\n");
        }
        line(s, title, b.toString().trim());
    }
}
