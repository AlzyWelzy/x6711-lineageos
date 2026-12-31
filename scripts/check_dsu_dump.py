#!/usr/bin/env python3
"""check_dsu_dump.py DIR: content sanity checks on a dump-dsu.sh backup.
Every critical partition must be present and not blank; boot images must have the right headers;
both preloaders must look like MediaTek UFS preloaders; the primary and backup GPT must pass their CRC checks
and list every partition that was copied."""
import sys, os, struct, zlib
D = sys.argv[1]
MUST = {f"{p}_{s}" for s in "ab" for p in ("boot","vendor_boot","init_boot","vbmeta","vbmeta_system","vbmeta_vendor","dtbo","lk","md1img","tee","scp","sspm","spmfw","mcupm","gz","logo")}
MUST |= {"super","nvram","nvdata","nvcfg","persist","protect1","protect2","proinfo","seccfg","para","misc","metadata","preloader_a","preloader_b"}
MAGIC = {"boot":b"ANDROID!","init_boot":b"ANDROID!","vendor_boot":b"VNDRBOOT","vbmeta":b"AVB0","vbmeta_system":b"AVB0","vbmeta_vendor":b"AVB0","dtbo":b"\xd7\xb7\xab\x1e"}
bad, warn = [], []
def blank(path):
    with open(path, "rb") as f:
        while (c := f.read(1 << 22)):
            if c.strip(b"\x00") and c.strip(b"\xff"): return False
    return True
def gpt(path, backup):
    raw = open(path, "rb").read(); bs = 4096
    hdr = raw[bs:2*bs] if not backup else raw[-bs:]
    if hdr[:8] != b"EFI PART": return None, "no GPT signature"
    size = struct.unpack_from("<I", hdr, 12)[0]; crc = struct.unpack_from("<I", hdr, 16)[0]
    h = bytearray(hdr[:size]); h[16:20] = b"\0\0\0\0"
    if zlib.crc32(h) & 0xffffffff != crc: return None, "header CRC wrong"
    my_lba, = struct.unpack_from("<Q", hdr, 24); ent_lba, = struct.unpack_from("<Q", hdr, 72)
    n, esz, ecrc = struct.unpack_from("<IIL", hdr, 80)
    first_lba = 0 if not backup else my_lba - (len(raw) // bs - 1)   # LBA of the first block in this file
    off = (ent_lba - first_lba) * bs
    ents = raw[off:off+n*esz]
    if zlib.crc32(ents) & 0xffffffff != ecrc: return None, "entry CRC wrong"
    names = set()
    for i in range(n):
        e = ents[i*esz:(i+1)*esz]
        if e[:16] != b"\0"*16: names.add(e[56:128].decode("utf-16le").rstrip("\0"))
    return names, None
parts = {l.split()[0] for l in open(os.path.join(D, "partitions.txt"))}
def init_boot_unused(slot):
    """True only if boot carries its own ramdisk and no signed vbmeta image mentions init_boot."""
    try:
        h = open(os.path.join(D, f"boot_{slot}.bin"), "rb").read(16)
        if h[:8] != b"ANDROID!" or struct.unpack_from("<I", h, 12)[0] == 0: return False
        vb = [open(os.path.join(D, f"{v}_{slot}.bin"), "rb").read() for v in ("vbmeta", "vbmeta_system", "vbmeta_vendor")]
        return all(v[:4] == b"AVB0" for v in vb) and not any(b"init_boot" in v for v in vb)
    except OSError: return False
UNUSED = {f"init_boot_{x}" for x in "ab" if init_boot_unused(x)}
for m in sorted(MUST):
    f = os.path.join(D, m + ".bin")
    if not os.path.exists(f): bad.append(f"{m}: missing"); continue
    if blank(f):
        if m in UNUSED: print("note", m, "is blank and unused on this phone (ramdisk is in boot, not listed in vbmeta)"); continue
        (warn if m.endswith("_a") or m in ("misc","para") else bad).append(f"{m}: blank")
for p in sorted(parts):
    base = p[:-2] if p[-2:] in ("_a","_b") else p
    if base in MAGIC and not (p in UNUSED and blank(os.path.join(D, p + ".bin"))):
        head = open(os.path.join(D, p + ".bin"), "rb").read(8)
        if not head.startswith(MAGIC[base]): (bad if p.endswith("_b") else warn).append(f"{p}: header {head[:8]!r}")
for n in ("preloader_a", "preloader_b"):
    a = open(os.path.join(D, n + ".bin"), "rb").read()
    if not (a.startswith((b"UFS_BOOT", b"MMM\x01")) and b"MTK_BLOADER_INFO" in a): bad.append(f"{n}: does not look like a preloader")
gnames = {}
for f, b in (("pgpt.bin", False), ("sgpt.bin", True)):
    names, err = gpt(os.path.join(D, f), b)
    if err: bad.append(f"{f}: {err}")
    else: gnames[f] = names
if gnames:
    names = next(iter(gnames.values()))
    sdc_parts = {p for p in parts if p not in ("preloader_a", "preloader_b")}
    for p in sorted(sdc_parts - names): bad.append(f"{p}: copied but not in the GPT")
    for p in sorted(names - sdc_parts - {"userdata"}): bad.append(f"{p}: in the GPT but not copied")
    if len(gnames) == 2 and gnames["pgpt.bin"] != gnames["sgpt.bin"]: bad.append("primary and backup GPT disagree")
for w in warn: print("warn", w)
for b in bad: print("FAIL", b)
print(f"checked {len(parts)} partitions, {len(gnames)} GPT copies")
print("CONTENT RESULT:", "PASS" if not bad else "FAIL"); sys.exit(1 if bad else 0)
