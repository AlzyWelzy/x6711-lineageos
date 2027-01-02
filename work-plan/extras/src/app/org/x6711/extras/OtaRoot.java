package org.x6711.extras;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.*;
import java.util.zip.*;
/**
 * Installs a new version of the system without a computer. Its own small root process, started by x6711-ota.sh for one job.
 * The running system is never touched: changed blocks go into free space, the finished new system is read back and compared with its checksum, and only then the map of the partitions is changed, which counts from the next start.
 * The old map is kept. If the new system does not come up, x6711-ota.sh puts it back during the start. The boot chain and the drivers are never written.
 *
 * Update file: line 1 "X6711OTA1", line 2 the signature (base64), then the plan (its length in line 3) as text, then the new blocks, compressed (gzip).
 * Plan: "from N", "to N", "old SHA256 BYTES", "new SHA256 BYTES", then the blocks of the new system in order: "k START COUNT" = stays where it is, "c START COUNT" = copied from the old system, "n COUNT" = from the file.
 */
public final class OtaRoot {
    static final int BLOCK = 4096, CHUNK = 256;
    /** What the owner reads. */
    static final class No extends IOException { No(String s) { super(s); } }
    static final class Plan { int from, to; String oldSum, newSum; long oldBytes, newBytes; final List<long[]> ops = new ArrayList<>(); }   // {kind, start, count}; 0 = stay, 1 = copy, 2 = new
    interface Say { void at(String step, int percent); }

