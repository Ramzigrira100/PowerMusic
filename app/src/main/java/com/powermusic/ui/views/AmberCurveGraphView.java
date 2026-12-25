package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.Nullable;

/**
 * 3D isometric frequency column analyzer & floating luminous EQ curve display.
 * Used by Amber Ember Console, Pulsar Vocal Studio, and ALA-101 Hybridization.
 *
 * Every extruded 3D bar, top cap, reflection, peak cap, and curve vertex is driven
 * strictly by real post-DSP spectrum bars and real EQ band gains — resting flat
 * cleanly when paused or silent.
 */
public class AmberCurveGraphView extends View {

    private static final int BAR_COUNT = 24;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint floorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint innerBevelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barFrontPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barSidePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barTopPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint reflPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint peakCapFrontPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint peakCapTopPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint curveGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint curveCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint nodeGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint nodeCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint eqPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF panelRect = new RectF();
    private final RectF innerRect = new RectF();
    private final Path curvePath = new Path();
    private final Path fillPath = new Path();
    private final Path eqPath = new Path();
    private final Path facePath = new Path();
    private final Path floorPath = new Path();
    private final Path sheenPath = new Path();

    private final float[] targetBars = new float[BAR_COUNT];
    private final float[] displayBars = new float[BAR_COUNT];
    private final float[] peakBars = new float[BAR_COUNT];
    private final float[] peakHoldFrames = new float[BAR_COUNT];
    private final float[] eqCurveDb = new float[BAR_COUNT];

    private boolean playing = false;
    private boolean hasEqCurve = false;
    private boolean externallyDriven60fps = false;
    private float density = 1f;

    // Default burnt-amber studio palette (overridable per console via setAccentPalette)
    private int colorPrimary = 0xFFFF6A1A;
    private int colorBright = 0xFFFFC15E;
    private int colorDeep = 0xFF7A2206;
    private int colorBorder = 0x66FF6A1A;

    private Shader bgShader;
    private Shader fillShader;
    private Shader barFrontShader;
    private Shader reflShader;
    private Shader floorShader;
    private Shader sheenShader;
    private int cachedW = -1;
    private int cachedH = -1;

    public AmberCurveGraphView(Context context) {
        super(context);
        init(context);
    }

    public AmberCurveGraphView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public AmberCurveGraphView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;

        bgPaint.setStyle(Paint.Style.FILL);
        floorPaint.setStyle(Paint.Style.FILL);

        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(1.25f * density);

        innerBevelPaint.setStyle(Paint.Style.STROKE);
        innerBevelPaint.setStrokeWidth(0.9f * density);
        innerBevelPaint.setColor(0x24FFFFFF);

        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(0.75f * density);
        gridPaint.setColor(0x1EFFFFFF);
        gridPaint.setPathEffect(new DashPathEffect(new float[]{2.5f * density, 3.5f * density}, 0f));

        barFrontPaint.setStyle(Paint.Style.FILL);
        barSidePaint.setStyle(Paint.Style.FILL);
        barTopPaint.setStyle(Paint.Style.FILL);
        barEdgePaint.setStyle(Paint.Style.STROKE);
        barEdgePaint.setStrokeWidth(Math.max(0.7f, 0.85f * density));

        reflPaint.setStyle(Paint.Style.FILL);
        peakCapFrontPaint.setStyle(Paint.Style.FILL);
        peakCapTopPaint.setStyle(Paint.Style.FILL);

        curveGlowPaint.setStyle(Paint.Style.STROKE);
        curveGlowPaint.setStrokeCap(Paint.Cap.ROUND);
        curveGlowPaint.setStrokeJoin(Paint.Join.ROUND);
        curveGlowPaint.setStrokeWidth(4.8f * density);

        curveCorePaint.setStyle(Paint.Style.STROKE);
        curveCorePaint.setStrokeCap(Paint.Cap.ROUND);
        curveCorePaint.setStrokeJoin(Paint.Join.ROUND);
        curveCorePaint.setStrokeWidth(1.75f * density);

        eqPaint.setStyle(Paint.Style.STROKE);
        eqPaint.setStrokeWidth(1.05f * density);
        eqPaint.setPathEffect(new DashPathEffect(new float[]{3.5f * density, 3f * density}, 0f));

        fillPaint.setStyle(Paint.Style.FILL);
        pipPaint.setStyle(Paint.Style.FILL);
        nodeGlowPaint.setStyle(Paint.Style.FILL);
        nodeCorePaint.setStyle(Paint.Style.FILL);
        sheenPaint.setStyle(Paint.Style.FILL);

