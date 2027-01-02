package org.x6711.extras;
import java.util.*;
import org.json.*;
/** Reads the list of versions (updates.json of the project). Everything in it is only shown as text, never run or opened. */
final class UpdateLogic {
    static final int MAX = 32768, BUILDS = 12, CHANGES = 20, TEXT = 240; static final long MAXFILE = 2000000000L;
    static final class Build { int n; String patch = ""; final Map<Integer, Long> files = new HashMap<>();   // installed version -> size of the update file for it
        final List<String> changes = new ArrayList<>(); }
    /** Newest first. Throws when this is not our list, so that a login page of a Wi-Fi network never looks like "up to date". */
    static List<Build> parse(String s) throws JSONException {
        if (s == null || s.length() > MAX) throw new JSONException("size"); JSONObject o = new JSONObject(s); if (o.getInt("format") != 1) throw new JSONException("format");
        JSONArray a = o.getJSONArray("builds"); TreeMap<Integer, Build> m = new TreeMap<>(Collections.reverseOrder());
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.getJSONObject(i); Build b = new Build(); b.n = x.getInt("build"); if (b.n < 1) throw new JSONException("build"); String p = x.optString("patch"); if (p.matches("20\\d\\d-[01]\\d-[0-3]\\d")) b.patch = p;
            JSONArray c = x.optJSONArray("changes"); for (int k = 0; c != null && k < c.length() && k < CHANGES; k++) { String t = clean(c.optString(k)); if (!t.isEmpty()) b.changes.add(t); }
            JSONArray f = x.optJSONArray("files"); for (int k = 0; f != null && k < f.length() && k < BUILDS; k++) { JSONObject y = f.optJSONObject(k); if (y == null) continue; int from = y.optInt("from"); long size = y.optLong("bytes"); if (from > 0 && from < b.n && size > 0 && size <= MAXFILE) b.files.put(from, size); }
            m.put(b.n, b);
        }
        if (m.isEmpty()) throw new JSONException("empty"); return new ArrayList<>(m.values());
    }
    static List<Build> newer(List<Build> l, int mine) { List<Build> r = new ArrayList<>(); for (Build b : l) if (b.n > mine && r.size() < BUILDS) r.add(b); return r; }
    /** The newest version that can be installed on the installed one without a computer, or null. */
    static Build step(List<Build> l, int mine) { for (Build b : l) if (b.n > mine && b.files.containsKey(mine)) return b; return null; }
    static String clean(String s) { s = s.replaceAll("[\\p{Cntrl}\\p{Cf}]+", " ").trim(); return s.length() > TEXT ? s.substring(0, TEXT).trim() + "…" : s; }
}
