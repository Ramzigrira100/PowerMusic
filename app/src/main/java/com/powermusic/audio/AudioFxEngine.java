package com.powermusic.audio;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.media.audiofx.Virtualizer;
import android.media.audiofx.Visualizer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Choreographer;
import androidx.annotation.Nullable;
import com.powermusic.BuildConfig;
import com.powermusic.model.EqPreset;
import com.powermusic.proanalysis.dsp.AudioAnalyzer;
import com.powermusic.util.DeviceResourceOptimizer;
import com.powermusic.util.PermissionHelper;

import java.lang.ref.WeakReference;
import java.util.Arrays;

public class AudioFxEngine {
    private static final String TAG = "AudioFxEngine";
    public static final int UI_BAND_COUNT = 10;
    public static final int[] UI_BAND_FREQUENCIES_HZ = {
            31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000
    };
    /** EQ band gain range (not the manual Gain knob). */
    public static final float MIN_GAIN_DB = -15.0f;
    public static final float MAX_GAIN_DB = 15.0f;
    /**
     * Manual Gain L/R range. Saved values <= +6dB keep their exact historical
     * meaning; +6..+18dB is new range whose peak component soft-saturates at
     * +9dB in the DSP (excess becomes density/servo, never peak/clip).
     * UI knob mapping: percent = (db + 12) / 30 * 100; db = -12 + percent * 0.30.
     */
    public static final float MANUAL_GAIN_MIN_DB = NeonDspAudioProcessor.MANUAL_GAIN_MIN_DB;
    public static final float MANUAL_GAIN_MAX_DB = NeonDspAudioProcessor.MANUAL_GAIN_MAX_DB;
    public static final int MAX_BASS_PERCENT = 200;
    /** Loudness is one unified 0..100 % control everywhere (engine, DSP,
     *  every knob/slider, display and double-tap reset). 100 = +4.5 dB preamp
     *  in the DSP; there is no 0..200 loudness range. */
    public static final int LOUDNESS_MIN_PERCENT = 0;
    public static final int LOUDNESS_MAX_PERCENT = 100;
    public static final int LOUDNESS_DEFAULT_PERCENT = 10;
    /** Treble Clarity / Focus / AIR high-shelf: 0..+12 dB only (boost-only
     *  shelf in the DSP). Knobs map norm 0..1 -> 0..+12 dB; a -6..+6 dB
     *  mapping would leave the bottom half dead (clamped to 0) and display
     *  negative dB that never happens. */
    public static final float TREBLE_CLARITY_MIN_DB = 0f;
    public static final float TREBLE_CLARITY_MAX_DB = 12f;
    public static final float TREBLE_CLARITY_DEFAULT_DB = 2.5f;

    public static final String DEVICE_SPEAKER = "speaker";
    public static final String DEVICE_WIRED = "wired";
    public static final String DEVICE_BLUETOOTH = "bluetooth";

    // ---- Tuning constants ----
    /** Delay before SharedPreferences are written after a setting changes (avoids ~80 writes per slider drag). */
    private static final long SAVE_DEBOUNCE_MS = 400L;
    /** How long LIM / CLIP indicators stay lit after the last event (strict 200 ms hold). */
    private static final long INDICATOR_HOLD_MS = 200L;

    private static final String PREFS_NAME = "neon_wave_audio_fx";
    private static final String KEY_EQ_ENABLED = "eq_enabled";
    private static final String KEY_PRESET = "eq_preset";
    private static final String KEY_BAND_PREFIX = "eq_band_";
    private static final String KEY_CUSTOM_BAND_PREFIX = "eq_custom_band_";
    private static final String KEY_BASS_V2_PERCENT = "bass_v2_percent";
    private static final String KEY_VIRTUALIZER_PERCENT = "virtualizer_percent";
    private static final String KEY_LOUDNESS_PERCENT = "loudness_percent";
    private static final String KEY_BALANCE_PERCENT = "balance_percent";
    private static final String KEY_SPATIAL_8D = "spatial_8d";
    private static final String KEY_CROSSFADE_SEC = "crossfade_seconds";
    private static final String KEY_AUTO_DEVICE_EQ = "auto_device_eq";
    private static final String KEY_HAPTIC_BASS = "haptic_bass";
    private static final String KEY_EDGE_GLOW = "edge_glow";
    private static final String KEY_LAST_DEVICE = "last_output_device";
    private static final String KEY_SKIP_SILENCE = "skip_silence";
    private static final String KEY_SMOOTH_FADE = "smooth_fade";
    private static final String KEY_DYNAMIC_THEME = "dynamic_theme";

    // Audio Processing • Purification Suite & Gain L/R keys
    private static final String KEY_GAIN_L_DB = "suite_gain_l_db";
    private static final String KEY_GAIN_R_DB = "suite_gain_r_db";
    private static final String KEY_COMP_RATIO = "suite_comp_ratio";
    private static final String KEY_COMP_THRESH_DB = "suite_comp_thresh_db";
    private static final String KEY_NOISE_GATE = "suite_noise_gate";
    private static final String KEY_NOISE_REDUCTION = "suite_noise_reduction";
    private static final String KEY_PURIFY_BASS_DB = "suite_purify_bass_db";
    private static final String KEY_TREBLE_CLARITY_DB = "suite_treble_clarity_db";
    private static final String KEY_STEREO_WIDTH_PCT = "suite_stereo_width_pct";
    private static final String KEY_LIMITER_DB = "suite_limiter_db";
    private static final String KEY_AUTO_GAIN = "suite_auto_gain";
    private static final String KEY_HPF_HZ = "suite_hpf_hz";
    private static final String KEY_LPF_HZ = "suite_lpf_hz";
    private static final String KEY_ULTRA_HD_4K = "suite_ultra_hd_4k";
    private static final String KEY_ANTI_CRACKLE = "suite_anti_crackle";
    private static final String KEY_QUICK_MODE = "suite_quick_mode";
    private static final String KEY_AUDIO_PURITY_V2_MIGRATED = "audio_purity_v2_migrated";

    public static final int QUICK_NONE = 0;
    public static final int QUICK_BASS_PRO = 1;
    public static final int QUICK_CLEAN_4K = 2;
    public static final int QUICK_CLUB = 3;

    // Pro Studio Rack keys (Bypass, A/B Snapshot, Tube/Tape, Crossfeed, Reverb, DJ Filter, Vinyl Brake, Pads)
    private static final String KEY_MASTER_BYPASS = "studio_master_bypass";
    private static final String KEY_ACTIVE_SNAPSHOT = "studio_active_snapshot";
    private static final String KEY_TUBE_ENABLED = "studio_tube_enabled";
    private static final String KEY_TUBE_DRIVE_PCT = "studio_tube_drive_pct";
    private static final String KEY_TAPE_WARMTH_PCT = "studio_tape_warmth_pct";
    private static final String KEY_HEADPHONE_CROSSFEED = "studio_headphone_crossfeed";
    private static final String KEY_REVERB_ENABLED = "studio_reverb_enabled";
    private static final String KEY_REVERB_ROOM_PCT = "studio_reverb_room_pct";
    private static final String KEY_REVERB_DAMP_PCT = "studio_reverb_damp_pct";
    private static final String KEY_REVERB_MIX_PCT = "studio_reverb_mix_pct";
    private static final String KEY_DJ_FILTER_PCT = "studio_dj_filter_pct";
    private static final String KEY_VINYL_BRAKE = "studio_vinyl_brake";
    private static final String KEY_ACTIVE_PAD_MODE = "studio_active_pad_mode";
    private static final String KEY_MULTIBAND_ENABLED = "studio_multiband_enabled";
    private static final String KEY_MULTIBAND_DRIVE_PCT = "studio_multiband_drive_pct";
    private static final String KEY_DE_ESSER_PCT = "studio_de_esser_pct";
    private static final String KEY_VOCAL_REMOVER_PCT = "studio_vocal_remover_pct";
    private static final String KEY_HARMAN_TARGET = "studio_harman_target";
    private static final String KEY_HAS_REF_PROFILE = "studio_has_ref_profile";
    private static final String KEY_REF_MATCH_ENABLED = "studio_ref_match_enabled";
    private static final String KEY_REF_PROFILE_PREFIX = "studio_ref_band_";

    // Smart Psychoacoustics, Beat Crossfade, Ambient Clarity & 4-Stem Focus
    private static final String KEY_NIGHT_WHISPER = "smart_night_whisper";
    private static final String KEY_BEAT_SYNC_CROSSFADE = "smart_beat_sync_crossfade";
    private static final String KEY_AMBIENT_CLARITY_PCT = "smart_ambient_clarity_pct";
    private static final String KEY_STEM_VOICE_PCT = "smart_stem_voice_pct";
    private static final String KEY_STEM_INST_PCT = "smart_stem_inst_pct";
    private static final String KEY_STEM_BASS_PCT = "smart_stem_bass_pct";
    private static final String KEY_AUTO_BALANCE = "dsp_auto_balance";

    // 5 Pro Sound-Engineering Mastering Features
    public static final String TP_GUARD_AUTO = "AUTO";
    public static final String TP_GUARD_BT_CODEC = "BT_CODEC";
    public static final String TP_GUARD_WIRED_HIFI = "WIRED_HIFI";
    public static final String TP_GUARD_OFF = "OFF";
    private static final String KEY_SUB_HARMONIC_PCT = "pro_sub_harmonic_pct";
    private static final String KEY_EQUAL_LOUDNESS = "pro_equal_loudness";
    private static final String KEY_BASS_MONO_MAKER = "pro_bass_mono_maker";
    private static final String KEY_TRANSIENT_ATTACK_PCT = "pro_transient_attack_pct";
    private static final String KEY_TRUE_PEAK_GUARD_MODE = "pro_true_peak_guard_mode";
    private static final String KEY_SPECTRAL_NOTCH_GUARD = "pro_spectral_notch_guard";
    private static final String KEY_EAR_FATIGUE_GUARD = "pro_ear_fatigue_guard";
    // 6.2.3: LUFS normalization (default OFF, opt-in) + anti-masking (default ON)
    private static final String KEY_LUFS_NORM_ENABLED = "pro_lufs_norm_enabled";
    private static final String KEY_LUFS_NORM_TARGET_DB = "pro_lufs_norm_target_db";
    private static final String KEY_ANTI_MASKING_ENABLED = "pro_anti_masking_enabled";

    public interface VisualizerListener {
        void onSpectrumData(float[] normalizedBars, float energy);
    }

    public interface SpectrumFrameListener {
        void onSpectrumFrame(
                float[] normalizedBars,
                float energy,
                float leftLevel,
                float rightLevel,
                float bassEnergy,
                float trebleEnergy,
                int sampleRateHz);
    }

    public interface DeviceProfileChangeListener {
        void onDeviceProfileChanged(String deviceKey);
    }

    public interface UnifiedRenderListener {
        void onUnifiedRenderTick(long nowUptimeMs, @Nullable AudioSpectrumTapProcessor.SpectrumFrame frame);
    }

    private static AudioFxEngine instance;

    private final float[] uiBandGainsDb = new float[UI_BAND_COUNT];
    private final float[] savedCustomBandGainsDb = new float[UI_BAND_COUNT];
    private EqPreset currentPreset = EqPreset.ELECTRONIC;
    private boolean eqEnabled = true;
    private int bassBoostPercent = 140;
    private int virtualizerPercent = 45;
    private int loudnessPercent = LOUDNESS_DEFAULT_PERCENT;
    private int balancePercent = 0;
    private boolean spatial8dEnabled = false;
    private int crossfadeSeconds = 0;
    private boolean autoDeviceEqEnabled = true;
    private boolean hapticBassEnabled = false;
    private boolean edgeGlowEnabled = true;
    private String activeOutputDeviceKey = DEVICE_SPEAKER;
    private boolean skipSilenceEnabled = false;
    private boolean smoothFadeEnabled = true;
    private boolean dynamicThemeEnabled = true;

    // Audio Processing • Purification Suite parameters (matching hardware rack defaults)
    private float gainLDb = 0.0f;
    private float gainRDb = 0.0f;
    private float compressorRatio = 3.0f;
    private float compressorThresholdDb = -12.0f;
    private boolean noiseGateEnabled = true;
    private boolean noiseReductionEnabled = true;
    private float purificationBassBoostDb = 3.0f;
    private float trebleClarityDb = TREBLE_CLARITY_DEFAULT_DB;
    private int stereoWidthPercent = 120;
    private float limiterCeilingDb = -1.0f;
    private boolean autoGainEnabled = true;
    private int hpfHz = 32;
    private int lpfHz = 20500;
    private boolean ultraHd4kEnabled = true;
    private boolean antiCrackleEnabled = true;
    private int activeQuickMode = QUICK_CLEAN_4K;

    // Quick-mode baseline (values captured before the first quick mode is applied, restored on switch / toggle-off)
    private boolean quickBaseSaved = false;
    private final float[] qBaseBandGainsDb = new float[UI_BAND_COUNT];
    private final float[] qBaseCustomBandGainsDb = new float[UI_BAND_COUNT];
    private EqPreset qBasePreset = EqPreset.ELECTRONIC;
    private int qBaseBass;
    private int qBaseVirt;
    private int qBaseWidth;
    private int qBaseHpf;
    private int qBaseLpf;
    private float qBasePurify;
    private float qBaseClarity;
    private float qBaseLimiter;
    private float qBaseRatio;
    private boolean qBaseEqEnabled;
    private boolean qBaseMasterBypass;
    private boolean qBaseAntiCrackle;
    private boolean qBaseUltraHd;
    private boolean qBaseNoiseGate;
    private boolean qBaseNoiseReduction;
    private boolean qBaseAutoGain;

    // Pro Studio Rack parameters
    private boolean masterBypass = false;
    private int activeSnapshotSlot = 0; // 0 = A, 1 = B
    private boolean tubeEnabled = false;
    private int tubeDrivePercent = 35;
    private int tapeWarmthPercent = 25;
    private boolean headphoneCrossfeedEnabled = false;
    private boolean reverbEnabled = false;
    private int reverbRoomPercent = 42;
    private int reverbDampPercent = 35;
    private int reverbMixPercent = 24;
    private int djFilterPercent = 0;
    private boolean vinylBrakeEnabled = true;
    private int activePadMode = NeonDspAudioProcessor.PAD_NONE;

    // Advanced Mastering & Reference Match EQ
    private boolean multibandEnabled = false;
    private int multibandDrivePercent = 45;
    private int deEsserPercent = 0;
    private int vocalRemoverPercent = 0;
    private boolean harmanTargetEnabled = false;
    private int stutterDiv = 0; // transient DJ performance stutter: 0=OFF, 1=1/4, 2=1/8, 3=1/16
    private boolean nightWhisperEnabled = false;
    private boolean beatSyncedCrossfadeEnabled = true;
    private int ambientClarityPercent = 0;
    private int stemVoiceFocusPercent = 100;
    private int stemInstrumentalPercent = 100;
    private int stemSubBassPercent = 100;
    private boolean autoBalanceEnabled = true;
    private int subHarmonicPercent = 28;
    private boolean equalLoudnessEnabled = true;
    private boolean bassMonoMakerEnabled = true;
    private int transientAttackPercent = 20;
    private String truePeakGuardMode = TP_GUARD_AUTO;
    private boolean spectralNotchGuardEnabled = true;
    private boolean earFatigueGuardEnabled = true;
    // LUFS normalization default OFF: it turns hot tracks down to the target,
    // against the max-clean-energy default; opt-in consistency mode.
    private boolean lufsNormEnabled = false;
    private float lufsNormTargetDb = -14.0f; // -20..-10 LUFS
    private boolean antiMaskingEnabled = true;
    private boolean hasRefProfile = false;
    private boolean refMatchEnabled = false;
    private final float[] refProfileBandsDb = new float[UI_BAND_COUNT];
    private final float[] preMatchBandGainsDb = new float[UI_BAND_COUNT];
    private EqPreset preMatchPreset = EqPreset.ELECTRONIC;
    private boolean hasPreMatchBackup = false;

    // Live meter telemetry updated from PCM Tap & DSP Limiter
    private volatile float latestLeftAvgDb = -48.0f;
    private volatile float latestRightAvgDb = -48.0f;
    private volatile boolean latestClipActive = false;
    private volatile boolean latestRealClip = false;
    private volatile boolean latestLimiterActive = false;
    private volatile float latestLimiterGrDb = 0.0f;
    private volatile long realClipHoldUntilMs = 0L;
    private volatile long limiterHoldUntilMs = 0L;
    /** 0 = unknown until a PCM format is actually configured. */
    private volatile int latestBitDepth = 0;
    /** NaN = undefined (silence / mono fallback); consumers show "--". */
    private volatile float latestPhaseCorrelation = Float.NaN;
    private volatile float latestMasterVuDb = -48.0f;
    // Visualizer-fallback Bass % smoothing state (power domain, tau 600 ms,
    // same definition as the tap's bassPowerPercent).
    private double fallbackBassPercentPower = 0.0;
    private long fallbackBassPercentLastMs = 0L;
    private boolean fallbackBassPercentPrimed = false;
    /** DBFS_FLOOR = no LUFS measured yet (display "--"), never a guessed -48. */
    private volatile float latestLufsShortTerm = AudioSpectrumTapProcessor.DBFS_FLOOR;
    /** True while latest VU/Bass come from the Visualizer FFT-norm EST fallback. */
    private volatile boolean latestMetricsEstimated = false;
    private volatile float latestCrestFactorDb = 0.0f;
    private volatile float latestDominantFreqHz = 0.0f;
    private volatile String latestDominantNote = "--";
    private volatile float latestLiveBpm = 0.0f;
    private volatile String latestKeyLabel = "--";
    private volatile String latestCamelot = "--";
    private volatile int latestBassPowerPercent = 0;
    private volatile float latestBassPowerDb = -48.0f;
    private volatile float latestSplDbfs50ms = AudioSpectrumTapProcessor.DBFS_FLOOR;
    private volatile float latestNyquistRatio = 0.0f;
    /** 0 = cutoff unknown (silence / not enough HF probe samples yet). */
    private volatile int latestEstimatedCutoffHz = 0;
    private volatile String latestLosslessVerdict = AudioSpectrumTapProcessor.VERDICT_ANALYZING;
    private final float[] latestBand10Db = new float[UI_BAND_COUNT];
    private final float[] latestXyLeft = new float[AudioSpectrumTapProcessor.XY_SAMPLE_COUNT];
    private final float[] latestXyRight = new float[AudioSpectrumTapProcessor.XY_SAMPLE_COUNT];
    private final Object xyLock = new Object();

