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
    static final String[] ROOT_KEYS = {"callgain", "chglimit", "bypass", "vib", "dt2w", "cardcopy", "usbdrive"};
    private android.os.FileObserver fo; SharedPreferences prefs; private VoipRecorder rec;
    static App of(Context c) { return (App) c.getApplicationContext(); }
    @Override public void onCreate() {
        super.onCreate();
        PreferenceManager.setDefaultValues(this, R.xml.prefs, true);
        prefs = PreferenceManager.getDefaultSharedPreferences(this);
        prefs.edit().putString("usbdrive", "off").commit();   // never share the card again on its own after a restart
        prefs.registerOnSharedPreferenceChangeListener(this);
        File d = new File(getFilesDir(), "ctl"); d.mkdirs();
        // the helper writes one line to "status" when a switch could not be applied, for example no SD card
        fo = new android.os.FileObserver(d, android.os.FileObserver.MOVED_TO) { @Override public void onEvent(int e, String n) { if ("status".equals(n)) new android.os.Handler(getMainLooper()).post(App.this::status); } };
        fo.startWatching();
        writeConfig();
        // the charger driver forgets direct power and the charge limit when the cable is pulled out: let the helper look again
        registerReceiver(new android.content.BroadcastReceiver() { @Override public void onReceive(Context c, android.content.Intent i) { writeConfig(); } }, new android.content.IntentFilter(android.content.Intent.ACTION_POWER_CONNECTED));
        rec = new VoipRecorder(this);
        rec.setEnabled(prefs.getBoolean("voip", true));
    }
    @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        Entries.changed(this, key);
        if ("voip".equals(key)) rec.setEnabled(p.getBoolean("voip", true)); else writeConfig();
    }
    void status() {
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(new File(getFilesDir(), "ctl/status")))) {
            String l = r.readLine(); if (l == null) return;
            if (l.startsWith("usbdrive=off ")) { prefs.edit().putString("usbdrive", "off").commit(); l = l.substring(13); }
            android.widget.Toast.makeText(this, l, android.widget.Toast.LENGTH_LONG).show();
        } catch (Exception e) { Log.e(TAG, "status", e); }
    }
    void stopRecording() { rec.stopByOwner(); }
    /** key=value lines, read by /system/bin/x6711-extras.sh, which checks every value. */
    synchronized void writeConfig() {
        StringBuilder b = new StringBuilder();
        for (String k : ROOT_KEYS) { Object v = prefs.getAll().get(k); if (v != null) b.append(k).append('=').append(v).append('\n'); }
        File d = new File(getFilesDir(), "ctl"); d.mkdirs(); File t = new File(d, "config.tmp");
        try (FileOutputStream o = new FileOutputStream(t)) { o.write(b.toString().getBytes()); o.getFD().sync(); }
        catch (Exception e) { Log.e(TAG, "config", e); return; }
        if (!t.renameTo(new File(d, "config"))) Log.e(TAG, "config rename failed");
    }
}
