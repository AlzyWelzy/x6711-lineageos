package com.android.incallui.call;
import java.util.*;
public class CallList implements DialerCallDelegate { public static CallList getInstance(){return null;} public void addListener(Listener l){} public DialerCall getActiveCall(){return null;} public DialerCall getActiveOrBackgroundCall(){return null;} public DialerCall getCallById(String s){return null;}
 public interface Listener { void onCallListChange(CallList c); void onDisconnect(DialerCall c); void onHandoverToWifiFailed(DialerCall c); void onIncomingCall(DialerCall c); void onInternationalCallOnWifi(DialerCall c); void onSessionModificationStateChange(DialerCall c); default void onUpgradeToRtt(DialerCall c,int i){} void onUpgradeToVideo(DialerCall c); void onWiFiToLteHandover(DialerCall c); } }
