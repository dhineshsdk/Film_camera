package studio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/**
 * Lightweight frame-ratio guide & optional 3x3 rule-of-thirds overlay for Photo mode.
 * Draws centered inside the real 3:4 camera gate without resizing SurfaceView or altering RAW.
 * For 3:4, 9:16, and 2.39:1, Hyperion's native cinemaGate also applies to processed JPEG output.
 * For 1:1, 4:5, and 2:3, renders non-destructive composition framing guides.
 */
public final class GlassRatioGuideView extends View {
  private final Paint maskPaint = new Paint();
  private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint gridPaint = new Paint();

  private int ratioIdx = 0; // 0=3:4 (full), 1=1:1, 2=4:5, 3=2:3, 4=9:16, 5=2.39:1
  private boolean showGrid = false;

  public GlassRatioGuideView(Context ctx) {
    super(ctx);
    float d = ctx.getResources().getDisplayMetrics().density;
    maskPaint.setStyle(Paint.Style.FILL);
    maskPaint.setColor(0x9A101112);

    borderPaint.setStyle(Paint.Style.STROKE);
    borderPaint.setStrokeWidth(Math.max(1f, 1f * d));
    borderPaint.setColor(0x55FFFFFF);

    gridPaint.setStyle(Paint.Style.STROKE);
    gridPaint.setStrokeWidth(Math.max(1f, 0.8f * d));
    gridPaint.setColor(0x48FFFFFF);
    setWillNotDraw(false);
  }

  public void setGuide(int ratioIdx, boolean showGrid) {
    if (this.ratioIdx == ratioIdx && this.showGrid == showGrid) return;
    this.ratioIdx = ratioIdx;
    this.showGrid = showGrid;
    invalidate();
  }

  @Override
  protected void onDraw(Canvas canvas) {
    int w = getWidth();
    int h = getHeight();
    if (w <= 0 || h <= 0) return;

    // 3:4 preview region centered inside SurfaceView height
    float gateH = Math.min(h, w * 4f / 3f);
    float gateTop = (h - gateH) * 0.5f;
    float gateBot = gateTop + gateH;

    // Only draw letterbox mask for guide-only ratios (1:1, 4:5, 2:3);
    // 3:4, 9:16, 2.39:1 already crop via MagixFramingOverlayView & VulkanRenderer.
    float left = 0f;
    float top = gateTop;
    float right = w;
    float bottom = gateBot;

    if (ratioIdx == 1 || ratioIdx == 2 || ratioIdx == 3) {
      float wh = GlassTokens.RATIO_WH[ratioIdx];
      float targetH = Math.min(gateH, w / wh);
      float targetW = targetH * wh;
      left = (w - targetW) * 0.5f;
      right = left + targetW;
      top = gateTop + (gateH - targetH) * 0.5f;
      bottom = top + targetH;

      // Top/bottom and left/right matte scrims inside 3:4 gate
      if (top > gateTop) canvas.drawRect(0f, gateTop, w, top, maskPaint);
      if (bottom < gateBot) canvas.drawRect(0f, bottom, w, gateBot, maskPaint);
      if (left > 0f) canvas.drawRect(0f, top, left, bottom, maskPaint);
      if (right < w) canvas.drawRect(right, top, w, bottom, maskPaint);
      canvas.drawRect(left, top, right, bottom, borderPaint);
    } else if (ratioIdx == 4 || ratioIdx == 5) {
      float wh = GlassTokens.RATIO_WH[ratioIdx];
      float targetH = Math.min(gateH, w / wh);
      float targetW = targetH * wh;
      left = (w - targetW) * 0.5f;
      right = left + targetW;
      top = gateTop + (gateH - targetH) * 0.5f;
      bottom = top + targetH;
    }

    if (showGrid) {
      float gw = right - left;
      float gh = bottom - top;
      canvas.drawLine(left + gw / 3f, top, left + gw / 3f, bottom, gridPaint);
      canvas.drawLine(left + 2f * gw / 3f, top, left + 2f * gw / 3f, bottom, gridPaint);
      canvas.drawLine(left, top + gh / 3f, right, top + gh / 3f, gridPaint);
      canvas.drawLine(left, top + 2f * gh / 3f, right, top + 2f * gh / 3f, gridPaint);
    }
  }
}
