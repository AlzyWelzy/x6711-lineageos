#!/usr/bin/env python3
"""permcalc.py APK... : which requested permissions are privileged on this platform (framework-res of the image). Read only."""
import re,subprocess,sys,os
B=os.path.dirname(os.path.abspath(__file__)); A=B+'/../builtinrec/dl/sdk/b/android-37.0/aapt2'
def dump(f): return subprocess.run([A,'dump','xmltree','--file','AndroidManifest.xml',f],capture_output=True,text=True).stdout
def els(t,tag):
    # attributes of every <tag> element
    out=[];cur=None
    for l in t.splitlines():
        s=l.strip()
        if s.startswith('E: '): cur={} if s.split()[1]==tag else None; 
        if s.startswith('E: ') and cur is not None: out.append(cur)
        if s.startswith('A: ') and cur is not None:
            m=re.match(r'A: (?:\S+/)?([\w:.]+?)(?:\(0x[0-9a-f]+\))?=(.*)',s)
            if m: cur[m.group(1).split(':')[-1]]=re.sub(r' \(Raw.*','',m.group(2)).strip('"')
    return out
BASE={0:'normal',1:'dangerous',2:'signature',3:'signatureOrSystem',4:'internal'}
def platform():
    d={}
    for e in els(dump(B+'/img/apk/framework-res.apk'),'permission'): d[e['name']]=int(e.get('protectionLevel','0'),0)
    return d
def requested(f):
    t=dump(f); return sorted({e['name'] for tag in ('uses-permission','uses-permission-sdk-23','uses-permission-sdk-m') for e in els(t,tag) if 'name' in e})
if __name__=='__main__':
    P=platform(); print(len(P),'platform permissions')
    for f in sys.argv[1:]:
        print('==',f)
        for n in requested(f):
            v=P.get(n)
            if v is None: continue
            b=v&0xf
            if b==1: print('  dangerous ',n)
            elif b!=0: print('  ',BASE[b],hex(v),'PRIV' if (v&0x10 or b==3) else '    ',n)
