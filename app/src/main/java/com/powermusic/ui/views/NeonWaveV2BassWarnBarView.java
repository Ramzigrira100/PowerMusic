package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.Nullable;

/**
 * Pure Java 11 hardware-styled horizontal bass power & warning bar for NeonWave V2.
 * Supports two visual modes:
 * - MODE_LED_STRIP: Headphones/Speaker icon + 18 segmented cyan/amber/red LEDs + WARN lamp.
 * - MODE_DEVICE_PILL: Dark recessed pill with device badge ("HEADPHONES • BASS LEVEL") + live bar & WARN lamp.
 */
public class NeonWaveV2BassWarnBarView extends View {

    public static final int MODE_LED_STRIP = 0;
    public static final int MODE_DEVICE_PILL = 1;

    private static final int LED_COUNT = 18;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ledPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint warnBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint warnBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint warnTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final RectF cardRect = new RectF();
    private final RectF segRect = new RectF();
    private final RectF warnRect = new RectF();
    private final RectF earRect = new RectF();
    private final Path headphoneArc = new Path();
    private final Path warnTri = new Path();

    private float density = 1f;
    private int barMode = MODE_LED_STRIP;
    private boolean greenTrim = false;
    private boolean showWarnLamp = true;

    private int targetBassPercent = 0;
    private float smoothBassNorm = 0f;
    private float peakBassNorm = 0f;
    private long peakBassHoldUntilMs = 0L;
    private float liveBassDb = -48f;
    private float outputVolumeScale = 1f;
    private boolean playing = false;
    private boolean clipOrLimiterActive = false;
    private String outputDeviceKey = "wired";
    private String bluetoothBadgeText;
    private long lastTickMs = 0L;
    private int cachedStatPct = Integer.MIN_VALUE;
    private boolean cachedStatPlaying = false;
    private boolean cachedStatMuted = false;
    private String cachedStatDev = "";
    private String cachedBassStat = "SPEAKER • BASS LEVEL";
    private boolean externallyDriven60fps = false;
    private boolean metricsEstimated = false; // Visualizer FFT fallback EST
    private boolean cachedStatEstimated = false;

    public NeonWaveV2BassWarnBarView(Context context) {
        super(context);
        init(context);
    }

    public NeonWaveV2BassWarnBarView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public NeonWaveV2BassWarnBarView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;

        bgPaint.setStyle(Paint.Style.FILL);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(1.0f * density);

        iconPaint.setStyle(Paint.Style.STROKE);
        iconPaint.setStrokeCap(Paint.Cap.ROUND);
        iconPaint.setStrokeWidth(1.6f * density);

        ledPaint.setStyle(Paint.Style.FILL);

        textPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        textPaint.setTextAlign(Paint.Align.LEFT);

        warnBgPaint.setStyle(Paint.Style.FILL);
        warnBorderPaint.setStyle(Paint.Style.STROKE);
        warnBorderPaint.setStrokeWidth(1.0f * density);

        warnTextPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        warnTextPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setBarMode(int mode, boolean greenTrim, boolean showWarnLamp) {
        this.barMode = mode;
        this.greenTrim = greenTrim;
        this.showWarnLamp = showWarnLamp;
        invalidate();
    }

    public void setExternallyDriven60fps(boolean external) {
        this.externallyDriven60fps = external;
    }

    public void stepUnifiedRenderFrame() {
        if (!isShown() || getVisibility() != VISIBLE) return;
        if (playing || smoothBassNorm > 0.004f || peakBassNorm > 0.004f) {
            invalidate();
        }
    }

    public void setPlaying(boolean playing) {
        if (this.playing != playing) {
            this.playing = playing;
            if (!playing) {
                targetBassPercent = 0;
            }
            if (isShown()) invalidate();
        }
    }

