"""Compare offline pre-encoding RGBA finishes, using the original fixed-scene ROIs."""
from pathlib import Path
import sys
import numpy as np
from quality import ROIS
from PIL import Image, ImageDraw

root = Path(sys.argv[1])
files = sorted(root.glob("*.native.0"))
if not files:
    raise ValueError("No replay data")
grid = Image.new("RGB", (720, 4*176+32), "#121519")
draw = ImageDraw.Draw(grid)
draw.text((12, 8), "Original finish", fill="white")
draw.text((372, 8), "Candidate finish", fill="white")
for f in files:
    pair = [np.rot90(np.memmap(f.with_suffix(ext), dtype='u1', mode='r',
             shape=(4080, 3060, 4))) for ext in (".0", ".1")]
    assert np.array_equal(pair[0][:,:,3], pair[1][:,:,3])
    print(f.name)
    for j, name in enumerate(("cabinet","cloth","wall","letters")):
        x,y,r,b = ROIS[name]
        metrics = []
        for i, img in enumerate(pair):
            rgb = img[y:b,x:r,:3].astype("f")
            a = rgb @ np.array([.2126,.7152,.0722],dtype="f")
            metrics.append([a.mean(), np.std(np.diff(a,axis=1))/2**.5,
                            np.mean(abs(np.diff(a,axis=1))>12),
                            np.std(np.diff(rgb[:,:,0]-rgb[:,:,1],axis=1))/2**.5])
            if f==files[1 if len(files)>1 else 0]:
                grid.paste(Image.fromarray(img[y:y+152,x:x+348,:3]),(6+360*i,32+j*176))
        print(name,np.round(metrics,3).tolist())
grid.save(root/"finish-crops.png")
