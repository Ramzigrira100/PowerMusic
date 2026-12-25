package com.powermusic.ui.views;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.powermusic.R;
import com.powermusic.util.LanguageHelper;
import java.util.Locale;

/**
 * Engineering warning lamps for every theme/mode: two channels, three lamps each.
 *
 * <p>Primary API {@link #updateTruePeakLevels}: left pill = True Peak hold (dBTP),
 * right pill = short-term RMS (dBFS), both from the unified tap snapshot
 * (AudioSpectrumTapProcessor.SpectrumFrame.truePeakHoldDbtp / rmsDbfsShort / clipDetected).
 *
 * <p>Thresholds (documented, identical in every theme):
 * <ul>
 *   <li>TP: green آمن TP &lt;= -6 dBTP; yellow متوسط -6 &lt; TP &lt;= -1 dBTP;
 *       red خطر TP &gt; -1 dBTP or a real clip event.</li>
 *   <li>RMS: green آمن RMS &lt;= -18 dBFS; yellow متوسط -18 &lt; RMS &lt;= -12 dBFS
 *       (loud sustained programme, 0..+6 VU on the project calibration
 *       0 VU = -18 dBFS RMS, so -18 dBFS = 0 VU and -12 dBFS = +6 VU);
 *       red خطر RMS &gt; -12 dBFS sustained (very loud,
 *       low crest factor, approaching the limiter ceiling) or a real clip.</li>
 * </ul>
 * Third pill = bass type (خفيف green / متوسط yellow / ثقيل red) from the unified
 * tap's long-integrated energy ratios (Bass Type Index 0..1, thresholds
 * 0.34/0.66 with hysteresis + hold in the tap; see SCIENCE_REFERENCE_AR.md).
 * Number/colour consistency (6.2.1): the zone is classified from the exact
 * rounded value printed in the pill, with NO downgrade hysteresis lag (that lag
 * made RMS -15.8 dBFS read "medium" and -10.2 read "danger"). The RMS pill
 * shows frame.rmsDbfsShort exactly as measured: the tap already integrates it
 * (power-domain tau=25 ms), so this view applies NO second smoothing stage
 * (the old extra tau=100/300 ms stage double-smoothed and under-read loud
 * passages against the VU meters). Colour classifies the printed tenths.
 * TP is already a 1.5 s hold value; a real clip forces red with "CLIP" text.
 * Bass zone likewise derives from the printed BTI hundredths (0.34/0.66).
 * No volume/bass-boost bias: digital levels are pre-volume and are shown as measured.
 * Bar scales: TP -24..+3 dBTP, RMS -48..0 dBFS. Readouts show dB with units, not %.
 *
 * <p>Second row (6.2.14) = OUTPUT intensity actually sent to the headset:
 * digital power % = 100 * 10^(RMS_dBFS/10) of full scale (post-DSP/limiter,
 * same printed rmsDbfsShort as the RMS pill), system volume % read from
 * AudioManager (no new permission), estimated SPL =
 * 105 + RMS_dBFS + real route volume attenuation dB + calibrationOffsetDb
 * (single declared reference: 105 dB at 0 dBFS RMS, max volume, EST UNCAL;
 * same equation as the NIOSH dose in AudioAnalyzer), and physical acoustic
 * intensity I = 10^((SPL-120)/10) W/m^2 (0 dB SPL = 1 pW/m^2 by definition),
 * auto-scaled nW/uW/mW per m^2, tagged [EST] or [CAL] when the user set a
 * calibration offset. 6.2.16 adds, from the same printed SPL: acoustic
 * pressure p = 20 uPa * 10^(SPL/20) (20 uPa is the SPL reference by
 * definition; auto uPa/mPa/Pa) and session acoustic energy density
 * E/A = integral of I dt in J/m^2 (intensity is per square metre, so this
 * is honestly energy per unit area, never an absolute joule total without
 * a stated area). Energy accumulates only while playing, unmuted and
 * signal-active, with dt capped at 250 ms per frame so pauses, hidden
 * views and frame gaps never inflate it; it resets when a new continuous
 * playback session starts (playing false -> true). This is an estimate at the declared reference, never
 * a claimed in-ear measurement. Zones from the printed SPL (6.2.22, hearing
 * dose rate, NIOSH 85 dBA/8 h criterion with 3 dB exchange): green &lt; 75,
 * yellow 75..&lt;85, red &gt;= 85 dB SPL EST sustained. Red means the dose
 * budget is being spent at or above the 8-hour criterion rate, not instant
 * injury. Silence/mute = idle, no invented numbers.
 */
