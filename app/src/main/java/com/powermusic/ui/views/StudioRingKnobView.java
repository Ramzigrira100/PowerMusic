package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Tactile multi-style hardware rotary knob used by the 4 new studio consoles:
 * - STYLE_PULSAR_BLACK: ribbed obsidian cap with warm dark ticks & white indicator
 * - STYLE_PULSAR_SILVER: machined brushed-silver dome with golden radial tick crown
 * - STYLE_ALA_GLOW: dark anodized knob with glowing arc sweep (cyan or amber-red)
 * - STYLE_RING_THIN: minimalist thin-ring encoder used by Datamind & STANIC//BEAST
 */
public class StudioRingKnobView extends View {

    public static final int STYLE_PULSAR_BLACK = 0;
    public static final int STYLE_PULSAR_SILVER = 1;
    public static final int STYLE_ALA_GLOW = 2;
    public static final int STYLE_RING_THIN = 3;

    public interface OnKnobChangeListener {
        void onValueChanged(float normalized, boolean fromUser);
    }

    private final float density;
    private int style = STYLE_ALA_GLOW;
    private int accentStart = 0xFF56C9E0;
    private int accentEnd = 0xFF56C9E0;
    private int tickColor = 0xAA3A2E1A;
    private float value = 0.5f;
    private float defaultValue = 0.5f;
    private float bassEnergy = 0f;
    private boolean dragging = false;
    private boolean lampActive = true;
    private boolean isInteractive = true;
    private float dragStartY = 0f;
    private float dragStartVal = 0.5f;
    private long lastTapMs = 0L;

    private final Paint capPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcValPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pointerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();
    private OnKnobChangeListener listener;

    private float cachedCx = -1f;
    private float cachedCy = -1f;
    private float cachedR = -1f;

    public StudioRingKnobView(Context context) {
        this(context, null);
    }

    public StudioRingKnobView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public StudioRingKnobView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;

