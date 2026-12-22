import subprocess,re,sys,os,glob
root='../../switch-toolchain/'
cl=glob.glob(root+'work/game-classes/**/*.class',recursive=True)
from concurrent.futures import ThreadPoolExecutor
def j(c): return subprocess.run(['javap','-v','-p',*c],capture_output=True,text=True).stdout
ch=[cl[i::12] for i in range(12)]
out=''.join(ThreadPoolExecutor(12).map(j,ch))
refs=set(re.findall(r'(?:Interface)?Methodref\s+\S+\s+//\s+(java[\w/$]+)\.("?[\w<>]+"?):(\S+)',out))
print('classes',len(cl),'distinct java.* methods used',len(refs))
src=root+'clearwing-vm/runtime/src/'
types=sorted({r[0] for r in refs})
missT=[t for t in types if not os.path.exists(src+t.split('$')[0]+'.java') and not t.startswith(('java/awt','javax'))]
print('missing types',len(missT),missT)
miss=[]
for t,m,d in sorted(refs):
    p=src+t.split('$')[0]+'.java'
    if os.path.exists(p) and '<init>' not in m and not re.search(r'\b'+re.escape(m)+r'\s*\(',open(p,errors='ignore').read()): miss.append(t.split('/')[-1]+'.'+m)
print('methods not declared directly in the existing type (some inherited)',len(set(miss)),sorted(set(miss)))
print('indy bootstraps',{k:out.count(k) for k in ['ObjectMethods.bootstrap','SwitchBootstraps.typeSwitch','LambdaMetafactory.metafactory','StringConcatFactory']})
awt=sorted({(t.split('/')[-1]) for t,m,d in refs if t.startswith(('java/awt','javax'))}); print('awt/javax types',len(awt),awt)
print('\n--- exact members')
want=set(missT)
for t,m,d in sorted(refs):
    if t in want or t.startswith(('java/awt','javax')) or (t.split('/')[-1]+'.'+m) in miss or t in('java/util/Formatter','java/net/HttpURLConnection','java/security/MessageDigest','java/nio/file/Path'): print(t.split('/')[-1]+'.'+m+d.replace('java/lang/','').replace('java/util/','').replace('java/awt/',''))
