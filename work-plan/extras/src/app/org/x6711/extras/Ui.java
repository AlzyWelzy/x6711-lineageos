package org.x6711.extras;
import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
/** Draws our list pages like the pages of Android 17 Settings. Sizes, colours and fonts were read from this phone's Settings app. */
final class Ui {
    private static final String TITLE = "variable-title-large-emphasized", ROW = "variable-title-medium", SMALL = "variable-body-medium", LABEL = "variable-label-large";
    final Activity a; final float d; final FrameLayout body; final LinearLayout bar; final TextView title; private ListView list; private Cards cards; private TextView empty, foot; private FrameLayout under; private int low;
    static boolean night(Context c) { return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES; }
    private static int pick(Context c, int light, int dark) { return c.getColor(night(c) ? dark : light); }
    static int page(Context c) { return pick(c, android.R.color.system_surface_container_light, android.R.color.system_surface_container_dark); }   // pure black with this ROM's black theme
    static int card(Context c) { return pick(c, android.R.color.system_surface_bright_light, android.R.color.system_surface_bright_dark); }
    static int text(Context c) { return pick(c, android.R.color.system_on_surface_light, android.R.color.system_on_surface_dark); }
    static int soft(Context c) { return pick(c, android.R.color.system_on_surface_variant_light, android.R.color.system_on_surface_variant_dark); }
    static int accent(Context c) { return pick(c, android.R.color.system_primary_light, android.R.color.system_primary_dark); }
    static int onAccent(Context c) { return pick(c, android.R.color.system_on_primary_light, android.R.color.system_on_primary_dark); }
    static int raised(Context c) { return pick(c, android.R.color.system_surface_container_highest_light, android.R.color.system_surface_container_highest_dark); }
    static int outline(Context c) { return pick(c, android.R.color.system_outline_light, android.R.color.system_outline_dark); }
    int px(float dp) { return Math.round(dp * d); }

