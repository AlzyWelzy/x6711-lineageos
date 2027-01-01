package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.*;
import android.os.RemoteException;
import android.os.SystemClock;
import android.provider.Settings;
import android.telecom.TelecomManager;
import android.util.Log;
import java.util.*;
/**
 * App lock and per-app screen speed and power. The system calls back when one of the CHOSEN apps comes to the front or leaves it.
 * Nothing is polled; with no app chosen nothing is registered.
 * The raw process state is used: 2 (TOP) is the app on the screen, 3 (BOUND_TOP) is only helping the app on the screen and does not count.
 */
final class AppWatch {
    private static final int TOP = 2, PROCSTATE = 1, GONE = 2;   // ActivityManager.PROCESS_STATE_TOP, UID_OBSERVER_PROCSTATE, UID_OBSERVER_GONE
    private final Features f; private final Context c; private final ActivityManager am; private final AudioManager audio;
    private IUidObserver.Stub seen; private boolean listening; private Map<Integer, String> byUid = new HashMap<>();
    private final Set<Integer> front = new HashSet<>(), open = new HashSet<>(), waiting = new HashSet<>();   // on the screen now; unlocked by the owner; let through because of a call or the lock screen
    private final Map<Integer, Long> leftAt = new HashMap<>();
    private LockActivity cover; private boolean direct; private String rate = "";
    private final Runnable again = this::recheck;
    private final AudioManager.OnModeChangedListener mode = m -> { recheck(); again(); };
    private final AudioManager.AudioPlaybackCallback sound = new AudioManager.AudioPlaybackCallback() { @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> l) { recheck(); again(); } };
    private final BroadcastReceiver rx = new BroadcastReceiver() { @Override public void onReceive(Context x, Intent i) { Features.safe("watch", () -> { switch (i.getAction()) {
        case Intent.ACTION_SCREEN_OFF: open.clear(); leftAt.clear(); break;
        case Intent.ACTION_USER_PRESENT: recheck(); DayTimers.unlocked(); break;
        default: update(); } }); } };   // an app was installed: its number may be new
    AppWatch(Features f) { this.f = f; c = f.app; am = c.getSystemService(ActivityManager.class); audio = c.getSystemService(AudioManager.class); }

    boolean directPower() { return direct; }
    boolean front(String pkg) { for (int u : front) if (pkg.equals(byUid.get(u))) return true; return false; }
    static Set<String> locked(SharedPreferences p) { return p.getStringSet("lock_apps", Collections.emptySet()); }
    static String profile(SharedPreferences p, String pkg) { return p.getString("prof_" + pkg, ""); }   // for example "120,direct"
    static int count(SharedPreferences p, String prefix) { int n = 0; for (Map.Entry<String, ?> e : p.getAll().entrySet()) if (e.getKey().startsWith(prefix) && !"".equals(e.getValue())) n++; return n; }

    void update() {
        Set<String> want = new HashSet<>(locked(f.prefs)); want.addAll(f.game.watched()); want.addAll(DayTimers.over()); want.addAll(Auto.apps()); Map<Integer, String> now = new HashMap<>();
        for (Map.Entry<String, ?> e : f.prefs.getAll().entrySet()) if (e.getKey().startsWith("prof_") && !"".equals(e.getValue())) want.add(e.getKey().substring(5));
        for (String p : want) try { now.put(c.getPackageManager().getPackageUid(p, 0), p); } catch (PackageManager.NameNotFoundException e) { /* removed app: the choice is kept for a reinstall */ }
        if (now.equals(byUid)) { power(); return; }
        IActivityManager sys = (IActivityManager) H.fixed(ActivityManager.class, "getService");
        try {
            if (seen != null) { IUidObserver.Stub old = seen; seen = null; sys.unregisterUidObserver(old); c.unregisterReceiver(rx); }
            Set<Integer> was = new HashSet<>(front); byUid = now; front.clear(); open.retainAll(now.keySet()); leftAt.keySet().retainAll(now.keySet()); waiting.retainAll(now.keySet());
            if (now.isEmpty()) { waiting.clear(); listen(); power(); return; }
            IntentFilter s = new IntentFilter(Intent.ACTION_SCREEN_OFF); s.addAction(Intent.ACTION_USER_PRESENT); c.registerReceiver(rx, s, Context.RECEIVER_EXPORTED);   // only the system can send these
            IntentFilter p = new IntentFilter(Intent.ACTION_PACKAGE_ADDED); p.addDataScheme("package"); c.registerReceiver(rx, p, Context.RECEIVER_EXPORTED);
            final IUidObserver.Stub me = new IUidObserver.Stub() {
                @Override public void onUidStateChanged(int uid, int state, long seq, int cap) { f.h.post(() -> { if (seen == this) Features.safe("uid", () -> state(uid, state)); }); }
                @Override public void onUidGone(int uid, boolean disabled) { onUidStateChanged(uid, 20, 0, 0); }
                @Override public void onUidActive(int uid) {} @Override public void onUidIdle(int uid, boolean d) {} @Override public void onUidCachedChanged(int uid, boolean x) {} @Override public void onUidProcAdjChanged(int uid, int x) {} };
            int[] uids = new int[now.size()]; int n = 0; for (int u : now.keySet()) uids[n++] = u;
            seen = me; sys.registerUidObserverForUids(me, PROCSTATE | GONE, TOP, c.getPackageName(), uids);
            for (int u : uids) if (inFront((Integer) H.call(am, "getUidProcessState", new Class<?>[]{int.class}, u))) { front.add(u); if (!was.contains(u)) f.h.post(() -> Features.safe("lock", () -> { if (front.contains(u)) lock(u, byUid.get(u)); })); }   // it was open before we looked: our app was started again, or it opened just now
            f.h.post(() -> Features.safe("open games", () -> f.game.resync()));   // the news that a game has just opened may have gone to the old observer
            power();
        } catch (RemoteException e) { throw new IllegalStateException(e); }
    }
    /** 0 is a permanently running system app, which is not on the screen because of that. */
    private static boolean inFront(int state) { return state == 1 || state == TOP; }

    private void state(int uid, int state) {
        if (!byUid.containsKey(uid) || inFront(state) == front.contains(uid)) return;
        if (inFront(state)) { front.add(uid); enter(uid, byUid.get(uid)); } else { front.remove(uid); leave(uid); }
    }
    private void enter(int uid, String pkg) {
        Features.safe("game in front", () -> f.game.entered(pkg)); power(); lock(uid, pkg); DayTimers.entered(pkg); Auto.app(pkg); }
    private void leave(int uid) {
        Features.safe("game left", () -> f.game.left(byUid.get(uid))); waiting.remove(uid); if (open.contains(uid)) leftAt.put(uid, SystemClock.elapsedRealtime()); listen(); power(); Auto.app(byUid.get(uid)); Auto.calm(); }
    /** Screen speed and direct power always follow from the apps that are on the screen now, also with two of them side by side. */
    private void power() {
        boolean fast = false, slow = false, dir = false;
        for (int u : front) { String p = profile(f.prefs, byUid.get(u)); fast |= p.startsWith("120"); slow |= p.startsWith("60"); dir |= p.contains("direct"); }
        if (fast) rate("120", 120f, 120f); else if (slow) rate("60", 0f, 60f); else restoreRate();
        if (dir != direct) { direct = dir; f.app.writeConfig(); }
    }

    private void lock(int uid, String pkg) {
        if (!locked(f.prefs).contains(pkg)) return;
        long grace = Long.parseLong(f.prefs.getString("applock_grace", "60")) * 1000; Long t = leftAt.remove(uid);
        if (open.contains(uid) && (t == null || grace < 0 || SystemClock.elapsedRealtime() - t < grace)) return;
        open.remove(uid);
        if (stepAside(uid)) { waiting.add(uid); listen(); return; }
        cover(uid, pkg, 3);
    }
    /** Android can swallow the start of a page without telling us. So look again a moment later: a locked app must not stay open in front. */
    private void cover(int uid, String pkg, int more) {
        c.startActivity(new Intent(c, LockActivity.class).putExtra("pkg", pkg).putExtra("uid", uid).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS));
        if (more > 0) f.h.postDelayed(() -> Features.safe("lock again", () -> { if (front.contains(uid) && !open.contains(uid) && !waiting.contains(uid) && (cover == null || cover.uid() != uid) && locked(f.prefs).contains(pkg) && !stepAside(uid)) cover(uid, pkg, more - 1); }), 800);
    }
    /** Never stand between the owner and a call. The lock comes back when the call is over (recheck). */
    boolean stepAside(int uid) { return c.getSystemService(KeyguardManager.class).isKeyguardLocked() || inCall(uid); }   // on the lock screen it can only be the full-screen page of a ringing call
    private boolean inCall(int uid) {
        for (AudioPlaybackConfiguration a : audio.getActivePlaybackConfigurations()) { int u = a.getAudioAttributes().getUsage(); if ((Integer) H.call(a, "getPlayerState") != 2) continue;   // 2 = started; prepared players are in this list too
            if ((u == AudioAttributes.USAGE_NOTIFICATION_RINGTONE || u == AudioAttributes.USAGE_VOICE_COMMUNICATION || u == AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING) && (Integer) H.call(a, "getClientUid") == uid) return true; }
        if (!calls(byUid.get(uid))) return false; if (audio.getMode() == AudioManager.MODE_IN_COMMUNICATION) return true;
        TelecomManager t = c.getSystemService(TelecomManager.class); return t.isInCall() && !t.isInManagedCall();   // a chat call that rings without a sound (silent mode)
    }
    /** Only an app that can ring steps aside, and only for an internet call, never for a normal SIM call. Otherwise anybody could open the locked apps by calling some number first, or on a phone lent for a call. */
    private boolean calls(String pkg) {
        try {
            String[] q = c.getPackageManager().getPackageInfo(pkg, PackageManager.GET_PERMISSIONS).requestedPermissions; List<String> l = q == null ? Collections.emptyList() : Arrays.asList(q);
            return l.contains("android.permission.RECORD_AUDIO") && (l.contains("android.permission.MANAGE_OWN_CALLS") || l.contains("android.permission.USE_FULL_SCREEN_INTENT"));
        } catch (PackageManager.NameNotFoundException e) { return false; }
    }
    private void again() { f.h.removeCallbacks(again); f.h.postDelayed(again, 1500); }   // the call state follows the sound with a small delay
    private void recheck() { Features.safe("recheck", () -> {
        if (cover != null && !cover.isFinishing() && byUid.containsKey(cover.uid()) && inCall(cover.uid())) { waiting.add(cover.uid()); cover.finish(); cover = null; }
        for (int u : new ArrayList<>(waiting)) if (!stepAside(u)) { waiting.remove(u); if (front.contains(u)) lock(u, byUid.get(u)); }
        listen(); }); }
    /** Sound news are needed only while a lock page is shown or an app was let through. */
    private void listen() {
        boolean w = cover != null || !waiting.isEmpty(); if (w == listening) return; listening = w;
        if (w) { audio.addOnModeChangedListener(r -> f.h.post(r), mode); audio.registerAudioPlaybackCallback(sound, f.h); } else { audio.removeOnModeChangedListener(mode); audio.unregisterAudioPlaybackCallback(sound); f.h.removeCallbacks(again); }
    }
    void covering(LockActivity a, boolean yes) { if (yes) cover = a; else if (cover == a) cover = null; listen(); if (yes) again(); }
    void unlocked(int uid) { open.add(uid); leftAt.remove(uid); }

    // Screen speed: the two values the display service itself watches. The old values are stored first, so a crash cannot leave them changed.
    private void rate(String name, float min, float max) {
        if (rate.equals(name)) return; rate = name; ContentResolver r = c.getContentResolver();
        if (!f.prefs.contains("saved_rate")) f.prefs.edit().putString("saved_rate", Settings.System.getString(r, "min_refresh_rate") + "|" + Settings.System.getString(r, "peak_refresh_rate")).commit();
        Settings.System.putFloat(r, "peak_refresh_rate", max); Settings.System.putFloat(r, "min_refresh_rate", min);
    }
    /** The game engine had changed the speed for a while: set ours again. */
    void speed() { if (rate.isEmpty()) return; rate = ""; power(); }
    private void restoreRate() {
        rate = ""; String s = f.prefs.getString("saved_rate", null); if (s == null) return;
        String[] v = s.split("\\|", 2); ContentResolver r = c.getContentResolver();
        Settings.System.putString(r, "min_refresh_rate", "null".equals(v[0]) ? null : v[0]); Settings.System.putString(r, "peak_refresh_rate", "null".equals(v[1]) ? null : v[1]);
        f.prefs.edit().remove("saved_rate").commit(); Log.i(Features.TAG, "screen speed back to normal");
    }
}
