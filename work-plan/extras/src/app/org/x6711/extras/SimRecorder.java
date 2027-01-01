package org.x6711.extras;
import android.media.*;
import android.os.*;
import android.telephony.TelephonyManager;
import android.util.Log;
import java.io.*;
import java.util.*;
/** Records every SIM call, whatever phone app is used. CallWatch reports the calls, SimCalls decides, this class acts. A failure here loses a recording but cannot touch the call. */
class SimRecorder {
    static final String TAG = App.TAG; private static final List<String> SOS = Arrays.asList("112", "911", "100", "101", "102", "108");   // besides the system's own list
    final App app; final VoipRecorder voip; final Handler h; private final AudioManager am; private final SimCalls logic = new SimCalls();
    private List<SimCalls.C> calls = Collections.emptyList(); private boolean on; Session cur; private final Runnable look = this::look;
    SimRecorder(App a, VoipRecorder v) { app = a; voip = v; h = v.h; am = v.am; }   // one thread for both recorders, so they never start together
    void setEnabled(boolean e) { h.post(() -> { on = e; look(); }); }
    void update(List<SimCalls.C> l) { h.post(() -> { calls = l; look(); }); }
    boolean stopByOwner() { if (!logic.stopByOwner()) return false; end(); look(); return true; }
    private void look() {
        h.removeCallbacks(look);
        try {
            for (SimCalls.C c : calls) c.emergency |= emergency(c);
            SimCalls.Do d;
            while ((d = logic.next(calls, on, am.getMode() == AudioManager.MODE_IN_CALL, SystemClock.elapsedRealtime())) == SimCalls.Do.STOP) end();
            if (cur != null) cur.title = logic.title();
            if (d == SimCalls.Do.LATER) h.postDelayed(look, logic.delay); else if (d == SimCalls.Do.START) start();
        } catch (RuntimeException e) { Log.e(TAG, "SIM call decision", e); }
    }
    private void start() {
        voip.end(); Session[] me = new Session[1]; Runnable done = () -> { if (cur == me[0]) { end(); failed(); } };   // still current: it broke off by itself
        Session s = me[0] = logic.lastTry() ? new Simple(done) : new Line(done);
        boolean ok = false; try { ok = s.open(); } catch (RuntimeException e) { Log.e(TAG, "cannot record this call", e); }
        if (ok) { cur = s; s.start(); s.show(true); } else { s.close(); failed(); }
    }
    private void end() { Session s = cur; cur = null; if (s != null) { s.finish(); s.show(false); } }
    private void failed() {
        if (logic.failed(SystemClock.elapsedRealtime())) Session.tell(app, "This call could not be recorded completely");
        h.post(look);
    }
    /** In doubt this says yes, so that an emergency call is never recorded. */
    private boolean emergency(SimCalls.C c) {
        return c.number != null && emergency(app, c.number);   // CallWatch has already marked outgoing calls without a number
    }
    static boolean emergency(App a, String number) {
        try { return SOS.contains(number) || a.getSystemService(TelephonyManager.class).isEmergencyNumber(number); } catch (RuntimeException e) { Log.e(TAG, "emergency check", e); return true; }
    }
    /** Both voices straight from the phone line, the same source and sample rate as the recorder of the LineageOS Phone app. */
    private class Line extends Session {
        private AudioRecord line;
        Line(Runnable done) { super(SimRecorder.this.app, "SIM call", logic.title(), SimRecorder.this.h, done); }
        @Override boolean open() {
            // no setPrivacySensitive here: the system refuses every value of it for this source
            line = new AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_CALL).setBufferSizeInBytes(FRAME * 2 * 25)
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()).build();
            line.startRecording(); if (line.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) return true;
            Log.e(TAG, "phone line not available"); return false;
        }
        @Override int read(short[] a) { return line.read(a, 0, a.length); }
        @Override void finish() { super.finish(); stopLine(); }
        private void stopLine() { try { line.stop(); } catch (IllegalStateException e) { /* already closed */ } }
        @Override void close() { if (line != null) { stopLine(); line.release(); } }
    }
    /** The way the LineageOS Phone app records (AMR-WB), used for the last try only. */
    private class Simple extends Session {
        private MediaRecorder r; private volatile boolean broken;
        Simple(Runnable done) { super(SimRecorder.this.app, "SIM call", logic.title(), SimRecorder.this.h, done); ext = ".amr"; }
        @Override boolean open() { r = new MediaRecorder(app); return true; }
        @Override void record(File f) throws IOException {
            r.setAudioSource(MediaRecorder.AudioSource.VOICE_CALL); r.setOutputFormat(MediaRecorder.OutputFormat.AMR_WB); r.setAudioEncoder(MediaRecorder.AudioEncoder.AMR_WB);
            r.setOnErrorListener((x, w, e) -> broken = true); r.setOutputFile(f); r.prepare(); r.start(); long t = SystemClock.elapsedRealtime();
            while (run && !broken) { SystemClock.sleep(200); peak = Math.max(peak, r.getMaxAmplitude()); }
            try { r.stop(); } finally { if (f.length() > 4096) frames = (SystemClock.elapsedRealtime() - t) * RATE / 1000; }   // stop() throws when no sound was written
        }
        @Override int read(short[] a) { return -1; }
        @Override void close() { r.release(); }
    }
}
