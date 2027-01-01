package org.x6711.extras;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
/**
 * Small web server for "Open the card on a computer". Plain Java. It listens on the Wi-Fi address only, answers only devices of the same network,
 * and lets in exactly one browser per code. It can list, show, download and (if allowed) add files. It can never change or delete one.
 */
final class CardShare implements Closeable {
    static final int MAXHEAD = 16384, TRIES = 5; static final long KEEPFREE = 512L << 20;
    final InetAddress addr; final int prefix; final Map<String, File> roots; final boolean writable; final Runnable locked; final ServerSocket ss; final ExecutorService pool;
    private String code, token; private int wrong; volatile long lastUse = System.nanoTime(); volatile boolean closed; private final Set<Socket> open = ConcurrentHashMap.newKeySet();
    static final SecureRandom RND = new SecureRandom();

    CardShare(InetAddress a, int prefixLength, int port, Map<String, File> r, boolean w, Runnable onLocked) throws IOException {
        if (a.isAnyLocalAddress()) throw new IOException("needs one address"); addr = a; prefix = prefixLength; roots = new LinkedHashMap<>(); for (Map.Entry<String, File> e : r.entrySet()) roots.put(e.getKey(), e.getValue().getCanonicalFile());
        writable = w; locked = onLocked; ss = new ServerSocket(); ss.setReuseAddress(true); ss.bind(new InetSocketAddress(a, port), 16);
        pool = new ThreadPoolExecutor(0, 8, 20, TimeUnit.SECONDS, new SynchronousQueue<>()); Thread t = new Thread(this::loop, "card-share"); t.setDaemon(true); t.start();
    }
    String url() { return "http://" + host(); }
    String host() { return addr.getHostAddress() + ":" + ss.getLocalPort(); }
    /** A new code also signs out the browser that used the last one, and ends what it is copying right now. */
    String newCode() { String n; synchronized (this) { n = code = String.format(Locale.ROOT, "%06d", RND.nextInt(1_000_000)); token = null; wrong = 0; } hangUp(); return n; }
    private void hangUp() { for (Socket s : open) try { s.close(); } catch (IOException | RuntimeException e) { /* already closed */ } }
    synchronized boolean connected() { return token != null; }
    @Override public void close() { closed = true; try { ss.close(); } catch (IOException e) { /* already closed */ } hangUp(); pool.shutdownNow(); }

