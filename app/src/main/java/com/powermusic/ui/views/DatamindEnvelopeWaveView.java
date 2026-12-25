package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Scrolling 3D layered glowing envelope ribbon styled after Datamind's LFO / Envelope cards.
 * Displays real rolling audio telemetry — never fake LFOs.
 */
public class DatamindEnvelopeWaveView extends View {

    private static final int SAMPLES = 64;
    private final float density;
    private final float[] history = new float[SAMPLES];
    private int head = 0;
    private int strokeColor = 0xFFD946EF;

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint beadGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint beadPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path linePath = new Path();
    private final Path shadowPath = new Path();
    private final Path fillPath = new Path();
    private Shader fillShader;
    private int cachedH = -1;
    private int cachedColor = 0;

    public DatamindEnvelopeWaveView(Context context) {
        this(context, null);
    }

    public DatamindEnvelopeWaveView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public DatamindEnvelopeWaveView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;
        gridPaint.setColor(0x22FFFFFF);
        gridPaint.setStrokeWidth(Math.max(0.7f, 0.8f * density));

        shadowLinePaint.setStyle(Paint.Style.STROKE);
        shadowLinePaint.setStrokeWidth(Math.max(1.2f, 1.5f * density));
        shadowLinePaint.setColor(0x55000000);

        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeWidth(Math.max(3.4f, 4.4f * density));
        glowPaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setStrokeJoin(Paint.Join.ROUND);

        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(Math.max(1.4f, 1.8f * density));
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);

        fillPaint.setStyle(Paint.Style.FILL);
        beadPaint.setColor(0xFFFFFFFF);
        applyAccent();
    }

    public void setAccentColor(int color) {
        this.strokeColor = color;
        applyAccent();
        invalidate();
    }

    private void applyAccent() {
        linePaint.setColor(strokeColor);
        glowPaint.setColor((strokeColor & 0x00FFFFFF) | 0x44000000);
        beadGlowPaint.setColor((strokeColor & 0x00FFFFFF) | 0x77000000);
    }

    public void pushSample(float normalized0to1) {
        float v = Math.max(0f, Math.min(1f, normalized0to1));
        history[head] = v;
        head = (head + 1) % SAMPLES;
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float top = 4f * density;
        float bot = h - 4f * density;
        float plotH = Math.max(8f * density, bot - top);
        float midY = top + plotH * 0.5f;

        if (cachedH != (int) h || cachedColor != strokeColor || fillShader == null) {
            cachedH = (int) h;
            cachedColor = strokeColor;
            fillShader = new LinearGradient(
                    0f, top, 0f, bot,
                    new int[]{(strokeColor & 0x00FFFFFF) | 0x52000000, (strokeColor & 0x00FFFFFF) | 0x04000000},
                    null,
                    Shader.TileMode.CLAMP);
        }

        canvas.drawLine(0f, midY, w, midY, gridPaint);

        linePath.reset();
        shadowPath.reset();
        fillPath.reset();
        float lastX = 0f;
        float lastY = bot;
        float lastVal = 0f;
        float sOff = 2.0f * density;

        for (int i = 0; i < SAMPLES; i++) {
            int idx = (head + i) % SAMPLES;
            float val = history[idx];
            float x = (i / (float) (SAMPLES - 1)) * w;
            float y = bot - val * plotH;
            if (i == 0) {
                linePath.moveTo(x, y);
                shadowPath.moveTo(x, y + sOff);
                fillPath.moveTo(x, bot);
                fillPath.lineTo(x, y);
            } else {
                linePath.lineTo(x, y);
                shadowPath.lineTo(x, y + sOff);
                fillPath.lineTo(x, y);
            }
            lastX = x;
            lastY = y;
            lastVal = val;
        }
        fillPath.lineTo(w, bot);
        fillPath.close();

        fillPaint.setShader(fillShader);
        canvas.drawPath(fillPath, fillPaint);
        canvas.drawPath(shadowPath, shadowLinePaint);
        canvas.drawPath(linePath, glowPaint);
        canvas.drawPath(linePath, linePaint);

        if (lastVal > 0.03f) {
            canvas.drawCircle(lastX - 1f * density, lastY, 4.5f * density, beadGlowPaint);
            canvas.drawCircle(lastX - 1f * density, lastY, 1.9f * density, beadPaint);
        }
    }
}
