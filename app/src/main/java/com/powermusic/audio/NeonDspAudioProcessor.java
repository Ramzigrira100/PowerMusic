package com.powermusic.audio;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.audio.BaseAudioProcessor;
import androidx.media3.common.util.UnstableApi;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Sample-accurate real-time Audio Processing & Purification Suite DSP inside ExoPlayer:
 *  - 10-Band Peaking EQ (-15dB..+15dB)
 *  - Sub-Bass Drive Low-Shelf & Punch (0%..200%)
 *  - Purification Suite HPF (20..250Hz) & LPF (8..22kHz) 2nd-order Butterworth Filters
 *  - Purification Bass Boost Shelf (+0..+12dB) & Treble Clarity High-Shelf (+0..+12dB)
 *  - Noise Gate (smooth hysteresis floor muting) & Noise Reduction (DC blocker + downward expander)
 *  - Dynamic Range Compressor (Threshold -30..0dB, Ratio 1:1..8:1)
 *  - Mid/Side Stereo Width (0%..200%) + 8D Spatial Orbit + L/R Channel Trim Gains
 *  - Adaptive Auto-Gain Loudness Leveler & Brickwall Peak Ceiling Limiter (-12..0dB)
 *
 * Signal path (stereo, in order):
 *   dry -> [stutter] -> DC blocker (always on, output-dependent pole) -> automatic preamp
 *   (compensates the measured static boost of the whole filter chain + predicted post boosts,
 *   applied BEFORE any boost so internal stages never clip) -> serial biquad chain
 *   (10-band EQ, bass shelf, sub warmth, HPF, LPF, purify bass, clarity, DJ, tape, pads,
 *   Harman, 4K, night, ambient, xfade HPF, mud guard, ISO loudness, harsh notch, fatigue shelf;
 *   cumulative low-end stack is capped per output so EQ+Bass+Sub cannot pile up unbounded)
 *   -> LR2 135Hz complementary split (sub-harmonic synth + dynamic sub limiter + auto-balance
 *   on the low band, recombined phase-coherently) -> [tube] -> [vocal remover / stem split]
 *   -> noise gate -> NR expander -> compressor (bass-decoupled sidechain) -> [multiband LR4,
 *   per-band wet gain, no dry/wet comb] -> [de-esser] -> harsh guard -> auto-gain tracking
 *   -> stereo width -> [crossfeed] -> [reverb] -> [8D] -> bass mono-maker LR2 -> 4K exciter
 *   -> transient shaper -> makeup gain (restores loudness after the preamp, adaptively backed
 *   off when limiter gain reduction is sustained) + loudness preamp + manual Gain
 *   (-12..+18dB requested; peak gain soft-saturates at +9dB, excess becomes compressor
 *   density + a GR-aware servo, never peak/clip; see softSaturateManualGainDb)
 *   -> late look-ahead sub-band protection (LR2 135Hz complementary split at final
 *   level; both bands delayed by the same ~5.5ms look-ahead, detector on the
 *   undelayed low band, gain ramped in dB to reach its target exactly as the peak
 *   exits the delay, so excess bass is turned down in the low band only and the
 *   main band is never ducked by bass)
 *   -> look-ahead true-peak limiter, always on while DSP is engaged (safety
 *   ceiling -1.0 dBTP, -1.5 dBTP on Bluetooth for codec overshoot; the user
 *   limiter knob can only lower it further, and anti-crackle off / TP-guard
 *   off can never disable it. MASTER BYPASS is the one exception: it is a
 *   true bit-transparent passthrough — no EQ, dynamics, DC blocker, limiter
 *   or dither — so bypass means exactly the decoded PCM, unprotected; with the
 *   sub-band stage absorbing bass first this broadband stage is a safety net whose
 *   GR stays small on bass-heavy material)
 *   Anti-pumping gain laws (anti-crackle ON, the default): every protection stage
 *   attacks as a dB-linear ramp spread over its look-ahead (rate-capped, no
 *   instantaneous gain steps), then holds (sub 90ms / broadband 80ms, i.e. several
 *   cycles of the lowest protected bass) and releases with a long time constant
 *   AND a hard dB/s cap (sub 7dB/s, broadband 8dB/s, 5dB/s while broadband GR is
 *   deep), so gain cannot bounce back between trap kicks and re-duck the next hit.
 *   Anti-crackle OFF selects faster legacy hold/release and a higher sub share;
 *   the ceiling itself is never defeatable either way.
 *   -> wet/dry engage crossfade -> thin soft-knee brickwall safety net at the same ceiling
 *   (stereo-linked gain, like the look-ahead limiter, so the image never shifts)
 *   -> TPDF dither on integer encode only (float passes through undithered).
 * Internal processing is float end to end (biquads in double); nothing is quantized
 * or hard-clipped between stages. True-peak detection is a 4x polyphase FIR at every
 * quality level (hot samples only); worst-case under-read ~0.3dB at 20kHz, covered by
 * the limiter's 0.51dB ceiling margin. The spectrum tap sits AFTER this processor, so meter/FFT data
 *   already includes the limiter delay; downstream output delay is compensated in
 *   AudioFxEngine.applyRouteProfile (BT 235ms / wired 145ms / speaker 165ms).
 */
@OptIn(markerClass = UnstableApi.class)
public class NeonDspAudioProcessor extends BaseAudioProcessor {

    public static final int BAND_COUNT = 10;
    public static final float[] BAND_FREQS_HZ = {
            31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f
    };

    public static final int PAD_NONE = 0;
    public static final int PAD_BASS_KILL = 1;
    public static final int PAD_VOCAL_FOCUS = 2;
    public static final int PAD_NIGHT_MODE = 3;
    public static final int PAD_LOFI_RADIO = 4;

    public static final int QUALITY_LITE = 0;
    public static final int QUALITY_BALANCED = 1;
    public static final int QUALITY_ULTRA = 2;

    private static final int MAX_CHANNELS = 8;
    private static final float PEAK_Q = 1.35f;
    private static final float BASS_SHELF_HZ = 72.0f;
    private static final float SUB_WARMTH_HZ = 54.0f;
    private static final float PURIFY_BASS_HZ = 68.0f;
    private static final float CLARITY_HIGH_SHELF_HZ = 7200.0f;
    private static final double MB_XOVER_LOW_HZ = 150.0;
    private static final double MB_XOVER_HIGH_HZ = 2500.0;

    public static final int TP_GUARD_AUTO = 0;
    public static final int TP_GUARD_BT_CODEC = 1;
    public static final int TP_GUARD_WIRED_HIFI = 2;
    public static final int TP_GUARD_OFF = 3;

    // Final safety ceiling while DSP is engaged. The user limiter knob and the TP-guard mode may only
    // lower the ceiling below this; nothing (anti-crackle off, guard OFF, limiter knob
    // at 0%) can raise it. Bluetooth gets extra margin because SBC/AAC encoding overshoots.
    // Manual Gain range exposed to the UI/engine. Saved values <= +6dB keep their exact
    // historical meaning; +6..+18 is new range whose peak component soft-saturates.
    // (The processor still accepts -18dB so old snapshots cannot jump louder.)
    public static final float MANUAL_GAIN_MIN_DB = -12.0f;
    public static final float MANUAL_GAIN_MAX_DB = 18.0f;

    public static final float SAFETY_CEILING_DB = -1.0f;
    public static final float SAFETY_CEILING_BT_DB = -1.5f;

    // Bluetooth codec profile (6.2.1). An app cannot add Bluetooth "channels"
    // or force a codec: A2DP purity is set by the negotiated codec
    // (SBC/AAC/aptX/aptX HD/LDAC, or LC3 over LE Audio), its sample rate and
    // bitrate, chosen by the system + headset. What the app CAN do is leave
    // a re-encode overshoot margin matched to that codec. Ceilings below are
    // engineering policy (lossier codec = deeper margin), never above -1.0:
    //   SBC -2.0 | AAC -1.8 | aptX -1.5 | aptX HD -1.2 | LDAC -1.0 |
    //   LC3 -1.2 | unknown Bluetooth -1.5 dBTP.
    public static final int BT_CODEC_UNKNOWN = 0;
    public static final int BT_CODEC_SBC = 1;
    public static final int BT_CODEC_AAC = 2;
    public static final int BT_CODEC_APTX = 3;
    public static final int BT_CODEC_APTX_HD = 4;
    public static final int BT_CODEC_LDAC = 5;
    public static final int BT_CODEC_LC3 = 6;

    /** Safety ceiling for a Bluetooth codec profile; never above -1.0 dBTP. */
    public static float bluetoothCeilingDbForCodec(int codecProfile) {
        switch (codecProfile) {
            case BT_CODEC_SBC: return -2.0f;
            case BT_CODEC_AAC: return -1.8f;
            case BT_CODEC_APTX: return -1.5f;
            case BT_CODEC_APTX_HD: return -1.2f;
            case BT_CODEC_LDAC: return SAFETY_CEILING_DB;
            case BT_CODEC_LC3: return -1.2f;
            default: return SAFETY_CEILING_BT_DB;
        }
    }
    private static final float SAFETY_CEILING_LINEAR = 0.89125094f;   // 10^(-1/20)
    // One shared cap for the pre-compensation trim AND the input-referred
    // threshold shift: the detector sits after the trim, so the two must
    // match exactly or the compressor threshold drifts by the difference.
    // 34dB (not 24) keeps the full headroom trim at extreme EQ/bass
    // settings; lowering the trim instead would push up to 10dB more peak
    // into the makeup/limiter stages.
    private static final float PRE_COMP_MAX_DB = 34.0f;
    // Makeup cap lowered 14 -> 10dB: makeup is applied BEFORE the limiter,
    // so every excess dB here becomes limiter GR 1:1 on hot material.
    private static final float MAKEUP_MAX_DB = 10.0f;
    private static final float SAFETY_CEILING_BT_LINEAR = 0.84139514f; // 10^(-1.5/20)

    // Biquad indices:
    // [0..9]  = 10-band EQ
    // [10]    = Bass Slider Low-Shelf (0..200%)
    // [11]    = Sub Warmth Punch (54Hz)
    // [12]    = Purification HPF (20..250Hz)
    // [13]    = Purification LPF (8k..22kHz)
    // [14]    = Purification Bass Boost Shelf (0..+12dB)
    // [15]    = Purification Treble Clarity High-Shelf (0..+12dB)
    // [16]    = DJ Dual Filter (-100 LPF .. 0 .. +100 HPF)
    // [17]    = Analog Tape Warmth Soft High-Shelf
    // [18]    = Pad Mode Filter A (Bass Kill / Lo-Fi HPF / Vocal Presence)
    // [19]    = Pad Mode Filter B (Lo-Fi LPF)
    // [20..22]= Harman Target Curve
    // [23..24]= 4K Ultra-HD Mud Clean & Crystal Air Shelf
    // [25..26]= Night Whisper Fletcher-Munson Contour
    // [27]    = Ambient Noise Clarity
    // [28]    = Crossfade Sweep HPF
    // [29]    = Dynamic Anti-Mud Guard (~235Hz surgical dip under heavy bass boost)
    // [30..31]= ISO 226 Equal-Loudness Contour Compensation
    // [32]    = Spectral Harshness Auto-Notch (~3.25kHz)
    // [33]    = Ear Fatigue Guard High-Shelf (~5.8kHz)
    private static final int IDX_BASS_SLIDER = BAND_COUNT;
    private static final int IDX_SUB_WARMTH = BAND_COUNT + 1;
    private static final int IDX_HPF = BAND_COUNT + 2;
    private static final int IDX_LPF = BAND_COUNT + 3;
    private static final int IDX_PURIFY_BASS = BAND_COUNT + 4;
    private static final int IDX_TREBLE_CLARITY = BAND_COUNT + 5;
    private static final int IDX_DJ_FILTER = BAND_COUNT + 6;
    private static final int IDX_TAPE_WARMTH = BAND_COUNT + 7;
    private static final int IDX_PAD_A = BAND_COUNT + 8;
    private static final int IDX_PAD_B = BAND_COUNT + 9;
    private static final int IDX_HARMAN_LOW = BAND_COUNT + 10;
    private static final int IDX_HARMAN_MID = BAND_COUNT + 11;
    private static final int IDX_HARMAN_HIGH = BAND_COUNT + 12;
    private static final int IDX_4K_BOX_CLEAN = BAND_COUNT + 13;
    private static final int IDX_4K_AIR_SHELF = BAND_COUNT + 14;
    private static final int IDX_NIGHT_LOW = BAND_COUNT + 15;
    private static final int IDX_NIGHT_HIGH = BAND_COUNT + 16;
    private static final int IDX_AMBIENT_CLARITY = BAND_COUNT + 17;
    private static final int IDX_XFADE_HPF = BAND_COUNT + 18;
    private static final int IDX_BASS_MUD_GUARD = BAND_COUNT + 19;
    private static final int IDX_ISO_LOW = BAND_COUNT + 20;
    private static final int IDX_ISO_HIGH = BAND_COUNT + 21;
    private static final int IDX_HARSH_NOTCH = BAND_COUNT + 22;
    private static final int IDX_FATIGUE_SHELF = BAND_COUNT + 23;
    private static final int FILTER_COUNT = BAND_COUNT + 24;

    // 64-bit IEEE-754 double precision biquad coefficients & states eliminate low-frequency quantization noise
    private final double[] b0 = new double[FILTER_COUNT];
    private final double[] b1 = new double[FILTER_COUNT];
    private final double[] b2 = new double[FILTER_COUNT];
    private final double[] a1 = new double[FILTER_COUNT];
    private final double[] a2 = new double[FILTER_COUNT];
    private final boolean[] filterActive = new boolean[FILTER_COUNT];
    private final int[] activeFilterIndices = new int[FILTER_COUNT];
    private int activeFilterCount = 0;

    // Direct Form II Transposed filter states in 64-bit precision.
    // Flat 1D stereo arrays eliminate 2D pointer dereferences & bounds checks inside the hot audio loop.
    private final double[] z1L = new double[FILTER_COUNT];
    private final double[] z2L = new double[FILTER_COUNT];
    private final double[] z1R = new double[FILTER_COUNT];
    private final double[] z2R = new double[FILTER_COUNT];
    private final double[][] z1 = new double[FILTER_COUNT][MAX_CHANNELS];
    private final double[][] z2 = new double[FILTER_COUNT][MAX_CHANNELS];

    // Pending parameter snapshot (protected by paramLock)
    private final Object paramLock = new Object();
    private final float[] targetGainsDb = new float[BAND_COUNT];
    private boolean eqEnabled = true;
    private int bassPercent = 100;
    private int virtualizerPercent = 45;
    private int loudnessPercent = 10;
    private int balancePercent = 0; // -100..+100
    private boolean spatial8dEnabled = false;

    // Purification Suite parameters
    private float gainLDb = 0.0f;
    private float gainRDb = 0.0f;
    private float compressorRatio = 3.0f;         // 1.0..8.0
    private float compressorThresholdDb = -12.0f; // -30.0..0.0
    private boolean noiseGateEnabled = true;
    private boolean noiseReductionEnabled = true;
    private float purificationBassDb = 3.0f;      // 0..+12 dB
    private float trebleClarityDb = 2.5f;         // 0..+12 dB
    private int stereoWidthPercent = 120;         // 0..200%
    private float limiterCeilingDb = -1.0f;       // -12..0 dB
    private boolean autoGainEnabled = true;
    private int hpfHz = 80;                       // 20..250 Hz
    private int lpfHz = 18000;                    // 8000..22000 Hz

    // Pro Studio Rack parameters (Master Bypass, Tube/Tape, Crossfeed, Reverb, DJ Filter, Pads)
    private boolean masterBypass = false;
    private boolean tubeEnabled = false;
    private int tubeDrivePercent = 35;
    private int tapeWarmthPercent = 25;
    private boolean headphoneCrossfeedEnabled = false;
    private boolean reverbEnabled = false;
    private int reverbRoomPercent = 42;
    private int reverbDampPercent = 35;
    private int reverbMixPercent = 24;
    private int djFilterPercent = 0;              // -100..+100
    private int activePadMode = PAD_NONE;

    // Advanced Mastering & DJ Performance parameters
    private boolean multibandEnabled = false;
    private int multibandDrivePercent = 45;
    private int deEsserPercent = 0;               // 0..100%
    private int vocalRemoverPercent = 0;          // 0..100% (Karaoke w/ Bass Preserve)
    private boolean harmanTargetEnabled = false;
    private int stutterDiv = 0;                   // 0=OFF, 1=1/4, 2=1/8, 3=1/16
    private float stutterBpm = 120.0f;

    // 4K Ultra-HD Purifier & Zero-Crackle Anti-Distortion Protection + Auto-Balance Audio↔Bass Sync
    private boolean ultraHd4kEnabled = true;
    private boolean antiCrackleEnabled = true;
    private boolean speakerOutputMode = true;
    private boolean autoBalanceEnabled = true;

    // Smart Psychoacoustics, Ambient Clarity, Crossfade Sweep & 4-Stem Focus
    private boolean nightWhisperEnabled = false;
    private int ambientClarityPercent = 0;         // 0..100%
    private int stemVoiceFocusPercent = 100;       // 0..150% (100 = natural)
    private int stemInstrumentalPercent = 100;     // 0..150% (100 = natural)
    private int stemSubBassPercent = 100;          // 0..150% (100 = natural)
    private float crossfadeSweepLevel = 0.0f;      // 0..1f smooth DJ out-sweep

    // 5 Pro Sound-Engineering Mastering Features
    private int subHarmonicPercent = 28;           // 0..100%
    private boolean equalLoudnessEnabled = true;   // ISO 226 Contour
    private float outputVolumeScale = 1.0f;        // 0..1f
    private boolean bassMonoMakerEnabled = true;   // <110Hz M/S Bass Mono-Maker
    private int transientAttackPercent = 20;       // -50..100%
    private int truePeakGuardMode = TP_GUARD_AUTO; // TP_GUARD_*
    private boolean spectralNotchGuardEnabled = true;
    private boolean earFatigueGuardEnabled = true;

    // LUFS normalization (6.2.3) + dynamic anti-masking EQ (6.2.3).
    // Volatile params read directly by the audio thread (no coeff rebuild).
    // Normalization default OFF: it deliberately turns hot tracks DOWN to a
    // loudness target, which contradicts this app's max-clean-energy default;
    // it is an opt-in consistency mode. Anti-masking default ON: bounded
    // (<=4dB), only under measured bass-over-voice masking.
    private volatile boolean lufsNormEnabled = false;
    private volatile float lufsNormTargetDb = -14.0f; // -20..-10 LUFS
    private volatile boolean antiMaskingEnabled = true;
    private volatile boolean normResetPending = false;
    private volatile float liveNormGainDb = 0f;
    private volatile float liveNormMeasuredLufsDb = Float.NaN;
    private volatile boolean liveNormFrozen = false;
    private volatile float liveAntiMaskingGrDb = 0f;

    // Adaptive DSP CPU Governor state (LITE / BALANCED / ULTRA)
    private volatile int maxQualityLevel = suggestMaxQuality();
    private volatile int requestedQualityLevel = -1;
    private volatile boolean adaptiveQualityEnabled = true;
    private volatile boolean bluetoothOutputMode = false;
    private volatile int bluetoothCodecProfile = BT_CODEC_UNKNOWN;
    private volatile boolean playbackActive = false;
    private volatile int publicQualityLevel = suggestInitialQuality();
    private volatile float publicCpuLoad = 0f;
    private int qualityLevel = publicQualityLevel;
    private float cpuLoadEma = 0f;
    private int govWarmupFrames = 12000;
    private int govCooldownFrames = 0;
    private int govCalmFrames = 0;

    private volatile boolean coeffsDirty = true;
    private volatile int coeffVersion = 0;
    private volatile int cachedCurveVersion48 = -1;
    private volatile int cachedCurveVersion64 = -1;
    private volatile int cachedCurveSpeakerVersion48 = -1;
    private final float[] cachedCurve48 = new float[48];
    private final float[] cachedCurve64 = new float[64];
    private final float[] cachedCurveSpeaker48 = new float[48];

    // Coefficient rebuild serialization + published snapshot for the response curve.
    // Heavy rebuilds (34 biquads + 128-point response measurement) run on a
    // background worker, never on the audio thread during steady playback:
    // the worker builds an immutable CoeffState and publishes it through
    // pendingCoeffState; the audio thread only swaps that reference at a
    // buffer boundary and copies it into the applied fields below (34*5
    // doubles + scalars, no trig, no lock). Knob ranges and the computed
    // values are identical to the old on-audio-thread rebuild; a change
    // simply takes effect at the first buffer boundary after the worker
    // finishes (sub-millisecond, typically the very next buffer).
    // rebuildLock serializes builds against each other (worker vs the
    // idle-UI synchronous path vs the audio thread's first-buffer /
    // sample-rate-change fallback); the audio thread never takes it in
    // steady state, so it can never block behind a rebuild.
    private final Object rebuildLock = new Object();
    private final Object curveLock = new Object();
    private volatile boolean audioBusy = false;
    private final AtomicReference<CoeffState> pendingCoeffState = new AtomicReference<>();
    private final AtomicBoolean coeffRebuildScheduled = new AtomicBoolean(false);
    private volatile ExecutorService coeffRebuildExecutor;
    private final Object coeffRebuildExecutorLock = new Object();
    // Audio-thread only: sample rate of the last applied CoeffState
    // (0 = nothing applied yet, first buffer builds synchronously).
    private int appliedCoeffSampleRate = 0;
    private final double[] snapB0 = new double[FILTER_COUNT];
    private final double[] snapB1 = new double[FILTER_COUNT];
    private final double[] snapB2 = new double[FILTER_COUNT];
    private final double[] snapA1 = new double[FILTER_COUNT];
    private final double[] snapA2 = new double[FILTER_COUNT];
    private final boolean[] snapActive = new boolean[FILTER_COUNT];
    private boolean snapAnyDsp = false;
    private int snapSampleRate = 44100;

    // Audio-thread active parameters
    private boolean activeEq = true;
    private float stereoWidthMultiplier = 1.0f;
    private float preAmpGain = 1.0f;
    private float leftChannelLinearGain = 1.0f;
    private float rightChannelLinearGain = 1.0f;
    private float preStageHeadroomGain = 1.0f;
    private float postChannelLinearGainL = 1.0f;
    private float postChannelLinearGainR = 1.0f;
    private boolean activeSpatial8d = false;
    private double spatialPhaseRad = 0.0;

    private float activeCompRatio = 3.0f;
    private float activeCompThreshDb = -12.0f;
    private boolean activeNoiseGate = true;
    private boolean activeNoiseReduction = true;
    private float activeLimiterCeilingLinear = SAFETY_CEILING_LINEAR;
    private boolean activeAutoGain = true;
    private boolean activeBypass = false;
    // Automatic gain staging: preCompDb is taken off before the boost chain, makeupDb is put
    // back after dynamics (before the limiter); makeupAdaptDb backs the makeup off slowly
    // while limiter GR is sustained so max settings settle at max *clean* energy.
    private volatile float activePreCompDb = 0f;
    private volatile float activeMakeupDb = 0f;
    private float activeMakeupGain = 1.0f;
    private volatile float makeupAdaptDb = 0f;
    private float makeupAdaptGain = 1.0f;
    private volatile float effectiveCeilingDb = SAFETY_CEILING_DB;
    // Manual Gain staging: request may reach +18dB, but peak gain soft-saturates
    // (see softSaturateManualGainDb); the held-back excess becomes density drive
    // plus a GR-aware servo that releases it only while the limiter is idle
    // (quiet material can still use the full +18 cleanly).
    private volatile float manualGainRequestedDb = 0f;
    private volatile float manualGainEffectiveDb = 0f;
    private float manualGainDensityDb = 0f;
    private volatile float manualServoDb = 0f;
    private float manualServoGain = 1.0f;
    private volatile float liveLimiterGrSmoothDb = 0f;
    private float dcBlockPole = 0.9965f;
    private final float[] rebuildBandsScratch = new float[BAND_COUNT];

    private boolean activeTubeEnabled = false;
    private float activeTubeDrive = 0f;
    private boolean activeCrossfeed = false;
    private boolean activeReverb = false;
    private float activeReverbRoom = 0.78f;
    private float activeReverbDamp = 0.35f;
    private float activeReverbMix = 0.24f;
    private float padMakeupGain = 1.0f;

    private boolean activeMultiband = false;
    private float activeMultibandDrive = 0f;
    private boolean activeDeEsser = false;
    private float activeDeEsserAmount = 0f;
    private boolean activeVocalRemover = false;
    private float activeVocalRemoverAmt = 0f;
    private int activeStutterDiv = 0;
    private int targetStutterFrames = 0;
    private boolean activeUltraHd4k = true;
    private boolean activeAntiCrackle = true;
    private boolean activeSpeakerOutput = true;
    private boolean activeAutoBalance = true;
    private float bassCompensationDb = 0f;
    private boolean activeNightWhisper = false;
    private boolean activeStemMix = false;
    private float activeStemVoice = 1.0f;
    private float activeStemInst = 1.0f;
    private float activeStemBass = 1.0f;

    private boolean activeBassMonoMaker = true;
    private float activeTransientAttack = 0.20f;
    private float activeTruePeakCeilingLinear = 0.97724f;
    private boolean activeSpectralNotchGuard = true;
    private boolean activeEarFatigueGuard = true;

    private boolean anyDspActive = true;
    private volatile int configuredSampleRate = 44100; // read by the coeff worker

    // Real-time dynamics, sub-harmonic bass punch & lookahead limiter state (audio thread)
    private float compEnv = 0f;
    private float targetCompGain = 1.0f;
    private float smoothCompGain = 1.0f;
    // Hard-knee model state g[n]: smoothed applied gain reduction (dB, >=0).
    private float compGrSmoothDb = 0f;
    private float compGrAttackAlpha = 0.99f;  // exp(-1/(tauA*fs)), tauA=2.5ms
    private float compGrReleaseAlpha = 0.999f; // exp(-1/(tauR*fs)), tauR=90ms
    private int compDecimCounter = 0;
    private float gateEnv = 0f;
    private float gateGain = 1.0f;
    private boolean gateIsOpen = true;
    private float nrExpanderGain = 1.0f;
    private float autoGainRms = 0.20f;
    private float autoGainPower = 0.04f;   // EMA of mean-square level (true RMS^2)
    private float kwPowerEma = 0.0f;       // EMA of K-weighted mean-square (per channel mean)
    private float autoGainMultiplier = 1.0f;
    private float targetAutoGainMultiplier = 1.0f;
    private int autoGainDecimCounter = 0;
    private final double[] dcPrevIn = new double[MAX_CHANNELS];
    private final double[] dcPrevOut = new double[MAX_CHANNELS];
    private float compAttackCoeff = 0.01f;
    private float compReleaseCoeff = 0.0005f;
    // Compressor GAIN smoothing (separate from the detector envelope): the old
    // fixed 0.35/sample chase (tau ~0.06ms) turned every decimated target update
    // into a near-instant gain step; time-based taus keep it click/pump-free.
    private float compGainAttackCoeff = 0.01f;
    private float compGainReleaseCoeff = 0.0003f;
    private float gateAttackCoeff = 0.02f;
    private float gateReleaseCoeff = 0.0004f;
    private float autoGainSmoothCoeff = 0.00002f;
    private float totalBassBoostDb = 0f;
    private float dspWetMix = 1.0f;
    private float dspWetStep = 1.0f / 512.0f;
    // Dry delay for the engage crossfade: wet path is delayed by BOTH look-ahead
    // stages (sub protection + broadband limiter = 2*limLookaheadDelay, ~11 ms).
    // Mixing undelayed dry against delayed wet comb-filtered during the fade, so
    // dry is delayed by the same amount. Ring 2048 > max 2*511.
    private final float[] dryDelayL = new float[2048];
    private final float[] dryDelayR = new float[2048];
    private int dryDelayIdx = 0;
    private boolean prevAnyDspActive = false;
    private float limReleaseCoeff = 0.00005f;
    private float limReleaseCoeffLegacy = 0.00015f;
    private float limGrDb = 0f;
    private float hdAirAlpha = 0.48f;
    private float hdAirLpL = 0f;
    private float hdAirLpR = 0f;
    private float prevTubeInL = 0f;
    private float prevTubeInR = 0f;
    private float prevTubeIn2L = 0f;
    private float prevTubeIn2R = 0f;
    private float prevHdHiL = 0f;
    private float prevHdHiR = 0f;
    private float prevHdHi2L = 0f;
    private float prevHdHi2R = 0f;

    // Zero-delay Audio ↔ Bass Sync Auto-Balance state (LR2 phase-locked 135Hz split)
    private final Lr2Split syncSplitL = new Lr2Split();
    private final Lr2Split syncSplitR = new Lr2Split();
    private float autoBalLowEnv = 0f;
    private float autoBalMainEnv = 0f;
    private float autoBalLowGain = 1.0f;
    private float autoBalMainGain = 1.0f;
    private float autoBalAttackCoeff = 0.0010f;
    private float autoBalReleaseCoeff = 0.00010f;
    private float autoBalGainSmoothAlpha = 0.0008f;
    private volatile float liveAutoBalanceDb = 0f;

    // Anti-zipper smoothers, noise-reduction envelope & distortion-free dynamic sub-bass protection
    private float paramSmoothAlpha = 0.0035f;
    private float smoothTotalGainL = 1.0f;
    private float smoothTotalGainR = 1.0f;
    private float smoothPreHeadroom = 1.0f;
    private float smoothStereoWidth = 1.0f;
    private float activeTubeHeadroom = 1.0f;
    private float activeSubHarmonicAmount = 0f;
    private float subHarmOutAlpha = 0.017f;
    private float subHarmDcAlpha = 0.005f;
    private float subHarmOutLpL = 0f, subHarmOutLpR = 0f;
    private float subHarmOutLp2L = 0f, subHarmOutLp2R = 0f;
    private float subHarmDcL = 0f, subHarmDcR = 0f;
    private float subHarmEnv = 0.25f;
    private float subDynEnv = 0f;
    private float subDynGain = 1.0f;
    private float subDynAttackCoeff = 0.017f;
    private float subDynFastAttackCoeff = 0.036f;
    private float subDynEnvReleaseCoeff = 0.00025f;
    private float subDynGainAttackCoeff = 0.004f;
    private float subDynGainFastAttackCoeff = 0.008f;
    private float subDynGainReleaseCoeff = 0.00006f;
    private float subDynReleaseCoeffLegacy = 0.00015f;
    private int subHoldSamples = 3969;
    private int subHoldCounter = 0;
    // Per-sample multiplicative step caps == hard dB/s rate limits on the gain:
    // attack <= 1500dB/s, release <= 7dB/s (anti-pump) / 18dB/s (legacy).
    private float subAttackStepMinFactor = 0.996f;
    private float subReleaseStepMaxFactor = 1.000018f;
    private float subReleaseStepMaxFactorLegacy = 1.000047f;
    private float nrEnv = 0f;
    private float subMeterLpAlpha = 0.017f;
    private float subMeterLpL = 0f, subMeterLpR = 0f;
    private final Lr2Split monoSplitL = new Lr2Split();
    private final Lr2Split monoSplitR = new Lr2Split();
    private float transientFastEnv = 0f, transientSlowEnv = 0f;
    private float transientFastAtkAlpha = 0.04f, transientSlowAtkAlpha = 0.002f, transientRelAlpha = 0.0005f;
    private float harshHiMidLpL = 0f, harshHiMidLpR = 0f, harshEnv = 0f, harshAlpha = 0.25f;
    private float harshGain = 1.0f;

