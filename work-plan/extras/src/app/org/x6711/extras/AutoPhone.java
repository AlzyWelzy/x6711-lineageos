package org.x6711.extras;
import android.app.NotificationManager;
import android.bluetooth.*;
import android.content.*;
import android.media.*;
import android.net.wifi.WifiManager;
import android.os.*;
import android.provider.Settings;
import android.telephony.SubscriptionManager;
import android.util.Log;
import java.util.List;
/** The real settings behind the routines. Order of owners: call, game (both hold everything, see Auto.held), then the helpers that borrow one value for a moment, then the routine. */
final class AutoPhone implements AutoValues.Io {
    private static final long ANSWER = 8000; private final App app; private final ContentResolver r; private final AudioManager am; private String ring; private long asked;
    AutoPhone(App a) { app = a; r = a.getContentResolver(); am = a.getSystemService(AudioManager.class); }
    private WifiManager wm() { return app.getSystemService(WifiManager.class); }
    private BluetoothAdapter bt() { BluetoothManager m = app.getSystemService(BluetoothManager.class); return m == null ? null : m.getAdapter(); }
    private static DayData day() { return DayMain.it == null ? null : DayMain.it.data; }
    /** The line for the root helper: the sound mode. An app can only change it in a way that would also switch every Do Not Disturb off (ZenModeHelper.onSetRingerModeExternal). The helper ignores an old line. */
    String root() { return ring == null || SystemClock.elapsedRealtime() - asked > ANSWER ? "" : "aring=" + asked / 1000 + ":" + ring + "\n"; }
    private int mode() { return (Integer) H.call(am, "getRingerModeInternal"); }
    private boolean waiting() { return ring != null && SystemClock.elapsedRealtime() - asked < ANSWER && !ring.equals(word(mode())); }
    private static String word(int m) { return m == AudioManager.RINGER_MODE_SILENT ? "silent" : m == AudioManager.RINGER_MODE_VIBRATE ? "vibrate" : "ring"; }

