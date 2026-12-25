package com.powermusic.audio;

import android.os.SystemClock;
import android.util.Log;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.audio.TeeAudioProcessor;
import com.powermusic.BuildConfig;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Single authoritative stereo PCM tap and THE unified measurement source for every theme.
 *
 * <p>Tap position (verified in NeonAudioService.buildAudioSink): the AudioProcessor chain is
 * {@code [NeonDspAudioProcessor, this tap]}, so samples measured here are POST internal DSP and
 * POST look-ahead limiter/ceiling, i.e. the final PCM handed to DefaultAudioSink/AudioTrack.
 * NOT included (downstream of the tap, by construction): ExoPlayer/AudioTrack volume & fades,
 * Android session AudioEffects (Equalizer/BassBoost/Virtualizer/LoudnessEnhancer when the
 * hardware-FX path is used), Bluetooth codec, DAC/amp/speaker. If a future stage is inserted
 * after this tap, feed its output back via {@link #onExternalOutputSamples} instead of
 * measuring pre-stage samples.
 *
 * <p>Unified ballistics (computed ONCE here, never re-smoothed per theme/view):
 * <ul>
 *   <li>VU: power-domain single-pole, tau = {@link #VU_TAU_SEC} (65 ms) symmetric attack/release,
 *       so a step reaches 99% of final power (99.5% amplitude) in ~300 ms, matching the
 *       ANSI C16.5 VU integration time. Calibration: 0 VU = {@link #VU_REFERENCE_DBFS} dBFS RMS.</li>
 *   <li>Short RMS: power-domain tau = {@link #RMS_SHORT_TAU_SEC} (~50 ms effective window).</li>
 *   <li>Integrated RMS + LUFS short-term: power-domain tau = 3 s. LUFS uses real BS.1770
 *       K-weighting (shelf + RLB biquads, coefficients derived per sample rate), ungated.</li>
 *   <li>Sample Peak / True Peak: instantaneous per emitted frame, plus a hold value that
 *       hangs {@link #PEAK_HOLD_MS} ms then falls at {@link #PEAK_FALL_DB_PER_SEC} dB/s.
 *       True Peak is a 4x oversampling estimate (16-tap windowed-sinc polyphase, gated below
 *       -15 dBFS where the sample peak is reported); it is an estimate, not a certified
 *       BS.1770 meter, and can under-read pathological intersample peaks slightly.</li>
 * </ul>
 * All dBFS values are referenced to digital full scale (1.0 = 0 dBFS); float samples above
 * 1.0 are preserved (not clamped) so over-0 dBFS output is visible instead of hidden.
 */
@OptIn(markerClass = UnstableApi.class)
public class AudioSpectrumTapProcessor implements TeeAudioProcessor.AudioBufferSink {

    public static final int SPECTRUM_BAR_COUNT = 42;
    public static final int ANALYZER_BAND_COUNT = 32;
    public static final int MEL_BAND_COUNT = 28;
    public static final int XY_SAMPLE_COUNT = 80;
    private static final int FFT_SAMPLE_COUNT = 1024;
    private static final int FFT_HALF = FFT_SAMPLE_COUNT / 2;
    private static final long AUDIO_OUTPUT_DELAY_MS = 165L;
    private static final long DEFAULT_FRAME_SPACING_MS = 16L; // Unified 60 fps
    private static final long CLIP_HOLD_MS = 200L;            // 200 ms CLIP latch
    private static final int QUEUE_CAPACITY = 48;

    /** VU calibration: 0 VU = -18 dBFS RMS (EBU alignment level). The old -10.5
     *  reference read 7.5 dB low on EVERY theme, so maximum clean power stayed
     *  in the green OK zone. vuDb = rmsDbfs - VU_REFERENCE_DBFS. */
    public static final float VU_REFERENCE_DBFS = -18.0f;
    /** VU integration: power-domain tau; 99% of step power in ~300 ms (ANSI C16.5). */
    public static final double VU_TAU_SEC = 0.065;
    /** Short-term RMS integration tau (~50 ms effective rectangular window). */
    public static final double RMS_SHORT_TAU_SEC = 0.025;
    /** Integrated RMS / LUFS short-term integration tau. */
    public static final double RMS_INTEGRATED_TAU_SEC = 3.0;
    /** Peak/TP hold hang time before falling. */
    public static final long PEAK_HOLD_MS = 1500L;
    /** Peak/TP hold fall rate after the hang time. */
    public static final float PEAK_FALL_DB_PER_SEC = 12.0f;
    /** Silence floor reported for dBFS/dBTP fields (below this = no signal). */
    public static final float DBFS_FLOOR = -90.0f;
    /** Sample-peak clip threshold: |x| >= 0.989 (-0.1 dBFS), or true peak above 0 dBTP. */
    public static final float CLIP_SAMPLE_THRESHOLD = 0.989f;

    // Bass-type indicator (material character, gain-independent energy ratios).
    public static final int BASS_TYPE_IDLE = 0;
    public static final int BASS_TYPE_LIGHT = 1;   // خفيف (green)
    public static final int BASS_TYPE_MEDIUM = 2;  // متوسط (yellow)
    public static final int BASS_TYPE_HEAVY = 3;   // ثقيل (red)
    /** Long power-integration tau for bass-type band powers (seconds). */
    public static final double BASS_TYPE_TAU_SEC = 2.5;
    /** Bass Type Index thresholds: light < 0.34 <= medium < 0.66 <= heavy. */
    public static final float BASS_TYPE_MEDIUM_MIN = 0.34f;
    public static final float BASS_TYPE_HEAVY_MIN = 0.66f;
    public static final float BASS_TYPE_HYSTERESIS = 0.04f;
    public static final long BASS_TYPE_HOLD_MS = 750L;

    public static final String VERDICT_ANALYZING = "ANALYZING";
    /**
     * Source-container facts only. The tap sits AFTER NeonDsp
     * ([NeonDsp, Tap] in NeonAudioService), so its HF spectrum is
     * post-EQ/exciter/limiter and its bitDepth is the decoded PCM
     * encoding: neither can prove source purity, upscaling, or
     * hi-res provenance. No "PURE LOSSLESS" / "TRUE HI-RES" /
     * "UPSCALED" verdict is ever issued from that signal.
     */
    public static final String VERDICT_LOSSLESS_CONTAINER = "LOSSLESS CONTAINER";
    public static final String VERDICT_LOSSY_CONTAINER = "LOSSY CONTAINER";
    public static final String VERDICT_SOURCE_UNKNOWN = "SOURCE UNKNOWN";

    public interface UnifiedTapListener {
        void onUnifiedFormat(int sampleRateHz, int channelCount, int encoding, int bitDepth);
        void onUnifiedFlush();
        void onUnifiedPcmBuffer(
                float[] left,
                float[] right,
                int frames,
                int sampleRateHz,
                int channelCount,
                int encoding,
                int bitDepth,
                long timestampUptimeMs,
                long processingNs);
        void onUnifiedFftFrame(
                float[] spectrum32,
                float[] mel28,
                float bass20To120Db,
                float bass20To120Norm,
                float splDbfs50ms,
                float leftVuDb,
                float rightVuDb,
                int dominantHz,
                int sampleRateHz,
                long captureUptimeMs,
                int bassType,
                float bassTypeIndex,
                float bassEnergyRatio,
                float subBassShare,
                float bassCentroidHz);
    }

    public static final class SpectrumFrame {
        public final float[] bars = new float[SPECTRUM_BAR_COUNT];
        public final float[] melBands = new float[MEL_BAND_COUNT];
        public final float[] xyLeft = new float[XY_SAMPLE_COUNT];
        public final float[] xyRight = new float[XY_SAMPLE_COUNT];
        public final float[] band10Db = new float[10];
        /** Normalized broadband level: (rmsDbfsShort + 60) / 60 clamped 0..1. No floor/boost. */
        public float energy;
        /** VU needle travel 0..1 = vuDbToScaleNorm(leftVuDb). Same in every theme. */
        public float leftLevel;
        public float rightLevel;
        /** Bass scale travel 0..1 = bassDbToScaleNorm(bassPowerDb). */
        public float bassEnergy;
        /** Treble (>=6 kHz) band RMS on the same (dBFS+60)/60 scale as energy. */
        public float trebleEnergy;
        /** Bass scale position percent 0..100 (= bassEnergy*100). NOT a power percentage. */
        public int bassPowerPercent = 0;
        /** Bass (20-120 Hz) RMS in VU-referenced dB: bassRmsDbfs - VU_REFERENCE_DBFS. */
        public float bassPowerDb = -48.0f;
        /** Bass (20-120 Hz) RMS, dBFS. */
        public float bassRmsDbfs = DBFS_FLOOR;
        /**
         * Legacy name, honest semantics: short-term RMS in dBFS (~50 ms), NOT acoustic SPL.
         * Identical to {@link #rmsDbfsShort}. Acoustic SPL cannot be derived without a
         * calibrated playback chain; views must label any SPL figure as an estimate.
         */
        public float splDbfs50ms = DBFS_FLOOR;
        /** Legacy alias of leftVuDb (VU-referenced dB, 0 VU = -18 dBFS RMS). */
        public float leftAvgDb = -48.0f;
        public float rightAvgDb = -48.0f;
        // ---- Unified measurement snapshot (single source for all themes) ----
        /** Short-term RMS per channel, dBFS (tau 25 ms power integration). */
        public float leftRmsDbfs = DBFS_FLOOR;
        public float rightRmsDbfs = DBFS_FLOOR;
        /** Short-term stereo RMS (mean channel power), dBFS. */
        public float rmsDbfsShort = DBFS_FLOOR;
        /** Integrated stereo RMS (tau 3 s, unweighted), dBFS. */
        public float rmsDbfsIntegrated = DBFS_FLOOR;
        /** VU level per channel, VU units (0 VU = -18 dBFS RMS, tau 65 ms). */
        public float leftVuDb = -48.0f;
        public float rightVuDb = -48.0f;
        /**
         * Master (stereo) VU, VU units: power-domain tau 65 ms integration of the
         * MEAN channel power 0.5*(P_L+P_R), then 10*log10(P) - VU_REFERENCE_DBFS,
         * clamped -48..+12. This is the one master reading for every theme; it is
         * NOT the dB average of left/right and NOT rmsDbfsShort (tau 25 ms)
         * re-referenced. Example: L at 0 VU with R silent reads -3.01 VU.
         */
        public float masterVuDb = -48.0f;
        /** VU peak-hold per channel (hang 1.5 s, fall 12 dB/s), VU units. */
        public float leftVuPeakHoldDb = -48.0f;
        public float rightVuPeakHoldDb = -48.0f;
        /** Instantaneous sample peak since previous frame, dBFS (can exceed 0 for float). */
        public float leftPeakDbfs = DBFS_FLOOR;
        public float rightPeakDbfs = DBFS_FLOOR;
        public float samplePeakDbfs = DBFS_FLOOR;
        /** Sample-peak hold (hang 1.5 s, fall 12 dB/s), dBFS. */
        public float peakHoldDbfs = DBFS_FLOOR;
        /** True-peak estimate (4x windowed-sinc oversampling), dBTP, instantaneous. */
        public float truePeakDbtp = DBFS_FLOOR;
        /** True-peak hold (hang 1.5 s, fall 12 dB/s), dBTP. Use this for warning lamps. */
        public float truePeakHoldDbtp = DBFS_FLOOR;
        /** True when short RMS is above -70 dBFS (signal present, not digital silence). */
        public boolean signalActive = false;
        /**
         * Pearson L/R correlation -1..+1 of this frame's samples. NaN when either
         * channel is at/below -70 dBFS mean power (silence / one channel absent):
         * correlation is undefined there, never +1.00. Consumers must show "--".
         */
        public float phaseCorrelation = Float.NaN;
        /** BS.1770 K-weighted LUFS short-term (tau 3 s, ungated), LUFS. */
        public float lufsShortTerm = DBFS_FLOOR;
        /** Crest factor = samplePeakDbfs - rmsDbfsShort, dB, clamped 0..30. */
        public float crestFactorDb = 0.0f;
        /** Latched exactly 200 ms after the last clip sample, then off deterministically:
         *  sample peak >= -0.1 dBFS or true peak > 0 dBTP. Limiter activity is NOT clip. */
        public boolean clipDetected = false;
        /** Clip events since clear()/flush (events separated by >200 ms count separately). */
        public int clipEventCount = 0;
        /** captureUptimeMs of the most recent clip sample, 0 if none. */
        public long lastClipCaptureMs = 0L;
        // Bass-type indicator: long-integrated (tau 2.5 s) energy ratios of the
        // post-DSP/post-limiter signal; independent of absolute gain by construction.
        /** BASS_TYPE_IDLE/LIGHT/MEDIUM/HEAVY after hysteresis + 750 ms hold. */
        public int bassType = BASS_TYPE_IDLE;
        /** Bass Type Index 0..1 (documented formula in SCIENCE_REFERENCE_AR.md). */
        public float bassTypeIndex = 0f;
        /** P_bass(20-120 Hz) / P_total(>=20 Hz), long-integrated power ratio 0..1. */
        public float bassEnergyRatio = 0f;
        /** P_sub(20-60 Hz) / P_bass(20-120 Hz), long-integrated power ratio 0..1. */
        public float subBassShare = 0f;
        /** Two-band bass centroid estimate (Hz): (35*P_sub + 85*P_60-120)/P_bass. */
        public float bassCentroidHz = 0f;
        /** 0 = unknown until a real PCM format is configured. */
        public int sampleRateHz = 0;
        public int bitDepth = 0;
        public float dominantFreqHz = 0f;
        public String dominantNoteName = "--";
        public float liveBpm = 0.0f;
        public String detectedKeyLabel = "--";
        public String detectedCamelot = "--";
        public float nyquistExtensionRatio = 0f;
        /** 0 = unknown (silence / insufficient HF probe); never invented. */
        public int estimatedCutoffHz = 0;
        public String losslessVerdict = VERDICT_ANALYZING;
        public long captureUptimeMs;
        public long playAtUptimeMs;
    }

    private static final String[] NOTE_NAMES = {
            "C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"
    };
    private static final String[] MAJOR_CAMELOT = {
            "8B", "3B", "10B", "5B", "12B", "7B", "2B", "9B", "4B", "11B", "6B", "1B"
    };
    private static final String[] MINOR_CAMELOT = {
            "5A", "12A", "7A", "2A", "9A", "4A", "11A", "6A", "1A", "8A", "3A", "10A"
    };
    private static final float[] MAJOR_PROFILE = {
            6.35f, 2.23f, 3.48f, 2.33f, 4.38f, 4.09f, 2.52f, 5.19f, 2.39f, 3.66f, 2.29f, 2.88f
    };
    private static final float[] MINOR_PROFILE = {
            6.33f, 2.68f, 3.52f, 5.38f, 2.60f, 3.53f, 2.54f, 4.75f, 3.98f, 2.69f, 3.34f, 3.17f
    };
    private static final double INV_LOG2 = 1.0 / Math.log(2.0);

    // Hardware VU scale points (-20 .. +3 VU -> 0..1 needle travel)
    private static final float[] VU_SCALE_DB = {-20f, -10f, -7f, -5f, -3f, 0f, 1f, 2f, 3f};
    private static final float[] VU_SCALE_NORM = {
            0.0f, 12f / 92f, 24f / 92f, 35f / 92f, 46f / 92f,
            58f / 92f, 70f / 92f, 81f / 92f, 1.0f
    };

    // Hardware 120Hz Bass LED scale points (-40.5 .. +10.5 dB VU-ref -> 0..1 LED travel)
    // Shifted +7.5 with the VU reference so Bass % / LED travel keep the same
    // physical meaning; only the printed bass dB VU value follows 0 VU = -18.
    private static final float[] BASS_SCALE_DB = {-40.5f, -28.5f, -16.5f, -4.5f, 1.5f, 4.5f, 7.5f, 10.5f};
    private static final float[] BASS_SCALE_NORM = {0.0f, 0.04f, 0.28f, 0.54f, 0.72f, 0.84f, 0.96f, 1.0f};

    private final TeeAudioProcessor teeAudioProcessor;
    private final SpectrumFrame[] ring = new SpectrumFrame[QUEUE_CAPACITY];
    private int ringHead = 0;
    private int ringCount = 0;

    // Continuous rolling stereo rings & zero-alloc single 1024-pt stereo FFT state
    private final float[] leftRing = new float[FFT_SAMPLE_COUNT];
    private final float[] rightRing = new float[FFT_SAMPLE_COUNT];
    private int stereoRingWritePos = 0;
    private int stereoRingFilled = 0;
    private float[] pcmForwardL = new float[4096];
    private float[] pcmForwardR = new float[4096];

    private final int[] fftBitRev = new int[FFT_SAMPLE_COUNT];
    private final float[] fftCos = new float[FFT_HALF];
    private final float[] fftSin = new float[FFT_HALF];
    private final float[] fftReal = new float[FFT_SAMPLE_COUNT];
    private final float[] fftImag = new float[FFT_SAMPLE_COUNT];
    private final float[] fftMagMid = new float[FFT_HALF + 1];
    private final float[] fftPowL = new float[FFT_HALF + 1];
    private final float[] fftPowR = new float[FFT_HALF + 1];
    private final float[] fftPowMid = new float[FFT_HALF + 1];
    private final float[] fullHanning = new float[FFT_SAMPLE_COUNT];
    private float fullHanningSqSum = 383.625f;

    private final float[] scratchXyLeft = new float[XY_SAMPLE_COUNT];
    private final float[] scratchXyRight = new float[XY_SAMPLE_COUNT];
    private final float[] barFreqHz = new float[SPECTRUM_BAR_COUNT];
    private final int[] barBinLo = new int[SPECTRUM_BAR_COUNT];
    private final int[] barBinHi = new int[SPECTRUM_BAR_COUNT];
    private final int[] barPitchClass = new int[SPECTRUM_BAR_COUNT];
    private final float[] scratchBars = new float[SPECTRUM_BAR_COUNT];
    private final float[] scratchBarDb = new float[SPECTRUM_BAR_COUNT];

    private final int[] spec32BinLo = new int[ANALYZER_BAND_COUNT];
    private final int[] spec32BinHi = new int[ANALYZER_BAND_COUNT];
    private final float[] scratchSpec32 = new float[ANALYZER_BAND_COUNT];

    private final int[] melBinLo = new int[MEL_BAND_COUNT];
    private final int[] melBinHi = new int[MEL_BAND_COUNT];
    private final float[] scratchMel28 = new float[MEL_BAND_COUNT];
    private final float[] smoothBand10Db = new float[10];

    private int bassBinLo = 1;
    private int bassBinHi = 3;

    // Continuous inter-frame correlation & peak clip accumulators (audio thread)
    private double accumLeftSq = 0.0;
    private double accumRightSq = 0.0;
    private double accumLrProd = 0.0;
    private double accumKWeightedSq = 0.0; // sum over channels of K-weighted mean-square * frames
    private double accumBassTypeTotalSq = 0.0;
    private double accumBassTypeBassSq = 0.0;
    private double accumBassTypeSubSq = 0.0;
    private float accumLeftPeak = 0f;
    private float accumRightPeak = 0f;
    private float accumTruePeak = 0f;     // linear, 4x oversampling estimate
    private int accumFrames = 0;

    // BS.1770 K-weighting biquad state (audio thread), coefficients per sample rate
    private final double[] kShelfB = new double[3];
    private final double[] kShelfA = new double[3];
    private final double[] kRlbA = new double[3]; // RLB numerator is fixed [1,-2,1]
    private int kCoeffRate = -1;
    private double kLx1, kLx2, kLy1, kLy2, kLz1, kLz2, kLw1, kLw2;
    private double kRx1, kRx2, kRy1, kRy2, kRz1, kRz2, kRw1, kRw2;

    // Bass-type filter bank (audio thread): per channel HP20 -> {LP60 x2 = sub,
    // LP120 x2 = bass}; total = HP20 output (>=20 Hz). RBJ Butterworth sections
    // (Q=1/sqrt2); the doubled LP sections form LR4-magnitude low-passes.
    // Coefficients [section][b0,b1,b2,a1,a2]; state [channel][section][x1,x2,y1,y2].
    private final double[][] bassTypeCoeffs = new double[5][5];
    private final double[][][] bassTypeState = new double[2][5][4];
    private int bassTypeCoeffRate = -1;

    // True-peak 4x polyphase windowed-sinc interpolator (16 taps/phase, gated)
    private static final int TP_TAPS = 16;
    private static final float TP_GATE_LINEAR = 0.18f; // ~-15 dBFS; below it TP = sample peak
    private final float[][] tpCoeffs = new float[3][TP_TAPS];
    private final float[] tpHistL = new float[32];
    private final float[] tpHistR = new float[32];
    private int tpHistPos = 0;
    private long tpHistCount = 0L;

    // Worker-thread unified ballistics state (power-domain envelopes)
    private double vuPowerL = 0.0;
    private double vuPowerR = 0.0;
    private double vuPowerMaster = 0.0; // mean channel power, tau = VU_TAU_SEC
    private volatile float latestMasterVuDb = -48.0f;
    private double rmsShortPowerL = 0.0;
    private double rmsShortPowerR = 0.0;
    private double rmsIntegratedPower = 0.0;
    private double lufsPower = 0.0;
    private double bassVuPower = 0.0;
    private double bassPercentPower = 0.0; // tau 600 ms, for the % readout only
    private double bassTypeTotalPower = 0.0;
    private double bassTypeBassPower = 0.0;
    private double bassTypeSubPower = 0.0;
    private int bassTypeDisplayed = BASS_TYPE_IDLE;
    private int bassTypeCandidate = BASS_TYPE_IDLE;
    private long bassTypeCandidateSinceMs = 0L;
    private float peakHoldDb = DBFS_FLOOR;
    private long peakHoldUntilMs = 0L;
    private float truePeakHoldDb = DBFS_FLOOR;
    private long truePeakHoldUntilMs = 0L;
    private float vuPeakHoldDbL = -48f;
    private float vuPeakHoldDbR = -48f;
    private long vuPeakHoldUntilMsL = 0L;
    private long vuPeakHoldUntilMsR = 0L;
    private long prevFrameCaptureMs = 0L;
    private long workerClipHoldUntilMs = 0L;
    private int clipEventCount = 0;
    private long lastClipCaptureMs = 0L;

    // Zero-alloc Beat-Onset BPM Tracker state
    private float runningBassAvg = 0.25f;
    private float prevBassEnergy = 0.0f;
    private long lastBeatOnsetMs = 0L;
    private final float[] beatIntervalsMs = new float[12];
    private final float[] sortedIntervalsScratch = new float[12];
    private int beatIntervalCount = 0;
    private int beatIntervalIdx = 0;
    private float smoothedBpm = 0.0f;

    // Zero-alloc 12-bin Chroma Key & Dominant Note state
    private final float[] chromaAccum = new float[12];
    private int chromaFrameCounter = 0;
    private String currentKeyLabel = "--";
    private String currentCamelot = "--";
    private float lastDomFreqHz = 0f;
    private String lastDomNoteName = "--";

    // Zero-alloc True-Lossless / Fake-FLAC Nyquist probe bin indices
    private int probeRefBin = 120;
    private int probe16Bin = 376;
    private int probe19Bin = 446;
    private volatile float smoothHf16Ratio = 0f;
    private volatile float smoothHf19Ratio = 0f;
    private volatile int hfProbeSampleCount = 0;

    /** 0 = unknown until flush() configures a real PCM format. */
    private volatile int sampleRateHz = 0;
    private volatile int channelCount = 0;
    private volatile int pcmEncoding = 0;
    private int cachedCoeffRate = -1;
    private long lastEnqueuedCaptureMs = 0L;
    private volatile long totalBufferCount = 0L;
    private volatile boolean captureEnabled = true;
    private volatile long frameSpacingMs = DEFAULT_FRAME_SPACING_MS;
    private volatile long outputDelayMs = AUDIO_OUTPUT_DELAY_MS;
    private volatile UnifiedTapListener unifiedTapListener;

    private long workerSeenGen = -1L;

    // Dedicated off-audio-thread analyzer with lock-free drop-if-busy backpressure & generation guard
    private static final class AnalysisSnapshot {
        final float[] leftWindow = new float[FFT_SAMPLE_COUNT];
        final float[] rightWindow = new float[FFT_SAMPLE_COUNT];
        final float[] xyLeft = new float[XY_SAMPLE_COUNT];
        final float[] xyRight = new float[XY_SAMPLE_COUNT];
        double leftSqSum;
        double rightSqSum;
        double lrProductSum;
        double kWeightedSqSum;
        double bassTypeTotalSqSum;
        double bassTypeBassSqSum;
        double bassTypeSubSqSum;
        float leftPeak;
        float rightPeak;
        float truePeak;
        int channelCount;
        int analyzedFrames;
        int validN;
        int sampleRateHz;
        int bitDepth;
        long captureUptimeMs;
        long gen;
    }

    private final AnalysisSnapshot pendingSnapshot = new AnalysisSnapshot();
    private final AtomicBoolean workerBusy = new AtomicBoolean(false);
    private volatile long resetGeneration = 0L;
    /**
     * Analysis worker. This processor lives in the AudioFxEngine
     * singleton (process lifetime, reused across service restarts), so
     * the executor is shut down from AudioFxEngine.shutdown() and
     * lazily recreated by {@link #ensureAnalysisExecutor()} on the next
     * captured frame: closing it can never break reuse, and an idle
     * process does not keep the thread forever. Steady state is one
     * volatile read on the audio thread; creation happens once.
     */
    private volatile ExecutorService analysisExecutor;
    private final Object analysisExecutorLock = new Object();
    private final Runnable analysisTask = this::processSnapshotOnWorker;

    public AudioSpectrumTapProcessor() {
        this.teeAudioProcessor = new TeeAudioProcessor(this);
        for (int i = 0; i < QUEUE_CAPACITY; i++) {
            ring[i] = new SpectrumFrame();
        }
        double wSq = 0.0;
        for (int n = 0; n < FFT_SAMPLE_COUNT; n++) {
            float w = (float) (0.5 * (1.0 - Math.cos(2.0 * Math.PI * n / (FFT_SAMPLE_COUNT - 1))));
            fullHanning[n] = w;
            wSq += w * w;
            int rev = 0;
            int v = n;
            for (int b = 0; b < 10; b++) {
                rev = (rev << 1) | (v & 1);
                v >>>= 1;
            }
            fftBitRev[n] = rev;
        }
        fullHanningSqSum = (float) Math.max(1.0, wSq);
        for (int k = 0; k < FFT_HALF; k++) {
            double ang = -2.0 * Math.PI * k / FFT_SAMPLE_COUNT;
            fftCos[k] = (float) Math.cos(ang);
            fftSin[k] = (float) Math.sin(ang);
        }
        java.util.Arrays.fill(smoothBand10Db, -60f);
        // 4x true-peak interpolator: windowed sinc (Blackman), DC-normalized per phase.
        for (int phase = 1; phase <= 3; phase++) {
            double sum = 0.0;
            for (int k = 0; k < TP_TAPS; k++) {
                int tap = k - (TP_TAPS / 2 - 1); // sample offset relative to left sample
                double d = phase / 4.0 - tap;
                double sinc = Math.abs(d) < 1e-9 ? 1.0 : Math.sin(Math.PI * d) / (Math.PI * d);
                double t = (d + TP_TAPS / 2.0) / TP_TAPS;
                double win = 0.42 - 0.5 * Math.cos(2.0 * Math.PI * t)
                        + 0.08 * Math.cos(4.0 * Math.PI * t);
                tpCoeffs[phase - 1][k] = (float) (sinc * win);
                sum += sinc * win;
            }
            for (int k = 0; k < TP_TAPS; k++) {
                tpCoeffs[phase - 1][k] /= (float) sum;
            }
        }
        updateKWeightingCoefficients(44100);
        updateBassTypeCoefficients(44100);
        updateFrequencyMapping(44100);
    }

    private ExecutorService ensureAnalysisExecutor() {
        ExecutorService executor = analysisExecutor;
        if (executor != null && !executor.isShutdown()) return executor;
        synchronized (analysisExecutorLock) {
            executor = analysisExecutor;
            if (executor == null || executor.isShutdown()) {
                executor = Executors.newSingleThreadExecutor(r -> {
                    Thread t = new Thread(r, "NeonSpectrumWorker");
                    t.setDaemon(true);
                    t.setPriority(Thread.NORM_PRIORITY - 1);
                    return t;
                });
                analysisExecutor = executor;
            }
            return executor;
        }
    }

    /**
     * Graceful stop: an already-queued analysis still runs once (it
     * early-returns when capture is disabled and always clears
     * workerBusy in its finally), then the thread exits. Safe to call
     * repeatedly and while playing; the next captured frame recreates
     * the worker, and workerBusy still serializes snapshot access if
     * the old and new workers briefly overlap.
     */
    public void shutdownAnalysisExecutor() {
        synchronized (analysisExecutorLock) {
            ExecutorService executor = analysisExecutor;
            analysisExecutor = null;
            if (executor != null) executor.shutdown();
        }
    }

    public AudioProcessor getAudioProcessor() {
        return teeAudioProcessor;
    }

    public void setUnifiedTapListener(@Nullable UnifiedTapListener listener) {
        this.unifiedTapListener = listener;
        if (listener != null) {
            listener.onUnifiedFormat(sampleRateHz, channelCount, pcmEncoding, getBitDepth());
        }
    }

    public int getSampleRateHz() {
        return sampleRateHz;
    }

    /** Bits per sample of the configured PCM, 0 = unknown/not configured. */
    public int getBitDepth() {
        switch (pcmEncoding) {
            case C.ENCODING_PCM_8BIT:
                return 8;
            case C.ENCODING_PCM_16BIT:
                return 16;
            case C.ENCODING_PCM_24BIT:
                return 24;
            case C.ENCODING_PCM_32BIT:
            case C.ENCODING_PCM_FLOAT:
                return 32;
            default:
                return 0;
        }
    }

    /** Smoothed measured HF probe ratios (0 until probed on real signal). */
    public float getSmoothHf16Ratio() { return smoothHf16Ratio; }
    public float getSmoothHf19Ratio() { return smoothHf19Ratio; }
    public int getHfProbeSampleCount() { return hfProbeSampleCount; }

    public void setCaptureEnabled(boolean enabled) {
        this.captureEnabled = enabled;
        if (!enabled) {
            clear();
        }
    }

    public void setFrameSpacingMs(long spacingMs) {
        this.frameSpacingMs = Math.max(16L, Math.min(80L, spacingMs));
    }

    public void setOutputDelayMs(long delayMs) {
        this.outputDelayMs = Math.max(40L, Math.min(400L, delayMs));
    }

    public long getTotalBufferCount() {
        return totalBufferCount;
    }

    /**
     * Latest master VU (VU units, -48..+12): tau 65 ms power integration of the
     * mean channel power, identical to {@code SpectrumFrame.masterVuDb} of the
     * most recently analysed frame. -48 before the first frame / after clear().
     */
    public float getLatestMasterVuDb() {
        return latestMasterVuDb;
    }

    public synchronized void clear() {
        resetGeneration++;
        totalBufferCount = 0L;
        ringHead = 0;
        ringCount = 0;
        lastEnqueuedCaptureMs = 0L;
        lastBeatOnsetMs = 0L;
        beatIntervalCount = 0;
        beatIntervalIdx = 0;
        chromaFrameCounter = 0;
        stereoRingWritePos = 0;
        stereoRingFilled = 0;
        java.util.Arrays.fill(leftRing, 0f);
        java.util.Arrays.fill(rightRing, 0f);
        resetAccumulators();
        resetMeasurementState();
        tpHistPos = 0;
        tpHistCount = 0L;
        java.util.Arrays.fill(tpHistL, 0f);
        java.util.Arrays.fill(tpHistR, 0f);
        kLx1 = kLx2 = kLy1 = kLy2 = kLz1 = kLz2 = kLw1 = kLw2 = 0.0;
        kRx1 = kRx2 = kRy1 = kRy2 = kRz1 = kRz2 = kRw1 = kRw2 = 0.0;
        for (double[][] ch : bassTypeState) {
            for (double[] sec : ch) java.util.Arrays.fill(sec, 0.0);
        }
        smoothHf16Ratio = 0f;
        smoothHf19Ratio = 0f;
        hfProbeSampleCount = 0;
        smoothedBpm = 0.0f;
        runningBassAvg = 0.25f;
        prevBassEnergy = 0.0f;
        currentKeyLabel = "--";
        currentCamelot = "--";
        lastDomFreqHz = 0f;
        lastDomNoteName = "--";
        java.util.Arrays.fill(chromaAccum, 0f);
        UnifiedTapListener tapListener = this.unifiedTapListener;
        if (tapListener != null) {
            tapListener.onUnifiedFlush();
        }
    }

    private void resetAccumulators() {
        accumLeftSq = 0.0;
        accumRightSq = 0.0;
        accumLrProd = 0.0;
        accumKWeightedSq = 0.0;
        accumBassTypeTotalSq = 0.0;
        accumBassTypeBassSq = 0.0;
        accumBassTypeSubSq = 0.0;
        accumLeftPeak = 0f;
        accumRightPeak = 0f;
        accumTruePeak = 0f;
        accumFrames = 0;
    }

    private void resetMeasurementState() {
        vuPowerL = 0.0;
        vuPowerR = 0.0;
        vuPowerMaster = 0.0;
        latestMasterVuDb = -48.0f;
        rmsShortPowerL = 0.0;
        rmsShortPowerR = 0.0;
        rmsIntegratedPower = 0.0;
        lufsPower = 0.0;
        bassVuPower = 0.0;
        bassPercentPower = 0.0;
        bassTypeTotalPower = 0.0;
        bassTypeBassPower = 0.0;
        bassTypeSubPower = 0.0;
        bassTypeDisplayed = BASS_TYPE_IDLE;
        bassTypeCandidate = BASS_TYPE_IDLE;
        bassTypeCandidateSinceMs = 0L;
        peakHoldDb = DBFS_FLOOR;
        peakHoldUntilMs = 0L;
        truePeakHoldDb = DBFS_FLOOR;
        truePeakHoldUntilMs = 0L;
        vuPeakHoldDbL = -48f;
        vuPeakHoldDbR = -48f;
        vuPeakHoldUntilMsL = 0L;
        vuPeakHoldUntilMsR = 0L;
        prevFrameCaptureMs = 0L;
        workerClipHoldUntilMs = 0L;
        clipEventCount = 0;
        lastClipCaptureMs = 0L;
    }

    /** BS.1770 K-weighting coefficients for the given sample rate (shelf + RLB high-pass). */
    private void updateKWeightingCoefficients(int sr) {
        if (sr == kCoeffRate || sr <= 0) return;
        kCoeffRate = sr;
        // Stage 1: high shelf (f0=1681.97 Hz, G=+4 dB approx, Q=0.7072)
        double f0 = 1681.974450955533;
        double g = 3.999843853973347;
        double q = 0.7071752369554196;
        double k = Math.tan(Math.PI * f0 / sr);
        double vh = Math.pow(10.0, g / 20.0);
        double vb = Math.pow(vh, 0.4996667741545416);
        double a0 = 1.0 + k / q + k * k;
        kShelfB[0] = (vh + vb * k / q + k * k) / a0;
        kShelfB[1] = 2.0 * (k * k - vh) / a0;
        kShelfB[2] = (vh - vb * k / q + k * k) / a0;
        kShelfA[0] = 1.0;
        kShelfA[1] = 2.0 * (k * k - 1.0) / a0;
        kShelfA[2] = (1.0 - k / q + k * k) / a0;
        // Stage 2: RLB high-pass (f0=38.14 Hz, Q=0.5003), numerator [1,-2,1]
        f0 = 38.13547087602444;
        q = 0.5003270373238773;
        k = Math.tan(Math.PI * f0 / sr);
        a0 = 1.0 + k / q + k * k;
        kRlbA[0] = 1.0;
        kRlbA[1] = 2.0 * (k * k - 1.0) / a0;
        kRlbA[2] = (1.0 - k / q + k * k) / a0;
    }

    /** RBJ Butterworth coefficients for the bass-type filter bank, per sample rate. */
    private void updateBassTypeCoefficients(int sr) {
        if (sr == bassTypeCoeffRate || sr <= 0) return;
        bassTypeCoeffRate = sr;
        setBiquad(bassTypeCoeffs[0], false, 20.0, sr);   // HP 20 (total + branch feed)
        setBiquad(bassTypeCoeffs[1], true, 60.0, sr);    // sub LP60 section 1
        setBiquad(bassTypeCoeffs[2], true, 60.0, sr);    // sub LP60 section 2
        setBiquad(bassTypeCoeffs[3], true, 120.0, sr);   // bass LP120 section 1
        setBiquad(bassTypeCoeffs[4], true, 120.0, sr);   // bass LP120 section 2
    }

    private static void setBiquad(double[] c, boolean lowPass, double freqHz, int sr) {
        double w = 2.0 * Math.PI * freqHz / sr;
        double alpha = Math.sin(w) / (2.0 * 0.7071067811865476);
        double cos = Math.cos(w);
        double b0, b1, b2;
        if (lowPass) {
            b0 = (1.0 - cos) / 2.0; b1 = 1.0 - cos; b2 = (1.0 - cos) / 2.0;
        } else {
            b0 = (1.0 + cos) / 2.0; b1 = -(1.0 + cos); b2 = (1.0 + cos) / 2.0;
        }
        double a0 = 1.0 + alpha;
        c[0] = b0 / a0; c[1] = b1 / a0; c[2] = b2 / a0;
        c[3] = -2.0 * cos / a0; c[4] = (1.0 - alpha) / a0;
    }

    private double runBassTypeSection(int channel, int section, double x) {
        double[] c = bassTypeCoeffs[section];
        double[] st = bassTypeState[channel][section];
        double y = c[0] * x + c[1] * st[0] + c[2] * st[1] - c[3] * st[2] - c[4] * st[3];
        st[1] = st[0]; st[0] = x; st[3] = st[2]; st[2] = y;
        return y;
    }

    /**
     * Bass Type Index from long-integrated band powers (pure function, documented):
     * rB = P_bass/P_total, rS = P_sub/P_bass, centroid fB in Hz.
     * A = clamp((rB-0.10)/0.60), S = clamp((rS-0.15)/0.60),
     * D = clamp((110-fB)/65), BTI = A * (0.55 + 0.45*(0.65*S + 0.35*D)).
     * A gates the index so depth/share cannot invent bass that is not there.
     */
    public static float bassTypeIndex(double bassRatio, double subShare, double centroidHz) {
        double a = clamp01d((bassRatio - 0.10) / 0.60);
        double s = clamp01d((subShare - 0.15) / 0.60);
        double d = clamp01d((110.0 - centroidHz) / 65.0);
        return (float) (a * (0.55 + 0.45 * (0.65 * s + 0.35 * d)));
    }

    private static double clamp01d(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }

    /** Threshold classification with hysteresis relative to the displayed class. */
    public static int classifyBassType(float index, int currentDisplayed) {
        float heavyMin = BASS_TYPE_HEAVY_MIN
                + (currentDisplayed >= BASS_TYPE_HEAVY ? -BASS_TYPE_HYSTERESIS
                        : BASS_TYPE_HYSTERESIS);
        float mediumMin = BASS_TYPE_MEDIUM_MIN
                + (currentDisplayed >= BASS_TYPE_MEDIUM ? -BASS_TYPE_HYSTERESIS
                        : BASS_TYPE_HYSTERESIS);
        if (index >= heavyMin) return BASS_TYPE_HEAVY;
        if (index >= mediumMin) return BASS_TYPE_MEDIUM;
        return BASS_TYPE_LIGHT;
    }

    /**
     * Connection point for a future post-tap stage (e.g. a final gain/effect inserted after
     * this tap in the AudioSink chain): feed that stage's FINAL output samples here and the
     * unified snapshot will measure them instead. Until such a stage exists this must not be
     * called, because the tap already sits post-DSP/post-limiter (see class doc).
     * Samples are interleaved-free deinterleaved float in [-inf,inf], 1.0 = 0 dBFS.
     */
    public synchronized void onExternalOutputSamples(float[] left, float[] right, int frames,
                                                     int sampleRateHz) {
        if (left == null || frames <= 0) return;
        if (sampleRateHz > 0 && sampleRateHz != this.sampleRateHz) {
            this.sampleRateHz = sampleRateHz;
            updateKWeightingCoefficients(sampleRateHz);
            updateBassTypeCoefficients(sampleRateHz);
            updateFrequencyMapping(sampleRateHz);
        }
        int n = Math.min(frames, left.length);
        for (int i = 0; i < n; i++) {
            float l = sanitizeSample(left[i]);
            float r = (right != null && i < right.length) ? sanitizeSample(right[i]) : l;
            accumulateSample(l, r, channelCount >= 2);
        }
    }

    private static float sanitizeSample(float v) {
        if (!Float.isFinite(v)) return 0f;
        // Preserve over-0 dBFS float output (visible clipping), cap only absurd values.
        return Math.max(-4f, Math.min(4f, v));
    }

    /** Per-sample measurement accumulation shared by the tap and the external-output hook. */
    private void accumulateSample(float l, float r, boolean stereo) {
        accumLeftSq += (double) l * l;
        accumRightSq += (double) r * r;
        accumLrProd += (double) l * r;
        float absL = Math.abs(l);
        float absR = Math.abs(r);
        if (absL > accumLeftPeak) accumLeftPeak = absL;
        if (absR > accumRightPeak) accumRightPeak = absR;
        if (absL > accumTruePeak) accumTruePeak = absL;
        if (absR > accumTruePeak) accumTruePeak = absR;

        // K-weighting (BS.1770): shelf -> RLB, per channel
        double y = kShelfB[0] * l + kShelfB[1] * kLx1 + kShelfB[2] * kLx2
                - kShelfA[1] * kLy1 - kShelfA[2] * kLy2;
        kLx2 = kLx1; kLx1 = l; kLy2 = kLy1; kLy1 = y;
        double z = y - 2.0 * kLz1 + kLz2 - kRlbA[1] * kLw1 - kRlbA[2] * kLw2;
        kLz2 = kLz1; kLz1 = y; kLw2 = kLw1; kLw1 = z;
        accumKWeightedSq += z * z;
        if (stereo) {
            double yr = kShelfB[0] * r + kShelfB[1] * kRx1 + kShelfB[2] * kRx2
                    - kShelfA[1] * kRy1 - kShelfA[2] * kRy2;
            kRx2 = kRx1; kRx1 = r; kRy2 = kRy1; kRy1 = yr;
            double zr = yr - 2.0 * kRz1 + kRz2 - kRlbA[1] * kRw1 - kRlbA[2] * kRw2;
            kRz2 = kRz1; kRz1 = yr; kRw2 = kRw1; kRw1 = zr;
            accumKWeightedSq += zr * zr;
        }

        // Bass-type filter bank: mean-channel band powers (never mono-summed,
        // so out-of-phase bass cannot cancel). Ratios only -> gain-independent.
        for (int ch = 0; ch < (stereo ? 2 : 1); ch++) {
            double x = ch == 0 ? l : r;
            double hp = runBassTypeSection(ch, 0, x);
            double sub = runBassTypeSection(ch, 2, runBassTypeSection(ch, 1, hp));
            double bass = runBassTypeSection(ch, 4, runBassTypeSection(ch, 3, hp));
            accumBassTypeTotalSq += hp * hp;
            accumBassTypeSubSq += sub * sub;
            accumBassTypeBassSq += bass * bass;
        }

        // True-peak intersample estimate between samples [c] and [c+1], 8 samples behind head
        tpHistL[tpHistPos] = l;
        tpHistR[tpHistPos] = r;
        tpHistPos = (tpHistPos + 1) & 31;
        tpHistCount++;
        if (tpHistCount > TP_TAPS) {
            int c = (tpHistPos - 9) & 31; // left sample of the interpolated interval
            float gateL = Math.max(Math.abs(tpHistL[c]), Math.abs(tpHistL[(c + 1) & 31]));
            if (gateL >= TP_GATE_LINEAR) {
                float tp = interpolateTruePeak(tpHistL, c);
                if (tp > accumTruePeak) accumTruePeak = tp;
            }
            if (stereo) {
                float gateR = Math.max(Math.abs(tpHistR[c]), Math.abs(tpHistR[(c + 1) & 31]));
                if (gateR >= TP_GATE_LINEAR) {
                    float tp = interpolateTruePeak(tpHistR, c);
                    if (tp > accumTruePeak) accumTruePeak = tp;
                }
            }
        }
        accumFrames++;
    }

    private float interpolateTruePeak(float[] hist, int c) {
        float best = 0f;
        for (int phase = 0; phase < 3; phase++) {
            float[] coeff = tpCoeffs[phase];
            float acc = 0f;
            for (int k = 0; k < TP_TAPS; k++) {
                int idx = (c + k - (TP_TAPS / 2 - 1)) & 31;
                acc += coeff[k] * hist[idx];
            }
            float a = Math.abs(acc);
            if (a > best) best = a;
        }
        return best;
    }

    @Override
    public synchronized void flush(int sampleRateHz, int channelCount, int encoding) {
        this.sampleRateHz = Math.max(0, sampleRateHz);
        this.channelCount = Math.max(0, channelCount);
        this.pcmEncoding = encoding;
        if (this.sampleRateHz > 0 && this.sampleRateHz != cachedCoeffRate) {
            updateFrequencyMapping(this.sampleRateHz);
        }
        if (this.sampleRateHz > 0) {
            updateKWeightingCoefficients(this.sampleRateHz);
            updateBassTypeCoefficients(this.sampleRateHz);
        }
        clear();
        UnifiedTapListener tapListener = this.unifiedTapListener;
        if (tapListener != null) {
            tapListener.onUnifiedFormat(this.sampleRateHz, this.channelCount, this.pcmEncoding, getBitDepth());
        }
    }

    @Override
    public synchronized void handleBuffer(ByteBuffer buffer) {
        if (!captureEnabled || buffer == null || !buffer.hasRemaining()) {
            return;
        }
        int bytesPerSample = getBytesPerSample(pcmEncoding);
        if (bytesPerSample <= 0 || channelCount <= 0) {
            return;
        }
        int frameBytes = bytesPerSample * channelCount;
        int startPos = buffer.position();
        int remaining = buffer.remaining();
        int totalFrames = remaining / frameBytes;
        if (totalFrames <= 0) {
            return;
        }

        // ONE AudioBuffer -> ONE Authoritative Monotonic Timestamp
        final long startNs = SystemClock.elapsedRealtimeNanos();
        final long bufferTimestampMs = SystemClock.uptimeMillis();
        final int curBitDepth = getBitDepth();
        final UnifiedTapListener tapListener = this.unifiedTapListener;

        if (tapListener != null && pcmForwardL.length < totalFrames) {
            int nextCap = Math.max(totalFrames, pcmForwardL.length * 2);
            pcmForwardL = new float[nextCap];
            pcmForwardR = new float[nextCap];
        }

        ByteOrder originalOrder = buffer.order();
        buffer.order(ByteOrder.LITTLE_ENDIAN);

        totalBufferCount++;
        int xyCount = 0;
        int xyStride = Math.max(1, totalFrames / XY_SAMPLE_COUNT);
        int xyCountdown = 0;
        boolean emitFrame = (lastEnqueuedCaptureMs == 0L)
                || ((bufferTimestampMs - lastEnqueuedCaptureMs) >= frameSpacingMs);

        for (int f = 0; f < totalFrames; f++) {
            int offset = startPos + f * frameBytes;
            float l = readSampleNormalized(buffer, offset, pcmEncoding);
            float r = channelCount >= 2
                    ? readSampleNormalized(buffer, offset + bytesPerSample, pcmEncoding)
                    : l;

            if (tapListener != null) {
                pcmForwardL[f] = l;
                pcmForwardR[f] = r;
            }

            accumulateSample(l, r, channelCount >= 2);

            leftRing[stereoRingWritePos] = l;
            rightRing[stereoRingWritePos] = r;
            stereoRingWritePos = (stereoRingWritePos + 1) & (FFT_SAMPLE_COUNT - 1);
            if (stereoRingFilled < FFT_SAMPLE_COUNT) {
                stereoRingFilled++;
            }

            if (emitFrame && xyCount < XY_SAMPLE_COUNT) {
                if (xyCountdown <= 0) {
                    scratchXyLeft[xyCount] = l;
                    scratchXyRight[xyCount] = r;
                    xyCount++;
                    xyCountdown = xyStride - 1;
                } else {
                    xyCountdown--;
                }
            }
        }

        buffer.order(originalOrder);

        if (tapListener != null) {
            long procNs = Math.max(0L, SystemClock.elapsedRealtimeNanos() - startNs);
            tapListener.onUnifiedPcmBuffer(
                    pcmForwardL,
                    pcmForwardR,
                    totalFrames,
                    sampleRateHz,
                    channelCount,
                    pcmEncoding,
                    curBitDepth,
                    bufferTimestampMs,
                    procNs);
        }

        if (!emitFrame || accumFrames <= 0) {
            return;
        }
        if (!workerBusy.compareAndSet(false, true)) {
            return;
        }
        lastEnqueuedCaptureMs = bufferTimestampMs;

        for (int i = xyCount; i < XY_SAMPLE_COUNT; i++) {
            scratchXyLeft[i] = 0f;
            scratchXyRight[i] = 0f;
        }

        AnalysisSnapshot snap = pendingSnapshot;
        snap.gen = resetGeneration;
        snap.captureUptimeMs = bufferTimestampMs;
        snap.sampleRateHz = sampleRateHz;
        snap.bitDepth = curBitDepth;
        snap.leftSqSum = accumLeftSq;
        snap.rightSqSum = accumRightSq;
        snap.lrProductSum = accumLrProd;
        snap.kWeightedSqSum = accumKWeightedSq;
        snap.bassTypeTotalSqSum = accumBassTypeTotalSq;
        snap.bassTypeBassSqSum = accumBassTypeBassSq;
        snap.bassTypeSubSqSum = accumBassTypeSubSq;
        snap.leftPeak = accumLeftPeak;
        snap.rightPeak = accumRightPeak;
        snap.truePeak = accumTruePeak;
        snap.channelCount = channelCount;
        snap.analyzedFrames = accumFrames;
        resetAccumulators();

        System.arraycopy(scratchXyLeft, 0, snap.xyLeft, 0, XY_SAMPLE_COUNT);
        System.arraycopy(scratchXyRight, 0, snap.xyRight, 0, XY_SAMPLE_COUNT);

        int validN = Math.max(16, Math.min(FFT_SAMPLE_COUNT, stereoRingFilled));
        int readStart = (stereoRingWritePos - validN + FFT_SAMPLE_COUNT) & (FFT_SAMPLE_COUNT - 1);
        snap.validN = validN;
        if (validN == FFT_SAMPLE_COUNT) {
            int firstChunk = FFT_SAMPLE_COUNT - readStart;
            System.arraycopy(leftRing, readStart, snap.leftWindow, 0, firstChunk);
            System.arraycopy(rightRing, readStart, snap.rightWindow, 0, firstChunk);
            if (readStart > 0) {
                System.arraycopy(leftRing, 0, snap.leftWindow, firstChunk, readStart);
                System.arraycopy(rightRing, 0, snap.rightWindow, firstChunk, readStart);
            }
        } else {
            for (int i = 0; i < validN; i++) {
                int idx = (readStart + i) & (FFT_SAMPLE_COUNT - 1);
                snap.leftWindow[i] = leftRing[idx];
                snap.rightWindow[i] = rightRing[idx];
            }
        }

        try {
            ensureAnalysisExecutor().execute(analysisTask);
        } catch (Throwable ignored) {
            // Executor shut down concurrently (service destroy): drop
            // this frame; the next captured frame recreates the worker.
            workerBusy.set(false);
        }
    }

    private void processSnapshotOnWorker() {
        try {
            final AnalysisSnapshot snap = pendingSnapshot;
            if (!captureEnabled || snap.gen != resetGeneration || snap.analyzedFrames <= 0) {
                return;
            }

            final int sr = Math.max(8000, snap.sampleRateHz);
            if (sr != cachedCoeffRate) {
                updateFrequencyMapping(sr);
            }
            if (workerSeenGen != snap.gen) {
                workerSeenGen = snap.gen;
                resetMeasurementState();
            }

            final int analyzedFrames = snap.analyzedFrames;
            final double leftSqSum = snap.leftSqSum;
            final double rightSqSum = snap.rightSqSum;
            final double lrProductSum = snap.lrProductSum;
            final float leftPeak = snap.leftPeak;
            final float rightPeak = snap.rightPeak;
            final long now = snap.captureUptimeMs;

            // ---- Unified measurement ballistics (once, here, for every theme) ----
            // dt is AUDIO time covered by the accumulators, not wall time, so dropped/
            // coalesced frames still integrate correctly.
            double dtSec = Math.max(0.001, Math.min(1.0, analyzedFrames / (double) sr));
            double alphaVu = 1.0 - Math.exp(-dtSec / VU_TAU_SEC);
            double alphaShort = 1.0 - Math.exp(-dtSec / RMS_SHORT_TAU_SEC);
            double alphaLong = 1.0 - Math.exp(-dtSec / RMS_INTEGRATED_TAU_SEC);
            double meanPowerL = leftSqSum / analyzedFrames;
            double meanPowerR = rightSqSum / analyzedFrames;
            double meanPower = 0.5 * (meanPowerL + meanPowerR);
            vuPowerL += (meanPowerL - vuPowerL) * alphaVu;
            vuPowerR += (meanPowerR - vuPowerR) * alphaVu;
            // Master VU: same tau 65 ms power integration, fed with the mean
            // channel power (not an average of the two dB readings).
            vuPowerMaster += (meanPower - vuPowerMaster) * alphaVu;
            // Stereo correlation of this frame. Undefined (NaN, shown "--") when
            // either channel's mean power is at/below -70 dBFS (1e-7): silence or
            // a missing channel must never read as perfect +1.00 correlation.
            double geoMeanPower = Math.sqrt(meanPowerL * meanPowerR);
            float correlation = geoMeanPower > 1e-7
                    ? Math.max(-1.0f, Math.min(1.0f,
                            (float) (lrProductSum / (analyzedFrames * geoMeanPower))))
                    : Float.NaN;
            rmsShortPowerL += (meanPowerL - rmsShortPowerL) * alphaShort;
            rmsShortPowerR += (meanPowerR - rmsShortPowerR) * alphaShort;
            rmsIntegratedPower += (meanPower - rmsIntegratedPower) * alphaLong;
            // BS.1770: loudness power = sum over channels of K-weighted mean square
            double kMeanPowerSum = snap.kWeightedSqSum / analyzedFrames;
            lufsPower += (kMeanPowerSum - lufsPower) * alphaLong;

            float leftRmsDbfs = powerToDbfs(rmsShortPowerL);
            float rightRmsDbfs = powerToDbfs(rmsShortPowerR);
            float rmsDbfsShort = powerToDbfs(0.5 * (rmsShortPowerL + rmsShortPowerR));
            float rmsDbfsIntegrated = powerToDbfs(rmsIntegratedPower);
            float lufs = lufsPower > 1e-12
                    ? (float) Math.max(DBFS_FLOOR, -0.691 + 10.0 * Math.log10(lufsPower))
                    : DBFS_FLOOR;
            float leftVuDb = powerToVuDb(vuPowerL);
            float rightVuDb = powerToVuDb(vuPowerR);
            float masterVuDb = powerToVuDb(vuPowerMaster); // clamped -48..+12
            latestMasterVuDb = masterVuDb;
            float leftLevel = vuDbToScaleNorm(leftVuDb);
            float rightLevel = vuDbToScaleNorm(rightVuDb);

            float leftPeakDbfs = linearToDbfs(leftPeak);
            float rightPeakDbfs = linearToDbfs(rightPeak);
            float samplePeakDbfs = Math.max(leftPeakDbfs, rightPeakDbfs);
            float truePeakDbtp = linearToDbfs(Math.max(snap.truePeak,
                    Math.max(leftPeak, rightPeak)));
            double wallDtSec = prevFrameCaptureMs > 0L
                    ? Math.max(0.0, Math.min(1.0, (now - prevFrameCaptureMs) / 1000.0))
                    : dtSec;
            prevFrameCaptureMs = now;
            peakHoldDb = updatePeakHold(peakHoldDb, samplePeakDbfs, now, wallDtSec, true);
            truePeakHoldDb = updatePeakHold(truePeakHoldDb, truePeakDbtp, now, wallDtSec, false);
            vuPeakHoldDbL = updateVuPeakHold(vuPeakHoldDbL, leftVuDb, now, wallDtSec, true);
            vuPeakHoldDbR = updateVuPeakHold(vuPeakHoldDbR, rightVuDb, now, wallDtSec, false);
            float crestDb = rmsDbfsShort > DBFS_FLOOR + 1f
                    ? Math.max(0f, Math.min(30f, samplePeakDbfs - rmsDbfsShort))
                    : 0f;
            boolean signalActive = rmsDbfsShort > -70f;
            if (Math.max(leftPeak, rightPeak) >= CLIP_SAMPLE_THRESHOLD || truePeakDbtp > 0f) {
                if (now >= workerClipHoldUntilMs) clipEventCount++;
                lastClipCaptureMs = now;
                workerClipHoldUntilMs = now + CLIP_HOLD_MS;
            }
            boolean clipLatched = now < workerClipHoldUntilMs;

            // ONE Complex Stereo FFT: Re = L * w, Im = R * w
            int validN = snap.validN;
            double winSqSum;
            if (validN == FFT_SAMPLE_COUNT) {
                for (int i = 0; i < FFT_SAMPLE_COUNT; i++) {
                    float w = fullHanning[i];
                    fftReal[i] = snap.leftWindow[i] * w;
                    fftImag[i] = snap.rightWindow[i] * w;
                }
                winSqSum = fullHanningSqSum;
            } else {
                float denomWin = Math.max(1, validN - 1);
                double wAcc = 0.0;
                for (int i = 0; i < validN; i++) {
                    float w = (float) (0.5 * (1.0 - Math.cos(2.0 * Math.PI * i / denomWin)));
                    fftReal[i] = snap.leftWindow[i] * w;
                    fftImag[i] = snap.rightWindow[i] * w;
                    wAcc += w * w;
                }
                for (int i = validN; i < FFT_SAMPLE_COUNT; i++) {
                    fftReal[i] = 0f;
                    fftImag[i] = 0f;
                }
                winSqSum = Math.max(1.0, wAcc);
            }

            runRadix2Fft(fftReal, fftImag);

            // Extract L[k], R[k], and Mid[k] using Hermitian symmetry from THAT SINGLE FFT
            final float magScale = 4.0f / validN;
            final double fftPowerNorm = 1.0 / (FFT_SAMPLE_COUNT * winSqSum);

            double leftParsevalSum = (double) fftReal[0] * fftReal[0];
            double rightParsevalSum = (double) fftImag[0] * fftImag[0];
            double midParsevalSum = 0.25 * (fftReal[0] + fftImag[0]) * (fftReal[0] + fftImag[0]);
            fftPowL[0] = (float) leftParsevalSum;
            fftPowR[0] = (float) rightParsevalSum;
            fftPowMid[0] = (float) midParsevalSum;
            fftMagMid[0] = 0f;

            int peakFftBin = 1;
            float peakBinMag = 0f;
            int nyquistMaxBin = Math.min(FFT_HALF, Math.max(4, Math.round(FFT_SAMPLE_COUNT * 0.45f)));

            for (int k = 1; k < FFT_HALF; k++) {
                float reA = fftReal[k];
                float imA = fftImag[k];
                float reB = fftReal[FFT_SAMPLE_COUNT - k];
                float imB = fftImag[FFT_SAMPLE_COUNT - k];

                float lRe = 0.5f * (reA + reB);
                float lIm = 0.5f * (imA - imB);
                float rRe = 0.5f * (imA + imB);
                float rIm = 0.5f * (reB - reA);

                float lSq = lRe * lRe + lIm * lIm;
                float rSq = rRe * rRe + rIm * rIm;
                float mRe = 0.5f * (lRe + rRe);
                float mIm = 0.5f * (lIm + rIm);
                float mSq = mRe * mRe + mIm * mIm;

                fftPowL[k] = lSq;
                fftPowR[k] = rSq;
                fftPowMid[k] = mSq;
                leftParsevalSum += 2.0 * lSq;
                rightParsevalSum += 2.0 * rSq;
                midParsevalSum += 2.0 * mSq;

                float m = (float) Math.sqrt(mSq) * magScale;
                fftMagMid[k] = m;
                if (k <= nyquistMaxBin && m > peakBinMag) {
                    peakBinMag = m;
                    peakFftBin = k;
                }
            }
            {
                float lN = fftReal[FFT_HALF];
                float rN = fftImag[FFT_HALF];
                float mN = 0.5f * (lN + rN);
                float lSqN = lN * lN;
                float rSqN = rN * rN;
                float mSqN = mN * mN;
                fftPowL[FFT_HALF] = lSqN;
                fftPowR[FFT_HALF] = rSqN;
                fftPowMid[FFT_HALF] = mSqN;
                leftParsevalSum += lSqN;
                rightParsevalSum += rSqN;
                midParsevalSum += mSqN;
                float m = Math.abs(mN) * magScale;
                fftMagMid[FFT_HALF] = m;
                if (FFT_HALF <= nyquistMaxBin && m > peakBinMag) {
                    peakBinMag = m;
                    peakFftBin = FFT_HALF;
                }
            }

            // 1. Spectrum bars = true band RMS (mean channel power, Parseval) in dBFS,
            // mapped on ONE documented scale: norm = (dBFS + 60) / 60, clamped 0..1.
            // No frequency tilt, no perceptual boost, no artificial floor.
            for (int b = 0; b < SPECTRUM_BAR_COUNT; b++) {
                float db = bandRmsDbfs(barBinLo[b], barBinHi[b], fftPowerNorm);
                scratchBarDb[b] = db;
                scratchBars[b] = dbfsToNorm60(db);
            }
            for (int b = 0; b < ANALYZER_BAND_COUNT; b++) {
                scratchSpec32[b] = dbfsToNorm60(
                        bandRmsDbfs(spec32BinLo[b], spec32BinHi[b], fftPowerNorm));
            }
            for (int m = 0; m < MEL_BAND_COUNT; m++) {
                scratchMel28[m] = dbfsToNorm60(
                        bandRmsDbfs(melBinLo[m], melBinHi[m], fftPowerNorm));
            }
            // Treble energy: >=6 kHz band RMS on the same scale
            int trebleBinLo = Math.max(1, Math.min(FFT_HALF,
                    (int) Math.floor(6000.0 * FFT_SAMPLE_COUNT / sr)));
            float trebleEnergy = dbfsToNorm60(bandRmsDbfs(trebleBinLo, FFT_HALF, fftPowerNorm));

            if (peakBinMag > 0.015f) {
                float deltaBin = 0f;
                if (peakFftBin > 1 && peakFftBin < FFT_HALF) {
                    float a = fftMagMid[peakFftBin - 1];
                    float b = fftMagMid[peakFftBin];
                    float c = fftMagMid[peakFftBin + 1];
                    float d = a - 2f * b + c;
                    if (Math.abs(d) > 1e-6f) {
                        deltaBin = Math.max(-0.5f, Math.min(0.5f, 0.5f * (a - c) / d));
                    }
                }
                float freq = ((peakFftBin + deltaBin) * sr) / (float) FFT_SAMPLE_COUNT;
                lastDomFreqHz = freq;
                lastDomNoteName = freqToNoteName(freq);
            } else {
                lastDomFreqHz = 0f;
                lastDomNoteName = "--";
            }

            // 2. BASS (20-120 Hz): mean-channel Parseval power (not mid, so out-of-phase
            // bass does not cancel), integrated with the same VU tau as the VU meters.
            double bassParsevalSum = 0.0;
            for (int k = bassBinLo; k <= bassBinHi; k++) {
                double w = (k == 0 || k == FFT_HALF) ? 1.0 : 2.0;
                bassParsevalSum += w * 0.5 * (fftPowL[k] + fftPowR[k]);
            }
            double bassPower = Math.max(0.0, bassParsevalSum * fftPowerNorm);
            bassVuPower += (bassPower - bassVuPower) * alphaVu;
            float bassRmsDbfs = powerToDbfs(bassVuPower);
            float bassPowerDb = powerToVuDb(bassVuPower); // VU-referenced, as legacy consumers expect
            float combinedBassNorm = bassDbToScaleNorm(bassPowerDb);
            // Bluetooth Bass % readout (6.2.1): same scale-position definition,
            // but from bass power integrated with tau = 600 ms instead of the
            // VU tau (65 ms) that swung the readout 65-98% between beats.
            // P_pct += (1-exp(-dt/0.600))*(P_bass-P_pct);
            // % = round(100 * bassScaleNorm(10*log10(P_pct) - VU_REFERENCE_DBFS)).
            // combinedBassNorm (visuals/haptics) stays responsive at VU tau.
            double alphaBassPct = 1.0 - Math.exp(-dtSec / 0.600);
            bassPercentPower += (bassPower - bassPercentPower) * alphaBassPct;
            float bassPercentNorm = bassDbToScaleNorm(powerToVuDb(bassPercentPower));
            int bassPowerPercent = Math.max(0, Math.min(100,
                    Math.round(bassPercentNorm * 100f)));

            // Bass-type indicator: long power integration (tau 2.5 s) of the
            // filter-bank band powers. All three envelopes share one alpha, so
            // ratios are meaningful from the first seconds and independent of
            // absolute gain. Gate: total >= -60 dBFS RMS long-integrated.
            double alphaBassType = 1.0 - Math.exp(-dtSec / BASS_TYPE_TAU_SEC);
            double chDiv = snap.channelCount >= 2 ? 2.0 : 1.0;
            bassTypeTotalPower += (snap.bassTypeTotalSqSum / (analyzedFrames * chDiv)
                    - bassTypeTotalPower) * alphaBassType;
            bassTypeBassPower += (snap.bassTypeBassSqSum / (analyzedFrames * chDiv)
                    - bassTypeBassPower) * alphaBassType;
            bassTypeSubPower += (snap.bassTypeSubSqSum / (analyzedFrames * chDiv)
                    - bassTypeSubPower) * alphaBassType;
            float bassEnergyRatio = 0f;
            float subBassShare = 0f;
            float bassCentroidHz = 0f;
            float bassTypeIndex = 0f;
            if (bassTypeTotalPower > 1e-6) { // > -60 dBFS RMS
                bassEnergyRatio = (float) clamp01d(
                        bassTypeBassPower / bassTypeTotalPower);
                if (bassTypeBassPower > 1e-12) {
                    subBassShare = (float) clamp01d(
                            bassTypeSubPower / bassTypeBassPower);
                    double midBassPower = Math.max(0.0,
                            bassTypeBassPower - bassTypeSubPower);
                    // Geometric band centres: sqrt(20*60)=34.6, sqrt(60*120)=84.9
                    bassCentroidHz = (float) ((35.0 * bassTypeSubPower
                            + 85.0 * midBassPower) / bassTypeBassPower);
                }
                bassTypeIndex = bassTypeIndex(bassEnergyRatio, subBassShare,
                        bassCentroidHz);
                int candidate = classifyBassType(bassTypeIndex, bassTypeDisplayed);
                if (candidate == bassTypeDisplayed) {
                    bassTypeCandidate = candidate;
                    bassTypeCandidateSinceMs = 0L;
                } else if (bassTypeDisplayed == BASS_TYPE_IDLE) {
                    bassTypeDisplayed = candidate;
                    bassTypeCandidate = candidate;
                    bassTypeCandidateSinceMs = 0L;
                } else if (candidate != bassTypeCandidate
                        || bassTypeCandidateSinceMs == 0L) {
                    bassTypeCandidate = candidate;
                    bassTypeCandidateSinceMs = now;
                } else if (now - bassTypeCandidateSinceMs >= BASS_TYPE_HOLD_MS) {
                    bassTypeDisplayed = candidate;
                    bassTypeCandidateSinceMs = 0L;
                }
            } else {
                bassTypeDisplayed = BASS_TYPE_IDLE;
                bassTypeCandidate = BASS_TYPE_IDLE;
                bassTypeCandidateSinceMs = 0L;
            }
            int bassType = bassTypeDisplayed;

            if (signalActive) {
                updateBpmTracker(combinedBassNorm, now);
                updateChromaAnd10BandProfile(scratchBars);
            } else {
                // Silence: BPM/Key/dominant are zero/unknown, never the last
                // values held over from earlier music. Chroma/beat history
                // is cleared so the next signal re-detects from scratch.
                smoothedBpm = 0.0f;
                beatIntervalCount = 0;
                beatIntervalIdx = 0;
                lastBeatOnsetMs = 0L;
                currentKeyLabel = "--";
                currentCamelot = "--";
                java.util.Arrays.fill(chromaAccum, 0f);
                lastDomFreqHz = 0f;
                lastDomNoteName = "--";
                // Keep the 10-band profile decaying honestly via scratchBars.
                updateChromaAnd10BandProfile(scratchBars);
                currentKeyLabel = "--";
                currentCamelot = "--";
                java.util.Arrays.fill(chromaAccum, 0f);
            }

            boolean hfProbeFresh = false;
            if (signalActive && rmsDbfsShort > -60f && sr >= 36000) {
                float refMag = maxBinWindow(fftMagMid, probeRefBin);
                float mag16 = maxBinWindow(fftMagMid, probe16Bin);
                float mag19 = maxBinWindow(fftMagMid, probe19Bin);
                if (refMag > 0.008f) {
                    float r16 = Math.min(1.0f, mag16 / refMag);
                    float r19 = Math.min(1.0f, mag19 / refMag);
                    float alpha = hfProbeSampleCount < 6 ? 0.35f : 0.10f;
                    smoothHf16Ratio += (r16 - smoothHf16Ratio) * alpha;
                    smoothHf19Ratio += (r19 - smoothHf19Ratio) * alpha;
                    hfProbeSampleCount++;
                    hfProbeFresh = true;
                }
            }
            if (!signalActive) {
                // Silence invalidates the HF audit: no cutoff/verdict may be
                // reported from stale ratios or invented defaults.
                smoothHf16Ratio = 0f;
                smoothHf19Ratio = 0f;
                hfProbeSampleCount = 0;
            }
            boolean hfKnown = hfProbeFresh && hfProbeSampleCount >= 4;
            float nyquistScore = hfKnown
                    ? Math.max(0f, Math.min(1f, smoothHf16Ratio * 0.65f + smoothHf19Ratio * 1.15f))
                    : 0f;
            int estCutoff = hfKnown
                    ? estimateCutoffFrequencyHz(sr, smoothHf16Ratio, smoothHf19Ratio) : 0;
            // The tap measures post-DSP decoded PCM only: it knows
            // nothing about the source container, so it issues no
            // source verdict at all. AudioFxEngine derives the
            // container verdict from the track's real format/rate.
            // estCutoff above remains a post-DSP HF EST, labelled as
            // such wherever it is displayed.
            String verdict = VERDICT_ANALYZING;

            // Forward unified FFT outputs from THIS SINGLE FFT to AudioAnalyzer
            UnifiedTapListener tapListener = this.unifiedTapListener;
            if (tapListener != null) {
                float bassDbfsRaw = bassRmsDbfs;
                int domHzInt = lastDomFreqHz >= 16f ? Math.round(lastDomFreqHz) : 0;
                tapListener.onUnifiedFftFrame(
                        scratchSpec32,
                        scratchMel28,
                        bassDbfsRaw,
                        combinedBassNorm,
                        rmsDbfsShort,
                        leftVuDb,
                        rightVuDb,
                        domHzInt,
                        sr,
                        now,
                        bassType,
                        bassTypeIndex,
                        bassEnergyRatio,
                        subBassShare,
                        bassCentroidHz);
            }

            synchronized (this) {
                if (!captureEnabled || snap.gen != resetGeneration) {
                    return;
                }
                SpectrumFrame targetFrame;
                if (ringCount < QUEUE_CAPACITY) {
                    int idx = (ringHead + ringCount) % QUEUE_CAPACITY;
                    targetFrame = ring[idx];
                    ringCount++;
                } else {
                    targetFrame = ring[ringHead];
                    ringHead = (ringHead + 1) % QUEUE_CAPACITY;
                }
                System.arraycopy(snap.xyLeft, 0, targetFrame.xyLeft, 0, XY_SAMPLE_COUNT);
                System.arraycopy(snap.xyRight, 0, targetFrame.xyRight, 0, XY_SAMPLE_COUNT);
                System.arraycopy(scratchBars, 0, targetFrame.bars, 0, SPECTRUM_BAR_COUNT);
                System.arraycopy(scratchMel28, 0, targetFrame.melBands, 0, MEL_BAND_COUNT);
                System.arraycopy(smoothBand10Db, 0, targetFrame.band10Db, 0, 10);
                targetFrame.dominantFreqHz = lastDomFreqHz;
                targetFrame.dominantNoteName = lastDomNoteName;
                targetFrame.liveBpm = smoothedBpm;
                targetFrame.detectedKeyLabel = currentKeyLabel;
                targetFrame.detectedCamelot = currentCamelot;
                targetFrame.leftLevel = leftLevel;
                targetFrame.rightLevel = rightLevel;
                targetFrame.leftAvgDb = leftVuDb;
                targetFrame.rightAvgDb = rightVuDb;
                targetFrame.leftVuDb = leftVuDb;
                targetFrame.rightVuDb = rightVuDb;
                targetFrame.masterVuDb = masterVuDb;
                targetFrame.leftVuPeakHoldDb = vuPeakHoldDbL;
                targetFrame.rightVuPeakHoldDb = vuPeakHoldDbR;
                targetFrame.leftRmsDbfs = leftRmsDbfs;
                targetFrame.rightRmsDbfs = rightRmsDbfs;
                targetFrame.rmsDbfsShort = rmsDbfsShort;
                targetFrame.rmsDbfsIntegrated = rmsDbfsIntegrated;
                targetFrame.leftPeakDbfs = leftPeakDbfs;
                targetFrame.rightPeakDbfs = rightPeakDbfs;
                targetFrame.samplePeakDbfs = samplePeakDbfs;
                targetFrame.peakHoldDbfs = peakHoldDb;
                targetFrame.truePeakDbtp = truePeakDbtp;
                targetFrame.truePeakHoldDbtp = truePeakHoldDb;
                targetFrame.signalActive = signalActive;
                targetFrame.phaseCorrelation = correlation;
                targetFrame.lufsShortTerm = lufs;
                targetFrame.crestFactorDb = crestDb;
                targetFrame.clipDetected = clipLatched;
                targetFrame.clipEventCount = clipEventCount;
                targetFrame.lastClipCaptureMs = lastClipCaptureMs;
                targetFrame.bassEnergy = combinedBassNorm;
                targetFrame.bassPowerPercent = bassPowerPercent;
                targetFrame.bassPowerDb = bassPowerDb;
                targetFrame.bassRmsDbfs = bassRmsDbfs;
                targetFrame.bassType = bassType;
                targetFrame.bassTypeIndex = bassTypeIndex;
                targetFrame.bassEnergyRatio = bassEnergyRatio;
                targetFrame.subBassShare = subBassShare;
                targetFrame.bassCentroidHz = bassCentroidHz;
                targetFrame.splDbfs50ms = rmsDbfsShort;
                targetFrame.trebleEnergy = trebleEnergy;
                targetFrame.energy = dbfsToNorm60(rmsDbfsShort);
                targetFrame.nyquistExtensionRatio = nyquistScore;
                targetFrame.estimatedCutoffHz = estCutoff;
                targetFrame.losslessVerdict = verdict;
                targetFrame.sampleRateHz = sr;
                targetFrame.bitDepth = snap.bitDepth;
                targetFrame.captureUptimeMs = now;
                targetFrame.playAtUptimeMs = now + outputDelayMs;
            }
        } catch (Throwable e) {
            if (BuildConfig.DEBUG) Log.w("AudioSpectrumTap", "snapshot analysis failed", e);
        } finally {
            workerBusy.set(false);
        }
    }

    private void runRadix2Fft(float[] real, float[] imag) {
        final int n = FFT_SAMPLE_COUNT;
        for (int i = 0; i < n; i++) {
            int j = fftBitRev[i];
            if (i < j) {
                float tr = real[i]; real[i] = real[j]; real[j] = tr;
                float ti = imag[i]; imag[i] = imag[j]; imag[j] = ti;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            int half = len >>> 1;
            int step = n / len;
            for (int i = 0; i < n; i += len) {
                int tabIdx = 0;
                for (int j = 0; j < half; j++) {
                    float cos = fftCos[tabIdx];
                    float sin = fftSin[tabIdx];
                    int even = i + j;
                    int odd = even + half;
                    float or = real[odd];
                    float oi = imag[odd];
                    float tRe = or * cos - oi * sin;
                    float tIm = or * sin + oi * cos;
                    real[odd] = real[even] - tRe;
                    imag[odd] = imag[even] - tIm;
                    real[even] += tRe;
                    imag[even] += tIm;
                    tabIdx += step;
                }
            }
        }
    }

    private static float maxBinWindow(float[] mag, int centerBin) {
        int lo = Math.max(1, centerBin - 2);
        int hi = Math.min(mag.length - 1, centerBin + 2);
        float m = 0f;
        for (int k = lo; k <= hi; k++) {
            if (mag[k] > m) m = mag[k];
        }
        return m;
    }

    public static int estimateCutoffFrequencyHz(int sampleRateHz, float hf16Ratio, float hf19Ratio) {
        int maxNyquist = Math.max(8000, sampleRateHz / 2);
        if (hf19Ratio >= 0.14f) {
            return Math.min(maxNyquist, Math.max(20000, Math.round(maxNyquist * 0.92f)));
        }
        if (hf16Ratio >= 0.18f) {
            return Math.min(maxNyquist, 18500 + Math.round(hf19Ratio * 15000f));
        }
        if (hf16Ratio >= 0.06f) {
            return Math.min(maxNyquist, 16200 + Math.round(hf16Ratio * 12000f));
        }
        // Below the 16 kHz probe the two probe points cannot locate the
        // cutoff; report unknown (0) instead of an invented ~15.2 kHz.
        return 0;
    }

    /**
     * Source verdict from source data only: the track's container
     * format/MIME and its stored source sample rate.
     *
     * Deliberately NOT used: post-DSP HF ratios (EQ/exciter/limiter
     * can create or remove HF energy, so they cannot prove the
     * source was pure, upscaled, or cut off) and decoded-PCM
     * bitDepth (the decoder's output encoding, e.g. float/16-bit,
     * not the file's stored depth; the app does not store source
     * bit depth, so hi-res depth is never claimed). A lossless
     * container is labelled as a container: it may still hold an
     * upscaled transcode, which this app cannot detect honestly
     * from a post-DSP tap.
     */
    public static String analyzeLosslessVerdict(
            int sourceSampleRateHz,
            @Nullable String format) {
        String fmt = format != null ? format.toUpperCase(java.util.Locale.US) : "";
        boolean losslessContainer = fmt.contains("FLAC") || fmt.contains("WAV")
                || fmt.contains("ALAC") || fmt.contains("AIFF") || fmt.contains("AIF")
                || fmt.contains("DSD") || fmt.contains("DSF") || fmt.contains("DFF")
                || fmt.contains("APE") || fmt.contains("WV") || fmt.contains("SHN")
                || fmt.contains("TTA");
        boolean lossyContainer = fmt.contains("MP3") || fmt.contains("MPEG")
                || fmt.contains("AAC") || fmt.contains("OGG") || fmt.contains("OPUS")
                || fmt.contains("M4A") || fmt.contains("MP4") || fmt.contains("WMA")
                || fmt.contains("AMR") || fmt.contains("WEBM") || fmt.contains("MKA");
        if (losslessContainer) {
            // Stored source rate is a fact; append it at hi-res rates
            // without claiming stored bit depth or provenance.
            return sourceSampleRateHz >= 88200
                    ? VERDICT_LOSSLESS_CONTAINER + " "
                            + Math.round(sourceSampleRateHz / 1000f) + "kHz"
                    : VERDICT_LOSSLESS_CONTAINER;
        }
        if (lossyContainer) return VERDICT_LOSSY_CONTAINER;
        return VERDICT_SOURCE_UNKNOWN;
    }

    private void updateBpmTracker(float currentBass, long nowMs) {
        runningBassAvg = runningBassAvg * 0.94f + currentBass * 0.06f;
        boolean onset = currentBass > runningBassAvg * 1.24f
                && currentBass > prevBassEnergy + 0.065f
                && currentBass > 0.32f;
        prevBassEnergy = currentBass;
        if (onset) {
            if (lastBeatOnsetMs > 0L) {
                long delta = nowMs - lastBeatOnsetMs;
                if (delta >= 270L && delta <= 1650L) {
                    float interval = delta;
                    while (interval < 315f) interval *= 2f;
                    while (interval > 1000f) interval *= 0.5f;
                    beatIntervalsMs[beatIntervalIdx] = interval;
                    beatIntervalIdx = (beatIntervalIdx + 1) % beatIntervalsMs.length;
                    if (beatIntervalCount < beatIntervalsMs.length) {
                        beatIntervalCount++;
                    }
                    if (beatIntervalCount >= 3) {
                        System.arraycopy(beatIntervalsMs, 0, sortedIntervalsScratch, 0, beatIntervalCount);
                        java.util.Arrays.sort(sortedIntervalsScratch, 0, beatIntervalCount);
                        float medianMs = sortedIntervalsScratch[beatIntervalCount / 2];
                        float estBpm = Math.max(60f, Math.min(190f, 60000f / Math.max(250f, medianMs)));
                        smoothedBpm = smoothedBpm > 10f ? (smoothedBpm * 0.72f + estBpm * 0.28f) : estBpm;
                    }
                    lastBeatOnsetMs = nowMs;
                } else if (delta > 1650L) {
                    lastBeatOnsetMs = nowMs;
                }
            } else {
                lastBeatOnsetMs = nowMs;
            }
        }
    }

    private void updateChromaAnd10BandProfile(float[] bars) {
        for (int c = 0; c < 12; c++) {
            chromaAccum[c] *= 0.94f;
        }
        for (int b = 4; b < 36; b++) {
            float val = bars[b];
            if (val > 0.15f) {
                chromaAccum[barPitchClass[b]] += val * val;
            }
        }

        for (int band = 0; band < 10; band++) {
            int start = Math.min(SPECTRUM_BAR_COUNT - 1, (band * SPECTRUM_BAR_COUNT) / 10);
            int end = Math.min(SPECTRUM_BAR_COUNT, ((band + 1) * SPECTRUM_BAR_COUNT) / 10);
            double powSum = 0.0;
            int cnt = Math.max(1, end - start);
            for (int k = start; k < end; k++) {
                powSum += Math.pow(10.0, scratchBarDb[k] / 10.0);
            }
            smoothBand10Db[band] = (float) Math.max(-60.0,
                    Math.min(3.0, 10.0 * Math.log10(Math.max(1e-12, powSum / cnt))));
        }

        chromaFrameCounter++;
        if (chromaFrameCounter % 6 != 0) {
            return;
        }

        float totalEnergy = 0f;
        for (int c = 0; c < 12; c++) totalEnergy += chromaAccum[c];
        if (totalEnergy < 0.25f) return;

        float bestScore = -1e9f;
        int bestRoot = 0;
        boolean bestMinor = false;
        for (int root = 0; root < 12; root++) {
            float maj = 0f;
            float min = 0f;
            for (int i = 0; i < 12; i++) {
                float energy = chromaAccum[(root + i) % 12];
                maj += energy * MAJOR_PROFILE[i];
                min += energy * MINOR_PROFILE[i];
            }
            if (maj > bestScore) {
                bestScore = maj;
                bestRoot = root;
                bestMinor = false;
            }
            if (min > bestScore) {
                bestScore = min;
                bestRoot = root;
                bestMinor = true;
            }
        }

        currentKeyLabel = bestMinor ? (NOTE_NAMES[bestRoot] + "m") : NOTE_NAMES[bestRoot];
        currentCamelot = bestMinor ? MINOR_CAMELOT[bestRoot] : MAJOR_CAMELOT[bestRoot];
    }

    private static String freqToNoteName(float freqHz) {
        if (freqHz <= 16f) return "--";
        int midi = (int) Math.round(69.0 + 12.0 * (Math.log(freqHz / 440.0) * INV_LOG2));
        if (midi < 0 || midi > 127) return "--";
        int noteIdx = ((midi % 12) + 12) % 12;
        int octave = (midi / 12) - 1;
        return NOTE_NAMES[noteIdx] + octave;
    }

    @Nullable
    public synchronized SpectrumFrame pollTimeAlignedFrame(long nowUptimeMs, SpectrumFrame outFrame) {
        if (ringCount == 0 || outFrame == null) {
            return null;
        }
        SpectrumFrame ready = null;
        while (ringCount > 0) {
            SpectrumFrame head = ring[ringHead];
            if (head.playAtUptimeMs <= nowUptimeMs) {
                ready = head;
                ringHead = (ringHead + 1) % QUEUE_CAPACITY;
                ringCount--;
            } else {
                break;
            }
        }
        if (ready == null) {
            return null;
        }
        System.arraycopy(ready.bars, 0, outFrame.bars, 0, SPECTRUM_BAR_COUNT);
        System.arraycopy(ready.melBands, 0, outFrame.melBands, 0, MEL_BAND_COUNT);
        System.arraycopy(ready.xyLeft, 0, outFrame.xyLeft, 0, XY_SAMPLE_COUNT);
        System.arraycopy(ready.xyRight, 0, outFrame.xyRight, 0, XY_SAMPLE_COUNT);
        System.arraycopy(ready.band10Db, 0, outFrame.band10Db, 0, 10);
        outFrame.energy = ready.energy;
        outFrame.leftLevel = ready.leftLevel;
        outFrame.rightLevel = ready.rightLevel;
        outFrame.bassEnergy = ready.bassEnergy;
        outFrame.trebleEnergy = ready.trebleEnergy;
        outFrame.bassPowerPercent = ready.bassPowerPercent;
        outFrame.bassPowerDb = ready.bassPowerDb;
        outFrame.splDbfs50ms = ready.splDbfs50ms;
        outFrame.leftAvgDb = ready.leftAvgDb;
        outFrame.rightAvgDb = ready.rightAvgDb;
        outFrame.leftVuDb = ready.leftVuDb;
        outFrame.rightVuDb = ready.rightVuDb;
        outFrame.masterVuDb = ready.masterVuDb;
        outFrame.leftVuPeakHoldDb = ready.leftVuPeakHoldDb;
        outFrame.rightVuPeakHoldDb = ready.rightVuPeakHoldDb;
        outFrame.leftRmsDbfs = ready.leftRmsDbfs;
        outFrame.rightRmsDbfs = ready.rightRmsDbfs;
        outFrame.rmsDbfsShort = ready.rmsDbfsShort;
        outFrame.rmsDbfsIntegrated = ready.rmsDbfsIntegrated;
        outFrame.leftPeakDbfs = ready.leftPeakDbfs;
        outFrame.rightPeakDbfs = ready.rightPeakDbfs;
        outFrame.samplePeakDbfs = ready.samplePeakDbfs;
        outFrame.peakHoldDbfs = ready.peakHoldDbfs;
        outFrame.truePeakDbtp = ready.truePeakDbtp;
        outFrame.truePeakHoldDbtp = ready.truePeakHoldDbtp;
        outFrame.signalActive = ready.signalActive;
        outFrame.bassRmsDbfs = ready.bassRmsDbfs;
        outFrame.bassType = ready.bassType;
        outFrame.bassTypeIndex = ready.bassTypeIndex;
        outFrame.bassEnergyRatio = ready.bassEnergyRatio;
        outFrame.subBassShare = ready.subBassShare;
        outFrame.bassCentroidHz = ready.bassCentroidHz;
        outFrame.phaseCorrelation = ready.phaseCorrelation;
        outFrame.lufsShortTerm = ready.lufsShortTerm;
        outFrame.crestFactorDb = ready.crestFactorDb;
        outFrame.clipDetected = ready.clipDetected;
        outFrame.clipEventCount = ready.clipEventCount;
        outFrame.lastClipCaptureMs = ready.lastClipCaptureMs;
        outFrame.sampleRateHz = ready.sampleRateHz;
        outFrame.bitDepth = ready.bitDepth;
        outFrame.dominantFreqHz = ready.dominantFreqHz;
        outFrame.dominantNoteName = ready.dominantNoteName;
        outFrame.liveBpm = ready.liveBpm;
        outFrame.detectedKeyLabel = ready.detectedKeyLabel;
        outFrame.detectedCamelot = ready.detectedCamelot;
        outFrame.nyquistExtensionRatio = ready.nyquistExtensionRatio;
        outFrame.estimatedCutoffHz = ready.estimatedCutoffHz;
        outFrame.losslessVerdict = ready.losslessVerdict;
        outFrame.captureUptimeMs = ready.captureUptimeMs;
        outFrame.playAtUptimeMs = ready.playAtUptimeMs;
        return outFrame;
    }

    private synchronized void updateFrequencyMapping(int sr) {
        cachedCoeffRate = sr;
        // 20-120 Hz FFT bin range for unified Parseval Bass power
        bassBinLo = Math.max(1, Math.min(FFT_HALF - 2, (int) Math.floor((20.0 * FFT_SAMPLE_COUNT) / sr)));
        bassBinHi = Math.max(bassBinLo + 1, Math.min(FFT_HALF, (int) Math.ceil((120.0 * FFT_SAMPLE_COUNT) / sr)));

        probeRefBin = Math.max(1, Math.min(FFT_HALF - 1, Math.round((5200.0f * FFT_SAMPLE_COUNT) / sr)));
        probe16Bin = Math.max(1, Math.min(FFT_HALF - 1, Math.round((16200.0f * FFT_SAMPLE_COUNT) / sr)));
        probe19Bin = Math.max(1, Math.min(FFT_HALF - 1, Math.round((19200.0f * FFT_SAMPLE_COUNT) / sr)));

        double minFreq = 45.0;
        double maxFreq = Math.min(15500.0, sr * 0.45);
        double ratio = maxFreq / minFreq;
        for (int b = 0; b < SPECTRUM_BAR_COUNT; b++) {
            double norm = (double) b / (SPECTRUM_BAR_COUNT - 1);
            double normLo = Math.max(0.0, (b - 0.5) / (SPECTRUM_BAR_COUNT - 1));
            double normHi = Math.min(1.0, (b + 0.5) / (SPECTRUM_BAR_COUNT - 1));
            double freq = minFreq * Math.pow(ratio, norm);
            double fLo = minFreq * Math.pow(ratio, normLo);
            double fHi = minFreq * Math.pow(ratio, normHi);

            int cBin = Math.max(1, Math.min(FFT_HALF, (int) Math.round((freq * FFT_SAMPLE_COUNT) / sr)));
            int bLo = Math.max(1, Math.min(cBin, (int) Math.floor((fLo * FFT_SAMPLE_COUNT) / sr)));
            int bHi = Math.max(cBin, Math.min(FFT_HALF, (int) Math.ceil((fHi * FFT_SAMPLE_COUNT) / sr)));

            barFreqHz[b] = (float) freq;
            barBinLo[b] = bLo;
            barBinHi[b] = bHi;
            int midi = (int) Math.round(69.0 + 12.0 * (Math.log(freq / 440.0) * INV_LOG2));
            barPitchClass[b] = ((midi % 12) + 12) % 12;
        }

        // 32 log-spaced bands (24 Hz .. 18 kHz) for AudioAnalyzer
        double minA = 24.0;
        double maxA = Math.min(18000.0, sr * 0.46);
        double ratioA = maxA / minA;
        for (int b = 0; b < ANALYZER_BAND_COUNT; b++) {
            double norm = (double) b / (ANALYZER_BAND_COUNT - 1);
            double nLo = Math.max(0.0, (b - 0.5) / (ANALYZER_BAND_COUNT - 1));
            double nHi = Math.min(1.0, (b + 0.5) / (ANALYZER_BAND_COUNT - 1));
            int cBin = Math.max(1, Math.min(FFT_HALF, (int) Math.round(((minA * Math.pow(ratioA, norm)) * FFT_SAMPLE_COUNT) / sr)));
            spec32BinLo[b] = Math.max(1, Math.min(cBin, (int) Math.floor(((minA * Math.pow(ratioA, nLo)) * FFT_SAMPLE_COUNT) / sr)));
            spec32BinHi[b] = Math.max(cBin, Math.min(FFT_HALF, (int) Math.ceil(((minA * Math.pow(ratioA, nHi)) * FFT_SAMPLE_COUNT) / sr)));
        }

        // 28 Mel-spaced bands (100 Hz .. 20 kHz)
        double melMin = hzToMel(100.0);
        double melMax = hzToMel(Math.min(20000.0, sr * 0.48));
        double melSpan = melMax - melMin;
        for (int m = 0; m < MEL_BAND_COUNT; m++) {
            double mLo = melMin + melSpan * Math.max(0.0, (m - 0.5) / (MEL_BAND_COUNT - 1));
            double mCtr = melMin + melSpan * ((double) m / (MEL_BAND_COUNT - 1));
            double mHi = melMin + melSpan * Math.min(1.0, (m + 0.5) / (MEL_BAND_COUNT - 1));
            int cBin = Math.max(1, Math.min(FFT_HALF, (int) Math.round((melToHz(mCtr) * FFT_SAMPLE_COUNT) / sr)));
            melBinLo[m] = Math.max(1, Math.min(cBin, (int) Math.floor((melToHz(mLo) * FFT_SAMPLE_COUNT) / sr)));
            melBinHi[m] = Math.max(cBin, Math.min(FFT_HALF, (int) Math.ceil((melToHz(mHi) * FFT_SAMPLE_COUNT) / sr)));
        }
    }

    private static double hzToMel(double hz) {
        return 2595.0 * Math.log10(1.0 + hz / 700.0);
    }

    private static double melToHz(double mel) {
        return 700.0 * (Math.pow(10.0, mel / 2595.0) - 1.0);
    }

    public static float vuDbToScaleNorm(float vuDb) {
        if (vuDb <= VU_SCALE_DB[0]) return 0f;
        int last = VU_SCALE_DB.length - 1;
        if (vuDb >= VU_SCALE_DB[last]) return 1f;
        for (int i = 0; i < last; i++) {
            if (vuDb <= VU_SCALE_DB[i + 1]) {
                float t = (vuDb - VU_SCALE_DB[i]) / (VU_SCALE_DB[i + 1] - VU_SCALE_DB[i]);
                return VU_SCALE_NORM[i] + t * (VU_SCALE_NORM[i + 1] - VU_SCALE_NORM[i]);
            }
        }
        return 1f;
    }

    public static float bassDbToScaleNorm(float bassDb) {
        if (bassDb <= BASS_SCALE_DB[0]) return 0f;
        int last = BASS_SCALE_DB.length - 1;
        if (bassDb >= BASS_SCALE_DB[last]) return 1f;
        for (int i = 0; i < last; i++) {
            if (bassDb <= BASS_SCALE_DB[i + 1]) {
                float t = (bassDb - BASS_SCALE_DB[i]) / (BASS_SCALE_DB[i + 1] - BASS_SCALE_DB[i]);
                return BASS_SCALE_NORM[i] + t * (BASS_SCALE_NORM[i + 1] - BASS_SCALE_NORM[i]);
            }
        }
        return 1f;
    }

    /**
     * Inverse of {@link #vuDbToScaleNorm}: scale travel 0..1 -> VU dB on the
     * same piecewise scale (0 -> -20 VU, 58/92 -> 0 VU, 1 -> +3 VU). For peak
     * markers that receive only a normalized level but must fall in dB/s.
     */
    public static float vuScaleNormToDb(float norm) {
        return scaleNormToDb(norm, VU_SCALE_DB, VU_SCALE_NORM);
    }

    /** Inverse of {@link #bassDbToScaleNorm}: travel 0..1 -> bass VU-referenced dB. */
    public static float bassScaleNormToDb(float norm) {
        return scaleNormToDb(norm, BASS_SCALE_DB, BASS_SCALE_NORM);
    }

    private static float scaleNormToDb(float norm, float[] scaleDb, float[] scaleNorm) {
        if (!Float.isFinite(norm) || norm <= 0f) return scaleDb[0];
        int last = scaleDb.length - 1;
        if (norm >= 1f) return scaleDb[last];
        for (int i = 0; i < last; i++) {
            if (norm <= scaleNorm[i + 1]) {
                float span = scaleNorm[i + 1] - scaleNorm[i];
                float t = span > 0f ? (norm - scaleNorm[i]) / span : 0f;
                return scaleDb[i] + t * (scaleDb[i + 1] - scaleDb[i]);
            }
        }
        return scaleDb[last];
    }

    // ---- Unified measurement conversions (public, for integrator/views) ----

    /** RMS dBFS -> VU units with the project calibration (0 VU = -18 dBFS RMS). */
    public static float rmsDbfsToVuDb(float rmsDbfs) {
        return rmsDbfs - VU_REFERENCE_DBFS;
    }

    /** VU units -> RMS dBFS with the project calibration. */
    public static float vuDbToRmsDbfs(float vuDb) {
        return vuDb + VU_REFERENCE_DBFS;
    }

    /** The one broadband/band scale: -60 dBFS -> 0, 0 dBFS -> 1, clamped. */
    public static float dbfsToNorm60(float dbfs) {
        if (!Float.isFinite(dbfs)) return 0f;
        return Math.max(0f, Math.min(1f, (dbfs + 60f) / 60f));
    }

    /** Inverse of {@link #dbfsToNorm60} (for scale labels only). */
    public static float norm60ToDbfs(float norm) {
        return Math.max(0f, Math.min(1f, norm)) * 60f - 60f;
    }

    private static float powerToDbfs(double meanSquare) {
        if (meanSquare <= 1e-12) return DBFS_FLOOR;
        return (float) Math.max(DBFS_FLOOR, 10.0 * Math.log10(meanSquare));
    }

    private static float powerToVuDb(double meanSquare) {
        if (meanSquare <= 1e-12) return -48f;
        double vu = 10.0 * Math.log10(meanSquare) - VU_REFERENCE_DBFS;
        return (float) Math.max(-48.0, Math.min(12.0, vu));
    }

    private static float linearToDbfs(float linear) {
        if (linear <= 1e-6f) return DBFS_FLOOR;
        return (float) Math.max(DBFS_FLOOR, 20.0 * Math.log10(linear));
    }

    /** Band RMS dBFS from Parseval bins, mean channel power. Worker thread only. */
    private float bandRmsDbfs(int lo, int hi, double fftPowerNorm) {
        double sum = 0.0;
        for (int k = lo; k <= hi; k++) {
            double w = (k == 0 || k == FFT_HALF) ? 1.0 : 2.0;
            sum += w * 0.5 * (fftPowL[k] + fftPowR[k]);
        }
        return powerToDbfs(Math.max(0.0, sum * fftPowerNorm));
    }

    /** Peak hold: instant rise, hang PEAK_HOLD_MS, then fall PEAK_FALL_DB_PER_SEC. */
    private float updatePeakHold(float holdDb, float instantDb, long nowMs,
                                 double wallDtSec, boolean samplePeak) {
        long until = samplePeak ? peakHoldUntilMs : truePeakHoldUntilMs;
        float result;
        if (instantDb >= holdDb) {
            result = instantDb;
            until = nowMs + PEAK_HOLD_MS;
        } else if (nowMs < until) {
            result = holdDb;
        } else {
            result = Math.max(instantDb,
                    holdDb - (float) (PEAK_FALL_DB_PER_SEC * wallDtSec));
            result = Math.max(DBFS_FLOOR, result);
        }
        if (samplePeak) peakHoldUntilMs = until; else truePeakHoldUntilMs = until;
        return result;
    }

    private float updateVuPeakHold(float holdDb, float instantDb, long nowMs,
                                   double wallDtSec, boolean left) {
        long until = left ? vuPeakHoldUntilMsL : vuPeakHoldUntilMsR;
        float result;
        if (instantDb >= holdDb) {
            result = instantDb;
            until = nowMs + PEAK_HOLD_MS;
        } else if (nowMs < until) {
            result = holdDb;
        } else {
            result = Math.max(instantDb,
                    holdDb - (float) (PEAK_FALL_DB_PER_SEC * wallDtSec));
            result = Math.max(-48f, result);
        }
        if (left) vuPeakHoldUntilMsL = until; else vuPeakHoldUntilMsR = until;
        return result;
    }

    private static int getBytesPerSample(int encoding) {
        switch (encoding) {
            case C.ENCODING_PCM_16BIT:
                return 2;
            case C.ENCODING_PCM_FLOAT:
            case C.ENCODING_PCM_32BIT:
                return 4;
            case C.ENCODING_PCM_24BIT:
                return 3;
            case C.ENCODING_PCM_8BIT:
                return 1;
            default:
                return 0;
        }
    }

    private static float readSampleNormalized(ByteBuffer buffer, int offset, int encoding) {
        switch (encoding) {
            case C.ENCODING_PCM_16BIT:
                return buffer.getShort(offset) / 32768.0f;
            case C.ENCODING_PCM_FLOAT: {
                // Preserve >0 dBFS float output so clipping/TP above full scale is measured,
                // not silently clamped to exactly 0 dBFS. Cap only absurd values (+12 dBFS).
                return sanitizeSample(buffer.getFloat(offset));
            }
            case C.ENCODING_PCM_24BIT: {
                int b0 = buffer.get(offset) & 0xFF;
                int b1 = buffer.get(offset + 1) & 0xFF;
                int b2 = buffer.get(offset + 2);
                int val = (b2 << 16) | (b1 << 8) | b0;
                return val / 8388608.0f;
            }
            case C.ENCODING_PCM_32BIT: {
                int v = buffer.getInt(offset);
                return v / 2147483648.0f;
            }
            case C.ENCODING_PCM_8BIT: {
                int unsigned = buffer.get(offset) & 0xFF;
                return (unsigned - 128) / 128.0f;
            }
            default:
                return 0f;
        }
    }
}
