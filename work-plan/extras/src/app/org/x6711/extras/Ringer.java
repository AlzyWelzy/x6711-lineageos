package org.x6711.extras;
import android.app.NotificationManager;
import android.content.*;
import android.hardware.*;
import android.media.*;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.telecom.TelecomManager;
import android.telephony.TelephonyManager;
import java.util.List;
/** Smart ringing for SIM calls. Sensors and speech run only while the phone rings. */
final class Ringer implements SensorEventListener {
    private final Features f; private final Context c; private final AudioManager am; private final SensorManager sm;
    private boolean on, ringing, near, first, down, picked, silenced, said; private int faceDown, moved; private float[] rest; private TextToSpeech tts;
    private boolean unplugWatch; private final BroadcastReceiver unplug = new BroadcastReceiver() { @Override public void onReceive(Context x, Intent i) { hush(); } };   // the headset is going away: stop at once
    private final BroadcastReceiver rx = new BroadcastReceiver() { @Override public void onReceive(Context x, Intent i) { Features.safe("ring", () -> state(i.getStringExtra(TelephonyManager.EXTRA_STATE), i.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER), i.hasExtra(TelephonyManager.EXTRA_INCOMING_NUMBER))); } };
    private boolean waits; private final Runnable again = () -> Features.safe("ring", () -> { if (!ringing) restore(); }); private final BroadcastReceiver heard = new BroadcastReceiver() { @Override public void onReceive(Context x, Intent i) { f.h.removeCallbacks(again); f.h.postDelayed(again, 500); } };   // the sound service needs a moment
    Ringer(Features f) { this.f = f; c = f.app; am = c.getSystemService(AudioManager.class); sm = c.getSystemService(SensorManager.class); }
    private boolean flip() { return f.prefs.getBoolean("ring_flip", false); } private boolean pocket() { return f.prefs.getBoolean("ring_pocket", false); }
    private boolean soft() { return f.prefs.getBoolean("ring_soft", false); } private String say() { return f.prefs.getString("ring_name", "off"); }
    void update() {
        boolean w = flip() || pocket() || soft() || !say().equals("off");
        if (w && !on) c.registerReceiver(rx, new IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED), Context.RECEIVER_EXPORTED);   // protected broadcast, only the system can send it
        if (!w && on) { stop(); c.unregisterReceiver(rx); }
        on = w; if (!ringing) restore();
    }
    private void state(String s, String number, boolean hasNumber) {
        if (!TelephonyManager.EXTRA_STATE_RINGING.equals(s)) { stop(); return; }
        if (!ringing) { restore(); begin(); }
        if (hasNumber && !said) { said = true; announce(number); }   // the broadcast comes twice, once without the number
    }
    private boolean audible() { return am.getRingerMode() == AudioManager.RINGER_MODE_NORMAL && c.getSystemService(NotificationManager.class).getCurrentInterruptionFilter() == NotificationManager.INTERRUPTION_FILTER_ALL; }
    private void begin() {
        int m = am.getMode(); if (m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION) { said = true; ringing = true; return; }   // a second call during a call
        ringing = true; near = down = picked = silenced = said = false; first = true; faceDown = moved = 0; rest = null;
        if (!flip() && !pocket() && !soft()) return;
        if (pocket() || soft()) { Sensor p = sm.getDefaultSensor(Sensor.TYPE_PROXIMITY); if (p != null) sm.registerListener(this, p, SensorManager.SENSOR_DELAY_NORMAL, f.h); }
        { Sensor a = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER); if (a != null) sm.registerListener(this, a, SensorManager.SENSOR_DELAY_NORMAL, f.h); }
    }
    private void stop() { ringing = false; sm.unregisterListener(this); if (tts != null) { tts.stop(); tts.shutdown(); tts = null; } if (unplugWatch) { unplugWatch = false; c.unregisterReceiver(unplug); } restore(); }
    void hush() { if (tts != null) tts.stop(); silenced = true; }

    @Override public void onAccuracyChanged(Sensor s, int a) {}
    @Override public void onSensorChanged(SensorEvent e) {
        if (!ringing) return;
        if (e.sensor.getType() == Sensor.TYPE_PROXIMITY) {
            boolean n = e.values[0] < Math.min(e.sensor.getMaximumRange(), 5f), was = near; near = n;
            if (first && rest != null) loud();
            if (!n && was) { restore(); if (soft()) quiet(); }   // out of the pocket: the owner has noticed the call
            first = false; return;
        }
        float x = e.values[0], y = e.values[1], z = e.values[2];
        if (rest == null) { rest = new float[]{x, y, z}; down = z < -8; if (!first) loud(); return; }
        if (flip() && !silenced && !down) { faceDown = z < -8.5f && Math.abs(x) < 3 && Math.abs(y) < 3 ? faceDown + 1 : 0; if (faceDown >= 3) { silenced = true; if (tts != null) tts.stop(); c.getSystemService(TelecomManager.class).silenceRinger(); } }
        if (down && z > -5) down = false;
        if (soft() && !near && !picked) { float d = Math.abs(x - rest[0]) + Math.abs(y - rest[1]) + Math.abs(z - rest[2]); moved = d > 4 ? moved + 1 : 0; if (moved >= 3) quiet(); }
    }
    /** Covered, and not simply lying on its face: it is in a pocket or bag. */
    private void loud() { if (near && pocket() && !down) ring(am.getStreamMaxVolume(AudioManager.STREAM_RING)); }
    private void quiet() { if (picked) return; picked = true; int v = am.getStreamVolume(AudioManager.STREAM_RING); if (v > 1) ring(Math.max(1, v / 3)); }

    private void ring(int v) {
        if (!audible() || am.getStreamVolume(AudioManager.STREAM_RING) == v) return;
        f.prefs.edit().putInt("saved_ring", f.prefs.getInt("saved_ring", am.getStreamVolume(AudioManager.STREAM_RING))).putInt("saved_ring_set", v).commit();
        am.setStreamVolume(AudioManager.STREAM_RING, v, 0);
    }
    /** Puts the ring volume back, unless the owner changed it with the keys meanwhile. While vibrate, silent or Do Not Disturb mute the ringing, Android reads 0 and takes no new volume: then the note waits for the sound. */
    private void restore() {
        int s = f.prefs.getInt("saved_ring", -1), set = f.prefs.getInt("saved_ring_set", -1), now = am.getStreamVolume(AudioManager.STREAM_RING); boolean mute = s > 0 && (am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL || now == 0); waiting(mute); if (s < 0 || mute) return;
        if (s > 0 && (set < 0 || now == set)) am.setStreamVolume(AudioManager.STREAM_RING, s, 0);
        f.prefs.edit().remove("saved_ring").remove("saved_ring_set").commit();
    }
    private void waiting(boolean w) {
        if (w == waits) return; waits = w; if (!w) { f.h.removeCallbacks(again); c.unregisterReceiver(heard); return; }
        IntentFilter i = new IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION); i.addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED); i.addAction(NotificationManager.ACTION_NOTIFICATION_POLICY_CHANGED); c.registerReceiver(heard, i, Context.RECEIVER_EXPORTED);   // only the system can send these
    }

    /** Alarm sound also comes out of the loudspeaker when a headset is on. Navigation speech goes only where music goes, and is not muted while the phone rings. */
    private static AudioAttributes how(boolean headsetOnly) { return new AudioAttributes.Builder().setUsage(headsetOnly ? AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE : AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(); }
    /** Asks the sound system where the name would come out now: true only if that is nothing but a wired, Bluetooth or USB headset. */
    private boolean headset() {
        List<AudioDeviceInfo> l = am.getAudioDevicesForAttributes(how(true)); if (l.isEmpty()) return false;
        for (AudioDeviceInfo d : l) switch (d.getType()) { case 3: case 4: case 7: case 8: case 22: case 26: break; default: return false; }
        return true;
    }
    private void announce(String number) {
        String m = say(); if (m.equals("off") || !audible() || (m.equals("headset") && !headset())) return;
        new Thread(() -> { String n = Contacts.name(c, number); f.h.post(() -> Features.safe("say", () -> speak("Call from " + (n == null ? "an unknown number" : n)))); }).start();
    }
    private void speak(String text) {
        if (!ringing || silenced || tts != null || DayCalls.quiet()) return;
        final TextToSpeech[] t = new TextToSpeech[1];
        t[0] = tts = new TextToSpeech(c, r -> f.h.post(() -> {
            if (r != TextToSpeech.SUCCESS || t[0] != tts || !ringing || silenced) return;
            boolean only = !say().equals("always");
            if (only) { if (!headset()) return; unplugWatch = true; c.registerReceiver(unplug, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), Context.RECEIVER_EXPORTED); }
            t[0].setAudioAttributes(how(only));
            Bundle b = new Bundle(); b.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, only ? 1f : Math.max(0.3f, am.getStreamVolume(AudioManager.STREAM_RING) / (float) am.getStreamMaxVolume(AudioManager.STREAM_RING)));   // follows the ring volume
            for (int i = 0; i < 2; i++) { t[0].speak(text, TextToSpeech.QUEUE_ADD, b, "n" + i); t[0].playSilentUtterance(2500, TextToSpeech.QUEUE_ADD, "p" + i); } }));
    }
}
