package org.x6711.extras;
import android.content.*;
import android.database.ContentObserver;
import android.net.Uri;
import android.provider.Settings;
import java.util.*;
/** Blocks adverts with private DNS: the chosen servers answer "does not exist" for advertising addresses, in every app, without a VPN. */
final class Dns {
    static final String ADS = "dns.adguard-dns.com", MODE = "private_dns_mode", NAME = "private_dns_specifier";
    private static final List<String> FILTERS = Arrays.asList(ADS, "family.adguard-dns.com", "security.cloudflare-dns.com");
    private final Features f; private boolean watching;
    private final ContentObserver eye;
    Dns(Features f) { this.f = f; eye = new ContentObserver(f.h) { @Override public void onChange(boolean self) { Features.safe("dns", () -> { update(); Entries.changed(f.app, "blockads"); }); } }; }
    /** What the phone really does now, also when private DNS was changed on Android's own page. */
    static boolean on(Context c) { ContentResolver r = c.getContentResolver(); return "hostname".equals(Settings.Global.getString(r, MODE)) && FILTERS.contains(Settings.Global.getString(r, NAME)); }
    private String filter() { String v = f.prefs.getString("dns", ADS); return FILTERS.contains(v) ? v : ADS; }
    private void write(String mode, String name) { ContentResolver r = f.app.getContentResolver(); Settings.Global.putString(r, NAME, name); Settings.Global.putString(r, MODE, mode); }   // address first, then the switch
    void set(boolean want) {
        ContentResolver r = f.app.getContentResolver(); boolean now = on(f.app); if (want == now) return;
        if (want) { f.prefs.edit().putString("saved_dns", Settings.Global.getString(r, MODE) + "|" + Settings.Global.getString(r, NAME)).commit(); write("hostname", filter()); }
        else { String[] v = f.prefs.getString("saved_dns", "opportunistic|null").split("\\|", 2); write("null".equals(v[0]) ? null : v[0], "null".equals(v[1]) ? null : v[1]); }
        update(); Entries.changed(f.app, "blockads");
    }
    /** Another filter was chosen. */
    void chosen() { if (on(f.app)) write("hostname", filter()); }
    /** Watches the setting only while adverts are blocked. */
    void update() {
        boolean w = on(f.app); if (!w) f.prefs.edit().remove("saved_dns").commit();   // switched off, here or by hand: the old values are not needed any more
        if (w == watching) return; watching = w; ContentResolver r = f.app.getContentResolver();
        if (w) for (String k : new String[]{MODE, NAME}) r.registerContentObserver(Settings.Global.getUriFor(k), false, eye); else r.unregisterContentObserver(eye);
    }
}
