package studio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

/**
 * Custom zero-allocation Hybrid shutter control (80 dp visual ring, >= 48 dp touch target).
 * Idle: warm amber ring + warm paper core.
 * Pending/saving: depressed core + deterministic cyan progress arc (zero idle animation loops).
 */
public final class ShutterButtonView extends View {
  private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint innerGapPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF arcBounds = new RectF();

  private boolean pressedDown = false;
  private boolean pending = false;
  private boolean ready = true;
  private float sweepDeg = 210f;
  private long pendingStartMs = 0L;

  public ShutterButtonView(Context ctx) {
    super(ctx);
    StudioTokens.Palette p = StudioTokens.active();
    ringPaint.setStyle(Paint.Style.STROKE);
    ringPaint.setStrokeWidth(StudioTokens.dpF(ctx, 2.8f));
    ringPaint.setColor(p.shutterRing);

    innerGapPaint.setStyle(Paint.Style.FILL);
    innerGapPaint.setColor(p.bgSurface);

    corePaint.setStyle(Paint.Style.FILL);
    corePaint.setColor(p.shutterCore);

    progressPaint.setStyle(Paint.Style.STROKE);
    progressPaint.setStrokeCap(Paint.Cap.ROUND);
    progressPaint.setStrokeWidth(StudioTokens.dpF(ctx, 3.4f));
    progressPaint.setColor(p.shutterProgress);

    setClickable(true);
    setContentDescription("Shutter");
  }

  public void setState(boolean pending, boolean ready) {
    if (this.pending == pending && this.ready == ready) return;
    boolean startedPending = pending && !this.pending;
    this.pending = pending;
    this.ready = ready;
    if (startedPending) {
      pendingStartMs = SystemClock.uptimeMillis();
    }
    setAlpha(ready ? 1.0f : 0.48f);
    invalidate();
  }

  @Override
  protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
    int size = StudioTokens.dp(getContext(), StudioTokens.SHUTTER_OUTER_DP);
    setMeasuredDimension(size, size);
  }

  @Override
  public boolean onTouchEvent(MotionEvent event) {
    int a = event.getActionMasked();
    if (a == MotionEvent.ACTION_DOWN) {
      pressedDown = true;
      invalidate();
    } else if (a == MotionEvent.ACTION_UP
        || a == MotionEvent.ACTION_CANCEL
        || a == MotionEvent.ACTION_OUTSIDE) {
      if (pressedDown) {
        pressedDown = false;
        invalidate();
      }
    }
    return super.onTouchEvent(event);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    float w = getWidth();
    float h = getHeight();
    float cx = w * 0.5f;
    float cy = h * 0.5f;
    float pad = ringPaint.getStrokeWidth() * 0.65f;
    float outerR = Math.min(cx, cy) - pad;

    canvas.drawCircle(cx, cy, outerR, innerGapPaint);
    canvas.drawCircle(cx, cy, outerR, ringPaint);

    float coreScale = (pressedDown || pending) ? 0.66f : 0.76f;
    canvas.drawCircle(cx, cy, outerR * coreScale, corePaint);

    if (pending) {
      float elapsed = (SystemClock.uptimeMillis() - pendingStartMs) % 1200L;
      float startAngle = -90f + (elapsed / 1200f) * 360f;
      arcBounds.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR);
      canvas.drawArc(arcBounds, startAngle, sweepDeg, false, progressPaint);
      if (!StudioTokens.isReducedMotion(getContext())) {
        postInvalidateOnAnimation();
      }
    }
  }
}
