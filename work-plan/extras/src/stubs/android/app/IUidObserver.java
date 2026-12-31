package android.app;
/** Compile-only copy of the hidden system interface (checked against this phone's framework.jar). Never packed into the app. */
public interface IUidObserver extends android.os.IInterface {
    void onUidActive(int uid); void onUidCachedChanged(int uid, boolean cached); void onUidGone(int uid, boolean disabled); void onUidIdle(int uid, boolean disabled); void onUidProcAdjChanged(int uid, int adj); void onUidStateChanged(int uid, int procState, long seq, int capability);
    abstract class Stub extends android.os.Binder implements IUidObserver { public Stub() {} @Override public android.os.IBinder asBinder() { return this; } }
}
