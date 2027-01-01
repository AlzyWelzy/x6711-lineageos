package org.x6711.extras;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.widget.*;
import java.util.*;
import org.x6711.extras.GameBestLogic.*;
/** The page "Best setting" of one game and its line on the page of the game. Only shows and asks; everything happens in GameBest. */
final class GameBestPage {
    /** What the level lets through when the phone is cool: its screen speed, or the 60 that Android allows a game otherwise. */
    static int limit(GameEngine g, String pkg, int level) { int hz = GamePlan.hz(k -> k.equals("level") ? GameBestLogic.LEVELS[level] : g.get(pkg, k), 0); return hz > 0 ? hz : 60; }
    private static List<Part> base(State s, int step) { List<Part> l = s.at(step); return GameBestLogic.of(s.power, l.isEmpty() ? 0 : l.get(0).level); }
    private static double mid(List<Part> l) { double[] f = new double[l.size()]; for (int i = 0; i < f.length; i++) f[i] = l.get(i).fps; return GameBestLogic.median(f); }
    private static float warm(List<Part> l) { float t = -1; for (Part p : l) t = Math.max(t, p.temp); return t; }

    static String words(GameEngine g, String pkg) {
        State s = g.best.state(pkg); String n = s.doneNow() + " of " + s.goalNow() + " parts"; if (s.trial > 0) return s.run ? "Trying " + s.trial + "% sharpness: " + n : "Stopped. " + s.trial + "% sharpness is still set for the test"; if (s.run) return "Test is running: " + n;
        if (!s.done()) return s.power.isEmpty() ? "Counts frames while you play, 6 to 9 minutes" : "Stopped at " + n; if (g.best.old(pkg, s)) return "Measured before you changed something"; List<Integer> t = s.tried();
        if (!t.isEmpty()) { int step = t.get(t.size() - 1); return GameBestLogic.sharpTitle(GameBestLogic.sharper(base(s, step), s.at(step)), step); } return GameBestLogic.title(GameBestLogic.judge(s.power)); }