    // Adaptive ~5.5ms mastering lookahead limiter (up to 96kHz) + 24ms peak-hold + 4x On-Demand True-Peak detector
    private static final int LIM_LOOKAHEAD_LEN = 512;
    private final float[] limDelayL = new float[LIM_LOOKAHEAD_LEN];
    private final float[] limDelayR = new float[LIM_LOOKAHEAD_LEN];
    private final float[] limGainRing = new float[LIM_LOOKAHEAD_LEN];
    private int limLookaheadDelay = 256;
    private int limHoldSamples = 3528;
    private int limHoldLegacySamples = 1058;
    private int limHoldCounter = 0;
    private int limDelayIdx = 0;
    private int limMinIdx = 0;
    private float limMinGain = 1.0f;
    private float limWindowGain = 1.0f;
    // Late look-ahead sub-band protection (final level, LR2 135Hz): both bands
    // share the limiter's look-ahead delay so recombination stays phase-coherent
    // (low + inverted-high = all-pass); detector reads the undelayed low band.
    private final Lr2Split protSplitL = new Lr2Split();
    private final Lr2Split protSplitR = new Lr2Split();
    private final float[] protDelayLowL = new float[LIM_LOOKAHEAD_LEN];
    private final float[] protDelayLowR = new float[LIM_LOOKAHEAD_LEN];
    private final float[] protDelayMainL = new float[LIM_LOOKAHEAD_LEN];
    private final float[] protDelayMainR = new float[LIM_LOOKAHEAD_LEN];
    private final float[] protNeedRing = new float[LIM_LOOKAHEAD_LEN];
    // GR alignment rings so the displayed total protection GR sums the exact
    // stage gains that acted on the same output sample (early sub -> late sub
    // -> broadband), despite the two look-ahead delays between them.
    private final float[] subGrRing = new float[LIM_LOOKAHEAD_LEN];
    private final float[] protGrRing = new float[LIM_LOOKAHEAD_LEN];
    private int protDelayIdx = 0;
    private int protMinIdx = 0;
    private float protMinGain = 1.0f;
    private float protEnv = 0f;
    private float protGrDb = 0f;
    private int protHoldCounter = 0;
    private final TruePeak4x[] tpDetectors = {new TruePeak4x(), new TruePeak4x()};
    private int ditherRngState = 0x5A17D391;
    private boolean needNaNReset = false;

    // ITU-R BS.1770-4 K-Weighting filters for psychoacoustically accurate Auto-Gain loudness tracking
    private final Biquad64[] kwShelf = {new Biquad64(), new Biquad64()};
    private final Biquad64[] kwHp = {new Biquad64(), new Biquad64()};
    private volatile float liveKWeightedLufsDb = -48.0f;

    // LUFS normalization estimator (audio thread only, zero allocation):
    // K-weighted power at the pre-limiter point AFTER all user DSP/gain
    // staging but BEFORE the normalization gain itself, so the estimate is
    // feedback-free (the applied gain never enters its own measurement).
    // BS.1770 block structure: 400ms blocks, 100ms hop (4 rotating 100ms
    // sub-blocks), absolute gate -70 LUFS then relative gate -10 LU.
    // This is a GRADUAL estimate, not a file pre-scan: gain starts moving
    // after 4s of gated audio, keeps refining, and FREEZES after 30s of
    // gated audio for the rest of the track (constant gain, no pumping).
    private static final int NORM_MAX_BLOCKS = 12000; // 20 min at 100ms hop
    private static final int NORM_MIN_GATED_BLOCKS = 40;   // 4.0s gated before gain moves
    private static final int NORM_FREEZE_GATED_BLOCKS = 300; // 30.0s gated -> freeze
    private static final float NORM_GAIN_MIN_DB = -15.0f;
    private static final float NORM_GAIN_MAX_DB = 15.0f;
    // Declared inter-sample allowance added to the observed pre-norm sample
    // peak when capping positive gain against the codec ceiling.
    private static final float NORM_TP_ALLOWANCE_DB = 1.0f;
    private final Biquad64[] kwNormShelf = {new Biquad64(), new Biquad64()};
    private final Biquad64[] kwNormHp = {new Biquad64(), new Biquad64()};
    private final float[] normBlockPowers = new float[NORM_MAX_BLOCKS];
    private int normBlockCount = 0;
    private int normAbsGatedBlocks = 0;
    private boolean normFrozen = false;
    private double normSubPowerSum = 0.0; // sum of kwL^2+kwR^2 in current 100ms
    private int normSubFrames = 0;
    private int normSubTargetFrames = 4410;
    private final double[] normSubRingSum = new double[4];
    private final int[] normSubRingFrames = new int[4];
    private int normSubRingIdx = 0;
    private int normSubRingFilled = 0;
    private float normMeasuredLufsDb = Float.NaN;
    private float normDesiredGainDb = 0f;
    private float normGainDbCurrent = 0f;
    private float normGainLinear = 1.0f;
    private float normPeakPreLinear = 0f; // max |sample| pre-norm this track
    private boolean normFastRamp = false; // track-change return to 0dB
    private float normRampAlpha = 0.00003f;      // tau 0.8s, per sample
    private float normRampMaxStepDb = 0.000034f; // 1.5 dB/s slew cap
    private float normFastRampMaxStepDb = 0.00045f; // 20 dB/s on track change

    // Dynamic anti-masking EQ (audio thread only, zero allocation):
    // detector = 1-pole band powers (mean of channels): bass LP 150Hz vs
    // voice band LP3400-LP300 (declared 1-pole edges, -3dB at corners).
    // Law: excess = bassDb - voiceDb; target cut =
    // clamp(0.35*(excess-6dB), 0, 4dB), only while bassDb > -38 dBFS.
    // Upward spread of masking is strongest just above the masker, so the
    // cut is a minimum-phase peaking biquad at 320Hz Q=0.8 (half-gain
    // roughly 200-510Hz: the mud region overlapping voice fundamentals /
    // low harmonics) -- sub-bass and voice presence are untouched.
    // Control rate 128 samples; cut attack tau 40ms, release tau 350ms
    // (no pumping); coefficients recomputed only when the cut moved
    // >=0.02dB, never per sample. Serial stage: no dry/wet comb.
    private static final float ANTI_MASK_MAX_CUT_DB = 4.0f;
    private static final int ANTI_MASK_CTRL_SAMPLES = 128;
    private float amBassLpAlpha = 0.02f;
    private float amVoiceLoAlpha = 0.04f;
    private float amVoiceHiAlpha = 0.38f;
    private float amPowerAlpha = 0.0003f; // tau 70ms power EMA
    private float amAttackAlphaCtrl = 0.065f;
    private float amReleaseAlphaCtrl = 0.0076f;
    private float amBassLpL = 0f, amBassLpR = 0f;
    private float amVoiceLoL = 0f, amVoiceLoR = 0f;
    private float amVoiceHiL = 0f, amVoiceHiR = 0f;
    private float amBassPower = 0f, amVoicePower = 0f;
    private float amCutDb = 0f;
    private float amCoeffCutDb = -1f;
    private int amCtrlCounter = 0;
    private double amB0 = 1, amB1 = 0, amB2 = 0, amA1 = 0, amA2 = 0;
    private double amZ1L = 0, amZ2L = 0, amZ1R = 0, amZ2R = 0;

    // Phase-Coherent 3-Band Linkwitz-Riley (LR4 @ 150Hz & 2500Hz) + All-Pass Compensation
    private final Lr4[] mbLrLp1 = {new Lr4(), new Lr4()};
    private final Lr4[] mbLrHp1 = {new Lr4(), new Lr4()};
    private final Lr4[] mbLrLp2 = {new Lr4(), new Lr4()};
    private final Lr4[] mbLrHp2 = {new Lr4(), new Lr4()};
    private final Lr4[] mbApLp = {new Lr4(), new Lr4()};
    private final Lr4[] mbApHp = {new Lr4(), new Lr4()};
    private final FastCompBand[] mbBandComp = {new FastCompBand(), new FastCompBand(), new FastCompBand()};
    private final FastCompBand mbLiteComp = new FastCompBand();
    private final float[] mbBandL = new float[3];
    private final float[] mbBandR = new float[3];
    private int lastCompDecimation = 4;

    // 3-Band Multiband Crossover + De-Esser + LR2 Vocal-Bass Split state
    private float xoverLowAlpha = 0.03f;
    private float xoverHighAlpha = 0.36f;
    private float deEssHpAlpha = 0.65f;
    private float deEssLpL = 0f, deEssLpR = 0f, deEssEnv = 0f, deEssGain = 1.0f;
    private final Lr2Split vocSplitL = new Lr2Split();
    private final Lr2Split vocSplitR = new Lr2Split();
    private float stemMidHpL = 0f, stemMidHpR = 0f;
    private float stemMidLpL = 0f, stemMidLpR = 0f;

    // Lazy-allocated BPM Beat Repeat / Stutter buffer (0 RAM until Stutter is triggered)
    private float[] stutterBufL = null;
    private float[] stutterBufR = null;
    private int stutterCapFrames = 0;
    private int stutterWritePos = 0;
    private int stutterReadPos = 0;
    private int stutterCapturedFrames = 0;
    private int prevActiveStutterDiv = 0;

    // Binaural Headphone Crossfeed buffers (16-sample ITD delay + 720Hz 1-pole LPF)
    private static final int CROSSFEED_DELAY_LEN = 16;
    private final float[] cfDelayL = new float[CROSSFEED_DELAY_LEN];
    private final float[] cfDelayR = new float[CROSSFEED_DELAY_LEN];
    private int cfDelayIdx = 0;
    private float cfFilterL = 0f;
    private float cfFilterR = 0f;
    private float cfLpfAlpha = 0.09f;

    // Lazy-allocated Schroeder/Freeverb stereo reverb (0 RAM unless Reverb is enabled)
    private static final int[] COMB_LEN_L = {1116, 1188, 1277, 1356};
    private static final int[] COMB_LEN_R = {1139, 1211, 1300, 1379};
    private static final int[] ALLPASS_LEN_L = {556, 441};
    private static final int[] ALLPASS_LEN_R = {579, 464};
    private final float[][] combBufL = new float[4][];
    private final float[][] combBufR = new float[4][];
    private final int[] combIdxL = new int[4];
    private final int[] combIdxR = new int[4];
    private final float[] combFilterL = new float[4];
    private final float[] combFilterR = new float[4];
    private final float[][] allpassBufL = new float[2][];
    private final float[][] allpassBufR = new float[2][];
    private final int[] allpassIdxL = new int[2];
    private final int[] allpassIdxR = new int[2];
    private boolean reverbBuffersInitialized = false;

    // Live telemetry
    private volatile boolean peakWarningLatched = false;
    private volatile boolean limiterEngagedLatched = false;
    private volatile float liveCompReductionDb = 0.0f;
    // Applied compression telemetry (positive dB). Now = smoothed gain actually
    // multiplying samples; Avg = ~1 s EMA of per-buffer mean; Peak = peak-hold.
    private volatile float liveCompGrNowDb = 0.0f;
    private volatile float liveCompGrAvgDb = 0.0f;
    private volatile float liveCompGrPeakDb = 0.0f;
    private volatile float liveCompRatioEst = Float.NaN;
    private volatile float liveSaturationGrDb = Float.NaN;
    private volatile boolean liveDynamicsValid = false;
    private volatile long liveDynamicsUpdatedAtMs = 0L;
    private volatile float liveAutoGainDb = 0.0f;
    private volatile float liveTubeGlow = 0.0f;
    private volatile float liveMbLowGrDb = 0.0f;
    private volatile float liveMbMidGrDb = 0.0f;
    private volatile float liveMbHighGrDb = 0.0f;
    private volatile float liveLimitingDb = 0.0f;
    private volatile float liveBroadbandGrDb = 0.0f;
    private volatile float liveSubProtectionGrDb = 0.0f;
    private volatile float liveSubBassRmsLinear = 0.0f;
    private volatile float liveSubBassPeakDb = -48.0f;
    private volatile float liveAutoGainRms = 0.0f;
    private volatile float liveTruePeakGuardDb = SAFETY_CEILING_DB;
    private volatile float liveSpectralNotchCutDb = 0.0f;
    private volatile float liveFatigueGuardAttenDb = 0.0f;
    // Measured chain input/output RMS (mean channel power, 25 ms power EMA,
    // same integration as the tap's rmsDbfsShort). -90 dBFS = silence/nothing
    // measured yet. IN is the decoded PCM before every stage; OUT is the
    // final sample written. In master-bypass passthrough IN == OUT.
    private double inRmsPowerEma = 0.0;
    private double outRmsPowerEma = 0.0;
    private volatile float liveInputRmsDbfs = -90.0f;
    private volatile float liveOutputRmsDbfs = -90.0f;

    /**
     * One complete, immutable-after-publication set of rebuilt DSP
     * parameters: every field rebuildCoefficientsLocked computes.
     * Built on the coeff worker (or, only when idle/first-buffer, on
     * the calling thread), published via pendingCoeffState, and copied
     * into the applied fields by the audio thread at a buffer boundary,
     * so the audio thread never reads a half-written coefficient set
     * and never does trig. Defaults mirror the applied-field defaults
     * for the few fields the master-bypass branch does not set (they
     * are unused in passthrough and fully rewritten on un-bypass).
     * Deliberately excluded: manualServoDb/makeupAdaptDb and their
     * gains, which the audio loop evolves continuously; the snapshot
     * carries only the servo cap (manualExcessDb) and apply clamps /
     * resets them on the audio thread exactly as the old rebuild did.
     */
    private static final class CoeffState {
        final double[] b0 = new double[FILTER_COUNT];
        final double[] b1 = new double[FILTER_COUNT];
        final double[] b2 = new double[FILTER_COUNT];
        final double[] a1 = new double[FILTER_COUNT];
        final double[] a2 = new double[FILTER_COUNT];
        final boolean[] filterActive = new boolean[FILTER_COUNT];
        final int[] activeFilterIndices = new int[FILTER_COUNT];
        int sampleRate = 44100;
        float manualExcessDb = 0f;
        boolean activeAntiCrackle = false;
        boolean activeAutoBalance = false;
        boolean activeAutoGain = false;
        boolean activeBassMonoMaker = true;
        boolean activeBypass = false;
        float activeCompRatio = 3.0f;
        float activeCompThreshDb = -12.0f;
        boolean activeCrossfeed = false;
        boolean activeDeEsser = false;
        float activeDeEsserAmount = 0f;
        boolean activeEarFatigueGuard = true;
        boolean activeEq = true;
        int activeFilterCount = 0;
        float activeLimiterCeilingLinear = SAFETY_CEILING_LINEAR;
        float activeMakeupDb = 0f;
        float activeMakeupGain = 1.0f;
        boolean activeMultiband = false;
        float activeMultibandDrive = 0f;
        boolean activeNightWhisper = false;
        boolean activeNoiseGate = true;
        boolean activeNoiseReduction = true;
        float activePreCompDb = 0f;
        boolean activeReverb = false;
        float activeReverbDamp = 0.35f;
        float activeReverbMix = 0.24f;
        float activeReverbRoom = 0.78f;
        boolean activeSpatial8d = false;
        boolean activeSpeakerOutput = true;
        boolean activeSpectralNotchGuard = true;
        float activeStemBass = 1.0f;
        float activeStemInst = 1.0f;
        boolean activeStemMix = false;
        float activeStemVoice = 1.0f;
        int activeStutterDiv = 0;
        float activeSubHarmonicAmount = 0f;
        float activeTransientAttack = 0.20f;
        float activeTruePeakCeilingLinear = 0.97724f;
        float activeTubeDrive = 0f;
        boolean activeTubeEnabled = false;
        float activeTubeHeadroom = 1.0f;
        boolean activeUltraHd4k = true;
        boolean activeVocalRemover = false;
        float activeVocalRemoverAmt = 0f;
        boolean anyDspActive = true;
        float bassCompensationDb = 0f;
        float dcBlockPole = 0.9965f;
        float effectiveCeilingDb = SAFETY_CEILING_DB;
        float leftChannelLinearGain = 1.0f;
        float liveFatigueGuardAttenDb = 0f;
        float liveTruePeakGuardDb = SAFETY_CEILING_DB;
        float manualGainDensityDb = 0f;
        float manualGainEffectiveDb = 0f;
        float manualGainRequestedDb = 0f;
        float padMakeupGain = 1.0f;
        float postChannelLinearGainL = 1.0f;
        float postChannelLinearGainR = 1.0f;
        float preAmpGain = 1.0f;
        float preStageHeadroomGain = 1.0f;
        float rightChannelLinearGain = 1.0f;
        float stereoWidthMultiplier = 1.0f;
        int targetStutterFrames = 0;
        float totalBassBoostDb = 0f;
    }

    private static float sanitizeFloat(float v, float min, float max, float fallback) {
        if (!Float.isFinite(v)) return fallback;
        return Math.max(min, Math.min(max, v));
    }

    public void updateParams(
            boolean enabled,
            float[] bandGainsDb,
            int bassPercent,
            int virtualizerPercent,
            int loudnessPercent) {
        updateParams(enabled, bandGainsDb, bassPercent, virtualizerPercent, loudnessPercent,
                this.balancePercent, this.spatial8dEnabled);
    }

    public void updateParams(
            boolean enabled,
            float[] bandGainsDb,
            int bassPercent,
            int virtualizerPercent,
            int loudnessPercent,
            int balancePercent,
            boolean spatial8dEnabled) {
        synchronized (paramLock) {
            this.eqEnabled = enabled;
            if (bandGainsDb != null) {
                int len = Math.min(BAND_COUNT, bandGainsDb.length);
                for (int i = 0; i < len; i++) {
                    this.targetGainsDb[i] = sanitizeFloat(bandGainsDb[i], -15f, 15f, 0f);
                }
            }
            this.bassPercent = Math.max(0, Math.min(200, bassPercent));
            this.virtualizerPercent = Math.max(0, Math.min(100, virtualizerPercent));
            this.loudnessPercent = Math.max(0, Math.min(100, loudnessPercent));
            this.balancePercent = Math.max(-100, Math.min(100, balancePercent));
            this.spatial8dEnabled = spatial8dEnabled;
            markCoeffsDirty();
        }
    }

    public void updatePurificationParams(
            float gainLDb,
            float gainRDb,
            float compressorRatio,
            float compressorThresholdDb,
            boolean noiseGateEnabled,
            boolean noiseReductionEnabled,
            float purificationBassDb,
            float trebleClarityDb,
            int stereoWidthPercent,
            float limiterCeilingDb,
            boolean autoGainEnabled,
            int hpfHz,
            int lpfHz) {
        synchronized (paramLock) {
            this.gainLDb = sanitizeFloat(gainLDb, -18f, 18f, 0f);
            this.gainRDb = sanitizeFloat(gainRDb, -18f, 18f, 0f);
            this.compressorRatio = sanitizeFloat(compressorRatio, 1f, 8f, 3.0f);
            this.compressorThresholdDb = sanitizeFloat(compressorThresholdDb, -30f, 0f, -12f);
            this.noiseGateEnabled = noiseGateEnabled;
            this.noiseReductionEnabled = noiseReductionEnabled;
            this.purificationBassDb = sanitizeFloat(purificationBassDb, 0f, 12f, 3.0f);
            this.trebleClarityDb = sanitizeFloat(trebleClarityDb, 0f, 12f, 2.5f);
            this.stereoWidthPercent = Math.max(0, Math.min(200, stereoWidthPercent));
            this.limiterCeilingDb = sanitizeFloat(limiterCeilingDb, -12f, 0f, -1.0f);
            this.autoGainEnabled = autoGainEnabled;
            this.hpfHz = Math.max(20, Math.min(250, hpfHz));
            this.lpfHz = Math.max(8000, Math.min(22000, lpfHz));
            markCoeffsDirty();
        }
    }

    public void updateStudioParams(
            boolean masterBypass,
            boolean tubeEnabled,
            int tubeDrivePercent,
            int tapeWarmthPercent,
            boolean headphoneCrossfeedEnabled,
            boolean reverbEnabled,
            int reverbRoomPercent,
            int reverbDampPercent,
            int reverbMixPercent,
            int djFilterPercent,
            int activePadMode) {
        synchronized (paramLock) {
            this.masterBypass = masterBypass;
            this.tubeEnabled = tubeEnabled;
            this.tubeDrivePercent = Math.max(0, Math.min(100, tubeDrivePercent));
            this.tapeWarmthPercent = Math.max(0, Math.min(100, tapeWarmthPercent));
            this.headphoneCrossfeedEnabled = headphoneCrossfeedEnabled;
            this.reverbEnabled = reverbEnabled;
            this.reverbRoomPercent = Math.max(0, Math.min(100, reverbRoomPercent));
            this.reverbDampPercent = Math.max(0, Math.min(100, reverbDampPercent));
            this.reverbMixPercent = Math.max(0, Math.min(100, reverbMixPercent));
            this.djFilterPercent = Math.max(-100, Math.min(100, djFilterPercent));
            this.activePadMode = Math.max(PAD_NONE, Math.min(PAD_LOFI_RADIO, activePadMode));
            markCoeffsDirty();
        }
    }

    public void updateAdvancedMasteringParams(
            boolean multibandEnabled,
            int multibandDrivePercent,
            int deEsserPercent,
            int vocalRemoverPercent,
            boolean harmanTargetEnabled,
            int stutterDiv,
            float stutterBpm) {
        synchronized (paramLock) {
            this.multibandEnabled = multibandEnabled;
            this.multibandDrivePercent = Math.max(0, Math.min(100, multibandDrivePercent));
            this.deEsserPercent = Math.max(0, Math.min(100, deEsserPercent));
            this.vocalRemoverPercent = Math.max(0, Math.min(100, vocalRemoverPercent));
            this.harmanTargetEnabled = harmanTargetEnabled;
            this.stutterDiv = Math.max(0, Math.min(3, stutterDiv));
            this.stutterBpm = sanitizeFloat(stutterBpm, 60f, 190f, 120f);
            markCoeffsDirty();
        }
    }

    public void updateStutterBpm(float stutterBpm) {
        float clamped = sanitizeFloat(stutterBpm, 60f, 190f, 120f);
        synchronized (paramLock) {
            if (Math.abs(this.stutterBpm - clamped) >= 0.4f) {
                this.stutterBpm = clamped;
                markCoeffsDirty();
            }
        }
    }

    public void updatePurifier4kAndProtection(
            boolean ultraHd4kEnabled,
            boolean antiCrackleEnabled,
            boolean speakerOutputMode) {
        synchronized (paramLock) {
            this.ultraHd4kEnabled = ultraHd4kEnabled;
            this.antiCrackleEnabled = antiCrackleEnabled;
            this.speakerOutputMode = speakerOutputMode;
            markCoeffsDirty();
        }
    }

    public void setAutoBalanceEnabled(boolean enabled) {
        synchronized (paramLock) {
            this.autoBalanceEnabled = enabled;
            markCoeffsDirty();
        }
    }

    public boolean isAutoBalanceEnabled() {
        return autoBalanceEnabled;
    }

    public float getLiveAutoBalanceDb() {
        return liveAutoBalanceDb;
    }

    public static int suggestInitialQuality() {
        int cores = Runtime.getRuntime().availableProcessors();
        // Start safely at BALANCED even on 8-core devices so Bluetooth/audio render never stutters;
        // governor can promote to ULTRA only when sustained DSP CPU load is very low.
        return cores <= 4 ? QUALITY_LITE : QUALITY_BALANCED;
    }

    public static int suggestMaxQuality() {
        int cores = Runtime.getRuntime().availableProcessors();
        return cores <= 4 ? QUALITY_LITE : (cores <= 6 ? QUALITY_BALANCED : QUALITY_ULTRA);
    }

    public void setMaxQualityLevel(int level) {
        int clamped = Math.max(QUALITY_LITE, Math.min(QUALITY_ULTRA, level));
        maxQualityLevel = clamped;
        int effMax = bluetoothOutputMode ? Math.min(clamped, QUALITY_BALANCED) : clamped;
        if (qualityLevel > effMax) {
            requestedQualityLevel = effMax;
        }
    }

    public void setBluetoothOutputMode(boolean bluetooth) {
        if (this.bluetoothOutputMode != bluetooth) {
            this.bluetoothOutputMode = bluetooth;
            // Ceiling (-1.5dBTP BT), low-stack cap and HPF floor depend on the route;
            // without this the old route's protection stayed active until the next
            // unrelated parameter change.
            markCoeffsDirty();
        }
        if (bluetooth && qualityLevel > QUALITY_BALANCED) {
            requestedQualityLevel = QUALITY_BALANCED;
        }
    }

    /** Negotiated Bluetooth codec (BT_CODEC_*), detected by the analyzer;
     *  UNKNOWN keeps the conservative -1.5 dBTP Bluetooth ceiling. */
    public void setBluetoothCodecProfile(int codecProfile) {
        int clamped = Math.max(BT_CODEC_UNKNOWN, Math.min(BT_CODEC_LC3, codecProfile));
        if (this.bluetoothCodecProfile != clamped) {
            this.bluetoothCodecProfile = clamped;
            markCoeffsDirty();
        }
    }

    public int getBluetoothCodecProfile() {
        return bluetoothCodecProfile;
    }

    /** Route safety ceiling: wired/speaker -1.0; Bluetooth per codec profile. */
    private float routeSafetyCeilingDb() {
        return bluetoothOutputMode
                ? bluetoothCeilingDbForCodec(bluetoothCodecProfile)
                : SAFETY_CEILING_DB;
    }

    public void setPlaybackActive(boolean active) {
        this.playbackActive = active;
    }

    public void setAdaptiveQualityEnabled(boolean enabled) {
        adaptiveQualityEnabled = enabled;
    }

    public int getCurrentQualityLevel() {
        return publicQualityLevel;
    }

    public float getCpuLoad() {
        return publicCpuLoad;
    }

    public float getLiveKWeightedLufsDb() {
        return liveKWeightedLufsDb;
    }

    public void updateSmartEnhancementsParams(
            boolean nightWhisperEnabled,
            int ambientClarityPercent,
            int stemVoiceFocusPercent,
            int stemInstrumentalPercent,
            int stemSubBassPercent) {
        synchronized (paramLock) {
            this.nightWhisperEnabled = nightWhisperEnabled;
            this.ambientClarityPercent = Math.max(0, Math.min(100, ambientClarityPercent));
            this.stemVoiceFocusPercent = Math.max(0, Math.min(150, stemVoiceFocusPercent));
            this.stemInstrumentalPercent = Math.max(0, Math.min(150, stemInstrumentalPercent));
            this.stemSubBassPercent = Math.max(0, Math.min(150, stemSubBassPercent));
            markCoeffsDirty();
        }
    }

    public void updateProMasteringParams(
            int subHarmonicPercent,
            boolean equalLoudnessEnabled,
            float outputVolumeScale,
            boolean bassMonoMakerEnabled,
            int transientAttackPercent,
            int truePeakGuardMode,
            boolean spectralNotchGuardEnabled,
            boolean earFatigueGuardEnabled) {
        synchronized (paramLock) {
            this.subHarmonicPercent = Math.max(0, Math.min(100, subHarmonicPercent));
            this.equalLoudnessEnabled = equalLoudnessEnabled;
            this.outputVolumeScale = sanitizeFloat(outputVolumeScale, 0f, 1f, 1.0f);
            this.bassMonoMakerEnabled = bassMonoMakerEnabled;
            this.transientAttackPercent = Math.max(-50, Math.min(100, transientAttackPercent));
            this.truePeakGuardMode = Math.max(TP_GUARD_AUTO, Math.min(TP_GUARD_OFF, truePeakGuardMode));
            this.spectralNotchGuardEnabled = spectralNotchGuardEnabled;
            this.earFatigueGuardEnabled = earFatigueGuardEnabled;
            markCoeffsDirty();
        }
    }

    public void setOutputVolumeScale(float volumeScale) {
        float clamped = sanitizeFloat(volumeScale, 0f, 1f, 1.0f);
        synchronized (paramLock) {
            if (Math.abs(this.outputVolumeScale - clamped) >= 0.02f) {
                this.outputVolumeScale = clamped;
                if (this.equalLoudnessEnabled) {
                    markCoeffsDirty();
                }
            }
        }
    }

    public void setCrossfadeSweepLevel(float sweepLevel) {
        float clamped = sanitizeFloat(sweepLevel, 0f, 1f, 0f);
        synchronized (paramLock) {
            if (Math.abs(this.crossfadeSweepLevel - clamped) >= 0.015f) {
                this.crossfadeSweepLevel = clamped;
                markCoeffsDirty();
            }
        }
    }

    public boolean consumePeakWarning() {
        boolean triggered = peakWarningLatched;
        peakWarningLatched = false;
        return triggered;
    }

    public boolean consumeLimiterEngaged() {
        boolean engaged = limiterEngagedLatched;
        limiterEngagedLatched = false;
        return engaged;
    }

    public float getLiveCompReductionDb() {
        return liveCompReductionDb;
    }
    public float getLiveCompGrNowDb() { return liveCompGrNowDb; }
    public float getLiveCompGrAvgDb() { return liveCompGrAvgDb; }
    public float getLiveCompGrPeakDb() { return liveCompGrPeakDb; }
    /** Effective ratio derived from detector overshoot vs target GR; NaN when unmeasurable. */
    public float getLiveCompRatioEst() { return liveCompRatioEst; }
    /** Tube saturation peak/RMS compression measured across the stage; NaN when off/too quiet. */
    public float getLiveSaturationGrDb() { return liveSaturationGrDb; }
    public boolean isLiveDynamicsValid() { return liveDynamicsValid && System.currentTimeMillis() - liveDynamicsUpdatedAtMs < 1500L; }
    public long getLiveDynamicsUpdatedAtMs() { return liveDynamicsUpdatedAtMs; }

    /** Measured RMS of the decoded PCM entering the DSP chain, dBFS. */
    public float getLiveInputRmsDbfs() {
        return liveInputRmsDbfs;
    }

    /** Measured RMS of the final PCM leaving the DSP chain, dBFS. */
    public float getLiveOutputRmsDbfs() {
        return liveOutputRmsDbfs;
    }

