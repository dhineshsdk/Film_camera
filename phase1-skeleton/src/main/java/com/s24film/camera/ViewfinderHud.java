package com.s24film.camera;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.Locale;

/**
 * Viewfinder layer over the 3:4 preview window: rule-of-thirds grid, the tap ring, a sun scale for
 * drag-to-expose and the self-timer count. It only takes touches that start inside the preview, so
 * the bands and every button above it behave as before.
 *   tap          ring at the point, and the depth-bokeh focus point moves there
 *   drag up/down exposure (the Look tab's EV slider), 0.1 EV steps, a tick every half stop
 *   pinch        out/in steps to the next longer/shorter rear lens
 */
public class ViewfinderHud extends View {
    interface Host {
        void onTapPoint(float u, float v);
        float currentEv();
        void onEvDrag(float stops);
        void onPinchLens(int dir);
        void onLightMoved(float u, float v, float z);
        void onToggleWorldLock();
        boolean isWorldLocked();
    }

    private static final int ACCENT = 0xFFFFC845;
    private static final long RING_MS = 2600;

    Host host;
    private boolean grid;
    private int countdown;              // > 0 shows the self-timer number
    private float ringX = -1, ringY = -1;
    private long ringAt;                // uptime of the last tap or drag
    private boolean showScale;
    private float ev;
    private final float d;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);

    // Volumetric Halide 3D Light Gizmo state
    private boolean volumetricOn = false;
    private float lightU = 0.5f, lightV = 0.45f, lightZ = 0.35f;
    private float lightEv = 1.5f;
    private String volumetricLabel = "";
    private long lastLightTapTimeMs = 0L;
    private final Paint lightOrb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lightRays = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lightText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int lastZTick = 35;

    // gesture state
    private float downX, downY, startEv, pinchDist;
    private boolean tracking, dragging, pinching, pinchUsed;
    private int lastHalf;

    public ViewfinderHud(Context c) { this(c, null); }

    public ViewfinderHud(Context c, AttributeSet a) {
        super(c, a);
        d = c.getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(0.8f * d);
        line.setColor(0x59FFFFFF);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(1.6f * d);
        label.setTextSize(12 * d);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setColor(ACCENT);
        label.setShadowLayer(3 * d, 0, 0, 0x99000000);
        big.setTextAlign(Paint.Align.CENTER);
        big.setTextSize(110 * d);
        big.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        big.setColor(0xFFFFFFFF);
        big.setShadowLayer(8 * d, 0, 0, 0x99000000);

        lightOrb.setStyle(Paint.Style.STROKE);
        lightOrb.setStrokeWidth(2.0f * d);
        lightOrb.setColor(0xFFFFD54F);

        lightRays.setStyle(Paint.Style.STROKE);
        lightRays.setStrokeWidth(1.2f * d);
        lightRays.setColor(0xCCFFD54F);

        lightText.setTextSize(11 * d);
        lightText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        lightText.setColor(0xFFFFFFFF);
        lightText.setShadowLayer(4 * d, 0, 0, 0xCC000000);
    }

    public void setVolumetricState(boolean on, float u, float v, float z, float ev, String label) {
        this.volumetricOn = on;
        this.lightU = u;
        this.lightV = v;
        this.lightZ = z;
        this.lightEv = ev;
        this.volumetricLabel = label != null ? label : "";
        invalidate();
    }

    void setGrid(boolean on) { grid = on; invalidate(); }

    void setCountdown(int n) { countdown = n; invalidate(); }

    private float holeTop() { return FilmUi.holeTop(getWidth(), getHeight()); }
    private float holeBottom() { return FilmUi.holeBottom(getWidth(), getHeight()); }

    private static float dist(MotionEvent e) {
        float dx = e.getX(0) - e.getX(1), dy = e.getY(0) - e.getY(1);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (e.getY() < holeTop() || e.getY() > holeBottom()) return false;
                if (volumetricOn) {
                    float w = Math.max(1f, getWidth());
                    float top = holeTop(), bot = holeBottom();
                    float vh = Math.max(1f, bot - top);
                    float cx = lightU * w;
                    float cy = top + lightV * vh;
                    float haloR = (22f + (1.0f - lightZ) * 22f) * d;
                    float ddx = e.getX() - cx;
                    float ddy = e.getY() - cy;
                    if (ddx * ddx + ddy * ddy < haloR * haloR * 2.5f) {
                        long nowMs = SystemClock.uptimeMillis();
                        if (nowMs - lastLightTapTimeMs < 360) {
                            if (host != null) {
                                host.onToggleWorldLock();
                                performHapticFeedback(HapticFeedbackConstants.CONFIRM);
                            }
                            lastLightTapTimeMs = 0;
                            return true;
                        }
                        lastLightTapTimeMs = nowMs;
                    }
                }
                tracking = true;
                dragging = pinching = pinchUsed = false;
                downX = e.getX();
                downY = e.getY();
                startEv = (host != null) ? host.currentEv() : 0f;
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (e.getPointerCount() == 2) {
                    pinching = true;
                    pinchDist = dist(e);
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!tracking) return false;
                if (pinching && e.getPointerCount() >= 2) {
                    float r = dist(e) / Math.max(1f, pinchDist);
                    if ((r > 1.45f || r < 0.69f) && host != null) {
                        host.onPinchLens(r > 1f ? 1 : -1);
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        pinchDist = dist(e);
                        pinchUsed = true;
                    }
                    return true;
                }
                if (pinching || pinchUsed) return true;

                if (volumetricOn) {
                    float w = Math.max(1f, getWidth());
                    float top = holeTop(), bot = holeBottom();
                    float vh = Math.max(1f, bot - top);
                    if (e.getPointerCount() >= 2) {
                        float dyPinch = e.getY() - downY;
                        lightZ = Math.max(0.05f, Math.min(0.95f, lightZ - dyPinch / (300f * d)));
                        downY = e.getY();
                        int zTick = Math.round(lightZ * 20f);
                        if (zTick != lastZTick) {
                            lastZTick = zTick;
                            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        }
                    } else {
                        lightU = Math.max(0.05f, Math.min(0.95f, e.getX() / w));
                        lightV = Math.max(0.05f, Math.min(0.95f, (e.getY() - top) / vh));
                    }
                    if (host != null) host.onLightMoved(lightU, lightV, lightZ);
                    postInvalidateOnAnimation();
                    return true;
                }

                float dy = e.getY() - downY;
                if (!dragging && Math.abs(dy) > 14 * d && Math.abs(dy) > Math.abs(e.getX() - downX)) {
                    dragging = true;
                    if (ringX < 0 || SystemClock.uptimeMillis() - ringAt > RING_MS) { ringX = downX; ringY = downY; }
                    lastHalf = Math.round(startEv * 2f);
                }
                if (dragging) {
                    // 70 dp of travel per stop; up is brighter
                    float v = startEv - (e.getY() - downY) / (70 * d);
                    v = Math.max(-2f, Math.min(2f, Math.round(v * 10f) / 10f));
                    if (v != ev || !showScale) {
                        ev = v;
                        showScale = true;
                        int half = Math.round(v * 2f);
                        if (half != lastHalf) {
                            lastHalf = half;
                            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        }
                        if (host != null) host.onEvDrag(v);
                    }
                    ringAt = SystemClock.uptimeMillis();
                    postInvalidateOnAnimation();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (tracking && volumetricOn) {
                    float w = Math.max(1f, getWidth());
                    float top = holeTop(), bot = holeBottom();
                    float vh = Math.max(1f, bot - top);
                    lightU = Math.max(0.05f, Math.min(0.95f, e.getX() / w));
                    lightV = Math.max(0.05f, Math.min(0.95f, (e.getY() - top) / vh));
                    if (host != null) host.onLightMoved(lightU, lightV, lightZ);
                    postInvalidateOnAnimation();
                    tracking = dragging = pinching = false;
                    return true;
                }
                if (tracking && !dragging && !pinching && !pinchUsed) {
                    ringX = e.getX();
                    ringY = e.getY();
                    ringAt = SystemClock.uptimeMillis();
                    ev = (host != null) ? host.currentEv() : 0f;
                    showScale = Math.abs(ev) > 0.05f;
                    if (host != null && getWidth() > 0 && getHeight() > 0) {
                        host.onTapPoint(e.getX() / getWidth(), e.getY() / getHeight());
                    }
                    postInvalidateOnAnimation();
                }
                tracking = dragging = pinching = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                tracking = dragging = pinching = false;
                return true;
            default:
                return tracking;
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), top = holeTop(), bot = holeBottom();
        if (grid) {
            float hh = bot - top;
            for (int i = 1; i < 3; i++) {
                c.drawLine(w * i / 3f, top, w * i / 3f, bot, line);
                c.drawLine(0, top + hh * i / 3f, w, top + hh * i / 3f, line);
            }
        }

        long age = SystemClock.uptimeMillis() - ringAt;
        if (ringX >= 0 && age < RING_MS) {
            float alpha = age > RING_MS - 400 ? (RING_MS - age) / 400f : 1f;
            float grow = age < 220 ? 1.35f - 0.35f * (age / 220f) : 1f;
            float r = 34 * d * grow;
            ring.setColor(0xFFFFFFFF);
            ring.setAlpha((int) (230 * alpha));
            c.drawCircle(ringX, ringY, r, ring);
            ring.setColor(ACCENT);
            ring.setAlpha((int) (255 * alpha));
            c.drawCircle(ringX, ringY, 2.2f * d, ring);

            if (showScale) {
                // vertical exposure scale beside the ring, sun marker at the current EV
                boolean left = ringX > w - 90 * d;
                float sx = left ? ringX - r - 16 * d : ringX + r + 16 * d;
                float half = 56 * d;
                ring.setColor(0xFFFFFFFF);
                ring.setAlpha((int) (150 * alpha));
                c.drawLine(sx, ringY - half, sx, ringY + half, ring);
                float sy = ringY - (ev / 2f) * half;
                ring.setColor(ACCENT);
                ring.setAlpha((int) (255 * alpha));
                c.drawCircle(sx, sy, 5 * d, ring);
                for (int k = 0; k < 8; k++) {
                    double a = Math.PI * k / 4;
                    float x0 = sx + (float) Math.cos(a) * 7.5f * d, y0 = sy + (float) Math.sin(a) * 7.5f * d;
                    float x1 = sx + (float) Math.cos(a) * 10f * d, y1 = sy + (float) Math.sin(a) * 10f * d;
                    c.drawLine(x0, y0, x1, y1, ring);
                }
                label.setAlpha((int) (255 * alpha));
                label.setTextAlign(left ? Paint.Align.RIGHT : Paint.Align.LEFT);
                String t = Math.abs(ev) < 0.05f ? "0.0" : String.format(Locale.US, "%+.1f", ev);
                c.drawText(t, left ? sx - 14 * d : sx + 14 * d, sy + 4 * d, label);
            }
            postInvalidateOnAnimation();
        }

        if (countdown > 0) {
            float cy = (top + bot) / 2f - (big.descent() + big.ascent()) / 2f;
            c.drawText(Integer.toString(countdown), w / 2f, cy, big);
        }

        if (volumetricOn) {
            float vh = bot - top;
            float cx = lightU * w;
            float cy = top + lightV * vh;
            // Radius expands when light is close in Z (low Z = near camera), shrinks when deep
            float haloR = (22f + (1.0f - lightZ) * 22f) * d;

            // Halo outer ring
            lightOrb.setColor(0xFFFFD54F);
            lightOrb.setAlpha(200);
            c.drawCircle(cx, cy, haloR, lightOrb);

            // Inner core
            lightOrb.setColor(0xFFFFFFFF);
            lightOrb.setAlpha(240);
            c.drawCircle(cx, cy, 3.5f * d, lightOrb);

            // 4 directional light rays
            for (int k = 0; k < 4; k++) {
                double a = Math.PI * k / 2.0;
                float r0 = haloR + 2f * d, r1 = haloR + 8f * d;
                c.drawLine(cx + (float) Math.cos(a) * r0, cy + (float) Math.sin(a) * r0,
                           cx + (float) Math.cos(a) * r1, cy + (float) Math.sin(a) * r1, lightRays);
            }

            // HUD Label
            boolean left = cx > w - 120 * d;
            lightText.setTextAlign(left ? Paint.Align.RIGHT : Paint.Align.LEFT);
            float tx = left ? cx - haloR - 8 * d : cx + haloR + 8 * d;
            String posText = String.format(Locale.US, "3D LIGHT  Z:%.2f", lightZ);
            c.drawText(posText, tx, cy - 2 * d, lightText);
            if (!volumetricLabel.isEmpty()) {
                c.drawText(volumetricLabel, tx, cy + 12 * d, lightText);
            }
            boolean locked = (host != null && host.isWorldLocked());
            if (locked) {
                lightText.setColor(0xFF00E5FF);
                c.drawText("WORLD LOCKED (500Hz)", tx, cy + (volumetricLabel.isEmpty() ? 12 * d : 26 * d), lightText);
                lightText.setColor(0xFFFFD54F);
            }
        }
    }
}
