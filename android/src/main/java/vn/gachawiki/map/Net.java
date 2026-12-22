package vn.gachawiki.map;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class Net {
    static final ExecutorService POOL = Executors.newFixedThreadPool(6);
    /** Created on first use, so loading Net (e.g. in unit tests) needs no main looper. */
    static final class Main { static final Handler H = new Handler(Looper.getMainLooper()); }

    static AssetManager assets; // offline pack (tools/build_offline.py); set by MainActivity

    /** Tiles and icons come from the offline pack when it has them; map data tries the network first so it stays fresh. */
    static InputStream open(String url) throws Exception {
        boolean live = url.startsWith(MapData.API);
        InputStream a = live ? null : asset(url);
        if (a != null) return a;
        try {
            return download(url);
        } catch (Exception e) {
            a = live ? asset(url) : null;
            if (a != null) return a;
            throw e;
        }
    }

    static String assetKey(String url) throws Exception {
        StringBuilder b = new StringBuilder("net/");
        for (byte x : MessageDigest.getInstance("SHA-1").digest(url.getBytes("UTF-8"))) b.append(String.format("%02x", x));
        return b.toString();
    }

    static InputStream asset(String url) {
        try {
            return assets == null ? null : assets.open(assetKey(url));
        } catch (Exception e) {
            return null; // not in the pack
        }
    }

    static InputStream download(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(60000);
        c.setRequestProperty("User-Agent", "GachaWikiTool/1.0 (Android)"); // Enka.Network asks clients to identify themselves
        if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
        return c.getInputStream();
    }

    static String text(String url) throws Exception { return text(open(url)); }

    static String text(InputStream from) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = from) {
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        }
        return out.toString("UTF-8");
    }

    /** API envelope {retcode, message, data} -> data. */
    static JSONObject json(InputStream in) throws Exception {
        JSONObject root = new JSONObject(text(in));
        if (root.getInt("retcode") != 0) throw new Exception(root.optString("message"));
        return root.getJSONObject("data");
    }

    /** Async bitmap cache. get() runs on the main thread only. */
    static class Images {
        final LruCache<String, Bitmap> cache;
        final Map<String, List<Runnable>> pending = new HashMap<>(); // url -> everyone waiting for it
        final int sizePx; // >0: scale to a square icon; 0: opaque map tiles; <0: keep as is

        Images(int maxKb, int sizePx) {
            this.sizePx = sizePx;
            cache = new LruCache<String, Bitmap>(maxKb) {
                @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount() / 1024; }
            };
        }

        Bitmap get(String url, Runnable onLoaded) {
            Bitmap b = cache.get(url);
            if (b != null) return b;
            List<Runnable> waiting = pending.get(url);
            if (waiting != null) {
                if (!waiting.contains(onLoaded)) waiting.add(onLoaded);
                return null;
            }
            pending.put(url, new ArrayList<>(Collections.singletonList(onLoaded)));
            // shortcut: FIFO queue, so tiles you panned past still download; switch to LIFO if panning feels slow
            POOL.execute(() -> {
                Bitmap bm = null;
                try (InputStream in = open(url)) {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    if (sizePx == 0) o.inPreferredConfig = Bitmap.Config.RGB_565; // tiles: half the memory
                    bm = BitmapFactory.decodeStream(in, null, o);
                    if (bm != null && sizePx > 0) bm = Bitmap.createScaledBitmap(bm, sizePx, sizePx, true);
                } catch (Exception ignored) { } // retried on next redraw
                Bitmap res = bm;
                Main.H.post(() -> {
                    List<Runnable> all = pending.remove(url);
                    if (res == null) return;
                    cache.put(url, res);
                    for (Runnable r : all) r.run();
                });
            });
            return null;
        }
    }
}
