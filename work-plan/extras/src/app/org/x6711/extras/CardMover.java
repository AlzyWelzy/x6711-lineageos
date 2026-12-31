package org.x6711.extras;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
/** Old photos, videos and recordings: finds them, removes the phone's copy only after the helper has proven the card's copy, and brings them back. Plain Java. */
final class CardMover {
    static final class Line { String sha, rel, target; long size, time; }
    static final Set<String> TOPS = new HashSet<>(Arrays.asList("DCIM", "Movies", "Pictures", "Recordings", "Music", "Download", "Documents"));
    /** Same rule as in the helper. The list on the card could have been changed by anyone, so it is checked again here. */
    static boolean okRel(String r) { String[] p = r.split("/", -1); if (p.length < 2 || !TOPS.contains(p[0])) return false; for (String s : p) if (s.isEmpty() || s.startsWith(".")) return false; for (int i = 0; i < r.length(); i++) if (r.charAt(i) < 32 || r.charAt(i) == 127) return false; return true; }
    static Line line(String sha, String size, String time, String rel, String target) { try { Line l = new Line(); l.sha = sha; l.size = Long.parseLong(size); l.time = Long.parseLong(time); l.rel = rel; l.target = target; return sha.matches("[0-9a-f]{64}") && okRel(rel) && target.startsWith("Moved from phone/") && okRel(target.substring(17)) ? l : null; } catch (NumberFormatException e) { return null; } }
    static Line result(String s) { String[] p = s.split("\t", -1); return p.length == 6 && p[0].equals("ok") ? line(p[3], p[1], p[2], p[4], p[5]) : null; }

    /** Photos and videos last changed before the given time, biggest first. */
    static List<File> find(File phone, long before) {
        List<File> l = new ArrayList<>(); for (String t : new String[]{"DCIM", "Movies", "Pictures"}) walk(new File(phone, t), before, l); l.sort((a, b) -> Long.compare(b.length(), a.length())); return l;
    }
    private static void walk(File d, long before, List<File> l) { File[] a = d.listFiles(); if (a == null || new File(d, ".nomedia").exists()) return; for (File f : a) { if (f.getName().startsWith(".")) continue; if (f.isDirectory()) walk(f, before, l); else if (f.lastModified() < before && f.length() > 0 && f.getName().toLowerCase(Locale.ROOT).matches(".*\\.(jpe?g|png|heic|webp|gif|dng|mp4|mkv|mov|3gp|webm|m4v|avi)")) l.add(f); } }
    static String rel(File phone, File f) { return f.getPath().substring(phone.getPath().length() + 1); }

    /** The only place that deletes a phone file. Any doubt = keep it. */
    static boolean removeFromPhone(File phone, File card, Line l) {
        File p = new File(phone, l.rel), c = new File(card, l.target);
        return p.isFile() && p.length() == l.size && p.lastModified() / 1000 == l.time && c.isFile() && c.length() == l.size && !c.equals(p) && p.delete();
    }
    /** Everything the card remembers that is still there, newest entry per file, and that is missing on the phone. */
    static List<Line> movable(File phone, File card) {
        Map<String, Line> m = new LinkedHashMap<>(); try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(new File(card, "Moved from phone/moved.tsv")), StandardCharsets.UTF_8))) { String s; while ((s = r.readLine()) != null) { String[] p = s.split("\t", -1); Line l = p.length == 5 ? line(p[0], p[1], p[2], p[3], p[4]) : null; if (l != null) { m.remove(l.target); m.put(l.target, l); } } } catch (IOException e) { /* no list */ }
        List<Line> o = new ArrayList<>(); for (Line l : m.values()) if (new File(card, l.target).length() == l.size && !new File(phone, l.rel).exists()) o.add(l); return o;
    }
    /** Copies one file back and proves it. The card keeps its copy. */
    static File bringBack(File phone, File card, Line l) throws IOException, GeneralSecurityException {
        File p = new File(phone, l.rel), d = p.getParentFile(); if (!d.isDirectory() && !d.mkdirs()) throw new IOException("cannot write"); if (d.getUsableSpace() < l.size + CardShare.KEEPFREE) throw new IOException("not enough space on the phone");
        File t = File.createTempFile(".back", ".part", d); boolean ok = false;
        try { MessageDigest md = MessageDigest.getInstance("SHA-256"); try (InputStream i = new FileInputStream(new File(card, l.target)); FileOutputStream o = new FileOutputStream(t)) { byte[] b = new byte[1 << 20]; int n; while ((n = i.read(b)) > 0) { md.update(b, 0, n); o.write(b, 0, n); } o.getFD().sync(); }
            if (!CardBox.hex(md.digest()).equals(l.sha)) throw new IOException("the file on the card has changed"); t.setLastModified(l.time * 1000); File g = CardShare.free(p); ok = t.renameTo(g); if (!ok) throw new IOException("cannot write"); return g; } finally { if (!ok) t.delete(); }
    }
}
