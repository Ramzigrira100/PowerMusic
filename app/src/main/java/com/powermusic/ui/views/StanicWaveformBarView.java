package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Horizontal mirrored 3D beveled cyan waveform strip matching STANIC//BEAST SAMPLE EDITOR.
 * Filled strictly from live FFT/energy telemetry — silent when paused.
 */
public class StanicWaveformBarView extends View {

    private static final int BAR_COUNT = 72;
    private final float density;
    private final float[] bars = new float[BAR_COUNT];
    private int head = 0;
    private float playProgress = 0f;
    private boolean playing = false;

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bevelSidePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint capPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursorGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public StanicWaveformBarView(Context context) {
        this(context, null);
    }

    public StanicWaveformBarView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public StanicWaveformBarView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;
        barPaint.setColor(0xFF2EE6D6);
        bevelSidePaint.setColor(0xFF0E4A5C);
        capPaint.setColor(0xCCFFFFFF);
        linePaint.setColor(0x442EE6D6);
        linePaint.setStrokeWidth(Math.max(1f, density));
        cursorGlowPaint.setColor(0x662EE6D6);
        cursorGlowPaint.setStrokeWidth(Math.max(3.6f, 4.6f * density));
        cursorPaint.setColor(0xFFFFFFFF);
        cursorPaint.setStrokeWidth(Math.max(1.5f, 1.8f * density));
    }

    public void setProgress(float progress0to1, boolean playing) {
        this.playProgress = Math.max(0f, Math.min(1f, progress0to1));
        this.playing = playing;
        invalidate();
    }

    public void pushAmplitude(float energy0to1) {
        bars[head] = Math.max(0f, Math.min(1f, energy0to1));
        head = (head + 1) % BAR_COUNT;
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float midY = h * 0.5f;
        canvas.drawLine(0f, midY, w, midY, linePaint);

        float slotW = w / BAR_COUNT;
        float bw = Math.max(1.4f, slotW * 0.64f);
        float sideW = Math.max(0.7f, bw * 0.28f);
        float maxHalf = midY - 3.5f * density;
        for (int i = 0; i < BAR_COUNT; i++) {
            int idx = (head + i) % BAR_COUNT;
            float amp = Math.max(0.05f, bars[idx]);
            float x = i * slotW + (slotW - bw) * 0.5f;
            float halfH = amp * maxHalf;
            boolean passed = (i / (float) BAR_COUNT) <= playProgress;
            int frontCol = passed ? 0xFF38BDF8 : (playing ? 0xAA2EE6D6 : 0x44334155);
            int sideCol = passed ? 0xFF0C4A6E : (playing ? 0xFF0D4E52 : 0x221E293B);

            // Front crystal face
            barPaint.setColor(frontCol);
            canvas.drawRect(x, midY - halfH, x + bw - sideW, midY + halfH, barPaint);

            // Darker right 3D bevel edge
            bevelSidePaint.setColor(sideCol);
            canvas.drawRect(x + bw - sideW, midY - halfH, x + bw, midY + halfH, bevelSidePaint);

            // Crisp top & bottom specular crystal caps
            if (amp > 0.14f) {
                float capH = Math.max(0.8f, 1.2f * density);
                canvas.drawRect(x, midY - halfH, x + bw, midY - halfH + capH, capPaint);
                canvas.drawRect(x, midY + halfH - capH, x + bw, midY + halfH, capPaint);
            }
        }

        // Glowing 3D laser playhead line
        float cx = playProgress * w;
        canvas.drawLine(cx, 1.5f * density, cx, h - 1.5f * density, cursorGlowPaint);
        canvas.drawLine(cx, 1.5f * density, cx, h - 1.5f * density, cursorPaint);
    }
}
