package org.x6711.extras;
import java.util.*;
/** Decisions of the everyday features, without Android, so that they can be tested on a computer. */
final class DayLogic {
    static final long MIN = 60000, HOUR = 60 * MIN;

    // ---- days
    /** 20270131 for a moment in the phone's own time zone. */
    static int day(long ms, TimeZone z) { Calendar c = Calendar.getInstance(z); c.setTimeInMillis(ms); return c.get(Calendar.YEAR) * 10000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH); }
    static long midnight(long ms, TimeZone z, int plusDays) { Calendar c = Calendar.getInstance(z); c.setTimeInMillis(ms); c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0); c.add(Calendar.DAY_OF_YEAR, plusDays); return c.getTimeInMillis(); }

    // ---- daily data
    /** What was reached of the daily limit: 0, 80 or 100 percent. */
    static int stage(long used, long limit) { return limit <= 0 ? 0 : used >= limit ? 100 : used >= limit / 10 * 8 ? 80 : 0; }
    /** Bytes until the next step. The system counts at least 2 MB. */
    static long next(long used, long limit) { long to = used < limit / 10 * 8 ? limit / 10 * 8 : limit; return Math.max(2L << 20, to - used); }

    // ---- calls
    enum Who { UNKNOWN_STATE, STRANGER, CONTACT, FAVOURITE }
    enum Ring { AS_USUAL, LOUD, QUIET }
    /** soundOff: silent or vibrate. calls: how often this number called in the last ten minutes, this call included. known: the owner called this number lately, or an emergency number a short time ago. */
    static Ring ring(boolean soundOff, boolean dnd, boolean vip, boolean twice, boolean quiet, Who who, int calls, boolean known) {
        if (soundOff) return !dnd && (vip && who == Who.FAVOURITE || twice && calls >= 3) ? Ring.LOUD : Ring.AS_USUAL;
        return quiet && who == Who.STRANGER && calls < 2 && !known ? Ring.QUIET : Ring.AS_USUAL;
    }
    private static String digits(String n) { return n == null ? "" : n.replaceAll("[^0-9]", ""); }
    /** +91 98765 43210, 098765 43210 and 98765 43210 are the same number. */
    static boolean same(String a, String b) { String x = digits(a), y = digits(b); if (x.length() < 7 || y.length() < 7) return !x.isEmpty() && x.equals(y); int n = Math.min(10, Math.min(x.length(), y.length())); return x.regionMatches(x.length() - n, y, y.length() - n, n); }

    // ---- charging
    /** The moment the battery should be full: the next alarm clock or the chosen hour, whichever comes first. 0 = never. */
    static long fullBy(String mode, long alarm, long now, TimeZone z) {
        if (mode.equals("off")) return 0; long t = alarm > now ? alarm : 0; if (mode.equals("alarm")) return t;
        Calendar c = Calendar.getInstance(z); c.setTimeInMillis(now); c.set(Calendar.HOUR_OF_DAY, Integer.parseInt(mode)); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0); if (c.getTimeInMillis() <= now) c.add(Calendar.DAY_OF_YEAR, 1);
        return t == 0 ? c.getTimeInMillis() : Math.min(t, c.getTimeInMillis());
    }

    // ---- time in apps
    static final int RESUMED = 1, PAUSED = 2, SCREEN_OFF = 16, STOPPED = 23, SHUTDOWN = 26, STARTUP = 27;   // UsageEvents.Event
    /** Adds up how long each app was on the screen. Feed it the events of the day in their order. */
    static final class Use {
        private final long from; private final Map<String, Long> sum = new HashMap<>(), since = new HashMap<>(); private final Map<String, Set<String>> open = new HashMap<>(); private final Set<String> seen = new HashSet<>();
        Use(long from) { this.from = from; }
        void event(int type, String pkg, String page, long at) {
            if (type == SCREEN_OFF || type == SHUTDOWN || type == STARTUP) { for (String p : new ArrayList<>(since.keySet())) close(p, at); open.clear(); return; }
            if (pkg == null) return; String k = page == null ? "" : page;
            if (type == RESUMED) { seen.add(pkg); open.computeIfAbsent(pkg, x -> new HashSet<>()).add(k); since.putIfAbsent(pkg, at); return; }
            if (type != PAUSED && type != STOPPED) return;
            Set<String> o = open.get(pkg);
            if (seen.add(pkg) && type == PAUSED) { add(pkg, at - from); return; }   // it was already open at midnight
            if (o != null && o.remove(k) && o.isEmpty()) close(pkg, at);
        }
        private void close(String p, long at) { Long s = since.remove(p); if (s != null) add(p, at - s); }
        private void add(String p, long ms) { if (ms > 0) sum.merge(p, ms, Long::sum); }
        Map<String, Long> end(long now) { for (String p : new ArrayList<>(since.keySet())) close(p, now); return sum; }
    }
    /** What to ask the system for next: {milliseconds until it should call, 1 = that call is the "one minute left" notice}. null = the time is over. */
    static long[] plan(long usedMs, long limitMs) {
        long left = limitMs - usedMs; if (left <= 3000) return null;
        return left > 2 * MIN ? new long[]{left - MIN, 1} : new long[]{Math.max(MIN, left), 0};
    }
    static String time(long ms) { long m = ms / MIN; return m < 60 ? m + " min" : m % 60 == 0 ? m / 60 + " h" : m / 60 + " h " + m % 60 + " min"; }
}
