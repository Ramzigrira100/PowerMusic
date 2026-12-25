package com.powermusic.proanalysis.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.powermusic.proanalysis.model.LoudnessTargetStatus
import com.powermusic.proanalysis.model.ProAnalysisUiState
import com.powermusic.proanalysis.theme.NeonWavePalette
import com.powermusic.proanalysis.theme.applyGlassPanel
import com.powermusic.proanalysis.theme.applyPressTilt
import com.powermusic.proanalysis.theme.createChipDrawable
import com.powermusic.proanalysis.theme.createWellDrawable
import com.powermusic.proanalysis.theme.dpInt
import com.powermusic.proanalysis.theme.formatNullableFloat
import com.powermusic.proanalysis.theme.formatNullableInt
import com.powermusic.proanalysis.theme.withAlpha
import com.powermusic.proanalysis.viewmodel.ProAnalysisViewModel
import com.powermusic.R
import com.powermusic.ui.views.SignalWarningLampsView
import com.powermusic.util.LanguageHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Locale

private enum class AnalysisFilterTab(val labelRes: Int) {
    ALL(R.string.filter_tab_all),
    LOUDNESS(R.string.filter_tab_loudness),
    DYNAMICS(R.string.filter_tab_dynamics),
    STEREO(R.string.filter_tab_stereo),
    SPECTRUM(R.string.filter_tab_spectrum),
    SIGNAL(R.string.filter_tab_signal),
    SAFETY(R.string.filter_tab_safety)
}

