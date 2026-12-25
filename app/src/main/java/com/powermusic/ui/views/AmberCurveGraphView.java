package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.Nullable;

/**
 * Luminous burnt-orange spectrum & EQ curve display for 04 Amber Ember Console.
 * Renders real post-DSP spectrum bars smoothly as a glowing orange lab curve.
 * Shows honest flat baseline when paused or silent.
 */
public class AmberCurveGraphView extends View {

    private static final int BAR_COUNT = 24;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint curveGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint curveCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint nodeGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint nodeCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint eqPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF panelRect = new RectF();
    private final Path curvePath = new Path();
    private final Path fillPath = new Path();
    private final Path eqPath = new Path();

    private final float[] targetBars = new float[BAR_COUNT];
    private final float[] displayBars = new float[BAR_COUNT];
    private final float[] eqCurveDb = new float[BAR_COUNT];

    private boolean playing = false;
    private boolean hasEqCurve = false;
    private boolean externallyDriven60fps = false;
    private float density = 1f;
    private Shader fillShader;

    public AmberCurveGraphView(Context context) {
        super(context);
        init(context);
    }

    public AmberCurveGraphView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public AmberCurveGraphView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;

        bgPaint.setStyle(Paint.Style.FILL);
        bgPaint.setColor(0xFF0D0F14);

        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(1.2f * density);
        borderPaint.setColor(0x55FF6A1A);

        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(0.8f * density);
        gridPaint.setColor(0x1EFFFFFF);
        gridPaint.setPathEffect(new DashPathEffect(new float[]{3f * density, 4f * density}, 0f));

        curveGlowPaint.setStyle(Paint.Style.STROKE);
        curveGlowPaint.setStrokeCap(Paint.Cap.ROUND);
        curveGlowPaint.setStrokeJoin(Paint.Join.ROUND);
        curveGlowPaint.setStrokeWidth(5.5f * density);
        curveGlowPaint.setColor(0x4CFF6A1A);

        curveCorePaint.setStyle(Paint.Style.STROKE);
        curveCorePaint.setStrokeCap(Paint.Cap.ROUND);
        curveCorePaint.setStrokeJoin(Paint.Join.ROUND);
        curveCorePaint.setStrokeWidth(2.0f * density);
        curveCorePaint.setColor(0xFFFFA847);

        eqPaint.setStyle(Paint.Style.STROKE);
        eqPaint.setStrokeWidth(1.1f * density);
        eqPaint.setColor(0x66FFB02E);
        eqPaint.setPathEffect(new DashPathEffect(new float[]{4f * density, 3f * density}, 0f));

        fillPaint.setStyle(Paint.Style.FILL);

        pipPaint.setStyle(Paint.Style.FILL);
        pipPaint.setColor(0xCCFF6A1A);

        nodeGlowPaint.setStyle(Paint.Style.FILL);
        nodeGlowPaint.setColor(0x66FF6A1A);

        nodeCorePaint.setStyle(Paint.Style.FILL);
        nodeCorePaint.setColor(0xFFFFE5B8);

