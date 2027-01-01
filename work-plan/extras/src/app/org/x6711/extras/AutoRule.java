package org.x6711.extras;
import java.util.*;
import org.json.*;
/** One routine: one trigger and what it changes. Only known words with known values are ever accepted, whatever is stored. */
final class AutoRule {
    static final int MOST = 20, ALL_DAYS = 127;
    static final String TIME = "time", WIFI = "wifi", BT = "bt", POWER = "power", LOW = "low", APP = "app";
    static final List<String> WHEN = Arrays.asList(TIME, WIFI, BT, POWER, LOW, APP);
    /** What a routine can change, in the order in which it is done, and the values it may have. "open" is done once and has any app as its value. */
    static final Map<String, List<String>> CAN = new LinkedHashMap<>();
    static { put("mode", "silent", "vibrate", "ring"); put("ring", "20", "40", "60", "80", "100"); put("music", "0", "20", "40", "60", "80", "100"); put("alarm", "40", "70", "100"); put("zen", "stars", "contacts"); put("bright", "auto", "25", "50", "75", "100"); put("rate", "60", "90", "120");
        put("wifi", "on", "off"); put("bt", "on", "off"); put("data", "on", "off"); put("saver", "on", "off"); put("open"); }
    private static void put(String k, String... v) { CAN.put(k, Arrays.asList(v)); }

    String id = "", when = TIME, what = "", name = ""; boolean on = true; int from = 22 * 60, to = 7 * 60, days = ALL_DAYS;   // what: name of the Wi-Fi, address of the Bluetooth device, percent or app; name: what the page shows for it; days: Monday = 1, Sunday = 64, the day on which it starts
    final Map<String, String> then = new LinkedHashMap<>();

    boolean wholeDay() { return from == to; }
    static boolean allowed(String k, String v) { List<String> l = CAN.get(k); return l != null && v != null && (k.equals("open") ? v.matches("[A-Za-z0-9_.]{3,150}") : l.contains(v)); }
    /** null = fine, otherwise one sentence for the owner. */
    String problem() {
        if (!WHEN.contains(when)) return "Choose when it starts";
        if (when.equals(TIME)) { if ((days & ALL_DAYS) == 0) return "Choose at least one day"; if (from < 0 || from > 1439 || to < 0 || to > 1439) return "Choose the times again"; if (wholeDay() && (days & ALL_DAYS) == ALL_DAYS) return "This routine would never end. Choose two different times, or leave out a day."; }
        else if (when.equals(LOW)) { if (!Arrays.asList("10", "15", "20", "30", "40", "50").contains(what)) return "Choose a battery level"; }
        else if (!when.equals(POWER) && what.isEmpty()) return when.equals(WIFI) ? "Choose a Wi-Fi network" : when.equals(BT) ? "Choose a Bluetooth device" : "Choose an app";
        for (Map.Entry<String, String> e : then.entrySet()) if (!allowed(e.getKey(), e.getValue())) return "Choose again what it should do";
        if (then.isEmpty()) return "Choose what it should do";
        // these would end themselves and start again, for ever
        if (when.equals(WIFI) && "off".equals(then.get("wifi"))) return "It starts with Wi-Fi, so it cannot switch Wi-Fi off";
        if (when.equals(BT) && "off".equals(then.get("bt"))) return "It starts with a Bluetooth device, so it cannot switch Bluetooth off";
        if (when.equals(APP) && then.containsKey("open")) return "It starts with an app, so it cannot open another one";
        return null;
    }

