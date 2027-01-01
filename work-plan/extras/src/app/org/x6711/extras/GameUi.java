package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.graphics.drawable.*;
import android.os.*;
import android.provider.Settings;
import android.util.Log;
/** Stands between the engine and everything the player sees. Without a running game it holds one listener and nothing else. */
final class GameUi implements GameEngineApi.Listener {
    static final String TAG = "X6711GameUi", BACK = "game_back", CARD = "game_card"; private static final int N_BACK = 7101, N_CARD = 7102;
    static GameUi it;
    final App app; final GameEngine game; final Handler h; GameUiPanel panel;
    /** A recording must not go on into other apps. The short wait lets the recording question itself and an accidental swipe pass. */
    private final Runnable videoOff;
    /** Called once when the app starts. Posted, because the engine is created in the same moment. */
    static void start(App a) { new Handler(a.getMainLooper()).post(() -> Features.safe("gameui", () -> { if (it == null) it = new GameUi(a); })); }
    static GameEngine engine(Context c) { return App.of(c).features.game; }
    private GameUi(App a) {
        app = a; game = engine(a); h = new Handler(a.getMainLooper()); videoOff = () -> GameUiRecorder.stop(a);
        look = () -> Features.safe("game view", () -> { String p = waits; waits = null; if (p != null && p.equals(game.status().game) && game.playing()) view(p); });
        a.prefs.edit().putString("gameshot", "0").commit(); balance(a, null); AppVolume.giveBack(a.prefs); allow(a, on(a)); game.addListener(this); }

    static boolean on(Context c) { return "true".equals(engine(c).get(null, "on")); }
    static void enable(Context c, boolean on) { engine(c).set(null, "on", String.valueOf(on)); allow(c, on); }
    /** The root helper then lets this app, and only this app, draw over games, use chat bubbles and record the screen without a dialog. Taken back when switched off. */
    private static void allow(Context c, boolean on) { SharedPreferences p = App.of(c).prefs; if (p.getBoolean("gameui", false) != on) p.edit().putBoolean("gameui", on).commit(); }
    /** Own options of one game or, with pkg null, of all games. The engine stores them. */
    static String opt(Context c, String pkg, String key, String std) { String v = engine(c).get(pkg, key); return v == null || v.isEmpty() ? std : v; }

