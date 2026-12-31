package org.x6711.extras;
import android.app.ActivityManager;
import android.app.usage.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.widget.Toast;
import java.util.*;
import java.util.concurrent.TimeUnit;
/** A daily time for chosen apps. The system counts and calls back when the time is over; AppWatch tells when such an app is opened again the same day. Nothing is polled. */
final class DayTimers {
    static final String REACHED = "day.timer", LATER = "day.timer.later", LIMIT = "day_t_", EXTRA = "day_x_"; private static final String IDS = "saved_day_ids";
    /** The system's counters, replaced in the tests. */
    interface Clock { Map<String, Long> today(); void watch(int id, String pkg, long ms, android.app.PendingIntent call); void drop(int id); boolean front(int uid); }
    private final DayMain m; Clock clock; private final Set<String> warn = new HashSet<>(); private volatile Set<String> over = Collections.emptySet(); private Map<String, Long> last = new HashMap<>(); private int round, day;
    DayTimers(DayMain m) { this.m = m; clock = new Phone(m.app); }
    /** Apps whose time is over today; AppWatch reports when one of them comes to the front. */
    static Set<String> over() { return DayMain.it == null ? Collections.emptySet() : DayMain.it.timers.over; }
    static Map<String, Integer> limits(SharedPreferences p) { Map<String, Integer> r = new TreeMap<>(); for (Map.Entry<String, ?> e : p.getAll().entrySet()) if (e.getKey().startsWith(LIMIT) && e.getValue() instanceof Integer && (Integer) e.getValue() > 0) r.put(e.getKey().substring(LIMIT.length()), (Integer) e.getValue()); return r; }
    boolean any() { return !limits(m.app.prefs).isEmpty(); }
    private static int today() { return DayLogic.day(System.currentTimeMillis(), TimeZone.getDefault()); }
    private int extra(String pkg) { String s = m.app.prefs.getString(EXTRA + pkg, ""); return s.startsWith(today() + ":") ? Integer.parseInt(s.substring(s.indexOf(':') + 1)) : 0; }
    String summary() { int n = limits(m.app.prefs).size(); return n == 0 ? "See how long you use each app and set a daily time" : n == 1 ? "1 app has a daily time" : n + " apps have a daily time"; }

