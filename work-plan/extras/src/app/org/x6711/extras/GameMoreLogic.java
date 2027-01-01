package org.x6711.extras;
/** The decisions of the second part of the gaming features. Plain Java without Android, tested on the laptop. All times in milliseconds since the phone started. */
final class GameMoreLogic {
    /**
     * Stay on the chosen network. Android is told to stay only after that network has answered once, and is free again after three lost answers in a row
     * or when the network is gone. After ten good answers it is held again, but at most three times in one session: a line that keeps failing is left alone.
     */
    static final class Stay {
        static final int LOST = 3, GOOD = 10, TIMES = 3; private int good, bad, held; private boolean hold;
        boolean hold() { return hold; }
        /** One look, every three seconds. Returns true when hold() has changed. */
        boolean look(boolean there, boolean answered) {
            boolean was = hold;
            if (there && answered) { bad = 0; good++; if (!hold && held < TIMES && good >= (held == 0 ? 1 : GOOD)) { hold = true; held++; } }
            else { good = 0; bad++; if (hold && bad >= (there ? LOST : 2)) hold = false; }
            return was != hold; }
    }

    /** Break hint: counts play without a pause of five minutes, over all games. */
    static final class Break {
        static final long PAUSE = 5 * 60000; private long played, since = -1, left = -1; private int told;
        void front(long now) { if (since >= 0) return; if (left >= 0 && now - left >= PAUSE) { played = 0; told = 0; } since = now; left = -1; }
        void away(long now) { if (since < 0) return; played += now - since; since = -1; left = now; }
        long played(long now) { return played + (since < 0 ? 0 : now - since); }
        /** Minutes played, or 0 when there is nothing to say. Said once per full stretch of "every" minutes. */
        int due(long now, int every) { if (every <= 0) return 0; int m = (int) (played(now) / 60000), n = m / every; if (n <= told) return 0; told = n; return m; }
    }

    /** Cooling before charging. Numbers of the battery as Android gives them: tenths of a degree, percent. */
    static final int HOT = 400, COOL = 370, LOW = 21; static final int TRIES = 3 /* if the pause itself makes Android report "unplugged", this ends the going back and forth */; static final long COOL_MAX = 20 * 60000, ARMED = 30 * 60000;
    static boolean coolStart(boolean plugged, int temp, int percent) { return plugged && temp >= HOT && temp < 800 && percent >= LOW; }
    static boolean coolOn(boolean plugged, int temp, int percent, long now, long end) { return plugged && temp > COOL && temp < 800 && percent >= LOW && now < end; }

    /** Held volume keys. The system sends a held key here instead of changing the volume, so the key that is not chosen has to change it. WIPE stands for whatever the owner chose, once per hold. */
    static final class Keys {
        static final int NOTHING = 0, WIPE = 1, LOUDER = 2, QUIETER = 3; private boolean done;
        int key(boolean down, int repeat, boolean up, boolean wipeUp) {
            if (!down) { if (up == wipeUp) done = false; return NOTHING; }
            if (up != wipeUp) return up ? LOUDER : QUIETER;
            if (repeat == 0) { done = false; return NOTHING; } if (done) return NOTHING; done = true; return WIPE; }
    }
    static int number(String s, int std) { try { return Integer.parseInt(s); } catch (NumberFormatException e) { return std; } }
}
