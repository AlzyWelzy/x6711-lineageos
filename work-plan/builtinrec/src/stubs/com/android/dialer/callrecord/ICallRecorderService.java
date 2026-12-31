package com.android.dialer.callrecord;
import android.os.*;
public interface ICallRecorderService extends IInterface { CallRecording stopRecording() throws RemoteException; boolean startRecording(String a,long b) throws RemoteException; boolean isRecording() throws RemoteException; CallRecording getActiveRecording() throws RemoteException;
 public static abstract class Stub extends Binder implements ICallRecorderService { public static ICallRecorderService asInterface(IBinder b){return null;} public IBinder asBinder(){return this;} } }
