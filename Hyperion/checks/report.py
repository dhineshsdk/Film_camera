from pathlib import Path
import csv, json, re, sys
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from calibration import MONO,SLIDE,PUSHED_MONO
import numpy as np
from review import catalog
base=Path("local/run")
groups=["Color negative","Motion picture","Slide","Black & white","Print & paper","Digital cinema","Fujifilm simulations","Creative"]
cat=catalog()
records={}
for p in sorted(base.glob("*.json")):
    d=json.loads(p.read_text())
    records.setdefault(d['id'],[]).append(d)
assert set(records)==set(range(243))
assert len({v[0]['hash'] for v in records.values()})==243
ref=np.array(records[24][0]['tile']).mean(2).flatten()
def corr(d):
    return round(float(np.corrcoef(ref,np.array(d['tile']).mean(2).flatten())[0,1]),4)
def patches(p):
    if not p.exists():return {}
    return {int(i):np.frombuffer(bytes.fromhex(s),np.uint8).reshape(32,3).astype(float) for i,s in re.findall(r'PATCH (-?\d+) ([\da-f]{192})',p.read_text())}
chart=patches(base/'chart-final.log')
assert len(chart)==244
before=patches(base/'chart-before.log')
assert len(before)==244
table=[]
for i,(idx,g,tag,name,iso) in enumerate(cat):
    assert i==int(idx)
    prev=records[i][0]; d=records[i][-1]
    assert d['file'].endswith('_'+tag+'.jpg') and sorted([d['w'],d['h']])==[3060,4080]
    notes=[]
    if i==65:notes.append("Reversal mapping")
    if 89<=i<=96:notes.append("Print curve")
    if i in SLIDE:notes.append("Slide curve")
    if i in PUSHED_MONO:notes.append("Push curve")
    if i in MONO:notes.append("Mono correction")
    twin=next((k for k,v in chart.items() if k!=i and np.array_equal(chart[i],v)),None)
    if twin is not None:notes.append("Editor matches #"+str(twin))
    if d['low']>=8:notes.append("Deep shadows")
    if d['high']>=12:notes.append("Bright window")
    if corr(d)<.85:notes.append("Check polarity or scene")
    if int(g)==3 and d['chroma']>1:notes.append("Toned mono")
    if i not in MONO and int(g)!=3 and d['chroma']<.5:notes.append("Mono rendition")
    if len(records[i])>1 and not notes:notes.append("Control")
    row=dict(index=i,name=name,family=groups[int(g)],rated_iso=int(iso),camera_iso=d['iso'],exposure_ms=round(d['seconds']*1000,2),black_pct=round(d['low'],2),white_pct=round(d['high'],2),mean_y=round(d['mean'],1),chroma=round(d['chroma'],2),correlation=corr(d),observations=" / ".join(notes),photos=len(records[i]),before_black=round(prev['low'],2),before_white=round(prev['high'],2),before_correlation=corr(prev),jpeg=d['file'],bytes=d['size'],sha256=d['hash'])
    if i in chart:
        y=chart[i][:16]@[.2126,.7152,.0722]
        row.update(editor_same_as_ungraded=bool(np.array_equal(chart[i],chart[-1])),before_editor_same=bool(np.array_equal(before[i],before[-1])),before_editor_reversed_steps=int(np.sum(np.diff(before[i][:16].mean(1))<-2)),before_chroma=round(prev['chroma'],2),before_jpeg=prev['file'],editor_gray_steps=' '.join(str(round(x)) for x in y),editor_reversed_steps=int(np.sum(np.diff(y)<-2)))
    table.append(row)
with open('Film-audit.csv','w',encoding='utf-8-sig',newline='') as f:
    w=csv.DictWriter(f,fieldnames=table[0].keys());w.writeheader();w.writerows(table)
html=Path('checks/report.html').read_text(encoding='utf8')
Path('Film-audit.html').write_text(html.replace('__DATA__',json.dumps(table,ensure_ascii=False)),encoding='utf8')
print(len(table),sum(x['photos'] for x in table),len(chart))
for x in table:
    if x['photos']>1:print(x['index'],x['before_black'],x['black_pct'],x['before_white'],x['white_pct'],x['before_correlation'],x['correlation'])

