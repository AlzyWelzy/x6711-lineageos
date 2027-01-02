#!/usr/bin/env python3
"""build-los24.py test|final [SUFFIX] : customise the verified LineageOS 24 bgN4 image for the X6711. Offline, no root.
test  = root and USB debugging open, tracing on (for measuring)
final = debugging needs approval, no root shell, tracing and debug logging off"""
import subprocess, sys, os, re, shutil, hashlib
MODE = sys.argv[1]; assert MODE in ("test", "final")
R = os.environ["X6711_ROOT"] + ""; SRC = R + "/images/los24-a17-bgN4/x/system.img"; P = R + "/images/parts"
OUT = f"{R}/images/rom-los24-{MODE}" + (sys.argv[2] if len(sys.argv) > 2 else ""); W = OUT + "/work"; IMG = OUT + "/system.img"; T = IMG + ".tmp"
os.makedirs(W, exist_ok=True)
if os.path.exists(IMG): sys.exit("refusing to overwrite " + IMG)
def run(*a, ok=(0,), **k):
    r = subprocess.run(a, capture_output=True, **k)
    if r.returncode not in ok: sys.exit(f"{a}: rc={r.returncode} {r.stderr.decode()[-300:]}")
    return r.stdout
def dq(c): return run("debugfs", "-R", c, T).decode(errors="replace")
def dw(cmds):
    run("debugfs", "-w", "-f", "-", T, input="\n".join(cmds).encode() + b"\n")
def exists(p): return "Inode:" in dq(f"stat {p}")
def meta(p):
    s = dq(f"stat {p}"); lab = re.search(r'"(u:object_r:[^\\" \0]+:s0)', dq(f"ea_get {p} security.selinux")).group(1)
    return re.search(r"Mode:\s+(\d+)", s).group(1), re.search(r"Group:\s+(\d+)", s).group(1), lab
def get(p):
    f = W + "/" + p.strip("/").replace("/", "_"); run("debugfs", "-R", f"dump {p} {f}", T)
    d = open(f, "rb").read(); assert d, p; return d
def put(p, data, like):
    """write data to p with the mode, group and label of the existing file `like`, then verify"""
    mode, gid, lab = meta(like); f = W + "/new_" + os.path.basename(p); open(f, "wb").write(data)
    c = [f"rm {p}"] if exists(p) else []
    dw(c + [f"write {f} {p}", f"sif {p} mode 010{mode}", f"sif {p} uid 0", f"sif {p} gid {gid}", f'ea_set {p} security.selinux "{lab}\\000"'])
    assert hashlib.sha256(run("debugfs", "-R", f"cat {p}", T)).digest() == hashlib.sha256(data).digest(), "content " + p
    assert meta(p) == (mode, gid, lab), ("attributes", p, meta(p), (mode, gid, lab)); print("  wrote", p, mode, lab)
def mkdir(p, like):
    mode, gid, lab = meta(like)
    dw([f"mkdir {p}", f"sif {p} mode 004{mode}", f"sif {p} uid 0", f"sif {p} gid {gid}", f'ea_set {p} security.selinux "{lab}\\000"']); assert meta(p) == (mode, gid, lab)
def rmtree(p):
    assert exists(p), p + " not in image"
    for l in dq(f"ls -p {p}").splitlines():
        x = l.split("/")
        if len(x) > 5 and x[5] not in (".", "..", ""):
            q = p + "/" + x[5]; rmtree(q) if x[2].startswith("04") else dw([f"rm {q}"])
    dw([f"rmdir {p}"]); assert not exists(p); print("  removed", p)
def cut(s, a, b, new=""):
    assert s.count(a) == 1, a; i = s.index(a); j = s.index(b, i) + len(b); return s[:i] + new + s[j:]
def setprop(s, k, v):
    n = len(re.findall(rf"(?m)^{re.escape(k)}=.*$", s)); assert n >= 1, k
    return re.sub(rf"(?m)^{re.escape(k)}=.*$", f"{k}={v}", s)
