#!/usr/bin/env python3
"""Rebuild Dialer.apk with built-in automatic call recording. Only classes.dex changes; every other entry is copied unchanged.
Needs orig/Dialer.apk (from the image), dl/ (SDK 37, smali 3.0.10) and the key pair in ../../keys. Usage: python3 -I build.py"""
import glob, os, re, shutil, subprocess, sys, zipfile
B = os.environ["X6711_ROOT"] + "/work-plan/builtinrec"; K = os.environ["X6711_ROOT"] + "/keys/x6711-app"
BT = B + "/dl/sdk/b/android-37.0"; AJ = B + "/dl/sdk/p/android-37.0/android.jar"; SM = B + "/dl/smali"; T = B + "/tmp"
DIAG = sys.argv[1:] == ["diag"]  # test copy: "am start-service" records 2.5 s from the microphone
OUT = T + "/Dialer-diag.apk" if DIAG else B + "/files/system/product/priv-app/Dialer/Dialer.apk"
def run(*a):
    r = subprocess.run(a, capture_output=True, text=True, cwd=B)
    if r.returncode: sys.exit(f"{a[:4]}: {r.stdout[-2000:]}{r.stderr[-2000:]}")
    return r.stdout + r.stderr
def fresh(d): shutil.rmtree(d, ignore_errors=True); os.makedirs(d); return d
# 1. compile the changed classes
cls = fresh(T + "/cls"); sj = fresh(T + "/srcjava") + "/src"; shutil.copytree(B + "/src", sj)
if DIAG:
    f = sj + "/app/com/android/dialer/callrecord/impl/CallRecorderService.java"; s = open(f).read(); h = "  @Override\n  public IBinder onBind("; assert s.count(h) == 1 and s.count("return getResources().getInteger(R.integer.call_recording_audio_source);") == 1
    s = s.replace("return getResources().getInteger(R.integer.call_recording_audio_source);", "return 1;")
    open(f, "w").write(s.replace(h, """  @Override
  public int onStartCommand(Intent i, int f, int id) {
    new Thread(() -> { Log.i(TAG, "DIAG start " + startRecordingInternal("+910000000000", System.currentTimeMillis())); SystemClock.sleep(2500); Log.i(TAG, "DIAG stopping"); stopRecordingInternal(); Log.i(TAG, "DIAG stopped"); stopSelf(); }).start();
    return START_NOT_STICKY;
  }

""" + h))
src = [f for d in ("app", "stubs") for f in glob.glob(f"{sj}/{d}/**/*.java", recursive=True)]
run("javac", "-source", "8", "-target", "8", "-Xlint:-options", "-bootclasspath", AJ + ":" + BT + "/core-lambda-stubs.jar", "-d", cls, *src)
own = [c for c in glob.glob(cls + "/**/*.class", recursive=True) if re.search(r"/(CallRecorder|CallRecorderService|AutoRecordSetting)(\$[\w$]+)?\.class$", c)]
nd = fresh(T + "/newdex"); run(BT + "/d8", "--release", "--min-api", "29", "--lib", AJ, "--classpath", cls, "--output", nd, *own)
# a constant in a stub would be copied into our classes and silently differ from the real app; only the R numbers may be constants (refcheck.py compares those)
for f in glob.glob(B + "/src/stubs/**/*.java", recursive=True):
    if not f.endswith("/R.java") and re.search(r"final\s+(boolean|byte|char|short|int|long|float|double|String)\s+\w+\s*=(?!\s*null)", open(f).read()): sys.exit(f"constant in stub {f}")
# 2. put them into the disassembled app
o = fresh(T + "/smali-orig"); n = fresh(T + "/smali-own"); m = fresh(T + "/smali-new")
with zipfile.ZipFile(B + "/orig/Dialer.apk") as z: open(T + "/classes.dex", "wb").write(z.read("classes.dex"))
run("java", "-jar", SM + "/baksmali.jar", "d", "--api", "29", "-o", o, T + "/classes.dex")
run("java", "-jar", SM + "/baksmali.jar", "d", "--api", "29", "-o", n, nd + "/classes.dex")
sv = open(n + "/com/android/dialer/callrecord/impl/CallRecorderService.smali").read()
assert sv.count("Lcom/android/dialer/callrecord/CallRecording;->mediaId:J") >= 1, "a stub constant was compiled in: recordings would never be published"
shutil.copytree(o, m, dirs_exist_ok=True)
for f in glob.glob(m + "/com/android/incallui/call/CallRecorder*.smali") + glob.glob(m + "/com/android/dialer/callrecord/impl/CallRecorderService*.smali"): os.remove(f)
shutil.copytree(n, m, dirs_exist_ok=True)
# 3. one line in the settings screen: add the switch after the screen has been built
F = m + "/com/android/dialer/app/settings/SoundSettingsFragment.smali"; s = open(F).read()
i = s.index(".method public onCreatePreferences("); j = s.index(".end method", i); a = s[i:j]; H = "    const-class p2, Landroid/app/NotificationManager;\n"; assert a.count(H) == 1
s = s[:i] + a.replace(H, "    invoke-static {p0}, Lcom/android/dialer/callrecord/AutoRecordSetting;->addTo(Landroidx/preference/PreferenceFragmentCompat;)V\n\n" + H) + s[j:]
open(F, "w").write(s)
run("java", "-jar", SM + "/smali.jar", "a", "--api", "29", "-o", T + "/new.dex", m)
# 4. same archive, other classes.dex
with zipfile.ZipFile(B + "/orig/Dialer.apk") as z, zipfile.ZipFile(T + "/unaligned.apk", "w") as w:
    for e in z.infolist():
        d = open(T + "/new.dex", "rb").read() if e.filename == "classes.dex" else z.read(e)
        x = zipfile.ZipInfo(e.filename, e.date_time); x.compress_type = e.compress_type; x.external_attr = e.external_attr; w.writestr(x, d, compresslevel=9)
run(BT + "/zipalign", "-f", "-P", "16", "4", T + "/unaligned.apk", T + "/aligned.apk")
# 5. sign (v3 like the original, plus v2)
run(BT + "/apksigner", "sign", "--key", K + ".pk8", "--cert", K + ".x509.pem", "--min-sdk-version", "37", "--v1-signing-enabled", "false", "--v2-signing-enabled", "true",
    "--v3-signing-enabled", "true", "--v4-signing-enabled", "false", "--out", OUT, T + "/aligned.apk")
print(run("sha256sum", OUT))
