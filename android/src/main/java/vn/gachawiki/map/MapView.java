package vn.gachawiki.map;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/** Tiled map with pan / pinch-zoom and marker icons. Coordinates: map pixels at tile zoom 0. */
public class MapView extends View {
    MapData data;
    Net.Images tiles, icons;
    final Set<MapData.Label> shown = new HashSet<>();
    Set<String> done = new HashSet<>();
    boolean hideDone;
    Consumer<MapData.Pt> onTap = p -> { };

    float meX = Float.NaN, meY; // the player, when known
    boolean follow; // keep the player in the middle until the map is dragged

    float scale = 1 / 16f, offX, offY; // screen px per map px; map px at the view's top-left
    final float iconPx = 28 * getResources().getDisplayMetrics().density;
    final Paint tilePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    final Paint iconPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint mePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final RectF rect = new RectF();
    final Runnable redraw = this::invalidate;

    final ScaleGestureDetector pinch = new ScaleGestureDetector(getContext(), new ScaleGestureDetector.SimpleOnScaleGestureListener() {
        @Override public boolean onScale(ScaleGestureDetector d) { zoomAt(d.getScaleFactor(), d.getFocusX(), d.getFocusY()); return true; }
    });
    final GestureDetector gestures = new GestureDetector(getContext(), new GestureDetector.SimpleOnGestureListener() {
        @Override public boolean onDown(MotionEvent e) { return true; }
        @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
            follow = false;
            offX += dx / scale; offY += dy / scale; invalidate(); return true;
        }
        @Override public boolean onDoubleTap(MotionEvent e) { zoomAt(2, e.getX(), e.getY()); return true; }
        @Override public boolean onSingleTapConfirmed(MotionEvent e) {
            MapData.Pt p = hit(e.getX(), e.getY());
            if (p != null) onTap.accept(p);
            return true;
        }
    });

    public MapView(Context c, AttributeSet a) {
        super(c, a);
        setBackgroundColor(Color.rgb(16, 23, 31)); // same as the empty sea around the tiles
        dotPaint.setColor(0xE6121214);
    }

    void setData(MapData d) {
        data = d;
        post(() -> { // cover the view once it has a size, no empty bands
            scale = Math.max(getWidth() / (float) d.width, getHeight() / (float) d.height);
            offX = (d.width - getWidth() / scale) / 2;
            offY = (d.height - getHeight() / scale) / 2;
            invalidate();
        });
    }

    void zoomAt(float factor, float fx, float fy) {
        float mx = offX + fx / scale, my = offY + fy / scale;
        float min = (float) Math.pow(2, data == null ? -5 : data.minZoom - 1);
        scale = Math.max(min, Math.min(4, scale * factor));
        offX = mx - fx / scale;
        offY = my - fy / scale;
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        pinch.onTouchEvent(e);
        if (!pinch.isInProgress()) gestures.onTouchEvent(e);
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        if (data == null) return;
        int z = Math.round((float) (Math.log(scale) / Math.log(2)));
        z = Math.max(data.minZoom, Math.min(data.maxZoom, z));
        if (z > data.minZoom) drawTiles(c, z - 1, false); // cached coarser tiles under the ones still loading
        drawTiles(c, z, true);

        // Pins grow with zoom, and pins that would cover each other are drawn once: zoom in to see them all.
        float size = pinPx();
        Set<Long> taken = new HashSet<>();
        for (MapData.Label l : shown) {
            Bitmap icon = icons.get(l.icon, redraw);
            for (MapData.Pt p : l.points) {
                boolean isDone = done.contains(String.valueOf(p.id));
                if (isDone && hideDone) continue;
                float sx = (p.x - offX) * scale, sy = (p.y - offY) * scale;
                if (sx < -iconPx || sy < -iconPx || sx > getWidth() + iconPx || sy > getHeight() + iconPx) continue;
                // cells are anchored to the map, so pins do not flicker while panning
                long cell = (long) Math.floor(p.x * scale / size) << 32 | ((long) Math.floor(p.y * scale / size) & 0xffffffffL);
                if (!taken.add(cell)) continue;
                dotPaint.setAlpha(isDone ? 90 : 230);
                c.drawCircle(sx, sy, size / 2, dotPaint);
                if (icon == null) continue;
                iconPaint.setAlpha(isDone ? 90 : 255);
                float half = size * 0.4f;
                rect.set(sx - half, sy - half, sx + half, sy + half);
                c.drawBitmap(icon, null, rect, iconPaint);
            }
        }
        if (!Float.isNaN(meX)) {
            float x = (meX - offX) * scale, y = (meY - offY) * scale, r = iconPx / 4;
            mePaint.setColor(0x55FFFFFF);
            c.drawCircle(x, y, r * 2.2f, mePaint);
            mePaint.setColor(Color.WHITE);
            c.drawCircle(x, y, r * 1.35f, mePaint);
            mePaint.setColor(0xFF1E88FF);
            c.drawCircle(x, y, r, mePaint);
        }
    }

    void setMe(float x, float y) {
        meX = x;
        meY = y;
        if (follow) center(x, y);
        invalidate();
    }

    void center(float x, float y) {
        offX = x - getWidth() / scale / 2;
        offY = y - getHeight() / scale / 2;
        invalidate();
    }

    /** 20dp zoomed out to 34dp zoomed in. */
    float pinPx() {
        double level = Math.log(scale) / Math.log(2); // tile zoom, about -4..1
        return iconPx * (float) Math.max(0.7, Math.min(1.2, 1.1 + level * 0.1));
    }

    void drawTiles(Canvas c, int z, boolean load) {
        float tileMap = (float) (256 / Math.pow(2, z)); // map px covered by one tile
        int maxX = (int) Math.ceil(data.width / tileMap) - 1, maxY = (int) Math.ceil(data.height / tileMap) - 1;
        int x0 = Math.max(0, (int) Math.floor(offX / tileMap)), x1 = Math.min(maxX, (int) Math.floor((offX + getWidth() / scale) / tileMap));
        int y0 = Math.max(0, (int) Math.floor(offY / tileMap)), y1 = Math.min(maxY, (int) Math.floor((offY + getHeight() / scale) / tileMap));
        for (int ty = y0; ty <= y1; ty++) {
            for (int tx = x0; tx <= x1; tx++) {
                String url = data.tileUrl(z, tx, ty);
                Bitmap b = load ? tiles.get(url, redraw) : tiles.cache.get(url);
                if (b == null) continue;
                rect.set((tx * tileMap - offX) * scale, (ty * tileMap - offY) * scale,
                        ((tx + 1) * tileMap - offX) * scale, ((ty + 1) * tileMap - offY) * scale);
                c.drawBitmap(b, null, rect, tilePaint);
            }
        }
    }

    MapData.Pt hit(float x, float y) {
        MapData.Pt best = null;
        float bestD = iconPx * iconPx; // within one icon width
        for (MapData.Label l : shown) {
            for (MapData.Pt p : l.points) {
                if (hideDone && done.contains(String.valueOf(p.id))) continue;
                float dx = (p.x - offX) * scale - x, dy = (p.y - offY) * scale - y, d = dx * dx + dy * dy;
                if (d < bestD) { bestD = d; best = p; }
            }
        }
        return best;
    }
}
