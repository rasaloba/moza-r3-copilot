package com.alberto.mozar3.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Vectores de research-20/wave2-parser-spec.md §4 (V/E/S/M).
 * Los vectores sintéticos E1-E3 son solo para el códec: nunca enviarlos
 * al hardware.
 */
class MozaCodecTest {

    private fun hex(s: String): ByteArray =
        s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            .map { it.toInt(16).toByte() }.toByteArray()

    // ---------- §4.1 Codificador / tramas válidas simples ----------

    @Test
    fun v1_lecturaAnguloLimite() {
        assertArrayEquals(hex("7E 03 28 13 01 00 01 CB"), MozaCodec.encodeBaseRead(1))
        val frames = MozaParser().feed(hex("7E 03 28 13 01 00 01 CB"))
        assertEquals(1, frames.size)
        assertEquals(40, frames[0].group)
        assertEquals(19, frames[0].device)
        assertEquals(1, frames[0].cmd)
        assertArrayEquals(hex("00 01"), frames[0].payload())
    }

    @Test
    fun v2_respuestaAngulo450() {
        val frames = MozaParser().feed(hex("7E 03 A8 31 01 01 C2 2B"))
        assertEquals(1, frames.size)
        assertEquals(0xA8, frames[0].group)
        assertEquals(0x31, frames[0].device)
        assertEquals(450, frames[0].valueInt16())
    }

    @Test
    fun v3_respuestaAngulo900() {
        val frames = MozaParser().feed(hex("7E 03 A8 31 01 03 84 EF"))
        assertEquals(1, frames.size)
        assertEquals(900, frames[0].valueInt16())
    }

    @Test
    fun v4_escrituraFfb99() {
        assertArrayEquals(
            hex("7E 03 29 13 02 00 63 2F"),
            MozaCodec.encodeInt16(MozaCodec.GROUP_BASE_WRITE, MozaCodec.DEVICE_BASE, 2, 99),
        )
    }

    @Test
    fun v5_ackEspejoDeV4() {
        val frames = MozaParser().feed(hex("7E 03 A9 31 02 00 63 CD"))
        assertEquals(1, frames.size)
        assertEquals(99, frames[0].valueInt16())
        assertTrue(MozaCodec.isResponseTo(frames[0], 0x29, 0x13, byteArrayOf(2)))
    }

    @Test
    fun v6_valorNegativoInt16() {
        assertArrayEquals(
            hex("7E 03 29 13 18 FF FF E0"),
            MozaCodec.encodeInt16(MozaCodec.GROUP_BASE_WRITE, MozaCodec.DEVICE_BASE, 24, -1),
        )
        val frames = MozaParser().feed(hex("7E 03 29 13 18 FF FF E0"))
        assertEquals(-1, frames[0].valueInt16())
    }

    @Test
    fun v7v8_espontaneasIgnorables() {
        for (wire in listOf("7E 05 0E 21 03 00 28 00 01 EB", "7E 05 0E 21 03 00 2A 00 01 ED")) {
            val frames = MozaParser().feed(hex(wire))
            assertEquals(1, frames.size)
            assertTrue(frames[0].isSpontaneous)
            assertFalse(MozaCodec.isResponseTo(frames[0], 0x28, 0x13, byteArrayOf(1)))
        }
    }

    // ---------- §4.2 Escape de 0x7E (sintéticos, solo códec) ----------

    @Test
    fun e1_7eEnPayload() {
        assertArrayEquals(
            hex("7E 03 29 13 02 00 7E 7E 4A"),
            MozaCodec.encodeInt16(MozaCodec.GROUP_BASE_WRITE, MozaCodec.DEVICE_BASE, 2, 126),
        )
        val frames = MozaParser().feed(hex("7E 03 29 13 02 00 7E 7E 4A"))
        assertEquals(1, frames.size)
        assertEquals(126, frames[0].valueInt16())
    }

    @Test
    fun e2_checksumEs7e() {
        assertArrayEquals(
            hex("7E 03 29 13 02 00 B2 7E 7E"),
            MozaCodec.encodeInt16(MozaCodec.GROUP_BASE_WRITE, MozaCodec.DEVICE_BASE, 2, 178),
        )
        val parser = MozaParser()
        val frames = parser.feed(hex("7E 03 29 13 02 00 B2 7E 7E"))
        assertEquals(1, frames.size)
        assertEquals(178, frames[0].valueInt16())
        assertEquals(0, parser.bufferedBytes)
    }

    @Test
    fun e3_7eEnGroup() {
        assertArrayEquals(
            hex("7E 03 7E 7E 13 01 00 01 21"),
            MozaCodec.encode(0x7E, 0x13, byteArrayOf(1), hex("00 01")),
        )
        val frames = MozaParser().feed(hex("7E 03 7E 7E 13 01 00 01 21"))
        assertEquals(1, frames.size)
        assertEquals(0x7E, frames[0].group)
        assertEquals(0x13, frames[0].device)
    }

