package org.x6711.extras;
import java.io.*;
import java.nio.*;
import java.security.*;
import java.util.*;
/**
 * The map at the start of the "super" partition that says which pieces of it make up system, vendor and so on (format 10.x of Android's liblp).
 * Reads and checks it and makes a new one in which only "system" consists of other pieces. Plain Java: works on a file on the laptop just as on the phone.
 */
final class OtaMap {
    static final int SECTOR = 512, GEOMETRY = 4096, HEADER_MAGIC = 0x414C5030, GEOMETRY_MAGIC = 0x616c4467;
    static final class Extent { final long sectors, start; Extent(long n, long s) { sectors = n; start = s; } }
    static final class Part { String name; int attributes, group; List<Extent> extents = new ArrayList<>(); long sectors() { long n = 0; for (Extent e : extents) n += e.sectors; return n; } }
    /** Random reading and writing, so that a test can use a file. */
    interface Disk { void read(long at, byte[] b, int off, int n) throws IOException; void write(long at, byte[] b, int off, int n) throws IOException; void sync() throws IOException; long size() throws IOException; }

    int max, slots; final List<Part> parts = new ArrayList<>(); byte[] raw; private byte[] groups, devices, header; private int headerSize, groupSize, groupCount, deviceSize, deviceCount; long first, size;

