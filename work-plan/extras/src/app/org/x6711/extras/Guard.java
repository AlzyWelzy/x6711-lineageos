package org.x6711.extras;
import android.app.*;
import android.app.admin.DevicePolicyManager;
import android.content.*;
import android.hardware.*;
import android.media.*;
import android.os.*;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import android.util.Log;
/**
 * Theft alarm (unplugged or moved while locked) and lock on SIM removal. Uses only broadcasts and the hardware motion detectors that sleep with the phone.
 * Once the alarm sounds, only unlocking stops it (ACTION_USER_PRESENT). After three minutes it pauses and waits for the next movement.
 */
final class Guard implements SensorEventListener {
    private static final String SIM = "android.telephony.action.SIM_CARD_STATE_CHANGED"; private static final int GRACE = 5000, LONGEST = 180000, SETTLE = 8000;
    private final Features f; private final Context c; private final SensorManager sm; private final AudioManager am;
    private boolean on, moving, loud; private long from; private final boolean[] had = new boolean[2]; private MediaPlayer mp; private ToneGenerator tone;
    private final Runnable go = () -> Features.safe("alarm", this::alarm), pause = () -> Features.safe("alarm", this::pause), keep = () -> Features.safe("alarm", this::keepLoud);
    private final TriggerEventListener walk = new TriggerEventListener() { @Override public void onTrigger(TriggerEvent e) { f.h.post(() -> Features.safe("move", () -> { if (!moving) return; suspicious("moved"); request(); })); } };
    private final BroadcastReceiver rx = new BroadcastReceiver() { @Override public void onReceive(Context x, Intent i) { Features.safe("guard", () -> event(i.getAction())); } };
    Guard(Features f) { this.f = f; c = f.app; sm = c.getSystemService(SensorManager.class); am = c.getSystemService(AudioManager.class); }
    boolean armed() { return f.prefs.getBoolean("g_armed", false); } private boolean unplug() { return f.prefs.getBoolean("g_unplug", false); } private boolean sim() { return f.prefs.getBoolean("g_sim", false); }
    private boolean locked() { return c.getSystemService(KeyguardManager.class).isKeyguardLocked(); }
    void update() {
        if (loud && locked()) return;   // whatever was switched: a sounding alarm ends only when the phone is unlocked, and event() calls this again then
        if (loud || f.h.hasCallbacks(go) && !armed() && !unplug()) quiet(); else if (!loud) volumeBack();   // also a volume left over from a crash
        if (on) { c.unregisterReceiver(rx); on = false; } stopMotion();
        if (!armed() && !unplug() && !sim()) return;
        IntentFilter i = new IntentFilter();
        if (armed() || unplug()) { i.addAction(Intent.ACTION_POWER_DISCONNECTED); i.addAction(Intent.ACTION_POWER_CONNECTED); i.addAction(Intent.ACTION_USER_PRESENT); }
        if (armed()) { i.addAction(Intent.ACTION_SCREEN_OFF); if (!c.getSystemService(PowerManager.class).isInteractive()) startMotion(); }
        if (sim()) { i.addAction(SIM); sims(true); }
        c.registerReceiver(rx, i, Context.RECEIVER_EXPORTED); on = true;   // all of these are protected broadcasts
    }
    private void event(String a) {
        switch (a) {
            case Intent.ACTION_USER_PRESENT: quiet(); if (armed()) f.prefs.edit().putBoolean("g_armed", false).commit(); else update(); break;   // the owner is back
            case Intent.ACTION_SCREEN_OFF:
                if (!locked()) lockNow();   // with "lock some time after the screen goes off" the alarm would otherwise wait for that time
                stopMotion(); startMotion(); break;
            case Intent.ACTION_POWER_DISCONNECTED: suspicious("unplugged"); break;
            case Intent.ACTION_POWER_CONNECTED: if (!loud && !armed()) f.h.removeCallbacks(go); break;   // only a loose plug
            case SIM: sims(false); break;
        }
    }
    /** Starts at once, so there is no gap when the phone falls asleep quickly. What happens in the first 8 seconds is the owner putting the phone down and does not count. */
    private void startMotion() {
        if (moving || !armed()) return; moving = true; from = SystemClock.elapsedRealtime() + SETTLE; request();
        Sensor t = sm.getDefaultSensor(22, true); if (t != null) sm.registerListener(this, t, SensorManager.SENSOR_DELAY_NORMAL, f.h);   // tilt detector: wakes the phone when it is picked up
    }
    private void request() { Sensor s = sm.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION); if (s != null) sm.requestTriggerSensor(walk, s); }   // reports once, then has to be asked again
    private void stopMotion() {
        if (!moving) return; moving = false;
        Sensor s = sm.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION); if (s != null) sm.cancelTriggerSensor(walk, s); sm.unregisterListener(this);
    }
    @Override public void onSensorChanged(SensorEvent e) { Features.safe("move", () -> suspicious("picked up")); } @Override public void onAccuracyChanged(Sensor s, int a) {}

    private void suspicious(String why) {
        if (loud || f.h.hasCallbacks(go) || !locked() || (!why.equals("unplugged") && SystemClock.elapsedRealtime() < from)) return; Log.i(Features.TAG, "theft alarm: " + why);
        c.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "x6711:guard").acquire(GRACE + 2000);
        c.getSystemService(Vibrator.class).vibrate(VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE), VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM));   // the owner has five seconds to unlock
        f.h.postDelayed(go, GRACE);
    }
    private void alarm() {
        if (loud || !locked()) return; loud = true;
        c.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "x6711:alarm").acquire(LONGEST + 2000);
        if (!f.prefs.contains("saved_alarm")) f.prefs.edit().putInt("saved_alarm", am.getStreamVolume(AudioManager.STREAM_ALARM)).commit();
        keepLoud();
        try {
            mp = new MediaPlayer(); mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()); mp.setDataSource(c, Settings.System.DEFAULT_ALARM_ALERT_URI); mp.setLooping(true); mp.prepare(); mp.start();
        } catch (Exception e) { if (mp != null) mp.release(); mp = null; tone = new ToneGenerator(AudioManager.STREAM_ALARM, 100); tone.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, LONGEST); }
        c.getSystemService(NotificationManager.class).notify(21, Features.note(c, "guard", "Theft alarm", NotificationManager.IMPORTANCE_HIGH).setContentTitle("Theft alarm").setContentText("Unlock the phone to stop it").setOngoing(true).build());
        f.h.postDelayed(pause, LONGEST);
    }
    /** The normal top step of the alarm volume, nothing beyond it. Checked every second while the alarm sounds, because the volume keys work on the lock screen too. */
    private void keepLoud() {
        if (!loud) return; int m = am.getStreamMaxVolume(AudioManager.STREAM_ALARM); if (am.getStreamVolume(AudioManager.STREAM_ALARM) != m) am.setStreamVolume(AudioManager.STREAM_ALARM, m, 0); f.h.postDelayed(keep, 1000);
    }
    private void silence() {
        f.h.removeCallbacks(go); f.h.removeCallbacks(pause); f.h.removeCallbacks(keep);
        if (mp != null) { mp.release(); mp = null; } if (tone != null) { tone.release(); tone = null; } loud = false; volumeBack();
    }
    private void volumeBack() { int s = f.prefs.getInt("saved_alarm", -1); if (s >= 0) { am.setStreamVolume(AudioManager.STREAM_ALARM, s, 0); f.prefs.edit().remove("saved_alarm").commit(); } }
    /** Three minutes are over: quiet for the neighbours, but still armed. */
    private void pause() { silence(); if (armed()) { stopMotion(); startMotion(); } }
    private void quiet() { boolean was = loud; silence(); if (was) c.getSystemService(NotificationManager.class).cancel(21); }

    private void lockNow() { try { c.getSystemService(DevicePolicyManager.class).lockNow(); } catch (RuntimeException e) { Log.w(Features.TAG, "lockNow", e); } }
    private int state(int slot) { return c.getSystemService(TelephonyManager.class).getSimState(slot); }
    private void sims(boolean firstLook) {
        for (int s = 0; s < 2; s++) { final int slot = s, st = state(s);
            if (st == TelephonyManager.SIM_STATE_ABSENT) { if (had[s] && !firstLook) f.h.postDelayed(() -> Features.safe("sim", () -> gone(slot)), 3000); }   // a modem restart looks the same for a moment
            else if (st != TelephonyManager.SIM_STATE_UNKNOWN && st != TelephonyManager.SIM_STATE_NOT_READY) had[s] = true; }
    }
    private void gone(int slot) {
        if (!had[slot] || !sim() || state(slot) != TelephonyManager.SIM_STATE_ABSENT) return;
        if (Settings.Global.getInt(c.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) == 1) return;
        had[slot] = false; Log.i(Features.TAG, "SIM " + slot + " removed: locking");
        lockNow(); f.askRoot("locknow");   // the helper asks for the PIN (fingerprint is not accepted) and turns the screen off if lockNow did not
    }
}