private class InlineMetricBox(
    context: Context,
    title: String,
    private val accentColor: Int,
    isEstimate: Boolean = false
) : LinearLayout(context) {

    private val valueTv: TextView

    init {
        orientation = VERTICAL
        setPadding(dpInt(context, 9f), dpInt(context, 7f), dpInt(context, 9f), dpInt(context, 7f))
        background = createWellDrawable(context, withAlpha(accentColor, 0.28f), 10f)

        val topRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTv = TextView(context).apply {
            text = title
            setTextColor(NeonWavePalette.TextSecondary)
            textSize = 8.5f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        topRow.addView(titleTv)
        if (isEstimate) {
            topRow.addView(TextView(context).apply {
                text = context.getString(R.string.pro_est)
                setTextColor(NeonWavePalette.Amber)
                textSize = 7.5f
                typeface = Typeface.MONOSPACE
                setTypeface(typeface, Typeface.BOLD)
            })
        }
        addView(topRow)

        valueTv = TextView(context).apply {
            text = "--"
            setTextColor(NeonWavePalette.TextMuted)
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            setPadding(0, dpInt(context, 2f), 0, 0)
        }
        addView(valueTv)
    }

    private var lastValue: String? = null

    fun update(value: String, hasSignal: Boolean, overrideColor: Int = accentColor) {
        if (lastValue != value) {
            lastValue = value
            valueTv.text = LanguageHelper.isolate(value)
            valueTv.requestLayout()
            valueTv.invalidate()
        }
        valueTv.setTextColor(if (hasSignal && value != "--") overrideColor else NeonWavePalette.TextMuted)
    }
}

/**
 * Compact inline Pro Analysis section embedded inside NeonWave's main rack.
 * Displays real-time LUFS, -14 target status, True Peak, DR, Phase, BPM/Camelot,
 * Bluetooth codec, WHO Dose (EST), and opens the full Pro Analysis console on tap.
 */
class ProAnalysisInlineSectionView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private var viewModel: ProAnalysisViewModel? = null
    private var collectJob: Job? = null
    // True only between our single setUiVisible(true) and its matching
    // setUiVisible(false): the ViewModel counts clients, so repeated
    // attach/visibility callbacks must not increment it again (leak).
    private var collecting = false
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val subtitleTv: TextView
    private val targetBadge: TextView
    private val neuroLabBtn: TextView
    private val openConsoleBtn: TextView
    private val footerTv: TextView

    private val boxLufs = InlineMetricBox(context, context.getString(R.string.pro_box_lufs), NeonWavePalette.Cyan)
    private val boxPeak = InlineMetricBox(context, context.getString(R.string.true_peak_instant), NeonWavePalette.Amber)
    private val boxDr = InlineMetricBox(context, context.getString(R.string.pro_box_dr), NeonWavePalette.Green)
    private val boxPhase = InlineMetricBox(context, context.getString(R.string.pro_box_phase), NeonWavePalette.Purple)
    private val boxTempo = InlineMetricBox(context, context.getString(R.string.pro_box_tempo), NeonWavePalette.Magenta)
    private val boxDose = InlineMetricBox(context, context.getString(R.string.dose_label), NeonWavePalette.Green, isEstimate = true)

    private val warningLamps = SignalWarningLampsView(context)
    private var onOpenFullScreenListener: (() -> Unit)? = null
    private var onOpenNeuroBassLabListener: (() -> Unit)? = null

    init {
        orientation = VERTICAL
        val pad = dpInt(context, 13f)
        setPadding(pad, pad, pad, pad)
        applyGlassPanel(this, NeonWavePalette.Cyan, 18f, 0.48f)

        val headerRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }

        val titleCol = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dpInt(context, 8f)
            }
        }
        val titleTv = TextView(context).apply {
            text = context.getString(R.string.pro_inline_title)
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(NeonWavePalette.TextPrimary)
            textSize = 12f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.05f
            maxLines = 1
        }
        subtitleTv = TextView(context).apply {
            text = context.getString(R.string.pro_inline_subtitle)
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(NeonWavePalette.TextSecondary)
            textSize = 9.5f
            maxLines = 1
        }
        titleCol.addView(titleTv)
        titleCol.addView(subtitleTv)

        targetBadge = TextView(context).apply {
            text = context.getString(R.string.no_signal)
            setTextColor(NeonWavePalette.TextMuted)
            textSize = 8.5f
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dpInt(context, 6f), dpInt(context, 2.5f), dpInt(context, 6f), dpInt(context, 2.5f))
            background = createChipDrawable(context, NeonWavePalette.TextMuted, 0.14f, 0.55f, 6f)
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dpInt(context, 6f)
            }
        }

        neuroLabBtn = TextView(context).apply {
            text = context.getString(R.string.pro_neurobass)
            setTextColor(Color.parseColor("#00E5C0"))
            textSize = 9f
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dpInt(context, 8f), dpInt(context, 5f), dpInt(context, 8f), dpInt(context, 5f))
            background = createChipDrawable(context, Color.parseColor("#8B5CF6"), 0.22f, 0.72f, 8f)
            visibility = GONE
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dpInt(context, 6f)
            }
        }
        applyPressTilt(neuroLabBtn)
        neuroLabBtn.setOnClickListener { onOpenNeuroBassLabListener?.invoke() }

        openConsoleBtn = TextView(context).apply {
            text = context.getString(R.string.pro_full_open)
            setTextColor(NeonWavePalette.Cyan)
            textSize = 9.5f
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dpInt(context, 9f), dpInt(context, 5f), dpInt(context, 9f), dpInt(context, 5f))
            background = createChipDrawable(context, NeonWavePalette.Cyan, 0.18f, 0.7f, 8f)
        }
        applyPressTilt(openConsoleBtn)
        openConsoleBtn.setOnClickListener { onOpenFullScreenListener?.invoke() }

        headerRow.addView(titleCol)
        headerRow.addView(targetBadge)
        headerRow.addView(neuroLabBtn)
        headerRow.addView(openConsoleBtn)
        addView(headerRow)

        // Unified آمن/متوسط/خطر lamps (TP dBTP + RMS dBFS), same thresholds
        // and source semantics as every playback theme.
        warningLamps.layoutParams = LayoutParams(
            LayoutParams.MATCH_PARENT, dpInt(context, 96f)
        ).apply { topMargin = dpInt(context, 8f) }
        addView(warningLamps)

        val row1 = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dpInt(context, 9f)
            }
        }
        row1.addView(boxLufs, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.12f).apply { marginEnd = dpInt(context, 6f) })
        row1.addView(boxPeak, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dpInt(context, 6f) })
        row1.addView(boxDr, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(row1)

        val row2 = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dpInt(context, 6f)
            }
        }
        row2.addView(boxPhase, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dpInt(context, 6f) })
        row2.addView(boxTempo, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dpInt(context, 6f) })
        row2.addView(boxDose, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(row2)

        footerTv = TextView(context).apply {
            text = context.getString(R.string.pro_footer_idle)
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(NeonWavePalette.TextMuted)
            textSize = 9.5f
            typeface = Typeface.MONOSPACE
            maxLines = 1
            setPadding(0, dpInt(context, 8f), 0, 0)
        }
        addView(footerTv)
    }

    fun bind(
        viewModel: ProAnalysisViewModel,
        onOpenFullScreen: () -> Unit,
        onOpenNeuroBassLab: (() -> Unit)? = null
    ) {
        // Rebinding to a different ViewModel must release the old one's
        // collector count first, or it stays incremented forever.
        if (this.viewModel != null && this.viewModel !== viewModel) stopCollecting()
        this.viewModel = viewModel
        this.onOpenFullScreenListener = onOpenFullScreen
        this.onOpenNeuroBassLabListener = onOpenNeuroBassLab
        neuroLabBtn.visibility = if (onOpenNeuroBassLab != null) VISIBLE else GONE
        startCollectingIfAttached()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startCollectingIfAttached()
    }

    override fun onDetachedFromWindow() {
        stopCollecting()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) {
            startCollectingIfAttached()
        } else {
            stopCollecting()
        }
    }

    private fun startCollectingIfAttached() {
        val vm = viewModel ?: return
        if (!isAttachedToWindow || visibility != VISIBLE) return
        if (collectJob?.isActive == true) return
        if (!collecting) {
            collecting = true
            vm.setUiVisible(true)
        }
        collectJob = uiScope.launch {
            vm.uiState.collect { state ->
                render(state)
            }
        }
    }

    private fun stopCollecting() {
        collectJob?.cancel()
        collectJob = null
        if (collecting) {
            collecting = false
            viewModel?.setUiVisible(false)
        }
    }

    private fun render(state: ProAnalysisUiState) {
        val hasSig = state.hasSignal
        warningLamps.setPlaying(state.isPlaying)
        warningLamps.updateTruePeakLevels(
            state.truePeakHoldDbTp ?: state.truePeakDbTp ?: -90f,
            state.rmsDbfs ?: -90f,
            // Real clip only: sample peak >= -0.1 dBFS or true peak > 0 dBTP
            (state.peakDbfs ?: -90f) >= -0.1f || (state.truePeakDbTp ?: -90f) > 0f,
            hasSig
        )
        warningLamps.updateBassType(state.bassType, state.bassTypeIndex ?: 0f,
            state.bassType > 0)
        val targetColor = when (state.loudnessTargetStatus) {
            LoudnessTargetStatus.UNDER -> NeonWavePalette.Cyan
            LoudnessTargetStatus.ON_TARGET -> NeonWavePalette.Green
            LoudnessTargetStatus.OVER -> NeonWavePalette.Amber
            LoudnessTargetStatus.NO_SIGNAL -> NeonWavePalette.TextMuted
        }
        val targetText = when (state.loudnessTargetStatus) {
            LoudnessTargetStatus.UNDER -> context.getString(
                R.string.loudness_under_fmt, LanguageHelper.isolate("-14")
            )
            LoudnessTargetStatus.ON_TARGET -> context.getString(R.string.loudness_on_target)
            LoudnessTargetStatus.OVER -> context.getString(
                R.string.loudness_over_fmt, LanguageHelper.isolate("-14")
            )
            LoudnessTargetStatus.NO_SIGNAL -> context.getString(R.string.no_signal)
        }
        if (targetBadge.text?.toString() != targetText) {
            targetBadge.text = targetText
            targetBadge.setTextColor(targetColor)
            targetBadge.background = createChipDrawable(context, targetColor, 0.14f, 0.6f, 6f)
        }

        val lufsStr = if (!hasSig) "-- / --"
        else "${formatNullableFloat(state.momentaryLufs, 1)} / ${formatNullableFloat(state.shortTermLufs, 1)}"
        boxLufs.update(lufsStr, hasSig)

        val peakColor = if (state.trackClipCount > 0) NeonWavePalette.ClipRed else NeonWavePalette.Amber
        boxPeak.update(formatNullableFloat(state.truePeakDbTp, 1, " dBTP"), hasSig, peakColor)

        val drText = if (!hasSig) "--"
        else "DR${state.drScore?.toString() ?: "--"} / ${formatNullableFloat(state.crestFactorDb, 1)}"
        boxDr.update(drText, hasSig)

        val corr = state.phaseCorrelation
        val corrText = if (hasSig && corr != null) String.format(Locale.US, "%+.2f", corr) else "--"
        val corrColor = if (state.monoCompatibilityRisk) NeonWavePalette.ClipRed else NeonWavePalette.Purple
        boxPhase.update(corrText, hasSig && corr != null, corrColor)

        val tempoText = if (!hasSig) "-- / --"
        else "${formatNullableInt(state.bpm)} / ${state.camelotKey ?: "--"}"
        boxTempo.update(tempoText, hasSig)

        val doseColor = when {
            state.highVolumeWarning || state.dailyDosePercentEst >= 100f -> NeonWavePalette.ClipRed
            state.dailyDosePercentEst >= 75f -> NeonWavePalette.Amber
            else -> NeonWavePalette.Green
        }
        boxDose.update(String.format(Locale.US, "%.1f%%", state.dailyDosePercentEst), true, doseColor)

        val footerText = buildString {
            append(state.outputRouteLabel)
            if (state.bluetoothCodec != null || state.bluetoothChannelMode != null) {
                append(" • ").append(
                    LanguageHelper.formatBluetoothBadge(
                        context, state.bluetoothCodec, state.bluetoothChannelMode,
                        state.bluetoothSampleRateHz, state.bluetoothBitsPerSample
                    )
                )
                state.bluetoothBitrateKbps?.let {
                    append(" • ").append(LanguageHelper.isolate("${it}k"))
                }
            }
            if (state.outputSampleRateHz != null) {
                // Output bit depth unknown -> not shown; no bit-perfect claim.
                append(String.format(Locale.US, " • %.1fkHz", state.outputSampleRateHz / 1000f))
                state.outputBitDepth?.let { append(String.format(Locale.US, "/%dbit", it)) }
            }
        }
        if (footerTv.text?.toString() != footerText) footerTv.text = footerText
    }
}

