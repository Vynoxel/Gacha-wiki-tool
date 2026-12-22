package vn.gachawiki.map;

import android.util.JsonReader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** One map (Teyvat, Enkanomiya, …) from the public HoYoLAB interactive-map API. */
final class MapData {
    static final String API = "https://sg-public-api-static.hoyolab.com/common/map_user/ys_obc/v1/map/";
    // shortcut: the API has no public map list; ids found by probing map/info, add new ones here
    static final int[] MAP_IDS = {2, 7, 9, 34, 36, 37, 40};
    static final String[] MAP_NAMES = {"Teyvat", "Enkanomiya", "Vực Đá Sâu - Khu Mỏ Ngầm", "Biển Kỷ Nguyên Cũ",
            "Núi Thánh Viễn Cổ", "Thần Điện Không Gian", "Sương Nguyệt"};
    static final String TILE_BASE = "https://act-webstatic.hoyoverse.com/map_manage/map/";

    static final class Group { String name; final List<Label> labels = new ArrayList<>(); }
    static final class Label { int id; String name, icon, group; final List<Pt> points = new ArrayList<>(); }
    static final class Pt {
        final int id; final float x, y; final Label label; // x, y in map pixels (origin already added)
        Pt(int id, float x, float y, Label label) { this.id = id; this.x = x; this.y = y; this.label = label; }
    }

    int mapId, minZoom, maxZoom, width, height;
    String version;
    final List<Group> groups = new ArrayList<>();
    int total;

    String tileUrl(int z, int x, int y) {
        return TILE_BASE + mapId + "/" + version + "/" + x + "_" + y + "_" + (z < 0 ? "N" : "P") + Math.abs(z) + ".webp";
    }

    interface Source { java.io.InputStream open(String url) throws Exception; }

    static MapData load(int mapId, Source net) throws Exception {
        String q = "?map_id=" + mapId + "&app_sn=ys_obc&lang=vi-vn";
        MapData d = new MapData();
        JSONObject info = Net.json(net.open(API + "info" + q)).getJSONObject("info");
        JSONObject v2 = info.getJSONObject("detail_v2");
        d.mapId = info.getInt("id");
        d.version = v2.getString("map_version");
        d.minZoom = v2.getInt("min_zoom");
        d.maxZoom = v2.getInt("max_zoom");
        d.width = v2.getJSONArray("total_size").getInt(0);
        d.height = v2.getJSONArray("total_size").getInt(1);
        float ox = v2.getJSONArray("origin").getInt(0), oy = v2.getJSONArray("origin").getInt(1);

        Map<Integer, Label> labels = new HashMap<>();
        JSONArray tree = Net.json(net.open(API + "label/tree" + q)).getJSONArray("tree");
        for (int i = 0; i < tree.length(); i++) {
            JSONObject g = tree.getJSONObject(i);
            Group group = new Group();
            group.name = g.getString("name");
            JSONArray kids = g.getJSONArray("children");
            for (int j = 0; j < kids.length(); j++) {
                JSONObject k = kids.getJSONObject(j);
                Label l = new Label();
                l.id = k.getInt("id");
                l.name = k.getString("name");
                l.icon = k.getString("icon");
                l.group = group.name;
                labels.put(l.id, l);
                group.labels.add(l);
            }
            d.groups.add(group);
        }

        // ~22 MB: stream it instead of building a JSONObject
        try (JsonReader r = new JsonReader(new InputStreamReader(net.open(API + "point/list" + q), "UTF-8"))) {
            r.beginObject();
            while (r.hasNext()) {
                if (!r.nextName().equals("data")) { r.skipValue(); continue; }
                r.beginObject();
                while (r.hasNext()) {
                    if (!r.nextName().equals("point_list")) { r.skipValue(); continue; }
                    r.beginArray();
                    while (r.hasNext()) {
                        int id = 0, labelId = 0;
                        double x = 0, y = 0;
                        r.beginObject();
                        while (r.hasNext()) {
                            switch (r.nextName()) {
                                case "id": id = r.nextInt(); break;
                                case "label_id": labelId = r.nextInt(); break;
                                case "x_pos": x = r.nextDouble(); break;
                                case "y_pos": y = r.nextDouble(); break;
                                default: r.skipValue();
                            }
                        }
                        r.endObject();
                        Label l = labels.get(labelId);
                        if (l != null) { l.points.add(new Pt(id, (float) (x + ox), (float) (y + oy), l)); d.total++; }
                    }
                    r.endArray();
                }
                r.endObject();
            }
        }
        if (d.total == 0) throw new Exception("không có điểm nào");

        for (Group g : d.groups) g.labels.removeIf(l -> l.points.isEmpty()); // labels with no points on this map
        d.groups.removeIf(g -> g.labels.isEmpty());
        return d;
    }
}
