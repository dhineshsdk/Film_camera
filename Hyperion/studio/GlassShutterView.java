package studio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

/**
 * Magix Glass 80 dp shutter button: 2 dp white outer ring over subtle glass fill,
 * 66 dp warm-cream (#FFFAF2) center circle, 90 ms press response, and Cinema/Recording states.
 * Zero idle animations; mint-cyan progress arc shown only while capture is active/saving.
 */
public final class GlassShutterView extends View {
  private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF arcRect = new RectF();
  private final RectF stopSquareRect = new RectF();

  private boolean pressedDown = false;
  private boolean pending = false;
  private boolean ready = true;
  private boolean cinemaMode = false;
  private boolean recording = false;
  private long pendingStartMs = 0L;
  private float coreRadiusPx;
  private float stopHalfPx;
  private float stopRadiusPx;

  public GlassShutterView(Context ctx) {
    super(ctx);
    float d = ctx.getResources().getDisplayMetrics().density;
    coreRadiusPx = 33f * d;
    stopHalfPx = 15f * d;
    stopRadiusPx = 7f * d;

    fillPaint.setStyle(Paint.Style.FILL);
    fillPaint.setColor(GlassTokens.SHUTTER_FILL);

    ringPaint.setStyle(Paint.Style.STROKE);
    ringPaint.setStrokeWidth(2f * d);
    ringPaint.setColor(GlassTokens.SHUTTER_RING);

    corePaint.setStyle(Paint.Style.FILL);
    corePaint.setColor(GlassTokens.SHUTTER_CORE);

    progressPaint.setStyle(Paint.Style.STROKE);
    progressPaint.setStrokeCap(Paint.Cap.ROUND);
    progressPaint.setStrokeWidth(3.2f * d);
    progressPaint.setColor(GlassTokens.ACCENT_FOCUS);

    setClickable(true);
    setContentDescription("Shutter");
  }

  public void setState(boolean pending, boolean ready, boolean cinemaMode, boolean recording) {
    if (this.pending == pending
        && this.ready == ready
        && this.cinemaMode == cinemaMode
        && this.recording == recording) {
      return;
    }
    boolean startedPending = pending && !this.pending;
    this.pending = pending;
    this.ready = ready;
    this.cinemaMode = cinemaMode;
    this.recording = recording;
    if (startedPending) {
      pendingStartMs = SystemClock.uptimeMillis();
    }
    corePaint.setColor(
        (cinemaMode || recording) ? GlassTokens.ACCENT_RECORD : GlassTokens.SHUTTER_CORE);
    setAlpha(ready ? 1.0f : 0.48f);
    setContentDescription(recording ? "Stop recording" : (cinemaMode ? "Record" : "Shutter"));
    invalidate();
  }

  @Override
  protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
    int size = GlassTokens.dp(getContext(), GlassTokens.SHUTTER_OUTER_DP);
    setMeasuredDimension(size, size);
  }

  @Override
  public boolean onTouchEvent(MotionEvent event) {
    int a = event.getActionMasked();
    if (a == MotionEvent.ACTION_DOWN) {
      pressedDown = true;
      int dur = GlassTokens.durationShutter(getContext());
      if (dur > 0) {
        animate().cancel();
        animate().scaleX(0.93f).scaleY(0.93f).setDuration(dur).start();
      }
      invalidate();
    } else if (a == MotionEvent.ACTION_UP
        || a == MotionEvent.ACTION_CANCEL
        || a == MotionEvent.ACTION_OUTSIDE) {
      if (pressedDown) {
        pressedDown = false;
        int dur = GlassTokens.durationShutter(getContext());
        if (dur > 0) {
          animate().cancel();
          animate().scaleX(1.0f).scaleY(1.0f).setDuration(dur).start();
        }
        invalidate();
      }
    }
    return super.onTouchEvent(event);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    float cx = getWidth() * 0.5f;
    float cy = getHeight() * 0.5f;
    float pad = ringPaint.getStrokeWidth() * 0.6f;
    float outerR = Math.min(cx, cy) - pad;

    canvas.drawCircle(cx, cy, outerR, fillPaint);
    canvas.drawCircle(cx, cy, outerR, ringPaint);

    if (recording) {
      stopSquareRect.set(cx - stopHalfPx, cy - stopHalfPx, cx + stopHalfPx, cy + stopHalfPx);
      canvas.drawRoundRect(stopSquareRect, stopRadiusPx, stopRadiusPx, corePaint);
    } else {
      float r = Math.min(coreRadiusPx, outerR * 0.84f) * ((pressedDown || pending) ? 0.90f : 1.0f);
      canvas.drawCircle(cx, cy, r, corePaint);
    }

    if (pending && !recording) {
      float elapsed = (SystemClock.uptimeMillis() - pendingStartMs) % 1100L;
      float startAngle = -90f + (elapsed / 1100f) * 360f;
      arcRect.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR);
      canvas.drawArc(arcRect, startAngle, 200f, false, progressPaint);
      if (!GlassTokens.isReduceMotion(getContext())) {
        postInvalidateOnAnimation();
      }
    }
  }
}
