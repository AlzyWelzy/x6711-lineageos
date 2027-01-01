package org.x6711.extras;
import android.app.*;
import android.content.Intent;
import android.content.pm.*;
import android.os.Bundle;
import java.util.*;
/** The page behind "App timers": today's use of every app, and a daily time for each. */
public class DayTimersPage extends Activity {
    private static final int[] MIN = {0, 5, 10, 15, 30, 45, 60, 90, 120, 180, 240};
    private static final class Row { String pkg; CharSequence label; Ui.Item item; long used; }
    private final List<Row> all = new ArrayList<>(); private String typed = ""; private Ui ui; private boolean loaded; private long total;
    @Override protected void onCreate(Bundle b) { super.onCreate(b); ui = new Ui(this, getString(R.string.day_timers)); ui.list("Search apps", s -> { typed = s; draw(); }); draw(); }
    @Override protected void onResume() { super.onResume(); new Thread(() -> Features.safe("apps", () -> { List<Row> n = load(); runOnUiThread(() -> { loaded = true; all.clear(); all.addAll(n); draw(); }); })).start(); }
    private int limit(String p) { return App.of(this).prefs.getInt(DayTimers.LIMIT + p, 0); }
    private void draw() {
        List<Ui.Item> l = new ArrayList<>(); if (typed.isEmpty() && loaded) l.add(Ui.note("Today on the screen: " + DayLogic.time(total) + ". Tap an app to give it a daily time. When it is used up, a page covers the app until midnight. Calls are never interrupted. The second copy of a cloned app is not counted."));
        for (Row r : all) if (r.label.toString().toLowerCase().contains(typed)) { int m = limit(r.pkg); r.item.summary = (r.used < DayLogic.MIN ? r.used > 0 ? "Less than a minute today" : "Not used today" : DayLogic.time(r.used) + " today") + (m == 0 ? "" : ", " + DayLogic.time(m * DayLogic.MIN) + " allowed"); l.add(r.item); }
        ui.show(l, loaded ? "No app found" : "");
    }
    private List<Row> load() {
        // the Phone app and the alarm clock must always open
        Set<String> skip = new HashSet<>(Arrays.asList(getPackageName(), "com.android.dialer", "com.google.android.dialer", "com.android.emergency", "com.google.android.apps.safetyhub", "com.android.deskclock", "com.google.android.deskclock")); String d = getSystemService(android.telecom.TelecomManager.class).getDefaultDialerPackage(); if (d != null) skip.add(d);
        PackageManager pm = getPackageManager(); Map<String, Long> use = DayTimers.read(App.of(this)); List<Row> n = new ArrayList<>(); long sum = 0;
        for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) if (ri.activityInfo.applicationInfo.uid % 100000 >= android.os.Process.FIRST_APPLICATION_UID && skip.add(ri.activityInfo.packageName)) {   // parts of the system itself are never reported as "in front"
            Row r = new Row(); r.pkg = ri.activityInfo.packageName; r.label = ri.activityInfo.applicationInfo.loadLabel(pm); r.used = use.getOrDefault(r.pkg, 0L); sum += r.used; r.item = Ui.row(r.label, null, () -> choose(r)); r.item.loader = () -> ri.loadIcon(pm); n.add(r); }
        n.sort((a, b) -> { boolean x = limit(a.pkg) > 0, y = limit(b.pkg) > 0; return x != y ? x ? -1 : 1 : a.used != b.used ? Long.compare(b.used, a.used) : a.label.toString().compareToIgnoreCase(b.label.toString()); }); total = sum; return n;
    }
    private void choose(Row r) {
        String[] t = new String[MIN.length]; int now = 0; for (int i = 0; i < t.length; i++) { t[i] = i == 0 ? "No limit" : DayLogic.time(MIN[i] * DayLogic.MIN) + " a day"; if (MIN[i] == limit(r.pkg)) now = i; }
        new AlertDialog.Builder(this).setTitle(r.label).setNegativeButton(android.R.string.cancel, null).setSingleChoiceItems(t, now, (x, i) -> {
            android.content.SharedPreferences.Editor e = App.of(this).prefs.edit(); if (i == 0) e.remove(DayTimers.LIMIT + r.pkg).remove(DayTimers.EXTRA + r.pkg); else e.putInt(DayTimers.LIMIT + r.pkg, MIN[i]); e.commit(); draw(); x.dismiss(); }).show();
    }
}
