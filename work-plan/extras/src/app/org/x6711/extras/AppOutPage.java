package org.x6711.extras;
import android.app.*;
import android.app.admin.DevicePolicyManager;
import android.app.usage.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.os.storage.StorageManager;
import android.widget.*;
import java.util.*;
/** The page behind "Remove apps": every app that can go completely, the unused ones first, and below it the apps that can be fetched from the Play Store (again). */
public class AppOutPage extends Activity {
    private static final class Row { String pkg; CharSequence label; Ui.Item item; long used, app = -1, data = -1; ComponentName admin; String more = ""; boolean kept, twin; String duty; long all() { return app < 0 || data < 0 ? -1 : app + data; } }
    private final List<Row> here = new ArrayList<>(), away = new ArrayList<>(); private final Set<String> sel = new LinkedHashSet<>(); private String typed = ""; private Ui ui; private boolean loaded, asking, keep; private volatile int round; private AlertDialog open;
    private final Handler h = new Handler(Looper.getMainLooper()); private final Runnable again = this::load;
    private final BroadcastReceiver rx = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { h.removeCallbacks(again); h.postDelayed(again, 400); } };   // several at once: read the list once

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); ui = new Ui(this, getString(R.string.out_t)); ui.list("Search apps", s -> { typed = s; draw(); });
        if (b != null) { sel.addAll(b.getStringArrayList("sel")); asking = b.getBoolean("asking"); keep = b.getBoolean("keep"); } draw();
    }
    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putStringArrayList("sel", new ArrayList<>(sel)); b.putBoolean("asking", asking); b.putBoolean("keep", keep); }
    @Override protected void onStart() {
        super.onStart(); AppOut.page = this; IntentFilter f = new IntentFilter(Intent.ACTION_PACKAGE_ADDED); f.addAction(Intent.ACTION_PACKAGE_REMOVED); f.addAction(Intent.ACTION_PACKAGE_CHANGED); f.addDataScheme("package"); registerReceiver(rx, f, RECEIVER_EXPORTED);   // only the system can send these
        news(); load();
    }
    @Override protected void onStop() { super.onStop(); if (AppOut.page == this) AppOut.page = null; unregisterReceiver(rx); h.removeCallbacks(again); round++; }
    @Override protected void onDestroy() { super.onDestroy(); if (open != null) open.dismiss(); }
    /** From AppOut: one more app is done, or all of them. */
    void news() {
        if (AppOut.job == null || AppOut.busy()) { draw(); return; }
        pop(new AlertDialog.Builder(this).setTitle("Done").setMessage(AppOut.job.result).setPositiveButton(android.R.string.ok, null)); load();
    }
    /** One dialog at a time. What it is about is forgotten when the owner closes it, not when the screen turns. */
    private void pop(AlertDialog.Builder b) { if (open != null) open.dismiss(); open = b.setOnDismissListener(d -> { if (d != open) return; open = null; if (isDestroyed()) return; asking = keep = false; if (!AppOut.busy()) AppOut.job = null; }).show(); }

    // ---- reading, never on the main thread
    private void load() {
        final int mine = ++round; Map<String, Row> old = new HashMap<>(); for (Row r : here) old.put(r.pkg, r); for (Row r : away) old.put(r.pkg, r);
        new Thread(() -> Features.safe("apps", () -> {
            List<Row> a = here(), b = away(); for (List<Row> l : Arrays.asList(a, b)) for (Row r : l) { Row o = old.get(r.pkg); if (o != null && o.all() >= 0 && o.kept == r.kept) { r.app = o.app; r.data = o.data; } } give(mine, a, b);
            StorageStatsManager s = getSystemService(StorageStatsManager.class); for (List<Row> l : Arrays.asList(a, b)) for (Row r : l) if (mine != round) return; else if (l == a || r.kept) size(s, r); give(mine, a, b);
        })).start();
    }
    private void give(int mine, List<Row> a, List<Row> b) { runOnUiThread(() -> {
        if (mine != round) return; loaded = true; here.clear(); here.addAll(a); away.clear(); away.addAll(b); Set<String> now = new HashSet<>(); for (Row r : a) if (r.admin == null) now.add(r.pkg); sel.retainAll(now); draw(); if (asking && open == null) ask(); }); }
    private void size(StorageStatsManager s, Row r) {
        try { ApplicationInfo i = getPackageManager().getApplicationInfo(r.pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES); StorageStats x = s.queryStatsForPackage(i.storageUuid == null ? StorageManager.UUID_DEFAULT : i.storageUuid, r.pkg, android.os.Process.myUserHandle()); r.data = x.getDataBytes(); if (!r.kept) r.app = x.getAppBytes(); }
        catch (PackageManager.NameNotFoundException | java.io.IOException | RuntimeException e) { android.util.Log.w(App.TAG, "size of " + r.pkg + ": " + e); }   // the row stays, without a size or with the one from the day it was removed
    }
    /** Apps that work without being opened. Android counts no use for them, and they must not look forgotten. */
    private static final String[][] DUTY = {{"enabled_notification_listeners", "in use: reads your notifications"}, {"enabled_accessibility_services", "in use as an accessibility service"}, {"autofill_service", "in use for your passwords"}, {"credential_service", "in use for your passwords"}, {"always_on_vpn_app", "in use as your VPN"}, {"default_input_method", "in use as your keyboard"}};
    private List<Row> here() {
        PackageManager pm = getPackageManager(); Set<String> seen = new HashSet<>(Collections.singleton(getPackageName())); Map<String, ComponentName> admins = new HashMap<>(); Map<String, Long> use = new HashMap<>(); List<Row> n = new ArrayList<>(); long now = System.currentTimeMillis();
        List<ComponentName> l = getSystemService(DevicePolicyManager.class).getActiveAdmins(); if (l != null) for (ComponentName c : l) admins.put(c.getPackageName(), c);
        for (UsageStats u : getSystemService(UsageStatsManager.class).queryUsageStats(UsageStatsManager.INTERVAL_YEARLY, now - 730L * 24 * DayLogic.HOUR, now)) use.merge(u.getPackageName(), Math.max(u.getLastTimeForegroundServiceUsed(), Math.max(u.getLastTimeUsed(), u.getLastTimeVisible())), Math::max);
        Map<String, String> duty = new HashMap<>(); for (String[] x : DUTY) { String v = android.provider.Settings.Secure.getString(getContentResolver(), x[0]); if (v != null) for (String s : v.split(":")) duty.put(s.split("/", 2)[0], x[1]); }
        LauncherApps la = getSystemService(LauncherApps.class); UserHandle two = null; for (UserHandle u : la.getProfiles()) { LauncherUserInfo x = u.equals(android.os.Process.myUserHandle()) ? null : la.getLauncherUserInfo(u); if (x != null && UserManager.USER_TYPE_PROFILE_CLONE.equals(x.getUserType())) two = u; }   // Android removes the second copy of a cloned app together with the first
        Map<String, ResolveInfo> icons = new HashMap<>(); for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) icons.putIfAbsent(ri.activityInfo.packageName, ri);
        for (ApplicationInfo i : pm.getInstalledApplications(0)) { ResolveInfo ri = icons.get(i.packageName);   // also apps without an icon: nobody finds them otherwise
            if ((i.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0 || !seen.add(i.packageName)) continue;   // updates of built-in apps: only the update would go
            Row r = new Row(); r.pkg = i.packageName; r.label = i.loadLabel(pm); r.duty = duty.get(r.pkg); r.used = r.duty != null ? now : Math.max(0, use.getOrDefault(r.pkg, 0L)); r.admin = admins.get(r.pkg); r.twin = two != null && la.isPackageEnabled(r.pkg, two); r.item = Ui.row(r.label, null, () -> tap(r)); r.item.loader = () -> ri == null ? i.loadIcon(pm) : ri.loadIcon(pm); if (ri == null) r.more = i.enabled ? "\nHas no icon. Another app may need it." : "\nSwitched off."; n.add(r); }
        n.sort((a, b) -> a.used != b.used ? Long.compare(a.used, b.used) : a.label.toString().compareToIgnoreCase(b.label.toString())); return n;
    }
    private List<Row> away() {
        PackageManager pm = getPackageManager(); SharedPreferences p = App.of(this).prefs; Set<String> there = new HashSet<>(), kept = new TreeSet<>(); List<Row> n = new ArrayList<>(); for (ApplicationInfo i : pm.getInstalledApplications(0)) there.add(i.packageName);
        for (ApplicationInfo i : pm.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES)) if ((i.flags & ApplicationInfo.FLAG_INSTALLED) != 0) there.add(i.packageName); else if (!there.contains(i.packageName) && (i.flags & ApplicationInfo.FLAG_SYSTEM) == 0 && !i.isArchived) kept.add(i.packageName);   // Android names a removed app only while its data is kept. Installed, but not in the first list: it lives on the SD card, and the card is out
        for (String k : p.getAll().keySet()) if (k.startsWith(AppOut.KEPT) && there.contains(k.substring(AppOut.KEPT.length())) && !AppOut.busy()) p.edit().remove(k).commit();   // it came back
        for (String s : kept) { Row r = new Row(); r.pkg = s; r.kept = true; String[] v = p.getString(AppOut.KEPT + s, "-1\t" + s).split("\t", 2); AppOut.K k = AppOut.ALL.get(s); r.label = k != null ? k.name : v[1]; r.app = 0; r.data = Long.parseLong(v[0]); r.item = Ui.row(r.label, null, () -> kept(r)); n.add(r); }
        List<Row> m = new ArrayList<>(); for (Map.Entry<String, AppOut.K> e : AppOut.ALL.entrySet()) if (e.getValue().mb > 0 && !there.contains(e.getKey()) && !kept.contains(e.getKey())) { Row r = new Row(); r.pkg = e.getKey(); r.label = e.getValue().name; r.item = Ui.row(r.label, "About " + e.getValue().mb + " MB", () -> get(r.pkg)); m.add(r); }
        Comparator<Row> name = (a, b) -> a.label.toString().compareToIgnoreCase(b.label.toString()); n.sort(name); m.sort(name); n.addAll(m);
        for (Row r : n) r.item.loader = () -> { Drawable i = getDrawable(R.drawable.ui_get).mutate(); i.setTint(Ui.soft(this)); return new LayerDrawable(new Drawable[]{ui.box(Ui.raised(this), 20), new InsetDrawable(i, ui.px(9))}); }; return n;
    }

    // ---- showing
    private static String plain(Row r) { return r.all() < 0 ? "" : CardShare.size(r.all()); }
    private boolean found(Row r) { return r.label.toString().toLowerCase().contains(typed); }
    private void draw() {
        List<Ui.Item> l = new ArrayList<>(); AppOut.Job j = AppOut.job; boolean busy = AppOut.busy(); long now = System.currentTimeMillis();
        if (typed.isEmpty() && loaded) l.add(Ui.note("Tick what you do not need. Apps you never used come first, then those you have not used for the longest time. Parts of the system itself are not in this list."));
        for (Row r : here) if (found(r)) { AppOut.K k = AppOut.ALL.get(r.pkg); String s = plain(r), u = r.duty != null ? r.duty : AppOut.ago(r.used, now, TimeZone.getDefault()); r.item.tick = r.admin != null ? null : sel.contains(r.pkg);
            r.item.summary = (s.isEmpty() ? u.substring(0, 1).toUpperCase(Locale.ROOT) + u.substring(1) : s + ", " + u) + (r.admin != null ? "\nA device admin app. Switch that off before you remove it." : k != null ? "\n" + k.off : "") + r.more; l.add(r.item); }
        boolean head = false; for (Row r : away) if (found(r)) { if (!head) { l.add(Ui.header("Get back or add")); if (typed.isEmpty()) l.add(Ui.note("Tap an app to get it from the Play Store.")); head = true; } if (r.kept) r.item.summary = "Removed. Your data is still kept" + (r.data < 0 ? "" : ", " + plain(r)); l.add(r.item); }
        ui.show(l, loaded ? "No app found" : "");
        ui.foot(busy ? (j.verb.equals("forget") ? "Deleting" : "Removing " + Math.min(j.said.size() + 1, j.apps.size()) + " of " + j.apps.size()) : sel.isEmpty() ? null : "Remove " + AppOut.apps(sel.size()), busy ? null : this::ask);
    }
    private void tap(Row r) {
        if (AppOut.busy()) return;
        if (r.admin != null) { pop(new AlertDialog.Builder(this).setTitle(r.label).setMessage("This app is a device admin app, for example to lock the phone from far away. Android removes it only after you switch that off.").setNegativeButton(android.R.string.cancel, null).setPositiveButton("Open", (d, w) -> go(new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, r.admin), "This page could not be opened."))); return; }
        if (!sel.remove(r.pkg)) sel.add(r.pkg); draw();
    }
    private List<Row> chosen() { List<Row> l = new ArrayList<>(); for (Row r : here) if (sel.contains(r.pkg)) l.add(r); return l; }
    /** What stops working, what is deleted and how much space it makes. */
    private static String tell(List<Row> l, boolean keep) {
        StringBuilder b = new StringBuilder(), more = new StringBuilder(); long sum = 0; boolean sure = true;
        for (Row r : l) { AppOut.K k = AppOut.ALL.get(r.pkg); sure &= r.app >= 0; sum += Math.max(0, keep ? r.app : r.all()); if (k == null) more.append(more.length() == 0 ? "" : ", ").append(r.label); else b.append(r.label).append(": ").append(k.off).append(keep || k.lost == null ? "" : " " + k.lost).append("\n\n"); }
        for (Row r : l) if (r.duty != null) b.append(r.label).append(": ").append(r.duty).append(".\n\n"); for (Row r : l) if (r.twin) b.append("The second copy of ").append(r.label).append(" goes too").append(keep ? "" : ", with everything in it").append(".\n\n"); if (more.length() > 0) b.append(b.length() == 0 ? "" : "Also: ").append(more).append("\n\n"); if (!keep) b.append("What is stored only inside ").append(l.size() == 1 ? "this app" : "these apps").append(" is deleted.\n\n");
        return b + (sum == 0 ? "" : (sure ? "Makes about " : "Makes more than ") + CardShare.size(sum) + " free."); }
    private void ask() {
        List<Row> l = chosen(); if (l.isEmpty() || AppOut.busy()) { asking = false; return; } asking = true;
        LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL); v.setPadding(ui.px(24), ui.px(12), ui.px(24), 0); TextView t = ui.label(tell(l, keep), 14, "variable-body-medium", Ui.soft(this)); CheckBox c = new CheckBox(this); c.setText("Keep my data"); c.setChecked(keep);
        c.setOnCheckedChangeListener((x, on) -> { keep = on; t.setText(tell(l, on)); }); v.addView(t); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = ui.px(12); v.addView(c, p); TextView e = ui.label("Takes some space. Everything is there again when the app comes back." + backup(), 14, "variable-body-medium", Ui.soft(this)); e.setPadding(ui.px(32), 0, 0, 0); v.addView(e);
        ScrollView s = new ScrollView(this); s.addView(v);
        pop(new AlertDialog.Builder(this).setTitle(l.size() == 1 ? "Remove " + l.get(0).label + "?" : "Remove " + AppOut.apps(l.size()) + "?").setView(s).setNegativeButton(android.R.string.cancel, null).setPositiveButton("Remove", (d, w) -> {
            List<AppOut.One> o = new ArrayList<>(); for (Row r : chosen()) o.add(new AppOut.One(r.pkg, r.label, keep ? r.app : r.all(), r.data)); String verb = keep ? "keep" : "remove"; Runnable go = () -> { AppOut.start(App.of(this), verb, o); sel.clear(); draw(); };
            if (Collections.disjoint(sel, AppWatch.locked(App.of(this).prefs)) || !getSystemService(KeyguardManager.class).isDeviceSecure()) go.run(); else LockActivity.prompt(this, "Remove locked apps", go, x -> {}); }));   // whoever may not open an app may not delete it here either
    }
    /** After an install Android empties the app and puts the last backup from the account into it, also when its data was kept. */
    private String backup() { ContentResolver c = getContentResolver(); return android.provider.Settings.Secure.getInt(c, "backup_enabled", 0) == 1 && android.provider.Settings.Secure.getInt(c, "backup_auto_restore", 1) == 1 ? " But Google backup is on: Android may put the last backup in its place, which can be older." : ""; }
    private void kept(Row r) {
        if (AppOut.busy()) return; String n = r.label.toString();
        pop(new AlertDialog.Builder(this).setTitle(n).setMessage("The app is removed, but its data is still on the phone" + (r.data < 0 ? "" : " (" + plain(r) + ")") + ". Everything is there again when you get the app back." + backup()).setPositiveButton("Get", (d, w) -> get(r.pkg)).setNeutralButton(android.R.string.cancel, null).setNegativeButton("Delete the data", (d, w) ->
            pop(new AlertDialog.Builder(this).setTitle("Delete the data of " + n + "?").setMessage("It cannot be brought back.").setNegativeButton(android.R.string.cancel, null).setPositiveButton("Delete", (x, y) -> AppOut.start(App.of(this), "forget", Collections.singletonList(new AppOut.One(r.pkg, n, r.data, 0)))))));
    }
    private void get(String pkg) { go(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg)).setPackage("com.android.vending"), "The Play Store is switched off or missing. Switch it on in Settings, Apps, and try again."); }
    private void go(Intent i, String no) { try { startActivity(i); } catch (ActivityNotFoundException | SecurityException e) { pop(new AlertDialog.Builder(this).setMessage(no).setPositiveButton(android.R.string.ok, null)); } }
}
