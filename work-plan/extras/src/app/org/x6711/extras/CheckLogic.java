package org.x6711.extras;
import java.util.*;
/** What the page "Phone check" says about the facts it collected. Plain Java, tested on the laptop. A fact that is not known is -1 or null and gives no line. */
final class CheckLogic {
    /** ok = nothing to do; act = where a tap leads, "" = nowhere. */
    static final class Line { final boolean ok; final String title, text, act; Line(boolean o, String t, String s, String a) { ok = o; title = t; text = s; act = a; } }
    static final class Facts {
        int health = -1, cycles = -1, level = -1, sim = -1, thermal = -1, weakMa; float temp = -1; long free = -1, total = -1, upDays = -1, cardFree = -1, cardTotal = -1, recordings = -1;
        boolean plugged, locked = true, finger = true, debugging, saver, airplane, wifi, online, dialer = true, updates, updatesOld, updateWaiting, anyApp; List<String> crashed = new ArrayList<>();
    }
    private static final long GB = 1000000000L;
    /** Problems first, then what is fine. */
    static List<Line> lines(Facts f) {
        List<Line> bad = new ArrayList<>(), good = new ArrayList<>();
        if (f.free >= 0 && f.total > 0) { long p = f.free * 100 / f.total; if (p < 10 || f.free < 5 * GB) bad.add(new Line(false, "Storage is nearly full", gb(f.free) + " free. With less room the phone gets slower and recordings can stop. Tap to free some.", "storage")); else good.add(new Line(true, "Storage", gb(f.free) + " free", "storage")); }
        if (f.cardTotal > 0) { if (f.cardFree < GB) bad.add(new Line(false, "SD card is nearly full", gb(f.cardFree) + " free. New files are not copied to it any more when it is full.", "storage")); else good.add(new Line(true, "SD card", gb(f.cardFree) + " free", "storage")); }
        if (f.health > 0 && f.health <= 100) { if (f.health < 80) bad.add(new Line(false, "Battery is worn", "It holds about " + f.health + "% of what it held when it was new. A new battery would make the phone last longer.", "battery")); else good.add(new Line(true, "Battery", f.health + "% of new" + (f.cycles >= 0 ? ", " + f.cycles + " full charges so far" : ""), "battery")); }
        if (f.temp >= 45) bad.add(new Line(false, "Battery is hot", Math.round(f.temp) + " °C. Let the phone cool down, out of the sun and off the charger.", "battery"));
        else if (f.thermal >= 2) bad.add(new Line(false, "The phone is hot", "It slows itself down until it is cooler.", "")); else if (f.temp >= 0) good.add(new Line(true, "Temperature", Math.round(f.temp) + " °C", ""));
        if (f.plugged && f.weakMa >= 150) bad.add(new Line(false, "The charger is too weak", "The battery loses " + f.weakMa + " mA although the phone is plugged in. Use the wall charger and its own cable.", "battery"));
        if (f.crashed != null) if (!f.crashed.isEmpty()) bad.add(new Line(false, "Apps that stopped by themselves", "In the last 7 days: " + join(f.crashed) + ". Update these apps, or install them again if it goes on.", "apps")); else good.add(new Line(true, "Apps", "None stopped by itself in the last 7 days", ""));
        if (!f.locked) bad.add(new Line(false, "No screen lock", "Anyone who finds the phone can read everything. Set a PIN or a pattern.", "lock")); else if (!f.finger) good.add(new Line(true, "Screen lock", "On. You can add your fingerprint.", "lock")); else good.add(new Line(true, "Screen lock", "On", ""));
        if (f.debugging) bad.add(new Line(false, "USB debugging is on", "A computer that you allowed can control the phone. Switch it off when you do not need it.", "debug"));
        if (f.anyApp) bad.add(new Line(false, "An app may install other apps", "That is how harmful apps often arrive. Take the right away when you do not need it.", "sources"));
        if (f.airplane) bad.add(new Line(false, "Flight mode is on", "Nobody can call you.", "network"));
        else if (f.sim == 1) bad.add(new Line(false, "No SIM card", "Put the card in again. If it stays like this, try it in another phone.", "")); else if (f.sim == 2) bad.add(new Line(false, "The SIM card waits for its PIN", "Nobody can call you until you enter it.", "")); else if (f.sim == 3) bad.add(new Line(false, "No mobile network", "Nobody can call you on the SIM card. Try another place, or switch flight mode on and off.", "network")); else if (f.sim == 0) good.add(new Line(true, "Mobile network", "Connected", ""));
        if (f.wifi && !f.online) bad.add(new Line(false, "Wi-Fi without internet", "The phone is connected, but nothing comes through. Restart the router or choose another network.", "wifi"));
        if (!f.dialer) bad.add(new Line(false, "No phone app chosen", "Calls may not ring. Choose one as the standard.", "dialer"));
        if (f.saver) bad.add(new Line(false, "Battery saver is on", "Messages can arrive late and the phone is slower.", "saver"));
        if (f.updateWaiting) bad.add(new Line(false, "A new system version is available", "Tap to see what is new.", "update")); else if (f.updates) good.add(new Line(true, "System", f.updatesOld ? "Not checked for more than a week. Tap to check for a new version." : "Up to date", "update"));
        if (f.upDays >= 30) bad.add(new Line(false, "On for " + f.upDays + " days", "A restart now and then cleans up. Hold the power key.", ""));
        bad.addAll(good); return bad; }
    static int problems(List<Line> l) { int n = 0; for (Line x : l) if (!x.ok) n++; return n; }
    static String head(int n) { return n == 0 ? "Everything looks good" : n == 1 ? "1 thing to look at" : n + " things to look at"; }
    /** At most three names, so that the row stays short. */
    static String join(List<String> l) { int n = Math.min(3, l.size()); String s = String.join(", ", l.subList(0, n)); return l.size() > n ? s + " and " + (l.size() - n) + " more" : s; }
    static String gb(long b) { return b >= 10 * GB ? b / GB + " GB" : String.format(Locale.getDefault(), "%.1f GB", b / 1e9); }

    /** The charger is connected and Direct power is on, but the battery still has to help. True once per charger, after two minutes in which every reading said so. */
    static final class Weak {
        static final int MA = 150; static final long MS = 120000; private long since = -1; private boolean told;
        void unplugged() { since = -1; told = false; }
        boolean add(long now, int microAmp) { if (microAmp >= -MA * 1000 || microAmp < -20000000) { since = -1; return false; } if (since < 0) since = now; if (told || now - since < MS) return false; return told = true; }
    }

    /** A game that stops at its own limit shows the same number again and again; a phone at its limit jumps about. 0 = no limit seen. */
    static final class Cap {
        static final int N = 20; private final int[] v = new int[N]; private int n;
        void clear() { n = 0; }
        int add(int fps, int hz) {
            if (fps <= 0) return 0; v[n++ % N] = fps; if (n < N) return 0;
            for (int c : new int[]{30, 40, 45, 60, 90}) { if (hz <= c) continue; int in = 0; for (int x : v) if (Math.abs(x - c) <= 1) in++; if (in >= N - 1) return c; }
            return 0; }
    }
}
