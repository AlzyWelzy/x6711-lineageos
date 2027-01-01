#!/usr/bin/env python3
"""build.py: the two static overlays that connect the MediaTek calling app from the first start (until now TrebleApp switched them on, one start late)"""
import os, shutil, subprocess
R = os.environ["X6711_ROOT"] + ""; W = R + "/work-plan/w24-lean"; SDK = R + "/work-plan/builtinrec/dl/sdk"; BT = SDK + "/b/android-37.0"; K = R + "/keys/x6711-app"
def r(*a): return subprocess.run(a, check=True, capture_output=True, text=True).stdout
OV = {"X6711CallsPhoneOverlay": ("com.android.phone", {"config_ims_mmtel_package": "com.mediatek.ims"}),
      "X6711CallsFrameworkOverlay": ("android", {"config_wlan_data_service_package": "com.android.phone", "config_wlan_data_service_class": "com.android.internal.telephony.data.IwlanRilDataService", "config_wwan_data_service_class": "com.android.internal.telephony.data.CellularDataService"})}
for n, (target, vals) in OV.items():
    t = f"{W}/tmp/{n}"; shutil.rmtree(t, ignore_errors=True); os.makedirs(t + "/res/values")
    open(t + "/res/values/a.xml", "w").write('<?xml version="1.0" encoding="utf-8"?>\n<resources>\n' + "".join(f'    <string name="{k}" translatable="false">{v}</string>\n' for k, v in vals.items()) + "</resources>\n")
    open(t + "/AndroidManifest.xml", "w").write(f'<?xml version="1.0" encoding="utf-8"?>\n<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.x6711.overlay.{n[5:].lower().replace("overlay", "")}" android:versionCode="1" android:versionName="1">\n    <uses-sdk android:minSdkVersion="37" android:targetSdkVersion="37"/><application android:hasCode="false"/>\n    <overlay android:targetPackage="{target}" android:isStatic="true" android:priority="1393"/>\n</manifest>\n')
    r(BT + "/aapt2", "compile", "--dir", t + "/res", "-o", t + "/r.zip")
    r(BT + "/aapt2", "link", "--no-resource-deduping", "--no-auto-version", "-I", SDK + "/p/android-37.0/android.jar", "--manifest", t + "/AndroidManifest.xml", "-o", t + "/u.apk", t + "/r.zip")
    r(BT + "/zipalign", "-f", "4", t + "/u.apk", t + "/a.apk")
    r(BT + "/apksigner", "sign", "--key", K + ".pk8", "--cert", K + ".x509.pem", "--min-sdk-version", "37", "--v4-signing-enabled", "false", "--out", f"{W}/rom/{n}.apk", t + "/a.apk")
    print(n, os.path.getsize(f"{W}/rom/{n}.apk"), r(BT + "/aapt2", "dump", "resources", f"{W}/rom/{n}.apk").count("resource 0x"))
