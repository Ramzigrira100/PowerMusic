package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.Nullable;

/**
 * Hero concentric glowing burnt-orange dial for 04 Amber Ember Console.
 * Pulses strictly from real bass energy; rests dimmed cleanly when paused/idle.
 */
public class AmberRingDialView extends View {

    private final Paint outerRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint innerRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint centerCapPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();
    private final Path playPath = new Path();

    private Shader bodyShader;
    private Shader glowShader;
    private float density = 1f;
    private float bassEnergy = 0f;
    private float smoothBass = 0f;
    private float progressFraction = 0f;
    private boolean playing = false;
    private boolean externallyDriven60fps = false;
    private float glowScale = 1f;

    public AmberRingDialView(Context context) {
        super(context);
        init(context);
    }

    public AmberRingDialView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public AmberRingDialView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;

        outerRingPaint.setStyle(Paint.Style.STROKE);
        outerRingPaint.setStrokeWidth(2.0f * density);
        outerRingPaint.setColor(0xFF0A0B0E);

        glowRingPaint.setStyle(Paint.Style.FILL);
        bodyPaint.setStyle(Paint.Style.FILL);

        innerRimPaint.setStyle(Paint.Style.STROKE);
        innerRimPaint.setStrokeWidth(1.5f * density);
        innerRimPaint.setColor(0xDDFFB02E);

        centerCapPaint.setStyle(Paint.Style.FILL);
        centerCapPaint.setColor(0xFF0D0F13);

        progressArcPaint.setStyle(Paint.Style.STROKE);
        progressArcPaint.setStrokeCap(Paint.Cap.ROUND);
        progressArcPaint.setStrokeWidth(3.2f * density);
        progressArcPaint.setColor(0xFFFF7A1F);

        glyphPaint.setStyle(Paint.Style.FILL);
        glyphPaint.setColor(0xFFFFEDD5);

