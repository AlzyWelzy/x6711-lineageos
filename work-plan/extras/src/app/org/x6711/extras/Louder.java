package org.x6711.extras;
import android.content.pm.*;
import android.media.*;
import android.media.audiofx.*;
import android.os.*;
import android.util.Log;
import java.util.*;
/**
 * "Louder music and videos" (speaker only) and the game sound "Clearer steps and voices": Android's own DynamicsProcessing on the sound of one single player.
 * Never on the whole output (session 0): there it would also change alarms, ringtones and speech, sit on only one of the phone's five outputs and take the fast path away from games.
 * The effect works on the player's sound before the volume: quiet parts come up, loud parts stay, the limiter keeps the average at or below that of a loud song. Volume, balance and "Volume for each app" stay as they are.
 * Recorders and Live Caption take the sound before the effect, so they hear no difference. Players on the fast path (many games, some browsers) refuse it; then nothing changes.
 * Effects exist only while such a player plays (and five seconds longer, for a pause). Switched off: no listener, no effect.
 */
final class Louder {
    static final String KEY = "louder", STEPS = "steps", SEEN = "saved_steps_"; static final int BELOW_ALL = -100, MOST = 6; static final long REST = 5000, BACK = 1500; private static final int STARTED = 2;
    interface Fx { void close(); }
    /** null = the sound of this player cannot be changed. lost runs on the main thread when another app takes the effect over. */
    interface Maker { Fx open(int session, String how, Runnable lost); }
    private static final class One { final String how; final int player; final Fx fx; long until; One(String h, int p, Fx f) { how = h; player = p; fx = f; } }
    private final Features f; private final AudioManager am; Maker maker = Louder::real; private boolean on, heard; private String game; private int gameUid = -1; private Boolean spk;
    private final Map<Integer, One> open = new HashMap<>(); private final Map<Integer, Integer> no = new HashMap<>();   // by session; no: the player that refused or was taken over by another app
    private final AudioManager.AudioPlaybackCallback cb = new AudioManager.AudioPlaybackCallback() { @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> l) { Features.safe(KEY, () -> apply(l)); } };
    private final AudioManager.OnModeChangedListener mode = m -> look();
    private final AudioDeviceCallback plug = new AudioDeviceCallback() { @Override public void onAudioDevicesAdded(AudioDeviceInfo[] d) { look(); } @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] d) { look(); } };
    private final Runnable tidy = () -> Features.safe(KEY, this::tidy);
    Louder(Features f) { this.f = f; am = f.app.getSystemService(AudioManager.class); }
    /** null = off */
    private String level() { String v = f.prefs.getString(KEY, "off"); return v.equals("louder") || v.equals("loudest") ? v : null; }

    /** First call after this app has started. If it crashed, Android keeps our effect on that player until the player ends, even on earphones or after the game: take hold of it once and let it go properly. After a start of the phone there are no such players. */
    void start() {
        Features.safe("old sound", () -> { for (AudioPlaybackConfiguration a : am.getActivePlaybackConfigurations()) { int s = (Integer) H.call(a, "getSessionId"), u = a.getAudioAttributes().getUsage(); if (s > 0 && (u == AudioAttributes.USAGE_MEDIA || u == AudioAttributes.USAGE_UNKNOWN || u == AudioAttributes.USAGE_GAME)) free(s); } });
        update(); }
    private static void free(int session) {   // without numbers and never switched on, so nobody hears it; an equaliser app that is there too keeps its effect
        try { ((AudioEffect) AudioEffect.class.getConstructor(UUID.class, UUID.class, int.class, int.class).newInstance(AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING, UUID.fromString("ec7178ec-e5e1-4432-a3f4-4657e6795210"), BELOW_ALL, session)).release(); }
        catch (ReflectiveOperationException e) { /* fast path: there cannot be one */ } }

    void update() {
        boolean want = level() != null || game != null;
        if (want && !on) { on = true; am.registerAudioPlaybackCallback(cb, f.h); am.addOnModeChangedListener(r -> f.h.post(r), mode); am.registerAudioDeviceCallback(plug, f.h); }
        else if (!want && on) { on = false; am.unregisterAudioPlaybackCallback(cb); am.removeOnModeChangedListener(mode); am.unregisterAudioDeviceCallback(plug); f.h.removeCallbacks(tidy); f.h.removeCallbacks(again); closeAll(); no.clear(); }
        look();
    }
    /** The game in front that wants clearer steps; null = none. */
    void game(String pkg) {
        if (Objects.equals(pkg, game)) return; int u = -1; if (pkg != null) try { u = f.app.getPackageManager().getPackageUid(pkg, 0); } catch (PackageManager.NameNotFoundException e) { pkg = null; }
        game = pkg; gameUid = u; heard = false; no.clear(); update();
    }
    private void look() { if (on) Features.safe(KEY, () -> apply(am.getActivePlaybackConfigurations())); }

    private void apply(List<AudioPlaybackConfiguration> l) {
        if (!on) return; int m = am.getMode(); spk = null; boolean mute = false;   // voice chat of a game is "in communication"; it has its own player, which is never touched
        String level = m == AudioManager.MODE_NORMAL ? level() : null; boolean play = game != null && (m == AudioManager.MODE_NORMAL || m == AudioManager.MODE_IN_COMMUNICATION);
        Map<Integer, String> now = new LinkedHashMap<>(); Map<Integer, Integer> who = new HashMap<>(); Set<Integer> rest = new HashSet<>(), bad = new HashSet<>(), all = new HashSet<>();
        for (AudioPlaybackConfiguration a : l) {
            int s = (Integer) H.call(a, "getSessionId"); boolean started = (Integer) H.call(a, "getPlayerState") == STARTED; if (s > 0) all.add(s);
            if (!started) { if (open.containsKey(s) && how(a, level, play) != null) rest.add(s); continue; }
            String h = how(a, level, play); if (s <= 0) { mute |= STEPS.equals(h); continue; }   // a player without a number is on the fast path; 0 would mean the whole phone
            if (h == null || who.containsKey(s)) { bad.add(s); continue; }   // the effect also takes over the volume, and it knows only one volume for all players with this number
            now.put(s, h); who.put(s, (Integer) H.call(a, "getPlayerInterfaceId"));
        }
        now.keySet().removeAll(bad); rest.removeAll(bad); no.keySet().retainAll(all); long t = SystemClock.uptimeMillis();
        for (Iterator<Map.Entry<Integer, One>> i = open.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<Integer, One> e = i.next(); One o = e.getValue(); String h = now.get(e.getKey()); if (o.how.equals(h)) { o.until = 0; continue; }
            if (h == null && rest.contains(e.getKey())) { if (o.until == 0) { o.until = t + REST; f.h.postDelayed(tidy, REST); } continue; }
            i.remove(); o.fx.close(); }
        for (Map.Entry<Integer, String> e : now.entrySet()) { final int s = e.getKey(), p = who.get(s); String h = e.getValue();
            if (!open.containsKey(s) && open.size() < MOST && !Integer.valueOf(p).equals(no.get(s))) { Fx x = maker.open(s, h, () -> lost(s, p)); if (x == null) no.put(s, p); else { open.put(s, new One(h, p, x)); Log.i(Features.TAG, "sound: " + h); } }
            if (h.equals(STEPS)) { if (open.containsKey(s)) heard = true; else mute = true; } }
        if (game != null && (heard || mute)) { String v = heard ? "yes" : "no"; if (!v.equals(f.prefs.getString(SEEN + game, null))) f.prefs.edit().putString(SEEN + game, v).apply(); }   // for the line on the game's page
        link(!open.isEmpty());
    }
    /** What this player should sound like; null = as it is. */
    private String how(AudioPlaybackConfiguration a, String level, boolean play) {
        AudioAttributes t = a.getAudioAttributes(); int u = t.getUsage(), uid = (Integer) H.call(a, "getClientUid"); boolean media = u == AudioAttributes.USAGE_MEDIA || u == AudioAttributes.USAGE_UNKNOWN;
        if (play && uid == gameUid) return media || u == AudioAttributes.USAGE_GAME ? STEPS : null;
        return level != null && media && t.getContentType() != AudioAttributes.CONTENT_TYPE_SONIFICATION && speaker(a) && !isGame(uid) ? level : null;
    }
    /** Earphones first: when Android or the player itself names anything but the phone's own speaker, it stays as it is. A player that has just started does not know its output yet. */
    @SuppressWarnings("unchecked") private boolean speaker(AudioPlaybackConfiguration a) {
        if (spk == null) spk = only(am.getAudioDevicesForAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())); if (!spk) return false;
        List<AudioDeviceInfo> d = (List<AudioDeviceInfo>) H.call(a, "getAudioDeviceInfos"); return d.isEmpty() || only(d); }
    private static boolean only(List<AudioDeviceInfo> l) { for (AudioDeviceInfo d : l) if (d.getType() != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER && d.getType() != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE) return false; return !l.isEmpty(); }
    @SuppressWarnings("deprecation") private boolean isGame(int uid) {
        // an app in another space of the phone (private space, work): Android refuses an answer about it, so our own copy of the app is asked; no copy here = nobody knows, and it stays as it is
        int own = android.os.Process.myUid() / 100000 * 100000 + uid % 100000; PackageManager pm = f.app.getPackageManager(); String[] p = pm.getPackagesForUid(own); if (p == null) return own != uid;
        for (String n : p) try { ApplicationInfo i = pm.getApplicationInfo(n, 0); if (i.category == ApplicationInfo.CATEGORY_GAME || (i.flags & ApplicationInfo.FLAG_IS_GAME) != 0 || f.game.plays(n)) return true; } catch (PackageManager.NameNotFoundException e) { /* just removed */ }
        return false; }

    private void tidy() { long t = SystemClock.uptimeMillis(); for (Iterator<One> i = open.values().iterator(); i.hasNext(); ) { One o = i.next(); if (o.until != 0 && o.until <= t) { i.remove(); o.fx.close(); } } link(!open.isEmpty()); }
    /** An equaliser app wants this player: it gets it, and we do not ask again. */
    private void lost(int s, int player) { One o = open.get(s); if (o == null || o.player != player) return; open.remove(s); o.fx.close(); no.put(s, player); link(!open.isEmpty()); }
    private void closeAll() { for (One o : open.values()) o.fx.close(); open.clear(); link(false); }

    // ---- the sound service can stop and start again; the players go on by themselves, effects do not
    private IBinder server; private final Runnable again = () -> Features.safe(KEY, this::again); private final IBinder.DeathRecipient died = this::later; private void later() { f.h.postDelayed(again, BACK); }
    private static IBinder service() { return (IBinder) GameLevers.call(H.cls("android.os.ServiceManager"), "checkService", new Class<?>[]{String.class}, "media.audio_flinger"); }
    private void link(boolean yes) {
        if (yes == (server != null)) return; if (!yes) { server.unlinkToDeath(died, 0); server = null; return; }
        IBinder b = service(); if (b == null) return; try { b.linkToDeath(died, 0); server = b; } catch (RemoteException e) { f.h.postDelayed(again, BACK); } }
    private void again() { if (!on) return; for (One o : open.values()) o.fx.close(); open.clear(); no.clear(); server = null; if (service() == null) f.h.postDelayed(again, BACK); else look(); }

    // ---- the effect itself. All numbers were tried with Android's own effect code on music, speech and a game scene (work-plan/w23-sound/build/sim).
    private static Fx real(int session, String how, Runnable lost) {
        DynamicsProcessing d;
        // everything is set before it is switched on: a new set-up of a running effect would play at full volume for a moment
        try { d = new DynamicsProcessing(BELOW_ALL, session, config(how)); }
        catch (RuntimeException e) { Log.i(Features.TAG, "sound: this player cannot be changed: " + e.getMessage()); if (e instanceof UnsupportedOperationException) System.gc(); return null; }   // an equaliser app is there already: the half-made object lets go of it only when it is collected
        try { d.setControlStatusListener((x, c) -> { if (!c) Features.safe(KEY, lost); }); if (d.hasControl() && d.setEnabled(true) == AudioEffect.SUCCESS) return d::release; } catch (RuntimeException e) { Log.w(Features.TAG, "sound", e); }
        d.release(); return null;
    }
    /** Band: up to this frequency, gain. Press: up to this frequency, ratio, from this level on, lift. */
    static DynamicsProcessing.Config config(String how) {
        boolean steps = how.equals(STEPS), most = how.equals("loudest");
        float[][] band = steps ? new float[][]{{110, -6}, {250, -2}, {1800, 0}, {5200, 4}, {8000, 1.5f}, {20000, 0}}   // 2 to 5 kHz: footsteps, speech
            : new float[][]{{110, -12}, {190, -4}, {1500, 0}, {6000, most ? 2 : 1}, {20000, 0}};   // the small speaker cannot play the lowest tones, they would only use up its room
        float[][] press = steps ? new float[][]{{900, 2, -20, 2}, {20000, 2, -26, 6}} : new float[][]{most ? new float[]{20000, 3, -21, 10} : new float[]{20000, 2, -19, 6.5f}};
        DynamicsProcessing.Eq eq = new DynamicsProcessing.Eq(true, true, band.length); for (int i = 0; i < band.length; i++) eq.setBand(i, new DynamicsProcessing.EqBand(true, band[i][0], band[i][1]));
        DynamicsProcessing.Mbc mbc = new DynamicsProcessing.Mbc(true, true, press.length); for (int i = 0; i < press.length; i++) mbc.setBand(i, new DynamicsProcessing.MbcBand(true, press[i][0], steps ? 2 : 1, 120, press[i][1], press[i][2], steps && i == 1 ? 10 : 8, steps && i == 1 ? -75 : -90, steps && i == 1 ? 1.5f : 1, 0, press[i][3]));
        return new DynamicsProcessing.Config.Builder(DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, true, band.length, true, press.length, false, 0, true).setPreferredFrameDuration(10)
            .setPreEqAllChannelsTo(eq).setMbcAllChannelsTo(mbc).setLimiterAllChannelsTo(new DynamicsProcessing.Limiter(true, true, 0, 1, 60, 10, steps ? -10 : -9, 0)).build();   // group 0 for both sides: the limiter never moves the sound to one side
    }
}
