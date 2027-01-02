package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.os.*;
import android.util.Log;
import java.util.Arrays;
/** Starts and stops the optional features. A feature that is off has no listener, no timer and no thread. */
final class Features {
    static final String TAG = "X6711Features";
    final App app; final SharedPreferences prefs; final Handler h;
    final Anim anim; final Multi multi; final Shots shots;
    final AppWatch watch; final AppVolume volume; final Louder louder; final Ringer ringer; final Guard guard; final NightRestart restart; final Battery battery; final GameEngine game; final Dns dns; final AutoOff radios;
    Features(App a) {
        app = a; prefs = a.prefs; h = new Handler(a.getMainLooper());
        anim = new Anim(this); multi = new Multi(this); shots = new Shots(this);
        watch = new AppWatch(this); volume = new AppVolume(this); louder = new Louder(this); ringer = new Ringer(this); guard = new Guard(this); restart = new NightRestart(this); battery = new Battery(this); game = new GameEngine(this); dns = new Dns(this); radios = new AutoOff(this);
    }
    /** Apps on a card that is joined with the phone storage appear only when the card is ready, after this app has started. */
    private final BroadcastReceiver card = new BroadcastReceiver() { @Override public void onReceive(Context x, Intent i) { safe("apps on the card", watch::update); safe("apps on the card", volume::update); } };
    void start() {
        safe("card", () -> app.registerReceiver(card, new IntentFilter(Intent.ACTION_EXTERNAL_APPLICATIONS_AVAILABLE), Context.RECEIVER_EXPORTED));   // only the system can send this
        // one-shot requests to the root helper must not fire again after a restart
        prefs.edit().putString("locknow", "0").putString("battinfo", "0").putString(Diary.KEY, "0").putString("ota", "0").putString("otaback", "0").putString("smsop", "0").commit();
        safe("game", game::start); safe("watch", watch::update); safe("open games", game::resync); safe("volume", volume::update); safe("louder", louder::start); safe("installs", this::installs); safe("ringer", ringer::update); safe("guard", guard::update);
        safe("restart", restart::update); safe("battery", battery::update); safe("dns", dns::update); safe("radios", radios::update); safe("clean", () -> CleanJob.update(app)); safe("versions", () -> Updates.update(app)); safe("update", () -> Ota.started(app)); safe("backup", () -> BackupPage.started(app)); safe("wallet", () -> AppOut.wallet(app));
        safe(Anim.KEY, anim::update); safe(Multi.KEY, multi::update);
    }
    /** Called for every changed setting. true = it is ours and the root helper has nothing to do with it. */
    boolean changed(String k) {
        if (k == null) return false; if (DayMain.changed(k)) return true;
        if (Keep.changed(k)) return true;
        if (k.equals("lock_apps") || k.startsWith("prof_")) safe(k, () -> { installs(); watch.update(); });
        else if (k.startsWith("vol_")) safe(k, () -> { installs(); volume.update(); });
        else if (k.equals(Louder.KEY)) safe(k, louder::update);
        else if (k.startsWith("ring_")) safe(k, ringer::update);
        else if (k.startsWith("g_")) safe(k, guard::update);
        else if (k.startsWith("restart_")) safe(k, restart::update);
        else if (k.startsWith("chg_")) safe(k, battery::update);
        else if (k.equals(Anim.KEY)) safe(k, anim::update);
        else if (k.equals(Multi.KEY)) safe(k, multi::update);
        else if (k.equals(Shots.KEY)) safe(k, shots::chosen);
        else if (k.equals("rec_keep")) safe(k, () -> CleanJob.update(app));
        else if (k.startsWith("up_")) { if (k.equals(Updates.AUTO)) safe(k, () -> Updates.update(app)); }
        else if (k.equals("dns")) safe(k, dns::chosen);
        else if (k.equals(AutoOff.WIFI) || k.equals(AutoOff.BT)) safe(k, radios::update);
        else return k.startsWith("saved_") || k.equals("applock_grace");   // clip, locknow and battinfo go to the root helper
        String row = k.startsWith("prof_") ? "list_speed" : k.startsWith("vol_") ? "list_volume" : k.equals("lock_apps") ? "list_lock" : null; if (row != null) Entries.changed(app, row);
        return true;
    }
    /** An app that is installed again gets a new number. Listens only while some app has a lock, a speed or a volume of its own. */
    private boolean listening; private final BroadcastReceiver added = new BroadcastReceiver() { @Override public void onReceive(Context x, Intent i) { safe("installed", watch::update); safe("installed", volume::update); } };
    private void installs() {
        boolean w = !AppWatch.locked(prefs).isEmpty() || AppWatch.count(prefs, "prof_") + AppWatch.count(prefs, "vol_") > 0; if (w == listening) return; listening = w;
        if (!w) { app.unregisterReceiver(added); return; }
        IntentFilter i = new IntentFilter(Intent.ACTION_PACKAGE_ADDED); i.addDataScheme("package"); app.registerReceiver(added, i, Context.RECEIVER_EXPORTED);   // only the system can send this
    }
    void fired(String action) { if (shots.fired(action)) return; if (GameUiTimer.fired(app, action)) return; if (Auto.fired(action)) return; if (!radios.fired(action)) restart.fired(action); }

