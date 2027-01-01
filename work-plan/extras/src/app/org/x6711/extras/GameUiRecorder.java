package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.graphics.Rect;
import android.hardware.display.*;
import android.media.*;
import android.media.projection.*;
import android.net.Uri;
import android.os.*;
import android.util.Log;
import android.view.*;
import java.nio.ByteBuffer;
import java.util.*;
/**
 * Records the game with its own sound (never the microphone). mode "record": straight into a file. mode "replay": keeps only the last half minute
 * in memory and writes it when asked. Runs only between start and stop; ends by itself with the game, when the phone gets hot or the storage is full.
 */
public class GameUiRecorder extends Service {
    static final String CH = "game_video"; private static final int N = 7105; private static final long KEEP_US = 31_000_000; private static final int KEEP_BYTES = 48 << 20;
    private static GameUiRecorder now;
    static boolean running(String mode) { return now != null && mode.equals(now.mode); }
    static void ask(Context c, String mode) { stop(c); c.startActivity(new Intent(c, GameUiAsk.class).putExtra("mode", mode).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION)); }
    static void begin(Context c, int code, Intent data, String mode) { c.startForegroundService(new Intent(c, GameUiRecorder.class).putExtra("code", code).putExtra("data", data).putExtra("mode", mode)); }
    static void stop(Context c) { if (now != null) now.end(null); }
    static void save(Context c) { if (now != null) now.saveRing(); }

    private static final class Sample { boolean video; byte[] data; long pts; int flags; }
    private String mode = ""; private MediaProjection mp; private VirtualDisplay vd; private MediaCodec video, audio; private AudioRecord mic; private HandlerThread work; private Handler wh, main; private volatile boolean stopping, soundOff;
    private final Object lock = new Object(); private final ArrayDeque<Sample> ring = new ArrayDeque<>(); private int bytes, count; private MediaFormat vf, af; private MediaMuxer mux; private int vt = -1, at = -1; private long base = -1; private Uri file; private ParcelFileDescriptor pfd; private boolean wrote;

    @Override public IBinder onBind(Intent i) { return null; }
    @Override public int onStartCommand(Intent i, int f, int id) {
        String a = i == null ? null : i.getAction(); if ("stop".equals(a)) { end(null); if (now == null) stopSelf(); return START_NOT_STICKY; } if ("save".equals(a)) { saveRing(); return START_NOT_STICKY; }
        Intent data = i == null ? null : i.getParcelableExtra("data", Intent.class); mode = i == null ? "" : String.valueOf(i.getStringExtra("mode")); main = new Handler(getMainLooper());
        try {
            startForeground(N, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION); if (data == null || now != null || stopping) { if (stopping && GameUi.it != null) GameUi.it.message("Still saving the last video. Try again."); if (now == null) stopSelf(); return START_NOT_STICKY; }
            now = this; begin(getSystemService(MediaProjectionManager.class).getMediaProjection(i.getIntExtra("code", 0), data));
        } catch (Exception e) { Log.e(GameUi.TAG, "video", e); end("The video could not be started"); }
        return START_NOT_STICKY; }
    private Notification note() {
        boolean r = mode.equals("replay"); Notification.Builder b = Features.note(this, CH, "Game video", NotificationManager.IMPORTANCE_LOW).setSmallIcon(R.drawable.gameui_rec).setContentTitle(r ? "The last 30 seconds are kept" : "Recording the game").setOngoing(true).setUsesChronometer(!r);
        if (r) b.addAction(act("save", "Save now")); return b.addAction(act("stop", "Stop")).build(); }
    private Notification.Action act(String a, String t) { return new Notification.Action.Builder(null, t, PendingIntent.getService(this, a.hashCode(), new Intent(this, GameUiRecorder.class).setAction(a), PendingIntent.FLAG_IMMUTABLE)).build(); }

    private void begin(MediaProjection p) throws java.io.IOException {
        mp = p; work = new HandlerThread("game-video"); work.start(); wh = new Handler(work.getLooper()); mp.registerCallback(new MediaProjection.Callback() { @Override public void onStop() { end(null); } }, main);
        Rect s = getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds(); int side = mode.equals("record") && "1080".equals(GameUi.opt(this, null, "ui_video", "720")) ? 1080 : 720; float k = Math.min(1f, side / (float) Math.min(s.width(), s.height())); int w = Math.round(s.width() * k / 16) * 16, h = Math.round(s.height() * k / 16) * 16;
        MediaFormat v = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h); v.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface); v.setInteger(MediaFormat.KEY_BIT_RATE, side == 1080 ? 14_000_000 : 8_000_000); v.setInteger(MediaFormat.KEY_FRAME_RATE, 60); v.setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, 60); v.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1); v.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000);
        video = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC); video.setCallback(new MediaCodec.Callback() {
            @Override public void onInputBufferAvailable(MediaCodec c, int i) {} @Override public void onError(MediaCodec c, MediaCodec.CodecException e) { Log.e(GameUi.TAG, "video", e); main.post(() -> end("The video stopped")); }
            @Override public void onOutputFormatChanged(MediaCodec c, MediaFormat f) { synchronized (lock) { vf = f; openFile(); } }
            @Override public void onOutputBufferAvailable(MediaCodec c, int i, MediaCodec.BufferInfo b) { if (stopping) return; try { take(true, c.getOutputBuffer(i), b); c.releaseOutputBuffer(i, false); } catch (RuntimeException | OutOfMemoryError e) { if (!stopping) { Log.e(GameUi.TAG, "video", e); main.post(() -> end("The video stopped")); } } } }, wh);
        video.configure(v, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); Surface in = video.createInputSurface(); sound(); video.start();
        vd = mp.createVirtualDisplay("Game video", w, h, getResources().getDisplayMetrics().densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, in, null, null);
        if (GameUi.it != null) GameUi.it.message(mode.equals("replay") ? "Ready. Save 30 s keeps what just happened." : "Recording"); }

    private void sound() {
        try {
            AudioFormat f = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build();
            mic = new AudioRecord.Builder().setAudioFormat(f).setBufferSizeInBytes(48000).setAudioPlaybackCaptureConfig(new AudioPlaybackCaptureConfiguration.Builder(mp).addMatchingUsage(AudioAttributes.USAGE_GAME).addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()).build();
            MediaFormat a = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 48000, 2); a.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); a.setInteger(MediaFormat.KEY_BIT_RATE, 160_000); a.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
            audio = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC); audio.configure(a, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); audio.start(); mic.startRecording(); new Thread(this::soundLoop, "game-sound").start();
        } catch (Exception e) { Log.e(GameUi.TAG, "video without sound", e); soundOff = true; } }
    private void soundLoop() {
        MediaCodec.BufferInfo b = new MediaCodec.BufferInfo(); long next = -1; byte[] pcm = new byte[4096];
        try {
            while (!stopping) {
                int n = mic.read(pcm, 0, pcm.length); if (n <= 0) { if (n < 0) throw new IllegalStateException("sound " + n); continue; }
                long t = System.nanoTime() / 1000 - n / 4 * 1_000_000L / 48000; if (next < 0 || Math.abs(t - next) > 80_000) next = Math.max(t, next);   // follow the clock, but smoothly
                int i = audio.dequeueInputBuffer(10_000); if (i >= 0) { audio.getInputBuffer(i).put(pcm, 0, n); audio.queueInputBuffer(i, 0, n, next, 0); } next += n / 4 * 1_000_000L / 48000;
                int o; while ((o = audio.dequeueOutputBuffer(b, 0)) != MediaCodec.INFO_TRY_AGAIN_LATER) { if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) synchronized (lock) { af = audio.getOutputFormat(); openFile(); } else if (o >= 0) { take(false, audio.getOutputBuffer(o), b); audio.releaseOutputBuffer(o, false); } }
            }
        } catch (RuntimeException | OutOfMemoryError e) { if (!stopping) { Log.e(GameUi.TAG, "sound stopped", e); synchronized (lock) { soundOff = true; openFile(); } } } }

    /** Called with the lock held. The file is opened when all tracks are known. */
    private void openFile() {
        if (!mode.equals("record") || mux != null || stopping || vf == null || (af == null && !soundOff)) return;
        try { file = GameUiShot.create(this, true, "Game-" + GameUiShot.stamp() + ".mp4"); pfd = getContentResolver().openFileDescriptor(file, "rw"); mux = new MediaMuxer(pfd.getFileDescriptor(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); vt = mux.addTrack(vf); if (af != null) at = mux.addTrack(af); mux.start(); while (!ring.isEmpty()) write(ring.poll()); bytes = 0; }
        catch (Exception e) { Log.e(GameUi.TAG, "video file", e); main.post(() -> end("The video could not be saved")); } }
    private void take(boolean isVideo, ByteBuffer d, MediaCodec.BufferInfo b) {
        if ((b.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0 || b.size == 0) return; Sample s = new Sample(); s.video = isVideo; s.data = new byte[b.size]; d.position(b.offset); d.get(s.data); s.pts = b.presentationTimeUs; s.flags = b.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME;
        synchronized (lock) {
            if (stopping) return; if (mux != null) write(s); else { ring.add(s); bytes += s.data.length; while (ring.size() > 1 && (ring.peekLast().pts - ring.peek().pts > KEEP_US || bytes > KEEP_BYTES)) bytes -= ring.poll().data.length; } }
        if (isVideo && ++count % 300 == 0) check(); }
    /** About every five seconds while recording. */
    private void check() {
        if (getSystemService(PowerManager.class).getCurrentThermalStatus() >= PowerManager.THERMAL_STATUS_SEVERE) main.post(() -> end("Video stopped: the phone is too hot"));
        else if (Environment.getDataDirectory().getUsableSpace() < 700L << 20) main.post(() -> end("Video stopped: the storage is nearly full")); }
    private void write(Sample s) {
        if (base < 0) { if (!s.video || s.flags == 0) return; base = s.pts; } if (s.pts < base || (!s.video && at < 0)) return;
        MediaCodec.BufferInfo b = new MediaCodec.BufferInfo(); b.set(0, s.data.length, s.pts - base, s.flags); mux.writeSampleData(s.video ? vt : at, ByteBuffer.wrap(s.data), b); wrote = true; }

    private void saveRing() {
        final List<Sample> l; final MediaFormat v, a; synchronized (lock) { l = new ArrayList<>(ring); v = vf; a = af; } if (!mode.equals("replay")) return; final Context c = getApplicationContext();
        new Thread(() -> { String t = writeRing(c, l, v, a) ? "The last 30 seconds are saved in Movies/Games" : "Nothing to save yet"; main.post(() -> { if (GameUi.it != null) GameUi.it.message(t); }); }, "game-save").start(); }
    private static boolean writeRing(Context c, List<Sample> l, MediaFormat v, MediaFormat a) {
        long from = -1; for (Sample s : l) if (s.video && s.flags != 0) { from = s.pts; break; } if (from < 0 || v == null) return false; boolean snd = false; for (Sample s : l) if (!s.video && s.pts >= from) { snd = true; break; } Uri u = null;
        try {
            u = GameUiShot.create(c, true, "Moment-" + GameUiShot.stamp() + ".mp4");
            try (ParcelFileDescriptor p = c.getContentResolver().openFileDescriptor(u, "rw")) { MediaMuxer m = new MediaMuxer(p.getFileDescriptor(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); int vt = m.addTrack(v), at = a == null || !snd ? -1 : m.addTrack(a); m.start(); MediaCodec.BufferInfo b = new MediaCodec.BufferInfo();
                for (Sample s : l) { if (s.pts < from || (!s.video && at < 0)) continue; b.set(0, s.data.length, s.pts - from, s.flags); m.writeSampleData(s.video ? vt : at, ByteBuffer.wrap(s.data), b); } m.stop(); m.release(); }
            GameUiShot.publish(c, u); return true;
        } catch (Exception | OutOfMemoryError e) { Log.e(GameUi.TAG, "moment", e); if (u != null) c.getContentResolver().delete(u, null, null); return false; } }

    /** Ends everything once, whoever asked for it. */
    private void end(String why) {
        if (now == this) now = null; if (stopping) return; stopping = true; final MediaProjection p = mp; mp = null; final String m = mode; final Context c = getApplicationContext(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf();
        Runnable r = () -> {
            quiet(() -> { if (vd != null) vd.release(); }); quiet(() -> { if (mic != null) { mic.stop(); mic.release(); } }); quiet(() -> { if (video != null) { video.stop(); video.release(); } }); try { Thread.sleep(60); } catch (InterruptedException e) { /* go on */ } quiet(() -> { if (audio != null) { audio.stop(); audio.release(); } }); quiet(() -> { if (p != null) p.stop(); });
            boolean ok = false; synchronized (lock) { ring.clear(); if (mux != null) try { mux.stop(); mux.release(); ok = wrote; } catch (RuntimeException e) { Log.e(GameUi.TAG, "video end", e); } if (pfd != null) try { pfd.close(); } catch (java.io.IOException e) { ok = false; } if (file != null) { if (ok) GameUiShot.publish(c, file); else c.getContentResolver().delete(file, null, null); } }
            final String t = why != null ? why : m.equals("record") ? ok ? "Video saved in Movies/Games" : "The video could not be saved" : null; new Handler(Looper.getMainLooper()).post(() -> { if (t != null && GameUi.it != null) GameUi.it.message(t); }); if (work != null) work.quitSafely(); };
        if (wh != null) wh.post(r); else r.run(); }
    private static void quiet(Runnable r) { try { r.run(); } catch (RuntimeException e) { Log.w(GameUi.TAG, "end of video", e); } }
    @Override public void onDestroy() { end(null); super.onDestroy(); }
}
