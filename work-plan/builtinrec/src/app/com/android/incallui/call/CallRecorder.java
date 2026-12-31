/*
 * Copyright (C) 2014 The CyanogenMod Project
 * Copyright (C) 2023 The LineageOS Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Changed for the X6711 ROM: records SIM calls by itself when they become active.
 */

package com.android.incallui.call;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.res.XmlResourceParser;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.UserManager;
import android.telecom.Call;
import android.telecom.PhoneAccountHandle;
import android.telephony.TelephonyManager;
import android.text.TextUtils;
import android.util.Log;
import android.widget.Toast;

import com.android.dialer.R;
import com.android.dialer.callrecord.CallRecording;
import com.android.dialer.callrecord.CallRecordingDataStore;
import com.android.dialer.callrecord.ICallRecorderService;
import com.android.dialer.callrecord.impl.CallRecorderService;
import com.android.dialer.location.GeoUtil;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * InCall UI's interface to the call recorder.
 *
 * All state here belongs to the main thread. The recorder service (its own process) is only called
 * from a short-lived worker thread, one operation at a time, so a slow or broken recorder can never
 * block or stop the in-call screen. Every decision is made in one place, evaluate().
 */
public class CallRecorder implements CallList.Listener {
  public static final String TAG = "CallRecorder";

  public static final String[] REQUIRED_PERMISSIONS = new String[] {
    android.Manifest.permission.RECORD_AUDIO
  };

  /** Switch in the Phone app's settings; device protected default preferences; on when never set. */
  public static final String PREF_AUTO = "call_recording_auto";

  // DialerCallState values
  private static final int STATE_INVALID = 0;
  private static final int STATE_IDLE = 2;
  private static final int STATE_ACTIVE = 3;
  private static final int STATE_ONHOLD = 8;
  private static final int STATE_DISCONNECTING = 9;
  private static final int STATE_DISCONNECTED = 10;
  private static final int STATE_CONFERENCED = 11;

  private static final int MAX_FAILURES = 3;
  private static final long RETRY_MS = 1500;
  private static final int UPDATE_INTERVAL = 500;

  private static final HashMap<String, Boolean> RECORD_ALLOWED_STATE_BY_COUNTRY = new HashMap<>();

  private static CallRecorder instance = null;
  private Context context;
  private boolean initialized = false;
  private ICallRecorderService service = null;

  /** A start or stop is running on the worker thread. */
  private boolean busy = false;
  /** Id of the call being recorded, null when not recording. */
  private String recordedCallId = null;
  private long recordingStartTime;
  /** Calls for which the owner pressed "stop": not started again by itself. */
  private final HashSet<String> stoppedByUser = new HashSet<>();
  private final HashMap<String, Integer> failures = new HashMap<>();
  private long nextTryTime = 0;

  private final HashSet<RecordingProgressListener> progressListeners = new HashSet<>();
  private final Handler handler = new Handler(Looper.getMainLooper());

  private final ServiceConnection connection = new ServiceConnection() {
    @Override
    public void onServiceConnected(ComponentName name, IBinder binder) {
      service = ICallRecorderService.Stub.asInterface(binder);
      evaluate();
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
      // The recorder process died; the system starts it again and reconnects.
      service = null;
      if (recordedCallId != null) {
        addFailure(recordedCallId);
        setNotRecording();
      }
    }
  };

  private final Runnable evaluateTask = this::evaluate;

  public static CallRecorder getInstance() {
    if (instance == null) {
      instance = new CallRecorder();
    }
    return instance;
  }

  public boolean isEnabled() {
    return CallRecorderService.isEnabled(context);
  }

  public boolean canRecordInCurrentCountry() {
    if (!isEnabled()) {
      return false;
    }
    if (RECORD_ALLOWED_STATE_BY_COUNTRY.isEmpty()) {
      loadAllowedStates();
    }

    String currentCountryIso = GeoUtil.getCurrentCountryIso(context);
    Boolean allowedState = RECORD_ALLOWED_STATE_BY_COUNTRY.get(currentCountryIso);

    return allowedState != null && allowedState;
  }

  private CallRecorder() {
    CallList.getInstance().addListener(this);
  }

  public void setUp(Context context) {
    this.context = context.getApplicationContext();
  }