public class SignalWarningLampsView extends View {
    public static final int SKIN_DARK = 0;
    public static final int SKIN_LIGHT_RETRO = 1;
    public static final int SKIN_LIGHT_GLASS = 2;
    public static final int SKIN_STEEL = 3;

    public static final int ZONE_IDLE = 0;
    public static final int ZONE_SAFE = 1;    // آمن (green)
    public static final int ZONE_MEDIUM = 2;  // متوسط (yellow)
    public static final int ZONE_DANGER = 3;  // خطر (red)

    public static final float TP_GREEN_MAX_DBTP = -6.0f;
    public static final float TP_YELLOW_MAX_DBTP = -1.0f;
    public static final float RMS_GREEN_MAX_DBFS = -18.0f;
    public static final float RMS_YELLOW_MAX_DBFS = -12.0f;
    public static final long DOWNGRADE_HOLD_MS = 400L;

    /** Pure threshold classification (no hysteresis); exposed for tests/integrator. */
    public static int classifyTruePeak(float truePeakDbtp, boolean clip) {
        if (clip || truePeakDbtp > TP_YELLOW_MAX_DBTP) return ZONE_DANGER;
        if (truePeakDbtp > TP_GREEN_MAX_DBTP) return ZONE_MEDIUM;
        return ZONE_SAFE;
    }

    /** Pure threshold classification (no hysteresis); exposed for tests/integrator. */
    public static int classifyRms(float rmsDbfs, boolean clip) {
        if (clip || rmsDbfs > RMS_YELLOW_MAX_DBFS) return ZONE_DANGER;
        if (rmsDbfs > RMS_GREEN_MAX_DBFS) return ZONE_MEDIUM;
        return ZONE_SAFE;
    }

