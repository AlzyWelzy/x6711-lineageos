package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.drawable.Icon;
import java.util.*;
/** Opens an app (chat apps, and the ones chosen in GameFloats) as a bubble over the game, with Android's own bubbles. Nothing is read from the app. */
final class GameUiFloat {
    private static final String[] KNOWN = {"com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "com.discord", "com.facebook.orca", "com.instagram.android", "org.thoughtcrime.securesms", "com.google.android.apps.messaging", "com.android.messaging", "com.snapchat.android"};
    static List<String> chats(Context c, String extra) { Set<String> l = new LinkedHashSet<>(); for (String p : extra.split(",")) if (!p.isEmpty()) l.add(p); l.addAll(Arrays.asList(KNOWN)); List<String> r = new ArrayList<>(); for (String p : l) if (c.getPackageManager().getLaunchIntentForPackage(p) != null) r.add(p); return r; }
    static boolean open(App app, String pkg) {
        Intent i = app.getPackageManager().getLaunchIntentForPackage(pkg); if (i == null) return false;
        try {
            final String tap = Arrays.asList(KNOWN).contains(pkg) ? "Tap to chat over the game" : "Tap to open over the game"; String name = GameUi.name(app, pkg), id = "chat_" + pkg; Icon icon = Icon.createWithBitmap(bitmap(GameUi.icon(app, pkg))); Person who = new Person.Builder().setName(name).setKey(pkg).setIcon(icon).setImportant(true).build();
            // this app has no launcher icon; Android accepts this name in place of a launcher activity (ShortcutService)
            app.getSystemService(ShortcutManager.class).pushDynamicShortcut(new ShortcutInfo.Builder(app, id).setShortLabel(name).setLongLived(true).setActivity(new ComponentName(app, "android.__dummy__")).setIntent(new Intent(Intent.ACTION_MAIN).setClassName(app, GameUiPage.class.getName())).setPerson(who).setIcon(icon).build());
            NotificationManager nm = app.getSystemService(NotificationManager.class); if (nm.getNotificationChannel("game_chat") == null) { NotificationChannel n = new NotificationChannel("game_chat", "Chat over the game", NotificationManager.IMPORTANCE_HIGH); n.setSound(null, null); n.enableVibration(false); n.setAllowBubbles(true); nm.createNotificationChannel(n); }
            PendingIntent pi = PendingIntent.getActivity(app, id.hashCode(), i, PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            nm.notify(id, 7110, new Notification.Builder(app, "game_chat").setSmallIcon(R.drawable.gameui_chat).setContentTitle(name).setContentText(tap).setShortcutId(id).setCategory(Notification.CATEGORY_MESSAGE).setContentIntent(pi)
                .setStyle(new Notification.MessagingStyle(new Person.Builder().setName("You").build()).addMessage(tap, System.currentTimeMillis(), who)).setBubbleMetadata(new Notification.BubbleMetadata.Builder(pi, icon).setDesiredHeight(560).setAutoExpandBubble(true).setSuppressNotification(true).build()).build());
            return true;
        } catch (RuntimeException e) { android.util.Log.e(GameUi.TAG, "bubble", e); return false; } }
    private static android.graphics.Bitmap bitmap(android.graphics.drawable.Drawable d) { android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(144, 144, android.graphics.Bitmap.Config.ARGB_8888); d.setBounds(0, 0, 144, 144); d.draw(new android.graphics.Canvas(b)); return b; }
}
