package org.x6711.extras;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
/**
 * Where kept messages are. This app's settings are readable before the first unlock, so the messages are NOT there but in the area that Android encrypts with the owner's PIN,
 * in the folder that is never part of a backup or a move to another phone. Deleted text is overwritten. Never written to the log.
 */
final class KeepBox {
    static final class Msg { long id, at; String pkg = "", chat = "", who = "", body = ""; }
    private final Context c; private SQLiteDatabase db;
    KeepBox(Context c) { this.c = c; }
    File dir() { return ((Context) H.call(c, "createCredentialProtectedStorageContext")).getNoBackupFilesDir(); }
    File file() { return new File(dir(), "kept.db"); } private File picks() { return new File(dir(), "important.txt"); }
    private SQLiteDatabase open() {
        if (db != null) return db; SQLiteDatabase d = SQLiteDatabase.openDatabase(file(), new SQLiteDatabase.OpenParams.Builder().addOpenFlags(SQLiteDatabase.CREATE_IF_NECESSARY).setJournalMode("TRUNCATE").setSynchronousMode("NORMAL").build());
        try { try (Cursor q = d.rawQuery("PRAGMA secure_delete=ON", null)) { q.moveToFirst(); } d.execSQL("CREATE TABLE IF NOT EXISTS m(id INTEGER PRIMARY KEY AUTOINCREMENT, h INTEGER UNIQUE, pkg TEXT, chat TEXT, who TEXT, body TEXT, at INTEGER, got INTEGER)"); } catch (RuntimeException e) { d.close(); throw e; } return db = d; }
    synchronized void add(List<Msg> l, long now) {
        SQLiteDatabase d = open(); d.beginTransaction(); try {
            SQLiteStatement s = d.compileStatement("INSERT OR IGNORE INTO m(h,pkg,chat,who,body,at,got) VALUES(?,?,?,?,?,?,?)");
            for (Msg m : l) { s.bindLong(1, KeepLogic.number(m.pkg, m.who, m.at, m.body)); s.bindString(2, m.pkg); s.bindString(3, m.chat); s.bindString(4, m.who); s.bindString(5, m.body); s.bindLong(6, m.at); s.bindLong(7, now); s.executeInsert(); } s.close();
            d.execSQL("DELETE FROM m WHERE id <= (SELECT id FROM m ORDER BY id DESC LIMIT 1 OFFSET " + KeepLogic.ROWS + ")"); d.setTransactionSuccessful(); } finally { d.endTransaction(); } }
    /** After the chosen days a message goes. A time from a wrong clock in the future starts to count now. */
    synchronized void expire(int days, long now) { if (!file().exists()) return; SQLiteDatabase d = open(); d.execSQL("UPDATE m SET got=" + now + " WHERE got>" + (now + KeepLogic.DAY)); d.execSQL("DELETE FROM m WHERE got<=" + (now - days * KeepLogic.DAY)); }
    synchronized void without(Collection<String> pkgs) { if (pkgs.isEmpty() || !file().exists()) return; for (String p : pkgs) open().execSQL("DELETE FROM m WHERE pkg=?", new Object[]{p}); }
    /** The text goes at once; its number stays until the end of its time, or the next notification of the chat would bring it back. */
    synchronized void erase(long id) { open().execSQL("UPDATE m SET pkg='',chat='',who='',body='' WHERE id=?", new Object[]{id}); }
    synchronized List<Msg> page(String typed, int n, int days, long now) {
        List<Msg> r = new ArrayList<>(); if (!file().exists()) return r; String t = "%" + typed.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        try (Cursor q = open().rawQuery("SELECT id,pkg,chat,who,body,at FROM m WHERE body<>'' AND got>" + (now - days * KeepLogic.DAY) + " AND (body LIKE ? ESCAPE '\\' OR who LIKE ? ESCAPE '\\' OR chat LIKE ? ESCAPE '\\') ORDER BY at DESC,id DESC LIMIT " + n, new String[]{t, t, t})) {
            while (q.moveToNext()) { Msg m = new Msg(); m.id = q.getLong(0); m.pkg = q.getString(1); m.chat = q.getString(2); m.who = q.getString(3); m.body = q.getString(4); m.at = q.getLong(5); r.add(m); } } return r; }
    synchronized long count() { return file().exists() ? android.database.DatabaseUtils.longForQuery(open(), "SELECT count(*) FROM m WHERE body<>''", null) : 0; }
    synchronized void wipe() { if (db != null) { SQLiteDatabase d = db; db = null; d.close(); } File f = file(); if (f.exists() && !SQLiteDatabase.deleteDatabase(f) && f.exists()) throw new IllegalStateException("not deleted"); }

    /** Chosen people and words: names, so they are kept here too. One line each, "p name" or "w word". */
    synchronized List<String> picks(char kind) { List<String> r = new ArrayList<>(); try { if (picks().exists()) for (String s : new String(Files.readAllBytes(picks().toPath()), StandardCharsets.UTF_8).split("\n")) if (s.length() > 2 && s.charAt(0) == kind) r.add(s.substring(2)); } catch (IOException e) { throw new IllegalStateException("not read"); } return r; }
    synchronized void picks(List<String> people, List<String> words) {
        StringBuilder b = new StringBuilder(); for (String s : people) b.append("p ").append(s).append('\n'); for (String s : words) b.append("w ").append(s).append('\n'); File t = new File(dir(), "important.tmp");
        try (FileOutputStream o = new FileOutputStream(t)) { o.write(b.toString().getBytes(StandardCharsets.UTF_8)); o.getFD().sync(); } catch (IOException e) { throw new IllegalStateException("not saved"); } if (!t.renameTo(picks())) throw new IllegalStateException("not saved"); }
}
