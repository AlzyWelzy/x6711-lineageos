package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.database.ContentObserver;
import android.media.*;
import android.os.*;
import android.provider.Settings;
import android.telephony.*;
import android.util.Log;
import java.util.Calendar;
/**
 * Restart after a chosen time without an unlock (a stolen phone goes back to fully encrypted), and a weekly refresh at night. One alarm each, nothing else.
 * Until the first unlock after a restart many apps do not run: WhatsApp cannot ring and some alarm clocks stay silent. With a SIM PIN no call at all comes in.
 */
final class NightRestart {
    private static final long HOUR = 3600000L, WEEK = 6 * 24 * HOUR + 12 * HOUR; private static final String IDLE = "idle", NIGHT = "night", NOW = "restart.now"; private static final int NOTE = 43;
    private final Features f; private final Context c; private final AlarmManager alarms; private boolean on, waiting;
    private final BroadcastReceiver rx = new BroadcastReceiver() { @Override public void onReceive(Context x, Intent i) { Features.safe("restart", () -> { if (Intent.ACTION_USER_PRESENT.equals(i.getAction())) { waiting = false; alarms.cancel(pi(IDLE)); } else if (!waiting) begin(); }); } };
    NightRestart(Features f) { this.f = f; c = f.app; alarms = c.getSystemService(AlarmManager.class); }
    private long hours() { return Long.parseLong(f.prefs.getString("restart_idle", "0")); } private boolean weekly() { return f.prefs.getBoolean("restart_weekly", false); }
    private PendingIntent pi(String a) { return PendingIntent.getBroadcast(c, 0, new Intent(c, FeatureReceiver.class).setAction(a), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT); }
    void update() {
        boolean w = hours() > 0; alarms.cancel(pi(IDLE)); waiting = false;
        if (w && !on) { IntentFilter i = new IntentFilter(Intent.ACTION_SCREEN_OFF); i.addAction(Intent.ACTION_USER_PRESENT); c.registerReceiver(rx, i, Context.RECEIVER_EXPORTED); }
        if (!w && on) c.unregisterReceiver(rx);
        on = w; if (weekly()) night(); else alarms.cancel(pi(NIGHT));
    }
    /** Not before the first unlock after a start: the phone is already in its safest state, and it must never restart in a loop. */
    private void begin() {
        if (!f.unlockedOnce() || !c.getSystemService(KeyguardManager.class).isDeviceSecure()) return;
        waiting = true; alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + hours() * HOUR, pi(IDLE));
    }
    private void night() {
        Calendar t = Calendar.getInstance(); t.set(Calendar.HOUR_OF_DAY, 4); t.set(Calendar.MINUTE, 0); if (t.getTimeInMillis() <= System.currentTimeMillis() + 60000) t.add(Calendar.DAY_OF_YEAR, 1);
        alarms.setWindow(AlarmManager.RTC_WAKEUP, t.getTimeInMillis(), 30 * 60000L, pi(NIGHT));
    }
    void fired(String a) {
        if (NOW.equals(a)) { Log.i(Features.TAG, "restart: by the owner"); c.getSystemService(PowerManager.class).reboot(null); return; }
        boolean idle = IDLE.equals(a);
        if (idle ? hours() == 0 || !waiting : !weekly()) return;
        if (!idle) night();
        String no = busy(idle);
        if (no == null) { Log.i(Features.TAG, "restart: " + a); c.getSystemService(PowerManager.class).reboot(null); return; }
        Log.i(Features.TAG, "restart " + a + " not now: " + no);
        if (idle) alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + HOUR / 2, pi(IDLE));
    }
    /** true if a SIM card would ask for its PIN after a restart (then the phone could not ring), or if that cannot be read. */
    static boolean simPin(Context c) {
        TelephonyManager t = c.getSystemService(TelephonyManager.class);
        try {
            java.util.List<SubscriptionInfo> l = c.getSystemService(SubscriptionManager.class).getActiveSubscriptionInfoList(); if (l == null) return false;
            for (SubscriptionInfo s : l) if ((Boolean) H.call(t.createForSubscriptionId(s.getSubscriptionId()), "isIccLockEnabled")) return true;
            return false;
        } catch (RuntimeException e) { Log.w(Features.TAG, "SIM PIN state", e); return true; }
    }
    /** The Google app does not count: it may wait for "Hey Google" all the time. */
    static boolean recording(AudioManager am) { for (AudioRecordingConfiguration r : am.getActiveRecordingConfigurations()) if (r.getClientAudioSource() != 1999 && !"com.google.android.googlequicksearchbox".equals(H.call(r, "getClientPackageName"))) return true; return false; }   // 1999 = MediaRecorder.AudioSource.HOTWORD
    /** The SD card pages have their own process, and this service runs there as long as a job or the Wi-Fi sharing does. */
    @SuppressWarnings("deprecation") private boolean cardJob() { for (ActivityManager.RunningServiceInfo s : c.getSystemService(ActivityManager.class).getRunningServices(Integer.MAX_VALUE)) if (s.service.equals(new ComponentName(c, CardService.class))) return true; return false; }
    /** A computer may be writing to the card. Without a cable nobody does, so a forgotten switch does not hold the restart back for ever. */
    private boolean usbDrive() { if ("off".equals(f.prefs.getString("usbdrive", "off"))) return false; Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)); return b != null && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0; }
    /** Versions before 21 needed one more restart after the very first start before calls worked. Now calls register by themselves (seen on the phone, 1 Jan 2027). Still: if the phone is not ready for calls some minutes after the setup of the very first start, say so. At the second start the count is 2, so this can never repeat. */
    void first() {
        ContentResolver r = c.getContentResolver(); if (Settings.Global.getInt(r, Settings.Global.BOOT_COUNT, 0) != 1) { c.getSystemService(NotificationManager.class).cancel(NOTE); return; }
        if (Settings.Secure.getInt(r, SETUP, 0) != 1) { if (setup == null) r.registerContentObserver(Settings.Secure.getUriFor(SETUP), false, setup = new ContentObserver(f.h) { @Override public void onChange(boolean self) { Features.safe("first start", NightRestart.this::first); } }); return; }
        if (setup != null) { r.unregisterContentObserver(setup); setup = null; }
        f.h.postDelayed(() -> Features.safe("calls ready", this::callsReady), 4 * 60000L);
    }
    /** Only a network that carries calls over the internet protocol (4G, 5G) can miss them, and only a clear "no" counts. */
    private void callsReady() {
        TelephonyManager t = c.getSystemService(TelephonyManager.class); if (t.getSimState() != TelephonyManager.SIM_STATE_READY) return;
        ServiceState s = t.getServiceState(); int n = t.getVoiceNetworkType(); if (s == null || s.getState() != ServiceState.STATE_IN_SERVICE || n != TelephonyManager.NETWORK_TYPE_LTE && n != TelephonyManager.NETWORK_TYPE_NR) return;
        if (!Boolean.FALSE.equals(H.call(t, "isImsRegistered"))) return;
        c.getSystemService(NotificationManager.class).notify(NOTE, Features.note(c, "notices", "Notices", NotificationManager.IMPORTANCE_DEFAULT).setContentTitle("Restart the phone once so that calls work").setContentText("Needed only once after the setup").setOngoing(true)
            .addAction(new Notification.Action.Builder(null, "Restart", pi(NOW)).build()).build());
    }
    private static final String SETUP = "user_setup_complete"; private ContentObserver setup;
    private String busy(boolean idle) {
        if (c.getSystemService(PowerManager.class).isInteractive()) return "screen on";
        if (idle && !c.getSystemService(KeyguardManager.class).isDeviceLocked()) return "not locked";
        if (!idle && SystemClock.elapsedRealtime() < WEEK) return "started less than a week ago";
        AudioManager am = c.getSystemService(AudioManager.class); if (am.getMode() != AudioManager.MODE_NORMAL || am.isMusicActive()) return "call or music";
        if ((Boolean) H.call(c.getSystemService(android.net.wifi.WifiManager.class), "isWifiApEnabled")) return "hotspot";
        if (recording(am)) return "recording"; if (cardJob()) return "SD card job"; if (usbDrive()) return "USB drive";
        AlarmManager.AlarmClockInfo n = alarms.getNextAlarmClock(); if (n != null && n.getTriggerTime() - System.currentTimeMillis() < 8 * HOUR) return "alarm clock within 8 hours";
        if (simPin(c)) return "the SIM card asks for a PIN";
        if (c.getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) < 15) return "battery low";
        return null;
    }
}
