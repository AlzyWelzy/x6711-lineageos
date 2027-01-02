package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.media.AudioManager;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.*;
/**
 * Everything drawn over a running game: handle, panel, meter, one-line messages, palm guard, wipe pause and waiting screen.
 * The game keeps every touch outside the handle (16 x 88 dp). Nothing here ever creates a touch.
 * Windows that let touches through stay below 80% opacity: Android would otherwise block the game's touches under them.
 */
final class GameUiPanel {
    private static final int THROUGH = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
    final GameUi ui; final App app; final GameEngine game; final String pkg; private final Handler h; private final Context c; private final WindowManager wm; private final GameUiKit k; private final AudioManager am;
    private final Set<View> open = new LinkedHashSet<>(); private View handle, line, palmL, palmR, cover, micSign; private TextView meter; private FrameLayout sheet; private LinearLayout page; private ScrollView scroll;
    private String show = "panel"; private boolean watching, visible; private int orientation = -1; private float bright = -1; private String sub = "";
    private TextView nFps, nTemp, nBatt, nPing, nLeft; private GameEngineApi.Status last; private final CheckLogic.Cap cap = new CheckLogic.Cap(); private int limit;
    private final Runnable lineOff = () -> { drop(line); line = null; }, dim = () -> { if (handle != null) handle.animate().alpha(0.45f).setDuration(400); };
    private final ComponentCallbacks turned = new ComponentCallbacks() { @Override public void onConfigurationChanged(android.content.res.Configuration n) { h.post(() -> Features.safe("turned", GameUiPanel.this::place)); } @Override public void onLowMemory() {} };

    GameUiPanel(GameUi ui, String pkg) {
        this.ui = ui; this.pkg = pkg; app = ui.app; game = ui.game; h = ui.h; am = app.getSystemService(AudioManager.class);
        c = new ContextThemeWrapper(app.createWindowContext(app.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null), android.R.style.Theme_DeviceDefault);
        wm = c.getSystemService(WindowManager.class); k = new GameUiKit(c, true);
        String t = opt("ui_turn", ""); if (!t.isEmpty()) try { orientation = Integer.parseInt(t); } catch (NumberFormatException e) { /* not locked */ } }
    private String opt(String key, String std) { return GameUi.opt(app, pkg, key, std); }
    private static String all(Context c, String key, String std) { return GameUi.opt(c, null, key, std); }
    private boolean right() { return !all(app, "ui_side", "right").equals("left"); }

