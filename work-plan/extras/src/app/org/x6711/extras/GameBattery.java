package org.x6711.extras;
/** Battery sums during a game, only from the charge counter (Android's own idea of the battery size is wrong on this phone). Plain Java, tested on the laptop. */
final class GameBattery {
    static final long WEAK_MS = 10 * 60000; static final int WEAK_UAH = 50000;
    private long at = -1, since; private int uah, drained; private boolean plugged; private long unpluggedMs, plugAt; private int plugUah; private boolean weakTold;
    void reset() { at = -1; drained = 0; unpluggedMs = 0; weakTold = false; }
    /** One reading. Returns true once when the battery still falls although the phone is plugged in. */
    boolean add(long now, int counterUah, boolean isPlugged) {
        if (counterUah <= 0) return false;
        boolean weak = false;
        if (at < 0 || isPlugged != plugged) { plugAt = now; plugUah = counterUah; }
        else if (!plugged) { drained += Math.max(0, uah - counterUah); unpluggedMs += now - at; }
        else if (!weakTold && now - plugAt >= WEAK_MS) { if (plugUah - counterUah >= WEAK_UAH) weak = weakTold = true; else { plugAt = now; plugUah = counterUah; } }
        at = now; uah = counterUah; plugged = isPlugged; return weak;
    }
    /** The game was away: the time in between does not count. */
    void pause() { at = -1; }
    int drained() { return drained; }
    long unpluggedMs() { return unpluggedMs; }
    /** Percent of a full battery per hour, from this session when it is long enough, otherwise from earlier ones (0 = unknown). */
    static double perHour(int drainedUah, long ms, int fullUah, double before) { if (ms < 10 * 60000 || fullUah <= 0) return before; double now = drainedUah * 100.0 / fullUah * 3600000 / ms; return before > 0 ? (now * ms + before * 1800000) / (ms + 1800000) : now; }
    /** Minutes until 5 percent, -1 = unknown. */
    static int minutes(int percent, double perHour) { return perHour < 1 ? -1 : (int) Math.max(0, (percent - 5) * 60 / perHour); }
}
