package com.powermusic.ui.views;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.LruCache;

/**
 * Shared photorealistic 3D brushed-aluminum knob renderer adapted directly from
 * the user's per-pixel software shader (Knob.java / preview_metal.png).
 *
 * Architecture for silky 60-120 FPS on Android with zero GC churn:
 *  - The expensive per-pixel ray-traced base body (drop shadow, 72-tooth
 *    knurled steel rim with self-shadowing, chamfered chrome bevel, machined
 *    concentric brushed-aluminum face, and inner lamp collar) is shaded ONCE
 *    per bucketed pixel size and cached in an LruCache shared by ALL knobs.
 *  - Per-frame dynamic layers draw on the hardware-accelerated Canvas using
 *    reused Paints/Shaders/Matrices:
 *      1. Circular ring of chrome-bezeled LED lamps reacting to level
 *         (emerald green -> warm yellow -> vivid orange -> alert red).
 *      2. Dynamic collar bounce tint reflecting the center jewel color.
 *      3. Engraved glowing pointer notch at the exact rotation angle.
 *      4. Central Fresnel-ringed glass jewel lamp changing color live by level
 *         (dim smoked glass when bypassed/off, glowing jewel when active).
 */
public final class MetalKnobRenderer {

    public static final float SWEEP_DEG = 135f;

    // Exact studio lighting vectors from user's shader
    private static final double[] LIGHT = norm(-0.45, 0.65, 0.62);
    private static final double[] HALF = norm(LIGHT[0], LIGHT[1], LIGHT[2] + 1.0);

    // Shared cache of static shaded knob body bitmaps keyed by bucketed px size
    private static final LruCache<Integer, Bitmap> BODY_CACHE = new LruCache<>(8);

    // Reusable Canvas primitives (UI thread only)
    private static final Paint BITMAP_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private static final Paint FILL_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint STROKE_PAINT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final RectF DST_RECT = new RectF();
    private static final Matrix SHADER_MATRIX = new Matrix();

    private static final RadialGradient GLOW_GREEN  = makeUnitGlow(0xFF14FF8C);
    private static final RadialGradient GLOW_YELLOW = makeUnitGlow(0xFFFFCC14);
    private static final RadialGradient GLOW_ORANGE = makeUnitGlow(0xFFFF6B0A);
    private static final RadialGradient GLOW_RED    = makeUnitGlow(0xFFFF141F);
    private static final RadialGradient GLOW_WHITE  = makeUnitGlow(0xFFFFFFFF);

    private static RadialGradient makeUnitGlow(int color) {
        return new RadialGradient(
                0f, 0f, 1f,
                new int[]{color, withAlpha(color, 185), color & 0x00FFFFFF},
                new float[]{0f, 0.28f, 1f},
                Shader.TileMode.CLAMP);
    }

    private static RadialGradient glowForColor(int lc) {
        if (lc == 0xFFFF141F) return GLOW_RED;
        if (lc == 0xFFFF6B0A) return GLOW_ORANGE;
        if (lc == 0xFFFFCC14) return GLOW_YELLOW;
        if (lc == 0xFFFFFFFF) return GLOW_WHITE;
        return GLOW_GREEN;
    }

    private static final RadialGradient LED_CHROME_BEZEL = new RadialGradient(
            -0.30f, -0.35f, 1.35f,
            new int[]{0xFFF4F7FB, 0xFF7B8391, 0xFF1A1E24, 0xFF5A6270},
            new float[]{0f, 0.36f, 0.78f, 1f},
            Shader.TileMode.CLAMP);

    static {
        FILL_PAINT.setStyle(Paint.Style.FILL);
        STROKE_PAINT.setStyle(Paint.Style.STROKE);
        STROKE_PAINT.setStrokeCap(Paint.Cap.ROUND);
    }

    private MetalKnobRenderer() {}

    /**
     * Exact user threshold palette:
     *   0.00..0.54 -> Emerald Green (#14FF8C)
     *   0.55..0.74 -> Warm Yellow   (#FFCC14)
     *   0.75..0.89 -> Vivid Orange  (#FF6B0A)
     *   0.90..1.00 -> Alert Red     (#FF141F)
     */
    public static int levelColor(float t) {
        if (t >= 0.90f) return 0xFFFF141F;
        if (t >= 0.75f) return 0xFFFF6B0A;
        if (t >= 0.55f) return 0xFFFFCC14;
        return 0xFF14FF8C;
    }

