from editor_profiles import responses
from calibration import SPECTRAL, MASTER, mono_profiles, papers, slides
import copy, hashlib, zipfile, pathlib
apk = pathlib.Path('local/Hyperion-7.0.apk')
if hashlib.sha256(apk.read_bytes()).hexdigest() != '801b80a74f98ded8ac080c40571ae8295d1379d9a2502a6cb05b0ec7d44c1c16':
    raise ValueError('Requires the verified Hyperion 7.0 phone build')
with zipfile.ZipFile(apk) as old, zipfile.ZipFile('build/manifest.apk') as manifest, zipfile.ZipFile('build/base.apk','w') as out:
    master = old.read(MASTER)
    corrected = {SPECTRAL: mono_profiles(old.read(SPECTRAL), master, old.read("assets/looks_index.tsv")),
                 MASTER: slides(papers(master))}
    for item in old.infolist():
        if item.filename.startswith('META-INF/'):
            continue
        data = (manifest if item.filename == 'AndroidManifest.xml' else old).read(item.filename)
        if item.filename=="classes.dex":
            out.writestr("classes2.dex",data)
        else:
            out.writestr(copy.copy(item), corrected.get(item.filename, data))
    out.write('build/classes.dex','classes.dex')
    out.writestr('assets/studio-film.bin',responses(corrected[MASTER],old.read('assets/look_swatches.bin'),old.read('assets/looks_index.tsv'),old.read(SPECTRAL)))

