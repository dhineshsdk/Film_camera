package studio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Single custom vector icon family for Magix Studio 8.0.
 * Zero per-draw allocations; crisp 1.75 dp rounded strokes.
 */
public final class StudioIcons {
  public static final int GEAR = 0;
  public static final int FLASH = 1;
  public static final int TIMER = 2;
  public static final int CLEAN_EYE = 3;
  public static final int ADJUST = 4;
  public static final int TOOLS = 5;
  public static final int OPTICS = 6;
  public static final int FLIP = 7;
  public static final int STAR_OUTLINE = 8;
  public static final int STAR_FILLED = 9;
  public static final int COMPARE = 10;
  public static final int INFO = 11;
  public static final int SEARCH = 12;
  public static final int CLOSE = 13;
  public static final int CHECK = 14;
  public static final int CHEVRON_DOWN = 15;
  public static final int LOCK = 16;

  private StudioIcons() {}

  public static Drawable icon(Context ctx, int kind, int sizeDp, int color) {
    return new VectorDrawable(ctx, kind, sizeDp, color);
  }

  public static final class VectorDrawable extends Drawable {
    private final int kind;
    private final int sizePx;
    private final Paint stroke;
    private final Paint fill;
    private final Path path = new Path();
    private final RectF rf = new RectF();
    private int color;

    VectorDrawable(Context ctx, int kind, int sizeDp, int color) {
      this.kind = kind;
      this.sizePx = StudioTokens.dp(ctx, sizeDp);
      this.color = color;
      this.stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
      this.stroke.setStyle(Paint.Style.STROKE);
      this.stroke.setStrokeCap(Paint.Cap.ROUND);
      this.stroke.setStrokeJoin(Paint.Join.ROUND);
      this.stroke.setStrokeWidth(StudioTokens.dpF(ctx, 1.7f));
      this.stroke.setColor(color);
      this.fill = new Paint(Paint.ANTI_ALIAS_FLAG);
      this.fill.setStyle(Paint.Style.FILL);
      this.fill.setColor(color);
    }

    public void setTintColor(int newColor) {
      if (this.color != newColor) {
        this.color = newColor;
        this.stroke.setColor(newColor);
        this.fill.setColor(newColor);
        invalidateSelf();
      }
    }

    @Override
    public int getIntrinsicWidth() {
      return sizePx;
    }

    @Override
    public int getIntrinsicHeight() {
      return sizePx;
    }

