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
