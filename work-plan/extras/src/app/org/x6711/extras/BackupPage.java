package org.x6711.extras;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.os.storage.*;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.text.DateFormat;
import java.util.*;
/** Settings > System > Backup to a file: one button puts contacts, messages, the call list and the settings of our features into one file with a password. Nothing leaves the phone. */
public class BackupPage extends Activity {
    static final String[] NEED = {Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG, Manifest.permission.READ_SMS};
    private Ui ui; private App app; private static String busy, last = ""; private static BackupPage shown; static int rounds = CardBox.ROUNDS; static long wait = 15000;
    @Override protected void onCreate(Bundle b) { super.onCreate(b); app = App.of(this); if (app.prefs == null || app.features == null) { finish(); return; } getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE); ui = new Ui(this, getString(R.string.bak_t)); ui.list(null, null);
        List<String> l = new ArrayList<>(); for (String s : NEED) if (checkSelfPermission(s) != PackageManager.PERMISSION_GRANTED) l.add(s); if (b == null && !l.isEmpty()) requestPermissions(l.toArray(new String[0]), 1); }
    @Override protected void onStart() { super.onStart(); shown = this; if (ui != null) draw(); }
    @Override protected void onStop() { super.onStop(); if (shown == this) shown = null; }
    /** The SD card when there is one, otherwise the phone. */
    static File folder(Context c) { for (StorageVolume v : c.getSystemService(StorageManager.class).getStorageVolumes()) if (v.isRemovable() && Environment.MEDIA_MOUNTED.equals(v.getState()) && v.getDirectory() != null) return new File(v.getDirectory(), "X6711/Backup"); return phone(); }
    private static File phone() { return new File(Environment.getExternalStorageDirectory(), "Documents/X6711 Backup"); }
    static List<File> files(Context c) { List<File> l = new ArrayList<>(); for (File d : new LinkedHashSet<>(Arrays.asList(folder(c), phone()))) { File[] a = d.listFiles((x, n) -> n.endsWith(BackupData.END)); if (a != null) l.addAll(Arrays.asList(a)); } l.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified())); return l; }
    private void draw() {
        if (isDestroyed()) return; boolean card = !folder(this).equals(phone()); List<Ui.Item> l = new ArrayList<>(); if (busy != null) l.add(Ui.row(busy, "Leave the phone on until it is finished", null)); else if (!last.isEmpty()) l.add(Ui.row(last, null, null));
        if (busy == null && !app.prefs.getString("saved_vcf", "").isEmpty()) l.add(Ui.row("Add the restored contacts", "Tap to finish this in the Contacts app. The list stays here for 30 minutes.", () -> open()));
        l.add(Ui.row("What is saved", "Contacts, text messages, the call list and the settings of this system's own features, with routines and games. Not pictures inside messages, not the data of apps, and not which apps are locked.", null)); l.add(Ui.row("Where", card ? "On the SD card, in X6711/Backup" : "On this phone, in Documents/X6711 Backup. Copy the file to a computer or put in an SD card: a lost phone takes this file with it.", null));
        List<File> f = files(this); if (!f.isEmpty()) { l.add(Ui.header("Restore")); for (File x : f.subList(0, Math.min(10, f.size()))) l.add(Ui.row(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(x.lastModified())), Math.max(1, x.length() / 1000) + " KB", busy != null ? null : () -> ask(false, x))); }
        l.add(Ui.note("Photos, videos and recordings: switch on Storage > Copy new files to the SD card.")); ui.show(l, ""); ui.foot("Save now", busy != null ? null : () -> ask(true, null)); }
    private EditText field(String h) { EditText e = new EditText(this); e.setHint(h); e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD); e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO); return e; }
    private void ask(boolean save, File f) {
        LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL); int d = ui.px(24); v.setPadding(d, 0, d, 0); EditText a = field("Password"), b = field("Password again"); v.addView(a); if (save) v.addView(b);
        CheckBox see = new CheckBox(this); see.setText("Show password"); see.setOnCheckedChangeListener((w, on) -> { for (EditText e : new EditText[]{a, b}) { int n = e.getSelectionEnd(); e.setTransformationMethod(on ? null : android.text.method.PasswordTransformationMethod.getInstance()); e.setSelection(Math.max(0, n)); } }); v.addView(see);
        AlertDialog x = new AlertDialog.Builder(this).setTitle(save ? "Choose a password" : "Password of this backup").setMessage(save ? "You need it to restore. Nobody can read the file without it, and nobody can find it out for you." : "Messages, calls, contacts and routines that are missing are added. Nothing is deleted. The feature settings are replaced.").setView(v).setNegativeButton("Cancel", null).setPositiveButton(save ? "Save" : "Restore", null).create(); x.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE); x.show();
        x.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(w -> { String p = a.getText().toString(); if (save && p.length() < 6) { a.setError("At least 6 characters"); return; } if (save && !p.equals(b.getText().toString())) { b.setError("Not the same"); return; } if (p.isEmpty()) return; x.dismiss(); if (save) save(app, p.toCharArray()); else restore(app, f, p.toCharArray()); }); }
    private static void say(App c, String b, String l) { c.features.h.post(() -> { busy = b; last = l; if (shown != null) shown.draw(); }); }
    /** After a start of this app: nothing readable stays behind when it was stopped in the middle, and the right to write messages is given back. */
    static void started(App c) {
        if (busy != null) return; for (String n : new String[]{"backup.tmp", "restore.tmp", "restore.vcf"}) new File(c.getCacheDir(), n).delete(); if (!c.prefs.getString("smsop", "0").equals("0")) c.prefs.edit().putString("smsop", "0").commit();
        String u = c.prefs.getString("saved_vcf", ""); if (!u.isEmpty()) gone(c, Uri.parse(u)); }
    private static void gone(App c, Uri u) { Features.safe("restored contacts", () -> c.getContentResolver().delete(u, null, null)); c.prefs.edit().remove("saved_vcf").commit(); if (shown != null) shown.draw(); }
    static boolean working() { return busy != null; } static String result() { return last; }

    static void save(App c, char[] pw) { if (busy != null) return; busy = "Saving"; if (shown != null) shown.draw(); new Thread(() -> { String r; File t = null; try {
            File d = folder(c); if (!d.isDirectory() && !d.mkdirs()) throw new IOException("folder"); File[] half = d.listFiles((x, k) -> k.endsWith(BackupData.END + ".part")); if (half != null) for (File x : half) x.delete(); File f = new File(d, new java.text.SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.ROOT).format(new Date()) + BackupData.END); t = new File(d, f.getName() + ".part"); File plain = new File(c.getCacheDir(), "backup.tmp"); BackupData.Count n; allow(c);
            try { try (OutputStream o = new BufferedOutputStream(new FileOutputStream(plain))) { n = BackupData.save(c, c.prefs, o); } byte[] m = new byte[32]; CardBox.RND.nextBytes(m); CardBox.Key k = CardBox.wrap(pw, m, rounds);
                try (InputStream i = new BufferedInputStream(new FileInputStream(plain)); FileOutputStream o = new FileOutputStream(t)) { CardBox.seal(k, BackupData.LABEL, i, o); o.getFD().sync(); } CardBox.open(CardBox.unlock(pw, CardBox.slotOf(t)), null, t, OutputStream.nullOutputStream()); } finally { plain.delete(); }   // read once more: a card can lose data without an error
            if (!t.renameTo(f)) throw new IOException("name"); r = "Saved: " + words(n); } catch (Exception e) { Log.w(Features.TAG, "backup", e); if (t != null) t.delete(); r = "The backup was not saved. Is there enough room, and are contacts, messages and calls allowed for this app?"; } finally { Arrays.fill(pw, '0'); } back(c); say(c, null, r); }, "backup").start(); }
    /** The root helper gives the right to see and write all messages, until it is taken back. Without it Android shows an empty list instead of an error, and a backup without messages would look fine. */
    private static void allow(App c) throws IOException {
        c.features.askRoot("smsop"); AppOpsManager a = c.getSystemService(AppOpsManager.class); for (long t = 0; ; t += 250) { if (right(c) && a.unsafeCheckOpNoThrow("android:write_sms", android.os.Process.myUid(), c.getPackageName()) == AppOpsManager.MODE_ALLOWED) return; if (t >= wait) throw new IOException("no right to read messages"); SystemClock.sleep(250); } }
    static boolean right(Context c) { return c.getSystemService(AppOpsManager.class).unsafeCheckOpNoThrow("android:read_restricted_messages", android.os.Process.myUid(), c.getPackageName()) == AppOpsManager.MODE_ALLOWED; }
    /** The job is over only when the right is really gone: otherwise it could be taken away in the middle of the next one. */
    private static void back(App c) { c.features.h.post(() -> c.prefs.edit().putString("smsop", "0").commit()); for (long t = 0; t < wait && right(c); t += 250) SystemClock.sleep(250); }
    static String words(BackupData.Count n) { return n.contacts + " contacts, " + n.sms + " messages, " + n.calls + " calls, " + n.settings + " settings"; }
    static void restore(App c, File f, char[] pw) { if (busy != null) return; busy = "Restoring"; if (shown != null) shown.draw(); new Thread(() -> { String r, more = ""; BackupData.Count n = new BackupData.Count(); File plain = new File(c.getCacheDir(), "restore.tmp"), v = new File(c.getCacheDir(), "restore.vcf"); try {
            CardBox.Key k = CardBox.unlock(pw, CardBox.slotOf(f)); try (OutputStream o = new BufferedOutputStream(new FileOutputStream(plain))) { CardBox.open(k, BackupData.LABEL, f, o); } allow(c);
            BackupData.done = 0; BackupData.step = () -> c.features.h.post(() -> { if (busy == null) return; busy = "Restoring: " + BackupData.done + " messages and calls"; if (shown != null) shown.draw(); });
            try (InputStream i = new BufferedInputStream(new FileInputStream(plain)); OutputStream o = new BufferedOutputStream(new FileOutputStream(v))) { BackupData.load(c, c.prefs, i, o, n); } r = "Restored: " + n.sms + " messages and " + n.calls + " calls that were missing, " + n.settings + " settings" + (n.lost > 0 ? ". " + n.lost + " messages or calls could not be stored" : "");
        } catch (CardBox.WrongPassword e) { r = "Wrong password"; } catch (Exception e) { Log.w(Features.TAG, "restore", e); r = "This backup could not be restored completely. Nothing was deleted; you can try again."; }
            try { if (n.contacts > 0) { int k = BackupData.missing(c, v); if (k > 0) { contacts(c, v); more = ". " + k + (k == 1 ? " contact is" : " contacts are") + " missing: finish below"; } else more = ". All contacts are here already"; } } catch (Exception e) { Log.w(Features.TAG, "restored contacts", e); more = ". The contacts could not be restored"; } finally { BackupData.step = null; Arrays.fill(pw, '0'); plain.delete(); v.delete(); } back(c); say(c, null, (r.endsWith(".") && !more.isEmpty() ? r.substring(0, r.length() - 1) : r) + more); if (more.endsWith("below")) c.features.h.post(() -> { if (shown != null) shown.open(); }); }, "restore").start(); }
    /** The Contacts app reads the file and asks for the account. The open copy is removed after 30 minutes. */
    private static void contacts(App c, File v) throws IOException {
        ContentResolver r = c.getContentResolver(); ContentValues x = new ContentValues(); x.put(MediaStore.MediaColumns.DISPLAY_NAME, "restored contacts.vcf"); x.put(MediaStore.MediaColumns.MIME_TYPE, "text/x-vcard"); Uri u = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, x); if (u == null) throw new IOException("contacts"); c.prefs.edit().putString("saved_vcf", u.toString()).commit(); try (InputStream i = new FileInputStream(v); OutputStream o = r.openOutputStream(u)) { if (o == null) throw new IOException("contacts"); i.transferTo(o); } c.features.h.postDelayed(() -> gone(c, u), 1800000); }
    private void open() { try { startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(app.prefs.getString("saved_vcf", "")), "text/x-vcard").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); } catch (ActivityNotFoundException | SecurityException e) { Toast.makeText(this, "No app can add contacts. Install the Contacts app first.", Toast.LENGTH_LONG).show(); } }
}
