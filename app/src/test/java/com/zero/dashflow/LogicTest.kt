package com.zero.dashflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class LogicTest {
    private fun sun(time: String, lat: Double, lon: Double) =
        DayNight.sunAltitude(Instant.parse(time).toEpochMilli(), lat, lon)

    @Test fun sunMatchesKnownPositions() {
        // Equator at the March 2024 equinox, close to local noon: overhead.
        assertTrue(sun("2024-03-20T12:07:00Z", 0.0, 0.0) > 89)
        // London midsummer noon: 90 - 51.5 + 23.4.
        assertEquals(61.9, sun("2024-06-20T12:02:00Z", 51.5, 0.0), 0.3)
        // Lahore, 1 January: sunrise about 07:01 and sunset about 17:10 local (UTC+5).
        assertTrue(sun("2027-01-01T01:45:00Z", 31.55, 74.34) < -0.833)
        assertTrue(sun("2027-01-01T02:20:00Z", 31.55, 74.34) > -0.833)
        assertTrue(sun("2027-01-01T11:50:00Z", 31.55, 74.34) > -0.833)
        assertTrue(sun("2027-01-01T12:30:00Z", 31.55, 74.34) < -0.833)
    }

    @Test fun obdSpeed() {
        assertEquals(60, ObdProtocol.decodeSpeed("41 0D 3C\n\n"))
        assertEquals(0, ObdProtocol.decodeSpeed("SEARCHING...\n410D00"))
        assertNull(ObdProtocol.decodeSpeed("NO DATA"))
        assertNull(ObdProtocol.decodeSpeed("410D10\n410D20"))
    }

    @Test fun obdAddressMustBePrivate() {
        assertEquals(ObdEndpoint("192.168.0.10", 35000), ObdEndpoint.parse("192.168.0.10:35000"))
        assertNull(ObdEndpoint.parse("8.8.8.8:35000"))
        assertNull(ObdEndpoint.parse("AA:BB:CC:DD:EE:FF"))
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString(" ") { "%02x".format(it) }

    @Test fun lightModels() {
        assertEquals(LightModel.ELK, LightModel.detect("ELK-BLEDOM   "))
        assertEquals(LightModel.ELK_NEW, LightModel.detect("ELK-BLEDOB"))
        assertEquals(LightModel.MELK_OG, LightModel.detect("MELK-OG10 1A"))
        assertEquals(LightModel.MELK_OF21, LightModel.detect("melk-of21"))
        assertEquals(LightModel.LEDLAMP, LightModel.detect("LEDBLE-78E"))
        assertNull(LightModel.detect("My headphones"))
    }

    @Test fun lightWhites() {
        assertEquals(0xFFFF8A12.toInt(), LightProtocol.white(0))
        assertEquals(0xFFFFFFFF.toInt(), LightProtocol.white(50))
        assertEquals(0xFF96C3FF.toInt(), LightProtocol.white(100))
    }

    @Test fun lightFrames() {
        val orange = 0xFFFF5A00.toInt()
        assertEquals("7e 00 05 03 ff 5a 00 00 ef", hex(LightProtocol.color(LightModel.ELK, orange, "RGB")))
        assertEquals("7e 00 05 03 5a ff 00 00 ef", hex(LightProtocol.color(LightModel.ELK, orange, "GRB")))
        assertEquals("7e 04 01 50 ff 00 ff 00 ef", hex(LightProtocol.frame(LightModel.ELK.brightness, 'i' to 80)))
        // Every template must parse, and carry the closing byte.
        val all = listOf('r', 'g', 'b', 'i', 'v', 'h', 'm', 's', 'd').map { it to 1 }.toTypedArray()
        LightModel.entries.forEach { model ->
            listOf(model.on, model.off, model.color, model.brightness, model.effect, model.speed).forEach {
                val frame = LightProtocol.frame(it, *all)
                assertEquals("${model.label}: $it", 9, frame.size)
                assertEquals(0xEF.toByte(), frame.last())
            }
            model.handshake.forEach { LightProtocol.frame(it, *all) }
        }
    }

    @Test fun names() {
        val book = NameBook(
            sequenceOf("# note", "ahmed: ahmad احمد", "/V\"ni:s/ anees anis"),
            listOf("ahmed.mp3", "ali.mp3"),
        )
        assertEquals(listOf("ahmed.mp3", "ali.mp3"), book.speak("Ahmad Ali").clips)
        assertTrue(book.speak("Anees").text!!.contains("ph='V\"ni:s'"))
        assertEquals("zed.", book.speak("Zed").text)
        assertEquals(SpokenName(emptyList(), null), book.speak(""))
    }
}
