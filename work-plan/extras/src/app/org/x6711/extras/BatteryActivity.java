package org.x6711.extras;
import android.app.Activity;
import android.content.*;
import android.os.*;
import java.io.*;
import java.util.*;
/** Battery health from the phone's own charging chip. Works only while it is open. */
public class BatteryActivity extends Activity {
    private Ui ui; private final Handler h = new Handler(Looper.getMainLooper()); private final Runnable tick = this::draw; private Intent last;
    private final BroadcastReceiver rx = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { last = i; } };
    @Override protected void onCreate(Bundle b) { super.onCreate(b); ui = new Ui(this, "Battery health"); ui.list(null, null); }
    @Override protected void onStart() { super.onStart(); last = registerReceiver(rx, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)); App.of(this).features.askRoot("battinfo"); Diary.ask(App.of(this)); draw(); }
    @Override protected void onStop() { h.removeCallbacks(tick); unregisterReceiver(rx); super.onStop(); }
    private static int num(Map<String, String> m, String k) { try { return Integer.parseInt(m.getOrDefault(k, "").trim()); } catch (NumberFormatException e) { return -1; } }
    private static String f(String s, Object... a) { return String.format(Locale.getDefault(), s, a); }
    /** Written by the root helper: the app itself may not read these files. */
    static Map<String, String> chip(Context c) {
        Map<String, String> m = new HashMap<>();
        try (BufferedReader r = new BufferedReader(new FileReader(new File(c.getFilesDir(), "ctl/batt")))) { String l; while ((l = r.readLine()) != null) { int i = l.indexOf('='); if (i > 0) m.put(l.substring(0, i), l.substring(i + 1)); } } catch (IOException e) { /* comes within a second */ }
        return m;
    }
    static int health(Context c) { return num(chip(c), "health"); }
    private void draw() {
        Map<String, String> m = chip(this); int health = num(m, "health"), cycles = num(m, "cycles"); List<Ui.Item> l = new ArrayList<>();
        l.add(Ui.header("Condition"));
        l.add(Ui.row("Health", health > 0 && health <= 100 ? health + "% of new, about " + health * 50 + " of 5000 mAh" : m.isEmpty() ? "Reading the charging chip" : "Not available", null));
        l.add(Ui.row("Full charges so far", cycles >= 0 ? String.valueOf(cycles) : m.isEmpty() ? "Reading the charging chip" : "Not available", null));
        if (last != null) {
            int ma = getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) / 1000; boolean plugged = last.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
            l.add(Ui.header("Now")); l.add(Ui.row("Level", last.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) + "%", null));
            l.add(Ui.row("Temperature", f("%.1f °C", last.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0), null));
            if (Math.abs(ma) < 100000) l.add(Ui.row(ma >= 0 ? "Going into the battery" : "Coming out of the battery", f("%d mA at %.2f V", Math.abs(ma), last.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000.0), null));
            if (plugged) l.add(Ui.row("Charging", Battery.line(this, last), null));
        }
        l.addAll(Diary.rows(App.of(this)));
        l.add(Ui.note("Health and the number of full charges come from the phone maker's own battery program.")); ui.show(l, ""); h.removeCallbacks(tick); h.postDelayed(tick, 2000);
    }
}
