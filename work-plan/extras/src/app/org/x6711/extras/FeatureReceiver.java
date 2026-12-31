package org.x6711.extras;
import android.content.*;
public class FeatureReceiver extends BroadcastReceiver { @Override public void onReceive(Context c, Intent i) { Features.safe("alarm", () -> App.of(c).features.fired(i.getAction())); } }
