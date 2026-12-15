package studio;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.provider.Settings;
import android.widget.TextView;

/**
 * Approved Magix Studio 8.0 Hybrid design tokens, plus preserved Atelier and Neon palettes
 * for future theme switching without layout changes.
 */
public final class StudioTokens {
  public static final String PREFS_STUDIO = "studio_ui";
  public static final String PREF_V8_ENABLED = "v8_finder_enabled";
  public static final String PREF_LEFT_HANDED = "v8_left_handed";
  public static final String PREF_CLEAN_MODE = "v8_clean_mode";
  public static final String PREF_AUTO_FADE = "v8_auto_fade";
  public static final String PREF_PIN = "pin";
  public static final String PREF_STATS = "stats";

  public static final int MIN_TOUCH_DP = 48;
  public static final int SHUTTER_OUTER_DP = 80;
  public static final int TRAY_HEIGHT_DP = 216;

  public static final class Palette {
    public final String id;
    public final int bgApp;
    public final int bgSurface;
    public final int bgElevated;
    public final int bgTray;
    public final int bgScrim;
    public final int borderHairline;
    public final int textPrimary;
    public final int textSecondary;
    public final int textMuted;
    public final int accentFilm;
    public final int accentMeasure;
    public final int accentOnDark;
    public final int reticleActive;
    public final int reticleSettled;
    public final int shutterRing;
    public final int shutterCore;
    public final int shutterProgress;
    public final int danger;
    public final int ripple;

    Palette(
        String id,
        int bgApp,
        int bgSurface,
        int bgElevated,
        int bgTray,
        int bgScrim,
        int borderHairline,
        int textPrimary,
        int textSecondary,
        int textMuted,
        int accentFilm,
        int accentMeasure,
        int accentOnDark,
        int reticleActive,
        int reticleSettled,
        int shutterRing,
        int shutterCore,
        int shutterProgress,
        int danger,
        int ripple) {
      this.id = id;
      this.bgApp = bgApp;
      this.bgSurface = bgSurface;
      this.bgElevated = bgElevated;
      this.bgTray = bgTray;
      this.bgScrim = bgScrim;
      this.borderHairline = borderHairline;
      this.textPrimary = textPrimary;
      this.textSecondary = textSecondary;
      this.textMuted = textMuted;
      this.accentFilm = accentFilm;
      this.accentMeasure = accentMeasure;
      this.accentOnDark = accentOnDark;
      this.reticleActive = reticleActive;
      this.reticleSettled = reticleSettled;
      this.shutterRing = shutterRing;
      this.shutterCore = shutterCore;
      this.shutterProgress = shutterProgress;
      this.danger = danger;
      this.ripple = ripple;
    }
  }

  public static final Palette HYBRID =
      new Palette(
          "hybrid",
          0xFF0F1114,
          0xFF181B20,
          0xFF21252C,
          0xFA12151A,
          0xB8090B0E,
          0xFF2D323B,
          0xFFF5F1E9,
          0xFFA5ACB8,
          0xFF6E7684,
          0xFFF0B74A,
          0xFF52DCE2,
          0xFF141518,
          0xFF52DCE2,
          0xFFF5F1E9,
          0xFFF0B74A,
          0xFFF5F1E9,
          0xFF52DCE2,
          0xFFEB4343,
          0x2EFFFFFF);

  public static final Palette ATELIER =
      new Palette(
          "atelier",
          0xFF111214,
          0xFF1A1B1E,
          0xFF23252A,
          0xFA141518,
          0xB80A0B0D,
          0xFF34363D,
          0xFFF5F1E9,
          0xFFB3AEA4,
          0xFF7D7970,
          0xFFE8B04B,
          0xFFE8B04B,
          0xFF151619,
          0xFFE8B04B,
          0xFFF5F1E9,
          0xFFD6D0C4,
          0xFFF5F1E9,
          0xFFE8B04B,
          0xFFD94343,
          0x2EFFFFFF);