print("source sha256 check"); h = hashlib.file_digest(open(SRC, "rb"), "sha256").hexdigest(); print(" ", h)
run("cp", "--reflink=auto", SRC, T); os.chmod(T, 0o644)
run("e2fsck", "-fy", T, ok=(0, 1)); run("truncate", "-s", "6000M", T); run("resize2fs", T)
# --- calls: leave the vendor modem library alone; never resize the system partition at boot
RW = "/system/bin/rw-system.sh"; s = get(RW).decode()
ANCH = "for f in /vendor/lib/mtk-ril.so /vendor/lib64/mtk-ril.so /vendor/lib/libmtk-ril.so /vendor/lib64/libmtk-ril.so; do\n"
assert s.count(ANCH) == 1; k = s.index(ANCH); e0 = s.index("\ndone\n", k) + 6; blk = s[k:e0]; assert blk.count("AT+EAIC=2") == 1
s = s[:k] + cut(blk, "    # shellcheck disable=SC2010\n", 'mount -o bind "/mnt/phh/$b" "$f"\n') + s[e0:]
s = cut(s, "if ! getprop ro.vendor.build.fingerprint | grep -q -e samsung/;then\n    if mount -o remount,rw /system; then", "    mount -o remount,ro / || true\nfi\n")
# --- first start after an update: the new mark goes to a side file, and x6711-noauto.sh moves it into place when the start has finished. So while a side file is left, the last start was cut short and this one is an update again. Until then the remembered app list of the other build is not used.
UP = '    [ -n "$gsi_fp_file" ] && echo "$gsi_fp" > "$gsi_fp_file"\n    # signal PMS to run post-upgrade steps.\n    resetprop_phh -n persist.pm.mock-upgrade true\n'; UQ = '    [ -f "$gsi_fp_file" ] && prev_gsi_fp="$(cat "$gsi_fp_file")"\n'; assert s.count(UP) == 1 and s.count(UQ + "fi\nif [") == 1
s = s.replace(UP, UP.replace('> "$gsi_fp_file"', '> "$gsi_fp_file.new"') + "    resetprop_phh -n pm.boot.disable_package_cache true\n").replace(UQ, UQ + '    [ -s "$gsi_fp_file.new" ] && prev_gsi_fp=unfinished\n'); assert "[ -s $M.new ] && mv -f $M.new $M " in open(R + "/work-plan/w12-fixes/x6711-noauto.sh").read()
# --- call loudness: full 15 steps in the vendor sound driver + full earpiece level (work-plan/volume, copied to memory at boot, vendor untouched)
VS = open(R + "/work-plan/volume/snippet.sh").read(); assert VS.count("x6711_call_volume") == 2; assert s.count(ANCH) == 1; k = s.index(ANCH); s = s[:k] + VS.rstrip("\n") + "\n" + s[k:]
# --- call loudness part 2: louder received voice (digital gain in the vendor speech table; the vendor limiter stays on) (work-plan/volume2/speech)
SS = open(os.environ.get("X6711_EXTRAS", R + "/work-plan/extras") + "/rom/snippet-speech.sh").read(); assert SS.count("x6711_speech_gain") == 2; assert s.count(ANCH) == 1; k = s.index(ANCH); s = s[:k] + SS.rstrip("\n") + "\n" + s[k:]
# --- smoother scrolling: resting floor for the processor while an app is in front (work-plan/w24-lean, measured)
SP_ = open(R + "/work-plan/w24-lean/snippet-speed.sh").read(); assert SP_.count("x6711_table ") == 3; assert s.count(ANCH) == 1; k = s.index(ANCH); s = s[:k] + SP_.rstrip("\n") + "\n" + s[k:]
assert s.index("\nx6711_call_volume\n") < s.index("\nx6711_speech_gain \"$(cat /metadata") < s.index(ANCH)
assert "EAIC" not in s and "force_cognitive true" in s and "resize2fs /dev/root" not in s
run("sh", "-n", input=s.encode()); put(RW, s.encode(), RW)
# --- hardware compatibility list for this phone's vendor level (5)
M = "/system/etc/vintf/compatibility_matrix.5.xml"; assert not exists(M)
put(M, open(P + "/compatibility_matrix.5.xml", "rb").read(), "/system/etc/vintf/compatibility_matrix.6.xml")
# --- Google Play services: on Android 17 it is an APEX module, already in this image. Never add a GmsCore.apk next to it.
assert exists("/system/product/apex/com.google.android.gmssystem.prodvic.apex") and not exists("/system/product/priv-app/GmsCore")
# Google apps: on by default. X6711_GOOGLE=0 keeps the LineageOS apps (for builds without the Google files, which cannot be published)
GOOGLE = os.environ.get("X6711_GOOGLE", "1") != "0"; print("Google apps:", GOOGLE)
# --- debloat
# MtkInCallService sets call volume on a different (logarithmic) scale; the driver fix above replaces it
for d in ("/system/product/priv-app/Velvet", "/system/product/priv-app/Wellbeing", "/system/app/QcRilAm", "/system/priv-app/MtkInCallService"): rmtree(d)
# no Android Auto and Family Link, plus unused extras (work-plan/debloat). Screen reader and printing: taken out of the owner's own version only
for d in ("/system/product/priv-app/AndroidAutoStub", "/system/product/priv-app/FamilyLinkParentalControls",
          *(("/system/product/app/talkback", "/system/priv-app/BuiltInPrintService", "/system/app/PrintSpooler", "/system/app/PrintRecommendationService") if GOOGLE else ()), "/system/app/EasterEgg", "/system/app/BasicDreams",
          "/system/product/app/PhotoTable", "/system/app/PartnerBookmarksProvider", "/system/product/app/ApertureLensLauncher", "/system/system_ext/priv-app/Seedvault",
          "/system/system_ext/app/LocalContactsBackup", "/system/priv-app/DeviceAsWebcam", "/system/priv-app/DeviceDiagnostics", "/system/app/BookmarkProvider",
          "/system/product/app/PrebuiltExchange3Google", "/system/system_ext/priv-app/GoogleFeedback"): rmtree(d)
for q in (*(("/system/etc/default-permissions/default-permissions_bips.xml", "/system/etc/default-permissions/default-permissions_printrecommendationservice.xml") if GOOGLE else ()),
          "/system/system_ext/etc/sysconfig/allowlist_com.stevesoltys.seedvault.xml", "/system/system_ext/etc/permissions/permissions_com.stevesoltys.seedvault.xml",
          "/system/system_ext/etc/default-permissions/default-permissions_com.stevesoltys.seedvault.xml", "/system/system_ext/etc/default-permissions/default-permissions_org.calyxos.backup.contacts.xml",
          "/system/product/overlay/DeviceDiagnostics__lineage_arm64_bgN4__auto_generated_rro_product.apk"):
    assert exists(q), q; dw([f"rm {q}"]); assert not exists(q); print("  removed", q)
