package org.x6711.extras;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.Log;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
/** A picture of the game without our panel. The root helper takes it (key gameshot) and this class puts it into Pictures/Screenshots. */
final class GameUiShot {
    private static FileObserver waiting;
    static void take(GameUiPanel p) {
        final App app = p.app; final Handler h = p.ui.h; if (waiting != null) return; final File dir = new File(app.getFilesDir(), "ctl"), f = new File(dir, "shot.png"); f.delete(); p.blank(true);
        final boolean[] done = {false}; final Runnable end = () -> { if (waiting != null) { waiting.stopWatching(); waiting = null; } if (done[0]) return; done[0] = true; p.blank(false); p.say("The picture did not work"); };
        waiting = new FileObserver(dir, FileObserver.MOVED_TO) { @Override public void onEvent(int e, String n) { if (!"shot.png".equals(n)) return;
            boolean ok = store(app, f); f.delete(); h.post(() -> { if (waiting != null) { waiting.stopWatching(); waiting = null; } h.removeCallbacks(end); if (done[0]) return; done[0] = true; p.blank(false); p.say(ok ? "Picture saved" : "The picture could not be saved"); }); } };
        waiting.startWatching(); h.postDelayed(() -> app.features.askRoot("gameshot"), 250); h.postDelayed(end, 5000); }
    static String stamp() { return new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date()); }
    static Uri create(Context c, boolean video, String name) {
        ContentValues v = new ContentValues(); v.put(MediaStore.MediaColumns.DISPLAY_NAME, name); v.put(MediaStore.MediaColumns.MIME_TYPE, video ? "video/mp4" : "image/png"); v.put(MediaStore.MediaColumns.RELATIVE_PATH, video ? "Movies/Games" : "Pictures/Screenshots"); v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        return c.getContentResolver().insert(video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v); }
    static void publish(Context c, Uri u) { ContentValues v = new ContentValues(); v.put(MediaStore.MediaColumns.IS_PENDING, 0); c.getContentResolver().update(u, v, null, null); }
    private static boolean store(Context c, File f) {
        Uri u = null; try { u = create(c, false, "Game-" + stamp() + ".png"); if (u == null) return false; try (InputStream i = new FileInputStream(f); OutputStream o = c.getContentResolver().openOutputStream(u)) { byte[] b = new byte[65536]; int n; while ((n = i.read(b)) > 0) o.write(b, 0, n); } publish(c, u); return true; }
        catch (IOException | RuntimeException e) { Log.e(GameUi.TAG, "picture", e); if (u != null) c.getContentResolver().delete(u, null, null); return false; } }
}