    static void page(GameUiPage a, GameUiKit k, LinearLayout page, String pkg, Runnable draw) {
        final GameEngine g = GameUi.engine(a); final GameBest b = g.best; final State s = b.state(pkg); final String name = GameUi.name(a, pkg);
        if (!GameUi.on(a) || !g.games().contains(pkg)) { card(k, page, "Game mode is off", "Switch on game mode first. Without it nothing can be measured."); return; }
        if (s.trial > 0) { trial(a, k, page, pkg, name, b, s, draw); return; }
        if (s.run || !s.done()) { power(a, k, page, pkg, b, s, draw); return; }
        final boolean old = b.old(pkg, s); final Verdict v = GameBestLogic.judge(s.power); final List<Integer> tried = s.tried(); final boolean ask = !old && !s.chosen; if (!s.note.isEmpty()) note(k, page, s.note); if (old) note(k, page, "You changed something after this test, or the game was updated. The numbers may no longer fit.");
        LinearLayout c = card(k, page, GameBestLogic.title(v), GameBestLogic.why(v)); final int now = Arrays.asList(GameBestLogic.LEVELS).indexOf(g.get(pkg, "level"));   // -1 = only recorded: there Android's game mode stays alone, also the sharpness
        if (ask && (tried.isEmpty() || v.take != now)) buttons(k, c, v.take == now ? null : k.pill("Use " + GameBestLogic.name(v.take), true, tap(a, () -> { b.useLevel(pkg, v.take); draw.run(); })), tried.isEmpty() ? k.pill("Keep as it was", false, tap(a, () -> { b.keep(pkg); draw.run(); })) : null);
        if (v.take == now && !old) c.addView(small(k, GameBestLogic.name(now) + " is what you use already."));
        GameUiKit.Group m = k.new Group(page, "What was counted"); for (int i = 0; i < 3; i++) m.row(GameBestLogic.name(i), GameBestLogic.line(v.fps[i], v.low[i], v.temp[i]), null);
        for (int step : tried) { List<Part> less = s.at(step), base = base(s, step); final int r = GameBestLogic.sharper(base, less); c = card(k, page, GameBestLogic.sharpTitle(r, step), GameBestLogic.sharpWhy(r, mid(less), mid(base), s.base));
            c.addView(small(k, "At " + step + "%: " + GameBestLogic.line(mid(less), GameBestLogic.low(less), warm(less)) + ". The two were played one after the other, so a different place in the game counts too.")); if (ask && r > 0) buttons(k, c, k.pill("Use " + step + "%", true, tap(a, () -> { b.useSharp(pkg, step); draw.run(); })), null); }
        if (ask && !tried.isEmpty()) { LinearLayout l = k.line(true); page.addView(l); buttons(k, l, k.pill("Keep as it was", false, tap(a, () -> { b.keep(pkg); draw.run(); })), null); }
        int limit = limit(g, pkg, v.take), cap = GameBestLogic.capped(s.power); final int next = old ? 0 : GameBestLogic.offer(s.power, limit, s.base, tried);
        if (next > 0 && now < 0) note(k, page, "The power level of this game is set to Only recorded. Choose another one first, then a less sharp picture can be tried.");
        else if (next > 0 && !b.scales(pkg)) note(k, page, "The graphics chip seems to be the limit. A less sharp picture could help, but Android does not allow it for this app.");
        else if (next > 0) { c = card(k, page, tried.isEmpty() ? "Try it less sharp" : "Try one step further", (tried.isEmpty() ? "The power level makes no difference here and the game stays below " + limit + " frames. Then the graphics chip is usually the limit, and a less sharp picture often helps. " : "") + "The game has to be closed and opened again. Then play for about three minutes. Your own sharpness comes back afterwards.");
            buttons(k, c, k.pill("Try " + next + "%", tried.isEmpty(), tap(a, () -> { if (!b.trySharp(pkg, next)) Toast.makeText(a, "This game did not accept another sharpness", Toast.LENGTH_LONG).show(); draw.run(); })), null); }
        else if (!v.clear && cap > 0 && cap < 60) note(k, page, "The game seems to stop at " + cap + " frames by itself. Perhaps its own options allow more.");
        String bat = GameBestLogic.battery(s.power, g.full()); note(k, page, "This counts for what you played in these minutes. Another place or mode in the game can differ. Heat follows slowly, so a short test cannot show which level stays cooler in a long game." + (bat == null ? "" : "\n" + bat));
        k.new Group(page, null).row("Measure again", "Begins from the start", tap(a, () -> { b.begin(pkg); draw.run(); })); }

    private static void power(GameUiPage a, GameUiKit k, LinearLayout page, String pkg, GameBest b, State s, Runnable draw) {
        boolean fresh = s.power.isEmpty() && !s.run; int left = GameBestLogic.minutes(s.goalNow() - s.doneNow(), false); if (!s.note.isEmpty()) note(k, page, s.note);
        LinearLayout c = card(k, page, fresh ? "Which power level is best here?" : s.run ? "Test is running" : "Test is stopped", fresh ? "Start the test and play as usual, best in a part with much going on. While you play, the phone changes the power level now and then and counts the frames. It takes 6 to 9 minutes. You can leave the game and go on later." : s.doneNow() + " of " + s.goalNow() + " parts are counted. About " + left + (left == 1 ? " minute" : " minutes") + " of play to go" + (s.goalNow() > GameBestLogic.FIRST ? "; it takes a little longer to be sure." : "."));
        if (s.run) wait(k, c, b, pkg);
        if (s.run) buttons(k, c, k.pill("Play", true, () -> GameUi.play(a, pkg)), k.pill("Stop", false, tap(a, () -> { b.pause(pkg); draw.run(); }))); else if (fresh) buttons(k, c, k.pill("Start", true, tap(a, () -> { b.begin(pkg); draw.run(); })), null); else buttons(k, c, k.pill("Go on", true, tap(a, () -> { b.resume(pkg); draw.run(); })), k.pill("Start again", false, tap(a, () -> { b.begin(pkg); draw.run(); })));
        if (s.run && b.oldStart(pkg)) close(a, k, page, pkg);
        note(k, page, "Your own power level counts again whenever you leave the game, and until you choose a result. Parts with a call, an open panel, a second window or a warm phone are not counted. You see the progress in the small meter and the panel if you use them."); }

