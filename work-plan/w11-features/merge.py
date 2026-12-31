#!/usr/bin/env python3
"""merge.py SRC DST      copies the X6711 Extras source folder SRC to the new folder DST and adds the features of this folder.
merge.py --build DST     compiles DST and the overlays (two dual-app overlays, battery size).
merge.py --all           ../extras -> ./extras, then build.
Every insertion point must exist exactly once, so a changed source stops the script instead of giving a wrong result. Other people's additions
to the same files are kept: everything here is inserted next to an anchor, only TilePrefs.java is replaced (and only if it is the known version)."""
import glob, hashlib, os, re, shutil, subprocess, sys
from xml.sax.saxutils import quoteattr as q
W = os.path.dirname(os.path.abspath(__file__)); R = os.path.dirname(os.path.dirname(W))
KNOWN_TILEPREFS = "startActivity(new Intent(Intent.ACTION_POWER_USAGE_SUMMARY)); finish(); } }"
def rd(p): return open(p, encoding="utf-8").read()
def wr(p, s): open(p, "w", encoding="utf-8").write(s)
def put(s, anchor, new, after=False):
    if s.count(anchor) != 1: sys.exit(f"STOP: insertion point found {s.count(anchor)} times, expected once:\n{anchor}")
    return s.replace(anchor, anchor + new if after else new + anchor)
def swap(s, a, b): put(s, a, ""); return s.replace(a, b)

# rows with choices or a page: name, target, Settings page, group, order, key, title, search words, summary (None = the current choice), page mode
ROWS = [
    ("RingName", "Choice", "sound", "x6711_ring", 4, "ring_name", "c_name", "caller name,announce,speak", None, None),
    ("ChargeAlert", "Choice", "battery", "charging_category", 53, "chg_alert", "c_alert", "charged,unplug,notification", None, None),
    ("Health", "BatteryActivity", "battery", "power_usage_summary_category", 10, "list_health", "l_health", "battery condition,cycles,capacity,mah", "l_health_s", None),
    ("RestartIdle", "Choice", "more_security_privacy_settings", "x6711_theft", 4, "restart_idle", "c_idle", "auto restart,reboot,stolen", None, None),
    ("Clipboard", "Choice", "more_security_privacy_settings", "privacy_category", 50, "clip", "c_clip", "clipboard,paste", None, None),
    ("DnsFilter", "Choice", "wireless", None, 22, "dns", "c_dns", "ad blocker,adguard,private dns", None, None),
    ("WifiOff", "Choice", "wireless", None, 23, "wifi_off", "c_wifi", "wlan,save battery", None, None),
    ("BluetoothOff", "Choice", "connect", None, 8, "bt_off", "c_bt", "save battery", None, None),
    ("AppLock", "AppPick", "apps", "x6711_lock", 1, "list_lock", "l_lock", "app lock,applock,fingerprint,hide,private", None, "lock"),
    ("AppLockAgain", "Choice", "apps", "x6711_lock", 2, "applock_grace", "c_grace", "app lock", None, None),
    ("AppVolumes", "AppPick", "apps", "x6711_perapp", 1, "list_volume", "l_volume", "sound,quiet", None, "volume"),
    ("AppSpeed", "AppPick", "apps", "x6711_perapp", 2, "list_speed", "l_speed", "120 hz,60 hz,refresh rate,gaming,direct power", None, "speed"),
    ("CallRecordings", "Recordings", "apps", "x6711_recs", 1, "list_recs", "l_recs", "call recorder,whatsapp", "l_recs_s", None),
    ("CleanUp", "Choice", "apps", "x6711_recs", 2, "rec_keep", "c_keep", "delete,recycle bin", None, None),
]
def manifest_rows():
    o = ""; S = "com.android.settings."
    for name, target, page, group, order, key, title, words, summary, mode in ROWS:
        m = [(S + "category", "value", S + "category.ia." + page)] + ([(S + "group_key", "value", group)] if group else []) + [(S + "order", "value", str(order)), (S + "keyhint", "value", key), ("words", "value", words), (S + "title", "resource", "@string/" + title)]
        m += [(S + "summary", "resource", "@string/" + summary)] if summary else [(S + "summary_uri", "value", "content://org.x6711.extras.settings/")]
        m += [("mode", "value", mode)] if mode else []
        o += f'''        <activity-alias android:name=".{name}" android:targetActivity=".{target}" android:exported="true" android:label="@string/{title}">
            <intent-filter><action android:name="{S}action.EXTRA_SETTINGS"/><category android:name="android.intent.category.DEFAULT"/></intent-filter>
''' + "".join(f"            <meta-data android:name={q(a)} android:{b}={q(c)}/>\n" for a, b, c in m) + "        </activity-alias>\n"
    return o
