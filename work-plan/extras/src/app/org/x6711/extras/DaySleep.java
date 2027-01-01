package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.media.*;
import android.os.*;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.KeyEvent;
import java.util.Date;
/** Sleep timer: one alarm; at the end the sound fades out, playback pauses and the volume goes back to what it was. */
final class DaySleep {
    static final String END = "day.sleep", STOP = "day.sleep.stop", MORE = "day.sleep.more"; private static final String AT = "saved_day_sleep", VOL = "saved_day_vol", OUT = "saved_day_vol_out"; private static final int NOTE = 42;
    private final DayMain m; private final AudioManager am; private final AutoPhone phone; private final Unmute unmute; private int step, steps, from, last, out; private boolean fading; private int looks; private AudioFocusRequest focus; private final Runnable tick = () -> Features.safe("sleep", this::fade), look = () -> Features.safe("sleep", this::end);
    DaySleep(DayMain m) { this.m = m; am = m.app.getSystemService(AudioManager.class); phone = new AutoPhone(m.app); unmute = new Unmute(m.f, () -> { if (!fading) volumeBack(); }); }
    private String minutes() { return m.app.prefs.getString("day_sleep", "0"); }
    private int boot() { return Settings.Global.getInt(m.app.getContentResolver(), Settings.Global.BOOT_COUNT, 0); }
    /** End in milliseconds since the start of the phone, 0 = no timer. A restart ends the timer. */
    long endAt() { String s = m.app.prefs.getString(AT, ""); return s.startsWith(boot() + ":") ? Long.parseLong(s.substring(s.indexOf(':') + 1)) : 0; }
    void start() { volumeBack(); if (minutes().equals("0")) return; if (endAt() <= SystemClock.elapsedRealtime()) finish(); else show(); }   // the alarm itself outlives a crash of our process
    /** Another time was chosen, on the page or with the tile. */
    void update() { stopFade(); if (minutes().equals("0")) { clear(); return; } set(SystemClock.elapsedRealtime() + Long.parseLong(minutes()) * DayLogic.MIN); }
    private void set(long at) {
        looks = 0; m.f.h.removeCallbacks(look);
        m.app.prefs.edit().putString(AT, boot() + ":" + at).commit(); PendingIntent p = m.pi(END, 0);
        try { m.alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, p); } catch (SecurityException e) { m.alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, p); }
        show(); Entries.changed(m.app, "day_sleep");
    }
    private void clear() { looks = 0; m.f.h.removeCallbacks(look); m.alarms.cancel(m.pi(END, 0)); m.app.prefs.edit().remove(AT).commit(); m.app.getSystemService(NotificationManager.class).cancel(NOTE); Entries.changed(m.app, "day_sleep"); }
    private void finish() { m.app.prefs.edit().putString("day_sleep", "0").commit(); clear(); }
    void button(boolean more) { if (!more) { stopFade(); finish(); return; } long e = endAt(); if (e == 0) return; stopFade(); set(Math.max(e, SystemClock.elapsedRealtime()) + 15 * DayLogic.MIN); }
    private long wall() { return System.currentTimeMillis() + endAt() - SystemClock.elapsedRealtime(); }
    String summary() { return minutes().equals("0") || endAt() == 0 ? "Off" : "Sound stops at " + DateFormat.getTimeFormat(m.app).format(new Date(wall())); }
    private void show() {
        m.app.getSystemService(NotificationManager.class).notify(NOTE, Features.note(m.app, "day_sleep", "Sleep timer", NotificationManager.IMPORTANCE_LOW).setContentTitle("Sleep timer").setContentText("Then music and video stop").setOngoing(true).setWhen(wall()).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
            .addAction(new Notification.Action.Builder(null, "15 minutes more", m.pi(MORE, 0)).build()).addAction(new Notification.Action.Builder(null, "Stop timer", m.pi(STOP, 0)).build()).build()); }

    // ---- the end
    void end() {
        if (minutes().equals("0") || fading) return; boolean call = am.getMode() != AudioManager.MODE_NORMAL; if (call) looks = 0;
        // the next song is still loading, or a call: look again every 30 seconds, for 5 minutes or for 5 minutes after the call
        if (call || !am.isMusicActive() && looks++ < 10) { m.f.h.removeCallbacks(look); if (!call) m.awake(35000); m.f.h.postDelayed(look, 30000); return; }
        if (!am.isMusicActive()) { finish(); return; }
        m.awake(20000); volumeBack(); fading = true; from = last = am.getStreamVolume(AudioManager.STREAM_MUSIC); steps = Math.min(from, 10); step = 0; out = phone.output(); if (!phone.muted(NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA)) m.app.prefs.edit().putInt(VOL, from).putInt(OUT, out).commit(); fade();
    }
    private void fade() {
        if (!fading) return;
        if (am.getMode() != AudioManager.MODE_NORMAL) { stopFade(); end(); return; }   // a call: the timer stays and ends the music after it
        if (am.getStreamVolume(AudioManager.STREAM_MUSIC) != last || phone.output() != out) { stopFade(); finish(); return; }   // the owner touched the volume keys or took the earphones off: still awake
        if (step < steps) { step++; last = from * (steps - step) / steps; am.setStreamVolume(AudioManager.STREAM_MUSIC, last, 0); last = am.getStreamVolume(AudioManager.STREAM_MUSIC); m.f.h.postDelayed(tick, 1000); return; }
        fading = false; finish(); long t = SystemClock.uptimeMillis(); for (int a : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) am.dispatchMediaKeyEvent(new KeyEvent(t, t, a, KeyEvent.KEYCODE_MEDIA_PAUSE, 0));
        m.f.multi.hold(true); waits = 30; silence();   // "Music goes on when another app plays sound" would let them all play on
    }
    private int waits;
    private void silence() {
        if (am.getMode() != AudioManager.MODE_NORMAL) { rest(); return; } if (Multi.on(m.app) && waits-- > 0) { m.f.h.postDelayed(() -> Features.safe("sleep", this::silence), 100); return; }   // the root helper needs a moment for the switch
        // apps that ignore the pause key stop when they lose the sound for good
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()).setOnAudioFocusChangeListener(x -> {}, m.f.h).build(); am.requestAudioFocus(focus);
        m.f.h.postDelayed(() -> Features.safe("sleep", this::rest), 2000);
    }
    private void rest() { if (focus != null) am.abandonAudioFocusRequest(focus); focus = null; m.f.multi.hold(false); if (!fading) volumeBack(); }
    private void stopFade() { if (!fading) return; fading = false; m.f.h.removeCallbacks(tick); volumeBack(); }
    /** Every output has a volume of its own: that of the earphones must not go to the loudspeaker when they are gone. While Do Not Disturb mutes the music, the note waits. */
    private void volumeBack() { int v = m.app.prefs.getInt(VOL, -1); boolean mute = v >= 0 && phone.muted(NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA); unmute.listen(mute); if (v < 0 || mute) return; phone.volume(AudioManager.STREAM_MUSIC, m.app.prefs.getInt(OUT, phone.output()), v); m.app.prefs.edit().remove(VOL).remove(OUT).commit(); }
}
