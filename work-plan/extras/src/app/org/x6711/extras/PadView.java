package org.x6711.extras;
import android.content.Context;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import java.util.function.IntConsumer;
/** The touch area. One finger moves, a tap clicks, two fingers scroll or click right, a tap and then moving holds the left button. It also takes the letters of the phone's keyboard. */
final class PadView extends View {
    static final int TAP = 220, AGAIN = 250; private final PadLink k; private final java.util.function.Consumer<String> text; private final IntConsumer key; private final float d;
    private float x, y, restX, restY, restW, way; private long down, up; private int most; private boolean drag;
    PadView(Context c, PadLink l, java.util.function.Consumer<String> text, IntConsumer key) { super(c); k = l; this.text = text; this.key = key; d = getResources().getDisplayMetrics().density; setFocusable(true); setFocusableInTouchMode(true); setContentDescription("Touchpad"); }
    private static float mid(MotionEvent e, boolean h, int skip) { float s = 0; int n = 0; for (int i = 0; i < e.getPointerCount(); i++) if (i != skip) { s += h ? e.getX(i) : e.getY(i); n++; } return n == 0 ? 0 : s / n; }
    private void mark(MotionEvent e, int skip) { x = mid(e, true, skip); y = mid(e, false, skip); }
    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: requestFocus(); getParent().requestDisallowInterceptTouchEvent(true); way = restX = restY = restW = 0; most = 1; down = e.getEventTime(); drag = down - up < AGAIN; if (drag) k.press(1, true); mark(e, -1); return true;
            case MotionEvent.ACTION_POINTER_DOWN: most = Math.max(most, e.getPointerCount()); mark(e, -1); return true;
            case MotionEvent.ACTION_POINTER_UP: mark(e, e.getActionIndex()); return true;
            case MotionEvent.ACTION_MOVE: {
                float nx = mid(e, true, -1), ny = mid(e, false, -1), dx = (nx - x) / d, dy = (ny - y) / d; x = nx; y = ny; way += Math.abs(dx) + Math.abs(dy); if (way < 6 && e.getEventTime() - down < TAP) return true;   // a tap is never quite still
                if (e.getPointerCount() > 1) { restW += dy / 12; int w = (int) restW; restW -= w; k.move(0, 0, w); return true; } if (most > 1) return true;   // the second finger has just gone
                float f = (float) Math.min(3.5, 1 + Math.hypot(dx, dy) / 8); restX += dx * f; restY += dy * f; int i = (int) restX, j = (int) restY; restX -= i; restY -= j; k.move(i, j, 0); return true; }   // faster finger, longer way
            case MotionEvent.ACTION_UP: { boolean tap = e.getEventTime() - down < TAP && way < 6; if (drag) { k.press(1, false); up = 0; } else if (tap) { k.click(most == 1 ? 1 : most == 2 ? 2 : 4); up = most == 1 ? e.getEventTime() : 0; if (most == 1) performClick(); } else up = 0; drag = false; return true; }
            case MotionEvent.ACTION_CANCEL: if (drag) k.press(1, false); drag = false; up = 0; return true;
        } return super.onTouchEvent(e); }
    @Override public boolean performClick() { super.performClick(); return true; }
    @Override public boolean onCheckIsTextEditor() { return true; }
    /** Letter by letter, without suggestions, and the keyboard must not learn what is typed for the computer. */
    @Override public InputConnection onCreateInputConnection(EditorInfo o) { o.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS; o.imeOptions = EditorInfo.IME_ACTION_NONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN; return new Input(); }
    final class Input extends BaseInputConnection {
        private String part = ""; Input() { super(PadView.this, false); }
        /** A word in progress may still change: only the difference is typed. */
        private void change(String s) { int i = 0; while (i < part.length() && i < s.length() && part.charAt(i) == s.charAt(i)) i++; for (int n = part.length(); n > i; n--) key.accept(PadKeys.BACK); part = s; if (i < s.length()) text.accept(s.substring(i)); }
        @Override public boolean setComposingText(CharSequence s, int at) { change(s.toString()); return true; }
        @Override public boolean commitText(CharSequence s, int at) { change(s.toString()); part = ""; return true; }
        @Override public boolean finishComposingText() { part = ""; return true; }
        @Override public boolean setComposingRegion(int a, int b) { return true; }
        @Override public boolean deleteSurroundingText(int before, int after) { part = ""; for (int i = 0; i < Math.min(before, 200); i++) key.accept(PadKeys.BACK); for (int i = 0; i < Math.min(after, 200); i++) key.accept(PadKeys.DELETE); return true; }
        @Override public boolean performEditorAction(int a) { key.accept(PadKeys.ENTER); return true; }
        @Override public boolean sendKeyEvent(KeyEvent e) { return e.getAction() != KeyEvent.ACTION_DOWN || press(e); } }
    boolean press(KeyEvent e) {
        switch (e.getKeyCode()) { case KeyEvent.KEYCODE_DEL: key.accept(PadKeys.BACK); return true; case KeyEvent.KEYCODE_FORWARD_DEL: key.accept(PadKeys.DELETE); return true; case KeyEvent.KEYCODE_ENTER: key.accept(PadKeys.ENTER); return true; case KeyEvent.KEYCODE_TAB: key.accept(PadKeys.TAB); return true; case KeyEvent.KEYCODE_DPAD_LEFT: key.accept(PadKeys.LEFT); return true; case KeyEvent.KEYCODE_DPAD_RIGHT: key.accept(PadKeys.RIGHT); return true; case KeyEvent.KEYCODE_DPAD_UP: key.accept(PadKeys.UP); return true; case KeyEvent.KEYCODE_DPAD_DOWN: key.accept(PadKeys.DOWN); return true; }
        int c = e.getUnicodeChar(); if (c < 32 || c > 0xffff) return false; text.accept(String.valueOf((char) c)); return true; }
    @Override public boolean onKeyDown(int c, KeyEvent e) { return press(e) || super.onKeyDown(c, e); }
}
