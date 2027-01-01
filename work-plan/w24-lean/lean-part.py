# --- lean (work-plan/w24-lean): what no feature of this phone uses. Insert directly before "# --- finish": phh-ota.rc is the pattern file of earlier parts.
# X6711_LEAN_SKIP="treble,ctsshim" leaves out named groups, for finding a fault by halves
WL = R + "/work-plan/w24-lean"; SKIP = set(filter(None, os.environ.get("X6711_LEAN_SKIP", "").split(",")))
SY = "/system"; PO = SY + "/product/overlay"; SI = SY + "/etc/init"
def gone(*ps):
    for q in ps: assert exists(q), q
    dw([f"rm {q}" for q in ps])
    for q in ps: assert not exists(q), q
    print("  removed", len(ps), "files, first", ps[0])
def edit(p, *subs):
    """subs: (pattern, count). Takes the matches out of the text file p"""
    s_ = get(p).decode()
    for rx, c_ in subs: s_, n_ = re.subn(rx, "", s_); assert n_ == c_, (p, rx, n_)
    if p.endswith(".xml"): import xml.dom.minidom; xml.dom.minidom.parseString(s_.encode())
    put(p, s_.encode(), p)
def names(d): return [l.split("/")[5] for l in dq(f"ls -p {d}").splitlines() if len(l.split("/")) > 5 and l.split("/")[5] not in (".", "..", "")]
def iiu(pkg): return rf'(?s)\n[ \t]*<!--(?:(?!-->).)*-->\s*<install-in-user-type package="{re.escape(pkg)}">.*?</install-in-user-type>[ \t]*'
def priv(pkg): return rf'(?s)\n[ \t]*<privapp-permissions package="{re.escape(pkg)}">.*?</privapp-permissions>[ \t]*'
PH = SY + "/etc/sysconfig/preinstalled-packages-platform.xml"; PHH = SY + "/etc/sysconfig/preinstalled-packages-platform-handheld-system.xml"; PV = SY + "/etc/permissions/privapp-permissions-platform.xml"
# calling app connected from the first start (was switched on by the Treble app, too late for the first start). Always on
for n_ in ("X6711CallsPhoneOverlay.apk", "X6711CallsFrameworkOverlay.apk"): put(f"{PO}/{n_}", open(f"{WL}/rom/{n_}", "rb").read(), PO + "/GmsOverlay.apk")
if "overlays" not in SKIP:   # 445 resource files of other makers' phones; 1 of them (NightMode) is in use
    gone(*(SY + "/" + l for l in open(WL + "/rom/overlays-remove.txt").read().split()))
    for n_ in ("highpriomisc", "tethering", "wifi", "NightMode"): assert exists(f"{PO}/treble-overlay-{n_}.apk"), n_
if "treble" not in SKIP:     # settings app for other makers' phones, with its root screen
    rmtree(SY + "/priv-app/TrebleApp"); gone(SY + "/etc/permissions/privapp-permissions-me.phh.treble.app.xml", SY + "/etc/sysconfig/sysconfig-me.phh.treble.app.xml", SY + "/bin/phh-root.sh", PO + "/treble-overlay-mtk-ims-iwlan.apk", PO + "/treble-overlay-telephony-mtk-ims.apk")
    edit(SI + "/vndk.rc", (r"(?m)^# root helper of the One click root screen.*\nservice phh_root [^\n]*\n(?:[ \t]+[^\n]*\n)+\non property:sys\.phh\.root\.request=\*\n[ \t]+start phh_root\n", 1))
if "wappush" not in SKIP:
    rmtree(SY + "/system_ext/app/WAPPushManager"); edit(SY + "/etc/sysconfig/hiddenapi-package-whitelist.xml", (r'\n[ \t]*<hidden-api-whitelisted-app package="com\.android\.smspush" />', 1))
if "settingsconfig" not in SKIP: rmtree(SY + "/system_ext/app/SimpleSettingsConfig")
if "entitlement" not in SKIP:
    rmtree(SY + "/product/priv-app/ImsServiceEntitlement"); gone(PE + "/permissions/com.android.imsserviceentitlement.xml", PO + "/ImsServiceEntitlement__lineage_arm64_bgN4__auto_generated_rro_product.apk")
    edit(SY + "/etc/permissions/platform.xml", (r'\n[ \t]*<allow-in-power-save-except-idle package="com\.android\.imsserviceentitlement" />', 1))
    edit(PV, (priv("com.android.imsserviceentitlement"), 1)); edit(PE + "/sysconfig/preinstalled-packages-platform-telephony-product.xml", (iiu("com.android.imsserviceentitlement"), 1))
