package org.x6711.extras;
/** The on/off rows of the optional features. Rows with choices or a page behind them are in the manifest. All of them are off until the owner switches them on. */
final class Rows {
    static void fill() {
        Entries.add("sound", null, -147, "x6711_ring", "When a SIM call rings", null, false);
        Entries.add("sound", "x6711_ring", 1, "ring_flip", "Turn over to silence", "Put the ringing phone on its face", true, "flip to mute", "silence", "ringtone");
        Entries.add("sound", "x6711_ring", 2, "ring_pocket", "Louder in a pocket or bag", "The old volume comes back after the call", true, "pocket mode", "ringtone");
        Entries.add("sound", "x6711_ring", 3, "ring_soft", "Quieter when you pick it up", "Rings softly as soon as you lift the phone", true, "pick up", "ringtone");
        Entries.add("sound", "volume_controls_category", -177, Multi.KEY, "Music goes on when another app plays sound", "For example your own music under a silent video. Calls, alarms and voice messages still pause it, and so do a few apps that insist on playing alone, like Google Photos. What plays now stops once when you change this; just press play again.", true, "play together", "two apps", "mix sound", "audio focus", "background music");
        Entries.add("battery", "charging_category", 52, "chg_note", "Show charging speed", "Watts, temperature and time left as a notification while charging", true, "watt", "fast charging", "charger");
        Entries.add("battery", "charging_category", 54, "chg_hot", "Warn when the battery gets hot", "At 45 °C while charging", true, "temperature", "heat", "overheating");
        Entries.add("more_security_privacy_settings", null, 201, "x6711_theft", "Theft protection", null, false);
        Entries.add("more_security_privacy_settings", "x6711_theft", 1, "g_armed", "Theft alarm", "Starts when the screen goes off. Moving or unplugging the phone sets off a loud alarm until you unlock it. Unlocking also switches this off again. Waits during calls and while an alarm clock rings. Also a quick settings tile.", true, "anti-theft", "stolen", "siren");
        Entries.add("more_security_privacy_settings", "x6711_theft", 2, "g_unplug", "Alarm when unplugged", "Any time the phone is locked and is moved after the cable is pulled. You have five seconds to unlock it. Waits during calls and while an alarm clock rings.", true, "anti-theft", "charger alarm");
        Entries.add("more_security_privacy_settings", "x6711_theft", 3, "g_sim", "Lock when the SIM card is taken out", "Then only your PIN opens the phone, not the fingerprint", true, "sim removed", "stolen");
        Entries.add("more_security_privacy_settings", "x6711_theft", 5, "restart_weekly", "Restart once a week", "Around 4 at night, when the phone is not used and no alarm is set for the next 8 hours. WhatsApp cannot ring until you unlock the phone in the morning.", true, "auto restart", "reboot");
        Entries.add("wireless", null, 21, "blockads", "Block adverts in all apps", "No extra app needed. If a Wi-Fi network has no internet with it, switch it off. Also a quick settings tile.", true, "ad blocker", "ads", "private dns", "adguard", "trackers");
        Entries.add("apps", null, 12, "x6711_lock", "App lock", null, false);
        Entries.add("apps", null, 13, "x6711_perapp", "Own settings for an app", null, false);
        Entries.add("apps", null, 14, "x6711_recs", "Call recordings", null, false);
    }
}