  public static final Palette NEON =
      new Palette(
          "neon",
          0xFF06070A,
          0xFF0E1117,
          0xFF151A22,
          0xFA090C11,
          0xC4030406,
          0xFF1E2632,
          0xFFF1F6FA,
          0xFF9AA8B8,
          0xFF627080,
          0xFF2EE6C5,
          0xFF2EE6C5,
          0xFF061412,
          0xFF2EE6C5,
          0xFFF1F6FA,
          0xFF2EE6C5,
          0xFFF1F6FA,
          0xFF2EE6C5,
          0xFFFF3B47,
          0x332EE6C5);

  /** Active theme palette for Milestone 1 (Hybrid). */
  public static Palette active() {
    return HYBRID;
  }

  private StudioTokens() {}

  public static SharedPreferences prefs(Context ctx) {
    return ctx.getSharedPreferences(PREFS_STUDIO, 0);
  }

  public static boolean isV8Enabled(Context ctx) {
    return prefs(ctx).getBoolean(PREF_V8_ENABLED, true);
  }

  public static void setV8Enabled(Context ctx, boolean enabled) {
    prefs(ctx).edit().putBoolean(PREF_V8_ENABLED, enabled).commit();
  }

  public static boolean isLeftHanded(Context ctx) {
    return prefs(ctx).getBoolean(PREF_LEFT_HANDED, false);
  }

  public static void setLeftHanded(Context ctx, boolean leftHanded) {
    prefs(ctx).edit().putBoolean(PREF_LEFT_HANDED, leftHanded).apply();
  }

  public static boolean isCleanMode(Context ctx) {
    return prefs(ctx).getBoolean(PREF_CLEAN_MODE, false);
  }

  public static void setCleanMode(Context ctx, boolean clean) {
    prefs(ctx).edit().putBoolean(PREF_CLEAN_MODE, clean).apply();
  }

  public static boolean isAutoFadeEnabled(Context ctx) {
    return prefs(ctx).getBoolean(PREF_AUTO_FADE, true);
  }

  public static void setAutoFadeEnabled(Context ctx, boolean autoFade) {
    prefs(ctx).edit().putBoolean(PREF_AUTO_FADE, autoFade).apply();
  }

  public static int getPin(Context ctx) {
    return prefs(ctx).getInt(PREF_PIN, 0);
  }

  public static void setPin(Context ctx, int pin) {
    prefs(ctx).edit().putInt(PREF_PIN, pin).apply();
  }

  public static boolean isStatsEnabled(Context ctx) {
    return prefs(ctx).getBoolean(PREF_STATS, false);
  }

  public static void setStatsEnabled(Context ctx, boolean enabled) {
    prefs(ctx).edit().putBoolean(PREF_STATS, enabled).apply();
  }

  public static boolean isReducedMotion(Context ctx) {
    try {
      float scale =
          Settings.Global.getFloat(
              ctx.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1.0f);
      return scale == 0f;
    } catch (Throwable ignored) {
      return false;
    }
  }

  public static int dp(Context ctx, int value) {
    return Math.round(value * ctx.getResources().getDisplayMetrics().density);
  }

  public static float dpF(Context ctx, float value) {
    return value * ctx.getResources().getDisplayMetrics().density;
  }

  public static GradientDrawable rect(Context ctx, int bg, int radiusDp, int borderColor, float strokeDp) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(bg);
    d.setCornerRadius(dpF(ctx, radiusDp));
    if (strokeDp > 0f) {
      d.setStroke(Math.max(1, Math.round(dpF(ctx, strokeDp))), borderColor);
    }
    return d;
  }

  public static Drawable rippleRect(
      Context ctx, int bg, int radiusDp, int borderColor, float strokeDp) {
    GradientDrawable content = rect(ctx, bg, radiusDp, borderColor, strokeDp);
    return new RippleDrawable(ColorStateList.valueOf(active().ripple), content, null);
  }

  public static void applyTabular(TextView tv) {
    tv.setFontFeatureSettings("tnum");
  }
}
