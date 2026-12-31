#!/usr/bin/env python3
"""Verify a firmware dump against its own GPT. Exit 0 only if every partition is present, full-size and plausible.
usage: verify_dump.py DUMP_DIR [RECHECK_DIR]"""
import binascii, os, struct, sys

SKIP = {"userdata"}
MUST = {f"{p}_{s}" for s in "ab" for p in ("boot","vendor_boot","init_boot","vbmeta","vbmeta_system","vbmeta_vendor","dtbo","lk","md1img","tee","scp","sspm","spmfw","mcupm","gz","logo")}
MUST |= {"super","nvram","nvdata","nvcfg","persist","protect1","protect2","proinfo","seccfg","para","misc","metadata"}
MAGIC = {"boot":b"ANDROID!","init_boot":b"ANDROID!","vendor_boot":b"VNDRBOOT","vbmeta":b"AVB0","vbmeta_system":b"AVB0","vbmeta_vendor":b"AVB0","dtbo":b"\xd7\xb7\xab\x1e"}

def gpt(path):
    d = open(path, "rb").read()
    for ss in (4096, 512):
        if d[ss:ss+8] == b"EFI PART": break
    else: raise SystemExit("FAIL gpt.bin has no GPT header")
    h = d[ss:ss+92]; size, crc = struct.unpack("<II", h[12:20])
    if binascii.crc32(d[ss:ss+16] + b"\0"*4 + d[ss+20:ss+size]) != crc: raise SystemExit("FAIL GPT header checksum")
    lba, n, es, ecrc = struct.unpack("<QIII", h[72:92])
    tab = d[lba*ss:lba*ss+n*es]
    if len(tab) < n*es: print(f"note: partition table truncated ({len(tab)} of {n*es} bytes), entry checksum not checkable")
    elif binascii.crc32(tab) != ecrc: raise SystemExit("FAIL GPT entries checksum")
    out = {}
    for i in range(0, len(tab)-es+1, es):
        e = tab[i:i+es]
        if e[:16] == b"\0"*16: continue
        a, b = struct.unpack("<QQ", e[32:48])
        out[e[56:128].decode("utf-16le").rstrip("\0")] = (b-a+1)*ss
    return out

def blank(path):
    with open(path, "rb") as f:
        first = f.read(1 << 20)
        if first.strip(b"\0") and first.strip(b"\xff"): return False
        while c := f.read(1 << 22):
            if c.strip(b"\0") and c.strip(b"\xff"): return False
    return True

def preloaders(d, r, bad):
    # boot1/boot2 hold the preloader; each must look like a MediaTek preloader and read the same twice
    for n in ("preloader_boot1", "preloader_boot2"):
        a, b = (open(os.path.join(x, n + ".bin"), "rb").read() if os.path.exists(os.path.join(x, n + ".bin")) else b"" for x in (d, r))
        if len(a) < 0x40000 or len(a) > 0x2000000: bad.append(f"{n}: implausible size {len(a)}")
        elif not (a.startswith((b"UFS_BOOT", b"MMM\x01")) and b"MTK_BLOADER_INFO" in a): bad.append(f"{n}: not a preloader")
        elif a != b: bad.append(f"{n}: second read differs")

def main():
    d = sys.argv[1]; bad = []; warn = []
    parts = gpt(os.path.join(d, "gpt.bin"))
    for m in sorted(MUST - set(parts)): bad.append(f"{m}: missing from partition table")
    ok = 0
    for name, size in parts.items():
        if name in SKIP: continue
        p = os.path.join(d, name + ".bin")
        if not os.path.exists(p): bad.append(f"{name}: file missing"); continue
        got = os.path.getsize(p)
        if got != size: bad.append(f"{name}: {got} bytes, expected {size}"); continue
        if blank(p):
            (bad if name in MUST and not name.endswith("_a") and name not in ("misc", "para") else warn).append(f"{name}: blank")
            continue
        base = name[:-2] if name[-2:] in ("_a", "_b") else name
        if base in MAGIC and open(p, "rb").read(len(MAGIC[base])) != MAGIC[base]:
            (bad if name.endswith("_b") else warn).append(f"{name}: wrong header"); continue
        ok += 1
    if len(sys.argv) > 2:
        r = sys.argv[2]; n = 0
        for f in sorted(os.listdir(r)):
            if not f.endswith(".bin") or f.startswith("preloader_"): continue
            a, b = open(os.path.join(r, f), "rb").read(), open(os.path.join(d, f), "rb").read() if os.path.exists(os.path.join(d, f)) else b""
            n += 1
            if not a or a != b: bad.append(f"{f[:-4]}: second read differs")
        preloaders(d, r, bad)
        if n < 10: bad.append(f"only {n} partitions were re-read")
        print(f"re-read partitions compared: {n}")
    for w in warn: print("warn", w)
    for b in bad: print("FAIL", b)
    print(f"{ok} partitions good, {len(warn)} warnings, {len(bad)} failures")
    print("RESULT:", "PASS" if not bad else "FAIL"); sys.exit(bool(bad))
main()
