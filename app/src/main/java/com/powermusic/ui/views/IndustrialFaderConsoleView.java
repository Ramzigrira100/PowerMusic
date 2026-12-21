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
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import androidx.annotation.Nullable;
import com.powermusic.audio.AudioFxEngine;

/**
 * Module 6 of the Industrial Steel Hi-Fi Rack:
 * Screwed brushed-gunmetal 6-fader analog console strip:
 * BASS | LOW | MID | HIGH | TREBLE | COMPRESSOR + red real-CLIP LED (200 ms latch)
 * with machined brass horizontal T-bar slider caps.
 */
public class IndustrialFaderConsoleView extends View {

    public interface OnConsoleFaderListener {
        void onEqBandGroupChanged(int groupIndex, float gainDb);
        void onCompressorDriveChanged(float ratio, float thresholdDb);
    }

    private static final int FADER_COUNT = 6;
    // Columns are the 5 EQ groups + compressor; CLIP is only the far-right
    // LED fed by real frame.clipDetected (never a fader label).
    private static final String[] TOP_LABELS = {"BASS", "LOW", "MID", "HIGH", "TREBLE", "COMP"};
    private static final String[] BOT_LABELS = {"60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz", "RATIO"};

    private final float[] valuesNorm = {0.50f, 0.50f, 0.50f, 0.50f, 0.50f, 0.35f};

