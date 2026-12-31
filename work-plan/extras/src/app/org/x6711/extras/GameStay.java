package org.x6711.extras;
import android.content.Context;
import android.net.*;
import java.net.InetAddress;
/** Watches the network the owner chose for a game with one small packet every three seconds, only while the session is open. The decisions are in GameMoreLogic.Stay. */
final class GameStay implements GameMore.Stayer {
    private final ConnectivityManager cm; private volatile Thread t; private volatile Network net; private ConnectivityManager.NetworkCallback cb;
    GameStay(Context c) { cm = c.getSystemService(ConnectivityManager.class); }
    @Override public void start(boolean mobile, String host, Out o) {
        stop(); cb = new ConnectivityManager.NetworkCallback() { @Override public void onAvailable(Network n) { net = n; } @Override public void onLost(Network n) { if (n.equals(net)) net = null; } };
        NetworkRequest r = new NetworkRequest.Builder().addTransportType(mobile ? NetworkCapabilities.TRANSPORT_CELLULAR : NetworkCapabilities.TRANSPORT_WIFI).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build();
        if (mobile) cm.requestNetwork(r, cb); else cm.registerNetworkCallback(r, cb);   // asking keeps mobile data awake next to Wi-Fi; Wi-Fi is only watched
        Thread n = new Thread(() -> run(host, o), "game-stay"); n.setPriority(Thread.MIN_PRIORITY); t = n; n.start(); }
    @Override public void stop() { Thread o = t; t = null; net = null; if (o != null) o.interrupt(); if (cb != null) try { cm.unregisterNetworkCallback(cb); } catch (RuntimeException e) { /* never registered */ } cb = null; }
    private void run(String host, Out o) {
        GameMoreLogic.Stay s = new GameMoreLogic.Stay(); Thread me = Thread.currentThread(); int i = 0;
        try { InetAddress a = InetAddress.getByName(host.equals("router") ? "1.1.1.1" : host);   // the router answers even when the internet behind it is dead
            while (t == me) { Network n = net; boolean yes = n != null && GamePing.once(n, a, i++ & 0x7fff) >= 0; if (s.look(n != null, yes) && t == me) o.hold(s.hold(), n != null); Thread.sleep(3000); }
        } catch (InterruptedException e) { /* stopped */ } catch (java.io.IOException | RuntimeException e) { android.util.Log.w(Features.TAG, "stay", e); if (t == me) o.hold(false, false); } }
}
