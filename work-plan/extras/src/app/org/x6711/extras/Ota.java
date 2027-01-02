package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import android.util.Log;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
/** Loads an update file and hands it to the root helper, which checks its signature and writes it beside the running system (OtaRoot). Everything here runs on the main thread, except the download. */
final class Ota {
    enum Step { IDLE, LOADING, INSTALLING, READY, FAILED }
    interface Source { InputStream open(Network n, String url, long from) throws IOException; }
    static Source source = Ota::open; static Step step = Step.IDLE; static int percent, target; static String text = ""; static Runnable page;
    static final int NOTE = 6729; private static final Handler UI = new Handler(Looper.getMainLooper()); private static volatile boolean stop; private static long seen;
    static String url(int from, int to) { return Updates.PAGE + "/releases/download/v" + to + "/" + from + "-" + to + ".xup"; }
    private static File ctl(Context c) { return new File(c.getFilesDir(), "ctl"); }
    static File file(Context c) { return new File(ctl(c), "update.xup"); }
    private static void now(Step s, int p, String t) { step = s; percent = p; text = t; if (page != null) page.run(); }

    /** null = it can start, otherwise what is in the way. */
    static String wait(Context c, long bytes) {
        Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)); if (b != null && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) == 0 && b.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) < 30) return "Charge the battery to 30% or plug in the charger first";
        return c.getFilesDir().getUsableSpace() < bytes + 200000000L ? "Not enough free storage" : null; }
    static void load(Context x, int from, int to, long bytes) {
        if (step == Step.LOADING || step == Step.INSTALLING || step == Step.READY) return; final App c = App.of(x); stop = false; target = to; now(Step.LOADING, 0, ""); mark(c, to);
        new Thread(() -> { String bad = null; File f = file(c); try { Files.deleteIfExists(f.toPath()); Files.createDirectories(f.getParentFile().toPath()); get(url(from, to), f, bytes); } catch (IOException | RuntimeException e) { Log.w(Features.TAG, "update file: " + e.getClass().getSimpleName()); bad = stop ? "Stopped" : "The download did not work. Try again later."; f.delete(); }
            final String b = bad; UI.post(() -> { if (b != null) { now(Step.FAILED, 0, b); return; } new File(ctl(c), "update.state").delete(); seen = SystemClock.elapsedRealtime(); now(Step.INSTALLING, 0, "Starting"); c.features.askRoot("ota"); UI.postDelayed(() -> look(c), 1000); }); }, "update-file").start(); }
    static int boot(Context c) { return android.provider.Settings.Global.getInt(c.getContentResolver(), android.provider.Settings.Global.BOOT_COUNT, 0); }
    /** Still the same start of the phone as when the update was asked for? 0 = Android does not say. */
    private static boolean same(Context c) { int b = boot(c); return b != 0 && App.of(c).prefs.getInt("up_boot", -1) == b; }
    /** What is expected after the next start. */
    static void mark(App c, int to) { c.prefs.edit().putInt("up_target", to).putInt("up_boot", boot(c)).commit(); }
    static void cancel() { stop = true; }
    /** A broken connection goes on where it stopped. Exactly the promised number of bytes is taken, no more. */
    private static void get(String url, File f, long bytes) throws IOException {
        long at = 0; int tries = 0; byte[] b = new byte[1 << 16]; long told = 0;
        try (FileOutputStream o = new FileOutputStream(f)) {
            while (at < bytes) { long before = at;
                try (InputStream i = source.open(null, url, at)) { int n; while (at < bytes && (n = i.read(b, 0, (int) Math.min(b.length, bytes - at))) > 0) { if (stop) throw new IOException("stopped"); o.write(b, 0, n); at += n; long t = SystemClock.elapsedRealtime(); if (t - told > 400) { told = t; int p = (int) (at * 100 / bytes); UI.post(() -> { if (step == Step.LOADING) now(Step.LOADING, p, ""); }); } } }
                catch (IOException e) { if (stop || e instanceof FileNotFoundException) throw e; }
                if (at > before) tries = 0; else if (++tries > 5) throw new IOException("no progress"); if (at < bytes) SystemClock.sleep(tries * 1000L); }
            o.getFD().sync(); } }
    private static InputStream open(Network n, String url, long from) throws IOException {
        for (int k = 0; k < 4; k++) {
            URL u = new URL(url); if (!u.getProtocol().equals("https") || !(u.getHost().equals("github.com") || u.getHost().endsWith(".githubusercontent.com"))) throw new IOException("other address"); HttpsURLConnection h = (HttpsURLConnection) u.openConnection();
            h.setConnectTimeout(15000); h.setReadTimeout(20000); h.setInstanceFollowRedirects(false); h.setUseCaches(false); h.setRequestProperty("User-Agent", "version-check"); h.setRequestProperty("Accept-Encoding", "identity"); if (from > 0) h.setRequestProperty("Range", "bytes=" + from + "-");
            int r = h.getResponseCode(); if (r == (from > 0 ? 206 : 200)) return new FilterInputStream(h.getInputStream()) { @Override public void close() throws IOException { h.disconnect(); } };
            String to = h.getHeaderField("Location"); h.disconnect(); if (r / 100 == 3 && to != null) { url = new URL(u, to).toString(); continue; } if (r == 404) throw new FileNotFoundException(); throw new IOException("answer " + r); }
        throw new IOException("too many turns"); }

    /** What the root helper says, once a second while it works. */
    private static void look(App c) {
        if (step != Step.INSTALLING) return; String[] l = read(new File(ctl(c), "update.state")).split("\n"); long t = SystemClock.elapsedRealtime();
        if (l.length >= 3) { int p; try { p = Math.max(0, Math.min(100, Integer.parseInt(l[1].trim()))); } catch (NumberFormatException e) { p = 0; } if (p != percent || !l[2].equals(text)) seen = t;
            if (l[0].equals("ready")) { file(c).delete(); now(Step.READY, 100, l[2]); note(c, "Version " + target + " is ready", "Restart the phone to finish the update"); return; } if (l[0].equals("failed")) { file(c).delete(); now(Step.FAILED, 0, l[2]); note(c, "The update was not installed", l[2]); return; }
            now(Step.INSTALLING, p, l[2]); }
        if (t - seen > 300000) { now(Step.FAILED, 0, "The update stopped. Nothing was changed."); return; } UI.postDelayed(() -> look(c), 1000); }
    static String read(File f) { try { return f.length() > 4096 ? "" : new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); } catch (IOException e) { return ""; } }
    private static void note(Context c, String title, String s) {
        PendingIntent i = PendingIntent.getActivity(c, NOTE, new Intent(c, UpdatePage.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK), PendingIntent.FLAG_IMMUTABLE);
        c.getSystemService(NotificationManager.class).notify(NOTE, Features.note(c, "system_update", "System update", NotificationManager.IMPORTANCE_DEFAULT).setContentTitle(title).setContentText(s).setContentIntent(i).setAutoCancel(true).build()); }
    /** After a start: says once how an update ended. The helper writes its answer a moment after the start. */
    static void started(App c) {
        if (step == Step.IDLE && same(c)) { String s = read(new File(ctl(c), "update.state")); target = c.prefs.getInt("up_target", 0);   // only this app was started again, not the phone: the helper may still be at work, or done
            if (target > Updates.mine(c) && s.startsWith("ready\n")) { now(Step.READY, 100, ""); return; } if (target > Updates.mine(c) && s.startsWith("busy\n")) { seen = SystemClock.elapsedRealtime(); now(Step.INSTALLING, 0, "Starting"); look(c); return; } }
        file(c).delete(); if (c.prefs.getInt("up_target", 0) > 0) UI.postDelayed(() -> Features.safe("update result", () -> told(c)), 30000); }
    static void told(App c) {
        String r = last(c, "result"); int t = c.prefs.getInt("up_target", 0), mine = Updates.mine(c); if (r.isEmpty() || t == 0 || same(c)) return; c.prefs.edit().remove("up_target").commit();
        if (r.equals("ok") && mine >= t) note(c, "Version " + mine + " is installed", "Your apps and data are as before"); else if (r.equals("failed")) note(c, "Version " + t + " did not start", "The phone went back to version " + mine + " by itself. Nothing is lost."); else if (r.equals("back")) note(c, "Version " + mine + " is back", "Your apps and data are as before"); }
    /** back = the version the phone can return to, "" = none. */
    static String last(Context c, String k) { for (String l : read(new File(ctl(c), "update.last")).split("\n")) if (l.startsWith(k + "=")) return l.substring(k.length() + 1).trim(); return ""; }
    /** A restart would end a call, also one in an app. */
    static boolean inCall(Context c) { if (c.getSystemService(android.media.AudioManager.class).getMode() == android.media.AudioManager.MODE_NORMAL) return false; android.widget.Toast.makeText(c, "Finish the call first", android.widget.Toast.LENGTH_LONG).show(); return true; }
    static void restart(Context c) { if (inCall(c)) return; c.getSystemService(PowerManager.class).reboot(null); }
}
