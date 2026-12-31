package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.*;
import android.media.audiopolicy.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.Log;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.*;
/** Records WhatsApp calls (both voices, mixed) while the phone is in internet-call mode. The owner sees a notification; no sound is added to the call. */
class VoipRecorder implements AudioManager.OnModeChangedListener {
    static final String TAG = App.TAG, CH = "voip"; static final int RATE = 16000, FRAME = 320; // 20 ms
    static final String[] APPS = {"com.whatsapp", "com.whatsapp.w4b"};
    final App app; final AudioManager am; final Handler h; boolean enabled; volatile Session cur; private boolean stopped; private int tries;
    VoipRecorder(App a) {
        app = a; am = a.getSystemService(AudioManager.class);
        HandlerThread t = new HandlerThread("voip"); t.start(); h = new Handler(t.getLooper());
        NotificationChannel c = new NotificationChannel(CH, "Call recording", NotificationManager.IMPORTANCE_LOW);
        a.getSystemService(NotificationManager.class).createNotificationChannel(c);
    }
    void setEnabled(boolean e) { h.post(() -> {
        if (e == enabled) return; enabled = e;
        if (e) { am.addOnModeChangedListener(r -> h.post(r), this); onModeChanged(am.getMode()); }
        else { am.removeOnModeChangedListener(this); end(); }
    }); }
    void stopByOwner() { h.post(() -> { stopped = true; end(); }); }
    @Override public void onModeChanged(int mode) {
        h.removeCallbacks(probe);
        if (mode == AudioManager.MODE_RINGTONE) return;   // another call is only ringing: this one goes on
        if (mode == AudioManager.MODE_IN_COMMUNICATION && enabled) { if (cur == null && !stopped) h.post(probe); }
        else { if (mode == AudioManager.MODE_NORMAL) stopped = false; tries = 0; end(); }   // "Stop" counts for the whole call, also after a SIM call in between
    }
    /** The call may belong to another app: start only when WhatsApp itself is playing or recording. */
    final Runnable probe = new Runnable() { @Override public void run() {
        if (!enabled || cur != null || stopped || am.getMode() != AudioManager.MODE_IN_COMMUNICATION) return;
        Set<Integer> uids = uids(); if (uids.isEmpty()) return;
        if (active(uids)) { Session s = new Session(uids); if (s.open()) { cur = s; s.start(); show(true); } else again(); }
        else h.postDelayed(this, 300);
    } };
    /** Handler thread: the recorder could not start, or broke off during the call. */
    void again() { if (++tries < 4) h.postDelayed(probe, 1000); }
    void end() { Session s = cur; cur = null; if (s != null) { s.run = false; show(false); } }
    Set<Integer> uids() {
        Set<Integer> r = new HashSet<>();
        for (String p : APPS) try { r.add(app.getPackageManager().getPackageUid(p, 0)); } catch (Exception e) { /* not installed */ }
        // the ROM's own call simulator, accepted only when signed with the ROM's private key; it is never part of the ROM
        String t = "org.x6711.voiptest"; PackageManager pm = app.getPackageManager();
        if (pm.checkSignatures(app.getPackageName(), t) == PackageManager.SIGNATURE_MATCH) try { r.add(pm.getPackageUid(t, 0)); } catch (Exception e) { /* normal */ }
        return r;
    }
    boolean active(Set<Integer> uids) {
        for (AudioPlaybackConfiguration c : am.getActivePlaybackConfigurations()) if (c.getAudioAttributes().getUsage() == AudioAttributes.USAGE_VOICE_COMMUNICATION && uids.contains(uid(c))) return true;
        for (AudioRecordingConfiguration c : am.getActiveRecordingConfigurations()) if (uids.contains(uid(c))) return true;
        return false;
    }
    static int uid(Object c) { try { return (Integer) c.getClass().getMethod("getClientUid").invoke(c); } catch (Exception e) { Log.e(TAG, "uid", e); return -1; } }
    void show(boolean on) {
        NotificationManager nm = app.getSystemService(NotificationManager.class);
        if (!on) { nm.cancel(1); return; }
        PendingIntent stop = PendingIntent.getBroadcast(app, 0, new Intent(app, StopReceiver.class), PendingIntent.FLAG_IMMUTABLE);
        nm.notify(1, new Notification.Builder(app, CH).setSmallIcon(R.drawable.ic).setContentTitle("Recording WhatsApp call").setContentText("Saved in Recordings/Call recordings")
            .setOngoing(true).setUsesChronometer(true).addAction(new Notification.Action.Builder(null, "Stop", stop).build()).build());
    }
    class Session extends Thread {
        final Set<Integer> uids; volatile boolean run = true; AudioPolicy pol; AudioRecord mic, far; long micFrames, micLoud, farLoud;
        Session(Set<Integer> u) { super("voip-rec"); uids = u; }
        boolean open() {
            try {
                AudioFormat f = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build();
                AudioFormat fo = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
                AudioMixingRule.Builder r = new AudioMixingRule.Builder();
                for (int u : uids) r.addMixRule(AudioMixingRule.RULE_MATCH_UID, u);
                AudioMix mix = new AudioMix.Builder(r.allowPrivilegedPlaybackCapture(true).voiceCommunicationCaptureAllowed(true).build()).setFormat(fo).setRouteFlags(AudioMix.ROUTE_FLAG_LOOP_BACK_RENDER).build();
                pol = new AudioPolicy.Builder(app).addMix(mix).build();
                int e = (Integer) AudioManager.class.getMethod("registerAudioPolicy", AudioPolicy.class).invoke(am, pol);
                if (e != 0) throw new IOException("audio policy " + e);
                far = pol.createAudioRecordSink(mix); if (far == null) throw new IOException("no sink");
                mic = new AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.MIC).setAudioFormat(f).setBufferSizeInBytes(FRAME * 2 * 25).setPrivacySensitive(false).build();
                far.startRecording(); mic.startRecording(); return true;
            } catch (Exception e) { Log.e(TAG, "cannot record this call", e); close(); return false; }
        }
        void close() {
            for (AudioRecord a : new AudioRecord[]{mic, far}) if (a != null) { try { a.stop(); } catch (Exception e) { /* was not started */ } a.release(); }
            if (pol != null) try { AudioManager.class.getMethod("unregisterAudioPolicy", AudioPolicy.class).invoke(am, pol); } catch (Exception e) { Log.e(TAG, "policy", e); }
        }
        @Override public void run() {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
            PowerManager.WakeLock wl = app.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "x6711:voip"); wl.acquire(6 * 3600_000L);
            Uri uri = null; ContentResolver cr = app.getContentResolver(); boolean ok = false;
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, "WhatsApp call " + new java.text.SimpleDateFormat("yyyy-MM-dd HH-mm-ss", Locale.ROOT).format(new Date()) + ".m4a");
                v.put(MediaStore.MediaColumns.MIME_TYPE, "audio/mp4"); v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Recordings/Call recordings"); v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                uri = cr.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
                try (ParcelFileDescriptor fd = cr.openFileDescriptor(uri, "rw")) { ok = record(fd); }
            } catch (Exception e) { Log.e(TAG, "recording failed", e); }
            finally {
                close(); wl.release();
                if (uri != null) try { if (ok) { ContentValues v = new ContentValues(); v.put(MediaStore.MediaColumns.IS_PENDING, 0); cr.update(uri, v, null, null); } else cr.delete(uri, null, null); } catch (RuntimeException e) { Log.e(TAG, "could not publish", e); }
                Log.i(TAG, "call recording " + (ok ? "saved" : "not saved") + ", seconds=" + micFrames / RATE + " micPeak=" + micLoud + " farPeak=" + farLoud);
                h.post(() -> { if (cur == this) { cur = null; show(false); again(); } });
            }
        }
        /** The microphone is the clock. The other side's audio is read without waiting and kept in a small queue. */
        boolean record(ParcelFileDescriptor fd) throws IOException {
            MediaFormat mf = MediaFormat.createAudioFormat("audio/mp4a-latm", RATE, 1); mf.setInteger(MediaFormat.KEY_BIT_RATE, 64000); mf.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            MediaCodec c = MediaCodec.createEncoderByType("audio/mp4a-latm"); c.configure(mf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); c.start();
            MediaMuxer m = new MediaMuxer(fd.getFileDescriptor(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); int track = -1; boolean eos = false; MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            short[] a = new short[FRAME], b = new short[FRAME * 4]; short[] q = new short[RATE]; int qn = 0; boolean closed = false;   // queue: at most 1 s
            try {
                rec: while (true) {
                    if (!eos) {
                        int n = run ? mic.read(a, 0, FRAME) : 0;
                        if (n < 0) { Log.e(TAG, "mic read " + n); n = 0; run = false; }
                        int k; while (run && (k = far.read(b, 0, b.length, AudioRecord.READ_NON_BLOCKING)) > 0) {
                            if (qn + k > q.length) { int drop = qn + k - q.length; System.arraycopy(q, drop, q, 0, qn - drop); qn -= drop; }
                            System.arraycopy(b, 0, q, qn, k); qn += k; }
                        if (qn > RATE / 4) { int drop = qn - RATE / 10; System.arraycopy(q, drop, q, 0, qn - drop); qn -= drop; }   // never lag more than 0.25 s
                        int u = Math.min(n, qn);
                        for (int i = 0; i < n; i++) { int y = i < u ? q[i] : 0; micLoud = Math.max(micLoud, Math.abs(a[i])); farLoud = Math.max(farLoud, Math.abs(y)); a[i] = (short) Math.max(-32768, Math.min(32767, a[i] + y)); }
                        System.arraycopy(q, u, q, 0, qn - u); qn -= u;
                        if (n > 0 || !run) {
                            int ix = c.dequeueInputBuffer(run ? 100_000 : 1_000_000);
                            if (ix >= 0) { ByteBuffer ib = c.getInputBuffer(ix); ib.clear(); ib.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().put(a, 0, n);
                                c.queueInputBuffer(ix, 0, n * 2, micFrames * 1_000_000L / RATE, run ? 0 : MediaCodec.BUFFER_FLAG_END_OF_STREAM); micFrames += n; if (!run) eos = true; }
                            else if (!run) throw new IOException("encoder stuck");
                        }
                    }
                    int ox; while ((ox = c.dequeueOutputBuffer(bi, eos ? 1_000_000 : 0)) != MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (ox == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = m.addTrack(c.getOutputFormat()); m.start(); continue; }
                        if (ox < 0) continue;
                        if (bi.size > 0 && track >= 0 && (bi.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) m.writeSampleData(track, c.getOutputBuffer(ox), bi);
                        c.releaseOutputBuffer(ox, false);
                        if ((bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break rec;
                    }
                    if (eos) throw new IOException("encoder did not finish");
                }
            } catch (IOException | RuntimeException e) { Log.e(TAG, "recording broke off, keeping what there is", e); }
            finally { try { c.stop(); } catch (Exception e) { /* already failed */ } c.release(); try { if (track >= 0) { m.stop(); closed = true; } } catch (RuntimeException e) { Log.e(TAG, "file not closed", e); } finally { m.release(); } }
            return closed && micFrames > RATE;
        }
    }
}
