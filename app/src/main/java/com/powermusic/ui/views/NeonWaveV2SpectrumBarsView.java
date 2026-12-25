package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.Nullable;

/**
 * 24-band Pink -> Violet -> Cyan 3D isometric extruded spectrum analyzer with
 * bright angled top caps, darkened right depth side faces, mirror floor reflection,
 * and floating 3D peak caps — strictly driven by real tap spectrum data.
 */
public class NeonWaveV2SpectrumBarsView extends View {

    private static final int BAR_COUNT = 24;
    private final float[] barLevels = new float[BAR_COUNT];
    private final float[] targetLevels = new float[BAR_COUNT];
    private final float[] peakLevels = new float[BAR_COUNT];
    private final int[] barColors = new int[BAR_COUNT];
    private final int[] barSideColors = new int[BAR_COUNT];
    private final int[] barTopColors = new int[BAR_COUNT];

    private final Paint barFrontPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barSidePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barTopPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint reflPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint floorLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint peakFrontPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint peakTopPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path facePath = new Path();

    private float density = 1f;
    private boolean playing = false;
    private long lastDrawMs = 0L;
    private boolean externallyDriven60fps = false;

    public NeonWaveV2SpectrumBarsView(Context context) {
        super(context);
        init(context);
    }

    public NeonWaveV2SpectrumBarsView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public NeonWaveV2SpectrumBarsView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        barFrontPaint.setStyle(Paint.Style.FILL);
        barSidePaint.setStyle(Paint.Style.FILL);
        barTopPaint.setStyle(Paint.Style.FILL);
        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStrokeWidth(Math.max(0.7f, 0.8f * density));
        edgePaint.setColor(0x58FFFFFF);
        reflPaint.setStyle(Paint.Style.FILL);
        floorLinePaint.setStyle(Paint.Style.STROKE);
        floorLinePaint.setStrokeWidth(Math.max(0.8f, 1.0f * density));
        floorLinePaint.setColor(0x3035E0FF);
        peakFrontPaint.setStyle(Paint.Style.FILL);
        peakTopPaint.setStyle(Paint.Style.FILL);
        peakTopPaint.setColor(0xF0FFFFFF);

