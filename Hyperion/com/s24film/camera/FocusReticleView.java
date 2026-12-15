package com.s24film.camera;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.View;
import java.util.Locale;
import studio.GlassTokens;
import studio.StudioTokens;

/**
 * Unified FocusReticleView supporting Magix Glass (rounded 54 dp mint-cyan -> white settle),
 * Studio 8.0 Hybrid (cyan -> warm paper settle), and 7.8 Classic fallback.
 * Preserves 100% of Hyperion's public API and zero allocations inside onDraw().
 */
public class FocusReticleView extends View {
  private static final int LEGACY_BADGE_BG = 0xCC141518;
  private static final int LEGACY_FOCUSED = 0xFF5AE38B;
  private static final int LEGACY_LOCKED = 0xFFF6B93B;
  private static final int LEGACY_SCANNING = 0xFFFFFFFF;
  private static final int LEGACY_TRACK = 0x99FFFFFF;

  private int afState = -1;
  private final RectF badgeRect = new RectF();
  private final RectF glassBoxRect = new RectF();
  private final Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint thinPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final Runnable dimTask = new DimTask(this);
  private final Runnable hideTask = new HideTask(this);

  private float cx = -1f;
  private float cy = -1f;
  private boolean evActive = false;
  private boolean evDragging = false;
  private float evStops = 0f;
  private String cachedEvLabel = "+0.0 EV";
  private boolean locked = false;
  private boolean showing = false;
  private float density = 3f;

  static final class DimTask implements Runnable {
    private final FocusReticleView v;

    DimTask(FocusReticleView v) {
      this.v = v;
    }

    @Override
    public void run() {
      if (v.showing && !v.locked) {
        v.animate().alpha(0.28f).setDuration(220L).start();
      }
    }
  }

  static final class HideTask implements Runnable {
    private final FocusReticleView v;

    HideTask(FocusReticleView v) {
      this.v = v;
    }

    @Override
    public void run() {
      if (v.showing && !v.locked) {
        v.showing = false;
        v.evActive = false;
        v.evDragging = false;
        v.setVisibility(GONE);
      }
    }
  }

  public FocusReticleView(Context context) {
    super(context);
    init();
  }

  public FocusReticleView(Context context, AttributeSet attrs) {
    super(context, attrs);
    init();
  }

  private void init() {
    density = getResources().getDisplayMetrics().density;
    boxPaint.setStyle(Paint.Style.STROKE);
    boxPaint.setStrokeWidth(1.6f * density);
    thinPaint.setStyle(Paint.Style.STROKE);
    thinPaint.setStrokeWidth(1.2f * density);
    fillPaint.setStyle(Paint.Style.FILL);
    textPaint.setTextSize(10.5f * density);
    textPaint.setFakeBoldText(true);
    textPaint.setTextAlign(Paint.Align.CENTER);
    textPaint.setFontFeatureSettings("tnum");
    setVisibility(GONE);
  }

  public boolean isShowing() {
    return showing;
  }

  public void showTap(float x, float y, boolean aeAfLocked) {
    handler.removeCallbacks(dimTask);
    handler.removeCallbacks(hideTask);
    cx = x;
    cy = y;
    locked = aeAfLocked;
    afState = 3; // scanning
    showing = true;
    evActive = false;
    evDragging = false;
    setVisibility(VISIBLE);
    animate().cancel();
    setAlpha(1.0f);
    if (!GlassTokens.isReduceMotion(getContext())) {
      setPivotX(x);
      setPivotY(y);
      setScaleX(1.14f);
      setScaleY(1.14f);
      animate().scaleX(1.0f).scaleY(1.0f).setDuration(120L).start();
    } else {
      setScaleX(1.0f);
      setScaleY(1.0f);
    }
    if (!locked) {
      handler.postDelayed(dimTask, 2400L);
      handler.postDelayed(hideTask, 5200L);
    }
    invalidate();
  }

