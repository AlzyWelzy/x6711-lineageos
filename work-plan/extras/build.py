#!/usr/bin/env python3
"""build.py [test]: builds X6711Extras.apk (or, with test, the call simulator used to check the recorder)."""
import glob, os, shutil, subprocess, sys
E = os.environ["X6711_ROOT"] + "/work-plan/extras"; S = os.environ["X6711_ROOT"] + "/work-plan/builtinrec/dl/sdk"; BT = S + "/b/android-37.0"; AJ = S + "/p/android-37.0/android.jar"; K = os.environ["X6711_ROOT"] + "/keys/x6711-app"
t = len(sys.argv) > 1; D = E + ("/simcall" if t else ""); T = E + ("/tmp-sim" if t else "/tmp"); OUT = E + ("/simcall.apk" if t else "/X6711Extras.apk")
def run(*a):
    r = subprocess.run(a, capture_output=True, text=True, cwd=E); print((r.stdout + r.stderr)[-3000:], end="")
    if r.returncode: sys.exit(f"FAILED {a[0]}")
shutil.rmtree(T, ignore_errors=True); os.makedirs(T + "/cls"); os.makedirs(T + "/gen"); os.makedirs(T + "/dex")
res = []
if os.path.isdir(D + "/res"): run(BT + "/aapt2", "compile", "--dir", D + "/res", "-o", T + "/res.zip"); res = [T + "/res.zip"]
run(BT + "/aapt2", "link", "-I", AJ, "--manifest", D + "/AndroidManifest.xml", "--java", T + "/gen", "-o", T + "/u.apk", *res)
src = [f for d in (D + "/src", T + "/gen") for f in glob.glob(d + "/**/*.java", recursive=True)]
run("javac", "-nowarn", "-source", "8", "-target", "8", "-Xlint:-options", "-bootclasspath", AJ + ":" + BT + "/core-lambda-stubs.jar", "-d", T + "/cls", *src)
own = [c for c in glob.glob(T + "/cls/**/*.class", recursive=True) if "/cls/android/" not in c]
run(BT + "/d8", "--release", "--min-api", "36", "--lib", AJ, "--classpath", T + "/cls", "--output", T + "/dex", *own)
import zipfile
with zipfile.ZipFile(T + "/u.apk", "a", zipfile.ZIP_DEFLATED) as z: z.write(T + "/dex/classes.dex", "classes.dex")
run(BT + "/zipalign", "-f", "-P", "16", "4", T + "/u.apk", T + "/a.apk")
run(BT + "/apksigner", "sign", "--key", K + ".pk8", "--cert", K + ".x509.pem", "--min-sdk-version", "36", "--v4-signing-enabled", "false", "--out", OUT, T + "/a.apk")
run("sha256sum", OUT)
