package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.telecom.*;
import java.util.*;
/** Who may ring, a reminder of missed calls, and a short vibration when a call starts or ends. Works on SIM calls that Telecom reports to CallWatch; between calls nothing runs. Numbers stay in memory for ten minutes and are never stored or sent; only the time of the last emergency call is stored. */
final class DayCalls {
    static final String AGAIN = "day.missed"; private static final String SOS = "saved_sos"; private static final long LATELY = 10 * DayLogic.MIN;
    /** What is asked about a number, replaced in the tests. */
    interface Book { DayLogic.Who who(String number); boolean calledByOwner(String number); int unseen(long since); }
    private static final class One { boolean incoming, checked, active, emergency, dark; String number; int state = -1; }
    private final DayMain m; Book book; private final Map<Object, One> now = new HashMap<>(); private final List<Map.Entry<String, Long>> tries = new ArrayList<>(); private MediaPlayer loud; private static volatile boolean quiet;
    private int left; private long since; private boolean waiting;
    private final BroadcastReceiver here = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { missedOff(); } };
    DayCalls(DayMain m) { this.m = m; book = new Phone(m.app); }
    private boolean is(String k) { return m.app.prefs.getBoolean(k, false); } private AudioManager am() { return m.app.getSystemService(AudioManager.class); } private Vibrator vib() { return m.app.getSystemService(Vibrator.class); }
    private int every() { return Integer.parseInt(m.app.prefs.getString("day_missed", "0")); }
    private boolean any() { return is("day_vip") || is("day_twice") || is("day_unknown") || is("day_feel") || every() > 0; }

    // ---- called by CallWatch
    static void seen(Call c) { DayMain d = DayMain.it; if (d == null) return; Features.safe("call", () -> {
        Call.Details x = c.getDetails(); if (x == null) return; PhoneAccountHandle a = x.getAccountHandle(); Uri u = x.getHandle();
        if (a != null && !"com.android.phone".equals(a.getComponentName().getPackageName()) || !c.getChildren().isEmpty()) return;
        boolean e = x.hasProperty(Call.Details.PROPERTY_EMERGENCY_CALLBACK_MODE) || x.hasProperty(Call.Details.PROPERTY_NETWORK_IDENTIFIED_EMERGENCY_CALL);
        boolean in = x.getCallDirection() == Call.Details.DIRECTION_INCOMING; String n = u == null ? null : u.getSchemeSpecificPart();
        if (!in && (e || !SimCalls.blank(n) && SimRecorder.emergency(d.app, n))) d.app.prefs.edit().putLong(SOS, System.currentTimeMillis()).apply();   // also while all switches are off: Android does not write these calls into the call list
        if (d.calls.now.containsKey(c) || d.calls.any()) d.calls.state(c, in, n, e, x.getState(), x.getDisconnectCause() != null && x.getDisconnectCause().getCode() == DisconnectCause.LOCAL); }); }
    static void gone(Call c) { if (DayMain.it != null) Features.safe("call", () -> DayMain.it.calls.ended(c)); }
    /** The owner pressed a volume key or the power key, or turned the phone over. */
    static void hush() { if (DayMain.it != null) Features.safe("call", DayMain.it.calls::stopLoud); }
    /** The ringing call was made quiet: do not say its name either. */
    static boolean quiet() { return quiet; }

    void state(Object id, boolean incoming, String number, boolean emergency, int state, boolean byOwner) {
        One o = now.computeIfAbsent(id, k -> new One()); if (o.state == state) return; o.state = state; o.incoming = incoming; o.emergency = emergency; if (number != null) o.number = number;
        if (state == Call.STATE_RINGING) { if (incoming && !o.checked) { o.checked = true; o.dark = !m.app.getSystemService(PowerManager.class).isInteractive() && !locked(); ringing(o); } return; }
        stopLoud(); quiet = false;
        if (state == Call.STATE_ACTIVE && !o.active) { o.active = true; if (!incoming) feel(0, 60); }
        if (state == Call.STATE_DISCONNECTED && o.active && !byOwner) feel(0, 60, 120, 60);
    }
    void ended(Object id) {
        One o = now.remove(id); if (o == null) return; if (o.incoming && !o.active) { stopLoud(); quiet = false; missed(o); } }
    private void feel(long... pattern) { if (is("day_feel")) vib().vibrate(VibrationEffect.createWaveform(pattern, -1), VibrationAttributes.createForUsage(VibrationAttributes.USAGE_COMMUNICATION_REQUEST)); }

    // ---- who may ring
    private boolean dnd() { return m.app.getSystemService(NotificationManager.class).getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL; }
    /** They may call back from any number, also a hidden one. A time in the future (the clock was changed) counts too. */
    private boolean afterEmergency() { return System.currentTimeMillis() - m.app.prefs.getLong(SOS, 0) < 12 * DayLogic.HOUR; }
    private void ringing(One o) {
        quiet = false; boolean vip = is("day_vip"), twice = is("day_twice"), strangers = is("day_unknown") && !afterEmergency(); if (!vip && !twice && !strangers || o.emergency) return;
        long t = SystemClock.elapsedRealtime(); tries.removeIf(e -> t - e.getValue() > LATELY); if (o.number != null && !o.number.isEmpty()) tries.add(new AbstractMap.SimpleEntry<>(o.number, t));
        int n = 0; for (Map.Entry<String, Long> e : tries) if (DayLogic.same(e.getKey(), o.number)) n++;
        for (One x : now.values()) if (x != o && x.state != Call.STATE_DISCONNECTED) return;   // a second call during a call only knocks
        int mode = am().getMode(); if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION) return;
        final int calls = n; final boolean off = am().getRingerMode() != AudioManager.RINGER_MODE_NORMAL, dnd = dnd(); if (off ? dnd || !vip && !twice : !strangers) return;
        new Thread(() -> Features.safe("who", () -> {
            DayLogic.Who w = o.number == null || o.number.isEmpty() ? DayLogic.Who.STRANGER : book.who(o.number); boolean known = !off && w == DayLogic.Who.STRANGER && book.calledByOwner(o.number);
            DayLogic.Ring r = DayLogic.ring(off, dnd, vip, twice, strangers, w, calls, known);
            m.f.h.post(() -> Features.safe("ring", () -> { if (o.state != Call.STATE_RINGING) return; if (r == DayLogic.Ring.LOUD) loud(); if (r == DayLogic.Ring.QUIET) { quiet = true; m.f.ringer.hush(); m.app.getSystemService(TelecomManager.class).silenceRinger(); } })); })).start();
    }
    /** Rings on the alarm volume: the owner's silent mode and all volumes stay as they are, so nothing has to be put back. */
    private void loud() {
        if (loud != null) return;
        for (Uri u : new Uri[]{Settings.System.DEFAULT_RINGTONE_URI, Settings.System.DEFAULT_ALARM_ALERT_URI}) {
            MediaPlayer p = new MediaPlayer();
            try { p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()); p.setDataSource(m.app, u); p.setLooping(true); p.prepare(); p.start(); loud = p; return; }
            catch (Exception e) { p.release(); android.util.Log.w(Features.TAG, "ringtone", e); }
        }
    }
    boolean isLoud() { return loud != null; }
    private void stopLoud() { if (loud == null) return; MediaPlayer p = loud; loud = null; p.release(); }

    // ---- missed calls
    private boolean locked() { return m.app.getSystemService(KeyguardManager.class).isKeyguardLocked(); }
    private void missed(One o) {
        if (every() == 0 || !o.dark && m.app.getSystemService(PowerManager.class).isInteractive() && !locked()) return;   // the owner is looking at the phone; without a screen lock it can also be the call that switched the screen on
        left = 3; since = System.currentTimeMillis() - DayLogic.HOUR; if (!waiting) { waiting = true; m.app.registerReceiver(here, new IntentFilter(Intent.ACTION_USER_PRESENT), Context.RECEIVER_EXPORTED); } next();
    }
    private void next() { m.alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + every() * DayLogic.MIN, m.pi(AGAIN, 0)); }
    /** Rejected and answered calls are not "missed" in the call list, so they never remind. */
    void remind() {
        if (!waiting) return; if (every() == 0 || left <= 0 || book.unseen(since) == 0) { missedOff(); return; } left--;
        int r = am().getRingerMode(); if (now.isEmpty() && !dnd() && r != AudioManager.RINGER_MODE_SILENT) {
            vib().vibrate(VibrationEffect.createWaveform(new long[]{0, 250, 200, 250}, -1), VibrationAttributes.createForUsage(VibrationAttributes.USAGE_NOTIFICATION));
            if (r == AudioManager.RINGER_MODE_NORMAL) { Ringtone t = RingtoneManager.getRingtone(m.app, Settings.System.DEFAULT_NOTIFICATION_URI); if (t != null) { t.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build()); t.play(); } } }
        if (left > 0) next(); else missedOff();
    }
    void missedOff() { m.alarms.cancel(m.pi(AGAIN, 0)); if (waiting) { waiting = false; m.app.unregisterReceiver(here); } }
    boolean isWaiting() { return waiting; }

    private static final class Phone implements Book {
        private final App c; Phone(App c) { this.c = c; }
        @Override public DayLogic.Who who(String number) {
            Uri u = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number));
            try (Cursor q = c.getContentResolver().query(u, new String[]{ContactsContract.PhoneLookup.STARRED}, null, null, null)) {
                if (q == null) return DayLogic.Who.UNKNOWN_STATE; DayLogic.Who w = DayLogic.Who.STRANGER; while (q.moveToNext()) { if (q.getInt(0) == 1) return DayLogic.Who.FAVOURITE; w = DayLogic.Who.CONTACT; } return w;
            } catch (RuntimeException e) { return DayLogic.Who.UNKNOWN_STATE; }   // before the first unlock: ring as usual
        }
        /** Called by the owner in the last 30 days. When in doubt: true, so that it rings. */
        @Override public boolean calledByOwner(String number) {
            long t = System.currentTimeMillis();
            try (Cursor q = c.getContentResolver().query(CallLog.Calls.CONTENT_URI, new String[]{CallLog.Calls.NUMBER}, CallLog.Calls.TYPE + "=" + CallLog.Calls.OUTGOING_TYPE + " AND " + CallLog.Calls.DATE + ">" + (t - 30 * 24 * DayLogic.HOUR), null, null)) {
                if (q == null) return true; while (q.moveToNext()) if (DayLogic.same(q.getString(0), number)) return true; return false;
            } catch (RuntimeException e) { return true; }
        }
        @Override public int unseen(long since) {
            try (Cursor q = c.getContentResolver().query(CallLog.Calls.CONTENT_URI, new String[]{CallLog.Calls._ID}, CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE + " AND " + CallLog.Calls.NEW + "=1 AND " + CallLog.Calls.DATE + ">" + since, null, null)) { return q == null ? 0 : q.getCount(); } catch (RuntimeException e) { return 0; }
        }
    }
}
