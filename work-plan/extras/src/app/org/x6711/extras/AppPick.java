package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.os.Bundle;
import android.widget.*;
import java.util.*;
/** The app list behind three rows on the Apps page. The row (an activity-alias) says which one in its meta-data "mode": lock, volume or speed. */
public class AppPick extends Activity {
    private static final class Row { String pkg; CharSequence label; Ui.Item item; }
    private final List<Row> all = new ArrayList<>(); private String mode, typed = ""; private SharedPreferences p; private Ui ui; private boolean open, loaded;
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); p = App.of(this).prefs; CharSequence title = "";
        try { ActivityInfo i = getPackageManager().getActivityInfo(getComponentName(), PackageManager.GET_META_DATA); mode = i.metaData == null ? null : i.metaData.getString("mode"); title = i.loadLabel(getPackageManager()); } catch (PackageManager.NameNotFoundException e) { /* handled below */ }
        if (mode == null) { finish(); return; }
        ui = new Ui(this, title);
        if (!lock()) { list(); return; }
        if (!getSystemService(KeyguardManager.class).isDeviceSecure()) { LockActivity.needScreenLock(this); finish(); return; }
        if (AppWatch.locked(p).isEmpty()) list(); else LockActivity.prompt(this, title, this::list, c -> { if (!isDestroyed()) finish(); });   // otherwise anyone could simply switch the lock off here
    }
    private boolean lock() { return mode.equals("lock"); }
    @Override protected void onStop() { super.onStop(); if (mode != null && lock() && open && !isFinishing() && !isChangingConfigurations()) finish(); }
    private void list() {
        open = true; ui.list("Search apps", s -> { typed = s; draw(); }); draw();
        new Thread(() -> Features.safe("apps", () -> { List<Row> n = load(); runOnUiThread(() -> { loaded = true; all.clear(); all.addAll(n); draw(); }); })).start();
    }
    private void draw() {
        List<Ui.Item> l = new ArrayList<>();
        if (typed.isEmpty() && loaded) l.add(Ui.note(lock() ? "These apps open only with your fingerprint or PIN. Calls in them can always be answered; a normal phone call does not open them. The app may be visible for a moment before the lock appears. Its last screen can still be seen in recent apps, and its messages in notifications: switch those off in the app's notification settings. Settings and the second copy of a cloned app cannot be locked."
            : mode.equals("volume") ? "Part of the media volume. Calls, ringing and alarms stay as they are." : "Works only while the app is on the screen. 120 Hz is smoothest, 60 Hz saves battery. Direct power needs the charger and 20% battery."));
        for (Row r : all) if (r.label.toString().toLowerCase().contains(typed)) { if (lock()) r.item.on = AppWatch.locked(p).contains(r.pkg); else r.item.summary = state(r.pkg); l.add(r.item); }
        ui.show(l, loaded ? "No app found" : "");
    }
    private List<Row> load() {
        Set<String> skip = new HashSet<>(Collections.singleton(getPackageName())); PackageManager pm = getPackageManager();
        // the Phone app must open without a lock: emergency calls and answering
        if (lock()) { String d = getSystemService(android.telecom.TelecomManager.class).getDefaultDialerPackage(); if (d != null) skip.add(d); skip.addAll(Arrays.asList("com.android.dialer", "com.google.android.dialer", "com.android.emergency", "com.google.android.apps.safetyhub")); }
        List<Row> n = new ArrayList<>();
        // parts of the system itself (Settings, SIM menu) share one number with processes that always run: the phone never reports them as "in front", so a lock would do nothing
        for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) if (ri.activityInfo.applicationInfo.uid % 100000 >= android.os.Process.FIRST_APPLICATION_UID && skip.add(ri.activityInfo.packageName)) {
            Row r = new Row(); r.pkg = ri.activityInfo.packageName; r.label = ri.activityInfo.applicationInfo.loadLabel(pm); r.item = Ui.row(r.label, null, () -> click(r)); r.item.loader = () -> ri.loadIcon(pm); n.add(r); }
        n.sort((a, b) -> { boolean x = chosen(a.pkg), y = chosen(b.pkg); return x != y ? (x ? -1 : 1) : a.label.toString().compareToIgnoreCase(b.label.toString()); }); return n;
    }
    private boolean chosen(String pkg) { return lock() ? AppWatch.locked(p).contains(pkg) : !state(pkg).isEmpty(); }
    private String state(String pkg) {
        if (mode.equals("volume")) { int v = p.getInt("vol_" + pkg, 100); return v == 100 ? "" : v == 0 ? "Muted" : v + "%"; }
        String s = AppWatch.profile(p, pkg), o = s.startsWith("120") ? "Always 120 Hz" : s.startsWith("60") ? "At most 60 Hz" : "";
        return s.contains("direct") ? o.isEmpty() ? "Direct power" : o + ", direct power" : o;
    }
    private void click(Row r) {
        if (lock()) { Set<String> s = new HashSet<>(AppWatch.locked(p)); if (!s.remove(r.pkg)) s.add(r.pkg); p.edit().putStringSet("lock_apps", s).commit(); draw(); return; }
        if (mode.equals("volume")) {
            LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); l.setPadding(ui.px(24), ui.px(16), ui.px(24), 0);
            TextView t = ui.label("", 14, "variable-body-medium", Ui.soft(this)); SeekBar b = new SeekBar(this); b.setMax(100); b.setPadding(ui.px(8), ui.px(16), ui.px(8), ui.px(16)); l.addView(t); l.addView(b);
            b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() { @Override public void onProgressChanged(SeekBar x, int v, boolean u) { t.setText(v == 0 ? "Muted" : v == 100 ? "Normal (100%)" : v + "% of the media volume"); } @Override public void onStartTrackingTouch(SeekBar x) {} @Override public void onStopTrackingTouch(SeekBar x) {} });
            b.setProgress(0); t.setText("Muted"); b.setProgress(p.getInt("vol_" + r.pkg, 100));
            new AlertDialog.Builder(this).setTitle(r.label).setView(l).setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok, (x, w) -> {
                if (b.getProgress() >= 100) p.edit().remove("vol_" + r.pkg).commit(); else p.edit().putInt("vol_" + r.pkg, b.getProgress()).commit(); draw(); }).show(); return; }
        String[] names = {"Normal", "Always 120 Hz", "At most 60 Hz", "Direct power", "120 Hz and direct power"}, vals = {"", "120", "60", "direct", "120,direct"};
        new AlertDialog.Builder(this).setTitle(r.label).setSingleChoiceItems(names, Arrays.asList(vals).indexOf(AppWatch.profile(p, r.pkg)), (x, w) -> {
            if (w == 0) p.edit().remove("prof_" + r.pkg).commit(); else p.edit().putString("prof_" + r.pkg, vals[w]).commit(); draw(); x.dismiss(); }).show();
    }
}