    private static void trial(GameUiPage a, GameUiKit k, LinearLayout page, String pkg, String name, GameBest b, State s, Runnable draw) {
        boolean old = b.oldStart(pkg); int left = GameBestLogic.minutes(s.goalNow() - s.doneNow(), true); if (!s.note.isEmpty()) note(k, page, s.note);
        LinearLayout c = card(k, page, "Trying " + s.trial + "% sharpness", (old ? name + " is still open with the old sharpness. Close it and open it again. " : "") + "Play the same part of the game as before. " + s.doneNow() + " of " + s.goalNow() + " parts are counted, about " + left + (left == 1 ? " minute" : " minutes") + " of play to go. Then your own sharpness comes back.");
        if (s.run) wait(k, c, b, pkg); TextView keep = k.pill("Keep as it was", false, tap(a, () -> { b.cancelSharp(pkg); draw.run(); })); buttons(k, c, s.run ? k.pill("Play", true, () -> GameUi.play(a, pkg)) : k.pill("Go on", true, tap(a, () -> { b.resume(pkg); draw.run(); })), keep); if (old) close(a, k, page, pkg); }
    private static void wait(GameUiKit k, LinearLayout c, GameBest b, String pkg) { String w = b.waited(pkg); if (w != null && !b.oldStart(pkg)) c.addView(small(k, "It had to wait: " + w + ".")); }
    /** Android's own page closes the app, so no extra right is needed. */
    private static void close(GameUiPage a, GameUiKit k, LinearLayout page, String pkg) {
        k.new Group(page, null).row("Close the game", "Opens Android's page of the app", () -> new AlertDialog.Builder(a).setTitle("Close " + GameUi.name(a, pkg) + "?").setMessage("Unsaved progress in the game is lost. On the next page tap Force stop.").setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton("Continue", (x, i) -> a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)))).show()); }

    /** A tap must never end the app: with a full storage nothing can be noted, and without the note nothing is changed. */
    private static Runnable tap(GameUiPage a, Runnable r) { return () -> { try { r.run(); } catch (RuntimeException e) { android.util.Log.e(Features.TAG, "best setting", e); Toast.makeText(a, "That did not work. Is the storage full?", Toast.LENGTH_LONG).show(); } }; }
    private static LinearLayout card(GameUiKit k, LinearLayout page, String title, String text) { LinearLayout c = k.line(true); c.setPadding(k.px(16), k.px(16), k.px(16), k.px(16)); TextView t = k.label(title, 18, GameUiKit.TITLE, k.text); t.setAccessibilityHeading(true); c.addView(t); c.addView(small(k, text)); k.new Group(page, null).add(c); return c; }
    private static TextView small(GameUiKit k, String s) { TextView t = k.label(s, 14, GameUiKit.SMALL, k.soft); t.setPadding(0, k.px(6), 0, 0); return t; }
    private static void note(GameUiKit k, LinearLayout page, String s) { TextView t = k.label(s, 14, GameUiKit.SMALL, k.soft); t.setPadding(k.px(8), k.px(16), k.px(8), k.px(4)); page.addView(t); }
    private static void buttons(GameUiKit k, LinearLayout c, TextView first, TextView second) { LinearLayout l = k.line(false); LinearLayout.LayoutParams p = GameUiKit.wide(-2); p.topMargin = k.px(14); for (TextView t : new TextView[]{first, second}) if (t != null) { LinearLayout.LayoutParams q = GameUiKit.share(); if (l.getChildCount() > 0) q.setMarginStart(k.px(8)); l.addView(t, q); } c.addView(l, p); }
}
