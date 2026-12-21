package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.Nullable;

/**
 * Dual-mode NeonWave V2 live trace canvas:
 *  - MODE_DSP_TRACE: Horizontal Pink -> Purple -> Cyan oscilloscope/DSP response wave
 *  - MODE_LAYERS_DUAL: Overlapping Cyan + Pink phase waves for EQ/Layers bay
 */
public class NeonWaveV2WaveView extends View {

    public static final int MODE_DSP_TRACE = 0;
    public static final int MODE_LAYERS_DUAL = 1;

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint primaryPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint secondaryPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path pathPrimary = new Path();
    private final Path pathSecondary = new Path();

    private float density = 1f;
    private int mode = MODE_DSP_TRACE;
    private boolean playing = false;
    private boolean bypassed = false;
    private float energy = 0f;
    private float bassEnergy = 0f;
    private float phase = 0f;
    private long lastMs = 0L;
    private boolean externallyDriven60fps = false;

    public NeonWaveV2WaveView(Context context) {
        super(context);
        init(context);
    }

    public NeonWaveV2WaveView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public NeonWaveV2WaveView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;

        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(1f * density);
        gridPaint.setColor(0x16FFFFFF);

        primaryPaint.setStyle(Paint.Style.STROKE);
        primaryPaint.setStrokeCap(Paint.Cap.ROUND);
        primaryPaint.setStrokeJoin(Paint.Join.ROUND);
        primaryPaint.setStrokeWidth(2.4f * density);

        secondaryPaint.setStyle(Paint.Style.STROKE);
        secondaryPaint.setStrokeCap(Paint.Cap.ROUND);
        secondaryPaint.setStrokeJoin(Paint.Join.ROUND);
        secondaryPaint.setStrokeWidth(1.9f * density);
        secondaryPaint.setColor(0xFFFF4FD8);
    }

    public void setWaveMode(int mode) {
        this.mode = mode;
        rebuildShaders(getWidth());
        invalidate();
    }

    public void setPlaying(boolean playing) {
        if (this.playing != playing) {
            this.playing = playing;
            invalidate();
        }
    }

    public void setBypassed(boolean bypassed) {
        if (this.bypassed != bypassed) {
            this.bypassed = bypassed;
            invalidate();
        }
    }

    public void setExternallyDriven60fps(boolean external) {
        this.externallyDriven60fps = external;
    }

    public void stepUnifiedRenderFrame() {
        if (isShown() && getVisibility() == VISIBLE && playing) {
            invalidate();
        }
    }

    public void updateTelemetry(float energy, float bassEnergy) {
        this.energy = Float.isFinite(energy) ? Math.max(0f, Math.min(1f, energy)) : 0f;
        this.bassEnergy = Float.isFinite(bassEnergy) ? Math.max(0f, Math.min(1f, bassEnergy)) : 0f;
        if (!externallyDriven60fps && isShown()) {
            invalidate();
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        rebuildShaders(w);
    }

    private void rebuildShaders(int w) {
        if (w <= 0) return;
        if (mode == MODE_DSP_TRACE) {
            primaryPaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{0xFFFF4FD8, 0xFF9B6BFF, 0xFF35E0FF},
                    null,
                    Shader.TileMode.CLAMP
            ));
        } else {
            primaryPaint.setShader(null);
            primaryPaint.setColor(0xFF35E0FF);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        long now = SystemClock.uptimeMillis();
        if (lastMs == 0L) lastMs = now;
        float dt = Math.min(0.05f, Math.max(0.005f, (now - lastMs) / 1000f));
        lastMs = now;
        if (playing) {
            phase += dt * (mode == MODE_DSP_TRACE ? 5.2f : 3.6f);
        }

        float midY = h * 0.5f;
        canvas.drawLine(0f, midY, w, midY, gridPaint);

        int steps = 40;
        if (mode == MODE_DSP_TRACE) {
            primaryPaint.setAlpha(bypassed ? 90 : 255);
            pathPrimary.reset();
            // Decorative trace shape only: amplitude is exactly proportional to
            // the measured energy (flat line in silence / when paused / bypassed).
            float amp = (bypassed || !playing) ? 0f : h * 0.40f * energy;
            for (int i = 0; i <= steps; i++) {
                float t = i / (float) steps;
                float x = t * w;
                float envelope = (float) Math.sin(t * Math.PI);
                float y = midY + amp * envelope * (
                        (float) Math.sin(t * 14f + phase) * 0.65f
                                + (float) Math.cos(t * 23f - phase * 1.4f) * 0.35f);
                if (i == 0) pathPrimary.moveTo(x, y);
                else pathPrimary.lineTo(x, y);
            }
            canvas.drawPath(pathPrimary, primaryPaint);
        } else {
            pathPrimary.reset();
            pathSecondary.reset();
            float amp1 = playing ? h * 0.40f * energy : 0f;
            float amp2 = playing ? h * 0.37f * bassEnergy : 0f;
            for (int i = 0; i <= steps; i++) {
                float t = i / (float) steps;
                float x = t * w;
                float y1 = midY + amp1 * (float) Math.sin(t * 10f + phase);
                float y2 = midY + amp2 * (float) Math.sin(t * 12f - phase * 1.3f + 1.2f);
                if (i == 0) {
                    pathPrimary.moveTo(x, y1);
                    pathSecondary.moveTo(x, y2);
                } else {
                    pathPrimary.lineTo(x, y1);
                    pathSecondary.lineTo(x, y2);
                }
            }
            canvas.drawPath(pathSecondary, secondaryPaint);
            canvas.drawPath(pathPrimary, primaryPaint);
        }
    }
}
