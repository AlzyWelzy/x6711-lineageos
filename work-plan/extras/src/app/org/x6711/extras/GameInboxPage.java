package org.x6711.extras;
import android.app.*;
import android.content.Intent;
import android.os.Bundle;
import android.view.WindowManager;
import java.util.*;
/** What arrived during the game. No screenshots and no picture in the recent apps. */
public class GameInboxPage extends CardUi {
    @Override protected void onCreate(Bundle b) { super.onCreate(b); getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE); setTitle("While you played"); }
    @Override protected void onResume() { super.onResume(); draw(); }
    @Override public void onBackPressed() { goBack(); }
    private void draw() {
        clear(); button(null, null); getSystemService(NotificationManager.class).cancel(GameMore.N_INBOX); GameInbox in = GameMore.it == null ? new GameInbox() : GameMore.it.inbox; List<GameInbox.Item> l = in.list(GameMore.now()); if (l.isEmpty()) { text("No messages. This list is kept only in memory and is empty after a restart."); show(); return; }
        boolean head = false; for (GameInbox.Item i : l) { if (i.important && !head) { head("Important"); head = true; } else if (!i.important && head) { head("Other messages"); head = false; }
            card(i.who + (i.count > 1 ? " (" + i.count + ")" : ""), i.text + (i.locked ? "" : "\n" + i.app), () -> open(in, i)); }
        text("Tap to open the chat. This list is kept only in memory, for at most six hours."); button("Clear the list", () -> { in.clear(); draw(); }); show(); }
    private void open(GameInbox in, GameInbox.Item i) {
        in.gone(i.key); try { if (i.open != null) { ((PendingIntent) i.open).send(this, 0, null, null, null, null, ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle()); return; } } catch (PendingIntent.CanceledException e) { /* the app took it back: open the app itself */ }
        Intent x = getPackageManager().getLaunchIntentForPackage(i.pkg); if (x != null) startActivity(x.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); else draw(); }
}