    Ui(Activity a, CharSequence name) {
        this.a = a; d = a.getResources().getDisplayMetrics().density; Window w = a.getWindow(); w.setDecorFitsSystemWindows(false); w.setBackgroundDrawable(new ColorDrawable(page(a)));
        LinearLayout root = new LinearLayout(a); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(page(a));
        root.setOnApplyWindowInsetsListener((v, i) -> { Insets s = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime()); v.setPadding(s.left, s.top, s.right, i.isVisible(WindowInsets.Type.ime()) ? s.bottom : 0);
            low = i.isVisible(WindowInsets.Type.ime()) ? 0 : s.bottom; pad(); return WindowInsets.CONSUMED; });
        bar = new LinearLayout(a); bar.setGravity(Gravity.CENTER_VERTICAL); bar.setPadding(px(24), 0, px(16), 0);
        bar.addView(button(R.drawable.ui_back, 16, "Back", a::finish));
        title = label(name, 22, TITLE, text(a)); title.setSingleLine(); title.setEllipsize(TextUtils.TruncateAt.END); title.setPadding(px(20), 0, px(8), 0); title.setAccessibilityHeading(true); bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(bar, -1, px(72)); body = new FrameLayout(a); root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1)); a.setTitle(name); a.setContentView(root);
        int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS; WindowInsetsController c = w.getInsetsController(); if (c != null) c.setSystemBarsAppearance(night(a) ? 0 : light, light);
    }
    private void pad() { boolean b = under != null && under.getVisibility() == View.VISIBLE; if (list != null) list.setPadding(px(16), px(8), px(16), px(24) + (b ? 0 : low)); if (b) under.setPadding(px(16), px(8), px(16), px(16) + low); }
    TextView label(CharSequence s, int sp, String font, int color) { TextView t = new TextView(a); t.setText(s); t.setTextSize(sp); t.setTypeface(Typeface.create(font, Typeface.NORMAL)); t.setTextColor(color); return t; }
    GradientDrawable box(int color, float... r) { GradientDrawable g = new GradientDrawable(); g.setColor(color); float a = px(r[0]), b = px(r[r.length - 1]); g.setCornerRadii(new float[]{a, a, a, a, b, b, b, b}); return g; }
    private ColorStateList touch() { return ColorStateList.valueOf(text(a) & 0xffffff | 0x1f000000); }
    /** The round 40 dp button of the Settings title bar. */
    ImageView button(int icon, int size, String name, Runnable click) {
        ImageView b = new ImageView(a); GradientDrawable g = box(raised(a), 20); b.setBackground(new RippleDrawable(touch(), g, null)); b.setImageResource(icon); b.setImageTintList(ColorStateList.valueOf(soft(a))); b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int p = px((40 - size) / 2f); b.setPadding(p, p, p, p); b.setContentDescription(name); b.setTooltipText(name); b.setOnClickListener(v -> click.run()); b.setLayoutParams(new LinearLayout.LayoutParams(px(40), px(40))); return b;
    }
    /** The filled round-ended button. */
    TextView pill(String s, Runnable click) {
        TextView t = label(s, 14, LABEL, onAccent(a)); t.setGravity(Gravity.CENTER); t.setMinHeight(px(48)); t.setMinWidth(px(120)); t.setPadding(px(24), 0, px(24), 0); t.setBackground(new RippleDrawable(touch(), box(accent(a), 24), null)); t.setOnClickListener(v -> click.run());
        t.setAccessibilityDelegate(new View.AccessibilityDelegate() { @Override public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo n) { super.onInitializeAccessibilityNodeInfo(v, n); n.setClassName(Button.class.getName()); } }); return t;
    }

    static final class Item { CharSequence title, summary; Drawable icon; java.util.function.Supplier<Drawable> loader; Boolean on, tick; boolean header, note; Runnable click, hold; }
    static Item header(CharSequence s) { Item i = new Item(); i.title = s; i.header = true; return i; }
    static Item note(CharSequence s) { Item i = new Item(); i.title = s; i.note = true; return i; }
    static Item row(CharSequence t, CharSequence s, Runnable click) { Item i = new Item(); i.title = t; i.summary = s; i.click = click; return i; }

    /** A page that is one long list. search = null: no search field. */
    void list(String search, java.util.function.Consumer<String> typed) {
        LinearLayout l = new LinearLayout(a); l.setOrientation(LinearLayout.VERTICAL);
        if (search != null) {
            EditText q = new EditText(a); q.setHint(search); q.setSingleLine(); q.setTextSize(16); q.setTypeface(Typeface.create(ROW, Typeface.NORMAL)); q.setTextColor(text(a)); q.setHintTextColor(soft(a)); q.setBackground(box(card(a), 28)); q.setPadding(px(24), 0, px(24), 0); q.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); q.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
            q.addTextChangedListener(new TextWatcher() { @Override public void beforeTextChanged(CharSequence s, int x, int y, int z) {} @Override public void onTextChanged(CharSequence s, int x, int y, int z) {} @Override public void afterTextChanged(Editable s) { typed.accept(s.toString().trim().toLowerCase()); } });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, px(56)); p.setMargins(px(16), px(4), px(16), px(8)); l.addView(q, p);
        }
        list = new ListView(a); list.setDivider(new ColorDrawable(0)); list.setDividerHeight(px(2)); list.setSelector(new ColorDrawable(0)); list.setClipToPadding(false); list.setPadding(px(16), px(8), px(16), px(24)); list.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY); list.setItemsCanFocus(false);
        cards = new Cards(); list.setAdapter(cards); list.setOnItemClickListener((x, v, i, id) -> { Runnable r = cards.items.get(i).click; if (r != null) r.run(); }); list.setOnItemLongClickListener((x, v, i, id) -> { Runnable r = cards.items.get(i).hold; if (r != null) r.run(); return r != null; });
        FrameLayout f = new FrameLayout(a); f.addView(list); empty = label("", 16, SMALL, soft(a)); empty.setGravity(Gravity.CENTER); empty.setPadding(px(40), 0, px(40), 0); empty.setVisibility(View.GONE); f.addView(empty, -1, -1);
        l.addView(f, new LinearLayout.LayoutParams(-1, 0, 1)); body.removeAllViews(); body.addView(l);
        if (l.isAttachedToWindow()) l.requestApplyInsets(); else l.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() { @Override public void onViewAttachedToWindow(View v) { v.requestApplyInsets(); } @Override public void onViewDetachedFromWindow(View v) {} });
    }
    /** The button under the list, for what was ticked. s = null: none. click = null: it only tells what is going on. */
    void foot(String s, Runnable click) {
        if (under == null) { if (s == null) return; under = new FrameLayout(a); foot = pill("", () -> {}); under.addView(foot, -1, -2); ((ViewGroup) body.getChildAt(0)).addView(under, -1, -2); }
        under.setVisibility(s == null ? View.GONE : View.VISIBLE); pad(); if (s == null) return; foot.setText(s); foot.setEnabled(click != null); foot.setAlpha(click == null ? .4f : 1); foot.setOnClickListener(v -> { if (click != null) click.run(); });
    }
    /** nothing = the text for an empty list. */
    void show(List<Item> items, String nothing) { cards.items = items; cards.notifyDataSetChanged(); empty.setText(nothing); empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE); }

    private final class Cards extends BaseAdapter {
        List<Item> items = new ArrayList<>();
        @Override public int getCount() { return items.size(); } @Override public Object getItem(int i) { return items.get(i); } @Override public long getItemId(int i) { return i; }
        @Override public int getViewTypeCount() { return 3; } @Override public int getItemViewType(int i) { return items.get(i).header ? 1 : items.get(i).note ? 2 : 0; } @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int i) { Item x = items.get(i); return x.click != null || x.hold != null; }
        private boolean plain(int i) { return i < 0 || i >= items.size() || items.get(i).header || items.get(i).note; }
        @Override public View getView(int i, View v, ViewGroup g) {
            Item x = items.get(i);
            if (x.header || x.note) { TextView t = (TextView) v; if (t == null) { t = x.header ? label("", 14, LABEL, accent(a)) : label("", 14, SMALL, soft(a)); if (x.header) t.setAccessibilityHeading(true); } t.setPadding(px(8), px(i == 0 ? 4 : 16), px(8), px(x.header ? 6 : 10)); t.setText(x.title); return t; }
            Row r = v == null ? new Row() : (Row) v.getTag(); r.fill(x, plain(i - 1) ? 20 : 4, plain(i + 1) ? 20 : 4); return r.v;
        }
    }
    private final class Row {
        final LinearLayout v = new LinearLayout(a); final ImageView icon = new ImageView(a); final TextView t = label("", 16, ROW, text(a)), s = label("", 14, SMALL, soft(a)); final Toggle sw = new Toggle(a); private CheckBox k; private int shape; private Item shown;
        Row() {
            v.setTag(this); v.setGravity(Gravity.CENTER_VERTICAL); v.setMinimumHeight(px(72)); v.setPadding(px(16), px(16), px(16), px(16));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(px(40), px(40)); p.setMarginEnd(px(16)); v.addView(icon, p);
            LinearLayout w = new LinearLayout(a); w.setOrientation(LinearLayout.VERTICAL); w.addView(t); w.addView(s); v.addView(w, new LinearLayout.LayoutParams(0, -2, 1));
            p = new LinearLayout.LayoutParams(px(52), px(32)); p.setMarginStart(px(16)); v.addView(sw, p);
        }
        void fill(Item x, int top, int bottom) {
            if (shape != top * 100 + bottom) { shape = top * 100 + bottom; v.setBackground(new RippleDrawable(touch(), box(card(a), top, bottom), box(-1, top, bottom))); v.setPadding(px(16), px(16), px(16), px(16)); }
            t.setText(x.title); s.setText(x.summary); s.setVisibility(TextUtils.isEmpty(x.summary) ? View.GONE : View.VISIBLE);
            if (x.icon == null && x.loader != null) x.icon = x.loader.get(); icon.setImageDrawable(x.icon); icon.setVisibility(x.icon == null ? View.GONE : View.VISIBLE);
            sw.setVisibility(x.on == null ? View.GONE : View.VISIBLE); if (x.on != null) sw.set(x.on, shown == x); v.setStateDescription(x.on != null ? x.on ? "On" : "Off" : x.tick != null ? x.tick ? "Selected" : "Not selected" : null);
            if (x.tick != null && k == null) { k = new CheckBox(a); k.setClickable(false); k.setFocusable(false); k.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); k.setButtonTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{accent(a), soft(a)})); v.addView(k); }   // like the lists of the SD card pages
            if (k != null) { k.setVisibility(x.tick == null ? View.GONE : View.VISIBLE); k.setChecked(x.tick != null && x.tick); if (shown != x) k.jumpDrawablesToCurrentState(); } shown = x;
        }
    }
    /** The Settings switch: 52 x 32 dp, a tick when on and a cross when off. Only shows the state; the whole row is what you tap. */
    static final class Toggle extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); private final Drawable yes, no; private final float d; private float at; private android.animation.ValueAnimator go;
        Toggle(Context c) { super(c); d = getResources().getDisplayMetrics().density; yes = c.getDrawable(R.drawable.ui_check).mutate(); no = c.getDrawable(R.drawable.ui_close).mutate(); yes.setTint(accent(c)); no.setTint(raised(c)); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }
        void set(boolean on, boolean smooth) {
            float to = on ? 1 : 0; if (go != null) go.cancel(); if (at == to) return; if (!smooth) { at = to; invalidate(); return; }
            go = android.animation.ValueAnimator.ofFloat(at, to).setDuration(150); go.addUpdateListener(x -> { at = (Float) x.getAnimatedValue(); invalidate(); }); go.start();
        }
        @Override protected void onDraw(Canvas c) {
            boolean on = at > 0.5f; Context x = getContext(); float w = 52 * d, h = 32 * d;
            p.setColor(on ? accent(x) : raised(x)); c.drawRoundRect(0, 0, w, h, h / 2, h / 2, p);
            if (!on) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2 * d); p.setColor(outline(x)); c.drawRoundRect(d, d, w - d, h - d, h / 2 - d, h / 2 - d, p); p.setStyle(Paint.Style.FILL); }
            float cx = (16 + 20 * (getLayoutDirection() == LAYOUT_DIRECTION_RTL ? 1 - at : at)) * d, cy = h / 2; p.setColor(on ? onAccent(x) : outline(x)); c.drawCircle(cx, cy, 12 * d, p);
            Drawable i = on ? yes : no; int r = Math.round(8 * d); i.setBounds(Math.round(cx) - r, Math.round(cy) - r, Math.round(cx) + r, Math.round(cy) + r); i.draw(c);
        }
    }
}