    static boolean sameNet(InetAddress x, InetAddress y, int bits) {
        byte[] a = x.getAddress(), b = y.getAddress(); if (a.length != b.length) return false;
        for (int i = 0; i < a.length && bits > 0; i++, bits -= 8) { int m = bits >= 8 ? 255 : 255 << 8 - bits & 255; if ((a[i] & m) != (b[i] & m)) return false; } return true;
    }
    private void loop() {
        while (!closed) { Socket s = null;
            try { s = ss.accept(); if (!sameNet(addr, s.getInetAddress(), prefix)) { s.close(); continue; } s.setSoTimeout(30_000); final Socket c = s; pool.execute(() -> serve(c)); }
            catch (IOException | RejectedExecutionException e) { if (s != null) try { s.close(); } catch (IOException x) { /* gone */ } if (ss.isClosed()) return; } }
    }
    static final class Err extends IOException { final int st; boolean lock; Err(int s, String m) { super(m); st = s; } }
    private void serve(Socket s) {
        open.add(s); if (closed) { hangUp(); return; }   // stopped between accepting and here
        try (Socket c = s; InputStream in = new BufferedInputStream(c.getInputStream()); OutputStream out = new BufferedOutputStream(c.getOutputStream(), 1 << 16)) {
            try { handle(in, out); } catch (Err e) { try { page(out, e.st, "<p>" + esc(e.getMessage()) + "</p><p><a href=\"/\">Back</a></p>", ""); out.flush(); } finally { if (e.lock && locked != null) locked.run(); } }   // the answer first: locking ends this connection too
            out.flush();
        } catch (IOException | RuntimeException e) { /* the browser went away */ } finally { open.remove(s); }
    }
    private void handle(InputStream in, OutputStream out) throws IOException {
        ByteArrayOutputStream hb = new ByteArrayOutputStream(); int k = 0, x;
        while (k < 4) { x = in.read(); if (x < 0) return; hb.write(x); if (hb.size() > MAXHEAD) throw new Err(431, "Request too long"); k = x == (k % 2 == 0 ? '\r' : '\n') ? k + 1 : x == '\r' ? 1 : 0; }
        String[] l = new String(hb.toByteArray(), StandardCharsets.ISO_8859_1).split("\r\n"); String[] q = l[0].split(" "); if (q.length != 3 || !q[2].startsWith("HTTP/1.")) throw new Err(400, "Bad request");
        Map<String, String> h = new HashMap<>(); for (int i = 1; i < l.length; i++) { int c = l[i].indexOf(':'); if (c > 0) h.put(l[i].substring(0, c).trim().toLowerCase(Locale.ROOT), l[i].substring(c + 1).trim()); }
        if (!host().equals(h.get("host"))) throw new Err(421, "Wrong address");   // stops web pages that point their own name at this phone
        String o = h.get("origin"); if (o != null && !o.equals(url())) throw new Err(403, "Not allowed");
        String path = q[1]; int qm = path.indexOf('?'); if (qm >= 0) path = path.substring(0, qm); boolean get = q[0].equals("GET");
        if (q[0].equals("POST") && path.equals("/login")) { login(in, h, out); return; }
        if (!allowed(h.get("cookie"))) { if (get && path.equals("/")) { page(out, 200, LOGIN, ""); return; } throw new Err(403, "Enter the code first"); }
        lastUse = System.nanoTime();
        if (get && path.equals("/")) { StringBuilder b = new StringBuilder("<ul>"); for (String r : roots.keySet()) b.append("<li><a href=\"/f/").append(url(r)).append("/\">").append(esc(r)).append("</a></li>"); page(out, 200, b + "</ul>", ""); return; }
        if (path.length() < 4) throw new Err(404, "Not found"); String kind = path.substring(0, 3); String[] rel = new String[1]; File f = find(path.substring(3), rel);
        if (get && kind.equals("/f/")) { if (!f.isDirectory()) throw new Err(404, "Not found"); list(f, rel[0], out); }
        else if (get && kind.equals("/d/")) { if (!f.isFile()) throw new Err(404, "Not found"); send(f, h.get("range"), out); }
        else if (get && kind.equals("/z/")) { if (!f.isDirectory()) throw new Err(404, "Not found"); zip(f, out); }
        else if (q[0].equals("PUT") && kind.equals("/u/")) upload(f, h, in, out);
        else throw new Err(405, "Not allowed");
    }
    private synchronized boolean allowed(String cookie) {
        if (token == null || cookie == null) return false; boolean ok = false; for (String c : cookie.split(";")) if (c.trim().startsWith("x67=")) ok |= MessageDigest.isEqual(c.trim().substring(4).getBytes(StandardCharsets.US_ASCII), token.getBytes(StandardCharsets.US_ASCII)); return ok;
    }
    private void login(InputStream in, Map<String, String> h, OutputStream out) throws IOException {
        int n = (int) Math.min(64, length(h)); byte[] b = new byte[n]; if (CardBox.fill(in, b) != n) return; String s = new String(b, StandardCharsets.US_ASCII).replaceAll("[^0-9]", ""); String t = null; boolean lock = false;
        synchronized (this) {
            if (code != null && MessageDigest.isEqual(s.getBytes(StandardCharsets.US_ASCII), code.getBytes(StandardCharsets.US_ASCII))) { byte[] r = new byte[16]; RND.nextBytes(r); token = t = CardBox.hex(r); code = null; lastUse = System.nanoTime(); }
            else if (code != null && ++wrong >= TRIES) { code = null; lock = true; }
        }
        if (t != null) { head(out, 303, "Location: /\r\nSet-Cookie: x67=" + t + "; HttpOnly; SameSite=Strict; Path=/\r\nContent-Length: 0\r\n"); return; }
        Err e = new Err(403, lock ? "Too many wrong codes. Make a new code on the phone." : "Wrong code"); e.lock = lock; throw e;
    }
    static long length(Map<String, String> h) throws Err { try { long n = Long.parseLong(h.getOrDefault("content-length", "-1")); if (n >= 0 && h.get("transfer-encoding") == null) return n; } catch (NumberFormatException e) { /* below */ } throw new Err(411, "Size missing"); }

