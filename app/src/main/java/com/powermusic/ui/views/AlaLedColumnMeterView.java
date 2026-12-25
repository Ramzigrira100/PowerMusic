package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Locale;

/**
 * Dual vertical stacked 3D LED column meter (IN / OUT) matching ALA-101 center bridge:
 * recessed glass housing channels, beveled 3D LED bars with specular top edge & phosphor bloom.
 */
public class AlaLedColumnMeterView extends View {

    private static final int SEGMENTS = 24;
    private static final float MIN_DB = -48f;

    private final float density;
    private float inNorm = 0f;
    private float outNorm = 0f;
    private float inPeakNorm = 0f;
    private float outPeakNorm = 0f;
    private float inDb = -96f;
    private float outDb = -96f;
    private boolean active = false;

    private final Paint channelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint segPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint capPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private int cachedInTenths = Integer.MIN_VALUE;
    private String cachedInStr = "--";
    private int cachedOutTenths = Integer.MIN_VALUE;
    private String cachedOutStr = "--";

    public AlaLedColumnMeterView(Context context) {
        this(context, null);
    }

    public AlaLedColumnMeterView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public AlaLedColumnMeterView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;
        channelPaint.setColor(0x5504080E);
        glossPaint.setColor(0x66FFFFFF);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(8.2f * density);
        textPaint.setFakeBoldText(true);
        capPaint.setTextAlign(Paint.Align.CENTER);
        capPaint.setTextSize(8f * density);
        capPaint.setColor(0xFF94A3B8);
    }

    public void updateLevels(float inRmsDb, float outRmsDb, boolean signalActive) {
        this.active = signalActive;
        this.inDb = signalActive && Float.isFinite(inRmsDb) ? inRmsDb : -96f;
        this.outDb = signalActive && Float.isFinite(outRmsDb) ? outRmsDb : -96f;
        float tIn = signalActive ? Math.max(0f, Math.min(1f, (inRmsDb - MIN_DB) / -MIN_DB)) : 0f;
        float tOut = signalActive ? Math.max(0f, Math.min(1f, (outRmsDb - MIN_DB) / -MIN_DB)) : 0f;
        inNorm += (tIn - inNorm) * (tIn > inNorm ? 0.48f : 0.16f);
        outNorm += (tOut - outNorm) * (tOut > outNorm ? 0.48f : 0.16f);
        inPeakNorm = Math.max(inNorm, inPeakNorm - 0.012f);
        outPeakNorm = Math.max(outNorm, outPeakNorm - 0.012f);
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float topPad = 14f * density;
        float botPad = 14f * density;
        float colH = Math.max(24f * density, h - topPad - botPad);
        float gap = 5f * density;
        float colW = Math.max(10f * density, (w - gap * 3f) * 0.5f);
        float xIn = gap;
        float xOut = gap * 2f + colW;

        // Recessed 3D housing wells
        rect.set(xIn - 1.5f * density, topPad - 1.5f * density, xIn + colW + 1.5f * density, topPad + colH + 1.5f * density);
        canvas.drawRoundRect(rect, 3f * density, 3f * density, channelPaint);
        rect.set(xOut - 1.5f * density, topPad - 1.5f * density, xOut + colW + 1.5f * density, topPad + colH + 1.5f * density);
        canvas.drawRoundRect(rect, 3f * density, 3f * density, channelPaint);

        int inTenths = active && inDb > -72f ? Math.round(inDb * 10f) : Integer.MAX_VALUE;
        if (inTenths != cachedInTenths) {
            cachedInTenths = inTenths;
            cachedInStr = inTenths != Integer.MAX_VALUE
                    ? String.format(Locale.US, "%.1f", inTenths / 10f) : "--";
        }
        int outTenths = active && outDb > -72f ? Math.round(outDb * 10f) : Integer.MAX_VALUE;
        if (outTenths != cachedOutTenths) {
            cachedOutTenths = outTenths;
            cachedOutStr = outTenths != Integer.MAX_VALUE
                    ? String.format(Locale.US, "%.1f", outTenths / 10f) : "--";
        }
        textPaint.setColor(0xFFE9C455);
        canvas.drawText(cachedInStr, xIn + colW * 0.5f, 9.5f * density, textPaint);
        textPaint.setColor(outDb > -2.5f ? 0xFFF87171 : 0xFF56C9E0);
        canvas.drawText(cachedOutStr, xOut + colW * 0.5f, 9.5f * density, textPaint);

        float segGap = 1.4f * density;
        float segH = Math.max(1.2f * density, (colH - segGap * (SEGMENTS - 1)) / SEGMENTS);
        for (int s = 0; s < SEGMENTS; s++) {
            float frac = (float) s / (SEGMENTS - 1);
            float y = topPad + colH - (s + 1) * segH - s * segGap;
            int litColor = frac > 0.79f ? 0xFFFF3B30 : (frac > 0.52f ? 0xFFFACC15
                    : (frac > 0.30f ? 0xFF4ADE80 : 0xFF38BDF8));
            // Unlit segments keep their coloured LED lens, faintly visible
            int dimColor = (litColor & 0x00FFFFFF) | 0x1C000000;

            boolean inLit = frac <= inNorm && inNorm > 0.02f;
            boolean inPk = Math.abs(frac - inPeakNorm) < (1f / SEGMENTS) && inPeakNorm > 0.05f;
            boolean inTop = inLit && frac + 1f / SEGMENTS > inNorm;
            drawLedSeg(canvas, xIn, y, colW, segH, (inLit || inPk), litColor, dimColor, inTop || inPk);

            boolean outLit = frac <= outNorm && outNorm > 0.02f;
            boolean outPk = Math.abs(frac - outPeakNorm) < (1f / SEGMENTS) && outPeakNorm > 0.05f;
            boolean outTop = outLit && frac + 1f / SEGMENTS > outNorm;
            drawLedSeg(canvas, xOut, y, colW, segH, (outLit || outPk), litColor, dimColor, outTop || outPk);
        }

        capPaint.setColor(active ? 0xFFFACC15 : 0xFF64748B);
        canvas.drawText("IN", xIn + colW * 0.5f, h - 2.5f * density, capPaint);
        capPaint.setColor(active ? (outDb > -2.5f ? 0xFFFF6B61 : 0xFF7DD3FC) : 0xFF64748B);
        canvas.drawText("OUT", xOut + colW * 0.5f, h - 2.5f * density, capPaint);
    }

    private void drawLedSeg(Canvas canvas, float x, float y, float w, float h,
                            boolean lit, int litColor, int dimColor, boolean hot) {
        if (lit) {
            // Phosphor bloom, strongest on the topmost / peak segment
            glowPaint.setColor((litColor & 0x00FFFFFF) | (hot ? 0x5C000000 : 0x30000000));
            float spread = hot ? 2.2f : 1.0f;
            canvas.drawRect(x - spread * density, y - spread * 0.7f * density,
                    x + w + spread * density, y + h + spread * 0.7f * density, glowPaint);
            segPaint.setColor(litColor);
            canvas.drawRect(x, y, x + w, y + h, segPaint);
            if (hot) {
                // White-hot core on the leading segment, like a driven LED
                segPaint.setColor(0xB3FFFFFF);
                canvas.drawRect(x + w * 0.18f, y + h * 0.22f, x + w * 0.82f, y + h * 0.78f, segPaint);
            }
            // Crisp 3D top specular highlight strip
            canvas.drawRect(x, y, x + w, y + Math.max(0.7f, h * 0.34f), glossPaint);
        } else {
            segPaint.setColor(dimColor);
            canvas.drawRect(x, y, x + w, y + h, segPaint);
        }
    }
}
