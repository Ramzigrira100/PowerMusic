package com.powermusic.proanalysis.theme

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import com.powermusic.proanalysis.model.MeterHealthState
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object NeonWavePalette {
    val DeepNavy: Int = Color.parseColor("#060913")
    val CardNavyTop: Int = Color.parseColor("#CC121B2E")
    val CardNavyBottom: Int = Color.parseColor("#E6090E1B")
    val WellNavy: Int = Color.parseColor("#FF070C17")
    val SpecularEdge: Int = Color.parseColor("#55E2F4FF")

    val Cyan: Int = Color.parseColor("#35E0FF")
    val Magenta: Int = Color.parseColor("#FF4FD8")
    val Purple: Int = Color.parseColor("#9B6BFF")
    val Amber: Int = Color.parseColor("#FFB02E")
    val Green: Int = Color.parseColor("#4CFF8A")
    val PeakOrange: Int = Color.parseColor("#FF8A1E")
    val ClipRed: Int = Color.parseColor("#FF3B5C")

    val TextPrimary: Int = Color.parseColor("#F1F5FF")
    val TextSecondary: Int = Color.parseColor("#94A3B8")
    val TextMuted: Int = Color.parseColor("#5B6B82")
    val TrackBg: Int = Color.parseColor("#24334D")
    val GridLine: Int = Color.parseColor("#1D2C45")
    val EstBadgeBg: Int = Color.parseColor("#2EFFB02E")
}

fun MeterHealthState.toColorInt(): Int = when (this) {
    MeterHealthState.NO_SIGNAL -> NeonWavePalette.TextMuted
    MeterHealthState.OK -> NeonWavePalette.Green
    MeterHealthState.WARN -> NeonWavePalette.Amber
    MeterHealthState.PEAK -> NeonWavePalette.PeakOrange
    MeterHealthState.CLIP -> NeonWavePalette.ClipRed
}

fun MeterHealthState.toLabel(): String = when (this) {
    MeterHealthState.NO_SIGNAL -> "NO SIGNAL"
    MeterHealthState.OK -> "OK"
    MeterHealthState.WARN -> "WARN"
    MeterHealthState.PEAK -> "PEAK"
    MeterHealthState.CLIP -> "CLIP"
}

fun withAlpha(color: Int, alphaFraction: Float): Int {
    val a = (alphaFraction.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
    return (color and 0x00FFFFFF) or (a shl 24)
}

fun dpToPx(context: Context, dp: Float): Float =
    dp * context.resources.displayMetrics.density

fun dpInt(context: Context, dp: Float): Int =
    (dp * context.resources.displayMetrics.density).toInt()

fun formatNullableFloat(value: Float?, decimals: Int = 1, suffix: String = ""): String {
    if (value == null || !java.lang.Float.isFinite(value)) return "--"
    // Manual fixed-point formatting: String.format is comparatively expensive
    // and this runs for every meter readout on every analysis frame.
    val scale = when (decimals) {
        0 -> 1
        1 -> 10
        2 -> 100
        else -> return String.format(Locale.US, "%.${decimals}f", value) + suffix
    }
    val scaled = Math.round(value * scale)
    val sign = if (scaled < 0 || (scaled == 0 && value < 0f)) "-" else ""
    val absScaled = kotlin.math.abs(scaled)
    val formatted = if (decimals == 0) {
        "$sign$absScaled"
    } else {
        val frac = (absScaled % scale).toString().padStart(decimals, '0')
        "$sign${absScaled / scale}.$frac"
    }
    return if (suffix.isEmpty()) formatted else "$formatted$suffix"
}

fun formatNullableInt(value: Int?, suffix: String = ""): String {
    if (value == null) return "--"
    return if (suffix.isEmpty()) "$value" else "$value$suffix"
}

/**
 * Applies NeonWave's layered 3D-glass panel background with specular top border & accent glow.
 */
fun applyGlassPanel(
    view: View,
    glowColor: Int = NeonWavePalette.Cyan,
    cornerRadiusDp: Float = 18f,
    borderAlpha: Float = 0.45f
) {
    val density = view.resources.displayMetrics.density
    val gd = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(NeonWavePalette.CardNavyTop, NeonWavePalette.CardNavyBottom)
    ).apply {
        cornerRadius = cornerRadiusDp * density
        setStroke((1.1f * density).toInt().coerceAtLeast(1), withAlpha(glowColor, borderAlpha))
    }
    view.background = gd
    view.clipToOutline = true
}

