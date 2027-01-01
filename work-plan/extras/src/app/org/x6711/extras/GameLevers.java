package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.net.wifi.WifiManager;
import android.os.*;
import android.provider.Settings;
import android.service.notification.*;
import android.util.Log;
import java.lang.reflect.InvocationTargetException;
import java.util.Objects;
/** Reads and writes the real settings for GameUndo. Every lever is one text value; the engine decides, this class only does. */
final class GameLevers implements GameUndo.Io {
    static final String P60 = "debug.graphics.game_default_frame_rate.disabled"; private static final int EXPAND = 0x10000, HOME = 0x200000, RECENT = 0x1000000, SEARCH = 0x2000000;
    private final App app; private final GameStore st; private final Runnable config; private WifiManager.WifiLock wifi; private final StatusBarManager bar;
    private String wifiFor = "", bars = "", root = "", direct = "";
    /** config: hand the switches to the root helper soon (several changes give one file). */
    GameLevers(App a, GameStore s, Runnable config) { app = a; st = s; this.config = config; bar = a.getSystemService(StatusBarManager.class); }
    boolean directPower() { return "1".equals(direct); }
    String root() { return root; }

    @Override public boolean ours(String n) { return !n.equals("zen") && !n.equals("bright") && !n.equals("over60"); }
    @Override public String read(String n) {
        ContentResolver r = app.getContentResolver();
        switch (n) {
            case "rate": { String s = app.prefs.getString("saved_rate", null); return s != null ? s : Settings.System.getString(r, "min_refresh_rate") + "|" + Settings.System.getString(r, "peak_refresh_rate"); }   // AppWatch's note of the owner's values goes first
            case "over60": return "true".equals(prop(P60)) ? "true" : "false";
            case "bright": return Settings.System.getString(r, Settings.System.SCREEN_BRIGHTNESS_MODE);
            case "zen": { String id = st.p.getString("zen_rule", null); return id != null && nm().isNotificationPolicyAccessGranted() && nm().getAutomaticZenRuleState(id) == Condition.STATE_TRUE ? st.p.getString("zen_calls", "all") : ""; }
            case "wifi": return wifiFor; case "bars": return bars; case "root": return root; case "direct": return direct;
        }
        throw new IllegalArgumentException(n);
    }
    @Override public void write(String n, String v, boolean back) {
        ContentResolver r = app.getContentResolver(); Log.i(Features.TAG, "game: " + n + (back ? " back to " : " = ") + (v == null ? "standard" : v.trim().replace('\n', ' ')));
        switch (n) {
            case "rate": {
                if (app.prefs.contains("saved_rate")) { app.prefs.edit().putString("saved_rate", v).commit(); if (back) { app.features.watch.speed(); return; } }   // an app with its own speed is in front too, perhaps the game itself: it puts back what is noted here, so the note must follow every change of ours. Without ours its own speed counts again
                String[] x = v.split("\\|", 2); put(r, "peak_refresh_rate", x[1]); put(r, "min_refresh_rate", x[0]); return; }
            case "over60": { Object g = call(cls("android.app.IGameManagerService$Stub"), "asInterface", new Class<?>[]{IBinder.class}, service("game")); H.call(g, "toggleGameDefaultFrameRate", new Class<?>[]{boolean.class}, !"true".equals(v)); return; }
            case "bright": Settings.System.putString(r, Settings.System.SCREEN_BRIGHTNESS_MODE, v); return;
            case "zen": zen(v == null ? "" : v); return;
            case "wifi": wifi(v == null ? "" : v); return;
            case "bars": bars(v == null ? "" : v); return;
            case "root": root = v == null ? "" : v; config.run(); return;
            case "direct": direct = v == null ? "" : v; config.run(); return;
        }
        throw new IllegalArgumentException(n);
    }
    private static void put(ContentResolver r, String k, String v) { Settings.System.putString(r, k, "null".equals(v) ? null : v); }

