package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.*;
import android.os.*;
import android.os.storage.*;
import android.provider.Settings;
import android.telephony.*;
import java.util.*;
/** Settings > System > Phone check: looks at the phone once while the page opens and says in plain words what is wrong. Nothing runs when the page is closed and nothing leaves the phone. */
public class CheckPage extends Activity {
    private Ui ui; private App app; private CheckLogic.Facts facts; private boolean open; private static final long WEEK = 7 * 86400000L;
    @Override protected void onCreate(Bundle b) { super.onCreate(b); app = App.of(this); if (app.prefs == null || app.features == null) { finish(); return; } ui = new Ui(this, getString(R.string.check_t)); ui.list(null, null); }
    @Override protected void onStart() { super.onStart(); if (ui == null) return; open = true; app.features.askRoot("battinfo"); look(); app.features.h.postDelayed(again, 2500); }
    @Override protected void onStop() { super.onStop(); open = false; if (ui != null) app.features.h.removeCallbacks(again); }
    private final Runnable again = this::look;   // the battery chip answers a moment later
    private void look() {
        if (facts == null) { ui.show(new ArrayList<>(Collections.singletonList(Ui.row("Checking", "This takes a moment", null))), ""); ui.foot("Check again", null); }
        new Thread(() -> { CheckLogic.Facts f = collect(app); app.features.h.post(() -> { facts = f; if (open && !isDestroyed()) draw(); }); }, "phone-check").start(); }
    private void draw() {
        List<CheckLogic.Line> x = CheckLogic.lines(facts); int n = CheckLogic.problems(x); List<Ui.Item> l = new ArrayList<>(); l.add(Ui.header(CheckLogic.head(n))); boolean fine = n == 0;
        for (CheckLogic.Line i : x) { if (i.ok && !fine) { fine = true; l.add(Ui.header("Fine")); } l.add(Ui.row(i.title, i.text, i.act.isEmpty() ? null : () -> go(i.act))); }
        l.add(Ui.note("The check runs only while this page is open. Nothing is sent anywhere.")); ui.show(l, ""); ui.foot("Check again", () -> { facts = null; app.features.askRoot("battinfo"); look(); }); }
    private void go(String a) {
        Intent i; switch (a) {
            case "storage": i = new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS); break; case "battery": i = new Intent(this, BatteryActivity.class); break; case "apps": i = new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS); break;
            case "lock": i = new Intent(Settings.ACTION_SECURITY_SETTINGS); break; case "debug": i = new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS); break; case "sources": i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES); break;
            case "network": i = new Intent(Settings.ACTION_WIRELESS_SETTINGS); break; case "wifi": i = new Intent(Settings.ACTION_WIFI_SETTINGS); break; case "dialer": i = new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS); break;
            case "saver": i = new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS); break; default: i = new Intent(this, UpdatePage.class); }
        try { startActivity(i); } catch (ActivityNotFoundException | SecurityException e) { android.widget.Toast.makeText(this, "No app can open this", android.widget.Toast.LENGTH_LONG).show(); } }

    /** Every fact on its own: one that cannot be read must not hide the others. */
    static CheckLogic.Facts collect(App c) {
        CheckLogic.Facts f = new CheckLogic.Facts(); ContentResolver r = c.getContentResolver(); PackageManager pm = c.getPackageManager();
        Features.safe("check battery", () -> { Map<String, String> m = BatteryActivity.chip(c); f.health = BatteryActivity.num(m, "health"); f.cycles = BatteryActivity.num(m, "cycles");
            Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)); if (b == null) return; int t = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -10); f.temp = t < 0 ? -1 : t / 10f; f.plugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
            int ua = c.getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW); if (ua < 0 && ua > -20000000) f.weakMa = -ua / 1000; });
        Features.safe("check heat", () -> f.thermal = c.getSystemService(PowerManager.class).getCurrentThermalStatus());
        Features.safe("check storage", () -> { f.free = Environment.getDataDirectory().getUsableSpace(); f.total = Environment.getDataDirectory().getTotalSpace();
            for (StorageVolume v : c.getSystemService(StorageManager.class).getStorageVolumes()) if (v.isRemovable() && Environment.MEDIA_MOUNTED.equals(v.getState()) && v.getDirectory() != null) { f.cardTotal = v.getDirectory().getTotalSpace(); f.cardFree = v.getDirectory().getUsableSpace(); } });
        Features.safe("check lock", () -> f.locked = c.getSystemService(KeyguardManager.class).isDeviceSecure());
        Features.safe("check finger", () -> f.finger = c.getSystemService(android.hardware.biometrics.BiometricManager.class).canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG) != android.hardware.biometrics.BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED);
        Features.safe("check settings", () -> { Intent u = c.registerReceiver(null, new IntentFilter("android.hardware.usb.action.USB_STATE")); f.debugging = Settings.Global.getInt(r, Settings.Global.ADB_ENABLED, 0) != 0 || u != null && u.getBooleanExtra("adb", false);   // Android tells apps "off" in the setting
             f.airplane = Settings.Global.getInt(r, Settings.Global.AIRPLANE_MODE_ON, 0) != 0; f.saver = c.getSystemService(PowerManager.class).isPowerSaveMode(); });
        Features.safe("check network", () -> { ConnectivityManager m = c.getSystemService(ConnectivityManager.class); NetworkCapabilities n = m.getNetworkCapabilities(m.getActiveNetwork()); f.wifi = n != null && n.hasTransport(NetworkCapabilities.TRANSPORT_WIFI); f.online = n != null && n.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED); });
        Features.safe("check sim", () -> f.sim = sim(c));
        Features.safe("check dialer", () -> f.dialer = c.getSystemService(android.telecom.TelecomManager.class).getDefaultDialerPackage() != null);
        Features.safe("check crashes", () -> { f.crashed = null; f.crashed = stopped(c); });
        Features.safe("check sources", () -> f.anyApp = sources(c));
        Features.safe("check updates", () -> { f.updateWaiting = !Updates.found(c).isEmpty(); long at = c.prefs.getLong(Updates.AT, 0); f.updates = at != 0; f.updatesOld = at != 0 && !Updates.fresh(at); });
        f.upDays = SystemClock.elapsedRealtime() / 86400000L; return f; }
    /** 0 = in service, 1 = no card, 2 = the card asks for its PIN, 3 = no network. */
    private static int sim(Context c) {
        TelephonyManager t = c.getSystemService(TelephonyManager.class); int best = -1;
        for (int i = 0; i < t.getActiveModemCount(); i++) {
            int s = t.getSimState(i), v; if (s == TelephonyManager.SIM_STATE_ABSENT || s == TelephonyManager.SIM_STATE_UNKNOWN || s == TelephonyManager.SIM_STATE_NOT_READY) v = 1; else if (s == TelephonyManager.SIM_STATE_PIN_REQUIRED || s == TelephonyManager.SIM_STATE_PUK_REQUIRED) v = 2;
            else { int id = SubscriptionManager.getSubscriptionId(i); ServiceState x = id == SubscriptionManager.INVALID_SUBSCRIPTION_ID ? null : t.createForSubscriptionId(id).getServiceState(); if (x == null) continue; v = x.getState() == ServiceState.STATE_IN_SERVICE ? 0 : 3; }
            if (best < 0 || v == 0 || best == 1 && v > 1) best = v; }
        return best; }
    /** Apps with an icon that crashed or hung. Android keeps the last ends of every app. */
    private static List<String> stopped(Context c) {
        List<String> l = new ArrayList<>(); ActivityManager a = c.getSystemService(ActivityManager.class); PackageManager p = c.getPackageManager(); long from = System.currentTimeMillis() - WEEK;
        for (ApplicationInfo i : p.getInstalledApplications(0)) if (p.getLaunchIntentForPackage(i.packageName) != null) try {
            for (ApplicationExitInfo x : a.getHistoricalProcessExitReasons(i.packageName, 0, 0)) { int r = x.getReason(); if (x.getTimestamp() >= from && (r == ApplicationExitInfo.REASON_CRASH || r == ApplicationExitInfo.REASON_CRASH_NATIVE || r == ApplicationExitInfo.REASON_ANR)) { l.add(i.loadLabel(p).toString()); break; } }
        } catch (RuntimeException e) { /* this app only */ }
        return l; }
    /** Apps the owner allowed to install others; stores that came with the system do not count. */
    private static boolean sources(Context c) {
        AppOpsManager o = c.getSystemService(AppOpsManager.class);
        for (ApplicationInfo i : c.getPackageManager().getInstalledApplications(0)) if ((i.flags & ApplicationInfo.FLAG_SYSTEM) == 0 && o.unsafeCheckOpNoThrow("android:request_install_packages", i.uid, i.packageName) == AppOpsManager.MODE_ALLOWED) return true;
        return false; }
}