if "adbbackup" not in SKIP:
    rmtree(SY + "/priv-app/BackupRestoreConfirmation"); rmtree(SY + "/priv-app/SharedStorageBackup")
    edit(PV, (priv("com.android.backupconfirm"), 1), (priv("com.android.sharedstoragebackup"), 1)); edit(PH, (iiu("com.android.backupconfirm"), 1)); edit(PHH, (iiu("com.android.sharedstoragebackup"), 1))
if "aiseal" not in SKIP: rmtree(SY + "/app/AppSearchAiSealConfig"); edit(PH, (iiu("com.android.appsearch.aiseal.config"), 1))
if "testapex" not in SKIP:
    gone(SY + "/apex/com.android.apex.cts.shim.apex", SY + "/system_ext/apex/com.android.hardware.biometrics.fingerprint.virtual.apex"); edit(PH, (iiu("com.android.cts.ctsshim"), 1), (iiu("com.android.cts.priv.ctsshim"), 1))
if "libs" not in SKIP:       # left behind by apps removed above and in test19/test20
    gone(*(SY + "/" + q for q in ("system_ext/lib64/libimsstack.so", "system_ext/lib64/libimsmedia.so", "system_ext/lib/libimsmedia.so", "lib64/libjni_deviceAsWebcam.so", *(("lib64/libprintspooler_jni.so",) if GOOGLE else ()))))
    if GOOGLE: gone(*(f"{SY}/product/{q}.so" for q in ("lib64/libgiftranscode", "lib/libgiftranscode", "lib64/libframesequence", "lib/libframesequence", "lib64/libc++", "lib/libc++")))   # the AOSP Messages app needs them
if "shell" not in SKIP:      # command line programs and the SSH server; nothing of ours calls them
    gone(*(f"{SY}/system_ext/bin/{b_}" for b_ in ("bash", "htop", "nano", "rsync", "unrar", "unzstd", "vim", "zstd", "zstdcat", "zstdgrep", "zstdless", "zstdmt"))); gone(SY + "/system_ext/etc/vimrc")
    for d in ("/system_ext/usr/share/vim", "/system_ext/etc/terminfo", "/system_ext/etc/nano", "/system_ext/etc/bash", "/product/etc/ssh"): rmtree(SY + d)
    gone(*(f"{SY}/product/bin/{b_}" for b_ in names(SY + "/product/bin")), SY + "/product/etc/init/init.openssh.rc", *(f"{SY}/product/lib64/{l_}.so" for l_ in ("libssh", "libssl", "libcrypto", "libz", "libcutils", "libbase")))
if "serifcjk" not in SKIP:   # Chinese and Japanese text in serif fonts uses the sans shape, which stays
    for f_ in ("fonts.xml", "font_fallback.xml"): edit(f"{SY}/etc/{f_}", (r'(?s)\n[ \t]*<font (?:(?!>).)*>\s*NotoSerifCJK-Regular\.ttc\s*</font>', 4))
    gone(SY + "/fonts/NotoSerifCJK-Regular.ttc")
if "init" not in SKIP:       # start-up programs for Oppo, OnePlus, Samsung, Qualcomm and Unihertz phones
    gone(*(f"{SI}/{n_}.rc" for n_ in ("evgrab", "oplus-alert-slider", "slsi-booted", "qcom-atel-ready", "8849-proinfo", "android.hardware.biometrics.fingerprint@2.1-service.oplus", "android.hardware.biometrics.fingerprint@2.1-service.oppo", "phh-ota")),
         *(f"{SY}/bin/{n_}" for n_ in ("evgrab", "oplus-alert-slider", "slsi-booted", "qcom-atel-ready", "phh-ota", "ota.sh", "twrp.sh")), SY + "/etc/8849-proinfo.sh")
    edit(SI + "/twrp.rc", (r"\n[ \t]*exec u:r:phhsu_daemon:s0 root -- /system/bin/twrp\.sh", 1)); assert "vndk-detect" in get(SI + "/twrp.rc").decode()
if MODE == "final" and "adbroot" not in SKIP: gone(SY + "/system_ext/bin/adb_root", SI.replace("/system/etc", "/system/system_ext/etc") + "/adb_root.rc")
