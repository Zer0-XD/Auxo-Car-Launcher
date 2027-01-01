package com.zero.dashflow

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.View
import android.view.ViewGroup
import android.view.animation.AnimationUtils
import android.view.animation.GridLayoutAnimationController
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import org.maplibre.android.MapLibre
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class HomeActivity : ThemedActivity() {

    private companion object {
        const val REQUEST_LOCATION = 1
        const val OBD_FRESH_MS = 2000L
        const val WAKE_WELCOME_MS = 10_000L
        const val NEW_DRIVE_MS = 30 * 60_000L

        /** Survives recreate(), so the welcome plays once per process. */
        var started = false
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val adapter = AppGridAdapter()
    private lateinit var settings: Settings
    private var appliedSettings = ""

    private lateinit var repository: AppRepository
    private lateinit var dockStore: DockStore
    private lateinit var dock: LinearLayout
    private lateinit var drawer: View
    private var drawerOpen = false
    private lateinit var toggle: ImageButton
    private lateinit var speed: SpeedView
    private lateinit var speedStatus: TextView
    private lateinit var temperature: TextView

    private lateinit var weather: Weather
    private lateinit var locationFeed: LocationFeed
    private lateinit var mapPane: MapPane
    private lateinit var mediaPane: MediaPane
    private var intro: Intro? = null
    private var quick: QuickPanel? = null
    private var wasOver = false
    private lateinit var carView: CarView
    private var obd: ObdReader? = null
    private var obdAt = -OBD_FRESH_MS
    private var screenOffAt = 0L

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = reloadApps()
    }

    /** Many head units sleep instead of shutting down, so waking counts as a new drive. */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val now = SystemClock.elapsedRealtime()
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                screenOffAt = now
                LightController.get(context).sleep()
                return
            }
            LightController.get(context).wake()
            if (screenOffAt > 0 && now - screenOffAt > WAKE_WELCOME_MS) {
                if (settings.newTripEachDrive && now - screenOffAt > NEW_DRIVE_MS) TripMeter.reset()
                screenOffAt = 0
                playIntro()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this) // Must run before the MapView is inflated.
        setContentView(R.layout.activity_home)
        settings = Settings(applicationContext)
        appliedSettings = settings.signature()
        val glow = Ambient.of(settings).color(night)
        findViewById<View>(R.id.screen).background = AmbientDrawable(night, glow)
        findViewById<View>(R.id.drawer).background = AmbientDrawable(night, glow)

        LightController.get(this).onDashboard(night)
        setUpApps()
        setUpPanel()
        setUpCar()

        mapPane = MapPane(
            findViewById(R.id.map), findViewById(R.id.recenter), savedInstanceState, settings, night,
        )
        findViewById<View>(R.id.media_card).visibility =
            if (settings.showMusic) View.VISIBLE else View.GONE
        mediaPane = MediaPane(this, settings.musicApp)
        locationFeed = LocationFeed(this, ::onLocation, ::onGpsStatus)
        findViewById<View>(R.id.open_settings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<View>(R.id.open_quick).setOnClickListener { showQuick() }
        listOf(
            R.id.open_settings, R.id.open_quick, R.id.toggle_apps, R.id.previous,
            R.id.play_pause, R.id.next, R.id.recenter, R.id.car,
        ).forEach { findViewById<View>(it).pressable() }

        registerReceiver(packageReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        })
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        })

        if (!hasLocationPermission()) requestLocationPermission()
        if (!started) {
            started = true
            if (!settings.newTripEachDrive) TripMeter.restore(this) else TripMeter.reset()
            playIntro()
            if (settings.resumeMusic) mediaPane.resume()
        }
    }

    private fun setUpApps() {
        repository = AppRepository(applicationContext)
        dockStore = DockStore(applicationContext)
        dock = findViewById(R.id.dock)
        drawer = findViewById(R.id.drawer)
        toggle = findViewById(R.id.toggle_apps)
        toggle.setOnClickListener { showDrawer(!drawerOpen) }
        findViewById<GridView>(R.id.app_grid).apply {
            adapter = this@HomeActivity.adapter
            setOnItemClickListener { _, _, position, _ ->
                launch(this@HomeActivity.adapter.getItem(position))
            }
            setOnItemLongClickListener { _, _, position, _ ->
                togglePin(this@HomeActivity.adapter.getItem(position))
                true
            }
        }
        reloadApps()
    }

    private fun setUpPanel() {
        if (settings.dockRight) {
            val dashboard = findViewById<LinearLayout>(R.id.dashboard)
            val panel = findViewById<View>(R.id.panel)
            dashboard.removeView(panel)
            dashboard.addView(panel)
        }
        speed = findViewById(R.id.speed)
        speed.max = settings.dialMax
        speed.limit = settings.speedLimit
        speed.unit = if (settings.miles) "mph" else "km/h"
        speed.accent = Ambient.of(settings).color(night)
        speed.dial = settings.dial
        speed.setOnClickListener { if (!hasLocationPermission()) requestLocationPermission() }
        speedStatus = findViewById(R.id.speed_status)
        findViewById<View>(R.id.trip).visibility =
            if (settings.tripStats) View.VISIBLE else View.GONE
        showTrip()

        for (id in listOf(R.id.clock, R.id.date)) {
            val clock = findViewById<TextClock>(id)
            val date = id == R.id.date
            val twelve = if (date) "EEE d MMM" else "h:mm"
            val full = if (date) "EEE d MMM" else "HH:mm"
            clock.format12Hour = if (settings.clock == 2) full else twelve
            clock.format24Hour = if (settings.clock == 1) twelve else full
            if (date && !settings.showDate) clock.visibility = View.GONE
        }
        temperature = findViewById(R.id.temperature)
        weather = Weather(executor) {
            temperature.text = it
            temperature.visibility = View.VISIBLE
        }
    }

    private fun setUpCar() {
        carView = findViewById(R.id.car)
        carView.night = night
        carView.ambient = Ambient.of(settings).color(night)
        carView.motion = settings.motion
        carView.setOnClickListener { startActivity(Intent(this, CarPickerActivity::class.java)) }
        executor.execute {
            val car = CarLibrary.selected(this, settings)
            val art = CarLibrary.art(this, settings)
            val logo = CarLibrary.logo(this, CarLibrary.brandKey(car, settings))
            runOnUiThread {
                val title = settings.carName.ifEmpty { if (settings.ownPicture) "" else car.title }
                carView.show(
                    art,
                    logo.takeIf { settings.showLogo },
                    if (settings.showCarName) title else "",
                )
                carView.contentDescription = title
            }
        }
    }

    override fun onStart() {
        super.onStart()
        mapPane.view.onStart()
        startLocation()
        if (settings.obd && settings.obdTarget.isNotEmpty()) {
            obd = ObdReader(applicationContext, settings.obdTarget, ::onObdSpeed, ::onObdLost)
                .also(ObdReader::start)
        }
    }

    override fun onResume() {
        super.onResume()
        if (settings.signature() != appliedSettings) {
            appliedSettings = settings.signature()
            recreate()
        }
        mapPane.view.onResume()
        // Here and not in onStart, so returning from the settings screen is picked up.
        mediaPane.start()
    }

    override fun onPause() {
        mapPane.view.onPause()
        super.onPause()
    }

    override fun onStop() {
        mediaPane.stop()
        locationFeed.stop()
        obd?.stop()
        obd = null
        mapPane.view.onStop()
        TripMeter.save(this)
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mapPane.view.onSaveInstanceState(outState)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        mapPane.view.onLowMemory()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) = startLocation()

    override fun onDestroy() {
        mapPane.view.onDestroy()
        intro?.release()
        unregisterReceiver(packageReceiver)
        unregisterReceiver(screenReceiver)
        executor.shutdownNow()
        super.onDestroy()
    }

    /** Pressing Home while already here closes the drawer. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        quick?.close()
        showDrawer(false)
    }

    /** A launcher must not finish on Back; it only closes what is open on top. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (quick?.isAttachedToWindow == true) quick?.close() else showDrawer(false)
    }

    private fun showQuick() {
        if (quick?.isAttachedToWindow == true) return
        quick = QuickPanel(this).also {
            findViewById<FrameLayout>(R.id.screen).addView(it, FrameLayout.LayoutParams(-1, -1))
            it.open()
        }
    }

    private fun playIntro() {
        if (!settings.greeting) {
            if (settings.motion) speed.playSweep()
            return
        }
        intro?.let {
            it.release()
            (it.parent as? ViewGroup)?.removeView(it)
        }
        carView.carVisible = false
        intro = Intro(this, night, carView, ::revealDashboard).also {
            findViewById<FrameLayout>(R.id.screen).addView(it, FrameLayout.LayoutParams(-1, -1))
            it.start(executor)
        }
    }

    /** The dashboard assembles itself while the intro's car flies into place. */
    private fun revealDashboard() {
        if (!settings.motion) return
        val side = if (settings.dockRight) 1 else -1
        speed.enter(150, fromX = 48 * side)
        speedStatus.enter(260, fromX = 48 * side)
        findViewById<View>(R.id.trip).enter(380, fromX = 48 * side)
        findViewById<View>(R.id.status).enter(350, fromY = -40)
        findViewById<View>(R.id.media_card).enter(450, fromY = 90)
        findViewById<View>(R.id.dock_bar).enter(300, fromY = 70)
        speed.playSweep()
    }

    // Speed and position

    private fun hasLocationPermission() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun requestLocationPermission() = requestPermissions(
        arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ),
        REQUEST_LOCATION,
    )

    private fun startLocation() {
        if (hasLocationPermission()) {
            mapPane.enableLocation()
            locationFeed.start()
        } else {
            onGpsStatus(R.string.location_needed)
        }
    }

    private fun obdIsLive() = SystemClock.elapsedRealtime() - obdAt < OBD_FRESH_MS

    private fun onLocation(location: Location) {
        if (!obdIsLive()) {
            val kmh = if (location.hasSpeed()) location.speed * 3.6f else 0f
            // GPS speed drifts while parked, so treat very low values as stationary.
            showSpeed(if (kmh < 3) 0f else kmh)
            speedStatus.text = if (settings.obd) "GPS speed · OBD not connected" else "GPS speed"
        }
        TripMeter.add(location)
        showTrip()
        mapPane.update(location)
        DayNight.remember(this, location)
        if (settings.weather) weather.update(location, settings.fahrenheit)
    }

    private fun onObdSpeed(kmh: Int) {
        obdAt = SystemClock.elapsedRealtime()
        showSpeed(kmh.toFloat())
        speedStatus.text = "OBD speed"
    }

    /** GPS takes over with its next fix, within a second. */
    private fun onObdLost() {
        obdAt = -OBD_FRESH_MS
    }

    private fun onGpsStatus(message: Int) {
        if (obdIsLive()) return
        speed.show(null)
        carView.kmh = 0f
        speedStatus.setText(message)
    }

    private fun showSpeed(measured: Float) {
        val kmh = measured * (1 + settings.correction / 100f)
        val value = if (settings.miles) kmh / 1.609344f else kmh
        speed.show(value)
        carView.kmh = kmh
        val over = settings.speedLimit > 0 && value > settings.speedLimit
        if (over && !wasOver && settings.alertSound) chime()
        wasOver = over
    }

    /** One short double beep each time the limit is crossed. */
    private fun chime() {
        runCatching {
            val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 70)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 250)
            speed.postDelayed(tone::release, 500)
        }
    }

    private fun showTrip() {
        val unitMetres = if (settings.miles) 1609.344 else 1000.0
        val perHour = 3600 / unitMetres
        val distance = TripMeter.metres / unitMetres
        val minutes = TripMeter.movingMillis / 60_000
        stat(
            R.id.trip_distance,
            String.format(Locale.getDefault(), "%.1f", distance),
            if (settings.miles) "mi" else "km",
        )
        stat(R.id.trip_time, "${minutes / 60}:${"%02d".format(minutes % 60)}", "time")
        stat(
            R.id.trip_average,
            (TripMeter.averageMetresPerSecond * perHour).roundToInt().toString(),
            "average",
        )
        stat(
            R.id.trip_top,
            (TripMeter.topMetresPerSecond * perHour).roundToInt().toString(),
            "top",
        )
    }

    private fun stat(id: Int, value: String, label: String) {
        val text = SpannableStringBuilder(value)
        text.setSpan(RelativeSizeSpan(1.6f), 0, value.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(
            ForegroundColorSpan(getColor(R.color.text_primary)),
            0,
            value.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        findViewById<TextView>(id).text = text.append("\n").append(label)
    }

    // Apps

    private fun showDrawer(show: Boolean) {
        if (show == drawerOpen) return
        drawerOpen = show
        toggle.setImageResource(if (show) R.drawable.ic_home else R.drawable.ic_apps)
        toggle.contentDescription = getString(if (show) R.string.home else R.string.all_apps)
        drawer.animate().cancel()
        if (show) {
            drawer.alpha = 0f
            drawer.visibility = View.VISIBLE
            drawer.animate().alpha(1f).setDuration(220).withEndAction(null).start()
            if (settings.motion) findViewById<GridView>(R.id.app_grid).apply {
                val pop = AnimationUtils.loadAnimation(context, R.anim.item_in)
                layoutAnimation = GridLayoutAnimationController(pop, 0.05f, 0.09f)
                scheduleLayoutAnimation()
            }
        } else {
            drawer.animate().alpha(0f).setDuration(180)
                .withEndAction { drawer.visibility = View.GONE }.start()
        }
    }

    private fun reloadApps() {
        executor.execute {
            val apps = repository.load()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                adapter.apps = apps
                renderDock()
            }
        }
    }

    private fun renderDock() {
        val installed = adapter.apps.associateBy { it.component }
        val pinned = dockStore.pinned().mapNotNull(installed::get)
        val size = (64 * resources.displayMetrics.density).toInt()
        val padding = size / 8
        dock.removeAllViews()
        if (pinned.isEmpty()) {
            dock.addView(TextView(this).apply {
                setText(R.string.dock_hint)
                setTextColor(getColor(R.color.text_secondary))
            })
        }
        pinned.forEach { app ->
            val icon = ImageView(this).apply {
                setImageDrawable(app.icon)
                setBackgroundResource(R.drawable.round_ripple)
                contentDescription = app.label
                setPadding(padding, padding, padding, padding)
                setOnClickListener { launch(app) }
                setOnLongClickListener {
                    togglePin(app)
                    true
                }
                pressable()
            }
            dock.addView(icon, LinearLayout.LayoutParams(size, size))
        }
    }

    private fun togglePin(app: AppEntry) {
        val message = when (dockStore.toggle(app.component)) {
            DockStore.Result.PINNED -> R.string.pinned
            DockStore.Result.UNPINNED -> R.string.unpinned
            DockStore.Result.FULL -> R.string.dock_full
        }
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        renderDock()
    }

    private fun launch(app: AppEntry) {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(app.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show()
        }
    }
}
