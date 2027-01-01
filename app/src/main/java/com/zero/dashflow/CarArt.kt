package com.zero.dashflow

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.max

/** A cut-out car with the shadow, reflection and lights that place it on a floor. */
class CarArt(val car: Bitmap, private val lamps: List<Float>) {
    private val image = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val effect = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val target = RectF()
    private val matrix = Matrix()

    /** Blurred lower body at reduced size. It follows the wheels, so the car never floats. */
    private val shadow: Bitmap
    private val mirror: Bitmap

    init {
        val w = max(1, car.width / SHRINK)
        val h = max(1, car.height / SHRINK)
        val small = Bitmap.createScaledBitmap(car, w, h, true)
        val pad = w / 12
        shadow = Bitmap.createBitmap(w + pad * 2, h + pad * 2, Bitmap.Config.ARGB_8888)
        val offset = IntArray(2)
        val blur = Paint().apply { maskFilter = BlurMaskFilter(w / 32f, BlurMaskFilter.Blur.NORMAL) }
        val outline = small.extractAlpha(blur, offset)
        Canvas(shadow).apply {
            drawBitmap(
                outline, (pad + offset[0]).toFloat(), (pad + offset[1]).toFloat(),
                Paint().apply { color = Color.BLACK },
            )
            // Only the part near the ground casts this shadow.
            drawRect(0f, 0f, shadow.width.toFloat(), shadow.height.toFloat(), Paint().apply {
                shader = LinearGradient(
                    0f, pad + h * 0.45f, 0f, pad + h * 0.8f,
                    Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP,
                )
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            })
        }

        mirror = Bitmap.createBitmap(car.width / 2, car.height / 5, Bitmap.Config.ARGB_8888)
        Canvas(mirror).apply {
            val flip = Matrix().apply {
                setScale(0.5f, -0.5f)
                postTranslate(0f, car.height / 2f)
            }
            drawBitmap(car, flip, image)
            drawRect(0f, 0f, mirror.width.toFloat(), mirror.height.toFloat(), Paint().apply {
                shader = LinearGradient(
                    0f, 0f, 0f, mirror.height.toFloat(),
                    0x66000000, Color.TRANSPARENT, Shader.TileMode.CLAMP,
                )
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            })
        }
    }

    val aspect get() = car.width.toFloat() / car.height

    /** The largest place for the car inside a box, resting at [floor] (fraction of height). */
    fun fit(w: Float, h: Float, widthShare: Float, heightShare: Float, floor: Float, out: RectF) {
        val width = minOf(w * widthShare, h * heightShare * aspect)
        val height = width / aspect
        out.set((w - width) / 2, h * floor - height, (w + width) / 2, h * floor)
    }

    /**
     * [light] is body brightness: 0 is a black silhouette. [beam] is headlight strength.
     * [sheen] moves a highlight across the paint from 0 to 1; outside that it is off.
     */
    fun draw(
        canvas: Canvas,
        place: RectF,
        alpha: Float = 1f,
        light: Float = 1f,
        beam: Float = 0f,
        sheen: Float = -1f,
        reflection: Float = 1f,
    ) {
        if (alpha <= 0f) return
        val w = place.width()
        val h = place.height()

        image.colorFilter = null
        image.alpha = (alpha * reflection * light * 255).toInt().coerceIn(0, 255)
        target.set(place.left, place.bottom - h * 0.015f, place.right, place.bottom + h * 0.385f)
        canvas.drawBitmap(mirror, null, target, image)

        image.alpha = (alpha * 190).toInt()
        val pad = w / 12
        target.set(place.left - pad, place.top - pad, place.right + pad, place.bottom + pad)
        target.offset(0f, h * 0.035f)
        canvas.drawBitmap(shadow, null, target, image)

        image.alpha = (alpha * 255).toInt()
        if (light < 1f) {
            image.colorFilter = ColorMatrixColorFilter(
                ColorMatrix().apply { setScale(light, light, light, 1f) },
            )
        }
        if (sheen > 0f && sheen < 1f) {
            canvas.saveLayer(place, null)
            canvas.drawBitmap(car, null, place, image)
            val centre = place.left + w * (sheen * 1.5f - 0.25f)
            effect.shader = LinearGradient(
                centre - w * 0.16f, place.top, centre + w * 0.16f, place.top + h * 0.5f,
                intArrayOf(0x00FFFFFF, 0x80FFFFFF.toInt(), 0x00FFFFFF), null,
                Shader.TileMode.CLAMP,
            )
            effect.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
            canvas.drawRect(place, effect)
            effect.xfermode = null
            canvas.restore()
        } else {
            canvas.drawBitmap(car, null, place, image)
        }
        if (beam > 0f) drawLamps(canvas, place, beam * alpha)
    }

    private fun drawLamps(canvas: Canvas, place: RectF, strength: Float) {
        lamps.chunked(4).filter { it.size == 4 && it[2] > 0 }.forEach { (x, y, lw, lh) ->
            val cx = place.left + (x + lw / 2) * place.width()
            val cy = place.top + (y + lh / 2) * place.height()
            glow(canvas, cx, cy, place.width() * (0.012f + lw * 1.1f), 0.42f, strength * 0.55f)
            glow(canvas, cx, cy, place.width() * (0.006f + lw * 0.55f), 0.34f, strength * 0.95f)
        }
    }

    private fun glow(canvas: Canvas, x: Float, y: Float, r: Float, squash: Float, alpha: Float) {
        effect.shader = RadialGradient(
            0f, 0f, r,
            intArrayOf(LAMP.withAlpha(alpha.coerceIn(0f, 1f)), LAMP.withAlpha(0f)),
            null, Shader.TileMode.CLAMP,
        )
        matrix.setScale(1f, squash)
        matrix.postTranslate(x, y)
        effect.shader.setLocalMatrix(matrix)
        canvas.drawRect(x - r, y - r, x + r, y + r, effect)
    }

    private companion object {
        const val SHRINK = 6
        const val LAMP = 0xFFE9F3FF.toInt()
    }
}
