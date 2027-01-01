package org.x6711.extras;
import java.util.*;
import org.json.*;
/**
 * What the routines have changed. The old value is on disk BEFORE a change, so it can be given back after a crash, a restart or a switch-off.
 * Every value is set once; what the owner changes by hand afterwards stays and is not overwritten, neither during the routine nor at its end.
 * One routine can take a value over from another one: the note of the owner's own value stays the first one. No Android in here.
 */
final class AutoValues {
    interface Io {
        /** The real value for the wish of a routine. near: the old value, when the same device or SIM card has to be used again. null: impossible here, leave it out. */ String value(String name, String wish, String near);
        /** The value now; like: a value that names the device or SIM card to look at, or null. */ String read(String name, String like);
        void write(String name, String value);
        /** Somebody more important holds this value, or the phone is just changing it: look again later. */ boolean busy(String name, String wish);
        /** The phone needs a moment until read() shows the change. */ boolean slow(String name);
        /** The old value would disturb just now: give it back later. */ default boolean later(String name, String old) { return false; }
        /** The old value belongs to something that is not in use any more, like the other SIM card: whoever looks after that has it now, and it must not be written. */ default boolean passed(String name, String old) { return false; } }
    interface Disk { String load(); void save(String s); }
    private static final char NEW = 'n', ON = 'o', HANDS = 'h', BACK = 'b'; private static final int TRIES = 6;
    /** wish: the word in the routine. old: the owner's value. set: our value. was: ours before that, until the change to set has surely happened. */
    private static final class E { String wish, old, set, was; char state = NEW; int tries; boolean ours(String v) { return v != null && (v.equals(set) || v.equals(was)); } }
    private final Io io; private final Disk disk; private final LinkedHashMap<String, E> open = new LinkedHashMap<>(); final List<String> errors = new ArrayList<>();
    AutoValues(Io io, Disk disk) { this.io = io; this.disk = disk; load(disk.load()); }
    boolean clean() { return open.isEmpty(); }
    /** This wish is carried out already. */
    boolean has(String n, String wish) { E e = open.get(n); return e != null && e.wish.equals(wish) && e.state != BACK; }

    /** Makes the changed values exactly these. false = something has to wait or to be looked at again. */
    boolean apply(Map<String, String> want) {
        boolean ok = true; errors.clear(); List<String> names = new ArrayList<>(open.keySet()); Collections.reverse(names);
        for (String n : names) if (want.get(n) == null) try { ok &= back(n, open.get(n)); } catch (RuntimeException x) { ok = fail(n, x); }
        for (Map.Entry<String, String> w : want.entrySet()) try { ok &= set(w.getKey(), w.getValue()); } catch (RuntimeException x) { ok = fail(w.getKey(), x); }
        return ok;
    }
    private boolean fail(String n, RuntimeException x) { errors.add(n + ": " + x); return false; }
    /** The phone forgets this one at every restart. If the value is not ours any more even before the phone has started, the owner had changed it: that stays. */
    void lost(String n) { E e = open.get(n); if (e != null && e.state == ON) { e.state = e.ours(io.read(n, e.set)) ? NEW : HANDS; e.tries = 0; } }

    private boolean set(String n, String wish) {
        E e = open.get(n); if (e != null && e.wish.equals(wish) && (e.state == ON || e.state == HANDS)) return true;
        if (io.busy(n, wish)) return false;
        if (e == null) {
            String v = io.value(n, wish, null); if (v == null) return true; e = new E(); e.wish = wish; e.set = v; e.old = io.read(n, v); open.put(n, e); try { save(); } catch (RuntimeException x) { open.remove(n); throw x; } return write(n, e); }
        String now = io.read(n, e.set);
        if (!e.wish.equals(wish) || e.state == BACK) {   // another routine takes over
            if (e.state == BACK && io.passed(n, e.old)) { gone(n); return set(n, wish); }
            if (e.state == HANDS || !e.ours(now) && !(e.state != ON && Objects.equals(now, e.old)) || io.passed(n, e.old)) { e.wish = wish; e.state = HANDS; save(); return true; }
            String v = io.value(n, wish, e.old); if (v == null) return back(n, e); E was = new E(); was.wish = e.wish; was.set = e.set; was.was = e.was; was.state = e.state;
            e.wish = wish; e.was = e.set; e.set = v; e.state = NEW; e.tries = 0; try { save(); } catch (RuntimeException x) { e.wish = was.wish; e.set = was.set; e.was = was.was; e.state = was.state; throw x; } return write(n, e); }
        if (e.set.equals(now)) return done(e, ON); if (e.ours(now) || Objects.equals(now, e.old)) return e.tries >= TRIES ? done(e, ON) : write(n, e); return done(e, HANDS);
    }
    private boolean done(E e, char s) { e.state = s; if (s == ON) e.was = null; save(); return true; }
    private boolean write(String n, E e) {
        e.tries++; if (!e.set.equals(io.read(n, e.set))) io.write(n, e.set); String now = io.read(n, e.set); if (e.set.equals(now)) return done(e, ON);
        if (io.slow(n)) return false; if (now != null) e.set = now; return done(e, ON); }   // the phone made something else of it, for example a limit for earphones
    private boolean back(String n, E e) {
        if (e.state == HANDS) return gone(n); if (io.busy(n, null)) return false; String now = io.read(n, e.set);
        if (Objects.equals(now, e.old) || !e.ours(now)) return gone(n);   // back already, or the owner has chosen something else
        if (io.passed(n, e.old)) return gone(n); if (io.later(n, e.old)) return false; if (e.state != BACK) { e.state = BACK; save(); } io.write(n, e.old); return !io.slow(n) || Objects.equals(io.read(n, e.set), e.old) ? gone(n) : false; }
    private boolean gone(String n) { E e = open.remove(n); try { save(); } catch (RuntimeException x) { open.put(n, e); throw x; } return true; }

    private void save() { JSONArray a = new JSONArray(); for (Map.Entry<String, E> x : open.entrySet()) { E e = x.getValue(); a.put(new JSONArray(Arrays.asList(x.getKey(), e.wish, e.old == null ? JSONObject.NULL : e.old, e.set, e.was == null ? JSONObject.NULL : e.was, String.valueOf(e.state)))); } disk.save(a.toString()); }
    private void load(String s) {
        JSONArray a; try { a = new JSONArray(s == null ? "" : s); } catch (JSONException x) { return; }
        for (int i = 0; i < a.length(); i++) try { JSONArray l = a.getJSONArray(i); E e = new E(); e.wish = l.getString(1); e.old = l.isNull(2) ? null : l.getString(2); e.set = l.getString(3); e.was = l.isNull(4) ? null : l.getString(4); e.state = l.getString(5).charAt(0); open.put(l.getString(0), e); } catch (JSONException | RuntimeException x) { /* damaged line */ } }
}
