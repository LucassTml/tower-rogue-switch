import sys,subprocess,bisect,collections
syms=[]
for l in subprocess.run(['nm','-n','work/host/TwiceCursed'],capture_output=True,text=True).stdout.splitlines():
    q=l.split()
    if len(q)==3 and q[1] in 'tTwW': syms.append((int(q[0],16),q[2]))
at=[a for a,_ in syms]; c=collections.Counter(); n=0
for l in open(sys.argv[1]):
    v=int(l,16); n+=1
    c[syms[bisect.bisect(at,v)-1][1] if v<at[-1]+100000 else 'library']+=1
for k,v in c.most_common(int(sys.argv[2])): print(f"{100*v/n:5.1f}%  {k[:150]}")
print(n)
