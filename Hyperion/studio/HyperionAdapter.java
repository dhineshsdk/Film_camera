package studio;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.View;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * Compatibility adapter isolating all Hyperion APK resource lookups, reflective
 * state queries, and single-owner action forwarding behind one per-activity instance.
 */
public final class HyperionAdapter {
  private static final String TAG = "HyperionAdapter";
  private static final String TARGET_PKG = "com.s24film.camera";

  public final Activity activity;
  private final Map<String, View> views = new HashMap<>(64);
  private final Map<String, Field> activityFields = new HashMap<>(32);
  private final Map<String, Method> activityMethods = new HashMap<>(16);

  private Class<?> vulkanClass;
  private Method nativeGetActiveLookIndex;
  private Method nativeSetMasterLook;
  private Method nativeSetFilmLook;
  private Method nativeSetDarkroomSliders;

  private Class<?> dngSaverClass;
  private Method dngIsSaveDng;

  private Class<?> lookPickedClass;
  private Constructor<?> lookPickedCtor;
  private Method lookPickedOnPicked;

  public HyperionAdapter(Activity activity) {
    this.activity = activity;
    resolveReflection();
    FilmHdr.install(this);
  }

  private void resolveReflection() {
    Class<?> cls = activity.getClass();
    String[] fields = {
      "cameraEngine",
      "dngSaver",
      "thermalGovernor",
      "videoRecorder",
      "opticsConfig",
      "currentCameraId",
      "userSensorZoom",
      "userEvStops",
      "userGrainMult",
      "userHalationMult",
      "rollFrameCounter",
      "captureInFlight",
      "queuedRapidShots",
      "cameraMode",
      "timerMode",
      "cinemaGate",
      "framingMode",
      "atelierFrameMode",
      "activeStockIndex",
      "activeLensIndex",
      "pickedLookIndex",
      "filmFormat",
      "lastUnderEv",
      "gpuTimingBuf",
      "vulkanInitialized",
      "burstModeEnabled",
      "expLabConfig",
      "cinemaConfig",
      "videoPanel",
      "proPanel",
      "stackChoice",
      "zslScrubOffsetBack",
      "triptychArmed",
      "triptychPaths",
      "focusMarkA",
      "focusMarkB",
      "focusAtB",
      "anamorphicMode",
      "portraitBarBtns",
      "computeBarBtns",
      "xpanBarBtns",
      "cinemaBarBtns",
      "opticsLabSheet",
      "experimentalLabSheet"
    };
    for (String name : fields) {
      try {
        Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        activityFields.put(name, f);
      } catch (Throwable ignored) {
      }
    }

    cacheMethod(cls, "activeLookIndex");
    cacheMethod(cls, "activeLookLabel");
    cacheMethod(cls, "syncLookToNative");
    cacheMethod(cls, "setCameraMode", int.class);
    cacheMethod(cls, "setUserEvFromGesture", float.class, boolean.class);
    cacheMethod(cls, "setUserSensorZoom", float.class);
    cacheMethod(cls, "applyStackChoice");
    cacheMethod(cls, "triggerLabSuperEngine", int.class, boolean.class);
    cacheMethod(cls, "refreshSelection");
    cacheMethod(cls, "refreshContextualModeBar");
    cacheMethod(cls, "refreshHudBadges");
    cacheMethod(cls, "openDirectorDeck");
    cacheMethod(cls, "triggerWigglegram");

    try {
      Class<?> opticsCls = Class.forName(TARGET_PKG + ".WavefrontOpticsConfig");
      cacheMethod(cls, "applyWavefrontOpticsConfig", opticsCls);
    } catch (Throwable ignored) {
    }
    try {
      Class<?> labCls = Class.forName(TARGET_PKG + ".ExperimentalLabConfig");
      cacheMethod(cls, "applyExperimentalLabConfig", labCls);
    } catch (Throwable ignored) {
    }
    try {
      Class<?> cinCls = Class.forName(TARGET_PKG + ".CinemaMonitorConfig");
      cacheMethod(cls, "applyCinemaMonitorConfig", cinCls);
    } catch (Throwable ignored) {
    }

    try {
      vulkanClass = Class.forName(TARGET_PKG + ".VulkanRenderer");
      nativeGetActiveLookIndex = vulkanClass.getDeclaredMethod("nativeGetActiveLookIndex");
      nativeGetActiveLookIndex.setAccessible(true);
      nativeSetMasterLook = vulkanClass.getDeclaredMethod("nativeSetMasterLook", int.class);
      nativeSetMasterLook.setAccessible(true);
      nativeSetFilmLook =
          vulkanClass.getDeclaredMethod(
              "nativeSetFilmLook", int.class, int.class, boolean.class);
      nativeSetFilmLook.setAccessible(true);
      nativeSetDarkroomSliders =
          vulkanClass.getDeclaredMethod(
              "nativeSetDarkroomSliders", float.class, float.class, float.class);
      nativeSetDarkroomSliders.setAccessible(true);
    } catch (Throwable t) {
      Log.w(TAG, "VulkanRenderer reflection partial", t);
    }

    try {
      dngSaverClass = Class.forName(TARGET_PKG + ".DngSaver");
      dngIsSaveDng = dngSaverClass.getDeclaredMethod("isSaveDng");
      dngIsSaveDng.setAccessible(true);
    } catch (Throwable ignored) {
    }

    try {
      lookPickedClass = Class.forName(TARGET_PKG + ".MainActivity$LookPicked");
      lookPickedCtor = lookPickedClass.getDeclaredConstructor(cls);
      lookPickedCtor.setAccessible(true);
      lookPickedOnPicked = lookPickedClass.getDeclaredMethod("onLookPicked", int.class);
      lookPickedOnPicked.setAccessible(true);
    } catch (Throwable t) {
      Log.w(TAG, "LookPicked reflection unavailable", t);
    }
  }

