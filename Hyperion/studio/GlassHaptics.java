package studio;

import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.View;

/**
 * Native haptic feedback matching Magix Glass interaction contract:
 * - Honors BOTH Android system haptic preference (cached 1.5s) and Magix app preference
 * - Suppresses haptics during active capture exposure and active video recording
 *   so vibration never shakes exposures or contaminates recorded audio
 * - Light tick on stock/mode/ratio/lens selection
 * - Rate-limited soft tick at neutral/major dial stops
 * - Single firm click on accepted shutter
 * - Distinct start/stop cues on Cinema record toggle
 */
public final class GlassHaptics {
  private static final long SYSTEM_CACHE_MS = 1500L;
  private static long lastDialTickMs = 0L;
  private static long lastSystemCheckMs = 0L;
  private static boolean cachedSystemOn = true;
  private static volatile boolean cameraBusy = false;

  private GlassHaptics() {}

  public static void setCameraBusy(boolean busy) {
    cameraBusy = busy;
  }

  public static boolean isCameraBusy() {
    return cameraBusy;
  }

  private static boolean enabled(View v, boolean allowWhileBusy) {
    if (v == null) return false;
    if (!allowWhileBusy && cameraBusy) return false;
    Context ctx = v.getContext();
    return GlassTokens.isHapticsEnabled(ctx) && isSystemHapticsOn(ctx);
  }

  public static void selectionTick(View v) {
    if (!enabled(v, false)) return;
    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
  }

  public static void dialTick(View v) {
    if (!enabled(v, false)) return;
    long now = SystemClock.uptimeMillis();
    if (now - lastDialTickMs < 42L) return;
    lastDialTickMs = now;
    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
  }

  public static void shutterClick(View v) {
    if (!enabled(v, false)) return;
    if (Build.VERSION.SDK_INT >= 30) {
      v.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
    } else {
      v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }
  }

  public static boolean previewShutterFeedback(View v) {
    if (v == null) return false;
    Context ctx = v.getContext();
    if (!GlassTokens.isHapticsEnabled(ctx) || !isSystemHapticsOnFresh(ctx)) {
      return false;
    }
    if (Build.VERSION.SDK_INT >= 30) {
      v.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
    } else {
      v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }
    return true;
  }

  public static void recordToggle(View v, boolean starting) {
    if (!enabled(v, true)) return;
    if (Build.VERSION.SDK_INT >= 30) {
      v.performHapticFeedback(
          starting ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.REJECT);
    } else {
      v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }
  }

  public static void warning(View v) {
    if (!enabled(v, false)) return;
    if (Build.VERSION.SDK_INT >= 30) {
      v.performHapticFeedback(HapticFeedbackConstants.REJECT);
    } else {
      v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }
  }

  public static boolean isSystemHapticsOn(Context ctx) {
    long now = SystemClock.uptimeMillis();
    if (lastSystemCheckMs != 0L && (now - lastSystemCheckMs) < SYSTEM_CACHE_MS) {
      return cachedSystemOn;
    }
    return isSystemHapticsOnFresh(ctx);
  }

  public static boolean isSystemHapticsOnFresh(Context ctx) {
    lastSystemCheckMs = SystemClock.uptimeMillis();
    try {
      cachedSystemOn =
          Settings.System.getInt(
                  ctx.getContentResolver(), Settings.System.HAPTIC_FEEDBACK_ENABLED, 1)
              != 0;
    } catch (Throwable ignored) {
      cachedSystemOn = true;
    }
    return cachedSystemOn;
  }
}
