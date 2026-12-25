package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Locale;

/**
 * Centerpiece 3D stacked concentric arc matrix & convex glass BPM OLED dial
 * matching STANIC//BEAST. 8 rings react strictly to 8 real FFT frequency groups;
 * the laser playhead arm tracks real playback progress; the core shows real BPM/key.
 */
public class StanicConcentricRingView extends View {

    private static final int RING_COUNT = 8;
    private static final int[] RING_COLORS = {
            0xFF38BDF8, // cyan
            0xFF60A5FA, // blue
            0xFFA855F7, // purple
            0xFFE879F9, // magenta
            0xFFEAB308, // amber
            0xFF2EE6D6, // teal
            0xFF4ADE80, // green
            0xFF84CC16  // lime
    };

    private final float density;
    private final float[] ringEnergy = new float[RING_COUNT];
    private float playProgress = 0f;
    private float liveBpm = 0f;
    private String keyLabel = "";
    private boolean playing = false;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint coreRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bpmPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private Shader coreShader;
    private int cachedW = -1;
    private int cachedBpmTenths = Integer.MIN_VALUE;
    private String cachedBpmStr = "--.-";
    private int cachedH = -1;

    public StanicConcentricRingView(Context context) {
        this(context, null);
    }

    public StanicConcentricRingView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public StanicConcentricRingView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;

        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setColor(0x28334155);
        trackPaint.setStrokeWidth(Math.max(1.2f, 1.8f * density));

        shadowArcPaint.setStyle(Paint.Style.STROKE);
        shadowArcPaint.setStrokeCap(Paint.Cap.ROUND);
        shadowArcPaint.setColor(0x55000000);

