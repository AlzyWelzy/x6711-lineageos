package org.x6711.extras;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.media.AudioManager;
import android.net.*;
import android.net.wifi.WifiManager;
import android.os.*;
import android.telecom.TelecomManager;
import android.util.Log;
import java.net.*;
import java.util.*;
/**
 * Switches Wi-Fi and Bluetooth off when they had no connection for the chosen time. Nothing is polled: the system tells us when a connection
 * comes or goes, and one alarm is set while there is none. Off means no listener and no alarm.
 */
final class AutoOff {
    static final String WIFI = "wifi_off", BT = "bt_off"; private static final String AP = "android.net.wifi.WIFI_AP_STATE_CHANGED";
    private final Features f; private final Context c; private final AlarmManager alarms;
    private final Radio wifi = new Radio(WIFI, WifiManager.WIFI_STATE_CHANGED_ACTION, WifiManager.NETWORK_STATE_CHANGED_ACTION, AP), bt = new Radio(BT, BluetoothAdapter.ACTION_STATE_CHANGED, BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED, AP);
    AutoOff(Features f) { this.f = f; c = f.app; alarms = c.getSystemService(AlarmManager.class); }
    void update() { wifi.update(); bt.update(); }
    boolean fired(String a) { Radio r = WIFI.equals(a) ? wifi : BT.equals(a) ? bt : null; if (r != null) r.fired(); return r != null; }

    private final class Radio {
        final String key; final IntentFilter news = new IntentFilter(); private boolean on, timing; private long minutes;
        private final Runnable look = () -> Features.safe(key(), this::look);
        private final BroadcastReceiver rx = new BroadcastReceiver() { @Override public void onReceive(Context x, Intent i) { f.h.removeCallbacks(look); f.h.postDelayed(look, 2000); } };   // the state needs a moment to settle
        Radio(String key, String... actions) { this.key = key; for (String a : actions) news.addAction(a); }
        private String key() { return key; }
        private PendingIntent pi() { return PendingIntent.getBroadcast(c, 0, new Intent(c, FeatureReceiver.class).setAction(key), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT); }
        void update() {
            minutes = Long.parseLong(f.prefs.getString(key, "0")); boolean w = minutes > 0; if (timing || !w) stop();
            if (w && !on) c.registerReceiver(rx, news, Context.RECEIVER_EXPORTED); if (!w && on) { c.unregisterReceiver(rx); f.h.removeCallbacks(look); }
            on = w; if (w) look();
        }
        private void stop() { timing = false; alarms.cancel(pi()); }
        private void start() { timing = true; alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + minutes * 60000, pi()); }
        private void look() { if (!on) return; boolean idle = powered() && !connected(); if (idle && !timing) start(); else if (!idle && timing) stop(); }
        void fired() {
            if (!on || !timing) return; timing = false; if (!powered() || connected()) return;
            String no = busy(); if (no != null) { Log.i(Features.TAG, key + " not now: " + no); start(); return; }
            Log.i(Features.TAG, key + ": no connection for " + minutes + " minutes, switching off");
            if (this == wifi) wm().setWifiEnabled(false); else adapter().disable();
        }
        private boolean powered() { return this == wifi ? wm().getWifiState() == WifiManager.WIFI_STATE_ENABLED : adapter() != null && adapter().getState() == BluetoothAdapter.STATE_ON; }
        private boolean connected() { return this == wifi ? onWifi() : onBluetooth(); }
        private String busy() {
            if (c.getSystemService(AudioManager.class).getMode() != AudioManager.MODE_NORMAL || c.getSystemService(TelecomManager.class).isInCall()) return "call";
            if ((Boolean) H.call(wm(), "isWifiApEnabled")) return "hotspot";
            if (this == wifi && direct()) return "direct Wi-Fi link"; if (this == bt && pairing()) return "searching or pairing"; return null;
        }
    }
    private WifiManager wm() { return c.getSystemService(WifiManager.class); }
    private BluetoothAdapter adapter() { return c.getSystemService(BluetoothManager.class).getAdapter(); }
    @SuppressWarnings("deprecation") private boolean onWifi() {
        ConnectivityManager m = c.getSystemService(ConnectivityManager.class);
        for (Network n : m.getAllNetworks()) { NetworkCapabilities k = m.getNetworkCapabilities(n); if (k != null && k.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return true; }
        return false;
    }
    private boolean onBluetooth() {
        BluetoothManager m = c.getSystemService(BluetoothManager.class);
        if (!m.getConnectedDevices(BluetoothProfile.GATT).isEmpty() || !m.getConnectedDevices(BluetoothProfile.GATT_SERVER).isEmpty()) return true;   // watches and trackers
        for (BluetoothDevice d : adapter().getBondedDevices()) if ((Boolean) H.call(d, "isConnected")) return true;
        return false;
    }
    private boolean pairing() { if (adapter().isDiscovering()) return true; for (BluetoothDevice d : adapter().getBondedDevices()) if (d.getBondState() == BluetoothDevice.BOND_BONDING) return true; return false; }
    /** Screen casting, file sharing between phones and the like use Wi-Fi without a Wi-Fi network: then p2p0, wlan1 or ap0 has an address. NetworkInterface would need the INTERNET permission, which this app does not want. */
    private static boolean direct() {
        try { for (Object n : (Object[]) H.fixed(android.system.Os.class, "getifaddrs")) { String s = String.valueOf(H.field(n, "ifa_name")); Object a = H.field(n, "ifa_addr");
            if (s.matches("(p2p|wlan[1-9]|ap[0-9]|swlan).*") && a instanceof Inet4Address || s.startsWith("aware") && a != null) return true; } return false; }
        catch (RuntimeException e) { Log.w(Features.TAG, "interfaces", e); return true; }   // cannot tell: leave Wi-Fi alone
    }
}
