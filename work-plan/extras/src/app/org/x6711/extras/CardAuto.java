package org.x6711.extras;
import android.app.*;
import android.app.job.*;
import android.content.*;
import android.provider.MediaStore;
import java.io.File;
import java.util.*;
/** Two optional helpers, both off at first. "cardrec": after a call, moves the finished recording to the card. "spacewatch": looks once a day and says when the phone is nearly full, once. */
public class CardAuto extends JobService {
    static final int REC = 671, SPACE = 672; static final String DIR = "Recordings/Call recordings";
    static void sync(Context c, SharedPreferences p) {
        JobScheduler js = c.getSystemService(JobScheduler.class); if (p.getBoolean("cardrec", false)) { if (js.getPendingJob(REC) == null) rec(c, 240_000); }   /* first look at what is there: a recording from just before a restart */ else js.cancel(REC);
        if (!p.getBoolean("spacewatch", false)) { js.cancel(SPACE); told(c).delete(); } else if (js.getPendingJob(SPACE) == null) js.schedule(new JobInfo.Builder(SPACE, new ComponentName(c, CardAuto.class)).setPeriodic(24 * 3600_000L).setRequiresDeviceIdle(true).setPersisted(true).build());
    }
    /** The switches are changed in the main process, this runs in another one: read them again from the disk. */
    @SuppressWarnings("deprecation") private boolean on(String k) { return getSharedPreferences(getPackageName() + "_preferences", MODE_MULTI_PROCESS).getBoolean(k, false); }
    /** Names of all recordings with a star. null = the system did not answer. Only the phone's own file has the star: moved to the card, a favourite would lose it. */
    static Set<String> stars(Context c) {
        try (android.database.Cursor k = c.getContentResolver().query(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), new String[]{"_display_name"}, "is_favorite=1", null, null)) { if (k == null) return null; Set<String> s = new HashSet<>(); while (k.moveToNext()) s.add(k.getString(0)); return s; }
        catch (RuntimeException e) { android.util.Log.e(App.TAG, "favourites", e); return null; }
    }
    private void again(long later) { if (on("cardrec")) rec(this, later); }
    /** later = 0: sleep until a sound file is added; otherwise look again after that time. */
    static void rec(Context c, long later) {
        JobInfo.Builder b = new JobInfo.Builder(REC, new ComponentName(c, CardAuto.class)); if (later > 0) b.setMinimumLatency(later); else b.addTriggerContentUri(new JobInfo.TriggerContentUri(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS)).setTriggerContentUpdateDelay(60_000).setTriggerContentMaxDelay(600_000);
        c.getSystemService(JobScheduler.class).schedule(b.build());
    }
    // ---- the reminder: once, then again only when there was room in between, or after two weeks
    static final long AGAIN = 14 * 86400_000L;
    /** Holds the time of the last reminder. A plain file, because two processes use it. */
    private static File told(Context c) { return new File(c.getFilesDir(), "card-space-told"); }
    /** last = 0: not told since there was room. A clock that was set back does not make it silent for longer than two weeks. */
    static boolean due(long last, long now) { return last == 0 || now - last >= AGAIN || last - now >= AGAIN; }
    static void space(Context c, long free, long total, long now) {
        File f = told(c); if (total <= 0) return; if (free >= total / 100 * 12) { f.delete(); return; }   // room again. A little more than the limit, so that one photo more or less does not count as a change
        if (free >= total / 10 || CardJob.card(c) == null) return; long last = 0; try { last = Long.parseLong(new String(java.nio.file.Files.readAllBytes(f.toPath()), "US-ASCII").trim()); } catch (java.io.IOException | NumberFormatException e) { /* not told yet */ }
        if (!due(last, now)) return; try { java.nio.file.Files.write(f.toPath(), String.valueOf(now).getBytes("US-ASCII")); } catch (java.io.IOException e) { android.util.Log.e(App.TAG, "reminder", e); return; }   // cannot remember it: better silent than every day
        NotificationManager n = c.getSystemService(NotificationManager.class); n.createNotificationChannel(new NotificationChannel("space", "Phone nearly full", NotificationManager.IMPORTANCE_DEFAULT));
        n.notify(67112, new Notification.Builder(c, "space").setSmallIcon(R.drawable.ic).setAutoCancel(true).setContentTitle("The phone is nearly full").setContentText("Tap to choose old photos and videos to move to the SD card").setContentIntent(PendingIntent.getActivity(c, 3, new Intent(c, CardActivity.class).setAction("card_move"), PendingIntent.FLAG_IMMUTABLE)).build());
    }
    @Override public boolean onStopJob(JobParameters p) { return false; }
    @Override public boolean onStartJob(JobParameters p) {
        if (p.getJobId() == SPACE) { if (on("spacewatch")) { File f = CardJob.phone(); space(this, f.getUsableSpace(), f.getTotalSpace(), System.currentTimeMillis()); } return false; }
        if (!on("cardrec")) return false;
        Set<String> star = stars(this); File[] a = star == null ? null : new File(CardJob.phone(), DIR).listFiles(); long now = System.currentTimeMillis(); boolean fresh = false; List<String> l = new ArrayList<>();
        if (a != null) for (File f : a) if (f.isFile() && !f.getName().startsWith(".") && !star.contains(f.getName())) { if (now - f.lastModified() < 180_000) fresh = true; else l.add(DIR + "/" + f.getName()); }
        boolean again = fresh, busy = CardJob.busy() || CardActivity.busyHere; if (l.isEmpty() || CardJob.card(this) == null || busy) { again(again || busy ? 240_000 : 0); return false; }   // no card: the recordings simply stay on the phone
        CardJob.start(this, "move", l, null, r -> new Thread(() -> {
            Set<String> late = stars(this); List<String> go = new ArrayList<>(); for (String s : r) { CardMover.Line m = CardMover.result(s); if (late != null && m != null && !late.contains(m.rel.substring(m.rel.lastIndexOf('/') + 1))) go.add(s); }   // it may have got its star during the copy
            CardJob.afterMove(this, go); CardJob.UI.post(() -> { again(again ? 240_000 : 0); jobFinished(p, false); }); }).start()); return true;
    }
}
