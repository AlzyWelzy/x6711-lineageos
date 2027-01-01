#!/usr/bin/env python3
"""build.py : makes rom/overlay/*.apk (framework, launcher, SystemUI, Settings) and rom/xml/*.xml for the Google apps in rom/app,
checking every named package, activity, widget and screen saver against the real APK manifests. Installs nothing."""
import os, shutil, subprocess, sys
W = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, W + "/py"); from info import info
R = os.environ["X6711_ROOT"] + ""; SDK = R + "/work-plan/builtinrec/dl/sdk"; BT = SDK + "/b/android-37.0"; K = R + "/keys/x6711-app"; IMG = W + "/img/full/system"
GP = "com.google.android."; A = "android.intent."
def comps(f):
    """{component: (tag, set of actions, set of categories, metadata names)} of an APK"""
    out = {}; cur = None
    for d, t, a in info(f)["elems"]:
        if t in ("activity", "activity-alias", "service", "receiver", "provider") and a.get("name"): cur = out.setdefault(a["name"], (t, set(), set(), set(), a.get("enabled")))
        elif cur and t == "action": cur[1].add(a.get("name"))
        elif cur and t == "category": cur[2].add(a.get("name"))
        elif cur and t == "meta-data": cur[3].add(a.get("name"))
    return out
def apk(d): return f"{W}/rom/app/{d}/{d}.apk"
APPS = {"Chrome": ("com.android.chrome", "com.google.android.apps.chrome.Main"), "GboardPrebuilt": (GP + "inputmethod.latin", None), "Photos": (GP + "apps.photos", GP + "apps.photos.home.HomeActivity"),
        "CalendarGooglePrebuilt": (GP + "calendar", "com.android.calendar.AllInOneActivity"), "PrebuiltDeskClockGoogle": (GP + "deskclock", "com.android.deskclock.DeskClock"),
        "CalculatorGooglePrebuilt": (GP + "calculator", "com.android.calculator2.Calculator"), "FilesPrebuilt": (GP + "apps.nbu.files", GP + "apps.nbu.files.home.HomeActivity"), "WebViewGoogle": (GP + "webview", None)}
NEW = {"YouTube": GP + "youtube", "PrebuiltGmail": GP + "gm", "Maps": GP + "apps.maps", "Drive": GP + "apps.docs", "Velvet": GP + "googlequicksearchbox", "GoogleKeepPrebuilt": GP + "keep", "MeetPrebuilt": GP + "apps.tachyon", "RecorderPrebuilt": GP + "apps.recorder",
       "TranslatePrebuilt": GP + "apps.translate", "AuthenticatorPrebuilt": GP + "apps.authenticator2", "GeminiPrebuilt": GP + "apps.bard", "GooglePayIndia": GP + "apps.nbu.paisa.user", "FindHubPrebuilt": GP + "apps.adm", "GoogleLens": "com.google.ar.lens", "WalletPrebuilt": GP + "apps.walletnfcrel"}
HIDE = {GP + "apps.wallet.GooglePayActivity": GP + "apps.walletnfcrel"}   # second icon of Wallet, called "Google Pay"; Wallet itself hides one of the two only when it is opened
def start(d):
    """the one enabled start page of an app"""
    c = [k for k, v in comps(apk(d)).items() if v[0].startswith("activity") and A + "action.MAIN" in v[1] and A + "category.LAUNCHER" in v[2] and v[4] in (None, "true") and k not in HIDE]; print("  start page", d, c); assert len(c) == 1, (d, c); return c[0]
APPS |= {d: (p, start(d)) for d, p in NEW.items()}
C = {}
for d, (p, act) in APPS.items():
    i = info(apk(d)); assert i["pkg"] == p and i["verified"], (d, i["pkg"]); C[p] = comps(apk(d))
    if act: c = C[p][act]; assert A + "category.LAUNCHER" in c[2] and c[4] in (None, "true"), (p, act, c)