    private final Paint chassisPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint striationPaint = new Paint();
    private final Paint chassisRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint innerShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint screwBodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint screwRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint screwSlotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint slotBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint slotGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);

    private final Paint capShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint capFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint capRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint capGroovePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint clipHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint clipLedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    // Compressor column backlight lamp (6.2.18), same filament as the VU meters.
    private final VuBacklight compBacklight = new VuBacklight();
    private final RectF compBayRect = new RectF();
    private boolean compLampPlaying = false;
    private long lastCompLampMs = 0L;

    private final RectF chassisRect = new RectF();
    private final RectF slotRect = new RectF();
    private final RectF capRect = new RectF();

    private Shader chassisShader;
    private Shader brassCapShader;
    private Shader blueSlotShader;
    private Shader amberSlotShader;
    private Shader clipHaloHotShader;
    private Shader clipHaloDimShader;
    private int shaderW = -1;
    private int shaderH = -1;
    private int clipShaderW = -1;
    private int clipShaderH = -1;

    private float density = 1f;
    private boolean clipActive = false;
    private long clipLitUntilMs = 0L;
    private int activeFaderIndex = -1;
    private int lastTapIndex = -1;
    private long lastTapTimeMs = 0L;
    private OnConsoleFaderListener listener;

    public IndustrialFaderConsoleView(Context context) {
        super(context);
        init(context);
    }

    public IndustrialFaderConsoleView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public IndustrialFaderConsoleView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;

        chassisPaint.setStyle(Paint.Style.FILL);
        striationPaint.setStrokeWidth(Math.max(1f, 0.7f * density));

        chassisRimPaint.setStyle(Paint.Style.STROKE);
        chassisRimPaint.setStrokeWidth(1.25f * density);
        chassisRimPaint.setColor(0xFF7B848E);

        innerShadowPaint.setStyle(Paint.Style.STROKE);
        innerShadowPaint.setStrokeWidth(1.0f * density);
        innerShadowPaint.setColor(0xFF0A0C0F);

        screwBodyPaint.setStyle(Paint.Style.FILL);
        screwBodyPaint.setColor(0xFF47505A);
        screwRimPaint.setStyle(Paint.Style.STROKE);
        screwRimPaint.setStrokeWidth(0.8f * density);
        screwRimPaint.setColor(0xFF8A949E);
        screwSlotPaint.setStyle(Paint.Style.STROKE);
        screwSlotPaint.setStrokeWidth(1.0f * density);
        screwSlotPaint.setColor(0xFF111418);

        slotBgPaint.setStyle(Paint.Style.FILL);
        slotBgPaint.setColor(0xFF090B0E);

        slotGlowPaint.setStyle(Paint.Style.FILL);

        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeWidth(0.9f * density);
        tickPaint.setColor(0x55CBD5E1);

        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        labelPaint.setLetterSpacing(0.05f);

        capShadowPaint.setStyle(Paint.Style.FILL);
        capShadowPaint.setColor(0xAA050608);

        capFillPaint.setStyle(Paint.Style.FILL);

        capRimPaint.setStyle(Paint.Style.STROKE);
        capRimPaint.setStrokeWidth(1.0f * density);
        capRimPaint.setColor(0xFFFDE68A);

        capGroovePaint.setStyle(Paint.Style.STROKE);
        capGroovePaint.setStrokeWidth(1.2f * density);
        capGroovePaint.setColor(0xFF452A0F);

        clipHaloPaint.setStyle(Paint.Style.FILL);
        clipLedPaint.setStyle(Paint.Style.FILL);
    }

    public void setOnConsoleFaderListener(@Nullable OnConsoleFaderListener listener) {
        this.listener = listener;
    }

    public void syncFromEngine(@Nullable float[] fiveBandDb, float compRatio, boolean clipDetected) {
        if (fiveBandDb != null) {
            int n = Math.min(5, fiveBandDb.length);
            for (int i = 0; i < n; i++) {
                float norm = (fiveBandDb[i] - AudioFxEngine.MIN_GAIN_DB)
                        / (AudioFxEngine.MAX_GAIN_DB - AudioFxEngine.MIN_GAIN_DB);
                valuesNorm[i] = Math.max(0f, Math.min(1f, norm));
            }
        }
        float compNorm = (compRatio - 1.0f) / 7.0f;
        valuesNorm[5] = Math.max(0f, Math.min(1f, compNorm));
        if (clipDetected) {
            this.clipActive = true;
            this.clipLitUntilMs = SystemClock.uptimeMillis() + 200L;
        }
        if (isShown()) {
            postInvalidateOnAnimation();
        }
    }

    /** Compressor lamp filament only; never touches fader/DSP state. */
    public void setCompressorLampPlaying(boolean playing) {
        if (this.compLampPlaying == playing) return;
        this.compLampPlaying = playing;
        if (isShown()) postInvalidateOnAnimation();
    }

    public void setClipActive(boolean active) {
        if (active) {
            this.clipActive = true;
            this.clipLitUntilMs = SystemClock.uptimeMillis() + 200L;
            if (isShown()) postInvalidateOnAnimation();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredH = Math.round(82 * density);
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int hMode = MeasureSpec.getMode(heightMeasureSpec);
        int hSize = MeasureSpec.getSize(heightMeasureSpec);
        int h = hMode == MeasureSpec.EXACTLY ? hSize : (hMode == MeasureSpec.AT_MOST ? Math.min(desiredH, hSize) : desiredH);
        setMeasuredDimension(w, h);
    }

    private void rebuildShadersIfNeeded(int w, int h) {
        if (w <= 0 || h <= 0 || (w == shaderW && h == shaderH)) return;
        shaderW = w;
        shaderH = h;
        chassisShader = new LinearGradient(
                0f, 0f, w * 0.4f, h,
                new int[]{0xFF2D333B, 0xFF20252C, 0xFF161A20, 0xFF242931, 0xFF13161A},
                new float[]{0f, 0.25f, 0.55f, 0.80f, 1f},
                Shader.TileMode.CLAMP
        );
        brassCapShader = new LinearGradient(
                0f, 0f, 0f, 12f * density,
                new int[]{0xFFF4DFA9, 0xFFD9A95B, 0xFF8C6226, 0xFFB8863D},
                new float[]{0f, 0.42f, 0.72f, 1f},
                Shader.TileMode.MIRROR
        );
        blueSlotShader = new LinearGradient(
                0f, 0f, 0f, h,
                new int[]{0xFF60A5FA, 0xFF2563EB, 0xFF1D4ED8},
                null,
                Shader.TileMode.CLAMP
        );
        amberSlotShader = new LinearGradient(
                0f, 0f, 0f, h,
                new int[]{0xFFFDE68A, 0xFFF59E0B, 0xFFB45309},
                null,
                Shader.TileMode.CLAMP
        );
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        rebuildShadersIfNeeded(w, h);

        long lampNowMs = SystemClock.uptimeMillis();
        if (lastCompLampMs == 0L) lastCompLampMs = lampNowMs;
        float lampDt = Math.min(0.05f, Math.max(0.001f, (lampNowMs - lastCompLampMs) / 1000f));
        lastCompLampMs = lampNowMs;
        boolean compLampFading = compBacklight.update(lampDt, compLampPlaying);

        float corner = 9f * density;
        chassisRect.set(1f * density, 1f * density, w - 1f * density, h - 1f * density);
        chassisPaint.setShader(chassisShader);
        canvas.drawRoundRect(chassisRect, corner, corner, chassisPaint);
        chassisPaint.setShader(null);

        // Subtle brushed horizontal striations
        int step = Math.max(4, Math.round(3.5f * density));
        float sLeft = chassisRect.left + 4f * density;
        float sRight = chassisRect.right - 4f * density;
        for (int y = Math.round(chassisRect.top + 5f * density); y < chassisRect.bottom - 5f * density; y += step) {
            striationPaint.setColor(((y / step) & 1) == 0 ? 0x0BFFFFFF : 0x10000000);
            canvas.drawLine(sLeft, y, sRight, y, striationPaint);
        }

        canvas.drawRoundRect(chassisRect, corner, corner, chassisRimPaint);

        // 4 corner slotted screws
        float sr = 2.5f * density;
        float sInset = 7f * density;
        drawScrew(canvas, chassisRect.left + sInset, chassisRect.top + sInset, sr, 35f);
        drawScrew(canvas, chassisRect.right - sInset, chassisRect.top + sInset, sr, -25f);
        drawScrew(canvas, chassisRect.left + sInset, chassisRect.bottom - sInset, sr, 60f);
        drawScrew(canvas, chassisRect.right - sInset, chassisRect.bottom - sInset, sr, 15f);

        // 6 fader columns
        float padX = 14f * density;
        float rightClipPad = 14f * density;
        float usableW = Math.max(60f, w - padX - rightClipPad);
        float colW = usableW / FADER_COUNT;

        float topLabelY = 14.5f * density;
        float botLabelY = h - 7f * density;
        float trackTop = 21f * density;
        float trackBottom = h - 19.5f * density;
        float trackW = 3.2f * density;
        float capW = Math.min(26f * density, colW * 0.56f);
        float capH = 10.5f * density;

        // Warm lamp glow behind the COMP column print/track (6.2.18)
        float compCx = padX + (FADER_COUNT - 0.5f) * colW;
        compBayRect.set(compCx - colW * 0.5f + 2f * density, 4f * density,
                compCx + colW * 0.5f - 2f * density, h - 4f * density);
        compBacklight.drawGlow(canvas, compBayRect, 7f * density, 0xFFD9A0, 230);

        for (int i = 0; i < FADER_COUNT; i++) {
            float cx = padX + (i + 0.5f) * colW;

            // Top label
            labelPaint.setTextSize(6.8f * density);
            labelPaint.setColor(0xFFE2E8F0);
            canvas.drawText(TOP_LABELS[i], cx, topLabelY, labelPaint);

            // Bottom label (when present)
            if (!BOT_LABELS[i].isEmpty()) {
                labelPaint.setTextSize(6.2f * density);
                labelPaint.setColor(0xFFCBD5E1);
                canvas.drawText(BOT_LABELS[i], cx, botLabelY, labelPaint);
            }

            // Etched horizontal tick marks flanking track
            float tickOut = 10f * density;
            float tickIn = 4.5f * density;
            for (int t = 0; t <= 4; t++) {
                float ty = trackTop + (trackBottom - trackTop) * (t / 4f);
                canvas.drawLine(cx - tickOut, ty, cx - tickIn, ty, tickPaint);
                canvas.drawLine(cx + tickIn, ty, cx + tickOut, ty, tickPaint);
            }

            // Dark recessed vertical slot
            slotRect.set(cx - trackW * 0.5f, trackTop, cx + trackW * 0.5f, trackBottom);
            canvas.drawRoundRect(slotRect, trackW * 0.5f, trackW * 0.5f, slotBgPaint);

            // Active slot illumination
            float norm = valuesNorm[i];
            float knobY = trackBottom - norm * (trackBottom - trackTop);
            slotRect.set(cx - trackW * 0.42f, knobY, cx + trackW * 0.42f, trackBottom);
            slotGlowPaint.setShader(i == 0 ? blueSlotShader : amberSlotShader);
            canvas.drawRoundRect(slotRect, trackW * 0.4f, trackW * 0.4f, slotGlowPaint);
            slotGlowPaint.setShader(null);

            // Machined brass horizontal T-bar fader cap
            capRect.set(cx - capW * 0.5f + 1f * density, knobY - capH * 0.5f + 1.8f * density,
                    cx + capW * 0.5f + 1f * density, knobY + capH * 0.5f + 1.8f * density);
            canvas.drawRoundRect(capRect, 2.5f * density, 2.5f * density, capShadowPaint);

            capRect.set(cx - capW * 0.5f, knobY - capH * 0.5f,
                    cx + capW * 0.5f, knobY + capH * 0.5f);
            capFillPaint.setShader(brassCapShader);
            canvas.drawRoundRect(capRect, 2.2f * density, 2.2f * density, capFillPaint);
            capFillPaint.setShader(null);
            canvas.drawRoundRect(capRect, 2.2f * density, 2.2f * density, capRimPaint);
            canvas.drawLine(capRect.left + 2f * density, knobY, capRect.right - 2f * density, knobY, capGroovePaint);
        }

        compBacklight.drawOffVeil(canvas, compBayRect, 7f * density, 55);
        compBacklight.drawGlass(canvas, compBayRect, 7f * density);
        if (compLampFading && isShown()) postInvalidateOnAnimation();

        // Far-right glowing red CLIP indicator LED beside bay 5
        long now = SystemClock.uptimeMillis();
        boolean hotClip = clipActive && now < clipLitUntilMs;
        if (clipActive && now >= clipLitUntilMs) {
            clipActive = false;
        }
        float ledX = w - 11.5f * density;
        float ledY = (trackTop + trackBottom) * 0.5f;
        float ledR = 3.2f * density;

        if (clipShaderW != w || clipShaderH != h || clipHaloHotShader == null || clipHaloDimShader == null) {
            clipShaderW = w;
            clipShaderH = h;
            clipHaloHotShader = new RadialGradient(
                    ledX, ledY, ledR * 2.8f,
                    new int[]{0xCCEF4444, 0x00EF4444},
                    null,
                    Shader.TileMode.CLAMP
            );
            clipHaloDimShader = new RadialGradient(
                    ledX, ledY, ledR * 2.8f,
                    new int[]{0x55EF4444, 0x00EF4444},
                    null,
                    Shader.TileMode.CLAMP
            );
        }
        clipHaloPaint.setShader(hotClip ? clipHaloHotShader : clipHaloDimShader);
        canvas.drawCircle(ledX, ledY, ledR * 2.8f, clipHaloPaint);
        clipHaloPaint.setShader(null);
        clipLedPaint.setColor(hotClip ? 0xFFFF3B30 : 0xFFB91C1C);
        canvas.drawCircle(ledX, ledY, ledR, clipLedPaint);
        clipLedPaint.setColor(hotClip ? 0xFFFFE4E6 : 0x66FCA5A5);
        canvas.drawCircle(ledX - ledR * 0.28f, ledY - ledR * 0.28f, ledR * 0.35f, clipLedPaint);
    }

    private void drawScrew(Canvas canvas, float cx, float cy, float r, float angleDeg) {
        canvas.drawCircle(cx, cy, r, screwBodyPaint);
        canvas.drawCircle(cx, cy, r, screwRimPaint);
        double rad = Math.toRadians(angleDeg);
        float dx = (float) Math.cos(rad) * (r * 0.65f);
        float dy = (float) Math.sin(rad) * (r * 0.65f);
        canvas.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, screwSlotPaint);
    }

    private int resolveColIndex(float x) {
        float padX = 14f * density;
        float rightClipPad = 14f * density;
        float usableW = Math.max(60f, getWidth() - padX - rightClipPad);
        int idx = (int) ((x - padX) / (usableW / FADER_COUNT));
        return Math.max(0, Math.min(FADER_COUNT - 1, idx));
    }

    private void updateFaderFromY(int idx, float y) {
        int h = getHeight();
        float trackTop = 21f * density;
        float trackBottom = Math.max(trackTop + 10f, h - 19.5f * density);
        float norm = (trackBottom - y) / (trackBottom - trackTop);
        norm = Math.max(0f, Math.min(1f, norm));
        if (Math.abs(valuesNorm[idx] - norm) < 0.005f) return;
        valuesNorm[idx] = norm;
        dispatchFaderChange(idx, norm);
        invalidate();
    }

    private void dispatchFaderChange(int idx, float norm) {
        if (listener == null) return;
        if (idx < 5) {
            float gainDb = AudioFxEngine.MIN_GAIN_DB
                    + norm * (AudioFxEngine.MAX_GAIN_DB - AudioFxEngine.MIN_GAIN_DB);
            listener.onEqBandGroupChanged(idx, gainDb);
        } else {
            float ratio = 1.0f + norm * 7.0f;
            float thresholdDb = -6.0f - norm * 24.0f;
            listener.onCompressorDriveChanged(ratio, thresholdDb);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            activeFaderIndex = resolveColIndex(event.getX());
            long now = SystemClock.uptimeMillis();
            if (activeFaderIndex == lastTapIndex && (now - lastTapTimeMs) < 280L) {
                // Double-tap resets fader to studio neutral
                float resetNorm = activeFaderIndex < 5 ? 0.50f : ((3.0f - 1.0f) / 7.0f);
                valuesNorm[activeFaderIndex] = resetNorm;
                dispatchFaderChange(activeFaderIndex, resetNorm);
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                invalidate();
                lastTapTimeMs = 0L;
            } else {
                lastTapIndex = activeFaderIndex;
                lastTapTimeMs = now;
                updateFaderFromY(activeFaderIndex, event.getY());
            }
            return true;
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (activeFaderIndex >= 0) {
                updateFaderFromY(activeFaderIndex, event.getY());
                return true;
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(false);
            }
            activeFaderIndex = -1;
            performClick();
            return true;
        }
        return super.onTouchEvent(event);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
