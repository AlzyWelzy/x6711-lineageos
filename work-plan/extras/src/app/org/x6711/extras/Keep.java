package org.x6711.extras;
import android.app.AlarmManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import java.util.*;
import java.util.concurrent.*;
/**
 * "Keep messages" and "Important messages ring". Android's own notification access, in a service that is switched off as a part of the app while both are off; then nothing of this runs.
 * Names and texts are only in KeepBox (locked until the first unlock), in the memory of this process and on KeepPage. Messages are read and saved on one thread that ends after ten quiet seconds.
 */
final class Keep {
    static final String DAYS = "keep_days", RING = "keep_ring", NIGHT = "keep_night"; private static final String FROM = "saved_keep_from", FILE = "saved_keep", CLOCK = "saved_keep_clock"; private static final int QUEUE = 300; private static final long EVERY = 6 * 3600000L;
    static Keep it; final App app; final SharedPreferences prefs; final Handler h; final KeepBox box; final KeepRing ring; private final AlarmManager alarms; private boolean waiting;
    private final ThreadPoolExecutor io = new ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> new Thread(r, "keep-messages"));
    private final ArrayDeque<Post> queue = new ArrayDeque<>(); private final Map<String, Long> seen = new LinkedHashMap<String, Long>(64, .75f, true) { @Override protected boolean removeEldestEntry(Map.Entry<String, Long> e) { return size() > QUEUE; } }; private volatile List<String> people = Collections.emptyList(), words = Collections.emptyList();
    private static final class Post { StatusBarNotification n; boolean quiet; }
    private final BroadcastReceiver unlocked = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { waiting = false; c.unregisterReceiver(this); safe("unlocked", Keep.this::update); } };
    private final AlarmManager.OnAlarmListener old = () -> safe("old messages", () -> { expire(); plan(); });
    private Keep(App a) { app = a; prefs = a.prefs; h = new Handler(a.getMainLooper()); box = new KeepBox(a); ring = new KeepRing(this); alarms = a.getSystemService(AlarmManager.class); io.allowCoreThreadTimeOut(true); }

    /** Like Features.safe, but only the kind of the fault is logged: its words could hold a part of a message. */
    static void safe(String what, Runnable r) { try { r.run(); } catch (RuntimeException | LinkageError e) { Log.e(Features.TAG, "messages, " + what + ": " + e.getClass().getName() + where(e)); } }
    private static String where(Throwable e) { for (StackTraceElement s : e.getStackTrace()) if (s.getClassName().startsWith("org.x6711")) return " at " + s; return ""; }
    static void start(App a) { safe("start", () -> { it = new Keep(a); it.update(); }); }
    static int days(SharedPreferences p) { return Integer.parseInt(p.getString(DAYS, "0")); } static boolean rings(SharedPreferences p) { return p.getBoolean(RING, false); } private static boolean on(SharedPreferences p) { return days(p) > 0 || rings(p); }
    /** For the root helper, which gives and takes the right to see notifications. */
    static String rootLine(SharedPreferences p) { boolean on = false; try { on = on(p); } catch (RuntimeException e) { Log.w(Features.TAG, "keep messages: odd setting"); } return "kbox=" + on + '\n'; }
    /** true = one of ours. */
    static boolean changed(String k) { Keep k2 = it; if (k.startsWith("keep_")) { if (k2 != null) safe("setting", () -> { k2.update(); k2.app.writeConfig(); Entries.changed(k2.app, "keep_row"); }); return true; } if (k.equals("lock_apps") && k2 != null) safe("app lock", k2::locked); return false; }
    static String summary(SharedPreferences p) { int d = days(p); String s = d == 0 ? "" : "Kept for " + (d == 1 ? "1 day" : d + " days"); return !rings(p) ? d == 0 ? "Off" : s : d == 0 ? "Important messages ring" : s + ", important ones ring"; }

    void update() {
        boolean w = on(prefs); service(w); KeepService.want(app, w); if (!rings(prefs)) ring.stop();
        if (!w && !prefs.getBoolean(FILE, false)) { forget(); return; }
        if (!app.getSystemService(UserManager.class).isUserUnlocked()) { if (!waiting) { waiting = true; app.registerReceiver(unlocked, new IntentFilter(Intent.ACTION_USER_UNLOCKED), Context.RECEIVER_EXPORTED); } return; }   // only the system can send this
        if (days(prefs) == 0) { alarms.cancel(old); if (prefs.getBoolean(FILE, false)) wipe(); } else { expire(); locked(); plan(); }
        if (rings(prefs)) work("names", () -> { people = box.picks('p'); words = box.picks('w'); }); else people = words = Collections.emptyList();
        if (!w) forget();
    }
    private void forget() { alarms.cancel(old); synchronized (queue) { queue.clear(); } if (io.getTaskCount() > 0) work("end", () -> { seen.clear(); people = words = Collections.emptyList(); }); }
    private void service(boolean on) {
        PackageManager pm = app.getPackageManager(); ComponentName c = new ComponentName(app, KeepService.class); int s = on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT; if (pm.getComponentEnabledSetting(c) != s) pm.setComponentEnabledSetting(c, s, PackageManager.DONT_KILL_APP); }
    private void work(String what, Runnable r) { io.execute(() -> safe(what, r)); }
    private void plan() { alarms.cancel(old); alarms.setWindow(AlarmManager.RTC, System.currentTimeMillis() + EVERY, 3600000L, "keep", old, h); }   // does not wake the phone: what is too old is not shown anyway
    private void expire() { final int d = days(prefs); if (d > 0) work("old messages", () -> box.expire(d, age())); }
    /** Apps under App lock: also what was kept before they were locked goes. */
    private void locked() { final Set<String> l = new HashSet<>(AppWatch.locked(prefs)); if (!l.isEmpty() && days(prefs) > 0 && app.getSystemService(UserManager.class).isUserUnlocked()) work("app lock", () -> box.without(l)); }
    private void wipe() { work("delete", () -> { box.wipe(); if (days(prefs) == 0) prefs.edit().remove(FILE).remove(CLOCK).commit(); }); }
    /** The time that decides how long a message has been here. It is the clock of the phone without its jumps: a date that was wrong for a moment, or set ahead for a game, must not delete anything.
     *  The note: start of the phone, clock minus running time, the jumps so far, our time. After a restart with a clock that is behind, ours goes on from the note. */
    private synchronized long age() {
        long wall = System.currentTimeMillis(), base = wall - SystemClock.elapsedRealtime(), off = 0, jump = 0, from = prefs.getLong(FROM, 0); int boot = android.provider.Settings.Global.getInt(app.getContentResolver(), "boot_count", 0); String s = prefs.getString(CLOCK, "");
        if (!s.isEmpty()) { String[] x = s.split(":"); long last = Long.parseLong(x[3]); off = Long.parseLong(x[2]); boolean same = x[0].equals(String.valueOf(boot)); jump = same ? base - Long.parseLong(x[1]) : Math.min(0, wall - off - last);
            if (Math.abs(jump) <= DayLogic.HOUR) { jump = 0; if (same && wall - off - last < DayLogic.HOUR) return wall - off; } }
        SharedPreferences.Editor e = prefs.edit(); if (jump < 0 && from > wall || jump > 0 && off < -DayLogic.HOUR) e.putLong(FROM, Math.min(wall, from + jump)); off += jump;   // chosen while the clock was wrong
        e.putString(CLOCK, boot + ":" + base + ":" + off + ":" + (wall - off)).commit();
        if (jump != 0) h.post(() -> safe("plan", () -> { if (days(prefs) > 0) plan(); })); return wall - off; }

    // ---- what the page asks for
    /** Nothing that came before this moment is ever kept, also when its chat sends it along again. */
    void choose(int days) { SharedPreferences.Editor e = prefs.edit().putString(DAYS, String.valueOf(days)); if (days > 0 && days(prefs) == 0) e.putLong(FROM, System.currentTimeMillis()).putBoolean(FILE, true); e.commit(); }
    void deleteAll(Runnable done) { prefs.edit().putLong(FROM, System.currentTimeMillis()).commit(); synchronized (queue) { queue.clear(); } wipe(); work("deleted", () -> h.post(done)); }
    void erase(long id, Runnable done) { work("delete one", () -> { box.erase(id); h.post(done); }); }
    void load(String typed, int n, java.util.function.Consumer<List<KeepBox.Msg>> to) { final int d = days(prefs); work("list", () -> { List<KeepBox.Msg> l; try { l = d == 0 ? new ArrayList<>() : box.page(typed, n, d, age()); } catch (RuntimeException e) { h.post(() -> to.accept(null)); throw e; } l.removeIf(m -> AppWatch.locked(prefs).contains(m.pkg)); h.post(() -> to.accept(l)); }); }
    void names(java.util.function.BiConsumer<List<String>, List<String>> to) { work("names", () -> { List<String> p = box.picks('p'), w = box.picks('w'); h.post(() -> to.accept(p, w)); }); }
    void names(List<String> p, List<String> w, Runnable done) { work("names", () -> { box.picks(p, w); if (rings(prefs)) { people = p; words = w; } h.post(done); }); }

    // ---- messages
    /** Main thread, for every notification of the phone: only looks at two numbers and hands over what can be a message. More than 300 at once: the oldest are left out. */
    void arrived(StatusBarNotification n, boolean quiet) { if (!KeepService.maybe(n)) return; Post p = new Post(); p.n = n; p.quiet = quiet; boolean first; synchronized (queue) { first = queue.isEmpty(); if (queue.size() >= QUEUE) queue.poll(); queue.add(p); } if (first) work("new messages", this::drain); }
    void gone(String key) { ring.gone(key); }
    private void drain() {
        List<Post> l; synchronized (queue) { l = new ArrayList<>(queue); queue.clear(); } boolean unlocked = app.getSystemService(UserManager.class).isUserUnlocked(); int days = days(prefs); boolean rings = rings(prefs); long now = System.currentTimeMillis(), soon = now + KeepLogic.MIN, age = days > 0 ? age() : now, from = Math.max(prefs.getLong(FROM, 0), Math.min(now, age) - days * KeepLogic.DAY);
        Set<String> locked = AppWatch.locked(prefs); List<KeepBox.Msg> keep = new ArrayList<>(); if (!unlocked) return;
        for (Post p : l) safe("read", () -> { String key = p.n.getKey(); Long last = seen.get(key), far = seen.get(key + '\n'); if (last != null && last > soon) { far = last; last = null; }   // the clock was ahead: times in the future are compared only with each other
            long top = last == null ? 0 : last, most = far == null ? 0 : far; for (KeepBox.Msg m : KeepService.read(p.n)) {
            Long old = m.at > soon ? far : last; if (old != null && m.at < old) continue; if (m.at > soon) most = Math.max(most, m.at); else top = Math.max(top, m.at); if (m.body.equals(hidden())) continue;
            if (rings && !p.quiet && m.at > (old == null ? p.n.getPostTime() - 2 * KeepLogic.MIN : old) && now - m.at < KeepLogic.LATE && KeepLogic.hit(people, words, m.who, m.chat, m.body)) h.post(() -> safe("ring", () -> ring.ring(key, m.pkg, m.chat.isEmpty() ? m.who : m.chat)));
            if (days > 0 && m.at > from && !locked.contains(m.pkg) && !KeepLogic.code(m.who, m.body)) keep.add(m); } if (top > 0) seen.put(key, top); if (most > 0) seen.put(key + '\n', most); });
        if (!keep.isEmpty() && days(prefs) > 0) box.add(keep, age); }
    private static String hide; /** What Android shows to us instead of a text with a one-time code. */
    private static String hidden() { if (hide == null) { int i = android.content.res.Resources.getSystem().getIdentifier("redacted_notification_message", "string", "android"); hide = i == 0 ? "\n" : GameInbox.clean(android.content.res.Resources.getSystem().getText(i), KeepLogic.TEXT); } return hide; }
    static boolean redacted(String text) { return hidden().equals(GameInbox.clean(text, KeepLogic.TEXT)); }
}
