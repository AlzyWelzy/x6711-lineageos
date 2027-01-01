package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.media.*;
import android.media.session.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.telecom.TelecomManager;
import java.util.*;
/** Rings for one important message, on the alarm volume as it is: nothing is changed and nothing has to be put back. Looks every second whether it still may. */
final class KeepRing {
    static final String STOP = "org.x6711.extras.KEEP_STOP"; private static final int NOTE = 46; private static final long LONG = 20000, SHORT = 5000;
    private final Keep k; private final App app; private final KeepLogic.Bells bells = new KeepLogic.Bells(); private MediaPlayer mp; private String key; private long end; private PowerManager.WakeLock awake; private MediaSession keys;
    private final BroadcastReceiver rx = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { if (!isInitialStickyBroadcast()) Keep.safe("stop", KeepRing.this::stop); } };
    private final AudioManager.OnModeChangedListener mode = m -> { if (m != AudioManager.MODE_NORMAL) Keep.safe("call", this::stop); }; private final Runnable tick = () -> Keep.safe("ring", this::tick);
    KeepRing(Keep k) { this.k = k; app = k.app; }
    boolean idle() { return mp == null; }
    void ring(String key, String pkg, String chat) {
        long now = SystemClock.elapsedRealtime(); if (!Keep.rings(k.prefs) || !bells.free(pkg + "\n" + chat, now) || quiet(true) != null) return; bells.rang(pkg + "\n" + chat, now); if (mp != null) return;   // one ring is enough for two chats
        boolean here = app.getSystemService(PowerManager.class).isInteractive() && !app.getSystemService(KeyguardManager.class).isKeyguardLocked(); end = now + (here ? SHORT : LONG); this.key = key;
        awake = app.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "x6711:message"); awake.acquire(LONG + 5000); play(); if (mp == null) { awake.release(); awake = null; return; }   // asleep, nobody would stop the sound
        IntentFilter f = new IntentFilter(STOP); if (here) f.addAction(Intent.ACTION_SCREEN_OFF); f.addAction("android.media.VOLUME_CHANGED_ACTION"); app.registerReceiver(rx, f, Context.RECEIVER_NOT_EXPORTED); app.registerReceiver(rx, new IntentFilter(Intent.ACTION_USER_PRESENT), Context.RECEIVER_EXPORTED);   // "unlocked" comes from the system's screen app, which counts as another app; nobody else can send it
        app.getSystemService(AudioManager.class).addOnModeChangedListener(app.getMainExecutor(), mode); k.h.postDelayed(tick, 1000); Keep.safe("keys", this::keys);
        app.getSystemService(Vibrator.class).vibrate(VibrationEffect.createWaveform(new long[]{0, 400, 600}, 0), VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM));
        PendingIntent p = PendingIntent.getBroadcast(app, 5, new Intent(STOP).setPackage(app.getPackageName()), PendingIntent.FLAG_IMMUTABLE);
        app.getSystemService(NotificationManager.class).notify(NOTE, Features.note(app, "keep_ring", "Important messages ring", NotificationManager.IMPORTANCE_HIGH).setContentTitle("Important message").setContentText("In " + GameUi.name(app, pkg)).setTimeoutAfter(LONG + 5000).setDeleteIntent(p).addAction(new Notification.Action.Builder(null, "Stop ringing", p).build()).build()); }   // neither the name nor the text: it is on the lock screen
    /** With the screen off Android gives the volume keys only to something that plays music, never to an alarm. So for these seconds we look like a player on another device that handles the keys itself; no volume changes. */
    private void keys() {
        keys = new MediaSession(app, "message"); keys.setCallback(new MediaSession.Callback() {}, k.h); /* without one Android drops the keys */ keys.setPlaybackToRemote(new VolumeProvider(VolumeProvider.VOLUME_CONTROL_RELATIVE, 2, 1) { @Override public void onAdjustVolume(int d) { if (d != 0) k.h.post(() -> Keep.safe("key", KeepRing.this::stop)); } });
        keys.setPlaybackState(new PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1).build()); keys.setActive(true); }
    private void play() {
        for (Uri u : new Uri[]{Settings.System.DEFAULT_RINGTONE_URI, Settings.System.DEFAULT_ALARM_ALERT_URI}) { MediaPlayer p = new MediaPlayer();
            try { p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()); p.setDataSource(app, u); p.setLooping(true); p.prepare(); p.start(); mp = p; return; } catch (Exception e) { p.release(); } } }
    private void tick() { if (mp == null) return; k.h.postDelayed(tick, 1000); if (SystemClock.elapsedRealtime() >= end || quiet(false) != null) stop(); }
    void gone(String key) { if (key.equals(this.key)) stop(); }
    void stop() {
        if (mp == null) return; MediaPlayer p = mp; mp = null; key = null; k.h.removeCallbacks(tick); Keep.safe("sound", p::release); MediaSession m = keys; keys = null; if (m != null) Keep.safe("keys", m::release); Keep.safe("receiver", () -> app.unregisterReceiver(rx)); Keep.safe("mode", () -> app.getSystemService(AudioManager.class).removeOnModeChangedListener(mode));
        Keep.safe("vibration", () -> app.getSystemService(Vibrator.class).cancel()); app.getSystemService(NotificationManager.class).cancel(NOTE); if (awake != null && awake.isHeld()) awake.release(); awake = null; }
    /** Why it must not ring now, null = it may. When in doubt it stays quiet; the ordinary notification is there anyway. */
    String quiet(boolean before) { try {
        if (app.getSystemService(NotificationManager.class).getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL) return "do not disturb"; if (!k.prefs.getBoolean(Keep.NIGHT, false) && KeepLogic.night(System.currentTimeMillis(), TimeZone.getDefault())) return "night";
        AudioManager a = app.getSystemService(AudioManager.class); if (a.getMode() != AudioManager.MODE_NORMAL || app.getSystemService(TelecomManager.class).isInCall()) return "call";
        for (AudioPlaybackConfiguration p : a.getActivePlaybackConfigurations()) { int u = p.getAudioAttributes().getUsage(); if ((u == AudioAttributes.USAGE_ALARM || u == AudioAttributes.USAGE_NOTIFICATION_RINGTONE) && VoipRecorder.started(p) && (before || VoipRecorder.uid(p) != android.os.Process.myUid())) return "another alarm or call"; }
        if (NightRestart.recording(a)) return "recording"; return game() ? "game" : null; } catch (RuntimeException e) { return "unknown"; } }
    @SuppressWarnings("deprecation") private boolean game() {
        if (app.features != null && app.features.game.status().front) return true; List<ActivityManager.RunningTaskInfo> l = app.getSystemService(ActivityManager.class).getRunningTasks(1); if (l == null || l.isEmpty() || l.get(0).topActivity == null) return false;
        try { return app.getPackageManager().getApplicationInfo(l.get(0).topActivity.getPackageName(), 0).category == ApplicationInfo.CATEGORY_GAME; } catch (PackageManager.NameNotFoundException e) { return false; } }
}