    static byte[] sha(byte[] b, int off, int n) { try { MessageDigest d = MessageDigest.getInstance("SHA-256"); d.update(b, off, n); return d.digest(); } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); } }
    private static ByteBuffer buf(byte[] b) { return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN); }
    private static boolean sum(byte[] b, int off, int n, int at) { byte[] c = Arrays.copyOfRange(b, off, off + n), want = Arrays.copyOfRange(c, at, at + 32); Arrays.fill(c, at, at + 32, (byte) 0); return Arrays.equals(want, sha(c, 0, n)); }
    static long primary(int max, int slot) { return GEOMETRY * 3L + (long) max * slot; }
    static long backup(int max, int slots, int slot) { return GEOMETRY * 3L + (long) max * slots + (long) max * slot; }
    long primary(int slot) { return primary(max, slot); } long backup(int slot) { return backup(max, slots, slot); }

    private static int[] geometry(Disk d) throws IOException {
        for (int i = 1; i <= 2; i++) { byte[] g = new byte[GEOMETRY]; d.read(i * (long) GEOMETRY, g, 0, GEOMETRY); ByteBuffer b = buf(g); int n = b.getInt(4); if (b.getInt(0) == GEOMETRY_MAGIC && n >= 52 && n <= GEOMETRY && sum(g, 0, n, 8)) { int max = b.getInt(40), slots = b.getInt(44); if (max >= 4096 && max <= 1 << 20 && max % 512 == 0 && slots >= 2 && slots <= 8) return new int[]{max, slots}; } }
        throw new IOException("no map of the partitions"); }
    /** Both copies have to be whole and the same: anything else is not a phone in the state we know. */
    static OtaMap read(Disk d, int slot) throws IOException {
        int[] g = geometry(d); byte[] a = new byte[g[0]], b = new byte[g[0]]; d.read(primary(g[0], slot), a, 0, g[0]); d.read(backup(g[0], g[1], slot), b, 0, g[0]); OtaMap m = parse(a, g[0], g[1]), n = parse(b, g[0], g[1]);
        if (!Arrays.equals(Arrays.copyOf(a, m.length()), Arrays.copyOf(b, n.length()))) throw new IOException("the two copies of the map differ"); if (m.size > d.size()) throw new IOException("the map is larger than the storage"); return m; }
    private int length() { return headerSize + buf(raw).getInt(44); }

    static OtaMap parse(byte[] r, int max, int slots) throws IOException {
        OtaMap m = new OtaMap(); m.max = max; m.slots = slots; m.raw = r; ByteBuffer b = buf(r); if (b.getInt(0) != HEADER_MAGIC || b.getShort(4) != 10) throw new IOException("unknown map"); int h = m.headerSize = b.getInt(8), t = b.getInt(44);
        if (h < 128 || h > 4096 || t < 0 || (long) h + t > max || !sum(r, 0, h, 12) || !Arrays.equals(Arrays.copyOfRange(r, 48, 80), sha(r, h, t))) throw new IOException("damaged map");
        int[] o = new int[12]; for (int i = 0; i < 12; i++) o[i] = b.getInt(80 + 4 * i); int[] least = {52, 24, 48, 64}; for (int i = 0; i < 4; i++) if (o[3 * i] < 0 || o[3 * i + 1] < 0 || o[3 * i + 2] < least[i] || (long) o[3 * i] + (long) o[3 * i + 1] * o[3 * i + 2] > t) throw new IOException("damaged map");
        if (o[2] != 52 || o[5] != 24 || o[10] != 1) throw new IOException("unknown map");
        m.header = Arrays.copyOf(r, h); m.groupCount = o[7]; m.groupSize = o[8]; m.deviceCount = o[10]; m.deviceSize = o[11]; m.groups = Arrays.copyOfRange(r, h + o[6], h + o[6] + o[7] * o[8]); m.devices = Arrays.copyOfRange(r, h + o[9], h + o[9] + o[10] * o[11]);
        m.first = buf(m.devices).getLong(0); m.size = buf(m.devices).getLong(16);
        for (int i = 0; i < o[1]; i++) {
            int p = h + o[0] + 52 * i; Part x = new Part(); int n = 0; while (n < 36 && r[p + n] != 0) n++; x.name = new String(r, p, n, java.nio.charset.StandardCharsets.US_ASCII); x.attributes = b.getInt(p + 36); int from = b.getInt(p + 40), count = b.getInt(p + 44); x.group = b.getInt(p + 48);
            if (from < 0 || count < 0 || (long) from + count > o[4]) throw new IOException("damaged map");
            for (int k = from; k < from + count; k++) { int e = h + o[3] + 24 * k; long c = b.getLong(e), s = b.getLong(e + 12); if (b.getInt(e + 8) != 0 || b.getInt(e + 20) != 0 || c <= 0 || s < m.first || s + c > m.size / SECTOR) throw new IOException("unknown piece in the map"); x.extents.add(new Extent(c, s)); }
            m.parts.add(x); }
        return m; }
    Part part(String n) throws IOException { for (Part p : parts) if (p.name.equals(n)) return p; throw new IOException("no " + n + " in the map"); }

    /** Pieces that belong to nobody, in whole blocks of 4096 bytes. */
    List<Extent> free() {
        List<Extent> used = new ArrayList<>(), r = new ArrayList<>(); for (Part p : parts) used.addAll(p.extents); used.sort((a, b) -> Long.compare(a.start, b.start)); long at = first, end = size / SECTOR;
        for (Extent e : used) { gap(r, at, e.start); at = Math.max(at, e.start + e.sectors); } gap(r, at, end); return r; }
    private static void gap(List<Extent> r, long a, long b) { a = (a + 7) / 8 * 8; b = b / 8 * 8; if (b > a) r.add(new Extent(b - a, a)); }

    /** The same map, with other pieces for one partition. Neighbours are joined. */
    byte[] with(String name, List<Extent> now) throws IOException {
        part(name); List<Extent> all = new ArrayList<>(); int[][] at = new int[parts.size()][2]; int i = 0;
        for (Part p : parts) { List<Extent> l = p.name.equals(name) ? join(now) : p.extents; at[i][0] = all.size(); at[i++][1] = l.size(); all.addAll(l); }
        int t = 52 * parts.size() + 24 * all.size() + groups.length + devices.length; if (headerSize + t > max) throw new IOException("too many pieces: " + all.size());
        byte[] r = new byte[max]; ByteBuffer b = buf(r); System.arraycopy(header, 0, r, 0, headerSize); int p = headerSize; i = 0;
        for (Part x : parts) { byte[] n = x.name.getBytes(java.nio.charset.StandardCharsets.US_ASCII); System.arraycopy(n, 0, r, p, n.length); b.putInt(p + 36, x.attributes); b.putInt(p + 40, at[i][0]); b.putInt(p + 44, at[i++][1]); b.putInt(p + 48, x.group); p += 52; }
        int e0 = p - headerSize; for (Extent e : all) { b.putLong(p, e.sectors); b.putInt(p + 8, 0); b.putLong(p + 12, e.start); b.putInt(p + 20, 0); p += 24; }
        int g0 = p - headerSize; System.arraycopy(groups, 0, r, p, groups.length); p += groups.length; int d0 = p - headerSize; System.arraycopy(devices, 0, r, p, devices.length);
        int[] d = {0, parts.size(), 52, e0, all.size(), 24, g0, groupCount, groupSize, d0, deviceCount, deviceSize}; for (i = 0; i < 12; i++) b.putInt(80 + 4 * i, d[i]);
        b.putInt(44, t); System.arraycopy(sha(r, headerSize, t), 0, r, 48, 32); Arrays.fill(r, 12, 44, (byte) 0); System.arraycopy(sha(r, 0, headerSize), 0, r, 12, 32);
        OtaMap c = parse(r, max, slots); for (Part x : parts) { List<Extent> w = x.name.equals(name) ? join(now) : x.extents, g = c.part(x.name).extents; if (w.size() != g.size()) throw new IOException("the new map is wrong"); for (i = 0; i < w.size(); i++) if (w.get(i).start != g.get(i).start || w.get(i).sectors != g.get(i).sectors) throw new IOException("the new map is wrong"); }
        return r; }
    static List<Extent> join(List<Extent> l) { List<Extent> r = new ArrayList<>(); for (Extent e : l) { Extent z = r.isEmpty() ? null : r.get(r.size() - 1); if (z != null && z.start + z.sectors == e.start) r.set(r.size() - 1, new Extent(z.sectors + e.sectors, z.start)); else r.add(e); } return r; }

    /** First one copy, then the other. Android uses the second when the first is damaged, so at every moment one whole map is there: until the first is complete the old one, afterwards the new one. */
    void put(Disk d, int slot, byte[] map) throws IOException {
        if (map.length != max) throw new IOException("wrong size"); byte[] c = new byte[max];
        for (long at : new long[]{primary(slot), backup(slot)}) { d.write(at, map, 0, max); d.sync(); d.read(at, c, 0, max); if (!Arrays.equals(c, map)) throw new IOException("the map was not stored"); } }
}
