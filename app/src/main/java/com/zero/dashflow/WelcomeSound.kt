package com.zero.dashflow

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.cardash.launcher.NameVoice
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Quiet theme, then "welcome aboard" for the brand, then the driver's name. */
class WelcomeSound(private val context: Context) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .build()
    private val players = mutableListOf<MediaPlayer>()
    private var released = false

    /** Does file work, so call it off the main thread. Playback starts on the main thread. */
    fun prepareAndPlay(brand: String, driver: String) {
        val clips = mutableListOf<String>()
        val brandClip = "welcome/airline/$brand.mp3"
        clips += if (exists(brandClip)) brandClip else "welcome/airline/none.mp3"

        val name = book().speak(driver)
        clips += name.clips.map { "welcome/names/$it" }
        val spoken = name.text?.let { runCatching { record(it) }.getOrNull() }

        val theme = player { player ->
            context.resources.openRawResourceFd(R.raw.entrance_theme).use {
                player.setDataSource(it.fileDescriptor, it.startOffset, it.length)
            }
        }
        val speech = clips.mapNotNull { path ->
            player { player ->
                context.assets.openFd(path).use {
                    player.setDataSource(it.fileDescriptor, it.startOffset, it.length)
                }
            }
        } + listOfNotNull(spoken?.let { file -> player { it.setDataSource(file.path) } })
        spoken?.delete() // The player keeps its own descriptor open.

        main.post {
            players += listOfNotNull(theme) + speech
            if (released || audio.isMusicActive ||
                audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            ) {
                release()
                return@post
            }
            theme?.setVolume(THEME_VOLUME, THEME_VOLUME)
            theme?.start()
            main.postDelayed({ playNext(speech) }, SPEECH_DELAY_MS)
        }
    }

    fun release() {
        released = true
        main.removeCallbacksAndMessages(null)
        players.forEach { it.release() }
        players.clear()
        audio.abandonAudioFocusRequest(focus)
    }

    private fun playNext(queue: List<MediaPlayer>) {
        val player = queue.firstOrNull()
        if (player == null) {
            main.postDelayed(::release, THEME_TAIL_MS)
            return
        }
        player.setOnCompletionListener { playNext(queue.drop(1)) }
        player.start()
    }

    private fun player(source: (MediaPlayer) -> Unit): MediaPlayer? {
        val player = MediaPlayer()
        return try {
            player.setAudioAttributes(attributes)
            source(player)
            player.prepare()
            player
        } catch (e: Exception) {
            Log.w("WelcomeSound", "Clip unavailable", e)
            player.release()
            null
        }
    }

    private fun exists(path: String) =
        runCatching { context.assets.openFd(path).close() }.isSuccess

    private fun book(): NameBook {
        val files = context.assets.list("welcome/names").orEmpty().toList()
        return context.assets.open("welcome/names.txt").bufferedReader().useLines {
            NameBook(it, files)
        }
    }

    private fun record(text: String): File? {
        val (analysis, sound) = listOf("en-US_ta.bin", "en-US_lh0_sg.bin").map(::unpack)
        val pcm = NameVoice.pcm(analysis.path, sound.path, text) ?: return null
        val out = ByteBuffer.allocate(pcm.size + 44).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray()).putInt(pcm.size + 36).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2)
            .putShort(2).putShort(16).put("data".toByteArray()).putInt(pcm.size)
        val samples = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        // The voice is louder than the recordings.
        while (samples.hasRemaining()) out.putShort((samples.get() / 2).toShort())
        return File.createTempFile("name", ".wav", context.cacheDir).apply { writeBytes(out.array()) }
    }

    /** The native voice needs real files, not assets. */
    private fun unpack(name: String): File {
        val file = File(context.noBackupFilesDir, "voice-$name")
        if (file.exists()) return file
        val part = File(file.path + ".part")
        context.assets.open("welcome/voice/$name").use { input ->
            part.outputStream().use(input::copyTo)
        }
        check(part.renameTo(file)) { "Could not store $name" }
        return file
    }

    private companion object {
        const val RATE = 16_000
        const val THEME_VOLUME = 0.08f
        const val SPEECH_DELAY_MS = 1100L
        const val THEME_TAIL_MS = 2500L
    }
}
