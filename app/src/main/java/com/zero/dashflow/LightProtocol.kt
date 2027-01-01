package com.zero.dashflow

import android.graphics.Color
import kotlin.math.abs
import kotlin.math.roundToInt

class LightEffect(val name: String, val code: Int, vararg val colors: Int)

/**
 * The controller families behind the MagicLantern style apps. They share one frame layout and
 * differ in details. In the templates single letters are filled in, everything else is hex:
 * r g b colour, i brightness, v effect or speed, and h m s d the clock.
 */
enum class LightModel(
    val label: String,
    private val names: List<String>,
    val characteristic: Int,
    val on: String,
    val off: String,
    val color: String,
    val brightness: String,
    val effect: String,
    val speed: String,
    val effects: List<LightEffect>,
    val handshake: List<String> = emptyList(),
) {
    ELK(
        "ELK-BLEDOM", listOf("ELK-"), 0xFFF3,
        "7e 00 04 f0 00 01 ff 00 ef", "7e 00 04 00 00 00 ff 00 ef",
        "7e 00 05 03 r g b 00 ef", "7e 04 01 i ff 00 ff 00 ef",
        "7e 00 03 v 03 00 00 00 ef", "7e 00 02 v 00 00 00 00 ef", RGB_EFFECTS,
    ),
    ELK_NEW(
        "ELK-BLEDOB", listOf("ELK-BLEDOB", "ELK-BLEDOM0E"), 0xFFF3,
        "7e 07 04 ff 00 01 02 01 ef", "7e 07 04 00 00 00 02 01 ef",
        "7e 07 05 03 r g b 0a ef", "7e 04 01 i 01 ff 02 01 ef",
        "7e 07 03 v 03 ff ff 00 ef", "7e 07 02 v 00 00 00 00 ef", RGB_EFFECTS,
    ),
    MELK(
        "MELK", listOf("MELK"), 0xFFF3,
        "7e 00 04 01 00 00 00 00 ef", "7e 00 04 00 00 00 ff 00 ef",
        "7e 00 05 03 r g b 00 ef", "7e 04 01 i ff 00 ff 00 ef",
        "7e 05 03 v 06 ff ff 00 ef", "7e 04 02 v ff ff ff 00 ef", CHASE_EFFECTS,
        listOf("7e 07 83", "7e 04 04"),
    ),
    MELK_OA(
        "MELK-OA / OC / OF", listOf("MELK-OA", "MELK-OC", "MELK-OF"), 0xFFF3,
        "7e 04 04 f0 00 01 ff 00 ef", "7e 04 04 00 00 00 ff 00 ef",
        "7e 00 05 03 r g b 00 ef", "7e 04 01 i 01 ff ff 00 ef",
        "7e 05 03 v 06 ff ff 00 ef", "7e 04 02 v ff ff ff 00 ef", PIXEL_EFFECTS,
        listOf("7e 07 83", "7e 04 04"),
    ),
    MELK_OG(
        "MELK-OG", listOf("MELK-OG"), 0xFFF3,
        "7e 07 04 ff 00 01 02 01 ef", "7e 07 04 00 00 00 02 00 ef",
        "7e 00 05 03 r g b 00 ef", "7e 04 01 i ff 00 ff 00 ef",
        "7e 05 03 v 06 ff ff 00 ef", "7e 04 02 v ff ff ff 00 ef", PIXEL_EFFECTS,
        listOf("7e 07 83", "7e 04 04"),
    ),
    MELK_OF21(
        "MELK-OF21", listOf("MELK-OF21"), 0xFFF3,
        "7e 07 04 ff 00 01 02 01 ef", "7e 07 04 00 00 00 02 01 ef",
        "7e 07 05 03 r g b 10 ef", "7e 04 01 i 01 ff 02 01 ef",
        "7e 07 03 v 06 ff ff 00 ef", "7e 04 02 v ff ff ff 00 ef", PIXEL_EFFECTS,
        listOf("7e 06 83 h m s d 00 ef", "7e 07 37 ff ff ff 00 ff ef"),
    ),
    LEDBLE(
        "LEDBLE", listOf("LEDBLE"), 0xFFE1,
        "7e 00 04 01 00 00 00 00 ef", "7e 00 04 00 00 00 ff 00 ef",
        "7e 00 05 03 r g b 00 ef", "7e 00 01 i 00 00 00 00 ef",
        "7e 00 03 v 03 00 00 00 ef", "7e 00 02 v 00 00 00 00 ef", RGB_EFFECTS,
    ),
    LEDLAMP(
        "LED LAMP", listOf("LEDBLE-"), 0xFFE1,
        "7e ff 04 01 ff ff ff ff ef", "7e ff 04 00 ff ff ff ff ef",
        "7e ff 05 03 r g b ff ef", "7e ff 01 i 00 ff ff ff ef",
        "7e ff 03 v 03 ff ff ff ef", "7e ff 02 v 00 ff ff ff ef", RGB_EFFECTS,
    ),
    JACKY(
        "JACKYLED", listOf("JACKYLED", "LED-"), 0xFFE1,
        "7e 04 04 01 ff ff ff 00 ef", "7e 04 04 00 00 00 00 00 ef",
        "7e 07 05 03 r b g 00 ef", "7e 04 01 i ff ff ff 00 ef",
        "7e 05 03 v 03 ff ff 00 ef", "7e 00 02 v 00 00 00 00 ef", RGB_EFFECTS,
    );

    /** Music modes use the microphone in the controller, which only these families have. */
    val hasMusic get() = characteristic == 0xFFF3

    companion object {
        /** The longest matching name wins, so "MELK-OG10" is not taken for a plain "MELK". */
        fun detect(name: String): LightModel? = entries
            .flatMap { model -> model.names.map { it to model } }
            .filter { name.trim().startsWith(it.first, ignoreCase = true) }
            .maxByOrNull { it.first.length }?.second
    }
}