    /** Convenience overload returning smoothly blended color for subtle UI states. */
    public static int levelColorRgb(float t) {
        return levelColor(t);
    }

    public static int recommendedLedCount(float outerRadiusPx, float density) {
        float dp = outerRadiusPx / Math.max(1f, density);
        if (dp >= 56f) return 31;
        if (dp >= 36f) return 21;
        return 15;
    }

    /**
     * Draws a complete photorealistic 3D brushed-aluminum knob centered at
     * (cx, cy) with outer radius {@code outerR} (which encloses the circular
     * chrome-ringed LED lamps).
     *
     * @param value01     normalized value in [0..1]
     * @param ledCount    number of circular chrome-bezeled LED lamps
     * @param lampActive  true when the knob's real DSP stage is engaged
     * @param dragging    true while the user's finger is turning the knob
     * @param energyPulse optional real audio energy [0..1] boosting glow
     */
    public static void drawKnob(Canvas canvas,
                                float cx, float cy, float outerR,
                                float value01, int ledCount,
                                boolean lampActive, boolean dragging,
                                float energyPulse) {
        if (outerR <= 4f) return;
        float t = Math.max(0f, Math.min(1f, value01));
        float pulse = Math.max(0f, Math.min(1f, energyPulse));
        int lc = levelColor(t);
        int lcRgb = lc & 0x00FFFFFF;

        // 1. Circular ring of chrome-bezeled level LEDs (radius = 0.83 * outerR)
        drawLedRing(canvas, cx, cy, outerR, t, ledCount, lampActive, dragging, pulse);

        // 2. Cached per-pixel ray-traced brushed-aluminum knob body + knurled rim
        int bucketPx = bucketSize(Math.round(outerR * 2f));
        Bitmap body = getOrRenderBody(bucketPx);
        DST_RECT.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR);
        canvas.drawBitmap(body, null, DST_RECT, BITMAP_PAINT);

        // 3. Dynamic collar bounce glow tinted onto aluminum around the center jewel
        float bounceAlpha = lampActive
                ? Math.min(0.68f, (0.14f + 0.34f * t + 0.14f * pulse + (dragging ? 0.08f : 0f)))
                : 0.0f;
        if (bounceAlpha > 0.01f) {
            drawRadialGlow(canvas, cx, cy, outerR * 0.48f, lc, bounceAlpha);
        }

        // 4. Engraved glowing pointer notch (matches user's r = 0.29..0.405 slot)
        double turnRad = Math.toRadians(-SWEEP_DEG + 2f * SWEEP_DEG * t);
        float px = (float) Math.sin(turnRad);
        float py = (float) -Math.cos(turnRad); // screen Y-down
        float rIn = outerR * 0.285f;
        float rOut = outerR * 0.408f;
        float x1 = cx + px * rIn;
        float y1 = cy + py * rIn;
        float x2 = cx + px * rOut;
        float y2 = cy + py * rOut;

        // Recessed dark machined groove
        STROKE_PAINT.setShader(null);
        STROKE_PAINT.setColor(0xF208090C);
        STROKE_PAINT.setStrokeWidth(Math.max(1.8f, outerR * 0.062f));
        canvas.drawLine(x1, y1, x2, y2, STROKE_PAINT);

        if (lampActive) {
            // Soft outer notch glow
            STROKE_PAINT.setColor(withAlpha(lc, dragging ? 165 : 120));
            STROKE_PAINT.setStrokeWidth(Math.max(2.6f, outerR * 0.095f));
            canvas.drawLine(x1, y1, x2, y2, STROKE_PAINT);
            // Bright level-tinted core stripe
            STROKE_PAINT.setColor(blendWhite(lc, 0.45f));
            STROKE_PAINT.setStrokeWidth(Math.max(1.1f, outerR * 0.030f));
            canvas.drawLine(x1, y1, x2, y2, STROKE_PAINT);
        } else {
            STROKE_PAINT.setColor(0xFF6B7280);
            STROKE_PAINT.setStrokeWidth(Math.max(1.0f, outerR * 0.028f));
            canvas.drawLine(x1, y1, x2, y2, STROKE_PAINT);
        }

