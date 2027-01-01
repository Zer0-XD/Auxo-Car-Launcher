package com.zero.dashflow

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.AlertDialog
import android.bluetooth.BluetoothManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.File
import android.provider.Settings as SystemSettings

/** Categories on the left, the chosen category's options on the right. */
@SuppressLint("SetTextI18n")
class SettingsActivity : ThemedActivity() {

    private enum class Section(val label: String) {
        CAR("Car"),
        DISPLAY("Display"),
        LIGHTS("Lights"),
        MAP("Map"),
        SPEED("Speed"),
        TRIP("Trip & fuel"),
        MUSIC("Music"),
        SYSTEM("System"),
    }

    private lateinit var settings: Settings
    private lateinit var lights: LightController
    private val onLights: () -> Unit = { if (section == Section.LIGHTS) build() }
    private lateinit var menu: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private var group: LinearLayout? = null
    private var section = Section.CAR

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(applicationContext)
        lights = LightController.get(this)
        val first = if (intent.getBooleanExtra(EXTRA_LIGHTS, false)) Section.LIGHTS else Section.CAR
        section = Section.entries[savedInstanceState?.getInt(KEY_SECTION) ?: first.ordinal]

        menu = column().apply { setPadding(dp(16), dp(12), dp(8), dp(12)) }
        content = column().apply { setPadding(dp(16), dp(20), dp(24), dp(24)) }
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(content)
        }
        val menuScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(menu)
        }
        setContentView(LinearLayout(this).apply {
            background = AmbientDrawable(night, accent())
            addView(menuScroll, LinearLayout.LayoutParams(0, -1, 28f))
            addView(scroll, LinearLayout.LayoutParams(0, -1, 72f))
        })
        build()
    }

    override fun onResume() {
        super.onResume()
        build() // Picks up a car chosen on the picker screen.
    }

    override fun onStart() {
        super.onStart()
        lights.listen(onLights)
    }

    override fun onStop() {
        lights.unlisten(onLights)
        lights.stopScan()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_SECTION, section.ordinal)
    }

    private fun build() {
        buildMenu()
        content.removeAllViews()
        content.addView(text(section.label, 30f, R.color.text_primary).apply {
            typeface = resources.getFont(R.font.figtree_light)
            setPadding(dp(4), 0, 0, dp(14))
        })
        when (section) {
            Section.CAR -> buildCar()
            Section.DISPLAY -> buildDisplay()
            Section.LIGHTS -> buildLights()
            Section.MAP -> buildMap()
            Section.SPEED -> buildSpeed()
            Section.TRIP -> buildTrip()
            Section.MUSIC -> buildMusic()
            Section.SYSTEM -> buildSystem()
        }
    }

    private fun buildMenu() {
        menu.removeAllViews()
        menu.addView(
            ImageButton(this, null, 0, R.style.IconButton).apply {
                setImageResource(R.drawable.ic_back)
                contentDescription = getString(R.string.back)
                setOnClickListener { finish() }
            },
            LinearLayout.LayoutParams(dp(56), dp(56)).apply { bottomMargin = dp(4) },
        )
        Section.entries.forEach { item ->
            val entry = text(item.label, 18f, R.color.text_primary).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), 0, dp(16), 0)
                if (item == section) setBackgroundResource(R.drawable.chip)
                else setBackgroundResource(R.drawable.row_ripple)
                setOnClickListener {
                    section = item
                    build()
                    scroll.scrollTo(0, 0)
                    if (settings.motion) content.enter(0, fromY = 28)
                }
            }
            menu.addView(entry, LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(4) })
        }
    }

    // Sections

    private fun buildCar() {
        group {
            val own = settings.ownPicture
            link("Car picture", if (own) "Your own picture" else carTitle()) {
                startActivity(Intent(this, CarPickerActivity::class.java))
            }
            link("Use my own picture", "A PNG with a clear background looks best") { pickPicture() }
            if (own) link("Remove my picture", "Go back to the library car") {
                CarLibrary.ownPictureFile(this).delete()
                settings.ownPicture = false
                build()
            }
            val brands = CarLibrary.brands(this)
            choice(
                "Brand logo and welcome",
                listOf("Same as the car") + brands.map(CarLibrary::brandLabel),
                brands.indexOf(settings.brand) + 1,
            ) { settings.brand = if (it == 0) "" else brands[it - 1] }
        }
        group {
            link("Your name", settings.driverName.ifEmpty { "Not set" }) {
                askText("Your name", settings.driverName) { settings.driverName = it }
            }
            link("Car nickname", settings.carName.ifEmpty { "Shows the model name" }) {
                askText("Car nickname", settings.carName) { settings.carName = it }
            }
        }
        group {
            toggle("Show car name", "On the home screen", settings.showCarName) {
                settings.showCarName = it
            }
            toggle("Show brand logo", "On the home screen", settings.showLogo) {
                settings.showLogo = it
            }
        }
        group {
            toggle("Welcome screen", "Plays when the head unit starts or wakes", settings.greeting) {
                settings.greeting = it
            }
            toggle("Welcome voice", "Greets you by brand and name", settings.greetingVoice) {
                settings.greetingVoice = it
            }
        }
    }

    private fun buildDisplay() {
        group {
            segments(
                "Appearance",
                "Auto follows sunrise and sunset where you are",
                listOf("Auto", "Day", "Night"),
                settings.appearance,
            ) {
                settings.appearance = it
                if (DayNight.isNight(this) != night) recreate()
            }
            swatches()
        }
        group {
            slider("Day brightness", settings.dayBrightness) { settings.dayBrightness = it }
            slider("Night brightness", settings.nightBrightness) { settings.nightBrightness = it }
        }
        group {
            segments(
                "Driver panel side",
                "Put speed on the side you sit",
                listOf("Left", "Right"),
                if (settings.dockRight) 1 else 0,
            ) { settings.dockRight = it == 1 }
            segments("Clock", null, listOf("Auto", "12 h", "24 h"), settings.clock) {
                settings.clock = it
            }
            toggle("Show date", null, settings.showDate) { settings.showDate = it }
            toggle("Large text", "Easier to read at a glance", settings.largeText) {
                settings.largeText = it
                recreate()
            }
        }
        group {
            toggle("Motion effects", "Entrance, needle sweep and floor lights", settings.motion) {
                settings.motion = it
            }
            toggle("Full screen", "Swipe from an edge for system buttons", settings.fullScreen) {
                settings.fullScreen = it
                applySystemBars()
            }
            toggle("Keep screen on", "While the dashboard is showing", settings.keepScreenOn) {
                settings.keepScreenOn = it
            }
        }
        group {
            toggle(
                "Outside temperature",
                "Sends your rounded location to open-meteo.com",
                settings.weather,
            ) { settings.weather = it }
            segments("Temperature unit", null, listOf("°C", "°F"), if (settings.fahrenheit) 1 else 0) {
                settings.fahrenheit = it == 1
            }
        }
    }

    private fun buildLights() {
        group {
            if (lights.isSetUp) link("Light controls", "Colour, brightness, effects and music") {
                startActivity(Intent(this, LightsActivity::class.java))
            }
            val strip = if (lights.isSetUp) "${lights.name} · ${lights.status()}"
            else "Close the MagicLantern app first, then search"
            link("Light strip", strip) { chooseStrip() }
        }
        if (!lights.isSetUp) return
        group {
            segments(
                "Switch on by itself",
                "When the head unit starts or wakes",
                listOf("Never", "Always", "At night"),
                lights.auto,
            ) { lights.auto = it }
            toggle("Off when the head unit sleeps", null, lights.offOnSleep) {
                lights.offOnSleep = it
            }
            toggle(
                "Match the launcher",
                "Follows the ambient light colour in Display",
                lights.matchLauncher,
            ) { lights.setMatch(it) }
        }
        group {
            choice(
                "Controller type",
                listOf("Automatic (${(LightModel.detect(lights.name) ?: LightModel.ELK).label})") +
                    LightModel.entries.map { it.label },
                lights.modelChoice + 1,
            ) { lights.modelChoice = it - 1 }
            choice(
                "Colour order",
                LightProtocol.ORDERS.mapIndexed { i, order ->
                    if (i == 0) "$order (normal)" else order
                },
                LightProtocol.ORDERS.indexOf(lights.order),
            ) { lights.order = LightProtocol.ORDERS[it] }
        }
        group {
            val paused = lights.link == LightController.Link.PAUSED
            toggle("Let another app connect", "The strip accepts one app at a time", paused) {
                lights.setPaused(it)
            }
            link("Forget this strip", null) { lights.forget() }
        }
    }

    private fun chooseStrip() {
        if (!LightController.isSupported(this)) return toast("This device has no Bluetooth LE")
        if (!LightController.hasPermission(this)) {
            requestPermissions(LightController.permissions, REQUEST_LIGHTS)
            return
        }
        val found = mutableListOf<LightController.Found>()
        val names = ArrayAdapter<String>(this, android.R.layout.simple_list_item_1)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Searching for light strips…")
            .setAdapter(names) { _, which ->
                found.getOrNull(which)?.let { lights.choose(it.address, it.name) }
            }
            .setNegativeButton("Cancel", null)
            .setOnDismissListener { lights.stopScan() }
            .create()
        val started = lights.scan { list ->
            found.clear()
            found += list
            names.clear()
            names.addAll(list.map { if (it.likely) it.name else "${it.name} (other device)" })
        }
        if (!started) {
            toast("Turn Bluetooth on first")
            return open(Intent(SystemSettings.ACTION_BLUETOOTH_SETTINGS))
        }
        dialog.show()
        scroll.postDelayed({
            if (!dialog.isShowing) return@postDelayed
            lights.stopScan()
            dialog.setTitle(
                when {
                    found.any { it.likely } -> "Choose your light strip"
                    found.isNotEmpty() -> "No known strip found. Is it one of these?"
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ->
                        "Nothing found. Location must be on, and MagicLantern closed"
                    else -> "Nothing found. Is the strip on and MagicLantern closed?"
                },
            )
        }, SCAN_MS)
    }

    private fun buildMap() {
        group {
            segments(
                "Map style",
                "Day and night colours switch automatically",
                MapStyle.entries.map { it.label },
                settings.mapStyle,
            ) { settings.mapStyle = it }
            toggle("3D view", "Tilts the map towards the road ahead", settings.map3d) {
                settings.map3d = it
            }
            toggle("3D buildings", "Turn off if the map feels slow", settings.buildings3d) {
                settings.buildings3d = it
            }
            toggle("Extra detail", "Footpaths, minor rails and one-way arrows", settings.mapDetail) {
                settings.mapDetail = it
            }
        }
        group {
            segments(
                "Direction",
                null,
                listOf("Heading up", "North up"),
                if (settings.northUp) 1 else 0,
            ) { settings.northUp = it == 1 }
            segments("Zoom", null, listOf("Near", "Medium", "Far"), settings.mapZoom) {
                settings.mapZoom = it
            }
            toggle("Zoom with speed", "Shows more road when you drive faster", settings.autoZoom) {
                settings.autoZoom = it
            }
        }
        group {
            link("Home address", settings.homeAddress.ifEmpty { "For the Drive home button" }) {
                askText("Home address", settings.homeAddress) { settings.homeAddress = it }
            }
            link("Work address", settings.workAddress.ifEmpty { "For the Drive to work button" }) {
                askText("Work address", settings.workAddress) { settings.workAddress = it }
            }
        }
    }

    private fun buildSpeed() {
        group {
            segments(
                "Speed display",
                null,
                listOf("Dial", "Digital"),
                if (settings.dial) 0 else 1,
            ) { settings.dial = it == 0 }
            segments("Units", null, listOf("km/h", "mph"), if (settings.miles) 1 else 0) {
                settings.miles = it == 1
            }
            val dials = listOf(160, 220, 260, 320)
            choice("Maximum on the dial", dials.map(Int::toString), dials.indexOf(settings.dialMax)) {
                settings.dialMax = dials[it]
            }
        }
        group {
            val limits = listOf(0, 40, 50, 60, 80, 100, 120, 140)
            choice(
                "Speed alert",
                limits.map { if (it == 0) "Off" else it.toString() },
                limits.indexOf(settings.speedLimit),
            ) { settings.speedLimit = limits[it] }
            toggle("Alert sound", "A short beep when you pass the limit", settings.alertSound) {
                settings.alertSound = it
            }
        }
        group {
            toggle("OBD adapter", "Off uses GPS. On falls back to GPS if it disconnects", settings.obd) {
                settings.obd = it
                build()
            }
            if (settings.obd) link("Adapter", settings.obdTarget.ifEmpty { "Not chosen" }) {
                chooseAdapter()
            }
            val steps = (-5..10).toList()
            choice(
                "Match my speedometer",
                steps.map { if (it == 0) "No correction" else "%+d%%".format(it) },
                steps.indexOf(settings.correction),
            ) { settings.correction = steps[it] }
        }
    }

    private fun buildTrip() {
        group {
            toggle("Show trip", "Distance, time, average and top speed", settings.tripStats) {
                settings.tripStats = it
            }
            toggle(
                "New trip each drive",
                "Off keeps counting until you reset it",
                settings.newTripEachDrive,
            ) { settings.newTripEachDrive = it }
            link("Reset trip", null) {
                TripMeter.reset()
                toast("Trip reset")
            }
        }
        group { link("Fuel log", "Fill-ups and economy") { showFuelLog() } }
    }

    private fun buildMusic() = group {
        toggle("Music card", "Shows over the map", settings.showMusic) { settings.showMusic = it }
        val apps = musicApps()
        choice(
            "Preferred music app",
            apps.map { it.first },
            apps.indexOfFirst { it.second == settings.musicApp },
        ) { settings.musicApp = apps[it].second }
        toggle("Resume on start", "Continues the last player", settings.resumeMusic) {
            settings.resumeMusic = it
        }
        link("Music access", "Needed to show the track and cover art") {
            open(Intent(SystemSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    private fun buildSystem() {
        group {
            link("Wi-Fi", null) { open(Intent(SystemSettings.ACTION_WIFI_SETTINGS)) }
            link("Bluetooth", null) { open(Intent(SystemSettings.ACTION_BLUETOOTH_SETTINGS)) }
            link("Sound", null) { open(Intent(SystemSettings.ACTION_SOUND_SETTINGS)) }
            link("Android settings", null) { open(Intent(SystemSettings.ACTION_SETTINGS)) }
        }
        group {
            link("Default home screen", "Choose Auxo as the launcher") {
                open(Intent(SystemSettings.ACTION_HOME_SETTINGS))
            }
            link("Device information", "For troubleshooting") { showDeviceInfo() }
            link("Reset all settings", "Keeps your dock, fuel log and light strip") { confirmReset() }
        }
    }

    // Building blocks

    private fun group(rows: () -> Unit) {
        val card = column().apply {
            setBackgroundResource(R.drawable.card)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        group = card
        rows()
        group = null
        content.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
    }

    private fun row(title: String, detail: String?, control: View?, onClick: (() -> Unit)?) {
        val card = checkNotNull(group)
        if (card.childCount > 0) {
            card.addView(
                View(this).apply { setBackgroundColor(getColor(R.color.divider)) },
                LinearLayout.LayoutParams(-1, maxOf(1, dp(1))).apply {
                    marginStart = dp(16)
                    marginEnd = dp(16)
                },
            )
        }
        val labels = column().apply {
            addView(text(title, 18f, R.color.text_primary))
            if (detail != null) addView(text(detail, 14f, R.color.text_secondary))
        }
        card.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(68)
            clipToPadding = false // The enlarged switch reaches slightly past its bounds.
            setPadding(dp(16), dp(10), dp(16), dp(10))
            addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            if (control != null) {
                addView(control, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(16) })
            }
            if (onClick != null) {
                setBackgroundResource(R.drawable.row_ripple)
                setOnClickListener { onClick() }
            }
        })
    }

    private fun link(title: String, detail: String?, onClick: () -> Unit) {
        val chevron = ImageView(this).apply {
            setImageResource(R.drawable.ic_chevron)
            setColorFilter(getColor(R.color.text_secondary))
        }
        row(title, detail, chevron, onClick)
    }

    @Suppress("DEPRECATION", "UseSwitchCompatOrMaterialCode")
    private fun toggle(title: String, detail: String?, on: Boolean, save: (Boolean) -> Unit) {
        val switch = Switch(this).apply {
            isChecked = on
            contentDescription = title
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = ColorStateList(states, intArrayOf(accent(), 0xFFF1F3F5.toInt()))
            trackTintList =
                ColorStateList(states, intArrayOf(accent(), getColor(R.color.text_secondary)))
            scaleX = 1.25f
            scaleY = 1.25f
            setOnCheckedChangeListener { _, checked -> save(checked) }
        }
        row(title, detail, switch) { switch.toggle() }
    }

    private fun slider(title: String, value: Int, save: (Int) -> Unit) {
        val label = text("", 15f, R.color.text_secondary).apply { minWidth = dp(64) }
        fun describe(percent: Int) { label.text = if (percent >= 100) "System" else "$percent%" }
        describe(value)
        val bar = SeekBar(this).apply {
            max = 100
            progress = value
            contentDescription = title
            progressTintList = ColorStateList.valueOf(accent())
            thumbTintList = ColorStateList.valueOf(accent())
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    save(progress)
                    describe(progress)
                    applyBrightness()
                }

                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }
        val control = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(bar, LinearLayout.LayoutParams(dp(240), dp(48)))
            addView(label)
        }
        row(title, null, control, null)
    }

    /** One dot per ambient colour. The choice recolours this screen at once. */
    private fun swatches() {
        val dots = LinearLayout(this)
        Ambient.entries.forEachIndexed { index, item ->
            val on = index == settings.ambient
            dots.addView(
                View(this).apply {
                    contentDescription = item.label
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(item.color(night))
                        if (on) setStroke(dp(3), getColor(R.color.text_primary))
                    }
                    setOnClickListener {
                        settings.ambient = index
                        lights.followLauncher()
                        scroll.rootView.findViewById<View>(android.R.id.content).let { root ->
                            (root as ViewGroup).getChildAt(0).background =
                                AmbientDrawable(night, accent())
                        }
                        build()
                    }
                    pressable()
                },
                LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginStart = dp(8) },
            )
        }
        row("Ambient light", Ambient.of(settings).label, dots, null)
    }

    private fun accent() = Ambient.of(settings).color(night)

    private fun segments(
        title: String,
        detail: String?,
        options: List<String>,
        selected: Int,
        save: (Int) -> Unit,
    ) {
        val bar = LinearLayout(this).apply {
            setBackgroundResource(R.drawable.chip)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        options.forEachIndexed { index, option ->
            val on = index == selected
            bar.addView(
                text(option, 16f, if (on) R.color.text_primary else R.color.text_secondary).apply {
                    gravity = Gravity.CENTER
                    minWidth = dp(92)
                    setPadding(dp(14), 0, dp(14), 0)
                    if (on) setBackgroundResource(R.drawable.segment)
                    setOnClickListener {
                        save(index)
                        build()
                    }
                },
                LinearLayout.LayoutParams(-2, dp(44)),
            )
        }
        row(title, detail, bar, null)
    }

    private fun choice(title: String, options: List<String>, selected: Int, save: (Int) -> Unit) {
        link(title, options.getOrNull(selected) ?: "Not set") {
            AlertDialog.Builder(this)
                .setTitle(title)
                .setSingleChoiceItems(options.toTypedArray(), selected) { dialog, which ->
                    save(which)
                    dialog.dismiss()
                    build()
                }
                .show()
        }
    }

    private fun askText(title: String, value: String, hint: String = "", save: (String) -> Unit) {
        val input = EditText(this).apply {
            setText(value)
            this.hint = hint
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(inset(input))
            .setPositiveButton("Save") { _, _ ->
                save(input.text.toString().trim())
                build()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // Actions

    private fun confirmReset() {
        AlertDialog.Builder(this)
            .setTitle("Reset all settings?")
            .setMessage("Your name, car, map and display choices go back to their defaults.")
            .setPositiveButton("Reset") { _, _ ->
                settings.reset()
                recreate()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun carTitle() = CarLibrary.selected(this, settings).title

    private fun pickPicture() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("image/*")
        runCatching { @Suppress("DEPRECATION") startActivityForResult(intent, REQUEST_PICTURE) }
            .onFailure { toast("This device has no file picker") }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (requestCode != REQUEST_PICTURE || resultCode != RESULT_OK) return
        val saved = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val options = BitmapFactory.Options().apply {
                inSampleSize = 1
                // Head units have little memory, so large photos are scaled down.
                while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize > 1600) inSampleSize *= 2
            }
            val picture = contentResolver.openInputStream(uri)
                ?.use { BitmapFactory.decodeStream(it, null, options) }
            val part = File(filesDir, "car.part")
            part.outputStream().use {
                checkNotNull(picture).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            check(part.renameTo(CarLibrary.ownPictureFile(this)))
        }.isSuccess
        if (saved) settings.ownPicture = true else toast("Couldn’t read that picture")
        build()
    }

    @SuppressLint("MissingPermission", "InlinedApi")
    private fun chooseAdapter() {
        if (!ObdReader.canUseBluetooth(this)) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQUEST_BLUETOOTH)
            return
        }
        val paired = runCatching {
            getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
                .map { (it.name ?: it.address) to it.address }
                .sortedBy { it.first }
        }.getOrDefault(emptyList())
        val options = paired.map { it.first } + "Wi-Fi adapter…" + "Pair a new Bluetooth device…"
        AlertDialog.Builder(this)
            .setTitle("OBD adapter")
            .setItems(options.toTypedArray()) { _, which ->
                when (which) {
                    paired.size -> askWifiAdapter()
                    paired.size + 1 -> open(Intent(SystemSettings.ACTION_BLUETOOTH_SETTINGS))
                    else -> {
                        settings.obdTarget = paired[which].second
                        build()
                    }
                }
            }
            .show()
    }

    private fun askWifiAdapter() {
        val current = settings.obdTarget.takeIf { ObdEndpoint.parse(it) != null }
        askText("Wi-Fi adapter address", current ?: "192.168.0.10:35000") {
            if (ObdEndpoint.parse(it) != null) settings.obdTarget = it
            else toast("Use a local address such as 192.168.0.10:35000")
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        if (requestCode == REQUEST_LIGHTS) {
            if (LightController.hasPermission(this)) {
                if (lights.isSetUp) lights.restart()
                chooseStrip()
            } else {
                toast("Lights need the Nearby devices permission")
            }
            return
        }
        if (requestCode != REQUEST_BLUETOOTH) return
        // Without Bluetooth access a Wi-Fi adapter still works.
        if (ObdReader.canUseBluetooth(this)) chooseAdapter() else askWifiAdapter()
    }

    private fun musicApps(): List<Pair<String, String>> {
        val intent = Intent("android.media.browse.MediaBrowserService")
        val found = packageManager.queryIntentServices(intent, 0).map {
            it.serviceInfo.applicationInfo.loadLabel(packageManager).toString() to
                it.serviceInfo.packageName
        }
        return listOf("None" to "") + found.distinctBy { it.second }.sortedBy { it.first }
    }

    private fun showFuelLog() {
        val log = FuelLog(this)
        AlertDialog.Builder(this)
            .setTitle("Fuel log")
            .setMessage(log.summary())
            .setPositiveButton("Add fill-up") { _, _ -> addFillUp(log) }
            .setNeutralButton("Remove last") { _, _ -> log.removeLast() }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun addFillUp(log: FuelLog) {
        val form = column()
        val fields = listOf("Litres", "Total cost", "Odometer (km)").map { hint ->
            EditText(this).also {
                it.hint = hint
                it.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                form.addView(it)
            }
        }
        AlertDialog.Builder(this)
            .setTitle("Add fill-up")
            .setView(inset(form))
            .setPositiveButton("Save") { _, _ ->
                val (litres, cost, odometer) = fields.map { it.text.toString().toDoubleOrNull() }
                if (litres == null || litres <= 0 || cost == null || odometer == null) {
                    toast("Fill in all three numbers")
                } else {
                    log.add(FillUp(System.currentTimeMillis(), litres, cost, odometer))
                    showFuelLog()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showDeviceInfo() {
        val memory = ActivityManager.MemoryInfo()
        (getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
        val screen = resources.displayMetrics
        val report = """
            Model: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})
            Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})
            Board: ${Build.HARDWARE} / ${Build.BOARD}
            CPU: ${Build.SUPPORTED_ABIS.joinToString()}
            Memory: ${memory.totalMem shr 20} MB, ${memory.availMem shr 20} MB free
            Screen: ${screen.widthPixels} × ${screen.heightPixels}, ${screen.densityDpi} dpi
        """.trimIndent()
        AlertDialog.Builder(this)
            .setTitle("Device information")
            .setMessage(report)
            .setPositiveButton("Copy") { _, _ ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Device information", report))
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun open(intent: Intent) {
        runCatching { startActivity(intent) }
            .onFailure { toast(getString(R.string.no_settings_screen)) }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun text(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(getColor(color))
    }

    private fun inset(view: View) = FrameLayout(this).apply {
        setPadding(dp(20), dp(8), dp(20), 0)
        addView(view, ViewGroup.LayoutParams(-1, -2))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_LIGHTS = "lights"
        private const val KEY_SECTION = "section"
        private const val REQUEST_PICTURE = 1
        private const val REQUEST_BLUETOOTH = 2
        private const val REQUEST_LIGHTS = 3
        private const val SCAN_MS = 12_000L
    }
}
