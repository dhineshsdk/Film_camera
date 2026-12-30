"""Summarize same-run lab JSON and callback CSV. Optional filtered logcat includes engine timing."""
import argparse
import csv
import json
import re
from collections import defaultdict
from statistics import median
from pathlib import Path


def summarize(folder, log):
    groups = defaultdict(list)
    files = sorted(folder.glob("shot*.json"), key=lambda p:int(p.stem[4:]))
    lines = log.read_text().split("RAW ZSL ring buffer:")[-1] if log else ""
    masters = re.findall(r"Master still \d+x\d+ in (\d+) ms", lines)
    jpeg = re.findall(r"LabJpeg: original=(true|false) input=(\d+) output=(\d+) encodeUs=(\d+) packUs=(\d+)",lines)
    if jpeg and len(jpeg)!=len(files):
        raise ValueError("Incomplete JPEG timings")
    finishes = re.findall(r"StudioStill: .*? ms=(\d+)", lines)
    if log and (len(masters) != len(files) or len(finishes) != len(files)):
        raise ValueError("Provide the complete matching process log, one master and finish per shot")
    for i, f in enumerate(files):
        s = json.loads(f.read_text())
        with f.with_suffix(".csv").open() as stream:
            rows = [{k:int(v) for k,v in row.items()} for row in csv.DictReader(stream)]
        last = rows[-1]
        assert s["callbacks"] == len(rows) and last["start"] <= s["submit"] <= last["end"]
        if s["export"]:
            assert s["rawStamp"] == last["stamp"]
        result = dict(shot=f.stem, case=s["case"], stack=s["stack"], export=s["export"],
                      temp=s["temp"]/10, callbacks=len(rows),
                      finishPath=s.get("finishPath","unknown"), controller=s.get("controller","unknown"), dropped=s.get("dropped",""),
                      exact=sum(r["frame"] >= 0 for r in rows),
                      stampLagMs=(last["stamp"]-s["sensor"])/1e6,
                      preFinalMs=(last["start"]-s["press"])/1e6,
                      finalToQueueMs=(s["submit"]-last["start"])/1e6,
                      queueMs=(s["start"]-s["submit"])/1e6,
                      workerMs=(s["done"]-s["start"])/1e6,
                      rollMs=(s["roll"]-s["press"])/1e6)
        if s["stack"] == 2:
            accepted = [r for j,r in enumerate(rows) if r["count"] > (rows[j-1]["count"] if j else 0)]
            if [r["count"] for r in accepted] != [1,2,3,4]:
                raise ValueError(f"Missing bracket stage in {f}")
        else:
            accepted = [last]
        if "eventualFrame" in last:
            resolved = [r for r in rows if r["eventualFrame"] >= 0]
            def differs(r):
                return (r["lastIso"],r["lastNs"]) != (r["eventualIso"],r["eventualNs"])
            result.update(resolved=len(resolved), changed=sum(map(differs,resolved)),
                          accepted=len(accepted), matchedAccepted=sum(r in resolved for r in accepted),
                          changedAccepted=sum(differs(r) for r in accepted if r in resolved))
            if s["stack"]==2 and len(resolved)==len(rows) and (s.get("controller")=="native" or ("controller" not in s and len(rows)>5)):
                for phase in (1,2,3):
                    frames=[r for r in rows if r["phase"]==phase]
                    # Phase change happens inside the previous accepted callback.
                    ref=frames[0]["end"]
                    def matches(r):
                        return (abs(r["eventualIso"]-r["targetIso"])<=max(2,r["targetIso"]//33)
                                and abs(r["eventualNs"]-r["targetNs"])<=.03*r["targetNs"]+20000)
                    first=next((r for r in frames if matches(r)),None)
                    if first is not None:
                        result[f"phase{phase}ResponseMs"]=(first["start"]-ref)/1e6
                        result[f"phase{phase}HoldMs"]=(accepted[phase]["start"]-first["start"])/1e6
        if log:
            if jpeg:
                original, before, after, encode, pack = jpeg[i]
                if s.get("originalJpeg") != (original=="true") or int(after)<int(before):
                    raise ValueError("JPEG control or size mismatch")
                result.update(bitmapEncodeMs=int(encode)/1000, jpegPackMs=int(pack)/1000,
                              jpegBytes=int(after), originalJpeg=original)
            result.update(masterMs=int(masters[i]), finishMs=int(finishes[i]),
                          saveRemainderMs=result["workerMs"]-int(finishes[i]))
            encoded=re.search(re.escape(s["jpeg"])+r".*?encode\+write (\d+) ms",lines)
            if encoded:
                result["encodeWriteMs"]=int(encoded[1])
        groups[s["case"]].append(result)
    with (folder/"profile.csv").open("w",newline="") as out:
        w = csv.DictWriter(out, fieldnames=list(dict.fromkeys(k for group in groups.values() for r in group for k in r)))
        w.writeheader()
        for label, results in groups.items():
            w.writerows(results)
            print(label, len(results), "medians", {k:round(median(r[k] for r in results),2)
                  for k in results[0] if (k.endswith("Ms") or k=="callbacks") and all(k in r for r in results)})
            print("counts", {k:sum(r[k] for r in results)
                  for k in results[0] if k in ("callbacks","exact","resolved","changed","accepted","matchedAccepted","changedAccepted")})


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("folder",type=Path)
    p.add_argument("--log",type=Path)
    args = p.parse_args()
    summarize(args.folder,args.log)
