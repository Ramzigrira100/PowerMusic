package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import androidx.annotation.Nullable;

/**
 * Signature tall recessed pill capsule for 05 Magenta Big-Knob Deck:
 * - Upper glowing neon-magenta 7-segment numeric display (000..100 real master volume)
 * - Lower giant circular brushed-metal rotary drag knob with illuminated magenta halo ring
 */
public class MagentaBigKnobView extends View {

    public interface OnVolumeChangedListener {
        void onVolumeChanged(int percent, boolean fromUser);

        /**
         * Fired exactly once when a drag ends (UP / CANCEL / active-pointer
         * UP), after {@link #isDragging()} is already false, so the owner
         * can run its single release re-sync to the real system step.
         */
        default void onDragEnded(int percent) {
        }
    }

    private final Paint capsulePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bezelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint segOnPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint segOffPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint segGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobBodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringActivePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF capsuleRect = new RectF();
    private final RectF arcRect = new RectF();

    private Shader brushedDialShader;
    private Shader capsuleShader;
    private float density = 1f;
    private int percent = 65;
    // Internal fractional percent: the drag moves this continuously and the
    // displayed/emitted integer only steps across a 0.35% hysteresis band,
    // so the value cannot jitter back and forth on a step boundary.
    private float percentFloat = 65f;
    private float lastInvalidatedFloat = 65f;
    private float bassEnergy = 0f;
    private boolean playing = false;
    // Studio pilot lamps (real state): PWR, EQ, TUBE, MONO, MUTE
    private final boolean[] panelLights = new boolean[5];
    private float lastTouchY = 0f;
    private int activePointerId = -1;
    private boolean moved = false;
    private boolean disallowInterceptRequested = false;

    /** Drag sensitivity: ~2.8 dp of travel per 1%. */
    private static final float DP_PER_PERCENT = 2.8f;
    /** Integer step hysteresis beyond the half-step boundary. */
    private static final float HYSTERESIS_PERCENT = 0.35f;
    private OnVolumeChangedListener listener;

    // 7-segment bitmask: A, B, C, D, E, F, G (bit 0..6)
    private static final int[] DIGIT_MASK = {
            0x3F, // 0
            0x06, // 1
            0x5B, // 2
            0x4F, // 3
            0x66, // 4
            0x6D, // 5
            0x7D, // 6
            0x07, // 7
            0x7F, // 8
            0x6F  // 9
    };

    public MagentaBigKnobView(Context context) {
        super(context);
        init(context);
    }

    public MagentaBigKnobView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public MagentaBigKnobView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;

        capsulePaint.setStyle(Paint.Style.FILL);
        bezelPaint.setStyle(Paint.Style.STROKE);
        bezelPaint.setStrokeWidth(1.4f * density);
        bezelPaint.setColor(0x66FFFFFF);

        segOnPaint.setStyle(Paint.Style.FILL);
        segOnPaint.setColor(0xFFF255FF);

        segGlowPaint.setStyle(Paint.Style.FILL);
        segGlowPaint.setColor(0x44E62EE6);

        segOffPaint.setStyle(Paint.Style.FILL);
        segOffPaint.setColor(0xFF231726);

        knobBodyPaint.setStyle(Paint.Style.FILL);

        ringTrackPaint.setStyle(Paint.Style.STROKE);
        ringTrackPaint.setStrokeCap(Paint.Cap.ROUND);
        ringTrackPaint.setColor(0xFF1F1624);

        ringActivePaint.setStyle(Paint.Style.STROKE);
        ringActivePaint.setStrokeCap(Paint.Cap.ROUND);
        ringActivePaint.setColor(0xFFEB2FEB);