  public void setAfState(int state, boolean aeAfLocked) {
    this.afState = state;
    this.locked = aeAfLocked;
    if (showing) {
      invalidate();
    }
  }

  public void setEv(float ev, boolean dragging) {
    if (!showing && getWidth() > 0 && getHeight() > 0) {
      cx = getWidth() * 0.5f;
      cy = getHeight() * 0.5f;
      showing = true;
      setVisibility(VISIBLE);
    }
    float clamped = Math.max(-2.5f, Math.min(2.5f, ev));
    if (Math.abs(clamped - evStops) > 0.01f) {
      evStops = clamped;
      cachedEvLabel = String.format(Locale.US, "%+.1f EV", evStops);
    }
    evDragging = dragging;
    evActive = dragging || Math.abs(evStops) > 0.05f;
    handler.removeCallbacks(dimTask);
    handler.removeCallbacks(hideTask);
    animate().cancel();
    setAlpha(1.0f);
    if (!locked && !dragging) {
      handler.postDelayed(dimTask, 2400L);
      handler.postDelayed(hideTask, 5200L);
    }
    invalidate();
  }

  public void hideImmediate() {
    handler.removeCallbacks(dimTask);
    handler.removeCallbacks(hideTask);
    animate().cancel();
    showing = false;
    locked = false;
    evActive = false;
    evDragging = false;
    setVisibility(GONE);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    if (!showing || cx < 0f || cy < 0f) return;

    int uiMode = GlassTokens.getUiMode(getContext());
    boolean settled = (afState == 4 || afState == 2);

    if (uiMode == GlassTokens.UI_MODE_GLASS) {
      drawGlassReticle(canvas, settled);
      return;
    }

    boolean v8 = (uiMode == GlassTokens.UI_MODE_HYBRID_80);
    StudioTokens.Palette p = StudioTokens.active();

    int reticleColor;
    int lockBadgeTextColor;
    int badgeBg;
    int trackColor;

    if (v8) {
      badgeBg = p.bgTray;
      lockBadgeTextColor = p.accentFilm;
      trackColor = 0x88A5ACB8;
      if (evDragging) {
        reticleColor = p.reticleActive;
      } else if (locked || settled) {
        reticleColor = p.reticleSettled;
      } else {
        reticleColor = p.reticleActive;
      }
    } else {
      badgeBg = LEGACY_BADGE_BG;
      lockBadgeTextColor = LEGACY_LOCKED;
      trackColor = LEGACY_TRACK;
      if (locked) reticleColor = LEGACY_LOCKED;
      else reticleColor = settled ? LEGACY_FOCUSED : LEGACY_SCANNING;
    }

    float f = density;
    float half = 32.0f * f;
    float cornerR = 9.0f * f;
    float arm = 13.5f * f;

    float left = cx - half;
    float top = cy - half;
    float right = cx + half;
    float bottom = cy + half;

    boxPaint.setStrokeWidth(1.6f * f);
    boxPaint.setColor(reticleColor);
    canvas.drawLine(left, top, left + arm, top, boxPaint);
    canvas.drawLine(left, top, left, top + arm, boxPaint);
    canvas.drawLine(right, top, right - arm, top, boxPaint);
    canvas.drawLine(right, top, right, top + arm, boxPaint);
    canvas.drawLine(left, bottom, left + arm, bottom, boxPaint);
    canvas.drawLine(left, bottom, left, bottom - arm, boxPaint);
    canvas.drawLine(right, bottom, right - arm, bottom, boxPaint);
    canvas.drawLine(right, bottom, right, bottom - arm, boxPaint);

    thinPaint.setColor(reticleColor);
    float tick = 4.5f * f;
    canvas.drawLine(cx, top, cx, top + tick, thinPaint);
    canvas.drawLine(cx, bottom, cx, bottom - tick, thinPaint);
    canvas.drawLine(left, cy, left + tick, cy, thinPaint);
    canvas.drawLine(right, cy, right - tick, cy, thinPaint);

    float cr = 7.5f * f;
    canvas.drawCircle(cx, cy, cr, thinPaint);
    canvas.drawLine(cx - cr, cy, cx + cr, cy, thinPaint);
    if (v8) {
      canvas.drawLine(cx, cy - cr, cx, cy + cr, thinPaint);
    }

    drawLockAndEvTrack(canvas, f, left, top, right, bottom, cornerR, cr, reticleColor, lockBadgeTextColor, badgeBg, trackColor, v8);
  }

