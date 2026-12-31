package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
/**
 * Notices a fake-card test that was cut off (power loss, restart). The test writes small pieces to empty places and puts the old content back at the end; if it never got there,
 * this says so once at the next start or when the card is put in again. The receiver is switched off in the manifest and switched on only from the start of a test until
 * everything is put back, so it costs nothing at any other time. It never touches the card itself: the repair has to disconnect the card, so the owner starts it.
 */
public class CardCut extends BroadcastReceiver {
    static final int NOTE = 67114; private static long before;
    private static SharedPreferences p(Context c) { return c.getSharedPreferences("card", Context.MODE_PRIVATE); }
    /** 0 = nothing open, above 0 = number of the job that began and has not reported its end, -1 = the end was reported, but something could not be put back. */
    static long state(Context c, String card) { return p(c).getLong("cut-" + card, 0); }
    private static void set(Context c, String card, long v) {
        SharedPreferences.Editor e = p(c).edit(); if (v == 0) e.remove("cut-" + card); else e.putLong("cut-" + card, v); e.commit(); boolean on = false; for (Map.Entry<String, ?> x : p(c).getAll().entrySet()) on |= x.getKey().startsWith("cut-") && (Long) x.getValue() > 0;
        c.getPackageManager().setComponentEnabledSetting(new ComponentName(c, CardCut.class), on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP | PackageManager.SYNCHRONOUS);   // written to the disk at once: the power may fail in the next second
        if (v <= 0) c.getSystemService(NotificationManager.class).cancel(NOTE);
    }
    /** Before the system part is asked to test or to repair. */
    static void begin(Context c, String card, long job) { before = state(c, card); set(c, card, job); }
    /** Only the system part knows whether something is left; it says "undo 0" or "undo 1". Without that line it did not get to the card at all. */
    static void end(Context c, String card, List<String> lines) { set(c, card, lines.contains("undo\t0") ? 0 : lines.contains("undo\t1") ? -1 : before); }
    static void forget(Context c, String card) { if (state(c, card) != 0) set(c, card, 0); }

    @Override public void onReceive(Context c, Intent i) {
        String a = i.getAction(); if (!Intent.ACTION_BOOT_COMPLETED.equals(a) && !Intent.ACTION_MEDIA_MOUNTED.equals(a)) return;
        final PendingResult r = goAsync(); final Context x = c.getApplicationContext(); CardJob.UI.postDelayed(() -> { look(x); if (r != null) r.finish(); }, 5000);   // the end of a test connects the card too, a moment before its result is there
    }
    static void look(Context c) {
        File sd = CardJob.card(c); if (sd == null || CardJob.busy()) return; long v = state(c, sd.getName()); if (v <= 0) return;
        try { List<String> l = Files.readAllLines(new File(CardJob.ctl(c), "cardresult").toPath(), StandardCharsets.UTF_8); if (!l.isEmpty() && l.get(0).equals("id=" + v) && l.contains("undo\t0")) { set(c, sd.getName(), 0); return; } } catch (IOException e) { /* no result: it was cut off */ }
        NotificationManager n = c.getSystemService(NotificationManager.class); n.createNotificationChannel(new NotificationChannel("carddone", "SD card results", NotificationManager.IMPORTANCE_DEFAULT)); String t = "Tap to finish it. Please do not save anything new on the card before.";
        n.notify(NOTE, new Notification.Builder(c, "carddone").setSmallIcon(R.drawable.ic).setAutoCancel(true).setOnlyAlertOnce(true).setContentTitle("The SD card test was cut off").setContentText(t).setStyle(new Notification.BigTextStyle().bigText(t)).setContentIntent(PendingIntent.getActivity(c, 4, new Intent(c, CardActivity.class).setAction("card_check"), PendingIntent.FLAG_IMMUTABLE)).build());
    }
}
