package org.x6711.extras;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.*;
/**
 * Encrypted file format for everything private that goes on the card (locked folder, app backups). Plain Java, so the same code runs in the app,
 * in the root helper and on a computer. Every file can be opened with the password alone; nothing else on the phone is needed.
 *   magic 8 | slot 80 (PBKDF2 rounds 4, salt 16, nonce 12, master key 32 + tag 16) | file salt 16 | label size 4 | sealed label | chunks
 * The slot is the only part that depends on the password. It is protected by its own tag and not part of the label's tag, so changing the password only
 * replaces these 80 bytes in every file; the master key and everything else stay as they are.
 * Each chunk is 1 MiB of data + 16 byte tag, AES-256-GCM, nonce = chunk number + "last chunk" mark, so cutting, swapping or editing is noticed.
 */
final class CardBox {
    static final byte[] MAGIC = "X67BOX1\n".getBytes(StandardCharsets.US_ASCII);
    static final int SLOT = 80, HEAD = 8 + SLOT + 16 + 4, CHUNK = 1 << 20, TAG = 16, ROUNDS = 600_000, MAXLABEL = 4096;
    static final SecureRandom RND = new SecureRandom();

    /** The unlocked card password: the slot stored in every file and the master key inside it. */
    static final class Key {
        final byte[] slot, master; final java.util.List<Key> also = new java.util.ArrayList<>();   // keys of files that came from another card with the same password (see CardVault.also)
        Key(byte[] s, byte[] m) { slot = s; master = m; }
        String hex() { return CardBox.hex(slot) + CardBox.hex(master); }
        static Key parse(String h) throws IOException { byte[] b = unhex(h.trim()); if (b.length != SLOT + 32) throw new IOException("bad key"); return new Key(Arrays.copyOf(b, SLOT), Arrays.copyOfRange(b, SLOT, SLOT + 32)); }
    }
    static final class WrongPassword extends IOException { WrongPassword() { super("wrong password"); } }