        for (int i = 0; i < BAR_COUNT; i++) {
            float t = i / (float) (BAR_COUNT - 1);
            int base = lerpColor(0xFFFF4FD8, 0xFF35E0FF, t);
            barColors[i] = base;
            barSideColors[i] = darken(base, 0.42f);
            barTopColors[i] = lighten(base, 0.42f);
            barLevels[i] = 0f;
            targetLevels[i] = 0f;
            peakLevels[i] = 0f;
        }
    }

    private static int lerpColor(int a, int b, float t) {
        int aa = Color.alpha(a), ar = Color.red(a), ag = Color.green(a), ab = Color.blue(a);
        int ba = Color.alpha(b), br = Color.red(b), bg = Color.green(b), bb = Color.blue(b);
        return Color.argb(
                Math.round(aa + (ba - aa) * t),
                Math.round(ar + (br - ar) * t),
                Math.round(ag + (bg - ag) * t),
                Math.round(ab + (bb - ab) * t)
        );
    }

    private static int darken(int c, float factor) {
        return Color.rgb(
                Math.max(0, Math.round(Color.red(c) * factor)),
                Math.max(0, Math.round(Color.green(c) * factor)),
                Math.max(0, Math.round(Color.blue(c) * factor))
        );
    }

    private static int lighten(int c, float factor) {
        return Color.rgb(
                Math.min(255, Math.round(Color.red(c) + (255 - Color.red(c)) * factor)),
                Math.min(255, Math.round(Color.green(c) + (255 - Color.green(c)) * factor)),
                Math.min(255, Math.round(Color.blue(c) + (255 - Color.blue(c)) * factor))
        );
    }

    public void setPlaying(boolean playing) {
        if (this.playing != playing) {
            this.playing = playing;
            invalidate();
        }
    }

    public void setExternallyDriven60fps(boolean external) {
        this.externallyDriven60fps = external;
    }

    public void stepUnifiedRenderFrame() {
        if (!isShown() || getVisibility() != VISIBLE) return;
        if (playing) {
            invalidate();
            return;
        }
        for (int i = 0; i < BAR_COUNT; i++) {
            if (barLevels[i] > 0.004f || peakLevels[i] > 0.004f) {
                invalidate();
                return;
            }
        }
    }

    /** Bars are the tap's true band norms: shown exactly, no floor/energy mix/boost. */
    public void updateSpectrum(@Nullable float[] rawBars, float energy) {
        if (rawBars != null && rawBars.length > 0) {
            for (int i = 0; i < BAR_COUNT; i++) {
                int srcIdx = Math.min(rawBars.length - 1, Math.round((i / (float) (BAR_COUNT - 1)) * (rawBars.length - 1)));
                float v = rawBars[srcIdx];
                targetLevels[i] = playing && Float.isFinite(v)
                        ? Math.max(0f, Math.min(1f, v))
                        : 0f;
            }
        }
        if (!externallyDriven60fps && isShown()) {
            invalidate();
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0) {
            barFrontPaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{0xFFFF4FD8, 0xFF9B6BFF, 0xFF35E0FF},
                    null,
                    Shader.TileMode.CLAMP
            ));
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        long now = SystemClock.uptimeMillis();
        if (lastDrawMs == 0L) lastDrawMs = now;
        float dt = Math.min(0.05f, Math.max(0.005f, (now - lastDrawMs) / 1000f));
        lastDrawMs = now;

        float rise = 1f - (float) Math.exp(-dt * 70.0);
        float fall = 1f - (float) Math.exp(-dt * 17.0);
        for (int i = 0; i < BAR_COUNT; i++) {
            float target = playing ? targetLevels[i] : 0f;
            barLevels[i] += (target - barLevels[i]) * (target > barLevels[i] ? rise : fall);
            if (barLevels[i] >= peakLevels[i]) {
                peakLevels[i] = barLevels[i];
            } else {
                peakLevels[i] = Math.max(barLevels[i], peakLevels[i] - dt * 0.45f);
            }
        }

        float reflZone = Math.min(8f * density, h * 0.14f);
        float baseY = h - reflZone;
        float rightPad = 4f * density;
        float topPad = 4.5f * density;
        float gap = 2.4f * density;
        float usableW = Math.max(24f, w - rightPad);
        float totalGap = gap * (BAR_COUNT - 1);
        float barW = Math.max(2f * density, (usableW - totalGap) / BAR_COUNT);
        float depthX = Math.min(3.4f * density, Math.max(1.6f * density, barW * 0.42f));
        float depthY = Math.min(3.8f * density, Math.max(1.8f * density, depthX * 0.90f));
        float maxH = Math.max(10f, baseY - topPad - depthY);

        // Subtle glowing floor horizon line
        canvas.drawLine(0f, baseY, w, baseY, floorLinePaint);

        for (int i = 0; i < BAR_COUNT; i++) {
            float val = playing ? barLevels[i] : 0f;
            if (!playing) {
                peakLevels[i] = Math.max(0f, peakLevels[i] - dt * 0.45f);
            }
            float bh = Math.max(2.2f * density, maxH * Math.max(0f, Math.min(1f, val)));
            float x0 = i * (barW + gap);
            float x1 = x0 + barW;
            float top = baseY - bh;

            // Mirror floor reflection below baseline
            if (val > 0.02f) {
                float rh = Math.min(reflZone - 1f * density, bh * 0.28f);
                reflPaint.setColor((barColors[i] & 0x00FFFFFF) | 0x44000000);
                canvas.drawRect(x0, baseY + 1f * density, x1, baseY + 1f * density + rh, reflPaint);
            }

            // Right 3D extruded depth side face
            facePath.reset();
            facePath.moveTo(x1, top);
            facePath.lineTo(x1 + depthX, top - depthY);
            facePath.lineTo(x1 + depthX, baseY - depthY);
            facePath.lineTo(x1, baseY);
            facePath.close();
            barSidePaint.setColor(barSideColors[i]);
            canvas.drawPath(facePath, barSidePaint);

            // Front lit pink->violet->cyan gradient face
            canvas.drawRect(x0, top, x1, baseY, barFrontPaint);

            // Bright angled 3D top cap face
            facePath.reset();
            facePath.moveTo(x0, top);
            facePath.lineTo(x0 + depthX, top - depthY);
            facePath.lineTo(x1 + depthX, top - depthY);
            facePath.lineTo(x1, top);
            facePath.close();
            barTopPaint.setColor(barTopColors[i]);
            canvas.drawPath(facePath, barTopPaint);

            if (val > 0.04f) {
                canvas.drawLine(x0, top, x0, baseY, edgePaint);
            }

            // Floating 3D beveled peak cap
            float pv = Math.max(0f, Math.min(1f, peakLevels[i]));
            if (pv > val + 0.04f && pv > 0.05f) {
                float peakY = baseY - maxH * pv;
                float capH = 2.0f * density;
                peakFrontPaint.setColor((barColors[i] & 0x00FFFFFF) | 0xEE000000);
                canvas.drawRect(x0, Math.max(depthY, peakY - capH), x1, Math.max(depthY + capH, peakY), peakFrontPaint);
                float cyTop = Math.max(depthY, peakY - capH);
                facePath.reset();
                facePath.moveTo(x0, cyTop);
                facePath.lineTo(x0 + depthX, cyTop - depthY * 0.85f);
                facePath.lineTo(x1 + depthX, cyTop - depthY * 0.85f);
                facePath.lineTo(x1, cyTop);
                facePath.close();
                canvas.drawPath(facePath, peakTopPaint);
            }
        }
    }
}
