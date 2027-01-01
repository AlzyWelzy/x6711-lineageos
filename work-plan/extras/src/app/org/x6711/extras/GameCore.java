package org.x6711.extras;
import java.util.*;
/**
 * The life of one game session. Plain Java without Android, tested on the laptop (test/GameTest.java).
 * IDLE -> (game comes to the front) SETTLE -> FRONT <-> AWAY -> IDLE. All settings are changed only in FRONT and are back in every other state.
 */
final class GameCore {
    static final int IDLE = 0, SETTLE = 1, FRONT = 2, AWAY = 3;
    static final long SETTLE_MS = 1000, CHECK_MS = 700, LOOK_MS = 5000, TICK_MS = 30000, GRACE_MS = 5 * 60000, RETRY_MS = 10000;
    interface Host {
        long now();
        /** One timer per name; a new time replaces the old one. It ends in timer(name). */
        void after(String timer, long ms); void cancel(String timer);
        /** Is this game really what the owner sees now? */
        boolean inFront(String pkg);
        /** Does Android still count it as an app on the screen, perhaps beside or under another window? */
        boolean there(String pkg);
        /** The settings this game wants at this moment. */
        Map<String, String> want(String pkg);
        void front(String pkg, boolean first); void away(String pkg); void over(String pkg, long start, long playedMs); void tick(String pkg);
    }
    private final Host h; private final GameUndo undo;
    private int state = IDLE, tries, retries, again; private String pkg, stopped; private long start, frontAt, played, awayAt; private boolean seen, there;
    GameCore(Host h, GameUndo u) { this.h = h; undo = u; }
    int state() { return state; }
    /** A game is just opening. Not any more when it has stayed under another window or in a small floating picture for some seconds: that can last for hours. */
    boolean settling() { return state == SETTLE && tries < 4; }
    String game() { return pkg; }
    long startedAt() { return start; }
    long playedMs() { return played + (state == FRONT ? h.now() - frontAt : 0); }
    long awayMs() { return state == AWAY ? h.now() - awayAt : 0; }

    /** First call after the process started: puts back what a crash or restart left behind. */
    void recover() { back(); }

    void entered(String p) {
        if (p.equals(stopped)) { h.cancel("forget"); return; }
        if (pkg != null && !p.equals(pkg)) finish();
        stopped = null; there = true; h.cancel("check");
        if (pkg == null) { pkg = p; start = h.now(); played = 0; seen = false; }
        if (state == FRONT) return;
        if (state == IDLE) state = SETTLE;
        h.cancel("end"); tries = 0; h.after("settle", SETTLE_MS);
    }
    /** Not on the front any more, or the process is gone. Checked again a moment later, because this also comes when the watch list is renewed. */
    void left(String p) { if (p.equals(stopped)) h.after("forget", GRACE_MS); if (p.equals(pkg)) { there = false; h.after("check", CHECK_MS); } }

    void timer(String t) {
        switch (t) {
            case "settle":
                if (pkg == null || state == FRONT) return;
                if (!h.inFront(pkg)) { if (++tries < 4) h.after("settle", 2000); else if (state == SETTLE) { if (there && h.there(pkg)) h.after("settle", tries < 60 ? LOOK_MS : TICK_MS); else finish(); }   /* still on the screen, under another window: Android does not tell us when that window goes */ else { h.after("end", Math.max(1, GRACE_MS - (h.now() - awayAt))); h.after("look", LOOK_MS); } return; }
                state = FRONT; again = 0; frontAt = h.now(); boolean first = !seen; seen = true; h.after("tick", TICK_MS); h.front(pkg, first); refresh(); return;
            case "check":
                if (pkg == null) return; if (h.inFront(pkg)) { there = true; return; }   // a false alarm
                h.cancel("settle"); if (state == FRONT) goAway(); else if (state == SETTLE) finish(); else h.after("end", Math.max(1, GRACE_MS - (h.now() - awayAt))); return;
            case "tick":
                if (state != FRONT) return;
                if (!h.inFront(pkg)) { goAway(); return; }   // a missed callback must not leave settings changed
                h.tick(pkg); refresh(); h.after("tick", TICK_MS); return;
            case "end": if (state != AWAY) return; if (there && h.there(pkg)) h.after("end", GRACE_MS); else finish(); return;   // behind a chat window it is not over
            case "look":   // the game stayed on the screen while another window had the focus: Android does not tell us when the focus comes back
                if (state != AWAY || !there || !h.there(pkg)) return;
                if (h.inFront(pkg)) { h.cancel("end"); tries = 0; h.after("settle", SETTLE_MS); } else h.after("look", LOOK_MS); return;
            case "again": refresh(); return;   // something was not ready, for example the Do Not Disturb right on first use
            case "forget": stopped = null; return;
            case "retry": if (state != FRONT) back(); return;
        }
    }
    /** Something the wanted settings depend on has changed. */
    void refresh() { if (state != FRONT) return; if (undo.apply(h.want(pkg))) again = 0; else if (++again <= 5) h.after("again", 3000); }
    /** Stopped by the owner while the game is open: hands off until the game has been away for a while. */
    void stop() { if (pkg == null) return; String p = pkg; finish(); stopped = p; }
    /** Master switch off or this app is no longer a game. */
    void drop(String p) { if (p == null || p.equals(stopped)) stopped = null; if (pkg != null && (p == null || p.equals(pkg))) finish(); }

    private void goAway() { played += h.now() - frontAt; awayAt = h.now(); state = AWAY; h.cancel("tick"); back(); h.after("end", GRACE_MS); if (there) h.after("look", LOOK_MS); h.away(pkg); }
    private void finish() {
        long total = playedMs(), s = start; String p = pkg; boolean real = seen; state = IDLE; pkg = null; played = 0; seen = there = false;
        for (String t : new String[]{"settle", "check", "look", "tick", "end"}) h.cancel(t);
        back(); if (real) h.over(p, s, total);
    }
    private void back() { if (undo.back()) { retries = 0; h.cancel("retry"); } else if (++retries <= 30) h.after("retry", RETRY_MS); }
}
