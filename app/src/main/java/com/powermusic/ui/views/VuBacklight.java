package com.powermusic.ui.views;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Real VU-meter backlight: a warm lamp behind the dial face.
 * Brightest near the lamp (lower-center of the face), falling off toward the
 * edges, with a soft needle shadow cast on the face and a faint glass
 * reflection. The lamp fades in when playback starts and dims out when it
 * stops, like a real filament; intensity never follows the signal level, so
 * there is no flicker and no fake motion in silence.
 *
 * All shaders are cached and rebuilt only when the dial rect or lamp colour
 * changes; drawing allocates nothing.
 */
final class VuBacklight {
    private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint vignettePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint veilPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glassPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float lamp = 0f;
    private float cachedLeft = Float.NaN;
    private float cachedTop = Float.NaN;
    private float cachedRight = Float.NaN;
    private float cachedBottom = Float.NaN;
    private int cachedLampColor = 0;

    VuBacklight() {
        corePaint.setStyle(Paint.Style.FILL);
        glowPaint.setStyle(Paint.Style.FILL);
        vignettePaint.setStyle(Paint.Style.FILL);
        veilPaint.setStyle(Paint.Style.FILL);
        veilPaint.setColor(0xFF000000);
        glassPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setStyle(Paint.Style.STROKE);
        shadowPaint.setStrokeCap(Paint.Cap.ROUND);
        shadowPaint.setColor(0xFF000000);
    }

    /** Advance the filament fade; returns true while still transitioning. */
    boolean update(float dtSeconds, boolean lit) {
        float target = lit ? 1f : 0f;
        if (lamp == target) return false;
        float tau = lit ? 0.18f : 0.35f;
        float k = 1f - (float) Math.exp(-dtSeconds / tau);
        lamp += (target - lamp) * k;
        if (Math.abs(target - lamp) < 0.01f) lamp = target;
        return lamp != target;
    }

    float lampLevel() {
        return lamp;
    }

    private void ensureShaders(RectF rect, int lampColorRgb) {
        if (rect.left == cachedLeft && rect.top == cachedTop
                && rect.right == cachedRight && rect.bottom == cachedBottom
                && lampColorRgb == cachedLampColor) {
            return;
        }
        cachedLeft = rect.left;
        cachedTop = rect.top;
        cachedRight = rect.right;
        cachedBottom = rect.bottom;
        cachedLampColor = lampColorRgb;
        float cx = rect.centerX();
        float lampY = rect.top + rect.height() * 0.66f;
        float radius = Math.max(rect.width(), rect.height()) * 0.78f;
        int rgb = lampColorRgb & 0x00FFFFFF;
        glowPaint.setShader(new RadialGradient(
                cx, lampY, radius,
                new int[]{0xFF000000 | rgb, 0xD8000000 | rgb, 0x66000000 | rgb, 0x00000000 | rgb},
                new float[]{0f, 0.42f, 0.72f, 1f},
                Shader.TileMode.CLAMP));
        corePaint.setShader(new RadialGradient(
                cx, lampY, Math.max(rect.width(), rect.height()) * 0.42f,
                new int[]{0xF2FFF6DC, 0xB8FFE9B0, 0x00FFE9B0},
                new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP));
        vignettePaint.setShader(new RadialGradient(
                cx, rect.top + rect.height() * 0.52f, radius,
                new int[]{0x00000000, 0x00000000, 0x8C000000},
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));
        glassPaint.setShader(new LinearGradient(
                rect.left, rect.top, rect.left + rect.width() * 0.35f,
                rect.top + rect.height() * 0.55f,
                new int[]{0x59FFFFFF, 0x1AFFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP));
    }

    /**
     * Lamp glow + edge falloff over the dial face. Call right after the face
     * background is drawn, before ticks/labels, so print stays crisp.
     * maxGlowAlpha caps the lamp strength per theme identity (0..255).
     */
    void drawGlow(Canvas canvas, RectF rect, float corner, int lampColorRgb, int maxGlowAlpha) {
        ensureShaders(rect, lampColorRgb);
        if (lamp > 0.01f) {
            glowPaint.setAlpha(Math.round(maxGlowAlpha * lamp));
            canvas.drawRoundRect(rect, corner, corner, glowPaint);
            corePaint.setAlpha(Math.round(maxGlowAlpha * lamp));
            canvas.drawRoundRect(rect, corner, corner, corePaint);
        }
        vignettePaint.setAlpha(255);
        canvas.drawRoundRect(rect, corner, corner, vignettePaint);
    }

    /** Dim veil for the unlit lamp; call after ticks/labels, before needle. */
    void drawOffVeil(Canvas canvas, RectF rect, float corner, int maxVeilAlpha) {
        if (lamp >= 0.99f) return;
        veilPaint.setAlpha(Math.round(maxVeilAlpha * (1f - lamp)));
        canvas.drawRoundRect(rect, corner, corner, veilPaint);
    }

    /** Faint glass reflection; call last over the dial. */
    void drawGlass(Canvas canvas, RectF rect, float corner) {
        ensureShaders(rect, cachedLampColor);
        glassPaint.setAlpha(255);
        canvas.drawRoundRect(rect, corner, corner, glassPaint);
    }

    /** Soft needle shadow cast down-right on the lit face. */
    void drawNeedleShadow(Canvas canvas, float x1, float y1, float x2, float y2,
                          float strokeWidth, float density) {
        float off = 1.6f * density;
        shadowPaint.setStrokeWidth(strokeWidth);
        shadowPaint.setAlpha(Math.round(50f + 110f * lamp));
        canvas.drawLine(x1 + off, y1 + off * 1.3f, x2 + off, y2 + off * 1.3f, shadowPaint);
    }
}
