from pathlib import Path
import json,re,zipfile,sys
import numpy as np
from calibration import MONO,SLIDE,PUSHED_MONO,PAPER_GAMMA,MASTER,SPECTRAL
base=Path('local/run')
test=zipfile.ZipFile(sys.argv[1] if len(sys.argv)>1 else 'Studio.apk')
old=zipfile.ZipFile('local/Hyperion-7.0.apk')
assert test.read('classes2.dex')==old.read('classes.dex')
assert all(test.read(i)==old.read(i) for i in old.namelist() if i.startswith('lib/'))
assert len(test.read('assets/studio-film.bin'))==243*(768+36)
def readlut(z):
 return np.frombuffer(z.read(MASTER),'<f4',offset=16).reshape(243,256,4)
a,b=readlut(old),readlut(test)
assert np.isfinite(b).all() and (a[:,:,3]==b[:,:,3]).all()
assert set(np.where(np.any(a!=b,axis=(1,2)))[0])==set(PAPER_GAMMA)|set(SLIDE)|set(PUSHED_MONO)
assert len(test.read(SPECTRAL))==len(old.read(SPECTRAL))+len(MONO)*6468
s=(base/'chart-final.log').read_text()
assert s.count('changed=true reset=true')==12
samples={int(i):np.frombuffer(bytes.fromhex(rgb),np.uint8).reshape(32,3).astype(float) for i,rgb in re.findall(r'PATCH (-?\d+) ([\da-f]{192})',s)}
assert len(samples)==244
assert all(not np.array_equal(samples[-1],samples[i]) for i in range(243))
assert all((np.diff(x[:16].mean(1))>=0).all() for x in samples.values())
assert all((np.ptp(samples[i],axis=1)==0).all()for i in MONO)
print('Distinct patch sets excluding reference',len({x.tobytes()for i,x in samples.items() if i>=0}))
photos=[json.loads(p.read_text())for p in sorted(base.glob('*.json'))]
assert len(photos)==len(set(d['hash'] for d in photos))
assert all((d['w'],d['h'])==(4080,3060) for d in photos)
last={d['id']:d for d in photos}
assert len(last)==243 and all(last[i]['chroma']<.01 for i in MONO)
print('Verified',len(photos),'JPEGs',sum(d['size']for d in photos),'bytes')
