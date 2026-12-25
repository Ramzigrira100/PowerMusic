package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Centerpiece 3D radial spectrum ring + depth-layered live audio particle sphere
 * for Datamind Granular. Every radial bar and particle displacement is driven
 * strictly by real FFT bars[], energy, and bassEnergy.
 */
public class DatamindParticleRingView extends View {

    private static final int BAR_COUNT = 72;
    private static final int PARTICLE_COUNT = 128;

    private final float density;
    private final float[] barLevels = new float[BAR_COUNT];
    private final float[] smoothBars = new float[BAR_COUNT];
    private final int[] barColors = new int[BAR_COUNT];

    private final float[] pAngle = new float[PARTICLE_COUNT];
    private final float[] pBaseRadius = new float[PARTICLE_COUNT];
    private final float[] pSize = new float[PARTICLE_COUNT];
    private final float[] pDepth = new float[PARTICLE_COUNT];
    private final int[] pColor = new int[PARTICLE_COUNT];
    private final int[] pBand = new int[PARTICLE_COUNT];

    private float liveEnergy = 0f;
    private float liveBass = 0f;
    private boolean playing = false;
    private String centerCaption = "";

    private final Paint discPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint domeGlossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowBarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private Shader discShader;
    private Shader glossShader;
    private int cachedW = -1;
    private int cachedH = -1;

    public DatamindParticleRingView(Context context) {
        this(context, null);
    }

    public DatamindParticleRingView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public DatamindParticleRingView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;

        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(Math.max(1f, 1.4f * density));
        ringPaint.setColor(0x44FFFFFF);
        shadowBarPaint.setStrokeCap(Paint.Cap.ROUND);
        barPaint.setStrokeCap(Paint.Cap.ROUND);
        specArcPaint.setStyle(Paint.Style.STROKE);
        specArcPaint.setStrokeCap(Paint.Cap.ROUND);
        specArcPaint.setStrokeWidth(Math.max(1.2f, 1.6f * density));
        specArcPaint.setColor(0x52FFFFFF);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(8.5f * density);
        textPaint.setColor(0xAA7BE8D2);

        int[] palette = {
                0xFFD946EF, 0xFFEC4899, 0xFFF59E0B, 0xFFEAB308,
                0xFFBEF264, 0xFF6EE7B7, 0xFF38BDF8, 0xFF818CF8
        };
        for (int i = 0; i < BAR_COUNT; i++) {
            float pos = (i / (float) BAR_COUNT) * palette.length;
            int idx0 = ((int) pos) % palette.length;
            int idx1 = (idx0 + 1) % palette.length;
            float frac = pos - (int) pos;
            barColors[i] = lerpColor(palette[idx0], palette[idx1], frac);
        }

