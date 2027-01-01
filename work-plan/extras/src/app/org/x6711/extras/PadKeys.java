package org.x6711.extras;
import java.util.*;
/** Which keys a computer has to see for a character. It depends on the keyboard layout that is set on the computer. Number = special keys * 256 + key (USB HID usage table, page 7). */
final class PadKeys {
    static final int CTRL = 1, SHIFT = 2, ALT = 4, WIN = 8, GR = 64, ENTER = 0x28, ESC = 0x29, BACK = 0x2a, TAB = 0x2b, SPACE = 0x2c, HOME = 0x4a, UP_PAGE = 0x4b, DELETE = 0x4c, END = 0x4d, DOWN_PAGE = 0x4e, RIGHT = 0x4f, LEFT = 0x50, DOWN = 0x51, UP = 0x52;
    static final String[] ID = {"us", "uk", "de"}, NAME = {"English (US)", "English (UK)", "German"};
    private static final Map<String, Map<Character, int[]>> ALL = new HashMap<>();
    private final Map<Character, int[]> m;
    PadKeys(String layout) { m = ALL.get(ALL.containsKey(layout) ? layout : "us"); }
    /** null = this keyboard has no such character. Mostly one key, two where a key only waits for the next one (^ on a German keyboard). */
    int[] of(char c) { return m.get(c); }
    /** Signs that a phone keyboard puts in by itself, as the plain ones every keyboard has. */
    static String plain(String s) { return s.replace("\r\n", "\n").replace('\r', '\n').replace('\u2018', '\'').replace('\u2019', '\'').replace('\u201c', '"').replace('\u201d', '"').replace('\u00a0', ' ').replace("\u2026", "..."); }

    private static void row(Map<Character, int[]> k, int mod, String chars, int... use) { for (int i = 0; i < chars.length(); i++) if (chars.charAt(i) != ' ') k.put(chars.charAt(i), new int[]{mod << 8 | (use.length == 1 ? use[0] + i : use[i])}); }
    private static final int[] SIGNS = {0x2d, 0x2e, 0x2f, 0x30, 0x31, 0x33, 0x34, 0x35, 0x36, 0x37, 0x38};
    private static Map<Character, int[]> letters() { Map<Character, int[]> k = new HashMap<>(); row(k, 0, "abcdefghijklmnopqrstuvwxyz", 4); row(k, SHIFT, "ABCDEFGHIJKLMNOPQRSTUVWXYZ", 4); row(k, 0, "1234567890", 0x1e); k.put(' ', new int[]{SPACE}); k.put('\n', new int[]{ENTER}); k.put('\t', new int[]{TAB}); return k; }
    private static void dead(Map<Character, int[]> k, char c, int key) { k.put(c, new int[]{key, SPACE}); }
    static {
        Map<Character, int[]> k = letters(); row(k, SHIFT, "!@#$%^&*()", 0x1e); row(k, 0, "-=[]\\;'`,./", SIGNS); row(k, SHIFT, "_+{}|:\"~<>?", SIGNS); ALL.put("us", k);
        k = letters(); row(k, SHIFT, "!\"\u00a3$%^&*()", 0x1e); row(k, 0, "-=[] ;'`,./", SIGNS); row(k, SHIFT, "_+{} :@\u00ac<>?", SIGNS); row(k, 0, "#", 0x32); row(k, SHIFT, "~", 0x32); row(k, 0, "\\", 0x64); row(k, SHIFT, "|", 0x64); row(k, GR, "\u20ac", 0x21); ALL.put("uk", k);
        k = letters(); int[] y = k.get('y'), z = k.get('z'), Y = k.get('Y'), Z = k.get('Z'); k.put('y', z); k.put('z', y); k.put('Y', Z); k.put('Z', Y); row(k, SHIFT, "!\"\u00a7$%&/()=", 0x1e); row(k, 0, "\u00df \u00fc+ \u00f6\u00e4 ,.-", SIGNS); row(k, SHIFT, "? \u00dc* \u00d6\u00c4\u00b0;:_", SIGNS); row(k, 0, "#", 0x32); row(k, SHIFT, "'", 0x32); row(k, 0, "<", 0x64); row(k, SHIFT, ">", 0x64);
        row(k, GR, "|", 0x64); row(k, GR, "@", 0x14); row(k, GR, "\u20ac", 0x08); row(k, GR, "{[]}\\~", 0x24, 0x25, 0x26, 0x27, 0x2d, 0x30); row(k, GR, "\u00b2\u00b3", 0x1f); row(k, GR, "\u00b5", 0x10); dead(k, '^', 0x35); dead(k, '\u00b4', 0x2e); dead(k, '`', SHIFT << 8 | 0x2e); ALL.put("de", k); }
}
