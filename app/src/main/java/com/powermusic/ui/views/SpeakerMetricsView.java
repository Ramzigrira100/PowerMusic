package com.powermusic.ui.views;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.powermusic.ui.theme.UiStyleMode;
import java.util.Locale;

/**
 * SPEAKER METRICS console. Honesty rules:
 *  1. SUB DRIVE [EST]   - relative sub-bass drive %: 0% at -34 VU-referenced dB,
 *                         100% at +2.5 (linear in dB), scaled by output volume.
 *                         It is NOT measured cone excursion (no sensor exists).
 *  2. THERMAL [EST]     - relative drive % only. No invented °C temperature.
 *  3. SPL [EST]         - acoustic SPL cannot be measured from PCM. Shown only as an
 *                         estimate with an explicit assumed reference: 0 dBFS RMS at
 *                         maximum volume = {@link #SPL_REF_DB_AT_FULL_SCALE} dB SPL
 *                         (uncalibrated). splEst = ref + rmsDbfs + real route volume dB
 *                         + spl_calibration_offset_db (user calibration, same
 *                         "neon_pro_hearing_safety" preference the warning lamps
 *                         and hearing dose use; 0 = uncalibrated, tagged [CAL]
 *                         when set). Shown with tenths; warn at >=85.0 dB SPL EST
 *                         by the printed tenths, never by a rounded integer
 *                         (84.6 must not warn). No extra SPL smoothing: the RMS
 *                         input is already integrated in the tap (tau 25 ms).
 *  4. STEREO BALANCE    - real R-L difference in dB (from per-channel VU dB).
 *  5. FREQUENCY RESPONSE- post-EQ curve supplied by the DSP engine, ±dB deviation.
 *  6. FATIGUE [EST]     - estimate derived from the estimated SPL above; treat as
 *                         indicative only, not a hearing-dose measurement.
 */
public class SpeakerMetricsView extends View {

    private static final int RESPONSE_POINTS = 48;
    /** Assumed, UNCALIBRATED reference for the SPL estimate: dB SPL at 0 dBFS RMS, max volume. */
    public static final float SPL_REF_DB_AT_FULL_SCALE = 105.0f;
    private float cachedVolumeDb = Float.NaN;
    private long volumeDbReadAtMs = 0L;
    private SharedPreferences hearingPrefs;
    private float cachedSplCalibDb = 0f;
    private long splCalibReadAtMs = 0L;

