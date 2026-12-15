"""Compare stored evidence or read a fresh OpticsRun instrumentation log. Local only."""
from pathlib import Path
from collections import defaultdict
from zipfile import ZipFile
import csv, json, math, re, statistics, sys

root = Path(__file__).resolve().parents[1]

def require(ok, message):
    if not ok:
        raise ValueError(message)

def chart(file):
    data = file.read_text(encoding="utf-8-sig")
    rows = re.findall(r"PATCH (-?\d+) ([a-f0-9]{192})\b", data)
    patches = {int(k): bytes.fromhex(v) for k, v in rows}
    require(len(rows)==244 and set(patches)==set(range(-1,243)), "missing or duplicate chart ID")
    controls = re.findall(r"CONTROL (\w+) changed=true reset=true", data)
    require(len(controls)==12 and len(set(controls))==12 and 'COMPLETE' in data, "incomplete controls")
    return patches, set(controls)

def stats(times):
    return statistics.median(times), sorted(times)[math.ceil(.95*len(times))-1]

def summary(times):
    require(len(times)>=60,"need at least 60 shots for non-overlapping windows")
    m1,p1 = stats(times[:30])
    m2,p2 = stats(times[-30:])
    return f"median {m1:g} → {m2:g} ms, p95 {p1} → {p2} ms ({p2/p1-1:+.1%})"

def compare():
    old, controls = chart(root/'local/run/chart-final.log')
    new, checks = chart(root/'local/ui-v8-evidence/chart-regression.log')
    require(controls==checks, "different control sets")
    diff=[i for i in old if old[i]!=new[i]]
    print("Changed chart IDs", diff)
    names=list(csv.DictReader((root/'local/Film-audit.csv').open(encoding='utf-8-sig')))
    groups=defaultdict(list)
    for i in range(243):
        groups[new[i]].append(names[i]["name"])
    with ZipFile(root/'Studio.apk') as apk:
        data=apk.read('assets/studio-film.bin')
    require(len(data)==804*243,"bad profile length")
    profiles=defaultdict(list)
    for i in range(243):
        profiles[data[i*804:(i+1)*804]].append(names[i]["name"])
    for pair in profiles.values():
        if len(pair)>1: print("Identical editor profiles:", " / ".join(pair))
    require(sorted(groups.values())==sorted(profiles.values()),"chart and APK groups disagree")
    print(len(groups),"distinct chart outputs, 12 control checks")
    log=(root/'local/run/sweep.log').read_text()
    shots=[(int(t),int(b)) for t,b in re.findall(r"SHOT \d+ \S+ (\d+) (\d+)",log)]
    print(len(shots),"mixed stocks, post-click to counter:",summary([t for t,_ in shots]))
    for start in range(0,len(shots),30):
        chunk=shots[start:start+30]
        m,p=stats([t for t,_ in chunk])
        print(f"{start+1:3}-{start+len(chunk):3}  {m:6.1f} ms  {p:4} ms  {chunk[0][1]/10:.1f} to {chunk[-1][1]/10:.1f} C battery")
    require(not diff,"chart changed")

def analyze(log):
    require("OPTICS_STOP" not in log and log.count("OPTICS_COMPLETE")==1,"aborted or incomplete run")
    rows=[json.loads(line.split("OPTICS ",1)[1]) for line in log.splitlines() if "OPTICS {" in line]
    require(rows and [r["seq"] for r in rows]==list(range(1,len(rows)+1)),"missing or duplicate shot")
    require(len({r["jpeg"] for r in rows})==len(rows),"duplicate file")
    require(len({(r["stock"],r["camera"],r["zoom"],r["width"],r["height"]) for r in rows})==1,
            "stock, camera, crop or dimensions changed")
    cases=[r['case'] for r in rows]
    clean=cases==['clean']*len(rows)
    require(clean or cases==[f'lens-{i}' for i in range(10)] or
            cases==['neutral','stack','lens-toggle-only','neutral-repeat'], "incomplete sequence")
    require(all(min(r['bytes'],r['width'],r['height'],r['rollMs'])>0 for r in rows),"invalid capture")
    for r in rows:
        print(r['seq'], r['case'],r['rollMs'],'ms',r['before'],r['after'])
    if clean and len(rows)>=60:
        print('Tap to observed roll update:',summary([r['rollMs'] for r in rows]))
        print('Actual tap intervals, median and p95 in ms:',stats([r['intervalMs'] for r in rows[1:]]))

if __name__=="__main__":
    if len(sys.argv)==1: compare()
    else: analyze(Path(sys.argv[1]).read_text(encoding='utf-8-sig'))
