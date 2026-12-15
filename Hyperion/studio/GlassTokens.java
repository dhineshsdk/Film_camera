package studio;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.provider.Settings;
import android.widget.TextView;

/**
 * Exact Magix Glass visual tokens, typography scales, motion timings,
 * and reversible 3-way UI mode persistence (Glass / 8.0 Hybrid / 7.8 Classic).
 */
public final class GlassTokens {
  public static final int UI_MODE_CLASSIC_78 = 0;
  public static final int UI_MODE_HYBRID_80 = 1;
  public static final int UI_MODE_GLASS = 2;

  public static final String PREF_UI_MODE = "glass_ui_mode";
  public static final String PREF_REDUCE_GLASS = "glass_reduce_glass";
  public static final String PREF_HAPTICS = "glass_haptics";
  public static final String PREF_SHOW_METER = "glass_show_meter";
  public static final String PREF_REDUCE_MOTION = "glass_reduce_motion";
  public static final String PREF_GUIDE_RATIO = "glass_guide_ratio";
  public static final String PREF_CUSTOM_CROP_VERIFIED = "glass_custom_crop_verified";

  // Core colors (ANTIGRAVITY.md & prototype.html)
  public static final int BG_APP = 0xFF101112;
  public static final int TEXT_PRIMARY = 0xFFFAF9F5;
  public static final int TEXT_SECONDARY = 0xFFC1C1C1;
  public static final int TEXT_MUTED = 0xFF8C8E92;
  public static final int ACCENT_WARM = 0xFFFFCD81;
  public static final int ACCENT_ON_WARM = 0xFF231C12;
  public static final int ACCENT_FOCUS = 0xFF94E6DE;
  public static final int ACCENT_RECORD = 0xFFFF564D;
  public static final int SHUTTER_CORE = 0xFFFFFAF2;
  public static final int SHUTTER_RING = 0xFFFFFFFF;
  public static final int SHUTTER_FILL = 0x16FFFFFF;

  // Smoked-charcoal glass & opaque fallback surfaces
  public static final int GLASS_FILL = 0x97131518;
  public static final int TOOLS_FILL = 0x7711151A;
  public static final int SHEET_FILL = 0xC914161A;
  public static final int CARD_FILL = 0x9018191C;
  public static final int SOLID_FALLBACK = 0xFF1B1C20;
  public static final int GLASS_BORDER = 0x25FFFFFF;
  public static final int GLASS_HIGHLIGHT = 0x50FFFFFF;
  public static final int GLASS_SHEEN = 0x14FFFFFF;
  public static final int ACTIVE_PILL_BG = 0x24FFFFFF;
  public static final int DIVIDER = 0x15FFFFFF;
  public static final int SCRIM = 0x44000000;

  // Layout & animation timings
  public static final int MIN_TOUCH_DP = 48;
  public static final int CIRCLE_VIS_DP = 36;
  public static final int SHUTTER_OUTER_DP = 80;
  public static final int SHUTTER_CORE_DP = 66;
  public static final int PANEL_RADIUS_DP = 25;
  public static final int CARD_RADIUS_DP = 20;
  public static final int SELECT_ANIM_MS = 140;
  public static final int TRAY_ANIM_MS = 180;
  public static final int SHUTTER_ANIM_MS = 90;

  // Photo guide aspect ratios (0=3:4, 1=1:1, 2=4:5, 3=2:3, 4=9:16, 5=2.39:1)
  public static final String[] RATIO_LABELS = {"3:4", "1:1", "4:5", "2:3", "9:16", "2.39:1"};
  public static final float[] RATIO_WH = {3f / 4f, 1f, 4f / 5f, 2f / 3f, 9f / 16f, 2.39f};

  private GlassTokens() {}

  public static SharedPreferences prefs(Context ctx) {
    return StudioTokens.prefs(ctx);
  }

