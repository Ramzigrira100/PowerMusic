package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.Nullable;

/**
 * 24-band Pink -> Cyan NeonWave V2 live spectrum analyzer with peak caps.
 */
public class NeonWaveV2SpectrumBarsView extends View {

    private static final int BAR_COUNT = 24;
    private final float[] barLevels = new float[BAR_COUNT];
    private final float[] targetLevels = new float[BAR_COUNT];
    private final float[] peakLevels = new float[BAR_COUNT];
    private final int[] barColors = new int[BAR_COUNT];
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint peakPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();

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
        barPaint.setStyle(Paint.Style.FILL);
        peakPaint.setStyle(Paint.Style.FILL);
        peakPaint.setColor(0xCCFFFFFF);

        for (int i = 0; i < BAR_COUNT; i++) {
            float t = i / (float) (BAR_COUNT - 1);
            barColors[i] = lerpColor(0xFFFF4FD8, 0xFF35E0FF, t);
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
            barPaint.setShader(new LinearGradient(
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
        // Time-based ballistics (attack ~14ms tau, decay ~59ms tau) so response
        // no longer depends on the spectrum-data frame rate.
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

        float gap = 2.2f * density;
        float totalGap = gap * (BAR_COUNT - 1);
        float barW = Math.max(2f * density, (w - totalGap) / BAR_COUNT);
        float maxH = h - 3f * density;

        for (int i = 0; i < BAR_COUNT; i++) {
            float val = playing ? barLevels[i] : 0f;
            if (!playing) {
                peakLevels[i] = Math.max(0f, peakLevels[i] - dt * 0.45f);
            }
            // 2dp stub is the scale baseline only; height above it is exactly val.
            float bh = Math.max(2f * density, maxH * Math.max(0f, Math.min(1f, val)));
            float x = i * (barW + gap);
            float top = h - bh;
            barRect.set(x, top, x + barW, h);
            canvas.drawRoundRect(barRect, barW * 0.45f, barW * 0.45f, barPaint);

            float peakY = h - Math.max(bh, maxH * Math.max(0f, Math.min(1f, peakLevels[i])));
            peakPaint.setColor((barColors[i] & 0x00FFFFFF) | 0xDD000000);
            barRect.set(x, Math.max(0f, peakY - 2f * density), x + barW, Math.max(2f * density, peakY));
            canvas.drawRoundRect(barRect, density, density, peakPaint);
        }
    }
}
