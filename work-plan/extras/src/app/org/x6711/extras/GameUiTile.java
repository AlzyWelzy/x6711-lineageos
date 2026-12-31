package org.x6711.extras;
import android.app.Activity;
import android.content.*;
import android.service.quicksettings.*;
/** Quick Settings tile "Game mode". A long press opens the game page. */
public class GameUiTile extends TileService {
    @Override public void onStartListening() {
        Tile t = getQsTile(); if (t == null) return; boolean on = GameUi.on(this); String g = GameUi.engine(this).status().game;
        t.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE); t.setSubtitle(!on ? "Off" : g == null ? "Ready" : GameUi.name(this, g)); t.updateTile(); }
    @Override public void onClick() { GameUi.enable(this, !GameUi.on(this)); onStartListening(); }
    /** Called by TilePrefs for a long press. */
    static boolean open(Activity a) { ComponentName n = a.getIntent().getParcelableExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName.class); if (n == null || !n.getClassName().endsWith(".GameUiTile")) return false; a.startActivity(new Intent(a, GameUiPage.class)); a.finish(); return true; }
}
