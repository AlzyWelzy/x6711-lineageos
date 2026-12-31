package org.x6711.voiptest;
import android.app.Activity; import android.media.*; import android.os.Bundle; import android.util.Log; import android.widget.TextView;
/** Behaves like an internet-call app for N seconds: call mode, 440 Hz tone as the other person's voice, call microphone. Reports gaps in its own microphone. */
public class Sim extends Activity { static final int R = 48000;
  @Override protected void onCreate(Bundle b) { super.onCreate(b); TextView v = new TextView(this); v.setText("Call test running"); setContentView(v); getWindow().addFlags(128);
    int secs = getIntent().getIntExtra("secs", 12); boolean low = getIntent().getBooleanExtra("low", true);
    new Thread(() -> { AudioManager am = getSystemService(AudioManager.class); am.setMode(AudioManager.MODE_IN_COMMUNICATION);
      AudioTrack t = new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setAudioFormat(new AudioFormat.Builder().setSampleRate(R).setEncoding(2).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).setPerformanceMode(low ? AudioTrack.PERFORMANCE_MODE_LOW_LATENCY : 0).build();
      AudioRecord r = new AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION).setAudioFormat(new AudioFormat.Builder().setSampleRate(R).setEncoding(2).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()).build();
      short[] o = new short[960], i = new short[960]; double ph = 0; long end = System.nanoTime() + secs * 1_000_000_000L, zero = 0, tot = 0, maxGap = 0, peak = 0; t.play(); r.startRecording(); long last = System.nanoTime(); int first = 1;
      while (System.nanoTime() < end) { for (int k = 0; k < 960; k++) { o[k] = (short) (6000 * Math.sin(ph)); ph += 2 * Math.PI * 440 / R; } t.write(o, 0, 960); int n = r.read(i, 0, 960); long now = System.nanoTime(); if (first == 0) maxGap = Math.max(maxGap, now - last); first = 0; last = now; if (n < 0) { Log.e("X6711Sim", "own mic error " + n); break; }
        boolean z = true; for (int k = 0; k < n; k++) { if (i[k] != 0) z = false; peak = Math.max(peak, Math.abs(i[k])); } tot++; if (z) zero++; }
      Log.i("X6711Sim", "done frames=" + tot + " silentFrames=" + zero + " maxGapMs=" + maxGap / 1000000 + " micPeak=" + peak + " underruns=" + t.getUnderrunCount() + " lowLatency=" + (t.getPerformanceMode() == 1));
      t.release(); r.release(); am.setMode(AudioManager.MODE_NORMAL); runOnUiThread(this::finish); }).start(); } }
