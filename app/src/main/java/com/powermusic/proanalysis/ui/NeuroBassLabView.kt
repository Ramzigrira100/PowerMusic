package com.powermusic.proanalysis.ui

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.SystemClock
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.TextViewCompat
import com.powermusic.R
import com.powermusic.audio.AudioFxEngine
import com.powermusic.proanalysis.model.ProAnalysisUiState
import com.powermusic.proanalysis.theme.applyPressTilt
import com.powermusic.proanalysis.theme.dpInt
import com.powermusic.proanalysis.theme.dpToPx
import com.powermusic.proanalysis.theme.withAlpha
import com.powermusic.proanalysis.viewmodel.ProAnalysisViewModel
import com.powermusic.util.LanguageHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private object NeuroLabColors {
    val DeepBlack = Color.parseColor("#050508")
    val CardSurface = Color.parseColor("#B312121A") // #12121A @ 70% opacity
    val CardSurfaceSolid = Color.parseColor("#12121A")
    val CardBorder = Color.parseColor("#1FFFFFFF")    // #FFFFFF @ 12%
    val Teal = Color.parseColor("#00E5C0")
    val Violet = Color.parseColor("#8B5CF6")
    val SoftPurple = Color.parseColor("#A78BFA")
    val TextPrimary = Color.parseColor("#FFFFFF")
    val TextSecondary = Color.parseColor("#9CA3AF")
    val Warning = Color.parseColor("#FACC15")
    val Danger = Color.parseColor("#F43F5E")
    val WellBg = Color.parseColor("#CC08090F")
}

private data class NeuroSessionLogEntry(
    val timestamp: String,
    val tag: String,
    val message: String,
    val accentColor: Int
)

/**
 * Measure-then-draw guard for canvas labels: shrinks [paint] from [baseSizePx]
 * (floor 68%) and finally ellipsizes so the returned text never exceeds
 * [maxWidthPx]. Every paired left/right canvas label goes through this, which
 * is what stops Audible/Masked (and Arabic equivalents) painting over each
 * other on narrow cards or large font scales.
 */
private fun fitCanvasText(paint: Paint, text: String, maxWidthPx: Float, baseSizePx: Float): String {
    paint.textSize = baseSizePx
    if (maxWidthPx <= 0f) return ""
    val w = paint.measureText(text)
    if (w > maxWidthPx && w > 0f) {
        paint.textSize = baseSizePx * (maxWidthPx / w).coerceIn(0.68f, 1f)
        if (paint.measureText(text) > maxWidthPx) {
            return TextUtils.ellipsize(text, TextPaint(paint), maxWidthPx, TextUtils.TruncateAt.END).toString()
        }
    }
    return text
}

private fun applyNeuroGlassCard(
    view: View,
    glowAccent: Int = NeuroLabColors.Teal,
    cornerDp: Float = 16f,
    borderAlpha: Float = 0.14f
) {
    val density = view.resources.displayMetrics.density
    val topCol = Color.parseColor("#B8151520")
    val botCol = NeuroLabColors.CardSurface
    val gd = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(topCol, botCol)
    ).apply {
        cornerRadius = cornerDp * density
        val strokeColor = if (borderAlpha > 0.25f) {
            withAlpha(glowAccent, borderAlpha)
        } else {
            NeuroLabColors.CardBorder
        }
        setStroke((1f * density).toInt().coerceAtLeast(1), strokeColor)
    }
    view.background = gd
    view.clipToOutline = true
}

/**
 * 2026 Futuristic Scientific Audio Engineering Screen:
 * **NeuroBass Lab — "مخك يسمع" — Psychoacoustic Analysis • Real-time**
 *
 * Pure Android Views + hardware-accelerated Canvas (no retro VU/oscilloscopes).
 */
