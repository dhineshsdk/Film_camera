"""Build private lab copies of three classes and keep the production sources untouched."""
import sys
from pathlib import Path

out = Path(sys.argv[1])
out.mkdir(parents=True, exist_ok=True)


def inject(name, marker, extra):
    source = (Path("engine") / (name+".java")).read_text(encoding="utf-8")
    if source.count(marker) != 1:
        raise ValueError("Unexpected engine revision " + name)
    (out / (name+".java")).write_text(source.replace(marker, marker+extra), encoding="utf-8")


inject("ShadowFinish", "int level=strength(iso,ns);", """
        if(!FinishLab.control)FinishLab.saving(System.nanoTime());""")
inject_marker = "int[] lut=PORTRA_TAG.equals(tag)?PORTRA[level]:LIFT[level];"
path = out / "ShadowFinish.java"
source = path.read_text(encoding="utf-8")
if source.count(inject_marker) != 1:
    raise ValueError("Unexpected film curve")
path.write_text(source.replace(inject_marker, inject_marker+"""
        if(FinishLab.apply(pixels,w,h,lut,level,studio.capture.PhotoPolicy.noise(iso,level),history))return level;"""), encoding="utf-8")

inject("PreviewBudget", "stride = !apex && idleAllowed && idleMs >= delay ? 2 : 1;", """
        // Only trim live processing. Leave sensor cadence and capture merge untouched.
        if(!studio.FinishLab.control && idleAllowed && !apex){
            boolean saving=studio.FinishLab.busy(System.nanoTime());
            if(saving || stage>=1 || stride>1){
                burst=Math.min(burst,stage>0 || stride>1 ? 1 : 2);
                scopeMs=Math.max(scopeMs,stage>0 ? 500 : 350);
                depthNs=Math.max(depthNs,stage>0 ? 260000000L : 140000000L);
            }
        }""")

# Compile-only signature of the package-private method in the pinned secondary DEX.
(out / "DngSaver.java").write_text("""package com.s24film.camera;
class DngSaver {
    static native byte[] injectExifInMemory(byte[] input, android.hardware.camera2.CaptureResult r, String stamp, int ei);
}
""", encoding="utf-8")

pacer = out / "DepthPacer.java"
text = Path("engine/DepthPacer.java").read_text(encoding="utf-8")
marker = "long target=idle && !movie && !stacking ?"
if text.count(marker)!=1:
    raise ValueError("Unexpected pacing revision")
pacer.write_text(text.replace(marker, """
                boolean requested=idle && !studio.FinishLab.control &&
                    ((java.util.concurrent.atomic.AtomicBoolean)get(type,"captureRequested").get(c)).get();
                long target=IdleRaw.slow(idle,movie,stacking,requested) ?""")
    .replace("if(idle && (get(type,", "if(!requested && idle && (get(type,")
    .replace("Math.max(baseline,idleFloor(stage,sustained))",
             "IdleRaw.interval(Math.max(baseline,idleFloor(stage,sustained)),stage,sustained,studio.FinishLab.control)"), encoding="utf-8")
