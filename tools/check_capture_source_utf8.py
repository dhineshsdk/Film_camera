"""Check UTF-8 and baseline-derived encoding regressions in capture sources.

Run from the repository root: python tools/check_capture_source_utf8.py
Only rejects UTF-8->cp1252 corruptions of known HEAD Unicode runs, not new prose.
"""
from pathlib import Path
import re
import subprocess

FILES = [
    'phase1-skeleton/src/main/java/com/s24film/camera/MainActivity.java',
    'phase1-skeleton/src/main/res/layout/activity_main.xml',
    'phase1-skeleton/src/main/java/com/s24film/camera/CameraEngine.java',
    'phase1-skeleton/src/main/java/com/s24film/camera/DngSaver.java',
    'phase1-skeleton/src/main/java/com/s24film/camera/DebugControl.java',
]

for name in FILES:
    baseline_bytes = subprocess.check_output(['git', 'show', 'HEAD:' + name])
    baseline = baseline_bytes.decode('utf-8-sig')
    raw = Path(name).read_bytes()
    current = raw.decode('utf-8-sig')
    if baseline_bytes.count(b'\r\n') == baseline_bytes.count(b'\n') > 0:
        assert raw.count(b'\r\n') == raw.count(b'\n'), name + ': original CRLF convention changed'
    for original in set(re.findall(r'[^\x00-\x7f]+', baseline)):
        variant = original
        for level in range(1, 9):
            try:
                variant = variant.encode('utf-8').decode('cp1252')
            except UnicodeError:
                break
            if variant not in baseline:
                assert variant not in current, name + ': baseline Unicode corrupted at encoding level ' + str(level)
print('Capture sources: UTF-8, baseline Unicode and original CRLF checks passed (5 files)')
