"""compare_images.py ORIG NEW WORK: compare every path in two ext4 images (type, mode, owner, size, link target, xattrs, contents)."""
import concurrent.futures as cf, hashlib, os, re, subprocess, sys
A, B, W = sys.argv[1:4]; os.makedirs(W, exist_ok=True)
def dbg(img, cmds):
    f = f"{W}/cmd{os.getpid()}_{abs(hash((img, cmds)))}"; open(f, "w").write(cmds)
    return subprocess.run(["debugfs", "-f", f, img], capture_output=True, text=True, errors="replace").stdout
def walk(img):
    out, todo = {}, ["/"]
    while todo:
        txt = dbg(img, "".join(f'ls -p "{d}"\n' for d in todo)); nxt = []
        parts = re.split(r'^debugfs: +ls -p "(.*)"$', txt, flags=re.M)[1:]
        for d, body in zip(parts[::2], parts[1::2]):
            for l in body.splitlines():
                p = l.split("/")
                if len(p) < 7 or p[5] in (".", "..", "") or p[1] == "0": continue
                path = d.rstrip("/") + "/" + p[5]; out[path] = p[2]
                if p[2].startswith("04"): nxt.append(path)
        todo = nxt
    return out
def meta(img, paths):
    txt = dbg(img, "".join(f'stat "{p}"\n' for p in paths)); r = {}
    parts = re.split(r'^debugfs: +stat "(.*)"$', txt, flags=re.M)[1:]
    for p, b in zip(parts[::2], parts[1::2]):
        g = lambda rx: (re.search(rx, b) or [None, None])[1]
        ea = re.search(r"Extended attributes:\n(.*?)(?:\nInode checksum|\nEXTENTS|\nBLOCKS|\nFast link|\Z)", b, re.S)
        typ = g(r"Type: (\S+)")
        r[p] = (typ, g(r"Mode: +(\S+)"), g(r"User: +(\S+)"), g(r"Group: +(\S+)"), g(r"Size: (\d+)") if typ != "directory" else None, g(r'Fast link dest: "(.*)"'), tuple(sorted(x.strip() for x in ea[1].splitlines())) if ea else ())
    return r
def tree(img, paths):
    # hash through a pipe: nothing is written to disk
    def one(p):
        q = subprocess.Popen(["debugfs", "-R", f'cat "{p}"', img], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL); h = hashlib.sha256(); n = 0
        while c := q.stdout.read(1 << 20): h.update(c); n += len(c)
        q.wait(); return p, (h.hexdigest(), n)
    with cf.ThreadPoolExecutor(5) as ex: return dict(ex.map(one, paths))
def full(img, name):
    m = meta(img, sorted(walk(img))); h = tree(img, [p for p in m if m[p][0] == "regular"])
    short = [p for p in h if h[p][1] != int(m[p][4])]
    if short: print("INCOMPLETE READS in", name, short[:5]); os._exit(2)
    return m, h
with cf.ThreadPoolExecutor(2) as ex: (ma, ha), (mb, hb) = ex.map(lambda t: full(*t), ((A, "a"), (B, "b")))
lab = sum(1 for m in mb.values() if not any("security.selinux" in e for e in m[6]))
reg = sum(1 for m in ma.values() if m[0] == "regular")
print(f"paths: {len(ma)} original, {len(mb)} new; regular files {reg}, contents compared {len(ha)}; paths without a security label: new {lab}, original {sum(1 for m in ma.values() if not any('security.selinux' in e for e in m[6]))}")
print("only in original:", sorted(set(ma) - set(mb)) or "none", "| only in new:", sorted(set(mb) - set(ma)) or "none")
dm = [p for p in ma if p in mb and (ma[p][:4] + ma[p][5:]) != (mb[p][:4] + mb[p][5:])]; print("permission, owner, link or label changes:", dm or "none")
for p in dm[:5]: print("  ", p, ma[p], "->", mb[p])
dc = sorted(p for p in ha if ha[p] != hb.get(p)); print("content changes:", dc)
import json
if len(sys.argv) > 4:   # EXPECT.json: {"content": [...], "added": [...], "removed_prefix": [...]}
    x = json.load(open(sys.argv[4])); want = sorted(x["content"]); add = sorted(x["added"]); pre = tuple(x["removed_prefix"])
    gone = set(ma) - set(mb); extra = sorted(p for p in gone if not p.startswith(pre)); missed = [q for q in pre if not any(p.startswith(q) for p in gone)]
    still = [p for p in mb if p.startswith(pre) and p not in add]
    real_dc = sorted(p for p in dc if p in mb)
    print("unexpected removals:", extra or "none", "| not removed:", still or missed or "none", "| unexpected content changes:", sorted(set(real_dc) ^ set(want)) or "none")
    ok = real_dc == want and not dm and not extra and not still and not missed and sorted(set(mb) - set(ma)) == add and lab <= sum(1 for m in ma.values() if not any("security.selinux" in e for e in m[6])) and len(ha) >= reg > 1000
    print("COMPARE:", "PASS" if ok else "FAIL"); sys.exit(not ok)
want = ["/system/bin/rw-system.sh", "/system/build.prop", "/system/product/etc/build.prop"]
ok = dc == want and not dm and set(ma) == set(mb) and len(ha) >= reg > 1000
print("COMPARE:", "PASS" if ok else "FAIL"); sys.exit(not ok)
