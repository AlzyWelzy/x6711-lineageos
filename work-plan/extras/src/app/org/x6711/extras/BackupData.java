package org.x6711.extras;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import org.json.*;
/** What goes into the backup file: contacts (vCard), text messages, the call list and the settings of our features. Photos and recordings have their own switch, "Copy new files to the SD card". */
final class BackupData {
    static final String LABEL = "x6711-backup-1", END = ".x6711backup"; static final long MAX = 400L << 20;
    private static final String[] SMS = {"address", "date", "date_sent", "read", "type", "body", "subject", "service_center"}, CALL = {"number", "date", "duration", "type", "name", "presentation", "new", "is_read"};
    static volatile int done; static volatile Runnable step;   // how many rows are back, for the page
    static final class Count { int contacts, sms, calls, settings; }
    /** Requests to the helper, times and marks that only mean something on this very phone. */
    static boolean setting(String k) { return !(k.startsWith("saved_") || k.startsWith("up_") || k.startsWith("keep_") && k.contains("at") || Arrays.asList("locknow", "battinfo", "diary", "ota", "otaback", "smsop", "usbdrive", "game_first", "bypass", "lock_apps", "gameshot").contains(k)); }

    static Count save(Context c, SharedPreferences p, OutputStream out) throws IOException, JSONException {
        Count n = new Count(); ZipOutputStream z = new ZipOutputStream(out); z.putNextEntry(new ZipEntry("contacts.vcf")); n.contacts = contacts(c, z); z.closeEntry();
        z.putNextEntry(new ZipEntry("messages.json")); n.sms = rows(c, Uri.parse("content://sms"), SMS, "type IN (1,2)", z); z.closeEntry(); z.putNextEntry(new ZipEntry("calls.json")); n.calls = rows(c, CallLog.Calls.CONTENT_URI, CALL, null, z); z.closeEntry();
        JSONObject s = new JSONObject(); for (Map.Entry<String, ?> e : new TreeMap<>(p.getAll()).entrySet()) if (setting(e.getKey())) { Object v = e.getValue(); String t = v instanceof Boolean ? "b" : v instanceof Integer ? "i" : v instanceof Long ? "l" : v instanceof Float ? "f" : v instanceof String ? "s" : v instanceof Set ? "a" : null; if (t == null) continue; s.put(e.getKey(), new JSONArray().put(t).put(t.equals("a") ? new JSONArray((Set<?>) v) : t.equals("f") ? (Object) ((Float) v).doubleValue() : v)); n.settings++; }
        z.putNextEntry(new ZipEntry("settings.json")); z.write(s.toString().getBytes(StandardCharsets.UTF_8)); z.closeEntry(); z.finish(); return n; }
    private static int contacts(Context c, OutputStream o) throws IOException {
        StringBuilder keys = new StringBuilder(); int n = 0, all = 0; try (Cursor q = c.getContentResolver().query(ContactsContract.Contacts.CONTENT_URI, new String[]{ContactsContract.Contacts.LOOKUP_KEY}, null, null, null)) {
            if (q == null) throw new IOException("contacts"); while (q.moveToNext()) { String k = q.getString(0); if (k == null) continue; if (n++ > 0) keys.append(':'); keys.append(Uri.encode(k)); all++; if (n == 50) { vcards(c, keys, o); keys.setLength(0); n = 0; } } if (n > 0) vcards(c, keys, o); } return all; }
    private static void vcards(Context c, StringBuilder k, OutputStream o) throws IOException { try (InputStream i = c.getContentResolver().openInputStream(Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_MULTI_VCARD_URI, Uri.encode(k.toString())))) { if (i == null) throw new IOException("contacts"); o.write(join(new String(i.readAllBytes(), StandardCharsets.ISO_8859_1)).getBytes(StandardCharsets.ISO_8859_1)); } }   // one byte = one letter: nothing in the cards is changed
    /** Android writes one card for each account that knows the person: WhatsApp has its own copy of name and number. Such a copy goes into the card before it; a card that holds anything different stays as it is. */
    static String join(String cards) {
        List<List<String>> out = new ArrayList<>(); List<String> card = null; boolean soft = false;
        for (String l : cards.split("\r?\n")) {
            if (card == null) { if (l.equalsIgnoreCase("BEGIN:VCARD")) { card = new ArrayList<>(); soft = false; } continue; }
            if (!card.isEmpty() && (soft || l.isEmpty() || l.charAt(0) == ' ' || l.charAt(0) == '\t')) card.set(card.size() - 1, card.get(card.size() - 1) + "\r\n" + l);
            else if (l.equalsIgnoreCase("END:VCARD")) { boolean in = false; for (List<String> c : out) if (in = into(c, card)) break; if (!in) out.add(card); card = null; continue; } else card.add(l);
            String last = card.get(card.size() - 1); int p = last.indexOf(':'); soft = l.endsWith("=") && p > 0 && last.substring(0, p).toUpperCase(Locale.ROOT).contains("QUOTED-PRINTABLE"); }
        if (card != null) out.add(card);
        StringBuilder b = new StringBuilder(); for (List<String> c : out) { b.append("BEGIN:VCARD\r\n"); for (String l : c) b.append(l).append("\r\n"); b.append("END:VCARD\r\n"); } return b.toString(); }
    private static String kind(String l) { int i = 0; while (i < l.length() && l.charAt(i) != ':' && l.charAt(i) != ';') i++; return l.substring(0, i).toUpperCase(Locale.ROOT); }
    private static String value(String l) { return l.substring(l.indexOf(':') + 1).trim(); }
    /** The number without its spelling: +91 98... and 098... are the same telephone. */
    private static String number(String l) { String d = value(l).replaceAll("[^0-9*#]", ""); return d.length() > 9 ? d.substring(d.length() - 9) : d; }
    private static boolean into(List<String> c, List<String> copy) {
        Set<String> name = new HashSet<>(), tel = new HashSet<>(), kinds = new HashSet<>(), all = new HashSet<>(c); for (String l : c) { String k = kind(l); kinds.add(k); if (k.equals("FN")) name.add(value(l)); if (k.equals("TEL")) tel.add(number(l)); }
        boolean same = false, sameTel = false; List<String> more = new ArrayList<>();
        for (String l : copy) { String k = kind(l); if (k.equals("FN")) { if (!name.contains(value(l))) return false; same = true; } else if (k.equals("TEL")) { if (!tel.contains(number(l))) return false; sameTel = true; } else if (k.equals("VERSION") || k.equals("N") || all.contains(l)) continue; else if (!kinds.contains(k)) more.add(l); else if (!k.equals("PHOTO")) return false; }
        if (!same || !sameTel) return false; c.addAll(more); return true; }
    /** One row per line, so that a very long list never has to fit into the memory. */
    private static int rows(Context c, Uri u, String[] cols, String where, OutputStream o) throws IOException, JSONException {
        int n = 0; try (Cursor q = c.getContentResolver().query(u, cols, where, null, "date ASC")) { if (q == null) throw new IOException("list"); while (q.moveToNext()) { JSONObject r = new JSONObject(); for (int i = 0; i < cols.length; i++) if (!q.isNull(i)) r.put(cols[i], q.getString(i)); o.write((r + "\n").getBytes(StandardCharsets.UTF_8)); n++; } } return n; }

    /** vcf gets the contacts: the Contacts app adds them, after asking into which account. */
    static Count load(Context c, SharedPreferences p, InputStream in, OutputStream vcf) throws IOException, JSONException {
        Count n = new Count(); ZipInputStream z = new ZipInputStream(in); Set<String> seen = new HashSet<>(); long[] left = {MAX};
        for (ZipEntry e; (e = z.getNextEntry()) != null; ) { if (!seen.add(e.getName())) throw new IOException("twice"); InputStream l = new FilterInputStream(z) { @Override public int read() throws IOException { int r = super.read(); if (r >= 0) take(1); return r; } @Override public int read(byte[] b, int o, int k) throws IOException { int r = super.read(b, o, k); if (r > 0) take(r); return r; } private void take(int k) throws IOException { if ((left[0] -= k) < 0) throw new IOException("too large"); } @Override public void close() { } };
            switch (e.getName()) {
                case "contacts.vcf": { BufferedReader r = new BufferedReader(new InputStreamReader(l, StandardCharsets.UTF_8)); for (String s; (s = r.readLine()) != null; ) { if (s.equalsIgnoreCase("BEGIN:VCARD")) n.contacts++; vcf.write((s + "\r\n").getBytes(StandardCharsets.UTF_8)); } break; }
                case "messages.json": n.sms = put(c, Uri.parse("content://sms"), SMS, new String[]{"address", "date", "type", "body"}, l); break; case "calls.json": n.calls = put(c, CallLog.Calls.CONTENT_URI, CALL, new String[]{"number", "date", "duration", "type"}, l); break;
                case "settings.json": n.settings = settings(p, new JSONObject(new String(l.readAllBytes(), StandardCharsets.UTF_8))); break; default: } }
        if (!seen.contains("settings.json")) throw new IOException("incomplete"); return n; }
    /** What is there already is not added again, so that restoring twice does no harm. */
    private static int put(Context c, Uri u, String[] cols, String[] same, InputStream in) throws IOException, JSONException {
        Set<String> have = new HashSet<>(); try (Cursor q = c.getContentResolver().query(u, same, null, null, null)) { if (q == null) throw new IOException("list"); while (q.moveToNext()) { StringBuilder b = new StringBuilder(); for (int i = 0; i < same.length; i++) b.append(q.isNull(i) ? "" : q.getString(i)).append('\u0001'); have.add(b.toString()); } }
        int n = 0; BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)); List<ContentValues> l = new ArrayList<>();
        for (String s; (s = r.readLine()) != null; ) { if (s.isEmpty()) continue; JSONObject o = new JSONObject(s); StringBuilder b = new StringBuilder(); for (String k : same) b.append(o.optString(k)).append('\u0001'); if (!have.add(b.toString())) continue; ContentValues v = new ContentValues(); for (String k : cols) if (o.has(k)) v.put(k, o.getString(k)); l.add(v); if (l.size() == 100) { n += add(c, u, l); l.clear(); } }
        return n + add(c, u, l); }
    private static int add(Context c, Uri u, List<ContentValues> l) throws IOException { if (l.isEmpty()) return 0; int n = c.getContentResolver().bulkInsert(u, l.toArray(new ContentValues[0])); if (n != l.size()) throw new IOException("not stored"); done += n; Runnable r = step; if (r != null) r.run(); return n; }   // 100 at a time: the lists tell all apps about a change once, not 100 times
    /** Only names that are free or hold the same kind of value: a wrong kind would stop the app at every start. */
    static int settings(SharedPreferences p, JSONObject o) throws JSONException {
        SharedPreferences.Editor e = p.edit(); Map<String, ?> now = p.getAll(); int n = 0;
        for (Iterator<String> i = o.keys(); i.hasNext(); ) { String k = i.next(); if (!setting(k)) continue; JSONArray a = o.getJSONArray(k); String t = a.getString(0); Object h = now.get(k); if (h != null && !t.equals(h instanceof Boolean ? "b" : h instanceof Integer ? "i" : h instanceof Long ? "l" : h instanceof Float ? "f" : h instanceof String ? "s" : "a")) continue;
            switch (t) { case "b": e.putBoolean(k, a.getBoolean(1)); break; case "i": e.putInt(k, a.getInt(1)); break; case "l": e.putLong(k, a.getLong(1)); break; case "f": e.putFloat(k, (float) a.getDouble(1)); break; case "s": e.putString(k, a.getString(1)); break; case "a": { Set<String> s = new HashSet<>(); JSONArray x = a.getJSONArray(1); for (int j = 0; j < x.length(); j++) s.add(x.getString(j)); e.putStringSet(k, s); break; } default: continue; } n++; }
        e.commit(); return n; }
}
