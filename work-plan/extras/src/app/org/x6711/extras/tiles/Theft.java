package org.x6711.extras.tiles;
import org.x6711.extras.TileApi;
/** Quick Settings can be opened on the lock screen: there the alarm can be switched on, but off only after unlocking. */
public class Theft extends Base {
    @Override boolean on() { return p().getBoolean("g_armed", false); } @Override void set(boolean v) { p().edit().putBoolean("g_armed", v).commit(); }
    @Override public void onClick() {
        if (on()) { if (isLocked()) unlockAndRun(() -> { set(false); onStartListening(); }); else super.onClick(); }
        else if (TileApi.secure(this)) super.onClick();
    }
}
