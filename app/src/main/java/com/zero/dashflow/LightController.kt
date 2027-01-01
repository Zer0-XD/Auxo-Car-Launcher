package com.zero.dashflow

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.Calendar
import java.util.UUID

/**
 * Keeps the Bluetooth LED strip connected and in the chosen state. Everything runs on the main
 * thread. Choices made while the strip is out of reach are sent once it connects.
 */
@SuppressLint("MissingPermission") // Checked in connect() and scan().
class LightController private constructor(private val context: Context) {

    enum class Link { NONE, NO_BLUETOOTH, NO_PERMISSION, BLUETOOTH_OFF, PAUSED, CONNECTING, READY }
    enum class Mode { COLOR, EFFECT, MUSIC }

    private val prefs = context.getSharedPreferences("lights", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val listeners = LinkedHashSet<() -> Unit>()

    var link = Link.NONE
        private set

    // Chosen state, kept apart from Settings so that a colour change never rebuilds the dashboard.
    val address get() = prefs.getString("address", "").orEmpty()
    val name get() = prefs.getString("name", "").orEmpty()
    val isSetUp get() = address.isNotEmpty()
    val on get() = prefs.getBoolean("on", false)
    val color get() = prefs.getInt("color", 0xFF0A4DFF.toInt())
    val brightness get() = prefs.getInt("brightness", 80)
    val effect get() = prefs.getInt("effect", -1)
    val speed get() = prefs.getInt("speed", 50)
    val music get() = prefs.getInt("music", 0)
    val sensitivity get() = prefs.getInt("sensitivity", 60)
    val mode get() = Mode.entries[prefs.getInt("mode", 0).coerceIn(0, 2)]
    val matchLauncher get() = prefs.getBoolean("match", false)

    /** Position in [LightModel], or -1 to go by the Bluetooth name. */
    var modelChoice
        get() = prefs.getInt("model", -1)
        set(value) {
            save { putInt("model", value) }
            restart()
        }
    var order
        get() = prefs.getString("order", null) ?: "RGB"
        set(value) {
            save { putString("order", value) }
            sendAll()
        }
    var auto
        get() = prefs.getInt("auto", AUTO_OFF)
        set(value) = save { putInt("auto", value) }
    var offOnSleep
        get() = prefs.getBoolean("off_on_sleep", true)
        set(value) = save { putBoolean("off_on_sleep", value) }

    val model: LightModel
        get() = LightModel.entries.getOrNull(modelChoice)
            ?: LightModel.detect(name) ?: LightModel.ELK

    val favourites: List<Int>
        get() = prefs.getString("favourites", "").orEmpty().split(',').mapNotNull(String::toIntOrNull)

    private var awake = false
    private var paused = false
    private var lastNight: Boolean? = null
    private var unsent = false

    private var gatt: BluetoothGatt? = null
    private var target: BluetoothGattCharacteristic? = null
    private val queue = LinkedHashMap<String, ByteArray>()
    private var writing = false
    private var failures = 0
    private var attempt = 0

    fun listen(listener: () -> Unit) = listeners.add(listener)
    fun unlisten(listener: () -> Unit) = listeners.remove(listener)
    private fun changed() = listeners.toList().forEach { it() }

    private fun save(edit: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(edit).apply()
        changed()
    }

    fun status() = when (link) {
        Link.NONE -> "No strip chosen"
        Link.NO_BLUETOOTH -> "This device has no Bluetooth LE"
        Link.NO_PERMISSION -> "Bluetooth permission needed"
        Link.BLUETOOTH_OFF -> "Bluetooth is off"
        Link.PAUSED -> "Released for other apps"
        Link.CONNECTING -> if (attempt > 1) "Not reachable, trying again" else "Connecting…"
        Link.READY -> "Connected"
    }

    // What the user can do

    fun setPower(value: Boolean) {
        save { putBoolean("on", value) }
        if (value) sendAll() else send("power", LightProtocol.frame(model.off))
    }

    fun setColor(value: Int, fromLauncher: Boolean = false) {
        val plain = mode == Mode.COLOR
        save {
            putInt("color", value)
            putInt("mode", Mode.COLOR.ordinal)
            putBoolean("on", true)
            putBoolean("match", fromLauncher)
        }
        // While dragging on the wheel only the colour itself needs to go out.
        if (plain && sentOn) send("mode", LightProtocol.color(model, value, order)) else sendAll()
    }

    fun setBrightness(value: Int) {
        save { putInt("brightness", value.coerceIn(1, 100)) }
        if (on) send("brightness", LightProtocol.frame(model.brightness, 'i' to brightness))
    }

    fun setEffect(code: Int) {
        save {
            putInt("effect", code)
            putInt("mode", Mode.EFFECT.ordinal)
            putBoolean("on", true)
            putBoolean("match", false)
        }
        sendAll()
    }

    fun setSpeed(value: Int) {
        save { putInt("speed", value.coerceIn(1, 100)) }
        if (on && mode == Mode.EFFECT) send("speed", LightProtocol.frame(model.speed, 'v' to speed))
    }

    fun setMusic(index: Int) {
        save {
            putInt("music", index)
            putInt("mode", Mode.MUSIC.ordinal)
            putBoolean("on", true)
            putBoolean("match", false)
        }
        sendAll()
    }

    fun setSensitivity(value: Int) {
        save { putInt("sensitivity", value.coerceIn(1, 100)) }
        if (on && mode == Mode.MUSIC) {
            send("sensitivity", LightProtocol.frame(LightProtocol.MIC_SENSITIVITY, 'v' to sensitivity))
        }
    }

    fun setMatch(value: Boolean) {
        if (value) setColor(Ambient.of(Settings(context)).led, fromLauncher = true)
        else save { putBoolean("match", false) }
    }

    fun toggleFavourite(value: Int) {
        val list = if (value in favourites) favourites - value
        else (favourites + value).takeLast(MAX_FAVOURITES)
        save { putString("favourites", list.joinToString(",")) }
    }

    fun choose(address: String, name: String) {
        save {
            putString("address", address)
            putString("name", name)
            putInt("model", -1)
            putBoolean("on", true)
        }
        paused = false
        unsent = true // Lighting up shows straight away that the right strip was picked.
        restart()
    }

    fun forget() {
        save {
            remove("address")
            remove("name")
        }
        restart()
    }

    /** The strip accepts one app at a time, so this lets MagicLantern or a phone in. */
    fun setPaused(value: Boolean) {
        paused = value
        restart()
    }

    // Driving along with the launcher

    /** Called whenever the dashboard is built: at start, and when its look changes. */
    fun onDashboard(night: Boolean) {
        val before = lastNight
        lastNight = night
        if (!awake) {
            wake()
        } else if (auto == AUTO_NIGHT && before != null && before != night) {
            setPower(night)
        }
        followLauncher()
    }

    fun followLauncher() {
        if (!matchLauncher) return
        val wanted = Ambient.of(Settings(context)).led
        if (wanted == color) return
        if (on) setColor(wanted, fromLauncher = true) else save { putInt("color", wanted) }
    }

    fun wake() {
        if (awake) return
        awake = true
        handler.removeCallbacks(hangUp)
        when (auto) {
            AUTO_ALWAYS -> prefs.edit().putBoolean("on", true).apply()
            AUTO_NIGHT -> prefs.edit().putBoolean("on", DayNight.isNight(context)).apply()
        }
        if (auto != AUTO_OFF || (offOnSleep && on)) unsent = true
        attempt = 0
        if (link == Link.READY) sendAll() else connect()
        changed()
    }

    /** The head unit is going to sleep. Goodbye is said before hanging up. */
    fun sleep() {
        if (!awake) return
        awake = false
        handler.removeCallbacks(retry)
        if (offOnSleep && link == Link.READY) {
            send("power", LightProtocol.frame(model.off))
            handler.postDelayed(hangUp, 1500)
        } else {
            hangUp.run()
        }
    }

    // Connection

    private val hangUp = Runnable { disconnect() }
    private val retry = Runnable { connect() }
    private val timeout = Runnable { lost() }

    fun restart() {
        disconnect()
        attempt = 0
        connect()
    }

    private fun show(value: Link) {
        link = value
        changed()
    }

    private fun connect() {
        handler.removeCallbacks(retry)
        if (!isSetUp) return show(Link.NONE)
        if (paused) return show(Link.PAUSED)
        if (!awake || gatt != null) return
        val adapter = adapter?.takeIf { isSupported(context) } ?: return show(Link.NO_BLUETOOTH)
        if (!hasPermission(context)) return show(Link.NO_PERMISSION)
        if (!adapter.isEnabled) {
            handler.postDelayed(retry, 10_000)
            return show(Link.BLUETOOTH_OFF)
        }
        attempt++
        show(Link.CONNECTING)
        gatt = runCatching {
            adapter.getRemoteDevice(address)
                .connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        }.getOrNull()
        if (gatt == null) lost() else handler.postDelayed(timeout, CONNECT_TIMEOUT_MS)
    }

    private fun disconnect() {
        listOf(hangUp, retry, timeout, watchdog, pumpLater).forEach(handler::removeCallbacks)
        handshakes.forEach(handler::removeCallbacks)
        handshakes.clear()
        gatt?.let {
            runCatching { it.disconnect() }
            runCatching { it.close() }
        }
        gatt = null
        target = null
        queue.clear()
        writing = false
        failures = 0
        sentOn = false
        if (link == Link.READY) link = Link.CONNECTING
    }

    private fun lost() {
        if (queue.isNotEmpty()) unsent = true
        disconnect()
        if (!awake) return
        show(if (isSetUp) Link.CONNECTING else Link.NONE)
        handler.postDelayed(retry, RETRY_MS[attempt.coerceAtMost(RETRY_MS.size - 1)])
    }

    private val callback = object : BluetoothGattCallback() {
        private fun onMain(source: BluetoothGatt, action: () -> Unit) {
            handler.post { if (source === gatt) action() }
        }

        override fun onConnectionStateChange(source: BluetoothGatt, status: Int, state: Int) =
            onMain(source) {
                if (state == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    if (!source.discoverServices()) lost()
                } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                    lost()
                }
            }

        override fun onServicesDiscovered(source: BluetoothGatt, status: Int) =
            onMain(source) { greet(source) }

        override fun onCharacteristicWrite(
            source: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) = onMain(source) {
            failures = 0
            handler.removeCallbacks(watchdog)
            handler.postDelayed(pumpLater, GAP_MS)
        }
    }

