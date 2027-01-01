package org.x6711.extras;
import android.content.*;
import android.media.AudioManager;
import android.util.Log;
/**
 * Microphone off while playing. Android's switch for it counts for the whole phone and outlives a crash of this app, so a mark is written BEFORE the microphone
 * goes off, and the microphone comes back when the game is not in front any more, at the first sign of any call, when somebody else switched it on, and at every start of this app.
 * Only used from GameMore.refresh() on the main thread. While the microphone is on nothing runs here.
 */
final class GameMic {
    private static final String MARK = "mic_off"; private static final int TRIES = 10;
    private final GameMore m; private final AudioManager am; private boolean want, off, heard; private int tries;
    private final BroadcastReceiver changed = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { if (off && !am.isMicrophoneMute()) Features.safe("microphone", m::refresh); } };   // the game or another app switched it on again: the sign must not lie
    GameMic(GameMore m) { this.m = m; am = m.app.getSystemService(AudioManager.class); }
    private static SharedPreferences p(Context c) { return c.getSharedPreferences("game", Context.MODE_PRIVATE); }
    /** At the start of the app, before anything else of the games: a crash or a restart came while the microphone was off. */
    static void repair(App a) { if (p(a).getBoolean(MARK, false)) open(a); }
    /** On again. The mark goes only when it is true. */
    private static boolean open(Context c) { AudioManager a = c.getSystemService(AudioManager.class); a.setMicrophoneMute(false); if (a.isMicrophoneMute()) { Log.w(Features.TAG, "the microphone stays off"); return false; } p(c).edit().remove(MARK).commit(); return true; }

    boolean wanted() { return want; }
    /** Also when somebody else switched it off. */
    boolean isOff() { return off || am.isMicrophoneMute(); }
    boolean sign() { return off; }
    /** Giving it back did not work yet. */
    boolean pending() { return !off && tries > 0 && tries < TRIES && p(m.app).getBoolean(MARK, false); }
    void forget() { want = false; }
    /** The held key or the tile. */
    void toggle() {
        if (!off && m.isCall()) { m.say("Not during a call"); return; }   // there the mute button of the phone app counts
        if (off || am.isMicrophoneMute()) { want = false; m.refresh(); if (am.isMicrophoneMute()) am.setMicrophoneMute(false);   // switched off by somebody else
            m.say(am.isMicrophoneMute() ? "Android keeps the microphone off" : "Microphone on"); return; }
        want = true; m.refresh(); m.say(off ? "Microphone off for all apps" : "The microphone could not be switched off"); }
    /** allowed: the game is in front, we would hear of a call, and there is none. Returns true when a microphone that was off is on again. */
    boolean step(boolean allowed) {
        if (!allowed) want = false; boolean was = off;
        if (off && !am.isMicrophoneMute()) { want = off = false; p(m.app).edit().remove(MARK).commit(); }
        else if (want && !off) { if (p(m.app).edit().putBoolean(MARK, true).commit()) { am.setMicrophoneMute(true); off = am.isMicrophoneMute(); } if (!off) { want = false; open(m.app); } }
        else if (!want && (off || p(m.app).getBoolean(MARK, false))) { off = false; tries = open(m.app) ? 0 : tries + 1; }
        if (off != heard) { heard = off; if (off) m.app.registerReceiver(changed, new IntentFilter(AudioManager.ACTION_MICROPHONE_MUTE_CHANGED), Context.RECEIVER_NOT_EXPORTED); else m.app.unregisterReceiver(changed); }
        if (was != off) { GameUiPanel x = GameMore.panel(); if (x != null) x.sign(off); } return was && !off; }
}
