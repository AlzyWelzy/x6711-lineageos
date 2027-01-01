package org.x6711.extras;
import android.content.Context;
import android.os.Bundle;
import java.io.File;
import java.util.*;
/** Videos made in games: moves them to the SD card with the proven copy of the SD card pages (copy, read back, compare, only then remove). Runs in the ":card" process like those pages. */
public class GameVideos extends CardUi {
    private static final long FRESH = 3 * 60000; static boolean ending;   /* removes the phone's copies */ private static String note; private static GameVideos now; private final Set<String> sel = new LinkedHashSet<>(); private List<File> all; private final Runnable tick = () -> { if (now == this) draw(); };
    static List<File> find(File phone, long time) {
        List<File> l = new ArrayList<>(); File[] a = new File(phone, "Movies/Games").listFiles(); if (a != null) for (File f : a) if (f.isFile() && f.length() > 0 && !f.getName().startsWith(".") && f.getName().toLowerCase(Locale.ROOT).endsWith(".mp4") && time - f.lastModified() > FRESH) l.add(f);   // a video that is still being written stays
        l.sort((x, y) -> Long.compare(y.lastModified(), x.lastModified())); return l; }
    @Override protected void onCreate(Bundle b) { super.onCreate(b); setTitle("Game videos"); if (b != null) { ArrayList<String> s = b.getStringArrayList("sel"); if (s != null) sel.addAll(s); } else if (!busy()) note = null; }
    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putStringArrayList("sel", new ArrayList<>(sel)); }
    @Override protected void onStart() { super.onStart(); now = this; load(); }
    @Override protected void onStop() { super.onStop(); if (now == this) now = null; CardJob.UI.removeCallbacks(tick); }
    @Override public void onBackPressed() { goBack(); }
    private static boolean busy() { return CardJob.busy() || ending; }
    private void load() { draw(); if (busy()) return; new Thread(() -> { List<File> l = find(CardJob.phone(), System.currentTimeMillis()); CardJob.UI.post(() -> { if (now != this) return; all = l; sel.retainAll(names(l)); draw(); }); }).start(); }
    private static List<String> names(List<File> l) { List<String> r = new ArrayList<>(); for (File f : l) r.add(CardMover.rel(CardJob.phone(), f)); return r; }
    private void draw() {
        CardJob.UI.removeCallbacks(tick); clear(); button(null, null);
        if (busy()) { text("You can leave this page. Do not take the card out."); String p = CardJob.progress(this); big(p.isEmpty() ? "Starting" : p, "Working", null); if (!ending && "move".equals(CardJob.op) && CardJob.canStop()) button("Stop", () -> { CardJob.cancel(this); button("Stop", null); }); show(); CardJob.UI.postDelayed(tick, 700); return; }
        if (note != null) { head("Result"); card(note, null, null); }
        if (CardJob.card(this) == null) { text((CardVol.find(this) != null ? "The whole SD card is used for apps, so it has no place for files." : "There is no SD card in the phone, or Android cannot read it.") + " Game videos stay in Movies, Games on the phone."); show(); return; }
        text("Each video you choose is copied to the card, read back and compared. Only then the phone's copy is removed. They stay visible in the gallery. To bring one back: Settings, Storage, Move old files.");
        if (all == null) { text("Looking for videos"); show(); return; } head("On the phone"); if (all.isEmpty()) { text("No game videos. A video made in the last three minutes appears a little later."); show(); return; }
        File ph = CardJob.phone(); long total = 0, sum = 0; for (File f : all) total += f.length(); boolean every = sel.size() == all.size(); check("Choose all", count(all.size()) + ", " + size(total), every, () -> { if (every) sel.clear(); else sel.addAll(names(all)); draw(); });
        for (File f : all) { String r = CardMover.rel(ph, f); boolean on = sel.contains(r); if (on) sum += f.length(); check(f.getName(), size(f.length()) + ", " + CardActivity.day(f.lastModified()), on, () -> { if (!sel.remove(r)) sel.add(r); draw(); }); }
        String s = size(sum); button(sel.isEmpty() ? "Choose videos to move" : "Move " + count(sel.size()) + " (" + s + ")", sel.isEmpty() ? null : () -> ask("Move " + count(sel.size()) + " to the SD card?", "This makes " + s + " free on the phone. After that these videos exist only on the card. A card can break or get lost, so keep another copy of what matters most.").setPositiveButton("Move", (d, x) -> move()).show()); show(); }
    private static String count(int n) { return n + (n == 1 ? " video" : " videos"); }
    void move() {
        final Context c = getApplicationContext(); note = null; List<String> l = new ArrayList<>(sel); sel.clear(); all = null;
        boolean ok = CardJob.start(c, "move", l, null, r -> { ending = true; final android.os.PowerManager.WakeLock wl = CardJob.awake(c); new Thread(() -> { String t; try { long[] z = CardJob.afterMove(c, r); String bad = CardActivity.bad(c, r); t = (z[0] == 0 ? "Nothing was moved." : count((int) z[0]) + " moved, " + size(z[1]) + " free again.") + (z[2] == 0 ? "" : " " + count((int) z[2]) + " stayed on the phone." + (bad.isEmpty() ? "" : "\n" + bad)); } catch (RuntimeException e) { android.util.Log.e(App.TAG, "game videos", e); t = "Finished, but the result could not be shown"; }
            final String f = t; CardJob.UI.post(() -> { ending = false; CardService.job(c, false); if (now != null) { note = f; now.load(); } else CardActivity.done(c, f); if (wl.isHeld()) wl.release(); }); }).start(); });
        if (!ok) note = "The SD card is busy with something else. Try again in a moment."; draw(); }
}
