package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import androidx.annotation.Nullable;

/**
 * Heavy machined knurled dark steel rotary knob with white indicator stripe and
 * crisp radial studio calibration ticks for 06 Magma Tube Rack (BEAUTY / BEAST / TONE / OUT).
 */
public class KnurledRackKnobView extends View {

    public interface OnKnobChangedListener {
        void onValueChanged(int percent, boolean fromUser);
    }

    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint skirtPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint capPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pointerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private Shader capShader;
    private float density = 1f;
    private int percent = 50;
    private String label = "BEAUTY";
    private String valueOverride = null;
    private boolean largeStyle = false;
    private float lastTouchY = 0f;
    private float dragAccumPx = 0f;
    private int activePointerId = -1;
    private OnKnobChangedListener listener;

    public KnurledRackKnobView(Context context) {
        super(context);
        init(context);
    }

    public KnurledRackKnobView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public KnurledRackKnobView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;

        shadowPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setColor(0x99000000);

        skirtPaint.setStyle(Paint.Style.FILL);
        skirtPaint.setColor(0xFF0E1014);

        capPaint.setStyle(Paint.Style.FILL);

        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(1.2f * density);
        rimPaint.setColor(0xFF9EA6B2);

        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeCap(Paint.Cap.ROUND);

        pointerPaint.setStyle(Paint.Style.STROKE);
        pointerPaint.setStrokeCap(Paint.Cap.ROUND);
        pointerPaint.setColor(0xFFFFFFFF);

        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        labelPaint.setColor(0xFFE2E8F0);

