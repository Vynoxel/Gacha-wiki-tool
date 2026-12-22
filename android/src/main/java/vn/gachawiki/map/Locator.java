package vn.gachawiki.map;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * Finds the player on the Teyvat map from a picture of the in-game minimap, which is drawn from the same artwork, north up.
 * Masked, colour, normalised cross-correlation: the whole map at tile zoom -4, then the best places again at zoom -2.
 * Pure Java. Checked against real screenshots in LocatorTest.
 */
final class Locator {
    /** Pixels (0xRRGGBB) of one 256x256 map tile, or null when there is none. */
    interface Tiles { int[] get(int zoom, int x, int y); }

    /** x, y in map pixels (tile zoom 0), like MapData.Pt. */
    static final class Fix {
        final float x, y, score, radius;
        /** Better than 99% of wrong places score; the town picture is smaller, so chance matches score higher. */
        boolean trusted() { return score >= (radius == TOWN ? 0.62f : 0.45f); }

        Fix(float x, float y, float score, float radius) { this.x = x; this.y = y; this.score = score; this.radius = radius; }
    }

    /** Map pixels from the centre of the minimap to its ring: in the open world, and in towns, where the game zooms in. */
    static final float WORLD = 176, TOWN = 60;
    // Right answers lead the runner-up by 0.12 or more in the test shots, wrong ones by at most 0.04.
    static final float LEAD = 0.08f;
    private static final int COARSE = 16, FINE = 4; // map pixels per pixel at zoom -4 and -2

