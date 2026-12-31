package org.x6711.extras;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.function.Consumer;
/**
 * The locked folder on the card (X6711/Locked) and the card password. Plain Java. One password opens it and the app backups. Names, dates and contents are all encrypted.
 * Changing the password replaces the 80 byte slot (see CardBox) in every file. The order makes a power cut harmless at any moment:
 *   1. locked.heads  a copy of the first 8 KiB of every file, in case the card spoils the place it is writing to
 *   2. locked.new    the new slot. From here on the change counts as begun.
 *   3. every file    old slot -> new slot, one after the other
 *   4. locked.key, locked.bak and the copy on the phone, one after the other
 *   5. locked.new and locked.heads are removed
 * Until step 5 both passwords open everything, because the master key is the same. Whichever password is typed next is then put into all files.
 */
class CardVault {
    static final class Item { File file; String name, mime; long time, size; }
    static final int HEADS = 8192; static final byte[] HM = "X67HEAD1".getBytes(StandardCharsets.US_ASCII);
    int rounds = CardBox.ROUNDS;   // only the offline test uses fewer
    int others;   // after a change: files on the card that belong to a different password and were left alone
    final File dir, spare;   // spare: copy of the key slot on the phone, in case that small file on the card is lost
    private final File next, heads;
    CardVault(File card, File phoneCopy) { dir = new File(card, "X6711/Locked"); spare = phoneCopy; next = new File(dir, "locked.new"); heads = new File(dir, "locked.heads"); }
    private File[] slots() { return new File[]{new File(dir, "locked.key"), new File(dir, "locked.bak"), spare}; }

    // ---- every change of the card during a password change goes through these four (the offline test cuts the power at each of them)
    void write(File f, byte[]... d) throws IOException { try (FileOutputStream o = new FileOutputStream(f)) { for (byte[] x : d) o.write(x); o.getFD().sync(); } }
    void patch(File f, long at, byte[] d) throws IOException { try (RandomAccessFile r = new RandomAccessFile(f, "rw")) { r.seek(at); r.write(d); r.getFD().sync(); } }
    /** Afterwards the new name is safe on the card too: on exFAT, syncing any file writes out the folders as well. */
    void rename(File a, File b) throws IOException { if (!a.renameTo(b)) throw new IOException("cannot write to the card"); try (RandomAccessFile r = new RandomAccessFile(b, "rw")) { r.getFD().sync(); } }
    void remove(File f) throws IOException { if (!f.delete() && f.exists()) throw new IOException("cannot write to the card"); try (RandomAccessFile r = new RandomAccessFile(new File(dir, "locked.key"), "rw")) { r.getFD().sync(); } }

    /** null = no password chosen yet for this card */
    byte[] slot() {
        for (File f : slots()) try { return CardBox.slotOf(f); } catch (IOException e) { /* try the next copy */ }
        File[] a = dir.listFiles((d, n) -> n.endsWith(".x67")); if (a != null) for (File f : a) try { return CardBox.slotOf(f); } catch (IOException e) { /* next */ }
        // The locked folder was deleted, but there are app backups: they need their old password, so never offer a new one for this card.
        for (File f : backups()) try { return CardBox.slotOf(f); } catch (IOException e) { /* next */ } return null;
    }
    /** All locked files inside finished app backups. */
    private List<File> backups() {
        List<File> l = new ArrayList<>(); File[] a = new File(dir.getParentFile(), "AppBackup").listFiles(File::isDirectory);
        if (a != null) for (File p : a) { File[] b = p.listFiles((d, n) -> n.matches("\\d{8}-\\d{6}")); if (b != null) for (File d : b) { File[] c = d.listFiles((x, n) -> n.endsWith(".x67")); if (c != null) l.addAll(Arrays.asList(c)); } } return l;
    }
    private List<File> locked() { File[] a = dir.listFiles((d, n) -> n.matches("[0-9a-f]{32}\\.x67")); return a == null ? new ArrayList<>() : new ArrayList<>(Arrays.asList(a)); }