  private void initialize() {
    if (isEnabled() && !initialized) {
      initialized = true;
      context.bindService(new Intent(context, CallRecorderService.class), connection,
          Context.BIND_AUTO_CREATE);
    }
  }

  private void uninitialize() {
    if (initialized) {
      initialized = false;
      // Unbinding gives no callback. A kept reference would point to a destroyed service.
      service = null;
      context.unbindService(connection);
    }
  }

  //
  // Record button
  //

  /** The owner pressed "record". The result is shown through the progress listeners. */
  public boolean startRecording(final String phoneNumber, final long creationTime) {
    DialerCall call = CallList.getInstance().getActiveCall();
    if (call == null) {
      return false;
    }
    stoppedByUser.removeAll(idsOf(call));
    failures.remove(call.getId());
    if (service == null || busy || recordedCallId != null) {
      return false;
    }
    if (isEmergency(call)) {
      showFailure();
      return false;
    }
    start(call.getId(), phoneNumber, creationTime, true);
    return true;
  }

  /** The owner pressed "stop": stop, and leave this call alone from now on. */
  public void finishRecording() {
    DialerCall call = CallList.getInstance().getActiveCall();
    if (call != null) {
      stoppedByUser.addAll(idsOf(call));
    }
    if (recordedCallId != null) {
      stoppedByUser.add(recordedCallId);
      if (!busy) {
        stop();
      }
    }
  }

  public boolean isRecording() {
    return recordedCallId != null;
  }

  //
  // Recorder operations
  //

  private void start(final String callId, final String number, final long creationTime,
      final boolean byUser) {
    final ICallRecorderService target = service;
    runOperation(() -> {
      boolean started = false;
      try {
        started = target.startRecording(number, creationTime);
      } catch (RemoteException | RuntimeException e) {
        Log.w(TAG, "Failed to start recording", e);
      }
      final boolean ok = started;
      handler.post(() -> onStartFinished(target, callId, byUser, ok));
    });
  }

  private void onStartFinished(ICallRecorderService target, String callId, boolean byUser,
      boolean ok) {
    busy = false;
    if (ok && target == service) {
      failures.remove(callId);
      recordedCallId = callId;
      recordingStartTime = System.currentTimeMillis();
      for (RecordingProgressListener l : new ArrayList<>(progressListeners)) {
        notifyStarted(l);
      }
      handler.removeCallbacks(updateRecordingProgressTask);
      updateRecordingProgressTask.run();
    } else {
      if (byUser) {
        failures.put(callId, MAX_FAILURES);
      } else {
        addFailure(callId);
      }
      if (failures.get(callId) == MAX_FAILURES) {
        showFailure();
      }
    }
    // The call may have ended or changed in the meantime.
    evaluate();
  }

  private void stop() {
    final ICallRecorderService target = service;
    setNotRecording();
    if (target == null) {
      return;
    }
    runOperation(() -> {
      CallRecording recording = null;
      try {
        recording = target.stopRecording();
        if (recording != null && !TextUtils.isEmpty(recording.phoneNumber)) {
          CallRecordingDataStore dataStore = new CallRecordingDataStore();
          dataStore.open(context);
          dataStore.putRecording(recording);
          dataStore.close();
        }
      } catch (RemoteException | RuntimeException e) {
        Log.w(TAG, "Failed to stop recording", e);
      }
      final CallRecording result = recording;
      handler.post(() -> onStopFinished(result));
    });
  }

  private void onStopFinished(CallRecording recording) {
    busy = false;
    if (recording != null && TextUtils.isEmpty(recording.phoneNumber)) {
      // Data store is an index by number so that we can link recordings in the
      // call detail page.  If phone number is not available (conference call or
      // unknown number) then just display a toast.
      showToast(context.getResources().getString(
          R.string.call_recording_file_location, recording.fileName));
    }
    evaluate();
  }

  private void runOperation(Runnable operation) {
    busy = true;
    try {
      new Thread(operation, "CallRecorderOperation").start();
    } catch (Throwable t) {
      busy = false;
      Log.w(TAG, "Could not run recorder operation", t);
    }
  }

  private void addFailure(String callId) {
    Integer count = failures.get(callId);
    failures.put(callId, count == null ? 1 : count + 1);
    nextTryTime = SystemClock.elapsedRealtime() + RETRY_MS;
    handler.removeCallbacks(evaluateTask);
    handler.postDelayed(evaluateTask, RETRY_MS + 50);
  }

