package org.x6711.extras;
import android.bluetooth.*;
import android.content.*;
import android.os.*;
import android.util.Log;
import java.util.*;
/**
 * The phone as a Bluetooth mouse and keyboard. Lives only in the process ":pad" while its page is on the screen.
 * Android would normally end such a connection by itself when the app is left, but not for us, because another part of this app always runs. So close() ends it, and the process ends afterwards.
 */
final class PadLink {
    interface Seen { void changed(); }
    static final int OFF = 0, WAIT = 1, NONE = 2, LIST = 3, CALLING = 4, ON = 5, KEYS = 1, MOUSE = 2, GAP = 8, MOST = 4000;
    /** Keyboard (report 1: special keys, 0, six keys) and mouse (report 2: buttons, x, y, wheel), as in the examples of the USB HID specification. */
    static final byte[] WHAT = bytes(0x05, 0x01, 0x09, 0x06, 0xa1, 0x01, 0x85, KEYS, 0x05, 0x07, 0x19, 0xe0, 0x29, 0xe7, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02, 0x95, 0x01, 0x75, 0x08, 0x81, 0x01, 0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65, 0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81, 0x00, 0xc0,
        0x05, 0x01, 0x09, 0x02, 0xa1, 0x01, 0x85, MOUSE, 0x09, 0x01, 0xa1, 0x00, 0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01, 0x95, 0x03, 0x75, 0x01, 0x81, 0x02, 0x95, 0x01, 0x75, 0x05, 0x81, 0x01, 0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38, 0x15, 0x81, 0x25, 0x7f, 0x75, 0x08, 0x95, 0x03, 0x81, 0x06, 0xc0, 0xc0);
    static byte[] bytes(int... v) { byte[] b = new byte[v.length]; for (int i = 0; i < v.length; i++) b[i] = (byte) v[i]; return b; }

    private final Context c; private final Seen seen; private final Handler h = new Handler(Looper.getMainLooper()); final SharedPreferences p; private final BluetoothAdapter a;
    int state = WAIT; String said = ""; boolean adding; private boolean open, asked; private BluetoothHidDevice hid; private BluetoothDevice pc; private int buttons; private final ArrayDeque<byte[]> keys = new ArrayDeque<>();
    PadLink(Context c, Seen s) { this.c = c; seen = s; p = c.getSharedPreferences("pad", Context.MODE_PRIVATE); BluetoothManager m = c.getSystemService(BluetoothManager.class); a = m == null ? null : m.getAdapter(); }
    private void now(int s, String t) { state = s; said = t; if (open) seen.changed(); }

