package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * ALA-101 bottom-right Transfer | GR | Harmonics panel with 3D extruded bars,
 * recessed meter housing, and glowing soft-clip curve.
 *
 * Honesty: the GR Σ bar is the summed protection gain reduction
 * (compressor + sub/broadband protection stages), not the output
 * level drop and not limiter-only GR. The Transfer curve and the
 * H2..H5 Harmonics bars are an EST model derived from tube drive / limiter
 * ceiling / tube glow / multiband GR — they are NOT a measured transfer
 * function or measured harmonic spectrum, and are labelled "EST" on screen.
 * Before the first telemetry update nothing is drawn but "--" (no invented
 * default drive/ceiling curve).
 */
public class AlaTransferHarmonicsView extends View {

    private final float density;
    private boolean hasTelemetry = false;
    private float tubeDriveNorm = 0f;
    private float limiterCeilingDb = 0f;
    private float grDb = 0f;
    private boolean dynamicsValid = false;
    private float compNowDb, compAvgDb, compPeakDb, compRatioEst, limiterGrDb, saturationGrDb, mbMaxGrDb;
    private float h2 = 0f;
    private float h3 = 0f;
    private float h4 = 0f;
    private float h5 = 0f;

    private final Paint wellPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint curveGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint curvePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint curveFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sidePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint topPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path curvePath = new Path();
    private final Path curveFillPath = new Path();
    private final Path facePath = new Path();
    private final RectF wellRect = new RectF();
    private Shader fillShader;
    private int cachedH = -1;

    public AlaTransferHarmonicsView(Context context) {
        this(context, null);
    }

    public AlaTransferHarmonicsView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public AlaTransferHarmonicsView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;
        wellPaint.setColor(0x38050910);
        gridPaint.setColor(0x2864748B);
        gridPaint.setStrokeWidth(Math.max(0.8f, 0.9f * density));

        curveGlowPaint.setColor(0x4456C9E0);
        curveGlowPaint.setStyle(Paint.Style.STROKE);
        curveGlowPaint.setStrokeCap(Paint.Cap.ROUND);
        curveGlowPaint.setStrokeJoin(Paint.Join.ROUND);
        curveGlowPaint.setStrokeWidth(Math.max(3.6f, 4.6f * density));

        curvePaint.setColor(0xFF7BE8F8);
        curvePaint.setStyle(Paint.Style.STROKE);
        curvePaint.setStrokeCap(Paint.Cap.ROUND);
        curvePaint.setStrokeJoin(Paint.Join.ROUND);
        curvePaint.setStrokeWidth(Math.max(1.5f, 1.9f * density));

        curveFillPaint.setStyle(Paint.Style.FILL);
        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStrokeWidth(Math.max(0.7f, 0.8f * density));
        edgePaint.setColor(0x58FFFFFF);

