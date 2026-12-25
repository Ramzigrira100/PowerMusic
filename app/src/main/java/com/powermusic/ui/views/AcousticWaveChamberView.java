package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Binaural Acoustic Wave Chamber hero visualizer:
 * Two facing 3D studio headphone ear-cups emitting independent L/R real-audio
 * cyan beams, 3 overlapping translucent silk FFT wave plumes (magenta -> violet -> cyan),
 * 3 glittering particle wave ribbons, twin neon laser filaments, and floating
 * 3D glossy acoustic spheres.
 *
 * Strictly real-audio reactive: every hill, beam, ribbon, filament, and orb pulse
 * responds directly to real FFT bars[], left/right stereo levels, energy, and bassEnergy.
 * Calms cleanly when paused or silent (zero fake oscillations).
 */
public class AcousticWaveChamberView extends View {

    private static final int BAR_COUNT = 24;
    private static final int DOT_COLS = 52;
    private static final int ORB_COUNT = 9;

    private final float density;

    // Real audio telemetry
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
    private float wavePhase = 0f;
    private long lastTickMs = 0L;

    // Deterministic 3D bokeh acoustic spheres (xFrac, yFrac, radiusDp, depth, tint, bandIdx)
    private static final float[] ORB_X = {0.145f, 0.255f, 0.345f, 0.568f, 0.625f, 0.855f, 0.048f, 0.945f, 0.455f};
    private static final float[] ORB_Y = {0.34f,  0.54f,  0.11f,  0.34f,  0.76f,  0.48f,  0.72f,  0.22f,  0.24f};
    private static final float[] ORB_R = {5.5f,   7.5f,   8.2f,   6.4f,   14.0f,  15.5f,  14.5f,  5.0f,   4.5f};
    private static final float[] ORB_D = {0.72f,  0.78f,  0.66f,  0.88f,  0.96f,  1.00f,  0.92f,  0.60f,  0.56f};
    private static final int[]   ORB_BAND = {1, 4, 9, 13, 16, 20, 2, 18, 11};

    // Pre-allocated Paints, Paths & Rects (zero allocations in onDraw)
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint deckPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint deckRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint beamPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint plumeFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint plumeRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint laserBloomPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint laserMidPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint laserCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cupShellPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cupPadPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cupInnerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cupRimGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cupSpecPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint orbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint orbRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint orbSpecPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path plumePath = new Path();
    private final Path plumeRimPath = new Path();
    private final Path filamentPath = new Path();
    private final Path deckPath = new Path();
    private final RectF panelRect = new RectF();
    private final RectF oval = new RectF();

    private Shader bgShader;
    private Shader centerGlowShader;
    private Shader plumeMagentaShader;
    private Shader plumeVioletShader;
    private Shader plumeCyanShader;
    private Shader deckShader;
    private Shader leftBeamShader;
    private Shader rightBeamShader;
    private Shader leftShellShader;
    private Shader rightShellShader;
    private Shader leftPadShader;
    private Shader rightPadShader;
    private final Shader[] orbShaders = new Shader[ORB_COUNT];
    private int cachedW = -1;
    private int cachedH = -1;

    public AcousticWaveChamberView(Context context) {
        this(context, null);
    }

    public AcousticWaveChamberView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public AcousticWaveChamberView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = context.getResources().getDisplayMetrics().density;

        bgPaint.setStyle(Paint.Style.FILL);
        haloPaint.setStyle(Paint.Style.FILL);
        deckPaint.setStyle(Paint.Style.FILL);

        deckRimPaint.setStyle(Paint.Style.STROKE);
        deckRimPaint.setStrokeWidth(Math.max(1f, 1.4f * density));
        deckRimPaint.setColor(0x6638BDF8);

        beamPaint.setStyle(Paint.Style.FILL);
        plumeFillPaint.setStyle(Paint.Style.FILL);

        plumeRimPaint.setStyle(Paint.Style.STROKE);
        plumeRimPaint.setStrokeCap(Paint.Cap.ROUND);
        plumeRimPaint.setStrokeJoin(Paint.Join.ROUND);

