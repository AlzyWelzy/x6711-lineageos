package org.x6711.extras;
import android.app.job.*;
import android.content.*;
import android.net.Uri;
import android.util.Log;
/** Once a day, while charging and unused: old call recordings and screenshots (see Shots) go to the recycle bin, where they stay another 30 days. Favourites and everything on the SD card are never touched. */
public class CleanJob extends JobService {
    private static final int ID = 6711;
    static void update(Context c) {
        JobScheduler s = c.getSystemService(JobScheduler.class); int days = days(c);
        if (days == 0 && Shots.days(c) == 0) s.cancel(ID); else if (s.getPendingJob(ID) == null) s.schedule(new JobInfo.Builder(ID, new ComponentName(c, CleanJob.class)).setPeriodic(86400000L).setRequiresCharging(true).setRequiresDeviceIdle(true).build());
    }
    static int days(Context c) { return Integer.parseInt(App.of(c).prefs.getString("rec_keep", "0")); }
    @Override public boolean onStartJob(JobParameters p) {
        if (days(this) == 0 && Shots.days(this) == 0) return false;
        new Thread(() -> { Features.safe(Shots.KEY, App.of(this).features.shots::run); try { if (days(this) > 0) Log.i(Features.TAG, "old recordings moved to the bin: " + clean(this, days(this))); } catch (RuntimeException e) { Log.e(Features.TAG, "clean", e); } jobFinished(p, false); }).start(); return true;
    }
    @Override public boolean onStopJob(JobParameters p) { return false; }
    static int clean(Context c, int days) {
        int n = 0; long before = System.currentTimeMillis() / 1000 - days * 86400L;
        for (Recordings.Rec r : Recordings.onPhone(c)) if (!r.fav && r.added > 0 && r.added < before)
            try { n += Recordings.trash(c, r.uri, true); } catch (RuntimeException e) { Log.w(Features.TAG, "one recording stays: " + e); }   // one bad file must not stop the rest
        return n;
    }
}
