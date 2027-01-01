package org.x6711.extras;
import java.util.*;
/**
 * "Find the best setting": order of the parts, sums, the judgement and its words. Plain Java without Android, tested on the laptop (GameBestLogicTest, with 20000 invented games).
 * Rule of the whole file: a difference counts only when it is larger than what the same setting does by itself from part to part. In doubt there is no difference.
 */
final class GameBestLogic {
    /** From the most economical to the hungriest one. */
    static final String[] LEVELS = {"long", "balanced", "max"}; static final int[] STEPS = {80, 70, 60};
    static final long SETTLE = 12000, SLICE = 8000, WAIT = 30000, WATCH = 20000; static final int SLICES = 3, TRIES = 5, ROUND = 3, FIRST = 9, MOST = 15, SHARP = 5;
    /** Three rounds in which every level has the same average place, so that a phone that slowly gets warmer treats all alike, and no level follows itself. Two more rounds when the first ones were too uneven. */
    private static final int[] ORDER = {0, 1, 2, 1, 2, 0, 2, 0, 1, 0, 2, 1, 2, 1, 0};
    private static final double MORE = Math.log(1.08), MORE_SHARP = Math.log(1.12), CALM = Math.log(1.08), TIMES = 2;
    static int level(String mix, int part) { return mix.charAt(ORDER[part % MOST]) - '0'; }
    static String mix(Random r) { List<Integer> l = new ArrayList<>(Arrays.asList(0, 1, 2)); Collections.shuffle(l, r); return "" + l.get(0) + l.get(1) + l.get(2); }
    static int index(String level) { int i = Arrays.asList(LEVELS).indexOf(level); return i < 0 ? 1 : i; }

    // ---------------------------------------------------------------- counting
    static final class Slice { final TreeMap<Integer, Long> t; final long ms; final double fps; Slice(TreeMap<Integer, Long> t, long ms, double fps) { this.t = t; this.ms = ms; this.fps = fps; } }
    /**
     * What the busiest window of the game drew between two readings of Android's table, which others read too and which Android empties now and then. null = not usable:
     * a counter went down (emptied), or the picture times do not fill the time that went by (emptied unseen, loading screen, standing picture, window just made).
     */
    static Slice slice(Map<String, TreeMap<Integer, Long>> before, Map<String, TreeMap<Integer, Long>> after, long ms) {
        if (before == null || after == null || ms < 1000) return null; TreeMap<Integer, Long> best = null; long most = 0;
        for (Map.Entry<String, TreeMap<Integer, Long>> a : after.entrySet()) {
            TreeMap<Integer, Long> b = before.get(a.getKey()), d = new TreeMap<>(); long n = 0;
            if (b != null) for (Map.Entry<Integer, Long> x : b.entrySet()) if (get(a.getValue(), x.getKey()) < x.getValue()) return null;
            for (Map.Entry<Integer, Long> x : a.getValue().entrySet()) { long m = x.getValue() - (b == null ? 0 : get(b, x.getKey())); if (m > 0) { d.put(x.getKey(), m); if (x.getKey() < 1000) n += m; } }
            if (n > most) { most = n; best = d; } }
        if (best == null) return null; double sum = 0; for (Map.Entry<Integer, Long> x : best.entrySet()) sum += middle(x.getKey()) * x.getValue();
        double fps = most * 1000.0 / ms; return sum < ms * 0.85 || sum > ms * 1.15 || fps < 5 || fps > 200 ? null : new Slice(best, ms, fps); }
    private static long get(Map<Integer, Long> m, int k) { Long v = m.get(k); return v == null ? 0 : v; }
    /** Android's steps are 1 ms wide, then 2, 4 and 50. */
    private static double middle(int k) { return k == 8 ? 1000 / 120.0 : k == 11 ? 1000 / 90.0 : k == 16 ? 1000 / 60.0 : k == 33 ? 1000 / 30.0 : k == 50 ? 50 : k < 34 ? k + 0.5 : k < 50 ? k + 1 : k < 150 ? k + 2 : k < 1000 ? k + 25 : 1000; }

    static final class Part { int level, scale; double fps; long ms, /** microampere hours used, -1 = unknown */ uah; float temp = -1; boolean plugged; TreeMap<Integer, Long> t = new TreeMap<>(); }
    /** The middle one of three short pieces: a loading screen in one of them does not count. */
    static Part part(List<Slice> l) { Part p = new Part(); double[] f = new double[l.size()]; for (int i = 0; i < f.length; i++) { f[i] = l.get(i).fps; p.ms += l.get(i).ms; GameFrames.merge(p.t, l.get(i).t); } p.fps = Math.round(median(f) * 10) / 10.0; return p; }
    /** The pieces of one part do not fit together: a menu, a cutscene or a loading screen was in it. Such a part is played once more. */
    static boolean uneven(List<Slice> l) { double lo = Double.MAX_VALUE, hi = 0; for (Slice s : l) { lo = Math.min(lo, s.fps); hi = Math.max(hi, s.fps); } return hi > lo * 1.4; }
    static double median(double[] v) { double[] s = v.clone(); Arrays.sort(s); int n = s.length; return n == 0 ? -1 : n % 2 == 1 ? s[n / 2] : (s[n / 2 - 1] + s[n / 2]) / 2; }

