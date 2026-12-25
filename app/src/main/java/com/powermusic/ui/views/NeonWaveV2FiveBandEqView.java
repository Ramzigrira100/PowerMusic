package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import androidx.annotation.Nullable;
import com.powermusic.audio.AudioFxEngine;

/**
 * Interactive 5-Band Segmented LED Equalizer (60, 230, 910, 3.6k, 14k) for NeonWave V2 Smart Audio.
 * Matches Cyan -> Purple -> Pink -> Amber -> Green hardware matrix with optional real audio energy glow.
 */
public class NeonWaveV2FiveBandEqView extends View {

    public interface OnFiveBandChangedListener {
        void onFiveBandChanged(int groupIndex, float gainDb);
    }

    private static final int BAND_COUNT = 5;
    private static final int ROWS = 9;
    private static final String[] BAND_LABELS = {"60", "230", "910", "3.6k", "14k"};
    private static final int[] BAND_COLORS = {
            0xFF35E0FF, // 60Hz Cyan
            0xFF9B6BFF, // 230Hz Purple
            0xFFFF4FD8, // 910Hz Pink
            0xFFFFB02E, // 3.6kHz Amber
            0xFF4CFF8A  // 14kHz Green
    };

    private final float[] gainsDb = new float[BAND_COUNT];
    private final float[] liveBandEnergy = new float[BAND_COUNT];
    private final float[] targetBandEnergy = new float[BAND_COUNT];
    private final Paint ledPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final RectF cellRect = new RectF();
    private final RectF glowRect = new RectF();

    private float density = 1f;
    private boolean playing = false;
    private OnFiveBandChangedListener listener;
    private int activeBand = -1;
    private boolean externallyDriven60fps = false;
    private long lastDrawMs = 0L;

    public NeonWaveV2FiveBandEqView(Context context) {
        super(context);
        init(context);
    }

