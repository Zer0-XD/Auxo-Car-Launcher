package com.zero.dashflow

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.animation.Interpolator
import android.view.animation.PathInterpolator
import kotlin.math.max

/** The cabin light colour. Each has a deeper variant that stays readable by day. */
enum class Ambient(
    val label: String,
    private val night: Int,
    private val day: Int,
    /** The same colour for a real LED strip, which needs it fully saturated. */
    val led: Int,
) {
    BLUE("Blue", 0xFF4C8DFF.toInt(), 0xFF2F63E0.toInt(), 0xFF0A4DFF.toInt()),
    ICE("Ice", 0xFF7ADCFF.toInt(), 0xFF0E86B4.toInt(), 0xFF00B4FF.toInt()),
    VIOLET("Violet", 0xFFA184FF.toInt(), 0xFF6B45DB.toInt(), 0xFF7A00FF.toInt()),
    ROSE("Rose", 0xFFFF6BB0.toInt(), 0xFFD62F7F.toInt(), 0xFFFF0078.toInt()),
    RED("Red", 0xFFFF4A57.toInt(), 0xFFCC2233.toInt(), 0xFFFF0000.toInt()),
    AMBER("Amber", 0xFFFFAE4A.toInt(), 0xFFB86A08.toInt(), 0xFFFF5A00.toInt()),
    GREEN("Green", 0xFF43DB9C.toInt(), 0xFF0F8A5B.toInt(), 0xFF00FF3C.toInt()),
    WHITE("White", 0xFFE6EBF2.toInt(), 0xFF3A424E.toInt(), 0xFFFFFFFF.toInt());

    fun color(isNight: Boolean) = if (isNight) night else day

    companion object {
        fun of(settings: Settings) = entries.getOrElse(settings.ambient) { BLUE }
    }
}

/** Screen background: a soft gradient with the ambient light glowing up from below. */
class AmbientDrawable(private val isNight: Boolean, private val glow: Int) : Drawable() {
    private val base = Paint()
    private val light = Paint()

    override fun onBoundsChange(bounds: Rect) {
        val h = bounds.height().toFloat()
        val w = bounds.width().toFloat()
        base.shader = LinearGradient(
            0f, 0f, 0f, h,
            if (isNight) intArrayOf(0xFF151A21.toInt(), 0xFF0A0D11.toInt(), 0xFF050608.toInt())
            else intArrayOf(0xFFFAFBFC.toInt(), 0xFFEFF1F4.toInt(), 0xFFE3E6EB.toInt()),
            null, Shader.TileMode.CLAMP,
        )
        light.shader = RadialGradient(
            w * 0.18f, h * 1.02f, max(w * 0.5f, 1f),
            intArrayOf(glow.withAlpha(if (isNight) 0.26f else 0.10f), glow.withAlpha(0f)),
            null, Shader.TileMode.CLAMP,
        )
    }

    override fun draw(canvas: Canvas) {
        canvas.drawRect(bounds, base)
        canvas.drawRect(bounds, light)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}

/** Quick start, long soft landing. Used for every movement so they feel related. */
val EASE_OUT: Interpolator = PathInterpolator(0.16f, 1f, 0.3f, 1f)
val EASE_IN_OUT: Interpolator = PathInterpolator(0.65f, 0f, 0.35f, 1f)

fun Int.withAlpha(alpha: Float) =
    Color.argb((alpha * 255).toInt(), Color.red(this), Color.green(this), Color.blue(this))

fun View.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

/** Sinks slightly under the finger. Clicks still go to the click listener. */
@SuppressLint("ClickableViewAccessibility")
fun View.pressable() {
    setOnTouchListener { view, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN ->
                view.animate().scaleX(0.93f).scaleY(0.93f).setDuration(90).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                view.animate().scaleX(1f).scaleY(1f).setInterpolator(EASE_OUT)
                    .setDuration(320).start()
        }
        false
    }
}

/** Slides in from an offset while fading up. */
fun View.enter(delay: Long, fromX: Int = 0, fromY: Int = 0) {
    alpha = 0f
    translationX = dp(fromX).toFloat()
    translationY = dp(fromY).toFloat()
    animate().alpha(1f).translationX(0f).translationY(0f)
        .setStartDelay(delay).setDuration(700).setInterpolator(EASE_OUT)
        .withEndAction { animate().startDelay = 0 }.start()
}

/** Extras such as 3D buildings start off on devices with under about 3 GB of memory. */
fun isModestDevice(context: Context): Boolean {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    return manager.isLowRamDevice || memory.totalMem < 2_700_000_000
}
