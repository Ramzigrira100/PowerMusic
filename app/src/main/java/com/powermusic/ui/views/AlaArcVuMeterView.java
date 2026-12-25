package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.Locale;

/**
 * Symmetrical curved arc VU meter faithfully matching ALA-101 Hybridization with
 * 3D recessed dial depth, curved glass sheen, needle drop shadow, and real dual dB readouts.
 */
public class AlaArcVuMeterView extends View {

    private static final float MIN_DB = -36f;
    private static final float MAX_DB = 0f;
    private static final String[] LABELS = {"-36", "-30", "-24", "-18", "-12", "-6", "0"};

    private final float density;
    private String caption = "RMS IN";
    private float targetNorm = 0f;
    private float smoothNorm = 0f;
    private float peakHoldDb = -96f;
    private float liveDb = -96f;
    private boolean signalActive = false;
    private long lastPeakMs = 0L;

    private final Paint wellPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint needleShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint needlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint needleGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint readoutPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint captionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();
    private final RectF wellRect = new RectF();
    private float cachedW = -1f;
    private int cachedRmsTenths = Integer.MIN_VALUE;
    private String cachedRmsStr = "--.- dB";
    private int cachedPeakTenths = Integer.MIN_VALUE;
    private String cachedPeakStr = "--.- dB";
    private float cachedH = -1f;

    public AlaArcVuMeterView(Context context) {
        this(context, null);
    }

    public AlaArcVuMeterView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public AlaArcVuMeterView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;

