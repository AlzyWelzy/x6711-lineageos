package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.media.*;
import android.os.*;
import android.provider.Settings;
import android.telecom.TelecomManager;
import android.util.Log;
import java.util.*;
/**
 * Second part of the gaming features: earbuds in music quality, message line and list, network choice, other apps wait, game stays alive, wipe key,
 * break hint, cooling before charging. Everything is off by default; then only two listeners inside this app exist and nothing runs.
 * Every changed setting goes through GameUndo (old value on disk first) and is put back on leaving the game, after a crash and after a restart.
 * Calls come first: the headset gets its call profile back at the first sign of a real call. Everything here runs on the main thread.
 */
final class GameMore implements GameEngineApi.Listener, GameUndo.Io {
    interface Ears { void open(); void close(); /** at once: Bluetooth itself stops or starts */ default void drop() { close(); } boolean ready(); List<String> connected(); String read(String address); void write(String address, String v); }
    interface Stayer { interface Out { void hold(boolean yes, boolean there); } void start(boolean mobile, String host, Out o); void stop(); }
    static final String INBOX = "game_inbox", COOLING = "game_cool", NOW = "org.x6711.extras.CHARGE_NOW"; static final int N_INBOX = 7103, N_COOL = 7104; private static final long CHECK = 30000, AFTER_CALL = 5000;
    private static final String MOBILE = "s:mobile_data_preferred_uids";
    static GameMore it;
    final App app; final GameEngine game; final Handler h; Ears ears; Stayer stayer; final GameUndo undo; private final GameStore store; private final SharedPreferences.OnSharedPreferenceChangeListener choice;
    private String front, session, root = ""; private boolean call; private long calm; final GameInbox inbox = new GameInbox(); private final GameMoreLogic.Break pause = new GameMoreLogic.Break(); final GameMic mic;

    /** Called once when the app starts. Posted after GameUi, so the engine exists. */
    static void start(App a) { Features.safe("microphone", () -> GameMic.repair(a)); new Handler(a.getMainLooper()).post(() -> Features.safe("gamemore", () -> { if (it == null) { it = new GameMore(a); it.begin(); } })); }
    static String rootLines() { try { return it == null ? "" : it.root(); } catch (RuntimeException e) { Log.e(Features.TAG, "game help lines", e); return ""; } }   // without a line the helper puts things back
    GameMore(App a) {
        app = a; mic = new GameMic(this); game = GameUi.engine(a); h = new Handler(a.getMainLooper()); store = new GameStore(a); ears = new GameEars(a, () -> Features.safe("ears", this::refresh)); stayer = new GameStay(a);
        undo = new GameUndo(this, new GameUndo.Disk() { @Override public String load() { return store.p.getString("undo_more", ""); } @Override public void save(String s) { if (!store.p.edit().putString("undo_more", s).commit()) throw new IllegalStateException("not saved"); } });
        choice = (p, k) -> { if (k != null && k.startsWith("o_") && (k.contains("/ui_m_") || k.endsWith("/on"))) h.post(() -> Features.safe("game choice", () -> { if (k.endsWith(GameFloats.KEY)) hold = Collections.emptyList(); refresh(); })); }; }
    /** First repairs what a crash or a restart left behind. */
    void begin() { store.p.registerOnSharedPreferenceChangeListener(choice); game.addListener(this); refresh(); }

    private String opt(String key, String std) { return GameUi.opt(app, session, key, std); }
    private boolean yes(String key) { return "true".equals(opt(key, "false")); }
    /** The game in front, or null. */
    String playing() { return front; }
    static long now() { return SystemClock.elapsedRealtime(); }