        textPaint.setTextSize(7.8f * density);
        textPaint.setColor(0xFF94A3B8);
        textPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void updateTelemetry(float tubeDrivePct, float ceilingDb, float totalGrDb,
                                float tubeGlow, float mbLowGr, float mbMidGr, float mbHighGr,
                                boolean dynamicsValid, float compNowDb, float compAvgDb,
                                float compPeakDb, float compRatioEst, float limiterGrDb,
                                float saturationGrDb) {
        this.dynamicsValid = dynamicsValid;
        this.compNowDb = compNowDb; this.compAvgDb = compAvgDb; this.compPeakDb = compPeakDb;
        this.compRatioEst = compRatioEst; this.limiterGrDb = limiterGrDb;
        this.saturationGrDb = saturationGrDb;
        this.mbMaxGrDb = Math.max(mbLowGr, Math.max(mbMidGr, mbHighGr));
        this.hasTelemetry = true;
        this.tubeDriveNorm = Math.max(0f, Math.min(1f, tubeDrivePct / 100f));
        this.limiterCeilingDb = Math.max(-12f, Math.min(0f, ceilingDb));
        this.grDb = Math.max(0f, Math.min(18f, totalGrDb));
        float tg = Math.max(0f, Math.min(1f, tubeGlow));
        this.h2 += (Math.min(1f, tg * 0.85f + Math.min(0.45f, mbLowGr * 0.08f)) - this.h2) * 0.25f;
        this.h3 += (Math.min(1f, tg * 0.60f + Math.min(0.65f, mbMidGr * 0.12f)) - this.h3) * 0.25f;
        this.h4 += (Math.min(1f, tg * 0.40f + Math.min(0.55f, mbHighGr * 0.10f)) - this.h4) * 0.25f;
        this.h5 += (Math.min(1f, this.grDb / 14f) - this.h5) * 0.25f;
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float pad = 6f * density;
        float top = 14f * density;
        float bot = h - 30f * density;
        float plotH = Math.max(24f * density, bot - top);

        if (cachedH != (int) h || fillShader == null) {
            cachedH = (int) h;
            fillShader = new LinearGradient(0f, top, 0f, bot, 0x4456C9E0, 0x0056C9E0, Shader.TileMode.CLAMP);
        }

        float transW = (w - pad * 4f) * 0.49f;
        float grW = Math.max(12f * density, (w - pad * 4f) * 0.10f);
        float harmX = pad * 3f + transW + grW;
        float harmW = Math.max(24f * density, w - harmX - pad - 3f * density);

        // Headers (EST = modelled, not measured)
        canvas.drawText("Transfer EST", pad + transW * 0.5f, 10f * density, textPaint);
        canvas.drawText("GRΣ", pad * 2f + transW + grW * 0.5f, 10f * density, textPaint);
        canvas.drawText("Harmonics EST", harmX + harmW * 0.5f, 10f * density, textPaint);
        if (!hasTelemetry) {
            canvas.drawText("--", pad + transW * 0.5f, top + plotH * 0.55f, textPaint);
            canvas.drawText("--", harmX + harmW * 0.5f, top + plotH * 0.55f, textPaint);
            return;
        }

        // Subtle recessed 3D sub-wells
        wellRect.set(pad, top, pad + transW, bot);
        canvas.drawRoundRect(wellRect, 3f * density, 3f * density, wellPaint);
        wellRect.set(harmX - 2f * density, top, harmX + harmW + 3f * density, bot);
        canvas.drawRoundRect(wellRect, 3f * density, 3f * density, wellPaint);

        // Grid lines
        for (int i = 0; i <= 4; i++) {
            float gy = top + plotH * (i / 4f);
            canvas.drawLine(pad, gy, pad + transW, gy, gridPaint);
            canvas.drawLine(harmX, gy, harmX + harmW, gy, gridPaint);
        }
        float grX = pad * 2f + transW;
        canvas.drawLine(grX - pad * 0.5f, top, grX - pad * 0.5f, bot, gridPaint);
        canvas.drawLine(harmX - pad * 0.5f, top, harmX - pad * 0.5f, bot, gridPaint);

        // Glowing Transfer soft-clip curve + vertical shadow fill
        float driveGain = 1.0f + tubeDriveNorm * 2.8f;
        float ceilScale = 0.55f + 0.45f * ((limiterCeilingDb + 12f) / 12f);
        curvePath.reset();
        curveFillPath.reset();
        int steps = 32;
        for (int i = 0; i <= steps; i++) {
            float nx = (i / (float) steps) * 2f - 1f;
            float ny = (float) Math.tanh(nx * driveGain) * ceilScale;
            float px = pad + (i / (float) steps) * transW;
            float py = top + (1f - (ny * 0.5f + 0.5f)) * plotH;
            if (i == 0) {
                curvePath.moveTo(px, py);
                curveFillPath.moveTo(px, bot);
                curveFillPath.lineTo(px, py);
            } else {
                curvePath.lineTo(px, py);
                curveFillPath.lineTo(px, py);
            }
        }
        curveFillPath.lineTo(pad + transW, bot);
        curveFillPath.close();
        curveFillPaint.setShader(fillShader);
        canvas.drawPath(curveFillPath, curveFillPaint);
        canvas.drawPath(curvePath, curveGlowPaint);
        canvas.drawPath(curvePath, curvePaint);

        // Recessed 3D GR vertical bar (drops from top down like hardware gain reduction)
        wellRect.set(grX, top, grX + grW, bot);
        barPaint.setColor(0x38050910);
        canvas.drawRoundRect(wellRect, 2.5f * density, 2.5f * density, barPaint);
        float grFrac = Math.min(1f, grDb / 14f);
        if (grFrac > 0.01f) {
            int gCol = grDb > 6f ? 0xFFEF4444 : 0xFFE9C455;
            float gBot = top + plotH * grFrac;
            barPaint.setColor(gCol);
            canvas.drawRoundRect(grX + 1f * density, top + 1f * density, grX + grW - 1f * density, gBot,
                    2f * density, 2f * density, barPaint);
            // Specular center glass highlight strip
            barPaint.setColor(0x55FFFFFF);
            canvas.drawRect(grX + 2f * density, top + 1f * density, grX + grW * 0.42f, gBot, barPaint);
        }

        // 3D Extruded H2..H5 Harmonic Columns
        float[] vals = {h2, h3, h4, h5};
        int[] cols = {0xFF38BDF8, 0xFFE9C455, 0xFF38BDF8, 0xFF56C9E0};
        String[] names = {"H2", "H3", "H4", "H5"};
        float slotW = harmW / 4f;
        float bw = Math.max(5f * density, slotW * 0.56f);
        float dx = Math.min(3.5f * density, Math.max(2f * density, slotW * 0.24f));
        float dy = dx * 0.85f;
        float maxBarH = Math.max(12f, plotH - dy - 2f * density);

        for (int i = 0; i < 4; i++) {
            float bx0 = harmX + i * slotW + (slotW - bw - dx * 0.5f) * 0.5f;
            float bx1 = bx0 + bw;
            float bh = Math.max(3f * density, vals[i] * maxBarH);
            float yTop = bot - bh;
            int base = cols[i];

            // Right 3D side wall
            facePath.reset();
            facePath.moveTo(bx1, yTop);
            facePath.lineTo(bx1 + dx, yTop - dy);
            facePath.lineTo(bx1 + dx, bot - dy);
            facePath.lineTo(bx1, bot);
            facePath.close();
            sidePaint.setColor(darken(base, 0.42f));
            canvas.drawPath(facePath, sidePaint);

            // Front face
            barPaint.setColor(base);
            canvas.drawRect(bx0, yTop, bx1, bot, barPaint);

            // Top angled cap
            facePath.reset();
            facePath.moveTo(bx0, yTop);
            facePath.lineTo(bx0 + dx, yTop - dy);
            facePath.lineTo(bx1 + dx, yTop - dy);
            facePath.lineTo(bx1, yTop);
            facePath.close();
            topPaint.setColor(lighten(base, 0.46f));
            canvas.drawPath(facePath, topPaint);

            // Specular edge
            if (vals[i] > 0.04f) {
                canvas.drawLine(bx0, yTop, bx0, bot, edgePaint);
            }
            canvas.drawText(names[i], bx0 + bw * 0.5f, bot + 9f * density, textPaint);
        }
        drawCompressionReadout(canvas, w, h);
    }