    private final BroadcastReceiver news = new BroadcastReceiver() { @Override public void onReceive(Context x, Intent i) {
        if (!open) return; if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(i.getAction())) { int s = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, 0); if (s == BluetoothAdapter.STATE_ON) begin(); else if (s == BluetoothAdapter.STATE_TURNING_OFF || s == BluetoothAdapter.STATE_OFF) { drop(); now(OFF, ""); } return; }
        if (!adding) return; int s = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, 0), was = i.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, 0);
        if (s == BluetoothDevice.BOND_NONE && was == BluetoothDevice.BOND_BONDING) now(state, "Pairing was refused or took too long. Start it again on the computer."); else if (s == BluetoothDevice.BOND_BONDED) now(state, "Paired. The computer now connects to the phone."); } };
    private final BluetoothProfile.ServiceListener proxy = new BluetoothProfile.ServiceListener() {
        @Override public void onServiceConnected(int n, BluetoothProfile x) { if (!open) { a.closeProfileProxy(n, x); return; } hid = (BluetoothHidDevice) x; try { if (!hid.registerApp(new BluetoothHidDeviceAppSdpSettings("Touchpad and keyboard", "Phone as touchpad and keyboard", "Phone", BluetoothHidDevice.SUBCLASS1_COMBO, WHAT), null, null, c.getMainExecutor(), back)) now(NONE, "Another app already uses the phone as a Bluetooth keyboard. Close it first."); } catch (RuntimeException e) { Log.w("X6711Extras", "touchpad", e); now(NONE, "Bluetooth does not allow it at the moment."); } }
        @Override public void onServiceDisconnected(int n) { if (open) { drop(); now(NONE, "Bluetooth was restarted. Open this page again."); } } };
    private final BluetoothHidDevice.Callback back = new BluetoothHidDevice.Callback() {
        @Override public void onAppStatusChanged(BluetoothDevice d, boolean there) { if (!open) return; if (!there) { if (state != NONE && state != OFF) now(NONE, "Another app took over Bluetooth keyboards."); return; } if (state == ON) return; now(LIST, ""); String last = p.getString("last", ""); if (!asked) for (BluetoothDevice x : computers()) if (x.getAddress().equals(last)) { asked = true; call(x); } }
        @Override public void onConnectionStateChanged(BluetoothDevice d, int s) {
            if (!open) { if (s == BluetoothProfile.STATE_CONNECTED && hid != null) hid.disconnect(d); return; }
            if (s == BluetoothProfile.STATE_CONNECTED) { h.removeCallbacks(late); pc = d; buttons = 0; keys.clear(); visible(false); p.edit().putString("last", d.getAddress()).apply(); now(ON, ""); }
            else if (s == BluetoothProfile.STATE_DISCONNECTED && (d == null || pc == null || d.equals(pc))) { boolean was = state == ON; if (!was && state != CALLING) return; h.removeCallbacks(late); pc = null; keys.clear(); now(LIST, was ? "The computer has ended the connection." : HELP); } }
        @Override public void onGetReport(BluetoothDevice d, byte type, byte id, int size) { if (hid == null) return; if (type == BluetoothHidDevice.REPORT_TYPE_INPUT && (id == KEYS || id == MOUSE)) hid.replyReport(d, type, id, new byte[id == KEYS ? 8 : 4]); else hid.reportError(d, BluetoothHidDevice.ERROR_RSP_UNSUPPORTED_REQ); }
        @Override public void onSetReport(BluetoothDevice d, byte type, byte id, byte[] v) { if (hid != null) hid.reportError(d, BluetoothHidDevice.ERROR_RSP_SUCCESS); }   // only the lamps of the keyboard
        @Override public void onVirtualCableUnplug(BluetoothDevice d) { onConnectionStateChanged(d, BluetoothProfile.STATE_DISCONNECTED); } };
    static final String HELP = "No connection. Is the computer on and its Bluetooth too? If it was paired before, remove this phone from the Bluetooth list of the computer and add it again.";

    void open() {
        if (open) return; open = true; asked = false; IntentFilter f = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED); f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED); c.registerReceiver(news, f, Context.RECEIVER_EXPORTED); if (a == null) { now(NONE, "This phone has no Bluetooth."); return; } if (a.getState() == BluetoothAdapter.STATE_ON) begin(); else now(OFF, ""); }
    private void begin() { if (hid != null) return; now(WAIT, ""); if (!a.getProfileProxy(c, proxy, BluetoothProfile.HID_DEVICE)) now(NONE, "This phone cannot be a Bluetooth keyboard."); }
    /** Paired computers, the last used one first. */
    List<BluetoothDevice> computers() {
        List<BluetoothDevice> l = new ArrayList<>(); if (a == null) return l; String last = p.getString("last", ""); for (BluetoothDevice d : a.getBondedDevices()) { BluetoothClass k = d.getBluetoothClass(); if (d.getAddress().equals(last)) l.add(0, d); else if (k != null && k.getMajorDeviceClass() == BluetoothClass.Device.Major.COMPUTER) l.add(d); } return l; }
    static String name(BluetoothDevice d) { String s = d == null ? null : d.getAlias(); return s == null || s.isEmpty() ? "computer" : s; }
    String partner() { return name(pc); }
    private final Runnable late = () -> { if (state != CALLING) return; if (hid != null && pc != null) hid.disconnect(pc); pc = null; now(LIST, HELP); };
    void call(BluetoothDevice d) { if (!open || hid == null || state != LIST) return; visible(false); pc = d; if (!hid.connect(d)) { pc = null; now(LIST, HELP); return; } now(CALLING, ""); h.removeCallbacks(late); h.postDelayed(late, 20000); }
    private final Runnable hide = () -> { visible(false); now(state, ""); };
    /** Other devices can find the phone, at most two minutes; the Bluetooth service itself also ends it after its own time. */
    void visible(boolean on) { h.removeCallbacks(hide); if (on == adding) return; adding = on; try { H.call(a, "setScanMode", new Class<?>[]{int.class}, on ? BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE : BluetoothAdapter.SCAN_MODE_CONNECTABLE); } catch (RuntimeException e) { Log.w("X6711Extras", "visible", e); } if (on) h.postDelayed(hide, 120000); }

    // ---------------------------------------------------------------- what the computer gets
    private void send(int id, byte[] b) { if (open && state == ON && hid != null && pc != null) hid.sendReport(pc, id, b); }
    void press(int button, boolean down) { buttons = down ? buttons | button : buttons & ~button; send(MOUSE, bytes(buttons, 0, 0, 0)); }
    void click(int button) { press(button, true); press(button, false); }
    /** One report holds at most 127 steps. */
    void move(int x, int y, int wheel) { while (x != 0 || y != 0 || wheel != 0) { int i = cut(x), j = cut(y), k = cut(wheel); send(MOUSE, bytes(buttons, i, j, k)); x -= i; y -= j; wheel -= k; } }
    private static int cut(int v) { return Math.max(-127, Math.min(127, v)); }
    private final Runnable pump = this::next;
    private void next() { byte[] b = keys.poll(); if (b == null) return; send(KEYS, b); if (!keys.isEmpty()) h.postDelayed(pump, GAP); }
    /** Press and let go, one after the other: a computer may miss keys that come at once. */
    void key(int k) { if (state != ON || keys.size() >= MOST) return; boolean idle = keys.isEmpty() && !h.hasCallbacks(pump); keys.add(bytes(k >> 8, 0, k & 255, 0, 0, 0, 0, 0)); keys.add(new byte[8]); if (idle) next(); }
    /** Returns the characters that this keyboard layout does not have. mod: Ctrl, Alt or Win for all of them. */
    String type(String s, int mod) { PadKeys l = new PadKeys(p.getString("layout", "us")); StringBuilder no = new StringBuilder(); s = PadKeys.plain(s); for (int i = 0; i < s.length(); i++) { int[] k = l.of(s.charAt(i)); if (k == null) no.append(s.charAt(i)); else for (int x : k) key(mod << 8 | x); } return no.toString(); }

    private void drop() { BluetoothHidDevice x = hid; forget(); if (x != null) step(() -> a.closeProfileProxy(BluetoothProfile.HID_DEVICE, x)); }   // otherwise Android hands it over a second time
    private void forget() { h.removeCallbacksAndMessages(null); keys.clear(); adding = false; hid = null; pc = null; asked = false; }
    /** Nothing may stay pressed or connected. Every step is done even if another one fails. */
    void close() {
        if (!open) return; keys.clear(); step(() -> send(KEYS, new byte[8])); step(() -> { buttons = 0; send(MOUSE, new byte[4]); }); step(() -> visible(false)); open = false; BluetoothHidDevice x = hid; BluetoothDevice d = pc; forget(); state = WAIT; step(() -> c.unregisterReceiver(news));
        if (x != null) { if (d != null) step(() -> x.disconnect(d)); step(x::unregisterApp); step(() -> a.closeProfileProxy(BluetoothProfile.HID_DEVICE, x)); } }
    private static void step(Runnable r) { try { r.run(); } catch (RuntimeException e) { Log.w("X6711Extras", "touchpad", e); } }
}
