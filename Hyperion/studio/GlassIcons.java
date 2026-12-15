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
 * Lucide-aligned outline vector icon family for Magix Glass (1.65 dp rounded stroke).
 * Zero allocations during draw().
 */
public final class GlassIcons {
  public static final int SETTINGS_2 = 0;
  public static final int SLIDERS_HORIZONTAL = 1;
  public static final int CHEVRON_DOWN = 2;
  public static final int CHEVRON_LEFT = 3;
  public static final int CHEVRON_RIGHT = 4;
  public static final int APERTURE = 5;
  public static final int SUN = 6;
  public static final int MAXIMIZE = 7;
  public static final int MINIMIZE_2 = 8;
  public static final int FLASK_CONICAL = 9;
  public static final int LAYOUT_GRID = 10;
  public static final int SWITCH_CAMERA = 11;
  public static final int ZAP = 12;
  public static final int TIMER = 13;
  public static final int IMAGE = 14;
  public static final int HEART = 15;
  public static final int HEART_FILLED = 16;
  public static final int FILM = 17;
  public static final int ARROW_UP_RIGHT = 18;
  public static final int ROTATE_CCW = 19;
  public static final int CHECK = 20;
  public static final int CLOSE = 21;
  public static final int VIDEO = 22;
  public static final int VIBRATE = 23;
  public static final int CAMERA = 24;
  public static final int LAYERS = 25;
  public static final int BLEND = 26;
  public static final int IMAGES = 27;
  public static final int SEARCH = 28;
  public static final int TRASH = 29;
  public static final int FOCUS = 30;
  public static final int SPARKLES = 31;

  private GlassIcons() {}

  public static VectorDrawable icon(Context ctx, int kind, int sizeDp, int color) {
    return new VectorDrawable(ctx, kind, sizeDp, color);
  }

  public static final class VectorDrawable extends Drawable {
    private final int kind;
    private final int sizePx;
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rf = new RectF();
    private int color;

    VectorDrawable(Context ctx, int kind, int sizeDp, int color) {
      this.kind = kind;
      this.sizePx = GlassTokens.dp(ctx, sizeDp);
      this.color = color;
      stroke.setStyle(Paint.Style.STROKE);
      stroke.setStrokeCap(Paint.Cap.ROUND);
      stroke.setStrokeJoin(Paint.Join.ROUND);
      stroke.setStrokeWidth(GlassTokens.dpF(ctx, 1.65f));
      stroke.setColor(color);
      fill.setStyle(Paint.Style.FILL);
      fill.setColor(color);
    }

