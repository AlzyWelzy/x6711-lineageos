package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.*;
import android.media.audiopolicy.*;
import android.os.*;
import android.util.Log;
import java.io.IOException;
import java.util.*;
/** Records WhatsApp calls (both voices, mixed) while the phone is in internet-call mode. The owner sees a notification; no sound is added to the call. */
class VoipRecorder implements AudioManager.OnModeChangedListener {
    static final String TAG = App.TAG, CH = "voip";
    static final String[] APPS = {"com.whatsapp", "com.whatsapp.w4b"};
    final App app; final AudioManager am; final Handler h; boolean enabled; Session cur; private boolean stopped; private int tries;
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
        if (app.sim.cur != null) { h.postDelayed(this, 300); return; }   // a SIM call is being recorded: never two recordings of one conversation
        Set<Integer> uids = uids(); if (uids.isEmpty()) return;
        if (active(uids)) { Session[] me = new Session[1]; Session s = me[0] = new Both(uids, () -> { if (cur == me[0]) { end(); again(); } }); if (s.open()) { cur = s; s.start(); s.show(true); } else again(); }
        else h.postDelayed(this, 300);
    } };
    /** Handler thread: the recorder could not start, or broke off during the call. */
    void again() { if (++tries < 4) h.postDelayed(probe, 1000); else Session.tell(app, "This WhatsApp call could not be recorded completely"); }
    void end() { Session s = cur; cur = null; if (s != null) { s.finish(); s.show(false); } }
    Set<Integer> uids() {
        Set<Integer> r = new HashSet<>();
        for (String p : APPS) try { r.add(app.getPackageManager().getPackageUid(p, 0)); } catch (Exception e) { /* not installed */ }
        // the ROM's own call simulator, accepted only when signed with the ROM's private key; it is never part of the ROM
        String t = "org.x6711.voiptest"; PackageManager pm = app.getPackageManager();
        if (pm.checkSignatures(app.getPackageName(), t) == PackageManager.SIGNATURE_MATCH) try { r.add(pm.getPackageUid(t, 0)); } catch (Exception e) { /* normal */ }
        // a cloned app has the same number inside another user: user * 100000 + number
        Set<Integer> own = new HashSet<>(r); List<Object> now = new ArrayList<>(am.getActivePlaybackConfigurations()); now.addAll(am.getActiveRecordingConfigurations());
        for (Object c : now) { int u = uid(c); if (u >= 100000 && own.contains(u % 100000)) r.add(u); }
        return r;
    }
    boolean active(Set<Integer> uids) {
        for (AudioPlaybackConfiguration c : am.getActivePlaybackConfigurations()) if (c.getAudioAttributes().getUsage() == AudioAttributes.USAGE_VOICE_COMMUNICATION && uids.contains(uid(c))) return true;
        for (AudioRecordingConfiguration c : am.getActiveRecordingConfigurations()) if (uids.contains(uid(c))) return true;
        return false;
    }
    static int uid(Object c) { try { return (Integer) c.getClass().getMethod("getClientUid").invoke(c); } catch (Exception e) { Log.e(TAG, "uid", e); return -1; } }
    /** The microphone is the clock. The other side's audio is read without waiting and kept in a small queue. */
    class Both extends Session {
        final Set<Integer> uids; AudioPolicy pol; AudioRecord mic, far; private final short[] b = new short[FRAME * 4], q = new short[RATE]; private int qn;   // queue: at most 1 s
        Both(Set<Integer> u, Runnable done) { super(VoipRecorder.this.app, "WhatsApp call", "WhatsApp call", VoipRecorder.this.h, done); uids = u; }
        @Override boolean open() {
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
        @Override void close() {
            for (AudioRecord a : new AudioRecord[]{mic, far}) if (a != null) { try { a.stop(); } catch (Exception e) { /* was not started */ } a.release(); }
            if (pol != null) try { AudioManager.class.getMethod("unregisterAudioPolicy", AudioPolicy.class).invoke(am, pol); } catch (Exception e) { Log.e(TAG, "policy", e); }
        }
        @Override int read(short[] a) {
            int n = mic.read(a, 0, FRAME); if (n < 0) return n;
            int k; while ((k = far.read(b, 0, b.length, AudioRecord.READ_NON_BLOCKING)) > 0) { keep(q.length - k); System.arraycopy(b, 0, q, qn, k); qn += k; }
            if (qn > RATE / 4) keep(RATE / 10);   // never lag more than 0.25 s
            int u = Math.min(n, qn);
            for (int i = 0; i < u; i++) { farPeak = Math.max(farPeak, Math.abs(q[i])); a[i] = (short) Math.max(-32768, Math.min(32767, a[i] + q[i])); }
            keep(qn - u); return n;
        }
        /** Drops the oldest sound until at most n samples are left. */
        private void keep(int n) { if (qn > n) { System.arraycopy(q, qn - n, q, 0, n); qn = n; } }
    }
}