    private int currentSessionId = 0;

    private Equalizer equalizer;
    private BassBoost bassBoost;
    private Virtualizer virtualizer;
    private LoudnessEnhancer loudnessEnhancer;
    private Visualizer visualizer;
    private volatile VisualizerListener visualizerListener;
    private volatile SpectrumFrameListener spectrumFrameListener;
    private volatile UnifiedRenderListener unifiedRenderListener;
    private volatile DeviceProfileChangeListener deviceProfileChangeListener;
    // Owner identity per slot: only the owner that registered a listener may clear it,
    // so NeonAudioService.onDestroy() cannot cancel MainActivity's live listeners.
    private WeakReference<Object> visualizerListenerOwner;
    private WeakReference<Object> spectrumListenerOwner;
    private WeakReference<Object> unifiedListenerOwner;
    private WeakReference<Object> deviceMonitorOwner;
    private AudioManager monitoredAudioManager;
    /** Independent AudioManager reference used only for volume polling (survives unregisterAudioDeviceMonitor). */
    private AudioManager volumeAudioManager;
    private AudioDeviceCallback audioDeviceCallback;
    private SharedPreferences prefs;
    private Context appContext;
    private volatile String liveHardwareOutputKey = DEVICE_SPEAKER;
    private volatile float latestOutputVolumeScale = 1.0f;
    private volatile long lastHardwarePollMs = 0L;
    private final float[][] reusableVisualizerBars = new float[2][42];
    private int reusableBarBufferIdx = 0;
    private int activeCaptureDivisor = -1;
    private boolean lastHwFxApplied = false;
    private int lastHwFxSessionId = -1;

    private final NeonDspAudioProcessor dspAudioProcessor = new NeonDspAudioProcessor();
    private final AudioSpectrumTapProcessor audioTapProcessor = new AudioSpectrumTapProcessor();
    private volatile AudioAnalyzer proAudioAnalyzer;
    private final AudioSpectrumTapProcessor.SpectrumFrame reusablePolledFrame =
            new AudioSpectrumTapProcessor.SpectrumFrame();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile boolean playbackPlaying = false;
    private volatile boolean unifiedRenderLoopRunning = false;
    private long playbackStartedAtMs = 0L;
    private volatile long pauseDecayUntilMs = 0L;
    private long lastTapFrameDispatchedMs = 0L;
    private long lastBtCodecPollMs = 0L;
    private long lastUnifiedTickMs = 0L;
    private long pumpIntervalMs = 16L; // Unified 60 fps render cadence

    private final Runnable saveRunnable = new Runnable() {
        @Override
        public void run() {
            saveStateNow();
        }
    };

    /** Debounced write of the per-device profile (slider drags no longer cause dozens of writes). */
    private final Runnable saveProfileRunnable = new Runnable() {
        @Override
        public void run() {
            synchronized (AudioFxEngine.this) {
                saveDeviceProfileNow(activeOutputDeviceKey);
            }
        }
    };

