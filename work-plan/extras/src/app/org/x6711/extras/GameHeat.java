package org.x6711.extras;
/**
 * Decides how far to step down before the phone slows itself down: 0 = nothing, 1 = a little, 2 = clearly, 3 = as cool as possible.
 * It only ever lowers the load; the maker's own heat protection is not touched. The limits are a proposal and must be checked in a real 30 minute game.
 */
final class GameHeat {
    static final long UP_MS = 60000, DOWN_MS = 180000;
    private static final float[] HEAD = {0.70f, 0.80f, 0.90f}, BATT = {41f, 43f, 45f}; private static final float HEAD_GAP = 0.08f, BATT_GAP = 2f;
    private int step; private long changed = -UP_MS, coolSince = -1;
    int step() { return step; }
    void reset() { step = 0; changed = -UP_MS; coolSince = -1; }
    /** headroom: Android's value, 1 = "severe" (50 degrees of the case here), NaN = unknown; status 0..6 as Android reports it; battery in degrees, below 0 = unknown. */
    int update(long now, float headroom, float battery, int status) {
        int hot = level(headroom, battery, 0, status), cool = level(headroom, battery, 1, status);
        if (hot > step) { coolSince = -1; if (now - changed >= UP_MS || status >= 3) { step = status >= 3 ? 3 : step + 1; changed = now; } }
        else if (cool < step) { if (coolSince < 0) coolSince = now; if (now - coolSince >= DOWN_MS) { step--; changed = now; coolSince = now; } }
        else coolSince = -1;
        return step;
    }
    /** gap 1: the lower limits that count for going back up in speed. */
    private static int level(float head, float batt, int gap, int status) {
        int l = status >= 3 ? 3 : status == 2 ? 2 : 0;
        for (int i = 0; i < 3; i++) if ((!Float.isNaN(head) && head >= HEAD[i] - gap * HEAD_GAP) || (batt > 0 && batt >= BATT[i] - gap * BATT_GAP)) l = Math.max(l, i + 1);
        return l;
    }
}
