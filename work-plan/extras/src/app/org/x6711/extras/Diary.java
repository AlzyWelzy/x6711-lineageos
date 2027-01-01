package org.x6711.extras;
import android.content.Context;
import android.content.pm.*;
import android.os.SystemClock;
import android.text.format.DateUtils;
import java.io.*;
import java.util.*;
/** Battery diary on the page Battery health: the last nights without a charger and the last charges. Nothing of ours writes it: Android keeps notes about the battery anyway, and the root helper hands over the few words needed from them while the page is open.
 *  Only percent, heat, voltage and time are used; the mAh that Android counts are wrong on this phone. All of it but the texts is plain Java, see DiaryTest. */
final class Diary {
    static final String KEY = "diary"; private static final long MIN = 60000, HOUR = 60 * MIN;
    /** A stretch of the night with the screen off and no cable. who = milliseconds for each app number that kept the phone awake. */
    static final class Night { long from, to, awake; int a, b; Map<Integer, Long> who = new HashMap<>(); }
    /** took = until the last percent, best and mean in watts, 0 = not enough to tell. */
    static final class Charge { long from, took, out = -1; int a = -1, b, hot; char plug; double best, mean; boolean still; final List<double[]> steps = new ArrayList<>(); }
    final List<Night> nights = new ArrayList<>(); final List<Charge> charges = new ArrayList<>(); long since;

    /** Lines of the helper: "T START", "T SHUTDOWN", "T TIME clock", else "T Bl=80 Bp=u +S w=10123 -w ...". T = milliseconds of Android's own count, which stands still while the phone is off.
     *  A stretch ends where nobody knows how long the phone was off, or when that was longer than ten minutes. Inside one the clock that was set last counts for all of it, so a wrong or changed clock does no harm. mah = one percent of this battery. */
    static Diary read(Callable file, TimeZone z, double mah) throws IOException {
        Diary d = new Diary(); List<long[]> parts = new ArrayList<>();   // number of the line it starts with, what to add to T for the wall clock; jumps over short restarts are in gap
        Map<Long, Long> gap = new HashMap<>(); long n = 0, t, more = 0, wall = Long.MIN_VALUE, at = 0; boolean boot = true; long start = 0, bootLine = 0;
        try (BufferedReader r = new BufferedReader(file.open())) {
            for (String l; (l = r.readLine()) != null; n++) {
                String[] w = l.split(" "); t = num(w[0]); if (w.length < 2) continue;
                if (w[1].equals("START")) { boot = true; bootLine = n; }
                else if (w[1].equals("TIME") && w.length > 2) {
                    long now = num(w[2]); long off = boot && wall != Long.MIN_VALUE ? now - (wall + t + more - at) : 0;
                    if (boot && wall != Long.MIN_VALUE) { if (off < 0 || off > 10 * MIN) { parts.add(new long[]{start, wall - at}); start = bootLine; } else { more += off; gap.put(bootLine, off); } }
                    boot = false; wall = now; at = t + more;
                }
            }
        }
        if (wall != Long.MIN_VALUE) parts.add(new long[]{start, wall - at});
        new Walk(d, parts, gap, z, mah).run(file); return d;
    }
    interface Callable { Reader open() throws IOException; }
    private static long num(String s) { try { return Long.parseLong(s); } catch (NumberFormatException e) { return 0; } }