        labelPaint.setTextSize(7.2f * density);
        labelPaint.setTypeface(Typeface.MONOSPACE);
        labelPaint.setColor(0x8894A3B8);
    }

    public void setPlaying(boolean playing) {
        if (this.playing == playing) return;
        this.playing = playing;
        if (!playing) {
            for (int i = 0; i < BAR_COUNT; i++) targetBars[i] = 0f;
        }
        invalidate();
    }

    public void setExternallyDriven60fps(boolean external) {
        this.externallyDriven60fps = external;
    }

    public void updateSpectrum(@Nullable float[] bars) {
        if (bars != null && bars.length > 0 && playing) {
            for (int i = 0; i < BAR_COUNT; i++) {
                int src = Math.min(bars.length - 1, (i * bars.length) / BAR_COUNT);
                targetBars[i] = Math.max(0f, Math.min(1f, bars[src]));
            }
        } else if (!playing) {
            for (int i = 0; i < BAR_COUNT; i++) targetBars[i] = 0f;
        }
        if (!externallyDriven60fps) {
            stepSmooth();
            invalidate();
        }
    }

    public void setEqBandsDb(@Nullable float[] gains10) {
        if (gains10 == null || gains10.length < 10) return;
        hasEqCurve = true;
        for (int i = 0; i < BAR_COUNT; i++) {
            float pos = (i / (float) (BAR_COUNT - 1)) * 9f;
            int i0 = Math.min(9, (int) Math.floor(pos));
            int i1 = Math.min(9, i0 + 1);
            float f = pos - i0;
            eqCurveDb[i] = gains10[i0] * (1f - f) + gains10[i1] * f;
        }
        invalidate();
    }

    public void stepUnifiedRenderFrame() {
        if (stepSmooth()) {
            invalidate();
        }
    }

    private boolean stepSmooth() {
        boolean changed = false;
        for (int i = 0; i < BAR_COUNT; i++) {
            float t = playing ? targetBars[i] : 0f;
            float rate = t > displayBars[i] ? 0.45f : 0.16f;
            float next = displayBars[i] + (t - displayBars[i]) * rate;
            if (next < 0.004f) next = 0f;
            if (Math.abs(next - displayBars[i]) > 0.003f) {
                changed = true;
            }
            displayBars[i] = next;
        }
        return changed;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        fillShader = new LinearGradient(
                0f, h * 0.15f, 0f, h * 0.90f,
                new int[]{0x58FF6A1A, 0x1CFF6A1A, 0x00FF6A1A},
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float pad = 1.5f * density;
        panelRect.set(pad, pad, w - pad, h - pad);
        float corner = 10f * density;
        canvas.drawRoundRect(panelRect, corner, corner, bgPaint);
        canvas.drawRoundRect(panelRect, corner, corner, borderPaint);

        float gx0 = 12f * density;
        float gx1 = w - 12f * density;
        float gy0 = 14f * density;
        float gy1 = h - 18f * density;
        float gw = Math.max(1f, gx1 - gx0);
        float gh = Math.max(1f, gy1 - gy0);

        // Lab crosshair dashed grid
        for (int r = 0; r <= 3; r++) {
            float y = gy0 + gh * (r / 3f);
            canvas.drawLine(gx0, y, gx1, y, gridPaint);
        }
        for (int c = 1; c <= 3; c++) {
            float x = gx0 + gw * (c / 4f);
            canvas.drawLine(x, gy0, x, gy1, gridPaint);
        }

        // Optional subtle EQ response dashed overlay
        if (hasEqCurve) {
            eqPath.reset();
            for (int i = 0; i < BAR_COUNT; i++) {
                float x = gx0 + (i / (float) (BAR_COUNT - 1)) * gw;
                float norm = Math.max(0f, Math.min(1f, (eqCurveDb[i] + 15f) / 30f));
                float y = gy1 - norm * gh;
                if (i == 0) eqPath.moveTo(x, y);
                else eqPath.lineTo(x, y);
            }
            canvas.drawPath(eqPath, eqPaint);
        }

        // Smooth cubic curve from real spectrum bars
        curvePath.reset();
        fillPath.reset();
        float baseLineY = gy1;
        float prevX = gx0;
        float prevY = baseLineY;
        int peakIdx = 0;
        float peakVal = 0f;

        for (int i = 0; i < BAR_COUNT; i++) {
            float v = displayBars[i];
            if (v > peakVal) {
                peakVal = v;
                peakIdx = i;
            }
            float x = gx0 + (i / (float) (BAR_COUNT - 1)) * gw;
            float y = baseLineY - v * (gh * 0.88f) - 1.5f * density;
            if (i == 0) {
                curvePath.moveTo(x, y);
                fillPath.moveTo(x, baseLineY);
                fillPath.lineTo(x, y);
            } else {
                float midX = (prevX + x) * 0.5f;
                curvePath.cubicTo(midX, prevY, midX, y, x, y);
                fillPath.cubicTo(midX, prevY, midX, y, x, y);
            }
            prevX = x;
            prevY = y;
        }
        fillPath.lineTo(gx1, baseLineY);
        fillPath.close();

        if (peakVal > 0.01f) {
            fillPaint.setShader(fillShader);
            canvas.drawPath(fillPath, fillPaint);
        }
        canvas.drawPath(curvePath, curveGlowPaint);
        canvas.drawPath(curvePath, curveCorePaint);

        // Glowing peak node dot (real spectral peak)
        if (peakVal > 0.02f) {
            float px = gx0 + (peakIdx / (float) (BAR_COUNT - 1)) * gw;
            float py = baseLineY - peakVal * (gh * 0.88f) - 1.5f * density;
            canvas.drawCircle(px, py, 7.5f * density, nodeGlowPaint);
            canvas.drawCircle(px, py, 3.0f * density, nodeCorePaint);
        }

        // Bottom vertical amber accent energy pips (low/mid/high)
        float pipY1 = h - 5f * density;
        for (int k = 0; k < 3; k++) {
            int s0 = k * 8;
            float avg = 0f;
            for (int j = s0; j < s0 + 8 && j < BAR_COUNT; j++) avg += displayBars[j];
            avg /= 8f;
            float pipX = gx0 + gw * (0.20f + k * 0.30f);
            float pipH = Math.max(2f * density, avg * 11f * density);
            canvas.drawRoundRect(pipX - 1.6f * density, pipY1 - pipH, pipX + 1.6f * density, pipY1,
                    1.2f * density, 1.2f * density, pipPaint);
        }

        // Subtle axis labels
        labelPaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("60Hz", gx0, h - 4.5f * density, labelPaint);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("1kHz", (gx0 + gx1) * 0.5f, h - 4.5f * density, labelPaint);
        labelPaint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText("16kHz", gx1, h - 4.5f * density, labelPaint);
    }
}
