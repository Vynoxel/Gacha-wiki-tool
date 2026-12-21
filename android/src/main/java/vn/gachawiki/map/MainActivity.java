package vn.gachawiki.map;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Same job as server.py: serves web/index.html and proxies the HoYoLAB map API (which sends no CORS headers). */
public class MainActivity extends Activity {
    static final String HOST = "app.local"; // fake origin; never hits the network
    static final String API = "https://sg-public-api-static.hoyolab.com/common/map_user/ys_obc/v1/map/";
    static final List<String> ALLOWED = Arrays.asList("label/tree", "point/list", "info");
    static final Map<String, byte[]> cache = new HashMap<>(); // shortcut: lives until the app process dies

    WebView web;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true); // localStorage keeps the "collected" marks
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                return HOST.equals(u.getHost()) ? serve(u) : null;
            }
        });
        setContentView(web);
        if (state != null) web.restoreState(state);
        else web.loadUrl("https://" + HOST + "/index.html");
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    WebResourceResponse serve(Uri u) {
        String path = u.getPath() == null ? "/" : u.getPath();
        try {
            if (path.equals("/") || path.equals("/index.html"))
                return new WebResourceResponse("text/html", "utf-8", getAssets().open("index.html"));
            String endpoint = path.startsWith("/api/") ? path.substring(5) : "";
            if (!ALLOWED.contains(endpoint)) return error(404, "Not Found");
            String lang = u.getQueryParameter("lang");
            if (lang == null) lang = "vi-vn";
            if (!lang.matches("[a-z-]{2,10}")) return error(400, "Bad Request");
            String upstream = API + endpoint + "?map_id=2&app_sn=ys_obc&lang=" + lang;
            byte[] body;
            synchronized (cache) { body = cache.get(upstream); }
            if (body == null) {
                body = download(upstream);
                synchronized (cache) { cache.put(upstream, body); }
            }
            return new WebResourceResponse("application/json", "utf-8", new ByteArrayInputStream(body));
        } catch (Exception e) {
            return error(502, "Bad Gateway");
        }
    }

    static byte[] download(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(60000);
        try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            c.disconnect();
        }
    }

    static WebResourceResponse error(int code, String reason) {
        return new WebResourceResponse("text/plain", "utf-8", code, reason, null, new ByteArrayInputStream(new byte[0]));
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
