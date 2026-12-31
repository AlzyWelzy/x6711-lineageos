package com.android.dialer.callrecord;
import android.content.ContentValues; import android.os.*;
public final class CallRecording implements Parcelable { /* no initial values here: javac would copy constants such as 0 into the callers */ public final String phoneNumber; public final long creationTime; public final String fileName; public final long startRecordingTime; public final long mediaId;
 public CallRecording(String a,long b,String c,long d,long e){phoneNumber=a;creationTime=b;fileName=c;startRecordingTime=d;mediaId=e;} public static ContentValues generateMediaInsertValues(String a,long b){return null;} public static ContentValues generateCompletedValues(){return null;}
 public int describeContents(){return 0;} public void writeToParcel(Parcel p,int i){} }
