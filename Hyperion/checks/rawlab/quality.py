"""Fixed-scene S24+ lab analysis. Requires NumPy and Pillow. Adjust ROIs for new scenes."""
import csv
import json
import sys
from pathlib import Path
import numpy as np
from PIL import Image, ImageOps, ImageDraw, ImageFont

# Rectangles in the oriented 4080 x 3060 image. Use two exposures of the same scene.
ROIS = {"cabinet": (480, 1560, 880, 1960), "wall": (1960, 830, 2170, 1150),
        "plaque": (3010, 60, 3190, 266), "letters": (3048, 134, 3150, 186), "cloth": (3180, 2700, 3510, 2940),
        "curtain": (2850, 810, 3040, 1210), "grille": (2600, 900, 2740, 1400)}


def read(path):
    info = json.loads(path.read_text())
    if not (info["export"] and info["cfa"] == 2 and info["pixel"] == 2 and info["rotation"] == 270
            and (info["rawW"],info["rawH"]) == (4080,3060) and info["staticBlack"] == 0):
        raise ValueError("Expected landscape GBRG S24+ main camera export")
    raw = np.ndarray((3060,4080),dtype="<u2",buffer=np.memmap(path.with_suffix(".raw"),mode="r",dtype="u1"),
                     strides=(info["stride"],2))
    images = {}
    for stage in ("native","finished"):
        rgba = np.memmap(path.with_suffix("."+stage),mode="r",dtype="u1",shape=(info["h"],info["w"],4))
        images[stage] = np.rot90(rgba[:,:,:3])
    with Image.open(path.with_suffix(".jpg")) as im:
        images["jpeg"] = np.array(ImageOps.exif_transpose(im).convert("RGB"))
    ref = images["finished"][::8,::8].astype(float)
    mae = np.abs(ref-images["jpeg"][::8,::8]).mean()
    if mae>6:
        raise ValueError("Check JPEG registration, color order or frame border")
    print(path, "sampled JPEG RGB MAE",round(mae,3))
    return info,raw,images


def analyze(folder):
    rows=[]
    grid=Image.new("RGB",(1000,1040),"#101519")
    draw=ImageDraw.Draw(grid)
    try: font=ImageFont.truetype("C:/Windows/Fonts/segoeui.ttf",18)
    except OSError: font=ImageFont.load_default()
    for col,text in enumerate(["RAW green *","Native master","Studio finish","Saved JPEG (SDR)"]):
        draw.text((10+col*250,6),text,font=font)
    for index,path in enumerate(sorted(folder.glob("shot*.json"))):
        s,raw,images=read(path)
        for roi,(x,y,x2,y2) in ROIS.items():
            mosaic=raw[y:y2,x:x2].astype("f")
            green=(mosaic[::2,::2]+mosaic[1::2,1::2])/2
            values={"rawGreen":green}
            chroma={}
            for name,data in images.items():
                patch=data[y:y2,x:x2].astype("f")
                values[name]=patch@np.array([.2126,.7152,.0722],dtype="f")
                chroma[name]=np.diff(patch[:,:,0]-patch[:,:,2],axis=1).std()/np.sqrt(2)
            for stage,a in values.items():
                israw=stage=="rawGreen"
                rows.append([s["case"],roi,stage,a.mean(),a.std(),np.diff(a,axis=1).std()/np.sqrt(2),
                             chroma.get(stage,""),100*(a<=1).mean(),100*(a>=(s["white"]-3 if israw else 250)).mean(),
                             np.percentile(a,95)-np.percentile(a,5),
                             np.ptp(np.percentile(green if israw else images[stage][y:y2,x:x2,1],[5,95]))])
        for r,(label,x,y) in enumerate([("Plaque",2980,40),("Cabinet",570,1720),("Fabric",3190,2700)]):
            top=38+(3*index+r)*163
            draw.text((10,top),s["case"].upper()+"   /   "+label,font=font)
            region=raw[y:y+132,x:x+240].astype("f")
            g=(region[::2,::2]+region[1::2,1::2])/2
            tile=Image.fromarray((np.clip(g/s["white"],0,1)**.45*255).astype("u1"))
            grid.paste(tile.resize((240,132)),(8,top+26))
            for col,data in enumerate(images.values(),1):
                grid.paste(Image.fromarray(data[y:y+132,x:x+240]),(8+250*col,top+26))
    draw.text((10,1016),"* One sensor frame, green channel, gamma for display. HDR uses additional frames.",font=font)
    grid.save(folder/"stages.png")
    with (folder/"quality.csv").open("w",newline="") as f:
        w=csv.writer(f)
        w.writerow(["mode","region","stage","mean","std","hf","redBlueHF","floorPct","nearWhitePct","p95minus5","greenSpan"])
        w.writerows(rows)


if __name__=="__main__":
    for arg in sys.argv[1:]:
        analyze(Path(arg))
