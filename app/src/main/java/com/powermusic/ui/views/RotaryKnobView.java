package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import androidx.annotation.Nullable;

public class RotaryKnobView extends View {
    public interface OnKnobChangedListener {
        void onValueChanged(int percent, boolean fromUser);
    }

    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint facePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint indicatorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();

    private int percent = 50;
    private String knobLabel = "KNOB";
    private OnKnobChangedListener listener;
    private float density = 1f;
    private float lastTouchY = 0f;
    private float dragAccumPx = 0f;
    private int activePointerId = -1;
    private boolean isDragging = false;
    private boolean steelHardwareStyle = false;
    private boolean neonWaveStyle = false;
    private boolean dynamicGlowByValue = false;
    private boolean lampActive = true;

    /** Pilot-lamp / LED-ring state: lit only while the knob's function is
     *  actually engaged in the DSP chain. */
    public void setLampActive(boolean active) {
        if (lampActive == active) return;
        lampActive = active;
        invalidate();
    }
    private int neonAccentColor = 0xFF35E0FF;
    private boolean showPercentText = true;
    private String valueTextOverride = null;
    private int cachedPercentTextValue = Integer.MIN_VALUE;
    private String cachedPercentText = "";
    private Shader warmFaceShader;
    private Shader steelFaceShader;
    private Shader neonFaceShader;

    public RotaryKnobView(Context context) {
        super(context);
        init(context);
    }

    public RotaryKnobView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public RotaryKnobView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;

        shadowPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setColor(0x30583214);

        haloPaint.setStyle(Paint.Style.STROKE);

        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(2.2f * density);
        rimPaint.setColor(0xFFB58C59);

        facePaint.setStyle(Paint.Style.FILL);

        dotPaint.setStyle(Paint.Style.FILL);

        indicatorPaint.setStyle(Paint.Style.STROKE);
        indicatorPaint.setStrokeCap(Paint.Cap.ROUND);
        indicatorPaint.setStrokeWidth(2.8f * density);
        indicatorPaint.setColor(0xFF3E2312);

        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setTextSize(10f * density);
        labelPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        labelPaint.setColor(0xFF4B2E18);

