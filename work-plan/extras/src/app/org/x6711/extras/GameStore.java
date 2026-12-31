package org.x6711.extras;
import android.content.*;
import android.util.Log;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
/** Choices, the list of changed settings (GameUndo) and the records. Everything stays on the phone. */
final class GameStore implements GameUndo.Disk {
    private static final int KEEP = 200; final SharedPreferences p; private final File f; private List<GameEngineApi.Session> all;
    GameStore(Context c) { p = c.getSharedPreferences("game", Context.MODE_PRIVATE); f = new File(c.getFilesDir(), "games.json"); }
    @Override public String load() { return p.getString("undo", ""); }
    @Override public void save(String s) { if (!p.edit().putString("undo", s).commit()) throw new IllegalStateException("not saved"); }

    static String key(String pkg, String k) { return "o_" + (pkg == null ? "" : pkg) + "/" + k; }
    String own(String pkg, String k) { String v; try { v = p.getString(key(pkg, k), null); } catch (ClassCastException e) { return null; } return v != null && GamePlan.valid(k, v) ? v : null; }
    void put(String pkg, String k, String v) { p.edit().putString(key(pkg, k), v).commit(); }
    Set<String> set(String k) { return new HashSet<>(p.getStringSet(k, Collections.<String>emptySet())); }
    void set(String k, Set<String> v) { p.edit().putStringSet(k, v).commit(); }

    /** Battery use per hour (percent of a full battery) from earlier sessions of this game at this level. */
    double drain(String pkg, String level) { return p.getFloat("drain_" + pkg + "/" + level, 0); }
    void drain(String pkg, String level, double perHour) { p.edit().putFloat("drain_" + pkg + "/" + level, (float) perHour).apply(); }

    synchronized List<GameEngineApi.Session> sessions() {
        if (all != null) return all; all = new ArrayList<>(); if (!f.exists()) return all;
        try (FileInputStream i = new FileInputStream(f)) {
            byte[] b = new byte[(int) Math.min(f.length(), 1 << 20)]; int n = 0, k; while (n < b.length && (k = i.read(b, n, b.length - n)) > 0) n += k;
            JSONArray a = new JSONArray(new String(b, 0, n, StandardCharsets.UTF_8));
            for (int j = 0; j < a.length(); j++) { JSONObject o = a.getJSONObject(j); GameEngineApi.Session s = new GameEngineApi.Session();
                s.pkg = o.getString("pkg"); s.level = o.optString("level"); s.start = o.getLong("start"); s.playedMs = o.getLong("ms"); s.avgFps = o.optInt("fps", -1); s.lowFps = o.optInt("low", -1); s.avgPing = o.optInt("ping", -1);
                s.batteryUsed = o.optInt("batt", -1); s.chargedMs = o.optInt("chg", 0); s.drops = o.optInt("drops", 0); s.startTemp = (float) o.optDouble("t0", -1); s.maxTemp = (float) o.optDouble("t1", -1); s.plugged = o.optBoolean("plug"); all.add(s); }
        } catch (IOException | JSONException e) { Log.w(Features.TAG, "game records unreadable, starting new ones", e); }
        return all;
    }
    synchronized void add(GameEngineApi.Session s) { sessions().add(0, s); while (all.size() > KEEP) all.remove(all.size() - 1); write(); }
    synchronized void clear() { all = new ArrayList<>(); write(); }
    private void write() {
        JSONArray a = new JSONArray(); File t = new File(f.getPath() + ".tmp");
        try {
            for (GameEngineApi.Session s : all) a.put(new JSONObject().put("pkg", s.pkg).put("level", s.level).put("start", s.start).put("ms", s.playedMs).put("fps", s.avgFps).put("low", s.lowFps).put("ping", s.avgPing).put("batt", s.batteryUsed).put("chg", s.chargedMs).put("drops", s.drops).put("t0", s.startTemp).put("t1", s.maxTemp).put("plug", s.plugged));
            try (FileOutputStream o = new FileOutputStream(t)) { o.write(a.toString().getBytes(StandardCharsets.UTF_8)); o.getFD().sync(); }
            if (!t.renameTo(f)) throw new IOException("rename");
        } catch (IOException | JSONException e) { Log.e(Features.TAG, "game records", e); }
    }
}
