package org.x6711.extras;
import java.util.*;
/**
 * Changes settings for the time of a game and puts them back. The old value is written to disk BEFORE a setting is touched, so a crash or a
 * restart at any moment can be repaired by calling back() at the next start. A value that somebody else changed in the meantime is never overwritten.
 * Plain Java without Android, tested on the laptop (test/GameTest.java).
 */
final class GameUndo {
    /** The real settings. read may return null (= not set). Both may throw; the change is then tried again later. */
    interface Io { String read(String name); /** back: this is the old value going home */ void write(String name, String value, boolean back); /** true: only the game engine owns this, so put it back in place when something else changed it */ boolean ours(String name); }
    interface Disk { String load(); void save(String s); }
    /** old: before the game. set: our value now. was: our value before that, until the change to set is known to have happened (a crash can come between the note and the change). */
    private static final class E { String old, set, was; E(String o, String s, String w) { old = o; set = s; was = w; } boolean isOurs(String cur) { return set.equals(cur) || (was != null && was.equals(cur)); } }
    private final Io io; private final Disk disk; private final LinkedHashMap<String, E> open = new LinkedHashMap<>(); private final Set<String> handsOff = new HashSet<>();
    final List<String> errors = new ArrayList<>();
    GameUndo(Io io, Disk disk) { this.io = io; this.disk = disk; parse(disk.load()); }

    /** Makes the changed settings exactly these: missing ones go back, new ones are changed. Returns false when something has to be tried again. */
    boolean apply(Map<String, String> want) {
        boolean ok = true; errors.clear(); List<String> names = new ArrayList<>(open.keySet()); Collections.reverse(names);
        for (String n : names) if (want.get(n) == null) ok &= undo(n);
        for (Map.Entry<String, String> w : want.entrySet()) if (w.getValue() != null) ok &= set(w.getKey(), w.getValue());
        return ok;
    }
    /** Everything back, a new game starts without memory of the owner's changes during the last one. */
    boolean back() { boolean ok = apply(Collections.<String, String>emptyMap()); handsOff.clear(); return ok; }
    boolean clean() { return open.isEmpty(); }

    private boolean set(String n, String v) {
        try {
            if (handsOff.contains(n)) return true;
            E e = open.get(n); String cur = io.read(n);
            if (e == null) { if (v.equals(cur)) return true; e = new E(cur, v, null); open.put(n, e); if (!save()) { open.remove(n); return false; }
                try { io.write(n, v, false); } catch (RuntimeException x) { open.remove(n); save(); throw x; } return true; }
            if (e.set.equals(v) && v.equals(cur)) return true;
            if (!e.isOurs(cur) && !io.ours(n)) { open.remove(n); handsOff.add(n); save(); return true; }   // the owner changed it during the game: his choice stays
            String s = e.set, w = e.was; e.was = e.isOurs(cur) ? cur : null; e.set = v; if (!save()) { e.set = s; e.was = w; return false; } io.write(n, v, false); e.was = null; return true;
        } catch (RuntimeException x) { errors.add(n + ": " + x); return false; }
    }
    private boolean undo(String n) {
        E e = open.get(n);
        try { if (e.isOurs(io.read(n))) io.write(n, e.old, true); open.remove(n); save(); return true; }
        catch (RuntimeException x) { errors.add(n + ": " + x); return false; }   // stays on the list
    }
    private boolean save() {
        StringBuilder b = new StringBuilder(); for (Map.Entry<String, E> x : open.entrySet()) b.append(enc(x.getKey())).append(' ').append(enc(x.getValue().old)).append(' ').append(enc(x.getValue().set)).append(' ').append(enc(x.getValue().was)).append('\n');
        try { disk.save(b.toString()); return true; } catch (RuntimeException x) { errors.add("disk: " + x); return false; }
    }
    private void parse(String s) {
        if (s == null) return;
        for (String l : s.split("\n")) { String[] p = l.split(" "); if (p.length != 4) continue; try { String n = dec(p[0]), v = dec(p[2]); if (n != null && v != null) open.put(n, new E(dec(p[1]), v, dec(p[3]))); } catch (RuntimeException x) { /* damaged line */ } }
    }
    private static String enc(String s) { if (s == null) return "-"; StringBuilder b = new StringBuilder("="); for (char c : s.toCharArray()) if (c <= ' ' || c == '%' || c > '~') b.append(String.format(Locale.ROOT, "%%%04x", (int) c)); else b.append(c); return b.toString(); }
    private static String dec(String s) { if (s.equals("-")) return null; if (s.charAt(0) != '=') throw new IllegalArgumentException(s); StringBuilder b = new StringBuilder(); for (int i = 1; i < s.length(); i++) if (s.charAt(i) == '%') { b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16)); i += 4; } else b.append(s.charAt(i)); return b.toString(); }
}
