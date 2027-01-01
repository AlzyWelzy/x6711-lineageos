#!/usr/bin/env python3
"""check-image.py IMAGE : independent check of the Google phone apps inside a finished image. Read only. Exit 0 = good."""
import hashlib, os, re, subprocess, sys, tempfile, xml.dom.minidom, zipfile
W = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, W); import permcalc
I = sys.argv[1]; BT = W + "/../builtinrec/dl/sdk/b/android-37.0"; P = "/system/product"; bad = 0
def dbg(c): return subprocess.run(["debugfs", "-R", c, I], capture_output=True).stdout
def ls(p): return [l.split("/")[5] for l in dbg(f"ls -p {p}").decode(errors="replace").splitlines() if len(l.split("/")) > 5 and l.split("/")[5] not in ("", ".", "..")]
def ok(c, t):
    global bad; print("PASS" if c else "FAIL", t); bad += not c
CERT = {"GoogleDialer": ("com.google.android.dialer", "e2d049f3a01192f620b1240615fa8c13badc553c22bc6fddfca45c84d8fc545d"), "PrebuiltBugle": ("com.google.android.apps.messaging", "3284b53cbc699d6adf924945cc5a26dc5a0066b1d6767ffcd7bca44d0ea9fab8"),
        "GoogleContacts": ("com.google.android.contacts", "609c2be652b16855743e427399d3b05ff57a82b09709bbb1dc3a9890a6dad478")}
allow = {}
for f in ls(P + "/etc/permissions"):
    d = dbg(f"cat {P}/etc/permissions/{f}"); x = xml.dom.minidom.parseString(d)
    for e in x.getElementsByTagName("privapp-permissions"): allow.setdefault(e.getAttribute("package"), set()).update(q.getAttribute("name") for q in e.getElementsByTagName("permission"))
plat = permcalc.platform(); live = {l.split(None, 1)[0] for l in open(W + "/../w8-features/permissions-of-test7.txt") if "privileged" in l}
with tempfile.TemporaryDirectory(dir=W + "/tmp") as t:
    for d, (pkg, cert) in CERT.items():
        b = f"{P}/{'app' if d == 'GoogleContacts' else 'priv-app'}/{d}"; fs = ls(b); ok(d + ".apk" in fs, f"{b}: {len(fs)} files"); splits = set(); need = ""
        for f in fs:
            subprocess.run(["debugfs", "-R", f"dump {b}/{f} {t}/a.apk", I], capture_output=True); a = t + "/a.apk"
            r = subprocess.run([BT + "/apksigner", "verify", "--print-certs", "--min-sdk-version", "37", a], capture_output=True, text=True)
            g = subprocess.run([BT + "/aapt2", "dump", "badging", a], capture_output=True, text=True, errors="replace").stdout.split("\n")[0]
            m = re.search(r"split='([^']+)'", g); splits.add(m.group(1) if m else None); ok(r.returncode == 0 and cert in r.stdout and f"name='{pkg}'" in g, f"  {f} full signature valid, Google certificate {cert[:8]}, {pkg}")
            z = zipfile.ZipFile(a); ok(all(i.compress_type == 0 for i in z.infolist() if i.filename.endswith((".so", ".dex")) or i.filename == "resources.arsc"), "    libraries, code and resources stored uncompressed")
            if m is None:
                q = {n for n in permcalc.requested(a) if n in live or n in plat and (plat[n] & 0x10 or plat[n] & 15 == 3)}
                if "priv-app" in b: ok(not q - allow.get(pkg, set()), f"    all {len(q)} privileged permissions listed {q - allow.get(pkg, set()) or ''}")
                need = subprocess.run([BT + "/aapt2", "dump", "xmltree", "--file", "AndroidManifest.xml", a], capture_output=True, text=True).stdout
        if "base__abi" in need: ok({"config.arm64_v8a", "config.xxhdpi"} <= splits, "  the required processor and screen parts are there")
for p in ("priv-app/Dialer", "priv-app/Contacts", "app/messaging", "priv-app/BCR"): ok(b"Inode:" not in dbg(f"stat {P}/{p}"), "gone: " + p)
ok(b"Inode:" in dbg(f"stat {P}/framework/com.google.android.dialer.support.jar"), "required library com.google.android.dialer.support present")
o = [f for f in ls(P + "/overlay") if re.search(r"Dialer__|Contacts__|messaging__", f)]; ok(not o, f"no overlay for a removed app {o or ''}")
left = []
for d in (P + "/etc/permissions", P + "/etc/sysconfig", P + "/etc/default-permissions", "/system/etc/permissions", "/system/etc/sysconfig", "/system/system_ext/etc/permissions", "/system/system_ext/etc/sysconfig", "/system/bin", "/system/etc/init"):
    for f in ls(d):
        if d == "/system/bin" and not f.endswith(".sh"): continue
        c = dbg(f"cat {d}/{f}")
        if re.search(rb"(?<![\w.])com\.android\.(dialer|messaging|contacts)(?![\w.])", c): left.append(d + "/" + f)
ok(not left, f"no rule or script names a removed app {left or ''}")
for f in ("permissions/privapp-permissions", "default-permissions/default-permissions", "sysconfig/sysconfig"): xml.dom.minidom.parseString(dbg(f"cat {P}/etc/{f}-x6711-googlephone.xml"))
open(W + "/tmp/ov.apk", "wb").write(dbg(f"cat {P}/overlay/X6711GooglePhoneOverlay.apk")); r = subprocess.run([BT + "/aapt2", "dump", "resources", W + "/tmp/ov.apk"], capture_output=True, text=True).stdout
fw = open(W + "/tmp/fwres.txt", errors="replace").read()
for k in ("config_defaultDialer", "config_defaultSms", "default_sms_application", "config_systemContacts"): ok(f"string/{k}\n" in r and re.search(rf"string/{k}\b", fw) is not None, "overlay value matches a framework string: " + k)
sys.exit(1 if bad else print("ALL GOOD") or 0)
