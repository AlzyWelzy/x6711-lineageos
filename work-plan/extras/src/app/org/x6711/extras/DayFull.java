package org.x6711.extras;
import android.app.AlarmManager;
import android.content.*;
import android.os.BatteryManager;
import android.text.format.DateFormat;
import java.util.*;
/** Lets the charge limit go some time before the next alarm clock, so that the phone is full in the morning. It only pauses the owner's own limit; it touches no protection. */
final class DayFull {
    static final String GO = "day.full", END = "day.full.end"; static final long LEAD = 90 * DayLogic.MIN, KEEP = 3 * DayLogic.HOUR; private static final String UNTIL = "saved_day_full";
    private final DayMain m; private boolean on;
    private final BroadcastReceiver rx = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { Features.safe("full", () -> { String a = i.getAction(); if (Intent.ACTION_POWER_DISCONNECTED.equals(a)) plan(false); else if (Intent.ACTION_POWER_CONNECTED.equals(a)) plan(true); else update(); }); } };   // the stored battery state is a moment behind these two
    DayFull(DayMain m) { this.m = m; }
    /** The limit is paused now. */
    static boolean lifted(SharedPreferences p) { return p.getLong(UNTIL, 0) > System.currentTimeMillis(); }
    private String mode() { return m.app.prefs.getString("day_full", "off"); } private boolean limited() { return !"0".equals(m.app.prefs.getString("chglimit", "0")); }
    /** Not isCharging(): that is false while the limit holds. */
    private boolean plugged() { Intent b = m.app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)); return b != null && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0; }
    private long by() { AlarmManager.AlarmClockInfo a = m.alarms.getNextAlarmClock(); return DayLogic.fullBy(mode(), a == null ? 0 : a.getTriggerTime(), System.currentTimeMillis(), TimeZone.getDefault()); }
    void update() { plan(plugged()); }
    private void plan(boolean plugged) {
        boolean w = !mode().equals("off") && limited(); m.alarms.cancel(m.pi(GO, 0)); m.alarms.cancel(m.pi(END, 0));
        if (w && !on) { IntentFilter i = new IntentFilter(Intent.ACTION_POWER_CONNECTED); i.addAction(Intent.ACTION_POWER_DISCONNECTED); i.addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED); i.addAction(Intent.ACTION_TIME_CHANGED); i.addAction(Intent.ACTION_TIMEZONE_CHANGED); m.app.registerReceiver(rx, i, Context.RECEIVER_EXPORTED); }   // only the system can send these
        if (!w && on) m.app.unregisterReceiver(rx); on = w;
        if (!w || !plugged) { lift(0); return; }
        long now = System.currentTimeMillis(), until = m.app.prefs.getLong(UNTIL, 0);
        if (until <= now || until > now + LEAD + KEEP) { long t = by(); until = t > 0 && t - LEAD <= now ? t + KEEP : 0; lift(until); if (until == 0) { if (t > 0) m.alarms.setWindow(AlarmManager.RTC_WAKEUP, t - LEAD, 5 * DayLogic.MIN, m.pi(GO, 0)); return; } }
        m.alarms.setWindow(AlarmManager.RTC_WAKEUP, until, 10 * DayLogic.MIN, m.pi(END, 0));
    }
    private void lift(long until) { if (m.app.prefs.getLong(UNTIL, 0) == until) return; m.app.prefs.edit().putLong(UNTIL, until).commit(); m.app.writeConfig(); Entries.changed(m.app, "day_full"); }
    String summary() {
        if (mode().equals("off")) return "Off"; if (!limited()) return "Choose a charge limit first"; if (lifted(m.app.prefs)) return "Charging to 100% now"; long t = by();
        return t == 0 ? "No alarm is set, the limit stays" : "Full by " + DateFormat.getTimeFormat(m.app).format(new Date(t)) + " if it is on the charger";
    }
}