  private void setNotRecording() {
    recordedCallId = null;
    handler.removeCallbacks(updateRecordingProgressTask);
    for (RecordingProgressListener l : new ArrayList<>(progressListeners)) {
      try {
        l.onStopRecording();
      } catch (RuntimeException e) {
        Log.w(TAG, "Listener failed", e);
      }
    }
  }

  //
  // Decisions
  //

  /** Compares what should be recorded with what is being recorded, and does one step. */
  private void evaluate() {
    try {
      evaluateInternal();
    } catch (RuntimeException e) {
      // Recording must never disturb a call.
      Log.e(TAG, "Recording decision failed", e);
    }
  }

  private void evaluateInternal() {
    if (context == null || busy) {
      return; // evaluated again when the running operation is finished
    }
    CallList callList = CallList.getInstance();
    if (recordedCallId != null) {
      if (stoppedByUser.contains(recordedCallId) || !isStillActive(callList, recordedCallId)) {
        stop();
      }
      return;
    }

    DialerCall call = callList.getActiveCall();
    if (call == null) {
      if (callList.getActiveOrBackgroundCall() == null) {
        stoppedByUser.clear();
        failures.clear();
        nextTryTime = 0;
        handler.removeCallbacks(evaluateTask);
        uninitialize();
      }
      return;
    }
    // The recorder and the shared storage do not exist before the first unlock after a restart.
    if (!context.getSystemService(UserManager.class).isUserUnlocked()) {
      // Unlocking during the call changes nothing in the call list, so look again.
      handler.removeCallbacks(evaluateTask);
      handler.postDelayed(evaluateTask, 3000);
      return;
    }
    initialize();
    if (service != null && shouldRecordByItself(call)) {
      start(call.getId(), call.getNumber(), call.getCreationTimeMillis(), false);
    }
  }

  private boolean shouldRecordByItself(DialerCall call) {
    Integer failed = failures.get(call.getId());
    if (failed != null
        && (failed >= MAX_FAILURES || SystemClock.elapsedRealtime() < nextTryTime)) {
      return false;
    }
    for (String id : idsOf(call)) {
      if (stoppedByUser.contains(id)) {
        return false;
      }
    }
    return isAutoEnabled(context)
        && !call.isVideoCall()
        && isSimCall(call)
        && !isEmergency(call)
        && canRecordInCurrentCountry();
  }

  public static boolean isAutoEnabled(Context context) {
    SharedPreferences prefs = context.createDeviceProtectedStorageContext()
        .getSharedPreferences(context.getPackageName() + "_preferences", Context.MODE_PRIVATE);
    return prefs.getBoolean(PREF_AUTO, true);
  }

  private static boolean isSimCall(DialerCall call) {
    PhoneAccountHandle account = call.getAccountHandle();
    return account == null
        || "com.android.phone".equals(account.getComponentName().getPackageName());
  }

  /** When in doubt this says yes, so that an emergency call is never recorded. */
  private boolean isEmergency(DialerCall call) {
    try {
      if (call.isEmergencyCall()
          || call.hasProperty(Call.Details.PROPERTY_EMERGENCY_CALLBACK_MODE)) {
        return true;
      }
      String number = call.getNumber();
      if (!TextUtils.isEmpty(number)
          && context.getSystemService(TelephonyManager.class).isEmergencyNumber(number)) {
        return true;
      }
      for (Object id : call.getChildCallIds()) {
        DialerCall child = CallList.getInstance().getCallById((String) id);
        if (child != null && child.isEmergencyCall()) {
          return true;
        }
      }
      return false;
    } catch (RuntimeException e) {
      Log.w(TAG, "Could not check for an emergency call", e);
      return true;
    }
  }

  private static boolean isStillActive(CallList callList, String callId) {
    DialerCall call = callList.getCallById(callId);
    if (call == null) {
      return false;
    }
    int state = call.getState();
    if (state == STATE_CONFERENCED) {
      // Part of a conference: what counts is whether the conference is active.
      DialerCall conference = null;
      try {
        conference = callList.getCallById(call.getParentId());
      } catch (RuntimeException e) {
        // The conference is not in the list yet.
      }
      state = conference == null ? STATE_ACTIVE : conference.getState();
    }
    return state != STATE_ONHOLD && state != STATE_DISCONNECTING && state != STATE_DISCONNECTED
        && state != STATE_IDLE && state != STATE_INVALID;
  }

