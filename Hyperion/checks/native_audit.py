"""Check Studio's packaged Film engine against the audited binary and JNI contract."""
import argparse
import csv
import hashlib
import re
import subprocess
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LIB = "lib/arm64-v8a/libs24film_vulkan.so"
PREFIX = b"Java_com_s24film_camera_VulkanRenderer_"
EXPECTED = "e920e84c59c1a1b7e47064e9c4f316bb7b6aab3c4bbaf02650ecf7f35e82e94b"


def check(ok, message):
    if not ok:
        raise ValueError(message)


def table(name):
    with (ROOT / "docs/native" / name).open(newline="", encoding="utf-8") as f:
        return list(csv.DictReader(f))


def descriptors(dex, tool):
    with tempfile.TemporaryDirectory() as folder:
        path = Path(folder) / "base.dex"
        path.write_bytes(dex)
        dump = subprocess.check_output([tool, str(path)]).decode(errors="replace")
    marker = "Class descriptor  : 'Lcom/s24film/camera/VulkanRenderer;'"
    check(dump.count(marker) == 1, "Expected one recovered VulkanRenderer")
    cls = dump.split(marker)[1].split("Class #")[0]
    return sorted(re.findall(
        r"name\s+: '(\w+)'\s+type\s+: '([^']+)'\s+access\s+: .+ NATIVE\)", cls))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, default=ROOT / "Studio.apk")
    parser.add_argument("--dexdump", default=ROOT.parent / ".build_cache/android-14/dexdump.exe")
    args = parser.parse_args()
    with zipfile.ZipFile(args.apk) as app, zipfile.ZipFile(ROOT / "local/Hyperion-7.0.apk") as base:
        lib = app.read(LIB)
        dex = app.read("classes2.dex")
        check(lib == base.read(LIB), "Vulkan library changed from the recovered base")
        check(dex == base.read("classes.dex"), "Recovered DEX changed")
    check(hashlib.sha256(lib).hexdigest() == EXPECTED, "Re-audit the new native library")
    contract = [(row["method"], row["dex_descriptor"]) for row in table("renderer.csv")]
    check(descriptors(dex, args.dexdump) == sorted(contract), "JNI descriptor drift")
    check(all(PREFIX + name.encode() + b"\0" in lib for name, _ in contract),
          "Missing JNI name in the pinned binary")
    end = 0
    modules = table("shaders.csv")
    for row in modules:
        offset, size = int(row["offset"]), int(row["bytes"])
        check(offset >= end and size % 4 == 0, "Invalid shader extent")
        end = offset + size
        data = lib[offset:end]
        check(data.startswith(bytes.fromhex("03022307")), "Missing SPIR-V header")
        check(hashlib.sha256(data).hexdigest() == row["sha256"], "Shader fingerprint changed")
    check(len(contract) == 80 and len(modules) == 15, "Incomplete audit tables")
    print(f"Film engine verified, {len(contract)} native descriptors and {len(modules)} shader fingerprints")


if __name__ == "__main__":
    main()
