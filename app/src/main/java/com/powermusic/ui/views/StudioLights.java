package com.powermusic.ui.views;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.TextView;
import androidx.annotation.Nullable;
import java.util.WeakHashMap;

/**
 * Shared real studio-light rendering for every interface skin:
 * - LED dot rings around knobs (reference style: dark knob ringed by small
 *   lantern dots, lit dot-by-dot up to the real value, colour travelling
 *   accent -> accentEnd into red at the top of the travel, dimmed while the
 *   knob's function itself is off).
 * - Centre pilot lamps lit only while the function is actually engaged.
 * - Transparent smoked-glass toggle buttons: ON = strong realistic lamp
 *   glow in the skin accent (bright core fading to the edges, lit rim, text
 *   halo); OFF = extinguished (near-clear, dim rim/text, no glow).
 *
 * Nothing here invents state: callers pass the real DSP value / on-off flag.
 */
public final class StudioLights {

    private StudioLights() {}

    public static int lerpColor(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int alpha = (int) (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t);
        int r = (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.argb(alpha, r, g, bl);
    }

    public static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
    }

    /** Colour of a ring dot at travel fraction tt (red near the top). */
    public static int travelColor(int accentStart, int accentEnd, float tt) {
        int col = lerpColor(accentStart, accentEnd, tt);
        if (tt > 0.84f) col = lerpColor(col, 0xFFFF3B30, (tt - 0.84f) / 0.16f);
        return col;
    }

    /**
     * 27 LED lantern dots on the standard 270-degree knob travel
     * (135..405 degrees), lit up to {@code value01}. Unlit dots keep a faint
     * coloured lens so the scale stays readable; the endpoint dot at the
     * exact value angle burns brightest.
     */
    public static void drawLedDotRing(Canvas canvas, Paint paint,
                                      float cx, float cy, float ringR, float dotR,
                                      float value01, int accentStart, int accentEnd,
                                      boolean lampActive, boolean dragging) {
        float value = Math.max(0f, Math.min(1f, value01));
        int dots = 27;
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        for (int i = 0; i < dots; i++) {
            float tt = (float) i / (dots - 1);
            double rad = Math.toRadians(135f + tt * 270f);
            float dx = cx + (float) Math.cos(rad) * ringR;
            float dy = cy + (float) Math.sin(rad) * ringR;
            int col = travelColor(accentStart, accentEnd, tt);
            boolean lit = tt <= value + 0.5f / dots && value > 0.005f;
            if (lit) {
                int glowA = lampActive ? (dragging ? 0x59 : 0x3D) : 0x14;
                paint.setColor(withAlpha(col, glowA));
                canvas.drawCircle(dx, dy, dotR * 2.5f, paint);
                paint.setColor(lampActive ? col : withAlpha(col, 0x59));
                canvas.drawCircle(dx, dy, dotR, paint);
                if (lampActive) {
                    paint.setColor(0xD9FFFFFF);
                    canvas.drawCircle(dx - dotR * 0.25f, dy - dotR * 0.25f,
                            dotR * 0.42f, paint);
                }
            } else {
                paint.setColor(withAlpha(col, 0x24));
                canvas.drawCircle(dx, dy, dotR * 0.82f, paint);
            }
        }
        if (value > 0.005f && lampActive) {
            double rad = Math.toRadians(135f + value * 270f);
            float ex = cx + (float) Math.cos(rad) * ringR;
            float ey = cy + (float) Math.sin(rad) * ringR;
            int eCol = travelColor(accentStart, accentEnd, value);
            paint.setColor(withAlpha(eCol, 0x66));
            canvas.drawCircle(ex, ey, dotR * 3.1f, paint);
            paint.setColor(0xFFFFFFFF);
            canvas.drawCircle(ex, ey, dotR * 0.72f, paint);
        }
    }

    /** Small glass pilot lamp: lit with halo + hot core, or dark lens. */
    public static void drawPilotLamp(Canvas canvas, Paint paint,
                                     float cx, float cy, float r,
                                     int color, boolean active) {
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        if (active) {
            paint.setColor(withAlpha(color, 0x4D));
            canvas.drawCircle(cx, cy, r * 2.0f, paint);
            paint.setColor(color);
            canvas.drawCircle(cx, cy, r, paint);
            paint.setColor(0xCCFFFFFF);
            canvas.drawCircle(cx - r * 0.3f, cy - r * 0.3f, r * 0.35f, paint);
        } else {
            paint.setColor(0xFF39424E);
            canvas.drawCircle(cx, cy, r, paint);
            paint.setColor(0x33FFFFFF);
            canvas.drawCircle(cx - r * 0.3f, cy - r * 0.3f, r * 0.35f, paint);
        }
    }

    // Last applied (on, accent) per button so periodic syncs do not
    // re-allocate a GradientDrawable when nothing changed.
    private static final WeakHashMap<View, Integer> BUTTON_STATE = new WeakHashMap<>();

    /**
     * Transparent studio toggle button. ON: strong realistic lamp glow in
     * {@code accent} (bright core fading out, lit rim, text halo, slight
     * elevation). OFF: extinguished smoked glass, dim rim and text.
     */
    public static void applyLitButton(@Nullable View tv, boolean on,
                                      int accent, float cornerDp, int onTextColor) {
        if (tv == null) return;
        int key = (on ? 1 : 0) | (accent << 1) | (onTextColor << 3)
                | ((int) (cornerDp * 10f) << 5);
        Integer prev = BUTTON_STATE.get(tv);
        if (prev != null && prev == key) return;
        BUTTON_STATE.put(tv, key);

        float d = tv.getResources().getDisplayMetrics().density;
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(cornerDp * d);
        if (on) {
            bg.setGradientType(GradientDrawable.RADIAL_GRADIENT);
            bg.setGradientRadius(90f * d);
            bg.setGradientCenter(0.5f, 0.42f);
            bg.setColors(new int[]{
                    withAlpha(lerpColor(accent, 0xFFFFFFFF, 0.18f), 0xE6),
                    withAlpha(accent, 0xB3),
                    withAlpha(lerpColor(accent, 0xFF000000, 0.82f), 0x40)});
            bg.setStroke(Math.max(1, Math.round(1.6f * d)), accent);
            if (tv instanceof TextView) {
                ((TextView) tv).setTextColor(onTextColor);
                ((TextView) tv).setShadowLayer(9f * d, 0f, 0f, accent);
            }
            tv.setElevation(6f * d);
        } else {
            bg.setColor(0x14121014);
            bg.setStroke(Math.max(1, Math.round(1f * d)), withAlpha(accent, 0x4D));
            if (tv instanceof TextView) {
                ((TextView) tv).setTextColor(0x8CD9D9D9);
                ((TextView) tv).setShadowLayer(0f, 0f, 0f, 0);
            }
            tv.setElevation(0f);
        }
        tv.setBackground(bg);
    }
}