class NeuroBassLabView(
    context: Context,
    private val viewModel: ProAnalysisViewModel,
    private val onClose: () -> Unit,
    private val onOpenSettings: (() -> Unit)? = null,
    private val onAiOptimized: (() -> Unit)? = null
) : LinearLayout(context) {

    private var collectJob: Job? = null
    // Guards the counted setUiVisible(true/false) pair: attach, visibility
    // and window-visibility callbacks can all fire for one showing, and
    // only the actual transition may touch the ViewModel's client count.
    private var collecting = false
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val clockHandler = Handler(Looper.getMainLooper())
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private var latestState: ProAnalysisUiState = ProAnalysisUiState()
    private val sessionLogs = ArrayList<NeuroSessionLogEntry>()
    private var lastLoggedClipCount = 0
    private var lastLoggedExcursionWarnMs = 0L
    private var lastLoggedFatigueWarnMs = 0L
    private var lastMelCaptionKey = Int.MIN_VALUE

    // Top Bar views
    private val liveDotView: View
    private val liveClockTv: TextView
    private val modeContextTv: TextView

    // Section 1: Mel-Spectrogram
    private val melCanvas: MelSpectrogramCanvasView
    private val melCaptionTv: TextView

    // Section 2: Middle Row
    private val maskingBarCanvas: MaskingBarCanvasView
    private val masking1kDot: View
    private val masking1kTv: TextView
    private val masking3k2Dot: View
    private val masking3k2Tv: TextView
    private val masking5kDot: View
    private val masking5kTv: TextView
    private val binauralRadarCanvas: BinauralSpatialRadarView
    private val spatialFooterTv: TextView

    // Section 3: 2x3 Scientific Metrics Grid
    private val cardLufs: NeuroMetricCardView
    private val cardTruePeak: NeuroMetricCardView
    private val cardDynamicRange: NeuroMetricCardView
    private val cardBassExcursion: NeuroMetricCardView
    private val cardEarFatigue: NeuroMetricCardView
    private val cardMaskingRatio: NeuroMetricCardView

    private val warningLamps = com.powermusic.ui.views.SignalWarningLampsView(context)
    private val scrollContent: LinearLayout

    private val clockRunnable = object : Runnable {
        private var pulseOn = true
        override fun run() {
            liveClockTv.text = context.getString(R.string.neuro_live_fmt, LanguageHelper.isolate(timeFormat.format(Date())))
            pulseOn = !pulseOn
            liveDotView.animate()
                .alpha(if (pulseOn) 1f else 0.3f)
                .scaleX(if (pulseOn) 1.18f else 0.85f)
                .scaleY(if (pulseOn) 1.18f else 0.85f)
                .setDuration(420L)
                .start()
            clockHandler.postDelayed(this, 1000L)
        }
    }

    init {
        orientation = VERTICAL
        setWillNotDraw(false)
        background = NeuroLabAmbientDrawable()

        // Respect system bars cleanly
        ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(sysBars.left, sysBars.top, sysBars.right, sysBars.bottom)
            insets
        }

        appendLog("INIT", context.getString(R.string.neuro_log_init), NeuroLabColors.Teal)

        // ---------------- TOP BAR (60dp + Pill) ----------------
        val topHeaderWrap = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dpInt(context, 14f), dpInt(context, 8f), dpInt(context, 14f), dpInt(context, 6f))
        }

        val topBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dpInt(context, 52f)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }

        // Left: PowerMusic futuristic logo + brand + Arabic NeuroBass badge
        val brandRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        val logoView = PowerMusicLogoMarkView(context).apply {
            layoutParams = LayoutParams(dpInt(context, 30f), dpInt(context, 30f)).apply {
                marginEnd = dpInt(context, 8f)
            }
        }
        val brandTextCol = LinearLayout(context).apply {
            orientation = VERTICAL
        }
        val brandTitle = GradientTitleTextView(
            context = context,
            textStr = "PowerMusic",
            textSizeSp = 19f,
            startColor = NeuroLabColors.TextPrimary,
            endColor = NeuroLabColors.SoftPurple
        )
        val labSubtitle = TextView(context).apply {
            text = context.getString(R.string.neuro_lab_subtitle)
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(NeuroLabColors.Teal)
            textSize = 10.5f
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
            maxLines = 1
        }
        brandTextCol.addView(brandTitle)
        brandTextCol.addView(labSubtitle)
        brandRow.addView(logoView)
        brandRow.addView(brandTextCol)

        // Right: Settings icon, Waveform icon, LIVE • Clock, Close button
        val rightCluster = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.END
        }
        val iconStrip = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val settingsBtn = FrameLayout(context).apply {
            val sz = dpInt(context, 32f)
            layoutParams = LayoutParams(sz, sz).apply { marginEnd = dpInt(context, 6f) }
            background = GradientDrawable().apply {
                setColor(withAlpha(Color.WHITE, 0.06f))
                cornerRadius = dpToPx(context, 10f)
                setStroke(1, NeuroLabColors.CardBorder)
            }
            contentDescription = context.getString(R.string.cd_neurobass_settings)
            isClickable = true
            isFocusable = true
        }
        settingsBtn.addView(SettingsGearIconView(context).apply {
            layoutParams = FrameLayout.LayoutParams(dpInt(context, 17f), dpInt(context, 17f), Gravity.CENTER)
        })
        applyPressTilt(settingsBtn)
        settingsBtn.setOnClickListener { showQuickTargetDialog() }

        val wavePill = FrameLayout(context).apply {
            val sz = dpInt(context, 32f)
            layoutParams = LayoutParams(sz, sz).apply { marginEnd = dpInt(context, 6f) }
            background = GradientDrawable().apply {
                setColor(withAlpha(NeuroLabColors.Violet, 0.14f))
                cornerRadius = dpToPx(context, 10f)
                setStroke(1, withAlpha(NeuroLabColors.Violet, 0.45f))
            }
        }
        wavePill.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_waveform_badge)
            setColorFilter(NeuroLabColors.Teal)
            layoutParams = FrameLayout.LayoutParams(dpInt(context, 16f), dpInt(context, 16f), Gravity.CENTER)
        })

        val closeBtn = TextView(context).apply {
            text = "✕"
            setTextColor(NeuroLabColors.TextPrimary)
            textSize = 12f
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            val sz = dpInt(context, 32f)
            layoutParams = LayoutParams(sz, sz)
            background = GradientDrawable().apply {
                setColor(withAlpha(NeuroLabColors.Danger, 0.14f))
                cornerRadius = dpToPx(context, 10f)
                setStroke(1, withAlpha(NeuroLabColors.Danger, 0.42f))
            }
        }
        applyPressTilt(closeBtn)
        closeBtn.setOnClickListener { onClose() }

        iconStrip.addView(settingsBtn)
        iconStrip.addView(wavePill)
        iconStrip.addView(closeBtn)

        val liveRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dpInt(context, 4f), 0, 0)
        }
        liveDotView = View(context).apply {
            val d = dpInt(context, 7f)
            layoutParams = LayoutParams(d, d).apply { marginEnd = dpInt(context, 5f) }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(NeuroLabColors.Teal)
            }
        }
        liveClockTv = TextView(context).apply {
            text = context.getString(R.string.neuro_live_fmt, LanguageHelper.isolate(timeFormat.format(Date())))
            setTextColor(NeuroLabColors.TextSecondary)
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
        }
        liveRow.addView(liveDotView)
        liveRow.addView(liveClockTv)

        rightCluster.addView(iconStrip)
        rightCluster.addView(liveRow)

        topBar.addView(brandRow)
        topBar.addView(rightCluster)
        topHeaderWrap.addView(topBar)

        // Sub-header strip: Device context + Psychoacoustic Pill
        val pillRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dpInt(context, 6f)
            }
        }
        modeContextTv = TextView(context).apply {
            text = ""
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(NeuroLabColors.TextSecondary)
            textSize = 10.5f
            maxLines = 1
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dpInt(context, 8f)
            }
        }
        val realTimePill = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpInt(context, 10f), dpInt(context, 4.5f), dpInt(context, 10f), dpInt(context, 4.5f))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(withAlpha(NeuroLabColors.Violet, 0.28f), withAlpha(NeuroLabColors.Teal, 0.16f))
            ).apply {
                cornerRadius = dpToPx(context, 20f)
                setStroke(1, withAlpha(NeuroLabColors.Violet, 0.52f))
            }
        }
        realTimePill.addView(TextView(context).apply {
            text = context.getString(R.string.neurobass_pill_label)
            setTextColor(NeuroLabColors.TextPrimary)
            textSize = 10.5f
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
            maxLines = 1
        })
        realTimePill.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_auto_awesome)
            setColorFilter(NeuroLabColors.SoftPurple)
            layoutParams = LayoutParams(dpInt(context, 12f), dpInt(context, 12f)).apply {
                marginStart = dpInt(context, 5f)
            }
        })
        pillRow.addView(modeContextTv)
        pillRow.addView(realTimePill)
        topHeaderWrap.addView(pillRow)
        // Unified آمن/متوسط/خطر lamps (TP dBTP + RMS dBFS), same as all themes
        warningLamps.layoutParams = LayoutParams(
            LayoutParams.MATCH_PARENT, dpInt(context, 96f)
        ).apply { topMargin = dpInt(context, 8f) }
        topHeaderWrap.addView(warningLamps)
        addView(topHeaderWrap)

        // ---------------- SCROLLABLE BODY ----------------
        val scroll = ScrollView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
        }
        scrollContent = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dpInt(context, 14f), dpInt(context, 4f), dpInt(context, 14f), dpInt(context, 12f))
        }

        // ---------------- SECTION 1: MEL-SPECTROGRAM (260dp) ----------------
        val melCard = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dpInt(context, 13f), dpInt(context, 12f), dpInt(context, 13f), dpInt(context, 11f))
            minimumHeight = dpInt(context, 260f)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dpInt(context, 11f)
            }
        }
        applyNeuroGlassCard(melCard, NeuroLabColors.Teal, 16f, 0.22f)

        val melHeader = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dpInt(context, 8f)
            }
        }
        melHeader.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_waveform_badge)
            setColorFilter(NeuroLabColors.Teal)
            layoutParams = LayoutParams(dpInt(context, 15f), dpInt(context, 15f)).apply {
                marginEnd = dpInt(context, 7f)
            }
        })
        melHeader.addView(TextView(context).apply {
            text = context.getString(R.string.neuro_mel_title)
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(NeuroLabColors.TextPrimary)
            textSize = 12f
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.04f
            maxLines = 1
        })
        melCard.addView(melHeader)

        melCanvas = MelSpectrogramCanvasView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dpInt(context, 188f))
        }
        melCard.addView(melCanvas)

        melCaptionTv = TextView(context).apply {
            text = ""
            setTextColor(NeuroLabColors.TextSecondary)
            textSize = 10.5f
            setPadding(0, dpInt(context, 8f), 0, 0)
        }
        melCard.addView(melCaptionTv)
        scrollContent.addView(melCard)

        // ---------------- SECTION 2: MIDDLE ROW (2 CARDS, 185dp) ----------------
        val middleRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dpInt(context, 11f)
            }
        }

        // Left Card: AI PSYCHOACOUSTIC MASKING
        val maskingCard = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dpInt(context, 12f), dpInt(context, 11f), dpInt(context, 12f), dpInt(context, 11f))
            minimumHeight = dpInt(context, 185f)
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dpInt(context, 6f)
            }
        }
        applyNeuroGlassCard(maskingCard, NeuroLabColors.Teal, 16f, 0.2f)

        maskingCard.addView(TextView(context).apply {
            text = context.getString(R.string.masking_title)
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(NeuroLabColors.TextPrimary)
            textSize = 10.5f
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.04f
            maxLines = 1
        })
        maskingCard.addView(TextView(context).apply {
            text = context.getString(R.string.masking_subtitle)
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(NeuroLabColors.TextSecondary)
            textSize = 9f
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(0, dpInt(context, 4f), 0, dpInt(context, 6f))
            maxLines = 1
        })

        maskingBarCanvas = MaskingBarCanvasView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dpInt(context, 60f))
        }
        maskingCard.addView(maskingBarCanvas)

        val row1k = createMaskingRow(maskingRowText("1kHz", true), true)
        masking1kDot = row1k.first
        masking1kTv = row1k.second
        val row3k2 = createMaskingRow(maskingRowText("3.2kHz", false), false)
        masking3k2Dot = row3k2.first
        masking3k2Tv = row3k2.second
        val row5k = createMaskingRow(maskingRowText("5kHz", true), true)
        masking5kDot = row5k.first
        masking5kTv = row5k.second

        maskingCard.addView(row1k.third)
        maskingCard.addView(row3k2.third)
        maskingCard.addView(row5k.third)

        maskingCard.addView(TextView(context).apply {
            text = context.getString(R.string.masking_footer)
            setTextColor(NeuroLabColors.TextSecondary)
            textSize = 9.2f
            setPadding(0, dpInt(context, 6f), 0, 0)
            maxLines = 2
        })

        // Right Card: BINAURAL SPATIAL MAP
        val spatialCard = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dpInt(context, 12f), dpInt(context, 11f), dpInt(context, 12f), dpInt(context, 11f))
            minimumHeight = dpInt(context, 185f)
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dpInt(context, 6f)
            }
        }
        applyNeuroGlassCard(spatialCard, NeuroLabColors.Violet, 16f, 0.22f)

        spatialCard.addView(TextView(context).apply {
            text = context.getString(R.string.neuro_spatial_title)
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(NeuroLabColors.TextPrimary)
            textSize = 10.5f
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.04f
            maxLines = 1
        })

        binauralRadarCanvas = BinauralSpatialRadarView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dpInt(context, 134f)).apply {
                topMargin = dpInt(context, 4f)
            }
        }
        spatialCard.addView(binauralRadarCanvas)

        spatialFooterTv = TextView(context).apply {
            text = ""
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(NeuroLabColors.TextSecondary)
            textSize = 9.8f
            gravity = Gravity.CENTER
            fontFeatureSettings = "tnum"
            setPadding(0, dpInt(context, 4f), 0, 0)
            maxLines = 1
        }
        spatialCard.addView(spatialFooterTv)

        middleRow.addView(maskingCard)
        middleRow.addView(spatialCard)
        scrollContent.addView(middleRow)

        // ---------------- SECTION 3: SCIENTIFIC METRICS (2x3 GRID) ----------------
        val metricsHeader = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dpInt(context, 2f)
                bottomMargin = dpInt(context, 8f)
            }
        }
        metricsHeader.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_insights)
            setColorFilter(NeuroLabColors.Teal)
            layoutParams = LayoutParams(dpInt(context, 15f), dpInt(context, 15f)).apply {
                marginEnd = dpInt(context, 7f)
            }
        })
        metricsHeader.addView(TextView(context).apply {
            text = context.getString(R.string.neuro_metrics_title)
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(NeuroLabColors.TextPrimary)
            textSize = 12f
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.05f
        })
        scrollContent.addView(metricsHeader)

        cardLufs = NeuroMetricCardView(context, context.getString(R.string.metric_lufs), NeuroLabColors.Teal)
        // Instant value here; the lamps above show the HOLD value (named so).
        cardTruePeak = NeuroMetricCardView(context, context.getString(R.string.true_peak_instant), NeuroLabColors.Teal)
        cardDynamicRange = NeuroMetricCardView(context, context.getString(R.string.metric_dynamic_range), NeuroLabColors.SoftPurple)
        cardBassExcursion = NeuroMetricCardView(context, context.getString(R.string.metric_bass_excursion), NeuroLabColors.Teal)
        cardEarFatigue = NeuroMetricCardView(context, context.getString(R.string.metric_ear_fatigue), NeuroLabColors.Teal)
        cardMaskingRatio = NeuroMetricCardView(context, context.getString(R.string.masking_ratio_label), NeuroLabColors.SoftPurple)

        scrollContent.addView(createMetricRow(cardLufs, cardTruePeak))
        scrollContent.addView(createMetricRow(cardDynamicRange, cardBassExcursion))
        scrollContent.addView(createMetricRow(cardEarFatigue, cardMaskingRatio))

        scroll.addView(scrollContent)
        addView(scroll)

        // ---------------- BOTTOM ACTION BAR ----------------
        val actionBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpInt(context, 14f), dpInt(context, 8f), dpInt(context, 14f), dpInt(context, 12f))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(withAlpha(NeuroLabColors.DeepBlack, 0.85f), NeuroLabColors.DeepBlack)
            )
        }

        val btnExport = TextView(context).apply {
            text = context.getString(R.string.neurobass_export_data)
            setTextColor(NeuroLabColors.TextPrimary)
            textSize = 12f
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(dpInt(context, 10f), dpInt(context, 12f), dpInt(context, 10f), dpInt(context, 12f))
            background = createOutlineButtonDrawable()
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dpInt(context, 8f)
            }
        }
        applyPressTilt(btnExport)
        btnExport.setOnClickListener { exportPsychoacousticData() }

        val btnAiOptimize = TextView(context).apply {
            text = context.getString(R.string.neurobass_ai_optimize)
            setTextColor(NeuroLabColors.DeepBlack)
            textSize = 13f
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(dpInt(context, 12f), dpInt(context, 12f), dpInt(context, 12f), dpInt(context, 12f))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(NeuroLabColors.Teal, NeuroLabColors.Violet)
            ).apply {
                cornerRadius = dpToPx(context, 12f)
                setStroke(1, withAlpha(Color.WHITE, 0.25f))
            }
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.32f).apply {
                marginEnd = dpInt(context, 8f)
            }
        }
        applyPressTilt(btnAiOptimize)
        btnAiOptimize.setOnClickListener { runAiOptimize() }

        val btnSessionLog = TextView(context).apply {
            text = context.getString(R.string.neurobass_session_log)
            setTextColor(NeuroLabColors.TextPrimary)
            textSize = 12f
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(dpInt(context, 10f), dpInt(context, 12f), dpInt(context, 10f), dpInt(context, 12f))
            background = createOutlineButtonDrawable()
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        applyPressTilt(btnSessionLog)
        btnSessionLog.setOnClickListener { showSessionLogDialog() }

        actionBar.addView(btnExport)
        actionBar.addView(btnAiOptimize)
        actionBar.addView(btnSessionLog)
        addView(actionBar)

        render(latestState)
    }

    private fun createOutlineButtonDrawable(): GradientDrawable =
        GradientDrawable().apply {
            setColor(withAlpha(NeuroLabColors.CardSurfaceSolid, 0.85f))
            cornerRadius = dpToPx(context, 12f)
            setStroke((1f * resources.displayMetrics.density).toInt().coerceAtLeast(1), NeuroLabColors.CardBorder)
        }

    private fun maskingRowText(freqLabel: String, audible: Boolean?): String {
        val word = when (audible) {
            true -> context.getString(R.string.masking_audible)
            false -> context.getString(R.string.masking_masked)
            null -> "--"
        }
        return context.getString(
            R.string.masking_row_fmt, LanguageHelper.isolate(freqLabel), word
        )
    }

    private fun createMaskingRow(label: String, audible: Boolean): Triple<View, TextView, LinearLayout> {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dpInt(context, 2f), 0, dpInt(context, 2f))
        }
        val dot = View(context).apply {
            val sz = dpInt(context, 6f)
            layoutParams = LayoutParams(sz, sz).apply { marginEnd = dpInt(context, 6f) }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (audible) NeuroLabColors.Teal else NeuroLabColors.SoftPurple)
            }
        }
        val tv = TextView(context).apply {
            text = label
            setTextColor(NeuroLabColors.TextPrimary)
            textSize = 10f
            fontFeatureSettings = "tnum"
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(dot)
        row.addView(tv)
        return Triple(dot, tv, row)
    }

    private fun createMetricRow(left: NeuroMetricCardView, right: NeuroMetricCardView): LinearLayout {
        return LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dpInt(context, 9f)
            }
            addView(left, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dpInt(context, 4.5f)
            })
            addView(right, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dpInt(context, 4.5f)
            })
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ViewCompat.requestApplyInsets(this)
        startLiveUpdates()
    }

    override fun onDetachedFromWindow() {
        stopLiveUpdates()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) startLiveUpdates() else stopLiveUpdates()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) startLiveUpdates() else stopLiveUpdates()
    }

    private fun startLiveUpdates() {
        if (!isAttachedToWindow || visibility != VISIBLE || windowVisibility != VISIBLE) return
        clockHandler.removeCallbacks(clockRunnable)
        clockHandler.post(clockRunnable)
        if (!collecting) {
            collecting = true
            viewModel.setUiVisible(true)
        }
        if (collectJob?.isActive != true) {
            collectJob = uiScope.launch {
                viewModel.uiState.collect { state ->
                    latestState = state
                    render(state)
                }
            }
        }
    }

    private fun stopLiveUpdates() {
        clockHandler.removeCallbacks(clockRunnable)
        liveDotView.animate().cancel()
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
        val fx = AudioFxEngine.getInstance()
        val bassPct = fx.bassBoostPercent
        val volPct = (state.outputVolumeRatio * 100f).roundToInt().coerceIn(0, 100)
        val deviceTag = when (fx.liveHardwareOutputKey) {
            // Codec + channel mode + rate + bits in the UI language, e.g.
            // "AAC • ستيريو • 44.1kHz • 16-bit"; unknown fields are dropped.
            // Actual connected device name when the system exposed it;
            // otherwise generic "Bluetooth". A tuning profile (e.g. an
            // earbuds profile the user may apply) is never shown as if it
            // were the connected device.
            AudioFxEngine.DEVICE_BLUETOOTH -> (state.bluetoothDeviceName?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.bt_bluetooth)) + " • " + LanguageHelper.formatBluetoothBadge(
                context, state.bluetoothCodec, state.bluetoothChannelMode,
                state.bluetoothSampleRateHz, state.bluetoothBitsPerSample
            )
            AudioFxEngine.DEVICE_WIRED -> context.getString(R.string.neuro_device_wired)
            else -> context.getString(R.string.neuro_device_speaker)
        }
        val modeContext = context.getString(
            R.string.neuro_mode_context_fmt, deviceTag, bassPct, volPct
        )
        if (modeContextTv.text?.toString() != modeContext) modeContextTv.text = modeContext

        // 1. Mel-Spectrogram & Equal-Loudness Fletcher-Munson curves
        melCanvas.updateData(state)
        val melCaptionKey = bassPct * 1000 + volPct
        if (melCaptionKey != lastMelCaptionKey) {
            lastMelCaptionKey = melCaptionKey
            melCaptionTv.text = context.getString(
                R.string.neuro_mel_caption_fmt, bassPct, volPct
            )
        }

        // 2. Psychoacoustic Masking + Binaural Map
        val audiblePct = state.audiblePercent?.coerceIn(0f, 100f)
        maskingBarCanvas.updateRatio((audiblePct ?: 0f) / 100f, state.hasSignal && audiblePct != null)
        updateMaskingRow(masking1kDot, masking1kTv, "1kHz", state.masking1kAudible)
        updateMaskingRow(masking3k2Dot, masking3k2Tv, "3.2kHz", state.masking3k2Audible)
        updateMaskingRow(masking5kDot, masking5kTv, "5kHz", state.masking5kAudible)

        binauralRadarCanvas.updateSpatial(
            leftDeg = state.binauralLeftDeg,
            leftKhz = state.binauralLeftKhz,
            rightDeg = state.binauralRightDeg,
            rightKhz = state.binauralRightKhz,
            hasSignal = state.hasSignal
        )
        val sRms = state.spatialRms
        val sWidth = state.spatialWidthDeg
        val spatialFooter = context.getString(
            R.string.neuro_spatial_footer_fmt,
            LanguageHelper.isolate(
                if (state.hasSignal && sRms != null)
                    String.format(Locale.US, "%.2f", sRms) else "--"
            ),
            LanguageHelper.isolate(
                if (state.hasSignal && sWidth != null) sWidth.toString() else "--"
            )
        )
        if (spatialFooterTv.text?.toString() != spatialFooter) spatialFooterTv.text = spatialFooter

        // 3. 2x3 Scientific Metrics Grid
        val hasSig = state.hasSignal
        // Label the value by its actual source: integrated is preferred,
        // but a short-term/momentary fallback must never read "Integrated".
        val lufsSourceRes = when {
            state.integratedLufs != null -> R.string.lufs_integrated
            state.shortTermLufs != null -> R.string.lufs_short_term
            state.momentaryLufs != null -> R.string.lufs_momentary
            else -> null
        }
        val intLufs = state.integratedLufs ?: state.shortTermLufs ?: state.momentaryLufs
        val targetLufsText = if (state.targetLufs.isFinite()) {
            String.format(Locale.US, "%.1f", state.targetLufs)
        } else "--"
        cardLufs.renderMetric(
            numberText = if (hasSig && intLufs != null) String.format(Locale.US, "%.1f", intLufs) else "--",
            unitText = "",
            statusText = if (hasSig && intLufs != null && lufsSourceRes != null) {
                context.getString(lufsSourceRes) + " • " + context.getString(
                    R.string.lufs_norm_target_fmt, LanguageHelper.isolate(targetLufsText)
                )
            } else "--",
            iconKind = MetricIconKind.WAVE,
            accentColor = NeuroLabColors.Teal,
            statusColor = NeuroLabColors.TextSecondary,
            hasSignal = hasSig && intLufs != null
        )

        val tp = state.truePeakDbTp
        // Same zones as SignalWarningLampsView: آمن <= -6, متوسط -6..-1, خطر > -1 dBTP
        val tpSafe = tp == null || tp <= -6.0f
        val tpColor = when {
            !hasSig || tp == null -> NeuroLabColors.TextSecondary
            tp > -1.0f -> NeuroLabColors.Danger
            tp > -6.0f -> NeuroLabColors.Warning
            else -> NeuroLabColors.Teal
        }
        cardTruePeak.renderMetric(
            numberText = if (hasSig && tp != null) String.format(Locale.US, "%.1f", tp) else "--",
            unitText = if (hasSig && tp != null) "dBTP" else "",
            // One language per line (UI language), numbers bidi-isolated.
            statusText = when {
                !hasSig || tp == null -> context.getString(
                    R.string.tp_status_idle_fmt,
                    LanguageHelper.isolate("-6 dBTP"), LanguageHelper.isolate("-1 dBTP")
                )
                tpSafe -> context.getString(
                    R.string.tp_status_safe_fmt, LanguageHelper.isolate("-6 dBTP")
                )
                tp > -1f -> context.getString(
                    R.string.tp_status_danger_fmt, LanguageHelper.isolate("-1 dBTP")
                )
                else -> context.getString(
                    R.string.tp_status_medium_fmt, LanguageHelper.isolate("-6..-1 dBTP")
                )
            },
            iconKind = if (tpSafe) MetricIconKind.CHECK else MetricIconKind.ALERT,
            accentColor = tpColor,
            statusColor = if (tpSafe && hasSig) NeuroLabColors.Teal else tpColor,
            hasSignal = hasSig && tp != null
        )

        val drVal = state.crestFactorDb ?: state.drScore?.toFloat()
        val drGood = drVal == null || drVal >= 7.0f
        cardDynamicRange.renderMetric(
            numberText = if (hasSig && drVal != null) String.format(Locale.US, "%.1f", drVal) else "--",
            unitText = if (hasSig && drVal != null) "dB" else "",
            statusText = context.getString(
                when {
                    !hasSig || drVal == null -> R.string.metric_waiting_pcm
                    drVal >= 8.5f -> R.string.metric_dr_good
                    drVal >= 6.0f -> R.string.metric_dr_moderate
                    else -> R.string.metric_dr_compressed
                }
            ),
            iconKind = MetricIconKind.PULSE,
            accentColor = NeuroLabColors.SoftPurple,
            statusColor = if (drGood) NeuroLabColors.TextSecondary else NeuroLabColors.Warning,
            hasSignal = hasSig && drVal != null
        )

        val exc = state.bassExcursionPercentEst
        val excSafe = exc == null || exc < 78f
        val excColor = when {
            !hasSig || exc == null -> NeuroLabColors.Teal
            exc >= 78f -> NeuroLabColors.Danger
            exc >= 66f -> NeuroLabColors.Warning
            else -> NeuroLabColors.Teal
        }
        cardBassExcursion.renderMetric(
            numberText = if (hasSig && exc != null) String.format(Locale.US, "%.0f", exc) else "--",
            unitText = if (hasSig && exc != null) "% EST" else "",
            statusText = context.getString(
                when {
                    !hasSig || exc == null -> R.string.metric_excursion_idle
                    excSafe -> R.string.metric_excursion_safe
                    else -> R.string.metric_excursion_high
                }
            ),
            iconKind = if (excSafe) MetricIconKind.SHIELD else MetricIconKind.ALERT,
            accentColor = excColor,
            statusColor = if (!excSafe && hasSig) NeuroLabColors.Danger else NeuroLabColors.TextSecondary,
            hasSignal = hasSig && exc != null
        )

        val fatigue = if (hasSig) state.earFatiguePercentEst else null
        val fatigueInt = (fatigue ?: 0f).roundToInt().coerceIn(0, 100)
        val fatigueColor = when {
            fatigueInt >= 70 -> NeuroLabColors.Danger
            fatigueInt >= 30 -> NeuroLabColors.Warning
            else -> NeuroLabColors.Teal
        }
        val riskLabel = context.getString(
            when {
                fatigueInt >= 70 -> R.string.metric_fatigue_high
                fatigueInt >= 30 -> R.string.metric_fatigue_moderate
                else -> R.string.metric_fatigue_low
            }
        )
        cardEarFatigue.renderMetric(
            numberText = if (fatigue != null) "$fatigueInt" else "--",
            unitText = if (fatigue != null) "% EST" else "",
            statusText = if (fatigue != null) context.getString(
                R.string.metric_fatigue_status_fmt, riskLabel, state.sessionMinutes
            ) else context.getString(R.string.metric_fatigue_idle),
            iconKind = MetricIconKind.SHIELD,
            accentColor = fatigueColor,
            statusColor = fatigueColor,
            hasSignal = fatigue != null
        )

        val mRatio = state.maskingRatio
        val mOpt = mRatio == null || mRatio <= 0.40f
        cardMaskingRatio.renderMetric(
            numberText = if (hasSig && mRatio != null) String.format(Locale.US, "%.2f", mRatio) else "--",
            unitText = "",
            statusText = context.getString(
                when {
                    !hasSig || mRatio == null -> R.string.masking_ratio_target
                    mRatio <= 0.36f -> R.string.masking_ratio_optimal
                    mRatio <= 0.55f -> R.string.masking_ratio_mild
                    else -> R.string.masking_ratio_heavy
                }
            ),
            iconKind = MetricIconKind.CHECK,
            accentColor = if (mOpt) NeuroLabColors.SoftPurple else NeuroLabColors.Warning,
            statusColor = if (mOpt) NeuroLabColors.TextSecondary else NeuroLabColors.Warning,
            hasSignal = hasSig && mRatio != null
        )

        // Track notable events into Session Log cleanly without spam
        val now = System.currentTimeMillis()
        if (state.trackClipCount > lastLoggedClipCount) {
            lastLoggedClipCount = state.trackClipCount
            appendLog("PEAK", context.getString(R.string.neuro_log_peak_fmt, lastLoggedClipCount), NeuroLabColors.Danger)
        }
        if (hasSig && exc != null && exc >= 77f && now - lastLoggedExcursionWarnMs > 12_000L) {
            lastLoggedExcursionWarnMs = now
            appendLog(
                "EXCURSION",
                context.getString(R.string.neuro_log_excursion_fmt, exc),
                NeuroLabColors.Warning
            )
        }
        if (hasSig && fatigue != null && fatigueInt >= 70 && now - lastLoggedFatigueWarnMs > 30_000L) {
            lastLoggedFatigueWarnMs = now
            appendLog("FATIGUE", context.getString(R.string.neuro_log_fatigue_fmt, fatigueInt), NeuroLabColors.Danger)
        }
    }

    private fun updateMaskingRow(dot: View, tv: TextView, freqLabel: String, audible: Boolean?) {
        (dot.background as? GradientDrawable)?.setColor(
            if (audible == true) NeuroLabColors.Teal else NeuroLabColors.SoftPurple
        )
        val rowText = maskingRowText(freqLabel, audible)
        if (tv.text?.toString() != rowText) tv.text = rowText
        tv.setTextColor(if (audible == true) NeuroLabColors.TextPrimary else NeuroLabColors.TextSecondary)
    }

    private fun runAiOptimize() {
        val fx = AudioFxEngine.getInstance()
        val dev = fx.liveHardwareOutputKey
        val s = latestState
        val volRatio = s.outputVolumeRatio
        val fatigue = (s.earFatiguePercentEst ?: s.dailyDosePercentEst)
        val excursion = s.bassExcursionPercentEst ?: 0f

        // Compute parameters from output route / excursion EST / volume
        val targetHpf = when {
            dev == AudioFxEngine.DEVICE_SPEAKER -> 58
            excursion >= 70f -> 42
            else -> 32
        }
        val targetBassPct = when {
            dev == AudioFxEngine.DEVICE_SPEAKER -> 82
            volRatio < 0.35f -> 108 // Fletcher-Munson low-volume bass boost
            volRatio > 0.72f || excursion >= 70f -> 88
            else -> 98
        }
        val targetCompRatio = if (excursion >= 66f || (s.truePeakDbTp ?: -2f) > -1.2f) 3.4f else 2.6f
        val targetCompThresh = if (volRatio > 0.65f) -13.0f else -11.0f

        fx.setHpfHz(targetHpf)
        fx.setBassBoostPercent(targetBassPct)
        fx.setCompressorParams(targetCompRatio, targetCompThresh)
        fx.setLimiterCeilingDb(-1.0f)
        fx.setTruePeakGuardMode(
            if (dev == AudioFxEngine.DEVICE_BLUETOOTH) AudioFxEngine.TP_GUARD_BT_CODEC else AudioFxEngine.TP_GUARD_WIRED_HIFI
        )
        fx.setEqualLoudnessEnabled(true)
        fx.setBassMonoMakerEnabled(true)
        fx.setSpectralNotchGuardEnabled(true)
        if (fatigue >= 30f || s.masking3k2Audible == false) {
            fx.setEarFatigueGuardEnabled(true)
            fx.setTrebleClarityDb(if (s.masking3k2Audible == false) 3.8f else 2.5f)
        }

        val summary = String.format(
            Locale.US,
            "BASS %d%% • COMP %.1f:1 @ %.0fdB • HPF %dHz • TP -1.0dBTP",
            targetBassPct,
            targetCompRatio,
            targetCompThresh,
            targetHpf
        )
        appendLog("AI OPTIMIZE", context.getString(R.string.neuro_log_ai_fmt, dev, LanguageHelper.isolate(summary)), NeuroLabColors.Teal)
        onAiOptimized?.invoke()
        Toast.makeText(context, context.getString(R.string.neuro_ai_applied_fmt, LanguageHelper.isolate(summary)), Toast.LENGTH_LONG).show()
    }

    private fun exportPsychoacousticData() {
        val s = latestState
        val fx = AudioFxEngine.getInstance()
        val payload = JSONObject().apply {
            put("screen", "NeuroBass Lab")
            put("exportedAt", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date()))
            put("trackTitle", s.trackTitle ?: "Idle")
            put("outputDevice", fx.liveHardwareOutputKey)
            put("bluetoothCodec", s.bluetoothCodec ?: JSONObject.NULL)
            put("volumePercent", (s.outputVolumeRatio * 100f).roundToInt())
            put("bassBoostPercent", fx.bassBoostPercent)
            put("compressorRatio", fx.compressorRatio)
            put("hpfHz", fx.hpfHz)
            put("integratedLufs", s.integratedLufs ?: JSONObject.NULL)
            put("truePeakDbTp", s.truePeakDbTp ?: JSONObject.NULL)
            put("dynamicRangeCrestDb", s.crestFactorDb ?: JSONObject.NULL)
            put("bassExcursionPercentEst", s.bassExcursionPercentEst ?: JSONObject.NULL)
            put("earFatiguePercent", s.earFatiguePercentEst ?: JSONObject.NULL)
            put("sessionMinutes", s.sessionMinutes)
            put("maskingRatio", s.maskingRatio ?: JSONObject.NULL)
            // EST model values, exported under EST names (not measurements).
            put("spatialRatioEst", s.spatialRms ?: JSONObject.NULL)
            put("spatialWidthDegEst", s.spatialWidthDeg ?: JSONObject.NULL)
            put("binauralLeftDegEst", s.binauralLeftDeg ?: JSONObject.NULL)
            put("binauralRightDegEst", s.binauralRightDeg ?: JSONObject.NULL)
        }.toString(2)

        try {
            val dir = File(context.cacheDir, "shared_neurobass").apply { mkdirs() }
            // Unique timestamped name per export; prune only stale files
            // (older than 1 h) so a previous share target that another app
            // may still be reading is never deleted out from under it.
            val staleBeforeMs = System.currentTimeMillis() - 3_600_000L
            dir.listFiles()?.forEach { old ->
                if (old.isFile && old.name.endsWith(".json") && old.lastModified() < staleBeforeMs) {
                    old.delete()
                }
            }
            val outFile = File(dir, "neurobass_telemetry_${System.currentTimeMillis()}.json")
            outFile.writeText(payload)
            val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", outFile)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "PowerMusic NeuroBass Lab Session Report")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.neurobass_export_data)))
            appendLog("EXPORT", context.getString(R.string.neuro_log_exported_fmt, outFile.name), NeuroLabColors.SoftPurple)
        } catch (_: Throwable) {
            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cb?.setPrimaryClip(ClipData.newPlainText("NeuroBass Telemetry", payload))
            appendLog("EXPORT", context.getString(R.string.neuro_log_copied), NeuroLabColors.SoftPurple)
            Toast.makeText(context, R.string.neuro_export_copied, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showSessionLogDialog() {
        val logBody = if (sessionLogs.isEmpty()) {
            context.getString(R.string.neuro_session_log_empty)
        } else {
            sessionLogs.asReversed().joinToString("\n\n") { entry ->
                "[${entry.timestamp}] ${entry.tag}\n${entry.message}"
            }
        }
        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.neuro_session_log_title)
            .setMessage(logBody)
            .setPositiveButton(R.string.action_ok, null)
            .setNeutralButton(R.string.action_clear) { _, _ ->
                sessionLogs.clear()
                appendLog("LOG", context.getString(R.string.neuro_log_cleared), NeuroLabColors.TextSecondary)
            }
            .show()
    }

    private fun showQuickTargetDialog() {
        val fx = AudioFxEngine.getInstance()
        val items = arrayOf(
            context.getString(R.string.neuro_profile_earbuds),
            context.getString(R.string.neuro_profile_g300),
            context.getString(R.string.neuro_profile_open_settings)
        )
        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.neuro_calibration_title)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        fx.setHpfHz(32)
                        fx.setTruePeakGuardMode(AudioFxEngine.TP_GUARD_BT_CODEC)
                        fx.setEqualLoudnessEnabled(true)
                        fx.setBassMonoMakerEnabled(true)
                        appendLog("PROFILE", context.getString(R.string.neuro_log_profile_earbuds), NeuroLabColors.Teal)
                        onAiOptimized?.invoke()
                        Toast.makeText(context, R.string.neuro_profile_earbuds_active, Toast.LENGTH_SHORT).show()
                    }
                    1 -> {
                        fx.setHpfHz(45)
                        fx.setTruePeakGuardMode(AudioFxEngine.TP_GUARD_AUTO)
                        fx.setStereoWidthPercent(135)
                        fx.setEqualLoudnessEnabled(true)
                        appendLog("PROFILE", context.getString(R.string.neuro_log_profile_g300), NeuroLabColors.SoftPurple)
                        onAiOptimized?.invoke()
                        Toast.makeText(context, R.string.neuro_profile_g300_active, Toast.LENGTH_SHORT).show()
                    }
                    2 -> onOpenSettings?.invoke()
                }
            }
            .setNegativeButton(R.string.action_close, null)
            .show()
    }

    private fun appendLog(tag: String, msg: String, color: Int) {
        if (sessionLogs.size >= 40) sessionLogs.removeAt(0)
        sessionLogs.add(NeuroSessionLogEntry(timeFormat.format(Date()), tag, msg, color))
    }
}