    /** In total silence Android itself holds the sound mode at silent and gives the earlier one back; a change would end Do Not Disturb. */
    private boolean zenHolds() {
        NotificationManager n = app.getSystemService(NotificationManager.class); int f = n.getCurrentInterruptionFilter(); if (f <= NotificationManager.INTERRUPTION_FILTER_ALL) return false; if (f != NotificationManager.INTERRUPTION_FILTER_PRIORITY) return true;
        NotificationManager.Policy p = (NotificationManager.Policy) H.call(n, "getConsolidatedNotificationPolicy"); return p == null || (Boolean) GameLevers.call(H.cls("android.service.notification.ZenModeConfig"), "areAllPriorityOnlyRingerSoundsMuted", new Class<?>[]{NotificationManager.Policy.class}, p); }
    private boolean plane() { return Settings.Global.getInt(r, Settings.Global.AIRPLANE_MODE_ON, 0) != 0; }
    /** While the phone starts, Wi-Fi and Bluetooth still look switched off: that would be written down as the owner's value. Battery Saver sorts itself out at the end of the start. */
    private static boolean starting() { return !GameLevers.prop("sys.boot_completed").equals("1"); }
    /** Do Not Disturb silences this kind of sound: Android then reads 0 and drops a new volume without a word, so the value has to wait. "Alarms only" leaves media alone in this Android. */
    boolean muted(int category) { NotificationManager n = app.getSystemService(NotificationManager.class); int f = n.getCurrentInterruptionFilter(); return muted(f, f == NotificationManager.INTERRUPTION_FILTER_PRIORITY ? (NotificationManager.Policy) H.call(n, "getConsolidatedNotificationPolicy") : null, category); }
    static boolean muted(int filter, NotificationManager.Policy p, int category) { return filter == NotificationManager.INTERRUPTION_FILTER_NONE || filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY && (p == null || (p.priorityCategories & category) == 0); }
    @Override public boolean busy(String n, String wish) {
        if (starting() && (n.equals("wifi") || n.equals("bt") || n.equals("saver"))) return true;
        switch (n) {
            case "mode": return waiting() || zenHolds();
            case "ring": return waiting() || zenHolds() || mode() != AudioManager.RINGER_MODE_NORMAL || app.prefs.contains("saved_ring");
            case "music": return app.prefs.contains("saved_day_vol") || muted(NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA);   // the sleep timer fades
            case "alarm": return app.prefs.contains("saved_alarm") || muted(NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS);     // the theft alarm
            case "rate": return app.prefs.contains("saved_rate");       // an app with its own speed is in front
            case "wifi": { int s = wm().getWifiState(); return s == WifiManager.WIFI_STATE_ENABLING || s == WifiManager.WIFI_STATE_DISABLING || plane() || (Boolean) H.call(wm(), "isWifiApEnabled"); }
            case "bt": { BluetoothAdapter a = bt(); if (a == null) return false; int s = a.getState(); return s == BluetoothAdapter.STATE_TURNING_ON || s == BluetoothAdapter.STATE_TURNING_OFF || plane(); }
            case "data": { DayData d = day(); return d == null || d.isOff() || SystemClock.elapsedRealtime() < 5 * 60000 && d.net.sub() == SubscriptionManager.INVALID_SUBSCRIPTION_ID; }   // the daily limit wins; after a restart the SIM card needs a moment
            case "saver": return !"off".equals(wish) && Auto.plugged(Auto.battery(app));   // Android switches it off on the charger and takes no orders there
        }
        return false; }
    private static final long SOON = 15 * 60000, START = 60000; private long rings;   // rings: when the next alarm clock has surely begun to sound
    /** An alarm clock that rings, or rings within a quarter of an hour (also after "snooze"), does not get quieter because a routine ends. */
    @Override public boolean later(String n, String old) {
        if (!n.equals("alarm") || Integer.parseInt(old.substring(old.indexOf(':') + 1)) >= volume(AudioManager.STREAM_ALARM, type(old))) return false;
        for (AudioPlaybackConfiguration a : am.getActivePlaybackConfigurations()) if (a.getAudioAttributes().getUsage() == AudioAttributes.USAGE_ALARM && VoipRecorder.started(a)) return true;
        long now = System.currentTimeMillis(); android.app.AlarmManager.AlarmClockInfo a = app.getSystemService(android.app.AlarmManager.class).getNextAlarmClock(); if (a != null && a.getTriggerTime() - now < SOON) rings = a.getTriggerTime() + START;
        return now < rings && rings - now <= SOON + START; }
    /** Another SIM card is used for data now. Switching data on for the old one would make it the one for data again (MultiSimSettingController), so it gets its data back when it is used again. */
    @Override public boolean passed(String n, String old) { if (!n.equals("data") || type(old) == day().net.sub()) return false; if (old.endsWith(":on")) day().owe(type(old)); return true; }
    @Override public boolean slow(String n) { return n.equals("mode") || n.equals("wifi") || n.equals("bt") || n.equals("data"); }   // data: the phone service only takes a note (DataSettingsManager)

