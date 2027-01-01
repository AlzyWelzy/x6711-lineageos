package org.x6711.extras;
import java.util.List;
import java.util.Set;
/**
 * What the game page, the in-game panel and the tile need from the engine. The user side only ever talks to this interface;
 * GameUiLink holds the one place that connects it to the class GameEngine.
 * All calls are made on the main thread and must return at once. Values are plain strings, so that a new option needs no new method.
 */
public interface GameEngineApi {
    /** Packages the owner chose as games. */
    Set<String> games();
    /** Installed apps that call themselves games and are not chosen yet. */
    List<String> suggested();
    void setGame(String pkg, boolean on);

    /** Option of one game; pkg null = the value for all games. Never null: an unknown or unset option gives its standard value. */
    String get(String pkg, String key);
    void set(String pkg, String key, String value);
    /** False when this phone or this engine cannot do it; the page then leaves the row out instead of promising something. */
    boolean supports(String key);

    /** Never null. While no game runs only game == null and the master switch are meaningful. */
    Status status();
    /** Ends the session and puts every changed setting back, although the game is still open. */
    void stop();
    /** A change for the running session only; it is gone when the game ends. */
    void live(String key, String value);
    void addListener(Listener l);
    void removeListener(Listener l);
    /** How many viewers want live numbers (meter or open panel). With 0 nothing may be measured for display. */
    void watching(boolean on);
    /** Past sessions, newest first. */
    List<Session> sessions();
    void clearSessions();

    interface Listener {
        /** A chosen game came to the front (again). */
        void gameFront(String pkg);
        /** It left the front; the session stays open for a while so that one can return. */
        void gameAway(String pkg);
        /** The session is over; s is its record, or null when it was too short to keep. */
        void gameOver(String pkg, Session s);
        /** New numbers, about once a second and only while somebody watches. */
        void numbers(Status s);
        /** One short sentence for the player, for example "Warm: screen speed lowered to 90". */
        void message(String text);
    }
    /** Every number that is not known is -1. */
    final class Status {
        public boolean enabled; public String game; public boolean front; public String level = "";
        public int fps = -1, hz = -1, batteryPercent = -1, watts10 = -1, pingMs = -1, lossPercent = -1; public float batteryTemp = -1, skinTemp = -1; public int throttle = 0;
        public boolean plugged, directPower; /** the running test "best setting", "" = none */ public String test = ""; public long startedAt = 0, playedMs = 0;
    }
    final class Session {
        public String pkg = "", level = ""; public long start, playedMs; public int avgFps = -1, lowFps = -1, avgPing = -1, batteryUsed = -1, chargedMs = 0, drops = 0; public float startTemp = -1, maxTemp = -1; public boolean plugged;
    }
}