    // ---------------------------------------------------------------- judging
    private static final class Set { final double mid; final double[] v; Set(List<Part> l) { double[] s = new double[l.size()]; for (int i = 0; i < s.length; i++) s[i] = Math.log(Math.max(1, l.get(i).fps)); Arrays.sort(s); mid = median(s); int n = s.length;
        v = n < 5 ? s : s[n - 1] - s[1] < s[n - 2] - s[0] ? Arrays.copyOfRange(s, 1, n) : Arrays.copyOf(s, n - 1); }   // from five parts on the strangest one may be a menu
        double range() { return v.length == 0 ? 0 : v[v.length - 1] - v[0]; } }
    /** a has clearly more frames than b: every part of a was above every part of b, and the distance is twice the scatter. In invented games without any difference this is wrong in less than 1 of 100, and in 8 of 100 at worst when lobby and match change every minute. */
    private static boolean clear(Set a, Set b, double range, double least) { return a.v.length >= ROUND && b.v.length >= ROUND && a.v[0] > b.v[b.v.length - 1] && a.mid - b.mid >= Math.max(least, TIMES * range); }

    static final class Verdict { /** the level to take */ int take; /** some level was clearly better than another */ boolean clear; /** no clear difference and hardly any scatter */ boolean same; final double[] fps = new double[3]; final int[] low = new int[3]; final float[] temp = {-1, -1, -1}; final boolean[][] over = new boolean[3][3]; }
    static List<Part> of(List<Part> all, int level) { List<Part> l = new ArrayList<>(); for (Part p : all) if (p.level == level) l.add(p); return l; }
    static Verdict judge(List<Part> all) {
        Verdict v = new Verdict(); Set[] s = new Set[3]; double range = 0, lo = 99, hi = 0;
        for (int i = 0; i < 3; i++) { List<Part> l = of(all, i); s[i] = new Set(l); range = Math.max(range, s[i].range()); lo = Math.min(lo, s[i].mid); hi = Math.max(hi, s[i].mid); v.fps[i] = l.isEmpty() ? -1 : Math.exp(s[i].mid); v.low[i] = low(l); for (Part p : l) v.temp[i] = Math.max(v.temp[i], p.temp); }
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) if (i != j && clear(s[i], s[j], range, MORE)) v.over[i][j] = v.clear = true;
        v.same = !v.clear && hi - lo < MORE && range < CALM; v.take = 0; while (v.take < 2 && !top(v)) v.take++; return v; }
    /** Whatever was clearly beaten by anyone must be beaten by the level we take too. Otherwise it stands in between and "best choice" would be a guess. */
    private static boolean top(Verdict v) { for (boolean[] x : v.over) for (int y = 0; y < 3; y++) if (x[y] && !v.over[v.take][y]) return false; return true; }
    /** How many parts are needed now: more rounds only as long as they can still change the answer. A hungrier level is only recommended after a fourth round: in a game with two kinds of scenes (lobby and match) three parts fall into the same kind too easily by chance. */
    static int goal(List<Part> all) { int n = all.size(); if (n < FIRST) return FIRST; if (n % ROUND != 0) return Math.min(MOST, n + ROUND - n % ROUND); Verdict v = judge(all); return n >= MOST || v.clear && (v.take == 0 || n > FIRST) || v.same ? n : n + ROUND; }
    /** Frames per second in the slowest one of a hundred pictures, all parts together; -1 = too few pictures. */
    static int low(List<Part> l) { TreeMap<Integer, Long> t = new TreeMap<>(); for (Part p : l) GameFrames.merge(t, p.t); int[] s = GameFrames.stats(t); return s == null ? -1 : s[1]; }

    /** 1 = the less sharp picture had clearly more frames, -1 = clearly fewer, 0 = no clear difference. The rounds were played one after the other, so more distance is asked for. */
    static int sharper(List<Part> base, List<Part> less) { Set a = new Set(less), b = new Set(base); double r = Math.max(a.range(), b.range()); return clear(a, b, r, MORE_SHARP) ? 1 : clear(b, a, r, MORE_SHARP) ? -1 : 0; }
    /** The game itself stops at a round number: nearly every picture takes exactly that long. 0 = no. */
    static int capped(List<Part> l) {
        TreeMap<Integer, Long> t = new TreeMap<>(); double[] f = new double[l.size()]; for (int i = 0; i < f.length; i++) { f[i] = l.get(i).fps; GameFrames.merge(t, l.get(i).t); } double m = median(f);
        for (int c : new int[]{30, 40, 45, 60, 90, 120}) { if (Math.abs(m - c) > c * 0.03) continue; long in = 0, all = 0; for (Map.Entry<Integer, Long> x : t.entrySet()) if (x.getKey() < 1000) { all += x.getValue(); if (Math.abs(middle(x.getKey()) - 1000.0 / c) <= 3 || c == 40 || c == 45) in += x.getValue(); } if (in >= all * 0.9) return c; } return 0; }
    /** The next step to offer, 0 = none: only when the levels make no clear difference, the frames stay clearly below the limit and the game does not stop there by itself. tried holds the steps that were measured. */
    static int offer(List<Part> power, int limit, int scale, Collection<Integer> tried) {
        if (power.size() < FIRST) return 0; Verdict v = judge(power); if (v.clear || v.fps[v.take] >= limit * 0.9 || capped(power) > 0) return 0; for (int s : STEPS) if (s < scale && !tried.contains(s)) { boolean below = true; for (int t : tried) if (t < s) below = false; if (below) return s; } return 0; }

    // ---------------------------------------------------------------- words
    static String name(int level) { return GameUiLogic.level(LEVELS[level]); }
    static String fps(double f) { return f < 0 ? "–" : String.valueOf(Math.round(f)); }
    static String line(double fps, int low, float temp) { return fps(fps) + " frames a second" + (low >= 0 ? ", slowest moments " + low : "") + (temp >= 0 ? ", up to " + Math.round(temp) + "°" : ""); }
    static String title(Verdict v) { return v.clear ? name(v.take) + " is the best choice" : "No clear difference"; }
    static String why(Verdict v) {
        String n = name(v.take); double top = Math.max(v.fps[0], Math.max(v.fps[1], v.fps[2])); StringBuilder b = new StringBuilder();
        if (v.clear) { List<String> less = new ArrayList<>(), not = new ArrayList<>(); String near = ""; for (int i = 0; i < 3; i++) if (i != v.take) if (v.over[v.take][i]) less.add(name(i)); else if (i < v.take) near = name(i) + " came close: the difference to it was not clear. "; else not.add(name(i)); if (!less.isEmpty()) b.append("Clearly more frames than with ").append(String.join(" and ", less)).append(". "); if (!not.isEmpty()) b.append(String.join(" and ", not)).append(not.size() == 1 ? " was" : " were").append(" not clearly better. "); b.append(near); }
        else { b.append(v.same ? "All three levels gave about the same number of frames. " : "What you played was too uneven to see a difference between the levels. ").append(n).append(" asks the least of the phone, so it is the sensible choice. "); if (!v.same && v.fps[v.take] < top * 0.92) b.append("It had fewer frames here (").append(fps(v.fps[v.take])).append(" against ").append(fps(top)).append("), but that can be chance. "); }
        int l = Math.max(v.low[0], Math.max(v.low[1], v.low[2])); if (v.low[v.take] >= 0 && v.low[v.take] < l * 0.8) b.append("Its slowest moments were lower than the best of the others (").append(v.low[v.take]).append(" against ").append(l).append("). "); return b.toString().trim(); }
    /** Percent of a full battery in an hour for each level, only as a hint: null when the charger was connected or the counter says too little. */
    static String battery(List<Part> all, int full) {
        List<String> l = new ArrayList<>(); if (full <= 0) return null; for (int i = 0; i < 3; i++) { long u = 0, ms = 0; for (Part p : of(all, i)) { if (p.plugged) return null; if (p.uah >= 0) { u += p.uah; ms += p.ms; } } if (ms <= 0 || u < 5000) return null; double h = u * 100.0 / full * 3600000 / ms; if (h > 100) return null; l.add(name(i) + " " + Math.round(h) + "%"); }
        return "Battery, only a rough hint: " + String.join(", ", l) + " an hour."; }
    static String sharpTitle(int r, int step) { return r > 0 ? "Smoother at " + step + "% sharpness" : r < 0 ? "No fair comparison at " + step + "%" : "No clear difference at " + step + "%"; }
    static String sharpWhy(int r, double less, double base, int from) { String n = fps(less) + " frames a second instead of " + fps(base) + " at " + (from == 100 ? "full sharpness" : from + "%") + "."; return r > 0 ? n : r < 0 ? n + " A less sharp picture does not cost frames, so the place in the game was probably another one. This says nothing about the sharpness." : n + " That is not clearly better, so the sharper picture is the sensible choice."; }
    /** Minutes of play that are still needed. */
    static int minutes(int parts, boolean sharp) { return Math.max(1, (int) Math.ceil(Math.max(0, parts) * ((sharp ? 0 : SETTLE) + SLICES * SLICE) / 60000.0)); }

    // ---------------------------------------------------------------- what is kept on the phone for one game
    static final class State {
        /** counting goes on as soon as the game is in front */ boolean run; /** order of the levels */ String mix = "012"; /** other choices of this game and its version: when they change the old numbers no longer fit */ String setup = "";
        /** sharpness of the power part */ int base = 100; final List<Part> power = new ArrayList<>(), sharp = new ArrayList<>();
        /** a smaller sharpness is set for the next start, 0 = none */ int trial; /** it has to be taken back */ boolean back; /** power level during the sharpness part */ int hold;
        /** one sentence for the page */ String note = ""; /** the owner has decided */ boolean chosen;
        boolean done() { return !run && power.size() >= FIRST && goal(power) <= power.size(); }
        boolean empty() { return !run && trial == 0 && !back && power.isEmpty() && sharp.isEmpty() && note.isEmpty(); }
        List<Part> at(int step) { List<Part> l = new ArrayList<>(); for (Part p : sharp) if (p.scale == step) l.add(p); return l; }
        List<Integer> tried() { List<Integer> r = new ArrayList<>(); for (Part p : sharp) if (!r.contains(p.scale) && at(p.scale).size() >= SHARP) r.add(p.scale); return r; }
        int goalNow() { return trial > 0 ? SHARP : goal(power); } int doneNow() { return trial > 0 ? at(trial).size() : power.size(); }
        String save() {
            StringBuilder b = new StringBuilder("v=1\n"); b.append("run=").append(run).append("\nmix=").append(mix).append("\nsetup=").append(setup.replace('\n', ' ')).append("\nbase=").append(base).append("\ntrial=").append(trial).append("\nback=").append(back).append("\nhold=").append(hold).append("\nchosen=").append(chosen).append("\nnote=").append(note.replace('\n', ' ')).append('\n');
            for (Part p : power) b.append("p=").append(text(p)).append('\n'); for (Part p : sharp) b.append("s=").append(text(p)).append('\n'); return b.toString().trim(); }
        private static String text(Part p) { StringBuilder b = new StringBuilder(); b.append(p.level).append(' ').append(p.scale).append(' ').append(Math.round(p.fps * 10)).append(' ').append(p.ms).append(' ').append(p.uah).append(' ').append(Math.round(p.temp * 10)).append(' ').append(p.plugged); for (Map.Entry<Integer, Long> x : p.t.entrySet()) b.append(' ').append(x.getKey()).append(':').append(x.getValue()); return b.toString(); }
        private static Part part(String s) { String[] a = s.split(" "); Part p = new Part(); p.level = num(a[0], 0, 2); p.scale = num(a[1], 50, 100); p.fps = num(a[2], 1, 3000) / 10.0; p.ms = num(a[3], 1, 600000); p.uah = Long.parseLong(a[4]); p.temp = num(a[5], -10, 2000) / 10f; p.plugged = a[6].equals("true"); for (int i = 7; i < a.length; i++) { int c = a[i].indexOf(':'); p.t.put(num(a[i].substring(0, c), 0, 1000), Math.max(0, Long.parseLong(a[i].substring(c + 1)))); } return p; }
        private static int num(String s, int lo, int hi) { int v = Integer.parseInt(s); if (v < lo || v > hi) throw new IllegalArgumentException(s); return v; }
        /** A damaged note gives an empty test that still takes a sharpness back. */
        static State load(String s) {
            State r = new State(); if (s == null || s.isEmpty()) return r;
            try { for (String l : s.split("\n")) { if (l.trim().isEmpty()) continue; /* Android adds spaces after a last line break when it writes the file */ int i = l.indexOf('='); if (i < 0) throw new IllegalArgumentException(l); String k = l.substring(0, i), v = l.substring(i + 1);
                switch (k) { case "v": num(v, 1, 1); break; case "run": r.run = v.equals("true"); break; case "mix": if (!v.matches("012|021|102|120|201|210")) throw new IllegalArgumentException(v); r.mix = v; break; case "setup": r.setup = v; break; case "base": r.base = num(v, 50, 100); break; case "trial": r.trial = num(v, 0, 100); break;
                    case "back": r.back = v.equals("true"); break; case "hold": r.hold = num(v, 0, 2); break; case "chosen": r.chosen = v.equals("true"); break; case "note": r.note = v; break; case "p": r.power.add(part(v)); break; case "s": r.sharp.add(part(v)); break; } } return r;
            } catch (RuntimeException e) { r = new State(); r.back = true; return r; } }
    }
}
