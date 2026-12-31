package org.x6711.extras;
import android.app.ActivityManager;
import android.content.*;
import android.content.pm.*;
import android.hardware.display.DisplayManager;
import android.media.AudioManager;
import android.net.*;
import android.os.*;
import android.util.Log;
import android.view.Display;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
/**
 * The engine of the gaming features: notices that a chosen game is in front (AppWatch tells us, nothing is polled), changes the settings the owner
 * chose for it, watches heat and battery, measures, and puts everything back. The page, the panel and the tile only use GameEngineApi.
 * With the master switch off nothing is registered. With it on and no game in front there is only AppWatch's list of numbers in the system.
 * Everything here runs on the main thread, except reading the picture table (own thread, gone after 10 s) and the ping thread.
 */
final class GameEngine implements GameEngineApi, GameCore.Host {
    interface NetResult { void done(String wifi, String mobile, String verdict); }
    private static final int FRONT = ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND; private static final long OUT_MS = 15000, SHORT_MS = 60000;
    private final Features f; private final App app; private final GameStore st; private final GameLevers lev; private final GameCore core; private final GameHeat heat = new GameHeat(); private final GameBattery batt = new GameBattery();
    private final GameFps fps; private final GamePing ping; private final BatteryManager bm; private final PowerManager pm; private final ActivityManager am; private final PackageManager pk;
    private final Map<String, Runnable> timers = new HashMap<>(); private final List<Listener> listeners = new ArrayList<>(); private final Map<String, String> live = new HashMap<>();
    private final ThreadPoolExecutor io = new ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> new Thread(r, "game-io"));
    private int watchers, fpsNow = -1, pingNow = -1, lossNow = -1; private long pingSum; private int pingCount;
    private boolean comparing, warned, planTold, registered; private long unlockedUntil;
    private Set<String> known = Collections.emptySet(); private Map<String, TreeMap<Integer, Long>> framesBefore; private TreeMap<Integer, Long> frames = new TreeMap<>();
    private float startTemp = -1, maxTemp = -1, headroom = Float.NaN; private long headAt; private boolean everPlugged; private int chargedMs; private long tickAt; private String level = "";

    GameEngine(Features f) {
        this.f = f; app = f.app; st = new GameStore(app); lev = new GameLevers(app, st, () -> after("config", 0)); core = new GameCore(this, new GameUndo(lev, st)); io.allowCoreThreadTimeOut(true);
        fps = new GameFps(app); ping = new GamePing(app.getSystemService(ConnectivityManager.class)); bm = app.getSystemService(BatteryManager.class); pm = app.getSystemService(PowerManager.class); am = app.getSystemService(ActivityManager.class); pk = app.getPackageManager();
    }

    // ---------------------------------------------------------------- called by Features, App and AppWatch
    /** Before AppWatch starts: repairs what a crash or a restart left behind. */
    void start() { core.recover(); if (on()) packages(true); }
    /** After AppWatch has (re)started: it only reports changes, so a game that is already open is found here. */
    void resync() { for (String p : known) if (inFront(p)) core.entered(p); }
    Set<String> watched() { return known = on() ? games() : Collections.<String>emptySet(); }
    void entered(String pkg) { if (known.contains(pkg)) core.entered(pkg); }
    void left(String pkg) { if (pkg != null) core.left(pkg); }
    boolean directPower() { return lev.directPower(); }
    /** Lines for the root helper, which checks every value again. */
    String rootLines() { return (core.state() == GameCore.FRONT ? "gfront=1\n" : "") + lev.root() + (on() && anyZen() ? "gdnd=true\n" : "gdnd=false\n"); }
    private boolean on() { return "true".equals(st.own(null, "on")); }
    private boolean anyZen() { for (String p : known) if (zen(p)) return true; return "true".equals(live.get("quiet")) || (live.containsKey("calls") && !"all".equals(live.get("calls"))); }
    private boolean zen(String p) { return "true".equals(get(p, "quiet")) || !"all".equals(get(p, "calls")); }

    // ---------------------------------------------------------------- the list of games
    private List<String> calledGames() {
        List<String> l = new ArrayList<>(); for (ApplicationInfo a : pk.getInstalledApplications(0)) if (a.enabled && (a.category == ApplicationInfo.CATEGORY_GAME || (a.flags & ApplicationInfo.FLAG_IS_GAME) != 0) && opens(a.packageName)) l.add(a.packageName); return l; }
    @Override public Set<String> games() {
        Set<String> r = st.set("added"), no = st.set("removed"); for (Iterator<String> i = r.iterator(); i.hasNext(); ) if (!installed(i.next())) i.remove();
        for (String p : calledGames()) if (!no.contains(p)) r.add(p); return r; }
    @Override public List<String> suggested() { List<String> r = calledGames(); r.removeAll(games()); return r; }
    @Override public void setGame(String pkg, boolean yes) {
        Set<String> a = st.set("added"), n = st.set("removed"); if (yes) { a.add(pkg); n.remove(pkg); } else { a.remove(pkg); n.add(pkg); } st.set("added", a); st.set("removed", n);
        if (!yes) core.drop(pkg); mode(pkg); watch(); }
    /** Also before the first unlock, when Android otherwise leaves out every app that cannot run yet. */
    private boolean opens(String p) { return !pk.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(p), PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE).isEmpty(); }
    private boolean installed(String p) { try { pk.getApplicationInfo(p, 0); return true; } catch (PackageManager.NameNotFoundException e) { return false; } }
    private void watch() { Features.safe("watch", f.watch::update); resync(); }
    private final BroadcastReceiver newApp = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { String p = i.getData() == null ? null : i.getData().getSchemeSpecificPart(); if (p != null && (calledGames().contains(p) || st.set("added").contains(p))) Features.safe("new game", () -> { mode(p); watch(); }); } };
    private boolean newAppOn; private float own;
    private void packages(boolean yes) { if (yes == newAppOn) return; newAppOn = yes; if (!yes) { app.unregisterReceiver(newApp); return; } IntentFilter i = new IntentFilter(Intent.ACTION_PACKAGE_ADDED); i.addDataScheme("package"); app.registerReceiver(newApp, i, Context.RECEIVER_NOT_EXPORTED); }

    // ---------------------------------------------------------------- options
    @Override public String get(String pkg, String k) {
        String v = pkg == null ? null : st.own(pkg, k); if (v == null) v = st.own(null, k); if (v == null) v = GamePlan.STANDARD.get(k); return v == null ? "" : v; }
    /** What counts in the running session: a change for this session, then the game's own value, then the value for all games. */
    private String now(String k) { String v = live.get(k); return v != null ? v : get(core.game(), k); }
    @Override public void set(String pkg, String k, String v) {
        if (!GamePlan.valid(k, v) || (k.equals("on") && pkg != null)) { Log.w(Features.TAG, "game option refused: " + k); return; }
        boolean was = on(); st.put(pkg, k, v); if (k.startsWith("ui_")) return;
        if (k.equals("on")) { if (was == on()) return; packages(on()); if (!on()) core.drop(null); for (String p : games()) mode(p); watch(); }
        else if (k.equals("level") || k.equals("scale")) { if (pkg != null) mode(pkg); else for (String p : games()) mode(p); }
        if (k.equals("on") || k.equals("quiet") || k.equals("calls")) after("config", 0);
        changed();
    }
    @Override public boolean supports(String k) { return (k.equals("boost") || k.equals("vnet")) ? Build.HARDWARE.startsWith("mt") : GamePlan.STANDARD.containsKey(k); }
    @Override public void live(String k, String v) { if (core.game() == null || k.equals("on") || !GamePlan.valid(k, v)) return; live.put(k, v); if (k.equals("plan")) planTold = false; if (k.equals("quiet") || k.equals("calls")) after("config", 0); changed(); }
    private void changed() { if (core.state() == GameCore.FRONT) { sessionReceivers(true); core.refresh(); } }
    private void mode(String pkg) { Features.safe("game mode", () -> { boolean g = on() && games().contains(pkg); lev.mode(pkg, g ? GamePlan.mode(k -> get(pkg, k)) : 1, Integer.parseInt(get(pkg, "scale"))); }); }

    // ---------------------------------------------------------------- GameCore.Host
    @Override public long now() { return SystemClock.elapsedRealtime(); }
    @Override public void after(String t, long ms) { cancel(t); Runnable r = () -> { timers.remove(t); Features.safe("game " + t, () -> timer(t)); }; timers.put(t, r); f.h.postDelayed(r, ms); }
    @Override public void cancel(String t) { Runnable r = timers.remove(t); if (r != null) f.h.removeCallbacks(r); }
    private void timer(String t) {
        switch (t) {
            case "config": app.writeConfig(); return; case "speed": f.watch.speed(); return;
            case "numbers": if (watchers > 0 && core.state() == GameCore.FRONT) { Status s = status(); for (Listener l : new ArrayList<>(listeners)) Features.safe("game view", () -> l.numbers(s)); after("numbers", 1000); } return;
            case "lock": core.refresh(); return;
            default: core.timer(t);
        }
    }
    @Override public boolean inFront(String pkg) {
        if ((Integer) H.call(am, "getPackageImportance", new Class<?>[]{String.class}, pkg) > FRONT) return false;
        ActivityManager.RunningTaskInfo i = top(); return i != null && (is(i.topActivity, pkg) || is(i.baseActivity, pkg)); }
    private static boolean is(ComponentName c, String pkg) { return c != null && c.getPackageName().equals(pkg); }
    @SuppressWarnings("deprecation") private ActivityManager.RunningTaskInfo top() { List<ActivityManager.RunningTaskInfo> l = am.getRunningTasks(1); return l == null || l.isEmpty() ? null : l.get(0); }
    @Override public Map<String, String> want(String pkg) {
        GamePlan.Now n = new GamePlan.Now(); n.uid = uid(pkg); n.own = own; n.heat = GamePlan.is(this::now, "heat") ? heat.step() : 0; Intent b = battery(); n.percent = percent(b); n.plugged = plugged(b); n.directOn = lev.directPower();
        n.unlocked = now() < unlockedUntil; int m = app.getSystemService(AudioManager.class).getMode(); n.call = m == AudioManager.MODE_RINGTONE || m == AudioManager.MODE_IN_CALL; n.rotation = display().getRotation();
        n.beat = String.valueOf(now() / 300000);   // a new number every five minutes tells the root part that we are alive
        StringBuilder c = new StringBuilder(); if (GamePlan.is(this::now, "quietnet")) for (String p : now("chatapps").split(",")) { int u = p.isEmpty() ? -1 : uid(p); if (u > 0) c.append(c.length() == 0 ? "" : ",").append(u); } n.chatUids = c.toString();
        return GamePlan.want(this::now, n);
    }
    private int uid(String p) { try { return pk.getPackageUid(p, 0); } catch (PackageManager.NameNotFoundException e) { return -1; } }
    private Display display() { return app.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY); }

    @Override public void front(String pkg, boolean first) {
        level = now("level"); own = android.provider.Settings.System.getFloat(app.getContentResolver(), "peak_refresh_rate", 0f);   // read before our own change
        if (first) { heat.reset(); batt.reset(); warned = planTold = false; frames = new TreeMap<>(); pingSum = pingCount = 0; startTemp = maxTemp = -1; chargedMs = 0; everPlugged = false; }
        else if (!now("gestures").equals("off")) unlockFor(OUT_MS);   // back from the dark screen or another app: a moment to get out again before the gestures are locked
        tickAt = now(); sample(); if (first) startTemp = maxTemp;
        sessionReceivers(true); if (GamePlan.is(this::now, "records")) io.execute(() -> { Map<String, TreeMap<Integer, Long>> m = table(pkg); f.h.post(() -> framesBefore = m); });
        for (Listener l : new ArrayList<>(listeners)) Features.safe("game view", () -> l.gameFront(pkg));
        if (first && GamePlan.is(this::now, "ready")) { List<String> bad = readyCheck(); if (!bad.isEmpty()) say(bad.get(0)); }
        meters();
    }
    private void closeFront(String pkg) {
        sessionReceivers(false); batt.pause(); unlockedUntil = 0; cancel("lock"); meters();
        if (GamePlan.is(k -> get(pkg, k), "records")) io.execute(() -> { Map<String, TreeMap<Integer, Long>> m = table(pkg); f.h.post(() -> { if (framesBefore != null) GameFrames.merge(frames, GameFrames.added(framesBefore, m)); framesBefore = null; }); });
    }
    @Override public void away(String pkg) { sample(); closeFront(pkg); for (Listener l : new ArrayList<>(listeners)) Features.safe("game view", () -> l.gameAway(pkg)); planDue(pkg); }
    @Override public void over(String pkg, long start, long played) {
        if (registered) { sample(); closeFront(pkg); }
        Session s = new Session(); s.pkg = pkg; s.level = level; s.start = System.currentTimeMillis() - (now() - start); s.playedMs = played; s.startTemp = startTemp; s.maxTemp = maxTemp; s.plugged = everPlugged; s.chargedMs = chargedMs; s.avgPing = pingCount > 0 ? (int) (pingSum / pingCount) : -1;
        int full = full(); s.batteryUsed = batt.unpluggedMs() >= SHORT_MS ? (int) Math.round(batt.drained() * 100.0 / full) : -1; final double h = GameBattery.perHour(batt.drained(), batt.unpluggedMs(), full, st.drain(pkg, level)); if (h > 0) st.drain(pkg, level, h);
        boolean keep = played >= SHORT_MS && "true".equals(get(pkg, "records")); live.clear(); after("config", 0);
        // the picture table arrives through the same queue, so it is complete when this runs
        io.execute(() -> f.h.post(() -> { int[] n = GameFrames.stats(frames); if (n != null) { s.avgFps = n[0]; s.lowFps = n[1]; s.drops = n[2]; } if (core.state() == GameCore.IDLE) frames = new TreeMap<>(); if (keep) st.add(s); for (Listener l : new ArrayList<>(listeners)) Features.safe("game view", () -> l.gameOver(pkg, keep ? s : null)); }));
    }
    @Override public void tick(String pkg) {
        Intent b = sample(); int old = heat.step(), step = heat.update(now(), headroom, temp(b), pm.getCurrentThermalStatus());
        if (GamePlan.is(this::now, "heat") && step != old) say(step == 0 ? "Cool again: everything back to your choice" : step > old ? (step == 1 ? "Getting warm: slowing down a little so that it stays smooth" : step == 2 ? "Warm: screen speed lowered to 60" : "Very warm: a short break helps") : "Cooler: a little faster again");
        String w = now("warn"); int left = minutesLeft();
        if (!w.equals("off") && !plugged(b) && !warned && percent(b) <= Integer.parseInt(w)) { warned = true; say("Battery " + percent(b) + "%" + (left > 0 ? ": about " + left + " minutes left" : "")); }
        if (plugged(b)) warned = false; if (step == 0 && old > 0 && GamePlan.hz(this::now, 0) == 0) after("speed", 100);
    }

    // ---------------------------------------------------------------- only while a game is in front
    private final BroadcastReceiver power = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { Features.safe("game power", core::refresh); } };
    private final DisplayManager.DisplayListener turned = new DisplayManager.DisplayListener() { private int last = -1; @Override public void onDisplayAdded(int i) {} @Override public void onDisplayRemoved(int i) {} @Override public void onDisplayChanged(int i) { if (i != Display.DEFAULT_DISPLAY) return; int r = display().getRotation(); if (r != last) { last = r; Features.safe("game turned", core::refresh); } } };
    private final AudioManager.OnModeChangedListener call = m -> Features.safe("game call", () -> refresh());
    private void refresh() { core.refresh(); }
    private boolean turnedOn, callOn;
    private void sessionReceivers(boolean yes) {
        if (yes != registered) { registered = yes; if (yes) { IntentFilter i = new IntentFilter(Intent.ACTION_POWER_CONNECTED); i.addAction(Intent.ACTION_POWER_DISCONNECTED); app.registerReceiver(power, i, Context.RECEIVER_EXPORTED); } else app.unregisterReceiver(power); }
        boolean t = yes && GamePlan.is(this::now, "edge"), c = yes && !now("gestures").equals("off"); DisplayManager d = app.getSystemService(DisplayManager.class); AudioManager a = app.getSystemService(AudioManager.class);
        if (t != turnedOn) { turnedOn = t; if (t) d.registerDisplayListener(turned, f.h); else d.unregisterDisplayListener(turned); }
        if (c != callOn) { callOn = c; if (c) a.addOnModeChangedListener(app.getMainExecutor(), call); else a.removeOnModeChangedListener(call); }
    }
    /** Battery, heat and charging since the last look. */
    private Intent sample() {
        Intent b = battery(); long t = now(); boolean p = plugged(b); if (p) { everPlugged = true; chargedMs += (int) (t - tickAt); } tickAt = t;
        maxTemp = Math.max(maxTemp, skin()); if (batt.add(t, bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER), p)) say("The battery is still going down: this charger or cable is too weak for the game"); return b; }
    private Intent battery() { Intent i = app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)); return i == null ? new Intent() : i; }
    private static int percent(Intent b) { return b.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / Math.max(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100)); }
    private static boolean plugged(Intent b) { return b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0; }
    private static float temp(Intent b) { int t = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -10); return t < 0 ? -1 : t / 10f; }
    private int full() { int c = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER), p = percent(battery()); return c > 0 && p >= 30 ? (int) (c * 100L / p) : 5000000; }
    /** Android gives the case temperature as a share of its "severe" limit (50 degrees here): 0 = 20 degrees, 1 = 50 degrees. Asked at most every 5 s. */
    private float skin() { long t = now(); if (headAt == 0 || t - headAt >= 5000) { headAt = t; float h = pm.getThermalHeadroom(0); if (!Float.isNaN(h)) headroom = h; } return Float.isNaN(headroom) ? -1 : 20 + 30 * headroom; }

    // ---------------------------------------------------------------- live numbers: measured only while somebody looks
    @Override public void watching(boolean yes) { watchers = Math.max(0, watchers + (yes ? 1 : -1)); if (watchers <= 1) meters(); if (yes && core.game() != null) planDue(core.game()); }
    private void meters() {
        fps.stop(); ping.stop(); cancel("numbers"); fpsNow = pingNow = lossNow = -1; if (watchers == 0 || core.state() != GameCore.FRONT) return;
        ActivityManager.RunningTaskInfo t = top(); Features.safe("fps", () -> fps.start(t == null ? -1 : t.taskId, app.getMainExecutor(), v -> fpsNow = v));
        ping.start(now("pinghost"), (ms, loss) -> f.h.post(() -> { pingNow = ms; lossNow = loss; if (ms >= 0) { pingSum += ms; pingCount++; } })); after("numbers", 1000);
    }
    @Override public Status status() {
        Status s = new Status(); s.enabled = on(); s.game = core.game(); if (s.game == null) return s;
        Intent b = battery(); s.front = core.state() == GameCore.FRONT; s.level = now("level"); s.fps = fpsNow; s.hz = Math.round(display().getRefreshRate()); s.batteryPercent = percent(b); s.batteryTemp = temp(b); s.plugged = plugged(b); s.directPower = lev.directPower();
        int ua = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW); if (ua != Integer.MIN_VALUE) s.watts10 = (int) Math.round(Math.abs((double) ua) * b.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1e8);
        s.pingMs = pingNow; s.lossPercent = lossNow; s.skinTemp = skin(); s.throttle = pm.getCurrentThermalStatus(); s.startedAt = System.currentTimeMillis() - (now() - core.startedAt()); s.playedMs = core.playedMs(); return s;
    }
    /** Android's own counter of picture times, read twice per session through the same way as "dumpsys SurfaceFlinger --timestats -dump". */
    private Map<String, TreeMap<Integer, Long>> table(String pkg) {
        try {
            ParcelFileDescriptor[] p = ParcelFileDescriptor.createPipe();
            try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(p[0])) {
                try { GameLevers.service("SurfaceFlinger").dumpAsync(p[1].getFileDescriptor(), new String[]{"--timestats", "-dump", "-maxlayers", "40"}); } finally { p[1].close(); }
                ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[16384]; int n; while (o.size() < (4 << 20) && (n = in.read(b)) > 0) o.write(b, 0, n);
                return GameFrames.parse(new String(o.toByteArray(), StandardCharsets.UTF_8), pkg);
            }
        } catch (IOException | RemoteException | RuntimeException e) { Log.w(Features.TAG, "picture table", e); return new HashMap<>(); }
    }

    // ---------------------------------------------------------------- the rest of the interface
    @Override public void stop() { core.stop(); }
    @Override public void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    @Override public void removeListener(Listener l) { listeners.remove(l); }
    @Override public List<Session> sessions() { return new ArrayList<>(st.sessions()); }
    @Override public void clearSessions() { st.clear(); }
    private void say(String t) { Log.i(Features.TAG, "game: " + t); for (Listener l : new ArrayList<>(listeners)) Features.safe("game view", () -> l.message(t)); }
    void unlock() { unlockFor(OUT_MS); core.refresh(); }
    private void unlockFor(long ms) { unlockedUntil = now() + ms; after("lock", ms + 50); }
    long awayMs() { return core.awayMs(); }
    int minutesLeft() {
        Intent b = battery(); String p = core.game(); if (p == null || plugged(b)) return -1;
        return GameBattery.minutes(percent(b), GameBattery.perHour(batt.drained(), batt.unpluggedMs(), full(), st.drain(p, now("level")))); }
    int matchesLeft() { int m = core.game() == null ? 0 : Integer.parseInt(now("match")), l = minutesLeft(); return m == 0 || l < 0 ? -1 : l / m; }
    /** Never in the middle of a fight: only told when the game is left or the panel is opened. */
    private void planDue(String pkg) { String v = live.get("plan"); int m = v == null ? Integer.parseInt(get(pkg, "plan")) : Integer.parseInt(v); if (m > 0 && !planTold && core.playedMs() >= m * 60000L) { planTold = true; say("You wanted to play " + m + " minutes: the time is up"); } }
    List<String> readyCheck() {
        List<String> r = new ArrayList<>(); Intent b = battery(); boolean p = plugged(b);
        if (percent(b) < 20 && !p) r.add("Battery only " + percent(b) + "%"); float t = temp(b); if (t >= 40) r.add("The phone is already warm (" + Math.round(t) + " degrees)"); if (pm.isPowerSaveMode()) r.add("Battery saver is on and slows the game down");
        ConnectivityManager cm = app.getSystemService(ConnectivityManager.class); NetworkCapabilities n = cm.getNetworkCapabilities(cm.getActiveNetwork());
        if (n == null) r.add("No internet connection"); else if (n.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) { int s = n.getSignalStrength(); if (s != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED && s < -75) r.add("Wi-Fi is weak here"); }
        if (app.getSystemService(AudioManager.class).getStreamVolume(AudioManager.STREAM_MUSIC) == 0) r.add("The sound is off"); if (Environment.getDataDirectory().getUsableSpace() < (1L << 30)) r.add("The storage is nearly full"); return r;
    }
    /** Ten seconds of small packets over Wi-Fi and mobile data side by side. Measures the line, not the game's server. */
    void compareNetworks(NetResult out) {
        if (comparing) return; comparing = true; ConnectivityManager cm = app.getSystemService(ConnectivityManager.class); String host = get(null, "pinghost").equals("router") ? "1.1.1.1" : get(null, "pinghost");
        Thread t = new Thread(() -> {
            int[] w = one(cm, NetworkCapabilities.TRANSPORT_WIFI, host), m = one(cm, NetworkCapabilities.TRANSPORT_CELLULAR, host); int b = w == null || m == null ? -1 : GamePing.better(w, m);
            String v = w == null && m == null ? "No connection could be measured" : w == null ? "Only mobile data is available" : m == null ? "Only Wi-Fi is available" : b == 0 ? "Both are about equally steady" : b == 1 ? "Wi-Fi is steadier now" : "Mobile data is steadier now";
            f.h.post(() -> { comparing = false; out.done(text(w), text(m), v); }); }, "game-compare"); t.start();
    }
    private static String text(int[] r) { return r == null ? "not available" : r[0] < 0 ? "no answer" : r[0] + " ms, jumps " + r[1] + " ms, " + r[2] + "% lost"; }
    private int[] one(ConnectivityManager cm, int transport, String host) {
        BlockingQueue<Network> q = new LinkedBlockingQueue<>(); ConnectivityManager.NetworkCallback cb = new ConnectivityManager.NetworkCallback() { @Override public void onAvailable(Network n) { q.offer(n); } };
        try { cm.requestNetwork(new NetworkRequest.Builder().addTransportType(transport).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), cb); Network n = q.poll(4, TimeUnit.SECONDS); return n == null ? null : ping.burst(n, host); }
        catch (InterruptedException | RuntimeException e) { Log.w(Features.TAG, "compare", e); return null; } finally { try { cm.unregisterNetworkCallback(cb); } catch (RuntimeException e) { /* never registered */ } }
    }
}
