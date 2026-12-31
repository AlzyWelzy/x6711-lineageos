package android.os;
/** Stand-in for compiling only; the real class is in the phone's framework. */
public abstract class HwBinder implements IHwBinder { public static final IHwBinder getService(String iface, String name) throws RemoteException, java.util.NoSuchElementException { throw new RuntimeException("Stub!"); } }
