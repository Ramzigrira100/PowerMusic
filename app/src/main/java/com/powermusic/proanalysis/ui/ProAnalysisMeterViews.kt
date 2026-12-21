package com.powermusic.proanalysis.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.powermusic.R
import com.powermusic.proanalysis.model.LoudnessTargetStatus
import com.powermusic.proanalysis.model.MeterHealthState
import com.powermusic.proanalysis.model.ProAnalysisUiState
import com.powermusic.proanalysis.theme.MeterCardFrame
import com.powermusic.proanalysis.theme.NeonRotaryDialDrawer
import com.powermusic.proanalysis.theme.NeonWavePalette
import com.powermusic.proanalysis.theme.applyPressTilt
import com.powermusic.proanalysis.theme.createChipDrawable
import com.powermusic.proanalysis.theme.createWellDrawable
import com.powermusic.proanalysis.theme.dpInt
import com.powermusic.proanalysis.theme.dpToPx
import com.powermusic.proanalysis.theme.formatNullableFloat
import com.powermusic.proanalysis.theme.formatNullableInt
import com.powermusic.proanalysis.theme.toColorInt
import com.powermusic.proanalysis.theme.withAlpha
import com.powermusic.util.LanguageHelper
import java.util.Locale
import kotlin.math.min

/**
 * Measure-then-draw for canvas label/value rows: the value is fitted into at
 * most 58% of the row, the label into what remains (shrink to 68%, then
 * ellipsize). Paired texts therefore never paint over each other, in either
 * language or at large font scales.
 */
