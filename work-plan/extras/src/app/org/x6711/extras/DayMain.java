package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.os.*;
import android.telephony.CarrierConfigManager;
import java.util.*;
/** Everyday features: starts them, passes on changed settings and answers Settings. A feature that is off has no listener, no alarm and no thread. */
final class DayMain {
    static final String NIGHT = "day.midnight"; static DayMain it;
    final App app; final Features f; final AlarmManager alarms; final DayLock lock; final DayData data; final DayCalls calls; final DayFull full; final DaySleep sleep; final DayTimers timers; final DayHot hot; private boolean clock;
    private final BroadcastReceiver rx = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { newDay(); } };
    private DayMain(App a) { app = a; f = a.features; alarms = a.getSystemService(AlarmManager.class); lock = new DayLock(this); data = new DayData(this); calls = new DayCalls(this); full = new DayFull(this); sleep = new DaySleep(this); timers = new DayTimers(this); hot = new DayHot(this); }

    /** Nothing in here may stop the app: it is started again at once by the system, so a crash would never end. */
    static void start(App a) {
        DayMain d; try { d = new DayMain(a); } catch (RuntimeException | LinkageError e) { android.util.Log.e(Features.TAG, "everyday", e); return; } it = d;
        Features.safe("lock bars", d.lock::update); Features.safe("full", d.full::update); Features.safe("sleep", d.sleep::start); Features.safe("hotspot", d.hot::update); d.afterBoot();
    }
    /** The counters of the system and the SIM card are ready only after the start and the first unlock; until then BOOT_COMPLETED is still to come. */
    void afterBoot() { if (f.unlockedOnce()) newDay(); }

    /** The switches; the rows with choices are in the manifest. */
    static void rows() {
        String s = "more_security_privacy_settings", t = "x6711_theft", r = "x6711_ring";
        Entries.add(s, t, 6, "day_lock_power", "No power menu while locked", "A thief cannot simply switch the phone off. The emergency button on the PIN page stays. Holding the keys for about ten seconds still forces a restart.", true, "power off", "stolen", "switch off", "shutdown");
        Entries.add(s, t, 7, "day_lock_qs", "No quick settings while locked", "Nobody can turn on flight mode or turn off mobile data without your PIN. The torch tile also waits until you unlock.", true, "stolen", "airplane mode", "flight mode", "tiles");
        Entries.add("wireless", null, 25, "day_data_stop", "Mobile data off at the daily limit", "It comes back at midnight, or when you switch it on yourself. Internet calls stop too. Needs a daily limit.", true, "data limit", "daily data", "data cap");
        Entries.add("sound", r, 5, "day_vip", "Favourites always ring", "Contacts with a star ring even when the phone is silent, as loud as your alarm. Do Not Disturb has its own list of people.", true, "emergency bypass", "silent", "starred", "important contacts");
        Entries.add("sound", r, 6, "day_twice", "Third call in ten minutes rings", "Also when the phone is silent, as loud as your alarm. Helps to find the phone at home. Not in Do Not Disturb.", true, "repeat callers", "find phone", "silent", "urgent");
        Entries.add("sound", r, 7, "day_unknown", "Quiet calls from unknown numbers", "Numbers that are not in your contacts only show on the screen. They ring when they call again within ten minutes, or if you called them in the last 30 days. Hidden numbers stay quiet. Deliveries and doctors can be missed.", true, "spam", "silence unknown callers", "stranger");
        Entries.add("sound", r, 9, "day_feel", "Feel when a call starts and ends", "One short vibration when the other person answers, two when the call ends on their side or drops", true, "vibrate", "answered", "connected", "hang up");
    }
    private static Bundle one(String k, Object v) { Bundle b = new Bundle(); if (v instanceof Boolean) b.putBoolean(k, (Boolean) v); else b.putString(k, (String) v); return b; }
    /** null = the normal answer. */
    static Bundle answer(Context c, String method, String key, Bundle x) {
        if (it == null || !key.startsWith("day_")) return null;
        if (method.equals("onCheckedChanged") && x.getBoolean("checked_state")) {
            String no = key.startsWith("day_lock") && !c.getSystemService(KeyguardManager.class).isDeviceSecure() ? "Set a screen lock with a PIN or pattern first" : key.equals("day_data_stop") && it.data.limit() == 0 ? "Choose a daily limit first" : null;
            if (no != null) { Bundle r = one("set_checked_error", true); r.putString("set_checked_error_message", no); return r; } }
        if (!method.equals("getDynamicSummary")) return null;
        String s = null; try { s = key.equals("day_data") ? it.data.summary() : key.equals("day_sleep") ? it.sleep.summary() : key.equals("day_full") ? it.full.summary() : key.equals("day_timers") ? it.timers.summary() : key.equals("day_hot") ? it.hot.summary() : null; } catch (RuntimeException e) { android.util.Log.w(Features.TAG, key, e); }
        return s == null ? null : one(Entries.S + "summary", s);
    }
    /** true = one of ours; the root helper has nothing to do with it. */
    static boolean changed(String k) {
        DayMain d = it; if (d == null) return k.startsWith("day_");
        if (k.equals("chglimit")) { Features.safe(k, d.full::update); return false; }
        if (!k.startsWith("day_")) return false;
        if (k.startsWith("day_lock")) Features.safe(k, d.lock::update);
        else if (k.equals("day_data")) Features.safe(k, d.data::chosen);
        else if (k.equals("day_data_stop")) Features.safe(k, d.data::stopSwitch);
        else if (k.equals("day_hot")) Features.safe(k, d.hot::update);
        else if (k.equals("day_full")) Features.safe(k, d.full::update);
        else if (k.equals("day_sleep")) Features.safe(k, d.sleep::update);
        else if (k.equals("day_missed")) Features.safe(k, d.calls::missedOff);
        else if (k.startsWith("day_t_")) { Features.safe(k, d.timers::update); Entries.changed(d.app, "day_timers"); }
        if (k.equals("day_data") || k.startsWith("day_t_")) d.nights();
        return true;
    }

    // ---- alarms and buttons, all through one receiver of our own
    PendingIntent pi(String action, int number) { return PendingIntent.getBroadcast(app, number, new Intent(app, DayReceiver.class).setAction(action), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT); }
    /** Keeps the phone awake for the few seconds that the work after an alarm takes. */
    void awake(long ms) { app.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "x6711:day").acquire(ms); }
    void fired(Intent i) {
        String a = i.getAction() == null ? "" : i.getAction();
        switch (a) {
            case Intent.ACTION_BOOT_COMPLETED: Features.safe("lock bars", lock::update); afterBoot(); break;   // without a lock screen nobody tells us that the phone is open
            case NIGHT: awake(5000); newDay(); break;
            case DayData.ON: case DayData.OFF: data.button(a.equals(DayData.ON)); break;
            case DayFull.GO: case DayFull.END: awake(10000); full.update(); break;
            case DaySleep.END: sleep.end(); break;
            case DaySleep.STOP: case DaySleep.MORE: sleep.button(a.equals(DaySleep.MORE)); break;
            case DayCalls.AGAIN: awake(5000); calls.remind(); break;
            case DayTimers.REACHED: timers.update(); break;
            case DayTimers.LATER: timers.later(); break;
        }
    }
    private void newDay() { Features.safe("data", data::update); if (f.unlockedOnce()) Features.safe("timers", timers::update); nights(); }
    /** One alarm at midnight, only while something counts per day. It wakes the phone only if mobile data has to come back, or if the count of the evening must be noted at that moment (see DayData). */
    void nights() { Features.safe("nights", this::night); }
    private void night() {
        boolean w = data.limit() > 0 || data.waits() || timers.any(); PendingIntent p = pi(NIGHT, 0); alarms.cancel(p);
        if (w != clock) { clock = w; if (w) { IntentFilter i = new IntentFilter(Intent.ACTION_TIME_CHANGED); i.addAction(Intent.ACTION_TIMEZONE_CHANGED); i.addAction(CarrierConfigManager.ACTION_CARRIER_CONFIG_CHANGED); i.addAction("android.intent.action.ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED"); app.registerReceiver(rx, i, Context.RECEIVER_EXPORTED); } else app.unregisterReceiver(rx); }   // only the system can send these; the last two come when a SIM card is ready and when another one is used for data
        if (!w) return; long t = DayLogic.midnight(System.currentTimeMillis(), TimeZone.getDefault(), 1) + 2000;
        if (data.exact()) try { alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, p); return; } catch (SecurityException e) { /* the normal alarm below */ }
        if (data.isOff()) alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, p); else alarms.setWindow(AlarmManager.RTC, t, DayLogic.MIN * 10, p);
    }
}