c = comps(IMG + "/product/priv-app/Phonesky/Phonesky.apk")["com.android.vending.AssetBrowserActivity"]; assert A + "category.LAUNCHER" in c[2]
c = comps(IMG + "/system_ext/priv-app/Settings/Settings.apk")["com.android.settings.Settings"]; assert A + "category.LAUNCHER" in c[2]
clock = C[GP + "deskclock"]; assert "android.appwidget.action.APPWIDGET_UPDATE" in clock["com.android.alarmclock.DigitalAppWidgetProvider"][1]
assert "android.service.dreams.DreamService" in clock["com.android.deskclock.Screensaver"][1] and "com.android.launcher3.LEVEL_PER_TICK_ICON_ROUND" in str(clock) + str([a for d, t, a in info(apk("PrebuiltDeskClockGoogle"))["elems"] if t == "meta-data"])
assert GP + "calendar.dynamic_icons" in C[GP + "calendar"]["com.android.calendar.AllInOneActivity"][3]
assert "android.view.InputMethod" in C[GP + "inputmethod.latin"]["com.android.inputmethod.latin.LatinIME"][1]
# --- home screen: same places as the LineageOS layout, but only apps that exist
L = {k: APPS[d] for k, d in (("chrome", "Chrome"), ("photos", "Photos"), ("cal", "CalendarGooglePrebuilt"), ("clock", "PrebuiltDeskClockGoogle"), ("calc", "CalculatorGooglePrebuilt"), ("youtube", "YouTube"), ("gmail", "PrebuiltGmail"), ("maps", "Maps"), ("files", "FilesPrebuilt"))}
L["play"] = ("com.android.vending", "com.android.vending.AssetBrowserActivity"); L["settings"] = ("com.android.settings", "com.android.settings.Settings")
U = {"phone": ["#Intent;action=android.intent.action.DIAL;end", "tel:123", "#Intent;action=android.intent.action.CALL_BUTTON;end"],
     "sms": ["#Intent;action=android.intent.action.MAIN;category=android.intent.category.APP_MESSAGING;end", "sms:", "smsto:", "mms:", "mmsto:"],
     "contacts": ["#Intent;action=android.intent.action.MAIN;category=android.intent.category.APP_CONTACTS;end"],
     "camera": ["#Intent;action=android.media.action.STILL_IMAGE_CAMERA;end", "#Intent;action=android.intent.action.CAMERA_BUTTON;end"]}
def item(k, pos):
    if k in U: return f"    <resolve {pos}>\n" + "".join(f'        <favorite launcher:uri="{u}"/>\n' for u in U[k]) + "    </resolve>\n"
    return f'    <favorite launcher:packageName="{L[k][0]}" launcher:className="{L[k][1]}" {pos}/>\n'
