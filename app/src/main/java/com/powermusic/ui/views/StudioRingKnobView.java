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
        } else {
            // Track arc for ALA_GLOW and RING_THIN
            arcRect.set(cx - arcR, cy - arcR, cx + arcR, cy + arcR);
            float trackW = (style == STYLE_RING_THIN ? 2.4f : 3.0f) * density;
            arcBgPaint.setStrokeWidth(trackW);
            arcBgPaint.setColor(style == STYLE_RING_THIN ? 0x44FFFFFF : 0x44293440);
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
