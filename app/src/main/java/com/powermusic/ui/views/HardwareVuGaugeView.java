package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.os.SystemClock;
import android.view.View;
import androidx.annotation.Nullable;
import com.powermusic.audio.AudioSpectrumTapProcessor;

/**
 * Backlit analog needle VU meter supporting:
 * - STYLE_MAGENTA: Dark beveled gauge with crisp white -20..0 arc & vivid magenta overload zone
 * - STYLE_AMBER_TUBE: Iconic warm tungsten-lit glass saturation VU meter for Magma Tube Rack
 */
public class HardwareVuGaugeView extends View {

    public static final int STYLE_MAGENTA = 0;
    public static final int STYLE_AMBER_TUBE = 1;

    private final Paint bezelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint facePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint needlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint needleShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint domePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint numPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint jewelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF outerRect = new RectF();
    private final RectF faceRect = new RectF();
    private final RectF arcRect = new RectF();

    private Shader bezelShader;
    private Shader warmFaceShader;
    private Shader glassGlossShader;
    private float density = 1f;
    private int styleMode = STYLE_MAGENTA;
    private boolean playing = false;
    private boolean signalActive = false;
    private boolean externallyDriven60fps = false;
    private float targetNorm = 0f;
    private float displayNorm = 0f;
    private float lampBrightness = 0.25f;
    private long lastStepMs = 0L;

    // Tick labels sit at their unified-scale positions
    // (AudioSpectrumTapProcessor.vuDbToScaleNorm: -20->0, -3->0.500, 0->0.630,
    // +3->1), never evenly spaced. The scale ends at +3 VU, so there is no
    // "+" tick beyond it for the needle to point at.
    private static final String[] MAGENTA_TICKS = {"20", "10", "7", "5", "3", "2", "1", "0", "1", "2", "3"};
    private static final float[] MAGENTA_TICK_DB = {-20f, -10f, -7f, -5f, -3f, -2f, -1f, 0f, 1f, 2f, 3f};
    private static final String[] TUBE_TICKS = {"-20", "-10", "-7", "-5", "-3", "-1", "0", "+1", "+2", "+3"};
    private static final float[] TUBE_TICK_DB = {-20f, -10f, -7f, -5f, -3f, -1f, 0f, 1f, 2f, 3f};

    public HardwareVuGaugeView(Context context) {
        super(context);
        init(context);
    }

    public HardwareVuGaugeView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public HardwareVuGaugeView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;

