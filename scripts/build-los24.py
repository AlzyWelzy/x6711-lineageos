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
run("e2fsck", "-fy", T, ok=(0, 1)); run("truncate", "-s", "4000M", T); run("resize2fs", T)
# --- calls: leave the vendor modem library alone; never resize the system partition at boot
RW = "/system/bin/rw-system.sh"; s = get(RW).decode()
ANCH = "for f in /vendor/lib/mtk-ril.so /vendor/lib64/mtk-ril.so /vendor/lib/libmtk-ril.so /vendor/lib64/libmtk-ril.so; do\n"
assert s.count(ANCH) == 1; k = s.index(ANCH); e0 = s.index("\ndone\n", k) + 6; blk = s[k:e0]; assert blk.count("AT+EAIC=2") == 1
s = s[:k] + cut(blk, "    # shellcheck disable=SC2010\n", 'mount -o bind "/mnt/phh/$b" "$f"\n') + s[e0:]
s = cut(s, "if ! getprop ro.vendor.build.fingerprint | grep -q -e samsung/;then\n    if mount -o remount,rw /system; then", "    mount -o remount,ro / || true\nfi\n")
# --- call loudness: full 15 steps in the vendor sound driver + full earpiece level (work-plan/volume, copied to memory at boot, vendor untouched)
VS = open(R + "/work-plan/volume/snippet.sh").read(); assert VS.count("x6711_call_volume") == 2; assert s.count(ANCH) == 1; k = s.index(ANCH); s = s[:k] + VS.rstrip("\n") + "\n" + s[k:]
# --- call loudness part 2: louder received voice (digital gain in the vendor speech table; the vendor limiter stays on) (work-plan/volume2/speech)
SS = open(R + "/work-plan/extras/rom/snippet-speech.sh").read(); assert SS.count("x6711_speech_gain") == 2; assert s.count(ANCH) == 1; k = s.index(ANCH); s = s[:k] + SS.rstrip("\n") + "\n" + s[k:]
assert s.index("\nx6711_call_volume\n") < s.index("\nx6711_speech_gain \"$(cat /metadata") < s.index(ANCH)
assert "EAIC" not in s and "force_cognitive true" in s and "resize2fs /dev/root" not in s
run("sh", "-n", input=s.encode()); put(RW, s.encode(), RW)
# --- hardware compatibility list for this phone's vendor level (5)
M = "/system/etc/vintf/compatibility_matrix.5.xml"; assert not exists(M)
put(M, open(P + "/compatibility_matrix.5.xml", "rb").read(), "/system/etc/vintf/compatibility_matrix.6.xml")
# --- Google Play services: on Android 17 it is an APEX module, already in this image. Never add a GmsCore.apk next to it.
assert exists("/system/product/apex/com.google.android.gmssystem.prodvic.apex") and not exists("/system/product/priv-app/GmsCore")
# --- debloat
# MtkInCallService sets call volume on a different (logarithmic) scale; the driver fix above replaces it
for d in ("/system/product/priv-app/Velvet", "/system/product/priv-app/Wellbeing", "/system/app/QcRilAm", "/system/priv-app/MtkInCallService"): rmtree(d)
# owner's choice: no Android Auto, Family Link, TalkBack, printing; plus unused extras (work-plan/debloat)
for d in ("/system/product/priv-app/AndroidAutoStub", "/system/product/priv-app/FamilyLinkParentalControls", "/system/product/app/talkback",
          "/system/priv-app/BuiltInPrintService", "/system/app/PrintSpooler", "/system/app/PrintRecommendationService", "/system/app/EasterEgg", "/system/app/BasicDreams",
          "/system/product/app/PhotoTable", "/system/app/PartnerBookmarksProvider", "/system/product/app/ApertureLensLauncher", "/system/system_ext/priv-app/Seedvault",
          "/system/system_ext/app/LocalContactsBackup", "/system/priv-app/DeviceAsWebcam", "/system/priv-app/DeviceDiagnostics", "/system/app/BookmarkProvider",
          "/system/product/app/PrebuiltExchange3Google", "/system/system_ext/priv-app/GoogleFeedback"): rmtree(d)
