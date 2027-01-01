#!/usr/bin/env python3
"""patch-cameraserver.py IN OUT
The rear camera of this phone is dead hardware and crashes the camera service when opened.
Camera 0 is answered by the working front camera (id 1), reported as "facing back"; its flashlight stays real.
Photos taken sideways through camera 0 are turned the right way (jpeg orientation 0 <-> 180).
After a repair: build without it, or as root setprop persist.sys.phh.include_all_cameras 1 and restart. Source: cave.s, mkcave.sh"""
import struct,sys,hashlib,os
H=os.path.dirname(os.path.abspath(__file__))
d=bytearray(open(sys.argv[1],'rb').read())
assert hashlib.sha256(d).hexdigest()=='50532a0bfc60b38c2af194da03df20e1f0a56a01c39699f463e3ba2eeb177cde','unknown cameraserver'
t=open(H+'/cave.txt').read().split('\ncode\n'); sym={l.split()[2]:int(l.split()[0],16) for l in t[0].split('\n')[1:]}; cave=bytes.fromhex(t[1])
C=0x3b13a0; W=0xbc000; WS=0x2f53a0                    # end of the code segment (file offset = address)
assert C==W+WS and not any(d[C:C+len(cave)+64]) and C+len(cave)<0x3b4000
d[C:C+len(cave)]=cave
ph=struct.unpack_from('<Q',d,32)[0]
for i in range(struct.unpack_from('<H',d,56)[0]):
    o=ph+56*i; t,f,off,va,pa,fs,ms,al=struct.unpack_from('<IIQQQQQQ',d,o)
    if t==1 and va==W: assert (off,fs,ms,f)==(W,WS,WS,5); struct.pack_into('<QQ',d,o+32,WS+len(cave),WS+len(cave)); break
else: raise SystemExit('segment')
def word(a): return struct.unpack_from('<I',d,a)[0]
def bl(a,t,op=0x94000000): return op|((t-a)//4&0x3ffffff)
for a,old,new in ((0x14fdc4,0x14f158,'hook_start'),(0x1538d0,0x14f158,'hook_dev'),(0x150860,0x13f880,'hook_kind'),(0x216418,0x3ad8f0,'hook_req')):
    assert word(a)==bl(a,old),hex(a); struct.pack_into('<I',d,a,bl(a,sym[new]))
assert word(0x15355c)==0xf940d675; struct.pack_into('<I',d,0x15355c,bl(0x15355c,sym['hook_saved']))
assert word(0x152550)==bl(0x152550,0x153520)
open(sys.argv[2],'wb').write(d)
