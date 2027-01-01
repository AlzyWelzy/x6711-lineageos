package org.x6711.extras;
import android.app.*;
import android.app.Notification.MessagingStyle.Message;
import android.content.*;
import android.os.*;
import android.service.notification.*;
import java.util.*;
/** Android's own way to see notifications, for "Keep messages" and "Important messages ring" only. Switched off in the manifest; Keep switches it on, the root helper gives the right. It changes and removes nothing. */
public class KeepService extends NotificationListenerService {
    private static KeepService on; private static boolean wanted; private static long since;
    static void want(Context c, boolean yes) { if (yes == wanted) return; wanted = yes; since = System.currentTimeMillis(); if (!yes) { on = null; return; } if (on == null) Keep.safe("connect", () -> requestRebind(new ComponentName(c, KeepService.class))); }   // the system lets go by itself when the service is switched off
    /** What came while the system had not connected us yet: just switched on, just unlocked, or this app was started again. Nothing is kept twice, and nothing old rings. */
    @Override public void onListenerConnected() { on = this; if (wanted && Keep.it != null) Keep.safe("first look", () -> { StatusBarNotification[] l = getActiveNotifications(); RankingMap m = getCurrentRanking(); long t = Math.max(since, System.currentTimeMillis() - 2 * KeepLogic.MIN); if (l != null) for (StatusBarNotification n : l) if (n != null) arrived(n, m, n.getPostTime() < t); }); }
    private static void arrived(StatusBarNotification n, RankingMap m, boolean old) { Ranking r = new Ranking(); Keep.it.arrived(n, old || m != null && m.getRanking(n.getKey(), r) && r.isSuspended()); }
    /** "Reset app preferences" in Settings takes the right away: the root helper looks again, and then the system connects by itself. */
    @Override public void onListenerDisconnected() { if (on == this) on = null; if (wanted && Keep.it != null) new Handler(Looper.getMainLooper()).postDelayed(() -> Keep.safe("right", () -> { App a = Keep.it.app; if (wanted && on == null && !a.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(new ComponentName(a, KeepService.class))) a.writeConfig(); }), 3000); }
    @Override public void onDestroy() { if (on == this) on = null; super.onDestroy(); }
    @Override public void onNotificationPosted(StatusBarNotification n, RankingMap m) { if (wanted && Keep.it != null && n != null) Keep.safe("posted", () -> arrived(n, m, false)); }
    @Override public void onNotificationRemoved(StatusBarNotification n) { if (wanted && Keep.it != null && n != null) Keep.safe("removed", () -> Keep.it.gone(n.getKey())); }

    /** Only chats and SMS of this phone's own user. No calls, alarms, music, downloads and the like, and not the second copy of a cloned app. */
    static boolean maybe(StatusBarNotification s) {
        Notification n = s.getNotification(); String c = n.category; if (s.isOngoing() || (n.flags & (Notification.FLAG_GROUP_SUMMARY | Notification.FLAG_FOREGROUND_SERVICE)) != 0 || Notification.CATEGORY_CALL.equals(c) || Notification.CATEGORY_ALARM.equals(c) || Notification.CATEGORY_MISSED_CALL.equals(c)) return false;
        return (Notification.CATEGORY_MESSAGE.equals(c) || n.extras != null && n.extras.containsKey(Notification.EXTRA_MESSAGES)) && android.os.Process.myUserHandle().equals(s.getUser()) && !"org.x6711.extras".equals(s.getPackageName()); }
    /** A chat sends its last messages along each time, so a message that came in between is found too. What the owner wrote himself is left out. */
    static List<KeepBox.Msg> read(StatusBarNotification s) {
        Notification n = s.getNotification(); Bundle e = n.extras; List<KeepBox.Msg> r = new ArrayList<>(); String title = name(e.getCharSequence(Notification.EXTRA_TITLE)), chat = name(e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)); Parcelable[] all = e.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (all != null && all.length > 0) for (Message x : Message.getMessagesFromBundleArray(all)) { if (x.getSenderPerson() == null) continue; String who = name(x.getSenderPerson().getName()); add(r, s, who.isEmpty() ? title : who, chat.equals(who) ? "" : chat, x.getText() == null || x.getText().length() == 0 ? "Photo or file" : x.getText(), x.getTimestamp()); }
        else { CharSequence t = e.getCharSequence(Notification.EXTRA_TEXT), b = e.getCharSequence(Notification.EXTRA_BIG_TEXT); add(r, s, title, "", b != null && (t == null || b.length() > t.length()) ? b : t, n.when > 0 ? n.when : s.getPostTime()); } return r; }
    private static String name(CharSequence s) { return KeepLogic.chat(GameInbox.clean(s, KeepLogic.NAME)); }
    private static void add(List<KeepBox.Msg> r, StatusBarNotification s, String who, String chat, CharSequence text, long at) { KeepBox.Msg m = new KeepBox.Msg(); m.body = GameInbox.clean(text, KeepLogic.TEXT); if (m.body.isEmpty()) return; m.pkg = s.getPackageName(); m.who = who; m.chat = chat; m.at = Math.min(at, System.currentTimeMillis() + KeepLogic.DAY); r.add(m); }
}
