package com.zero.dashflow

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Minimal ELM327 conversation: set up the adapter, then ask for speed (PID 010D). */
class ObdProtocol(private val input: InputStream, private val output: OutputStream) {

    fun initialize() {
        val id = exchange("ATI").uppercase(Locale.ROOT)
        if (KNOWN.none { it in id }) throw IOException("Unrecognised adapter")
        listOf("ATE0", "ATL0", "ATH0", "ATTP0").forEach { command ->
            if (exchange(command).lines().none { it.trim().equals("OK", true) }) {
                throw IOException("Adapter refused $command")
            }
        }
    }

    fun speedKmh(): Int? = decodeSpeed(exchange("010D"))

    private fun exchange(command: String): String {
        output.write("$command\r".toByteArray(Charsets.US_ASCII))
        output.flush()
        val reply = StringBuilder()
        while (reply.length < 1024) {
            when (val c = input.read()) {
                -1 -> throw EOFException("Adapter disconnected")
                '>'.code -> return reply.toString().replace('\r', '\n')
                else -> reply.append(c.toChar())
            }
        }
        throw IOException("Missing ELM prompt")
    }

    companion object {
        private val KNOWN = listOf("ELM327", "ELM329", "OBDLINK", "STN")
        private val SPEED = Regex("410D([0-9A-F]{2})")

        /** Null if there is no answer, or if two control units disagree. */
        fun decodeSpeed(reply: String): Int? = reply.lines().mapNotNull { line ->
            val compact = line.uppercase(Locale.ROOT).filterNot(Char::isWhitespace)
                .removePrefix("SEARCHING...")
            SPEED.matchEntire(compact)?.groupValues?.get(1)?.toInt(16)
        }.distinct().singleOrNull()
    }
}

/** A Wi-Fi adapter address. Only private networks are accepted. */
data class ObdEndpoint(val host: String, val port: Int) {
    companion object {
        fun parse(value: String): ObdEndpoint? {
            val host = value.substringBefore(':')
            val port = value.substringAfter(':', "").toIntOrNull() ?: return null
            val octets = host.split('.').map { it.toIntOrNull() ?: return null }
            if (octets.size != 4 || octets.any { it !in 0..255 } || port !in 1..65535) return null
            val private = octets[0] == 10 ||
                (octets[0] == 192 && octets[1] == 168) ||
                (octets[0] == 172 && octets[1] in 16..31)
            return if (private) ObdEndpoint(host, port) else null
        }
    }
}

/** Keeps a connection to the adapter alive and reports speed on the main thread. */
class ObdReader(
    private val context: Context,
    private val target: String,
    private val onSpeed: (Int) -> Unit,
    private val onLost: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val active = AtomicReference<Closeable?>()
    private val timer = ScheduledThreadPoolExecutor(1)
    @Volatile private var stopped = false
    private val worker = Thread(::run, "obd")

    fun start() = worker.start()

    fun stop() {
        stopped = true
        main.removeCallbacksAndMessages(null)
        worker.interrupt()
        close()
    }

    private fun run() {
        var backoff = 2L
        try {
            while (!stopped) {
                try {
                    val adapter = connect()
                    timed(5) { adapter.initialize() }
                    var misses = 0
                    var first = true
                    while (!stopped) {
                        // The first request makes the adapter search for the car's protocol.
                        val kmh = timed(if (first) 15 else 3) { adapter.speedKmh() }
                        first = false
                        if (kmh == null) {
                            if (++misses >= 3) break
                            Thread.sleep(1000)
                        } else {
                            misses = 0
                            backoff = 2
                            main.post { if (!stopped) onSpeed(kmh) }
                            Thread.sleep(250)
                        }
                    }
                } catch (_: IOException) {
                    // Out of range, switched off or not an OBD adapter: retry below.
                } catch (_: SecurityException) {
                    // Bluetooth permission missing: retry below in case it is granted.
                } finally {
                    close()
                }
                main.post { if (!stopped) onLost() }
                if (!stopped) Thread.sleep(backoff * 1000)
                backoff = minOf(30, backoff * 2)
            }
        } catch (_: InterruptedException) {
            // stop() was called.
        } finally {
            timer.shutdownNow()
        }
    }

    @SuppressLint("MissingPermission")
    private fun connect(): ObdProtocol {
        ObdEndpoint.parse(target)?.let { endpoint ->
            val socket = Socket()
            active.set(socket)
            socket.connect(InetSocketAddress(endpoint.host, endpoint.port), 5000)
            socket.tcpNoDelay = true
            return ObdProtocol(socket.getInputStream().buffered(), socket.getOutputStream())
        }
        if (!canUseBluetooth(context)) throw SecurityException("Bluetooth not allowed")
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        val device = adapter?.bondedDevices?.firstOrNull { it.address == target }
            ?: throw IOException("Adapter is not paired")
        val socket = device.createRfcommSocketToServiceRecord(SERIAL_PORT)
        active.set(socket)
        timed(12) { socket.connect() }
        return ObdProtocol(socket.inputStream.buffered(), socket.outputStream)
    }

    /** Blocking reads have no timeout of their own, so closing the socket ends them. */
    private fun <T> timed(seconds: Long, action: () -> T): T {
        val socket = active.get() ?: throw IOException("Not connected")
        val limit = timer.schedule({ runCatching { socket.close() } }, seconds, TimeUnit.SECONDS)
        try {
            return action()
        } finally {
            limit.cancel(false)
        }
    }

    private fun close() {
        runCatching { active.getAndSet(null)?.close() }
    }

    companion object {
        private val SERIAL_PORT = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

        fun canUseBluetooth(context: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    }
}
