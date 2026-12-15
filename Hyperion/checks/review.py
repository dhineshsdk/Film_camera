import json,glob,zipfile,numpy as np
def data():return {d["id"]:d for d in [json.load(open(f))for f in sorted(glob.glob('local/run/*.json'))]}
def catalog():return [s.split('\t')for s in zipfile.ZipFile('Studio.apk').read('assets/looks_index.tsv').decode().splitlines()]
if __name__=="__main__":
 c=catalog(); ds=data()
 for i,d in ds.items():
    if d['mean']<65 or d['mean']>106 or d['low']>8 or d['high']>12 or (c[i][1]=='3' and d['chroma']>1) or (c[i][1]!='3' and d['chroma']<3):
        print(i,c[i][2],c[i][-1],d['iso'],round(d['seconds']*1000,1),np.round([d['mean'],d['low'],d['high'],d['chroma'],*d['p']],1))
 print(len(ds),'photos')
