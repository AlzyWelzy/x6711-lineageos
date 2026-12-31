package org.x6711.extras;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
/** The building blocks of the game pages and the game panel. Sizes, colours and fonts are those of Android 17 Settings on this phone. */
final class GameUiKit {
    static final String ROW = "variable-title-medium", SMALL = "variable-body-medium", LABEL = "variable-label-large", TITLE = "variable-title-large-emphasized", BIG = "variable-headline-small-emphasized";
    final Context c; final float d; final int page, card, text, soft, accent, onAccent, raised, outline, tint, onTint, track, error;
    /** dark = always the dark colours: the panel lies over a game. */
    GameUiKit(Context c, boolean dark) {
        this.c = c; d = c.getResources().getDisplayMetrics().density; boolean n = dark || (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        page = c.getColor(n ? android.R.color.system_surface_container_dark : android.R.color.system_surface_container_light); card = c.getColor(n ? android.R.color.system_surface_bright_dark : android.R.color.system_surface_bright_light);
        text = c.getColor(n ? android.R.color.system_on_surface_dark : android.R.color.system_on_surface_light); soft = c.getColor(n ? android.R.color.system_on_surface_variant_dark : android.R.color.system_on_surface_variant_light);
        accent = c.getColor(n ? android.R.color.system_primary_dark : android.R.color.system_primary_light); onAccent = c.getColor(n ? android.R.color.system_on_primary_dark : android.R.color.system_on_primary_light);
        raised = c.getColor(n ? android.R.color.system_surface_container_highest_dark : android.R.color.system_surface_container_highest_light); outline = c.getColor(n ? android.R.color.system_outline_dark : android.R.color.system_outline_light);
        tint = c.getColor(n ? android.R.color.system_primary_container_dark : android.R.color.system_primary_container_light); onTint = c.getColor(n ? android.R.color.system_on_primary_container_dark : android.R.color.system_on_primary_container_light);
        track = c.getColor(n ? android.R.color.system_secondary_container_dark : android.R.color.system_secondary_container_light); error = c.getColor(n ? android.R.color.system_error_dark : android.R.color.system_error_light);
    }
    int px(float dp) { return Math.round(dp * d); }
    TextView label(CharSequence s, float sp, String font, int color) { TextView t = new TextView(c); t.setText(s); t.setTextSize(sp); t.setTypeface(Typeface.create(font, Typeface.NORMAL)); t.setTextColor(color); return t; }
    GradientDrawable box(int color, float top, float bottom) { GradientDrawable g = new GradientDrawable(); g.setColor(color); float a = top * d, b = bottom * d; g.setCornerRadii(new float[]{a, a, a, a, b, b, b, b}); return g; }
    Drawable touch(int color, float top, float bottom) { return new RippleDrawable(ColorStateList.valueOf(text & 0xffffff | 0x1f000000), box(color, top, bottom), box(-1, top, bottom)); }
    ImageView icon(int res, int color, float box, float size) { ImageView i = new ImageView(c); i.setImageResource(res); i.setImageTintList(ColorStateList.valueOf(color)); int p = px((box - size) / 2); i.setPadding(p, p, p, p); i.setLayoutParams(new LinearLayout.LayoutParams(px(box), px(box))); return i; }
    LinearLayout line(boolean vertical) { LinearLayout l = new LinearLayout(c); l.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL); if (!vertical) l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    static LinearLayout.LayoutParams wide(int h) { return new LinearLayout.LayoutParams(-1, h); }
    static LinearLayout.LayoutParams share() { return new LinearLayout.LayoutParams(0, -2, 1); }
    static <T extends View> T role(T v, String cls, CharSequence state) { v.setAccessibilityDelegate(new View.AccessibilityDelegate() { @Override public void onInitializeAccessibilityNodeInfo(View x, AccessibilityNodeInfo n) { super.onInitializeAccessibilityNodeInfo(x, n); n.setClassName(cls); } }); if (state != null) v.setStateDescription(state); return v; }
    /** The filled round-ended button. */
    TextView pill(CharSequence s, boolean strong, Runnable click) {
        TextView t = label(s, 14, LABEL, strong ? onAccent : onTint); t.setGravity(Gravity.CENTER); t.setMinHeight(px(48)); t.setPadding(px(20), 0, px(20), 0); t.setBackground(touch(strong ? accent : tint, 24, 24)); t.setOnClickListener(v -> click.run()); return role(t, Button.class.getName(), null); }
    ImageView round(int res, String name, Runnable click) { ImageView b = icon(res, soft, 40, 16); b.setBackground(touch(raised, 20, 20)); b.setContentDescription(name); b.setTooltipText(name); b.setOnClickListener(v -> click.run()); return role(b, Button.class.getName(), null); }

    /** A row of cards with 2 dp between them; the first and the last one have the large corners, exactly like a group in Settings. */
    final class Group {
        final LinearLayout v = line(true);
        Group(LinearLayout parent, CharSequence title) {
            if (title != null) { TextView t = label(title, 14, LABEL, accent); t.setPadding(px(8), px(18), px(8), px(8)); t.setAccessibilityHeading(true); parent.addView(t); }
            LinearLayout.LayoutParams p = wide(-2); if (title == null) p.topMargin = px(10); parent.addView(v, p); }
        <T extends View> T add(T x) { LinearLayout.LayoutParams p = wide(-2); if (v.getChildCount() > 0) p.topMargin = px(2); v.addView(x, p); shape(); return x; }
        /** Corners again after a card was shown or hidden. */
        void shape() {
            View first = null, last = null; for (int i = 0; i < v.getChildCount(); i++) { View x = v.getChildAt(i); if (x.getVisibility() == View.GONE) continue; if (first == null) first = x; last = x; }
            for (int i = 0; i < v.getChildCount(); i++) { View x = v.getChildAt(i); int l = x.getPaddingLeft(), t = x.getPaddingTop(), r = x.getPaddingRight(), b = x.getPaddingBottom(); int col = x.getTag() instanceof Integer ? (Integer) x.getTag() : card;
                x.setBackground(touch(col, x == first ? 20 : 4, x == last ? 20 : 4)); x.setPadding(l, t, r, b); }
        }
        Row row(CharSequence t, CharSequence s, Runnable click) { Row r = new Row(t, s); if (click != null) { r.setOnClickListener(x -> click.run()); role(r, Button.class.getName(), null); } return add(r); }
        Row toggle(CharSequence t, CharSequence s, boolean on, Consumer<Boolean> set) {
            Row r = new Row(t, s); Toggle g = new Toggle(on); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(px(52), px(32)); p.setMarginStart(px(16)); r.addView(g, p); r.toggle = g; role(r, Switch.class.getName(), on ? "On" : "Off");
            r.setOnClickListener(x -> { boolean n = !g.on; g.set(n, true); r.setStateDescription(n ? "On" : "Off"); set.accept(n); }); return add(r); }
    }
    final class Row extends LinearLayout {
        final TextView title, summary; final LinearLayout words = line(true); Toggle toggle; ImageView icon;
        Row(CharSequence t, CharSequence s) {
            super(GameUiKit.this.c); setGravity(Gravity.CENTER_VERTICAL); setMinimumHeight(px(72)); setPadding(px(16), px(14), px(16), px(14));
            title = label(t, 16, ROW, text); summary = label(s, 14, SMALL, soft); words.addView(title); words.addView(summary); addView(words, share()); say(s); }
        void say(CharSequence s) { summary.setText(s); summary.setVisibility(TextUtils.isEmpty(s) ? GONE : VISIBLE); }
        Row pic(Drawable x) { if (icon == null) { icon = new ImageView(getContext()); LayoutParams p = new LayoutParams(px(40), px(40)); p.setMarginEnd(px(16)); addView(icon, 0, p); } icon.setImageDrawable(x); return this; }
        Row sign(int res) { pic(null); icon.setImageResource(res); icon.setImageTintList(ColorStateList.valueOf(soft)); int p = px(8); icon.setPadding(p, p, p, p); return this; }
        Row end(View v) { LayoutParams p = new LayoutParams(v.getLayoutParams() == null ? new LayoutParams(-2, -2) : v.getLayoutParams()); p.setMarginStart(px(12)); addView(v, p); return this; }
        void allow(boolean on) { setEnabled(on); setAlpha(on ? 1f : 0.38f); }
    }
    /** The Settings switch: 52 x 32 dp, a tick when on and a cross when off. Only shows the state; the whole row is what you tap. */
    final class Toggle extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); private final Drawable yes = GameUiKit.this.c.getDrawable(R.drawable.gameui_check).mutate(), no = GameUiKit.this.c.getDrawable(R.drawable.gameui_close).mutate(); boolean on; private float at; private android.animation.ValueAnimator go;
        Toggle(boolean on) { super(GameUiKit.this.c); this.on = on; at = on ? 1 : 0; yes.setTint(accent); no.setTint(raised); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }
        void set(boolean o, boolean smooth) { on = o; float to = o ? 1 : 0; if (go != null) go.cancel(); if (!smooth) { at = to; invalidate(); return; } go = android.animation.ValueAnimator.ofFloat(at, to).setDuration(150); go.addUpdateListener(x -> { at = (Float) x.getAnimatedValue(); invalidate(); }); go.start(); }
        @Override protected void onDraw(Canvas k) {
            boolean o = at > 0.5f; float w = 52 * d, h = 32 * d; p.setStyle(Paint.Style.FILL); p.setColor(o ? accent : raised); k.drawRoundRect(0, 0, w, h, h / 2, h / 2, p);
            if (!o) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2 * d); p.setColor(outline); k.drawRoundRect(d, d, w - d, h - d, h / 2 - d, h / 2 - d, p); p.setStyle(Paint.Style.FILL); }
            float cx = (16 + 20 * (getLayoutDirection() == LAYOUT_DIRECTION_RTL ? 1 - at : at)) * d, cy = h / 2; p.setColor(o ? onAccent : outline); k.drawCircle(cx, cy, 12 * d, p);
            Drawable i = o ? yes : no; int r = px(8), x = Math.round(cx), y = Math.round(cy); i.setBounds(x - r, y - r, x + r, y + r); i.draw(k); }
    }
    /** The Settings slider: thick track with a gap around a thin upright thumb. value 0 to max; live is called while dragging, done at the end. */
    final class Slider extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); final int max; int value; private final IntConsumer live; private final float h; private boolean drag; private float downX, downY; private int before;
        Slider(int max, int value, float trackDp, String name, IntConsumer live) { super(GameUiKit.this.c); this.max = max; this.value = Math.max(0, Math.min(max, value)); this.live = live; h = trackDp * d; setMinimumHeight(px(trackDp + 28)); setContentDescription(name); setFocusable(true); }
        void show(int v) { if (!drag && v != value) { value = Math.max(0, Math.min(max, v)); invalidate(); } }
        @Override protected void onMeasure(int w, int ht) { setMeasuredDimension(MeasureSpec.getSize(w), getSuggestedMinimumHeight()); }
        @Override protected void onDraw(Canvas k) {
            float e = 6 * d, w = getWidth() - 2 * e, x = e + w * value / max, cy = getHeight() / 2f, gap = 6 * d, half = 2 * d, r = h / 2, s = 2 * d;
            p.setColor(accent); part(k, e, x - gap, cy, r, s); p.setColor(track); part(k, x + gap, e + w, cy, s, r); p.setColor(accent); float t = h / 2 + 8 * d; k.drawRoundRect(x - half, cy - t, x + half, cy + t, half, half, p); }
        private void part(Canvas k, float a, float b, float cy, float l, float r) { if (b - a < 2 * d) return; float m = (b - a) / 2; l = Math.min(l, m); r = Math.min(r, m); Path q = new Path(); q.addRoundRect(a, cy - h / 2, b, cy + h / 2, new float[]{l, l, r, r, r, r, l, l}, Path.Direction.CW); k.drawPath(q, p); }
        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: downX = e.getX(); downY = e.getY(); before = value; return true;
                case MotionEvent.ACTION_MOVE:
                    if (!drag && Math.abs(e.getX() - downX) > px(6) && Math.abs(e.getX() - downX) > Math.abs(e.getY() - downY)) { drag = true; getParent().requestDisallowInterceptTouchEvent(true); }
                    if (drag) move(e.getX()); return true;
                case MotionEvent.ACTION_UP: move(e.getX()); drag = false; return true;
                case MotionEvent.ACTION_CANCEL: drag = false; if (value != before) { value = before; invalidate(); live.accept(value); } return true;   // the finger was scrolling the page
            }
            return false; }
        private void move(float x) { set(Math.round((x - 6 * d) / (getWidth() - 12 * d) * max)); }
        private void set(int v) { v = Math.max(0, Math.min(max, v)); if (v != value) { value = v; invalidate(); live.accept(v); } }
        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo n) { super.onInitializeAccessibilityNodeInfo(n); n.setClassName(SeekBar.class.getName()); n.setRangeInfo(new AccessibilityNodeInfo.RangeInfo(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, 0, max, value)); n.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD); n.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD); }
        @Override public boolean performAccessibilityAction(int a, android.os.Bundle b) { int s = Math.max(1, max / 10); if (a == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) { set(value + s); return true; } if (a == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) { set(value - s); return true; } return super.performAccessibilityAction(a, b); }
    }
    /** Two to four choices side by side, one of them filled. */
    LinearLayout choices(String[] names, int now, IntConsumer pick) {
        LinearLayout l = line(false); TextView[] all = new TextView[names.length];
        for (int i = 0; i < names.length; i++) { final int n = i; TextView t = all[i] = label(names[i], 14, LABEL, text); t.setGravity(Gravity.CENTER); t.setMinHeight(px(44)); t.setPadding(px(4), px(4), px(4), px(4)); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1); if (i > 0) p.setMarginStart(px(2)); l.addView(t, p);
            t.setOnClickListener(v -> { paint(all, n); pick.accept(n); }); }
        paint(all, now); return l; }
    private void paint(TextView[] all, int now) {
        for (int i = 0; i < all.length; i++) { boolean on = i == now; float a = on ? 22 : i == 0 ? 22 : 6, b = on ? 22 : i == all.length - 1 ? 22 : 6; GradientDrawable g = new GradientDrawable(); g.setColor(on ? accent : raised); a *= d; b *= d; g.setCornerRadii(new float[]{a, a, b, b, b, b, a, a});
            all[i].setBackground(new RippleDrawable(ColorStateList.valueOf(text & 0xffffff | 0x1f000000), g, g)); all[i].setTextColor(on ? onAccent : text); role(all[i], RadioButton.class.getName(), on ? "Chosen" : null); all[i].setSelected(on); } }
}
