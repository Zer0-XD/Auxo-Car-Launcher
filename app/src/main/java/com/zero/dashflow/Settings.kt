package com.zero.dashflow

import android.content.Context

/** All user preferences in one place. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var driverName by text("driver_name")
    var carName by text("car_name")
    var musicApp by text("music_app")
    var miles by flag("miles", false)
    var dialMax by number("dial_max", 220)
    var speedLimit by number("speed_limit", 0) // 0 = no alert
    var mapStyle by number("map_style", 0)
    var appearance by number("appearance", DayNight.AUTO)
    var fullScreen by flag("full_screen", true)
    var carId by text("car_id")
    var carColor by number("car_color", 0) // 0 = the picture's own paint
    var ownPicture by flag("own_picture", false)
    var showCarName by flag("show_car_name", true)
    var showLogo by flag("show_logo", true)
    var brand by text("brand") // Empty = same as the car
    var obd by flag("obd", false)
    var obdTarget by text("obd_target") // Bluetooth address, or ip:port for Wi-Fi
    var map3d by flag("map_3d", true)
    var ambient by number("ambient", 0)
    var dial by flag("dial", true)
    var correction by number("speed_correction", 0) // Percent
    var alertSound by flag("alert_sound", false)
    var newTripEachDrive by flag("new_trip_each_drive", true)
    var motion by flag("motion", true)
    var largeText by flag("large_text", false)
    var keepScreenOn by flag("keep_screen_on", false)
    var clock by number("clock", 0) // 0 = as Android, 1 = 12-hour, 2 = 24-hour
    var showDate by flag("show_date", true)
    var fahrenheit by flag("fahrenheit", false)
    var buildings3d by flag("buildings_3d", !isModestDevice(context))
    var mapDetail by flag("map_detail", false)
    var mapZoom by number("map_zoom", 1)
    var autoZoom by flag("auto_zoom", true)
    var northUp by flag("north_up", false)
    var showMusic by flag("show_music", true)
    var homeAddress by text("home_address")
    var workAddress by text("work_address")

    // Percent. 100 leaves the system brightness alone.
    var dayBrightness by number("brightness_day", 100)
    var nightBrightness by number("brightness_night", 100)
    var dockRight by flag("dock_right", false)
    var tripStats by flag("trip_stats", true)
    var weather by flag("weather", false)
    var greeting by flag("greeting", true)
    var greetingVoice by flag("greeting_voice", true)
    var resumeMusic by flag("resume_music", false)

    /** Changes whenever any setting does, so the home screen knows to rebuild. */
    fun signature() = prefs.all.filterKeys { !it.startsWith("brightness") }.toSortedMap().toString()

    fun reset() = prefs.edit().clear().apply()

    private fun text(key: String) = object : kotlin.properties.ReadWriteProperty<Any?, String> {
        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) =
            prefs.getString(key, "").orEmpty()

        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: String) =
            prefs.edit().putString(key, value).apply()
    }

    private fun flag(key: String, default: Boolean) =
        object : kotlin.properties.ReadWriteProperty<Any?, Boolean> {
            override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) =
                prefs.getBoolean(key, default)

            override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: Boolean) =
                prefs.edit().putBoolean(key, value).apply()
        }

    private fun number(key: String, default: Int) =
        object : kotlin.properties.ReadWriteProperty<Any?, Int> {
            override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) =
                prefs.getInt(key, default)

            override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: Int) =
                prefs.edit().putInt(key, value).apply()
        }
}