        bezelPaint.setStyle(Paint.Style.FILL);
        facePaint.setStyle(Paint.Style.FILL);
        glowPaint.setStyle(Paint.Style.FILL);

        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.BUTT);

        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeCap(Paint.Cap.ROUND);

        needlePaint.setStyle(Paint.Style.STROKE);
        needlePaint.setStrokeCap(Paint.Cap.ROUND);

        needleShadowPaint.setStyle(Paint.Style.STROKE);
        needleShadowPaint.setStrokeCap(Paint.Cap.ROUND);
        needleShadowPaint.setColor(0x44000000);

        domePaint.setStyle(Paint.Style.FILL);
        jewelPaint.setStyle(Paint.Style.FILL);

        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));

        numPaint.setTextAlign(Paint.Align.CENTER);
        numPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
    }

    public void setStyleMode(int styleMode) {
        this.styleMode = styleMode;
        invalidate();
    }

    public void setPlaying(boolean playing) {
        if (this.playing == playing) return;
        this.playing = playing;
        if (!playing) {
            this.targetNorm = 0f;
            this.signalActive = false;
        }
        invalidate();
    }

    public void setExternallyDriven60fps(boolean external) {
        this.externallyDriven60fps = external;
    }

    /**
     * Real VU dB input on the app's unified VU scale: needle travel is
     * vuDbToScaleNorm(vuDb) exactly as in every other theme (0 VU -> 0.630,
     * not the old linear (vuDb+20)/23 which put 0 VU at 0.870). Ballistics
     * (tau 65 ms) already happened in the tap; no second smoothing here.
     */
    public void updateVuDb(float vuDb, boolean active) {
        this.signalActive = active && playing;
        this.targetNorm = this.signalActive && Float.isFinite(vuDb)
                ? AudioSpectrumTapProcessor.vuDbToScaleNorm(vuDb)
                : 0f;
        if (!externallyDriven60fps) {
            stepSmooth();
            invalidate();
        }
    }

    public void stepUnifiedRenderFrame() {
        if (stepSmooth()) {
            invalidate();
        }
    }

    private boolean stepSmooth() {
        float prevN = displayNorm;
        float prevL = lampBrightness;
        // Needle: shown as measured (tap tau 65 ms is the only ballistics).
        displayNorm = targetNorm;
        // Lamp only: dt-based fade (tau 85 ms on, 230 ms off), so the fade
        // speed no longer depends on the caller's frame rate.
        long now = SystemClock.uptimeMillis();
        double dtSec = lastStepMs == 0L ? 0.016
                : Math.max(0.0, Math.min(0.25, (now - lastStepMs) / 1000.0));
        lastStepMs = now;
        float lampTarget = playing ? 1.0f : 0.22f;
        double lampAlpha = 1.0 - Math.exp(-dtSec / (playing ? 0.085 : 0.230));
        lampBrightness += (float) ((lampTarget - lampBrightness) * lampAlpha);
        return Math.abs(displayNorm - prevN) > 0.003f || Math.abs(lampBrightness - prevL) > 0.006f;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        bezelShader = new LinearGradient(
                0f, 0f, 0f, h,
                new int[]{0xFF646C78, 0xFF1F242C, 0xFF111419, 0xFF3A414B},
                new float[]{0f, 0.22f, 0.78f, 1f},
                Shader.TileMode.CLAMP);
        warmFaceShader = new RadialGradient(
                w * 0.5f, h * 0.72f, Math.max(w, h) * 0.72f,
                new int[]{0xFFFFDDA0, 0xFFE39E46, 0xFF8C5318, 0xFF281608},
                new float[]{0f, 0.45f, 0.80f, 1f},
                Shader.TileMode.CLAMP);
        glassGlossShader = new LinearGradient(
                0f, 0f, 0f, h * 0.50f,
                new int[]{0x38FFFFFF, 0x0AFFFFFF, 0x00000000},
                new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        if (styleMode == STYLE_AMBER_TUBE) {
            drawAmberTubeMeter(canvas, w, h);
        } else {
            drawMagentaMeter(canvas, w, h);
        }
    }

    private void drawMagentaMeter(Canvas canvas, int w, int h) {
        float pad = 2f * density;
        outerRect.set(pad, pad, w - pad, h - pad);
        float outerCorner = 12f * density;
        bezelPaint.setShader(null);
        bezelPaint.setColor(0xFF0A0A0D);
        canvas.drawRoundRect(outerRect, outerCorner, outerCorner, bezelPaint);

        float b = 4.5f * density;
        faceRect.set(pad + b, pad + b, w - pad - b, h - pad - b);
        facePaint.setShader(null);
        facePaint.setColor(0xFF141118);
        canvas.drawRoundRect(faceRect, 8f * density, 8f * density, facePaint);

        // Inner bevel rim
        arcPaint.setColor(0x55E62EE6);
        arcPaint.setStrokeWidth(1.2f * density);
        canvas.drawRoundRect(faceRect, 8f * density, 8f * density, arcPaint);

        float cx = faceRect.centerX();
        float pivotY = faceRect.bottom + 4f * density;
        float arcR = Math.min(faceRect.width() * 0.40f, faceRect.height() * 0.78f);
        arcRect.set(cx - arcR, pivotY - arcR, cx + arcR, pivotY + arcR);

        // White scale arc (-20..0) + vivid magenta hot arc (0..+3);
        // the 0 VU boundary is at the unified norm 58/92 = 0.630.
        float startDeg = 216f;
        float sweepTotal = 108f;
        float zeroFrac = AudioSpectrumTapProcessor.vuDbToScaleNorm(0f);
        arcPaint.setStrokeWidth(1.8f * density);
        arcPaint.setColor(0xFFE2E8F0);
        canvas.drawArc(arcRect, startDeg, sweepTotal * zeroFrac, false, arcPaint);
        arcPaint.setColor(0xFFFF3DF0);
        arcPaint.setStrokeWidth(2.4f * density);
        canvas.drawArc(arcRect, startDeg + sweepTotal * zeroFrac, sweepTotal * (1f - zeroFrac), false, arcPaint);

        // Tick labels
        numPaint.setTextSize(6.6f * density);
        int count = MAGENTA_TICKS.length;
        for (int i = 0; i < count; i++) {
            float f = AudioSpectrumTapProcessor.vuDbToScaleNorm(MAGENTA_TICK_DB[i]);
            double rad = Math.toRadians(startDeg + f * sweepTotal);
            float tx1 = cx + (float) Math.cos(rad) * (arcR - 2f * density);
            float ty1 = pivotY + (float) Math.sin(rad) * (arcR - 2f * density);
            float tx2 = cx + (float) Math.cos(rad) * (arcR + 3.5f * density);
            float ty2 = pivotY + (float) Math.sin(rad) * (arcR + 3.5f * density);
            tickPaint.setStrokeWidth(1.0f * density);
            tickPaint.setColor(MAGENTA_TICK_DB[i] >= 0f ? 0xFFFF3DF0 : 0xFFFFFFFF);
            canvas.drawLine(tx1, ty1, tx2, ty2, tickPaint);

            float lx = cx + (float) Math.cos(rad) * (arcR + 9.0f * density);
            float ly = pivotY + (float) Math.sin(rad) * (arcR + 9.0f * density) + 2f * density;
            numPaint.setColor(MAGENTA_TICK_DB[i] >= 0f ? 0xFFFF66F4 : 0xFFE2E8F0);
            canvas.drawText(MAGENTA_TICKS[i], lx, ly, numPaint);
        }

        // VU label
        labelPaint.setTextSize(10f * density);
        labelPaint.setColor(0x99F5D0FE);
        canvas.drawText("VU", cx, faceRect.centerY() + 12f * density, labelPaint);

        // Real needle
        double nRad = Math.toRadians(startDeg + displayNorm * sweepTotal);
        float nLen = arcR + 1.5f * density;
        float nx = cx + (float) Math.cos(nRad) * nLen;
        float ny = pivotY + (float) Math.sin(nRad) * nLen;
        needlePaint.setColor(0xFFFF66F4);
        needlePaint.setStrokeWidth(1.8f * density);
        canvas.drawLine(cx, pivotY - 2f * density, nx, ny, needlePaint);

        // Magenta semicircular dome at bottom center
        domePaint.setColor(0xFFE62EE6);
        canvas.drawCircle(cx, faceRect.bottom - 1f * density, 12f * density, domePaint);
        domePaint.setColor(0xFFFF9CF8);
        canvas.drawCircle(cx, faceRect.bottom - 1f * density, 7f * density, domePaint);
    }

    private void drawAmberTubeMeter(Canvas canvas, int w, int h) {
        float pad = 2f * density;
        outerRect.set(pad, pad, w - pad, h - pad);
        float outerCorner = 14f * density;

        // Heavy machined brushed steel housing
        bezelPaint.setShader(bezelShader);
        canvas.drawRoundRect(outerRect, outerCorner, outerCorner, bezelPaint);
        bezelPaint.setShader(null);

        // Recessed glass window inside upper 76% (lower 24% holds blue power pilot jewel)
        float b = 6f * density;
        float glassBottom = h - 22f * density;
        faceRect.set(pad + b, pad + b, w - pad - b, glassBottom);
        float innerCorner = 10f * density;

        // Dark unlit base
        facePaint.setShader(null);
        facePaint.setColor(0xFF17110B);
        canvas.drawRoundRect(faceRect, innerCorner, innerCorner, facePaint);

        // Warm incandescent filament backlight (brightens on play, fades gracefully on stop!)
        facePaint.setShader(warmFaceShader);
        facePaint.setAlpha(Math.round(lampBrightness * 245f));
        canvas.drawRoundRect(faceRect, innerCorner, innerCorner, facePaint);
        facePaint.setAlpha(255);
        facePaint.setShader(null);

        // Glass chrome inner border
        arcPaint.setColor(0xAA4D3620);
        arcPaint.setStrokeWidth(1.8f * density);
        canvas.drawRoundRect(faceRect, innerCorner, innerCorner, arcPaint);

        float cx = faceRect.centerX();
        float pivotY = faceRect.bottom + 8f * density;
        float arcR = Math.min(faceRect.width() * 0.42f, faceRect.height() * 0.86f);
        arcRect.set(cx - arcR, pivotY - arcR, cx + arcR, pivotY + arcR);

        float startDeg = 218f;
        float sweepTotal = 104f;
        float hotFrac = AudioSpectrumTapProcessor.vuDbToScaleNorm(0f); // 0.630
        int darkInk = playing ? 0xDD1A1109 : 0x886E583D;
        int redInk = playing ? 0xFFDC2626 : 0x887A2A2A;

        arcPaint.setStrokeWidth(1.8f * density);
        arcPaint.setColor(darkInk);
        canvas.drawArc(arcRect, startDeg, sweepTotal * hotFrac, false, arcPaint);
        arcPaint.setColor(redInk);
        arcPaint.setStrokeWidth(3.2f * density);
        canvas.drawArc(arcRect, startDeg + sweepTotal * hotFrac, sweepTotal * (1f - hotFrac), false, arcPaint);

        numPaint.setTextSize(6.8f * density);
        int count = TUBE_TICKS.length;
        for (int i = 0; i < count; i++) {
            float f = AudioSpectrumTapProcessor.vuDbToScaleNorm(TUBE_TICK_DB[i]);
            double rad = Math.toRadians(startDeg + f * sweepTotal);
            float tx1 = cx + (float) Math.cos(rad) * (arcR - 2.5f * density);
            float ty1 = pivotY + (float) Math.sin(rad) * (arcR - 2.5f * density);
            float tx2 = cx + (float) Math.cos(rad) * (arcR + 3.8f * density);
            float ty2 = pivotY + (float) Math.sin(rad) * (arcR + 3.8f * density);
            tickPaint.setStrokeWidth((i == 6 ? 1.6f : 1.0f) * density);
            tickPaint.setColor(TUBE_TICK_DB[i] >= 0f ? redInk : darkInk);
            canvas.drawLine(tx1, ty1, tx2, ty2, tickPaint);

            if (i % 2 == 0 || i == 6 || i == count - 1) {
                float lx = cx + (float) Math.cos(rad) * (arcR + 10f * density);
                float ly = pivotY + (float) Math.sin(rad) * (arcR + 10f * density) + 2f * density;
                numPaint.setColor(TUBE_TICK_DB[i] >= 0f ? redInk : darkInk);
                canvas.drawText(TUBE_TICKS[i], lx, ly, numPaint);
            }
        }

        // SATURATION label
        labelPaint.setTextSize(7.2f * density);
        labelPaint.setColor(playing ? 0xBB2D1C0E : 0x66B08E62);
        canvas.drawText("SATURATION", cx, faceRect.bottom - 14f * density, labelPaint);

        // Glowing amber needle with soft glass shadow
        double nRad = Math.toRadians(startDeg + displayNorm * sweepTotal);
        float nLen = arcR + 2f * density;
        float nx = cx + (float) Math.cos(nRad) * nLen;
        float ny = pivotY + (float) Math.sin(nRad) * nLen;
        needleShadowPaint.setStrokeWidth(2.2f * density);
        canvas.drawLine(cx + 1.5f * density, pivotY, nx + 1.5f * density, ny + 1.5f * density, needleShadowPaint);

        needlePaint.setColor(playing ? 0xFFFFE5B8 : 0xFF6B5335);
        needlePaint.setStrokeWidth(1.9f * density);
        canvas.drawLine(cx, pivotY - 2f * density, nx, ny, needlePaint);

        // Top glass specular gloss reflection
        canvas.save();
        canvas.clipRect(faceRect.left, faceRect.top, faceRect.right, faceRect.top + faceRect.height() * 0.45f);
        facePaint.setShader(glassGlossShader);
        canvas.drawRoundRect(faceRect, innerCorner, innerCorner, facePaint);
        facePaint.setShader(null);
        canvas.restore();

        // Blue power pilot jewel centered under glass bezel
        float jx = w * 0.5f;
        float jy = (glassBottom + outerRect.bottom) * 0.5f;
        if (playing) {
            glowPaint.setColor(0x553B82F6);
            canvas.drawCircle(jx, jy, 8f * density, glowPaint);
        }
        jewelPaint.setColor(playing ? 0xFF60A5FA : 0xFF1E3A5F);
        canvas.drawCircle(jx, jy, 4.2f * density, jewelPaint);
        jewelPaint.setColor(playing ? 0xFFDBEAFE : 0xFF2D4B73);
        canvas.drawCircle(jx - 1.0f * density, jy - 1.0f * density, 1.5f * density, jewelPaint);
    }
}
