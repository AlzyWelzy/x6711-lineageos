package org.x6711.extras;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
/** Kept alive by the system (persistent). Hands the hardware switches to the root helper and starts the call recorder. */
public class App extends Application implements SharedPreferences.OnSharedPreferenceChangeListener {
    static final String TAG = "X6711Extras";
    static final String[] ROOT_KEYS = {"callgain", "chglimit", "bypass", "vib", "dt2w", "cardcopy", "usbdrive", "gameui", "gameshot"};
    private android.os.FileObserver fo; SharedPreferences prefs; private VoipRecorder rec; SimRecorder sim;
    static App of(Context c) { return (App) c.getApplicationContext(); }
    @Override public void onCreate() {
        super.onCreate();
        if (getProcessName().endsWith(":pad")) return;   // touchpad for a computer: it never touches the settings file
        if (getProcessName().endsWith(":card")) { prefs = PreferenceManager.getDefaultSharedPreferences(this); return; }   // SD card pages: nothing else runs there
        PreferenceManager.setDefaultValues(this, R.xml.prefs, true);
        prefs = PreferenceManager.getDefaultSharedPreferences(this);
        prefs.edit().putString("usbdrive", "off").commit();   // never share the card again on its own after a restart
        prefs.registerOnSharedPreferenceChangeListener(this);
        CardAuto.sync(this, prefs);
        File d = new File(getFilesDir(), "ctl"); d.mkdirs();
        // the helper writes one line to "status" when a switch could not be applied, for example no SD card
        fo = new android.os.FileObserver(d, android.os.FileObserver.MOVED_TO) { @Override public void onEvent(int e, String n) { if ("status".equals(n)) new android.os.Handler(getMainLooper()).post(App.this::status); else if ("shot.png".equals(n)) GameUiShot.arrived(); else if ("wifi".equals(n)) new android.os.Handler(getMainLooper()).post(Auto::arrived); else if ("appdone".equals(n)) new android.os.Handler(getMainLooper()).post(() -> AppOut.arrived(App.this)); } };   // the only observer of this folder: Android keeps one per folder and process, a second one would replace it
        fo.startWatching();
        writeConfig();
        // the charger driver forgets direct power and the charge limit when the cable is pulled out: let the helper look again
        registerReceiver(new android.content.BroadcastReceiver() { @Override public void onReceive(Context c, android.content.Intent i) { writeConfig(); Session.publish(App.this); } }, new android.content.IntentFilter(android.content.Intent.ACTION_POWER_CONNECTED));
        Store.start(this);   // recordings left over from a crash or from before the first unlock
        rec = new VoipRecorder(this); sim = new SimRecorder(this, rec); sim.setEnabled(prefs.getBoolean("simrec", true));
        rec.setEnabled(prefs.getBoolean("voip", true));
        features = new Features(this); features.start(); Features.safe("first start", features.restart::first); DayMain.start(this); GameUi.start(this); GameMore.start(this);
        Auto.start(this);
        Keep.start(this);
    }
    @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        if (features != null && features.changed(key)) { Entries.changed(this, key); return; }
        Entries.changed(this, key);
        if ("cardrec".equals(key) || "spacewatch".equals(key)) CardAuto.sync(this, p);
        if ("simrec".equals(key)) sim.setEnabled(p.getBoolean("simrec", true));
        if ("voip".equals(key)) rec.setEnabled(p.getBoolean("voip", true)); else writeConfig();
    }
    Features features;
    void status() {
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(new File(getFilesDir(), "ctl/status")))) {
            String l = r.readLine(); if (l == null) return;
            if (l.startsWith("usbdrive=off ")) { prefs.edit().putString("usbdrive", "off").commit(); l = l.substring(13); }
            if (l.startsWith("notice=")) { getSystemService(android.app.NotificationManager.class).notify(71, Features.note(this, "notices", "Notices", android.app.NotificationManager.IMPORTANCE_DEFAULT).setContentTitle("Notice").setContentText(l.substring(7)).setStyle(new android.app.Notification.BigTextStyle().bigText(l.substring(7))).setAutoCancel(true).build()); return; }   // may come at night: a toast would be missed
            android.widget.Toast.makeText(this, l, android.widget.Toast.LENGTH_LONG).show();
        } catch (Exception e) { Log.e(TAG, "status", e); }
    }
    void stopRecording() { rec.h.post(() -> { if (!sim.stopByOwner()) rec.stopByOwner(); }); }
    /** key=value lines, read by /system/bin/x6711-extras.sh, which checks every value. */
    synchronized void writeConfig() {
        StringBuilder b = new StringBuilder();
        for (String k : ROOT_KEYS) { Object v = prefs.getAll().get(k); if (k.equals("bypass") && features != null && (features.watch.directPower() || features.game.directPower())) v = true; if (k.equals("chglimit") && DayFull.lifted(prefs)) v = "0"; if (v != null) b.append(k).append('=').append(v).append('\n'); }
        if (features != null) features.battery.direct();   // direct power needs 20% battery: looks again when the level gets there
        b.append(Features.rootLines(prefs));
        if (features != null) b.append(features.game.rootLines()).append(features.game.music()); b.append(GameMore.rootLines());
        b.append(Auto.rootLines());
        File d = new File(getFilesDir(), "ctl"); d.mkdirs(); File t = new File(d, "config.tmp");
        try (FileOutputStream o = new FileOutputStream(t)) { o.write(b.toString().getBytes()); o.getFD().sync(); }
        catch (Exception e) { Log.e(TAG, "config", e); later(true); return; }
        boolean ok = t.renameTo(new File(d, "config")); if (!ok) Log.e(TAG, "config rename failed"); later(!ok);
    }
    /** The storage is full: without another try the helper would stay with the old lines, for example apps that wait for a game that is over. */
    private android.os.Handler retry; private final Runnable rewrite = () -> Features.safe("config", this::writeConfig);
    private void later(boolean w) { if (retry == null) { if (!w) return; retry = new android.os.Handler(getMainLooper()); } retry.removeCallbacks(rewrite); if (w) retry.postDelayed(rewrite, 30000); }
}
