package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.Nullable;

/**
 * Hero 3D sculpted concentric glowing burnt-orange dial for 04 Amber Ember Console.
 * Adds bevel rim depth, concave dish lighting, extruded metallic cap with drop shadow,
 * and specular glass arc while pulsing strictly from real bass energy.
 */
public class AmberRingDialView extends View {

    private final Paint outerRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint capShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint innerRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specularPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint centerCapPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();
    private final Path playPath = new Path();

    private Shader bodyShader;
    private Shader platterShader;
    private Shader capShader;
    private Shader glowShader;
    private Shader bezelHighlightShader;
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
        capShadowPaint.setStyle(Paint.Style.FILL);
        capShadowPaint.setColor(0xAA000000);

        innerRimPaint.setStyle(Paint.Style.STROKE);
        innerRimPaint.setStrokeWidth(1.5f * density);
        innerRimPaint.setColor(0xDDFFB02E);

        specularPaint.setStyle(Paint.Style.STROKE);
        specularPaint.setStrokeCap(Paint.Cap.ROUND);
        specularPaint.setStrokeWidth(1.6f * density);

        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeCap(Paint.Cap.ROUND);
        tickPaint.setStrokeWidth(1.2f * density);

        centerCapPaint.setStyle(Paint.Style.FILL);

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
                cx - r * 0.18f, cy - r * 0.26f, r * 1.15f,
                new int[]{0xFF3A3F4A, 0xFF1A1D24, 0xFF090B0E},
                new float[]{0f, 0.62f, 1f},
                Shader.TileMode.CLAMP);
        platterShader = new RadialGradient(
                cx + r * 0.08f, cy + r * 0.12f, r * 0.68f,
                new int[]{0xFF1D2028, 0xFF0E1015, 0xFF050608},
                new float[]{0f, 0.72f, 1f},
                Shader.TileMode.CLAMP);
        float capR = r * 0.34f;
        capShader = new RadialGradient(
                cx - capR * 0.35f, cy - capR * 0.38f, capR * 1.35f,
                new int[]{0xFF323742, 0xFF181B22, 0xFF0B0D12},
                new float[]{0f, 0.58f, 1f},
                Shader.TileMode.CLAMP);
        glowShader = new RadialGradient(
                cx, cy, r * 0.96f,
                new int[]{0x00FF6A1A, 0xD8FF6A1A, 0xFFFFB02E, 0x55E54D0D, 0x00FF6A1A},
                new float[]{0.34f, 0.62f, 0.72f, 0.84f, 1f},
                Shader.TileMode.CLAMP);
        bezelHighlightShader = new LinearGradient(
                cx - r, cy - r, cx + r, cy + r,
                new int[]{0x66FFFFFF, 0x10FFFFFF, 0x00FFFFFF, 0x38FF9D42},
                new float[]{0f, 0.36f, 0.66f, 1f},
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

        // 1. Sculpted outer 3D machined chassis bezel
        bodyPaint.setShader(bodyShader);
        canvas.drawCircle(cx, cy, maxR, bodyPaint);
        outerRingPaint.setShader(bezelHighlightShader);
        outerRingPaint.setStrokeWidth(1.8f * density);
        canvas.drawCircle(cx, cy, maxR - 1f * density, outerRingPaint);
        outerRingPaint.setShader(null);

        // Subtle radial 3D crown ticks around the outer bezel
        float tR0 = maxR * 0.905f;
        float tR1 = maxR * 0.955f;
        for (int i = 0; i < 36; i++) {
            double rad = Math.toRadians(i * 10f - 90f);
            boolean major = (i % 3 == 0);
            float frac = i / 36f;
            boolean lit = playing && frac <= progressFraction;
            tickPaint.setColor(lit ? 0xDDFFB02E : (major ? 0x44FFFFFF : 0x1CFFFFFF));
            tickPaint.setStrokeWidth((major ? 1.3f : 0.8f) * density);
            canvas.drawLine(
                    cx + (float) Math.cos(rad) * tR0,
                    cy + (float) Math.sin(rad) * tR0,
                    cx + (float) Math.cos(rad) * tR1,
                    cy + (float) Math.sin(rad) * tR1,
                    tickPaint);
        }

        // 2. Luminous burnt-orange concentric ring glow (strictly real bass-reactive)
        float glowAlpha = Math.max(0.18f, Math.min(1f, glowScale));
        glowRingPaint.setShader(glowShader);
        glowRingPaint.setAlpha(Math.round(glowAlpha * 255f));
        canvas.drawCircle(cx, cy, maxR * 0.92f, glowRingPaint);
        glowRingPaint.setAlpha(255);

        // 3. Recessed concave 3D inner dish
        float innerR = maxR * 0.56f;
        bodyPaint.setShader(platterShader);
        canvas.drawCircle(cx, cy, innerR, bodyPaint);
        bodyPaint.setShader(null);

        // 4. Crisp 3D stacked glowing filament rings
        innerRimPaint.setColor(withAlpha(0xFFFFB02E, Math.round((playing ? 155 + 100 * smoothBass : 90))));
        innerRimPaint.setStrokeWidth((playing ? 2.4f + smoothBass * 1.5f : 1.5f) * density);
        canvas.drawCircle(cx, cy, maxR * 0.68f, innerRimPaint);

        innerRimPaint.setColor(withAlpha(0xFFFF6A1A, Math.round((playing ? 195 + 60 * smoothBass : 100))));
        innerRimPaint.setStrokeWidth(1.7f * density);
        canvas.drawCircle(cx, cy, maxR * 0.77f, innerRimPaint);

        // Top-left specular glass arc over the luminous torus
        float specR = maxR * 0.73f;
        arcRect.set(cx - specR, cy - specR, cx + specR, cy + specR);
        specularPaint.setColor(withAlpha(0xFFFFFFFF, playing ? Math.round(70 + 60 * smoothBass) : 34));
        canvas.drawArc(arcRect, 208f, 68f, false, specularPaint);

        // 5. Outer recessed track progress arc
        float progR = maxR * 0.855f;
        arcRect.set(cx - progR, cy - progR, cx + progR, cy + progR);
        progressArcPaint.setColor(0x28FFFFFF);
        progressArcPaint.setStrokeWidth(2.6f * density);
        canvas.drawArc(arcRect, -90f, 360f, false, progressArcPaint);
        if (progressFraction > 0.001f) {
            progressArcPaint.setColor(0xFFFF802B);
            progressArcPaint.setStrokeWidth(3.0f * density);
            canvas.drawArc(arcRect, -90f, progressFraction * 360f, false, progressArcPaint);
        }

        // 6. Extruded 3D metallic center cap with soft drop shadow & Play/Pause bevel
        float capR = maxR * 0.34f;
        canvas.drawCircle(cx + 1.5f * density, cy + 3.2f * density, capR * 1.03f, capShadowPaint);
        centerCapPaint.setShader(capShader);
        canvas.drawCircle(cx, cy, capR, centerCapPaint);
        centerCapPaint.setShader(null);

        innerRimPaint.setColor(withAlpha(0xFFFFB02E, playing ? 225 : 130));
        innerRimPaint.setStrokeWidth(1.3f * density);
        canvas.drawCircle(cx, cy, capR, innerRimPaint);

        arcRect.set(cx - capR + 2.5f * density, cy - capR + 2.5f * density,
                cx + capR - 2.5f * density, cy + capR - 2.5f * density);
        specularPaint.setColor(0x45FFFFFF);
        specularPaint.setStrokeWidth(1.1f * density);
        canvas.drawArc(arcRect, 200f, 88f, false, specularPaint);

        float gs = capR * 0.42f;
        if (playing) {
            float bw = gs * 0.42f;
            float gap = gs * 0.28f;
            glyphPaint.setColor(0x66000000);
            canvas.drawRoundRect(cx - gap - bw, cy - gs * 0.78f + 1.2f * density, cx - gap, cy + gs * 0.78f + 1.2f * density,
                    1.5f * density, 1.5f * density, glyphPaint);
            canvas.drawRoundRect(cx + gap, cy - gs * 0.78f + 1.2f * density, cx + gap + bw, cy + gs * 0.78f + 1.2f * density,
                    1.5f * density, 1.5f * density, glyphPaint);

            glyphPaint.setColor(0xFFFFEDD5);
            canvas.drawRoundRect(cx - gap - bw, cy - gs * 0.78f, cx - gap, cy + gs * 0.78f,
                    1.5f * density, 1.5f * density, glyphPaint);
            canvas.drawRoundRect(cx + gap, cy - gs * 0.78f, cx + gap + bw, cy + gs * 0.78f,
                    1.5f * density, 1.5f * density, glyphPaint);
        } else {
            playPath.reset();
            playPath.moveTo(cx - gs * 0.48f, cy - gs * 0.80f + 1.2f * density);
            playPath.lineTo(cx + gs * 0.78f, cy + 1.2f * density);
            playPath.lineTo(cx - gs * 0.48f, cy + gs * 0.80f + 1.2f * density);
            playPath.close();
            glyphPaint.setColor(0x66000000);
            canvas.drawPath(playPath, glyphPaint);

            playPath.reset();
            playPath.moveTo(cx - gs * 0.48f, cy - gs * 0.80f);
            playPath.lineTo(cx + gs * 0.78f, cy);
            playPath.lineTo(cx - gs * 0.48f, cy + gs * 0.80f);
            playPath.close();
            glyphPaint.setColor(0xFFFFB02E);
            canvas.drawPath(playPath, glyphPaint);
        }
    }

    private static int withAlpha(int color, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (color & 0x00FFFFFF) | (a << 24);
    }
}