PAGES = '''        <!-- lists that need a page of their own, each opened from a row on a Settings page -->
        <activity android:name=".AppPick" android:exported="false" android:theme="@style/Page"/>
        <activity android:name=".Recordings" android:exported="false" android:theme="@style/Page"/>
        <activity android:name=".BatteryActivity" android:exported="false" android:theme="@style/Page"/>
        <activity android:name=".LockActivity" android:exported="false" android:launchMode="singleInstance" android:taskAffinity="" android:excludeFromRecents="true" android:label="@string/l_lock"
            android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|keyboardHidden|density" android:theme="@style/Page"/>
'''
OTHER = '''        <receiver android:name=".FeatureReceiver" android:exported="false" android:directBootAware="true"/>
        <service android:name=".CleanJob" android:exported="false" android:permission="android.permission.BIND_JOB_SERVICE"/>
''' + "".join(f'''        <service android:name=".tiles.{c}" android:exported="true" android:label="@string/{t}" android:icon="@drawable/ic" android:permission="android.permission.BIND_QUICK_SETTINGS_TILE">
            <intent-filter><action android:name="android.service.quicksettings.action.QS_TILE"/></intent-filter></service>
''' for c, t in (("AdBlock", "t_adblock"), ("Theft", "t_theft")))
DEFAULTS = {**{k: "false" for k in "ring_flip ring_pocket ring_soft chg_note chg_hot g_armed g_unplug g_sim restart_weekly".split()}, "ring_name": "off", "applock_grace": "60", "dns": "dns.adguard-dns.com",
            **{k: "0" for k in "chg_alert restart_idle clip wifi_off bt_off rec_keep locknow battinfo".split()}}
CHOICES = [("ring_name", "say", "name_h"), ("chg_alert", "alert", None), ("restart_idle", "idle", "idle_h"), ("clip", "clip", None), ("dns", "dns", "dns_h"), ("wifi_off", "wait", "wifi_h"), ("bt_off", "wait", "bt_h"), ("applock_grace", "grace", "grace_h"), ("rec_keep", "keep", "keep_h")]
RUNTIME = [("READ_PHONE_STATE", ""), ("READ_CALL_LOG", ' whitelisted="true"'), ("READ_CONTACTS", ""), ("READ_MEDIA_AUDIO", ""), ("BLUETOOTH_CONNECT", ""), ("BLUETOOTH_SCAN", "")]

