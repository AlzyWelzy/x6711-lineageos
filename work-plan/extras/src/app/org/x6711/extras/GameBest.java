package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.*;
import android.os.*;
import android.util.Log;
import java.util.*;
import org.x6711.extras.GameBestLogic.*;
/**
 * "Find the best setting for this game". The owner starts it on the page of a game and plays as usual; while the game is in front the power level changes every 36 seconds and
 * Android's own table of picture times is read. The level is only lent: it lives in memory (see now()), so a crash, a restart or leaving the game gives the owner's value back.
 * The second part needs a smaller sharpness at the next start. The owner's own choice is never touched: only Android's game mode gets the other value, and a note on the disk says so before.
 * Without a test nothing runs here: no timer, no listener, no thread. The judgement is in GameBestLogic. Everything runs on the main thread.
 */
final class GameBest {
    interface Got { void table(Map<String, TreeMap<Integer, Long>> t, long at); }
    /** The phone around it, so that tests can put numbers in. */
    interface Source { void read(String pkg, Got g); }
    static final String CHANNEL = "game_best"; static final int N_BEST = 7109;
    private static final List<String> MINE = Arrays.asList("level", "scale", "rate", "boost", "vnet");
    Source source; private final GameEngine g; private final App app; private final GameStore store; private final GameLevers lev;
    private String front; private State st; /** the level that is lent now, null = the owner's */ private String lent; private boolean own;
    GameBest(GameEngine g, App app, GameStore store, GameLevers lev) { this.g = g; this.app = app; this.store = store; this.lev = lev; source = g::read; }

    // ---------------------------------------------------------------- what is kept
    private static String key(String pkg) { return "best_" + pkg; }
    State state(String pkg) { return pkg.equals(front) ? st : read(pkg); }
    private State read(String pkg) { String s; try { s = store.p.getString(key(pkg), ""); } catch (ClassCastException e) { s = "?"; } return State.load(s); }
    private void save(String pkg, State s) { SharedPreferences.Editor e = store.p.edit(); if (s.empty()) e.remove(key(pkg)); else e.putString(key(pkg), s.save()); if (!e.commit()) throw new IllegalStateException("not saved"); if (pkg.equals(front)) st = s; }
    /** After a crash or a restart: a sharpness that had to go back goes back now. */
    void start() { for (String p : kept()) Features.safe("best setting", () -> { State s = state(p); if (!installed(p, 0)) { if (!installed(p, PackageManager.MATCH_UNINSTALLED_PACKAGES)) store.p.edit().remove(key(p)).commit(); return; } /* a game on the memory card is not there yet when the phone starts */ if (s.back) giveBack(p, s); else if (s.trial > 0) g.mode(p); }); }
    private List<String> kept() { List<String> l = new ArrayList<>(); for (String k : store.p.getAll().keySet()) if (k.startsWith("best_")) l.add(k.substring(5)); return l; }
    private boolean installed(String p, int f) { try { app.getPackageManager().getApplicationInfo(p, f); return true; } catch (PackageManager.NameNotFoundException e) { return false; } }
    /** The other choices that make old and new numbers different, and the version of the game. */
    private String setup(String pkg) { long v = 0; try { v = app.getPackageManager().getPackageInfo(pkg, 0).getLongVersionCode(); } catch (PackageManager.NameNotFoundException e) { /* gone */ } return g.get(pkg, "scale") + " " + g.get(pkg, "rate") + " " + g.get(pkg, "boost") + " " + g.get(pkg, "vnet") + " " + v; }
    /** Something was changed after the test, so its numbers describe another situation. */
    boolean old(String pkg, State s) { return !s.power.isEmpty() && !s.setup.equals(setup(pkg)); }

    // ---------------------------------------------------------------- asked by the engine
    /** The lent value in the running session, or null. */
    String now(String k) { return k.equals("level") ? lent : null; }
    /** The sharpness that Android gets for the next start. */
    String scale(String pkg) { State s = state(pkg); return s.trial > 0 && !s.back ? String.valueOf(s.trial) : g.get(pkg, "scale"); }
    /** For the meter and the panel, "" = no test. */
    String words() { return st == null || !st.run ? "" : waits != null ? "test waits" : "test " + st.doneNow() + "/" + st.goalNow(); }
    void front(String pkg) { st = read(pkg); front = pkg; lent = null; waits = null; fails = 0; drop(); if (st.back) giveBack(pkg, st); else if (st.trial > 0 && lev.modeOf(pkg) != 4) { noteStart(pkg); g.mode(pkg); } if (st.run) g.after("best", 500); }
    /** Not in front any more: the part that was running does not count. The session puts the settings back itself. */
    void away(String pkg) { if (front == null) return; State s = st; drop(); lent = null; waits = null; front = null; st = null; if (s.back) giveBack(pkg, s); }

