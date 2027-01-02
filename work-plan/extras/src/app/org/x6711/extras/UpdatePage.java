package org.x6711.extras;
import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.text.format.DateUtils;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.*;
/** Settings > System > System update. Android's own row opens this page, because its filter goes before the one of Google, which knows nothing about this system. */
public class UpdatePage extends Activity {
    private Ui ui; private SharedPreferences p; private final Runnable draw = this::draw;
    @Override protected void onCreate(Bundle b) { super.onCreate(b); p = App.of(this).prefs; if (p == null) { finish(); return; } ui = new Ui(this, getString(R.string.up_t)); ui.list(null, null); }
    @Override protected void onStart() { super.onStart(); if (ui == null) return; Updates.page = Ota.page = draw; if (Updates.auto(p) && !Updates.busy() && Math.abs(System.currentTimeMillis() - p.getLong(Updates.AT, 0)) > Updates.DAY && Updates.wifi(this)) look(); else draw(); }
    @Override protected void onStop() { super.onStop(); if (Updates.page == draw) Updates.page = null; if (Ota.page == draw) Ota.page = null; }
    private void look() { Updates.check(this, null, false, null); }
    private void draw() {
        if (isDestroyed()) return; List<Ui.Item> l = new ArrayList<>(); List<UpdateLogic.Build> n = Updates.found(this); boolean busy = Updates.busy(); long at = p.getLong(Updates.AT, 0); int mine = Updates.mine(this);
        if (Ota.step == Ota.Step.LOADING || Ota.step == Ota.Step.INSTALLING || Ota.step == Ota.Step.READY) { working(l); return; } UpdateLogic.Build to = UpdateLogic.step(n, mine);
        String when = at == 0 ? "Not checked yet" : "Last checked: " + DateUtils.formatDateTime(this, at, DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH);
        String state = busy ? "Checking" : Updates.last == Updates.Result.OFFLINE ? "No internet connection. " + when : Updates.last == Updates.Result.FAILED ? "The check did not work. Try again later. " + when : when;
        l.add(Ui.row(!n.isEmpty() ? "Version " + n.get(0).n + " is available" : !Updates.fresh(at) ? "Version " + mine + " is installed" : "Your system is up to date", n.isEmpty() && at == 0 ? state : (n.isEmpty() && !Updates.fresh(at) ? "" : "Installed: version " + mine + "\n") + state, null));
        if (!n.isEmpty()) {
            if (Ota.step == Ota.Step.FAILED) l.add(Ui.row("The update was not installed", Ota.text, null));
            if (to == null) l.add(Ui.row("How to install", "This version needs the computer and the cable. Your apps and data stay, but make a copy of important things first.", () -> open(new Intent(Intent.ACTION_VIEW, Uri.parse(Updates.PAGE + "/blob/main/docs/INSTALL.md#update-to-a-newer-build")))));
            for (UpdateLogic.Build b : n) { l.add(Ui.header("New in version " + b.n)); StringBuilder s = new StringBuilder(); for (String c : b.changes) s.append(s.length() > 0 ? "\n" : "").append("• ").append(c); if (!b.patch.isEmpty() && b.patch.compareTo(Build.VERSION.SECURITY_PATCH) > 0) s.append(s.length() > 0 ? "\n" : "").append("• Android security fixes of ").append(date(b.patch)); l.add(Ui.note(s.length() == 0 ? "No details" : s)); }
        }
        boolean on = Updates.auto(p); Ui.Item i = Ui.row("Check automatically", "Once a day on Wi-Fi, with a notification when there is a new version. Only the public list of versions is read from GitHub. Your data and the model of the phone are not sent.", () -> { p.edit().putBoolean(Updates.AUTO, !on).commit(); draw(); }); i.on = on; l.add(Ui.header("Options")); l.add(i);
        l.add(Ui.header("On this phone")); l.add(Ui.row("Android version", Build.VERSION.RELEASE, null)); l.add(Ui.row("Android security fixes", date(Build.VERSION.SECURITY_PATCH), null));
        String v = GameLevers.prop("ro.vendor.build.security_patch"); if (v != null && !v.isEmpty()) l.add(Ui.row("Drivers and modem", date(v) + ". They come from the maker of the phone and are not updated any more.", null));
        Intent apps = new Intent("com.google.android.finsky.VIEW_MY_DOWNLOADS").setPackage("com.android.vending"); if (getPackageManager().resolveActivity(apps, 0) != null) { l.add(Ui.header("Apps")); l.add(Ui.row("App updates", "Opens the Play Store", () -> open(apps))); }
        String back = Ota.last(this, "back"); if (back.matches("[0-9]{1,6}") && Integer.parseInt(back) < mine) { l.add(Ui.header("If something is wrong")); l.add(Ui.row("Go back to version " + back, "The version before is still on the phone. Your apps and data stay.", () -> back(back))); }
        ui.show(l, ""); if (to != null && !busy) { long size = to.files.get(mine); ui.foot("Download and install (" + Math.max(1, size / 1000000) + " MB)", () -> load(mine, to.n, size)); return; } ui.foot(busy ? "Checking" : "Check now", busy ? null : this::look);
    }
    private void working(List<Ui.Item> l) {
        boolean load = Ota.step == Ota.Step.LOADING, done = Ota.step == Ota.Step.READY; l.add(Ui.row(done ? "Version " + Ota.target + " is ready" : load ? "Downloading version " + Ota.target : "Installing version " + Ota.target, done ? "Restart the phone to finish. That takes a minute or two longer than usual." : load ? Ota.percent + "%" : Ota.text + " " + Ota.percent + "%", null));
        if (!done) l.add(Ui.note(load ? "You can leave this page." : "You can go on using the phone. The running system is not touched: the new one is written beside it and checked before the switch.")); else l.add(Ui.note("If the new version does not start, the phone goes back to this one by itself."));
        ui.show(l, ""); ui.foot(done ? "Restart now" : load ? "Stop" : "Installing", done ? () -> Ota.restart(this) : load ? Ota::cancel : null); }
    private void load(int mine, int to, long size) {
        String w = Ota.wait(this, size); if (w != null) { android.widget.Toast.makeText(this, w, android.widget.Toast.LENGTH_LONG).show(); return; } if (Updates.wifi(this)) { Ota.load(this, mine, to, size); return; }
        new android.app.AlertDialog.Builder(this).setTitle("Use mobile data?").setMessage("The phone is not on Wi-Fi. The download is " + Math.max(1, size / 1000000) + " MB.").setNegativeButton("Cancel", null).setPositiveButton("Download", (d, i) -> Ota.load(this, mine, to, size)).show(); }
    private void back(String v) { new android.app.AlertDialog.Builder(this).setTitle("Go back to version " + v + "?").setMessage("The phone restarts at once. Your apps and data stay.").setNegativeButton("Cancel", null).setPositiveButton("Go back", (d, i) -> { if (Ota.inCall(this)) return; Ota.mark(App.of(this), Integer.parseInt(v)); App.of(this).features.askRoot("otaback"); }).show(); }
    private void open(Intent i) { try { startActivity(i); } catch (ActivityNotFoundException | SecurityException e) { android.widget.Toast.makeText(this, "No app can open this", android.widget.Toast.LENGTH_LONG).show(); } }
    static String date(String d) { try { SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT); f.setLenient(false); return DateFormat.getDateInstance(DateFormat.LONG).format(f.parse(d)); } catch (java.text.ParseException e) { return d; } }
}