def merge(S, D):
    S, D = os.path.abspath(S), os.path.abspath(D)
    if os.path.exists(D): sys.exit(D + " already exists")
    os.makedirs(D)
    skip = shutil.ignore_patterns("tmp*", "*.apk", "__pycache__", "*.idsig"); shutil.copytree(S, D, dirs_exist_ok=True, ignore=skip)
    J = D + "/src/app/org/x6711/extras"; tp = J + "/TilePrefs.java"
    if KNOWN_TILEPREFS not in rd(tp): sys.exit("STOP: TilePrefs.java is not the known version, compare it with " + W + "/src/TilePrefs.java")
    os.remove(tp)
    def add(src, dst):
        for d, _, fs in os.walk(src):
            for f in fs:
                t = dst + d[len(src):] + "/" + f
                if os.path.exists(t): sys.exit("STOP: already there: " + t)
                os.makedirs(os.path.dirname(t), exist_ok=True); shutil.copy(d + "/" + f, t)
    add(W + "/src", J); add(W + "/stubs", D + "/src/stubs"); add(W + "/res", D + "/res")
    # manifest
    p = D + "/AndroidManifest.xml"; m = rd(p); have = set(re.findall(r'uses-permission android:name="([^"]+)"', m))
    mine = ["android.permission." + l.split()[0] for l in rd(W + "/permissions.txt").splitlines() if l.strip()]
    # not next to <queries>, <receiver .StopReceiver> and </application>: other feature sets insert there
    m = put(m, "    <uses-permission android:name=\"android.permission.RECORD_AUDIO\"/>\n", "".join(f'    <uses-permission android:name="{n}"/>\n' for n in mine if n not in have))
    m = put(m, '        <activity android:name=".TilePrefs"', PAGES + manifest_rows() + OTHER); wr(p, m)
    # defaults
    p = D + "/res/xml/prefs.xml"; s = rd(p)
    for k in DEFAULTS:
        if f'"{k}"' in s: sys.exit("STOP: setting already there: " + k)
    wr(p, put(s, "</PreferenceScreen>", "".join(f'    <{"SwitchPreference" if v == "false" else "EditTextPreference"} android:key="{k}" android:defaultValue="{v}"/>\n' for k, v in DEFAULTS.items())))
    # App.java
    # every insertion keeps one untouched line between itself and the lines the SIM recorder changes, so that its three-way merge fits on top
    p = J + "/App.java"; a = put(rd(p), "    void status() {\n", "    Features features;\n")
    a = put(a, 'rec.setEnabled(prefs.getBoolean("voip", true));', "\n        features = new Features(this); features.start();", True)
    a = put(a, "        Entries.changed(this, key);\n", "        if (features != null && features.changed(key)) { Entries.changed(this, key); return; }\n")
    a = put(a, "Object v = prefs.getAll().get(k);", ' if (k.equals("bypass") && features != null && features.watch.directPower()) v = true;', True)
    a = put(a, '        File d = new File(getFilesDir(), "ctl"); d.mkdirs(); File t = new File(d, "config.tmp");', "        b.append(Features.rootLines(prefs));\n"); wr(p, a)
    # Entries.java, Choice.java
    p = J + "/Entries.java"; s = put(rd(p), "    static E find(String k)", "    static { Rows.fill(); }\n")
    s = put(s, "        SharedPreferences p = App.of(getContext()).prefs;\n", "        Features fe = App.of(getContext()).features; Bundle own = fe == null ? null : fe.answer(method, key, x); if (own != null) return own;\n", True); wr(p, s)
    p = J + "/Choice.java"; s = put(rd(p), "        switch (k == null ? \"\" : k) {\n", "".join(f'            case "{k}": return new int[]{{R.array.{a}_n, R.array.{a}_v, {"R.string." + h if h else 0}}};\n' for k, a, h in CHOICES), True)
    s = swap(s, "        d.show();", "        Features.guarded(this, k, title, d);"); wr(p, s)
    # Search.java: the right pages, and pages that have no action of their own
    p = J + "/Search.java"; s = rd(p); s = swap(s, '{"Apps", "android.settings.APPLICATION_SETTINGS"}', '{"Apps", Intent.ACTION_MAIN, "com.android.settings.Settings$AppDashboardActivity"}')
    s = swap(s, '{"Security and privacy", "android.settings.SECURITY_SETTINGS"}', '{"More security and privacy", "com.android.settings.MORE_SECURITY_PRIVACY_SETTINGS"}')
    s = swap(s, '"com.android.settings", null, key, -1', '"com.android.settings", p.length > 2 ? p[2] : null, key, -1'); wr(p, s)
    # Settings may ask in the short moment while this app is still starting. An error here would close Settings, so it gets "not yet" instead
    p = J + "/Entries.java"; s = put(rd(p), "        SharedPreferences p = App.of(getContext()).prefs;\n", "        if (p == null && !method.equals(\"getEntryData\")) { r.putBoolean(\"set_checked_error\", true); return r; }\n", True); wr(p, s)
    # Only for the owner. Without this line the phone also puts the app into the second profile of cloned apps, and opening Settings would start a second call recorder there
    p = D + "/rom/xml/sysconfig-org.x6711.extras.xml"; s = rd(p)
    if "install-in-user-type" in s: sys.exit("STOP: sysconfig already has install-in-user-type")
    wr(p, put(s, "</config>", '    <install-in-user-type package="org.x6711.extras">\n        <install-in user-type="SYSTEM"/>\n    </install-in-user-type>\n'))
    # root helper
    h = D + "/rom/x6711-extras.sh"; s = put(rd(h), "\napply() {\n", "\n" + rd(W + "/rom/helper-part.sh")); i = s.index("\napply() {\n"); j = s.index("\n}\n", i); s = s[:j] + "\n    features_apply" + s[j:]
    s = put(s, "rm -f $RUN/x6711_vib", "rm -f $RUN/x6711_clip $RUN/x6711_locknow $RUN/x6711_battinfo; "); wr(h, s); subprocess.run(["sh", "-n", h], check=True)
    permissions(D)
    p = D + "/build.py"; s = rd(p); k = re.search(r'\bE = "[^"]*"', s)
    if not k: sys.exit("STOP: build.py has no folder line")
    wr(p, s.replace(k.group(0), f'E = "{D}"')); print("merged into", D)

