package org.x6711.extras;
import android.app.KeyguardManager;
import android.content.Context;
/** For the tiles, which live in another package. */
public final class TileApi {
    public static boolean dns(Context c) { return Dns.on(c); }
    public static void dns(Context c, boolean block) { App.of(c).features.dns.set(block); }
    /** true if the theft alarm can be used; otherwise opens the page for a screen lock. */
    public static boolean secure(Context c) { if (c.getSystemService(KeyguardManager.class).isDeviceSecure()) return true; LockActivity.needScreenLock(c); return false; }
}
