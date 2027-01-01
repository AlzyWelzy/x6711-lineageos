package org.x6711.extras;
import java.util.*;
/**
 * Frame statistics without any work during the game: Android's display service can count the time between two pictures of every window.
 * We switch that on when the game comes to the front, and read the table and switch it off when the game leaves. Plain Java, tested on the laptop.
 */
final class GameFrames {
    /** Pictures per time step (milliseconds) of the windows of one app, by window name. */
    static Map<String, TreeMap<Integer, Long>> parse(String dump, String pkg) {
        Map<String, TreeMap<Integer, Long>> r = new HashMap<>(); String layer = null; boolean next = false;
        for (String l : dump.split("\n")) {
            l = l.trim();
            if (l.startsWith("layerName = ")) { layer = l.substring(12); if (!has(layer, pkg)) layer = null; next = false; }
            else if (l.startsWith("present2present histogram")) next = true;
            else if (next) { next = false; if (layer == null) continue;
                TreeMap<Integer, Long> m = r.get(layer); if (m == null) r.put(layer, m = new TreeMap<>());
                for (String x : l.split(" ")) { int i = x.indexOf("ms="); if (i > 0) try { int k = Integer.parseInt(x.substring(0, i)); long n = Long.parseLong(x.substring(i + 3)); if (n > 0) m.put(k, (m.containsKey(k) ? m.get(k) : 0) + n); } catch (NumberFormatException e) { /* other line */ } } }
        }
        return r;
    }
    /** com.a.b must not match com.a.bc */
    static boolean has(String s, String pkg) {
        for (int i = s.indexOf(pkg); i >= 0; i = s.indexOf(pkg, i + 1)) { char a = i == 0 ? ' ' : s.charAt(i - 1), b = i + pkg.length() >= s.length() ? ' ' : s.charAt(i + pkg.length()); if (!word(a) && !word(b)) return true; }
        return false;
    }
    private static boolean word(char c) { return Character.isLetterOrDigit(c) || c == '_' || c == '.'; }
    /** The busiest window of the game: what was added between the two readings. If the counter was cleared in between, only the later reading counts. */
    static TreeMap<Integer, Long> added(Map<String, TreeMap<Integer, Long>> before, Map<String, TreeMap<Integer, Long>> after) {
        TreeMap<Integer, Long> best = new TreeMap<>(); long most = 0;
        for (Map.Entry<String, TreeMap<Integer, Long>> a : after.entrySet()) {
            TreeMap<Integer, Long> b = before.get(a.getKey()), d = new TreeMap<>(); boolean cleared = false;
            if (b != null) for (Map.Entry<Integer, Long> x : b.entrySet()) if (get(a.getValue(), x.getKey()) < x.getValue()) cleared = true;
            for (Map.Entry<Integer, Long> x : a.getValue().entrySet()) { long n = x.getValue() - (b == null || cleared ? 0 : get(b, x.getKey())); if (n > 0) d.put(x.getKey(), n); }
            long n = count(d); if (n > most) { most = n; best = d; }
        }
        return best;
    }
    static void merge(TreeMap<Integer, Long> into, TreeMap<Integer, Long> m) { for (Map.Entry<Integer, Long> x : m.entrySet()) into.put(x.getKey(), get(into, x.getKey()) + x.getValue()); }
    private static long get(Map<Integer, Long> m, int k) { Long v = m.get(k); return v == null ? 0 : v; }
    private static long count(TreeMap<Integer, Long> m) { long n = 0; for (Map.Entry<Integer, Long> x : m.entrySet()) if (x.getKey() < 1000) n += x.getValue(); return n; }   // the 1000 ms step holds pauses, not frames
    /** {average frames per second, frames per second of the slowest 1 in 100 pictures, long pictures (100 ms and more)}, or null with fewer than 600 pictures. */
    static int[] stats(TreeMap<Integer, Long> m) {
        long n = count(m); if (n < 600) return null; double ms = 0; long drops = 0, slow = Math.max(1, n / 100), left = slow; double slowMs = 0;
        for (Map.Entry<Integer, Long> x : m.descendingMap().entrySet()) if (x.getKey() < 1000) { double t = time(x.getKey()); ms += t * x.getValue(); if (x.getKey() >= 100) drops += x.getValue(); long k = Math.min(left, x.getValue()); slowMs += k * t; left -= k; }
        return new int[]{(int) Math.round(n * 1000 / ms), (int) Math.round(slow * 1000 / slowMs), (int) Math.min(drops, Integer.MAX_VALUE)};
    }
    /** The table cuts to whole milliseconds; the usual picture times are given back exactly, so that a steady 120 does not become 125. */
    private static double time(int k) { return k == 8 ? 1000 / 120.0 : k == 11 ? 1000 / 90.0 : k == 16 ? 1000 / 60.0 : k == 33 ? 1000 / 30.0 : k + 0.5; }
}