  private void cacheMethod(Class<?> cls, String name, Class<?>... params) {
    try {
      Method m = cls.getDeclaredMethod(name, params);
      m.setAccessible(true);
      activityMethods.put(name, m);
    } catch (Throwable ignored) {
    }
  }

  public View v(String idName) {
    View cached = views.get(idName);
    if (cached != null) return cached;
    int resId = activity.getResources().getIdentifier(idName, "id", TARGET_PKG);
    if (resId == 0) return null;
    View found = activity.findViewById(resId);
    if (found != null) views.put(idName, found);
    return found;
  }

  public boolean hasId(String idName) {
    return activity.getResources().getIdentifier(idName, "id", TARGET_PKG) != 0;
  }

  public int getIntField(String name, int fallback) {
    Field f = activityFields.get(name);
    if (f == null) return fallback;
    try {
      return f.getInt(activity);
    } catch (Throwable ignored) {
      return fallback;
    }
  }

  public float getFloatField(String name, float fallback) {
    Field f = activityFields.get(name);
    if (f == null) return fallback;
    try {
      return f.getFloat(activity);
    } catch (Throwable ignored) {
      return fallback;
    }
  }

  public boolean getBooleanField(String name, boolean fallback) {
    Field f = activityFields.get(name);
    if (f == null) return fallback;
    try {
      return f.getBoolean(activity);
    } catch (Throwable ignored) {
      return fallback;
    }
  }

  public Object getObjField(String name) {
    Field f = activityFields.get(name);
    if (f == null) return null;
    try {
      return f.get(activity);
    } catch (Throwable ignored) {
      return null;
    }
  }

  private final Map<Class<?>,Map<String,Method>> noArgCache = new HashMap<>();
  private Object callNoArg(Object target, String methodName) {
    if (target == null) return null;
    try {
      Class<?> type = target.getClass();
      Map<String,Method> cache = noArgCache.computeIfAbsent(type, k -> new HashMap<>());
      Method m = cache.get(methodName);
      if (m == null && !cache.containsKey(methodName)) {
        try {
          m = type.getMethod(methodName);
        } catch (NoSuchMethodException missing) {
          try {
            m = type.getDeclaredMethod(methodName);
          } catch (NoSuchMethodException absent) {
            cache.put(methodName,null);
            return null;
          }
        }
        m.setAccessible(true);
        cache.put(methodName,m);
      }
      return m == null ? null : m.invoke(target);
    } catch (ReflectiveOperationException | RuntimeException ignored) {
      return null;
    }
  }

  public String getCurrentCameraId() {
    Object o = getObjField("currentCameraId");
    return o instanceof String ? (String) o : "0";
  }

  public float getUserSensorZoom() {
    return getFloatField("userSensorZoom", 1.0f);
  }

  public float getUserEvStops() {
    return getFloatField("userEvStops", 0f);
  }

  public int getActiveLookIndex() {
    Method m = activityMethods.get("activeLookIndex");
    if (m != null) {
      try {
        Object res = m.invoke(activity);
        if (res instanceof Integer) return (Integer) res;
      } catch (Throwable ignored) {
      }
    }
    return -1;
  }

  public String getActiveLookLabel() {
    Method m = activityMethods.get("activeLookLabel");
    if (m != null) {
      try {
        Object res = m.invoke(activity);
        if (res instanceof String) return (String) res;
      } catch (Throwable ignored) {
      }
    }
    View film = v("btn_film");
    return film instanceof TextView ? ((TextView) film).getText().toString() : "Portra 400";
  }

  public int getNativeActiveLookIndex() {
    if (nativeGetActiveLookIndex == null) return -1;
    try {
      Object res = nativeGetActiveLookIndex.invoke(null);
      return res instanceof Integer ? (Integer) res : -1;
    } catch (Throwable ignored) {
      return -1;
    }
  }

  public long getLastRawArrivalNs() {
    Object eng = getObjField("cameraEngine");
    if (eng == null) return 0L;
    try {
      Field f = eng.getClass().getDeclaredField("lastRawArrivalNs");
      f.setAccessible(true);
      return f.getLong(eng);
    } catch (Throwable ignored) {
      return 0L;
    }
  }

  public boolean isSessionActive() {
    Object res = callNoArg(getObjField("cameraEngine"), "isSessionActive");
    return res instanceof Boolean && (Boolean) res;
  }

  public long getCurrentShutterNs() {
    Object res = callNoArg(getObjField("cameraEngine"), "getCurrentShutterNs");
    return res instanceof Long ? (Long) res : 0L;
  }

  public long getManualShutterNs() {
    Object res = callNoArg(getObjField("cameraEngine"), "getManualShutterNs");
    return res instanceof Long ? (Long) res : 0L;
  }

