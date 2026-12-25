package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.Nullable;
import java.util.Locale;

/**
 * Pure Java 11 warm vintage studio Analog VU Gauge with live calibrated VU readout and 4 status lamps
 * (OK = signal present and <= -2 VU, never lit in silence; WARN > -2 VU, PEAK > +1.5 VU,
 * CLIP = real digital clip held 200ms). Zero fake oscillations.
 * Readings are VU (0 VU = -18 dBFS RMS, tau 65 ms in the tap), not dBFS. The dial uses the
 * unified scale (0 VU at norm 58/92 = 0.630, +3 VU at the end stop); the numeric readout is
 * NOT clipped at the dial end and shows the full -48..+12 VU range. No second smoothing here.
 */
public class NeonWaveV2VuMeterView extends View {

    // Unified VU scale positions (AudioSpectrumTapProcessor.vuDbToScaleNorm):
    // -20->0, -10->12/92, -7->24/92, -5->35/92, -3->46/92=0.500, -1->54/92,
    // 0->58/92=0.630, +1->70/92, +2->81/92, +3->1 (end stop; no +5 tick).
    private static final String[] SCALE_LABELS = {"20", "10", "7", "5", "3", "1", "0", "1", "2", "3"};
    private static final float[] SCALE_DB = {-20f, -10f, -7f, -5f, -3f, -1f, 0f, 1f, 2f, 3f};
    private static final float[] SCALE_NORM = {
            0.0f, 12f / 92f, 24f / 92f, 35f / 92f, 46f / 92f,
            54f / 92f, 58f / 92f, 70f / 92f, 81f / 92f, 1.0f};
    private static final long CLIP_HOLD_MS = 200L;