    @Override public void gameFront(String pkg) {
        NotificationManager nm = app.getSystemService(NotificationManager.class); nm.cancel(N_BACK); nm.cancel(N_CARD); h.removeCallbacks(videoOff);
        if (panel != null && !panel.pkg.equals(pkg)) { panel.close(); panel = null; }
        balance(app, pkg); steps(app, pkg); asked = 0; view(pkg); }
    /** The root helper needs a moment to give the right to draw over games: after game mode was switched on, or after Android was told to forget all app settings. So look again while the game is open. */
    private int asked; private String waits; private final Runnable look;
    private void view(String pkg) {
        h.removeCallbacks(look); waits = null; String show = opt(app, pkg, "ui_show", "panel"); if (show.equals("none")) { if (panel != null) { panel.close(); panel = null; } return; }
        if (!Settings.canDrawOverlays(app)) {
            if (asked++ == 0) Log.w(TAG, "may not draw over apps yet");
            if (asked == 8) allow(app, false); else if (asked == 10) allow(app, on(app));   // the helper does it once for each switching on, so ask it again
            if (asked == 20) message("The game panel is not allowed yet. If this stays, switch game mode off and on.");
            waits = pkg; h.postDelayed(look, asked < 20 ? 1000 : 10000); return; }
        if (asked >= 8 && asked < 10) allow(app, on(app));   // the right came while the wish was taken back: wish it again, or the helper takes the right away
        if (panel == null) panel = new GameUiPanel(this, pkg);
        panel.show(show); }
    private void rest() { h.removeCallbacks(look); waits = null; if (asked >= 8 && asked < 10) allow(app, on(app)); asked = 0; }
    @Override public void gameAway(String pkg) {
        rest();
        balance(app, null); steps(app, null); if (panel != null) panel.hide(); h.removeCallbacks(videoOff); h.postDelayed(videoOff, 3000);
        if (!opt(app, null, "ui_back", "true").equals("true")) return;
        Intent i = app.getPackageManager().getLaunchIntentForPackage(pkg); if (i == null) return;
        PendingIntent pi = PendingIntent.getActivity(app, 0, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        app.getSystemService(NotificationManager.class).notify(N_BACK, Features.note(app, BACK, "Way back to the game", NotificationManager.IMPORTANCE_DEFAULT).setSmallIcon(R.drawable.gameui_game).setContentTitle("Back to " + name(app, pkg)).setContentText("You left the game. Tap to return.")
            .setContentIntent(pi).setOngoing(true).setRequestPromotedOngoing(true).setUsesChronometer(true).setShowWhen(true).setWhen(System.currentTimeMillis()).setTimeoutAfter(15 * 60000L).build()); }
    @Override public void gameOver(String pkg, GameEngineApi.Session s) {
        rest();
        balance(app, null); steps(app, null); AppVolume.giveBack(app.prefs); if (panel != null) { panel.close(); panel = null; } h.removeCallbacks(videoOff); GameUiRecorder.stop(app);
        NotificationManager nm = app.getSystemService(NotificationManager.class); nm.cancel(N_BACK);
        if (s == null || !opt(app, null, "ui_card", "true").equals("true")) return;
        PendingIntent pi = PendingIntent.getActivity(app, 1, new Intent(app, GameUiPage.class).putExtra("screen", "records").putExtra("pkg", pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        nm.notify(N_CARD, Features.note(app, CARD, "After the game", NotificationManager.IMPORTANCE_LOW).setSmallIcon(R.drawable.gameui_game).setContentTitle(name(app, pkg) + ": " + GameUiLogic.time(s.playedMs)).setContentText(GameUiLogic.result(s)).setContentIntent(pi).setAutoCancel(true).setTimeoutAfter(6 * 3600000L).build()); }
    @Override public void numbers(GameEngineApi.Status s) { if (panel != null) panel.numbers(s); }
    /** In our own line, or as Android's ordinary short message when no window of ours is there (another app in front, or "Nothing" chosen). */
    @Override public void message(String text) { if (panel != null && panel.shown()) panel.say(text); else android.widget.Toast.makeText(app, text, android.widget.Toast.LENGTH_LONG).show(); }

    static String name(Context c, String pkg) { try { return c.getPackageManager().getApplicationInfo(pkg, 0).loadLabel(c.getPackageManager()).toString(); } catch (Exception e) { return pkg; } }
    static Drawable icon(Context c, String pkg) { try { return c.getPackageManager().getApplicationIcon(pkg); } catch (Exception e) { return c.getDrawable(R.drawable.gameui_game); } }
    static void play(Context c, String pkg) { Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg); if (i != null) c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }

    /** "Clearer steps and voices" for the game in front; null = no game. Nothing is stored: after a crash of this app Louder.start takes an old effect away. */
    static void steps(Context c, String pkg) { App.of(c).features.louder.game(pkg != null && opt(c, pkg, "ui_steps", "false").equals("true") ? pkg : null); }

    /** Sound balance of one game: -100 = only left, 100 = only right. It only makes one side quieter. pkg null = the owner's own value again. */
    static void balance(Context c, String pkg) {
        SharedPreferences p = App.of(c).prefs; ContentResolver r = c.getContentResolver(); int v = 0; if (pkg != null) try { v = Integer.parseInt(opt(c, pkg, "ui_balance", "0")); } catch (NumberFormatException e) { /* 0 */ }
        if (v != 0) { if (!p.contains("saved_balance")) p.edit().putFloat("saved_balance", Settings.System.getFloat(r, "master_balance", 0f)).commit(); Settings.System.putFloat(r, "master_balance", Math.max(-1f, Math.min(1f, v / 100f))); }
        else if (p.contains("saved_balance")) { Settings.System.putFloat(r, "master_balance", p.getFloat("saved_balance", 0f)); p.edit().remove("saved_balance").commit(); } }
}
