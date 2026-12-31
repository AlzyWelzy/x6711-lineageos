package org.x6711.extras.tiles;
public class Bypass extends Base { @Override boolean on() { return p().getBoolean("bypass", false); } @Override void set(boolean v) { p().edit().putBoolean("bypass", v).commit(); } }
