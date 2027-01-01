package org.x6711.extras;
import android.app.NotificationManager;
import android.content.*;
/** Do Not Disturb can mute music or alarms: Android then reads 0 and drops a new volume without a word. Tells when to try again; listens only while a volume of the owner waits. */
final class Unmute extends BroadcastReceiver {
    private final Features f; private final Runnable again; private boolean on;
    Unmute(Features f, Runnable back) { this.f = f; again = () -> Features.safe("volume back", back); }
    void listen(boolean w) {
        if (w == on) return; on = w; if (!w) { f.h.removeCallbacks(again); f.app.unregisterReceiver(this); return; }
        IntentFilter i = new IntentFilter(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED); i.addAction(NotificationManager.ACTION_NOTIFICATION_POLICY_CHANGED); i.addAction(NotificationManager.ACTION_CONSOLIDATED_NOTIFICATION_POLICY_CHANGED); f.app.registerReceiver(this, i, Context.RECEIVER_EXPORTED); }   // only the system can send these
    @Override public void onReceive(Context c, Intent i) { f.h.removeCallbacks(again); f.h.postDelayed(again, 500); }   // the sound service needs a moment
}
