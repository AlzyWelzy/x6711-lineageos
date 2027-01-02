package org.x6711.extras;
import android.app.*;
import android.app.job.*;
import android.content.*;
import android.net.*;
import android.os.*;
import android.util.Log;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
/** Looks once a day on Wi-Fi whether the project has a newer version, and tells it once. Nothing is downloaded or installed without a tap of the owner (see Ota). */
public class Updates extends JobService {
    /** An older answer says nothing about today; a clock that was wrong neither. */
    static boolean fresh(long at) { long d = System.currentTimeMillis() - at; return at > 0 && d > -3600000 && d < 7 * DAY; }
    static final String AUTO = "up_auto", LIST = "up_list", AT = "up_at", TOLD = "up_told"; static final int ID = 6727, NOTE = 6728; static final long DAY = 86400000L;
    static final String PAGE = "https://github.com/AlzyWelzy/x6711-lineageos";
    /** Some providers block the first address, so there is a second one. */
    static final String[] FROM = {"https://raw.githubusercontent.com/AlzyWelzy/x6711-lineageos/main/updates.json", "https://api.github.com/repos/AlzyWelzy/x6711-lineageos/contents/updates.json?ref=main"};
    enum Result { OK, OFFLINE, FAILED }
    interface Source { String read(Network n, String url) throws IOException; }
    static Source source = Updates::download;
    private static final Handler UI = new Handler(Looper.getMainLooper()); private static boolean busy; static Result last; static Runnable page;   // all on the main thread
    static boolean busy() { return busy; }

    static boolean auto(SharedPreferences p) { return p.getBoolean(AUTO, true); }
    static int mine(Context c) { try { return (int) c.getPackageManager().getPackageInfo(c.getPackageName(), 0).getLongVersionCode(); } catch (android.content.pm.PackageManager.NameNotFoundException e) { return 0; } }
    static void update(Context c) {
        JobScheduler s = c.getSystemService(JobScheduler.class); if (!auto(App.of(c).prefs)) { s.cancel(ID); return; }
        if (s.getPendingJob(ID) == null) s.schedule(new JobInfo.Builder(ID, new ComponentName(c, Updates.class)).setPeriodic(DAY).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setRequiresBatteryNotLow(true).build());
    }
    /** What the last good check found that is newer than this system. */
    static List<UpdateLogic.Build> found(Context c) {
        String s = App.of(c).prefs.getString(LIST, ""); if (s.isEmpty()) return new ArrayList<>();
        try { return UpdateLogic.newer(UpdateLogic.parse(s), mine(c)); } catch (org.json.JSONException e) { return new ArrayList<>(); }
    }
    /** done gets true when a check really ran to its end. net = null: whatever network the phone uses now. */
    static void check(Context x, Network net, boolean tell, Runnable done) {
        if (busy) { if (done != null) done.run(); return; } busy = true; redraw(); final Context c = x.getApplicationContext();
        new Thread(() -> {
            Result r = Result.FAILED; String good = null;
            // by hand the second address goes first: GitHub renews it every minute, the first one only every five minutes
            for (int i = 0; i < FROM.length; i++) { String u = FROM[net == null ? FROM.length - 1 - i : i]; try { String s = source.read(net, u); UpdateLogic.parse(s); good = s; r = Result.OK; break; }
                catch (UnknownHostException | NoRouteToHostException | ConnectException e) { r = online(c) ? Result.FAILED : Result.OFFLINE; }
                catch (IOException | org.json.JSONException | RuntimeException e) { Log.w(Features.TAG, "versions: " + e.getClass().getSimpleName()); r = online(c) ? Result.FAILED : Result.OFFLINE; } }
            final Result end = r; final String s = good; UI.post(() -> { busy = false; last = end; Features.safe("versions", () -> keep(c, s, tell)); redraw(); if (done != null) done.run(); });
        }, "versions").start();
    }
    private static void redraw() { if (page != null) page.run(); }
    private static void keep(Context c, String s, boolean tell) {
        if (s == null) return; SharedPreferences p = App.of(c).prefs; p.edit().putString(LIST, s).putLong(AT, System.currentTimeMillis()).commit(); List<UpdateLogic.Build> l = found(c); NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (l.isEmpty()) { nm.cancel(NOTE); return; } int n = l.get(0).n; if (!tell || p.getInt(TOLD, 0) >= n) return;
        PendingIntent i = PendingIntent.getActivity(c, ID, new Intent(c, UpdatePage.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK), PendingIntent.FLAG_IMMUTABLE);
        nm.notify(NOTE, Features.note(c, "system_update", "System update", NotificationManager.IMPORTANCE_DEFAULT).setContentTitle("System update available").setContentText("Version " + n + " is ready. See what is new.").setContentIntent(i).setAutoCancel(true).build()); p.edit().putInt(TOLD, n).commit();
    }
    private static boolean online(Context c) { ConnectivityManager m = c.getSystemService(ConnectivityManager.class); NetworkCapabilities n = m.getNetworkCapabilities(m.getActiveNetwork()); return n != null && n.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED); }
    static boolean wifi(Context c) { ConnectivityManager m = c.getSystemService(ConnectivityManager.class); return online(c) && !m.isActiveNetworkMetered(); }
    /** Sends nothing about the phone: the normal name of the sender would hold the model and the build. */
    private static String download(Network n, String url) throws IOException {
        URL u = new URL(url); HttpsURLConnection h = (HttpsURLConnection) (n == null ? u.openConnection() : n.openConnection(u));
        try {
            h.setConnectTimeout(10000); h.setReadTimeout(10000); h.setInstanceFollowRedirects(false); h.setUseCaches(false); h.setRequestProperty("User-Agent", "version-check"); h.setRequestProperty("Accept", "application/vnd.github.raw+json");
            if (h.getResponseCode() != 200) throw new IOException("answer " + h.getResponseCode());
            try (InputStream i = h.getInputStream()) { byte[] b = i.readNBytes(UpdateLogic.MAX + 1); if (b.length > UpdateLogic.MAX) throw new IOException("too long"); return new String(b, StandardCharsets.UTF_8); }
        } finally { h.disconnect(); }
    }
    @Override public boolean onStartJob(JobParameters p) { if (!auto(App.of(this).prefs)) return false; check(this, p.getNetwork(), true, () -> jobFinished(p, false)); return true; }
    @Override public boolean onStopJob(JobParameters p) { return false; }
}