  public int getCurrentIso() {
    Object res = callNoArg(getObjField("cameraEngine"), "getCurrentIso");
    return res instanceof Integer ? (Integer) res : 0;
  }

  public int getEffectiveEi() {
    Object res = callNoArg(getObjField("cameraEngine"), "getEffectiveEi");
    return res instanceof Integer ? (Integer) res : 0;
  }

  public int getPushStops() {
    Object res = callNoArg(getObjField("cameraEngine"), "getPushStops");
    return res instanceof Integer ? (Integer) res : 0;
  }

  public float getEquivalentFocalMm() {
    Object res = callNoArg(getObjField("cameraEngine"), "getEquivalentFocalMm");
    return res instanceof Float ? (Float) res : 23.0f;
  }

  public int getFlashMode() {
    Object res = callNoArg(getObjField("cameraEngine"), "getFlashMode");
    return res instanceof Integer ? (Integer) res : 0;
  }

  public boolean isModelingFill() {
    Object res = callNoArg(getObjField("cameraEngine"), "isModelingFill");
    return res instanceof Boolean && (Boolean) res;
  }

  public boolean isAeAfLocked() {
    Object res = callNoArg(getObjField("cameraEngine"), "isAeAfLocked");
    return res instanceof Boolean && (Boolean) res;
  }

  public void clearAeAfLock() {
    View unlock = v("btn_aeaf_unlock");
    if (unlock != null && unlock.getVisibility() == View.VISIBLE) {
      unlock.performClick();
      return;
    }
    callNoArg(getObjField("cameraEngine"), "clearAeAfLock");
  }

  public boolean isSaveDng() {
    if (dngIsSaveDng == null) return false;
    try {
      Object res = dngIsSaveDng.invoke(null);
      return res instanceof Boolean && (Boolean) res;
    } catch (Throwable ignored) {
      return false;
    }
  }

  public boolean isCaptureInFlight() {
    return getBooleanField("captureInFlight", false);
  }

  public int getInFlightSaveCount() {
    Object res = callNoArg(getObjField("dngSaver"), "getInFlightCount");
    return res instanceof Integer ? (Integer) res : 0;
  }

  public boolean isRecording() {
    Object res = callNoArg(getObjField("videoRecorder"), "isRecording");
    return res instanceof Boolean && (Boolean) res;
  }

  public int getThermalStage() {
    Object res = callNoArg(getObjField("thermalGovernor"), "getStage");
    return res instanceof Integer ? (Integer) res : 0;
  }

  public float getThermalTempC() {
    Object res = callNoArg(getObjField("thermalGovernor"), "getTempC");
    return res instanceof Float ? (Float) res : 0f;
  }

  public boolean isThermalEco() {
    Object res = callNoArg(getObjField("thermalGovernor"), "isEcoIdle");
    return res instanceof Boolean && (Boolean) res;
  }

  public float getGpuMs() {
    Object buf = getObjField("gpuTimingBuf");
    if (buf instanceof float[] && ((float[]) buf).length > 0) {
      return ((float[]) buf)[0];
    }
    return 0f;
  }

  public String getLegacyStatusText() {
    View tv = v("tv_shutter_status");
    if (tv instanceof TextView && tv.getVisibility() == View.VISIBLE && tv.getAlpha() > 0.1f) {
      return ((TextView) tv).getText().toString();
    }
    return "";
  }

  public String getLegacyWarningText() {
    View bar = v("warn_bar");
    View tv = v("tv_warning");
    if (bar != null && bar.getVisibility() == View.VISIBLE && tv instanceof TextView) {
      return ((TextView) tv).getText().toString();
    }
    return "";
  }

  public String getLegacyActiveBadges() {
    View tv = v("tv_active_badges");
    if (tv instanceof TextView && tv.getVisibility() == View.VISIBLE) {
      return ((TextView) tv).getText().toString();
    }
    return "";
  }

  public Bitmap getGalleryThumbBitmap() {
    View g = v("btn_gallery");
    if (g instanceof ImageView) {
      Drawable d = ((ImageView) g).getDrawable();
      if (d instanceof BitmapDrawable) {
        return ((BitmapDrawable) d).getBitmap();
      }
    }
    return null;
  }

  // --- Single-owner UI actions ---

  public boolean clickView(String idName) {
    View target = v(idName);
    if (target != null && target.isEnabled()) {
      return target.performClick();
    }
    return false;
  }

  public boolean longClickView(String idName) {
    View target = v(idName);
    if (target != null) {
      return target.performLongClick();
    }
    return false;
  }

  public void switchLens(CameraUiState state, int slot) {
    String[] ids = {"btn_06x", "btn_1x", "btn_2x", "btn_3x", "btn_5x", "btn_front"};
    if (slot >= 0 && slot < ids.length && clickQuiet(ids[slot])) {
      state.requestLensSwitch(slot, android.os.SystemClock.uptimeMillis());
    }
  }

  public void flipCamera(CameraUiState state) {
    switchLens(state, CameraUiState.flipTarget(getCurrentCameraId()));
  }

  public boolean triggerShutter() {
    return clickView("btn_shutter");
  }

  public boolean triggerShutterQuiet() {
    View target = v("btn_shutter");
    if (target == null || !target.isEnabled()) return false;
    boolean prevHaptic = target.isHapticFeedbackEnabled();
    target.setHapticFeedbackEnabled(false);
    try {
      return target.performClick();
    } finally {
      target.setHapticFeedbackEnabled(prevHaptic);
    }
  }

