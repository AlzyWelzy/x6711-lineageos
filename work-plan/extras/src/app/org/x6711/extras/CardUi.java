package org.x6711.extras;
import android.app.*;
import android.content.Context;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;
/** Draws a page like the ones of Settings in Android 17: round back button, rounded cards with 2 dp between them, system colours. Long lists stay fast because only visible rows exist. */
abstract class CardUi extends Activity {
    static final int TEXT = 0, HEAD = 1, CARD = 2, BIG = 3;
    static final class Row { int kind; CharSequence title, text, right; Runnable tap; Boolean check; boolean off; int pos; }   // pos: 1 = first of its group, 2 = last
    final List<Row> rows = new ArrayList<>(); int bg, card, high, on, on2, prim, onPrim; boolean night;
    private ListView list; private TextView title, button; private FrameLayout bar; private Runnable press;
    private final BaseAdapter ad = new BaseAdapter() {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public int getViewTypeCount() { return 4; }
        @Override public int getItemViewType(int i) { return rows.get(i).kind; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int i) { return false; }   // the cards themselves are clickable
        @Override public View getView(int i, View v, ViewGroup p) { return draw(rows.get(i), v); }
    };
    int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        bg = getColor(night ? android.R.color.system_surface_container_dark : android.R.color.system_surface_container_light); card = getColor(night ? android.R.color.system_surface_bright_dark : android.R.color.system_surface_bright_light);
        high = getColor(night ? android.R.color.system_surface_container_highest_dark : android.R.color.system_surface_container_highest_light); on = getColor(night ? android.R.color.system_on_surface_dark : android.R.color.system_on_surface_light); on2 = getColor(night ? android.R.color.system_on_surface_variant_dark : android.R.color.system_on_surface_variant_light);
        prim = getColor(night ? android.R.color.system_primary_dark : android.R.color.system_primary_light); onPrim = getColor(night ? android.R.color.system_on_primary_dark : android.R.color.system_on_primary_light);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(bg);
        LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL); top.setPadding(dp(24), dp(8), dp(16), dp(12));
        ImageButton back = new ImageButton(this); back.setImageDrawable(getDrawable(R.drawable.card_back)); back.setImageTintList(ColorStateList.valueOf(on)); back.setBackground(ripple(high, new float[]{dp(20), dp(20), dp(20), dp(20), dp(20), dp(20), dp(20), dp(20)})); back.setContentDescription("Back"); back.setOnClickListener(v -> goBack()); top.addView(back, dp(40), dp(40));
        title = text(22, on); title.setSingleLine(true); title.setEllipsize(TextUtils.TruncateAt.END); title.setAccessibilityHeading(true); LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1); tl.leftMargin = dp(20); top.addView(title, tl); root.addView(top, -1, -2);
        list = new ListView(this); list.setDivider(null); list.setSelector(new ColorDrawable(0)); list.setClipToPadding(false); list.setPadding(0, 0, 0, dp(24)); list.setVerticalScrollBarEnabled(false); list.setAdapter(ad); root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        bar = new FrameLayout(this); bar.setPadding(dp(16), dp(8), dp(16), dp(16)); button = text(16, onPrim); button.setGravity(Gravity.CENTER); button.setTypeface(Typeface.create(button.getTypeface(), 500, false)); float r = dp(28); button.setBackground(ripple(prim, new float[]{r, r, r, r, r, r, r, r})); button.setMinHeight(dp(56)); button.setPadding(dp(16), dp(8), dp(16), dp(8)); button.setOnClickListener(v -> { if (press != null) press.run(); });
        button.setAccessibilityDelegate(new View.AccessibilityDelegate() { @Override public void onInitializeAccessibilityNodeInfo(View h, android.view.accessibility.AccessibilityNodeInfo n) { super.onInitializeAccessibilityNodeInfo(h, n); n.setClassName(Button.class.getName()); } }); bar.addView(button, -1, -2); bar.setVisibility(View.GONE); root.addView(bar, -1, -2);
        root.setOnApplyWindowInsetsListener((v, i) -> { Insets s = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime()); v.setPadding(s.left, s.top, s.right, s.bottom); return WindowInsets.CONSUMED; });
        setContentView(root); getWindow().setNavigationBarContrastEnforced(false); int m = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS; if (root.getWindowInsetsController() != null || getWindow().getInsetsController() != null) getWindow().getInsetsController().setSystemBarsAppearance(night ? 0 : m, m);
    }
    void goBack() { finish(); }
    @Override public void setTitle(CharSequence t) { super.setTitle(t); if (title != null) title.setText(t); }
    TextView text(float sp, int color) { TextView t = new TextView(this); t.setTextAppearance(android.R.style.TextAppearance_DeviceDefault); t.setTextSize(sp); t.setTextColor(color); return t; }
    private Drawable ripple(int color, float[] r) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadii(r); return new RippleDrawable(ColorStateList.valueOf(on & 0xffffff | 0x24000000), g, null); }

    // ---- content
    void clear() { rows.clear(); }
    void text(CharSequence s) { Row r = new Row(); r.kind = TEXT; r.text = s; rows.add(r); }
    void head(CharSequence s) { Row r = new Row(); r.kind = HEAD; r.title = s; rows.add(r); }
    Row card(CharSequence title, CharSequence text, Runnable tap) { Row r = new Row(); r.kind = CARD; r.title = title; r.text = text; r.tap = tap; rows.add(r); return r; }
    Row big(CharSequence title, CharSequence text, Runnable tap) { Row r = card(title, text, tap); r.kind = BIG; return r; }
    Row check(CharSequence title, CharSequence text, boolean v, Runnable tap) { Row r = card(title, text, tap); r.check = v; return r; }
    /** null = no button */
    void button(CharSequence s, Runnable r) { press = r; button.setText(s); button.setEnabled(r != null); button.setAlpha(r == null ? .4f : 1); bar.setVisibility(s == null ? View.GONE : View.VISIBLE); }
    void show() { for (int i = 0; i < rows.size(); i++) { Row r = rows.get(i); r.pos = r.kind < CARD ? 0 : (i == 0 || rows.get(i - 1).kind < CARD ? 1 : 0) | (i == rows.size() - 1 || rows.get(i + 1).kind < CARD ? 2 : 0); } ad.notifyDataSetChanged(); }

    private static final class H { LinearLayout box; TextView a, b, c; CheckBox k; }
    private View draw(Row r, View v) {
        if (r.kind < CARD) { TextView t; if (v == null) { t = text(14, r.kind == HEAD ? prim : on2); t.setPadding(dp(24), dp(r.kind == HEAD ? 20 : 4), dp(24), dp(r.kind == HEAD ? 8 : 14)); if (r.kind == HEAD) t.setAccessibilityHeading(true); } else t = (TextView) v; t.setText(r.kind == HEAD ? r.title : r.text); return t; }
        H h; if (v == null) { h = new H(); FrameLayout f = new FrameLayout(this); f.setPadding(dp(16), 0, dp(16), dp(2)); LinearLayout l = h.box = new LinearLayout(this); l.setGravity(Gravity.CENTER_VERTICAL); l.setMinimumHeight(dp(64)); l.setPadding(dp(16), dp(14), dp(16), dp(14)); LinearLayout t = new LinearLayout(this); t.setOrientation(LinearLayout.VERTICAL);
            h.a = text(r.kind == BIG ? 24 : 16, on); h.b = text(14, on2); if (r.kind == BIG) { t.addView(h.b); t.addView(h.a); h.a.setTextIsSelectable(false); } else { h.a.setMaxLines(3); h.a.setEllipsize(TextUtils.TruncateAt.MIDDLE); t.addView(h.a); t.addView(h.b); } l.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            h.c = text(14, on2); h.c.setPadding(dp(12), 0, 0, 0); l.addView(h.c); h.k = new CheckBox(this); h.k.setClickable(false); h.k.setFocusable(false); h.k.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); h.k.setButtonTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{prim, on2})); l.addView(h.k); f.addView(l, -1, -2); f.setTag(h); v = f; }
        h = (H) v.getTag(); h.a.setText(r.title); h.b.setText(r.text); h.b.setVisibility(r.text == null ? View.GONE : View.VISIBLE); h.c.setText(r.right); h.c.setVisibility(r.right == null ? View.GONE : View.VISIBLE); h.k.setVisibility(r.check == null ? View.GONE : View.VISIBLE); h.k.setChecked(r.check != null && r.check); if (v.getParent() == null) h.k.jumpDrawablesToCurrentState(); h.box.setStateDescription(r.check == null ? null : r.check ? "Selected" : "Not selected");
        float a = dp((r.pos & 1) != 0 ? 20 : 4), z = dp((r.pos & 2) != 0 ? 20 : 4); h.box.setBackground(ripple(card, new float[]{a, a, a, a, z, z, z, z})); h.box.setAlpha(r.off ? .5f : 1);
        if (r.tap == null || r.off) { h.box.setOnClickListener(null); h.box.setClickable(false); } else h.box.setOnClickListener(x -> r.tap.run()); return v;
    }
    // ---- small helpers for dialogs
    AlertDialog.Builder ask(CharSequence t, CharSequence m) { return new AlertDialog.Builder(this).setTitle(t).setMessage(m).setNegativeButton("Cancel", null); }
    LinearLayout form(View... v) { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); l.setPadding(dp(24), dp(8), dp(24), 0); for (View x : v) l.addView(x, -1, -2); return l; }
    EditText field(String hint, int type) { EditText e = new EditText(this); e.setHint(hint); e.setInputType(type); e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);   /* the card password must not end up in a password manager by itself */ e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING); return e; }
    static String size(long n) { return CardShare.size(n); }
}