        glowArcPaint.setStyle(Paint.Style.STROKE);
        glowArcPaint.setStrokeCap(Paint.Cap.ROUND);

        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);

        specArcPaint.setStyle(Paint.Style.STROKE);
        specArcPaint.setStrokeCap(Paint.Cap.ROUND);
        specArcPaint.setColor(0x66FFFFFF);
        specArcPaint.setStrokeWidth(Math.max(0.9f, 1.1f * density));

        handGlowPaint.setColor(0x552EE6D6);
        handGlowPaint.setStrokeWidth(Math.max(3.6f, 4.8f * density));
        handGlowPaint.setStrokeCap(Paint.Cap.ROUND);

        handPaint.setColor(0xFF8CF7EE);
        handPaint.setStrokeWidth(Math.max(1.5f, 1.9f * density));
        handPaint.setStrokeCap(Paint.Cap.ROUND);

        tipPaint.setColor(0xFFFFFFFF);

        coreRimPaint.setStyle(Paint.Style.STROKE);
        coreRimPaint.setStrokeWidth(Math.max(1.3f, 1.9f * density));
        coreRimPaint.setColor(0xFF9333EA);

        bpmPaint.setTextAlign(Paint.Align.CENTER);
        bpmPaint.setTextSize(19f * density);
        bpmPaint.setFakeBoldText(true);
        bpmPaint.setColor(0xFFF8FAFC);

        subPaint.setTextAlign(Paint.Align.CENTER);
        subPaint.setTextSize(8.2f * density);
        subPaint.setColor(0xFF94A3B8);
    }

    public void updateState(boolean playing, float progress0to1, float bpm, @Nullable String keyText) {
        this.playing = playing;
        this.playProgress = Math.max(0f, Math.min(1f, progress0to1));
        this.liveBpm = Float.isFinite(bpm) && bpm > 0f ? bpm : 0f;
        this.keyLabel = keyText != null ? keyText : "";
        invalidate();
    }

    public void updateSpectrum(@Nullable float[] bars) {
        if (!playing || bars == null || bars.length == 0) {
            for (int i = 0; i < RING_COUNT; i++) ringEnergy[i] *= 0.85f;
            invalidate();
            return;
        }
        for (int i = 0; i < RING_COUNT; i++) {
            int start = (i * bars.length) / RING_COUNT;
            int end = Math.max(start + 1, ((i + 1) * bars.length) / RING_COUNT);
            float sum = 0f;
            for (int k = start; k < Math.min(end, bars.length); k++) sum += bars[k];
            float avg = Math.max(0f, Math.min(1f, sum / Math.max(1, end - start)));
            ringEnergy[i] += (avg - ringEnergy[i]) * (avg > ringEnergy[i] ? 0.50f : 0.18f);
        }
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float maxR = Math.min(w, h) * 0.48f;
        float coreR = maxR * 0.36f;
        float step = (maxR - coreR - 6f * density) / RING_COUNT;

        if (cachedW != (int) w || cachedH != (int) h || coreShader == null) {
            cachedW = (int) w;
            cachedH = (int) h;
            coreShader = new RadialGradient(
                    cx - coreR * 0.30f, cy - coreR * 0.32f, coreR * 1.32f,
                    new int[]{0xFF202636, 0xFF0C1019, 0xFF05070C},
                    new float[]{0f, 0.58f, 1f},
                    Shader.TileMode.CLAMP);
        }

        // 8 concentric 3D stacked glowing multi-color rings driven by real FFT bands
        float strokeW = Math.max(1.8f, step * 0.46f);
        arcPaint.setStrokeWidth(strokeW);
        glowArcPaint.setStrokeWidth(strokeW * 2.0f);
        shadowArcPaint.setStrokeWidth(strokeW + 1.0f * density);
        float sOff = 1.4f * density;

        for (int i = 0; i < RING_COUNT; i++) {
            float r = coreR + 6f * density + i * step;
            oval.set(cx - r, cy - r, cx + r, cy + r);
            canvas.drawCircle(cx, cy, r, trackPaint);

            float lvl = ringEnergy[i];
            float sweep = Math.max(18f, 36f + lvl * 285f);
            float startDeg = -90f + playProgress * 360f + i * 28f;
            int col = RING_COLORS[i];
            int alpha = playing ? Math.min(255, Math.round(92 + lvl * 163)) : 80;

            // Drop shadow layer for floating 3D separation
            oval.offset(sOff * 0.6f, sOff);
            canvas.drawArc(oval, startDeg, sweep, false, shadowArcPaint);
            oval.offset(-sOff * 0.6f, -sOff);

            // Soft outer neon halo
            if (lvl > 0.08f) {
                glowArcPaint.setColor((Math.round(alpha * 0.28f) << 24) | (col & 0x00FFFFFF));
                canvas.drawArc(oval, startDeg, sweep, false, glowArcPaint);
            }
            arcPaint.setColor((alpha << 24) | (col & 0x00FFFFFF));
            canvas.drawArc(oval, startDeg, sweep, false, arcPaint);

            // Specular highlight lip on bright active arcs
            if (lvl > 0.22f) {
                canvas.drawArc(oval, startDeg + 4f, Math.min(40f, sweep * 0.36f), false, specArcPaint);
            }
        }

        // Glowing radar laser playhead arm tracking real playback progress
        double handRad = Math.toRadians(-90f + playProgress * 360f);
        float hx0 = cx + (float) Math.cos(handRad) * coreR;
        float hy0 = cy + (float) Math.sin(handRad) * coreR;
        float hx1 = cx + (float) Math.cos(handRad) * maxR;
        float hy1 = cy + (float) Math.sin(handRad) * maxR;
        canvas.drawLine(hx0, hy0, hx1, hy1, handGlowPaint);
        canvas.drawLine(hx0, hy0, hx1, hy1, handPaint);
        canvas.drawCircle(hx1, hy1, 2.4f * density, tipPaint);

        // 3D Convex glass OLED readout core (real BPM + state + key)
        corePaint.setShader(coreShader);
        canvas.drawCircle(cx, cy, coreR, corePaint);
        coreRimPaint.setColor(playing ? 0xFFA855F7 : 0x55475569);
        canvas.drawCircle(cx, cy, coreR, coreRimPaint);

        oval.set(cx - coreR + 2.5f * density, cy - coreR + 2.5f * density,
                cx + coreR - 2.5f * density, cy + coreR - 2.5f * density);
        specArcPaint.setColor(0x40FFFFFF);
        canvas.drawArc(oval, 200f, 82f, false, specArcPaint);
        specArcPaint.setColor(0x66FFFFFF);

        subPaint.setColor(0xFF94A3B8);
        canvas.drawText("BPM", cx, cy - 13f * density, subPaint);
        bpmPaint.setColor(liveBpm > 0f ? 0xFFF8FAFC : 0xFF64748B);
        int bpmTenths = liveBpm > 0f ? Math.round(liveBpm * 10f) : -1;
        if (bpmTenths != cachedBpmTenths) {
            cachedBpmTenths = bpmTenths;
            cachedBpmStr = bpmTenths >= 0
                    ? String.format(Locale.US, "%.1f", bpmTenths / 10f) : "--.-";
        }
        String bpmStr = cachedBpmStr;
        canvas.drawText(bpmStr, cx, cy + 7f * density, bpmPaint);
        subPaint.setColor(playing ? 0xFF4ADE80 : 0xFF64748B);
        String status = !keyLabel.isEmpty() ? keyLabel : (playing ? "PLAYING" : "STOPPED");
        canvas.drawText(status, cx, cy + 20f * density, subPaint);
    }
}