  public int getCinemaGate() {
    return getIntField("cinemaGate", 0);
  }

  public void setCinemaGate(int gate) {
    Field f = activityFields.get("cinemaGate");
    if (f != null) {
      try {
        f.setInt(activity, gate);
      } catch (Throwable ignored) {
      }
    }
    Method m = activityMethods.get("syncLookToNative");
    if (m != null) {
      try {
        m.invoke(activity);
      } catch (Throwable t) {
        Log.e(TAG, "setCinemaGate syncLookToNative failed", t);
      }
    }
  }

  public boolean isGridEnabled() {
    return getIntField("framingMode", 0) != 0;
  }

  public void setGridEnabled(boolean on) {
    int targetMode = on ? 1 : 0;
    Field f = activityFields.get("framingMode");
    if (f != null) {
      try {
        f.setInt(activity, targetMode);
      } catch (Throwable ignored) {
      }
    }
    try {
      activity.getSharedPreferences("ui", 0).edit().putInt("framing_mode", targetMode).apply();
      View ov = v("magix_framing_overlay");
      if (ov != null) {
        Method sm = ov.getClass().getMethod("setMode", int.class);
        sm.invoke(ov, targetMode);
      }
      Method rs = activity.getClass().getDeclaredMethod("refreshSelection");
      rs.setAccessible(true);
      rs.invoke(activity);
    } catch (Throwable ignored) {
    }
  }

  public float getOpticsApertureF() {
    Object cfg = getObjField("opticsConfig");
    return getObjFloat(cfg, "apertureF", 2.0f);
  }

  public boolean clickQuiet(String idName) {
    View target = v(idName);
    if (target == null || !target.isEnabled()) return false;
    boolean prev = target.isHapticFeedbackEnabled();
    target.setHapticFeedbackEnabled(false);
    try {
      return target.performClick();
    } finally {
      target.setHapticFeedbackEnabled(prev);
    }
  }

  public void setCameraMode(int mode) {
    String[] ids = {"mode_photo", "mode_portrait", "mode_compute", "mode_xpan", "mode_pro", "mode_video"};
    if (mode >= 0 && mode < ids.length && clickQuiet(ids[mode])) {
      return;
    }
    Method m = activityMethods.get("setCameraMode");
    if (m != null) {
      try {
        m.invoke(activity, mode);
      } catch (Throwable t) {
        Log.e(TAG, "setCameraMode failed", t);
      }
    }
  }

  public boolean pickLook(int lookIndex) {
    if (lookPickedCtor != null && lookPickedOnPicked != null) {
      try {
        Object listener = lookPickedCtor.newInstance(activity);
        lookPickedOnPicked.invoke(listener, lookIndex);
        return true;
      } catch (Throwable t) {
        Log.e(TAG, "pickLook failed, falling back", t);
      }
    }
    return clickQuiet("btn_film");
  }

  public void setEvStops(float evStops, boolean dragging) {
    Method m = activityMethods.get("setUserEvFromGesture");
    if (m != null) {
      try {
        m.invoke(activity, evStops, dragging);
        return;
      } catch (Throwable ignored) {
      }
    }
    SeekBar seek = (SeekBar) v("seek_ev");
    if (seek != null) {
      int p = Math.max(0, Math.min(40, Math.round(evStops * 10f) + 20));
      seek.setProgress(p);
      if (activity instanceof SeekBar.OnSeekBarChangeListener) {
        ((SeekBar.OnSeekBarChangeListener) activity).onProgressChanged(seek, p, true);
      }
    }
  }

  public void setGrainPct(int pct) {
    SeekBar seek = (SeekBar) v("seek_grain");
    if (seek != null) {
      int p = Math.max(0, Math.min(seek.getMax(), pct));
      seek.setProgress(p);
      if (activity instanceof SeekBar.OnSeekBarChangeListener) {
        ((SeekBar.OnSeekBarChangeListener) activity).onProgressChanged(seek, p, true);
      }
    }
  }

  public void setHalationPct(int pct) {
    SeekBar seek = (SeekBar) v("seek_halation");
    if (seek != null) {
      int p = Math.max(0, Math.min(seek.getMax(), pct));
      seek.setProgress(p);
      if (activity instanceof SeekBar.OnSeekBarChangeListener) {
        ((SeekBar.OnSeekBarChangeListener) activity).onProgressChanged(seek, p, true);
      }
    }
  }

  public void beginOriginalCompare() {
    if (!getBooleanField("vulkanInitialized", false)) return;
    try {
      int lens = getIntField("activeLensIndex", 0);
      if (nativeSetFilmLook != null) nativeSetFilmLook.invoke(null, 0, lens, false);
      if (nativeSetMasterLook != null) nativeSetMasterLook.invoke(null, -1);
      if (nativeSetDarkroomSliders != null) nativeSetDarkroomSliders.invoke(null, 0f, 0f, 0f);
    } catch (Throwable t) {
      Log.w(TAG, "beginOriginalCompare failed", t);
    }
  }

  public void endOriginalCompare() {
    Method m = activityMethods.get("syncLookToNative");
    if (m != null) {
      try {
        m.invoke(activity);
      } catch (Throwable t) {
        Log.w(TAG, "endOriginalCompare failed", t);
      }
    }
  }

