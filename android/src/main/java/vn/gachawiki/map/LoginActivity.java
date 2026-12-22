package vn.gachawiki.map;

import android.app.Activity;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** HoYoLAB's real site, so the password goes to HoYoverse and not to this app. Closes itself once a session exists. */
public class LoginActivity extends Activity {
    WebView web;
    final Runnable check = new Runnable() {
        @Override public void run() { // the site logs in without loading a new page, so look now and then
            if (Hoyolab.session() == null) { web.postDelayed(this, 1500); return; }
            CookieManager.getInstance().flush();
            setResult(RESULT_OK);
            finish();
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true); // the login box is a frame from account.hoyolab.com
        TextView where = Ui.oneLine(Ui.text(this, "", 14, Ui.BODY, false));
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return !"https".equals(r.getUrl().getScheme()); } // no jumps into the HoYoLAB app
            @Override public void onPageStarted(WebView v, String url, Bitmap icon) { where.setText(Uri.parse(url).getHost()); }
        });
        LinearLayout bar = Ui.row(this);
        ImageView back = FloatService.button(this, R.drawable.ic_close, "Đóng", this::finish);
        bar.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.FILL));
        where.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(where, new LinearLayout.LayoutParams(0, Ui.FILL, 1));
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.BG);
        root.addView(bar, new LinearLayout.LayoutParams(Ui.FILL, Ui.dp(this, 48)));
        root.addView(web, new LinearLayout.LayoutParams(Ui.FILL, 0, 1));
        root.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(0, in.getSystemWindowInsetTop(), 0, in.getSystemWindowInsetBottom());
            return in.consumeSystemWindowInsets();
        });
        setContentView(root);
        web.loadUrl("https://www.hoyolab.com/home");
        web.postDelayed(check, 1500);
    }

    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }

    @Override protected void onDestroy() {
        web.removeCallbacks(check);
        web.destroy();
        super.onDestroy();
    }
}