fun createChipDrawable(
    context: Context,
    accentColor: Int,
    fillAlpha: Float = 0.14f,
    borderAlpha: Float = 0.6f,
    cornerDp: Float = 7f
): GradientDrawable {
    val density = context.resources.displayMetrics.density
    return GradientDrawable().apply {
        setColor(withAlpha(accentColor, fillAlpha))
        cornerRadius = cornerDp * density
        setStroke((1f * density).toInt().coerceAtLeast(1), withAlpha(accentColor, borderAlpha))
    }
}

fun createWellDrawable(
    context: Context,
    borderColor: Int = NeonWavePalette.GridLine,
    cornerDp: Float = 10f
): GradientDrawable {
    val density = context.resources.displayMetrics.density
    return GradientDrawable().apply {
        setColor(NeonWavePalette.WellNavy)
        cornerRadius = cornerDp * density
        setStroke((1f * density).toInt().coerceAtLeast(1), borderColor)
    }
}

/**
 * Springy press-tilt touch feedback matching NeonWave's hardware button tactile physics.
 */
@SuppressLint("ClickableViewAccessibility")
fun applyPressTilt(view: View) {
    view.setOnTouchListener { v, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                v.animate()
                    .scaleX(0.97f)
                    .scaleY(0.97f)
                    .rotationX(2.5f)
                    .setDuration(80L)
                    .start()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                v.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .rotationX(0f)
                    .setInterpolator(OvershootInterpolator(1.6f))
                    .setDuration(180L)
                    .start()
            }
        }
        false
    }
}

/**
 * Zero-allocation Canvas helper for rendering NeonWave rotary ring knobs inside custom Views.
 */
class NeonRotaryDialDrawer(context: Context) {
    private val density = context.resources.displayMetrics.density

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = NeonWavePalette.TrackBg
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = NeonWavePalette.WellNavy
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = NeonWavePalette.TextSecondary
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val arcRect = RectF()

    fun drawDial(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        normalizedValue: Float,
        label: String,
        valueText: String,
        accentColor: Int,
        hasSignal: Boolean
    ) {
        val strokeW = (4.2f * density).coerceAtLeast(2.5f)
        val innerR = (radius - strokeW * 1.4f).coerceAtLeast(6f)
        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        trackPaint.strokeWidth = strokeW
        canvas.drawArc(arcRect, 135f, 270f, false, trackPaint)

        val clamped = normalizedValue.coerceIn(0f, 1f)
        if (hasSignal && clamped > 0.005f) {
            arcPaint.strokeWidth = strokeW
            arcPaint.color = accentColor
            canvas.drawArc(arcRect, 135f, 270f * clamped, false, arcPaint)
        }

        canvas.drawCircle(cx, cy, innerR, facePaint)
        ringPaint.strokeWidth = 1f * density
        ringPaint.color = withAlpha(accentColor, if (hasSignal) 0.48f else 0.16f)
        canvas.drawCircle(cx, cy, innerR, ringPaint)

        val angleDeg = 135f + 270f * (if (hasSignal) clamped else 0f)
        val rad = (angleDeg * PI / 180.0).toFloat()
        val x0 = cx + cos(rad) * (innerR * 0.38f)
        val y0 = cy + sin(rad) * (innerR * 0.38f)
        val x1 = cx + cos(rad) * (innerR * 0.86f)
        val y1 = cy + sin(rad) * (innerR * 0.86f)
        needlePaint.strokeWidth = 2f * density
        needlePaint.color = if (hasSignal) accentColor else NeonWavePalette.TextMuted
        canvas.drawLine(x0, y0, x1, y1, needlePaint)

        valuePaint.textSize = (radius * 0.37f).coerceIn(9.5f * density, 13f * density)
        valuePaint.color = if (hasSignal) NeonWavePalette.TextPrimary else NeonWavePalette.TextMuted
        canvas.drawText(valueText, cx, cy + valuePaint.textSize * 0.34f, valuePaint)

        labelPaint.textSize = (8.5f * density)
        canvas.drawText(label, cx, cy + radius + strokeW + 9f * density, labelPaint)
    }
}

/**
 * Standard NeonWave Pro Analysis card shell with specular top highlight, title, subtitle,
 * live numeric readout, [EST] badge when modeled, optional extra status chip, and health chip.
 */
