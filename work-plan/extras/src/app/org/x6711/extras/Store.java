package org.x6711.extras;
import android.content.*;
import android.database.Cursor;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.Log;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
/** Recordings are first written to the app's own folder, which exists before the first unlock and survives a crash. Here they become normal files in Recordings/Call recordings.
 *  A recording leaves the own folder only after the system has confirmed that the normal file is visible. */
final class Store {
    private static final String TAG = App.TAG, PART = ".part"; private static final int SMALL = 4096; private static boolean first = true;
    private static File dir(App a) { File d = new File(a.getFilesDir(), "callrec"); d.mkdirs(); return d; }
    static File part(App a, String name) { File f = new File(dir(a), name + PART); for (int i = 2; f.exists(); i++) f = new File(dir(a), i + " " + name + PART); return f; }
    static boolean finish(File part, String name) { File f = new File(part.getParentFile(), name); for (int i = 2; f.exists(); i++) f = new File(part.getParentFile(), i + " " + name); return part.renameTo(f); }
    /** At app start, before anything can be recorded: every open file is left from a crash or an empty battery. */
    static void start(App a) {
        File[] l = dir(a).listFiles(); if (l == null) return;
        for (File f : l) if (f.getName().endsWith(PART)) { if (f.length() < SMALL) f.delete(); else finish(f, f.getName().substring(0, f.getName().length() - PART.length())); }
        if (a.getSystemService(UserManager.class).isUserUnlocked()) publishLater(a);
        else a.registerReceiver(new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { c.unregisterReceiver(this); publishLater(a); } }, new IntentFilter(Intent.ACTION_USER_UNLOCKED));
    }
    /** The storage can need a moment after the first unlock. What still fails is tried again after the next call and at the next start. */
    static void publishLater(App a) { new Thread(() -> { for (int i = 0; i < 8 && !pass(a); i++) SystemClock.sleep(15_000); }, "call-publish").start(); }
    /** Publishes every finished recording. True when none is left. */
    static synchronized boolean pass(App a) {
        if (!a.getSystemService(UserManager.class).isUserUnlocked()) return false;
        try {
            if (first) { hidden(a); first = false; }
            boolean all = true; File[] l = dir(a).listFiles(); if (l != null) for (File f : l) if (!f.getName().endsWith(PART)) all &= publish(a, f);
            return all;
        } catch (RuntimeException e) { Log.e(TAG, "publish", e); return false; }
    }
    private static boolean publish(App a, File f) {
        ContentResolver cr = a.getContentResolver(); String n = f.getName(); boolean aac = n.endsWith(".m4a");
        for (int i = 1; i <= 3; i++) {
            Uri u = null; boolean raw = aac && i == 3;   // the .m4a could not be made twice: save the sound as it is, every player reads it
            try {
                ContentValues v = new ContentValues(); v.put(MediaStore.MediaColumns.DISPLAY_NAME, raw ? n.substring(0, n.length() - 4) + ".aac" : n); v.put(MediaStore.MediaColumns.MIME_TYPE, raw ? "audio/aac" : aac ? "audio/mp4" : "audio/amr");
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Recordings/Call recordings"); v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                u = cr.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v); if (u == null) throw new IOException("no file");
                try (ParcelFileDescriptor p = cr.openFileDescriptor(u, "rw")) { if (aac && !raw) m4a(f, p.getFileDescriptor()); else try (FileInputStream in = new FileInputStream(f); FileOutputStream o = new FileOutputStream(p.getFileDescriptor())) { android.os.FileUtils.copy(in, o); } }
                if (!visible(cr, u)) throw new IOException("publishing changed nothing");
                Log.i(TAG, "call recording published, try " + i + (f.delete() ? "" : ", own copy not deleted")); return true;
            } catch (IOException | RuntimeException e) {
                Log.e(TAG, "call recording not published, try " + i, e);
                if (u != null) try { cr.delete(u, null, null); } catch (RuntimeException x) { Log.e(TAG, "delete", x); }
                SystemClock.sleep(300);
            }
        }
        return false;
    }
    /** Without this step the file stays hidden and the system deletes it after a week. */
    private static boolean visible(ContentResolver cr, Uri u) { ContentValues v = new ContentValues(); v.put(MediaStore.MediaColumns.IS_PENDING, 0); return cr.update(u, v, null, null) == 1; }
    private static void m4a(File f, FileDescriptor fd) throws IOException {
        MediaFormat mf = MediaFormat.createAudioFormat("audio/mp4a-latm", Session.RATE, 1); mf.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); mf.setByteBuffer("csd-0", ByteBuffer.wrap(Adts.config()));
        MediaMuxer m = new MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        try (InputStream in = new BufferedInputStream(new FileInputStream(f), 65536)) {
            int t = m.addTrack(mf), n; m.start(); byte[] b = new byte[8192]; long k = 0; MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            while ((n = Adts.read(in, b)) > 0) { bi.set(0, n, k++ * Adts.SAMPLES * 1_000_000L / Session.RATE, MediaCodec.BUFFER_FLAG_KEY_FRAME); m.writeSampleData(t, ByteBuffer.wrap(b, 0, n), bi); }
            if (k == 0) throw new IOException("no sound in the file"); m.stop();
        } finally { m.release(); }
    }
    /** Files of this app that an earlier run left hidden: a half-made copy is deleted (the own copy still exists), anything else is made visible. */
    private static void hidden(App a) {
        Bundle q = new Bundle(); q.putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_ONLY); q.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "owner_package_name=?"); q.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, new String[]{a.getPackageName()});
        Uri all = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY); ContentResolver cr = a.getContentResolver(); Map<Long, String> l = new HashMap<>();
        try (Cursor c = cr.query(all, new String[]{"_id", "_display_name"}, q, null)) { while (c != null && c.moveToNext()) l.put(c.getLong(0), c.getString(1)); }
        for (Map.Entry<Long, String> e : l.entrySet()) { Uri u = ContentUris.withAppendedId(all, e.getKey()); if (new File(dir(a), String.valueOf(e.getValue())).exists()) cr.delete(u, null, null); else Log.i(TAG, "earlier recording made visible: " + visible(cr, u)); }
    }
}