// =================================================================================================
// AMBIENT BACKGROUND DRAWABLE
// =================================================================================================

private class NeuroLabAmbientDrawable : android.graphics.drawable.Drawable() {
    private val bgPaint = Paint().apply { color = NeuroLabColors.DeepBlack }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var cachedW = -1
    private var cachedH = -1
    private var tealGlow: RadialGradient? = null
    private var violetGlow: RadialGradient? = null

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        canvas.drawRect(b, bgPaint)
        if (w <= 0f || h <= 0f) return
        if (cachedW != b.width() || cachedH != b.height() || tealGlow == null || violetGlow == null) {
            cachedW = b.width()
            cachedH = b.height()
            tealGlow = RadialGradient(
                w * 0.18f, h * 0.16f, w * 0.65f,
                intArrayOf(withAlpha(NeuroLabColors.Teal, 0.10f), Color.TRANSPARENT),
                null, Shader.TileMode.CLAMP
            )
            violetGlow = RadialGradient(
                w * 0.85f, h * 0.68f, w * 0.72f,
                intArrayOf(withAlpha(NeuroLabColors.Violet, 0.12f), Color.TRANSPARENT),
                null, Shader.TileMode.CLAMP
            )
        }
        glowPaint.shader = tealGlow
        canvas.drawRect(b, glowPaint)
        glowPaint.shader = violetGlow
        canvas.drawRect(b, glowPaint)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.OPAQUE
}