    // ---------------------------------------------------------------- the owner
    void begin(String pkg) { State s = state(pkg); takeBack(pkg, s); told = toldFor = null; State n = new State(); n.run = true; n.back = s.back; n.mix = GameBestLogic.mix(new Random()); n.setup = setup(pkg); n.base = Integer.parseInt(g.get(pkg, "scale")); save(pkg, n); kick(pkg); }
    void resume(String pkg) { State s = state(pkg); if (s.power.isEmpty() && s.trial == 0) { begin(pkg); return; } s.run = true; s.note = ""; save(pkg, s); kick(pkg); }
    void pause(String pkg) { State s = state(pkg); s.run = false; s.note = ""; save(pkg, s); let(pkg); }
    /** Less sharp at the next start. The note is on the disk before Android hears of it. */
    boolean trySharp(String pkg, int step) {
        State s = state(pkg); if (!lev.scales(pkg)) return false; s.trial = step; s.back = false; s.run = true; s.note = ""; s.chosen = false; s.hold = GameBestLogic.index(g.get(pkg, "level")); s.sharp.removeAll(s.at(step)); save(pkg, s); noteStart(pkg);
        if (!g.mode(pkg) || lev.modeOf(pkg) != 4) { s.note = "This game did not accept another sharpness."; takeBack(pkg, s); return false; } kick(pkg); return true; }
    /** Ends the try; the owner's sharpness counts again from the next start. */
    void cancelSharp(String pkg) { State s = state(pkg); s.sharp.removeAll(s.at(s.trial)); takeBack(pkg, s); let(pkg); }
    void useLevel(String pkg, int level) { State s = state(pkg); s.chosen = s.tried().isEmpty(); s.note = "You chose " + GameBestLogic.name(level) + "."; save(pkg, s); g.forgetLive("level", pkg); mine(() -> g.set(pkg, "level", GameBestLogic.LEVELS[level])); }
    void useSharp(String pkg, int step) { State s = state(pkg); takeBack(pkg, s); mine(() -> g.set(pkg, "scale", String.valueOf(step))); noteStart(pkg); s.chosen = true; s.setup = setup(pkg); s.note = "You chose " + step + "% sharpness. It counts from the next start of the game."; save(pkg, s); }
    void keep(String pkg) { State s = state(pkg); takeBack(pkg, s); s.chosen = true; s.note = "Everything stays as it was."; save(pkg, s); }
    private void mine(Runnable r) { own = true; try { r.run(); } finally { own = false; } }
    /** The owner changed something by hand, on the page or in the panel: his value counts at once and the test stops. */
    void hand(String pkg, String k) {
        if (own || !MINE.contains(k)) return; if (pkg == null) { for (String p : kept()) hand(p, k); return; } if (k.equals("scale")) noteStart(pkg); State s = state(pkg); if (!s.run && s.trial == 0) return;
        String what = k.equals("level") ? "the power level" : k.equals("scale") ? "the sharpness" : k.equals("rate") ? "the screen speed" : "the speed-up"; s.run = false; s.note = "You changed " + what + " yourself, so the test stopped.";
        if (s.trial > 0) { s.sharp.removeAll(s.at(s.trial)); takeBack(pkg, s); } else save(pkg, s); let(pkg); }
    /** Not a game any more, game mode switched off, or installed anew. */
    void forget(String pkg) { State s = state(pkg); if (s.empty()) return; let(pkg); if (s.trial > 0 || s.back) takeBack(pkg, s); store.p.edit().remove(key(pkg)).remove(START + pkg).commit(); if (pkg.equals(front)) st = new State(); }
    void off() { for (String p : kept()) { State s = state(p); if (!s.run && s.trial == 0) continue; s.run = false; s.sharp.removeAll(s.at(s.trial)); s.note = "Game mode was switched off, so the test stopped."; takeBack(p, s); let(p); } }