class MeterCardFrame(
    context: Context,
    title: String,
    subtitle: String,
    accentColor: Int,
    private val isEstimateCard: Boolean = false
) : LinearLayout(context) {

    private val readoutView: TextView
    private val healthChip: TextView
    private val extraChip: TextView
    private val contentSlot: LinearLayout
    private val specularPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var currentGlowColor: Int = accentColor
    private var lastReadout: String? = null
    private var lastHealth: MeterHealthState? = null
    private var lastExtraText: String? = null
    private var lastExtraColor: Int = Int.MIN_VALUE

    init {
        orientation = VERTICAL
        setWillNotDraw(false)
        val pad = dpInt(context, 14f)
        setPadding(pad, pad, pad, pad)
        applyGlassPanel(this, accentColor, 18f, 0.45f)
        applyPressTilt(this)

        // Header row: Left (Title + Subtitle) | Right (Chips)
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
            text = title
            setTextColor(NeonWavePalette.TextPrimary)
            textSize = 12f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.06f
            maxLines = 1
        }
        val subtitleTv = TextView(context).apply {
            text = subtitle
            setTextColor(NeonWavePalette.TextSecondary)
            textSize = 10f
            maxLines = 2
        }
        titleCol.addView(titleTv)
        titleCol.addView(subtitleTv)

        val chipRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        if (isEstimateCard) {
            val estTv = TextView(context).apply {
                text = "EST"
                setTextColor(NeonWavePalette.Amber)
                textSize = 9f
                typeface = Typeface.MONOSPACE
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dpInt(context, 6f), dpInt(context, 2f), dpInt(context, 6f), dpInt(context, 2f))
                background = createChipDrawable(context, NeonWavePalette.Amber, 0.16f, 0.65f, 6f)
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dpInt(context, 5f)
                }
            }
            chipRow.addView(estTv)
        }

        extraChip = TextView(context).apply {
            visibility = GONE
            textSize = 9f
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dpInt(context, 6f), dpInt(context, 2f), dpInt(context, 6f), dpInt(context, 2f))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dpInt(context, 5f)
            }
        }
        chipRow.addView(extraChip)

        healthChip = TextView(context).apply {
            text = "NO SIGNAL"
            setTextColor(NeonWavePalette.TextMuted)
            textSize = 9.5f
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dpInt(context, 7f), dpInt(context, 2.5f), dpInt(context, 7f), dpInt(context, 2.5f))
            background = createChipDrawable(context, NeonWavePalette.TextMuted, 0.14f, 0.55f, 6f)
        }
        chipRow.addView(healthChip)

        headerRow.addView(titleCol)
        headerRow.addView(chipRow)
        addView(headerRow)

        readoutView = TextView(context).apply {
            text = "--"
            setTextColor(NeonWavePalette.TextMuted)
            textSize = 14.5f
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dpInt(context, 7f), 0, dpInt(context, 8f))
            maxLines = 1
        }
        addView(readoutView)

        contentSlot = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        addView(contentSlot)
    }

    fun setMeterContent(view: View) {
        contentSlot.removeAllViews()
        contentSlot.addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun updateHeader(
        readout: String,
        health: MeterHealthState,
        accentColor: Int,
        extraText: String? = null,
        extraColor: Int = accentColor
    ) {
        val stateColor = health.toColorInt()
        val glow = if (health == MeterHealthState.CLIP || health == MeterHealthState.PEAK) stateColor else accentColor
        if (glow != currentGlowColor) {
            currentGlowColor = glow
            applyGlassPanel(this, glow, 18f, if (health == MeterHealthState.CLIP) 0.72f else 0.45f)
        }

        if (lastReadout != readout) {
            lastReadout = readout
            readoutView.text = readout
        }
        readoutView.setTextColor(if (health == MeterHealthState.NO_SIGNAL) NeonWavePalette.TextMuted else accentColor)

        if (lastHealth != health) {
            lastHealth = health
            healthChip.text = health.toLabel()
            healthChip.setTextColor(stateColor)
            healthChip.background = createChipDrawable(context, stateColor, 0.15f, 0.65f, 6f)
        }

        if (!extraText.isNullOrEmpty()) {
            extraChip.visibility = VISIBLE
            if (lastExtraText != extraText || lastExtraColor != extraColor) {
                lastExtraText = extraText
                lastExtraColor = extraColor
                extraChip.text = extraText
                extraChip.setTextColor(extraColor)
                extraChip.background = createChipDrawable(context, extraColor, 0.15f, 0.65f, 6f)
            }
        } else {
            lastExtraText = null
            extraChip.visibility = GONE
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            specularPaint.shader = LinearGradient(
                0f, 0f, w.toFloat(), 0f,
                intArrayOf(Color.TRANSPARENT, NeonWavePalette.SpecularEdge, Color.TRANSPARENT),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            specularPaint.strokeWidth = dpToPx(context, 1.3f)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val inset = dpToPx(context, 16f)
        val y = dpToPx(context, 1.2f)
        if (width > inset * 2f) {
            canvas.drawLine(inset, y, width - inset, y, specularPaint)
        }
    }
}
