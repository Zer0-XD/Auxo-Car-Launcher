package com.zero.dashflow

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Speed as a lit dial, or as a plain large number over a bar. */
class SpeedView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    var max = 220
    var limit = 0
    var unit = "km/h"
    var accent = Color.BLUE
    var dial = true

    private var target: Float? = null
    private var shown = 0f
    private var animator: ValueAnimator? = null

    /** Start-up sweep: the needle runs to full scale and back. */
    private var sweep = 0f

    private val primary = context.getColor(R.color.text_primary)
    private val secondary = context.getColor(R.color.text_secondary)
    private val track = context.getColor(R.color.surface_alt)
    private val alert = context.getColor(R.color.alert)
    private val density = resources.displayMetrics.density

    private val digits = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = resources.getFont(R.font.figtree_light)
        fontFeatureSettings = "tnum" // Equal-width digits, so the number does not jitter.
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = resources.getFont(R.font.figtree_regular)
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arc = RectF()
    private val turn = Matrix()

    /** Null while there is no speed source. */
    fun show(speed: Float?) {
        val had = target
        target = speed
        contentDescription = speed?.let { "${it.roundToInt()} $unit" }
        animator?.cancel()
        if (speed == null || had == null) {
            shown = speed ?: 0f
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(shown, speed).apply {
            duration = 450
            interpolator = LinearInterpolator()
            addUpdateListener {
                shown = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun playSweep() {
        ValueAnimator.ofFloat(0f, 1f, 0f).apply {
            duration = 1700
            startDelay = 250
            interpolator = EASE_IN_OUT
            addUpdateListener {
                sweep = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val over = limit > 0 && shown > limit
        if (dial) drawDial(canvas, over) else drawDigital(canvas, over)
        if (limit > 0) drawLimitSign(canvas)
    }

    private fun number() = if (target == null) "–" else shown.roundToInt().toString()

    private fun drawDial(canvas: Canvas, over: Boolean) {
        val w = width.toFloat()
        val h = height.toFloat()
        val edge = 10 * density
        val r = min(w / 2 - edge, (h - edge) / 1.36f)
        val cx = w / 2
        val cy = edge + r + (h - edge - r * 1.36f) / 2
        arc.set(cx - r, cy - r, cx + r, cy + r)
        val tint = if (over) alert else accent

        line.shader = null
        line.strokeWidth = 3 * density
        line.color = track
        canvas.drawArc(arc, START, SWEEP, false, line)

        // Ticks, with a number at every other one.
        val step = if (max > 220) 40 else 20
        for (value in 0..max step step) {
            val angle = Math.toRadians((START + SWEEP * value / max).toDouble())
            val major = value / step % 2 == 0
            val outer = r - 8 * density
            val inner = outer - (if (major) 8 else 5) * density
            line.strokeWidth = (if (major) 1.8f else 1.2f) * density
            line.color = if (value <= shown && target != null) tint else secondary
            canvas.drawLine(
                cx + cos(angle).toFloat() * inner, cy + sin(angle).toFloat() * inner,
                cx + cos(angle).toFloat() * outer, cy + sin(angle).toFloat() * outer, line,
            )
            if (major && r > 100 * density) {
                label.textSize = 11 * density
                label.color = secondary
                val place = inner - 12 * density
                canvas.drawText(
                    value.toString(), cx + cos(angle).toFloat() * place,
                    cy + sin(angle).toFloat() * place + 4 * density, label,
                )
            }
        }

        val share = maxOf(min(shown / max, 1f), sweep)
        if (share > 0.004f) {
            val angle = SWEEP * share
            turn.setRotate(START - 4, cx, cy)
            line.shader = SweepGradient(
                cx, cy,
                intArrayOf(tint.withAlpha(0.15f), tint, tint),
                floatArrayOf(0f, (angle + 4) / 360f, 1f),
            ).apply { setLocalMatrix(turn) }
            for ((width, alpha) in GLOW) {
                line.strokeWidth = width * density
                line.alpha = alpha
                canvas.drawArc(arc, START, angle, false, line)
            }
            line.shader = null
            line.alpha = 255
            // Needle: a bright tick crossing the arc.
            val at = Math.toRadians((START + angle).toDouble())
            line.strokeWidth = 3.5f * density
            line.color = primary
            canvas.drawLine(
                cx + cos(at).toFloat() * (r - 13 * density),
                cy + sin(at).toFloat() * (r - 13 * density),
                cx + cos(at).toFloat() * (r + 4 * density),
                cy + sin(at).toFloat() * (r + 4 * density), line,
            )
        }

        val size = r * 0.74f
        digits.textSize = size
        digits.color = if (over) alert else primary
        canvas.drawText(number(), cx, cy + size * 0.24f, digits)
        label.textSize = maxOf(r * 0.12f, 12 * density)
        label.color = secondary
        canvas.drawText(unit, cx, cy + size * 0.24f + label.textSize * 1.6f, label)
    }

    private fun drawDigital(canvas: Canvas, over: Boolean) {
        val w = width.toFloat()
        val h = height.toFloat()
        val bar = 6 * density
        val size = min(h * 0.78f, w * 0.42f)
        val unitSize = size * 0.17f
        val block = size * 0.72f + unitSize * 1.7f
        val top = (h - bar - block) / 2
        digits.textSize = size
        digits.color = if (over) alert else primary
        canvas.drawText(number(), w / 2, top + size * 0.72f, digits)
        label.textSize = unitSize
        label.color = secondary
        canvas.drawText(unit, w / 2, top + block, label)

        val barTop = h - bar
        fill.shader = null
        fill.color = track
        canvas.drawRoundRect(0f, barTop, w, h, bar / 2, bar / 2, fill)
        val filled = w * maxOf(min(shown / max, 1f), sweep)
        if (filled > 1) {
            val tint = if (over) alert else accent
            fill.shader = LinearGradient(
                0f, 0f, filled, 0f, tint.withAlpha(0.35f), tint, Shader.TileMode.CLAMP,
            )
            canvas.drawRoundRect(0f, barTop, maxOf(filled, bar), h, bar / 2, bar / 2, fill)
        }
    }

    private fun drawLimitSign(canvas: Canvas) {
        val radius = 21 * density
        val cx = width - radius
        fill.shader = null
        fill.color = Color.WHITE
        canvas.drawCircle(cx, radius, radius, fill)
        line.strokeWidth = 4 * density
        line.color = 0xFFD9263C.toInt()
        canvas.drawCircle(cx, radius, radius - 2 * density, line)
        label.color = 0xFF14161A.toInt()
        label.textSize = 15 * density
        canvas.drawText(limit.toString(), cx, radius + 5.5f * density, label)
    }

    private companion object {
        const val START = 160f
        const val SWEEP = 220f

        /** Widths and opacities stacked to look like light spilling from the arc. */
        val GLOW = listOf(20f to 22, 12f to 46, 5f to 255)
    }
}