    private val handshakes = mutableListOf<Runnable>()

    private fun greet(source: BluetoothGatt) {
        val all = source.services.flatMap { it.characteristics }
        target = all.firstOrNull { it.uuid == uuid(model.characteristic) }
            ?: all.firstOrNull { it.uuid == uuid(0xFFF3) || it.uuid == uuid(0xFFE1) }
        if (target == null) return lost()
        handler.removeCallbacks(timeout)
        val now = Calendar.getInstance()
        val clock = arrayOf(
            'h' to now.get(Calendar.HOUR_OF_DAY),
            'm' to now.get(Calendar.MINUTE),
            's' to now.get(Calendar.SECOND),
            'd' to (now.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1, // Monday is 1.
        )
        // These controllers ignore everything until greeted, and need a second between frames.
        val steps = model.handshake
        steps.forEachIndexed { i, step ->
            later(i * 1000L) { write(LightProtocol.frame(step, *clock)) }
        }
        later(steps.size * 1000L) {
            attempt = 0
            writing = false
            show(Link.READY)
            // The greeting switches some strips off, so they get the full state again.
            if (unsent || (steps.isNotEmpty() && on)) sendAll()
        }
    }

    private fun later(delay: Long, action: () -> Unit) {
        val step = Runnable(action)
        handshakes += step
        handler.postDelayed(step, delay)
    }

    // Sending

    /** Whether this connection has already switched the strip on. */
    private var sentOn = false

    private fun sendAll() {
        if (link != Link.READY) {
            unsent = true
            return
        }
        unsent = false
        val model = model
        if (!on) return send("power", LightProtocol.frame(model.off))
        send("power", LightProtocol.frame(model.on))
        if (model.hasMusic && (mode == Mode.MUSIC || micOn)) {
            micOn = mode == Mode.MUSIC
            send(
                "mic",
                LightProtocol.frame(if (micOn) LightProtocol.MIC_ON else LightProtocol.MIC_OFF),
            )
        }
        when (mode) {
            Mode.COLOR -> send("mode", LightProtocol.color(model, color, order))
            Mode.EFFECT -> {
                send("mode", LightProtocol.frame(model.effect, 'v' to effect.coerceAtLeast(0)))
                send("speed", LightProtocol.frame(model.speed, 'v' to speed))
            }
            Mode.MUSIC -> {
                send("mode", LightProtocol.frame(LightProtocol.MIC_MODE, 'v' to 0x80 + music))
                send(
                    "sensitivity",
                    LightProtocol.frame(LightProtocol.MIC_SENSITIVITY, 'v' to sensitivity),
                )
            }
        }
        send("brightness", LightProtocol.frame(model.brightness, 'i' to brightness))
        sentOn = true
    }

    private var micOn = false

    /** A newer command of the same kind replaces one still waiting, so dragging never lags. */
    private fun send(kind: String, bytes: ByteArray) {
        if (link != Link.READY) {
            unsent = true
            return
        }
        if (kind == "power") {
            queue.clear() // Everything waiting is out of date once power changes.
            sentOn = false
        }
        queue[kind] = bytes
        pump()
    }

    private val pumpLater = Runnable {
        writing = false
        pump()
    }

    /** Some controllers never confirm a write. */
    private val watchdog = Runnable {
        writing = false
        pump()
    }

    private fun pump() {
        if (writing || link != Link.READY) return
        val (kind, bytes) = queue.entries.firstOrNull() ?: return
        writing = true
        if (write(bytes)) {
            queue.remove(kind)
            handler.postDelayed(watchdog, 800)
        } else if (++failures > 20) {
            lost()
        } else {
            handler.postDelayed(pumpLater, 80)
        }
    }

    @Suppress("DEPRECATION")
    private fun write(bytes: ByteArray): Boolean {
        val gatt = gatt ?: return false
        val target = target ?: return false
        val quick = target.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
        val type = if (quick) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(target, bytes, type) == BluetoothStatusCodes.SUCCESS
            } else {
                target.writeType = type
                target.value = bytes
                gatt.writeCharacteristic(target)
            }
        }.getOrDefault(false)
    }

    // Finding strips

    class Found(val address: String, val name: String, val signal: Int) {
        val likely = LightModel.detect(name) != null
    }

    private var scan: ScanCallback? = null

    /** Reports nearby named devices, likely strips first. False if scanning can't start. */
    fun scan(onFound: (List<Found>) -> Unit): Boolean {
        stopScan()
        if (!hasPermission(context) || adapter?.isEnabled != true) return false
        val scanner = adapter?.bluetoothLeScanner ?: return false
        val found = HashMap<String, Found>()
        val callback = object : ScanCallback() {
            override fun onScanResult(type: Int, result: ScanResult) {
                val name = result.scanRecord?.deviceName ?: result.device.name ?: return
                if (name.isBlank()) return
                val item = Found(result.device.address, name.trim(), result.rssi)
                handler.post {
                    if (scan !== this) return@post
                    val isNew = found.put(item.address, item) == null
                    if (isNew) onFound(
                        found.values.sortedWith(
                            compareByDescending<Found> { it.likely }.thenByDescending { it.signal },
                        ),
                    )
                }
            }
        }
        val fast = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        return runCatching { scanner.startScan(null, fast, callback) }
            .onSuccess { scan = callback }.isSuccess
    }

    fun stopScan() {
        scan?.let { runCatching { adapter?.bluetoothLeScanner?.stopScan(it) } }
        scan = null
    }

    companion object {
        const val AUTO_OFF = 0
        const val AUTO_ALWAYS = 1
        const val AUTO_NIGHT = 2
        const val MAX_FAVOURITES = 6
        private const val CONNECT_TIMEOUT_MS = 20_000L
        private const val GAP_MS = 25L
        private val RETRY_MS = longArrayOf(1000, 1000, 3000, 8000, 20_000, 30_000)

        @SuppressLint("StaticFieldLeak") // Holds the application context only.
        private var instance: LightController? = null

        fun get(context: Context) = instance
            ?: LightController(context.applicationContext).also { instance = it }

        private fun uuid(short: Int) =
            UUID.fromString("0000%04x-0000-1000-8000-00805f9b34fb".format(short))

        fun isSupported(context: Context) =
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)

        /** Before Android 12, finding Bluetooth LE devices counts as using the location. */
        val permissions: Array<String> =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
            }

        fun hasPermission(context: Context) = permissions.all {
            context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }
    }
}