        dotPaint.setStyle(Paint.Style.FILL);

        laserBloomPaint.setStyle(Paint.Style.STROKE);
        laserBloomPaint.setStrokeCap(Paint.Cap.ROUND);
        laserBloomPaint.setStrokeJoin(Paint.Join.ROUND);

        laserMidPaint.setStyle(Paint.Style.STROKE);
        laserMidPaint.setStrokeCap(Paint.Cap.ROUND);
        laserMidPaint.setStrokeJoin(Paint.Join.ROUND);

        laserCorePaint.setStyle(Paint.Style.STROKE);
        laserCorePaint.setStrokeCap(Paint.Cap.ROUND);
        laserCorePaint.setStrokeJoin(Paint.Join.ROUND);

        cupShellPaint.setStyle(Paint.Style.FILL);
        cupPadPaint.setStyle(Paint.Style.FILL);
        cupInnerPaint.setStyle(Paint.Style.FILL);
        cupInnerPaint.setColor(0xFF060914);

        cupRimGlowPaint.setStyle(Paint.Style.STROKE);
        cupRimGlowPaint.setStrokeCap(Paint.Cap.ROUND);

        cupSpecPaint.setStyle(Paint.Style.STROKE);
        cupSpecPaint.setStrokeCap(Paint.Cap.ROUND);
        cupSpecPaint.setColor(0x48E0F2FE);
        cupSpecPaint.setStrokeWidth(Math.max(1f, 1.6f * density));