    /** Audio-thread only: fold one buffer's input/output mean powers into
     *  the 25 ms EMA and publish dBFS. countedSamples = frames * channels. */
    private void publishInOutRms(double inSqSum, double outSqSum, long countedSamples, long frames) {
        if (countedSamples <= 0 || frames <= 0) return;
        double dtSec = frames / (double) Math.max(8000, configuredSampleRate);
        double alpha = 1.0 - Math.exp(-Math.min(1.0, dtSec) / 0.025);
        inRmsPowerEma += (inSqSum / countedSamples - inRmsPowerEma) * alpha;
        outRmsPowerEma += (outSqSum / countedSamples - outRmsPowerEma) * alpha;
        liveInputRmsDbfs = inRmsPowerEma > 1e-12
                ? (float) Math.max(-90.0, 10.0 * Math.log10(inRmsPowerEma)) : -90.0f;
        liveOutputRmsDbfs = outRmsPowerEma > 1e-12
                ? (float) Math.max(-90.0, 10.0 * Math.log10(outRmsPowerEma)) : -90.0f;
    }

    public float getLiveLimitingDb() {
        return liveLimitingDb;
    }

    /** Effective final ceiling actually enforced (user knob clamped by the safety ceiling). */
    public float getEffectiveCeilingDb() {
        return effectiveCeilingDb;
    }

    /** Automatic preamp compensation currently taken off before the boost chain, in dB (>= 0). */
    public float getLivePreampCompDb() {
        return activePreCompDb;
    }

    /** Makeup gain currently restored after dynamics, including adaptive back-off, in dB. */
    public float getLiveMakeupDb() {
        return activeMakeupDb + makeupAdaptDb;
    }

    /**
     * Total protection gain reduction, positive dB (>= 0): peak-hold (18dB/s
     * decay) of the exact sum of the protection stage GRs that acted on each
     * output sample -- early sub-band limiter + late look-ahead sub-band stage
     * + broadband look-ahead limiter + linked brickwall -- time-aligned through
     * the look-ahead delays. This is the honest "ANTI-CRACKLE PROTECT" number:
     * when the sub-band stages absorb the bass, their GR is included instead of
     * the display collapsing to the small broadband remainder. It deliberately
     * excludes user dynamics (compressor/multiband/auto-balance/gate), which
     * have their own readouts, and static gain staging (preamp/makeup/servo),
     * reported via getLiveAutoHeadroomDb. Zero in master bypass (true
     * passthrough, no limiter); never extrapolated beyond the ceiling.
     */
    public float getLiveLimiterGainReductionDb() {
        return liveLimitingDb;
    }

    /** Broadband final limiter + brickwall GR only (peak-hold, positive dB). */
    public float getLiveBroadbandLimiterGrDb() {
        return liveBroadbandGrDb;
    }

    /** Sub-band protection GR only (early + late stages, peak-hold, positive dB). */
    public float getLiveSubProtectionGrDb() {
        return liveSubProtectionGrDb;
    }

    /** Time-smoothed total protection GR (positive dB, ~120ms EMA) for a stable meter needle. */
    public float getLiveLimiterGainReductionSmoothDb() {
        return liveLimiterGrSmoothDb;
    }

    /**
     * Total automatic headroom currently applied, positive dB: preamp compensation
     * before the boost chain + makeup back-off + manual Gain held back by the
     * soft-saturation/servo. (Makeup restored after dynamics is reported separately
     * by getLiveMakeupDb and is not subtracted here.) Display as e.g. "AUTO -X.X dB".
     */
    public float getLiveAutoHeadroomDb() {
        return activePreCompDb + Math.max(0f, -makeupAdaptDb) + getLiveManualGainHeldBackDb();
    }

    /** Manual Gain the user asked for (max of L/R), dB, range -18..+18. */
    public float getLiveManualGainRequestedDb() {
        return manualGainRequestedDb;
    }

    /** Manual peak Gain actually applied now (soft-saturated + servo), dB. */
    public float getLiveManualGainEffectiveDb() {
        return manualGainEffectiveDb + manualServoDb;
    }

    /** Requested manual Gain currently held back for purity, positive dB (>= 0). */
    public float getLiveManualGainHeldBackDb() {
        return Math.max(0f, manualGainRequestedDb - manualGainEffectiveDb - manualServoDb);
    }

    /**
     * Fixed DSP latency of the stereo path: two cascaded look-ahead delay lines
     * (late sub-band protection + broadband limiter, ~5.5ms each: 243 samples
     * @44.1kHz, 264 @48kHz, capped 511 per line, ~11ms total). All other stages
     * are minimum-phase IIR / complementary splits with no bulk delay, so bass
     * and main stay sample-aligned; this delay applies to the whole signal
     * equally. The spectrum tap is downstream of this processor, so visual sync
     * must NOT add it again on top of the route output delay (BT 235ms / wired
     * 145ms / speaker 165ms).
     */
    public int getDspLatencySamples() {
        return limLookaheadDelay * 2;
    }

    public float getDspLatencyMs() {
        return limLookaheadDelay * 2000.0f / Math.max(8000, configuredSampleRate);
    }

    public float getLiveAutoGainDb() {
        return liveAutoGainDb;
    }

    public float getLiveTubeGlow() {
        return liveTubeGlow;
    }

    public float getLiveMbLowGrDb() {
        return liveMbLowGrDb;
    }

    public float getLiveMbMidGrDb() {
        return liveMbMidGrDb;
    }

    public float getLiveMbHighGrDb() {
        return liveMbHighGrDb;
    }

    public float getLiveSubBassRmsLinear() {
        return liveSubBassRmsLinear;
    }

    public float getLiveSubBassPeakDb() {
        return liveSubBassPeakDb;
    }

    public float getAutoGainRms() {
        return playbackActive ? liveAutoGainRms : 0f;
    }

    public boolean isNoiseGateCurrentlyOpen() {
        return gateIsOpen;
    }

    public float getLiveTruePeakGuardDb() {
        return liveTruePeakGuardDb;
    }

    public float getLiveSpectralNotchCutDb() {
        return liveSpectralNotchCutDb;
    }

    public float getLiveFatigueGuardAttenDb() {
        return liveFatigueGuardAttenDb;
    }

    /**
     * LUFS normalization + anti-masking settings (6.2.3). Target is clamped
     * to -20..-10 LUFS. Enabling normalization (re)starts the gradual gated
     * estimate from the current position; disabling ramps the gain back to
     * 0dB at the normal slew cap. Anti-masking disabling releases its cut
     * with the normal 350ms release.
     */
    public void updateLoudnessNormalizationParams(
            boolean normalizationEnabled, float targetLufs, boolean antiMaskingEnabled) {
        float clampedTarget = sanitizeFloat(targetLufs, -20.0f, -10.0f, -14.0f);
        if (normalizationEnabled && !this.lufsNormEnabled) {
            normResetPending = true;
        }
        this.lufsNormTargetDb = clampedTarget;
        this.lufsNormEnabled = normalizationEnabled;
        this.antiMaskingEnabled = antiMaskingEnabled;
    }

    public boolean isLufsNormalizationEnabled() {
        return lufsNormEnabled;
    }

    public float getLufsNormalizationTargetDb() {
        return lufsNormTargetDb;
    }

    public boolean isAntiMaskingEnabled() {
        return antiMaskingEnabled;
    }

    /** Track transition: reset the normalization estimate; gain returns to
     *  0dB with a fast (20dB/s) clickless ramp, then re-measures. Seek
     *  (onFlush) deliberately does NOT reset it. */
    public void notifyTrackChangedForNormalization() {
        normResetPending = true;
    }

    /** Normalization gain actually applied right now, dB (ramped value). */
    public float getLiveNormalizationGainDb() {
        return liveNormGainDb;
    }

    /** Gated integrated LUFS estimate pre-norm-gain/pre-limiter, or NaN
     *  until >=1s of gated audio has been measured this track. */
    public float getLiveNormalizationMeasuredLufsDb() {
        return liveNormMeasuredLufsDb;
    }

    public boolean isNormalizationFrozen() {
        return liveNormFrozen;
    }

    /** Anti-masking cut actually applied right now, positive dB, cap 4. */
    public float getLiveAntiMaskingGrDb() {
        return liveAntiMaskingGrDb;
    }

    /** Audio-thread: apply a pending estimator reset (track change / enable). */
    private void consumeNormResetIfPending() {
        if (!normResetPending) return;
        normResetPending = false;
        normBlockCount = 0;
        normAbsGatedBlocks = 0;
        normFrozen = false;
        normSubPowerSum = 0.0;
        normSubFrames = 0;
        normSubRingIdx = 0;
        normSubRingFilled = 0;
        normMeasuredLufsDb = Float.NaN;
        normDesiredGainDb = 0f;
        normPeakPreLinear = 0f;
        normFastRamp = true;
        liveNormMeasuredLufsDb = Float.NaN;
        liveNormFrozen = false;
        for (Biquad64 b : kwNormShelf) b.reset();
        for (Biquad64 b : kwNormHp) b.reset();
    }

    /**
     * Audio-thread, once per buffer: desired constant gain from the gated
     * estimate. Positive gain is capped so the EXPECTED true peak
     * (observed pre-norm sample peak this track + 1.0dB declared
     * inter-sample allowance) does not exceed the effective codec ceiling
     * (AAC -1.8dBTP on the user's headset); a later louder peak can only
     * tighten this cap, and the look-ahead limiter remains the guarantee.
     */
    private void updateNormDesiredGain() {
        if (!lufsNormEnabled || activeBypass
                || normAbsGatedBlocks < NORM_MIN_GATED_BLOCKS
                || Float.isNaN(normMeasuredLufsDb)) {
            normDesiredGainDb = 0f;
            return;
        }
        float desired = lufsNormTargetDb - normMeasuredLufsDb;
        if (desired > 0f && normPeakPreLinear > 1e-6f) {
            float peakDb = 20.0f * fastLog10(normPeakPreLinear);
            float capDb = effectiveCeilingDb - NORM_TP_ALLOWANCE_DB - peakDb;
            if (desired > capDb) desired = capDb;
        }
        normDesiredGainDb = Math.max(NORM_GAIN_MIN_DB,
                Math.min(NORM_GAIN_MAX_DB, desired));
    }

    /** Audio-thread: one 100ms sub-block finished; form the 400ms block. */
    private void onNormSubBlockComplete() {
        normSubRingSum[normSubRingIdx] = normSubPowerSum;
        normSubRingFrames[normSubRingIdx] = normSubFrames;
        normSubRingIdx = (normSubRingIdx + 1) & 3;
        if (normSubRingFilled < 4) normSubRingFilled++;
        normSubPowerSum = 0.0;
        normSubFrames = 0;
        if (normSubRingFilled < 4 || normFrozen) return;
        double sum = 0.0;
        int frames = 0;
        for (int i = 0; i < 4; i++) {
            sum += normSubRingSum[i];
            frames += normSubRingFrames[i];
        }
        if (frames <= 0) return;
        // Channel-sum mean square (BS.1770 G_L=G_R=1), like the analyzer.
        float blockPower = (float) (sum / frames);
        if (normBlockCount < NORM_MAX_BLOCKS) {
            normBlockPowers[normBlockCount++] = blockPower;
        }
        // Absolute gate -70 LUFS: power threshold 10^((-70+0.691)/10).
        if (blockPower >= 1.173e-7f) {
            normAbsGatedBlocks++;
        }
        // Dual-stage gated integrated over stored blocks (<=12000, every
        // 100ms: trivial, and never per sample).
        double absThresh = 1.173e-7;
        double absSum = 0.0;
        int absCount = 0;
        for (int i = 0; i < normBlockCount; i++) {
            float p = normBlockPowers[i];
            if (p >= absThresh) {
                absSum += p;
                absCount++;
            }
        }
        if (absCount > 0) {
            double absMean = absSum / absCount;
            double relThresh = absMean * 0.1; // -10 LU relative gate
            double relSum = 0.0;
            int relCount = 0;
            for (int i = 0; i < normBlockCount; i++) {
                float p = normBlockPowers[i];
                if (p >= relThresh) {
                    relSum += p;
                    relCount++;
                }
            }
            double mean = relCount > 0 ? relSum / relCount : absMean;
            normMeasuredLufsDb = (float) Math.max(-70.0, Math.min(12.0,
                    -0.691 + 10.0 * Math.log10(Math.max(1e-12, mean))));
            if (normAbsGatedBlocks >= 10) {
                liveNormMeasuredLufsDb = normMeasuredLufsDb;
            }
        }
        if (normAbsGatedBlocks >= NORM_FREEZE_GATED_BLOCKS
                || normBlockCount >= NORM_MAX_BLOCKS) {
            normFrozen = true;
            liveNormFrozen = true;
        }
    }

    /** Audio-thread control tick (every 128 samples): anti-masking law. */
    private void updateAntiMaskingControl() {
        float targetCut = 0f;
        if (antiMaskingEnabled && !activeBypass) {
            float bassDb = 10.0f * fastLog10(Math.max(1e-12f, amBassPower));
            float voiceDb = 10.0f * fastLog10(Math.max(1e-12f, amVoicePower));
            if (bassDb > -38.0f) {
                float excessDb = bassDb - voiceDb;
                targetCut = Math.max(0f, Math.min(ANTI_MASK_MAX_CUT_DB,
                        0.35f * (excessDb - 6.0f)));
            }
        }
        float alpha = targetCut > amCutDb ? amAttackAlphaCtrl : amReleaseAlphaCtrl;
        amCutDb += (targetCut - amCutDb) * alpha;
        if (amCutDb < 0.001f && targetCut == 0f) amCutDb = 0f;
        if (Math.abs(amCutDb - amCoeffCutDb) >= 0.02f) {
            amCoeffCutDb = amCutDb;
            // RBJ peaking, 320Hz, Q=0.8, gain = -cut (minimum phase).
            int sr = Math.max(8000, configuredSampleRate);
            double aAmp = Math.pow(10.0, -amCutDb / 40.0);
            double w0 = 2.0 * Math.PI * 320.0 / sr;
            double cosW0 = Math.cos(w0);
            double alphaB = Math.sin(w0) / (2.0 * 0.8);
            double a0 = 1.0 + alphaB / aAmp;
            amB0 = (1.0 + alphaB * aAmp) / a0;
            amB1 = (-2.0 * cosW0) / a0;
            amB2 = (1.0 - alphaB * aAmp) / a0;
            amA1 = (-2.0 * cosW0) / a0;
            amA2 = (1.0 - alphaB / aAmp) / a0;
        }
    }

    /**
     * Computes exact combined logarithmic magnitude response in dB across all active biquad filters.
     * Cached by coeffVersion so steady-state playback burns 0 CPU cycles recomputing trig curves.
     * Safe to call from the UI thread: it never rewrites coefficients while the audio thread is running,
     * and always reads a consistent published snapshot of them.
     */
    public void computeFrequencyResponseDb(float[] outDb, float minHz, float maxHz) {
        if (outDb == null || outDb.length == 0) return;
        // Playback idle: rebuild synchronously on this (UI) thread as
        // before, so the curve is exact immediately; the audio thread
        // applies the published snapshot at its next buffer. While
        // playing, just make sure the worker is on it and read the
        // last published curve snapshot.
        if (!playbackActive && !audioBusy) {
            rebuildCoefficientsSynchronouslyIfNeeded();
        } else if (coeffsDirty) {
            scheduleCoeffRebuild();
        }
        int count = outDb.length;
        int curVer = coeffVersion;
        if (count == 48 && cachedCurveVersion48 == curVer && minHz == 31f && maxHz == 16000f) {
            System.arraycopy(cachedCurve48, 0, outDb, 0, 48);
            return;
        }
        if (count == 48 && cachedCurveSpeakerVersion48 == curVer && minHz == 20f && maxHz == 20000f) {
            System.arraycopy(cachedCurveSpeaker48, 0, outDb, 0, 48);
            return;
        }
        if (count == 64 && cachedCurveVersion64 == curVer && minHz == 31f && maxHz == 16000f) {
            System.arraycopy(cachedCurve64, 0, outDb, 0, 64);
            return;
        }

        double[] lb0 = new double[FILTER_COUNT];
        double[] lb1 = new double[FILTER_COUNT];
        double[] lb2 = new double[FILTER_COUNT];
        double[] la1 = new double[FILTER_COUNT];
        double[] la2 = new double[FILTER_COUNT];
        boolean[] lActive = new boolean[FILTER_COUNT];
        boolean lAny;
        int lSr;
        synchronized (curveLock) {
            System.arraycopy(snapB0, 0, lb0, 0, FILTER_COUNT);
            System.arraycopy(snapB1, 0, lb1, 0, FILTER_COUNT);
            System.arraycopy(snapB2, 0, lb2, 0, FILTER_COUNT);
            System.arraycopy(snapA1, 0, la1, 0, FILTER_COUNT);
            System.arraycopy(snapA2, 0, la2, 0, FILTER_COUNT);
            System.arraycopy(snapActive, 0, lActive, 0, FILTER_COUNT);
            lAny = snapAnyDsp;
            lSr = snapSampleRate;
        }

        if (!lAny) {
            java.util.Arrays.fill(outDb, 0f);
        } else {
            int sr = Math.max(8000, lSr);
            double ratio = maxHz / Math.max(10f, minHz);
            for (int p = 0; p < count; p++) {
                double norm = count > 1 ? (double) p / (count - 1) : 0.0;
                double freq = minHz * Math.pow(ratio, norm);
                double w = 2.0 * Math.PI * freq / sr;
                double cosW = Math.cos(w);
                double sinW = Math.sin(w);
                double cos2W = cosW * cosW - sinW * sinW;
                double sin2W = 2.0 * sinW * cosW;

                double totalDb = 0.0;
                for (int f = 0; f < FILTER_COUNT; f++) {
                    if (!lActive[f]) continue;
                    double numRe = lb0[f] + lb1[f] * cosW + lb2[f] * cos2W;
                    double numIm = -(lb1[f] * sinW + lb2[f] * sin2W);
                    double denRe = 1.0 + la1[f] * cosW + la2[f] * cos2W;
                    double denIm = -(la1[f] * sinW + la2[f] * sin2W);
                    double magSq = (numRe * numRe + numIm * numIm) / Math.max(1e-12, denRe * denRe + denIm * denIm);
                    totalDb += 10.0 * Math.log10(Math.max(1e-6, magSq));
                }
                outDb[p] = (float) Math.max(-24.0, Math.min(24.0, totalDb));
            }
        }
        if (count == 48 && minHz == 31f && maxHz == 16000f) {
            System.arraycopy(outDb, 0, cachedCurve48, 0, 48);
            cachedCurveVersion48 = curVer;
        } else if (count == 48 && minHz == 20f && maxHz == 20000f) {
            System.arraycopy(outDb, 0, cachedCurveSpeaker48, 0, 48);
            cachedCurveSpeakerVersion48 = curVer;
        } else if (count == 64 && minHz == 31f && maxHz == 16000f) {
            System.arraycopy(outDb, 0, cachedCurve64, 0, 64);
            cachedCurveVersion64 = curVer;
        }
    }

    @Override
    protected AudioFormat onConfigure(AudioFormat inputAudioFormat) throws UnhandledAudioFormatException {
        // 24/32-bit (and 8-bit) PCM are decoded/encoded in queueInput; rejecting them
        // here made hi-res files fail instead of playing through the DSP.
        if (bytesPerSampleFor(inputAudioFormat.encoding) <= 0
                || inputAudioFormat.channelCount <= 0) {
            throw new UnhandledAudioFormatException(inputAudioFormat);
        }
        configuredSampleRate = Math.max(8000, inputAudioFormat.sampleRate);
        updateEnvelopeTimeConstants(configuredSampleRate);
        // Block timing/K filters are sample-rate dependent: re-measure.
        normResetPending = true;
        markCoeffsDirty();
        return inputAudioFormat;
    }

    private void ensureReverbBuffers() {
        if (reverbBuffersInitialized) return;
        for (int i = 0; i < 4; i++) {
            combBufL[i] = new float[COMB_LEN_L[i]];
            combBufR[i] = new float[COMB_LEN_R[i]];
        }
        for (int i = 0; i < 2; i++) {
            allpassBufL[i] = new float[ALLPASS_LEN_L[i]];
            allpassBufR[i] = new float[ALLPASS_LEN_R[i]];
        }
        reverbBuffersInitialized = true;
    }

    private void ensureStutterBuffers(int sr) {
        int needed = Math.max(8000, sr / 2); // 0.50s stereo ring max (~190KB total)
        if (stutterBufL != null && stutterCapFrames >= needed) return;
        stutterCapFrames = needed;
        stutterBufL = new float[needed];
        stutterBufR = new float[needed];
    }

    private void updateEnvelopeTimeConstants(int sr) {
        compAttackCoeff = 1.0f - (float) Math.exp(-1.0 / (0.005 * sr));
        compReleaseCoeff = 1.0f - (float) Math.exp(-1.0 / (0.085 * sr));
        compGainAttackCoeff = 1.0f - (float) Math.exp(-1.0 / (0.0025 * sr));
        compGrAttackAlpha = (float) Math.exp(-1.0 / (0.0025 * sr));
        compGrReleaseAlpha = (float) Math.exp(-1.0 / (0.090 * sr));
        compGainReleaseCoeff = 1.0f - (float) Math.exp(-1.0 / (0.090 * sr));
        gateAttackCoeff = 1.0f - (float) Math.exp(-1.0 / (0.003 * sr));
        gateReleaseCoeff = 1.0f - (float) Math.exp(-1.0 / (0.095 * sr));
        autoGainSmoothCoeff = 1.0f - (float) Math.exp(-1.0 / (1.15 * sr));
        limLookaheadDelay = Math.min(LIM_LOOKAHEAD_LEN - 1, Math.max(128, Math.round(0.0055f * sr)));
        // Anti-pump hold/release: 80ms hold spans >3 cycles of 45Hz (and >2 of
        // 30Hz) so the gain cannot ride the bass waveform or bounce between
        // kicks; release tau 450ms plus a dB/s cap (applied in the loop) bounds
        // recovery between beats to ~1dB. Legacy values = anti-crackle OFF.
        limHoldSamples = Math.max(256, Math.round(0.080f * sr));
        limHoldLegacySamples = Math.max(256, Math.round(0.024f * sr));
        limReleaseCoeff = 1.0f - (float) Math.exp(-1.0 / (0.450 * sr));
        limReleaseCoeffLegacy = 1.0f - (float) Math.exp(-1.0 / (0.220 * sr));
        paramSmoothAlpha = 1.0f - (float) Math.exp(-1.0 / (0.008 * sr));
        hdAirAlpha = 1.0f - (float) Math.exp(-2.0 * Math.PI * 3800.0 / sr);
        subHarmOutAlpha = 1.0f - (float) Math.exp(-2.0 * Math.PI * 112.0 / sr);
        subHarmDcAlpha = 1.0f - (float) Math.exp(-2.0 * Math.PI * 24.0 / sr);
        // Sub detector envelope: fast attack (1.4ms / 0.55ms when >+2.6dB over)
        // so the target is known early; 90ms release so the target tracks the
        // burst decay instead of pinning. The GAIN law is what must not modulate
        // the waveform: attack tau 6ms/3ms (spread over ~a quarter-to-half cycle
        // of 45Hz, rate-capped at 1500dB/s), 90ms hold, release tau 380ms capped
        // at 7dB/s -- release is >8x the 45Hz period (22ms) and >2.5x the 30Hz
        // period, so sustained bass cycles pass at constant gain.
        subDynAttackCoeff = 1.0f - (float) Math.exp(-1.0 / (0.0014 * sr));
        subDynFastAttackCoeff = 1.0f - (float) Math.exp(-1.0 / (0.00055 * sr));
        subDynEnvReleaseCoeff = 1.0f - (float) Math.exp(-1.0 / (0.090 * sr));
        subDynGainAttackCoeff = 1.0f - (float) Math.exp(-1.0 / (0.006 * sr));
        subDynGainFastAttackCoeff = 1.0f - (float) Math.exp(-1.0 / (0.003 * sr));
        subDynGainReleaseCoeff = 1.0f - (float) Math.exp(-1.0 / (0.380 * sr));
        subDynReleaseCoeffLegacy = 1.0f - (float) Math.exp(-1.0 / (0.165 * sr));
        subHoldSamples = Math.max(256, Math.round(0.090f * sr));
        subAttackStepMinFactor = (float) Math.pow(10.0, -1500.0 / (20.0 * sr));
        subReleaseStepMaxFactor = (float) Math.pow(10.0, 7.0 / (20.0 * sr));
        subReleaseStepMaxFactorLegacy = (float) Math.pow(10.0, 18.0 / (20.0 * sr));
        subMeterLpAlpha = 1.0f - (float) Math.exp(-2.0 * Math.PI * 135.0 / sr);
        cfLpfAlpha = 1.0f - (float) Math.exp(-2.0 * Math.PI * 720.0 / sr);
        xoverLowAlpha = 1.0f - (float) Math.exp(-2.0 * Math.PI * 220.0 / sr);
        xoverHighAlpha = 1.0f - (float) Math.exp(-2.0 * Math.PI * 3200.0 / sr);
        deEssHpAlpha = 1.0f - (float) Math.exp(-2.0 * Math.PI * 6200.0 / sr);
        autoBalAttackCoeff = 1.0f - (float) Math.exp(-1.0 / (0.022 * sr));
        autoBalReleaseCoeff = 1.0f - (float) Math.exp(-1.0 / (0.240 * sr));
        // 80ms (was 28ms): auto-balance must not re-tilt bass vs main per kick.
        autoBalGainSmoothAlpha = 1.0f - (float) Math.exp(-1.0 / (0.080 * sr));
        syncSplitL.design(sr, 135.0);
        syncSplitR.design(sr, 135.0);
        protSplitL.design(sr, 135.0);
        protSplitR.design(sr, 135.0);
        vocSplitL.design(sr, 135.0);
        vocSplitR.design(sr, 135.0);
        monoSplitL.design(sr, 110.0);
        monoSplitR.design(sr, 110.0);
        transientFastAtkAlpha = 1.0f - (float) Math.exp(-1.0 / (0.0018 * sr));
        transientSlowAtkAlpha = 1.0f - (float) Math.exp(-1.0 / (0.038 * sr));
        transientRelAlpha = 1.0f - (float) Math.exp(-1.0 / (0.068 * sr));
        harshAlpha = 1.0f - (float) Math.exp(-2.0 * Math.PI * 3200.0 / sr);
        normSubTargetFrames = Math.max(1, sr / 10); // 100ms hop
        normRampAlpha = 1.0f - (float) Math.exp(-1.0 / (0.8 * sr));
        normRampMaxStepDb = 1.5f / sr;
        normFastRampMaxStepDb = 20.0f / sr;
        amBassLpAlpha = 1.0f - (float) Math.exp(-2.0 * Math.PI * 150.0 / sr);
        amVoiceLoAlpha = 1.0f - (float) Math.exp(-2.0 * Math.PI * 300.0 / sr);
        amVoiceHiAlpha = 1.0f - (float) Math.exp(-2.0 * Math.PI * 3400.0 / sr);
        amPowerAlpha = 1.0f - (float) Math.exp(-1.0 / (0.070 * sr));
        double amCtrlDt = (double) ANTI_MASK_CTRL_SAMPLES / sr;
        amAttackAlphaCtrl = 1.0f - (float) Math.exp(-amCtrlDt / 0.040);
        amReleaseAlphaCtrl = 1.0f - (float) Math.exp(-amCtrlDt / 0.350);
        amCoeffCutDb = -1f; // force peaking redesign at the new rate
        dspWetStep = 1.0f / Math.max(128.0f, sr * 0.012f);
        govWarmupFrames = sr / 4;

        // Design ITU-R BS.1770-4 K-Weighting filters (Pre-filter High-Shelf + RLB High-Pass)
        double[] c = new double[5];
        double fs = sr;
        double kShelfG = 3.999843853973347;
        double kShelfF0 = Math.min(fs * 0.45, 1681.974450955533);
        double kShelfQ = 0.7071752369554196;
        double kVal = Math.tan(Math.PI * kShelfF0 / fs);
        double vh = Math.pow(10.0, kShelfG / 20.0);
        double vb = Math.pow(vh, 0.4996667741545416);
        double a0 = 1.0 + kVal / kShelfQ + kVal * kVal;
        c[0] = (vh + vb * kVal / kShelfQ + kVal * kVal) / a0;
        c[1] = 2.0 * (kVal * kVal - vh) / a0;
        c[2] = (vh - vb * kVal / kShelfQ + kVal * kVal) / a0;
        c[3] = 2.0 * (kVal * kVal - 1.0) / a0;
        c[4] = (1.0 - kVal / kShelfQ + kVal * kVal) / a0;
        for (Biquad64 b : kwShelf) b.set(c);
        for (Biquad64 b : kwNormShelf) b.set(c);

        double kHpF1 = 38.13547087602444;
        double kHpQ1 = 0.5003270373238773;
        double k1 = Math.tan(Math.PI * kHpF1 / fs);
        double a01 = 1.0 + k1 / kHpQ1 + k1 * k1;
        c[0] = 1.0;
        c[1] = -2.0;
        c[2] = 1.0;
        c[3] = 2.0 * (k1 * k1 - 1.0) / a01;
        c[4] = (1.0 - k1 / kHpQ1 + k1 * k1) / a01;
        for (Biquad64 b : kwHp) b.set(c);
        for (Biquad64 b : kwNormHp) b.set(c);

        // Design 4th-Order Linkwitz-Riley Crossover (150Hz & 2500Hz) + All-Pass Phase Compensator
        designSecondOrder(true, fs, MB_XOVER_LOW_HZ, 0.7071, c);
        for (Lr4 l : mbLrLp1) l.set(c);
        designSecondOrder(false, fs, MB_XOVER_LOW_HZ, 0.7071, c);
        for (Lr4 l : mbLrHp1) l.set(c);
        double fHigh = Math.min(fs * 0.42, MB_XOVER_HIGH_HZ);
        designSecondOrder(true, fs, fHigh, 0.7071, c);
        for (Lr4 l : mbLrLp2) l.set(c);
        for (Lr4 l : mbApLp) l.set(c);
        designSecondOrder(false, fs, fHigh, 0.7071, c);
        for (Lr4 l : mbLrHp2) l.set(c);
        for (Lr4 l : mbApHp) l.set(c);

        // Configure adaptive 3-band & single-band fast compressors
        mbBandComp[0].set(-24f, 2.4f, 6f, 26f, 180f, sr);
        mbBandComp[1].set(-20f, 2.1f, 6f, 14f, 130f, sr);
        mbBandComp[2].set(-22f, 2.2f, 6f, 5f, 95f, sr);
        mbLiteComp.set(-20f, 2.2f, 6f, 14f, 140f, sr);
        java.util.Arrays.fill(limGainRing, 1.0f);
        java.util.Arrays.fill(protNeedRing, 1.0f);
    }

