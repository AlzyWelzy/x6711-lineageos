package org.x6711.extras;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
/**
 * Finds cards that claim more space than they have, without touching any file.
 * 1. Only reading: on a "wrap around" fake the same data shows up again higher on the card.
 * 2. Up to 513 small test blocks are written into FREE clusters spread over the whole card, read back after the caches are emptied, and the old content of
 *    those clusters is put back. The old content is first saved on the phone, so an interrupted test can be undone later. The card must not be mounted.
 */
final class CardProbe {
    interface Dev { long size() throws IOException; void read(long p, byte[] b) throws IOException; void write(long p, byte[] b) throws IOException; void flush() throws IOException; }
    static final class Result { String verdict = "ok", why = ""; int tested, bad; long size, firstBad = -1; boolean restored = true;
        @Override public String toString() { return "result=" + verdict + " size=" + size + " tested=" + tested + " bad=" + bad + " firstbad=" + firstBad + " restored=" + (restored ? 1 : 0) + (why.isEmpty() ? "" : " why=" + why); } }
    static final int MAXN = 512, MAXB = 128 << 10; static final byte[] UM = "X67UNDO1".getBytes(StandardCharsets.US_ASCII);

    /** Cluster map of an exFAT or FAT32 file system. */
    static final class Map { long heap, end; int cl, count; BitSet used = new BitSet(); int serial; }
    static ByteBuffer le(byte[] b) { return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN); }
    static Map map(Dev d) throws IOException {
        byte[] s = new byte[512]; d.read(0, s); ByteBuffer b = le(s); Map m = new Map(); if ((s[510] & 255) != 0x55 || (s[511] & 255) != 0xAA) throw new IOException("unknown file system");
        if (new String(s, 3, 8, StandardCharsets.US_ASCII).equals("EXFAT   ")) {
            int ss = s[108], sc = s[109]; if (ss < 9 || ss > 12 || sc < 0 || ss + sc > 25) throw new IOException("damaged file system");
            long fat = (b.getInt(80) & 0xffffffffL) << ss; m.heap = (b.getInt(88) & 0xffffffffL) << ss; m.count = b.getInt(92); m.cl = 1 << (ss + sc); m.serial = b.getInt(100); bounds(m, d, fat);
            int bc = 0; long bl = 0; byte[] c = new byte[m.cl]; int k = b.getInt(96);
            find: for (int n = 0; n < 4096 && k >= 2 && k < m.count + 2; n++) { d.read(m.heap + (k - 2L) * m.cl, c); ByteBuffer e = le(c);
                for (int o = 0; o < m.cl; o += 32) { if (c[o] == 0) break find; if ((c[o] & 255) == 0x81 && (c[o + 1] & 1) == 0) { bc = e.getInt(o + 20); bl = e.getLong(o + 24); break find; } } k = next(d, fat, k); }
            if (bc < 2 || bl < (m.count + 7L) / 8 || bl > (m.count + 7L) / 8 + m.cl) throw new IOException("damaged file system");
            byte[] all = new byte[(m.count + 7) / 8]; k = bc;
            for (int o = 0; o < all.length; o += m.cl) { if (k < 2 || k >= m.count + 2) throw new IOException("damaged file system"); d.read(m.heap + (k - 2L) * m.cl, c); System.arraycopy(c, 0, all, o, Math.min(m.cl, all.length - o)); k = next(d, fat, k); }
            m.used = BitSet.valueOf(all);
        } else if (new String(s, 82, 8, StandardCharsets.US_ASCII).equals("FAT32   ")) {
            int bs = b.getShort(11) & 0xffff, spc = s[13] & 255; if (bs < 512 || Integer.bitCount(bs) != 1 || spc == 0) throw new IOException("damaged file system");
            long fat = (long) (b.getShort(14) & 0xffff) * bs, fl = (b.getInt(36) & 0xffffffffL) * bs; m.heap = fat + (s[16] & 255) * fl; m.cl = bs * spc; m.serial = b.getInt(67);
            m.count = (int) Math.min(((b.getInt(32) & 0xffffffffL) * bs - m.heap) / m.cl, fl / 4 - 2); bounds(m, d, fat);
            byte[] f = new byte[1 << 16]; int i = 0;
            for (long p = 0; i < m.count + 2; p += f.length) { d.read(fat + p, f); ByteBuffer e = le(f); for (int o = 0; o < f.length && i < m.count + 2; o += 4, i++) if (i >= 2 && (e.getInt(o) & 0x0fffffff) != 0) m.used.set(i - 2); }
        } else throw new IOException("unknown file system");
        return m;
    }
    static void bounds(Map m, Dev d, long fat) throws IOException { m.end = m.heap + (long) m.count * m.cl; if (m.count < 16 || fat <= 0 || m.heap <= fat || m.end > d.size()) throw new IOException("damaged file system"); }
    static int next(Dev d, long fat, int k) throws IOException { byte[] s = new byte[512]; d.read(fat + k * 4L / 512 * 512, s); return le(s).getInt((int) (k * 4L % 512)); }

    /** Free clusters spread evenly from the start to the very end of the card. */
    static long[] places(Map m) {
        TreeSet<Integer> t = new TreeSet<>(); int n = Math.min(MAXN, m.count / 4);
        for (int i = 0; i < n; i++) { long lo = (long) m.count * i / n; int c = m.used.nextClearBit((int) lo); if (c < m.count) t.add(c); }
        int l = m.used.previousClearBit(m.count - 1); if (l >= 0) t.add(l);
        long[] p = new long[t.size()]; int i = 0; for (int c : t) p[i++] = m.heap + (long) c * m.cl; return p;
    }
    static byte[] pattern(long seed, int i, long pos, int len) { byte[] b = new byte[len]; new Random(seed * 31 + i).nextBytes(b); le(b).putLong(0, seed).putInt(8, i).putLong(12, pos); return b; }
    static boolean busy(byte[] b) { boolean[] s = new boolean[256]; int n = 0; for (byte x : b) if (!s[x & 255]) { s[x & 255] = true; n++; } return n > 48; }

    /** Step 1. Compares real data low on the card with the same place one possible true size higher. */
    static long wrapped(Dev d, Map m, Random r) throws IOException {
        byte[] a = new byte[4096], b = new byte[4096]; int used = m.used.cardinality(); if (used == 0) return -1;
        for (long s = 256L << 20; s < m.end; s <<= 1) {
            int same = 0, seen = 0;
            for (int t = 0; t < 400 && seen < 6; t++) {
                int c = m.used.nextSetBit(r.nextInt((int) Math.min(m.count, Math.max(1, (s - m.heap) / m.cl)))); if (c < 0 || c >= m.count) continue;
                long p = m.heap + (long) c * m.cl; if (p + s + 4096 > m.end || p >= s) continue; d.read(p, a); if (!busy(a)) continue; seen++; d.read(p + s, b); if (!Arrays.equals(a, b)) break; same++;
            }
            if (same >= 4 && same == seen) return s;
        }
        return -1;
    }
    static Result run(Dev d, File undo, Random r) throws IOException, GeneralSecurityException {
        Result q = new Result(); q.size = d.size(); if (undo.exists()) throw new IOException("an earlier test must be undone first");
        Map m = map(d); long w = wrapped(d, m, r);
        if (w > 0) { q.verdict = "fake"; q.firstBad = w; q.why = "repeats"; return q; }
        long[] p = places(m); if (p.length < 16) { q.verdict = "full"; q.why = "not-enough-free-space"; return q; }
        int len = Math.min(MAXB, m.cl); long seed = r.nextLong(); byte[][] old = new byte[p.length][len];
        for (int i = 0; i < p.length; i++) d.read(p[i], old[i]);
        save(undo, m.serial, seed, len, p, old);   // on the phone, before the first write
        q.tested = p.length; IOException fail = null;
        try {
            for (int i = 0; i < p.length; i++) d.write(p[i], pattern(seed, i, p[i], len));
            d.flush(); byte[] b = new byte[len];
            for (int i = 0; i < p.length; i++) { boolean ok; try { d.read(p[i], b); ok = Arrays.equals(b, pattern(seed, i, p[i], len)); } catch (IOException e) { ok = false; } if (!ok) { q.bad++; if (q.firstBad < 0) q.firstBad = p[i]; } }
            long s = moved(d, p, seed, len); if (s > 0) { q.bad = Math.max(1, q.bad); q.firstBad = s; q.why = "repeats"; }
        } catch (IOException e) { fail = e; }
        for (int i = 0; i < p.length; i++) try { d.write(p[i], old[i]); } catch (IOException e) { q.restored = false; }
        try { d.flush(); } catch (IOException e) { q.restored = false; }
        if (fail != null) throw fail;
        if (q.bad == 0) { byte[] b = new byte[len]; for (int i = 0; i < p.length; i++) { d.read(p[i], b); if (!Arrays.equals(b, old[i])) q.restored = false; } }
        if (q.bad > 0) q.verdict = "fake"; if (q.restored) undo.delete(); return q;
    }
    /** Looks for test blocks that landed low on the card although they were written higher up. The blocks are at most "gap" apart, so for ANY wrap size
     *  one of them falls into the first two gaps. Returns the true size, or -1. */
    static long moved(Dev d, long[] p, long seed, int len) throws IOException {
        long gap = p[0]; for (int i = 1; i < p.length; i++) gap = Math.max(gap, p[i] - p[i - 1]); long end = Math.min(Math.min(d.size(), 2 * gap + len), 1L << 30), best = -1; byte[] b = new byte[1 << 20];
        for (long o = 0; o + b.length <= end; o += b.length) { d.read(o, b); ByteBuffer e = le(b); for (int i = 0; i < b.length; i += 512) if (e.getLong(i) == seed) { int k = e.getInt(i + 8); long at = o + i; if (k >= 0 && k < p.length && e.getLong(i + 12) == p[k] && p[k] > at && (best < 0 || p[k] - at < best)) best = p[k] - at; } }
        return best;
    }
    static void save(File f, int serial, long seed, int len, long[] p, byte[][] old) throws IOException, GeneralSecurityException {
        MessageDigest md = MessageDigest.getInstance("SHA-256"); File t = new File(f.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(t)) {
            ByteBuffer h = ByteBuffer.allocate(28 + 8 * p.length).put(UM).putInt(serial).putLong(seed).putInt(len).putInt(p.length); for (long x : p) h.putLong(x);
            o.write(h.array()); md.update(h.array()); for (byte[] x : old) { o.write(x); md.update(x); } o.write(md.digest()); o.getFD().sync();
        }
        if (!t.renameTo(f)) throw new IOException("cannot save");
        try (java.nio.channels.FileChannel c = java.nio.channels.FileChannel.open(f.getAbsoluteFile().getParentFile().toPath())) { c.force(true); }   // the new name must survive a power cut too, before the first write to the card
        catch (IOException e) { try { new ProcessBuilder("sync").start().waitFor(); } catch (InterruptedException x) { throw new IOException(x); } }
    }
    /** After an interrupted test. Goes by pieces of 512 bytes, because a power cut can leave half a test block: a piece is put back only when it still holds
     *  test data, never when something new was stored there. So it can itself be cut off and repeated. Returns the number of blocks that were put back. */
    static int restore(Dev d, File f) throws IOException, GeneralSecurityException {
        byte[] a = java.nio.file.Files.readAllBytes(f.toPath()); ByteBuffer b = ByteBuffer.wrap(a); byte[] um = new byte[8]; if (a.length < 60) throw new IOException("bad undo file"); b.get(um); int serial = b.getInt(); long seed = b.getLong(); int len = b.getInt(), n = b.getInt();
        if (!Arrays.equals(um, UM) || len < 512 || len > MAXB || n < 1 || n > MAXN + 1 || a.length != 28 + 8L * n + (long) n * len + 32) throw new IOException("bad undo file");
        MessageDigest md = MessageDigest.getInstance("SHA-256"); md.update(a, 0, a.length - 32); if (!Arrays.equals(md.digest(), Arrays.copyOfRange(a, a.length - 32, a.length))) throw new IOException("bad undo file");
        if (map(d).serial != serial) throw new IOException("this is another card");
        long[] p = new long[n]; for (int i = 0; i < n; i++) p[i] = b.getLong(); int done = 0; byte[] c = new byte[len]; BitSet[] ours = new BitSet[n];
        HashMap<Long, Integer> known = new HashMap<>(); for (int k = 0; k < n; k++) { ByteBuffer t = le(pattern(seed, k, p[k], len)); for (int s = 512; s < len; s += 512) known.put(t.getLong(s), k * (len / 512) + s / 512); }   // the first piece of each block starts with the seed instead
        int last = -1; byte[] t = null;
        for (int i = 0; i < n; i++) { d.read(p[i], c); ours[i] = new BitSet(); ByteBuffer e = le(c);
            for (int s = 0; s < len; s += 512) { int k, at; if (e.getLong(s) == seed) { k = e.getInt(s + 8); at = 0; if (k < 0 || k >= n) continue; } else { Integer x = known.get(e.getLong(s)); if (x == null) continue; k = x / (len / 512); at = x % (len / 512) * 512; }
                if (k != last) { t = pattern(seed, k, p[k], len); last = k; } if (Arrays.equals(Arrays.copyOfRange(c, s, s + 512), Arrays.copyOfRange(t, at, at + 512))) ours[i].set(s / 512); } }
        for (int i = 0; i < n; i++) if (!ours[i].isEmpty()) { d.read(p[i], c); for (int s = ours[i].nextSetBit(0); s >= 0; s = ours[i].nextSetBit(s + 1)) System.arraycopy(a, 28 + 8 * n + i * len + s * 512, c, s * 512, 512); d.write(p[i], c); done++; }
        d.flush(); if (!f.delete()) throw new IOException("cannot delete undo file"); return done;
    }

    static final class FileDev implements Dev, Closeable {
        final RandomAccessFile f; final String[] flush;
        FileDev(String p, String mode, String... fl) throws IOException { f = new RandomAccessFile(p, mode); flush = fl; }
        @Override public long size() throws IOException { long p = f.getFilePointer(); f.seek(0); long n = f.length(); if (n == 0) { n = f.getChannel().size(); } if (n == 0) { long lo = 0, hi = 1L << 42; while (hi - lo > 512) { long c = (lo + hi) / 1024 * 512; f.seek(c); if (f.read() >= 0) lo = c; else hi = c; } n = hi; } f.seek(p); return n; }
        @Override public void read(long p, byte[] b) throws IOException { f.seek(p); f.readFully(b); }
        @Override public void write(long p, byte[] b) throws IOException { f.seek(p); f.write(b); }
        @Override public void flush() throws IOException { f.getFD().sync(); if (flush.length > 0) try { if (new ProcessBuilder(flush).inheritIO().start().waitFor() != 0) throw new IOException("cannot empty the cache"); } catch (InterruptedException e) { throw new IOException(e); } }
        @Override public void close() throws IOException { f.close(); }
    }
    static int main(String[] a) throws Exception { try (FileDev d = new FileDev(a[1], "rw", Arrays.copyOfRange(a, 3, a.length))) { d.flush(); System.out.println(run(d, new File(a[2]), new SecureRandom())); } return 0; }
    static int undo(String[] a) throws Exception { try (FileDev d = new FileDev(a[1], "rw")) { System.out.println("undone=" + restore(d, new File(a[2]))); } return 0; }
    /** Random 4 KiB reads from the whole device (only reading) and synchronous 4 KiB writes inside an existing test file, 4 seconds each. */
    static int iops(String[] a) throws Exception {
        Random r = new Random(); byte[] b = new byte[4096]; long t, n = 0, s;
        try (FileDev d = new FileDev(a[1], "r")) { s = d.size() / 4096; t = System.nanoTime(); while (System.nanoTime() - t < 4_000_000_000L) { d.read((long) (r.nextDouble() * s) * 4096, b); n++; } System.out.print("readiops=" + n * 1_000_000_000L / (System.nanoTime() - t)); }
        n = 0; try (RandomAccessFile f = new RandomAccessFile(a[2], "rwd")) { s = f.length() / 4096; if (s < 1) throw new IOException("no test file"); r.nextBytes(b); t = System.nanoTime(); while (System.nanoTime() - t < 4_000_000_000L) { f.seek((long) (r.nextDouble() * s) * 4096); f.write(b); n++; } System.out.println(" writeiops=" + n * 1_000_000_000L / (System.nanoTime() - t)); }
        return 0;
    }
}
