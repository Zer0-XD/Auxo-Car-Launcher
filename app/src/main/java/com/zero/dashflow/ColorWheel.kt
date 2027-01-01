package com.zero.dashflow

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** Hue around the circle, paler towards the middle. */
class ColorWheel(context: Context) : View(context) {
    var onPick: (Int) -> Unit = {}
    private val hsv = floatArrayOf(220f, 1f, 1f)
    private val hue = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pale = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG)
    private var radius = 0f

    init {
        contentDescription = "Colour wheel"
    }

    fun show(color: Int) {
        if (isPressed) return // Don't fight the finger.
        Color.colorToHSV(color, hsv)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        radius = (min(w, h) / 2f - dp(12)).coerceAtLeast(1f)
        val around = IntArray(13) { Color.HSVToColor(floatArrayOf(it * 30f % 360f, 1f, 1f)) }
        hue.shader = SweepGradient(w / 2f, h / 2f, around, null)
        pale.shader = RadialGradient(
            w / 2f, h / 2f, radius, Color.WHITE, 0x00FFFFFF, Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f
        val y = height / 2f
        canvas.drawCircle(x, y, radius, hue)
        canvas.drawCircle(x, y, radius, pale)
        val angle = hsv[0] * PI / 180
        val markX = x + (cos(angle) * hsv[1] * radius).toFloat()
        val markY = y + (sin(angle) * hsv[1] * radius).toFloat()
        mark.color = 0x40000000
        canvas.drawCircle(markX, markY + dp(1), dp(17).toFloat(), mark)
        mark.color = Color.WHITE
        canvas.drawCircle(markX, markY, dp(15).toFloat(), mark)
        mark.color = Color.HSVToColor(hsv)
        canvas.drawCircle(markX, markY, dp(12).toFloat(), mark)
    }

    @SuppressLint("ClickableViewAccessibility") // The presets offer the same choice as buttons.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                isPressed = true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> isPressed = false
        }
        if (event.actionMasked == MotionEvent.ACTION_CANCEL) return true
        val x = event.x - width / 2f
        val y = event.y - height / 2f
        hsv[0] = ((atan2(y, x) * 180 / PI).toFloat() + 360f) % 360f
        hsv[1] = (hypot(x, y) / radius).coerceAtMost(1f)
        hsv[2] = 1f
        invalidate()
        onPick(Color.HSVToColor(hsv))
        return true
    }
}
