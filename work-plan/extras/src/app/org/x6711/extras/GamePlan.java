package org.x6711.extras;
import java.util.*;
/** Turns the owner's choices and the present situation into the list of settings the game wants. Plain Java, tested on the laptop. */
final class GamePlan {
    static final Map<String, String> STANDARD = new LinkedHashMap<>(); private static final Map<String, List<String>> ALLOWED = new HashMap<>();
    private static void opt(String k, String std, String... all) { STANDARD.put(k, std); ALLOWED.put(k, Arrays.asList(all)); }
    static {
        opt("level", "balanced", "balanced", "max", "long", "off"); opt("rate", "auto", "auto", "60", "90", "120"); opt("scale", "100", "100", "90", "80", "70", "60", "50");
        for (String k : new String[]{"boost", "wifi", "heat", "ready", "records"}) opt(k, "true", "true", "false");
        for (String k : new String[]{"on", "vnet", "direct", "quietnet", "quiet", "edge", "bright", "music"}) opt(k, "false", "true", "false");
        opt("calls", "all", "all", "favourites", "none"); opt("gestures", "off", "off", "shade", "full"); opt("warn", "15", "off", "10", "15", "20", "30"); opt("pinghost", "1.1.1.1", "1.1.1.1", "8.8.8.8", "router");
        STANDARD.put("match", "0"); STANDARD.put("chatapps", ""); STANDARD.put("plan", "0");
    }
    /** Is this a value we can work with? Everything else is refused when it is set and counts as the standard value when it is read. */
    static boolean valid(String k, String v) {
        if (v == null) return false; List<String> a = ALLOWED.get(k); if (a != null) return a.contains(v);
        if (k.equals("match") || k.equals("plan")) return v.matches("[0-9]{1,3}");
        if (k.equals("chatapps")) return v.length() < 2000 && v.matches("([A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+(,[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+)*)?");
        return k.startsWith("ui_") && v.length() < 20000;
    }
    interface Get { String get(String key); }
    /** What is going on right now. */
    static final class Now { /** highest screen speed outside our control, 0 = unknown */ float own; int uid, heat, percent = 100, rotation; boolean plugged, unlocked, call; String chatUids = "", beat = "0"; boolean directOn; }

    static Map<String, String> want(Get g, Now n) {
        Map<String, String> w = new LinkedHashMap<>(); String level = g.get("level"); if (level.equals("off")) return w;
        boolean max = level.equals("max"); int hz = hz(g, n.heat); if (hz > 0 && hz(g, 0) == 0 && n.own >= 30 && n.own < hz) hz = Math.round(n.own);   // cooling must never make the screen faster than the owner's own choice
        // hot: only an upper limit, so that the screen may go slower by itself; otherwise the chosen speed is held
        if (hz > 0) w.put("rate", (hz == 60 || n.heat > 0 ? "0.0|" : hz + ".0|") + hz + ".0");
        if (hz > 60 && hz(g, 0) > 60 || max) w.put("over60", "true");   // only for the owner's own choice: the first step down has 90 as its limit, and that must not lift Android's 60 for games
        if (is(g, "bright")) w.put("bright", "0");
        if (is(g, "wifi")) w.put("wifi", String.valueOf(n.uid));
        String calls = g.get("calls"); if (is(g, "quiet") || !calls.equals("all")) w.put("zen", calls);
        String ges = g.get("gestures"); if (!ges.equals("off") && !n.unlocked && !n.call) w.put("bars", ges);
        // direct power never below 20 %; once on it stays on down to 15 so that it does not flicker
        if (is(g, "direct") && n.plugged && n.percent >= (n.directOn ? 15 : 20)) w.put("direct", "1");
        StringBuilder r = new StringBuilder(); int fps = hz > 0 ? hz : 60;
        if (max && is(g, "boost") && n.heat < 3) r.append("gboost=").append(n.heat == 0 ? "max" : "smooth").append(':').append(fps).append(is(g, "vnet") ? ":1" : ":0").append('\n');
        else if (is(g, "vnet")) r.append("gboost=net:").append(fps).append(":1\n");
        if (r.length() > 0) r.append("gbeat=").append(n.beat).append('\n');
        if (is(g, "edge") && (n.rotation == 1 || n.rotation == 3)) r.append("gedge=").append(n.rotation).append('\n');
        if (is(g, "quietnet")) r.append("gnet=").append(n.uid).append(n.chatUids.isEmpty() ? "" : "," + n.chatUids).append('\n');
        if (r.length() > 0) w.put("root", r.toString());
        return w;
    }
    /** Screen speed for this game now, 0 = leave it as the owner has set it. Heat lowers it step by step. */
    static int hz(Get g, int heat) {
        String r = g.get("rate"), l = g.get("level"); int hz = !r.equals("auto") ? Integer.parseInt(r) : l.equals("max") ? 120 : l.equals("long") ? 60 : 0;
        if (heat >= 2) return 60; if (heat == 1) return hz == 60 ? 60 : 90; return hz;
    }
    /** Android's own game mode: 1 standard, 2 performance, 3 battery, 4 own values (needed for a smaller picture). */
    static int mode(Get g) { String l = g.get("level"); return l.equals("off") ? 1 : !g.get("scale").equals("100") ? 4 : l.equals("max") ? 2 : l.equals("long") ? 3 : 1; }
    static boolean is(Get g, String k) { return "true".equals(g.get(k)); }
}
