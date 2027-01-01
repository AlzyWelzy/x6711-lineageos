package org.x6711.extras;
import android.app.*;
import android.content.Intent;
import android.media.*;
import android.os.*;
import android.util.Log;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.Date;
/** One running recording, for SIM and WhatsApp calls: sound -> AAC -> a file in the app's own folder -> Store makes it a normal file. */
abstract class Session extends Thread {
    static final String TAG = App.TAG; static final int RATE = 16000, FRAME = 320; // 20 ms
    final App app; final String what; final Handler h; final Runnable done; final Date start = new Date(); String ext = ".m4a";
    volatile boolean run = true; volatile String title; long frames; int peak, farPeak;
    /** done runs on h when the recording has ended, also when it broke off by itself. */
    Session(App a, String what, String title, Handler h, Runnable done) { super("call-rec"); app = a; this.what = what; this.title = title; this.h = h; this.done = done; }
    /** Opens the sound. False: not possible now; everything is closed again. */
    abstract boolean open();
    /** Fills a with the next sound and waits for it. Returns the number of samples; negative when the sound is gone. */
    abstract int read(short[] a);
    abstract void close();
    /** Called from the recorder's own thread. Must also wake up a read() that is waiting. */
    void finish() { run = false; }
    @Override public void run() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
        PowerManager.WakeLock wl = app.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "x6711:callrec"); wl.acquire(6 * 3600_000L);
        File part = Store.part(app, SimCalls.file(title, start, ext));
        try {
            try { record(part); } catch (Exception e) { Log.e(TAG, "recording broke off, keeping what there is", e); }
            finally { close(); h.post(done); }
            boolean ok = frames > RATE && Store.finish(part, SimCalls.file(title, start, ext)); if (!ok) part.delete();   // shorter than one second: nothing was said
            Log.i(TAG, "call recording " + (ok ? "done" : "dropped") + " " + ext + ", seconds=" + frames / RATE + " peak=" + peak + " farPeak=" + farPeak);
            if (ok && peak == 0) tell(app, "The last call recording has no sound");
            else if (ok && this instanceof VoipRecorder.Both && farPeak == 0 && frames > 20L * RATE) tell(app, "The last WhatsApp recording has only your voice");
            if (ok && !Store.pass(app)) publish(app);
        } catch (RuntimeException e) { Log.e(TAG, "recording not finished", e); }
        finally { wl.release(); }
    }
    void record(File f) throws IOException {
        MediaFormat mf = MediaFormat.createAudioFormat("audio/mp4a-latm", RATE, 1); mf.setInteger(MediaFormat.KEY_BIT_RATE, 64000); mf.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        MediaCodec c = MediaCodec.createEncoderByType("audio/mp4a-latm"); boolean eos = false; MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo(); short[] a = new short[FRAME]; byte[] b = new byte[8192];
        try (FileOutputStream o = new FileOutputStream(f)) {
            c.configure(mf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); c.start();
            while (true) {
                if (!eos) {
                    int n = run ? read(a) : 0;
                    if (n < 0) { Log.e(TAG, "sound ended: " + n); n = 0; run = false; }
                    if (n == 0 && run) SystemClock.sleep(10);
                    for (int i = 0; i < n; i++) peak = Math.max(peak, Math.abs(a[i]));
                    if (n > 0 || !run) {
                        boolean last = !run; int ix = c.dequeueInputBuffer(last ? 1_000_000 : 100_000);
                        if (ix >= 0) { ByteBuffer ib = c.getInputBuffer(ix); ib.clear(); ib.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().put(a, 0, n);
                            c.queueInputBuffer(ix, 0, n * 2, frames * 1_000_000L / RATE, last ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0); frames += n; eos = last; }
                        else if (last) throw new IOException("encoder stuck");
                    }
                }
                int ox; while ((ox = c.dequeueOutputBuffer(bi, eos ? 1_000_000 : 0)) != MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (ox < 0) continue;
                    if (bi.size > 0 && (bi.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) { Adts.head(b, bi.size); ByteBuffer ob = c.getOutputBuffer(ox); ob.position(bi.offset); ob.get(b, Adts.HEAD, bi.size); o.write(b, 0, Adts.HEAD + bi.size); }
                    c.releaseOutputBuffer(ox, false);
                    if ((bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return;
                }
                if (eos) throw new IOException("encoder did not finish");
            }
        } finally { try { c.stop(); } catch (RuntimeException e) { /* already failed */ } c.release(); }
    }
    private static final java.util.concurrent.atomic.AtomicBoolean trying = new java.util.concurrent.atomic.AtomicBoolean();
    /** Tries for two minutes to save the finished recordings that still wait in the app's own folder, then tells the owner. Also called when the charger is connected. Before the first unlock Store waits for it. */
    static void publish(App a) {
        if (!trying.compareAndSet(false, true)) return;
        new Thread(() -> { try {
            for (int i = 0; i < 8; i++) { if (Store.pass(a) || !a.getSystemService(UserManager.class).isUserUnlocked()) return; SystemClock.sleep(15_000); }
            int n = waiting(a); if (n > 0) tell(a, "Phone storage full? " + (n == 1 ? "1 call recording is" : n + " call recordings are") + " waiting");
        } catch (RuntimeException e) { Log.e(TAG, "publish", e); } finally { trying.set(false); } }, "call-publish").start();
    }
    private static int waiting(App a) { String[] l = Store.part(a, "x").getParentFile().list((d, n) -> !n.endsWith(".part")); return l == null ? 0 : l.length; }
    /** A failure must not stay unnoticed until the recording is needed. */
    static void tell(App a, String s) { a.getSystemService(NotificationManager.class).notify(2, new Notification.Builder(a, VoipRecorder.CH).setSmallIcon(R.drawable.ic).setContentTitle(s).setAutoCancel(true).setTimeoutAfter(24 * 3600_000L).build()); }
    /** The owner's own notification while a recording runs. Nothing is sent to the other person. */
    void show(boolean on) {
        NotificationManager nm = app.getSystemService(NotificationManager.class); if (!on) { nm.cancel(1); return; }
        PendingIntent stop = PendingIntent.getBroadcast(app, 0, new Intent(app, StopReceiver.class), PendingIntent.FLAG_IMMUTABLE);
        nm.notify(1, new Notification.Builder(app, VoipRecorder.CH).setSmallIcon(R.drawable.ic).setContentTitle("Recording " + what).setContentText("Saved in Recordings/Call recordings")
            .setOngoing(true).setUsesChronometer(true).addAction(new Notification.Action.Builder(null, "Stop", stop).build()).build());
    }
}