    /** Reads the day's use in the background and asks the system for the next call of every chosen app. Also after midnight and when the clock was changed. */
    void update() {
        final int mine = ++round; if (!any()) { apply(Collections.emptyMap()); return; }
        new Thread(() -> Features.safe("use", () -> { Map<String, Long> u = clock.today(); m.f.h.post(() -> { if (mine == round) Features.safe("timers", () -> apply(u)); }); })).start();
    }
    private void apply(Map<String, Long> used) {
        last = used; if (day != today()) { day = today(); warn.clear(); SharedPreferences.Editor e = null; for (String k : m.app.prefs.getAll().keySet()) if (k.startsWith(EXTRA) && extra(k.substring(EXTRA.length())) == 0) (e = e == null ? m.app.prefs.edit() : e).remove(k); if (e != null) e.commit(); }
        for (int i = m.app.prefs.getInt(IDS, 0); i > 0; i--) clock.drop(i - 1);
        Set<String> now = new HashSet<>(); int id = 0; Map<String, Integer> all = limits(m.app.prefs); if (all.size() != m.app.prefs.getInt(IDS, 0)) m.app.prefs.edit().putInt(IDS, all.size()).commit();
        for (Map.Entry<String, Integer> e : all.entrySet()) {
            String p = e.getKey(); long u = used.getOrDefault(p, 0L), l = (e.getValue() + extra(p)) * DayLogic.MIN; long[] n = DayLogic.plan(u, l);
            if (n == null) now.add(p); else { clock.watch(id, p, n[0], m.pi(REACHED, id)); if (n[1] == 0 && inFront(p) && warn.add(p)) Toast.makeText(m.app, "One minute left for " + name(m.app, p) + " today", Toast.LENGTH_LONG).show(); }
            id++;
        }
        Set<String> fresh = new HashSet<>(now); fresh.removeAll(over); boolean same = now.equals(over); over = now; if (!same) m.f.watch.update();
        for (String p : fresh) if (inFront(p)) cover(p);
        Entries.changed(m.app, "day_timers");
    }
    private int uid(String p) { try { return m.app.getPackageManager().getPackageUid(p, 0); } catch (PackageManager.NameNotFoundException e) { return -1; } }
    private boolean inFront(String p) { int u = uid(p); return u >= 0 && clock.front(u); }
    static CharSequence name(Context c, String p) { try { return c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(p, 0)); } catch (PackageManager.NameNotFoundException e) { return p; } }

    /** From AppWatch: an app came to the front. */
    static void entered(String p) { DayMain d = DayMain.it; if (d == null || !d.timers.over.contains(p)) return; Features.safe("time over", () -> { if (d.timers.day != today()) d.timers.update(); else d.timers.cover(p); }); }
    /** From AppWatch: the phone was unlocked, perhaps with such an app still open. */
    static void unlocked() { DayMain d = DayMain.it; if (d != null) for (String p : d.timers.over) if (d.timers.inFront(p)) entered(p); }
    private void cover(String p) {
        int u = uid(p);
        if (m.f.watch.stepAside(u)) { clock.watch(1000, p, DayLogic.MIN, m.pi(LATER, 0)); return; }   // a call in this app, or the lock screen: look again after one more minute of use
        m.app.startActivity(new Intent(m.app, DayCover.class).putExtra("pkg", p).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS));
    }
    /** Also counts again: after a long call "5 more minutes" must start from now. */
    void later() { for (String p : over) if (inFront(p)) cover(p); update(); }
    /** "5 more minutes" on the cover page. */
    void more(String p) {
        Integer min = limits(m.app.prefs).get(p); if (min == null) return; long u = last.getOrDefault(p, 0L); int x = (int) (Math.max(u, (min + extra(p)) * DayLogic.MIN) / DayLogic.MIN) + 5 - min;
        m.app.prefs.edit().putString(EXTRA + p, today() + ":" + x).commit(); warn.remove(p); Set<String> n = new HashSet<>(over); n.remove(p); over = n; m.f.watch.update(); update();
    }

    private static final class Phone implements Clock {
        private final App c; Phone(App c) { this.c = c; } private UsageStatsManager us() { return c.getSystemService(UsageStatsManager.class); }
        @Override public Map<String, Long> today() {
            long now = System.currentTimeMillis(), from = DayLogic.midnight(now, TimeZone.getDefault(), 0); DayLogic.Use u = new DayLogic.Use(from); UsageEvents l = us().queryEvents(from, now); if (l == null) return new HashMap<>();
            UsageEvents.Event e = new UsageEvents.Event(); while (l.getNextEvent(e)) u.event(e.getEventType(), e.getPackageName(), e.getClassName(), e.getTimeStamp()); return u.end(now);
        }
        @Override public void watch(int id, String pkg, long ms, android.app.PendingIntent call) { H.call(us(), "registerAppUsageObserver", new Class<?>[]{int.class, String[].class, long.class, TimeUnit.class, android.app.PendingIntent.class}, id, new String[]{pkg}, ms, TimeUnit.MILLISECONDS, call); }
        @Override public void drop(int id) { H.call(us(), "unregisterAppUsageObserver", new Class<?>[]{int.class}, id); }
        @Override public boolean front(int uid) { return (Integer) H.call(c.getSystemService(ActivityManager.class), "getUidProcessState", new Class<?>[]{int.class}, uid) == 2; }   // PROCESS_STATE_TOP
    }
    static Map<String, Long> read(App a) { return DayMain.it == null ? new HashMap<>() : DayMain.it.timers.clock.today(); }
}
