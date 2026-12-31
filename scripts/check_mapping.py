import re, sys
# Which versioned names used by the vendor policy have no counterpart in an image's mapping? Compared with stock.
def rd(p):
    try: return open(p, errors="replace").read()
    except FileNotFoundError: return ""
v = rd("vendor/vendor_sepolicy.cil") + rd("vendor/plat_pub_versioned.cil")
used = set(re.findall(r"\b([a-z][a-z0-9_]*_31_0)\b", v)); inv = set(re.findall(r"\b([a-z][a-z0-9_]*_31_0)\b", rd("vendor/vendor_sepolicy.cil")))
def mapped(*fs):
    t = "".join(map(rd, fs)); return {m for m, body in re.findall(r"\(typeattributeset ([a-z0-9_]+_31_0) \(([^)]*)\)\)", t) if body.strip()}
S = "stock/system/etc/selinux/mapping/31.0.cil", "stock/system_ext/etc/selinux/mapping/31.0.cil"
stock = used - mapped(*S); print(f"vendor policy uses {len(used)} versioned names; stock leaves {len(stock)} unmapped")
for n in ("los21-a14", "restless-a17"):
    miss = used - mapped(f"{n}/etc_selinux_mapping_31.0.cil", f"{n}/system_ext_etc_selinux_mapping_31.0.cil"); extra = sorted(miss - stock)
    print(f"{n}: {len(miss)} unmapped, {len(extra)} of them mapped on stock; {len([x for x in extra if x in inv])} used in vendor's own rules")
    print("   ", ", ".join(x[:-5] for x in extra)[:1500] or "none")