  // --- Optics Config access (reads/applies existing WavefrontOpticsConfig without altering algorithms) ---

  private final OpticsGate opticsGate = new OpticsGate();
  private final ExposureRecovery exposureRecovery = new ExposureRecovery();
  void checkExposure(long nowMs) { exposureRecovery.sample(this, nowMs); }

  public Object getOpticsConfigCopy() {
    Object cfg = getObjField("opticsConfig");
    if (cfg == null) return null;
    try {
      return opticsGate.read(cfg);
    } catch (ReflectiveOperationException e) {
      Log.e(TAG, "Cannot read optics", e);
      return null;
    }
  }

  public void applyOpticsConfig(Object cfg) {
    if (cfg == null) return;
    Field f = activityFields.get("opticsConfig");
    Method m = activityMethods.get("applyWavefrontOpticsConfig");
    if (m != null && f != null) {
      try {
        opticsGate.apply(activity, f, m, cfg);
      } catch (Throwable t) {
        Log.e(TAG, "applyWavefrontOpticsConfig failed", t);
      }
    }
  }

  public int getOpticsLensIndex() {
    Object cfg = getObjField("opticsConfig");
    return getObjInt(cfg, "lensIndex", 0);
  }

  public boolean isOpticsEnabled() {
    Object cfg = getObjField("opticsConfig");
    return getObjBool(cfg, "lensFxEnabled", true);
  }

  private static Field resolveAnyField(Class<?> cls, String name)
      throws NoSuchFieldException {
    try {
      return cls.getField(name);
    } catch (NoSuchFieldException e) {
      Field f = cls.getDeclaredField(name);
      f.setAccessible(true);
      return f;
    }
  }

  public static int getObjInt(Object obj, String field, int fallback) {
    if (obj == null) return fallback;
    try {
      return resolveAnyField(obj.getClass(), field).getInt(obj);
    } catch (Throwable ignored) {
      return fallback;
    }
  }

  public static float getObjFloat(Object obj, String field, float fallback) {
    if (obj == null) return fallback;
    try {
      return resolveAnyField(obj.getClass(), field).getFloat(obj);
    } catch (Throwable ignored) {
      return fallback;
    }
  }

  public static boolean getObjBool(Object obj, String field, boolean fallback) {
    if (obj == null) return fallback;
    try {
      return resolveAnyField(obj.getClass(), field).getBoolean(obj);
    } catch (Throwable ignored) {
      return fallback;
    }
  }

  public static void setObjInt(Object obj, String field, int val) {
    if (obj == null) return;
    try {
      resolveAnyField(obj.getClass(), field).setInt(obj, val);
    } catch (Throwable ignored) {
    }
  }

  public static void setObjFloat(Object obj, String field, float val) {
    if (obj == null) return;
    try {
      resolveAnyField(obj.getClass(), field).setFloat(obj, val);
    } catch (Throwable ignored) {
    }
  }

  public static void setObjBool(Object obj, String field, boolean val) {
    if (obj == null) return;
    try {
      resolveAnyField(obj.getClass(), field).setBoolean(obj, val);
    } catch (Throwable ignored) {
    }
  }

  public void openGallery() {
    if (clickView("btn_gallery")) return;
    try {
      Class<?> lib = Class.forName(TARGET_PKG + ".LibraryActivity");
      activity.startActivity(new Intent(activity, lib));
    } catch (Throwable t) {
      Log.e(TAG, "openGallery failed", t);
    }
  }

  public static String formatShutterSpeed(long ns) {
    if (ns <= 0L) return "Auto";
    double sec = ns / 1_000_000_000.0;
    if (sec >= 0.4) {
      return String.format(java.util.Locale.US, "%.1fs", sec);
    }
    long denom = Math.max(1L, Math.round(1.0 / sec));
    return "1/" + denom;
  }

  // --- Generic reflection helpers ---

  private Object callOneArg(Object target, String methodName, Class<?> paramType, Object arg) {
    if (target == null) return null;
    try {
      Method m = target.getClass().getDeclaredMethod(methodName, paramType);
      m.setAccessible(true);
      return m.invoke(target, arg);
    } catch (Throwable ignored) {
      try {
        Method m = target.getClass().getMethod(methodName, paramType);
        return m.invoke(target, arg);
      } catch (Throwable ignored2) {
        return null;
      }
    }
  }

  private Object callTwoArgs(
      Object target, String methodName, Class<?> p1, Object a1, Class<?> p2, Object a2) {
    if (target == null) return null;
    try {
      Method m = target.getClass().getDeclaredMethod(methodName, p1, p2);
      m.setAccessible(true);
      return m.invoke(target, a1, a2);
    } catch (Throwable ignored) {
      try {
        Method m = target.getClass().getMethod(methodName, p1, p2);
        return m.invoke(target, a1, a2);
      } catch (Throwable ignored2) {
        return null;
      }
    }
  }

  private void setActivityIntField(String name, int val) {
    Field f = activityFields.get(name);
    if (f != null) {
      try {
        f.setInt(activity, val);
      } catch (Throwable ignored) {
      }
    }
  }

  private void setActivityBooleanField(String name, boolean val) {
    Field f = activityFields.get(name);
    if (f != null) {
      try {
        f.setBoolean(activity, val);
      } catch (Throwable ignored) {
      }
    }
  }

