package vn.gachawiki.map;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The map in a small window over the game: drag by its bar, resize by the corner, shrink to a bubble.
 * With the player's consent it also reads the minimap off the screen (Locator) to show where the character is;
 * pictures stay in memory and are dropped at once. It never touches the game itself.
 */
public class FloatService extends Service {
    // Handed over by MainActivity before it starts the service; both live in the same process.
    static MapData data;
    static Set<MapData.Label> shown = new HashSet<>();
    static Net.Images tiles, icons;
    static boolean hideDone;
    static float scale, centerX, centerY;

    WindowManager wm;
    WindowManager.LayoutParams lp;
    View window; // panel or bubble, whichever is on screen
    int panelW, panelH;
    MapView map;

    // Finding the player. worker owns reader and locator; the rest belongs to the main thread.
    static final int SHORT = 720; // the screen is read at this many pixels on its short side
    static final long EVERY = 700;
    MediaProjection projection;
    VirtualDisplay display;
    volatile ImageReader reader;
    Handler worker;
    static Locator locator;
    volatile Locator.Fix last;
    ImageView locate;
    View ring;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent != null && intent.hasExtra("grant") && wm != null) { capture(intent.getParcelableExtra("grant")); return START_NOT_STICKY; }
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("float", "Bản đồ nổi", NotificationManager.IMPORTANCE_LOW));
        foreground(false);
        if (data == null) { stopSelf(); return START_NOT_STICKY; }
        if (wm == null) {
            wm = getSystemService(WindowManager.class);
            panelW = Ui.dp(this, 300);
            panelH = Ui.dp(this, 220);
            // not focusable: touches outside the window, and the keyboard, still go to the game
            lp = new WindowManager.LayoutParams(panelW, panelH, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.LEFT;
            lp.x = lp.y = Ui.dp(this, 24);
        }
        showPanel();
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        stopCapture();
        if (ring != null) wm.removeView(ring);
        if (window != null) wm.removeView(window);
        super.onDestroy();
    }

    @Override public void onConfigurationChanged(Configuration c) { // the game turns the screen to landscape
        super.onConfigurationChanged(c);
        if (window == null) return;
        lp.x = Integer.MAX_VALUE / 2; // dock right: the minimap is top left
        place();
        if (projection != null) worker.post(this::sizeCapture);
    }

    void foreground(boolean capturing) {
        Notification n = new Notification.Builder(this, "float").setSmallIcon(R.drawable.ic_map).setContentTitle("Bản đồ đang nổi")
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE)).build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE | (capturing ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION : 0));
        else if (Build.VERSION.SDK_INT >= 29 && capturing) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        else startForeground(1, n);
    }

    void swap(View next, int w, int h) {
        if (window != null) wm.removeView(window);
        window = next;
        lp.width = w;
        lp.height = h;
        clamp();
        wm.addView(window, lp);
    }

    void clamp() {
        int sw = getResources().getDisplayMetrics().widthPixels, sh = getResources().getDisplayMetrics().heightPixels;
        if (window instanceof LinearLayout) { // the panel, not the bubble
            lp.width = Math.max(lp.width, Ui.dp(this, 230));
            lp.height = Math.max(lp.height, Ui.dp(this, 150));
        }
        lp.width = Math.min(lp.width, sw);
        lp.height = Math.min(lp.height, sh);
        lp.x = Math.max(0, Math.min(lp.x, sw - lp.width));
        lp.y = Math.max(0, Math.min(lp.y, sh - lp.height));
    }

    void place() {
        clamp();
        wm.updateViewLayout(window, lp);
    }

    void showPanel() {
        Context c = new ContextThemeWrapper(this, R.style.AppTheme);
        map = new MapView(c, null);
        map.data = data;
        map.shown.addAll(shown);
        map.done = MainActivity.done;
        map.hideDone = hideDone;
        map.tiles = tiles;
        map.icons = icons;
        map.scale = scale;
        map.onTap = p -> {
            MainActivity.toggleDone(this, p);
            map.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            map.invalidate();
        };
        map.offX = centerX - panelW / scale / 2;
        map.offY = centerY - panelH / scale / 2;
        if (last != null) { map.meX = last.x; map.meY = last.y; }
        locate = button(c, R.drawable.ic_target, "Vị trí của tôi", () -> {
            if (projection == null) startActivity(new Intent(this, CaptureActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            else if (last != null) { map.follow = true; map.center(last.x, last.y); }
        });
        locate.setOnLongClickListener(v -> { if (projection != null) showRing(); return true; }); // line the ring up again
        if (data.mapId != 2) locate.setVisibility(View.GONE); // the locator knows Teyvat only
        paintLocate();
        swap(panel(c, map, locate, new Drag(lp, this::place, false, null), new Drag(lp, this::place, true, null), () -> {
            remember(map);
            showBubble();
        }, this::stopSelf), panelW, panelH);
    }

    void remember(MapView map) {
        shown = new HashSet<>(map.shown);
        scale = map.scale;
        centerX = map.offX + map.getWidth() / map.scale / 2;
        centerY = map.offY + map.getHeight() / map.scale / 2;
        panelW = lp.width;
        panelH = lp.height;
    }

    void showBubble() {
        ImageView b = new ImageView(this);
        b.setImageResource(R.drawable.ic_map);
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setBackground(Ui.round(this, 0xE6121214, 26));
        b.setContentDescription("Mở bản đồ");
        b.setOnTouchListener(new Drag(lp, this::place, false, this::showPanel));
        swap(b, Ui.dp(this, 52), Ui.dp(this, 52));
    }

    // ---- Vị trí ----------------------------------------------------------------------------------------

    void paintLocate() { // plain: off, amber: looking, green: found
        locate.setColorFilter(projection == null ? Ui.TEXT : last == null ? 0xFFE0B552 : Ui.GREEN);
    }

    DisplayMetrics screen() {
        DisplayMetrics m = new DisplayMetrics();
        getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(m);
        return m;
    }

    void capture(Intent grant) {
        foreground(true); // Android 14 wants the service type before the projection
        projection = getSystemService(MediaProjectionManager.class).getMediaProjection(android.app.Activity.RESULT_OK, grant);
        HandlerThread t = new HandlerThread("locate");
        t.start();
        worker = new Handler(t.getLooper());
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { stopCapture(); } // also when the player stops it from the status bar
        }, new Handler(getMainLooper()));
        worker.post(this::sizeCapture);
        map.follow = true;
        paintLocate();
        if (getSharedPreferences("map", MODE_PRIVATE).contains("ringR")) worker.postDelayed(this::look, EVERY); else showRing();
    }

    void sizeCapture() {
        MediaProjection p = projection;
        if (p == null) return;
        DisplayMetrics m = screen();
        float k = (float) SHORT / Math.min(m.widthPixels, m.heightPixels);
        int w = Math.round(m.widthPixels * k), h = Math.round(m.heightPixels * k);
        ImageReader old = reader;
        if (old != null && old.getWidth() == w) return;
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
        if (display == null) {
            display = p.createVirtualDisplay("minimap", w, h, m.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, null);
        } else {
            display.resize(w, h, m.densityDpi);
            display.setSurface(reader.getSurface());
            old.close();
        }
    }

    void stopCapture() {
        if (projection == null) return;
        MediaProjection p = projection;
        projection = null;
        worker.removeCallbacksAndMessages(null);
        worker.post(() -> {
            if (display != null) display.release();
            if (reader != null) reader.close();
            display = null;
            reader = null;
            worker.getLooper().quitSafely();
        });
        p.stop();
        last = null;
        misses = 0;
        if (locate != null) paintLocate();
    }

    int misses;

    /** One look at the minimap, on the worker. Follows from the last fix; when lost, tries where the map is centred, then everywhere. */
    void look() {
        if (projection == null) return;
        long wait = EVERY;
        try {
            int[] mini = minimap();
            if (mini != null) {
                int size = (int) Math.sqrt(mini.length);
                if (locator == null) locator = new Locator(FloatService::tile, data.width, data.height);
                Locator.Fix f = last, seen;
                if (f != null) {
                    seen = locator.around(mini, size, f.x, f.y, Math.min(300, 100 + misses * 30));
                    misses = seen == null ? misses + 1 : 0;
                    if (seen == null && misses < 15) seen = f; // a menu or a cave: stay put for ten seconds
                } else {
                    MapView m = map;
                    seen = locator.hint(mini, size, m.offX + m.getWidth() / m.scale / 2, m.offY + m.getHeight() / m.scale / 2);
                    if (seen == null) seen = locator.find(mini, size);
                    misses = 0;
                    if (seen == null) wait = 4000; // searching the whole map is heavy; do not cook the phone
                }
                Locator.Fix now = seen;
                if (projection == null) return;
                last = now;
                new Handler(getMainLooper()).post(() -> {
                    if (projection == null) return;
                    if (now != null) map.setMe(now.x, now.y);
                    paintLocate();
                });
            }
        } catch (Exception e) { // a frame lost while the screen turns; the next one will do
            android.util.Log.w("locate", e);
        }
        if (projection != null) worker.postDelayed(this::look, wait);
    }

    /** The square around the ring from the newest frame, 0xRRGGBB; null when there is no new frame. */
    int[] minimap() {
        SharedPreferences p = getSharedPreferences("map", MODE_PRIVATE);
        ImageReader r = reader;
        if (r == null || r.getWidth() < r.getHeight()) return null; // the game runs in landscape
        try (Image img = r.acquireLatestImage()) {
            if (img == null) return null;
            Image.Plane plane = img.getPlanes()[0];
            return crop(plane.getBuffer(), plane.getRowStride(), plane.getPixelStride(), img.getWidth(), img.getHeight(),
                    p.getFloat("ringX", 0) * SHORT, p.getFloat("ringY", 0) * SHORT, p.getFloat("ringR", 0) * SHORT);
        }
    }

    static int[] crop(ByteBuffer b, int rowStride, int pixelStride, int w, int h, float cx, float cy, float r) {
        int size = Math.round(2 * r) | 1, x0 = Math.round(cx) - size / 2, y0 = Math.round(cy) - size / 2;
        int[] out = new int[size * size];
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            int sx = x0 + x, sy = y0 + y;
            if (sx < 0 || sy < 0 || sx >= w || sy >= h) continue;
            int i = sy * rowStride + sx * pixelStride;
            out[y * size + x] = (b.get(i) & 255) << 16 | (b.get(i + 1) & 255) << 8 | b.get(i + 2) & 255;
        }
        return out;
    }

    static int[] tile(int z, int x, int y) {
        try (InputStream in = Net.open(data.tileUrl(z, x, y))) {
            Bitmap b = BitmapFactory.decodeStream(in);
            int[] p = new int[256 * 256];
            b.getPixels(p, 0, 256, 0, 0, Math.min(256, b.getWidth()), Math.min(256, b.getHeight()));
            return p;
        } catch (Exception e) {
            return null;
        }
    }

    /** A ring to lay over the game's minimap once, because its place differs from phone to phone. Tap it when it fits. */
    void showRing() {
        if (ring != null) return;
        DisplayMetrics m = screen();
        SharedPreferences p = getSharedPreferences("map", MODE_PRIVATE);
        int side = Math.min(m.widthPixels, m.heightPixels);
        // defaults measured on the store screenshots, as parts of the screen's short side
        float r = p.getFloat("ringR", 0.12f) * side;
        WindowManager.LayoutParams rp = new WindowManager.LayoutParams(Math.round(2 * r), Math.round(2 * r), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        if (Build.VERSION.SDK_INT >= 28) rp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        rp.gravity = Gravity.TOP | Gravity.LEFT;
        rp.x = Math.round(p.getFloat("ringX", 0.19f) * side - r);
        rp.y = Math.round(p.getFloat("ringY", 0.146f) * side - r);
        Runnable place = () -> {
            rp.width = rp.height = Math.max(Ui.dp(this, 60), rp.width); // stays round
            wm.updateViewLayout(ring, rp);
        };
        ring = ringView(this, new Drag(rp, place, false, () -> {
            int[] at = new int[2];
            ring.getLocationOnScreen(at); // real screen position, whatever the cutout did to the window
            float half = ring.getWidth() / 2f;
            p.edit().putFloat("ringX", (at[0] + half) / side).putFloat("ringY", (at[1] + half) / side).putFloat("ringR", half / side).apply();
            wm.removeView(ring);
            ring = null;
            last = null;
            worker.removeCallbacksAndMessages(null);
            worker.postDelayed(this::look, EVERY);
        }), new Drag(rp, place, true, null));
        wm.addView(ring, rp);
        android.widget.Toast.makeText(this, "Kéo vòng tròn khớp minimap rồi chạm ✓", android.widget.Toast.LENGTH_LONG).show();
    }

    static View ringView(Context c, View.OnTouchListener move, View.OnTouchListener resize) {
        FrameLayout f = new FrameLayout(c);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0x22FFFFFF);
        g.setStroke(Ui.dp(c, 2), Ui.GREEN);
        f.setBackground(g);
        android.widget.TextView ok = Ui.text(c, "✓", 22, Ui.BG, true);
        ok.setGravity(Gravity.CENTER);
        ok.setBackground(Ui.round(c, Ui.GREEN, 20));
        f.addView(ok, new FrameLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40), Gravity.CENTER));
        f.setContentDescription("Khớp vòng tròn với minimap rồi chạm");
        f.setOnTouchListener(move);
        ImageView corner = button(c, R.drawable.ic_resize, "Đổi cỡ", null);
        corner.setBackground(Ui.round(c, 0xCC121214, 16));
        corner.setOnTouchListener(resize);
        f.addView(corner, new FrameLayout.LayoutParams(Ui.dp(c, 32), Ui.dp(c, 32), Gravity.BOTTOM | Gravity.END));
        return f;
    }

    /** Moves (or resizes) the window with the finger; a touch that never moved is a tap. */
    static class Drag implements View.OnTouchListener {
        final WindowManager.LayoutParams lp;
        final Runnable place;
        final boolean resize;
        final Runnable tap;
        float downX, downY;
        int a, b;
        boolean moved;

        Drag(WindowManager.LayoutParams lp, Runnable place, boolean resize, Runnable tap) {
            this.lp = lp;
            this.place = place;
            this.resize = resize;
            this.tap = tap;
        }

        @Override public boolean onTouch(View v, MotionEvent e) {
            float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    a = resize ? lp.width : lp.x;
                    b = resize ? lp.height : lp.y;
                    moved = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!moved && Math.hypot(dx, dy) < ViewConfiguration.get(v.getContext()).getScaledTouchSlop()) break;
                    moved = true;
                    if (resize) {
                        lp.width = a + (int) dx;
                        lp.height = b + (int) dy;
                    } else {
                        lp.x = a + (int) dx;
                        lp.y = b + (int) dy;
                    }
                    place.run();
                    break;
                case MotionEvent.ACTION_UP:
                    if (!moved && tap != null) tap.run();
            }
            return true;
        }
    }

    /** Bar (grip, locate, pick, shrink, close) over the map; "pick" swaps the map for a wall of icons. */
    static View panel(Context c, MapView map, View locate, View.OnTouchListener move, View.OnTouchListener resize, Runnable shrink, Runnable close) {
        GridView pick = new GridView(c);
        List<MapData.Label> labels = new ArrayList<>();
        for (MapData.Group g : map.data.groups) labels.addAll(g.labels);
        BaseAdapter adapter = new BaseAdapter() {
            public int getCount() { return labels.size(); }
            public Object getItem(int i) { return labels.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View v, ViewGroup parent) {
                ImageView img = v == null ? new ImageView(c) : (ImageView) v;
                boolean on = map.shown.contains(labels.get(i));
                img.setLayoutParams(new GridView.LayoutParams(Ui.FILL, Ui.dp(c, 44)));
                img.setPadding(Ui.dp(c, 5), Ui.dp(c, 5), Ui.dp(c, 5), Ui.dp(c, 5));
                img.setBackground(on ? Ui.round(c, 0xFF4A4A50, 10) : null);
                img.setContentDescription(labels.get(i).name);
                img.setSelected(on);
                Ui.load(img, map.icons, labels.get(i).icon);
                return img;
            }
        };
        pick.setNumColumns(GridView.AUTO_FIT);
        pick.setColumnWidth(Ui.dp(c, 44));
        pick.setHorizontalSpacing(Ui.dp(c, 2));
        pick.setVerticalSpacing(Ui.dp(c, 2));
        pick.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6), Ui.dp(c, 4));
        pick.setBackgroundColor(Ui.BG);
        pick.setVisibility(View.GONE);
        pick.setAdapter(adapter);
        pick.setOnItemClickListener((p, v, i, id) -> {
            if (!map.shown.remove(labels.get(i))) map.shown.add(labels.get(i));
            adapter.notifyDataSetChanged();
            map.invalidate();
        });

        LinearLayout bar = Ui.row(c);
        View grip = new View(c);
        grip.setBackground(Ui.round(c, 0xFF6A6A70, 2));
        FrameLayout handle = new FrameLayout(c);
        FrameLayout.LayoutParams gp = new FrameLayout.LayoutParams(Ui.dp(c, 36), Ui.dp(c, 4), Gravity.CENTER_VERTICAL);
        gp.leftMargin = Ui.dp(c, 14);
        handle.addView(grip, gp);
        handle.setOnTouchListener(move);
        bar.addView(handle, new LinearLayout.LayoutParams(0, Ui.FILL, 1));
        ImageView corner = button(c, R.drawable.ic_resize, "Đổi cỡ", null);
        ImageView pickButton = button(c, R.drawable.ic_grid, "Chọn thứ cần tìm", null);
        pickButton.setOnClickListener(v -> {
            boolean open = pick.getVisibility() != View.VISIBLE;
            pick.setVisibility(open ? View.VISIBLE : View.GONE);
            corner.setVisibility(open ? View.GONE : View.VISIBLE);
            for (int i = 0; open && i < labels.size(); i++) if (map.shown.contains(labels.get(i))) { pick.setSelection(i); break; }
            pickButton.setImageResource(open ? R.drawable.ic_map : R.drawable.ic_grid);
        });
        bar.addView(locate);
        bar.addView(pickButton);
        bar.addView(button(c, R.drawable.ic_minus, "Thu nhỏ", shrink));
        bar.addView(button(c, R.drawable.ic_close, "Đóng", close));

        FrameLayout body = new FrameLayout(c);
        body.addView(map);
        body.addView(pick);
        corner.setOnTouchListener(resize);
        body.addView(corner, new FrameLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40), Gravity.BOTTOM | Gravity.END));

        LinearLayout root = Ui.column(c);
        root.setBackgroundColor(Ui.BG);
        root.addView(bar, new LinearLayout.LayoutParams(Ui.FILL, Ui.dp(c, 40)));
        root.addView(body, new LinearLayout.LayoutParams(Ui.FILL, 0, 1));
        Ui.clip(root, 14);
        return root;
    }

    static ImageView button(Context c, int icon, String what, Runnable click) {
        ImageView b = new ImageView(c);
        b.setImageResource(icon);
        b.setColorFilter(Ui.TEXT);
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setContentDescription(what);
        b.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(c, 44), Ui.FILL));
        if (click != null) b.setOnClickListener(v -> click.run());
        return b;
    }
}
