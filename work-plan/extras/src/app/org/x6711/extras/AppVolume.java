package org.x6711.extras;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.*;
import android.util.Log;
import java.util.*;
/**
 * Own volume for each app. The sound service tells us when a player starts; we set that player's own multiplier
 * (PlayerProxy.setVolume -> PlayerBase.setVolumeMultiplier), which stays valid when the app changes its volume itself.
 * It can only make an app quieter than the media volume, never louder than the phone allows.
 * While the phone rings or during a call the system mutes media and games through the same multiplier and puts 1.0 back afterwards,
 * so our values are set again one second after the call.
 */
final class AppVolume {
    private static final int STARTED = 2;   // AudioPlaybackConfiguration.PLAYER_STATE_STARTED
    private final Features f; private final AudioManager am; private boolean on;
    private final Map<Integer, Integer> byUid = new HashMap<>(), done = new HashMap<>();   // uid -> percent, player id -> percent
    private final AudioManager.AudioPlaybackCallback cb = new AudioManager.AudioPlaybackCallback() { @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> l) { Features.safe("volume", () -> apply(l)); } };
    private final Runnable afterCall = () -> Features.safe("volume", () -> { if (!isOn() || manager().getMode() != AudioManager.MODE_NORMAL) return; forget(); apply(manager().getActivePlaybackConfigurations()); });
    private final AudioManager.OnModeChangedListener mode = m -> { if (m == AudioManager.MODE_NORMAL) later(); };
    AppVolume(Features f) { this.f = f; am = f.app.getSystemService(AudioManager.class); }
    private boolean isOn() { return on; } private AudioManager manager() { return am; } private void forget() { done.clear(); }
    private void later() { f.h.removeCallbacks(afterCall); f.h.postDelayed(afterCall, 1000); }
    void update() {
        byUid.clear();
        for (Map.Entry<String, ?> e : f.prefs.getAll().entrySet()) if (e.getKey().startsWith("vol_") && e.getValue() instanceof Integer)
            try { byUid.put(f.app.getPackageManager().getPackageUid(e.getKey().substring(4), 0), (Integer) e.getValue()); } catch (PackageManager.NameNotFoundException x) { /* removed app */ }
        if (!byUid.isEmpty() && !on) { am.registerAudioPlaybackCallback(cb, f.h); am.addOnModeChangedListener(r -> f.h.post(r), mode); on = true; }
        if (on) apply(am.getActivePlaybackConfigurations());
        if (byUid.isEmpty() && on) { am.unregisterAudioPlaybackCallback(cb); am.removeOnModeChangedListener(mode); f.h.removeCallbacks(afterCall); on = false; done.clear(); }
    }
    private static final String OLD = "saved_vol_";   // before|now, 100 = not changed. Written together with the new value, so a crash cannot leave it changed.
    /** The game panel makes another app quieter for the time of the game. */
    static void lend(SharedPreferences p, String pkg, int v) {
        String o = p.getString(OLD + pkg, null); int was = o == null ? p.getInt("vol_" + pkg, 100) : Integer.parseInt(o.substring(0, o.indexOf('|')));
        put(p.edit().putString(OLD + pkg, was + "|" + v), pkg, v).apply(); }
    /** After the game and at the start of the app. A value that the owner chose somewhere else in the meantime stays. */
    static void giveBack(SharedPreferences p) {
        SharedPreferences.Editor e = null;
        for (Map.Entry<String, ?> x : p.getAll().entrySet()) if (x.getKey().startsWith(OLD)) {
            if (e == null) e = p.edit(); e.remove(x.getKey()); String k = x.getKey().substring(OLD.length()); String[] v = String.valueOf(x.getValue()).split("\\|", 2);
            try { if (v.length == 2 && p.getInt("vol_" + k, 100) == Math.min(100, Integer.parseInt(v[1]))) put(e, k, Integer.parseInt(v[0])); } catch (NumberFormatException | ClassCastException n) { /* damaged: the present value stays */ } }
        if (e != null) e.commit(); }
    private static SharedPreferences.Editor put(SharedPreferences.Editor e, String pkg, int v) { return v >= 100 ? e.remove("vol_" + pkg) : e.putInt("vol_" + pkg, v); }

    private void apply(List<AudioPlaybackConfiguration> l) {
        Set<Integer> alive = new HashSet<>();
        for (AudioPlaybackConfiguration a : l) {
            int id = (Integer) H.call(a, "getPlayerInterfaceId"); alive.add(id);
            if ((Integer) H.call(a, "getPlayerState") != STARTED) continue;
            int u = a.getAudioAttributes().getUsage();
            if (u == AudioAttributes.USAGE_VOICE_COMMUNICATION || u == AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING || u == AudioAttributes.USAGE_ALARM || u == AudioAttributes.USAGE_NOTIFICATION_RINGTONE) continue;
            Integer v = byUid.get((Integer) H.call(a, "getClientUid")); if (v == null && !done.containsKey(id)) continue;
            int want = v == null ? 100 : v; if (Integer.valueOf(want).equals(done.get(id))) continue;
            try { Object proxy = H.call(a, "getPlayerProxy"); H.call(proxy, "setVolume", new Class<?>[]{float.class}, want * want / 10000f); if (v == null) done.remove(id); else done.put(id, want); }
            catch (IllegalStateException e) { Log.w(Features.TAG, "player " + id + " already gone"); }
        }
        done.keySet().retainAll(alive);
    }
}
