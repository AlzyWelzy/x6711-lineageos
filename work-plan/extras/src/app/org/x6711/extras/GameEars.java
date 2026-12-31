package org.x6711.extras;
import android.bluetooth.*;
import android.content.Context;
import android.os.*;
import java.util.*;
/**
 * The call profile of earbuds. While a headset is allowed to be a phone headset, a game's voice chat switches it to call sound (one low-quality channel).
 * Without that profile only the music profile is left: the earbuds stay in music quality and the phone's own microphone is used.
 * Android remembers this choice per headset, so GameMore notes the old value on disk first (GameUndo).
 */
final class GameEars implements GameMore.Ears {
    private final Context c; private final BluetoothAdapter a; private final Runnable news; private BluetoothProfile calls, music; private boolean open, done; private int looks; private final Handler h = new Handler(Looper.getMainLooper());
    private final BluetoothProfile.ServiceListener l = new BluetoothProfile.ServiceListener() {
        @Override public void onServiceConnected(int p, BluetoothProfile x) { if (!open) { a.closeProfileProxy(p, x); return; } if (p == BluetoothProfile.HEADSET) calls = x; else music = x; if (ready()) news.run(); }
        @Override public void onServiceDisconnected(int p) { if (p == BluetoothProfile.HEADSET) calls = null; else music = null; } };
    GameEars(Context c, Runnable news) { this.c = c; this.news = news; BluetoothManager m = c.getSystemService(BluetoothManager.class); a = m == null ? null : m.getAdapter(); }
    @Override public void open() { done = false; if (open || a == null || !a.isEnabled()) return; open = true; a.getProfileProxy(c, l, BluetoothProfile.HEADSET); a.getProfileProxy(c, l, BluetoothProfile.A2DP); }
    @Override public void close() { if (looks > 0) done = true; else drop(); }
    @Override public void drop() { done = false; if (!open) return; open = false; if (calls != null) a.closeProfileProxy(BluetoothProfile.HEADSET, calls); if (music != null) a.closeProfileProxy(BluetoothProfile.A2DP, music); calls = music = null; }
    @Override public boolean ready() { return open && a.isEnabled() && calls != null && music != null; }
    /** Headsets that play music and are also phone headsets now. */
    @Override public List<String> connected() {
        List<String> r = new ArrayList<>(); if (!ready()) return r;
        for (BluetoothDevice d : calls.getConnectedDevices()) if (music.getConnectionState(d) == BluetoothProfile.STATE_CONNECTED && "100".equals(policy(d))) r.add(d.getAddress()); return r; }
    /**
     * 100 = allowed, 0 = forbidden, -1 = not known. Android gives -1 not only for a headset that is no longer paired but also while its headset service starts or stops
     * or gives us no answer (HeadsetServiceBinder.getService = null). Taken as "somebody changed it" the note about the old value would be thrown away and the
     * headset would stay without calls for ever. So -1 counts only for a headset that is not paired, and only when it stays like that for two minutes.
     */
    @Override public String read(String address) {
        need(); BluetoothDevice d = a.getRemoteDevice(address); String v = policy(d); if (!v.equals("-1")) { unknown.remove(address); return v; }
        long n = SystemClock.elapsedRealtime(); Long since = unknown.putIfAbsent(address, n); if (d.getBondState() != BluetoothDevice.BOND_NONE || since == null || n - since < 120000) throw new IllegalStateException("no answer"); return v; }
    private final Map<String, Long> unknown = new HashMap<>();
    private String policy(BluetoothDevice d) { return String.valueOf(H.call(calls, "getConnectionPolicy", new Class<?>[]{BluetoothDevice.class}, d)); }
    @Override public void write(String address, String v) { need(); if (!Boolean.TRUE.equals(H.call(calls, "setConnectionPolicy", new Class<?>[]{BluetoothDevice.class, int.class}, a.getRemoteDevice(address), Integer.parseInt(v)))) throw new IllegalStateException("refused"); if (v.equals("100")) look(address, 3); }
    /** Allowing it connects the headset for calls at once, but Android tries only once. If that attempt failed, it is asked again after 6, 12 and 18 seconds. */
    private void look(String address, int more) {
        looks++; h.postDelayed(() -> { looks--; Features.safe("headset", () -> { BluetoothDevice d = a.getRemoteDevice(address);
            if (more > 0 && ready() && music.getConnectionState(d) == BluetoothProfile.STATE_CONNECTED && calls.getConnectionState(d) == BluetoothProfile.STATE_DISCONNECTED && "100".equals(policy(d))) { H.call(calls, "setConnectionPolicy", new Class<?>[]{BluetoothDevice.class, int.class}, d, 100); look(address, more - 1); } }); if (looks == 0 && done) drop(); }, 6000); }
    private void need() { if (!ready()) throw new IllegalStateException("Bluetooth not ready"); }
}
