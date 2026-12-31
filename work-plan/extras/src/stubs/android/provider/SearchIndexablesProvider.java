package android.provider;
public abstract class SearchIndexablesProvider extends android.content.ContentProvider {
    public abstract android.database.Cursor queryXmlResources(String[] p); public abstract android.database.Cursor queryRawData(String[] p); public abstract android.database.Cursor queryNonIndexableKeys(String[] p);
    @Override public android.database.Cursor query(android.net.Uri u, String[] a, String b, String[] c, String d) { return null; }
    @Override public String getType(android.net.Uri u) { return null; }
    @Override public final android.net.Uri insert(android.net.Uri u, android.content.ContentValues v) { return null; }
    @Override public final int delete(android.net.Uri u, String a, String[] b) { return 0; }
    @Override public final int update(android.net.Uri u, android.content.ContentValues v, String a, String[] b) { return 0; }
}
