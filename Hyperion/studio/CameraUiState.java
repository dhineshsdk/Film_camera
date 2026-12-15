package studio;

import java.util.Objects;

/**
 * Single activity-scoped UI state model separating requested actions from confirmed
 * camera/renderer state, with strict multi-frame RAW-stream readiness gating and
 * zero per-tick allocations.
 */
public final class CameraUiState {
  public static final int MIN_FRESH_FRAMES = 3;

  public static final int DIRTY_TELEMETRY = 1 << 0;
  public static final int DIRTY_STOCK = 1 << 1;
  public static final int DIRTY_LENS = 1 << 2;
  public static final int DIRTY_CAPTURE = 1 << 3;
  public static final int DIRTY_TOP_BAR = 1 << 4;
  public static final int DIRTY_STATUS = 1 << 5;
  public static final int DIRTY_THERMAL = 1 << 6;
  public static final int DIRTY_MODE = 1 << 7;
  public static final int DIRTY_GRADE = 1 << 8;
  public static final int DIRTY_ALL = 0xFFFF;

  // Requested vs confirmed lens tracking
  public int requestedLensSlot = 1; // 0=.6, 1=1x, 2=2, 3=3x, 4=5, 5=front
  public long lensSwitchStartedMs = 0L;
  public long lastObservedRawNs = 0L;
  public int freshFramesSinceSwitch = 0;
  public boolean switchingLens = false;
  public boolean rawStalled = false;
  private boolean initialLensSynced = false;

  // Confirmed engine/camera state
  public String confirmedCameraId = "0";
  public float confirmedZoom = 1.0f;
  public float equivalentFocalMm = 23.0f;
  public boolean sessionActive = false;

  // Confirmed film & grade state
  public int activeLookIndex = 24;
  public String activeLookName = "Portra 400";
  public int activeStockIndex = 1;
  public int pickedLookIndex = 24;
  public float evStops = 0f;
  public int grainPct = 100;
  public int halationPct = 100;
  public int filmFormat = 0;
  public boolean originalCompareActive = false;

  // Confirmed exposure & sensor telemetry
  public long shutterNs = 0L;
  public long manualShutterNs = 0L;
  public int sensorIso = 0;
  public int effectiveEi = 0;
  public int pushStops = 0;
  public boolean aeAfLocked = false;
  public float underexposureEv = 0f;

  // Capture & file state
  public boolean saveDng = false;
  public boolean captureInFlight = false;
  public int queuedRapidShots = 0;
  public int inFlightSaves = 0;
  public int rollFrame = 1;
  public boolean recording = false;

  // Top controls & framing
  public int flashMode = 0;
  public boolean modelingFill = false;
  public int timerMode = 0;
  public int cinemaGate = 0;
  public int framingMode = 0;
  public int atelierFrameMode = 0;
  public int cameraMode = 0;

  // Thermal & status
  public int thermalStage = 0;
  public float thermalTempC = 0f;
  public boolean thermalEco = false;
  public float gpuMs = 0f;
  public String statusText = "";
  public String warningText = "";
  public String activeBadges = "";

  // Optics active summary
  public int opticsLensIndex = 0;
  public boolean opticsEnabled = true;

  public static int flipTarget(String cameraId) {
    return "1".equals(cameraId) ? 1 : 5;
  }

  public void requestLensSwitch(int slot, long nowMs) {
    this.requestedLensSlot = slot;
    this.lensSwitchStartedMs = nowMs;
    this.freshFramesSinceSwitch = 0;
    this.switchingLens = true;
    this.rawStalled = false;
    this.initialLensSynced = true;
  }

  public void resetReadinessOnResume(long nowMs) {
    this.lensSwitchStartedMs = nowMs;
    this.freshFramesSinceSwitch = 0;
    this.rawStalled = false;
  }

  public boolean isRequestedLensConfirmed() {
    return sessionActive && activeConfirmedLensSlot() == requestedLensSlot;
  }

  public boolean isCaptureReady() {
    return sessionActive
        && !rawStalled
        && !switchingLens
        && isRequestedLensConfirmed()
        && freshFramesSinceSwitch >= MIN_FRESH_FRAMES;
  }

  public String getReadinessStatusLabel() {
    if (rawStalled) return "Sensor stalled";
    if (!sessionActive) return "Starting camera…";
    if (!isRequestedLensConfirmed() || switchingLens) return "Switching lens…";
    if (freshFramesSinceSwitch < MIN_FRESH_FRAMES) return "Stabilizing sensor…";
    return "";
  }

  public int activeConfirmedLensSlot() {
    if ("2".equals(confirmedCameraId)) return 0;
    if ("0".equals(confirmedCameraId)) return confirmedZoom >= 1.65f ? 2 : 1;
    if ("6".equals(confirmedCameraId)) return confirmedZoom >= 1.35f ? 4 : 3;
    if ("1".equals(confirmedCameraId)) return 5;
    return 1;
  }