// =================================================================================================
// CUSTOM HEADER VECTOR LOGOS & GRADIENT TEXT
// =================================================================================================

private class PowerMusicLogoMarkView(context: Context) : View(context) {
    private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val pOuter = Path()
    private val pInner = Path()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val sw = w.toFloat()
        val sh = h.toFloat()
        outerPaint.strokeWidth = sw * 0.10f
        outerPaint.shader = LinearGradient(
            0f, 0f, sw, sh,
            NeuroLabColors.Teal, NeuroLabColors.Violet, Shader.TileMode.CLAMP
        )
        innerPaint.strokeWidth = sw * 0.075f
        innerPaint.color = NeuroLabColors.TextPrimary

        pOuter.reset()
        pOuter.moveTo(sw * 0.24f, sh * 0.84f)
        pOuter.lineTo(sw * 0.24f, sh * 0.18f)
        pOuter.lineTo(sw * 0.64f, sh * 0.18f)
        pOuter.cubicTo(sw * 0.86f, sh * 0.18f, sw * 0.86f, sh * 0.56f, sw * 0.64f, sh * 0.56f)
        pOuter.lineTo(sw * 0.36f, sh * 0.56f)

        pInner.reset()
        pInner.moveTo(sw * 0.38f, sh * 0.78f)
        pInner.lineTo(sw * 0.38f, sh * 0.30f)
        pInner.lineTo(sw * 0.58f, sh * 0.30f)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawPath(pOuter, outerPaint)
        canvas.drawPath(pInner, innerPaint)
    }
}

