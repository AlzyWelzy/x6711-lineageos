package org.x6711.extras;
import java.util.*;
/** Texts and sums without any Android class, so that they can be tested on a laptop. */
final class GameUiLogic {
    static String time(long ms) { long m = Math.max(0, ms) / 60000; return m < 1 ? "under a minute" : m < 60 ? m + " min" : m / 60 + " h" + (m % 60 == 0 ? "" : " " + m % 60 + " min"); }
    static String clock(long ms) { long s = Math.max(0, (ms + 999) / 1000); return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60); }
    static String level(String l) { switch (l == null ? "" : l) { case "max": return "Maximum"; case "long": return "Long play"; case "off": return "Only recorded"; case "test": return "Changing levels (test)"; } return "Balanced"; }
    static String num(int v, String unit) { return v < 0 ? "–" : v + unit; }
    static String deg(float v) { return v < 0 ? "–" : Math.round(v) + "°"; }
    static float warm(GameEngineApi.Status s) { return s.skinTemp >= 0 ? s.skinTemp : s.batteryTemp; }
    /** The small meter: only what is known. */
    static String meter(GameEngineApi.Status s) {
        List<String> l = new ArrayList<>(); if (s.fps >= 0) l.add(s.fps + " fps"); if (warm(s) >= 0) l.add(deg(warm(s))); if (s.batteryPercent >= 0) l.add(s.batteryPercent + "%"); if (s.pingMs >= 0) l.add(s.pingMs + " ms"); if (!s.test.isEmpty()) l.add(s.test);
        return String.join("  ", l); }
    static String left(int minutes, int matches) { return minutes < 0 ? "" : "About " + time(minutes * 60000L) + " left" + (matches < 0 ? "" : matches == 0 ? ", not enough for a full match" : matches == 1 ? ", about 1 match" : ", about " + matches + " matches"); }
    static long played(List<GameEngineApi.Session> all, String pkg, long since) { long t = 0; for (GameEngineApi.Session s : all) if ((pkg == null || pkg.equals(s.pkg)) && s.start >= since) t += s.playedMs; return t; }
    static String result(GameEngineApi.Session s) {
        List<String> l = new ArrayList<>(); if (s.avgFps >= 0) l.add(s.avgFps + " fps" + (s.lowFps >= 0 ? " (slowest moments " + s.lowFps + ")" : "")); if (s.maxTemp >= 0) l.add("up to " + deg(s.maxTemp)); if (s.batteryUsed >= 0 && !s.plugged) l.add(s.batteryUsed + "% battery"); if (s.avgPing >= 0) l.add(s.avgPing + " ms");
        return String.join(" · ", l); }
    static float drainPerHour(GameEngineApi.Session s) { return s.plugged || s.batteryUsed < 0 || s.playedMs < 600000 ? -1 : s.batteryUsed * 3600000f / s.playedMs; }

    /** Compares the two newest sessions of one game that were played with different levels. Honest: says so when they cannot be compared. */
    static String compare(List<GameEngineApi.Session> all, String pkg) {
        GameEngineApi.Session a = null, b = null;
        for (GameEngineApi.Session s : all) if (s.pkg.equals(pkg) && s.playedMs >= 600000 && !s.level.equals("test")) { if (a == null) a = s; else if (!s.level.equals(a.level)) { b = s; break; } }
        if (a == null || b == null) return "Play this game twice for at least 10 minutes, each time with another power level. Then this shows which one was really better on your phone.";
        String n = level(a.level) + " and " + level(b.level); long lo = Math.min(a.playedMs, b.playedMs), hi = Math.max(a.playedMs, b.playedMs);
        if (hi > lo * 2) return n + ": not comparable, one game was much longer than the other.";
        if (a.startTemp >= 0 && b.startTemp >= 0 && Math.abs(a.startTemp - b.startTemp) > 4) return n + ": not comparable, the phone was already warmer at the start of one of them.";
        if (a.plugged != b.plugged) return n + ": not comparable, one was played on the charger.";
        List<String> l = new ArrayList<>(); say(l, "Smoother", a, b, a.avgFps < 0 || b.avgFps < 0 ? 0 : a.avgFps - b.avgFps, 3, " fps"); say(l, "Cooler", a, b, a.maxTemp < 0 || b.maxTemp < 0 ? 0 : b.maxTemp - a.maxTemp, 1.5f, "°");
        float x = drainPerHour(a), y = drainPerHour(b); say(l, "Easier on the battery", a, b, x < 0 || y < 0 ? 0 : y - x, 2, "% per hour");
        return l.isEmpty() ? n + ": no clear difference in this game. Choose the one that saves battery." : String.join("\n", l); }
    private static void say(List<String> l, String what, GameEngineApi.Session a, GameEngineApi.Session b, float d, float min, String unit) { if (Math.abs(d) >= min) l.add(what + ": " + level((d > 0 ? a : b).level) + ", by " + Math.round(Math.abs(d)) + unit); }

    /** The engine counts from the start of the session, the panel offers "more minutes". At most 999, 0 = no end. */
    static int plan(long playedMs, int more) { return more <= 0 ? 0 : (int) Math.min(999, (Math.max(0, playedMs) + 59999) / 60000 + more); }

    /** Minutes from now until hh:mm, tomorrow if that time is already over. */
    static int until(int nowMinute, int target) { int d = target - nowMinute; return d <= 0 ? d + 1440 : d; }
    /** Spread of the resting gyroscope in degrees per second. The limits are a first proposal and not measured on this phone. */
    static String gyro(double bias, double spread, double good) {
        if (spread > 1.5) return "The phone was moved. Lay it down and try again.";
        if (good >= 0 && Math.abs(bias - good) > 0.4 || bias > 2) return "Gyro drifts now. If the phone just became warm, wait a few minutes. Otherwise calibrate the gyro in the game.";
        return "Gyro steady. If your aim still drifts, it comes from the game settings."; }
}