        setClickable(true);
        setFocusable(true);
    }

    public void setPlaying(boolean playing) {
        if (this.playing == playing) return;
        this.playing = playing;
        if (!playing) {
            this.bassEnergy = 0f;
            this.smoothBass = 0f;
            this.glowScale = 0.22f;
        }
        invalidate();
    }

    public void setBassEnergy(float energy) {
        this.bassEnergy = Float.isNaN(energy) ? 0f : Math.max(0f, Math.min(1f, energy));
        if (!externallyDriven60fps) {
            stepSmooth();
            invalidate();
        }
    }

    public void setProgressFraction(float fraction) {
        float clamped = Float.isNaN(fraction) ? 0f : Math.max(0f, Math.min(1f, fraction));
        if (Math.abs(clamped - progressFraction) >= 0.002f) {
            progressFraction = clamped;
            invalidate();
        }
    }

    public void setExternallyDriven60fps(boolean external) {
        this.externallyDriven60fps = external;
    }

    public void stepUnifiedRenderFrame() {
        float prev = smoothBass;
        stepSmooth();
        if (Math.abs(smoothBass - prev) > 0.004f) {
            invalidate();
        }
    }

    private void stepSmooth() {
        float target = playing ? bassEnergy : 0f;
        float rate = target > smoothBass ? 0.42f : 0.14f;
        smoothBass += (target - smoothBass) * rate;
        if (smoothBass < 0.004f) smoothBass = 0f;
        glowScale = playing ? (0.48f + 0.52f * smoothBass) : 0.22f;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float r = Math.min(w, h) * 0.48f;
        bodyShader = new RadialGradient(
                cx, cy - r * 0.14f, r,
                new int[]{0xFF282B31, 0xFF14161B, 0xFF0A0C0F},
                new float[]{0f, 0.72f, 1f},
                Shader.TileMode.CLAMP);
        glowShader = new RadialGradient(
                cx, cy, r * 0.96f,
                new int[]{0x00FF6A1A, 0xD8FF6A1A, 0xFFFFB02E, 0x55E54D0D, 0x00FF6A1A},
                new float[]{0.34f, 0.62f, 0.72f, 0.84f, 1f},
                Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float maxR = Math.min(w, h) * 0.48f;

        // Recessed outer chassis bezel
        bodyPaint.setShader(bodyShader);
        canvas.drawCircle(cx, cy, maxR, bodyPaint);
        outerRingPaint.setColor(0xFF2E333C);
        outerRingPaint.setStrokeWidth(1.4f * density);
        canvas.drawCircle(cx, cy, maxR - 1f * density, outerRingPaint);

        // Luminous burnt-orange concentric ring glow (strictly real bass-reactive)
        float glowAlpha = Math.max(0.18f, Math.min(1f, glowScale));
        glowRingPaint.setShader(glowShader);
        glowRingPaint.setAlpha(Math.round(glowAlpha * 255f));
        canvas.drawCircle(cx, cy, maxR * 0.94f, glowRingPaint);
        glowRingPaint.setAlpha(255);

        // Recessed dark inner platter
        float innerR = maxR * 0.56f;
        bodyPaint.setShader(null);
        bodyPaint.setColor(0xFF0C0D11);
        canvas.drawCircle(cx, cy, innerR, bodyPaint);

        // Crisp concentric bright filament ring
        innerRimPaint.setColor(withAlpha(0xFFFFB02E, Math.round((playing ? 150 + 105 * smoothBass : 90))));
        innerRimPaint.setStrokeWidth((playing ? 2.2f + smoothBass * 1.4f : 1.5f) * density);
        canvas.drawCircle(cx, cy, maxR * 0.68f, innerRimPaint);

        innerRimPaint.setColor(withAlpha(0xFFFF6A1A, Math.round((playing ? 190 + 65 * smoothBass : 100))));
        innerRimPaint.setStrokeWidth(1.6f * density);
        canvas.drawCircle(cx, cy, maxR * 0.77f, innerRimPaint);

        // Subtle outer track progress arc
        float progR = maxR * 0.87f;
        arcRect.set(cx - progR, cy - progR, cx + progR, cy + progR);
        progressArcPaint.setColor(0x28FFFFFF);
        progressArcPaint.setStrokeWidth(2.6f * density);
        canvas.drawArc(arcRect, -90f, 360f, false, progressArcPaint);
        if (progressFraction > 0.001f) {
            progressArcPaint.setColor(0xFFFF802B);
            progressArcPaint.setStrokeWidth(3.0f * density);
            canvas.drawArc(arcRect, -90f, progressFraction * 360f, false, progressArcPaint);
        }

        // Center cap with crisp Play/Pause icon
        float capR = maxR * 0.34f;
        centerCapPaint.setColor(0xFF14161B);
        canvas.drawCircle(cx, cy, capR, centerCapPaint);
        innerRimPaint.setColor(withAlpha(0xFFFFB02E, playing ? 210 : 120));
        innerRimPaint.setStrokeWidth(1.2f * density);
        canvas.drawCircle(cx, cy, capR, innerRimPaint);

        float gs = capR * 0.42f;
        glyphPaint.setColor(playing ? 0xFFFFEDD5 : 0xFFFFB02E);
        if (playing) {
            float bw = gs * 0.42f;
            float gap = gs * 0.28f;
            canvas.drawRoundRect(cx - gap - bw, cy - gs * 0.78f, cx - gap, cy + gs * 0.78f,
                    1.5f * density, 1.5f * density, glyphPaint);
            canvas.drawRoundRect(cx + gap, cy - gs * 0.78f, cx + gap + bw, cy + gs * 0.78f,
                    1.5f * density, 1.5f * density, glyphPaint);
        } else {
            playPath.reset();
            playPath.moveTo(cx - gs * 0.48f, cy - gs * 0.80f);
            playPath.lineTo(cx + gs * 0.78f, cy);
            playPath.lineTo(cx - gs * 0.48f, cy + gs * 0.80f);
            playPath.close();
            canvas.drawPath(playPath, glyphPaint);
        }
    }

    private static int withAlpha(int color, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (color & 0x00FFFFFF) | (a << 24);
    }
}
