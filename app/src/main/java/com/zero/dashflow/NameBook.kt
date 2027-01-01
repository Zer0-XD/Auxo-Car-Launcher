package com.zero.dashflow

import java.text.Normalizer
import java.util.Locale

/** Recorded [clips] when every word has one, otherwise [text] for the built-in voice. */
data class SpokenName(val clips: List<String>, val text: String?)

/** Parses welcome/names.txt: spellings of recordings, and pronunciations for the voice. */
class NameBook(lines: Sequence<String>, clipFiles: Collection<String>) {
    private val recordings = HashMap<String, String>()
    private val sounds = HashMap<String, String>()

    init {
        clipFiles.forEach { recordings[it.removeSuffix(".mp3")] = it }
        lines.map(String::trim).filter { it.isNotEmpty() && it[0] != '#' }.forEach { line ->
            if (line[0] == '/') {
                val sound = line.substring(1).substringBefore("/ ")
                line.substringAfter("/ ").split(' ').forEach { sounds[plain(it)] = sound }
            } else {
                val clip = line.substringBefore(": ") + ".mp3"
                line.substringAfter(": ").split(' ').forEach { word ->
                    recordings.getOrPut(plain(word)) { clip }
                }
            }
        }
    }

    fun speak(name: String): SpokenName {
        val words = name.split(SEPARATORS).map(::plain).filter(String::isNotEmpty).take(5)
        val clips = words.mapNotNull(recordings::get)
        if (clips.size == words.size) return SpokenName(clips, null)
        val text = words.joinToString(" ") { word ->
            sounds[word]?.let {
                "<phoneme alphabet='xsampa' ph='${it.replace("\\", "\\\\")}'/>"
            } ?: word
        }
        return SpokenName(emptyList(), "$text.")
    }

    private companion object {
        val SEPARATORS = Regex("[\\s\\-_.,]+")
        val MARKS = Regex("\\p{M}+")
        val NOT_SPOKEN = Regex("[^\\p{L}\\p{Nd}']")
        val LETTERS = mapOf('ي' to 'ی', 'ى' to 'ی', 'ك' to 'ک', 'ة' to 'ہ', 'ه' to 'ہ')

        fun plain(word: String): String {
            val base = MARKS.replace(Normalizer.normalize(word, Normalizer.Form.NFKD), "")
                .lowercase(Locale.ROOT)
            val mapped = base.map { LETTERS[it] ?: it }.joinToString("")
            return NOT_SPOKEN.replace(mapped, "").trim('\'').take(24)
        }
    }
}
