package org.x6711.extras;
import android.app.*;
import android.bluetooth.*;
import android.content.Intent;
import android.os.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;
/** Settings > Connected devices > Touchpad and keyboard for a computer. Leaving this page, also by switching the screen off or taking a call, ends the connection and the process. */
public class PadPage extends Activity {
    static Runnable end = () -> android.os.Process.killProcess(android.os.Process.myPid()); private static int pages;
    private static final Object[][] KEYS = {{"Ctrl", -PadKeys.CTRL}, {"Alt", -PadKeys.ALT}, {"Win", -PadKeys.WIN}, {"Shift", -PadKeys.SHIFT}, {"Esc", PadKeys.ESC}, {"Tab", PadKeys.TAB}, {"\u2190", PadKeys.LEFT, "Left"}, {"\u2191", PadKeys.UP, "Up"}, {"\u2193", PadKeys.DOWN, "Down"}, {"\u2192", PadKeys.RIGHT, "Right"}, {"Del", PadKeys.DELETE}, {"Home", PadKeys.HOME}, {"End", PadKeys.END}, {"Page \u2191", PadKeys.UP_PAGE, "Page up"}, {"Page \u2193", PadKeys.DOWN_PAGE, "Page down"}};
    private Ui ui; PadLink link; PadView pad; private TextView line; private int mod; private final List<TextView> mods = new ArrayList<>(); private boolean shown;
    @Override protected void onCreate(Bundle b) { super.onCreate(b); pages++; ui = new Ui(this, "Touchpad and keyboard"); link = new PadLink(this, this::draw); getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); list(); }
    @Override protected void onStart() { super.onStart(); link.open(); }
    @Override protected void onStop() { super.onStop(); link.close(); finish(); }
    @Override protected void onDestroy() { super.onDestroy(); link.close(); pages--; new Handler(Looper.getMainLooper()).postDelayed(() -> { if (pages == 0) end.run(); }, 500); }   // the last words to Bluetooth go out first
    private void list() { pad = null; mods.clear(); mod = 0; shown = false; ui.list(null, null); }

    private void draw() {
        if (isFinishing()) return; if (link.state == PadLink.ON) { if (pad == null) pad(); return; } if (pad != null) { getSystemService(InputMethodManager.class).hideSoftInputFromWindow(pad.getWindowToken(), 0); list(); }
        List<Ui.Item> l = new ArrayList<>(); String s = link.said; l.add(Ui.note("Use the phone as a wireless mouse and keyboard, for example from the sofa or for a presentation. Nothing has to be installed on the computer. The connection ends as soon as you leave this page."));
        if (!s.isEmpty()) l.add(Ui.note(s));
        switch (link.state) {
            case PadLink.OFF: l.add(Ui.row("Switch Bluetooth on", "It is off at the moment", () -> startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)))); break;
            case PadLink.CALLING: l.add(Ui.row("Connecting to " + link.partner() + "\u2026", "This can take up to 20 seconds", null)); break;
            case PadLink.LIST: List<BluetoothDevice> c = link.computers(); if (!c.isEmpty()) l.add(Ui.header("Paired computers")); for (BluetoothDevice d : c) l.add(Ui.row(PadLink.name(d), "Tap to connect", () -> link.call(d)));
                l.add(Ui.header("Another computer")); l.add(link.adding ? Ui.row("The phone can be found now", "On the computer open the Bluetooth settings, choose \"Add device\" and pick this phone. Compare the number and confirm on both. It can be found for two minutes at most.", null) : Ui.row("Add a computer", "Makes the phone visible for two minutes", () -> { link.visible(true); link.said = ""; draw(); })); break; }
        if (link.state != PadLink.NONE) { l.add(Ui.header("Keyboard")); int i = Math.max(0, Arrays.asList(PadKeys.ID).indexOf(link.p.getString("layout", "us"))); l.add(Ui.row("Layout of the computer", PadKeys.NAME[i] + ". It must be the one that is set on the computer, otherwise some signs come out wrong.", () -> new AlertDialog.Builder(this).setTitle("Layout of the computer").setSingleChoiceItems(PadKeys.NAME, i, (x, n) -> { link.p.edit().putString("layout", PadKeys.ID[n]).apply(); x.dismiss(); draw(); }).setNegativeButton(android.R.string.cancel, null).show())); }
        ui.show(l, ""); }

    private TextView button(String s, String name) { TextView t = ui.label(s, 14, "variable-label-large", Ui.text(this)); t.setGravity(Gravity.CENTER); t.setMinHeight(ui.px(48)); t.setMinWidth(ui.px(56)); t.setPadding(ui.px(14), 0, ui.px(14), 0); t.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33888888), ui.box(Ui.raised(this), 16), null)); t.setContentDescription(name); t.setClickable(true); return t; }
    private void pad() {
        LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL); v.setPadding(ui.px(16), 0, ui.px(16), ui.px(8)); line = ui.label("", 14, "variable-body-medium", Ui.soft(this)); line.setPadding(ui.px(8), 0, ui.px(8), ui.px(8)); line.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); say(null); v.addView(line);
        pad = new PadView(this, link, this::type, this::key); pad.setBackground(ui.box(Ui.card(this), 20)); FrameLayout f = new FrameLayout(this); f.addView(pad, -1, -1); TextView t = ui.label("One finger moves, a tap clicks\nTwo fingers scroll, a tap with two is the right button\nTap, then touch again and move: drag", 14, "variable-body-medium", Ui.soft(this)); t.setGravity(Gravity.CENTER); t.setPadding(ui.px(24), 0, ui.px(24), 0); f.addView(t, -1, -1); v.addView(f, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout b = new LinearLayout(this); b.setPadding(0, ui.px(8), 0, 0); for (int i = 1; i <= 2; i++) { int n = i; TextView x = button(i == 1 ? "Left" : "Right", i == 1 ? "Left mouse button" : "Right mouse button"); x.setOnTouchListener((w, e) -> { int a = e.getActionMasked(); if (a == MotionEvent.ACTION_DOWN) { w.setPressed(true); link.press(n, true); } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { w.setPressed(false); link.press(n, false); } return true; }); x.setOnClickListener(w -> link.click(n)); LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(0, ui.px(56), 1); if (i == 2) q.setMarginStart(ui.px(8)); b.addView(x, q); } v.addView(b);
        LinearLayout k = new LinearLayout(this); for (Object[] o : KEYS) { int c = (Integer) o[1]; TextView x = button((String) o[0], (String) o[o.length - 1 < 2 ? 0 : 2]); if (c < 0) { x.setTag(-c); mods.add(x); } x.setOnClickListener(w -> { if (c < 0) { mod ^= -c; mods(); } else key(c); }); LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(-2, ui.px(48)); q.setMarginEnd(ui.px(6)); k.addView(x, q); }
        HorizontalScrollView s = new HorizontalScrollView(this); s.setHorizontalScrollBarEnabled(false); s.addView(k); LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(-1, -2); q.setMargins(0, ui.px(8), 0, ui.px(8)); v.addView(s, q); v.addView(ui.pill("Keyboard", () -> { pad.requestFocus(); InputMethodManager m = getSystemService(InputMethodManager.class); shown = pad.getRootWindowInsets() != null && pad.getRootWindowInsets().isVisible(WindowInsets.Type.ime()); if (shown) m.hideSoftInputFromWindow(pad.getWindowToken(), 0); else m.showSoftInput(pad, 0); }), -1, -2);
        v.setOnApplyWindowInsetsListener((w, i) -> i); ui.body.removeAllViews(); ui.body.addView(v); int low = getWindow().getDecorView().getRootWindowInsets() == null ? 0 : getWindow().getDecorView().getRootWindowInsets().getInsets(WindowInsets.Type.navigationBars()).bottom; v.setPadding(ui.px(16), 0, ui.px(16), ui.px(8) + low); pad.requestFocus(); }
    private void say(String no) { line.setText(no == null || no.isEmpty() ? "Connected to " + link.partner() : "This keyboard layout cannot type: " + no); }
    private void mods() { for (TextView t : mods) { boolean on = (mod & (Integer) t.getTag()) != 0; t.setTextColor(on ? Ui.onAccent(this) : Ui.text(this)); t.setBackground(ui.box(on ? Ui.accent(this) : Ui.raised(this), 16)); t.setStateDescription(on ? "On" : "Off"); } }
    /** Ctrl, Alt, Win and Shift count for the next key only. */
    private void used() { if (mod != 0) { mod = 0; mods(); } }
    void key(int k) { link.key(mod << 8 | k); used(); }
    void type(String s) { if (mod != 0) s = s.toLowerCase(Locale.ROOT); say(link.type(s, mod)); used(); }
}