    @Override
    protected void onFlush() {
        resetFilterStates();
        spatialPhaseRad = 0.0;
        peakWarningLatched = false;
        limiterEngagedLatched = false;
        liveCompReductionDb = 0f;
        liveCompGrNowDb = 0f; liveCompGrAvgDb = 0f; liveCompGrPeakDb = 0f;
        liveCompRatioEst = Float.NaN; liveSaturationGrDb = Float.NaN; liveDynamicsValid = false;
        liveLimitingDb = 0f;
        liveBroadbandGrDb = 0f;
        liveSubProtectionGrDb = 0f;
        liveLimiterGrSmoothDb = 0f;
        liveTubeGlow = 0f;
        liveMbLowGrDb = 0f;
        liveMbMidGrDb = 0f;
        liveMbHighGrDb = 0f;
        subMeterLpL = 0f;
        subMeterLpR = 0f;
        liveSubBassRmsLinear = 0f;
        liveSubBassPeakDb = -48.0f;
        liveAutoGainRms = 0f;
        inRmsPowerEma = 0.0;
        outRmsPowerEma = 0.0;
        liveInputRmsDbfs = -90.0f;
        liveOutputRmsDbfs = -90.0f;
    }

    @Override
    protected void onReset() {
        resetFilterStates();
        spatialPhaseRad = 0.0;
        peakWarningLatched = false;
        limiterEngagedLatched = false;
        liveCompReductionDb = 0f;
        liveCompGrNowDb = 0f; liveCompGrAvgDb = 0f; liveCompGrPeakDb = 0f;
        liveCompRatioEst = Float.NaN; liveSaturationGrDb = Float.NaN; liveDynamicsValid = false;
        liveLimitingDb = 0f;
        liveBroadbandGrDb = 0f;
        liveSubProtectionGrDb = 0f;
        liveLimiterGrSmoothDb = 0f;
        liveTubeGlow = 0f;
        liveMbLowGrDb = 0f;
        liveMbMidGrDb = 0f;
        liveMbHighGrDb = 0f;
        inRmsPowerEma = 0.0;
        outRmsPowerEma = 0.0;
        liveInputRmsDbfs = -90.0f;
        liveOutputRmsDbfs = -90.0f;
    }

    private void resetFilterStates() {
        java.util.Arrays.fill(z1L, 0.0);
        java.util.Arrays.fill(z2L, 0.0);
        java.util.Arrays.fill(z1R, 0.0);
        java.util.Arrays.fill(z2R, 0.0);
        for (int f = 0; f < FILTER_COUNT; f++) {
            for (int c = 0; c < MAX_CHANNELS; c++) {
                z1[f][c] = 0.0;
                z2[f][c] = 0.0;
            }
        }
        for (int c = 0; c < MAX_CHANNELS; c++) {
            dcPrevIn[c] = 0.0;
            dcPrevOut[c] = 0.0;
        }
        deEssLpL = deEssLpR = deEssEnv = 0f;
        deEssGain = 1.0f;
        vocSplitL.reset();
        vocSplitR.reset();
        stemMidHpL = stemMidHpR = 0f;
        stemMidLpL = stemMidLpR = 0f;
        hdAirLpL = hdAirLpR = 0f;
        prevTubeInL = prevTubeInR = 0f;
        prevTubeIn2L = prevTubeIn2R = 0f;
        prevHdHiL = prevHdHiR = 0f;
        prevHdHi2L = prevHdHi2R = 0f;
        subHarmOutLpL = subHarmOutLpR = 0f;
        subHarmOutLp2L = subHarmOutLp2R = 0f;
        subHarmDcL = subHarmDcR = 0f;
        subHarmEnv = 0.25f;
        subDynEnv = 0f;
        subDynGain = 1.0f;
        subHoldCounter = 0;
        nrEnv = 0f;
        java.util.Arrays.fill(limDelayL, 0f);
        java.util.Arrays.fill(limDelayR, 0f);
        java.util.Arrays.fill(dryDelayL, 0f);
        java.util.Arrays.fill(dryDelayR, 0f);
        dryDelayIdx = 0;
        java.util.Arrays.fill(limGainRing, 1.0f);
        limDelayIdx = 0;
        limMinIdx = 0;
        limMinGain = 1.0f;
        limWindowGain = 1.0f;
        limHoldCounter = 0;
        limGrDb = 0f;
        protSplitL.reset();
        protSplitR.reset();
        java.util.Arrays.fill(protDelayLowL, 0f);
        java.util.Arrays.fill(protDelayLowR, 0f);
        java.util.Arrays.fill(protDelayMainL, 0f);
        java.util.Arrays.fill(protDelayMainR, 0f);
        java.util.Arrays.fill(protNeedRing, 1.0f);
        java.util.Arrays.fill(subGrRing, 0f);
        java.util.Arrays.fill(protGrRing, 0f);
        protDelayIdx = 0;
        protMinIdx = 0;
        protMinGain = 1.0f;
        protEnv = 0f;
        protGrDb = 0f;
        protHoldCounter = 0;
        for (TruePeak4x tp : tpDetectors) tp.reset();
        for (Biquad64 b : kwShelf) b.reset();
        for (Biquad64 b : kwHp) b.reset();
        for (Biquad64 b : kwNormShelf) b.reset();
        for (Biquad64 b : kwNormHp) b.reset();
        // Anti-masking detector/filter states only. The normalization
        // estimator deliberately survives flush/seek (see
        // notifyTrackChangedForNormalization); its gain state also persists
        // so a seek does not change track loudness.
        amBassLpL = amBassLpR = 0f;
        amVoiceLoL = amVoiceLoR = 0f;
        amVoiceHiL = amVoiceHiR = 0f;
        amBassPower = 0f;
        amVoicePower = 0f;
        amCutDb = 0f;
        amCoeffCutDb = -1f;
        amCtrlCounter = 0;
        amZ1L = amZ2L = amZ1R = amZ2R = 0.0;
        liveAntiMaskingGrDb = 0f;
        for (int c = 0; c < 2; c++) {
            mbLrLp1[c].reset();
            mbLrHp1[c].reset();
            mbLrLp2[c].reset();
            mbLrHp2[c].reset();
            mbApLp[c].reset();
            mbApHp[c].reset();
        }
        for (FastCompBand b : mbBandComp) b.reset();
        mbLiteComp.reset();
        stutterWritePos = 0;
        stutterReadPos = 0;
        stutterCapturedFrames = 0;
        prevActiveStutterDiv = 0;
        java.util.Arrays.fill(cfDelayL, 0f);
        java.util.Arrays.fill(cfDelayR, 0f);
        cfDelayIdx = 0;
        cfFilterL = 0f;
        cfFilterR = 0f;
        if (reverbBuffersInitialized) {
            for (int i = 0; i < 4; i++) {
                java.util.Arrays.fill(combBufL[i], 0f);
                java.util.Arrays.fill(combBufR[i], 0f);
                combIdxL[i] = 0;
                combIdxR[i] = 0;
                combFilterL[i] = 0f;
                combFilterR[i] = 0f;
            }
            for (int i = 0; i < 2; i++) {
                java.util.Arrays.fill(allpassBufL[i], 0f);
                java.util.Arrays.fill(allpassBufR[i], 0f);
                allpassIdxL[i] = 0;
                allpassIdxR[i] = 0;
            }
        }
        compEnv = 0f;
        targetCompGain = 1.0f;
        smoothCompGain = 1.0f; compGrSmoothDb = 0f;
        compDecimCounter = 0;
        gateEnv = 0f;
        gateGain = 1.0f;
        nrExpanderGain = 1.0f;
        autoGainRms = 0.20f;
        autoGainPower = 0.04f;
        kwPowerEma = 0.0f;
        autoGainMultiplier = 1.0f;
        targetAutoGainMultiplier = 1.0f;
        autoGainDecimCounter = 0;
        smoothTotalGainL = 1.0f;
        smoothTotalGainR = 1.0f;
        smoothPreHeadroom = 1.0f;
        smoothStereoWidth = 1.0f;
        syncSplitL.reset();
        syncSplitR.reset();
        autoBalLowEnv = 0f;
        autoBalMainEnv = 0f;
        autoBalLowGain = 1.0f;
        autoBalMainGain = 1.0f;
        liveAutoBalanceDb = 0f;
        liveKWeightedLufsDb = -48.0f;
        monoSplitL.reset();
        monoSplitR.reset();
        transientFastEnv = transientSlowEnv = 0f;
        harshHiMidLpL = harshHiMidLpR = harshEnv = 0f;
        harshGain = 1.0f;
        liveSpectralNotchCutDb = 0f;
        liveFatigueGuardAttenDb = 0f;
    }

    /** Marks parameters changed and wakes the coeff worker (coalesced). */
    private void markCoeffsDirty() {
        coeffsDirty = true;
        scheduleCoeffRebuild();
    }

    /**
     * Queues a background rebuild if one is not already queued/running.
     * Safe from any thread (setters call it under paramLock; execute()
     * is non-blocking and the worker only ever waits on paramLock for
     * its brief parameter snapshot). A burst of knob movements
     * coalesces into at most one extra rebuild with the latest values.
     */
    private void scheduleCoeffRebuild() {
        if (!coeffRebuildScheduled.compareAndSet(false, true)) return;
        try {
            ensureCoeffRebuildExecutor().execute(this::runCoeffRebuildWorker);
        } catch (RejectedExecutionException e) {
            // Executor shut down concurrently (engine shutdown): the
            // next buffer boundary / setter reschedules, and the
            // first-buffer fallback still guarantees correct coeffs.
            coeffRebuildScheduled.set(false);
        }
    }

    private ExecutorService ensureCoeffRebuildExecutor() {
        ExecutorService executor = coeffRebuildExecutor;
        if (executor != null && !executor.isShutdown()) return executor;
        synchronized (coeffRebuildExecutorLock) {
            executor = coeffRebuildExecutor;
            if (executor == null || executor.isShutdown()) {
                executor = Executors.newSingleThreadExecutor(runnable -> {
                    Thread thread = new Thread(runnable, "neon-coeff-rebuild");
                    thread.setDaemon(true);
                    thread.setPriority(Thread.NORM_PRIORITY - 1);
                    return thread;
                });
                coeffRebuildExecutor = executor;
            }
            return executor;
        }
    }

    /**
     * Stops the coeff worker thread. Called from AudioFxEngine
     * shutdown (this processor lives in that singleton); the next
     * parameter change or buffer boundary lazily recreates it, so
     * shutdown can never break reuse. A rebuild already running
     * finishes and publishes normally.
     */
    public void shutdownCoeffRebuildWorker() {
        synchronized (coeffRebuildExecutorLock) {
            ExecutorService executor = coeffRebuildExecutor;
            coeffRebuildExecutor = null;
            if (executor != null) executor.shutdown();
        }
    }

    private void runCoeffRebuildWorker() {
        boolean failed = false;
        try {
            while (coeffsDirty) {
                synchronized (rebuildLock) {
                    if (!coeffsDirty) break;
                    buildAndPublishCoeffStateLocked();
                }
            }
        } catch (Throwable t) {
            // Never let the worker die silently with stale coeffs: stay
            // dirty so the next buffer boundary retries (and the
            // first-buffer / sample-rate fallback builds synchronously).
            coeffsDirty = true;
            failed = true;
        } finally {
            coeffRebuildScheduled.set(false);
            // A setter that raced the loop exit saw scheduled==true and
            // did not queue; pick its change up here instead of losing
            // it. After a failure, do not spin-retry here: the next
            // buffer boundary reschedules once.
            if (coeffsDirty && !failed) scheduleCoeffRebuild();
        }
    }

    /**
     * Synchronous rebuild for the two cases that must not wait for the
     * worker: playback idle (UI curve, as before) and the audio
     * thread's first buffer / sample-rate change (coefficients for the
     * wrong rate, or none at all, must never reach the speakers).
     * Steady-state knob changes never take this path.
     */
    private void rebuildCoefficientsSynchronouslyIfNeeded() {
        if (!coeffsDirty) return;
        synchronized (rebuildLock) {
            if (!coeffsDirty) return;
            buildAndPublishCoeffStateLocked();
        }
    }

    /** Caller must hold rebuildLock and have checked coeffsDirty. */
    private void buildAndPublishCoeffStateLocked() {
        CoeffState state = new CoeffState();
        rebuildCoefficientsLocked(state);
        publishCurveSnapshot(state);
        coeffVersion++;
        pendingCoeffState.set(state);
    }

    /**
     * Audio thread, buffer boundary: swap in the newest rebuilt
     * snapshot (cheap copy, no trig, no lock) and make sure the worker
     * is handling any newer knob change. Only the first buffer ever
     * and a sample-rate change build synchronously here, exactly where
     * the old code rebuilt on every change.
     */
    private void applyPendingCoefficients() {
        CoeffState state = pendingCoeffState.getAndSet(null);
        if (state != null) applyCoeffState(state);
        if (!coeffsDirty) return;
        scheduleCoeffRebuild();
        if (appliedCoeffSampleRate == 0
                || appliedCoeffSampleRate != configuredSampleRate) {
            rebuildCoefficientsSynchronouslyIfNeeded();
            state = pendingCoeffState.getAndSet(null);
            if (state != null) applyCoeffState(state);
        }
    }

    /** Audio thread only: copy a published snapshot into the applied fields. */
    private void applyCoeffState(CoeffState s) {
        System.arraycopy(s.b0, 0, b0, 0, FILTER_COUNT);
        System.arraycopy(s.b1, 0, b1, 0, FILTER_COUNT);
        System.arraycopy(s.b2, 0, b2, 0, FILTER_COUNT);
        System.arraycopy(s.a1, 0, a1, 0, FILTER_COUNT);
        System.arraycopy(s.a2, 0, a2, 0, FILTER_COUNT);
        System.arraycopy(s.filterActive, 0, filterActive, 0, FILTER_COUNT);
        System.arraycopy(s.activeFilterIndices, 0, activeFilterIndices, 0, FILTER_COUNT);
        activeAntiCrackle = s.activeAntiCrackle;
        activeAutoBalance = s.activeAutoBalance;
        activeAutoGain = s.activeAutoGain;
        activeBassMonoMaker = s.activeBassMonoMaker;
        activeBypass = s.activeBypass;
        activeCompRatio = s.activeCompRatio;
        activeCompThreshDb = s.activeCompThreshDb;
        activeCrossfeed = s.activeCrossfeed;
        activeDeEsser = s.activeDeEsser;
        activeDeEsserAmount = s.activeDeEsserAmount;
        activeEarFatigueGuard = s.activeEarFatigueGuard;
        activeEq = s.activeEq;
        activeFilterCount = s.activeFilterCount;
        activeLimiterCeilingLinear = s.activeLimiterCeilingLinear;
        activeMakeupDb = s.activeMakeupDb;
        activeMakeupGain = s.activeMakeupGain;
        activeMultiband = s.activeMultiband;
        activeMultibandDrive = s.activeMultibandDrive;
        activeNightWhisper = s.activeNightWhisper;
        activeNoiseGate = s.activeNoiseGate;
        activeNoiseReduction = s.activeNoiseReduction;
        activePreCompDb = s.activePreCompDb;
        activeReverb = s.activeReverb;
        activeReverbDamp = s.activeReverbDamp;
        activeReverbMix = s.activeReverbMix;
        activeReverbRoom = s.activeReverbRoom;
        activeSpatial8d = s.activeSpatial8d;
        activeSpeakerOutput = s.activeSpeakerOutput;
        activeSpectralNotchGuard = s.activeSpectralNotchGuard;
        activeStemBass = s.activeStemBass;
        activeStemInst = s.activeStemInst;
        activeStemMix = s.activeStemMix;
        activeStemVoice = s.activeStemVoice;
        activeStutterDiv = s.activeStutterDiv;
        activeSubHarmonicAmount = s.activeSubHarmonicAmount;
        activeTransientAttack = s.activeTransientAttack;
        activeTruePeakCeilingLinear = s.activeTruePeakCeilingLinear;
        activeTubeDrive = s.activeTubeDrive;
        activeTubeEnabled = s.activeTubeEnabled;
        activeTubeHeadroom = s.activeTubeHeadroom;
        activeUltraHd4k = s.activeUltraHd4k;
        activeVocalRemover = s.activeVocalRemover;
        activeVocalRemoverAmt = s.activeVocalRemoverAmt;
        anyDspActive = s.anyDspActive;
        bassCompensationDb = s.bassCompensationDb;
        dcBlockPole = s.dcBlockPole;
        effectiveCeilingDb = s.effectiveCeilingDb;
        leftChannelLinearGain = s.leftChannelLinearGain;
        liveFatigueGuardAttenDb = s.liveFatigueGuardAttenDb;
        liveTruePeakGuardDb = s.liveTruePeakGuardDb;
        manualGainDensityDb = s.manualGainDensityDb;
        manualGainEffectiveDb = s.manualGainEffectiveDb;
        manualGainRequestedDb = s.manualGainRequestedDb;
        padMakeupGain = s.padMakeupGain;
        postChannelLinearGainL = s.postChannelLinearGainL;
        postChannelLinearGainR = s.postChannelLinearGainR;
        preAmpGain = s.preAmpGain;
        preStageHeadroomGain = s.preStageHeadroomGain;
        rightChannelLinearGain = s.rightChannelLinearGain;
        stereoWidthMultiplier = s.stereoWidthMultiplier;
        targetStutterFrames = s.targetStutterFrames;
        totalBassBoostDb = s.totalBassBoostDb;
        appliedCoeffSampleRate = s.sampleRate;
        if (s.activeBypass) {
            // Same resets the old bypass rebuild performed, done here
            // because servo/adaptation state is owned by the audio loop.
            manualServoDb = 0f;
            manualServoGain = 1.0f;
            makeupAdaptDb = 0f;
            makeupAdaptGain = 1.0f;
            liveSpectralNotchCutDb = 0f;
        } else if (manualServoDb > s.manualExcessDb) {
            manualServoDb = s.manualExcessDb;
        }
    }

    private void publishCurveSnapshot(CoeffState s) {
        synchronized (curveLock) {
            System.arraycopy(s.b0, 0, snapB0, 0, FILTER_COUNT);
            System.arraycopy(s.b1, 0, snapB1, 0, FILTER_COUNT);
            System.arraycopy(s.b2, 0, snapB2, 0, FILTER_COUNT);
            System.arraycopy(s.a1, 0, snapA1, 0, FILTER_COUNT);
            System.arraycopy(s.a2, 0, snapA2, 0, FILTER_COUNT);
            System.arraycopy(s.filterActive, 0, snapActive, 0, FILTER_COUNT);
            snapAnyDsp = s.anyDspActive;
            snapSampleRate = s.sampleRate;
        }
    }

