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
 * Changed for the X6711 ROM: every failure is contained, very short recordings are cleaned up,
 * a running recording is closed properly when the Phone app goes away, and publishing is checked,
 * repeated and made up for later.
 */

package com.android.dialer.callrecord.impl;

import android.app.Service;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.Log;

import com.android.dialer.R;
import com.android.dialer.callrecord.CallRecording;
import com.android.dialer.callrecord.ICallRecorderService;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

public class CallRecorderService extends Service {
  private static final String TAG = "CallRecorderService";
  private static final boolean DBG = false;

  private MediaRecorder mMediaRecorder = null;
  private CallRecording mCurrentRecording = null;

  private final SimpleDateFormat DATE_FORMAT = new SimpleDateFormat("yyMMdd_HHmmssSSS");

  private final ICallRecorderService.Stub mBinder = new ICallRecorderService.Stub() {
    @Override
    public CallRecording stopRecording() {
      return stopRecordingInternal();
    }

    @Override
    public boolean startRecording(String phoneNumber, long creationTime) throws RemoteException {
      return startRecordingInternal(phoneNumber, creationTime);
    }

    @Override
    public boolean isRecording() throws RemoteException {
      return mMediaRecorder != null;
    }

    @Override
    public CallRecording getActiveRecording() throws RemoteException {
      return mCurrentRecording;
    }
  };

  @Override
  public void onCreate() {
    if (DBG) Log.d(TAG, "Creating CallRecorderService");
    new Thread(this::publishLeftovers, "PublishLeftovers").start();
  }

  @Override
  public IBinder onBind(Intent intent) {
    return mBinder;
  }

  private int getAudioSource() {
    return getResources().getInteger(R.integer.call_recording_audio_source);
  }

  private int getAudioFormatChoice() {
    // This replicates PreferenceManager.getDefaultSharedPreferences, except
    // that we need multi process preferences, as the pref is written in a separate
    // process (com.android.dialer vs. com.android.incallui)
    final String prefName = getPackageName() + "_preferences";
    final SharedPreferences prefs = createDeviceProtectedStorageContext()
            .getSharedPreferences(prefName, MODE_MULTI_PROCESS);

    try {
      String value = prefs.getString(getString(R.string.call_recording_format_key), null);
      if (value != null) {
        return Integer.parseInt(value);
      }
    } catch (NumberFormatException e) {
      // ignore and fall through
    }
    return 0;
  }

  private synchronized boolean startRecordingInternal(String phoneNumber, long creationTime) {
    if (mMediaRecorder != null) {
      if (DBG) {
        Log.d(TAG, "Start called with recording in progress, stopping  current recording");
      }
      stopRecordingInternal();
    }

    if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
        != PackageManager.PERMISSION_GRANTED) {
      Log.w(TAG, "Record audio permission not granted, can't record call");
      return false;
    }

    if (DBG) Log.d(TAG, "Starting recording");

    mMediaRecorder = new MediaRecorder(getApplicationContext());
    try {
      int audioSource = getAudioSource();
      int formatChoice = getAudioFormatChoice();
      if (DBG) Log.d(TAG, "Creating media recorder with audio source " + audioSource);
      mMediaRecorder.setAudioSource(audioSource);
      mMediaRecorder.setOutputFormat(formatChoice == 0
          ? MediaRecorder.OutputFormat.AMR_WB : MediaRecorder.OutputFormat.MPEG_4);
      mMediaRecorder.setAudioEncoder(formatChoice == 0
          ? MediaRecorder.AudioEncoder.AMR_WB : MediaRecorder.AudioEncoder.AAC);
    } catch (RuntimeException e) {
      Log.w(TAG, "Error initializing media recorder", e);
      releaseRecorder();
      return false;
    }

    String fileName = generateFilename(phoneNumber);
    Uri uri = null;
    ParcelFileDescriptor pfd = null;
    try {
      uri = getContentResolver().insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
              CallRecording.generateMediaInsertValues(fileName, creationTime));
      if (uri == null) {
        throw new IOException("Could not create a file for the recording");
      }
      long mediaId = Long.parseLong(uri.getLastPathSegment());
      pfd = getContentResolver().openFileDescriptor(uri, "w");
      if (pfd == null) {
        throw new IOException("Opening file for URI " + uri + " failed");
      }
      mMediaRecorder.setOutputFile(pfd.getFileDescriptor());
      mMediaRecorder.prepare();
      mMediaRecorder.start();