private class SettingsGearIconView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = NeuroLabColors.TextSecondary
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width * 0.5f
        val cy = height * 0.5f
        val r = min(width, height) * 0.33f
        paint.strokeWidth = dpToPx(context, 1.4f)
        canvas.drawCircle(cx, cy, r * 0.48f, paint)
        canvas.drawCircle(cx, cy, r * 0.92f, paint)
        for (i in 0 until 6) {
            val a = i * (PI / 3.0)
            val x1 = cx + cos(a).toFloat() * (r * 0.92f)
            val y1 = cy + sin(a).toFloat() * (r * 0.92f)
            val x2 = cx + cos(a).toFloat() * (r * 1.28f)
            val y2 = cy + sin(a).toFloat() * (r * 1.28f)
            canvas.drawLine(x1, y1, x2, y2, paint)
        }
    }
}

private class GradientTitleTextView(
    context: Context,
    textStr: String,
    textSizeSp: Float,
    private val startColor: Int,
    private val endColor: Int
) : androidx.appcompat.widget.AppCompatTextView(context) {
    init {
        text = textStr
        textSize = textSizeSp
        setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
        setTextColor(startColor)
        maxLines = 1
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            paint.shader = LinearGradient(
                0f, 0f, w.toFloat(), 0f,
                startColor, endColor, Shader.TileMode.CLAMP
            )
        }
    }
}

// =================================================================================================
// SECTION 1: MEL-SPECTROGRAM + FLETCHER-MUNSON EQUAL-LOUDNESS CURVES
// =================================================================================================

private class MelSpectrogramCanvasView(context: Context) : View(context) {

