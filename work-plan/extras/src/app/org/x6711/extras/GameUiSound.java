package org.x6711.extras;
import android.content.Context;
import android.media.*;
import java.util.*;
/** Which other apps are playing sound right now (music, voice chat). Asked only when the sound page of the panel opens. */
final class GameUiSound {
    static List<String> playing(Context c) {
        List<String> r = new ArrayList<>();
        for (AudioPlaybackConfiguration a : c.getSystemService(AudioManager.class).getActivePlaybackConfigurations()) try {
            if ((Integer) H.call(a, "getPlayerState") != 2) continue;   // 2 = started
            String[] p = c.getPackageManager().getPackagesForUid((Integer) H.call(a, "getClientUid")); if (p == null) continue;
            for (String n : p) if (c.getPackageManager().getLaunchIntentForPackage(n) != null) { if (!r.contains(n) && r.size() < 3) r.add(n); break; }
        } catch (IllegalStateException | SecurityException e) {   // the second: an app in the private space or a work profile
            android.util.Log.w(GameUi.TAG, "player", e); }
        return r; }
}
