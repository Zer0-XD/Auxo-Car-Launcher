package com.zero.dashflow

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.animation.Interpolator
import java.util.Calendar
import java.util.concurrent.Executor
import kotlin.math.min

/**
 * Entrance sequence, drawn on one timeline: a line of light opens, the car appears as a
 * silhouette, its headlights flash, light runs over the paint, then the greeting. At the
 * end the car flies into its place on the dashboard. Tap to skip.
 */
@SuppressLint("ViewConstructor")
class Intro(
    context: Context,
    private val night: Boolean,
    private val home: CarView,
    private val onReveal: () -> Unit,
) : View(context) {
    private val settings = Settings(context)
    private val sound = WelcomeSound(context.applicationContext)
    private val ambient = Ambient.of(settings).color(night)
    private val density = resources.displayMetrics.density

    private var art: CarArt? = null
    private var logo: Bitmap? = null
    private var carName = ""
    private var startedAt = 0L
    private var leavingAt = 0L
    private var flightFrom: RectF? = null
    private val flightTo = RectF()
    private var done = false

    private val backdrop = Paint()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val badge = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = resources.getFont(R.font.figtree_light)
        color = context.getColor(R.color.text_primary)
    }
    private val subtitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = resources.getFont(R.font.figtree_regular)
        color = context.getColor(R.color.text_secondary)
        letterSpacing = 0.12f
    }
    private val place = RectF()
    private val box = RectF()

    init {
        isClickable = true
        setOnClickListener { leave() }
    }

    fun start(executor: Executor) {
        executor.execute {
            val loaded = runCatching {
                val car = CarLibrary.selected(context, settings)
                val brand = CarLibrary.brandKey(car, settings)
                val art = CarLibrary.art(context, settings)
                val logo = CarLibrary.logo(context, brand)
                post {
                    this.art = art
                    this.logo = logo
                    carName = settings.carName.ifEmpty { if (settings.ownPicture) "" else car.title }
                    startedAt = SystemClock.uptimeMillis()
                    postDelayed(::leave, LENGTH_MS)
                    invalidate()
                }
                brand
            }.getOrNull()
            if (loaded == null) post(::leave)
            else if (settings.greetingVoice) sound.prepareAndPlay(loaded, settings.driverName)
        }
    }

    fun release() {
        done = true
        sound.release()
    }

    private fun leave() {
        if (done || leavingAt > 0) return
        leavingAt = SystemClock.uptimeMillis()
        flightFrom = RectF(place)
        home.carPlace()?.let { target ->
            val here = IntArray(2).also(::getLocationInWindow)
            val there = IntArray(2).also(home::getLocationInWindow)
            flightTo.set(target)
            flightTo.offset((there[0] - here[0]).toFloat(), (there[1] - here[1]).toFloat())
        }
        onReveal()
        invalidate()
    }

    private fun finish() {
        if (done) return
        done = true
        home.carVisible = true
        post { (parent as? ViewGroup)?.removeView(this) }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val now = SystemClock.uptimeMillis()
        val t = if (startedAt == 0L) 0f else (now - startedAt).toFloat()
        val exit = if (leavingAt == 0L) 0f else part((now - leavingAt).toFloat(), 0f, EXIT_MS)
        val fade = 1f - EASE_OUT.getInterpolation(min(1f, exit * 1.5f))

        drawStage(canvas, w, h, t, 1f - part(exit, 0.1f, 0.75f))
        drawLine(canvas, w, h, t, fade)
        drawCar(canvas, w, h, t, exit)
        drawWords(canvas, w, h, t, fade)

        if (exit >= 1f) finish()
        else if (startedAt > 0 || leavingAt > 0) postInvalidateOnAnimation()
    }

    private fun drawStage(canvas: Canvas, w: Float, h: Float, t: Float, alpha: Float) {
        backdrop.shader = LinearGradient(
            0f, 0f, 0f, h,
            if (night) intArrayOf(
                0xFF07090C.toInt(), 0xFF12171E.toInt(), 0xFF0B0E12.toInt(), 0xFF040506.toInt(),
            ) else intArrayOf(
                0xFFE6EAEF.toInt(), 0xFFFFFFFF.toInt(), 0xFFE3E7EC.toInt(), 0xFFCDD3DA.toInt(),
            ),
            floatArrayOf(0f, 0.6f, 0.66f, 1f), Shader.TileMode.CLAMP,
        )
        backdrop.alpha = (alpha * 255).toInt()
        canvas.drawRect(0f, 0f, w, h, backdrop)

        val glow = ease(t, 500f, 2400f) * alpha
        if (glow > 0f) {
            paint.alpha = 255
            paint.shader = RadialGradient(
                w / 2, h * 0.52f, w * (0.25f + 0.25f * glow),
                intArrayOf(ambient.withAlpha(glow * if (night) 0.36f else 0.16f), ambient.withAlpha(0f)),
                null, Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, w, h, paint)
        }
    }

    private fun drawLine(canvas: Canvas, w: Float, h: Float, t: Float, fade: Float) {
        val open = ease(t, 0f, 1100f, EASE_IN_OUT)
        if (open <= 0f) return
        val alpha = (1f - 0.65f * ease(t, 1200f, 2400f)) * fade
        val half = w * 0.46f * open
        val y = h * FLOOR
        fun bar(thickness: Float, strength: Float) {
            paint.shader = LinearGradient(
                w / 2 - half, 0f, w / 2 + half, 0f,
                intArrayOf(
                    ambient.withAlpha(0f), ambient.withAlpha(alpha * strength), ambient.withAlpha(0f),
                ),
                null, Shader.TileMode.CLAMP,
            )
            canvas.drawRect(w / 2 - half, y - thickness, w / 2 + half, y + thickness, paint)
        }
        bar(9 * density, 0.10f)
        bar(4 * density, 0.22f)
        bar(0.9f * density, 1f)
    }

    private fun drawCar(canvas: Canvas, w: Float, h: Float, t: Float, exit: Float) {
        val art = art ?: return
        art.fit(w, h, 0.56f, 0.5f, FLOOR, place)
        // A slow push-in keeps the picture alive for the whole sequence.
        val zoom = 1.1f - 0.1f * EASE_OUT.getInterpolation(part(t, 400f, LENGTH_MS.toFloat()))
        val cx = place.centerX() + 26 * density * (1f - ease(t, 400f, 3000f))
        val halfWidth = place.width() * zoom / 2
        place.set(cx - halfWidth, place.bottom - place.height() * zoom, cx + halfWidth, place.bottom)

        val from = flightFrom
        if (from != null && !flightTo.isEmpty && !from.isEmpty) {
            val p = EASE_IN_OUT.getInterpolation(exit)
            place.set(
                mix(from.left, flightTo.left, p), mix(from.top, flightTo.top, p),
                mix(from.right, flightTo.right, p), mix(from.bottom, flightTo.bottom, p),
            )
        }
        val lit = maxOf(0.1f * ease(t, 500f, 1400f) + 0.9f * ease(t, 1500f, 2700f), part(exit, 0f, 0.3f))
        art.draw(
            canvas, place,
            alpha = maxOf(ease(t, 450f, 1200f), part(exit, 0f, 0.3f)),
            light = lit,
            beam = maxOf(headlights(t), 0.8f * part(exit, 0f, 0.3f)) * if (night) 1f else 0.7f,
            sheen = part(t, 1800f, 3300f),
            reflection = if (night) 0.9f else 0.55f,
        )
    }

    /** Unlock flash: two quick blinks, then steady. */
    private fun headlights(t: Float): Float = when {
        t < 1150 -> 0f
        t < 1300 -> (t - 1150) / 150
        t < 1420 -> 1f - (t - 1300) / 120
        t < 1560 -> (t - 1420) / 140
        t < 1700 -> 1f - (t - 1560) / 140
        else -> ease(t, 1900f, 2600f)
    }

    private fun drawWords(canvas: Canvas, w: Float, h: Float, t: Float, fade: Float) {
        logo?.let { logo ->
            val shown = ease(t, 2100f, 3000f)
            val scale = min(w * 0.16f / logo.width, h * 0.1f / logo.height) * (0.9f + 0.1f * shown)
            val half = logo.width * scale / 2
            val top = h * 0.09f
            box.set(w / 2 - half, top, w / 2 + half, top + logo.height * scale)
            badge.alpha = (shown * fade * 255).toInt()
            badge.colorFilter = if (night) null else DAY_LOGO
            canvas.drawBitmap(logo, null, box, badge)
        }
        val shown = ease(t, 2500f, 3500f)
        title.textSize = h * 0.066f
        title.letterSpacing = 0.22f * (1f - shown) // The letters draw together as they appear.
        title.alpha = (shown * fade * 255).toInt()
        canvas.drawText(greeting(), w / 2, h * 0.895f, title)
        subtitle.textSize = h * 0.027f
        subtitle.alpha = (ease(t, 3000f, 3900f) * fade * 255).toInt()
        canvas.drawText(carName.uppercase(), w / 2, h * 0.948f, subtitle)
    }

    private fun greeting(): String {
        val part = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 4..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            else -> "Good evening"
        }
        return if (settings.driverName.isEmpty()) part else "$part, ${settings.driverName}"
    }

    private fun part(value: Float, from: Float, to: Float) =
        ((value - from) / (to - from)).coerceIn(0f, 1f)

    private fun ease(value: Float, from: Float, to: Float, curve: Interpolator = EASE_OUT) =
        curve.getInterpolation(part(value, from, to))

    private fun mix(a: Float, b: Float, p: Float) = a + (b - a) * p

    private companion object {
        const val LENGTH_MS = 5600L
        const val EXIT_MS = 900f
        const val FLOOR = 0.74f
        val DAY_LOGO = ColorMatrixColorFilter(
            ColorMatrix().apply { setScale(0.5f, 0.52f, 0.56f, 1f) },
        )
    }
}