  private void invokeActivityNoArg(String name) {
    Method m = activityMethods.get(name);
    if (m != null) {
      try {
        m.invoke(activity);
      } catch (Throwable t) {
        Log.w(TAG, name + " invoke failed", t);
      }
    }
  }

  private boolean clickArrayButtonQuiet(String arrayFieldName, int index) {
    Object arr = getObjField(arrayFieldName);
    if (arr instanceof View[]) {
      View[] btns = (View[]) arr;
      if (index >= 0 && index < btns.length && btns[index] != null && btns[index].isEnabled()) {
        boolean prev = btns[index].isHapticFeedbackEnabled();
        btns[index].setHapticFeedbackEnabled(false);
        try {
          return btns[index].performClick();
        } finally {
          btns[index].setHapticFeedbackEnabled(prev);
        }
      }
    }
    return false;
  }

  // --- Portrait Mode ---

  public void setOpticsApertureF(float f) {
    Object cfg = getOpticsConfigCopy();
    if (cfg != null) {
      setObjFloat(cfg, "apertureF", f);
      applyOpticsConfig(cfg);
      invokeActivityNoArg("refreshContextualModeBar");
    }
  }

  public int getOpticsRelightMode() {
    return getObjInt(getObjField("opticsConfig"), "relightMode", 0);
  }

  public void setOpticsRelightMode(int mode) {
    Object cfg = getOpticsConfigCopy();
    if (cfg != null) {
      setObjInt(cfg, "relightMode", mode);
      applyOpticsConfig(cfg);
      invokeActivityNoArg("refreshContextualModeBar");
    }
  }

  public boolean isLiveDepthBokeh() {
    return getObjBool(getObjField("opticsConfig"), "liveDepthBokeh", false);
  }

  public void setLiveDepthBokeh(boolean on) {
    Object cfg = getOpticsConfigCopy();
    if (cfg != null) {
      setObjBool(cfg, "liveDepthBokeh", on);
      applyOpticsConfig(cfg);
      invokeActivityNoArg("refreshContextualModeBar");
    }
  }

  // --- Compute Mode ---

  public int getStackChoice() {
    return getIntField("stackChoice", 0);
  }

  public void setStackChoice(int choice) {
    setActivityIntField("stackChoice", Math.max(0, Math.min(6, choice)));
    invokeActivityNoArg("applyStackChoice");
    invokeActivityNoArg("refreshContextualModeBar");
  }

  public boolean isStackActive() {
    Object res = callNoArg(getObjField("cameraEngine"), "isStackActive");
    return res instanceof Boolean && (Boolean) res;
  }

  public boolean isLightningArmed() {
    Object res = callNoArg(getObjField("cameraEngine"), "isLightningArmed");
    return res instanceof Boolean && (Boolean) res;
  }

  public int getZslScrubOffsetBack() {
    return getIntField("zslScrubOffsetBack", 0);
  }

  public void setZslScrubBack(int framesBack) {
    SeekBar seek = (SeekBar) v("seek_zsl_scrub");
    int prog = Math.max(0, Math.min(7, framesBack));
    if (seek != null) {
      seek.setProgress(prog);
      if (activity instanceof SeekBar.OnSeekBarChangeListener) {
        ((SeekBar.OnSeekBarChangeListener) activity).onProgressChanged(seek, prog, true);
      }
      invokeActivityNoArg("refreshContextualModeBar");
      invokeActivityNoArg("refreshHudBadges");
    }
  }

  public int getSuperEngineMode() {
    return getObjInt(getObjField("expLabConfig"), "superEngineMode", 0);
  }

  public void triggerSuperEngine(int superMode, boolean instantXPan) {
    Object cfg = getObjField("expLabConfig");
    if (cfg != null) setObjInt(cfg, "superEngineMode", superMode);
    Method m = activityMethods.get("triggerLabSuperEngine");
    if (m != null) {
      try {
        m.invoke(activity, superMode, instantXPan);
      } catch (Throwable t) {
        Log.w(TAG, "triggerLabSuperEngine failed", t);
      }
    }
    invokeActivityNoArg("refreshContextualModeBar");
  }

  public boolean clickComputeBar(int index) {
    return clickArrayButtonQuiet("computeBarBtns", index);
  }

  // --- XPan Mode ---

  public boolean isTriptychArmed() {
    return getBooleanField("triptychArmed", false);
  }

  public int getTriptychCount() {
    Object list = getObjField("triptychPaths");
    return list instanceof java.util.List ? ((java.util.List<?>) list).size() : 0;
  }

  public boolean clickXpanBar(int index) {
    return clickArrayButtonQuiet("xpanBarBtns", index);
  }

  public void clearTriptych() {
    setActivityBooleanField("triptychArmed", false);
    Object list = getObjField("triptychPaths");
    if (list instanceof java.util.List) {
      ((java.util.List<?>) list).clear();
    }
    invokeActivityNoArg("refreshContextualModeBar");
    invokeActivityNoArg("refreshHudBadges");
  }

  // --- Pro Mode ---

  public int getManualIso() {
    Object res = callNoArg(getObjField("cameraEngine"), "getManualIso");
    return res instanceof Integer ? (Integer) res : 0;
  }

