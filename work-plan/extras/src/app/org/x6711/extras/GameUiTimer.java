package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.os.*;
/** The timer of the game panel. Android's alarm service counts, so it also rings when the game was left or closed, while the phone sleeps and after a crash of this app. */
final class GameUiTimer {
    static final String UP = "org.x6711.extras.GAME_TIMER", CH = "game_timer"; static final int N_TIMER = 7106; private static long end;   // elapsedRealtime, 0 = no timer
    static boolean on() { return end > 0; }
    static long left() { return end - SystemClock.elapsedRealtime(); }
    private static PendingIntent pi(Context c) { return PendingIntent.getBroadcast(c, 0, new Intent(c, FeatureReceiver.class).setAction(UP), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT); }
    static void start(Context c, int minutes) {
        end = SystemClock.elapsedRealtime() + minutes * 60000L; c.getSystemService(NotificationManager.class).cancel(N_TIMER);
        c.getSystemService(AlarmManager.class).setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, end, pi(c)); }
    static void stop(Context c) { end = 0; c.getSystemService(AlarmManager.class).cancel(pi(c)); }
    /** From FeatureReceiver. In the game one line and a vibration, everywhere else a notification with sound. */
    static boolean fired(Context c, String action) {
        if (!UP.equals(action)) return false; end = 0; GameUiPanel p = GameUi.it == null ? null : GameUi.it.panel;
        if (p != null && p.shown()) { p.say("Time is up"); c.getSystemService(Vibrator.class).vibrate(VibrationEffect.createWaveform(new long[]{0, 250, 150, 250}, -1)); return true; }
        NotificationManager n = c.getSystemService(NotificationManager.class);
        if (n.getNotificationChannel(CH) == null) { NotificationChannel x = new NotificationChannel(CH, "Timer of the game panel", NotificationManager.IMPORTANCE_HIGH); x.enableVibration(true); n.createNotificationChannel(x); }   // with the normal notification sound
        n.notify(N_TIMER, new Notification.Builder(c, CH).setSmallIcon(R.drawable.gameui_clock).setCategory(Notification.CATEGORY_ALARM).setContentTitle("Time is up").setContentText("The timer you set in the game panel").setAutoCancel(true).build()); return true; }
}
