#!/usr/bin/env python3
"""Rebuild Aperture.apk so it opens the front camera first (the rear camera of this phone is dead). One constant changes in one dex."""
import os, re, shutil, subprocess, sys, zipfile
B = os.environ["X6711_ROOT"] + "/work-plan/camfront"; D = os.environ["X6711_ROOT"] + "/work-plan/builtinrec/dl"; BT = D + "/sdk/b/android-37.0"; K = os.environ["X6711_ROOT"] + "/keys/x6711-app"; T = B + "/tmp"; IN = B + "/orig/Aperture.apk"; OUT = B + "/Aperture.apk"
def run(*a):
    r = subprocess.run(a, capture_output=True, text=True)
    if r.returncode: sys.exit(f"{a[:4]}: {r.stdout[-1500:]}{r.stderr[-1500:]}")
z = zipfile.ZipFile(IN); C = "Lorg/lineageos/aperture/repositories/PreferencesRepository;"
dx = [n for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n)]; hit = None
for n in dx:
    open(f"{T}/{n}", "wb").write(z.read(n)); o = f"{T}/s-{n}"; shutil.rmtree(o, ignore_errors=True); run("java", "-jar", D + "/smali/baksmali.jar", "d", "--api", "35", "-o", o, f"{T}/{n}")
    if os.path.exists(o + "/org/lineageos/aperture/repositories/PreferencesRepository.smali"): hit = n
F = f"{T}/s-{hit}/org/lineageos/aperture/repositories/PreferencesRepository.smali"; s = open(F).read()
a = "Lorg/lineageos/aperture/models/CameraFacing;->BACK:Lorg/lineageos/aperture/models/CameraFacing;"; i = s.index('"last_camera_facing"')
st = s.rindex(".method", 0, i); m = s[st:i]; assert m.count(a) == 1, m.count(a); s = s[:st] + m.replace(a, a.replace("->BACK", "->FRONT")) + s[i:]; open(F, "w").write(s)
run("java", "-jar", D + "/smali/smali.jar", "a", "--api", "34", "-o", T + "/new.dex", f"{T}/s-{hit}")
with zipfile.ZipFile(T + "/u.apk", "w") as w:
    for e in z.infolist():
        d = open(T + "/new.dex", "rb").read() if e.filename == hit else z.read(e)
        x = zipfile.ZipInfo(e.filename, e.date_time); x.compress_type = e.compress_type; x.external_attr = e.external_attr; w.writestr(x, d, compresslevel=9)
run(BT + "/zipalign", "-f", "-P", "16", "4", T + "/u.apk", T + "/a.apk")
run(BT + "/apksigner", "sign", "--key", K + ".pk8", "--cert", K + ".x509.pem", "--min-sdk-version", "35", "--v4-signing-enabled", "false", "--out", OUT, T + "/a.apk")
run("java", "-jar", D + "/smali/baksmali.jar", "d", "--api", "35", "-o", T + "/chk", T + "/new.dex"); print("rebuilt", hit, os.path.getsize(OUT))