    private val density = context.resources.displayMetrics.density
    private val wellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NeuroLabColors.WellBg }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = NeuroLabColors.CardBorder
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.8f * density
        color = withAlpha(Color.WHITE, 0.08f)
    }
    private val cellPaint = Paint().apply { style = Paint.Style.FILL }
    private val axisTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = NeuroLabColors.TextSecondary
        textSize = 9f * density
        typeface = Typeface.MONOSPACE
    }
    private val fm40GlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4.5f * density
        strokeCap = Paint.Cap.ROUND
        color = withAlpha(NeuroLabColors.Violet, 0.28f)
    }
    private val fm40Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.0f * density
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#D8B4FE")
    }
    private val fm80GlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4.5f * density
        strokeCap = Paint.Cap.ROUND
        color = withAlpha(NeuroLabColors.Teal, 0.28f)
    }
    private val fm80Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.9f * density
        strokeCap = Paint.Cap.ROUND
        color = NeuroLabColors.Teal
    }
    private val legendBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC0D0E16")
    }
    private val legendTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = NeuroLabColors.TextPrimary
        textSize = 8.8f * density
        typeface = Typeface.SANS_SERIF
    }

    private val rectPlot = RectF()
    private val clipPath = Path()
    private var lastDrawMs = 0L
    private val rectLegend = RectF()
    private val path40 = Path()
    private val path80 = Path()

    private var state: ProAnalysisUiState = ProAnalysisUiState()
    private var animPhase = 0f
    private var smoothVol = 0f // from real volume ratio, no invented default
    private var smoothBass = 0f

    private var lastTickMs = 0L
    private var tickRunning = false

    private val tick16ms = object : Runnable {
        override fun run() {
            tickRunning = false
            if (!isAttachedToWindow || !isShown || windowVisibility != VISIBLE) return
            val now = SystemClock.uptimeMillis()
            val dt = if (lastTickMs == 0L) 0.016f
                else ((now - lastTickMs) / 1000f).coerceIn(0.001f, 0.05f)
            lastTickMs = now
            animPhase += dt * 5.4f
            if (animPhase > 628f) animPhase = 0f
            invalidate()
            tickRunning = true
            postOnAnimation(this)
        }
    }

    private fun startTick() {
        if (tickRunning || !isAttachedToWindow || !isShown || windowVisibility != VISIBLE) return
        lastTickMs = 0L
        tickRunning = true
        postOnAnimation(tick16ms)
    }

    private fun stopTick() {
        tickRunning = false
        removeCallbacks(tick16ms)
    }

    fun updateData(newState: ProAnalysisUiState) {
        this.state = newState
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startTick()
    }

    override fun onDetachedFromWindow() {
        stopTick()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) startTick() else stopTick()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) startTick() else stopTick()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val padLeft = 36f * density
        val padRight = 8f * density
        val padTop = 6f * density
        val padBottom = 18f * density
        rectPlot.set(padLeft, padTop, w - padRight, h - padBottom)
        val pw = rectPlot.width()
        val ph = rectPlot.height()
        if (pw <= 10f || ph <= 10f) return

        canvas.drawRoundRect(rectPlot, 10f * density, 10f * density, wellPaint)

        // Heatmap rendering inside clipped rounded plot
        canvas.save()
        clipPath.reset()
        clipPath.addRoundRect(rectPlot, 10f * density, 10f * density, Path.Direction.CW)
        canvas.clipPath(clipPath)

        val cols = max(16, state.melSpectrogramCols)
        val rowCount = state.melSpectrogramRowCount
        val rowsData = state.melSpectrogramRows
        val timeSlices = 36

        if (rowCount >= 2 && rowsData.size >= rowCount * cols) {
            val sliceW = pw / timeSlices
            val bandH = ph / cols
            for (t in 0 until timeSlices) {
                // oldest on left -> newest on right
                val srcRow = ((timeSlices - 1 - t) * rowCount / timeSlices).coerceIn(0, rowCount - 1)
                val x0 = rectPlot.left + t * sliceW
                for (b in 0 until cols) {
                    val v = rowsData[srcRow * cols + b].coerceIn(0f, 1f)
                    if (v > 0.04f) {
                        // Y Axis: 20kHz top (b = cols - 1) down to 100Hz bottom (b = 0)
                        val yBot = rectPlot.bottom - b * bandH
                        val yTop = yBot - bandH - 0.8f
                        cellPaint.color = melHeatColor(v)
                        canvas.drawRect(x0, yTop, x0 + sliceW + 0.8f, yBot, cellPaint)
                    }
                }
            }
        }
        // No data -> empty plot (grid + reference contours only).
        // Never a procedural standby texture pretending to be spectrum.
        // Subtle scientific grid
        val yLabels = MEL_Y_LABELS
        for (i in 0 until 5) {
            val frac = i / 4f
            val gy = rectPlot.bottom - frac * ph
            if (i in 1..3) canvas.drawLine(rectPlot.left, gy, rectPlot.right, gy, gridPaint)
        }
        val xLabels = MEL_X_LABELS
        for (i in 0 until 6) {
            val gx = rectPlot.left + (i / 5f) * pw
            if (i in 1..4) canvas.drawLine(gx, rectPlot.top, gx, rectPlot.bottom, gridPaint)
        }

        // Fletcher-Munson 40-phon & 80-phon dynamic curves
        val drawNowMs = SystemClock.uptimeMillis()
        val drawDt = if (lastDrawMs == 0L) 0.016f
            else ((drawNowMs - lastDrawMs) / 1000f).coerceIn(0.001f, 0.05f)
        lastDrawMs = drawNowMs
        val volTarget = state.outputVolumeRatio
        val bassTarget = if (state.hasSignal) state.bass20To120Norm else 0f
        smoothVol += (volTarget - smoothVol) *
            (1f - exp(-drawDt * if (volTarget > smoothVol) 40f else 14f))
        smoothBass += (bassTarget - smoothBass) *
            (1f - exp(-drawDt * if (bassTarget > smoothBass) 40f else 14f))
        buildFletcherMunsonPaths(rectPlot)
        canvas.drawPath(path80, fm80GlowPaint)
        canvas.drawPath(path80, fm80Paint)
        canvas.drawPath(path40, fm40GlowPaint)
        canvas.drawPath(path40, fm40Paint)

        // Corner Legend Badge inside spectrogram
        val legW = 166f * density
        val legH = 34f * density
        rectLegend.set(rectPlot.right - legW - 7f * density, rectPlot.top + 7f * density, rectPlot.right - 7f * density, rectPlot.top + 7f * density + legH)
        canvas.drawRoundRect(rectLegend, 8f * density, 8f * density, legendBgPaint)
        canvas.drawRoundRect(rectLegend, 8f * density, 8f * density, borderPaint)

        legendTextPaint.color = NeuroLabColors.TextPrimary
        legendTextPaint.textAlign = Paint.Align.LEFT
        val legendTitle = fitCanvasText(
            legendTextPaint, context.getString(R.string.neuro_fletcher_legend),
            rectLegend.width() - 16f * density, 8.2f * density
        )
        canvas.drawText(legendTitle, rectLegend.left + 8f * density, rectLegend.top + 13f * density, legendTextPaint)
        // Swatches row
        val sy = rectLegend.top + 24f * density
        canvas.drawLine(rectLegend.left + 9f * density, sy - 3f * density, rectLegend.left + 21f * density, sy - 3f * density, fm40Paint)
        legendTextPaint.color = NeuroLabColors.TextSecondary
        canvas.drawText(fitCanvasText(legendTextPaint, context.getString(R.string.neuro_phon_fmt, 40), 48f * density, 8.2f * density), rectLegend.left + 25f * density, sy, legendTextPaint)
        canvas.drawLine(rectLegend.left + 78f * density, sy - 3f * density, rectLegend.left + 90f * density, sy - 3f * density, fm80Paint)
        canvas.drawText(fitCanvasText(legendTextPaint, context.getString(R.string.neuro_phon_fmt, 80), rectLegend.right - rectLegend.left - 100f * density, 8.2f * density), rectLegend.left + 94f * density, sy, legendTextPaint)

        canvas.restore()
        canvas.drawRoundRect(rectPlot, 10f * density, 10f * density, borderPaint)

        // Y-axis Mel labels (bottom 100Hz -> top 20kHz)
        axisTextPaint.textAlign = Paint.Align.RIGHT
        for (i in 0 until 5) {
            val gy = rectPlot.bottom - (i / 4f) * ph
            val yText = (gy + 3f * density).coerceIn(rectPlot.top + 9f * density, rectPlot.bottom - 2f * density)
            canvas.drawText(yLabels[i], rectPlot.left - 4f * density, yText, axisTextPaint)
        }

        // X-axis Time labels (0s .. 10s)
        axisTextPaint.textAlign = Paint.Align.CENTER
        for (i in 0 until 6) {
            val gx = rectPlot.left + (i / 5f) * pw
            val xClamped = gx.coerceIn(rectPlot.left + 10f * density, rectPlot.right - 10f * density)
            canvas.drawText(xLabels[i], xClamped, h - 4f * density, axisTextPaint)
        }
    }

    private fun buildFletcherMunsonPaths(plot: RectF) {
        path40.reset()
        path80.reset()
        val steps = 40
        val volShift = (smoothVol - 0.5f) * 0.14f
        val bassLift = smoothBass * 0.12f

        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val x = plot.left + t * plot.width()

            // 40-phon: steep low-frequency roll-off -> needs strong bass boost at low SPL
            val base40 = (0.12f + 0.56f * (1f - exp(-t * 3.1f)) - 0.06f * sin(t * PI).toFloat() + volShift * 0.6f)
                .coerceIn(0.08f, 0.90f)
            val y40 = plot.bottom - base40 * plot.height()
            if (i == 0) path40.moveTo(x, y40) else path40.lineTo(x, y40)

            // 80-phon: flatter equal-loudness contour + bass prominence notch around 2-4kHz
            val dip3k = -0.07f * exp(-((t - 0.62f) * (t - 0.62f)) / 0.025f)
            val base80 = (0.36f + 0.44f * (1f - exp(-t * 4.4f)) + dip3k + bassLift * (1f - t) + volShift)
                .coerceIn(0.14f, 0.94f)
            val y80 = plot.bottom - base80 * plot.height()
            if (i == 0) path80.moveTo(x, y80) else path80.lineTo(x, y80)
        }
    }

    private fun melHeatColor(v: Float): Int =
        MEL_HEAT_LUT[(v.coerceIn(0f, 1f) * (MEL_HEAT_LUT.size - 1)).toInt()]

    private companion object {
        val MEL_Y_LABELS = arrayOf("100Hz", "500Hz", "2kHz", "8kHz", "20kHz")
        val MEL_X_LABELS = arrayOf("0s", "2s", "4s", "6s", "8s", "10s")
        val MEL_HEAT_LUT = IntArray(64) { i ->
            val x = i / 63f
            when {
                x < 0.35f -> lerpHeat(0x180A1226, 0xB05B21B6.toInt(), x / 0.35f)
                x < 0.68f -> lerpHeat(0xB05B21B6.toInt(), 0xD800B8A9.toInt(), (x - 0.35f) / 0.33f)
                else -> lerpHeat(0xD800B8A9.toInt(), 0xFF6EE7D8.toInt(), (x - 0.68f) / 0.32f)
            }
        }

        fun lerpHeat(c0: Int, c1: Int, t: Float): Int {
            val k = t.coerceIn(0f, 1f)
            val a = (Color.alpha(c0) + (Color.alpha(c1) - Color.alpha(c0)) * k).toInt()
            val r = (Color.red(c0) + (Color.red(c1) - Color.red(c0)) * k).toInt()
            val g = (Color.green(c0) + (Color.green(c1) - Color.green(c0)) * k).toInt()
            val b = (Color.blue(c0) + (Color.blue(c1) - Color.blue(c0)) * k).toInt()
            return Color.argb(a, r, g, b)
        }
    }

}