    static String line(InputStream in) throws IOException { StringBuilder b = new StringBuilder(); int c; while ((c = in.read()) != '\n') { if (c < 0 || b.length() > 1000) throw new No("The update file is damaged"); b.append((char) c); } return b.toString(); }
    /** Nothing of the file is believed before the signature is checked. */
    static Plan plan(DataInputStream in, PublicKey key) throws IOException, GeneralSecurityException {
        if (!line(in).equals("X6711OTA1")) throw new No("This is not an update file of this system"); byte[] sig, text; int n; try { sig = Base64.getDecoder().decode(line(in)); n = Integer.parseInt(line(in)); } catch (IllegalArgumentException e) { throw new No("The update file is damaged"); }
        if (n <= 0 || n > 4 << 20) throw new No("The update file is damaged"); text = new byte[n]; try { in.readFully(text); } catch (EOFException e) { throw new No("The update file is damaged"); } Signature s = Signature.getInstance("SHA256withECDSA"); s.initVerify(key); s.update(text); boolean ok; try { ok = s.verify(sig); } catch (SignatureException e) { ok = false; } if (!ok) throw new No("The update file is not signed by the maker of this system"); return parse(new String(text, StandardCharsets.US_ASCII)); }
    static Plan parse(String t) throws IOException {
        Plan p = new Plan(); long blocks = 0;
        try { for (String l : t.split("\n")) { String[] w = l.split(" "); switch (w[0]) {
            case "from": p.from = Integer.parseInt(w[1]); break; case "to": p.to = Integer.parseInt(w[1]); break; case "old": p.oldSum = w[1]; p.oldBytes = Long.parseLong(w[2]); break; case "new": p.newSum = w[1]; p.newBytes = Long.parseLong(w[2]); break;
            case "k": case "c": { long a = Long.parseLong(w[1]), n = Long.parseLong(w[2]); if (a < 0 || n <= 0 || n > 1L << 32 || a + n > p.oldBytes / BLOCK) throw new No("The update file is damaged"); p.ops.add(new long[]{w[0].equals("k") ? 0 : 1, a, n}); blocks += n; break; }
            case "n": { long n = Long.parseLong(w[1]); if (n <= 0 || n > 1L << 32) throw new No("The update file is damaged"); p.ops.add(new long[]{2, 0, n}); blocks += n; break; }
            default: throw new No("This update needs a newer system. Install it with the cable."); } } } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) { throw new No("The update file is damaged"); }
        if (p.to <= 0 || p.from <= 0 || p.oldSum == null || p.newSum == null || p.newBytes % BLOCK != 0 || p.oldBytes % BLOCK != 0 || blocks * BLOCK != p.newBytes) throw new No("The update file is damaged"); once(p); return p; }

    /** One after another the pieces of a list, as if they were one disk. */
    static long[] find(List<OtaMap.Extent> l, long sector) throws IOException { for (OtaMap.Extent e : l) { if (sector < e.sectors) return new long[]{e.start + sector, e.sectors - sector}; sector -= e.sectors; } throw new IOException("outside"); }
    static void cut(List<OtaMap.Extent> from, long block, long count, List<OtaMap.Extent> into) throws IOException { long s = block * 8, n = count * 8; while (n > 0) { long[] f = find(from, s); long k = Math.min(n, f[1]); into.add(new OtaMap.Extent(k, f[0])); s += k; n -= k; } }
    static void read(OtaMap.Disk d, List<OtaMap.Extent> l, long block, byte[] b, int n) throws IOException { long s = block * 8; int at = 0; while (at < n) { long[] f = find(l, s); int k = (int) Math.min(n - at, f[1] * 512); d.read(f[0] * 512, b, at, k); at += k; s += k / 512; } }
    static String sum(OtaMap.Disk d, List<OtaMap.Extent> l, long bytes, Say say, String step) throws IOException, GeneralSecurityException {
        MessageDigest m = MessageDigest.getInstance("SHA-256"); byte[] b = new byte[4 << 20]; long done = 0; for (OtaMap.Extent e : l) for (long at = 0; at < e.sectors * 512 && done < bytes; ) { int k = (int) Math.min(Math.min(b.length, e.sectors * 512 - at), bytes - done); d.read(e.start * 512 + at, b, 0, k); m.update(b, 0, k); at += k; done += k; say.at(step, (int) (done * 100 / bytes)); }
        if (done != bytes) throw new IOException("too short"); StringBuilder s = new StringBuilder(); for (byte x : m.digest()) s.append(String.format(Locale.ROOT, "%02x", x)); return s.toString(); }

    /** All of it but the switch. Returns the new map. Writes only into pieces that belong to nobody. */
    static byte[] prepare(OtaMap.Disk d, OtaMap map, String part, InputStream file, PublicKey key, int mine, Say say) throws IOException, GeneralSecurityException { return prepare(d, map, part, file, key, mine, say, p -> {}); }
    /** first runs after all checks and before the first byte is written. */
    interface First { void go(Plan p) throws IOException; }
    static byte[] prepare(OtaMap.Disk d, OtaMap map, String part, InputStream file, PublicKey key, int mine, Say say, First first) throws IOException, GeneralSecurityException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(file, 1 << 16)); Plan p = plan(in, key); if (p.from != mine) throw new No("This update is for version " + p.from + ", but version " + mine + " is installed"); if (p.to <= mine) throw new No("This version is not newer");
        List<OtaMap.Extent> old = map.part(part).extents; if (map.part(part).sectors() * 512 < p.oldBytes || !sum(d, old, p.oldBytes, say, "Checking the installed system").equals(p.oldSum)) throw new No("This update does not fit this copy of the system. Install the new version with the cable.");
        long need = 0, room = 0; for (long[] o : p.ops) if (o[0] != 0) need += o[2]; Deque<OtaMap.Extent> free = new ArrayDeque<>(); List<OtaMap.Extent> f = map.free(); f.sort((a, b) -> Long.compare(b.sectors, a.sectors)); for (OtaMap.Extent e : f) { free.add(e); room += e.sectors / 8; } if (need > room) throw new No("This update is too large to install without the cable");
        few(p, old, (map.max - 4096) / 24); need = 0; for (long[] o : p.ops) if (o[0] != 0) need += o[2]; if (need > room) throw new No("This update is too large to install without the cable");
        List<OtaMap.Extent> now = new ArrayList<>(); byte[] b = new byte[CHUNK * BLOCK]; long done = 0; InputStream z = new GZIPInputStream(in, 1 << 16); DataInputStream data = new DataInputStream(z);
        first.go(p); for (long[] o : p.ops) {
            if (o[0] == 0) { cut(old, o[1], o[2], now); continue; }
            for (long i = 0; i < o[2]; ) {
                OtaMap.Extent e = free.peek(); int n = (int) Math.min(Math.min(CHUNK, o[2] - i), e.sectors / 8); if (o[0] == 1) read(d, old, o[1] + i, b, n * BLOCK); else try { data.readFully(b, 0, n * BLOCK); } catch (EOFException | ZipException x) { throw new No("The update file is damaged"); }
                d.write(e.start * 512, b, 0, n * BLOCK); now.add(new OtaMap.Extent(n * 8L, e.start)); free.poll(); if (e.sectors > n * 8L) free.addFirst(new OtaMap.Extent(e.sectors - n * 8L, e.start + n * 8L)); i += n; done += n; say.at("Writing the new system", (int) (done * 100 / need)); } }
        d.sync(); now = OtaMap.join(now); if (!sum(d, now, p.newBytes, say, "Checking the new system").equals(p.newSum)) throw new No("The new system was not written correctly. Nothing was changed."); return map.with(part, now); }

    /** The map has room for about 2500 pieces. The smallest pieces that could stay where they are get copied instead until it fits. */
    static void few(Plan p, List<OtaMap.Extent> old, int most) { for (long least = 2; old.size() + 64L + pieces(p) > most && least < 1L << 32; least *= 2) for (long[] o : p.ops) if (o[0] == 0 && o[2] < least) o[0] = 1; }
    /** What is written lies together, whatever it comes from. */
    static int pieces(Plan p) { int n = 0; boolean w = false; for (long[] o : p.ops) { if (o[0] == 0 || !w) n++; w = o[0] != 0; } return n; }
    /** A block may stay for only one place of the new system: writing to one place must never change another. */
    private static void once(Plan p) throws No { BitSet s = new BitSet(); for (long[] o : p.ops) if (o[0] == 0) { int a = (int) o[1], z = (int) (o[1] + o[2]), x = s.nextSetBit(a); if (x >= 0 && x < z) throw new No("The update file is damaged"); s.set(a, z); } }

    static final class FileDisk implements OtaMap.Disk, Closeable {
        private final RandomAccessFile f; private final long size; FileDisk(String p) throws IOException { f = new RandomAccessFile(p, "rw"); size = f.length() > 0 ? f.length() : bytes(p); }
        /** A block device says 0 as its length, so the kernel is asked (in sectors of 512). */
        private static long bytes(String p) throws IOException { String n = Paths.get(p).toRealPath().getFileName().toString(); return Long.parseLong(new String(Files.readAllBytes(Paths.get("/sys/class/block/" + n + "/size")), StandardCharsets.US_ASCII).trim()) * 512; }
        @Override public void read(long at, byte[] b, int o, int n) throws IOException { ByteBuffer x = ByteBuffer.wrap(b, o, n); FileChannel c = f.getChannel(); while (x.hasRemaining()) { int k = c.read(x, at + x.position() - o); if (k <= 0) throw new EOFException(); } }
        @Override public void write(long at, byte[] b, int o, int n) throws IOException { ByteBuffer x = ByteBuffer.wrap(b, o, n); FileChannel c = f.getChannel(); while (x.hasRemaining()) c.write(x, at + x.position() - o); }
        @Override public void sync() throws IOException { f.getFD().sync(); } @Override public long size() { return size; } @Override public void close() throws IOException { f.close(); }
    }
    private static void put(Path p, byte[] b) throws IOException { Path t = p.resolveSibling(p.getFileName() + ".new"); try (FileOutputStream o = new FileOutputStream(t.toFile())) { o.write(b); o.getFD().sync(); } Files.move(t, p, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }

    /** No way back any more. It is on the disk before anything else happens. */
    static void forget(Path keep) throws IOException { for (String x : new String[]{"trial", "old.map", "old.at", "new.sum", "new.ver", "new.prop"}) Files.deleteIfExists(keep.resolve(x)); try { new ProcessBuilder("sync").start().waitFor(); } catch (InterruptedException e) { throw new IOException(e); } }

    /** install SUPER SLOT PARTITION UPDATE_FILE MY_VERSION KEEP_FOLDER STATE_FILE KEY_FILE. The folder holds old.map while there is a way back, and "trial" until the new system has started. */
    public static void main(String[] a) {
        if (a.length != 9 || !a[0].equals("install")) { System.err.println("wrong words"); System.exit(2); }
        Path keep = Paths.get(a[6]), state = Paths.get(a[7]); long[] last = {0}; String[] step = {""};
        Say say = (s, n) -> { long t = System.nanoTime(); if (s.equals(step[0]) && t - last[0] < 500000000L) return; last[0] = t; step[0] = s; try { Files.write(state, ("busy\n" + n + "\n" + s + "\n").getBytes(StandardCharsets.UTF_8)); } catch (IOException e) { /* only the display */ } };
        String end; int rc = 0;
        try (FileDisk d = new FileDisk(a[1]); InputStream in = new FileInputStream(a[4])) {
            PublicKey key = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(Files.readAllBytes(Paths.get(a[8])))); int slot = Integer.parseInt(a[2]);
            if (Files.exists(keep.resolve("trial")) || Files.exists(keep.resolve("going"))) throw new No("An update is already waiting. Restart the phone first.");
            int[] to = {0}; OtaMap m = OtaMap.read(d, slot); byte[] n = prepare(d, m, a[3], in, key, Integer.parseInt(a[5]), say, p -> { to[0] = p.to; forget(keep); });   // from here on the blocks of the version before the last one are used again
             say.at("Switching over", 100);
            put(keep.resolve("old.at"), (m.primary(slot) + " " + m.backup(slot) + " " + m.max + " " + a[5] + "\n").getBytes(StandardCharsets.US_ASCII)); put(keep.resolve("old.map"), m.raw); StringBuilder h = new StringBuilder(); for (byte x : OtaMap.sha(n, 0, n.length)) h.append(String.format(Locale.ROOT, "%02x", x)); put(keep.resolve("new.sum"), (h + "\n").getBytes(StandardCharsets.US_ASCII)); put(keep.resolve("new.ver"), (to[0] + "\n").getBytes(StandardCharsets.US_ASCII)); put(keep.resolve("trial"), "0\n".getBytes(StandardCharsets.US_ASCII)); new ProcessBuilder("sync").start().waitFor();
            try { m.put(d, slot, n); } catch (IOException e) { m.put(d, slot, m.raw); forget(keep); throw e; } end = "ready\n100\nRestart the phone to finish\n";
        } catch (No e) { end = "failed\n0\n" + e.getMessage() + "\n"; rc = 1; } catch (Exception e) { e.printStackTrace(); end = "failed\n0\nThe update could not be installed. Nothing was changed.\n"; rc = 1; }
        try { Files.write(state, end.getBytes(StandardCharsets.UTF_8)); } catch (IOException e) { rc = 3; } System.out.print(end); System.exit(rc);
    }
}