    /** True while bass dB/% come from the Visualizer FFT EST fallback. */
    public void setMetricsEstimated(boolean estimated) {
        if (this.metricsEstimated != estimated) {
            this.metricsEstimated = estimated;
            if (isShown()) invalidate();
        }
    }

    public void updateBassTelemetry(
            int bassPercent,
            float bassDb,
            float volumeScale,
            boolean clipOrLimiter,
            @Nullable String deviceKey) {
        this.targetBassPercent = Math.max(0, Math.min(100, bassPercent));
        this.liveBassDb = bassDb;
        this.outputVolumeScale = Math.max(0f, Math.min(1f, volumeScale));
        this.clipOrLimiterActive = clipOrLimiter;
        if (deviceKey != null && !deviceKey.isEmpty()) {
            this.outputDeviceKey = deviceKey;
        }
        if (!externallyDriven60fps && isShown()) {
            invalidate();
        }
    }

    private boolean isMuted() {
        return outputVolumeScale <= 0.005f;
    }

    /**
     * WARN = bass (20-120 Hz) RMS at/above -3 VU (i.e. -21 dBFS RMS in that band,
     * 0 VU = -18 dBFS) or a real clip event. No per-device thresholds, no
     * volume gating (digital level is pre-volume), limiter activity alone is not WARN.
     * The clipOrLimiter parameter must be fed frame.clipDetected only.
     */
    private boolean isWarnHot(float bassNorm) {
        if (!playing) return false;
        return clipOrLimiterActive || liveBassDb >= -3.0f;
    }

    /** Full Bluetooth badge (codec • channel • rate • bits), localized by caller. */
    public void setBluetoothBadgeText(String text) {
        if (text == null ? bluetoothBadgeText != null : !text.equals(bluetoothBadgeText)) {
            bluetoothBadgeText = text;
            cachedStatDev = null;
            if (isShown()) invalidate();
        }
    }

    private String getDevicePrefix() {
        if ("wired".equals(outputDeviceKey)) return "HEADPHONES";
        if ("bluetooth".equals(outputDeviceKey)) {
            return bluetoothBadgeText != null && !bluetoothBadgeText.isEmpty()
                    ? bluetoothBadgeText : "BLUETOOTH";
        }
        return "SPEAKER";
    }

    private void drawHeadphoneGlyph(Canvas canvas, float cx, float cy, float size, int color) {
        float r = size * 0.42f;
        iconPaint.setStyle(Paint.Style.STROKE);
        iconPaint.setStrokeWidth(1.5f * density);
        iconPaint.setColor(color);
        headphoneArc.reset();
        earRect.set(cx - r, cy - r, cx + r, cy + r);
        headphoneArc.addArc(earRect, 185f, 170f);
        canvas.drawPath(headphoneArc, iconPaint);

        iconPaint.setStyle(Paint.Style.FILL);
        float earW = size * 0.17f;
        float earH = size * 0.34f;
        earRect.set(cx - r - earW * 0.35f, cy, cx - r + earW * 0.85f, cy + earH);
        canvas.drawRoundRect(earRect, 1.5f * density, 1.5f * density, iconPaint);
        earRect.set(cx + r - earW * 0.85f, cy, cx + r + earW * 0.35f, cy + earH);
        canvas.drawRoundRect(earRect, 1.5f * density, 1.5f * density, iconPaint);
    }

