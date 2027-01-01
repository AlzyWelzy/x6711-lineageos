package org.x6711.extras;
import android.app.*;
import android.app.usage.*;
import android.content.*;
import android.net.ConnectivityManager;
import android.os.*;
import android.provider.Settings;
import java.util.*;
/**
 * A data limit for each time the hotspot is switched on. Only mobile data that other devices use counts (Android keeps its own counter for that), not the phone's own.
 * Without a limit there is no listener. With one, something runs only while the hotspot is on: the system calls back, and because the phone's chip forwards
 * the data itself and reports late, we also look about once a minute, more often near the limit.
 */
final class DayHot {
    private static final String SAVED = "saved_day_hot", SHARED = "android.net.conn.TETHER_STATE_CHANGED"; private static final int NOTE = 45; private static final long DAY = 24 * DayLogic.HOUR, FAST = 12000000 /* bytes a second */, GAP = 20000, SLEEP = 3 * DayLogic.MIN;
    /** The phone's side, replaced in the tests. */
    interface Net { long used(long from, long to); void watch(long bytes, Runnable reached); void stop(); void off(List<String> shares); }
    private final DayMain m; Net net; private boolean on; private List<String> shares = Collections.emptyList(); private int tries;
    private final BroadcastReceiver rx = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { Features.safe("hotspot", () -> state(i)); } };
    private final Runnable look = () -> Features.safe("hotspot", this::look), over = () -> Features.safe("hotspot", this::over), again = () -> Features.safe("hotspot", this::again);
    private final AlarmManager.OnAlarmListener wake = look::run;
    DayHot(DayMain m) { this.m = m; net = new Phone(m); }
    long limit() { return Long.parseLong(m.app.prefs.getString("day_hot", "0")) * 1000000; }
    void update() {
        boolean w = limit() > 0;
        if (w && !on) { on = true; state(m.app.registerReceiver(rx, new IntentFilter(SHARED), Context.RECEIVER_EXPORTED)); return; }   // only the system can send this; it remembers the last one, so a hotspot that is already on is seen too
        if (!w && on) { on = false; m.app.unregisterReceiver(rx); shares = Collections.emptyList(); } if (w) look(); else { m.f.h.removeCallbacks(again); tries = 0; over(); }
    }
    private void state(Intent i) {
        if (!on) return; List<String> l = new ArrayList<>(), n = i == null ? null : i.getStringArrayListExtra("tetherArray"); if (n != null) for (String s : n) if (!s.startsWith("p2p")) l.add(s);   // screen casting and file sharing are on another list, this is only to be sure
        shares = l; if (!l.isEmpty()) { m.f.h.removeCallbacks(over); if (tries == 0) look(); return; }
        m.f.h.removeCallbacks(again); rest(); if (tries > 0) { tries = 0; over(); } else if (!m.f.h.hasCallbacks(over)) m.f.h.postDelayed(over, GAP);   // the hotspot itself is gone for a moment when it changes its channel: that is no new start
    }
    /** What was written down when it was switched on: start of the phone, moment from which is counted, count at that moment. A new start of the phone always begins with the hotspot off. */
    private long[] count() {
        String[] s = m.app.prefs.getString(SAVED, "").split(":"); if (s.length == 3 && s[0].equals(String.valueOf(boot()))) return new long[]{Long.parseLong(s[1]), Long.parseLong(s[2])};
        long from = Math.floorDiv(System.currentTimeMillis(), DAY) * DAY - DAY, base = used(from); m.app.prefs.edit().putString(SAVED, boot() + ":" + from + ":" + base).commit(); return new long[]{from, base}; }
    private int boot() { return Settings.Global.getInt(m.app.getContentResolver(), Settings.Global.BOOT_COUNT, 0); }
    /** From a fixed moment the day before to a day from now: whole blocks of the system's count, so neither midnight nor a corrected clock changes the sum. */
    private long used(long from) { return net.used(from, System.currentTimeMillis() + DAY); }
    private long sofar() { long[] c = count(); return Math.max(0, used(c[0]) - c[1]); }
    private void look() {
        if (!on || shares.isEmpty() || tries > 0) return; next(60000); long l = limit(), u = sofar(); if (u >= l) { stop(u); return; }   // the next look is set first: a counter that fails once must not end the limit
        next(Math.max(15000, Math.min(60000, (l - u) * 1000 / FAST))); net.stop(); net.watch(Math.max(2L << 20, l - u), look); Entries.changed(m.app, "day_hot"); }
    private void next(long ms) { m.f.h.removeCallbacks(look); m.f.h.postDelayed(look, ms); m.alarms.cancel(wake); H.call(m.alarms, "setExactAndAllowWhileIdle", new Class<?>[]{int.class, long.class, String.class, java.util.concurrent.Executor.class, WorkSource.class, AlarmManager.OnAlarmListener.class}, AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + SLEEP, "hotspot", m.app.getMainExecutor(), null, wake); }   // for a phone that sleeps while its chip goes on forwarding. An ordinary alarm waits for hours when the phone lies still
    private void rest() { m.f.h.removeCallbacks(look); m.alarms.cancel(wake); net.stop(); }
    private void over() { m.f.h.removeCallbacks(over); rest(); if (m.app.prefs.contains(SAVED)) m.app.prefs.edit().remove(SAVED).commit(); Entries.changed(m.app, "day_hot"); }
    private void stop(long u) { rest(); tries = 1; tell("Hotspot switched off", "About " + gb(u) + " used. Switch it on again to start a new count."); m.f.h.postDelayed(again, 6000); m.awake(20000); net.off(shares); }
    /** Only while the very same hotspot is still on: once it was off, a new one belongs to the owner. */
    private void again() { if (tries == 0 || shares.isEmpty()) return; if (tries++ < 3) { m.f.h.postDelayed(again, 6000); net.off(shares); } else tell("The hotspot is still on", "The limit is reached, but it could not be switched off. Please do it yourself."); }
    private void tell(String title, String text) { m.app.getSystemService(NotificationManager.class).notify(NOTE, Features.note(m.app, "day_hot", "Hotspot data limit", NotificationManager.IMPORTANCE_DEFAULT).setOnlyAlertOnce(false).setContentTitle(title).setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).setAutoCancel(true)
        .setContentIntent(PendingIntent.getActivity(m.app, 4, new Intent("android.settings.TETHER_SETTINGS").setPackage("com.android.settings"), PendingIntent.FLAG_IMMUTABLE)).build()); }
    private static String gb(long b) { return b >= 1000000000 ? String.format(Locale.getDefault(), "%.1f GB", b / 1e9) : b / 1000000 + " MB"; }
    String summary() { long l = limit(); return l == 0 ? "Off" : gb(l) + " each time" + (shares.isEmpty() || tries > 0 ? "" : ", about " + gb(sofar()) + " used now"); }

    private static final class Phone implements Net {
        private static final int UID_TETHERING = -5; private final DayMain m; private NetworkStatsManager.UsageCallback cb; Phone(DayMain m) { this.m = m; }
        private NetworkStatsManager nsm() { return m.app.getSystemService(NetworkStatsManager.class); }
        @Override @SuppressWarnings("deprecation") public long used(long from, long to) {
            long n = 0; try (NetworkStats s = nsm().queryDetailsForUid(ConnectivityManager.TYPE_MOBILE, null, from, to, UID_TETHERING)) { NetworkStats.Bucket b = new NetworkStats.Bucket(); while (s != null && s.hasNextBucket()) { s.getNextBucket(b); n += b.getRxBytes() + b.getTxBytes(); } } return n; }
        /** All mobile data of the phone: the hotspot cannot use more than that, so this call never comes too late. */
        @Override @SuppressWarnings("deprecation") public void watch(long bytes, Runnable reached) {
            stop(); cb = new NetworkStatsManager.UsageCallback() { @Override public void onThresholdReached(int type, String subscriber) { if (cb == this) reached.run(); } }; nsm().registerUsageCallback(ConnectivityManager.TYPE_MOBILE, null, bytes, cb, m.f.h); }
        @Override public void stop() { if (cb == null) return; NetworkStatsManager.UsageCallback old = cb; cb = null; nsm().unregisterUsageCallback(old); }
        @Override public void off(List<String> shares) { Set<Integer> kinds = new TreeSet<>(); for (String s : shares) kinds.add(kind(s)); for (int k : kinds) H.call(m.app.getSystemService("tethering"), "stopTethering", new Class<?>[]{int.class}, k); }   // needs TETHER_PRIVILEGED
    }
    /** TetheringManager.TETHERING_WIFI, _USB, _BLUETOOTH, _ETHERNET */
    static int kind(String s) { return s.startsWith("rndis") || s.startsWith("usb") || s.startsWith("ncm") ? 1 : s.startsWith("bt") ? 2 : s.startsWith("eth") ? 5 : 0; }
}
