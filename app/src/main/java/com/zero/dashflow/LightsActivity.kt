package com.zero.dashflow

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import java.util.concurrent.Executors

/** Controls for the Bluetooth LED strip: the car glowing on the left, choices on the right. */
class LightsActivity : ThemedActivity() {

    private enum class Tab(val label: String) { COLOR("Colour"), EFFECTS("Effects"), MUSIC("Music") }

    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var settings: Settings
    private lateinit var lights: LightController
    private lateinit var car: CarView
    private lateinit var status: TextView
    private lateinit var power: ImageButton
    private lateinit var tabs: LinearLayout
    private lateinit var content: FrameLayout
    private var wheel: ColorWheel? = null
    private var heart: ImageButton? = null
    private var favouriteRow: LinearLayout? = null
    private val tiles = mutableListOf<Pair<View, () -> Boolean>>()
    private var tab = Tab.COLOR
    private var glow: ValueAnimator? = null
    private var glowing: Any? = null
    private val refresh: () -> Unit = ::show

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(applicationContext)
        lights = LightController.get(this)
        tab = Tab.entries[savedInstanceState?.getInt(KEY_TAB) ?: lights.mode.ordinal]

        setContentView(LinearLayout(this).apply {
            background = AmbientDrawable(night, Ambient.of(settings).color(night))
            addView(buildStage(), LinearLayout.LayoutParams(0, -1, 44f))
            addView(buildControls(), LinearLayout.LayoutParams(0, -1, 56f))
        })
        buildTab()
        executor.execute {
            val art = CarLibrary.art(this, settings)
            runOnUiThread { car.show(art, null, "") }
        }
    }

    override fun onStart() {
        super.onStart()
        lights.listen(refresh)
        show()
    }

    override fun onStop() {
        lights.unlisten(refresh)
        glow?.cancel()
        glowing = null
        super.onStop()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_TAB, tab.ordinal)
    }

    // Left side

    private fun buildStage() = column().apply {
        setPadding(dp(16), dp(12), dp(8), dp(16))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(icon(R.drawable.ic_back, getString(R.string.back)) { finish() }, square(56))
            addView(
                text("Lights", 26f, R.color.text_primary).apply {
                    typeface = resources.getFont(R.font.figtree_light)
                },
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) },
            )
            addView(icon(R.drawable.ic_tune, "Light settings") { openSetup() }, square(56))
        })
        car = CarView(context, null).apply {
            night = this@LightsActivity.night
            strip = 0f
        }
        addView(car, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
        status = text("", 15f, R.color.text_secondary).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            setOnClickListener { if (lights.link != LightController.Link.READY) openSetup() }
        }
        addView(status, LinearLayout.LayoutParams(-1, dp(40)))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.card)
            setPadding(dp(12), dp(12), dp(8), dp(12))
            power = icon(R.drawable.ic_power, "Light strip") { lights.setPower(!lights.on) }
            addView(power, square(72))
            addView(column().apply {
                addView(text("Brightness", 15f, R.color.text_secondary).apply {
                    setPadding(dp(16), 0, 0, 0)
                })
                addView(
                    slider("Brightness", lights.brightness, lights::setBrightness),
                    LinearLayout.LayoutParams(-1, dp(44)),
                )
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) })
        })
    }

    // Right side

    private fun buildControls() = column().apply {
        setPadding(dp(8), dp(18), dp(16), dp(16))
        tabs = LinearLayout(context).apply {
            setBackgroundResource(R.drawable.chip)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        addView(tabs, LinearLayout.LayoutParams(-1, dp(56)))
        content = FrameLayout(context)
        addView(content, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(12) })
    }

    private fun buildTab() {
        tabs.removeAllViews()
        Tab.entries.forEach { item ->
            val on = item == tab
            tabs.addView(
                text(item.label, 17f, if (on) R.color.text_primary else R.color.text_secondary).apply {
                    gravity = Gravity.CENTER
                    if (on) setBackgroundResource(R.drawable.segment)
                    setOnClickListener {
                        tab = item
                        buildTab()
                        show()
                        if (settings.motion) content.enter(0, fromY = 24)
                    }
                },
                LinearLayout.LayoutParams(0, -1, 1f),
            )
        }
        content.removeAllViews()
        tiles.clear()
        wheel = null
        heart = null
        favouriteRow = null
        when (tab) {
            Tab.COLOR -> buildColor()
            Tab.EFFECTS -> buildEffects()
            Tab.MUSIC -> buildMusic()
        }
    }

    private fun buildColor() {
        val page = column()
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        wheel = ColorWheel(this).apply { onPick = { lights.setColor(it) } }
        top.addView(wheel, LinearLayout.LayoutParams(0, -1, 1f))
        val side = column().apply { gravity = Gravity.CENTER }
        PRESETS.chunked(3).forEach { row ->
            side.addView(LinearLayout(this).apply { row.forEach { addView(dot(it), dotSize()) } })
        }
        top.addView(side)
        page.addView(top, LinearLayout.LayoutParams(-1, 0, 1f))

        val saved = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        heart = icon(R.drawable.ic_heart, "Save this colour") { lights.toggleFavourite(lights.color) }
        saved.addView(heart, square(56))
        favouriteRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        saved.addView(favouriteRow)
        page.addView(saved)

        page.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(text("Warm", 15f, R.color.text_secondary))
            val bar = slider("White from warm to cool", 50) {
                lights.setColor(LightProtocol.white(it))
            }.apply {
                progressTintList = null
                splitTrack = false
                thumbTintList = null
                thumb = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.WHITE)
                    setStroke(dp(2), 0x59000000)
                    setSize(dp(26), dp(26))
                }
                val track = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(0xFFFFB055.toInt(), 0xFFFFFFFF.toInt(), 0xFFA9CCFF.toInt()),
                ).apply {
                    cornerRadius = dp(6).toFloat()
                    setStroke(dp(1), getColor(R.color.hairline))
                }
                progressDrawable = InsetDrawable(track, 0, dp(18), 0, dp(18))
            }
            addView(bar, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(text("Cool", 15f, R.color.text_secondary))
        })
        content.addView(page)
    }

    private fun buildEffects() {
        val page = column()
        val grid = column()
        lights.model.effects.chunked(3).forEach { row ->
            grid.addView(tileRow(row.map { effect ->
                tile(effect.name, effect.colors, { playing(effect.code) }) {
                    lights.setEffect(effect.code)
                }
            }, 3))
        }
        page.addView(
            ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                addView(grid)
            },
            LinearLayout.LayoutParams(-1, 0, 1f),
        )
        page.addView(labelled("Speed", lights.speed, lights::setSpeed))
        content.addView(page)
    }

    private fun playing(code: Int) = lights.mode == LightController.Mode.EFFECT && lights.effect == code

    private fun buildMusic() {
        val page = column()
        if (!lights.model.hasMusic) {
            page.addView(text("This controller has no music modes.", 17f, R.color.text_secondary))
            content.addView(page)
            return
        }
        LightProtocol.MUSIC.withIndex().chunked(2).forEach { row ->
            page.addView(tileRow(row.map { (index, name) ->
                tile(name, MUSIC_COLORS[index], {
                    lights.mode == LightController.Mode.MUSIC && lights.music == index
                }) { lights.setMusic(index) }
            }, 2))
        }
        page.addView(labelled("Sensitivity", lights.sensitivity, lights::setSensitivity))
        page.addView(
            text(
                "Uses the microphone in the light controller. Controllers without one don’t react.",
                15f, R.color.text_secondary,
            ).apply { setPadding(dp(4), dp(8), 0, 0) },
        )
        content.addView(page)
    }

    // Keeping the screen in step with the strip

    private fun show() {
        if (!lights.isSetUp) {
            status.text = "Choose your light strip ›"
        } else {
            val ready = lights.link == LightController.Link.READY
            val state = lights.status()
            status.text = if (ready) "$state · ${lights.name}" else "$state ›"
        }
        status.setTextColor(
            getColor(
                if (lights.link == LightController.Link.READY) R.color.text_secondary
                else R.color.text_primary,
            ),
        )
        val shown = lights.color
        power.background = oval(if (lights.on) Ambient.of(settings).color(night) else 0, lights.on)
        power.imageTintList = ColorStateList.valueOf(
            if (lights.on) Color.WHITE else getColor(R.color.text_primary),
        )
        power.contentDescription = if (lights.on) "Turn lights off" else "Turn lights on"
        wheel?.show(shown)
        tiles.forEach { (view, isOn) -> view.isSelected = isOn() && lights.on }
        tiles.forEach { (view, _) -> mark(view) }
        heart?.imageTintList = ColorStateList.valueOf(
            getColor(if (shown in lights.favourites) R.color.alert else R.color.text_secondary),
        )
        favouriteRow?.let { row ->
            val wanted = lights.favourites
            if (row.tag != wanted) {
                row.tag = wanted
                row.removeAllViews()
                wanted.forEach { row.addView(dot(it), dotSize()) }
                if (wanted.isEmpty()) {
                    row.addView(text("Tap the heart to keep a colour", 15f, R.color.text_secondary))
                }
            }
        }
        light()
    }

    /** The preview glows in the strip's colour, and runs through the colours of an effect. */
    private fun light() {
        val colors = when {
            !lights.on -> intArrayOf()
            lights.mode == LightController.Mode.COLOR -> intArrayOf(lights.color)
            lights.mode == LightController.Mode.EFFECT ->
                lights.model.effects.firstOrNull { it.code == lights.effect }?.colors ?: intArrayOf()
            else -> MUSIC_COLORS[lights.music.coerceIn(0, 3)]
        }
        car.strip = if (colors.isEmpty()) 0f else 0.35f + 0.65f * lights.brightness / 100f
        val wanted = colors.toList() to lights.speed
        if (wanted == glowing) return car.invalidate()
        glowing = wanted
        glow?.cancel()
        if (colors.isNotEmpty()) car.ambient = colors[0]
        car.invalidate()
        if (colors.size < 2 || !settings.motion) return
        val blend = ArgbEvaluator()
        var drawn = 0L
        glow = ValueAnimator.ofFloat(0f, colors.size.toFloat()).apply {
            duration = colors.size * (1600L - 13L * lights.speed)
            repeatCount = ValueAnimator.INFINITE
            interpolator = null
            addUpdateListener {
                val now = SystemClock.uptimeMillis()
                if (now - drawn < 40) return@addUpdateListener // Plenty for a slow glow.
                drawn = now
                val at = it.animatedValue as Float
                val i = at.toInt() % colors.size
                car.ambient = blend.evaluate(at % 1f, colors[i], colors[(i + 1) % colors.size]) as Int
                car.invalidate()
            }
            start()
        }
    }

    private fun openSetup() = startActivity(
        Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_LIGHTS, true),
    )

    // Building blocks

    private fun tile(
        name: String,
        colors: IntArray,
        isOn: () -> Boolean,
        action: () -> Unit,
    ): View = column().apply {
        setPadding(dp(12), dp(12), dp(12), dp(10))
        addView(
            View(context).apply {
                background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors)
                    .apply { cornerRadius = dp(5).toFloat() }
            },
            LinearLayout.LayoutParams(-1, dp(10)),
        )
        addView(text(name, 15f, R.color.text_primary).apply {
            maxLines = 1
            setPadding(0, dp(8), 0, 0)
        })
        setOnClickListener { action() }
        pressable()
        tiles += this to isOn
    }

    private fun mark(view: View) {
        view.background = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(getColor(R.color.surface_alt))
            if (view.isSelected) setStroke(dp(2), Ambient.of(settings).color(night))
        }
    }

    private fun tileRow(items: List<View>, columns: Int) = LinearLayout(this).apply {
        items.forEachIndexed { i, item ->
            addView(item, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (i > 0) marginStart = dp(8)
                bottomMargin = dp(8)
            })
        }
        repeat(columns - items.size) {
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(8) })
        }
    }

    private fun labelled(name: String, value: Int, save: (Int) -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(6), 0, 0)
        addView(text(name, 16f, R.color.text_secondary))
        addView(slider(name, value, save), LinearLayout.LayoutParams(0, dp(48), 1f))
    }

    private fun slider(name: String, value: Int, save: (Int) -> Unit) = SeekBar(this).apply {
        max = 100
        progress = value
        contentDescription = name
        val accent = ColorStateList.valueOf(Ambient.of(settings).color(night))
        progressTintList = accent
        thumbTintList = accent
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) save(progress)
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
    }

    private fun dot(color: Int) = View(this).apply {
        background = oval(color, true)
        contentDescription = "Colour #%06X".format(color and 0xFFFFFF)
        setOnClickListener { lights.setColor(color) }
        pressable()
    }

    private fun dotSize() = square(44).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) }

    private fun oval(color: Int, filled: Boolean) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(if (filled) color else getColor(R.color.surface_alt))
        setStroke(dp(1), getColor(R.color.hairline))
    }

    private fun icon(image: Int, name: String, action: () -> Unit) =
        ImageButton(this, null, 0, R.style.IconButton).apply {
            setImageResource(image)
            contentDescription = name
            setOnClickListener { action() }
            pressable()
        }

    private fun square(size: Int) = LinearLayout.LayoutParams(dp(size), dp(size))

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun text(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(getColor(color))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val KEY_TAB = "tab"

        /** Full-strength colours: LEDs look washed out with anything paler. */
        val PRESETS = intArrayOf(
            0xFFFF0000.toInt(), 0xFFFF5A00.toInt(), 0xFFFFC800.toInt(),
            0xFF00FF3C.toInt(), 0xFF00FFC8.toInt(), 0xFF00B4FF.toInt(),
            0xFF0A4DFF.toInt(), 0xFF7A00FF.toInt(), 0xFFFF0078.toInt(),
            0xFFFF00E1.toInt(), 0xFFFFB46B.toInt(), 0xFFFFFFFF.toInt(),
        ).toList()

        private val MUSIC_COLORS = listOf(
            intArrayOf(0xFFFF2A2A.toInt(), 0xFFFFD21F.toInt()),
            intArrayOf(0xFF2C62FF.toInt(), 0xFFF23BE0.toInt()),
            intArrayOf(0xFF22E06A.toInt(), 0xFF25DDF5.toInt(), 0xFF2C62FF.toInt()),
            intArrayOf(0xFFF23BE0.toInt(), 0xFFFF2A2A.toInt(), 0xFFFFD21F.toInt(), 0xFF22E06A.toInt()),
        )
    }
}
