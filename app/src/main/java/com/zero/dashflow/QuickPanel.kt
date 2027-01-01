package com.zero.dashflow

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.provider.Settings as SystemSettings

/** Sheet over the dashboard with the things people reach for while driving. */
@SuppressLint("ViewConstructor", "SetTextI18n")
class QuickPanel(private val home: HomeActivity) : FrameLayout(home) {
    private val settings = Settings(home)
    private val accent = Ambient.of(settings).color(home.night)
    private val audio = home.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val sheet = LinearLayout(home).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.glass_card)
        setPadding(dp(18), dp(14), dp(18), dp(18))
        isClickable = true // Touches on the sheet must not close it.
        elevation = dp(12).toFloat()
    }
    private val lights = LightController.get(home)
    private val refresh: () -> Unit = ::showLights
    private val lightRow = LinearLayout(home).apply { gravity = Gravity.CENTER_VERTICAL }
    private var closing = false

    init {
        setBackgroundColor(0x66000000)
        setOnClickListener { close() }
        val params = LayoutParams(dp(560), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(12)
        }
        addView(sheet, params)
        build()
    }

    fun open() {
        alpha = 0f
        animate().alpha(1f).setDuration(200).start()
        sheet.translationY = dp(160).toFloat()
        sheet.animate().translationY(0f).setDuration(480).setInterpolator(EASE_OUT).start()
    }

    fun close() {
        if (closing) return
        closing = true
        sheet.animate().translationY(dp(120).toFloat()).setDuration(220).start()
        animate().alpha(0f).setDuration(220).withEndAction {
            (parent as? ViewGroup)?.removeView(this)
        }.start()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lights.listen(refresh)
    }

    override fun onDetachedFromWindow() {
        lights.unlisten(refresh)
        super.onDetachedFromWindow()
    }

    private fun build() {
        sheet.removeAllViews()
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        slider(R.drawable.ic_volume, "Volume", max, volume()) { setVolume(it) }
        val brightness = if (home.night) settings.nightBrightness else settings.dayBrightness
        slider(R.drawable.ic_bright, "Launcher brightness", 100, brightness) {
            if (home.night) settings.nightBrightness = it else settings.dayBrightness = it
            home.applyBrightness()
        }
        lights()
        tiles(
            Tile(
                if (home.night) R.drawable.ic_bright else R.drawable.ic_moon,
                if (home.night) "Day look" else "Night look",
            ) {
                settings.appearance = if (home.night) DayNight.DAY else DayNight.NIGHT
                home.recreate()
            },
            Tile(R.drawable.ic_mute, "Mute", volume() == 0) {
                audio.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0,
                )
                build()
            },
            Tile(R.drawable.ic_wifi, "Wi-Fi") { open(Intent(SystemSettings.ACTION_WIFI_SETTINGS)) },
            Tile(R.drawable.ic_bluetooth, "Bluetooth") {
                open(Intent(SystemSettings.ACTION_BLUETOOTH_SETTINGS))
            },
        )
        tiles(
            Tile(R.drawable.ic_home, "Drive home") { navigate(settings.homeAddress, "home") },
            Tile(R.drawable.ic_work, "Drive to work") { navigate(settings.workAddress, "work") },
            Tile(R.drawable.ic_cube, "3D map", settings.map3d) {
                settings.map3d = !settings.map3d
                home.recreate()
            },
            Tile(R.drawable.ic_tune, "Settings") {
                close()
                open(Intent(home, SettingsActivity::class.java))
            },
        )
    }

    private fun lights() {
        sheet.addView(lightRow, LinearLayout.LayoutParams(-1, dp(56)))
        showLights()
    }

    /** Switch, a few colours, and the way to everything else. */
    private fun showLights() {
        lightRow.removeAllViews()
        val live = lights.isSetUp && lights.on
        lightRow.addView(ImageView(home).apply {
            setImageResource(R.drawable.ic_bulb)
            scaleType = ImageView.ScaleType.CENTER
            setColorFilter(if (live) 0xFFFFFFFF.toInt() else home.getColor(R.color.text_secondary))
            setBackgroundResource(R.drawable.tile)
            if (live) backgroundTintList = ColorStateList.valueOf(accent)
            contentDescription = if (live) "Turn lights off" else "Turn lights on"
            setOnClickListener {
                if (lights.isSetUp) lights.setPower(!lights.on) else openLights()
            }
            pressable()
        }, LinearLayout.LayoutParams(dp(64), dp(48)))
        if (lights.isSetUp) {
            LightsActivity.PRESETS.filterIndexed { i, _ -> i in QUICK_COLORS }.forEach { color ->
                val chosen = live && lights.mode == LightController.Mode.COLOR && lights.color == color
                lightRow.addView(View(home).apply {
                    contentDescription = "Colour #%06X".format(color and 0xFFFFFF)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(color)
                        setStroke(
                            dp(if (chosen) 3 else 1),
                            home.getColor(if (chosen) R.color.text_primary else R.color.hairline),
                        )
                    }
                    setOnClickListener { lights.setColor(color) }
                    pressable()
                }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginStart = dp(12) })
            }
        }
        val reachable = lights.link == LightController.Link.READY
        lightRow.addView(TextView(home).apply {
            text = when {
                !lights.isSetUp -> "Set up your light strip"
                reachable -> "Lights"
                else -> "Offline"
            }
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            textSize = 15f
            maxLines = 1
            setTextColor(home.getColor(R.color.text_secondary))
            setOnClickListener { openLights() }
        }, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(8) })
        lightRow.addView(ImageView(home).apply {
            setImageResource(R.drawable.ic_chevron)
            scaleType = ImageView.ScaleType.CENTER
            setColorFilter(home.getColor(R.color.text_secondary))
            contentDescription = "More light controls"
            setOnClickListener { openLights() }
        }, LinearLayout.LayoutParams(dp(40), -1))
    }

    private fun openLights() {
        close()
        open(Intent(home, LightsActivity::class.java))
    }

    private class Tile(
        val icon: Int,
        val label: String,
        val on: Boolean = false,
        val action: () -> Unit,
    )

    private fun tiles(vararg items: Tile) {
        val row = LinearLayout(home)
        items.forEachIndexed { i, tile ->
            val ink = if (tile.on) 0xFFFFFFFF.toInt() else home.getColor(R.color.text_primary)
            val view = LinearLayout(home).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.tile)
                if (tile.on) backgroundTintList = ColorStateList.valueOf(accent)
                addView(ImageView(home).apply {
                    setImageResource(tile.icon)
                    setColorFilter(ink)
                })
                addView(TextView(home).apply {
                    text = tile.label
                    gravity = Gravity.CENTER
                    textSize = 13f
                    maxLines = 1
                    setTextColor(ink)
                    setPadding(0, dp(5), 0, 0)
                })
                setOnClickListener { tile.action() }
                pressable()
            }
            row.addView(view, LinearLayout.LayoutParams(0, dp(76), 1f).apply {
                if (i > 0) marginStart = dp(10)
            })
        }
        sheet.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }

    private fun slider(icon: Int, name: String, max: Int, value: Int, onChange: (Int) -> Unit) {
        val bar = SeekBar(home).apply {
            this.max = max
            progress = value
            contentDescription = name
            progressTintList = ColorStateList.valueOf(accent)
            thumbTintList = ColorStateList.valueOf(accent)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser) onChange(progress)
                }

                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }
        sheet.addView(LinearLayout(home).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(home).apply {
                setImageResource(icon)
                setColorFilter(home.getColor(R.color.text_secondary))
            })
            addView(bar, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(6) })
        })
    }

    private fun volume() = audio.getStreamVolume(AudioManager.STREAM_MUSIC)

    private fun setVolume(value: Int) {
        // Some head units lock the volume to the steering wheel or knob.
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0) }
    }

    private fun navigate(address: String, name: String) {
        if (address.isEmpty()) {
            toast("Set your $name address in Settings, Map")
            return
        }
        val query = Uri.encode(address)
        val guided = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$query"))
        val anyMap = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$query"))
        close()
        if (runCatching { home.startActivity(guided) }.isFailure &&
            runCatching { home.startActivity(anyMap) }.isFailure
        ) {
            toast("No navigation app is installed")
        }
    }

    private fun open(intent: Intent) {
        runCatching { home.startActivity(intent) }
            .onFailure { toast(home.getString(R.string.no_settings_screen)) }
    }

    private companion object {
        val QUICK_COLORS = setOf(0, 1, 3, 5, 6, 7, 11)
    }

    private fun toast(message: String) = Toast.makeText(home, message, Toast.LENGTH_SHORT).show()
}