object LightProtocol {
    const val MIC_ON = "7e 04 07 01 ff ff ff 00 ef"
    const val MIC_OFF = "7e 04 07 00 ff ff ff 00 ef"
    const val MIC_MODE = "7e 05 03 v 04 ff ff 00 ef"
    const val MIC_SENSITIVITY = "7e 04 06 v ff ff ff 00 ef"

    /** Named in order from code 0x80. */
    val MUSIC = listOf("Energy", "Rhythm", "Spectrum", "Rolling")

    /** Strips are often wired with the colours swapped. */
    val ORDERS = listOf("RGB", "RBG", "GRB", "GBR", "BRG", "BGR")

    fun frame(template: String, vararg values: Pair<Char, Int>): ByteArray {
        val letters = values.toMap()
        return template.split(' ').map { token ->
            if (token.length == 1) letters.getValue(token[0]).coerceIn(0, 255).toByte()
            else token.toInt(16).toByte()
        }.toByteArray()
    }

    fun color(model: LightModel, color: Int, order: String): ByteArray {
        val channels = mapOf(
            'R' to (color shr 16 and 255), 'G' to (color shr 8 and 255), 'B' to (color and 255),
        )
        return frame(
            model.color,
            'r' to channels.getValue(order[0]),
            'g' to channels.getValue(order[1]),
            'b' to channels.getValue(order[2]),
        )
    }

    /** 0 is candle warm, 50 plain white, 100 cool. Mixed from RGB, so it works on every strip. */
    fun white(coolness: Int): Int {
        val end = if (coolness < 50) WARM else COOL
        val t = abs(coolness.coerceIn(0, 100) - 50) / 50f
        return end.fold(0xFF) { color, channel ->
            (color shl 8) or (255 + (channel - 255) * t).roundToInt()
        }
    }

    private val WARM = listOf(255, 138, 18)
    private val COOL = listOf(150, 195, 255)
}