    private void drawCompressionReadout(Canvas canvas, float w, float h) {
        String line1, line2;
        if (!dynamicsValid) {
            line1 = "COMP GR --  AVG --  PK --  RATIO --";
            line2 = "MB --  LIM --  SAT --";
        } else {
            line1 = String.format(java.util.Locale.US,
                    "COMP -%.1f  AVG -%.1f  PK -%.1f dB  %s",
                    compNowDb, compAvgDb, compPeakDb,
                    Float.isFinite(compRatioEst)
                            ? String.format(java.util.Locale.US, "%.1f:1 EST", compRatioEst) : "--:1");
            line2 = String.format(java.util.Locale.US, "MB -%.1f  LIM -%.1f  SAT %s dB",
                    mbMaxGrDb, limiterGrDb,
                    Float.isFinite(saturationGrDb)
                            ? String.format(java.util.Locale.US, "-%.1f", saturationGrDb) : "--");
        }
        float oldSize = textPaint.getTextSize();
        int oldColor = textPaint.getColor();
        textPaint.setColor(0xFFE2E8F0);
        textPaint.setTextSize(7.2f * density);
        float maxW = w - 8f * density;
        float tw = Math.max(textPaint.measureText(line1), textPaint.measureText(line2));
        if (tw > maxW) textPaint.setTextSize(7.2f * density * maxW / tw);
        canvas.drawText(line1, w * 0.5f, h - 17f * density, textPaint);
        textPaint.setColor(0xFF94A3B8);
        canvas.drawText(line2, w * 0.5f, h - 6f * density, textPaint);
        textPaint.setTextSize(oldSize);
        textPaint.setColor(oldColor);
    }

    private static int darken(int c, float factor) {
        return Color.rgb(
                Math.max(0, Math.round(Color.red(c) * factor)),
                Math.max(0, Math.round(Color.green(c) * factor)),
                Math.max(0, Math.round(Color.blue(c) * factor))
        );
    }

    private static int lighten(int c, float factor) {
        return Color.rgb(
                Math.min(255, Math.round(Color.red(c) + (255 - Color.red(c)) * factor)),
                Math.min(255, Math.round(Color.green(c) + (255 - Color.green(c)) * factor)),
                Math.min(255, Math.round(Color.blue(c) + (255 - Color.blue(c)) * factor))
        );
    }
}
