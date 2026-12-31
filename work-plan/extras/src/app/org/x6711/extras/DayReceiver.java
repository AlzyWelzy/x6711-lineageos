package org.x6711.extras;
import android.content.*;
/** Our own alarms and notification buttons. Not open to other apps. */
public class DayReceiver extends BroadcastReceiver { @Override public void onReceive(Context c, Intent i) { if (DayMain.it != null) Features.safe("day", () -> DayMain.it.fired(i)); } }
