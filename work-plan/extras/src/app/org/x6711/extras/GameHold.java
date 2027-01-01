package org.x6711.extras;
import android.app.AlarmManager;
import android.app.admin.DevicePolicyManager;
import android.content.*;
import android.content.pm.*;
import android.provider.Settings;
import android.telecom.TelecomManager;
import java.util.*;
/** Which apps get no internet while a game is in front. Only apps the owner installed himself, and none that he may need at any moment. When in doubt an app is left alone. */
final class GameHold {
    static final int MOST = 80;
    /** An app that asks for one of these can ring, wake, protect or guide somebody. */
    private static final Set<String> NEVER = new HashSet<>(Arrays.asList("android.permission.MANAGE_OWN_CALLS", "android.permission.USE_FULL_SCREEN_INTENT", "android.permission.USE_EXACT_ALARM", "com.android.alarm.permission.SET_ALARM", "android.permission.ACCESS_BACKGROUND_LOCATION",
        "android.permission.REQUEST_COMPANION_RUN_IN_BACKGROUND", "android.permission.REQUEST_COMPANION_PROFILE_WATCH", "android.permission.RECEIVE_SMS", "android.permission.RECEIVE_WAP_PUSH", "android.permission.RECEIVE_EMERGENCY_BROADCAST"));
    static List<String> apps(Context c, String game, String chats) {
        PackageManager pm = c.getPackageManager(); Set<String> no = new HashSet<>(GameUiFloat.chats(c, chats)); no.add(game); no.add(c.getPackageName()); no.add("com.google.android.play.games");   // games sign in and save through Play Games
        for (String s : new String[]{"android.net.VpnService", "android.view.InputMethod", "android.accessibilityservice.AccessibilityService", "android.service.notification.NotificationListenerService", "android.media.browse.MediaBrowserService", "androidx.media3.session.MediaLibraryService", "android.telecom.CallScreeningService"})
            for (ResolveInfo r : pm.queryIntentServices(new Intent(s), 0)) no.add(r.serviceInfo.packageName);
        for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)) no.add(r.activityInfo.packageName);
        no.add(c.getSystemService(TelecomManager.class).getDefaultDialerPackage()); no.add(android.provider.Telephony.Sms.getDefaultSmsPackage(c));
        List<ComponentName> l = c.getSystemService(DevicePolicyManager.class).getActiveAdmins(); if (l != null) for (ComponentName x : l) no.add(x.getPackageName());
        AlarmManager.AlarmClockInfo a = c.getSystemService(AlarmManager.class).getNextAlarmClock(); if (a != null && a.getShowIntent() != null) no.add(a.getShowIntent().getCreatorPackage());
        List<PackageInfo> all = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS); Set<Integer> keep = new HashSet<>(); List<PackageInfo> r = new ArrayList<>();
        for (PackageInfo p : all) { if (p.applicationInfo == null) continue; if (p.applicationInfo.uid < 10000 || (p.applicationInfo.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0 || no.contains(p.packageName) || p.requestedPermissions != null && !Collections.disjoint(Arrays.asList(p.requestedPermissions), NEVER)) keep.add(p.applicationInfo.uid); else r.add(p); }
        List<String> o = new ArrayList<>(); for (PackageInfo p : r) if (!keep.contains(p.applicationInfo.uid) && p.packageName.matches("[A-Za-z0-9_.]{3,150}") && uses(p) && o.size() < MOST) o.add(p.packageName);   // the block counts for all apps with the same number
        Collections.sort(o); return o; }
    private static boolean uses(PackageInfo p) { return p.requestedPermissions != null && Arrays.asList(p.requestedPermissions).contains("android.permission.INTERNET"); }
}
