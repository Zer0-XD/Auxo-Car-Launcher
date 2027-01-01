package com.zero.dashflow

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast

/** Now playing card for whichever app currently owns playback. */
class MediaPane(private val activity: Activity, private val preferredApp: String) {

    private val sessions =
        activity.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private val audio = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val listener = ComponentName(activity, MediaListenerService::class.java)

    private val title: TextView = activity.findViewById(R.id.track_title)
    private val artist: TextView = activity.findViewById(R.id.track_artist)
    private val artwork: ImageView = activity.findViewById(R.id.artwork)
    private val playPause: ImageButton = activity.findViewById(R.id.play_pause)

    private var controllers: List<MediaController> = emptyList()
    private var active: MediaController? = null
    private var listening = false

    private val sessionsChanged =
        MediaSessionManager.OnActiveSessionsChangedListener { watch(it.orEmpty()) }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = select()
        override fun onMetadataChanged(metadata: MediaMetadata?) = render()
    }

    init {
        activity.findViewById<View>(R.id.previous).setOnClickListener {
            active?.transportControls?.skipToPrevious()
                ?: sendKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        }
        activity.findViewById<View>(R.id.next).setOnClickListener {
            active?.transportControls?.skipToNext() ?: sendKey(KeyEvent.KEYCODE_MEDIA_NEXT)
        }
        playPause.setOnClickListener {
            val controller = active
            when {
                // With nothing to control, start the chosen player if there is one.
                controller == null -> if (!openPlayer()) sendKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                controller.isPlaying() -> controller.transportControls.pause()
                else -> controller.transportControls.play()
            }
        }
        activity.findViewById<View>(R.id.track).setOnClickListener {
            if (listening) openPlayer() else openAccessSettings()
        }
        artwork.clipToOutline = true
        artwork.setOnClickListener { openPlayer() }
    }

    fun start() {
        stop()
        try {
            sessions.addOnActiveSessionsChangedListener(sessionsChanged, listener)
            listening = true
            watch(sessions.getActiveSessions(listener))
        } catch (_: SecurityException) {
            // Notification access not granted yet. The buttons still work through media keys.
            render()
        }
    }

    fun stop() {
        if (listening) sessions.removeOnActiveSessionsChangedListener(sessionsChanged)
        listening = false
        controllers.forEach { it.unregisterCallback(callback) }
        controllers = emptyList()
        active = null
    }

    private fun watch(updated: List<MediaController>) {
        controllers.forEach { it.unregisterCallback(callback) }
        controllers = updated
        controllers.forEach { it.registerCallback(callback) }
        select()
    }

    private fun select() {
        active = controllers.firstOrNull { it.isPlaying() }
            // Otherwise stay on the paused player the user was using.
            ?: controllers.firstOrNull { it.sessionToken == active?.sessionToken }
            ?: controllers.firstOrNull()
        render()
    }

    private fun render() {
        val metadata = active?.metadata
        val track = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
        val performer = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
        when {
            !listening -> {
                title.setText(R.string.enable_media_access)
                artist.setText(R.string.enable_media_detail)
            }
            track.isNullOrEmpty() -> {
                title.setText(R.string.nothing_playing)
                artist.setText(R.string.tap_play)
            }
            else -> {
                title.text = track
                artist.text = performer
            }
        }
        val cover = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        if (cover != null) {
            artwork.scaleType = ImageView.ScaleType.CENTER_CROP
            artwork.imageTintList = null
            artwork.setImageBitmap(cover)
        } else {
            artwork.scaleType = ImageView.ScaleType.CENTER
            artwork.imageTintList =
                ColorStateList.valueOf(activity.getColor(R.color.text_secondary))
            artwork.setImageResource(R.drawable.ic_music)
        }
        playPause.setImageResource(
            if (active?.isPlaying() == true) R.drawable.ic_pause else R.drawable.ic_play,
        )
    }

    private fun MediaController.isPlaying() = playbackState?.state == PlaybackState.STATE_PLAYING

    private fun sendKey(code: Int) {
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    fun resume() = sendKey(KeyEvent.KEYCODE_MEDIA_PLAY)

    private fun openPlayer(): Boolean {
        val name = active?.packageName ?: preferredApp.ifEmpty { return false }
        val intent = activity.packageManager.getLaunchIntentForPackage(name) ?: return false
        activity.startActivity(intent)
        return true
    }

    private fun openAccessSettings() {
        try {
            activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(activity, R.string.no_settings_screen, Toast.LENGTH_LONG).show()
        }
    }
}
