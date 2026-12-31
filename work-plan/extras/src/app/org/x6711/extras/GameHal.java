package org.x6711.extras;
import android.os.*;
import java.io.*;
import java.util.ArrayList;
/**
 * Runs as its own small root process (started by x6711-extras.sh, only while a game with the level "Maximum" is in front) and asks the maker's
 * performance service for its game settings. The service drops the request by itself when this process dies (it looks every 5 minutes) or after 29 seconds without a renewal.
 * The numbers are the ones the maker uses for its own list of games in /vendor/etc/power_app_cfg.xml, WITHOUT its THERMAL_POLICY entries: those raise the heat limits.
 */
public final class GameHal {
    private static final String IF = "vendor.mediatek.hardware.mtkpower@1.0::IMtkPerf"; private static final int HOLD_MS = 29000, RENEW_MS = 20000;   // the maker's service refuses more than 30 s from programs that are not its own (seen on the phone)
    private static final long SILENT_MS = 15 * 60000;
    private static volatile long heard;
    /** Only words from this list lead to a request; null = refuse. Heat policy (0x03000000 and up) can never be part of it. */
    static ArrayList<Integer> list(String a) {
        if (a == null || !a.matches("(max|smooth|net):(60|90|120):[01]")) return null;
        String[] p = a.split(":"); ArrayList<Integer> l = new ArrayList<>();
        if (!p[0].equals("net")) {
            put(l, 0x0203c000, 100);                                                               // rescue a late picture with full strength
            put(l, 0x0203c100, 100); put(l, 0x0200c100, 75);                                       // how early the rescue may start
            put(l, 0x0200c000, p[1].equals("120") ? 8333333 : p[1].equals("90") ? 11111111 : 16666666);   // time of one picture in ns
            put(l, 0x0204c000, 1); put(l, 0x0204c100, 1); put(l, 0x0204c200, 3000); put(l, 0x0204c400, 2); put(l, 0x0204c500, 87);   // short push when the game waits for the processor
            put(l, 0x02050000, 1); put(l, 0x0205c000, 1);                                          // game threads go to idle and to big cores first
            if (p[0].equals("max")) put(l, 0x01408300, 45);                                        // floor for the app in front, the maker's own value for scrolling
        }
        if (p[2].equals("1")) { put(l, 0x02804000, 1); put(l, 0x0280c400, 1); put(l, 0x02810000, 1); }   // Wi-Fi, weak mobile signal, Bluetooth sound: low delay
        return l;
    }
    private static void put(ArrayList<Integer> l, int cmd, int v) { l.add(cmd); l.add(v); }

    private static int acquire(IHwBinder b, int handle, ArrayList<Integer> l) throws RemoteException {
        HwParcel q = new HwParcel(), r = new HwParcel();
        try { q.writeInterfaceToken(IF); q.writeInt32(handle); q.writeInt32(HOLD_MS); q.writeInt32Vector(l); q.writeInt32(android.os.Process.myTid()); b.transact(1, q, r, 0); r.verifySuccess(); q.releaseTemporaryStorage(); return r.readInt32(); } finally { r.release(); }
    }
    private static void release(IHwBinder b, int handle) throws RemoteException {
        if (handle <= 0) return; HwParcel q = new HwParcel(), r = new HwParcel();
        try { q.writeInterfaceToken(IF); q.writeInt32(handle); q.writeInt32(0); b.transact(2, q, r, 1); q.releaseTemporaryStorage(); } finally { r.release(); }
    }
    private static void say(String s) { android.util.Log.i("x6711-game", s); System.out.println(s); }

    public static void main(String[] a) throws Exception {
        String now = a.length > 0 ? a[0] : null; ArrayList<Integer> l = list(now); if (l == null || l.isEmpty()) { say("refused"); System.exit(2); }
        final IHwBinder hal; try { hal = HwBinder.getService(IF, "default"); } catch (Exception e) { say("no performance service: " + e); System.exit(3); return; }
        int h = acquire(hal, 0, l); say(now + " handle " + h); if (h <= 0) System.exit(4);
        final Object lock = new Object(); final ArrayList<String> in = new ArrayList<>(); heard = SystemClock.elapsedRealtime();
        Thread t = new Thread(() -> { try { BufferedReader r = new BufferedReader(new InputStreamReader(System.in)); String s; while ((s = r.readLine()) != null) synchronized (lock) { in.add(s); lock.notifyAll(); } } catch (IOException e) { /* below */ } synchronized (lock) { in.add("quit"); lock.notifyAll(); } }); t.setDaemon(true); t.start();
        try {
            while (true) {
                String s; synchronized (lock) { if (in.isEmpty()) lock.wait(RENEW_MS); s = in.isEmpty() ? "" : in.remove(0); }
                if (s.equals("quit") || SystemClock.elapsedRealtime() - heard > SILENT_MS) break;   // nobody spoke to us for a long time: the app is gone
                if (s.equals("beat")) heard = SystemClock.elapsedRealtime();
                if (s.isEmpty() || s.equals("beat")) { int n = acquire(hal, h, l); if (n > 0) h = n; }
                else if (s.startsWith("set ")) { ArrayList<Integer> n = list(s.substring(4)); if (n != null && !n.isEmpty()) { heard = SystemClock.elapsedRealtime(); release(hal, h); l = n; h = acquire(hal, 0, l); say(s + " handle " + h); } }
            }
        } finally { release(hal, h); say("released " + h); }
        System.exit(0);
    }
}