    /**
     * Computes every coefficient/parameter into {@code s} (never into
     * the applied fields). Caller holds rebuildLock. Parameter values,
     * ranges and formulas are unchanged from the old audio-thread
     * rebuild; only the destination and the executing thread differ.
     */
    private void rebuildCoefficientsLocked(CoeffState s) {
        boolean localEq;
        float[] localBands = rebuildBandsScratch; // reused; rebuildLock serializes all builds
        int localBass;
        int localVirt;
        int localLoud;
        int localBalance;
        boolean local8d;
        float localGainL;
        float localGainR;
        float localCompRatio;
        float localCompThresh;
        boolean localGate;
        boolean localNr;
        float localPurifyBass;
        float localTrebleClarity;
        int localStereoWidth;
        float localLimiterDb;
        boolean localAutoGain;
        int localHpf;
        int localLpf;

        boolean localBypass;
        boolean localTubeOn;
        int localTubeDrive;
        int localTapeWarmth;
        boolean localCrossfeed;
        boolean localReverb;
        int localRevRoom;
        int localRevDamp;
        int localRevMix;
        int localDjFilter;
        int localPadMode;

        boolean localMultiband;
        int localMbDrive;
        int localDeEsser;
        int localVocalRem;
        boolean localHarman;
        int localStutterDiv;
        float localStutterBpm;
        boolean local4k;
        boolean localAntiCrackle;
        boolean localSpeaker;
        boolean localNightWhisper;
        boolean localAutoBalance;
        int localAmbientClarity;
        int localStemVoice;
        int localStemInst;
        int localStemBass;
        float localXfadeSweep;
        int localSubHarmPct;
        boolean localIsoLoud;
        float localVolScale;
        boolean localBassMono;
        int localTransAtkPct;
        int localTpGuardMode;
        boolean localSpectralNotch;
        boolean localFatigueGuard;

        synchronized (paramLock) {
            localEq = eqEnabled;
            System.arraycopy(targetGainsDb, 0, localBands, 0, BAND_COUNT);
            localBass = bassPercent;
            localVirt = virtualizerPercent;
            localLoud = loudnessPercent;
            localBalance = balancePercent;
            local8d = spatial8dEnabled;
            localGainL = gainLDb;
            localGainR = gainRDb;
            localCompRatio = compressorRatio;
            localCompThresh = compressorThresholdDb;
            localGate = noiseGateEnabled;
            localNr = noiseReductionEnabled;
            localPurifyBass = purificationBassDb;
            localTrebleClarity = trebleClarityDb;
            localStereoWidth = stereoWidthPercent;
            localLimiterDb = limiterCeilingDb;
            localAutoGain = autoGainEnabled;
            localHpf = hpfHz;
            localLpf = lpfHz;
            localBypass = masterBypass;
            localTubeOn = tubeEnabled;
            localTubeDrive = tubeDrivePercent;
            localTapeWarmth = tapeWarmthPercent;
            localCrossfeed = headphoneCrossfeedEnabled;
            localReverb = reverbEnabled;
            localRevRoom = reverbRoomPercent;
            localRevDamp = reverbDampPercent;
            localRevMix = reverbMixPercent;
            localDjFilter = djFilterPercent;
            localPadMode = activePadMode;
            localMultiband = multibandEnabled;
            localMbDrive = multibandDrivePercent;
            localDeEsser = deEsserPercent;
            localVocalRem = vocalRemoverPercent;
            localHarman = harmanTargetEnabled;
            localStutterDiv = stutterDiv;
            localStutterBpm = stutterBpm;
            local4k = ultraHd4kEnabled;
            localAntiCrackle = antiCrackleEnabled;
            localSpeaker = speakerOutputMode;
            localNightWhisper = nightWhisperEnabled;
            localAutoBalance = autoBalanceEnabled;
            localAmbientClarity = ambientClarityPercent;
            localStemVoice = stemVoiceFocusPercent;
            localStemInst = stemInstrumentalPercent;
            localStemBass = stemSubBassPercent;
            localXfadeSweep = crossfadeSweepLevel;
            localSubHarmPct = subHarmonicPercent;
            localIsoLoud = equalLoudnessEnabled;
            localVolScale = outputVolumeScale;
            localBassMono = bassMonoMakerEnabled;
            localTransAtkPct = transientAttackPercent;
            localTpGuardMode = truePeakGuardMode;
            localSpectralNotch = spectralNotchGuardEnabled;
            localFatigueGuard = earFatigueGuardEnabled;
            coeffsDirty = false;
        }
        s.sampleRate = configuredSampleRate;

        if (localBypass) {
            for (int f = 0; f < FILTER_COUNT; f++) {
                s.filterActive[f] = false;
            }
            s.activeFilterCount = 0;
            s.totalBassBoostDb = 0f;
            s.activeEq = false;
            s.activeSpatial8d = false;
            s.activeNoiseGate = false;
            s.activeNoiseReduction = false;
            s.activeCompRatio = 1.0f;
            s.activeAutoGain = false;
            s.activeTubeEnabled = false;
            s.activeTubeDrive = 0f;
            s.activeCrossfeed = false;
            s.activeReverb = false;
            s.activeMultiband = false;
            s.activeDeEsser = false;
            s.activeVocalRemover = false;
            s.activeStutterDiv = 0;
            s.activeUltraHd4k = false;
            // Master bypass = true passthrough: queueInputInternal copies the
            // decoded PCM bit-transparently (s.anyDspActive=false below), so no
            // stage — tone, dynamics, DC blocker or limiter — touches it.
            s.activeAntiCrackle = false;
            s.activeSpeakerOutput = localSpeaker;
            s.activeAutoBalance = false;
            s.bassCompensationDb = 0f;
            s.activeNightWhisper = false;
            s.activeStemMix = false;
            s.activeStemVoice = 1.0f;
            s.activeStemInst = 1.0f;
            s.activeStemBass = 1.0f;
            s.activeSubHarmonicAmount = 0f;
            s.activeBassMonoMaker = false;
            s.activeTransientAttack = 0f;
            // No ceiling is enforced in bypass; report 0 dB (none), not a
            // safety ceiling that is not actually in the path.
            s.activeBypass = true;
            s.effectiveCeilingDb = 0f;
            s.activeTruePeakCeilingLinear = 1.0f;
            s.activePreCompDb = 0f;
            s.manualGainRequestedDb = 0f;
            s.manualGainEffectiveDb = 0f;
            s.manualGainDensityDb = 0f;
            s.activeMakeupDb = 0f;
            s.activeMakeupGain = 1.0f;
            s.activeSpectralNotchGuard = false;
            s.activeEarFatigueGuard = false;
            s.liveTruePeakGuardDb = s.effectiveCeilingDb;
            s.liveFatigueGuardAttenDb = 0f;
            s.stereoWidthMultiplier = 1.0f;
            s.preAmpGain = 1.0f;
            s.leftChannelLinearGain = 1.0f;
            s.rightChannelLinearGain = 1.0f;
            s.preStageHeadroomGain = 1.0f;
            s.postChannelLinearGainL = 1.0f;
            s.postChannelLinearGainR = 1.0f;
            s.activeLimiterCeilingLinear = s.activeTruePeakCeilingLinear;
            s.padMakeupGain = 1.0f;
            s.anyDspActive = false; // passthrough branch in queueInputInternal
            return;
        }
        s.activeBypass = false;

        s.activeUltraHd4k = local4k;
        s.activeAntiCrackle = localAntiCrackle;
        s.activeSpeakerOutput = localSpeaker;
        s.activeAutoBalance = localAutoBalance;
        s.activeNightWhisper = localNightWhisper;
        s.activeStemVoice = localStemVoice / 100.0f;
        s.activeStemInst = localStemInst / 100.0f;
        s.activeStemBass = localStemBass / 100.0f;
        s.activeStemMix = localStemVoice != 100 || localStemInst != 100 || localStemBass != 100;

        int sr = Math.max(8000, configuredSampleRate);
        s.activeEq = localEq;
        s.activeSpatial8d = local8d;
        boolean eveningLevel = localPadMode == PAD_NIGHT_MODE || localNightWhisper;
        s.activeCompRatio = eveningLevel ? Math.max(localCompRatio, 5.2f) : localCompRatio;
        s.activeCompThreshDb = eveningLevel ? Math.min(localCompThresh, -21.0f) : localCompThresh;
        s.activeNoiseGate = localGate;
        s.activeNoiseReduction = localNr;
        s.activeAutoGain = localAutoGain;
        float effLimiterDb = eveningLevel ? Math.min(localLimiterDb, -2.5f) : localLimiterDb;
        // Safety ceiling is a hard cap, not a mode: TP_GUARD_OFF / anti-crackle off / limiter
        // knob at 0% (7% in the UI = -0.84dB) can never raise the final ceiling above
        // -1.0dBTP (-1.5dBTP on Bluetooth, where SBC/AAC re-encoding overshoots). The user
        // knob only controls how far BELOW the safety ceiling the limiter sits.
        boolean btRoute = bluetoothOutputMode || localTpGuardMode == TP_GUARD_BT_CODEC;
        float safetyDb = btRoute
                ? (bluetoothOutputMode ? routeSafetyCeilingDb() : SAFETY_CEILING_BT_DB)
                : SAFETY_CEILING_DB;
        float tpGuardDb = localTpGuardMode == TP_GUARD_WIRED_HIFI && !bluetoothOutputMode
                ? SAFETY_CEILING_DB : safetyDb;
        s.effectiveCeilingDb = Math.max(-12f, Math.min(effLimiterDb, tpGuardDb));
        s.liveTruePeakGuardDb = s.effectiveCeilingDb;
        s.activeTruePeakCeilingLinear = (float) Math.pow(10.0, s.effectiveCeilingDb / 20.0);
        s.activeLimiterCeilingLinear = s.activeTruePeakCeilingLinear;
        // On Bluetooth, sub-bass (<110 Hz) is always mono-summed: identical
        // L/R bass costs the lossy codec almost no bits, freeing bitrate for
        // the rest of the spectrum (purity), and matches how sub is heard.
        s.activeBassMonoMaker = localBassMono || bluetoothOutputMode;
        s.activeTransientAttack = localTransAtkPct / 100.0f;
        s.activeSpectralNotchGuard = localSpectralNotch;
        s.activeEarFatigueGuard = localFatigueGuard;

        s.activeTubeEnabled = localTubeOn || (localPadMode == PAD_LOFI_RADIO);
        s.activeTubeDrive = s.activeTubeEnabled
                ? (localPadMode == PAD_LOFI_RADIO ? Math.max(0.45f, localTubeDrive / 100f) : (localTubeDrive / 100f))
                : 0f;
        s.activeCrossfeed = localCrossfeed;
        s.activeReverb = localReverb && localRevMix > 0;
        s.activeReverbRoom = 0.68f + (localRevRoom / 100f) * 0.27f;
        s.activeReverbDamp = 0.12f + (localRevDamp / 100f) * 0.68f;
        s.activeReverbMix = (localRevMix / 100f) * 0.55f;
        s.padMakeupGain = (localPadMode == PAD_NIGHT_MODE) ? 1.48f : 1.0f;

        s.activeMultiband = localMultiband && localMbDrive > 0;
        s.activeMultibandDrive = localMbDrive / 100f;
        s.activeDeEsser = localDeEsser > 4;
        s.activeDeEsserAmount = localDeEsser / 100f;
        s.activeVocalRemover = localVocalRem > 4;
        s.activeVocalRemoverAmt = localVocalRem / 100f;
        s.activeStutterDiv = localStutterDiv;
        if (s.activeStutterDiv > 0) {
            float beatSec = 60.0f / Math.max(60f, localStutterBpm);
            float divScale = s.activeStutterDiv == 1 ? 0.25f : (s.activeStutterDiv == 2 ? 0.125f : 0.0625f);
            int maxSafe = Math.max(2048, sr / 2 - 1);
            s.targetStutterFrames = Math.max(512, Math.min(maxSafe, Math.round(sr * beatSec * divScale * 4f)));
        } else {
            s.targetStutterFrames = 0;
        }

        // Combine Virtualizer (0..100%) and Purification Stereo Width (0..200%) cleanly
        float widthFromSuite = localStereoWidth / 100.0f; // 0..2.0 (1.0 = normal)
        float virtExtra = localEq ? (localVirt / 100.0f) * 0.25f : 0f;
        s.stereoWidthMultiplier = localEq ? Math.max(0f, Math.min(2.25f, widthFromSuite + virtExtra)) : 1.0f;
        if (localPadMode == PAD_VOCAL_FOCUS) {
            s.stereoWidthMultiplier = Math.min(s.stereoWidthMultiplier, 0.42f);
        }

        float leftBal = localBalance > 0 ? Math.max(0f, 1.0f - (localBalance / 100.0f)) : 1.0f;
        float rightBal = localBalance < 0 ? Math.max(0f, 1.0f + (localBalance / 100.0f)) : 1.0f;
        // Manual Gain soft-saturation of the CONTROL (not the audio): linear to
        // +6dB (the historical range, unchanged feel), then tanh knee asymptoting
        // at +9dB peak gain (+12 -> +8.89, +15 -> +8.99, +18 -> +9.00). The excess
        // is not discarded: it becomes density drive (below) and servo headroom
        // released only while limiter GR is low, so +18 on quiet material still
        // arrives, while +18 on hot material adds density, not peak/clip.
        float effGainLDb = softSaturateManualGainDb(localGainL);
        float effGainRDb = softSaturateManualGainDb(localGainR);
        s.manualGainRequestedDb = Math.max(localGainL, localGainR);
        s.manualGainEffectiveDb = Math.max(effGainLDb, effGainRDb);
        float manualExcessDb = Math.max(0f, s.manualGainRequestedDb - s.manualGainEffectiveDb);
        s.manualGainDensityDb = Math.min(4.0f, manualExcessDb * 0.5f);
        // Servo itself is audio-loop state; carry only its cap for apply.
        s.manualExcessDb = manualExcessDb;
        // Density: excess manual gain lowers the compressor threshold and raises
        // its ratio a little, trading peak for RMS/crest density before the limiter.
        if (s.manualGainDensityDb > 0f && s.activeCompRatio > 1.02f) {
            s.activeCompThreshDb -= s.manualGainDensityDb * 0.75f;
            s.activeCompRatio = Math.min(8.0f, s.activeCompRatio + s.manualGainDensityDb * 0.25f);
        }
        s.leftChannelLinearGain = (float) Math.pow(10.0, effGainLDb / 20.0);
        s.rightChannelLinearGain = (float) Math.pow(10.0, effGainRDb / 20.0);
        // Negative common trim is moved BEFORE the boost chain; the automatic preamp
        // compensation (computed at the end of this rebuild from the measured static
        // response) multiplies into s.preStageHeadroomGain there. Post gains restore only
        // the trim ratio, never the preamp compensation. Balance is differential
        // attenuation only and stays in the post gains: folding it into the common
        // trim used to boost the unattenuated channel by up to +16.5dB post-dynamics.
        float trimPre = Math.max(0.15f, Math.min(1.0f,
                Math.min(s.leftChannelLinearGain, s.rightChannelLinearGain)));
        s.preStageHeadroomGain = trimPre;
        s.postChannelLinearGainL = leftBal * s.leftChannelLinearGain / trimPre;
        s.postChannelLinearGainR = rightBal * s.rightChannelLinearGain / trimPre;

        // Pre-amp from Loudness slider
        float loudDb = localEq ? (localLoud / 100f) * 4.5f : 0f;
        s.preAmpGain = (float) Math.pow(10.0, loudDb / 20.0);

        boolean anyFilter = false;
        // [0..9] 10-band Peaking Filters (31Hz..16kHz, -15dB..+15dB)
        for (int i = 0; i < BAND_COUNT; i++) {
            float gain = localEq ? Math.max(-15f, Math.min(15f, localBands[i])) : 0f;
            if (localEq && localBass < 100 && i <= 1) {
                gain *= (localBass / 100f);
            }
            if (Math.abs(gain) < 0.08f || BAND_FREQS_HZ[i] >= sr * 0.46f) {
                s.filterActive[i] = false;
            } else {
                computePeakingFilter(s, i, sr, BAND_FREQS_HZ[i], PEAK_Q, gain);
                s.filterActive[i] = true;
                anyFilter = true;
            }
        }

        // [10..11]+[14] Cumulative low-end stack cap. EQ low bands + Bass slider shelf +
        // sub warmth + Purify/Sub shelf + Harman/Night/ISO low shelves all boost the same
        // 30-90Hz region; uncapped they summed to ~+20-27dB at max settings, which no
        // limiter can render cleanly (constant GR = pumping/crackle, the reported CLIP).
        // The stack is now capped per output and scaled proportionally, preserving the
        // blend the user dialed while bounding total excursion. Output peak energy is
        // unchanged (the limiter ceiling sets it); only wasted internal boost is removed.
        float eqLowDb = localEq ? Math.max(0f, Math.max(localBands[0], localBands[1]) * 0.70f) : 0f;
        float auxLowDb = (localHarman ? 3.8f : 0f)
                + (localNightWhisper ? 4.2f : 0f)
                + ((localIsoLoud && localVolScale < 0.88f) ? 4.8f * Math.min(1f, (0.88f - localVolScale) / 0.72f) : 0f);
        float sliderShelfDb = 0f;
        float warmthPeakDb = 0f;
        float boostRatio = (localEq && localBass > 100) ? (localBass - 100f) / 100f : 0f;
        if (boostRatio > 0f) {
            sliderShelfDb = (localSpeaker ? 8.2f : 11.5f) * boostRatio;
            warmthPeakDb = (localSpeaker ? 2.4f : 3.8f) * boostRatio;
        }
        float effPurifyBass = (localPadMode != PAD_BASS_KILL) ? localPurifyBass : 0f;
        float lowStackCapDb = localSpeaker ? 12.0f : (bluetoothOutputMode ? 15.0f : 16.0f);
        float lowStackDb = sliderShelfDb + warmthPeakDb + effPurifyBass + eqLowDb + auxLowDb;
        if (lowStackDb > lowStackCapDb && lowStackDb > 0f) {
            // Scale only the three user bass knobs; EQ/aux shelves keep their shape and
            // are accounted for by the automatic preamp instead.
            float knobDb = sliderShelfDb + warmthPeakDb + effPurifyBass;
            float allowedKnobDb = Math.max(0f, lowStackCapDb - eqLowDb - auxLowDb);
            float scale = knobDb > 0f ? Math.min(1f, allowedKnobDb / knobDb) : 1f;
            sliderShelfDb *= scale;
            warmthPeakDb *= scale;
            effPurifyBass *= scale;
            lowStackDb = sliderShelfDb + warmthPeakDb + effPurifyBass + eqLowDb + auxLowDb;
        }
        if (!localEq || localBass == 100) {
            s.filterActive[IDX_BASS_SLIDER] = false;
            s.filterActive[IDX_SUB_WARMTH] = false;
        } else if (localBass < 100) {
            float cutRatio = 1f - (localBass / 100f);
            computeLowShelfFilter(s, IDX_BASS_SLIDER, sr, 95f, 0.78f, -16.5f * cutRatio);
            s.filterActive[IDX_BASS_SLIDER] = true;
            s.filterActive[IDX_SUB_WARMTH] = false;
            anyFilter = true;
        } else {
            computeLowShelfFilter(s, IDX_BASS_SLIDER, sr, localSpeaker ? 84f : BASS_SHELF_HZ, 0.85f, sliderShelfDb);
            s.filterActive[IDX_BASS_SLIDER] = sliderShelfDb >= 0.1f;
            if (boostRatio > 0.08f && warmthPeakDb >= 0.1f) {
                computePeakingFilter(s, IDX_SUB_WARMTH, sr, localSpeaker ? 72f : SUB_WARMTH_HZ, 1.15f, warmthPeakDb);
                s.filterActive[IDX_SUB_WARMTH] = true;
            } else {
                s.filterActive[IDX_SUB_WARMTH] = false;
            }
            anyFilter = true;
        }
        if (effPurifyBass >= 0.1f) {
            computeLowShelfFilter(s, IDX_PURIFY_BASS, sr, localSpeaker ? 78f : PURIFY_BASS_HZ, 0.85f, effPurifyBass);
            s.filterActive[IDX_PURIFY_BASS] = true;
            anyFilter = true;
        } else {
            s.filterActive[IDX_PURIFY_BASS] = false;
        }

        // [12..14] Sub-Bass Drive intensity for adaptive subsonic excursion guard, mud carving, and harmonic tapering
        float bassSliderDrive = (localEq && localBass > 105 && localPadMode != PAD_BASS_KILL)
                ? ((localBass - 105f) / 95f) : 0f;
        float purifyBassDrive = (localPurifyBass > 1.5f && localPadMode != PAD_BASS_KILL)
                ? Math.min(1f, (localPurifyBass - 1.5f) / 10.5f) : 0f;
        float combinedSubDrive = Math.min(1.0f, Math.max(bassSliderDrive, purifyBassDrive * 0.85f));
        float excursionGuard = combinedSubDrive > 0.35f ? ((combinedSubDrive - 0.35f) / 0.65f) : 0f;

        // [12] Excursion-protection HPF floor, ALWAYS on (anti-crackle toggle no longer
        // gates cone protection): phone speaker is protected hardest (it cannot reproduce
        // <55Hz anyway, so nothing audible is lost), Bluetooth/wired keep deep bass and
        // only subsonic rumble is removed. The user HPF can always raise the floor.
        int protectionMinHpf = localSpeaker
                ? (52 + Math.round(14f * excursionGuard))
                : (22 + Math.round(8f * excursionGuard));
        int effectiveHpf = Math.max(protectionMinHpf, localHpf);
        if (effectiveHpf > 18 && effectiveHpf < sr * 0.40f) {
            computeHighPassFilter(s, IDX_HPF, sr, effectiveHpf, 0.7071f);
            s.filterActive[IDX_HPF] = true;
            anyFilter = true;
        } else {
            s.filterActive[IDX_HPF] = false;
        }
        // DC blocker pole follows the same output policy (speaker ~30Hz, BT/wired ~12Hz).
        double dcFcHz = localSpeaker ? 30.0 : 12.0;
        s.dcBlockPole = (float) Math.exp(-2.0 * Math.PI * dcFcHz / sr);

        // [13] Purification Suite LPF (Butterworth 2nd-order Low-Pass, active when < 21500Hz & below Nyquist)
        if (localLpf < 21500 && localLpf < sr * 0.47f) {
            computeLowPassFilter(s, IDX_LPF, sr, localLpf, 0.7071f);
            s.filterActive[IDX_LPF] = true;
            anyFilter = true;
        } else {
            s.filterActive[IDX_LPF] = false;
        }

        float totalLowBoostDb = Math.max(0f, lowStackDb);
        s.totalBassBoostDb = (localPadMode != PAD_BASS_KILL) ? totalLowBoostDb : 0f;
        s.bassCompensationDb = (totalLowBoostDb > 4.0f && localPadMode != PAD_BASS_KILL)
                ? Math.min(3.4f, (totalLowBoostDb - 4.0f) * 0.18f)
                : 0f;
        float maxPosBandDb = 0f;
        if (localEq) {
            for (int i = 0; i < BAND_COUNT; i++) {
                if (localBands[i] > maxPosBandDb) maxPosBandDb = localBands[i];
            }
        }
        float tubeReserveDb = Math.min(9.0f, Math.max(0f,
                s.totalBassBoostDb * 0.35f + maxPosBandDb * 0.25f - 2.5f));
        s.activeTubeHeadroom = (float) Math.pow(10.0, -tubeReserveDb / 20.0);

        // Dynamic Anti-Mud Guard (210Hz, Q=1.22) + Band-Limited Pure 2nd-Harmonic Sub-Bass Warmth (tapers at extreme drive)
        float driveTaper = combinedSubDrive > 0.55f ? Math.max(0.28f, 1.0f - (combinedSubDrive - 0.55f) * 1.35f) : 1.0f;
        float synthScale = (localSubHarmPct / 100.0f) * (localSpeaker ? 0.12f : 0.20f) * driveTaper;
        s.activeSubHarmonicAmount = localPadMode != PAD_BASS_KILL
                ? Math.max(combinedSubDrive > 0.05f ? (combinedSubDrive * (localSpeaker ? 0.05f : 0.085f) * driveTaper) : 0f, synthScale)
                : 0f;

        if (combinedSubDrive > 0.10f && localPadMode != PAD_BASS_KILL) {
            float mudCutDb = -0.9f - 4.7f * ((combinedSubDrive - 0.10f) / 0.90f);
            computePeakingFilter(s, IDX_BASS_MUD_GUARD, sr, 210f, 1.22f, mudCutDb);
            s.filterActive[IDX_BASS_MUD_GUARD] = true;
            anyFilter = true;
        } else {
            s.filterActive[IDX_BASS_MUD_GUARD] = false;
        }

        // [15] Purification Treble Clarity High-Shelf (+0..+12dB at 6.8kHz)
        if (localTrebleClarity >= 0.1f && CLARITY_HIGH_SHELF_HZ < sr * 0.46f) {
            computeHighShelfFilter(s, IDX_TREBLE_CLARITY, sr, CLARITY_HIGH_SHELF_HZ, 0.78f, localTrebleClarity);
            s.filterActive[IDX_TREBLE_CLARITY] = true;
            anyFilter = true;
        } else {
            s.filterActive[IDX_TREBLE_CLARITY] = false;
        }

        // [16] DJ Dual-Filter Sweep (-100 LPF .. 0 Flat .. +100 HPF)
        if (localDjFilter < -3) {
            float amt = Math.min(1f, (-localDjFilter - 3) / 97f);
            float cutoff = (float) (18000.0 * Math.pow(140.0 / 18000.0, amt));
            cutoff = Math.min(sr * 0.46f, Math.max(120f, cutoff));
            computeLowPassFilter(s, IDX_DJ_FILTER, sr, cutoff, 1.55f);
            s.filterActive[IDX_DJ_FILTER] = true;
            anyFilter = true;
        } else if (localDjFilter > 3) {
            float amt = Math.min(1f, (localDjFilter - 3) / 97f);
            float cutoff = (float) (32.0 * Math.pow(6200.0 / 32.0, amt));
            cutoff = Math.min(sr * 0.42f, Math.max(30f, cutoff));
            computeHighPassFilter(s, IDX_DJ_FILTER, sr, cutoff, 1.55f);
            s.filterActive[IDX_DJ_FILTER] = true;
            anyFilter = true;
        } else {
            s.filterActive[IDX_DJ_FILTER] = false;
        }

        // [17] Analog Tape Warmth gentle high-frequency rolloff
        if (localTubeOn && localTapeWarmth > 4 && 8500f < sr * 0.46f) {
            computeHighShelfFilter(s, IDX_TAPE_WARMTH, sr, 8500f, 0.65f, -4.5f * (localTapeWarmth / 100f));
            s.filterActive[IDX_TAPE_WARMTH] = true;
            anyFilter = true;
        } else {
            s.filterActive[IDX_TAPE_WARMTH] = false;
        }

        // [18..19] Performance Pad Mode Filters
        if (localPadMode == PAD_BASS_KILL) {
            computeHighPassFilter(s, IDX_PAD_A, sr, Math.min(sr * 0.35f, 185f), 0.85f);
            s.filterActive[IDX_PAD_A] = true;
            s.filterActive[IDX_PAD_B] = false;
            anyFilter = true;
        } else if (localPadMode == PAD_VOCAL_FOCUS) {
            computePeakingFilter(s, IDX_PAD_A, sr, Math.min(sr * 0.4f, 2400f), 0.9f, 5.0f);
            s.filterActive[IDX_PAD_A] = true;
            s.filterActive[IDX_PAD_B] = false;
            anyFilter = true;
        } else if (localPadMode == PAD_LOFI_RADIO) {
            computeHighPassFilter(s, IDX_PAD_A, sr, Math.min(sr * 0.35f, 360f), 0.8f);
            computeLowPassFilter(s, IDX_PAD_B, sr, Math.min(sr * 0.44f, 3600f), 0.9f);
            s.filterActive[IDX_PAD_A] = true;
            s.filterActive[IDX_PAD_B] = true;
            anyFilter = true;
        } else {
            s.filterActive[IDX_PAD_A] = false;
            s.filterActive[IDX_PAD_B] = false;
        }

        // [20..22] Harman Target Calibration Curve (+3.8dB sub-shelf @ 90Hz, -1.0dB 350Hz box cleanup, +2.4dB 3kHz presence)
        if (localHarman && 3200f < sr * 0.45f) {
            computeLowShelfFilter(s, IDX_HARMAN_LOW, sr, 90f, 0.82f, 3.8f);
            computePeakingFilter(s, IDX_HARMAN_MID, sr, 350f, 1.1f, -1.0f);
            computePeakingFilter(s, IDX_HARMAN_HIGH, sr, 3000f, 0.85f, 2.4f);
            s.filterActive[IDX_HARMAN_LOW] = true;
            s.filterActive[IDX_HARMAN_MID] = true;
            s.filterActive[IDX_HARMAN_HIGH] = true;
            anyFilter = true;
        } else {
            s.filterActive[IDX_HARMAN_LOW] = false;
            s.filterActive[IDX_HARMAN_MID] = false;
            s.filterActive[IDX_HARMAN_HIGH] = false;
        }

        // [23..24] 4K Ultra-HD Audio Purifier: clean 300Hz boxiness scoop + 8.6kHz crystal air shelf (lifts old/low-bitrate MP3s cleanly)
        if (local4k && 8600f < sr * 0.46f) {
            computePeakingFilter(s, IDX_4K_BOX_CLEAN, sr, 300f, 1.15f, localSpeaker ? -1.8f : -1.35f);
            computeHighShelfFilter(s, IDX_4K_AIR_SHELF, sr, 8600f, 0.70f, localSpeaker ? 2.0f : 2.6f);
            s.filterActive[IDX_4K_BOX_CLEAN] = true;
            s.filterActive[IDX_4K_AIR_SHELF] = true;
            anyFilter = true;
        } else {
            s.filterActive[IDX_4K_BOX_CLEAN] = false;
            s.filterActive[IDX_4K_AIR_SHELF] = false;
        }

        // [25..26] Night Whisper Fletcher-Munson Contour (+4.2dB @ 62Hz + +2.8dB @ 8.2kHz)
        if (localNightWhisper && 8200f < sr * 0.46f) {
            computeLowShelfFilter(s, IDX_NIGHT_LOW, sr, 62f, 0.76f, 4.2f);
            computeHighShelfFilter(s, IDX_NIGHT_HIGH, sr, 8200f, 0.74f, 2.8f);
            s.filterActive[IDX_NIGHT_LOW] = true;
            s.filterActive[IDX_NIGHT_HIGH] = true;
            anyFilter = true;
        } else {
            s.filterActive[IDX_NIGHT_LOW] = false;
            s.filterActive[IDX_NIGHT_HIGH] = false;
        }

        // [27] Ambient Noise Adaptive Clarity (+0..+5.5dB @ 2.7kHz presence band)
        if (localAmbientClarity > 3 && 2700f < sr * 0.45f) {
            float clarityDb = 5.5f * (localAmbientClarity / 100.0f);
            computePeakingFilter(s, IDX_AMBIENT_CLARITY, sr, 2700f, 1.05f, clarityDb);
            s.filterActive[IDX_AMBIENT_CLARITY] = true;
            anyFilter = true;
        } else {
            s.filterActive[IDX_AMBIENT_CLARITY] = false;
        }

        // [28] Beat-Synced DJ Crossfade High-Pass Sweep (32Hz..2100Hz smooth sweep-out)
        if (localXfadeSweep > 0.02f) {
            float cutoff = (float) (32.0 * Math.pow(2100.0 / 32.0, localXfadeSweep));
            cutoff = Math.min(sr * 0.42f, Math.max(30f, cutoff));
            computeHighPassFilter(s, IDX_XFADE_HPF, sr, cutoff, 1.05f);
            s.filterActive[IDX_XFADE_HPF] = true;
            anyFilter = true;
        } else {
            s.filterActive[IDX_XFADE_HPF] = false;
        }

        // [30..31] ISO 226 Equal-Loudness Contour Compensation (adapts low/air tilt to output volume scale)
        if (localIsoLoud && localVolScale < 0.88f && 9200f < sr * 0.46f) {
            float amt = Math.max(0f, Math.min(1f, (0.88f - localVolScale) / 0.72f));
            computeLowShelfFilter(s, IDX_ISO_LOW, sr, 75f, 0.78f, amt * 4.8f);
            computeHighShelfFilter(s, IDX_ISO_HIGH, sr, 9200f, 0.75f, amt * 2.4f);
            s.filterActive[IDX_ISO_LOW] = true;
            s.filterActive[IDX_ISO_HIGH] = true;
            anyFilter = true;
        } else {
            s.filterActive[IDX_ISO_LOW] = false;
            s.filterActive[IDX_ISO_HIGH] = false;
        }

        // [32..33] Spectral Harshness Auto-Notch (~3.25kHz) & Ear Fatigue Guard (~5.8kHz)
        if (localSpectralNotch && 3250f < sr * 0.45f) {
            computePeakingFilter(s, IDX_HARSH_NOTCH, sr, 3250f, 2.2f, -2.2f);
            s.filterActive[IDX_HARSH_NOTCH] = true;
            anyFilter = true;
        } else {
            s.filterActive[IDX_HARSH_NOTCH] = false;
        }
        if (localFatigueGuard && 5800f < sr * 0.46f) {
            computeHighShelfFilter(s, IDX_FATIGUE_SHELF, sr, 5800f, 0.72f, -1.6f);
            s.filterActive[IDX_FATIGUE_SHELF] = true;
            s.liveFatigueGuardAttenDb = -1.6f;
            anyFilter = true;
        } else {
            s.filterActive[IDX_FATIGUE_SHELF] = false;
            s.liveFatigueGuardAttenDb = 0f;
        }

        int compactCount = 0;
        for (int f = 0; f < FILTER_COUNT; f++) {
            if (s.filterActive[f]) {
                s.activeFilterIndices[compactCount++] = f;
            }
        }
        s.activeFilterCount = compactCount;

        // ---- Automatic gain staging -------------------------------------------
        // Measure the true peak magnitude response of the whole active biquad chain
        // (128-point log grid, only on parameter change) instead of guessing from knob
        // positions, then add predicted post-chain boosts. The preamp takes that boost
        // off BEFORE the chain (minus a dynamics allowance the compressor/sub-limiter
        // can absorb cleanly), so no internal stage ever clips; makeup puts part of it
        // back after dynamics, and the always-on limiter + adaptive makeup back-off
        // settle max settings at max clean energy instead of constant limiting.
        float staticPeakDb = 0f;
        if (compactCount > 0) {
            double logMin = Math.log(20.0);
            double logMax = Math.log(Math.min(18000.0, sr * 0.46));
            for (int p = 0; p < 128; p++) {
                double freq = Math.exp(logMin + (logMax - logMin) * p / 127.0);
                double w = 2.0 * Math.PI * freq / sr;
                double cosW = Math.cos(w);
                double sinW = Math.sin(w);
                double cos2W = cosW * cosW - sinW * sinW;
                double sin2W = 2.0 * sinW * cosW;
                double totalDb = 0.0;
                for (int a = 0; a < compactCount; a++) {
                    int idx = s.activeFilterIndices[a];
                    double numRe = s.b0[idx] + s.b1[idx] * cosW + s.b2[idx] * cos2W;
                    double numIm = -(s.b1[idx] * sinW + s.b2[idx] * sin2W);
                    double denRe = 1.0 + s.a1[idx] * cosW + s.a2[idx] * cos2W;
                    double denIm = -(s.a1[idx] * sinW + s.a2[idx] * sin2W);
                    double magSq = (numRe * numRe + numIm * numIm)
                            / Math.max(1e-12, denRe * denRe + denIm * denIm);
                    totalDb += 10.0 * Math.log10(Math.max(1e-9, magSq));
                }
                if (totalDb > staticPeakDb) staticPeakDb = (float) totalDb;
            }
        }
        // NOTE: manual Gain is deliberately NOT in postBoostDb. It is applied after
        // dynamics (postChannelLinearGain), so it cannot clip internal stages;
        // counting it here double-compensated it (preamp cut it, makeup restored
        // a third, knob felt dead) while the limiter already bounds its peak.
        float postBoostDb = loudDb
                + (s.stereoWidthMultiplier > 1f
                        ? (float) (20.0 * Math.log10((1.0 + s.stereoWidthMultiplier) * 0.5)) : 0f)
                + Math.max(0f, 20.0f * (float) Math.log10(Math.max(s.activeStemVoice,
                        Math.max(s.activeStemInst, s.activeStemBass))))
                + (s.activeTransientAttack > 0f ? s.activeTransientAttack * 3.8f : 0f)
                + s.activeSubHarmonicAmount * 4.0f
                + (s.activeMultiband ? s.activeMultibandDrive * 3.0f : 0f)
                + (s.activeUltraHd4k ? 0.5f : 0f)
                + (s.activeCrossfeed ? 1.0f : 0f)
                + (s.activeReverb ? 1.0f : 0f)
                + (s.padMakeupGain > 1f ? 20.0f * (float) Math.log10(s.padMakeupGain) : 0f);
        float predictedPeakDb = Math.min(40f, staticPeakDb + postBoostDb);
        float dynamicsAllowanceDb = Math.min(3.0f,
                Math.max(0f, (s.activeCompRatio - 1.0f) * 0.6f)
                        + (s.activeCompThreshDb < -18f ? 1.0f : 0f));
        s.activePreCompDb = Math.max(0f, Math.min(PRE_COMP_MAX_DB, predictedPeakDb - dynamicsAllowanceDb));
        // Restore most of the pre-compensation after dynamics; the look-ahead
        // limiter is the peak safety. Restoring only 32% (cap 5.5 dB) made
        // maximum-power settings quieter than bypass (net -11..-28 dB).
        // Input-referred compressor threshold: the detector sits AFTER the
        // pre-compensation trim, so without this the trim (often 10-25dB at
        // high bass/EQ settings) pushed the detector under a fixed threshold
        // and the compressor never engaged while makeup + limiter did all the
        // work (COMP 100% yet GR 0.0, LIM -12dB on device). Lowering the
        // threshold by the trim restores the user's intended threshold
        // relative to the input. The shift uses the SAME cap as the trim
        // (PRE_COMP_MAX_DB): activePreCompDb is already clamped to it, so
        // threshold shift == trim exactly at every setting.
        s.activeCompThreshDb -= s.activePreCompDb;
        s.activeMakeupDb = Math.min(MAKEUP_MAX_DB, s.activePreCompDb * 0.75f);
        s.activeMakeupGain = (float) Math.pow(10.0, s.activeMakeupDb / 20.0);
        s.preStageHeadroomGain *= (float) Math.pow(10.0, -s.activePreCompDb / 20.0);

        // While DSP is engaged (not master bypass) the safety limiter is
        // always in the final path (s.activeLimiterCeilingLinear < 0.99 below),
        // even if every tone/dynamics stage above is off — so this is true
        // whenever not bypassed, and offload must never skip it.
        s.anyDspActive = anyFilter
                || s.activeSubHarmonicAmount > 0.01f
                || s.activeBassMonoMaker
                || Math.abs(s.activeTransientAttack) > 0.02f
                || s.activeSpectralNotchGuard
                || s.activeEarFatigueGuard
                || Math.abs(s.stereoWidthMultiplier - 1.0f) > 0.01f
                || Math.abs(s.preAmpGain - 1.0f) > 0.01f
                || Math.abs(s.leftChannelLinearGain - 1.0f) > 0.005f
                || Math.abs(s.rightChannelLinearGain - 1.0f) > 0.005f
                || Math.abs(s.padMakeupGain - 1.0f) > 0.01f
                || s.activeSpatial8d
                || s.activeNoiseGate
                || s.activeNoiseReduction
                || s.activeUltraHd4k
                || s.activeAntiCrackle
                || s.activeAutoBalance
                || s.activeNightWhisper
                || s.activeStemMix
                || s.activeCompRatio > 1.02f
                || s.activeAutoGain
                || s.activeTubeEnabled
                || s.activeCrossfeed
                || s.activeReverb
                || s.activeMultiband
                || s.activeDeEsser
                || s.activeVocalRemover
                || s.activeStutterDiv > 0
                || s.activeLimiterCeilingLinear < 0.99f;
    }

    private void computePeakingFilter(CoeffState s, int idx, int sr, float freqHz, float q, float gainDb) {
        double aAmp = Math.pow(10.0, gainDb / 40.0);
        double w0 = 2.0 * Math.PI * freqHz / sr;
        double cosW0 = Math.cos(w0);
        double sinW0 = Math.sin(w0);
        double alpha = sinW0 / (2.0 * q);

        double nb0 = 1.0 + alpha * aAmp;
        double nb1 = -2.0 * cosW0;
        double nb2 = 1.0 - alpha * aAmp;
        double na0 = 1.0 + alpha / aAmp;
        double na1 = -2.0 * cosW0;
        double na2 = 1.0 - alpha / aAmp;

        storeNormalizedBiquad(s, idx, nb0, nb1, nb2, na0, na1, na2);
    }

    private void computeLowShelfFilter(CoeffState s, int idx, int sr, float freqHz, float slope, float gainDb) {
        double aAmp = Math.pow(10.0, gainDb / 40.0);
        double w0 = 2.0 * Math.PI * freqHz / sr;
        double cosW0 = Math.cos(w0);
        double sinW0 = Math.sin(w0);
        double alpha = sinW0 / 2.0 * Math.sqrt((aAmp + 1.0 / aAmp) * (1.0 / slope - 1.0) + 2.0);
        double twoSqrtAAlpha = 2.0 * Math.sqrt(aAmp) * alpha;

        double nb0 = aAmp * ((aAmp + 1.0) - (aAmp - 1.0) * cosW0 + twoSqrtAAlpha);
        double nb1 = 2.0 * aAmp * ((aAmp - 1.0) - (aAmp + 1.0) * cosW0);
        double nb2 = aAmp * ((aAmp + 1.0) - (aAmp - 1.0) * cosW0 - twoSqrtAAlpha);
        double na0 = (aAmp + 1.0) + (aAmp - 1.0) * cosW0 + twoSqrtAAlpha;
        double na1 = -2.0 * ((aAmp - 1.0) + (aAmp + 1.0) * cosW0);
        double na2 = (aAmp + 1.0) + (aAmp - 1.0) * cosW0 - twoSqrtAAlpha;

        storeNormalizedBiquad(s, idx, nb0, nb1, nb2, na0, na1, na2);
    }

    private void computeHighShelfFilter(CoeffState s, int idx, int sr, float freqHz, float slope, float gainDb) {
        double aAmp = Math.pow(10.0, gainDb / 40.0);
        double w0 = 2.0 * Math.PI * freqHz / sr;
        double cosW0 = Math.cos(w0);
        double sinW0 = Math.sin(w0);
        double alpha = sinW0 / 2.0 * Math.sqrt((aAmp + 1.0 / aAmp) * (1.0 / slope - 1.0) + 2.0);
        double twoSqrtAAlpha = 2.0 * Math.sqrt(aAmp) * alpha;

        double nb0 = aAmp * ((aAmp + 1.0) + (aAmp - 1.0) * cosW0 + twoSqrtAAlpha);
        double nb1 = -2.0 * aAmp * ((aAmp - 1.0) + (aAmp + 1.0) * cosW0);
        double nb2 = aAmp * ((aAmp + 1.0) + (aAmp - 1.0) * cosW0 - twoSqrtAAlpha);
        double na0 = (aAmp + 1.0) - (aAmp - 1.0) * cosW0 + twoSqrtAAlpha;
        double na1 = 2.0 * ((aAmp - 1.0) - (aAmp + 1.0) * cosW0);
        double na2 = (aAmp + 1.0) - (aAmp - 1.0) * cosW0 - twoSqrtAAlpha;

        storeNormalizedBiquad(s, idx, nb0, nb1, nb2, na0, na1, na2);
    }