    // ---------------------------------------------------------------- the engine tells us
    @Override public void gameFront(String pkg) {
        if (session == null) GameSms.begins(app, pkg); if (session == null || !session.equals(pkg)) { end(); session = pkg; inbox.clear(); } front = pkg; pause.front(now()); coolOff(); armed = 0; app.getSystemService(NotificationManager.class).cancel(N_INBOX);
        if (!opt("ui_m_inbox", "off").equals("off")) Features.safe("messages", () -> { GameInboxService.want(app, true);
            if (!app.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(new ComponentName(app, GameInboxService.class))) app.writeConfig(); });   // "Reset app preferences" took the right: the root helper looks again, and then Android connects by itself
        refresh(); held(); }
    @Override public void gameAway(String pkg) {
        if (front == null) return; front = null; left++; pause.away(now()); refresh(); Features.safe("messages", () -> GameInboxService.want(app, false)); lineAt = 0; list(); breakHint(); arm(); }
    @Override public void gameOver(String pkg, GameEngineApi.Session s) { if (session != null && !session.equals(pkg)) return; if (front != null) gameAway(pkg); end(); refresh(); }
    @Override public void numbers(GameEngineApi.Status s) {}
    @Override public void message(String text) {}
    private void end() { if (session != null) GameSms.over(app); mic.forget(); front = null; session = null; hold = Collections.emptyList(); scan++; stay(null); }

    // ---------------------------------------------------------------- one place that brings everything to the wanted state
    void refresh() {
        final boolean f = front != null, askEars = f && yes("ui_m_ears"); final String key = f ? opt("ui_m_wipekey", "off") : "off"; h.removeCallbacks(again);
        Features.safe("call signs", () -> listen(askEars || !key.equals("off") || mic.wanted())); final boolean wantEars = askEars && listening /* nobody would tell us about a call */, c = listening && isCall(); if (c) calm = Long.MAX_VALUE; else if (call) calm = now() + AFTER_CALL; call = c; if (!listening) calm = 0;
        Features.safe("microphone", () -> { if (mic.step(f && listening && !c) && c) say("The microphone is on again for the call"); });
        Features.safe("stay", () -> stay(session == null || front == null && !app.getSystemService(PowerManager.class).isInteractive() ? null : opt("ui_m_stay", "off")));
        Features.safe("ears", () -> { if (wantEars || pendingEars()) { bluetooth(true); ears.open(); } });   // one part that fails must not stop the others from putting things back
        Map<String, String> want = new LinkedHashMap<>(); boolean quiet = !c && now() >= calm;
        if (!wantEars) mine.clear(); else if (quiet) { Features.safe("ears", () -> { if (ears.ready()) mine.addAll(ears.connected()); }); for (String a : mine) want.put("hfp:" + a, "0"); }
        Features.safe("stay", () -> want.putAll(net())); boolean ok = undo.apply(want); if (session == null) undoRest(); Features.safe("ears", () -> { if (!wantEars && !pendingEars()) { bluetooth(false); ears.close(); } }); for (String e : undo.errors) Log.w(Features.TAG, "game help: " + e.replaceAll("([0-9A-F]{2}:){5}[0-9A-F]{2}", "headset"));
        Features.safe("volume key", () -> wipeKey(listening && !c && !key.equals("off"))); if (armed > 0 && !coolWanted()) { armed = 0; coolOff(); watchPower(false); } Features.safe("helper", this::tellRoot);
        if (wantEars && !c && !quiet) h.postDelayed(again, calm - now() + 50); else if (!ok || listening || keyOn || askEars || !key.equals("off") || session == null && !undo.clean() || mic.pending()) h.postDelayed(again, session == null && onlyEars() ? 10 * 60000 : CHECK); }
    /** Only a headset waits and Bluetooth is off: its news wake us, so looking rarely is enough. */
    private boolean onlyEars() { if (ears.ready()) return false; for (String e : undo.errors) if (!e.startsWith("hfp:")) return false; return true; }
    private void undoRest() { if (undo.clean()) undo.back(); }   // forgets that the owner changed something himself during the last game
    private final Runnable again = () -> Features.safe("game help", this::refresh);
    private final Set<String> mine = new LinkedHashSet<>();
    private boolean pendingEars() { return store.p.getString("undo_more", "").contains("=hfp:"); }

    void say(String t) { if (GameUi.it != null) GameUi.it.message(t); }