    // ---- windows ----
    static WindowManager.LayoutParams params(int w, int hh, int gravity, int flags) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, hh, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, THROUGH | flags, PixelFormat.TRANSLUCENT);
        p.gravity = gravity; p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS; p.setFitInsetsTypes(0); p.setTitle("Game panel"); return p; }
    private void put(View v, WindowManager.LayoutParams p) { try { wm.addView(v, p); open.add(v); } catch (RuntimeException e) { android.util.Log.e(GameUi.TAG, "window", e); } }
    private void drop(View v) { if (v != null && open.remove(v)) try { wm.removeViewImmediate(v); } catch (RuntimeException e) { android.util.Log.e(GameUi.TAG, "window", e); } }
    boolean shown() { return visible; }
    boolean sheetOpen() { return sheet != null; }

    /** what = panel, meter, both. Called again whenever the game comes back to the front. */
    void show(String what) {
        if (visible && what.equals(show)) return; if (visible) hide();
        visible = true; show = what; c.registerComponentCallbacks(turned);
        if (!what.equals("meter")) handle(); if (!what.equals("panel")) meter(); palms(); anchor(); sign(GameMore.it != null && GameMore.it.mic.sign()); watch(); }
    /** The game is not in front: no window, no timer that draws, no measuring. */
    void hide() {
        if (!visible) return; keepNote(); visible = false; c.unregisterComponentCallbacks(turned); h.removeCallbacks(dim); h.removeCallbacks(lineOff); h.removeCallbacks(uncover); h.removeCallbacks(waitTick);
        if (scroll != null) scroll.animate().cancel(); for (View v : new ArrayList<>(open)) drop(v); handle = line = palmL = palmR = cover = micSign = null; meter = null; sheet = null; scroll = null; page = null; sub = ""; watch(); }
    void close() { hide(); }
    private void watch() { boolean w = visible && (sheet != null || meter != null); if (w != watching) { watching = w; game.watching(w); } }
    private void place() {
        if (!visible) return; if (handle != null) { WindowManager.LayoutParams p = (WindowManager.LayoutParams) handle.getLayoutParams(); p.y = handleY(); wm.updateViewLayout(handle, p); }
        if (sheet != null) { closeSheet(); } }
    /** Orientation and brightness hang on one of our own windows. They end by themselves with that window, even after a crash; no phone setting is touched. */
    private void anchor() {
        View v = handle != null ? handle : meter; if (v == null || !open.contains(v)) return; WindowManager.LayoutParams p = (WindowManager.LayoutParams) v.getLayoutParams();
        p.screenOrientation = orientation; p.screenBrightness = bright; wm.updateViewLayout(v, p); }

    // ---- handle ----
    private int handleY() { int y = 30; try { y = Integer.parseInt(all(app, "ui_height", "30")); } catch (NumberFormatException e) { /* standard */ } int full = wm.getCurrentWindowMetrics().getBounds().height(); return Math.max(0, (full - k.px(88)) * Math.max(0, Math.min(100, y)) / 100); }
    private void handle() {
        final boolean r = right(); final int w = k.px(16), hh = k.px(88);
        handle = new View(c) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); private float x0, y0; private boolean done;
            @Override protected void onDraw(Canvas g) { float a = r ? getWidth() - k.px(7) : k.px(3), t = k.px(14); p.setColor(0x66000000); g.drawRoundRect(a - k.d, t - k.d, a + k.px(4) + k.d, getHeight() - t + k.d, k.px(3), k.px(3), p); p.setColor(0xE6FFFFFF); g.drawRoundRect(a, t, a + k.px(4), getHeight() - t, k.px(2), k.px(2), p); }
            @Override protected void onLayout(boolean ch, int l, int t, int rr, int b) { setSystemGestureExclusionRects(Collections.singletonList(new Rect(0, 0, getWidth(), getHeight()))); }
            /** Only a clear swipe away from the edge opens the panel. A tap does nothing. */
            @Override public boolean onTouchEvent(MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: x0 = e.getRawX(); y0 = e.getRawY(); done = false; animate().alpha(1f).setDuration(80); return true;
                    case MotionEvent.ACTION_MOVE: float in = (e.getRawX() - x0) * (r ? -1 : 1); if (!done && in > k.px(28) && in > Math.abs(e.getRawY() - y0)) { done = true; Features.safe("panel", GameUiPanel.this::openSheet); } return true;
                    default: h.removeCallbacks(dim); h.postDelayed(dim, 1500); return true; } }
            @Override public boolean performAccessibilityAction(int a, Bundle b) { if (a == android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) { openSheet(); return true; } return super.performAccessibilityAction(a, b); } };
        handle.setContentDescription("Game panel"); handle.setClickable(true); WindowManager.LayoutParams p = params(w, hh, Gravity.TOP | (r ? Gravity.RIGHT : Gravity.LEFT), WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL); p.y = handleY(); put(handle, p); h.postDelayed(dim, 3000); }

    // ---- meter ----
    private void meter() {
        meter = k.label("", 12, GameUiKit.LABEL, 0xFFFFFFFF); meter.setVisibility(View.INVISIBLE); meter.setSingleLine(); meter.setFontFeatureSettings("tnum"); meter.setPadding(k.px(8), k.px(3), k.px(8), k.px(3)); meter.setBackground(k.box(0xB0000000, 10, 10)); meter.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        String pos = all(app, "ui_meterpos", "tl"); WindowManager.LayoutParams p = params(-2, -2, (pos.startsWith("b") ? Gravity.BOTTOM : Gravity.TOP) | (pos.endsWith("r") ? Gravity.RIGHT : Gravity.LEFT), WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        p.alpha = 0.75f; p.x = k.px(40); p.y = k.px(4); put(meter, p); numbers(game.status()); }
    void numbers(GameEngineApi.Status s) {
        last = s; limit = cap.add(s.fps, s.hz); if (meter != null) { String t = GameUiLogic.meter(s); if (!t.contentEquals(meter.getText())) { meter.setText(t); meter.setVisibility(t.isEmpty() ? View.INVISIBLE : View.VISIBLE); } }
        if (sheet == null || nFps == null) return;
        set(nFps, GameUiLogic.num(s.fps, "")); set(nTemp, GameUiLogic.deg(GameUiLogic.warm(s))); set(nBatt, GameUiLogic.num(s.batteryPercent, "%")); set(nPing, GameUiLogic.num(s.pingMs, "")); nTemp.setTextColor(s.throttle >= 2 ? k.error : k.text); String t = s.throttle >= 2 ? "Hot: the phone is slowing itself down." : s.plugged ? s.directPower ? "Direct power: the battery rests." : "Charging" : GameUiLogic.left(game.minutesLeft(), game.matchesLeft()); if (!s.test.isEmpty()) t += (t.isEmpty() ? "" : "\n") + "Best-setting test" + (s.test.contains("/") ? s.test.substring(4) : "") + ": waits while the panel is open."; if (limit > 0) t += (t.isEmpty() ? "" : "\n") + "The game itself stops at " + limit + " frames. Look for a frame rate setting in the game."; set(nLeft, t); nLeft.setVisibility(t.isEmpty() ? View.GONE : View.VISIBLE); }
    private static void set(TextView v, String t) { if (!t.contentEquals(v.getText())) v.setText(t); }

    // ---- one-line message: never touchable, gone after 3.5 seconds ----
    void say(String text) {
        if (!visible) return; h.removeCallbacks(lineOff); drop(line); TextView t = k.label(text, 14, GameUiKit.LABEL, 0xFFFFFFFF); t.setGravity(Gravity.CENTER); t.setMaxWidth(k.px(440)); t.setPadding(k.px(18), k.px(9), k.px(18), k.px(9)); t.setBackground(k.box(0xF0202020, 20, 20)); t.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        WindowManager.LayoutParams p = params(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE); p.alpha = 0.78f; p.y = k.px(36); line = t; put(t, p); h.postDelayed(lineOff, 3500); }

    /** Stays while our microphone switch is off. Never touchable. */
    void sign(boolean on) {
        drop(micSign); micSign = null; if (!on || !visible) return; ImageView v = k.icon(R.drawable.gameui_micoff, 0xFFFFFFFF, 26, 18); v.setBackground(k.box(0xE0B3261E, 13, 13)); v.setContentDescription("Microphone off"); WindowManager.LayoutParams p = params(k.px(26), k.px(26), Gravity.TOP | Gravity.CENTER_HORIZONTAL, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE); p.alpha = 0.75f; p.y = k.px(4); micSign = v; put(v, p); }

    // ---- palm guard: two small strips in the lower corners that swallow a resting palm ----
    private void palms() {
        String s = opt("ui_palm", "off"); if (s.equals("off") || show.equals("meter")) return; int w = k.px(s.equals("large") ? 34 : 20), hh = k.px(s.equals("large") ? 130 : 80);
        for (int i = 0; i < 2; i++) { View v = new View(c); v.setBackground(k.box(0x40FFFFFF, 6, 6)); v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); v.setOnTouchListener((x, e) -> true); put(v, params(w, hh, Gravity.BOTTOM | (i == 0 ? Gravity.LEFT : Gravity.RIGHT), WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)); if (i == 0) palmL = v; else palmR = v; v.animate().alpha(0f).setStartDelay(2500).setDuration(500); } }

    // ---- the panel ----
    void openSheet() {
        if (sheet != null || !visible) return; if (cover != null) return; final boolean r = right(); boolean wide = c.getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        sheet = new FrameLayout(c); sheet.setBackgroundColor(0x59000000); sheet.setOnClickListener(v -> closeSheet()); sheet.setContentDescription("Close the panel");
        scroll = new ScrollView(c) { @Override public boolean dispatchKeyEvent(KeyEvent e) { if (e.getKeyCode() == KeyEvent.KEYCODE_BACK && e.getAction() == KeyEvent.ACTION_UP) { main(); return true; } return super.dispatchKeyEvent(e); } };
        scroll.setBackground(k.box(k.page, 28, 28)); scroll.setClipToOutline(true); scroll.setVerticalScrollBarEnabled(false); scroll.setClickable(true); page = k.line(true); page.setPadding(k.px(16), k.px(14), k.px(16), k.px(16)); scroll.addView(page);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(k.px(wide ? 412 : 336), -2, Gravity.CENTER_VERTICAL | (r ? Gravity.RIGHT : Gravity.LEFT)); sheet.addView(scroll, p);
        sheet.setOnApplyWindowInsetsListener((v, i) -> { Insets s = i.getInsets(WindowInsets.Type.displayCutout() | WindowInsets.Type.ime()); v.setPadding(s.left + k.px(12), s.top + k.px(12), s.right + k.px(12), s.bottom + k.px(12)); return i; }); sheet.setPadding(k.px(12), k.px(12), k.px(12), k.px(12));
        Features.safe("best setting", game.best::panel); main(); put(sheet, params(-1, -1, Gravity.FILL, 0)); GameMore.panelOpened(); scroll.setTranslationX(k.px(r ? 80 : -80)); scroll.setAlpha(0f); scroll.animate().translationX(0).alpha(1f).setDuration(180).setInterpolator(new android.view.animation.DecelerateInterpolator()); watch(); numbers(game.status()); }
    void closeSheet() { if (sheet == null) return; keyboard(false); View s = sheet; sheet = null; scroll = null; page = null; nFps = null; sub = ""; drop(s); watch(); }
    private void head(String title) { sub = title; page.removeAllViews(); nFps = null; scroll.scrollTo(0, 0); LinearLayout l = k.line(false); l.addView(k.round(R.drawable.gameui_back, "Back", this::main)); TextView t = k.label(title, 18, GameUiKit.TITLE, k.text); t.setPadding(k.px(14), 0, 0, 0); t.setAccessibilityHeading(true); l.addView(t, GameUiKit.share()); page.addView(l); }
    private TextView stat(LinearLayout l, String name) { LinearLayout b = k.line(true); b.setGravity(Gravity.CENTER_HORIZONTAL); TextView v = k.label("–", 22, GameUiKit.BIG, k.text), n = k.label(name, 12, GameUiKit.SMALL, k.soft); n.setGravity(Gravity.CENTER); v.setFontFeatureSettings("tnum"); v.setGravity(Gravity.CENTER); b.addView(v); b.addView(n); l.addView(b, GameUiKit.share()); return v; }
    void main() {
        if (sheet == null) return; keyboard(false); sub = ""; page.removeAllViews(); scroll.scrollTo(0, 0);
        LinearLayout s = k.line(false); nFps = stat(s, "Frames"); nTemp = stat(s, "Heat"); nBatt = stat(s, "Battery"); nPing = stat(s, "Ping, ms"); page.addView(s);
        nLeft = k.label("", 14, GameUiKit.SMALL, k.soft); nLeft.setGravity(Gravity.CENTER); nLeft.setPadding(0, k.px(4), 0, 0); page.addView(nLeft);
        final String[] lv = {"long", "balanced", "max"}; String now = game.status().level; if (now == null || now.isEmpty()) now = opt("level", "balanced");
        LinearLayout c3 = k.choices(new String[]{"Long play", "Balanced", "Maximum"}, Arrays.asList(lv).indexOf(now), i -> game.live("level", lv[i])); LinearLayout.LayoutParams p = GameUiKit.wide(-2); p.topMargin = k.px(12); page.addView(c3, p);
        tiles(); if (last != null) numbers(last);
        page.addView(slider("Volume", R.drawable.gameui_vol, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC), am.getStreamVolume(AudioManager.STREAM_MUSIC), v -> am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)));
        page.addView(GameMusic.row(this, k));
        page.addView(slider("Brightness", R.drawable.gameui_bright, 100, Math.round((bright >= 0 ? bright : nowBright()) * 100), v -> { bright = Math.max(0.02f, v / 100f); anchor(); }));
        LinearLayout e = k.line(false); p = GameUiKit.share(); e.addView(k.pill("Game settings", false, () -> { closeSheet(); app.startActivity(new Intent(app, GameUiPage.class).putExtra("screen", "game").putExtra("pkg", pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK)); }), p);
        if (!opt("gestures", "off").equals("off")) { p = GameUiKit.share(); p.setMarginStart(k.px(8)); e.addView(k.pill("Leave the game", false, () -> { closeSheet(); game.unlock(); say("Gestures work for 15 seconds"); }), p); }
        p = GameUiKit.wide(-2); p.topMargin = k.px(12); page.addView(e, p); }
    private float nowBright() { return Math.max(0, Settings.System.getInt(app.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128) - 1) / 254f; }
    private View slider(String name, int icon, int max, int now, java.util.function.IntConsumer set) { LinearLayout l = k.line(false); l.addView(k.icon(icon, k.soft, 40, 22)); l.addView(k.new Slider(max, now, 14, name, set), GameUiKit.share()); LinearLayout.LayoutParams p = GameUiKit.wide(-2); p.topMargin = k.px(6); l.setLayoutParams(p); return l; }

    private LinearLayout grid; private int cell;
    private void tiles() {
        int cols = c.getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ? 5 : 4; grid = k.line(true); grid.setPadding(0, k.px(12), 0, k.px(4)); page.addView(grid); cell = 0;
        boolean rec = GameUiRecorder.running("record"), rep = GameUiRecorder.running("replay");
        tile(cols, R.drawable.gameui_quiet, "Quiet", opt("quiet", "false").equals("true") != flipped.contains("quiet"), () -> flip("quiet", "Notifications wait until after the game", "Notifications may appear again"));
        tile(cols, R.drawable.gameui_shot, "Picture", false, () -> { closeSheet(); GameUiShot.take(this); });
        tile(cols, R.drawable.gameui_rec, rec ? "Stop video" : "Video", rec, () -> { closeSheet(); if (rec) GameUiRecorder.stop(app); else GameUiRecorder.ask(app, "record"); });
        tile(cols, R.drawable.gameui_history, rep ? "Save 30 s" : "Last 30 s", rep, () -> { closeSheet(); if (rep) { GameUiRecorder.save(app); say("Saving the last 30 seconds"); } else { GameUiRecorder.ask(app, "replay"); } });
        tile(cols, R.drawable.gameui_bolt, "Direct power", opt("direct", "false").equals("true") != flipped.contains("direct"), () -> flip("direct", "On the charger the battery now rests", "Direct power is off"));
        tile(cols, R.drawable.gameui_bright, "Lock light", bright >= 0, () -> { bright = bright >= 0 ? -1 : nowBright(); anchor(); main(); });
        tile(cols, R.drawable.gameui_lock, "Lock turning", orientation >= 0, () -> { orientation = orientation >= 0 ? -1 : fixed(false); saveTurn(); anchor(); main(); });
        tile(cols, R.drawable.gameui_rotate, "Turn round", false, () -> { orientation = fixed(true); saveTurn(); closeSheet(); anchor(); });
        tile(cols, R.drawable.gameui_voice, "Sound", false, this::sound);
        tile(cols, R.drawable.gameui_micoff, "Mic off", GameMore.it != null && GameMore.it.mic.isOff(), () -> { GameMore.it.mic.toggle(); main(); });
        tile(cols, R.drawable.gameui_apps, "Apps", false, this::chat);
        tile(cols, R.drawable.gameui_clock, GameUiTimer.on() ? "Timer on" : "Timer", GameUiTimer.on(), this::timer);
        tile(cols, R.drawable.gameui_notes, "Notes", false, this::notes);
        tile(cols, R.drawable.gameui_water, "Wipe screen", false, () -> { closeSheet(); wipe(); });
        tile(cols, R.drawable.gameui_dark, "Dark cover", false, () -> { closeSheet(); waiting(); });
        tile(cols, R.drawable.gameui_net, "Meter", meter != null, () -> { if (meter != null) { drop(meter); meter = null; } else meter(); anchor(); watch(); main(); });
        while (cell % cols != 0) { ((LinearLayout) grid.getChildAt(grid.getChildCount() - 1)).addView(new Space(c), GameUiKit.share()); cell++; } }
    private void tile(int cols, int icon, String name, boolean on, Runnable click) {
        if (cell++ % cols == 0) { LinearLayout r = k.line(false); r.setGravity(Gravity.TOP); grid.addView(r); }
        LinearLayout b = k.line(true); b.setGravity(Gravity.CENTER_HORIZONTAL); b.setPadding(0, k.px(5), 0, k.px(5)); ImageView i = k.icon(icon, on ? k.onAccent : k.text, 48, 24); i.setBackground(k.box(on ? k.accent : k.raised, on ? 16 : 24, on ? 16 : 24)); b.addView(i);
        TextView t = k.label(name, 12, GameUiKit.SMALL, k.text); t.setGravity(Gravity.CENTER); t.setSingleLine(); t.setPadding(0, k.px(4), 0, 0); b.addView(t); b.setContentDescription(name); b.setBackground(k.touch(0, 12, 12)); b.setOnClickListener(v -> Features.safe(name, click)); GameUiKit.role(b, Button.class.getName(), on ? "On" : null); ((LinearLayout) grid.getChildAt(grid.getChildCount() - 1)).addView(b, GameUiKit.share()); }
    /** Switches changed only for this session. */
    private final Set<String> flipped = new HashSet<>();
    private void flip(String key, String yes, String no) { boolean on = opt(key, "false").equals("true") == flipped.contains(key); if (!flipped.remove(key)) flipped.add(key); game.live(key, String.valueOf(on)); main(); say(on ? yes : no); }

    /** The present position as a fixed one, or the opposite one. */
    private int fixed(boolean other) { int r = c.getDisplay().getRotation(); if (other) r = (r + 2) % 4; return new int[]{android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT, android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE}[r]; }
    private void saveTurn() { game.set(pkg, "ui_turn", orientation < 0 ? "" : String.valueOf(orientation)); }

    // ---- sound ----
    private void sound() {
        head("Sound"); volume("All media", AudioManager.STREAM_MUSIC); app("This game", pkg); volume("Voice chat and calls", AudioManager.STREAM_VOICE_CALL);
        for (String p : GameUiSound.playing(app)) if (!p.equals(pkg)) app(GameUi.name(app, p), p);
        k.new Group(page, null).toggle("Clearer steps and voices", "Switch it on and off to hear the difference", opt("ui_steps", "false").equals("true"), on -> { game.set(pkg, "ui_steps", String.valueOf(on)); GameUi.steps(app, pkg); });
        int b = 0; try { b = Integer.parseInt(opt("ui_balance", "0")); } catch (NumberFormatException e) { /* middle */ }
        group("Left and right", R.drawable.gameui_vol, 200, b + 100, v -> { game.set(pkg, "ui_balance", String.valueOf(Math.abs(v - 100) < 8 ? 0 : v - 100)); GameUi.balance(app, pkg); });
        note("Left and right: if your hand covers one speaker, move the sound to the other side. Hearing directions gets harder then."); }
    private void volume(String name, int stream) { int lo = am.getStreamMinVolume(stream); group(name, stream == AudioManager.STREAM_MUSIC ? R.drawable.gameui_vol : R.drawable.gameui_voice, am.getStreamMaxVolume(stream) - lo, am.getStreamVolume(stream) - lo, v -> am.setStreamVolume(stream, v + lo, 0)); }
    /** The volume-per-app feature reads vol_<package>; 100 = not changed. The game keeps its own value, other apps get theirs back after the game. */
    private void app(String name, String p) { group(name, p.equals(pkg) ? R.drawable.gameui_game : R.drawable.gameui_music, 100, app.prefs.getInt("vol_" + p, 100), v -> { if (!p.equals(pkg)) AppVolume.lend(app.prefs, p, v); else if (v >= 100) app.prefs.edit().remove("vol_" + p).apply(); else app.prefs.edit().putInt("vol_" + p, v).apply(); }); }
    private void group(String name, int icon, int max, int now, java.util.function.IntConsumer set) { TextView t = k.label(name, 14, GameUiKit.LABEL, k.soft); t.setPadding(k.px(8), k.px(12), 0, 0); page.addView(t); page.addView(slider(name, icon, max, now, set)); }
    private void note(String s) { TextView t = k.label(s, 14, GameUiKit.SMALL, k.soft); t.setPadding(k.px(8), k.px(12), k.px(8), k.px(4)); page.addView(t); }

    // ---- chat and other apps in a floating window ----
    private void chat() {
        head("Apps over the game"); List<String> l = GameUiFloat.chats(app, opt("chatapps", "")), own = GameFloats.chosen(app); own.removeAll(l); floats(k.new Group(page, null), l); GameUiKit.Group g = k.new Group(page, l.isEmpty() ? null : "Your apps"); floats(g, own);
        g.row(own.isEmpty() ? "Choose apps" : "Choose other apps", own.isEmpty() ? "Up to six" : null, () -> { closeSheet(); app.startActivity(new Intent(app, GameUiPage.class).putExtra("screen", "floats").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK)); }).sign(R.drawable.gameui_settings);
        note("Opens as a bubble you can move and close. The game stays visible behind it, but some games pause." + (opt("quietnet", "false").equals("true") ? " On mobile data other apps wait now, also in the small window, except the ones you let stay connected." : "")); }
    private void floats(GameUiKit.Group g, List<String> l) { for (String p : l) g.row(GameUi.name(app, p), null, () -> { closeSheet(); String no = GameFloats.open(app, p); if (no != null) say(no); }).pic(GameUi.icon(app, p)); }

    // ---- timer ----
    private void timer() {
        head("Timer"); GameUiKit.Group g = k.new Group(page, null);
        if (GameUiTimer.on()) g.row("Stop the timer", "Rings in " + GameUiLogic.clock(GameUiTimer.left()), () -> { GameUiTimer.stop(app); main(); });
        for (int m : new int[]{1, 3, 5, 10, 30}) g.row(m + (m == 1 ? " minute" : " minutes"), null, () -> { GameUiTimer.start(app, m); closeSheet(); say("Timer: " + m + " min"); });
        GameUiKit.Group p = k.new Group(page, "Play only until"); for (int m : new int[]{30, 60, 90, 0}) p.row(m == 0 ? "No end" : m + " more minutes", null, () -> { game.live("plan", String.valueOf(GameUiLogic.plan(game.status().playedMs, m))); closeSheet(); say(m == 0 ? "No end planned" : "You get one quiet reminder in " + m + " min"); }); }

    // ---- notes ----
    private EditText notes;
    private void notes() {
        head("Notes"); notes = new EditText(c); notes.setText(opt("ui_note", "")); notes.setHint("Only for this game"); notes.setTextColor(k.text); notes.setHintTextColor(k.soft); notes.setTextSize(16); notes.setGravity(Gravity.TOP); notes.setMinLines(3); notes.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); notes.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI | android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN);
        notes.setBackground(k.box(k.card, 20, 20)); notes.setPadding(k.px(16), k.px(14), k.px(16), k.px(14)); LinearLayout.LayoutParams p = GameUiKit.wide(-2); p.topMargin = k.px(12); page.addView(notes, p); keyboard(true); }
    private void keepNote() { if (notes == null) return; String n = notes.getText().toString(); notes = null; game.set(pkg, "ui_note", n.length() > 8000 ? n.substring(0, 8000) : n); }
    /** The panel takes the keyboard only while notes are open. */
    private void keyboard(boolean on) {
        if (!on && notes == null) return; if (!on) { c.getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(notes.getWindowToken(), 0); keepNote(); }
        if (sheet == null || !open.contains(sheet)) return; WindowManager.LayoutParams p = (WindowManager.LayoutParams) sheet.getLayoutParams(); int f = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE; p.flags = on ? p.flags & ~f : p.flags | f; wm.updateViewLayout(sheet, p); if (on) notes.requestFocus(); }

    // ---- wipe pause: exactly five seconds without touches ----
    private long coverEnd; private final Runnable uncover = this::wipeTick;
    void wipe() {
        if (cover != null || !visible) return; TextView t = k.label("", 28, GameUiKit.BIG, 0xFFFFFFFF); t.setGravity(Gravity.CENTER); t.setBackgroundColor(0x99000000); t.setOnTouchListener((v, e) -> true); cover = t; coverEnd = SystemClock.uptimeMillis() + 5000; put(t, params(-1, -1, Gravity.FILL, 0)); wipeTick(); }
    private void wipeTick() { long left = coverEnd - SystemClock.uptimeMillis(); if (cover == null) return; if (left <= 0) { drop(cover); cover = null; return; } ((TextView) cover).setText("Wipe the screen now\n" + (left + 999) / 1000); h.postDelayed(uncover, Math.min(left, (left - 1) % 1000 + 1)); }

    // ---- waiting screen: black, darkest light, 60 Hz; the game keeps running ----
    private final Runnable waitTick = this::waitTick;
    void waiting() {
        if (cover != null || !visible) return; TextView t = k.label("", 16, GameUiKit.SMALL, 0xFF8A8A8A); t.setGravity(Gravity.CENTER); t.setBackgroundColor(0xFF000000); cover = t;
        GestureDetector g = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() { @Override public boolean onDown(MotionEvent e) { return true; } @Override public boolean onDoubleTap(MotionEvent e) { h.removeCallbacks(waitTick); drop(cover); cover = null; return true; } }, h); t.setOnTouchListener((v, e) -> { g.onTouchEvent(e); return true; });
        WindowManager.LayoutParams p = params(-1, -1, Gravity.FILL, WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); p.screenBrightness = 0.01f; p.preferredRefreshRate = 60f; put(t, p); waitTick(); }
    private void waitTick() { if (cover == null) return; GameEngineApi.Status s = game.status(); ((TextView) cover).setText(android.text.format.DateFormat.getTimeFormat(app).format(new Date()) + "    " + GameUiLogic.num(s.batteryPercent, "%") + "    " + GameUiLogic.deg(GameUiLogic.warm(s)) + "\n\nThe game keeps running. Tap twice to return."); h.postDelayed(waitTick, 60000); }

    /** For a clean picture: nothing of ours is drawn for a moment. The windows stay, so that a locked position does not turn. */
    void blank(boolean on) { h.removeCallbacks(lineOff); drop(line); line = null; for (View v : new View[]{handle, meter, micSign}) if (v != null) { v.animate().cancel(); v.setAlpha(on ? 0f : 1f); } if (!on) h.postDelayed(dim, 1500); }
}