for q in ("/system/etc/default-permissions/default-permissions_bips.xml", "/system/etc/default-permissions/default-permissions_printrecommendationservice.xml",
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
# --- SIM call recording built into the Phone app (work-plan/builtinrec): replaces the app, drops its stale precompiled code
DA = "/system/product/priv-app/Dialer"; put(DA + "/Dialer.apk", open(R + "/work-plan/builtinrec/files" + DA + "/Dialer.apk", "rb").read(), DA + "/Dialer.apk")
if exists(DA + "/oat"): rmtree(DA + "/oat")
assert not exists("/system/product/priv-app/BCR")
# --- X6711 Extras: switches in Settings, WhatsApp call recorder, root helper, no Play Store auto-installs (work-plan/extras)
XE = R + "/work-plan/extras"; PA = "/system/product/priv-app"; PE = "/system/product/etc"; LX = PE + "/permissions/com.android.dialer.xml"
for d, n in (("permissions", "privapp-permissions-org.x6711.extras.xml"), ("default-permissions", "default-permissions-org.x6711.extras.xml"), ("sysconfig", "sysconfig-org.x6711.extras.xml")):
    put(f"{PE}/{d}/{n}", open(f"{XE}/rom/xml/{n}", "rb").read(), LX)
mkdir(PA + "/X6711Extras", PA + "/Dialer"); put(PA + "/X6711Extras/X6711Extras.apk", open(XE + "/X6711Extras.apk", "rb").read(), PA + "/Dialer/Dialer.apk")
run("sh", "-n", XE + "/rom/x6711-extras.sh"); put("/system/bin/x6711-extras.sh", open(XE + "/rom/x6711-extras.sh", "rb").read(), RW)
put("/system/etc/init/x6711-extras.rc", open(XE + "/rom/x6711-extras.rc", "rb").read(), "/system/etc/init/phh-ota.rc")
if MODE == "test": put("/system/etc/init/x6711-roottest.rc", open(XE + "/rom/x6711-roottest.rc", "rb").read(), "/system/etc/init/phh-ota.rc")
assert exists("/system/etc/init/x6711-roottest.rc") == (MODE == "test")
# --- compile the everyday system apps once, after setup (work-plan/w8-perf)
AO = R + "/work-plan/w8-perf/rom/x6711-aot"; run("sh", "-n", AO + ".sh"); put("/system/bin/x6711-aot.sh", open(AO + ".sh", "rb").read(), RW); put("/system/etc/init/x6711-aot.rc", open(AO + ".rc", "rb").read(), "/system/etc/init/phh-ota.rc")
# --- camera app opens the front camera first: the rear camera hardware of this phone is dead (work-plan/camfront)
CA = "/system/product/app/Aperture"; put(CA + "/Aperture.apk", open(R + "/work-plan/camfront/Aperture.apk", "rb").read(), CA + "/Aperture.apk"); rmtree(CA + "/oat")
# --- SD card auto-copy: off unless switched on in X6711 Extras
CC = R + "/work-plan/extras/rom/x6711-cardcopy"; run("sh", "-n", CC + ".sh")
put("/system/bin/x6711-cardcopy.sh", open(CC + ".sh", "rb").read(), RW); put("/system/etc/init/x6711-cardcopy.rc", open(CC + ".rc", "rb").read(), "/system/etc/init/phh-ota.rc")
# --- cleanup (work-plan/w8-clean): usage statistics off for good, unused second IMS app, partner tracking, old VNDK modules (this phone uses v31 only), idle maker daemons
WC = R + "/work-plan/w8-clean"; put(PE + "/sysconfig/sysconfig-x6711-clean.xml", open(WC + "/sysconfig-x6711-clean.xml", "rb").read(), LX)
put("/system/etc/init/x6711-clean.rc", open(WC + "/x6711-clean.rc", "rb").read(), "/system/etc/init/phh-ota.rc")
for d in ("/system/system_ext/priv-app/ImsStack", "/system/system_ext/priv-app/ImsMediaService", "/system/product/priv-app/GooglePartnerSetup", "/system/priv-app/LocalTransport", "/system/priv-app/EyeDropper"): rmtree(d)
for q in ("/system/system_ext/etc/permissions/com.android.imsstack.xml", "/system/system_ext/etc/sysconfig/com.android.imsstack.xml", "/system/system_ext/etc/sysconfig/preinstalled-packages-imsmedia.xml",
          *(f"/system/system_ext/apex/com.android.vndk.v{v}.apex" for v in (28, 29, 30, 32, 33, 34))): assert exists(q), q; dw([f"rm {q}"]); assert not exists(q); print("  removed", q)
assert exists("/system/system_ext/apex/com.android.vndk.v31.apex")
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
       # no settings presets from the internet; Google ad measurement locked off
       "ro.system.treble.presets=https://127.0.0.1/", "debug.adservices.global_kill_switch=true"]
p = setprop(p, "ro.com.android.dataroaming", "false")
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
# --- finish
run("e2fsck", "-fy", T, ok=(0, 1)); run("e2fsck", "-fn", T); run("resize2fs", "-M", T); run("e2fsck", "-fn", T)
n = int(re.search(r"(?m)^Block count:\s+(\d+)", run("dumpe2fs", "-h", T).decode()).group(1)); run("truncate", "-s", str(n * 4096), T); run("e2fsck", "-fn", T)
# --- integrity seal (AVB hashtree). Without it the phone checks this image against STOCK system's hashtree and reboots.
def room(ps): return int(run("avbtool", "add_hashtree_footer", "--partition_size", str(ps), "--do_not_generate_fec", "--calc_max_image_size"))
ps = n * 4096
while room(ps) < n * 4096: ps += max(4096, (n * 4096 - room(ps)) // 4096 * 4096)
run("avbtool", "add_hashtree_footer", "--image", T, "--partition_name", "system", "--partition_size", str(ps), "--hash_algorithm", "sha256",
    "--algorithm", "SHA256_RSA2048", "--key", R + "/keys/x6711-avb.pem", "--do_not_generate_fec", "--prop", "com.android.build.system.os_version:17", "--prop", "com.android.build.system.security_patch:2026-12-01")
assert b"Successfully verified" in subprocess.run(["avbtool", "verify_image", "--image", T], capture_output=True).stdout
n = os.path.getsize(T) // 4096; os.rename(T, IMG); h = hashlib.file_digest(open(IMG, "rb"), "sha256").hexdigest(); open(OUT + "/SHA256SUMS", "w").write(h + "  system.img\n"); print("DONE", n * 4096, h)
