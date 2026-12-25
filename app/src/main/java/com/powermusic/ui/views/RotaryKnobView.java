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

        float cx = w * 0.5f;
        float cy = showPercentText ? h * 0.38f : h * 0.43f;
        float radius = Math.min(w * 0.28f, h * 0.27f);

        if (neonWaveStyle) {
            int activeColor = dynamicGlowByValue ? resolveDynamicColor(percent) : neonAccentColor;
            int rgb = activeColor & 0x00FFFFFF;
            float arcRadius = radius + 4.4f * density;
            arcRect.set(cx - arcRadius, cy - arcRadius, cx + arcRadius, cy + arcRadius);

            // Outer dynamic neon halo glow (intensifies smoothly while rotating)
            haloPaint.setStrokeWidth((isDragging ? 7.0f : 5.2f) * density);
            haloPaint.setColor((isDragging ? 0x55000000 : 0x33000000) | rgb);
            canvas.drawCircle(cx, cy, arcRadius, haloPaint);

            haloPaint.setStrokeWidth((isDragging ? 3.2f : 2.2f) * density);
            haloPaint.setColor((isDragging ? 0xAA000000 : 0x66000000) | rgb);
            canvas.drawCircle(cx, cy, radius + 1.8f * density, haloPaint);

            // LED lantern dots lit up to the real value (reference style)
            StudioLights.drawLedDotRing(canvas, dotPaint, cx, cy, arcRadius,
                    Math.max(1.2f, 1.45f * density), percent / 100f,
                    activeColor, activeColor, lampActive, isDragging);

            shadowPaint.setColor(0x99000000);
            canvas.drawCircle(cx, cy + 1.8f * density, radius + 1.2f * density, shadowPaint);

            facePaint.setShader(neonFaceShader);
            canvas.drawCircle(cx, cy, radius, facePaint);

            rimPaint.setStrokeWidth(1.3f * density);
            rimPaint.setColor((0xCC000000) | rgb);
            canvas.drawCircle(cx, cy, radius, rimPaint);

            indicatorPaint.setStrokeWidth(2.3f * density);
            indicatorPaint.setColor(0xFFFFFFFF);
            float angleDeg = -135f + (percent / 100f) * 270f;
            double rad = Math.toRadians(angleDeg - 90f);
            canvas.drawLine(
                    cx + (float) Math.cos(rad) * (radius * 0.22f),
                    cy + (float) Math.sin(rad) * (radius * 0.22f),
                    cx + (float) Math.cos(rad) * (radius * 0.84f),
                    cy + (float) Math.sin(rad) * (radius * 0.84f),
                    indicatorPaint);

            dotPaint.setColor(activeColor);
            canvas.drawCircle(
                    cx + (float) Math.cos(rad) * (radius * 0.84f),
                    cy + (float) Math.sin(rad) * (radius * 0.84f),
                    1.6f * density,
                    dotPaint);

            StudioLights.drawPilotLamp(canvas, dotPaint, cx, cy,
                    2.2f * density, percent > 90 ? 0xFFFF3B30 : activeColor, lampActive);

            labelPaint.setTextSize(7.6f * density);
            labelPaint.setColor(0xFFD5DCE6);
            canvas.drawText(knobLabel, cx, h - (showPercentText ? 11.5f : 4f) * density, labelPaint);
            if (showPercentText) {
                valuePaint.setTextSize(8.8f * density);
                valuePaint.setFakeBoldText(true);
                valuePaint.setColor(activeColor);
                canvas.drawText(valueText(), cx, h - 1.8f * density, valuePaint);
            }
            return;
        }

        if (steelHardwareStyle) {
            // Amber LED lantern dots lit up to the real value
            StudioLights.drawLedDotRing(canvas, dotPaint, cx, cy,
                    radius + 4.6f * density, Math.max(1.2f, 1.45f * density),
                    percent / 100f, 0xFFFDE68A, 0xFFFFB347, lampActive, isDragging);

            shadowPaint.setColor(0xBB07080B);
            canvas.drawCircle(cx, cy + 1.5f * density, radius + 2.0f * density, shadowPaint);
            facePaint.setShader(steelFaceShader);
            canvas.drawCircle(cx, cy, radius, facePaint);
            rimPaint.setStrokeWidth(1.4f * density);
            rimPaint.setColor(0xFFCBD5E1);
            canvas.drawCircle(cx, cy, radius, rimPaint);

            indicatorPaint.setStrokeWidth(2.2f * density);
            indicatorPaint.setColor(0xFF0F172A);
            float angleDeg = -135f + (percent / 100f) * 270f;
            double rad = Math.toRadians(angleDeg - 90f);
            canvas.drawLine(
                    cx + (float) Math.cos(rad) * (radius * 0.22f),
                    cy + (float) Math.sin(rad) * (radius * 0.22f),
                    cx + (float) Math.cos(rad) * (radius * 0.85f),
                    cy + (float) Math.sin(rad) * (radius * 0.85f),
                    indicatorPaint);

            StudioLights.drawPilotLamp(canvas, dotPaint, cx, cy,
                    2.2f * density, percent > 90 ? 0xFFFF3B30 : 0xFFF59E0B, lampActive);

            labelPaint.setTextSize(8.2f * density);
            labelPaint.setColor(0xFFE2E8F0);
            canvas.drawText(knobLabel, cx, h - (showPercentText ? 13f : 4f) * density, labelPaint);
            if (showPercentText) {
                valuePaint.setColor(0xFFF59E0B);
                canvas.drawText(valueText(), cx, h - 3f * density, valuePaint);
            }
            return;
        }

        // Warm LED lantern dots lit up to the real value
        StudioLights.drawLedDotRing(canvas, dotPaint, cx, cy,
                radius + 6.5f * density, Math.max(1.2f, 1.5f * density),
                percent / 100f, 0xFFFFB347, 0xFFC25216, lampActive, isDragging);

        // Metallic knob body
        shadowPaint.setColor(0x30583214);
        canvas.drawCircle(cx + 1.5f * density, cy + 3f * density, radius + 1f * density, shadowPaint);
        facePaint.setShader(warmFaceShader);
        canvas.drawCircle(cx, cy, radius, facePaint);
        rimPaint.setStrokeWidth(2.2f * density);
        rimPaint.setColor(0xFFB58C59);
        canvas.drawCircle(cx, cy, radius, rimPaint);

        // Indicator line
        indicatorPaint.setStrokeWidth(2.8f * density);
        indicatorPaint.setColor(0xFF3E2312);
        float angleDeg = -135f + (percent / 100f) * 270f;
        double rad = Math.toRadians(angleDeg - 90f);
        float x1 = cx + (float) Math.cos(rad) * (radius * 0.25f);
        float y1 = cy + (float) Math.sin(rad) * (radius * 0.25f);
        float x2 = cx + (float) Math.cos(rad) * (radius * 0.82f);
        float y2 = cy + (float) Math.sin(rad) * (radius * 0.82f);
        canvas.drawLine(x1, y1, x2, y2, indicatorPaint);

        StudioLights.drawPilotLamp(canvas, dotPaint, cx, cy,
                2.2f * density, percent > 90 ? 0xFFFF3B30 : 0xFFC25216, lampActive);

        labelPaint.setTextSize(10f * density);
        labelPaint.setColor(0xFF4B2E18);
        canvas.drawText(knobLabel, cx, h - 14f * density, labelPaint);
        if (showPercentText) {
            valuePaint.setColor(0xFF8C5327);
            canvas.drawText(valueText(), cx, h - 3f * density, valuePaint);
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