// =================================================================================================
// SECTION 2A: AUDIBLE vs MASKED FREQUENCIES BAR
// =================================================================================================

private class MaskingBarCanvasView(context: Context) : View(context) {
    private val density = context.resources.displayMetrics.density
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NeuroLabColors.WellBg }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = NeuroLabColors.CardBorder
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hatchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = withAlpha(Color.WHITE, 0.14f)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.5f * density
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private val rectBar = RectF()
    private var audibleShader: LinearGradient? = null
    private var maskedShader: LinearGradient? = null
    private var shaderSplitX = -1f
    private var shaderW = -1f
    private val clipPath = Path()
    private var audibleFraction = 0f // null/no-signal until masking measured
    private var hasSignal = false

    fun updateRatio(fraction: Float, hasSignal: Boolean) {
        val clamped = fraction.coerceIn(0f, 1f) // exact measured fraction, no invented floor/ceiling
        if (kotlin.math.abs(clamped - audibleFraction) > 0.01f || this.hasSignal != hasSignal) {
            audibleFraction = clamped
            this.hasSignal = hasSignal
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val barTop = 4f * density
        val barBot = h - 22f * density
        rectBar.set(0f, barTop, w, barBot)

        canvas.drawRoundRect(rectBar, 8f * density, 8f * density, bgPaint)

        canvas.save()
        clipPath.reset()
        clipPath.addRoundRect(rectBar, 8f * density, 8f * density, Path.Direction.CW)
        canvas.clipPath(clipPath)

        val splitX = w * audibleFraction

        if (audibleShader == null || maskedShader == null ||
            kotlin.math.abs(splitX - shaderSplitX) > 1f || w != shaderW
        ) {
            shaderSplitX = splitX
            shaderW = w
            audibleShader = LinearGradient(
                0f, 0f, splitX.coerceAtLeast(1f), 0f,
                withAlpha(NeuroLabColors.Teal, 0.35f),
                withAlpha(NeuroLabColors.Teal, 0.95f),
                Shader.TileMode.CLAMP
            )
            maskedShader = LinearGradient(
                splitX, 0f, w, 0f,
                withAlpha(NeuroLabColors.Violet, 0.72f),
                withAlpha(NeuroLabColors.Violet, 0.32f),
                Shader.TileMode.CLAMP
            )
        }
        // Audible region (Teal vertical bars gradient)
        barPaint.shader = audibleShader
        canvas.drawRect(0f, barTop, splitX, barBot, barPaint)

        // Masked region (Violet + subtle diagonal hatch)
        barPaint.shader = maskedShader
        canvas.drawRect(splitX, barTop, w, barBot, barPaint)
        barPaint.shader = null

        var hx = splitX - 16f * density
        val step = 7f * density
        while (hx < w + 20f * density) {
            canvas.drawLine(hx, barBot, hx + 16f * density, barTop, hatchPaint)
            hx += step
        }

        // Crisp vertical spectral grid ticks
        var sx = 8f * density
        while (sx < w) {
            canvas.drawLine(sx, barTop, sx, barBot, hatchPaint)
            sx += 11f * density
        }
        canvas.restore()

        canvas.drawRoundRect(rectBar, 8f * density, 8f * density, borderPaint)

        // Bottom caption tags: Audible (Teal) | Masked (Violet). Each caption
        // is measured into its own half (minus a centre gap) and shrunk /
        // ellipsized by fitCanvasText, so the two can never overlap however
        // long the localized words are. No percentage is invented while idle.
        val captionHalf = w * 0.5f - 8f * density
        val audibleText = if (hasSignal) {
            context.getString(R.string.masking_audible_pct_fmt, (audibleFraction * 100f).roundToInt())
        } else {
            context.getString(R.string.masking_audible) + " --"
        }
        val maskedText = if (hasSignal) {
            context.getString(R.string.masking_masked_pct_fmt, ((1f - audibleFraction) * 100f).roundToInt())
        } else {
            context.getString(R.string.masking_masked) + " --"
        }
        labelPaint.textAlign = Paint.Align.LEFT
        labelPaint.color = NeuroLabColors.Teal
        canvas.drawText(
            fitCanvasText(labelPaint, audibleText, captionHalf, 9.5f * density),
            2f * density, h - 5f * density, labelPaint
        )
        labelPaint.textAlign = Paint.Align.RIGHT
        labelPaint.color = NeuroLabColors.SoftPurple
        canvas.drawText(
            fitCanvasText(labelPaint, maskedText, captionHalf, 9.5f * density),
            w - 2f * density, h - 5f * density, labelPaint
        )
    }
}

// =================================================================================================
// SECTION 2B: BINAURAL SPATIAL MAP (HEAD SILHOUETTE + RADAR + L/R AZIMUTH DOTS)
// =================================================================================================

private class BinauralSpatialRadarView(context: Context) : View(context) {
    private val density = context.resources.displayMetrics.density

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = withAlpha(NeuroLabColors.SoftPurple, 0.24f)
    }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.8f * density
        pathEffect = DashPathEffect(floatArrayOf(4f * density, 4f * density), 0f)
        color = withAlpha(Color.WHITE, 0.12f)
    }
    private val headFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val headStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.3f * density
        color = withAlpha(NeuroLabColors.SoftPurple, 0.55f)
    }
    private val dotGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shaderMatrix = Matrix()
    private var headShader: RadialGradient? = null
    private var headShaderW = -1
    private var headShaderH = -1
    private val tealDotShader = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(withAlpha(NeuroLabColors.Teal, 0.75f), Color.TRANSPARENT),
        null, Shader.TileMode.CLAMP
    )
    private val tealDotIdleShader = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(withAlpha(NeuroLabColors.Teal, 0.4f), Color.TRANSPARENT),
        null, Shader.TileMode.CLAMP
    )
    private val purpleDotShader = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(withAlpha(NeuroLabColors.SoftPurple, 0.75f), Color.TRANSPARENT),
        null, Shader.TileMode.CLAMP
    )
    private val purpleDotIdleShader = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(withAlpha(NeuroLabColors.SoftPurple, 0.4f), Color.TRANSPARENT),
        null, Shader.TileMode.CLAMP
    )
    private var cachedLeftKhzTenths = Int.MIN_VALUE
    private var cachedLeftKhzText = ""
    private var cachedRightKhzTenths = Int.MIN_VALUE
    private var cachedRightKhzText = ""
    private val dotCorePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.2f * density
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private var leftDeg: Int? = null
    private var leftKhz: Float? = null
    private var rightDeg: Int? = null
    private var rightKhz: Float? = null
    private var hasSignal = false

    fun updateSpatial(leftDeg: Int?, leftKhz: Float?, rightDeg: Int?, rightKhz: Float?, hasSignal: Boolean) {
        this.leftDeg = leftDeg
        this.leftKhz = leftKhz
        this.rightDeg = rightDeg
        this.rightKhz = rightKhz
        this.hasSignal = hasSignal
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = w * 0.5f
        val cy = h * 0.54f
        val maxR = min(w * 0.39f, h * 0.43f)

        // Concentric radar rings
        canvas.drawCircle(cx, cy, maxR, ringPaint)
        canvas.drawCircle(cx, cy, maxR * 0.68f, ringPaint)
        canvas.drawCircle(cx, cy, maxR * 0.36f, ringPaint)
        canvas.drawLine(cx - maxR * 1.05f, cy, cx + maxR * 1.05f, cy, crossPaint)
        canvas.drawLine(cx, cy - maxR * 1.05f, cx, cy + maxR * 1.05f, crossPaint)

        // Futuristic stylized head & ears silhouette (top/front acoustic hologram)
        val headRx = maxR * 0.44f
        val headRy = maxR * 0.54f
        if (headShader == null || headShaderW != width || headShaderH != height) {
            headShaderW = width
            headShaderH = height
            headShader = RadialGradient(
                cx, cy - headRy * 0.1f, headRy * 1.1f,
                intArrayOf(withAlpha(NeuroLabColors.Violet, 0.24f), withAlpha(NeuroLabColors.Teal, 0.08f)),
                null, Shader.TileMode.CLAMP
            )
        }
        headFillPaint.shader = headShader
        canvas.drawOval(cx - headRx, cy - headRy, cx + headRx, cy + headRy, headFillPaint)
        canvas.drawOval(cx - headRx, cy - headRy, cx + headRx, cy + headRy, headStrokePaint)

        // Stylized left & right ears
        val earW = headRx * 0.28f
        val earH = headRy * 0.42f
        canvas.drawOval(cx - headRx - earW * 0.7f, cy - earH * 0.5f, cx - headRx + earW * 0.3f, cy + earH * 0.5f, headStrokePaint)
        canvas.drawOval(cx + headRx - earW * 0.3f, cy - earH * 0.5f, cx + headRx + earW * 0.7f, cy + earH * 0.5f, headStrokePaint)

        // Dots/labels only from measured model values; null = no signal, draw nothing invented.
        val lDeg = leftDeg
        if (hasSignal && lDeg != null) {
            val lRad = ((-90f + lDeg) * PI / 180.0).toFloat()
            drawSpatialDot(canvas, cx + cos(lRad) * (maxR * 0.80f), cy + sin(lRad) * (maxR * 0.80f),
                NeuroLabColors.Teal, tealDotShader)
        }
        val rDeg = rightDeg
        if (hasSignal && rDeg != null) {
            val rRad = ((20f + rDeg * 0.75f) * PI / 180.0).toFloat()
            drawSpatialDot(canvas, cx + cos(rRad) * (maxR * 0.82f), cy + sin(rRad) * (maxR * 0.82f),
                NeuroLabColors.SoftPurple, purpleDotShader)
        }

        // Crisp floating callouts (EST model angles)
        tagPaint.textAlign = Paint.Align.LEFT
        tagPaint.color = NeuroLabColors.Teal
        canvas.drawText(fitCanvasText(tagPaint, if (hasSignal && lDeg != null) "L $lDeg° EST" else "L --°", w * 0.48f, 9.2f * density), 2f * density, 14f * density, tagPaint)
        tagPaint.color = NeuroLabColors.TextSecondary
        val leftTenths = ((leftKhz ?: 0f) * 10f).roundToInt()
        if (leftTenths != cachedLeftKhzTenths) {
            cachedLeftKhzTenths = leftTenths
            cachedLeftKhzText = String.format(Locale.US, "%.1fkHz", leftTenths / 10f)
        }
        canvas.drawText(fitCanvasText(tagPaint, cachedLeftKhzText, w * 0.48f, 9.2f * density), 2f * density, 25f * density, tagPaint)

        tagPaint.textAlign = Paint.Align.RIGHT
        tagPaint.color = NeuroLabColors.SoftPurple
        canvas.drawText(fitCanvasText(tagPaint, if (hasSignal && rDeg != null) "R +$rDeg° EST" else "R --°", w * 0.48f, 9.2f * density), w - 2f * density, h - 15f * density, tagPaint)
        tagPaint.color = NeuroLabColors.TextSecondary
        val rightTenths = ((rightKhz ?: 0f) * 10f).roundToInt()
        if (rightTenths != cachedRightKhzTenths) {
            cachedRightKhzTenths = rightTenths
            cachedRightKhzText = String.format(Locale.US, "%.1fkHz", rightTenths / 10f)
        }
        canvas.drawText(fitCanvasText(tagPaint, cachedRightKhzText, w * 0.48f, 9.2f * density), w - 2f * density, h - 4f * density, tagPaint)
    }

    private fun drawSpatialDot(canvas: Canvas, x: Float, y: Float, color: Int, glowShader: RadialGradient) {
        val glowR = 12f * density
        shaderMatrix.reset()
        shaderMatrix.setScale(glowR, glowR)
        shaderMatrix.postTranslate(x, y)
        glowShader.setLocalMatrix(shaderMatrix)
        dotGlowPaint.shader = glowShader
        canvas.drawCircle(x, y, glowR, dotGlowPaint)
        dotCorePaint.color = color
        canvas.drawCircle(x, y, 4.2f * density, dotCorePaint)
        dotCorePaint.color = Color.WHITE
        canvas.drawCircle(x, y, 1.6f * density, dotCorePaint)
    }
}

