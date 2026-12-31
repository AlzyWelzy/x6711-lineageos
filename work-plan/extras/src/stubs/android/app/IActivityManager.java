package android.app;
/** Compile-only, see IUidObserver. */
public interface IActivityManager extends android.os.IInterface { android.os.IBinder registerUidObserverForUids(IUidObserver o, int which, int cutpoint, String pkg, int[] uids) throws android.os.RemoteException; void unregisterUidObserver(IUidObserver o) throws android.os.RemoteException; }