        rimPaint.setStyle(Paint.Style.STROKE);
        arcBgPaint.setStyle(Paint.Style.STROKE);
        arcBgPaint.setStrokeCap(Paint.Cap.ROUND);
        arcValPaint.setStyle(Paint.Style.STROKE);
        arcValPaint.setStrokeCap(Paint.Cap.ROUND);
        pointerPaint.setStrokeCap(Paint.Cap.ROUND);
        tickPaint.setStrokeCap(Paint.Cap.ROUND);
        shadowPaint.setColor(0x88000000);
        setClickable(true);
    }

    public void configure(int style, int accentStart, int accentEnd, int tickColor, float defaultVal) {
        this.style = style;
        this.accentStart = accentStart;
        this.accentEnd = accentEnd;
        this.tickColor = tickColor;
        this.defaultValue = Math.max(0f, Math.min(1f, defaultVal));
        cachedR = -1f;
        invalidate();
    }

    /** Pilot-lamp / LED-ring state: lit only while the knob's function is
     *  actually engaged in the DSP chain (tube on, EQ on, width off-neutral…). */
    public void setLampActive(boolean active) {
        if (lampActive == active) return;
        lampActive = active;
        invalidate();
    }

    private static int lerpColor(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int alpha = (int) (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t);
        int r = (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.argb(alpha, r, g, bl);
    }

    public void setInteractive(boolean interactive) {
        this.isInteractive = interactive;
    }

    public void setValue(float normalized) {
        float clamped = Math.max(0f, Math.min(1f, normalized));
        if (Math.abs(clamped - value) < 0.002f) return;
        value = clamped;
        invalidate();
    }

    public float getValue() {
        return value;
    }

    public boolean isDragging() {
        return dragging;
    }

    public void setBassEnergy(float energy) {
        float clamped = Math.max(0f, Math.min(1f, energy));
        if (Math.abs(clamped - bassEnergy) < 0.02f) return;
        bassEnergy = clamped;
        invalidate();
    }

    public void setOnKnobChangeListener(@Nullable OnKnobChangeListener listener) {
        this.listener = listener;
    }

    private void rebuildShaders(float cx, float cy, float capR) {
        if (style == STYLE_PULSAR_SILVER) {
            capPaint.setShader(new RadialGradient(
                    cx - capR * 0.28f, cy - capR * 0.30f, capR * 1.45f,
                    new int[]{0xFFF4F6F9, 0xFFD1D5DB, 0xFF9CA3AF, 0xFF6B7280},
                    new float[]{0f, 0.45f, 0.80f, 1f},
                    Shader.TileMode.CLAMP));
        } else if (style == STYLE_PULSAR_BLACK) {
            capPaint.setShader(new RadialGradient(
                    cx - capR * 0.25f, cy - capR * 0.25f, capR * 1.4f,
                    new int[]{0xFF45423E, 0xFF23211F, 0xFF100F0E},
                    new float[]{0f, 0.58f, 1f},
                    Shader.TileMode.CLAMP));
        } else if (style == STYLE_ALA_GLOW) {
            capPaint.setShader(new LinearGradient(
                    cx - capR, cy - capR, cx + capR, cy + capR,
                    new int[]{0xFF333D47, 0xFF1C232A, 0xFF0E1217},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP));
        } else {
            capPaint.setShader(new RadialGradient(
                    cx, cy, capR * 1.2f,
                    new int[]{0xFF221E2A, 0xFF120F17, 0xFF0A080D},
                    new float[]{0f, 0.65f, 1f},
                    Shader.TileMode.CLAMP));
        }

        if (accentStart != accentEnd) {
            arcValPaint.setShader(new SweepGradient(cx, cy,
                    new int[]{accentStart, accentEnd, accentStart},
                    new float[]{0f, 0.72f, 1f}));
        } else {
            arcValPaint.setShader(null);
            arcValPaint.setColor(accentStart);
        }

        cachedCx = cx;
        cachedCy = cy;
        cachedR = capR;
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float outerR = Math.min(w, h) * 0.46f;
        float arcR = outerR * (style == STYLE_RING_THIN ? 0.90f : 0.92f);
        float capR = outerR * (style == STYLE_RING_THIN ? 0.68f : 0.72f);

        if (Math.abs(cx - cachedCx) > 0.5f || Math.abs(cy - cachedCy) > 0.5f || Math.abs(capR - cachedR) > 0.5f) {
            rebuildShaders(cx, cy, capR);
        }

        float startDeg = 135f;
        float sweepTotal = 270f;
        float activeSweep = sweepTotal * value;
        double pointerRad = Math.toRadians(startDeg + activeSweep);

        // Outer ticks for Pulsar styles
        if (style == STYLE_PULSAR_BLACK || style == STYLE_PULSAR_SILVER) {
            int ticks = style == STYLE_PULSAR_SILVER ? 28 : 19;
            tickPaint.setColor(tickColor);
            tickPaint.setStrokeWidth(Math.max(1f, (style == STYLE_PULSAR_SILVER ? 1.1f : 1.3f) * density));
            for (int i = 0; i < ticks; i++) {
                float t = (float) i / (ticks - 1);
                double rad = Math.toRadians(startDeg + t * sweepTotal);
                float rIn = outerR * 0.80f;
                float rOut = outerR * (i % 3 == 0 ? 0.98f : 0.92f);
                canvas.drawLine(
                        cx + (float) Math.cos(rad) * rIn,
                        cy + (float) Math.sin(rad) * rIn,
                        cx + (float) Math.cos(rad) * rOut,
                        cy + (float) Math.sin(rad) * rOut,
                        tickPaint);
            }
            if (style == STYLE_PULSAR_SILVER && value > 0.01f) {
                arcRect.set(cx - arcR * 0.90f, cy - arcR * 0.90f, cx + arcR * 0.90f, cy + arcR * 0.90f);
                arcValPaint.setStrokeWidth(Math.max(1.8f, 2.2f * density));
                canvas.drawArc(arcRect, startDeg, activeSweep, false, arcValPaint);
            }
        } else if (style == STYLE_ALA_GLOW) {
            // Studio LED ring: 21 discrete segments, lit up to the real value,
            // colour travelling accentStart -> accentEnd and into red at the
            // top of the travel; dimmed while the function itself is off.
            arcRect.set(cx - arcR, cy - arcR, cx + arcR, cy + arcR);
            float trackW = 3.4f * density;
            arcBgPaint.setStrokeWidth(trackW + 2.2f * density);
            arcBgPaint.setColor(0x33000000);
            canvas.drawArc(arcRect, startDeg, sweepTotal, false, arcBgPaint);
            int segs = 21;
            float segSweep = sweepTotal / segs;
            for (int i = 0; i < segs; i++) {
                float t = (i + 0.5f) / segs;
                float a0 = startDeg + i * segSweep + 1.6f;
                float a1 = segSweep - 3.2f;
                int col = lerpColor(accentStart, accentEnd, t);
                if (t > 0.84f) col = lerpColor(col, 0xFFFF3B30, (t - 0.84f) / 0.16f);
                boolean lit = t <= value + 0.5f / segs && value > 0.005f;
                if (lit) {
                    int glowA = lampActive ? (dragging ? 0x66 : 0x44) : 0x18;
                    arcValPaint.setShader(null);
                    arcValPaint.setStrokeWidth(trackW + 3.4f * density);
                    arcValPaint.setColor((col & 0x00FFFFFF) | (glowA << 24));
                    canvas.drawArc(arcRect, a0, a1, false, arcValPaint);
                    arcValPaint.setStrokeWidth(trackW + (dragging ? 0.8f * density : 0f));
                    arcValPaint.setColor(lampActive ? col
                            : ((col & 0x00FFFFFF) | 0x59000000));
                    canvas.drawArc(arcRect, a0, a1, false, arcValPaint);
                } else {
                    arcValPaint.setShader(null);
                    arcValPaint.setStrokeWidth(trackW);
                    arcValPaint.setColor((col & 0x00FFFFFF) | 0x1F000000);
                    canvas.drawArc(arcRect, a0, a1, false, arcValPaint);
                }
            }
            // Bright endpoint LED at the exact value angle
            if (value > 0.005f) {
                float ex = cx + (float) Math.cos(pointerRad) * arcR;
                float ey = cy + (float) Math.sin(pointerRad) * arcR;
                int eCol = lerpColor(accentStart, accentEnd, value);
                if (value > 0.84f) eCol = lerpColor(eCol, 0xFFFF3B30, (value - 0.84f) / 0.16f);
                pointerPaint.setStyle(Paint.Style.FILL);
                pointerPaint.setColor((eCol & 0x00FFFFFF) | (lampActive ? 0x55000000 : 0x1A000000));
                canvas.drawCircle(ex, ey, 4.6f * density, pointerPaint);
                pointerPaint.setColor(lampActive ? 0xFFFFFFFF : 0xFF8A939E);
                canvas.drawCircle(ex, ey, 1.7f * density, pointerPaint);
            }
        } else {
            // Track arc for RING_THIN
            arcRect.set(cx - arcR, cy - arcR, cx + arcR, cy + arcR);
            float trackW = 2.4f * density;
            arcBgPaint.setStrokeWidth(trackW);
            arcBgPaint.setColor(0x44FFFFFF);
            canvas.drawArc(arcRect, startDeg, sweepTotal, false, arcBgPaint);

            if (value > 0.005f) {
                arcValPaint.setStrokeWidth(trackW + (dragging ? 0.9f * density : 0f));
                if (accentStart == accentEnd) {
                    arcValPaint.setColor(accentStart);
                }
                canvas.drawArc(arcRect, startDeg, activeSweep, false, arcValPaint);
            }
        }

        // Cast drop shadow under knob cap
        canvas.drawCircle(cx, cy + 2.0f * density, capR * 1.02f, shadowPaint);

        // Knob cap body
        canvas.drawCircle(cx, cy, capR, capPaint);

        // Metallic rim highlight
        rimPaint.setStrokeWidth(Math.max(0.9f, 1.15f * density));
        if (style == STYLE_PULSAR_SILVER) {
            rimPaint.setColor(0xBBFFFFFF);
        } else if (style == STYLE_RING_THIN) {
            rimPaint.setColor(0x55C8C8D4);
        } else {
            rimPaint.setColor(dragging ? accentStart : 0x6694A3B8);
        }
        canvas.drawCircle(cx, cy, capR, rimPaint);

        if (style == STYLE_ALA_GLOW) {
            // Knurled metal edge catching the light
            tickPaint.setStrokeWidth(Math.max(0.8f, 1.0f * density));
            for (int i = 0; i < 36; i++) {
                double rad = Math.toRadians(i * 10.0);
                float light = (float) (0.5 + 0.5 * Math.cos(rad + 2.35));
                int a = (int) (26 + light * 74);
                tickPaint.setColor((a << 24) | 0xC7D2DE);
                canvas.drawLine(
                        cx + (float) Math.cos(rad) * capR * 0.93f,
                        cy + (float) Math.sin(rad) * capR * 0.93f,
                        cx + (float) Math.cos(rad) * capR * 0.995f,
                        cy + (float) Math.sin(rad) * capR * 0.995f,
                        tickPaint);
            }
            // Glass dome highlight
            pointerPaint.setStyle(Paint.Style.FILL);
            pointerPaint.setColor(0x1EFFFFFF);
            canvas.drawOval(new RectF(cx - capR * 0.62f, cy - capR * 0.78f,
                    cx + capR * 0.30f, cy - capR * 0.18f), pointerPaint);
        }

        // Indicator line or glowing center dot
        if (style == STYLE_RING_THIN) {
            float dotR = Math.max(2f, capR * (0.20f + bassEnergy * 0.06f));
            pointerPaint.setStyle(Paint.Style.FILL);
            pointerPaint.setColor(0xFFE5E7EB);
            canvas.drawCircle(cx, cy, dotR, pointerPaint);

            pointerPaint.setStyle(Paint.Style.STROKE);
            pointerPaint.setStrokeWidth(Math.max(1.2f, 1.8f * density));
            pointerPaint.setColor(accentStart);
            canvas.drawLine(
                    cx + (float) Math.cos(pointerRad) * (capR * 0.48f),
                    cy + (float) Math.sin(pointerRad) * (capR * 0.48f),
                    cx + (float) Math.cos(pointerRad) * (capR * 0.92f),
                    cy + (float) Math.sin(pointerRad) * (capR * 0.92f),
                    pointerPaint);
        } else {
            pointerPaint.setStyle(Paint.Style.STROKE);
            pointerPaint.setStrokeWidth(Math.max(1.6f, 2.3f * density));
            pointerPaint.setColor(style == STYLE_PULSAR_SILVER ? 0xFF1F242B : Color.WHITE);
            float pIn = capR * 0.34f;
            float pOut = capR * 0.88f;
            canvas.drawLine(
                    cx + (float) Math.cos(pointerRad) * pIn,
                    cy + (float) Math.sin(pointerRad) * pIn,
                    cx + (float) Math.cos(pointerRad) * pOut,
                    cy + (float) Math.sin(pointerRad) * pOut,
                    pointerPaint);
            if (style == STYLE_ALA_GLOW) {
                // Centre pilot lamp: lit in the accent (red near max) only
                // while this knob's function is actually engaged.
                int lampCol = value > 0.9f ? 0xFFFF3B30
                        : lerpColor(accentStart, accentEnd, value);
                pointerPaint.setStyle(Paint.Style.FILL);
                if (lampActive) {
                    pointerPaint.setColor((lampCol & 0x00FFFFFF) | 0x4D000000);
                    canvas.drawCircle(cx, cy, 5.2f * density, pointerPaint);
                    pointerPaint.setColor(lampCol);
                    canvas.drawCircle(cx, cy, 2.6f * density, pointerPaint);
                    pointerPaint.setColor(0xCCFFFFFF);
                    canvas.drawCircle(cx - 0.8f * density, cy - 0.8f * density,
                            0.9f * density, pointerPaint);
                } else {
                    pointerPaint.setColor(0xFF39424E);
                    canvas.drawCircle(cx, cy, 2.6f * density, pointerPaint);
                    pointerPaint.setColor(0x33FFFFFF);
                    canvas.drawCircle(cx - 0.8f * density, cy - 0.8f * density,
                            0.9f * density, pointerPaint);
                }
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isInteractive || !isEnabled()) return super.onTouchEvent(event);
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            long now = System.currentTimeMillis();
            if (now - lastTapMs < 280L) {
                value = defaultValue;
                invalidate();
                if (listener != null) listener.onValueChanged(value, true);
                lastTapMs = 0L;
                return true;
            }
            lastTapMs = now;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            dragging = true;
            dragStartY = event.getY();
            dragStartVal = value;
            invalidate();
            return true;
        } else if (action == MotionEvent.ACTION_MOVE && dragging) {
            float dy = dragStartY - event.getY();
            float rangePx = Math.max(95f * density, getHeight() * 2.2f);
            float next = Math.max(0f, Math.min(1f, dragStartVal + dy / rangePx));
            if (Math.abs(next - value) >= 0.004f) {
                value = next;
                invalidate();
                if (listener != null) listener.onValueChanged(value, true);
            }
            return true;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (dragging) {
                dragging = false;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                invalidate();
                performClick();
                return true;
            }
        }
        return super.onTouchEvent(event);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
