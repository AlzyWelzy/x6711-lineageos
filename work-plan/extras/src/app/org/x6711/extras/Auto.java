package org.x6711.extras;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.net.*;
import android.os.*;
import android.service.notification.*;
import android.telecom.TelecomManager;
import android.util.Log;
import java.io.*;
import java.util.*;
import java.util.function.Consumer;
/**
 * Routines: the phone changes a few settings by itself at a time, a Wi-Fi, a Bluetooth device, on the charger, at a low battery or in an app, and gives the old values back (AutoValues).
 * Nothing is polled. Only the news that a switched-on routine needs are listened to; without one there is no listener, no alarm and no thread.
 * During a call or a game nothing is changed: it is done afterwards. Everything here runs on the main thread.
 */
final class Auto {
    static final String CLOCK = "auto.clock", LATER = "auto.later"; static final int NOTE = 7301, TIMES = 5; static final long SPAN = 10 * 60000, REST = 30 * 60000, MOST = 10 * 60000; static Auto it;
    final App app; final Features f; final Handler h; final SharedPreferences p; final AlarmManager alarms; private final AutoPhone phone; final AutoValues values;
    List<AutoRule> rules = new ArrayList<>(); final Set<String> active = new LinkedHashSet<>(); final Map<String, Long> left = new HashMap<>(), rest = new HashMap<>(); private final Map<String, ArrayDeque<Long>> starts = new HashMap<>();   // running; its reason is gone since; takes a break until; its last starts
    private final Map<String, BroadcastReceiver> heard = new HashMap<>();
    private Auto(App a) { this(a, null); }
    Auto(App a, AutoValues.Io io) {
        app = a; f = a.features; h = f.h; p = a.getSharedPreferences("auto", Context.MODE_PRIVATE); alarms = a.getSystemService(AlarmManager.class); phone = new AutoPhone(a);
        values = new AutoValues(io == null ? phone : io, new AutoValues.Disk() { @Override public String load() { return p.getString("undo", ""); } @Override public void save(String s) { if (!p.edit().putString("undo", s).commit()) throw new IllegalStateException("not saved"); } }); }

    /** Nothing in here may stop the app. First gives back what a crash or a restart left behind, as far as no routine is running now. */
    static void start(App a) { try { it = new Auto(a); } catch (RuntimeException | LinkageError e) { Log.e(Features.TAG, "routines", e); return; } Features.safe("routines", it::begin); Features.safe("old modes", () -> strays(a)); }
    void begin() {   // after a restart of the phone this runs very early, battery and phone may not answer yet: so it looks once more after a minute
        rules = AutoRule.read(p.getString("list", "")); for (String s : p.getString("active", "").split(",")) if (!s.isEmpty()) active.add(s);
        int b = android.provider.Settings.Global.getInt(app.getContentResolver(), "boot_count", 0); if (p.getInt("boot", b) != b) { values.lost("saver"); zenSure = false; } if (p.getInt("boot", -1) != b && any()) p.edit().putInt("boot", b).commit();
        if (any() || !active.isEmpty() || !values.clean() || p.getBoolean("zen_on", false)) { change(); if (any()) h.postDelayed(() -> Features.safe("routines", this::look), 60000); } else if (p.contains("last")) app.writeConfig(); }
    private boolean any() { for (AutoRule r : rules) if (r.on) return true; return false; }
    private boolean any(String when) { for (AutoRule r : rules) if (r.on && r.when.equals(when)) return true; return false; }

