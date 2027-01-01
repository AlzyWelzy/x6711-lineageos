package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.Log;
import java.text.*;
import java.time.DateTimeException;
import java.util.*;
import java.util.regex.*;
/** Old screenshots go to the bin of the phone, where they stay another 30 days. Done by CleanJob at night; before the first time the owner is asked, with the number.
 *  Only what is surely an untouched screenshot: the right folder in the phone itself (never the SD card), a name that Android's screenshot tool gives, no star. Edited ones and our pictures from games have other names. */
final class Shots {
    static final String KEY = "shot_keep"; private static final String OK = "saved_shot_ok", WAS = "saved_shot_was", GO = "shots.go", NO = "shots.no"; private static final int NOTE = 47;
    private static final Pattern NAME = Pattern.compile("Screenshot_(\\d{8}-\\d{6})(-display-\\d+|_[\\w .]+)?\\.(png|jpe?g|webp|avif|heic)", Pattern.CASE_INSENSITIVE); private static final long DAY = 86400;
    private final Features f; Shots(Features f) { this.f = f; }
    static int days(Context c) { return Integer.parseInt(App.of(c).prefs.getString(KEY, "0")); }
    private NotificationManager nm() { return f.app.getSystemService(NotificationManager.class); }
    void chosen() { nm().cancel(NOTE); f.prefs.edit().remove(OK).commit();   // off and on again is also a new choice: ask with the number
        CleanJob.update(f.app); if (days(f.app) > 0) work(); }
    private void work() { new Thread(() -> Features.safe(KEY, this::run)).start(); }
    /** Once a day from CleanJob, and right after the choice, so that the question comes while the owner is there. Not on the main thread. */
    synchronized void run() {
        int d = days(f.app); if (d == 0) return; Set<String> was = new HashSet<>(f.prefs.getStringSet(WAS, Set.of())); List<Uri> l = old(f.app, d); l.removeIf(u -> was.contains(u.getLastPathSegment())); if (l.isEmpty()) return;   // WAS = what we have put into the bin: one that the owner took back out stays for good
        if (f.prefs.getInt(OK, 0) != d) { ask(l.size(), d); return; }
        was.retainAll(known(f.app)); Set<String> moved = new HashSet<>(was); for (Uri u : l) was.add(u.getLastPathSegment()); f.prefs.edit().putStringSet(WAS, was).commit();   // before the change, also right after a crash
        int n = 0; for (Uri u : l) { if (days(f.app) != d) break; try { if (Recordings.trash(f.app, u, true) > 0) { n++; moved.add(u.getLastPathSegment()); } } catch (RuntimeException e) { Log.w(Features.TAG, "one screenshot stays: " + e); } }
        f.prefs.edit().putStringSet(WAS, moved).commit(); Log.i(Features.TAG, "old screenshots moved to the bin: " + n);
    }
    /** The numbers of all pictures, with those in the bin: only these are worth remembering. Not only our folder: Android may keep the bin in another one. */
    private static Set<String> known(Context c) {
        Set<String> s = new HashSet<>(); Bundle a = Recordings.args(false, "%"); a.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE);
        try (Cursor k = c.getContentResolver().query(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), new String[]{"_id"}, a, null)) { while (k != null && k.moveToNext()) s.add(k.getString(0)); } return s;
    }
    private PendingIntent pi(String a) { return PendingIntent.getBroadcast(f.app, 0, new Intent(f.app, FeatureReceiver.class).setAction(a), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT); }
    private void ask(int n, int d) {
        String s = (n == 1 ? "It is" : "They are") + " older than " + d + " days. In the bin you can still get " + (n == 1 ? "it" : "them") + " back for 30 days. Favourites in Google Photos go too. From then on this happens by itself.";
        nm().notify(NOTE, Features.note(f.app, "notices", "Notices", NotificationManager.IMPORTANCE_DEFAULT).setContentTitle(n == 1 ? "Move 1 old screenshot to the bin?" : "Move " + n + " old screenshots to the bin?").setContentText(s).setStyle(new Notification.BigTextStyle().bigText(s))
            .addAction(new Notification.Action.Builder(null, "Move to the bin", pi(GO)).build()).addAction(new Notification.Action.Builder(null, "Keep all", pi(NO)).build()).build());
    }
    boolean fired(String a) {
        if (GO.equals(a)) { nm().cancel(NOTE); f.prefs.edit().putInt(OK, days(f.app)).commit(); work(); return true; }
        if (NO.equals(a)) { nm().cancel(NOTE); f.prefs.edit().putString(KEY, "0").commit(); return true; } return false;
    }
    /** A wrong clock would make everything look old: only when the time from the network agrees. */
    static java.util.function.LongSupplier net = () -> SystemClock.currentNetworkTimeClock().millis();   // throws while the network has not told the time since the start
    static boolean clock() { try { return Math.abs(net.getAsLong() - System.currentTimeMillis()) < DAY * 1000; } catch (DateTimeException e) { return false; } }
    static List<Uri> old(Context c, int days) {
        List<Uri> l = new ArrayList<>(); if (!clock()) return l; long now = System.currentTimeMillis() / 1000, before = now - days * DAY, top = 0; Uri in = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Bundle a = Recordings.args(false, "Pictures/Screenshots/"); a.putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "_id"); SimpleDateFormat t = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT);
        try (Cursor k = c.getContentResolver().query(in, new String[]{"_id", "_display_name", "date_added", "is_favorite", "date_modified", "relative_path"}, a, null)) {
            while (k != null && k.moveToNext()) {
                long added = k.getLong(2), last = Math.max(added, k.getLong(4)); boolean odd = added + DAY < top; if (added <= now) top = Math.max(top, added);   // odd: Android counts the pictures, and one with a lower number is newer, so the clock was wrong when this one was made
                Matcher m = NAME.matcher(String.valueOf(k.getString(1))); if (added <= 0 || odd || k.getInt(3) != 0 || !m.matches() || !"Pictures/Screenshots/".equalsIgnoreCase(k.getString(5))) continue;
                try { long taken = t.parse(m.group(1)).getTime() / 1000; if (k.getLong(4) > Math.max(added, taken) + 3600) continue; last = Math.max(last, taken); }   // changed later: edited in place, stays
                catch (ParseException e) { continue; }
                if (last < before) l.add(ContentUris.withAppendedId(in, k.getLong(0)));
            }
        }
        return l;
    }
}
