package org.x6711.extras;
import android.content.Context;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.view.*;
import android.widget.*;
import java.util.*;
/** Back, play and next for the music app behind the game. It is looked up when somebody presses or opens the panel; nothing listens. The game itself never gets a key from here. */
final class GameMusic {
    private static final Set<String> NOT = new HashSet<>(Arrays.asList("android", "com.android.phone", "com.android.server.telecom"));   // Telecom has a session of its own for the button of a headset
    static boolean plays(MediaController c) { PlaybackState s = c.getPlaybackState(); int n = s == null ? 0 : s.getState(); return n == PlaybackState.STATE_PLAYING || n == PlaybackState.STATE_BUFFERING || n == PlaybackState.STATE_CONNECTING; }
    /** What plays now, otherwise what played last. Android gives the list in this order. */
    static MediaController find(Context c, String game) {
        MediaController first = null; try { for (MediaController x : c.getSystemService(MediaSessionManager.class).getActiveSessions(null)) { String p = x.getPackageName(); if (p == null || p.equals(game) || p.equals(c.getPackageName()) || NOT.contains(p)) continue; if (plays(x)) return x; if (first == null) first = x; } }
        catch (SecurityException e) { android.util.Log.w(Features.TAG, "music", e); } return first; }
    /** what: -1 back, 0 play or pause, 1 next. Returns the line for the player. */
    static String press(Context c, String game, int what) {
        if (GameMore.it != null && GameMore.it.isCall()) return "Not during a call"; MediaController m = find(c, game); if (m == null) return "Open your music app once, then this works";
        MediaController.TransportControls t = m.getTransportControls(); boolean on = plays(m); if (what < 0) t.skipToPrevious(); else if (what > 0) t.skipToNext(); else if (on) t.pause(); else t.play(); return what < 0 ? "Back" : what > 0 ? "Next" : on ? "Music paused" : "Music plays"; }
    /** The row in the panel. */
    static View row(GameUiPanel p, GameUiKit k) {
        final LinearLayout l = k.line(false); l.addView(k.icon(R.drawable.gameui_music, k.soft, 40, 22)); final TextView t = k.label("", 14, GameUiKit.LABEL, k.soft); t.setSingleLine(); t.setEllipsize(android.text.TextUtils.TruncateAt.END); l.addView(t, GameUiKit.share()); final ImageView[] b = new ImageView[3];
        final Runnable show = () -> Features.safe("music", () -> { MediaController m = find(p.app, p.pkg); t.setText(m == null ? "No music app" : GameUi.name(p.app, m.getPackageName())); boolean on = m != null && plays(m); b[1].setImageResource(on ? R.drawable.ui_pause : R.drawable.gameui_play); b[1].setContentDescription(on ? "Pause the music" : "Play the music"); for (ImageView x : b) x.setAlpha(m == null ? 0.38f : 1f); });
        int[] pic = {R.drawable.gameui_prev, R.drawable.gameui_play, R.drawable.gameui_next}; String[] name = {"Back", "Play the music", "Next"};
        for (int i = 0; i < 3; i++) { final int what = i - 1; b[i] = k.round(pic[i], name[i], () -> Features.safe("music", () -> { p.say(press(p.app, p.pkg, what)); l.postDelayed(show, 500); })); int q = k.px(10); b[i].setPadding(q, q, q, q); LinearLayout.LayoutParams x = new LinearLayout.LayoutParams(k.px(40), k.px(40)); x.setMarginStart(k.px(8)); l.addView(b[i], x); }
        show.run(); LinearLayout.LayoutParams x = GameUiKit.wide(-2); x.topMargin = k.px(6); l.setLayoutParams(x); return l; }
}
