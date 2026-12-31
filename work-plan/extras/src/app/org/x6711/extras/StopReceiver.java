package org.x6711.extras;
import android.content.*;
public class StopReceiver extends BroadcastReceiver { @Override public void onReceive(Context c, Intent i) { App.of(c).stopRecording(); } }