def permissions(D):
    """The list of privileged permissions is worked out from the finished manifest and from the protection levels read from the phone. A missing entry stops the phone from starting."""
    m = rd(D + "/AndroidManifest.xml"); prot = dict(l.split(" ", 1) for l in rd(W + "/permissions-of-phone.txt").splitlines() if " " in l); asked = re.findall(r'uses-permission android:name="([^"]+)"', m)
    unknown = [n for n in asked if n not in prot]
    if unknown: sys.exit(f"STOP: not defined on the phone: {unknown}")
    if len(asked) != len(set(asked)): sys.exit("STOP: a permission is asked for twice")
    want = [n for n in asked if "privileged" in prot[n].split("|")]; x = D + "/rom/xml/privapp-permissions-org.x6711.extras.xml"; s = rd(x)
    for n in want:
        if f'"{n}"' not in s: s = put(s, "</privapp-permissions>", f'    <permission name="{n}"/>\n')
    wr(x, s); assert set(want) <= set(re.findall(r'<permission name="([^"]+)"/>', s)); print("privileged permissions:", len(want), "of", len(asked))
    x = D + "/rom/xml/default-permissions-org.x6711.extras.xml"; s = rd(x)
    for n, e in RUNTIME:
        if f'.{n}"' not in s: s = put(s, "</exception>", f'<permission name="android.permission.{n}" fixed="false"{e}/>')
    wr(x, s); missing = [n for n in asked if "dangerous" in prot[n].split("|") and f'"{n}"' not in s]
    if missing: sys.exit(f"STOP: not granted at first start: {missing}")

def build(D):
    D = os.path.abspath(D); subprocess.run([sys.executable, D + "/build.py"], check=True)
    B = R + "/work-plan/builtinrec/dl/sdk"; BT = B + "/b/android-37.0"; K = R + "/keys/x6711-app"
    for n, o in (("dualapps-fw", "X6711DualApps.apk"), ("dualapps-settings", "X6711DualAppsSettings.apk"), ("power", "X6711PowerProfile.apk")):
        t = f"{D}/tmp-rro/{n}"; shutil.rmtree(t, ignore_errors=True); os.makedirs(t)
        # the public android.jar does not list these resource names; the overlay's own values are matched by name on the phone
        subprocess.run([BT + "/aapt2", "compile", "--dir", f"{W}/rro/{n}/res", "-o", t + "/r.zip"], check=True)
        subprocess.run([BT + "/aapt2", "link", "--no-resource-deduping", "-I", B + "/p/android-37.0/android.jar", "--manifest", f"{W}/rro/{n}/AndroidManifest.xml", "-o", t + "/u.apk", t + "/r.zip"], check=True)
        subprocess.run([BT + "/zipalign", "-f", "4", t + "/u.apk", t + "/a.apk"], check=True)
        subprocess.run([BT + "/apksigner", "sign", "--key", K + ".pk8", "--cert", K + ".x509.pem", "--min-sdk-version", "36", "--v4-signing-enabled", "false", "--out", f"{D}/{o}", t + "/a.apk"], check=True); print("built", o)
if len(sys.argv) == 3 and sys.argv[1] == "--build": build(sys.argv[2])
elif sys.argv[1:] == ["--all"]: merge(R + "/work-plan/extras", W + "/extras"); build(W + "/extras")
elif len(sys.argv) == 3: merge(sys.argv[1], sys.argv[2])
else: sys.exit(__doc__)