    /** Our lines for the root helper, which checks every value. */
    static String rootLines(SharedPreferences p) { StringBuilder b = new StringBuilder(); for (String k : new String[]{"clip", "locknow", "battinfo", Diary.KEY, "ota", "otaback", "smsop"}) b.append(k).append('=').append(p.getString(k, "0")).append('\n'); return b.append(Keep.rootLine(p)).toString(); }

    /** Answers Settings for the rows whose state is not simply a stored value. null = the normal answer. */
    Bundle answer(String method, String key, Bundle x) {
        if (key == null) return null; { Bundle d = DayMain.answer(app, method, key, x); if (d != null) return d; } Bundle r = new Bundle();
        switch (method) {
            case "isChecked": if (!key.equals("blockads")) return null; r.putBoolean("checked_state", Dns.on(app)); return r;
            case "onCheckedChanged":
                boolean want = x.getBoolean("checked_state");
                if (key.equals("blockads")) { h.post(() -> safe(key, () -> dns.set(want))); r.putBoolean("set_checked_error", false); return r; }
                if (want && (key.equals("g_armed") || key.equals("g_unplug") || key.equals("g_sim")) && !app.getSystemService(KeyguardManager.class).isDeviceSecure()) { r.putBoolean("set_checked_error", true); r.putString("set_checked_error_message", "Set a screen lock with a PIN or pattern first"); return r; }
                return null;
            case "getDynamicSummary": String s = summary(key); if (s == null) return null; r.putString(Entries.S + "summary", s); return r;
        }
        return null;
    }
    private static String apps(int n, String none) { return n == 0 ? none : n == 1 ? "1 app" : n + " apps"; }
    private String summary(String key) {
        String now = Choice.current(app, key);
        switch (key) {
            case "auto_row": return Auto.line();
            case "list_lock": return apps(AppWatch.locked(prefs).size(), "Chosen apps open only with your fingerprint or PIN");
            case "list_volume": return apps(AppWatch.count(prefs, "vol_"), "Make a loud game or video app quieter than the rest");
            case "list_speed": return apps(AppWatch.count(prefs, "prof_"), "For each app: always 120 Hz, at most 60 Hz, or direct power on the charger");
            case "keep_row": return Keep.summary(prefs);
            case "louder": return prefs.getString(key, "off").equals("off") ? now : now + ", only from the phone's speaker";
            case Anim.KEY: return Anim.summary(app, now);
            case "restart_idle":
                if (prefs.getString(key, "0").equals("0")) return now;
                return NightRestart.simPin(app) ? "Not used: your SIM card asks for a PIN, so no call could come in after the restart" : now + ". Afterwards WhatsApp cannot ring until you unlock the phone once.";
        }
        return null;
    }
    /** Shows a choice, but asks for the PIN first where a stranger with the open phone could weaken the app lock. */
    static void guarded(Activity a, String key, CharSequence title, AlertDialog.Builder d) {
        if (!"applock_grace".equals(key) || AppWatch.locked(App.of(a).prefs).isEmpty()) { d.show(); return; }
        LockActivity.prompt(a, title, d::show, code -> { if (code == android.hardware.biometrics.BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL) d.show(); else a.finish(); });
    }

    /** One broken feature must never take the call recorder (same process) down with it. */
    static void safe(String what, Runnable r) { try { r.run(); } catch (RuntimeException e) { Log.e(TAG, what, e); } }
    boolean unlockedOnce() { return app.getSystemService(UserManager.class).isUserUnlocked(); }
    /** Asks the root helper for one action. The number only has to differ from the last one. */
    void askRoot(String key) { prefs.edit().putString(key, String.valueOf(System.currentTimeMillis() / 100)).commit(); }
    static Notification.Builder note(Context c, String channel, String name, int importance) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(channel) == null) { NotificationChannel n = new NotificationChannel(channel, name, importance); n.setSound(null, null); n.setShowBadge(false); nm.createNotificationChannel(n); }
        return new Notification.Builder(c, channel).setSmallIcon(R.drawable.ic).setOnlyAlertOnce(true);
    }
}
