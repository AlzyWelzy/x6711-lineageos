package org.x6711.extras.tiles;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
abstract class Base extends TileService {
    SharedPreferences p() { return PreferenceManager.getDefaultSharedPreferences(this); }
    abstract boolean on(); abstract void set(boolean v);
    @Override public void onStartListening() { Tile t = getQsTile(); if (t != null) { t.setState(on() ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE); t.updateTile(); } }
    @Override public void onClick() { set(!on()); onStartListening(); }
}
