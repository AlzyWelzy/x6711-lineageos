package org.x6711.extras;
import android.app.Activity;
import android.content.*;
import android.os.Bundle;
/** A long press on one of our Quick Settings tiles opens the Settings page that holds the same switch, and shows that row. */
public class TilePrefs extends Activity {
    /** Settings page (as in Entries) and row of a tile. Unknown tiles go to the battery page. */
    static String[] row(String tile) {
        switch (tile == null ? "" : tile.substring(tile.lastIndexOf('.') + 1)) {
            case "AdBlock": return new String[]{"wireless", "blockads"};
            case "Theft": return new String[]{"more_security_privacy_settings", "g_armed"};
            case "Limit": return new String[]{"battery", "chglimit"};
            case "Bypass": return new String[]{"battery", "bypass"};
            case "DaySleepTile": return new String[]{"sound", "day_sleep"};
        }
        return new String[]{"battery", null};
    }
    static Intent open(String tile) {
        String[] r = row(tile), p = Search.page(r[0]); Intent i = new Intent(p[1]).setPackage("com.android.settings"); if (p.length > 2) i.setClassName("com.android.settings", p[2]);
        if (r[1] != null) { Bundle b = new Bundle(); b.putString(":settings:fragment_args_key", r[1]); i.putExtra(":settings:fragment_args_key", r[1]).putExtra(":settings:show_fragment_args", b); }
        return i;
    }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); if (GameUiTile.open(this)) return; ComponentName t = getIntent().getParcelableExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName.class);
        startActivity(open(t == null ? null : t.getClassName())); finish();
    }
}