        orbPaint.setStyle(Paint.Style.FILL);
        orbRimPaint.setStyle(Paint.Style.STROKE);
        orbRimPaint.setStrokeWidth(Math.max(0.8f, 1.0f * density));
        orbSpecPaint.setStyle(Paint.Style.FILL);
        orbSpecPaint.setColor(0xDDFCE7F3);

        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(Math.max(1f, 1.25f * density));
        borderPaint.setColor(0x5538BDF8);
    }

    public void setPlaying(boolean playing) {
        if (this.playing == playing) return;
        this.playing = playing;
        if (!playing) {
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
            for (int i = 0; i < BAR_COUNT; i++) {
                int src = Math.min(bars.length - 1, (i * bars.length) / BAR_COUNT);
                float v = bars[src];
                targetBars[i] = Float.isFinite(v) ? Math.max(0f, Math.min(1f, v)) : 0f;
            }
            targetEnergy = Float.isFinite(energy) ? Math.max(0f, Math.min(1f, energy)) : 0f;
            targetBass = Float.isFinite(bassEnergy) ? Math.max(0f, Math.min(1f, bassEnergy)) : 0f;
        } else if (!playing) {
            targetEnergy = 0f;
            targetBass = 0f;
            for (int i = 0; i < BAR_COUNT; i++) targetBars[i] = 0f;
        }
        if (isShown()) invalidate();
    }

    public void updateStereoLevels(float leftLevel, float rightLevel, float energy, float bassEnergy, boolean active) {
        boolean live = playing && active;
        targetLeft = live && Float.isFinite(leftLevel) ? Math.max(0f, Math.min(1f, leftLevel)) : 0f;
        targetRight = live && Float.isFinite(rightLevel) ? Math.max(0f, Math.min(1f, rightLevel)) : 0f;
        targetEnergy = live && Float.isFinite(energy) ? Math.max(0f, Math.min(1f, energy)) : 0f;
        targetBass = live && Float.isFinite(bassEnergy) ? Math.max(0f, Math.min(1f, bassEnergy)) : 0f;
        if (isShown()) invalidate();
    }

    private void rebuildShaders(int w, int h) {
        float midY = h * 0.50f;
        float topY = h * 0.14f;
        float botY = h * 0.72f;

        bgShader = new LinearGradient(
                0f, 0f, 0f, h,
                new int[]{0xFF0A0D20, 0xFF100C2B, 0xFF040611},
                new float[]{0f, 0.52f, 1f},
                Shader.TileMode.CLAMP);

        centerGlowShader = new RadialGradient(
                w * 0.5f, midY, Math.max(w * 0.44f, h * 0.60f),
                new int[]{0x5538BDF8, 0x44A855F7, 0x22EC4899, 0x00050614},
                new float[]{0f, 0.36f, 0.62f, 1f},
                Shader.TileMode.CLAMP);

        plumeMagentaShader = new LinearGradient(
                0f, topY, 0f, botY,
                new int[]{0xCCEC4899, 0x88A855F7, 0x004C1D95},
                new float[]{0f, 0.54f, 1f},
                Shader.TileMode.CLAMP);

        plumeVioletShader = new LinearGradient(
                0f, topY + h * 0.05f, 0f, botY,
                new int[]{0xC8C084FC, 0x7760A5FA, 0x001E1B4B},
                new float[]{0f, 0.56f, 1f},
                Shader.TileMode.CLAMP);

        plumeCyanShader = new LinearGradient(
                0f, topY + h * 0.10f, 0f, botY,
                new int[]{0xD6E0F2FE, 0x9938BDF8, 0x000C4A6E},
                new float[]{0f, 0.50f, 1f},
                Shader.TileMode.CLAMP);

        deckShader = new LinearGradient(
                0f, h * 0.84f, 0f, h,
                new int[]{0xFF0F172A, 0xFF070A16},
                null,
                Shader.TileMode.CLAMP);

        float lx = w * 0.21f;
        float rx = w * 0.79f;
        leftBeamShader = new LinearGradient(
                lx - w * 0.04f, 0f, w * 0.56f, 0f,
                new int[]{0xFFE0F2FE, 0xCC38BDF8, 0x446366F1, 0x00000000},
                new float[]{0f, 0.20f, 0.55f, 1f},
                Shader.TileMode.CLAMP);

        rightBeamShader = new LinearGradient(
                rx + w * 0.04f, 0f, w * 0.44f, 0f,
                new int[]{0xFFE0F2FE, 0xCC38BDF8, 0x446366F1, 0x00000000},
                new float[]{0f, 0.20f, 0.55f, 1f},
                Shader.TileMode.CLAMP);

        leftShellShader = new LinearGradient(
                0f, h * 0.08f, lx, h * 0.82f,
                new int[]{0xFF283048, 0xFF15192B, 0xFF070A14},
                new float[]{0f, 0.52f, 1f},
                Shader.TileMode.CLAMP);

        rightShellShader = new LinearGradient(
                w, h * 0.08f, rx, h * 0.82f,
                new int[]{0xFF283048, 0xFF15192B, 0xFF070A14},
                new float[]{0f, 0.52f, 1f},
                Shader.TileMode.CLAMP);

        leftPadShader = new LinearGradient(
                w * 0.06f, 0f, w * 0.24f, 0f,
                new int[]{0xFF0E1324, 0xFF33415E, 0xFF7DD3FC},
                new float[]{0f, 0.68f, 1f},
                Shader.TileMode.CLAMP);

        rightPadShader = new LinearGradient(
                w * 0.94f, 0f, w * 0.76f, 0f,
                new int[]{0xFF0E1324, 0xFF33415E, 0xFF7DD3FC},
                new float[]{0f, 0.68f, 1f},
                Shader.TileMode.CLAMP);

        // Pre-compute 3D bokeh orb radial gradients in normalized space around each base position
        for (int i = 0; i < ORB_COUNT; i++) {
            int hi = (i % 3 == 0) ? 0xFFF9A8D4 : (i % 3 == 1 ? 0xFFC4B5FD : 0xFF7DD3FC);
            int mid = (i % 2 == 0) ? 0xFF3B1D5A : 0xFF252052;
            orbShaders[i] = new RadialGradient(
                    -0.32f, -0.34f, 1.35f,
                    new int[]{hi, mid, 0xFF09071A},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP);
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        if (w != cachedW || h != cachedH || bgShader == null) {
            cachedW = w;
            cachedH = h;
            rebuildShaders(w, h);
        }

        // Time-step smooth real audio ballistics
        long now = SystemClock.uptimeMillis();
        if (lastTickMs == 0L) lastTickMs = now;
        float dt = Math.min(0.05f, Math.max(0.004f, (now - lastTickMs) / 1000f));
        lastTickMs = now;

        float rise = 1f - (float) Math.exp(-dt * 42.0);
        float fall = 1f - (float) Math.exp(-dt * 9.5);
        for (int i = 0; i < BAR_COUNT; i++) {
            float t = playing ? targetBars[i] : 0f;
            smoothBars[i] += (t - smoothBars[i]) * (t > smoothBars[i] ? rise : fall);
            if (smoothBars[i] < 0.003f) smoothBars[i] = 0f;
        }
        smoothLeft += ((playing ? targetLeft : 0f) - smoothLeft) * ((playing && targetLeft > smoothLeft) ? rise : fall);
        smoothRight += ((playing ? targetRight : 0f) - smoothRight) * ((playing && targetRight > smoothRight) ? rise : fall);
        smoothEnergy += ((playing ? targetEnergy : 0f) - smoothEnergy) * ((playing && targetEnergy > smoothEnergy) ? rise : fall);
        smoothBass += ((playing ? targetBass : 0f) - smoothBass) * ((playing && targetBass > smoothBass) ? rise : fall);

        // Advance phase strictly while playing with real audio energy (freezes cleanly when paused!)
        if (playing && smoothEnergy > 0.01f) {
            wavePhase += dt * (2.0f + smoothEnergy * 3.8f + smoothBass * 2.2f);
            if (wavePhase > 628.3f) wavePhase -= 628.3f;
        }

        float pad = 1.2f * density;
        float corner = 18f * density;
        panelRect.set(pad, pad, w - pad, h - pad);

        canvas.save();
        plumePath.reset();
        plumePath.addRoundRect(panelRect, corner, corner, Path.Direction.CW);
        canvas.clipPath(plumePath);

        // 1. Deep midnight indigo-violet cosmic backdrop
        bgPaint.setShader(bgShader);
        canvas.drawRect(0f, 0f, w, h, bgPaint);

        // Center atmospheric glow pulsing softly with real energy
        haloPaint.setShader(centerGlowShader);
        haloPaint.setAlpha(Math.round(36 + 214 * Math.min(1f, smoothEnergy * 0.7f + smoothBass * 0.4f)));
        canvas.drawRect(0f, 0f, w, h, haloPaint);
        haloPaint.setAlpha(255);

        float midY = h * 0.52f;
        float beamX0 = w * 0.16f;
        float beamX1 = w * 0.84f;
        float beamSpan = beamX1 - beamX0;

        // 2. Horizontal L/R Neon Acoustic Emission Beams (real L/R stereo driven)
        float lGlow = playing ? (0.05f + 0.95f * smoothLeft) : 0.04f;
        float rGlow = playing ? (0.05f + 0.95f * smoothRight) : 0.04f;
        float beamHalfH = h * (0.035f + 0.20f * smoothEnergy);

        beamPaint.setShader(leftBeamShader);
        beamPaint.setAlpha(Math.round(lGlow * 235));
        canvas.drawRect(beamX0 - w * 0.02f, midY - beamHalfH, w * 0.56f, midY + beamHalfH, beamPaint);

        beamPaint.setShader(rightBeamShader);
        beamPaint.setAlpha(Math.round(rGlow * 235));
        canvas.drawRect(w * 0.44f, midY - beamHalfH, beamX1 + w * 0.02f, midY + beamHalfH, beamPaint);
        beamPaint.setAlpha(255);

        // 3. Three Overlapping Translucent Silk Spectrum Hills (strictly real FFT driven)
        drawSilkPlume(canvas, beamX0, beamX1, midY, h * 0.34f, plumeMagentaShader, 0xCCFF66D8, 0.90f, 2, 0.0f);
        drawSilkPlume(canvas, beamX0, beamX1, midY + 2f * density, h * 0.27f, plumeVioletShader, 0xCCD8B4FE, 0.78f, 1, 1.35f);
        drawSilkPlume(canvas, beamX0, beamX1, midY + 4f * density, h * 0.21f, plumeCyanShader, 0xDDE0F2FE, 0.68f, 0, 2.70f);

        // 4. Dense Glittering Particle Wave Lattice (3 oscillating ribbons between L & R ear-cups)
        drawDotLattice(canvas, beamX0, beamSpan, midY, h * 0.115f);

        // 5. Twin Luminous Neon Laser Wave Filaments (white-hot electric blue + violet counter-wave)
        drawLaserFilament(canvas, beamX0, beamSpan, midY + 2f * density, h * 0.088f,
                1.15f, 0.0f, 0x66C084FC, 0xFFD8B4FE, 0xFFFAF5FF, 0.72f);
        drawLaserFilament(canvas, beamX0, beamSpan, midY + 4f * density, h * 0.105f,
                1.40f, 2.15f, 0x8838BDF8, 0xFF38BDF8, 0xFFFFFFFF, 1.0f);

        // 6. Facing 3D Studio Headphone Ear-Cups (Left & Right)
        drawHeadphoneCup(canvas, w, h, true, lGlow);
        drawHeadphoneCup(canvas, w, h, false, rGlow);

        // 7. Floating 3D Glossy Bokeh Acoustic Orbs (subtle bass-driven lift/pulse)
        drawFloatingOrbs(canvas, w, h);

        // 8. Curved Bottom Studio Deck Lip
        deckPath.reset();
        deckPath.moveTo(0f, h * 0.855f);
        deckPath.quadTo(w * 0.5f, h * 0.99f, w, h * 0.855f);
        deckPath.lineTo(w, h);
        deckPath.lineTo(0f, h);
        deckPath.close();
        deckPaint.setShader(deckShader);
        canvas.drawPath(deckPath, deckPaint);

        deckPath.reset();
        deckPath.moveTo(0f, h * 0.855f);
        deckPath.quadTo(w * 0.5f, h * 0.99f, w, h * 0.855f);
        canvas.drawPath(deckPath, deckRimPaint);

        canvas.restore();

        // Crisp neon cosmic outer border
        canvas.drawRoundRect(panelRect, corner, corner, borderPaint);

        // Smooth decay repaint when paused/stopping so waves settle cleanly to flat baseline
        if (!playing && (smoothEnergy > 0.004f || smoothLeft > 0.004f || smoothRight > 0.004f)) {
            postInvalidateOnAnimation();
        }
    }

    private void drawSilkPlume(Canvas canvas, float x0, float x1, float baseY, float maxH,
                               Shader fillShader, int rimColor, float ampScale, int bandOffset, float phaseOffset) {
        int pts = 12;
        float span = x1 - x0;
        plumeFillPaint.setShader(fillShader);
        plumePath.reset();
        plumeRimPath.reset();

        float prevX = x0;
        float prevY = baseY;
        plumePath.moveTo(x0, baseY);
        plumeRimPath.moveTo(x0, baseY);

        for (int i = 1; i <= pts; i++) {
            float t = i / (float) pts;
            float env = (float) Math.sin(t * Math.PI); // taper cleanly into L & R ear-cups
            env = env * (float) Math.sqrt(Math.max(0f, env));

            int bi0 = Math.min(BAR_COUNT - 1, (i * 2 + bandOffset) % BAR_COUNT);
            int bi1 = Math.min(BAR_COUNT - 1, (bi0 + 3) % BAR_COUNT);
            float realVal = (smoothBars[bi0] * 0.65f + smoothBars[bi1] * 0.35f);
            // Gentle crest shaping strictly proportional to real FFT value (zero height when silent!)
            float ripple = 0.72f + 0.28f * (float) Math.sin(t * 9.5f + wavePhase * 0.85f + phaseOffset);
            float height = realVal * maxH * ampScale * env * ripple;
            if (height < 0.8f * density && playing && smoothEnergy > 0.02f) {
                height = smoothEnergy * 5f * density * env;
            }
            float x = x0 + t * span;
            float y = baseY - height;
            float midX = (prevX + x) * 0.5f;
            plumePath.cubicTo(midX, prevY, midX, y, x, y);
            plumeRimPath.cubicTo(midX, prevY, midX, y, x, y);
            prevX = x;
            prevY = y;
        }
        plumePath.lineTo(x1, baseY);
        plumePath.close();

        canvas.drawPath(plumePath, plumeFillPaint);
        plumeRimPaint.setStrokeWidth(Math.max(0.8f, 1.15f * density));
        plumeRimPaint.setColor(playing ? rimColor : ((rimColor & 0x00FFFFFF) | 0x26000000));
        canvas.drawPath(plumeRimPath, plumeRimPaint);
    }

    private void drawDotLattice(Canvas canvas, float x0, float span, float midY, float maxAmp) {
        int rows = 3;
        float baseR = Math.max(0.95f, 1.18f * density);
        for (int r = 0; r < rows; r++) {
            float rowPhase = r * 1.12f;
            float freq = 3.2f + r * 0.65f;
            float ampMult = r == 0 ? 1.0f : (r == 1 ? 0.72f : 0.48f);
            int baseColor = r == 0 ? 0xFFE0F2FE : (r == 1 ? 0xFF7DD3FC : 0xFFC084FC);

            for (int i = 0; i < DOT_COLS; i++) {
                float t = i / (float) (DOT_COLS - 1);
                float env = (float) Math.sin(t * Math.PI);
                int bIdx = Math.min(BAR_COUNT - 1, (int) (t * (BAR_COUNT - 1)));
                float bandVal = smoothBars[bIdx];
                float waveAmp = (bandVal * 0.74f + smoothEnergy * 0.26f) * maxAmp * env * ampMult;
                float y = midY + (float) Math.sin(t * Math.PI * freq + wavePhase + rowPhase) * waveAmp;
                float x = x0 + t * span;

                int alpha = playing
                        ? Math.min(255, Math.round((26 + bandVal * 180 + env * 26) * (r == 0 ? 1f : 0.80f)))
                        : Math.round(62 * env + 18);
                dotPaint.setColor((alpha << 24) | (baseColor & 0x00FFFFFF));
                float rad = baseR * (0.65f + 0.50f * env + 0.35f * bandVal);
                canvas.drawCircle(x, y, rad, dotPaint);
            }
        }
    }

    private void drawLaserFilament(Canvas canvas, float x0, float span, float midY, float maxAmp,
                                   float freqMult, float phaseOffset, int bloomColor, int midColor, int coreColor, float strength) {
        int segs = 36;
        filamentPath.reset();
        float prevX = x0;
        float prevY = midY;
        filamentPath.moveTo(x0, midY);

        for (int i = 1; i <= segs; i++) {
            float t = i / (float) segs;
            float env = (float) Math.sin(t * Math.PI);
            int bIdx = Math.min(BAR_COUNT - 1, (int) (t * (BAR_COUNT - 1)));
            float realAmp = (smoothEnergy * 0.55f + smoothBars[bIdx] * 0.45f) * maxAmp * env;
            float y = midY + (float) Math.sin(t * Math.PI * 2.4f * freqMult - wavePhase * 1.15f + phaseOffset) * realAmp;
            float x = x0 + t * span;
            float midX = (prevX + x) * 0.5f;
            filamentPath.cubicTo(midX, prevY, midX, y, x, y);
            prevX = x;
            prevY = y;
        }

        float intensity = playing ? (0.10f + 0.90f * smoothEnergy) * strength : 0.07f * strength;
        laserBloomPaint.setStrokeWidth((5.0f + 3.2f * smoothBass) * density * strength);
        laserBloomPaint.setColor((Math.min(255, Math.round(Color.alpha(bloomColor) * intensity)) << 24) | (bloomColor & 0x00FFFFFF));
        canvas.drawPath(filamentPath, laserBloomPaint);

        laserMidPaint.setStrokeWidth(2.4f * density * strength);
        laserMidPaint.setColor((Math.min(255, Math.round(235 * intensity)) << 24) | (midColor & 0x00FFFFFF));
        canvas.drawPath(filamentPath, laserMidPaint);

        laserCorePaint.setStrokeWidth(1.05f * density * strength);
        laserCorePaint.setColor((Math.min(255, Math.round(255 * Math.min(1f, intensity + 0.2f))) << 24) | (coreColor & 0x00FFFFFF));
        canvas.drawPath(filamentPath, laserCorePaint);
    }

    private void drawHeadphoneCup(Canvas canvas, int w, int h, boolean isLeft, float level) {
        float cy = h * 0.48f;
        float padH = h * 0.72f;
        float padW = w * 0.145f;
        float shellW = w * 0.16f;
        float padCx = isLeft ? w * 0.175f : w * 0.825f;
        float shellCx = isLeft ? w * 0.082f : w * 0.918f;

        // Outer curved brushed shell
        oval.set(shellCx - shellW * 0.5f, cy - padH * 0.52f, shellCx + shellW * 0.5f, cy + padH * 0.52f);
        cupShellPaint.setShader(isLeft ? leftShellShader : rightShellShader);
        canvas.drawOval(oval, cupShellPaint);

        // Plump leather ear-pad ring
        oval.set(padCx - padW * 0.5f, cy - padH * 0.50f, padCx + padW * 0.5f, cy + padH * 0.50f);
        cupPadPaint.setShader(isLeft ? leftPadShader : rightPadShader);
        canvas.drawOval(oval, cupPadPaint);

        // Recessed dark inner acoustic grille facing the chamber
        float innerOff = isLeft ? padW * 0.16f : -padW * 0.16f;
        oval.set(padCx + innerOff - padW * 0.34f, cy - padH * 0.37f,
                 padCx + innerOff + padW * 0.34f, cy + padH * 0.37f);
        canvas.drawOval(oval, cupInnerPaint);

        // Live L/R neon blue-white rim light matching the emitting acoustic beam
        cupRimGlowPaint.setStrokeWidth((3.2f + 2.6f * level) * density);
        cupRimGlowPaint.setColor((Math.min(255, Math.round(70 + 185 * level)) << 24) | 0x0038BDF8);
        canvas.drawArc(oval, isLeft ? -68f : 112f, 136f, false, cupRimGlowPaint);

        cupRimGlowPaint.setStrokeWidth(1.3f * density);
        cupRimGlowPaint.setColor((Math.min(255, Math.round(120 + 135 * level)) << 24) | 0x00E0F2FE);
        canvas.drawArc(oval, isLeft ? -64f : 116f, 128f, false, cupRimGlowPaint);

        // Specular outer shell highlight arc
        oval.set(padCx - padW * 0.44f, cy - padH * 0.45f, padCx + padW * 0.44f, cy + padH * 0.45f);
        canvas.drawArc(oval, isLeft ? 195f : -55f, 52f, false, cupSpecPaint);
    }

    private void drawFloatingOrbs(Canvas canvas, int w, int h) {
        for (int i = 0; i < ORB_COUNT; i++) {
            float bv = smoothBars[ORB_BAND[i]];
            float depth = ORB_D[i];
            float driftY = playing ? (float) Math.sin(wavePhase * (0.45f + i * 0.08f) + i) * 3.5f * density * smoothEnergy : 0f;
            float cx = ORB_X[i] * w;
            float cy = ORB_Y[i] * h + driftY - bv * 4.5f * density;
            float r = ORB_R[i] * density * (1f + bv * 0.14f + smoothBass * 0.08f * depth);

            canvas.save();
            canvas.translate(cx, cy);
            canvas.scale(r, r);
            orbPaint.setShader(orbShaders[i]);
            canvas.drawCircle(0f, 0f, 1f, orbPaint);
            canvas.restore();

            int rimCol = (i % 2 == 0) ? 0x66E879F9 : 0x667DD3FC;
            orbRimPaint.setColor(rimCol);
            canvas.drawCircle(cx, cy, r, orbRimPaint);

            // Crisp specular lens glint dot
            canvas.drawCircle(cx - r * 0.34f, cy - r * 0.34f, Math.max(1f, r * 0.16f), orbSpecPaint);
        }
    }
}
