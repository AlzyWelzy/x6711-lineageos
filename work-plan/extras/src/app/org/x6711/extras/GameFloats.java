package org.x6711.extras;
import android.content.*;
import android.content.pm.*;
import android.graphics.drawable.*;
import android.os.*;
import android.widget.*;
import java.util.*;
/** Any app in a small window over the game: the owner's list of up to six, and the page where it is chosen. Chat apps are always offered and are not part of the list. */
final class GameFloats {
    static final String KEY = "ui_m_floats"; static final int MOST = 6;
    /** The chosen ones that can still be opened. */
    static List<String> chosen(Context c) { List<String> r = new ArrayList<>(), no = GameUiFloat.chats(c, ""); for (String p : GameUi.opt(c, null, KEY, "").split(",")) if (p.matches("[A-Za-z0-9_.]{3,200}") && !no.contains(p) && !r.contains(p) && r.size() < MOST && fits(c, p)) r.add(p); return r; }
    static String words(Context c) { List<String> l = new ArrayList<>(); for (String p : chosen(c)) l.add(GameUi.name(c, p)); return l.isEmpty() ? "Chat apps, and up to six you choose" : "Chat apps, " + String.join(", ", l); }
    /** Android opens an app in a small window only if the app allows another size. */
    static boolean fits(Context c, String pkg) {
        Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg); if (i == null) return false; ResolveInfo r = c.getPackageManager().resolveActivity(i, 0); if (r == null || r.activityInfo == null) return true;
        try { return (Boolean) ActivityInfo.class.getMethod("isResizeableMode", int.class).invoke(null, (Integer) H.field(r.activityInfo, "resizeMode")); } catch (ReflectiveOperationException | RuntimeException e) { return true; } }
    /** null = it opens. */
    static String open(App a, String pkg) { if (GameMore.it != null && GameMore.it.isCall()) return "Not during a call"; return fits(a, pkg) && GameUiFloat.open(a, pkg) ? null : "This app cannot open in a small window"; }

    static void page(GameUiPage a, GameUiKit k, LinearLayout page) {
        TextView t = k.label("In the game, open the panel and tap Apps. Chat apps are always there. Choose up to six more here. The app opens in a small window that you can move and close. Some games pause behind it.", 14, GameUiKit.SMALL, k.soft); t.setPadding(k.px(8), k.px(4), k.px(8), k.px(4)); page.addView(t);
        final List<String> on = new ArrayList<>(chosen(a)); final Set<String> no = new HashSet<>(GameUi.engine(a).games()); no.addAll(GameUiFloat.chats(a, "")); no.add(a.getPackageName()); final Map<String, String> names = new HashMap<>();
        for (ResolveInfo r : a.getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) { String p = r.activityInfo.packageName; if (!no.contains(p) && !names.containsKey(p) && fits(a, p)) names.put(p, String.valueOf(r.activityInfo.applicationInfo.loadLabel(a.getPackageManager()))); }
        List<String> all = new ArrayList<>(names.keySet()); all.sort((x, y) -> on.contains(x) != on.contains(y) ? (on.contains(x) ? -1 : 1) : names.get(x).compareToIgnoreCase(names.get(y))); final GameUiKit.Group c = k.new Group(page, "Apps"); final Map<GameUiKit.Row, String> rows = new LinkedHashMap<>();
        for (String p : all) { final GameUiKit.Row[] r = new GameUiKit.Row[1]; r[0] = c.toggle(names.get(p), null, on.contains(p), yes -> {
                if (yes && on.size() >= MOST) { r[0].toggle.set(false, true); r[0].setStateDescription("Off"); Toast.makeText(a, "Six apps are the most", Toast.LENGTH_SHORT).show(); return; }
                on.remove(p); if (yes) on.add(p); GameUi.engine(a).set(null, KEY, String.join(",", on)); }); r[0].pic(new ColorDrawable(0)); rows.put(r[0], p); }
        t = k.label("Apps that cannot be made smaller are not in this list.", 14, GameUiKit.SMALL, k.soft); t.setPadding(k.px(8), k.px(16), k.px(8), k.px(4)); page.addView(t); final Context app = a.getApplicationContext(); final Handler h = new Handler(Looper.getMainLooper());
        new Thread(() -> { for (Map.Entry<GameUiKit.Row, String> e : rows.entrySet()) { Drawable d = GameUi.icon(app, e.getValue()); h.post(() -> e.getKey().pic(d)); } }, "game-icons").start(); }
}
