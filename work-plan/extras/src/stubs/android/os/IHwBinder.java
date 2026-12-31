package android.os;
/** Stand-in for compiling only; the real class is in the phone's framework. */
public interface IHwBinder { void transact(int code, HwParcel request, HwParcel reply, int flags) throws RemoteException; }
