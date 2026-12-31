package org.x6711.extras;
import java.util.*;
/**
 * Messages that arrived during a game. They exist only in memory: nothing is written to the storage or to the log, and everything is forgotten
 * when a new session starts, when the owner clears the list, when a message was read on another device during the game and at the latest after six hours. Plain Java.
 */
final class GameInbox {
    static final long KEEP = 6 * 3600000L; static final int MAX = 100;
    static final class Item { String key, pkg, app, who, text; long time, last; int count; boolean important, locked; Object open; }
    private final LinkedHashMap<String, Item> items = new LinkedHashMap<>();
    /** One conversation = one row with its newest message. stamp = time of the newest message. Returns null when nothing is new. */
    Item add(String key, String pkg, String app, String who, String text, long stamp, long now, boolean important, boolean locked, Object open) {
        expire(now); who = clean(who, 60); text = clean(text, 300); if (locked) { who = app; text = "New message"; } if (who.isEmpty()) who = app; if (text.isEmpty()) return null;
        Item o = items.remove(key); if (o != null && stamp <= o.last && text.equals(o.text)) { items.put(key, o); return null; }
        Item i = new Item(); i.key = key; i.pkg = pkg; i.app = app; i.who = who; i.text = text; i.last = stamp; i.time = now; i.count = o == null ? 1 : o.count + 1; i.important = important || o != null && o.important; i.locked = locked; i.open = open; items.put(key, i);
        if (items.size() > MAX) items.remove(items.keySet().iterator().next()); return i; }
    void gone(String key) { items.remove(key); }
    void clear() { items.clear(); }
    void expire(long now) { items.values().removeIf(i -> now - i.time >= KEEP); }
    /** Important first, then the newest first. */
    List<Item> list(long now) { expire(now); List<Item> l = new ArrayList<>(items.values()); Collections.reverse(l); l.sort((a, b) -> Boolean.compare(b.important, a.important)); return l; }
    /** For the notification: numbers only, no names and no words. Empty when there is nothing. */
    String counts(long now) {
        int n = 0, c = 0, s = 0; for (Item i : list(now)) { n += i.count; c++; if (i.important) s++; }
        return c == 0 ? "" : n + (n == 1 ? " message" : " messages") + (c > 1 ? " from " + c + " chats" : "") + (s > 0 ? ", " + s + " important" : ""); }
    static String line(Item i) { return i.locked ? "New message in " + i.app : cut(i.who + ": " + i.text, 64); }
    /** One line of ordinary text: no line breaks, no signs that turn the direction of the writing, no invisible signs. */
    static String clean(CharSequence s, int max) {
        if (s == null) return ""; StringBuilder b = new StringBuilder(); boolean gap = false;
        for (int i = 0; i < s.length() && b.length() < max * 2; i++) { char c = s.charAt(i); int t = Character.getType(c);
            if (Character.isWhitespace(c) || Character.isSpaceChar(c)) { gap = b.length() > 0; continue; } if (t == Character.CONTROL || t == Character.FORMAT && c != '\u200d') continue; if (gap) { b.append(' '); gap = false; } b.append(c); }
        return cut(b.toString(), max); }
    static String cut(String s, int max) { if (s.length() <= max) return s; int e = max - 1; if (Character.isHighSurrogate(s.charAt(e - 1))) e--; return s.substring(0, e) + "\u2026"; }
}