private fun fitMeterText(paint: Paint, text: String, maxWidthPx: Float, baseSizePx: Float): String {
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

private fun drawLabelValue(
    canvas: Canvas, left: Float, right: Float, y: Float, density: Float,
    labelPaint: Paint, label: String, valuePaint: Paint, value: String
) {
    val gap = 8f * density
    val rowW = (right - left).coerceAtLeast(0f)
    val base = 9.5f * density
    val fittedValue = fitMeterText(
        valuePaint, LanguageHelper.isolate(value), rowW * 0.58f, base
    )
    val valueW = valuePaint.measureText(fittedValue)
    val fittedLabel = fitMeterText(
        labelPaint, label, (rowW - valueW - gap).coerceAtLeast(0f), base
    )
    labelPaint.textAlign = Paint.Align.LEFT
    canvas.drawText(fittedLabel, left, y, labelPaint)
    valuePaint.textAlign = Paint.Align.RIGHT
    canvas.drawText(fittedValue, right, y, valuePaint)
}

private fun lufsToNorm(lufs: Float?): Float {
    if (lufs == null || !java.lang.Float.isFinite(lufs)) return 0f
    return ((lufs + 48f) / 48f).coerceIn(0f, 1f)
}

private fun dbfsToNorm(db: Float?): Float {
    if (db == null || !java.lang.Float.isFinite(db)) return 0f
    return ((db + 48f) / 48f).coerceIn(0f, 1f)
}

private class MetricTileView(
    context: Context,
    title: String,
    private val accentColor: Int,
    private val isEstimate: Boolean = false
) : LinearLayout(context) {

    private val titleView: TextView
    private val valueView: TextView

    init {
        orientation = VERTICAL
        val padH = dpInt(context, 9f)
        val padV = dpInt(context, 7f)
        setPadding(padH, padV, padH, padV)
        background = createWellDrawable(context, withAlpha(accentColor, 0.28f), 10f)

        val headerRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleView = TextView(context).apply {
            text = title
            setTextColor(NeonWavePalette.TextSecondary)
            textSize = 8.5f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        headerRow.addView(titleView)

        if (isEstimate) {
            val estTv = TextView(context).apply {
                text = context.getString(R.string.pro_est)
                setTextColor(NeonWavePalette.Amber)
                textSize = 7.5f
                typeface = Typeface.MONOSPACE
                setTypeface(typeface, Typeface.BOLD)
            }
            headerRow.addView(estTv)
        }
        addView(headerRow)

        valueView = TextView(context).apply {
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
        addView(valueView)
    }

    private var lastValue: String? = null

    fun setValue(value: String, hasSignal: Boolean, overrideColor: Int = accentColor) {
        if (lastValue != value) {
            lastValue = value
            valueView.text = LanguageHelper.isolate(value)
            valueView.requestLayout()
            valueView.invalidate()
        }
        valueView.setTextColor(if (hasSignal && value != "--") overrideColor else NeonWavePalette.TextMuted)
    }
}

// =================================================================================================
// 1) LOUDNESS CARD (BS.1770 LUFS, -14 Target, 4x True Peak dBTP, Clip Counter, History Curve)
// =================================================================================================

class LoudnessCardView(context: Context) : LinearLayout(context) {
    private val cardFrame = MeterCardFrame(
        context = context,
        title = context.getString(R.string.meter_loudness_title),
        subtitle = context.getString(R.string.meter_loudness_subtitle),
        accentColor = NeonWavePalette.Cyan
    )
    private val canvasView = LoudnessCanvasView(context)

    init {
        orientation = VERTICAL
        cardFrame.setMeterContent(canvasView)
        addView(cardFrame, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun render(state: ProAnalysisUiState) {
        val statusText = when (state.loudnessTargetStatus) {
            LoudnessTargetStatus.UNDER -> context.getString(
                R.string.loudness_under_fmt, LanguageHelper.isolate("-14")
            )
            LoudnessTargetStatus.ON_TARGET -> context.getString(R.string.loudness_on_target)
            LoudnessTargetStatus.OVER -> context.getString(
                R.string.loudness_over_fmt, LanguageHelper.isolate("-14")
            )
            LoudnessTargetStatus.NO_SIGNAL -> null
        }
        val statusColor = when (state.loudnessTargetStatus) {
            LoudnessTargetStatus.UNDER -> NeonWavePalette.Cyan
            LoudnessTargetStatus.ON_TARGET -> NeonWavePalette.Green
            LoudnessTargetStatus.OVER -> NeonWavePalette.Amber
            LoudnessTargetStatus.NO_SIGNAL -> NeonWavePalette.TextMuted
        }
        val readout = context.getString(
            R.string.readout_int_tp_fmt,
            LanguageHelper.isolate(
                if (state.hasSignal) formatNullableFloat(state.integratedLufs, 1, " LUFS") else "-- LUFS"
            ),
            LanguageHelper.isolate(
                if (state.hasSignal) formatNullableFloat(state.truePeakDbTp, 1, " dBTP") else "-- dBTP"
            )
        )
        cardFrame.updateHeader(readout, state.loudnessHealth, NeonWavePalette.Cyan, statusText, statusColor)
        canvasView.updateState(state)
    }
}

private class LoudnessCanvasView(context: Context) : View(context) {
    private val dialDrawer = NeonRotaryDialDrawer(context)
    private var state = ProAnalysisUiState()

    private val density = context.resources.displayMetrics.density
    private val wellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NeonWavePalette.WellNavy }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = NeonWavePalette.GridLine
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NeonWavePalette.TrackBg }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        pathEffect = DashPathEffect(floatArrayOf(6f * density, 5f * density), 0f)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = NeonWavePalette.TextSecondary
        textSize = 9.5f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val monoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.5f * density
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textAlign = Paint.Align.RIGHT
    }

    private val curvePath = Path()
    private val areaPath = Path()
    private val rect = RectF()
    private var historyFillShader: LinearGradient? = null
    private var cachedDeltaTenths = Int.MIN_VALUE
    private var cachedDeltaText = "--"
    private var tpGradShader: LinearGradient? = null

    fun updateState(newState: ProAnalysisUiState) {
        state = newState
        if (isShown) invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = dpInt(context, 258f)
        setMeasuredDimension(w, resolveSize(h, heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            tpGradShader = LinearGradient(
                0f, 0f, w.toFloat(), 0f,
                intArrayOf(NeonWavePalette.Green, NeonWavePalette.Cyan, NeonWavePalette.Amber, NeonWavePalette.ClipRed),
                floatArrayOf(0f, 0.72f, 0.90f, 1f),
                Shader.TileMode.CLAMP
            )
            historyFillShader = LinearGradient(
                0f, dpToPx(context, 168f), 0f, h.toFloat(),
                intArrayOf(withAlpha(NeonWavePalette.Cyan, 0.36f), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        if (w <= 0f) return
        val hasSig = state.hasSignal

        // 1) Three rotary LUFS dials
        val dialR = dpToPx(context, 25f)
        val dialCy = dpToPx(context, 31f)
        dialDrawer.drawDial(
            canvas, w * 0.17f, dialCy, dialR,
            lufsToNorm(state.momentaryLufs), context.getString(R.string.dial_mom),
            formatNullableFloat(state.momentaryLufs, 1), NeonWavePalette.Cyan, hasSig
        )
        dialDrawer.drawDial(
            canvas, w * 0.50f, dialCy, dialR,
            lufsToNorm(state.shortTermLufs), context.getString(R.string.dial_short),
            formatNullableFloat(state.shortTermLufs, 1), NeonWavePalette.Purple, hasSig
        )
        dialDrawer.drawDial(
            canvas, w * 0.83f, dialCy, dialR,
            lufsToNorm(state.integratedLufs), context.getString(R.string.dial_integrated),
            formatNullableFloat(state.integratedLufs, 1), NeonWavePalette.Magenta, hasSig
        )

        // 2) -14 LUFS Target Reference Bar
        val targetLabelY = dpToPx(context, 86f)
                val intLufs = state.integratedLufs
        val deltaText = if (hasSig && intLufs != null) {
            val deltaTenths = Math.round((intLufs - state.targetLufs) * 10f)
            if (deltaTenths != cachedDeltaTenths) {
                cachedDeltaTenths = deltaTenths
                cachedDeltaText = String.format(Locale.US, "%+.1f LU", deltaTenths / 10f)
            }
            cachedDeltaText
        } else "--"
        monoPaint.color = when (state.loudnessTargetStatus) {
            LoudnessTargetStatus.ON_TARGET -> NeonWavePalette.Green
            LoudnessTargetStatus.OVER -> NeonWavePalette.Amber
            LoudnessTargetStatus.UNDER -> NeonWavePalette.Cyan
            LoudnessTargetStatus.NO_SIGNAL -> NeonWavePalette.TextMuted
        }
        drawLabelValue(canvas, 0f, w, targetLabelY, density, labelPaint,
            context.getString(R.string.meter_streaming_target), monoPaint, deltaText)

        val bar1Top = dpToPx(context, 92f)
        val barH = dpToPx(context, 11f)
        rect.set(0f, bar1Top, w, bar1Top + barH)
        canvas.drawRoundRect(rect, barH * 0.5f, barH * 0.5f, trackPaint)
        if (hasSig) {
            val n = lufsToNorm(intLufs ?: state.shortTermLufs)
            if (n > 0.01f) {
                fillPaint.shader = null
                fillPaint.color = monoPaint.color
                rect.set(0f, bar1Top, w * n, bar1Top + barH)
                canvas.drawRoundRect(rect, barH * 0.5f, barH * 0.5f, fillPaint)
            }
        }
        // Target marker at -14 LUFS
        val targetX = w * lufsToNorm(-14f)
        linePaint.shader = null
        linePaint.strokeWidth = dpToPx(context, 2f)
        linePaint.color = Color.WHITE
        canvas.drawLine(targetX, bar1Top - dpToPx(context, 2f), targetX, bar1Top + barH + dpToPx(context, 2f), linePaint)

        // 3) 4x Oversampled True Peak dBTP + Peak Hold + Clip Counter
        val tpLabelY = dpToPx(context, 123f)
                val tpColor = when {
            !hasSig -> NeonWavePalette.TextMuted
            state.trackClipCount > 0 || (state.truePeakDbTp ?: -99f) > 0f -> NeonWavePalette.ClipRed
            (state.truePeakDbTp ?: -99f) > -1f -> NeonWavePalette.PeakOrange
            else -> NeonWavePalette.Green
        }
        monoPaint.color = tpColor
        val tpInfo = if (!hasSig) "-- dBTP  |  " +
            context.getString(R.string.meter_hold_fmt, "--") + "  |  " +
            context.getString(R.string.meter_clips_fmt, 0)
        else "${formatNullableFloat(state.truePeakDbTp, 1, " dBTP")}  |  " +
            context.getString(
                R.string.meter_hold_fmt, formatNullableFloat(state.truePeakHoldDbTp, 1)
            ) + "  |  " + context.getString(R.string.meter_clips_fmt, state.trackClipCount)
        drawLabelValue(canvas, 0f, w, tpLabelY, density, labelPaint,
            context.getString(R.string.meter_true_peak_4x), monoPaint, tpInfo)

        val bar2Top = dpToPx(context, 129f)
        rect.set(0f, bar2Top, w, bar2Top + barH)
        canvas.drawRoundRect(rect, barH * 0.5f, barH * 0.5f, trackPaint)
        val tpNorm = if (hasSig) (((state.truePeakDbTp ?: -48f) + 48f) / 51f).coerceIn(0f, 1f) else 0f
        if (tpNorm > 0.01f) {
            fillPaint.shader = tpGradShader
            rect.set(0f, bar2Top, w * tpNorm, bar2Top + barH)
            canvas.drawRoundRect(rect, barH * 0.5f, barH * 0.5f, fillPaint)
            fillPaint.shader = null
        }
        val holdNorm = if (hasSig) (((state.truePeakHoldDbTp ?: -48f) + 48f) / 51f).coerceIn(0f, 1f) else 0f
        if (holdNorm > 0.01f) {
            val hx = w * holdNorm
            linePaint.color = NeonWavePalette.Amber
            linePaint.strokeWidth = dpToPx(context, 2f)
            canvas.drawLine(hx, bar2Top - dpToPx(context, 2f), hx, bar2Top + barH + dpToPx(context, 2f), linePaint)
        }
        val zeroDbX = w * (48f / 51f)
        linePaint.color = withAlpha(NeonWavePalette.ClipRed, 0.7f)
        linePaint.strokeWidth = dpToPx(context, 1.3f)
        canvas.drawLine(zeroDbX, bar2Top, zeroDbX, bar2Top + barH, linePaint)

        // 4) Rolling Loudness History Graph
        val histLabelY = dpToPx(context, 160f)
                monoPaint.color = NeonWavePalette.TextMuted
        drawLabelValue(canvas, 0f, w, histLabelY, density, labelPaint,
            context.getString(R.string.meter_loudness_history), monoPaint,
            if (hasSig) context.getString(R.string.meter_pts_ref_fmt, state.loudnessHistory.size)
            else context.getString(R.string.meter_idle))

        val graphTop = dpToPx(context, 166f)
        val graphBottom = height.toFloat() - dpToPx(context, 2f)
        rect.set(0f, graphTop, w, graphBottom)
        val corner = dpToPx(context, 10f)
        canvas.drawRoundRect(rect, corner, corner, wellPaint)
        canvas.drawRoundRect(rect, corner, corner, borderPaint)

        val pad = dpToPx(context, 8f)
        val gw = (w - pad * 2f).coerceAtLeast(1f)
        val gh = (graphBottom - graphTop - pad * 2f).coerceAtLeast(1f)
        val refY = graphTop + pad + gh * (1f - lufsToNorm(-14f))
        dashPaint.color = withAlpha(NeonWavePalette.Amber, 0.55f)
        canvas.drawLine(pad, refY, w - pad, refY, dashPaint)

        val hist = state.loudnessHistory
        if (hasSig && hist.size >= 2) {
            curvePath.reset()
            areaPath.reset()
            val denom = (hist.size - 1).coerceAtLeast(1)
            for (i in hist.indices) {
                val x = pad + (i.toFloat() / denom) * gw
                val y = graphTop + pad + (1f - lufsToNorm(hist[i])) * gh
                if (i == 0) {
                    curvePath.moveTo(x, y)
                    areaPath.moveTo(x, graphTop + pad + gh)
                    areaPath.lineTo(x, y)
                } else {
                    curvePath.lineTo(x, y)
                    areaPath.lineTo(x, y)
                }
            }
            areaPath.lineTo(pad + gw, graphTop + pad + gh)
            areaPath.close()

            fillPaint.shader = historyFillShader
            canvas.drawPath(areaPath, fillPaint)
            fillPaint.shader = null

            linePaint.color = NeonWavePalette.Cyan
            linePaint.strokeWidth = dpToPx(context, 2f)
            canvas.drawPath(curvePath, linePaint)

            val lastX = pad + gw
            val lastY = graphTop + pad + (1f - lufsToNorm(hist.last())) * gh
            fillPaint.color = Color.WHITE
            canvas.drawCircle(lastX, lastY, dpToPx(context, 3.6f), fillPaint)
            linePaint.color = withAlpha(NeonWavePalette.Magenta, 0.6f)
            linePaint.strokeWidth = dpToPx(context, 1.2f)
            canvas.drawLine(lastX, graphTop + pad, lastX, graphBottom - pad, linePaint)
        }
    }
}

// =================================================================================================
// 2) DYNAMICS CARD (DR 1-20, Crest Factor dB, Headroom to 0 dBFS, Combined RMS + Peak Needle)
// =================================================================================================

class DynamicsCardView(context: Context) : LinearLayout(context) {
    private val cardFrame = MeterCardFrame(
        context = context,
        title = context.getString(R.string.meter_dynamics_title),
        subtitle = context.getString(R.string.meter_dynamics_subtitle),
        accentColor = NeonWavePalette.Amber
    )
    private val canvasView = DynamicsCanvasView(context)

    init {
        orientation = VERTICAL
        cardFrame.setMeterContent(canvasView)
        addView(cardFrame, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun render(state: ProAnalysisUiState) {
        val drBadge = if (state.drScore != null) "DR${state.drScore}" else null
        val drColor = when {
            state.drScore == null -> NeonWavePalette.TextMuted
            state.drScore >= 10 -> NeonWavePalette.Green
            state.drScore >= 6 -> NeonWavePalette.Amber
            else -> NeonWavePalette.ClipRed
        }
        val readout = context.getString(
            R.string.readout_dr_fmt,
            LanguageHelper.isolate(if (state.hasSignal) formatNullableInt(state.drScore) else "--"),
            LanguageHelper.isolate(
                if (state.hasSignal) formatNullableFloat(state.crestFactorDb, 1, " dB") else "-- dB"
            ),
            LanguageHelper.isolate(
                if (state.hasSignal) formatNullableFloat(state.headroomDb, 1, " dB") else "-- dB"
            )
        )
        cardFrame.updateHeader(readout, state.dynamicsHealth, NeonWavePalette.Amber, drBadge, drColor)
        canvasView.updateState(state)
    }
}

private class DynamicsCanvasView(context: Context) : View(context) {
    private val dialDrawer = NeonRotaryDialDrawer(context)
    private var state = ProAnalysisUiState()

    private val density = context.resources.displayMetrics.density
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NeonWavePalette.TrackBg }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = NeonWavePalette.TextSecondary
        textSize = 9.5f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val monoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.5f * density
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textAlign = Paint.Align.RIGHT
    }
    private val scalePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = NeonWavePalette.TextMuted
        textSize = 8.5f * density
        typeface = Typeface.MONOSPACE
    }
    private val rect = RectF()
    private var rmsShader: LinearGradient? = null

    fun updateState(newState: ProAnalysisUiState) {
        state = newState
        if (isShown) invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = dpInt(context, 178f)
        setMeasuredDimension(w, resolveSize(h, heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            rmsShader = LinearGradient(
                0f, 0f, w.toFloat(), 0f,
                intArrayOf(NeonWavePalette.Cyan, NeonWavePalette.Green, NeonWavePalette.Amber),
                floatArrayOf(0f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        if (w <= 0f) return
        val hasSig = state.hasSignal

        val dialR = dpToPx(context, 25f)
        val dialCy = dpToPx(context, 31f)
        val drNorm = ((state.drScore ?: 0) / 20f).coerceIn(0f, 1f)
        val crestNorm = ((state.crestFactorDb ?: 0f) / 20f).coerceIn(0f, 1f)
        dialDrawer.drawDial(
            canvas, w * 0.25f, dialCy, dialR, drNorm,
            context.getString(R.string.dial_dr), formatNullableInt(state.drScore), NeonWavePalette.Green, hasSig && state.drScore != null
        )
        dialDrawer.drawDial(
            canvas, w * 0.75f, dialCy, dialR, crestNorm,
            context.getString(R.string.dial_crest), formatNullableFloat(state.crestFactorDb, 1), NeonWavePalette.Amber, hasSig
        )

        // Headroom Bar
        val hrLabelY = dpToPx(context, 88f)
                val hrColor = when {
            !hasSig || state.headroomDb == null -> NeonWavePalette.TextMuted
            state.headroomDb!! < 0.3f -> NeonWavePalette.ClipRed
            state.headroomDb!! < 1.0f -> NeonWavePalette.Amber
            else -> NeonWavePalette.Green
        }
        monoPaint.color = hrColor
        drawLabelValue(canvas, 0f, w, hrLabelY, density, labelPaint,
            context.getString(R.string.meter_headroom), monoPaint,
            formatNullableFloat(state.headroomDb, 2, " dB"))

        val hrTop = dpToPx(context, 94f)
        val hrH = dpToPx(context, 10f)
        rect.set(0f, hrTop, w, hrTop + hrH)
        canvas.drawRoundRect(rect, hrH * 0.5f, hrH * 0.5f, trackPaint)
        if (hasSig && state.headroomDb != null) {
            val hrNorm = (state.headroomDb!! / 12f).coerceIn(0f, 1f)
            if (hrNorm > 0.01f) {
                fillPaint.shader = null
                fillPaint.color = hrColor
                rect.set(0f, hrTop, w * hrNorm, hrTop + hrH)
                canvas.drawRoundRect(rect, hrH * 0.5f, hrH * 0.5f, fillPaint)
            }
        }

        // Combined RMS Bar + Peak Needle
        val rmsLabelY = dpToPx(context, 126f)
                monoPaint.color = if (hasSig) NeonWavePalette.TextPrimary else NeonWavePalette.TextMuted
        val rmsPeakText = if (hasSig) {
            "RMS ${formatNullableFloat(state.rmsDbfs, 1)} | PK ${formatNullableFloat(state.peakDbfs, 1)} dBFS"
        } else "-- dBFS"
        drawLabelValue(canvas, 0f, w, rmsLabelY, density, labelPaint,
            context.getString(R.string.meter_rms_peak), monoPaint, rmsPeakText)

        val rmsTop = dpToPx(context, 134f)
        val rmsH = dpToPx(context, 18f)
        rect.set(0f, rmsTop, w, rmsTop + rmsH)
        canvas.drawRoundRect(rect, dpToPx(context, 6f), dpToPx(context, 6f), trackPaint)

        if (hasSig) {
            val rN = dbfsToNorm(state.rmsDbfs)
            if (rN > 0.01f) {
                fillPaint.shader = rmsShader
                rect.set(0f, rmsTop + dpToPx(context, 3f), w * rN, rmsTop + rmsH - dpToPx(context, 3f))
                canvas.drawRoundRect(rect, dpToPx(context, 4f), dpToPx(context, 4f), fillPaint)
                fillPaint.shader = null
            }
            val pN = dbfsToNorm(state.peakDbfs)
            if (pN > 0.01f) {
                val px = (w * pN).coerceIn(dpToPx(context, 2f), w - dpToPx(context, 2f))
                linePaint.color = if ((state.peakDbfs ?: -99f) >= -0.3f) NeonWavePalette.ClipRed else NeonWavePalette.Magenta
                linePaint.strokeWidth = dpToPx(context, 2.6f)
                canvas.drawLine(px, rmsTop - dpToPx(context, 3f), px, rmsTop + rmsH + dpToPx(context, 3f), linePaint)
                fillPaint.color = Color.WHITE
                canvas.drawCircle(px, rmsTop + rmsH * 0.5f, dpToPx(context, 3f), fillPaint)
            }
        }

        val scaleY = dpToPx(context, 168f)
        scalePaint.textAlign = Paint.Align.LEFT
        canvas.drawText("-48 dB", 0f, scaleY, scalePaint)
        scalePaint.textAlign = Paint.Align.CENTER
        canvas.drawText("-14 dB", w * ((48f - 14f) / 48f), scaleY, scalePaint)
        scalePaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("0 dBFS", w, scaleY, scalePaint)
    }
}

// =================================================================================================
// 3) STEREO & PHASE CARD (Correlation -1..+1, 45° Goniometer Vectorscope with Trail, Mid/Side)
// =================================================================================================

class StereoPhaseCardView(context: Context) : LinearLayout(context) {
    private val cardFrame = MeterCardFrame(
        context = context,
        title = context.getString(R.string.meter_stereo_title),
        subtitle = context.getString(R.string.meter_stereo_subtitle),
        accentColor = NeonWavePalette.Purple
    )
    private val canvasView = StereoPhaseCanvasView(context)

    init {
        orientation = VERTICAL
        cardFrame.setMeterContent(canvasView)
        addView(cardFrame, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun render(state: ProAnalysisUiState) {
        val corr = state.phaseCorrelation
        val extra = when {
            state.monoCompatibilityRisk -> context.getString(R.string.mono_compat_risk)
            state.usingVisualizerFallback && state.hasSignal -> context.getString(R.string.mono_tap)
            else -> null
        }
        val extraColor = if (state.monoCompatibilityRisk) NeonWavePalette.ClipRed else NeonWavePalette.Amber
        val corrStr = if (state.hasSignal && corr != null)
            String.format(Locale.US, "%+.2f", corr) else "--"
        val readout = context.getString(
            R.string.readout_phase_fmt,
            LanguageHelper.isolate(corrStr),
            LanguageHelper.isolate(
                if (state.hasSignal) formatNullableFloat(state.midLevelDb, 1) else "--"
            ),
            LanguageHelper.isolate(
                if (state.hasSignal) formatNullableFloat(state.sideLevelDb, 1, " dB") else "--"
            )
        )
        cardFrame.updateHeader(readout, state.stereoHealth, NeonWavePalette.Purple, extra, extraColor)
        canvasView.updateState(state)
    }
}

private class StereoPhaseCanvasView(context: Context) : View(context) {
    private var state = ProAnalysisUiState()
    private val density = context.resources.displayMetrics.density

    private val wellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NeonWavePalette.WellNavy }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val reticlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = NeonWavePalette.GridLine
        strokeWidth = 1f * density
        style = Paint.Style.STROKE
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NeonWavePalette.TrackBg }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = NeonWavePalette.TextSecondary
        textSize = 9.5f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val monoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.5f * density
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textAlign = Paint.Align.RIGHT
    }
    private val axisTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = NeonWavePalette.TextMuted
        textSize = 8.5f * density
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.CENTER
    }
    private val warnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = NeonWavePalette.ClipRed
        textSize = 9.5f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    // Ring persistence trail for vectorscope
    private val trailCap = 260
    private var cachedCorrHundredths = Int.MIN_VALUE
    private var cachedCorrText = "--"
    private val trailX = FloatArray(trailCap)
    private val trailY = FloatArray(trailCap)
    private var trailHead = 0
    private var trailCount = 0
    private val rect = RectF()

    fun updateState(newState: ProAnalysisUiState) {
        state = newState
        if (!newState.hasSignal) {
            trailCount = 0
        } else {
            val pts = newState.goniometerPoints
            var i = 0
            while (i + 1 < pts.size) {
                trailX[trailHead] = pts[i]
                trailY[trailHead] = pts[i + 1]
                trailHead = (trailHead + 1) % trailCap
                if (trailCount < trailCap) trailCount++
                i += 2
            }
        }
        if (isShown) invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = dpInt(context, 188f)
        setMeasuredDimension(w, resolveSize(h, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val hasSig = state.hasSignal

        // Left square: 45° Goniometer
        val scopeSize = min(w * 0.48f, h - dpToPx(context, 4f))
        val corner = dpToPx(context, 12f)
        rect.set(0f, 0f, scopeSize, scopeSize)
        canvas.drawRoundRect(rect, corner, corner, wellPaint)
        borderPaint.color = withAlpha(
            if (state.monoCompatibilityRisk) NeonWavePalette.ClipRed else NeonWavePalette.Purple,
            if (hasSig) 0.55f else 0.2f
        )
        canvas.drawRoundRect(rect, corner, corner, borderPaint)

        val cx = scopeSize * 0.5f
        val cy = scopeSize * 0.5f
        val r = scopeSize * 0.42f
        canvas.drawLine(cx - r, cy, cx + r, cy, reticlePaint)
        canvas.drawLine(cx, cy - r, cx, cy + r, reticlePaint)
        val d = r * 0.7071f
        canvas.drawLine(cx - d, cy - d, cx + d, cy + d, reticlePaint)
        canvas.drawLine(cx - d, cy + d, cx + d, cy - d, reticlePaint)
        canvas.drawCircle(cx, cy, r * 0.65f, reticlePaint)

        canvas.drawText("+M", cx, dpToPx(context, 12f), axisTextPaint)
        canvas.drawText("L", cx - d - dpToPx(context, 4f), cy - d + dpToPx(context, 4f), axisTextPaint)
        canvas.drawText("R", cx + d + dpToPx(context, 4f), cy - d + dpToPx(context, 4f), axisTextPaint)

        if (hasSig && trailCount > 0) {
            val dotColor = if (state.monoCompatibilityRisk) NeonWavePalette.ClipRed else NeonWavePalette.Cyan
            for (k in 0 until trailCount) {
                val idx = (trailHead - trailCount + k + trailCap) % trailCap
                val ageNorm = (k + 1).toFloat() / trailCount.toFloat()
                val px = cx + trailX[idx].coerceIn(-1f, 1f) * r
                val py = cy - trailY[idx].coerceIn(-1f, 1f) * r
                glowPaint.color = withAlpha(NeonWavePalette.Purple, ageNorm * 0.25f)
                canvas.drawCircle(px, py, dpToPx(context, 4f), glowPaint)
                dotPaint.color = withAlpha(dotColor, 0.22f + ageNorm * 0.78f)
                canvas.drawCircle(px, py, dpToPx(context, 1.8f), dotPaint)
            }
        } else {
            canvas.drawText(
                fitMeterText(axisTextPaint,
                    context.getString(if (hasSig) R.string.meter_mono else R.string.meter_no_signal_short),
                    d * 1.6f, 8.5f * density),
                cx, cy + dpToPx(context, 3f), axisTextPaint)
        }

        // Right column: Correlation (-1..+1), Mid dB, Side dB
        val rx = scopeSize + dpToPx(context, 12f)
        val rw = (w - rx).coerceAtLeast(10f)

        val cY = dpToPx(context, 16f)
                val corr = state.phaseCorrelation
        val corrColor = when {
            !hasSig || corr == null -> NeonWavePalette.TextMuted
            corr < 0f -> NeonWavePalette.ClipRed
            corr < 0.25f -> NeonWavePalette.Amber
            else -> NeonWavePalette.Green
        }
        monoPaint.color = corrColor
        val corrText = if (hasSig && corr != null) {
            val corrHundredths = Math.round(corr * 100f)
            if (corrHundredths != cachedCorrHundredths) {
                cachedCorrHundredths = corrHundredths
                cachedCorrText = String.format(Locale.US, "%+.2f", corrHundredths / 100f)
            }
            cachedCorrText
        } else "--"
        drawLabelValue(canvas, rx, w, cY, density, labelPaint,
            context.getString(R.string.meter_phase_title), monoPaint, corrText)

        val cBarTop = dpToPx(context, 23f)
        val cBarH = dpToPx(context, 14f)
        rect.set(rx, cBarTop, w, cBarTop + cBarH)
        canvas.drawRoundRect(rect, cBarH * 0.5f, cBarH * 0.5f, trackPaint)
        // Negative half subtle red tint
        fillPaint.color = withAlpha(NeonWavePalette.ClipRed, 0.14f)
        rect.set(rx, cBarTop, rx + rw * 0.5f, cBarTop + cBarH)
        canvas.drawRoundRect(rect, cBarH * 0.5f, cBarH * 0.5f, fillPaint)

        val centerCorrX = rx + rw * 0.5f
        linePaintCenter(canvas, centerCorrX, cBarTop, cBarH, withAlpha(Color.WHITE, 0.4f))
        if (hasSig && corr != null) {
            val normPos = ((corr + 1f) * 0.5f).coerceIn(0f, 1f)
            val mx = rx + rw * normPos
            fillPaint.color = corrColor
            val startX = min(centerCorrX, mx)
            val endX = kotlin.math.max(centerCorrX, mx)
            rect.set(startX, cBarTop + dpToPx(context, 2f), endX, cBarTop + cBarH - dpToPx(context, 2f))
            canvas.drawRoundRect(rect, dpToPx(context, 4f), dpToPx(context, 4f), fillPaint)
            fillPaint.color = Color.WHITE
            canvas.drawCircle(mx, cBarTop + cBarH * 0.5f, dpToPx(context, 4f), fillPaint)
        }

        // Scale ticks under correlation bar
        val tickY = dpToPx(context, 49f)
        axisTextPaint.textAlign = Paint.Align.LEFT
        axisTextPaint.textSize = 8.5f * density
        canvas.drawText("-1", rx, tickY, axisTextPaint)
        axisTextPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("0", centerCorrX, tickY, axisTextPaint)
        axisTextPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("+1", w, tickY, axisTextPaint)
        axisTextPaint.textAlign = Paint.Align.CENTER

        // Mid Level Bar
        val midY = dpToPx(context, 78f)
                monoPaint.color = if (hasSig) NeonWavePalette.Cyan else NeonWavePalette.TextMuted
        drawLabelValue(canvas, rx, w, midY, density, labelPaint,
            context.getString(R.string.meter_mid), monoPaint,
            formatNullableFloat(state.midLevelDb, 1, " dBFS"))
        drawMeterBar(canvas, rx, dpToPx(context, 84f), rw, dpToPx(context, 10f), if (hasSig) dbfsToNorm(state.midLevelDb) else 0f, NeonWavePalette.Cyan)

        // Side Level Bar
        val sideY = dpToPx(context, 118f)
                monoPaint.color = if (hasSig) NeonWavePalette.Magenta else NeonWavePalette.TextMuted
        drawLabelValue(canvas, rx, w, sideY, density, labelPaint,
            context.getString(R.string.meter_side), monoPaint,
            formatNullableFloat(state.sideLevelDb, 1, " dBFS"))
        drawMeterBar(canvas, rx, dpToPx(context, 124f), rw, dpToPx(context, 10f), if (hasSig) dbfsToNorm(state.sideLevelDb) else 0f, NeonWavePalette.Magenta)

        if (state.monoCompatibilityRisk) {
            canvas.drawText(
            fitMeterText(warnPaint, context.getString(R.string.meter_phase_warn),
                w - rx, 9.5f * density),
            rx, dpToPx(context, 158f), warnPaint)
        }
    }

    private fun linePaintCenter(canvas: Canvas, x: Float, top: Float, h: Float, color: Int) {
        val p = fillPaint
        p.color = color
        canvas.drawRect(x - dpToPx(context, 0.8f), top, x + dpToPx(context, 0.8f), top + h, p)
    }

    private fun drawMeterBar(canvas: Canvas, left: Float, top: Float, width: Float, h: Float, norm: Float, color: Int) {
        rect.set(left, top, left + width, top + h)
        canvas.drawRoundRect(rect, h * 0.5f, h * 0.5f, trackPaint)
        val n = norm.coerceIn(0f, 1f)
        if (n > 0.01f) {
            fillPaint.color = color
            rect.set(left, top, left + width * n, top + h)
            canvas.drawRoundRect(rect, h * 0.5f, h * 0.5f, fillPaint)
        }
    }
}

// =================================================================================================
// 4) SPECTRUM & ANALYSIS CARD (32-Band + Peak Hold, Scrolling Spectrogram, 20-120 Hz Bass, Key/BPM)
// =================================================================================================

class SpectrumAnalysisCardView(context: Context) : LinearLayout(context) {
    private val cardFrame = MeterCardFrame(
        context = context,
        title = context.getString(R.string.meter_spectrum_title),
        subtitle = context.getString(R.string.meter_spectrum_subtitle),
        accentColor = NeonWavePalette.Magenta
    )
    private val canvasView = SpectrumAnalysisCanvasView(context)
    private val bpmTile = MetricTileView(context, context.getString(R.string.tile_tempo_bpm), NeonWavePalette.Cyan)
    private val keyTile = MetricTileView(context, context.getString(R.string.tile_camelot_key), NeonWavePalette.Magenta)
    private val domTile = MetricTileView(context, context.getString(R.string.tile_peak_freq), NeonWavePalette.Purple)

    init {
        orientation = VERTICAL
        val body = LinearLayout(context).apply { orientation = VERTICAL }
        body.addView(canvasView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val tilesRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dpInt(context, 8f)
            }
        }
        tilesRow.addView(bpmTile, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dpInt(context, 6f) })
        tilesRow.addView(keyTile, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.25f).apply { marginEnd = dpInt(context, 6f) })
        tilesRow.addView(domTile, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        body.addView(tilesRow)

        cardFrame.setMeterContent(body)
        addView(cardFrame, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun render(state: ProAnalysisUiState) {
        val readout = context.getString(
            R.string.readout_bass_bpm_key_fmt,
            LanguageHelper.isolate(
                if (state.hasSignal) formatNullableFloat(state.bass20To120Db, 1, " dB") else "--"
            ),
            LanguageHelper.isolate(
                if (state.hasSignal) formatNullableInt(state.bpm, " BPM") else "-- BPM"
            ),
            LanguageHelper.isolate(if (state.hasSignal) state.camelotKey ?: "--" else "--")
        )
        cardFrame.updateHeader(readout, state.spectrumHealth, NeonWavePalette.Magenta)
        canvasView.updateState(state)
        bpmTile.setValue(formatNullableInt(state.bpm, " BPM"), state.hasSignal)
        val keyVal = if (!state.hasSignal || state.camelotKey == null) "--" else "${state.camelotKey} • ${state.musicalKey ?: ""}"
        keyTile.setValue(keyVal, state.hasSignal)
        domTile.setValue(formatNullableInt(state.dominantHz, " Hz"), state.hasSignal)
    }
}

private class SpectrumAnalysisCanvasView(context: Context) : View(context) {
    private var state = ProAnalysisUiState()
    private val density = context.resources.displayMetrics.density

    private val wellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NeonWavePalette.WellNavy }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = NeonWavePalette.GridLine
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NeonWavePalette.TrackBg }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(Color.WHITE, 0.9f) }
    private val heatPaint = Paint()
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = NeonWavePalette.TextSecondary
        textSize = 9.5f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val monoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.5f * density
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textAlign = Paint.Align.RIGHT
    }

    private val rect = RectF()
    private var barShader: LinearGradient? = null
    private var bassShader: LinearGradient? = null

    private val heatLut = IntArray(16) { idx ->
        val t = idx / 15f
        when {
            t < 0.25f -> withAlpha(Color.parseColor("#0A1429"), 0.65f + t * 1.2f)
            t < 0.55f -> Color.parseColor("#1D6CE0")
            t < 0.80f -> NeonWavePalette.Cyan
            t < 0.93f -> NeonWavePalette.Magenta
            else -> NeonWavePalette.Amber
        }
    }

    fun updateState(newState: ProAnalysisUiState) {
        state = newState
        if (isShown) invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = dpInt(context, 212f)
        setMeasuredDimension(w, resolveSize(h, heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            barShader = LinearGradient(
                0f, dpToPx(context, 18f), 0f, dpToPx(context, 92f),
                intArrayOf(NeonWavePalette.Magenta, NeonWavePalette.Purple, NeonWavePalette.Cyan),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            bassShader = LinearGradient(
                0f, 0f, w.toFloat(), 0f,
                intArrayOf(NeonWavePalette.Cyan, NeonWavePalette.Purple, NeonWavePalette.Amber, NeonWavePalette.ClipRed),
                floatArrayOf(0f, 0.65f, 0.88f, 1f),
                Shader.TileMode.CLAMP
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        if (w <= 0f) return
        val hasSig = state.hasSignal

        // 1) Spectrum Bars + Peak Hold
                monoPaint.color = NeonWavePalette.TextMuted
        drawLabelValue(canvas, 0f, w, dpToPx(context, 10f), density, labelPaint,
            context.getString(R.string.meter_fft_title), monoPaint, "24 Hz – 18 kHz")

        val specTop = dpToPx(context, 16f)
        val specH = dpToPx(context, 76f)
        rect.set(0f, specTop, w, specTop + specH)
        canvas.drawRoundRect(rect, dpToPx(context, 10f), dpToPx(context, 10f), wellPaint)
        canvas.drawRoundRect(rect, dpToPx(context, 10f), dpToPx(context, 10f), borderPaint)

        val pad = dpToPx(context, 6f)
        val innerW = (w - pad * 2f).coerceAtLeast(1f)
        val innerH = (specH - pad * 2f).coerceAtLeast(1f)
        val bars = state.spectrumBars
        val peaks = state.spectrumPeakHold
        if (hasSig && bars.isNotEmpty()) {
            val n = bars.size
            val slot = innerW / n
            val barW = (slot * 0.68f).coerceAtLeast(2f)
            val barCorner = dpToPx(context, 2f)
            val capH = dpToPx(context, 2f)
            barPaint.shader = barShader
            for (i in 0 until n) {
                val x = pad + i * slot + (slot - barW) * 0.5f
                val v = bars[i].coerceIn(0f, 1f)
                val bh = (v * innerH).coerceAtLeast(dpToPx(context, 2f))
                rect.set(x, specTop + pad + innerH - bh, x + barW, specTop + pad + innerH)
                canvas.drawRoundRect(rect, barCorner, barCorner, barPaint)

                val pk = if (i < peaks.size) peaks[i].coerceIn(0f, 1f) else v
                val pkY = (specTop + pad + innerH - pk * innerH - capH).coerceIn(specTop + pad, specTop + pad + innerH - capH)
                canvas.drawRect(x, pkY, x + barW, pkY + capH, capPaint)
            }
            barPaint.shader = null
        }

        // 2) Scrolling Spectrogram Heat Map
        val gramLabelY = dpToPx(context, 107f)
                drawLabelValue(canvas, 0f, w, gramLabelY, density, labelPaint,
            context.getString(R.string.meter_spectrogram_title), monoPaint, "TIME ↓  |  FREQ →")

        val gramTop = dpToPx(context, 113f)
        val gramH = dpToPx(context, 64f)
        rect.set(0f, gramTop, w, gramTop + gramH)
        canvas.drawRoundRect(rect, dpToPx(context, 10f), dpToPx(context, 10f), wellPaint)
        canvas.drawRoundRect(rect, dpToPx(context, 10f), dpToPx(context, 10f), borderPaint)

        val flat = state.spectrogramRows
        val cCount = state.spectrogramCols
        val rCount = state.spectrogramRowCount
        if (hasSig && cCount > 0 && rCount > 0 && flat.isNotEmpty()) {
            val cellW = (w - dpToPx(context, 4f)) / cCount
            val cellH = (gramH - dpToPx(context, 4f)) / rCount.coerceAtLeast(1)
            val left0 = dpToPx(context, 2f)
            val top0 = gramTop + dpToPx(context, 2f)
            val maxIdx = flat.size
            for (r in 0 until rCount) {
                val y = top0 + r * cellH
                val base = r * cCount
                for (c in 0 until cCount) {
                    val idx = base + c
                    if (idx >= maxIdx) break
                    val v = flat[idx].coerceIn(0f, 1f)
                    heatPaint.color = heatLut[(v * 15f).toInt().coerceIn(0, 15)]
                    canvas.drawRect(left0 + c * cellW, y, left0 + (c + 1) * cellW + 0.5f, y + cellH + 0.5f, heatPaint)
                }
            }
        }

        // 3) Isolated 20-120 Hz Bass Energy Bar
        val bassLabelY = dpToPx(context, 192f)
                val bassColor = when {
            !hasSig -> NeonWavePalette.TextMuted
            state.bass20To120Norm > 0.85f -> NeonWavePalette.Amber
            else -> NeonWavePalette.Cyan
        }
        monoPaint.color = bassColor
        drawLabelValue(canvas, 0f, w, bassLabelY, density, labelPaint,
            context.getString(R.string.meter_bass_energy), monoPaint,
            formatNullableFloat(state.bass20To120Db, 1, " dBFS"))

        val bassTop = dpToPx(context, 198f)
        val bassH = dpToPx(context, 11f)
        rect.set(0f, bassTop, w, bassTop + bassH)
        canvas.drawRoundRect(rect, bassH * 0.5f, bassH * 0.5f, trackPaint)
        if (hasSig && state.bass20To120Norm > 0.01f) {
            barPaint.shader = bassShader
            rect.set(0f, bassTop, w * state.bass20To120Norm.coerceIn(0f, 1f), bassTop + bassH)
            canvas.drawRoundRect(rect, bassH * 0.5f, bassH * 0.5f, barPaint)
            barPaint.shader = null
        }
    }
}

// =================================================================================================
// 5) SIGNAL PATH & PLAYBACK HEALTH CARD
// =================================================================================================

class SignalPathHealthCardView(context: Context) : LinearLayout(context) {
    private val cardFrame = MeterCardFrame(
        context = context,
        title = context.getString(R.string.meter_signal_title),
        subtitle = context.getString(R.string.meter_signal_subtitle),
        accentColor = NeonWavePalette.Green
    )

    private val badgeRow = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val badgeBitPerfect: TextView
    private val badgeBtCodec: TextView
    private val badgeSilence: TextView
    private val badgeDc: TextView

    private val tileFormat = MetricTileView(context, context.getString(R.string.tile_format_sr), NeonWavePalette.Cyan)
    private val tileRoute = MetricTileView(context, context.getString(R.string.tile_output_route), NeonWavePalette.Purple)
    private val tileUnderruns = MetricTileView(context, context.getString(R.string.tile_underruns), NeonWavePalette.Amber)
    private val tileLatency = MetricTileView(context, context.getString(R.string.tile_latency), NeonWavePalette.Cyan, isEstimate = true)
    private val tileCpu = MetricTileView(context, context.getString(R.string.tile_tap_cpu_dc), NeonWavePalette.Green)
    private val tileThd = MetricTileView(context, context.getString(R.string.tile_modeled_thd), NeonWavePalette.Amber, isEstimate = true)

    private var onResetUnderrunsListener: (() -> Unit)? = null

    init {
        orientation = VERTICAL
        val body = LinearLayout(context).apply { orientation = VERTICAL }

        badgeBitPerfect = makeBadge("--", NeonWavePalette.Green)
        badgeBtCodec = makeBadge(context.getString(R.string.bt_bluetooth) + ": --", NeonWavePalette.Purple)
        badgeSilence = makeBadge(context.getString(R.string.badge_silence), NeonWavePalette.Amber)
        badgeDc = makeBadge(context.getString(R.string.badge_dc_offset), NeonWavePalette.ClipRed)

        badgeRow.addView(badgeBitPerfect)
        badgeRow.addView(badgeBtCodec)
        badgeRow.addView(badgeSilence)
        badgeRow.addView(badgeDc)
        body.addView(badgeRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val row1 = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dpInt(context, 8f)
            }
        }
        row1.addView(tileFormat, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dpInt(context, 6f) })
        row1.addView(tileRoute, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dpInt(context, 6f) })
        row1.addView(tileUnderruns, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        applyPressTilt(tileUnderruns)
        tileUnderruns.setOnClickListener { onResetUnderrunsListener?.invoke() }

        val row2 = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dpInt(context, 6f)
            }
        }
        row2.addView(tileLatency, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dpInt(context, 6f) })
        row2.addView(tileCpu, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dpInt(context, 6f) })
        row2.addView(tileThd, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        body.addView(row1)
        body.addView(row2)
        cardFrame.setMeterContent(body)
        addView(cardFrame, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun makeBadge(label: String, color: Int): TextView = TextView(context).apply {
        text = label
        setTextColor(color)
        textSize = 8.5f
        typeface = Typeface.MONOSPACE
        setTypeface(typeface, Typeface.BOLD)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dpInt(context, 7f), dpInt(context, 3f), dpInt(context, 7f), dpInt(context, 3f))
        background = createChipDrawable(context, color, 0.16f, 0.6f, 6f)
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dpInt(context, 6f)
        }
    }

    fun setOnResetUnderrunsListener(listener: () -> Unit) {
        onResetUnderrunsListener = listener
    }

    fun render(state: ProAnalysisUiState) {
        val srKhz = state.outputSampleRateHz?.let { String.format(Locale.US, "%.1fkHz", it / 1000f) } ?: "--"
        val bd = formatNullableInt(state.outputBitDepth, "bit")
        // No bit-perfect claim: only resampling (known) is asserted.
        val pathState = when {
            state.isResampling == true -> context.getString(R.string.badge_resampled)
            state.isResampling == false -> context.getString(R.string.badge_no_resample)
            else -> "--"
        }
        val readout = if (state.outputSampleRateHz == null) "-- kHz / -- bit" else "$srKhz / $bd  •  $pathState"
        cardFrame.updateHeader(readout, state.signalPathHealth, NeonWavePalette.Green)

        val bpColor = if (state.isResampling == false) NeonWavePalette.Green else NeonWavePalette.Amber
        badgeBitPerfect.text = pathState
        badgeBitPerfect.setTextColor(bpColor)
        badgeBitPerfect.background = createChipDrawable(context, bpColor, 0.16f, 0.6f, 6f)

        if (state.bluetoothCodec != null || state.bluetoothChannelMode != null) {
            badgeBtCodec.visibility = VISIBLE
            // AAC • Stereo/ستيريو • 44.1kHz • 16-bit (+ bitrate when measured);
            // unknown channel/rate/bits are dropped, never guessed.
            val badge = LanguageHelper.formatBluetoothBadge(
                context, state.bluetoothCodec, state.bluetoothChannelMode,
                state.bluetoothSampleRateHz, state.bluetoothBitsPerSample
            )
            badgeBtCodec.text = if (state.bluetoothBitrateKbps != null) {
                badge + " • " + LanguageHelper.isolate("${state.bluetoothBitrateKbps} kbps")
            } else badge
        } else {
            badgeBtCodec.visibility = GONE
        }

        if (state.isSilent && state.isPlaying) {
            badgeSilence.visibility = VISIBLE
            badgeSilence.text = context.getString(R.string.meter_silent_fmt, state.silenceDurationSec)
        } else {
            badgeSilence.visibility = GONE
        }

        val dcVal = state.dcOffsetPercent ?: 0f
        badgeDc.visibility = if (kotlin.math.abs(dcVal) > 0.35f) VISIBLE else GONE
        if (badgeDc.visibility == VISIBLE) {
            badgeDc.text = String.format(Locale.US, "DC %.2f%%", dcVal)
        }

        tileFormat.setValue(
            if (state.inputSampleRateHz == null) "--" else "${state.inputSampleRateHz / 1000}k→${(state.outputSampleRateHz ?: 0) / 1000}k",
            state.inputSampleRateHz != null
        )
        tileRoute.setValue(state.outputRouteLabel, true)
        tileUnderruns.setValue(
            state.underrunCount.toString(),
            true,
            if (state.underrunCount > 0) NeonWavePalette.ClipRed else NeonWavePalette.Green
        )
        tileLatency.setValue(formatNullableInt(state.outputLatencyMsEst, " ms"), state.outputLatencyMsEst != null)
        tileCpu.setValue(
            if (state.hasSignal) "${formatNullableFloat(state.tapCaptureCpuPercent, 1, "%")} | ${formatNullableFloat(state.dcOffsetPercent, 2, "%")}" else "--",
            state.hasSignal
        )
        tileThd.setValue(formatNullableFloat(state.estimatedThdPercent, 2, "%"), state.hasSignal)
    }
}

// =================================================================================================
// 6) HEARING SAFETY CARD (WHO/NIOSH Daily Dose EST + High-Volume Headphone Warning)
// =================================================================================================

class HearingSafetyCardView(context: Context) : LinearLayout(context) {
    private val cardFrame = MeterCardFrame(
        context = context,
        title = context.getString(R.string.meter_hearing_title),
        subtitle = context.getString(R.string.meter_hearing_subtitle),
        accentColor = NeonWavePalette.Green,
        isEstimateCard = true
    )

    private val warningBanner: TextView
    private val doseBarView = DoseProgressBarView(context)
    private val tileSpl = MetricTileView(context, context.getString(R.string.tile_estimated_spl), NeonWavePalette.Cyan, isEstimate = true)
    private val tileTimeLeft = MetricTileView(context, context.getString(R.string.tile_safe_left), NeonWavePalette.Green, isEstimate = true)
    private val tileRoute = MetricTileView(context, context.getString(R.string.tile_audio_route), NeonWavePalette.Purple)

    init {
        orientation = VERTICAL
        val body = LinearLayout(context).apply { orientation = VERTICAL }

        warningBanner = TextView(context).apply {
            visibility = GONE
            text = context.getString(R.string.hearing_warn_high)
            setTextColor(NeonWavePalette.ClipRed)
            textSize = 10f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dpInt(context, 10f), dpInt(context, 8f), dpInt(context, 10f), dpInt(context, 8f))
            background = createChipDrawable(context, NeonWavePalette.ClipRed, 0.16f, 0.72f, 10f)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dpInt(context, 8f)
            }
        }
        body.addView(warningBanner)
        body.addView(doseBarView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val tilesRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dpInt(context, 8f)
            }
        }
        tilesRow.addView(tileSpl, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dpInt(context, 6f) })
        tilesRow.addView(tileTimeLeft, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dpInt(context, 6f) })
        tilesRow.addView(tileRoute, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        body.addView(tilesRow)

        cardFrame.setMeterContent(body)
        addView(cardFrame, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun render(state: ProAnalysisUiState) {
        val hpText = if (state.headphoneConnected) context.getString(R.string.device_headphones) else state.outputRouteLabel
        val hpColor = if (state.highVolumeWarning) NeonWavePalette.ClipRed else NeonWavePalette.Cyan
        val readout = context.getString(
            R.string.readout_dose_fmt,
            LanguageHelper.isolate(String.format(Locale.US, "%.1f%%", state.dailyDosePercentEst)),
            LanguageHelper.isolate(formatNullableFloat(state.estimatedSplDb, 1, " dB SPL"))
        )
        cardFrame.updateHeader(readout, state.hearingHealth, NeonWavePalette.Green, hpText, hpColor)

        warningBanner.visibility = if (state.highVolumeWarning) VISIBLE else GONE
        doseBarView.updateDose(state.dailyDosePercentEst)

        tileSpl.setValue(formatNullableFloat(state.estimatedSplDb, 1, " dB"), state.hasSignal)
        tileTimeLeft.setValue(formatNullableInt(state.remainingSafeMinutesEst, " min"), state.hasSignal)
        tileRoute.setValue(state.outputRouteLabel, true)
    }
}

private class DoseProgressBarView(context: Context) : View(context) {
    private var dosePct = 0f
    private var cachedDoseTenths = Int.MIN_VALUE
    private var cachedDoseText = "0.0% / 100%"
    private val density = context.resources.displayMetrics.density
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NeonWavePalette.TrackBg }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = NeonWavePalette.TextSecondary
        textSize = 9.5f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val monoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.5f * density
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textAlign = Paint.Align.RIGHT
    }
    private val rect = RectF()
    private var shader: LinearGradient? = null

    fun updateDose(pct: Float) {
        if (kotlin.math.abs(pct - dosePct) < 0.05f) return
        dosePct = pct
        if (isShown) invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = dpInt(context, 30f)
        setMeasuredDimension(w, resolveSize(h, heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), 0f,
                intArrayOf(NeonWavePalette.Green, NeonWavePalette.Amber, NeonWavePalette.ClipRed),
                floatArrayOf(0f, 0.75f, 1f),
                Shader.TileMode.CLAMP
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        if (w <= 0f) return
                val color = when {
            dosePct >= 100f -> NeonWavePalette.ClipRed
            dosePct >= 75f -> NeonWavePalette.Amber
            else -> NeonWavePalette.Green
        }
        monoPaint.color = color
        val doseTenths = Math.round(dosePct * 10f)
        if (doseTenths != cachedDoseTenths) {
            cachedDoseTenths = doseTenths
            cachedDoseText = String.format(Locale.US, "%.1f%% / 100%%", doseTenths / 10f)
        }
        drawLabelValue(canvas, 0f, w, dpToPx(context, 10f), density, labelPaint,
            context.getString(R.string.dose_budget_label), monoPaint, cachedDoseText)

        val top = dpToPx(context, 15f)
        val bh = dpToPx(context, 11f)
        rect.set(0f, top, w, top + bh)
        canvas.drawRoundRect(rect, bh * 0.5f, bh * 0.5f, trackPaint)
        val norm = (dosePct / 100f).coerceIn(0f, 1f)
        if (norm > 0.01f) {
            fillPaint.shader = shader
            rect.set(0f, top, w * norm, top + bh)
            canvas.drawRoundRect(rect, bh * 0.5f, bh * 0.5f, fillPaint)
            fillPaint.shader = null
        }
    }
}
