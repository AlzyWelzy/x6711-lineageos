package org.x6711.extras;
import android.content.Intent;
import android.content.pm.*;
import android.database.*;
import android.os.Bundle;
import android.provider.SearchIndexablesProvider;
/** Lets the search field in Settings find our rows. The rows are collected from Entries and from the manifest, so new ones appear by themselves. */
public class Search extends SearchIndexablesProvider {
    static final String[] RAW = {"rank", "title", "summaryOn", "summaryOff", "entries", "keywords", "screenTitle", "className", "iconResId", "intentAction", "intentTargetPackage", "intentTargetClass", "key", "user_id", "payload_type", "payload"};
    /** Settings page: its name, the action that opens it. */
    static String[] page(String p) {
        switch (p) {
            case "battery": return new String[]{"Battery", Intent.ACTION_POWER_USAGE_SUMMARY};
            case "sound": return new String[]{"Sound and vibration", "android.settings.SOUND_SETTINGS"};
            case "display": return new String[]{"Display", "android.settings.DISPLAY_SETTINGS"};
            case "storage": return new String[]{"Storage", "android.settings.INTERNAL_STORAGE_SETTINGS"};
            case "apps": return new String[]{"Apps", Intent.ACTION_MAIN, "com.android.settings.Settings$AppDashboardActivity"};
            case "system": return new String[]{"System", Intent.ACTION_MAIN, "com.android.settings.Settings$SystemDashboardActivity"};
            case "wireless": return new String[]{"Network and internet", "android.settings.WIRELESS_SETTINGS"};
            case "notifications": return new String[]{"Notifications", "android.settings.NOTIFICATION_SETTINGS"};
            case "connect": return new String[]{"Connected devices", "android.settings.BLUETOOTH_SETTINGS"};
            case "more_security_privacy_settings": return new String[]{"More security and privacy", "com.android.settings.MORE_SECURITY_PRIVACY_SETTINGS"};
        }
        return new String[]{"Settings", "android.settings.SETTINGS"};
    }
    static void row(MatrixCursor c, String page, String key, CharSequence title, String summary, String words) {
        String[] p = page(page); c.addRow(new Object[]{0, title, summary, summary, null, words, p[0], null, 0, p[1], "com.android.settings", p.length > 2 ? p[2] : null, key, -1, null, null}); }
    @Override public Cursor queryRawData(String[] x) {
        MatrixCursor c = new MatrixCursor(RAW);
        for (Entries.E e : Entries.ALL) if (e.sw) row(c, e.page, e.key, e.title, e.summary, String.join(",", e.words));
        PackageManager pm = getContext().getPackageManager();
        for (ResolveInfo r : pm.queryIntentActivities(new Intent("com.android.settings.action.EXTRA_SETTINGS").setPackage(getContext().getPackageName()), PackageManager.GET_META_DATA)) {
            Bundle m = r.activityInfo.metaData; String g = m == null ? null : m.getString(Entries.S + "category"), k = m == null ? null : m.getString(Entries.S + "keyhint");
            if (g != null && k != null && g.startsWith(Entries.C)) row(c, g.substring(Entries.C.length()), k, r.loadLabel(pm), null, m.getString("words", ""));
        }
        return c;
    }
    @Override public Cursor queryXmlResources(String[] x) { return new MatrixCursor(new String[]{"rank", "xmlResId", "className", "iconResId", "intentAction", "intentTargetPackage", "intentTargetClass"}); }
    @Override public Cursor queryNonIndexableKeys(String[] x) { return new MatrixCursor(new String[]{"key"}); }
    @Override public boolean onCreate() { return true; }
}
