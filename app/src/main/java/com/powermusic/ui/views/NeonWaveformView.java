package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.powermusic.ui.theme.UiStyleMode;

public class NeonWaveformView extends View {
    public enum VisualMode {
        SPECTRUM_WAVE("Spectrum + Waves"),
        MIRROR_PULSE("Mirror Pulse"),
        NEON_RIBBONS("Neon Ribbons"),
        HEARTBEAT("Cyberpunk Heartbeat"),
        OCEAN_WAVE("Chill Ocean Wave"),
        FIRE_FLAME("Fire Flame");

        public final String displayName;
        VisualMode(String displayName) {
            this.displayName = displayName;
        }
    }

    private static final int BAR_COUNT = 42;

    private final float[] targetBars = new float[BAR_COUNT];
    private final float[] displayBars = new float[BAR_COUNT];

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint barGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint reflectionPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);

    private final Paint waveGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint waveCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint waveSecondaryPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint waveFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);

    private final Path wavePath1 = new Path();
    private final Path wavePath2 = new Path();
    private final Path waveFillPath = new Path();
    private final RectF barRect = new RectF();
    private final android.graphics.Rect viewportRect = new android.graphics.Rect();

    private VisualMode visualMode = VisualMode.SPECTRUM_WAVE;
    private UiStyleMode themeSkin = UiStyleMode.NEON_COSMIC;
    private boolean isPlaying = false;
    private boolean hasRealSpectrum = false;
    private long lastSpectrumTimestamp = 0L;
    private long lastAnimFrameMs = 0L;
    private float phase = 0f;
    private float liveEnergy = 0f;
    private float liveBass = 0f;
    private int widthPx = 0;
    private int heightPx = 0;

    private int colorPrimary = 0xFFF43F9E;
    private int colorSecondary = 0xFF22D3EE;
    private int colorTertiary = 0xFFA855F7;
    private float glowIntensityScale = 1.0f;
    private long frameIntervalMs = 16L;
    private final Runnable frameRunnable = this::invalidate;

    private final Paint crtBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint crtBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint skinCellPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final RectF crtRect = new RectF();
    private final RectF cellRect = new RectF();

    private static final int PARTICLE_COUNT = 14;
    private int maxParticleCount = PARTICLE_COUNT;
    private final float[] partX = new float[PARTICLE_COUNT];
    private final float[] partY = new float[PARTICLE_COUNT];
    private final float[] partSpeed = new float[PARTICLE_COUNT];
    private final float[] partRadius = new float[PARTICLE_COUNT];
    private final float[] partPhase = new float[PARTICLE_COUNT];
    private final Paint particlePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);

    public NeonWaveformView(Context context) {
        super(context);
        init();
    }

    public NeonWaveformView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public NeonWaveformView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        barPaint.setStyle(Paint.Style.FILL);
        barGlowPaint.setStyle(Paint.Style.FILL);
        reflectionPaint.setStyle(Paint.Style.FILL);

        waveGlowPaint.setStyle(Paint.Style.STROKE);
        waveGlowPaint.setStrokeWidth(10f);
        waveGlowPaint.setStrokeCap(Paint.Cap.ROUND);

        waveCorePaint.setStyle(Paint.Style.STROKE);
        waveCorePaint.setStrokeWidth(2.8f);
        waveCorePaint.setStrokeCap(Paint.Cap.ROUND);

        waveSecondaryPaint.setStyle(Paint.Style.STROKE);
        waveSecondaryPaint.setStrokeWidth(2.2f);
        waveSecondaryPaint.setStrokeCap(Paint.Cap.ROUND);

        waveFillPaint.setStyle(Paint.Style.FILL);

        for (int i = 0; i < BAR_COUNT; i++) {
            targetBars[i] = 0f;
            displayBars[i] = 0f;
        }

        particlePaint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            partX[i] = ((i * 73 + 17) % 100) / 100f;
            partY[i] = ((i * 37 + 11) % 100) / 100f;
            partSpeed[i] = 0.12f + ((i * 19) % 10) * 0.018f;
            partRadius[i] = 2.0f + (i % 4) * 1.1f;
            partPhase[i] = i * 0.65f;
        }
        crtBgPaint.setStyle(Paint.Style.FILL);
        crtBorderPaint.setStyle(Paint.Style.STROKE);
        skinCellPaint.setStyle(Paint.Style.FILL);
    }

    public void setThemeSkin(@Nullable UiStyleMode mode) {
        UiStyleMode safe = mode != null ? mode : UiStyleMode.NEON_COSMIC;
        if (this.themeSkin == safe) return;
        this.themeSkin = safe;
        if (widthPx > 0 && heightPx > 0) {
            rebuildShaders(widthPx, heightPx);
            if (isShown()) {
                invalidate();
            }
        }
    }

    public void setPaletteColors(int primaryNeon, int secondaryNeon, int tertiaryGlow) {
        if (this.colorPrimary == primaryNeon
                && this.colorSecondary == secondaryNeon
                && this.colorTertiary == tertiaryGlow) {
            return;
        }
        this.colorPrimary = primaryNeon;
        this.colorSecondary = secondaryNeon;
        this.colorTertiary = tertiaryGlow;
        if (widthPx > 0 && heightPx > 0) {
            rebuildShaders(widthPx, heightPx);
            if (isShown()) {
                invalidate();
            }
        }
    }

    public VisualMode cycleVisualMode() {
        VisualMode[] modes = VisualMode.values();
        visualMode = modes[(visualMode.ordinal() + 1) % modes.length];
        invalidate();
        return visualMode;
    }

    public void setVisualMode(VisualMode mode) {
        if (mode != null && this.visualMode != mode) {
            this.visualMode = mode;
            invalidate();
        }
    }

    public VisualMode getVisualMode() {
        return visualMode;
    }

    public void setGlowIntensityScale(float scale) {
        float clamped = Math.max(0.25f, Math.min(1.50f, scale));
        if (Math.abs(this.glowIntensityScale - clamped) < 0.01f) return;
        this.glowIntensityScale = clamped;
        if (widthPx > 0 && heightPx > 0) {
            rebuildShaders(widthPx, heightPx);
            if (isShown()) {
                invalidate();
            }
        }
    }

    private int scaleAlpha(int baseAlpha) {
        return Math.max(8, Math.min(255, Math.round(baseAlpha * glowIntensityScale)));
    }

    public void setTargetFps(int fps) {
        int clamped = Math.max(18, Math.min(60, fps));
        this.frameIntervalMs = Math.max(16L, Math.round(1000.0 / clamped));
    }

    public void setMaxParticleCount(int count) {
        this.maxParticleCount = Math.max(0, Math.min(PARTICLE_COUNT, count));
    }

    private boolean isVisibleInViewport() {
        return isShown() && (!isAttachedToWindow()
                || (getWindowVisibility() == VISIBLE && getLocalVisibleRect(viewportRect)));
    }

    private boolean externallyDriven60fps = false;

    public void setExternallyDriven60fps(boolean external) {
        this.externallyDriven60fps = external;
        if (external) {
            removeCallbacks(frameRunnable);
        }
    }

    public void stepUnifiedRenderFrame() {
        if (isVisibleInViewport()) {
            invalidate();
        }
    }

    private void scheduleNextFrame(long frameStartMs) {
        if (externallyDriven60fps && isPlaying) return;
        removeCallbacks(frameRunnable);
        long elapsed = SystemClock.uptimeMillis() - frameStartMs;
        long delay = Math.max(1L, frameIntervalMs - elapsed);
        postDelayed(frameRunnable, delay);
    }

    public void setPlaying(boolean playing) {
        if (this.isPlaying == playing) return;
        this.isPlaying = playing;
        lastAnimFrameMs = 0L;
        if (playing && !externallyDriven60fps && isVisibleInViewport()) {
            removeCallbacks(frameRunnable);
            postOnAnimation(frameRunnable);
        } else if (!playing) {
            removeCallbacks(frameRunnable);
        }
    }

    public void updateSpectrum(float[] bars, float energy) {
        float estBass = 0f;
        if (bars != null && bars.length >= 6) {
            for (int i = 0; i < 6; i++) estBass += bars[i];
            estBass /= 6f;
        } else {
            estBass = energy;
        }
        updateStereoWaveform(bars, energy, estBass);
    }

    public void updateStereoWaveform(float[] bars, float energy, float bassEnergy) {
        if (bars == null) return;
        // Unified honest mapping: bar height fraction == tap band norm exactly.
        // No bass-kick weighting, no energy amplification, no display floor;
        // ballistics already happened once in AudioSpectrumTapProcessor.
        this.liveBass = Float.isFinite(bassEnergy)
                ? Math.max(0f, Math.min(1f, bassEnergy)) : 0f;
        int len = Math.min(BAR_COUNT, bars.length);
        for (int i = 0; i < len; i++) {
            float v = bars[i];
            targetBars[i] = Float.isFinite(v) ? Math.max(0f, Math.min(1f, v)) : 0f;
        }
        for (int i = len; i < BAR_COUNT; i++) {
            targetBars[i] = 0f;
        }
        this.liveEnergy = Float.isFinite(energy)
                ? Math.max(0f, Math.min(1f, energy)) : 0f;
        this.hasRealSpectrum = true;
        this.lastSpectrumTimestamp = SystemClock.uptimeMillis();
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && isPlaying && !externallyDriven60fps && isVisibleInViewport()) {
            lastAnimFrameMs = 0L;
            removeCallbacks(frameRunnable);
            postOnAnimation(frameRunnable);
        } else if (visibility != VISIBLE) {
            removeCallbacks(frameRunnable);
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE && isPlaying && !externallyDriven60fps && isVisibleInViewport()) {
            lastAnimFrameMs = 0L;
            removeCallbacks(frameRunnable);
            postOnAnimation(frameRunnable);
        } else if (visibility != VISIBLE) {
            removeCallbacks(frameRunnable);
            lastAnimFrameMs = 0L;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (isPlaying && !externallyDriven60fps && isShown()) {
            lastAnimFrameMs = 0L;
            removeCallbacks(frameRunnable);
            postOnAnimation(frameRunnable);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(frameRunnable);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        widthPx = w;
        heightPx = h;
        if (w <= 0 || h <= 0) return;
        rebuildShaders(w, h);
    }

    private void rebuildShaders(int w, int h) {
        if (themeSkin == UiStyleMode.INDUSTRIAL_STEEL) {
            crtBgPaint.setColor(0xFF070503);
            crtBorderPaint.setColor(0xFF70583A);
            crtBorderPaint.setStrokeWidth(Math.max(2f, w * 0.004f));
            barPaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{0xFFD97706, 0xFFF59E0B, 0xFFFDE68A, 0xFFF59E0B, 0xFFD97706},
                    new float[]{0f, 0.25f, 0.50f, 0.75f, 1f},
                    Shader.TileMode.CLAMP
            ));
            barGlowPaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{0x38D97706, 0x55F59E0B, 0x62FBBF24, 0x38D97706},
                    new float[]{0f, 0.35f, 0.65f, 1f},
                    Shader.TileMode.CLAMP
            ));
            reflectionPaint.setShader(new LinearGradient(
                    0f, h * 0.60f, 0f, h,
                    new int[]{0x44F59E0B, 0x00000000},
                    null,
                    Shader.TileMode.CLAMP
            ));
            waveGlowPaint.setShader(null);
            waveGlowPaint.setColor(0x50F59E0B);
            waveCorePaint.setShader(null);
            waveCorePaint.setColor(0xFFFDE68A);
            waveSecondaryPaint.setShader(null);
            waveSecondaryPaint.setColor(0xFFD97706);
            waveFillPaint.setShader(null);
            waveFillPaint.setColor(0x2AF59E0B);
            return;
        }

        if (themeSkin == UiStyleMode.CYBERPUNK_NEON) {
            barPaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{0xFF22C55E, 0xFFA3E635, 0xFFFACC15, 0xFFF97316, 0xFFFF2EF5},
                    new float[]{0f, 0.25f, 0.50f, 0.75f, 1f},
                    Shader.TileMode.CLAMP
            ));
            barGlowPaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{0x3822C55E, 0x48FACC15, 0x48F97316, 0x48FF2EF5},
                    new float[]{0f, 0.40f, 0.70f, 1f},
                    Shader.TileMode.CLAMP
            ));
            reflectionPaint.setShader(new LinearGradient(
                    0f, h * 0.65f, 0f, h,
                    new int[]{0x4000F0FF, 0x00000000},
                    null,
                    Shader.TileMode.CLAMP
            ));
            waveGlowPaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{0x5000F0FF, 0x558B5CF6, 0x55FF2EF5},
                    null,
                    Shader.TileMode.CLAMP
            ));
            waveCorePaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{0xFF00F0FF, 0xFF67E8F9, 0xFFFFFFFF, 0xFF00F0FF},
                    new float[]{0f, 0.35f, 0.65f, 1f},
                    Shader.TileMode.CLAMP
            ));
            waveSecondaryPaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{0xFF22C55E, 0xFFFACC15, 0xFFF97316, 0xFFFF2EF5},
                    new float[]{0f, 0.32f, 0.68f, 1f},
                    Shader.TileMode.CLAMP
            ));
            waveFillPaint.setShader(null);
            waveFillPaint.setColor(0x00000000);
            return;
        }

        if (themeSkin == UiStyleMode.RED_HELL) {
            barPaint.setShader(new LinearGradient(
                    0f, h * 0.1f, 0f, h * 0.9f,
                    new int[]{0xFFFDE047, 0xFFF97316, 0xFFEF4444, 0xFF991B1B},
                    new float[]{0f, 0.35f, 0.72f, 1f},
                    Shader.TileMode.CLAMP
            ));
            barGlowPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    new int[]{0x55F97316, 0x48EF4444, 0x207F1D1D},
                    null,
                    Shader.TileMode.CLAMP
            ));
            reflectionPaint.setShader(new LinearGradient(
                    0f, h * 0.65f, 0f, h,
                    new int[]{0x44EF4444, 0x00000000},
                    null,
                    Shader.TileMode.CLAMP
            ));
            waveGlowPaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{0x55EF4444, 0x62F97316, 0x55EF4444},
                    null,
                    Shader.TileMode.CLAMP
            ));
            waveCorePaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{0xFFF97316, 0xFFFDE047, 0xFFEF4444},
                    null,
                    Shader.TileMode.CLAMP
            ));
            waveSecondaryPaint.setShader(null);
            waveSecondaryPaint.setColor(0xCCF97316);
            waveFillPaint.setShader(new LinearGradient(
                    0f, h * 0.3f, 0f, h * 0.9f,
                    new int[]{0x4CEF4444, 0x20DC2626, 0x00000000},
                    null,
                    Shader.TileMode.CLAMP
            ));
            return;
        }

        if (themeSkin == UiStyleMode.STUDIO_MASTER) {
            barPaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{0xFF22C55E, 0xFFD4AF37, 0xFFF59E0B, 0xFFFB7185},
                    new float[]{0f, 0.38f, 0.72f, 1f},
                    Shader.TileMode.CLAMP
            ));
            barGlowPaint.setShader(null);
            barGlowPaint.setColor(0x2AD4AF37);
            reflectionPaint.setShader(new LinearGradient(
                    0f, h * 0.65f, 0f, h,
                    new int[]{0x28D4AF37, 0x00000000},
                    null,
                    Shader.TileMode.CLAMP
            ));
            waveGlowPaint.setShader(null);
            waveGlowPaint.setColor(0x3CD4AF37);
            waveCorePaint.setShader(null);
            waveCorePaint.setColor(0xFFF8FAFC);
            waveSecondaryPaint.setShader(null);
            waveSecondaryPaint.setColor(0xAAD4AF37);
            waveFillPaint.setShader(null);
            waveFillPaint.setColor(0x1CD4AF37);
            return;
        }

        if (themeSkin == UiStyleMode.LUXURY_GOLD) {
            barPaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{0xFF926F18, 0xFFD4AF37, 0xFFFEF08A, 0xFFD4AF37, 0xFF926F18},
                    new float[]{0f, 0.25f, 0.50f, 0.75f, 1f},
                    Shader.TileMode.CLAMP
            ));
            barGlowPaint.setShader(null);
            barGlowPaint.setColor(0x36D4AF37);
            reflectionPaint.setShader(new LinearGradient(
                    0f, h * 0.65f, 0f, h,
                    new int[]{0x33D4AF37, 0x00000000},
                    null,
                    Shader.TileMode.CLAMP
            ));
            waveGlowPaint.setShader(null);
            waveGlowPaint.setColor(0x40F5D061);
            waveCorePaint.setShader(null);
            waveCorePaint.setColor(0xFFFEF08A);
            waveSecondaryPaint.setShader(null);
            waveSecondaryPaint.setColor(0xAAD4AF37);
            waveFillPaint.setShader(null);
            waveFillPaint.setColor(0x22D4AF37);
            return;
        }

        if (themeSkin == UiStyleMode.DARK_MINIMAL) {
            barPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    new int[]{0xFFFFFFFF, 0xFFCBD5E1, 0xFF64748B},
                    null,
                    Shader.TileMode.CLAMP
            ));
            barGlowPaint.setShader(null);
            barGlowPaint.setColor(0x14FFFFFF);
            reflectionPaint.setShader(null);
            reflectionPaint.setColor(0x1894A3B8);
            waveGlowPaint.setShader(null);
            waveGlowPaint.setColor(0x28FFFFFF);
            waveCorePaint.setShader(null);
            waveCorePaint.setColor(0xFFFFFFFF);
            waveSecondaryPaint.setShader(null);
            waveSecondaryPaint.setColor(0x8894A3B8);
            waveFillPaint.setShader(null);
            waveFillPaint.setColor(0x00000000);
            return;
        }

        if (themeSkin != null && themeSkin.is3dGlassStyle()) {
            barPaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    themeSkin == UiStyleMode.POWER_3D
                            ? new int[]{0xFF35E0FF, 0xFF9B6BFF, 0xFFFF4FD8, 0xFFFFB02E, 0xFF4CFF8A}
                            : new int[]{0xFF22D3EE, 0xFF38BDF8, 0xFFFACC15, 0xFFEC4899, 0xFFA855F7},
                    new float[]{0f, 0.28f, 0.50f, 0.76f, 1f},
                    Shader.TileMode.CLAMP
            ));
            barGlowPaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{
                            com.powermusic.ui.theme.NeonPalette.withAlpha(0xFF22D3EE, scaleAlpha(0x40)),
                            com.powermusic.ui.theme.NeonPalette.withAlpha(0xFFFACC15, scaleAlpha(0x38)),
                            com.powermusic.ui.theme.NeonPalette.withAlpha(0xFFEC4899, scaleAlpha(0x46)),
                            com.powermusic.ui.theme.NeonPalette.withAlpha(0xFFA855F7, scaleAlpha(0x40))
                    },
                    new float[]{0f, 0.42f, 0.72f, 1f},
                    Shader.TileMode.CLAMP
            ));
            reflectionPaint.setShader(null);
            reflectionPaint.setColor(0x4438BDF8);
            waveGlowPaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{
                            com.powermusic.ui.theme.NeonPalette.withAlpha(0xFF22D3EE, scaleAlpha(0x4C)),
                            com.powermusic.ui.theme.NeonPalette.withAlpha(0xFFA855F7, scaleAlpha(0x4C)),
                            com.powermusic.ui.theme.NeonPalette.withAlpha(0xFFEC4899, scaleAlpha(0x48))
                    },
                    null,
                    Shader.TileMode.CLAMP
            ));
            waveCorePaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{0xFF67E8F9, 0xFFF8FAFC, 0xFFF472B6},
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP
            ));
            waveSecondaryPaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[]{0xAA22D3EE, 0xCCFACC15, 0xCCEC4899},
                    null,
                    Shader.TileMode.CLAMP
            ));
            waveFillPaint.setShader(new LinearGradient(
                    0f, h * 0.35f, 0f, h * 0.88f,
                    new int[]{0x4022D3EE, 0x22EC4899, 0x00120829},
                    null,
                    Shader.TileMode.CLAMP
            ));
            return;
        }

        int pBright = com.powermusic.ui.theme.NeonPalette.lerpColor(colorPrimary, 0xFFFFFFFF, 0.35f);
        int sBright = com.powermusic.ui.theme.NeonPalette.lerpColor(colorSecondary, 0xFFFFFFFF, 0.35f);
        int pGlow = com.powermusic.ui.theme.NeonPalette.withAlpha(colorPrimary, scaleAlpha(0x42));
        int sGlow = com.powermusic.ui.theme.NeonPalette.withAlpha(colorSecondary, scaleAlpha(0x38));
        int tGlow = com.powermusic.ui.theme.NeonPalette.withAlpha(colorTertiary, scaleAlpha(0x3D));

        Shader spectrumShader = new LinearGradient(
                0f, 0f, w, 0f,
                new int[]{colorTertiary, colorPrimary, pBright, colorTertiary, colorSecondary},
                new float[]{0f, 0.30f, 0.55f, 0.78f, 1f},
                Shader.TileMode.CLAMP
        );
        barPaint.setShader(spectrumShader);

        barGlowPaint.setShader(new LinearGradient(
                0f, 0f, w, 0f,
                new int[]{tGlow, pGlow, pGlow, sGlow},
                new float[]{0f, 0.35f, 0.70f, 1f},
                Shader.TileMode.CLAMP
        ));

        reflectionPaint.setShader(new LinearGradient(
                0f, h * 0.65f, 0f, h,
                new int[]{com.powermusic.ui.theme.NeonPalette.withAlpha(colorPrimary, scaleAlpha(0x40)),
                        com.powermusic.ui.theme.NeonPalette.withAlpha(colorSecondary, 0x00)},
                null,
                Shader.TileMode.CLAMP
        ));

        waveGlowPaint.setShader(new LinearGradient(
                0f, 0f, w, 0f,
                new int[]{
                        com.powermusic.ui.theme.NeonPalette.withAlpha(colorPrimary, scaleAlpha(0x48)),
                        com.powermusic.ui.theme.NeonPalette.withAlpha(pBright, scaleAlpha(0x55)),
                        com.powermusic.ui.theme.NeonPalette.withAlpha(sBright, scaleAlpha(0x4C)),
                        com.powermusic.ui.theme.NeonPalette.withAlpha(colorSecondary, scaleAlpha(0x44))
                },
                new float[]{0f, 0.4f, 0.75f, 1f},
                Shader.TileMode.CLAMP
        ));
        waveCorePaint.setShader(new LinearGradient(
                0f, 0f, w, 0f,
                new int[]{pBright, 0xFFFFFFFF, sBright},
                new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP
        ));
        waveSecondaryPaint.setShader(new LinearGradient(
                0f, 0f, w, 0f,
                new int[]{com.powermusic.ui.theme.NeonPalette.withAlpha(colorTertiary, 0xAA),
                        com.powermusic.ui.theme.NeonPalette.withAlpha(colorPrimary, 0xCC),
                        com.powermusic.ui.theme.NeonPalette.withAlpha(colorSecondary, 0xAA)},
                null,
                Shader.TileMode.CLAMP
        ));
        waveFillPaint.setShader(new LinearGradient(
                0f, h * 0.35f, 0f, h * 0.88f,
                new int[]{com.powermusic.ui.theme.NeonPalette.withAlpha(colorPrimary, scaleAlpha(0x4D)),
                        com.powermusic.ui.theme.NeonPalette.withAlpha(colorTertiary, scaleAlpha(0x22)),
                        0x00120829},
                null,
                Shader.TileMode.CLAMP
        ));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (widthPx <= 0 || heightPx <= 0) return;

        long now = SystemClock.uptimeMillis();
        if (lastAnimFrameMs == 0L) lastAnimFrameMs = now;
        float dt = Math.min(0.05f, Math.max(0.001f, (now - lastAnimFrameMs) / 1000f));
        lastAnimFrameMs = now;

        // No idle oscillator: without fresh tap data (or when paused) the
        // display decays to true silence (all-zero bars/energy).
        boolean staleSpectrum = !hasRealSpectrum || (now - lastSpectrumTimestamp > 900L);
        if (isPlaying) {
            phase += dt * 4.8f;
            if (staleSpectrum) {
                liveEnergy = 0f;
                liveBass = 0f;
                for (int i = 0; i < BAR_COUNT; i++) targetBars[i] = 0f;
            }
        } else {
            liveEnergy += (0f - liveEnergy) * (1f - (float) Math.exp(-dt * 5.0));
            liveBass = 0f;
            for (int i = 0; i < BAR_COUNT; i++) targetBars[i] = 0f;
        }

        float upRate = 1f - (float) Math.exp(-dt * 70.0);
        float downRate = 1f - (float) Math.exp(-dt * 17.0);
        boolean needsMoreFrames = isPlaying;
        for (int i = 0; i < BAR_COUNT; i++) {
            float diff = targetBars[i] - displayBars[i];
            displayBars[i] += diff * (diff > 0f ? upRate : downRate);
            if (Math.abs(diff) > 0.005f) {
                needsMoreFrames = true;
            }
        }

        // Industrial Steel CRT screen cavity backdrop
        if (themeSkin == UiStyleMode.INDUSTRIAL_STEEL) {
            crtRect.set(4f, 4f, widthPx - 4f, heightPx - 4f);
            float corner = Math.min(18f, heightPx * 0.16f);
            canvas.drawRoundRect(crtRect, corner, corner, crtBgPaint);
            canvas.drawRoundRect(crtRect, corner, corner, crtBorderPaint);
        }

        // Draw animated floating beat-reactive neon bokeh sparks behind waveform
        // (Disabled on OLED DARK_MINIMAL & INDUSTRIAL_STEEL CRT to preserve crisp aesthetics & save GPU)
        if (isPlaying && liveEnergy > 0.02f && maxParticleCount > 0
                && themeSkin != UiStyleMode.DARK_MINIMAL
                && themeSkin != UiStyleMode.INDUSTRIAL_STEEL) {
            float boost = 1.0f + liveEnergy * 1.8f + liveBass * 0.6f;
            for (int i = 0; i < maxParticleCount; i++) {
                if (isPlaying) {
                    partY[i] -= dt * partSpeed[i] * boost;
                    if (partY[i] < -0.05f) {
                        partY[i] = 1.05f;
                        partX[i] = ((i * 53 + (int) (phase * 17f)) % 100) / 100f;
                    }
                }
                float px = partX[i] * widthPx + (float) Math.sin(phase * 0.9f + partPhase[i]) * 8f;
                float py = partY[i] * heightPx;
                int baseColor;
                if (themeSkin == UiStyleMode.RED_HELL) {
                    baseColor = (i % 2 == 0) ? 0xFFF97316 : 0xFFEF4444;
                } else if (themeSkin == UiStyleMode.LUXURY_GOLD) {
                    baseColor = (i % 2 == 0) ? 0xFFF5D061 : 0xFFD4AF37;
                } else {
                    baseColor = (i % 3 == 0) ? colorSecondary : ((i % 3 == 1) ? colorPrimary : colorTertiary);
                }
                int alpha = Math.round((0.18f + 0.42f * liveEnergy) * 255f * glowIntensityScale * (0.5f + 0.5f * (float) Math.sin(phase * 1.5f + partPhase[i])));
                particlePaint.setColor(com.powermusic.ui.theme.NeonPalette.withAlpha(baseColor, Math.max(12, Math.min(220, alpha))));
                canvas.drawCircle(px, py, partRadius[i] * (0.85f + liveEnergy * 0.75f + liveBass * 0.25f), particlePaint);
            }
        }

        float padX = widthPx * 0.03f;
        float usableW = widthPx - padX * 2f;
        float slotW = usableW / BAR_COUNT;
        float barW = Math.max(3f, slotW * 0.46f);
        float haloPad = Math.max(2f, barW * 0.45f);
        float radius = barW * 0.5f;
        // Full-scale mapping is fixed: bar fraction == measured norm in every
        // skin/mode (no bass-dependent display amplification).
        float bassAmpScale = 1.0f;

        if (themeSkin == UiStyleMode.INDUSTRIAL_STEEL) {
            drawIndustrialDotMatrix(canvas, padX, usableW, slotW, bassAmpScale);
        } else if (themeSkin == UiStyleMode.RED_HELL) {
            drawRedHellFlames(canvas, padX, usableW, slotW, barW, haloPad, bassAmpScale);
        } else if (themeSkin == UiStyleMode.CYBERPUNK_NEON) {
            drawCyberpunkDualRibbons(canvas, padX, usableW, slotW, barW, bassAmpScale);
        } else if (themeSkin == UiStyleMode.DARK_MINIMAL
                || themeSkin == UiStyleMode.STUDIO_MASTER
                || themeSkin == UiStyleMode.LUXURY_GOLD) {
            drawPrecisionHairlineWave(canvas, padX, usableW, slotW, bassAmpScale);
        } else if (visualMode == VisualMode.MIRROR_PULSE) {
            float centerY = heightPx * 0.5f;
            float maxHalf = heightPx * 0.42f * Math.min(1.15f, bassAmpScale);
            for (int i = 0; i < BAR_COUNT; i++) {
                float cx = padX + i * slotW + slotW * 0.5f;
                float halfH = Math.max(barW, Math.min(heightPx * 0.46f, displayBars[i] * maxHalf));
                barRect.set(cx - barW * 0.5f - haloPad, centerY - halfH - haloPad * 0.5f,
                        cx + barW * 0.5f + haloPad, centerY + halfH + haloPad * 0.5f);
                canvas.drawRoundRect(barRect, radius + haloPad, radius + haloPad, barGlowPaint);

                barRect.set(cx - barW * 0.5f, centerY - halfH, cx + barW * 0.5f, centerY + halfH);
                canvas.drawRoundRect(barRect, radius, radius, barPaint);
            }
            canvas.drawLine(padX, centerY, padX + usableW, centerY, waveCorePaint);
        } else if (visualMode == VisualMode.HEARTBEAT) {
            // Cyberpunk sharp ECG / oscilloscope pulse wave
            float centerY = heightPx * 0.54f;
            float baselineY = heightPx * 0.86f;
            wavePath1.reset();
            wavePath2.reset();
            waveFillPath.reset();

            int steps = 72;
            float ecgMaxAmp = heightPx * 0.38f * liveEnergy * bassAmpScale;
            for (int s = 0; s <= steps; s++) {
                float t = (float) s / steps;
                float x = padX + t * usableW;
                int barIndex = Math.min(BAR_COUNT - 1, Math.round(t * (BAR_COUNT - 1)));
                float barLvl = displayBars[barIndex];

                // Repeating sharp QRS-like spike cycle driven by beat phase
                float beatCycle = ((t * 3.2f - phase * 0.28f) % 1.0f + 1.0f) % 1.0f;
                float spike;
                if (beatCycle > 0.36f && beatCycle < 0.42f) {
                    spike = -0.35f;
                } else if (beatCycle >= 0.42f && beatCycle < 0.48f) {
                    spike = 1.25f;
                } else if (beatCycle >= 0.48f && beatCycle < 0.54f) {
                    spike = -0.68f;
                } else if (beatCycle >= 0.58f && beatCycle < 0.68f) {
                    spike = 0.28f * (float) Math.sin((beatCycle - 0.58f) / 0.10f * Math.PI);
                } else {
                    spike = 0.08f * (float) Math.sin(t * 28f + phase * 2f);
                }
                float sharpBar = ((barIndex % 2 == 0) ? 1f : -0.75f) * barLvl * 0.42f;
                float y1 = Math.max(heightPx * 0.08f, Math.min(heightPx * 0.90f,
                        centerY - (spike * barLvl + sharpBar) * ecgMaxAmp));
                float y2 = centerY + (float) Math.sin(t * 18f - phase * 1.6f) * heightPx * 0.08f * barLvl;

                if (s == 0) {
                    wavePath1.moveTo(x, y1);
                    wavePath2.moveTo(x, y2);
                    waveFillPath.moveTo(x, baselineY);
                    waveFillPath.lineTo(x, y1);
                } else {
                    wavePath1.lineTo(x, y1);
                    wavePath2.lineTo(x, y2);
                    waveFillPath.lineTo(x, y1);
                }
            }
            waveFillPath.lineTo(padX + usableW, baselineY);
            waveFillPath.close();

            canvas.drawLine(padX, centerY, padX + usableW, centerY, reflectionPaint);
            canvas.drawPath(waveFillPath, waveFillPaint);
            canvas.drawPath(wavePath2, waveSecondaryPaint);
            canvas.drawPath(wavePath1, waveGlowPaint);
            canvas.drawPath(wavePath1, waveCorePaint);
        } else if (visualMode == VisualMode.OCEAN_WAVE) {
            // Chill / Ocean calm multi-layered smooth wave
            float baselineY = heightPx * 0.84f;
            float centerY = heightPx * 0.54f;
            wavePath1.reset();
            wavePath2.reset();
            waveFillPath.reset();

            int steps = 64;
            float amp1 = heightPx * 0.23f * liveEnergy * Math.min(1.35f, bassAmpScale);
            float amp2 = heightPx * 0.17f * liveEnergy;
            float slowPhase = phase * 0.46f;

            for (int s = 0; s <= steps; s++) {
                float t = (float) s / steps;
                float x = padX + t * usableW;
                float env = (float) Math.sin(t * Math.PI);
                int barIndex = Math.min(BAR_COUNT - 1, Math.round(t * (BAR_COUNT - 1)));
                float swell = displayBars[barIndex] * heightPx * 0.08f;

                float y1 = centerY - ((float) Math.sin(t * Math.PI * 2.4 + slowPhase) * amp1 + swell) * (0.35f + 0.65f * env);
                float y2 = centerY + ((float) Math.sin(t * Math.PI * 1.8 - slowPhase * 0.85f) * amp2) * (0.35f + 0.65f * env);

                if (s == 0) {
                    wavePath1.moveTo(x, y1);
                    wavePath2.moveTo(x, y2);
                    waveFillPath.moveTo(x, baselineY);
                    waveFillPath.lineTo(x, y1);
                } else {
                    wavePath1.lineTo(x, y1);
                    wavePath2.lineTo(x, y2);
                    waveFillPath.lineTo(x, y1);
                }
            }
            waveFillPath.lineTo(padX + usableW, baselineY);
            waveFillPath.close();

            canvas.drawPath(waveFillPath, waveFillPaint);
            canvas.drawPath(wavePath2, waveSecondaryPaint);
            canvas.drawPath(wavePath1, waveGlowPaint);
            canvas.drawPath(wavePath1, waveCorePaint);
        } else if (visualMode == VisualMode.FIRE_FLAME) {
            // Fire Mode: rising pointed flame tongues with hot core glow
            float baselineY = heightPx * 0.86f;
            float maxFlameH = heightPx * 0.72f * Math.min(1.22f, bassAmpScale);

            for (int i = 0; i < BAR_COUNT; i++) {
                float cx = padX + i * slotW + slotW * 0.5f;
                float tongueH = Math.max(barW * 1.4f, Math.min(heightPx * 0.78f, displayBars[i] * maxFlameH));
                float top = baselineY - tongueH;

                barRect.set(cx - barW * 0.65f - haloPad, top - haloPad * 0.7f,
                        cx + barW * 0.65f + haloPad, baselineY);
                canvas.drawRoundRect(barRect, barW, barW, barGlowPaint);

                barRect.set(cx - barW * 0.48f, top, cx + barW * 0.48f, baselineY);
                canvas.drawRoundRect(barRect, barW * 0.48f, barW * 0.48f, barPaint);
            }

            wavePath1.reset();
            wavePath2.reset();
            waveFillPath.reset();
            int steps = 60;
            for (int s = 0; s <= steps; s++) {
                float t = (float) s / steps;
                float x = padX + t * usableW;
                int barIndex = Math.min(BAR_COUNT - 1, Math.round(t * (BAR_COUNT - 1)));
                float flameWave = Math.abs((float) Math.sin(t * Math.PI * 6.0 + phase * 1.9f));
                float peak = displayBars[barIndex] * maxFlameH * (0.48f + 0.52f * flameWave);
                float y1 = Math.max(heightPx * 0.08f, baselineY - peak);
                float y2 = Math.max(heightPx * 0.16f, baselineY - peak * 0.62f);

                if (s == 0) {
                    wavePath1.moveTo(x, y1);
                    wavePath2.moveTo(x, y2);
                    waveFillPath.moveTo(x, baselineY);
                    waveFillPath.lineTo(x, y1);
                } else {
                    wavePath1.lineTo(x, y1);
                    wavePath2.lineTo(x, y2);
                    waveFillPath.lineTo(x, y1);
                }
            }
            waveFillPath.lineTo(padX + usableW, baselineY);
            waveFillPath.close();

            canvas.drawPath(waveFillPath, waveFillPaint);
            canvas.drawPath(wavePath2, waveSecondaryPaint);
            canvas.drawPath(wavePath1, waveGlowPaint);
            canvas.drawPath(wavePath1, waveCorePaint);
        } else if (themeSkin != null && themeSkin.is3dGlassStyle() && visualMode == VisualMode.SPECTRUM_WAVE) {
            float centerY = heightPx * 0.50f;
            float maxHalf = heightPx * 0.42f * Math.min(1.16f, bassAmpScale);
            float pillW = Math.max(3.2f, slotW * 0.50f);
            float pillRadius = pillW * 0.5f;
            float pillHaloPad = Math.max(2f, pillW * 0.48f);

            canvas.drawLine(padX, centerY, padX + usableW, centerY, reflectionPaint);
            for (int i = 0; i < BAR_COUNT; i++) {
                float cx = padX + i * slotW + slotW * 0.5f;
                float halfH = Math.max(pillW * 0.65f, Math.min(heightPx * 0.45f, displayBars[i] * maxHalf));

                barRect.set(cx - pillW * 0.5f - pillHaloPad, centerY - halfH - pillHaloPad * 0.45f,
                        cx + pillW * 0.5f + pillHaloPad, centerY + halfH + pillHaloPad * 0.45f);
                canvas.drawRoundRect(barRect, pillRadius + pillHaloPad, pillRadius + pillHaloPad, barGlowPaint);

                barRect.set(cx - pillW * 0.5f, centerY - halfH, cx + pillW * 0.5f, centerY + halfH);
                canvas.drawRoundRect(barRect, pillRadius, pillRadius, barPaint);
            }
        } else {
            float baselineY = visualMode == VisualMode.NEON_RIBBONS ? heightPx * 0.56f : heightPx * 0.68f;
            if (visualMode == VisualMode.SPECTRUM_WAVE) {
                float maxBarHeight = heightPx * 0.56f * Math.min(1.15f, bassAmpScale);
                for (int i = 0; i < BAR_COUNT; i++) {
                    float cx = padX + i * slotW + slotW * 0.5f;
                    float barH = Math.max(barW * 1.2f, Math.min(heightPx * 0.64f, displayBars[i] * maxBarHeight));
                    float top = baselineY - barH;

                    barRect.set(cx - barW * 0.5f - haloPad, top - haloPad * 0.5f,
                            cx + barW * 0.5f + haloPad, baselineY);
                    canvas.drawRoundRect(barRect, radius + haloPad, radius + haloPad, barGlowPaint);

                    barRect.set(cx - barW * 0.5f, top, cx + barW * 0.5f, baselineY);
                    canvas.drawRoundRect(barRect, radius, radius, barPaint);

                    float reflH = barH * 0.30f;
                    barRect.set(cx - barW * 0.45f, baselineY + 2f, cx + barW * 0.45f, baselineY + 2f + reflH);
                    canvas.drawRoundRect(barRect, radius, radius, reflectionPaint);
                }
            }

            wavePath1.reset();
            wavePath2.reset();
            waveFillPath.reset();

            int steps = 56;
            float mult = (visualMode == VisualMode.NEON_RIBBONS ? 1.55f : 1.0f) * bassAmpScale;
            float amp1 = heightPx * 0.21f * liveEnergy * mult;
            float amp2 = heightPx * 0.15f * liveEnergy * mult;
            float waveCenterY = baselineY - heightPx * 0.08f;

            for (int s = 0; s <= steps; s++) {
                float t = (float) s / steps;
                float x = padX + t * usableW;
                float taper = (float) Math.sin(t * Math.PI);
                int barIndex = Math.min(BAR_COUNT - 1, Math.round(t * (BAR_COUNT - 1)));
                float localBoost = displayBars[barIndex] * heightPx * 0.11f;

                float y1 = waveCenterY - (float) Math.sin(t * Math.PI * 3.5 + phase) * amp1 * taper - localBoost * 0.55f;
                float y2 = waveCenterY + (float) Math.cos(t * Math.PI * 2.8 - phase * 1.15f) * amp2 * taper;

                if (s == 0) {
                    wavePath1.moveTo(x, y1);
                    wavePath2.moveTo(x, y2);
                    waveFillPath.moveTo(x, baselineY);
                    waveFillPath.lineTo(x, y1);
                } else {
                    wavePath1.lineTo(x, y1);
                    wavePath2.lineTo(x, y2);
                    waveFillPath.lineTo(x, y1);
                }
            }
            waveFillPath.lineTo(padX + usableW, baselineY);
            waveFillPath.close();

            canvas.drawPath(waveFillPath, waveFillPaint);
            canvas.drawPath(wavePath2, waveSecondaryPaint);
            canvas.drawPath(wavePath1, waveGlowPaint);
            canvas.drawPath(wavePath1, waveCorePaint);
        }

        if ((needsMoreFrames || isPlaying) && isVisibleInViewport() && (!externallyDriven60fps || !isPlaying)) {
            scheduleNextFrame(now);
        } else {
            lastAnimFrameMs = 0L;
        }
    }

    /** Screenshot 1: Industrial Steel — symmetrical amber dot-matrix LED columns inside CRT bezel. */
    private void drawIndustrialDotMatrix(Canvas canvas, float padX, float usableW, float slotW, float bassAmpScale) {
        float centerY = heightPx * 0.5f;
        float maxHalf = heightPx * 0.39f * Math.min(1.15f, bassAmpScale);
        float dotW = Math.max(3f, slotW * 0.56f);
        float dotH = Math.max(2.5f, heightPx * 0.038f);
        float stepY = dotH * 1.55f;
        int maxRows = Math.max(3, Math.round(maxHalf / stepY));

        for (int i = 0; i < BAR_COUNT; i++) {
            float cx = padX + i * slotW + slotW * 0.5f;
            int litRows = Math.max(0, Math.min(maxRows, Math.round(displayBars[i] * maxRows)));

            // Center dot
            skinCellPaint.setColor(0xFFFDE68A);
            cellRect.set(cx - dotW * 0.5f, centerY - dotH * 0.5f, cx + dotW * 0.5f, centerY + dotH * 0.5f);
            canvas.drawRoundRect(cellRect, dotH * 0.35f, dotH * 0.35f, skinCellPaint);

            for (int r = 1; r <= litRows; r++) {
                float frac = (float) r / maxRows;
                int col = frac > 0.72f ? 0xFFD97706 : (frac > 0.35f ? 0xFFF59E0B : 0xFFFDE68A);
                skinCellPaint.setColor(col);
                float dy = r * stepY;
                // Top & bottom symmetric LED dots
                cellRect.set(cx - dotW * 0.5f, centerY - dy - dotH * 0.5f, cx + dotW * 0.5f, centerY - dy + dotH * 0.5f);
                canvas.drawRoundRect(cellRect, dotH * 0.35f, dotH * 0.35f, skinCellPaint);
                cellRect.set(cx - dotW * 0.5f, centerY + dy - dotH * 0.5f, cx + dotW * 0.5f, centerY + dy + dotH * 0.5f);
                canvas.drawRoundRect(cellRect, dotH * 0.35f, dotH * 0.35f, skinCellPaint);
            }
        }
    }

    /** Screenshot 2: Red Hell — molten orange/crimson flame tongues + glowing ember horizon line. */
    private void drawRedHellFlames(Canvas canvas, float padX, float usableW, float slotW, float barW, float haloPad, float bassAmpScale) {
        float centerY = heightPx * 0.54f;
        float maxHalf = heightPx * 0.40f * Math.min(1.18f, bassAmpScale);
        for (int i = 0; i < BAR_COUNT; i++) {
            float cx = padX + i * slotW + slotW * 0.5f;
            float halfH = Math.max(barW * 0.9f, Math.min(heightPx * 0.44f, displayBars[i] * maxHalf));
            barRect.set(cx - barW * 0.55f - haloPad, centerY - halfH - haloPad * 0.6f,
                    cx + barW * 0.55f + haloPad, centerY + halfH * 0.72f + haloPad * 0.4f);
            canvas.drawRoundRect(barRect, barW, barW, barGlowPaint);

            barRect.set(cx - barW * 0.44f, centerY - halfH, cx + barW * 0.44f, centerY + halfH * 0.68f);
            canvas.drawRoundRect(barRect, barW * 0.45f, barW * 0.45f, barPaint);
        }
        canvas.drawLine(padX, centerY, padX + usableW, centerY, waveCorePaint);
    }

    /** Screenshot 3: Cyberpunk Neon — rainbow capsule spectrum + intersecting cyan & hot gold/magenta ribbons. */
    private void drawCyberpunkDualRibbons(Canvas canvas, float padX, float usableW, float slotW, float barW, float bassAmpScale) {
        float centerY = heightPx * 0.5f;
        float maxHalf = heightPx * 0.34f * Math.min(1.14f, bassAmpScale);
        float radius = barW * 0.45f;
        for (int i = 0; i < BAR_COUNT; i++) {
            float cx = padX + i * slotW + slotW * 0.5f;
            float halfH = Math.max(barW * 0.55f, Math.min(heightPx * 0.38f, displayBars[i] * maxHalf));
            barRect.set(cx - barW * 0.44f, centerY - halfH, cx + barW * 0.44f, centerY + halfH);
            canvas.drawRoundRect(barRect, radius, radius, barPaint);
        }

        wavePath1.reset();
        wavePath2.reset();
        int steps = 64;
        float amp1 = heightPx * 0.28f * liveEnergy * bassAmpScale;
        float amp2 = heightPx * 0.25f * liveEnergy * bassAmpScale;
        for (int s = 0; s <= steps; s++) {
            float t = (float) s / steps;
            float x = padX + t * usableW;
            float taper = (float) Math.sin(t * Math.PI);
            float y1 = centerY - (float) Math.sin(t * Math.PI * 3.0 + phase) * amp1 * taper;
            float y2 = centerY + (float) Math.sin(t * Math.PI * 3.0 - phase * 1.1f) * amp2 * taper;
            if (s == 0) {
                wavePath1.moveTo(x, y1);
                wavePath2.moveTo(x, y2);
            } else {
                wavePath1.lineTo(x, y1);
                wavePath2.lineTo(x, y2);
            }
        }
        canvas.drawPath(wavePath1, waveGlowPaint);
        canvas.drawPath(wavePath1, waveCorePaint);
        canvas.drawPath(wavePath2, waveSecondaryPaint);
    }

    /** Screenshots 4, 5, 6: Studio Master / Luxury Gold / Dark Minimal — crisp 4K hairline mirror stems. */
    private void drawPrecisionHairlineWave(Canvas canvas, float padX, float usableW, float slotW, float bassAmpScale) {
        float centerY = heightPx * 0.52f;
        float stemW = Math.max(2.0f, slotW * 0.24f);
        float maxHalf = heightPx * 0.38f * Math.min(1.12f, bassAmpScale);
        float capRadius = stemW * 0.5f;

        for (int i = 0; i < BAR_COUNT; i++) {
            float cx = padX + i * slotW + slotW * 0.5f;
            float halfH = Math.max(2.5f, Math.min(heightPx * 0.43f, displayBars[i] * maxHalf));
            barRect.set(cx - stemW * 0.5f, centerY - halfH, cx + stemW * 0.5f, centerY + halfH * 0.72f);
            canvas.drawRoundRect(barRect, capRadius, capRadius, barPaint);
        }

        if (themeSkin == UiStyleMode.LUXURY_GOLD || themeSkin == UiStyleMode.STUDIO_MASTER) {
            wavePath1.reset();
            int steps = 56;
            float amp = heightPx * 0.18f * liveEnergy;
            for (int s = 0; s <= steps; s++) {
                float t = (float) s / steps;
                float x = padX + t * usableW;
                float y = centerY - (float) Math.sin(t * Math.PI * 3.2 + phase) * amp * (float) Math.sin(t * Math.PI);
                if (s == 0) wavePath1.moveTo(x, y);
                else wavePath1.lineTo(x, y);
            }
            canvas.drawPath(wavePath1, waveCorePaint);
        } else {
            // DARK_MINIMAL: single razor-sharp 1px baseline
            canvas.drawLine(padX, centerY, padX + usableW, centerY, waveSecondaryPaint);
        }
    }
}
