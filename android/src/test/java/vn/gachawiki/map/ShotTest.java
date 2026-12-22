package vn.gachawiki.map;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import app.cash.paparazzi.DeviceConfig;
import app.cash.paparazzi.Paparazzi;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;

import java.io.File;
import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;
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

    /** Picture cache that reads the offline pack (if built) at once, so shots show the real art. */
    static Net.Images images(int size) {
        return new Net.Images(1 << 20, size) {
            @Override Bitmap get(String url, Runnable onLoaded) {
                try {
                    Bitmap b = cache.get(url);
                    if (b == null) cache.put(url, b = BitmapFactory.decodeFile("offline-assets/" + Net.assetKey(url)));
                    return b;
                } catch (Exception e) {
                    return null;
                }
            }
        };
    }

    final Net.Images icons = images(-1);

    View screen(int tab) {
        Context c = paparazzi.getContext();
        View root = LayoutInflater.from(c).inflate(R.layout.main, null);
        for (int p : MainActivity.TAB_PAGES) root.findViewById(p).setVisibility(View.GONE);
        root.findViewById(MainActivity.TAB_PAGES[tab]).setVisibility(View.VISIBLE);
        LinearLayout nav = root.findViewById(R.id.nav);
        for (int i = 0; i < MainActivity.TAB_LABELS.length; i++) nav.addView(MainActivity.navItem(c, i), new LinearLayout.LayoutParams(0, Ui.FILL, 1));
        MainActivity.selectNav(nav, tab);
        return root;
    }

    WikiPage wikiPage(View root) throws Exception {
        WikiPage w = new WikiPage(paparazzi.getContext(), root.findViewById(R.id.pageWiki), icons, images(-1));
        w.setData(wiki());
        for (String n : new String[]{"Xiangling", "Bennett", "Sucrose", "Barbara", "Kaeya", "Fischl", "Xingqiu", "Alhaitham", "Furina"})
            w.owned.add(String.valueOf(w.find("characters", n).getInt("id")));
        return w;
    }

    @Test public void characters() throws Exception {
        View root = screen(1);
        wikiPage(root).show("characters");
        paparazzi.snapshot(root, "characters", 0);
    }

    @Test public void weapons() throws Exception {
        View root = screen(3);
        wikiPage(root).show("weapons");
        paparazzi.snapshot(root, "weapons", 0);
    }

    /** The whole scrolled page: lay the content out at full height. */
    void detail(String kind, String name, String tab, String shot) throws Exception {
        WikiPage w = wikiPage(screen(1));
        View v = w.detailView(w.find(kind, name), kind, tab, () -> { });
        paparazzi.snapshot(v, shot, 0);
        ((android.widget.ScrollView) ((android.view.ViewGroup) v).getChildAt(0)).scrollTo(0, Ui.dp(paparazzi.getContext(), 400));
        paparazzi.snapshot(v, shot + "2", 0);
    }

    @Test public void detailBuild() throws Exception { detail("characters", "Xiangling", "Build", "build"); }
    @Test public void detailTeams() throws Exception { detail("characters", "Furina", "Đội hình", "castteams"); }
    @Test public void detailMaterials() throws Exception { detail("characters", "Hu Tao", "Nguyên liệu", "materials"); }
    @Test public void detailArtifact() throws Exception { detail("artifacts", "Dấu Ấn Ngăn Cách", "", "artifact"); }

    @Test public void teams() throws Exception {
        View root = screen(2);
        WikiPage w = wikiPage(root);
        Map<Integer, Integer> roster = new HashMap<>();
        for (String id : w.owned) roster.put(Integer.parseInt(id), 80);
        w.renderTeams(root.findViewById(R.id.teamsList), roster, "", 0);
        paparazzi.snapshot(root, "teams", 0);
    }

    @Test public void guide() throws Exception {
        View root = screen(4);
        ((TextView) root.findViewById(R.id.appTitle)).setText("Cẩm Nang Teyvat");
        wikiPage(root).guide(root.findViewById(R.id.guide), new String(Files.readAllBytes(Paths.get("src/main/assets/guide.txt")), "UTF-8"));
        paparazzi.snapshot(root, "guide", 0);
    }

    /** Real map, tiles and points from the offline pack; skipped when the pack is not built. */
    @Test public void map() throws Exception {
        File points = new File("offline-assets/" + Net.assetKey(MapData.API + "point/list?map_id=2&app_sn=ys_obc&lang=vi-vn"));
        org.junit.Assume.assumeTrue(points.exists());
        Context c = paparazzi.getContext();
        MapData d = MapData.load(2, url -> new java.io.FileInputStream("offline-assets/" + Net.assetKey(url)));
        View root = screen(0);
        MapView m = root.findViewById(R.id.map);
        m.tiles = images(0);
        m.icons = icons;
        MapData.Group g = d.groups.get(1);
        m.shown.add(g.labels.get(0));
        m.shown.add(g.labels.get(1));
        m.data = d;
        m.scale = 1 / 4f;
        m.offX = 21800;
        m.offY = 15200;
        ((TextView) root.findViewById(R.id.mapPicker)).setText("Teyvat  ▾");
        ((TextView) root.findViewById(R.id.status)).setText("Đang hiện 2 mục");
        for (int i = 0; i < d.groups.size(); i++) ((LinearLayout) root.findViewById(R.id.groups)).addView(MainActivity.groupTab(c, d.groups.get(i), icons, i == 1));
        ((android.widget.GridView) root.findViewById(R.id.list)).setAdapter(new android.widget.BaseAdapter() {
            public int getCount() { return g.labels.size(); }
            public Object getItem(int i) { return i; }
            public long getItemId(int i) { return i; }
            public View getView(int i, View v, android.view.ViewGroup p) { return MainActivity.labelCell(c, g.labels.get(i), icons, i < 2, i == 0 ? 12 : 0); }
        });
        paparazzi.snapshot(root, "map", 0);

        // the floating window, at its real size, map side then icon side
        MapView f = new MapView(c, null);
        f.data = d;
        f.tiles = m.tiles;
        f.icons = icons;
        f.shown.addAll(m.shown);
        f.scale = 1 / 3f;
        f.offX = 23000;
        f.offY = 15600;
        android.widget.FrameLayout screen = new android.widget.FrameLayout(c);
        f.meX = 23548 + 300;
        f.meY = 16500;
        View panel = FloatService.panel(c, f, FloatService.button(c, R.drawable.ic_target, "", null), null, null, () -> { }, () -> { });
        screen.setBackgroundColor(0xFF5B7F55);
        screen.addView(panel, new android.widget.FrameLayout.LayoutParams(Ui.dp(c, 300), Ui.dp(c, 220)));
        android.widget.FrameLayout.LayoutParams rp = new android.widget.FrameLayout.LayoutParams(Ui.dp(c, 96), Ui.dp(c, 96));
        rp.topMargin = Ui.dp(c, 260);
        screen.addView(FloatService.ringView(c, null, null), rp);
        paparazzi.snapshot(screen, "float", 0);
        ((android.view.ViewGroup) ((android.view.ViewGroup) panel).getChildAt(0)).getChildAt(2).performClick();
        paparazzi.snapshot(screen, "floatpick", 0);
    }

    @Test public void account() throws Exception {
        View root = screen(2);
        WikiPage w = wikiPage(root);
        w.setProfile(new JSONObject(new String(Files.readAllBytes(Paths.get("src/test/resources/enka.json")), "UTF-8")));
        w.daily = new JSONObject(AccountTest.DAILY).getJSONObject("data");
        w.dailyAt = System.currentTimeMillis();
        ((TextView) root.findViewById(R.id.loginGo)).setText("Đăng xuất HoYoLAB");
        w.renderTeams(root.findViewById(R.id.teamsList), new HashMap<>(), "", 0);
        paparazzi.snapshot(root, "account", 0);
        View v = w.detailView(w.find("characters", "Ganyu"), "characters", WikiPage.MINE, () -> { });
        paparazzi.snapshot(v, "mine", 0);
        ((android.widget.ScrollView) ((android.view.ViewGroup) v).getChildAt(0)).scrollTo(0, Ui.dp(paparazzi.getContext(), 400));
        paparazzi.snapshot(v, "mine2", 0);
    }

    @Test public void skills() throws Exception { detail("characters", "Furina", "Kỹ năng", "skills"); }
}
