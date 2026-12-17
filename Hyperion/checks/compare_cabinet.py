"""Compare this fixed cabinet test scene locally. Crops are specific to this framing."""
import argparse
from pathlib import Path
import numpy as np
from PIL import Image, ImageOps

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--neutral", action="store_true", help="Compare integrated Neutral with Samsung Photo")
parser.add_argument("--balanced", action="store_true", help="Compare both Neutral modes against the previous build and Samsung")
parser.add_argument("--fusion", action="store_true", help="Compare single-frame and burst capture with Samsung")
parser.add_argument("--align", action="store_true", help="Compare the two Fusion builds with Samsung")
parser.add_argument("--unified", action="store_true", help="Compare both auto photo paths before and after tuning")
parser.add_argument("--hdr", action="store_true", help="Compare bracketed and normal exposures")
args = parser.parse_args()
root = Path(__file__).resolve().parents[1] / "local" / ("neutral821" if args.neutral else "neutral")
names = {"samsung": "Samsung Photo"}
if args.hdr:
    root = root.parent / "hdr826"
    names.update({"old":"Fusion · 8.2.5","fusion":"Fusion · 8.2.6","hdr":"HDR · 8.2.6"})
elif args.unified:
    root = root.parent / "unified"
    names.update({"old":"Fusion · 8.2.4","new":"Fusion · 8.2.5","porold":"Portra 400 · 8.2.4","pornew":"Portra 400 · 8.2.5"})
elif args.align:
    root = root.parent / "align"
    names.update({"previous": "Fusion · 8.2.3", "aligned": "Fusion · 8.2.4"})
elif args.fusion:
    root = root.parent / "fusion"
    names.update({"balanced": "Studio · Balanced", "fusion": "Studio · Fusion"})
elif args.balanced:
    root = root.parent / "day17"
    names.update({"balanced": "Studio 8.2.2 · Balanced", "standard": "Studio 8.2.2 · Standard", "before": "Studio 8.2.1 · Neutral"})
elif args.neutral:
    names["live"] = "Studio 8.2.1 · Neutral"
else:
    names.update({"frame": "Camera2 JPEG", "studio": "Studio · Portra 400"})
wood = np.s_[940:1260, 150:620]
wall = np.s_[410:1130, 1980:2170]
if args.align:
    wall = np.s_[410:1130, 1960:2140]
cards = []
rows = []
for tag, title in names.items():
    values = []
    fluctuations = []
    previous = None
    lumas = []
    for i in range(1, 4):
        path = root / f"{tag}{i}.jpg"
        with Image.open(path) as im:
            exif = im.getexif().get_ifd(34665)
            crop = ImageOps.fit(ImageOps.exif_transpose(im), (4000, 2252))
        if i == 2:
            crop.resize((1200, 676), Image.Resampling.LANCZOS).save(root / f"{tag}.png")
            cards.append(f'<article><h2>{title}</h2><a href="{path.name}"><img src="{tag}.png" alt="{title}"></a></article>')
            if args.fusion or args.align or args.unified or args.hdr:
                boxes = [("Curtain", (2480,690,2780,950)), ("Wood", (190,1000,490,1170))]
                if args.hdr:
                    boxes.insert(0, ("Highlights", (3350,100,3650,350)))
                for label, box in boxes:
                    crop.crop(box).save(root / f"{tag}{label}.png")
                    cards[-1] = cards[-1].replace("</article>", f'<p>{label} · 300 px crop</p><img src="{tag}{label}.png" alt="{label}"></article>')
        rgb = np.asarray(crop, dtype=np.float32)
        y = rgb @ np.array([.2126, .7152, .0722], dtype=np.float32)
        values.append([y[wood].mean(), y[wall].mean(), (y >= 250).mean()*100])
        if args.fusion or args.align or args.unified or args.hdr:
            values[-1].append(np.diff(y[500:1350,2380:3000],axis=1).std())
        if args.hdr:
            lumas.append(y[1000:1170,190:490].copy())
        c = rgb[wood][:,:,0] - rgb[wood][:,:,2]
        if previous is not None:
            fluctuations.append(np.std(c-previous)/np.sqrt(2))
        previous = c
        print(tag, i, exif.get(34855), exif.get(33434))
    means = [*np.mean(values, axis=0), np.mean(fluctuations)]
    if args.hdr:
        means.append(np.std(np.diff(lumas,axis=0))/np.sqrt(2))
    print(title, np.round(means, 2))
    rows.append(f"<tr><td>{title}</td>"+"".join(f"<td>{x:.2f}</td>" for x in means)+"</tr>")

