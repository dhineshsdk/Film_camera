package studio;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;

/**
 * Efficient smoked-charcoal glass material drawables matching Magix Glass.
 * Uses cached static edge highlight, subtle 145-deg sheen, and automatic solid
 * fallback when Reduce Glass or thermal protection requires flat rendering.
 * Zero per-frame blur, zero preview readback, zero allocations in draw().
 */
public final class GlassMaterials {
  private GlassMaterials() {}

  public static Drawable glassPill(Context ctx, int radiusDp, boolean solid) {
    return new GlassDrawable(ctx, GlassTokens.GLASS_FILL, radiusDp, solid, false);
  }

  public static Drawable glassCircle(Context ctx, boolean solid) {
    return new GlassDrawable(ctx, GlassTokens.GLASS_FILL, 18, solid, true);
  }

  public static Drawable glassToolsCapsule(Context ctx, boolean solid) {
    return new GlassDrawable(ctx, GlassTokens.TOOLS_FILL, 25, solid, false);
  }

  public static Drawable glassSheet(Context ctx, boolean solid) {
    return new GlassDrawable(ctx, GlassTokens.SHEET_FILL, GlassTokens.PANEL_RADIUS_DP, solid, false);
  }

  public static Drawable glassCard(Context ctx, boolean solid) {
    return new GlassDrawable(ctx, GlassTokens.CARD_FILL, GlassTokens.CARD_RADIUS_DP, solid, false);
  }

  public static Drawable glassCardSelected(Context ctx, boolean solid) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(solid ? GlassTokens.SOLID_FALLBACK : GlassTokens.CARD_FILL);
    d.setCornerRadius(GlassTokens.dpF(ctx, GlassTokens.CARD_RADIUS_DP));
    d.setStroke(Math.max(2, Math.round(GlassTokens.dpF(ctx, 1.5f))), GlassTokens.ACCENT_WARM);
    return d;
  }

  public static Drawable warmButton(Context ctx, int radiusDp) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(GlassTokens.ACCENT_WARM);
    d.setCornerRadius(GlassTokens.dpF(ctx, radiusDp));
    return d;
  }

  public static Drawable dangerButton(Context ctx, int radiusDp) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(0x28FF564D);
    d.setCornerRadius(GlassTokens.dpF(ctx, radiusDp));
    d.setStroke(Math.max(1, Math.round(GlassTokens.dpF(ctx, 1f))), GlassTokens.ACCENT_RECORD);
    return d;
  }

  public static Drawable activePillHighlight(Context ctx) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(GlassTokens.ACTIVE_PILL_BG);
    d.setCornerRadius(GlassTokens.dpF(ctx, 22));
    d.setStroke(Math.max(1, Math.round(GlassTokens.dpF(ctx, 1f))), 0x28FFFFFF);
    return d;
  }

  public static Drawable glassRipple(Context ctx, Drawable content, int rippleColor) {
    return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, null);
  }

  public static final class GlassDrawable extends Drawable {
    private final float radiusPx;
    private final boolean solid;
    private final boolean oval;
    private final int fillColor;
    private final float strokePx;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint topHighlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF boundsF = new RectF();
    private final RectF rimBoundsF = new RectF();

    GlassDrawable(Context ctx, int fillColor, int radiusDp, boolean solid, boolean oval) {
      this.fillColor = fillColor;
      this.radiusPx = GlassTokens.dpF(ctx, radiusDp);
      this.solid = solid;
      this.oval = oval;
      this.strokePx = Math.max(1f, GlassTokens.dpF(ctx, 1f));

      fillPaint.setStyle(Paint.Style.FILL);
      fillPaint.setColor(solid ? GlassTokens.SOLID_FALLBACK : fillColor);

      sheenPaint.setStyle(Paint.Style.FILL);

      borderPaint.setStyle(Paint.Style.STROKE);
      borderPaint.setStrokeWidth(strokePx);
      borderPaint.setColor(GlassTokens.GLASS_BORDER);

      topHighlightPaint.setStyle(Paint.Style.STROKE);
      topHighlightPaint.setStrokeWidth(strokePx);
      topHighlightPaint.setColor(GlassTokens.GLASS_HIGHLIGHT);
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
      super.onBoundsChange(bounds);
      float inset = strokePx * 0.5f;
      boundsF.set(
          bounds.left + inset,
          bounds.top + inset,
          bounds.right - inset,
          bounds.bottom - inset);
      rimBoundsF.set(
          bounds.left + strokePx,
          bounds.top + strokePx * 0.6f,
          bounds.right - strokePx,
          bounds.bottom - strokePx);
      if (!solid && bounds.width() > 0 && bounds.height() > 0) {
        sheenPaint.setShader(
            new LinearGradient(
                bounds.left,
                bounds.top,
                bounds.left + bounds.width() * 0.72f,
                bounds.top + bounds.height() * 0.72f,
                GlassTokens.GLASS_SHEEN,
                0x00000000,
                Shader.TileMode.CLAMP));
      } else {
        sheenPaint.setShader(null);
      }
    }

    @Override
    public void draw(Canvas canvas) {
      if (oval) {
        float cx = boundsF.centerX();
        float cy = boundsF.centerY();
        float r = Math.min(boundsF.width(), boundsF.height()) * 0.5f;
        canvas.drawCircle(cx, cy, r, fillPaint);
        if (!solid && sheenPaint.getShader() != null) {
          canvas.drawCircle(cx, cy, r, sheenPaint);
        }
        canvas.drawCircle(cx, cy, r, borderPaint);
        canvas.drawArc(
            cx - r,
            cy - r,
            cx + r,
            cy + r,
            -148f,
            116f,
            false,
            topHighlightPaint);
      } else {
        canvas.drawRoundRect(boundsF, radiusPx, radiusPx, fillPaint);
        if (!solid && sheenPaint.getShader() != null) {
          canvas.drawRoundRect(boundsF, radiusPx, radiusPx, sheenPaint);
        }
        canvas.drawRoundRect(boundsF, radiusPx, radiusPx, borderPaint);
        // Subtle top rim highlight matching CSS inset 0 1px 0 #ffffff50
        float pad = Math.min(radiusPx * 0.7f, boundsF.width() * 0.2f);
        canvas.drawLine(
            boundsF.left + pad,
            boundsF.top + strokePx * 0.4f,
            boundsF.right - pad,
            boundsF.top + strokePx * 0.4f,
            topHighlightPaint);
      }
    }

    @Override
    public void setAlpha(int alpha) {
      fillPaint.setAlpha(alpha);
      borderPaint.setAlpha(alpha);
      topHighlightPaint.setAlpha(alpha);
      invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
      fillPaint.setColorFilter(colorFilter);
      borderPaint.setColorFilter(colorFilter);
      topHighlightPaint.setColorFilter(colorFilter);
      invalidateSelf();
    }

    @Override
    public int getOpacity() {
      return PixelFormat.TRANSLUCENT;
    }
  }
}
