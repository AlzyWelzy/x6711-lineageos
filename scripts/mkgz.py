#!/usr/bin/env python3
"""mkgz.py IMG OUT: fast multi-core gzip as one normal gzip member (the phone's installer needs a single member)."""
import zlib, hashlib, concurrent.futures as cf, struct, sys, os
src, out = sys.argv[1:3]; B = 8 << 20; n = os.path.getsize(src)
def c(i):
    with open(src, 'rb') as f: f.seek(i * B); b = f.read(B)
    z = zlib.compressobj(3, zlib.DEFLATED, -15); return b, z.compress(b) + z.flush(zlib.Z_FINISH if (i + 1) * B >= n else zlib.Z_FULL_FLUSH)
crc = 0; h = hashlib.sha256()
with open(out, 'wb') as o, cf.ThreadPoolExecutor(8) as ex:
    o.write(b'\x1f\x8b\x08\0\0\0\0\0\0\x03'); N = (n + B - 1) // B
    for k in range(0, N, 16):
        for b, z in ex.map(c, range(k, min(N, k + 16))): crc = zlib.crc32(b, crc); h.update(b); o.write(z)
    o.write(struct.pack('<II', crc, n & 0xffffffff))
print('source', h.hexdigest())
