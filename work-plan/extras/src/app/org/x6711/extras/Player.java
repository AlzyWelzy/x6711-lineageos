package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.text.format.DateUtils;
import android.view.*;
import android.widget.*;
/** A small sound player in a pop-up. The call recordings always open here. For other sound files it is only the last resort (priority -10 in the manifest):
 *  Files by Google takes sound files only after its first start, and the system player is gone, so a tapped file would open nowhere. */
public class Player extends Activity {
    static final String NAME = "name";
    MediaPlayer p; boolean ready, resume; private AlertDialog box; private SeekBar bar; private TextView at, len; private ImageView go; private AudioManager am; private AudioFocusRequest focus;
    private final Handler h = new Handler(Looper.getMainLooper()); private final Runnable tick = this::tick;
    private final BroadcastReceiver noisy = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { pause(); } };   // headphones pulled out: a call must not go on over the speaker
    static Intent of(Context c, Uri u, String name) { return new Intent(c, Player.class).setDataAndType(u, "audio/*").putExtra(NAME, name); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); Uri u = getIntent().getData(); if (u == null || !"content".equals(u.getScheme())) { finish(); return; }
        setVolumeControlStream(AudioManager.STREAM_MUSIC); am = getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(Multi.on(this) ? AudioManager.AUDIOFOCUS_GAIN_TRANSIENT : AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(how()).setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(this::focus, h).build();
        registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), RECEIVER_NOT_EXPORTED);
        box = new AlertDialog.Builder(this).setTitle(name(u)).setView(view()).setNegativeButton("Close", null).create(); box.setOnDismissListener(d -> finish()); box.show();
        p = new MediaPlayer(); p.setAudioAttributes(how()); p.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);   // goes on with the screen off
        p.setOnPreparedListener(m -> { ready = true; bar.setMax(Math.max(1, m.getDuration())); bar.setEnabled(true); len.setText(time(m.getDuration())); play(); });
        p.setOnCompletionListener(m -> { m.seekTo(0); pause(); });
        p.setOnErrorListener((m, what, x) -> { bad(); return true; });
        try { p.setDataSource(this, u); p.prepareAsync(); } catch (Exception e) { bad(); }
    }
    private static AudioAttributes how() { return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(); }
    private void bad() { if (isFinishing()) return; Toast.makeText(this, "This file cannot be played", Toast.LENGTH_LONG).show(); finish(); }
    private String name(Uri u) {
        String n = getIntent().getStringExtra(NAME); if (n != null) return n;
        try (Cursor k = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) { if (k != null && k.moveToFirst() && k.getString(0) != null) return k.getString(0); } catch (RuntimeException e) { /* a file without a name */ }
        return "Audio";
    }
    private int px(int dp) { return Math.round(dp * getResources().getDisplayMetrics().density); }
    private TextView label(String s) { TextView t = new TextView(this); t.setText(s); t.setTextSize(14); t.setTextColor(Ui.soft(this)); return t; }
    private TextView jump(String s, String say, int ms) { TextView t = label(s); t.setTextColor(Ui.accent(this)); t.setGravity(Gravity.CENTER); t.setMinWidth(px(72)); t.setMinHeight(px(48)); t.setContentDescription(say); t.setOnClickListener(v -> { if (ready) { seek(p.getCurrentPosition() + ms); } }); return t; }
    private View view() {
        LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); l.setPadding(px(16), px(16), px(16), 0);
        bar = new SeekBar(this); bar.setEnabled(false); bar.setContentDescription("Position"); l.addView(bar, -1, px(48));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() { @Override public void onProgressChanged(SeekBar s, int i, boolean user) { if (user) seek(i); } @Override public void onStartTrackingTouch(SeekBar s) {} @Override public void onStopTrackingTouch(SeekBar s) {} });
        FrameLayout f = new FrameLayout(this); f.setPadding(px(16), 0, px(16), 0); f.addView(at = label(time(0)), new FrameLayout.LayoutParams(-2, -2, Gravity.START)); f.addView(len = label(""), new FrameLayout.LayoutParams(-2, -2, Gravity.END)); l.addView(f, -1, -2);
        LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER); r.addView(jump("\u221210 s", "Back 10 seconds", -10000));
        go = new ImageView(this); go.setPadding(px(16), px(16), px(16), px(16)); go.setImageTintList(ColorStateList.valueOf(Ui.onAccent(this))); android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(); g.setShape(android.graphics.drawable.GradientDrawable.OVAL); g.setColor(Ui.accent(this)); go.setBackground(g);
        go.setOnClickListener(v -> { if (!ready) return; if (p.isPlaying()) pause(); else play(); }); LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(px(64), px(64)); q.setMargins(px(16), px(16), px(16), px(8)); r.addView(go, q);
        r.addView(jump("+10 s", "Forward 10 seconds", 10000)); l.addView(r, -1, -2); draw(); return l;
    }
    static String time(int ms) { return DateUtils.formatElapsedTime(Math.max(0, ms) / 1000); }
    private void seek(int ms) { if (!ready) return; int t = Math.max(0, Math.min(ms, p.getDuration())); p.seekTo(t, MediaPlayer.SEEK_CLOSEST); bar.setProgress(t); at.setText(time(t)); }
    void play() {
        if (!ready) return; resume = false;
        if (am.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { Toast.makeText(this, "Not possible during a call", Toast.LENGTH_LONG).show(); draw(); return; }
        p.start(); tick();
    }
    void pause() { resume = false; if (ready && p.isPlaying()) p.pause(); if (am != null) am.abandonAudioFocusRequest(focus); tick(); }
    void focus(int f) {
        if (f == AudioManager.AUDIOFOCUS_LOSS) pause();
        else if (f < 0) { if (ready && p.isPlaying()) { p.pause(); resume = true; } tick(); }   // a call or an alarm: goes on afterwards
        else if (f == AudioManager.AUDIOFOCUS_GAIN && resume && ready) { resume = false; p.start(); tick(); }
    }
    private void tick() { h.removeCallbacks(tick); draw(); if (ready && p != null && p.isPlaying()) h.postDelayed(tick, 250); }
    private void draw() {
        boolean on = ready && p.isPlaying(); go.setImageResource(on ? R.drawable.ui_pause : R.drawable.gameui_play); go.setContentDescription(on ? "Pause" : "Play");
        if (ready && !bar.isPressed()) { int t = p.getCurrentPosition(); bar.setProgress(t); at.setText(time(t)); }
    }
    /** Another app came to the front: silence. With only the screen off it goes on. */
    @Override protected void onStop() { super.onStop(); if (p != null && getSystemService(PowerManager.class).isInteractive()) pause(); }
    @Override protected void onDestroy() {
        super.onDestroy(); h.removeCallbacksAndMessages(null); if (am == null) return; unregisterReceiver(noisy); am.abandonAudioFocusRequest(focus); ready = false; if (p != null) p.release(); p = null;
        if (box != null) { box.setOnDismissListener(null); box.dismiss(); }
    }
}