  public static int getUiMode(Context ctx) {
    SharedPreferences p = prefs(ctx);
    if (!p.contains(PREF_UI_MODE)) {
      if (p.contains(StudioTokens.PREF_V8_ENABLED) && !p.getBoolean(StudioTokens.PREF_V8_ENABLED, true)) {
        return UI_MODE_CLASSIC_78;
      }
      return UI_MODE_GLASS;
    }
    return p.getInt(PREF_UI_MODE, UI_MODE_GLASS);
  }

  public static void setUiMode(Context ctx, int mode) {
    prefs(ctx)
        .edit()
        .putInt(PREF_UI_MODE, mode)
        .putBoolean(StudioTokens.PREF_V8_ENABLED, mode != UI_MODE_CLASSIC_78)
        .commit();
  }

  public static boolean isGlassMode(Context ctx) {
    return getUiMode(ctx) == UI_MODE_GLASS;
  }

  public static boolean isReduceGlass(Context ctx) {
    return prefs(ctx).getBoolean(PREF_REDUCE_GLASS, false);
  }

  public static void setReduceGlass(Context ctx, boolean reduce) {
    prefs(ctx).edit().putBoolean(PREF_REDUCE_GLASS, reduce).apply();
  }

  public static boolean isHapticsEnabled(Context ctx) {
    return prefs(ctx).getBoolean(PREF_HAPTICS, true);
  }

  public static void setHapticsEnabled(Context ctx, boolean enabled) {
    prefs(ctx).edit().putBoolean(PREF_HAPTICS, enabled).apply();
  }

  public static boolean isShowMeter(Context ctx) {
    return prefs(ctx).getBoolean(PREF_SHOW_METER, true);
  }

  public static void setShowMeter(Context ctx, boolean show) {
    prefs(ctx).edit().putBoolean(PREF_SHOW_METER, show).apply();
  }

  public static boolean isReduceMotion(Context ctx) {
    if (prefs(ctx).getBoolean(PREF_REDUCE_MOTION, false)) return true;
    try {
      float scale =
          Settings.Global.getFloat(
              ctx.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1.0f);
      return scale == 0f;
    } catch (Throwable ignored) {
      return false;
    }
  }

  public static void setReduceMotion(Context ctx, boolean reduce) {
    prefs(ctx).edit().putBoolean(PREF_REDUCE_MOTION, reduce).apply();
  }

  public static int getGuideRatio(Context ctx) {
    int idx = prefs(ctx).getInt(PREF_GUIDE_RATIO, 0);
    return (idx >= 0 && idx < RATIO_LABELS.length) ? idx : 0;
  }

  public static void setGuideRatio(Context ctx, int ratioIdx) {
    prefs(ctx).edit().putInt(PREF_GUIDE_RATIO, Math.max(0, Math.min(RATIO_LABELS.length - 1, ratioIdx))).apply();
  }

  public static boolean isCustomJpegCropVerified(Context ctx) {
    return prefs(ctx).getBoolean(PREF_CUSTOM_CROP_VERIFIED, false);
  }

  public static void setCustomJpegCropVerified(Context ctx, boolean verified) {
    prefs(ctx).edit().putBoolean(PREF_CUSTOM_CROP_VERIFIED, verified).apply();
  }

  public static int durationSelect(Context ctx) {
    return isReduceMotion(ctx) ? 0 : SELECT_ANIM_MS;
  }

  public static int durationTray(Context ctx) {
    return isReduceMotion(ctx) ? 0 : TRAY_ANIM_MS;
  }

  public static int durationShutter(Context ctx) {
    return isReduceMotion(ctx) ? 0 : SHUTTER_ANIM_MS;
  }

  public static int dp(Context ctx, int val) {
    return Math.round(val * ctx.getResources().getDisplayMetrics().density);
  }

  public static float dpF(Context ctx, float val) {
    return val * ctx.getResources().getDisplayMetrics().density;
  }

  public static void applyTabular(TextView tv) {
    tv.setFontFeatureSettings("tnum");
  }

  public static void applyMono(TextView tv) {
    tv.setTypeface(Typeface.MONOSPACE);
    tv.setFontFeatureSettings("tnum");
    tv.setLetterSpacing(0.045f);
  }
}
