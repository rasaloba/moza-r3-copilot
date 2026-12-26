package com.alberto.mozar3.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pedales en vivo solo lectura (B6-3): tramas grupo 37/device 25 y
 * decodificación defensiva de la respuesta espejo (0xA5/0x91).
 * Sin hardware: vectores construidos con el códec ya validado.
 */
class PedalLiveTest {

    private fun ByteArray.hex(): String =
        joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

    private fun frameOf(vararg bytes: Int): MozaFrame =
        MozaParser().feed(ByteArray(bytes.size) { bytes[it].toByte() }).single()

    @Test
    fun `tramas de lectura grupo 37 cmd 1 2 3`() {
        assertEquals(
            "7E 03 25 19 01 00 01 CE",
            PedalLive.readFrame(PedalLive.Channel.THROTTLE).hex(),
        )
        assertEquals(
            "7E 03 25 19 02 00 01 CF",
            PedalLive.readFrame(PedalLive.Channel.BRAKE).hex(),
        )
        assertEquals(
            "7E 03 25 19 03 00 01 D0",
            PedalLive.readFrame(PedalLive.Channel.CLUTCH).hex(),
        )
    }

    @Test
    fun `respuesta int16 x10 y porcentaje directo`() {
        // Acelerador int16=420 -> 42 % (escala x10 de la base).
        val throttle = PedalLive.decode(
            frameOf(0x7E, 0x03, 0xA5, 0x91, 0x01, 0x01, 0xA4, 0x6A),
            PedalLive.Channel.THROTTLE,
        )
        assertEquals(42f, throttle!!.percent!!, 0.001f)
        assertEquals("int16=420", throttle.rawDetailEs)
        // Freno int16=42 -> 42 % directo.
        val brake = PedalLive.decode(
            frameOf(0x7E, 0x03, 0xA5, 0x91, 0x02, 0x00, 0x2A, 0xF0),
            PedalLive.Channel.BRAKE,
        )
        assertEquals(42f, brake!!.percent!!, 0.001f)
    }

    @Test
    fun `respuesta float32 fraccion`() {
        val throttle = PedalLive.decode(
            frameOf(0x7E, 0x05, 0xA5, 0x91, 0x01, 0x3F, 0x00, 0x00, 0x00, 0x06),
            PedalLive.Channel.THROTTLE,
        )
        assertEquals(50f, throttle!!.percent!!, 0.001f)
    }

    @Test
    fun `valor fuera de escala no inventa porcentaje`() {
        val brake = PedalLive.decode(
            frameOf(0x7E, 0x03, 0xA5, 0x91, 0x02, 0xFF, 0xFB, 0xC0),
            PedalLive.Channel.BRAKE,
        )
        assertNull(brake!!.percent)
        assertEquals("int16=-5", brake.rawDetailEs)
    }

    @Test
    fun `respuesta de otro canal o de base no decodifica`() {
        val brakeFrame = frameOf(0x7E, 0x03, 0xA5, 0x91, 0x02, 0x00, 0x2A, 0xF0)
        assertNull(PedalLive.decode(brakeFrame, PedalLive.Channel.THROTTLE))
        // Respuesta de base (grupo 0xA8/device 0x31) tampoco es de pedales.
        val baseFrame = MozaParser()
            .feed(MozaCodec.encode(0xA8, 0x31, byteArrayOf(1), byteArrayOf(0, 42)))
            .single()
        assertNull(PedalLive.decode(baseFrame, PedalLive.Channel.THROTTLE))
    }
}
