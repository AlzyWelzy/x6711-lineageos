package org.x6711.extras;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.os.storage.*;
import android.util.Log;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
/** Hands one job to the root helper (rom/x6711-card.sh) and reports its result lines. Runs in the ":card" process, which exists only while it is needed. */
final class CardJob {
    interface Done { void done(List<String> lines); }
    static final Handler UI = new Handler(Looper.getMainLooper()); private static FileObserver fo; private static long id; private static String on;   /* name of the card */ static String op;   /* what runs now */ private static Done cb; private static PowerManager.WakeLock wl;
    /** Keeps the phone awake until it is released: "you can leave this page" must be true with the screen off. */
    static PowerManager.WakeLock awake(Context c) { PowerManager.WakeLock w = c.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "x6711:card"); w.acquire(6 * 3600_000L); return w; }
    static File ctl(Context c) { File d = new File(c.createDeviceProtectedStorageContext().getFilesDir(), "ctl"); d.mkdirs(); return d; }
    static File phone() { return Environment.getExternalStorageDirectory(); }
    /** The first normal (not joined) SD card, or null. */
    static File card(Context c) {
        for (StorageVolume v : c.getSystemService(StorageManager.class).getStorageVolumes()) if (v.isRemovable() && !usbStick(c, v.getUuid()) && !v.isPrimary() && !v.isEmulated() && Environment.MEDIA_MOUNTED.equals(v.getState()) && v.getUuid() != null && v.getDirectory() != null) return v.getDirectory(); return null; }
    /** A USB stick is removable too, but these pages say "SD card" and the helper refuses anything else. */
    private static boolean usbStick(Context c, String uuid) {
        try { for (Object v : (List<?>) StorageManager.class.getMethod("getVolumes").invoke(c.getSystemService(StorageManager.class))) if (uuid != null && uuid.equals(v.getClass().getMethod("getFsUuid").invoke(v))) return !String.valueOf(v.getClass().getMethod("getId").invoke(v)).startsWith("public:179,"); } catch (ReflectiveOperationException | RuntimeException e) { Log.e(App.TAG, "volumes", e); } return false; }
    /** The owner moved the phone's own files to a joined card: they are then not where the helper looks, and a backup would silently miss them. */
    private static boolean filesElsewhere(Context c) { for (StorageVolume v : c.getSystemService(StorageManager.class).getStorageVolumes()) if (v.isPrimary() && v.getUuid() != null) return true; return false; }
    static boolean busy() { return cb != null; }

    /** Main thread only. lines and key may be null. Returns false when another job is running. */
    static boolean start(Context x, String what, List<String> lines, CardBox.Key k, Done d) {
        final Context c = x.getApplicationContext(); File card = card(c); if (cb != null) return false; if (what.matches("backup|restore|move") && filesElsewhere(c)) { d.done(Collections.singletonList("fail\t-\tthe phone's files are on the SD card now, so this does not work")); return true; }
        if (card == null && !what.matches("apps|undo|keep")) { d.done(Collections.singletonList("fail\tcard\tNo SD card found")); return true; }
        File ctl = ctl(c); id = Math.max(System.currentTimeMillis(), id + 1); cb = d; op = what; on = card == null ? null : card.getName(); new File(ctl, "cardresult").delete(); new File(ctl, "cardprogress").delete();
        fo = new FileObserver(ctl, FileObserver.MOVED_TO) { @Override public void onEvent(int e, String n) { if ("cardresult".equals(n)) UI.post(() -> read(c)); } }; fo.startWatching();
        wl = awake(c);
        try { CardService.job(c, true); if (cuts()) CardCut.begin(c, on, id); put(ctl, "cardlist", lines == null ? "" : String.join("\n", lines) + (lines.isEmpty() ? "" : "\n")); if (k != null) put(ctl, "cardkey", k.hex()); put(ctl, "cardjob", "id=" + id + "\nop=" + what + "\ncard=" + (card == null ? "none" : card.getName()) + "\n"); }
        catch (Exception e) { Log.e(App.TAG, "card job", e); finish(c, Collections.singletonList("fail\t-\tcould not start")); return true; }
        UI.postDelayed(() -> { if (cb == d && new File(ctl, "cardjob").exists()) { new File(ctl, "cardjob").delete(); new File(ctl, "cardkey").delete(); finish(c, Collections.singletonList("fail\t-\tthe system part does not answer, restart the phone")); } }, 20_000);
        return true;
    }
    private static boolean cuts() { return "probe".equals(op) || "mend".equals(op); }
    /** Safe at any moment (see canStop): a copy that was not finished is dropped, a restore is completed or taken back by the helper's next start. */
    /** The helper refuses it for the jobs that must not be cut off. */
    static boolean canStop() { return op != null && !op.matches("probe|mend|join|apps|keep"); }
    static void cancel(Context c) { if (!canStop()) return; try { put(ctl(c), "cardstop", ""); } catch (IOException e) { Log.e(App.TAG, "stop", e); } final Done d = cb; UI.postDelayed(() -> { if (cb == d) finish(c.getApplicationContext(), Collections.singletonList("fail\t-\tstopped")); }, 1500); }
    private static void put(File d, String n, String s) throws IOException { File t = new File(d, n + ".tmp"); try (FileOutputStream o = new FileOutputStream(t)) { o.write(s.getBytes(StandardCharsets.UTF_8)); } if (!t.renameTo(new File(d, n))) throw new IOException(n); }
    static String progress(Context c) { try { return new String(Files.readAllBytes(new File(ctl(c), "cardprogress").toPath()), StandardCharsets.UTF_8).trim(); } catch (IOException e) { return ""; } }
    private static void read(Context c) {
        try { List<String> l = new ArrayList<>(Files.readAllLines(new File(ctl(c), "cardresult").toPath(), StandardCharsets.UTF_8)); if (l.isEmpty() || !l.get(0).equals("id=" + id)) return; l.remove(0); finish(c, l); } catch (IOException e) { Log.e(App.TAG, "result", e); }
    }
    private static void finish(Context c, List<String> l) { Done d = cb; if (d == null) return; if (cuts()) CardCut.end(c, on, l); if ("join".equals(op) && l.toString().contains("ok\t")) CardCut.forget(c, on); cb = null; op = null; for (String n : new String[]{"cardkey", "cardkey.tmp"}) new File(ctl(c), n).delete();   /* normally the helper took it already */ fo.stopWatching(); PowerManager.WakeLock w = wl;
        try { d.done(l); } finally { if (w.isHeld()) w.release(); CardService.job(c, false); } }   // done first: what it goes on with (removing the phone's files takes minutes) has its own protection by then

    /** After "move": removes the proven files from the phone, tells the gallery, returns { files, bytes, not moved }. Not on the main thread. */
    static long[] afterMove(Context c, List<String> res) {
        long[] n = new long[3]; File ph = phone(), sd = card(c); List<String> scan = new ArrayList<>();
        for (String s : res) { CardMover.Line l = CardMover.result(s); if (l != null && sd != null && CardMover.removeFromPhone(ph, sd, l)) { n[0]++; n[1] += l.size; scan.add(new File(sd, l.target).getPath()); } else n[2]++; }
        if (!scan.isEmpty()) android.media.MediaScannerConnection.scanFile(c, scan.toArray(new String[0]), null, null); return n;
    }
}
