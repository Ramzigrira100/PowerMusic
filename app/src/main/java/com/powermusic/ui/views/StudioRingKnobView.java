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
        float outerR = Math.min(w, h) * 0.49f;
        int leds = MetalKnobRenderer.recommendedLedCount(outerR, density);
        MetalKnobRenderer.drawKnob(canvas, cx, cy, outerR, value, leds, lampActive, dragging, bassEnergy);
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
