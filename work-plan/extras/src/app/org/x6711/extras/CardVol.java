package org.x6711.extras;
import android.content.Context;
import android.content.pm.*;
import android.os.storage.StorageManager;
import java.io.File;
import java.util.*;
/** The part of the card that Android uses like the phone's own storage ("adopted"), and the apps on it. */
final class CardVol {
    String uuid; File path;
    /** null = the card has no such part. The calls are not in the public SDK; the ROM allows them for this app (sysconfig file). */
    static CardVol find(Context c) {
        try { for (Object v : (List<?>) StorageManager.class.getMethod("getVolumes").invoke(c.getSystemService(StorageManager.class))) { Class<?> k = v.getClass(); String id = String.valueOf(k.getMethod("getId").invoke(v)); if (!id.startsWith("private:179,") || (Integer) k.getMethod("getState").invoke(v) != 2) continue; CardVol r = new CardVol(); r.uuid = (String) k.getMethod("getFsUuid").invoke(v); r.path = (File) k.getMethod("getPath").invoke(v); if (r.uuid != null && r.path != null) return r; } }
        catch (ReflectiveOperationException | RuntimeException e) { android.util.Log.e(App.TAG, "volumes", e); } return null;
    }
    static final class A { String pkg, name; long size; boolean onCard, asks, never; }   // asks = the app itself says that it may be moved, never = it says it must not
    static boolean onCard(ApplicationInfo i) { return i.sourceDir != null && i.sourceDir.startsWith("/mnt/expand/"); }
    /** The apps the owner installed, biggest first. */
    static List<A> apps(Context c) {
        PackageManager pm = c.getPackageManager(); List<A> l = new ArrayList<>();
        for (PackageInfo p : pm.getInstalledPackages(0)) { ApplicationInfo i = p.applicationInfo; if (i == null || (i.flags & ApplicationInfo.FLAG_SYSTEM) != 0 || i.sourceDir == null || p.packageName.equals(c.getPackageName())) continue; A a = new A(); a.pkg = p.packageName; a.name = String.valueOf(i.loadLabel(pm)); a.onCard = onCard(i); a.asks = p.installLocation == PackageInfo.INSTALL_LOCATION_AUTO || p.installLocation == PackageInfo.INSTALL_LOCATION_PREFER_EXTERNAL; a.never = p.installLocation == PackageInfo.INSTALL_LOCATION_INTERNAL_ONLY; a.size = new File(i.sourceDir).length(); if (i.splitSourceDirs != null) for (String s : i.splitSourceDirs) a.size += new File(s).length(); l.add(a); }
        l.sort((x, y) -> Long.compare(y.size, x.size)); return l;
    }

    // ---- the verdict about a card (plain Java, tested offline)
    static final class Speed { int cls = -1, app = -1, write = -1, read = -1, rio = -1, wio = -1, errors; String made; boolean test; }   // test = this phone runs a temporary test system (only the helper can see that)
    static Speed speed(List<String> l) {
        Speed s = new Speed(); for (String x : l) { String[] p = x.split("\t", -1); try { switch (p[0]) { case "rated": s.cls = Integer.parseInt(p[1]); s.app = Integer.parseInt(p[2]); break; case "test": s.test = true; break; case "made": s.made = p[1]; break; case "write": s.write = Integer.parseInt(p[1]); break; case "read": s.read = Integer.parseInt(p[1]); break; case "errors": s.errors = Integer.parseInt(p[1]); break;
            case "iops": for (String y : p[1].split(" ")) { if (y.startsWith("readiops=")) s.rio = Integer.parseInt(y.substring(9)); if (y.startsWith("writeiops=")) s.wio = Integer.parseInt(y.substring(10)); } break; } } catch (RuntimeException e) { /* line without a number */ } } return s;
    }
    /** 2 = good for apps, 1 = usable but slow, 0 = too slow, -1 = not measured. The limits are our own: 1500 small reads per second is what the A1 mark promises. */
    static int forApps(Speed s) { if (s == null || s.rio < 0 || s.wio < 0 || s.write < 0) return -1; if (s.rio >= 1500 && s.wio >= 100 && s.write >= 10) return 2; return s.rio >= 600 && s.wio >= 30 && s.write >= 6 ? 1 : 0; }
}