def layout(cols, rows, hot, icons):
    x = '<?xml version="1.0" encoding="utf-8"?>\n<favorites xmlns:launcher="http://schemas.android.com/apk/res-auto/com.android.launcher3">\n'
    for n, k in enumerate(hot): x += item(k, f'launcher:container="-101" launcher:screen="{n}" launcher:x="{n}" launcher:y="0"')
    need = -(-len(icons) // cols); wy = 1 if rows > 3 else 0; assert rows - need > wy
    x += f'    <appwidget launcher:packageName="{GP}deskclock" launcher:className="com.android.alarmclock.DigitalAppWidgetProvider" launcher:screen="0" launcher:x="0" launcher:y="{wy}" launcher:spanX="{cols}" launcher:spanY="1"/>\n'
    for n, k in enumerate(icons): x += item(k, f'launcher:screen="0" launcher:x="{n % cols}" launcher:y="{rows - need + n // cols}"')
    return x + "</favorites>\n"
H3 = ["phone", "sms", "camera"]; H4 = ["phone", "sms", "chrome", "camera"]; H5 = ["phone", "sms", "contacts", "chrome", "camera"]
I9 = ["clock", "calc", "settings", "cal", "youtube", "files", "photos", "play", "chrome"]; I8 = ["cal", "clock", "calc", "settings", "photos", "youtube", "files", "play"]; I10 = I8[:4] + ["photos", "youtube", "gmail", "maps", "files", "play"]
G = {"3x6": (3, 6, H3, I9), "4x5": (4, 5, H4, I8), "5x5": (5, 5, H5, I10), "5x6": (5, 6, H5, I10), "5x7": (5, 7, H5, I10), "6x5": (6, 5, H5, I10), "6x6": (6, 6, H5, I10), "7x3": (7, 3, H5, I10), "8x3": (8, 3, H5, I10)}
CAL = f"{GP}calendar/{APPS['CalendarGooglePrebuilt'][1]}"; CLK = f"{GP}deskclock/{APPS['PrebuiltDeskClockGoogle'][1]}"; ICON = {"calendar_component_name": CAL, "clock_component_name": CLK}
OV = {"X6711GoogleAppsOverlay": ("android", {"config_systemGallery": GP + "apps.photos", "config_dreamsDefaultComponent": GP + "deskclock/com.android.deskclock.Screensaver", "config_defaultBrowser": "com.android.chrome", "default_browser": "com.android.chrome"},
                                 {"config_disabledUntilUsedPreinstalledImes": [GP + "inputmethod.latin"]}, {}, IMG + "/framework/framework-res.apk"),
      "X6711GoogleAppsLauncherOverlay": ("com.android.launcher3", ICON, {}, {f"default_workspace_{g}": layout(*v) for g, v in G.items()}, IMG + "/system_ext/priv-app/Launcher3QuickStep/Launcher3QuickStep.apk"),
      "X6711GoogleAppsSystemUIOverlay": ("com.android.systemui", ICON, {}, {}, IMG + "/system_ext/priv-app/SystemUI/SystemUI.apk"),
      "X6711GoogleAppsSettingsOverlay": ("com.android.settings", ICON, {}, {}, IMG + "/system_ext/priv-app/Settings/Settings.apk")}
def r(*a):
    p = subprocess.run(a, capture_output=True, text=True); assert p.returncode == 0, p.stderr[-800:]; return p.stdout
for n, (target, strs, arrs, xmls, tf) in OV.items():
    have = r(BT + "/aapt2", "dump", "resources", tf)
    for t, ks in (("string", strs), ("array", arrs), ("xml", xmls)):
        for k in ks: assert f" {t}/{k}\n" in have or f" {t}/{k} " in have, (n, t, k)
    t = f"{W}/tmp/ov/{n}"; shutil.rmtree(t, ignore_errors=True); os.makedirs(t + "/res/values")
    pk = "org.x6711.overlay." + n[5:].lower().replace("overlay", "")
    open(t + "/AndroidManifest.xml", "w").write(f'<?xml version="1.0" encoding="utf-8"?>\n<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{pk}" android:versionCode="1" android:versionName="1">\n    <uses-sdk android:minSdkVersion="37" android:targetSdkVersion="37"/><application android:hasCode="false"/>\n    <overlay android:targetPackage="{target}" android:isStatic="true" android:priority="1391"/>\n</manifest>\n')
    open(t + "/res/values/a.xml", "w").write('<?xml version="1.0" encoding="utf-8"?>\n<resources>\n' + "".join(f'    <string name="{k}" translatable="false">{v}</string>\n' for k, v in strs.items()) + "".join(f'    <string-array name="{k}" translatable="false">' + "".join(f"<item>{i}</item>" for i in v) + "</string-array>\n" for k, v in arrs.items()) + "</resources>\n")
    if xmls:
        os.makedirs(t + "/res/xml")
        for k, v in xmls.items(): open(f"{t}/res/xml/{k}.xml", "w").write(v)
    r(BT + "/aapt2", "compile", "--dir", t + "/res", "-o", t + "/r.zip")
    r(BT + "/aapt2", "link", "--no-resource-deduping", "-I", SDK + "/p/android-37.0/android.jar", "--manifest", t + "/AndroidManifest.xml", "-o", t + "/u.apk", t + "/r.zip")
    r(BT + "/zipalign", "-f", "4", t + "/u.apk", t + "/a.apk")
    r(BT + "/apksigner", "sign", "--key", K + ".pk8", "--cert", K + ".x509.pem", "--min-sdk-version", "37", "--v4-signing-enabled", "false", "--out", f"{W}/rom/overlay/{n}.apk", t + "/a.apk"); print("built", n)
# --- package rules
UT = {"com.android.chrome": ["FULL", "android.os.usertype.profile.MANAGED", "android.os.usertype.profile.PRIVATE"], GP + "webview": ["SYSTEM", "FULL", "PROFILE"],
      GP + "inputmethod.latin": ["FULL"] + ["android.os.usertype.profile." + x for x in ("CLONE", "MANAGED", "PRIVATE", "SUPERVISING")], GP + "deskclock": ["FULL"], **{GP + x: ["FULL", "android.os.usertype.profile.MANAGED"] for x in ("apps.photos", "calendar", "calculator")}, GP + "apps.nbu.files": ["FULL", "android.os.usertype.profile.MANAGED", "android.os.usertype.profile.PRIVATE"], **{p: ["FULL", "android.os.usertype.profile.MANAGED"] for p in NEW.values()}}
assert set(UT) == {p for p, _ in APPS.values()}
x = '<?xml version="1.0" encoding="utf-8"?>\n<!-- X6711: Google apps in place of the LineageOS ones.\n     Android 17 leaves preinstalled apps "stopped" (no background work at all) until they are first opened. That is kept for all others, so they cost nothing until they are used:\n     Chrome, Photos, Files, YouTube, Gmail, Maps... Keyboard, alarms and calendar reminders must work without being opened first. User types: same as on Google\'s own Android 17 image. -->\n<config>\n'
for p in ("inputmethod.latin", "deskclock", "calendar"): x += f'    <initial-package-state package="{GP}{p}" stopped="false"/>\n'
x += f'    <allow-in-power-save package="{GP}deskclock"/>\n'
for p, u in UT.items(): x += f'    <install-in-user-type package="{p}">' + "".join(f'<install-in user-type="{i}"/>' for i in u) + "</install-in-user-type>\n"
# One Files icon: Android's own file picker stays (every app uses it to choose and save files), its icon is hidden, as on Google's phones. Google Files takes over "Downloads".
assert A + "action.VIEW_DOWNLOADS" in str(C[GP + "apps.nbu.files"])
x += '    <component-override package="com.android.documentsui"><component class=".LauncherActivity" enabled="false"/><component class=".ViewDownloadsActivity" enabled="false"/></component-override>\n'
for c_, p_ in HIDE.items(): x += f'    <component-override package="{p_}"><component class="{c_}" enabled="false"/></component-override>\n'
# Google Recorder starts only when this is declared
x += '    <feature name="com.google.android.feature.PIXEL_2017_EXPERIENCE"/>\n'
open(W + "/rom/xml/sysconfig-x6711-googleapps.xml", "w").write(x + "</config>\n")
D = {GP + "deskclock": ["android.permission.POST_NOTIFICATIONS"], GP + "calendar": ["android.permission.POST_NOTIFICATIONS"],
     GP + "apps.photos": ["android.permission." + x for x in ("ACCESS_MEDIA_LOCATION", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO")]}
for d, (p, _) in APPS.items():
    if p in D: assert set(D[p]) <= set(info(apk(d))["perms"])
open(W + "/rom/xml/default-permissions-x6711-googleapps.xml", "w").write('<?xml version="1.0" encoding="utf-8"?>\n<!-- Alarms and reminders may show a notification. Photos is the gallery: same three rights as in default-permissions-google.xml, whose entry names the older signing key.\n     Everything else is asked for by the app. Can be changed in Settings. -->\n<exceptions>\n' + "".join(f'    <exception package="{p}">' + "".join(f'<permission name="{n}" fixed="false"/>' for n in l) + "</exception>\n" for p, l in D.items()) + "</exceptions>\n")
import hashlib
l = sorted(os.path.relpath(os.path.join(d, f), W + "/rom") for d, _, fs in os.walk(W + "/rom") for f in fs if f != "SHA256SUMS")
with open(W + "/rom/SHA256SUMS", "w") as o:
    for f in l: o.write(hashlib.file_digest(open(f"{W}/rom/{f}", "rb"), "sha256").hexdigest() + "  " + f + "\n")
print("files", len(l), "app MB", sum(os.path.getsize(f"{W}/rom/{f}") for f in l if f.startswith("app/")) >> 20)