    private final Paint dialBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dialGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dialBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hotArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scaleTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint dialReadoutPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint numericDbPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint needleGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint needlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint peakNeedlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hubPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lampBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lampBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lampLedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lampHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lampTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);

    private final RectF dialRect = new RectF();
    private final RectF arcBounds = new RectF();
    private final RectF lampRect = new RectF();
    private final VuBacklight backlight = new VuBacklight();

    private float density = 1f;
    private int accentColor = 0xFFFFB02E;
    private boolean showLamps = true;

    private float targetLevel = 0f;
    private float displayLevel = 0f;
    private float peakHoldLevel = 0f;
    private float peakHoldDb = -48f;
    private long peakHoldUntilMs = 0L;
    private float externalPeakHoldDb = -48f;
    private boolean hasExternalPeakHold = false;
    private float liveDb = -48f;
    private float targetDb = -48f;
    private float displayDb = -48f;
    private boolean playing = false;
    private boolean activeSignal = false;
    private boolean externallyDriven60fps = false;
    private long clipHoldUntilMs = 0L;
    private long lastTickMs = 0L;

    private Shader dialBgShader;
    private Shader dialGlowShader;
    private int cachedW = -1;
    private int cachedH = -1;
    private int lastFormattedTenths = Integer.MIN_VALUE;
    private boolean lastFormattedActive = false;
    private boolean metricsEstimated = false; // Visualizer FFT fallback EST
    private boolean lastFormattedEstimated = false;
    private String cachedDbStr = "-∞ VU";

    public NeonWaveV2VuMeterView(Context context) {
        super(context);
        init(context);
    }

    public NeonWaveV2VuMeterView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public NeonWaveV2VuMeterView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;

        dialBgPaint.setStyle(Paint.Style.FILL);
        dialGlowPaint.setStyle(Paint.Style.FILL);
        dialBorderPaint.setStyle(Paint.Style.STROKE);
        dialBorderPaint.setStrokeWidth(1.1f * density);
        dialBorderPaint.setColor(0x55FFB85C);

        trackArcPaint.setStyle(Paint.Style.STROKE);
        trackArcPaint.setStrokeCap(Paint.Cap.ROUND);
        trackArcPaint.setStrokeWidth(1.9f * density);
        trackArcPaint.setColor(0x993D2812);

        hotArcPaint.setStyle(Paint.Style.STROKE);
        hotArcPaint.setStrokeCap(Paint.Cap.ROUND);
        hotArcPaint.setStrokeWidth(2.8f * density);
        hotArcPaint.setColor(0xFFD92638);

        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeCap(Paint.Cap.ROUND);

        scaleTextPaint.setTextAlign(Paint.Align.CENTER);
        scaleTextPaint.setTextSize(5.7f * density);
        scaleTextPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));

        dialReadoutPaint.setTextAlign(Paint.Align.CENTER);
        dialReadoutPaint.setTextSize(8.8f * density);
        dialReadoutPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        dialReadoutPaint.setColor(0xFF23160A);

        numericDbPaint.setTextAlign(Paint.Align.CENTER);
        numericDbPaint.setTextSize(12.2f * density);
        numericDbPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));

        needleGlowPaint.setStyle(Paint.Style.STROKE);
        needleGlowPaint.setStrokeCap(Paint.Cap.ROUND);
        needleGlowPaint.setStrokeWidth(4.0f * density);

        needlePaint.setStyle(Paint.Style.STROKE);
        needlePaint.setStrokeCap(Paint.Cap.ROUND);
        needlePaint.setStrokeWidth(1.8f * density);
        needlePaint.setColor(0xFF19120B);

        peakNeedlePaint.setStyle(Paint.Style.STROKE);
        peakNeedlePaint.setStrokeCap(Paint.Cap.ROUND);
        peakNeedlePaint.setStrokeWidth(1.1f * density);
        peakNeedlePaint.setColor(0x99D92638);

        hubPaint.setStyle(Paint.Style.FILL);
        lampBgPaint.setStyle(Paint.Style.FILL);
        lampBorderPaint.setStyle(Paint.Style.STROKE);
        lampBorderPaint.setStrokeWidth(0.9f * density);
        lampLedPaint.setStyle(Paint.Style.FILL);
        lampHaloPaint.setStyle(Paint.Style.FILL);

        lampTextPaint.setTextAlign(Paint.Align.LEFT);
        lampTextPaint.setTextSize(6.6f * density);
        lampTextPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
    }

    public void setAccentColor(int color) {
        if (this.accentColor != color) {
            this.accentColor = color;
            invalidate();
        }
    }

    public void setShowPeakBadge(boolean show) {
        if (this.showLamps != show) {
            this.showLamps = show;
            invalidate();
        }
    }

    public void setPlaying(boolean playing) {
        if (this.playing != playing) {
            this.playing = playing;
            if (!playing) {
                targetLevel = 0f;
                activeSignal = false;
                liveDb = -48f;
                targetDb = -48f;
                clipHoldUntilMs = 0L;
            }
            invalidate();
        }
    }

    public void setExternallyDriven60fps(boolean external) {
        this.externallyDriven60fps = external;
    }

    public void stepUnifiedRenderFrame() {
        if (isShown()) {
            invalidate();
        }
    }

    /**
     * Backward-compatible normalized level updater.
     */
    public void updateLevel(float level) {
        updateTelemetry(level, false);
    }

    /**
     * Backward-compatible normalized telemetry updater.
     */
    public void updateTelemetry(float level, boolean clipOrPeak) {
        float clamped = Math.max(0f, Math.min(1f, level));
        // level is unified VU travel; recover dB through the inverse scale,
        // not the old linear -20+23*level (which read 0 VU travel 0.630 as -5.5).
        float estDb = clamped <= 0.004f ? -48f
                : com.powermusic.audio.AudioSpectrumTapProcessor.vuScaleNormToDb(clamped);
        updateVuMetrics(estDb, clipOrPeak, playing && clamped > 0.004f);
    }

    /**
     * VU update. {@code db} is VU units from AudioSpectrumTapProcessor
     * (0 VU = -18 dBFS RMS), ALREADY integrated there with the standard
     * tau=65 ms power-domain ballistics (~300 ms to 99%). This view applies no
     * second smoothing, so it reads identically to every other theme.
     * Lamps: WARN VU > -2, PEAK VU > +1.5, CLIP = real clip input only
     * (never inferred from VU level), OK otherwise while signal is active.
     */
    /** True while this VU value comes from the Visualizer FFT EST fallback. */
    public void setMetricsEstimated(boolean estimated) {
        if (this.metricsEstimated != estimated) {
            this.metricsEstimated = estimated;
            if (isShown()) invalidate();
        }
    }

    public void updateVuMetrics(float db, boolean realHardwareClip, boolean signalActive) {
        long now = SystemClock.uptimeMillis();
        boolean isLive = playing && signalActive;
        boolean wasActive = this.activeSignal;
        this.activeSignal = isLive;

        if (!isLive) {
            this.targetLevel = 0f;
            this.targetDb = -48f;
            this.clipHoldUntilMs = 0L;
            if ((wasActive || displayLevel > 0.004f || peakHoldLevel > 0.004f) && isShown() && !externallyDriven60fps) {
                invalidate();
            }
            return;
        }

        // Numeric readout keeps the full VU range; only the needle saturates
        // at the +3 VU end stop (dbToScaleNorm). Never clip the number at +5.
        float clampedDb = Math.max(-48f, Math.min(12.0f, db));
        this.targetDb = clampedDb;
        this.targetLevel = dbToScaleNorm(clampedDb);

        if (realHardwareClip) {
            this.clipHoldUntilMs = now + CLIP_HOLD_MS;
        }
        if (isShown() && !externallyDriven60fps) {
            invalidate();
        }
    }

    /** Preferred overload with the tap's unified VU peak-hold (frame.leftVuPeakHoldDb). */
    public void updateVuMetrics(float db, float peakHoldDb, boolean realHardwareClip,
                                boolean signalActive) {
        this.externalPeakHoldDb = Float.isFinite(peakHoldDb) ? peakHoldDb : -48f;
        this.hasExternalPeakHold = true;
        updateVuMetrics(db, realHardwareClip, signalActive);
    }

    /** Unified scale travel, identical to every other theme (0 VU -> 0.630). */
    public static float dbToScaleNorm(float db) {
        return com.powermusic.audio.AudioSpectrumTapProcessor.vuDbToScaleNorm(db);
    }

    private void rebuildShaders(int w, float dialBottom) {
        if (w <= 0 || dialBottom <= 0f) return;
        dialBgShader = new LinearGradient(
                0f, 0f, 0f, dialBottom,
                new int[]{0xFF3E2D1A, 0xFFB88844, 0xFF7D5424},
                new float[]{0f, 0.56f, 1f},
                Shader.TileMode.CLAMP);
        dialGlowShader = new RadialGradient(
                w * 0.5f, dialBottom * 0.88f, Math.max(w * 0.58f, dialBottom * 0.95f),
                new int[]{0xFFFFEBAA, 0xFFE3A64B, 0x44523212},
                new float[]{0f, 0.58f, 1f},
                Shader.TileMode.CLAMP);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        cachedW = w;
        cachedH = h;
        float dialBottom = showLamps ? h * 0.62f : h - 2f * density;
        rebuildShaders(w, dialBottom);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        long now = SystemClock.uptimeMillis();
        if (lastTickMs == 0L) lastTickMs = now;
        float dt = Math.min(0.05f, Math.max(0.004f, (now - lastTickMs) / 1000f));
        lastTickMs = now;

        // Ballistics are unified in the tap; display the value as-is.
        displayDb = activeSignal ? targetDb : -48f;
        liveDb = displayDb;
        displayLevel = dbToScaleNorm(displayDb);
        if (hasExternalPeakHold && activeSignal) {
            peakHoldDb = externalPeakHoldDb;
        } else if (displayDb >= peakHoldDb) {
            peakHoldDb = displayDb;
            peakHoldUntilMs = now + 1500L;
        } else if (now >= peakHoldUntilMs) {
            // Fallback marker only: hang 1.5 s, fall 12 dB/s (same constants as the tap)
            peakHoldDb = Math.max(displayDb, peakHoldDb - dt * 12f);
        }
        peakHoldLevel = dbToScaleNorm(peakHoldDb);

        boolean warnLit = activeSignal && liveDb > -2.0f;
        boolean peakLit = activeSignal && liveDb > 1.5f;
        boolean clipLit = now < clipHoldUntilMs;
        // OK means "signal present and within limits": it must not light in
        // silence (liveDb at the -48 floor) just because -48 <= -2.
        boolean okLit = activeSignal && liveDb > -45f && liveDb <= -2.0f && !clipLit;

        float dialBottom = showLamps ? h * 0.62f : h - 1.5f * density;
        if (cachedW != w || cachedH != h || dialBgShader == null) {
            cachedW = w;
            cachedH = h;
            rebuildShaders(w, dialBottom);
        }

        // 1. Recessed Warm Amber Studio VU Dial Window
        dialRect.set(1f * density, 1f * density, w - 1f * density, dialBottom);
        float dialCorner = 10f * density;
        dialBgPaint.setShader(dialBgShader);
        canvas.drawRoundRect(dialRect, dialCorner, dialCorner, dialBgPaint);

        // Backlight lamp: constant while playing, dims when stopped.
        // Never follows signal level (no flicker, no fake motion).
        boolean lampFading = backlight.update(dt, playing);
        int glowAlpha = Math.round(70 + 165 * backlight.lampLevel());
        dialGlowPaint.setShader(dialGlowShader);
        dialGlowPaint.setAlpha(glowAlpha);
        canvas.drawRoundRect(dialRect, dialCorner, dialCorner, dialGlowPaint);

        backlight.drawGlow(canvas, dialRect, dialCorner, 0xFFC978, 230);
        dialBorderPaint.setColor(clipLit || peakLit ? 0xAAFF4F6D : (warnLit ? 0xAAFFB02E : 0x55FFD28A));
        canvas.drawRoundRect(dialRect, dialCorner, dialCorner, dialBorderPaint);

        // Dial geometry
        float dialH = dialRect.height();
        float cx = w * 0.5f;
        float pivotY = dialRect.bottom - 3f * density;
        float radius = Math.min(w * 0.44f, dialH * 0.80f);
        float startDeg = 214f;
        float totalSweep = 112f;
        float zeroDeg = startDeg + totalSweep * SCALE_NORM[6];

        arcBounds.set(cx - radius, pivotY - radius, cx + radius, pivotY + radius);
        canvas.drawArc(arcBounds, startDeg, zeroDeg - startDeg, false, trackArcPaint);
        canvas.drawArc(arcBounds, zeroDeg, (startDeg + totalSweep) - zeroDeg, false, hotArcPaint);

        for (int i = 0; i < SCALE_LABELS.length; i++) {
            float deg = startDeg + SCALE_NORM[i] * totalSweep;
            double rad = Math.toRadians(deg);
            boolean hot = i >= 6;
            tickPaint.setColor(hot ? 0xFFD92638 : 0xFF2B1C0E);
            tickPaint.setStrokeWidth((i == 6 ? 1.7f : 1.0f) * density);
            float rIn = radius - 5.5f * density;
            float rOut = radius + 1.0f * density;
            canvas.drawLine(
                    cx + (float) Math.cos(rad) * rIn,
                    pivotY + (float) Math.sin(rad) * rIn,
                    cx + (float) Math.cos(rad) * rOut,
                    pivotY + (float) Math.sin(rad) * rOut,
                    tickPaint);

            float textR = radius - 12.2f * density;
            scaleTextPaint.setColor(hot ? 0xFFC81E32 : 0xFF24170B);
            canvas.drawText(
                    SCALE_LABELS[i],
                    cx + (float) Math.cos(rad) * textR,
                    pivotY + (float) Math.sin(rad) * textR + 2.0f * density,
                    scaleTextPaint);
        }

        // Inner dial numeric dB readout (cached per 0.1 dB to avoid per-frame GC allocations)
        int tenths = activeSignal ? Math.round(liveDb * 10f) : Integer.MIN_VALUE;
        if (activeSignal != lastFormattedActive || tenths != lastFormattedTenths
                || metricsEstimated != lastFormattedEstimated) {
            lastFormattedActive = activeSignal;
            lastFormattedTenths = tenths;
            lastFormattedEstimated = metricsEstimated;
            if (!activeSignal) {
                cachedDbStr = "-∞ VU";
            } else {
                String formatted = String.format(Locale.US,
                        metricsEstimated ? "%+.1f VU EST" : "%+.1f VU", tenths / 10.0f);
                cachedDbStr = formatted.startsWith("+-") ? "-" + formatted.substring(2) : formatted;
            }
        }
        String dbStr = cachedDbStr;
        dialReadoutPaint.setColor(0xFF1F140A);
        canvas.drawText(dbStr, cx, pivotY - radius * 0.34f, dialReadoutPaint);

        // Trailing Peak Hairline
        if (peakHoldLevel > 0.04f && peakHoldLevel > displayLevel + 0.02f) {
            float pkDeg = startDeg + totalSweep * Math.max(0f, Math.min(1f, peakHoldLevel));
            double pkRad = Math.toRadians(pkDeg);
            canvas.drawLine(
                    cx, pivotY,
                    cx + (float) Math.cos(pkRad) * (radius - 2f * density),
                    pivotY + (float) Math.sin(pkRad) * (radius - 2f * density),
                    peakNeedlePaint);
        }

        // Primary Studio Needle (high-contrast dark/ember with glow on overload)
        float needleDeg = startDeg + totalSweep * Math.max(0f, Math.min(1f, displayLevel));
        double needleRad = Math.toRadians(needleDeg);
        float nx = cx + (float) Math.cos(needleRad) * (radius + 2.0f * density);
        float ny = pivotY + (float) Math.sin(needleRad) * (radius + 2.0f * density);

        backlight.drawOffVeil(canvas, dialRect, dialCorner, 80);
        backlight.drawNeedleShadow(canvas, cx, pivotY, nx, ny, 1.8f * density, density);
        needleGlowPaint.setColor(peakLit || clipLit ? 0x66FF2B4E : 0x44FF9E40);
        canvas.drawLine(cx, pivotY, nx, ny, needleGlowPaint);
        needlePaint.setColor(0xFF18110A);
        canvas.drawLine(cx, pivotY, nx, ny, needlePaint);

        // Bottom pivot cap
        hubPaint.setColor(0xFF11161F);
        canvas.drawCircle(cx, pivotY - 1.5f * density, 5.0f * density, hubPaint);
        hubPaint.setColor(accentColor);
        canvas.drawCircle(cx, pivotY - 1.5f * density, 2.0f * density, hubPaint);
        backlight.drawGlass(canvas, dialRect, dialCorner);

        if (showLamps) {
            // 2. Centered Bold Numeric dB Readout below Dial Window
            float numY = dialBottom + 14.5f * density;
            if (!activeSignal) {
                numericDbPaint.setColor(0xFF64748B);
            } else if (peakLit || clipLit) {
                numericDbPaint.setColor(0xFFFF4F6D);
            } else if (warnLit) {
                numericDbPaint.setColor(0xFFFACC15);
            } else {
                numericDbPaint.setColor(0xFF4CFF8A);
            }
            canvas.drawText(dbStr, cx, numY, numericDbPaint);

            // 3. Row of 4 Real Status Lamps: OK | WARN | PEAK | CLIP
            float lampTop = dialBottom + 20.0f * density;
            float lampBottom = Math.min(h - 1.0f * density, lampTop + 17.5f * density);
            float gap = 3.2f * density;
            float totalW = w - 2.0f * density;
            float eachW = (totalW - gap * 3f) / 4f;

            drawLamp(canvas, 1.0f * density, lampTop, eachW, lampBottom, "OK", okLit, 0xFF4CFF8A);
            drawLamp(canvas, 1.0f * density + (eachW + gap), lampTop, eachW, lampBottom, "WARN", warnLit, 0xFFFACC15);
            drawLamp(canvas, 1.0f * density + 2f * (eachW + gap), lampTop, eachW, lampBottom, "PEAK", peakLit, 0xFFFF7A2F);
            drawLamp(canvas, 1.0f * density + 3f * (eachW + gap), lampTop, eachW, lampBottom, "CLIP", clipLit, 0xFFFF2B4E);
        }

        if (lampFading || (!activeSignal && (displayLevel > 0.004f || peakHoldLevel > 0.004f || clipLit))) {
            postInvalidateOnAnimation();
        }
    }

    private void drawLamp(
            Canvas canvas,
            float left,
            float top,
            float width,
            float bottom,
            String label,
            boolean lit,
            int litColor) {
        int rgb = litColor & 0x00FFFFFF;
        lampRect.set(left, top, left + width, bottom);
        float r = 4.5f * density;

        lampBgPaint.setColor(lit ? (0x2A000000 | rgb) : 0xAA0C1118);
        canvas.drawRoundRect(lampRect, r, r, lampBgPaint);

        lampBorderPaint.setColor(lit ? (0xDD000000 | rgb) : 0x26FFFFFF);
        canvas.drawRoundRect(lampRect, r, r, lampBorderPaint);

        float cy = (top + bottom) * 0.5f;
        float dotX = left + 5.5f * density;
        if (lit) {
            lampHaloPaint.setColor(0x66000000 | rgb);
            canvas.drawCircle(dotX, cy, 4.2f * density, lampHaloPaint);
        }
        lampLedPaint.setColor(lit ? litColor : 0xFF28303C);
        canvas.drawCircle(dotX, cy, 2.0f * density, lampLedPaint);

        lampTextPaint.setColor(lit ? 0xFFFFFFFF : 0xFF64748B);
        float textX = left + 9.2f * density;
        float textY = cy + 2.3f * density;
        canvas.drawText(label, textX, textY, lampTextPaint);
    }
}
