#!/usr/bin/env python3
"""make-ota.py OLD.img NEW.img FROM TO OUT.xup [--private]: the changed blocks between two versions of the system, signed, for the page "System update".
Refuses to write blocks of files that are not ours to publish (Google, Infinix, MediaTek ...), unless --private is given (then the file must not leave this computer and the phone)."""
import sys, os, struct, hashlib, gzip, base64, subprocess, re, collections
B = 4096; old, new, v1, v2, out = sys.argv[1:6]; private = "--private" in sys.argv; R = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OURS = re.compile(r"(?i)x6711|^/system/(build\.prop|product/etc/build\.prop|system_ext/etc/build\.prop)$")
def blocks(f):
    h = []; s = hashlib.sha256()
    with open(f, "rb") as g:
        while (y := g.read(B * 1024)):
            s.update(y)
            for k in range(0, len(y), B): h.append(hashlib.blake2b(y[k:k + B], digest_size=16).digest())
    assert os.path.getsize(f) % B == 0; return h, s.hexdigest()
def prop(f):
    t = subprocess.run(["debugfs", "-R", "cat /system/build.prop", f], capture_output=True, text=True).stdout; g = lambda r: (re.search(r, t, re.M) or sys.exit("no " + r + " in " + f))[1]
    return g(r"^ro\.system\.build\.fingerprint=.*/x6711\.(\d+):"), g(r"^ro\.build\.version\.security_patch=(.*)$")
(n1, p1), (n2, p2) = prop(old), prop(new)
if (n1, n2) != (v1, v2): sys.exit("REFUSED: the images are versions %s and %s" % (n1, n2))   # the updater goes by these numbers
if p1 != p2 and "--new-patch" not in sys.argv: sys.exit("REFUSED: other security fixes (%s, %s): after going back the phone may not open its data any more. Test that first, or use the cable (--new-patch allows it)" % (p1, p2))
a, sa = blocks(old); b, sb = blocks(new); where = {}
for i, h in enumerate(a): where.setdefault(h, i)
# each block: same place, else next to the one before, else anywhere
src = []; prev = -2
for i, h in enumerate(b):
    p = i if i < len(a) and a[i] == h else prev + 1 if 0 <= prev + 1 < len(a) and a[prev + 1] == h else where.get(h, -1); src.append(p); prev = p if p >= 0 else -2
runs = []
for p in src:
    if runs and (p < 0) == (runs[-1][1] < 0) and (p < 0 or runs[-1][1] + runs[-1][2] == p): runs[-1][2] += 1
    else: runs.append(["n" if p < 0 else "k", p, 1])
# each old block may stay only once; short pieces are copied, so that the map stays small
used = bytearray(len(a)); ops = []
for r in sorted((r for r in runs if r[0] == "k"), key=lambda r: -r[2]):
    if r[2] < 64 or any(used[r[1]:r[1] + r[2]]): r[0] = "c"
    else: used[r[1]:r[1] + r[2]] = b"\1" * r[2]
n = [i for i, p in enumerate(src) if p < 0]; names = collections.Counter()
if n:
    q = subprocess.run(["debugfs", "-f", "-", new], input="icheck " + " ".join(map(str, n)) + "\n", capture_output=True, text=True).stdout; owner = {}
    for l in q.splitlines():
        m = re.match(r"^(\d+)\t(\d+)$", l)
        if m: owner[int(m[1])] = int(m[2])
    ino = sorted(set(owner.values())); path = {}
    if ino:
        for l in subprocess.run(["debugfs", "-f", "-", new], input="ncheck " + " ".join(map(str, ino)) + "\n", capture_output=True, text=True).stdout.splitlines():
            m = re.match(r"^(\d+)\t(/.*)$", l)
            if m: path[int(m[1])] = m[2]
    # a block that belongs to a file can be its list of pieces (ext4 extent block, magic F30A, a checked header): that is the file system's, not the file's
    f = open(new, "rb"); fs = int(re.search(r"(?m)^Block count:\s+(\d+)", subprocess.run(["dumpe2fs", "-h", new], capture_output=True, text=True).stdout)[1]); free = set()
    for l in re.findall(r"(?m)^  Free blocks: (.*)$", subprocess.run(["dumpe2fs", new], capture_output=True, text=True).stdout):
        for x, y in re.findall(r"(\d+)(?:-(\d+))?", l): free.update(range(int(x), int(y or x) + 1))
    def lists(q):   # the file system's own answer: which blocks hold the list of pieces of this file
        return {int(x) for x in re.findall(r"(?m)^\s*\d+/\s*\d+\s+\d+/\s*\d+\s+\d+ -\s+\d+\s+(\d+)\s+\d+\s*$", subprocess.run(["debugfs", "-R", 'ex "%s"' % q, new], capture_output=True, text=True).stdout)}
    def index(i): f.seek(i * B); return struct.unpack("<H", f.read(2))[0] == 0xF30A
    for o in {owner[i] for i in owner}:
        l = lists(path[o]) if o in path else set()
        for i in [i for i in owner if owner[i] == o and i in l and index(i)]: del owner[i]
    if any(i in free for i in n if i < fs): f.seek(0); assert all(not any((f.seek(i * B), f.read(B))[1]) for i in n if i in free), "old bytes in unused space"
    print("file system %d blocks, seal %d blocks" % (sum(i < fs and i not in owner for i in n), sum(i >= fs for i in n)))
    for i in n: names[path.get(owner[i], "inode %d" % owner[i]) if i in owner else "(file system)"] += 1
bad = [x for x in names if x != "(file system)" and not OURS.search(x)]
for x, c in names.most_common(40): print("%8.1f MB  %s%s" % (c * B / 1e6, x, "   NOT OURS" if x in bad else ""))
if bad and not private: sys.exit("REFUSED: %d files are not ours to publish" % len(bad))
plan = "from %s\nto %s\nold %s %d\nnew %s %d\n" % (v1, v2, sa, len(a) * B, sb, len(b) * B) + "".join(("n %d\n" % r[2]) if r[0] == "n" else "%s %d %d\n" % tuple(r) for r in runs); plan = plan.encode()
sig = subprocess.run(["openssl", "dgst", "-sha256", "-sign", R + "/keys/ota.pem"], input=plan, capture_output=True, check=True).stdout
with open(out, "wb") as o, open(new, "rb") as g:
    o.write(b"X6711OTA1\n" + base64.b64encode(sig) + b"\n%d\n" % len(plan) + plan)
    with gzip.GzipFile(filename="", mode="wb", fileobj=o, mtime=0, compresslevel=9) as z:
        for i in n: g.seek(i * B); z.write(g.read(B))
c = collections.Counter()
for r in runs: c[r[0]] += r[2]
print("pieces %d, stays %.0f MB, copied %.1f MB, new %.1f MB, file %.1f MB%s" % (len(runs), c["k"] * B / 1e6, c["c"] * B / 1e6, c["n"] * B / 1e6, os.path.getsize(out) / 1e6, "  PRIVATE" if private else ""))