private const val R = 0xFFFF2A2A.toInt()
private const val G = 0xFF22E06A.toInt()
private const val B = 0xFF2C62FF.toInt()
private const val Y = 0xFFFFD21F.toInt()
private const val C = 0xFF25DDF5.toInt()
private const val M = 0xFFF23BE0.toInt()
private const val W = Color.WHITE
private const val K = 0xFF20242B.toInt()

private val RGB_EFFECTS = listOf(
    LightEffect("Rainbow fade", 0x8A, R, Y, G, C, B, M),
    LightEffect("RGB fade", 0x89, R, G, B),
    LightEffect("Red & blue", 0x93, R, B),
    LightEffect("Green & blue", 0x94, G, B),
    LightEffect("Red & green", 0x92, R, G),
    LightEffect("Breathe red", 0x8B, K, R, K),
    LightEffect("Breathe green", 0x8C, K, G, K),
    LightEffect("Breathe blue", 0x8D, K, B, K),
    LightEffect("Breathe yellow", 0x8E, K, Y, K),
    LightEffect("Breathe cyan", 0x8F, K, C, K),
    LightEffect("Breathe magenta", 0x90, K, M, K),
    LightEffect("Breathe white", 0x91, K, W, K),
    LightEffect("RGB jump", 0x87, R, R, G, G, B, B),
    LightEffect("Rainbow jump", 0x88, R, R, Y, Y, G, G, B, B, M, M),
    LightEffect("Rainbow flash", 0x95, R, K, Y, K, G, K, B, K),
    LightEffect("Flash red", 0x96, R, K, R, K),
    LightEffect("Flash green", 0x97, G, K, G, K),
    LightEffect("Flash blue", 0x98, B, K, B, K),
    LightEffect("Flash yellow", 0x99, Y, K, Y, K),
    LightEffect("Flash cyan", 0x9A, C, K, C, K),
    LightEffect("Flash magenta", 0x9B, M, K, M, K),
    LightEffect("Flash white", 0x9C, W, K, W, K),
)

private val CHASE_EFFECTS = listOf(
    LightEffect("Cycle all", 0x00, R, Y, G, C, B, M),
    LightEffect("Soft red fade", 0x01, K, R, K),
    LightEffect("Rainbow right", 0x16, M, B, C, G, Y, R),
    LightEffect("RGB left", 0x05, R, G, B),
    LightEffect("Green right", 0x1C, K, G),
    LightEffect("Red right", 0x1A, K, R),
    LightEffect("Cyan left", 0x21, C, K),
    LightEffect("Chase right", 0x0A, K, R, K, G, K, B),
    LightEffect("Fast chase", 0x10, K, M, K, C, K, Y),
    LightEffect("Chase open", 0x3A, R, K, Y, K, G),
    LightEffect("Chase slide", 0x4D, B, K, M, K, R),
    LightEffect("White chase", 0x4B, W, K, W, K),
    LightEffect("Red & white left", 0x9B, R, W, R),
    LightEffect("Red & white right", 0x9C, W, R, W),
    LightEffect("Blue & white left", 0x97, W, B, W),
    LightEffect("Blue & white right", 0x98, B, W, B),
)

private val PIXEL_EFFECTS = listOf(
    LightEffect("Auto play", 0x00, R, Y, G, C, B, M),
    LightEffect("Magic back", 0x01, M, B, C),
    LightEffect("Rainbow cycle", 0x10, R, Y, G, C, B, M),
    LightEffect("Colour wave", 0x20, C, B, M),
    LightEffect("Breathing", 0x30, K, W, K),
    LightEffect("Strobe", 0x40, W, K, W, K),
    LightEffect("RGB jump", 0x80, R, R, G, G, B, B),
    LightEffect("RGB fade", 0x90, R, G, B),
    LightEffect("Blue scroll", 0xCF, K, B, K, B),
)