        valuePaint.setTextAlign(Paint.Align.CENTER);
        valuePaint.setTextSize(9f * density);
        valuePaint.setColor(0xFF8C5327);

        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setStrokeWidth(2.6f * density);
    }

    public void setSteelHardwareStyle(boolean steel) {
        if (this.steelHardwareStyle == steel) return;
        this.steelHardwareStyle = steel;
        invalidate();
    }

    public void setNeonWaveStyle(boolean neonWave, int accentColor) {
        this.neonWaveStyle = neonWave;
        this.neonAccentColor = accentColor;
        invalidate();
    }

    public void setDynamicGlowByValue(boolean dynamic) {
        if (this.dynamicGlowByValue == dynamic) return;
        this.dynamicGlowByValue = dynamic;
        invalidate();
    }

    private static int resolveDynamicColor(int pct) {
        if (pct < 50) return 0xFF4CFF8A;   // Green
        if (pct <= 75) return 0xFFFACC15;  // Yellow
        return 0xFFFF3B5C;                 // Red
    }

    /** Honest unit readout (e.g. "+6.0dB" for Gain) shown instead of raw percent. */
    public void setValueTextOverride(@Nullable String text) {
        if (text == null ? valueTextOverride == null : text.equals(valueTextOverride)) return;
        valueTextOverride = text;
        invalidate();
    }

    private String valueText() {
        if (valueTextOverride != null) return valueTextOverride;
        if (cachedPercentTextValue != percent) {
            cachedPercentTextValue = percent;
            cachedPercentText = percent + "%";
        }
        return cachedPercentText;
    }

    public void setShowPercentText(boolean show) {
        if (this.showPercentText == show) return;
        this.showPercentText = show;
        invalidate();
    }

    public void setKnobLabel(String label) {
        this.knobLabel = label != null ? label : "";
        invalidate();
    }

    public void setPercent(int percent) {
        // 6.2.21: never let periodic engine/telemetry sync overwrite the
        // value under the user's finger. System volume is quantized to
        // stream steps (e.g. 60% -> drag to 63% still reads 60%), so sync
        // snapped the knob back and it looked frozen. Internal drag writes
        // the field directly; external sync resumes after release.
        if (isDragging) return;
        int clamped = Math.max(0, Math.min(100, percent));
        if (clamped == this.percent) return;
        this.percent = clamped;
        invalidate();
    }

    public boolean isDragging() { return isDragging; }

    public int getPercent() {
        return percent;
    }

    public void setOnKnobChangedListener(OnKnobChangedListener listener) {
        this.listener = listener;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        float cx = w * 0.5f;
        float cy = showPercentText ? h * 0.38f : h * 0.43f;
        float r = Math.min(w, h) * 0.28f;
        warmFaceShader = new LinearGradient(
                cx - r, cy - r, cx + r, cy + r,
                new int[]{0xFFFFF4DC, 0xFFE6C896, 0xFFB88D56},
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP
        );
        steelFaceShader = new LinearGradient(
                cx - r, cy - r, cx + r, cy + r,
                new int[]{0xFFF1F5F9, 0xFF9CA3AF, 0xFF374151, 0xFF6B7280},
                new float[]{0f, 0.36f, 0.72f, 1f},
                Shader.TileMode.CLAMP
        );
        neonFaceShader = new LinearGradient(
                cx - r, cy - r, cx + r, cy + r,
                new int[]{0xFF2B3544, 0xFF171D26, 0xFF0E1218},
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP
        );
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float labelReserve = (showPercentText ? 21f : 12f) * density;
        float usableH = Math.max(12f, h - labelReserve);
        float cx = w * 0.5f;
        float cy = usableH * 0.50f;
        float outerR = Math.min(w * 0.48f, usableH * 0.50f);
        float val01 = percent / 100f;
        int leds = MetalKnobRenderer.recommendedLedCount(outerR, density);

        MetalKnobRenderer.drawKnob(canvas, cx, cy, outerR, val01, leds, lampActive, isDragging, 0f);

        int levelCol = lampActive ? MetalKnobRenderer.levelColor(val01) : 0xFF7B8391;
        boolean darkSkin = neonWaveStyle || steelHardwareStyle;
        labelPaint.setTextSize((darkSkin ? 7.8f : 9.2f) * density);
        labelPaint.setColor(darkSkin ? 0xFFC9CED6 : 0xFF4B2E18);
        canvas.drawText(knobLabel, cx, h - (showPercentText ? 11.2f : 3.2f) * density, labelPaint);
        if (showPercentText) {
            valuePaint.setTextSize((darkSkin ? 8.8f : 9.4f) * density);
            valuePaint.setFakeBoldText(true);
            valuePaint.setColor(darkSkin ? levelCol : (lampActive ? levelCol : 0xFF8C5327));
            canvas.drawText(valueText(), cx, h - 1.8f * density, valuePaint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            isDragging = true;
            activePointerId = event.getPointerId(0);
            dragAccumPx = 0f;
            lastTouchY = event.getY();
            invalidate();
            return true;
        } else if (action == MotionEvent.ACTION_MOVE) {
            int idx = event.findPointerIndex(activePointerId);
            if (idx < 0) return true;
            float dy = lastTouchY - event.getY(idx);
            lastTouchY = event.getY(idx);
            dragAccumPx += dy;
            int delta = Math.round(dragAccumPx / (1.8f * density));
            if (delta != 0) dragAccumPx -= delta * 1.8f * density;
            if (delta != 0) {
                int next = Math.max(0, Math.min(100, percent + delta));
                if (next != percent) {
                    percent = next;
                    invalidate();
                    if (listener != null) {
                        listener.onValueChanged(percent, true);
                    }
                }
            }
            return true;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(false);
            }
            isDragging = false;
            activePointerId = -1;
            dragAccumPx = 0f;
            invalidate();
            return true;
        } else if (action == MotionEvent.ACTION_POINTER_UP
                && event.getPointerId(event.getActionIndex()) == activePointerId) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            isDragging = false;
            activePointerId = -1;
            dragAccumPx = 0f;
            invalidate();
            return true;
        }
        return super.onTouchEvent(event);
    }

    @Override
    protected void onDetachedFromWindow() {
        isDragging = false;
        activePointerId = -1;
        dragAccumPx = 0f;
        super.onDetachedFromWindow();
    }
}