  public void setManualIso(int iso) {
    Object pp = getObjField("proPanel");
    if (pp != null) {
      callOneArg(pp, "setIsoDirect", int.class, iso);
    } else {
      callOneArg(getObjField("cameraEngine"), "setManualIso", int.class, iso);
    }
    invokeActivityNoArg("refreshContextualModeBar");
  }

  public void setManualShutterIndex(int idx) {
    Object pp = getObjField("proPanel");
    if (pp != null) {
      callOneArg(pp, "setShutterIndex", int.class, idx);
    }
    invokeActivityNoArg("refreshContextualModeBar");
  }

  public void setManualShutterNs(long ns) {
    callOneArg(getObjField("cameraEngine"), "setManualShutterNs", long.class, ns);
    invokeActivityNoArg("refreshContextualModeBar");
  }

  public boolean isAutoSceneWb() {
    Object res = callNoArg(getObjField("cameraEngine"), "isAutoSceneWb");
    return !(res instanceof Boolean) || (Boolean) res;
  }

  public int getManualWbProgress() {
    SeekBar sb = (SeekBar) v("seek_pro_wb");
    return sb != null ? sb.getProgress() : 0;
  }

  public int getManualWbKelvin() {
    int p = getManualWbProgress();
    return p <= 0 ? 0 : ((p - 1) * 100) + 2500;
  }

  public void setManualWbKelvin(int kelvin) {
    SeekBar sb = (SeekBar) v("seek_pro_wb");
    int prog = kelvin <= 0 ? 0 : Math.max(1, Math.min(61, Math.round((kelvin - 2500) / 100f) + 1));
    if (sb != null) {
      sb.setProgress(prog);
    }
    Object eng = getObjField("cameraEngine");
    if (kelvin <= 0) {
      callOneArg(eng, "setAutoSceneWb", boolean.class, true);
      callOneArg(eng, "setUserWbKelvin", int.class, 0);
    } else {
      callOneArg(eng, "setAutoSceneWb", boolean.class, false);
      callOneArg(eng, "setUserWbKelvin", int.class, kelvin);
    }
    invokeActivityNoArg("refreshContextualModeBar");
  }

  public boolean isManualFocusActive() {
    Object res = callNoArg(getObjField("cameraEngine"), "isManualFocus");
    return res instanceof Boolean && (Boolean) res;
  }

  public float getLastFocusDiopters() {
    Object res = callNoArg(getObjField("cameraEngine"), "getLastFocusDiopters");
    return res instanceof Float ? (Float) res : 0f;
  }

  public float getMinFocusDiopters() {
    Object res = callNoArg(getObjField("cameraEngine"), "getMinFocusDiopters");
    return res instanceof Float ? Math.max(1f, (Float) res) : 10f;
  }

  public void setManualFocusDiopters(float diopters, boolean dragging) {
    Object pp = getObjField("proPanel");
    if (pp != null) {
      callTwoArgs(pp, "setFocusDioptersDirect", float.class, diopters, boolean.class, dragging);
    } else {
      callOneArg(getObjField("cameraEngine"), "setManualFocus", float.class, diopters);
    }
    invokeActivityNoArg("refreshContextualModeBar");
  }

  public void resetProAll() {
    Object pp = getObjField("proPanel");
    if (pp != null) {
      callNoArg(pp, "resetAll");
    } else {
      clickQuiet("btn_pro_reset");
    }
    setEvStops(0f, false);
    invokeActivityNoArg("refreshContextualModeBar");
  }

  public boolean isProPeaking() {
    Object res = callNoArg(getObjField("proPanel"), "isPeaking");
    return res instanceof Boolean && (Boolean) res;
  }

  public boolean isProHistogram() {
    Object res = callNoArg(getObjField("proPanel"), "isHistogram");
    return res instanceof Boolean && (Boolean) res;
  }

  public boolean isProZones() {
    Object res = callNoArg(getObjField("proPanel"), "isZones");
    return res instanceof Boolean && (Boolean) res;
  }

  public int getProScopeMode() {
    Object res = callNoArg(getObjField("proPanel"), "getScopeMode");
    return res instanceof Integer ? (Integer) res : 0;
  }

  // --- Cinema Mode ---

  private Object getVideoSettingsObj() {
    Object vp = getObjField("videoPanel");
    if (vp == null) return null;
    try {
      Field f = vp.getClass().getDeclaredField("settings");
      f.setAccessible(true);
      return f.get(vp);
    } catch (Throwable ignored) {
      return null;
    }
  }

  public int getVideoRes() {
    return getObjInt(getVideoSettingsObj(), "res", 1);
  }

  public int getVideoFps() {
    return getObjInt(getVideoSettingsObj(), "fps", 24);
  }

  public float getVideoAngle() {
    return getObjFloat(getVideoSettingsObj(), "angle", 180f);
  }

  public int getVideoRangeMode() {
    return getObjInt(getVideoSettingsObj(), "rangeMode", 0);
  }

  public void updateVideoSettings(int res, int fps, float angle, int rangeMode) {
    Object vp = getObjField("videoPanel");
    Object vs = getVideoSettingsObj();
    if (vp == null || vs == null) return;
    setObjInt(vs, "res", res);
    setObjInt(vs, "fps", fps);
    setObjFloat(vs, "angle", angle);
    setObjInt(vs, "rangeMode", rangeMode);
    setObjBool(vs, "hlg", rangeMode != 0);
    callOneArg(vs, "save", android.content.Context.class, activity);
    callNoArg(vp, "refresh");
    callNoArg(vp, "apply");
    invokeActivityNoArg("refreshContextualModeBar");
    invokeActivityNoArg("refreshHudBadges");
  }

