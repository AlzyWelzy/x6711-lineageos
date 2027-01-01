package org.x6711.extras;
import java.util.*;
/** Who gets the text "I am playing". Plain Java without Android. When in doubt: nobody. */
final class GameSmsLogic {
    static final int MOST = 5; static final long OLD = 6 * 3600000L;
    /** An Indian mobile number in its full form, or null: service, short, land line, foreign and hidden numbers never get a text. */
    static String mobile(String n) {
        if (n == null) return null; String d = n.replaceAll("[ ().\u00a0-]", ""); if (d.startsWith("+91")) d = d.substring(3); else if (d.startsWith("0091")) d = d.substring(4); else if (d.length() == 12 && d.startsWith("91")) d = d.substring(2); else if (d.length() == 11 && d.startsWith("0")) d = d.substring(1);
        return d.matches("[6-9][0-9]{9}") ? "+91" + d : null; }
    /** Everything known about the call that was missed. */
    static final class Facts { String mode = "off", to, person; boolean contact, star, land, emergency, flight = true, roaming = true, allowed; int sub = -1; String sim = "", net = ""; }
    static boolean may(Facts f) {
        return f.to != null && f.person != null && f.allowed && !f.emergency && !f.land && f.contact && (f.mode.equals("all") || f.mode.equals("star") && f.star) && f.sub >= 0 && !f.flight && !f.roaming && "in".equalsIgnoreCase(f.sim) && "in".equalsIgnoreCase(f.net); }

    /** The texts of one game session, kept on disk so that a crash in between cannot send twice. No number is kept, only its check sum. */
    static final class Sent {
        String pkg = ""; long time; int n; final Set<String> who = new HashSet<>();
        static Sent read(String s) { Sent r = new Sent(); try { String[] p = s.split(" "); if (p.length >= 3) { r.time = Long.parseLong(p[1]); r.n = Integer.parseInt(p[2]); r.pkg = p[0]; for (int i = 3; i < p.length; i++) r.who.add(p[i]); } } catch (RuntimeException e) { r.pkg = ""; r.n = MOST; } return r; }   // damaged: better no text
        /** Still the session of this game? Only asked after a start of the app; a normal end clears the list. */
        boolean same(String p, long now) { return pkg.equals(p) && Math.abs(now - time) < OLD; }
        boolean add(String p, long now, String... keys) { if (n >= MOST) return false; for (String k : keys) if (who.contains(sum(k))) return false; for (String k : keys) who.add(sum(k)); pkg = p; time = now; n++; return true; }
        String write() { return pkg + " " + time + " " + n + (who.isEmpty() ? "" : " " + String.join(" ", who)); }
        private static String sum(String k) { return Integer.toHexString(k.hashCode()); }
    }
}