  /**
   * Pure state-machine step for session, confirmed camera/zoom, and multi-frame RAW readiness.
   * Directly callable in offline JVM unit tests without Android dependencies.
   */
  public int stepReadiness(
      boolean sess, String camId, float zoom, long rawNs, long nowMs, long nowNs) {
    int dirty = 0;
    boolean prevReady = isCaptureReady();

    String safeCam = camId != null ? camId : "0";
    if (!Objects.equals(safeCam, confirmedCameraId)
        || Math.abs(zoom - confirmedZoom) > 0.02f
        || sess != sessionActive) {
      confirmedCameraId = safeCam;
      confirmedZoom = zoom;
      sessionActive = sess;
      dirty |= DIRTY_LENS | DIRTY_TELEMETRY | DIRTY_CAPTURE;
    }

    if (!sessionActive) {
      if (freshFramesSinceSwitch != 0) {
        freshFramesSinceSwitch = 0;
        dirty |= DIRTY_CAPTURE | DIRTY_STATUS;
      }
      if (rawNs <= nowNs && rawNs > lastObservedRawNs) {
        lastObservedRawNs = rawNs;
      }
      return dirty;
    }

    // Bind initial startup lens cleanly before user requests any switch.
    if (!initialLensSynced && !switchingLens) {
      requestedLensSlot = activeConfirmedLensSlot();
      initialLensSynced = true;
      if (lensSwitchStartedMs == 0L) {
        lensSwitchStartedMs = nowMs;
      }
    }

    boolean lensConfirmed = activeConfirmedLensSlot() == requestedLensSlot;
    if (!lensConfirmed || rawNs <= 0 || rawNs > nowNs || nowNs - rawNs >= 700_000_000L) {
      freshFramesSinceSwitch = 0;
    }
    boolean isFreshFrame = rawNs > lastObservedRawNs && rawNs > 0 && rawNs <= nowNs
        && (nowNs - rawNs) < 700_000_000L;

    if (isFreshFrame) {
      lastObservedRawNs = rawNs;
      if (lensConfirmed) {
        freshFramesSinceSwitch++;
        if (rawStalled) {
          rawStalled = false;
          dirty |= DIRTY_STATUS | DIRTY_CAPTURE;
        }
        if (switchingLens && freshFramesSinceSwitch >= MIN_FRESH_FRAMES) {
          switchingLens = false;
          dirty |= DIRTY_LENS | DIRTY_STATUS | DIRTY_CAPTURE;
        }
      }
      // If !lensConfirmed, consume timestamp without counting stale previous-lens frames.
    } else {
      if (rawNs <= nowNs && rawNs > lastObservedRawNs) {
        lastObservedRawNs = rawNs;
      }
      long stalledThreshold = switchingLens ? 3500L : 4500L;
      boolean noRecentFrame = rawNs == 0L || (nowNs - rawNs) > 2_500_000_000L;
      if (lensSwitchStartedMs > 0L
          && (nowMs - lensSwitchStartedMs) > stalledThreshold
          && noRecentFrame
          && !rawStalled) {
        rawStalled = true;
        dirty |= DIRTY_STATUS | DIRTY_CAPTURE;
      }
    }

    if (prevReady != isCaptureReady()) {
      dirty |= DIRTY_CAPTURE | DIRTY_STATUS;
    }
    return dirty;
  }