        valuePaint.setTextAlign(Paint.Align.CENTER);
        valuePaint.setTypeface(Typeface.MONOSPACE);
        valuePaint.setTextSize(7.8f * density);
        valuePaint.setColor(0xFFFFB347);
    }

    public void setKnobLabel(String label) {
        this.label = label != null ? label : "";
        invalidate();
    }

    public void setLargeStyle(boolean large) {
        this.largeStyle = large;
        invalidate();
    }

    public boolean isDragging() { return activePointerId != -1; }

    public void setPercent(int percent) {
        if (isDragging()) return; // 6.2.21: see RotaryKnobView (sync vs drag)
        int clamped = Math.max(0, Math.min(100, percent));
        if (this.percent == clamped) return;
        this.percent = clamped;
        invalidate();
    }

    public int getPercent() {
        return percent;
    }

    public void setValueTextOverride(@Nullable String text) {
        if (text == null ? valueOverride == null : text.equals(valueOverride)) return;
        this.valueOverride = text;
        invalidate();
    }

    public void setOnKnobChangedListener(@Nullable OnKnobChangedListener listener) {
        this.listener = listener;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        float cx = w * 0.5f;
        float cy = h * 0.44f;
        float r = Math.min(w, h) * 0.34f;
        capShader = new LinearGradient(
                cx - r, cy - r, cx + r, cy + r,
                new int[]{0xFF6B7380, 0xFF282D35, 0xFF101318, 0xFF424954},
                new float[]{0f, 0.42f, 0.78f, 1f},
                Shader.TileMode.CLAMP);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            activePointerId = event.getPointerId(0);
            dragAccumPx = 0f;
            lastTouchY = event.getY();
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        } else if (action == MotionEvent.ACTION_MOVE) {
            int idx = event.findPointerIndex(activePointerId);
            if (idx < 0) return true;
            float dy = lastTouchY - event.getY(idx);
            lastTouchY = event.getY(idx);
            dragAccumPx += dy;
            int delta = Math.round(dragAccumPx / (1.8f * density));
            if (delta != 0) {
                dragAccumPx -= delta * 1.8f * density;
                int next = Math.max(0, Math.min(100, percent + delta));
                if (next != percent) {
                    percent = next;
                    if (listener != null) listener.onValueChanged(percent, true);
                    invalidate();
                }
            }
            return true;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
                || (action == MotionEvent.ACTION_POINTER_UP
                    && event.getPointerId(event.getActionIndex()) == activePointerId)) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            activePointerId = -1;
            dragAccumPx = 0f;
            if (action == MotionEvent.ACTION_UP) performClick();
            return true;
        }
        return super.onTouchEvent(event);
    }

    @Override
    public boolean performClick() { return super.performClick(); }

    @Override
    protected void onDetachedFromWindow() {
        activePointerId = -1;
        dragAccumPx = 0f;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float cx = w * 0.5f;
        float bottomReserve = valueOverride != null ? 21f * density : 14f * density;
        float usableH = h - bottomReserve;
        float cy = usableH * 0.50f;
        float r = Math.min(w * 0.33f, usableH * 0.36f);

        // Radial studio tick ring around knob
        int ticks = largeStyle ? 21 : 11;
        float tIn = r + 3.0f * density;
        float tOut = r + (largeStyle ? 6.8f : 5.2f) * density;
        for (int i = 0; i < ticks; i++) {
            float f = i / (float) (ticks - 1);
            double rad = Math.toRadians(135f + f * 270f);
            boolean major = largeStyle ? (i % 4 == 0) : (i % 2 == 0);
            tickPaint.setStrokeWidth((major ? 1.5f : 0.9f) * density);
            tickPaint.setColor(f <= (percent / 100f) + 0.01f ? 0xFFFFB347 : 0x88CBD5E1);
            canvas.drawLine(
                    cx + (float) Math.cos(rad) * tIn,
                    cy + (float) Math.sin(rad) * tIn,
                    cx + (float) Math.cos(rad) * (major ? tOut : tOut - 1.4f * density),
                    cy + (float) Math.sin(rad) * (major ? tOut : tOut - 1.4f * density),
                    tickPaint);
        }

        // Drop shadow + black knurled skirt
        canvas.drawCircle(cx, cy + 2.5f * density, r + 1.5f * density, shadowPaint);
        canvas.drawCircle(cx, cy, r + 1.2f * density, skirtPaint);

        // Machined knurl grooves around small/medium knobs
        int grooves = largeStyle ? 28 : 16;
        tickPaint.setStrokeWidth(1.0f * density);
        tickPaint.setColor(0x55FFFFFF);
        for (int i = 0; i < grooves; i++) {
            double rad = Math.toRadians((i * 360f) / grooves);
            canvas.drawLine(
                    cx + (float) Math.cos(rad) * (r * 0.86f),
                    cy + (float) Math.sin(rad) * (r * 0.86f),
                    cx + (float) Math.cos(rad) * (r * 1.01f),
                    cy + (float) Math.sin(rad) * (r * 1.01f),
                    tickPaint);
        }

        // Brushed dark aluminum center face
        capPaint.setShader(capShader);
        canvas.drawCircle(cx, cy, r * 0.88f, capPaint);
        capPaint.setShader(null);
        canvas.drawCircle(cx, cy, r * 0.88f, rimPaint);

        // High-contrast crisp white indicator stripe
        double pRad = Math.toRadians(135f + (percent / 100f) * 270f);
        pointerPaint.setStrokeWidth((largeStyle ? 3.2f : 2.2f) * density);
        canvas.drawLine(
                cx + (float) Math.cos(pRad) * (r * 0.18f),
                cy + (float) Math.sin(pRad) * (r * 0.18f),
                cx + (float) Math.cos(pRad) * (r * 0.84f),
                cy + (float) Math.sin(pRad) * (r * 0.84f),
                pointerPaint);

        labelPaint.setTextSize((largeStyle ? 9.5f : 7.6f) * density);
        canvas.drawText(label, cx, h - (valueOverride != null ? 11f : 3.5f) * density, labelPaint);
        if (valueOverride != null) {
            canvas.drawText(valueOverride, cx, h - 2.0f * density, valuePaint);
        }
    }
}
