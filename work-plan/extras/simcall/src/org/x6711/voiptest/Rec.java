package org.x6711.voiptest;
import android.app.Activity; import android.content.*; import android.media.*; import android.net.Uri; import android.os.*; import android.provider.MediaStore; import android.util.Log; import android.webkit.MimeTypeMap;
/** Same steps as the Phone app's recorder, with the microphone, to see why a recording is not published. */
public class Rec extends Activity { static final String T = "X6711Rec";
  @Override protected void onCreate(Bundle b) { super.onCreate(b); new Thread(() -> { for (int v = 0; v < 3; v++) one(v); runOnUiThread(this::finish); }).start(); }
  void one(int variant) { try { String n = "+910000000000_t" + variant + "_" + System.currentTimeMillis() + ".amr"; ContentValues c = new ContentValues(); c.put("relative_path", "Recordings/Call recordings"); c.put("_display_name", n); c.put("datetaken", System.currentTimeMillis()); c.put("is_pending", 1);
      String x = MimeTypeMap.getFileExtensionFromUrl(n); c.put("mime_type", x.isEmpty() ? "audio/*" : MimeTypeMap.getSingleton().getMimeTypeFromExtension(x)); Log.i(T, variant + " mime " + c.get("mime_type"));
      Uri u = getContentResolver().insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c); ParcelFileDescriptor p = getContentResolver().openFileDescriptor(u, "w");
      MediaRecorder r = new MediaRecorder(this); r.setAudioSource(1); r.setOutputFormat(MediaRecorder.OutputFormat.AMR_WB); r.setAudioEncoder(MediaRecorder.AudioEncoder.AMR_WB); r.setOutputFile(p.getFileDescriptor()); r.prepare(); r.start(); if (variant != 1) p.close(); Thread.sleep(1200); r.stop(); r.reset(); r.release(); if (variant == 1) p.close();
      ContentValues d = new ContentValues(); d.put("is_pending", 0); for (int k = 0; k < 3; k++) { int m = getContentResolver().update(u, d, null, null); Log.i(T, variant + " update " + k + " rows=" + m); if (m > 0) break; Thread.sleep(700); }
    } catch (Exception e) { Log.e(T, variant + " failed", e); } } }