    private void computeHighPassFilter(CoeffState s, int idx, int sr, float freqHz, float q) {
        double w0 = 2.0 * Math.PI * freqHz / sr;
        double cosW0 = Math.cos(w0);
        double sinW0 = Math.sin(w0);
        double alpha = sinW0 / (2.0 * q);

        double nb0 = (1.0 + cosW0) * 0.5;
        double nb1 = -(1.0 + cosW0);
        double nb2 = (1.0 + cosW0) * 0.5;
        double na0 = 1.0 + alpha;
        double na1 = -2.0 * cosW0;
        double na2 = 1.0 - alpha;

        storeNormalizedBiquad(s, idx, nb0, nb1, nb2, na0, na1, na2);
    }

    private void computeLowPassFilter(CoeffState s, int idx, int sr, float freqHz, float q) {
        double w0 = 2.0 * Math.PI * freqHz / sr;
        double cosW0 = Math.cos(w0);
        double sinW0 = Math.sin(w0);
        double alpha = sinW0 / (2.0 * q);

        double nb0 = (1.0 - cosW0) * 0.5;
        double nb1 = 1.0 - cosW0;
        double nb2 = (1.0 - cosW0) * 0.5;
        double na0 = 1.0 + alpha;
        double na1 = -2.0 * cosW0;
        double na2 = 1.0 - alpha;

        storeNormalizedBiquad(s, idx, nb0, nb1, nb2, na0, na1, na2);
    }

    private void storeNormalizedBiquad(CoeffState s, int idx, double nb0, double nb1, double nb2, double na0, double na1, double na2) {
        double invA0 = 1.0 / na0;
        s.b0[idx] = nb0 * invA0;
        s.b1[idx] = nb1 * invA0;
        s.b2[idx] = nb2 * invA0;
        s.a1[idx] = na1 * invA0;
        s.a2[idx] = na2 * invA0;
    }

    private static int bytesPerSampleFor(int encoding) {
        switch (encoding) {
            case C.ENCODING_PCM_8BIT:
                return 1;
            case C.ENCODING_PCM_16BIT:
                return 2;
            case C.ENCODING_PCM_24BIT:
                return 3;
            case C.ENCODING_PCM_32BIT:
            case C.ENCODING_PCM_FLOAT:
                return 4;
            default:
                return 0;
        }
    }

    /** Decodes one sample; non-finite float samples become silence, never poison. */
    private static float readSample(ByteBuffer buffer, int offset, int encoding) {
        switch (encoding) {
            case C.ENCODING_PCM_FLOAT: {
                float v = buffer.getFloat(offset);
                return Float.isFinite(v) ? v : 0f;
            }
            case C.ENCODING_PCM_24BIT: {
                int b0 = buffer.get(offset) & 0xFF;
                int b1 = buffer.get(offset + 1) & 0xFF;
                int b2 = buffer.get(offset + 2);
                return ((b2 << 16) | (b1 << 8) | b0) / 8388608.0f;
            }
            case C.ENCODING_PCM_32BIT:
                return buffer.getInt(offset) / 2147483648.0f;
            case C.ENCODING_PCM_8BIT:
                return ((buffer.get(offset) & 0xFF) - 128) / 128.0f;
            case C.ENCODING_PCM_16BIT:
            default:
                return buffer.getShort(offset) / 32768.0f;
        }
    }

