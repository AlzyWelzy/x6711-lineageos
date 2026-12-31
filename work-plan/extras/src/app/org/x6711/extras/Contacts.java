package org.x6711.extras;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract.PhoneLookup;
final class Contacts {
    /** The saved name for a number, or null. Read on the phone only. */
    static String name(Context c, String number) {
        if (number == null || number.isEmpty()) return null;
        try (Cursor q = c.getContentResolver().query(Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)), new String[]{PhoneLookup.DISPLAY_NAME}, null, null, null)) { return q != null && q.moveToFirst() ? q.getString(0) : null; }
        catch (RuntimeException e) { return null; }
    }
}
