package com.cardash.launcher

/**
 * Binding for libname_voice.so. The package and class name are fixed by the
 * native symbol, so this file must stay where it is.
 */
object NameVoice {
    private val loaded = runCatching { System.loadLibrary("name_voice") }.isSuccess

    /** 16 kHz mono PCM, or null if the voice is unavailable. */
    fun pcm(analysis: String, sound: String, text: String): ByteArray? =
        if (loaded) speak(analysis, sound, text) else null

    @JvmStatic
    private external fun speak(analysis: String, sound: String, text: String): ByteArray?
}
