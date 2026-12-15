import os,subprocess,sys,io,json,re,zipfile,hashlib,time
from pathlib import Path
sys.path.insert(0,'local/analysis')
from PIL import Image
import numpy as np
base=Path('local/run')
adb=str(Path(os.environ['TEMP'])/'film-tools/platform-tools/adb.exe')
def command(*args):return subprocess.check_output([adb,*args],timeout=22)
def rows():
    txt=command('shell','''content query --uri content://media/external/images/media --projection _id:_display_name:_size:is_pending --where "owner_package_name='com.s24film.studio' AND _id>=1000043054"''').decode()
    return re.findall(r'_id=(\d+), _display_name=(IMG_\d{8}_\d{6}_\d{3}_([\w-]+).jpg), _size=(\d+), is_pending=0',txt)
def examine(row,idx):
    mid,name,tag,size=row
    raw=command('exec-out','cat','/sdcard/DCIM/Magix/'+name)
    assert len(raw)==int(size)
    im=Image.open(io.BytesIO(raw));im.load()
    ex=im.getexif().get_ifd(34665)
    x=np.asarray(im);h,w=x.shape[:2]
    sample=x[::6,::6].astype('f')
    y=sample@np.array([.2126,.7152,.0722],dtype='f')
    sat=np.ptp(sample,axis=2)
    tile=sample[:(len(y)//12)*12,:(y.shape[1]//12)*12].reshape(12,len(y)//12,12,y.shape[1]//12,3).mean((1,3))
    g=x[::6,::3,1].astype('f')
    hp=np.abs(g[:,:-2]-2*g[:,1:-1]+g[:,2:])
    return dict(id=idx,media=int(mid),file=name,size=len(raw),hash=hashlib.sha256(raw).hexdigest(),w=w,h=h,iso=ex.get(34855,0),seconds=float(ex.get(33434,0)),mean=float(y.mean()),rgb=sample.mean((0,1)).tolist(),low=float((y<=3).mean()*100),high=float((y>=252).mean()*100),clip=float((sample.max(2)>=254).mean()*100),chroma=float(sat.mean()),p=np.percentile(y,[1,10,50,90,99]).tolist(),detail=float(np.median(hp)),tile=tile.round(2).tolist())
if __name__=='__main__':
    tags={p[2]:int(p[0]) for p in [s.split('\t') for s in zipfile.ZipFile('Studio.apk').read('assets/looks_index.tsv').decode().splitlines()]}
    for cycle in range(150):
        for r in rows():
            if r[2] not in tags: print('unknown',r,flush=True);continue
            f=base/(r[0]+'.json')
            if f.exists():continue
            try:
                d=examine(r,tags[r[2]])
                f.write_text(json.dumps(d))
                print(d['id'],d['mean'],d['chroma'],flush=True)
            except Exception as e: print('error',r,e,flush=True)
        if len(list(base.glob('*.json')))>=243 or (base/'stop').exists():break
        time.sleep(4)
