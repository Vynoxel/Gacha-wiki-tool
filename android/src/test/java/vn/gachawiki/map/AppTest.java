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

        bar.getChildAt(2).performClick(); // icons
        bar.getChildAt(2).performClick(); // back to the map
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

        bar.getChildAt(3).performClick(); // shrink
        assertTrue(s.window != panel);
        s.onConfigurationChanged(app.getResources().getConfiguration());
        drag(s.window, 0, 0); // a tap opens it again
        assertTrue(s.window instanceof LinearLayout);
        ((ViewGroup) ((ViewGroup) s.window).getChildAt(0)).getChildAt(4).performClick(); // close
        assertTrue(shadowOf(s).isStoppedBySelf());
        sc.destroy();
    }

    @Test public void askingForThePositionOpensTheScreenQuestionAndTheRingIsSaved() {
        ShadowSettings.setCanDrawOverlays(true);
        app.data.mapId = 2;
        app.floatMap();
        FloatService s = Robolectric.buildService(FloatService.class, new Intent()).create().startCommand(0, 1).get();
        s.locate.performClick();
        assertEquals(CaptureActivity.class.getName(), shadowOf(s).getNextStartedActivity().getComponent().getClassName());

        CaptureActivity ask = Robolectric.buildActivity(CaptureActivity.class).setup().get();
        Intent question = shadowOf(ask).getNextStartedActivityForResult().intent; // Android's own dialog
        shadowOf(ask).receiveResult(question, android.app.Activity.RESULT_CANCELED, null);
        assertTrue(ask.isFinishing());

        s.worker = new android.os.Handler(Looper.getMainLooper());
        s.showRing();
        s.ring.measure(View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        s.ring.layout(0, 0, 200, 200);
        drag(s.ring, 0, 0);
        assertNull(s.ring);
        assertTrue(app.prefs.getFloat("ringR", 0) > 0);
    }

    @Test public void cropsTheRingOutOfAFrame() {
        int w = 40, h = 20, stride = w * 4 + 16; // rows are padded, as on real devices
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(stride * h);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { b.put(y * stride + x * 4, (byte) x); b.put(y * stride + x * 4 + 1, (byte) y); }
        int[] c = FloatService.crop(b, stride, 4, w, h, 10, 8, 3); // 7x7 around (10, 8)
        assertEquals(49, c.length);
        assertEquals(10 << 16 | 8 << 8, c[24]);
        assertEquals(7 << 16 | 5 << 8, c[0]);
        assertEquals(0, FloatService.crop(b, stride, 4, w, h, 0, 0, 3)[0]); // off screen
    }

    @Test public void showsTheAccountFromEnka() throws Exception {
        org.json.JSONObject p = new org.json.JSONObject(new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("src/test/resources/enka.json")), "UTF-8"));
        app.wiki.setProfile(p);
        app.renderTeams("", 0);
        for (int i = 0; i < p.getJSONArray("avatarInfoList").length(); i++)
            assertNotNull(app.wiki.detailView(app.wiki.character(p.getJSONArray("avatarInfoList").getJSONObject(i).getInt("avatarId")), "characters", WikiPage.MINE, () -> { }));
        app.wiki.setProfile(new org.json.JSONObject("{\"playerInfo\":{\"nickname\":\"x\",\"level\":5}}")); // new player, nothing shown
        app.renderTeams("", 0);
        assertEquals("Tỷ lệ bạo 31.1%", WikiPage.prop("FIGHT_PROP_CRITICAL", 31.1));
        assertEquals("Tấn công 11.1%", WikiPage.prop("FIGHT_PROP_ATTACK_PERCENT", 11.1));
        assertEquals("HP 4780", WikiPage.prop("FIGHT_PROP_HP", 4780));
    }

    static void drag(View v, float dx, float dy) {
        v.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 5, 5, 0));
        if (dx != 0 || dy != 0) v.dispatchTouchEvent(MotionEvent.obtain(0, 10, MotionEvent.ACTION_MOVE, 5 + dx, 5 + dy, 0));
        v.dispatchTouchEvent(MotionEvent.obtain(0, 20, MotionEvent.ACTION_UP, 5 + dx, 5 + dy, 0));
    }
}