  public Object getCinemaConfigCopy() {
    Object cfg = getObjField("cinemaConfig");
    return cfg != null ? callNoArg(cfg, "copy") : null;
  }

  public void applyCinemaConfig(Object cfg) {
    if (cfg == null) return;
    callNoArg(cfg, "clampInPlace");
    Field f = activityFields.get("cinemaConfig");
    if (f != null) {
      try {
        f.set(activity, cfg);
      } catch (Throwable ignored) {
      }
    }
    Method m = activityMethods.get("applyCinemaMonitorConfig");
    if (m != null) {
      try {
        m.invoke(activity, cfg);
      } catch (Throwable t) {
        Log.w(TAG, "applyCinemaMonitorConfig failed", t);
      }
    }
    invokeActivityNoArg("refreshContextualModeBar");
    invokeActivityNoArg("refreshHudBadges");
  }

  public boolean isCinemaZebra() {
    return getObjBool(getObjField("cinemaConfig"), "zebraEnabled", false);
  }

  public void setCinemaZebra(boolean on) {
    Object cfg = getCinemaConfigCopy();
    if (cfg != null) {
      setObjBool(cfg, "zebraEnabled", on);
      applyCinemaConfig(cfg);
    }
  }

  public boolean isCinemaFalseColor() {
    return getObjBool(getObjField("cinemaConfig"), "falseColorEnabled", false);
  }

  public void setCinemaFalseColor(boolean on) {
    Object cfg = getCinemaConfigCopy();
    if (cfg != null) {
      setObjBool(cfg, "falseColorEnabled", on);
      applyCinemaConfig(cfg);
    }
  }

  public boolean isCinemaMcraw() {
    return getObjBool(getObjField("cinemaConfig"), "mcrawEnabled", false);
  }

  public void setCinemaMcraw(boolean on) {
    Object cfg = getCinemaConfigCopy();
    if (cfg != null) {
      setObjBool(cfg, "mcrawEnabled", on);
      applyCinemaConfig(cfg);
    }
  }

  public boolean isVideoWbAeHold() {
    Object res = callNoArg(getObjField("cameraEngine"), "isVideoWbAeHold");
    return res instanceof Boolean && (Boolean) res;
  }

  public float getFocusMarkA() {
    return getFloatField("focusMarkA", -1f);
  }

  public float getFocusMarkB() {
    return getFloatField("focusMarkB", -1f);
  }

  public boolean isFocusAtB() {
    return getBooleanField("focusAtB", false);
  }

  public int getAnamorphicMode() {
    return getIntField("anamorphicMode", 0);
  }

  public boolean clickCinemaBar(int index) {
    return clickArrayButtonQuiet("cinemaBarBtns", index);
  }

  public boolean toggleVideoRecording() {
    return clickQuiet("btn_record_video");
  }

  public boolean captureVideoSnap() {
    return clickQuiet("btn_video_snap");
  }

  // --- Experimental Lab ---

  public Object getExpLabConfigCopy() {
    Object cfg = getObjField("expLabConfig");
    return cfg != null ? callNoArg(cfg, "copy") : null;
  }

  public void applyExpLabConfig(Object cfg) {
    if (cfg == null) return;
    callNoArg(cfg, "clampInPlace");
    Field f = activityFields.get("expLabConfig");
    if (f != null) {
      try {
        f.set(activity, cfg);
      } catch (Throwable ignored) {
      }
    }
    Method m = activityMethods.get("applyExperimentalLabConfig");
    if (m != null) {
      try {
        m.invoke(activity, cfg);
      } catch (Throwable t) {
        Log.w(TAG, "applyExperimentalLabConfig failed", t);
      }
    }
    invokeActivityNoArg("refreshContextualModeBar");
    invokeActivityNoArg("refreshHudBadges");
    invokeActivityNoArg("refreshSelection");
  }

  public int getExpLabMode() {
    return getObjInt(getObjField("expLabConfig"), "labMode", 0);
  }

  // --- Legacy & Fallbacks ---

  public void openLegacySettings() {
    clickQuiet("btn_settings");
  }

  public void openLegacyExpLab() {
    Object sheet = getObjField("experimentalLabSheet");
    if (sheet instanceof View) {
      callOneArg(sheet, "setConfig", getObjField("expLabConfig").getClass(), getObjField("expLabConfig"));
      ((View) sheet).setVisibility(View.VISIBLE);
      return;
    }
    clickQuiet("btn_exp_lab");
  }

  public void openLegacyOptics() {
    Object sheet = getObjField("opticsLabSheet");
    if (sheet instanceof View) {
      Object cfg = getObjField("opticsConfig");
      if (cfg != null) callOneArg(sheet, "setConfig", cfg.getClass(), cfg);
      ((View) sheet).setVisibility(View.VISIBLE);
      return;
    }
    clickQuiet("btn_quick_optics");
  }

  public void openDirectorDeck() {
    invokeActivityNoArg("openDirectorDeck");
  }

  public void openLegacyQuick(String idName) {
    clickQuiet(idName);
  }
}