    // ---------------------------------------------------------------- time
    private static long at(long now, int plus, int minute, TimeZone z) { Calendar c = Calendar.getInstance(z); c.setTimeInMillis(now); c.set(Calendar.HOUR_OF_DAY, 12); c.add(Calendar.DAY_OF_YEAR, plus); c.set(Calendar.HOUR_OF_DAY, minute / 60); c.set(Calendar.MINUTE, minute % 60); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0); return c.getTimeInMillis(); }
    private boolean starts(long now, int plus, TimeZone z) { Calendar c = Calendar.getInstance(z); c.setTimeInMillis(now); c.set(Calendar.HOUR_OF_DAY, 12); c.add(Calendar.DAY_OF_YEAR, plus); return (days >> (c.get(Calendar.DAY_OF_WEEK) + 5) % 7 & 1) == 1; }
    private long end(long now, int plus, TimeZone z) { return at(now, to <= from ? plus + 1 : plus, to, z); }
    boolean inTime(long now, TimeZone z) { for (int d = -1; d <= 0; d++) if (starts(now, d, z) && now >= at(now, d, from, z) && now < end(now, d, z)) return true; return false; }
    /** The next moment at which it starts or ends. */
    long next(long now, TimeZone z) { long r = Long.MAX_VALUE; for (int d = -1; d <= 8; d++) if (starts(now, d, z)) for (long t : new long[]{at(now, d, from, z), end(now, d, z)}) if (t > now && t < r) r = t; return r; }

    // ---------------------------------------------------------------- stored as text
    JSONObject json() throws JSONException { return new JSONObject().put("id", id).put("on", on).put("when", when).put("what", what).put("name", name).put("from", from).put("to", to).put("days", days).put("then", new JSONObject(then)); }
    AutoRule copy() { try { return read(json()); } catch (JSONException e) { throw new IllegalStateException(e); } }
    static AutoRule copy(JSONObject o) throws JSONException { return read(o); }
    private static AutoRule read(JSONObject o) throws JSONException {
        AutoRule r = new AutoRule(); r.id = o.getString("id"); r.on = o.optBoolean("on"); r.when = o.getString("when"); r.what = o.optString("what"); r.name = o.optString("name"); r.from = o.optInt("from"); r.to = o.optInt("to"); r.days = o.optInt("days"); JSONObject t = o.getJSONObject("then");
        for (String k : CAN.keySet()) if (t.has(k)) r.then.put(k, t.getString(k)); return r; }
    static String write(List<AutoRule> l) { JSONArray a = new JSONArray(); try { for (AutoRule r : l) a.put(r.json()); } catch (JSONException e) { throw new IllegalStateException(e); } return a.toString(); }
    /** A damaged or impossible routine is left out, the others stay. */
    static List<AutoRule> read(String s) {
        List<AutoRule> l = new ArrayList<>(); JSONArray a; try { a = new JSONArray(s); } catch (JSONException e) { return l; } Set<String> ids = new HashSet<>();
        for (int i = 0; i < a.length() && l.size() < MOST; i++) try { AutoRule r = read(a.getJSONObject(i)); if (r.problem() == null && ids.add(r.id)) l.add(r); } catch (JSONException e) { /* this one is lost */ } return l; }
    /** One owner per value: the upper routine in the list wins. */
    static Map<String, String> merge(List<AutoRule> running) {
        Map<String, String> m = new HashMap<>(), r = new LinkedHashMap<>(); for (AutoRule x : running) for (Map.Entry<String, String> e : x.then.entrySet()) if (!e.getKey().equals("open")) m.putIfAbsent(e.getKey(), e.getValue());
        for (String k : CAN.keySet()) if (m.containsKey(k)) r.put(k, m.get(k)); return r; }

    // ---------------------------------------------------------------- words for the page
    private static final String[] DAY = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
    static String days(int d) {
        d &= ALL_DAYS; if (d == ALL_DAYS) return "Every day"; if (d == 31) return "Mon to Fri"; if (d == 96) return "Sat and Sun"; StringBuilder b = new StringBuilder(); for (int i = 0; i < 7; i++) if ((d >> i & 1) == 1) b.append(b.length() == 0 ? "" : ", ").append(DAY[i]); return b.length() == 0 ? "No day" : b.toString(); }
    static String clock(int m) { return String.format(Locale.ROOT, "%02d:%02d", m / 60, m % 60); }
    String title() {
        switch (when) { case TIME: return days(days) + (wholeDay() ? ", all day" : ", " + clock(from) + " to " + clock(to)); case WIFI: return "At the Wi-Fi " + what; case BT: return "With " + name; case POWER: return "On the charger"; case LOW: return "Battery below " + what + "%"; default: return "While " + name + " is open"; } }
    static String label(String k) {
        switch (k) { case "mode": return "Sound of calls and messages"; case "ring": return "Ringtone volume"; case "music": return "Music and video volume"; case "alarm": return "Alarm volume"; case "zen": return "Do Not Disturb"; case "bright": return "Brightness"; case "rate": return "Screen speed"; case "wifi": return "Wi-Fi"; case "bt": return "Bluetooth"; case "data": return "Mobile data"; case "saver": return "Battery Saver"; default: return "Open an app"; } }
    static String value(String k, String v) {
        switch (k) { case "mode": return v.equals("silent") ? "Silent" : v.equals("vibrate") ? "Vibrate" : "Ring"; case "zen": return v.equals("stars") ? "On, calls only from favourites" : "On, calls only from contacts"; case "bright": return v.equals("auto") ? "Automatic" : v + "%"; case "rate": return v.equals("120") ? "Always 120 Hz" : "At most " + v + " Hz"; case "wifi": case "bt": case "data": case "saver": return v.equals("on") ? "On" : "Off"; case "open": return v; default: return v + "%"; } }
    private static String part(String k, String v) {
        switch (k) { case "mode": return v.equals("silent") ? "silent" : v.equals("vibrate") ? "vibrate" : "sound on"; case "zen": return "Do Not Disturb"; case "ring": return "ringtone " + v + "%"; case "music": return "media " + v + "%"; case "alarm": return "alarm " + v + "%"; case "bright": return "brightness " + (v.equals("auto") ? "automatic" : v + "%"); case "rate": return v + " Hz"; case "open": return "opens an app"; default: return label(k) + " " + v; } }
    String deeds() { StringBuilder b = new StringBuilder(); for (Map.Entry<String, String> e : then.entrySet()) b.append(b.length() == 0 ? "" : ", ").append(part(e.getKey(), e.getValue())); if (b.length() > 0) b.setCharAt(0, Character.toUpperCase(b.charAt(0))); return b.toString(); }
}
