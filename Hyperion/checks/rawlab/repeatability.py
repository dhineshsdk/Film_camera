"""Fixed scene only. Split local luma differences into correlated and varying power."""
import csv
from itertools import combinations
from pathlib import Path
import sys
import numpy as np
from PIL import Image, ImageOps
from quality import ROIS


def align(ref, img, radius=12):
    # Integer registration avoids resampling away high frequencies.
    h, w = ref.shape
    a = ref[radius:-radius, radius:-radius]
    def patch(x, y):
        return img[radius+y:h-radius+y, radius+x:w-radius+x]
    def cost(xy):
        b = patch(*xy)
        return (a[::3, ::3] - b[::3, ::3]).var()
    offsets = range(-radius, radius+1)
    x, y = min(((x, y) for x in offsets for y in offsets), key=cost)
    if max(abs(x), abs(y)) == radius:
        raise ValueError("Registration at search boundary, verify framing")
    return a, patch(x, y), (x, y)


def analyze(folder):
    with (folder/"profile.csv").open() as f:
        rows = [r for r in csv.DictReader(f) if r["case"] == "hdr"]
    if len(rows) < 3:
        raise ValueError("Need at least three HDR images")
    cloth, dark = [], []
    for r in rows:
        with Image.open(folder/(r["shot"]+".jpg")) as im:
            photo = ImageOps.exif_transpose(im).convert("RGB")
            if photo.size != (4080, 3060):
                raise ValueError("Check ROIs")
            for roi, dest in [("cloth", cloth), ("cabinet", dark)]:
                dest.append(np.asarray(photo.crop(ROIS[roi]), dtype="f") @
                            np.array([.2126, .7152, .0722], dtype="f"))
    values = []
    for i, j in combinations(range(len(rows)), 2):
        a, b, offset = align(cloth[i], cloth[j])
        x, y = (np.diff(p, axis=1)/np.sqrt(2.) for p in (a, b))
        varying = (x-y).var()/2
        shared = (x.var()+y.var())/2 - varying
        # Use the flat region without registration as a separate stability check.
        values.append([max(map(abs, offset)), np.sqrt(max(0., shared)), np.sqrt(varying),
                       (dark[i]-dark[j]).std()/np.sqrt(2.)])
    print(folder.name, len(values), "pairs, max offset", int(np.max(values, axis=0)[0]),
          "median cloth shared, cloth varying, dark varying",
          np.round(np.median(values, axis=0)[1:], 3))


if __name__ == "__main__":
    for arg in sys.argv[1:]:
        analyze(Path(arg))