        labelPaint.setTextSize(7.2f * density);
        labelPaint.setTypeface(Typeface.MONOSPACE);
        labelPaint.setColor(0xAA94A3B8);

        applyAccentPaints();
    }

    /** Optional per-skin 3D palette override (keeps amber default if not called). */
    public void setAccentPalette(int primary, int bright, int deep, int border) {
        if (this.colorPrimary == primary
                && this.colorBright == bright
                && this.colorDeep == deep
                && this.colorBorder == border) {
            return;
        }
        this.colorPrimary = primary;
        this.colorBright = bright;
        this.colorDeep = deep;
        this.colorBorder = border;
        applyAccentPaints();
        if (cachedW > 0 && cachedH > 0) {
            rebuildShaders(cachedW, cachedH);
        }
        invalidate();
    }

    private void applyAccentPaints() {
        borderPaint.setColor(colorBorder);
        barSidePaint.setColor(withAlpha(colorDeep, 232));
        barTopPaint.setColor(withAlpha(colorBright, 245));
        barEdgePaint.setColor(withAlpha(0xFFFFFFFF, 76));
        peakCapFrontPaint.setColor(withAlpha(colorBright, 245));
        peakCapTopPaint.setColor(0xF0FFFFFF);
        curveGlowPaint.setColor(withAlpha(colorPrimary, 66));
        curveCorePaint.setColor(withAlpha(colorBright, 225));
        eqPaint.setColor(withAlpha(colorBright, 118));
        pipPaint.setColor(withAlpha(colorPrimary, 215));
        nodeGlowPaint.setColor(withAlpha(colorPrimary, 115));
        nodeCorePaint.setColor(0xFFFFF4DC);
    }

    public void setPlaying(boolean playing) {
        if (this.playing == playing) return;
        this.playing = playing;
        if (!playing) {
            for (int i = 0; i < BAR_COUNT; i++) {
                targetBars[i] = 0f;
            }
        }
        invalidate();
    }

    public void setExternallyDriven60fps(boolean external) {
        this.externallyDriven60fps = external;
    }

    public void updateSpectrum(@Nullable float[] bars) {
        if (bars != null && bars.length > 0 && playing) {
            for (int i = 0; i < BAR_COUNT; i++) {
                int src = Math.min(bars.length - 1, (i * bars.length) / BAR_COUNT);
                float v = bars[src];
                targetBars[i] = Float.isFinite(v) ? Math.max(0f, Math.min(1f, v)) : 0f;
            }
        } else if (!playing) {
            for (int i = 0; i < BAR_COUNT; i++) targetBars[i] = 0f;
        }
        if (!externallyDriven60fps) {
            stepSmooth();
            invalidate();
        }
    }

    public void setEqBandsDb(@Nullable float[] gains10) {
        if (gains10 == null || gains10.length < 10) return;
        hasEqCurve = true;
        for (int i = 0; i < BAR_COUNT; i++) {
            float pos = (i / (float) (BAR_COUNT - 1)) * 9f;
            int i0 = Math.min(9, (int) Math.floor(pos));
            int i1 = Math.min(9, i0 + 1);
            float f = pos - i0;
            eqCurveDb[i] = gains10[i0] * (1f - f) + gains10[i1] * f;
        }
        invalidate();
    }

    public void stepUnifiedRenderFrame() {
        if (stepSmooth()) {
            invalidate();
        }
    }

    private boolean stepSmooth() {
        boolean changed = false;
        for (int i = 0; i < BAR_COUNT; i++) {
            float t = playing ? targetBars[i] : 0f;
            float rate = t > displayBars[i] ? 0.46f : 0.16f;
            float next = displayBars[i] + (t - displayBars[i]) * rate;
            if (next < 0.004f) next = 0f;
            if (Math.abs(next - displayBars[i]) > 0.0025f) {
                changed = true;
            }
            displayBars[i] = next;

            // Ballistic 3D floating peak cap
            if (next >= peakBars[i]) {
                peakBars[i] = next;
                peakHoldFrames[i] = 10f;
                if (next > 0.004f) changed = true;
            } else if (peakHoldFrames[i] > 0f) {
                peakHoldFrames[i] -= 1f;
                changed = true;
            } else if (peakBars[i] > 0f) {
                peakBars[i] = Math.max(next, peakBars[i] - 0.014f);
                if (peakBars[i] < 0.004f) peakBars[i] = 0f;
                changed = true;
            }
        }
        return changed;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        cachedW = w;
        cachedH = h;
        if (w <= 0 || h <= 0) return;
        rebuildShaders(w, h);
    }

    private void rebuildShaders(int w, int h) {
        float gy0 = 13f * density;
        float gy1 = h - 25f * density;
        float baseLineY = Math.max(gy0 + 20f * density, gy1);

        bgShader = new LinearGradient(
                0f, 0f, 0f, h,
                new int[]{0xFF141820, 0xFF0D1016, 0xFF080A0F},
                new float[]{0f, 0.58f, 1f},
                Shader.TileMode.CLAMP);

        barFrontShader = new LinearGradient(
                0f, gy0, 0f, baseLineY,
                new int[]{withAlpha(colorBright, 245), withAlpha(colorPrimary, 232), withAlpha(colorDeep, 220)},
                new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP);

        reflShader = new LinearGradient(
                0f, baseLineY, 0f, baseLineY + 12f * density,
                new int[]{withAlpha(colorPrimary, 88), withAlpha(colorPrimary, 0)},
                null,
                Shader.TileMode.CLAMP);

        floorShader = new LinearGradient(
                0f, baseLineY - 4f * density, 0f, h - 10f * density,
                new int[]{withAlpha(colorPrimary, 26), 0x10FFFFFF, 0x00000000},
                new float[]{0f, 0.38f, 1f},
                Shader.TileMode.CLAMP);

        fillShader = new LinearGradient(
                0f, gy0, 0f, baseLineY,
                new int[]{withAlpha(colorPrimary, 64), withAlpha(colorPrimary, 16), 0x00000000},
                new float[]{0f, 0.58f, 1f},
                Shader.TileMode.CLAMP);

        sheenShader = new LinearGradient(
                0f, 0f, w * 0.65f, h * 0.55f,
                new int[]{0x18FFFFFF, 0x06FFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.48f, 1f},
                Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        if (w != cachedW || h != cachedH || bgShader == null) {
            cachedW = w;
            cachedH = h;
            rebuildShaders(w, h);
        }

        float pad = 1.5f * density;
        float corner = 10f * density;
        panelRect.set(pad, pad, w - pad, h - pad);

        // 1. Recessed dark 3D glass chassis well
        bgPaint.setShader(bgShader);
        canvas.drawRoundRect(panelRect, corner, corner, bgPaint);

        // Subtle recessed inner bevel highlight
        innerRect.set(pad + 1.4f * density, pad + 1.4f * density, w - pad - 1.4f * density, h - pad - 1.4f * density);
        canvas.drawRoundRect(innerRect, corner - 1f * density, corner - 1f * density, innerBevelPaint);

        // Plot bounds leaving clean space on right/top for 3D extrusion & clean bottom axis footer
        float gx0 = 11f * density;
        float gx1 = w - 13f * density;
        float gy0 = 13f * density;
        float gy1 = h - 25f * density;
        float gw = Math.max(20f, gx1 - gx0);
        float gh = Math.max(24f, gy1 - gy0);
        float baseLineY = gy1;

        // 3D extrusion depth offset proportional to slot size
        float slotW = gw / BAR_COUNT;
        float barW = Math.max(2.2f * density, slotW * 0.60f);
        float depthX = Math.min(4.2f * density, Math.max(2.0f * density, slotW * 0.34f));
        float depthY = Math.min(4.6f * density, Math.max(2.1f * density, depthX * 0.92f));

        // 2. Perspective 3D studio stage floor apron
        floorPath.reset();
        floorPath.moveTo(gx0, baseLineY);
        floorPath.lineTo(gx1 + depthX, baseLineY);
        floorPath.lineTo(gx1 + depthX + 2f * density, Math.min(h - 13f * density, baseLineY + 12f * density));
        floorPath.lineTo(Math.max(4f * density, gx0 - 2f * density), Math.min(h - 13f * density, baseLineY + 12f * density));
        floorPath.close();
        floorPaint.setShader(floorShader);
        canvas.drawPath(floorPath, floorPaint);

        // 3. Back recessed crosshair grid (shifted back slightly by depthX/depthY for genuine 3D parallax)
        float backX0 = gx0 + depthX;
        float backX1 = gx1 + depthX;
        float backY0 = Math.max(4f * density, gy0 - depthY);
        float backY1 = baseLineY - depthY;
        for (int r = 0; r <= 3; r++) {
            float y = backY0 + (backY1 - backY0) * (r / 3f);
            canvas.drawLine(backX0, y, backX1, y, gridPaint);
        }
        for (int c = 0; c <= 4; c++) {
            float x = backX0 + (backX1 - backX0) * (c / 4f);
            canvas.drawLine(x, backY0, x, backY1, gridPaint);
            // Perspective floor depth guide connecting back grid to front baseline
            float fx = gx0 + gw * (c / 4f);
            canvas.drawLine(fx, baseLineY, x, backY1, gridPaint);
        }

        // 4. Optional subtle EQ response dashed overlay on the back plane
        if (hasEqCurve) {
            eqPath.reset();
            for (int i = 0; i < BAR_COUNT; i++) {
                float x = backX0 + (i / (float) (BAR_COUNT - 1)) * gw;
                float norm = Math.max(0f, Math.min(1f, (eqCurveDb[i] + 15f) / 30f));
                float y = backY1 - norm * (backY1 - backY0);
                if (i == 0) eqPath.moveTo(x, y);
                else eqPath.lineTo(x, y);
            }
            canvas.drawPath(eqPath, eqPaint);
        }

        // 5. Render 24 true 3D isometric extruded frequency columns (left-to-right painter's order)
        barFrontPaint.setShader(barFrontShader);
        reflPaint.setShader(reflShader);
        float maxBarH = gh * 0.88f;
        float minStub = 2.6f * density;
        int peakIdx = 0;
        float peakVal = 0f;

        for (int i = 0; i < BAR_COUNT; i++) {
            float v = displayBars[i];
            if (v > peakVal) {
                peakVal = v;
                peakIdx = i;
            }
            float bh = Math.max(minStub, v * maxBarH);
            float x0 = gx0 + i * slotW + (slotW - barW) * 0.5f;
            float x1 = x0 + barW;
            float yTop = baseLineY - bh;

            // 5a. Subtle mirror reflection under the glass floor
            if (v > 0.02f) {
                float rh = Math.min(11f * density, bh * 0.24f);
                canvas.drawRect(x0, baseLineY + 1f * density, x1, baseLineY + 1f * density + rh, reflPaint);
            }

            // 5b. Right 3D extruded depth side face
            facePath.reset();
            facePath.moveTo(x1, yTop);
            facePath.lineTo(x1 + depthX, yTop - depthY);
            facePath.lineTo(x1 + depthX, baseLineY - depthY);
            facePath.lineTo(x1, baseLineY);
            facePath.close();
            int sideAlpha = v > 0.02f ? 228 : 110;
            barSidePaint.setColor(withAlpha(darken(colorDeep, 0.72f), sideAlpha));
            canvas.drawPath(facePath, barSidePaint);

            // 5c. Front lit gradient face
            if (v > 0.02f) {
                canvas.drawRect(x0, yTop, x1, baseLineY, barFrontPaint);
            } else {
                barSidePaint.setColor(withAlpha(colorDeep, 130));
                canvas.drawRect(x0, yTop, x1, baseLineY, barSidePaint);
            }

            // 5d. Bright angled 3D top cap face
            facePath.reset();
            facePath.moveTo(x0, yTop);
            facePath.lineTo(x0 + depthX, yTop - depthY);
            facePath.lineTo(x1 + depthX, yTop - depthY);
            facePath.lineTo(x1, yTop);
            facePath.close();
            int topAlpha = v > 0.02f ? Math.min(255, Math.round(185 + v * 70)) : 120;
            barTopPaint.setColor(withAlpha(v > 0.72f ? lighten(colorBright, 0.35f) : colorBright, topAlpha));
            canvas.drawPath(facePath, barTopPaint);

            // 5e. Crisp specular edge along top-front lip & left highlight edge
            if (v > 0.04f) {
                canvas.drawLine(x0, yTop, x1, yTop, barEdgePaint);
                canvas.drawLine(x0, yTop, x0, baseLineY, barEdgePaint);
            }

            // 5f. Independent 3D floating ballistic peak cap
            float pv = peakBars[i];
            if (pv > v + 0.045f && pv > 0.06f) {
                float pCapY = baseLineY - pv * maxBarH - 2.0f * density;
                float pH = Math.max(1.8f * density, 2.2f * density);
                canvas.drawRect(x0, pCapY - pH, x1, pCapY, peakCapFrontPaint);
                facePath.reset();
                facePath.moveTo(x0, pCapY - pH);
                facePath.lineTo(x0 + depthX, pCapY - pH - depthY * 0.85f);
                facePath.lineTo(x1 + depthX, pCapY - pH - depthY * 0.85f);
                facePath.lineTo(x1, pCapY - pH);
                facePath.close();
                canvas.drawPath(facePath, peakCapTopPaint);
            }
        }

        // 6. Floating luminous contour curve over the 3D column crests (subtle glow ribbon)
        curvePath.reset();
        fillPath.reset();
        float prevX = gx0;
        float prevY = baseLineY;
        for (int i = 0; i < BAR_COUNT; i++) {
            float v = displayBars[i];
            float cx = gx0 + i * slotW + slotW * 0.5f;
            float cy = baseLineY - Math.max(minStub, v * maxBarH) - 1.0f * density;
            if (i == 0) {
                curvePath.moveTo(cx, cy);
                fillPath.moveTo(cx, baseLineY);
                fillPath.lineTo(cx, cy);
            } else {
                float midX = (prevX + cx) * 0.5f;
                curvePath.cubicTo(midX, prevY, midX, cy, cx, cy);
                fillPath.cubicTo(midX, prevY, midX, cy, cx, cy);
            }
            prevX = cx;
            prevY = cy;
        }
        fillPath.lineTo(gx0 + (BAR_COUNT - 1) * slotW + slotW * 0.5f, baseLineY);
        fillPath.close();

        if (peakVal > 0.02f) {
            fillPaint.setShader(fillShader);
            canvas.drawPath(fillPath, fillPaint);
            canvas.drawPath(curvePath, curveGlowPaint);
            canvas.drawPath(curvePath, curveCorePaint);

            // Glowing real spectral peak beacon above highest 3D column
            float px = gx0 + peakIdx * slotW + slotW * 0.5f + depthX * 0.4f;
            float py = baseLineY - peakVal * maxBarH - depthY * 0.6f;
            canvas.drawCircle(px, py, 6.8f * density, nodeGlowPaint);
            canvas.drawCircle(px, py, 2.5f * density, nodeCorePaint);
        }

        // 7. Diagonal subtle glass reflection sheen
        sheenPath.reset();
        sheenPath.moveTo(pad + 2f * density, pad + corner);
        sheenPath.lineTo(w * 0.62f, pad + 2f * density);
        sheenPath.lineTo(w * 0.24f, h * 0.52f);
        sheenPath.lineTo(pad + 2f * density, h * 0.36f);
        sheenPath.close();
        sheenPaint.setShader(sheenShader);
        canvas.drawPath(sheenPath, sheenPaint);

        // 8. Clean non-overlapping axis labels + 3 centered band energy pips (LOW | MID | HIGH)
        float labelY = h - 5.2f * density;
        labelPaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("60Hz", gx0, labelY, labelPaint);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("1kHz", (gx0 + gx1) * 0.5f, labelY, labelPaint);
        labelPaint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText("16kHz", gx1, labelY, labelPaint);

        // Pips placed cleanly inside dedicated open slots between labels (no overlap)
        float[] pipCenters = {
                gx0 + gw * 0.28f,
                gx0 + gw * 0.72f
        };
        for (int k = 0; k < 2; k++) {
            int s0 = k * 12;
            float avg = 0f;
            for (int j = s0; j < s0 + 12 && j < BAR_COUNT; j++) avg += displayBars[j];
            avg /= 12f;
            float pw = 22f * density;
            float filledW = Math.max(3f * density, avg * pw);
            float py = h - 8.2f * density;
            barSidePaint.setColor(0x28FFFFFF);
            canvas.drawRoundRect(pipCenters[k] - pw * 0.5f, py, pipCenters[k] + pw * 0.5f,
                    py + 2.6f * density, 1.3f * density, 1.3f * density, barSidePaint);
            canvas.drawRoundRect(pipCenters[k] - pw * 0.5f, py, pipCenters[k] - pw * 0.5f + filledW,
                    py + 2.6f * density, 1.3f * density, 1.3f * density, pipPaint);
        }

        // Outer neon hairline border
        canvas.drawRoundRect(panelRect, corner, corner, borderPaint);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
    }

    private static int darken(int color, float factor) {
        int r = Math.max(0, Math.round(Color.red(color) * factor));
        int g = Math.max(0, Math.round(Color.green(color) * factor));
        int b = Math.max(0, Math.round(Color.blue(color) * factor));
        return Color.rgb(r, g, b);
    }

    private static int lighten(int color, float factor) {
        int r = Math.min(255, Math.round(Color.red(color) + (255 - Color.red(color)) * factor));
        int g = Math.min(255, Math.round(Color.green(color) + (255 - Color.green(color)) * factor));
        int b = Math.min(255, Math.round(Color.blue(color) + (255 - Color.blue(color)) * factor));
        return Color.rgb(r, g, b);
    }
}
