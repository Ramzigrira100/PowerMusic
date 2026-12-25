package com.powermusic.proanalysis.dsp

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothCodecConfig
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.powermusic.BuildConfig
import com.powermusic.audio.AudioFxEngine
import com.powermusic.audio.AudioSpectrumTapProcessor
import com.powermusic.proanalysis.model.LoudnessTargetStatus
import com.powermusic.proanalysis.model.MeterHealthState
import com.powermusic.proanalysis.model.ProAnalysisUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Production real-time PCM audio analyzer attached to ExoPlayer via [ProAudioAnalyzerProcessor].
 *
 * Threading model:
 *  - Audio sink thread calls [ProAudioAnalyzerProcessor.queueInput] and copies PCM samples into a
 *    pre-allocated lock-free ring buffer with zero heap allocations and zero locks.
 *  - Dedicated single-thread background worker drains the ring buffer, runs ITU-R BS.1770 K-weighting,
 *    4x oversampled True Peak FIR interpolation, 1024-pt Radix-2 FFT, 20-120 Hz Butterworth filtering,
 *    correlation, DC offset, BPM/Chroma, and publishes an immutable [ProAnalysisUiState] at ~30 fps.
 */
@OptIn(UnstableApi::class)
class AudioAnalyzer(context: Context) : AudioSpectrumTapProcessor.UnifiedTapListener {