  public int updateFromEngine(HyperionAdapter adapter, long nowMs, long nowNs) {
    int dirty = 0;

    // 1. Session, confirmed camera/zoom, and strict multi-frame RAW readiness
    String camId = adapter.getCurrentCameraId();
    float zoom = adapter.getUserSensorZoom();
    float eqMm = adapter.getEquivalentFocalMm();
    boolean sess = adapter.isSessionActive();
    long rawNs = adapter.getLastRawArrivalNs();

    dirty |= stepReadiness(sess, camId, zoom, rawNs, nowMs, nowNs);
    if (isCaptureReady()) adapter.checkExposure(nowMs);

    if (Math.abs(eqMm - equivalentFocalMm) > 0.4f) {
      equivalentFocalMm = eqMm;
      dirty |= DIRTY_TELEMETRY;
    }

    // 2. Look & Grade
    int lookIdx = adapter.getNativeActiveLookIndex();
    if (lookIdx < 0) lookIdx = adapter.getActiveLookIndex();
    String lookName = adapter.getActiveLookLabel();
    int stockIdx = adapter.getIntField("activeStockIndex", 1);
    int pickedIdx = adapter.getIntField("pickedLookIndex", -1);
    float ev = adapter.getUserEvStops();
    int gPct = Math.round(adapter.getFloatField("userGrainMult", 1f) * 100f);
    int hPct = Math.round(adapter.getFloatField("userHalationMult", 1f) * 100f);
    if (!originalCompareActive
        && (lookIdx != activeLookIndex
            || !Objects.equals(lookName, activeLookName)
            || stockIdx != activeStockIndex
            || pickedIdx != pickedLookIndex)) {
      activeLookIndex = lookIdx;
      activeLookName = lookName;
      activeStockIndex = stockIdx;
      pickedLookIndex = pickedIdx;
      dirty |= DIRTY_STOCK | DIRTY_TELEMETRY;
    }
    if (Math.abs(ev - evStops) > 0.02f || gPct != grainPct || hPct != halationPct) {
      evStops = ev;
      grainPct = gPct;
      halationPct = hPct;
      dirty |= DIRTY_GRADE;
    }

    // 3. Exposure & sensor telemetry
    long sNs = adapter.getCurrentShutterNs();
    long mNs = adapter.getManualShutterNs();
    int iso = adapter.getCurrentIso();
    int ei = adapter.getEffectiveEi();
    int push = adapter.getPushStops();
    boolean lock = adapter.isAeAfLocked();
    float under = adapter.getFloatField("lastUnderEv", 0f);
    if (sNs != shutterNs
        || mNs != manualShutterNs
        || iso != sensorIso
        || ei != effectiveEi
        || push != pushStops
        || Math.abs(under - underexposureEv) > 0.05f) {
      shutterNs = sNs;
      manualShutterNs = mNs;
      sensorIso = iso;
      effectiveEi = ei;
      pushStops = push;
      underexposureEv = under;
      dirty |= DIRTY_TELEMETRY | DIRTY_STATUS;
    }
    if (lock != aeAfLocked) {
      aeAfLocked = lock;
      dirty |= DIRTY_STATUS;
    }

    // 4. Capture & Recording
    boolean dng = adapter.isSaveDng();
    boolean inflight = adapter.isCaptureInFlight();
    int q = adapter.getIntField("queuedRapidShots", 0);
    int dngQ = adapter.getInFlightSaveCount();
    int roll = adapter.getIntField("rollFrameCounter", 1);
    boolean rec = adapter.isRecording();
    if (dng != saveDng
        || inflight != captureInFlight
        || q != queuedRapidShots
        || dngQ != inFlightSaves
        || roll != rollFrame
        || rec != recording) {
      saveDng = dng;
      captureInFlight = inflight;
      queuedRapidShots = q;
      inFlightSaves = dngQ;
      rollFrame = roll;
      recording = rec;
      dirty |= DIRTY_CAPTURE | DIRTY_TELEMETRY;
    }

    // 5. Top bar & Mode
    int fl = adapter.getFlashMode();
    boolean fill = adapter.isModelingFill();
    int tm = adapter.getIntField("timerMode", 0);
    int gate = adapter.getIntField("cinemaGate", 0);
    int frameMode = adapter.getIntField("framingMode", 0);
    int border = adapter.getIntField("atelierFrameMode", 0);
    int mode = adapter.getIntField("cameraMode", 0);
    if (fl != flashMode || fill != modelingFill || tm != timerMode) {
      flashMode = fl;
      modelingFill = fill;
      timerMode = tm;
      dirty |= DIRTY_TOP_BAR;
    }
    if (gate != cinemaGate || frameMode != framingMode || border != atelierFrameMode) {
      cinemaGate = gate;
      framingMode = frameMode;
      atelierFrameMode = border;
      dirty |= DIRTY_STATUS | DIRTY_GRADE;
    }
    if (mode != cameraMode) {
      cameraMode = mode;
      dirty |= DIRTY_MODE;
    }

    // 6. Thermal & Status messages
    int tStage = adapter.getThermalStage();
    float tC = adapter.getThermalTempC();
    boolean tEco = adapter.isThermalEco();
    float gpu = adapter.getGpuMs();
    if (tStage != thermalStage
        || Math.abs(tC - thermalTempC) > 0.4f
        || tEco != thermalEco
        || Math.abs(gpu - gpuMs) > 0.2f) {
      thermalStage = tStage;
      thermalTempC = tC;
      thermalEco = tEco;
      gpuMs = gpu;
      dirty |= DIRTY_THERMAL;
    }

    String st = adapter.getLegacyStatusText();
    String warn = adapter.getLegacyWarningText();
    String badges = adapter.getLegacyActiveBadges();
    if (!Objects.equals(st, statusText)
        || !Objects.equals(warn, warningText)
        || !Objects.equals(badges, activeBadges)) {
      statusText = st;
      warningText = warn;
      activeBadges = badges;
      dirty |= DIRTY_STATUS;
    }

    int optLens = adapter.getOpticsLensIndex();
    boolean optOn = adapter.isOpticsEnabled();
    if (optLens != opticsLensIndex || optOn != opticsEnabled) {
      opticsLensIndex = optLens;
      opticsEnabled = optOn;
      dirty |= DIRTY_STATUS;
    }

    return dirty;
  }
}
