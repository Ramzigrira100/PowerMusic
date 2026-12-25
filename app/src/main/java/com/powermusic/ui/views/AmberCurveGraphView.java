package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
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
 * Voxel Waterfall frequency graph (approved design v3).
 * Real post-DSP FFT bars are pushed into a rolling history; each past row
 * recedes in perspective as 3D voxel columns (front + lighter top + darker
 * side), coloured by level: cyan -> green -> violet -> magenta with a neon
 * glow on peaks. Used by Amber, Pulsar and ALA-101 stages.
 */
public class AmberCurveGraphView extends View {

    private static final int BANDS = 28;
    private static final int ROWS = 14;
    private static final long PUSH_MS = 85L;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint facePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF panel = new RectF();
    private final Path face = new Path();
    // Reused every frame: onDraw must not allocate Path/Paint/arrays
    // (this view redraws at up to 60 fps while playing).
    private final Path eqPath = new Path();
    private final Paint eqPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final int[] BG_GRADIENT_COLORS = {0xFF10141F, 0xFF0A0D16, 0xFF05070D};
    private static final int[] DB_MARKS = {-60, -40, -20, -12, -6, 0};
    private static final String[] DB_MARK_LABELS = {"-60", "-40", "-20", "-12", "-6", "0"};

    private final float[] target = new float[BANDS];
    private final float[] display = new float[BANDS];
    private final float[] peaks = new float[BANDS];
    private final float[][] history = new float[ROWS][BANDS];
    private final float[] eqDb = new float[BANDS];
    private boolean hasEq = false;
    private boolean playing = false;
    private boolean external60 = false;
    // LED level strip below the graph: peak band level on the same honest
    // FFT scale as the bars (norm = (dBFS + 60) / 60), with peak hold.
    private float ledLevel = 0f;
    private float ledPeak = 0f;
    private float density = 1f;
    private long lastPush = 0L;
    private int colorBorder = 0x66FF6A1A;
    private Shader bgShader;
    private int cachedW = -1, cachedH = -1;

    public AmberCurveGraphView(Context c) { super(c); init(c); }
    public AmberCurveGraphView(Context c, @Nullable AttributeSet a) { super(c, a); init(c); }
    public AmberCurveGraphView(Context c, @Nullable AttributeSet a, int d) { super(c, a, d); init(c); }

    private void init(Context c) {
        density = c.getResources().getDisplayMetrics().density;
        bgPaint.setStyle(Paint.Style.FILL);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(1.25f * density);
        borderPaint.setColor(colorBorder);
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(0.7f * density);
        gridPaint.setColor(0x22FFFFFF);
        facePaint.setStyle(Paint.Style.FILL);
        glowPaint.setStyle(Paint.Style.FILL);
        labelPaint.setTextSize(7.2f * density);
        labelPaint.setTypeface(Typeface.MONOSPACE);
        labelPaint.setColor(0xBB94A3B8);
        eqPaint.setStyle(Paint.Style.STROKE);
        eqPaint.setStrokeWidth(1f * density);
        eqPaint.setColor(0x66FFFFFF);
    }

    public void setAccentPalette(int primary, int bright, int deep, int border) {
        colorBorder = border;
        borderPaint.setColor(border);
        invalidate();
    }

    public void setPlaying(boolean p) {
        if (playing == p) return;
        playing = p;
        if (!p) java.util.Arrays.fill(target, 0f);
        invalidate();
    }

    public void setExternallyDriven60fps(boolean e) { external60 = e; }

    public void updateSpectrum(@Nullable float[] bars) {
        if (bars != null && bars.length > 0 && playing) {
            for (int i = 0; i < BANDS; i++) {
                // log-ish sampling across the real FFT bars
                double f = Math.pow(i / (double) (BANDS - 1), 1.35);
                int src = Math.min(bars.length - 1, (int) Math.round(f * (bars.length - 1)));
                float v = bars[src];
                target[i] = Float.isFinite(v) ? Math.max(0f, Math.min(1f, v)) : 0f;
            }
        } else if (!playing) {
            java.util.Arrays.fill(target, 0f);
        }
        if (!external60) { step(); invalidate(); }
    }

