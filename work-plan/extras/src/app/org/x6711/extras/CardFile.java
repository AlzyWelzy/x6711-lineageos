package org.x6711.extras;
import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.*;
import android.os.storage.StorageManager;
import android.provider.OpenableColumns;
import android.system.*;
import java.io.*;
import java.util.*;
/** Shows a locked file to a viewer app without ever writing an unlocked copy: the data is decrypted while the viewer reads it. Only files opened in this session, only read. */
public class CardFile extends ContentProvider {
    static final String AUTH = "org.x6711.extras.locked"; private static final Map<String, Object[]> OPEN = new HashMap<>(); private static HandlerThread t;
    static synchronized Uri share(CardVault.Item i, CardBox.Key k) { String id = i.file.getName().replace(".x67", ""); OPEN.put(id, new Object[]{i, i.key}); return new Uri.Builder().scheme("content").authority(AUTH).appendPath(id).build(); }
    static synchronized void lock() { OPEN.clear(); }
    private static synchronized Object[] get(Uri u) { return OPEN.get(u.getLastPathSegment()); }
    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri u) { Object[] o = get(u); return o == null ? null : ((CardVault.Item) o[0]).mime; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { Object[] x = get(u); if (x == null) return null; CardVault.Item i = (CardVault.Item) x[0]; MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}); c.addRow(new Object[]{i.name, i.size}); return c; }
    @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        Object[] x = get(u); if (x == null || !"r".equals(mode)) throw new FileNotFoundException("locked");
        try { final CardBox.Reader r = new CardBox.Reader(((CardVault.Item) x[0]).file, (CardBox.Key) x[1]); synchronized (CardFile.class) { if (t == null) { t = new HandlerThread("card-read"); t.start(); } }
            return getContext().getSystemService(StorageManager.class).openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY, new ProxyFileDescriptorCallback() {
                @Override public long onGetSize() { return r.size; }
                @Override public int onRead(long off, int n, byte[] b) throws ErrnoException { try { return r.read(off, b, 0, n); } catch (IOException e) { throw new ErrnoException("read", OsConstants.EIO); } }
                @Override public void onRelease() { try { r.close(); } catch (IOException e) { /* closed */ } } }, new Handler(t.getLooper()));
        } catch (Exception e) { throw new FileNotFoundException(e.getMessage()); }
    }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