        wellPaint.setStyle(Paint.Style.FILL);
        arcTrackPaint.setStyle(Paint.Style.STROKE);
        arcTrackPaint.setStrokeCap(Paint.Cap.ROUND);
        arcTrackPaint.setColor(0x38000000);
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeCap(Paint.Cap.ROUND);
        needleShadowPaint.setStyle(Paint.Style.STROKE);
        needleShadowPaint.setStrokeCap(Paint.Cap.ROUND);
        needleShadowPaint.setColor(0x66000000);
        needleShadowPaint.setStrokeWidth(2.6f * density);
        needlePaint.setStyle(Paint.Style.STROKE);
        needlePaint.setStrokeCap(Paint.Cap.ROUND);
        needleGlowPaint.setStyle(Paint.Style.STROKE);
        needleGlowPaint.setStrokeCap(Paint.Cap.ROUND);
        sheenPaint.setStyle(Paint.Style.STROKE);
        sheenPaint.setStrokeCap(Paint.Cap.ROUND);
        sheenPaint.setColor(0x28FFFFFF);
        sheenPaint.setStrokeWidth(1.5f * density);

        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setTextSize(8.2f * density);
        readoutPaint.setTextAlign(Paint.Align.CENTER);
        readoutPaint.setTextSize(9.5f * density);
        readoutPaint.setFakeBoldText(true);
        captionPaint.setTextAlign(Paint.Align.CENTER);
        captionPaint.setTextSize(8.5f * density);
        captionPaint.setColor(0xFF94A3B8);
    }

    public void setCaption(String caption) {
        this.caption = caption != null ? caption : "";
        invalidate();
    }

    public void updateDb(float rmsDb, boolean active) {
        this.signalActive = active && Float.isFinite(rmsDb) && rmsDb > -72f;
        this.liveDb = this.signalActive ? rmsDb : -96f;
        if (this.signalActive) {
            float norm = (rmsDb - MIN_DB) / (MAX_DB - MIN_DB);
            targetNorm = Math.max(0f, Math.min(1f, norm));
            long now = System.currentTimeMillis();
            if (rmsDb >= peakHoldDb || now - lastPeakMs > 1800L) {
                peakHoldDb = rmsDb;
                lastPeakMs = now;
            }
        } else {
            targetNorm = 0f;
            if (System.currentTimeMillis() - lastPeakMs > 2200L) {
                peakHoldDb = -96f;
            }
        }
        float alpha = targetNorm > smoothNorm ? 0.42f : 0.14f;
        smoothNorm += (targetNorm - smoothNorm) * alpha;
        invalidate();
    }

    private void drawPilotLamp(Canvas canvas, float x, float y, int col,
                               boolean on, String label) {
        needleGlowPaint.setStyle(Paint.Style.FILL);
        if (on) {
            needleGlowPaint.setColor((col & 0x00FFFFFF) | 0x4D000000);
            canvas.drawCircle(x, y, 5.6f * density, needleGlowPaint);
            needleGlowPaint.setColor(col);
            canvas.drawCircle(x, y, 2.7f * density, needleGlowPaint);
            needleGlowPaint.setColor(0xCCFFFFFF);
            canvas.drawCircle(x - 0.8f * density, y - 0.8f * density,
                    0.9f * density, needleGlowPaint);
        } else {
            needleGlowPaint.setColor((col & 0x00FFFFFF) | 0x26000000);
            canvas.drawCircle(x, y, 2.7f * density, needleGlowPaint);
        }
        needleGlowPaint.setStyle(Paint.Style.STROKE);
        labelPaint.setTextSize(6.8f * density);
        labelPaint.setColor(on ? 0xFFE2E8F0 : 0xFF64748B);
        canvas.drawText(label, x, y - 6.5f * density, labelPaint);
        labelPaint.setTextSize(8.2f * density);
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float cx = w * 0.5f;
        float arcR = Math.min(w * 0.54f, h * 0.90f);
        float pivotY = h - 13f * density + arcR * 0.34f;
        arcRect.set(cx - arcR, pivotY - arcR, cx + arcR, pivotY + arcR);

        if (Math.abs(w - cachedW) > 1f || Math.abs(h - cachedH) > 1f) {
            arcPaint.setShader(new LinearGradient(
                    cx - arcR * 0.85f, pivotY, cx + arcR * 0.85f, pivotY,
                    new int[]{0xFF38BDF8, 0xFF47C5D6, 0xFFE9C455, 0xFFE0524C},
                    new float[]{0f, 0.45f, 0.72f, 1f},
                    Shader.TileMode.CLAMP));
            wellPaint.setShader(new RadialGradient(
                    cx, h * 0.65f, Math.max(w * 0.6f, h * 0.9f),
                    new int[]{0x2856C9E0, 0x100E1622, 0x00000000},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP));
            cachedW = w;
            cachedH = h;
        }

        // Subtle recessed 3D dome glow behind dial
        wellRect.set(2f * density, 2f * density, w - 2f * density, h - 2f * density);
        canvas.drawRoundRect(wellRect, 6f * density, 6f * density, wellPaint);

        // Top dual real numeric readouts (RMS + Peak Hold)
        int rmsTenths = signalActive ? Math.round(liveDb * 10f) : Integer.MAX_VALUE;
        if (rmsTenths != cachedRmsTenths) {
            cachedRmsTenths = rmsTenths;
            cachedRmsStr = signalActive
                    ? String.format(Locale.US, "%.1f dB", rmsTenths / 10f) : "--.- dB";
        }
        int peakTenths = peakHoldDb > -72f ? Math.round(peakHoldDb * 10f) : Integer.MAX_VALUE;
        if (peakTenths != cachedPeakTenths) {
            cachedPeakTenths = peakTenths;
            cachedPeakStr = peakHoldDb > -72f
                    ? String.format(Locale.US, "%.1f dB", peakTenths / 10f) : "--.- dB";
        }
        String rmsStr = cachedRmsStr;
        String pkStr = cachedPeakStr;
        readoutPaint.setColor(0xFFCFD8E3);
        canvas.drawText(rmsStr, cx - w * 0.22f, 10.5f * density, readoutPaint);
        readoutPaint.setColor(peakHoldDb > -3f ? 0xFFF87171 : 0xFFE9C455);
        canvas.drawText(pkStr, cx + w * 0.22f, 10.5f * density, readoutPaint);

        // Recessed shadow groove under curved scale
        float startDeg = -130f;
        float sweepDeg = 80f;
        arcTrackPaint.setStrokeWidth(4.8f * density);
        canvas.drawArc(arcRect, startDeg, sweepDeg, false, arcTrackPaint);

        // Backlit scale: dim unlit arc, lit portion up to the real level
        // with a phosphor glow underlay (studio meter illumination).
        arcPaint.setStrokeWidth(Math.max(1.5f, 2.4f * density));
        arcPaint.setAlpha(70);
        canvas.drawArc(arcRect, startDeg, sweepDeg, false, arcPaint);
        arcPaint.setAlpha(255);
        if (signalActive && smoothNorm > 0.01f) {
            needleGlowPaint.setStrokeWidth(6.5f * density);
            int gCol = smoothNorm > 0.78f ? 0xFFE0524C
                    : (smoothNorm > 0.50f ? 0xFFE9C455 : 0xFF38BDF8);
            needleGlowPaint.setColor((gCol & 0x00FFFFFF) | 0x40000000);
            canvas.drawArc(arcRect, startDeg, sweepDeg * smoothNorm, false, needleGlowPaint);
            canvas.drawArc(arcRect, startDeg, sweepDeg * smoothNorm, false, arcPaint);
        }

        // Subtle curved top glass reflection arc
        float sr = arcR + 6f * density;
        arcRect.set(cx - sr, pivotY - sr, cx + sr, pivotY + sr);
        canvas.drawArc(arcRect, startDeg + 6f, sweepDeg * 0.44f, false, sheenPaint);
        arcRect.set(cx - arcR, pivotY - arcR, cx + arcR, pivotY + arcR);

        // Major & minor ticks + labels
        for (int i = 0; i <= 24; i++) {
            float t = i / 24f;
            float deg = startDeg + t * sweepDeg;
            double rad = Math.toRadians(deg);
            boolean major = (i % 4 == 0);
            int col = t > 0.78f ? 0xFFE0524C : (t > 0.50f ? 0xFFE9C455 : 0xFF56C9E0);
            boolean passed = signalActive && t <= smoothNorm;
            tickPaint.setColor(passed ? col
                    : (major ? ((col & 0x00FFFFFF) | 0x66000000)
                             : ((col & 0x00FFFFFF) | 0x38000000)));
            tickPaint.setStrokeWidth((major ? 1.5f : 0.9f) * density);
            float rIn = arcR - (major ? 5.5f : 3.0f) * density;
            float rOut = arcR + (major ? 3.5f : 1.0f) * density;
            canvas.drawLine(
                    cx + (float) Math.cos(rad) * rIn,
                    pivotY + (float) Math.sin(rad) * rIn,
                    cx + (float) Math.cos(rad) * rOut,
                    pivotY + (float) Math.sin(rad) * rOut,
                    tickPaint);

            if (major) {
                int idx = i / 4;
                if (idx < LABELS.length) {
                    boolean labelLit = signalActive && t <= smoothNorm;
                    labelPaint.setColor(labelLit
                            ? (idx >= 5 ? 0xFFFFB4B4 : 0xFFF1F5F9)
                            : (idx >= 5 ? 0x88FCA5A5 : 0x88CBD5E1));
                    float lr = arcR + 11.5f * density;
                    canvas.drawText(
                            LABELS[idx],
                            cx + (float) Math.cos(rad) * lr,
                            pivotY + (float) Math.sin(rad) * lr + 2.5f * density,
                            labelPaint);
                }
            }
        }

        // Moving ballistic needle with realistic 3D drop shadow
        float nDeg = startDeg + smoothNorm * sweepDeg;
        double nRad = Math.toRadians(nDeg);
        float tipX = cx + (float) Math.cos(nRad) * (arcR + 1.5f * density);
        float tipY = pivotY + (float) Math.sin(nRad) * (arcR + 1.5f * density);
        float baseR = Math.max(4f, arcR - 26f * density);
        float bx = cx + (float) Math.cos(nRad) * baseR;
        float by = pivotY + (float) Math.sin(nRad) * baseR;
        int nCol = smoothNorm > 0.78f ? 0xFFF87171 : (smoothNorm > 0.50f ? 0xFFFDE047 : 0xFFE2E8F0);
        canvas.drawLine(bx + 1.5f * density, by + 2.2f * density, tipX + 1.5f * density, tipY + 2.2f * density, needleShadowPaint);
        needleGlowPaint.setStrokeWidth(4.2f * density);
        needleGlowPaint.setColor((nCol & 0x00FFFFFF) | 0x48000000);
        canvas.drawLine(bx, by, tipX, tipY, needleGlowPaint);
        needlePaint.setStrokeWidth(1.9f * density);
        needlePaint.setColor(nCol);
        canvas.drawLine(bx, by, tipX, tipY, needlePaint);

        // Peak-hold marker lamp on the scale at the held peak position
        if (peakHoldDb > -72f) {
            float pkNorm = Math.max(0f, Math.min(1f, (peakHoldDb - MIN_DB) / (MAX_DB - MIN_DB)));
            double pkRad = Math.toRadians(startDeg + pkNorm * sweepDeg);
            float pkX = cx + (float) Math.cos(pkRad) * arcR;
            float pkY = pivotY + (float) Math.sin(pkRad) * arcR;
            int pkCol = peakHoldDb > -3f ? 0xFFFF3B30
                    : (peakHoldDb > -12f ? 0xFFE9C455 : 0xFF38BDF8);
            needleGlowPaint.setStyle(Paint.Style.FILL);
            needleGlowPaint.setColor((pkCol & 0x00FFFFFF) | 0x55000000);
            canvas.drawCircle(pkX, pkY, 4.4f * density, needleGlowPaint);
            needleGlowPaint.setColor(0xFFFFFFFF);
            canvas.drawCircle(pkX, pkY, 1.6f * density, needleGlowPaint);
            needleGlowPaint.setStyle(Paint.Style.STROKE);
        }

        // Studio pilot lamps: SIG (signal present) and CLIP (peak > -3 dB),
        // driven only by the measured level; dark when not true.
        drawPilotLamp(canvas, 10f * density, h - 6f * density,
                0xFF4ADE80, signalActive, "SIG");
        drawPilotLamp(canvas, w - 10f * density, h - 6f * density,
                0xFFFF3B30, peakHoldDb > -3f, "CLIP");

        // Bottom caption
        captionPaint.setColor(signalActive ? 0xFFCBD5E1 : 0xFF64748B);
        canvas.drawText(caption, cx, h - 2.5f * density, captionPaint);
    }
}