    private final Paint outerGlassPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint outerRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint headerPillPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint headerBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint headerTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint badgeBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);

    private final Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cardBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cardTitlePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint cardValuePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint cardSubPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);

    private final Paint trackBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint screwPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint freqLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint freqFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF outerRect = new RectF();
    private final RectF headerRect = new RectF();
    private final RectF statusPillRect = new RectF();
    private final RectF[] cardRects = new RectF[6];
    private final RectF excTrackRect = new RectF();
    private final RectF excFillRect = new RectF();
    private final RectF thmTrackRect = new RectF();
    private final RectF thmFillRect = new RectF();
    private final RectF balTrackRect = new RectF();
    private final RectF freqPlotRect = new RectF();
    private final RectF fatTrackRect = new RectF();
    private final RectF fatFillRect = new RectF();
    private final RectF tempRect = new RectF();
    private final Rect viewportRect = new Rect();

    private final Path freqPath = new Path();
    private final Path freqFillPath = new Path();
    private final Path iconPath = new Path();

    private LinearGradient outerGlassGrad;
    private LinearGradient headerPillGrad;
    private LinearGradient excBarGrad;
    private LinearGradient thmBarGrad;
    private LinearGradient fatBarGrad;
    private LinearGradient freqAreaGrad;

    private float density = 1f;
    private UiStyleMode themeSkin = UiStyleMode.NEON_WAVE_V2;
    private boolean isLightSkin = false;
    private int accentPrimary = 0xFF35E0FF;
    private int accentSecondary = 0xFFFF4FD8;
    private int chassisBorderColor = 0x6635E0FF;
    private int cardBgColor = 0xCC0D131E;
    private int cardNeutralBorder = 0x2E94A3B8;

    private long frameIntervalMs = 16L;
    private long lastTickMs = 0L;
    private boolean playing = false;
    private boolean externallyDriven60fps = false;

    // Raw real DSP inputs
    private float rawSubBassPeakDb = -48f;
    private float rawAutoGainRms = 0f;
    private float rawLeftAvgDb = -48f;
    private float rawRightAvgDb = -48f;
    private float rawSplDbfs50ms = -48f;
    private float rawOutputVolScale = 1f;
    private float rawHighMidEnergy = 0f;
    private String outputDeviceKey = "speaker";
    private final float[] rawResponseDb = new float[RESPONSE_POINTS];
    private boolean hasResponseCurve = false;

    // Smoothed physical state
    private float excursionNorm = 0f;     // 0..1
    private float thermalLoadNorm = 0f;   // 0..1 (integrates real autoGainRms power over time)
    private float splDb = 0f;             // estimated dB SPL (uncalibrated ref)
    private float balanceSigned = 0f;     // -1 (L louder) .. +1 (R louder)
    private float balanceDiffDb = 0f;     // L - R in dB
    private float fatigueNorm = 0f;       // 0..1
    private float responseFlatPlusMinusDb = 0.0f;
    private boolean responseCurveDirty = true;

    // Modeled WHO/NIOSH daily listening dose (%) fed from Pro AudioAnalyzer (EST)
    private float externalHearingDosePct = 0f;

    // Cached formatted text (zero per-frame String.format allocations)
    private int cachedExcPct = -1;
    private String cachedExcText = "-- • NO SIGNAL";
    private int cachedTempC = -1;
    private int cachedThmPct = -1;
    private String cachedThmText = "-- • NO SIGNAL";
    private int cachedSplTenths = Integer.MIN_VALUE;
    private String cachedSplText = "--.- dB SPL";
    private String cachedSplSub = "NO SIGNAL";
    private int cachedBalPct = Integer.MIN_VALUE;
    private String cachedBalText = "--";
    private String cachedBalSub = "BALANCE • NO SIGNAL";
    private int cachedRespTenths = Integer.MIN_VALUE;
    private String cachedRespText = "POST-EQ FLAT ±0.0dB";
    private int cachedFatPct = -1;
    private String cachedFatText = "-- • EST";
    private String cachedDevBadge = "SPK • IDLE";
    private int cachedDevBadgeState = -1;

    private final Runnable animRunnable = new Runnable() {
        @Override
        public void run() {
            long start = SystemClock.uptimeMillis();
            if (externallyDriven60fps || !playing || getVisibility() != VISIBLE || !isVisibleInViewport()) {
                return;
            }
            stepSimulation(start);
            invalidate();
            long elapsed = SystemClock.uptimeMillis() - start;
            postDelayed(this, Math.max(8L, frameIntervalMs - elapsed));
        }
    };

    public SpeakerMetricsView(Context context) {
        super(context);
        init(context);
    }

    public SpeakerMetricsView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public SpeakerMetricsView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        hearingPrefs = context.getSharedPreferences(
                "neon_pro_hearing_safety", Context.MODE_PRIVATE);
        for (int i = 0; i < 6; i++) {
            cardRects[i] = new RectF();
        }

        outerGlassPaint.setStyle(Paint.Style.FILL);
        outerRimPaint.setStyle(Paint.Style.STROKE);
        outerRimPaint.setStrokeWidth(1.25f * density);

        headerPillPaint.setStyle(Paint.Style.FILL);
        headerBorderPaint.setStyle(Paint.Style.STROKE);
        headerBorderPaint.setStrokeWidth(1.0f * density);

        headerTextPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        headerTextPaint.setTextAlign(Paint.Align.LEFT);
        headerTextPaint.setLetterSpacing(0.06f);

        badgeBgPaint.setStyle(Paint.Style.FILL);
        badgeBorderPaint.setStyle(Paint.Style.STROKE);
        badgeBorderPaint.setStrokeWidth(1.0f * density);
        badgeTextPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        badgeTextPaint.setTextAlign(Paint.Align.CENTER);

        cardPaint.setStyle(Paint.Style.FILL);
        cardBorderPaint.setStyle(Paint.Style.STROKE);
        cardBorderPaint.setStrokeWidth(1.05f * density);

        cardTitlePaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        cardTitlePaint.setTextAlign(Paint.Align.LEFT);

        cardValuePaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        cardValuePaint.setTextAlign(Paint.Align.CENTER);

        cardSubPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        cardSubPaint.setTextAlign(Paint.Align.CENTER);

        trackBgPaint.setStyle(Paint.Style.FILL);
        barFillPaint.setStyle(Paint.Style.FILL);
        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeWidth(1.0f * density);

        iconPaint.setStyle(Paint.Style.STROKE);
        iconPaint.setStrokeCap(Paint.Cap.ROUND);
        iconPaint.setStrokeJoin(Paint.Join.ROUND);

        screwPaint.setStyle(Paint.Style.FILL);

        freqLinePaint.setStyle(Paint.Style.STROKE);
        freqLinePaint.setStrokeWidth(1.65f * density);
        freqLinePaint.setStrokeCap(Paint.Cap.ROUND);
        freqLinePaint.setStrokeJoin(Paint.Join.ROUND);

        freqFillPaint.setStyle(Paint.Style.FILL);
        setThemeSkin(UiStyleMode.NEON_WAVE_V2);
    }

    public void setTargetFps(int fps) {
        int clamped = Math.max(12, Math.min(60, fps));
        this.frameIntervalMs = Math.max(16L, Math.round(1000f / clamped));
    }

    public void setExternallyDriven60fps(boolean external) {
        this.externallyDriven60fps = external;
        if (external) {
            removeCallbacks(animRunnable);
        }
    }

    public void stepUnifiedRenderFrame(long nowMs) {
        if (getVisibility() != VISIBLE || !isVisibleInViewport()) {
            return;
        }
        if (!playing && excursionNorm <= 0.003f && thermalLoadNorm <= 0.002f && splDb <= 1f) {
            return;
        }
        stepSimulation(nowMs);
        invalidate();
    }

    public void setLiveSplDbfs50ms(float splDbfs50ms) {
        this.rawSplDbfs50ms = Float.isFinite(splDbfs50ms) ? splDbfs50ms : -48f;
    }

    public void setThemeSkin(@Nullable UiStyleMode mode) {
        UiStyleMode safe = mode != null ? mode : UiStyleMode.NEON_WAVE_V2;
        this.themeSkin = safe;
        this.isLightSkin = !safe.isDarkCanvas;
        if (safe == UiStyleMode.AMBER_EMBER) {
            accentPrimary = 0xFFFF6A1A;
            accentSecondary = 0xFFFFB273;
            chassisBorderColor = 0x80FF6A1A;
            cardBgColor = 0xE614171C;
            cardNeutralBorder = 0x44FF8E3C;
        } else if (safe == UiStyleMode.MAGENTA_BIG_KNOB) {
            accentPrimary = 0xFFE62EE6;
            accentSecondary = 0xFFFF75FF;
            chassisBorderColor = 0x80E62EE6;
            cardBgColor = 0xE61C1921;
            cardNeutralBorder = 0x44E62EE6;
        } else if (safe == UiStyleMode.MAGMA_TUBE_RACK) {
            accentPrimary = 0xFFFFB347;
            accentSecondary = 0xFFC43D2C;
            chassisBorderColor = 0x80FFB347;
            cardBgColor = 0xE612161E;
            cardNeutralBorder = 0x446B7482;
        } else if (isLightSkin) {
            accentPrimary = 0xFF0284C7;
            accentSecondary = 0xFF7C3AED;
            chassisBorderColor = 0x700284C7;
            cardBgColor = 0xE60F172A;
            cardNeutralBorder = 0x4438BDF8;
        } else {
            accentPrimary = 0xFF35E0FF;
            accentSecondary = 0xFFFF4FD8;
            chassisBorderColor = 0x6635E0FF;
            cardBgColor = 0xCC0D131E;
            cardNeutralBorder = 0x3364748B;
        }
        rebuildStaticShaders(getWidth(), getHeight());
        invalidate();
    }

    /** Real STREAM_MUSIC attenuation dB on the active route (API 28+), NaN if unknown. */
    private float readVolumeDb() {
        long now = SystemClock.uptimeMillis();
        if (now - volumeDbReadAtMs < 250L) return cachedVolumeDb;
        volumeDbReadAtMs = now;
        cachedVolumeDb = Float.NaN;
        if (Build.VERSION.SDK_INT < 28) return cachedVolumeDb;
        try {
            AudioManager am = (AudioManager) getContext()
                    .getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return cachedVolumeDb;
            int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            if (cur <= 0) return cachedVolumeDb;
            int deviceType = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER;
            for (AudioDeviceInfo dev : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = dev.getType();
                if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                        || t == AudioDeviceInfo.TYPE_BLE_HEADSET
                        || t == AudioDeviceInfo.TYPE_BLE_SPEAKER) {
                    deviceType = t;
                    break;
                }
                if (t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                        || t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                        || t == AudioDeviceInfo.TYPE_USB_HEADSET) {
                    deviceType = t;
                }
            }
            float db = am.getStreamVolumeDb(AudioManager.STREAM_MUSIC, cur, deviceType);
            if (Float.isFinite(db) && db <= 0.5f && db >= -80f) cachedVolumeDb = db;
        } catch (Throwable ignored) {
            cachedVolumeDb = Float.NaN;
        }
        return cachedVolumeDb;
    }

    /** User SPL calibration offset dB (spl_calibration_offset_db), clamped
     *  +-30 dB, re-read at most every 250 ms. 0 = uncalibrated reference. */
    private float readSplCalibrationDb() {
        long now = SystemClock.uptimeMillis();
        if (now - splCalibReadAtMs < 250L) return cachedSplCalibDb;
        splCalibReadAtMs = now;
        float calibDb = 0f;
        if (hearingPrefs != null) {
            try {
                calibDb = hearingPrefs.getFloat("spl_calibration_offset_db", 0f);
            } catch (ClassCastException ignored) {
                calibDb = 0f;
            }
        }
        if (!Float.isFinite(calibDb)) calibDb = 0f;
        cachedSplCalibDb = Math.max(-30f, Math.min(30f, calibDb));
        return cachedSplCalibDb;
    }

    public void setPlaying(boolean playing) {
        if (this.playing != playing) {
            this.playing = playing;
            lastTickMs = SystemClock.uptimeMillis();
            if (playing && !externallyDriven60fps && getVisibility() == VISIBLE && isVisibleInViewport()) {
                removeCallbacks(animRunnable);
                postOnAnimation(animRunnable);
            } else if (!playing) {
                removeCallbacks(animRunnable);
                stepSimulation(lastTickMs);
                invalidate();
            }
        }
    }

    /**
     * Feeds 100% real DSP/audio telemetry into Speaker Metrics.
     *
     * @param subBassPeakDb  real NeonDspAudioProcessor.getLiveSubBassPeakDb() (-48..+5 dB)
     * @param autoGainRms    real NeonDspAudioProcessor.getAutoGainRms() (0..1)
     * @param leftAvgDb      real latestLeftAvgDb (-48..+5 dB)
     * @param rightAvgDb     real latestRightAvgDb (-48..+5 dB)
     * @param volumeScale    real latestOutputVolumeScale (0..1)
     * @param deviceKey      real live hardware route ("bluetooth", "wired", "speaker")
     * @param bars           live 32-band FFT bars (used for upper-mid 2k-6kHz ear fatigue dose)
     * @param responseDb20to20k real post-EQ 20Hz..20kHz curve from computeSpeakerFrequencyResponseCurve
     */
    public void updateMetrics(
            float subBassPeakDb,
            float autoGainRms,
            float leftAvgDb,
            float rightAvgDb,
            float volumeScale,
            @Nullable String deviceKey,
            @Nullable float[] bars,
            @Nullable float[] responseDb20to20k) {
        this.rawSubBassPeakDb = subBassPeakDb;
        this.rawAutoGainRms = Math.max(0f, Math.min(1.5f, autoGainRms));
        this.rawLeftAvgDb = leftAvgDb;
        this.rawRightAvgDb = rightAvgDb;
        this.rawOutputVolScale = Math.max(0f, Math.min(1f, volumeScale));

        String dev = (deviceKey != null && !deviceKey.trim().isEmpty())
                ? deviceKey.trim().toLowerCase(Locale.US)
                : "speaker";
        this.outputDeviceKey = dev;

        if (bars != null && bars.length >= 26) {
            float hmSum = 0f;
            int count = 0;
            for (int i = 16; i <= 25 && i < bars.length; i++) {
                hmSum += Math.max(0f, Math.min(1f, bars[i]));
                count++;
            }
            this.rawHighMidEnergy = count > 0 ? (hmSum / count) : 0f;
        } else {
            this.rawHighMidEnergy = 0f;
        }

        if (responseDb20to20k != null && responseDb20to20k.length > 0) {
            int n = Math.min(RESPONSE_POINTS, responseDb20to20k.length);
            boolean changed = !hasResponseCurve;
            float maxAbs = 0f;
            for (int i = 0; i < n; i++) {
                float v = responseDb20to20k[i];
                if (Float.isNaN(v) || Float.isInfinite(v)) v = 0f;
                if (Math.abs(rawResponseDb[i] - v) > 0.04f) changed = true;
                rawResponseDb[i] = v;
                float av = Math.abs(v);
                if (av > maxAbs) maxAbs = av;
            }
            if (n < RESPONSE_POINTS && n > 0) {
                float last = rawResponseDb[n - 1];
                for (int i = n; i < RESPONSE_POINTS; i++) rawResponseDb[i] = last;
            }
            hasResponseCurve = true;
            if (changed) {
                responseFlatPlusMinusDb = maxAbs;
                responseCurveDirty = true;
            }
        }

        stepSimulation(SystemClock.uptimeMillis());
        if (!externallyDriven60fps && isShown() && isVisibleInViewport()) {
            postInvalidateOnAnimation();
        }
    }

    /**
     * Feeds the WHO/NIOSH modeled daily listening dose (%) from [AudioAnalyzer]
     * so the Fatigue meter stays synchronized with the Hearing Safety card.
     */
    public void setHearingDosePercentEst(float dosePercent) {
        this.externalHearingDosePct = Float.isFinite(dosePercent)
                ? Math.max(0f, Math.min(100f, dosePercent))
                : 0f;
    }

    public float getExcursionPercent() {
        return excursionNorm * 100f;
    }

    public float getThermalLoadPercent() {
        return thermalLoadNorm * 100f;
    }

    public float getSplDb() {
        return splDb;
    }

    public float getBalanceSigned() {
        return balanceSigned;
    }

    public float getFatiguePercent() {
        return fatigueNorm * 100f;
    }

    public float getResponseFlatnessPlusMinusDb() {
        return responseFlatPlusMinusDb;
    }

    private void stepSimulation(long now) {
        if (lastTickMs == 0L) lastTickMs = now;
        float dt = Math.min(0.15f, Math.max(0.004f, (now - lastTickMs) / 1000f));
        lastTickMs = now;

        boolean activeAudio = playing && rawOutputVolScale > 0.005f;
        float volSqrt = (float) Math.sqrt(Math.max(0f, rawOutputVolScale));

        // 1. EXCURSION METER (60fps dt-compensated real liveSubBassPeakDb / 120Hz sub-bass cone drive)
        float targetExcursion = 0f;
        if (activeAudio && rawSubBassPeakDb > -46f) {
            float dbNorm = Math.max(0f, Math.min(1f, (rawSubBassPeakDb + 34f) / 36.5f));
            targetExcursion = Math.max(0f, Math.min(1f, dbNorm * (0.35f + 0.65f * volSqrt)));
        }
        float excRate = 1f - (float) Math.exp(-dt / (targetExcursion > excursionNorm ? 0.016 : 0.065));
        excursionNorm += (targetExcursion - excursionNorm) * excRate;
        if (excursionNorm < 0.003f) excursionNorm = 0f;

        // 2. THERMAL LOAD METER (60fps continuous real autoGainRms power dissipation thermal RC integrator)
        float targetThermal = 0f;
        if (activeAudio) {
            float rmsDrive = Math.max(0f, Math.min(1f, (rawAutoGainRms * 2.15f) * (0.4f + 0.6f * rawOutputVolScale)));
            float subHeat = excursionNorm * 0.28f;
            targetThermal = Math.max(0f, Math.min(1f, rmsDrive * 0.85f + subHeat));
        }
        float thermAlpha = targetThermal > thermalLoadNorm
                ? Math.min(1f, dt * 0.65f)
                : Math.min(1f, dt * 0.30f);
        thermalLoadNorm += (targetThermal - thermalLoadNorm) * thermAlpha;
        if (thermalLoadNorm < 0.002f) thermalLoadNorm = 0f;

        // 3. SPL ESTIMATE: ref (assumed, uncalibrated) + RMS dBFS + full volume dB.
        // rawSplDbfs50ms is short RMS dBFS; rawLeft/RightAvgDb are VU dB -> dBFS = VU + VU_REFERENCE (-18).
        float targetSpl = 0f;
        if (activeAudio && (rawSplDbfs50ms > -70f || rawLeftAvgDb > -45f || rawRightAvgDb > -45f)) {
            float stereoRmsDbfs;
            if (rawSplDbfs50ms > -70f) {
                stereoRmsDbfs = rawSplDbfs50ms;
            } else {
                double powL = Math.pow(10.0, (rawLeftAvgDb + com.powermusic.audio.AudioSpectrumTapProcessor.VU_REFERENCE_DBFS) / 10.0);
                double powR = Math.pow(10.0, (rawRightAvgDb + com.powermusic.audio.AudioSpectrumTapProcessor.VU_REFERENCE_DBFS) / 10.0);
                stereoRmsDbfs = (float) (10.0 * Math.log10(Math.max(1e-12, 0.5 * (powL + powR))));
            }
            // 6.2.21: real route attenuation dB, not 20*log10(index/max)
            // (index fraction is not amplitude; Bluetooth SPL dropped
            // illogically). Linear form only as pre-API-28 EST fallback.
            float realVolDb = readVolumeDb();
            float volDb = Float.isFinite(realVolDb) ? realVolDb
                    : (float) (20.0 * Math.log10(Math.max(1e-4, rawOutputVolScale)));
            targetSpl = SPL_REF_DB_AT_FULL_SCALE + stereoRmsDbfs + volDb
                    + readSplCalibrationDb();
        }
        // No extra smoothing stage (was attack tau 12 ms / decay tau 50 ms on
        // top of the tap's tau 25 ms RMS): show the estimate as computed.
        splDb = targetSpl;

        // 4. STEREO BALANCE METER (real latestLeftAvgDb - latestRightAvgDb)
        float targetDiff = 0f;
        float targetBalSigned = 0f;
        if (activeAudio && (rawLeftAvgDb > -45f || rawRightAvgDb > -45f)) {
            targetDiff = rawRightAvgDb - rawLeftAvgDb; // + means Right louder, - means Left louder
            targetBalSigned = Math.max(-1f, Math.min(1f, targetDiff / 6.0f));
        }
        float balAlpha = 1f - (float) Math.exp(-dt * 18.0);
        balanceDiffDb += (targetDiff - balanceDiffDb) * balAlpha;
        balanceSigned += (targetBalSigned - balanceSigned) * balAlpha;
        if (Math.abs(balanceSigned) < 0.004f) {
            balanceSigned = 0f;
            balanceDiffDb = 0f;
        }

        // 6. FATIGUE METER [EST] (SPL + 2k-6kHz transient load combined with WHO/NIOSH daily dose EST)
        float targetFatigue = 0f;
        if (activeAudio && splDb > 78f) {
            float splExcess = Math.max(0f, Math.min(1f, (splDb - 78f) / 36f));
            targetFatigue = Math.max(0f, Math.min(1f, splExcess * 0.78f + rawHighMidEnergy * 0.34f));
        }
        float fatAlpha = targetFatigue > fatigueNorm
                ? Math.min(1f, dt * 0.48f)
                : Math.min(1f, dt * 0.25f);
        fatigueNorm += (targetFatigue - fatigueNorm) * fatAlpha;
        fatigueNorm = Math.max(fatigueNorm, externalHearingDosePct / 100f);
        if (fatigueNorm < 0.002f) fatigueNorm = 0f;

        refreshCachedStrings(activeAudio);
    }

    private void refreshCachedStrings(boolean activeAudio) {
        int excPct = activeAudio ? Math.max(0, Math.min(100, Math.round(excursionNorm * 100f))) : -1;
        if (excPct != cachedExcPct) {
            cachedExcPct = excPct;
            if (!activeAudio) {
                cachedExcText = "-- • NO SIGNAL";
            } else {
                cachedExcText = excPct >= 85
                        ? String.format(Locale.US, "%d%% • WARN (EST)", excPct)
                        : String.format(Locale.US, "%d%% • EST", excPct);
            }
        }

        int thmPct = activeAudio ? Math.max(0, Math.min(100, Math.round(thermalLoadNorm * 100f))) : -1;
        if (thmPct != cachedThmPct) {
            cachedThmPct = thmPct;
            if (!activeAudio) {
                cachedThmText = "-- • NO SIGNAL";
            } else {
                // Relative drive only; no temperature sensor exists, so no °C figure.
                cachedThmText = thmPct >= 80
                        ? String.format(Locale.US, "%d%% • WARN (EST)", thmPct)
                        : String.format(Locale.US, "%d%% • EST", thmPct);
            }
        }

        // Tenths, and the warning follows the printed tenths: 84.6 dB prints
        // "84.6" and does not warn (the old rounded int warned at 84.5+).
        int splTenths = activeAudio ? Math.round(splDb * 10f) : Integer.MIN_VALUE;
        if (splTenths != cachedSplTenths) {
            cachedSplTenths = splTenths;
            boolean calibrated = readSplCalibrationDb() != 0f;
            cachedSplText = activeAudio
                    ? String.format(Locale.US, "%.1f dB SPL", splTenths / 10f)
                    : "--.- dB SPL";
            cachedSplSub = !activeAudio ? "EST • NO SIGNAL"
                    : (splTenths >= 850
                            ? (calibrated ? "EST CAL • WARN >=85.0" : "EST UNCAL • WARN >=85.0")
                            : (calibrated ? "EST CAL • REF 105@0dBFS" : "EST UNCAL • REF 105@0dBFS"));
        }

        int balTenths = activeAudio
                ? Math.round(balanceDiffDb * 10f)
                : Integer.MIN_VALUE + 1;
        if (balTenths != cachedBalPct) {
            cachedBalPct = balTenths;
            if (!activeAudio) {
                cachedBalText = "--";
                cachedBalSub = "BALANCE • NO SIGNAL";
            } else if (Math.abs(balTenths) < 2) {
                cachedBalText = "0.0dB CTR";
                cachedBalSub = "BALANCE R-L • CENTER";
            } else if (balTenths > 0) {
                cachedBalText = String.format(Locale.US, "+%.1fdB R", balTenths / 10f);
                cachedBalSub = "BALANCE R-L • R LOUDER";
            } else {
                cachedBalText = String.format(Locale.US, "+%.1fdB L", -balTenths / 10f);
                cachedBalSub = "BALANCE R-L • L LOUDER";
            }
        }

        int respTenths = Math.round(responseFlatPlusMinusDb * 10f);
        if (respTenths != cachedRespTenths) {
            cachedRespTenths = respTenths;
            float val = respTenths / 10f;
            cachedRespText = val <= 1.8f
                    ? String.format(Locale.US, "POST-EQ FLAT ±%.1fdB", val)
                    : String.format(Locale.US, "POST-EQ ±%.1fdB", val);
        }

        int fatPct = (activeAudio || externalHearingDosePct > 0.1f)
                ? Math.max(0, Math.min(100, Math.round(fatigueNorm * 100f)))
                : -1;
        if (fatPct != cachedFatPct) {
            cachedFatPct = fatPct;
            if (fatPct < 0) {
                cachedFatText = "-- • EST";
            } else {
                cachedFatText = fatPct >= 75
                        ? String.format(Locale.US, "%d%% • WARN (EST)", fatPct)
                        : String.format(Locale.US, "%d%% • EST", fatPct);
            }
        }

        boolean anyWarn = excPct >= 85 || thmPct >= 80 || (activeAudio && splTenths >= 850) || fatPct >= 75;
        int devCode = ("bluetooth".equals(outputDeviceKey) ? 1 : ("wired".equals(outputDeviceKey) ? 2 : 0))
                | (anyWarn ? 8 : 0) | (activeAudio ? 16 : 0);
        if (devCode != cachedDevBadgeState) {
            cachedDevBadgeState = devCode;
            String devPrefix = "bluetooth".equals(outputDeviceKey) ? "BT"
                    : ("wired".equals(outputDeviceKey) ? "WIRED" : "SPK");
            // Alert derives from EST meters, so the badge keeps its [EST] mark.
            cachedDevBadge = anyWarn ? (devPrefix + " • ALERT [EST]")
                    : (activeAudio ? (devPrefix + " • EST") : (devPrefix + " • IDLE"));
        }
    }

    private boolean isVisibleInViewport() {
        return getLocalVisibleRect(viewportRect) && viewportRect.height() > 0;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        layoutGeometry(w, h);
        rebuildStaticShaders(w, h);
        responseCurveDirty = true;
    }

    private void layoutGeometry(int w, int h) {
        if (w <= 0 || h <= 0) return;
        float pad = 5f * density;
        outerRect.set(pad * 0.5f, pad * 0.5f, w - pad * 0.5f, h - pad * 0.5f);

        float innerL = outerRect.left + 8f * density;
        float innerR = outerRect.right - 8f * density;
        float topY = outerRect.top + 7f * density;
        float headerH = 22f * density;
        headerRect.set(innerL, topY, innerR, topY + headerH);
        statusPillRect.set(headerRect.right - 76f * density, headerRect.top + 3f * density,
                headerRect.right - 5f * density, headerRect.bottom - 3f * density);

        float gridTop = headerRect.bottom + 6f * density;
        float gridBottom = outerRect.bottom - 7f * density;
        float rowGap = 5.5f * density;
        float colGap = 5.5f * density;
        float cardH = Math.max(40f * density, (gridBottom - gridTop - rowGap) * 0.5f);
        float cardW = (innerR - innerL - colGap * 2f) / 3f;

        for (int r = 0; r < 2; r++) {
            float cy0 = gridTop + r * (cardH + rowGap);
            float cy1 = cy0 + cardH;
            for (int c = 0; c < 3; c++) {
                float cx0 = innerL + c * (cardW + colGap);
                cardRects[r * 3 + c].set(cx0, cy0, cx0 + cardW, cy1);
            }
        }

        // Card 0: Excursion Track
        RectF c0 = cardRects[0];
        float trackH = Math.max(8f * density, c0.height() * 0.145f);
        excTrackRect.set(c0.left + 8f * density, c0.top + c0.height() * 0.36f,
                c0.right - 8f * density, c0.top + c0.height() * 0.36f + trackH);

        // Card 1: Thermal Track
        RectF c1 = cardRects[1];
        thmTrackRect.set(c1.left + 8f * density, c1.top + c1.height() * 0.36f,
                c1.right - 8f * density, c1.top + c1.height() * 0.36f + trackH);

        // Card 3: Balance Track
        RectF c3 = cardRects[3];
        balTrackRect.set(c3.left + 10f * density, c3.top + c3.height() * 0.42f,
                c3.right - 10f * density, c3.top + c3.height() * 0.42f + 4f * density);

        // Card 4: Frequency Response Plot
        RectF c4 = cardRects[4];
        freqPlotRect.set(c4.left + 7f * density, c4.top + c4.height() * 0.28f,
                c4.right - 7f * density, c4.top + c4.height() * 0.68f);

        // Card 5: Fatigue Track
        RectF c5 = cardRects[5];
        fatTrackRect.set(c5.left + 8f * density, c5.top + c5.height() * 0.36f,
                c5.right - 8f * density, c5.top + c5.height() * 0.36f + trackH);
    }

    private void rebuildStaticShaders(int w, int h) {
        if (w <= 0 || h <= 0) return;
        outerGlassGrad = new LinearGradient(
                outerRect.left, outerRect.top, outerRect.left, outerRect.bottom,
                isLightSkin ? new int[]{0xFF1E293B, 0xFF0F172A, 0xFF0B1120}
                        : new int[]{0xFF172235, 0xFF0E1522, 0xFF090D16},
                new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP);

        headerPillGrad = new LinearGradient(
                headerRect.left, headerRect.top, headerRect.right, headerRect.top,
                new int[]{0x441B3B5A, 0x44233354, 0x441B2945},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);

        if (excTrackRect.width() > 1f) {
            excBarGrad = new LinearGradient(
                    excTrackRect.left, 0f, excTrackRect.right, 0f,
                    new int[]{0xFF22C55E, 0xFFFACC15, 0xFFEF4444},
                    new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP);
        }
        if (thmTrackRect.width() > 1f) {
            thmBarGrad = new LinearGradient(
                    thmTrackRect.left, 0f, thmTrackRect.right, 0f,
                    new int[]{0xFF0EA5E9, 0xFFF97316, 0xFFEF4444},
                    new float[]{0f, 0.58f, 1f}, Shader.TileMode.CLAMP);
        }
        if (fatTrackRect.width() > 1f) {
            fatBarGrad = new LinearGradient(
                    fatTrackRect.left, 0f, fatTrackRect.right, 0f,
                    new int[]{0xFF22C55E, 0xFFFACC15, 0xFFEF4444},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
        }
        if (freqPlotRect.height() > 1f) {
            freqAreaGrad = new LinearGradient(
                    0f, freqPlotRect.top, 0f, freqPlotRect.bottom,
                    new int[]{0x5535E0FF, 0x1035E0FF},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP);
        }
    }

    private void rebuildFrequencyPathIfDirty() {
        if (!responseCurveDirty || freqPlotRect.width() <= 2f) return;
        responseCurveDirty = false;
        freqPath.reset();
        freqFillPath.reset();
        float x0 = freqPlotRect.left;
        float w = freqPlotRect.width();
        float midY = freqPlotRect.centerY();
        float halfH = freqPlotRect.height() * 0.44f;

        for (int i = 0; i < RESPONSE_POINTS; i++) {
            float nx = i / (float) (RESPONSE_POINTS - 1);
            float x = x0 + nx * w;
            float db = hasResponseCurve ? rawResponseDb[i] : 0f;
            float clampedNorm = Math.max(-1f, Math.min(1f, db / 14f));
            float y = midY - clampedNorm * halfH;
            if (i == 0) {
                freqPath.moveTo(x, y);
                freqFillPath.moveTo(x, freqPlotRect.bottom);
                freqFillPath.lineTo(x, y);
            } else {
                freqPath.lineTo(x, y);
                freqFillPath.lineTo(x, y);
            }
        }
        freqFillPath.lineTo(freqPlotRect.right, freqPlotRect.bottom);
        freqFillPath.close();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getWidth() <= 0 || getHeight() <= 0) return;

        // 1. Outer Hardware Glass Chassis
        float outerCorner = 14f * density;
        outerGlassPaint.setShader(outerGlassGrad);
        canvas.drawRoundRect(outerRect, outerCorner, outerCorner, outerGlassPaint);
        outerRimPaint.setColor(chassisBorderColor);
        canvas.drawRoundRect(outerRect, outerCorner, outerCorner, outerRimPaint);

        // Corner industrial screws
        screwPaint.setColor(0x5594A3B8);
        float sr = 2.1f * density;
        float scOff = 7f * density;
        canvas.drawCircle(outerRect.left + scOff, outerRect.top + scOff, sr, screwPaint);
        canvas.drawCircle(outerRect.right - scOff, outerRect.top + scOff, sr, screwPaint);
        canvas.drawCircle(outerRect.left + scOff, outerRect.bottom - scOff, sr, screwPaint);
        canvas.drawCircle(outerRect.right - scOff, outerRect.bottom - scOff, sr, screwPaint);

        // 2. Top Header Capsule ("SPEAKER METRICS • REAL-TIME MONITOR")
        float hdrCorner = 8f * density;
        headerPillPaint.setShader(headerPillGrad);
        canvas.drawRoundRect(headerRect, hdrCorner, hdrCorner, headerPillPaint);
        headerBorderPaint.setColor(chassisBorderColor);
        canvas.drawRoundRect(headerRect, hdrCorner, hdrCorner, headerBorderPaint);

        headerTextPaint.setColor(0xFFE2E8F0);
        headerTextPaint.setTextSize(9.0f * density);
        float hdrTextY = headerRect.centerY() - (headerTextPaint.descent() + headerTextPaint.ascent()) * 0.5f;
        canvas.drawText("SPEAKER METRICS • REAL-TIME MONITOR", headerRect.left + 8f * density, hdrTextY, headerTextPaint);

        boolean anyWarn = cachedExcPct >= 85 || cachedThmPct >= 80
                || (playing && cachedSplTenths >= 850) || cachedFatPct >= 75;
        badgeBgPaint.setColor(anyWarn ? 0xCC3B0D14 : 0xCC091826);
        badgeBorderPaint.setColor(anyWarn ? 0xEEFF4D6D : chassisBorderColor);
        canvas.drawRoundRect(statusPillRect, 6f * density, 6f * density, badgeBgPaint);
        canvas.drawRoundRect(statusPillRect, 6f * density, 6f * density, badgeBorderPaint);
        badgeTextPaint.setColor(anyWarn ? 0xFFFF8FA3 : accentPrimary);
        badgeTextPaint.setTextSize(7.4f * density);
        float badgeY = statusPillRect.centerY() - (badgeTextPaint.descent() + badgeTextPaint.ascent()) * 0.5f;
        canvas.drawText(cachedDevBadge, statusPillRect.centerX(), badgeY, badgeTextPaint);

        // 3. Draw all 6 Real-Time Metric Cards
        drawExcursionCard(canvas, cardRects[0]);
        drawThermalCard(canvas, cardRects[1]);
        drawSplCard(canvas, cardRects[2]);
        drawBalanceCard(canvas, cardRects[3]);
        drawFrequencyResponseCard(canvas, cardRects[4]);
        drawFatigueCard(canvas, cardRects[5]);
    }

    private void drawCardShell(Canvas canvas, RectF r, boolean warn, int warnColor, String title) {
        float corner = 9.5f * density;
        cardPaint.setColor(warn ? 0xD91E0F14 : cardBgColor);
        canvas.drawRoundRect(r, corner, corner, cardPaint);
        cardBorderPaint.setColor(warn ? warnColor : cardNeutralBorder);
        canvas.drawRoundRect(r, corner, corner, cardBorderPaint);

        cardTitlePaint.setColor(warn ? 0xFFFFD166 : 0xFFE2E8F0);
        cardTitlePaint.setTextSize(7.1f * density);
        float titleY = r.top + 12.5f * density;
        canvas.drawText(title, r.left + 17.5f * density, titleY, cardTitlePaint);
    }

    private void drawExcursionCard(Canvas canvas, RectF r) {
        boolean warn = cachedExcPct >= 85;
        drawCardShell(canvas, r, warn, 0xEEFFB02E, "EXCURSION [EST]");

        // Speaker cone mini glyph
        float icx = r.left + 10.5f * density;
        float icy = r.top + 10.2f * density;
        iconPaint.setColor(warn ? 0xFFFFB02E : 0xFF4ADE80);
        iconPaint.setStrokeWidth(1.25f * density);
        canvas.drawCircle(icx - 1f * density, icy, 2.3f * density, iconPaint);
        tempRect.set(icx - 1f * density, icy - 4.2f * density, icx + 4.5f * density, icy + 4.2f * density);
        canvas.drawArc(tempRect, -45f, 90f, false, iconPaint);

        // Gradient Progress Bar
        float trackRad = excTrackRect.height() * 0.5f;
        trackBgPaint.setColor(0xFF1E293B);
        canvas.drawRoundRect(excTrackRect, trackRad, trackRad, trackBgPaint);

        if (excursionNorm > 0.01f) {
            float fillW = Math.max(excTrackRect.height(), excTrackRect.width() * Math.min(1f, excursionNorm));
            excFillRect.set(excTrackRect.left, excTrackRect.top, excTrackRect.left + fillW, excTrackRect.bottom);
            barFillPaint.setShader(excBarGrad);
            canvas.drawRoundRect(excFillRect, trackRad, trackRad, barFillPaint);
            barFillPaint.setShader(null);
        }

        // 85% Warning Threshold tick
        float warnX = excTrackRect.left + excTrackRect.width() * 0.85f;
        tickPaint.setColor(0xBBFFFFFF);
        canvas.drawLine(warnX, excTrackRect.top - 1.5f * density, warnX, excTrackRect.bottom + 1.5f * density, tickPaint);

        cardValuePaint.setTextSize(8.2f * density);
        cardValuePaint.setColor(warn ? 0xFFFFB02E : 0xFF4ADE80);
        canvas.drawText(cachedExcText, r.centerX(), r.bottom - 16.5f * density, cardValuePaint);

        cardSubPaint.setTextSize(6.6f * density);
        cardSubPaint.setColor(0xFF94A3B8);
        canvas.drawText("حركة مخروط السماعة • EST", r.centerX(), r.bottom - 6.5f * density, cardSubPaint);
    }

    private void drawThermalCard(Canvas canvas, RectF r) {
        boolean warn = cachedThmPct >= 80;
        drawCardShell(canvas, r, warn, 0xEEFF4D6D, "THERMAL [EST]");

        // Thermometer mini glyph
        float icx = r.left + 10.5f * density;
        float icy = r.top + 10.2f * density;
        iconPaint.setColor(warn ? 0xFFFF4D6D : 0xFF38BDF8);
        iconPaint.setStrokeWidth(1.3f * density);
        canvas.drawLine(icx, icy - 4.2f * density, icx, icy + 1.6f * density, iconPaint);
        canvas.drawCircle(icx, icy + 2.8f * density, 2.0f * density, iconPaint);

        float trackRad = thmTrackRect.height() * 0.5f;
        trackBgPaint.setColor(0xFF1E293B);
        canvas.drawRoundRect(thmTrackRect, trackRad, trackRad, trackBgPaint);

        if (thermalLoadNorm > 0.01f) {
            float fillW = Math.max(thmTrackRect.height(), thmTrackRect.width() * Math.min(1f, thermalLoadNorm));
            thmFillRect.set(thmTrackRect.left, thmTrackRect.top, thmTrackRect.left + fillW, thmTrackRect.bottom);
            barFillPaint.setShader(thmBarGrad);
            canvas.drawRoundRect(thmFillRect, trackRad, trackRad, barFillPaint);
            barFillPaint.setShader(null);
        }

        // 80% Warning Threshold tick
        float warnX = thmTrackRect.left + thmTrackRect.width() * 0.80f;
        tickPaint.setColor(0xBBFFFFFF);
        canvas.drawLine(warnX, thmTrackRect.top - 1.5f * density, warnX, thmTrackRect.bottom + 1.5f * density, tickPaint);

        cardValuePaint.setTextSize(8.2f * density);
        cardValuePaint.setColor(warn ? 0xFFFF6B81 : (cachedThmPct > 55 ? 0xFFFB923C : 0xFF38BDF8));
        canvas.drawText(cachedThmText, r.centerX(), r.bottom - 16.5f * density, cardValuePaint);

        cardSubPaint.setTextSize(6.2f * density);
        cardSubPaint.setColor(0xFF94A3B8);
        canvas.drawText("MODELED VOICE COIL • EST", r.centerX(), r.bottom - 6.5f * density, cardSubPaint);
    }

    private void drawSplCard(Canvas canvas, RectF r) {
        boolean warn = playing && cachedSplTenths >= 850; // >=85.0 printed tenths; NIOSH 85/8h dose-rate criterion (EST)
        drawCardShell(canvas, r, warn, 0xEEFF4D6D, "SPL SIM [EST]");

        // Acoustic bars mini glyph
        float icx = r.left + 9.5f * density;
        float icy = r.top + 10.2f * density;
        iconPaint.setColor(warn ? 0xFFFF4D6D : 0xFF2DD4BF);
        iconPaint.setStrokeWidth(1.3f * density);
        canvas.drawLine(icx - 2f * density, icy - 2f * density, icx - 2f * density, icy + 2f * density, iconPaint);
        canvas.drawLine(icx + 0.5f * density, icy - 4f * density, icx + 0.5f * density, icy + 4f * density, iconPaint);
        canvas.drawLine(icx + 3f * density, icy - 2.5f * density, icx + 3f * density, icy + 2.5f * density, iconPaint);

        cardValuePaint.setTextSize(12.2f * density);
        cardValuePaint.setColor(warn ? 0xFFFF6B81 : (playing ? 0xFF2DD4BF : 0xFF64748B));
        canvas.drawText(cachedSplText, r.centerX(), r.centerY() + 4.5f * density, cardValuePaint);

        cardSubPaint.setTextSize(7.2f * density);
        cardSubPaint.setColor(warn ? 0xFFFFB02E : 0xFF34D399);
        canvas.drawText(cachedSplSub, r.centerX(), r.bottom - 7.5f * density, cardSubPaint);
    }

    private void drawBalanceCard(Canvas canvas, RectF r) {
        drawCardShell(canvas, r, false, cardNeutralBorder, "STEREO BALANCE");

        // Balance scale glyph
        float icx = r.left + 10.5f * density;
        float icy = r.top + 10.2f * density;
        iconPaint.setColor(0xFFFACC15);
        iconPaint.setStrokeWidth(1.25f * density);
        canvas.drawLine(icx - 3.5f * density, icy, icx + 3.5f * density, icy, iconPaint);
        canvas.drawLine(icx, icy - 3f * density, icx, icy + 3.5f * density, iconPaint);

        // Balance track with center marker & live directional pointer
        float rad = balTrackRect.height() * 0.5f;
        trackBgPaint.setColor(0xFF1E293B);
        canvas.drawRoundRect(balTrackRect, rad, rad, trackBgPaint);

        float cx = balTrackRect.centerX();
        tickPaint.setColor(0xAA94A3B8);
        canvas.drawLine(cx, balTrackRect.top - 3.5f * density, cx, balTrackRect.bottom + 3.5f * density, tickPaint);

        float ptrX = cx + balanceSigned * (balTrackRect.width() * 0.44f);
        barFillPaint.setColor(0xFFFACC15);
        if (Math.abs(ptrX - cx) > 2f * density) {
            tempRect.set(Math.min(cx, ptrX), balTrackRect.top, Math.max(cx, ptrX), balTrackRect.bottom);
            canvas.drawRoundRect(tempRect, rad, rad, barFillPaint);
        }
        canvas.drawCircle(ptrX, balTrackRect.centerY(), 3.6f * density, barFillPaint);

        cardValuePaint.setTextSize(8.4f * density);
        cardValuePaint.setColor(Math.abs(cachedBalPct) < 2 ? 0xFF38BDF8 : 0xFFFDE047);
        canvas.drawText(cachedBalText, r.centerX(), r.bottom - 16.5f * density, cardValuePaint);

        cardSubPaint.setTextSize(6.2f * density);
        cardSubPaint.setColor(0xFF94A3B8);
        canvas.drawText(cachedBalSub, r.centerX(), r.bottom - 6.5f * density, cardSubPaint);
    }

    private void drawFrequencyResponseCard(Canvas canvas, RectF r) {
        drawCardShell(canvas, r, false, cardNeutralBorder, "FREQ RESPONSE");

        // Curve glyph
        float icx = r.left + 10.0f * density;
        float icy = r.top + 10.2f * density;
        iconPaint.setColor(accentPrimary);
        iconPaint.setStrokeWidth(1.25f * density);
        iconPath.reset();
        iconPath.moveTo(icx - 3.5f * density, icy + 1.5f * density);
        iconPath.lineTo(icx - 1f * density, icy - 2f * density);
        iconPath.lineTo(icx + 1.5f * density, icy + 1.5f * density);
        iconPath.lineTo(icx + 3.8f * density, icy - 1.5f * density);
        canvas.drawPath(iconPath, iconPaint);

        // 0dB center line
        tickPaint.setColor(0x4094A3B8);
        canvas.drawLine(freqPlotRect.left, freqPlotRect.centerY(),
                freqPlotRect.right, freqPlotRect.centerY(), tickPaint);

        rebuildFrequencyPathIfDirty();
        if (freqAreaGrad != null) {
            freqFillPaint.setShader(freqAreaGrad);
            canvas.drawPath(freqFillPath, freqFillPaint);
            freqFillPaint.setShader(null);
        }
        freqLinePaint.setColor(accentPrimary);
        canvas.drawPath(freqPath, freqLinePaint);

        cardValuePaint.setTextSize(7.2f * density);
        cardValuePaint.setColor(responseFlatPlusMinusDb <= 1.8f ? 0xFF34D399 : 0xFF35E0FF);
        canvas.drawText(cachedRespText, r.centerX(), r.bottom - 14.8f * density, cardValuePaint);

        cardSubPaint.setTextSize(6.0f * density);
        cardSubPaint.setColor(0xFF94A3B8);
        canvas.drawText("20Hz ───────── 20kHz", r.centerX(), r.bottom - 6.0f * density, cardSubPaint);
    }

    private void drawFatigueCard(Canvas canvas, RectF r) {
        boolean warn = cachedFatPct >= 75;
        drawCardShell(canvas, r, warn, 0xEEFF4D6D, "FATIGUE [EST]");

        // Ear glyph
        float icx = r.left + 10.5f * density;
        float icy = r.top + 10.2f * density;
        iconPaint.setColor(warn ? 0xFFFF4D6D : 0xFFF472B6);
        iconPaint.setStrokeWidth(1.25f * density);
        tempRect.set(icx - 2.8f * density, icy - 3.6f * density, icx + 2.8f * density, icy + 2.5f * density);
        canvas.drawArc(tempRect, -160f, 220f, false, iconPaint);

        float trackRad = fatTrackRect.height() * 0.5f;
        trackBgPaint.setColor(0xFF1E293B);
        canvas.drawRoundRect(fatTrackRect, trackRad, trackRad, trackBgPaint);

        if (fatigueNorm > 0.01f) {
            float fillW = Math.max(fatTrackRect.height(), fatTrackRect.width() * Math.min(1f, fatigueNorm));
            fatFillRect.set(fatTrackRect.left, fatTrackRect.top, fatTrackRect.left + fillW, fatTrackRect.bottom);
            barFillPaint.setShader(fatBarGrad);
            canvas.drawRoundRect(fatFillRect, trackRad, trackRad, barFillPaint);
            barFillPaint.setShader(null);
        }

        float warnX = fatTrackRect.left + fatTrackRect.width() * 0.75f;
        tickPaint.setColor(0xBBFFFFFF);
        canvas.drawLine(warnX, fatTrackRect.top - 1.5f * density, warnX, fatTrackRect.bottom + 1.5f * density, tickPaint);

        cardValuePaint.setTextSize(8.2f * density);
        cardValuePaint.setColor(warn ? 0xFFFF6B81 : 0xFF4ADE80);
        canvas.drawText(cachedFatText, r.centerX(), r.bottom - 16.5f * density, cardValuePaint);

        cardSubPaint.setTextSize(6.2f * density);
        cardSubPaint.setColor(0xFF94A3B8);
        canvas.drawText("WHO/NIOSH DOSE • EST", r.centerX(), r.bottom - 6.5f * density, cardSubPaint);
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && playing && !externallyDriven60fps && isVisibleInViewport()) {
            lastTickMs = SystemClock.uptimeMillis();
            removeCallbacks(animRunnable);
            postOnAnimation(animRunnable);
        } else if (visibility != VISIBLE) {
            removeCallbacks(animRunnable);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(animRunnable);
        super.onDetachedFromWindow();
    }
}
