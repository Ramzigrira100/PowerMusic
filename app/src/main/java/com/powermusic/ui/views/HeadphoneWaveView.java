package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.Nullable;

/**
 * Real-audio reactive HeadphoneWaveView (1598x672 design canvas).
 *
 * Preserves the exact visual geometry and palette of the user's attached
 * HeadphoneWaveView (indigo-violet backdrop, 4 translucent silk wave hills,
 * 6-row dotted particle wave matrix, 3 triple-bloom cyan/blue filaments,
 * twin mirrored ear-cups with blue-white glow & horizontal laser flares,
 * and 7 glossy magenta-rimmed bokeh spheres).
 *
 * Strictly real-audio reactive — zero fake oscillations when paused/silent:
 *  - Left ear-cup glow, white core & flare scale from real leftLevel.
 *  - Right ear-cup glow, white core & flare scale from real rightLevel.
 *  - The 4 silk hills, 6-row dotted matrix & 3 neon filaments deform directly
 *    from real FFT bars[], energy, and bassEnergy.
 *  - The 7 bokeh spheres breathe strictly from real frequency bands + bassEnergy.
 *  - Wave phase advances ONLY while playing with real audio energy > 0.
 *  - Stops scheduling animation frames once paused and settled at rest.
 *
 * Zero object allocations inside onDraw(): all Paints, Paths, Shaders, Matrices
 * and RectFs are pre-allocated once and reused via Matrix transforms.
 */
public class HeadphoneWaveView extends View {

    private static final float DESIGN_W = 1598f;
    private static final float DESIGN_H = 672f;
    private static final float MIRROR_X = 794f;
    private static final int BAR_COUNT = 24;

    // Real audio state (target vs smoothed)
    private final float[] targetBars = new float[BAR_COUNT];
    private final float[] smoothBars = new float[BAR_COUNT];
    private float targetLeft = 0f;
    private float targetRight = 0f;
    private float smoothLeft = 0f;
    private float smoothRight = 0f;
    private float targetEnergy = 0f;
    private float smoothEnergy = 0f;
    private float targetBass = 0f;
    private float smoothBass = 0f;
    private boolean playing = false;
    private boolean signalActive = false;
    private float wavePhase = 0f;
    private long lastTickMs = 0L;

    // Reusable buffers for curve deformation (no per-frame float[] allocation)
    private final float[] workPts = new float[20];

    // Exact hill base coordinates from user's design (x, y pairs)
    private static final float[] HILL_MAGENTA = {330, 320, 525, 245, 640, 300, 850, 181, 1000, 292, 1125, 270, 1265, 325};
    private static final float[] HILL_VIOLET  = {330, 325, 470, 285, 560, 295, 705, 191, 850, 300, 955, 232, 1100, 305, 1265, 330};
    private static final float[] HILL_CYAN    = {330, 335, 480, 275, 620, 255, 790, 302, 920, 225, 1060, 305, 1180, 285, 1265, 330};
    private static final float[] HILL_WHITE   = {330, 338, 520, 300, 700, 318, 870, 285, 1000, 240, 1130, 318, 1265, 335};

    // Exact neon filament base coordinates from user's design
    private static final float[] LINE_CYAN_BRIGHT = {330, 345, 490, 275, 620, 372, 770, 335, 880, 385, 960, 383, 1150, 310, 1265, 345};
    private static final float[] LINE_BLUE_WIDE   = {330, 340, 450, 305, 540, 310, 640, 385, 770, 350, 880, 400, 990, 365, 1120, 325, 1265, 350};
    private static final float[] LINE_ICE_CORE    = {330, 338, 455, 296, 550, 318, 640, 372, 765, 338, 875, 388, 1000, 360, 1150, 320, 1265, 342};

    // Exact 7 bokeh spheres: x, y, r, isBlur (1 or 0), mapped FFT band index
    private static final float[] BALL_X    = {523, 209, 396, 933, 976, 1395, 45};
    private static final float[] BALL_Y    = {28,  249, 371, 258, 441, 293,  435};
    private static final float[] BALL_R    = {26,  20,  23,  21,  45,  80,   70};
    private static final boolean[] BALL_BLUR = {false, false, false, false, false, true, true};
    private static final int[] BALL_BAND   = {6, 1, 4, 14, 17, 21, 0};

