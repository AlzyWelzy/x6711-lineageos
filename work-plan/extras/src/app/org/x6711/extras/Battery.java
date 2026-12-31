package org.x6711.extras;
import android.app.NotificationManager;
import android.content.*;
import android.os.BatteryManager;
import java.util.Locale;
/** Charging details as a notification, a "charged enough" sound and a heat warning. Listens to battery news only while the charger is connected. */
final class Battery {
    private final Features f; private final Context c; private boolean on, plugged, told, hot;
    private final BroadcastReceiver plug = new BroadcastReceiver() { @Override public void onReceive(Context x, Intent i) { Features.safe("plug", () -> listen(Intent.ACTION_POWER_CONNECTED.equals(i.getAction()))); } };
    private final BroadcastReceiver news = new BroadcastReceiver() { @Override public void onReceive(Context x, Intent i) { Features.safe("battery", () -> show(i)); } };
    Battery(Features f) { this.f = f; c = f.app; }
    private boolean note() { return f.prefs.getBoolean("chg_note", false); } private boolean heat() { return f.prefs.getBoolean("chg_hot", false); } private int level() { return Integer.parseInt(f.prefs.getString("chg_alert", "0")); }
    void update() {
        boolean w = note() || heat() || level() > 0; listen(false);
        if (w && !on) { IntentFilter i = new IntentFilter(Intent.ACTION_POWER_CONNECTED); i.addAction(Intent.ACTION_POWER_DISCONNECTED); c.registerReceiver(plug, i, Context.RECEIVER_EXPORTED); }
        if (!w && on) c.unregisterReceiver(plug);
        on = w; if (!w) return;
        Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)); if (b != null && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0) listen(true);
    }
    private NotificationManager nm() { return c.getSystemService(NotificationManager.class); }
    private void listen(boolean p) {
        if (p == plugged) return; plugged = p; told = hot = false;
        if (p) c.registerReceiver(news, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)); else { c.unregisterReceiver(news); nm().cancel(22); }
    }
    static String line(Context c, Intent i) {
        BatteryManager b = c.getSystemService(BatteryManager.class); double ma = b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) / 1000.0, w = ma * i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1e6;
        String s = String.format(Locale.getDefault(), "%.1f W into the battery, %.0f mA, %.1f °C", w, ma, i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0);
        if (Math.abs(ma) > 100000) return String.format(Locale.getDefault(), "%.1f °C", i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0);   // the chip gave no number
        if (ma < -20) return String.format(Locale.getDefault(), "The phone uses more than the charger gives (%.0f mA), %.1f °C", ma, i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0);
        if (ma <= 20) s = String.format(Locale.getDefault(), "The battery is resting (%.0f mA), %.1f °C", ma, i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0);
        long left = b.computeChargeTimeRemaining(); return left > 0 && ma > 20 ? s + ", full in " + left / 60000 + " min" : s;
    }
    private void show(Intent i) {
        int lv = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0), t = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
        if (note()) nm().notify(22, Features.note(c, "charging", "Charging details", NotificationManager.IMPORTANCE_LOW).setContentTitle("Charging, " + lv + "%").setContentText(line(c, i)).setOngoing(true)
            .setContentIntent(android.app.PendingIntent.getActivity(c, 3, new Intent(c, BatteryActivity.class), android.app.PendingIntent.FLAG_IMMUTABLE)).build());
        if (level() > 0 && lv >= level() && !told) { told = true; alert(23, "Battery is at " + lv + "%", "You can unplug the charger now"); }
        if (heat() && t >= 450 && !hot) { hot = true; alert(24, "Battery is " + t / 10 + " °C", "Let the phone cool down: unplug it or switch on Direct power"); } else if (t < 420) hot = false;
    }
    private void alert(int id, String title, String text) {
        String ch = "charge_alert"; NotificationManager n = nm();
        if (n.getNotificationChannel(ch) == null) n.createNotificationChannel(new android.app.NotificationChannel(ch, "Charging alerts", NotificationManager.IMPORTANCE_HIGH));   // with the normal notification sound
        n.notify(id, new android.app.Notification.Builder(c, ch).setSmallIcon(R.drawable.ic).setContentTitle(title).setContentText(text).setAutoCancel(true).build());
    }
}