/**
 * Full-screen Pro Analysis dashboard displaying all 6 mastering/health/safety cards
 * with filter chips, system-inset awareness, bottom mini-player clearance, and tablet 2-col layout.
 */
class ProAnalysisDashboardView(
    context: Context,
    private val viewModel: ProAnalysisViewModel,
    private val onClose: () -> Unit,
    private val onOpenNeuroBassLab: (() -> Unit)? = null
) : LinearLayout(context) {

    private var collectJob: Job? = null
    // Guards the counted setUiVisible(true/false) pair: attach, visibility
    // and window-visibility callbacks can all fire for one showing, and
    // only the actual transition may touch the ViewModel's client count.
    private var collecting = false
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var activeFilter = AnalysisFilterTab.ALL
    private val filterButtons = LinkedHashMap<AnalysisFilterTab, TextView>()

    private val warningLamps = SignalWarningLampsView(context)
    private val noSignalBanner: TextView
    private val cardsHost: LinearLayout

    private val loudnessCard = LoudnessCardView(context)
    private val dynamicsCard = DynamicsCardView(context)
    private val stereoCard = StereoPhaseCardView(context)
    private val spectrumCard = SpectrumAnalysisCardView(context)
    private val signalCard = SignalPathHealthCardView(context)
    private val hearingCard = HearingSafetyCardView(context)

    init {
        orientation = VERTICAL
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(NeonWavePalette.DeepNavy, Color.parseColor("#0A1022"), NeonWavePalette.DeepNavy)
        )

        // Respect status bar / navigation bar insets cleanly
        ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(sysBars.left, sysBars.top, sysBars.right, 0)
            cardsHost.setPadding(
                dpInt(context, 14f),
                dpInt(context, 6f),
                dpInt(context, 14f),
                sysBars.bottom + dpInt(context, 120f)
            )
            insets
        }

        // Top Bar
        val topBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpInt(context, 12f), dpInt(context, 10f), dpInt(context, 12f), dpInt(context, 10f))
            applyGlassPanel(this, NeonWavePalette.Cyan, 16f, 0.5f)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                setMargins(dpInt(context, 14f), dpInt(context, 10f), dpInt(context, 14f), dpInt(context, 6f))
            }
        }

        val titleCol = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dpInt(context, 8f)
            }
        }
        titleCol.addView(TextView(context).apply {
            text = context.getString(R.string.pro_full_title)
            ellipsize = TextUtils.TruncateAt.END
            maxLines = 1
            setTextColor(NeonWavePalette.TextPrimary)
            textSize = 14f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.06f
        })
        titleCol.addView(TextView(context).apply {
            text = context.getString(R.string.pro_full_subtitle)
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(NeonWavePalette.TextSecondary)
            textSize = 10f
            maxLines = 1
        })

        val closeBtn = TextView(context).apply {
            text = context.getString(R.string.pro_close)
            setTextColor(NeonWavePalette.TextPrimary)
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dpInt(context, 10f), dpInt(context, 6f), dpInt(context, 10f), dpInt(context, 6f))
            background = createChipDrawable(context, NeonWavePalette.Magenta, 0.16f, 0.65f, 8f)
        }
        applyPressTilt(closeBtn)
        closeBtn.setOnClickListener { onClose() }

        if (onOpenNeuroBassLab != null) {
            val neuroBtn = TextView(context).apply {
                text = context.getString(R.string.pro_neurobass_open)
                setTextColor(Color.parseColor("#00E5C0"))
                textSize = 9.5f
                typeface = Typeface.MONOSPACE
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dpInt(context, 9f), dpInt(context, 6f), dpInt(context, 9f), dpInt(context, 6f))
                background = createChipDrawable(context, Color.parseColor("#8B5CF6"), 0.24f, 0.72f, 8f)
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dpInt(context, 6f)
                }
            }
            applyPressTilt(neuroBtn)
            neuroBtn.setOnClickListener { onOpenNeuroBassLab.invoke() }
            topBar.addView(titleCol)
            topBar.addView(neuroBtn)
            topBar.addView(closeBtn)
        } else {
            topBar.addView(titleCol)
            topBar.addView(closeBtn)
        }
        addView(topBar)

        warningLamps.layoutParams = LayoutParams(
            LayoutParams.MATCH_PARENT, dpInt(context, 96f)
        ).apply { setMargins(dpInt(context, 14f), dpInt(context, 2f), dpInt(context, 14f), dpInt(context, 4f)) }
        addView(warningLamps)

        // Category Filter Chips
        val filterScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        val filterRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(dpInt(context, 14f), dpInt(context, 4f), dpInt(context, 14f), dpInt(context, 6f))
        }
        for (tab in AnalysisFilterTab.values()) {
            val chip = TextView(context).apply {
                text = context.getString(tab.labelRes)
                textSize = 10f
                typeface = Typeface.MONOSPACE
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dpInt(context, 11f), dpInt(context, 6f), dpInt(context, 11f), dpInt(context, 6f))
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dpInt(context, 7f)
                }
            }
            applyPressTilt(chip)
            chip.setOnClickListener {
                activeFilter = tab
                updateFilterChips()
                applyFilterLayout()
            }
            filterButtons[tab] = chip
            filterRow.addView(chip)
        }
        filterScroll.addView(filterRow)
        addView(filterScroll)
        updateFilterChips()

        // No-Signal Banner
        noSignalBanner = TextView(context).apply {
            text = context.getString(R.string.no_signal_banner)
            setTextColor(NeonWavePalette.TextSecondary)
            textSize = 10.5f
            setPadding(dpInt(context, 12f), dpInt(context, 8f), dpInt(context, 12f), dpInt(context, 8f))
            background = createWellDrawable(context, NeonWavePalette.TrackBg, 10f)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                setMargins(dpInt(context, 14f), dpInt(context, 2f), dpInt(context, 14f), dpInt(context, 6f))
            }
        }
        addView(noSignalBanner)

        // Scrollable Meter Cards Host
        val scroll = ScrollView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
            clipToPadding = false
        }
        cardsHost = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dpInt(context, 14f), dpInt(context, 6f), dpInt(context, 14f), dpInt(context, 120f))
        }
        scroll.addView(cardsHost)
        addView(scroll)

        signalCard.setOnResetUnderrunsListener { viewModel.resetUnderruns() }
        applyFilterLayout()
    }

    private fun updateFilterChips() {
        for ((tab, tv) in filterButtons) {
            val selected = tab == activeFilter
            tv.setTextColor(if (selected) NeonWavePalette.Cyan else NeonWavePalette.TextSecondary)
            tv.background = if (selected) {
                createChipDrawable(context, NeonWavePalette.Cyan, 0.2f, 0.78f, 9f)
            } else {
                createWellDrawable(context, NeonWavePalette.TrackBg, 9f)
            }
        }
    }

    private fun applyFilterLayout() {
        cardsHost.removeAllViews()
        val gap = dpInt(context, 12f)
        val widthDp = resources.configuration.screenWidthDp
        val twoColumns = widthDp >= 680 && activeFilter == AnalysisFilterTab.ALL

        val allCards = listOf(
            AnalysisFilterTab.LOUDNESS to loudnessCard,
            AnalysisFilterTab.DYNAMICS to dynamicsCard,
            AnalysisFilterTab.STEREO to stereoCard,
            AnalysisFilterTab.SPECTRUM to spectrumCard,
            AnalysisFilterTab.SIGNAL to signalCard,
            AnalysisFilterTab.SAFETY to hearingCard
        )

        if (twoColumns) {
            for (pairIdx in 0 until allCards.size step 2) {
                val leftCard = allCards[pairIdx].second
                val rightCard = allCards[pairIdx + 1].second
                (leftCard.parent as? LinearLayout)?.removeView(leftCard)
                (rightCard.parent as? LinearLayout)?.removeView(rightCard)

                val row = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = gap
                    }
                }
                row.addView(leftCard, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = gap })
                row.addView(rightCard, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                cardsHost.addView(row)
            }
        } else {
            for ((tab, card) in allCards) {
                (card.parent as? LinearLayout)?.removeView(card)
                if (activeFilter == AnalysisFilterTab.ALL || activeFilter == tab) {
                    cardsHost.addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = gap
                    })
                }
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ViewCompat.requestApplyInsets(this)
        startCollecting()
    }

    override fun onDetachedFromWindow() {
        stopCollecting()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) startCollecting() else stopCollecting()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) startCollecting() else stopCollecting()
    }

    private fun startCollecting() {
        if (!isAttachedToWindow || visibility != VISIBLE || windowVisibility != VISIBLE) return
        if (!collecting) {
            collecting = true
            viewModel.setUiVisible(true)
        }
        if (collectJob?.isActive != true) {
            collectJob = uiScope.launch {
                viewModel.uiState.collect { state ->
                    render(state)
                }
            }
        }
    }

    private fun stopCollecting() {
        collectJob?.cancel()
        collectJob = null
        if (collecting) {
            collecting = false
            viewModel.setUiVisible(false)
        }
    }

    private fun render(state: ProAnalysisUiState) {
        warningLamps.setPlaying(state.isPlaying)
        warningLamps.updateTruePeakLevels(
            state.truePeakHoldDbTp ?: state.truePeakDbTp ?: -90f,
            state.rmsDbfs ?: -90f,
            (state.peakDbfs ?: -90f) >= -0.1f || (state.truePeakDbTp ?: -90f) > 0f,
            state.hasSignal
        )
        warningLamps.updateBassType(state.bassType, state.bassTypeIndex ?: 0f,
            state.bassType > 0)
        noSignalBanner.visibility = if (state.hasSignal) GONE else VISIBLE
        loudnessCard.render(state)
        dynamicsCard.render(state)
        stereoCard.render(state)
        spectrumCard.render(state)
        signalCard.render(state)
        hearingCard.render(state)
    }
}
