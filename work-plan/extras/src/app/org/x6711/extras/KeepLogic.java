package org.x6711.extras;
import java.util.*;
import java.util.regex.Pattern;
/** Decisions about kept and important messages, without Android, so that they can be tested on a computer. */
final class KeepLogic {
    static final long MIN = 60000, DAY = 86400000L, PAUSE = 5 * MIN, LATE = 15 * MIN; static final int ROWS = 5000, TEXT = 1000, NAME = 80, PICKS = 50;
    private static final int I = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern NUMBER = Pattern.compile("(?<![\\p{Nd}.,/]|\\p{Nd}:)(?:\\p{Nd}[ -]?){4,8}(?![\\p{Nd}/]|[.,:]\\p{Nd})"), MIXED = Pattern.compile("(?<![\\p{L}\\p{Nd}-])(?=[A-Z-]*\\p{Nd})[A-Z\\p{Nd}-]{4,12}(?![\\p{L}\\p{Nd}-])"),
        SURE = Pattern.compile("one[ -]?time|(?<!\\p{L})otps?(?!\\p{L})|verification|verify|2fa|two[ -]?factor|passcode|(security|login|log-in|access|confirmation|authentication) code|ओटीपी|वन टाइम|सत्यापन", I),
        MAYBE = Pattern.compile("code|password|(?<!\\p{L})([mt]?pin|cvv|tan)(?!\\p{L})|log ?in|sign ?in|authenticat|कोड|पिन|पासवर्ड", I), AFTER = Pattern.compile("(code|password)( is)? ?[=:-]? ?(?=[a-z-]*\\p{Nd})[a-z\\p{Nd}-]{4,12}(?![\\p{L}\\p{Nd}])", I), COUNT = Pattern.compile("\\s*\\(\\p{Nd}+ [^()]*\\)$");
    /** Looks like a one-time code of a bank or a login. When in doubt: yes, it is then not kept. */
    static boolean code(String t) { return NUMBER.matcher(t).find() && (SURE.matcher(t).find() || MAYBE.matcher(t).find()) || SURE.matcher(t).find() && MIXED.matcher(t).find() || AFTER.matcher(t).find(); }
    /** Some apps write "Your login code" as the title and only the number below it, or everything into the title. */
    static boolean code(String title, String t) { return code(t) || code(title) || (SURE.matcher(title).find() || title.toLowerCase(Locale.ROOT).contains("code")) && (NUMBER.matcher(t).find() || MIXED.matcher(t).find()); }
    /** "Family (3 messages)" is the chat "Family". */
    static String chat(String s) { return COUNT.matcher(s).replaceFirst(""); }
    private static String norm(String s) { return GameInbox.clean(s, TEXT).toLowerCase(Locale.ROOT); }
    /** A chosen person: the name of the sender or of the chat. A chosen word: the whole word somewhere in the text. */
    static boolean hit(Collection<String> people, Collection<String> words, String who, String chat, String text) {
        String w = norm(who), c = norm(chat), t = norm(text); for (String p : people) { String n = norm(p); if (!n.isEmpty() && (n.equals(w) || n.equals(c))) return true; }
        for (String x : words) { String n = norm(x); if (n.isEmpty()) continue; for (int i = t.indexOf(n); i >= 0; i = t.indexOf(n, i + 1)) if (edge(t, i - 1) && edge(t, i + n.length())) return true; } return false; }
    private static boolean edge(String t, int i) { if (i < 0 || i >= t.length()) return true; int k = Character.getType(t.charAt(i)); return !Character.isLetterOrDigit(t.charAt(i)) && k != Character.NON_SPACING_MARK && k != Character.COMBINING_SPACING_MARK; }   // Hindi vowel signs belong to the word
    /** 22:00 to 7:00 */
    static boolean night(long ms, TimeZone z) { Calendar c = Calendar.getInstance(z); c.setTimeInMillis(ms); int h = c.get(Calendar.HOUR_OF_DAY); return h >= 22 || h < 7; }
    /** Remembers when a chat rang last. */
    static final class Bells { private final Map<String, Long> last = new HashMap<>();
        boolean free(String chat, long now) { last.values().removeIf(t -> now - t >= PAUSE); return !last.containsKey(chat); } void rang(String chat, long now) { last.put(chat, now); } int size() { return last.size(); } }
    /** The same message in a later notification of its chat has the same number. */
    static long number(String pkg, String who, long at, String body) { long h = 0xcbf29ce484222325L; for (String s : new String[]{pkg, who, String.valueOf(at), body}) { for (int i = 0; i < s.length(); i++) h = (h ^ s.charAt(i)) * 0x100000001b3L; h = (h ^ 0x10000) * 0x100000001b3L; } return h; }
}
