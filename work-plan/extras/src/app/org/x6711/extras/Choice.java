package org.x6711.extras;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.os.Bundle;
import android.util.TypedValue;
import android.widget.TextView;
/** The pop-up list behind a Settings row with several choices. Each row is an activity-alias whose keyhint names the setting. */
public class Choice extends Activity {
    static int[] arrays(String k) {
        switch (k == null ? "" : k) {
            case Anim.KEY: return new int[]{R.array.anim_n, R.array.anim_v, R.string.anim_h};
            case Shots.KEY: return new int[]{R.array.shot_n, R.array.shot_v, R.string.shot_h};
            case "day_data": return new int[]{R.array.day_data_n, R.array.day_data_v, R.string.day_data_h};
            case "day_hot": return new int[]{R.array.day_hot_n, R.array.day_hot_v, R.string.day_hot_h};
            case "day_full": return new int[]{R.array.day_full_n, R.array.day_full_v, R.string.day_full_h};
            case "day_sleep": return new int[]{R.array.day_sleep_n, R.array.day_sleep_v, R.string.day_sleep_h};
            case "day_missed": return new int[]{R.array.day_missed_n, R.array.day_missed_v, R.string.day_missed_h};
            case "ring_name": return new int[]{R.array.say_n, R.array.say_v, R.string.name_h};
            case "chg_alert": return new int[]{R.array.alert_n, R.array.alert_v, 0};
            case "restart_idle": return new int[]{R.array.idle_n, R.array.idle_v, R.string.idle_h};
            case "clip": return new int[]{R.array.clip_n, R.array.clip_v, 0};
            case "dns": return new int[]{R.array.dns_n, R.array.dns_v, R.string.dns_h};
            case "wifi_off": return new int[]{R.array.wait_n, R.array.wait_v, R.string.wifi_h};
            case "bt_off": return new int[]{R.array.wait_n, R.array.wait_v, R.string.bt_h};
            case "applock_grace": return new int[]{R.array.grace_n, R.array.grace_v, R.string.grace_h};
            case "rec_keep": return new int[]{R.array.keep_n, R.array.keep_v, R.string.keep_h};
            case "louder": return new int[]{R.array.loud_n, R.array.loud_v, R.string.loud_h};
            case "callgain": return new int[]{R.array.gain_n, R.array.gain_v, R.string.gain_h};
            case "chglimit": return new int[]{R.array.limit_n, R.array.limit_v, R.string.limit_h};
            case "vib": return new int[]{R.array.vib_n, R.array.vib_v, 0};
            case "usbdrive": return new int[]{R.array.usb_n, R.array.usb_v, R.string.usb_h};
        }
        return null;
    }
    static int index(Context c, String k) {
        int[] a = arrays(k); String v = App.of(c).prefs.getString(k, ""); String[] all = c.getResources().getStringArray(a[1]);
        for (int i = 0; i < all.length; i++) if (all[i].equals(v)) return i;
        return -1;
    }
    static String current(Context c, String k) { int[] a = arrays(k); int i = a == null ? -1 : index(c, k); return i < 0 ? "" : c.getResources().getStringArray(a[0])[i]; }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); String key = null; CharSequence title = null;
        try { ActivityInfo i = getPackageManager().getActivityInfo(getComponentName(), PackageManager.GET_META_DATA); key = i.metaData.getString(Entries.S + "keyhint"); title = i.loadLabel(getPackageManager()); } catch (Exception e) { }
        int[] a = arrays(key); if (a == null) { finish(); return; }
        if (Anim.refused(this, key, title)) return;
        final String k = key; final String[] v = getResources().getStringArray(a[1]);
        AlertDialog.Builder d = new AlertDialog.Builder(this).setTitle(title).setNegativeButton(android.R.string.cancel, null).setOnDismissListener(x -> finish())
            .setSingleChoiceItems(a[0], index(this, key), (x, i) -> { SharedPreferences p = App.of(this).prefs; boolean same = v[i].equals(p.getString(k, null)); p.edit().putString(k, v[i]).commit(); if (same && k.equals("day_sleep") && DayMain.it != null) Features.safe(k, DayMain.it.sleep::update); x.dismiss(); });   // the same time again starts the sleep timer anew
        if (a[2] != 0) { TextView t = new TextView(this); t.setText(a[2]); t.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small); int p = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 24, getResources().getDisplayMetrics()); t.setPadding(p, p / 3, p, 0); d.setView(t); }
        Features.guarded(this, k, title, d);
    }
}
