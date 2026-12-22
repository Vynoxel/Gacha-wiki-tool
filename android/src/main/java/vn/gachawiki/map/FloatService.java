package vn.gachawiki.map;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.os.IBinder;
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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The map in a small window over the game: drag by its bar, resize by the corner, shrink to a bubble. */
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

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("float", "Bản đồ nổi", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "float").setSmallIcon(R.drawable.ic_map).setContentTitle("Bản đồ đang nổi")
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE)).build());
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
        if (window != null) wm.removeView(window);
        super.onDestroy();
    }

    @Override public void onConfigurationChanged(Configuration c) { // the game turns the screen to landscape
        super.onConfigurationChanged(c);
        if (window != null) place();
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
        MapView map = new MapView(c, null);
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
        swap(panel(c, map, new Drag(false, null), new Drag(true, null), () -> {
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
        b.setOnTouchListener(new Drag(false, this::showPanel));
        swap(b, Ui.dp(this, 52), Ui.dp(this, 52));
    }

    /** Moves (or resizes) the window with the finger; a touch that never moved is a tap. */
    class Drag implements View.OnTouchListener {
        final boolean resize;
        final Runnable tap;
        float downX, downY;
        int a, b;
        boolean moved;

        Drag(boolean resize, Runnable tap) { this.resize = resize; this.tap = tap; }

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
                        lp.width = Math.max(Ui.dp(v.getContext(), 200), a + (int) dx);
                        lp.height = Math.max(Ui.dp(v.getContext(), 150), b + (int) dy);
                    } else {
                        lp.x = a + (int) dx;
                        lp.y = b + (int) dy;
                    }
                    place();
                    break;
                case MotionEvent.ACTION_UP:
                    if (!moved && tap != null) tap.run();
            }
            return true;
        }
    }

    /** Bar (grip, pick, shrink, close) over the map; "pick" swaps the map for a wall of icons. */
    static View panel(Context c, MapView map, View.OnTouchListener move, View.OnTouchListener resize, Runnable shrink, Runnable close) {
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
