package com.powermusic.proanalysis.model

/**
 * Consistent health state palette used across every Pro Analysis meter:
 * - NO_SIGNAL: muted slate (idle / no audio stream)
 * - OK: neon green (#4CFF8A)
 * - WARN: amber (#FFB02E)
 * - PEAK: orange (#FF8A1E)
 * - CLIP: warning red (#FF3B5C)
 */
enum class MeterHealthState {
    NO_SIGNAL,
    OK,
    WARN,
    PEAK,
    CLIP
}

enum class LoudnessTargetStatus {
    NO_SIGNAL,
    UNDER,
    ON_TARGET,
    OVER
}

/**
 * Single immutable snapshot exposed at 60 fps by [com.powermusic.proanalysis.viewmodel.ProAnalysisViewModel].
 * Nullable fields indicate unavailable or unmeasured values and render as "--" in the UI
 * rather than synthetic placeholder numbers.
 */
data class ProAnalysisUiState(
    val isPlaying: Boolean = false,
    val hasSignal: Boolean = false,
    val usingVisualizerFallback: Boolean = false,
    val trackId: String? = null,
    val trackTitle: String? = null,
    val trackProgressFraction: Float = 0f,

    // 1) Loudness (ITU-R BS.1770 / EBU R128)
    val momentaryLufs: Float? = null,          // EBU R128 momentary: 400 ms rectangular window (8x50 ms blocks)
    val shortTermLufs: Float? = null,          // EBU R128 short-term: 3.0 s rectangular window (tap path uses tau=3 s EMA, labelled K-3s)
    val integratedLufs: Float? = null,         // Dual-stage gated (-70 LKFS abs, -10 LU rel)
    val targetLufs: Float = -14.0f,
    val loudnessTargetStatus: LoudnessTargetStatus = LoudnessTargetStatus.NO_SIGNAL,
    val truePeakDbTp: Float? = null,           // 4x oversampled True Peak (dBTP)
    val truePeakHoldDbTp: Float? = null,       // Peak-hold dBTP
    val trackClipCount: Int = 0,               // Samples/overshoots > 0.0 dBTP for current track
    val loudnessHistory: List<Float> = emptyList(), // Rolling LUFS curve (-60..0)
    val loudnessHealth: MeterHealthState = MeterHealthState.NO_SIGNAL,
    // LUFS normalization (6.2.3): constant per-track gain, gradual gated
    // estimate measured pre-limiter/pre-normalization-gain inside the DSP,
    // frozen after 30 s of gated audio. NOT a pre-scan of the file.
    val lufsNormalizationEnabled: Boolean = false,
    val normalizationAppliedGainDb: Float? = null, // actual ramped gain now applied (dB)
    val normalizationMeasuredLufs: Float? = null,  // gated integrated estimate, pre-norm-gain (null until >=1 s gated)
    val normalizationFrozen: Boolean = false,      // estimate frozen for this track
    // Dynamic anti-masking EQ (6.2.3): bounded peaking cut, see DSP.
    val antiMaskingEnabled: Boolean = true,
    val antiMaskingGrDb: Float? = null,            // actual current cut, positive dB, cap 4.0

    // 2) Dynamics
    val drScore: Int? = null,                  // Dynamic Range DR 1..20 (null until >= 3s analyzed)
    val crestFactorDb: Float? = null,          // 3 s peak-to-RMS (dB); tap path crest is instantaneous, labelled separately
    val headroomDb: Float? = null,             // Distance to 0 dBFS (-truePeakDbTp)
    val rmsDbfs: Float? = null,                // Combined stereo RMS (dBFS)
    val peakDbfs: Float? = null,               // Sample Peak (dBFS)
    val dynamicsHealth: MeterHealthState = MeterHealthState.NO_SIGNAL,

    // 3) Stereo & Phase
    val phaseCorrelation: Float? = null,       // -1.0 .. +1.0
    val monoCompatibilityRisk: Boolean = false,
    val midLevelDb: Float? = null,             // M = (L + R) * 0.7071
    val sideLevelDb: Float? = null,            // S = (L - R) * 0.7071
    val goniometerPoints: List<Float> = emptyList(), // Interleaved [x0, y0, x1, y1, ...] rotated 45 deg
    val stereoHealth: MeterHealthState = MeterHealthState.NO_SIGNAL,

    // 4) Spectrum & Analysis
    val spectrumBars: List<Float> = emptyList(),      // 32 log bands normalized 0..1
    val spectrumPeakHold: List<Float> = emptyList(),  // 32 peak-hold bars 0..1
    val spectrogramRows: List<Float> = emptyList(),   // Flattened [row * 32 + col], newest first
    val spectrogramCols: Int = 32,
    val spectrogramRowCount: Int = 0,
    val bass20To120Db: Float? = null,          // Isolated 20-120 Hz bandpass energy (dBFS)
    val bass20To120Norm: Float = 0f,           // 0..1 bar travel
    val bassType: Int = 0,                     // 0 idle, 1 خفيف, 2 متوسط, 3 ثقيل (unified tap)
    val bassTypeIndex: Float? = null,          // Bass Type Index 0..1, thresholds 0.34/0.66
    val bassEnergyRatio: Float? = null,        // P_bass(20-120)/P_total(>=20), tau 2.5 s
    val subBassShare: Float? = null,           // P_sub(20-60)/P_bass(20-120), tau 2.5 s
    val bassCentroidHz: Float? = null,         // two-band bass centroid estimate Hz
    val bpm: Int? = null,                      // Real onset BPM (null until confident)
    val camelotKey: String? = null,            // Real Krumhansl-Schmuckler Camelot (null until confident)
    val musicalKey: String? = null,
    val dominantHz: Int? = null,
    val spectrumHealth: MeterHealthState = MeterHealthState.NO_SIGNAL,

    // 5) Signal Path & Playback Health
    val inputSampleRateHz: Int? = null,
    val inputBitDepth: Int? = null,
    val outputSampleRateHz: Int? = null,
    val outputBitDepth: Int? = null,           // null = unknown; Android exposes no output bit depth here, never assumed from input
    val isResampling: Boolean? = null,
    val outputRouteLabel: String = "--", // unknown until measured
    val bluetoothDeviceName: String? = null,   // Actual connected device name if exposed+permitted, else null (UI shows generic "Bluetooth")
    val bluetoothCodec: String? = null,        // LDAC / aptX / AAC / SBC / LC3
    val bluetoothBitrateKbps: Int? = null,     // Real bitrate if exposed by Android, else null -> "--"
    val bluetoothSampleRateHz: Int? = null,    // Negotiated codec sample rate if exposed, else null
    val bluetoothChannelMode: String? = null,  // "MONO"/"STEREO" from BluetoothCodecConfig.channelMode, else null
    val bluetoothBitsPerSample: Int? = null,   // 16/24/32 from BluetoothCodecConfig.bitsPerSample, else null
    val underrunCount: Int = 0,
    val outputLatencyMsEst: Int? = null,       // EST from AudioManager buffer frames + sink latency
    val tapCaptureCpuPercent: Float? = null,   // Tap capture/copy wall-time / buffer duration only; NOT total DSP CPU
    val dcOffsetPercent: Float? = null,        // Mean DC bias (%)
    val isSilent: Boolean = true,
    val silenceDurationSec: Float = 0f,
    val estimatedThdPercent: Float? = null,    // EST modeled from active nonlinear DSP stages
    val signalPathHealth: MeterHealthState = MeterHealthState.NO_SIGNAL,

    // 6) Hearing Safety (Daily dose modeled EST)
    val dailyDosePercentEst: Float = 0f,       // NIOSH shape 85/8h, 3 dB exchange, from SPL EST UNCAL (not dBA, not calibrated)
    val dailyDoseAlertLevel: Int = 0,          // 0: <50%, 1: >=50%, 2: >=80%, 3: >=100% of daily dose EST
    val remainingSafeMinutesEst: Int? = null,  // Remaining time at current level - EST
    val estimatedSplDb: Float? = null,         // EST UNCAL, single declared ref: 105 dB SPL at 0 dBFS RMS, max volume
    val headphoneConnected: Boolean = false,
    val highVolumeWarning: Boolean = false,
    val hearingHealth: MeterHealthState = MeterHealthState.NO_SIGNAL,

    // 7) NeuroBass Lab — Psychoacoustics & Spatial Telemetry
    val outputVolumeRatio: Float = 0f,
    val melBands: List<Float> = emptyList(),
    val melSpectrogramCols: Int = 28,
    val melSpectrogramRows: List<Float> = emptyList(),
    val melSpectrogramRowCount: Int = 0,
    val maskingRatio: Float? = null,
    val audiblePercent: Float? = null,         // null until masking measured (no pre-signal default)
    val masking1kAudible: Boolean? = null,
    val masking3k2Audible: Boolean? = null,
    val masking5kAudible: Boolean? = null,
    val bassExcursionPercentEst: Float? = null, // Relative drive % EST only; no mm (no Thiele-Small/sensor)
    val earFatiguePercentEst: Float? = null,
    val sessionMinutes: Int = 0,
    val binauralLeftDeg: Int? = null,          // EST model angle (not a measured azimuth); null until signal
    val binauralLeftKhz: Float? = null,
    val binauralRightDeg: Int? = null,
    val binauralRightKhz: Float? = null,
    val spatialRms: Float? = null,             // EST side/(mid+side) ratio model, not an RMS level
    val spatialWidthDeg: Int? = null           // EST model width in degrees, not a measured angle
)
