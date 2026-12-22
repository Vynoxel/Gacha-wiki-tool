package vn.gachawiki.map;

import android.webkit.CookieManager;
import android.webkit.WebStorage;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * The player's own account, as HoYoLAB's Battle Chronicle shows it. Unofficial API, private use.
 * The session is the cookie HoYoLAB's own login page left in this app's WebView store: it is never copied elsewhere,
 * logged, or sent to any host but HOST.
 */
final class Hoyolab {
    static final String HOST = "https://sg-public-api.hoyolab.com/event/game_record";
    private static final String SALT = "6s25p5ox5y14umn1p61aqyyvbvvl3lrt"; // same for everyone: HoYoLAB's overseas web client

    static final class Account {
        String uid;
        final Map<Integer, Integer> characters = new HashMap<>(); // id -> level, the whole roster
        JSONObject daily; // resin, commissions...; null when it could not be read
        String warning = ""; // why something is missing
    }

    /** Carries HoYoLAB's code so the app can say what to do about it. */
    static final class ApiError extends Exception {
        final int code;
        ApiError(int code, String m) { super(m); this.code = code; }

        String advice() {
            switch (code) {
                case 10001: case -100: return "Phiên đăng nhập đã hết hạn. Đăng nhập lại nhé.";
                case 10102: return "Bật \"Thành Tích Chiến\" và ghi chú thời gian thực trong cài đặt HoYoLAB.";
                case 10101: return "HoYoLAB báo đã hỏi quá 30 lần hôm nay.";
                case 1034: case 5003: return "HoYoLAB đòi xác minh. Mở app HoYoLAB, vào Thành Tích Chiến một lần rồi thử lại.";
                default: return "HoYoLAB: " + getMessage() + " (" + code + ")";
            }
        }
    }

    interface Http { String send(String url, String body) throws Exception; } // body null = GET

    static String session() {
        String c = CookieManager.getInstance().getCookie(HOST);
        return c != null && c.contains("ltoken") && !user(c).isEmpty() ? c : null;
    }

    static void logout() {
        CookieManager.getInstance().removeAllCookies(null);
        CookieManager.getInstance().flush();
        WebStorage.getInstance().deleteAllData();
    }

    static String user(String cookie) {
        for (String c : cookie.split(";\\s*")) if (c.startsWith("ltuid_v2=") || c.startsWith("ltuid=")) return c.substring(c.indexOf('=') + 1);
        return "";
    }

    static String region(String uid) {
        switch (uid.charAt(uid.length() - 9)) { // 10-digit UIDs put an extra digit in front
            case '6': return "os_usa";
            case '7': return "os_euro";
            case '8': return "os_asia";
            case '9': return "os_cht";
            default: throw new IllegalArgumentException("UID máy chủ Trung Quốc không dùng HoYoLAB");
        }
    }

    static String ds(long seconds, String random) throws Exception {
        StringBuilder h = new StringBuilder();
        for (byte b : MessageDigest.getInstance("MD5").digest(("salt=" + SALT + "&t=" + seconds + "&r=" + random).getBytes("UTF-8"))) h.append(String.format("%02x", b));
        return seconds + "," + random + "," + h;
    }

    static Http http(String cookie) {
        return (url, body) -> {
            StringBuilder r = new StringBuilder();
            for (int i = 0; i < 6; i++) r.append((char) ('a' + new Random().nextInt(26)));
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(false); // the cookie must not travel to another host
            c.setConnectTimeout(20000);
            c.setReadTimeout(20000);
            c.setRequestProperty("Cookie", cookie);
            c.setRequestProperty("DS", ds(System.currentTimeMillis() / 1000, r.toString()));
            c.setRequestProperty("x-rpc-app_version", "1.5.0");
            c.setRequestProperty("x-rpc-client_type", "5");
            c.setRequestProperty("x-rpc-language", "vi-vn");
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream o = c.getOutputStream()) { o.write(body.getBytes("UTF-8")); }
            }
            if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
            return Net.text(c.getInputStream());
        };
    }

    private static JSONObject call(Http http, String path, String body) throws Exception {
        JSONObject r = new JSONObject(http.send(HOST + path, body));
        if (r.optInt("retcode", -1) != 0) throw new ApiError(r.optInt("retcode", -1), r.optString("message"));
        return r.getJSONObject("data");
    }

    /** Role, then roster and daily notes; one of the last two failing does not lose the other. */
    static Account load(Http http, String user) throws Exception {
        Account a = new Account();
        JSONArray cards = call(http, "/card/wapi/getGameRecordCard?uid=" + user, null).optJSONArray("list");
        int best = -1;
        for (int i = 0; cards != null && i < cards.length(); i++) {
            JSONObject c = cards.getJSONObject(i);
            if (c.optInt("game_id") == 2 && c.optInt("level") > best) { // several servers: the most played one
                best = c.optInt("level");
                a.uid = c.optString("game_role_id");
            }
        }
        if (a.uid == null) throw new Exception("Tài khoản HoYoLAB này chưa có nhân vật Genshin");
        String role = "server=" + region(a.uid) + "&role_id=" + a.uid;
        try {
            JSONArray l = call(http, "/genshin/api/character/list", new JSONObject().put("server", region(a.uid)).put("role_id", a.uid).toString()).optJSONArray("list");
            for (int i = 0; l != null && i < l.length(); i++) a.characters.put(l.getJSONObject(i).getInt("id"), l.getJSONObject(i).optInt("level"));
        } catch (ApiError e) {
            a.warning = e.advice();
        }
        try {
            a.daily = call(http, "/genshin/api/dailyNote?" + role, null);
        } catch (ApiError e) {
            a.warning = e.advice();
        }
        return a;
    }
}
