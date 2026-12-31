#!/usr/bin/env python3
"""build.py : makes rom/xml/* (privileged permission list computed from the APKs and the platform of the image) and rom/X6711GooglePhoneOverlay.apk"""
import os, shutil, subprocess, sys
W = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, W); import permcalc
R = os.environ["X6711_ROOT"] + ""; SDK = R + "/work-plan/builtinrec/dl/sdk"; BT = SDK + "/b/android-37.0"; K = R + "/keys/x6711-app"
APPS = {"com.google.android.dialer": W + "/rom/app/GoogleDialer/GoogleDialer.apk", "com.google.android.apps.messaging": W + "/rom/app/PrebuiltBugle/PrebuiltBugle.apk"}
P = permcalc.platform(); H = '<?xml version="1.0" encoding="utf-8"?>\n'
LIVE = {l.split(None, 1)[0] for l in open(R + "/work-plan/w8-features/permissions-of-test7.txt") if "privileged" in l}   # as the running phone reports them, other packages' permissions included
def priv(f): return [n for n in permcalc.requested(f) if n in LIVE or n in P and ((P[n] & 0x10) or (P[n] & 0xF) == 3)]
x = H + "<!-- Every permission these apps ask for that is privileged on this Android 17 image (w9-phone/build.py) -->\n<permissions>\n"
for p, f in APPS.items():
    l = priv(f); assert len(l) > 5; x += f'    <privapp-permissions package="{p}">\n' + "".join(f'        <permission name="{n}"/>\n' for n in l) + "    </privapp-permissions>\n"; print(p, len(l))
open(W + "/rom/xml/privapp-permissions-x6711-googlephone.xml", "w").write(x + "</permissions>\n")
# not covered by the phone, SMS and contacts roles: headset names in the call screen, notifications of Contacts. Changeable in Settings (fixed=false)
D = {"com.google.android.dialer": ["android.permission.BLUETOOTH_CONNECT", "android.permission.POST_NOTIFICATIONS"],
     "com.google.android.apps.messaging": ["android.permission.POST_NOTIFICATIONS"],
     "com.google.android.contacts": ["android.permission.POST_NOTIFICATIONS", "android.permission.READ_CONTACTS", "android.permission.WRITE_CONTACTS", "android.permission.GET_ACCOUNTS", "android.permission.CALL_PHONE", "android.permission.READ_PHONE_STATE"]}
APPS["com.google.android.contacts"] = W + "/rom/app/GoogleContacts/GoogleContacts.apk"
for p, l in D.items():
    q = permcalc.requested(APPS[p])
    for n in l: assert n in q and P[n] & 0xF == 1, (p, n)
open(W + "/rom/xml/default-permissions-x6711-googlephone.xml", "w").write(H + "<exceptions>\n" + "".join(f'    <exception package="{p}">' + "".join(f'<permission name="{n}" fixed="false"/>' for n in l) + "</exception>\n" for p, l in D.items()) + "</exceptions>\n")
open(W + "/rom/xml/sysconfig-x6711-googlephone.xml", "w").write(H + """<!-- Android 17 marks preinstalled apps with an icon as "stopped" until first opened: no SMS, no push. Phone, Messages and Contacts must work from the first boot. -->
<config>
    <initial-package-state package="com.google.android.dialer" stopped="false"/>
    <initial-package-state package="com.google.android.apps.messaging" stopped="false"/>
    <initial-package-state package="com.google.android.contacts" stopped="false"/>
    <allow-in-power-save package="com.google.android.dialer"/>
    <allow-in-power-save package="com.google.android.apps.messaging"/>
</config>
""")
t = W + "/tmp/ov"; shutil.rmtree(t, ignore_errors=True); os.makedirs(t)
def r(*a): subprocess.run(a, check=True)
r(BT + "/aapt2", "compile", "--dir", W + "/overlay/res", "-o", t + "/r.zip")
r(BT + "/aapt2", "link", "--no-resource-deduping", "-I", SDK + "/p/android-37.0/android.jar", "--manifest", W + "/overlay/AndroidManifest.xml", "-o", t + "/u.apk", t + "/r.zip")
r(BT + "/zipalign", "-f", "4", t + "/u.apk", t + "/a.apk")
r(BT + "/apksigner", "sign", "--key", K + ".pk8", "--cert", K + ".x509.pem", "--min-sdk-version", "37", "--v4-signing-enabled", "false", "--out", W + "/rom/X6711GooglePhoneOverlay.apk", t + "/a.apk"); print("built overlay")

import hashlib
l = sorted(os.path.relpath(os.path.join(d, f), W + "/rom") for d, _, fs in os.walk(W + "/rom") for f in fs if f != "SHA256SUMS")
open(W + "/rom/SHA256SUMS", "w").write("".join(hashlib.file_digest(open(f"{W}/rom/{f}", "rb"), "sha256").hexdigest() + "  " + f + "\n" for f in l)); print(len(l), "files in SHA256SUMS")