  /** The call's own id and, for a conference, the ids of the calls in it. */
  private static List<String> idsOf(DialerCall call) {
    ArrayList<String> ids = new ArrayList<>();
    ids.add(call.getId());
    for (Object id : call.getChildCallIds()) {
      ids.add((String) id);
    }
    return ids;
  }

  private void showFailure() {
    showToast(context.getResources().getString(R.string.call_recording_failed_message));
  }

  private void showToast(String text) {
    Toast.makeText(context, text, Toast.LENGTH_SHORT).show();
  }

  //
  // Call list listener methods.
  //
  @Override
  public void onIncomingCall(DialerCall call) {
    // do nothing
  }

  @Override
  public void onCallListChange(final CallList callList) {
    evaluate();
  }

  @Override
  public void onDisconnect(final DialerCall call) {
    evaluate();
  }

  @Override
  public void onUpgradeToVideo(DialerCall call) {}

  @Override
  public void onSessionModificationStateChange(DialerCall call) {}

  @Override
  public void onWiFiToLteHandover(DialerCall call) {}

  @Override
  public void onHandoverToWifiFailed(DialerCall call) {}

  @Override
  public void onInternationalCallOnWifi(DialerCall call) {}

  // allow clients to listen for recording progress updates
  public interface RecordingProgressListener {
    void onStartRecording();
    void onStopRecording();
    void onRecordingTimeProgress(long elapsedTimeMs);
  }

  public void addRecordingProgressListener(RecordingProgressListener listener) {
    progressListeners.add(listener);
    if (recordedCallId != null) {
      // The in-call screen was opened while a recording is already running: show it.
      notifyStarted(listener);
    }
  }

  public void removeRecordingProgressListener(RecordingProgressListener listener) {
    progressListeners.remove(listener);
  }

  private void notifyStarted(RecordingProgressListener listener) {
    try {
      listener.onStartRecording();
      listener.onRecordingTimeProgress(System.currentTimeMillis() - recordingStartTime);
    } catch (RuntimeException e) {
      Log.w(TAG, "Listener failed", e);
    }
  }

  private final Runnable updateRecordingProgressTask = new Runnable() {
    @Override
    public void run() {
      if (recordedCallId == null) {
        return;
      }
      long elapsed = System.currentTimeMillis() - recordingStartTime;
      for (RecordingProgressListener l : new ArrayList<>(progressListeners)) {
        try {
          l.onRecordingTimeProgress(elapsed);
        } catch (RuntimeException e) {
          Log.w(TAG, "Listener failed", e);
        }
      }
      handler.postDelayed(this, UPDATE_INTERVAL);
    }
  };

  private void loadAllowedStates() {
    XmlResourceParser parser = context.getResources().getXml(R.xml.call_record_states);
    try {
        // Consume all START_DOCUMENT which can appear more than once.
        while (parser.next() == XmlPullParser.START_DOCUMENT) {}

        parser.require(XmlPullParser.START_TAG, null, "call-record-allowed-flags");

        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.getEventType() != XmlPullParser.START_TAG) {
                continue;
            }
            parser.require(XmlPullParser.START_TAG, null, "country");

            String iso = parser.getAttributeValue(null, "iso");
            String allowed = parser.getAttributeValue(null, "allowed");
            if (iso != null && ("true".equals(allowed) || "false".equals(allowed))) {
                for (String splittedIso : iso.split(",")) {
                    RECORD_ALLOWED_STATE_BY_COUNTRY.put(
                            splittedIso.toUpperCase(Locale.US), Boolean.valueOf(allowed));
                }
            } else {
                throw new XmlPullParserException("Unexpected country specification", parser, null);
            }
        }
        Log.d(TAG, "Loaded " + RECORD_ALLOWED_STATE_BY_COUNTRY.size() + " country records");
    } catch (XmlPullParserException | IOException e) {
        Log.e(TAG, "Could not parse allowed country list", e);
        RECORD_ALLOWED_STATE_BY_COUNTRY.clear();
    } finally {
        parser.close();
    }
  }
}
