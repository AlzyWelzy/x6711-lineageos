package org.x6711.extras.tiles;
public class Limit extends Base { @Override boolean on() { return !"0".equals(p().getString("chglimit", "0")); } @Override void set(boolean v) { android.content.SharedPreferences.Editor e = p().edit(); if (!v) e.putString("chglimit_last", p().getString("chglimit", "80")); e.putString("chglimit", v ? p().getString("chglimit_last", "80") : "0").commit(); } }