    /** Every way out of a smaller sharpness: first the note "has to go back", then Android, then the note goes. Fails Android, it is tried again at the next start or game. */
    private void takeBack(String pkg, State s) { if (s.trial == 0 && !s.back) { save(pkg, s); return; } s.trial = 0; s.run = false; s.back = true; save(pkg, s); giveBack(pkg, s); }
    private void giveBack(String pkg, State s) { noteStart(pkg); if (!g.mode(pkg)) return; s.back = false; s.trial = 0; save(pkg, s); }

    // ---------------------------------------------------------------- has the game been started again since the sharpness changed?
    private static final String START = "beststart_";
    private String process(String pkg) {
        List<ActivityManager.RunningAppProcessInfo> l = app.getSystemService(ActivityManager.class).getRunningAppProcesses(); String name = pkg; try { name = app.getPackageManager().getApplicationInfo(pkg, 0).processName; } catch (PackageManager.NameNotFoundException e) { /* gone */ } if (name == null) name = pkg;
        if (l != null) for (ActivityManager.RunningAppProcessInfo p : l) if (name.equals(p.processName) && p.pkgList != null && Arrays.asList(p.pkgList).contains(pkg)) return android.provider.Settings.Global.getInt(app.getContentResolver(), "boot_count", 0) + ":" + p.pid; return ""; }
    private void noteStart(String pkg) { String p = process(pkg); if (p.isEmpty()) store.p.edit().remove(START + pkg).commit(); else store.p.edit().putString(START + pkg, p).commit(); }
    /** Still the process from before the change: it draws with the old sharpness. */
    boolean oldStart(String pkg) { String n = store.p.getString(START + pkg, null); return n != null && n.equals(process(pkg)); }
    boolean scales(String pkg) { return lev.scales(pkg); }

