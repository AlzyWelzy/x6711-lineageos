"""Every class, method and field that the changed classes use must exist in the app or in the Android 17 SDK, and be accessible."""
import re, glob, os, subprocess, sys, functools
B=os.environ["X6711_ROOT"] + "/work-plan/builtinrec"; M=B+"/tmp/smali-check"; AJ=B+"/dl/sdk/p/android-37.0/android.jar"
@functools.lru_cache(None)
def app(c):
    f=f"{M}/{c[1:-1]}.smali"
    if not os.path.exists(f): return None
    s=open(f).read(); return dict(flags=re.search(r"^\.class (.*)",s,re.M)[1].split(), sup=re.findall(r"^\.(?:super|implements) (\S+)",s,re.M),
        m={x.split()[-1]:x.split()[:-1] for x in re.findall(r"^\.method (.*)",s,re.M)}, f={x.split(" = ")[0].split()[-1]:x.split()[:-1] for x in re.findall(r"^\.field (.*)",s,re.M)})
@functools.lru_cache(None)
def sdk(c):
    r=subprocess.run(["javap","-s","-protected","-bootclasspath",AJ,"-cp",AJ,c[1:-1].replace("/",".")],capture_output=True,text=True)
    if r.returncode or "Compiled" not in r.stdout and "class" not in r.stdout and "interface" not in r.stdout: return None
    return r.stdout
def sdk_has(c,name,desc):
    s=sdk(c)
    if s is None: return False
    n=c[1:-1].split("/")[-1].replace("$",".") if name=="<init>" else name
    for a,b in re.findall(r"^\s+(.*?);\n\s+descriptor: (\S+)",s,re.M):
        k=a.split("(")[0].split()[-1]
        if (k==n or (name=="<init>" and k.replace("$",".").endswith("."+n))) and b==desc: return True
    h=re.search(r"(?:class|interface) .*",s)[0]; sup=re.findall(r"(?:extends|implements|,)\s*([\w.$]+)",re.sub(r"<[^{]*?>(?=[ ,{])","",h))
    return any(sdk_has("L"+p.replace(".","/")+";",name,desc) for p in sup) or (c!="Ljava/lang/Object;" and sdk_has("Ljava/lang/Object;",name,desc))
def find(c,kind,key,frm):
    a=app(c)
    if a is None:
        name,desc=(key.split("(")[0],"("+key.split("(")[1]) if kind=="m" else key.split(":")
        return "sdk" if sdk_has(c,name,desc) else None
    if key in a[kind]:
        fl=a[kind][key]
        if "private" in fl and frm!=c: return "PRIVATE"
        if not {"public","private","protected"}&set(fl) and frm.rsplit("/",1)[0]!=c.rsplit("/",1)[0]: return "PACKAGE-PRIVATE"
        return "app"
    for p in a["sup"]:
        r=find(p,kind,key,frm)
        if r: return r
bad=0; n=0
for f in sorted(glob.glob(M+"/com/android/incallui/call/CallRecorder*.smali")+glob.glob(M+"/com/android/dialer/callrecord/**/*.smali",recursive=True)+[M+"/com/android/dialer/app/settings/SoundSettingsFragment.smali"]+glob.glob(M+"/com/android/incallui/CallButtonPresenter*.smali")+[M+"/com/android/incallui/InCallServiceImpl.smali"]):
    frm="L"+os.path.relpath(f,M)[:-6]+";"
    refs=set(re.findall(r"(L[\w/$]+;)->(\S+)",re.sub(r"(?m)^\s*#.*$","",open(f).read())))
    for c,k in refs:
        n+=1; r=find(c,"m" if "(" in k else "f",k,frm)
        if r not in("app","sdk"): bad+=1; print("BAD",r,frm,c,k)
# anything in the whole app that still points at a removed member of the replaced classes
for f in glob.glob(M+"/**/*.smali",recursive=True):
    s=open(f).read()
    if "CallRecorder" in s:
        for c,k in set(re.findall(r"(Lcom/android/(?:incallui/call/CallRecorder|dialer/callrecord/impl/CallRecorderService)[\w$]*;)->(\S+)",s)):
            if not find(c,"m" if "(" in k else "f",k,"L"+os.path.relpath(f,M)[:-6]+";"): bad+=1; print("DANGLING",f,c,k)
print("references checked",n,"bad",bad)
