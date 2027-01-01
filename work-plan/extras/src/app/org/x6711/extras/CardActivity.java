package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.lang.ref.WeakReference;
import java.text.DateFormat;
import java.util.*;
import java.util.function.Consumer;
/** The pages behind the rows of the "SD card" group in Settings > Storage. Each row is an activity-alias whose keyhint names the page. */
public class CardActivity extends CardUi {
    private static WeakReference<CardActivity> now; private static String note; private static CardVol.Speed speed; private static String speedCard; private static List<String> probe; private static String probeCard;
    private String page = "", base = ""; private Set<String> sel = new LinkedHashSet<>(); private CardBox.Key key; private boolean shown; private int gen; private int months = 3;
    private List<File> old; private List<CardMover.Line> back; private List<CardVault.Item> items; private int foreign; private List<CardVol.A> apps; private Map<String, List<String>> backups;
    static boolean busyHere; private static String doing = "";
    private final Runnable tick = () -> { if (!shown) return; if (CardJob.busy() || busyHere || page.equals("card_wifi")) draw(); else load(); };   // work that is not of this page (a recording that goes to the card by itself) ends without a word to it

    static String page(String op) { switch (op == null ? "" : op) { case "move": return "card_move"; case "backup": case "restore": case "undo": case "keep": return "card_apps"; case "check": return "card_locked"; case "mend": return "card_check"; case "join": case "apps": return "card_join"; default: return "card_check"; } }
    private static final class Keep { Set<String> sel; CardBox.Key key; String page; int months; }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); String a = getIntent().getAction(); if (a != null && a.startsWith("card_")) base = a;
        else try { base = getPackageManager().getActivityInfo(getComponentName(), PackageManager.GET_META_DATA).metaData.getString(Entries.S + "keyhint", ""); } catch (Exception e) { /* handled below */ }
        if (!base.matches("card_(move|apps|locked|wifi|check|join)")) { finish(); return; }
        CardMover.notes = new File(getFilesDir(), "cardparts"); new Thread(CardMover::litter).start(); page = base; Keep k = (Keep) getLastNonConfigurationInstance(); if (k != null) { sel = k.sel; key = k.key; page = k.page; months = k.months; } else if (!CardJob.busy() && !busyHere) note = null;
        if (base.equals("card_locked")) { getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE); registerReceiver(off, new IntentFilter(Intent.ACTION_SCREEN_OFF)); } if (base.equals("card_join")) getWindow().getDecorView().setFilterTouchesWhenObscured(true);
    }
    @Override public Object onRetainNonConfigurationInstance() { Keep k = new Keep(); k.sel = sel; k.key = key; k.page = page; k.months = months; return k; }
    @Override protected void onStart() { super.onStart(); if (page.isEmpty()) return; shown = true; now = new WeakReference<>(this); CardJob.UI.removeCallbacks(late); load(); }
    @Override protected void onStop() { super.onStop(); shown = false; if (key != null) CardJob.UI.postDelayed(late, 5 * 60_000); }
    @Override protected void onDestroy() { super.onDestroy(); gen++; CardJob.UI.removeCallbacks(late); if (base.equals("card_locked")) { unregisterReceiver(off); if (isFinishing()) lock(); } }
    @Override public void onBackPressed() { goBack(); }
    @Override void goBack() { if (page.equals(base)) finish(); else open(base); }
    private void open(String p) { page = p; sel.clear(); note = null; load(); }
    /** The locked folder closes when the screen goes off, when the page is left, or 5 minutes after another app was opened. */
    private final Runnable late = this::lock; private final BroadcastReceiver off = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { lock(); } };
    private void lock() { key = null; items = null; CardFile.lock(); if (shown) draw(); }

    // ---------- work in the background ----------
    interface Work { Runnable run() throws Exception; }
    /** Runs off the main thread, then its result on the page, if the page is still there. */
    private void work(Work w) { final int g = gen; new Thread(() -> { Runnable r; try { r = w.run(); } catch (Exception e) { android.util.Log.e(App.TAG, "card page", e); String m = e.getMessage(); r = () -> { note = "That did not work: " + m; draw(); }; } final Runnable f = r; runOnUiThread(() -> { if (g == gen && !isDestroyed()) f.run(); }); }).start(); }
    /** Something else uses the card, for example a recording that goes there by itself. Then what the owner just confirmed does not start, and the page must say so. */
    private boolean taken() { if (!busyHere && !CardJob.busy()) return false; note = "The SD card was busy with something else, for example a call recording. What you chose was not done. Please try again."; draw(); return true; }
    /** Work that must finish and that shows its progress like a job, even when the page is closed meanwhile. */
    private void longWork(String what, Consumer<Consumer<String>> w, String[] result, Runnable after) {
        if (taken()) return; busyHere = true; doing = what; final Context c = getApplicationContext(); CardService.job(c, true); draw();
        final PowerManager.WakeLock wl = CardJob.awake(c);
        new Thread(() -> { try { w.accept(s -> doing = s); } catch (RuntimeException e) { result[0] = "That did not work: " + e.getMessage(); } CardJob.UI.post(() -> { busyHere = false; CardService.job(c, false); done(c, result[0]); if (after != null) after.run(); if (wl.isHeld()) wl.release(); }); }).start();
    }
    /** Starts one job of the system part. after gets its lines (on a background thread, no page needed) and returns the text for the owner. */
    private void job(String op, List<String> lines, CardBox.Key k, java.util.function.Function<List<String>, String> after) {
        if (taken()) return; final Context c = getApplicationContext(); note = null; sel.clear();
        CardJob.start(c, op, lines, k, l -> { busyHere = true; doing = "Finishing"; final PowerManager.WakeLock wl = CardJob.awake(c); new Thread(() -> { String t; try { t = after.apply(l); } catch (RuntimeException e) { android.util.Log.e(App.TAG, op, e); t = "Finished, but the result could not be shown"; } final String f = t; CardJob.UI.post(() -> { busyHere = false; CardService.job(c, false); done(c, f); if (wl.isHeld()) wl.release(); }); }).start(); }); draw();
    }
    static void done(Context c, String text) { done(c, text, null, ""); }
    /** page and tap: what the notification opens, and its words about that. */
    static void done(Context c, String text, String page, String tap) {
        note = text; CardActivity a = now == null ? null : now.get(); if (a != null && a.shown && !a.isDestroyed()) { a.load(); return; } if (text == null) return;
        NotificationManager n = c.getSystemService(NotificationManager.class); n.createNotificationChannel(new NotificationChannel("carddone", "SD card results", NotificationManager.IMPORTANCE_DEFAULT)); Notification.Builder b = new Notification.Builder(c, "carddone").setSmallIcon(R.drawable.ic).setAutoCancel(true).setContentTitle("SD card").setContentText(text + tap).setStyle(new Notification.BigTextStyle().bigText(text + tap));
        if (page != null) b.setContentIntent(PendingIntent.getActivity(c, 5, new Intent(c, CardActivity.class).setAction(page), PendingIntent.FLAG_IMMUTABLE)); n.notify(67113, b.build());
    }
    /** "ok" and "fail" lines in words. */
    static String sum(Context c, List<String> l, String one, String many) {
        int ok = 0; StringBuilder b = new StringBuilder(); for (String s : l) { String[] p = s.split("\t", -1); if (p[0].equals("ok")) ok++; else if (p.length > 2) b.append("\n").append(p[1].matches("card|-") ? "" : name(c, p[1]) + ": ").append(p[1].matches("card|-") && !p[2].isEmpty() ? p[2].substring(0, 1).toUpperCase(Locale.ROOT) + p[2].substring(1) : p[2]).append('.'); }
        return ((ok == 0 ? "" : ok == 1 ? "1 " + one + "." : ok + " " + many + ".") + b).trim();
    }
    static String bad(Context c, List<String> l) { List<String> f = new ArrayList<>(); for (String s : l) if (!s.startsWith("ok\t")) f.add(s); return cut(sum(c, f, "", "")); }
    static String name(Context c, String pkg) { try { return String.valueOf(c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg, 0))); } catch (PackageManager.NameNotFoundException e) { return pkg.substring(pkg.lastIndexOf('/') + 1); } }
    static String day(long t) { return DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(t)); }
    private File card() { return CardJob.card(this); }

    // ---------- drawing ----------
    private void load() {
        draw(); if (CardJob.busy() || busyHere) return; final File sd = card(); final String p = page;
        switch (p) {
            case "card_move": final long before = System.currentTimeMillis() - months * 30L * 86400_000; if (sd != null) work(() -> { List<File> l = CardMover.find(CardJob.phone(), before); return () -> { old = l; if (page.equals(p)) draw(); }; }); break;
            case "back": if (sd != null) work(() -> { List<CardMover.Line> l = CardMover.movable(CardJob.phone(), sd); return () -> { back = l; draw(); }; }); break;
            case "card_apps": case "restore": work(() -> { List<CardVol.A> l = CardVol.apps(this); Map<String, List<String>> m = sd == null ? new TreeMap<>() : backups(sd); return () -> { apps = l; backups = m; draw(); }; }); break;
            case "card_join": work(() -> { List<CardVol.A> l = CardVol.apps(this); return () -> { apps = l; draw(); }; }); break;
            case "card_locked": askOriginals(); if (key != null && sd != null) { final CardBox.Key k = key; work(() -> { int[] o = {0}; List<CardVault.Item> l = vault(sd).list(k, o); return () -> { items = l; foreign = o[0]; draw(); }; }); } break;
        }
    }
    /** The name people know, next to the backup: after the app is gone the phone knows only its package name. The folder names the app anyway, so this gives nothing away. */
    static void remember(Context c, File sd, String pkg) { String n = name(c, pkg); if (!n.equals(pkg)) try { java.nio.file.Files.write(new File(sd, "X6711/AppBackup/" + pkg + "/name.txt").toPath(), n.getBytes("UTF-8")); } catch (java.io.IOException e) { android.util.Log.w(App.TAG, "name of the app", e); } }
    static String name(Context c, File sd, String pkg) {
        String n = name(c, pkg); File f = new File(sd, "X6711/AppBackup/" + pkg + "/name.txt"); if (sd == null || !n.equals(pkg) || !f.isFile() || f.length() > 400) return n;
        try { String s = new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8").replaceAll("[\\p{Cntrl}\\p{Cf}]", " ").trim(); return s.isEmpty() ? n : s.length() > 60 ? s.substring(0, 60) : s; } catch (java.io.IOException e) { return n; }
    }
    static Map<String, List<String>> backups(File sd) {
        Map<String, List<String>> m = new TreeMap<>(); File[] a = new File(sd, "X6711/AppBackup").listFiles(); if (a != null) for (File p : a) { String[] d = p.list((x, n) -> n.matches("\\d{8}-\\d{6}") && new File(x, n + "/meta.x67").isFile()); if (d != null && d.length > 0) { Arrays.sort(d, Collections.reverseOrder()); m.put(p.getName(), Arrays.asList(d)); } } return m;
    }
    static String when(String d) { try { return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).parse(d)); } catch (java.text.ParseException e) { return d; } }
    private static String title(String p) { switch (p) { case "card_move": return "Move old files"; case "back": return "Bring files back"; case "card_apps": return "Back up apps"; case "restore": return "Restore apps"; case "card_locked": return "Locked folder"; case "card_wifi": return "Open files on a computer"; case "card_join": return "Use the SD card for apps"; default: return "Test the SD card"; } }

    private void draw() {
        CardJob.UI.removeCallbacks(tick); setTitle(title(page)); clear(); button(null, null); boolean busy = CardJob.busy() || busyHere;
        if (busy && !page.equals("card_wifi")) {
            String s = busyHere ? doing : CardJob.progress(this); String t = words(CardJob.op, s); text("You can leave this page. Do not take the card out."); big(t, "Working", null); if (!busyHere && CardJob.canStop()) button("Stop", () -> { CardJob.cancel(this); button("Stop", null); }); show(); CardJob.UI.postDelayed(tick, 700); return; }
        if (note != null) { head("Result"); card(note, null, null); }
        if (card() == null && !(page.equals("card_join") && CardVol.find(this) != null) && !page.equals("card_wifi")) { text(CardVol.find(this) != null ? "The whole SD card is used for apps, so it has no place for files and this page cannot be used. Photos and files are not copied to the card either." : "There is no SD card in the phone, or Android cannot read it. Put a card in and open this page again."); if (page.equals("card_apps")) undoRows(); show(); return; }
        switch (page) { case "card_move": move(); break; case "back": bring(); break; case "card_apps": backupPage(); break; case "restore": restorePage(); break; case "card_locked": locked(); break; case "card_wifi": wifi(); break; case "card_join": join(); break; default: check(); }
        show();
    }
    private String words(String op, String s) { String[] p = s.split(" ", 2); if (p.length == 2 && p[0].matches("\\d+/\\d+")) { String n = p[1].split(" ")[0]; return p[0].replace("/", " of ") + ": " + (op != null && op.matches("backup|restore|undo|keep|apps") ? name(this, n) : p[1]); } return s.isEmpty() ? "Starting" : s; }
    private void toggle(String k) { if (!sel.remove(k)) sel.add(k); draw(); }
    private static String n(int n, String one, String many) { return n + " " + (n == 1 ? one : many); }

    // ---------- 1. old photos and videos ----------
    private void move() {
        text("Each file you choose is copied to the card, read back and compared. Only then the phone's copy is removed. The files stay visible in the gallery, and you can bring them back.");
        final int[] m = {1, 3, 6, 12, 24}; final String[] t = {"1 month", "3 months", "6 months", "1 year", "2 years"}; int i = Arrays.binarySearch(m, months); final int at = i;
        card("Show files older than", t[at], () -> new AlertDialog.Builder(this).setTitle("Show files older than").setSingleChoiceItems(t, at, (d, x) -> { months = m[x]; old = null; sel.clear(); d.dismiss(); load(); }).setNegativeButton("Cancel", null).show()); card("Bring files back", "Files that were moved to this card", () -> open("back"));
        if (old == null) { text("Looking for old files"); return; } head("Biggest first"); if (old.isEmpty()) { text("No photos or videos older than " + t[at] + "."); return; }
        File ph = CardJob.phone(); long all = 0, sum = 0; for (File f : old) all += f.length(); final long total = all; final int count = old.size(); boolean every = sel.size() == count;
        check("Choose all", n(count, "file", "files") + ", " + size(total), every, () -> { if (every) sel.clear(); else for (File f : old) sel.add(CardMover.rel(ph, f)); draw(); });
        for (File f : old) { String r = CardMover.rel(ph, f); boolean on = sel.contains(r); if (on) sum += f.length(); check(f.getName(), size(f.length()) + ", " + day(f.lastModified()), on, () -> toggle(r)); }
        final long s = sum; button(sel.isEmpty() ? "Choose files to move" : "Move " + n(sel.size(), "file", "files") + " (" + size(s) + ")", sel.isEmpty() ? null : () -> ask("Move " + n(sel.size(), "file", "files") + " to the SD card?", "This makes " + size(s) + " free on the phone. After that these files exist only on the card. A card can break or get lost, so keep another copy of what matters most.").setPositiveButton("Move", (d, x) -> { Context c = getApplicationContext(); job("move", new ArrayList<>(sel), null, l -> { long[] z = CardJob.afterMove(c, l); old = null; String bad = bad(c, l); return (z[0] == 0 ? "Nothing was moved." : n((int) z[0], "file", "files") + " moved, " + size(z[1]) + " free again.") + (z[2] == 0 ? "" : " " + n((int) z[2], "file", "files") + " stayed on the phone." + (bad.isEmpty() ? "" : "\n" + bad)); }); }).show());
    }
    static String cut(String s) { String[] l = s.split("\n"); return l.length <= 6 ? s : String.join("\n", Arrays.copyOf(l, 6)) + "\nand " + (l.length - 6) + " more"; }
    private void bring() {
        text("The files are copied back to where they were on the phone and compared. The card keeps its copy."); if (back == null) { text("Looking at the card"); return; } if (back.isEmpty()) { text("Nothing to bring back."); return; }
        boolean every = sel.size() == back.size(); check("Choose all", n(back.size(), "file", "files"), every, () -> { if (every) sel.clear(); else for (CardMover.Line l : back) sel.add(l.target); draw(); }); long sum = 0; for (CardMover.Line l : back) { if (sel.contains(l.target)) sum += l.size; check(l.rel.substring(l.rel.lastIndexOf('/') + 1), size(l.size) + ", " + day(l.time * 1000), sel.contains(l.target), () -> toggle(l.target)); }
        button(sel.isEmpty() ? "Choose files" : "Bring back " + n(sel.size(), "file", "files") + " (" + size(sum) + ")", sel.isEmpty() ? null : () -> { List<CardMover.Line> todo = new ArrayList<>(); for (CardMover.Line l : back) if (sel.contains(l.target)) todo.add(l); sel.clear(); File sd = card(); Context c = getApplicationContext(); String[] r = {null};
            longWork("Starting", say -> { int ok = 0, i = 0; StringBuilder bad = new StringBuilder(); List<String> scan = new ArrayList<>(); for (CardMover.Line l : todo) { say.accept(++i + " of " + todo.size() + ": " + l.rel.substring(l.rel.lastIndexOf('/') + 1)); try { scan.add(CardMover.bringBack(CardJob.phone(), sd, l).getPath()); ok++; } catch (Exception e) { bad.append("\n").append(l.rel).append(": ").append(e.getMessage()); } } if (ok > 0) android.media.MediaScannerConnection.scanFile(c, scan.toArray(new String[0]), null, null); r[0] = n(ok, "file is", "files are") + " back on the phone." + cut(bad.toString()); }, r, null); });
    }

    // ---------- card password ----------
    CardVault vault(File sd) { return new CardVault(sd, new File(getFilesDir(), "cardkey-" + sd.getName().replaceAll("[^A-Za-z0-9-]", "_"))); }
    /** Asks for the password of this card, or lets the owner choose one, then continues. */
    private void password(String why, Consumer<CardBox.Key> then) {
        File sd = card(); if (sd == null) { draw(); return; } CardVault v = vault(sd); final boolean fresh = v.slot() == null; int pw = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD; EditText a = field("Password", pw), b = field("Same password again", pw); TextView e = text(14, on2); e.setText(fresh ? "Choose a password for this card, at least 8 characters. It opens the locked folder and the app backups. Nobody can recover it: without it these files are lost." : v.pending() ? "The last password change was interrupted. Type the old or the new password. The one you type now will count for everything on this card." : why);
        AlertDialog d = new AlertDialog.Builder(this).setTitle(fresh ? "New card password" : "Card password").setView(fresh ? form(e, a, b) : form(e, a)).setNegativeButton("Cancel", null).setPositiveButton("OK", null).create(); d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE); d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE); d.show(); a.requestFocus();
        final Button ok = d.getButton(AlertDialog.BUTTON_POSITIVE); ok.setOnClickListener(x -> {
            char[] p = a.getText().toString().toCharArray(); if (fresh && p.length < 8) { e.setText("Please use at least 8 characters."); return; } if (fresh && !Arrays.equals(p, b.getText().toString().toCharArray())) { e.setText("The two passwords are not the same."); return; } ok.setEnabled(false); e.setText("One moment");
            work(() -> { try { CardBox.Key k = fresh ? v.create(p) : v.open(p, s -> runOnUiThread(() -> e.setText("Finishing the password change: " + s))); guide(v); return () -> { if (!d.isShowing()) return; d.dismiss(); then.accept(k); }; } catch (CardBox.WrongPassword w) { return () -> { ok.setEnabled(true); e.setText("Wrong password. Try again.\n\nForgotten? Then nobody can open the old files any more. To start again with a new password, delete the folder X6711 on the card. This deletes the locked files and the app backups on it for good."); }; } catch (IOException w) { return () -> { ok.setEnabled(true); e.setText("The card could not be used: " + w.getMessage()); }; } finally { Arrays.fill(p, ' '); } }); });
    }

    /** The program for a computer and its how-to, in the card's X6711 folder. Without them everything still works on the phone, so a full card is no reason to stop. */
    private void guide(CardVault v) {
        try { for (Object[] g : new Object[][]{{"open-card-folder.py", R.raw.card_open}, {"HOW TO OPEN ON A COMPUTER.txt", R.raw.card_howto}}) { ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[8192]; int n; try (InputStream i = getResources().openRawResource((Integer) g[1])) { while ((n = i.read(b)) > 0) o.write(b, 0, n); } v.guide((String) g[0], o.toByteArray()); } } catch (IOException e) { android.util.Log.e(App.TAG, "how-to", e); }
    }
    private void changePassword() {
        File sd = card(); if (sd == null) { draw(); return; } CardVault v = vault(sd); int pw = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD; EditText a = field("Current password", pw), b = field("New password", pw), b2 = field("Same new password again", pw); TextView e = text(14, on2); e.setText("For the locked folder and all app backups on this card. At least 8 characters. Nobody can recover it.\n\nIf somebody knows the current password and copied this card before, the change does not keep them out: they can still open that copy, and with it also files you add later.");
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Change the card password").setView(form(e, a, b, b2)).setNegativeButton("Cancel", null).setPositiveButton("Change", null).create(); d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE); d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE); d.show(); a.requestFocus();
        final Button ok = d.getButton(AlertDialog.BUTTON_POSITIVE); ok.setOnClickListener(x -> {
            char[] p = a.getText().toString().toCharArray(), q = b.getText().toString().toCharArray(); if (q.length < 8) { e.setText("Please use at least 8 characters for the new password."); return; } if (!Arrays.equals(q, b2.getText().toString().toCharArray())) { e.setText("The two new passwords are not the same."); return; } if (Arrays.equals(p, q)) { e.setText("The new password is the same as the current one."); return; } ok.setEnabled(false); e.setText("One moment");
            work(() -> { try { CardBox.Key k = v.open(p, s -> runOnUiThread(() -> e.setText("Finishing the last password change: " + s))); return () -> { if (!d.isShowing()) return; d.dismiss(); changeNow(v, k, q); }; } catch (CardBox.WrongPassword w) { return () -> { ok.setEnabled(true); e.setText("The current password is wrong. Try again."); }; } catch (IOException w) { return () -> { ok.setEnabled(true); e.setText("The card could not be used: " + w.getMessage()); }; } finally { Arrays.fill(p, ' '); } }); });
    }
    /** Goes on when the page is left. The folder closes, so the next thing the owner types is the new password. */
    private void changeNow(CardVault v, CardBox.Key old, char[] pw) {
        if (taken()) { Arrays.fill(pw, ' '); return; } String[] r = {null}; key = null; items = null; CardFile.lock(); note = null;
        longWork("Changing the password", say -> { try { v.change(old, pw, s -> say.accept("Changing the password: file " + s)); r[0] = "The card password is changed. From now on the new one opens the locked folder and all app backups on this card." + (v.others == 0 ? "" : " " + n(v.others, "file is", "files are") + " damaged or locked with another password and stayed as before."); }
            catch (Exception x) { android.util.Log.e(App.TAG, "password", x); r[0] = v.pending() ? "The change was interrupted: " + why(x) + ". No file is lost. Type the old or the new password next time. The one you type then will count for everything on this card." : "The password was not changed: " + why(x); } finally { Arrays.fill(pw, ' '); } }, r, null);
    }
    private void passwordRow() { File sd = card(); if (sd == null) return; CardVault v = vault(sd); if (v.pending()) text("The last password change was interrupted. No file is lost. Open the folder with the old or the new password. The one you type will count for everything on this card."); if (v.slot() != null) card("Change the card password", "For the locked folder and the app backups", this::changePassword); }

    // ---------- 2. app backup ----------
    private CardBox.Key fit(CardBox.Key k, String p, String date) { File sd = card(); try { return sd == null ? k : CardVault.fit(k, new File(sd, "X6711/AppBackup/" + p + "/" + date + "/meta.x67")); } catch (java.security.GeneralSecurityException e) { return k; } }
    private SharedPreferences mine() { return getSharedPreferences("card", MODE_PRIVATE); }
    static Set<String> undo(Context c) { return new TreeSet<>(c.getSharedPreferences("card", MODE_PRIVATE).getStringSet("undo", new HashSet<>())); }
    private void undoRows() {
        for (String p : undo(this)) card(name(this, p) + " was restored", "Tap to keep it or to go back to how it was", () -> ask(name(this, p), "Is everything there? Open the app and look. \"Keep\" frees the space of the old data. \"Undo\" brings the old data back.").setPositiveButton("Keep", (d, x) -> decide("keep", p)).setNeutralButton("Undo", (d, x) -> decide("undo", p)).show()); }
    private void backupPage() {
        text("Saves an app with everything in it: chats, accounts, game progress. The backup is locked with your card password. The app is closed for a moment while it is copied. The three newest backups of each app are kept. The second copy of a cloned app is not included.");
        undoRows(); card("Restore", backups == null || backups.isEmpty() ? "No backups on this card yet" : n(backups.size(), "app on this card", "apps on this card"), backups == null || backups.isEmpty() ? null : () -> open("restore")); if (apps == null) { text("Looking for apps"); return; } head("Apps you installed"); if (apps.isEmpty()) { text("No apps yet."); return; }
        for (CardVol.A a : apps) { List<String> b = backups.get(a.pkg); if (a.onCard) { card(a.name, "Is on the SD card. Move it back to the phone to back it up.", null).off = true; continue; } check(a.name, b == null ? "No backup yet" : "Last backup: " + when(b.get(0)), sel.contains(a.pkg), () -> toggle(a.pkg)); }
        button(sel.isEmpty() ? "Choose apps" : "Back up " + n(sel.size(), "app", "apps"), sel.isEmpty() ? null : () -> password("Needed to lock the backup.", k -> { List<String> l = new ArrayList<>(); for (String p : sel) l.add(p + " " + cert(p)); Context c = getApplicationContext(); File sd = card(); job("backup", l, k, r -> { for (String x : l) { String p = x.split(" ")[0]; if (sd != null && r.toString().contains("ok\t" + p + "\t")) remember(c, sd, p); } return sum(c, r, "app is backed up", "apps are backed up"); }); }));
    }
    /** Remembers which apps still have their old data. Also after a restart in the middle, and when the helper says so: without the row the owner could neither undo nor restore again. */
    static void mark(Context c, String p, boolean on) { Set<String> u = undo(c); if (on ? u.add(p) : u.remove(p)) c.getSharedPreferences("card", MODE_PRIVATE).edit().putStringSet("undo", u).commit(); }
    static void markFrom(Context c, List<String> l) { for (String s : l) { String[] p = s.split("\t", -1); if (p.length > 2 && p[0].equals("fail") && (p[2].contains("Keep or Undo") || p[2].contains("half-way"))) mark(c, p[1], true); } }
    private void decide(String op, String p) { Context c = getApplicationContext(); job(op, Collections.singletonList(p), null, r -> { boolean ok = r.toString().contains("ok\t"); if (r.toString().contains("nothing to do")) { mark(c, p, false); return name(c, p) + ": there is no old data, nothing had to be done."; } if (!ok) return sum(c, r, "", ""); if (op.equals("keep")) mark(c, p, false); return op.equals("keep") ? name(c, p) + ": the old data is removed." : name(c, p) + " is as it was before. Tap it here to keep it so, or to switch again."; }); }
    private String cert(String p) { try { return CardBox.hex(java.security.MessageDigest.getInstance("SHA-256").digest(getPackageManager().getPackageInfo(p, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo.getApkContentsSigners()[0].toByteArray())); } catch (Exception e) { return ""; } }
    /** All makers' marks the app on the phone has had, so that a changed key is still recognised. */
    private String certs(String p) { try { SigningInfo i = getPackageManager().getPackageInfo(p, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo; StringBuilder b = new StringBuilder(); for (android.content.pm.Signature s : i.hasMultipleSigners() ? i.getApkContentsSigners() : i.getSigningCertificateHistory()) b.append(b.length() == 0 ? "" : ",").append(CardBox.hex(java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()))); return b.toString(); } catch (Exception e) { return ""; } }
    private void restorePage() {
        text("An app that is no longer on the phone is installed again. An app that is on the phone gets its data from the backup, and what it has now is kept until you decide. Banking apps and some others will ask you to sign in again. If an app says it must come from the Play Store, install it there first and then restore."); if (backups == null) { text("Looking at the card"); return; } head("Backups on this card"); if (backups.isEmpty()) text("None yet.");
        for (Map.Entry<String, List<String>> e : backups.entrySet()) { String p = e.getKey(), called = name(this, card(), p); String[] t = new String[e.getValue().size()]; for (int i = 0; i < t.length; i++) t[i] = when(e.getValue().get(i)); int[] at = {0};
            card(called, t[0], () -> new AlertDialog.Builder(this).setTitle("Which backup?").setSingleChoiceItems(t, 0, (d, i) -> at[0] = i).setNegativeButton("Cancel", null).setPositiveButton("Next", (d, i) -> ask("Restore " + called + "?", "The app goes back to " + t[at[0]] + ". What it has now is kept, and you can undo this.").setPositiveButton("Restore", (d2, i2) -> password("Needed to open the backup.", k -> { Context c = getApplicationContext(); if (taken()) return; String z = certs(p); boolean was = undo(c).contains(p); mark(c, p, true);   /* before the start: the phone may lose power */ job("restore", Collections.singletonList(p + " " + e.getValue().get(at[0]) + (z.isEmpty() ? "" : " " + z)), fit(k, p, e.getValue().get(at[0])), r -> { boolean cut = r.contains("fail\t-\tstopped"); if (!r.toString().contains("ok\t" + p) && !was && !cut) mark(c, p, false); markFrom(c, r); page = "card_apps";   /* cut: the data may have been exchanged already, and "Undo" finds out by itself */ if (cut) return "Stopped. Open " + name(c, p) + " and look. If its data has changed, choose Undo here."; return sum(c, r, "app is restored. Open it and look, then choose Keep or Undo on this page", ""); }); })).show()).show()); }
    }

    // ---------- 3. locked folder ----------
    private void locked() {
        if (key == null) { text("Files in this folder are encrypted on the card, with their names. Nobody can read them without your card password.\n\nThey can also be opened on a computer: the program and a how-to are in the folder X6711 on the card."); passwordRow(); button("Open", () -> password("Opens your locked files.", k -> { key = k; load(); })); return; }
        text("To show a file it is unlocked only in memory, never saved unlocked. The app you open it with could still keep a copy, so choose one you trust. The folder closes when the screen goes off."); card("Add files", "Photos, videos or documents", () -> { Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true).addFlags(KEEP | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION); try { startActivityForResult(i, 1); } catch (ActivityNotFoundException e) { note = "The Files app is missing"; draw(); } }); passwordRow();
        if (items == null) { text("Looking at the card"); return; } head(items.isEmpty() ? "Empty" : n(items.size(), "file", "files")); File sd = card();
        for (CardVault.Item i : items) card(i.name, size(i.size) + ", " + day(i.time), () -> new AlertDialog.Builder(this).setTitle(i.name).setItems(new String[]{"Open", "Copy to the phone (Download)", "Remove from the locked folder"}, (d, x) -> { CardBox.Key k = key; if (k == null) return; Context c = getApplicationContext();
            if (x == 0) { try { startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(CardFile.share(i, k), i.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); } catch (ActivityNotFoundException e) { note = "No app can open this kind of file"; draw(); } }
            else if (x == 1) { String[] r = {null}; longWork(i.name, say -> { try { File f = CardVault.export(k, i, new File(CardJob.phone(), "Download")); android.media.MediaScannerConnection.scanFile(c, new String[]{f.getPath()}, null, null); r[0] = f.getName() + " is in the Download folder now, readable for everyone who has the phone."; } catch (Exception e) { r[0] = "Not copied: " + e.getMessage(); } }, r, null); }
            else ask("Remove " + i.name + "?", "This may be the only copy. It cannot be brought back.").setPositiveButton("Remove", (d2, y) -> { note = i.file.delete() ? "Removed." : "Could not be removed."; load(); }).show(); }).show());
        if (foreign > 0) text(n(foreign, "file is", "files are") + " damaged or locked with another password and not shown.");
    }
    static String why(Exception e) { String m = String.valueOf(e.getMessage()); return m.contains("EFBIG") || m.contains("File too large") ? "this card uses the old FAT32 format, which cannot hold files over 4 GB" : m.contains("ENOSPC") ? "not enough space on the card" : m; }
    @Override protected void onActivityResult(int q, int res, Intent d) {
        if (q != 1 || res != RESULT_OK || d == null) return; if (key == null) { note = "The folder had closed meanwhile. Nothing is locked yet."; draw(); password("The folder had closed meanwhile. Enter the password to lock the files you chose.", k -> { note = null; key = k; load(); onActivityResult(q, res, d); }); return; }   // screen off or 5 minutes in the file list
        List<Uri> u = new ArrayList<>(); if (d.getClipData() != null) for (int i = 0; i < d.getClipData().getItemCount(); i++) u.add(d.getClipData().getItemAt(i).getUri()); else if (d.getData() != null) u.add(d.getData()); File sd = card(); if (u.isEmpty() || sd == null) return;
        CardVault v = vault(sd); CardBox.Key k = key; Context c = getApplicationContext(); ContentResolver cr = c.getContentResolver(); Map<String, String> done = new LinkedHashMap<>(); String[] r = {null}, no = {""}; if (!busyHere && !CardJob.busy()) for (Uri x : u) try { cr.takePersistableUriPermission(x, d.getFlags() & KEEP); } catch (RuntimeException e) { /* only until the page is closed */ }   // otherwise the files can no longer be read or removed once the page is gone
        longWork("Starting", say -> { int n = 0; StringBuilder bad = new StringBuilder(); for (Uri x : u) { String name = "file"; long time = System.currentTimeMillis(), size = -1; try (Cursor o = cr.query(x, null, null, null, null)) { if (o != null && o.moveToFirst()) { int a = o.getColumnIndex(OpenableColumns.DISPLAY_NAME), b = o.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED), z = o.getColumnIndex(OpenableColumns.SIZE); if (a >= 0 && o.getString(a) != null) name = o.getString(a); if (b >= 0 && o.getLong(b) > 0) time = o.getLong(b); if (z >= 0 && !o.isNull(z)) size = o.getLong(z); } } catch (RuntimeException e) { /* no details */ }
                say.accept(++n + " of " + u.size() + ": " + name); if (sd.getUsableSpace() < Math.max(0, size) + (64L << 20)) { bad.append("\n").append(name).append(": not enough space on the card"); continue; }
                long[] seen = meta(c, x); try (InputStream in = cr.openInputStream(x)) { if (in == null) throw new IOException("cannot be read"); String m = cr.getType(x); String[] id = v.add(k, in, name, m == null ? "application/octet-stream" : m, time); done.put(id[1] + " " + id[0], id[1] + " " + id[0] + " " + sd.getName() + " " + seen[0] + " " + seen[1] + " " + x); } catch (Exception e) { bad.append("\n").append(name).append(": ").append(why(e)); } }
            no[0] = cut(bad.toString()); }, r, () -> proven(c, u, done, no[0]));
    }
    // ---- the unlocked originals. Locking often ends while the screen is off, so what may be removed is remembered until the owner has answered, also over a restart.
    // One line for each: sha256 and name of the locked file, card, time and size of the original when it was read, address of the original
    private static final int KEEP = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION; private static final String ASK = "originals"; private static long checked; private static List<String> fresh = new ArrayList<>();   /* what that check proved */ private boolean asked;
    static Set<String> originals(Context c) { return new TreeSet<>(c.getSharedPreferences("card", MODE_PRIVATE).getStringSet(ASK, new HashSet<>())); }
    private static synchronized void originals(Context c, Collection<String> add, Collection<String> gone) { Set<String> s = originals(c); s.addAll(add); s.removeAll(gone); c.getSharedPreferences("card", MODE_PRIVATE).edit().putStringSet(ASK, s).commit(); for (String x : gone) release(c, Uri.parse(x.split(" ", 6)[5])); }
    private static void release(Context c, Uri u) { for (int f : new int[]{Intent.FLAG_GRANT_READ_URI_PERMISSION, Intent.FLAG_GRANT_WRITE_URI_PERMISSION}) try { c.getContentResolver().releasePersistableUriPermission(u, f); } catch (RuntimeException e) { /* was not kept */ } }
    /** Time and size of a chosen file, -1 = not known. */
    private static long[] meta(Context c, Uri u) { long[] m = {-1, -1}; try (Cursor o = c.getContentResolver().query(u, null, null, null, null)) { if (o != null && o.moveToFirst()) { int a = o.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED), b = o.getColumnIndex(OpenableColumns.SIZE); if (a >= 0 && !o.isNull(a)) m[0] = o.getLong(a); if (b >= 0 && !o.isNull(b)) m[1] = o.getLong(b); } } catch (RuntimeException e) { /* not known */ } return m; }
    private static File locked(File sd, String line) { return new File(sd, "X6711/Locked/" + line.split(" ")[1] + ".x67"); }

    /** The helper reads the locked files from the card itself; only the originals of proven files are offered for removal. */
    private static void proven(Context c, List<Uri> all, Map<String, String> done, String bad) {
        if (done.isEmpty()) { for (Uri x : all) release(c, x); done(c, "Nothing was locked." + bad); return; }
        boolean on = CardJob.start(c, "check", new ArrayList<>(done.keySet()), null, l -> { List<String> can = new ArrayList<>(); Set<String> keep = new HashSet<>(); for (Map.Entry<String, String> e : done.entrySet()) if (l.contains("ok\t" + e.getKey().split(" ")[1])) { can.add(e.getValue()); keep.add(e.getValue().split(" ", 6)[5]); }
            for (Uri x : all) if (!keep.contains(x.toString())) release(c, x); originals(c, can, Collections.emptyList()); checked = SystemClock.elapsedRealtime(); fresh = can; CardActivity a = now == null ? null : now.get(); if (a != null) a.asked = false;
            done(c, n(can.size(), "file is", "files are") + " locked and checked on the card." + (can.size() < done.size() ? " " + (done.size() - can.size()) + " could not be checked." : "") + (can.isEmpty() ? "" : can.size() == 1 ? " The unlocked original is still on the phone." : " The unlocked originals are still on the phone.") + bad, can.isEmpty() ? null : "card_locked", can.isEmpty() ? "" : "\nTap here to remove " + (can.size() == 1 ? "it." : "them.")); });   // a page that is open asks now, see load()
        if (!on) { for (Uri x : all) release(c, x); done(c, n(done.size(), "file is", "files are") + " locked, but could not be checked, because the card is busy. The unlocked originals are still on the phone." + bad); }
        CardActivity a = now == null ? null : now.get(); if (a != null && a.shown) a.draw();
    }
    /** Asked when the page of the locked folder is open, once for each time it is opened, until the owner says yes or no. */
    private void askOriginals() {
        File sd = card(); if (sd == null || asked) return; List<String> l = new ArrayList<>(), gone = new ArrayList<>(); for (String s : originals(this)) if (s.split(" ")[2].equals(sd.getName())) (locked(sd, s).isFile() ? l : gone).add(s);
        if (!gone.isEmpty()) originals(this, Collections.emptyList(), gone); if (l.isEmpty()) return; asked = true; Context c = getApplicationContext();   // gone: the locked copy is no longer there, so the original must stay
        ask("Remove the originals?", (l.size() == 1 ? "1 file is" : l.size() + " files are") + " locked on the card. The locked copies were read back from the card and are complete. Without this step the unlocked originals stay where they are. Copies in Google Photos, PhoneBackup or other apps are not touched.").setNegativeButton("Leave them", (d, x) -> originals(c, Collections.emptyList(), l)).setPositiveButton("Remove originals", (d, x) -> {
            if (checked != 0 && SystemClock.elapsedRealtime() - checked < 120_000 && fresh.containsAll(l)) { note = removeOriginals(c, sd, l, true); load(); return; }
            List<String> k = new ArrayList<>(); for (String s : l) k.add(s.split(" ")[0] + " " + s.split(" ")[1]);   // some time has passed, or older files wait for the answer too: the locked copies are read once more before the only other copy goes
            job("check", k, null, r -> { List<String> ok = new ArrayList<>(); for (String s : l) if (r.contains("ok\t" + s.split(" ")[1])) ok.add(s); return (removeOriginals(c, sd, ok, false) + (ok.size() == l.size() ? "" : " " + n(l.size() - ok.size(), "locked copy", "locked copies") + " could not be checked, so the original stays on the phone.")).trim(); }); }).show();
    }
    /** The only place that removes an original. Any doubt = it stays. quick: the card was read just now. */
    private static String removeOriginals(Context c, File sd, List<String> l, boolean quick) {
        int g = 0, other = 0; for (String s : l) { String[] p = s.split(" ", 6); Uri y = Uri.parse(p[5]); try { long[] m = meta(c, y); if (!locked(sd, s).isFile() || m[0] != Long.parseLong(p[3]) || m[1] != Long.parseLong(p[4]) || !quick && (m[0] <= 0 || m[1] < 0)) { other++; continue; } if (DocumentsContract.isDocumentUri(c, y) && DocumentsContract.deleteDocument(c.getContentResolver(), y)) g++; } catch (Exception e) { /* counted below */ } }
        originals(c, Collections.emptyList(), l); int no = l.size() - g - other; if (l.isEmpty()) return "";
        return n(g, "original", "originals") + " removed." + (no > 0 ? " " + n(no, "one", "others") + " cannot be removed from here, please do it in the app they belong to." : "") + (other > 0 ? " " + n(other, "original", "originals") + " may have changed since and " + (other == 1 ? "stays" : "stay") + " on the phone." : "");
    }

    // ---------- 4. files on a computer ----------
    private void wifi() {
        final CardShare s = CardService.share; if (s != null) {
            if (s.connected()) big("Connected", "One computer can open your files now", null); else { text("On a computer in the same Wi-Fi, open this address in the browser and type the code."); big(s.url(), "Address", null); String c = CardService.code; big(c == null ? "-" : c.substring(0, 3) + " " + c.substring(3), "Code, works once", null); }
            card("Make a new code", "Signs out the computer that is connected now", () -> { if (CardService.share != null) CardService.code = CardService.share.newCode(); draw(); }); text("It stops by itself after 10 quiet minutes or when the Wi-Fi changes."); button("Stop sharing", () -> { CardService.share(this, false, false, false); CardJob.UI.postDelayed(tick, 400); }); CardJob.UI.postDelayed(tick, 2000); return; }
        text("The computer needs no program and no cable, only a browser in the same Wi-Fi. It can look at files and copy them. It can never delete or change one."); SharedPreferences p = mine(); boolean ph = p.getBoolean("sharephone", card() == null), w = p.getBoolean("sharewrite", false);
        if (card() != null) card("SD card", "Always shared while this is on", null); check("Phone files too", "Photos, Download and other folders, without app data", ph, () -> { p.edit().putBoolean("sharephone", !ph).apply(); draw(); }); check("Let the computer add files", "A file with the same name is never replaced", w, () -> { p.edit().putBoolean("sharewrite", !w).apply(); draw(); });
        text("Use this only in a Wi-Fi you trust, like at home: the files travel without encryption."); button(card() == null && !ph ? "Choose what to share" : "Start sharing", card() == null && !ph ? null : () -> { CardService.share(this, true, ph, w); CardJob.UI.postDelayed(tick, 700); });
    }

    // ---------- 5. card test ----------
    private void speedNow() { String id = String.valueOf(card()); job("speed", null, null, l -> { CardVol.Speed s = CardVol.speed(l); if (s.write >= 0) { speed = s; speedCard = id; } String bad = bad(this, l); return s.write < 0 ? "The test did not finish. " + bad : null; }); }
    private boolean measured() { return speed != null && String.valueOf(card()).equals(speedCard); }
    static String verdict(int v) { return v == 2 ? "Fast enough for apps" : v == 1 ? "Slow, but usable for small apps" : v == 0 ? "Too slow for apps" : "Not tested yet"; }
    private void speedRows() {
        CardVol.Speed s = speed; big(verdict(CardVol.forApps(s)), "Result", null); card("Writing", "Videos and copies", null).right = s.write + " MB/s"; card("Reading", null, null).right = s.read + " MB/s"; if (s.rio >= 0) card("Small pieces, what apps need most", s.rio + " read and " + s.wio + " written per second", null);
        if (s.cls > 0) card("The maker promises", s.write < s.cls ? "This card is slower than promised. It may be worn out, fake, or the free space may be nearly used up." : null, null).right = "at least " + s.cls + " MB/s" + (s.app > 0 ? ", A" + s.app : ""); if (s.made != null && !s.made.isEmpty()) card("Made", null, null).right = s.made; if (s.errors > 0) card("Errors since the last restart", "Copy your files somewhere else soon", null).right = String.valueOf(s.errors);
    }
    private void check() {
        File sd = card(); text("Both tests leave your files alone."); card("SD card", size(sd.getUsableSpace()) + " free of " + size(sd.getTotalSpace()), null);
        long cut = CardCut.state(this, sd.getName()); if (cut != 0) { head("Finish the last test"); card("Put the old content back", (cut > 0 ? "The last test for fake cards was cut off, for example by a restart, and small test pieces may still be on the card." : "The last test could not put everything back.") + " Do this before you save anything new on it.", this::mend); }
        head("Speed"); if (measured()) speedRows(); card(measured() ? "Test the speed again" : "Test the speed", "About half a minute. Writes a 128 MB test file and removes it.", () -> speedNow());
        head("Real size"); if (probe != null && String.valueOf(sd).equals(probeCard)) for (String l : probe) { String[] w = probeWords(l); if (w != null) big(w[0], w[1], null); }
        card("Find out if the card is fake", "Some cards claim more space than they have and destroy files when they fill up. The card is disconnected for a few minutes.", () -> { if (CardService.share != null) { note = "Stop sharing files with the computer first."; draw(); return; } String id = String.valueOf(card()); ask("Start the test?", "Close apps that use the card. It is disconnected during the test and comes back by itself. Small test pieces are written only to empty places, and what was there is put back. Do not take the card out.").setPositiveButton("Start", (d, x) -> job("probe", null, null, l -> { probe = l; probeCard = id; String b = bad(this, l); return b.isEmpty() ? null : b; })).show(); });
    }
    private void mend() {
        if (CardService.share != null) { note = "Stop sharing files with the computer first."; draw(); return; }
        ask("Put the old content back?", "Close apps that use the card. It is disconnected for a moment and comes back by itself. Only places that still hold a test piece are touched. Do not take the card out.").setPositiveButton("Start", (d, x) -> job("mend", null, null, l -> { for (String s : l) if (s.startsWith("ok\t")) return s.equals("ok\t0") ? "Done. No test pieces were left on the card." : "Done. The old content is back in " + n(Integer.parseInt(s.substring(3)), "place", "places") + "."; return "This did not work. " + bad(this, l); })).show();
    }
    static String[] probeWords(String l) {
        if (!l.startsWith("probe\t")) return null; Map<String, String> m = new HashMap<>(); for (String x : l.substring(6).split(" ")) { int i = x.indexOf('='); if (i > 0) m.put(x.substring(0, i), x.substring(i + 1)); } String r = m.getOrDefault("result", ""); long size = Long.parseLong(m.getOrDefault("size", "0")), bad = Long.parseLong(m.getOrDefault("firstbad", "-1")); String rest = "1".equals(m.get("restored")) ? "" : " Not every test piece could be put back.";
        switch (r) { case "ok": return new String[]{"The card is genuine", size(size) + " tested at " + m.get("tested") + " places." + rest}; case "full": return new String[]{"Too full to test", "Make some space on the card and try again." + rest}; case "fake": return new String[]{"This card is fake or broken", "It claims " + size(size) + " but only about " + size(Math.max(0, bad)) + " work. Copy your files somewhere else and do not use it any more." + rest}; } return new String[]{"No clear result", rest.trim()};
    }

    // ---------- 6. apps on the card ----------
    private void join() {
        CardVol v = CardVol.find(this); if (v != null) { onCardApps(v); return; } File sd = card();
        text("Android can use the card like more space inside the phone, for apps and their data. That part is encrypted and works only in this phone. The rest can stay a normal card for photos and files."); head("1. Is the card fast enough?"); if (measured()) speedRows();
        card(measured() ? "Test again" : "Test the card", "About half a minute, your files are not touched", () -> speedNow()); int f = measured() ? CardVol.forApps(speed) : -1;
        head("2. How to use it"); if (f < 0) text("Test the card first."); if (f == 0) text("This card is too slow. Apps on it would open slowly and hang. Better use a card with an A1 or A2 mark."); if (f == 1) text("Apps on this card will open noticeably slower than on the phone."); long t = sd.getTotalSpace(); int[] pc = {50, 75, 25, 0}; String[] n = {"Half for apps, half for files", "A quarter for apps", "Three quarters for apps", "The whole card for apps"};
        for (int i = 0; i < 4; i++) { int p = pc[i]; String nm = n[i], z = "About " + size(t / 100 * (100 - p)) + " for apps" + (p == 0 ? ". Files on it cannot be read by a computer." : ", " + size(t / 100 * p) + " for photos and files"); card(nm, z, f < 0 ? null : () -> erase1(nm, z, p, f)).off = f < 0; }
        text("Good to know: new apps go by themselves to the place with more free space. The card must stay in the phone. To go back later, move the apps to the phone, then choose the card at the top of the Storage page, and in its menu \"Format as portable\". That erases the card again.");
    }
    private void erase1(String nm, String z, int p, int f) {
        ask("This erases the SD card", nm + ". " + z + ".\n\nEverything on the card is deleted for good: photos, app backups, the locked folder. Copy what you need first." + (p == 0 ? "\n\nNo place for files is left on it: copying new files to the card, app backups, the locked folder and moving photos or recordings to the card then no longer work." : "") + "\n\nIf the phone is reset or broken, the apps part of the card cannot be read by anyone." + (speed != null && speed.test ? "\n\nThis phone runs a TEST version of the system. Every new test version erases the key, and the apps part of the card is lost each time. Better wait for the final version." : "") + (f == 0 ? "\n\nThis card was too slow in the test." : "")).setPositiveButton("Continue", (d, x) -> erase2(p)).show();
    }
    private void erase2(int p) {
        File sd = card(); if (sd == null) { draw(); return; } String id = sd.getName(); long used = sd.getTotalSpace() - sd.getUsableSpace(); EditText e = field("ERASE", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); TextView t = text(14, on2); t.setText(size(used) + " of files on this card will be deleted. Type ERASE to go on.");
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Erase the card now?").setView(form(t, e)).setNegativeButton("Cancel", null).setPositiveButton("Erase", null).create(); d.show(); Button b = d.getButton(AlertDialog.BUTTON_POSITIVE); b.setEnabled(false);
        e.addTextChangedListener(new android.text.TextWatcher() { @Override public void beforeTextChanged(CharSequence s, int a, int c, int n) { } @Override public void onTextChanged(CharSequence s, int a, int c, int n) { } @Override public void afterTextChanged(android.text.Editable s) { b.setEnabled(s.toString().trim().equals("ERASE")); } });
        b.setOnClickListener(x -> { d.dismiss(); File n = card(); if (n == null || !n.getName().equals(id)) { note = "The card was changed. Nothing was erased."; draw(); return; } Context c = getApplicationContext(); if (CardService.share != null) CardService.share(c, false, false, false); job("join", Collections.singletonList(p + " ERASE " + id), null, l -> { String s = l.toString(); return s.contains("ok\t") ? "The card is ready. Choose apps below to move them to the card." : bad(c, l); }); });
    }
    private void onCardApps(CardVol v) {
        text("Moving an app takes its data along. The app is closed meanwhile. Android removes the old copy only when the new one is complete."); card("Space for apps on the card", null, null).right = size(v.path.getUsableSpace()) + " free of " + size(v.path.getTotalSpace()); card("Space on the phone", null, null).right = size(CardJob.phone().getUsableSpace()) + " free";
        if (apps == null) { text("Looking for apps"); return; } boolean toCard = true, any = false; for (CardVol.A a : apps) if (sel.contains(a.pkg)) { any = true; toCard = !a.onCard; }
        for (int part = 0; part < 2; part++) { final boolean oc = part == 0; List<CardVol.A> l = new ArrayList<>(); for (CardVol.A a : apps) if (a.onCard == oc) l.add(a); if (l.isEmpty()) continue; head(oc ? "On the SD card" : "On the phone"); boolean other = any && toCard == oc;
            for (CardVol.A a : l) { String z = size(a.size) + (oc ? "" : a.never ? ". The maker does not allow moving it." : a.asks ? "" : ". Not made for a card: alarms, widgets or messages may come late after a restart."); if (!oc && a.never || other) { card(a.name, z, null).off = true; continue; } check(a.name, z, sel.contains(a.pkg), () -> toggle(a.pkg)); } }
        text("Keep on the phone: messengers, the keyboard, alarm clock and widgets. The size is that of the app without its data."); String to = toCard ? "card" : "phone";
        button(!any ? "Choose apps" : "Move " + n(sel.size(), "app", "apps") + (toCard ? " to the card" : " to the phone"), !any ? null : () -> { List<String> l = new ArrayList<>(); for (String p : sel) l.add(p + " " + to); Context c = getApplicationContext(); job("apps", l, null, r -> { markFrom(c, r); return sum(c, r, "app moved", "apps moved"); }); });
    }
}