    public void setEqBandsDb(@Nullable float[] gains10) {
        if (gains10 == null || gains10.length < 10) return;
        hasEq = true;
        for (int i = 0; i < BANDS; i++) {
            float pos = (i / (float) (BANDS - 1)) * 9f;
            int i0 = Math.min(9, (int) pos), i1 = Math.min(9, i0 + 1);
            eqDb[i] = gains10[i0] * (1f - (pos - i0)) + gains10[i1] * (pos - i0);
        }
    }

    public void stepUnifiedRenderFrame() { if (step()) invalidate(); }

    private boolean step() {
        boolean changed = false;
        for (int i = 0; i < BANDS; i++) {
            float t = playing ? target[i] : 0f;
            float rate = t > display[i] ? 0.5f : 0.18f;
            float n = display[i] + (t - display[i]) * rate;
            if (n < 0.004f) n = 0f;
            if (Math.abs(n - display[i]) > 0.002f) changed = true;
            display[i] = n;
            peaks[i] = Math.max(n, peaks[i] - 0.008f);
        }
        float peakBand = 0f;
        for (int i = 0; i < BANDS; i++) peakBand = Math.max(peakBand, display[i]);
        float ledRate = peakBand > ledLevel ? 0.65f : 0.22f;
        float newLed = ledLevel + (peakBand - ledLevel) * ledRate;
        if (newLed < 0.004f) newLed = 0f;
        if (Math.abs(newLed - ledLevel) > 0.002f) changed = true;
        ledLevel = newLed;
        float newPeak = Math.max(ledLevel, ledPeak - 0.006f);
        if (Math.abs(newPeak - ledPeak) > 0.002f) changed = true;
        ledPeak = newPeak;
        long now = System.currentTimeMillis();
        if (playing && now - lastPush >= PUSH_MS) {
            lastPush = now;
            // shift history back, newest at row 0
            for (int r = ROWS - 1; r > 0; r--)
                System.arraycopy(history[r - 1], 0, history[r], 0, BANDS);
            System.arraycopy(display, 0, history[0], 0, BANDS);
            changed = true;
        } else if (!playing) {
            boolean any = false;
            for (int r = 0; r < ROWS && !any; r++)
                for (int i = 0; i < BANDS; i++) if (history[r][i] > 0.004f) { any = true; break; }
            if (any && now - lastPush >= PUSH_MS) {
                lastPush = now;
                for (int r = ROWS - 1; r > 0; r--)
                    System.arraycopy(history[r - 1], 0, history[r], 0, BANDS);
                java.util.Arrays.fill(history[0], 0f);
                changed = true;
            }
        }
        return changed;
    }

    /** Saturated neon colour by level: cyan, green, violet, magenta. */
    private static int levelColor(float v, float brighten) {
        float x = Math.max(0f, Math.min(1f, v));
        int c;
        if (x < 0.35f) c = blend(0xFF00E5FF, 0xFF00FF87, x / 0.35f);
        else if (x < 0.65f) c = blend(0xFF00FF87, 0xFF7C4DFF, (x - 0.35f) / 0.30f);
        else if (x < 0.85f) c = blend(0xFF7C4DFF, 0xFFFF00E5, (x - 0.65f) / 0.20f);
        else c = blend(0xFFFF00E5, 0xFFFF2D55, (x - 0.85f) / 0.15f);
        if (brighten > 1f) c = lighten(c, brighten - 1f);
        else if (brighten < 1f) c = darken(c, brighten);
        return c;
    }

