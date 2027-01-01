package org.x6711.extras;
import android.content.*;
/** Android tells here whether the text "I am playing" went out. Android itself puts the text into the list of the Messages app. */
public class GameSmsSent extends BroadcastReceiver { @Override public void onReceive(Context c, Intent i) { final boolean ok = getResultCode() == android.app.Activity.RESULT_OK; Features.safe("game text", () -> GameSms.told(ok)); } }
