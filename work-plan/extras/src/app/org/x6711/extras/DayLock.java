package org.x6711.extras;
import android.app.KeyguardManager;
import android.content.Context;
/** While the phone is locked: no power menu, no quick settings. The system itself tells us when it locks and unlocks. If our process ever dies, the system drops the block by itself. */
final class DayLock {
    static final int QUICK = 1, POWER = 8;   // StatusBarManager.DISABLE2_QUICK_SETTINGS, DISABLE2_GLOBAL_ACTIONS
    private final DayMain m; private final Object bar; private boolean on; int now;
    private final KeyguardManager.KeyguardLockedStateListener seen = l -> Features.safe("locked", () -> set(l));
    DayLock(DayMain m) { this.m = m; bar = m.app.getSystemService("statusbar"); }
    private int want() { return (m.app.prefs.getBoolean("day_lock_power", false) ? POWER : 0) | (m.app.prefs.getBoolean("day_lock_qs", false) ? QUICK : 0); }
    void update() {
        KeyguardManager k = m.app.getSystemService(KeyguardManager.class); boolean w = want() != 0;
        if (w && !on) k.addKeyguardLockedStateListener(m.app.getMainExecutor(), seen); if (!w && on) k.removeKeyguardLockedStateListener(seen); on = w;
        set(w && (k.isKeyguardLocked() || !m.f.unlockedOnce()));
    }
    private void set(boolean locked) { int v = locked ? want() : 0; if (v == now) return; H.call(bar, "disable2", new Class<?>[]{int.class}, v); now = v; }
}