    // Pre-allocated drawing primitives
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path wavePath = new Path();
    private final Path cupPath = new Path();
    private final Path clipPath = new Path();
    private final RectF clipRect = new RectF();
    private final Matrix matrix = new Matrix();

    // Pre-allocated static shaders (no allocation in onDraw!)
    private final LinearGradient bgShader;
    private final LinearGradient cupShader;
    private final LinearGradient hillMagentaShader;
    private final LinearGradient hillVioletShader;
    private final LinearGradient hillCyanShader;
    private final LinearGradient hillWhiteShader;

    // Unit RadialGradients reused with Matrix transforms
    private final RadialGradient glowCenterShader;
    private final RadialGradient glowMagentaShader;
    private final RadialGradient glowIndigoShader;
    private final RadialGradient cupBackDarkShader;
    private final RadialGradient cupBackMidShader;
    private final RadialGradient cupBlueAuraShader;
    private final RadialGradient cupCyanBeamShader;
    private final RadialGradient cupWhiteCoreShader;
    private final RadialGradient cupFlareWhiteShader;
    private final RadialGradient cupFlareBlueShader;
    private final RadialGradient ballSharpShader;
    private final RadialGradient ballBlurShader;

    private final float cornerRadiusPx;
    private int cachedW = -1;
    private int cachedH = -1;

    public HeadphoneWaveView(Context context) {
        this(context, null);
    }

