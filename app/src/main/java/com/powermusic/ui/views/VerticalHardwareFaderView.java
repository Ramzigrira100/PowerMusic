package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import androidx.annotation.Nullable;

/**
 * Interactive vertical hardware fader supporting both glowing Amber Ember slit mode
 * and Magenta Big-Knob beveled rail thumb mode.
 */
public class VerticalHardwareFaderView extends View {

    public static final int STYLE_AMBER_GLOW = 0;
    public static final int STYLE_MAGENTA_RAIL = 1;

    public interface OnFaderChangedListener {
        void onFaderChanged(int percent, boolean fromUser);
    }

    private final Paint trackBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF trackRect = new RectF();
    private final RectF thumbRect = new RectF();

    private Shader thumbShader;
    private float density = 1f;
    private int styleMode = STYLE_AMBER_GLOW;
    private int accentColor = 0xFFFF6A1A;
    private int percent = 50;
    private int activePointerId = -1;
    private String label = "CH";
    private String valueOverride = null;
    private OnFaderChangedListener listener;
    private boolean lampActive = true;

    /** LED column state: lit only while the fader's function is engaged. */
    public void setLampActive(boolean active) {
        if (lampActive == active) return;
        lampActive = active;
        invalidate();
    }

    public VerticalHardwareFaderView(Context context) {
        super(context);
        init(context);
    }

    public VerticalHardwareFaderView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public VerticalHardwareFaderView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;

        trackBgPaint.setStyle(Paint.Style.FILL);
        trackBgPaint.setColor(0xFF0A0B0F);

        trackBorderPaint.setStyle(Paint.Style.STROKE);
        trackBorderPaint.setStrokeWidth(1.0f * density);
        trackBorderPaint.setColor(0x44FFFFFF);

        glowPaint.setStyle(Paint.Style.FILL);
        fillPaint.setStyle(Paint.Style.FILL);
        thumbPaint.setStyle(Paint.Style.FILL);

        thumbLinePaint.setStyle(Paint.Style.STROKE);
        thumbLinePaint.setStrokeWidth(2.0f * density);

        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        labelPaint.setTextSize(8.2f * density);
        labelPaint.setColor(0xFFD5DCE6);