dw(["rm /system/product/etc/sysconfig/wellbeing.xml"]); assert not exists("/system/product/etc/sysconfig/wellbeing.xml")
# --- usage statistics: LineageOS' own default is off; this overlay turns it on
SO = "/system/product/overlay/LineageSettingsProvider__lineage_arm64_bgN4__auto_generated_rro_product.apk"; assert exists(SO); dw([f"rm {SO}"]); assert not exists(SO)
# --- calling (VoLTE): MediaTek IMS app as a normal system app. Signed with the TrebleDroid key, so trust_phh_key must be true from the first boot.
IA = open(P + "/ims-mtk-u-resigned.apk", "rb").read(); LIKE = "/system/product/app"; ref = next(l.split("/")[5] for l in dq(f"ls -p {LIKE}").splitlines() if len(l.split("/")) > 5 and l.split("/")[5] not in (".", "..", "") and exists(f"{LIKE}/{l.split('/')[5]}/{l.split('/')[5]}.apk"))
mkdir(LIKE + "/MtkIms", f"{LIKE}/{ref}"); put(LIKE + "/MtkIms/MtkIms.apk", IA, f"{LIKE}/{ref}/{ref}.apk")
# --- X6711 Extras: switches in Settings, WhatsApp call recorder, root helper (work-plan/extras)
XE = os.environ.get("X6711_EXTRAS", R + "/work-plan/extras"); PA = "/system/product/priv-app"; PE = "/system/product/etc"; LX = PE + "/permissions/com.android.dialer.xml"
for d, n in (("permissions", "privapp-permissions-org.x6711.extras.xml"), ("default-permissions", "default-permissions-org.x6711.extras.xml"), ("sysconfig", "sysconfig-org.x6711.extras.xml")):
    put(f"{PE}/{d}/{n}", open(f"{XE}/rom/xml/{n}", "rb").read(), LX)
mkdir(PA + "/X6711Extras", PA + "/Dialer"); put(PA + "/X6711Extras/X6711Extras.apk", open(XE + "/X6711Extras.apk", "rb").read(), PA + "/Dialer/Dialer.apk")
# --- SIM call recorder: part of X6711 Extras, works with every phone app (work-plan/w9-simrec)
assert not exists("/system/product/priv-app/BCR")
import zipfile
xm = run(R + "/work-plan/builtinrec/dl/sdk/b/android-37.0/aapt2", "dump", "xmltree", "--file", "AndroidManifest.xml", XE + "/X6711Extras.apk").decode()
assert '".CallWatch"' in xm and "android.permission.CONTROL_INCALL_EXPERIENCE" in xm and "android.permission.READ_CONTACTS" in xm, "X6711Extras.apk was built without the SIM call recorder"
assert b"Lorg/x6711/extras/SimRecorder;" in zipfile.ZipFile(XE + "/X6711Extras.apk").read("classes.dex")
assert b"CONTROL_INCALL_EXPERIENCE" in run("debugfs", "-R", f"cat {PE}/permissions/privapp-permissions-org.x6711.extras.xml", T), "without this entry the phone does not start"
assert b"READ_CONTACTS" in run("debugfs", "-R", f"cat {PE}/default-permissions/default-permissions-org.x6711.extras.xml", T)
run("sh", "-n", XE + "/rom/x6711-extras.sh"); put("/system/bin/x6711-extras.sh", open(XE + "/rom/x6711-extras.sh", "rb").read(), RW)
# --- security policy: the display service may hand its answer (the picture) to our root helper; without these two rules "Take a picture" in a game waits for ever. Checked on the phone with Android's own policy compiler.
SE = "/system/system_ext/etc/selinux/system_ext_sepolicy.cil"; sc = get(SE).decode(); RULES = "(allow surfaceflinger phhsu_daemon (binder (call transfer)))\n(allow surfaceflinger phhsu_daemon (fd (use)))\n"
assert "(type phhsu_daemon)" in sc and "allow surfaceflinger phhsu_daemon" not in sc and sc.endswith("\n"); put(SE, (sc + RULES).encode(), SE)
put("/system/etc/init/x6711-extras.rc", open(XE + "/rom/x6711-extras.rc", "rb").read(), "/system/etc/init/phh-ota.rc")
# --- updates without a computer (OtaRoot.java): the helper, its start and the public half of the key that signs update files
run("sh", "-n", XE + "/rom/x6711-ota.sh"); put("/system/bin/x6711-ota.sh", open(XE + "/rom/x6711-ota.sh", "rb").read(), RW); put("/system/etc/init/x6711-ota.rc", open(XE + "/rom/x6711-ota.rc", "rb").read(), "/system/etc/init/phh-ota.rc")
if not os.path.exists(R + "/keys/ota.pem"): os.makedirs(R + "/keys", exist_ok=True); os.umask(0o077); open(R + "/keys/ota.pem", "wb").write(run("openssl", "genpkey", "-algorithm", "EC", "-pkeyopt", "ec_paramgen_curve:P-256")); os.umask(0o022)
put("/system/etc/x6711-ota.der", run("openssl", "pkey", "-in", R + "/keys/ota.pem", "-pubout", "-outform", "DER"), "/system/etc/fonts.xml")
if MODE == "test": put("/system/etc/init/x6711-roottest.rc", open(XE + "/rom/x6711-roottest.rc", "rb").read(), "/system/etc/init/phh-ota.rc")
assert exists("/system/etc/init/x6711-roottest.rc") == (MODE == "test")
# --- compile the everyday system apps once, after setup (work-plan/w8-perf)
AO = R + "/work-plan/w8-perf/rom/x6711-aot"; run("sh", "-n", AO + ".sh"); put("/system/bin/x6711-aot.sh", open(AO + ".sh", "rb").read(), RW); put("/system/etc/init/x6711-aot.rc", open(AO + ".rc", "rb").read(), "/system/etc/init/phh-ota.rc")
# --- the rear camera of this phone is dead hardware and crashes the camera service when an app opens it: the working front camera answers for both (work-plan/camera). X6711_FRONTCAM=0 for a phone whose rear camera works
if os.environ.get("X6711_FRONTCAM", "1") != "0": CS = "/system/bin/cameraserver"; get(CS); run(sys.executable, R + "/work-plan/camera/patch-cameraserver.py", W + "/system_bin_cameraserver", W + "/cameraserver.new"); put(CS, open(W + "/cameraserver.new", "rb").read(), CS)
# --- no apps installed behind the owner's back: after setup the maker list of the Play Store is removed and switched off (work-plan/w12-fixes)
NA = R + "/work-plan/w12-fixes/x6711-noauto"; run("sh", "-n", NA + ".sh"); put("/system/bin/x6711-noauto.sh", open(NA + ".sh", "rb").read(), RW); put("/system/etc/init/x6711-noauto.rc", open(NA + ".rc", "rb").read(), "/system/etc/init/phh-ota.rc")
# --- SD card auto-copy: off unless switched on in X6711 Extras
CC = os.environ.get("X6711_EXTRAS", R + "/work-plan/extras") + "/rom/x6711-cardcopy"; run("sh", "-n", CC + ".sh")
put("/system/bin/x6711-cardcopy.sh", open(CC + ".sh", "rb").read(), RW); put("/system/etc/init/x6711-cardcopy.rc", open(CC + ".rc", "rb").read(), "/system/etc/init/phh-ota.rc")
# --- SD card jobs (backup, test, combined storage): the root helper starts them on request (work-plan/w8-sd)
CT = XE + "/rom/x6711-card"; run("sh", "-n", CT + ".sh")
put("/system/bin/x6711-card.sh", open(CT + ".sh", "rb").read(), RW); put("/system/etc/init/x6711-card.rc", open(CT + ".rc", "rb").read(), "/system/etc/init/phh-ota.rc")
# --- overlays: two copies of chosen apps, real battery size (work-plan/w11-features)
for n_ in ("X6711DualApps.apk", "X6711DualAppsSettings.apk", "X6711PowerProfile.apk"): put("/system/product/overlay/" + n_, open(XE + "/" + n_, "rb").read(), "/system/product/overlay/GmsOverlay.apk")
# --- cleanup (work-plan/w8-clean): usage statistics off for good, unused second IMS app, partner tracking, old VNDK modules (this phone uses v31 only), idle maker daemons
WC = R + "/work-plan/w8-clean"; put(PE + "/sysconfig/sysconfig-x6711-clean.xml", open(WC + "/sysconfig-x6711-clean.xml", "rb").read(), LX)
put("/system/etc/init/x6711-clean.rc", open(WC + "/x6711-clean.rc", "rb").read(), "/system/etc/init/phh-ota.rc")
for d in ("/system/system_ext/priv-app/ImsStack", "/system/system_ext/priv-app/ImsMediaService", "/system/product/priv-app/GooglePartnerSetup", "/system/priv-app/LocalTransport", "/system/priv-app/EyeDropper"): rmtree(d)
for q in ("/system/system_ext/etc/permissions/com.android.imsstack.xml", "/system/system_ext/etc/sysconfig/com.android.imsstack.xml", "/system/system_ext/etc/sysconfig/preinstalled-packages-imsmedia.xml",
          *(f"/system/system_ext/apex/com.android.vndk.v{v}.apex" for v in (28, 29, 30, 32, 33, 34))): assert exists(q), q; dw([f"rm {q}"]); assert not exists(q); print("  removed", q)
