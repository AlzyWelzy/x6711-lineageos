package org.x6711.extras;
import android.app.Activity;
import android.content.Intent;
import android.media.projection.*;
import android.os.Bundle;
/** Invisible step that Android demands before every screen recording. With the helper's permission it answers itself, otherwise Android's own question appears. */
public class GameUiAsk extends Activity {
    @Override protected void onCreate(Bundle b) { super.onCreate(b); if (b == null) startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()), 1); }
    @Override protected void onActivityResult(int q, int code, Intent data) { if (code == RESULT_OK && data != null) GameUiRecorder.begin(this, code, data, getIntent().getStringExtra("mode")); finish(); overridePendingTransition(0, 0); }
}
