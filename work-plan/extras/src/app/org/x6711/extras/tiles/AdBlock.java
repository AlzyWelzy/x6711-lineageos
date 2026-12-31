package org.x6711.extras.tiles;
import org.x6711.extras.TileApi;
public class AdBlock extends Base { @Override boolean on() { return TileApi.dns(this); } @Override void set(boolean v) { TileApi.dns(this, v); } }
