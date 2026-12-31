package org.x6711.extras;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
/** A long press on one of our Quick Settings tiles opens the Settings page that holds the same switch. */
public class TilePrefs extends Activity { @Override protected void onCreate(Bundle b) { super.onCreate(b); startActivity(new Intent(Intent.ACTION_POWER_USAGE_SUMMARY)); finish(); } }
