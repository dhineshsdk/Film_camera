"""Local S24+ cabinet benchmark. Requires three matched captures per path."""
import json
from pathlib import Path

import numpy as np
from PIL import Image, ImageOps

root = Path(__file__).resolve().parents[1] / "local"


def records(folder, label):
    lines = (root / folder / "session.log").read_text(encoding="utf-8-sig").splitlines()
    if not any(line in ("COMPLETE", "OPTICS_COMPLETE") for line in lines):
        raise ValueError("incomplete capture: " + folder)
    rows = [json.loads(line[len(label)+1:]) for line in lines if line.startswith(label+" ")]
    if len(rows) != 3:
        raise ValueError("need three " + label + " records in " + folder)
    return rows


def validate():
    ref = records("matched", "NEUTRAL")
    if len({(r["iso"],r["ns"]) for r in ref})!=1:
        raise ValueError("Camera2 exposure varied across shots")
    for folder in ("trace", "corrected"):
        shots = records(folder, "OPTICS")
        for i, (s, m, r) in enumerate(zip(shots, records(folder, "MASTER"), ref), 1):
            if not (i == s["seq"] == m["seq"] == r["frame"] and s["camera"] == r["camera"]
                    and s["stock"] == 24 and s["zoom"] == 1 and s["before"]["filmDigitalGain"] == 1
                    and m["iso"] == r["iso"] and abs(m["ns"]-r["ns"]) <= 0.01*r["ns"]
                    and m["rotation"] == 270):
                raise ValueError(f"unmatched geometry or exposure at {folder} {i}")
    return ref[0]


def crop(path):
    with Image.open(path) as source:
        image = ImageOps.exif_transpose(source).convert("RGB")
    if path.suffix == ".ppm":
        image = image.transpose(Image.Transpose.ROTATE_90)
    if path.suffix == ".png":
        if image.size != (1080, 2340):
            raise ValueError("recalibrate preview crop")
        image = image.crop((0, 500, 1080, 1940)).transpose(Image.Transpose.ROTATE_90)
    return ImageOps.fit(image, (800, 450))


def measure(folder, pattern):
    patches = []
    for i in range(1, 4):
        im = crop(root / folder / pattern.format(i))
        y = np.asarray(im, dtype=float) @ [0.2126, 0.7152, 0.0722]
        # Keep the original two JPEG benchmark patches. The finder reticle
        # crosses the larger wall patch. Only compare finder readings using
        # the smaller patches above the horizontal grid and left of the vertical.
        patches.append([y[188:252, 30:124].mean(), y[82:226, 396:434].mean(),
                        y[82:140, 396:434].mean(), y[80:140, 476:520].mean()])
        if i == 2:
            im.save(root / "corrected" / (folder + "-" + pattern.format(i) + ".png"))
    return np.mean(patches, axis=0)


paths = [
    ("Samsung Photo · auto", "neutral", "samsung{}.jpg"),
    ("Camera2 · matched", "matched", "frame{}.jpg"),
    ("Previous native master", "trace", "master{}.ppm"),
    ("Previous Portra JPEG", "trace", "studio{}.jpg"),
    ("Current native master", "corrected", "master{}.ppm"),
    ("Current finder", "corrected", "preview{}.png"),
    ("Current Portra JPEG", "corrected", "studio{}.jpg"),
]
if __name__ == "__main__":
    ref = validate()
    print("Exposure reference", ref["iso"], ref["ns"])
    table = []
    options = []
    for title, folder, pattern in paths:
        means = measure(folder, pattern)
        print(title, np.round(means, 2))
        cells = ["<td>—</td>" if j == 1 and pattern.startswith("preview") else
                 f"<td>{v:.1f}</td>" for j,v in enumerate(means)]
        table.append("<tr><td>"+title+"</td>"+"".join(cells)+"</tr>")
        options.append(f'<option value="{folder}-{pattern.format(2)}.png">{title}</option>')
    page = """<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Portra exposure study</title><style>
body{background:#171819;color:#eeeae3;font:16px/1.55 system-ui;max-width:990px;margin:4vw auto;padding:0 3vw}
h1{font:normal clamp(32px,5vw,55px) Georgia}p{max-width:78ch;color:#d0c9c0}
select{max-width:100%;font:inherit;background:#292828;color:#ffd797;padding:8px;border-radius:6px}
main{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(380px,100%),1fr));gap:14px}
img{display:block;width:100%;margin:10px 0}table{width:100%;border-collapse:collapse}td,th{border-bottom:1px solid #444;text-align:right;padding:8px 2px}td:first-child,th:first-child{text-align:left}
</style><h1>Where the brightness changes</h1><p>Compare stages from the same indoor scene at 1×. Select a different image on either side. The native master is sampled before the JPEG finish.</p><main>"""
    for index in (3, 6):
        menu = "".join(options).replace(options[index], options[index].replace("<option ", "<option selected "))
        page += f'<div><select aria-label="Image {index}" onchange="this.nextElementSibling.src=this.value">{menu}</select><img alt="Capture stage" src="{options[index].split(chr(34))[1]}"></div>'
    page += "</main><table><tr><th>SDR luma</th><th>Wood</th><th>Wall</th><th>Upper wall</th><th>Curtain</th></tr>"+"".join(table)+"</table>"
    page += "<p>The focus ring crosses the larger wall area. Use the upper wall, curtain and wood to check the finder against the JPEG.</p>"
    page += f"""<p>Three-shot averages on a 0–255 scale. Studio and Camera2 used ISO {ref['iso']} and {ref['ns']/1e6:.3f} ms. Samsung chose its own settings. Each panel shows the second exposure. Finder readings include display overlays. The sampled master is lower resolution. Measurements apply only to these fixed patches and framing.</p>"""
    (root / "corrected" / "comparison.html").write_text(page, encoding="utf8")
