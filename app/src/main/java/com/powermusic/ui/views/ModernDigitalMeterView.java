package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.powermusic.audio.AudioSpectrumTapProcessor;
import java.util.Locale;

/**
 * Modern OLED digital stereo (L / R / BASS) segmented LED meter with live dBFS readout
 * and trailing peak-hold indicators. Replaces the small analog needle meter on Retro Vinyl.
 */
public class ModernDigitalMeterView extends View {
    private static final int SEGMENTS = 18;

    private final Paint outerBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outerBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint screenBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint screenBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint segPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint dbPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint rowLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint scalePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);

    private final RectF outerRect = new RectF();
    private final RectF screenRect = new RectF();
    private final RectF segRect = new RectF();
    private final Rect viewportRect = new Rect();

    private float density = 1f;
    private boolean playing = false;
    private boolean metricsEstimated = false; // Visualizer FFT fallback EST
    private long frameIntervalMs = 16L;
    private boolean externallyDriven60fps = false;
    private long lastTickMs = 0L;

    private float targetL = 0f;
    private float targetR = 0f;
    private float targetB = 0f;
    private float smoothL = 0f;
    private float smoothR = 0f;
    private float smoothB = 0f;
    // Peak markers are stored in dB (VU for L/R, bass VU-referenced dB for
    // BASS), hang 1.5 s, then fall 12 dB/s -- the tap's peak-hold pattern.
    // Falling in normalized units (old 0.20 norm/s) is not 12 dB/s on the
    // non-linear VU scale. Norms below are derived for drawing only.
    private float peakDbL = -48f;
    private float peakDbR = -48f;
    private float peakDbB = -48f;
    private long peakHangUntilL = 0L;
    private long peakHangUntilR = 0L;
    private long peakHangUntilB = 0L;
    private float peakL = 0f;
    private float peakR = 0f;
    private float peakB = 0f;
    private float liveMasterDb = -48f;
    private boolean clipActive = false;
    private long lastTelemetryMs = 0L;

    private int cachedDbDeci = Integer.MIN_VALUE;
    private boolean cachedActive = false;
    private String cachedDbText = "--.- dB";

    private final Runnable frameRunnable = this::invalidate;

    public ModernDigitalMeterView(Context context) {
        super(context);
        init(context);
    }

    public ModernDigitalMeterView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public ModernDigitalMeterView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;

        outerBgPaint.setStyle(Paint.Style.FILL);
        outerBgPaint.setColor(0xFF14110E);

        outerBorderPaint.setStyle(Paint.Style.STROKE);
        outerBorderPaint.setStrokeWidth(1.4f * density);
        outerBorderPaint.setColor(0xFFB8905E);

        screenBgPaint.setStyle(Paint.Style.FILL);
        screenBorderPaint.setStyle(Paint.Style.STROKE);
        screenBorderPaint.setStrokeWidth(0.9f * density);
        screenBorderPaint.setColor(0x1FFFFFFF);

        segPaint.setStyle(Paint.Style.FILL);

        titlePaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        titlePaint.setTextSize(8.2f * density);
        titlePaint.setTextAlign(Paint.Align.LEFT);

        dbPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        dbPaint.setTextSize(10.0f * density);
        dbPaint.setTextAlign(Paint.Align.RIGHT);

        rowLabelPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        rowLabelPaint.setTextSize(8.0f * density);
        rowLabelPaint.setTextAlign(Paint.Align.LEFT);

        scalePaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL));
        scalePaint.setTextSize(7.0f * density);
    }

    public void setTargetFps(int fps) {
        int clamped = Math.max(24, Math.min(60, fps));
        this.frameIntervalMs = Math.max(16L, Math.round(1000.0 / clamped));
    }

    public void setExternallyDriven60fps(boolean external) {
        this.externallyDriven60fps = external;
        if (external) {
            removeCallbacks(frameRunnable);
        }
    }

    public void stepUnifiedRenderFrame() {
        if (!isVisibleInViewport()) return;
        if (playing || smoothL > 0.004f || smoothR > 0.004f || smoothB > 0.004f) {
            invalidate();
        }
    }

    public void setPlaying(boolean playing) {
        if (this.playing != playing) {
            this.playing = playing;
            if (!playing) {
                targetL = 0f;
                targetR = 0f;
                targetB = 0f;
                liveMasterDb = -48f;
                clipActive = false;
            }
            if (isVisibleInViewport()) invalidate();
        }
    }

    // Inputs are already ballistics-processed in AudioSpectrumTapProcessor:
    // leftLevel/rightLevel = VU scale travel, bassEnergy = bass scale travel,
    // masterDb/bassDb = VU-referenced dB (0 VU = -18 dBFS RMS). No gain applied here.

    /** True while VU/Bass come from the Visualizer FFT EST fallback. */
    public void setMetricsEstimated(boolean estimated) {
        if (this.metricsEstimated != estimated) {
            this.metricsEstimated = estimated;
            cachedDbDeci = Integer.MIN_VALUE;
            if (isShown()) invalidate();
        }
    }

    public void updateDigitalTelemetry(
            float leftLevel,
            float rightLevel,
            float bassEnergy,
            float masterDb,
            float bassDb,
            boolean clip) {
        if (!playing) {
            targetL = 0f;
            targetR = 0f;
            targetB = 0f;
            liveMasterDb = -48f;
            clipActive = false;
        } else {
            float l = Float.isFinite(leftLevel) ? leftLevel : 0f;
            float r = Float.isFinite(rightLevel) ? rightLevel : 0f;
            float b = Float.isFinite(bassEnergy) ? bassEnergy : 0f;
            float mDb = Float.isFinite(masterDb) ? masterDb : -48f;
            float bDb = Float.isFinite(bassDb) ? bassDb : -48f;
            targetL = Math.max(0f, Math.min(1f, l));
            targetR = Math.max(0f, Math.min(1f, r));
            targetB = Math.max(0f, Math.min(1f, b));
            liveMasterDb = mDb;
            clipActive = clip;
            lastTelemetryMs = SystemClock.uptimeMillis();
        }
        if (!externallyDriven60fps && isShown()) {
            invalidate();
        }
    }

    private boolean isVisibleInViewport() {
        return isShown() && (!isAttachedToWindow()
                || (getWindowVisibility() == VISIBLE && getLocalVisibleRect(viewportRect)));
    }

    private void drawBarRow(
            Canvas canvas,
            float x,
            float y,
            float w,
            float h,
            String label,
            float norm,
            float peak,
            boolean active) {
        float labelW = 28f * density;
        rowLabelPaint.setColor(active ? 0xFFE2D4BC : 0xFF7C6D58);
        float textY = y + h * 0.5f - (rowLabelPaint.descent() + rowLabelPaint.ascent()) * 0.5f;
        canvas.drawText(label, x, textY, rowLabelPaint);

        float stripX = x + labelW;
        float stripW = Math.max(24f * density, w - labelW);
        float gap = 2.0f * density;
        float segW = Math.max(2f * density, (stripW - gap * (SEGMENTS - 1)) / SEGMENTS);

        int litCount = active ? Math.round(norm * SEGMENTS) : 0;
        int peakIdx = (active && peak > 0.04f)
                ? Math.min(SEGMENTS - 1, Math.max(0, Math.round(peak * SEGMENTS) - 1))
                : -1;

        for (int i = 0; i < SEGMENTS; i++) {
            float sx = stripX + i * (segW + gap);
            segRect.set(sx, y + 1f * density, sx + segW, y + h - 1f * density);
            boolean lit = i < litCount || i == peakIdx;
            // Segment zones on the unified VU scale (0 VU = norm 0.630, in
            // segment 11 of 18; +2 VU = norm 0.880, in segment 15):
            // green < 0 VU, yellow 0..+2 VU, red above the +2 segment.
            int onCol = i < 11 ? 0xFF22C55E : (i < 16 ? 0xFFFACC15 : 0xFFEF4444);
            int offCol = i < 11 ? 0x2422C55E : (i < 16 ? 0x24FACC15 : 0x26EF4444);
            segPaint.setColor(lit ? onCol : offCol);
            canvas.drawRoundRect(segRect, 1.6f * density, 1.6f * density, segPaint);
        }
    }

    /** Peak-hold in dB: instant rise, 1.5 s hang, then 12 dB/s fall. */
    private float updatePeakDb(float peakDb, float sourceDb, long now, float dt, int slot) {
        long hangUntil = slot == 0 ? peakHangUntilL : slot == 1 ? peakHangUntilR : peakHangUntilB;
        float result;
        if (sourceDb >= peakDb) {
            result = sourceDb;
            hangUntil = now + 1500L;
        } else if (now < hangUntil) {
            result = peakDb;
        } else {
            result = Math.max(sourceDb, peakDb - 12f * dt);
        }
        if (slot == 0) peakHangUntilL = hangUntil;
        else if (slot == 1) peakHangUntilR = hangUntil;
        else peakHangUntilB = hangUntil;
        return result;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0) {
            float pad = 5f * density;
            screenBgPaint.setShader(new LinearGradient(
                    0f, pad, 0f, h - pad,
                    0xFF0D131D, 0xFF070A10,
                    Shader.TileMode.CLAMP));
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        long now = SystemClock.uptimeMillis();
        if (lastTickMs == 0L) lastTickMs = now;
        float dt = Math.min(0.05f, Math.max(0.004f, (now - lastTickMs) / 1000f));
        lastTickMs = now;

        // No second ballistics stage: values arrive already integrated by the tap.
        // Stale telemetry (>900 ms without an update) rests at zero instead of
        // freezing the bars and renewing the peak hang from a frozen value.
        boolean fresh = playing && lastTelemetryMs != 0L && now - lastTelemetryMs <= 900L;
        float tL = fresh ? targetL : 0f;
        float tR = fresh ? targetR : 0f;
        float tB = fresh ? targetB : 0f;
        smoothL = tL;
        smoothR = tR;
        smoothB = tB;
        // Peak markers: stored in dB, hang 1.5 s, fall 12 dB/s, never below
        // the live value. Source dB is recovered from the normalized level
        // through the inverse unified scale.
        peakDbL = updatePeakDb(peakDbL, AudioSpectrumTapProcessor.vuScaleNormToDb(tL), now, dt, 0);
        peakDbR = updatePeakDb(peakDbR, AudioSpectrumTapProcessor.vuScaleNormToDb(tR), now, dt, 1);
        peakDbB = updatePeakDb(peakDbB, AudioSpectrumTapProcessor.bassScaleNormToDb(tB), now, dt, 2);
        peakL = AudioSpectrumTapProcessor.vuDbToScaleNorm(peakDbL);
        peakR = AudioSpectrumTapProcessor.vuDbToScaleNorm(peakDbR);
        peakB = AudioSpectrumTapProcessor.bassDbToScaleNorm(peakDbB);

        outerRect.set(1f * density, 1f * density, w - 1f * density, h - 1f * density);
        outerBorderPaint.setColor(playing && clipActive ? 0xDDEF4444 : 0xFFB8905E);
        canvas.drawRoundRect(outerRect, 12f * density, 12f * density, outerBgPaint);
        canvas.drawRoundRect(outerRect, 12f * density, 12f * density, outerBorderPaint);

        float pad = 5f * density;
        screenRect.set(pad, pad, w - pad, h - pad);
        canvas.drawRoundRect(screenRect, 8f * density, 8f * density, screenBgPaint);
        canvas.drawRoundRect(screenRect, 8f * density, 8f * density, screenBorderPaint);

        float cxPad = pad + 7f * density;
        float innerW = w - cxPad * 2f;
        float topY = pad + 11f * density;

        titlePaint.setColor(playing ? 0xFF38BDF8 : 0xFF64748B);
        String titleText = metricsEstimated ? "DIGITAL VU EST" : "DIGITAL VU (0VU=-18dBFS)";

        int deci = Math.round(liveMasterDb * 10f);
        if (deci != cachedDbDeci || playing != cachedActive) {
            cachedDbDeci = deci;
            cachedActive = playing;
            if (!playing) {
                cachedDbText = "--.- VU";
            } else {
                cachedDbText = String.format(Locale.US, "%s%.1f VU", liveMasterDb >= 0f ? "+" : "", liveMasterDb);
            }
        }
        float peakNorm = Math.max(smoothL, Math.max(smoothR, smoothB));
        // Colour of the printed master VU value by its own dB: yellow from
        // 0 VU, red from +2 VU (or a real clip), matching the segment zones.
        int dbColor = !playing ? 0xFF64748B : (clipActive || liveMasterDb >= 2f ? 0xFFEF4444 : (liveMasterDb >= 0f ? 0xFFFACC15 : 0xFF22C55E));
        dbPaint.setColor(dbColor);
        // Fit title + value on one line by measurement (6.2.15): at fixed
        // sizes they overlapped on the narrow Retro card. Value keeps size;
        // title shrinks to the remaining width, never under the value.
        dbPaint.setTextSize(10.0f * density);
        float dbW = dbPaint.measureText(cachedDbText);
        float titleAvail = Math.max(24f * density, innerW - dbW - 6f * density);
        titlePaint.setTextSize(8.2f * density);
        float titleW = titlePaint.measureText(titleText);
        // Real gap found in 6.2.15 logic: the 0.55 shrink floor could still
        // leave the full title wider than the space before the value.
        // Drop the calibration suffix on narrow cards instead of overlapping.
        if (titleW > titleAvail) {
            titleText = metricsEstimated ? "VU EST" : "DIGITAL VU";
            titleW = titlePaint.measureText(titleText);
        }
        if (titleW > titleAvail && titleW > 0f) {
            titlePaint.setTextSize(8.2f * density * (titleAvail / titleW));
        }
        float titleBaseline = topY - (titlePaint.descent() + titlePaint.ascent()) * 0.5f;
        canvas.drawText(titleText, cxPad, titleBaseline, titlePaint);
        float dbBaseline = topY - (dbPaint.descent() + dbPaint.ascent()) * 0.5f;
        canvas.drawText(cachedDbText, w - cxPad, dbBaseline, dbPaint);

        float rowsTop = pad + 22f * density;
        float availH = Math.max(24f * density, h - rowsTop - pad - 12f * density);
        float rowH = Math.max(7f * density, Math.min(11f * density, (availH - 6f * density) / 3f));
        float rowGap = Math.max(2f * density, (availH - rowH * 3f) / 2f);

        drawBarRow(canvas, cxPad, rowsTop, innerW, rowH, "L", smoothL, peakL, playing);
        drawBarRow(canvas, cxPad, rowsTop + rowH + rowGap, innerW, rowH, "R", smoothR, peakR, playing);
        drawBarRow(canvas, cxPad, rowsTop + (rowH + rowGap) * 2f, innerW, rowH, "BASS", smoothB, peakB, playing);

        float scaleY = h - pad - 4.5f * density;
        scalePaint.setColor(0x88CBD5E1);
        scalePaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("-20", cxPad + 28f * density, scaleY, scalePaint);
        scalePaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("-3", cxPad + 28f * density + (innerW - 28f * density) * 0.50f, scaleY, scalePaint);
        scalePaint.setTextAlign(Paint.Align.RIGHT);
        scalePaint.setColor(playing && peakNorm >= 0.78f ? 0xFFEF4444 : 0xBBF87171);
        canvas.drawText("+3VU", w - cxPad, scaleY, scalePaint);

        if (!externallyDriven60fps && (playing || smoothL > 0.004f || smoothR > 0.004f || smoothB > 0.004f) && isVisibleInViewport()) {
            removeCallbacks(frameRunnable);
            long elapsed = SystemClock.uptimeMillis() - now;
            postDelayed(frameRunnable, Math.max(1L, frameIntervalMs - elapsed));
        }
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        handleVisibilityForLoop(visibility);
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        handleVisibilityForLoop(visibility);
    }

    private void handleVisibilityForLoop(int visibility) {
        if (visibility != VISIBLE) {
            removeCallbacks(frameRunnable);
            lastTickMs = 0L;
        } else if (!externallyDriven60fps && playing && isVisibleInViewport()) {
            lastTickMs = 0L;
            removeCallbacks(frameRunnable);
            postOnAnimation(frameRunnable);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(frameRunnable);
        super.onDetachedFromWindow();
    }
}
