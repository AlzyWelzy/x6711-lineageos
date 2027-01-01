package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.database.ContentObserver;
import android.net.Uri;
import android.provider.Settings;
/** "Animation speed": how fast windows open and pages change. Three others write the same two values: "Remove animations" (all three values 0, and 1 when it is switched off again), the developer options and a crash in the middle of our own change.
 *  Remove animations wins while it is on and our choice comes back after it; a value from the developer options wins for good, our choice then falls back to Normal. Listens only while a speed is chosen. */
final class Anim {
    static final String KEY = "anim"; private static final String OLD = "saved_anim", DONE = "saved_anim_done", GONE = "saved_anim_gone";   // the values from before, the speed that is completely written, "Remove animations" was seen on
    private static final String[] TWO = {Settings.Global.WINDOW_ANIMATION_SCALE, Settings.Global.TRANSITION_ANIMATION_SCALE};   // never animator_duration_scale: apps measure time with it
    private final Features f; private final ContentResolver cr; private boolean on; private final Runnable look = () -> Features.safe(KEY, this::update);
    private final ContentObserver seen; Anim(Features f) { this.f = f; cr = f.app.getContentResolver(); seen = new ContentObserver(f.h) { @Override public void onChange(boolean self, Uri u) { Features.safe(KEY, () -> gone()); f.h.removeCallbacks(look); f.h.postDelayed(look, 1000); Entries.changed(f.app, KEY); } }; }   // Settings writes the values one by one: wait for the last
    private static float get(Context c, String k) { return Settings.Global.getFloat(c.getContentResolver(), k, 1); }
    /** "Remove animations" on the Accessibility page. */
    static boolean removed(Context c) { return get(c, TWO[0]) == 0 && get(c, TWO[1]) == 0 && get(c, Settings.Global.ANIMATOR_DURATION_SCALE) == 0; }
    private boolean gone() { boolean r = removed(f.app); if (r && on && !f.prefs.getBoolean(GONE, false)) f.prefs.edit().putBoolean(GONE, true).commit(); return r; }
    private boolean both(float v) { return get(f.app, TWO[0]) == v && get(f.app, TWO[1]) == v; }
    void update() {
        SharedPreferences p = f.prefs; String want = p.getString(KEY, "1"); boolean w = !want.equals("1");
        if (w != on) { on = w; if (w) for (String k : new String[]{TWO[0], TWO[1], Settings.Global.ANIMATOR_DURATION_SCALE}) cr.registerContentObserver(Settings.Global.getUriFor(k), false, seen); else { cr.unregisterContentObserver(seen); f.h.removeCallbacks(look); } }
        if (!w) { back(); return; }
        if (gone()) return;
        String done = p.getString(DONE, null); boolean was = p.getBoolean(GONE, false);
        if (done != null && !both(Float.parseFloat(done)) && !(was && both(1))) { p.edit().putString(KEY, "1").commit(); back(); return; }   // set somewhere else: that value stays, the one still ours goes back
        if (want.equals(done) && !was) return;
        SharedPreferences.Editor e = p.edit().remove(DONE); if (!p.contains(OLD)) e.putString(OLD, was ? "null,null" : Settings.Global.getString(cr, TWO[0]) + "," + Settings.Global.getString(cr, TWO[1])); e.commit();
        for (String k : TWO) Settings.Global.putString(cr, k, want);
        p.edit().putString(DONE, want).remove(GONE).commit(); Entries.changed(f.app, KEY);
    }
    /** Normal: what the phone had before. A value that somebody else has changed meanwhile stays. */
    private void back() {
        SharedPreferences p = f.prefs; String old = p.getString(OLD, null), done = p.getString(DONE, null); if (old == null) return; String[] o = old.split(",", 2);
        if (!removed(f.app)) for (int i = 0; i < 2; i++) if (done == null || get(f.app, TWO[i]) == Float.parseFloat(done)) Settings.Global.putString(cr, TWO[i], o[i].equals("null") ? null : o[i]);
        p.edit().remove(OLD).remove(DONE).remove(GONE).commit(); Entries.changed(f.app, KEY);
    }
    static String summary(Context c, String now) {
        if (removed(c)) return "Off, because \"Remove animations\" is on in Accessibility"; float a = get(c, TWO[0]), b = get(c, TWO[1]); String v = App.of(c).prefs.getString(KEY, "1");
        return v.equals("1") && (a != 1 || b != 1) ? "Set in Developer options" : now;
    }
    /** true = nothing to choose while "Remove animations" is on, and the page says so. */
    static boolean refused(Activity a, String key, CharSequence title) {
        if (!KEY.equals(key) || !removed(a)) return false;
        new AlertDialog.Builder(a).setTitle(title).setMessage("\"Remove animations\" is on, so there is nothing to speed up. You find it in Settings under Accessibility.").setPositiveButton(android.R.string.ok, null).setOnDismissListener(d -> a.finish()).show(); return true;
    }
}
