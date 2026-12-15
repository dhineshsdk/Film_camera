package studio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * Custom Magix Glass ruler slider: 9 dp hairline tick marks, neutral tick cue,
 * and 3 x 30 dp warm amber (#FFCD81) thumb bar with 48 dp touch height.
 * Zero allocations inside onDraw().
 */
public final class GlassRulerSeekBar extends View {
  public interface OnValueChangeListener {
    void onValueChanged(float value, boolean dragging);
  }

  private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint centerTickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF thumbRect = new RectF();

  private float min = -2.5f;
  private float max = 2.5f;
  private float step = 0.1f;
  private float neutral = 0f;
  private float value = 0f;
  private boolean dragging = false;
  private boolean pendingDispatch = false;
  private OnValueChangeListener listener;

  private final float tickStepPx;
  private final float tickHalfH;
  private final float centerHalfH;
  private final float thumbHalfW;
  private final float thumbHalfH;
  private final float thumbRadius;

  public GlassRulerSeekBar(Context ctx) {
    super(ctx);
    float d = ctx.getResources().getDisplayMetrics().density;
    tickStepPx = 9f * d;
    tickHalfH = 4f * d;
    centerHalfH = 7f * d;
    thumbHalfW = 1.6f * d;
    thumbHalfH = 15f * d;
    thumbRadius = 2.5f * d;

    tickPaint.setStyle(Paint.Style.STROKE);
    tickPaint.setStrokeWidth(Math.max(1f, 1f * d));
    tickPaint.setColor(0x55FFFFFF);

    centerTickPaint.setStyle(Paint.Style.STROKE);
    centerTickPaint.setStrokeWidth(Math.max(1.5f, 1.4f * d));
    centerTickPaint.setColor(0x99FFFFFF);

    thumbPaint.setStyle(Paint.Style.FILL);
    thumbPaint.setColor(GlassTokens.ACCENT_WARM);

    setClickable(true);
  }

  public void configure(float min, float max, float step, float neutral, float initial) {
    this.min = min;
    this.max = max;
    this.step = step;
    this.neutral = neutral;
    this.value = clampSnap(initial);
    invalidate();
  }

  public void setValue(float val) {
    float next = clampSnap(val);
    if (Math.abs(next - value) > 0.0001f) {
      value = next;
      invalidate();
    }
  }

  public float getValue() {
    return value;
  }

  public void setOnValueChangeListener(OnValueChangeListener l) {
    this.listener = l;
  }

  @Override
  protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
    int w = MeasureSpec.getSize(widthMeasureSpec);
    int h = GlassTokens.dp(getContext(), GlassTokens.MIN_TOUCH_DP);
    setMeasuredDimension(w, h);
  }

  private float clampSnap(float raw) {
    float c = Math.max(min, Math.min(max, raw));
    if (step > 0f) {
      c = Math.round((c - min) / step) * step + min;
      c = Math.max(min, Math.min(max, c));
    }
    return c;
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    int w = getWidth();
    if (w <= 0) return false;
    float pad = GlassTokens.dpF(getContext(), 10f);
    float span = Math.max(1f, w - pad * 2f);
    int act = e.getActionMasked();

    if (act == MotionEvent.ACTION_DOWN) {
      dragging = true;
      getParent().requestDisallowInterceptTouchEvent(true);
      updateFromX(e.getX(), pad, span, true);
      return true;
    } else if (act == MotionEvent.ACTION_MOVE) {
      updateFromX(e.getX(), pad, span, true);
      return true;
    } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
      dragging = false;
      getParent().requestDisallowInterceptTouchEvent(false);
      updateFromX(e.getX(), pad, span, false);
      return true;
    }
    return super.onTouchEvent(e);
  }

  private void updateFromX(float x, float pad, float span, boolean isDrag) {
    float t = Math.max(0f, Math.min(1f, (x - pad) / span));
    float next = clampSnap(min + t * (max - min));
    boolean crossedNeutral =
        Math.abs(next - neutral) < (step * 0.51f) && Math.abs(value - neutral) >= (step * 0.51f);
    boolean changed = Math.abs(next - value) > (step * 0.2f);
    value = next;
    invalidate();
    if (crossedNeutral) {
      GlassHaptics.dialTick(this);
    }
    if (listener != null && (changed || !isDrag)) {
      if (!isDrag) {
        listener.onValueChanged(value, false);
      } else if (!pendingDispatch) {
        pendingDispatch = true;
        postOnAnimation(
            () -> {
              pendingDispatch = false;
              if (listener != null) listener.onValueChanged(value, dragging);
            });
      }
    }
  }

  @Override
  protected void onDraw(Canvas canvas) {
    int w = getWidth();
    int h = getHeight();
    if (w <= 0 || h <= 0) return;
    float pad = GlassTokens.dpF(getContext(), 10f);
    float span = Math.max(1f, w - pad * 2f);
    float cy = h * 0.5f;

    for (float x = pad; x <= w - pad + 0.5f; x += tickStepPx) {
      canvas.drawLine(x, cy - tickHalfH, x, cy + tickHalfH, tickPaint);
    }

    if (neutral >= min && neutral <= max && max > min) {
      float nt = (neutral - min) / (max - min);
      float nx = pad + nt * span;
      canvas.drawLine(nx, cy - centerHalfH, nx, cy + centerHalfH, centerTickPaint);
    }

    float t = max > min ? (value - min) / (max - min) : 0.5f;
    float tx = pad + Math.max(0f, Math.min(1f, t)) * span;
    thumbRect.set(tx - thumbHalfW, cy - thumbHalfH, tx + thumbHalfW, cy + thumbHalfH);
    canvas.drawRoundRect(thumbRect, thumbRadius, thumbRadius, thumbPaint);
  }
}