        int[] pPalette = {0xFFE879F9, 0xFFC026D3, 0xFFFACC15, 0xFFFB923C, 0xFF7BE8D2, 0xFF9333EA};
        long seed = 918273645L;
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            seed = (seed * 6364136223846793005L + 1442695040888963407L);
            float r1 = ((seed >>> 16) & 0xFFFF) / 65535f;
            seed = (seed * 6364136223846793005L + 1442695040888963407L);
            float r2 = ((seed >>> 16) & 0xFFFF) / 65535f;
            seed = (seed * 6364136223846793005L + 1442695040888963407L);
            float r3 = ((seed >>> 16) & 0xFFFF) / 65535f;
            pAngle[i] = (float) (r1 * Math.PI * 2.0);
            pBaseRadius[i] = (float) Math.sqrt(r2) * 0.88f;
            pDepth[i] = 0.45f + (1f - pBaseRadius[i]) * 0.55f; // pseudo-Z sphere depth
            pSize[i] = (1.5f + r3 * 2.4f) * density;
            pColor[i] = pPalette[i % pPalette.length];
            pBand[i] = i % BAR_COUNT;
        }
    }

    public void setPlaying(boolean playing) {
        this.playing = playing;
        if (!playing) {
            liveEnergy = 0f;
            liveBass = 0f;
        }
        invalidate();
    }

    public void setCaption(@Nullable String caption) {
        this.centerCaption = caption != null ? caption : "";
        invalidate();
    }

    public void updateSpectrum(@Nullable float[] bars, float energy, float bassEnergy) {
        if (!playing || bars == null || bars.length == 0) {
            liveEnergy *= 0.82f;
            liveBass *= 0.82f;
            for (int i = 0; i < BAR_COUNT; i++) smoothBars[i] *= 0.80f;
            invalidate();
            return;
        }
        liveEnergy = Math.max(0f, Math.min(1f, energy));
        liveBass = Math.max(0f, Math.min(1f, bassEnergy));
        for (int i = 0; i < BAR_COUNT; i++) {
            int srcIdx = Math.min(bars.length - 1, (i * bars.length) / BAR_COUNT);
            float val = Math.max(0f, Math.min(1f, bars[srcIdx]));
            barLevels[i] = val;
            smoothBars[i] += (val - smoothBars[i]) * (val > smoothBars[i] ? 0.55f : 0.22f);
        }
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float outerR = Math.min(w, h) * 0.48f;
        float discR = outerR * 0.72f;
        float maxBarLen = outerR - discR - 2.5f * density;

        if (cachedW != (int) w || cachedH != (int) h || discShader == null) {
            cachedW = (int) w;
            cachedH = (int) h;
            discShader = new RadialGradient(
                    cx - discR * 0.28f, cy - discR * 0.30f, discR * 1.25f,
                    new int[]{0xFF261733, 0xFF0E0916, 0xFF040306},
                    new float[]{0f, 0.58f, 1f},
                    Shader.TileMode.CLAMP);
            glossShader = new RadialGradient(
                    cx - discR * 0.30f, cy - discR * 0.36f, discR * 0.75f,
                    new int[]{0x34FFFFFF, 0x0CFFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.48f, 1f},
                    Shader.TileMode.CLAMP);
        }

        // 1. 3D Obsidian spherical core
        discPaint.setShader(discShader);
        canvas.drawCircle(cx, cy, discR, discPaint);

        // Subtle outer calibration ring
        ringPaint.setColor(0x2AE2E8F0);
        canvas.drawCircle(cx, cy, outerR - 1f * density, ringPaint);

        // 2. Radial 3D depth-extruded spectrum bars driven strictly by real FFT
        float strokeW = Math.max(1.5f, (float) (2.0 * Math.PI * discR / BAR_COUNT) * 0.52f);
        barPaint.setStrokeWidth(strokeW);
        shadowBarPaint.setStrokeWidth(strokeW + 1.1f * density);
        float sOffX = 1.2f * density;
        float sOffY = 1.6f * density;
        for (int i = 0; i < BAR_COUNT; i++) {
            double rad = Math.toRadians((i * 360f / BAR_COUNT) - 90f);
            float cos = (float) Math.cos(rad);
            float sin = (float) Math.sin(rad);
            float level = smoothBars[i];
            float len = Math.max(2.2f * density, level * maxBarLen);
            float x0 = cx + cos * (discR + 2f * density);
            float y0 = cy + sin * (discR + 2f * density);
            float x1 = cx + cos * (discR + 2f * density + len);
            float y1 = cy + sin * (discR + 2f * density + len);

            if (level > 0.04f) {
                shadowBarPaint.setColor(0x44000000);
                canvas.drawLine(x0 + sOffX, y0 + sOffY, x1 + sOffX, y1 + sOffY, shadowBarPaint);
            }
            int alpha = playing ? Math.min(255, Math.round(92 + level * 163)) : 80;
            barPaint.setColor((alpha << 24) | (barColors[i] & 0x00FFFFFF));
            canvas.drawLine(x0, y0, x1, y1, barPaint);

            // Bright crisp 3D tip node on active peaks
            if (level > 0.16f) {
                tipPaint.setColor((Math.min(255, alpha + 30) << 24) | 0x00FFFFFF);
                canvas.drawCircle(x1, y1, Math.max(1.0f, strokeW * 0.42f), tipPaint);
            }
        }

        // 3. Depth-layered orbital particle sphere inside the 3D obsidian dome
        float pulseScale = 0.80f + liveBass * 0.16f + liveEnergy * 0.08f;
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            float bVal = smoothBars[pBand[i]];
            float depth = pDepth[i];
            float r = Math.min(discR - 5f * density, pBaseRadius[i] * discR * pulseScale * (0.90f + bVal * 0.25f));
            float ang = pAngle[i] + (playing ? (bVal * 0.18f) : 0f);
            float px = cx + (float) Math.cos(ang) * r;
            float py = cy + (float) Math.sin(ang) * r;
            float radP = pSize[i] * depth * (0.85f + bVal * 0.58f);
            int alpha = playing ? Math.min(255, Math.round((75 + bVal * 180) * depth)) : Math.round(68 * depth);
            if (bVal > 0.25f && depth > 0.7f) {
                dotGlowPaint.setColor(((alpha / 3) << 24) | (pColor[i] & 0x00FFFFFF));
                canvas.drawCircle(px, py, radP * 2.1f, dotGlowPaint);
            }
            dotPaint.setColor((alpha << 24) | (pColor[i] & 0x00FFFFFF));
            canvas.drawCircle(px, py, radP, dotPaint);
        }

        // 4. Spherical 3D glass dome highlight sheen
        domeGlossPaint.setShader(glossShader);
        canvas.drawCircle(cx, cy, discR - 2f * density, domeGlossPaint);

        // Rim bevel & top-left specular crescent
        ringPaint.setColor(0x66C86DD7);
        canvas.drawCircle(cx, cy, discR, ringPaint);
        oval.set(cx - discR + 2f * density, cy - discR + 2f * density,
                cx + discR - 2f * density, cy + discR - 2f * density);
        canvas.drawArc(oval, 200f, 68f, false, specArcPaint);

        if (!centerCaption.isEmpty()) {
            canvas.drawText(centerCaption, cx, h - 4f * density, textPaint);
        }
    }

    private static int lerpColor(int a, int b, float t) {
        int r = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.rgb(r, g, bl);
    }
}