    public HeadphoneWaveView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public HeadphoneWaveView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        float density = context.getResources().getDisplayMetrics().density;
        cornerRadiusPx = 14f * density;

        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);

        dotPaint.setStyle(Paint.Style.FILL);

        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(Math.max(1f, 1.15f * density));
        borderPaint.setColor(0x5535D8FF);

        // Pre-build static ear-cup Bezier cushion path once
        cupPath.moveTo(245f, 5f);
        cupPath.cubicTo(320f, 15f, 355f, 160f, 356f, 320f);
        cupPath.cubicTo(355f, 490f, 325f, 625f, 250f, 640f);
        cupPath.cubicTo(190f, 630f, 172f, 500f, 172f, 320f);
        cupPath.cubicTo(172f, 140f, 190f, 10f, 245f, 5f);
        cupPath.close();

        // Pre-build static LinearGradients
        bgShader = new LinearGradient(
                0f, 0f, 0f, DESIGN_H,
                new int[]{0xFF2B1F5E, 0xFF3A1D72, 0xFF15144A},
                null, Shader.TileMode.CLAMP);

        cupShader = new LinearGradient(
                172f, 0f, 356f, 0f,
                new int[]{0xFF191A33, 0xFF22143F, 0xFF5A2A78},
                new float[]{0f, 0.65f, 1f}, Shader.TileMode.CLAMP);

        hillMagentaShader = makeHillShader(0xD9FF2FB4);
        hillVioletShader  = makeHillShader(0xBBC9C4FF);
        hillCyanShader    = makeHillShader(0x999AF4FF);
        hillWhiteShader   = makeHillShader(0x66FFFFFF);

        // Pre-build unit RadialGradients (transformed via setLocalMatrix)
        glowCenterShader    = makeGlowShader(0x885B2390);
        glowMagentaShader   = makeGlowShader(0x99E02CC0);
        glowIndigoShader    = makeGlowShader(0x555F6BD0);
        cupBackDarkShader   = makeGlowShader(0xF01C2142);
        cupBackMidShader    = makeGlowShader(0xCC2C3150);
        cupBlueAuraShader   = makeGlowShader(0xFF1F6BFF);
        cupCyanBeamShader   = makeGlowShader(0xDD2FA8FF);
        cupWhiteCoreShader  = makeGlowShader(0xFFFFFFFF);
        cupFlareWhiteShader = makeGlowShader(0xAAFFFFFF);
        cupFlareBlueShader  = makeGlowShader(0x662F7BFF);

        ballSharpShader = new RadialGradient(
                -0.3f, -0.2f, 1.3f,
                new int[]{0xFF12104A, 0xFF241A66, 0xFFB86AC8, 0xFFD890D8},
                new float[]{0f, 0.45f, 0.90f, 1f}, Shader.TileMode.CLAMP);

        ballBlurShader = new RadialGradient(
                -0.3f, -0.2f, 1.3f,
                new int[]{0xFF12104A, 0xFF241A66, 0xFFB86AC8, 0x00804090},
                new float[]{0f, 0.45f, 0.72f, 1f}, Shader.TileMode.CLAMP);
    }

    private static LinearGradient makeHillShader(int color) {
        return new LinearGradient(
                0f, 165f, 0f, 345f,
                color, color & 0x22FFFFFF, Shader.TileMode.CLAMP);
    }

    private static RadialGradient makeGlowShader(int color) {
        return new RadialGradient(
                0f, 0f, 1f,
                new int[]{color, color, color & 0x00FFFFFF},
                new float[]{0f, 0.25f, 1f}, Shader.TileMode.CLAMP);
    }

    public void setPlaying(boolean playing) {
        if (this.playing == playing) return;
        this.playing = playing;
        if (!playing) {
            signalActive = false;
            targetEnergy = 0f;
            targetBass = 0f;
            targetLeft = 0f;
            targetRight = 0f;
            for (int i = 0; i < BAR_COUNT; i++) targetBars[i] = 0f;
        }
        invalidate();
    }

    public void updateSpectrum(@Nullable float[] bars, float energy, float bassEnergy) {
        if (playing && bars != null && bars.length > 0) {
            float maxSeen = 0f;
            for (int i = 0; i < BAR_COUNT; i++) {
                int src = Math.min(bars.length - 1, (i * bars.length) / BAR_COUNT);
                float v = bars[src];
                float clamped = Float.isFinite(v) ? Math.max(0f, Math.min(1f, v)) : 0f;
                targetBars[i] = clamped;
                if (clamped > maxSeen) maxSeen = clamped;
            }
            targetEnergy = Float.isFinite(energy) ? Math.max(0f, Math.min(1f, energy)) : 0f;
            targetBass = Float.isFinite(bassEnergy) ? Math.max(0f, Math.min(1f, bassEnergy)) : 0f;
            if (maxSeen > 0.008f || targetEnergy > 0.008f) {
                signalActive = true;
            }
        } else {
            targetEnergy = 0f;
            targetBass = 0f;
            for (int i = 0; i < BAR_COUNT; i++) targetBars[i] = 0f;
            if (!playing) signalActive = false;
        }
        if (isShown()) invalidate();
    }

    public void updateStereoLevels(float leftLevel, float rightLevel,
                                   float energy, float bassEnergy, boolean active) {
        boolean live = playing && active;
        signalActive = live;
        targetLeft = live && Float.isFinite(leftLevel) ? Math.max(0f, Math.min(1f, leftLevel)) : 0f;
        targetRight = live && Float.isFinite(rightLevel) ? Math.max(0f, Math.min(1f, rightLevel)) : 0f;
        targetEnergy = live && Float.isFinite(energy) ? Math.max(0f, Math.min(1f, energy)) : 0f;
        targetBass = live && Float.isFinite(bassEnergy) ? Math.max(0f, Math.min(1f, bassEnergy)) : 0f;
        if (!live) {
            for (int i = 0; i < BAR_COUNT; i++) targetBars[i] = 0f;
        }
        if (isShown()) invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        if (w != cachedW || h != cachedH) {
            cachedW = w;
            cachedH = h;
            clipRect.set(0f, 0f, w, h);
            clipPath.rewind();
            clipPath.addRoundRect(clipRect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW);
        }

        // Smooth real-audio telemetry (fast attack, graceful decay)
        long nowMs = SystemClock.uptimeMillis();
        float dt = lastTickMs == 0L ? 0.016f : Math.min(0.05f, (nowMs - lastTickMs) / 1000f);
        lastTickMs = nowMs;

        float stillMoving = 0f;
        smoothLeft = approach(smoothLeft, targetLeft, dt, 16f, 6f);
        smoothRight = approach(smoothRight, targetRight, dt, 16f, 6f);
        smoothEnergy = approach(smoothEnergy, targetEnergy, dt, 14f, 5.5f);
        smoothBass = approach(smoothBass, targetBass, dt, 18f, 5f);
        stillMoving = Math.max(stillMoving, Math.max(smoothLeft, Math.max(smoothRight, Math.max(smoothEnergy, smoothBass))));

        for (int i = 0; i < BAR_COUNT; i++) {
            smoothBars[i] = approach(smoothBars[i], targetBars[i], dt, 18f, 6.2f);
            if (smoothBars[i] > stillMoving) stillMoving = smoothBars[i];
        }

        // Advance phase strictly proportional to real audio energy while playing
        if (playing && smoothEnergy > 0.004f) {
            wavePhase += dt * (1.25f + smoothEnergy * 3.8f + smoothBass * 2.1f);
            if (wavePhase > 6283.18f) wavePhase -= 6283.18f;
        }

        // Compute cover/fit scale keeping the full 1598x672 ear-cup composition visible
        float sx = w / DESIGN_W;
        float sy = h / DESIGN_H;
        float s = Math.max(sx, sy);
        // Ensure both facing ear-cups stay nicely inside narrow portrait widths
        if (sx < sy * 0.90f) s = sx;
        float tx = (w - DESIGN_W * s) * 0.5f;
        float ty = (h - DESIGN_H * s) * 0.5f;

        canvas.save();
        canvas.clipPath(clipPath);
        canvas.drawColor(0xFF15144A);

        canvas.save();
        canvas.translate(tx, ty);
        canvas.scale(s, s);

        // Backdrop gradient
        fillShader(bgShader, 255);
        canvas.drawRect(0f, 0f, DESIGN_W, DESIGN_H, paint);

        // Ambient chamber glows driven subtly by real bass & energy
        float centerAlpha = 0.55f + 0.45f * Math.min(1f, smoothEnergy * 1.35f);
        float magAlpha = 0.30f + 0.70f * Math.min(1f, smoothBass * 1.35f);
        float indAlpha = 0.38f + 0.62f * Math.min(1f, smoothEnergy * 1.25f);
        drawGlow(canvas, glowCenterShader, 794f, 300f, 620f, 300f, centerAlpha);
        drawGlow(canvas, glowMagentaShader, 835f, 185f, 110f + 55f * smoothBass, 85f + 40f * smoothBass, magAlpha);
        drawGlow(canvas, glowIndigoShader, 700f, 200f, 130f + 40f * smoothEnergy, 90f + 28f * smoothEnergy, indAlpha);

        // 4 real-audio silk FFT wave hills
        drawHill(canvas, HILL_MAGENTA, hillMagentaShader, 0, 1.05f, 0.0f);
        drawHill(canvas, HILL_VIOLET,  hillVioletShader,  4, 0.95f, 1.8f);
        drawHill(canvas, HILL_CYAN,    hillCyanShader,    9, 0.92f, 3.4f);
        drawHill(canvas, HILL_WHITE,   hillWhiteShader,   14, 0.85f, 4.7f);

        // 6-row dotted particle wave matrix driven by real FFT interpolation
        drawDotMatrix(canvas);

        // 3 triple-bloom glowing cyan/blue filaments driven by real FFT + L/R edges
        drawFilament(canvas, LINE_CYAN_BRIGHT, 0xFF35D8FF, 3f, 2, 0.0f);
        drawFilament(canvas, LINE_BLUE_WIDE,   0xFF2E8BFF, 6f, 6, 1.1f);
        drawFilament(canvas, LINE_ICE_CORE,    0xFF9CEBFF, 3f, 11, 2.2f);

        // Left ear-cup (real LEFT channel level)
        drawEarCup(canvas, smoothLeft);

        // Right ear-cup mirrored at x = 794 (real RIGHT channel level)
        canvas.save();
        canvas.scale(-1f, 1f, MIRROR_X, 0f);
        drawEarCup(canvas, smoothRight);
        canvas.restore();

        // 7 glossy purple-magenta bokeh spheres reacting to real FFT bands
        for (int i = 0; i < BALL_X.length; i++) {
            float bv = smoothBars[BALL_BAND[i]];
            drawBall(canvas, BALL_X[i], BALL_Y[i], BALL_R[i], BALL_BLUR[i], bv, i * 0.95f);
        }

        canvas.restore();

        // Crisp hairline chamber frame
        canvas.drawRoundRect(clipRect, cornerRadiusPx, cornerRadiusPx, borderPaint);
        canvas.restore();

        // Continue animating strictly while playing with signal or settling to rest
        if (playing && (signalActive || stillMoving > 0.002f)) {
            postInvalidateOnAnimation();
        } else if (!playing && stillMoving > 0.002f) {
            postInvalidateOnAnimation();
        }
    }

    private void drawHill(Canvas canvas, float[] basePts, LinearGradient shader,
                          int bandOffset, float ampGain, float phaseOffset) {
        buildAudioCurve(basePts, bandOffset, ampGain, phaseOffset, true);
        wavePath.lineTo(1265f, 345f);
        wavePath.quadTo(800f, 290f + 16f * smoothBass, 330f, 350f);
        wavePath.close();

        float alphaBoost = 0.42f + 0.58f * Math.min(1f, smoothEnergy * 1.35f + smoothBass * 0.4f);
        fillShader(shader, clampByte(Math.round(alphaBoost * 255f)));
        canvas.drawPath(wavePath, paint);
    }

    private void drawDotMatrix(Canvas canvas) {
        float activeScale = 0.14f + 0.86f * Math.min(1f, smoothEnergy * 1.4f + smoothBass * 0.4f);
        float baseAmp = 14f * smoothEnergy + 10f * smoothBass;
        for (int r = 0; r < 6; r++) {
            int baseColor = (r % 2 == 0) ? 0xFFE8F4FF : 0xAA8FB8FF;
            int baseAlpha = Color.alpha(baseColor);
            dotPaint.setColor(baseColor);
            dotPaint.setAlpha(clampByte(Math.round(baseAlpha * (0.42f + 0.58f * activeScale))));
            float rad = r < 2 ? 2.0f : 2.6f;
            float rowY = 300f + r * 13f;
            for (int x = 335; x < 1260; x += 11) {
                float u = (x - 335f) / (1260f - 335f);
                float bin = sampleBandSmooth(u);
                float env = (float) Math.sin(u * Math.PI);
                float wave = (float) Math.sin(x / 110f + wavePhase * 2.0f + r * 0.25f) * (baseAmp + bin * 26f) * env;
                float y = rowY + wave;
                canvas.drawCircle(x, y, rad + bin * 1.15f, dotPaint);
            }
        }
    }

    private void drawFilament(Canvas canvas, float[] basePts, int color, float baseWidth,
                              int bandOffset, float phaseOffset) {
        buildAudioCurve(basePts, bandOffset, 0.92f, phaseOffset, false);
        float energyBoost = 0.55f + 0.65f * Math.min(1f, smoothEnergy * 1.3f);
        strokePaint.setColor(color);
        for (int i = 3; i >= 1; i--) {
            float w = baseWidth * (i == 1 ? (0.85f + 0.5f * smoothEnergy) : i * 2.2f);
            strokePaint.setStrokeWidth(w);
            int a = (i == 1)
                    ? clampByte(Math.round(255f * Math.min(1f, 0.65f + 0.45f * smoothEnergy)))
                    : clampByte(Math.round((90f / i) * energyBoost));
            strokePaint.setAlpha(a);
            canvas.drawPath(wavePath, strokePaint);
        }
    }

    private void buildAudioCurve(float[] basePts, int bandOffset, float ampGain,
                                 float phaseOffset, boolean isHill) {
        final float baselineY = isHill ? 332f : 344f;
        int n = basePts.length;
        int innerCount = (n / 2) - 2;
        for (int i = 0; i < n; i += 2) {
            float x = basePts[i];
            float yBase = basePts[i + 1];
            float y = yBase;
            if (i == 0) {
                // Anchor left edge subtly to real LEFT channel level
                y = baselineY + (yBase - baselineY) * (0.25f + 0.75f * smoothLeft);
            } else if (i == n - 2) {
                // Anchor right edge subtly to real RIGHT channel level
                y = baselineY + (yBase - baselineY) * (0.25f + 0.75f * smoothRight);
            } else {
                int idx = (i / 2) - 1;
                float u = innerCount > 1 ? (float) idx / (float) (innerCount - 1) : 0.5f;
                int bIdx = (bandOffset + Math.round(u * 11f)) % BAR_COUNT;
                float bandVal = smoothBars[bIdx];
                // When silent/paused (bandVal == 0, smoothEnergy == 0), curve rests gently low.
                // When audio plays, real FFT magnitude pushes the exact designer silhouette alive!
                float strength = Math.min(1.45f, 0.14f + (bandVal * 1.18f + smoothEnergy * 0.28f) * ampGain);
                float ripple = (playing && smoothEnergy > 0.005f)
                        ? (float) Math.sin(wavePhase * 1.6f + phaseOffset + idx * 1.15f) * (10f * smoothEnergy + 12f * bandVal)
                        : 0f;
                y = baselineY + (yBase - baselineY) * strength + ripple;
                if (isHill) {
                    y = Math.max(42f, Math.min(baselineY + 14f, y));
                } else {
                    y = Math.max(150f, Math.min(500f, y));
                }
            }
            workPts[i] = x;
            workPts[i + 1] = y;
        }

        wavePath.rewind();
        float px = workPts[0];
        float py = workPts[1];
        wavePath.moveTo(px, py);
        for (int i = 2; i < n; i += 2) {
            float x = workPts[i];
            float y = workPts[i + 1];
            float mid = (px + x) * 0.5f;
            wavePath.cubicTo(mid, py, mid, y, x, y);
            px = x;
            py = y;
        }
    }

    private void drawEarCup(Canvas canvas, float channelLevel) {
        float lv = Math.max(0f, Math.min(1f, channelLevel));
        float glowBoost = 0.28f + 0.72f * lv;
        float coreBoost = 0.35f + 0.65f * lv;

        // Back blurred housing (exact design coords)
        drawGlow(canvas, cupBackDarkShader, 110f, 290f, 150f, 420f, 1f);
        drawGlow(canvas, cupBackMidShader, 75f, 140f, 90f, 200f, 1f);

        // Blue aura behind cushion scaled by real L/R channel level
        drawGlow(canvas, cupBlueAuraShader, 345f, 320f, 76f + 46f * lv, 240f + 95f * lv, glowBoost);

        // Cushioned ear-cup body
        fillShader(cupShader, 255);
        canvas.drawPath(cupPath, paint);

        // Inner cyan beam & white emission core strictly reflecting real L/R channel
        drawGlow(canvas, cupCyanBeamShader, 335f, 318f, 34f + 26f * lv, 130f + 68f * lv, glowBoost);
        drawGlow(canvas, cupWhiteCoreShader, 335f, 310f, 20f + 20f * lv, 52f + 42f * lv, coreBoost);

        // Horizontal laser flares shooting inward from each ear-cup
        drawGlow(canvas, cupFlareWhiteShader, 420f, 322f, 68f + 120f * lv, 10f + 9f * lv, glowBoost);
        drawGlow(canvas, cupFlareBlueShader,  420f, 450f, 75f + 100f * lv, 4f + 3.5f * lv, 0.25f + 0.75f * lv);
    }

    private void drawBall(Canvas canvas, float x, float y, float r, boolean blur, float bandVal, float offset) {
        float drift = (playing && smoothEnergy > 0.004f)
                ? (float) Math.sin(wavePhase * 0.9f + offset) * (4f + 12f * smoothEnergy)
                : 0f;
        float cy = y + drift;
        float drawR = (blur ? r * 1.15f : r) * (1f + bandVal * 0.14f + smoothBass * 0.05f);

        RadialGradient shader = blur ? ballBlurShader : ballSharpShader;
        matrix.setScale(drawR, drawR);
        matrix.postTranslate(x, cy);
        shader.setLocalMatrix(matrix);
        fillShader(shader, blur ? clampByte(Math.round(170 + 85 * Math.min(1f, smoothEnergy + bandVal))) : 255);
        canvas.drawCircle(x, cy, drawR, paint);
    }

    private void drawGlow(Canvas canvas, RadialGradient shader,
                          float x, float y, float rx, float ry, float alphaMul) {
        if (alphaMul <= 0.01f) return;
        matrix.setScale(rx, ry);
        matrix.postTranslate(x, y);
        shader.setLocalMatrix(matrix);
        fillShader(shader, clampByte(Math.round(Math.min(1f, alphaMul) * 255f)));
        canvas.drawRect(x - rx, y - ry, x + rx, y + ry, paint);
    }

    private void fillShader(Shader shader, int alpha) {
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(shader);
        paint.setAlpha(alpha);
    }

    private float sampleBandSmooth(float u) {
        float pos = Math.max(0f, Math.min(1f, u)) * (BAR_COUNT - 1);
        int i0 = (int) pos;
        int i1 = Math.min(BAR_COUNT - 1, i0 + 1);
        float frac = pos - i0;
        return smoothBars[i0] + (smoothBars[i1] - smoothBars[i0]) * frac;
    }

    private static float approach(float current, float target, float dt, float attack, float release) {
        float rate = target > current ? attack : release;
        float k = 1f - (float) Math.exp(-rate * dt);
        float next = current + (target - current) * k;
        return next < 0.001f && target == 0f ? 0f : next;
    }

    private static int clampByte(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }
}