    // ---- the real settings behind GameUndo
    @Override public String read(String n) { return n.startsWith("hfp:") ? ears.read(n.substring(4)) : Settings.Secure.getString(app.getContentResolver(), n.substring(2)); }
    @Override public void write(String n, String v, boolean back) { if (n.startsWith("hfp:")) ears.write(n.substring(4), v); else if (!Settings.Secure.putString(app.getContentResolver(), n.substring(2), v)) throw new IllegalStateException("refused"); }
    @Override public boolean ours(String n) { return false; }   // a choice the owner makes during the game stays

    // ---------------------------------------------------------------- signs of a real call
    private boolean listening; private final AudioManager.OnModeChangedListener mode = m -> soon(); private final AudioManager.AudioPlaybackCallback sound = new AudioManager.AudioPlaybackCallback() { @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> l) { if (!h.hasCallbacks(signs)) h.postDelayed(signs, 150); } };   // games start many sounds
    private final BroadcastReceiver phone = new BroadcastReceiver() { @Override public void onReceive(Context x, Intent i) { soon(); } };
    private final Runnable signs = this::soon;
    private void soon() { Features.safe("call sign", () -> { boolean c = listening && isCall(); if (c != call) refresh(); }); }
    private void listen(boolean on) {
        if (on == listening) return; AudioManager a = app.getSystemService(AudioManager.class);
        if (on) try { a.addOnModeChangedListener(app.getMainExecutor(), mode); a.registerAudioPlaybackCallback(sound, h); app.registerReceiver(phone, new IntentFilter("android.intent.action.PHONE_STATE"), Context.RECEIVER_EXPORTED); listening = true; } catch (RuntimeException e) { deaf(a); throw e; }   // all or nothing, so that it can be tried again
        else { listening = false; deaf(a); } }
    private void deaf(AudioManager a) { Features.safe("call signs", () -> a.removeOnModeChangedListener(mode)); Features.safe("call signs", () -> a.unregisterAudioPlaybackCallback(sound)); Features.safe("call signs", () -> app.unregisterReceiver(phone)); h.removeCallbacks(signs); }
    boolean isCall() { try { return realCall(); } catch (RuntimeException e) { Log.w(Features.TAG, "call signs", e); return true; } }
    /** Phone calls of both SIM cards, calls that apps report to Android, and any other app that rings or plays a call. Discord counts as voice chat unless it rings. When in doubt it is a call. */
    boolean realCall() {
        AudioManager a = app.getSystemService(AudioManager.class); int m = a.getMode(); if (m != AudioManager.MODE_NORMAL && m != AudioManager.MODE_IN_COMMUNICATION) return true;
        if (app.getSystemService(TelecomManager.class).isInCall()) return true; int own = uid(front);
        for (AudioPlaybackConfiguration p : a.getActivePlaybackConfigurations()) { int u = p.getAudioAttributes().getUsage(); if (!VoipRecorder.started(p) /* the Sound page of Settings leaves prepared ringtones behind */ || u != AudioAttributes.USAGE_NOTIFICATION_RINGTONE && u != AudioAttributes.USAGE_VOICE_COMMUNICATION && u != AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING) continue;
            int who = (Integer) H.call(p, "getClientUid"); if (who == own || u != AudioAttributes.USAGE_NOTIFICATION_RINGTONE && who == uid("com.discord")) continue; return true; }
        return false; }
    private int uid(String p) { if (p == null) return -1; try { return app.getPackageManager().getPackageUid(p, 0); } catch (PackageManager.NameNotFoundException e) { return -1; } }

    // ---- Bluetooth news: a headset came, or Bluetooth is on again and an old value is still waiting to go home
    private boolean btOn; private final BroadcastReceiver bt = new BroadcastReceiver() { @Override public void onReceive(Context x, Intent i) {
        if ("android.bluetooth.adapter.action.STATE_CHANGED".equals(i.getAction())) { Features.safe("ears", ears::drop); if (i.getIntExtra("android.bluetooth.adapter.extra.STATE", 0) != 12) return; }
        h.removeCallbacks(again); h.postDelayed(again, 1500); } };
    private void bluetooth(boolean on) { if (on == btOn) return; btOn = on; if (!on) { app.unregisterReceiver(bt); return; }
        IntentFilter f = new IntentFilter("android.bluetooth.adapter.action.STATE_CHANGED"); f.addAction("android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED"); f.addAction("android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED"); app.registerReceiver(bt, f, Context.RECEIVER_EXPORTED); }

    // ---------------------------------------------------------------- stay on the chosen network
    private String staying; private boolean holding, letGo; private String uids;
    /** Pressing the power key in a game must not hold mobile data for hours: our end timer stands still while the phone sleeps. */
    private boolean screenOn; private final BroadcastReceiver dark = new BroadcastReceiver() { @Override public void onReceive(Context x, Intent i) { Features.safe("stay", GameMore.this::refresh); } };
    private void watchScreen(boolean on) { if (on == screenOn) return; screenOn = on; if (on) app.registerReceiver(dark, new IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED); else app.unregisterReceiver(dark); }
    private void stay(String s) {
        if (s != null && !s.equals("wifi") && !s.equals("mobile")) s = null; if (Objects.equals(s, staying)) return; watchScreen(s != null); staying = s; holding = letGo = false; uids = null; stayer.stop(); if (s == null) return; final String m = s;
        stayer.start(s.equals("mobile"), GameUi.opt(app, null, "pinghost", "router"), (yes, there) -> h.post(() -> Features.safe("stay", () -> { if (m.equals(staying)) hold(yes, there); }))); }
    private void hold(boolean yes, boolean there) {
        if (yes == holding) return; holding = yes; refresh(); String n = staying.equals("wifi") ? "Wi-Fi" : "Mobile data"; if (front == null) return;
        if (!yes) { letGo = true; say(n + (there ? " does not answer: Android chooses the network now" : " is gone: Android chooses the network now")); } else if (letGo) { letGo = false; say(n + " answers again: staying with it"); } }
    private Map<String, String> net() {
        Map<String, String> r = new HashMap<>(); if (!holding || staying == null) { uids = null; return r; } ContentResolver c = app.getContentResolver();
        if (staying.equals("wifi")) { r.put(Settings.Secure.getString(c, "adaptive_connectivity_wifi_enabled") != null ? "s:adaptive_connectivity_wifi_enabled" : "s:adaptive_connectivity_enabled", "0"); return r; }
        int u = uid(session); if (u < 10000) return r; if (uids == null) { String was = Settings.Secure.getString(c, MOBILE.substring(2)); uids = was == null || was.isEmpty() ? String.valueOf(u) : was + ";" + u; } r.put(MOBILE, uids); return r; }

    // ---------------------------------------------------------------- lines for the root helper, which checks every value again
    private int left; private List<String> hold = Collections.emptyList(); private int scan;
    private String root() {
        StringBuilder b = new StringBuilder("ginbox=").append(anyInbox()).append('\n'); if (session != null && yes("ui_m_keep")) b.append("gkeep=").append(front != null ? "front" : "away:" + left + ":" + session).append('\n');
        if (front != null && !hold.isEmpty() && yes("ui_m_hold")) b.append("ghold=").append(String.join(",", hold)).append('\n'); if (coolEnd > 0) b.append("gcool=").append(coolEnd / 1000).append('\n'); return b.toString(); }
    private boolean anyInbox() { if (!GameUi.on(app)) return false; for (Map.Entry<String, ?> e : store.p.getAll().entrySet()) if (e.getKey().startsWith("o_") && e.getKey().endsWith("/ui_m_inbox") && !"off".equals(e.getValue())) return true; return false; }
    private void tellRoot() { String r = root(); if (r.equals(root)) return; root = r; app.writeConfig(); }
    /** Apps that wait. Looked up on an own thread, because all permissions of all apps are read. */
    private void held() {
        if (!yes("ui_m_hold") || !hold.isEmpty()) return; final int n = ++scan; final String g = session; final String chats = game.get(g, "chatapps") + "," + String.join(",", GameFloats.chosen(app));
        new Thread(() -> { List<String> l; try { l = GameHold.apps(app, g, chats); } catch (RuntimeException e) { Log.e(Features.TAG, "apps that wait", e); return; } final List<String> r = l; h.post(() -> Features.safe("hold", () -> { if (n == scan && g.equals(session)) { hold = r; tellRoot(); } })); }, "game-hold").start(); }

    // ---------------------------------------------------------------- a held volume key: wipe pause and others, see GameKeys
    private boolean keyOn; private final GameMoreLogic.Keys keys = new GameMoreLogic.Keys(); private Object keyListener;
    private void wipeKey(boolean on) {
        if (on == keyOn) return; Class<?> t = H.cls("android.media.session.MediaSessionManager$OnVolumeKeyLongPressListener");
        if (keyListener == null) keyListener = java.lang.reflect.Proxy.newProxyInstance(t.getClassLoader(), new Class<?>[]{t}, (p, m, a) -> { switch (m.getName()) { case "onVolumeKeyLongPress": Features.safe("volume key", () -> key((android.view.KeyEvent) a[0])); return null; case "equals": return p == a[0]; case "hashCode": return System.identityHashCode(p); default: return "volume keys"; } });
        H.call(app.getSystemService(android.media.session.MediaSessionManager.class), "setOnVolumeKeyLongPressListener", new Class<?>[]{t, Handler.class}, on ? keyListener : null, on ? h : null); keyOn = on; }
    void key(android.view.KeyEvent e) {
        boolean up = e.getKeyCode() == android.view.KeyEvent.KEYCODE_VOLUME_UP; if (!up && e.getKeyCode() != android.view.KeyEvent.KEYCODE_VOLUME_DOWN) return; int r = keys.key(e.getAction() == android.view.KeyEvent.ACTION_DOWN, e.getRepeatCount(), up, front != null && opt("ui_m_wipekey", "off").equals("up"));
        if (r == GameMoreLogic.Keys.WIPE) { GameUiPanel p = panel(); if (front != null && !call && p != null && p.shown()) GameKeys.act(this, p, opt("ui_m_keydo", "wipe")); }
        else if (r != GameMoreLogic.Keys.NOTHING) app.getSystemService(AudioManager.class).adjustSuggestedStreamVolume(r == GameMoreLogic.Keys.LOUDER ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI); }

    static GameUiPanel panel() { return GameUi.it == null ? null : GameUi.it.panel; }

    // ---------------------------------------------------------------- break hint: only when the game is left or the panel is opened
    static void panelOpened() { if (it != null) Features.safe("break", it::breakHint); }
    private void breakHint() { int m = pause.due(now(), GameMoreLogic.number(GameUi.opt(app, null, "ui_m_break", "0"), 0)); if (m > 0) say("You have played " + m + " minutes without a break. A few minutes away do you good."); }

    // ---------------------------------------------------------------- messages
    private long lineAt;
    /** Called by GameInboxService on the main thread. banner = Android shows its own banner for it. */
    void arrived(GameInboxService.Mail m) {
        if (front == null) return; String o = opt("ui_m_inbox", "off"); if (o.equals("off") || m.pkg.equals(front) || m.pkg.equals(app.getPackageName())) return;
        GameInbox.Item i = inbox.add(m.key, m.pkg, GameUi.name(app, m.pkg), m.who, m.text, m.stamp, now(), m.important, AppWatch.locked(app.prefs).contains(m.pkg), m.open); if (i == null || m.banner) return;
        if (!(o.equals("all") || o.equals("star") && i.important)) return; GameUiPanel p = panel(); if (p == null || !p.shown() || GameUiRecorder.running("record") || GameUiRecorder.running("replay")) return;   // a message must not end up in a video
        if (!i.important && now() - lineAt < 5000) return; lineAt = now(); p.say(GameInbox.line(i)); }
    private final Runnable forget = () -> inbox.expire(now());
    private void list() {
        h.removeCallbacks(forget); h.postDelayed(forget, GameInbox.KEEP + 1000);
        String s = inbox.counts(now()); if (s.isEmpty()) return; PendingIntent pi = PendingIntent.getActivity(app, 2, new Intent(app, GameInboxPage.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        app.getSystemService(NotificationManager.class).notify(N_INBOX, Features.note(app, INBOX, "Messages during a game", NotificationManager.IMPORTANCE_LOW).setSmallIcon(R.drawable.gameui_chat).setContentTitle("While you played").setContentText(s).setContentIntent(pi).setAutoCancel(true).setTimeoutAfter(GameInbox.KEEP).build()); }

    // ---------------------------------------------------------------- cool down before charging
    private long armed, coolEnd, coolLimit; private int coolTries; private boolean coolPlug;
    private final BroadcastReceiver power = new BroadcastReceiver() { @Override public void onReceive(Context x, Intent i) { Features.safe("cool", () -> { if (NOW.equals(i.getAction())) { coolOff(); armed = 0; watchPower(false); } else { h.removeCallbacks(coolTimer); h.postDelayed(coolTimer, 1500); } }); } };   // the battery numbers follow the cable with a small delay
    private final Runnable coolTimer = () -> Features.safe("cool", this::coolLook);
    /** For half an hour after a game a charger that is plugged into a hot phone waits. */
    private boolean coolWanted() { return GameUi.on(app) && "true".equals(GameUi.opt(app, null, "ui_m_cool", "false")); }
    private void arm() { if (!coolWanted()) return; armed = now() + GameMoreLogic.ARMED; coolLimit = 0; coolTries = 0; watchPower(true); coolLook(); }
    private void coolLook() {
        Intent b = app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)); if (b == null) return; long n = now(); boolean in = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0; int t = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0), p = b.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / Math.max(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100)); h.removeCallbacks(coolTimer);
        if (coolEnd > 0) { if (GameMoreLogic.coolOn(in, t, p, n, coolEnd)) { note(t); h.postDelayed(coolTimer, Math.min(60000, coolEnd - n + 100)); return; } coolOff(); }
        if (n >= armed) { armed = 0; watchPower(false); return; }
        if (front == null && GameMoreLogic.coolStart(in, t, p) && coolTries < GameMoreLogic.TRIES && (coolLimit == 0 || n < coolLimit - 60000)) { coolTries++; if (coolLimit == 0) coolLimit = n + GameMoreLogic.COOL_MAX; coolEnd = coolLimit; note(t); tellRoot(); h.postDelayed(coolTimer, 60000); return; }
        h.postDelayed(coolTimer, armed - n + 100); }
    private void coolOff() { h.removeCallbacks(coolTimer); if (armed > 0) h.postDelayed(coolTimer, Math.max(0, armed - now()) + 100); if (coolEnd == 0) return; coolEnd = 0; app.getSystemService(NotificationManager.class).cancel(N_COOL); tellRoot(); }
    private void watchPower(boolean on) { if (on == coolPlug) return; coolPlug = on; if (!on) { app.unregisterReceiver(power); return; } IntentFilter f = new IntentFilter(Intent.ACTION_POWER_CONNECTED); f.addAction(Intent.ACTION_POWER_DISCONNECTED); f.addAction(NOW); app.registerReceiver(power, f, Context.RECEIVER_NOT_EXPORTED); }
    private void note(int t) {
        PendingIntent now = PendingIntent.getBroadcast(app, 3, new Intent(NOW).setPackage(app.getPackageName()), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        app.getSystemService(NotificationManager.class).notify(N_COOL, Features.note(app, COOLING, "Cooling before charging", NotificationManager.IMPORTANCE_LOW).setSmallIcon(R.drawable.gameui_temp).setContentTitle("Cooling before charging").setContentText("Battery at " + t / 10 + " degrees. Charging starts at 37, or in " + Math.max(1, (coolEnd - now() + 59999) / 60000) + " minutes at the latest.").setOngoing(true).addAction(new Notification.Action.Builder(null, "Charge now", now).build()).build()); }
}