    @Override
    public void draw(Canvas c) {
      Rect b = getBounds();
      float w = b.width() > 0 ? b.width() : sizePx;
      float h = b.height() > 0 ? b.height() : sizePx;
      float s = Math.min(w, h) / 24f;
      float ox = b.left + (w - 24f * s) * 0.5f;
      float oy = b.top + (h - 24f * s) * 0.5f;

      c.save();
      c.translate(ox, oy);
      path.reset();

      switch (kind) {
        case GEAR: {
          c.drawCircle(12f * s, 12f * s, 3.2f * s, stroke);
          c.drawCircle(12f * s, 12f * s, 7.3f * s, stroke);
          for (int i = 0; i < 8; i++) {
            double ang = i * Math.PI / 4.0;
            float cos = (float) Math.cos(ang);
            float sin = (float) Math.sin(ang);
            c.drawLine(
                (12f + 7.4f * cos) * s,
                (12f + 7.4f * sin) * s,
                (12f + 9.8f * cos) * s,
                (12f + 9.8f * sin) * s,
                stroke);
          }
          break;
        }
        case FLASH: {
          path.moveTo(13.5f * s, 2.5f * s);
          path.lineTo(4.5f * s, 13.5f * s);
          path.lineTo(11.8f * s, 13.5f * s);
          path.lineTo(10.5f * s, 21.5f * s);
          path.lineTo(19.5f * s, 10.5f * s);
          path.lineTo(12.2f * s, 10.5f * s);
          path.close();
          c.drawPath(path, stroke);
          break;
        }
        case TIMER: {
          c.drawCircle(12f * s, 13.2f * s, 7.6f * s, stroke);
          c.drawLine(9.5f * s, 2.8f * s, 14.5f * s, 2.8f * s, stroke);
          c.drawLine(12f * s, 2.8f * s, 12f * s, 5.4f * s, stroke);
          c.drawLine(12f * s, 9.2f * s, 12f * s, 13.2f * s, stroke);
          c.drawLine(12f * s, 13.2f * s, 15.2f * s, 15.0f * s, stroke);
          break;
        }
        case CLEAN_EYE: {
          path.moveTo(2.5f * s, 12f * s);
          path.quadTo(12f * s, 4.5f * s, 21.5f * s, 12f * s);
          path.quadTo(12f * s, 19.5f * s, 2.5f * s, 12f * s);
          c.drawPath(path, stroke);
          c.drawCircle(12f * s, 12f * s, 2.8f * s, stroke);
          break;
        }
        case ADJUST: {
          c.drawLine(4f * s, 7.5f * s, 20f * s, 7.5f * s, stroke);
          c.drawLine(4f * s, 16.5f * s, 20f * s, 16.5f * s, stroke);
          c.drawCircle(9f * s, 7.5f * s, 2.3f * s, fill);
          c.drawCircle(15f * s, 16.5f * s, 2.3f * s, fill);
          break;
        }
        case TOOLS: {
          float r = 1.6f * s;
          rf.set(3.5f * s, 3.5f * s, 10.2f * s, 10.2f * s);
          c.drawRoundRect(rf, r, r, stroke);
          rf.set(13.8f * s, 3.5f * s, 20.5f * s, 10.2f * s);
          c.drawRoundRect(rf, r, r, stroke);
          rf.set(3.5f * s, 13.8f * s, 10.2f * s, 20.5f * s);
          c.drawRoundRect(rf, r, r, stroke);
          rf.set(13.8f * s, 13.8f * s, 20.5f * s, 20.5f * s);
          c.drawRoundRect(rf, r, r, stroke);
          break;
        }
        case OPTICS: {
          c.drawCircle(12f * s, 12f * s, 8.2f * s, stroke);
          c.drawCircle(12f * s, 12f * s, 3.6f * s, stroke);
          c.drawLine(12f * s, 3.8f * s, 15.2f * s, 10.2f * s, stroke);
          c.drawLine(19.8f * s, 14.2f * s, 12.6f * s, 15.5f * s, stroke);
          c.drawLine(4.8f * s, 13.8f * s, 9.2f * s, 9.0f * s, stroke);
          break;
        }
        case FLIP: {
          rf.set(4.2f * s, 4.2f * s, 19.8f * s, 19.8f * s);
          c.drawArc(rf, -145f, 125f, false, stroke);
          c.drawArc(rf, 35f, 125f, false, stroke);
          // top-right arrow
          path.moveTo(16.2f * s, 4.5f * s);
          path.lineTo(19.6f * s, 6.2f * s);
          path.lineTo(17.5f * s, 9.2f * s);
          // bottom-left arrow
          path.moveTo(7.8f * s, 19.5f * s);
          path.lineTo(4.4f * s, 17.8f * s);
          path.lineTo(6.5f * s, 14.8f * s);
          c.drawPath(path, stroke);
          break;
        }
        case STAR_OUTLINE:
        case STAR_FILLED: {
          for (int i = 0; i < 10; i++) {
            float rad = (i % 2 == 0) ? 8.8f : 3.9f;
            double ang = -Math.PI / 2.0 + i * Math.PI / 5.0;
            float px = (12f + (float) Math.cos(ang) * rad) * s;
            float py = (12.4f + (float) Math.sin(ang) * rad) * s;
            if (i == 0) path.moveTo(px, py);
            else path.lineTo(px, py);
          }
          path.close();
          c.drawPath(path, kind == STAR_FILLED ? fill : stroke);
          break;
        }
        case COMPARE: {
          rf.set(3.5f * s, 5f * s, 20.5f * s, 19f * s);
          c.drawRoundRect(rf, 2f * s, 2f * s, stroke);
          c.drawLine(12f * s, 3f * s, 12f * s, 21f * s, stroke);
          break;
        }
        case INFO: {
          c.drawCircle(12f * s, 12f * s, 8.2f * s, stroke);
          c.drawLine(12f * s, 11f * s, 12f * s, 16.2f * s, stroke);
          c.drawCircle(12f * s, 7.8f * s, 1.0f * s, fill);
          break;
        }
        case SEARCH: {
          c.drawCircle(10.5f * s, 10.5f * s, 6.2f * s, stroke);
          c.drawLine(15.2f * s, 15.2f * s, 20f * s, 20f * s, stroke);
          break;
        }
        case CLOSE: {
          c.drawLine(6f * s, 6f * s, 18f * s, 18f * s, stroke);
          c.drawLine(18f * s, 6f * s, 6f * s, 18f * s, stroke);
          break;
        }
        case CHECK: {
          path.moveTo(5.2f * s, 12.5f * s);
          path.lineTo(9.8f * s, 17f * s);
          path.lineTo(18.8f * s, 7.2f * s);
          c.drawPath(path, stroke);
          break;
        }
        case CHEVRON_DOWN: {
          path.moveTo(6.5f * s, 9.2f * s);
          path.lineTo(12f * s, 14.8f * s);
          path.lineTo(17.5f * s, 9.2f * s);
          c.drawPath(path, stroke);
          break;
        }
        case LOCK: {
          rf.set(5.5f * s, 10.5f * s, 18.5f * s, 19.5f * s);
          c.drawRoundRect(rf, 2f * s, 2f * s, stroke);
          rf.set(8.2f * s, 4.5f * s, 15.8f * s, 13f * s);
          c.drawArc(rf, 180f, 180f, false, stroke);
          break;
        }
      }
      c.restore();
    }

    @Override
    public void setAlpha(int alpha) {
      stroke.setAlpha(alpha);
      fill.setAlpha(alpha);
      invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
      stroke.setColorFilter(colorFilter);
      fill.setColorFilter(colorFilter);
      invalidateSelf();
    }

    @Override
    public int getOpacity() {
      return PixelFormat.TRANSLUCENT;
    }
  }
}