    public void setTintColor(int newColor) {
      if (color != newColor) {
        color = newColor;
        stroke.setColor(newColor);
        fill.setColor(newColor);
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
        case SETTINGS_2:
          c.drawLine(20f * s, 7f * s, 9f * s, 7f * s, stroke);
          c.drawLine(14f * s, 17f * s, 4f * s, 17f * s, stroke);
          c.drawCircle(17f * s, 17f * s, 3f * s, stroke);
          c.drawCircle(6.5f * s, 7f * s, 3f * s, stroke);
          break;
        case SLIDERS_HORIZONTAL:
          c.drawLine(4f * s, 21f * s, 4f * s, 14f * s, stroke);
          c.drawLine(4f * s, 10f * s, 4f * s, 3f * s, stroke);
          c.drawLine(12f * s, 21f * s, 12f * s, 12f * s, stroke);
          c.drawLine(12f * s, 8f * s, 12f * s, 3f * s, stroke);
          c.drawLine(20f * s, 21f * s, 20f * s, 16f * s, stroke);
          c.drawLine(20f * s, 12f * s, 20f * s, 3f * s, stroke);
          c.drawLine(2f * s, 14f * s, 6f * s, 14f * s, stroke);
          c.drawLine(10f * s, 8f * s, 14f * s, 8f * s, stroke);
          c.drawLine(18f * s, 16f * s, 22f * s, 16f * s, stroke);
          break;
        case CHEVRON_DOWN:
          path.moveTo(6f * s, 9f * s);
          path.lineTo(12f * s, 15f * s);
          path.lineTo(18f * s, 9f * s);
          c.drawPath(path, stroke);
          break;
        case CHEVRON_LEFT:
          path.moveTo(15f * s, 18f * s);
          path.lineTo(9f * s, 12f * s);
          path.lineTo(15f * s, 6f * s);
          c.drawPath(path, stroke);
          break;
        case CHEVRON_RIGHT:
          path.moveTo(9f * s, 18f * s);
          path.lineTo(15f * s, 12f * s);
          path.lineTo(9f * s, 6f * s);
          c.drawPath(path, stroke);
          break;
        case APERTURE:
          c.drawCircle(12f * s, 12f * s, 9.5f * s, stroke);
          c.drawLine(14.3f * s, 8f * s, 20.0f * s, 17.9f * s, stroke);
          c.drawLine(9.7f * s, 8f * s, 21.1f * s, 8f * s, stroke);
          c.drawLine(7.4f * s, 12f * s, 13.1f * s, 2.1f * s, stroke);
          c.drawLine(9.7f * s, 16f * s, 4.0f * s, 6.1f * s, stroke);
          c.drawLine(14.3f * s, 16f * s, 2.9f * s, 16f * s, stroke);
          c.drawLine(16.6f * s, 12f * s, 10.9f * s, 21.9f * s, stroke);
          break;
        case SUN:
          c.drawCircle(12f * s, 12f * s, 4f * s, stroke);
          for (int i = 0; i < 8; i++) {
            double ang = i * Math.PI / 4.0;
            float cos = (float) Math.cos(ang);
            float sin = (float) Math.sin(ang);
            c.drawLine(
                (12f + 7.2f * cos) * s,
                (12f + 7.2f * sin) * s,
                (12f + 9.4f * cos) * s,
                (12f + 9.4f * sin) * s,
                stroke);
          }
          break;
        case MAXIMIZE:
          path.moveTo(8f * s, 3f * s);
          path.lineTo(5f * s, 3f * s);
          path.quadTo(3f * s, 3f * s, 3f * s, 5f * s);
          path.lineTo(3f * s, 8f * s);
          path.moveTo(21f * s, 8f * s);
          path.lineTo(21f * s, 5f * s);
          path.quadTo(21f * s, 3f * s, 19f * s, 3f * s);
          path.lineTo(16f * s, 3f * s);
          path.moveTo(3f * s, 16f * s);
          path.lineTo(3f * s, 19f * s);
          path.quadTo(3f * s, 21f * s, 5f * s, 21f * s);
          path.lineTo(8f * s, 21f * s);
          path.moveTo(16f * s, 21f * s);
          path.lineTo(19f * s, 21f * s);
          path.quadTo(21f * s, 21f * s, 21f * s, 19f * s);
          path.lineTo(21f * s, 16f * s);
          c.drawPath(path, stroke);
          break;
        case MINIMIZE_2:
          path.moveTo(4f * s, 14f * s);
          path.lineTo(10f * s, 14f * s);
          path.lineTo(10f * s, 20f * s);
          path.moveTo(20f * s, 10f * s);
          path.lineTo(14f * s, 10f * s);
          path.lineTo(14f * s, 4f * s);
          path.moveTo(14f * s, 10f * s);
          path.lineTo(21f * s, 3f * s);
          path.moveTo(3f * s, 21f * s);
          path.lineTo(10f * s, 14f * s);
          c.drawPath(path, stroke);
          break;
        case FLASK_CONICAL:
          path.moveTo(10f * s, 2f * s);
          path.lineTo(10f * s, 7.6f * s);
          path.lineTo(4.6f * s, 18.8f * s);
          path.quadTo(4f * s, 20.5f * s, 6f * s, 20.5f * s);
          path.lineTo(18f * s, 20.5f * s);
          path.quadTo(20f * s, 20.5f * s, 19.4f * s, 18.8f * s);
          path.lineTo(14f * s, 7.6f * s);
          path.lineTo(14f * s, 2f * s);
          c.drawPath(path, stroke);
          c.drawLine(8.5f * s, 2f * s, 15.5f * s, 2f * s, stroke);
          c.drawLine(6.8f * s, 15.2f * s, 17.2f * s, 15.2f * s, stroke);
          break;
        case LAYOUT_GRID:
          float gr = 1.4f * s;
          rf.set(3.2f * s, 3.2f * s, 10.2f * s, 10.2f * s);
          c.drawRoundRect(rf, gr, gr, stroke);
          rf.set(13.8f * s, 3.2f * s, 20.8f * s, 10.2f * s);
          c.drawRoundRect(rf, gr, gr, stroke);
          rf.set(3.2f * s, 13.8f * s, 10.2f * s, 20.8f * s);
          c.drawRoundRect(rf, gr, gr, stroke);
          rf.set(13.8f * s, 13.8f * s, 20.8f * s, 20.8f * s);
          c.drawRoundRect(rf, gr, gr, stroke);
          break;
        case SWITCH_CAMERA:
          rf.set(2.5f * s, 5.5f * s, 21.5f * s, 19.5f * s);
          c.drawRoundRect(rf, 2.2f * s, 2.2f * s, stroke);
          c.drawCircle(12f * s, 12.5f * s, 3.2f * s, stroke);
          path.moveTo(8f * s, 5.5f * s);
          path.lineTo(9.8f * s, 3.2f * s);
          path.lineTo(14.2f * s, 3.2f * s);
          path.lineTo(16f * s, 5.5f * s);
          c.drawPath(path, stroke);
          break;
        case ZAP:
          path.moveTo(13f * s, 2.5f * s);
          path.lineTo(4.5f * s, 13.5f * s);
          path.lineTo(11.8f * s, 13.5f * s);
          path.lineTo(10.8f * s, 21.5f * s);
          path.lineTo(19.5f * s, 10.5f * s);
          path.lineTo(12.2f * s, 10.5f * s);
          path.close();
          c.drawPath(path, stroke);
          break;
        case TIMER:
          c.drawLine(10f * s, 2.5f * s, 14f * s, 2.5f * s, stroke);
          c.drawLine(12f * s, 14f * s, 15f * s, 11f * s, stroke);
          c.drawCircle(12f * s, 14f * s, 7.6f * s, stroke);
          break;
        case IMAGE:
          rf.set(3f * s, 3f * s, 21f * s, 21f * s);
          c.drawRoundRect(rf, 2.2f * s, 2.2f * s, stroke);
          c.drawCircle(9f * s, 9f * s, 1.8f * s, stroke);
          path.moveTo(21f * s, 15f * s);
          path.lineTo(16f * s, 10f * s);
          path.lineTo(5f * s, 21f * s);
          c.drawPath(path, stroke);
          break;
        case HEART:
        case HEART_FILLED:
          path.moveTo(12f * s, 20.2f * s);
          path.cubicTo(4f * s, 14.5f * s, 3f * s, 9.5f * s, 5.5f * s, 6.2f * s);
          path.cubicTo(7.5f * s, 3.8f * s, 10.8f * s, 4.6f * s, 12f * s, 7.0f * s);
          path.cubicTo(13.2f * s, 4.6f * s, 16.5f * s, 3.8f * s, 18.5f * s, 6.2f * s);
          path.cubicTo(21f * s, 9.5f * s, 20f * s, 14.5f * s, 12f * s, 20.2f * s);
          path.close();
          c.drawPath(path, kind == HEART_FILLED ? fill : stroke);
          break;
        case FILM:
          rf.set(3f * s, 3f * s, 21f * s, 21f * s);
          c.drawRoundRect(rf, 2f * s, 2f * s, stroke);
          c.drawLine(7.2f * s, 3f * s, 7.2f * s, 21f * s, stroke);
          c.drawLine(16.8f * s, 3f * s, 16.8f * s, 21f * s, stroke);
          c.drawLine(3f * s, 12f * s, 21f * s, 12f * s, stroke);
          c.drawLine(3f * s, 7.5f * s, 7.2f * s, 7.5f * s, stroke);
          c.drawLine(3f * s, 16.5f * s, 7.2f * s, 16.5f * s, stroke);
          c.drawLine(16.8f * s, 7.5f * s, 21f * s, 7.5f * s, stroke);
          c.drawLine(16.8f * s, 16.5f * s, 21f * s, 16.5f * s, stroke);
          break;
        case ARROW_UP_RIGHT:
          c.drawLine(7f * s, 17f * s, 17f * s, 7f * s, stroke);
          path.moveTo(8f * s, 7f * s);
          path.lineTo(17f * s, 7f * s);
          path.lineTo(17f * s, 16f * s);
          c.drawPath(path, stroke);
          break;
        case ROTATE_CCW:
          rf.set(4.5f * s, 4.5f * s, 19.5f * s, 19.5f * s);
          c.drawArc(rf, -140f, 290f, false, stroke);
          path.moveTo(4.2f * s, 4.2f * s);
          path.lineTo(4.2f * s, 9.2f * s);
          path.lineTo(9.2f * s, 9.2f * s);
          c.drawPath(path, stroke);
          break;
        case CHECK:
          path.moveTo(5f * s, 12.5f * s);
          path.lineTo(10f * s, 17.5f * s);
          path.lineTo(19f * s, 7.5f * s);
          c.drawPath(path, stroke);
          break;
        case CLOSE:
          c.drawLine(6f * s, 6f * s, 18f * s, 18f * s, stroke);
          c.drawLine(18f * s, 6f * s, 6f * s, 18f * s, stroke);
          break;
        case VIDEO:
          rf.set(2.5f * s, 6f * s, 15.5f * s, 18f * s);
          c.drawRoundRect(rf, 2f * s, 2f * s, stroke);
          path.moveTo(15.5f * s, 10.5f * s);
          path.lineTo(21.5f * s, 7f * s);
          path.lineTo(21.5f * s, 17f * s);
          path.lineTo(15.5f * s, 13.5f * s);
          c.drawPath(path, stroke);
          break;
        case VIBRATE:
          rf.set(7.5f * s, 4.5f * s, 16.5f * s, 19.5f * s);
          c.drawRoundRect(rf, 1.8f * s, 1.8f * s, stroke);
          c.drawLine(4.2f * s, 8.5f * s, 4.2f * s, 15.5f * s, stroke);
          c.drawLine(19.8f * s, 8.5f * s, 19.8f * s, 15.5f * s, stroke);
          break;
        case CAMERA:
          rf.set(2.5f * s, 6.5f * s, 21.5f * s, 19.5f * s);
          c.drawRoundRect(rf, 2.4f * s, 2.4f * s, stroke);
          path.moveTo(8f * s, 6.5f * s);
          path.lineTo(9.8f * s, 4f * s);
          path.lineTo(14.2f * s, 4f * s);
          path.lineTo(16f * s, 6.5f * s);
          c.drawPath(path, stroke);
          c.drawCircle(12f * s, 13f * s, 3.2f * s, stroke);
          break;
        case LAYERS:
          path.moveTo(12f * s, 3f * s);
          path.lineTo(21f * s, 8f * s);
          path.lineTo(12f * s, 13f * s);
          path.lineTo(3f * s, 8f * s);
          path.close();
          path.moveTo(3f * s, 12.5f * s);
          path.lineTo(12f * s, 17.5f * s);
          path.lineTo(21f * s, 12.5f * s);
          path.moveTo(3f * s, 17f * s);
          path.lineTo(12f * s, 22f * s);
          path.lineTo(21f * s, 17f * s);
          c.drawPath(path, stroke);
          break;
        case BLEND:
          c.drawCircle(9.5f * s, 9.5f * s, 6f * s, stroke);
          c.drawCircle(14.5f * s, 14.5f * s, 6f * s, stroke);
          break;
        case IMAGES:
          rf.set(6.5f * s, 3.5f * s, 20.5f * s, 17.5f * s);
          c.drawRoundRect(rf, 2f * s, 2f * s, stroke);
          path.moveTo(4f * s, 8.5f * s);
          path.lineTo(4f * s, 19.5f * s);
          path.quadTo(4f * s, 20.5f * s, 5f * s, 20.5f * s);
          path.lineTo(16f * s, 20.5f * s);
          c.drawPath(path, stroke);
          break;
        case SEARCH:
          c.drawCircle(11f * s, 11f * s, 6.8f * s, stroke);
          c.drawLine(16.2f * s, 16.2f * s, 21f * s, 21f * s, stroke);
          break;
        case TRASH:
          c.drawLine(3.5f * s, 6f * s, 20.5f * s, 6f * s, stroke);
          path.moveTo(8.5f * s, 6f * s);
          path.lineTo(9.2f * s, 3.5f * s);
          path.lineTo(14.8f * s, 3.5f * s);
          path.lineTo(15.5f * s, 6f * s);
          c.drawPath(path, stroke);
          path.reset();
          path.moveTo(6f * s, 6f * s);
          path.lineTo(7f * s, 19.5f * s);
          path.quadTo(7.1f * s, 21f * s, 8.6f * s, 21f * s);
          path.lineTo(15.4f * s, 21f * s);
          path.quadTo(16.9f * s, 21f * s, 17f * s, 19.5f * s);
          path.lineTo(18f * s, 6f * s);
          c.drawPath(path, stroke);
          c.drawLine(10f * s, 10.5f * s, 10f * s, 16.5f * s, stroke);
          c.drawLine(14f * s, 10.5f * s, 14f * s, 16.5f * s, stroke);
          break;
        case FOCUS:
          c.drawCircle(12f * s, 12f * s, 3f * s, stroke);
          path.moveTo(3f * s, 7f * s);
          path.lineTo(3f * s, 5f * s);
          path.quadTo(3f * s, 3f * s, 5f * s, 3f * s);
          path.lineTo(7f * s, 3f * s);
          path.moveTo(17f * s, 3f * s);
          path.lineTo(19f * s, 3f * s);
          path.quadTo(21f * s, 3f * s, 21f * s, 5f * s);
          path.lineTo(21f * s, 7f * s);
          path.moveTo(21f * s, 17f * s);
          path.lineTo(21f * s, 19f * s);
          path.quadTo(21f * s, 21f * s, 19f * s, 21f * s);
          path.lineTo(17f * s, 21f * s);
          path.moveTo(7f * s, 21f * s);
          path.lineTo(5f * s, 21f * s);
          path.quadTo(3f * s, 21f * s, 3f * s, 19f * s);
          path.lineTo(3f * s, 17f * s);
          c.drawPath(path, stroke);
          break;
        case SPARKLES:
          path.moveTo(12f * s, 3f * s);
          path.lineTo(14.2f * s, 9.8f * s);
          path.lineTo(21f * s, 12f * s);
          path.lineTo(14.2f * s, 14.2f * s);
          path.lineTo(12f * s, 21f * s);
          path.lineTo(9.8f * s, 14.2f * s);
          path.lineTo(3f * s, 12f * s);
          path.lineTo(9.8f * s, 9.8f * s);
          path.close();
          c.drawPath(path, stroke);
          break;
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