assert exists("/system/system_ext/apex/com.android.vndk.v31.apex")
if GOOGLE:
    # --- Google Phone, Messages and Contacts instead of the AOSP ones (work-plan/w9-phone)
    # Same names as Google's own phones use: config_defaultDialer is the ONE package Telecom uses as phone role default, call screen and emergency call screen.
    WP = R + "/work-plan/w9-phone/rom"; PP = "/system/product"; AP = PP + "/app"
    for l in open(WP + "/SHA256SUMS"):
        h_, n_ = l.split(); assert hashlib.file_digest(open(f"{WP}/{n_}", "rb"), "sha256").hexdigest() == h_, "changed file " + n_
    fb = int(re.search(r"(?m)^Free blocks:\s+(\d+)", run("dumpe2fs", "-h", T).decode()).group(1)) * 4096; assert fb > 400 << 20, "image too small for the Google apps: raise the truncate -s value above"
    # new files first: the old ones serve as pattern for owner, mode and label
    for n, d in (("privapp-permissions", "permissions"), ("default-permissions", "default-permissions"), ("sysconfig", "sysconfig")):
        f_ = f"{n}-x6711-googlephone.xml"; put(f"{PP}/etc/{d}/{f_}", open(f"{WP}/xml/{f_}", "rb").read(), PP + "/etc/permissions/com.google.android.dialer.support.xml")
    put(PP + "/overlay/X6711GooglePhoneOverlay.apk", open(WP + "/X6711GooglePhoneOverlay.apk", "rb").read(), PP + "/overlay/GmsOverlay.apk")
    for d, base in (("GoogleDialer", PP + "/priv-app"), ("PrebuiltBugle", PP + "/priv-app"), ("GoogleContacts", AP)):
        assert not exists(f"{base}/{d}"), d; mkdir(f"{base}/{d}", PP + "/priv-app/Phonesky")
        for f_ in sorted(os.listdir(f"{WP}/app/{d}")): put(f"{base}/{d}/{f_}", open(f"{WP}/app/{d}/{f_}", "rb").read(), PP + "/priv-app/Phonesky/Phonesky.apk")
    # the stock apps with their precompiled code, permission lists and overlay
    for d in (PP + "/priv-app/Dialer", PP + "/priv-app/Contacts", AP + "/messaging"): rmtree(d)
    for q in (PP + "/etc/permissions/com.android.dialer.xml", PP + "/etc/permissions/privapp_whitelist_com.android.dialer-ext.xml", PP + "/etc/permissions/com.android.contacts.xml",
              PP + "/etc/sysconfig/com.android.messaging.allowlist.xml", PP + "/overlay/Dialer__lineage_arm64_bgN4__auto_generated_rro_product.apk"):
        assert exists(q), q; dw([f"rm {q}"]); assert not exists(q); print("  removed", q)
    LX = PP + "/etc/permissions/com.google.android.dialer.support.xml"   # pattern file for anything added after this block
    # rules about the removed apps inside shared lists: user types go to the Google apps, the rest is dropped
    for f_, old, new in (("preinstalled-packages-platform-aosp-product.xml", "com.android.messaging", "com.google.android.apps.messaging"), ("preinstalled-packages-platform-telephony-product.xml", "com.android.dialer", "com.google.android.dialer"),
                         ("preinstalled-packages-platform-handheld-product.xml", "com.android.contacts", "com.google.android.contacts")):
        q = f"{PP}/etc/sysconfig/{f_}"; s = get(q).decode(); assert s.count(f'package="{old}"') == 1, q; put(q, s.replace(f'package="{old}"', f'package="{new}"').encode(), q)
    for q, k in ((PP + "/etc/sysconfig/initial-package-stopped-states-aosp.xml", 2), ("/system/etc/sysconfig/app-lock-exempt.xml", 1)):
        s, c = re.subn(r'(?m)^[ \t]*<(?:initial-package-state|app-lock-exempt) package="com\.android\.(?:contacts|messaging|dialer)"[^>]*/>\n', "", get(q).decode()); assert c == k, (q, c); put(q, s.encode(), q)
    # the once-only compile job names the stock apps: name the Google ones
    q = "/system/bin/x6711-aot.sh"
    if exists(q):
        s = get(q).decode().replace("/system/product/priv-app/Dialer/Dialer.apk", "/system/product/priv-app/GoogleDialer/GoogleDialer.apk")
        for old, new in (("com.android.dialer", "com.google.android.dialer"), ("com.android.contacts", "com.google.android.contacts"), ("com.android.messaging", "com.google.android.apps.messaging")):
            if not re.search(rf"(?<![\w.]){re.escape(new)}(?![\w.])", s): s = re.sub(rf"(?<![\w.]){re.escape(old)}(?![\w.])", new, s)
            else: s = re.sub(rf"(?<![\w.]){re.escape(old)}(?![\w.]) ?", "", s)
        # the call screen first, before the setup wizard is finished: uncompiled it would be slow at the first incoming call
        k = '[ "$(cat $M 2>/dev/null)" = "$V" ] && exit 0\n'; assert s.count(k) == 1
        s = s.replace(k, k + "cmd package compile -m speed com.google.android.dialer >/dev/null 2>&1\n")
        run("sh", "-n", input=s.encode()); put(q, s.encode(), q)
    assert exists(PP + "/framework/com.google.android.dialer.support.jar") and not exists(PP + "/priv-app/Dialer") and not exists(AP + "/messaging") and not exists(PP + "/priv-app/Contacts")
    # --- Google apps instead of the LineageOS ones, core apps only: Chrome, Gboard, Photos, Calendar, Clock, Calculator, Files, WebView, Google app, Camera Go (work-plan/w9-apps). All others are ordinary apps outside the ROM (w22-removable)
    # Goes in scripts/build-los24.py right before "# --- tuning". Works before or after work-plan/w9-phone/phone-part.py. All apps are ordinary system apps; only the Google app is privileged, or it may not listen for "Hey Google" like on other phones (its permissions are in the base image already).
    WG = R + "/work-plan/w9-apps/rom"; PG = "/system/product"; AG = PG + "/app"; PHD = PG + "/priv-app/Phonesky"; PHA = PHD + "/Phonesky.apk"; XL = PG + "/etc/permissions/com.google.android.dialer.support.xml"
    gf = []
    for l in open(WG + "/SHA256SUMS"):
        h_, n_ = l.split(); assert hashlib.file_digest(open(f"{WG}/{n_}", "rb"), "sha256").hexdigest() == h_, "changed file " + n_; gf.append(n_)
    assert sorted(gf) == sorted(os.path.relpath(os.path.join(a, f), WG) for a, _, c in os.walk(WG) for f in c if f != "SHA256SUMS") and len({n.split("/")[1] for n in gf if n.startswith("app/")}) == 10
    # room: the apps need about 1 GB more than the image has; grown here so the truncate value at the top can stay. The last step shrinks the image again.
    need = sum(os.path.getsize(f"{WG}/{n}") for n in gf) + (900 << 20); fb = int(re.search(r"(?m)^Free blocks:\s+(\d+)", run("dumpe2fs", "-h", T).decode()).group(1)) * 4096
    if fb < need: run("e2fsck", "-fy", T, ok=(0, 1)); run("truncate", "-s", str((os.path.getsize(T) + need - fb + 4095) // 4096 * 4096), T); run("resize2fs", T)
    # new files first: files that stay in the image are the pattern for owner, mode and label
    for n in gf:
        k, f_ = n.split("/", 1); B_ = PG + "/priv-app" if f_.startswith("Velvet/") else AG; q = {"app": B_ + "/" + f_, "overlay": PG + "/overlay/" + f_, "xml": f"{PG}/etc/{'sysconfig' if f_.startswith('sysconfig') else 'default-permissions'}/{f_}"}[k]; assert not exists(q), q
        if k == "app":
            c = f_.split("/")[:-1]
            for i in range(1, len(c) + 1):
                if not exists(B_ + "/" + "/".join(c[:i])): mkdir(B_ + "/" + "/".join(c[:i]), PHD)
        put(q, open(f"{WG}/{n}", "rb").read(), {"app": PHA, "overlay": PG + "/overlay/GmsOverlay.apk", "xml": XL}[k])
    # the replaced apps with their precompiled code. GoogleCalendarSyncAdapter: the same sync service is inside Google Calendar
    for d in ("Jelly", "LatinIME", "Glimpse", "Etar", "DeskClock", "ExactCalculator", "Twelve", "webview", "GoogleCalendarSyncAdapter", "Recorder", "Aperture"): rmtree(AG + "/" + d)   # Recorder: Google's own takes over (owner, 1 Jan 2027)
    rmtree("/system/system_ext/priv-app/AudioFX"); dw(["rm /system/system_ext/etc/permissions/AudioFX.xml"]); assert not exists("/system/system_ext/etc/permissions/AudioFX.xml")   # the owner does not want it
    FS = open(R + "/work-plan/w14-apps/snippet-fm.sh").read(); s = get(RW).decode(); k = "\nx6711_call_volume\n"; assert s.count(k) == 1 and "x6711_no_fm" not in s; s = s.replace(k, k + FS); run("sh", "-n", input=s.encode()); put(RW, s.encode(), RW)
    # their overlays, rules and keyboard libraries
    SG = PG + "/etc/sysconfig"
    for q in (PG + "/overlay/GlimpseFrameworksBaseOverlay.apk", PG + "/overlay/LatinIME__lineage_arm64_bgN4__auto_generated_rro_product.apk",
              *(f"{SG}/{a}-org.lineageos.{b}.xml" for a in ("initial-package-stopped-states", "preinstalled-packages") for b in ("etar", "glimpse", "jelly", "twelve", "aperture")), PG + "/overlay/ApertureFrameworksBaseOverlay.apk", SG + "/org.lineageos.etar.allowlist.xml",
              SG + "/com.android.deskclock_allowlist.xml", "/system/etc/sysconfig/com.android.deskclock_whitelist.xml", PG + "/etc/default-permissions/com.android.deskclock_default-permissions.xml", SG + "/preinstalled-packages-media-product.xml",
              PG + "/lib/libjni_latinimegoogle.so", PG + "/lib64/libjni_latinimegoogle.so", PG + "/lib64/libjni_latinime.so"):
        assert exists(q), q; dw([f"rm {q}"]); assert not exists(q); print("  removed", q)
    # rules about them inside shared lists (the phone part edits other lines of the same files)
    def drop(q, rx, n):
        s, c = re.subn(rx, "", get(q).decode()); assert c == n, (q, c); __import__("xml.dom.minidom").dom.minidom.parseString(s.encode()); put(q, s.encode(), q)
    drop(SG + "/preinstalled-packages-platform-handheld-product.xml", r'(?s)[ \t]*<!--(?:(?!-->).)*-->\s*<install-in-user-type package="com\.android\.(?:inputmethod\.latin|calendar|deskclock|gallery3d)">.*?</install-in-user-type>\n', 4)
    drop(SG + "/initial-package-stopped-states-aosp.xml", r'(?m)^[ \t]*<initial-package-state package="com\.android\.calendar"[^>]*/>\n', 1)
    drop(SG + "/google-hiddenapi-package-allowlist.xml", r'(?m)^[ \t]*<hidden-api-whitelisted-app package="com\.android\.inputmethod\.latin"[^>]*/>\n', 1)
    q = "/system/etc/sysconfig/app-lock-exempt.xml"; s = get(q).decode(); assert s.count('"com.android.deskclock"') == 1; put(q, s.replace('"com.android.deskclock"', '"com.google.android.deskclock"').encode(), q)
    # the once-only compile job: Google names, plus WebView and Chrome; the keyboard at once, so typing on the first setup screens is not slow
    q = "/system/bin/x6711-aot.sh"
    if exists(q):
        s = get(q).decode()
        for old, new in (("com.android.inputmethod.latin", "com.google.android.inputmethod.latin"), ("com.android.deskclock", "com.google.android.deskclock com.google.android.webview com.android.chrome")):
            s, c = re.subn(rf"(?<![\w.]){re.escape(old)}(?![\w.])", new, s); assert c == 1, (old, c)
        k = '[ "$(cat $M 2>/dev/null)" = "$V" ] && exit 0\n'; assert s.count(k) == 1; s = s.replace(k, k + "cmd package compile -m speed com.google.android.inputmethod.latin >/dev/null 2>&1\n")
        run("sh", "-n", input=s.encode()); put(q, s.encode(), q)
    # this ROM must have exactly one app for each job, and all parts of it
    for n in gf:
        if n.startswith("app/"): assert exists(PG + "/" + ("priv-" if n.startswith("app/Velvet/") else "") + n), n
    assert exists(PG + "/overlay/treble-overlay-highpriomisc.apk")   # its list names com.google.android.webview first
    assert all(exists(p) for p in (AG + "/CameraGo", "/system/priv-app/CalendarProvider", "/system/system_ext/priv-app/Launcher3QuickStep"))
    # --- genuine Google parts instead of Markup/Sounds/Wallpaper/emergency pages of LineageOS, and parts nobody uses taken out (work-plan/w18-swaps, see SOURCES.md there)
    # Goes in scripts/build-los24.py inside "if GOOGLE:", after the Google apps block (uses its drop, PG, AG, PHD, PHA, XL). X6711_CAPTION=0 leaves the Live Caption trial out.
    WS = R + "/work-plan/w18-swaps"; CAPTION = os.environ.get("X6711_CAPTION", "1") != "0"; print("Live Caption trial:", CAPTION); SX = "/system/system_ext"; sf = []
    for t_ in ["rom"] + ["rom-caption"] * CAPTION:
        l_ = [l.split() for l in open(f"{WS}/{t_}/SHA256SUMS")]
        for h_, n_ in l_: assert hashlib.file_digest(open(f"{WS}/{t_}/{n_}", "rb"), "sha256").hexdigest() == h_, "changed file " + n_; sf.append((f"{WS}/{t_}/{n_}", "/" + n_))
        assert sorted(n for _, n in l_) == sorted(os.path.relpath(os.path.join(a, f), f"{WS}/{t_}") for a, _, c in os.walk(f"{WS}/{t_}") for f in c if f != "SHA256SUMS"), "files without a sum in " + t_
    assert len(sf) == (22 if CAPTION else 16)
    need = sum(os.path.getsize(a) for a, _ in sf) + (100 << 20); fb = int(re.search(r"(?m)^Free blocks:\s+(\d+)", run("dumpe2fs", "-h", T).decode()).group(1)) * 4096
    if fb < need: run("e2fsck", "-fy", T, ok=(0, 1)); run("truncate", "-s", str((os.path.getsize(T) + need - fb + 4095) // 4096 * 4096), T); run("resize2fs", T)
    # new files first: files that stay in the image are the pattern for owner, mode and label
    EI = SX + "/priv-app/EmergencyInfo"
    for a, q in sf:
        assert not exists(q), q; se = q.startswith(SX + "/")
        for i in range(4, q.count("/")):
            d = "/".join(q.split("/")[:i + 1])
            if re.search(r"/(priv-)?app/[^/]+", d) and not exists(d): mkdir(d, EI if se else PHD)
        put(q, open(a, "rb").read(), (SX + "/etc/permissions/com.android.emergency.xml" if se else XL) if q.endswith(".xml") else PG + "/overlay/GmsOverlay.apk" if "/overlay/" in q else EI + "/EmergencyInfo.apk" if se else PHA)
    # the replaced and the unused parts, with their precompiled code
    for d in (*(AG + "/" + x for x in ("Canvas", "Backgrounds", "Camelot", "ThemesStub")), "/system/priv-app/SoundPicker", "/system/priv-app/CellBroadcastLegacyApp", *(SX + "/priv-app/" + x for x in ("ThemePicker", "StatementService", "QuickAccessWallet", "StorageManager"))): rmtree(d)
    for q in (*(f"{SX}/etc/permissions/{x}.xml" for x in ("android.software.theme_picker", "com.android.statementservice", "com.android.storagemanager")), SX + "/etc/sysconfig/preinstalled-packages-media-system-ext.xml", PG + "/overlay/StorageManager__lineage_arm64_bgN4__auto_generated_rro_product.apk"):
        assert exists(q), q; dw([f"rm {q}"]); assert not exists(q); print("  removed", q)
    # rules about them inside shared lists: user types go to the Google apps, the rest is dropped
    for q, old, new in ((PG + "/etc/sysconfig/preinstalled-packages-platform-aosp-product.xml", "com.android.wallpaper", "com.google.android.apps.wallpaper"), ("/system/etc/sysconfig/preinstalled-packages-platform.xml", "com.android.soundpicker", "com.google.android.soundpicker")):
        s = get(q).decode(); assert s.count(f'package="{old}"') == 1, q; put(q, s.replace(f'package="{old}"', f'package="{new}"').encode(), q)
    drop("/system/etc/sysconfig/preinstalled-packages-platform-telephony-system.xml", r'(?s)[ \t]*<!-- Cell Broadcast Legacy \(CellBroadcastLegacyApp\) -->\s*<install-in-user-type package="com\.android\.cellbroadcastreceiver">.*?</install-in-user-type>\n', 1)
    drop("/system/etc/permissions/platform.xml", r'(?m)^[ \t]*<allow-in-power-save package="com\.android\.cellbroadcastreceiver" />\n', 1)
    drop("/system/etc/permissions/privapp-permissions-platform.xml", r'(?s)[ \t]*<privapp-permissions package="com\.android\.(?:soundpicker|wallpaper)">(?:(?!</privapp-permissions>).)*</privapp-permissions>\n\n?', 2)
    drop("/system/etc/sysconfig/hiddenapi-package-whitelist.xml", r'(?m)^[ \t]*<hidden-api-whitelisted-app package="com\.android\.(?:statementservice|storagemanager|wallpaper)" />\n', 3)
    # what must still be there: the live wallpaper chooser, the five-press emergency call, the new cell broadcast module's rule, Files (frees up space) and, for captions, the app that writes the flags
    assert all(exists(p) for p in ("/system/priv-app/LiveWallpapersPicker", EI + "/EmergencyInfo.apk", AG + "/FilesPrebuilt", AG + "/MarkupGoogle_v2/lib/arm64/libsketchology_native.so")) and (not CAPTION or exists(SX + "/priv-app/SimpleDeviceConfig"))
    s = get("/system/etc/permissions/platform.xml").decode(); assert 'allow-in-power-save package="com.android.cellbroadcastreceiver.module"' in s and 'allow-in-power-save package="com.android.emergency"' in s
    assert 'package="com.android.wallpaper.livepicker"' in get("/system/etc/permissions/privapp-permissions-platform.xml").decode()
# --- "Hey Google": only the Google app itself listens (in software). The voice training modules of the phone maker must NOT be added: the chip firmware of this phone has no voice detection, so Google would wait for a deaf chip (work-plan/w15-voice)
# --- the base image's USB repair for other phones (Exynos) is cut out: if it ever ran here, it would switch USB off and restart the fingerprint service just after the start (hunt16, audit21)
q = "/system/bin/phh-on-boot.sh"; s = get(q).decode(); s, c = re.subn(r'(?s)# recover USB gadget if the UDC failed to bind during boot\..*?\nudc_state=.*?\n    fi\nfi\n\n', "", s); assert c == 1 and "biometrics-hal" not in s and "sys.usb.config" not in s and "media.swcodec" in s; run("sh", "-n", input=s.encode()); put(q, s.encode(), q)
# --- tuning
B = "/system/build.prop"; b = get(B).decode(); PB = "/system/product/etc/build.prop"; p = get(PB).decode(); EB = "/system/system_ext/etc/build.prop"; e = get(EB).decode()
add = ["# X6711 tuning (see info/tuning-decisions.md)", "persist.vendor.swapfile_enable=false", "dalvik.vm.dex2oat-threads=6", "dalvik.vm.dex2oat-cpu-set=0,1,2,3,4,5",
       "dalvik.vm.heaptargetutilization=0.5", "dalvik.vm.heapminfree=8m", "dalvik.vm.heapmaxfree=32m", "ro.surface_flinger.set_idle_timer_ms=1200", "debug.sf.predict_hwc_composition_strategy=0",
       "persist.sys.phh.trust_phh_key=true", "persist.dbg.volte_avail_ovr=1", "persist.dbg.allow_ims_off=1",
       # calls, same as stock: Transsion noise-reduction relay off (direct modem audio path), sane default volume, 15 even volume steps
       "vendor.ril.recovery.reduce_noise=0", "ro.config.vc_call_vol_default=15", "ro.config.vc_call_vol_steps=15",
       # screen: backlight goes to 4095, not 255. Stock sets this so the vendor light service scales 255 -> 4095; without it full brightness is 6% of the range
       "ro.vendor.transsion.backlight_hal.optimization=1",
       # storage: same kernel shortcut as stock; reading photos and files went from 140 to 690 MB/s, contents verified (31 Dec 2026)
       "persist.sys.fuse.passthrough.enable=true",
       # games: a new phone starts with game mode on, level "Maximum" and 70 % sharpness: 27 -> 47 pictures a second in a heavy game (2 Jan 2027). The chip already runs at its highest speed, so only fewer points help. Read once by the settings app (a name with debug. because apps may not read unknown ro. names)
       "debug.x6711.games=max:70",
       # no settings presets from the internet; Google ad measurement locked off
       "ro.system.treble.presets=https://127.0.0.1/", "debug.adservices.global_kill_switch=true"]
p = setprop(p, "ro.com.android.dataroaming", "false")
# every build gets its own mark: rw-system.sh then tells Android about an update, so its upgrade steps run
N_ = re.search(r'versionCode="(\d+)"', open(XE + "/AndroidManifest.xml").read()).group(1); fp = re.search(r"(?m)^ro.system.build.fingerprint=(.*)$", b).group(1); assert fp.count("/eng.error4:") == 1
b = setprop(b, "ro.system.build.fingerprint", fp.replace("/eng.error4:", f"/x6711.{N_}:"))
p = setprop(p, "pm.dexopt.bg-dexopt", "speed-profile")   # stock value; the GSI compiles every app completely each night
if MODE == "test":
    b = setprop(setprop(b, "ro.debuggable", "1"), "ro.force.debuggable", "1"); e = setprop(e, "ro.adb.secure", "0")
else:
    b = setprop(setprop(b, "persist.traced.enable", "0"), "persist.sys.usb.config", "none"); b = setprop(b, "ro.logd.kernel", "false"); add += ["log.tag=I", "log.tag.surfaceflinger=S", "log.tag.FrameTracker=S", "log.tag.hwcomposer=W", "persist.log.tag.AT=S", "persist.log.tag.RmcNwHdlr=I", "persist.log.tag.RmcNwReqHdlr=I", "persist.log.tag.RmcNwRTReqHdlr=I", "persist.log.tag.RmcRatSwHdlr=I", "persist.log.tag.RtcRatSwCtrl=I", "persist.log.tag.MTKSST=I", "persist.log.tag.MtkPhoneSwitcher=I", "log.tag.AALCust=S", "ro.vendor.aeev.dynamic.switch=disable"]; assert "\ndebug.sf.enable_transaction_tracing=false\n" in p   # already off in the source image
    assert "ro.adb.secure=1" in e and "ro.debuggable=0" in b
for a in add[1:]: assert not any(a.split("=")[0] + "=" in x for x in (p, b, e)), a
put(B, b.encode(), B); put(PB, (p.rstrip("\n") + "\n" + "\n".join(add) + "\n").encode(), PB); put(EB, e.encode(), EB)
rc = """# X6711: keep screen-off work on the little cores; give visible windows the same CPU share as the foreground
on property:sys.boot_completed=1
    write /dev/cpuset/restricted/cpus 0-5
    write /dev/cpuctl/foreground_window/cpu.shares 4196
"""
put("/system/etc/init/x6711-tune.rc", rc.encode(), "/system/etc/init/phh-ota.rc")
# --- lighter system: parts for other phones go (work-plan/w24-lean/BUILD-LIST.md)
exec(open(R + "/work-plan/w24-lean/judge/lean-judged.py").read())
# --- finish
run("e2fsck", "-fy", T, ok=(0, 1)); run("e2fsck", "-fn", T); run("resize2fs", "-M", T); run("e2fsck", "-fn", T)
n = int(re.search(r"(?m)^Block count:\s+(\d+)", run("dumpe2fs", "-h", T).decode()).group(1)); run("truncate", "-s", str(n * 4096), T); run("e2fsck", "-fn", T)
# --- unused space holds old pieces of replaced files: blank it, so that update files stay small and never carry them
with open(T, "r+b") as f:
    for a, z in re.findall(r"(\d+)(?:-(\d+))?", " ".join(re.findall(r"(?m)^  Free blocks: (.*)$", run("dumpe2fs", T).decode()))): f.seek(int(a) * 4096); [f.write(bytes(4096)) for _ in range(int(z or a) - int(a) + 1)]
run("e2fsck", "-fn", T)
# --- integrity seal (AVB hashtree). Without it the phone checks this image against STOCK system's hashtree and reboots.
def room(ps): return int(run("avbtool", "add_hashtree_footer", "--partition_size", str(ps), "--do_not_generate_fec", "--calc_max_image_size"))
ps = n * 4096
while room(ps) < n * 4096: ps += max(4096, (n * 4096 - room(ps)) // 4096 * 4096)
run("avbtool", "add_hashtree_footer", "--image", T, "--partition_name", "system", "--partition_size", str(ps), "--hash_algorithm", "sha256",
    "--algorithm", "SHA256_RSA2048", "--key", R + "/keys/x6711-avb.pem", "--salt", hashlib.sha256(b"x6711").hexdigest(), "--do_not_generate_fec", "--prop", "com.android.build.system.os_version:17", "--prop", "com.android.build.system.security_patch:2026-12-01")
assert b"Successfully verified" in subprocess.run(["avbtool", "verify_image", "--image", T], capture_output=True).stdout
n = os.path.getsize(T) // 4096; os.rename(T, IMG); h = hashlib.file_digest(open(IMG, "rb"), "sha256").hexdigest(); open(OUT + "/SHA256SUMS", "w").write(h + "  system.img\n"); print("DONE", n * 4096, h)
