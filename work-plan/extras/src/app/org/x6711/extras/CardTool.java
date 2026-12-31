package org.x6711.extras;
import java.io.*;
import java.nio.file.*;
/** Command line side of the card features. The root helper starts it with app_process; on a computer it runs with plain java. */
public final class CardTool {
    public static void main(String[] a) {
        int rc = 1;
        try { rc = run(a); } catch (Throwable e) { System.err.println("cardtool: " + (a.length > 0 ? a[0] + ": " : "") + e.getMessage()); }
        System.out.flush(); System.exit(rc);
    }
    static CardBox.Key key(String f) throws IOException { return CardBox.Key.parse(new String(Files.readAllBytes(Paths.get(f)), "US-ASCII")); }
    static int run(String[] a) throws Exception {
        switch (a.length == 0 ? "" : a[0]) {
            case "seal": {   // seal KEYFILE LABEL OUT < data ; prints "sha256 bytes sha256-of-the-locked-file"
                java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
                try (FileOutputStream f = new FileOutputStream(a[3])) { String r = CardBox.seal(key(a[1]), a[2], new FileInputStream(FileDescriptor.in), new java.security.DigestOutputStream(f, md)); f.getFD().sync(); System.out.println(r + " " + CardBox.hex(md.digest())); } return 0; }
            case "open":     // open KEYFILE LABEL IN > data ; result code 0 only when every byte was genuine
                CardBox.open(key(a[1]), a[2], new File(a[3]), new FileOutputStream(FileDescriptor.out)); return 0;
            case "check": System.out.println(CardBox.open(key(a[1]), a[2], new File(a[3]), null)); return 0;
            case "newkey": { // newkey KEYFILE < password (tests)
                String p = new BufferedReader(new InputStreamReader(System.in, "UTF-8")).readLine(); Files.write(Paths.get(a[1]), CardBox.create(p.toCharArray()).hex().getBytes("US-ASCII")); return 0; }
            case "unlock": { // unlock ANYLOCKEDFILE KEYFILE < password (computer use)
                String p = new BufferedReader(new InputStreamReader(System.in, "UTF-8")).readLine(); Files.write(Paths.get(a[2]), CardBox.unlock(p.toCharArray(), CardBox.slotOf(new File(a[1]))).hex().getBytes("US-ASCII")); return 0; }
            case "extract": { // extract ANYLOCKEDFILE FOLDER < password (computer use): writes the file with its real name, never over an existing one
                String p = new BufferedReader(new InputStreamReader(System.in, "UTF-8")).readLine(); File in = new File(a[1]); CardBox.Key k = CardBox.unlock(p.toCharArray(), CardBox.slotOf(in));
                String n; try (CardBox.Reader r = new CardBox.Reader(in, k)) { n = r.label.split("\n", 2)[0]; } File o = new File(a[2], n.replaceAll("[/\\\\:*?\"<>|\\p{Cntrl}]", "_"));
                if (!o.createNewFile()) throw new IOException(o.getName() + " already exists"); try (FileOutputStream f = new FileOutputStream(o)) { CardBox.open(k, null, in, f); } catch (Exception e) { o.delete(); throw e; } System.out.println(o); return 0; }
            case "probe": return CardProbe.main(a);      // probe DEVICE UNDOFILE FLUSHCOMMAND...
            case "undo": return CardProbe.undo(a);       // undo DEVICE UNDOFILE
            case "iops": return CardProbe.iops(a);       // iops DEVICE TESTFILE
            default: System.err.println("cardtool: unknown command"); return 2;
        }
    }
}
