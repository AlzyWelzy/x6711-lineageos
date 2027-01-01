package org.x6711.extras;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.ContactsContract.PhoneLookup;
import android.provider.Settings;
import android.telecom.*;
import android.telephony.SmsManager;
import android.telephony.TelephonyManager;
import android.util.Log;
import java.util.*;
/**
 * "I am playing" by SMS after a phone call that rang, or was held back, while a game was in front and was not answered. CallWatch tells us about the calls; off = nothing runs.
 * The text goes out only after the call is over, from the SIM card that was called, and is counted on disk BEFORE it is sent. The decisions are in GameSmsLogic.
 */
final class GameSms {
    static final String KEY = "ui_m_reply", TEXT = "I am playing a game right now and will call you back later. (Automatic reply)"; private static final String LIST = "sms_sent";
    /** What is asked from the phone, replaced in the tests. */
    interface Phone { void look(GameSmsLogic.Facts f, String number, PhoneAccountHandle sim); void send(int sub, String to, String text, PendingIntent done); }
    private static final class One { String pkg, number; PhoneAccountHandle sim; }
    static Phone phone; private static final Map<Call, One> ringing = new HashMap<>();
    private static String mode(App a, String game) { return GameUi.opt(a, game, KEY, "off"); }
    private static SharedPreferences p(Context c) { return c.getSharedPreferences("game", Context.MODE_PRIVATE); }

