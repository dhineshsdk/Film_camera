"""Compare matched fixed S24+ sequences. Use unchanged framing with quality.py ROIs."""
from pathlib import Path
from statistics import median
import csv
import json
import sys
import numpy as np
from PIL import Image,ImageOps,ImageDraw,ImageFont
from quality import ROIS


def sample(folder):
    with (folder/"profile.csv").open() as f:
        rows=[r for r in csv.DictReader(f) if r["case"]=="hdr"]
    assert len(rows)>=3
    for row in rows:
        assert row["export"]=="False" and row["accepted"]==row["matchedAccepted"]=="4"
        assert row["changedAccepted"]=="0"
        shot=folder/row["shot"]
        meta=json.loads(shot.with_suffix(".json").read_text())
        assert meta["gainmap"] and meta["stock"]=="Portra400"
        with Image.open(shot.with_suffix(".jpg")) as im:
            image=ImageOps.exif_transpose(im).convert("RGB")
            assert image.size==(4080,3060)
        for name in ("cabinet","wall","cloth","letters","plaque"):
            rgb=np.asarray(image.crop(ROIS[name]),dtype=np.float32)
            a=rgb@np.array([.2126,.7152,.0722],dtype="f")
            row[name+" mean"]=a.mean()
            row[name+" span"]=np.ptp(np.percentile(a,[5,95]))
            row[name+" HF"]=np.std(np.diff(a,axis=1))/2**.5
        row["exposure"]=meta["ns"]*meta["iso"]
    return rows


def main(a,b,out):
    sets=[sample(a),sample(b)]
    assert len(sets[0])==len(sets[1])
    out.mkdir(exist_ok=True)
    with (out/"medians.csv").open("w",newline="") as f:
        w=csv.writer(f);w.writerow(["metric",a.name,b.name])
        for key in ("rollMs","preFinalMs","masterMs","finishMs","workerMs","encodeWriteMs",
                    "callbacks","stampLagMs","exposure","cabinet mean","cabinet HF","wall mean",
                    "cloth span","cloth HF","letters span","plaque mean"):
            values=[round(median(float(r[key]) for r in s),3) for s in sets]
            print(key,*values);w.writerow([key,*values])
    grid=Image.new("RGB",(980,868),"#101519")
    draw=ImageDraw.Draw(grid)
    font=ImageFont.truetype("C:/Windows/Fonts/segoeui.ttf",18)
    for col,(folder,rows) in enumerate(zip((a,b),sets)):
        row=sorted(rows,key=lambda r:float(r["rollMs"]))[len(rows)//2]
        path=folder/(row["shot"]+".jpg")
        with Image.open(path) as im:
            photo=ImageOps.exif_transpose(im).convert("RGB")
        x=10+490*col
        draw.text((x,8),("8.3.0 control","Queued HDR")[col]+"   /   "+row["shot"],font=font)
        grid.paste(photo.resize((468,351),Image.Resampling.LANCZOS),(x,40))
        for i,(label,left,top) in enumerate([("Bright lettering",2860,62),("Dark cabinet",480,1590),("Fabric",3120,2710)]):
            y=399+i*156
            draw.text((x,y),label,font=font)
            grid.paste(photo.crop((left,top,left+468,top+122)),(x,y+27))
    grid.save(out/"crops.png")


if __name__=="__main__":
    main(*map(Path,sys.argv[1:]))