// =================================================================================================
// SECTION 3: SCIENTIFIC METRICS GRID CARD (165x110dp style)
// =================================================================================================

private enum class MetricIconKind { WAVE, CHECK, ALERT, PULSE, SHIELD }

private class MetricStatusIconView(context: Context) : View(context) {
    private var kind = MetricIconKind.CHECK
    private var iconColor = NeuroLabColors.Teal
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    fun setState(kind: MetricIconKind, color: Int) {
        if (this.kind == kind && this.iconColor == color) return
        this.kind = kind
        this.iconColor = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        paint.color = iconColor
        paint.strokeWidth = dpToPx(context, 1.45f)
        path.reset()

        when (kind) {
            MetricIconKind.CHECK -> {
                path.moveTo(w * 0.18f, h * 0.54f)
                path.lineTo(w * 0.42f, h * 0.78f)
                path.lineTo(w * 0.84f, h * 0.24f)
                canvas.drawPath(path, paint)
            }
            MetricIconKind.ALERT -> {
                path.moveTo(w * 0.5f, h * 0.14f)
                path.lineTo(w * 0.88f, h * 0.84f)
                path.lineTo(w * 0.12f, h * 0.84f)
                path.close()
                canvas.drawPath(path, paint)
                canvas.drawLine(w * 0.5f, h * 0.40f, w * 0.5f, h * 0.62f, paint)
            }
            MetricIconKind.SHIELD -> {
                path.moveTo(w * 0.5f, h * 0.12f)
                path.lineTo(w * 0.84f, h * 0.26f)
                path.lineTo(w * 0.78f, h * 0.64f)
                path.lineTo(w * 0.5f, h * 0.88f)
                path.lineTo(w * 0.22f, h * 0.64f)
                path.lineTo(w * 0.16f, h * 0.26f)
                path.close()
                canvas.drawPath(path, paint)
            }
            MetricIconKind.PULSE -> {
                path.moveTo(w * 0.1f, h * 0.56f)
                path.lineTo(w * 0.32f, h * 0.56f)
                path.lineTo(w * 0.46f, h * 0.22f)
                path.lineTo(w * 0.60f, h * 0.80f)
                path.lineTo(w * 0.74f, h * 0.48f)
                path.lineTo(w * 0.90f, h * 0.48f)
                canvas.drawPath(path, paint)
            }
            MetricIconKind.WAVE -> {
                canvas.drawLine(w * 0.22f, h * 0.65f, w * 0.22f, h * 0.35f, paint)
                canvas.drawLine(w * 0.50f, h * 0.82f, w * 0.50f, h * 0.18f, paint)
                canvas.drawLine(w * 0.78f, h * 0.68f, w * 0.78f, h * 0.32f, paint)
            }
        }
    }
}

private class NeuroMetricCardView(
    context: Context,
    label: String,
    accentColor: Int
) : LinearLayout(context) {

    private val labelTv: TextView
    private val valueTv: TextView
    private val unitTv: TextView
    private val statusIcon: MetricStatusIconView
    private val statusTv: TextView
    private var currentBorderAccent = accentColor
    private var lastNumberText: String? = null
    private var lastUnitText: String? = null
    private var lastStatusText: String? = null
    private var lastValueShaderKey: String? = null

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        minimumHeight = dpInt(context, 110f)
        setPadding(dpInt(context, 10f), dpInt(context, 11f), dpInt(context, 10f), dpInt(context, 10f))
        applyNeuroGlassCard(this, accentColor, 16f, 0.22f)
        applyPressTilt(this)

        labelTv = TextView(context).apply {
            text = label
            setTextColor(NeuroLabColors.TextSecondary)
            textSize = 10.5f
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.05f
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            // Long localized titles (e.g. "القمة الحقيقية • لحظي") shrink
            // instead of spilling over the neighbouring card.
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                this, 8, 11, 1, TypedValue.COMPLEX_UNIT_SP
            )
        }
        addView(labelTv)

        val numberRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
            // Full card width: the value gets a measured box to fit into
            // instead of wrap-content re-measuring around changing digits.
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
            setPadding(0, dpInt(context, 4f), 0, dpInt(context, 4f))
        }
        valueTv = TextView(context).apply {
            text = "--"
            setTextColor(NeuroLabColors.TextPrimary)
            textSize = 31f
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
            fontFeatureSettings = "tnum"
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            gravity = Gravity.RIGHT or Gravity.BOTTOM
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                this, 17, 31, 1, TypedValue.COMPLEX_UNIT_SP
            )
        }
        unitTv = TextView(context).apply {
            text = ""
            setTextColor(NeuroLabColors.TextSecondary)
            textSize = 13f
            setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(dpInt(context, 3f), 0, 0, dpInt(context, 5f))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
        }
        numberRow.addView(valueTv)
        numberRow.addView(unitTv)
        addView(numberRow)

        val statusRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        statusIcon = MetricStatusIconView(context).apply {
            val sz = dpInt(context, 12f)
            layoutParams = LayoutParams(sz, sz).apply { marginEnd = dpInt(context, 4f) }
        }
        statusTv = TextView(context).apply {
            text = "--"
            setTextColor(NeuroLabColors.TextSecondary)
            textSize = 10f
            setTypeface(Typeface.SANS_SERIF, Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                this, 8, 10, 1, TypedValue.COMPLEX_UNIT_SP
            )
        }
        statusRow.addView(statusIcon)
        statusRow.addView(statusTv)
        addView(statusRow)
    }

    fun renderMetric(
        numberText: String,
        unitText: String,
        statusText: String,
        iconKind: MetricIconKind,
        accentColor: Int,
        statusColor: Int,
        hasSignal: Boolean
    ) {
        if (accentColor != currentBorderAccent) {
            currentBorderAccent = accentColor
            applyNeuroGlassCard(this, accentColor, 16f, 0.28f)
        }
        if (lastNumberText != numberText) {
            lastNumberText = numberText
            // Drop the gradient shader BEFORE swapping text and force a fresh
            // measure/draw: with wrap-content + shader the old glyphs could
            // stay painted under the new LUFS digits (ghost overlap).
            valueTv.paint.shader = null
            lastValueShaderKey = null
            valueTv.text = LanguageHelper.isolate(numberText)
            valueTv.requestLayout()
            valueTv.invalidate()
        }
        valueTv.setTextColor(if (hasSignal) NeuroLabColors.TextPrimary else NeuroLabColors.TextSecondary)
        val shaderKey = if (hasSignal) "$numberText|$accentColor|${valueTv.width}" else null
        if (shaderKey != lastValueShaderKey) {
            lastValueShaderKey = shaderKey
            if (hasSignal) {
                val textW = max(valueTv.width.toFloat(), valueTv.paint.measureText(numberText)).coerceAtLeast(48f)
                valueTv.paint.shader = LinearGradient(
                    0f, 0f, textW, 0f,
                    NeuroLabColors.TextPrimary, accentColor, Shader.TileMode.CLAMP
                )
            } else {
                valueTv.paint.shader = null
            }
        }

        if (lastUnitText != unitText) {
            lastUnitText = unitText
            unitTv.text = LanguageHelper.isolate(unitText)
            unitTv.visibility = if (unitText.isEmpty()) GONE else VISIBLE
            unitTv.requestLayout()
        }
        unitTv.setTextColor(if (hasSignal) accentColor else NeuroLabColors.TextSecondary)

        statusIcon.setState(iconKind, statusColor)
        if (lastStatusText != statusText) {
            lastStatusText = statusText
            statusTv.text = statusText
            statusTv.requestLayout()
            statusTv.invalidate()
        }
        statusTv.setTextColor(statusColor)
    }
}
