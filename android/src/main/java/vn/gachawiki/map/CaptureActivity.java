package vn.gachawiki.map;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;

/** Shows Android's own "read the screen?" question over the game and hands the answer to FloatService. */
public class CaptureActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) return; // the question is already up
        MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
        // Android 14 offers "one app only" by default, which would capture this app instead of the game
        startActivityForResult(Build.VERSION.SDK_INT >= 34 ? m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()) : m.createScreenCaptureIntent(), 1);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (result == RESULT_OK && data != null) startService(new Intent(this, FloatService.class).putExtra("grant", data));
        finish();
    }
}
