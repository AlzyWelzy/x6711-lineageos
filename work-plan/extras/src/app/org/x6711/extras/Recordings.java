package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import java.util.*;
/** All call recordings in one list, SIM and WhatsApp, with the contact names, search, favourites and a recycle bin. Tap = play, long press = share, favourite, delete. */
public class Recordings extends Activity {
    static final class Rec { Uri uri; String file, title; long added, time, ms; boolean fav, card; }
    private static final Uri ALL = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL);
    private final List<Rec> all = new ArrayList<>(); private Ui ui; private ImageView binButton; private String typed = ""; private boolean bin, loaded;
    static final String COPY = "PhoneBackup/";   // the automatic copy on the card
    static Bundle args(boolean bin, String path) { Bundle b = new Bundle(); b.putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?"); b.putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, new String[]{path});
        b.putString(android.content.ContentResolver.QUERY_ARG_SQL_SORT_ORDER, MediaStore.MediaColumns.DATE_ADDED + " DESC"); if (bin) b.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY); return b; }
    static List<Rec> load(Context c, boolean bin) {
        List<Rec> l = query(c, ALL, args(bin, "%Recordings/Call recordings%")); if (bin) return l;
        // the automatic copy is listed only when it is the only one left, for example after the phone was reset
        Set<String> real = new HashSet<>(); for (Rec r : l) if (!r.card) real.add(r.file); l.removeIf(r -> r.card && real.contains(r.file)); return l;
    }
    /** Only what lies in the phone itself: nothing on a card is ever cleaned up, it may be the only copy. */
    static List<Rec> onPhone(Context c) { return query(c, MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), args(false, "Recordings/Call recordings/")); }
    private static List<Rec> query(Context c, Uri in, Bundle a) {
        List<Rec> l = new ArrayList<>(); String[] cols = {"_id", "_display_name", "date_added", "duration", "is_favorite", "relative_path"};
        try (Cursor k = c.getContentResolver().query(in, cols, a, null)) { int p = k == null ? -1 : k.getColumnIndex("relative_path"); while (k != null && k.moveToNext()) { Rec r = new Rec(); r.uri = ContentUris.withAppendedId(in, k.getLong(0)); r.file = String.valueOf(k.getString(1)); r.title = r.file; r.added = k.getLong(2); r.time = time(r.file, r.added); r.ms = k.getLong(3); r.fav = k.getInt(4) == 1; r.card = p >= 0 && String.valueOf(k.getString(p)).startsWith(COPY); l.add(r); } }
        l.sort((x, y) -> Long.compare(y.time, x.time)); return l;
    }
    private static final java.util.regex.Pattern TIME = java.util.regex.Pattern.compile(".*_(\\d{4}-\\d\\d-\\d\\d \\d\\d-\\d\\d-\\d\\d)[^_]*");
    /** When the call was, in seconds: from the file name (see SimCalls.file). date_added is only the day the system read the file in: a recording that was moved to the card, or a card in a new system, would all be "today". */
    static long time(String file, long added) {
        java.util.regex.Matcher m = TIME.matcher(file); if (m.matches()) try { return new java.text.SimpleDateFormat("yyyy-MM-dd HH-mm-ss", Locale.ROOT).parse(m.group(1)).getTime() / 1000; } catch (java.text.ParseException e) { /* not one of ours */ }
        return added;
    }
    static int trash(Context c, Uri u, boolean t) { ContentValues v = new ContentValues(); v.put(MediaStore.MediaColumns.IS_TRASHED, t ? 1 : 0); return c.getContentResolver().update(u, v, null, null); }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); ui = new Ui(this, ""); binButton = ui.button(R.drawable.ui_bin, 20, "Recycle bin", () -> turn(true)); ui.bar.addView(binButton);
        ui.list("Search name, number or date", s -> { typed = s; draw(); });
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, () -> { if (bin) turn(false); else finish(); });
    }
    private void turn(boolean b) { bin = b; loaded = false; all.clear(); reload(); }
    @Override protected void onStart() { super.onStart(); reload(); }
    private String sub(Rec r) { return android.text.format.DateUtils.formatDateTime(this, r.time * 1000, android.text.format.DateUtils.FORMAT_SHOW_DATE | android.text.format.DateUtils.FORMAT_SHOW_TIME | android.text.format.DateUtils.FORMAT_SHOW_YEAR) + ", " + android.text.format.DateUtils.formatElapsedTime(r.ms / 1000) + (r.card ? ", copy on the SD card" : ""); }
    private void reload() {
        ui.title.setText(bin ? "Recycle bin" : "Call recordings"); setTitle(ui.title.getText()); binButton.setVisibility(bin ? View.GONE : View.VISIBLE); draw(); final boolean w = bin;
        new Thread(() -> Features.safe("recordings", () -> { List<Rec> n = load(this, w); Map<String, String> names = new HashMap<>();
            for (Rec r : n) { int i = r.file.indexOf('_'); if (i < 1) continue; String num = r.file.substring(0, i); if (!num.matches("[+0-9*#]+")) continue;   // SIM recordings are called number_time
                if (!names.containsKey(num)) names.put(num, Contacts.name(this, num)); String nm = names.get(num); r.title = nm == null ? num : nm + " (" + num + ")"; }
            runOnUiThread(() -> { if (w != bin) return; loaded = true; all.clear(); all.addAll(n); draw(); }); })).start();
    }
    private void draw() {
        List<Ui.Item> l = new ArrayList<>(); if (bin && loaded && !all.isEmpty()) l.add(Ui.note("Deleted for ever after 30 days. Tap one to get it back."));
        for (Rec r : all) if ((r.title + " " + r.file + " " + sub(r)).toLowerCase().contains(typed)) { Ui.Item i = Ui.row((r.fav ? "\u2605 " : "") + r.title, sub(r), () -> { if (bin) menu(r); else open(r, Intent.ACTION_VIEW); }); i.hold = () -> menu(r); l.add(i); }
        ui.show(l, !loaded ? "" : bin ? "The recycle bin is empty" : typed.isEmpty() ? "No recordings yet" : "Nothing found");
    }
    private void open(Rec r, String action) {
        if (action.equals(Intent.ACTION_VIEW)) { startActivity(Player.of(this, r.uri, r.title)); return; }   // our own player: always there, and not stopped by a lock on another app
        Intent i = new Intent(action).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).setType("audio/*").putExtra(Intent.EXTRA_STREAM, r.uri); i.setClipData(ClipData.newRawUri("", r.uri));
        try { startActivity(Intent.createChooser(i, null)); } catch (ActivityNotFoundException | SecurityException e) { Toast.makeText(this, "No app can open this", Toast.LENGTH_LONG).show(); }
    }
    private int star(Rec r, int s) { ContentValues v = new ContentValues(); v.put(MediaStore.MediaColumns.IS_FAVORITE, s); return getContentResolver().update(r.uri, v, null, null); }
    private void menu(Rec r) {
        String[] n = bin ? new String[]{"Restore", "Delete for ever"} : new String[]{"Play", "Share", r.fav ? "Remove from favourites" : "Favourite (never cleaned up)", "Move to the recycle bin"};
        new AlertDialog.Builder(this).setTitle(r.title).setItems(n, (d, w) -> { try {
            if (bin) { if (w != 0) getContentResolver().delete(r.uri, null, null);
                else if (trash(this, r.uri, false) > 0 && CleanJob.days(this) > 0 && !r.fav && !r.card && star(r, 1) > 0) Toast.makeText(this, "Restored as a favourite, so that it is not cleaned up again", Toast.LENGTH_LONG).show(); }   // its age stays the same: without the star the next clean-up would take it again
            else if (w == 0) open(r, Intent.ACTION_VIEW); else if (w == 1) open(r, Intent.ACTION_SEND);
            else if (w == 2) star(r, r.fav ? 0 : 1); else trash(this, r.uri, true);
            reload(); } catch (RuntimeException e) { Toast.makeText(this, "Not possible: " + e.getMessage(), Toast.LENGTH_LONG).show(); } }).show();
    }
}
