package org.x6711.extras;
import android.content.SharedPreferences;
import android.service.quicksettings.*;
import java.util.Arrays;
/** Quick settings tile "Sleep timer". Each tap chooses the next time: 15, 30, 45, 60 minutes, off. */
public class DaySleepTile extends TileService {
    private static final String[] T = {"0", "15", "30", "45", "60"};
    static String next(String now) { return T[(Arrays.asList(T).indexOf(now) + 1) % T.length]; }
    private SharedPreferences p() { return App.of(this).prefs; }
    @Override public void onStartListening() { Tile t = getQsTile(); if (t == null) return; String s = p().getString("day_sleep", "0"); boolean on = !s.equals("0"); t.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE); t.setSubtitle(on ? s + " minutes" : "Off"); t.updateTile(); }
    @Override public void onClick() { p().edit().putString("day_sleep", next(p().getString("day_sleep", "0"))).commit(); onStartListening(); }
}
