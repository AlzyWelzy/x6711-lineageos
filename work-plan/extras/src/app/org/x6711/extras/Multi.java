package org.x6711.extras;
import android.content.Context;
import android.media.*;
import android.provider.Settings;
import android.util.Log;
import java.io.*;
/** "Music goes on when another app plays sound": Android's own switch for it, which has no page in Settings. Android keeps the value over a restart; our setting decides, this class only brings the two together.
 *  Only the system itself and root may change it (Android writes the value in the name of whoever asks), so the root helper does it: file ctl/multi = number of the call in Android's sound service, 1 or 0. Looked at again until it is done.
 *  Each change makes the app that plays stop once, so nothing is changed during a call, while the phone rings or while an alarm sounds. */
final class Multi {
    static final String KEY = "multi_sound"; private final Features f; private final AudioManager am; private boolean held; private Boolean asked; private int tries; private final Runnable look = () -> Features.safe(KEY, this::update);
    Multi(Features f) { this.f = f; am = f.app.getSystemService(AudioManager.class); }
    static boolean on(Context c) { return Settings.System.getInt(c.getContentResolver(), "multi_audio_focus_enabled", 0) != 0; }
    private boolean busy() {
        if (am.getMode() != AudioManager.MODE_NORMAL) return true;   // ringing, a SIM call, an internet call
        for (AudioPlaybackConfiguration a : am.getActivePlaybackConfigurations()) { int u = a.getAudioAttributes().getUsage(); if ((u == AudioAttributes.USAGE_ALARM || u == AudioAttributes.USAGE_NOTIFICATION_RINGTONE) && VoipRecorder.started(a)) return true; } return false;
    }
    /** Tests put a pretend helper here. */
    interface Root { void ask(App a, boolean on) throws IOException; } static Root root = Multi::file;
    private static void file(App a, boolean on) throws IOException {
        int n; try { java.lang.reflect.Field x = Class.forName("android.media.IAudioService$Stub").getDeclaredField("TRANSACTION_setMultiAudioFocusEnabled"); x.setAccessible(true); n = x.getInt(null); } catch (ReflectiveOperationException e) { throw new IOException("this Android has no such switch", e); }
        File d = new File(a.getFilesDir(), "ctl"); d.mkdirs(); File t = new File(d, "multi.tmp"); try (FileOutputStream o = new FileOutputStream(t)) { o.write((n + " " + (on ? 1 : 0) + "\n").getBytes()); } if (!t.renameTo(new File(d, "multi"))) throw new IOException("request not written"); }
    void update() {
        f.h.removeCallbacks(look); boolean w = f.prefs.getBoolean(KEY, false) && !held; if (w == on(f.app) && (asked == null || asked == w)) { asked = null; tries = 0; return; }
        if (busy()) { f.h.postDelayed(look, 5000); return; }   // the only time something runs here
        if (asked == null || asked != w) tries = 0; if (tries++ == 20) { asked = null; tries = 0; Log.w(Features.TAG, "the sound switch was not changed"); return; }
        asked = w; try { root.ask(f.app, w); } catch (IOException e) { Log.w(Features.TAG, "sound switch", e); asked = null; tries = 0; return; } f.h.postDelayed(look, 1500);
    }
    /** The sleep timer needs the normal rule for its last moment: one app that asks for the sound silences all others. After a crash in between the start of our app puts it right. A refusal here must not keep the timer from giving back the volume. */
    void hold(boolean v) { if (held == v) return; held = v; Features.safe(KEY, this::update); }
}
