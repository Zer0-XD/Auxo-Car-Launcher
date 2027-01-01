package com.zero.dashflow

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager

/** Applies the day or night look, and switches it while the screen is open. */
abstract class ThemedActivity : Activity() {
    var night = false
        private set
    private val clock = Handler(Looper.getMainLooper())
    private val check = object : Runnable {
        override fun run() {
            if (DayNight.isNight(this@ThemedActivity) != night) recreate()
            else clock.postDelayed(this, CHECK_MS)
        }
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        night = DayNight.isNight(base)
        applyOverrideConfiguration(Configuration().apply {
            // Zero means "not overridden".
            fontScale = if (Settings(base).largeText) 1.15f else 0f
            uiMode = if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        })
    }

    override fun onResume() {
        super.onResume()
        check.run()
        applyBrightness()
        if (Settings(this).keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    /** Affects only this app's screens; other apps keep the system brightness. */
    fun applyBrightness() {
        val settings = Settings(this)
        val percent = if (night) settings.nightBrightness else settings.dayBrightness
        window.attributes = window.attributes.apply {
            screenBrightness =
                if (percent >= 100) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                else percent.coerceAtLeast(3) / 100f
        }
    }

    override fun onPause() {
        clock.removeCallbacks(check)
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applySystemBars()
    }

    @Suppress("DEPRECATION")
    protected fun applySystemBars() {
        val full = Settings(this).fullScreen
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bars = window.insetsController ?: return
            bars.systemBarsBehavior =
                WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (full) bars.hide(WindowInsets.Type.systemBars())
            else bars.show(WindowInsets.Type.systemBars())
            val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            bars.setSystemBarsAppearance(if (night) 0 else light, light)
        } else {
            var flags = 0
            if (!night) {
                flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                    View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
            if (full) {
                flags = flags or View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            }
            window.decorView.systemUiVisibility = flags
        }
    }

    private companion object {
        const val CHECK_MS = 30_000L
    }
}