        valuePaint.setTextAlign(Paint.Align.CENTER);
        valuePaint.setTypeface(Typeface.MONOSPACE);
        valuePaint.setTextSize(7.6f * density);
    }

    public void setStyleMode(int styleMode, int accentColor) {
        this.styleMode = styleMode;
        this.accentColor = accentColor;
        invalidate();
    }

    public void setLabel(String label) {
        this.label = label != null ? label : "";
        invalidate();
    }

    public boolean isDragging() { return activePointerId != -1; }

    public void setPercent(int percent) {
        if (isDragging()) return; // 6.2.21: see RotaryKnobView (sync vs drag)
        int clamped = Math.max(0, Math.min(100, percent));
        if (this.percent == clamped) return;
        this.percent = clamped;
        invalidate();
    }

    public int getPercent() {
        return percent;
    }

    public void setValueOverride(@Nullable String text) {
        if (text == null ? valueOverride == null : text.equals(valueOverride)) return;
        this.valueOverride = text;
        invalidate();
    }

    public void setOnFaderChangedListener(@Nullable OnFaderChangedListener listener) {
        this.listener = listener;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        thumbShader = new LinearGradient(
                0f, 0f, 0f, 18f * density,
                new int[]{0xFF42464E, 0xFF1E2126, 0xFF0E1013},
                new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) activePointerId = event.getPointerId(0);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
                || (action == MotionEvent.ACTION_POINTER_UP
                    && event.getPointerId(event.getActionIndex()) == activePointerId)) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            activePointerId = -1;
            if (action == MotionEvent.ACTION_UP) performClick();
            return true;
        }
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            int idx = event.findPointerIndex(activePointerId);
            if (idx < 0) return true;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            // Same geometry as onDraw so thumb tracks the finger exactly.
            float topPad = 12f * density;
            float botY = getHeight() - 25f * density;
            float span = Math.max(24f * density, botY - topPad);
            float norm = 1f - ((event.getY(idx) - topPad) / span);
            int nextPct = Math.max(0, Math.min(100, Math.round(norm * 100f)));
            if (nextPct != percent) {
                percent = nextPct;
                if (listener != null) listener.onFaderChanged(percent, true);
                invalidate();
            }
            return true;
        }
        return super.onTouchEvent(event);
    }

    @Override
    protected void onDetachedFromWindow() {
        activePointerId = -1;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float cx = w * 0.5f;
        float topY = 12f * density;
        float botY = h - 25f * density;
        float trackH = Math.max(24f * density, botY - topY);
        float frac = percent / 100f;
        float valY = botY - frac * trackH;

        if (styleMode == STYLE_AMBER_GLOW) {
            // Luminous amber glowing slit fader matching Amber Ember Console
            float slotW = 3.2f * density;
            float glowW = 10.5f * density;
            trackRect.set(cx - slotW * 0.5f, topY, cx + slotW * 0.5f, botY);
            trackBgPaint.setColor(0xFF20232A);
            canvas.drawRoundRect(trackRect, slotW, slotW, trackBgPaint);

            // Outer amber radiance from active fill
            glowPaint.setColor(withAlpha(accentColor, 0x48));
            canvas.drawRoundRect(cx - glowW * 0.5f, valY - 4f * density, cx + glowW * 0.5f, botY + 2f * density,
                    glowW * 0.5f, glowW * 0.5f, glowPaint);

            // Bright filament core
            fillPaint.setColor(accentColor);
            canvas.drawRoundRect(cx - slotW * 0.5f, valY, cx + slotW * 0.5f, botY,
                    slotW * 0.5f, slotW * 0.5f, fillPaint);

            // Glowing white-amber slider cap line
            fillPaint.setColor(0xFFFFF0D4);
            canvas.drawRoundRect(cx - 5.5f * density, valY - 2.0f * density, cx + 5.5f * density, valY + 2.0f * density,
                    1.8f * density, 1.8f * density, fillPaint);

            // Tick marks flanking slot
            trackBorderPaint.setColor(0x44FFFFFF);
            trackBorderPaint.setStrokeWidth(0.9f * density);
            for (int i = 0; i <= 4; i++) {
                float ty = topY + (i / 4f) * trackH;
                canvas.drawLine(cx - 11f * density, ty, cx - 7.5f * density, ty, trackBorderPaint);
                canvas.drawLine(cx + 7.5f * density, ty, cx + 11f * density, ty, trackBorderPaint);
            }
        } else {
            // Magenta Big-Knob beveled recessed rail with metal fader cap
            float slotW = 5.6f * density;
            trackRect.set(cx - slotW * 0.5f, topY, cx + slotW * 0.5f, botY);
            trackBgPaint.setColor(0xFF0A090C);
            canvas.drawRoundRect(trackRect, slotW * 0.5f, slotW * 0.5f, trackBgPaint);
            trackBorderPaint.setColor(0x44FFFFFF);
            trackBorderPaint.setStrokeWidth(1.0f * density);
            canvas.drawRoundRect(trackRect, slotW * 0.5f, slotW * 0.5f, trackBorderPaint);

            // Subtle glowing magenta inner fill
            fillPaint.setColor(withAlpha(accentColor, 0xCC));
            canvas.drawRoundRect(cx - 1.8f * density, valY, cx + 1.8f * density, botY - 1f * density,
                    1.4f * density, 1.4f * density, fillPaint);

            // Machined metal thumb block with bright magenta horizontal stripe
            float tw = Math.min(w * 0.72f, 22f * density);
            float th = 15f * density;
            thumbRect.set(cx - tw * 0.5f, valY - th * 0.5f, cx + tw * 0.5f, valY + th * 0.5f);
            thumbPaint.setShader(thumbShader);
            canvas.drawRoundRect(thumbRect, 3f * density, 3f * density, thumbPaint);
            thumbPaint.setShader(null);
            trackBorderPaint.setColor(0x88FFFFFF);
            canvas.drawRoundRect(thumbRect, 3f * density, 3f * density, trackBorderPaint);

            thumbLinePaint.setColor(accentColor);
            canvas.drawLine(thumbRect.left + 2f * density, valY, thumbRect.right - 2f * density, valY, thumbLinePaint);
        }

        // LED lantern dot column flanking the track, lit up to the real
        // value (green -> yellow -> red toward the top, studio scale).
        {
            int dots = 15;
            float dotX = cx + Math.min(w * 0.38f, 13f * density);
            float dotR = Math.max(1.1f, 1.35f * density);
            for (int i = 0; i < dots; i++) {
                float tt = (float) i / (dots - 1);
                float dy = botY - tt * trackH;
                int col = tt < 0.62f
                        ? StudioLights.lerpColor(accentColor, 0xFFFACC15, tt / 0.62f)
                        : StudioLights.lerpColor(0xFFFACC15, 0xFFFF3B30, (tt - 0.62f) / 0.38f);
                boolean lit = tt <= frac + 0.5f / dots && frac > 0.005f;
                if (lit) {
                    fillPaint.setColor(StudioLights.withAlpha(col, lampActive ? 0x3D : 0x14));
                    canvas.drawCircle(dotX, dy, dotR * 2.4f, fillPaint);
                    fillPaint.setColor(lampActive ? col : StudioLights.withAlpha(col, 0x59));
                    canvas.drawCircle(dotX, dy, dotR, fillPaint);
                    if (lampActive) {
                        fillPaint.setColor(0xD9FFFFFF);
                        canvas.drawCircle(dotX - dotR * 0.25f, dy - dotR * 0.25f,
                                dotR * 0.42f, fillPaint);
                    }
                } else {
                    fillPaint.setColor(StudioLights.withAlpha(col, 0x24));
                    canvas.drawCircle(dotX, dy, dotR * 0.82f, fillPaint);
                }
            }
        }

        // Bottom label & value
        labelPaint.setColor(styleMode == STYLE_MAGENTA_RAIL ? 0xFFFF7AF4 : 0xFFFFD8B3);
        canvas.drawText(label, cx, h - 12.5f * density, labelPaint);
        String val = valueOverride != null ? valueOverride : (percent + "%");
        valuePaint.setColor(0xBBE2E8F0);
        canvas.drawText(val, cx, h - 2.5f * density, valuePaint);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
    }
}
