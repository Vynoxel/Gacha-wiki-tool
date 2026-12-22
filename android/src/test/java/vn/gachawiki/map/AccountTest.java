package vn.gachawiki.map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.webkit.CookieManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.concurrent.TimeUnit;

/** Answers here are made up in the shape HoYoLAB is known to use; a real session cannot be tested without someone's account. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AccountTest {
    static final String CARDS = "{\"retcode\":0,\"data\":{\"list\":[{\"game_id\":6,\"game_role_id\":\"1\",\"level\":70},"
            + "{\"game_id\":2,\"game_role_id\":\"600000001\",\"level\":12},{\"game_id\":2,\"game_role_id\":\"800000001\",\"level\":58}]}}";
    static final String LIST = "{\"retcode\":0,\"data\":{\"list\":[{\"id\":10000023,\"level\":90},{\"id\":10000032,\"level\":80}]}}";
    static final String DAILY = "{\"retcode\":0,\"data\":{\"current_resin\":152,\"max_resin\":200,\"resin_recovery_time\":\"23040\",\"finished_task_num\":4,"
            + "\"total_task_num\":4,\"current_home_coin\":1800,\"max_home_coin\":2400,\"expeditions\":[{\"status\":\"Finished\"},{\"status\":\"Ongoing\"}]}}";

    static Hoyolab.Http fake(String list, String daily) {
        return (url, body) -> {
            assertTrue(url, url.startsWith(Hoyolab.HOST));
            if (url.contains("getGameRecordCard")) return CARDS;
            if (url.contains("character/list")) { assertTrue(body, body.contains("os_asia") && body.contains("800000001")); return list; }
            assertTrue(url, url.endsWith("dailyNote?server=os_asia&role_id=800000001"));
            return daily;
        };
    }

    @Test public void readsTheMostPlayedGenshinAccount() throws Exception {
        Hoyolab.Account a = Hoyolab.load(fake(LIST, DAILY), "1");
        assertEquals("800000001", a.uid);
        assertEquals(Integer.valueOf(90), a.characters.get(10000023));
        assertEquals(152, a.daily.getInt("current_resin"));
        assertEquals("", a.warning);
    }

    @Test public void keepsTheRosterWhenDailyNotesAreRefused() throws Exception {
        Hoyolab.Account a = Hoyolab.load(fake(LIST, "{\"retcode\":1034,\"message\":\"\",\"data\":null}"), "1");
        assertEquals(2, a.characters.size());
        assertNull(a.daily);
        assertTrue(a.warning.contains("xác minh"));
    }

    @Test public void signsAndRoutesRequests() throws Exception {
        String[] p = Hoyolab.ds(1700000000, "abcdef").split(",");
        assertEquals("1700000000", p[0]);
        assertEquals("abcdef", p[1]);
        assertTrue(p[2], p[2].matches("[0-9a-f]{32}"));
        assertEquals("os_asia", Hoyolab.region("1800000001")); // 10 digits
        assertEquals("os_euro", Hoyolab.region("700000001"));
        assertEquals("42", Hoyolab.user("a=b; ltuid_v2=42; ltoken_v2=x"));
    }

    @Test public void loginClosesOnceSignedInAndLogoutForgets() {
        LoginActivity login = Robolectric.buildActivity(LoginActivity.class).setup().get();
        assertEquals("https://www.hoyolab.com/home", shadowOf(login.web).getLastLoadedUrl());
        shadowOf(Looper.getMainLooper()).idleFor(3, TimeUnit.SECONDS);
        assertFalse(login.isFinishing());
        CookieManager.getInstance().setCookie(Hoyolab.HOST, "ltoken_v2=x");
        CookieManager.getInstance().setCookie(Hoyolab.HOST, "ltuid_v2=42");
        assertNotNull(Hoyolab.session());
        shadowOf(Looper.getMainLooper()).idleFor(3, TimeUnit.SECONDS);
        assertTrue(login.isFinishing());
        assertEquals(Activity.RESULT_OK, shadowOf(login).getResultCode());
        Hoyolab.logout();
        assertNull(Hoyolab.session());
    }

    @Test public void signedOutAppOffersLogin() {
        MainActivity app = Robolectric.buildActivity(MainActivity.class).setup().get();
        android.widget.TextView go = app.findViewById(R.id.loginGo);
        assertEquals("Đăng nhập HoYoLAB", go.getText().toString());
        app.findViewById(R.id.loginGo).performClick();
        assertEquals(LoginActivity.class.getName(), shadowOf(app).getNextStartedActivity().getComponent().getClassName());

        CookieManager.getInstance().setCookie(Hoyolab.HOST, "ltoken_v2=x");
        CookieManager.getInstance().setCookie(Hoyolab.HOST, "ltuid_v2=42");
        app.paintLogin(true);
        go.performClick(); // now it signs out, whatever HoYoLAB answered before
        assertNull(Hoyolab.session());
        assertEquals("Đăng nhập HoYoLAB", go.getText().toString());
    }
}