    /** Goes through the lines once more, with the right clock. */
    private static final class Walk {
        final Diary d; final List<long[]> parts; final Map<Long, Long> gap; final TimeZone z; final double mah;
        long x = -1, edge, lit = -1; int level = -1, temp, volt, app = -1; boolean screen, runs, plug, inNight; char kind = 'n'; Night night; Charge charge; final Map<Long, Night> best = new TreeMap<>();
        Walk(Diary d, List<long[]> p, Map<Long, Long> g, TimeZone z, double mah) { this.d = d; parts = p; gap = g; this.z = z; this.mah = mah; }
        void run(Callable f) throws IOException {
            long n = 0, more = 0; int p = -1;
            try (BufferedReader r = new BufferedReader(f.open())) {
                for (String l; (l = r.readLine()) != null; n++) {
                    if (p + 1 < parts.size() && n >= parts.get(p + 1)[0]) { if (p >= 0) cut(); p++; x = -1; edge = 0; }
                    String[] w = l.split(" "); if (p < 0 || w.length < 2) continue; if (gap.containsKey(n)) more += gap.get(n);
                    long now = num(w[0]) + more + parts.get(p)[1]; if (d.since == 0) d.since = now; if (x >= 0 && now > x) go(now); if (x < 0) inNight = window(now); x = now;
                    if (w[1].equals("START")) { screen = runs = false; app = -1; continue; } if (w[1].equals("TIME") || w[1].equals("SHUTDOWN")) continue;
                    for (int i = 1; i < w.length; i++) word(w[i]); look();
                }
            }
            if (charge != null && charge.out < 0) charge.still = true; cut(); d.nights.addAll(best.values()); Collections.reverse(d.nights); Collections.reverse(d.charges);
        }
        private void word(String w) {
            int i = w.indexOf('='); String v = i < 0 ? "" : w.substring(i + 1); int k = (int) num(v);
            switch (i < 0 ? w : w.substring(0, i)) {
                case "Bl": level = k; break; case "Bt": temp = k; break; case "Bv": volt = k; break; case "Bp": kind = v.isEmpty() ? 'n' : v.charAt(0); plug = kind != 'n'; break;
                case "+S": screen = true; break; case "-S": screen = false; break; case "+r": runs = true; break; case "-r": runs = false; app = -1; break; case "w": app = k; break; case "-w": app = -1;
            }
        }
        /** Night = from 20:00 to 12:00. Sets edge to the next of these two moments. */
        private boolean window(long t) { Calendar c = Calendar.getInstance(z); c.setTimeInMillis(t); int h = c.get(Calendar.HOUR_OF_DAY); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
            boolean n = h >= 20 || h < 12; c.set(Calendar.HOUR_OF_DAY, n ? 12 : 20); if (h >= 20) c.add(Calendar.DATE, 1); edge = c.getTimeInMillis(); return n; }
        private void go(long to) { while (to >= edge) { long e = edge; pass(e); rest(false); inNight = window(e); look(); } pass(to); }
        private void pass(long to) {
            long ms = to - x; if (ms <= 0) return; x = to;
            if (night != null && lit >= 0 && x - lit > 3 * MIN) rest(false);   // a short look at the clock is still the same night
            if (night != null) { if (runs || app >= 0) night.awake += ms; if (app >= 0) night.who.merge(app, ms, Long::sum); }
            if (charge != null && charge.out >= 0 && x - charge.out > 2 * MIN) close();   // a loose plug is still the same charge
        }
        /** After each line: does a night or a charge begin or end here? */
        private void look() {
            if (level < 0) return;
            if (night != null && plug) rest(false);
            if (night != null) { if (!screen) { lit = -1; night.b = level; } else if (lit < 0) { lit = x; night.to = x; night.b = level; } }
            else if (inNight && !plug && !screen) { night = new Night(); night.from = x; night.a = night.b = level; lit = -1; }
            if (plug) {
                if (charge == null) { charge = new Charge(); charge.from = x; charge.a = charge.b = level; charge.plug = kind; } charge.out = -1; if (charge.plug == 'n' || kind == 'a') charge.plug = kind; charge.hot = Math.max(charge.hot, temp);
                if (level > charge.b) { charge.b = level; charge.took = x - charge.from; charge.steps.add(new double[]{level, x, volt}); }
            } else if (charge != null && charge.out < 0) charge.out = x;
        }
        private void rest(boolean cut) {
            Night k = night; night = null; if (k == null) return; if (lit < 0) k.to = x; lit = -1; if (k.to - k.from < 3 * HOUR) return;
            Calendar c = Calendar.getInstance(z); c.setTimeInMillis(k.to); c.add(Calendar.HOUR_OF_DAY, 4); long key = c.get(Calendar.YEAR) * 1000L + c.get(Calendar.DAY_OF_YEAR); Night old = best.get(key); if (old == null || old.to - old.from < k.to - k.from) best.put(key, k);   // the longest of each night
        }
        private void close() {
            Charge c = charge; charge = null; if (c == null || c.b - c.a < 3 && !c.still) return; double w = mah * 60 * 60 / 1e3;   // one percent in milliwatt seconds for each volt
            for (int i = 0; i < c.steps.size(); i++) for (int j = i + 1; j < c.steps.size(); j++) { double[] p = c.steps.get(i), q = c.steps.get(j); if (q[0] - p[0] < 5 && !(i == 0 && j == c.steps.size() - 1 && q[0] - p[0] >= 2) || q[1] - p[1] < 1000) continue;
                double v = (q[0] - p[0]) * w * (p[2] + q[2]) / 2e3 / ((q[1] - p[1]) / 1e3); if (q[0] - p[0] >= 5) c.best = Math.max(c.best, v); if (i == 0 && j == c.steps.size() - 1) c.mean = v; if (q[0] - p[0] >= 5 && i > 0) break; }
            d.charges.add(c);
        }
        private void cut() { rest(true); close(); level = -1; screen = runs = plug = false; app = -1; kind = 'n'; }
    }

