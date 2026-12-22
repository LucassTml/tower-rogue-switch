import json,urllib.request,hashlib,os,sys
R='devkitpro/devkita64';TAG='20260219';out=sys.argv[1]
tok=json.load(urllib.request.urlopen(f'https://auth.docker.io/token?service=registry.docker.io&scope=repository:{R}:pull'))['token']
A='application/vnd.oci.image.index.v1+json,application/vnd.docker.distribution.manifest.list.v2+json,application/vnd.oci.image.manifest.v1+json,application/vnd.docker.distribution.manifest.v2+json'
class NR(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,*a):
        r=super().redirect_request(*a); r.headers.pop('Authorization',None); return r
op=urllib.request.build_opener(NR)
def get(p): return op.open(urllib.request.Request(f'https://registry-1.docker.io/v2/{R}/{p}',headers={'Authorization':'Bearer '+tok,'Accept':A}))
m=json.load(get('manifests/'+TAG))
if 'manifests' in m:
    d=[x for x in m['manifests'] if x['platform']['architecture']=='amd64'][0]['digest']; m=json.load(get('manifests/'+d))
names=[]
for i,l in enumerate(m['layers']):
    f=f'{out}/{i:02}.tar'; h=hashlib.sha256()
    with get('blobs/'+l['digest']) as r, open(f,'wb') as w:
        while b:=r.read(1<<20): h.update(b); w.write(b)
    assert 'sha256:'+h.hexdigest()==l['digest'],'digest mismatch'
    print(f,l['size']//2**20,'MiB ok',l['mediaType'],flush=True)