    /** Turns "SD%20card/DCIM/a.jpg" into a file and proves that it is inside the shared folder. */
    private File find(String p, String[] rel) throws IOException {
        String[] s = p.split("/"); File root = null, f = null; StringBuilder r = new StringBuilder();
        for (int i = 0; i < s.length; i++) { String n = dec(s[i]);
            if (i == 0) { f = root = roots.get(n); if (f == null) throw new Err(404, "Not found"); r.append(n); continue; }
            if (n.isEmpty()) continue; if (!visible(n, i == 1) || n.indexOf('/') >= 0 || n.indexOf('\\') >= 0 || n.indexOf(0) >= 0) throw new Err(404, "Not found"); f = new File(f, n); r.append('/').append(n); }
        if (f == null) throw new Err(404, "Not found"); String c = f.getCanonicalPath(), b = root.getPath(); if (!c.equals(b) && !c.startsWith(b + "/")) throw new Err(404, "Not found");
        rel[0] = r.toString(); return f;
    }
    /** Some file systems open "Android" also as "Android." or with invisible letters added. */
    static boolean visible(String n, boolean top) { return !n.startsWith(".") && !(top && n.replaceAll("[^\\p{L}\\p{N}]", "").equalsIgnoreCase("Android")); }
    private void list(File d, String rel, OutputStream out) throws IOException {
        File[] a = d.listFiles(); if (a == null) throw new Err(404, "This folder cannot be read"); Arrays.sort(a, (x, y) -> x.isDirectory() != y.isDirectory() ? (x.isDirectory() ? -1 : 1) : x.getName().compareToIgnoreCase(y.getName()));
        StringBuilder u = new StringBuilder(); for (String s : rel.split("/")) u.append(url(s)).append('/'); boolean top = rel.indexOf('/') < 0;
        StringBuilder b = new StringBuilder("<p><b>" + esc(rel) + "</b> <a href=\"/\">All folders</a> <a href=\"/z/" + u + "\">Download this folder</a></p>"); String no = unread; if (no != null) b.append("<p>The last folder download stopped, because the phone could not read \"").append(esc(no)).append("\". Copy the other files one by one.</p>");
        if (writable) b.append("<p id=u data-to=\"/u/").append(u).append("\"><input type=file id=i multiple> <button onclick=up()>Copy to this folder</button> <span id=s></span></p>").append(JS);
        b.append("<ul>"); if (!top) b.append("<li><a href=\"../\">Back</a></li>");
        for (File f : a) { String n = f.getName(); if (!visible(n, top)) continue; b.append("<li><a href=\"").append(f.isDirectory() ? "/f/" : "/d/").append(u).append(url(n)).append(f.isDirectory() ? "/" : "").append("\">").append(esc(n)).append("</a> <small>").append(f.isDirectory() ? "folder" : size(f.length())).append("</small></li>"); }
        page(out, 200, b + "</ul>", "script-src 'unsafe-inline';");
    }
    private void send(File f, String range, OutputStream out) throws IOException {
        long n = f.length(), a = 0, b = n - 1; int st = 200;
        if (range != null && range.matches("bytes=(\\d{1,18}-\\d{0,18}|-\\d{1,18})")) { String[] r = range.substring(6).split("-", 2);
            if (r[0].isEmpty()) a = Math.max(0, n - Long.parseLong(r[1])); else { a = Long.parseLong(r[0]); if (!r[1].isEmpty()) b = Math.min(b, Long.parseLong(r[1])); } if (a > b) throw new Err(416, "Bad range"); st = 206; }
        String t = TYPES.getOrDefault(f.getName().substring(f.getName().lastIndexOf('.') + 1).toLowerCase(Locale.ROOT), "application/octet-stream");
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            head(out, st, "Content-Type: " + t + "\r\nContent-Length: " + (b - a + 1) + "\r\nAccept-Ranges: bytes\r\n" + (st == 206 ? "Content-Range: bytes " + a + "-" + b + "/" + n + "\r\n" : "") + "Content-Security-Policy: sandbox allow-same-origin\r\nContent-Disposition: " + (t.startsWith("app") ? "attachment" : "inline") + "; filename*=UTF-8''" + url(f.getName()) + "\r\n");
            r.seek(a); byte[] d = new byte[1 << 16]; long left = b - a + 1; int k; while (left > 0 && (k = r.read(d, 0, (int) Math.min(d.length, left))) > 0) { out.write(d, 0, k); left -= k; lastUse = System.nanoTime(); }
        }
    }
    private void zip(File d, OutputStream out) throws IOException {
        head(out, 200, "Content-Type: application/zip\r\nContent-Disposition: attachment; filename*=UTF-8''" + url(d.getName()) + ".zip\r\nTransfer-Encoding: chunked\r\n"); Chunks c = new Chunks(out); BufferedOutputStream w = new BufferedOutputStream(c, 1 << 16); ZipOutputStream z = new ZipOutputStream(w, StandardCharsets.UTF_8); z.setLevel(0); boolean top = roots.containsValue(d); String[] at = {null};
        try { add(z, d, "", top, at); z.finish(); w.flush(); c.end(); unread = null; } catch (IOException e) { if (at[0] != null) unread = d.getName() + "/" + at[0]; throw e; }
    }
    private volatile String unread;   // where the last folder download stopped because the phone could not read on
    /** The size of a zip is not known before. In pieces with an end mark the browser notices when something broke off; without them it calls half a zip complete. */
    private static final class Chunks extends OutputStream {
        private final OutputStream o; Chunks(OutputStream x) { o = x; }
        @Override public void write(int b) throws IOException { write(new byte[]{(byte) b}, 0, 1); }
        @Override public void write(byte[] b, int a, int n) throws IOException { if (n == 0) return; o.write((Integer.toHexString(n) + "\r\n").getBytes(StandardCharsets.US_ASCII)); o.write(b, a, n); o.write('\r'); o.write('\n'); }
        void end() throws IOException { o.write("0\r\n\r\n".getBytes(StandardCharsets.US_ASCII)); }
    }
    /** now[0] = what is being read at this moment, null while sending. */
    private void add(ZipOutputStream z, File d, String at, boolean top, String[] now) throws IOException {
        now[0] = at; File[] a = d.listFiles(); if (a == null) throw new IOException("cannot be read"); byte[] b = new byte[1 << 16]; int k;
        for (File f : a) { if (!visible(f.getName(), top) || java.nio.file.Files.isSymbolicLink(f.toPath())) continue; if (f.isDirectory()) { add(z, f, at + f.getName() + "/", false, now); continue; }
            now[0] = at + f.getName(); try (InputStream i = new FileInputStream(f)) { ZipEntry e = new ZipEntry(at + f.getName()); e.setTime(f.lastModified()); now[0] = null; z.putNextEntry(e); while (true) { now[0] = at + f.getName(); k = i.read(b); now[0] = null; if (k <= 0) break; z.write(b, 0, k); lastUse = System.nanoTime(); } z.closeEntry(); } }
    }
    /** Never replaces a file: a second "a.jpg" becomes "a (1).jpg". The name appears only when every byte has arrived. */
    private void upload(File f, Map<String, String> h, InputStream in, OutputStream out) throws IOException {
        if (!writable) throw new Err(403, "Adding files is switched off"); long n = length(h); File d = f.getParentFile(); if (d == null || !d.isDirectory() || roots.containsValue(f)) throw new Err(404, "Not found");
        if (d.getUsableSpace() < n + KEEPFREE) throw new Err(507, "Not enough free space"); if (!f.getName().equals(f.getName().replaceAll("[\\\\:*?\"<>|\\p{Cntrl}]", "_"))) throw new Err(400, "This name cannot be used");
        File t = CardMover.part("upload", d); boolean ok = false;
        try {
            try (FileOutputStream o = new FileOutputStream(t)) { byte[] b = new byte[1 << 16]; long left = n; int k; while (left > 0 && (k = in.read(b, 0, (int) Math.min(b.length, left))) > 0) { o.write(b, 0, k); left -= k; lastUse = System.nanoTime(); } if (left > 0) throw new Err(400, "The copy was interrupted"); o.getFD().sync(); }
            synchronized (this) { File g = free(f); if (!t.renameTo(g)) throw new Err(500, "Could not save"); ok = true; f = g; }
        } finally { CardMover.end(t, ok); }
        byte[] r = f.getName().getBytes(StandardCharsets.UTF_8); head(out, 201, "Content-Type: text/plain; charset=utf-8\r\nContent-Length: " + r.length + "\r\n"); out.write(r);
    }
    static File free(File f) { String n = f.getName(); int d = n.lastIndexOf('.'); String a = d > 0 ? n.substring(0, d) : n, e = d > 0 ? n.substring(d) : ""; File g = f; for (int i = 1; g.exists(); i++) g = new File(f.getParentFile(), a + " (" + i + ")" + e); return g; }

    /** Not "no-referrer": with that a browser sends "Origin: null" along with the code, and the check in handle() refuses it. */
    static void head(OutputStream o, int st, String h) throws IOException { o.write(("HTTP/1.1 " + st + " X\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: same-origin\r\n" + h + "\r\n").getBytes(StandardCharsets.ISO_8859_1)); }
    static void page(OutputStream o, int st, String body, String csp) throws IOException {
        byte[] b = ("<!doctype html><meta charset=utf-8><meta name=viewport content=\"width=device-width\"><title>Phone files</title><style>body{font:16px sans-serif;max-width:50em;margin:2em auto;padding:0 1em;color-scheme:light dark}li{padding:.3em 0;list-style:none;overflow-wrap:anywhere}ul{padding:0}input,button{font:inherit}</style>" + body).getBytes(StandardCharsets.UTF_8);
        head(o, st, "Content-Type: text/html; charset=utf-8\r\nContent-Length: " + b.length + "\r\nContent-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; connect-src 'self'; form-action 'self'; frame-ancestors 'none'; " + csp + "\r\n"); o.write(b);
    }
    static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;"); }
    static String url(String s) { try { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (UnsupportedEncodingException e) { throw new RuntimeException(e); } }
    static String dec(String s) throws Err { try { return URLDecoder.decode(s.replace("+", "%2B"), "UTF-8"); } catch (Exception e) { throw new Err(400, "Bad name"); } }
    static String size(long n) { return n < 1 << 20 ? (n + 1023) / 1024 + " KB" : n < 1L << 30 ? (n >> 20) + " MB" : String.format(Locale.ROOT, "%.1f GB", n / 1073741824.0); }
    static final String LOGIN = "<h1>Phone files</h1><form method=post action=/login><p>Code shown on the phone:</p><p><input name=c inputmode=numeric autocomplete=off autofocus maxlength=7> <button>Open</button></p></form>";
    static final String JS = "<script>async function up(){const no=[];for(const f of i.files){s.textContent=f.name+' ...';try{const r=await fetch(u.dataset.to+encodeURIComponent(f.name),{method:'PUT',body:f});if(r.ok)continue}catch(e){}no.push(f.name)}if(no.length)s.textContent='Not copied: '+no.join(', ')+(no.length<i.files.length?'. The others are copied.':'');else location.reload()}</script>";
    static final Map<String, String> TYPES = new HashMap<>();
    static { String[] t = {"jpg", "image/jpeg", "jpeg", "image/jpeg", "png", "image/png", "webp", "image/webp", "gif", "image/gif", "mp4", "video/mp4", "webm", "video/webm", "mp3", "audio/mpeg", "m4a", "audio/mp4", "ogg", "audio/ogg", "wav", "audio/wav"}; for (int i = 0; i < t.length; i += 2) TYPES.put(t[i], t[i + 1]); }
}
