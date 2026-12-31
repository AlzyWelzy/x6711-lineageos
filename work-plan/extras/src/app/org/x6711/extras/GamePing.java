package org.x6711.extras;
import android.net.*;
import android.system.*;
import java.io.FileDescriptor;
import java.net.*;
import java.nio.ByteBuffer;
import java.util.Arrays;
/**
 * Measures the line with ordinary small echo packets (like the ping command) to a neutral server or the router, never to the game's server.
 * live(): one packet every two seconds, only while a meter is visible. burst(): 20 packets for the comparison of Wi-Fi and mobile data.
 */
final class GamePing {
    interface Out { void ping(int ms, int lossPercent); }
    private volatile Thread t; private final ConnectivityManager cm;
    GamePing(ConnectivityManager cm) { this.cm = cm; }
    void start(String host, Out o) {
        stop(); Thread n = new Thread(() -> { try { live(host, o); } catch (RuntimeException e) { android.util.Log.w("X6711Features", "ping", e); } }, "game-ping"); n.setPriority(Thread.MIN_PRIORITY); t = n; n.start(); }
    void stop() { Thread o = t; t = null; if (o != null) o.interrupt(); }
    private void live(String host, Out o) {
        int[] last = new int[20]; Arrays.fill(last, Integer.MIN_VALUE); int n = 0; Thread me = Thread.currentThread();
        while (t == me) {
            int ms = -1; Network net = cm.getActiveNetwork(); InetAddress a = net == null ? null : target(host, net);
            if (a != null) ms = once(net, a, n & 0x7fff);
            last[n++ % last.length] = ms; int all = 0, lost = 0; for (int v : last) if (v != Integer.MIN_VALUE) { all++; if (v < 0) lost++; }
            if (t == me) o.ping(ms, lost * 100 / all);
            try { Thread.sleep(2000); } catch (InterruptedException e) { return; }
        }
    }
    private InetAddress target(String host, Network net) {
        try {
            if (!host.equals("router")) return InetAddress.getByName(host);   // always a number, so no name service is asked
            LinkProperties p = cm.getLinkProperties(net); if (p != null) for (RouteInfo r : p.getRoutes()) if (r.isDefaultRoute() && r.getGateway() instanceof Inet4Address && !r.getGateway().isAnyLocalAddress()) return r.getGateway();
        } catch (UnknownHostException e) { /* no address */ }
        return null;
    }
    /** One packet; answer time in milliseconds or -1. */
    static int once(Network net, InetAddress a, int seq) {
        FileDescriptor s = null;
        try {
            s = Os.socket(OsConstants.AF_INET, OsConstants.SOCK_DGRAM, OsConstants.IPPROTO_ICMP); net.bindSocket(s); Os.setsockoptTimeval(s, OsConstants.SOL_SOCKET, OsConstants.SO_RCVTIMEO, StructTimeval.fromMillis(1000));
            byte[] p = packet(seq, System.nanoTime()); long t0 = System.nanoTime(); Os.sendto(s, p, 0, p.length, 0, a, 0);
            byte[] r = new byte[128];
            while (System.nanoTime() - t0 < 1000000000L) { int n = Os.recvfrom(s, r, 0, r.length, 0, null); if (answers(r, n, p)) return Math.max(1, (int) Math.round((System.nanoTime() - t0) / 1e6)); }
        } catch (ErrnoException | java.io.IOException e) { /* lost or no network */ }
        finally { if (s != null) try { Os.close(s); } catch (ErrnoException e) { /* closed */ } }
        return -1;
    }
    /** Echo request: type 8, code 0, check sum, id (the system puts its own), number, 24 bytes of which 8 are the time. */
    static byte[] packet(int seq, long nonce) {
        ByteBuffer b = ByteBuffer.allocate(32); b.put((byte) 8).put((byte) 0).putShort((short) 0).putShort((short) 0).putShort((short) seq).putLong(nonce); byte[] p = b.array();
        int sum = 0; for (int i = 0; i < p.length; i += 2) sum += ((p[i] & 255) << 8) | (p[i + 1] & 255); while (sum >> 16 != 0) sum = (sum & 0xffff) + (sum >> 16); b.putShort(2, (short) ~sum); return p;
    }
    static boolean answers(byte[] r, int n, byte[] sent) { if (n < 16 || r[0] != 0) return false; for (int i = 6; i < 16; i++) if (r[i] != sent[i]) return false; return true; }

    /** {usual time, difference between the packets, lost percent}; -1 = no answer at all. */
    int[] burst(Network net, String host) {
        InetAddress a = target(host, net); int[] v = new int[20]; int n = 0; if (a == null) return new int[]{-1, -1, 100};
        for (int i = 0; i < v.length; i++) { int ms = once(net, a, i); if (ms >= 0) v[n++] = ms; try { Thread.sleep(200); } catch (InterruptedException e) { break; } if (i == 4 && n == 0) break; }
        return sums(Arrays.copyOf(v, n), v.length);
    }
    static int[] sums(int[] v, int sent) {
        if (v.length == 0) return new int[]{-1, -1, 100}; long d = 0; for (int i = 1; i < v.length; i++) d += Math.abs(v[i] - v[i - 1]); int[] s = v.clone(); Arrays.sort(s);
        return new int[]{s[s.length / 2], v.length < 2 ? 0 : (int) (d / (v.length - 1)), (sent - v.length) * 100 / sent};
    }
    /** 1 = the first is steadier, 2 = the second, 0 = no real difference. Loss counts most, then jumps, then the usual time. */
    static int better(int[] a, int[] b) {
        if (a[0] < 0 || b[0] < 0) return a[0] < 0 && b[0] < 0 ? 0 : a[0] < 0 ? 2 : 1;
        double x = a[0] + 2.0 * a[1] + 10.0 * a[2], y = b[0] + 2.0 * b[1] + 10.0 * b[2]; return Math.abs(x - y) < Math.max(10, 0.15 * Math.min(x, y)) ? 0 : x < y ? 1 : 2;
    }
}