    /** Wi-Fi power saving off. The lock only counts while the app it is written for is in front, so it is written for the game. */
    private void wifi(String uid) {
        if (wifi != null) { if (wifi.isHeld()) wifi.release(); wifi = null; } wifiFor = "";
        if (uid.isEmpty()) return;
        WifiManager.WifiLock l = app.getSystemService(WifiManager.class).createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "x6711:game"); l.setReferenceCounted(false);
        try { l.setWorkSource(WorkSource.class.getConstructor(int.class).newInstance(Integer.parseInt(uid))); } catch (ReflectiveOperationException e) { throw new IllegalStateException("WorkSource", e); }
        l.acquire(); wifi = l; wifiFor = uid;
    }
    /** Android itself lifts this when our process dies. Home and recents only stop when both are switched off. */
    private void bars(String v) { H.call(bar, "disable", new Class<?>[]{int.class}, v.equals("full") ? EXPAND | HOME | RECENT | SEARCH : v.equals("shade") ? EXPAND : 0); bars = v; }

    /** Needs EXPAND_STATUS_BAR, an ordinary permission that every app gets by asking in its manifest. */
    void openShade() { H.call(bar, "expandNotificationsPanel"); }

    /** "Reset app preferences" in Settings takes this right away, without a word to the root helper. */
    boolean mayZen() { return nm().isNotificationPolicyAccessGranted(); }
    private NotificationManager nm() { return app.getSystemService(NotificationManager.class); }
    /** Our own "Gaming" mode in Settings > Modes. What the owner changes there stays: Android keeps his changes against ours. */
    private void zen(String calls) {
        NotificationManager m = nm(); String id = st.p.getString("zen_rule", null); android.net.Uri u = Condition.newId(app).appendPath("game").build();
        if (calls.isEmpty()) { if (id != null) m.setAutomaticZenRuleState(id, new Condition(u, "No game", Condition.STATE_FALSE, Condition.SOURCE_CONTEXT)); return; }
        if (!mayZen()) { config.run(); throw new IllegalStateException("no Do Not Disturb right yet"); }   // the new list asks the root helper, which gives it within a second or two
        ZenPolicy z = new ZenPolicy.Builder().allowAlarms(true).allowMedia(true).allowSystem(false).allowReminders(false).allowEvents(false)
            .allowCalls(calls.equals("none") ? ZenPolicy.PEOPLE_TYPE_NONE : calls.equals("favourites") ? ZenPolicy.PEOPLE_TYPE_STARRED : ZenPolicy.PEOPLE_TYPE_ANYONE).allowRepeatCallers(!calls.equals("none"))
            .allowMessages(ZenPolicy.PEOPLE_TYPE_NONE).allowConversations(ZenPolicy.CONVERSATION_SENDERS_NONE).showPeeking(false).showFullScreenIntent(false).showStatusBarIcons(true).showInNotificationList(true).showBadges(true).build();
        AutomaticZenRule rule = new AutomaticZenRule.Builder("Gaming", u).setConfigurationActivity(page()).setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY).setType(AutomaticZenRule.TYPE_OTHER)
            .setZenPolicy(z).setIconResId(R.drawable.ic).setTriggerDescription("While you play").setManualInvocationAllowed(false).setEnabled(true).build();
        if (id == null || m.getAutomaticZenRule(id) == null) { id = m.addAutomaticZenRule(rule); if (id == null) throw new IllegalStateException("no rule"); st.p.edit().putString("zen_rule", id).putString("zen_calls", calls).commit(); }
        else if (!calls.equals(st.p.getString("zen_calls", ""))) { m.updateAutomaticZenRule(id, rule); st.p.edit().putString("zen_calls", calls).commit(); }
        m.setAutomaticZenRuleState(id, new Condition(u, "Playing", Condition.STATE_TRUE, Condition.SOURCE_CONTEXT));
    }
    /** The game page when it is built in, otherwise any page of ours: Android wants one that exists. */
    private ComponentName page() {
        for (String n : new String[]{".SetGames", ".SetGaming", ".GameUiPage", ".Choice"}) { ComponentName c = new ComponentName(app.getPackageName(), app.getPackageName() + n); try { app.getPackageManager().getActivityInfo(c, 0); return c; } catch (android.content.pm.PackageManager.NameNotFoundException e) { /* next */ } }
        throw new IllegalStateException("no page");
    }

    // ---- Android's own game mode of one app. Not part of a session: a smaller picture only works from the next start of the game.
    void mode(String pkg, int want, int scale) {
        Object g = app.getSystemService("game"); if (g == null) return; int cur = (Integer) H.call(g, "getGameMode", new Class<?>[]{String.class}, pkg); if (cur == 0) return;   // Android does not see it as a game
        String k = "mode_" + pkg, old = st.p.getString(k, null);
        if (want == 1) { if (old != null) { H.call(g, "setGameMode", new Class<?>[]{String.class, int.class}, pkg, Integer.parseInt(old)); st.p.edit().remove(k).commit(); } return; }
        if (old == null) st.p.edit().putString(k, String.valueOf(cur)).commit();
        if (want == 4) try {
            Class<?> b = cls("android.app.GameModeConfiguration$Builder"); Object x = b.getConstructor().newInstance(); b.getMethod("setScalingFactor", float.class).invoke(x, scale / 100f);
            H.call(g, "updateCustomGameModeConfiguration", new Class<?>[]{String.class, cls("android.app.GameModeConfiguration")}, pkg, b.getMethod("build").invoke(x));
        } catch (ReflectiveOperationException e) { throw new IllegalStateException("picture size", e); }
        if (cur != want) H.call(g, "setGameMode", new Class<?>[]{String.class, int.class}, pkg, want);
    }

    /** Android's own mode of this app now, 0 = Android does not see it as a game and refuses another picture size. */
    int modeOf(String pkg) { Object g = app.getSystemService("game"); return g == null ? 0 : (Integer) H.call(g, "getGameMode", new Class<?>[]{String.class}, pkg); }
    boolean scales(String pkg) { return modeOf(pkg) != 0; }

    static Class<?> cls(String n) { return H.cls(n); }
    static Object call(Class<?> k, String m, Class<?>[] t, Object... a) {
        try { return k.getMethod(m, t).invoke(null, a); } catch (InvocationTargetException e) { throw new IllegalStateException(m, e.getCause()); } catch (ReflectiveOperationException e) { throw new IllegalStateException(m, e); } }
    static IBinder service(String n) { IBinder b = (IBinder) call(cls("android.os.ServiceManager"), "getService", new Class<?>[]{String.class}, n); if (b == null) throw new IllegalStateException("no service " + n); return b; }
    static String prop(String k) { return (String) call(cls("android.os.SystemProperties"), "get", new Class<?>[]{String.class}, k); }
}
