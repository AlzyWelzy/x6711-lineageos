package org.x6711.extras;
import android.content.*;
import android.content.pm.*;
import android.os.*;
import android.util.Log;
import java.io.*;
import java.util.*;
/** Removes the apps ticked on AppOutPage, one after another. The root helper does it: without a question for each app Android takes this only from root, the system itself or the app that installed them. */
final class AppOut {
    static final String KEPT = "saved_kept_", WALLET = "com.google.android.apps.walletnfcrel", SECOND = "com.google.android.apps.wallet.GooglePayActivity", SCRIBE = "com.google.audio.hearing.visualization.accessibility.scribe";   // KEPT + app = size of the data, tab, name: Android forgets both when an app left only its data
    /** What the owner should know about an app. off = what stops working, lost = what is deleted unless the data is kept, mb = its usual size; 0 = only a hint, never offered under "Get back or add". */
    static final class K { final String name, off, lost; final int mb; K(String n, int m, String o, String l) { name = n; mb = m; off = o; lost = l; } }
    static final Map<String, K> ALL = new LinkedHashMap<>();
    private static void k(String p, String name, int mb, String off, String lost) { ALL.put(p, new K(name, mb, off, lost)); }
    static {
        String g = "com.google.android.", d = g + "apps.docs", out = "Changes that were not uploaded yet are lost.";
        k(g + "gm", "Gmail", 184, "No mail app is left, and mail addresses you tap open nothing useful.", "Mail accounts from other providers must be added again.");
        k(g + "youtube", "YouTube", 162, "YouTube links open in your browser.", "Downloaded videos are deleted.");
        k(g + "apps.maps", "Maps", 115, "No navigation. Places you tap open in the browser or not at all.", "Downloaded maps are deleted.");
        k(d, "Drive", 86, "Google Drive is gone when you choose files in other apps. PDF files still open.", out);
        k(d + ".editors.docs", "Docs", 74, "Documents stay in Google Drive, but editing them on the phone stops.", out);
        k(d + ".editors.sheets", "Sheets", 73, "Tables stay in Google Drive, but editing them on the phone stops.", out);
        k(d + ".editors.slides", "Slides", 89, "Presentations stay in Google Drive, but editing them on the phone stops.", out);
        k(g + "keep", "Keep", 36, "Notes stay in your Google account. Their reminders and home screen notes stop.", "Notes that were not synced yet are lost.");
        k(g + "apps.tasks", "Tasks", 17, "Tasks stay in your Google account. Reminders from this app stop.", "Tasks that were not synced yet are lost.");
        k(g + "apps.tachyon", "Meet", 77, "No Google video calls, also not from Phone and Contacts.", null);
        k(g + "apps.nbu.paisa.user", "Google Pay", 84, "No payments with Google Pay.", "It must be set up again afterwards.");
        k(WALLET, "Wallet", 50, "No cards, tickets or passes on the phone.", "Cards must be added again afterwards.");
        k(g + "apps.authenticator2", "Authenticator", 8, "Warning: without its codes you may not get into your accounts any more.", "Codes that are not synced to your Google account are lost for ever.");
        k(g + "apps.adm", "Find Hub", 23, "You cannot look for your other devices from here. Finding this phone should still work.", null);
        k(g + "apps.recorder", "Recorder", 94, "Recording with this app stops. Call recording goes on. The Play Store may not offer this app again for this phone.", "Recordings that are not backed up are deleted. Call recordings stay.");
        k(g + "apps.translate", "Translate", 57, "\"Translate\" is gone from the menu for selected text.", "Downloaded languages are deleted.");
        k("com.google.ar.lens", "Lens", 7, "Searching with the camera from this icon stops.", null);
        k(g + "apps.bard", "Gemini", 6, "The Gemini icon is gone from this phone.", null);
        k(g + "apps.books", "Play Books", 29, "Your books stay in your Google account.", "Downloaded books are deleted.");
        k("com.niksoftware.snapseed", "Snapseed", 178, "No editing of photos with Snapseed. Finished pictures stay.", "Your own saved looks are deleted.");
        k(g + "apps.fitness", "Google Fit", 26, "Steps and sports are no longer counted.", "What is not in your Google account is deleted.");
        k("com.google.audio.hearing.visualization.accessibility.scribe", "Live Transcribe", 30, "Speech around you is no longer shown as text, and sound alerts stop.", "Saved texts are deleted.");
        k("com.google.chromeremotedesktop", "Remote Desktop", 2, "You cannot control your computer from the phone.", null);
        k(g + "play.games", "Play Games", 20, "Your games still open. Your player profile and the small built-in games are gone.", null);
        k("com.whatsapp", "WhatsApp", 0, "No WhatsApp messages and calls.", "Chats, photos and videos that are not backed up are deleted.");
    }

    // ---- words
    static String ago(long t, long now, TimeZone z) {
        if (t <= 0) return "never used"; long d = (DayLogic.midnight(now, z, 0) - DayLogic.midnight(t, z, 0) + 12 * DayLogic.HOUR) / (24 * DayLogic.HOUR);   // half a day more: a day can have 23 or 25 hours
        return "last used " + (d <= 0 ? "today" : d == 1 ? "yesterday" : d < 14 ? d + " days ago" : d < 60 ? d / 7 + " weeks ago" : d < 365 ? d / 30 + " months ago" : "over a year ago"); }
    static String apps(int n) { return n + (n == 1 ? " app" : " apps"); }
    private static String why(String s) {
        if (s == null || s.isEmpty()) return "the phone did not answer. Try again"; if (s.contains("DEVICE_POLICY_MANAGER")) return "it is a device admin app. Switch that off first";
        return s.contains("PINNED") ? "it is pinned to the screen" : s.contains("RESTRICTED") || s.contains("BLOCKED") ? "removing it is not allowed on this phone" : "Android refused"; }

