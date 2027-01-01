package org.x6711.extras;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import java.util.*;
/** Puts the switches on the Settings pages where they belong. Settings asks for the list, draws the rows itself and calls back for every change. */
public class Entries extends ContentProvider {
    static final String AUTH = "org.x6711.extras.settings", S = "com.android.settings.", C = S + "category.ia.";
    static final class E { String key, page, group, title, summary; int order; boolean sw; String[] words; }
    static final List<E> ALL = new ArrayList<>();
    static E add(String page, String group, int order, String key, String title, String summary, boolean sw, String... words) {
        E e = new E(); e.page = page; e.group = group; e.order = order; e.key = key; e.title = title; e.summary = summary; e.sw = sw; e.words = words; ALL.add(e); return e; }
    static {
        add("sound", null, -145, "x6711_rec", "Call recording", null, false);
        add("sound", "x6711_rec", -144, "simrec", "Record SIM calls automatically", "Works with every phone app. Saved in Recordings/Call recordings; you see a notification while it records. The phone does not tell the other person: you are responsible for that where the law requires it. Emergency calls are never recorded.", true, "call recorder", "record call");
        add("sound", "x6711_rec", -143, "voip", "Record WhatsApp calls automatically", "Both voices are saved in Recordings/Call recordings. You see a notification while it records.", true, "call recorder", "whatsapp", "record call");
        add("battery", "charging_category", 51, "bypass", "Direct power", "While plugged in, run from the charger and let the battery rest. Less heat when gaming. From 20% battery; below that it charges as usual.", true, "bypass charging", "gaming", "charger");
        add("display", "category_other", 12, "dt2w", "Double tap to wake", "Tap the dark screen twice to turn it on", true, "tap to wake", "screen on");
        add("storage", null, 150, "x6711_sd", "SD card", null, false);
        add("storage", "x6711_sd", 151, "cardcopy", "Copy new files to the SD card", "Photos, videos, recordings, music and documents, while charging. Nothing is ever deleted.", true, "backup", "photos", "sd card");
        add("storage", "x6711_sd", 152, "cardrec", "Keep call recordings on the SD card", "Each new recording moves to the card a few minutes after the call. There it is not locked: anyone who has the card can listen to it. Without a card it stays on the phone. Favourites always stay on the phone.", true, "record call", "whatsapp", "call recorder");
        add("storage", "x6711_sd", 154, "spacewatch", "Tell me when the phone is nearly full", "Then you can choose old photos and videos to move to the card. One reminder, not every day.", true, "free up space", "storage full", "reminder");
    }
    static { Rows.fill(); DayMain.rows(); }
    static E find(String k) { for (E e : ALL) if (e.key.equals(k)) return e; return null; }
    static void changed(Context c, String key) { for (String m : new String[]{"isChecked", "getDynamicSummary"}) c.getContentResolver().notifyChange(Uri.parse("content://" + AUTH + "/" + m + "/" + key), null); }

    private Bundle bundle(E e) {
        Bundle b = new Bundle(); b.putString(S + "category", C + e.page); b.putString(S + "keyhint", e.key); b.putString(S + "title", e.title); b.putInt(S + "order", e.order);
        if (e.summary != null) b.putString(S + "summary", e.summary); if (e.group != null) b.putString(S + "group_key", e.group);
        if (e.sw) b.putString(S + "switch_uri", "content://" + AUTH + "/"); if (e.words.length > 0) b.putStringArray(S + "keywords", e.words);
        return b;
    }
    /** Only Settings (it runs as the system user) and this app itself. */
    private static boolean allowed() { int u = Binder.getCallingUid(); return u % 100000 == android.os.Process.SYSTEM_UID || u == 0 || u == android.os.Process.myUid(); }
    @Override public Bundle call(String authority, String method, String arg, Bundle x) {
        String key = x == null ? null : x.getString(S + "keyhint"); Bundle r = new Bundle();
        if (!allowed()) throw new SecurityException("not for this app");
        SharedPreferences p = App.of(getContext()).prefs;
        if (p == null && !method.equals("getEntryData")) { r.putBoolean("set_checked_error", true); return r; }
        Features fe = App.of(getContext()).features; Bundle own = fe == null ? null : fe.answer(method, key, x); if (own != null) return own;
        switch (method) {
            case "getEntryData":
                if (key != null) { E e = find(key); return e == null ? null : bundle(e); }
                ArrayList<Bundle> l = new ArrayList<>(); for (E e : ALL) l.add(bundle(e)); r.putParcelableArrayList("entry_data", l); return r;
            case "isChecked": r.putBoolean("checked_state", p.getBoolean(key, false)); return r;
            case "onCheckedChanged":
                boolean known = find(key) != null && find(key).sw;
                r.putBoolean("set_checked_error", !known || !p.edit().putBoolean(key, x.getBoolean("checked_state")).commit()); return r;
            case "getDynamicSummary": r.putString(S + "summary", Choice.current(getContext(), key)); return r;
        }
        return null;
    }
    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri u, String[] a, String b, String[] c, String d) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String a, String[] b) { return 0; }
    @Override public int update(Uri u, ContentValues v, String a, String[] b) { return 0; }
}