    private static int blend(int a, int b, float f) {
        f = Math.max(0f, Math.min(1f, f));
        return Color.rgb(
                Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * f),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * f),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f));
    }
    private static int darken(int c, float f) {
        return Color.rgb(Math.round(Color.red(c) * f), Math.round(Color.green(c) * f), Math.round(Color.blue(c) * f));
    }
    private static int lighten(int c, float f) {
        f = Math.min(1f, f);
        return Color.rgb(
                Math.round(Color.red(c) + (255 - Color.red(c)) * f),
                Math.round(Color.green(c) + (255 - Color.green(c)) * f),
                Math.round(Color.blue(c) + (255 - Color.blue(c)) * f));
    }
    private static int alpha(int c, int a) { return (c & 0x00FFFFFF) | (Math.max(0, Math.min(255, a)) << 24); }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        cachedW = w; cachedH = h;
        if (w > 0 && h > 0)
            bgShader = new LinearGradient(0, 0, 0, h,
                    BG_GRADIENT_COLORS, null, Shader.TileMode.CLAMP);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (w != cachedW || h != cachedH || bgShader == null) onSizeChanged(w, h, 0, 0);
        float pad = 1.5f * density, corner = 10f * density;
        panel.set(pad, pad, w - pad, h - pad);
        bgPaint.setShader(bgShader);
        canvas.drawRoundRect(panel, corner, corner, bgPaint);

        float gx0 = 10f * density, gx1 = w - 12f * density;
        // Bottom reserve: frequency numbers, LED level strip, dB numbers.
        float reserve = Math.min(48f * density, h * 0.34f);
        float gyTop = 12f * density, gyBase = h - reserve;
        float gw = Math.max(20f, gx1 - gx0), gh = Math.max(24f, gyBase - gyTop);

        // perspective: back rows narrower, higher, dimmer (depth fog kept light)
        for (int r = ROWS - 1; r >= 0; r--) {
            float depth = r / (float) (ROWS - 1);          // 0 front, 1 back
            float scale = 1f - depth * 0.34f;
            float rowW = gw * scale;
            float rowX0 = gx0 + (gw - rowW) * 0.5f + depth * 6f * density;
            float rowBase = gyBase - depth * gh * 0.34f;
            float maxH = gh * 0.62f * scale;
            float slot = rowW / BANDS;
            float barW = Math.max(1.6f * density, slot * 0.72f);
            float dx = Math.min(3.6f * density, slot * 0.32f) * scale;
            float dy = dx * 0.85f;
            int fog = Math.round(255 - depth * 70);        // light fog, keep glow
            float[] row = (r == 0) ? display : history[r];
            for (int i = 0; i < BANDS; i++) {
                float v = row[i];
                if (v < 0.015f) continue;
                float bh = Math.max(2f * density, v * maxH);
                float x0 = rowX0 + i * slot + (slot - barW) * 0.5f;
                float x1 = x0 + barW;
                float yT = rowBase - bh;
                int col = levelColor(v, 1f);
                // neon glow on strong front columns
                if (r < 3 && v > 0.55f) {
                    glowPaint.setColor(alpha(col, Math.round(70 * (v - 0.4f))));
                    float g = 3.2f * density;
                    canvas.drawRect(x0 - g, yT - g, x1 + dx + g, rowBase, glowPaint);
                }
                // side face (darker)
                face.reset();
                face.moveTo(x1, yT); face.lineTo(x1 + dx, yT - dy);
                face.lineTo(x1 + dx, rowBase - dy); face.lineTo(x1, rowBase);
                face.close();
                facePaint.setColor(alpha(levelColor(v, 0.55f), fog));
                canvas.drawPath(face, facePaint);
                // front face
                facePaint.setColor(alpha(col, fog));
                canvas.drawRect(x0, yT, x1, rowBase, facePaint);
                // top face (brightest)
                face.reset();
                face.moveTo(x0, yT); face.lineTo(x0 + dx, yT - dy);
                face.lineTo(x1 + dx, yT - dy); face.lineTo(x1, yT);
                face.close();
                facePaint.setColor(alpha(levelColor(v, 1.45f), fog));
                canvas.drawPath(face, facePaint);
            }
        }

        // peak caps on the front row
        float slot = gw / BANDS;
        float barW = Math.max(1.6f * density, slot * 0.72f);
        float maxH = gh * 0.62f;
        for (int i = 0; i < BANDS; i++) {
            float pv = peaks[i];
            if (pv < 0.08f || pv <= display[i] + 0.03f) continue;
            float x0 = gx0 + i * slot + (slot - barW) * 0.5f;
            float y = gyBase - pv * maxH - 2f * density;
            facePaint.setColor(alpha(levelColor(pv, 1.5f), 235));
            canvas.drawRect(x0, y - 1.8f * density, x0 + barW, y, facePaint);
        }

        // faint EQ response line over the crest
        if (hasEq) {
            eqPath.reset();
            for (int i = 0; i < BANDS; i++) {
                float x = gx0 + (i + 0.5f) * slot;
                float norm = Math.max(0f, Math.min(1f, (eqDb[i] + 15f) / 30f));
                float y = gyBase - gh * 0.10f - norm * gh * 0.55f;
                if (i == 0) eqPath.moveTo(x, y); else eqPath.lineTo(x, y);
            }
            canvas.drawPath(eqPath, eqPaint);
        }

        // Frequency numbers directly below the graph.
        float freqY = gyBase + 11f * density;
        labelPaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("60Hz", gx0, freqY, labelPaint);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("1kHz", (gx0 + gx1) * 0.5f, freqY, labelPaint);
        labelPaint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText("16kHz", gx1, freqY, labelPaint);

        // LED level indicators: 30 segments, 2 dB each, -60..0 dBFS,
        // lit by the real peak band level; brighter segment = peak hold.
        int segments = 30;
        float ledTop = gyBase + 16f * density;
        float ledH = 7f * density;
        float ledW = Math.max(30f * density, gw - 32f * density);
        float segSlot = ledW / segments;
        float segW = Math.max(1.4f * density, segSlot * 0.72f);
        int litCount = Math.round(ledLevel * segments);
        int peakSeg = Math.min(segments - 1, Math.round(ledPeak * segments) - 1);
        for (int s = 0; s < segments; s++) {
            float segNorm = (s + 1) / (float) segments;
            int col = levelColor(segNorm, 1f);
            float sx = gx0 + s * segSlot + (segSlot - segW) * 0.5f;
            if (s < litCount) {
                if (segNorm > 0.7f) {
                    glowPaint.setColor(alpha(col, 80));
                    float g = 2.2f * density;
                    canvas.drawRoundRect(sx - g, ledTop - g, sx + segW + g,
                            ledTop + ledH + g, 2f * density, 2f * density, glowPaint);
                }
                facePaint.setColor(alpha(levelColor(segNorm, 1.35f), 255));
            } else if (s == peakSeg && ledPeak > 0.03f) {
                facePaint.setColor(alpha(levelColor(segNorm, 1.6f), 255));
            } else {
                facePaint.setColor(alpha(darken(col, 0.22f), 150));
            }
            canvas.drawRoundRect(sx, ledTop, sx + segW, ledTop + ledH,
                    1.6f * density, 1.6f * density, facePaint);
        }

        // dB numbers below the LED strip, aligned to their scale position.
        float dbY = ledTop + ledH + 10.5f * density;
        labelPaint.setTextAlign(Paint.Align.CENTER);
        for (int m = 0; m < DB_MARKS.length; m++) {
            float x = gx0 + ((DB_MARKS[m] + 60) / 60f) * ledW;
            x = Math.max(gx0 + 8f * density, Math.min(gx0 + ledW - 4f * density, x));
            canvas.drawText(DB_MARK_LABELS[m], x, dbY, labelPaint);
        }
        labelPaint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText("dBFS", gx1, ledTop + ledH - 0.5f * density, labelPaint);
        canvas.drawRoundRect(panel, corner, corner, borderPaint);
    }
}