  private void drawGlassReticle(Canvas canvas, boolean settled) {
    float f = density;
    float half = 27.0f * f; // exact 54 dp rounded square per prototype.html
    float radius = 14.0f * f;
    int col =
        (evDragging || (!locked && !settled))
            ? GlassTokens.ACCENT_FOCUS
            : 0xFFFFFFFF;

    float left = cx - half;
    float top = cy - half;
    float right = cx + half;
    float bottom = cy + half;

    boxPaint.setStrokeWidth(1.4f * f);
    boxPaint.setColor(col);
    glassBoxRect.set(left, top, right, bottom);
    canvas.drawRoundRect(glassBoxRect, radius, radius, boxPaint);

    if (evActive || locked) {
      drawLockAndEvTrack(
          canvas,
          f,
          left,
          top,
          right,
          bottom,
          9f * f,
          7.5f * f,
          col,
          GlassTokens.ACCENT_WARM,
          GlassTokens.SHEET_FILL,
          0x66FFFFFF,
          true);
    }
  }

  private void drawLockAndEvTrack(
      Canvas canvas,
      float f,
      float left,
      float top,
      float right,
      float bottom,
      float cornerR,
      float cr,
      int reticleColor,
      int lockBadgeTextColor,
      int badgeBg,
      int trackColor,
      boolean useAccentEv) {
    if (locked) {
      float bw = textPaint.measureText("AE/AF LOCK") + 16f * f;
      float bh = 18f * f;
      float pad = 10f * f;
      float by = (top - pad) - bh;
      if (by < 16f * f) by = bottom + pad;
      badgeRect.set(cx - bw * 0.5f, by, cx + bw * 0.5f, by + bh);
      fillPaint.setColor(badgeBg);
      canvas.drawRoundRect(badgeRect, cornerR, cornerR, fillPaint);
      textPaint.setColor(lockBadgeTextColor);
      canvas.drawText("AE/AF LOCK", cx, by + bh * 0.72f, textPaint);
    }

    float trackX = cx > (getWidth() - 72f * f) ? (left - 18f * f) : (right + 18f * f);
    float trackHalf = 50f * f;
    float trackTop = cy - trackHalf;
    float trackBot = cy + trackHalf;

    int evAccent =
        useAccentEv
            ? (evDragging || evActive ? GlassTokens.ACCENT_FOCUS : 0xFFFFFFFF)
            : reticleColor;
    thinPaint.setColor(evActive ? evAccent : trackColor);
    canvas.drawLine(trackX, trackTop, trackX, trackBot, thinPaint);
    float zTick = 4f * f;
    canvas.drawLine(trackX - zTick, cy, trackX + zTick, cy, thinPaint);

    float knobY = cy + ((-evStops / 2.5f) * trackHalf);
    fillPaint.setColor(evActive ? evAccent : LEGACY_SCANNING);
    canvas.drawCircle(trackX, knobY, 5.2f * f, fillPaint);

    if (evActive) {
      float ew = textPaint.measureText(cachedEvLabel) + 12f * f;
      float eh = 17f * f;
      float ey = bottom + 10f * f;
      badgeRect.set(cx - ew * 0.5f, ey, cx + ew * 0.5f, ey + eh);
      fillPaint.setColor(badgeBg);
      canvas.drawRoundRect(badgeRect, cr, cr, fillPaint);
      textPaint.setColor(evAccent);
      canvas.drawText(cachedEvLabel, cx, ey + eh * 0.72f, textPaint);
    }
  }
}
