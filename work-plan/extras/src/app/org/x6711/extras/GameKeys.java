package org.x6711.extras;
/** What a held volume key does in the game. Which key it is stands in ui_m_wipekey (off, up, down), what it does in ui_m_keydo. */
final class GameKeys {
    static final String[] VALS = {"wipe", "mic", "replay", "shot", "music"}, NAMES = {"Wipe the screen", "Microphone off or on", "Save the last 30 seconds", "Take a picture", "Music: play or pause"};
    static void act(GameMore m, GameUiPanel p, String what) {
        switch (what) {
            case "mic": m.mic.toggle(); return;
            case "replay":
                if (GameUiRecorder.running("record")) { p.say("A video is being recorded. Stop it first."); return; }   // asking for the other kind would end it
                if (GameUiRecorder.running("replay")) { GameUiRecorder.save(m.app); p.say("Saving the last 30 seconds"); } else GameUiRecorder.ask(m.app, "replay"); return;
            case "shot": GameUiShot.take(p); return;
            case "music": p.say(GameMusic.press(m.app, p.pkg, 0)); return;
            default: p.wipe(); } }
}
