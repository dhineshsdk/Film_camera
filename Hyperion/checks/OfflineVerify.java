import studio.CameraUiState;
import studio.GlassAspectCropper;
import studio.GlassAspectCropper.CropRect;

public final class OfflineVerify {
  private static int passed = 0;

  private static void check(boolean cond, String label) {
    if (!cond) {
      throw new AssertionError("FAILED: " + label);
    }
    passed++;
    System.out.println("PASS: " + label);
  }

  public static void main(String[] args) {
    testCaptureReadiness();
    testFlip();
    testAspectCropper();
    System.out.println("\nALL " + passed + " OFFLINE ASSERTIONS PASSED.");
  }

  private static void testFlip() {
    CameraUiState s = new CameraUiState();
    long ms = 11000;
    for (String from : new String[]{"0", "1"}) {
      boolean rear = "1".equals(from);
      String to = rear ? "0" : "1";
      int slot = CameraUiState.flipTarget(from);
      check(slot == (rear ? 1 : 5), "Flip from " + from + " targets " + to);
      s.requestLensSwitch(slot, ms);
      for (int i=0; i<4; i++) {
        ms += 40;
        long now = ms*1000000L;
        s.stepReadiness(true, i==0 ? from : to, 1f, now-1000, ms, now);
        check(s.isCaptureReady() == (i == 3), "Flip to " + to + " frame " + i);
      }
    }
    long old = ms*1000000L;
    ms += 800;
    s.stepReadiness(true,"0",1f,old,ms,ms*1000000L);
    check(!s.isCaptureReady(),"Stale frame blocks shutter before stall warning");
    for(int i=1;i<=3;i++){
      ms += 50;
      s.stepReadiness(true,"0",1f,ms*1000000L-1,ms,ms*1000000L);
      check(s.isCaptureReady()==(i==3),"Recovery frame "+i);
    }
  }

  private static void testCaptureReadiness() {
    CameraUiState s = new CameraUiState();
    long tMs = 10_000L;
    long tNs = 10_000_000_000L;

    // 1. Inactive session cannot capture
    s.stepReadiness(false, "0", 1.0f, tNs - 10_000_000L, tMs, tNs);
    check(!s.isCaptureReady(), "Inactive session blocks capture");
    check("Starting camera…".equals(s.getReadinessStatusLabel()), "Inactive status label");

    // 2. Active session requires MIN_FRESH_FRAMES (3) before ready
    s.stepReadiness(true, "0", 1.0f, tNs - 5_000_000L, tMs + 50, tNs + 50_000_000L);
    check(!s.isCaptureReady(), "Startup frame 1 still not ready");
    s.stepReadiness(true, "0", 1.0f, tNs + 40_000_000L, tMs + 100, tNs + 100_000_000L);
    check(!s.isCaptureReady(), "Startup frame 2 still not ready");
    s.stepReadiness(true, "0", 1.0f, tNs + 90_000_000L, tMs + 150, tNs + 150_000_000L);
    check(s.isCaptureReady(), "Startup frame 3 unlocks capture");
    check("".equals(s.getReadinessStatusLabel()), "Ready status label empty");

    // 3. Lens switch to 3x (slot 3 -> camId "6"): stale frames from camId "0" MUST NOT count
    s.requestLensSwitch(3, tMs + 200);
    check(!s.isCaptureReady(), "Immediate lock after lens switch request");
    for (int i = 1; i <= 5; i++) {
      long fNs = tNs + 200_000_000L + i * 30_000_000L;
      s.stepReadiness(true, "0", 1.0f, fNs, tMs + 200 + i * 35L, fNs + 10_000_000L);
    }
    check(s.freshFramesSinceSwitch == 0, "Stale old-lens frames do not increment counter");
    check(!s.isCaptureReady(), "Unconfirmed camId keeps capture blocked after 5 stale frames");

    // 4. Confirmed camId "6" + 1, 2, 3 fresh frames
    long baseNs = tNs + 500_000_000L;
    s.stepReadiness(true, "6", 1.0f, baseNs + 10_000_000L, tMs + 520, baseNs + 20_000_000L);
    check(s.isRequestedLensConfirmed(), "3x lens camId confirmed");
    check(s.freshFramesSinceSwitch == 1 && !s.isCaptureReady(), "Confirmed 3x frame 1 still blocked");
    s.stepReadiness(true, "6", 1.0f, baseNs + 50_000_000L, tMs + 560, baseNs + 60_000_000L);
    check(s.freshFramesSinceSwitch == 2 && !s.isCaptureReady(), "Confirmed 3x frame 2 still blocked");
    s.stepReadiness(true, "6", 1.0f, baseNs + 90_000_000L, tMs + 600, baseNs + 100_000_000L);
    check(s.freshFramesSinceSwitch == 3 && s.isCaptureReady(), "Confirmed 3x frame 3 enables capture");

    // 5. Zoom crop lens switch (slot 2 -> camId "0", zoom >= 1.65f)
    s.requestLensSwitch(2, tMs + 700);
    s.stepReadiness(true, "0", 1.0f, baseNs + 150_000_000L, tMs + 720, baseNs + 160_000_000L);
    check(!s.isCaptureReady() && s.freshFramesSinceSwitch == 0, "1x zoom does not satisfy 2x slot");
    for (int i = 1; i <= 3; i++) {
      long fNs = baseNs + 200_000_000L + i * 30_000_000L;
      s.stepReadiness(true, "0", 2.0f, fNs, tMs + 750 + i * 35L, fNs + 10_000_000L);
    }
    check(s.isCaptureReady(), "2x zoom confirmation + 3 fresh frames unlocks capture");

    // 6. Resume gate resets readiness
    s.resetReadinessOnResume(tMs + 1000);
    check(!s.isCaptureReady(), "Resume resets readiness gate");

    // 7. Stall timeout blocks capture and reports Sensor stalled
    long stallNowMs = tMs + 5501;
    long stallNowNs = baseNs + 5_000_000_000L;
    s.stepReadiness(true, "0", 2.0f, baseNs + 290_000_000L, stallNowMs, stallNowNs);
    check(s.rawStalled && !s.isCaptureReady(), "RAW stall locks capture");
    check("Sensor stalled".equals(s.getReadinessStatusLabel()), "Stall reason string accurate");
  }

