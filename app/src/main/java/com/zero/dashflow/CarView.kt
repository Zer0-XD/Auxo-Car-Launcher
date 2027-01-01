package com.zero.dashflow

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.view.ViewOutlineProvider
import kotlin.math.min

/** The driver's car in a showroom: bright by day, lit by the ambient light at night. */
class CarView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    var night = true
    var ambient = Ambient.BLUE.color(true)

    /** Lights streaks on the floor while driving, if motion effects are on. */
    var motion = false
    var kmh = 0f
        set(value) {
            val wasStill = field < MOVING
            field = value
            if (motion && wasStill && value >= MOVING) {
                lastFrame = SystemClock.uptimeMillis()
                postInvalidateOnAnimation()
            }
        }

    /** Hidden while the intro flies its own car into this place. */
    var carVisible = true
        set(value) {
            field = value
            invalidate()
        }

    /** On the lights screen: how strongly the LED strip under the car glows. Negative = not shown. */
    var strip = -1f

    private var art: CarArt? = null
    private var logo: Bitmap? = null
    private var title = ""
    private var travelled = 0f
    private var lastFrame = 0L

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val badge = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 15 * density
        typeface = resources.getFont(R.font.figtree_regular)
        textAlign = Paint.Align.RIGHT
    }
    private val place = RectF()
    private val box = RectF()

    init {
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, 22 * density)
        }
        clipToOutline = true
    }

    fun show(art: CarArt?, logo: Bitmap?, title: String) {
        this.art = art
        this.logo = logo
        this.title = title
        contentDescription = title
        invalidate()
    }

    /** Where the car is drawn, in this view's coordinates. Null before loading and layout. */
    fun carPlace(): RectF? {
        val art = art ?: return null
        if (width == 0) return null
        art.fit(width.toFloat(), height.toFloat(), 0.84f, 0.66f, 0.86f, place)
        return place
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        drawShowroom(canvas, w, h)
        if (motion && kmh >= MOVING) drawStreaks(canvas, w, h)

        val art = art
        val spot = carPlace()
        if (art != null && spot != null && carVisible) {
            art.draw(
                canvas, spot,
                beam = if (night) 0.8f else 0f,
                reflection = if (night) 0.9f else 0.55f,
            )
        }
        val pad = 14 * density
        logo?.let { logo ->
            val scale = min(60 * density / logo.width, 24 * density / logo.height)
            box.set(pad, pad, pad + logo.width * scale, pad + logo.height * scale)
            badge.colorFilter = if (night) null else DAY_LOGO
            canvas.drawBitmap(logo, null, box, badge)
        }
        if (title.isNotEmpty()) {
            text.color = if (night) 0xFFC9CED6.toInt() else 0xFF4A515B.toInt()
            canvas.drawText(title, w - pad, pad + text.textSize, text)
        }
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = density
        paint.color = if (night) 0x1FFFFFFF else 0x14000000
        canvas.drawRoundRect(
            density / 2, density / 2, w - density / 2, h - density / 2,
            22 * density, 22 * density, paint,
        )
        paint.style = Paint.Style.FILL
    }

    private fun drawShowroom(canvas: Canvas, w: Float, h: Float) {
        // Wall, horizon and floor in one gradient.
        paint.shader = LinearGradient(
            0f, 0f, 0f, h,
            if (night) intArrayOf(
                0xFF10141A.toInt(), 0xFF1B212A.toInt(), 0xFF12161C.toInt(), 0xFF090B0E.toInt(),
            ) else intArrayOf(
                0xFFE9EDF2.toInt(), 0xFFFFFFFF.toInt(), 0xFFE4E8ED.toInt(), 0xFFCFD5DC.toInt(),
            ),
            floatArrayOf(0f, 0.58f, 0.66f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = RadialGradient(
            w * 0.52f, h * 0.5f, w * 0.55f,
            intArrayOf(ambient.withAlpha(haze()), ambient.withAlpha(0f)),
            null, Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        if (strip > 0f) drawStrip(canvas, w, h)
    }

    private fun haze() = when {
        strip >= 0f -> strip * 0.6f
        night -> 0.34f
        else -> 0.13f
    }

    /** A lit line where wall meets floor, with its light spilling both ways. */
    private fun drawStrip(canvas: Canvas, w: Float, h: Float) {
        val y = h * 0.62f
        val spread = h * 0.3f
        val clear = ambient.withAlpha(0f)
        paint.shader = LinearGradient(
            0f, y - spread, 0f, y + spread,
            intArrayOf(clear, ambient.withAlpha(0.55f * strip), clear), null, Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, y - spread, w, y + spread, paint)
        paint.shader = null
        paint.color = ambient.withAlpha(strip)
        canvas.drawRect(0f, y - 2 * density, w, y + 2 * density, paint)
        paint.color = 0xFFFFFFFF.toInt().withAlpha(0.75f * strip)
        canvas.drawRect(0f, y - density / 2, w, y + density / 2, paint)
        paint.color = 0xFF000000.toInt()
    }

    private fun drawStreaks(canvas: Canvas, w: Float, h: Float) {
        val now = SystemClock.uptimeMillis()
        travelled += (now - lastFrame).coerceAtMost(100) / 1000f * (0.25f + kmh / 90f)
        lastFrame = now
        canvas.save()
        canvas.rotate(-7f, w / 2, h * 0.8f) // Along the line through the wheels.
        for (i in 0 until STREAKS) {
            val lane = h * (0.72f + 0.085f * i)
            val length = w * (0.28f + 0.07f * (i % 3))
            val x = ((travelled * (1f + 0.18f * i) + i * 0.37f) % 1f) * (w + length * 2) - length
            paint.shader = LinearGradient(
                x, 0f, x + length, 0f,
                intArrayOf(ambient.withAlpha(0f), ambient.withAlpha(0.5f), ambient.withAlpha(0f)),
                null, Shader.TileMode.CLAMP,
            )
            canvas.drawRect(x, lane, x + length, lane + 1.5f * density, paint)
        }
        canvas.restore()
        postInvalidateDelayed(FRAME_MS)
    }

    private companion object {
        const val MOVING = 3f
        const val STREAKS = 4
        const val FRAME_MS = 33L

        /** The chrome badges are too pale on a white wall. */
        val DAY_LOGO = ColorMatrixColorFilter(
            ColorMatrix().apply { setScale(0.5f, 0.52f, 0.56f, 1f) },
        )
    }
}
