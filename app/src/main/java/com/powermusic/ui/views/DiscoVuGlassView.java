package com.powermusic.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.powermusic.ui.theme.UiStyleMode;
import java.util.Locale;

/**
 * Hardware-styled Crystal Acrylic Dual Analog VU Meter + Digital AVG dB Windows + Peak Hold + CLIP LED
 * + 32-Band Spectrum Analyzer (Peak Hold) + Interactive GAIN L / GAIN R Rotary Knobs + Mode Pill.
 */
public class DiscoVuGlassView extends View {
    public interface OnGainKnobsListener {
        void onGainKnobsChanged(float gainLDb, float gainRDb, boolean fromUser);
    }

    public interface OnQuickModeClickListener {
        void onQuickModeSelected(int quickMode);
    }

    public static final int QUICK_NONE = 0;
    public static final int QUICK_BASS_PRO = 1;
    public static final int QUICK_CLEAN_4K = 2;
    public static final int QUICK_CLUB = 3;

    private static final String[] SCALE_LABELS = {"-20", "-10", "-7", "-5", "-3", "0", "+1", "+2", "+3"};
    private static final float[] SCALE_ANGLES = {-46f, -34f, -22f, -11f, 0f, 12f, 24f, 35f, 46f};
    private static final int SPEC_COLS = 32;
    private static final int SPEC_ROWS = 6;

    private static final int TOUCH_NONE = 0;
    private static final int TOUCH_GAIN_L = 1;
    private static final int TOUCH_GAIN_R = 2;