    private static final class Channel {
        String title = "";
        String valueText = "--";
        float fillNorm = 0f;
        int zone = ZONE_IDLE;
        long downgradeSinceMs = 0L;
        int cachedTenths = Integer.MIN_VALUE;
        boolean cachedActive = false;
        String statusOverride = null;
        float printedDb = Float.NaN;
    }

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lampPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint statusPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);

    private final RectF cardRect = new RectF();
    private final RectF leftPill = new RectF();
    private final RectF rightPill = new RectF();
    private final RectF bassPill = new RectF();
    private final RectF outputPill = new RectF();
    private final RectF meterTrackRect = new RectF();
    private final RectF meterFillRect = new RectF();

    private final Channel left = new Channel();
    private final Channel right = new Channel();
    private final Channel bass = new Channel();
    private final Channel output = new Channel();
    private AudioManager audioManager;
    private SharedPreferences hearingPrefs;
    private long volumeReadAtMs = 0L;
    private int cachedVolumePct = -1;
    private float cachedVolumeRatio = 0f;
    /** Real route volume attenuation dB (API 28+ getStreamVolumeDb); NaN = unknown. */
    private float cachedVolumeDb = Float.NaN;
    private boolean cachedRouteBluetooth = false;
    private float density = 1f;
    private int skinMode = SKIN_DARK;
    private boolean playing = false;
    private double sessionEnergyJPerM2 = 0.0;
    private long energyLastMs = 0L;
    private boolean externallyDriven60fps = false;

    public SignalWarningLampsView(Context context) {
        super(context);
        init(context);
    }

    public SignalWarningLampsView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public SignalWarningLampsView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        bgPaint.setStyle(Paint.Style.FILL);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(1.0f * density);
        pillPaint.setStyle(Paint.Style.FILL);
        pillBorderPaint.setStyle(Paint.Style.STROKE);
        pillBorderPaint.setStrokeWidth(1.0f * density);
        lampPaint.setStyle(Paint.Style.FILL);
        glowPaint.setStyle(Paint.Style.FILL);
        trackBgPaint.setStyle(Paint.Style.FILL);
        trackFillPaint.setStyle(Paint.Style.FILL);
        labelPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        labelPaint.setTextSize(9.0f * density);
        labelPaint.setTextAlign(Paint.Align.LEFT);
        valuePaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        valuePaint.setTextSize(8.2f * density);
        valuePaint.setTextAlign(Paint.Align.LEFT);
        statusPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        statusPaint.setTextSize(9.0f * density);
        statusPaint.setTextAlign(Paint.Align.RIGHT);
        refreshTitles();
        audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        hearingPrefs = context.getSharedPreferences(
                "neon_pro_hearing_safety", Context.MODE_PRIVATE);
    }

    /** Titles in the current UI language; TP is the HOLD value (the NeuroBass
     *  card shows the instant value), so it is named as such in both languages. */
    private void refreshTitles() {
        left.title = getContext().getString(R.string.lamp_tp_hold);
        right.title = getContext().getString(R.string.lamp_rms);
        bass.title = getContext().getString(R.string.lamp_bass);
        output.title = getContext().getString(R.string.lamp_output);
    }

    /** Two rows of two-line pills need 96dp; never measure shorter (6.2.15:
     *  hosts still gave 44/56dp after OUTPUT row was added, so title and
     *  value baselines collided). Exact host heights are fixed at 96dp too. */
    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredH = Math.round(96f * density)
                + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(resolveSize(getSuggestedMinimumWidth(), widthMeasureSpec),
                resolveSize(desiredH, heightMeasureSpec));
    }

    public void setSkinMode(int skinMode) {
        if (this.skinMode != skinMode) {
            this.skinMode = skinMode;
            invalidate();
        }
    }

    public void setExternallyDriven60fps(boolean external) {
        this.externallyDriven60fps = external;
    }

    public void stepUnifiedRenderFrame() {
        if (!isShown() || getVisibility() != VISIBLE) return;
        if (playing) invalidate();
    }

    public void setPlaying(boolean playing) {
        if (this.playing != playing) {
            this.playing = playing;
            if (playing) {
                sessionEnergyJPerM2 = 0.0;
                energyLastMs = 0L;
            }
            if (!playing) {
                resetChannel(left);
                resetChannel(right);
                resetChannel(bass);
                resetChannel(output);
            }
            if (isShown()) invalidate();
        }
    }

    private static void resetChannel(Channel ch) {
        ch.zone = ZONE_IDLE;
        ch.fillNorm = 0f;
        ch.valueText = "--";
        ch.cachedTenths = Integer.MIN_VALUE;
        ch.cachedActive = false;
        ch.downgradeSinceMs = 0L;
        ch.statusOverride = null;
        ch.printedDb = Float.NaN;
    }

    /**
     * Primary API. Feed from the unified snapshot every render frame:
     * {@code updateTruePeakLevels(frame.truePeakHoldDbtp, frame.rmsDbfsShort,
     * frame.clipDetected, frame.signalActive)}.
     */
    public void updateTruePeakLevels(float truePeakHoldDbtp, float rmsDbfsShort,
                                     boolean clip, boolean signalActive) {
        boolean active = playing && signalActive;
        refreshTitles();
        updateChannel(left, truePeakHoldDbtp, clip, active, true);
        updateChannel(right, rmsDbfsShort, clip, active, false);
        updateOutputChannel(active);
        if (!externallyDriven60fps && isShown()) invalidate();
    }

    /** Output-intensity row; see class doc for every equation/reference. */
    private void updateOutputChannel(boolean active) {
        output.title = getContext().getString(R.string.lamp_output);
        if (!active || !Float.isFinite(right.printedDb)) {
            energyLastMs = 0L;
            resetChannel(output);
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (audioManager != null && (now - volumeReadAtMs >= 250L || cachedVolumePct < 0)) {
            volumeReadAtMs = now;
            int max = Math.max(1, audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
            int cur = Math.max(0, Math.min(max,
                    audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)));
            cachedVolumePct = Math.round(100f * cur / max);
            cachedVolumeRatio = cur / (float) max;
            // 6.2.21: volume index fraction is NOT an amplitude ratio.
            // Android volume curves are device/route dependent (log-like),
            // so 20*log10(cur/max) made the Bluetooth OUTPUT/SPL reading
            // drop illogically. Use the system's real attenuation in dB
            // for this stream index on the actual output route instead.
            cachedVolumeDb = Float.NaN;
            cachedRouteBluetooth = false;
            try {
                int deviceType = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER;
                for (AudioDeviceInfo dev : audioManager.getDevices(
                        AudioManager.GET_DEVICES_OUTPUTS)) {
                    int t = dev.getType();
                    if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                            || t == AudioDeviceInfo.TYPE_BLE_HEADSET
                            || t == AudioDeviceInfo.TYPE_BLE_SPEAKER) {
                        deviceType = t;
                        cachedRouteBluetooth = true;
                        break;
                    }
                    if (t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                            || t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                            || t == AudioDeviceInfo.TYPE_USB_HEADSET) {
                        deviceType = t;
                    }
                }
                if (Build.VERSION.SDK_INT >= 28 && cur > 0) {
                    float db = audioManager.getStreamVolumeDb(
                            AudioManager.STREAM_MUSIC, cur, deviceType);
                    if (Float.isFinite(db) && db <= 0.5f && db >= -80f) {
                        cachedVolumeDb = db;
                    }
                }
            } catch (Throwable ignored) {
                cachedVolumeDb = Float.NaN;
            }
        }
        float rmsDb = right.printedDb;
        if (cachedVolumePct <= 0 || cachedVolumeRatio <= 0f) {
            if (cachedRouteBluetooth) {
                // Bluetooth headset gain can be independent of the phone
                // stream index (absolute volume off): VOL 0% on the phone
                // does not mean silence. Show the real digital power and
                // mark headset volume unknown; invent no SPL.
                double btPowerPct = 100.0 * Math.pow(10.0, rmsDb / 10.0);
                output.zone = ZONE_SAFE;
                output.fillNorm = clamp01((rmsDb + 48f) / 48f);
                output.statusOverride = null;
                output.valueText = LanguageHelper.isolate(
                        formatPowerPct(btPowerPct) + " \u2022 BT VOL -- [EST]");
                output.cachedTenths = Integer.MIN_VALUE;
                energyLastMs = 0L;
                return;
            }
            // Muted system volume: digital signal exists, acoustic output is
            // zero by the volume control; show idle, invent no SPL.
            output.zone = ZONE_IDLE;
            output.fillNorm = 0f;
            output.statusOverride = null;
            output.valueText = LanguageHelper.isolate("VOL 0%");
            output.cachedTenths = Integer.MIN_VALUE;
            energyLastMs = 0L;
            return;
        }
        float calibDb = 0f;
        if (hearingPrefs != null) {
            try {
                calibDb = hearingPrefs.getFloat("spl_calibration_offset_db", 0f);
            } catch (ClassCastException ignored) {
                calibDb = 0f;
            }
            if (!Float.isFinite(calibDb)) calibDb = 0f;
            calibDb = Math.max(-30f, Math.min(30f, calibDb));
        }
        double powerPct = 100.0 * Math.pow(10.0, rmsDb / 10.0);
        // Real attenuation dB when the system provides it; the linear
        // index-ratio form is only a labelled [EST] fallback (API < 28).
        double volumeDb = Float.isFinite(cachedVolumeDb)
                ? cachedVolumeDb
                : 20.0 * Math.log10(cachedVolumeRatio);
        double spl = 105.0 + rmsDb + volumeDb + calibDb;
        spl = Math.max(0.0, Math.min(125.0, spl));
        int splTenths = (int) Math.round(spl * 10.0);
        double printedSpl = splTenths / 10.0;
        // Hearing dose-rate zones (6.2.22): NIOSH criterion 85 dBA for 8 h
        // with a 3 dB exchange rate, so sustained >=85 spends the daily dose
        // budget at/above criterion rate = danger lamp; 75..85 is medium
        // (dose accumulating, >8 h budget); <75 safe. The previous 80/90
        // split kept full-volume listening at ~85 dB SPL EST merely yellow
        // while TP/RMS digital-headroom lamps stayed green, understating
        // the actual hearing exposure. TP/RMS remain digital headroom only.
        output.zone = printedSpl >= 85.0 ? ZONE_DANGER
                : printedSpl >= 75.0 ? ZONE_MEDIUM : ZONE_SAFE;
        output.statusOverride = null;
        output.fillNorm = clamp01((float) ((printedSpl - 30.0) / 80.0)); // 30..110 dB
        double intensityW = Math.pow(10.0, (printedSpl - 120.0) / 10.0);
        if (energyLastMs != 0L) {
            double dtSec = Math.max(0.0, Math.min(0.250,
                    (now - energyLastMs) / 1000.0));
            sessionEnergyJPerM2 += intensityW * dtSec;
        }
        energyLastMs = now;
        int energyKey = (int) Math.min(Integer.MAX_VALUE / 4,
                Math.round(sessionEnergyJPerM2 * 1e7));
        int key = splTenths * 1000 + cachedVolumePct * 10
                + (calibDb != 0f ? 1 : 0) + Math.round(rmsDb * 10f) * 100000
                + energyKey;
        if (key != output.cachedTenths || !output.cachedActive) {
            output.cachedTenths = key;
            output.cachedActive = true;
            double pressurePa = 20e-6 * Math.pow(10.0, printedSpl / 20.0);
            output.valueText = LanguageHelper.isolate(
                    formatPowerPct(powerPct) + " \u2022 VOL" + cachedVolumePct + "%"
                            + " \u2022 " + String.format(Locale.US, "%.1f", printedSpl)
                            + "dB SPL \u2022 " + formatIntensity(intensityW)
                            + " \u2022 " + formatPressure(pressurePa)
                            + " \u2022 \u03A3" + formatEnergy(sessionEnergyJPerM2)
                            + (calibDb != 0f ? " [CAL]" : " [EST]"));
        }
    }

    private static String formatPowerPct(double pct) {
        if (pct >= 10.0) return String.format(Locale.US, "%.1f%%", pct);
        if (pct >= 0.1) return String.format(Locale.US, "%.2f%%", pct);
        if (pct >= 0.001) return String.format(Locale.US, "%.3f%%", pct);
        return "<0.001%";
    }

    private static String formatPressure(double pa) {
        if (pa >= 1.0) return String.format(Locale.US, "%.2fPa", pa);
        if (pa >= 1e-3) return String.format(Locale.US, "%.1fmPa", pa * 1e3);
        return String.format(Locale.US, "%.0f\u00B5Pa", pa * 1e6);
    }

    private static String formatEnergy(double jPerM2) {
        if (jPerM2 >= 1.0) return String.format(Locale.US, "%.2fJ/m\u00B2", jPerM2);
        if (jPerM2 >= 1e-3) {
            return String.format(Locale.US, "%.2fmJ/m\u00B2", jPerM2 * 1e3);
        }
        return String.format(Locale.US, "%.1f\u00B5J/m\u00B2", jPerM2 * 1e6);
    }

    private static String formatIntensity(double wPerM2) {
        if (wPerM2 >= 1e-3) {
            return String.format(Locale.US, "%.2fmW/m\u00B2", wPerM2 * 1e3);
        }
        if (wPerM2 >= 1e-6) {
            return String.format(Locale.US, "%.2f\u00B5W/m\u00B2", wPerM2 * 1e6);
        }
        return String.format(Locale.US, "%.1fnW/m\u00B2", wPerM2 * 1e9);
    }

    /**
     * Bass-type pill. {@code bassType}: 0 idle, 1 خفيف (green), 2 متوسط
     * (yellow), 3 ثقيل (red) from AudioSpectrumTapProcessor (hysteresis and
     * hold already applied there); {@code bassTypeIndex} 0..1 is shown as the
     * numeric readout and bar fill. Call alongside updateTruePeakLevels.
     */
    public void updateBassType(int bassType, float bassTypeIndex, boolean valid) {
        bass.title = getContext().getString(R.string.lamp_bass);
        if (!playing || !valid || bassType <= 0) {
            resetChannel(bass);
        } else {
            bass.fillNorm = clamp01(Float.isFinite(bassTypeIndex) ? bassTypeIndex : 0f);
            int hundredths = Math.round(bass.fillNorm * 100f);
            // Colour from the printed BTI itself (no tap hysteresis lag):
            // 0.69 printed must not read "medium" while threshold is 0.66.
            bass.zone = hundredths >= 66 ? ZONE_DANGER
                    : hundredths >= 34 ? ZONE_MEDIUM : ZONE_SAFE;
            bass.statusOverride = getContext().getString(bass.zone == ZONE_SAFE
                    ? R.string.bass_light
                    : bass.zone == ZONE_MEDIUM ? R.string.bass_medium : R.string.bass_heavy);
            if (hundredths != bass.cachedTenths || !bass.cachedActive) {
                bass.cachedTenths = hundredths;
                bass.cachedActive = true;
                bass.valueText = LanguageHelper.isolate(
                        String.format(Locale.US, "%.2f", hundredths / 100f));
            }
        }
        if (!externallyDriven60fps && isShown()) invalidate();
    }

    public int getBassTypeZone() {
        return bass.zone;
    }

    /**
     * Legacy API kept for compatibility. bassDb/masterDb are VU-referenced dB
     * (0 VU = -18 dBFS RMS); they are converted to RMS dBFS and classified with the
     * RMS thresholds. bassEnergy/energy/bassBoostPct/volumeScale no longer influence
     * the lamps (they were the source of the violent % swings). Prefer
     * {@link #updateTruePeakLevels}.
     */
    public void updateSignalLevels(
            float bassEnergy,
            float bassDb,
            int bassBoostPct,
            float energy,
            float masterDb,
            float volumeScale,
            boolean realClip) {
        boolean active = playing && (bassDb > -47f || masterDb > -47f);
        left.title = getContext().getString(R.string.lamp_bass_vol);
        right.title = getContext().getString(R.string.lamp_vol);
        float bassRmsDbfs = Float.isFinite(bassDb) ? bassDb + com.powermusic.audio.AudioSpectrumTapProcessor.VU_REFERENCE_DBFS : -90f;
        float masterRmsDbfs = Float.isFinite(masterDb) ? masterDb + com.powermusic.audio.AudioSpectrumTapProcessor.VU_REFERENCE_DBFS : -90f;
        updateChannel(left, bassRmsDbfs, false, active, false);
        updateChannel(right, masterRmsDbfs, realClip, active, false);
        if (!externallyDriven60fps && isShown()) invalidate();
    }

    private void updateChannel(Channel ch, float valueDb, boolean clip,
                               boolean active, boolean isTruePeak) {
        if (!active || !Float.isFinite(valueDb)) {
            resetChannel(ch);
            return;
        }
        // No second smoothing: rmsDbfsShort arrives already integrated by the
        // tap (power-domain tau 25 ms; legacy VU-derived RMS is tau 65 ms) and
        // TP arrives as a hold value. Show and classify the value as measured.
        float displayDb = valueDb;
        // Classify the exact rounded value that is printed (tenths), so a
        // boundary value can never print in one zone and light another.
        int tenths = Math.round(displayDb * 10f);
        float printedDb = tenths / 10f;
        ch.printedDb = printedDb;
        ch.zone = isTruePeak ? classifyTruePeak(printedDb, clip)
                : classifyRms(printedDb, clip);
        ch.downgradeSinceMs = 0L;
        ch.statusOverride = (isTruePeak && clip)
                ? getContext().getString(R.string.lamp_clip) : null;
        ch.fillNorm = isTruePeak
                ? clamp01((printedDb + 24f) / 27f)   // -24..+3 dBTP
                : clamp01((printedDb + 48f) / 48f);  // -48..0 dBFS
        if (tenths != ch.cachedTenths || !ch.cachedActive) {
            ch.cachedTenths = tenths;
            ch.cachedActive = true;
            ch.valueText = LanguageHelper.isolate(String.format(Locale.US, "%.1f%s",
                    printedDb, isTruePeak ? "dBTP" : "dBFS"));
        }
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private String zoneText(int zone) {
        switch (zone) {
            case ZONE_SAFE:
                return getContext().getString(R.string.zone_safe);
            case ZONE_MEDIUM:
                return getContext().getString(R.string.zone_medium);
            case ZONE_DANGER:
                return getContext().getString(R.string.zone_danger);
            default:
                return getContext().getString(R.string.zone_idle);
        }
    }

    /** Ellipsize {@code text} to {@code maxWidth} with the paint's current size. */
    private static String ellipsizeTo(Paint paint, String text, float maxWidth) {
        if (maxWidth <= 0f) return "";
        if (paint.measureText(text) <= maxWidth) return text;
        return TextUtils.ellipsize(text, new TextPaint(paint), maxWidth,
                TextUtils.TruncateAt.END).toString();
    }

    public int getLeftZone() {
        return left.zone;
    }

    public int getRightZone() {
        return right.zone;
    }

    private void drawLampChannel(Canvas canvas, RectF rect, Channel ch, boolean isLight) {
        drawLampChannel(canvas, rect, ch, isLight, false);
    }

    private void drawLampChannel(Canvas canvas, RectF rect, Channel ch, boolean isLight,
                                 boolean wideValue) {
        int pillBg = skinMode == SKIN_LIGHT_RETRO ? 0xE6EAD6B7
                : skinMode == SKIN_LIGHT_GLASS ? 0xCCFFFFFF
                : skinMode == SKIN_STEEL ? 0xEE0D0F12 : 0xDD090D18;
        int pillBorder = ch.zone == ZONE_DANGER ? 0xCCEF4444
                : ch.zone == ZONE_MEDIUM ? 0x99FACC15
                : ch.zone == ZONE_SAFE ? 0x8022C55E
                : (isLight ? 0x448B5E34 : 0x22FFFFFF);
        pillPaint.setColor(pillBg);
        pillBorderPaint.setColor(pillBorder);
        canvas.drawRoundRect(rect, 9f * density, 9f * density, pillPaint);
        canvas.drawRoundRect(rect, 9f * density, 9f * density, pillBorderPaint);

        float cy = rect.centerY() - 1.5f * density;
        float pad = 6f * density;
        int textColor = isLight ? 0xFF3B2313 : 0xFFE2E8F0;
        int subColor = isLight ? 0xFF6E492D : 0xFF94A3B8;

        // --- Two-line measured layout (6.2.8): title+status on line 1,
        // value+lamps on line 2. The old single line truncated
        // "TP Hold / Medium" to "TP H... Me..." on narrow pills; two lines
        // show value and status in full in both languages, never ellipsized
        // except as an extreme last resort after shrinking to 68%.
        String title = ch.title;
        String value = ch.valueText;
        String status = ch.statusOverride != null ? ch.statusOverride : zoneText(ch.zone);
        float gap = 4f * density;
        float avail = Math.max(0f, rect.width() - pad * 2f);
        // Height-aware scale: a full row is ~40dp; if a host ever constrains
        // the view, shrink text with the row instead of overlapping lines.
        float hScale = Math.max(0.62f, Math.min(1f, rect.height() / (40f * density)));
        float labelSize = 9.5f * density * hScale;
        float valueSize = 9.0f * density * hScale;
        labelPaint.setTextSize(labelSize);
        statusPaint.setTextSize(labelSize);
        valuePaint.setTextSize(valueSize);
        float titleW = labelPaint.measureText(title);
        float statusW = statusPaint.measureText(status);
        float valueW = valuePaint.measureText(value);
        float line1 = titleW + gap + statusW;
        if (line1 > avail && line1 > 0f) {
            float scale = Math.max(0.68f, avail / line1);
            labelPaint.setTextSize(labelSize * scale);
            statusPaint.setTextSize(labelSize * scale);
            titleW = labelPaint.measureText(title);
            statusW = statusPaint.measureText(status);
        }
        float valueAvail = wideValue ? avail - 40f * density : avail * 0.62f;
        if (valueW > valueAvail && valueW > 0f) {
            float scale = Math.max(0.60f, valueAvail / valueW);
            valuePaint.setTextSize(valueSize * scale);
            valueW = valuePaint.measureText(value);
        }
        int statusColor;
        int barFillColor;
        switch (ch.zone) {
            case ZONE_SAFE:
                statusColor = isLight ? 0xFF15803D : 0xFF4ADE80;
                barFillColor = 0xFF22C55E;
                break;
            case ZONE_MEDIUM:
                statusColor = isLight ? 0xFFA16207 : 0xFFFACC15;
                barFillColor = 0xFFFACC15;
                break;
            case ZONE_DANGER:
                statusColor = isLight ? 0xFFDC2626 : 0xFFF87171;
                barFillColor = 0xFFEF4444;
                break;
            default:
                statusColor = isLight ? 0xFF64748B : 0xFF94A3B8;
                barFillColor = 0x4464748B;
                break;
        }
        float line1Y = rect.top + rect.height() * 0.30f;
        float line2Y = rect.top + rect.height() * 0.68f;
        labelPaint.setColor(textColor);
        labelPaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(title, rect.left + pad,
                line1Y - (labelPaint.descent() + labelPaint.ascent()) * 0.5f, labelPaint);
        statusPaint.setColor(statusColor);
        statusPaint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(status, rect.right - pad,
                line1Y - (statusPaint.descent() + statusPaint.ascent()) * 0.5f, statusPaint);
        valuePaint.setColor(subColor);
        valuePaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(value, rect.left + pad,
                line2Y - (valuePaint.descent() + valuePaint.ascent()) * 0.5f, valuePaint);
        // Lamps right-aligned on line 2.
        float spacing = 13f * density;
        float r = 4.2f * density;
        float lampsRight = rect.right - pad;
        drawSingleLamp(canvas, lampsRight - spacing * 2f, line2Y, r, ch.zone == ZONE_SAFE,
                0xFF22C55E, 0x4822C55E, isLight ? 0x3316A34A : 0x2622C55E);
        drawSingleLamp(canvas, lampsRight - spacing, line2Y, r, ch.zone == ZONE_MEDIUM,
                0xFFFACC15, 0x48FACC15, isLight ? 0x33CA8A04 : 0x26FACC15);
        drawSingleLamp(canvas, lampsRight, line2Y, r, ch.zone == ZONE_DANGER,
                0xFFEF4444, 0x58EF4444, isLight ? 0x33DC2626 : 0x2AEF4444);

        float barTop = rect.bottom - 4.2f * density;
        float barBottom = rect.bottom - 2.0f * density;
        float barLeft = rect.left + pad;
        float barRight = rect.right - pad;
        meterTrackRect.set(barLeft, barTop, barRight, barBottom);
        trackBgPaint.setColor(isLight ? 0x22000000 : 0x26FFFFFF);
        canvas.drawRoundRect(meterTrackRect, 1.2f * density, 1.2f * density, trackBgPaint);
        if (ch.fillNorm > 0f) {
            meterFillRect.set(barLeft, barTop,
                    barLeft + (barRight - barLeft) * ch.fillNorm, barBottom);
            trackFillPaint.setColor(barFillColor);
            canvas.drawRoundRect(meterFillRect, 1.2f * density, 1.2f * density, trackFillPaint);
        }
    }

    private void drawSingleLamp(Canvas canvas, float cx, float cy, float r, boolean lit,
                                int onColor, int glowColor, int offColor) {
        if (lit) {
            glowPaint.setColor(glowColor);
            canvas.drawCircle(cx, cy, r * 1.65f, glowPaint);
        }
        lampPaint.setColor(lit ? onColor : offColor);
        canvas.drawCircle(cx, cy, lit ? r * 1.1f : r * 0.9f, lampPaint);
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        boolean isLight = skinMode == SKIN_LIGHT_RETRO || skinMode == SKIN_LIGHT_GLASS;
        int outerBg = skinMode == SKIN_LIGHT_RETRO ? 0xD8F5E8D3
                : skinMode == SKIN_LIGHT_GLASS ? 0xB8FFFFFF
                : skinMode == SKIN_STEEL ? 0xEE181A1F : 0xBB0B101C;
        int outerBorder = skinMode == SKIN_LIGHT_RETRO ? 0xFFC6A06B
                : skinMode == SKIN_LIGHT_GLASS ? 0xCCFFFFFF
                : skinMode == SKIN_STEEL ? 0xFF5A5F68 : 0x2E38BDF8;
        cardRect.set(1f * density, 1f * density, w - 1f * density, h - 1f * density);
        bgPaint.setColor(outerBg);
        borderPaint.setColor(outerBorder);
        canvas.drawRoundRect(cardRect, 12f * density, 12f * density, bgPaint);
        canvas.drawRoundRect(cardRect, 12f * density, 12f * density, borderPaint);

        float pad = 5f * density;
        float midGap = 5f * density;
        float avail = w - pad * 2f - midGap * 2f;
        float tpW = avail * 0.31f;
        float rmsW = avail * 0.31f;
        float bassW = avail - tpW - rmsW;
        // Row 1: TP / RMS / BASS. Row 2 (6.2.14): OUTPUT intensity.
        float rowGap = 5f * density;
        float rowH = (h - pad * 2f - rowGap) / 2f;
        float row1Top = pad;
        float row2Top = pad + rowH + rowGap;
        leftPill.set(pad, row1Top, pad + tpW, row1Top + rowH);
        rightPill.set(pad + tpW + midGap, row1Top,
                pad + tpW + midGap + rmsW, row1Top + rowH);
        bassPill.set(w - pad - bassW, row1Top, w - pad, row1Top + rowH);
        outputPill.set(pad, row2Top, w - pad, h - pad);
        drawLampChannel(canvas, leftPill, left, isLight);
        drawLampChannel(canvas, rightPill, right, isLight);
        drawLampChannel(canvas, bassPill, bass, isLight);
        drawLampChannel(canvas, outputPill, output, isLight, true);
    }
}
