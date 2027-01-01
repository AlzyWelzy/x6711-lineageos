package org.x6711.extras;
import android.app.*;
import android.app.Notification.MessagingStyle.Message;
import android.content.*;
import android.database.Cursor;
import android.os.*;
import android.provider.ContactsContract;
import android.service.notification.*;
import java.util.*;
/** Android's own way to see notifications. Connected only while a game with this option is in front; the right is given by the root helper and taken away when no game uses it. Only messages and missed calls are looked at. */
public class GameInboxService extends NotificationListenerService {
    static final class Mail { String key, pkg, who = "", text = ""; long stamp; boolean important, banner; PendingIntent open; }
    private static GameInboxService on; private static boolean wanted; private static volatile Set<String> stars = Collections.emptySet();
    static void want(Context c, boolean yes) {
        if (yes == wanted && (on != null) == yes) return; wanted = yes;
        if (!yes) { stars = Collections.emptySet(); if (on != null) { on.requestUnbind(); on = null; } return; }
        final Context a = c.getApplicationContext(); new Thread(() -> stars = favourites(a), "game-favourites").start(); if (on == null) requestRebind(new ComponentName(a, GameInboxService.class)); }
    @Override public void onListenerConnected() { if (wanted) on = this; else requestUnbind(); }
    @Override public void onListenerDisconnected() { if (on == this) on = null; }
    @Override public void onDestroy() { if (on == this) on = null; super.onDestroy(); }
    @Override public void onNotificationPosted(StatusBarNotification n, RankingMap m) { if (wanted) Features.safe("message", () -> { Mail x = read(n, stars); if (x == null || GameMore.it == null) return; Ranking r = new Ranking(); if (m != null && m.getRanking(n.getKey(), r)) rank(x, r); GameMore.it.arrived(x); }); }
    @Override public void onNotificationRemoved(StatusBarNotification n, RankingMap m, int why) { if (GameMore.it != null && (why == REASON_CLICK || why == REASON_CANCEL || why == REASON_APP_CANCEL || why == REASON_APP_CANCEL_ALL)) GameMore.it.inbox.gone(n.getKey()); }

    private static void rank(Mail x, Ranking r) {
        NotificationChannel c = r.getChannel(); if (c != null && c.isImportantConversation()) x.important = true; x.banner = r.matchesInterruptionFilter() && !r.isSuspended() && r.getImportance() >= NotificationManager.IMPORTANCE_HIGH; }
    /** null = not a message. Calls, alarms and everything that stays in the bar are never touched. */
    static Mail read(StatusBarNotification s, Set<String> stars) {
        Notification n = s.getNotification(); String cat = n.category; if (s.isOngoing() || (n.flags & (Notification.FLAG_GROUP_SUMMARY | Notification.FLAG_FOREGROUND_SERVICE)) != 0 || Notification.CATEGORY_CALL.equals(cat) || Notification.CATEGORY_ALARM.equals(cat)) return null;
        Bundle e = n.extras; List<Message> l = Message.getMessagesFromBundleArray(e.getParcelableArray(Notification.EXTRA_MESSAGES)); boolean missed = Notification.CATEGORY_MISSED_CALL.equals(cat); if (l.isEmpty() && !missed && !Notification.CATEGORY_MESSAGE.equals(cat)) return null;
        Mail m = new Mail(); m.key = s.getKey(); m.pkg = s.getPackageName(); m.open = n.contentIntent; m.stamp = s.getPostTime(); String title = str(e.getCharSequence(Notification.EXTRA_TITLE)), text = str(e.getCharSequence(Notification.EXTRA_TEXT)), person = title;
        if (missed) { m.who = title; m.text = text.isEmpty() ? "Missed call" : text; person = title + "\n" + text; }
        else if (!l.isEmpty()) { Message x = l.get(l.size() - 1); if (x.getSenderPerson() == null) return null;   // written by the owner himself
            String from = str(x.getSenderPerson().getName()), chat = str(e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)); m.who = from.isEmpty() ? title : chat.isEmpty() || chat.equals(from) ? from : from + ", " + chat; m.text = str(x.getText()); if (Keep.redacted(m.text)) m.text = HIDDEN; if (m.text.isEmpty()) m.text = "Photo or file"; m.stamp = x.getTimestamp(); person = from.isEmpty() ? title : from; }
        else { m.who = title; m.text = Keep.redacted(text) ? HIDDEN : text; }
        for (String p : person.split("\n")) if (stars.contains(p.trim().toLowerCase(Locale.ROOT))) m.important = true; return m; }
    /** Android hands over a changed copy when a message looks like it holds a code: no sender, no text. */
    static final String HIDDEN = "New message, maybe with a code. Open it to read it.";
    private static String str(CharSequence s) { return s == null ? "" : s.toString(); }
    /** Names of the contacts with a star. Kept in memory only while a game runs. */
    private static Set<String> favourites(Context c) {
        Set<String> r = new HashSet<>(); try (Cursor q = c.getContentResolver().query(ContactsContract.Contacts.CONTENT_URI, new String[]{ContactsContract.Contacts.DISPLAY_NAME_PRIMARY}, "starred=1", null, null)) { while (q != null && q.moveToNext()) { String s = q.getString(0); if (s != null && !s.trim().isEmpty()) r.add(s.trim().toLowerCase(Locale.ROOT)); } } catch (RuntimeException e) { android.util.Log.w(Features.TAG, "favourites", e); } return r; }
}
