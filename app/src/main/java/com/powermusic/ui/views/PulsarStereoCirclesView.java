package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * 3D metallic intersecting golden orbital rings ("Wide Stereo") matching Pulsar Vocal Studio.
 * Depth shadows, specular highlight arcs, and ring overlap track real stereoWidthPercent & phaseCorrelation.
 */
public class PulsarStereoCirclesView extends View {

    private final float density;
    private float widthPercent = 100f;
    private float phaseCorr = 1f;
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();

    public PulsarStereoCirclesView(Context context) {
        this(context, null);
    }

    public PulsarStereoCirclesView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public PulsarStereoCirclesView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;
        shadowPaint.setStyle(Paint.Style.STROKE);
        shadowPaint.setStrokeWidth(Math.max(2f, 2.8f * density));
        shadowPaint.setColor(0x66000000);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(Math.max(1.4f, 1.8f * density));
        ringPaint.setColor(0xFFF5B73D);
        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeWidth(Math.max(3.6f, 5.2f * density));
        glowPaint.setColor(0x36F5B73D);
        specPaint.setStyle(Paint.Style.STROKE);
        specPaint.setStrokeCap(Paint.Cap.ROUND);
        specPaint.setStrokeWidth(Math.max(1.0f, 1.25f * density));
        specPaint.setColor(0xAAFFF4D2);
    }

    public void updateStereo(int stereoWidthPct, float phaseCorrelation) {
        this.widthPercent = Math.max(0f, Math.min(200f, stereoWidthPct));
        this.phaseCorr = Math.max(-1f, Math.min(1f, phaseCorrelation));
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float r = Math.min(w * 0.28f, h * 0.39f);
        float cy = h * 0.5f;
        float maxSep = r * 0.85f;
        float sep = (widthPercent / 200f) * maxSep;
        float cx = w * 0.5f;
        float lx = cx - sep * 0.5f;
        float rx = cx + sep * 0.5f;

        boolean neg = phaseCorr < 0f;
        ringPaint.setColor(neg ? 0xFFF87171 : 0xFFF5B73D);
        glowPaint.setColor(neg ? 0x38F87171 : 0x38F5B73D);
        specPaint.setColor(neg ? 0xAAFFE4E6 : 0xCCFFF4D2);

        // Soft offset drop shadows for floating 3D separation
        canvas.drawCircle(lx + 1.2f * density, cy + 2.2f * density, r, shadowPaint);
        canvas.drawCircle(rx + 1.2f * density, cy + 2.2f * density, r, shadowPaint);

        // Outer neon halo
        canvas.drawCircle(lx, cy, r, glowPaint);
        canvas.drawCircle(rx, cy, r, glowPaint);

        // Metallic golden rings
        canvas.drawCircle(lx, cy, r, ringPaint);
        canvas.drawCircle(rx, cy, r, ringPaint);

        // Top-left 3D specular glint arcs
        oval.set(lx - r, cy - r, lx + r, cy + r);
        canvas.drawArc(oval, 200f, 68f, false, specPaint);
        oval.set(rx - r, cy - r, rx + r, cy + r);
        canvas.drawArc(oval, 200f, 68f, false, specPaint);
    }
}
