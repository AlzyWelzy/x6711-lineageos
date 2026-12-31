/* Part of the X6711 ROM: the "Record all calls automatically" switch in Phone settings > Sounds and vibration. */
package com.android.dialer.callrecord;

import android.content.Context;
import android.util.Log;

import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;
import androidx.preference.SwitchPreferenceCompat;

import com.android.dialer.R;
import com.android.incallui.call.CallRecorder;

public final class AutoRecordSetting {
  private AutoRecordSetting() {}

  /** Called at the end of SoundSettingsFragment.onCreatePreferences. */
  public static void addTo(PreferenceFragmentCompat fragment) {
    try {
      Context context = fragment.getActivity();
      Preference category =
          fragment.findPreference(context.getString(R.string.call_recording_category_key));
      if (!(category instanceof PreferenceGroup)) {
        return; // call recording is disabled in this build
      }
      SwitchPreferenceCompat auto = new SwitchPreferenceCompat(category.getContext(), null);
      auto.mKey = CallRecorder.PREF_AUTO;
      auto.mDefaultValue = Boolean.TRUE;
      auto.setTitle("Record all calls automatically");
      auto.setSummary("Every SIM call is saved in Recordings/Call recordings. The phone does not"
          + " tell the other person. You are responsible for telling them where the law requires"
          + " it.");
      auto.setIconSpaceReserved(false);
      auto.setOrder(-1); // above "Audio format"
      ((PreferenceGroup) category).addPreference(auto);
    } catch (RuntimeException e) {
      Log.e("AutoRecordSetting", "Could not add the switch", e);
    }
  }
}