    CardBox.Key create(char[] pw) throws IOException, GeneralSecurityException { synchronized (CardVault.class) { if (slot() != null) throw new IOException("already has a password"); CardBox.Key k = CardBox.create(pw); keep(k); return k; } }
    /** A password change was cut off and is waiting for the next password that is typed. */
    boolean pending() { return next.exists(); }
    CardBox.Key open(char[] pw) throws IOException, GeneralSecurityException { return open(pw, s -> { }); }
    CardBox.Key open(char[] pw, Consumer<String> say) throws IOException, GeneralSecurityException { synchronized (CardVault.class) {
        byte[] s = slot(); if (s == null) throw new IOException("no password yet"); boolean pend = pending();
        // Also without an open change more than one copy is tried: a card can spoil the first one without an error. Never the copy on the phone, it may be older than a change made on another phone.
        Map<String, byte[]> m = new LinkedHashMap<>(); m.put(CardBox.hex(s), s); for (File f : new File[]{next, new File(dir, "locked.key"), new File(dir, "locked.bak")}) try { byte[] x = CardBox.slotOf(f); m.put(CardBox.hex(x), x); } catch (IOException e) { /* that copy was not written yet */ }
        for (byte[] x : m.values()) { CardBox.Key k; try { k = CardBox.unlock(pw, x); } catch (IOException e) { continue; /* the other password, or a damaged copy: try the next one */ }
            if (pend) settle(k, say); else { keep(k); if (heads.exists()) remove(heads); } return k; }
        throw new CardBox.WrongPassword(); } }
    /** Makes sure that all three copies of the slot are there and the same. k was just opened with the password that counts. */
    private void keep(CardBox.Key k) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot write to the card"); File nm = new File(dir, ".nomedia"); nm.createNewFile();
        for (File f : slots()) { try { if (Arrays.equals(CardBox.slotOf(f), k.slot)) continue; } catch (IOException e) { /* missing or damaged */ }
            File t = new File(f.getPath() + ".part"); write(t, CardBox.MAGIC, k.slot); rename(t, f); }
    }

    // ---- change the password
    /** old comes from open(). Returns the new key. When it throws and pending() is true, the change goes on with the next password that is typed. */
    CardBox.Key change(CardBox.Key old, char[] pw, Consumer<String> say) throws IOException, GeneralSecurityException { synchronized (CardVault.class) {
        if (pending()) throw new IOException("an earlier change is not finished yet");
        CardBox.Key k = CardBox.wrap(pw, old.master, rounds); if (!Arrays.equals(CardBox.unlock(pw, k.slot).master, old.master)) throw new IOException("the new password could not be checked");
        List<File> all = files(); if (dir.getUsableSpace() < (long) all.size() * (HEADS + 300) + (1 << 20)) throw new IOException("not enough space on the card");
        File t = new File(heads.getPath() + ".part"); writeHeads(t, all, old); rename(t, heads);
        t = new File(next.getPath() + ".part"); write(t, CardBox.MAGIC, k.slot); rename(t, next);
        settle(k, say); return k; } }
    private List<File> files() { List<File> l = locked(); l.addAll(backups()); return l; }
    /** Puts k's slot into every file and every copy of the slot. Can be cut off and repeated as often as needed. */
    private void settle(CardBox.Key k, Consumer<String> say) throws IOException, GeneralSecurityException {
        restoreHeads(k); List<File> l = files(); int n = 0; others = 0;
        for (File f : l) { say.accept(++n + " of " + l.size()); if (!opens(f, k)) others++; else if (!Arrays.equals(CardBox.slotOf(f), k.slot)) patch(f, 8, k.slot); }
        keep(k); remove(next); remove(heads);
    }
    private static boolean opens(File f, CardBox.Key k) throws GeneralSecurityException { try { CardBox.label(f, k); return true; } catch (IOException e) { return false; } }

    /** For each file: size of its name 4 | name | size 4 | first bytes. All of it is as encrypted as the files themselves. */
    private void writeHeads(File t, List<File> all, CardBox.Key k) throws IOException, GeneralSecurityException {
        int most = Math.max(1024, Math.min(HEADS, (64 << 20) / Math.max(1, all.size())));   // tens of thousands of files must still fit into the memory of the app
        List<byte[]> o = new ArrayList<>(); o.add(HM); int root = dir.getParent().length() + 1;
        for (File f : all) { if (!opens(f, k)) continue; byte[] p = f.getPath().substring(root).getBytes(StandardCharsets.UTF_8), h = new byte[(int) Math.min(most, f.length())]; try (DataInputStream i = new DataInputStream(new FileInputStream(f))) { i.readFully(h); } o.add(four(p.length)); o.add(p); o.add(four(h.length)); o.add(h); }
        write(t, o.toArray(new byte[0][]));
    }
    private static byte[] four(int n) { return java.nio.ByteBuffer.allocate(4).putInt(n).array(); }
    private void restoreHeads(CardBox.Key k) throws GeneralSecurityException, IOException {
        Map<String, File> known = new HashMap<>(); int root = dir.getParent().length() + 1; for (File f : files()) known.put(f.getPath().substring(root), f);   // only names that are really there, never a path from the list
        try (DataInputStream i = new DataInputStream(new BufferedInputStream(new FileInputStream(heads)))) {
            byte[] m = new byte[8]; i.readFully(m); if (!Arrays.equals(m, HM)) return;
            while (true) { int n = i.readInt(); if (n < 1 || n > 4096) return; byte[] p = new byte[n]; i.readFully(p); n = i.readInt(); if (n < CardBox.HEAD || n > HEADS) return; byte[] h = new byte[n]; i.readFully(h);
                File f = known.get(new String(p, StandardCharsets.UTF_8)); if (f == null || opens(f, k)) continue;
                try { CardBox.label(new ByteArrayInputStream(h), k); } catch (IOException e) { continue; } System.arraycopy(k.slot, 0, h, 8, CardBox.SLOT); patch(f, 0, h); }
        } catch (EOFException | FileNotFoundException e) { /* end of the list */ }
    }

    /** Puts the program and the how-to for a computer beside the folder (tools/). Also puts them back when they were changed: somebody who had the card could have swapped the program for one that steals the password. */
    void guide(String name, byte[] d) throws IOException {
        File f = new File(dir.getParentFile(), name), t = new File(f.getPath() + ".part"); try { if (f.length() == d.length && Arrays.equals(java.nio.file.Files.readAllBytes(f.toPath()), d)) return; } catch (IOException e) { /* missing */ }
        write(t, d); rename(t, f);
    }

    /** Locks one file. Returns { name on the card, sha256 of the locked file }. The original is not touched. */
    String[] add(CardBox.Key k, InputStream in, String name, String mime, long time) throws IOException, GeneralSecurityException {
        byte[] r = new byte[16]; CardBox.RND.nextBytes(r); String id = CardBox.hex(r); File t = new File(dir, id + ".part"), f = new File(dir, id + ".x67"); boolean ok = false;
        name = name.replaceAll("[\\p{Cntrl}]", " "); if (name.length() > 200) name = name.substring(name.length() - 200);
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256"); String s; try (FileOutputStream o = new FileOutputStream(t)) { s = CardBox.seal(k, name + "\n" + mime + "\n" + time, in, new DigestOutputStream(o, md)); o.getFD().sync(); }
            if (!s.equals(CardBox.open(k, null, t, null))) throw new IOException("the card did not return the same data"); ok = t.renameTo(f); if (!ok) throw new IOException("cannot write to the card"); return new String[]{id, CardBox.hex(md.digest())};
        } finally { if (!ok) t.delete(); }
    }
    /** other[0] counts files that were locked with a different password or are damaged; they are left alone. */
    List<Item> list(CardBox.Key k, int[] other) {
        List<Item> l = new ArrayList<>();
        for (File f : locked()) try { String lab = CardBox.label(f, k); String[] s = lab.split("\n", 3); Item i = new Item(); i.file = f; i.name = s[0]; i.mime = s[1]; i.time = Long.parseLong(s[2]); long body = f.length() - CardBox.HEAD - CardBox.TAG - lab.getBytes(StandardCharsets.UTF_8).length, c = CardBox.CHUNK + CardBox.TAG; i.size = Math.max(0, body - (body + c - 1) / c * CardBox.TAG); l.add(i); } catch (IOException | GeneralSecurityException | RuntimeException e) { other[0]++; }
        l.sort((x, y) -> x.name.compareToIgnoreCase(y.name)); return l;
    }
    /** Writes the plain file into a folder, with its own name, never over another file. */
    static File export(CardBox.Key k, Item i, File to) throws IOException, GeneralSecurityException {
        if (!to.isDirectory() && !to.mkdirs()) throw new IOException("cannot write"); File t = File.createTempFile(".unlock", ".part", to); boolean ok = false;
        try { try (FileOutputStream o = new FileOutputStream(t)) { CardBox.open(k, null, i.file, o); o.getFD().sync(); } File g = CardShare.free(new File(to, i.name.replaceAll("[/\\\\:*?\"<>|]", "_"))); ok = t.renameTo(g); if (!ok) throw new IOException("cannot write"); g.setLastModified(i.time); return g; } finally { if (!ok) t.delete(); }
    }
}
