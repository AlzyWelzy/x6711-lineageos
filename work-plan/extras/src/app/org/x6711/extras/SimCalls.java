package org.x6711.extras;
import java.util.*;
/** Decides which SIM call is recorded and what the file is called. No Android classes: test/SimCallsTest.java runs it on a computer. */
final class SimCalls {
    /** One call as Telecom describes it. State numbers are those of android.telecom.Call. */
    static final class C { String id, parent, name, number; int state; boolean sim, video, emergency; final Set<String> children = new HashSet<>(); }
    static final int ACTIVE = 4;
    enum Do { NOTHING, START, STOP, LATER }
    static final int TRIES = 3, READY = 15; static final long PAUSE = 1500, POLL = 200;
    /** Calls in the recording that runs now; empty when none runs. A merged call belongs to the same recording. */
    final Set<String> rec = new HashSet<>();
    private final Set<String> stopped = new HashSet<>(); private final Map<String, Integer> fails = new HashMap<>(); private final Map<String, String> who = new LinkedHashMap<>();
    private long next; private int waited; private boolean conference; long delay;

    /** Compares what should be recorded with what is recorded. After STOP ask again; after LATER ask again in "delay" ms. audioReady: the phone has switched to call audio. */
    Do next(List<C> calls, boolean on, boolean audioReady, long now) {
        if (calls.isEmpty()) { stopped.clear(); fails.clear(); waited = 0; next = 0; }
        C t = on ? target(calls) : null;
        if (!rec.isEmpty()) {
            if (t == null || Collections.disjoint(ids(t), rec)) { rec.clear(); return Do.STOP; }
            rec.addAll(ids(t)); names(calls, t); return Do.NOTHING;
        }
        if (t == null || t.video || fails(t) >= TRIES) return Do.NOTHING;
        if (now < next) { delay = next - now; return Do.LATER; }
        if (!audioReady && waited < READY) { waited++; delay = POLL; return Do.LATER; }
        waited = 0; rec.addAll(ids(t)); who.clear(); conference = false; names(calls, t); return Do.START;
    }
    /** The SIM call that is being talked on now, or null. One emergency call anywhere means that nothing at all is recorded. */
    private C target(List<C> calls) {
        Set<String> all = new HashSet<>(); for (C c : calls) { if (c.emergency) return null; all.add(c.id); }
        C r = null;
        for (C c : calls) if (c.state == ACTIVE && c.sim && (c.parent == null || !all.contains(c.parent)) && Collections.disjoint(ids(c), stopped))
            if (r == null || !Collections.disjoint(ids(c), rec)) r = c;
        return r;
    }
    static Set<String> ids(C c) { Set<String> s = new HashSet<>(c.children); s.add(c.id); return s; }
    /** The owner pressed Stop: these calls are left alone until they end. False when nothing was being recorded. */
    boolean stopByOwner() { if (rec.isEmpty()) return false; stopped.addAll(rec); rec.clear(); return true; }
    /** The recorder could not start or broke off. True when it will not be tried again for this call. */
    boolean failed(long now) {
        int m = 0; for (String i : rec) { int n = fails.merge(i, 1, Integer::sum); m = Math.max(m, n); }
        rec.clear(); next = now + PAUSE; return m >= TRIES;
    }
    private int fails(C c) { int m = 0; for (String i : ids(c)) m = Math.max(m, fails.getOrDefault(i, 0)); return m; }
    /** After two failures of the good recorder the last try uses the simple one. */
    boolean lastTry() { for (String i : rec) if (fails.getOrDefault(i, 0) == TRIES - 1) return true; return false; }

    private void names(List<C> calls, C t) {
        if (!t.children.isEmpty()) conference = true;
        for (C c : calls) if (rec.contains(c.id)) { String n = blank(c.name) ? blank(c.number) ? null : c.number.trim() : c.name.trim(); if (n != null) who.put(c.id, n); }   // the contact name can arrive late
    }
    String title() { return who.isEmpty() ? conference ? "Conference call" : "Unknown number" : String.join(" + ", new LinkedHashSet<>(who.values())); }
    static boolean blank(String s) { return s == null || s.trim().isEmpty(); }
    /** title_date.ext, without characters that a file name or an SD card cannot hold, and never too long. */
    static String file(String title, Date d, String ext) {
        StringBuilder b = new StringBuilder(); int size = 0;
        for (int i = 0; i < title.length(); ) {
            int c = title.codePointAt(i); i += Character.charCount(c);
            if (c < 32 || c == 127 || "\\/:*?\"<>|".indexOf(c) >= 0 || (c >= 0xD800 && c < 0xE000)) c = ' ';
            size += c < 0x80 ? 1 : c < 0x800 ? 2 : c < 0x10000 ? 3 : 4; if (size > 120) break;
            b.appendCodePoint(c);
        }
        String s = b.toString().trim(); while (s.startsWith(".")) s = s.substring(1).trim();
        return (s.isEmpty() ? "Call" : s) + "_" + new java.text.SimpleDateFormat("yyyy-MM-dd HH-mm-ss", Locale.ROOT).format(d) + ext;
    }
}