    // ---- called by CallWatch
    /** alone: no other call at the same time. */
    static void seen(Call c, boolean alone) { Features.safe("game text", () -> {
        Call.Details d = c.getDetails(); if (d == null) return; int s = d.getState();
        if (s != Call.STATE_RINGING) { if (s != Call.STATE_DISCONNECTED && s != Call.STATE_DISCONNECTING && s != Call.STATE_NEW) ringing.remove(c); return; }   // answered, also by a machine
        GameMore m = GameMore.it; String g = m == null ? null : m.playing(); if (g == null || ringing.containsKey(c) || !alone || mode(m.app, g).equals("off")) return; PhoneAccountHandle a = d.getAccountHandle(); Uri u = d.getHandle();
        if (d.getCallDirection() != Call.Details.DIRECTION_INCOMING || a == null || !"com.android.phone".equals(a.getComponentName().getPackageName()) || u == null || !"tel".equals(u.getScheme()) || d.getHandlePresentation() != TelecomManager.PRESENTATION_ALLOWED) return;
        if (!c.getChildren().isEmpty() || d.hasProperty(Call.Details.PROPERTY_CONFERENCE) || d.hasProperty(Call.Details.PROPERTY_EMERGENCY_CALLBACK_MODE) || d.hasProperty(Call.Details.PROPERTY_NETWORK_IDENTIFIED_EMERGENCY_CALL)) return;
        One o = new One(); o.pkg = g; o.number = u.getSchemeSpecificPart(); o.sim = a; ringing.put(c, o); }); }
    /** The call is over. Rejected by the owner (perhaps with a text of his own) or answered on another device = no text. */
    static void gone(Call c) { Features.safe("game text", () -> {
        final One o = ringing.remove(c); final GameMore m = GameMore.it; if (o == null || m == null) return; DisconnectCause w = c.getDetails() == null ? null : c.getDetails().getDisconnectCause(); if (w == null || w.getCode() != DisconnectCause.MISSED && w.getCode() != DisconnectCause.REMOTE) return;
        if (!o.pkg.equals(m.playing()) || GameSmsLogic.mobile(o.number) == null) return; final Phone x = phone != null ? phone : new Real(m.app);
        new Thread(() -> { final GameSmsLogic.Facts f = new GameSmsLogic.Facts(); f.to = GameSmsLogic.mobile(o.number); try { x.look(f, o.number, o.sim); } catch (RuntimeException e) { Log.w(Features.TAG, "game text", e); return; } m.h.post(() -> Features.safe("game text", () -> send(m, o, f, x))); }, "game-text").start(); }); }
    private static void send(GameMore m, One o, GameSmsLogic.Facts f, Phone x) {
        f.mode = mode(m.app, o.pkg); if (!o.pkg.equals(m.playing()) || !GameSmsLogic.may(f) || m.app.getSystemService(TelecomManager.class).isInCall()) return;
        GameSmsLogic.Sent s = GameSmsLogic.Sent.read(p(m.app).getString(LIST, "")); if (!s.add(o.pkg, System.currentTimeMillis(), f.to, f.person) || !p(m.app).edit().putString(LIST, s.write()).commit()) return;
        try { x.send(f.sub, f.to, TEXT, PendingIntent.getBroadcast(m.app, s.n, new Intent(m.app, GameSmsSent.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_UPDATE_CURRENT)); } catch (RuntimeException e) { Log.w(Features.TAG, "game text", e); told(false); } }
    /** From GameSmsSent: what became of it. Only a line in the panel, without a name; nothing when no window of ours is there. */
    static void told(boolean ok) { GameUiPanel x = GameMore.panel(); if (x != null && x.shown()) x.say(ok ? "Missed call: a text says that you are playing" : "Missed call: the text could not be sent"); }

    // ---- one session
    /** A game comes to the front for the first time since this app runs. */
    static void begins(App a, String pkg) { String s = p(a).getString(LIST, null); if (s != null && !GameSmsLogic.Sent.read(s).same(pkg, System.currentTimeMillis())) over(a); }
    static void over(App a) { if (p(a).contains(LIST)) p(a).edit().remove(LIST).commit(); }

    // ---- the row on the page of a game
    private static boolean allowed(Context c) { return c.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED; }
    static void row(Activity a, GameUiKit.Row r) { if (allowed(a)) return; r.say("Not possible yet: Android does not let this app send texts. Tap to ask."); r.setOnClickListener(v -> a.requestPermissions(new String[]{Manifest.permission.SEND_SMS}, 1)); }

    private static final class Real implements Phone {
        private final App c; Real(App c) { this.c = c; }
        @Override public void look(GameSmsLogic.Facts f, String number, PhoneAccountHandle sim) {
            f.allowed = allowed(c); f.flight = Settings.Global.getInt(c.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) != 0; f.emergency = SimRecorder.emergency(c, number); if (!f.allowed || f.flight || f.emergency) return;
            TelephonyManager t = c.getSystemService(TelephonyManager.class); f.sub = t.getSubscriptionId(sim); if (f.sub < 0) return; t = t.createForSubscriptionId(f.sub); f.sim = t.getSimCountryIso(); f.net = t.getNetworkCountryIso(); f.roaming = t.isNetworkRoaming();
            try (Cursor q = c.getContentResolver().query(Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)), new String[]{PhoneLookup.NUMBER, PhoneLookup.LOOKUP_KEY, PhoneLookup.STARRED}, null, null, null)) {
                while (q != null && q.moveToNext()) if (f.to.equals(GameSmsLogic.mobile(q.getString(0)))) { f.contact = true; if (f.person == null) f.person = "c" + q.getString(1); f.star |= q.getInt(2) == 1; } } if (f.contact) f.land = land(f.to); }   // Android also finds numbers that only end alike
        /** Without the 0 a land line in Bengaluru (080), Ahmedabad (079), Patna, Indore ... looks like a mobile number. Android's own number book knows; if it fails, no text. */
        private static boolean land(String to) { Object u = H.fixed(H.cls("com.android.i18n.phonenumbers.PhoneNumberUtil"), "getInstance"), n = H.call(u, "parse", new Class<?>[]{CharSequence.class, String.class}, to, "IN"); return "FIXED_LINE".equals(String.valueOf(H.call(u, "getNumberType", new Class<?>[]{n.getClass()}, n))); }
        @Override public void send(int sub, String to, String text, PendingIntent done) { c.getSystemService(SmsManager.class).createForSubscriptionId(sub).sendTextMessage(to, null, text, done, null); }
    }
}