    public NeonWaveV2FiveBandEqView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public NeonWaveV2FiveBandEqView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        ledPaint.setStyle(Paint.Style.FILL);
        glowPaint.setStyle(Paint.Style.FILL);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setTextSize(8.8f * density);
        labelPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        labelPaint.setColor(0xFF9AA4B2);
    }

    public void setOnFiveBandChangedListener(@Nullable OnFiveBandChangedListener listener) {
        this.listener = listener;
    }

    public void setPlaying(boolean playing) {
        if (this.playing != playing) {
            this.playing = playing;
            if (!playing) {
                java.util.Arrays.fill(liveBandEnergy, 0f);
                java.util.Arrays.fill(targetBandEnergy, 0f);
            }
            invalidate();
        }
    }

    public void setFiveBandFadersDb(@Nullable float[] values) {
        if (values == null) return;
        for (int i = 0; i < Math.min(BAND_COUNT, values.length); i++) {
            if (i == activeBand) continue; // 6.2.21 drag guard
            gainsDb[i] = Math.max(AudioFxEngine.MIN_GAIN_DB, Math.min(AudioFxEngine.MAX_GAIN_DB, values[i]));
        }
        invalidate();
    }

    public void setExternallyDriven60fps(boolean external) {
        this.externallyDriven60fps = external;
    }

    public void stepUnifiedRenderFrame() {
        if (!isShown() || getVisibility() != VISIBLE) return;
        if (playing) {
            invalidate();
            return;
        }
        for (int b = 0; b < BAND_COUNT; b++) {
            if (liveBandEnergy[b] > 0.01f) {
                invalidate();
                return;
            }
        }
    }

    public void updateLiveSpectrumBars(@Nullable float[] bars) {
        if (!playing || bars == null || bars.length < 10) return;
        int span = Math.max(1, bars.length / BAND_COUNT);
        float maxDelta = 0f;
        for (int b = 0; b < BAND_COUNT; b++) {
            float sum = 0f;
            int start = b * span;
            int end = Math.min(bars.length, start + span);
            for (int k = start; k < end; k++) {
                sum += bars[k];
            }
            float avg = sum / Math.max(1, end - start);
            float nextVal = Math.max(0f, Math.min(1f, avg));
            float delta = Math.abs(nextVal - targetBandEnergy[b]);
            if (delta > maxDelta) maxDelta = delta;
            targetBandEnergy[b] = nextVal;
        }
        if (!externallyDriven60fps && isShown() && maxDelta >= 0.015f) {
            invalidate();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        activeBand = -1;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        long now = SystemClock.uptimeMillis();
        if (lastDrawMs == 0L) lastDrawMs = now;
        float dt = Math.min(0.05f, Math.max(0.004f, (now - lastDrawMs) / 1000f));
        lastDrawMs = now;
        float rise = 1f - (float) Math.exp(-dt * 60.0);
        float fall = 1f - (float) Math.exp(-dt * 16.0);
        for (int b = 0; b < BAND_COUNT; b++) {
            float target = playing ? targetBandEnergy[b] : 0f;
            liveBandEnergy[b] += (target - liveBandEnergy[b]) * (target > liveBandEnergy[b] ? rise : fall);
        }

        float labelArea = 16f * density;
        float matrixH = Math.max(24f * density, h - labelArea);
        float colW = w / (float) BAND_COUNT;
        float padX = Math.max(2.2f * density, colW * 0.11f);
        float cellW = Math.max(4f * density, colW - padX * 2f);
        float gapY = 2.8f * density;
        float cellH = Math.max(3f * density, (matrixH - gapY * (ROWS - 1)) / ROWS);

        for (int c = 0; c < BAND_COUNT; c++) {
            float norm = (gainsDb[c] - AudioFxEngine.MIN_GAIN_DB)
                    / (AudioFxEngine.MAX_GAIN_DB - AudioFxEngine.MIN_GAIN_DB);
            int litCount = Math.max(1, Math.min(ROWS, Math.round(norm * ROWS)));
            float x = c * colW + padX;
            int baseColor = BAND_COLORS[c];
            float audioBoost = playing ? liveBandEnergy[c] : 0f;

            for (int r = 0; r < ROWS; r++) {
                boolean lit = r < litCount;
                float yTop = (ROWS - 1 - r) * (cellH + gapY);
                cellRect.set(x, yTop, x + cellW, yTop + cellH);
                if (lit) {
                    if (audioBoost > 0.18f && r >= litCount - 2) {
                        glowRect.set(x - 1.2f * density, yTop - 1f * density,
                                x + cellW + 1.2f * density, yTop + cellH + 1f * density);
                        int glowAlpha = Math.round(55 * Math.min(1f, audioBoost));
                        glowPaint.setColor((glowAlpha << 24) | (baseColor & 0x00FFFFFF));
                        canvas.drawRoundRect(glowRect, 3.0f * density, 3.0f * density, glowPaint);
                    }
                    ledPaint.setColor(baseColor);
                } else {
                    ledPaint.setColor(0x18FFFFFF);
                }
                canvas.drawRoundRect(cellRect, 2.4f * density, 2.4f * density, ledPaint);
            }

            canvas.drawText(BAND_LABELS[c], c * colW + colW * 0.5f, h - 2.5f * density, labelPaint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return super.onTouchEvent(event);

        float labelArea = 16f * density;
        float matrixH = Math.max(24f * density, h - labelArea);
        int action = event.getActionMasked();

        if (action == MotionEvent.ACTION_DOWN) {
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            activeBand = Math.max(0, Math.min(BAND_COUNT - 1, (int) ((event.getX() / w) * BAND_COUNT)));
            updateBandFromTouchY(activeBand, event.getY(), matrixH);
            return true;
        } else if (action == MotionEvent.ACTION_MOVE) {
            int band = activeBand >= 0 ? activeBand
                    : Math.max(0, Math.min(BAND_COUNT - 1, (int) ((event.getX() / w) * BAND_COUNT)));
            updateBandFromTouchY(band, event.getY(), matrixH);
            return true;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            activeBand = -1;
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(false);
            }
            return true;
        }
        return super.onTouchEvent(event);
    }

    private void updateBandFromTouchY(int band, float y, float matrixH) {
        float norm = 1f - Math.max(0f, Math.min(1f, y / matrixH));
        float db = AudioFxEngine.MIN_GAIN_DB + norm * (AudioFxEngine.MAX_GAIN_DB - AudioFxEngine.MIN_GAIN_DB);
        gainsDb[band] = db;
        invalidate();
        if (listener != null) {
            listener.onFiveBandChanged(band, db);
        }
    }
}