      mCurrentRecording = new CallRecording(phoneNumber, creationTime,
              fileName, System.currentTimeMillis(), mediaId);
      return true;
    } catch (IOException | RuntimeException e) {
      Log.w(TAG, "Could not start recording", e);
      releaseRecorder();
      deleteFile(uri);
      return false;
    } finally {
      // the recorder holds its own copy of the descriptor
      close(pfd);
    }
  }

  private synchronized CallRecording stopRecordingInternal() {
    CallRecording recording = mCurrentRecording;
    if (DBG) Log.d(TAG, "Stopping current recording");
    if (mMediaRecorder != null) {
      boolean stopped = false;
      try {
        mMediaRecorder.stop();
        stopped = true;
      } catch (RuntimeException e) {
        // also thrown when the call was too short to contain any sound
        Log.w(TAG, "Exception stopping media recorder", e);
      }
      releaseRecorder();
      mCurrentRecording = null;

      if (recording != null) {
        Uri uri = ContentUris.withAppendedId(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, recording.mediaId);
        if (!stopped && isEmptyFile(uri)) {
          deleteFile(uri);
          return null;
        }
        publish(uri);
      }
    }
    return recording;
  }

  /** Makes a finished recording visible. Without this step the file stays hidden and expires. */
  private boolean publish(Uri uri) {
    for (int attempt = 1; attempt <= 3; attempt++) {
      try {
        int rows = getContentResolver().update(uri, CallRecording.generateCompletedValues(),
            null, null);
        if (rows > 0) {
          Log.i(TAG, "Recording published, attempt " + attempt);
          return true;
        }
        Log.w(TAG, "Publishing changed nothing, attempt " + attempt);
      } catch (RuntimeException e) {
        Log.w(TAG, "Could not publish the recording, attempt " + attempt, e);
      }
      SystemClock.sleep(300);
    }
    return false;
  }

  /** Publishes recordings that an earlier run could not finish (app killed, phone switched off). */
  private void publishLeftovers() {
    // Only the search holds the lock. Publishing can take a while and must not delay a new call.
    for (long id : findLeftovers()) {
      Uri uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id);
      if (isEmptyFile(uri)) {
        deleteFile(uri);
      } else {
        Log.i(TAG, "Finishing an earlier recording");
        publish(uri);
      }
    }
  }

  private synchronized List<Long> findLeftovers() {
    List<Long> found = new ArrayList<>();
    Bundle args = new Bundle();
    args.putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_ONLY);
    args.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "owner_package_name=?");
    args.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
        new String[] { getPackageName() });
    try (Cursor c = getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        new String[] { "_id" }, args, null)) {
      while (c != null && c.moveToNext()) {
        long id = c.getLong(0);
        if (mCurrentRecording != null && mCurrentRecording.mediaId == id) {
          continue;
        }
        found.add(id);
      }
    } catch (RuntimeException e) {
      Log.w(TAG, "Could not look for unfinished recordings", e);
    }
    return found;
  }

  private void releaseRecorder() {
    MediaRecorder recorder = mMediaRecorder;
    mMediaRecorder = null;
    if (recorder != null) {
      try {
        recorder.reset();
      } catch (RuntimeException e) {
        Log.w(TAG, "Exception resetting media recorder", e);
      }
      recorder.release();
    }
  }

  /** True when the file holds no more than a file header. */
  private boolean isEmptyFile(Uri uri) {
    ParcelFileDescriptor pfd = null;
    try {
      pfd = getContentResolver().openFileDescriptor(uri, "r");
      return pfd != null && pfd.getStatSize() < 1024;
    } catch (IOException | RuntimeException e) {
      return false;
    } finally {
      close(pfd);
    }
  }

  private void deleteFile(Uri uri) {
    if (uri != null) {
      try {
        getContentResolver().delete(uri, null, null);
      } catch (RuntimeException e) {
        Log.w(TAG, "Could not delete the empty recording", e);
      }
    }
  }

  private static void close(ParcelFileDescriptor pfd) {
    if (pfd != null) {
      try {
        pfd.close();
      } catch (IOException e) {
        // nothing to do
      }
    }
  }

  @Override
  public void onDestroy() {
    // The Phone app is gone or let go of us: close a recording that is still running.
    stopRecordingInternal();
    super.onDestroy();
    if (DBG) Log.d(TAG, "Destroying CallRecorderService");
  }

  private String generateFilename(String number) {
    String timestamp = DATE_FORMAT.format(new Date());

    if (TextUtils.isEmpty(number)) {
      number = "unknown";
    }

    int formatChoice = getAudioFormatChoice();
    String extension = formatChoice == 0 ? ".amr" : ".m4a";
    return number + "_" + timestamp + extension;
  }

  public static boolean isEnabled(Context context) {
    return context.getResources().getBoolean(R.bool.call_recording_enabled);
  }
}
