package org.x6711.extras;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.*;
import android.os.Bundle;
import android.text.InputType;
import android.widget.*;
import java.util.*;
import java.util.function.*;
import org.json.*;
/** One routine: when, and what changes. Nothing happens before "Save". */
public class AutoEdit extends Activity {
    private static final String[] WHEN = {"At a time", "At a Wi-Fi", "With a Bluetooth device", "On the charger", "When the battery is low", "While an app is open"}, DAY = {"Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"}, LOW = {"50", "40", "30", "20", "15", "10"};
    private Ui ui; AutoRule r; private String first, open; private boolean leave; private AlertDialog box;   // first: as it was; open: name of the app to open
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); Auto a = Auto.it; String id = getIntent().getStringExtra("id"); AutoRule o = a == null || id == null ? null : a.find(id); r = o == null ? new AutoRule() : o.copy(); first = text(); if (b != null) try { AutoRule s = AutoRule.copy(new JSONObject(b.getString("r"))); r = s; } catch (JSONException | RuntimeException e) { /* starts again with the stored one */ }
        ui = new Ui(this, o == null ? "New routine" : "Routine"); ui.list(null, null); if (a == null || id != null && o == null) { leave = true; finish(); return; } draw(); }
    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putString("r", text()); }
    @Override protected void onDestroy() { super.onDestroy(); if (box != null) box.dismiss(); }
    private String text() { try { return r.json().toString(); } catch (JSONException e) { throw new IllegalStateException(e); } }
    /** Back with changes that are not saved: ask once. */
    @Override public void finish() { if (leave || text().equals(first)) { super.finish(); return; } show(new AlertDialog.Builder(this).setMessage("Leave without saving?").setPositiveButton("Leave", (d, w) -> { leave = true; finish(); }).setNegativeButton("Keep editing", null)); }
    private void show(AlertDialog.Builder b) { if (isFinishing() || isDestroyed()) return; if (box != null) box.dismiss(); box = b.show(); }

    private void draw() {
        List<Ui.Item> l = new ArrayList<>(); l.add(Ui.header("When")); int w = AutoRule.WHEN.indexOf(r.when); l.add(Ui.row("Start", WHEN[w], () -> pick("Start", Arrays.asList(WHEN), w, i -> { if (i != w) { r.when = AutoRule.WHEN.get(i); r.what = r.when.equals(AutoRule.LOW) ? "20" : ""; r.name = ""; } draw(); })));
        switch (r.when) {
            case AutoRule.TIME: l.add(Ui.row("From", AutoRule.clock(r.from), () -> time(r.from, m -> r.from = m))); l.add(Ui.row("To", AutoRule.clock(r.to) + (r.wholeDay() ? ", so it lasts a whole day" : r.to < r.from ? " on the next day" : ""), () -> time(r.to, m -> r.to = m))); l.add(Ui.row("Days", AutoRule.days(r.days) + (r.to <= r.from && (r.days & 127) != 127 ? ". The day on which it starts counts." : ""), this::days)); break;
            case AutoRule.WIFI: l.add(Ui.row("Wi-Fi network", r.what.isEmpty() ? "Choose" : r.what, this::networks)); break;
            case AutoRule.BT: l.add(Ui.row("Bluetooth device", r.what.isEmpty() ? "Choose" : r.name, () -> { try { devices(); } catch (SecurityException e) { Toast.makeText(this, "Allow \"Nearby devices\" for this app first", Toast.LENGTH_LONG).show(); } })); break;
            case AutoRule.LOW: l.add(Ui.row("Battery below", r.what + "%. Ends 3% higher, so that it does not go back and forth.", () -> pick("Battery below", percent(LOW), Arrays.asList(LOW).indexOf(r.what), i -> { r.what = LOW[i]; draw(); }))); break;
            case AutoRule.APP: l.add(Ui.row("App", r.what.isEmpty() ? "Choose" : r.name, () -> apps("App", true, (p, n) -> { r.what = p; r.name = n; draw(); }))); break; }
        l.add(Ui.header("What changes")); for (String k : AutoRule.CAN.keySet()) { if (k.equals("open") && r.when.equals(AutoRule.APP)) continue; String v = r.then.get(k); l.add(Ui.row(AutoRule.label(k), v == null ? "Stays as it is" : k.equals("open") ? label(v) : AutoRule.value(k, v), () -> value(k))); }
        l.add(Ui.note(hint())); Auto a = Auto.it;
        if (!r.id.isEmpty()) { l.add(Ui.header("This routine")); Ui.Item s = Ui.row("Switched on", null, null); s.on = r.on; s.click = () -> { r.on = !r.on; draw(); }; l.add(s);
            if (a.rules.size() > 1 && !a.rules.get(0).id.equals(r.id)) l.add(Ui.row("Move to the top", "The upper routine counts when two want different things", () -> { if (done(() -> a.top(r.id))) draw(); })); l.add(Ui.row("Delete", null, () -> show(new AlertDialog.Builder(this).setMessage("Delete this routine?").setPositiveButton("Delete", (d, x) -> { if (done(() -> a.remove(r.id))) { leave = true; finish(); } }).setNegativeButton(android.R.string.cancel, null)))); }
        ui.show(l, ""); ui.foot("Save", this::save); }
    private String hint() {
        StringBuilder b = new StringBuilder("At the end the phone gets back what it had before."); if ("silent".equals(r.then.get("mode"))) b.append(" Silent: calls do not ring, the alarm clock still does."); if (r.then.containsKey("zen")) b.append(" Do Not Disturb: the alarm clock still rings, and somebody who calls twice within 15 minutes gets through.");
        if (r.then.containsKey("rate")) b.append(" An app or game with a screen speed of its own keeps it."); if ("on".equals(r.then.get("saver"))) b.append(" Android switches Battery Saver off on the charger."); if ("off".equals(r.then.get("bt"))) b.append(" Bluetooth off also disconnects your watch and earbuds."); if (r.then.containsKey("open")) b.append(" An app opens only if the phone is unlocked and in use at that moment."); return b.toString(); }
    private void save() { String p = r.problem(); if (p != null) Toast.makeText(this, p, Toast.LENGTH_LONG).show(); else if (done(() -> Auto.it.save(r))) { leave = true; finish(); } }
    /** The call recorder lives in this process: an error ends in a message, never in a crash. */
    private boolean done(Runnable x) { String p; try { x.run(); return true; } catch (IllegalArgumentException e) { p = e.getMessage(); } catch (RuntimeException e) { android.util.Log.w(Features.TAG, "routine page", e); p = "Could not be saved. Is the phone full?"; } Toast.makeText(this, p, Toast.LENGTH_LONG).show(); return false; }

    // ---------------------------------------------------------------- the questions
    private void pick(String title, List<String> names, int now, IntConsumer done) { show(new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(names.toArray(new String[0]), now, (d, i) -> { d.dismiss(); done.accept(i); }).setNegativeButton(android.R.string.cancel, null)); }
    private static List<String> percent(String[] v) { List<String> l = new ArrayList<>(); for (String s : v) l.add(s + "%"); return l; }
    private void time(int now, IntConsumer done) { if (box != null) box.dismiss(); TimePickerDialog d = new TimePickerDialog(this, (v, h, m) -> { done.accept(h * 60 + m); draw(); }, now / 60, now % 60, android.text.format.DateFormat.is24HourFormat(this)); box = d; d.show(); }
    private void days() { boolean[] b = new boolean[7]; for (int i = 0; i < 7; i++) b[i] = (r.days >> i & 1) == 1; show(new AlertDialog.Builder(this).setTitle("Days").setMultiChoiceItems(DAY, b, (d, i, on) -> b[i] = on).setPositiveButton(android.R.string.ok, (d, w) -> { int n = 0; for (int i = 0; i < 7; i++) if (b[i]) n |= 1 << i; if (n == 0) Toast.makeText(this, "Choose at least one day", Toast.LENGTH_SHORT).show(); else r.days = n; draw(); }).setNegativeButton(android.R.string.cancel, null)); }
    private void value(String k) {
        if (k.equals("open")) { if (r.then.containsKey(k)) pick(AutoRule.label(k), Arrays.asList("No app", "Choose another app"), -1, i -> { if (i == 0) { set(k, null); return; } apps(AutoRule.label(k), false, (p, n) -> { open = n; set(k, p); }); }); else apps(AutoRule.label(k), false, (p, n) -> { open = n; set(k, p); }); return; }
        List<String> v = AutoRule.CAN.get(k), n = new ArrayList<>(); n.add("Stays as it is"); for (String s : v) n.add(AutoRule.value(k, s)); pick(AutoRule.label(k), n, v.indexOf(r.then.get(k)) + 1, i -> set(k, i == 0 ? null : v.get(i - 1))); }
    private void set(String k, String v) { if (v == null) r.then.remove(k); else r.then.put(k, v); draw(); }
    private void networks() {
        show(new AlertDialog.Builder(this).setMessage("Looking for your saved networks\u2026").setNegativeButton(android.R.string.cancel, null)); AlertDialog mine = box;
        Auto.it.networks(l -> { if (box != mine || !mine.isShowing()) return; List<String> n = new ArrayList<>(l); n.add("Type the name"); pick("Wi-Fi network", n, l.indexOf(r.what), i -> { if (i < l.size()) { r.what = l.get(i); draw(); } else type(); }); }); }
    private void type() {
        EditText e = new EditText(this); e.setSingleLine(); e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); e.setText(r.what); e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(32)}); FrameLayout f = new FrameLayout(this); f.setPadding(ui.px(24), ui.px(8), ui.px(24), 0); f.addView(e);
        show(new AlertDialog.Builder(this).setTitle("Name of the Wi-Fi").setMessage("Exactly as it is written in the list of networks").setView(f).setPositiveButton(android.R.string.ok, (d, w) -> { r.what = e.getText().toString(); draw(); }).setNegativeButton(android.R.string.cancel, null)); }
    private void devices() {
        BluetoothManager m = getSystemService(BluetoothManager.class); BluetoothAdapter a = m == null ? null : m.getAdapter(); if (a == null || a.getState() != BluetoothAdapter.STATE_ON) { Toast.makeText(this, "Switch Bluetooth on first", Toast.LENGTH_LONG).show(); return; }
        List<BluetoothDevice> l = new ArrayList<>(a.getBondedDevices()); if (l.isEmpty()) { Toast.makeText(this, "No device is paired with this phone yet", Toast.LENGTH_LONG).show(); return; } List<String> n = new ArrayList<>(); int now = -1; for (BluetoothDevice d : l) { if (d.getAddress().equals(r.what)) now = n.size(); String s = d.getAlias(); n.add(s == null ? "Device without a name" : s); }
        pick("Bluetooth device", n, now, i -> { r.what = l.get(i).getAddress(); r.name = n.get(i); draw(); }); }
    private String label(String pkg) { if (open != null) return open; try { return getPackageManager().getApplicationInfo(pkg, 0).loadLabel(getPackageManager()).toString(); } catch (PackageManager.NameNotFoundException e) { return "This app is not installed any more"; } }
    /** watched: only apps that AppWatch can see, without the games of game mode, which has its own settings. */
    private void apps(String title, boolean watched, BiConsumer<String, String> done) {
        Set<String> skip = new HashSet<>(); skip.add(getPackageName()); if (watched) skip.addAll(App.of(this).features.game.games()); show(new AlertDialog.Builder(this).setMessage("Looking for your apps\u2026").setNegativeButton(android.R.string.cancel, null)); AlertDialog mine = box;
        new Thread(() -> Features.safe("apps", () -> { PackageManager pm = getPackageManager(); List<String[]> l = new ArrayList<>();
            for (ResolveInfo i : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) { ApplicationInfo a = i.activityInfo.applicationInfo; if ((!watched || a.uid % 100000 >= android.os.Process.FIRST_APPLICATION_UID) && skip.add(a.packageName)) l.add(new String[]{a.packageName, a.loadLabel(pm).toString()}); }
            l.sort((x, y) -> x[1].compareToIgnoreCase(y[1])); List<String> n = new ArrayList<>(); for (String[] x : l) n.add(x[1]); runOnUiThread(() -> { if (box == mine && mine.isShowing()) pick(title, n, -1, i -> done.accept(l.get(i)[0], l.get(i)[1])); }); })).start(); }
}