    private final Paint outerGlassPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint outerRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint innerBevelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint screwBodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint screwRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint screwSlotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dialBgLeftPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint dialBgRightPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint dialBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dialGlassGlossPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final VuBacklight backlightLeft = new VuBacklight();
    private final VuBacklight backlightRight = new VuBacklight();
    private boolean lampFading = false;
    private final Paint channelLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scaleTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint pkMarkerPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint pkNeedlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint needleGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint needlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint avgBoxBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint avgBoxBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint avgHeaderPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint avgValuePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint clipHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint clipLedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint clipTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);

    private final Paint specTrayPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint specTrayBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ledCellPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint peakCapPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint captionTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);

    private final Paint pillBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint discoTitlePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint discoSubPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint discoMetaPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);

    private final Paint knobMetalPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint knobRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobPointerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobGlowDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint knobValPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);

    private final Paint bassTrayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bassTrayBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bassLedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bassHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint bassBadgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bassLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint bassPctPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);

    private final RectF outerRect = new RectF();
    private final RectF innerRect = new RectF();
    private final RectF leftDialRect = new RectF();
    private final RectF rightDialRect = new RectF();
    private final RectF bassMeterRect = new RectF();
    private final RectF bassBadgeRect = new RectF();
    private final RectF specTrayRect = new RectF();
    private final RectF pillRect = new RectF();
    private final RectF arcOval = new RectF();
    private final RectF avgBoxRect = new RectF();
    private final RectF cellRect = new RectF();
    private final RectF leftKnobHitRect = new RectF();
    private final RectF rightKnobHitRect = new RectF();
    private final RectF quickBtn1Rect = new RectF();
    private final RectF quickBtn2Rect = new RectF();
    private final RectF quickBtn3Rect = new RectF();
    private final Paint quickBtnFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint quickBtnBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint quickBtnTitlePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint quickBtnSubPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Path pkTrianglePath = new Path();
    private final Path lightningPath = new Path();
    private final android.graphics.Rect viewportRect = new android.graphics.Rect();
    private UiStyleMode themeSkin = UiStyleMode.NEON_COSMIC;

    private int cachedLeftDbTenths = Integer.MIN_VALUE;
    private String cachedLeftDbStr = "--.- dB";
    private int cachedRightDbTenths = Integer.MIN_VALUE;
    private String cachedRightDbStr = "--.- dB";
    private int cachedBpmInt = Integer.MIN_VALUE;
    private String cachedBpmStr = "-- BPM";
    private int cachedGainLTenths = Integer.MIN_VALUE;
    private String cachedGainLStr = "0.0dB";
    private int cachedGainRTenths = Integer.MIN_VALUE;
    private String cachedGainRStr = "0.0dB";

    private final float[] targetSpec = new float[SPEC_COLS];
    private final float[] currentSpec = new float[SPEC_COLS];
    private final float[] peakSpec = new float[SPEC_COLS];

    private boolean isPlaying = false;
    private float targetLeft = 0.06f;
    private float targetRight = 0.06f;
    private float targetPeakLeft = 0.06f;
    private float targetPeakRight = 0.06f;
    private float currentLeft = 0.06f;
    private float currentRight = 0.06f;
    private float peakHoldLeft = 0.06f;
    private float peakHoldRight = 0.06f;

    private float leftAvgDb = -48.0f;
    private float rightAvgDb = -48.0f;
    private float clipFlashIntensity = 0f;
    private long lastClipTriggerMs = 0L;
    private int clipEventCount = 0;

    private int sampleRateHz = 44100;
    private int bitDepth = 24;
    private String modeTitle = "DISCO MODE";

    // Gain L / R knobs (-12.0dB .. +18.0dB unified manual gain, default 0.0dB)
    private float gainLDb = 0.0f;
    private float gainRDb = 0.0f;
    private int activeTouchKnob = TOUCH_NONE;
    private float lastTouchY = 0f;
    private long lastKnobTapMs = 0L;
    private int lastTapKnob = TOUCH_NONE;
    private OnGainKnobsListener gainKnobsListener;
    private OnQuickModeClickListener quickModeListener;
    private int activeQuickMode = QUICK_CLEAN_4K;
    private float liveBpm = 0.0f;
    private int pressedQuickMode = QUICK_NONE;
    private long quickPressStartMs = 0L;
    private StudioLedButtonHelper ledButtonHelper;

    private long lastSpectrumTimeMs = 0L;
    private long lastAnimFrameMs = 0L;
    private float phase = 0f;
    private float density = 1f;
    private float glowIntensityScale = 1.0f;
    private long frameIntervalMs = 16L;
    private boolean externallyDriven60fps = false;

    // Calibrated 120Hz Sub-Bass LED Meter state (0..1) + live hardware route ("speaker", "wired", "bluetooth")
    private static final int BASS_LED_COUNT = 24;
    private float targetBassLevel = 0f;
    private float currentBassLevel = 0f;
    private float peakBassHold = 0f;
    private float bassPowerNorm = 0f;
    private float liveBassDb = -48.0f;
    private float outputVolumeScale = 1.0f;
    private String outputDeviceKey = "speaker";
    private String bluetoothBadgeText;
    private int cachedBassDbTenths = Integer.MIN_VALUE;
    private String cachedBassDbStr = "--.-dB";

    private final Runnable frameRunnable = this::invalidate;

    public DiscoVuGlassView(Context context) {
        super(context);
        init(context);
    }

    public DiscoVuGlassView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public DiscoVuGlassView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        ledButtonHelper = new StudioLedButtonHelper(density);

        outerGlassPaint.setStyle(Paint.Style.FILL);
        outerRimPaint.setStyle(Paint.Style.STROKE);
        outerRimPaint.setStrokeWidth(2.0f * density);

        innerBevelPaint.setStyle(Paint.Style.STROKE);
        innerBevelPaint.setStrokeWidth(1.0f * density);
        innerBevelPaint.setColor(0x66E2E8F0);

        screwBodyPaint.setStyle(Paint.Style.FILL);
        screwBodyPaint.setColor(0xFF94A3B8);
        screwRimPaint.setStyle(Paint.Style.STROKE);
        screwRimPaint.setStrokeWidth(1.0f * density);
        screwRimPaint.setColor(0xFFE2E8F0);
        screwSlotPaint.setStyle(Paint.Style.STROKE);
        screwSlotPaint.setStrokeWidth(1.2f * density);
        screwSlotPaint.setColor(0xFF1E293B);

        dialBgLeftPaint.setStyle(Paint.Style.FILL);
        dialBgRightPaint.setStyle(Paint.Style.FILL);

        dialBorderPaint.setStyle(Paint.Style.STROKE);
        dialBorderPaint.setStrokeWidth(1.3f * density);
        dialBorderPaint.setColor(0xAAFFFFFF);

        dialGlassGlossPaint.setStyle(Paint.Style.FILL);

        channelLabelPaint.setColor(0x99FFFFFF);
        channelLabelPaint.setTextSize(15.5f * density);
        channelLabelPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));

        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeCap(Paint.Cap.ROUND);

        scaleTextPaint.setTextAlign(Paint.Align.CENTER);
        scaleTextPaint.setTextSize(7.8f * density);
        scaleTextPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));

        pkMarkerPaint.setStyle(Paint.Style.FILL);
        pkMarkerPaint.setColor(0xFFF59E0B);
        pkMarkerPaint.setTextAlign(Paint.Align.CENTER);
        pkMarkerPaint.setTextSize(6.5f * density);
        pkMarkerPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));

        pkNeedlePaint.setStyle(Paint.Style.STROKE);
        pkNeedlePaint.setStrokeCap(Paint.Cap.ROUND);
        pkNeedlePaint.setStrokeWidth(1.1f * density);
        pkNeedlePaint.setColor(0xCCFBBF24);

        needleGlowPaint.setStyle(Paint.Style.STROKE);
        needleGlowPaint.setStrokeCap(Paint.Cap.ROUND);
        needleGlowPaint.setStrokeWidth(4.0f * density);

        needlePaint.setStyle(Paint.Style.STROKE);
        needlePaint.setStrokeCap(Paint.Cap.ROUND);
        needlePaint.setStrokeWidth(1.7f * density);
        needlePaint.setColor(0xFFFFFFFF);

        avgBoxBgPaint.setStyle(Paint.Style.FILL);
        avgBoxBgPaint.setColor(0xEE070913);

        avgBoxBorderPaint.setStyle(Paint.Style.STROKE);
        avgBoxBorderPaint.setStrokeWidth(1.1f * density);
        avgBoxBorderPaint.setColor(0xAA94A3B8);

        avgHeaderPaint.setTextAlign(Paint.Align.CENTER);
        avgHeaderPaint.setColor(0xFF94A3B8);
        avgHeaderPaint.setTextSize(5.8f * density);
        avgHeaderPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        avgHeaderPaint.setLetterSpacing(0.08f);

        avgValuePaint.setTextAlign(Paint.Align.CENTER);
        avgValuePaint.setColor(0xFFF8FAFC);
        avgValuePaint.setTextSize(9.8f * density);
        avgValuePaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));

        clipHaloPaint.setStyle(Paint.Style.FILL);
        clipLedPaint.setStyle(Paint.Style.FILL);
        clipTextPaint.setTextAlign(Paint.Align.CENTER);
        clipTextPaint.setTextSize(6.6f * density);
        clipTextPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));

        specTrayPaint.setStyle(Paint.Style.FILL);
        specTrayPaint.setColor(0xAA060914);

        specTrayBorderPaint.setStyle(Paint.Style.STROKE);
        specTrayBorderPaint.setStrokeWidth(1.1f * density);
        specTrayBorderPaint.setColor(0x88CBD5E1);

        ledCellPaint.setStyle(Paint.Style.FILL);
        peakCapPaint.setStyle(Paint.Style.FILL);
        peakCapPaint.setColor(0xFFF8FAFC);

        captionTextPaint.setTextAlign(Paint.Align.CENTER);
        captionTextPaint.setColor(0xCC94A3B8);
        captionTextPaint.setTextSize(6.4f * density);
        captionTextPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        captionTextPaint.setLetterSpacing(0.08f);

        pillBgPaint.setStyle(Paint.Style.FILL);
        pillBgPaint.setColor(0xC8141526);

        pillBorderPaint.setStyle(Paint.Style.STROKE);
        pillBorderPaint.setStrokeWidth(1.2f * density);
        pillBorderPaint.setColor(0xBBFFFFFF);

        discoTitlePaint.setTextAlign(Paint.Align.CENTER);
        discoTitlePaint.setColor(0xFFFFFFFF);
        discoTitlePaint.setTextSize(12.2f * density);
        discoTitlePaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        discoTitlePaint.setLetterSpacing(0.11f);

        discoSubPaint.setTextAlign(Paint.Align.CENTER);
        discoSubPaint.setColor(0xFFE2E8F0);
        discoSubPaint.setTextSize(7.6f * density);
        discoSubPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));

        discoMetaPaint.setTextAlign(Paint.Align.CENTER);
        discoMetaPaint.setColor(0xAA94A3B8);
        discoMetaPaint.setTextSize(6.2f * density);
        discoMetaPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        discoMetaPaint.setLetterSpacing(0.06f);

        knobMetalPaint.setStyle(Paint.Style.FILL);
        knobRimPaint.setStyle(Paint.Style.STROKE);
        knobRimPaint.setStrokeWidth(1.3f * density);
        knobRimPaint.setColor(0xDDE2E8F0);

        knobPointerPaint.setStyle(Paint.Style.STROKE);
        knobPointerPaint.setStrokeCap(Paint.Cap.ROUND);
        knobPointerPaint.setStrokeWidth(2.0f * density);
        knobPointerPaint.setColor(0xFF0F172A);

        knobGlowDotPaint.setStyle(Paint.Style.FILL);

        knobLabelPaint.setTextAlign(Paint.Align.CENTER);
        knobLabelPaint.setColor(0xFFE2E8F0);
        knobLabelPaint.setTextSize(6.8f * density);
        knobLabelPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        knobLabelPaint.setLetterSpacing(0.06f);

        knobValPaint.setTextAlign(Paint.Align.CENTER);
        knobValPaint.setTextSize(6.3f * density);
        knobValPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));

        quickBtnFillPaint.setStyle(Paint.Style.FILL);
        quickBtnBorderPaint.setStyle(Paint.Style.STROKE);
        quickBtnBorderPaint.setStrokeWidth(1.35f * density);
        quickBtnTitlePaint.setTextAlign(Paint.Align.CENTER);
        quickBtnTitlePaint.setTextSize(8.4f * density);
        quickBtnTitlePaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        quickBtnTitlePaint.setLetterSpacing(0.05f);
        quickBtnSubPaint.setTextAlign(Paint.Align.CENTER);
        quickBtnSubPaint.setTextSize(6.4f * density);
        quickBtnSubPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));

        bassTrayPaint.setStyle(Paint.Style.FILL);
        bassTrayPaint.setColor(0xEE080B12);
        bassTrayBorderPaint.setStyle(Paint.Style.STROKE);
        bassTrayBorderPaint.setStrokeWidth(1.0f * density);
        bassTrayBorderPaint.setColor(0x8864748B);
        bassLedPaint.setStyle(Paint.Style.FILL);
        bassHaloPaint.setStyle(Paint.Style.FILL);
        bassBadgePaint.setStyle(Paint.Style.FILL);
        bassLabelPaint.setTextAlign(Paint.Align.CENTER);
        bassLabelPaint.setTextSize(6.3f * density);
        bassLabelPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        bassLabelPaint.setLetterSpacing(0.05f);
        bassPctPaint.setTextAlign(Paint.Align.RIGHT);
        bassPctPaint.setTextSize(7.1f * density);
        bassPctPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));

        for (int i = 0; i < SPEC_COLS; i++) {
            targetSpec[i] = 0.08f;
            currentSpec[i] = 0.08f;
            peakSpec[i] = 0.10f;
        }
    }

    public void setThemeSkin(@Nullable UiStyleMode mode) {
        UiStyleMode safe = mode != null ? mode : UiStyleMode.NEON_COSMIC;
        if (this.themeSkin == safe) return;
        this.themeSkin = safe;
        if (getWidth() > 0 && getHeight() > 0) {
            rebuildThemeShaders(getWidth(), getHeight());
        }
        if (isShown()) invalidate();
    }

    public void setGlowIntensityScale(float scale) {
        float clamped = Math.max(0.25f, Math.min(1.50f, scale));
        if (Math.abs(this.glowIntensityScale - clamped) < 0.01f) return;
        this.glowIntensityScale = clamped;
        if (isShown()) invalidate();
    }

    public void setTargetFps(int fps) {
        int clamped = Math.max(18, Math.min(60, fps));
        this.frameIntervalMs = Math.max(16L, Math.round(1000.0 / clamped));
    }

    public void setSampleRateHz(int sampleRateHz) {
        this.sampleRateHz = sampleRateHz > 0 ? sampleRateHz : 44100;
        if (isShown()) invalidate();
    }

    public void setBitDepth(int bitDepth) {
        this.bitDepth = bitDepth > 0 ? bitDepth : 24;
        if (isShown()) invalidate();
    }

    public void setModeTitle(@Nullable String title) {
        this.modeTitle = (title != null && !title.trim().isEmpty())
                ? title.trim().toUpperCase(Locale.US)
                : "DISCO MODE";
        if (isShown()) invalidate();
    }

    public void setGainKnobs(float gainLDb, float gainRDb) {
        this.gainLDb = Math.max(-12f, Math.min(18f, gainLDb));
        this.gainRDb = Math.max(-12f, Math.min(18f, gainRDb));
        if (isShown()) invalidate();
    }

    public float getGainLDb() { return gainLDb; }
    public float getGainRDb() { return gainRDb; }

    public void setOnGainKnobsListener(OnGainKnobsListener listener) {
        this.gainKnobsListener = listener;
    }

    public void setOnQuickModeClickListener(OnQuickModeClickListener listener) {
        this.quickModeListener = listener;
    }

    public void setQuickModeState(int activeQuickMode, float liveBpm) {
        float nextBpm = (liveBpm >= 50f && liveBpm <= 220f) ? liveBpm : 0f;
        boolean changed = this.activeQuickMode != activeQuickMode
                || Math.abs(this.liveBpm - nextBpm) >= 0.5f;
        this.activeQuickMode = activeQuickMode;
        this.liveBpm = nextBpm;
        if (changed && isShown()) {
            postInvalidateOnAnimation();
        }
    }

    private boolean isVisibleInViewport() {
        return isShown() && (!isAttachedToWindow()
                || (getWindowVisibility() == VISIBLE && getLocalVisibleRect(viewportRect)));
    }

    public void setExternallyDriven60fps(boolean external) {
        this.externallyDriven60fps = external;
        if (external) {
            removeCallbacks(frameRunnable);
        }
    }

    public void stepUnifiedRenderFrame() {
        if (isVisibleInViewport() && getVisibility() == VISIBLE) {
            invalidate();
        }
    }

    public void setPlaying(boolean playing) {
        if (this.isPlaying == playing) return;
        this.isPlaying = playing;
        lastAnimFrameMs = 0L;
        if (playing && !externallyDriven60fps && isVisibleInViewport()) {
            removeCallbacks(frameRunnable);
            postOnAnimation(frameRunnable);
        } else if (!playing) {
            // One frame to start the backlight fade-out; onDraw keeps
            // scheduling while the lamp is still dimming.
            removeCallbacks(frameRunnable);
            if (isVisibleInViewport()) postOnAnimation(frameRunnable);
        }
    }

    /**
     * leftAvgDb/rightAvgDb are per-channel VU units from the unified tap
     * (0 VU = -10.5 dBFS RMS, true stereo: each from its own samples).
     * clipDetected must be frame.clipDetected (real sample/TP clip) ONLY:
     * feeding limiter activity here lights CLIP continuously at low AVG.
     * CLIP stays lit exactly 200 ms after the last clip input, then off.
     */
    public void updateMeterTelemetry(float leftAvgDb, float rightAvgDb, boolean clipDetected, int bitDepth) {
        this.leftAvgDb = leftAvgDb;
        this.rightAvgDb = rightAvgDb;
        if (bitDepth > 0) this.bitDepth = bitDepth;
        long now = SystemClock.uptimeMillis();
        if (clipDetected) {
            if (now >= lastClipTriggerMs + 200L) clipEventCount++;
            this.lastClipTriggerMs = now;
            this.clipFlashIntensity = 1.0f;
        }
    }

    public int getClipEventCount() {
        return clipEventCount;
    }

    public void updateStereoSpectrum(
            @Nullable float[] bars,
            float energy,
            float leftLevel,
            float rightLevel,
            int sampleRateHz) {
        float estBass = energy * 0.9f;
        if (bars != null && bars.length >= 6) {
            float sum = 0f;
            for (int i = 0; i < 6; i++) sum += bars[i];
            estBass = sum / 6f;
        }
        updateStereoSpectrum(bars, energy, leftLevel, rightLevel, estBass, sampleRateHz);
    }

    public void setOutputDeviceMode(@Nullable String deviceKey) {
        String safe = (deviceKey != null && !deviceKey.trim().isEmpty())
                ? deviceKey.trim().toLowerCase(Locale.US)
                : "speaker";
        if (safe.equals(this.outputDeviceKey)) return;
        this.outputDeviceKey = safe;
        if (isShown()) postInvalidateOnAnimation();
    }

    public void setBassPowerPercent(int bassPowerPercent) {
        float clamped = Math.max(0f, Math.min(1f, bassPowerPercent / 100f));
        this.bassPowerNorm = clamped;
    }

    public void setBassTelemetry(int bassPowerPercent, float bassDb, float volumeScale) {
        this.bassPowerNorm = Math.max(0f, Math.min(1f, bassPowerPercent / 100f));
        this.liveBassDb = bassDb;
        this.outputVolumeScale = Math.max(0f, Math.min(1f, volumeScale));
    }

    public void updateStereoSpectrum(
            @Nullable float[] bars,
            float energy,
            float leftLevel,
            float rightLevel,
            float bassEnergy,
            int sampleRateHz) {
        if (sampleRateHz > 0) {
            this.sampleRateHz = sampleRateHz;
        }
        float clampedBass = Math.max(0f, Math.min(1f, bassEnergy));
        float clampedLeft = Math.max(0f, Math.min(1f, leftLevel));
        float clampedRight = Math.max(0f, Math.min(1f, rightLevel));
        if (outputVolumeScale <= 0.005f) {
            this.targetBassLevel = 0f;
        } else if (liveBassDb > -47f) {
            this.targetBassLevel = Math.max(0f, Math.min(1f,
                    com.powermusic.audio.AudioSpectrumTapProcessor.bassDbToScaleNorm(liveBassDb)));
        } else {
            this.targetBassLevel = Math.max(0f, Math.min(1f, Math.max(clampedBass, bassPowerNorm)));
        }
        // Needles from per-channel VU dB on the calibrated scale; no max/mono mixing.
        // CLIP is never inferred from needle position.
        this.targetLeft = leftAvgDb > -45f
                ? com.powermusic.audio.AudioSpectrumTapProcessor.vuDbToScaleNorm(leftAvgDb)
                : clampedLeft;
        this.targetRight = rightAvgDb > -45f
                ? com.powermusic.audio.AudioSpectrumTapProcessor.vuDbToScaleNorm(rightAvgDb)
                : clampedRight;
        this.targetPeakLeft = this.targetLeft;
        this.targetPeakRight = this.targetRight;

        if (bars != null && bars.length > 0) {
            for (int c = 0; c < SPEC_COLS; c++) {
                int idx = Math.min(bars.length - 1, Math.round((c / (float) (SPEC_COLS - 1)) * (bars.length - 1)));
                targetSpec[c] = Math.max(0f, Math.min(1f, bars[idx]));
            }
        } else {
            for (int c = 0; c < SPEC_COLS; c++) {
                targetSpec[c] = Math.max(0f, Math.min(1f, energy));
            }
        }
        lastSpectrumTimeMs = SystemClock.uptimeMillis();
        if (!externallyDriven60fps && isVisibleInViewport() && getVisibility() == VISIBLE) {
            postInvalidateOnAnimation();
        }
    }

    /**
     * Legacy mono-energy input: both needles show the SAME mono value by definition.
     * Prefer updateStereoSpectrum + updateMeterTelemetry for true stereo.
     */
    public void updateSpectrum(@Nullable float[] bars, float energy) {
        float balanced = Math.max(0f, Math.min(1f, energy));
        targetLeft = balanced;
        targetRight = balanced;
        if (bars != null && bars.length > 0) {
            for (int c = 0; c < SPEC_COLS; c++) {
                int idx = Math.min(bars.length - 1, Math.round((c / (float) (SPEC_COLS - 1)) * (bars.length - 1)));
                targetSpec[c] = Math.max(0f, Math.min(1f, bars[idx]));
            }
        }
        lastSpectrumTimeMs = SystemClock.uptimeMillis();
        if (!externallyDriven60fps && isVisibleInViewport() && getVisibility() == VISIBLE) {
            postInvalidateOnAnimation();
        }
    }

    private void scheduleNextFrame(long frameStartMs) {
        if (externallyDriven60fps && isPlaying) return;
        removeCallbacks(frameRunnable);
        long elapsed = SystemClock.uptimeMillis() - frameStartMs;
        long delay = Math.max(1L, frameIntervalMs - elapsed);
        postDelayed(frameRunnable, delay);
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && isPlaying && !externallyDriven60fps && isVisibleInViewport()) {
            lastAnimFrameMs = 0L;
            removeCallbacks(frameRunnable);
            postOnAnimation(frameRunnable);
        } else if (visibility != VISIBLE) {
            removeCallbacks(frameRunnable);
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE && isPlaying && !externallyDriven60fps && isVisibleInViewport()) {
            lastAnimFrameMs = 0L;
            removeCallbacks(frameRunnable);
            postOnAnimation(frameRunnable);
        } else if (visibility != VISIBLE) {
            removeCallbacks(frameRunnable);
            lastAnimFrameMs = 0L;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(frameRunnable);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        rebuildThemeShaders(w, h);
    }

    private void rebuildThemeShaders(int w, int h) {
        if (w <= 0 || h <= 0) return;
        float dialY = h * 0.36f;
        float dialR = Math.max(w * 0.34f, h * 0.38f);

        if (themeSkin == UiStyleMode.INDUSTRIAL_STEEL) {
            outerGlassPaint.setShader(new LinearGradient(
                    0, 0, w, h,
                    new int[]{0xF2272C33, 0xF21B1F24, 0xF5121519},
                    null,
                    Shader.TileMode.CLAMP
            ));
            outerRimPaint.setShader(new LinearGradient(
                    0, 0, w, h,
                    new int[]{0xFF7B848E, 0xFF475569, 0xFF6B7280},
                    null,
                    Shader.TileMode.CLAMP
            ));
            innerBevelPaint.setColor(0x559CA3AF);
            dialBgLeftPaint.setShader(new RadialGradient(
                    w * 0.27f, dialY, dialR,
                    new int[]{0xFFFDF3DC, 0xFFE6CE9F, 0xFFB89B6A},
                    new float[]{0f, 0.58f, 1f},
                    Shader.TileMode.CLAMP
            ));
            dialBgRightPaint.setShader(new RadialGradient(
                    w * 0.73f, dialY, dialR,
                    new int[]{0xFFFCE7C8, 0xFFFCA5A5, 0xFFDC2626},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP
            ));
            dialBorderPaint.setColor(0xCC6B5335);
            specTrayPaint.setColor(0xEE070503);
            specTrayBorderPaint.setColor(0x9970583A);
            pillBgPaint.setColor(0xE816191E);
            pillBorderPaint.setColor(0x995A636E);
        } else if (themeSkin == UiStyleMode.RED_HELL) {
            outerGlassPaint.setShader(new LinearGradient(
                    0, 0, w, h,
                    new int[]{0xF4180405, 0xF40D0203, 0xF6070101},
                    null,
                    Shader.TileMode.CLAMP
            ));
            outerRimPaint.setShader(new LinearGradient(
                    0, 0, w, h,
                    new int[]{0xFFEF4444, 0xFFF97316, 0xFFDC2626},
                    null,
                    Shader.TileMode.CLAMP
            ));
            innerBevelPaint.setColor(0x55EF4444);
            dialBgLeftPaint.setShader(new RadialGradient(
                    w * 0.27f, dialY, dialR,
                    new int[]{0xCC3B0909, 0xD81A0404, 0xEE080101},
                    new float[]{0f, 0.56f, 1f},
                    Shader.TileMode.CLAMP
            ));
            dialBgRightPaint.setShader(new RadialGradient(
                    w * 0.73f, dialY, dialR,
                    new int[]{0xCC450A0A, 0xD81D0404, 0xEE080101},
                    new float[]{0f, 0.56f, 1f},
                    Shader.TileMode.CLAMP
            ));
            dialBorderPaint.setColor(0xCCEF4444);
            specTrayPaint.setColor(0xDC0B0202);
            specTrayBorderPaint.setColor(0xAAEF4444);
            pillBgPaint.setColor(0xE0140304);
            pillBorderPaint.setColor(0xBBF97316);
        } else if (themeSkin == UiStyleMode.CYBERPUNK_NEON) {
            outerGlassPaint.setShader(new LinearGradient(
                    0, 0, w, h,
                    new int[]{0xEE0B081B, 0xF0060410, 0xF404020B},
                    null,
                    Shader.TileMode.CLAMP
            ));
            outerRimPaint.setShader(new LinearGradient(
                    0, 0, w, h,
                    new int[]{0xFF00F0FF, 0xFF8B5CF6, 0xFFFF2EF5},
                    null,
                    Shader.TileMode.CLAMP
            ));
            innerBevelPaint.setColor(0x4400F0FF);
            dialBgLeftPaint.setShader(new RadialGradient(
                    w * 0.27f, dialY, dialR,
                    new int[]{0x990284C7, 0xCC06162E, 0xEE040614},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP
            ));
            dialBgRightPaint.setShader(new RadialGradient(
                    w * 0.73f, dialY, dialR,
                    new int[]{0x99DB2777, 0xCC240724, 0xEE0C0314},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP
            ));
            dialBorderPaint.setColor(0xBB00F0FF);
            specTrayPaint.setColor(0xD8050310);
            specTrayBorderPaint.setColor(0xAA8B5CF6);
            pillBgPaint.setColor(0xD8080515);
            pillBorderPaint.setColor(0xAAFF2EF5);
        } else if (themeSkin == UiStyleMode.STUDIO_MASTER) {
            outerGlassPaint.setShader(new LinearGradient(
                    0, 0, w, h,
                    new int[]{0xF21E232A, 0xF2151920, 0xF60D1015},
                    null,
                    Shader.TileMode.CLAMP
            ));
            outerRimPaint.setShader(new LinearGradient(
                    0, 0, w, h,
                    new int[]{0xCCD4AF37, 0x8894A3B8, 0xCCB45309},
                    null,
                    Shader.TileMode.CLAMP
            ));
            innerBevelPaint.setColor(0x44D4AF37);
            dialBgLeftPaint.setShader(new RadialGradient(
                    w * 0.27f, dialY, dialR,
                    new int[]{0xCC115E59, 0xD80A2E2E, 0xEE071416},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP
            ));
            dialBgRightPaint.setShader(new RadialGradient(
                    w * 0.73f, dialY, dialR,
                    new int[]{0xCC7F1D3A, 0xD83B0B1A, 0xEE18060C},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP
            ));
            dialBorderPaint.setColor(0x99D4AF37);
            specTrayPaint.setColor(0xDD0B0E12);
            specTrayBorderPaint.setColor(0x88D4AF37);
            pillBgPaint.setColor(0xE013171D);
            pillBorderPaint.setColor(0x99D4AF37);
        } else if (themeSkin == UiStyleMode.LUXURY_GOLD) {
            outerGlassPaint.setShader(new LinearGradient(
                    0, 0, w, h,
                    new int[]{0xF6110D06, 0xF60A0803, 0xFA050402},
                    null,
                    Shader.TileMode.CLAMP
            ));
            outerRimPaint.setShader(new LinearGradient(
                    0, 0, w, h,
                    new int[]{0xFFF5D061, 0xFFD4AF37, 0xFFB48811},
                    null,
                    Shader.TileMode.CLAMP
            ));
            innerBevelPaint.setColor(0x55D4AF37);
            dialBgLeftPaint.setShader(new RadialGradient(
                    w * 0.27f, dialY, dialR,
                    new int[]{0xBB423309, 0xD81B1505, 0xEE080602},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP
            ));
            dialBgRightPaint.setShader(new RadialGradient(
                    w * 0.73f, dialY, dialR,
                    new int[]{0xBB4A3508, 0xD81E1604, 0xEE080602},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP
            ));
            dialBorderPaint.setColor(0xCCD4AF37);
            specTrayPaint.setColor(0xEB070502);
            specTrayBorderPaint.setColor(0xAAD4AF37);
            pillBgPaint.setColor(0xEB0A0803);
            pillBorderPaint.setColor(0xCCD4AF37);
        } else if (themeSkin == UiStyleMode.DARK_MINIMAL) {
            outerGlassPaint.setShader(null);
            outerGlassPaint.setColor(0xFF020203);
            outerRimPaint.setShader(null);
            outerRimPaint.setColor(0x66E2E8F0);
            innerBevelPaint.setColor(0x28E2E8F0);
            dialBgLeftPaint.setShader(null);
            dialBgLeftPaint.setColor(0xFF040406);
            dialBgRightPaint.setShader(null);
            dialBgRightPaint.setColor(0xFF040406);
            dialBorderPaint.setColor(0x55E2E8F0);
            specTrayPaint.setColor(0xFF030304);
            specTrayBorderPaint.setColor(0x55E2E8F0);
            pillBgPaint.setColor(0xFF050507);
            pillBorderPaint.setColor(0x55E2E8F0);
        } else if (themeSkin == UiStyleMode.POWER_3D) {
            outerGlassPaint.setShader(new LinearGradient(
                    0, 0, w, h,
                    new int[]{0xFF28303C, 0xFF212934, 0xFF1B222C},
                    null,
                    Shader.TileMode.CLAMP
            ));
            outerRimPaint.setShader(new LinearGradient(
                    0, 0, w, h,
                    new int[]{0xCC35E0FF, 0xCC9B6BFF, 0xCCFF4FD8, 0xCC35E0FF},
                    null,
                    Shader.TileMode.CLAMP
            ));
            innerBevelPaint.setColor(0x44FFFFFF);
            dialBgLeftPaint.setShader(new RadialGradient(
                    w * 0.27f, dialY, dialR,
                    new int[]{0xAA35E0FF, 0xD0132536, 0xEE0D1117},
                    new float[]{0f, 0.56f, 1f},
                    Shader.TileMode.CLAMP
            ));
            dialBgRightPaint.setShader(new RadialGradient(
                    w * 0.73f, dialY, dialR,
                    new int[]{0xAAFF4FD8, 0xD02A1230, 0xEE0D1117},
                    new float[]{0f, 0.56f, 1f},
                    Shader.TileMode.CLAMP
            ));
            dialBorderPaint.setColor(0xBB35E0FF);
            specTrayPaint.setColor(0xE80D1117);
            specTrayBorderPaint.setColor(0x8835E0FF);
            pillBgPaint.setColor(0xE81B222C);
            pillBorderPaint.setColor(0xAAFF4FD8);
        } else {
            outerGlassPaint.setShader(new LinearGradient(
                    0, 0, w, h,
                    new int[]{0xC81E243B, 0xD80D1120, 0xC82B1938},
                    null,
                    Shader.TileMode.CLAMP
            ));
            outerRimPaint.setShader(new LinearGradient(
                    0, 0, w, h,
                    new int[]{0xFF67E8F9, 0xFFF8FAFC, 0xFFF472B6, 0xFFA78BFA},
                    null,
                    Shader.TileMode.CLAMP
            ));
            innerBevelPaint.setColor(0x66E2E8F0);
            dialBgLeftPaint.setShader(new RadialGradient(
                    w * 0.27f, dialY, dialR,
                    new int[]{0xE038BDF8, 0xBF0284C7, 0xAA0F172A},
                    new float[]{0f, 0.56f, 1f},
                    Shader.TileMode.CLAMP
            ));
            dialBgRightPaint.setShader(new RadialGradient(
                    w * 0.73f, dialY, dialR,
                    new int[]{0xE0F43F5E, 0xBFBE185D, 0xAA1E112A},
                    new float[]{0f, 0.56f, 1f},
                    Shader.TileMode.CLAMP
            ));
            dialBorderPaint.setColor(0xAAFFFFFF);
            specTrayPaint.setColor(0xAA060914);
            specTrayBorderPaint.setColor(0x88CBD5E1);
            pillBgPaint.setColor(0xC8141526);
            pillBorderPaint.setColor(0xBBFFFFFF);
        }

        dialGlassGlossPaint.setShader(new LinearGradient(
                0, 0, 0, h * 0.42f,
                new int[]{0x38FFFFFF, 0x05FFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP
        ));

        knobMetalPaint.setShader(new LinearGradient(
                0, 0, 26f * density, 26f * density,
                new int[]{0xFFF1F5F9, 0xFF94A3B8, 0xFF475569},
                null,
                Shader.TileMode.MIRROR
        ));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        long now = SystemClock.uptimeMillis();
        if (lastAnimFrameMs == 0L) lastAnimFrameMs = now;
        float dt = Math.min(0.05f, Math.max(0.001f, (now - lastAnimFrameMs) / 1000f));
        lastAnimFrameMs = now;

        // No idle oscillation and no second smoothing stage: ballistics are unified
        // in the tap, silence/stale input rests at scale start.
        if (!isPlaying || now - lastSpectrumTimeMs > 900L) {
            targetLeft = 0f;
            targetRight = 0f;
            targetPeakLeft = 0f;
            targetPeakRight = 0f;
            targetBassLevel = 0f;
            if (!isPlaying) {
                bassPowerNorm = 0f;
                liveBassDb = -48.0f;
                leftAvgDb = -48.0f;
                rightAvgDb = -48.0f;
            }
            for (int c = 0; c < SPEC_COLS; c++) {
                targetSpec[c] = 0f;
            }
        }
        lampFading = backlightLeft.update(dt, isPlaying);
        backlightRight.update(dt, isPlaying);
        currentLeft = targetLeft;
        currentRight = targetRight;
        currentBassLevel = targetBassLevel;

        // Peak hold decay for L & R analog dials + Bass LED strip
        float lPeakSource = Math.max(currentLeft, targetPeakLeft);
        if (lPeakSource >= peakHoldLeft) {
            peakHoldLeft = lPeakSource;
        } else {
            peakHoldLeft = Math.max(currentLeft, peakHoldLeft - dt * 0.20f);
        }
        float rPeakSource = Math.max(currentRight, targetPeakRight);
        if (rPeakSource >= peakHoldRight) {
            peakHoldRight = rPeakSource;
        } else {
            peakHoldRight = Math.max(currentRight, peakHoldRight - dt * 0.20f);
        }
        if (currentBassLevel >= peakBassHold) {
            peakBassHold = currentBassLevel;
        } else {
            peakBassHold = Math.max(currentBassLevel, peakBassHold - dt * 0.20f);
        }

        // CLIP LED: lit exactly 200 ms after the last real clip input, then OFF.
        // (Previously a 200 ms hold plus ~360 ms fade tail kept it glowing at low AVG.)
        clipFlashIntensity = (lastClipTriggerMs > 0L && now - lastClipTriggerMs < 200L)
                ? 1.0f : 0f;

        // 32-band bars + floating peak holds
        for (int c = 0; c < SPEC_COLS; c++) {
            currentSpec[c] = targetSpec[c];
            if (currentSpec[c] >= peakSpec[c]) {
                peakSpec[c] = currentSpec[c];
            } else {
                peakSpec[c] = Math.max(currentSpec[c], peakSpec[c] - dt * 0.20f);
            }
        }

        // 1. Acrylic Chrome Outer Rack Housing + 4 Corner Screws
        boolean isSteel = (themeSkin == UiStyleMode.INDUSTRIAL_STEEL);
        float pad = 2.5f * density;
        outerRect.set(pad, pad, w - pad, h - pad);
        float outerCorner = (isSteel ? 10f : 20f) * density;
        canvas.drawRoundRect(outerRect, outerCorner, outerCorner, outerGlassPaint);
        if (isSteel) {
            int step = Math.max(4, Math.round(3.8f * density));
            for (int y = Math.round(outerRect.top + 5f * density); y < outerRect.bottom - 5f * density; y += step) {
                innerBevelPaint.setColor(((y / step) & 1) == 0 ? 0x0BFFFFFF : 0x10000000);
                canvas.drawLine(outerRect.left + 4f * density, y, outerRect.right - 4f * density, y, innerBevelPaint);
            }
            innerBevelPaint.setColor(0x559CA3AF);
        }
        canvas.drawRoundRect(outerRect, outerCorner, outerCorner, outerRimPaint);

        innerRect.set(pad + 4.5f * density, pad + 4.5f * density, w - pad - 4.5f * density, h - pad - 4.5f * density);
        canvas.drawRoundRect(innerRect, (isSteel ? 7f : 16f) * density, (isSteel ? 7f : 16f) * density, innerBevelPaint);

        float screwInset = (isSteel ? 9.5f : 11f) * density;
        drawCornerScrew(canvas, screwInset, screwInset, 32f);
        drawCornerScrew(canvas, w - screwInset, screwInset, -18f);
        drawCornerScrew(canvas, screwInset, h - screwInset, 72f);
        drawCornerScrew(canvas, w - screwInset, h - screwInset, 12f);

        // 2. Left & Right Illuminated Glass VU Dials
        float contentPad = 12f * density;
        float dialGap = 8f * density;
        float dialTop = pad + 10f * density;
        float dialBottom = h * 0.480f;
        float dialW = (w - contentPad * 2f - dialGap) * 0.5f;

        leftDialRect.set(contentPad, dialTop, contentPad + dialW, dialBottom);
        rightDialRect.set(contentPad + dialW + dialGap, dialTop, w - contentPad, dialBottom);

        float lDbDisp = isPlaying ? leftAvgDb : -48.0f;
        float rDbDisp = isPlaying ? rightAvgDb : -48.0f;
        drawVuDial(canvas, leftDialRect, "L", currentLeft, peakHoldLeft, lDbDisp, false);
        drawVuDial(canvas, rightDialRect, "R", currentRight, peakHoldRight, rDbDisp, true);
        drawDialGlass(canvas, leftDialRect, false);
        drawDialGlass(canvas, rightDialRect, true);

        // 2.5 Calibrated 120Hz Hardware Bass LED Level Indicator (HP/BT/SPK + 24 Green->Yellow->Red LEDs + dB + MAX)
        float bassTop = dialBottom + 5.0f * density;
        float bassHeight = 25.0f * density;
        bassMeterRect.set(contentPad, bassTop, w - contentPad, bassTop + bassHeight);
        drawBassLedMeter(canvas, bassMeterRect, isSteel);

        // 3. 32-Band Spectrum Analyzer + Peak Hold
        float trayTop = bassMeterRect.bottom + 5.0f * density;
        float trayBottom = h * 0.750f;
        specTrayRect.set(contentPad, trayTop, w - contentPad, trayBottom);
        canvas.drawRoundRect(specTrayRect, (isSteel ? 4f : 7f) * density, (isSteel ? 4f : 7f) * density, specTrayPaint);
        canvas.drawRoundRect(specTrayRect, (isSteel ? 4f : 7f) * density, (isSteel ? 4f : 7f) * density, specTrayBorderPaint);
        drawHorizontalSpectrum(canvas, specTrayRect);

        canvas.drawText("120Hz SUB-BASS METER • 32-BAND SPECTRUM ANALYZER", w * 0.5f, trayBottom + 8.0f * density, captionTextPaint);

        // 4. Bottom Flanks: GAIN L Knob + 3 Quick-Mode Buttons + GAIN R Knob
        float bottomTop = trayBottom + 12f * density;
        float bottomBottom = h - pad - 5f * density;
        float centerY = (bottomTop + bottomBottom) * 0.5f;

        float knobZoneW = Math.min(w * 0.20f, 66f * density);
        float pillW = Math.min(w - (contentPad + knobZoneW) * 2f - 6f * density, 224f * density);
        float pillLeft = (w - pillW) * 0.5f;
        pillRect.set(pillLeft, bottomTop, pillLeft + pillW, bottomBottom);
        if (!isSteel) {
            float pillRadius = 11f * density;
            canvas.drawRoundRect(pillRect, pillRadius, pillRadius, pillBgPaint);
            canvas.drawRoundRect(pillRect, pillRadius, pillRadius, pillBorderPaint);
        }

        float btnGap = (isSteel ? 7.5f : 4.5f) * density;
        float btnPad = (isSteel ? 2.0f : 5.0f) * density;
        float btnW = (pillW - btnPad * 2f - btnGap * 2f) / 3f;
        float btnTop = pillRect.top + (isSteel ? 6.0f : 4.5f) * density;
        float btnBot = pillRect.bottom - (isSteel ? 6.0f : 4.5f) * density;
        float btnCorner = (isSteel ? 6.5f : 7.5f) * density;

        quickBtn1Rect.set(pillLeft + btnPad, btnTop, pillLeft + btnPad + btnW, btnBot);
        quickBtn2Rect.set(quickBtn1Rect.right + btnGap, btnTop, quickBtn1Rect.right + btnGap + btnW, btnBot);
        quickBtn3Rect.set(quickBtn2Rect.right + btnGap, btnTop, quickBtn2Rect.right + btnGap + btnW, btnBot);

        float pressFlash1 = (pressedQuickMode == QUICK_BASS_PRO) ? Math.max(0f, 1f - (now - quickPressStartMs) / 240f) : 0f;
        float pressFlash2 = (pressedQuickMode == QUICK_CLEAN_4K) ? Math.max(0f, 1f - (now - quickPressStartMs) / 240f) : 0f;
        float pressFlash3 = (pressedQuickMode == QUICK_CLUB) ? Math.max(0f, 1f - (now - quickPressStartMs) / 240f) : 0f;
        float beatGlow = (isPlaying ? Math.min(1f, (currentLeft + currentRight) * 0.65f) : 0.15f) * glowIntensityScale;
        beatGlow = Math.max(0.08f, Math.min(1.25f, beatGlow));

        int bpmInt = liveBpm >= 50f ? Math.round(liveBpm) : 0;
        if (bpmInt != cachedBpmInt) {
            cachedBpmInt = bpmInt;
            cachedBpmStr = bpmInt > 0 ? (bpmInt + " BPM") : "-- BPM";
        }
        if (isSteel) {
            drawSteelQuickKeycap(canvas, quickBtn1Rect, btnCorner, "BASS PRO",
                    0xFFEF4444, 0xFF991B1B, activeQuickMode == QUICK_BASS_PRO, pressFlash1);
            drawSteelQuickKeycap(canvas, quickBtn2Rect, btnCorner, "CLEAN",
                    0xFF22C55E, 0xFF14532D, activeQuickMode == QUICK_CLEAN_4K, pressFlash2);
            drawSteelQuickKeycap(canvas, quickBtn3Rect, btnCorner, "CLUB",
                    0xFFF59E0B, 0xFF92400E, activeQuickMode == QUICK_CLUB, pressFlash3);
        } else {
            drawQuickModePill(canvas, quickBtn1Rect, btnCorner,
                    "BASS", "PRO", StudioLedButtonHelper.STUDIO_RED,
                    activeQuickMode == QUICK_BASS_PRO, beatGlow, pressFlash1);
            drawQuickModePill(canvas, quickBtn2Rect, btnCorner,
                    "CLEAN", "4K HD", StudioLedButtonHelper.STUDIO_GREEN,
                    activeQuickMode == QUICK_CLEAN_4K, beatGlow, pressFlash2);
            drawQuickModePill(canvas, quickBtn3Rect, btnCorner,
                    "CLUB", cachedBpmStr, StudioLedButtonHelper.STUDIO_YELLOW,
                    activeQuickMode == QUICK_CLUB, beatGlow, pressFlash3);
        }

        float knobR = Math.min(13.5f * density, (bottomBottom - bottomTop) * 0.34f);
        float leftKnobCx = contentPad + knobZoneW * 0.5f;
        float rightKnobCx = w - contentPad - knobZoneW * 0.5f;
        float knobCy = centerY + (isSteel ? -2.0f : 1.5f) * density;

        leftKnobHitRect.set(leftKnobCx - 30f * density, bottomTop - 8f * density,
                leftKnobCx + 30f * density, bottomBottom + 6f * density);
        rightKnobHitRect.set(rightKnobCx - 30f * density, bottomTop - 8f * density,
                rightKnobCx + 30f * density, bottomBottom + 6f * density);

        int leftKnobCol;
        int rightKnobCol;
        if (themeSkin == UiStyleMode.INDUSTRIAL_STEEL) {
            leftKnobCol = 0xFFF59E0B;
            rightKnobCol = 0xFFFBBF24;
        } else if (themeSkin == UiStyleMode.RED_HELL) {
            leftKnobCol = 0xFFF97316;
            rightKnobCol = 0xFFEF4444;
        } else if (themeSkin == UiStyleMode.CYBERPUNK_NEON) {
            leftKnobCol = 0xFF00F0FF;
            rightKnobCol = 0xFFFF2EF5;
        } else if (themeSkin == UiStyleMode.STUDIO_MASTER) {
            leftKnobCol = 0xFF22D3EE;
            rightKnobCol = 0xFFD4AF37;
        } else if (themeSkin == UiStyleMode.LUXURY_GOLD) {
            leftKnobCol = 0xFFF5D061;
            rightKnobCol = 0xFFD4AF37;
        } else if (themeSkin == UiStyleMode.DARK_MINIMAL) {
            leftKnobCol = 0xFFE2E8F0;
            rightKnobCol = 0xFFE2E8F0;
        } else {
            leftKnobCol = 0xFF38BDF8;
            rightKnobCol = 0xFFF43F9E;
        }
        drawRotaryGainKnob(canvas, leftKnobCx, knobCy, knobR, "GAIN L", gainLDb, leftKnobCol, true);
        drawRotaryGainKnob(canvas, rightKnobCx, knobCy, knobR, "GAIN R", gainRDb, rightKnobCol, false);

        boolean stillAnimating = isPlaying || lampFading
                || Math.abs(targetLeft - currentLeft) > 0.01f
                || Math.abs(targetRight - currentRight) > 0.01f
                || Math.abs(targetBassLevel - currentBassLevel) > 0.01f
                || clipFlashIntensity > 0.01f
                || pressFlash1 > 0.01f || pressFlash2 > 0.01f || pressFlash3 > 0.01f
                || peakHoldLeft > currentLeft + 0.01f
                || peakHoldRight > currentRight + 0.01f
                || peakBassHold > currentBassLevel + 0.01f;
        if (stillAnimating && isVisibleInViewport() && (!externallyDriven60fps || !isPlaying)) {
            scheduleNextFrame(now);
        } else {
            lastAnimFrameMs = 0L;
        }
    }

    /** Full Bluetooth badge (codec • channel • rate • bits), localized by caller. */
    public void setBluetoothBadgeText(String text) {
        if (text == null ? bluetoothBadgeText != null : !text.equals(bluetoothBadgeText)) {
            bluetoothBadgeText = text;
            if (isShown()) invalidate();
        }
    }

    private void drawBassLedMeter(Canvas canvas, RectF rect, boolean isSteel) {
        float corner = (isSteel ? 4.5f : 7f) * density;
        if (isSteel) {
            bassTrayPaint.setColor(0xF00B0D11);
            bassTrayBorderPaint.setColor(0xAA6E5B42);
        } else if (themeSkin == UiStyleMode.RED_HELL) {
            bassTrayPaint.setColor(0xEC120304);
            bassTrayBorderPaint.setColor(0xAAEF4444);
        } else if (themeSkin == UiStyleMode.LUXURY_GOLD) {
            bassTrayPaint.setColor(0xEC090703);
            bassTrayBorderPaint.setColor(0xAAD4AF37);
        } else if (themeSkin == UiStyleMode.DARK_MINIMAL) {
            bassTrayPaint.setColor(0xFF040406);
            bassTrayBorderPaint.setColor(0x55E2E8F0);
        } else {
            bassTrayPaint.setColor(0xD8070B17);
            bassTrayBorderPaint.setColor(0x7794A3B8);
        }
        canvas.drawRoundRect(rect, corner, corner, bassTrayPaint);
        canvas.drawRoundRect(rect, corner, corner, bassTrayBorderPaint);

        boolean isWired = "wired".equals(outputDeviceKey);
        boolean isBt = "bluetooth".equals(outputDeviceKey);
        String badgeLabel = isWired ? "HP 120Hz" : (isBt ? (bluetoothBadgeText != null && !bluetoothBadgeText.isEmpty() ? bluetoothBadgeText : "BT 120Hz") : "SPK 120Hz");
        boolean isMuted = outputVolumeScale <= 0.005f;
        boolean signalLive = isPlaying && !isMuted && currentBassLevel > 0.03f;
        int badgeDotCol = signalLive
                ? (isWired ? 0xFF34D399 : (isBt ? 0xFF38BDF8 : 0xFF22C55E))
                : 0xFF475569;

        float padX = 5.5f * density;
        bassLabelPaint.setTextSize(5.9f * density);
        float badgeTextW = bassLabelPaint.measureText(badgeLabel);
        float maxBadgeW = Math.max(58f * density, rect.width() * 0.72f);
        float badgeW = Math.min(maxBadgeW, Math.max(58f * density, badgeTextW + 16f * density));
        if (badgeTextW > badgeW - 14f * density && badgeTextW > 0f) {
            bassLabelPaint.setTextSize(Math.max(4.2f * density,
                    5.9f * density * (badgeW - 14f * density) / badgeTextW));
        }
        float badgePadY = 3.0f * density;
        bassBadgeRect.set(rect.left + padX, rect.top + badgePadY, rect.left + padX + badgeW, rect.bottom - badgePadY);
        bassBadgePaint.setColor(isSteel ? 0xFF171A20 : 0xFF111827);
        canvas.drawRoundRect(bassBadgeRect, 3.5f * density, 3.5f * density, bassBadgePaint);
        bassTrayBorderPaint.setColor(signalLive ? withAlpha(badgeDotCol, 0x88) : 0x5564748B);
        canvas.drawRoundRect(bassBadgeRect, 3.5f * density, 3.5f * density, bassTrayBorderPaint);

        // Live signal dot inside hardware output badge
        bassLedPaint.setColor(badgeDotCol);
        canvas.drawCircle(bassBadgeRect.left + 6.5f * density, bassBadgeRect.centerY(), 2.2f * density, bassLedPaint);

        bassLabelPaint.setColor(0xFFE2E8F0);
        float lblY = bassBadgeRect.centerY() - (bassLabelPaint.descent() + bassLabelPaint.ascent()) * 0.5f;
        canvas.drawText(badgeLabel, bassBadgeRect.centerX() + 3.5f * density, lblY, bassLabelPaint);

        // Right zone: Live Bass dBFS readout + Red MAX indicator LED
        float maxLedR = 3.6f * density;
        float maxZoneW = 56f * density;
        float ledsLeft = bassBadgeRect.right + 6.0f * density;
        float ledsRight = rect.right - padX - maxZoneW;

        float level = (isPlaying && !isMuted) ? Math.max(0f, Math.min(1f, currentBassLevel)) : 0f;
        float peak = (isPlaying && !isMuted) ? Math.max(0f, Math.min(1f, peakBassHold)) : 0f;
        int litCount = (isPlaying && !isMuted) ? Math.min(BASS_LED_COUNT, Math.round(level * BASS_LED_COUNT)) : 0;
        int peakIdx = (isPlaying && !isMuted && peak > 0.03f)
                ? Math.min(BASS_LED_COUNT - 1, Math.max(0, Math.round(peak * BASS_LED_COUNT) - 1))
                : -1;

        float ledAreaW = Math.max(24f * density, ledsRight - ledsLeft);
        float ledGap = 1.8f * density;
        float ledW = Math.max(1.6f * density, (ledAreaW - ledGap * (BASS_LED_COUNT - 1)) / BASS_LED_COUNT);
        float ledTop = rect.top + 3.8f * density;
        float ledBottom = rect.bottom - 9.5f * density;
        float ledRadius = 1.4f * density;

        for (int i = 0; i < BASS_LED_COUNT; i++) {
            float lx = ledsLeft + i * (ledW + ledGap);
            cellRect.set(lx, ledTop, lx + ledW, ledBottom);

            int litColor;
            int dimColor;
            if (i < 13) {
                litColor = 0xFF22C55E; // Green (-36..-12 dB)
                dimColor = 0xFF0E2918;
            } else if (i < 19) {
                litColor = 0xFFFACC15; // Yellow (-12..-3 dB)
                dimColor = 0xFF2E2307;
            } else {
                litColor = 0xFFEF4444; // Red (-3..+3 dB peak zone)
                dimColor = 0xFF310D10;
            }

            boolean isLit = i < litCount;
            boolean isPeakMarker = (i == peakIdx);
            if (isLit || isPeakMarker) {
                if (i >= 19) {
                    bassHaloPaint.setColor(withAlpha(0xFFFF2E4D, Math.round(70 * glowIntensityScale)));
                    canvas.drawRoundRect(
                            lx - 1.0f * density, ledTop - 1.0f * density,
                            lx + ledW + 1.0f * density, ledBottom + 1.0f * density,
                            ledRadius + 1f * density, ledRadius + 1f * density, bassHaloPaint);
                }
                bassLedPaint.setColor(isPeakMarker && !isLit ? withAlpha(litColor, 0xD8) : litColor);
            } else {
                bassLedPaint.setColor(dimColor);
            }
            canvas.drawRoundRect(cellRect, ledRadius, ledRadius, bassLedPaint);
        }

        // Calibrated hardware dB scale labels underneath the LEDs
        clipTextPaint.setTextSize(4.7f * density);
        clipTextPaint.setColor(0xAA94A3B8);
        float scaleY = rect.bottom - 2.6f * density;
        canvas.drawText("-36", ledsLeft + ledAreaW * 0.04f, scaleY, clipTextPaint);
        canvas.drawText("-24", ledsLeft + ledAreaW * 0.28f, scaleY, clipTextPaint);
        canvas.drawText("-12", ledsLeft + ledAreaW * 0.54f, scaleY, clipTextPaint);
        canvas.drawText("-6", ledsLeft + ledAreaW * 0.72f, scaleY, clipTextPaint);
        canvas.drawText("-3", ledsLeft + ledAreaW * 0.84f, scaleY, clipTextPaint);
        canvas.drawText("0dB", ledsLeft + ledAreaW * 0.96f, scaleY, clipTextPaint);

        // Right Bass dB readout (or MUTE when STREAM_MUSIC is 0)
        float dispDb = (isPlaying && !isMuted)
                ? (liveBassDb > -47f ? liveBassDb : (-38f + level * 38f))
                : -48.0f;
        int dbTenths = Math.round(dispDb * 10f);
        if (dbTenths != cachedBassDbTenths) {
            cachedBassDbTenths = dbTenths;
            cachedBassDbStr = dispDb <= -45f ? "--.-dB" : String.format(Locale.US, "%.1fdB", dbTenths / 10f);
        }
        String finalDbStr = isMuted ? "MUTE" : cachedBassDbStr;
        boolean isMaxBass = isPlaying && !isMuted && (dispDb >= -2.5f || level >= 0.86f || peak >= 0.90f);
        bassPctPaint.setTextSize(6.6f * density);
        bassPctPaint.setColor(isMuted ? 0xFF94A3B8 : (isMaxBass ? 0xFFFF6B8B : (level >= 0.54f ? 0xFFFDE047 : 0xFF86EFAC)));
        float pctY = rect.centerY() - (bassPctPaint.descent() + bassPctPaint.ascent()) * 0.5f;
        canvas.drawText(finalDbStr, rect.right - padX - 18.5f * density, pctY, bassPctPaint);

        // Red MAX LED dome on far right
        float maxCx = rect.right - padX - 7.5f * density;
        float maxCy = rect.centerY() - 2.3f * density;
        if (isMaxBass) {
            bassHaloPaint.setColor(withAlpha(0xFFFF2E4D, Math.round(180 * glowIntensityScale)));
            canvas.drawCircle(maxCx, maxCy, maxLedR + 3.2f * density, bassHaloPaint);
        }
        bassLedPaint.setColor(isMaxBass ? 0xFFFF2E4D : 0xFF450A0A);
        canvas.drawCircle(maxCx, maxCy, maxLedR, bassLedPaint);
        clipTextPaint.setTextSize(4.9f * density);
        clipTextPaint.setColor(isMaxBass ? 0xFFFECACA : 0x8894A3B8);
        canvas.drawText("MAX", maxCx, maxCy + maxLedR + 4.8f * density, clipTextPaint);
        clipTextPaint.setTextSize(6.6f * density);
    }

    private void drawCornerScrew(Canvas canvas, float cx, float cy, float angleDeg) {
        drawCornerScrew(canvas, cx, cy, angleDeg, 3.6f * density);
    }

    private void drawCornerScrew(Canvas canvas, float cx, float cy, float angleDeg, float r) {
        if (themeSkin == UiStyleMode.INDUSTRIAL_STEEL) {
            screwBodyPaint.setColor(0xFF47505A);
            screwRimPaint.setColor(0xFF8A949E);
            screwSlotPaint.setColor(0xFF111418);
        } else {
            screwBodyPaint.setColor(0xFF94A3B8);
            screwRimPaint.setColor(0xFFE2E8F0);
            screwSlotPaint.setColor(0xFF1E293B);
        }
        canvas.drawCircle(cx, cy, r, screwBodyPaint);
        canvas.drawCircle(cx, cy, r, screwRimPaint);
        double rad = Math.toRadians(angleDeg);
        float dx = (float) Math.cos(rad) * (r * 0.65f);
        float dy = (float) Math.sin(rad) * (r * 0.65f);
        canvas.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, screwSlotPaint);
    }

    private void drawVuDial(
            Canvas canvas,
            RectF rect,
            String chLabel,
            float level,
            float peakHold,
            float avgDb,
            boolean isRight) {
        boolean isSteel = (themeSkin == UiStyleMode.INDUSTRIAL_STEEL);
        float corner = (isSteel ? 4f : 12f) * density;
        canvas.drawRoundRect(rect, corner, corner, isRight ? dialBgRightPaint : dialBgLeftPaint);
        // Warm backlight lamp behind the dial face (6.2.17); tint keeps theme identity
        VuBacklight backlight = isRight ? backlightRight : backlightLeft;
        int lampTint;
        int lampAlpha;
        if (isSteel) { lampTint = 0xFFC978; lampAlpha = 240; }
        else if (themeSkin == UiStyleMode.RED_HELL) { lampTint = 0xFF9A50; lampAlpha = 235; }
        else if (themeSkin == UiStyleMode.LUXURY_GOLD) { lampTint = 0xFFD98A; lampAlpha = 235; }
        else if (themeSkin == UiStyleMode.DARK_MINIMAL) { lampTint = 0xFFE8D8; lampAlpha = 190; }
        else { lampTint = 0xFFE0C0; lampAlpha = 225; }
        backlight.drawGlow(canvas, rect, corner, lampTint, lampAlpha);
        if (isSteel) {
            // Heavy riveted bronze-steel VU housing bezel + 4 mini corner screws on dial frame
            dialBorderPaint.setStrokeWidth(3.2f * density);
            dialBorderPaint.setColor(0xFF3E3529);
            canvas.drawRoundRect(rect, corner, corner, dialBorderPaint);
            dialBorderPaint.setStrokeWidth(1.0f * density);
            dialBorderPaint.setColor(0xAA8A7963);
            canvas.drawRoundRect(rect, corner, corner, dialBorderPaint);

            float sr = 1.9f * density;
            float sOff = 5.0f * density;
            drawCornerScrew(canvas, rect.left + sOff, rect.top + sOff, 30f, sr);
            drawCornerScrew(canvas, rect.right - sOff, rect.top + sOff, -25f, sr);
            drawCornerScrew(canvas, rect.left + sOff, rect.bottom - sOff, 70f, sr);
            drawCornerScrew(canvas, rect.right - sOff, rect.bottom - sOff, 10f, sr);
        } else {
            dialBorderPaint.setStrokeWidth(1.3f * density);
            canvas.drawRoundRect(rect, corner, corner, dialBorderPaint);
        }

        boolean darkTextOnWarmDial = isSteel;

        // Top gloss reflection strip inside dial (skipped on flat OLED Dark Minimal)
        if (themeSkin != UiStyleMode.DARK_MINIMAL) {
            canvas.save();
            canvas.clipRect(rect.left + 2, rect.top + 2, rect.right - 2, rect.top + rect.height() * 0.42f);
            canvas.drawRoundRect(rect, corner, corner, dialGlassGlossPaint);
            canvas.restore();
        }

        // Channel label top-left (in Industrial Steel, prominent L/R sits above center triangle)
        if (!isSteel) {
            channelLabelPaint.setColor(0x99FFFFFF);
            channelLabelPaint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(chLabel, rect.left + 8f * density, rect.top + 16f * density, channelLabelPaint);
        } else {
            channelLabelPaint.setColor(0xDD1F2937);
            channelLabelPaint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(chLabel, rect.centerX(), rect.bottom - 30f * density, channelLabelPaint);
        }

        // Red CLIP LED in top-right of Right Dial (omitted in Steel where CLIP plaque is at bottom)
        if (isRight && !isSteel) {
            float ledCx = rect.right - 15f * density;
            float ledCy = rect.top + 11f * density;
            float baseGlowAlpha = 0.25f + 0.75f * clipFlashIntensity;
            int glowColor = lerpColor(0x33EF4444, 0xFFFF2E4D, baseGlowAlpha);
            clipHaloPaint.setColor(withAlpha(glowColor, Math.round(40 + 180 * clipFlashIntensity)));
            canvas.drawCircle(ledCx, ledCy, (4.5f + 4.5f * clipFlashIntensity) * density, clipHaloPaint);

            clipLedPaint.setColor(clipFlashIntensity > 0.2f ? 0xFFFF3B5C : 0xFF7F1D1D);
            canvas.drawCircle(ledCx, ledCy, 3.2f * density, clipLedPaint);

            clipTextPaint.setColor(clipFlashIntensity > 0.2f ? 0xFFFF8FA3 : 0xAAFCA5A5);
            canvas.drawText("CLIP", ledCx, ledCy + 9.5f * density, clipTextPaint);
        }

        float cx = rect.centerX();
        float dialH = rect.height();
        float pivotY = rect.bottom - 14f * density;
        float arcR = Math.min(rect.width() * 0.42f, dialH * 0.64f);

        arcOval.set(cx - arcR, pivotY - arcR, cx + arcR, pivotY + arcR);

        int baseTickColor;
        int hotTickColor;
        int baseTextColor;
        int hotTextColor;
        if (darkTextOnWarmDial) {
            baseTickColor = 0xCC1F2937;
            hotTickColor = isRight ? 0xFFB91C1C : 0xFFB45309;
            baseTextColor = 0xDD111827;
            hotTextColor = 0xFF991B1B;
        } else if (themeSkin == UiStyleMode.RED_HELL) {
            baseTickColor = 0xD8FDBA74;
            hotTickColor = 0xFFEF4444;
            baseTextColor = 0xEEFED7AA;
            hotTextColor = 0xFFFCA5A5;
        } else if (themeSkin == UiStyleMode.CYBERPUNK_NEON) {
            baseTickColor = isRight ? 0xD8F9A8D4 : 0xD867E8F9;
            hotTickColor = isRight ? 0xFFFF2EF5 : 0xFF00F0FF;
            baseTextColor = isRight ? 0xFFFBCFE8 : 0xFFCFFAFE;
            hotTextColor = isRight ? 0xFFFF2EF5 : 0xFF22D3EE;
        } else if (themeSkin == UiStyleMode.LUXURY_GOLD) {
            baseTickColor = 0xD8FDE68A;
            hotTickColor = 0xFFF5D061;
            baseTextColor = 0xEEFEF3C7;
            hotTextColor = 0xFFF5D061;
        } else if (themeSkin == UiStyleMode.DARK_MINIMAL) {
            baseTickColor = 0xD8E2E8F0;
            hotTickColor = 0xFFFFFFFF;
            baseTextColor = 0xEEF8FAFC;
            hotTextColor = 0xFFFFFFFF;
        } else {
            baseTickColor = 0xD8FFFFFF;
            hotTickColor = isRight ? 0xFFFF5C8D : 0xFF38BDF8;
            baseTextColor = 0xEEFFFFFF;
            hotTextColor = isRight ? 0xFFFF8FAB : 0xFFBAE6FD;
        }

        // Scale base arc + hot zone
        tickPaint.setColor(baseTickColor);
        tickPaint.setStrokeWidth(1.4f * density);
        canvas.drawArc(arcOval, -90f - 46f, 58f, false, tickPaint);

        tickPaint.setColor(hotTickColor);
        tickPaint.setStrokeWidth(2.2f * density);
        canvas.drawArc(arcOval, -90f + 12f, 34f, false, tickPaint);

        // Minor intermediate ticks
        int minorColor = darkTextOnWarmDial ? 0x77374151 : 0x77FFFFFF;
        for (int s = 0; s < SCALE_ANGLES.length - 1; s++) {
            float midDeg = (SCALE_ANGLES[s] + SCALE_ANGLES[s + 1]) * 0.5f;
            double mRad = Math.toRadians(midDeg - 90f);
            tickPaint.setColor(minorColor);
            tickPaint.setStrokeWidth(0.9f * density);
            float rIn = arcR - 3.5f * density;
            float rOut = arcR + 0.5f * density;
            canvas.drawLine(
                    cx + (float) Math.cos(mRad) * rIn,
                    pivotY + (float) Math.sin(mRad) * rIn,
                    cx + (float) Math.cos(mRad) * rOut,
                    pivotY + (float) Math.sin(mRad) * rOut,
                    tickPaint
            );
        }

        // Major ticks + labels
        for (int i = 0; i < SCALE_LABELS.length; i++) {
            float deg = SCALE_ANGLES[i];
            double rad = Math.toRadians(deg - 90f);
            boolean hot = i >= 6;
            tickPaint.setColor(hot ? hotTickColor : baseTickColor);
            tickPaint.setStrokeWidth((hot ? 1.8f : 1.2f) * density);

            float rIn = arcR - 5.5f * density;
            float rOut = arcR + 1.5f * density;
            canvas.drawLine(
                    cx + (float) Math.cos(rad) * rIn,
                    pivotY + (float) Math.sin(rad) * rIn,
                    cx + (float) Math.cos(rad) * rOut,
                    pivotY + (float) Math.sin(rad) * rOut,
                    tickPaint
            );

            float rTxt = arcR + 9.5f * density;
            scaleTextPaint.setColor(hot ? hotTextColor : baseTextColor);
            canvas.drawText(
                    SCALE_LABELS[i],
                    cx + (float) Math.cos(rad) * rTxt,
                    pivotY + (float) Math.sin(rad) * rTxt + 2.5f * density,
                    scaleTextPaint
            );
        }

        // PK Peak Hold Marker triangle + hairline peak needle
        float pkDeg = -46f + Math.max(0f, Math.min(1f, peakHold)) * 92f;
        double pkRad = Math.toRadians(pkDeg - 90f);
        float pkR = arcR - 1.5f * density;
        float pkTipX = cx + (float) Math.cos(pkRad) * (pkR + 1f * density);
        float pkTipY = pivotY + (float) Math.sin(pkRad) * (pkR + 1f * density);

        if (isPlaying && peakHold > 0.08f) {
            canvas.drawLine(cx, pivotY, pkTipX, pkTipY, pkNeedlePaint);
        }

        // Amber PK indicator below 0-VU zone
        pkMarkerPaint.setColor(darkTextOnWarmDial ? 0xFF991B1B : 0xFFF59E0B);
        canvas.drawText("PK", cx, rect.top + dialH * 0.44f, pkMarkerPaint);

        // Moving Needle
        float needleDeg = -46f + Math.max(0f, Math.min(1f, level)) * 92f;
        double needleRad = Math.toRadians(needleDeg - 90f);
        float needleLen = arcR + 3.5f * density;
        float cosN = (float) Math.cos(needleRad);
        float sinN = (float) Math.sin(needleRad);
        float nx = cx + cosN * needleLen;
        float ny = pivotY + sinN * needleLen;

        int needleCoreCol;
        int needleGlowCol;
        if (darkTextOnWarmDial) {
            needleCoreCol = 0xFF1E293B;
            needleGlowCol = 0x44B45309;
        } else if (themeSkin == UiStyleMode.RED_HELL) {
            needleCoreCol = 0xFFFDE047;
            needleGlowCol = 0xAAF97316;
        } else if (themeSkin == UiStyleMode.CYBERPUNK_NEON) {
            needleCoreCol = 0xFFFFFFFF;
            needleGlowCol = isRight ? 0xFFFF2EF5 : 0xFF00F0FF;
        } else if (themeSkin == UiStyleMode.LUXURY_GOLD) {
            needleCoreCol = 0xFFF5D061;
            needleGlowCol = 0x88D4AF37;
        } else if (themeSkin == UiStyleMode.DARK_MINIMAL) {
            needleCoreCol = 0xFFFFFFFF;
            needleGlowCol = 0x33FFFFFF;
        } else {
            needleCoreCol = 0xFFFFFFFF;
            needleGlowCol = isRight ? 0xFFFF4D8D : 0xFF38BDF8;
        }

        backlight.drawOffVeil(canvas, rect, corner, 65);
        backlight.drawNeedleShadow(canvas, cx, pivotY, nx, ny, 1.7f * density, density);
        int needleHaloAlpha = Math.max(24, Math.min(220, Math.round(0x70 * glowIntensityScale)));
        needleGlowPaint.setColor(withAlpha(needleGlowCol, needleHaloAlpha));
        needlePaint.setColor(needleCoreCol);

        if (themeSkin == UiStyleMode.CYBERPUNK_NEON) {
            // Jagged electric lightning-bolt needle matching Screenshot 3
            float perpX = -sinN * 2.6f * density;
            float perpY = cosN * 2.6f * density;
            lightningPath.reset();
            lightningPath.moveTo(cx, pivotY);
            lightningPath.lineTo(cx + cosN * needleLen * 0.28f + perpX, pivotY + sinN * needleLen * 0.28f + perpY);
            lightningPath.lineTo(cx + cosN * needleLen * 0.56f - perpX * 1.1f, pivotY + sinN * needleLen * 0.56f - perpY * 1.1f);
            lightningPath.lineTo(cx + cosN * needleLen * 0.80f + perpX * 0.65f, pivotY + sinN * needleLen * 0.80f + perpY * 0.65f);
            lightningPath.lineTo(nx, ny);
            canvas.drawPath(lightningPath, needleGlowPaint);
            canvas.drawPath(lightningPath, needlePaint);
        } else {
            canvas.drawLine(cx, pivotY, nx, ny, needleGlowPaint);
            canvas.drawLine(cx, pivotY, nx, ny, needlePaint);
        }

        // Center Triangle above AVG/CLIP box
        if (!isSteel) {
            float triY = rect.bottom - 24f * density;
            pkTrianglePath.reset();
            pkTrianglePath.moveTo(cx, triY - 4.5f * density);
            pkTrianglePath.lineTo(cx - 3.2f * density, triY + 1.5f * density);
            pkTrianglePath.lineTo(cx + 3.2f * density, triY + 1.5f * density);
            pkTrianglePath.close();
            canvas.drawPath(pkTrianglePath, pkMarkerPaint);
        }

        // Digital AVG dB / CLIP Readout Box at Pivot Base
        if (isSteel) {
            float boxW = Math.min(rect.width() * 0.62f, 84f * density);
            float boxH = 14.0f * density;
            avgBoxRect.set(cx - boxW * 0.5f, rect.bottom - boxH - 4.5f * density,
                    cx + boxW * 0.5f, rect.bottom - 4.5f * density);
            avgBoxBgPaint.setColor(isRight
                    ? (clipFlashIntensity > 0.15f ? 0xEE3F0C0C : 0xEE220A08)
                    : 0xEE0B0A08);
            avgBoxBorderPaint.setColor(isRight
                    ? (clipFlashIntensity > 0.15f ? 0xFFEF4444 : 0xCC991B1B)
                    : 0xCC7B5E3C);
            canvas.drawRoundRect(avgBoxRect, 3.5f * density, 3.5f * density, avgBoxBgPaint);
            canvas.drawRoundRect(avgBoxRect, 3.5f * density, 3.5f * density, avgBoxBorderPaint);

            avgValuePaint.setTextSize(7.8f * density);
            if (isRight) {
                avgValuePaint.setColor(clipFlashIntensity > 0.15f ? 0xFFFECACA : 0xFFFCA5A5);
                canvas.drawText("CLIP", cx, avgBoxRect.centerY() + 2.8f * density, avgValuePaint);
            } else {
                String dbStr = formatAvgDbCached(avgDb, false);
                avgValuePaint.setColor(0xFFFDE68A);
                canvas.drawText("AVG " + dbStr, cx, avgBoxRect.centerY() + 2.8f * density, avgValuePaint);
            }
            avgValuePaint.setTextSize(9.8f * density);
            avgBoxBgPaint.setColor(0xEE070913);
            avgBoxBorderPaint.setColor(0xAA94A3B8);
        } else {
            float boxW = Math.min(rect.width() * 0.56f, 68f * density);
            float boxH = 19.5f * density;
            avgBoxRect.set(cx - boxW * 0.5f, rect.bottom - boxH - 1.5f * density,
                    cx + boxW * 0.5f, rect.bottom - 1.5f * density);
            canvas.drawRoundRect(avgBoxRect, 6f * density, 6f * density, avgBoxBgPaint);
            canvas.drawRoundRect(avgBoxRect, 6f * density, 6f * density, avgBoxBorderPaint);

            canvas.drawText("AVG", cx, avgBoxRect.top + 7f * density, avgHeaderPaint);
            String dbStr = formatAvgDbCached(avgDb, isRight);
            avgValuePaint.setColor(avgDb >= 0f ? 0xFFFF6B8B : (isRight ? hotTextColor : baseTextColor));
            canvas.drawText(dbStr, cx, avgBoxRect.bottom - 3.5f * density, avgValuePaint);
        }
    }

    private void drawDialGlass(Canvas canvas, RectF rect, boolean isRight) {
        float corner = (themeSkin == UiStyleMode.INDUSTRIAL_STEEL ? 4f : 12f) * density;
        (isRight ? backlightRight : backlightLeft).drawGlass(canvas, rect, corner);
    }

    private String formatAvgDbCached(float avgDb, boolean isRight) {
        if (avgDb <= -40f) return "--.- VU";
        int tenths = Math.round(avgDb * 10f);
        if (isRight) {
            if (tenths != cachedRightDbTenths) {
                cachedRightDbTenths = tenths;
                cachedRightDbStr = String.format(Locale.US, "%.1f VU", tenths / 10f);
            }
            return cachedRightDbStr;
        } else {
            if (tenths != cachedLeftDbTenths) {
                cachedLeftDbTenths = tenths;
                cachedLeftDbStr = String.format(Locale.US, "%.1f VU", tenths / 10f);
            }
            return cachedLeftDbStr;
        }
    }

    private void drawHorizontalSpectrum(Canvas canvas, RectF tray) {
        float padX = 7f * density;
        float padY = 4.5f * density;
        float availW = tray.width() - padX * 2f;
        float availH = tray.height() - padY * 2f;
        float colGap = (themeSkin == UiStyleMode.LUXURY_GOLD ? 2.8f : 2.1f) * density;
        float rowGap = 1.6f * density;
        float colW = Math.max(1.4f * density, (availW - colGap * (SPEC_COLS - 1)) / SPEC_COLS);
        float rowH = Math.max(1.5f * density, (availH - rowGap * (SPEC_ROWS - 1)) / SPEC_ROWS);

        if (themeSkin == UiStyleMode.INDUSTRIAL_STEEL) {
            // Centered symmetrical amber dot-matrix waveform inside recessed CRT tray
            float centerY = tray.centerY();
            float dotH = Math.max(1.6f * density, availH * 0.105f);
            float stepY = dotH * 1.48f;
            int maxHalfRows = Math.max(2, Math.round((availH * 0.45f) / stepY));
            for (int c = 0; c < SPEC_COLS; c++) {
                float x = tray.left + padX + c * (colW + colGap);
                int lit = Math.max(isPlaying ? 1 : 0, Math.round(currentSpec[c] * maxHalfRows));
                // Center bright amber dot
                ledCellPaint.setColor(0xFFFDE68A);
                cellRect.set(x, centerY - dotH * 0.5f, x + colW, centerY + dotH * 0.5f);
                canvas.drawRoundRect(cellRect, 0.8f * density, 0.8f * density, ledCellPaint);
                for (int r = 1; r <= lit; r++) {
                    float frac = (float) r / maxHalfRows;
                    ledCellPaint.setColor(frac > 0.65f ? 0xFFD97706 : (frac > 0.30f ? 0xFFF59E0B : 0xFFFDE68A));
                    float dy = r * stepY;
                    cellRect.set(x, centerY - dy - dotH * 0.5f, x + colW, centerY - dy + dotH * 0.5f);
                    canvas.drawRoundRect(cellRect, 0.8f * density, 0.8f * density, ledCellPaint);
                    cellRect.set(x, centerY + dy - dotH * 0.5f, x + colW, centerY + dy + dotH * 0.5f);
                    canvas.drawRoundRect(cellRect, 0.8f * density, 0.8f * density, ledCellPaint);
                }
            }
            return;
        }

        boolean spikeMode = (themeSkin == UiStyleMode.LUXURY_GOLD || themeSkin == UiStyleMode.STUDIO_MASTER);

        for (int c = 0; c < SPEC_COLS; c++) {
            float x = tray.left + padX + c * (colW + colGap);
            float normX = (float) c / (SPEC_COLS - 1);
            int colColor = spectrumColorForSkin(normX);

            if (spikeMode) {
                float lvl = Math.max(isPlaying ? 0.08f : 0.03f, currentSpec[c]);
                float top = tray.bottom - padY - lvl * availH;
                float spikeW = themeSkin == UiStyleMode.LUXURY_GOLD ? Math.max(1.6f * density, colW * 0.55f) : colW;
                float sx = x + (colW - spikeW) * 0.5f;
                cellRect.set(sx, top, sx + spikeW, tray.bottom - padY);
                ledCellPaint.setColor(colColor);
                canvas.drawRoundRect(cellRect, 1.0f * density, 1.0f * density, ledCellPaint);
            } else {
                int litRows = isPlaying ? Math.max(currentSpec[c] > 0.04f ? 1 : 0, Math.round(currentSpec[c] * SPEC_ROWS)) : 0;
                for (int r = 0; r < SPEC_ROWS; r++) {
                    float bottom = tray.bottom - padY - r * (rowH + rowGap);
                    float top = bottom - rowH;
                    cellRect.set(x, top, x + colW, bottom);
                    ledCellPaint.setColor(r < litRows ? colColor : withAlpha(colColor, 0x22));
                    canvas.drawRoundRect(cellRect, 1.4f * density, 1.4f * density, ledCellPaint);
                }
            }

            // Floating Peak Hold cap per band
            if (isPlaying && peakSpec[c] > 0.08f) {
                float peakY = tray.bottom - padY - peakSpec[c] * availH;
                peakY = Math.max(tray.top + padY, Math.min(tray.bottom - padY - 1.5f * density, peakY));
                peakCapPaint.setColor(themeSkin == UiStyleMode.STUDIO_MASTER ? 0xF0FFFFFF : withAlpha(colColor, 0xEE));
                canvas.drawRoundRect(x, peakY, x + colW, peakY + 1.4f * density, 1f * density, 1f * density, peakCapPaint);
            }
        }
    }

    private int spectrumColorForSkin(float t) {
        if (themeSkin == UiStyleMode.INDUSTRIAL_STEEL) {
            return lerpColor(0xFFD97706, 0xFFFDE68A, t < 0.5f ? t * 2f : (1f - t) * 2f);
        } else if (themeSkin == UiStyleMode.RED_HELL) {
            return lerpColor(0xFFFACC15, 0xFFEF4444, t);
        } else if (themeSkin == UiStyleMode.CYBERPUNK_NEON) {
            if (t < 0.35f) return lerpColor(0xFF22C55E, 0xFFFACC15, t / 0.35f);
            if (t < 0.70f) return lerpColor(0xFFFACC15, 0xFFFF6B00, (t - 0.35f) / 0.35f);
            return lerpColor(0xFFFF6B00, 0xFFFF2EF5, (t - 0.70f) / 0.30f);
        } else if (themeSkin == UiStyleMode.STUDIO_MASTER) {
            if (t < 0.45f) return lerpColor(0xFF22C55E, 0xFFD4AF37, t / 0.45f);
            return lerpColor(0xFFD4AF37, 0xFFFB7185, (t - 0.45f) / 0.55f);
        } else if (themeSkin == UiStyleMode.LUXURY_GOLD) {
            return lerpColor(0xFFB48811, 0xFFFEF08A, t < 0.5f ? t * 2f : (1f - t) * 2f);
        } else if (themeSkin == UiStyleMode.DARK_MINIMAL) {
            return lerpColor(0xFF64748B, 0xFFFFFFFF, t < 0.5f ? t * 2f : (1f - t) * 2f);
        } else if (themeSkin == UiStyleMode.POWER_3D) {
            if (t < 0.35f) return lerpColor(0xFF35E0FF, 0xFF9B6BFF, t / 0.35f);
            if (t < 0.70f) return lerpColor(0xFF9B6BFF, 0xFFFF4FD8, (t - 0.35f) / 0.35f);
            return lerpColor(0xFFFF4FD8, 0xFFFFB02E, (t - 0.70f) / 0.30f);
        }
        return spectrumGradientColor(t);
    }

    private void drawRotaryGainKnob(
            Canvas canvas,
            float cx,
            float cy,
            float radius,
            String label,
            float dbVal,
            int accentColor,
            boolean isLeftKnob) {
        float norm = (dbVal + 12f) / 30f; // -12..+18 -> 0..1

        if (themeSkin == UiStyleMode.INDUSTRIAL_STEEL) {
            // 11 radial machined tick lines around the steel knob, clean GAIN L/R label underneath
            int ticks = 11;
            float tIn = radius + 2.0f * density;
            float tOut = radius + 5.2f * density;
            knobGlowDotPaint.setStrokeWidth(1.1f * density);
            for (int i = 0; i < ticks; i++) {
                float f = (float) i / (ticks - 1);
                float deg = -135f + f * 270f;
                double rad = Math.toRadians(deg - 90f);
                boolean active = f <= norm + 0.02f;
                knobGlowDotPaint.setColor(active ? 0xFFFDE68A : 0xAA94A3B8);
                canvas.drawLine(
                        cx + (float) Math.cos(rad) * tIn,
                        cy + (float) Math.sin(rad) * tIn,
                        cx + (float) Math.cos(rad) * tOut,
                        cy + (float) Math.sin(rad) * tOut,
                        knobGlowDotPaint);
            }

            avgBoxBgPaint.setColor(0xCC06080B);
            canvas.drawCircle(cx, cy + 1.4f * density, radius + 1.4f * density, avgBoxBgPaint);
            canvas.drawCircle(cx, cy, radius, knobMetalPaint);
            knobRimPaint.setColor(0xFFCBD5E1);
            canvas.drawCircle(cx, cy, radius, knobRimPaint);

            float angleDeg = -135f + norm * 270f;
            double rad = Math.toRadians(angleDeg - 90f);
            canvas.drawLine(
                    cx + (float) Math.cos(rad) * (radius * 0.25f),
                    cy + (float) Math.sin(rad) * (radius * 0.25f),
                    cx + (float) Math.cos(rad) * (radius * 0.85f),
                    cy + (float) Math.sin(rad) * (radius * 0.85f),
                    knobPointerPaint
            );
            canvas.drawText(label, cx, cy + radius + 11.5f * density, knobLabelPaint);
            avgBoxBgPaint.setColor(0xEE070913);
            return;
        }

        canvas.drawText(label, cx, cy - radius - 4.5f * density, knobLabelPaint);

        // Glowing position LED dots underneath/around knob
        int dots = 7;
        float dotRing = radius + 4.0f * density;
        for (int i = 0; i < dots; i++) {
            float f = (float) i / (dots - 1);
            float deg = -135f + f * 270f;
            double rad = Math.toRadians(deg - 90f);
            float dx = cx + (float) Math.cos(rad) * dotRing;
            float dy = cy + (float) Math.sin(rad) * dotRing;
            boolean active = f <= norm + 0.02f;
            knobGlowDotPaint.setColor(active ? accentColor : 0x4464748B);
            canvas.drawCircle(dx, dy, (active ? 1.5f : 1.1f) * density, knobGlowDotPaint);
        }

        // Brushed Metal Cap
        canvas.drawCircle(cx, cy + 1.5f * density, radius + 1.2f * density, avgBoxBgPaint);
        canvas.drawCircle(cx, cy, radius, knobMetalPaint);
        knobRimPaint.setColor(withAlpha(accentColor, 0xCC));
        canvas.drawCircle(cx, cy, radius, knobRimPaint);

        // Indicator Notch
        float angleDeg = -135f + norm * 270f;
        double rad = Math.toRadians(angleDeg - 90f);
        canvas.drawLine(
                cx + (float) Math.cos(rad) * (radius * 0.28f),
                cy + (float) Math.sin(rad) * (radius * 0.28f),
                cx + (float) Math.cos(rad) * (radius * 0.85f),
                cy + (float) Math.sin(rad) * (radius * 0.85f),
                knobPointerPaint
        );

        knobValPaint.setColor(accentColor);
        String valStr = formatGainDbCached(dbVal, isLeftKnob);
        canvas.drawText(valStr, cx, cy + radius + 9.5f * density, knobValPaint);
    }

    private String formatGainDbCached(float dbVal, boolean isLeft) {
        if (Math.abs(dbVal) < 0.09f) return "0.0dB";
        int tenths = Math.round(dbVal * 10f);
        if (isLeft) {
            if (tenths != cachedGainLTenths) {
                cachedGainLTenths = tenths;
                cachedGainLStr = String.format(Locale.US, "%+.1fdB", tenths / 10f);
            }
            return cachedGainLStr;
        } else {
            if (tenths != cachedGainRTenths) {
                cachedGainRTenths = tenths;
                cachedGainRStr = String.format(Locale.US, "%+.1fdB", tenths / 10f);
            }
            return cachedGainRStr;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        float x = event.getX();
        float y = event.getY();

        if (action == MotionEvent.ACTION_DOWN) {
            if (quickBtn1Rect.contains(x, y)) {
                pressedQuickMode = QUICK_BASS_PRO;
                quickPressStartMs = SystemClock.uptimeMillis();
                invalidate();
                if (quickModeListener != null) quickModeListener.onQuickModeSelected(QUICK_BASS_PRO);
                return true;
            } else if (quickBtn2Rect.contains(x, y)) {
                pressedQuickMode = QUICK_CLEAN_4K;
                quickPressStartMs = SystemClock.uptimeMillis();
                invalidate();
                if (quickModeListener != null) quickModeListener.onQuickModeSelected(QUICK_CLEAN_4K);
                return true;
            } else if (quickBtn3Rect.contains(x, y)) {
                pressedQuickMode = QUICK_CLUB;
                quickPressStartMs = SystemClock.uptimeMillis();
                invalidate();
                if (quickModeListener != null) quickModeListener.onQuickModeSelected(QUICK_CLUB);
                return true;
            }
            if (leftKnobHitRect.contains(x, y)) {
                activeTouchKnob = TOUCH_GAIN_L;
            } else if (rightKnobHitRect.contains(x, y)) {
                activeTouchKnob = TOUCH_GAIN_R;
            } else {
                activeTouchKnob = TOUCH_NONE;
            }

            if (activeTouchKnob != TOUCH_NONE) {
                long now = SystemClock.uptimeMillis();
                if (lastTapKnob == activeTouchKnob && (now - lastKnobTapMs) < 300L) {
                    if (activeTouchKnob == TOUCH_GAIN_L) gainLDb = 0.0f;
                    else gainRDb = 0.0f;
                    invalidate();
                    if (gainKnobsListener != null) {
                        gainKnobsListener.onGainKnobsChanged(gainLDb, gainRDb, true);
                    }
                    lastKnobTapMs = 0L;
                } else {
                    lastTapKnob = activeTouchKnob;
                    lastKnobTapMs = now;
                }
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                lastTouchY = y;
                return true;
            }
        } else if (action == MotionEvent.ACTION_MOVE && activeTouchKnob != TOUCH_NONE) {
            float dy = lastTouchY - y;
            lastTouchY = y;
            float deltaDb = dy / (10f * density);
            if (Math.abs(deltaDb) > 0.02f) {
                if (activeTouchKnob == TOUCH_GAIN_L) {
                    gainLDb = Math.max(-12f, Math.min(18f, gainLDb + deltaDb));
                } else {
                    gainRDb = Math.max(-12f, Math.min(18f, gainRDb + deltaDb));
                }
                invalidate();
                if (gainKnobsListener != null) {
                    gainKnobsListener.onGainKnobsChanged(gainLDb, gainRDb, true);
                }
            }
            return true;
        } else if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && activeTouchKnob != TOUCH_NONE) {
            activeTouchKnob = TOUCH_NONE;
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(false);
            }
            return true;
        }
        return super.onTouchEvent(event);
    }

    private void drawSteelQuickKeycap(
            Canvas canvas,
            RectF rect,
            float corner,
            String label,
            int litColor,
            int darkColor,
            boolean active,
            float pressFlash) {
        // Subtle underglow
        quickBtnFillPaint.setColor(withAlpha(litColor, active ? 0x66 : 0x2E));
        cellRect.set(rect.left - 1.5f * density, rect.top - 1.5f * density,
                rect.right + 1.5f * density, rect.bottom + 1.5f * density);
        canvas.drawRoundRect(cellRect, corner + 1.5f * density, corner + 1.5f * density, quickBtnFillPaint);

        // Outer black hardware housing
        quickBtnFillPaint.setColor(0xFF0A0C0F);
        canvas.drawRoundRect(rect, corner, corner, quickBtnFillPaint);

        // Inner beveled backlit cap
        float inset = 2.0f * density;
        cellRect.set(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset);
        int capCol = lerpColor(darkColor, litColor, active ? 0.78f : (0.35f + 0.55f * pressFlash));
        quickBtnFillPaint.setColor(capCol);
        canvas.drawRoundRect(cellRect, Math.max(2f, corner - inset), Math.max(2f, corner - inset), quickBtnFillPaint);

        quickBtnBorderPaint.setStrokeWidth(1.2f * density);
        quickBtnBorderPaint.setColor(active ? 0xFFFDE68A : withAlpha(litColor, 0x99));
        canvas.drawRoundRect(cellRect, Math.max(2f, corner - inset), Math.max(2f, corner - inset), quickBtnBorderPaint);

        quickBtnTitlePaint.setTextSize(8.2f * density);
        quickBtnTitlePaint.setColor(active || pressFlash > 0.1f ? 0xFFFFFFFF : 0xFFE2E8F0);
        float textY = cellRect.centerY() - (quickBtnTitlePaint.descent() + quickBtnTitlePaint.ascent()) * 0.5f;
        canvas.drawText(label, cellRect.centerX(), textY, quickBtnTitlePaint);
    }

    private void drawQuickModePill(
            Canvas canvas,
            RectF rect,
            float corner,
            String title,
            String subtitle,
            int accentColor,
            boolean active,
            float beatGlow,
            float pressFlash) {
        if (ledButtonHelper != null) {
            ledButtonHelper.drawTwoLineButton(
                    canvas,
                    rect,
                    corner,
                    density,
                    title,
                    subtitle,
                    8.6f * density,
                    6.4f * density,
                    accentColor,
                    active,
                    true,
                    beatGlow,
                    pressFlash
            );
        }
    }

    private static int spectrumGradientColor(float t) {
        if (t < 0.25f) {
            return lerpColor(0xFF22C55E, 0xFF84CC16, t / 0.25f);
        } else if (t < 0.52f) {
            return lerpColor(0xFF84CC16, 0xFFFACC15, (t - 0.25f) / 0.27f);
        } else if (t < 0.78f) {
            return lerpColor(0xFFFACC15, 0xFFFB923C, (t - 0.52f) / 0.26f);
        } else {
            return lerpColor(0xFFFB923C, 0xFFEF4444, (t - 0.78f) / 0.22f);
        }
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    private static int lerpColor(int a, int b, float t) {
        float c = Math.max(0f, Math.min(1f, t));
        int aa = (a >>> 24) & 0xFF;
        int ar = (a >>> 16) & 0xFF;
        int ag = (a >>> 8) & 0xFF;
        int ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF;
        int br = (b >>> 16) & 0xFF;
        int bg = (b >>> 8) & 0xFF;
        int bb = b & 0xFF;
        return ((aa + Math.round((ba - aa) * c)) << 24)
                | ((ar + Math.round((br - ar) * c)) << 16)
                | ((ag + Math.round((bg - ag) * c)) << 8)
                | (ab + Math.round((bb - ab) * c));
    }
}