    private void drawWarnBadge(Canvas canvas, float rightEdge, float cy, float h, boolean hot) {
        float badgeW = 46f * density;
        float badgeH = Math.min(18f * density, h - 6f * density);
        warnRect.set(rightEdge - badgeW, cy - badgeH * 0.5f, rightEdge, cy + badgeH * 0.5f);

        if (hot) {
            warnBgPaint.setColor(0xD83A180D);
            warnBorderPaint.setColor(0xEEFFB02E);
            canvas.drawRoundRect(warnRect, 5f * density, 5f * density, warnBgPaint);
            canvas.drawRoundRect(warnRect, 5f * density, 5f * density, warnBorderPaint);
        } else {
            warnBgPaint.setColor(0x331B222C);
            warnBorderPaint.setColor(0x28FFFFFF);
            canvas.drawRoundRect(warnRect, 5f * density, 5f * density, warnBgPaint);
            canvas.drawRoundRect(warnRect, 5f * density, 5f * density, warnBorderPaint);
        }

        // Small warning triangle glyph inside badge
        float triCx = warnRect.left + 8.5f * density;
        float triSize = 4.0f * density;
        warnTri.reset();
        warnTri.moveTo(triCx, cy - triSize);
        warnTri.lineTo(triCx + triSize, cy + triSize * 0.85f);
        warnTri.lineTo(triCx - triSize, cy + triSize * 0.85f);
        warnTri.close();
        ledPaint.setColor(hot ? 0xFFFFB02E : 0x559AA4B2);
        canvas.drawPath(warnTri, ledPaint);

        warnTextPaint.setTextSize(7.2f * density);
        warnTextPaint.setColor(hot ? 0xFFFFCF5C : 0x669AA4B2);
        float textY = cy - (warnTextPaint.descent() + warnTextPaint.ascent()) * 0.5f;
        canvas.drawText("WARN", warnRect.centerX() + 5.5f * density, textY, warnTextPaint);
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

        boolean muted = isMuted();
        // Digital bass level is pre-volume: muting does not change the measurement.
        float targetNorm = playing ? (targetBassPercent / 100f) : 0f;
        smoothBassNorm = targetNorm;

        if (targetNorm >= peakBassNorm) {
            peakBassNorm = targetNorm;
            peakBassHoldUntilMs = now + 1500L;
        } else if (now >= peakBassHoldUntilMs) {
            peakBassNorm = Math.max(smoothBassNorm, peakBassNorm - dt * 0.20f);
        }

        boolean warnHot = isWarnHot(smoothBassNorm);

        cardRect.set(1f * density, 1f * density, w - 1f * density, h - 1f * density);
        float corner = 9f * density;
        bgPaint.setColor(0xDD0B1018);
        canvas.drawRoundRect(cardRect, corner, corner, bgPaint);
        borderPaint.setColor(warnHot
                ? 0xBBFFB02E
                : (greenTrim ? 0x804CFF8A : 0x30FFFFFF));
        canvas.drawRoundRect(cardRect, corner, corner, borderPaint);

        float padX = 8f * density;
        float cy = h * 0.5f;
        int iconColor = muted ? 0xFF64748B : (warnHot ? 0xFFFFB02E : (greenTrim ? 0xFF4CFF8A : 0xFF35E0FF));
        drawHeadphoneGlyph(canvas, padX + 7f * density, cy, 13f * density, iconColor);

        if (barMode == MODE_LED_STRIP) {
            float warnReserve = showWarnLamp ? 52f * density : 0f;
            if (showWarnLamp) {
                drawWarnBadge(canvas, w - padX, cy, h, warnHot);
            }
            float stripLeft = padX + 19f * density;
            float stripRight = w - padX - warnReserve - 4f * density;
            float stripW = Math.max(24f * density, stripRight - stripLeft);
            float gap = 2.0f * density;
            float segW = Math.max(2f * density, (stripW - gap * (LED_COUNT - 1)) / LED_COUNT);
            float segH = Math.min(10f * density, h * 0.44f);
            float segTop = cy - segH * 0.5f;

            int litCount = playing ? Math.round(smoothBassNorm * LED_COUNT) : 0;
            int peakIdx = (playing && peakBassNorm > 0.04f)
                    ? Math.min(LED_COUNT - 1, Math.max(0, Math.round(peakBassNorm * LED_COUNT) - 1))
                    : -1;

            for (int i = 0; i < LED_COUNT; i++) {
                float sx = stripLeft + i * (segW + gap);
                segRect.set(sx, segTop, sx + segW, segTop + segH);
                int litCol = i < 10 ? 0xFF35E0FF : (i < 14 ? 0xFFFFB02E : 0xFFFF3B5C);
                int dimCol = 0x20FFFFFF;
                boolean isLit = i < litCount || i == peakIdx;
                ledPaint.setColor(isLit ? litCol : dimCol);
                canvas.drawRoundRect(segRect, 1.8f * density, 1.8f * density, ledPaint);
            }
        } else {
            // MODE_DEVICE_PILL: Headphones/Speaker/BT + live Bass %/dB + optional WARN badge
            float warnReserve = showWarnLamp ? 50f * density : 0f;
            if (showWarnLamp) {
                drawWarnBadge(canvas, w - padX, cy, h, warnHot);
            }
            float textLeft = padX + 18f * density;
            float maxTextRight = w - padX - warnReserve - 4f * density;

            // Subtle progress undertone along bottom edge reflecting real bass level
            if (playing && smoothBassNorm > 0.02f) {
                float barMaxW = Math.max(10f, maxTextRight - textLeft);
                segRect.set(textLeft, h - 3.2f * density, textLeft + barMaxW * smoothBassNorm, h - 1.6f * density);
                ledPaint.setColor(warnHot ? 0xCCFFB02E : (greenTrim ? 0x994CFF8A : 0x9935E0FF));
                canvas.drawRoundRect(segRect, 1f * density, 1f * density, ledPaint);
            }

            String dev = getDevicePrefix();
            // 6.2.21: bass % was scale position (64% = -8.7 dB VU), not
            // power percent, and read as inconsistent beside RMS/TP dB.
            // Show the real bass level in dB VU (0 VU = -18 dBFS RMS).
            // Digital bass is pre-volume: phone VOL 0 on Bluetooth (headset
            // gain independent) must not label it MUTED.
            int bassDbTenths = Math.round(liveBassDb * 10f);
            if (cachedStatPct != bassDbTenths || cachedStatPlaying != playing
                    || metricsEstimated != cachedStatEstimated
                    || !dev.equals(cachedStatDev)) {
                cachedStatPct = bassDbTenths;
                cachedStatPlaying = playing;
                cachedStatEstimated = metricsEstimated;
                cachedStatDev = dev;
                if (!playing) {
                    cachedBassStat = dev + " • BASS LEVEL";
                } else if (liveBassDb <= -45f) {
                    cachedBassStat = dev + " • BASS --.-dB VU";
                } else {
                    cachedBassStat = dev + " • BASS "
                            + String.format(java.util.Locale.US,
                                    metricsEstimated ? "%.1fdB VU EST" : "%.1fdB VU",
                                    bassDbTenths / 10f);
                }
            }
            String bassStat = cachedBassStat;

            float badgeTextSize = 8.2f * density;
            textPaint.setTextSize(badgeTextSize);
            float availW = Math.max(10f, maxTextRight - textLeft);
            float measuredW = textPaint.measureText(bassStat);
            if (measuredW > availW && measuredW > 0f) {
                badgeTextSize = Math.max(5.2f * density, badgeTextSize * availW / measuredW);
                textPaint.setTextSize(badgeTextSize);
            }
            textPaint.setColor(muted ? 0xFF64748B : (warnHot ? 0xFFFFDF8E : (greenTrim ? 0xFF9DF7C0 : 0xFF8FB8FF)));
            float textY = cy - (textPaint.descent() + textPaint.ascent()) * 0.5f;
            canvas.save();
            canvas.clipRect(textLeft, 0f, Math.max(textLeft + 10f, maxTextRight), h);
            canvas.drawText(bassStat, textLeft, textY, textPaint);
            canvas.restore();
        }

        if (!externallyDriven60fps && (!playing || muted) && (smoothBassNorm > 0.004f || peakBassNorm > 0.004f)) {
            postInvalidateOnAnimation();
        }
    }
}