    @Override public String value(String n, String w, String near) {
        switch (n) {
            case "mode": return w;
            case "ring": case "music": case "alarm": { int s = stream(n), lo = Math.max(n.equals("music") ? 0 : 1, am.getStreamMinVolume(s)), hi = am.getStreamMaxVolume(s); return (near == null ? device(s).getInternalType() : type(near)) + ":" + Math.max(lo, Math.round(hi * Integer.parseInt(w) / 100f)); }
            case "bright": return w.equals("auto") ? "1" : "0:" + light(Integer.parseInt(w));
            case "rate": return w.equals("120") ? "120.0|120.0" : "0.0|" + w + ".0";
            case "wifi": return w; case "bt": return bt() == null ? null : w; case "saver": return w;
            case "data": { int s = near == null ? day().net.sub() : type(near); return s == SubscriptionManager.INVALID_SUBSCRIPTION_ID || !day().net.ready(s) ? null : s + ":" + w; }
        }
        throw new IllegalArgumentException(n); }
    @Override public String read(String n, String like) {
        switch (n) {
            case "mode": return word(mode());
            case "ring": case "music": case "alarm": { int t = type(like); return t + ":" + volume(stream(n), t); }
            case "bright": { boolean auto = Settings.System.getInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1; String v = Settings.System.getString(r, Settings.System.SCREEN_BRIGHTNESS); return auto ? like.equals("1") ? like : "1:" + v : near(like, v); }
            case "rate": return Settings.System.getString(r, "min_refresh_rate") + "|" + Settings.System.getString(r, "peak_refresh_rate");
            case "wifi": return wm().getWifiState() == WifiManager.WIFI_STATE_ENABLED ? "on" : "off";
            case "bt": return bt().getState() == BluetoothAdapter.STATE_ON ? "on" : "off";
            case "data": { int s = type(like); return s + ":" + (day().net.on(s) ? "on" : "off"); }
            case "saver": return Settings.Global.getInt(r, "low_power", 0) + Settings.Global.getInt(r, "low_power_sticky", 0) != 0 ? "on" : "off";   // sticky: comes back by itself after the charger
        }
        throw new IllegalArgumentException(n); }
    /** The display service rounds: one step more or less is still our value. */
    private static String near(String like, String v) { try { if (like.startsWith("0:") && Math.abs(Integer.parseInt(like.substring(2)) - Integer.parseInt(v)) <= 1) return like; } catch (NumberFormatException e) { /* not set yet */ } return "0:" + v; }
    @Override public void write(String n, String v) {
        Log.i(Features.TAG, "routine: " + n + " = " + v);
        switch (n) {
            case "mode": ring = v; asked = SystemClock.elapsedRealtime(); app.writeConfig(); return;
            case "ring": case "music": case "alarm": volume(stream(n), type(v), Integer.parseInt(v.substring(v.indexOf(':') + 1))); return;
            case "bright": { String l = v.length() > 2 ? v.substring(2) : null; if (l != null && !l.equals("null")) Settings.System.putString(r, Settings.System.SCREEN_BRIGHTNESS, l); Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, v.startsWith("1") ? 1 : 0); return; }
            case "rate": { String[] x = v.split("\\|", 2); put("peak_refresh_rate", x[1]); put("min_refresh_rate", x[0]); return; }
            case "wifi": wm().setWifiEnabled(v.equals("on")); return;
            case "bt": if (v.equals("on")) bt().enable(); else bt().disable(); return;
            case "data": day().net.set(type(v), v.endsWith(":on")); return;
            case "saver": if (v.equals("off")) Settings.Global.putInt(r, "low_power_sticky", 0); H.call(app.getSystemService(PowerManager.class), "setPowerSaveModeEnabled", new Class<?>[]{boolean.class}, v.equals("on")); return;   // not through the setting low_power: then neither the charger nor the owner's tile could switch it off (BatterySaverStateMachine)
        }
        throw new IllegalArgumentException(n); }
    private void put(String k, String v) { Settings.System.putString(r, k, "null".equals(v) ? null : v); }

    // ---- volume belongs to one output: what was changed on the earbuds must go back to the earbuds, also when they are gone
    private static int stream(String n) { return n.equals("ring") ? AudioManager.STREAM_RING : n.equals("alarm") ? AudioManager.STREAM_ALARM : AudioManager.STREAM_MUSIC; }
    private static int type(String v) { return Integer.parseInt(v.substring(0, v.indexOf(':'))); }
    private AudioDeviceAttributes device(int stream) {
        @SuppressWarnings("unchecked") List<AudioDeviceAttributes> l = (List<AudioDeviceAttributes>) H.call(am, "getDevicesForAttributes", new Class<?>[]{AudioAttributes.class}, new AudioAttributes.Builder().setUsage(stream == AudioManager.STREAM_MUSIC ? AudioAttributes.USAGE_MEDIA : stream == AudioManager.STREAM_ALARM ? AudioAttributes.USAGE_ALARM : AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build());
        for (AudioDeviceAttributes d : l) if (d.getInternalType() == SPEAKER) return d; return l.isEmpty() ? new AudioDeviceAttributes(SPEAKER, "") : l.get(0); }
    private static final int SPEAKER = 2;   // AudioSystem.DEVICE_OUT_SPEAKER
    private int volume(int s, int type) { return device(s).getInternalType() == type ? am.getStreamVolume(s) : volumes().getDeviceVolume(new VolumeInfo.Builder(s).build(), new AudioDeviceAttributes(type, "")).getVolumeIndex(); }
    /** Where music comes out now. */
    int output() { return device(AudioManager.STREAM_MUSIC).getInternalType(); }
    void volume(int s, int type, int v) { if (device(s).getInternalType() == type) am.setStreamVolume(s, v, 0); else volumes().setDeviceVolume(new VolumeInfo.Builder(s).setVolumeIndex(v).build(), new AudioDeviceAttributes(type, "")); }
    private AudioDeviceVolumeManager volumes() { return new AudioDeviceVolumeManager(app); }

    /** The slider of Android is not even: half of the slider is about a twelfth of the light (BrightnessUtils). Never darker than 6 of 255: the screen must stay readable. */
    static int light(int percent) { float p = percent / 100f; double l = p <= .5f ? p * p * 4 : Math.exp((p - .55991073) / .17883277) + .28466892; return (int) Math.max(6, Math.min(255, Math.round(1 + 254 * l / 12))); }
}