    /** Encodes one sample in the input encoding; non-finite values become silence. */
    private void writeSample(ByteBuffer out, float value, int encoding) {
        float v = Float.isFinite(value) ? value : 0f;
        switch (encoding) {
            case C.ENCODING_PCM_FLOAT:
                out.putFloat(v);
                break;
            case C.ENCODING_PCM_24BIT: {
                int s24 = Math.round(v * 8388607.0f + nextTpdfDither());
                s24 = Math.max(-8388608, Math.min(8388607, s24));
                out.put((byte) (s24 & 0xFF));
                out.put((byte) ((s24 >> 8) & 0xFF));
                out.put((byte) ((s24 >> 16) & 0xFF));
                break;
            }
            case C.ENCODING_PCM_32BIT: {
                long s32 = Math.round(v * 2147483647.0 + nextTpdfDither());
                out.putInt((int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, s32)));
                break;
            }
            case C.ENCODING_PCM_8BIT: {
                int s8 = Math.round(v * 127.0f + nextTpdfDither()) + 128;
                out.put((byte) Math.max(0, Math.min(255, s8)));
                break;
            }
            case C.ENCODING_PCM_16BIT:
            default: {
                int s16 = Math.round(v * 32767.0f + nextTpdfDither());
                out.putShort((short) Math.max(-32768, Math.min(32767, s16)));
                break;
            }
        }
    }

    @Override
    public void queueInput(ByteBuffer inputBuffer) {
        if (inputBuffer.remaining() <= 0) return;
        // audioBusy tells the UI thread not to touch coefficients while a buffer is being processed
        audioBusy = true;
        try {
            queueInputInternal(inputBuffer);
        } finally {
            audioBusy = false;
        }
    }

    private void queueInputInternal(ByteBuffer inputBuffer) {
        int remaining = inputBuffer.remaining();
        if (remaining <= 0) return;

        applyPendingCoefficients();

        ByteBuffer out = replaceOutputBuffer(remaining);
        if (!anyDspActive) {
            // True passthrough (master bypass): measure IN == OUT from the
            // decoded samples without altering a single byte of the copy.
            {
                int ch = Math.max(1, inputAudioFormat.channelCount);
                int enc = inputAudioFormat.encoding;
                int bps = bytesPerSampleFor(enc);
                if (bps > 0) {
                    ByteOrder keepOrder = inputBuffer.order();
                    inputBuffer.order(ByteOrder.LITTLE_ENDIAN);
                    int start = inputBuffer.position();
                    int frameBytesPt = ch * bps;
                    int framesPt = remaining / frameBytesPt;
                    double sq = 0.0;
                    for (int i = 0; i < framesPt * ch; i++) {
                        float v = readSample(inputBuffer, start + i * bps, enc);
                        sq += (double) v * v;
                    }
                    inputBuffer.order(keepOrder);
                    publishInOutRms(sq, sq, (long) framesPt * ch, framesPt);
                }
            }
            if (prevAnyDspActive) {
                resetFilterStates();
                prevAnyDspActive = false;
            }
            dspWetMix = 0.0f;
            if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) {
                ByteOrder origOrder = inputBuffer.order();
                inputBuffer.order(ByteOrder.LITTLE_ENDIAN);
                out.order(ByteOrder.LITTLE_ENDIAN);
                int pos = inputBuffer.position();
                int limit = inputBuffer.limit();
                while (pos + 4 <= limit) {
                    float v = inputBuffer.getFloat(pos);
                    out.putFloat(Float.isFinite(v) ? v : 0f);
                    pos += 4;
                }
                while (pos < limit) {
                    out.put(inputBuffer.get(pos));
                    pos++;
                }
                inputBuffer.position(limit);
                inputBuffer.order(origOrder);
            } else {
                out.put(inputBuffer);
            }
            out.flip();
            liveCompReductionDb = 0f;
        liveCompGrNowDb = 0f; liveCompGrAvgDb = 0f; liveCompGrPeakDb = 0f;
        liveCompRatioEst = Float.NaN; liveSaturationGrDb = Float.NaN; liveDynamicsValid = false;
            liveAutoGainDb = 0f;
            liveLimitingDb = 0f;
            liveBroadbandGrDb = 0f;
            liveSubProtectionGrDb = 0f;
            liveLimiterGrSmoothDb = 0f;
            liveTubeGlow = 0f;
            liveMbLowGrDb = 0f;
            liveMbMidGrDb = 0f;
            liveMbHighGrDb = 0f;
            peakWarningLatched = false;
            limiterEngagedLatched = false;
            return;
        }
        if (!prevAnyDspActive) {
            // Reset stale filter/delay states cleanly and fade wet DSP in over ~12ms so DSP LIVE toggle never clicks/pops
            resetFilterStates();
            dspWetMix = 0.0f;
            prevAnyDspActive = true;
        }

        playbackActive = true;
        int effMaxQuality = bluetoothOutputMode ? Math.min(maxQualityLevel, QUALITY_BALANCED) : maxQualityLevel;
        int req = requestedQualityLevel;
        if (req >= 0) {
            applyQualityLevel(Math.min(req, effMaxQuality));
            requestedQualityLevel = -1;
        } else if (qualityLevel > effMaxQuality) {
            applyQualityLevel(effMaxQuality);
        }
        int curQuality = qualityLevel;
        int dec = curQuality >= QUALITY_ULTRA ? 2 : (curQuality == QUALITY_BALANCED ? 4 : 8);
        if (dec != lastCompDecimation) {
            lastCompDecimation = dec;
            for (FastCompBand b : mbBandComp) b.setDec(dec);
            mbLiteComp.setDec(dec);
        }

        final long dspStartNs = System.nanoTime();
        // Stride uses the REAL channel count (extra channels pass through sanitized);
        // truncating it here used to misalign every frame beyond 8 channels.
        int channels = Math.max(1, inputAudioFormat.channelCount);
        int processedChannels = Math.min(MAX_CHANNELS, channels);
        int encoding = inputAudioFormat.encoding;
        int bytesPerSample = bytesPerSampleFor(encoding);
        int frameBytes = channels * bytesPerSample;
        int frames = frameBytes > 0 ? remaining / frameBytes : 0;

        ByteOrder origInOrder = inputBuffer.order();
        inputBuffer.order(ByteOrder.LITTLE_ENDIAN);
        out.order(ByteOrder.LITTLE_ENDIAN);

        int inPos = inputBuffer.position();

        if (channels == 2) {
            double phaseStep = activeSpatial8d ? (2.0 * Math.PI * 0.16 / Math.max(8000, configuredSampleRate)) : 0.0;
            float maxReductionDb = 0f;
            double compGrSum = 0.0; long compGrCount = 0;
            double ratioEstSum = 0.0; long ratioEstCount = 0;
            double satPreSq = 0.0, satPostSq = 0.0; long satCount = 0;
            float maxLimiterGrDb = 0f;
            float maxProtectionGrDb = 0f;
            float maxSubProtectionGrDb = 0f;
            float peakTubeLevel = 0f;
            float maxMbLowGr = 0f;
            float maxMbMidGr = 0f;
            float maxMbHighGr = 0f;
            if (activeReverb && !reverbBuffersInitialized) {
                ensureReverbBuffers();
            }
            if (activeStutterDiv > 0) {
                ensureStutterBuffers(configuredSampleRate);
                if (prevActiveStutterDiv == 0) {
                    stutterWritePos = 0;
                    stutterReadPos = 0;
                    stutterCapturedFrames = 0;
                }
            } else {
                stutterCapturedFrames = 0;
                stutterWritePos = 0;
                stutterReadPos = 0;
            }
            prevActiveStutterDiv = activeStutterDiv;

            // This stereo path only runs while DSP is engaged (master bypass
            // took the passthrough branch above): DC blocker + look-ahead
            // safety limiter are always in the path here.
            boolean needDcClean = true;
            final boolean lookaheadLimiterOn = true;
            // Protection gain-law selection. Anti-crackle ON (default, and always
            // in bypass): anti-pumping laws -- long hold, slow capped release,
            // lower sub share so bass is absorbed in the low band. OFF: faster
            // legacy hold/release and a higher sub share (more punch, more GR
            // movement); the safety ceiling is identical either way.
            final boolean antiPump = activeAntiCrackle;
            final float srF = Math.max(8000, configuredSampleRate);
            final float subGainAtkCoeff = antiPump ? subDynGainAttackCoeff : subDynAttackCoeff;
            final float subGainFastAtkCoeff = antiPump ? subDynGainFastAttackCoeff : subDynFastAttackCoeff;
            final float subGainRelCoeff = antiPump ? subDynGainReleaseCoeff : subDynReleaseCoeffLegacy;
            final float subEnvRelCoeff = antiPump ? subDynEnvReleaseCoeff : subDynReleaseCoeffLegacy;
            final int subHoldSamp = antiPump ? subHoldSamples : limHoldLegacySamples;
            final float subAtkStepMin = antiPump ? subAttackStepMinFactor : 0f;
            final float subRelStepMax = antiPump ? subReleaseStepMaxFactor : subReleaseStepMaxFactorLegacy;
            final float protShare = (activeSpeakerOutput ? 0.54f : 0.62f) + (antiPump ? 0f : 0.08f);
            final int protHoldSamp = antiPump ? subHoldSamples : limHoldLegacySamples;
            final float protRelCoeff = antiPump ? subDynGainReleaseCoeff : subDynReleaseCoeffLegacy;
            final float protRelCapPerSample = (antiPump ? 7.0f : 18.0f) / srF;
            final int limHoldSamp = antiPump ? limHoldSamples : limHoldLegacySamples;
            final float limRelCoeff = antiPump ? limReleaseCoeff : limReleaseCoeffLegacy;
            final float limRelCapPerSample = (antiPump ? 8.0f : 20.0f) / srF;
            final float limRelCapDeepPerSample = (antiPump ? 5.0f : 20.0f) / srF;
            final float protAttackCapPerSample = 2500.0f / srF;
            double subBassSqSum = 0.0;
            float subBassPeak = 0f;
            double inSqSum = 0.0;
            double outSqSum = 0.0;

            consumeNormResetIfPending();
            updateNormDesiredGain();
            final boolean normMeasureOn = lufsNormEnabled && !activeBypass;
            final boolean antiMaskOn = antiMaskingEnabled && !activeBypass;
            final double[] lb0 = this.b0;
            final double[] lb1 = this.b1;
            final double[] lb2 = this.b2;
            final double[] la1 = this.a1;
            final double[] la2 = this.a2;
            final double[] lz1L = this.z1L;
            final double[] lz2L = this.z2L;
            final double[] lz1R = this.z1R;
            final double[] lz2R = this.z2R;
            final int[] actIdx = this.activeFilterIndices;
            final int activeCount = this.activeFilterCount;

            for (int f = 0; f < frames; f++) {
                float dryInL = readSample(inputBuffer, inPos, encoding);
                float dryInR = readSample(inputBuffer, inPos + bytesPerSample, encoding);
                inSqSum += (double) dryInL * dryInL + (double) dryInR * dryInR;
                dryDelayL[dryDelayIdx] = dryInL;
                dryDelayR[dryDelayIdx] = dryInR;
                int dryReadIdx = (dryDelayIdx - 2 * limLookaheadDelay) & 2047;
                float dryL = dryDelayL[dryReadIdx];
                float dryR = dryDelayR[dryReadIdx];
                dryDelayIdx = (dryDelayIdx + 1) & 2047;
                float l = dryInL;
                float r = dryInR;
                inPos += frameBytes;

                // 0. BPM Beat Repeat / Stutter Loop Grain (0 CPU/RAM when OFF)
                if (activeStutterDiv > 0 && stutterBufL != null && targetStutterFrames > 0) {
                    if (stutterCapturedFrames < targetStutterFrames) {
                        stutterBufL[stutterWritePos] = l;
                        stutterBufR[stutterWritePos] = r;
                        stutterWritePos++;
                        stutterCapturedFrames++;
                    } else {
                        int idx = stutterReadPos % targetStutterFrames;
                        float loopL = stutterBufL[idx];
                        float loopR = stutterBufR[idx];
                        // Micro 96-sample crossfade at grain boundary to prevent clicks
                        if (idx < 96 && targetStutterFrames > 192) {
                            float fade = idx / 96.0f;
                            int tailIdx = targetStutterFrames - 96 + idx;
                            loopL = loopL * fade + stutterBufL[tailIdx] * (1.0f - fade);
                            loopR = loopR * fade + stutterBufR[tailIdx] * (1.0f - fade);
                        }
                        l = loopL;
                        r = loopR;
                        stutterReadPos = (idx + 1) % targetStutterFrames;
                    }
                }

                // 1. Subsonic DC Blocker & Rumble Purifier (64-bit precision eliminates DC offset)
                if (needDcClean) {
                    double dL = l;
                    double dcL = dL - dcPrevIn[0] + dcBlockPole * dcPrevOut[0];
                    dcPrevIn[0] = dL;
                    dcPrevOut[0] = dcL;
                    l = (float) dcL;

                    double dR = r;
                    double dcR = dR - dcPrevIn[1] + dcBlockPole * dcPrevOut[1];
                    dcPrevIn[1] = dR;
                    dcPrevOut[1] = dcR;
                    r = (float) dcR;
                }

                // 1b. Clean Pre-Stage Headroom Trim (prevents internal clipping inside biquad/bass/comp stages)
                smoothPreHeadroom += (preStageHeadroomGain - smoothPreHeadroom) * paramSmoothAlpha;
                l *= smoothPreHeadroom;
                r *= smoothPreHeadroom;

                // 2. 64-bit Double Active Biquad Chain (flat 1D stereo states + zero-branch anti-denormal offset)
                double l64 = l + 1e-24;
                double r64 = r - 1e-24;
                for (int a = 0; a < activeCount; a++) {
                    int idx = actIdx[a];
                    double db0 = lb0[idx], db1 = lb1[idx], db2 = lb2[idx], da1 = la1[idx], da2 = la2[idx];

                    double yL = db0 * l64 + lz1L[idx];
                    lz1L[idx] = db1 * l64 - da1 * yL + lz2L[idx];
                    lz2L[idx] = db2 * l64 - da2 * yL;
                    l64 = yL;

                    double yR = db0 * r64 + lz1R[idx];
                    lz1R[idx] = db1 * r64 - da1 * yR + lz2R[idx];
                    lz2R[idx] = db2 * r64 - da2 * yR;
                    r64 = yR;
                }
                l = (float) l64;
                r = (float) r64;

                // 2a. Zero-Delay Complementary LR2 (<135Hz) Low / Main Split + Band-Limited Pure-Even Sub-Harmonic Warmth
                // LR2 (Q=0.5) complementary LP + inverted HP sums to exact 1st-order all-pass (|H| == 1.0, -12dB/oct separation)
                syncSplitL.process(l);
                syncSplitR.process(r);
                float syncLowL = syncSplitL.low;
                float syncLowR = syncSplitR.low;
                float syncMainL = syncSplitL.high;
                float syncMainR = syncSplitR.high;

                if (activeSubHarmonicAmount > 0.005f) {
                    float subL = syncLowL;
                    float subR = syncLowR;
                    float absSub = Math.max(Math.abs(subL), Math.abs(subR));
                    subHarmEnv += (absSub - subHarmEnv) * (absSub > subHarmEnv ? subDynAttackCoeff : subDynEnvReleaseCoeff);
                    float invEnv = 1.0f / Math.max(0.22f, subHarmEnv * 1.45f);
                    // Soft-normalize without hard clipping corners so transient hits do not generate harsh buzz harmonics
                    float rawNormL = subL * invEnv;
                    float rawNormR = subR * invEnv;
                    float normL = rawNormL / (1.0f + 0.45f * Math.abs(rawNormL));
                    float normR = rawNormR / (1.0f + 0.45f * Math.abs(rawNormR));
                    // 2-pole (-12dB/oct @ 112Hz) band-limited pure 2nd-harmonic warmth so mids/vocals stay crystal clear
                    float sqL = normL * normL * Math.min(0.55f, subHarmEnv);
                    float sqR = normR * normR * Math.min(0.55f, subHarmEnv);
                    subHarmDcL += (sqL - subHarmDcL) * subHarmDcAlpha;
                    subHarmDcR += (sqR - subHarmDcR) * subHarmDcAlpha;
                    float harmL = sqL - subHarmDcL;
                    float harmR = sqR - subHarmDcR;
                    subHarmOutLpL += (harmL - subHarmOutLpL) * subHarmOutAlpha;
                    subHarmOutLpR += (harmR - subHarmOutLpR) * subHarmOutAlpha;
                    subHarmOutLp2L += (subHarmOutLpL - subHarmOutLp2L) * subHarmOutAlpha;
                    subHarmOutLp2R += (subHarmOutLpR - subHarmOutLp2R) * subHarmOutAlpha;
                    syncLowL += subHarmOutLp2L * activeSubHarmonicAmount;
                    syncLowR += subHarmOutLp2R * activeSubHarmonicAmount;
                }

                // Early sub-band limiter (LR2 135Hz low band only; main band is
                // untouched here). Threshold is the low band's share of the final
                // ceiling (0.66, speaker 0.52) divided by the expected downstream
                // gain. That estimate must include every later boost -- transient
                // shaper (up to +55%), auto-balance, stem bass, multiband makeup --
                // or the low band arrives hotter than its share and the broadband
                // limiter has to duck the whole spectrum per kick (the reported
                // GR swing). The late look-ahead stage re-checks at final level.
                float downstreamBoost = (1.0f + 0.55f * Math.max(0f, activeTransientAttack))
                        * (activeAutoBalance ? 1.08f : 1.0f)
                        * (activeStemMix ? Math.max(1.0f, activeStemBass) : 1.0f)
                        * (activeMultiband ? 1.0f + 0.30f * activeMultibandDrive : 1.0f);
                float expectedPostGain = Math.max(1.0f,
                        preAmpGain * autoGainMultiplier * padMakeupGain * activeMakeupGain * makeupAdaptGain * manualServoGain
                                * Math.max(postChannelLinearGainL, postChannelLinearGainR) * downstreamBoost
                                * Math.max(1.0f, normGainLinear));
                float subThresh = (activeLimiterCeilingLinear * (activeSpeakerOutput ? 0.52f : 0.66f)) / expectedPostGain;
                float lowAbsPeak = Math.max(Math.abs(syncLowL), Math.abs(syncLowR));
                boolean subFast = lowAbsPeak > subThresh * 1.35f;
                float lowEnvAtk = subFast ? subDynFastAttackCoeff : subDynAttackCoeff;
                subDynEnv += (lowAbsPeak - subDynEnv) * (lowAbsPeak > subDynEnv ? lowEnvAtk : subEnvRelCoeff);
                float targetSubDynGain = subDynEnv > subThresh
                        ? Math.max(0.08f, (subThresh + (subDynEnv - subThresh) * 0.04f) / Math.max(1e-5f, subDynEnv))
                        : 1.0f;
                // Gain law (anti-pump): attack tau 6ms/3ms rate-capped at
                // 1500dB/s, 90ms hold while the envelope is over threshold, then
                // release tau 380ms capped at 7dB/s. The old law chased the
                // envelope with the detector's own 0.55-1.4ms attack and a 165ms
                // linear release, so gain rode each burst onset and bounced back
                // between kicks. First-peak overshoot from the gentler attack is
                // caught by the late look-ahead sub stage, not by ducking main.
                if (targetSubDynGain < subDynGain) {
                    float gAtk = subFast ? subGainFastAtkCoeff : subGainAtkCoeff;
                    float proposed = subDynGain + (targetSubDynGain - subDynGain) * gAtk;
                    float floorStep = subDynGain * subAtkStepMin;
                    subDynGain = proposed > floorStep ? proposed : floorStep;
                    subHoldCounter = subHoldSamp;
                } else if (subHoldCounter > 0) {
                    subHoldCounter--;
                    if (subDynEnv > subThresh) subHoldCounter = subHoldSamp;
                } else {
                    float proposed = subDynGain + (targetSubDynGain - subDynGain) * subGainRelCoeff;
                    float ceilStep = subDynGain * subRelStepMax;
                    subDynGain = proposed < ceilStep ? proposed : ceilStep;
                }
                float earlySubGrDb = 0f;
                if (!activeBypass) {
                    syncLowL *= subDynGain;
                    syncLowR *= subDynGain;
                    if (subDynGain < 0.999f) {
                        earlySubGrDb = -20.0f * fastLog10(Math.max(1e-4f, subDynGain));
                    }
                }

                // 2a-bis. Auto-Balance (Audio ↔ Bass Zero-Delay Sync)
                // Smooth 22ms/240ms envelope tracking prevents sub-cycle amplitude ripple while keeping vocals locked with kick
                if (activeAutoBalance) {
                    float lowPeak = Math.max(Math.abs(syncLowL), Math.abs(syncLowR));
                    float mainPeak = Math.max(Math.abs(syncMainL), Math.abs(syncMainR));
                    autoBalLowEnv += (lowPeak - autoBalLowEnv) * (lowPeak > autoBalLowEnv ? autoBalAttackCoeff : autoBalReleaseCoeff);
                    autoBalMainEnv += (mainPeak - autoBalMainEnv) * (mainPeak > autoBalMainEnv ? autoBalAttackCoeff : autoBalReleaseCoeff);

                    float targetLowG = 1.0f;
                    float targetMainG = 1.0f;
                    if (autoBalMainEnv > 0.025f && autoBalLowEnv > 0.025f) {
                        if (autoBalLowEnv > autoBalMainEnv * 1.15f) {
                            float ratioOver = Math.min(2.4f, autoBalLowEnv / Math.max(0.01f, autoBalMainEnv));
                            targetLowG = Math.max(0.78f, 1.0f - (ratioOver - 1.15f) * 0.16f);
                            targetMainG = Math.min(1.15f, 1.0f + (ratioOver - 1.15f) * 0.12f);
                        } else if (autoBalLowEnv < autoBalMainEnv * 0.46f && bassCompensationDb <= 0.1f) {
                            targetLowG = 1.08f;
                        }
                    } else if (bassCompensationDb > 0.2f && autoBalMainEnv > 0.012f) {
                        targetMainG = Math.min(1.15f, 1.0f + bassCompensationDb * 0.045f);
                    }
                    autoBalLowGain += (targetLowG - autoBalLowGain) * autoBalGainSmoothAlpha;
                    autoBalMainGain += (targetMainG - autoBalMainGain) * autoBalGainSmoothAlpha;
                    syncLowL *= autoBalLowGain;
                    syncLowR *= autoBalLowGain;
                    syncMainL *= autoBalMainGain;
                    syncMainR *= autoBalMainGain;
                } else {
                    autoBalLowGain = 1.0f;
                    autoBalMainGain = 1.0f;
                }

                if (!activeBypass) {
                    // LR2 low+high is an all-pass (unity magnitude, phase shift);
                    // in bypass keep the dry samples bit-transparent here and use
                    // the split only for metering/detectors.
                    l = syncLowL + syncMainL;
                    r = syncLowR + syncMainR;
                }

                // 2a-ter. Dynamic anti-masking EQ (see field docs for the law).
                // Detector reads the post-EQ/bass-boost signal (masking as
                // heard); the bounded 320Hz peaking cut is serial, before
                // tube/compressor, so dynamics downstream see the cleaned
                // mud region instead of reacting to it.
                if (antiMaskOn || amCutDb > 0.005f) {
                    if (antiMaskOn) {
                        amBassLpL += (l - amBassLpL) * amBassLpAlpha;
                        amBassLpR += (r - amBassLpR) * amBassLpAlpha;
                        amVoiceLoL += (l - amVoiceLoL) * amVoiceLoAlpha;
                        amVoiceLoR += (r - amVoiceLoR) * amVoiceLoAlpha;
                        amVoiceHiL += (l - amVoiceHiL) * amVoiceHiAlpha;
                        amVoiceHiR += (r - amVoiceHiR) * amVoiceHiAlpha;
                        float vL = amVoiceHiL - amVoiceLoL;
                        float vR = amVoiceHiR - amVoiceLoR;
                        float bassP = 0.5f * (amBassLpL * amBassLpL + amBassLpR * amBassLpR);
                        float voiceP = 0.5f * (vL * vL + vR * vR);
                        amBassPower += (bassP - amBassPower) * amPowerAlpha;
                        amVoicePower += (voiceP - amVoicePower) * amPowerAlpha;
                    }
                    if (++amCtrlCounter >= ANTI_MASK_CTRL_SAMPLES) {
                        amCtrlCounter = 0;
                        updateAntiMaskingControl();
                    }
                    if (amCutDb > 0.005f) {
                        double yL = amB0 * l + amZ1L;
                        amZ1L = amB1 * l - amA1 * yL + amZ2L;
                        amZ2L = amB2 * l - amA2 * yL;
                        double yR = amB0 * r + amZ1R;
                        amZ1R = amB1 * r - amA1 * yR + amZ2R;
                        amZ2R = amB2 * r - amA2 * yR;
                        l = (float) yL;
                        r = (float) yR;
                    } else {
                        // Keep DF2T state tracking the signal at unity so
                        // re-engaging the cut never clicks.
                        amZ1L = (amB1 - amA1) * l + amZ2L;
                        amZ2L = (amB2 - amA2) * l;
                        amZ1R = (amB1 - amA1) * r + amZ2R;
                        amZ2R = (amB2 - amA2) * r;
                    }
                }

                // 2b. 2x Oversampled Analog Tube & Tape Asymmetric Triode Saturation (headroom-protected for heavy EQ/bass)
                if (activeTubeEnabled && activeTubeDrive > 0.02f) {
                    float satPreL = l, satPreR = r;
                    float driveAmt = activeTubeDrive * 2.4f;
                    float th = activeTubeHeadroom;
                    float invTh = 1.0f / th;
                    float inL = l * th;
                    float inR = r * th;
                    // Cubic-extrapolated midpoint between prev and current sample:
                    // 2x evaluation with a better interpolator than linear midpoint
                    // (~1dB less aliasing at HF in simulation; still not full ADAA).
                    float midInL = (-prevTubeIn2L + 10.0f * prevTubeInL + 7.0f * inL) * 0.0625f;
                    float midInR = (-prevTubeIn2R + 10.0f * prevTubeInR + 7.0f * inR) * 0.0625f;
                    prevTubeIn2L = prevTubeInL;
                    prevTubeIn2R = prevTubeInR;
                    prevTubeInL = inL;
                    prevTubeInR = inR;
                    l = 0.5f * (saturateTriode(midInL, driveAmt) + saturateTriode(inL, driveAmt)) * invTh;
                    r = 0.5f * (saturateTriode(midInR, driveAmt) + saturateTriode(inR, driveAmt)) * invTh;
                    float lvl = 0.5f * (Math.abs(l) + Math.abs(r));
                    if (lvl > peakTubeLevel) peakTubeLevel = lvl;
                    satPreSq += (double) satPreL * satPreL + (double) satPreR * satPreR;
                    satPostSq += (double) l * l + (double) r * r;
                    satCount += 2;
                }

                // 2c. Smart Karaoke Vocal Remover OR Live 4-Stem Focus (LR2 Phase-Locked 135Hz Vocal/Bass Split)
                if (activeVocalRemover || activeStemMix) {
                    vocSplitL.process(l);
                    vocSplitR.process(r);
                    float bassL = vocSplitL.low;
                    float bassR = vocSplitR.low;
                    float hiL = vocSplitL.high;
                    float hiR = vocSplitR.high;
                    float midHi = 0.5f * (hiL + hiR);
                    float sideHi = 0.5f * (hiL - hiR);

                    if (activeStemMix) {
                        stemMidHpL += (midHi - stemMidHpL) * xoverLowAlpha;
                        float aboveBassMid = midHi - stemMidHpL;
                        stemMidLpL += (aboveBassMid - stemMidLpL) * xoverHighAlpha;
                        float voiceBand = stemMidLpL;
                        float nonVoiceMid = midHi - voiceBand;

                        float bassGain = activeStemBass;
                        float voiceGain = activeStemVoice;
                        float instGain = activeStemInst;
                        float combMid = voiceBand * voiceGain + nonVoiceMid * instGain;
                        float combSide = sideHi * instGain;
                        l = bassL * bassGain + combMid + combSide;
                        r = bassR * bassGain + combMid - combSide;
                        hiL = l - bassL * bassGain;
                        hiR = r - bassR * bassGain;
                        bassL *= bassGain;
                        bassR *= bassGain;
                    }

                    if (activeVocalRemover) {
                        float mHi = 0.5f * (hiL + hiR);
                        float sHi = 0.5f * (hiL - hiR);
                        float keepCenter = 1.0f - activeVocalRemoverAmt * 0.92f;
                        float sideBoost = 1.0f + activeVocalRemoverAmt * 0.25f;
                        l = bassL + mHi * keepCenter + sHi * sideBoost;
                        r = bassR + mHi * keepCenter - sHi * sideBoost;
                    }
                }

                float detectorPeak = Math.max(Math.abs(l), Math.abs(r));
                // Bass-decoupled vocal/main detector so sub-bass boost NEVER pumps or quiets vocals/mids
                float mainDetectorPeak = Math.max(
                        Math.max(Math.abs(syncMainL), Math.abs(syncMainR)),
                        0.28f * Math.max(Math.abs(syncLowL), Math.abs(syncLowR))
                );

                // 3. Real Noise Gate (-52 dBFS open / -58 dBFS close with hysteresis, gentle floor avoids choppy tails)
                if (activeNoiseGate) {
                    float gCoeff = detectorPeak > gateEnv ? gateAttackCoeff : gateReleaseCoeff;
                    gateEnv += (detectorPeak - gateEnv) * gCoeff;
                    if (gateEnv > 0.0025f) {
                        gateIsOpen = true;
                    } else if (gateEnv < 0.00125f) {
                        gateIsOpen = false;
                    }
                    float targetGate = gateIsOpen ? 1.0f : 0.18f;
                    gateGain += (targetGate - gateGain) * (gateIsOpen ? gateAttackCoeff : gateReleaseCoeff);
                    l *= gateGain;
                    r *= gateGain;
                } else {
                    gateIsOpen = true;
                    gateGain = 1.0f;
                }

                // 4. Noise Reduction Stage 2: Envelope-smoothed downward expander below -46 dBFS (zero zero-crossing chatter)
                if (activeNoiseReduction) {
                    nrEnv += (detectorPeak - nrEnv) * (detectorPeak > nrEnv ? gateAttackCoeff : gateReleaseCoeff);
                    float targetNr = nrEnv < 0.005f
                            ? Math.max(0.48f, nrEnv / 0.005f)
                            : 1.0f;
                    nrExpanderGain += (targetNr - nrExpanderGain) * 0.0020f;
                    l *= nrExpanderGain;
                    r *= nrExpanderGain;
                }

                // 5. Hard-knee compressor, exact model per sample:
                //   L = 20*log10(max(|x|,eps)); GR = 0 if L<=T else (L-T)*(1-1/R)
                //   g[n] = alpha*g[n-1] + (1-alpha)*GR, alpha=exp(-1/(tau*fs))
                //   y = x * 10^(-g/20)  (makeup M applied later: 10^((M-g)/20))
                // Detector x is the bass-decoupled main peak; T is input-referred
                // (pre-compensation trim already folded into activeCompThreshDb).
                if (activeCompRatio > 1.02f) {
                    float rawScPeak = activeMultiband
                            ? Math.max(mainDetectorPeak, detectorPeak * 0.36f)
                            : mainDetectorPeak;
                    float levelDb = 20.0f * fastLog10(Math.max(1e-6f, rawScPeak));
                    float grDb = levelDb <= activeCompThreshDb ? 0f
                            : (levelDb - activeCompThreshDb) * (1.0f - 1.0f / activeCompRatio);
                    if (grDb > maxReductionDb) maxReductionDb = grDb;
                    if (grDb > 0.05f) { ratioEstSum += activeCompRatio; ratioEstCount++; }
                    float alpha = grDb > compGrSmoothDb ? compGrAttackAlpha : compGrReleaseAlpha;
                    compGrSmoothDb = alpha * compGrSmoothDb + (1.0f - alpha) * grDb;
                    smoothCompGain = fastExp2(-compGrSmoothDb * 0.1660964f);
                    l *= smoothCompGain;
                    r *= smoothCompGain;
                    if ((f & 15) == 0) { compGrSum += compGrSmoothDb; compGrCount++; }
                }

                // 5b. Phase-Coherent 3-Band Linkwitz-Riley (LR4 @ 150Hz/2500Hz) + All-Pass Phase Compensated Multiband
                if (activeMultiband) {
                    if (curQuality >= QUALITY_BALANCED) {
                        double low0 = mbLrLp1[0].process(l);
                        double rest0 = mbLrHp1[0].process(l);
                        double mid0 = mbLrLp2[0].process(rest0);
                        double high0 = mbLrHp2[0].process(rest0);
                        double low0A = mbApLp[0].process(low0) + mbApHp[0].process(low0);

                        double low1 = mbLrLp1[1].process(r);
                        double rest1 = mbLrHp1[1].process(r);
                        double mid1 = mbLrLp2[1].process(rest1);
                        double high1 = mbLrHp2[1].process(rest1);
                        double low1A = mbApLp[1].process(low1) + mbApHp[1].process(low1);

                        mbBandL[0] = (float) low0A;
                        mbBandL[1] = (float) mid0;
                        mbBandL[2] = (float) high0;
                        mbBandR[0] = (float) low1A;
                        mbBandR[1] = (float) mid1;
                        mbBandR[2] = (float) high1;

                        float pkL = Math.max(Math.abs(mbBandL[0]), Math.abs(mbBandR[0]));
                        float pkM = Math.max(Math.abs(mbBandL[1]), Math.abs(mbBandR[1]));
                        float pkH = Math.max(Math.abs(mbBandL[2]), Math.abs(mbBandR[2]));

                        float driveScale = 0.65f + activeMultibandDrive * 0.85f;
                        float gLow = mbBandComp[0].gain(pkL, driveScale);
                        float gMid = mbBandComp[1].gain(pkM, driveScale);
                        float gHigh = mbBandComp[2].gain(pkH, driveScale);

                        if (mbBandComp[0].lastGrDb > maxMbLowGr) maxMbLowGr = mbBandComp[0].lastGrDb;
                        if (mbBandComp[1].lastGrDb > maxMbMidGr) maxMbMidGr = mbBandComp[1].lastGrDb;
                        if (mbBandComp[2].lastGrDb > maxMbHighGr) maxMbHighGr = mbBandComp[2].lastGrDb;

                        float mbWet = Math.min(0.88f, 0.35f + activeMultibandDrive * 0.53f);
                        float wLow = 1f + (gLow - 1f) * mbWet;
                        float wMid = 1f + (gMid - 1f) * mbWet;
                        float wHigh = 1f + (gHigh - 1f) * mbWet;
                        l = mbBandL[0] * wLow + mbBandL[1] * wMid + mbBandL[2] * wHigh;
                        r = mbBandR[0] * wLow + mbBandR[1] * wMid + mbBandR[2] * wHigh;
                    } else {
                        // LITE mode: lightweight single-band parallel dynamic compressor
                        float pk = Math.max(Math.abs(l), Math.abs(r));
                        float g = 1f + (mbLiteComp.gain(pk, 0.65f + activeMultibandDrive * 0.85f) - 1f) * 0.6f;
                        if (mbLiteComp.lastGrDb > maxMbMidGr) maxMbMidGr = mbLiteComp.lastGrDb;
                        l *= g;
                        r *= g;
                    }
                }

                // 5c. High-Frequency Sibilance De-Esser (~6.2kHz sidechain ducking)
                if (activeDeEsser) {
                    deEssLpL += (l - deEssLpL) * deEssHpAlpha;
                    deEssLpR += (r - deEssLpR) * deEssHpAlpha;
                    float sibL = l - deEssLpL;
                    float sibR = r - deEssLpR;
                    float sibPeak = Math.max(Math.abs(sibL), Math.abs(sibR));
                    deEssEnv += (sibPeak - deEssEnv) * (sibPeak > deEssEnv ? gateAttackCoeff : compReleaseCoeff);
                    float sibThresh = 0.18f - activeDeEsserAmount * 0.11f;
                    float targetDeEss = deEssEnv > sibThresh
                            ? Math.max(0.22f, 1.0f - ((deEssEnv - sibThresh) / Math.max(0.05f, deEssEnv)) * activeDeEsserAmount * 1.1f)
                            : 1.0f;
                    deEssGain += (targetDeEss - deEssGain) * 0.04f;
                    l = deEssLpL + sibL * deEssGain;
                    r = deEssLpR + sibR * deEssGain;
                }

                // 5d. Adaptive Spectral Harshness Auto-Notch (~3.2kHz+ dynamic taming)
                if (activeSpectralNotchGuard) {
                    harshHiMidLpL += (l - harshHiMidLpL) * harshAlpha;
                    harshHiMidLpR += (r - harshHiMidLpR) * harshAlpha;
                    float hBandL = l - harshHiMidLpL;
                    float hBandR = r - harshHiMidLpR;
                    float hPk = Math.max(Math.abs(hBandL), Math.abs(hBandR));
                    harshEnv += (hPk - harshEnv) * (hPk > harshEnv ? gateAttackCoeff : compReleaseCoeff);
                    float targetHarsh = harshEnv > 0.22f
                            ? Math.max(0.55f, 1.0f - (harshEnv - 0.22f) * 0.85f)
                            : 1.0f;
                    harshGain += (targetHarsh - harshGain) * 0.03f;
                    l = harshHiMidLpL + hBandL * harshGain;
                    r = harshHiMidLpR + hBandR * harshGain;
                } else {
                    harshGain = 1.0f;
                }

                // 6. ITU-R BS.1770-4 K-weighted power + bass-decoupled RMS tracking & auto-gain.
                // True mean-square (power) domain at every quality level: the K filters are
                // 4 biquads/sample, cheap enough to always run, and the previous mean-abs
                // proxy (K only in ULTRA) made both the leveler reference and the LUFS
                // readout depend on the quality governor. LUFS below is the BS.1770
                // channel-sum of this EMA power (momentary-style, ungated); the spectrum
                // tap owns the gated short-term measurement.
                float kwL = (float) kwHp[0].process(kwShelf[0].process(l));
                float kwR = (float) kwHp[1].process(kwShelf[1].process(r));
                float kwPower = 0.5f * (kwL * kwL + kwR * kwR);
                kwPowerEma += (kwPower - kwPowerEma) * autoGainSmoothCoeff;
                float mainPower = 0.5f * (syncMainL * syncMainL + syncMainR * syncMainR);
                float lowPower = 0.5f * (syncLowL * syncLowL + syncLowR * syncLowR);
                float instPower = Math.max(2.5e-7f,
                        Math.max(mainPower + 0.048f * lowPower, 0.72f * kwPower));
                autoGainPower += (instPower - autoGainPower) * autoGainSmoothCoeff;
                autoGainRms = (float) Math.sqrt(Math.max(0f, autoGainPower));
                if (activeAutoGain) {
                    if (++autoGainDecimCounter >= dec) {
                        autoGainDecimCounter = 0;
                        float ceilingScale = Math.max(0.20f, Math.min(1.0f, activeLimiterCeilingLinear));
                        float targetGain = (0.21f * ceilingScale * (float) Math.pow(10.0, manualGainDensityDb * 0.5 / 20.0)) / Math.max(0.085f, autoGainRms);
                        float baseFloor = totalBassBoostDb > 6.0f ? 0.62f : (bassCompensationDb > 0.2f ? 0.76f : 0.70f);
                        float minFloor = Math.min(baseFloor, Math.max(0.18f, activeLimiterCeilingLinear * 0.90f));
                        // Do NOT divide the cap by postFactor: makeup/manual gain
                        // then cancelled auto-gain 1:1 and max power never rose.
                        // The limiter ceiling bounds peaks; RMS target is 0.21.
                        float maxCeilGain = Math.min(1.80f, Math.max(0.32f, activeLimiterCeilingLinear * 1.80f));
                        targetAutoGainMultiplier = Math.max(minFloor, Math.min(maxCeilGain, targetGain));
                    }
                    autoGainMultiplier += (targetAutoGainMultiplier - autoGainMultiplier) * 0.0005f;
                } else {
                    autoGainMultiplier = 1.0f;
                    targetAutoGainMultiplier = 1.0f;
                }

                // 7. Smooth Anti-Zipper Mid/Side Stereo Width (0% = Mono .. 100% = Natural .. 200% = Ultra Wide)
                smoothStereoWidth += (stereoWidthMultiplier - smoothStereoWidth) * paramSmoothAlpha;
                if (Math.abs(smoothStereoWidth - 1.0f) > 0.005f) {
                    float mid = 0.5f * (l + r);
                    float side = 0.5f * (l - r) * smoothStereoWidth;
                    l = mid + side;
                    r = mid - side;
                }

                // 7b. Binaural Headphone Crossfeed (ITD ~0.33ms delayed + 720Hz LPF opposite feed)
                if (activeCrossfeed) {
                    cfDelayL[cfDelayIdx] = l;
                    cfDelayR[cfDelayIdx] = r;
                    int tapIdx = (cfDelayIdx + 1) % CROSSFEED_DELAY_LEN;
                    cfFilterL += (cfDelayL[tapIdx] - cfFilterL) * cfLpfAlpha;
                    cfFilterR += (cfDelayR[tapIdx] - cfFilterR) * cfLpfAlpha;
                    cfDelayIdx = tapIdx;
                    l = l * 0.88f + cfFilterR * 0.24f;
                    r = r * 0.88f + cfFilterL * 0.24f;
                }

                // 7c. Studio Acoustic Reverb (4 Damped Combs + 2 Allpass Diffusers)
                if (activeReverb && reverbBuffersInitialized) {
                    float wetL = processReverbChannel(l, combBufL, combIdxL, combFilterL, allpassBufL, allpassIdxL);
                    float wetR = processReverbChannel(r, combBufR, combIdxR, combFilterR, allpassBufR, allpassIdxR);
                    float dry = 1.0f - activeReverbMix * 0.35f;
                    l = l * dry + wetL * activeReverbMix;
                    r = r * dry + wetR * activeReverbMix;
                }

                // 8. 8D Spatial Orbit
                if (activeSpatial8d) {
                    spatialPhaseRad += phaseStep;
                    if (spatialPhaseRad > 6.283185307179586) {
                        spatialPhaseRad -= 6.283185307179586;
                    }
                    float pan = (float) Math.sin(spatialPhaseRad);
                    l *= (0.78f - 0.28f * pan);
                    r *= (0.78f + 0.28f * pan);
                }

                // 8a. LR2 Complementary Bass Mono-Maker (<110Hz phase-locked mono, >110Hz full stereo field)
                if (activeBassMonoMaker) {
                    monoSplitL.process(l);
                    monoSplitR.process(r);
                    float monoLow = 0.5f * (monoSplitL.low + monoSplitR.low);
                    l = monoLow + monoSplitL.high;
                    r = monoLow + monoSplitR.high;
                }

                // 8b. 4K Ultra-HD Crystal Air Exciter (>3.8kHz, revives muffled/old MP3 highs)
                // Cubic-midpoint anti-aliased at every quality: harmonic component stays
                // within 0.5 sample of the dry HF it sums with (no comb), at a fraction
                // of the CPU of a 2x polyphase oversampler. Drive is small (<=0.068), so
                // residual alias products sit far below the harmonic component.
                if (activeUltraHd4k) {
                    hdAirLpL += (l - hdAirLpL) * hdAirAlpha;
                    hdAirLpR += (r - hdAirLpR) * hdAirAlpha;
                    float hiL = l - hdAirLpL;
                    float hiR = r - hdAirLpR;
                    float harmonicDrive = activeSpeakerOutput ? 0.044f : 0.068f;
                    float midHiL = (-prevHdHi2L + 10.0f * prevHdHiL + 7.0f * hiL) * 0.0625f;
                    float midHiR = (-prevHdHi2R + 10.0f * prevHdHiR + 7.0f * hiR) * 0.0625f;
                    prevHdHi2L = prevHdHiL;
                    prevHdHi2R = prevHdHiR;
                    prevHdHiL = hiL;
                    prevHdHiR = hiR;
                    l += 0.5f * ((midHiL / (1.0f + Math.abs(midHiL) * 1.4f)) + (hiL / (1.0f + Math.abs(hiL) * 1.4f))) * harmonicDrive;
                    r += 0.5f * ((midHiR / (1.0f + Math.abs(midHiR) * 1.4f)) + (hiR / (1.0f + Math.abs(hiR) * 1.4f))) * harmonicDrive;
                }

                // 8c. Phase-Aligned Transient Attack Shaper (-50% soft .. +100% punch into True-Peak Lookahead Limiter)
                if (Math.abs(activeTransientAttack) > 0.015f) {
                    float tPk = Math.max(Math.abs(l), Math.abs(r));
                    transientFastEnv += (tPk - transientFastEnv) * (tPk > transientFastEnv ? transientFastAtkAlpha : transientRelAlpha);
                    transientSlowEnv += (tPk - transientSlowEnv) * (tPk > transientSlowEnv ? transientSlowAtkAlpha : transientRelAlpha);
                    float tDiff = transientFastEnv - transientSlowEnv;
                    float tNorm = tDiff / Math.max(0.08f, transientSlowEnv + 0.06f);
                    float tGain = 1.0f + Math.max(-0.42f, Math.min(0.55f, activeTransientAttack * tNorm * 1.15f));
                    l *= tGain;
                    r *= tGain;
                }

                // 9. Smoothed Pre-Amp * AutoGain * PadMakeup * Post-Trim Gain + True-Peak Look-Ahead Mastering Limiter
                float makeupTotal = activeMakeupGain * makeupAdaptGain * manualServoGain;
                float targetGainL = preAmpGain * autoGainMultiplier * padMakeupGain * makeupTotal * postChannelLinearGainL;
                float targetGainR = preAmpGain * autoGainMultiplier * padMakeupGain * makeupTotal * postChannelLinearGainR;
                smoothTotalGainL += (targetGainL - smoothTotalGainL) * paramSmoothAlpha;
                smoothTotalGainR += (targetGainR - smoothTotalGainR) * paramSmoothAlpha;
                l *= smoothTotalGainL;
                r *= smoothTotalGainR;

                // 9-pre. LUFS normalization: measure pre-gain, then apply the
                // constant per-track gain BEFORE the protection/limiter
                // stages. Ramp: one-pole tau 0.8s in the dB domain with a
                // 1.5dB/s slew cap (20dB/s only for the track-change return
                // to 0dB), so gain changes never step or pump.
                if (normMeasureOn) {
                    float pkPre = Math.max(Math.abs(l), Math.abs(r));
                    if (pkPre > normPeakPreLinear) normPeakPreLinear = pkPre;
                    if (!normFrozen) {
                        float kwNL = (float) kwNormHp[0].process(kwNormShelf[0].process(l));
                        float kwNR = (float) kwNormHp[1].process(kwNormShelf[1].process(r));
                        normSubPowerSum += (double) kwNL * kwNL + (double) kwNR * kwNR;
                        if (++normSubFrames >= normSubTargetFrames) {
                            onNormSubBlockComplete();
                        }
                    }
                }
                if (normGainDbCurrent != normDesiredGainDb) {
                    float step = (normDesiredGainDb - normGainDbCurrent) * normRampAlpha;
                    float maxStep = normFastRamp ? normFastRampMaxStepDb : normRampMaxStepDb;
                    if (step > maxStep) step = maxStep;
                    else if (step < -maxStep) step = -maxStep;
                    normGainDbCurrent += step;
                    if (Math.abs(normDesiredGainDb - normGainDbCurrent) < 0.001f) {
                        normGainDbCurrent = normDesiredGainDb;
                        normFastRamp = false;
                    }
                    normGainLinear = normGainDbCurrent == 0f
                            ? 1.0f : fastExp2(normGainDbCurrent * 0.1660964f);
                }
                if (normGainLinear != 1.0f) {
                    l *= normGainLinear;
                    r *= normGainLinear;
                }

                // 9a. Late look-ahead sub-band protection at final level.
                // LR2 135Hz complementary split (low + inverted-high = all-pass,
                // so recombination is phase-coherent); BOTH bands are delayed by
                // the look-ahead while the detector reads the undelayed low band,
                // and the low-band gain ramps in dB to reach its window-minimum
                // target exactly as the peak exits the delay (rate-capped at
                // 2500dB/s, no instantaneous steps). Excess bass is therefore
                // turned down in the low band alone -- vocals/main are not ducked
                // by kicks -- and the broadband limiter below only sees the
                // residual sum. Threshold: low band may use 0.62x ceiling
                // (speaker 0.54x; +0.08 with anti-crackle off), leaving headroom
                // for the main band; same 0.04-slope law and 0.08 gain floor as
                // the early stage. Hold 90ms, release tau 380ms capped 7dB/s.
                protSplitL.process(l);
                protSplitR.process(r);
                float protLowL = protSplitL.low;
                float protLowR = protSplitR.low;
                float protMainL = protSplitL.high;
                float protMainR = protSplitR.high;
                float protPeak = Math.max(Math.abs(protLowL), Math.abs(protLowR));
                protEnv += (protPeak - protEnv)
                        * (protPeak > protEnv ? subDynAttackCoeff : subEnvRelCoeff);
                float protThresh = activeLimiterCeilingLinear * protShare;
                float protTargetGain = protEnv > protThresh
                        ? Math.max(0.08f, (protThresh + (protEnv - protThresh) * 0.04f) / Math.max(1e-5f, protEnv))
                        : 1.0f;
                int pWriteIdx = protDelayIdx;
                protDelayLowL[pWriteIdx] = protLowL;
                protDelayLowR[pWriteIdx] = protLowR;
                protDelayMainL[pWriteIdx] = protMainL;
                protDelayMainR[pWriteIdx] = protMainR;
                protNeedRing[pWriteIdx] = protTargetGain;
                subGrRing[pWriteIdx] = earlySubGrDb;
                int pDelay = limLookaheadDelay;
                int pDelayedIdx = (pWriteIdx - pDelay) & (LIM_LOOKAHEAD_LEN - 1);
                float delLowL = protDelayLowL[pDelayedIdx];
                float delLowR = protDelayLowR[pDelayedIdx];
                float delMainL = protDelayMainL[pDelayedIdx];
                float delMainR = protDelayMainR[pDelayedIdx];
                float alignedEarlySubGrDb = subGrRing[pDelayedIdx];
                protDelayIdx = (pWriteIdx + 1) & (LIM_LOOKAHEAD_LEN - 1);
                if (protTargetGain <= protMinGain) {
                    protMinGain = protTargetGain;
                    protMinIdx = pWriteIdx;
                } else if (pWriteIdx == protMinIdx
                        || ((pWriteIdx - protMinIdx) & (LIM_LOOKAHEAD_LEN - 1)) > pDelay) {
                    float m = 1.0f;
                    int mIdx = pWriteIdx;
                    for (int k = 0; k <= pDelay; k++) {
                        int idx = (pDelayedIdx + k) & (LIM_LOOKAHEAD_LEN - 1);
                        if (protNeedRing[idx] < m) {
                            m = protNeedRing[idx];
                            mIdx = idx;
                        }
                    }
                    protMinGain = m;
                    protMinIdx = mIdx;
                }
                float protTargetGrDb = protMinGain < 0.999f
                        ? -20.0f * fastLog10(Math.max(1e-4f, protMinGain)) : 0f;
                if (protTargetGrDb > protGrDb) {
                    int toExit = (protMinIdx - pDelayedIdx) & (LIM_LOOKAHEAD_LEN - 1);
                    float step = (protTargetGrDb - protGrDb) / Math.max(1, toExit);
                    if (step > protAttackCapPerSample) step = protAttackCapPerSample;
                    protGrDb += step;
                    protHoldCounter = protHoldSamp;
                } else if (protHoldCounter > 0) {
                    protHoldCounter--;
                    if (protEnv > protThresh) protHoldCounter = protHoldSamp;
                } else {
                    float step = (protGrDb - protTargetGrDb) * protRelCoeff;
                    if (step > protRelCapPerSample) step = protRelCapPerSample;
                    protGrDb -= step;
                    if (protGrDb < protTargetGrDb) protGrDb = protTargetGrDb;
                }
                float protGain = protGrDb > 0.001f ? fastExp2(-protGrDb * 0.1660964f) : 1.0f;
                l = delLowL * protGain + delMainL;
                r = delLowR * protGain + delMainR;
                float alignedSubGrDb = alignedEarlySubGrDb + protGrDb;

                float limGainApplied = 1.0f;
                float alignedSubGrDbOut = 0f;
                if (lookaheadLimiterOn) {
                    float ceiling = activeLimiterCeilingLinear;
                    // 4x polyphase FIR true-peak detector at EVERY quality level.
                    // Bluetooth is capped at BALANCED, where the old 3-phase cubic
                    // under-read true peak by up to ~0.76dB (16kHz worst phase),
                    // exceeding the 0.51dB ceiling margin; the FIR under-reads by
                    // <=~0.3dB at 20kHz. Hot-gated: full FIR only while samples
                    // exceed 0.65x ceiling (covers inter-sample/sample ratios to
                    // +3.7dB), so quiet material costs one compare per channel.
                    float tpThr = 0.65f * ceiling;
                    float tpPeak = Math.max(tpDetectors[0].peak(l, tpThr),
                            tpDetectors[1].peak(r, tpThr));

                    float need = Math.min(1.0f, ceiling / (tpPeak + 0.06f * ceiling));
                    int writeIdx = limDelayIdx;
                    limGainRing[writeIdx] = need;
                    protGrRing[writeIdx] = alignedSubGrDb;

                    limDelayL[writeIdx] = l;
                    limDelayR[writeIdx] = r;
                    int delay = limLookaheadDelay;
                    int delayedIdx = (writeIdx - delay) & (LIM_LOOKAHEAD_LEN - 1);
                    float delL = limDelayL[delayedIdx];
                    float delR = limDelayR[delayedIdx];
                    alignedSubGrDbOut = protGrRing[delayedIdx];
                    limDelayIdx = (writeIdx + 1) & (LIM_LOOKAHEAD_LEN - 1);

                    if (need <= limMinGain) {
                        limMinGain = need;
                        limMinIdx = writeIdx;
                    } else if (writeIdx == limMinIdx || ((writeIdx - limMinIdx) & (LIM_LOOKAHEAD_LEN - 1)) > delay) {
                        float m = 1.0f;
                        int mIdx = writeIdx;
                        for (int k = 0; k <= delay; k++) {
                            int idx = (delayedIdx + k) & (LIM_LOOKAHEAD_LEN - 1);
                            if (limGainRing[idx] < m) {
                                m = limGainRing[idx];
                                mIdx = idx;
                            }
                        }
                        limMinGain = m;
                        limMinIdx = mIdx;
                    }
                    // Anti-pumping broadband gain law, in the dB domain.
                    // Attack: dB-linear ramp spread over the remaining
                    // look-ahead so the gain reaches the window-minimum target
                    // exactly as the peak exits (rate-capped at 2500dB/s); the
                    // old tau-0.73ms exponential front-loaded the duck ~5ms
                    // before the peak. Hold 80ms, then release tau 450ms with a
                    // hard cap (8dB/s, 5dB/s while GR > 4dB): the old linear-
                    // gain tau-220ms release recovered at up to ~56dB/s from
                    // deep GR, bouncing back between kicks -- the observed
                    // -0.7 <-> -7.7dB GR swing. Recovery per beat is now ~1dB.
                    float limTargetGrDb = limMinGain < 0.999f
                            ? -20.0f * fastLog10(Math.max(1e-4f, limMinGain)) : 0f;
                    if (limTargetGrDb > limGrDb) {
                        int toExit = (limMinIdx - delayedIdx) & (LIM_LOOKAHEAD_LEN - 1);
                        float step = (limTargetGrDb - limGrDb) / Math.max(1, toExit);
                        if (step > protAttackCapPerSample) step = protAttackCapPerSample;
                        limGrDb += step;
                        limHoldCounter = limHoldSamp;
                    } else if (limHoldCounter > 0) {
                        limHoldCounter--;
                    } else {
                        float cap = limGrDb > 4.0f ? limRelCapDeepPerSample : limRelCapPerSample;
                        float step = (limGrDb - limTargetGrDb) * limRelCoeff;
                        if (step > cap) step = cap;
                        limGrDb -= step;
                        if (limGrDb < limTargetGrDb) limGrDb = limTargetGrDb;
                    }
                    limWindowGain = limGrDb > 0.001f ? fastExp2(-limGrDb * 0.1660964f) : 1.0f;

                    // Last-resort ceiling guarantee. With the ramp-to-exit
                    // attack this only binds if the attack rate cap was hit or
                    // the need deepened inside the final samples; it is a
                    // safety step, not part of normal gain movement.
                    float delPeak = Math.max(Math.abs(delL), Math.abs(delR));
                    if (delPeak * limWindowGain > ceiling) {
                        limWindowGain = ceiling / delPeak;
                        limGrDb = -20.0f * fastLog10(Math.max(1e-4f, limWindowGain));
                        limHoldCounter = limHoldSamp;
                    }

                    // Stereo-linked gain: one window gain for both channels, always
                    // applied (no <0.996 dead zone) so the GR meter is exact.
                    limGainApplied = limWindowGain;
                    delL *= limWindowGain;
                    delR *= limWindowGain;
                    if (limWindowGain < 0.996f) {
                        peakWarningLatched = true;
                        limiterEngagedLatched = true;
                    }
                    l = delL;
                    r = delR;
                }
                if (!(l > -4f && l < 4f)) { l = 0f; needNaNReset = true; }
                if (!(r > -4f && r < 4f)) { r = 0f; needNaNReset = true; }

                // Clickless 12ms wet/dry crossfade on DSP LIVE engage. Dry is delayed
                // by the full wet look-ahead (2*limLookaheadDelay) so the mix is
                // time-aligned (no comb). Dry is not limited, so the brickwall
                // safety net runs AFTER the crossfade.
                if (dspWetMix < 1.0f) {
                    dspWetMix = Math.min(1.0f, dspWetMix + dspWetStep);
                    l = dryL * (1.0f - dspWetMix) + l * dspWetMix;
                    r = dryR * (1.0f - dspWetMix) + r * dspWetMix;
                }
                // Stereo-linked brickwall: the smaller channel gain wins, so a peak
                // in one channel cannot shift the stereo image. Its gain is part of
                // the reported GR (total final-stage gain, not just the look-ahead).
                float bwGain = Math.min(brickwallGain(l, true), brickwallGain(r, true));
                if (bwGain < 1.0f) {
                    l *= bwGain;
                    r *= bwGain;
                }
                float totalFinalGain = limGainApplied * bwGain;
                float broadbandGrDb = totalFinalGain < 0.999f
                        ? -20.0f * fastLog10(Math.max(1e-4f, totalFinalGain)) : 0f;
                if (broadbandGrDb > maxLimiterGrDb) maxLimiterGrDb = broadbandGrDb;
                if (alignedSubGrDbOut > maxSubProtectionGrDb) {
                    maxSubProtectionGrDb = alignedSubGrDbOut;
                }
                float protectionGrDb = broadbandGrDb + alignedSubGrDbOut;
                if (protectionGrDb > maxProtectionGrDb) maxProtectionGrDb = protectionGrDb;
                if (!Float.isFinite(l)) { l = 0f; needNaNReset = true; }
                if (!Float.isFinite(r)) { r = 0f; needNaNReset = true; }

                // Post-DSP 120Hz Sub-Bass Output Meter (reflects exact final Bass sent to Headphones / Speaker)
                subMeterLpL += (l - subMeterLpL) * subMeterLpAlpha;
                subMeterLpR += (r - subMeterLpR) * subMeterLpAlpha;
                float subMono = 0.5f * (subMeterLpL + subMeterLpR);
                float subAbs = Math.abs(subMono);
                subBassSqSum += subMono * subMono;
                if (subAbs > subBassPeak) subBassPeak = subAbs;

                outSqSum += (double) l * l + (double) r * r;
                // TPDF dither is applied inside writeSample for integer encodings.
                writeSample(out, l, encoding);
                writeSample(out, r, encoding);
            }
            publishInOutRms(inSqSum, outSqSum, (long) frames * 2L, frames);
            // Density controllers, time-based (dB/s) so behavior does not depend on
            // the audio buffer size. They are driven by BROADBAND limiter GR only
            // (maxLimiterGrDb): sub-band GR means bass was absorbed in its own
            // band and must not make the servo/makeup pull the whole level down.
            // Makeup back-off is the slow outer loop; the
            // manual-Gain servo is the fast inner loop. Together they settle hot
            // material at ~3dB limiter GR (max clean density) instead of the
            // sustained ~7dB GR the old per-buffer steps settled at in simulation.
            float dtSec = frames / (float) Math.max(8000, configuredSampleRate);
            if (maxLimiterGrDb > 3.0f) {
                float rate = Math.min(3.0f, (maxLimiterGrDb - 3.0f) * 1.2f);
                makeupAdaptDb = Math.max(-6.0f, makeupAdaptDb - rate * dtSec);
            } else if (maxLimiterGrDb < 1.0f && makeupAdaptDb < 0f) {
                makeupAdaptDb = Math.min(0f, makeupAdaptDb + 1.0f * dtSec);
            }
            makeupAdaptGain = (float) Math.pow(10.0, makeupAdaptDb / 20.0);
            // Manual-Gain servo: release held-back gain ~1dB/s while the limiter is
            // idle (quiet material can still use the full +18 cleanly), pull it back
            // fast when GR is sustained (hot material). Output rises with the knob
            // until the purity limit, then holds at the ceiling instead of distorting.
            float servoAllowanceDb = Math.max(0f, manualGainRequestedDb - manualGainEffectiveDb);
            // Servo may also pull effective peak gain back toward +4.5dB on hot material.
            float servoFloorDb = -Math.max(0f, manualGainEffectiveDb - 4.5f);
            if (maxLimiterGrDb > 3.5f) {
                float rate = Math.min(12.0f, (maxLimiterGrDb - 3.5f) * 3.0f);
                manualServoDb = Math.max(servoFloorDb, manualServoDb - rate * dtSec);
            } else if (maxLimiterGrDb < 1.0f && manualServoDb < servoAllowanceDb) {
                manualServoDb = Math.min(servoAllowanceDb, manualServoDb + 1.0f * dtSec);
            }
            manualServoGain = (float) Math.pow(10.0, manualServoDb / 20.0);
            // GR meters: peak-hold decaying 18dB/s + ~120ms EMA, both time-based.
            // liveLimitingDb is TOTAL protection GR (sub stages + broadband +
            // brickwall, sample-aligned); the split readouts are kept alongside.
            liveLimitingDb = maxProtectionGrDb >= liveLimitingDb
                    ? maxProtectionGrDb
                    : Math.max(maxProtectionGrDb, liveLimitingDb - 18.0f * dtSec);
            liveBroadbandGrDb = maxLimiterGrDb >= liveBroadbandGrDb
                    ? maxLimiterGrDb
                    : Math.max(maxLimiterGrDb, liveBroadbandGrDb - 18.0f * dtSec);
            liveSubProtectionGrDb = maxSubProtectionGrDb >= liveSubProtectionGrDb
                    ? maxSubProtectionGrDb
                    : Math.max(maxSubProtectionGrDb, liveSubProtectionGrDb - 18.0f * dtSec);
            float grEmaAlpha = 1.0f - (float) Math.exp(-dtSec / 0.120f);
            liveLimiterGrSmoothDb += (maxProtectionGrDb - liveLimiterGrSmoothDb) * grEmaAlpha;
            liveCompReductionDb = maxReductionDb;
            liveDynamicsValid = true;
            liveDynamicsUpdatedAtMs = System.currentTimeMillis();
            float compNowDb = activeCompRatio > 1.02f
                    ? Math.max(0f, compGrSmoothDb) : 0f;
            liveCompGrNowDb = compNowDb;
            float compBufferAvgDb = compGrCount > 0 ? (float) (compGrSum / compGrCount) : compNowDb;
            float compAvgAlpha = 1.0f - (float) Math.exp(-dtSec / 1.0f);
            liveCompGrAvgDb += (compBufferAvgDb - liveCompGrAvgDb) * compAvgAlpha;
            float compBufferPeakDb = Math.max(compNowDb, maxReductionDb);
            liveCompGrPeakDb = compBufferPeakDb >= liveCompGrPeakDb
                    ? compBufferPeakDb : Math.max(compBufferPeakDb, liveCompGrPeakDb - 3.0f * dtSec);
            liveCompRatioEst = ratioEstCount > 0
                    ? Math.max(1.0f, Math.min(20.0f, (float) (ratioEstSum / ratioEstCount))) : Float.NaN;
            if (satCount > 0 && satPreSq / satCount > 1.0e-5) {
                double satRatio = Math.sqrt(Math.max(0.0, satPostSq) / satPreSq);
                liveSaturationGrDb = (float) Math.max(0.0, Math.min(12.0, -20.0 * Math.log10(Math.max(0.05, satRatio))));
            } else {
                liveSaturationGrDb = Float.NaN;
            }
            liveAutoGainDb = activeAutoGain ? 20.0f * fastLog10(Math.max(0.1f, autoGainMultiplier)) : 0f;
            liveAutoBalanceDb = activeAutoBalance ? 20.0f * fastLog10(Math.max(0.25f, autoBalMainGain / Math.max(0.25f, autoBalLowGain))) : 0f;
            liveTubeGlow = activeTubeEnabled ? Math.min(1f, 0.25f + activeTubeDrive * 0.45f + peakTubeLevel * 0.65f) : 0f;
            liveMbLowGrDb = activeMultiband ? Math.min(12f, maxMbLowGr) : 0f;
            liveMbMidGrDb = activeMultiband ? Math.min(12f, maxMbMidGr) : 0f;
            liveMbHighGrDb = activeMultiband ? Math.min(12f, maxMbHighGr) : 0f;
            float subRms = frames > 0 ? (float) Math.sqrt(subBassSqSum / frames) : 0f;
            float subDrive = subRms * 0.55f + subBassPeak * 0.45f;
            liveSubBassRmsLinear = subDrive;
            liveSubBassPeakDb = subDrive > 0.0004f
                    ? Math.max(-48.0f, Math.min(12.0f, 20.0f * fastLog10(subDrive) + 18.0f))
                    : -48.0f;
            liveAutoGainRms = autoGainRms;
            liveSpectralNotchCutDb = activeSpectralNotchGuard
                    ? (-2.2f + 20.0f * fastLog10(Math.max(0.35f, harshGain)))
                    : 0f;
            // BS.1770 loudness of the K-weighted EMA power: -0.691 + 10*log10(sum of
            // channel mean squares) = -0.691 + 10*log10(2 * per-channel-mean power).
            liveNormGainDb = normGainDbCurrent;
            liveAntiMaskingGrDb = amCutDb;
            liveKWeightedLufsDb = kwPowerEma > 1e-9f
                    ? Math.max(-70.0f, Math.min(3.0f,
                            -0.691f + 10.0f * fastLog10(2.0f * kwPowerEma)))
                    : -70.0f;
        } else {
            float maxGrDb = 0f;
            double compGrSumNs = 0.0; long compGrCountNs = 0;
            double ratioEstSumNs = 0.0; long ratioEstCountNs = 0;
            float maxReductionDbNs = 0f;
            double inSqSumNs = 0.0;
            double outSqSumNs = 0.0;
            long countedNs = 0L;
            for (int f = 0; f < frames; f++) {
                smoothPreHeadroom += (preStageHeadroomGain - smoothPreHeadroom) * paramSmoothAlpha;
                if (activeCompRatio > 1.02f) {
                    float framePeak = 0f;
                    for (int c = 0; c < processedChannels; c++) {
                        float v = Math.abs(readSample(inputBuffer, inPos + c * bytesPerSample, encoding));
                        if (v > framePeak) framePeak = v;
                    }
                    float levelDb = 20.0f * fastLog10(Math.max(1e-6f, framePeak * smoothPreHeadroom));
                    float grDb = levelDb <= activeCompThreshDb ? 0f
                            : (levelDb - activeCompThreshDb) * (1.0f - 1.0f / activeCompRatio);
                    if (grDb > maxReductionDbNs) maxReductionDbNs = grDb;
                    if (grDb > 0.05f) { ratioEstSumNs += activeCompRatio; ratioEstCountNs++; }
                    float alpha = grDb > compGrSmoothDb ? compGrAttackAlpha : compGrReleaseAlpha;
                    compGrSmoothDb = alpha * compGrSmoothDb + (1.0f - alpha) * grDb;
                    smoothCompGain = fastExp2(-compGrSmoothDb * 0.1660964f);
                    if ((f & 15) == 0) { compGrSumNs += compGrSmoothDb; compGrCountNs++; }
                } else {
                    smoothCompGain = 1.0f; compGrSmoothDb = 0f;
                    compGrSmoothDb = 0f;
                }
                for (int c = 0; c < channels; c++) {
                    if (c >= processedChannels) {
                        // Channels beyond the DSP width pass through (sanitized),
                        // preserving frame alignment instead of corrupting the stream.
                        float pt = readSample(inputBuffer, inPos + c * bytesPerSample, encoding);
                        inSqSumNs += (double) pt * pt;
                        outSqSumNs += (double) pt * pt;
                        countedNs++;
                        writeSample(out, pt, encoding);
                        continue;
                    }
                    float rawIn = readSample(inputBuffer, inPos + c * bytesPerSample, encoding);
                    inSqSumNs += (double) rawIn * rawIn;
                    countedNs++;
                    double s64 = rawIn * smoothPreHeadroom;
                    for (int a = 0; a < activeFilterCount; a++) {
                        int idx = activeFilterIndices[a];
                        double y = b0[idx] * s64 + z1[idx][c];
                        double nz1 = b1[idx] * s64 - a1[idx] * y + z2[idx][c];
                        double nz2 = b2[idx] * s64 - a2[idx] * y;
                        if (nz1 < 1e-30 && nz1 > -1e-30) nz1 = 0.0;
                        if (nz2 < 1e-30 && nz2 > -1e-30) nz2 = 0.0;
                        z1[idx][c] = nz1;
                        z2[idx][c] = nz2;
                        s64 = y;
                    }
                    // No look-ahead limiter on this path, so the soft-knee brickwall
                    // keeps its full protective knee. Channel 0/1 use their own post
                    // gains; extra channels use the larger one (no image to preserve).
                    float postGain = c == 0 ? postChannelLinearGainL
                            : c == 1 ? postChannelLinearGainR
                            : Math.max(postChannelLinearGainL, postChannelLinearGainR);
                    float s = (float) s64 * smoothCompGain * preAmpGain * activeMakeupGain * makeupAdaptGain
                            * manualServoGain * postGain;
                    float bwGain = brickwallGain(s, false);
                    if (bwGain < 1.0f) {
                        s *= bwGain;
                        float grDb = -20.0f * fastLog10(Math.max(1e-4f, bwGain));
                        if (grDb > maxGrDb) maxGrDb = grDb;
                    }
                    if (!(s > -4f && s < 4f)) { s = 0f; needNaNReset = true; }
                    outSqSumNs += (double) s * s;
                    writeSample(out, s, encoding);
                }
                inPos += frameBytes;
            }
            publishInOutRms(inSqSumNs, outSqSumNs, countedNs, frames);
            float dtSec = frames / (float) Math.max(8000, configuredSampleRate);
            // Non-stereo path has no sub-band stages: total == broadband.
            liveLimitingDb = maxGrDb >= liveLimitingDb
                    ? maxGrDb
                    : Math.max(maxGrDb, liveLimitingDb - 18.0f * dtSec);
            liveBroadbandGrDb = liveLimitingDb;
            liveSubProtectionGrDb = Math.max(0f, liveSubProtectionGrDb - 18.0f * dtSec);
            float grEmaAlpha = 1.0f - (float) Math.exp(-dtSec / 0.120f);
            liveLimiterGrSmoothDb += (maxGrDb - liveLimiterGrSmoothDb) * grEmaAlpha;
            // Normalization/anti-masking are stereo-path stages; on the
            // non-stereo path they are not applied and report as such.
            liveNormGainDb = 0f;
            liveAntiMaskingGrDb = 0f;
            liveDynamicsValid = true;
            liveDynamicsUpdatedAtMs = System.currentTimeMillis();
            float compNowDbNs = activeCompRatio > 1.02f
                    ? Math.max(0f, compGrSmoothDb) : 0f;
            liveCompGrNowDb = compNowDbNs;
            float compBufferAvgDbNs = compGrCountNs > 0 ? (float) (compGrSumNs / compGrCountNs) : compNowDbNs;
            float compAvgAlphaNs = 1.0f - (float) Math.exp(-dtSec / 1.0f);
            liveCompGrAvgDb += (compBufferAvgDbNs - liveCompGrAvgDb) * compAvgAlphaNs;
            float compBufferPeakDbNs = Math.max(compNowDbNs, maxReductionDbNs);
            liveCompGrPeakDb = compBufferPeakDbNs >= liveCompGrPeakDb
                    ? compBufferPeakDbNs : Math.max(compBufferPeakDbNs, liveCompGrPeakDb - 3.0f * dtSec);
            liveCompRatioEst = ratioEstCountNs > 0
                    ? Math.max(1.0f, Math.min(20.0f, (float) (ratioEstSumNs / ratioEstCountNs))) : Float.NaN;
            liveSaturationGrDb = Float.NaN;
        }

        if (needNaNReset) {
            resetFilterStates();
            needNaNReset = false;
        }
        updateCpuGovernor(frames, System.nanoTime() - dspStartNs);

        // Consume any trailing partial frame verbatim (decoders should not emit
        // these, but leaving bytes unconsumed violates the processor contract).
        while (inPos < inputBuffer.limit()) {
            out.put(inputBuffer.get(inPos));
            inPos++;
        }
        inputBuffer.position(inPos);
        inputBuffer.order(origInOrder);
        out.flip();
    }

    /**
     * Soft saturation of the manual Gain control: identity up to +6dB, then a tanh
     * knee asymptoting at +9dB peak gain. Negative gain is untouched.
     */
    private static float softSaturateManualGainDb(float gainDb) {
        if (gainDb <= 6.0f) return gainDb;
        return 6.0f + 3.0f * (float) Math.tanh((gainDb - 6.0f) / 3.0f);
    }

    /**
     * Soft-knee brickwall gain (<= 1) enforcing activeLimiterCeilingLinear.
     * When the look-ahead limiter already controlled the peaks this is only a thin
     * safety net (knee at 98.5% of the ceiling) so it does not bend peaks a second
     * time. Returning the gain (not the shaped sample) lets the stereo path apply
     * one linked gain to both channels and report exact total GR.
     */
    private float brickwallGain(float x, boolean lookaheadActive) {
        float abs = Math.abs(x);
        float ceiling = activeLimiterCeilingLinear;
        float kneeStart = ceiling * (lookaheadActive ? 0.985f : 0.90f);
        if (abs <= kneeStart) return 1.0f;

        peakWarningLatched = true;
        if (!lookaheadActive && abs >= ceiling * 0.96f) {
            limiterEngagedLatched = true;
        }
        float headroom = Math.max(1e-4f, ceiling - kneeStart);
        float excess = (abs - kneeStart) / headroom;
        float shaped = kneeStart + headroom * (excess / (1.0f + excess));
        return Math.min(ceiling, shaped) / abs;
    }

    private float saturateTriode(float x, float drive) {
        // Asymmetric soft triode curve generating subtle warm even + odd harmonics
        float boosted = x * (1.0f + drive * 0.55f);
        float asym = boosted + drive * 0.08f * boosted * boosted;
        float out = asym / (1.0f + drive * 0.48f * Math.abs(asym));
        // Normalize unity loudness gain at moderate drive
        return out * (1.0f / (1.0f + drive * 0.22f));
    }

    private float processReverbChannel(
            float input,
            float[][] combs,
            int[] combIdx,
            float[] combFilt,
            float[][] allpasses,
            int[] allpassIdx) {
        float scaled = input * 0.22f;
        float acc = 0f;
        float damp1 = activeReverbDamp;
        float damp2 = 1.0f - damp1;
        float fb = activeReverbRoom;

        for (int i = 0; i < 4; i++) {
            float[] buf = combs[i];
            int idx = combIdx[i];
            float output = buf[idx];
            combFilt[i] = output * damp2 + combFilt[i] * damp1;
            buf[idx] = scaled + combFilt[i] * fb;
            combIdx[i] = (idx + 1) % buf.length;
            acc += output;
        }
        float out = acc * 0.25f;
        for (int i = 0; i < 2; i++) {
            float[] buf = allpasses[i];
            int idx = allpassIdx[i];
            float bufOut = buf[idx];
            float y = -out + bufOut;
            buf[idx] = out + bufOut * 0.5f;
            allpassIdx[i] = (idx + 1) % buf.length;
            out = y;
        }
        return out;
    }

    private float nextTpdfDither() {
        int x = ditherRngState;
        x ^= (x << 13);
        x ^= (x >>> 17);
        x ^= (x << 5);
        int a = (x & 0xFFFF);
        x ^= (x << 13);
        x ^= (x >>> 17);
        x ^= (x << 5);
        ditherRngState = x;
        int b = (x & 0xFFFF);
        return (a - b) * (1.0f / 65536.0f);
    }

    private void updateCpuGovernor(int frames, long elapsedNs) {
        if (frames <= 0) return;
        int sr = Math.max(8000, configuredSampleRate);
        float load = (float) (elapsedNs * 1e-9 * sr / frames);
        float alpha = Math.min(1.0f, frames / (0.35f * sr));
        cpuLoadEma += (load - cpuLoadEma) * alpha;
        publicCpuLoad = cpuLoadEma;
        if (govCooldownFrames > 0) {
            govCooldownFrames -= frames;
        }
        int effMax = bluetoothOutputMode ? Math.min(maxQualityLevel, QUALITY_BALANCED) : maxQualityLevel;
        if (qualityLevel > effMax) {
            applyQualityLevel(effMax);
            govCooldownFrames = 3 * sr;
            govCalmFrames = 0;
            return;
        }
        // Instant safety drop on severe audio-thread spike (no warmup lock on high spikes) to prevent BT/AudioTrack dropouts
        if (adaptiveQualityEnabled && qualityLevel > QUALITY_LITE && (load > 0.45f || (load > 0.34f && govWarmupFrames <= 0))) {
            applyQualityLevel(QUALITY_LITE);
            govCooldownFrames = 4 * sr;
            govCalmFrames = 0;
            return;
        }
        if (govWarmupFrames > 0) {
            govWarmupFrames -= frames;
            return;
        }
        if (!adaptiveQualityEnabled) return;
        if (cpuLoadEma > 0.18f) {
            govCalmFrames = 0;
            if (qualityLevel > QUALITY_LITE && govCooldownFrames <= 0) {
                applyQualityLevel(qualityLevel - 1);
                govCooldownFrames = 3 * sr;
            }
        } else if (cpuLoadEma < 0.08f && qualityLevel < effMax) {
            govCalmFrames += frames;
            if (govCalmFrames > 12 * sr && govCooldownFrames <= 0) {
                applyQualityLevel(qualityLevel + 1);
                govCalmFrames = 0;
                govCooldownFrames = 5 * sr;
            }
        } else {
            govCalmFrames = 0;
        }
    }

    private void applyQualityLevel(int lvl) {
        int clamped = Math.max(QUALITY_LITE, Math.min(QUALITY_ULTRA, lvl));
        qualityLevel = clamped;
        publicQualityLevel = clamped;
    }

    private static void designSecondOrder(boolean lowPass, double fs, double f, double q, double[] out) {
        double w0 = 2.0 * Math.PI * Math.min(f, fs * 0.49) / fs;
        double cs = Math.cos(w0);
        double sn = Math.sin(w0);
        double alpha = sn / (2.0 * q);
        double b0 = lowPass ? (1.0 - cs) * 0.5 : (1.0 + cs) * 0.5;
        double b1 = lowPass ? (1.0 - cs) : -(1.0 + cs);
        double b2 = b0;
        double a0 = 1.0 + alpha;
        double a1 = -2.0 * cs;
        double a2 = 1.0 - alpha;
        out[0] = b0 / a0;
        out[1] = b1 / a0;
        out[2] = b2 / a0;
        out[3] = a1 / a0;
        out[4] = a2 / a0;
    }

    private static double besselI0(double x) {
        double sum = 1.0, term = 1.0, y = x * x / 4.0;
        for (int k = 1; k < 60; k++) {
            term *= y / ((double) k * k);
            sum += term;
            if (term < 1e-12 * sum) break;
        }
        return sum;
    }

    private static float fastLog2(float x) {
        if (x <= 1e-12f) return -40f;
        int bits = Float.floatToRawIntBits(x);
        float e = ((bits >>> 23) & 0xFF) - 127;
        float m = Float.intBitsToFloat((bits & 0x007FFFFF) | 0x3F800000);
        return e + ((-0.34484843f * m + 2.02466578f) * m - 1.67487759f);
    }

    private static float fastExp2(float x) {
        if (x < -120f) return 0f;
        if (x > 120f) x = 120f;
        int i = (int) x;
        if (x < 0f && x != i) i--;
        float f = x - i;
        float p = 1f + f * (0.6931472f + f * (0.2402265f + f * (0.0555041f + f * 0.0096181f)));
        return p * Float.intBitsToFloat((i + 127) << 23);
    }

    private static final class Biquad64 {
        double b0 = 1, b1, b2, a1, a2, z1, z2;

        void set(double[] c) {
            b0 = c[0]; b1 = c[1]; b2 = c[2]; a1 = c[3]; a2 = c[4];
        }

        double process(double x) {
            double y = b0 * x + z1;
            z1 = b1 * x - a1 * y + z2;
            z2 = b2 * x - a2 * y;
            if (z1 < 1e-30 && z1 > -1e-30) z1 = 0.0;
            if (z2 < 1e-30 && z2 > -1e-30) z2 = 0.0;
            return y;
        }

        void reset() {
            z1 = 0.0;
            z2 = 0.0;
        }
    }

    /**
     * Complementary 2nd-Order Linkwitz-Riley (LR2, Q = 0.5) Crossover Split:
     * low (LPF) + high (-HPF) = exact 1st-order all-pass with unity magnitude |H| = 1.000000
     * across 0..Nyquist and -12 dB/oct separation (zero phase dip & zero crossover ripple).
     */
    private static final class Lr2Split {
        double b0L = 1, b1L, b2L, b0H, b1H, b2H, a1, a2;
        double z1L, z2L, z1H, z2H;
        float low, high;

        void design(double fs, double fc) {
            double f = Math.min(fc, fs * 0.45);
            double w0 = 2.0 * Math.PI * f / fs;
            double cosW0 = Math.cos(w0);
            double sinW0 = Math.sin(w0); // alpha = sin(w0) / (2 * 0.5) = sin(w0)
            double invA0 = 1.0 / (1.0 + sinW0);
            double lpB0 = 0.5 * (1.0 - cosW0) * invA0;
            b0L = lpB0;
            b1L = (1.0 - cosW0) * invA0;
            b2L = lpB0;
            // Inverted HPF (-H_hp) so low + high sums to an exact 1st-order all-pass
            double hpB0 = -0.5 * (1.0 + cosW0) * invA0;
            b0H = hpB0;
            b1H = (1.0 + cosW0) * invA0;
            b2H = hpB0;
            a1 = -2.0 * cosW0 * invA0;
            a2 = (1.0 - sinW0) * invA0;
        }

        void process(float x) {
            double xd = x;
            double yL = b0L * xd + z1L;
            z1L = b1L * xd - a1 * yL + z2L;
            z2L = b2L * xd - a2 * yL;
            if (z1L < 1e-30 && z1L > -1e-30) z1L = 0.0;
            if (z2L < 1e-30 && z2L > -1e-30) z2L = 0.0;

            double yH = b0H * xd + z1H;
            z1H = b1H * xd - a1 * yH + z2H;
            z2H = b2H * xd - a2 * yH;
            if (z1H < 1e-30 && z1H > -1e-30) z1H = 0.0;
            if (z2H < 1e-30 && z2H > -1e-30) z2H = 0.0;

            low = (float) yL;
            high = (float) yH;
        }

        void reset() {
            z1L = z2L = z1H = z2H = 0.0;
            low = high = 0f;
        }
    }

    private static final class Lr4 {
        final Biquad64 a = new Biquad64();
        final Biquad64 b = new Biquad64();

        void set(double[] c) {
            a.set(c);
            b.set(c);
        }

        double process(double x) {
            return b.process(a.process(x));
        }

        void reset() {
            a.reset();
            b.reset();
        }
    }

    private static final class TruePeak4x {
        static final int TAPS = 13, M = 49;
        static final float[][] PH = new float[4][TAPS];

        static {
            double beta = 7.0, i0b = besselI0(beta);
            double[] h = new double[M];
            for (int m = 0; m < M; m++) {
                double t = (m - 24) / 4.0;
                double s = (t == 0.0) ? 1.0 : Math.sin(Math.PI * t) / (Math.PI * t);
                double r = (2.0 * m) / (M - 1) - 1.0;
                double w = besselI0(beta * Math.sqrt(Math.max(0.0, 1.0 - r * r))) / i0b;
                h[m] = s * w;
            }
            for (int p = 0; p < 4; p++) {
                double sum = 0.0;
                double[] ph = new double[TAPS];
                for (int k = 0; k < TAPS; k++) {
                    int idx = p + 4 * k;
                    ph[k] = idx < M ? h[idx] : 0.0;
                    sum += ph[k];
                }
                for (int k = 0; k < TAPS; k++) PH[p][k] = (float) (ph[k] / sum);
            }
        }

        final float[] h = new float[2 * TAPS];
        int pos = 0, hot = 0;

        float peak(float x, float thr) {
            h[pos] = x;
            h[pos + TAPS] = x;
            if (++pos == TAPS) pos = 0;
            float ax = Math.abs(x);
            if (ax > thr) hot = TAPS;
            if (hot <= 0) return ax;
            hot--;
            int base = pos + TAPS - 1;
            float m = ax;
            for (int p = 0; p < 4; p++) {
                float s = 0f;
                float[] ph = PH[p];
                for (int k = 0; k < TAPS; k++) s += ph[k] * h[base - k];
                float a = Math.abs(s);
                if (a > m) m = a;
            }
            return m;
        }

        void reset() {
            java.util.Arrays.fill(h, 0f);
            pos = 0;
            hot = 0;
        }
    }

    private static final class FastCompBand {
        float th = -20f, baseRatio = 2.2f, knee = 6f, atk, rel, env = 0f;
        float g = 1f, tg = 1f, sm = 0.4f;
        float lastGrDb = 0f;
        int cnt = 0, dec = 4;

        void set(float thDb, float ratio, float kneeDb, float atkMs, float relMs, int sr) {
            this.th = thDb;
            this.baseRatio = ratio;
            this.knee = kneeDb;
            this.atk = (float) Math.exp(-1.0 / (atkMs * 0.001 * sr));
            this.rel = (float) Math.exp(-1.0 / (relMs * 0.001 * sr));
        }

        void setDec(int d) {
            this.dec = Math.max(1, d);
            this.sm = 2f / (this.dec + 1f);
        }

        float gain(float pk, float driveScale) {
            env = pk > env ? atk * env + (1f - atk) * pk : rel * env + (1f - rel) * pk;
            if (++cnt >= dec) {
                cnt = 0;
                float effRatio = 1f + (baseRatio - 1f) * driveScale;
                float effTh = th - (driveScale - 1f) * 6f;
                float over = 6.0206f * fastLog2(env + 1e-9f) - effTh;
                float slope = 1f - 1f / Math.max(1.05f, effRatio), gr;
                if (2f * over < -knee) gr = 0f;
                else if (2f * over > knee) gr = over * slope;
                else {
                    float t = over + knee * 0.5f;
                    gr = slope * t * t / (2f * knee);
                }
                lastGrDb = gr;
                float makeup = fastExp2((-effTh * slope * 0.35f) * 0.1660964f);
                tg = fastExp2(-gr * 0.1660964f) * makeup;
            }
            g += (tg - g) * sm;
            return g;
        }

        void reset() {
            env = 0f;
            g = 1f;
            tg = 1f;
            lastGrDb = 0f;
            cnt = 0;
        }
    }

    // Fast IEEE-754 bit-level log10 (~12x faster than Math.log10 inside audio sample loop)
    private static float fastLog10(float x) {
        if (x <= 1e-10f) return -10.0f;
        int bits = Float.floatToRawIntBits(x);
        float exp = ((bits >> 23) & 0xFF) - 127;
        bits = (bits & 0x007FFFFF) | 0x3F800000;
        float m = Float.intBitsToFloat(bits);
        float log2 = exp + (-0.34484843f * m + 2.02466578f) * m - 1.67487759f;
        return log2 * 0.3010299957f;
    }
}