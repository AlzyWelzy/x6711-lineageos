package org.x6711.extras;
import android.app.*;
import android.app.usage.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.Insets;
import android.graphics.drawable.ColorDrawable;
import android.hardware.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;
/** The game pages behind the row Games on Settings > Apps. One activity, four pages: home, add, game (one game), records. */
public class GameUiPage extends Activity implements SensorEventListener {
    private GameEngine g; private GameUiKit k; private LinearLayout page; private ScrollView scroll; private String screen, pkg; private final Handler h = new Handler(Looper.getMainLooper()); private boolean busy; private int keep = -1;
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); g = GameUi.engine(this); k = new GameUiKit(this, false); screen = String.valueOf(getIntent().getStringExtra("screen")); pkg = getIntent().getStringExtra("pkg"); if (b != null) keep = b.getInt("at", -1);
        Window w = getWindow(); w.setDecorFitsSystemWindows(false); w.setBackgroundDrawable(new ColorDrawable(k.page)); LinearLayout root = k.line(true); root.setBackgroundColor(k.page);
        String name = screen.equals("add") ? "Add games" : screen.equals("records") ? "Past games" : screen.equals("game") && pkg != null ? GameUi.name(this, pkg) : "Games"; setTitle(name);
        LinearLayout bar = k.line(false); bar.setPadding(k.px(24), 0, k.px(16), 0); bar.addView(k.round(R.drawable.gameui_back, "Back", this::finish)); TextView t = k.label(name, 22, GameUiKit.TITLE, k.text); t.setSingleLine(); t.setEllipsize(TextUtils.TruncateAt.END); t.setPadding(k.px(20), 0, k.px(8), 0); t.setAccessibilityHeading(true); bar.addView(t, GameUiKit.share()); root.addView(bar, -1, k.px(72));
        scroll = new ScrollView(this); scroll.setClipToPadding(false); page = k.line(true); scroll.addView(page); root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        root.setOnApplyWindowInsetsListener((v, i) -> { Insets s = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()); v.setPadding(s.left, s.top, s.right, 0); scroll.setPadding(k.px(16), 0, k.px(16), s.bottom + k.px(24)); return WindowInsets.CONSUMED; }); scroll.setPadding(k.px(16), 0, k.px(16), k.px(24)); setContentView(root);
        boolean night = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES; int l = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS; WindowInsetsController c = w.getInsetsController(); if (c != null) c.setSystemBarsAppearance(night ? 0 : l, l); }
    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putInt("at", scroll.getScrollY()); }
    @Override protected void onResume() { super.onResume(); draw(); }
    @Override protected void onPause() { super.onPause(); stopGyro(); }
    private void draw() {
        final int at = keep >= 0 ? keep : scroll.getScrollY(); keep = -1; page.removeAllViews();
        if (screen.equals("add")) add(); else if (screen.equals("records")) records(); else if (screen.equals("game") && pkg != null) game(); else home(); scroll.post(() -> scroll.scrollTo(0, at)); }
    private void go(String s, String p) { startActivity(new Intent(this, GameUiPage.class).putExtra("screen", s).putExtra("pkg", p)); }

    // ---- rows that read and write one option of the engine ----
    private GameUiKit.Row flip(GameUiKit.Group c, String p, String key, String std, String title, String text) { return !g.supports(key) && !key.startsWith("ui_") ? null : c.toggle(title, text, GameUi.opt(this, p, key, std).equals("true"), on -> g.set(p, key, String.valueOf(on))); }
    private GameUiKit.Row pick(GameUiKit.Group c, String p, String key, String std, String title, String text, String[] names, String[] vals) {
        if (!g.supports(key) && !key.startsWith("ui_")) return null; int now = Arrays.asList(vals).indexOf(GameUi.opt(this, p, key, std)); final GameUiKit.Row[] r = new GameUiKit.Row[1]; String line = now < 0 ? "" : names[now];
        r[0] = c.row(title, line, () -> new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(names, Arrays.asList(vals).indexOf(GameUi.opt(this, p, key, std)), (x, i) -> { g.set(p, key, vals[i]); r[0].say(names[i]); x.dismiss(); }).setNegativeButton(android.R.string.cancel, null).show());
        if (text != null) { TextView t = k.label(text, 14, GameUiKit.SMALL, k.soft); r[0].words.addView(t); } return r[0]; }
    private void note(String s) { TextView t = k.label(s, 14, GameUiKit.SMALL, k.soft); t.setPadding(k.px(8), k.px(16), k.px(8), k.px(4)); page.addView(t); }

    private void home() {
        final boolean on = GameUi.on(this); GameUiKit.Group m = k.new Group(page, null); GameUiKit.Row r = m.toggle("Use game mode", "Starts by itself when a game opens and puts everything back afterwards", on, x -> { GameUi.enable(this, x); h.postDelayed(this::draw, 200); });
        r.setTag(k.tint); r.title.setTextColor(k.onTint); r.summary.setTextColor(k.onTint); m.v.removeView(r); m.add(r); ((LinearLayout.LayoutParams) r.getLayoutParams()).topMargin = 0; r.setBackground(k.touch(k.tint, 28, 28)); r.setPadding(k.px(20), k.px(14), k.px(16), k.px(14));
        if (on && !Settings.canDrawOverlays(this)) k.new Group(page, null).row("Allow the panel over games", "Android has not allowed it yet. Tap, then switch on \"Allow display over other apps\".", () -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        List<String> l = new ArrayList<>(g.games()); l.sort((a, b) -> GameUi.name(this, a).compareToIgnoreCase(GameUi.name(this, b))); List<GameEngineApi.Session> s = g.sessions(); long week = System.currentTimeMillis() - 7 * 86400000L;
        GameUiKit.Group c = k.new Group(page, "Your games"); for (String p : l) { long t = GameUiLogic.played(s, p, week); GameUiKit.Row x = c.row(GameUi.name(this, p), GameUiLogic.level(g.get(p, "level")) + (t > 0 ? " · " + GameUiLogic.time(t) + " this week" : ""), () -> go("game", p)); x.pic(GameUi.icon(this, p));
            ImageView play = k.round(R.drawable.gameui_play, "Play " + GameUi.name(this, p), () -> GameUi.play(this, p)); int q = k.px(10); play.setPadding(q, q, q, q); x.end(play); }
        c.row("Add games", l.isEmpty() ? "No games found yet" : null, () -> go("add", null)).sign(R.drawable.gameui_add);
        c = k.new Group(page, "While you play"); String[] sides = {"Right edge", "Left edge"};
        pick(c, null, "ui_side", "right", "Side of the panel handle", "Swipe the thin line at the edge inwards to open the panel", sides, new String[]{"right", "left"});
        GameUiKit.Row hr = new GameUiKit(this, false).new Row("Height of the handle", null); hr.words.addView(k.new Slider(100, num(GameUi.opt(this, null, "ui_height", "30"), 30), 16, "Height of the handle, top to bottom", v -> g.set(null, "ui_height", String.valueOf(v)))); c.add(hr);
        pick(c, null, "ui_meterpos", "tl", "Place of the small meter", null, new String[]{"Top left", "Top right", "Bottom left", "Bottom right"}, new String[]{"tl", "tr", "bl", "br"});
        pick(c, null, "ui_video", "720", "Quality of game videos", "Higher quality costs more heat", new String[]{"Normal (720p)", "High (1080p)"}, new String[]{"720", "1080"});
        c = k.new Group(page, "Help before and after a game"); flip(c, null, "ready", "true", "Check when a game starts", "Tells you only if something could spoil the match: low battery, weak Wi-Fi, warm phone"); flip(c, null, "ui_back", "true", "Way back to the game", "A small sign in the status bar brings you back and shows how long you have been away"); flip(c, null, "ui_card", "true", "Result after the game", "Time, frames, heat and battery as a quiet notification");
        pick(c, null, "warn", "15", "Battery warning in a game", "One short line, early enough to finish the match", new String[]{"Off", "At 10%", "At 15%", "At 20%", "At 30%"}, new String[]{"off", "10", "15", "20", "30"});
        c = k.new Group(page, "Look and test"); long all = GameUiLogic.played(s, null, 0); c.row("Past games", all > 0 ? GameUiLogic.time(all) + " in total" : "Nothing recorded yet", () -> go("records", null)).sign(R.drawable.gameui_history);
        GameUiKit.Row n = c.row("Wi-Fi or mobile data?", "Measures both for ten seconds and says which is steadier now", null); n.sign(R.drawable.gameui_net); n.setOnClickListener(v -> net(n)); GameUiKit.Row y = c.row("Check the gyro", "Lay the phone down first. Takes five seconds.", null); y.sign(R.drawable.gameui_rotate); y.setOnClickListener(v -> gyro(y));
        note("There is no crosshair, no automatic tapping and no other aiming help here, because it can cost you your game account. The phone's protection against heat always stays on."); }
    private static int num(String s, int std) { try { return Integer.parseInt(s); } catch (NumberFormatException e) { return std; } }

    private void add() {
        final Set<String> have = g.games(); final GameUiKit.Group sg = k.new Group(page, null); page.removeView(sg.v); List<ResolveInfo> l = getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0); final Map<String, String> names = new HashMap<>(); for (ResolveInfo r : l) names.put(r.activityInfo.packageName, String.valueOf(r.activityInfo.applicationInfo.loadLabel(getPackageManager()))); names.remove(getPackageName());
        final List<String> all = new ArrayList<>(names.keySet()); final Set<String> hint = new HashSet<>(g.suggested()); all.sort((a, b) -> { int x = have.contains(a) ? 0 : hint.contains(a) ? 1 : 2, y = have.contains(b) ? 0 : hint.contains(b) ? 1 : 2; return x != y ? x - y : names.get(a).compareToIgnoreCase(names.get(b)); });
        final GameUiKit.Group c = k.new Group(page, "Apps"); final Map<GameUiKit.Row, String> rows = new LinkedHashMap<>(); for (String p : all) { GameUiKit.Row r = c.toggle(names.get(p), have.contains(p) || !hint.contains(p) ? null : "Calls itself a game", have.contains(p), on -> g.setGame(p, on)); r.pic(new ColorDrawable(0)); rows.put(r, p); }
        new Thread(() -> { for (Map.Entry<GameUiKit.Row, String> e : rows.entrySet()) { android.graphics.drawable.Drawable d = GameUi.icon(getApplicationContext(), e.getValue()); h.post(() -> e.getKey().pic(d)); } }, "game-icons").start(); }

    private void game() {
        final String p = pkg; LinearLayout top = k.line(false); top.setPadding(k.px(8), k.px(4), 0, k.px(8)); ImageView i = new ImageView(this); i.setImageDrawable(GameUi.icon(this, p)); top.addView(i, new LinearLayout.LayoutParams(k.px(64), k.px(64))); List<GameEngineApi.Session> s = g.sessions();
        long t = GameUiLogic.played(s, p, 0); TextView w = k.label(t > 0 ? "Played " + GameUiLogic.time(t) : "Not played with game mode yet", 14, GameUiKit.SMALL, k.soft); w.setPadding(k.px(16), 0, k.px(12), 0); top.addView(w, GameUiKit.share()); top.addView(k.pill("Play", true, () -> GameUi.play(this, p))); page.addView(top);
        GameUiKit.Group c = k.new Group(page, "Power"); final String[] lv = {"long", "balanced", "max"}; final String[] tx = {"Saves battery: at most 60 frames and less heat.", "The phone decides. Good for most games.", "Smoothest: 120 Hz, more than 60 frames if the game can. Uses more battery and gets warmer."};
        LinearLayout pw = k.line(true); pw.setPadding(k.px(16), k.px(16), k.px(16), k.px(16)); int now = Math.max(0, Arrays.asList(lv).indexOf(g.get(p, "level"))); final TextView ex = k.label(tx[now], 14, GameUiKit.SMALL, k.soft); ex.setPadding(k.px(4), k.px(12), 0, 0); pw.addView(k.choices(new String[]{"Long play", "Balanced", "Maximum"}, now, n -> { g.set(p, "level", lv[n]); ex.setText(tx[n]); }), GameUiKit.wide(-2)); pw.addView(ex); c.add(pw);
        pick(c, p, "rate", "auto", "Screen speed", null, new String[]{"As the power level says", "60 Hz", "90 Hz", "120 Hz"}, new String[]{"auto", "60", "90", "120"});
        pick(c, p, "scale", "100", "Sharpness", "Less sharp can mean more frames and less heat. Works from the next start, and only with apps that call themselves games.", new String[]{"Full", "90%", "80%", "70%", "60%", "50%"}, new String[]{"100", "90", "80", "70", "60", "50"});
        flip(c, p, "heat", "true", "Slow down gently when warm", "A small step early instead of a big drop later"); flip(c, p, "direct", "false", "Direct power on the charger", "The battery rests while you play plugged in. Less heat. From 20% battery."); flip(c, p, "boost", "true", "Maker's speed-up", "Only with Maximum. Still being tested on this phone.");
        c = k.new Group(page, "On the screen"); pick(c, p, "ui_show", "panel", "Show over the game", "For ranked matches choose Nothing: all other help still works.", new String[]{"Panel handle", "Small meter only", "Panel handle and small meter", "Nothing"}, new String[]{"panel", "meter", "both", "none"});
        pick(c, p, "ui_palm", "off", "Palm guard", "Two small zones in the lower corners ignore a resting palm. The game gets no touches there either. Needs the panel handle.", new String[]{"Off", "Small", "Large"}, new String[]{"off", "small", "large"});
        flip(c, p, "edge", "false", "Ignore palms at the long edges", "The touch screen itself does this. Still being tested on this phone."); pick(c, p, "gestures", "off", "Gesture lock", "To leave: open the panel and tap Leave the game, or switch the screen off and on.", new String[]{"Off", "No notification shade", "No shade, no home, no recent apps"}, new String[]{"off", "shade", "full"}); flip(c, p, "bright", "false", "Keep the brightness", "Your hand on the light sensor no longer darkens the screen");
        c = k.new Group(page, "Calls, messages and sound"); flip(c, p, "quiet", "false", "Quiet notifications", "They wait in the notification shade. Alarms still ring."); pick(c, p, "calls", "all", "Who may call", "Other calls stay silent and appear as missed. Emergency calls out always work.", new String[]{"Everyone", "Favourites and repeat callers", "Nobody"}, new String[]{"all", "favourites", "none"}); flip(c, p, "music", "false", "My music keeps playing", "The game can no longer stop it");
        GameUiKit.Row b = k.new Row("Left and right", null); b.words.addView(k.new Slider(200, num(GameUi.opt(this, p, "ui_balance", "0"), 0) + 100, 16, "Sound balance", v -> g.set(p, "ui_balance", String.valueOf(Math.abs(v - 100) < 8 ? 0 : v - 100)))); b.words.addView(k.label("If your hand covers one speaker, move the sound to the other side", 14, GameUiKit.SMALL, k.soft)); c.add(b);
        c = k.new Group(page, "Internet"); flip(c, p, "wifi", "true", "Steadier Wi-Fi", "Switches off Wi-Fi power saving while you play"); flip(c, p, "quietnet", "false", "Other apps wait on mobile data", "Saves the line for the game. Messages and internet calls wait too, except from the apps you choose below."); chatty(c, p); flip(c, p, "vnet", "false", "Maker's fast network", "Still being tested on this phone");
        c = k.new Group(page, "Time"); String[] mn = {"Not set", "5 minutes", "10 minutes", "15 minutes", "20 minutes", "30 minutes", "40 minutes"}, mv = {"0", "5", "10", "15", "20", "30", "40"}; pick(c, p, "match", "0", "Length of one match", "The panel then shows how many matches the battery lasts", mn, mv); pick(c, p, "plan", "0", "Remind me to stop", "One quiet line when you leave the game or open the panel, never in the middle of a fight", new String[]{"Off", "After 30 minutes", "After 1 hour", "After 90 minutes", "After 2 hours"}, new String[]{"0", "30", "60", "90", "120"}); flip(c, p, "records", "true", "Keep records", "Only on this phone");
        c = k.new Group(page, "More"); c.row("Past games", "Results and comparison of power levels", () -> go("records", p)); final GameUiKit.Row st = c.row("Storage", "", () -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + p)))); new Thread(() -> { String z = size(p); h.post(() -> st.say(z)); }, "game-size").start();
        c.row("Remove from games", "The app stays installed", () -> { g.setGame(p, false); finish(); }); }
    /** Apps that keep mobile data although the others wait. */
    private void chatty(GameUiKit.Group c, String p) {
        if (!g.supports("chatapps")) return; final List<String> l = GameUiFloat.chats(this, g.get(p, "chatapps")); if (l.isEmpty()) return; final String[] names = new String[l.size()]; for (int i = 0; i < names.length; i++) names[i] = GameUi.name(this, l.get(i)); final GameUiKit.Row[] r = new GameUiKit.Row[1];
        r[0] = c.row("Apps that stay connected", chosen(p), () -> { final Set<String> on = new LinkedHashSet<>(Arrays.asList(g.get(p, "chatapps").split(","))); on.remove(""); boolean[] v = new boolean[l.size()]; for (int i = 0; i < v.length; i++) v[i] = on.contains(l.get(i));
            new AlertDialog.Builder(this).setTitle("Apps that stay connected").setMultiChoiceItems(names, v, (x, i, yes) -> { if (yes) on.add(l.get(i)); else on.remove(l.get(i)); }).setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok, (x, i) -> { g.set(p, "chatapps", String.join(",", on)); r[0].say(chosen(p)); }).show(); }); }
    private String chosen(String p) { List<String> l = new ArrayList<>(); for (String x : g.get(p, "chatapps").split(",")) if (!x.isEmpty()) l.add(GameUi.name(this, x)); return l.isEmpty() ? "None chosen" : String.join(", ", l); }
    private String size(String p) { try { StorageStats s = getSystemService(StorageStatsManager.class).queryStatsForPackage(getPackageManager().getApplicationInfo(p, 0).storageUuid, p, android.os.Process.myUserHandle()); return android.text.format.Formatter.formatShortFileSize(this, s.getAppBytes() + s.getDataBytes()); } catch (Exception e) { return "Show what it needs"; } }

    private void records() {
        List<GameEngineApi.Session> s = new ArrayList<>(g.sessions()); if (pkg != null) s.removeIf(x -> !x.pkg.equals(pkg)); if (s.isEmpty()) { note("Nothing here yet. Games of at least one minute appear here."); return; }
        if (pkg != null) { GameUiKit.Group c = k.new Group(page, "Which power level is better?"); c.row(GameUiLogic.compare(s, pkg), null, null).title.setTypeface(android.graphics.Typeface.create(GameUiKit.SMALL, 0)); }
        String day = ""; GameUiKit.Group c = null; java.text.DateFormat df = java.text.DateFormat.getDateInstance(java.text.DateFormat.FULL), tf = android.text.format.DateFormat.getTimeFormat(this); int n = 0;
        for (GameEngineApi.Session x : s) { if (n++ == 60) break; String d = df.format(new Date(x.start)); if (c == null || !d.equals(day)) { c = k.new Group(page, d); day = d; } String res = GameUiLogic.result(x); GameUiKit.Row r = c.row((pkg == null ? GameUi.name(this, x.pkg) + ", " : "") + GameUiLogic.time(x.playedMs), tf.format(new Date(x.start)) + " · " + GameUiLogic.level(x.level) + (res.isEmpty() ? "" : "\n" + res), pkg == null ? () -> go("records", x.pkg) : null); if (pkg == null) r.pic(GameUi.icon(this, x.pkg)); }
        k.new Group(page, null).row("Delete all records", null, () -> new AlertDialog.Builder(this).setTitle("Delete the records of all games?").setNegativeButton(android.R.string.cancel, null).setPositiveButton("Delete", (x, w) -> { g.clearSessions(); draw(); }).show()); }

    private void net(GameUiKit.Row r) { if (busy) return; busy = true; r.say("Measuring for about ten seconds…"); g.compareNetworks((w, m, v) -> { busy = false; if (!isDestroyed()) r.say(v + "\nWi-Fi: " + w + "\nMobile data: " + m + "\nThis measures your line, not the game's own server."); }); }

    // ---- gyro check: listens for five seconds only ----
    private GameUiKit.Row gyroRow; private int gyroN; private final double[] sum = new double[3], sq = new double[3];
    private void gyro(GameUiKit.Row r) { SensorManager m = getSystemService(SensorManager.class); Sensor s = m.getDefaultSensor(Sensor.TYPE_GYROSCOPE); if (gyroRow != null) return; if (s == null) { r.say("This phone reports no gyro"); return; } gyroRow = r; gyroN = 0; Arrays.fill(sum, 0); Arrays.fill(sq, 0); r.say("Do not touch the phone…"); h.postDelayed(() -> { if (gyroRow != null) m.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME); }, 1000); h.postDelayed(gyroEnd, 6000); }
    @Override public void onSensorChanged(SensorEvent e) { gyroN++; for (int i = 0; i < 3; i++) { double v = Math.toDegrees(e.values[i]); sum[i] += v; sq[i] += v * v; } }
    @Override public void onAccuracyChanged(Sensor s, int a) {}
    private void stopGyro() { h.removeCallbacks(gyroEnd); getSystemService(SensorManager.class).unregisterListener(this); if (gyroRow != null) gyroRow.say("Stopped. Tap to try again."); gyroRow = null; }
    private final Runnable gyroEnd = () -> { GameUiKit.Row r = gyroRow; gyroRow = null; stopGyro(); if (r == null) return; if (gyroN < 20) { r.say("The gyro gave no values"); return; }
        double bias = 0, spread = 0; for (int i = 0; i < 3; i++) { double m = sum[i] / gyroN; bias += m * m; spread = Math.max(spread, Math.sqrt(Math.max(0, sq[i] / gyroN - m * m))); } bias = Math.sqrt(bias); String good = GameUi.opt(this, null, "ui_gyro", ""); double old = -1; try { old = Double.parseDouble(good); } catch (NumberFormatException e) { /* first check */ }
        r.say(GameUiLogic.gyro(bias, spread, old)); if (spread <= 1.5 && bias <= 2 && (old < 0 || bias < old)) g.set(null, "ui_gyro", String.format(Locale.ROOT, "%.3f", bias)); };
}