    // ---- the work
    static final class One { final String pkg, name; final long bytes, data; One(String p, CharSequence n, long b, long d) { pkg = p; name = String.valueOf(n); bytes = b; data = d; } }
    /** verb: remove, keep (the data stays) or forget (data of an app that is already gone). said: the helper's answers. */
    static final class Job { final long id = System.currentTimeMillis(); final String verb; final List<One> apps; final Map<String, String> said = new HashMap<>(); String result; Job(String v, List<One> l) { verb = v; apps = l; } }
    static Job job; static AppOutPage page;   // job: running, or its result was not shown yet. page: the one on the screen
    private static final Handler UI = new Handler(Looper.getMainLooper()); private static Runnable late = () -> {};
    static boolean busy() { return job != null && job.result == null; }
    private static File ctl(App a, String n) { File d = new File(a.getFilesDir(), "ctl"); d.mkdirs(); return new File(d, n); }
    static void start(App a, String verb, List<One> l) {
        if (busy() || l.isEmpty()) return; Job j = job = new Job(verb, l); StringBuilder b = new StringBuilder("id=" + j.id + "\n"); SharedPreferences.Editor e = a.prefs.edit();
        for (One o : l) { b.append(verb).append(' ').append(o.pkg).append('\n'); if (verb.equals("keep")) e.putString(KEPT + o.pkg, o.data + "\t" + o.name); } e.commit();
        File t = ctl(a, "appjob.tmp"); ctl(a, "appdone").delete();
        try (FileOutputStream o = new FileOutputStream(t)) { o.write(b.toString().getBytes()); } catch (IOException x) { Log.e(App.TAG, "app job", x); end(a); return; }
        if (!t.renameTo(ctl(a, "appjob"))) { end(a); return; } wait(a); show();
    }
    /** The helper gives up on one app after 90 seconds, so a longer silence means that it is not there. */
    private static void wait(App a) { UI.removeCallbacks(late); late = () -> end(a); UI.postDelayed(late, 120_000); }
    /** The helper has written the answer for one more app. */
    static void arrived(App a) {
        if (!busy()) return; boolean end = false;
        try (BufferedReader r = new BufferedReader(new FileReader(ctl(a, "appdone")))) { if (!("id=" + job.id).equals(r.readLine())) return; for (String s; (s = r.readLine()) != null; ) { String[] p = s.split("\t", 2); if (p.length == 2) job.said.put(p[0], p[1]); else end |= s.equals("end"); } }
        catch (IOException e) { Log.e(App.TAG, "app job", e); return; }
        if (end) end(a); else { wait(a); show(); }
    }
    private static void show() { if (page != null) page.news(); }
    static boolean installed(Context c, String p) { try { c.getPackageManager().getApplicationInfo(p, 0); return true; } catch (PackageManager.NameNotFoundException e) { return false; } }
    /** What counts is whether the app is still there, not what was said about it. */
    private static void end(App a) {
        UI.removeCallbacks(late); ctl(a, "appjob").delete(); int n = 0; long free = 0; StringBuilder bad = new StringBuilder(); SharedPreferences.Editor e = a.prefs.edit(); Job j = job;   // a request that nobody took must not be done later by surprise
        for (One o : j.apps) { String s = j.said.get(o.pkg); boolean ok = j.verb.equals("forget") ? "Success".equals(s) : !installed(a, o.pkg); if (ok) { n++; free += Math.max(0, o.bytes); } else bad.append("\n\n").append(o.name).append(": ").append(why("Success".equals(s) ? "?" : s)).append('.'); if (ok == j.verb.equals("forget")) e.remove(KEPT + o.pkg); }
        e.commit(); String f = free < 1 << 20 ? "" : " About " + CardShare.size(free) + " are free again.";
        j.result = (n == 0 ? "Nothing was removed." : j.verb.equals("forget") ? "The data is deleted." + f : apps(n) + " removed." + f + (j.verb.equals("keep") ? " The data is kept." : "")) + bad; show();
    }

    // ---- Wallet
    /** Wallet brings a second icon, "Google Pay", which opens the same page. Off after every install or update, as long as the normal icon is there. Live Transcribe comes with its icon switched off: on after every install, not after an update, so that the owner can hide it. The system wakes this listener for these two only. */
    static void wallet(App a) {
        IntentFilter i = new IntentFilter(Intent.ACTION_PACKAGE_ADDED); i.addDataScheme("package"); for (String s : new String[]{WALLET, SCRIBE}) i.addDataSchemeSpecificPart(s, PatternMatcher.PATTERN_LITERAL);
        a.registerReceiver(new BroadcastReceiver() { @Override public void onReceive(Context c, Intent x) { Features.safe("icons", () -> { if (!SCRIBE.equals(x.getData().getSchemeSpecificPart())) oneIcon(a); else if (!x.getBooleanExtra(Intent.EXTRA_REPLACING, false)) a.getPackageManager().setComponentEnabledSetting(new ComponentName(SCRIBE, SCRIBE + ".LauncherActivity"), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP); }); } }, i, Context.RECEIVER_EXPORTED); oneIcon(a);   // only the system can send this
    }
    static void oneIcon(Context c) {
        PackageManager pm = c.getPackageManager(); boolean normal = false, second = false;
        for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(WALLET), PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE)) if (SECOND.equals(r.activityInfo.name)) second = true; else normal = true;   // switched off ones are not in this list
        if (normal && second) pm.setComponentEnabledSetting(new ComponentName(WALLET, SECOND), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
    }
}