    private final Tiles tiles;
    private final int width, height; // of the coarse picture
    private int[] coarse;
    private final Map<Integer, int[]> fineTiles = new LinkedHashMap<Integer, int[]>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Integer, int[]> e) { return size() > 48; } // 48 * 256 KB
    };

    Locator(Tiles tiles, int mapWidth, int mapHeight) {
        this.tiles = tiles;
        width = mapWidth / COARSE;
        height = mapHeight / COARSE;
    }

    /** The minimap, scaled to a map resolution; only pixels between the player arrow and the soft rim count. */
    private static final class Patch {
        final int[] dx, dy;
        final float[] v; // r, g, b per pixel, zero mean per channel
        final float norm;
        final int half;

        Patch(int[] mini, int size, float radiusPx) { // radiusPx: ring radius wanted, in pixels of the map picture
            float scale = size / 2f / radiusPx, mid = (size - 1) / 2f;
            half = (int) Math.ceil(radiusPx * 0.87f);
            List<int[]> at = new ArrayList<>();
            for (int y = -half; y <= half; y++)
                for (int x = -half; x <= half; x++) {
                    double r = Math.hypot(x, y) / radiusPx;
                    if (r < 0.87 && r > 0.24) at.add(new int[]{x, y});
                }
            int n = at.size();
            dx = new int[n];
            dy = new int[n];
            v = new float[n * 3];
            float[] mean = new float[3];
            for (int i = 0; i < n; i++) {
                dx[i] = at.get(i)[0];
                dy[i] = at.get(i)[1];
                // average of the source pixels this one covers
                int x0 = clamp(Math.round(mid + (dx[i] - 0.5f) * scale), size), x1 = clamp(Math.round(mid + (dx[i] + 0.5f) * scale), size);
                int y0 = clamp(Math.round(mid + (dy[i] - 0.5f) * scale), size), y1 = clamp(Math.round(mid + (dy[i] + 0.5f) * scale), size);
                int r = 0, g = 0, b = 0, c = 0;
                for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
                    int p = mini[y * size + x];
                    r += p >> 16 & 255;
                    g += p >> 8 & 255;
                    b += p & 255;
                    c++;
                }
                mean[0] += v[i * 3] = (float) r / c;
                mean[1] += v[i * 3 + 1] = (float) g / c;
                mean[2] += v[i * 3 + 2] = (float) b / c;
            }
            float s = 0;
            for (int i = 0; i < v.length; i++) {
                v[i] -= mean[i % 3] / n;
                s += v[i] * v[i];
            }
            norm = (float) Math.sqrt(s);
        }

        static int clamp(int i, int size) { return Math.max(0, Math.min(size - 1, i)); }

        /** -1..1; -1 where the map is flat (open sea, void), which would match anything. */
        float at(int[] pic, int w, int cx, int cy) {
            float num = 0, sr = 0, sg = 0, sb = 0, sq = 0;
            int n = dx.length;
            for (int i = 0, j = 0; i < n; i++, j += 3) {
                int p = pic[(cy + dy[i]) * w + cx + dx[i]];
                float r = p >> 16 & 255, g = p >> 8 & 255, b = p & 255;
                num += v[j] * r + v[j + 1] * g + v[j + 2] * b;
                sr += r;
                sg += g;
                sb += b;
                sq += r * r + g * g + b * b;
            }
            float var = sq - (sr * sr + sg * sg + sb * sb) / n;
            return var < n * 3 * 25f || norm < 1 ? -1 : num / (norm * (float) Math.sqrt(var));
        }
    }

    /** Anywhere on the map, open world only (towns are too small at the coarse zoom). null when not sure. */
    Fix find(int[] mini, int size) {
        if (coarse == null) loadCoarse();
        Patch p = new Patch(mini, size, WORLD / COARSE);
        int h = p.half;
        float[] score = new float[width * height];
        java.util.Arrays.fill(score, -1);
        IntStream.range(h, height - h).parallel().forEach(y -> { for (int x = h; x < width - h; x++) score[y * width + x] = p.at(coarse, width, x, y); });
        List<Fix> found = new ArrayList<>();
        for (int k = 0; k < 12; k++) {
            int best = 0;
            for (int i = 1; i < score.length; i++) if (score[i] > score[best]) best = i;
            int bx = best % width, by = best / width;
            for (int y = Math.max(0, by - 8); y <= Math.min(height - 1, by + 8); y++)
                for (int x = Math.max(0, bx - 8); x <= Math.min(width - 1, bx + 8); x++) score[y * width + x] = -1;
            found.add(near(mini, size, (bx + 0.5f) * COARSE, (by + 0.5f) * COARSE, 24, WORLD));
        }
        return clearest(found);
    }

    /** Follow: within reach map pixels of the last fix. null when the minimap does not show this place (menus, caves). */
    Fix around(int[] mini, int size, float x, float y, float reach) {
        Fix a = near(mini, size, x, y, reach, WORLD), b = near(mini, size, x, y, reach, TOWN);
        Fix best = b.trusted() && b.score > a.score ? b : a;
        return best.trusted() ? best : null;
    }

    /** First fix near a hint: must stand out from the rest of the neighbourhood, for either zoom. */
    Fix hint(int[] mini, int size, float x, float y) {
        List<Fix> found = new ArrayList<>();
        for (float r : new float[]{WORLD, TOWN})
            for (int j = -2; j <= 2; j++) for (int i = -2; i <= 2; i++) found.add(near(mini, size, x + i * 160, y + j * 160, 80, r));
        return clearest(found);
    }

    private static Fix clearest(List<Fix> all) {
        Fix best = all.get(0);
        for (Fix f : all) if (f.score > best.score) best = f;
        float second = 0;
        for (Fix f : all) if (Math.hypot(f.x - best.x, f.y - best.y) > 100) second = Math.max(second, f.score);
        return best.trusted() && best.score - second >= LEAD ? best : null;
    }

    private Fix near(int[] mini, int size, float x, float y, float reach, float radius) {
        Patch p = new Patch(mini, size, radius / FINE);
        int r = Math.round(reach / FINE), cx = Math.round(x / FINE), cy = Math.round(y / FINE), m = r + p.half, w = 2 * m + 1;
        int[] pic = fine(cx - m, cy - m, w);
        float[][] rows = new float[2 * r + 1][];
        IntStream.range(0, rows.length).parallel().forEach(j -> {
            float[] b = {-1, 0}; // best score in this row, and where
            for (int i = 0; i <= 2 * r; i++) {
                float s = p.at(pic, w, p.half + i, p.half + j);
                if (s > b[0]) { b[0] = s; b[1] = i; }
            }
            rows[j] = b;
        });
        int best = 0;
        for (int j = 1; j < rows.length; j++) if (rows[j][0] > rows[best][0]) best = j;
        return new Fix((cx - r + rows[best][1] + 0.5f) * FINE, (cy - r + best + 0.5f) * FINE, rows[best][0], radius);
    }

    private void loadCoarse() {
        int[] pic = new int[width * height];
        for (int ty = 0; ty * 256 < height; ty++) for (int tx = 0; tx * 256 < width; tx++) paste(tiles.get(-4, tx, ty), tx * 256, ty * 256, pic, width, height);
        coarse = pic;
    }

    private int[] fine(int x0, int y0, int w) {
        int[] pic = new int[w * w];
        for (int ty = Math.floorDiv(y0, 256); ty * 256 < y0 + w; ty++)
            for (int tx = Math.floorDiv(x0, 256); tx * 256 < x0 + w; tx++) {
                if (tx < 0 || ty < 0 || tx * 256 * FINE >= width * COARSE || ty * 256 * FINE >= height * COARSE) continue;
                int key = ty * 1000 + tx;
                int[] t = fineTiles.get(key);
                if (t == null) { t = tiles.get(-2, tx, ty); if (t != null) fineTiles.put(key, t); }
                paste(t, tx * 256 - x0, ty * 256 - y0, pic, w, w);
            }
        return pic;
    }

    private static void paste(int[] tile, int x0, int y0, int[] pic, int w, int h) {
        if (tile == null) return;
        for (int y = Math.max(0, -y0); y < 256 && y0 + y < h; y++) {
            int from = Math.max(0, -x0), to = Math.min(256, w - x0);
            if (to > from) System.arraycopy(tile, y * 256 + from, pic, (y0 + y) * w + x0 + from, to - from);
        }
    }
}
