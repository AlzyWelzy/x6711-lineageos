#!/usr/bin/env python3
"""make-power.py          writes power/res/xml/power_profile.xml from the maker's own overlay (values unchanged).
make-power.py APK      reads the file back out of a finished APK the way Android 17's PowerProfile does and compares it with the phone's processor."""
import os, re, subprocess, sys
W = os.path.dirname(os.path.abspath(__file__)); R = W + "/../../.."; AAPT = R + "/work-plan/builtinrec/dl/sdk/b/android-37.0/aapt2"; STOCK = R + "/work-stock/product/overlay/framework-res__auto_generated_rro_product.apk"
def read(apk):
    """[(tag, name, [values])], in file order"""
    o = []; path = "res/xml/power_profile.xml"
    for l in subprocess.run([AAPT, "dump", "xmltree", apk, "--file", path], capture_output=True, text=True, check=True).stdout.splitlines():
        if m := re.match(r"\s*E: (\w+)", l): tag = m.group(1); o += [[tag, None, []]] if tag in ("item", "array") else []; assert tag in ("device", "item", "array", "value"), tag
        elif (m := re.match(r'\s*A: name="([^"]*)"', l)) and tag != "device": o[-1][1] = m.group(1)
        elif m := re.match(r"\s*T: '(.*)'", l): o[-1][2].append(m.group(1))
    return o
if len(sys.argv) == 1:
    x = ['<?xml version="1.0" encoding="utf-8"?>', "<!-- The maker's own values for the Infinix X6711, taken from its product overlay by make-power.py -->", '<device name="Android">']
    for tag, name, v in read(STOCK):
        if tag == "item": x.append(f'    <item name="{name}">{v[0]}</item>')
        elif v: x.append(f'    <array name="{name}">' + "".join(f"<value>{i}</value>" for i in v) + "</array>")   # one array of the maker is empty
    open(W + "/power/res/xml/power_profile.xml", "w").write("\n".join(x + ["</device>", ""])); print("written,", len(x) - 3, "entries"); sys.exit()
new = {n: (t, [float(i) for i in v]) for t, n, v in read(sys.argv[1])}; old = {n: (t, [float(i) for i in v]) for t, n, v in read(STOCK) if v}; bad = 0
def ok(what, c):
    global bad; print("ok  " if c else "FAIL", what); bad |= not c
ok("same values as the maker's file", new == old); ok("battery 5000 mAh", new["battery.capacity"] == ("item", [5000.0]))
phone = [l.split() for l in open(W + "/phone-cpu.txt")]   # first core, number of cores, speeds
cores = new["cpu.clusters.cores"][1]; ok(f"{len(phone)} clusters, {[int(c) for c in cores]} cores", cores == [float(p[1]) for p in phone])
first = 0
for i, p in enumerate(phone):
    s, w = new[f"cpu.core_speeds.cluster{i}"][1], new[f"cpu.core_power.cluster{i}"][1]
    ok(f"cluster {i}: starts at core {first}, {len(s)} speeds like the phone", s == [float(k) for k in p[2:]] and int(p[0]) == first); ok(f"cluster {i}: a power value for every speed, rising", len(w) == len(s) and w == sorted(w) and w[0] > 0); first += int(cores[i])
for n in ("cpu.active", "cpu.idle", "cpu.suspend", "screen.on", "screen.full", "ambient.on", "wifi.controller.idle", "modem.controller.rx", "radio.active"): ok(f"{n} = {new.get(n, (0, ['missing']))[1]}", n in new)
ok("no newer display names next to the old ones", not any(n.startswith(("screen.on.display", "ambient.on.display", "cpu.scaling_")) for n in new)); sys.exit(bad)