    // ---------- §4.3 Streaming, fragmentación y resincronización ----------

    @Test
    fun s1_partidaAMitad() {
        val parser = MozaParser()
        assertTrue(parser.feed(hex("7E 03 A8")).isEmpty())
        val frames = parser.feed(hex("31 01 01 C2 2B"))
        assertEquals(1, frames.size)
        assertEquals(450, frames[0].valueInt16())
    }

    @Test
    fun s2_byteAByte() {
        val parser = MozaParser()
        var frames = emptyList<MozaFrame>()
        for (b in hex("7E 03 A8 31 01 01 C2 2B")) frames = parser.feed(byteArrayOf(b))
        assertEquals(1, frames.size)
        assertEquals(450, frames[0].valueInt16())
    }

    @Test
    fun s3_parEscapadoPartido() {
        val parser = MozaParser()
        assertTrue(parser.feed(hex("7E 03 29 13 02 00 7E")).isEmpty())
        val frames = parser.feed(hex("7E 4A"))
        assertEquals(1, frames.size)
        assertEquals(126, frames[0].valueInt16())
    }

    @Test
    fun s4_dosTramasEnUnaNotificacion() {
        val frames = MozaParser().feed(
            hex("7E 05 0E 21 03 00 28 00 01 EB 7E 03 A8 31 01 01 C2 2B")
        )
        assertEquals(2, frames.size)
        assertTrue(frames[0].isSpontaneous)
        assertEquals(450, frames[1].valueInt16())
    }

    @Test
    fun s5_basuraInicial() {
        val frames = MozaParser().feed(hex("00 FF 13 7E 03 A8 31 01 01 C2 2B"))
        assertEquals(1, frames.size)
        assertEquals(450, frames[0].valueInt16())
    }

    @Test
    fun s6_checksumMaloNoEmite() {
        val parser = MozaParser()
        assertTrue(parser.feed(hex("7E 03 A8 31 01 01 C2 2C")).isEmpty())
    }

    @Test
    fun s7_invalidaYLuegoValida() {
        val frames = MozaParser().feed(
            hex("7E 03 A8 31 01 01 C2 2C 7E 03 A8 31 01 03 84 EF")
        )
        assertEquals(1, frames.size)
        assertEquals(900, frames[0].valueInt16())
    }

    @Test
    fun s8_incompletaQuedaRetenida() {
        val parser = MozaParser()
        assertTrue(parser.feed(hex("7E 03 A8 31")).isEmpty())
        assertEquals(4, parser.bufferedBytes)
        val frames = parser.feed(hex("01 01 C2 2B"))
        assertEquals(1, frames.size)
        assertEquals(450, frames[0].valueInt16())
    }

    @Test
    fun s9_lenCeroInvalida() {
        assertTrue(MozaParser().feed(hex("7E 00 28 13 CB")).isEmpty())
    }

    @Test
    fun s10_lenSobreTopeInvalidaYResincroniza() {
        val parser = MozaParser()
        assertTrue(parser.feed(hex("7E FF 28 13")).isEmpty())
        // Tras resincronizar byte a byte, una trama válida posterior se emite.
        val frames = parser.feed(hex("7E 03 A8 31 01 01 C2 2B"))
        assertEquals(1, frames.size)
        assertEquals(450, frames[0].valueInt16())
    }

    @Test
    fun s11_dobleDelimitadorResincroniza() {
        val frames = MozaParser().feed(hex("7E 7E 03 A8 31 01 01 C2 2B"))
        assertEquals(1, frames.size)
        assertEquals(450, frames[0].valueInt16())
    }

    // ---------- §4.4 Emparejamiento (parte del códec) ----------

    @Test
    fun m1_espontaneaNoResuelveYEspejoSi() {
        val frames = MozaParser().feed(
            hex("7E 05 0E 21 03 00 28 00 01 EB 7E 03 A8 31 01 01 C2 2B")
        )
        assertFalse(MozaCodec.isResponseTo(frames[0], 0x28, 0x13, byteArrayOf(1)))
        assertTrue(MozaCodec.isResponseTo(frames[1], 0x28, 0x13, byteArrayOf(1)))
        assertEquals(450, frames[1].valueInt16())
    }

    @Test
    fun m2_cmdDistintoNoResuelve() {
        val frames = MozaParser().feed(hex("7E 03 A8 31 02 00 64 CD"))
        assertEquals(1, frames.size)
        assertFalse(MozaCodec.isResponseTo(frames[0], 0x28, 0x13, byteArrayOf(1)))
    }

    @Test
    fun swapNibblesYChecksum() {
        assertEquals(0x31, MozaCodec.swapNibbles(0x13))
        assertEquals(0x13, MozaCodec.swapNibbles(0x31))
        assertEquals(0xCB, MozaCodec.checksum(hex("7E 03 28 13 01 00 01")))
    }
}
