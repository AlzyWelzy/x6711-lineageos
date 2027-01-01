package org.x6711.extras;
import android.app.*;
import android.app.usage.*;
import android.content.*;
import android.net.ConnectivityManager;
import android.os.*;
import android.telephony.*;
import java.util.*;
/** A daily allowance for mobile data. The system counts and calls back when the next step is reached; nothing is polled. Both SIM cards and the hotspot count together. */
final class DayData {
    static final String ON = "day.data.on", OFF = "day.data.off"; private static final String TOLD = "saved_day_data", SWITCHED = "saved_day_off", BASE = "saved_day_base"; private static final int NOTE = 41;
    /** The phone's side, replaced in the tests. */
    interface Net { long used(long from, long to); void watch(long bytes, Runnable reached); void stop(); int sub(); boolean on(int sub); void set(int sub, boolean on); default boolean ready(int sub) { return true; } }
    private final DayMain m; Net net;
    DayData(DayMain m) { this.m = m; net = new Phone(m); }
    long limit() { return Long.parseLong(m.app.prefs.getString("day_data", "0")) * 1000000; } private boolean stops() { return m.app.prefs.getBoolean("day_data_stop", false); }
    /** One note for each SIM card that we switched off: "day:card,day:card". A card that is out of the phone keeps its note until it comes back. */
    private List<String> notes() { String s = m.app.prefs.getString(SWITCHED, ""); return new ArrayList<>(s.isEmpty() ? Collections.emptyList() : Arrays.asList(s.split(","))); }
    private void notes(List<String> l) { SharedPreferences.Editor e = m.app.prefs.edit(); (l.isEmpty() ? e.remove(SWITCHED) : e.putString(SWITCHED, String.join(",", l))).commit(); m.nights(); }
    private static int sub(String note) { return Integer.parseInt(note.substring(note.indexOf(':') + 1)); }
    /** A routine had switched this card off, and it is not the one for data any more. Day 0: due as soon as it is. */
    void owe(int sub) { List<String> l = notes(); for (String s : l) if (sub(s) == sub) return; l.add("0:" + sub); notes(l); }
    boolean waits() { return !notes().isEmpty(); }
    /** The card that is used for data now was switched off by us. */
    boolean isOff() { int now = net.sub(); for (String s : notes()) if (sub(s) == now) return true; return false; }
    private static int today() { return DayLogic.day(System.currentTimeMillis(), TimeZone.getDefault()); }
    /** The system counts in whole UTC hours. In India midnight is in the middle of such an hour, and the system would give half of the late evening to the new day. So the count of that hour is noted at midnight and taken off all day. */
    private static long hour(long t) { return Math.floorDiv(t, DayLogic.HOUR) * DayLogic.HOUR; }
    private static long midnight(int plus) { return DayLogic.midnight(System.currentTimeMillis(), TimeZone.getDefault(), plus); }
    boolean exact() { long t = midnight(1); return limit() > 0 && hour(t) != t; }
    private void note() { long n = System.currentTimeMillis(), t = midnight(0); if (hour(t) != t && n - t < 10 * DayLogic.MIN && !m.app.prefs.getString(BASE, "").startsWith(t + ":")) m.app.prefs.edit().putString(BASE, t + ":" + net.used(hour(t), n + 1000)).commit(); }
    private long used() {
        long n = System.currentTimeMillis(), t = midnight(0); String s = m.app.prefs.getString(BASE, "");
        return hour(t) != t && s.startsWith(t + ":") ? Math.max(0, net.used(hour(t), n + 1000) - Long.parseLong(s.substring(s.indexOf(':') + 1))) : net.used(t, n + 1000);   // without a note (phone off at midnight) the system's estimate
    }
    /** Another limit was chosen: start the day's messages again, and give the data back if it was switched off because of the old limit. */
    void chosen() { m.app.prefs.edit().remove(TOLD).commit(); back(true); cancel(); update(); }
    void stopSwitch() { if (!stops()) { back(true); return; } if (limit() > 0 && used() >= limit()) off(); }
    void update() {
        net.stop(); String t = m.app.prefs.getString(TOLD, ""); int told = t.startsWith(today() + ":") ? Integer.parseInt(t.substring(t.indexOf(':') + 1)) : 0; if (back(false)) { if (told == 0) cancel(); Auto.calm(); }   // a routine "mobile data off" has waited for the limit
        long l = limit(); if (l == 0) { cancel(); return; } note();
        long u = used(); int now = DayLogic.stage(u, l);
        if (now > told) { m.app.prefs.edit().putString(TOLD, today() + ":" + now).commit(); if (now == 100 && stops()) off(); tell(u, l, now); }   // each step only once a day: data that the owner switches on again stays on
        if (now < 100) net.watch(DayLogic.next(u, l), () -> Features.safe("data", this::update));
        Entries.changed(m.app, "day_data");
    }
    private void off() { int sub = net.sub(); if (!net.on(sub)) return; List<String> l = notes(); l.removeIf(s -> sub(s) == sub); l.add(today() + ":" + sub); notes(l); net.set(sub, false); m.f.h.postDelayed(() -> Entries.changed(m.app, "day_data"), 1000); }   // the phone service needs a moment
    /** Switches on only what we switched off, all of it or only what is left from earlier days; true = there was something. A SIM card that is not ready would forget it, and switching on a card that is not used for data would make it the one for data (MultiSimSettingController): then we try again when it is. */
    private boolean back(boolean all) {
        List<String> l = notes(), stay = new ArrayList<>(); boolean any = false; String day = today() + ":"; int now = net.sub();
        for (String s : l) { if (!all && s.startsWith(day)) { stay.add(s); continue; } any = true; int sub = sub(s); if (sub != now || !net.ready(sub)) stay.add(s); else if (!net.on(sub)) net.set(sub, true); }
        if (stay.size() < l.size()) notes(stay); return any;
    }
    void button(boolean on) { if (on) back(true); else off(); long l = limit(); if (l > 0) { long u = used(); tell(u, l, DayLogic.stage(u, l)); } }
    private void cancel() { m.app.getSystemService(NotificationManager.class).cancel(NOTE); }
    private static String gb(long b) { return b >= 1000000000 ? String.format(java.util.Locale.getDefault(), "%.1f GB", b / 1e9) : b / 1000000 + " MB"; }
    private void tell(long u, long l, int step) {
        if (step == 0) { cancel(); return; }
        String use = gb(u) + " of " + gb(l) + " used", action = isOff() ? "Switch on again" : "Switch mobile data off";
        m.app.getSystemService(NotificationManager.class).notify(NOTE, Features.note(m.app, "day_data", "Daily mobile data", NotificationManager.IMPORTANCE_DEFAULT).setOnlyAlertOnce(false)
            .setContentTitle(isOff() ? "Mobile data is off until midnight" : step == 100 ? "Today's mobile data is used up" : "80% of today's mobile data is used").setContentText(use).setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(m.app, 0, new Intent(android.provider.Settings.ACTION_DATA_USAGE_SETTINGS).setPackage("com.android.settings"), PendingIntent.FLAG_IMMUTABLE))
            .addAction(new Notification.Action.Builder(null, action, m.pi(isOff() ? ON : OFF, 0)).build()).build());
    }
    String summary() { long l = limit(); return l == 0 ? "Off" : gb(l) + " a day, " + gb(used()) + " used today" + (isOff() && !net.on(net.sub()) ? ". Off until midnight." : ""); }

    private static final class Phone implements Net {
        private final DayMain m; private NetworkStatsManager.UsageCallback cb; Phone(DayMain m) { this.m = m; }
        private NetworkStatsManager nsm() { return m.app.getSystemService(NetworkStatsManager.class); }
        @Override @SuppressWarnings("deprecation") public long used(long from, long to) {
            try { NetworkStats.Bucket b = nsm().querySummaryForDevice(ConnectivityManager.TYPE_MOBILE, null, from, to); return b == null ? 0 : b.getRxBytes() + b.getTxBytes(); } catch (RemoteException e) { throw new IllegalStateException(e); } }
        @Override @SuppressWarnings("deprecation") public void watch(long bytes, Runnable reached) {
            stop(); cb = new NetworkStatsManager.UsageCallback() { @Override public void onThresholdReached(int type, String subscriber) { if (cb == this) reached.run(); } };
            nsm().registerUsageCallback(ConnectivityManager.TYPE_MOBILE, null, bytes, cb, m.f.h); }
        @Override public void stop() { if (cb == null) return; NetworkStatsManager.UsageCallback old = cb; cb = null; nsm().unregisterUsageCallback(old); }
        @Override public int sub() { return SubscriptionManager.getDefaultDataSubscriptionId(); }
        @Override public boolean ready(int sub) { return SubscriptionManager.getSlotIndex(sub) >= 0; }
        private TelephonyManager tm(int sub) { return m.app.getSystemService(TelephonyManager.class).createForSubscriptionId(sub); }
        @Override public boolean on(int sub) { return tm(sub).isDataEnabledForReason(TelephonyManager.DATA_ENABLED_REASON_USER); }
        @Override public void set(int sub, boolean on) { tm(sub).setDataEnabledForReason(TelephonyManager.DATA_ENABLED_REASON_USER, on); }
    }
}