        ringGlowPaint.setStyle(Paint.Style.STROKE);
        ringGlowPaint.setStrokeCap(Paint.Cap.ROUND);
        ringGlowPaint.setColor(0x55E62EE6);

        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        labelPaint.setTextSize(9.5f * density);
        labelPaint.setColor(0xFFFF66F4);
    }

    public boolean isDragging() { return activePointerId != -1; }

    public void setPercent(int percent) {
        // 6.2.21 BIG KNOB freeze: telemetry sync read the quantized system
        // volume (stream steps) every frame and setPercent() back to it
        // while dragging (60% -> 63% -> snapped to 60%). Ignore external
        // sync during the drag; controller re-syncs to the real step
        // after release.
        if (isDragging()) return;
        int clamped = Math.max(0, Math.min(100, percent));
        if (this.percent == clamped && this.percentFloat == clamped) return;
        this.percent = clamped;
        this.percentFloat = clamped;
        this.lastInvalidatedFloat = clamped;
        invalidate();
    }

    public int getPercent() {
        return percent;
    }

    public void setBassEnergy(float energy) {
        float target = Float.isNaN(energy) ? 0f : Math.max(0f, Math.min(1f, energy));
        // Ignore sub-0.01 wobble and smooth the rest; during a drag the
        // knob's own percent invalidation already redraws the halo, so no
        // extra (full) invalidate is issued from telemetry.
        if (Math.abs(target - bassEnergy) < 0.01f) return;
        bassEnergy += (target - bassEnergy) * 0.35f;
        if (playing && !isDragging()) {
            // Halo lives in the lower half; dirty only that region.
            invalidate(0, (int) (getHeight() * 0.45f), getWidth(), getHeight());
        }
    }

    public void setPlaying(boolean playing) {
        if (this.playing == playing) return;
        this.playing = playing;
        panelLights[0] = playing;
        if (!playing) this.bassEnergy = 0f;
        invalidate();
    }

    public void setPanelLights(boolean pwr, boolean eq, boolean tube,
                               boolean mono, boolean mute) {
        if (panelLights[0] == pwr && panelLights[1] == eq
                && panelLights[2] == tube && panelLights[3] == mono
                && panelLights[4] == mute) return;
        panelLights[0] = pwr; panelLights[1] = eq; panelLights[2] = tube;
        panelLights[3] = mono; panelLights[4] = mute;
        invalidate();
    }

    public void setOnVolumeChangedListener(@Nullable OnVolumeChangedListener listener) {
        this.listener = listener;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        capsuleShader = new LinearGradient(
                0f, 0f, w, h,
                new int[]{0xFF161419, 0xFF0D0C10, 0xFF17151A},
                new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP);
        float cx = w * 0.5f;
        float knobR = Math.min(w * 0.40f, h * 0.25f);
        float cy = h - knobR - 22f * density;
        brushedDialShader = new SweepGradient(
                cx, cy,
                new int[]{0xFF161519, 0xFF3E3B42, 0xFF111014, 0xFF47434D, 0xFF161519},
                new float[]{0f, 0.25f, 0.50f, 0.78f, 1f});
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                activePointerId = event.getPointerId(0);
                lastTouchY = event.getY();
                moved = false;
                disallowInterceptRequested = false;
                // Deliberately no requestDisallowInterceptTouchEvent here:
                // a plain tap must still let the parent scroll; the lock is
                // taken on the first MOVE (see below).
                return true;
            case MotionEvent.ACTION_MOVE: {
                int idx = event.findPointerIndex(activePointerId);
                if (idx < 0) return true;
                if (!disallowInterceptRequested) {
                    disallowInterceptRequested = true;
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                }
                float dy = lastTouchY - event.getY(idx);
                lastTouchY = event.getY(idx);
                if (dy == 0f) return true;
                moved = true;
                float nextFloat = Math.max(0f, Math.min(100f,
                        percentFloat + dy / (DP_PER_PERCENT * density)));
                if (nextFloat == percentFloat) return true;
                percentFloat = nextFloat;
                int next = percent;
                if (percentFloat >= 100f) {
                    next = 100;
                } else if (percentFloat <= 0f) {
                    next = 0;
                } else {
                    while (next < 100
                            && percentFloat >= next + 0.5f + HYSTERESIS_PERCENT) {
                        next++;
                    }
                    while (next > 0
                            && percentFloat <= next - 0.5f - HYSTERESIS_PERCENT) {
                        next--;
                    }
                }
                if (next != percent) {
                    percent = next;
                    lastInvalidatedFloat = percentFloat;
                    if (listener != null) listener.onVolumeChanged(percent, true);
                    invalidate();
                } else if (Math.abs(percentFloat - lastInvalidatedFloat) >= 0.25f) {
                    // Smooth arc travel between integer steps, throttled.
                    lastInvalidatedFloat = percentFloat;
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                boolean wasDragging = activePointerId != -1;
                boolean tap = event.getActionMasked() == MotionEvent.ACTION_UP && !moved;
                endDrag();
                if (tap) performClick();
                if (wasDragging && listener != null) listener.onDragEnded(percent);
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP:
                if (event.getPointerId(event.getActionIndex()) == activePointerId) {
                    endDrag();
                    if (listener != null) listener.onDragEnded(percent);
                }
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    private void endDrag() {
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
        activePointerId = -1;
        disallowInterceptRequested = false;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    protected void onDetachedFromWindow() {
        // Never leave the drag guard latched if detached mid-drag.
        activePointerId = -1;
        disallowInterceptRequested = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float capPadX = 4f * density;
        float capBot = h - 18f * density;
        capsuleRect.set(capPadX, 4f * density, w - capPadX, capBot);
        float capR = capsuleRect.width() * 0.5f;

        capsulePaint.setShader(capsuleShader);
        canvas.drawRoundRect(capsuleRect, capR, capR, capsulePaint);
        capsulePaint.setShader(null);
        bezelPaint.setColor(0x559B8EA3);
        canvas.drawRoundRect(capsuleRect, capR, capR, bezelPaint);

        // Upper 7-segment display (000..100)
        float segAreaTop = capsuleRect.top + capR * 0.55f;
        float segH = Math.min(34f * density, capsuleRect.height() * 0.19f);
        float digitW = Math.min(18f * density, capsuleRect.width() * 0.22f);
        float gap = 5f * density;
        float totalW = digitW * 3f + gap * 2f;
        float sx = capsuleRect.centerX() - totalW * 0.5f;
        int d0 = percent / 100;
        int d1 = (percent / 10) % 10;
        int d2 = percent % 10;
        drawSevenSegmentDigit(canvas, sx, segAreaTop, digitW, segH, d0, percent >= 100);
        drawSevenSegmentDigit(canvas, sx + digitW + gap, segAreaTop, digitW, segH, d1, percent >= 10);
        drawSevenSegmentDigit(canvas, sx + (digitW + gap) * 2f, segAreaTop, digitW, segH, d2, true);

        // Studio pilot lamps: lit only when the real function is on,
        // extinguished (dark glass) when off.
        {
            String[] lampLabels = {"PWR", "EQ", "TUBE", "MONO", "MUTE"};
            int[] lampColors = {0xFF00E676, 0xFFFFB300, 0xFFFF9100, 0xFF40C4FF, 0xFFFF1744};
            float lampY = segAreaTop + segH + 26f * density;
            float lampR = 4.2f * density;
            float span = capsuleRect.width() * 0.78f;
            float x0 = capsuleRect.centerX() - span * 0.5f;
            labelPaint.setTextSize(6.2f * density);
            for (int i = 0; i < 5; i++) {
                float lx = x0 + span * i / 4f;
                boolean on = panelLights[i];
                if (on) {
                    ringGlowPaint.setColor(withAlpha(lampColors[i], 110));
                    ringGlowPaint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(lx, lampY, lampR * 2.1f, ringGlowPaint);
                    ringGlowPaint.setStyle(Paint.Style.STROKE);
                }
                ringActivePaint.setStyle(Paint.Style.FILL);
                ringActivePaint.setColor(on ? lampColors[i] : 0xFF241C26);
                canvas.drawCircle(lx, lampY, lampR, ringActivePaint);
                ringActivePaint.setStyle(Paint.Style.STROKE);
                bezelPaint.setColor(on ? withAlpha(lampColors[i], 200) : 0x558A7A8A);
                bezelPaint.setStrokeWidth(1f * density);
                canvas.drawCircle(lx, lampY, lampR, bezelPaint);
                // glass highlight
                ringActivePaint.setStyle(Paint.Style.FILL);
                ringActivePaint.setColor(on ? 0xCCFFFFFF : 0x33FFFFFF);
                canvas.drawCircle(lx - lampR * 0.35f, lampY - lampR * 0.35f,
                        lampR * 0.28f, ringActivePaint);
                ringActivePaint.setStyle(Paint.Style.STROKE);
                labelPaint.setColor(on ? lampColors[i] : 0xFF7A6A7A);
                canvas.drawText(lampLabels[i], lx, lampY + lampR + 9f * density, labelPaint);
            }
            labelPaint.setColor(0xFFFF66F4);
        }

        // Lower giant circular brushed-metal dial with magenta halo
        float cx = capsuleRect.centerX();
        float knobR = Math.min(capsuleRect.width() * 0.42f, capsuleRect.height() * 0.29f);
        float cy = capsuleRect.bottom - knobR - 10f * density;

        // Halo glow: magenta identity blended toward the real level colour
        // (green/yellow/red by volume), intensity from real bass energy.
        float haloBoost = playing ? (0.4f + 0.6f * bassEnergy) : 0.25f;
        int stateCol = levelColor(percentFloat / 100f);
        ringGlowPaint.setColor(blend(0xFFE62EE6, stateCol, playing ? 0.65f : 0.35f));
        ringGlowPaint.setStrokeWidth((7.5f + haloBoost * 3f) * density);
        ringGlowPaint.setAlpha(Math.round(70 + haloBoost * 110));
        canvas.drawCircle(cx, cy, knobR + 2.5f * density, ringGlowPaint);
        ringGlowPaint.setAlpha(255);

        // LED ring: 45 light segments around the dial, each coloured by
        // its own level position (green -> yellow -> red) and lit only up
        // to the real volume; dimmed when not playing.
        arcRect.set(cx - knobR, cy - knobR, cx + knobR, cy + knobR);
        float sweep = (percentFloat / 100f) * 270f;
        int ledSegments = 45;
        float segStep = 270f / ledSegments;
        ringTrackPaint.setStrokeWidth(4.8f * density);
        ringActivePaint.setStrokeWidth(4.8f * density);
        for (int i = 0; i < ledSegments; i++) {
            float segStart = 135f + i * segStep;
            float segFrac = (i + 0.5f) / ledSegments;
            int col = levelColor(segFrac);
            float coverage = Math.max(0f, Math.min(1f,
                    (sweep - i * segStep) / segStep));
            if (coverage > 0f) {
                int alpha = Math.round((playing ? 255 : 165) * (0.35f + 0.65f * coverage));
                ringActivePaint.setColor(withAlpha(col, alpha));
                canvas.drawArc(arcRect, segStart + 0.8f, segStep - 1.6f, false, ringActivePaint);
            } else {
                ringTrackPaint.setColor(withAlpha(col, 42));
                canvas.drawArc(arcRect, segStart + 0.8f, segStep - 1.6f, false, ringTrackPaint);
            }
        }
        ringActivePaint.setColor(stateCol);

        // Brushed circular metal cap
        float capInnerR = knobR - 6f * density;
        knobBodyPaint.setShader(brushedDialShader);
        canvas.drawCircle(cx, cy, capInnerR, knobBodyPaint);
        knobBodyPaint.setShader(null);

        bezelPaint.setColor(0xAA0A0A0D);
        bezelPaint.setStrokeWidth(1.5f * density);
        canvas.drawCircle(cx, cy, capInnerR, bezelPaint);

        // Indicator line in the current level colour (green/yellow/red)
        double rad = Math.toRadians(135f + sweep);
        ringActivePaint.setStrokeWidth(2.6f * density);
        canvas.drawLine(
                cx + (float) Math.cos(rad) * (capInnerR * 0.42f),
                cy + (float) Math.sin(rad) * (capInnerR * 0.42f),
                cx + (float) Math.cos(rad) * (capInnerR * 0.88f),
                cy + (float) Math.sin(rad) * (capInnerR * 0.88f),
                ringActivePaint);

        labelPaint.setTextSize(8.8f * density);
        canvas.drawText("BIG KNOB", w * 0.5f, h - 3.5f * density, labelPaint);
    }


    /** Real level colour: green (low) -> yellow (mid) -> red (high). */
    private static int levelColor(float fraction) {
        float x = Math.max(0f, Math.min(1f, fraction));
        if (x < 0.55f) return blend(0xFF00E676, 0xFFFFEB3B, x / 0.55f);
        if (x < 0.80f) return blend(0xFFFFEB3B, 0xFFFF9100, (x - 0.55f) / 0.25f);
        return blend(0xFFFF9100, 0xFFFF1744, (x - 0.80f) / 0.20f);
    }

    private static int blend(int a, int b, float f) {
        f = Math.max(0f, Math.min(1f, f));
        return Color.rgb(
                Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * f),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * f),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f));
    }

    private static int withAlpha(int c, int a) {
        return (c & 0x00FFFFFF) | (Math.max(0, Math.min(255, a)) << 24);
    }

    private void drawSevenSegmentDigit(Canvas canvas, float x, float y, float w, float h, int digit, boolean visible) {
        int mask = visible ? DIGIT_MASK[Math.max(0, Math.min(9, digit))] : 0;
        float t = Math.max(2.0f * density, w * 0.19f);
        float midY = y + h * 0.5f;

        drawSegH(canvas, x + t * 0.6f, y, w - t * 1.2f, t, (mask & 0x01) != 0);              // A
        drawSegV(canvas, x + w - t, y + t * 0.6f, t, h * 0.5f - t * 0.9f, (mask & 0x02) != 0); // B
        drawSegV(canvas, x + w - t, midY + t * 0.3f, t, h * 0.5f - t * 0.9f, (mask & 0x04) != 0); // C
        drawSegH(canvas, x + t * 0.6f, y + h - t, w - t * 1.2f, t, (mask & 0x08) != 0);      // D
        drawSegV(canvas, x, midY + t * 0.3f, t, h * 0.5f - t * 0.9f, (mask & 0x10) != 0);     // E
        drawSegV(canvas, x, y + t * 0.6f, t, h * 0.5f - t * 0.9f, (mask & 0x20) != 0);        // F
        drawSegH(canvas, x + t * 0.6f, midY - t * 0.5f, w - t * 1.2f, t, (mask & 0x40) != 0); // G
    }

    private void drawSegH(Canvas canvas, float x, float y, float w, float t, boolean on) {
        if (on) {
            canvas.drawRoundRect(x - 1.5f * density, y - 1.5f * density, x + w + 1.5f * density, y + t + 1.5f * density,
                    t, t, segGlowPaint);
        }
        canvas.drawRoundRect(x, y, x + w, y + t, t * 0.4f, t * 0.4f, on ? segOnPaint : segOffPaint);
    }

    private void drawSegV(Canvas canvas, float x, float y, float t, float h, boolean on) {
        if (on) {
            canvas.drawRoundRect(x - 1.5f * density, y - 1.5f * density, x + t + 1.5f * density, y + h + 1.5f * density,
                    t, t, segGlowPaint);
        }
        canvas.drawRoundRect(x, y, x + t, y + h, t * 0.4f, t * 0.4f, on ? segOnPaint : segOffPaint);
    }
}
