package org.x6711.voiptest;
import android.app.Activity; import android.media.*; import android.os.Bundle; import android.util.Log;
/** Plays 1 kHz on the left, then the right, then both channels, and measures 1 kHz at the microphone. */
public class Spk extends Activity { @Override protected void onCreate(Bundle b) { super.onCreate(b); new Thread(() -> { int R = 48000;
  AudioRecord r = new AudioRecord(MediaRecorder.AudioSource.UNPROCESSED, R, AudioFormat.CHANNEL_IN_MONO, 2, R); r.startRecording(); StringBuilder o = new StringBuilder();
  for (int m = 0; m < 4; m++) { short[] p = new short[R * 3]; for (int i = 0; i < p.length / 2; i++) { short s = (short) (9000 * Math.sin(2 * Math.PI * 1000 * i / R)); p[2 * i] = (m & 1) != 0 ? s : 0; p[2 * i + 1] = (m & 2) != 0 ? s : 0; }
    AudioTrack t = new AudioTrack.Builder().setAudioFormat(new AudioFormat.Builder().setSampleRate(R).setEncoding(2).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()).setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(p.length * 2).build();
    t.write(p, 0, p.length); t.play(); short[] d = new short[R / 2]; r.read(d, 0, d.length); r.read(d, 0, d.length); double c = 0, s = 0; for (int i = 0; i < d.length; i++) { c += d[i] * Math.cos(2 * Math.PI * 1000 * i / R); s += d[i] * Math.sin(2 * Math.PI * 1000 * i / R); }
    o.append(new String[]{"silence", "left", "right", "both"}[m]).append('=').append(Math.round(2 * Math.hypot(c, s) / d.length)).append(' '); t.stop(); t.release(); r.read(d, 0, d.length); }
  Log.i("X6711Spk", o.toString()); r.release(); runOnUiThread(this::finish); }).start(); } }