    companion object {
        private const val PUBLISH_INTERVAL_MS = 16L // ~60 fps unified render/telemetry tick
        // No UI collectors: publish a light snapshot at 1 Hz (scalar fields
        // only, previous spectrogram/spectrum lists reused by reference)
        // instead of copying + boxing thousands of floats at 60 fps.
        private const val LIGHT_PUBLISH_INTERVAL_MS = 1000L
        private const val LIGHT_WORKER_SLEEP_MS = 50L // still drain the PCM ring promptly
        private const val CLIP_HOLD_MS = 200L       // 200 ms CLIP hold
        private const val SPL_WINDOW_SEC = 0.05f    // 50 ms sub-block / SPL window; momentary = 8 blocks = 400 ms
        // Float PCM may exceed 0 dBFS; preserve up to +12 dBFS like the tap path
        // instead of clipping measurement input to +/-1 (which hid >0 dBFS peaks).
        private const val MAX_FLOAT_LINEAR = 3.9810717f // +12 dBFS
        // Single declared SPL estimate reference (EST UNCAL), shared with
        // SpeakerMetricsView.SPL_REF_DB_AT_FULL_SCALE: dB SPL at 0 dBFS RMS, max volume.
        private const val SPL_REF_DB_AT_FULL_SCALE = 105f
        private const val RING_CAPACITY_FRAMES = 32768 // power-of-2 stereo ring buffer
        private const val RING_MASK = RING_CAPACITY_FRAMES - 1

        private const val FFT_SIZE = 1024
        private const val FFT_HALF = FFT_SIZE / 2
        private const val SPECTRUM_BANDS = 32
        private const val SPECTROGRAM_ROWS = 40
        private const val MEL_BANDS = 28
        private const val MEL_SPECTROGRAM_ROWS = 64
        private const val GONIO_POINTS = 72
        private const val LOUDNESS_HISTORY_MAX = 96
        private const val MAX_GATE_BLOCKS = 12000 // ~20 min at 100ms hop
        private const val SUB_BLOCK_RING_SIZE = 60 // 60 x 50 ms = 3.0 s window

        private const val PREFS_HEARING = "neon_pro_hearing_safety"
        private const val KEY_DOSE_DATE = "dose_date"
        private const val KEY_DOSE_PERCENT = "dose_percent"

        private val NOTE_NAMES = arrayOf(
            "C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"
        )
        private val MAJOR_CAMELOT = arrayOf(
            "8B", "3B", "10B", "5B", "12B", "7B", "2B", "9B", "4B", "11B", "6B", "1B"
        )
        private val MINOR_CAMELOT = arrayOf(
            "5A", "12A", "7A", "2A", "9A", "4A", "11A", "6A", "1A", "8A", "3A", "10A"
        )
        private val MAJOR_PROFILE = floatArrayOf(
            6.35f, 2.23f, 3.48f, 2.33f, 4.38f, 4.09f, 2.52f, 5.19f, 2.39f, 3.66f, 2.29f, 2.88f
        )
        private val MINOR_PROFILE = floatArrayOf(
            6.33f, 2.68f, 3.52f, 5.38f, 2.60f, 3.53f, 2.54f, 4.75f, 3.98f, 2.69f, 3.34f, 3.17f
        )

        // 4-phase, 8-tap polyphase windowed-sinc FIR kernel for 4x True Peak oversampling
        // Phases: p = 0.00 (identity), 0.25, 0.50, 0.75
        private val POLYPHASE_TAPS = arrayOf(
            floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f),
            floatArrayOf(-0.0056f, 0.0221f, -0.0725f, 0.9012f, 0.2145f, -0.0752f, 0.0211f, -0.0056f),
            floatArrayOf(-0.0091f, 0.0369f, -0.1235f, 0.5957f, 0.5957f, -0.1235f, 0.0369f, -0.0091f),
            floatArrayOf(-0.0056f, 0.0211f, -0.0752f, 0.2145f, 0.9012f, -0.0725f, 0.0221f, -0.0056f)
        )
    }

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val hearingPrefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_HEARING, Context.MODE_PRIVATE)

    private fun newDspDispatcher() = Executors.newSingleThreadExecutor { r ->
        Thread(r, "NeonProAnalysisDsp").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
        }
    }.asCoroutineDispatcher()

    @Volatile private var dspDispatcher = newDspDispatcher()
    @Volatile private var scope = CoroutineScope(SupervisorJob() + dspDispatcher)
    @Volatile private var workerJob: Job? = null
    private val released = AtomicBoolean(false)
    /**
     * Serializes the whole ensureStarted/release transition (dispatcher,
     * scope, worker, Bluetooth proxy). The previous CAS-only version
     * let release() interleave *inside* ensureStarted(): it could close
     * the old dispatcher while ensureStarted went on to start a worker
     * with released==true, so the next ensureStarted created a second
     * dispatcher+worker and two workers mutated DSP state at once; or
     * cancel the new scope before the worker launched, losing the start.
     * Lock order: AudioFxEngine's monitor -> lifecycleLock (its
     * getProAudioAnalyzer/shutdown call in here); nothing inside this
     * lock calls back into AudioFxEngine (addCollector refreshes the
     * tap only after ensureStarted returns), and cancel/close below are
     * non-blocking, so no inversion or stall is possible. The worker
     * loop only ever takes this lock briefly via the Bluetooth
     * re-init path, never while holding another lock.
     */
    private val lifecycleLock = Any()
    /** Bumped on every start/stop; stale Bluetooth callbacks check it. */
    private var lifecycleGeneration = 0L
    /** Serializes the ring producers (PCM tap, Visualizer fallback, legacy processor). */
    private val ringProducerLock = Any()

    private val _uiState = MutableStateFlow(ProAnalysisUiState())
    val uiState: StateFlow<ProAnalysisUiState> = _uiState.asStateFlow()

    // Lock-free SPSC PCM ring buffer (audio sink producer -> DSP worker consumer)
    private val ringL = FloatArray(RING_CAPACITY_FRAMES)
    private val ringR = FloatArray(RING_CAPACITY_FRAMES)
    private val ringWritePos = AtomicLong(0L)
    private val ringReadPos = AtomicLong(0L)

    // Metadata & playback state updated from ExoPlayer / AudioFxEngine
    @Volatile private var inputSampleRateHz = 44100
    @Volatile private var inputChannelCount = 2
    @Volatile private var inputBitDepth = 16
    @Volatile private var inputEncoding = C.ENCODING_PCM_16BIT
    @Volatile private var isPlayingFlag = false
    @Volatile private var activeTrackId: String? = null
    @Volatile private var activeTrackTitle: String? = null
    @Volatile private var trackPositionMs = 0L
    @Volatile private var trackDurationMs = 0L
    @Volatile private var activeAnalysisCollectors = AtomicInteger(0)
    @Volatile private var lastPcmFrameUptimeMs = 0L
    @Volatile private var lastUnifiedFftMs = 0L
    private var lastUnifiedBarsMs = 0L
    private var lastFallbackBarsMs = 0L
    @Volatile private var lastUnifiedSplDbfs50ms = -60f
    @Volatile private var lastUnifiedBassDb = -60f
    @Volatile private var lastUnifiedBassNorm = 0f
    @Volatile private var lastBassType = 0
    @Volatile private var lastBassTypeIndex: Float? = null
    @Volatile private var lastBassEnergyRatio: Float? = null
    @Volatile private var lastSubBassShare: Float? = null
    @Volatile private var lastBassCentroidHz: Float? = null
    @Volatile private var usingVisualizerFallback = false
    private val unifiedFftLock = Any()
    private var lastThermalExcursionTickMs = 0L
    private var clipHoldUntilMs = 0L

    // DSP parameter telemetry for modeled THD (EST) & bit-perfect indicator
    @Volatile private var dspBypassed = false
    @Volatile private var eqActive = false
    @Volatile private var bassBoostActive = false
    @Volatile private var extraDspActive = false
    @Volatile private var tubeDriveNorm = 0f
    @Volatile private var tapeWarmthNorm = 0f
    @Volatile private var limiterReductionDb = 0f
    @Volatile private var activeOutputRoute = "--" // unknown until first DSP telemetry
    // LUFS normalization + anti-masking telemetry pushed by AudioFxEngine
    // from the DSP (actual applied gain / measured estimate / actual cut).
    @Volatile private var normEnabled = false
    @Volatile private var normTargetLufs = -14f
    @Volatile private var normAppliedGainDb: Float? = null
    @Volatile private var normMeasuredLufs: Float? = null
    @Volatile private var normFrozen = false
    @Volatile private var antiMaskingOn = true
    @Volatile private var antiMaskingGrDb: Float? = null
    @Volatile private var needsImmediateUiSync = true

    // Playback health counters
    private val underrunCounter = AtomicInteger(0)
    @Volatile private var lastTapCaptureCpuPct = 0f // tap capture/copy time only, not DSP CPU

    // Bluetooth A2DP proxy for real codec + bitrate inspection.
    // The proxy is held once and closed in release(); it is not re-requested per poll.
    @Volatile private var cachedBtDeviceName: String? = null // actual device name or null; never a profile name
    @Volatile private var cachedBtCodec: String? = null
    @Volatile private var cachedBtBitrateKbps: Int? = null
    @Volatile private var cachedBtSampleRateHz: Int? = null
    @Volatile private var cachedBtChannelMode: String? = null // "MONO"/"STEREO", null = unknown
    @Volatile private var cachedBtBitsPerSample: Int? = null // 16/24/32, null = unknown
    @Volatile private var btProxyConnected = false
    @Volatile private var btAdapter: BluetoothAdapter? = null
    @Volatile private var btProxy: BluetoothProfile? = null
    private var lastBtPollUptimeMs = 0L

    // Reset flag triggered on track change or seek
    private val pendingTrackReset = AtomicBoolean(false)
    private val pendingFlushReset = AtomicBoolean(false)

    // ---------- DSP Worker Internal State (only mutated on dspDispatcher) ----------
    // K-weighting biquad coefficients & per-channel state (Stage 1: High-shelf, Stage 2: RLB HPF)
    private var kwSampleRate = -1
    private var hsB0 = 1.0; private var hsB1 = 0.0; private var hsB2 = 0.0
    private var hsA1 = 0.0; private var hsA2 = 0.0
    private var hpB0 = 1.0; private var hpB1 = 0.0; private var hpB2 = 0.0
    private var hpA1 = 0.0; private var hpA2 = 0.0
    private var hsL1 = 0.0; private var hsL2 = 0.0; private var hsR1 = 0.0; private var hsR2 = 0.0
    private var hpL1 = 0.0; private var hpL2 = 0.0; private var hpR1 = 0.0; private var hpR2 = 0.0

    // 20-120 Hz Butterworth isolated bass bandpass filter state (fallback only when unified FFT inactive)
    private var bassHpB0 = 1.0; private var bassHpB1 = 0.0; private var bassHpB2 = 0.0
    private var bassHpA1 = 0.0; private var bassHpA2 = 0.0
    private var bassLpB0 = 1.0; private var bassLpB1 = 0.0; private var bassLpB2 = 0.0
    private var bassLpA1 = 0.0; private var bassLpA2 = 0.0
    private var bassHpZ1 = 0.0; private var bassHpZ2 = 0.0
    private var bassLpZ1 = 0.0; private var bassLpZ2 = 0.0

    // 4x True Peak FIR delay lines (8 taps per channel)
    private val tpHistL = FloatArray(8)
    private val tpHistR = FloatArray(8)
    private var tpHistIdx = 0
    private var truePeakHoldDbTp = -96f
    private var truePeakHoldUntilMs = 0L
    private var trackClipCount = 0
    private var prevSampleClippedL = false
    private var prevSampleClippedR = false

    // EBU R128 / 50 ms SPL & loudness sub-block accumulators
    private var subBlockFramesTarget = 2205
    private var subBlockFramesAcc = 0
    private var subBlockKwPowerSum = 0.0
    private var subBlockUnweightedSqL = 0.0
    private var subBlockUnweightedSqR = 0.0
    private var subBlockLrSum = 0.0
    private var subBlockMidSqSum = 0.0
    private var subBlockSideSqSum = 0.0
    private var subBlockDcSum = 0.0
    private var subBlockBassSqSum = 0.0
    private var subBlockSamplePeak = 0f
    private var subBlockTruePeak = 0f

    // 60 x 50 ms ring (3.0 s short-term; 1 x 50 ms momentary/SPL; 8 x 50 ms = 400 ms R128 gating block)
    private val kwSubBlocks = DoubleArray(SUB_BLOCK_RING_SIZE)
    private val rmsSubBlocks = DoubleArray(SUB_BLOCK_RING_SIZE)
    private val peakSubBlocks = FloatArray(SUB_BLOCK_RING_SIZE)
    private var subBlockHead = 0
    private var subBlockCount = 0

    // Integrated LUFS gating blocks (400ms overlapping every 100ms = 2 x 50ms sub-blocks)
    private val gatedBlockPowers = FloatArray(MAX_GATE_BLOCKS)
    private var gatedBlockCount = 0

    // DR (1..20) 3-second block storage (peak & RMS per 3s = 60 x 50ms segment)
    private val drBlockRms = FloatArray(600)
    private val drBlockPeak = FloatArray(600)
    private var drBlockCount = 0
    private var drSubCounter = 0

    // Rolling Loudness History curve
    private val loudnessHistRing = FloatArray(LOUDNESS_HISTORY_MAX)
    private var loudnessHistCount = 0
    private var lastHistSampleMs = 0L

    // FFT + Spectrum + Spectrogram state
    private val fftMonoWin = FloatArray(FFT_SIZE)
    private var fftWriteIdx = 0
    private var fftFilled = 0
    private val fftBitRev = IntArray(FFT_SIZE)
    private val fftCos = FloatArray(FFT_HALF)
    private val fftSin = FloatArray(FFT_HALF)
    private val fftHann = FloatArray(FFT_SIZE)
    private val fftRe = FloatArray(FFT_SIZE)
    private val fftIm = FloatArray(FFT_SIZE)
    private val fftMag = FloatArray(FFT_HALF + 1)
    private val bandLo = IntArray(SPECTRUM_BANDS)
    private val bandHi = IntArray(SPECTRUM_BANDS)
    private val bandPitch = IntArray(SPECTRUM_BANDS)
    private val currentBars = FloatArray(SPECTRUM_BANDS)
    private val peakHoldBars = FloatArray(SPECTRUM_BANDS)
    private val spectrogramBuffer = FloatArray(SPECTROGRAM_ROWS * SPECTRUM_BANDS)
    private var spectrogramRowsPopulated = 0
    private var lastSpectrogramPushMs = 0L

    // Mel-scale psychoacoustic filterbank & spectrogram (100 Hz .. 20 kHz)
    private val melLo = IntArray(MEL_BANDS)
    private val melHi = IntArray(MEL_BANDS)
    private val currentMelBands = FloatArray(MEL_BANDS)
    private val melSpectrogramBuffer = FloatArray(MEL_SPECTROGRAM_ROWS * MEL_BANDS)
    private var melSpectrogramRowsPopulated = 0
    private var lastMelPushMs = 0L

    // Goniometer ring
    private val gonioRing = FloatArray(GONIO_POINTS * 2)
    private var gonioWriteIdx = 0
    private var gonioFilled = 0

    // Real BPM & Camelot Key trackers (null until confident)
    private var bassAvgEnv = 0f
    private var prevBassEnv = 0f
    private var lastOnsetMs = 0L
    private val onsetIntervals = FloatArray(10)
    private val onsetScratch = FloatArray(10)
    private var onsetCount = 0
    private var onsetIdx = 0
    private var detectedBpm: Int? = null

    private val chromaBins = FloatArray(12)
    private var chromaUpdates = 0
    private var detectedCamelot: String? = null
    private var detectedKey: String? = null
    private var dominantHz: Int? = null

    // Silence detector & hearing safety state
    private var silentAccumulatorSec = 0f
    @Volatile private var dailyDosePercent = 0f
    private var currentDoseDate = ""
    private val doseLock = Any()
    private var doseAudioSecSincePersist = 0f
    private var dosePercentAtLastPersist = 0f

    // Latest measured 100ms block readouts
    private var lastMomentaryLufs: Float? = null
    private var lastShortTermLufs: Float? = null
    private var lastIntegratedLufs: Float? = null
    private var lastDrScore: Int? = null
    private var lastCrestDb: Float? = null
    private var lastRmsDbfs: Float? = null
    private var lastPeakDbfs: Float? = null
    private var lastTruePeakDbTp: Float? = null
    private var lastPhaseCorr: Float? = null
    private var lastMidDb: Float? = null
    private var lastSideDb: Float? = null
    private var lastBassDb: Float? = null
    private var lastBassNorm = 0f
    private var lastDcOffsetPct: Float? = null
    private var lastSignalActiveMs = 0L

    // NeuroBass Lab psychoacoustic & spatial state
    private var sessionActiveMs = 0L
    private var lastSessionTickMs = 0L
    private var lastMaskingRatio: Float? = null
    private var lastAudiblePercent: Float? = null
    private var lastMasking1kAudible: Boolean? = null
    private var lastMasking3k2Audible: Boolean? = null
    private var lastMasking5kAudible: Boolean? = null
    private var lastBassExcursionPercent: Float? = null // relative % EST, never mm
    private var lastEarFatiguePercent: Float? = null
    private var lastBinauralLeftDeg: Int? = null
    private var lastBinauralLeftKhz: Float? = null
    private var lastBinauralRightDeg: Int? = null
    private var lastBinauralRightKhz: Float? = null
    private var lastSpatialRms: Float? = null
    private var lastSpatialWidthDeg: Int? = null

    val processor: AudioProcessor = ProAudioAnalyzerProcessor()

    init {
        for (n in 0 until FFT_SIZE) {
            fftHann[n] = (0.5 * (1.0 - cos(2.0 * PI * n / (FFT_SIZE - 1)))).toFloat()
            var rev = 0
            var v = n
            for (b in 0 until 10) {
                rev = (rev shl 1) or (v and 1)
                v = v ushr 1
            }
            fftBitRev[n] = rev
        }
        for (k in 0 until FFT_HALF) {
            val ang = -2.0 * PI * k / FFT_SIZE
            fftCos[k] = cos(ang).toFloat()
            fftSin[k] = sin(ang).toFloat()
        }
        updateSampleRateCoefficients(44100)
        loadTodayHearingDose()
        initBluetoothCodecMonitor()
        startWorkerLoop()
    }

    /**
     * Restarts the worker/Bluetooth monitor after [release]; safe to
     * call repeatedly and concurrently with [release]: the whole
     * transition is atomic under [lifecycleLock], so callers either
     * observe the fully started state or the fully released state,
     * never a half-started worker. See the lock-order note on
     * [lifecycleLock].
     */
    fun ensureStarted() {
        synchronized(lifecycleLock) {
            if (!released.get()) return
            released.set(false)
            lifecycleGeneration++
            dspDispatcher = newDspDispatcher()
            scope = CoroutineScope(SupervisorJob() + dspDispatcher)
            initBluetoothCodecMonitor()
            startWorkerLoop()
        }
    }

    fun addCollector() {
        ensureStarted()
        val count = activeAnalysisCollectors.incrementAndGet()
        if (count == 1) {
            try { AudioFxEngine.getInstance().refreshTapCaptureState() } catch (_: Throwable) {}
        }
        needsImmediateUiSync = true
    }

    fun removeCollector() {
        val next = activeAnalysisCollectors.decrementAndGet()
        if (next < 0) activeAnalysisCollectors.set(0)
        if (next <= 0) {
            try { AudioFxEngine.getInstance().refreshTapCaptureState() } catch (_: Throwable) {}
        }
    }

    fun hasActiveCollectors(): Boolean = activeAnalysisCollectors.get() > 0

    fun onPlaybackStateChanged(playing: Boolean) {
        if (playing) ensureStarted()
        isPlayingFlag = playing
        if (!playing) {
            lastSessionTickMs = 0L
            lastThermalExcursionTickMs = 0L
        }
        needsImmediateUiSync = true
    }

    fun onTrackChanged(trackId: String?, title: String?, durationMs: Long) {
        val changed = trackId != activeTrackId
        activeTrackId = trackId
        activeTrackTitle = title
        this.trackDurationMs = max(0L, durationMs)
        if (changed) {
            pendingTrackReset.set(true)
        }
        needsImmediateUiSync = true
    }

    fun onPlaybackProgress(positionMs: Long, durationMs: Long) {
        trackPositionMs = max(0L, positionMs)
        if (durationMs > 0L) trackDurationMs = durationMs
    }

    fun onExoInputFormatChanged(format: Format?) {
        if (format == null) return
        if (format.sampleRate > 0) inputSampleRateHz = format.sampleRate
        if (format.channelCount > 0) inputChannelCount = format.channelCount
        if (format.pcmEncoding != Format.NO_VALUE) {
            inputEncoding = format.pcmEncoding
            inputBitDepth = encodingToBits(format.pcmEncoding)
        }
    }

    fun onAudioUnderrun() {
        underrunCounter.incrementAndGet()
    }

    fun resetUnderruns() {
        underrunCounter.set(0)
    }

    fun updateDspTelemetry(
        bypassed: Boolean,
        eqEnabled: Boolean,
        bassEnabled: Boolean,
        tubeDrivePct: Int,
        tapeWarmthPct: Int,
        limiterReductionDbActual: Float,
        extraStagesActive: Boolean,
        outputDeviceKey: String?
    ) {
        dspBypassed = bypassed
        eqActive = eqEnabled
        bassBoostActive = bassEnabled
        tubeDriveNorm = (tubeDrivePct.coerceIn(0, 100)) / 100f
        tapeWarmthNorm = (tapeWarmthPct.coerceIn(0, 100)) / 100f
        limiterReductionDb = if (bypassed || !limiterReductionDbActual.isFinite()) 0f
            else limiterReductionDbActual.coerceIn(0f, 24f)
        extraDspActive = !bypassed && extraStagesActive
        activeOutputRoute = when (outputDeviceKey) {
            "bluetooth" -> "BLUETOOTH"
            "wired" -> "WIRED"
            "speaker" -> "SPEAKER"
            else -> "--"
        }
        needsImmediateUiSync = true
    }

    fun getDailyHearingDosePercent(): Float = dailyDosePercent

    /** Dose alert level: 0 <50%, 1 >=50%, 2 >=80%, 3 >=100% (EST). */
    fun getDailyDoseAlertLevel(): Int = doseAlertLevelFor(dailyDosePercent)

    private fun doseAlertLevelFor(dosePercent: Float): Int = when {
        dosePercent >= 100f -> 3
        dosePercent >= 80f -> 2
        dosePercent >= 50f -> 1
        else -> 0
    }

    /** Manual reset of today's hearing-dose EST (persisted immediately). */
    fun resetDailyHearingDose() {
        synchronized(doseLock) {
            currentDoseDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            dailyDosePercent = 0f
            doseAudioSecSincePersist = 0f
            dosePercentAtLastPersist = 0f
            persistHearingDoseLocked()
        }
        needsImmediateUiSync = true
    }

    private fun persistHearingDoseLocked() {
        hearingPrefs.edit()
            .putString(KEY_DOSE_DATE, currentDoseDate)
            .putFloat(KEY_DOSE_PERCENT, dailyDosePercent)
            .apply()
    }

    /**
     * LUFS-normalization / anti-masking state from the DSP, pushed by
     * AudioFxEngine. [measuredLufs] is the DSP's gated integrated estimate
     * (pre-normalization-gain, pre-limiter), NaN/null until measured.
     */
    fun updateNormalizationTelemetry(
        enabled: Boolean,
        targetLufs: Float,
        appliedGainDb: Float,
        measuredLufs: Float,
        frozen: Boolean,
        antiMaskingEnabled: Boolean,
        antiMaskingGrDb: Float
    ) {
        normEnabled = enabled
        normTargetLufs = if (targetLufs.isFinite()) targetLufs.coerceIn(-20f, -10f) else -14f
        normAppliedGainDb = if (appliedGainDb.isFinite()) appliedGainDb else null
        normMeasuredLufs = if (measuredLufs.isFinite()) measuredLufs else null
        normFrozen = frozen
        antiMaskingOn = antiMaskingEnabled
        this.antiMaskingGrDb = if (antiMaskingGrDb.isFinite()) antiMaskingGrDb.coerceIn(0f, 4f) else null
    }

    /**
     * Fallback input if ExoPlayer audio offload is enabled and [ProAudioAnalyzerProcessor]
     * does not receive PCM buffers directly.
     */
    fun onVisualizerFallbackWaveform(waveform: ByteArray?, samplingRateMilliHz: Int) {
        if (waveform == null || waveform.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        if (now - lastPcmFrameUptimeMs < 250L) {
            usingVisualizerFallback = false
            return
        }
        usingVisualizerFallback = true
        val sr = if (samplingRateMilliHz > 0) samplingRateMilliHz / 1000 else 44100
        if (sr != inputSampleRateHz) inputSampleRateHz = sr
        synchronized(ringProducerLock) {
            var wPos = ringWritePos.get()
            for (b in waveform) {
                val s = ((b.toInt() and 0xFF) - 128) / 128.0f
                val idx = (wPos and RING_MASK.toLong()).toInt()
                ringL[idx] = s
                ringR[idx] = s
                wPos++
            }
            ringWritePos.set(wPos)
        }
    }

    fun release() {
        synchronized(lifecycleLock) {
            if (released.get()) return
            // Mark first, still under the lock: a Bluetooth callback
            // racing us either already installed its proxy (closed
            // below) or observes released/generation afterwards and
            // closes its own proxy instead of leaking it.
            released.set(true)
            lifecycleGeneration++
            workerJob?.cancel()
            workerJob = null
            scope.coroutineContext[Job]?.cancel()
            try {
                dspDispatcher.close()
            } catch (_: Throwable) {
                // Executor already shut down.
            }
            closeBluetoothProxy()
        }
    }

    /** Clears every cached Bluetooth codec fact; unknown is shown as unknown. */
    private fun clearCachedBluetoothCodec() {
        cachedBtDeviceName = null
        cachedBtCodec = null
        cachedBtBitrateKbps = null
        cachedBtSampleRateHz = null
        cachedBtChannelMode = null
        cachedBtBitsPerSample = null
    }

    /** Caller must hold [lifecycleLock] (synchronized is reentrant). */
    private fun closeBluetoothProxy() {
        val adapter = btAdapter
        val proxy = btProxy
        btProxy = null
        btAdapter = null
        btProxyConnected = false
        clearCachedBluetoothCodec()
        if (adapter != null && proxy != null) {
            try {
                adapter.closeProfileProxy(BluetoothProfile.A2DP, proxy)
            } catch (_: Throwable) {
                // Bluetooth stack may already be gone.
            }
        }
    }

    /**
     * Unified AudioBuffer Listener callbacks fed directly by [AudioSpectrumTapProcessor].
     * Guarantees ONE AudioBuffer -> ONE Timestamp and ONE FFT shared with UI meters.
     */
    override fun onUnifiedFormat(sampleRateHz: Int, channelCount: Int, encoding: Int, bitDepth: Int) {
        if (sampleRateHz > 0) inputSampleRateHz = sampleRateHz
        if (channelCount > 0) inputChannelCount = channelCount
        inputEncoding = encoding
        inputBitDepth = bitDepth
    }

    override fun onUnifiedFlush() {
        pendingFlushReset.set(true)
        lastBassType = 0
        lastBassTypeIndex = null
        lastBassEnergyRatio = null
        lastSubBassShare = null
        lastBassCentroidHz = null
    }

    override fun onUnifiedPcmBuffer(
        left: FloatArray,
        right: FloatArray,
        frames: Int,
        sampleRateHz: Int,
        channelCount: Int,
        encoding: Int,
        bitDepth: Int,
        timestampUptimeMs: Long,
        processingNs: Long
    ) {
        if (frames <= 0) return
        if (sampleRateHz > 0) inputSampleRateHz = sampleRateHz
        if (channelCount > 0) inputChannelCount = channelCount
        inputEncoding = encoding
        inputBitDepth = bitDepth
        lastPcmFrameUptimeMs = timestampUptimeMs
        usingVisualizerFallback = false

        val n = min(frames, min(left.size, right.size))
        synchronized(ringProducerLock) {
            var wPos = ringWritePos.get()
            val rPos = ringReadPos.get()
            if (wPos - rPos > RING_CAPACITY_FRAMES - frames) {
                ringReadPos.set(max(rPos, wPos - (RING_CAPACITY_FRAMES / 2)))
            }
            for (f in 0 until n) {
                val idx = (wPos and RING_MASK.toLong()).toInt()
                // Non-finite samples become silence; they must not poison LUFS/FFT state.
                ringL[idx] = if (left[f].isFinite()) left[f].coerceIn(-MAX_FLOAT_LINEAR, MAX_FLOAT_LINEAR) else 0f
                ringR[idx] = if (right[f].isFinite()) right[f].coerceIn(-MAX_FLOAT_LINEAR, MAX_FLOAT_LINEAR) else 0f
                wPos++
            }
            ringWritePos.set(wPos)
        }

        val bufDurNs = (n * 1_000_000_000.0) / max(8000, sampleRateHz)
        if (bufDurNs > 0.0) {
            val pct = ((processingNs / bufDurNs) * 100.0).toFloat().coerceIn(0f, 100f)
            lastTapCaptureCpuPct = lastTapCaptureCpuPct * 0.85f + pct * 0.15f
        }
    }

    override fun onUnifiedFftFrame(
        spectrum32: FloatArray,
        mel28: FloatArray,
        bass20To120Db: Float,
        bass20To120Norm: Float,
        splDbfs50ms: Float,
        leftVuDb: Float,
        rightVuDb: Float,
        dominantHz: Int,
        sampleRateHz: Int,
        captureUptimeMs: Long,
        bassType: Int,
        bassTypeIndex: Float,
        bassEnergyRatio: Float,
        subBassShare: Float,
        bassCentroidHz: Float
    ) {
        synchronized(unifiedFftLock) {
            lastUnifiedFftMs = captureUptimeMs
            lastSignalActiveMs = captureUptimeMs
            lastUnifiedSplDbfs50ms = if (splDbfs50ms.isFinite()) splDbfs50ms else -60f
            lastUnifiedBassDb = if (bass20To120Db.isFinite()) bass20To120Db else -60f
            lastUnifiedBassNorm = if (bass20To120Norm.isFinite()) bass20To120Norm.coerceIn(0f, 1f) else 0f
            lastBassDb = lastUnifiedBassDb
            lastBassNorm = lastUnifiedBassNorm
            // Bass type from the unified tap verbatim (no re-smoothing here)
            lastBassType = bassType.coerceIn(0, 3)
            lastBassTypeIndex = if (bassType > 0 && bassTypeIndex.isFinite())
                bassTypeIndex.coerceIn(0f, 1f) else null
            lastBassEnergyRatio = if (bassType > 0 && bassEnergyRatio.isFinite())
                bassEnergyRatio.coerceIn(0f, 1f) else null
            lastSubBassShare = if (bassType > 0 && subBassShare.isFinite())
                subBassShare.coerceIn(0f, 1f) else null
            lastBassCentroidHz = if (bassType > 0 && bassCentroidHz.isFinite()
                && bassCentroidHz > 0f) bassCentroidHz else null
            if (dominantHz >= 16) {
                this.dominantHz = dominantHz
            }

            // Unified tap already applied its ballistics once; do NOT re-smooth here.
            // Peak-hold fall is time-based (1.08/s), not per-frame.
            val barFall = if (lastUnifiedBarsMs > 0L) {
                ((captureUptimeMs - lastUnifiedBarsMs) / 1000f).coerceIn(0f, 0.25f) * 1.08f
            } else 0f
            lastUnifiedBarsMs = captureUptimeMs
            val specLen = min(SPECTRUM_BANDS, spectrum32.size)
            for (b in 0 until specLen) {
                val norm = if (spectrum32[b].isFinite()) spectrum32[b].coerceIn(0f, 1f) else 0f
                currentBars[b] = norm
                peakHoldBars[b] = if (norm >= peakHoldBars[b]) norm
                    else max(norm, peakHoldBars[b] - barFall)
            }
            if (captureUptimeMs - lastSpectrogramPushMs >= 75L) {
                lastSpectrogramPushMs = captureUptimeMs
                System.arraycopy(
                    spectrogramBuffer, 0, spectrogramBuffer, SPECTRUM_BANDS,
                    (SPECTROGRAM_ROWS - 1) * SPECTRUM_BANDS
                )
                System.arraycopy(currentBars, 0, spectrogramBuffer, 0, SPECTRUM_BANDS)
                if (spectrogramRowsPopulated < SPECTROGRAM_ROWS) spectrogramRowsPopulated++
            }

            val melLen = min(MEL_BANDS, mel28.size)
            for (m in 0 until melLen) {
                val norm = if (mel28[m].isFinite()) mel28[m].coerceIn(0f, 1f) else 0f
                currentMelBands[m] = norm // no second smoothing layer
            }
            if (captureUptimeMs - lastMelPushMs >= 16L) {
                lastMelPushMs = captureUptimeMs
                System.arraycopy(
                    melSpectrogramBuffer, 0, melSpectrogramBuffer, MEL_BANDS,
                    (MEL_SPECTROGRAM_ROWS - 1) * MEL_BANDS
                )
                System.arraycopy(currentMelBands, 0, melSpectrogramBuffer, 0, MEL_BANDS)
                if (melSpectrogramRowsPopulated < MEL_SPECTROGRAM_ROWS) melSpectrogramRowsPopulated++
            }

            updatePsychoacousticMetricsFromMel(captureUptimeMs, bass20To120Norm)
        }
    }

    /**
     * Fallback [BaseAudioProcessor] if queried by legacy code; primary ExoPlayer pipeline uses
     * [AudioSpectrumTapProcessor] directly so only ONE AudioBuffer tap executes.
     */
    private inner class ProAudioAnalyzerProcessor : BaseAudioProcessor() {

        override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
            onUnifiedFormat(
                inputAudioFormat.sampleRate,
                inputAudioFormat.channelCount,
                inputAudioFormat.encoding,
                encodingToBits(inputAudioFormat.encoding)
            )
            return inputAudioFormat
        }

        override fun queueInput(inputBuffer: ByteBuffer) {
            val remaining = inputBuffer.remaining()
            if (remaining <= 0) return

            val t0 = SystemClock.elapsedRealtimeNanos()
            val nowMs = SystemClock.uptimeMillis()
            val channels = max(1, inputAudioFormat.channelCount)
            val encoding = inputAudioFormat.encoding
            val bytesPerSample = encodingToBytes(encoding)

            if (bytesPerSample > 0) {
                val frameBytes = bytesPerSample * channels
                val totalFrames = remaining / frameBytes
                if (totalFrames > 0) {
                    lastPcmFrameUptimeMs = nowMs
                    usingVisualizerFallback = false

                    val readView = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                    val startPos = readView.position()
                    synchronized(ringProducerLock) {
                        var wPos = ringWritePos.get()
                        val rPos = ringReadPos.get()
                        if (wPos - rPos > RING_CAPACITY_FRAMES - totalFrames) {
                            ringReadPos.set(max(rPos, wPos - (RING_CAPACITY_FRAMES / 2)))
                        }
                        for (f in 0 until totalFrames) {
                            val off = startPos + f * frameBytes
                            val l = readSampleNormalized(readView, off, encoding)
                            val r = if (channels >= 2) {
                                readSampleNormalized(readView, off + bytesPerSample, encoding)
                            } else l
                            val idx = (wPos and RING_MASK.toLong()).toInt()
                            ringL[idx] = l
                            ringR[idx] = r
                            wPos++
                        }
                        ringWritePos.set(wPos)
                    }

                    val procNs = (SystemClock.elapsedRealtimeNanos() - t0).coerceAtLeast(0L)
                    val bufDurNs = (totalFrames * 1_000_000_000.0) / max(8000, inputAudioFormat.sampleRate)
                    if (bufDurNs > 0.0) {
                        val pct = ((procNs / bufDurNs) * 100.0).toFloat().coerceIn(0f, 100f)
                        lastTapCaptureCpuPct = lastTapCaptureCpuPct * 0.85f + pct * 0.15f
                    }
                }
            }

            val out = replaceOutputBuffer(remaining)
            out.put(inputBuffer)
            out.flip()
        }

        override fun onFlush() {
            pendingFlushReset.set(true)
        }

        override fun onReset() {
            pendingFlushReset.set(true)
        }
    }

    private fun startWorkerLoop() {
        workerJob = scope.launch {
            var lastPublishMs = 0L
            var publishedIdleClean = false
            while (isActive) {
              try {
                val trackReset = pendingTrackReset.getAndSet(false)
                if (trackReset) {
                    resetTrackMetrics()
                }
                val flushReset = pendingFlushReset.getAndSet(false)
                if (flushReset) {
                    resetTransientBuffers()
                }

                val playing = isPlayingFlag
                val hasCollectors = activeAnalysisCollectors.get() > 0
                val unread = (ringWritePos.get() - ringReadPos.get()) > 0L

                if (!playing && !unread && !needsImmediateUiSync && publishedIdleClean) {
                    delay(350L)
                    continue
                }

                val sr = inputSampleRateHz.coerceAtLeast(8000)
                if (sr != kwSampleRate) {
                    updateSampleRateCoefficients(sr)
                }

                if (unread) {
                    drainRingAndAnalyze(sr)
                }

                val now = SystemClock.uptimeMillis()
                if ((playing || hasCollectors) && (now - lastBtPollUptimeMs >= 4000L)) {
                    lastBtPollUptimeMs = now
                    refreshBluetoothCodecState()
                }

                // Heavy (spectrogram-copying) snapshots only when a UI
                // collector exists; otherwise a light 1 Hz update while
                // playing keeps dose/track state fresh at a fraction of
                // the allocation cost. Immediate syncs are likewise
                // throttled to 1 Hz without collectors (pause still
                // publishes at once via the idle branch below).
                val publishIntervalMs = if (hasCollectors) {
                    PUBLISH_INTERVAL_MS
                } else {
                    LIGHT_PUBLISH_INTERVAL_MS
                }
                val shouldPublish = (needsImmediateUiSync &&
                        (hasCollectors || !playing || (now - lastPublishMs) >= LIGHT_PUBLISH_INTERVAL_MS))
                        || ((now - lastPublishMs) >= publishIntervalMs && (playing || hasCollectors))
                        || (!playing && !publishedIdleClean)

                if (shouldPublish) {
                    // Thermal + Excursion continuous 60 fps (16 ms) update
                    updateThermalAndExcursion60fps(now)
                    needsImmediateUiSync = false
                    lastPublishMs = now
                    publishUiSnapshot(now, heavy = hasCollectors)
                    publishedIdleClean = !playing && !unread
                }

                val sleepMs = when {
                    hasCollectors -> PUBLISH_INTERVAL_MS
                    playing -> LIGHT_WORKER_SLEEP_MS
                    else -> 350L
                }
                delay(sleepMs)
              } catch (e: CancellationException) {
                throw e
              } catch (e: Throwable) {
                // One bad iteration must not kill analysis for the whole session.
                if (BuildConfig.DEBUG) Log.w("AudioAnalyzer", "worker iteration failed", e)
                delay(100L)
              }
            }
        }
    }

    private fun drainRingAndAnalyze(sr: Int) {
        var rPos = ringReadPos.get()
        val wPos = ringWritePos.get()
        var available = (wPos - rPos).toInt()
        if (available <= 0) return

        if (available > RING_CAPACITY_FRAMES) {
            rPos = wPos - RING_CAPACITY_FRAMES
            available = RING_CAPACITY_FRAMES
        }

        val now = if (lastPcmFrameUptimeMs > 0L && (SystemClock.uptimeMillis() - lastPcmFrameUptimeMs) < 1000L) {
            lastPcmFrameUptimeMs
        } else {
            SystemClock.uptimeMillis()
        }
        lastSignalActiveMs = now
        val unifiedFftActive = (now - lastUnifiedFftMs) < 250L && !usingVisualizerFallback

        for (i in 0 until available) {
            val idx = (rPos and RING_MASK.toLong()).toInt()
            val l = ringL[idx]
            val r = ringR[idx]
            rPos++

            // 1. ITU-R BS.1770 K-weighting biquad cascade (Stage 1 High-shelf -> Stage 2 RLB HPF)
            val l1 = hsB0 * l + hsL1
            hsL1 = hsB1 * l - hsA1 * l1 + hsL2
            hsL2 = hsB2 * l - hsA2 * l1
            val kwL = hpB0 * l1 + hpL1
            hpL1 = hpB1 * l1 - hpA1 * kwL + hpL2
            hpL2 = hpB2 * l1 - hpA2 * kwL

            val r1 = hsB0 * r + hsR1
            hsR1 = hsB1 * r - hsA1 * r1 + hsR2
            hsR2 = hsB2 * r - hsA2 * r1
            val kwR = hpB0 * r1 + hpR1
            hpR1 = hpB1 * r1 - hpA1 * kwR + hpR2
            hpR2 = hpB2 * r1 - hpA2 * kwR

            subBlockKwPowerSum += kwL * kwL + kwR * kwR // BS.1770: SUM of channel powers, not average

            // 2. Unweighted RMS, Correlation, Mid/Side, DC offset
            subBlockUnweightedSqL += (l * l).toDouble()
            subBlockUnweightedSqR += (r * r).toDouble()
            subBlockLrSum += (l * r).toDouble()
            val mid = (l + r) * 0.70710677f
            val side = (l - r) * 0.70710677f
            subBlockMidSqSum += (mid * mid).toDouble()
            subBlockSideSqSum += (side * side).toDouble()
            subBlockDcSum += (l + r) * 0.5

            val absL = abs(l)
            val absR = abs(r)
            val absSample = max(absL, absR)
            if (absSample > subBlockSamplePeak) subBlockSamplePeak = absSample

            // 3. 4x Oversampled True Peak via 8-tap polyphase FIR
            tpHistL[tpHistIdx] = l
            tpHistR[tpHistIdx] = r
            tpHistIdx = (tpHistIdx + 1) and 7
            var max4xL = absL
            var max4xR = absR
            for (phase in 1..3) {
                val taps = POLYPHASE_TAPS[phase]
                var accL = 0f
                var accR = 0f
                for (t in 0 until 8) {
                    val hIdx = (tpHistIdx + t) and 7
                    accL += tpHistL[hIdx] * taps[t]
                    accR += tpHistR[hIdx] * taps[t]
                }
                val aL = abs(accL)
                val aR = abs(accR)
                if (aL > max4xL) max4xL = aL
                if (aR > max4xR) max4xR = aR
            }
            val frameTruePeak = max(max4xL, max4xR)
            if (frameTruePeak > subBlockTruePeak) subBlockTruePeak = frameTruePeak

            val clipL = max4xL > 1.0f
            val clipR = max4xR > 1.0f
            if (clipL || clipR) {
                clipHoldUntilMs = now + CLIP_HOLD_MS
            }
            if (clipL && !prevSampleClippedL) trackClipCount++
            if (clipR && !prevSampleClippedR) trackClipCount++
            prevSampleClippedL = clipL
            prevSampleClippedR = clipR

            // 4. Fallback Bass & FFT only when unified FFT from AudioSpectrumTapProcessor isn't feeding us
            if (!unifiedFftActive) {
                val mono = 0.5f * (l + r)
                val hpOut = bassHpB0 * mono + bassHpZ1
                bassHpZ1 = bassHpB1 * mono - bassHpA1 * hpOut + bassHpZ2
                bassHpZ2 = bassHpB2 * mono - bassHpA2 * hpOut
                val bpOut = bassLpB0 * hpOut + bassLpZ1
                bassLpZ1 = bassLpB1 * hpOut - bassLpA1 * bpOut + bassLpZ2
                bassLpZ2 = bassLpB2 * hpOut - bassLpA2 * bpOut
                subBlockBassSqSum += bpOut * bpOut

                fftMonoWin[fftWriteIdx] = mono
                fftWriteIdx = (fftWriteIdx + 1) and (FFT_SIZE - 1)
                if (fftFilled < FFT_SIZE) fftFilled++
            }

            // 5. Goniometer decimated trail (every 16th frame)
            if ((rPos and 15L) == 0L) {
                gonioRing[gonioWriteIdx * 2] = ((l - r) * 0.70710677f).coerceIn(-1f, 1f)
                gonioRing[gonioWriteIdx * 2 + 1] = ((l + r) * 0.70710677f).coerceIn(-1f, 1f)
                gonioWriteIdx = (gonioWriteIdx + 1) % GONIO_POINTS
                if (gonioFilled < GONIO_POINTS) gonioFilled++
            }

            subBlockFramesAcc++
            if (subBlockFramesAcc >= subBlockFramesTarget) {
                finalize50msSubBlock(sr, now, unifiedFftActive)
            }
        }
        ringReadPos.set(rPos)
    }

    private fun finalize50msSubBlock(sr: Int, now: Long, unifiedFftActive: Boolean) {
        val n = max(1, subBlockFramesAcc)
        val kwMeanPower = subBlockKwPowerSum / n
        val meanUnweightedPower = (subBlockUnweightedSqL + subBlockUnweightedSqR) / (2.0 * n)

        // Update 60-block (60 x 50 ms = 3.0 s) sliding buffer
        kwSubBlocks[subBlockHead] = kwMeanPower
        rmsSubBlocks[subBlockHead] = meanUnweightedPower
        peakSubBlocks[subBlockHead] = subBlockSamplePeak
        subBlockHead = (subBlockHead + 1) % SUB_BLOCK_RING_SIZE
        if (subBlockCount < SUB_BLOCK_RING_SIZE) subBlockCount++

        // EBU R128 momentary: 400 ms rectangular window = last 8 x 50 ms blocks.
        val mBlocks = min(8, subBlockCount)
        var mSum = 0.0
        for (i in 0 until mBlocks) {
            val idx = (subBlockHead - 1 - i + SUB_BLOCK_RING_SIZE) % SUB_BLOCK_RING_SIZE
            mSum += kwSubBlocks[idx]
        }
        val mMean = mSum / max(1, mBlocks)
        val mLufs = if (mMean > 1e-10) {
            (-0.691 + 10.0 * log10(mMean)).toFloat().coerceIn(-70f, 12f)
        } else -70f
        lastMomentaryLufs = mLufs

        // Short-term LUFS (3.0 s = 60 x 50ms blocks)
        val sBlocks = subBlockCount
        var sSum = 0.0
        var sRmsPower = 0.0
        var sPeak = 0f
        for (i in 0 until sBlocks) {
            val idx = (subBlockHead - 1 - i + SUB_BLOCK_RING_SIZE) % SUB_BLOCK_RING_SIZE
            sSum += kwSubBlocks[idx]
            sRmsPower += rmsSubBlocks[idx]
            if (peakSubBlocks[idx] > sPeak) sPeak = peakSubBlocks[idx]
        }
        val sMean = sSum / max(1, sBlocks)
        val sLufs = if (sMean > 1e-10) (-0.691 + 10.0 * log10(sMean)).toFloat().coerceIn(-70f, 12f) else -70f // 3 s rectangular (R128 shape)
        lastShortTermLufs = sLufs

        // EBU R128 Dual-Stage Gated Integrated LUFS (400 ms = 8 x 50 ms blocks, 100 ms hop = every 2 blocks)
        if (subBlockCount >= 8 && (drSubCounter and 1) == 0 && gatedBlockCount < MAX_GATE_BLOCKS) {
            var gateSum = 0.0
            for (i in 0 until 8) {
                val idx = (subBlockHead - 1 - i + SUB_BLOCK_RING_SIZE) % SUB_BLOCK_RING_SIZE
                gateSum += kwSubBlocks[idx]
            }
            gatedBlockPowers[gatedBlockCount++] = (gateSum / 8.0).toFloat()
        }
        lastIntegratedLufs = computeGatedIntegratedLufs()

        // Rolling loudness history (every ~300 ms)
        if (now - lastHistSampleMs >= 300L) {
            lastHistSampleMs = now
            pushLoudnessHistory(sLufs)
        }

        // True Peak dBTP + Peak-Hold
        val tpDb = if (subBlockTruePeak > 1e-6f) {
            (20.0 * log10(subBlockTruePeak.toDouble())).toFloat().coerceIn(-96f, 12f)
        } else -96f
        lastTruePeakDbTp = tpDb
        if (tpDb >= truePeakHoldDbTp || now > truePeakHoldUntilMs) {
            if (tpDb >= truePeakHoldDbTp) {
                truePeakHoldDbTp = tpDb
                truePeakHoldUntilMs = now + 1500L // same hang as tap TP hold
            } else {
                truePeakHoldDbTp = max(tpDb, truePeakHoldDbTp - 0.6f) // 12 dB/s fall, same as tap
            }
        }

        // RMS (50 ms window), Sample Peak, Crest Factor & TT-DR Score (1..20)
        val rmsLin = sqrt(meanUnweightedPower).toFloat()
        val rmsDb = if (rmsLin > 1e-6f) (20f * log10(rmsLin)).coerceIn(-96f, 12f) else -96f
        val peakDb = if (subBlockSamplePeak > 1e-6f) (20f * log10(subBlockSamplePeak)).coerceIn(-96f, 12f) else -96f
        lastRmsDbfs = rmsDb
        lastPeakDbfs = peakDb

        val winRmsLin = sqrt(sRmsPower / max(1, sBlocks)).toFloat()
        lastCrestDb = if (winRmsLin > 1e-5f && sPeak > winRmsLin) {
            (20f * log10(sPeak / winRmsLin)).coerceIn(0f, 36f)
        } else 0f

        drSubCounter++
        if (drSubCounter >= SUB_BLOCK_RING_SIZE && drBlockCount < drBlockRms.size) {
            drSubCounter = 0
            drBlockRms[drBlockCount] = winRmsLin
            drBlockPeak[drBlockCount] = sPeak
            drBlockCount++
            lastDrScore = computeDynamicRangeScore()
        }

        // Phase Correlation, Mid/Side, DC offset, Silence
        val denom = sqrt(subBlockUnweightedSqL * subBlockUnweightedSqR)
        lastPhaseCorr = if (denom > 1e-9) {
            (subBlockLrSum / denom).toFloat().coerceIn(-1f, 1f)
        } else 1f

        val midRms = sqrt(subBlockMidSqSum / n).toFloat()
        val sideRms = sqrt(subBlockSideSqSum / n).toFloat()
        lastMidDb = if (midRms > 1e-6f) (20f * log10(midRms)).coerceIn(-96f, 12f) else -96f
        lastSideDb = if (sideRms > 1e-6f) (20f * log10(sideRms)).coerceIn(-96f, 12f) else -96f

        val dcMean = abs(subBlockDcSum / n).toFloat()
        lastDcOffsetPct = (dcMean * 100f).coerceIn(0f, 100f)

        if (rmsDb < -65f) {
            silentAccumulatorSec += SPL_WINDOW_SEC
        } else {
            silentAccumulatorSec = 0f
        }

        // Stereo spatial ratio, width & L/R binaural angles: EST model only.
        // No HRTF/ITD/ILD measurement exists here; degrees are mapped from
        // correlation + side ratio + L/R skew and must be labelled EST.
        // Silence clears them instead of holding invented angles.
        if (rmsDb < -65f) {
            lastSpatialRms = null
            lastSpatialWidthDeg = null
            lastBinauralLeftDeg = null
            lastBinauralRightDeg = null
        } else {
        val corr = lastPhaseCorr ?: 1f
        val spatialRatio = (sideRms / max(1e-5f, midRms + sideRms)) * 1.48f
        val smoothedSpatial = lastSpatialRms?.let { it * 0.72f + spatialRatio * 0.28f } ?: spatialRatio
        lastSpatialRms = smoothedSpatial.coerceIn(0.05f, 1.0f)
        val widthDeg = (((1f - corr.coerceIn(-0.4f, 1f)) * 78f) + (lastSpatialRms ?: 0.5f) * 62f)
            .roundToInt().coerceIn(18, 175)
        lastSpatialWidthDeg = widthDeg
        val rmsL = sqrt(subBlockUnweightedSqL / n).toFloat()
        val rmsR = sqrt(subBlockUnweightedSqR / n).toFloat()
        val lrSkew = ((rmsR - rmsL) / max(1e-5f, rmsR + rmsL)).coerceIn(-0.6f, 0.6f)
        val spread = (lastSpatialRms ?: 0.5f) * 42f
        lastBinauralLeftDeg = (-22f - spread + lrSkew * 24f).roundToInt().coerceIn(-85, -10)
        lastBinauralRightDeg = (20f + spread * 0.85f + lrSkew * 24f).roundToInt().coerceIn(10, 85)
        }

        if (!unifiedFftActive) {
            val bassRms = sqrt(subBlockBassSqSum / n).toFloat()
            val bassDb = if (bassRms > 1e-6f) (20f * log10(bassRms)).coerceIn(-60f, 12f) else -60f
            lastBassDb = bassDb
            lastBassNorm = ((bassDb + 48f) / 48f).coerceIn(0f, 1f)
            if (fftFilled >= FFT_SIZE) {
                computeFftSpectrumAndChroma(sr, now)
            }
        }

        // Hearing safety WHO/NIOSH daily dose (50 ms RMS window)
        val splInputDbfs = if ((now - lastUnifiedFftMs) < 250L) lastUnifiedSplDbfs50ms else rmsDb
        updateHearingDose(splInputDbfs, n, sr)

        // Reset 50ms accumulators
        subBlockFramesAcc = 0
        subBlockKwPowerSum = 0.0
        subBlockUnweightedSqL = 0.0
        subBlockUnweightedSqR = 0.0
        subBlockLrSum = 0.0
        subBlockMidSqSum = 0.0
        subBlockSideSqSum = 0.0
        subBlockDcSum = 0.0
        subBlockBassSqSum = 0.0
        subBlockSamplePeak = 0f
        subBlockTruePeak = 0f
    }

    /**
     * Continuous 60 fps (16 ms) update for Bass Excursion & Thermal/Fatigue EST state (any output device).
     */
    private fun updateThermalAndExcursion60fps(now: Long) {
        val dtSec = if (lastThermalExcursionTickMs > 0L) {
            ((now - lastThermalExcursionTickMs) / 1000f).coerceIn(0.004f, 0.08f)
        } else {
            0.0167f
        }
        lastThermalExcursionTickMs = now

        val signalFresh = isPlayingFlag && (now - lastSignalActiveMs) < 1000L
        val volRatio = readStreamVolumeRatio()

        if (signalFresh) {
            if (lastSessionTickMs > 0L) {
                // Cap covers the 1 Hz light-publish cadence (no collectors)
                // so session time is not undercounted between snapshots.
                val delta = (now - lastSessionTickMs).coerceIn(0L, 1250L)
                sessionActiveMs += delta
            }
            lastSessionTickMs = now
        } else {
            lastSessionTickMs = 0L
        }

        if (!signalFresh) return // no signal: excursion/fatigue stay null, never invented
        val boostFactor = if (bassBoostActive) 1.24f else 0.92f
        // Relative drive % EST only (no Thiele-Small, no sensor -> no mm).
        // 100% = bassNorm 1 at max volume with bass boost (declared reference).
        val excursionTargetPct = (lastBassNorm * (0.45f + volRatio * 1.15f) * boostFactor
            / ((0.45f + 1.15f) * 1.24f) * 100f).coerceIn(0f, 100f)
        val excAlpha = if (excursionTargetPct > (lastBassExcursionPercent ?: 0f)) {
            (1f - exp(-dtSec / 0.016f))
        } else {
            (1f - exp(-dtSec / 0.065f))
        }
        lastBassExcursionPercent = lastBassExcursionPercent?.let {
            (it + (excursionTargetPct - it) * excAlpha).coerceIn(0f, 100f)
        } ?: excursionTargetPct

        // Ear fatigue EST is now tied honestly to the NIOSH-shape daily
        // dose EST alone (capped at 99): the previous invented weights
        // (volume^1.45, DR penalty, masking, session minutes) had no
        // physiological model behind them and are removed. This number
        // therefore carries exactly the dose estimate's uncertainty
        // (SPL EST UNCAL, no A-weighting, no calibration).
        val fatigueTarget = dailyDosePercent.coerceIn(0f, 99f)
        val fatAlpha = 1f - exp(-dtSec / 0.14f)
        lastEarFatiguePercent = lastEarFatiguePercent?.let {
            (it + (fatigueTarget - it) * fatAlpha).coerceIn(0f, 99f)
        } ?: fatigueTarget
    }

    /**
     * EBU R128 / ITU-R BS.1770-4 dual-stage gating:
     * 1) Absolute threshold at -70.0 LKFS.
     * 2) Relative threshold at (ungated_above_abs - 10.0 LU).
     */
    private fun computeGatedIntegratedLufs(): Float? {
        if (gatedBlockCount <= 0) return null
        val absThreshPower = 10.0.pow((-70.0 + 0.691) / 10.0)
        var absSum = 0.0
        var absCount = 0
        for (i in 0 until gatedBlockCount) {
            val p = gatedBlockPowers[i].toDouble()
            if (p >= absThreshPower) {
                absSum += p
                absCount++
            }
        }
        if (absCount == 0) return -70f
        val absMean = absSum / absCount
        val relThreshLufs = -0.691 + 10.0 * log10(absMean) - 10.0
        val relThreshPower = 10.0.pow((relThreshLufs + 0.691) / 10.0)

        var relSum = 0.0
        var relCount = 0
        for (i in 0 until gatedBlockCount) {
            val p = gatedBlockPowers[i].toDouble()
            if (p >= relThreshPower) {
                relSum += p
                relCount++
            }
        }
        if (relCount == 0) return (-0.691 + 10.0 * log10(absMean)).toFloat().coerceIn(-70f, 12f)
        return (-0.691 + 10.0 * log10(relSum / relCount)).toFloat().coerceIn(-70f, 12f)
    }

    /**
     * Computes TT-DR dynamic range score (1..20) from the top 20% loudest 3-second blocks.
     * Returns null until at least one 3-second block with active audio is collected.
     */
    private fun computeDynamicRangeScore(): Int? {
        if (drBlockCount < 1) return null
        val sortedRms = drBlockRms.copyOf(drBlockCount)
        val sortedPeak = drBlockPeak.copyOf(drBlockCount)
        sortedRms.sort()
        sortedPeak.sort()
        val topCount = max(1, (drBlockCount * 0.2f).roundToInt())
        var sumSq = 0.0
        for (i in (drBlockCount - topCount) until drBlockCount) {
            val r = sortedRms[i].toDouble()
            sumSq += r * r
        }
        val top20Rms = sqrt(sumSq / topCount).coerceAtLeast(1e-5)
        val refPeak = if (drBlockCount >= 2) sortedPeak[drBlockCount - 2] else sortedPeak[drBlockCount - 1]
        if (refPeak <= top20Rms) return 1
        val dr = (20.0 * log10(refPeak / top20Rms)).roundToInt()
        return dr.coerceIn(1, 20)
    }

    private fun computeFftSpectrumAndChroma(sr: Int, now: Long) {
        for (i in 0 until FFT_SIZE) {
            val sIdx = (fftWriteIdx + i) and (FFT_SIZE - 1)
            fftRe[i] = fftMonoWin[sIdx] * fftHann[i]
            fftIm[i] = 0f
        }
        runRadix2Fft(fftRe, fftIm)
        val magScale = 4.0f / FFT_SIZE
        var peakBin = 1
        var peakMag = 0f
        val maxBin = min(FFT_HALF, max(8, (FFT_SIZE * 0.46f).roundToInt()))
        for (k in 1..FFT_HALF) {
            val re = fftRe[k]
            val im = fftIm[k]
            val m = sqrt(re * re + im * im) * magScale
            fftMag[k] = m
            if (k <= maxBin && m > peakMag) {
                peakMag = m
                peakBin = k
            }
        }

        if (peakMag > 0.012f) {
            dominantHz = ((peakBin.toFloat() * sr) / FFT_SIZE).roundToInt().coerceAtLeast(16)
        }

        val fallbackBarFall = if (lastFallbackBarsMs > 0L) {
            ((now - lastFallbackBarsMs) / 1000f).coerceIn(0f, 0.25f) * 1.08f
        } else 0f
        lastFallbackBarsMs = now
        for (b in 0 until SPECTRUM_BANDS) {
            val lo = bandLo[b]
            val hi = bandHi[b]
            var powSum = 0.0
            for (k in lo..hi) {
                val m = fftMag[k]
                powSum += m * m
            }
            val bandMag = sqrt(powSum).toFloat()
            // No frequency tilt: flat band magnitude -> dB -> norm (declared mapping).
            val db = (20.0 * log10(max(1e-4f, bandMag).toDouble())).toFloat()
            val norm = ((db + 52f) / 50f).coerceIn(0f, 1f)
            // Fallback path only: this is the single smoothing layer here.
            currentBars[b] = currentBars[b] * 0.45f + norm * 0.55f
            if (currentBars[b] >= peakHoldBars[b]) {
                peakHoldBars[b] = currentBars[b]
            } else {
                peakHoldBars[b] = max(currentBars[b], peakHoldBars[b] - fallbackBarFall)
            }
        }

        if (now - lastSpectrogramPushMs >= 75L) {
            lastSpectrogramPushMs = now
            // Shift rows down by 1 row (newest at row 0)
            System.arraycopy(
                spectrogramBuffer,
                0,
                spectrogramBuffer,
                SPECTRUM_BANDS,
                (SPECTROGRAM_ROWS - 1) * SPECTRUM_BANDS
            )
            System.arraycopy(currentBars, 0, spectrogramBuffer, 0, SPECTRUM_BANDS)
            if (spectrogramRowsPopulated < SPECTROGRAM_ROWS) spectrogramRowsPopulated++
        }

        // Compute 28 Mel-scale perceptual bands (100 Hz .. 20 kHz) + psychoacoustic masking
        for (m in 0 until MEL_BANDS) {
            val lo = melLo[m]
            val hi = melHi[m]
            var powSum = 0.0
            for (k in lo..hi) {
                val mag = fftMag[k]
                powSum += mag * mag
            }
            val bandMag = sqrt(powSum).toFloat()
            // No perceptual tilt weight: flat Mel band magnitude (declared mapping).
            val db = (20.0 * log10(max(1e-4f, bandMag).toDouble())).toFloat()
            val norm = ((db + 50f) / 48f).coerceIn(0f, 1f)
            currentMelBands[m] = currentMelBands[m] * 0.42f + norm * 0.58f
        }
        if (now - lastMelPushMs >= 16L) {
            lastMelPushMs = now
            System.arraycopy(
                melSpectrogramBuffer,
                0,
                melSpectrogramBuffer,
                MEL_BANDS,
                (MEL_SPECTROGRAM_ROWS - 1) * MEL_BANDS
            )
            System.arraycopy(currentMelBands, 0, melSpectrogramBuffer, 0, MEL_BANDS)
            if (melSpectrogramRowsPopulated < MEL_SPECTROGRAM_ROWS) melSpectrogramRowsPopulated++
        }

        updatePsychoacousticMetricsFromMel(now, lastBassNorm)
    }

    private fun updatePsychoacousticMetricsFromMel(now: Long, bassNormValue: Float) {
        // Upward spread of psychoacoustic masking from low-frequency masker onto mid/high critical bands
        val lowMasker = ((currentMelBands[0] + currentMelBands[1] + currentMelBands[2] + currentMelBands[3]) * 0.25f)
            .coerceIn(0f, 1f)
        var maskedBands = 0f
        for (m in 4 until MEL_BANDS) {
            val dist = (m - 3) / (MEL_BANDS - 4f)
            val spreadThreshold = lowMasker * (0.72f - dist * 0.34f)
            if (currentMelBands[m] < spreadThreshold) {
                maskedBands += 1f
            } else if (currentMelBands[m] < spreadThreshold * 1.18f) {
                maskedBands += 0.45f
            }
        }
        val rawMaskRatio = (maskedBands / (MEL_BANDS - 4f)).coerceIn(0.06f, 0.88f)
        lastMaskingRatio = lastMaskingRatio?.let { it * 0.78f + rawMaskRatio * 0.22f } ?: rawMaskRatio
        lastAudiblePercent = ((1f - (lastMaskingRatio ?: 0.31f)) * 100f).coerceIn(12f, 95f)

        // Probe critical regions: ~1kHz (mel 9..11), ~3.2kHz (mel 16..18), ~5kHz (mel 20..22)
        val e1k = (currentMelBands[9] + currentMelBands[10] + currentMelBands[11]) / 3f
        val e3k2 = (currentMelBands[16] + currentMelBands[17] + currentMelBands[18]) / 3f
        val e5k = (currentMelBands[20] + currentMelBands[21] + currentMelBands[22]) / 3f
        lastMasking1kAudible = e1k >= lowMasker * 0.42f
        lastMasking3k2Audible = e3k2 >= lowMasker * 0.56f
        lastMasking5kAudible = e5k >= lowMasker * 0.36f

        // Binaural frequency centroids (low-mid anchor vs upper-mid sparkle)
        var lowWeighted = 0f; var lowSum = 0f
        for (m in 4..13) {
            val fKhz = melIndexToKhz(m)
            val w = currentMelBands[m] * currentMelBands[m]
            lowWeighted += fKhz * w; lowSum += w
        }
        var hiWeighted = 0f; var hiSum = 0f
        for (m in 14 until MEL_BANDS - 2) {
            val fKhz = melIndexToKhz(m)
            val w = currentMelBands[m] * currentMelBands[m]
            hiWeighted += fKhz * w; hiSum += w
        }
        if (lowSum > 1e-4f) {
            val targetL = (lowWeighted / lowSum).coerceIn(0.4f, 3.6f)
            lastBinauralLeftKhz = lastBinauralLeftKhz?.let { it * 0.75f + targetL * 0.25f } ?: targetL
        }
        if (hiSum > 1e-4f) {
            val targetR = (hiWeighted / hiSum).coerceIn(2.2f, 11.5f)
            lastBinauralRightKhz = lastBinauralRightKhz?.let { it * 0.75f + targetR * 0.25f } ?: targetR
        }

        // BPM onset detection from isolated 20-120 Hz energy
        bassAvgEnv = bassAvgEnv * 0.92f + bassNormValue * 0.08f
        val onset = bassNormValue > bassAvgEnv * 1.24f && bassNormValue > prevBassEnv + 0.06f && bassNormValue > 0.30f
        prevBassEnv = bassNormValue
        if (onset) {
            if (lastOnsetMs > 0L) {
                val delta = now - lastOnsetMs
                if (delta in 270L..1650L) {
                    var interval = delta.toFloat()
                    while (interval < 315f) interval *= 2f
                    while (interval > 1000f) interval *= 0.5f
                    onsetIntervals[onsetIdx] = interval
                    onsetIdx = (onsetIdx + 1) % onsetIntervals.size
                    if (onsetCount < onsetIntervals.size) onsetCount++
                    if (onsetCount >= 4) {
                        System.arraycopy(onsetIntervals, 0, onsetScratch, 0, onsetCount)
                        onsetScratch.sort(0, onsetCount)
                        val median = onsetScratch[onsetCount / 2]
                        val est = (60000f / max(250f, median)).roundToInt().coerceIn(60, 195)
                        detectedBpm = detectedBpm?.let { (it * 0.7f + est * 0.3f).roundToInt() } ?: est
                    }
                    lastOnsetMs = now
                } else if (delta > 1650L) {
                    lastOnsetMs = now
                }
            } else {
                lastOnsetMs = now
            }
        }

        // Chroma Key / Camelot detection
        for (c in 0 until 12) chromaBins[c] *= 0.94f
        for (b in 3 until 28) {
            val v = currentBars[b]
            if (v > 0.16f) chromaBins[bandPitch[b]] += v * v
        }
        chromaUpdates++
        if (chromaUpdates >= 15 && chromaUpdates % 5 == 0) {
            var tot = 0f
            for (c in 0 until 12) tot += chromaBins[c]
            if (tot > 0.35f) {
                var bestScore = -1e9f
                var bestRoot = 0
                var bestMinor = false
                for (root in 0 until 12) {
                    var maj = 0f
                    var min = 0f
                    for (i in 0 until 12) {
                        val e = chromaBins[(root + i) % 12]
                        maj += e * MAJOR_PROFILE[i]
                        min += e * MINOR_PROFILE[i]
                    }
                    if (maj > bestScore) {
                        bestScore = maj; bestRoot = root; bestMinor = false
                    }
                    if (min > bestScore) {
                        bestScore = min; bestRoot = root; bestMinor = true
                    }
                }
                detectedKey = if (bestMinor) "${NOTE_NAMES[bestRoot]}m" else NOTE_NAMES[bestRoot]
                detectedCamelot = if (bestMinor) MINOR_CAMELOT[bestRoot] else MAJOR_CAMELOT[bestRoot]
            }
        }
    }

    private fun runRadix2Fft(re: FloatArray, im: FloatArray) {
        for (i in 0 until FFT_SIZE) {
            val j = fftBitRev[i]
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= FFT_SIZE) {
            val half = len ushr 1
            val step = FFT_SIZE / len
            var i = 0
            while (i < FFT_SIZE) {
                var tab = 0
                for (j in 0 until half) {
                    val c = fftCos[tab]
                    val s = fftSin[tab]
                    val even = i + j
                    val odd = even + half
                    val or = re[odd]
                    val oi = im[odd]
                    val tr = or * c - oi * s
                    val ti = or * s + oi * c
                    re[odd] = re[even] - tr
                    im[odd] = im[even] - ti
                    re[even] += tr
                    im[even] += ti
                    tab += step
                }
                i += len
            }
            len = len shl 1
        }
    }

    private fun updateSampleRateCoefficients(sr: Int) {
        kwSampleRate = sr
        subBlockFramesTarget = max(64, (sr * SPL_WINDOW_SEC).roundToInt()) // 50 ms SPL / sub-block window

        // Stage 1: ITU-R BS.1770 High-Shelf (+3.999 dB, f0 = 1681.974 Hz, Q = 0.707175)
        run {
            val db = 3.999843853973347
            val f0 = 1681.974450955533
            val q = 0.7071752369554196
            val k = kotlin.math.tan(PI * f0 / sr)
            val vh = 10.0.pow(db / 20.0)
            val vb = vh.pow(0.4996667741545416)
            val a0 = 1.0 + k / q + k * k
            hsB0 = (vh + vb * k / q + k * k) / a0
            hsB1 = 2.0 * (k * k - vh) / a0
            hsB2 = (vh - vb * k / q + k * k) / a0
            hsA1 = 2.0 * (k * k - 1.0) / a0
            hsA2 = (1.0 - k / q + k * k) / a0
        }

        // Stage 2: ITU-R BS.1770 RLB High-Pass (f0 = 38.13547 Hz, Q = 0.500327)
        run {
            val f0 = 38.13547087602444
            val q = 0.5003270373238773
            val k = kotlin.math.tan(PI * f0 / sr)
            val a0 = 1.0 + k / q + k * k
            // BS.1770 RLB numerator is fixed [1,-2,1]; only denominator is normalized.
            hpB0 = 1.0
            hpB1 = -2.0
            hpB2 = 1.0
            hpA1 = 2.0 * (k * k - 1.0) / a0
            hpA2 = (1.0 - k / q + k * k) / a0
        }

        // Isolated 20 Hz HPF + 120 Hz LPF (2nd-order Butterworth cascade)
        run {
            val q = 0.70710678
            val kHp = kotlin.math.tan(PI * 20.0 / sr)
            val a0Hp = 1.0 + kHp / q + kHp * kHp
            bassHpB0 = 1.0 / a0Hp
            bassHpB1 = -2.0 / a0Hp
            bassHpB2 = 1.0 / a0Hp
            bassHpA1 = 2.0 * (kHp * kHp - 1.0) / a0Hp
            bassHpA2 = (1.0 - kHp / q + kHp * kHp) / a0Hp

            val kLp = kotlin.math.tan(PI * 120.0 / sr)
            val a0Lp = 1.0 + kLp / q + kLp * kLp
            bassLpB0 = (kLp * kLp) / a0Lp
            bassLpB1 = 2.0 * (kLp * kLp) / a0Lp
            bassLpB2 = (kLp * kLp) / a0Lp
            bassLpA1 = 2.0 * (kLp * kLp - 1.0) / a0Lp
            bassLpA2 = (1.0 - kLp / q + kLp * kLp) / a0Lp
        }

        // 32 log-spaced FFT bins (24 Hz .. 18 kHz)
        val minF = 24.0
        val maxF = min(18000.0, sr * 0.46)
        val ratio = maxF / minF
        val invLog2 = 1.0 / ln(2.0)
        for (b in 0 until SPECTRUM_BANDS) {
            val norm = b.toDouble() / (SPECTRUM_BANDS - 1)
            val nLo = max(0.0, (b - 0.5) / (SPECTRUM_BANDS - 1))
            val nHi = min(1.0, (b + 0.5) / (SPECTRUM_BANDS - 1))
            val f = minF * ratio.pow(norm)
            val fLo = minF * ratio.pow(nLo)
            val fHi = minF * ratio.pow(nHi)
            val cBin = ((f * FFT_SIZE) / sr).roundToInt().coerceIn(1, FFT_HALF)
            bandLo[b] = kotlin.math.floor((fLo * FFT_SIZE) / sr).toInt().coerceIn(1, cBin)
            bandHi[b] = kotlin.math.ceil((fHi * FFT_SIZE) / sr).toInt().coerceIn(cBin, FFT_HALF)
            val midi = (69.0 + 12.0 * (ln(f / 440.0) * invLog2)).roundToInt()
            bandPitch[b] = ((midi % 12) + 12) % 12
        }

        // 28 Mel-spaced FFT bins (100 Hz .. 20 kHz)
        val melMin = hzToMel(100.0)
        val melMax = hzToMel(min(20000.0, sr * 0.48))
        val melSpan = melMax - melMin
        for (m in 0 until MEL_BANDS) {
            val mLo = melMin + melSpan * max(0.0, (m - 0.5) / (MEL_BANDS - 1))
            val mCtr = melMin + melSpan * (m.toDouble() / (MEL_BANDS - 1))
            val mHi = melMin + melSpan * min(1.0, (m + 0.5) / (MEL_BANDS - 1))
            val cBin = ((melToHz(mCtr) * FFT_SIZE) / sr).roundToInt().coerceIn(1, FFT_HALF)
            melLo[m] = kotlin.math.floor((melToHz(mLo) * FFT_SIZE) / sr).toInt().coerceIn(1, cBin)
            melHi[m] = kotlin.math.ceil((melToHz(mHi) * FFT_SIZE) / sr).toInt().coerceIn(cBin, FFT_HALF)
        }
    }

    private fun hzToMel(hz: Double): Double = 2595.0 * log10(1.0 + hz / 700.0)

    private fun melToHz(mel: Double): Double = 700.0 * (10.0.pow(mel / 2595.0) - 1.0)

    private fun melIndexToKhz(m: Int): Float {
        val melMin = hzToMel(100.0)
        val melMax = hzToMel(20000.0)
        val mel = melMin + (melMax - melMin) * (m.toDouble() / (MEL_BANDS - 1))
        return (melToHz(mel) / 1000.0).toFloat()
    }

    private fun pushLoudnessHistory(lufs: Float) {
        if (loudnessHistCount < LOUDNESS_HISTORY_MAX) {
            loudnessHistRing[loudnessHistCount++] = lufs
        } else {
            System.arraycopy(loudnessHistRing, 1, loudnessHistRing, 0, LOUDNESS_HISTORY_MAX - 1)
            loudnessHistRing[LOUDNESS_HISTORY_MAX - 1] = lufs
        }
    }

    /**
     * NIOSH-shape hearing dose (EST UNCAL):
     *   dose% += 100 * dt / (8*3600) * 2^((L - 85) / 3)
     * i.e. 85 for 8 h = 100%, 3 dB exchange rate (88 -> 4 h, 91 -> 2 h).
     * L is the SPL EST (single declared reference 105 dB at 0 dBFS RMS,
     * max volume, plus 20*log10(volume step ratio)) from the unweighted
     * 50 ms RMS: it is NOT dBA (no A-weighting) and NOT calibrated, so
     * this is a relative exposure index, never a medical measurement.
     * Integrated for every played block with no level threshold: below
     * ~60 dB EST the formula rate is negligible (<0.4%/8h), so no
     * arbitrary 75 dB gate is needed. Daily reset by calendar date;
     * manual reset via [resetDailyHearingDose].
     */
    private fun updateHearingDose(rmsDbfs: Float, blockFrames: Int, sampleRateHz: Int) {
        // Audio-time duration of THIS block: batch-drained blocks each count
        // their own 50 ms instead of collapsing to one wall-clock stamp.
        val dtSec = blockFrames.toFloat() / max(8000, sampleRateHz)
        if (!isPlayingFlag || dtSec <= 0f || !rmsDbfs.isFinite()) return

        val volRatio = readStreamVolumeRatio()
        val estSpl = estimateSplDb(rmsDbfs, volRatio)
        val addedPct = (100.0 * dtSec / (8.0 * 3600.0) *
            2.0.pow((estSpl - 85.0) / 3.0)).toFloat()
        synchronized(doseLock) {
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            if (today != currentDoseDate) {
                currentDoseDate = today
                dailyDosePercent = 0f
                doseAudioSecSincePersist = 0f
                dosePercentAtLastPersist = 0f
                persistHearingDoseLocked()
            }
            val before = dailyDosePercent
            dailyDosePercent = (dailyDosePercent + addedPct).coerceIn(0f, 999f)
            doseAudioSecSincePersist += dtSec
            // Persist at most every 10 s of audio / +0.5% dose / alert-level
            // crossing (was: a prefs write every 50 ms block).
            if (doseAudioSecSincePersist >= 10f ||
                dailyDosePercent - dosePercentAtLastPersist >= 0.5f ||
                doseAlertLevelFor(dailyDosePercent) != doseAlertLevelFor(before)
            ) {
                doseAudioSecSincePersist = 0f
                dosePercentAtLastPersist = dailyDosePercent
                persistHearingDoseLocked()
            }
        }
    }

    private fun loadTodayHearingDose() {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        currentDoseDate = today
        dailyDosePercent = try {
            val savedDate = hearingPrefs.getString(KEY_DOSE_DATE, "")
            if (savedDate == today) {
                val dose = hearingPrefs.getFloat(KEY_DOSE_PERCENT, 0f)
                if (dose.isFinite()) dose.coerceIn(0f, 999f) else 0f
            } else 0f
        } catch (_: ClassCastException) {
            0f
        }
        dosePercentAtLastPersist = dailyDosePercent
    }

    private fun estimateSplDb(rmsDbfs: Float, volRatio: Float): Float {
        // EST UNCAL with ONE declared reference for every route (same as
        // SpeakerMetricsView): 105 dB SPL at 0 dBFS RMS, max volume.
        // Not a measurement. 6.2.21: volume term is the system's real
        // route attenuation dB (getStreamVolumeDb, API 28+), not
        // 20*log10(index/max): the index fraction is not an amplitude
        // ratio and made Bluetooth SPL/dose drop illogically. The linear
        // form remains only as the pre-API-28 estimate fallback.
        val volDb = readStreamVolumeDb() ?: (20.0 * log10(max(1e-4f, volRatio).toDouble())).toFloat()
        // User calibration offset (6.2.14, options slider, default 0): the
        // same value the OUTPUT lamp adds, so SPL, intensity and this dose
        // never disagree. 0 keeps the declared EST reference unchanged.
        val calibDb = try {
            hearingPrefs.getFloat("spl_calibration_offset_db", 0f)
        } catch (_: ClassCastException) {
            0f
        }.let { if (it.isFinite()) it.coerceIn(-30f, 30f) else 0f }
        return (SPL_REF_DB_AT_FULL_SCALE + rmsDbfs + volDb + calibDb).coerceIn(0f, 125f)
    }

    /** Real STREAM_MUSIC attenuation dB on the active route, or null. */
    private fun readStreamVolumeDb(): Float? {
        if (Build.VERSION.SDK_INT < 28) return null
        val am = audioManager ?: return null
        return try {
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (cur <= 0) return null
            var deviceType = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            for (d in am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                when (d.type) {
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_BLE_HEADSET,
                    AudioDeviceInfo.TYPE_BLE_SPEAKER -> {
                        deviceType = d.type
                        break
                    }
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_USB_HEADSET -> deviceType = d.type
                }
            }
            val db = am.getStreamVolumeDb(AudioManager.STREAM_MUSIC, cur, deviceType)
            if (db.isFinite() && db <= 0.5f && db >= -80f) db else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun readStreamVolumeRatio(): Float {
        val am = audioManager ?: return 0.5f
        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return (cur.toFloat() / maxVol).coerceIn(0f, 1f)
    }

    private fun isHeadphoneOutputConnected(): Boolean {
        val am = audioManager ?: return false
        val devices = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        for (d in devices) {
            when (d.type) {
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_HEARING_AID -> return true
            }
            if (Build.VERSION.SDK_INT >= 31 && d.type == AudioDeviceInfo.TYPE_BLE_HEADSET) {
                return true
            }
        }
        return false
    }

    private fun readSystemOutputSampleRate(): Int? {
        val prop = audioManager?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
        return prop?.toIntOrNull()?.takeIf { it > 0 }
    }

    private fun estimateOutputLatencyMs(): Int? {
        val am = audioManager ?: return null
        val sr = readSystemOutputSampleRate() ?: inputSampleRateHz
        val fpb = am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull()
        if (fpb != null && fpb > 0 && sr > 0) {
            val halMs = (fpb * 1000f) / sr
            val routeBase = if (activeOutputRoute == "BLUETOOTH") 95f else 18f
            return (halMs * 2f + routeBase).roundToInt()
        }
        return null
    }

    /** Actual connected Bluetooth device name, or null when unknown/not permitted. */
    fun bluetoothDeviceName(): String? = cachedBtDeviceName

    /** Negotiated Bluetooth codec name, or null when unknown/not Bluetooth. */
    fun bluetoothCodecName(): String? = cachedBtCodec

    /** Negotiated Bluetooth codec sample rate Hz, or null when unknown. */
    fun bluetoothCodecSampleRateHz(): Int? = cachedBtSampleRateHz

    /** Negotiated Bluetooth channel mode "MONO"/"STEREO", or null when unknown. */
    fun bluetoothChannelMode(): String? = cachedBtChannelMode

    /** Negotiated Bluetooth bits per sample (16/24/32), or null when unknown. */
    fun bluetoothBitsPerSample(): Int? = cachedBtBitsPerSample

    private fun hasBluetoothConnectPermission(): Boolean {
        return Build.VERSION.SDK_INT < 31 ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    }

    @Suppress("DEPRECATION")
    private fun initBluetoothCodecMonitor() {
        // Under lifecycleLock so the proxy install/close below cannot
        // interleave with release()/ensureStarted(). Reentrant when
        // called from ensureStarted; the worker's re-init path takes
        // the lock only for this brief check/request.
        synchronized(lifecycleLock) {
            if (released.get() || btProxy != null || !hasBluetoothConnectPermission()) return
            val generation = lifecycleGeneration
            try {
                val btMgr = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                val adapter = btMgr?.adapter ?: BluetoothAdapter.getDefaultAdapter() ?: return
                btAdapter = adapter
                adapter.getProfileProxy(appContext, object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                        synchronized(lifecycleLock) {
                            if (released.get() || generation != lifecycleGeneration) {
                                // Released (or restarted) while connecting:
                                // close this proxy instead of leaking it or
                                // overwriting the new generation's proxy.
                                try {
                                    adapter.closeProfileProxy(BluetoothProfile.A2DP, proxy)
                                } catch (_: Throwable) {
                                }
                                return
                            }
                            btProxy = proxy
                            btProxyConnected = true
                            inspectA2dpCodec(proxy)
                        }
                    }

                    override fun onServiceDisconnected(profile: Int) {
                        synchronized(lifecycleLock) {
                            // A disconnect from a previous generation must
                            // not clear the current generation's proxy.
                            if (generation != lifecycleGeneration) return
                            btProxyConnected = false
                            btProxy = null
                            clearCachedBluetoothCodec()
                        }
                    }
                }, BluetoothProfile.A2DP)
            } catch (_: Throwable) {
                // Gracefully ignore on devices/emulators without Bluetooth
            }
        }
    }

    private fun refreshBluetoothCodecState() {
        if (activeOutputRoute != "BLUETOOTH") {
            clearCachedBluetoothCodec()
            return
        }
        if (!hasBluetoothConnectPermission()) {
            // Unknown is shown as unknown; never guess a codec.
            clearCachedBluetoothCodec()
            return
        }
        val proxy = btProxy
        if (proxy == null) {
            // Permission may have been granted after init; try once per poll.
            initBluetoothCodecMonitor()
            if (cachedBtCodec == null) inspectOutputDeviceEncodings()
            return
        }
        inspectA2dpCodec(proxy)
        // getCodecStatus is a hidden API some vendors block; fall back to the
        // public AudioDeviceInfo encodings of the active BT output, but only
        // when exactly one codec family is exposed (never guess between
        // e.g. AAC and SBC when both are merely supported).
        if (cachedBtCodec == null) inspectOutputDeviceEncodings()
    }

    @Suppress("DEPRECATION")
    private fun inspectA2dpCodec(proxy: BluetoothProfile) {
        if (Build.VERSION.SDK_INT < 26) return
        if (Build.VERSION.SDK_INT >= 31 &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        try {
            val getDevices = proxy.javaClass.getMethod("getConnectedDevices")
            val devices = getDevices.invoke(proxy) as? List<*> ?: return
            val dev = devices.firstOrNull()
            if (dev == null) {
                clearCachedBluetoothCodec()
                return
            }
            // Actual device name only (permission already checked above);
            // null stays null so the UI falls back to generic "Bluetooth".
            // Never substitute a tuning-profile name for the device.
            cachedBtDeviceName = try {
                // Reflective like getConnectedDevices above: avoids a
                // direct BLUETOOTH_CONNECT-gated call site; permission
                // was already checked and any SecurityException -> null.
                val raw = (dev.javaClass.getMethod("getName").invoke(dev) as? String)?.trim()
                if (raw.isNullOrEmpty()) null else raw
            } catch (_: Throwable) {
                null
            }
            // getCodecStatus(BluetoothDevice) is a hidden @SystemApi: look it
            // up by its DECLARED parameter type (not the runtime class, which
            // OEM subclasses broke) and by name across the class hierarchy.
            // If the vendor/Android hidden-API policy still blocks it, the
            // exception keeps codec = unknown (never guessed) and the public
            // encodings fallback below runs.
            val getStatus = findMethodByName(
                proxy.javaClass, "getCodecStatus",
                android.bluetooth.BluetoothDevice::class.java
            ) ?: return
            val status = getStatus.invoke(proxy, dev) ?: return
            val getCfg = findMethodByName(status.javaClass, "getCodecConfig")
                ?: return
            val cfg = getCfg.invoke(status) as? BluetoothCodecConfig ?: return

            val codecName = when (cfg.codecType) {
                BluetoothCodecConfig.SOURCE_CODEC_TYPE_SBC -> "SBC"
                BluetoothCodecConfig.SOURCE_CODEC_TYPE_AAC -> "AAC"
                BluetoothCodecConfig.SOURCE_CODEC_TYPE_APTX -> "aptX"
                BluetoothCodecConfig.SOURCE_CODEC_TYPE_APTX_HD -> "aptX HD"
                BluetoothCodecConfig.SOURCE_CODEC_TYPE_LDAC -> "LDAC"
                5 -> "LC3" // SOURCE_CODEC_TYPE_LC3 (LE Audio); literal avoids
                           // referencing a constant absent on older compile SDKs
                else -> null // unknown codec: report unknown, never guess
            }
            cachedBtSampleRateHz = when (cfg.sampleRate) {
                BluetoothCodecConfig.SAMPLE_RATE_44100 -> 44100
                BluetoothCodecConfig.SAMPLE_RATE_48000 -> 48000
                BluetoothCodecConfig.SAMPLE_RATE_88200 -> 88200
                BluetoothCodecConfig.SAMPLE_RATE_96000 -> 96000
                BluetoothCodecConfig.SAMPLE_RATE_176400 -> 176400
                BluetoothCodecConfig.SAMPLE_RATE_192000 -> 192000
                else -> null
            }
            // Channel mode / bits per sample exactly as negotiated and
            // exposed by BluetoothCodecConfig; anything else stays null.
            cachedBtChannelMode = when (cfg.channelMode) {
                BluetoothCodecConfig.CHANNEL_MODE_MONO -> "MONO"
                BluetoothCodecConfig.CHANNEL_MODE_STEREO -> "STEREO"
                else -> null // CHANNEL_MODE_NONE / unknown: never guess
            }
            cachedBtBitsPerSample = when (cfg.bitsPerSample) {
                BluetoothCodecConfig.BITS_PER_SAMPLE_16 -> 16
                BluetoothCodecConfig.BITS_PER_SAMPLE_24 -> 24
                BluetoothCodecConfig.BITS_PER_SAMPLE_32 -> 32
                else -> null
            }
            cachedBtCodec = codecName
            cachedBtBitrateKbps = when (codecName) {
                "LDAC" -> when (cfg.codecSpecific1.toInt()) {
                    1000 -> 990
                    1001 -> 660
                    1002 -> 330
                    else -> null
                }
                "aptX HD" -> 576
                "aptX" -> 352
                else -> null // SBC/AAC dynamic bitrate not exposed reliably by Android API
            }
        } catch (_: Throwable) {
            // Keep null -> "--" if vendor restricts hidden/reflective codec status
        }
    }


    /** Reflection lookup tolerant of OEM proxy subclasses; null if absent/blocked. */
    private fun findMethodByName(
        cls: Class<*>, name: String, vararg params: Class<*>
    ): java.lang.reflect.Method? {
        var c: Class<*>? = cls
        while (c != null) {
            try {
                val m = c.getDeclaredMethod(name, *params)
                m.isAccessible = true
                return m
            } catch (_: Throwable) {
                c = c.superclass
            }
        }
        return null
    }

    private fun inspectOutputDeviceEncodings() {
        try {
            val am = audioManager ?: return
            val dev = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    (Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
            } ?: return
            if (cachedBtDeviceName == null && hasBluetoothConnectPermission()) {
                val product = try { dev.productName?.toString()?.trim() } catch (_: Throwable) { null }
                if (!product.isNullOrEmpty()) cachedBtDeviceName = product
            }
            val families = dev.encodings.toList().mapNotNull { enc ->
                when (enc) {
                    AudioFormat.ENCODING_AAC_LC, AudioFormat.ENCODING_AAC_HE_V1,
                    AudioFormat.ENCODING_AAC_HE_V2, AudioFormat.ENCODING_AAC_ELD,
                    AudioFormat.ENCODING_AAC_XHE -> "AAC"
                    else -> null
                }
            }.distinct()
            if (families.size == 1) {
                cachedBtCodec = families[0]
                val rates = dev.sampleRates.filter { it > 0 }.distinct()
                if (cachedBtSampleRateHz == null && rates.size == 1) {
                    cachedBtSampleRateHz = rates[0]
                }
                val chans = dev.channelCounts.filter { it > 0 }.distinct()
                if (cachedBtChannelMode == null && chans.size == 1) {
                    cachedBtChannelMode = if (chans[0] >= 2) "STEREO" else "MONO"
                }
            }
        } catch (_: Throwable) {
        }
    }

    /**
     * Models estimated harmonic distortion (EST) strictly from active nonlinear DSP stages
     * (Tube saturation, Tape warmth, Limiter gain reduction). Returns null
     * when bypassed (display "--": passthrough has no DSP THD to model, and
     * a printed 0.00% would claim a measurement that was never made).
     * Tape warmth only exists inside the tube stage, so its term counts
     * only while the tube is actually driven.
     */
    private fun computeModeledThdEstPercent(): Float? {
        if (dspBypassed) return null
        val tapeTerm = if (tubeDriveNorm > 0.02f) tapeWarmthNorm * 0.65f else 0f
        val tubeThd = tubeDriveNorm * 1.45f + tapeTerm
        val limThd = if (limiterReductionDb > 0.1f) limiterReductionDb * 0.18f else 0f
        return (tubeThd + limThd).coerceIn(0f, 12f)
    }

    /**
     * @param heavy true when a UI collector exists: copy spectrogram /
     * spectrum / goniometer data into fresh lists. When false (light 1 Hz
     * update with no consumers) the previous state's lists are reused by
     * reference — no array copies and no Float boxing at all. A collector
     * arriving later forces an immediate heavy publish via
     * [needsImmediateUiSync] in [addCollector].
     */
    private fun publishUiSnapshot(now: Long, heavy: Boolean) {
        val signalFresh = isPlayingFlag && (now - lastSignalActiveMs) < 1000L
        val hpConnected = isHeadphoneOutputConnected()
        val volRatio = readStreamVolumeRatio()
        val prev = _uiState.value

        if (!signalFresh) {
            val melColsCopy: List<Float>
            val melRowsPopCopy: Int
            if (heavy) {
                synchronized(unifiedFftLock) {
                    melRowsPopCopy = melSpectrogramRowsPopulated
                    melColsCopy = melSpectrogramBuffer.copyOf(melRowsPopCopy * MEL_BANDS).toList()
                }
            } else {
                melColsCopy = prev.melSpectrogramRows
                melRowsPopCopy = prev.melSpectrogramRowCount
            }
            _uiState.value = ProAnalysisUiState(
                isPlaying = isPlayingFlag,
                hasSignal = false,
                usingVisualizerFallback = usingVisualizerFallback,
                trackId = activeTrackId,
                trackTitle = activeTrackTitle,
                trackProgressFraction = if (trackDurationMs > 0L) {
                    (trackPositionMs.toFloat() / trackDurationMs).coerceIn(0f, 1f)
                } else 0f,
                trackClipCount = trackClipCount,
                loudnessHistory = if (heavy) {
                    loudnessHistRing.copyOf(loudnessHistCount).toList()
                } else {
                    prev.loudnessHistory
                },
                inputSampleRateHz = if (activeTrackId != null) inputSampleRateHz else null,
                inputBitDepth = if (activeTrackId != null) inputBitDepth else null,
                outputSampleRateHz = readSystemOutputSampleRate(),
                outputBitDepth = null,
                outputRouteLabel = activeOutputRoute,
                bluetoothDeviceName = cachedBtDeviceName,
                bluetoothCodec = cachedBtCodec,
                bluetoothBitrateKbps = cachedBtBitrateKbps,
                bluetoothSampleRateHz = cachedBtSampleRateHz,
                bluetoothChannelMode = cachedBtChannelMode,
                bluetoothBitsPerSample = cachedBtBitsPerSample,
                underrunCount = underrunCounter.get(),
                outputLatencyMsEst = estimateOutputLatencyMs(),
                targetLufs = normTargetLufs,
                lufsNormalizationEnabled = normEnabled,
                normalizationAppliedGainDb = normAppliedGainDb,
                normalizationMeasuredLufs = normMeasuredLufs,
                normalizationFrozen = normFrozen,
                antiMaskingEnabled = antiMaskingOn,
                antiMaskingGrDb = antiMaskingGrDb,
                dailyDosePercentEst = dailyDosePercent,
                dailyDoseAlertLevel = doseAlertLevelFor(dailyDosePercent),
                headphoneConnected = hpConnected,
                highVolumeWarning = hpConnected && volRatio >= 0.78f,
                hearingHealth = if (dailyDosePercent >= 100f) MeterHealthState.CLIP
                else if (dailyDosePercent >= 80f) MeterHealthState.WARN
                else if (hpConnected && volRatio >= 0.78f) MeterHealthState.WARN
                else MeterHealthState.OK,
                outputVolumeRatio = volRatio,
                melSpectrogramCols = MEL_BANDS,
                melSpectrogramRows = melColsCopy,
                melSpectrogramRowCount = melRowsPopCopy,
                bassExcursionPercentEst = null,
                earFatiguePercentEst = null,
                sessionMinutes = (sessionActiveMs / 60000L).toInt()
            )
            return
        }

        val mLufs = lastMomentaryLufs
        val sLufs = lastShortTermLufs
        val iLufs = lastIntegratedLufs
        val tpDb = lastTruePeakDbTp
        val refLufs = iLufs ?: sLufs ?: mLufs
        val targetStatus = when {
            refLufs == null -> LoudnessTargetStatus.NO_SIGNAL
            refLufs < normTargetLufs - 1.0f -> LoudnessTargetStatus.UNDER
            refLufs > normTargetLufs + 1.0f -> LoudnessTargetStatus.OVER
            else -> LoudnessTargetStatus.ON_TARGET
        }
        val clipLatched = now < clipHoldUntilMs
        val loudnessHealth = when {
            clipLatched || (tpDb != null && tpDb > 0.0f) -> MeterHealthState.CLIP
            tpDb != null && tpDb > -1.0f -> MeterHealthState.PEAK
            targetStatus == LoudnessTargetStatus.OVER -> MeterHealthState.WARN
            else -> MeterHealthState.OK
        }

        val dr = lastDrScore
        val headroom = tpDb?.let { -it }
        val dynamicsHealth = when {
            headroom != null && headroom < 0f -> MeterHealthState.CLIP
            headroom != null && headroom < 1.0f -> MeterHealthState.PEAK
            dr != null && dr < 5 -> MeterHealthState.WARN
            else -> MeterHealthState.OK
        }

        val corr = lastPhaseCorr
        val monoRisk = corr != null && corr < 0f
        val stereoHealth = when {
            corr == null -> MeterHealthState.NO_SIGNAL
            corr < 0f -> MeterHealthState.CLIP
            corr < 0.2f -> MeterHealthState.WARN
            else -> MeterHealthState.OK
        }

        val outSr = readSystemOutputSampleRate()
        val resampling = if (outSr != null) outSr != inputSampleRateHz else null
        // No bit-perfect claim: limiter/DSP path and output bit depth cannot be
        // proven from here, so neither is asserted (outputBitDepth stays null).
        val isSilentNow = (lastRmsDbfs ?: -96f) < -65f
        val signalHealth = when {
            underrunCounter.get() > 0 || (lastDcOffsetPct ?: 0f) > 2.5f -> MeterHealthState.WARN
            lastTapCaptureCpuPct > 65f -> MeterHealthState.PEAK
            else -> MeterHealthState.OK
        }

        // SPL uses the 50 ms Parseval window from the single unified FFT when fresh
        val splDbfs50ms = if ((now - lastUnifiedFftMs) < 250L) lastUnifiedSplDbfs50ms else (lastRmsDbfs ?: -48f)
        val estSpl = estimateSplDb(splDbfs50ms, volRatio)
        val highVolWarn = hpConnected && (volRatio >= 0.78f || estSpl >= 88f)
        val remainingSafeMin = if (estSpl >= 75f) {
            val allowedSec = 28800.0 / 2.0.pow(((estSpl - 85.0) / 3.0))
            val remFraction = ((100.0 - dailyDosePercent).coerceAtLeast(0.0)) / 100.0
            ((allowedSec * remFraction) / 60.0).roundToInt().coerceIn(0, 999)
        } else null
        val hearingHealth = when {
            dailyDosePercent >= 100f -> MeterHealthState.CLIP
            highVolWarn || dailyDosePercent >= 80f -> MeterHealthState.WARN
            else -> MeterHealthState.OK
        }

        // Flatten goniometer ring oldest -> newest (heavy publish only;
        // light publish reuses the previous list, zero boxing)
        val gonioOut: List<Float> = if (heavy) {
            val out = ArrayList<Float>(gonioFilled * 2)
            val gStart = if (gonioFilled < GONIO_POINTS) 0 else gonioWriteIdx
            for (i in 0 until gonioFilled) {
                val idx = (gStart + i) % GONIO_POINTS
                out.add(gonioRing[idx * 2])
                out.add(gonioRing[idx * 2 + 1])
            }
            out
        } else {
            prev.goniometerPoints
        }

        val progress = if (trackDurationMs > 0L) {
            (trackPositionMs.toFloat() / trackDurationMs).coerceIn(0f, 1f)
        } else 0f

        val specBarsList: List<Float>
        val specPeakList: List<Float>
        val specRowsList: List<Float>
        val specRowsCount: Int
        val melBandsList: List<Float>
        val melRowsList: List<Float>
        val melRowsCount: Int
        val bassDbSnap: Float?
        val bassNormSnap: Float
        val bpmSnap: Int?
        val camelotSnap: String?
        val keySnap: String?
        val domHzSnap: Int?
        val maskRatioSnap: Float?
        val audiblePctSnap: Float?
        val m1kSnap: Boolean?
        val m3k2Snap: Boolean?
        val m5kSnap: Boolean?
        val binLKhzSnap: Float?
        val binRKhzSnap: Float?

        synchronized(unifiedFftLock) {
            if (heavy) {
                specBarsList = currentBars.toList()
                specPeakList = peakHoldBars.toList()
                specRowsCount = spectrogramRowsPopulated
                specRowsList = spectrogramBuffer.copyOf(specRowsCount * SPECTRUM_BANDS).toList()
                melBandsList = currentMelBands.toList()
                melRowsCount = melSpectrogramRowsPopulated
                melRowsList = melSpectrogramBuffer.copyOf(melRowsCount * MEL_BANDS).toList()
            } else {
                // Light publish: reuse previous lists by reference; only
                // the scalar snapshots below are refreshed.
                specBarsList = prev.spectrumBars
                specPeakList = prev.spectrumPeakHold
                specRowsCount = prev.spectrogramRowCount
                specRowsList = prev.spectrogramRows
                melBandsList = prev.melBands
                melRowsCount = prev.melSpectrogramRowCount
                melRowsList = prev.melSpectrogramRows
            }
            bassDbSnap = lastBassDb
            bassNormSnap = lastBassNorm
            // Silence: BPM/Key/dominant are unknown (null -> "--"), never
            // held over from earlier music.
            bpmSnap = if (isSilentNow) null else detectedBpm
            camelotSnap = if (isSilentNow) null else detectedCamelot
            keySnap = if (isSilentNow) null else detectedKey
            domHzSnap = if (isSilentNow) null else dominantHz
            maskRatioSnap = lastMaskingRatio
            audiblePctSnap = lastAudiblePercent
            m1kSnap = lastMasking1kAudible
            m3k2Snap = lastMasking3k2Audible
            m5kSnap = lastMasking5kAudible
            binLKhzSnap = lastBinauralLeftKhz
            binRKhzSnap = lastBinauralRightKhz
        }

        _uiState.value = ProAnalysisUiState(
            isPlaying = isPlayingFlag,
            hasSignal = true,
            usingVisualizerFallback = usingVisualizerFallback,
            trackId = activeTrackId,
            trackTitle = activeTrackTitle,
            trackProgressFraction = progress,
            momentaryLufs = mLufs,
            shortTermLufs = sLufs,
            integratedLufs = iLufs,
            targetLufs = normTargetLufs,
            loudnessTargetStatus = targetStatus,
            lufsNormalizationEnabled = normEnabled,
            normalizationAppliedGainDb = normAppliedGainDb,
            normalizationMeasuredLufs = normMeasuredLufs,
            normalizationFrozen = normFrozen,
            antiMaskingEnabled = antiMaskingOn,
            antiMaskingGrDb = antiMaskingGrDb,
            truePeakDbTp = tpDb,
            truePeakHoldDbTp = if (truePeakHoldDbTp > -90f) truePeakHoldDbTp else null,
            trackClipCount = trackClipCount,
            loudnessHistory = if (heavy) {
                loudnessHistRing.copyOf(loudnessHistCount).toList()
            } else {
                prev.loudnessHistory
            },
            loudnessHealth = loudnessHealth,
            drScore = dr,
            crestFactorDb = lastCrestDb,
            headroomDb = headroom,
            rmsDbfs = lastRmsDbfs,
            peakDbfs = lastPeakDbfs,
            dynamicsHealth = dynamicsHealth,
            phaseCorrelation = corr,
            monoCompatibilityRisk = monoRisk,
            midLevelDb = lastMidDb,
            sideLevelDb = lastSideDb,
            goniometerPoints = gonioOut,
            stereoHealth = stereoHealth,
            spectrumBars = specBarsList,
            spectrumPeakHold = specPeakList,
            spectrogramRows = specRowsList,
            spectrogramCols = SPECTRUM_BANDS,
            spectrogramRowCount = specRowsCount,
            bass20To120Db = bassDbSnap,
            bass20To120Norm = bassNormSnap,
            bassType = lastBassType,
            bassTypeIndex = lastBassTypeIndex,
            bassEnergyRatio = lastBassEnergyRatio,
            subBassShare = lastSubBassShare,
            bassCentroidHz = lastBassCentroidHz,
            bpm = bpmSnap,
            camelotKey = camelotSnap,
            musicalKey = keySnap,
            dominantHz = domHzSnap,
            spectrumHealth = if (bassNormSnap > 0.92f) MeterHealthState.PEAK else MeterHealthState.OK,
            inputSampleRateHz = inputSampleRateHz,
            inputBitDepth = inputBitDepth,
            outputSampleRateHz = outSr,
            outputBitDepth = null,
            isResampling = resampling,
            outputRouteLabel = activeOutputRoute,
            bluetoothDeviceName = cachedBtDeviceName,
            bluetoothCodec = cachedBtCodec,
            bluetoothBitrateKbps = cachedBtBitrateKbps,
            bluetoothSampleRateHz = cachedBtSampleRateHz,
            bluetoothChannelMode = cachedBtChannelMode,
            bluetoothBitsPerSample = cachedBtBitsPerSample,
            underrunCount = underrunCounter.get(),
            outputLatencyMsEst = estimateOutputLatencyMs(),
            tapCaptureCpuPercent = lastTapCaptureCpuPct,
            dcOffsetPercent = lastDcOffsetPct,
            isSilent = isSilentNow,
            silenceDurationSec = silentAccumulatorSec,
            estimatedThdPercent = computeModeledThdEstPercent(),
            signalPathHealth = signalHealth,
            dailyDosePercentEst = dailyDosePercent,
            dailyDoseAlertLevel = doseAlertLevelFor(dailyDosePercent),
            remainingSafeMinutesEst = remainingSafeMin,
            estimatedSplDb = estSpl,
            headphoneConnected = hpConnected,
            highVolumeWarning = highVolWarn,
            hearingHealth = hearingHealth,
            outputVolumeRatio = volRatio,
            melBands = melBandsList,
            melSpectrogramCols = MEL_BANDS,
            melSpectrogramRows = melRowsList,
            melSpectrogramRowCount = melRowsCount,
            maskingRatio = maskRatioSnap,
            audiblePercent = audiblePctSnap,
            masking1kAudible = m1kSnap,
            masking3k2Audible = m3k2Snap,
            masking5kAudible = m5kSnap,
            bassExcursionPercentEst = lastBassExcursionPercent,
            earFatiguePercentEst = lastEarFatiguePercent,
            sessionMinutes = (sessionActiveMs / 60000L).toInt(),
            binauralLeftDeg = lastBinauralLeftDeg,
            binauralLeftKhz = binLKhzSnap,
            binauralRightDeg = lastBinauralRightDeg,
            binauralRightKhz = binRKhzSnap,
            spatialRms = lastSpatialRms,
            spatialWidthDeg = lastSpatialWidthDeg
        )
    }

    private fun resetTrackMetrics() {
        trackClipCount = 0
        clipHoldUntilMs = 0L
        truePeakHoldDbTp = -96f
        truePeakHoldUntilMs = 0L
        gatedBlockCount = 0
        drBlockCount = 0
        drSubCounter = 0
        loudnessHistCount = 0
        lastIntegratedLufs = null
        lastDrScore = null
        synchronized(unifiedFftLock) {
            detectedBpm = null
            detectedCamelot = null
            detectedKey = null
            dominantHz = null
            onsetCount = 0
            onsetIdx = 0
            lastOnsetMs = 0L
            chromaUpdates = 0
            chromaBins.fill(0f)
            spectrogramRowsPopulated = 0
            spectrogramBuffer.fill(0f)
            melSpectrogramRowsPopulated = 0
            melSpectrogramBuffer.fill(0f)
        }
        resetTransientBuffers()
    }

    private fun resetTransientBuffers() {
        ringReadPos.set(ringWritePos.get())
        subBlockFramesAcc = 0
        subBlockKwPowerSum = 0.0
        subBlockUnweightedSqL = 0.0
        subBlockUnweightedSqR = 0.0
        subBlockLrSum = 0.0
        subBlockMidSqSum = 0.0
        subBlockSideSqSum = 0.0
        subBlockDcSum = 0.0
        subBlockBassSqSum = 0.0
        subBlockSamplePeak = 0f
        subBlockTruePeak = 0f
        subBlockHead = 0
        subBlockCount = 0
        hsL1 = 0.0; hsL2 = 0.0; hsR1 = 0.0; hsR2 = 0.0
        hpL1 = 0.0; hpL2 = 0.0; hpR1 = 0.0; hpR2 = 0.0
        bassHpZ1 = 0.0; bassHpZ2 = 0.0; bassLpZ1 = 0.0; bassLpZ2 = 0.0
        tpHistL.fill(0f)
        tpHistR.fill(0f)
        fftFilled = 0
        fftWriteIdx = 0
        gonioFilled = 0
        gonioWriteIdx = 0
    }

    private fun encodingToBits(encoding: Int): Int = when (encoding) {
        C.ENCODING_PCM_8BIT -> 8
        C.ENCODING_PCM_16BIT -> 16
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 32
        else -> 24
    }

    private fun encodingToBytes(encoding: Int): Int = when (encoding) {
        C.ENCODING_PCM_16BIT -> 2
        C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_32BIT -> 4
        C.ENCODING_PCM_24BIT -> 3
        C.ENCODING_PCM_8BIT -> 1
        else -> 0
    }

    private fun readSampleNormalized(buf: ByteBuffer, offset: Int, encoding: Int): Float = when (encoding) {
        C.ENCODING_PCM_16BIT -> buf.getShort(offset) / 32768.0f
        C.ENCODING_PCM_FLOAT -> {
            val v = buf.getFloat(offset)
            if (v.isFinite()) v.coerceIn(-MAX_FLOAT_LINEAR, MAX_FLOAT_LINEAR) else 0f
        }
        C.ENCODING_PCM_24BIT -> {
            val b0 = buf.get(offset).toInt() and 0xFF
            val b1 = buf.get(offset + 1).toInt() and 0xFF
            val b2 = buf.get(offset + 2).toInt()
            val v = (b2 shl 16) or (b1 shl 8) or b0
            v / 8388608.0f
        }
        C.ENCODING_PCM_32BIT -> buf.getInt(offset) / 2147483648.0f
        C.ENCODING_PCM_8BIT -> ((buf.get(offset).toInt() and 0xFF) - 128) / 128.0f
        else -> 0f
    }
}