    /**
     * ONE Unified 60 fps Choreographer Render Loop driving spectrum, VU, thermal, excursion,
     * CLIP hold (200ms), and visible UI views on the same vsync tick.
     */
    private final Choreographer.FrameCallback unifiedFrameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!unifiedRenderLoopRunning) {
                return;
            }
            long now = SystemClock.uptimeMillis();
            if (!playbackPlaying && pauseDecayUntilMs > 0L && now >= pauseDecayUntilMs) {
                pauseDecayUntilMs = 0L;
                unifiedRenderLoopRunning = false;
                return;
            }
            long gateMs = Math.max(15L, pumpIntervalMs - 1L);
            if (lastUnifiedTickMs == 0L || (now - lastUnifiedTickMs) >= gateMs) {
                lastUnifiedTickMs = now;
                try {
                    dispatchUnified60fpsFrame(now);
                } catch (Throwable e) {
                    if (BuildConfig.DEBUG) Log.w(TAG, "unified frame dispatch failed", e);
                }
            }
            if (unifiedRenderLoopRunning) {
                Choreographer.getInstance().postFrameCallback(this);
            }
        }
    };

    private void dispatchUnified60fpsFrame(long now) {
        // Keep the cached system-volume scale live: it was only read at
        // init/route-change, so telemetry snapped BIG KNOB back to the
        // stale init value (e.g. 100 -> 67) after every drag.
        refreshVolumeScaleIfDue(now);
        SpectrumFrameListener rich = spectrumFrameListener;
        VisualizerListener legacy = visualizerListener;
        UnifiedRenderListener renderCb = unifiedRenderListener;
        boolean proNeed = isProAnalysisNeeded();

        AudioSpectrumTapProcessor.SpectrumFrame frame = null;
        if (playbackPlaying && (rich != null || legacy != null || proNeed || renderCb != null)) {
            maybeRefreshBluetoothCodecProfile(now);
            frame = audioTapProcessor.pollTimeAlignedFrame(now, reusablePolledFrame);
            if (frame != null) {
                lastTapFrameDispatchedMs = now;
                if (visualizer != null) {
                    releaseVisualizer();
                }
                latestLeftAvgDb = frame.leftAvgDb;
                latestRightAvgDb = frame.rightAvgDb;
                latestMasterVuDb = frame.masterVuDb;
                latestSplDbfs50ms = frame.splDbfs50ms;
                fallbackBassPercentPrimed = false;
                fallbackBassPercentLastMs = 0L;
                boolean realClip = frame.clipDetected;
                boolean limiterOn = dspAudioProcessor.consumeLimiterEngaged();
                // GR is zero in master-bypass passthrough (no limiter there).
                float curLimGrDb = dspAudioProcessor.getLiveLimiterGainReductionDb();
                if (realClip) realClipHoldUntilMs = now + INDICATOR_HOLD_MS;
                if (limiterOn) limiterHoldUntilMs = now + INDICATOR_HOLD_MS;
                latestRealClip = realClip;
                boolean limTelemetryChanged = (limiterOn != latestLimiterActive)
                        || Math.abs(curLimGrDb - latestLimiterGrDb) >= 0.15f;
                latestLimiterActive = limiterOn;
                latestLimiterGrDb = curLimGrDb;
                if (limTelemetryChanged) {
                    pushProAnalyzerDspTelemetry();
                }
                pushNormalizationTelemetry();
                latestClipActive = realClip || limiterOn;
                latestBitDepth = frame.bitDepth;
                latestPhaseCorrelation = frame.phaseCorrelation;
                latestLufsShortTerm = frame.lufsShortTerm;
                latestCrestFactorDb = frame.crestFactorDb;
                latestDominantFreqHz = frame.dominantFreqHz;
                latestDominantNote = frame.dominantNoteName;
                if (Math.abs(frame.liveBpm - latestLiveBpm) >= 0.4f) {
                    latestLiveBpm = frame.liveBpm;
                    if (stutterDiv > 0) {
                        dspAudioProcessor.updateStutterBpm(latestLiveBpm);
                    }
                } else {
                    latestLiveBpm = frame.liveBpm;
                }
                latestKeyLabel = frame.detectedKeyLabel;
                latestCamelot = frame.detectedCamelot;
                // Digital post-DSP measurement: system volume/mute does NOT scale
                // it (volume is applied after this point in the chain). Report the
                // tap value exactly as measured; no max() inflation between the
                // percent and dB derivations of the same quantity.
                latestMetricsEstimated = false;
                latestBassPowerDb = Math.max(-48f, Math.min(12f, frame.bassPowerDb));
                latestBassPowerPercent = Math.max(0, Math.min(100, frame.bassPowerPercent));
                float liveBassEnergy = frame.bassEnergy;
                latestNyquistRatio = frame.nyquistExtensionRatio;
                latestEstimatedCutoffHz = frame.estimatedCutoffHz;
                latestLosslessVerdict = frame.losslessVerdict;
                synchronized (xyLock) {
                    System.arraycopy(frame.xyLeft, 0, latestXyLeft, 0, latestXyLeft.length);
                    System.arraycopy(frame.xyRight, 0, latestXyRight, 0, latestXyRight.length);
                    System.arraycopy(frame.band10Db, 0, latestBand10Db, 0, UI_BAND_COUNT);
                }
                if (rich != null) {
                    rich.onSpectrumFrame(
                            frame.bars,
                            frame.energy,
                            frame.leftLevel,
                            frame.rightLevel,
                            liveBassEnergy,
                            frame.trebleEnergy,
                            frame.sampleRateHz);
                } else if (legacy != null) {
                    legacy.onSpectrumData(frame.bars, frame.energy);
                }
            } else if (playbackStartedAtMs > 0L
                    && (now - playbackStartedAtMs) > 1500L
                    && audioTapProcessor.getTotalBufferCount() == 0L
                    && visualizer == null
                    && appContext != null) {
                ensureVisualizerAttached(appContext);
            }
        }
        if (renderCb != null) {
            renderCb.onUnifiedRenderTick(now, frame);
        }
    }

    private void startUnifiedRenderLoop() {
        if (unifiedRenderLoopRunning) return;
        unifiedRenderLoopRunning = true;
        lastUnifiedTickMs = 0L;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Choreographer.getInstance().removeFrameCallback(unifiedFrameCallback);
            Choreographer.getInstance().postFrameCallback(unifiedFrameCallback);
        } else {
            mainHandler.post(() -> {
                if (unifiedRenderLoopRunning) {
                    Choreographer.getInstance().removeFrameCallback(unifiedFrameCallback);
                    Choreographer.getInstance().postFrameCallback(unifiedFrameCallback);
                }
            });
        }
    }

    private void stopUnifiedRenderLoop() {
        unifiedRenderLoopRunning = false;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Choreographer.getInstance().removeFrameCallback(unifiedFrameCallback);
        } else {
            mainHandler.post(() -> Choreographer.getInstance().removeFrameCallback(unifiedFrameCallback));
        }
    }

    private AudioFxEngine() {
        System.arraycopy(EqPreset.ELECTRONIC.getGainsDbCopy(), 0, uiBandGainsDb, 0, UI_BAND_COUNT);
        System.arraycopy(EqPreset.ELECTRONIC.getGainsDbCopy(), 0, savedCustomBandGainsDb, 0, UI_BAND_COUNT);
        syncDspProcessorParams();
    }

    public NeonDspAudioProcessor getDspAudioProcessor() {
        return dspAudioProcessor;
    }

    public AudioSpectrumTapProcessor getAudioTapProcessor() {
        return audioTapProcessor;
    }

    public synchronized AudioAnalyzer getProAudioAnalyzer(@Nullable Context context) {
        if (proAudioAnalyzer == null) {
            Context base = context != null ? context.getApplicationContext() : appContext;
            if (base == null) {
                throw new IllegalStateException("AudioFxEngine.init(context) must be called before getProAudioAnalyzer");
            }
            proAudioAnalyzer = new AudioAnalyzer(base);
            audioTapProcessor.setUnifiedTapListener(proAudioAnalyzer);
        } else {
            proAudioAnalyzer.ensureStarted();
        }
        return proAudioAnalyzer;
    }

    public void setUnifiedRenderListener(@Nullable UnifiedRenderListener listener) {
        setUnifiedRenderListener(null, listener);
    }

    public synchronized void setUnifiedRenderListener(
            @Nullable Object owner, @Nullable UnifiedRenderListener listener) {
        if (listener == null && !isSlotOwner(unifiedListenerOwner, owner)) {
            return;
        }
        this.unifiedRenderListener = listener;
        this.unifiedListenerOwner = listener != null && owner != null
                ? new WeakReference<>(owner) : null;
        refreshTapCaptureState();
    }

    private static boolean isSlotOwner(WeakReference<Object> slotOwner, @Nullable Object caller) {
        if (slotOwner == null || slotOwner.get() == null) return true;
        return caller != null && slotOwner.get() == caller;
    }

    public void refreshTapCaptureState() {
        boolean needTap = isSpectrumTapNeeded();
        audioTapProcessor.setCaptureEnabled(playbackPlaying && needTap);
        boolean inDecayTail = !playbackPlaying && pauseDecayUntilMs > 0L
                && SystemClock.uptimeMillis() < pauseDecayUntilMs;
        if ((playbackPlaying || inDecayTail) && (needTap || unifiedRenderListener != null)) {
            startUnifiedRenderLoop();
        } else if (!playbackPlaying && !inDecayTail) {
            stopUnifiedRenderLoop();
        }
    }

    /** Lock-free: called on every 60fps vsync tick, must never block on engine setters. */
    public boolean isProAnalysisNeeded() {
        AudioAnalyzer analyzer = proAudioAnalyzer;
        return analyzer != null && analyzer.hasActiveCollectors();
    }

    public float getHearingDosePercent() {
        AudioAnalyzer analyzer = proAudioAnalyzer;
        return analyzer != null ? analyzer.getDailyHearingDosePercent() : 0f;
    }

    /** Dose alert level 0:<50% 1:>=50% 2:>=80% 3:>=100% (EST). */
    public int getDailyDoseAlertLevel() {
        AudioAnalyzer analyzer = proAudioAnalyzer;
        return analyzer != null ? analyzer.getDailyDoseAlertLevel() : 0;
    }

    /** Negotiated Bluetooth codec name, or null when unknown (never guessed). */
    public String getBluetoothCodecName() {
        AudioAnalyzer analyzer = proAudioAnalyzer;
        return analyzer != null ? analyzer.bluetoothCodecName() : null;
    }
    /** Negotiated Bluetooth channel mode "MONO"/"STEREO", or null unknown. */
    public String getBluetoothChannelMode() {
        AudioAnalyzer analyzer = proAudioAnalyzer;
        return analyzer != null ? analyzer.bluetoothChannelMode() : null;
    }
    /** Negotiated Bluetooth codec sample rate Hz, or null unknown. */
    public Integer getBluetoothSampleRateHz() {
        AudioAnalyzer analyzer = proAudioAnalyzer;
        return analyzer != null ? analyzer.bluetoothCodecSampleRateHz() : null;
    }
    /** Negotiated Bluetooth bits per sample, or null unknown. */
    public Integer getBluetoothBitsPerSample() {
        AudioAnalyzer analyzer = proAudioAnalyzer;
        return analyzer != null ? analyzer.bluetoothBitsPerSample() : null;
    }

    /** Manual reset of today's hearing-dose EST. */
    public void resetDailyHearingDose() {
        AudioAnalyzer analyzer = proAudioAnalyzer;
        if (analyzer != null) analyzer.resetDailyHearingDose();
    }

    /** Track transition hook: resets the DSP normalization estimate. */
    public void onTrackChangedForDsp() {
        dspAudioProcessor.notifyTrackChangedForNormalization();
    }

    public synchronized boolean isSpectrumTapNeeded() {
        return spectrumFrameListener != null
                || visualizerListener != null
                || unifiedRenderListener != null
                || isProAnalysisNeeded();
    }

    /**
     * True whenever any DSP/limiter processing is in the path. While DSP is
     * engaged (not master bypass) the safety limiter is always on, so this
     * is true even if every tone/dynamics toggle is off — audio offload
     * must therefore never engage outside master-bypass passthrough, or it
     * would silently skip the limiter (and every other stage). The old
     * list also missed loudness, bass, treble, gain, compressor, auto-gain,
     * gate/NR, width, balance, virtualizer, purification bass and HPF/LPF,
     * so offload could bypass all of those.
     */
    public synchronized boolean isDspActive() {
        return !masterBypass || lastHwFxApplied;
    }

    /**
     * True when a software stage OTHER than the EQ/bass/virtualizer/loudness
     * group is active. Retained as a diagnostic of which software stages
     * are engaged; it no longer gates hardware AudioEffects (see
     * shouldUseHardwareFx()).
     */
    public synchronized boolean isNonEqSoftwareDspActive() {
        return ultraHd4kEnabled
                || antiCrackleEnabled
                || autoBalanceEnabled
                || nightWhisperEnabled
                || ambientClarityPercent > 3
                || stemVoiceFocusPercent != 100
                || stemInstrumentalPercent != 100
                || stemSubBassPercent != 100
                || tubeEnabled
                || reverbEnabled
                || headphoneCrossfeedEnabled
                || Math.abs(djFilterPercent) > 3
                || activePadMode != NeonDspAudioProcessor.PAD_NONE
                || multibandEnabled
                || deEsserPercent > 4
                || vocalRemoverPercent > 4
                || harmanTargetEnabled
                || stutterDiv > 0
                || subHarmonicPercent > 0
                || equalLoudnessEnabled
                || bassMonoMakerEnabled
                || transientAttackPercent != 0
                || spectralNotchGuardEnabled
                || earFatigueGuardEnabled
                || lufsNormEnabled
                || antiMaskingEnabled
                || trebleClarityDb >= 0.1f
                || purificationBassBoostDb >= 0.1f
                || Math.abs(gainLDb) > 0.01f
                || Math.abs(gainRDb) > 0.01f
                || compressorRatio > 1.02f
                || noiseGateEnabled
                || noiseReductionEnabled
                || autoGainEnabled
                || stereoWidthPercent != 100
                || balancePercent != 0
                || spatial8dEnabled
                || hpfHz > 18
                || lpfHz < 21500;
    }

    /**
     * Hardware AudioEffects decision: never attach them.
     *
     * The software NeonDspAudioProcessor is always in the PCM path while
     * DSP is engaged (isDspActive() is true whenever not in master
     * bypass, which also blocks audio offload), and syncDspProcessorParams()
     * always feeds it the EQ bands, bass, virtualizer and loudness values
     * the knobs show. Attaching the Android Equalizer/BassBoost/
     * Virtualizer/LoudnessEnhancer on top therefore applied the same
     * controls a second time, so the audible boost exceeded the knob
     * value (the old gate only excluded non-EQ software stages, never
     * the EQ group itself). Master bypass already required them off, and
     * with EQ disabled they were off too, so there is no state in which
     * hardware FX would be the only applier. Keeping them released makes
     * the displayed knob values the actual applied values.
     */
    public synchronized boolean shouldUseHardwareFx() {
        return false;
    }

    public void setTargetVisualFps(int fps) {
        int clamped = Math.max(30, Math.min(60, fps));
        this.pumpIntervalMs = Math.max(16L, Math.round(1000.0 / clamped));
    }

    public void onPlaybackStateChanged(boolean playing) {
        this.playbackPlaying = playing;
        dspAudioProcessor.setPlaybackActive(playing);
        AudioAnalyzer analyzer = proAudioAnalyzer;
        if (analyzer != null) {
            analyzer.onPlaybackStateChanged(playing);
        }
        boolean needTap = isSpectrumTapNeeded();
        audioTapProcessor.setCaptureEnabled(playing && needTap);
        if (!playing) {
            playbackStartedAtMs = 0L;
            latestLeftAvgDb = -48.0f;
            latestRightAvgDb = -48.0f;
            latestMasterVuDb = -48.0f;
            latestPhaseCorrelation = Float.NaN;
            latestBassPowerDb = -48.0f;
            latestBassPowerPercent = 0;
            fallbackBassPercentPrimed = false;
            fallbackBassPercentLastMs = 0L;
            latestSplDbfs50ms = AudioSpectrumTapProcessor.DBFS_FLOOR;
            latestLufsShortTerm = AudioSpectrumTapProcessor.DBFS_FLOOR;
            latestCrestFactorDb = 0.0f;
            latestEstimatedCutoffHz = 0;
            latestLosslessVerdict = AudioSpectrumTapProcessor.VERDICT_ANALYZING;
            latestNyquistRatio = 0.0f;
            latestLiveBpm = 0.0f;
            latestKeyLabel = "--";
            latestCamelot = "--";
            latestDominantFreqHz = 0.0f;
            latestDominantNote = "--";
            audioTapProcessor.clear();
            if (unifiedRenderListener != null) {
                pauseDecayUntilMs = SystemClock.uptimeMillis() + 650L;
                startUnifiedRenderLoop();
            } else {
                pauseDecayUntilMs = 0L;
                stopUnifiedRenderLoop();
            }
            setVisualizerActive(false);
            flushState();
        } else {
            pauseDecayUntilMs = 0L;
            playbackStartedAtMs = SystemClock.uptimeMillis();
            if (needTap || unifiedRenderListener != null) {
                startUnifiedRenderLoop();
            }
            if (visualizer != null && audioTapProcessor.getTotalBufferCount() > 0L) {
                releaseVisualizer();
            }
        }
        pushProAnalyzerDspTelemetry();
    }

    public void onPlaybackSeekOrReset() {
        audioTapProcessor.clear();
    }

    public static synchronized AudioFxEngine getInstance() {
        if (instance == null) {
            instance = new AudioFxEngine();
        }
        return instance;
    }

    public synchronized void init(Context context) {
        if (context == null && appContext == null) {
            return; // nothing to initialise with (prevents NPE)
        }
        if (context != null && this.appContext == null) {
            this.appContext = context.getApplicationContext();
        }
        if (prefs == null) {
            final Context base = this.appContext;
            prefs = base.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            try {
            eqEnabled = prefs.getBoolean(KEY_EQ_ENABLED, true);
            currentPreset = EqPreset.fromKey(prefs.getString(KEY_PRESET, EqPreset.ELECTRONIC.getKey()));
            bassBoostPercent = Math.max(0, Math.min(MAX_BASS_PERCENT,
                    prefs.getInt(KEY_BASS_V2_PERCENT, currentPreset.getDefaultBassSliderPercent())));
            virtualizerPercent = Math.max(0, Math.min(100, prefs.getInt(KEY_VIRTUALIZER_PERCENT, 45)));
            loudnessPercent = Math.max(LOUDNESS_MIN_PERCENT, Math.min(LOUDNESS_MAX_PERCENT,
                    prefs.getInt(KEY_LOUDNESS_PERCENT, LOUDNESS_DEFAULT_PERCENT)));
            balancePercent = Math.max(-100, Math.min(100, prefs.getInt(KEY_BALANCE_PERCENT, 0)));
            spatial8dEnabled = prefs.getBoolean(KEY_SPATIAL_8D, false);
            crossfadeSeconds = Math.max(0, Math.min(10, prefs.getInt(KEY_CROSSFADE_SEC, 0)));
            autoDeviceEqEnabled = prefs.getBoolean(KEY_AUTO_DEVICE_EQ, true);
            hapticBassEnabled = prefs.getBoolean(KEY_HAPTIC_BASS, false);
            edgeGlowEnabled = prefs.getBoolean(KEY_EDGE_GLOW, true);
            liveHardwareOutputKey = detectOutputDeviceKey(base);
            activeOutputDeviceKey = prefs.getString(KEY_LAST_DEVICE, liveHardwareOutputKey);
            applyRouteProfile(liveHardwareOutputKey);
            refreshVolumeScaleNow(base);
            skipSilenceEnabled = prefs.getBoolean(KEY_SKIP_SILENCE, false);
            smoothFadeEnabled = prefs.getBoolean(KEY_SMOOTH_FADE, true);
            dynamicThemeEnabled = prefs.getBoolean(KEY_DYNAMIC_THEME, true);

            gainLDb = clamp(prefs.getFloat(KEY_GAIN_L_DB, 0.0f), -12f, 18f);
            gainRDb = clamp(prefs.getFloat(KEY_GAIN_R_DB, 0.0f), -12f, 18f);
            compressorRatio = clamp(prefs.getFloat(KEY_COMP_RATIO, 3.0f), 1f, 8f);
            compressorThresholdDb = clamp(prefs.getFloat(KEY_COMP_THRESH_DB, -12.0f), -30f, 0f);
            noiseGateEnabled = prefs.getBoolean(KEY_NOISE_GATE, true);
            noiseReductionEnabled = prefs.getBoolean(KEY_NOISE_REDUCTION, true);
            purificationBassBoostDb = clamp(prefs.getFloat(KEY_PURIFY_BASS_DB, 3.0f), 0f, 12f);
            trebleClarityDb = clamp(prefs.getFloat(KEY_TREBLE_CLARITY_DB, TREBLE_CLARITY_DEFAULT_DB),
                    TREBLE_CLARITY_MIN_DB, TREBLE_CLARITY_MAX_DB);
            stereoWidthPercent = Math.max(0, Math.min(200, prefs.getInt(KEY_STEREO_WIDTH_PCT, 120)));
            limiterCeilingDb = clamp(prefs.getFloat(KEY_LIMITER_DB, -1.0f), -12f, 0f);
            autoGainEnabled = prefs.getBoolean(KEY_AUTO_GAIN, true);
            hpfHz = Math.max(20, Math.min(250, prefs.getInt(KEY_HPF_HZ, 32)));
            lpfHz = Math.max(8000, Math.min(22000, prefs.getInt(KEY_LPF_HZ, 20500)));
            if (!prefs.getBoolean(KEY_AUDIO_PURITY_V2_MIGRATED, false)) {
                if (hpfHz == 80) hpfHz = 32;
                if (lpfHz == 18000) lpfHz = 20500;
                prefs.edit()
                        .putInt(KEY_HPF_HZ, hpfHz)
                        .putInt(KEY_LPF_HZ, lpfHz)
                        .putBoolean(KEY_AUDIO_PURITY_V2_MIGRATED, true)
                        .apply();
            }
            ultraHd4kEnabled = prefs.getBoolean(KEY_ULTRA_HD_4K, true);
            antiCrackleEnabled = prefs.getBoolean(KEY_ANTI_CRACKLE, true);
            activeQuickMode = Math.max(QUICK_NONE, Math.min(QUICK_CLUB, prefs.getInt(KEY_QUICK_MODE, QUICK_CLEAN_4K)));

            masterBypass = prefs.getBoolean(KEY_MASTER_BYPASS, false);
            activeSnapshotSlot = prefs.getInt(KEY_ACTIVE_SNAPSHOT, 0) == 1 ? 1 : 0;
            tubeEnabled = prefs.getBoolean(KEY_TUBE_ENABLED, false);
            tubeDrivePercent = Math.max(0, Math.min(100, prefs.getInt(KEY_TUBE_DRIVE_PCT, 35)));
            tapeWarmthPercent = Math.max(0, Math.min(100, prefs.getInt(KEY_TAPE_WARMTH_PCT, 25)));
            headphoneCrossfeedEnabled = prefs.getBoolean(KEY_HEADPHONE_CROSSFEED, false);
            reverbEnabled = prefs.getBoolean(KEY_REVERB_ENABLED, false);
            reverbRoomPercent = Math.max(0, Math.min(100, prefs.getInt(KEY_REVERB_ROOM_PCT, 42)));
            reverbDampPercent = Math.max(0, Math.min(100, prefs.getInt(KEY_REVERB_DAMP_PCT, 35)));
            reverbMixPercent = Math.max(0, Math.min(100, prefs.getInt(KEY_REVERB_MIX_PCT, 24)));
            djFilterPercent = Math.max(-100, Math.min(100, prefs.getInt(KEY_DJ_FILTER_PCT, 0)));
            vinylBrakeEnabled = prefs.getBoolean(KEY_VINYL_BRAKE, true);
            activePadMode = Math.max(NeonDspAudioProcessor.PAD_NONE,
                    Math.min(NeonDspAudioProcessor.PAD_LOFI_RADIO, prefs.getInt(KEY_ACTIVE_PAD_MODE, 0)));
            multibandEnabled = prefs.getBoolean(KEY_MULTIBAND_ENABLED, false);
            multibandDrivePercent = Math.max(0, Math.min(100, prefs.getInt(KEY_MULTIBAND_DRIVE_PCT, 45)));
            deEsserPercent = Math.max(0, Math.min(100, prefs.getInt(KEY_DE_ESSER_PCT, 0)));
            vocalRemoverPercent = Math.max(0, Math.min(100, prefs.getInt(KEY_VOCAL_REMOVER_PCT, 0)));
            harmanTargetEnabled = prefs.getBoolean(KEY_HARMAN_TARGET, false);
            nightWhisperEnabled = prefs.getBoolean(KEY_NIGHT_WHISPER, false);
            beatSyncedCrossfadeEnabled = prefs.getBoolean(KEY_BEAT_SYNC_CROSSFADE, true);
            ambientClarityPercent = Math.max(0, Math.min(100, prefs.getInt(KEY_AMBIENT_CLARITY_PCT, 0)));
            stemVoiceFocusPercent = Math.max(0, Math.min(150, prefs.getInt(KEY_STEM_VOICE_PCT, 100)));
            stemInstrumentalPercent = Math.max(0, Math.min(150, prefs.getInt(KEY_STEM_INST_PCT, 100)));
            stemSubBassPercent = Math.max(0, Math.min(150, prefs.getInt(KEY_STEM_BASS_PCT, 100)));
            autoBalanceEnabled = prefs.getBoolean(KEY_AUTO_BALANCE, true);
            subHarmonicPercent = Math.max(0, Math.min(100, prefs.getInt(KEY_SUB_HARMONIC_PCT, 28)));
            equalLoudnessEnabled = prefs.getBoolean(KEY_EQUAL_LOUDNESS, true);
            bassMonoMakerEnabled = prefs.getBoolean(KEY_BASS_MONO_MAKER, true);
            transientAttackPercent = Math.max(-50, Math.min(100, prefs.getInt(KEY_TRANSIENT_ATTACK_PCT, 20)));
            truePeakGuardMode = normalizeTruePeakGuardMode(prefs.getString(KEY_TRUE_PEAK_GUARD_MODE, TP_GUARD_AUTO));
            spectralNotchGuardEnabled = prefs.getBoolean(KEY_SPECTRAL_NOTCH_GUARD, true);
            earFatigueGuardEnabled = prefs.getBoolean(KEY_EAR_FATIGUE_GUARD, true);
            lufsNormEnabled = prefs.getBoolean(KEY_LUFS_NORM_ENABLED, false);
            lufsNormTargetDb = clamp(prefs.getFloat(KEY_LUFS_NORM_TARGET_DB, -14.0f), -20f, -10f);
            antiMaskingEnabled = prefs.getBoolean(KEY_ANTI_MASKING_ENABLED, true);
            hasRefProfile = prefs.getBoolean(KEY_HAS_REF_PROFILE, false);
            refMatchEnabled = prefs.getBoolean(KEY_REF_MATCH_ENABLED, false) && hasRefProfile;
            for (int i = 0; i < UI_BAND_COUNT; i++) {
                refProfileBandsDb[i] = prefs.getFloat(KEY_REF_PROFILE_PREFIX + i, -18f);
                latestBand10Db[i] = -24f;
            }

            for (int i = 0; i < UI_BAND_COUNT; i++) {
                float fallback = currentPreset.getGainsDbCopy()[i];
                savedCustomBandGainsDb[i] = Math.max(MIN_GAIN_DB, Math.min(MAX_GAIN_DB,
                        prefs.getFloat(KEY_CUSTOM_BAND_PREFIX + i,
                                prefs.getFloat(KEY_BAND_PREFIX + i, fallback))));
            }

            if (currentPreset == EqPreset.CUSTOM) {
                System.arraycopy(savedCustomBandGainsDb, 0, uiBandGainsDb, 0, UI_BAND_COUNT);
            } else {
                System.arraycopy(currentPreset.getGainsDbCopy(), 0, uiBandGainsDb, 0, UI_BAND_COUNT);
            }
            quickBaseSaved = false;
            syncDspProcessorParams();
            getProAudioAnalyzer(base);
            } catch (ClassCastException e) {
                // A pref stored with the wrong type (corrupt restore) must not crash
                // startup; keep whatever loaded plus field defaults and continue.
                if (BuildConfig.DEBUG) Log.w(TAG, "audio fx prefs have wrong types", e);
                syncDspProcessorParams();
                getProAudioAnalyzer(base);
            }
        }
    }

    private static float sanitizeFinite(float val, float fallback) {
        return Float.isFinite(val) ? val : fallback;
    }

    private static float clamp(float val, float min, float max) {
        float safe = Float.isFinite(val) ? val : 0f;
        return Math.max(min, Math.min(max, safe));
    }

    public static String normalizeTruePeakGuardMode(@Nullable String raw) {
        if (TP_GUARD_BT_CODEC.equals(raw)) return TP_GUARD_BT_CODEC;
        if (TP_GUARD_WIRED_HIFI.equals(raw)) return TP_GUARD_WIRED_HIFI;
        if (TP_GUARD_OFF.equals(raw)) return TP_GUARD_OFF;
        return TP_GUARD_AUTO;
    }

    private static int truePeakGuardToInt(String mode) {
        if (TP_GUARD_BT_CODEC.equals(mode)) return NeonDspAudioProcessor.TP_GUARD_BT_CODEC;
        if (TP_GUARD_WIRED_HIFI.equals(mode)) return NeonDspAudioProcessor.TP_GUARD_WIRED_HIFI;
        if (TP_GUARD_OFF.equals(mode)) return NeonDspAudioProcessor.TP_GUARD_OFF;
        return NeonDspAudioProcessor.TP_GUARD_AUTO;
    }

    /**
     * Applies output-delay compensation + Bluetooth mode for the given hardware route
     * (single source of truth). These values are the DOWNSTREAM delay only
     * (AudioTrack buffer + route/codec): BT 235ms, wired 145ms, speaker 165ms.
     * The DSP look-ahead stages (late sub-band protection + broadband limiter)
     * add ~11ms BEFORE the spectrum tap, so tap frames already include it;
     * visual sync must use these values as-is and never add
     * dspAudioProcessor.getDspLatencyMs() on top.
     */
    private void applyRouteProfile(String hardwareKey) {
        boolean bt = DEVICE_BLUETOOTH.equals(hardwareKey);
        audioTapProcessor.setOutputDelayMs(bt ? 235L : (DEVICE_WIRED.equals(hardwareKey) ? 145L : 165L));
        dspAudioProcessor.setBluetoothOutputMode(bt);
        if (!bt) {
            dspAudioProcessor.setBluetoothCodecProfile(
                    NeonDspAudioProcessor.BT_CODEC_UNKNOWN);
        }
    }

    /**
     * Feeds the negotiated Bluetooth codec (detected by the analyzer, when the
     * system exposes it) into the DSP safety-ceiling profile. Polled at most
     * every 2 s on the render loop; unknown codec keeps the conservative
     * -1.5 dBTP Bluetooth ceiling. The app cannot force a codec or add
     * Bluetooth channels; this only matches the re-encode margin to reality.
     */
    private void maybeRefreshBluetoothCodecProfile(long nowMs) {
        if (nowMs - lastBtCodecPollMs < 2000L) return;
        lastBtCodecPollMs = nowMs;
        if (!DEVICE_BLUETOOTH.equals(liveHardwareOutputKey)) return;
        AudioAnalyzer analyzer = proAudioAnalyzer;
        String codec = analyzer != null ? analyzer.bluetoothCodecName() : null;
        int profile = NeonDspAudioProcessor.BT_CODEC_UNKNOWN;
        if ("SBC".equals(codec)) profile = NeonDspAudioProcessor.BT_CODEC_SBC;
        else if ("AAC".equals(codec)) profile = NeonDspAudioProcessor.BT_CODEC_AAC;
        else if ("aptX".equals(codec)) profile = NeonDspAudioProcessor.BT_CODEC_APTX;
        else if ("aptX HD".equals(codec)) profile = NeonDspAudioProcessor.BT_CODEC_APTX_HD;
        else if ("LDAC".equals(codec)) profile = NeonDspAudioProcessor.BT_CODEC_LDAC;
        else if ("LC3".equals(codec)) profile = NeonDspAudioProcessor.BT_CODEC_LC3;
        dspAudioProcessor.setBluetoothCodecProfile(profile);
    }

    @SuppressWarnings("deprecation")
    public static String detectOutputDeviceKey(Context context) {
        try {
            AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                AudioDeviceInfo[] outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
                boolean hasWired = false;
                boolean hasBtA2dp = false;
                for (AudioDeviceInfo dev : outputs) {
                    int t = dev.getType();
                    if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                            || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                            && t == AudioDeviceInfo.TYPE_BLE_HEADSET)) {
                        hasBtA2dp = true;
                    } else if (t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                            || t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                            || t == AudioDeviceInfo.TYPE_USB_HEADSET
                            || t == AudioDeviceInfo.TYPE_USB_DEVICE) {
                        hasWired = true;
                    }
                }
                if (hasWired || am.isWiredHeadsetOn()) return DEVICE_WIRED;
                if (hasBtA2dp || am.isBluetoothA2dpOn()) return DEVICE_BLUETOOTH;
            }
        } catch (Throwable ignored) {}
        return DEVICE_SPEAKER;
    }

    private AudioManager getVolumeManager() {
        if (volumeAudioManager == null && appContext != null) {
            try {
                volumeAudioManager = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
            } catch (Throwable ignored) {}
        }
        return volumeAudioManager;
    }

    private void readVolumeScale(AudioManager am) {
        try {
            int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
            float prev = latestOutputVolumeScale;
            float next = Math.max(0f, Math.min(1f, cur / (float) max));
            latestOutputVolumeScale = next;
            if (Math.abs(next - prev) >= 0.02f) {
                dspAudioProcessor.setOutputVolumeScale(next);
            }
        } catch (Throwable ignored) {}
    }

    private void refreshVolumeScaleNow(Context context) {
        if (context == null) return;
        try {
            AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                if (volumeAudioManager == null) {
                    volumeAudioManager = am;
                }
                if (monitoredAudioManager == null) {
                    monitoredAudioManager = am;
                }
                readVolumeScale(am);
            }
        } catch (Throwable ignored) {}
    }

    private void refreshVolumeScaleIfDue(long nowMs) {
        if (nowMs - lastHardwarePollMs < 250L) return;
        lastHardwarePollMs = nowMs;
        AudioManager am = getVolumeManager();
        if (am != null) {
            readVolumeScale(am);
        }
    }

    public synchronized void registerAudioDeviceMonitor(Context context, DeviceProfileChangeListener listener) {
        final Context appCtx = context != null ? context.getApplicationContext() : null;
        if (appCtx == null) return;
        init(appCtx);
        this.deviceProfileChangeListener = listener;
        this.deviceMonitorOwner = new WeakReference<Object>(context);
        String currentHw = detectOutputDeviceKey(appCtx);
        this.liveHardwareOutputKey = currentHw;
        applyRouteProfile(currentHw);
        refreshVolumeScaleNow(appCtx);
        if (autoDeviceEqEnabled && !currentHw.equals(activeOutputDeviceKey)) {
            switchToDeviceProfile(currentHw);
        }
        updateAdaptiveVisualizerRate(appCtx);
        if (monitoredAudioManager == null) {
            try {
                monitoredAudioManager = (AudioManager) appCtx.getSystemService(Context.AUDIO_SERVICE);
            } catch (Throwable ignored) {}
        }
        if (monitoredAudioManager != null && audioDeviceCallback == null) {
            try {
                audioDeviceCallback = new AudioDeviceCallback() {
                    @Override
                    public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
                        handleHardwareRouteChange(appCtx);
                    }

                    @Override
                    public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
                        handleHardwareRouteChange(appCtx);
                    }
                };
                monitoredAudioManager.registerAudioDeviceCallback(audioDeviceCallback, mainHandler);
            } catch (Throwable ignored) {}
        }
    }

    /** Owner-checked variant: a stale owner cannot unregister the current monitor. */
    public synchronized void unregisterAudioDeviceMonitor(@Nullable Object owner) {
        if (!isSlotOwner(deviceMonitorOwner, owner)) return;
        unregisterAudioDeviceMonitor();
    }

    public synchronized void unregisterAudioDeviceMonitor() {
        this.deviceProfileChangeListener = null;
        this.deviceMonitorOwner = null;
        if (monitoredAudioManager != null && audioDeviceCallback != null) {
            try {
                monitoredAudioManager.unregisterAudioDeviceCallback(audioDeviceCallback);
            } catch (Throwable ignored) {}
        }
        audioDeviceCallback = null;
        monitoredAudioManager = null;
        // volumeAudioManager is intentionally kept so volume-based meters keep working.
    }

    private void handleHardwareRouteChange(Context context) {
        String detected = detectOutputDeviceKey(context);
        boolean hardwareChanged = !detected.equals(liveHardwareOutputKey);
        liveHardwareOutputKey = detected;
        applyRouteProfile(detected);
        refreshVolumeScaleNow(context);
        boolean profileSwitched = false;
        DeviceProfileChangeListener cb;
        synchronized (this) {
            if (autoDeviceEqEnabled && !detected.equals(activeOutputDeviceKey)) {
                switchToDeviceProfile(detected);
                profileSwitched = true;
            }
            cb = deviceProfileChangeListener;
        }
        if (hardwareChanged) {
            updateAdaptiveVisualizerRate(context);
        }
        if (cb != null && (hardwareChanged || profileSwitched)) {
            try {
                cb.onDeviceProfileChanged(detected);
            } catch (Throwable e) {
                if (BuildConfig.DEBUG) Log.w(TAG, "device profile listener failed", e);
            }
        }
    }

    public synchronized void switchToDeviceProfile(String newDeviceKey) {
        if (newDeviceKey == null || newDeviceKey.equals(activeOutputDeviceKey)) return;
        // Immediate write: the key changes right after this, so a debounced write would target the wrong device.
        mainHandler.removeCallbacks(saveProfileRunnable);
        saveDeviceProfileNow(activeOutputDeviceKey);
        activeOutputDeviceKey = newDeviceKey;
        loadDeviceProfileOrSeedDefaults(newDeviceKey);
        invalidateQuickBase();
        saveState();
        applyEffectsToHardware();
    }

    /** Debounced: schedules a write of the current device profile. */
    private void saveDeviceProfile(String deviceKey) {
        if (prefs == null || deviceKey == null) return;
        mainHandler.removeCallbacks(saveProfileRunnable);
        mainHandler.postDelayed(saveProfileRunnable, SAVE_DEBOUNCE_MS);
    }

    private void saveDeviceProfileNow(String deviceKey) {
        if (prefs == null || deviceKey == null) return;
        String prefix = "prof_" + deviceKey + "_";
        SharedPreferences.Editor ed = prefs.edit();
        ed.putBoolean(prefix + "saved", true);
        ed.putString(prefix + "preset", currentPreset.getKey());
        ed.putInt(prefix + "bass", bassBoostPercent);
        ed.putInt(prefix + "virt", virtualizerPercent);
        ed.putInt(prefix + "balance", balancePercent);
        ed.putBoolean(prefix + "spatial8d", spatial8dEnabled);
        for (int i = 0; i < UI_BAND_COUNT; i++) {
            ed.putFloat(prefix + "custom_" + i, savedCustomBandGainsDb[i]);
        }
        ed.apply();
    }

    private void loadDeviceProfileOrSeedDefaults(String deviceKey) {
        try {
            loadDeviceProfileOrSeedDefaultsInternal(deviceKey);
        } catch (ClassCastException e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "device profile prefs have wrong types", e);
        }
    }

    private void loadDeviceProfileOrSeedDefaultsInternal(String deviceKey) {
        if (prefs == null || deviceKey == null) return;
        String prefix = "prof_" + deviceKey + "_";
        if (prefs.getBoolean(prefix + "saved", false)) {
            currentPreset = EqPreset.fromKey(prefs.getString(prefix + "preset", currentPreset.getKey()));
            bassBoostPercent = Math.max(0, Math.min(MAX_BASS_PERCENT, prefs.getInt(prefix + "bass", bassBoostPercent)));
            virtualizerPercent = Math.max(0, Math.min(100, prefs.getInt(prefix + "virt", virtualizerPercent)));
            balancePercent = Math.max(-100, Math.min(100, prefs.getInt(prefix + "balance", 0)));
            spatial8dEnabled = prefs.getBoolean(prefix + "spatial8d", false);
            for (int i = 0; i < UI_BAND_COUNT; i++) {
                savedCustomBandGainsDb[i] = prefs.getFloat(prefix + "custom_" + i, savedCustomBandGainsDb[i]);
            }
            if (currentPreset == EqPreset.CUSTOM) {
                System.arraycopy(savedCustomBandGainsDb, 0, uiBandGainsDb, 0, UI_BAND_COUNT);
            } else {
                System.arraycopy(currentPreset.getGainsDbCopy(), 0, uiBandGainsDb, 0, UI_BAND_COUNT);
            }
        } else {
            // Sensible device-specific defaults on very first plug-in
            if (DEVICE_WIRED.equals(deviceKey) || DEVICE_BLUETOOTH.equals(deviceKey)) {
                bassBoostPercent = Math.max(bassBoostPercent, 145);
                virtualizerPercent = Math.max(virtualizerPercent, 50);
            }
        }
    }

    public synchronized int getCurrentSessionId() {
        return currentSessionId;
    }

    public synchronized void attachToAudioSession(Context context, int audioSessionId) {
        init(context);
        if (audioSessionId <= 0) {
            return;
        }
        if (currentSessionId == audioSessionId) {
            applyEffectsToHardware();
            return;
        }

        releaseHardwareFx();
        currentSessionId = audioSessionId;
        // Hardware AudioEffects are never created (they would double-apply
        // the software DSP's EQ group; see shouldUseHardwareFx());
        // Visualizer stays unallocated while ExoPlayer's sample-accurate PCM tap is active.
        applyEffectsToHardware();
    }

    private void ensureHardwareFxAttached(int audioSessionId) {
        if (audioSessionId <= 0) return;
        if (equalizer == null) {
            try {
                equalizer = new Equalizer(0, audioSessionId);
            } catch (Throwable ignored) {
                equalizer = null;
            }
        }
        if (bassBoost == null) {
            try {
                bassBoost = new BassBoost(0, audioSessionId);
            } catch (Throwable ignored) {
                bassBoost = null;
            }
        }
        if (virtualizer == null) {
            try {
                virtualizer = new Virtualizer(0, audioSessionId);
            } catch (Throwable ignored) {
                virtualizer = null;
            }
        }
        if (loudnessEnhancer == null) {
            try {
                loudnessEnhancer = new LoudnessEnhancer(audioSessionId);
            } catch (Throwable ignored) {
                loudnessEnhancer = null;
            }
        }
    }

    public synchronized void ensureVisualizerAttached(Context context) {
        if (currentSessionId <= 0
                || (visualizerListener == null && spectrumFrameListener == null && !isProAnalysisNeeded())
                || context == null) {
            return;
        }
        if (!PermissionHelper.hasRecordAudioPermission(context)) {
            return;
        }
        int desiredDivisor = DeviceResourceOptimizer.getInstance(context).getVisualizerCaptureRateDivisor();
        if (visualizer != null) {
            if (activeCaptureDivisor != desiredDivisor) {
                releaseVisualizer();
            } else {
                try {
                    if (!visualizer.getEnabled()) {
                        visualizer.setEnabled(true);
                    }
                    return;
                } catch (Throwable ignored) {
                    releaseVisualizer();
                }
            }
        }

        try {
            visualizer = new Visualizer(currentSessionId);
            int[] sizeRange = Visualizer.getCaptureSizeRange();
            int minSize = sizeRange != null && sizeRange.length > 0 ? sizeRange[0] : 128;
            int maxSize = sizeRange != null && sizeRange.length > 1 ? sizeRange[1] : 1024;
            int captureSize = Math.max(minSize, Math.min(maxSize, 256));
            visualizer.setCaptureSize(captureSize);
            int captureRate = Math.max(1000, Visualizer.getMaxCaptureRate() / Math.max(1, desiredDivisor));
            activeCaptureDivisor = desiredDivisor;
            visualizer.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override
                public void onWaveFormDataCapture(Visualizer v, byte[] waveform, int samplingRate) {
                    AudioAnalyzer analyzer = proAudioAnalyzer;
                    if (analyzer != null && playbackPlaying && waveform != null) {
                        // The framework owns/reuses this buffer; hand the
                        // analyzer its own copy, never the live array.
                        analyzer.onVisualizerFallbackWaveform(waveform.clone(), samplingRate);
                    }
                }

                @Override
                public void onFftDataCapture(Visualizer v, byte[] fft, int samplingRate) {
                    // Prefer sample-accurate ExoPlayer PCM tap whenever it is actively delivering frames
                    if (SystemClock.uptimeMillis() - lastTapFrameDispatchedMs < 300L) {
                        return;
                    }
                    SpectrumFrameListener rich = spectrumFrameListener;
                    VisualizerListener listener = visualizerListener;
                    if (fft == null || fft.length < 4 || (listener == null && rich == null)) {
                        return;
                    }
                    // Snapshot: the framework may reuse/overwrite the FFT
                    // buffer as soon as this callback returns (or from
                    // another capture), so never process the live array.
                    fft = fft.clone();
                    int barCount = 42;
                    reusableBarBufferIdx ^= 1;
                    float[] bars = reusableVisualizerBars[reusableBarBufferIdx];
                    int bins = fft.length / 2;
                    float sumEnergy = 0f;
                    float bassSum = 0f;
                    float trebleSum = 0f;
                    int trebleCount = 0;
                    for (int i = 0; i < barCount; i++) {
                        double norm = (double) i / (barCount - 1);
                        int binIdx = 1 + (int) Math.round(Math.pow(norm, 1.55) * Math.max(1, bins - 2));
                        int rfkIdx = binIdx * 2;
                        int ifkIdx = rfkIdx + 1;
                        if (ifkIdx < fft.length) {
                            float re = fft[rfkIdx];
                            float im = fft[ifkIdx];
                            float mag = (float) Math.hypot(re, im);
                            float normalized = Math.min(1f, (float) (Math.log10(1.0 + mag * 1.6) / 2.05));
                            bars[i] = normalized;
                            sumEnergy += normalized;
                            if (i < 8) bassSum += normalized;
                            else if (i >= 26) {
                                trebleSum += normalized;
                                trebleCount++;
                            }
                        } else {
                            bars[i] = 0f;
                        }
                    }
                    float energy = sumEnergy / barCount;
                    float bass = bassSum / 8.0f;
                    float treble = trebleCount > 0 ? trebleSum / trebleCount : energy;
                    // EST fallback: Visualizer FFT magnitude norm mapped linearly
                    // -16.5..+12.5 VU (0 VU = -18 dBFS; relative level only,
                    // uncalibrated), silence-gated like the bass estimate.
                    // Flagged via isLatestMetricsEstimated() so displays can
                    // mark [EST]. Level travel sent to listeners is derived
                    // from this dB through the unified scale, never the raw
                    // FFT norm (which put 0 VU at travel ~0.57 instead of 0.630
                    // and disagreed with the printed dB).
                    latestMetricsEstimated = true;
                    float masterEstDb = energy > 0.02f
                            ? Math.max(-48f, Math.min(12f, -16.5f + energy * 29f))
                            : -48f;
                    latestLeftAvgDb = masterEstDb;
                    latestRightAvgDb = masterEstDb;
                    latestMasterVuDb = masterEstDb;
                    // SPL/RMS estimate follows the same EST value instead of
                    // keeping the last tap RMS forever: rmsDbfs = VU - 18.
                    // Silence = the dBFS floor sentinel, no invented SPL.
                    latestSplDbfs50ms = masterEstDb > -47f
                            ? masterEstDb + AudioSpectrumTapProcessor.VU_REFERENCE_DBFS
                            : AudioSpectrumTapProcessor.DBFS_FLOOR;
                    long fbNow = SystemClock.uptimeMillis();
                    // An FFT-magnitude estimate is NOT real digital clipping, so never light the CLIP LED from it.
                    // Real clipping is reported by the PCM tap path above.
                    boolean fbClip = false;
                    boolean fbLimiter = dspAudioProcessor.consumeLimiterEngaged();
                    if (fbLimiter) limiterHoldUntilMs = fbNow + INDICATOR_HOLD_MS;
                    latestRealClip = fbClip;
                    latestLimiterActive = fbLimiter;
                    latestClipActive = fbClip || fbLimiter;
                    latestBitDepth = audioTapProcessor.getBitDepth();
                    // Visualizer FFT is a mono mixdown; never fabricate stereo phase correlation
                    // or synthetic sine/cos Lissajous curves. Real BS.1770 LUFS, True Peak, and
                    // dynamics come from ProAudioAnalyzer when PCM tap or waveform capture is active.
                    // No LUFS/Crest invention from FFT norm: sentinel values,
                    // displays must show "-- EST" while latestMetricsEstimated.
                    latestLufsShortTerm = AudioSpectrumTapProcessor.DBFS_FLOOR;
                    latestCrestFactorDb = 0f;
                    latestPhaseCorrelation = Float.NaN; // mono FFT: undefined, not 0
                    // Relative EST bass level (same declared mapping);
                    // system mute does not zero a digital measurement.
                    float estDb = bass > 0.02f ? Math.max(-48f, Math.min(12f, -16.5f + bass * 29f)) : -48f;
                    latestBassPowerDb = estDb;
                    // Bass % with the tap's definition: bass power integrated
                    // with tau 600 ms, % = 100*bassScaleNorm(dB of that power).
                    // The instantaneous % swung with every FFT frame.
                    long pctNowMs = SystemClock.uptimeMillis();
                    double estPower = Math.pow(10.0, estDb / 10.0);
                    if (!fallbackBassPercentPrimed) {
                        fallbackBassPercentPower = estPower;
                        fallbackBassPercentPrimed = true;
                    } else {
                        double dtSec = Math.max(0.0, Math.min(1.0,
                                (pctNowMs - fallbackBassPercentLastMs) / 1000.0));
                        double alpha = 1.0 - Math.exp(-dtSec / 0.600);
                        fallbackBassPercentPower += (estPower - fallbackBassPercentPower) * alpha;
                    }
                    fallbackBassPercentLastMs = pctNowMs;
                    float pctDb = fallbackBassPercentPower > 1e-12
                            ? (float) Math.max(-48.0, Math.min(12.0,
                                    10.0 * Math.log10(fallbackBassPercentPower)))
                            : -48f;
                    latestBassPowerPercent = Math.max(0, Math.min(100,
                            Math.round(AudioSpectrumTapProcessor.bassDbToScaleNorm(pctDb) * 100f)));
                    synchronized (xyLock) {
                        Arrays.fill(latestXyLeft, 0f);
                        Arrays.fill(latestXyRight, 0f);
                        for (int band = 0; band < UI_BAND_COUNT; band++) {
                            int bIdx = Math.min(barCount - 1, (band * barCount) / UI_BAND_COUNT);
                            float dbVal = -36f + bars[bIdx] * 36f;
                            latestBand10Db[band] = latestBand10Db[band] * 0.85f + dbVal * 0.15f;
                        }
                    }
                    // Dispatch a copy: the double-buffered bars array is
                    // overwritten by a later capture, so a listener that
                    // retains/posts it would read torn/future data.
                    float[] barsCopy = bars.clone();
                    if (rich != null) {
                        float estLevel = AudioSpectrumTapProcessor.vuDbToScaleNorm(masterEstDb);
                        float estBassLevel = AudioSpectrumTapProcessor.bassDbToScaleNorm(estDb);
                        rich.onSpectrumFrame(barsCopy, energy, estLevel, estLevel, estBassLevel, treble, audioTapProcessor.getSampleRateHz());
                    } else if (listener != null) {
                        listener.onSpectrumData(barsCopy, energy);
                    }
                }
            }, captureRate, true, true);
            visualizer.setEnabled(true);
        } catch (Throwable ignored) {
            releaseVisualizer();
        }
    }

    public synchronized void updateAdaptiveVisualizerRate(Context context) {
        if (context == null) return;
        DeviceResourceOptimizer optimizer = DeviceResourceOptimizer.getInstance(context);
        DeviceResourceOptimizer.EffectiveTier tier = optimizer.getEffectiveTier();
        boolean isBt = DEVICE_BLUETOOTH.equals(liveHardwareOutputKey);
        int maxQuality = tier == DeviceResourceOptimizer.EffectiveTier.POWER_SAVER
                ? NeonDspAudioProcessor.QUALITY_LITE
                : (tier == DeviceResourceOptimizer.EffectiveTier.BALANCED
                        ? NeonDspAudioProcessor.QUALITY_BALANCED
                        : NeonDspAudioProcessor.QUALITY_ULTRA);
        if (isBt && maxQuality > NeonDspAudioProcessor.QUALITY_BALANCED) {
            maxQuality = NeonDspAudioProcessor.QUALITY_BALANCED;
        }
        dspAudioProcessor.setBluetoothOutputMode(isBt);
        dspAudioProcessor.setMaxQualityLevel(maxQuality);
        setTargetVisualFps(optimizer.getTargetVisualFps());
        long tapSpacing = Math.max(16L, optimizer.getTapSpacingMs());
        audioTapProcessor.setFrameSpacingMs(tapSpacing);
        if ((visualizerListener == null && spectrumFrameListener == null) || currentSessionId <= 0) {
            return;
        }
        int desiredDivisor = optimizer.getVisualizerCaptureRateDivisor();
        if (visualizer != null && activeCaptureDivisor != desiredDivisor) {
            ensureVisualizerAttached(context);
        }
    }

    public synchronized void setVisualizerListener(Context context, VisualizerListener listener) {
        if (listener == null && !isSlotOwner(visualizerListenerOwner, context)) {
            return; // another owner's listener stays registered
        }
        this.visualizerListener = listener;
        this.visualizerListenerOwner = listener != null && context != null
                ? new WeakReference<Object>(context) : null;
        syncPumpAndVisualizer(context);
    }

    public synchronized void setSpectrumFrameListener(Context context, SpectrumFrameListener listener) {
        if (listener == null && !isSlotOwner(spectrumListenerOwner, context)) {
            return;
        }
        this.spectrumFrameListener = listener;
        this.spectrumListenerOwner = listener != null && context != null
                ? new WeakReference<Object>(context) : null;
        syncPumpAndVisualizer(context);
    }

    private void syncPumpAndVisualizer(Context context) {
        if (context != null && this.appContext == null) {
            this.appContext = context.getApplicationContext();
        }
        boolean hasListener = isSpectrumTapNeeded();
        audioTapProcessor.setCaptureEnabled(hasListener && playbackPlaying);
        if (!hasListener) {
            stopUnifiedRenderLoop();
            releaseVisualizer();
        } else if (playbackPlaying) {
            startUnifiedRenderLoop();
        }
    }

    public synchronized void setVisualizerActive(boolean active) {
        if (active && visualizerListener == null && spectrumFrameListener == null) {
            return;
        }
        if (visualizer != null) {
            try {
                if (visualizer.getEnabled() != active) {
                    visualizer.setEnabled(active);
                }
            } catch (Throwable ignored) {}
        }
    }

    public synchronized void setEqEnabled(boolean enabled) {
        this.eqEnabled = enabled;
        saveState();
        applyEffectsToHardware();
    }

    public synchronized boolean isEqEnabled() { return eqEnabled; }
    public synchronized EqPreset getCurrentPreset() { return currentPreset; }
    public synchronized float[] getUiBandGainsDb() { return uiBandGainsDb.clone(); }
    public synchronized float[] getSavedCustomBandGainsDb() { return savedCustomBandGainsDb.clone(); }
    public synchronized int getBassBoostPercent() { return bassBoostPercent; }
    public synchronized int getVirtualizerPercent() { return virtualizerPercent; }
    public synchronized int getLoudnessPercent() { return loudnessPercent; }
    public synchronized int getBalancePercent() { return balancePercent; }
    public synchronized boolean isSpatial8dEnabled() { return spatial8dEnabled; }
    public synchronized int getCrossfadeSeconds() { return crossfadeSeconds; }
    public synchronized boolean isAutoDeviceEqEnabled() { return autoDeviceEqEnabled; }
    public synchronized boolean isHapticBassEnabled() { return hapticBassEnabled; }
    public synchronized boolean isEdgeGlowEnabled() { return edgeGlowEnabled; }
    public synchronized String getActiveOutputDeviceKey() { return activeOutputDeviceKey; }
    public synchronized boolean isSkipSilenceEnabled() { return skipSilenceEnabled; }
    public synchronized boolean isSmoothFadeEnabled() { return smoothFadeEnabled; }
    public synchronized boolean isDynamicThemeEnabled() { return dynamicThemeEnabled; }

    public synchronized float getGainLDb() { return gainLDb; }
    public synchronized float getGainRDb() { return gainRDb; }
    public synchronized float getCompressorRatio() { return compressorRatio; }
    public synchronized float getCompressorThresholdDb() { return compressorThresholdDb; }
    public synchronized boolean isNoiseGateEnabled() { return noiseGateEnabled; }
    public synchronized boolean isNoiseReductionEnabled() { return noiseReductionEnabled; }
    public synchronized float getPurificationBassBoostDb() { return purificationBassBoostDb; }
    public synchronized float getTrebleClarityDb() { return trebleClarityDb; }
    public synchronized int getStereoWidthPercent() { return stereoWidthPercent; }
    public synchronized float getLimiterCeilingDb() { return limiterCeilingDb; }
    public synchronized boolean isAutoGainEnabled() { return autoGainEnabled; }
    public synchronized int getHpfHz() { return hpfHz; }
    public synchronized int getLpfHz() { return lpfHz; }
    public synchronized boolean isUltraHd4kEnabled() { return ultraHd4kEnabled; }
    public synchronized boolean isAntiCrackleEnabled() { return antiCrackleEnabled; }
    public synchronized int getActiveQuickMode() { return activeQuickMode; }
    public synchronized boolean isSpeakerOutputActive() { return DEVICE_SPEAKER.equals(activeOutputDeviceKey); }
    public String getLiveHardwareOutputKey() { return liveHardwareOutputKey; }
    /** Re-read the real system volume now (after an in-app volume change). */
    public void refreshOutputVolumeScaleNow() {
        AudioManager am = getVolumeManager();
        if (am != null) {
            lastHardwarePollMs = SystemClock.uptimeMillis();
            readVolumeScale(am);
        }
    }

    public float getLatestOutputVolumeScale() {
        refreshVolumeScaleIfDue(SystemClock.uptimeMillis());
        return latestOutputVolumeScale;
    }

    public float getLatestLeftAvgDb() { return latestLeftAvgDb; }
    public float getLatestRightAvgDb() { return latestRightAvgDb; }
    /** Master VU (tau 65 ms mean channel power; frame.masterVuDb, or the EST
     *  fallback value while isLatestMetricsEstimated()). -48 = silence. */
    public float getLatestMasterVuDb() { return latestMasterVuDb; }
    public float getLatestSplDbfs50ms() { return latestSplDbfs50ms; }
    /** Combined legacy flag: true on real clipping OR limiter activity (this frame only). */
    public boolean isLatestClipActive() { return latestClipActive; }
    /** True for 200 ms after real digital clipping was detected. Use for the red CLIP LED. */
    public boolean isLatestRealClip() { return SystemClock.uptimeMillis() < realClipHoldUntilMs; }
    /** True for 200 ms after the limiter engaged. Use for a yellow LIM LED. */
    public boolean isLatestLimiterActive() { return SystemClock.uptimeMillis() < limiterHoldUntilMs; }
    public int getLatestBitDepth() { return latestBitDepth; }
    /** 0 = unknown until the tap is configured with a real PCM format. */
    public int getLatestSampleRateHz() { return audioTapProcessor != null ? audioTapProcessor.getSampleRateHz() : 0; }
    public float getLiveCompReductionDb() { return dspAudioProcessor.getLiveCompReductionDb(); }
    public float getLiveCompGrNowDb() { return dspAudioProcessor.getLiveCompGrNowDb(); }
    public float getLiveCompGrAvgDb() { return dspAudioProcessor.getLiveCompGrAvgDb(); }
    public float getLiveCompGrPeakDb() { return dspAudioProcessor.getLiveCompGrPeakDb(); }
    public float getLiveCompRatioEst() { return dspAudioProcessor.getLiveCompRatioEst(); }
    public float getLiveSaturationGrDb() { return dspAudioProcessor.getLiveSaturationGrDb(); }
    public boolean isLiveDynamicsValid() { return dspAudioProcessor.isLiveDynamicsValid(); }
    public float getLiveLimitingDb() { return dspAudioProcessor.getLiveLimitingDb(); }
    /** Ceiling actually enforced: user knob clamped by the -1dBTP (-1.5 BT) safety cap. */
    public float getEffectiveLimiterCeilingDb() { return dspAudioProcessor.getEffectiveCeilingDb(); }
    /** Automatic preamp compensation (dB taken off before boost) / makeup restored after. */
    public float getLivePreampCompDb() { return dspAudioProcessor.getLivePreampCompDb(); }
    /** Measured RMS entering the DSP chain, dBFS (-90 = silence/unknown). */
    public float getLiveInputRmsDbfs() { return dspAudioProcessor.getLiveInputRmsDbfs(); }
    /** Measured RMS leaving the DSP chain, dBFS (-90 = silence/unknown). */
    public float getLiveOutputRmsDbfs() { return dspAudioProcessor.getLiveOutputRmsDbfs(); }
    public float getLiveMakeupDb() { return dspAudioProcessor.getLiveMakeupDb(); }
    /** Fixed DSP latency (~11ms: sub-band + broadband look-ahead); already inside tap timestamps. */
    public float getDspLatencyMs() { return dspAudioProcessor.getDspLatencyMs(); }
    /** Total protection GR, positive dB: peak-hold (18dB/s decay) of the exact
     *  sum of protection stage GRs applied to each output sample (early + late
     *  sub-band stages + broadband limiter + brickwall); zero in master
     *  bypass (true passthrough, no limiter). This is the honest
     *  ANTI-CRACKLE PROTECT readout; user dynamics and static
     *  gain staging are reported separately. */
    public float getLiveLimiterGainReductionDb() { return dspAudioProcessor.getLiveLimiterGainReductionDb(); }
    /** Broadband limiter + brickwall GR only (peak-hold, positive dB). */
    public float getLiveBroadbandLimiterGrDb() { return dspAudioProcessor.getLiveBroadbandLimiterGrDb(); }
    /** Sub-band protection GR only, early + late stages (peak-hold, positive dB). */
    public float getLiveSubProtectionGrDb() { return dspAudioProcessor.getLiveSubProtectionGrDb(); }
    /** Time-smoothed total protection GR (~120ms EMA), positive dB, for a stable meter. */
    public float getLiveLimiterGainReductionSmoothDb() { return dspAudioProcessor.getLiveLimiterGainReductionSmoothDb(); }
    /** Total auto-headroom applied now, positive dB (preamp + makeup back-off + held-back manual Gain). */
    public float getLiveAutoHeadroomDb() { return dspAudioProcessor.getLiveAutoHeadroomDb(); }
    /** Manual Gain requested (max L/R, -12..+18dB) vs peak Gain actually applied vs held back. */
    public float getLiveManualGainRequestedDb() { return dspAudioProcessor.getLiveManualGainRequestedDb(); }
    public float getLiveManualGainEffectiveDb() { return dspAudioProcessor.getLiveManualGainEffectiveDb(); }
    public float getLiveManualGainHeldBackDb() { return dspAudioProcessor.getLiveManualGainHeldBackDb(); }
    public float getLiveTubeGlow() { return dspAudioProcessor.getLiveTubeGlow(); }
    public int getLatestBassPowerPercent() { return latestBassPowerPercent; }
    public float getLatestBassPowerDb() { return latestBassPowerDb; }
    public float getLatestPhaseCorrelation() { return latestPhaseCorrelation; }
    public float getLatestLufsShortTerm() { return latestLufsShortTerm; }
    /** EST fallback active: VU/Bass are relative estimates, LUFS/Crest unavailable. */
    public boolean isLatestMetricsEstimated() { return latestMetricsEstimated; }
    public float getLatestCrestFactorDb() { return latestCrestFactorDb; }
    public float getLatestDominantFreqHz() { return latestDominantFreqHz; }
    public String getLatestDominantNote() { return latestDominantNote; }
    public float getLatestLiveBpm() { return latestLiveBpm; }
    public String getLatestKeyLabel() { return latestKeyLabel; }
    public String getLatestCamelot() { return latestCamelot; }
    public float getLiveMbLowGrDb() { return dspAudioProcessor.getLiveMbLowGrDb(); }
    public float getLiveMbMidGrDb() { return dspAudioProcessor.getLiveMbMidGrDb(); }
    public float getLiveMbHighGrDb() { return dspAudioProcessor.getLiveMbHighGrDb(); }
    public int getDspQualityLevel() { return dspAudioProcessor.getCurrentQualityLevel(); }
    public float getDspCpuLoad() { return dspAudioProcessor.getCpuLoad(); }
    public float getLiveKWeightedLufsDb() { return dspAudioProcessor.getLiveKWeightedLufsDb(); }

    public void copyLatestXySamples(float[] outLeft, float[] outRight) {
        if (outLeft == null || outRight == null) return;
        synchronized (xyLock) {
            int len = Math.min(latestXyLeft.length, Math.min(outLeft.length, outRight.length));
            System.arraycopy(latestXyLeft, 0, outLeft, 0, len);
            System.arraycopy(latestXyRight, 0, outRight, 0, len);
        }
    }

    public float getLiveSubBassPeakDb() { return dspAudioProcessor.getLiveSubBassPeakDb(); }
    public float getAutoGainRms() { return dspAudioProcessor.getAutoGainRms(); }

    public void computeFrequencyResponseCurve(float[] outDb) {
        dspAudioProcessor.computeFrequencyResponseDb(outDb, 31f, 16000f);
    }

    public void computeSpeakerFrequencyResponseCurve(float[] outDb) {
        dspAudioProcessor.computeFrequencyResponseDb(outDb, 20f, 20000f);
    }

    public synchronized boolean isMasterBypass() { return masterBypass; }
    public synchronized int getActiveSnapshotSlot() { return activeSnapshotSlot; }
    public synchronized boolean isTubeEnabled() { return tubeEnabled; }
    public synchronized int getTubeDrivePercent() { return tubeDrivePercent; }
    public synchronized int getTapeWarmthPercent() { return tapeWarmthPercent; }
    public synchronized boolean isHeadphoneCrossfeedEnabled() { return headphoneCrossfeedEnabled; }
    public synchronized boolean isReverbEnabled() { return reverbEnabled; }
    public synchronized int getReverbRoomPercent() { return reverbRoomPercent; }
    public synchronized int getReverbDampPercent() { return reverbDampPercent; }
    public synchronized int getReverbMixPercent() { return reverbMixPercent; }
    public synchronized int getDjFilterPercent() { return djFilterPercent; }
    public synchronized boolean isVinylBrakeEnabled() { return vinylBrakeEnabled; }
    public synchronized int getActivePadMode() { return activePadMode; }
    public synchronized boolean isMultibandEnabled() { return multibandEnabled; }
    public synchronized int getMultibandDrivePercent() { return multibandDrivePercent; }
    public synchronized int getDeEsserPercent() { return deEsserPercent; }
    public synchronized int getVocalRemoverPercent() { return vocalRemoverPercent; }
    public synchronized boolean isHarmanTargetEnabled() { return harmanTargetEnabled; }
    public synchronized int getStutterDiv() { return stutterDiv; }
    public synchronized boolean isNightWhisperEnabled() { return nightWhisperEnabled; }
    public synchronized boolean isBeatSyncedCrossfadeEnabled() { return beatSyncedCrossfadeEnabled; }
    public synchronized int getAmbientClarityPercent() { return ambientClarityPercent; }
    public synchronized int getStemVoiceFocusPercent() { return stemVoiceFocusPercent; }
    public synchronized int getStemInstrumentalPercent() { return stemInstrumentalPercent; }
    public synchronized int getStemSubBassPercent() { return stemSubBassPercent; }
    public synchronized boolean isAutoBalanceEnabled() { return autoBalanceEnabled; }
    public synchronized int getSubHarmonicPercent() { return subHarmonicPercent; }
    public synchronized boolean isEqualLoudnessEnabled() { return equalLoudnessEnabled; }
    public synchronized boolean isBassMonoMakerEnabled() { return bassMonoMakerEnabled; }
    public synchronized int getTransientAttackPercent() { return transientAttackPercent; }
    public synchronized String getTruePeakGuardMode() { return truePeakGuardMode; }
    public synchronized boolean isSpectralNotchGuardEnabled() { return spectralNotchGuardEnabled; }
    public synchronized boolean isEarFatigueGuardEnabled() { return earFatigueGuardEnabled; }
    public float getLiveTruePeakGuardDb() { return dspAudioProcessor.getLiveTruePeakGuardDb(); }
    public float getLiveSpectralNotchCutDb() { return dspAudioProcessor.getLiveSpectralNotchCutDb(); }
    public float getLiveFatigueGuardAttenDb() { return dspAudioProcessor.getLiveFatigueGuardAttenDb(); }
    /** Normalization gain actually applied now, dB (ramped). */
    public float getLiveNormalizationGainDb() { return dspAudioProcessor.getLiveNormalizationGainDb(); }
    /** Gated integrated LUFS estimate pre-norm-gain, NaN until measured. */
    public float getLiveNormalizationMeasuredLufsDb() { return dspAudioProcessor.getLiveNormalizationMeasuredLufsDb(); }
    public boolean isNormalizationFrozen() { return dspAudioProcessor.isNormalizationFrozen(); }
    /** Anti-masking cut actually applied now, positive dB, cap 4. */
    public float getLiveAntiMaskingGrDb() { return dspAudioProcessor.getLiveAntiMaskingGrDb(); }
    public float getLiveAutoBalanceDb() { return dspAudioProcessor.getLiveAutoBalanceDb(); }
    public float getLatestNyquistRatio() { return latestNyquistRatio; }
    /** Post-DSP HF cutoff EST (Hz, 0=unknown); NOT a source-purity measure. */
    public int getLatestEstimatedCutoffHz() { return latestEstimatedCutoffHz; }
    public String getLatestLosslessVerdict() { return latestLosslessVerdict; }
    public String evaluateTrackLosslessVerdict(com.powermusic.model.Track track) {
        // Container verdict from the track's real source format/rate
        // only. The HF probe is post-DSP ([NeonDsp, Tap]) and the tap
        // bitDepth is decoded-PCM depth, so neither may upgrade or
        // downgrade a source-purity claim; silence does not make a
        // FLAC stop being a lossless container either.
        if (track == null) return AudioSpectrumTapProcessor.VERDICT_ANALYZING;
        String format = track.getFormat() + " " + track.getMimeType();
        return AudioSpectrumTapProcessor.analyzeLosslessVerdict(
                track.getSampleRateHz(), format);
    }

    public synchronized boolean hasRefProfile() { return hasRefProfile; }
    public synchronized boolean isRefMatchEnabled() { return refMatchEnabled; }

    public synchronized float[] getFiveBandFadersDb() {
        return new float[]{
                0.5f * (uiBandGainsDb[0] + uiBandGainsDb[1]),
                0.5f * (uiBandGainsDb[2] + uiBandGainsDb[3]),
                0.5f * (uiBandGainsDb[4] + uiBandGainsDb[5]),
                0.5f * (uiBandGainsDb[6] + uiBandGainsDb[7]),
                0.5f * (uiBandGainsDb[8] + uiBandGainsDb[9])
        };
    }

    public boolean consumePeakLimiterTrigger() {
        return dspAudioProcessor.consumePeakWarning();
    }

    public synchronized void setSkipSilenceEnabled(boolean enabled) {
        this.skipSilenceEnabled = enabled;
        saveState();
    }

    public synchronized void setSmoothFadeEnabled(boolean enabled) {
        this.smoothFadeEnabled = enabled;
        saveState();
    }

    public synchronized void setDynamicThemeEnabled(boolean enabled) {
        this.dynamicThemeEnabled = enabled;
        saveState();
    }

    public synchronized void setBalancePercent(int percent) {
        this.balancePercent = Math.max(-100, Math.min(100, percent));
        saveState();
        saveDeviceProfile(activeOutputDeviceKey);
        syncDspProcessorParams();
    }

    public synchronized void setSpatial8dEnabled(boolean enabled) {
        this.spatial8dEnabled = enabled;
        saveState();
        saveDeviceProfile(activeOutputDeviceKey);
        syncDspProcessorParams();
    }

    public synchronized void setCrossfadeSeconds(int seconds) {
        this.crossfadeSeconds = Math.max(0, Math.min(10, seconds));
        saveState();
    }

    public synchronized void setAutoDeviceEqEnabled(boolean enabled) {
        this.autoDeviceEqEnabled = enabled;
        saveState();
    }

    public synchronized void setHapticBassEnabled(boolean enabled) {
        this.hapticBassEnabled = enabled;
        saveState();
    }

    public synchronized void setEdgeGlowEnabled(boolean enabled) {
        this.edgeGlowEnabled = enabled;
        saveState();
    }

    public synchronized void setBassBoostPercent(int percent) {
        this.bassBoostPercent = Math.max(0, Math.min(MAX_BASS_PERCENT, percent));
        invalidateQuickBase();
        saveState();
        saveDeviceProfile(activeOutputDeviceKey);
        applyEffectsToHardware();
    }

    public synchronized void setVirtualizerPercent(int percent) {
        this.virtualizerPercent = Math.max(0, Math.min(100, percent));
        invalidateQuickBase();
        saveState();
        saveDeviceProfile(activeOutputDeviceKey);
        applyEffectsToHardware();
    }

    public synchronized void setLoudnessPercent(int percent) {
        this.loudnessPercent = Math.max(LOUDNESS_MIN_PERCENT,
                Math.min(LOUDNESS_MAX_PERCENT, percent));
        saveState();
        applyEffectsToHardware();
    }

    public synchronized void setCustomBandGainsDirect(float[] gains) {
        if (gains == null) return;
        for (int i = 0; i < Math.min(UI_BAND_COUNT, gains.length); i++) {
            savedCustomBandGainsDb[i] = clamp(gains[i], MIN_GAIN_DB, MAX_GAIN_DB);
        }
        if (currentPreset == EqPreset.CUSTOM) {
            System.arraycopy(savedCustomBandGainsDb, 0, uiBandGainsDb, 0, UI_BAND_COUNT);
        }
        invalidateQuickBase();
        saveState();
        applyEffectsToHardware();
    }

    public synchronized void applyPreset(EqPreset preset) {
        if (preset == null) preset = EqPreset.FLAT;
        this.currentPreset = preset;
        if (preset == EqPreset.CUSTOM) {
            System.arraycopy(savedCustomBandGainsDb, 0, uiBandGainsDb, 0, UI_BAND_COUNT);
        } else {
            System.arraycopy(preset.getGainsDbCopy(), 0, uiBandGainsDb, 0, UI_BAND_COUNT);
            this.bassBoostPercent = preset.getDefaultBassSliderPercent();
            if (preset == EqPreset.BASS_BOOST && this.virtualizerPercent < 55) {
                this.virtualizerPercent = 55;
            }
        }
        invalidateQuickBase();
        saveState();
        saveDeviceProfile(activeOutputDeviceKey);
        applyEffectsToHardware();
    }

    public synchronized void setGainLDb(float gainDb) {
        this.gainLDb = clamp(gainDb, -12f, 18f);
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setGainRDb(float gainDb) {
        this.gainRDb = clamp(gainDb, -12f, 18f);
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setCompressorParams(float ratio, float thresholdDb) {
        this.compressorRatio = clamp(ratio, 1f, 8f);
        this.compressorThresholdDb = clamp(thresholdDb, -30f, 0f);
        invalidateQuickBase();
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setNoiseGateEnabled(boolean enabled) {
        this.noiseGateEnabled = enabled;
        invalidateQuickBase();
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setNoiseReductionEnabled(boolean enabled) {
        this.noiseReductionEnabled = enabled;
        invalidateQuickBase();
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setPurificationBassBoostDb(float db) {
        this.purificationBassBoostDb = clamp(db, 0f, 12f);
        invalidateQuickBase();
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setTrebleClarityDb(float db) {
        this.trebleClarityDb = clamp(db, TREBLE_CLARITY_MIN_DB, TREBLE_CLARITY_MAX_DB);
        invalidateQuickBase();
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setStereoWidthPercent(int percent) {
        this.stereoWidthPercent = Math.max(0, Math.min(200, percent));
        invalidateQuickBase();
        saveState();
        applyEffectsToHardware();
    }

    public synchronized void setLimiterCeilingDb(float db) {
        this.limiterCeilingDb = clamp(db, -12f, 0f);
        invalidateQuickBase();
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setAutoGainEnabled(boolean enabled) {
        this.autoGainEnabled = enabled;
        invalidateQuickBase();
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setHpfHz(int hz) {
        this.hpfHz = Math.max(20, Math.min(250, hz));
        invalidateQuickBase();
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setLpfHz(int hz) {
        this.lpfHz = Math.max(8000, Math.min(22000, hz));
        invalidateQuickBase();
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setUltraHd4kEnabled(boolean enabled) {
        this.ultraHd4kEnabled = enabled;
        invalidateQuickBase();
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setAntiCrackleEnabled(boolean enabled) {
        this.antiCrackleEnabled = enabled;
        invalidateQuickBase();
        saveState();
        syncDspProcessorParams();
    }

    // ---- Quick mode baseline helpers ----

    private void captureQuickBase() {
        System.arraycopy(uiBandGainsDb, 0, qBaseBandGainsDb, 0, UI_BAND_COUNT);
        System.arraycopy(savedCustomBandGainsDb, 0, qBaseCustomBandGainsDb, 0, UI_BAND_COUNT);
        qBasePreset = currentPreset;
        qBaseBass = bassBoostPercent;
        qBaseVirt = virtualizerPercent;
        qBaseWidth = stereoWidthPercent;
        qBaseHpf = hpfHz;
        qBaseLpf = lpfHz;
        qBasePurify = purificationBassBoostDb;
        qBaseClarity = trebleClarityDb;
        qBaseLimiter = limiterCeilingDb;
        qBaseRatio = compressorRatio;
        qBaseEqEnabled = eqEnabled;
        qBaseMasterBypass = masterBypass;
        qBaseAntiCrackle = antiCrackleEnabled;
        qBaseUltraHd = ultraHd4kEnabled;
        qBaseNoiseGate = noiseGateEnabled;
        qBaseNoiseReduction = noiseReductionEnabled;
        qBaseAutoGain = autoGainEnabled;
        quickBaseSaved = true;
    }

    private void restoreQuickBase() {
        if (!quickBaseSaved) return;
        System.arraycopy(qBaseBandGainsDb, 0, uiBandGainsDb, 0, UI_BAND_COUNT);
        System.arraycopy(qBaseCustomBandGainsDb, 0, savedCustomBandGainsDb, 0, UI_BAND_COUNT);
        currentPreset = qBasePreset;
        bassBoostPercent = qBaseBass;
        virtualizerPercent = qBaseVirt;
        stereoWidthPercent = qBaseWidth;
        hpfHz = qBaseHpf;
        lpfHz = qBaseLpf;
        purificationBassBoostDb = qBasePurify;
        trebleClarityDb = qBaseClarity;
        limiterCeilingDb = qBaseLimiter;
        compressorRatio = qBaseRatio;
        eqEnabled = qBaseEqEnabled;
        masterBypass = qBaseMasterBypass;
        antiCrackleEnabled = qBaseAntiCrackle;
        ultraHd4kEnabled = qBaseUltraHd;
        noiseGateEnabled = qBaseNoiseGate;
        noiseReductionEnabled = qBaseNoiseReduction;
        autoGainEnabled = qBaseAutoGain;
    }

    /** Called when the user manually changes a value a quick mode touches, so the stale baseline is never restored over it. */
    private void invalidateQuickBase() {
        quickBaseSaved = false;
    }

    public synchronized void applyQuickMode(int mode) {
        int clamped = Math.max(QUICK_NONE, Math.min(QUICK_CLUB, mode));
        if (clamped == this.activeQuickMode && clamped != QUICK_NONE) {
            // Tapping the active mode turns it off and restores the values from before the quick modes were applied
            restoreQuickBase();
            quickBaseSaved = false;
            this.activeQuickMode = QUICK_NONE;
            saveState();
            saveDeviceProfile(activeOutputDeviceKey);
            applyEffectsToHardware();
            return;
        }
        if (this.activeQuickMode != QUICK_NONE && quickBaseSaved) {
            // Switching from one quick mode to another: start again from the original values (no stacking)
            restoreQuickBase();
        } else {
            captureQuickBase();
        }
        this.activeQuickMode = clamped;
        if (clamped == QUICK_NONE) {
            quickBaseSaved = false;
        }
        this.masterBypass = false;
        this.eqEnabled = true;
        this.antiCrackleEnabled = true;
        if (clamped == QUICK_BASS_PRO) {
            this.bassBoostPercent = Math.max(this.bassBoostPercent, 178);
            this.purificationBassBoostDb = Math.max(this.purificationBassBoostDb, 6.5f);
            this.trebleClarityDb = Math.max(this.trebleClarityDb, 2.8f);
            this.limiterCeilingDb = Math.min(this.limiterCeilingDb, -0.8f);
            this.compressorRatio = Math.max(this.compressorRatio, 2.8f);
            this.hpfHz = Math.min(this.hpfHz, isSpeakerOutputActive() ? 42 : 28);
            this.lpfHz = Math.max(this.lpfHz, 20500);
            if (uiBandGainsDb[0] < 6.0f) {
                uiBandGainsDb[0] = 8.5f;
                uiBandGainsDb[1] = 8.0f;
                System.arraycopy(uiBandGainsDb, 0, savedCustomBandGainsDb, 0, UI_BAND_COUNT);
                currentPreset = EqPreset.CUSTOM;
            }
        } else if (clamped == QUICK_CLEAN_4K) {
            this.ultraHd4kEnabled = true;
            this.noiseGateEnabled = true;
            this.noiseReductionEnabled = true;
            this.autoGainEnabled = true;
            this.trebleClarityDb = Math.max(this.trebleClarityDb, 4.2f);
            this.limiterCeilingDb = Math.min(this.limiterCeilingDb, -0.6f);
            this.hpfHz = isSpeakerOutputActive() ? Math.max(42, Math.min(this.hpfHz, 48)) : Math.min(32, this.hpfHz);
            this.lpfHz = Math.max(this.lpfHz, 21000);
        } else if (clamped == QUICK_CLUB) {
            this.ultraHd4kEnabled = true;
            this.bassBoostPercent = Math.max(this.bassBoostPercent, 168);
            this.stereoWidthPercent = Math.max(this.stereoWidthPercent, 145);
            this.virtualizerPercent = Math.max(this.virtualizerPercent, 65);
            this.purificationBassBoostDb = Math.max(this.purificationBassBoostDb, 5.0f);
            this.trebleClarityDb = Math.max(this.trebleClarityDb, 3.4f);
            this.compressorRatio = Math.max(this.compressorRatio, 3.2f);
            this.limiterCeilingDb = Math.min(this.limiterCeilingDb, -0.8f);
            this.hpfHz = Math.min(this.hpfHz, isSpeakerOutputActive() ? 45 : 30);
            this.lpfHz = Math.max(this.lpfHz, 20500);
        }
        saveState();
        saveDeviceProfile(activeOutputDeviceKey);
        applyEffectsToHardware();
    }

    public synchronized void setFiveBandFaderDb(int groupIndex, float gainDb) {
        if (groupIndex < 0 || groupIndex > 4) return;
        float clamped = clamp(gainDb, MIN_GAIN_DB, MAX_GAIN_DB);
        int b1 = groupIndex * 2;
        int b2 = b1 + 1;
        uiBandGainsDb[b1] = clamped;
        uiBandGainsDb[b2] = clamped;
        System.arraycopy(uiBandGainsDb, 0, savedCustomBandGainsDb, 0, UI_BAND_COUNT);
        currentPreset = EqPreset.CUSTOM;
        invalidateQuickBase();
        saveState();
        saveDeviceProfile(activeOutputDeviceKey);
        applyEffectsToHardware();
    }

    public synchronized void setUiBandGainDb(int uiBandIndex, float gainDb) {
        if (uiBandIndex < 0 || uiBandIndex >= UI_BAND_COUNT) return;
        float clamped = clamp(gainDb, MIN_GAIN_DB, MAX_GAIN_DB);
        uiBandGainsDb[uiBandIndex] = clamped;
        System.arraycopy(uiBandGainsDb, 0, savedCustomBandGainsDb, 0, UI_BAND_COUNT);
        currentPreset = EqPreset.CUSTOM;
        invalidateQuickBase();
        saveState();
        saveDeviceProfile(activeOutputDeviceKey);
        applyEffectsToHardware();
    }

    public synchronized void setMasterBypass(boolean bypass) {
        this.masterBypass = bypass;
        invalidateQuickBase();
        saveState();
        applyEffectsToHardware();
    }

    public synchronized void setTubeEnabled(boolean enabled) {
        this.tubeEnabled = enabled;
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setTubeDrivePercent(int percent) {
        this.tubeDrivePercent = Math.max(0, Math.min(100, percent));
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setTapeWarmthPercent(int percent) {
        this.tapeWarmthPercent = Math.max(0, Math.min(100, percent));
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setHeadphoneCrossfeedEnabled(boolean enabled) {
        this.headphoneCrossfeedEnabled = enabled;
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setReverbEnabled(boolean enabled) {
        this.reverbEnabled = enabled;
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setReverbParams(int roomPercent, int dampPercent, int mixPercent) {
        this.reverbRoomPercent = Math.max(0, Math.min(100, roomPercent));
        this.reverbDampPercent = Math.max(0, Math.min(100, dampPercent));
        this.reverbMixPercent = Math.max(0, Math.min(100, mixPercent));
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setDjFilterPercent(int percent) {
        this.djFilterPercent = Math.max(-100, Math.min(100, percent));
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setVinylBrakeEnabled(boolean enabled) {
        this.vinylBrakeEnabled = enabled;
        saveState();
    }

    public synchronized void setActivePadMode(int padMode) {
        this.activePadMode = Math.max(NeonDspAudioProcessor.PAD_NONE,
                Math.min(NeonDspAudioProcessor.PAD_LOFI_RADIO, padMode));
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setMultibandEnabled(boolean enabled) {
        this.multibandEnabled = enabled;
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setMultibandDrivePercent(int percent) {
        this.multibandDrivePercent = Math.max(0, Math.min(100, percent));
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setDeEsserPercent(int percent) {
        this.deEsserPercent = Math.max(0, Math.min(100, percent));
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setVocalRemoverPercent(int percent) {
        this.vocalRemoverPercent = Math.max(0, Math.min(100, percent));
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setHarmanTargetEnabled(boolean enabled) {
        this.harmanTargetEnabled = enabled;
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setStutterDiv(int stutterDiv) {
        this.stutterDiv = Math.max(0, Math.min(3, stutterDiv));
        syncDspProcessorParams();
    }

    public synchronized void setNightWhisperEnabled(boolean enabled) {
        this.nightWhisperEnabled = enabled;
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setBeatSyncedCrossfadeEnabled(boolean enabled) {
        this.beatSyncedCrossfadeEnabled = enabled;
        saveState();
    }

    public synchronized void setAmbientClarityPercent(int percent) {
        this.ambientClarityPercent = Math.max(0, Math.min(100, percent));
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setStemMix(int voicePercent, int instrumentalPercent, int subBassPercent) {
        this.stemVoiceFocusPercent = Math.max(0, Math.min(150, voicePercent));
        this.stemInstrumentalPercent = Math.max(0, Math.min(150, instrumentalPercent));
        this.stemSubBassPercent = Math.max(0, Math.min(150, subBassPercent));
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setAutoBalanceEnabled(boolean enabled) {
        this.autoBalanceEnabled = enabled;
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setSubHarmonicPercent(int percent) {
        this.subHarmonicPercent = Math.max(0, Math.min(100, percent));
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setEqualLoudnessEnabled(boolean enabled) {
        this.equalLoudnessEnabled = enabled;
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setBassMonoMakerEnabled(boolean enabled) {
        this.bassMonoMakerEnabled = enabled;
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setTransientAttackPercent(int percent) {
        this.transientAttackPercent = Math.max(-50, Math.min(100, percent));
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setTruePeakGuardMode(String mode) {
        this.truePeakGuardMode = normalizeTruePeakGuardMode(mode);
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setSpectralNotchGuardEnabled(boolean enabled) {
        this.spectralNotchGuardEnabled = enabled;
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setEarFatigueGuardEnabled(boolean enabled) {
        this.earFatigueGuardEnabled = enabled;
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void setLufsNormalizationEnabled(boolean enabled) {
        this.lufsNormEnabled = enabled;
        saveState();
        syncDspProcessorParams();
    }

    public synchronized boolean isLufsNormalizationEnabled() { return lufsNormEnabled; }

    /** Target loudness, clamped -20..-10 LUFS (default -14). */
    public synchronized void setLufsNormalizationTargetDb(float targetLufs) {
        this.lufsNormTargetDb = clamp(targetLufs, -20f, -10f);
        saveState();
        syncDspProcessorParams();
    }

    public synchronized float getLufsNormalizationTargetDb() { return lufsNormTargetDb; }

    public synchronized void setAntiMaskingEnabled(boolean enabled) {
        this.antiMaskingEnabled = enabled;
        saveState();
        syncDspProcessorParams();
    }

    public synchronized boolean isAntiMaskingEnabled() { return antiMaskingEnabled; }

    public void setCrossfadeSweepLevel(float sweepLevel) {
        dspAudioProcessor.setCrossfadeSweepLevel(sweepLevel);
    }

    public synchronized void setKaossXy(int filterPercent, int reverbMixPct, boolean reverbOn) {
        this.djFilterPercent = Math.max(-100, Math.min(100, filterPercent));
        this.reverbMixPercent = Math.max(0, Math.min(100, reverbMixPct));
        this.reverbEnabled = reverbOn;
        saveState();
        syncDspProcessorParams();
    }

    public synchronized void captureReferenceProfile() {
        synchronized (xyLock) {
            System.arraycopy(latestBand10Db, 0, refProfileBandsDb, 0, UI_BAND_COUNT);
        }
        hasRefProfile = true;
        saveState();
    }

    public synchronized void setRefMatchEnabled(boolean enabled) {
        if (enabled && !hasRefProfile) {
            captureReferenceProfile();
        }
        if (enabled == refMatchEnabled) {
            return;
        }
        refMatchEnabled = enabled;
        invalidateQuickBase();
        if (enabled) {
            System.arraycopy(uiBandGainsDb, 0, preMatchBandGainsDb, 0, UI_BAND_COUNT);
            preMatchPreset = currentPreset;
            hasPreMatchBackup = true;

            float[] cur = new float[UI_BAND_COUNT];
            synchronized (xyLock) {
                System.arraycopy(latestBand10Db, 0, cur, 0, UI_BAND_COUNT);
            }
            float refMean = 0f;
            float curMean = 0f;
            for (int i = 0; i < UI_BAND_COUNT; i++) {
                refMean += refProfileBandsDb[i];
                curMean += cur[i];
            }
            refMean /= UI_BAND_COUNT;
            curMean /= UI_BAND_COUNT;

            for (int i = 0; i < UI_BAND_COUNT; i++) {
                float refNorm = refProfileBandsDb[i] - refMean;
                float curNorm = cur[i] - curMean;
                float delta = clamp((refNorm - curNorm) * 0.65f, -9.0f, 9.0f);
                float nextGain = clamp(preMatchBandGainsDb[i] + delta, MIN_GAIN_DB, MAX_GAIN_DB);
                uiBandGainsDb[i] = nextGain;
                savedCustomBandGainsDb[i] = nextGain;
            }
            currentPreset = EqPreset.CUSTOM;
            eqEnabled = true;
        } else if (hasPreMatchBackup) {
            System.arraycopy(preMatchBandGainsDb, 0, uiBandGainsDb, 0, UI_BAND_COUNT);
            if (preMatchPreset == EqPreset.CUSTOM) {
                System.arraycopy(preMatchBandGainsDb, 0, savedCustomBandGainsDb, 0, UI_BAND_COUNT);
            }
            currentPreset = preMatchPreset;
            hasPreMatchBackup = false;
        }
        saveState();
        applyEffectsToHardware();
    }

    public synchronized void saveSnapshot(int slot) {
        if (prefs == null) return;
        int normalized = slot == 1 ? 1 : 0;
        String p = "snap_" + normalized + "_";
        SharedPreferences.Editor ed = prefs.edit();
        ed.putBoolean(p + "saved", true);
        ed.putBoolean(p + "eq_enabled", eqEnabled);
        ed.putString(p + "preset", currentPreset.getKey());
        for (int i = 0; i < UI_BAND_COUNT; i++) {
            ed.putFloat(p + "band_" + i, uiBandGainsDb[i]);
            ed.putFloat(p + "custom_" + i, savedCustomBandGainsDb[i]);
        }
        ed.putInt(p + "bass", bassBoostPercent);
        ed.putInt(p + "virt", virtualizerPercent);
        ed.putInt(p + "loudness", loudnessPercent);
        ed.putInt(p + "balance", balancePercent);
        ed.putBoolean(p + "spatial8d", spatial8dEnabled);
        ed.putFloat(p + "gain_l", gainLDb);
        ed.putFloat(p + "gain_r", gainRDb);
        ed.putFloat(p + "comp_ratio", compressorRatio);
        ed.putFloat(p + "comp_thresh", compressorThresholdDb);
        ed.putBoolean(p + "noise_gate", noiseGateEnabled);
        ed.putBoolean(p + "noise_red", noiseReductionEnabled);
        ed.putFloat(p + "purify_bass", purificationBassBoostDb);
        ed.putFloat(p + "treble_clarity", trebleClarityDb);
        ed.putInt(p + "stereo_width", stereoWidthPercent);
        ed.putFloat(p + "limiter", limiterCeilingDb);
        ed.putBoolean(p + "auto_gain", autoGainEnabled);
        ed.putInt(p + "hpf", hpfHz);
        ed.putInt(p + "lpf", lpfHz);
        ed.putBoolean(p + "tube_on", tubeEnabled);
        ed.putInt(p + "tube_drive", tubeDrivePercent);
        ed.putInt(p + "tape_warmth", tapeWarmthPercent);
        ed.putBoolean(p + "crossfeed", headphoneCrossfeedEnabled);
        ed.putBoolean(p + "reverb_on", reverbEnabled);
        ed.putInt(p + "reverb_room", reverbRoomPercent);
        ed.putInt(p + "reverb_damp", reverbDampPercent);
        ed.putInt(p + "reverb_mix", reverbMixPercent);
        ed.putInt(p + "dj_filter", djFilterPercent);
        ed.putInt(p + "pad", activePadMode);
        ed.putBoolean(p + "mb_on", multibandEnabled);
        ed.putInt(p + "mb_drive", multibandDrivePercent);
        ed.putInt(p + "de_ess", deEsserPercent);
        ed.putInt(p + "vocal_rem", vocalRemoverPercent);
        ed.putBoolean(p + "harman", harmanTargetEnabled);
        ed.putBoolean(p + "auto_balance", autoBalanceEnabled);
        ed.putInt(p + "sub_harm", subHarmonicPercent);
        ed.putBoolean(p + "iso_loud", equalLoudnessEnabled);
        ed.putBoolean(p + "bass_mono", bassMonoMakerEnabled);
        ed.putInt(p + "trans_atk", transientAttackPercent);
        ed.putString(p + "tp_guard", truePeakGuardMode);
        ed.putBoolean(p + "spec_notch", spectralNotchGuardEnabled);
        ed.putBoolean(p + "ear_fatigue", earFatigueGuardEnabled);
        ed.putInt(p + "quick", activeQuickMode);
        ed.apply();
    }

    public synchronized void switchToSnapshot(int slot) {
        try {
            switchToSnapshotInternal(slot);
        } catch (ClassCastException e) {
            if (BuildConfig.DEBUG) Log.w(TAG, "snapshot prefs have wrong types", e);
        }
    }

    private synchronized void switchToSnapshotInternal(int slot) {
        int normalized = slot == 1 ? 1 : 0;
        if (prefs != null) {
            saveSnapshot(activeSnapshotSlot);
            String targetPrefix = "snap_" + normalized + "_";
            if (!prefs.getBoolean(targetPrefix + "saved", false)) {
                if (normalized == 1) {
                    // Seed Slot B with a rich "Studio Warmth" preset on first switch for instant A/B compare
                    tubeEnabled = true;
                    tubeDrivePercent = 42;
                    tapeWarmthPercent = 35;
                    reverbEnabled = true;
                    reverbRoomPercent = 48;
                    reverbDampPercent = 32;
                    reverbMixPercent = 22;
                    purificationBassBoostDb = Math.max(purificationBassBoostDb, 4.0f);
                    trebleClarityDb = Math.max(trebleClarityDb, 3.5f);
                    stereoWidthPercent = Math.max(stereoWidthPercent, 135);
                }
                saveSnapshot(normalized);
            } else {
                eqEnabled = prefs.getBoolean(targetPrefix + "eq_enabled", true);
                currentPreset = EqPreset.fromKey(prefs.getString(targetPrefix + "preset", currentPreset.getKey()));
                for (int i = 0; i < UI_BAND_COUNT; i++) {
                    uiBandGainsDb[i] = prefs.getFloat(targetPrefix + "band_" + i, uiBandGainsDb[i]);
                    savedCustomBandGainsDb[i] = prefs.getFloat(targetPrefix + "custom_" + i, savedCustomBandGainsDb[i]);
                }
                bassBoostPercent = prefs.getInt(targetPrefix + "bass", bassBoostPercent);
                virtualizerPercent = prefs.getInt(targetPrefix + "virt", virtualizerPercent);
                loudnessPercent = Math.max(LOUDNESS_MIN_PERCENT, Math.min(LOUDNESS_MAX_PERCENT,
                        prefs.getInt(targetPrefix + "loudness", loudnessPercent)));
                balancePercent = prefs.getInt(targetPrefix + "balance", balancePercent);
                spatial8dEnabled = prefs.getBoolean(targetPrefix + "spatial8d", spatial8dEnabled);
                gainLDb = clamp(prefs.getFloat(targetPrefix + "gain_l", gainLDb), -12f, 18f);
                gainRDb = clamp(prefs.getFloat(targetPrefix + "gain_r", gainRDb), -12f, 18f);
                compressorRatio = prefs.getFloat(targetPrefix + "comp_ratio", compressorRatio);
                compressorThresholdDb = prefs.getFloat(targetPrefix + "comp_thresh", compressorThresholdDb);
                noiseGateEnabled = prefs.getBoolean(targetPrefix + "noise_gate", noiseGateEnabled);
                noiseReductionEnabled = prefs.getBoolean(targetPrefix + "noise_red", noiseReductionEnabled);
                purificationBassBoostDb = prefs.getFloat(targetPrefix + "purify_bass", purificationBassBoostDb);
                trebleClarityDb = clamp(prefs.getFloat(targetPrefix + "treble_clarity", trebleClarityDb),
                        TREBLE_CLARITY_MIN_DB, TREBLE_CLARITY_MAX_DB);
                stereoWidthPercent = prefs.getInt(targetPrefix + "stereo_width", stereoWidthPercent);
                limiterCeilingDb = prefs.getFloat(targetPrefix + "limiter", limiterCeilingDb);
                autoGainEnabled = prefs.getBoolean(targetPrefix + "auto_gain", autoGainEnabled);
                hpfHz = prefs.getInt(targetPrefix + "hpf", hpfHz);
                lpfHz = prefs.getInt(targetPrefix + "lpf", lpfHz);
                tubeEnabled = prefs.getBoolean(targetPrefix + "tube_on", tubeEnabled);
                tubeDrivePercent = prefs.getInt(targetPrefix + "tube_drive", tubeDrivePercent);
                tapeWarmthPercent = prefs.getInt(targetPrefix + "tape_warmth", tapeWarmthPercent);
                headphoneCrossfeedEnabled = prefs.getBoolean(targetPrefix + "crossfeed", headphoneCrossfeedEnabled);
                reverbEnabled = prefs.getBoolean(targetPrefix + "reverb_on", reverbEnabled);
                reverbRoomPercent = prefs.getInt(targetPrefix + "reverb_room", reverbRoomPercent);
                reverbDampPercent = prefs.getInt(targetPrefix + "reverb_damp", reverbDampPercent);
                reverbMixPercent = prefs.getInt(targetPrefix + "reverb_mix", reverbMixPercent);
                djFilterPercent = prefs.getInt(targetPrefix + "dj_filter", djFilterPercent);
                activePadMode = prefs.getInt(targetPrefix + "pad", activePadMode);
                multibandEnabled = prefs.getBoolean(targetPrefix + "mb_on", multibandEnabled);
                multibandDrivePercent = prefs.getInt(targetPrefix + "mb_drive", multibandDrivePercent);
                deEsserPercent = prefs.getInt(targetPrefix + "de_ess", deEsserPercent);
                vocalRemoverPercent = prefs.getInt(targetPrefix + "vocal_rem", vocalRemoverPercent);
                harmanTargetEnabled = prefs.getBoolean(targetPrefix + "harman", harmanTargetEnabled);
                autoBalanceEnabled = prefs.getBoolean(targetPrefix + "auto_balance", autoBalanceEnabled);
                subHarmonicPercent = Math.max(0, Math.min(100, prefs.getInt(targetPrefix + "sub_harm", subHarmonicPercent)));
                equalLoudnessEnabled = prefs.getBoolean(targetPrefix + "iso_loud", equalLoudnessEnabled);
                bassMonoMakerEnabled = prefs.getBoolean(targetPrefix + "bass_mono", bassMonoMakerEnabled);
                transientAttackPercent = Math.max(-50, Math.min(100, prefs.getInt(targetPrefix + "trans_atk", transientAttackPercent)));
                truePeakGuardMode = normalizeTruePeakGuardMode(prefs.getString(targetPrefix + "tp_guard", truePeakGuardMode));
                spectralNotchGuardEnabled = prefs.getBoolean(targetPrefix + "spec_notch", spectralNotchGuardEnabled);
                earFatigueGuardEnabled = prefs.getBoolean(targetPrefix + "ear_fatigue", earFatigueGuardEnabled);
                activeQuickMode = Math.max(QUICK_NONE, Math.min(QUICK_CLUB,
                        prefs.getInt(targetPrefix + "quick", activeQuickMode)));
            }
        }
        invalidateQuickBase();
        activeSnapshotSlot = normalized;
        saveState();
        applyEffectsToHardware();
    }

    /**
     * Gain staging is owned by NeonDspAudioProcessor: it measures the true static
     * response of the whole filter chain, applies a compensating preamp BEFORE the
     * boost, restores makeup after dynamics, and enforces the always-on -1dBTP
     * safety ceiling (-1.5dBTP on Bluetooth). The old engine-side estimate here
     * (-0.5 x guessed boost, capped 13.5dB, applied through the channel trims)
     * double-compensated some boosts, missed others entirely (loudness, clarity,
     * width, stem, transient, auto-gain), and still left constant limiter GR at
     * max Bass/Sub/Comp. Channel trims are therefore passed through pure.
     */
    private synchronized void syncDspProcessorParams() {
        dspAudioProcessor.updateParams(
                eqEnabled,
                uiBandGainsDb.clone(),
                bassBoostPercent,
                virtualizerPercent,
                loudnessPercent,
                balancePercent,
                spatial8dEnabled
        );
        dspAudioProcessor.updatePurificationParams(
                clamp(gainLDb, -12f, 18f),
                clamp(gainRDb, -12f, 18f),
                compressorRatio,
                compressorThresholdDb,
                noiseGateEnabled,
                noiseReductionEnabled,
                purificationBassBoostDb,
                trebleClarityDb,
                stereoWidthPercent,
                limiterCeilingDb,
                autoGainEnabled,
                hpfHz,
                lpfHz
        );
        dspAudioProcessor.updateStudioParams(
                masterBypass,
                tubeEnabled,
                tubeDrivePercent,
                tapeWarmthPercent,
                headphoneCrossfeedEnabled,
                reverbEnabled,
                reverbRoomPercent,
                reverbDampPercent,
                reverbMixPercent,
                djFilterPercent,
                activePadMode
        );
        dspAudioProcessor.updateAdvancedMasteringParams(
                multibandEnabled,
                multibandDrivePercent,
                deEsserPercent,
                vocalRemoverPercent,
                harmanTargetEnabled,
                stutterDiv,
                latestLiveBpm
        );
        dspAudioProcessor.updatePurifier4kAndProtection(
                ultraHd4kEnabled,
                antiCrackleEnabled,
                DEVICE_SPEAKER.equals(activeOutputDeviceKey)
        );
        dspAudioProcessor.updateSmartEnhancementsParams(
                nightWhisperEnabled,
                ambientClarityPercent,
                stemVoiceFocusPercent,
                stemInstrumentalPercent,
                stemSubBassPercent
        );
        dspAudioProcessor.setAutoBalanceEnabled(autoBalanceEnabled);
        dspAudioProcessor.updateLoudnessNormalizationParams(
                lufsNormEnabled, lufsNormTargetDb, antiMaskingEnabled);
        dspAudioProcessor.updateProMasteringParams(
                subHarmonicPercent,
                equalLoudnessEnabled,
                latestOutputVolumeScale,
                bassMonoMakerEnabled,
                transientAttackPercent,
                truePeakGuardToInt(truePeakGuardMode),
                spectralNotchGuardEnabled,
                earFatigueGuardEnabled
        );
        pushProAnalyzerDspTelemetry();
    }

    /** Pushes actual normalization/anti-masking state into Pro Analysis. */
    private void pushNormalizationTelemetry() {
        AudioAnalyzer analyzer = proAudioAnalyzer;
        if (analyzer == null) return;
        analyzer.updateNormalizationTelemetry(
                lufsNormEnabled,
                lufsNormTargetDb,
                dspAudioProcessor.getLiveNormalizationGainDb(),
                dspAudioProcessor.getLiveNormalizationMeasuredLufsDb(),
                dspAudioProcessor.isNormalizationFrozen(),
                antiMaskingEnabled,
                dspAudioProcessor.getLiveAntiMaskingGrDb());
    }

    private void pushProAnalyzerDspTelemetry() {
        pushNormalizationTelemetry();
        AudioAnalyzer analyzer = proAudioAnalyzer;
        if (analyzer != null) {
            float liveLimDb = dspAudioProcessor.getLiveLimiterGainReductionDb();
            boolean bassActive = (eqEnabled && bassBoostPercent != 100) || purificationBassBoostDb > 0.1f;
            boolean extraStagesActive = antiCrackleEnabled
                    || ultraHd4kEnabled
                    || autoBalanceEnabled
                    || multibandEnabled
                    || reverbEnabled
                    || headphoneCrossfeedEnabled
                    || tubeEnabled
                    || subHarmonicPercent > 0
                    || bassMonoMakerEnabled
                    || transientAttackPercent != 0
                    || deEsserPercent > 0
                    || vocalRemoverPercent > 0
                    || nightWhisperEnabled
                    || equalLoudnessEnabled
                    || spectralNotchGuardEnabled
                    || earFatigueGuardEnabled
                    || lufsNormEnabled
                    || antiMaskingEnabled
                    || stemVoiceFocusPercent != 100
                    || stemInstrumentalPercent != 100
                    || stemSubBassPercent != 100
                    || Math.abs(gainLDb) > 0.1f
                    || Math.abs(gainRDb) > 0.1f
                    || balancePercent != 0
                    || spatial8dEnabled
                    || virtualizerPercent > 0
                    || loudnessPercent > 0
                    || stereoWidthPercent != 100
                    || noiseGateEnabled
                    || noiseReductionEnabled
                    || autoGainEnabled
                    || compressorRatio > 1.02f
                    || djFilterPercent != 0
                    || activePadMode != NeonDspAudioProcessor.PAD_NONE
                    || harmanTargetEnabled
                    || ambientClarityPercent > 0
                    || stutterDiv > 0;
            analyzer.updateDspTelemetry(
                    masterBypass,
                    eqEnabled,
                    bassActive,
                    tubeEnabled ? tubeDrivePercent : 0,
                    // Tape warmth only exists inside the tube stage
                    // (DSP: localTubeOn && tape > 4); never feed THD a
                    // tape term while the tube is off.
                    (tubeEnabled && tapeWarmthPercent > 4) ? tapeWarmthPercent : 0,
                    liveLimDb,
                    extraStagesActive,
                    liveHardwareOutputKey
            );
        }
    }

    /** Schedules a debounced write of all settings (slider drags no longer cause dozens of disk writes). */
    private void saveState() {
        if (prefs == null) return;
        mainHandler.removeCallbacks(saveRunnable);
        mainHandler.postDelayed(saveRunnable, SAVE_DEBOUNCE_MS);
    }

    /**
     * Writes any pending settings immediately. Call from Activity.onPause()/onStop() and when the
     * playback service is destroyed so the very last tweak is never lost.
     */
    public synchronized void flushState() {
        mainHandler.removeCallbacks(saveRunnable);
        mainHandler.removeCallbacks(saveProfileRunnable);
        saveStateNow();
        saveDeviceProfileNow(activeOutputDeviceKey);
    }

    private synchronized void saveStateNow() {
        if (prefs == null) return;
        SharedPreferences.Editor editor = prefs.edit();
        editor.putBoolean(KEY_EQ_ENABLED, eqEnabled);
        editor.putString(KEY_PRESET, currentPreset.getKey());
        editor.putInt(KEY_BASS_V2_PERCENT, bassBoostPercent);
        editor.putInt(KEY_VIRTUALIZER_PERCENT, virtualizerPercent);
        editor.putInt(KEY_LOUDNESS_PERCENT, loudnessPercent);
        editor.putInt(KEY_BALANCE_PERCENT, balancePercent);
        editor.putBoolean(KEY_SPATIAL_8D, spatial8dEnabled);
        editor.putInt(KEY_CROSSFADE_SEC, crossfadeSeconds);
        editor.putBoolean(KEY_AUTO_DEVICE_EQ, autoDeviceEqEnabled);
        editor.putBoolean(KEY_HAPTIC_BASS, hapticBassEnabled);
        editor.putBoolean(KEY_EDGE_GLOW, edgeGlowEnabled);
        editor.putString(KEY_LAST_DEVICE, activeOutputDeviceKey);
        editor.putBoolean(KEY_SKIP_SILENCE, skipSilenceEnabled);
        editor.putBoolean(KEY_SMOOTH_FADE, smoothFadeEnabled);
        editor.putBoolean(KEY_DYNAMIC_THEME, dynamicThemeEnabled);
        editor.putFloat(KEY_GAIN_L_DB, gainLDb);
        editor.putFloat(KEY_GAIN_R_DB, gainRDb);
        editor.putFloat(KEY_COMP_RATIO, compressorRatio);
        editor.putFloat(KEY_COMP_THRESH_DB, compressorThresholdDb);
        editor.putBoolean(KEY_NOISE_GATE, noiseGateEnabled);
        editor.putBoolean(KEY_NOISE_REDUCTION, noiseReductionEnabled);
        editor.putFloat(KEY_PURIFY_BASS_DB, purificationBassBoostDb);
        editor.putFloat(KEY_TREBLE_CLARITY_DB, trebleClarityDb);
        editor.putInt(KEY_STEREO_WIDTH_PCT, stereoWidthPercent);
        editor.putFloat(KEY_LIMITER_DB, limiterCeilingDb);
        editor.putBoolean(KEY_AUTO_GAIN, autoGainEnabled);
        editor.putInt(KEY_HPF_HZ, hpfHz);
        editor.putInt(KEY_LPF_HZ, lpfHz);
        editor.putBoolean(KEY_ULTRA_HD_4K, ultraHd4kEnabled);
        editor.putBoolean(KEY_ANTI_CRACKLE, antiCrackleEnabled);
        editor.putInt(KEY_QUICK_MODE, activeQuickMode);
        editor.putBoolean(KEY_MASTER_BYPASS, masterBypass);
        editor.putInt(KEY_ACTIVE_SNAPSHOT, activeSnapshotSlot);
        editor.putBoolean(KEY_TUBE_ENABLED, tubeEnabled);
        editor.putInt(KEY_TUBE_DRIVE_PCT, tubeDrivePercent);
        editor.putInt(KEY_TAPE_WARMTH_PCT, tapeWarmthPercent);
        editor.putBoolean(KEY_HEADPHONE_CROSSFEED, headphoneCrossfeedEnabled);
        editor.putBoolean(KEY_REVERB_ENABLED, reverbEnabled);
        editor.putInt(KEY_REVERB_ROOM_PCT, reverbRoomPercent);
        editor.putInt(KEY_REVERB_DAMP_PCT, reverbDampPercent);
        editor.putInt(KEY_REVERB_MIX_PCT, reverbMixPercent);
        editor.putInt(KEY_DJ_FILTER_PCT, djFilterPercent);
        editor.putBoolean(KEY_VINYL_BRAKE, vinylBrakeEnabled);
        editor.putInt(KEY_ACTIVE_PAD_MODE, activePadMode);
        editor.putBoolean(KEY_MULTIBAND_ENABLED, multibandEnabled);
        editor.putInt(KEY_MULTIBAND_DRIVE_PCT, multibandDrivePercent);
        editor.putInt(KEY_DE_ESSER_PCT, deEsserPercent);
        editor.putInt(KEY_VOCAL_REMOVER_PCT, vocalRemoverPercent);
        editor.putBoolean(KEY_HARMAN_TARGET, harmanTargetEnabled);
        editor.putBoolean(KEY_NIGHT_WHISPER, nightWhisperEnabled);
        editor.putBoolean(KEY_BEAT_SYNC_CROSSFADE, beatSyncedCrossfadeEnabled);
        editor.putInt(KEY_AMBIENT_CLARITY_PCT, ambientClarityPercent);
        editor.putInt(KEY_STEM_VOICE_PCT, stemVoiceFocusPercent);
        editor.putInt(KEY_STEM_INST_PCT, stemInstrumentalPercent);
        editor.putInt(KEY_STEM_BASS_PCT, stemSubBassPercent);
        editor.putBoolean(KEY_AUTO_BALANCE, autoBalanceEnabled);
        editor.putInt(KEY_SUB_HARMONIC_PCT, subHarmonicPercent);
        editor.putBoolean(KEY_EQUAL_LOUDNESS, equalLoudnessEnabled);
        editor.putBoolean(KEY_BASS_MONO_MAKER, bassMonoMakerEnabled);
        editor.putInt(KEY_TRANSIENT_ATTACK_PCT, transientAttackPercent);
        editor.putString(KEY_TRUE_PEAK_GUARD_MODE, truePeakGuardMode);
        editor.putBoolean(KEY_SPECTRAL_NOTCH_GUARD, spectralNotchGuardEnabled);
        editor.putBoolean(KEY_EAR_FATIGUE_GUARD, earFatigueGuardEnabled);
        editor.putBoolean(KEY_LUFS_NORM_ENABLED, lufsNormEnabled);
        editor.putFloat(KEY_LUFS_NORM_TARGET_DB, lufsNormTargetDb);
        editor.putBoolean(KEY_ANTI_MASKING_ENABLED, antiMaskingEnabled);
        editor.putBoolean(KEY_HAS_REF_PROFILE, hasRefProfile);
        editor.putBoolean(KEY_REF_MATCH_ENABLED, refMatchEnabled);
        for (int i = 0; i < UI_BAND_COUNT; i++) {
            editor.putFloat(KEY_BAND_PREFIX + i, uiBandGainsDb[i]);
            editor.putFloat(KEY_CUSTOM_BAND_PREFIX + i, savedCustomBandGainsDb[i]);
            editor.putFloat(KEY_REF_PROFILE_PREFIX + i, refProfileBandsDb[i]);
        }
        editor.apply();
    }

    private void applyEffectsToHardware() {
        syncDspProcessorParams();
        // Software NeonDspAudioProcessor runs sample-accurate 64-bit Biquad + Lookahead Limiter inside ExoPlayer
        // and already applies the EQ/bass/virtualizer/loudness knob values.
        // Android vendor Equalizer/BassBoost/Virtualizer/LoudnessEnhancer handles are
        // therefore never attached (shouldUseHardwareFx() is always false):
        // attaching them would double-apply the same controls above the knob
        // values. They are released here so AudioFlinger never carries
        // redundant effects on Bluetooth/AudioTrack sessions.
        boolean hwFxActive = shouldUseHardwareFx();
        if (!hwFxActive) {
            releaseHardwareFxHandlesOnly();
            lastHwFxApplied = false;
            lastHwFxSessionId = currentSessionId;
            return;
        }
        if (currentSessionId > 0) {
            ensureHardwareFxAttached(currentSessionId);
        }
        lastHwFxApplied = true;
        lastHwFxSessionId = currentSessionId;

        if (equalizer != null) {
            try {
                equalizer.setEnabled(hwFxActive);
                if (hwFxActive) {
                    short numHwBands = equalizer.getNumberOfBands();
                    short[] range = equalizer.getBandLevelRange();
                    short minLevel = range[0];
                    short maxLevel = range[1];

                    for (short hwBand = 0; hwBand < numHwBands; hwBand++) {
                        int centerFreqHz = equalizer.getCenterFreq(hwBand) / 1000;
                        float interpolatedDb = interpolateDbForFrequency(centerFreqHz) * 0.25f;
                        float ratio = (interpolatedDb - MIN_GAIN_DB) / (MAX_GAIN_DB - MIN_GAIN_DB);
                        short targetMb = (short) Math.round(minLevel + ratio * (maxLevel - minLevel));
                        targetMb = (short) Math.max(minLevel, Math.min(maxLevel, targetMb));
                        equalizer.setBandLevel(hwBand, targetMb);
                    }
                }
            } catch (Throwable ignored) {}
        }

        if (bassBoost != null) {
            try {
                int hwStrength;
                if (currentPreset == EqPreset.BASS_BOOST && hwFxActive && bassBoostPercent >= 100) {
                    hwStrength = 1000;
                } else if (bassBoostPercent <= 100) {
                    hwStrength = bassBoostPercent * 2;
                } else {
                    hwStrength = Math.min(1000, Math.max(currentPreset.getBassBoostStrength(), (bassBoostPercent - 100) * 10));
                }
                boolean bbOn = hwFxActive && bassBoostPercent > 20 && hwStrength > 0;
                bassBoost.setEnabled(bbOn);
                if (bbOn && bassBoost.getStrengthSupported()) {
                    bassBoost.setStrength((short) Math.max(0, Math.min(1000, hwStrength)));
                }
            } catch (Throwable ignored) {}
        }

        if (virtualizer != null) {
            try {
                boolean virtOn = hwFxActive && virtualizerPercent > 0;
                virtualizer.setEnabled(virtOn);
                if (virtOn && virtualizer.getStrengthSupported()) {
                    virtualizer.setStrength((short) (virtualizerPercent * 10));
                }
            } catch (Throwable ignored) {}
        }

        if (loudnessEnhancer != null) {
            try {
                int bassAutoGain = bassBoostPercent > 120 ? (bassBoostPercent - 120) * 4 : 0;
                int targetMb = loudnessPercent * 12 + bassAutoGain;
                boolean loudOn = hwFxActive && targetMb > 0;
                loudnessEnhancer.setEnabled(loudOn);
                if (loudOn) {
                    loudnessEnhancer.setTargetGain(Math.min(1600, targetMb));
                }
            } catch (Throwable ignored) {}
        }
    }

    private float interpolateDbForFrequency(int freqHz) {
        if (freqHz <= UI_BAND_FREQUENCIES_HZ[0]) return uiBandGainsDb[0];
        if (freqHz >= UI_BAND_FREQUENCIES_HZ[UI_BAND_COUNT - 1]) return uiBandGainsDb[UI_BAND_COUNT - 1];

        for (int i = 0; i < UI_BAND_COUNT - 1; i++) {
            int f1 = UI_BAND_FREQUENCIES_HZ[i];
            int f2 = UI_BAND_FREQUENCIES_HZ[i + 1];
            if (freqHz >= f1 && freqHz <= f2) {
                double logPos = (Math.log(freqHz) - Math.log(f1)) / (Math.log(f2) - Math.log(f1));
                return (float) (uiBandGainsDb[i] + logPos * (uiBandGainsDb[i + 1] - uiBandGainsDb[i]));
            }
        }
        return 0f;
    }

    public synchronized void releaseVisualizer() {
        if (visualizer != null) {
            try {
                visualizer.setEnabled(false);
                visualizer.release();
            } catch (Throwable ignored) {}
            visualizer = null;
        }
        activeCaptureDivisor = -1;
    }

    private void releaseHardwareFxHandlesOnly() {
        if (equalizer != null) {
            try { equalizer.release(); } catch (Throwable ignored) {}
            equalizer = null;
        }
        if (bassBoost != null) {
            try { bassBoost.release(); } catch (Throwable ignored) {}
            bassBoost = null;
        }
        if (virtualizer != null) {
            try { virtualizer.release(); } catch (Throwable ignored) {}
            virtualizer = null;
        }
        if (loudnessEnhancer != null) {
            try { loudnessEnhancer.release(); } catch (Throwable ignored) {}
            loudnessEnhancer = null;
        }
    }

    public synchronized void releaseHardwareFx() {
        flushState();
        releaseVisualizer();
        releaseHardwareFxHandlesOnly();
        currentSessionId = 0;
        lastHwFxApplied = false;
        lastHwFxSessionId = -1;
    }

    /**
     * Full cleanup. Call from the playback service's onDestroy():
     * stops the pump, cancels pending writes, unregisters the device callback and releases native effects.
     */
    public synchronized void shutdown() {
        mainHandler.removeCallbacks(saveRunnable);
        mainHandler.removeCallbacks(saveProfileRunnable);
        releaseHardwareFx(); // also flushes state
        AudioAnalyzer analyzer = proAudioAnalyzer;
        if (analyzer != null) {
            analyzer.release(); // worker + Bluetooth proxy; restartable via ensureStarted()
        }
        // Same restartable pattern: both workers lazily recreate on
        // next use, so shutting them down here only stops idle
        // threads; it cannot break a later playback/UI session.
        audioTapProcessor.shutdownAnalysisExecutor();
        dspAudioProcessor.shutdownCoeffRebuildWorker();
        // UI listeners and the device monitor belong to MainActivity, not to the
        // playback service: keep them (and the render loop) if the UI is still alive.
        if (visualizerListener == null && spectrumFrameListener == null
                && unifiedRenderListener == null) {
            stopUnifiedRenderLoop();
        } else {
            refreshTapCaptureState();
        }
    }
}