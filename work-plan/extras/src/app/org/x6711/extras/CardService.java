package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.os.*;
import java.io.File;
import java.net.*;
import java.util.*;
/** Keeps the ":card" process alive while a job or the Wi-Fi sharing runs, with a notification. Gone when both are off. */
public class CardService extends Service {
    static final String CH = "card"; static final long IDLE = 10 * 60_000_000_000L; static CardShare share; static String code; private static boolean job; private final Handler h = new Handler(Looper.getMainLooper()); private PowerManager.WakeLock wl;
    @Override public IBinder onBind(Intent i) { return null; }
    /** Several kinds of work share it: a job of the system part and work of the pages themselves. The one that ends first must not switch it off for the others. */
    static void job(Context c, boolean on) { if (!on && (!job || CardJob.busy() || CardActivity.busyHere || GameVideos.ending)) return; job = on; Intent i = new Intent(c, CardService.class); if (on) c.startForegroundService(i); else try { c.startService(i); } catch (IllegalStateException e) { c.stopService(i); } }   // it ends itself when nothing is left to do
    static void share(Context c, boolean on, boolean phone, boolean write) { c.startForegroundService(new Intent(c, CardService.class).setAction(on ? "share" : "stop").putExtra("phone", phone).putExtra("write", write)); }
    @Override public int onStartCommand(Intent i, int f, int id) {
        String a = i == null ? null : i.getAction(); String err = null; if ("share".equals(a) && share == null) err = open(i.getBooleanExtra("phone", false), i.getBooleanExtra("write", false)); if ("stop".equals(a)) close();
        startForeground(67111, note()); if (err != null) android.widget.Toast.makeText(this, err, android.widget.Toast.LENGTH_LONG).show(); if (!job && share == null) stopSelf(); return START_NOT_STICKY;
    }
    private Notification note() {
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CH, "SD card tools", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, CardActivity.class).setAction(share != null ? "card_wifi" : CardActivity.page(CardJob.op)), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT); Notification.Builder b = new Notification.Builder(this, CH).setSmallIcon(R.drawable.ic).setOngoing(true).setContentIntent(open);
        if (share == null) return b.setContentTitle("Working with the SD card").setContentText("Do not take the card out").build();
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, CardService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        return b.setContentTitle(share.connected() ? "A computer is connected" : "Files are open on Wi-Fi").setContentText(share.url()).addAction(new Notification.Action.Builder(null, "Stop", stop).build()).build();
    }
    private String open(boolean phone, boolean write) {
        InterfaceAddress a = wifi(); if (a == null) return "Connect to Wi-Fi first"; Map<String, File> r = new LinkedHashMap<>(); File sd = CardJob.card(this); if (sd != null) r.put("SD card", sd); if (phone) r.put("Phone", CardJob.phone()); if (r.isEmpty()) return "No SD card found";
        try { share = new CardShare(a.getAddress(), a.getNetworkPrefixLength(), 8080, r, write, () -> h.post(this::stop)); } catch (java.io.IOException e) { android.util.Log.e(App.TAG, "share", e); return "Sharing could not start"; }
        code = share.newCode(); wl = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "x6711:share"); wl.acquire(6 * 3600_000L); h.postDelayed(watch, 5000); return null;
    }
    /** Every 5 seconds, only while sharing: ends it after 10 quiet minutes, when the Wi-Fi changes or when the card is gone. */
    private final Runnable watch = new Runnable() { boolean was; @Override public void run() {
        if (share == null) return; InterfaceAddress a = wifi(); boolean gone = !share.roots.values().iterator().next().canRead();
        if (gone || a == null || !a.getAddress().equals(share.addr) || System.nanoTime() - share.lastUse > IDLE || !wl.isHeld()) { stop(); return; }
        if (was != share.connected()) { was = !was; getSystemService(NotificationManager.class).notify(67111, note()); } h.postDelayed(this, 5000);
    } };
    private void stop() { close(); if (job) startForeground(67111, note()); else stopSelf(); }
    private void close() { h.removeCallbacks(watch); if (share != null) share.close(); share = null; code = null; if (wl != null && wl.isHeld()) wl.release(); }
    @Override public void onDestroy() { close(); super.onDestroy(); }
    /** The phone's own address on Wi-Fi or on its hotspot; never mobile data, never a VPN. */
    static InterfaceAddress wifi() {
        try { for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) if (n.isUp() && n.getName().matches("(wlan|swlan|ap)\\d+")) for (InterfaceAddress a : n.getInterfaceAddresses()) if (a.getAddress() instanceof Inet4Address && a.getAddress().isSiteLocalAddress()) return a; } catch (SocketException e) { /* none */ } return null;
    }
}
