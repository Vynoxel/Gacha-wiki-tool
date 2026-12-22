package vn.gachawiki.map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;
import android.os.Looper;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSettings;

/** Drives the real Activity and the floating-map Service. No network: map data is made up. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w800dp-h360dp-land") // a phone held the way the game is played
public class AppTest {
    MainActivity app;
    ActivityController<MainActivity> ctl;
    MapData.Pt point;

    @Before public void open() {
        ctl = Robolectric.buildActivity(MainActivity.class).setup();
        app = ctl.get();
        MainActivity.done.clear();
        MapData d = new MapData();
        d.width = d.height = 4096;
        d.minZoom = -4;
        d.version = "v";
        MapData.Group g = new MapData.Group();
        g.name = "Rương";
        MapData.Label l = new MapData.Label();
        l.name = "Rương Thường";
        l.icon = "";
        point = new MapData.Pt(7, 2000, 2000, l);
        l.points.add(point);
        g.labels.add(l);
        d.groups.add(g);
        app.loadSeq++; // ignore the real load
        app.data = d;
        app.map.data = d;
        app.map.shown.add(l);
        app.refreshSheet();
    }

    @Test public void everyTabAndDetailTabOpens() throws Exception {
        LinearLayout nav = app.findViewById(R.id.nav);
        for (int i = 0; i < nav.getChildCount(); i++) nav.getChildAt(i).performClick();
        app.wiki.show("characters");
        for (String who : new String[]{"Aether", "Xiangling", "Danica"})
            for (String tab : new String[]{"Build", "Đội hình", "Kỹ năng", "Nguyên liệu", "Hồ sơ"})
                assertNotNull(app.wiki.detailView(app.wiki.find("characters", who), "characters", tab, () -> { }));
        app.wiki.open(app.wiki.find("characters", "Furina"), "characters");
        app.wiki.open(app.wiki.find("artifacts", "Dấu Ấn Ngăn Cách"), "artifacts");
        app.settings();
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void asksForPermissionThenStartsTheFloatingMap() {
        ShadowSettings.setCanDrawOverlays(false);
        app.findViewById(R.id.floatGo).performClick();
        assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, shadowOf(app).getNextStartedActivity().getAction());
        assertNull(shadowOf(app).getNextStartedService());
        ShadowSettings.setCanDrawOverlays(true);
        ctl.pause().resume(); // back from Settings
        assertEquals(FloatService.class.getName(), shadowOf(app).getNextStartedService().getComponent().getClassName());
    }

    @Test public void floatingMapShrinksReopensTicksAndCloses() {
        ShadowSettings.setCanDrawOverlays(true);
        app.map.scale = 1;
        app.floatMap();
        ServiceController<FloatService> sc = Robolectric.buildService(FloatService.class, new Intent()).create().startCommand(0, 1);
        FloatService s = sc.get();
        View panel = s.window;
        ViewGroup bar = (ViewGroup) ((ViewGroup) panel).getChildAt(0);

        bar.getChildAt(1).performClick(); // icons
        bar.getChildAt(1).performClick(); // back to the map
        MapView map = (MapView) ((ViewGroup) ((ViewGroup) panel).getChildAt(1)).getChildAt(0);
        map.onTap.accept(point);
        assertTrue(MainActivity.done.contains("7"));
        map.onTap.accept(point);
        assertFalse(MainActivity.done.contains("7"));

        int x = s.lp.x;
        drag(bar.getChildAt(0), 60, 0);
        assertEquals(x + 60, s.lp.x);
        drag(bar.getChildAt(0), -9999, -9999); // never leaves the screen
        assertEquals(0, s.lp.x);

        bar.getChildAt(2).performClick(); // shrink
        assertTrue(s.window != panel);
        drag(s.window, 0, 0); // a tap opens it again
        assertTrue(s.window instanceof LinearLayout);
        ((ViewGroup) ((ViewGroup) s.window).getChildAt(0)).getChildAt(3).performClick(); // close
        assertTrue(shadowOf(s).isStoppedBySelf());
        sc.destroy();
    }

    static void drag(View v, float dx, float dy) {
        v.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 5, 5, 0));
        if (dx != 0 || dy != 0) v.dispatchTouchEvent(MotionEvent.obtain(0, 10, MotionEvent.ACTION_MOVE, 5 + dx, 5 + dy, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(0, 20, MotionEvent.ACTION_UP, 5 + dx, 5 + dy, 0));
    }
}
