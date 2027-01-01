package org.x6711.extras;
import android.app.*;
import android.app.admin.DevicePolicyManager;
import android.content.*;
import android.hardware.*;
import android.media.*;
import android.os.*;
import android.provider.Settings;
import android.telecom.TelecomManager;
import android.telephony.TelephonyManager;
import android.util.Log;
/**
 * Theft alarm (unplugged or moved while locked) and lock on SIM removal. Uses only broadcasts and the hardware motion detectors that sleep with the phone.
 * Once the alarm sounds, only unlocking stops it (ACTION_USER_PRESENT). After three minutes it pauses and waits for the next movement.
 * It never sounds during a call, also an emergency call from the lock screen, or while an alarm clock rings.
 */
final class Guard implements SensorEventListener {
    private static final String SIM = "android.telephony.action.SIM_CARD_STATE_CHANGED"; private static final int GRACE = 5000, LONGEST = 180000, SETTLE = 8000, AGAIN = 5000, LOOK = 20000, RADIO = 18000;
    private final Features f; private final Context c; private final SensorManager sm; private final AudioManager am; private final Unmute unmute;
    private boolean on, moving, loud, looking, cut; private long from; private float[] rest; private int moved; private final boolean[] had = new boolean[2]; private MediaPlayer mp; private ToneGenerator tone;
    private final Runnable go = () -> Features.safe("alarm", this::alarm), pause = () -> Features.safe("alarm", this::pause), keep = () -> Features.safe("alarm", this::keepLoud), wait = () -> Features.safe("alarm", this::waited), seen = this::stopLook;
    private final TriggerEventListener walk = new TriggerEventListener() { @Override public void onTrigger(TriggerEvent e) { f.h.post(() -> Features.safe("move", () -> { if (!moving) return; suspicious("moved"); request(); })); } };
    private final SensorEventListener eye = new SensorEventListener() { @Override public void onSensorChanged(SensorEvent e) { Features.safe("move", () -> compare(e.values)); } @Override public void onAccuracyChanged(Sensor s, int a) {} };
    private final BroadcastReceiver rx = new BroadcastReceiver() { @Override public void onReceive(Context x, Intent i) { Features.safe("guard", () -> event(i.getAction())); } };
    Guard(Features f) { this.f = f; c = f.app; sm = c.getSystemService(SensorManager.class); am = c.getSystemService(AudioManager.class); unmute = new Unmute(f, () -> { if (!loud) volumeBack(); }); }
    boolean armed() { return f.prefs.getBoolean("g_armed", false); } private boolean unplug() { return f.prefs.getBoolean("g_unplug", false); } private boolean sim() { return f.prefs.getBoolean("g_sim", false); }
    private boolean locked() { return c.getSystemService(KeyguardManager.class).isKeyguardLocked(); }
    void update() {
        if (loud && locked()) return;   // whatever was switched: a sounding alarm ends only when the phone is unlocked, and event() calls this again then
        if (loud || f.h.hasCallbacks(go) && !armed() && !unplug()) quiet(); else if (!loud) volumeBack();   // also a volume left over from a crash
        if (on) { c.unregisterReceiver(rx); on = false; } stopMotion(); stopLook();
        if (!armed() && !unplug() && !sim()) return;
        IntentFilter i = new IntentFilter();
        if (armed() || unplug()) { i.addAction(Intent.ACTION_POWER_DISCONNECTED); i.addAction(Intent.ACTION_POWER_CONNECTED); i.addAction(Intent.ACTION_USER_PRESENT); }
        if (armed()) { i.addAction(Intent.ACTION_SCREEN_OFF); if (!c.getSystemService(PowerManager.class).isInteractive()) startMotion(); }
        if (sim()) { i.addAction(SIM); i.addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED); sims(true); }
        c.registerReceiver(rx, i, Context.RECEIVER_EXPORTED); on = true;   // all of these are protected broadcasts
    }
    private void event(String a) {
        switch (a) {
            case Intent.ACTION_USER_PRESENT: quiet(); if (armed()) f.prefs.edit().putBoolean("g_armed", false).commit(); else update(); break;   // the owner is back
            case Intent.ACTION_SCREEN_OFF:
                if (!locked()) lockNow();   // with "lock some time after the screen goes off" the alarm would otherwise wait for that time
                stopMotion(); startMotion(); break;
            case Intent.ACTION_POWER_DISCONNECTED: if (armed()) suspicious("unplugged"); else look(); break;
            case Intent.ACTION_POWER_CONNECTED: stopLook(); if (!loud && !armed()) f.h.removeCallbacks(go); break;   // only a loose plug
            case SIM: sims(false); break;
            case Intent.ACTION_AIRPLANE_MODE_CHANGED: if (!flight()) for (int s = 0; s < 2; s++) { final int slot = s; f.h.postDelayed(() -> Features.safe("sim", () -> gone(slot)), RADIO); } break;   // a card taken out in flight mode; the modem needs a moment to find the cards again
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

    /** Plugged in but not armed by hand: a power cut looks like a pulled cable, but only a thief also moves the phone. Watches for 20 seconds. */
    private void look() {
        if (looking || !locked()) return; Sensor s = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER); rest = null; moved = 0;
        if (s == null || !sm.registerListener(eye, s, SensorManager.SENSOR_DELAY_NORMAL, f.h)) { suspicious("unplugged"); return; }
        looking = true; awake(LOOK + 2000); f.h.postDelayed(seen, LOOK);
    }
    private void compare(float[] v) {
        if (!looking) return; if (rest == null) { rest = v.clone(); return; }
        if (Math.abs(v[0] - rest[0]) + Math.abs(v[1] - rest[1]) + Math.abs(v[2] - rest[2]) > 2 && ++moved >= 4) { stopLook(); suspicious("unplugged"); }   // one buzz or knock on the table is shorter
    }
    private void stopLook() { if (!looking) return; looking = false; f.h.removeCallbacks(seen); sm.unregisterListener(eye); }
    private void awake(long ms) { c.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "x6711:guard").acquire(ms); }

    /** A call that rings or runs, also an internet call, or the ringing alarm clock of another app. The system also tells us about players that are silent now. */
    private boolean busy() {
        if (am.getMode() != AudioManager.MODE_NORMAL || c.getSystemService(TelecomManager.class).isInCall()) return true;
        for (AudioPlaybackConfiguration p : am.getActivePlaybackConfigurations()) if (p.getAudioAttributes().getUsage() == AudioAttributes.USAGE_ALARM && VoipRecorder.started(p) && VoipRecorder.uid(p) != android.os.Process.myUid()) return true;
        return false;
    }
    /** Looks again every five seconds until the call or the alarm clock is over. Then the phone has a moment to be put down, and only a new movement counts. */
    private void hold() { from = SystemClock.elapsedRealtime() + AGAIN + SETTLE; awake(AGAIN + 2000); f.h.removeCallbacks(wait); f.h.postDelayed(wait, AGAIN); }
    private void waited() {
        boolean was = cut; cut = false; if (!locked() || !armed() && !unplug()) return; if (busy()) { cut = was; hold(); return; }
        if (!was || armed()) return;   // armed by hand: the motion detectors are still on
        if (SystemClock.elapsedRealtime() < from) { cut = true; awake(SETTLE + 2000); f.h.postDelayed(wait, SETTLE); } else look();   // the call cut off a siren: it goes on if the phone is still being moved
    }

    private void suspicious(String why) {
        if (loud || f.h.hasCallbacks(go) || !locked() || (!why.equals("unplugged") && SystemClock.elapsedRealtime() < from)) return; if (busy()) { hold(); return; }
        Log.i(Features.TAG, "theft alarm: " + why); awake(GRACE + 2000);
        c.getSystemService(Vibrator.class).vibrate(VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE), VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM));   // the owner has five seconds to unlock
        f.h.postDelayed(go, GRACE);
    }
    private void alarm() {
        if (loud || !locked()) return; if (busy()) { cut = true; hold(); return; } loud = true;
        c.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "x6711:alarm").acquire(LONGEST + 2000);
        keepLoud(); if (!loud) return;
        try {
            mp = new MediaPlayer(); mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()); mp.setDataSource(c, Settings.System.DEFAULT_ALARM_ALERT_URI); mp.setLooping(true); mp.prepare(); mp.start();
        } catch (Exception e) { if (mp != null) mp.release(); mp = null; tone = new ToneGenerator(AudioManager.STREAM_ALARM, 100); tone.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, LONGEST); }
        c.getSystemService(NotificationManager.class).notify(21, Features.note(c, "guard", "Theft alarm", NotificationManager.IMPORTANCE_HIGH).setContentTitle("Theft alarm").setContentText("Unlock the phone to stop it").setOngoing(true).build());
        f.h.postDelayed(pause, LONGEST);
    }
    /** The normal top step of the alarm volume, nothing beyond it. Checked every second while the alarm sounds, because the volume keys work on the lock screen too. */
    private void keepLoud() {
        if (!loud) return; if (busy()) { quiet(); cut = true; hold(); return; }   // somebody makes or takes a call
        int m = am.getStreamMaxVolume(AudioManager.STREAM_ALARM), v = am.getStreamVolume(AudioManager.STREAM_ALARM); if (!mute() && !f.prefs.contains("saved_alarm")) f.prefs.edit().putInt("saved_alarm", v).commit(); if (v != m) am.setStreamVolume(AudioManager.STREAM_ALARM, m, 0); f.h.postDelayed(keep, 1000);
    }
    private void silence() {
        f.h.removeCallbacks(go); f.h.removeCallbacks(pause); f.h.removeCallbacks(keep); f.h.removeCallbacks(wait);
        if (mp != null) { mp.release(); mp = null; } if (tone != null) { tone.release(); tone = null; } loud = cut = false; volumeBack();
    }
    /** Do Not Disturb mutes the alarms: Android reads 0, which is below the lowest step, and that is not the owner's volume. */
    private boolean mute() { return am.getStreamVolume(AudioManager.STREAM_ALARM) < am.getStreamMinVolume(AudioManager.STREAM_ALARM); }
    private void volumeBack() { int s = f.prefs.getInt("saved_alarm", -1); boolean w = s >= 0 && mute(); unmute.listen(w); if (s >= 0 && !w) { am.setStreamVolume(AudioManager.STREAM_ALARM, s, 0); f.prefs.edit().remove("saved_alarm").commit(); } }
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
    private boolean flight() { return Settings.Global.getInt(c.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) == 1; }
    private void gone(int slot) {
        if (!had[slot] || !sim() || state(slot) != TelephonyManager.SIM_STATE_ABSENT) return;
        if (flight()) return;   // looked at again when flight mode goes off
        had[slot] = false; Log.i(Features.TAG, "SIM " + slot + " removed: locking");
        lockNow(); f.askRoot("locknow");   // the helper asks for the PIN (fingerprint is not accepted) and turns the screen off if lockNow did not
    }
}
