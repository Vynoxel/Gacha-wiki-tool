package vn.gachawiki.map;

import android.content.Context;
import android.graphics.BitmapFactory;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import app.cash.paparazzi.DeviceConfig;
import app.cash.paparazzi.Paparazzi;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;

import java.io.File;
import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Screenshots of the real views (no emulator needed): ./gradlew recordPaparazziDebug, images in src/test/snapshots. */
public class ShotTest {
    @Rule public Paparazzi paparazzi = make();

    /** Paparazzi is Kotlin with default args; from Java go through its synthetic defaults constructor. */
    static Paparazzi make() {
        try {
            for (Constructor<?> c : Paparazzi.class.getConstructors()) {
                if (c.getParameterCount() != 14) continue;
                int mask = 0xFFF & ~(1 << 1) & ~(1 << 2); // keep defaults except deviceConfig and theme
                return (Paparazzi) c.newInstance(null, DeviceConfig.PIXEL_5, "AppTheme", null, false, 0.0, null, null, false, false, false, false, mask, null);
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        throw new IllegalStateException("Paparazzi constructor not found");
    }

    static JSONObject wiki() throws Exception {
        return new JSONObject(new String(Files.readAllBytes(Paths.get("src/main/assets/wiki.json")), "UTF-8"));
    }

    /** Icons from the offline pack, if it was built, so shots show real art. */
    static void preload(Net.Images cache, String url) {
        try {
            File f = new File("offline-assets/" + Net.assetKey(url));
            if (f.exists()) cache.cache.put(url, android.graphics.Bitmap.createScaledBitmap(BitmapFactory.decodeFile(f.getPath()), Math.max(cache.sizePx, 1), Math.max(cache.sizePx, 1), true));
        } catch (Exception ignored) { }
    }

    View screen(int page, String title) {
        Context c = paparazzi.getContext();
        View root = LayoutInflater.from(c).inflate(R.layout.main, null);
        ((TextView) root.findViewById(R.id.appTitle)).setText("CẨM NANG TEYVAT");
        ((TextView) root.findViewById(R.id.pageTitle)).setText(title);
        int[] pages = {R.id.pageMap, R.id.pageWiki, R.id.pageTeams, R.id.pageGuide};
        for (int i = 0; i < pages.length; i++) root.findViewById(pages[i]).setVisibility(i == page ? View.VISIBLE : View.GONE);
        LinearLayout nav = root.findViewById(R.id.nav);
        int sel = new int[]{0, 1, 4, 5}[page];
        for (int i = 0; i < MainActivity.TAB_LABELS.length; i++) {
            LinearLayout item = MainActivity.navItem(c, MainActivity.TAB_ICONS[i], MainActivity.TAB_LABELS[i]);
            MainActivity.selectNav(item, i == sel);
            nav.addView(item, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1));
        }
        return root;
    }

    WikiPage wikiPage(View root, String kind) throws Exception {
        Context c = paparazzi.getContext();
        Net.Images icons = new Net.Images(16 * 1024, Ui.dp(c, 56));
        WikiPage w = new WikiPage(c, root.findViewById(R.id.wikiSearch), root.findViewById(R.id.wikiInfo), root.findViewById(R.id.wikiChips), root.findViewById(R.id.wikiList), icons);
        w.wiki = wiki();
        JSONArray items = w.wiki.getJSONArray(kind);
        for (int i = 0; i < items.length(); i++) { preload(icons, items.getJSONObject(i).getString("i")); preload(w.big, items.getJSONObject(i).getString("i")); }
        w.show(kind);
        return w;
    }

    @Test public void characters() throws Exception {
        View root = screen(1, "Nhân vật");
        wikiPage(root, "characters");
        paparazzi.snapshot(root, "characters", 0);
    }

    @Test public void characterDetail() throws Exception {
        View root = screen(1, "Nhân vật");
        WikiPage w = wikiPage(root, "characters");
        JSONObject x = null;
        for (int i = 0; i < w.items.length(); i++) if (w.items.getJSONObject(i).getString("n").equals("Xiangling")) x = w.items.getJSONObject(i);
        w.owned.add(String.valueOf(x.getInt("id")));
        for (int i = 0; i < w.items.length(); i++) if (w.items.getJSONObject(i).getString("n").equals("Bennett")) w.owned.add(String.valueOf(w.items.getJSONObject(i).getInt("id")));
        paparazzi.snapshot(w.detailView(x, () -> { }), "detail", 0);
    }

    @Test public void weapons() throws Exception {
        View root = screen(1, "Vũ khí");
        wikiPage(root, "weapons");
        paparazzi.snapshot(root, "weapons", 0);
    }

    @Test public void teams() throws Exception {
        Context c = paparazzi.getContext();
        View root = screen(2, "Đội hình");
        JSONObject w = wiki();
        Map<Integer, Integer> owned = new HashMap<>();
        JSONArray cs = w.getJSONArray("characters");
        for (int i = 0; i < cs.length(); i++)
            if (List.of("Xiangling", "Bennett", "Sucrose", "Barbara", "Kaeya", "Fischl", "Xingqiu").contains(cs.getJSONObject(i).getString("n")))
                owned.put(cs.getJSONObject(i).getInt("id"), 80);
        LinearLayout list = root.findViewById(R.id.teamsList);
        ((TextView) root.findViewById(R.id.mineGo)).setText("Gợi ý theo nhân vật tôi có (" + owned.size() + ")");
        for (Object[] b : MainActivity.ownedBlocks(w, owned, null).subList(0, 5))
            list.addView(MainActivity.teamCard(c, (String) b[0], (Integer) b[1], (CharSequence) b[2], (CharSequence) b[3]), Ui.gap(c, 12));
        paparazzi.snapshot(root, "teams", 0);
    }

    @Test public void mapPanel() {
        Context c = paparazzi.getContext();
        View root = screen(0, "Bản đồ");
        ((TextView) root.findViewById(R.id.status)).setText("90.472 điểm · chạm mục để hiện");
        android.widget.ListView list = root.findViewById(R.id.list);
        MapData.Group g = new MapData.Group();
        g.name = "Vật Thu Thập Quý Hiếm";
        String[] names = {"Phong Thần Đồng", "Nham Thần Đồng", "Lôi Thần Đồng", "Thảo Thần Đồng"};
        int[] got = {66, 40, 12, 0};
        for (int i = 0; i < names.length; i++) {
            MapData.Label l = new MapData.Label();
            l.name = names[i];
            for (int k = 0; k < 66 + i * 50; k++) l.points.add(null);
            g.labels.add(l);
        }
        list.setAdapter(new android.widget.BaseAdapter() {
            public int getCount() { return 1 + g.labels.size(); }
            public Object getItem(int i) { return i; }
            public long getItemId(int i) { return i; }
            public View getView(int i, View v, android.view.ViewGroup p) {
                return i == 0 ? MainActivity.groupRow(c, null, g, true) : MainActivity.labelRow(c, null, g.labels.get(i - 1), null, i <= 2, got[i - 1]);
            }
        });
        paparazzi.snapshot(root, "map", 0);
    }
}