    // ---- the page
    private static List<Ui.Item> rows; private static long made, asked; private static boolean busy;
    private static File file(Context c) { return new File(c.getFilesDir(), "ctl/diary"); }
    /** The page was opened. The same notes are good for five minutes. While the helper still reads it is not asked again: two of them would write into the same file. */
    static void ask(App a) { long now = SystemClock.elapsedRealtime(); if (rows != null && now - made < 5 * MIN || busy || a.features == null || rows == null && asked != 0 && now - asked < 90000) return; rows = null; asked = now; file(a).delete(); a.features.askRoot(KEY); }
    static List<Ui.Item> rows(App a) {
        if (rows != null) return rows; File f = file(a); List<Ui.Item> l = new ArrayList<>(); l.add(Ui.header("Diary"));
        if (!busy && f.exists()) { busy = true; new Thread(() -> { List<Ui.Item> r = null; try { int h = BatteryActivity.health(a); r = items(a, read(() -> new FileReader(f), TimeZone.getDefault(), h > 0 && h <= 100 ? h / 2.0 : 50)); } catch (IOException | RuntimeException e) { android.util.Log.e(Features.TAG, KEY, e); }
            f.delete(); if (r == null) { r = l; r.add(Ui.row("Last nights and charges", "Not available", null)); } made = SystemClock.elapsedRealtime(); rows = r; busy = false; }).start(); }
        else if (!busy && SystemClock.elapsedRealtime() - asked > 90000) { l.add(Ui.row("Last nights and charges", "Not available", null)); return l; }
        List<Ui.Item> w = new ArrayList<>(l.subList(0, 1)); w.add(Ui.row("Last nights and charges", "Reading Android's notes about the battery", null)); return w;
    }
    private static String span(long ms) { long m = Math.round(ms / 60000.0); return m < 60 ? m + " min" : m / 60 + " h" + (m % 60 == 0 ? "" : " " + m % 60 + " min"); }
    private static String when(Context c, long t, int more) { return DateUtils.formatDateTime(c, t, DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_ABBREV_ALL | DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_NO_YEAR | more); }
    static String cable(Charge c) {
        double w = Math.max(c.best, c.mean); if (c.plug == 'w') return "Wireless"; if (c.plug == 'u' && w < 8) return "Laptop or USB socket"; return w == 0 ? "Charger" : w < 10 ? "Slow charger or cable" : w < 25 ? "Normal charger" : "Fast charger"; }
    /** Numbers below 10000 are parts of Android. Numbers of apps that are gone are left out. */
    static String name(PackageManager p, int uid) {
        uid %= 100000; if (uid < 10000 || uid >= 20000) return "Android itself"; String[] a = p.getPackagesForUid(uid); if (a == null) return null;
        for (String s : a) try { ApplicationInfo i = p.getApplicationInfo(s, 0); CharSequence n = p.getApplicationLabel(i); if (n != null && !n.toString().equals(s)) return n.toString(); } catch (PackageManager.NameNotFoundException e) { /* the next one */ }
        return a.length > 0 ? a[0] : null;
    }
    static String night(Context c, Night n) {
        int lost = Math.max(0, n.a - n.b); String s = lost + "% in " + span(n.to - n.from) + " (" + n.a + "% to " + n.b + "%). "; Map<String, Long> by = new HashMap<>(); n.who.forEach((u, ms) -> { String a = name(c.getPackageManager(), u); if (a != null) by.merge(a, ms, Long::sum); });
        List<String> top = new ArrayList<>(by.keySet()); top.removeIf(a -> by.get(a) < MIN); top.sort((x, y) -> Long.compare(by.get(y), by.get(x))); StringBuilder b = new StringBuilder(s).append("Awake for ").append(span(n.awake));
        for (int i = 0; i < Math.min(3, top.size()); i++) b.append(i == 0 ? ", most of it for " : i == Math.min(3, top.size()) - 1 ? " and " : ", ").append(top.get(i)).append(" (").append(span(by.get(top.get(i)))).append(")"); return b.append(".").toString();
    }
    static String charge(Charge c) {
        StringBuilder b = new StringBuilder(cable(c)); if (c.took > 0) b.append(", ").append(span(c.took)); if (c.still) b.append(", still connected"); b.append(".");
        if (c.mean > 0) b.append(String.format(Locale.getDefault(), " About %.0f W", c.mean)).append(c.best > c.mean * 1.1 ? String.format(Locale.getDefault(), ", at best %.0f W.", c.best) : "."); if (c.hot > 0) b.append(String.format(Locale.getDefault(), " Battery up to %.0f °C.", c.hot / 10.0)); return b.toString();
    }
    static List<Ui.Item> items(Context c, Diary d) {
        List<Ui.Item> l = new ArrayList<>(); l.add(Ui.header("Last nights")); for (Night n : d.nights.subList(0, Math.min(7, d.nights.size()))) l.add(Ui.row("Night to " + when(c, n.to, 0), night(c, n), null));
        if (d.nights.isEmpty()) l.add(Ui.row("No night yet", "A night counts when the phone lies still for three hours without the charger", null));
        l.add(Ui.header("Last charges")); for (Charge k : d.charges.subList(0, Math.min(10, d.charges.size()))) l.add(Ui.row(when(c, k.from, DateUtils.FORMAT_SHOW_TIME) + ": " + k.a + "% to " + k.b + "%", charge(k), null));
        if (d.charges.isEmpty()) l.add(Ui.row("No charge yet", "A charge counts from three percent", null));
        l.add(Ui.note("From the notes that Android keeps anyway" + (d.since > 0 ? ", back to " + when(c, d.since, 0) : "") + ". The watts are worked out from the percent, so they are only about right.")); return l;
    }
}
