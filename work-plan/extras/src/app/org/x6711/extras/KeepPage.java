package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.text.InputType;
import android.text.format.DateUtils;
import android.view.WindowManager;
import android.widget.*;
import java.util.*;
/** Settings > Notifications > Keep messages. Opens only with the fingerprint or PIN, closes when it is left, and is never in a screenshot, a screen recording or the picture of the recent apps. */
public class KeepPage extends Activity {
    private static final int[] DAYS = {0, 1, 7, 30}; private static final String[] NAMES = {"Off", "1 day", "7 days", "30 days"}; private static final int STEP = 200;
    private Ui ui; private SharedPreferences p; private boolean open, bare; private String typed = ""; private int many = STEP; private List<KeepBox.Msg> list; private List<String> people = new ArrayList<>(), words = new ArrayList<>(); private final Map<String, String> apps = new HashMap<>(); private AlertDialog dialog;
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE); setRecentsScreenshotEnabled(false); p = App.of(this).prefs; ui = new Ui(this, getString(R.string.keep_t)); if (Keep.it == null) { finish(); return; }
        bare = !getSystemService(KeyguardManager.class).isDeviceSecure(); if (bare) { begin(); return; }   // without a screen lock nothing that was kept is shown, but everything can be switched off
        LockActivity.prompt(this, getString(R.string.keep_t), this::begin, c -> { if (!isDestroyed()) finish(); }); }
    @Override protected void onStop() { super.onStop(); if (open && !isFinishing() && !isChangingConfigurations()) finish(); }
    @Override protected void onDestroy() { if (dialog != null) dialog.dismiss(); super.onDestroy(); }
    private void begin() { open = true; ui.list("Search messages", s -> { typed = s; many = STEP; load(); }); draw(); load(); Keep.it.names((a, w) -> { people = new ArrayList<>(a); words = new ArrayList<>(w); draw(); }); }
    private void load() { if (bare || Keep.it == null) return; final String t = typed; Keep.it.load(t, many, l -> { if (isDestroyed() || !t.equals(typed)) return; list = l; draw(); }); }
    private void draw() {
        if (isDestroyed() || Keep.it == null) return; List<Ui.Item> l = new ArrayList<>(); int d = Keep.days(p); boolean r = Keep.rings(p);
        if (typed.isEmpty()) {
            l.add(Ui.row("Keep messages", d == 0 ? "Off" : "For " + NAMES[index(d)], this::days));
            l.add(toggle("Important messages ring", "As loud as your alarm, also when the phone is silent, for 20 seconds at most. Once in five minutes for each chat. Never in Do Not Disturb, during a call, a game or a recording.", r, Keep.RING));
            if (r) { l.add(Ui.row("People", people.isEmpty() ? "Nobody chosen" : String.join(", ", people), () -> names(true))); l.add(Ui.row("Words", words.isEmpty() ? "No words chosen" : String.join(", ", words), () -> names(false))); l.add(toggle("Also ring at night", "Otherwise quiet from 22:00 to 7:00", p.getBoolean(Keep.NIGHT, false), Keep.NIGHT)); }
            if (d > 0) l.add(Ui.row("Delete all now", null, this::deleteAll));
            l.add(Ui.note("Chats and SMS are read from their notifications, so this is missing: muted chats, a chat that is open on the screen, photos and hidden texts. Left out on purpose: one-time codes, apps under App lock and the second copy of a cloned app. Everything stays on this phone, and nothing from before you switched it on is there.")); }
        if (bare) l.add(Ui.note("Set a screen lock with a PIN or pattern to read or keep messages."));
        else if (d > 0) { if (typed.isEmpty()) l.add(Ui.header("Kept messages")); if (list == null) l.add(Ui.note("One moment")); else if (list.isEmpty()) l.add(Ui.note(typed.isEmpty() ? "Nothing yet" : "Nothing found"));
            else { for (KeepBox.Msg m : list) { Ui.Item i = Ui.row(m.chat.isEmpty() ? m.who : m.who + ", " + m.chat, GameInbox.cut(m.body, 300) + "\n" + app(m.pkg) + ", " + time(m.at), () -> one(m)); i.loader = () -> GameUi.icon(this, m.pkg); l.add(i); } if (list.size() >= many) l.add(Ui.row("Show older messages", null, () -> { many += STEP; load(); })); } }
        ui.show(l, ""); }
    private String app(String pkg) { return apps.computeIfAbsent(pkg, x -> GameUi.name(this, x)); }
    private String time(long t) { return DateUtils.formatDateTime(this, t, DateUtils.FORMAT_SHOW_TIME | (DateUtils.isToday(t) ? 0 : DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH)); }
    private static int index(int d) { for (int i = 0; i < DAYS.length; i++) if (DAYS[i] == d) return i; return 0; }
    private Ui.Item toggle(String t, String s, boolean on, String key) { Ui.Item i = Ui.row(t, s, () -> { if (!on && noLock()) return; p.edit().putBoolean(key, !on).commit(); draw(); if (!on && key.equals(Keep.RING) && people.isEmpty() && words.isEmpty()) names(true); }); i.on = on; return i; }
    private boolean noLock() { if (bare) LockActivity.needScreenLock(this); return bare; }
    /** Every pop-up is as hidden as the page. */
    private void show(AlertDialog.Builder b) { if (dialog != null) dialog.dismiss(); dialog = b.create(); dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE); dialog.show(); }

    private void days() { show(new AlertDialog.Builder(this).setTitle("Keep messages").setNegativeButton(android.R.string.cancel, null).setSingleChoiceItems(NAMES, index(Keep.days(p)), (x, i) -> { x.dismiss(); if (i == 0 && Keep.days(p) > 0) sure("Switch off?", "All kept messages are deleted.", "Switch off", () -> choose(0)); else if (i == 0 || !noLock()) choose(DAYS[i]); })); }
    private void choose(int d) { Keep.it.choose(d); list = null; draw(); load(); }
    private void deleteAll() { sure("Delete all kept messages?", "They cannot be brought back.", "Delete", () -> Keep.it.deleteAll(this::load)); }
    private void sure(String t, String s, String yes, Runnable r) { show(new AlertDialog.Builder(this).setTitle(t).setMessage(s).setNegativeButton(android.R.string.cancel, null).setPositiveButton(yes, (x, i) -> r.run())); }
    private void one(KeepBox.Msg m) { Intent i = getPackageManager().getLaunchIntentForPackage(m.pkg); AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(m.who).setMessage(m.body).setNegativeButton("Close", null).setNeutralButton("Delete", (x, w) -> Keep.it.erase(m.id, this::load)); if (i != null) b.setPositiveButton("Open " + app(m.pkg), (x, w) -> startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))); show(b); }

    // ---- who and what may ring
    private void names(boolean who) { List<String> l = who ? people : words; AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(who ? "People" : "Words").setNegativeButton("Close", null); if (l.size() < KeepLogic.PICKS) b.setPositiveButton("Add", (x, i) -> add(who)); if (l.isEmpty()) { if (who) b.setMessage("Nobody chosen yet"); else b.setMessage("No words chosen yet"); } else b.setItems(l.toArray(new String[0]), (x, i) -> { String s = l.get(i); sure("Remove " + s + "?", "", "Remove", () -> { l.remove(s); save(); }); }); show(b); }
    private void add(boolean who) {
        AutoCompleteTextView t = new AutoCompleteTextView(this); t.setSingleLine(); t.setThreshold(1); t.setHint(who ? "Name of the person or group" : "Word, for example urgent"); t.setInputType(InputType.TYPE_CLASS_TEXT | (who ? InputType.TYPE_TEXT_FLAG_CAP_WORDS : 0) | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); FrameLayout f = new FrameLayout(this); f.setPadding(ui.px(24), ui.px(8), ui.px(24), 0); f.addView(t);
        if (who) new Thread(() -> Keep.safe("contacts", () -> { List<String> c = contacts(); runOnUiThread(() -> t.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, c))); }), "keep-contacts").start();
        show(new AlertDialog.Builder(this).setTitle(who ? "Add a person" : "Add a word").setMessage(who ? "Exactly as the name is shown in the message" : "Rings when this word is in a message").setView(f).setNegativeButton(android.R.string.cancel, null).setPositiveButton("Add", (x, i) -> put(who, t.getText().toString()))); }
    void put(boolean who, String s) { s = GameInbox.clean(s, KeepLogic.NAME); List<String> l = who ? people : words; if (s.length() < 2 || l.contains(s) || l.size() >= KeepLogic.PICKS) return; l.add(s); save(); }
    private void save() { Keep.it.names(new ArrayList<>(people), new ArrayList<>(words), this::draw); }
    private List<String> contacts() { Set<String> r = new TreeSet<>(String.CASE_INSENSITIVE_ORDER); try (Cursor q = getContentResolver().query(ContactsContract.Contacts.CONTENT_URI, new String[]{ContactsContract.Contacts.DISPLAY_NAME_PRIMARY}, null, null, null)) { while (q != null && q.moveToNext()) if (q.getString(0) != null) r.add(q.getString(0)); } return new ArrayList<>(r); }
}