  private static void testAspectCropper() {
    // 1. Path eligibility: strictly JPEG only, never DNG
    check(GlassAspectCropper.isEligibleJpegPath("/sdcard/DCIM/Magix/IMG_01.jpg"), "JPG eligible");
    check(GlassAspectCropper.isEligibleJpegPath("IMG_01.JPEG"), "JPEG uppercase eligible");
    check(!GlassAspectCropper.isEligibleJpegPath("/sdcard/DCIM/Magix/IMG_01.dng"), "RAW DNG excluded");
    check(!GlassAspectCropper.isEligibleJpegPath("/sdcard/DCIM/Magix/VID_01.mp4"), "MP4 excluded");

    // 2. Native gates return null
    check(GlassAspectCropper.computeCenteredCropRect(4000, 3000, 1, 0) == null, "3:4 returns null");
    check(GlassAspectCropper.computeCenteredCropRect(4000, 3000, 1, 4) == null, "9:16 returns null");
    check(GlassAspectCropper.computeCenteredCropRect(4000, 3000, 1, 5) == null, "2.39:1 returns null");

    // 3. 1:1 centered square on 4000x3000
    CropRect r1 = GlassAspectCropper.computeCenteredCropRect(4000, 3000, 1, 1);
    check(r1 != null && r1.width == 3000 && r1.height == 3000 && r1.left == 500 && r1.top == 0,
        "1:1 on 4000x3000 centered 3000x3000");

    // 4. 4:5 portrait when EXIF orientation=6 (4000x3000 buffer displayed as 3000x4000 portrait)
    // Display wants 4:5 (w/h = 0.8), so pixel buffer wants 5:4 (w/h = 1.25): 3000 * 1.25 = 3750x3000? Wait:
    // Pixel buffer is 4000x3000 rotated 90 -> dispW=3000, dispH=4000 (portrait, dispRatio = 0.75).
    // Target dispRatio = 0.8 (4:5), mapped to pixelRatio = 1.25 -> pixelW = 3750, pixelH = 3000!
    CropRect r45p = GlassAspectCropper.computeCenteredCropRect(4000, 3000, 6, 2);
    check(r45p != null && r45p.height == 3000 && r45p.width == 3750 && r45p.left == 125 && r45p.top == 0,
        "4:5 on portrait-rotated 4000x3000 (EXIF 6) produces 3750x3000 (= 4:5 after 90deg)");

    // 5. 2:3 landscape when orientation=1 on 4000x3000 landscape (dispRatio = 3:2 = 1.5 -> 4000x2666)
    CropRect r23l = GlassAspectCropper.computeCenteredCropRect(4000, 3000, 1, 3);
    check(r23l != null && r23l.width == 4000 && Math.abs((double) r23l.width / r23l.height - 1.5) < 0.002,
        "2:3 on landscape 4000x3000 produces 4000x2666 (3:2)");

    // 6. All crop dimensions are even & centered within bounds
    for (int ratio = 1; ratio <= 3; ratio++) {
      for (int ori : new int[] {1, 6, 8}) {
        CropRect r = GlassAspectCropper.computeCenteredCropRect(3000, 4000, ori, ratio);
        check(
            r != null && (r.width % 2 == 0) && (r.height % 2 == 0)
                && r.left >= 0 && r.top >= 0 && r.left + r.width <= 3000 && r.top + r.height <= 4000,
            "Bounds & even dimensions for ratio " + ratio + " ori " + ori);
      }
    }
  }
}