    // ---------------------------------------------------------------- what the page does
    AutoRule find(String id) { for (AutoRule r : rules) if (r.id.equals(id)) return r; return null; }
    /** A new or changed routine. */
    void save(AutoRule r) {
        if (r.problem() != null) throw new IllegalArgumentException(r.problem()); AutoRule c = r.copy(); if (c.id.isEmpty()) { int n = p.getInt("last", 0) + 1; p.edit().putInt("last", n).commit(); c.id = r.id = "r" + n; } List<AutoRule> l = new ArrayList<>(rules); boolean old = false;
        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(c.id)) { l.set(i, c); old = true; } if (!old) { if (l.size() >= AutoRule.MOST) throw new IllegalArgumentException("20 routines at most"); l.add(c); } forget(c.id); store(l); }
    /** Routines from a backup: those that are not here yet are added, nothing is replaced. Returns how many. */
    static int add(String list) {
        java.util.concurrent.FutureTask<Integer> t = new java.util.concurrent.FutureTask<>(() -> it == null ? 0 : it.join(AutoRule.read(list))); if (Looper.myLooper() == Looper.getMainLooper()) t.run(); else new Handler(Looper.getMainLooper()).post(t);
        try { return t.get(20, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception e) { Log.w(Features.TAG, "routines not restored", e); return 0; } }
    private static String same(AutoRule r) { AutoRule c = r.copy(); c.id = ""; c.on = false; return AutoRule.write(Collections.singletonList(c)); }
    private int join(List<AutoRule> more) {
        List<AutoRule> l = new ArrayList<>(rules); Set<String> have = new HashSet<>(); for (AutoRule r : l) have.add(same(r)); int n = p.getInt("last", 0), k = 0;
        for (AutoRule r : more) if (l.size() < AutoRule.MOST && have.add(same(r))) { AutoRule c = r.copy(); c.id = "r" + ++n; l.add(c); k++; } if (k > 0) { p.edit().putInt("last", n).commit(); store(l); } return k; }
    void remove(String id) { List<AutoRule> l = new ArrayList<>(rules); l.removeIf(r -> r.id.equals(id)); forget(id); store(l); }
    void top(String id) { AutoRule r = find(id); if (r == null) return; List<AutoRule> l = new ArrayList<>(rules); l.remove(r); l.add(0, r); store(l); }
    private void forget(String id) { active.remove(id); left.remove(id); rest.remove(id); starts.remove(id); }
    private void store(List<AutoRule> l) { if (!p.edit().putString("list", AutoRule.write(l)).putInt("boot", android.provider.Settings.Global.getInt(app.getContentResolver(), "boot_count", 0)).commit()) throw new IllegalStateException("not saved"); rules = l; change(); }
    String summary() {
        int n = 0; String now = ""; for (AutoRule r : rules) { if (r.on) n++; if (active.contains(r.id)) now = now.isEmpty() ? r.title() : now + "; " + r.title(); }
        return !now.isEmpty() ? "Running now: " + now : n > 0 ? n == 1 ? "1 routine is on" : n + " routines are on" : "The phone changes settings by itself: at night, at home, in the car"; }
    /** What the page says about one routine. */
    String state(AutoRule r) {
        if (!r.on) return "Off"; if (r.when.equals(AutoRule.APP) && !installed(app, r.what)) return "Waits: this app is not installed"; if (r.when.equals(AutoRule.APP) && f.game.plays(r.what)) return "Does not run: this app is in game mode, which has its own settings"; if (r.when.equals(AutoRule.BT)) try { if (gone(r.what)) return "Waits: this device is no longer paired"; } catch (SecurityException e) { return "Waits: this app needs the permission \"Nearby devices\""; }
        if (rest.containsKey(r.id)) return "Takes a break: started and ended too often"; return !active.contains(r.id) ? "On" : waits && held() ? "Waits for the end of the call or game" : waits ? "Running, but not everything is changed yet" : "Running now"; }
    private boolean gone(String mac) { BluetoothManager m = app.getSystemService(BluetoothManager.class); BluetoothAdapter a = m == null ? null : m.getAdapter(); return a != null && a.getState() == BluetoothAdapter.STATE_ON && BluetoothAdapter.checkBluetoothAddress(mac) && a.getRemoteDevice(mac).getBondState() == BluetoothDevice.BOND_NONE; }
    Runnable page;   // the open page, draws itself again
    static String line() { return it == null ? null : it.summary(); }

    // ---------------------------------------------------------------- news, only as long as a routine needs them
    private void change() {
        listen(); Features.safe("routine apps", f.watch::update); look(); app.writeConfig(); }
    private void listen() {
        hear("clock", any(AutoRule.TIME), Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED); hear("bt", any(AutoRule.BT), BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED, BluetoothAdapter.ACTION_STATE_CHANGED);
        hear("power", any(AutoRule.POWER), Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED); if (!any(AutoRule.POWER)) cable = null; hear("low", any(AutoRule.LOW), Intent.ACTION_BATTERY_CHANGED); wifi(any(AutoRule.WIFI)); missing(); }
    private void hear(String k, boolean w, String... actions) {
        if (w == heard.containsKey(k)) return; if (!w) { app.unregisterReceiver(heard.remove(k)); return; }
        IntentFilter i = new IntentFilter(); for (String a : actions) i.addAction(a); if (k.equals("apps")) i.addDataScheme("package"); BroadcastReceiver rx = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent x) { Features.safe("routine news", () -> got(k, x)); } };
        heard.put(k, rx); app.registerReceiver(rx, i, Context.RECEIVER_EXPORTED); }   // only the system can send these
    private void got(String k, Intent i) {
        switch (k) {
            case "low": { boolean n = false; for (AutoRule r : rules) n |= r.on && r.when.equals(AutoRule.LOW) && low(r, i) != active.contains(r.id); if (n) look(); return; }   // comes often, so only the number is compared
            case "power": cable = Intent.ACTION_POWER_CONNECTED.equals(i.getAction()); soon(2000); return;
            case "bt": if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(i.getAction())) { sound = SystemClock.elapsedRealtime() + 5000; soon(5000); } else soon(1000); return;   // the sound needs a moment to change over to a headset
            case "apps": Features.safe("routine apps", f.watch::update); missing(); soon(1000); return;
            case "wait": nap = NAP; soon(1500); return;
            default: soon(200);
        } }
    private final Runnable look = () -> Features.safe("routines", this::look);
    private void soon(long ms) { awake(ms + 3000); h.removeCallbacks(look); h.postDelayed(look, ms); }
    private void awake(long ms) { app.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "x6711:routine").acquire(ms); }
    /** From AppWatch: which apps it has to report, and that one of them came or went. */
    static Set<String> apps() { Set<String> s = new HashSet<>(); if (it != null) for (AutoRule r : it.rules) if (r.on && r.when.equals(AutoRule.APP)) s.add(r.what); return s; }
    static void app(String pkg) { if (it != null && apps().contains(pkg)) it.soon(300); }
    static boolean installed(Context c, String pkg) { try { c.getPackageManager().getApplicationInfo(pkg, 0); return true; } catch (PackageManager.NameNotFoundException e) { return false; } }
    /** The app of a routine was removed: notice when it is installed again. */
    private void missing() { boolean m = false; for (String s : apps()) m |= !installed(app, s); hear("apps", m, Intent.ACTION_PACKAGE_ADDED); }
    static boolean fired(String action) { boolean mine = CLOCK.equals(action) || LATER.equals(action); if (mine && it != null) { it.awake(5000); it.look(); } return mine; }

    // ---- the name of the Wi-Fi. Android tells it only to apps that may use the location; the root helper reads it, once for each connection.
    private ConnectivityManager.NetworkCallback net; private Network link; private String ssid; private long ask; private int asks; private Consumer<List<String>> names;
    private void wifi(boolean on) {
        if (on == (net != null)) return; ConnectivityManager c = app.getSystemService(ConnectivityManager.class); if (!on) { c.unregisterNetworkCallback(net); net = null; link = null; ssid = null; h.removeCallbacks(again); return; }
        ConnectivityManager.NetworkCallback n = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network x) { Features.safe("routine Wi-Fi", () -> { if (net != this || x.equals(link)) return; link = x; ssid = null; asks = 0; ask(); }); }
            @Override public void onLost(Network x) { Features.safe("routine Wi-Fi", () -> { if (net != this || !x.equals(link)) return; link = null; ssid = null; h.removeCallbacks(again); soon(200); }); } };
        net = n; c.registerNetworkCallback(new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).removeCapability(NetworkCapabilities.NET_CAPABILITY_TRUSTED).build(), n, h); }
    private final Runnable again = () -> Features.safe("routine Wi-Fi", () -> { if (asks < 5) ask(); else if (names != null) { ask = 0; Consumer<List<String>> n = names; names = null; n.accept(new ArrayList<>()); } });
    /** After five times it stays with the last question: the helper may still be starting. */
    private void ask() { asks++; ask = Math.max(ask + 1, SystemClock.elapsedRealtime() / 1000 + 1); awake(8000); app.writeConfig(); h.removeCallbacks(again); h.postDelayed(again, 6000); }
    /** For the page: the network that is in use now comes first, then the saved ones. */
    void networks(Consumer<List<String>> out) { names = out; asks = 2; ask(); }
    static void arrived() { if (it != null) Features.safe("routine Wi-Fi", it::answer); }
    private void answer() {
        File d = new File(app.getFilesDir(), "ctl/wifi"); String now = null, id = null; List<String> l = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(d), java.nio.charset.StandardCharsets.UTF_8))) { String s; while ((s = r.readLine()) != null && l.size() < 200) { if (s.startsWith("id=")) id = s.substring(3); else if (s.startsWith("now=")) now = s.substring(4); else if (s.startsWith("net=") && !l.contains(s.substring(4))) l.add(s.substring(4)); } } catch (IOException e) { Log.w(Features.TAG, "no Wi-Fi name: " + e.getClass().getSimpleName()); return; }
        d.delete(); if (ask == 0 || !String.valueOf(ask).equals(id)) return; h.removeCallbacks(again); boolean known = now != null && !now.isEmpty();
        if (names != null) { Consumer<List<String>> n = names; names = null; if (known) { l.remove(now); l.add(0, now); } n.accept(l); }
        if (link == null) { ask = 0; return; } if (!known) { h.postDelayed(again, 3000); return; } ask = 0; ssid = now; look(); }

    // ---------------------------------------------------------------- which routines run
    private Boolean cable; private long sound;   // sound: until then a headset may still be taking over the sound
    static Intent battery(Context c) { return c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)); }
    static boolean plugged(Intent b) { return b != null && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0; }
    /** Ends three percent higher than it starts, so that it does not go back and forth. */
    private boolean low(AutoRule r, Intent b) { if (b == null || !b.hasExtra(BatteryManager.EXTRA_LEVEL)) return active.contains(r.id); int n = b.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / Math.max(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100)), l = Integer.parseInt(r.what); return active.contains(r.id) ? n < l + 3 : n < l; }
    private boolean due(AutoRule r) {
        switch (r.when) {
            case AutoRule.TIME: return r.inTime(System.currentTimeMillis(), TimeZone.getDefault());
            case AutoRule.WIFI: return link != null && r.what.equals(ssid);
            case AutoRule.BT: { BluetoothManager m = app.getSystemService(BluetoothManager.class); BluetoothAdapter a = m == null ? null : m.getAdapter(); return a != null && a.getState() == BluetoothAdapter.STATE_ON && BluetoothAdapter.checkBluetoothAddress(r.what) && (Boolean) H.call(a.getRemoteDevice(r.what), "isConnected"); }
            case AutoRule.POWER: { Intent b = battery(app); return cable != null ? cable : b == null ? active.contains(r.id) : plugged(b); }
            case AutoRule.LOW: return low(r, battery(app));
            default: return f.watch.front(r.what);
        } }
    /** How long the reason has to be gone: a weak Wi-Fi, a loose cable or a look at another app must not switch everything back and forth. */
    static long grace(String when) { switch (when) { case AutoRule.WIFI: return 120000; case AutoRule.BT: return 30000; case AutoRule.POWER: return 15000; case AutoRule.APP: return 3000; default: return 0; } }
    /** An alarm clock set for the minute in which the routine ends needs a moment until it sounds; AutoPhone.later sees it then. */
    private static long grace(AutoRule r) { return r.when.equals(AutoRule.TIME) && r.then.containsKey("alarm") ? 8000 : grace(r.when); }
    void look() {
        h.removeCallbacks(look); long now = SystemClock.elapsedRealtime(), later = Long.MAX_VALUE; Set<String> was = new LinkedHashSet<>(active), there = new HashSet<>(); List<AutoRule> fresh = new ArrayList<>();
        for (AutoRule r : rules) { if (!r.on) continue; there.add(r.id); boolean d; try { d = due(r); } catch (RuntimeException e) { Log.w(Features.TAG, "routine " + r.when, e); d = active.contains(r.id); }
            Long t = rest.get(r.id); if (t != null) { if (now < t) { later = Math.min(later, t); d = false; } else rest.remove(r.id); }
            if (d && r.when.equals(AutoRule.BT) && !active.contains(r.id) && now < sound) { later = Math.min(later, sound); continue; }   // also when other news come in between, for example the charger in the car
            if (d) { left.remove(r.id); if (!active.contains(r.id)) { if (often(r, now)) { later = Math.min(later, now + REST); continue; } active.add(r.id); fresh.add(r); } }
            else if (active.contains(r.id)) { long g = grace(r), s = left.computeIfAbsent(r.id, x -> now); if (now - s >= g) { active.remove(r.id); left.remove(r.id); } else later = Math.min(later, s + g); } }
        active.retainAll(there); left.keySet().retainAll(there); rest.keySet().retainAll(there); if (!was.equals(active)) { p.edit().putString("active", String.join(",", active)).commit(); Entries.changed(app, "auto_row"); }
        alarms(later); nap = NAP; boolean held = sync(); if (page != null) page.run(); for (AutoRule r : fresh) if (!held && r.then.containsKey("open")) Features.safe("routine app", () -> open(r.then.get("open"))); }
    /** The same thing comes and goes all the time: this routine takes a break. Opening an app or a time of day is never "too often". */
    private boolean often(AutoRule r, long now) {
        if (r.when.equals(AutoRule.APP) || r.when.equals(AutoRule.TIME)) return false; ArrayDeque<Long> q = starts.computeIfAbsent(r.id, x -> new ArrayDeque<>()); while (!q.isEmpty() && now - q.peek() > SPAN) q.poll(); if (q.size() < TIMES) { q.add(now); return false; } q.clear(); rest.put(r.id, now + REST);
        app.getSystemService(NotificationManager.class).notify(NOTE, Features.note(app, "routines", "Routines", NotificationManager.IMPORTANCE_LOW).setContentTitle("A routine takes a break").setContentText(r.title() + ": it started and ended too often. It tries again in half an hour.").setContentIntent(PendingIntent.getActivity(app, 7, new Intent(app, AutoPage.class), PendingIntent.FLAG_IMMUTABLE)).setAutoCancel(true).build()); return true; }
    private PendingIntent pi(String a) { return PendingIntent.getBroadcast(app, 0, new Intent(app, FeatureReceiver.class).setAction(a), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT); }
    private void alarms(long later) {
        long now = System.currentTimeMillis(), t = Long.MAX_VALUE, n = SystemClock.elapsedRealtime(); for (AutoRule r : rules) if (r.on && r.when.equals(AutoRule.TIME)) t = Math.min(t, r.next(now, TimeZone.getDefault()));
        alarm(AlarmManager.RTC_WAKEUP, t, CLOCK); boolean near = later != Long.MAX_VALUE && later - n < 10000; alarm(AlarmManager.ELAPSED_REALTIME_WAKEUP, near ? Long.MAX_VALUE : later, LATER); if (near) soon(Math.max(50, later - n)); }
    private void alarm(int type, long t, String a) {
        PendingIntent x = pi(a); if (t == Long.MAX_VALUE) { alarms.cancel(x); return; } try { alarms.setExactAndAllowWhileIdle(type, t, x); } catch (SecurityException e) { alarms.setAndAllowWhileIdle(type, t, x); } }
    private void open(String pkg) {
        if (!app.getSystemService(PowerManager.class).isInteractive() || app.getSystemService(KeyguardManager.class).isKeyguardLocked()) return; Intent i = app.getPackageManager().getLaunchIntentForPackage(pkg); if (i != null) app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }

    // ---------------------------------------------------------------- bring the phone to the wanted state
    List<AutoRule> running() { List<AutoRule> l = new ArrayList<>(); for (AutoRule r : rules) if (active.contains(r.id)) l.add(r); return l; }
    /** A routine whose reason is gone only keeps what it has for its last seconds. Nothing new is changed then, for example when a call or a game has just ended. */
    private List<AutoRule> wanted() { List<AutoRule> l = new ArrayList<>(); for (AutoRule r : running()) { if (left.containsKey(r.id)) { r = r.copy(); r.then.entrySet().removeIf(e -> !(e.getKey().equals("zen") ? p.getBoolean("zen_on", false) && e.getValue().equals(p.getString("zen_who", "")) : values.has(e.getKey(), e.getValue()))); } l.add(r); } return l; }
    /** A call or a game goes first. */
    boolean held() { try { return app.getSystemService(AudioManager.class).getMode() != AudioManager.MODE_NORMAL || app.getSystemService(TelecomManager.class).isInCall() || f.game.playing(); } catch (RuntimeException e) { Log.w(Features.TAG, "routine: no answer about calls", e); return true; } }
    private boolean sync() {
        boolean held = held(), ok = active.isEmpty() && values.clean() && !p.getBoolean("zen_on", false); if (!held && !ok) { Map<String, String> want = AutoRule.merge(wanted()); String z = want.remove("zen");
            try { ok = zen(z); } catch (RuntimeException e) { Log.w(Features.TAG, "routine: Do Not Disturb", e); ok = false; }
            ok &= values.apply(want); for (String e : values.errors) Log.w(Features.TAG, "routine: " + e); }
        waiting(!ok); return held; }
    /** Something has to wait: then, and only then, these news are heard as well, and it is looked at again with growing pauses, without waking the phone. */
    private static final long NAP = 3000; private long nap = NAP; private boolean waits; private final Runnable retry = () -> Features.safe("routines", () -> { nap = Math.min(MOST, nap * 2); sync(); }); private final AudioManager.OnModeChangedListener mode = m -> { nap = NAP; soon(1500); };
    private final GameEngineApi.Listener game = new GameEngineApi.Listener() { @Override public void gameFront(String x) {} @Override public void gameAway(String x) { soon(1500); } @Override public void gameOver(String x, GameEngineApi.Session s) { soon(1500); } @Override public void numbers(GameEngineApi.Status s) {} @Override public void message(String t) {} };
    /** From AppWatch: an app that had a speed of its own is gone. */
    static void calm() { if (it != null && it.waits) it.soon(1500); }
    private void waiting(boolean w) {
        h.removeCallbacks(retry); hear("wait", w, "android.intent.action.PHONE_STATE", "android.media.INTERNAL_RINGER_MODE_CHANGED_ACTION", NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED, NotificationManager.ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED, Intent.ACTION_AIRPLANE_MODE_CHANGED, "android.net.wifi.WIFI_STATE_CHANGED", BluetoothAdapter.ACTION_STATE_CHANGED, Intent.ACTION_POWER_DISCONNECTED);
        if (w != waits) { AudioManager a = app.getSystemService(AudioManager.class); if (w) { a.addOnModeChangedListener(app.getMainExecutor(), mode); f.game.addListener(game); } else { a.removeOnModeChangedListener(mode); f.game.removeListener(game); } waits = w; } if (w) h.postDelayed(retry, nap); }

    // ---- Do Not Disturb: a mode of our own beside all others. Ending it never ends the owner's own one or his schedule, and the other way round.
    private boolean zenSure;
    /** Our own modes that no note knows any more, for example after the data of this app was deleted in the middle of a routine: they would keep the phone quiet for ever. */
    static void strays(App a) {
        NotificationManager m = a.getSystemService(NotificationManager.class); if (!m.isNotificationPolicyAccessGranted()) return; List<String> known = Arrays.asList(a.getSharedPreferences("auto", Context.MODE_PRIVATE).getString("zen_rule", ""), a.getSharedPreferences("game", Context.MODE_PRIVATE).getString("zen_rule", ""));
        for (Map.Entry<String, AutomaticZenRule> e : m.getAutomaticZenRules().entrySet()) if (!known.contains(e.getKey()) && Condition.isValidId(e.getValue().getConditionId(), a.getPackageName())) { Log.i(Features.TAG, "old mode removed"); m.removeAutomaticZenRule(e.getKey()); } }
    /** The right to use it is given by the root helper as long as a routine or a game needs it. */
    static boolean zen() { if (it == null) return false; for (AutoRule r : it.rules) if (r.on && r.then.containsKey("zen")) return true; return it.p.getBoolean("zen_on", false); }
    private boolean zen(String who) {
        boolean was = p.getBoolean("zen_on", false); if (who == null && !was || zenSure && who != null && was && who.equals(p.getString("zen_who", ""))) return true; NotificationManager m = app.getSystemService(NotificationManager.class); String id = p.getString("zen_rule", null);
        if (!m.isNotificationPolicyAccessGranted()) { if (who != null) return false; p.edit().putBoolean("zen_on", false).commit(); return true; }   // without the right Android has removed the mode itself
        Uri u = Condition.newId(app).appendPath("routine").build();
        if (who == null) { if (id != null && m.getAutomaticZenRule(id) != null) m.setAutomaticZenRuleState(id, new Condition(u, "No routine", Condition.STATE_FALSE, Condition.SOURCE_CONTEXT)); p.edit().putBoolean("zen_on", false).commit(); zenSure = false; app.writeConfig(); return true; }
        int t = who.equals("stars") ? ZenPolicy.PEOPLE_TYPE_STARRED : ZenPolicy.PEOPLE_TYPE_CONTACTS;   // somebody can always get through: with nobody at all Android also takes over the sound mode
        ZenPolicy z = new ZenPolicy.Builder().allowAlarms(true).allowMedia(true).allowSystem(false).allowReminders(true).allowEvents(false).allowCalls(t).allowRepeatCallers(true).allowMessages(t).allowConversations(ZenPolicy.CONVERSATION_SENDERS_IMPORTANT).build();
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Routine", u).setConfigurationActivity(new ComponentName(app, AutoPage.class)).setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY).setType(AutomaticZenRule.TYPE_OTHER).setZenPolicy(z).setIconResId(R.drawable.ic).setTriggerDescription("While a routine runs").setManualInvocationAllowed(false).setEnabled(true).build();
        p.edit().putBoolean("zen_on", true).commit();
        if (id == null || m.getAutomaticZenRule(id) == null) { id = m.addAutomaticZenRule(rule); if (id == null) throw new IllegalStateException("no rule"); } else if (!who.equals(p.getString("zen_who", ""))) m.updateAutomaticZenRule(id, rule);
        p.edit().putString("zen_rule", id).putString("zen_who", who).commit(); m.setAutomaticZenRuleState(id, new Condition(u, "Routine", Condition.STATE_TRUE, Condition.SOURCE_CONTEXT)); zenSure = true; return true; }

    /** Lines for the root helper, which checks every value again. aprof: LineageOS has "System profiles"; two automatic helpers would work against each other. */
    static String rootLines() { Auto a = it; if (a == null) return ""; return "aprof=" + a.any() + "\n" + a.phone.root() + (a.ask == 0 ? "" : "awifi=" + a.ask + (a.names == null ? "" : ":all") + "\n"); }
}