    // ---------------------------------------------------------------- one part after the other, only while the game is in front
    private String waits, told, toldFor; private boolean reading, again; private int fails, tries, run, follows = -1; private List<Slice> slices; private Map<String, TreeMap<Integer, Long>> before; private long beforeAt; private float temp; private long charge; private boolean plugged;
    private void drop() { run++; reading = false; slices = null; before = null; g.cancel("best"); }
    private void kick(String pkg) { if (pkg.equals(front)) { drop(); waits = null; g.after("best", 500); } }
    /** Ends a running part and gives the level back at once. */
    private void let(String pkg) { if (!pkg.equals(front)) return; drop(); waits = null; lend(null); }
    private void lend(String level) { if (Objects.equals(level, lent)) return; lent = level; g.again(); }
    /** Called by the engine's timer "best". Every step asks first whether it may go on. */
    void tick() { guard(this::step); }
    /** Whatever goes wrong in a step: the level goes back to the owner's and it is tried again later. */
    private void guard(Runnable r) { try { r.run(); } catch (RuntimeException e) { Log.e(Features.TAG, "best setting", e); if (front != null) hold("something went wrong, it tries again", GameBestLogic.WAIT); } }
    private void step() {
        if (front == null || st == null || !st.run) { if (front != null) let(front); return; }
        if (!st.setup.equals(setup(front))) { if (st.trial > 0) { st.note = "The game or its settings changed, so the test has to begin again."; st.sharp.clear(); st.power.clear(); takeBack(front, st); let(front); return; } if (!st.power.isEmpty()) { st.power.clear(); st.note = "The game or its settings changed, so the test began again."; } st.setup = setup(front); st.base = Integer.parseInt(g.get(front, "scale")); save(front, st); drop(); }
        String why = disturbed(); if (why != null) { hold(why, GameBestLogic.WAIT); return; }
        waits = null; if (reading) { Log.w(Features.TAG, "best setting: no answer about pictures"); failed(); return; }
        if (slices == null) { part(); return; }
        final int r = run; final String p = front; reading = true; g.after("best", GameBestLogic.WATCH); source.read(p, (t, at) -> guard(() -> { if (r == run && reading) got(t, at); })); }
    private void part() {
        slices = new ArrayList<>(); before = null; tries = 0; temp = -1; boolean still = st.trial > 0 && follows == run; lend(GameBestLogic.LEVELS[st.trial > 0 ? st.hold : GameBestLogic.level(st.mix, st.power.size())]); g.mixed(); g.after("best", still ? 1 : GameBestLogic.SETTLE); }
    private void got(Map<String, TreeMap<Integer, Long>> t, long at) {
        reading = false; String why = disturbed(); if (why != null) { hold(why, GameBestLogic.WAIT); return; }
        temp = Math.max(temp, g.skin()); if (before == null) { charge = g.charge(); plugged = g.plugged(); } else { if (plugged != g.plugged()) { restart(); return; } Slice s = GameBestLogic.slice(before, t, at - beforeAt); tries++; if (s != null) slices.add(s); }
        before = t; beforeAt = at; if (slices.size() < GameBestLogic.SLICES && tries < GameBestLogic.TRIES) { g.after("best", GameBestLogic.SLICE); return; }
        if (slices.size() < GameBestLogic.SLICES) { failed(); return; } if (GameBestLogic.uneven(slices) && !again) { again = true; restart(); return; } again = false; fails = 0;
        Part p = GameBestLogic.part(slices); p.temp = temp; p.uah = tries == slices.size() ? charge - g.charge() : -1; p.plugged = plugged; p.scale = st.trial > 0 ? st.trial : st.base; p.level = st.trial > 0 ? st.hold : GameBestLogic.level(st.mix, st.power.size()); (st.trial > 0 ? st.sharp : st.power).add(p); st.note = ""; told = toldFor = null;
        if (st.doneNow() >= st.goalNow()) { finish(); return; } save(front, st); slices = null; follows = run; part(); }
    /** The same part once more, from its first second. */
    private void restart() { drop(); part(); }
    /** No usable numbers. After a few times it looks less often. */
    private void failed() { if (++fails < 4) { restart(); return; } hold("Android counts no moving picture of this game now", 2 * GameBestLogic.WAIT); }
    private void finish() {
        String p = front; boolean sharp = st.trial > 0; st.run = false; st.chosen = false; if (sharp) { st.trial = 0; st.back = true; } save(p, st); let(p);   // the smaller sharpness goes back when the game is left, so that the running game keeps its picture
        GameUiPanel w = GameMore.panel(); if (w != null && w.shown()) { w.say("Test finished. The result is on the page of this game."); return; }
        PendingIntent i = PendingIntent.getActivity(app, 5, page(app, p).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        app.getSystemService(NotificationManager.class).notify(N_BEST, Features.note(app, CHANNEL, "Best setting for a game", NotificationManager.IMPORTANCE_LOW).setSmallIcon(R.drawable.gameui_game).setContentTitle("Test finished").setContentText("See the best setting for " + GameUi.name(app, p)).setContentIntent(i).setAutoCancel(true).build()); }
    static Intent page(Context c, String pkg) { return new Intent(c, GameUiPage.class).putExtra("screen", "best").putExtra("pkg", pkg); }

    /** The panel opens: the owner's level goes back first, so that the panel marks his choice and not the lent one. */
    void panel() { if (front != null && st != null && st.run) hold("the panel is open", GameBestLogic.WAIT); }
    /** What makes the numbers unfair now, in words for the page; null = nothing. */
    String disturbed() {
        if (GameMore.it != null && GameMore.it.isCall() || alarm()) return "a call or an alarm"; if (oldStart(front)) return "close the game and open it again, so that the new sharpness counts";
        if (app.getSystemService(PowerManager.class).isPowerSaveMode()) return "battery saver is on"; if (g.hot()) return "the phone is too warm now"; if (GameUiRecorder.running("record") || GameUiRecorder.running("replay")) return "a video is being recorded";
        GameUiPanel p = GameMore.panel(); if (p != null && p.sheetOpen()) return "the panel is open"; return g.alone(front) ? null : "another window is on the screen"; }
    private boolean alarm() { for (AudioPlaybackConfiguration a : app.getSystemService(AudioManager.class).getActivePlaybackConfigurations()) if (a.getAudioAttributes().getUsage() == AudioAttributes.USAGE_ALARM && VoipRecorder.started(a)) return true; return false; }   // players that are only prepared are in this list too
    /** Why it last had to wait in this game; the page is open when the game is not, so it is remembered until the next counted part. */
    String waited(String pkg) { return pkg.equals(toldFor) ? told : null; }
    private void hold(String why, long ms) { drop(); waits = told = why; toldFor = front; lend(null); g.after("best", ms); }
}