    static byte[] kdf(char[] pw, byte[] salt, int rounds) throws GeneralSecurityException {
        PBEKeySpec s = new PBEKeySpec(pw, salt, rounds, 256);
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(s).getEncoded(); } finally { s.clearPassword(); }
    }
    static Cipher gcm(int mode, byte[] key, byte[] nonce, byte[] aad) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce)); if (aad != null) c.updateAAD(aad); return c;
    }
    static Key create(char[] pw) throws GeneralSecurityException { byte[] m = new byte[32]; RND.nextBytes(m); return wrap(pw, m, ROUNDS); }
    /** Also used to change the password: same master key, new slot (CardVault.change puts it into every file). */
    static Key wrap(char[] pw, byte[] master, int rounds) throws GeneralSecurityException {
        byte[] salt = new byte[16], n = new byte[12]; RND.nextBytes(salt); RND.nextBytes(n);
        byte[] w = gcm(Cipher.ENCRYPT_MODE, kdf(pw, salt, rounds), n, MAGIC).doFinal(master);
        return new Key(ByteBuffer.allocate(SLOT).putInt(rounds).put(salt).put(n).put(w).array(), master);
    }
    static Key unlock(char[] pw, byte[] slot) throws GeneralSecurityException, IOException {
        ByteBuffer b = ByteBuffer.wrap(slot); int r = b.getInt(); if (slot.length != SLOT || r < 1000 || r > 5_000_000) throw new IOException("damaged file");
        byte[] salt = new byte[16], n = new byte[12], w = new byte[48]; b.get(salt).get(n).get(w);
        try { return new Key(slot.clone(), gcm(Cipher.DECRYPT_MODE, kdf(pw, salt, r), n, MAGIC).doFinal(w)); } catch (AEADBadTagException e) { throw new WrongPassword(); }
    }
    static byte[] slotOf(File f) throws IOException {
        try (DataInputStream d = new DataInputStream(new FileInputStream(f))) { byte[] m = new byte[8], s = new byte[SLOT]; d.readFully(m); if (!Arrays.equals(m, MAGIC)) throw new IOException("not a locked file"); d.readFully(s); return s; }
    }
    static byte[] fileKey(Key k, byte[] salt) throws GeneralSecurityException { Mac m = Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(k.master, "HmacSHA256")); m.update(MAGIC); return m.doFinal(salt); }
    /** What the label's tag covers besides the label: the whole head, but not the slot. */
    static byte[] bound(byte[] head) { return ByteBuffer.allocate(HEAD - SLOT).put(head, 0, 8).put(head, 8 + SLOT, HEAD - 8 - SLOT).array(); }
    static byte[] nonce(long chunk, int mark) { return ByteBuffer.allocate(12).putLong(chunk).putInt(mark).array(); }   // mark: 0 data, 1 last data, 2 label

    /** Encrypts everything from in. Returns "sha256 bytes" of the plain data. */
    static String seal(Key k, String label, InputStream in, OutputStream out) throws IOException, GeneralSecurityException {
        byte[] salt = new byte[16]; RND.nextBytes(salt); byte[] fk = fileKey(k, salt);
        byte[] lab = label.getBytes(StandardCharsets.UTF_8); if (lab.length > MAXLABEL) throw new IOException("label too long");
        byte[] head = ByteBuffer.allocate(HEAD).put(MAGIC).put(k.slot).put(salt).putInt(lab.length + TAG).array();
        out.write(head); out.write(gcm(Cipher.ENCRYPT_MODE, fk, nonce(0, 2), bound(head)).doFinal(lab));
        MessageDigest md = MessageDigest.getInstance("SHA-256"); long total = 0;
        byte[] a = new byte[CHUNK], b = new byte[CHUNK], o = new byte[CHUNK + TAG]; int n = fill(in, a);
        for (long i = 0; ; i++) {   // reads one chunk ahead, to know which one is the last
            int m = n == CHUNK ? fill(in, b) : 0; boolean last = m == 0;
            md.update(a, 0, n); total += n; int w = gcm(Cipher.ENCRYPT_MODE, fk, nonce(i, last ? 1 : 0), null).doFinal(a, 0, n, o, 0); out.write(o, 0, w);
            if (last) break;
            byte[] t = a; a = b; b = t; n = m;
        }
        return hex(md.digest()) + " " + total;
    }
    static int fill(InputStream in, byte[] b) throws IOException { int n = 0, r; while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r; return n; }

    /** Random access, for opening a photo or jumping inside a video without writing a plain copy anywhere. */
    static final class Reader implements Closeable {
        final RandomAccessFile f; final byte[] fk; final String label; final long base, size, chunks; private byte[] buf; private long at = -1;
        Reader(File file, Key k) throws IOException, GeneralSecurityException {
            f = new RandomAccessFile(file, "r"); boolean ok = false;
            try {
                byte[] h = new byte[HEAD]; if (f.length() < HEAD + TAG + TAG) throw new IOException("damaged file"); f.readFully(h);
                if (!Arrays.equals(Arrays.copyOf(h, 8), MAGIC)) throw new IOException("not a locked file");
                int l = ByteBuffer.wrap(h, HEAD - 4, 4).getInt(); if (l < TAG || l > MAXLABEL + TAG || HEAD + (long) l + TAG > f.length()) throw new IOException("damaged file");
                fk = fileKey(k, Arrays.copyOfRange(h, 8 + SLOT, 8 + SLOT + 16)); byte[] s = new byte[l]; f.readFully(s);
                label = labelOf(h, s, k);
                base = HEAD + l; long body = f.length() - base; chunks = (body + CHUNK + TAG - 1) / (CHUNK + TAG); size = body - chunks * TAG;
                if (size < 0 || (chunks > 1 && size <= (chunks - 1) * CHUNK)) throw new IOException("damaged file");
                load(chunks - 1);   // the last chunk carries the mark: a file cut short fails here, before anything is shown
                ok = true;
            } finally { if (!ok) f.close(); }
        }
        private byte[] open(byte[] nonce, byte[] aad, byte[] d, int n) throws IOException, GeneralSecurityException {
            try { return gcm(Cipher.DECRYPT_MODE, fk, nonce, aad).doFinal(d, 0, n); } catch (AEADBadTagException e) { throw new IOException("damaged file"); }
        }
        private void load(long c) throws IOException, GeneralSecurityException {
            if (c == at) return; long p = base + c * (CHUNK + TAG); int n = (int) Math.min(CHUNK + TAG, f.length() - p); byte[] d = new byte[n];
            f.seek(p); f.readFully(d); buf = open(nonce(c, c == chunks - 1 ? 1 : 0), null, d, n); at = c;
        }
        synchronized int read(long pos, byte[] b, int off, int len) throws IOException {
            if (pos >= size) return 0; int done = 0;
            try { while (done < len && pos < size) { load(pos / CHUNK); int o = (int) (pos % CHUNK), n = Math.min(len - done, buf.length - o); System.arraycopy(buf, o, b, off + done, n); done += n; pos += n; } }
            catch (GeneralSecurityException e) { throw new IOException(e); }
            return done;
        }
        @Override public synchronized void close() throws IOException { buf = null; at = -1; f.close(); }
    }
    /** The master key decides, not the slot: after an interrupted password change some files still carry the old slot. */
    private static String labelOf(byte[] h, byte[] s, Key k) throws IOException, GeneralSecurityException {
        try { return new String(gcm(Cipher.DECRYPT_MODE, fileKey(k, Arrays.copyOfRange(h, 8 + SLOT, 8 + SLOT + 16)), nonce(0, 2), bound(h)).doFinal(s), StandardCharsets.UTF_8); }
        catch (AEADBadTagException e) { if (MessageDigest.isEqual(Arrays.copyOfRange(h, 8, 8 + SLOT), k.slot)) throw new IOException("damaged file"); throw new WrongPassword(); }
    }
    /** Only the name line of a file, for lists: reads a few hundred bytes. */
    static String label(File f, Key k) throws IOException, GeneralSecurityException { try (InputStream i = new FileInputStream(f)) { return label(i, k); } }
    static String label(InputStream in, Key k) throws IOException, GeneralSecurityException {
        try (DataInputStream d = new DataInputStream(in)) {
            byte[] h = new byte[HEAD]; d.readFully(h); int l = ByteBuffer.wrap(h, HEAD - 4, 4).getInt(); if (!Arrays.equals(Arrays.copyOf(h, 8), MAGIC) || l < TAG || l > MAXLABEL + TAG) throw new IOException("damaged file");
            byte[] s = new byte[l]; d.readFully(s); return labelOf(h, s, k);
        }
    }
    /** Decrypts the whole file (out may be null: only check it). Returns "sha256 bytes". */
    static String open(Key k, String label, File in, OutputStream out) throws IOException, GeneralSecurityException {
        try (Reader r = new Reader(in, k)) {
            if (label != null && !label.equals(r.label)) throw new IOException("this is a different file than expected");
            MessageDigest md = MessageDigest.getInstance("SHA-256"); byte[] b = new byte[CHUNK]; long p = 0; int n;
            while ((n = r.read(p, b, 0, CHUNK)) > 0) { md.update(b, 0, n); if (out != null) out.write(b, 0, n); p += n; }
            if (p != r.size) throw new IOException("damaged file"); if (out != null) out.flush(); return hex(md.digest()) + " " + p;
        }
    }
    static String hex(byte[] b) { StringBuilder s = new StringBuilder(); for (byte x : b) s.append(String.format("%02x", x)); return s.toString(); }
    static byte[] unhex(String h) throws IOException {
        if (h.length() % 2 != 0) throw new IOException("bad hex"); byte[] b = new byte[h.length() / 2];
        try { for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16); } catch (NumberFormatException e) { throw new IOException("bad hex"); } return b;
    }
}