html = """<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Magix photography baseline</title><style>
body{background:#171819;color:#f3f1e9;font:16px/1.6 system-ui;max-width:1280px;margin:5vw auto;padding:0 3vw}
h1{font:normal clamp(32px,4vw,56px) Georgia}h2{font-size:17px;color:#e7be76}
main{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(330px,100%),1fr));gap:18px}
img{width:100%}section{overflow:auto}table{width:100%;border-collapse:collapse}td,th{border-bottom:1px solid #444;padding:10px;text-align:right}td:first-child,th:first-child{text-align:left}
p{max-width:80ch;color:#c9c9c6}</style>
<h1>Indoor light at 1×</h1>
<p>Open a photo for the full-resolution original. The middle frame of each series is shown in a common center crop. Standard uses camera JPEG processing. Balanced adjusts a single YUV frame before JPEG encoding.</p>
<main>"""+"".join(cards)+"""</main>
<section><table><tr><th>Three-shot mean</th><th>Wood</th><th>Blue wall</th><th>Near white (%)</th><th>Color fluctuation</th></tr>"""+"".join(rows)+"""</table></section>
<p>Wood and wall are average SDR luma from 0 to 255. Near white counts luma at least 250. Color fluctuation is the standard deviation of the change in red minus blue on the wood, divided by √2 and averaged over consecutive pairs. Grain, small shifts and processing can all change this estimate.</p>
<p>Each photo is center cropped to 4000 × 2252. These fixed regions are valid for this cabinet scene only. The readings do not measure HDR display output or establish behavior in other lighting.</p>"""
if args.fusion or args.align or args.unified or args.hdr:
    html = html.replace("<th>Color fluctuation", "<th>Edge contrast</th><th>Color fluctuation")
    html = html.replace("Standard uses camera JPEG processing.", "Fusion blends three frames in stable areas.")
    html += "<p>Edge contrast measures the standard deviation of horizontal luma differences on the curtain. Noise and sharpening can also raise this value. Small camera shifts change which threads appear in a crop.</p>"
if args.align:
    html = html.replace("Balanced adjusts a single YUV frame before JPEG encoding.", "8.2.4 estimates horizontal and vertical shifts before merging.")
    html += "<h2>Handheld at 1×</h2><p>These series were taken separately with different framing. They are excluded from the fixed-scene measurements above. Select any frame to inspect the original.</p><main>"
    for tag, label in [("nativehand", "Samsung Photo"), ("hand", "Fusion · 8.2.4")]:
        with Image.open(root / f"{tag}2.jpg") as im:
            ImageOps.fit(ImageOps.exif_transpose(im), (1200,676)).save(root / f"{tag}.png")
        links = " · ".join(f'<a style="color:#e7be76" href="{tag}{i}.jpg">Frame {i}</a>' for i in range(1,4))
        html += f'<article><h2>{label}</h2><img src="{tag}.png" alt="{label}">{links}</article>'
    html += "</main>"
if args.unified:
    html = html.replace("Balanced adjusts a single YUV frame before JPEG encoding.", "Portra uses a separate film rendering curve. The wood and wall readings describe this scene only. Grain contributes to color variation.")
if args.hdr:
    html = html.replace("<th>Color fluctuation</th>","<th>Color fluctuation</th><th>Luma fluctuation</th>")
    html = html.replace("Balanced adjusts a single YUV frame before JPEG encoding.", "HDR adds a shorter exposure to recover bright detail in the SDR JPEG. A lower near-white count alone cannot prove recovered detail.")
    html += "<p>Luma fluctuation measures frame differences on the wood crop divided by √2. Movement and texture also contribute. The highlight crop comes from a bright section of the right curtain.</p>"
(root / "comparison.html").write_text(html, encoding="utf8")