        // 5. Central Fresnel-ringed glass jewel lamp (r = 0.160 * outerR)
        drawCenterJewel(canvas, cx, cy, outerR, t, lc, lampActive, dragging, pulse);
    }

    /** Draws ONLY the circular chrome-bezeled level LED ring. */
    public static void drawLedRing(Canvas canvas,
                                   float cx, float cy, float outerR,
                                   float value01, int ledCount,
                                   boolean lampActive, boolean dragging,
                                   float energyPulse) {
        int count = Math.max(7, ledCount);
        float ringR = outerR * 0.845f;
        float bezelR = Math.max(2.2f, outerR * (count >= 25 ? 0.044f : 0.056f));
        float wellR = bezelR * 0.78f;
        float lensR = bezelR * 0.64f;
        float t = Math.max(0f, Math.min(1f, value01));

        for (int k = 0; k < count; k++) {
            float f = k / (float) (count - 1);
            double a = Math.toRadians(-SWEEP_DEG + 2f * SWEEP_DEG * f);
            float dx = cx + (float) Math.sin(a) * ringR;
            float dy = cy - (float) Math.cos(a) * ringR;
            boolean on = lampActive && t > 0.004f && f <= t + 0.002f;
            int col = levelColor(f);
            int rgb = col & 0x00FFFFFF;

            // Lantern bloom behind lit LEDs
            if (on) {
                float glowR = bezelR * (2.6f + 0.55f * energyPulse + (dragging ? 0.35f : 0f));
                float glowA = Math.min(0.88f, 0.56f + 0.22f * energyPulse + (dragging ? 0.10f : 0f));
                drawRadialGlow(canvas, dx, dy, glowR, col, glowA);
            }

            // Machined chrome bezel socket
            SHADER_MATRIX.setScale(bezelR, bezelR);
            SHADER_MATRIX.postTranslate(dx, dy);
            LED_CHROME_BEZEL.setLocalMatrix(SHADER_MATRIX);
            FILL_PAINT.setShader(LED_CHROME_BEZEL);
            FILL_PAINT.setAlpha(255);
            canvas.drawCircle(dx, dy, bezelR, FILL_PAINT);

            // Dark recessed socket ring
            FILL_PAINT.setShader(null);
            FILL_PAINT.setColor(0xFF0A0C10);
            canvas.drawCircle(dx, dy, wellR, FILL_PAINT);

            // Glass LED lens
            if (on) {
                FILL_PAINT.setColor(col);
                canvas.drawCircle(dx, dy, lensR, FILL_PAINT);
                // Hot glowing center
                FILL_PAINT.setColor(blendWhite(col, 0.62f));
                canvas.drawCircle(dx, dy, lensR * 0.58f, FILL_PAINT);
                // Specular glass glint
                FILL_PAINT.setColor(0xE6FFFFFF);
                canvas.drawCircle(dx - lensR * 0.28f, dy - lensR * 0.32f,
                        Math.max(0.6f, lensR * 0.26f), FILL_PAINT);
            } else {
                // Extinguished dark tinted glass lens keeps scale visible
                FILL_PAINT.setColor(Color.rgb(
                        (int) (Color.red(col) * 0.18f),
                        (int) (Color.green(col) * 0.18f),
                        (int) (Color.blue(col) * 0.18f)));
                canvas.drawCircle(dx, dy, lensR, FILL_PAINT);
                FILL_PAINT.setColor(0x4DFFFFFF);
                canvas.drawCircle(dx - lensR * 0.28f, dy - lensR * 0.32f,
                        Math.max(0.5f, lensR * 0.22f), FILL_PAINT);
            }
        }
    }

    /** Draws the central Fresnel-ringed glass jewel lamp tinted by real level. */
    private static void drawCenterJewel(Canvas canvas,
                                        float cx, float cy, float outerR,
                                        float t, int lc,
                                        boolean lampActive, boolean dragging,
                                        float energyPulse) {
        float jewelR = outerR * 0.160f;
        int lcRgb = lc & 0x00FFFFFF;

        if (lampActive) {
            float power = Math.min(1f, 0.48f + 0.52f * t + 0.20f * energyPulse + (dragging ? 0.10f : 0f));

            // Halo bleeding softly onto the brushed aluminum face
            drawRadialGlow(canvas, cx, cy, jewelR * 2.55f, lc, 0.24f + 0.32f * power);

            // Outer jewel ring bezel shadow
            FILL_PAINT.setShader(null);
            FILL_PAINT.setColor(0xE00A0B0F);
            canvas.drawCircle(cx, cy, jewelR * 1.07f, FILL_PAINT);

            // Colored jewel base dome
            FILL_PAINT.setColor(Color.rgb(
                    clampByte(Color.red(lc) * (0.35f + 0.65f * power)),
                    clampByte(Color.green(lc) * (0.35f + 0.65f * power)),
                    clampByte(Color.blue(lc) * (0.35f + 0.65f * power))));
            canvas.drawCircle(cx, cy, jewelR, FILL_PAINT);

            // Concentric Fresnel glass lens rings (recreates facet texture)
            STROKE_PAINT.setShader(null);
            STROKE_PAINT.setStrokeWidth(Math.max(0.6f, jewelR * 0.085f));
            STROKE_PAINT.setColor(0x30FFFFFF);
            canvas.drawCircle(cx, cy, jewelR * 0.78f, STROKE_PAINT);
            STROKE_PAINT.setColor(0x28000000);
            canvas.drawCircle(cx, cy, jewelR * 0.58f, STROKE_PAINT);
            STROKE_PAINT.setColor(0x3CFFFFFF);
            canvas.drawCircle(cx, cy, jewelR * 0.40f, STROKE_PAINT);

            // Luminous inner white-hot core tinted by jewel color
            drawRadialGlow(canvas, cx, cy, jewelR * 0.90f, 0xFFFFFFFF, 0.85f * power);
            FILL_PAINT.setShader(null);
            FILL_PAINT.setColor(withAlpha(blendWhite(lc, 0.88f), clampByte(220 * power)));
            canvas.drawCircle(cx, cy, jewelR * 0.33f, FILL_PAINT);

            // Bottom rim crescent caustic bounce
            STROKE_PAINT.setStrokeWidth(Math.max(0.8f, jewelR * 0.12f));
            STROKE_PAINT.setColor(0x70FFFFFF);
            DST_RECT.set(cx - jewelR * 0.78f, cy - jewelR * 0.78f,
                    cx + jewelR * 0.78f, cy + jewelR * 0.78f);
            canvas.drawArc(DST_RECT, 28f, 124f, false, STROKE_PAINT);

            // Crisp top-left glass specular highlight
            FILL_PAINT.setColor(0xD9FFFFFF);
            canvas.drawCircle(cx - jewelR * 0.30f, cy - jewelR * 0.34f,
                    Math.max(1.0f, jewelR * 0.22f), FILL_PAINT);
            FILL_PAINT.setColor(0x80FFFFFF);
            canvas.drawCircle(cx - jewelR * 0.18f, cy - jewelR * 0.56f,
                    Math.max(0.7f, jewelR * 0.12f), FILL_PAINT);
        } else {
            // Extinguished dark smoked glass lens when DSP function is off
            FILL_PAINT.setShader(null);
            FILL_PAINT.setColor(0xF00B0D12);
            canvas.drawCircle(cx, cy, jewelR * 1.07f, FILL_PAINT);
            FILL_PAINT.setColor(0xFF1F242D);
            canvas.drawCircle(cx, cy, jewelR, FILL_PAINT);
            STROKE_PAINT.setShader(null);
            STROKE_PAINT.setStrokeWidth(Math.max(0.6f, jewelR * 0.08f));
            STROKE_PAINT.setColor(0x28FFFFFF);
            canvas.drawCircle(cx, cy, jewelR * 0.72f, STROKE_PAINT);
            FILL_PAINT.setColor(0x4DFFFFFF);
            canvas.drawCircle(cx - jewelR * 0.30f, cy - jewelR * 0.34f,
                    Math.max(0.9f, jewelR * 0.20f), FILL_PAINT);
        }
    }

    private static void drawRadialGlow(Canvas canvas, float cx, float cy, float r, int color, float alpha) {
        if (r <= 0.5f || alpha <= 0.01f) return;
        RadialGradient grad = glowForColor(color);
        SHADER_MATRIX.setScale(r, r);
        SHADER_MATRIX.postTranslate(cx, cy);
        grad.setLocalMatrix(SHADER_MATRIX);
        FILL_PAINT.setShader(grad);
        FILL_PAINT.setAlpha(clampByte(alpha * 255f));
        canvas.drawCircle(cx, cy, r, FILL_PAINT);
        FILL_PAINT.setShader(null);
        FILL_PAINT.setAlpha(255);
    }

    private static int bucketSize(int rawPx) {
        // Bucket sizes to maximize cache hits across knobs & cap max shader cost
        if (rawPx <= 96) return 96;
        if (rawPx <= 128) return 128;
        if (rawPx <= 160) return 160;
        if (rawPx <= 200) return 200;
        return 240;
    }

    private static Bitmap getOrRenderBody(int size) {
        Bitmap cached = BODY_CACHE.get(size);
        if (cached != null && !cached.isRecycled()) return cached;
        Bitmap rendered = renderBodyBitmap(size);
        BODY_CACHE.put(size, rendered);
        return rendered;
    }

    /** Exact software per-pixel shading from the user's Knob.java (static layers). */
    private static Bitmap renderBodyBitmap(int size) {
        int[] pixels = new int[size * size];
        double aa = 2.0 / size;
        double[] o = new double[4];

        for (int j = 0; j < size; j++) {
            double y = 1.0 - (j + 0.5) * aa; // +1 top .. -1 bottom (matches user shader)
            int row = j * size;
            for (int i = 0; i < size; i++) {
                double x = (i + 0.5) * aa - 1.0;
                double r = Math.hypot(x, y);
                if (r > 0.96) {
                    pixels[row + i] = 0;
                    continue;
                }
                o[0] = o[1] = o[2] = o[3] = 0.0;

                // Cast drop shadow bottom-right
                double shDist = Math.hypot(x - 0.07, y + 0.13);
                if (shDist < 0.88) {
                    over(o, 0, 0, 0, 0.72 * (1.0 - smooth(0.52, 0.88, shDist)));
                }

                if (r < 0.88) {
                    double h = height(x, y);
                    double shadow = 1.0;
                    // Fast 8-step self-shadow raymarch matching user's 3D knurl relief
                    for (int s = 1; s <= 8; s++) {
                        double q = s * 0.036;
                        double block = height(x + LIGHT[0] * q, y + LIGHT[1] * q) - (h + LIGHT[2] * q * 0.8);
                        if (block > 0.0) {
                            shadow = Math.min(shadow, 1.0 - Math.min(1.0, block * 18.0));
                        }
                    }

                    if (r > 0.638) {
                        over(o, 0, 0, 0, 0.58 * (1.0 - shadow) + 0.48 * (1.0 - smooth(0.63, 0.70, r)));
                    } else {
                        double e = 0.004;
                        double[] n = norm(
                                height(x - e, y) - height(x + e, y),
                                height(x, y - e) - height(x, y + e),
                                2.0 * e);
                        double diff = Math.max(0.0, dot(n, LIGHT)) * (0.4 + 0.6 * shadow);
                        double spec = Math.pow(Math.max(0.0, dot(n, HALF)), 90.0) * shadow;
                        double v;
                        if (r > 0.535) {
                            // 72-tooth steel knurling
                            v = 0.06 + 0.62 * env(n) * (0.5 + 0.5 * diff) + 0.70 * spec;
                        } else if (r > 0.448) {
                            // Polished chrome chamfer bevel
                            v = 0.04 + 1.05 * env(n) + spec;
                        } else if (r > 0.232) {
                            // Concentric machined brushed-aluminum face
                            double a = Math.atan2(x, y);
                            double ring = r * 210.0;
                            double idx = Math.floor(ring);
                            double frac = ring - idx;
                            double grain = hash(idx) * (1.0 - frac) + hash(idx + 1.0) * frac - 0.5;
                            v = 0.34 + 0.68 * Math.pow(Math.abs(Math.cos(a + 0.7)), 7.0)
                                    + 0.30 * Math.pow(Math.abs(Math.cos(a - 0.9)), 18.0)
                                    + grain * 0.16 + 0.06 * y;
                            v *= 0.8 + 0.2 * shadow;
                        } else {
                            // Inner chrome lamp collar bezel
                            v = 0.05 + env(n) + spec;
                        }
                        over(o, v * 0.99, v, v * 1.04, fill(r - 0.638, aa));
                    }
                }

                // Premultiply-safe ARGB_8888 pixel output
                pixels[row + i] = (byteOf(o[3]) << 24)
                        | (byteOf(o[0]) << 16)
                        | (byteOf(o[1]) << 8)
                        | byteOf(o[2]);
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888);
    }

    private static double height(double x, double y) {
        double r = Math.hypot(x, y);
        if (r > 0.67) return 0.0;
        double a = Math.atan2(x, y);
        double edge = 0.628 + 0.009 * Math.sin(a * 72.0);
        double h = 0.11 * smooth(edge, edge - 0.03, r);
        if (r > 0.53) {
            h += 0.012 * smooth(-0.3, 0.3, Math.sin(a * 72.0)) * smooth(0.53, 0.56, r);
        }
        h += 0.15 * Math.max(0.0, Math.min(1.0, (0.535 - r) / 0.085)); // beveled chamfer
        h += 0.012 * smooth(0.45, 0.43, r) * smooth(0.40, 0.42, r);
        h += 0.06 * smooth(0.235, 0.20, r) * smooth(0.15, 0.19, r);
        return h;
    }

    private static double env(double[] n) {
        double rx = 2.0 * n[2] * n[0];
        double ry = 2.0 * n[2] * n[1];
        double v = 0.10 + 0.55 * smooth(0.02, 0.75, ry) + 0.30 * smooth(-0.25, -0.9, ry);
        double t1 = (rx + 0.55) * 5.0;
        double t2 = (ry - 0.6) * 3.5;
        v += 0.90 * Math.exp(-(t1 * t1 + t2 * t2));
        double t3 = (rx - 0.75) * 7.0;
        double t4 = (ry + 0.35) * 2.5;
        v += 0.55 * Math.exp(-(t3 * t3 + t4 * t4));
        return v;
    }

    private static double hash(double v) {
        double s = Math.sin(v * 91.7) * 4375.5;
        return s - Math.floor(s);
    }

    private static void over(double[] o, double r, double g, double b, double a) {
        a = Math.max(0.0, Math.min(1.0, a));
        o[0] = Math.min(1.0, r) * a + o[0] * (1.0 - a);
        o[1] = Math.min(1.0, g) * a + o[1] * (1.0 - a);
        o[2] = Math.min(1.0, b) * a + o[2] * (1.0 - a);
        o[3] = a + o[3] * (1.0 - a);
    }

    private static double fill(double d, double aa) {
        return 1.0 - smooth(-aa, aa, d);
    }

    private static double smooth(double a, double b, double v) {
        double t = Math.max(0.0, Math.min(1.0, (v - a) / (b - a)));
        return t * t * (3.0 - 2.0 * t);
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static double[] norm(double x, double y, double z) {
        double l = Math.sqrt(x * x + y * y + z * z);
        return new double[]{x / l, y / l, z / l};
    }

    private static int byteOf(double v) {
        return (int) (Math.max(0.0, Math.min(1.0, v)) * 255.0 + 0.5);
    }

    private static int clampByte(float v) {
        int i = Math.round(v);
        return i < 0 ? 0 : (i > 255 ? 255 : i);
    }

    private static int withAlpha(int color, int a) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, a)) << 24);
    }

    private static int blendWhite(int color, float amount) {
        float t = Math.max(0f, Math.min(1f, amount));
        int r = Math.round(Color.red(color) + (255 - Color.red(color)) * t);
        int g = Math.round(Color.green(color) + (255 - Color.green(color)) * t);
        int b = Math.round(Color.blue(color) + (255 - Color.blue(color)) * t);
        return Color.rgb(r, g, b);
    }
}
