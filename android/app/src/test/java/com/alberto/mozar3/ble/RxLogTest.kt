package com.alberto.mozar3.ble

import com.alberto.mozar3.ui.sanitizeDiagnosticLog
import java.time.ZoneId
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Log RX BLE crudo (B6-5): formato de línea, UUID corto, buffer
 * acotado, pausa/limpieza y saneado (sin MAC, serie, nombre
 * completo ni UUID completo). Sin hardware ni compilación aquí:
 * vectores de bytes fijos, incluida una respuesta de pedales
 * grupo 37 como las del polling de B6-3.
 */
class RxLogTest {

    private val utc: ZoneId = ZoneId.of("UTC")
    private val ffe1: UUID =
        UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb")

    // Respuesta espejo de acelerador (grupo 0xA5, device 0x91, cmd 1,
    // int16=420), la misma trama que decodifica PedalLiveTest.
    private val pedalThrottleFrame = byteArrayOf(
        0x7E, 0x03, 0xA5.toByte(), 0x91.toByte(), 0x01, 0x01, 0xA4.toByte(), 0x6A,
    )

    @Test
    fun `formato de linea hora uuid corto y hex crudo`() {
        // 3_723_004 ms = 01:02:03.004 UTC.
        val line = RxLogBuffer.formatLine(3_723_004, ffe1, pedalThrottleFrame, utc)
        assertEquals(
            "01:02:03.004 RX FFE1 (8 B) 7E 03 A5 91 01 01 A4 6A",
            line,
        )
    }

    @Test
    fun `la respuesta de pedales grupo 37 queda en el log crudo`() {
        val log = RxLogBuffer()
        assertTrue(log.record(0, ffe1, pedalThrottleFrame, utc))
        val line = log.lines().single()
        // Grupo respuesta 0xA5 + device 0x91 + cmd 1 (acelerador).
        assertTrue(line.contains("RX FFE1"))
        assertTrue(line.contains("7E 03 A5 91 01"))
    }

    @Test
    fun `uuid corto nunca es el uuid completo`() {
        assertEquals("FFE1", RxLogBuffer.shortUuid(ffe1))
        assertEquals(
            "FFE0",
            RxLogBuffer.shortUuid(
                UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb"),
            ),
        )
        // UUID personalizado: solo el primer grupo, nunca entero.
        val custom = UUID.fromString("12345678-9abc-def0-1234-56789abcdef0")
        assertEquals("12345678", RxLogBuffer.shortUuid(custom))
        assertEquals("????", RxLogBuffer.shortUuid(null))
    }

    @Test
    fun `hex vacio y truncado con marca`() {
        assertEquals("(vacío)", RxLogBuffer.hex(ByteArray(0)))
        assertEquals(
            "01:02:03.004 RX FFE1 (0 B) (vacío)",
            RxLogBuffer.formatLine(3_723_004, ffe1, ByteArray(0), utc),
        )
        val big = ByteArray(RxLogBuffer.MAX_BYTES_PER_ENTRY + 4) { 0xAB.toByte() }
        val hex = RxLogBuffer.hex(big)
        assertTrue(hex.startsWith("AB AB"))
        assertTrue(hex.endsWith("… (+4 B truncados)"))
    }

    @Test
    fun `buffer acotado descarta las lineas mas antiguas`() {
        assertEquals(500, RxLogBuffer.DEFAULT_CAPACITY)
        val log = RxLogBuffer(capacity = 3)
        repeat(5) { index ->
            assertTrue(
                log.record(index * 1_000L, ffe1, byteArrayOf(index.toByte()), utc),
            )
        }
        assertEquals(3, log.size)
        assertEquals(2L, log.evictedCount)
        // Quedan las tres últimas (índices 2, 3 y 4), en orden.
        assertTrue(log.lines()[0].endsWith("02"))
        assertTrue(log.lines()[2].endsWith("04"))
        assertTrue(log.summaryEs().contains("3/3 líneas"))
        assertTrue(log.summaryEs().contains("2 antiguas descartadas"))
    }

    @Test
    fun `pausar omite y cuenta, reanudar vuelve a registrar`() {
        val log = RxLogBuffer()
        assertTrue(log.record(0, ffe1, pedalThrottleFrame, utc))
        log.setPaused(true)
        assertFalse(log.record(1_000, ffe1, pedalThrottleFrame, utc))
        assertFalse(log.record(2_000, ffe1, pedalThrottleFrame, utc))
        assertEquals(1, log.size)
        assertEquals(2L, log.omittedWhilePausedCount)
        assertTrue(log.summaryEs().contains("en pausa"))
        log.setPaused(false)
        assertTrue(log.record(3_000, ffe1, pedalThrottleFrame, utc))
        assertEquals(2, log.size)
    }

    @Test
    fun `limpiar vacia y resetea contadores conservando la pausa`() {
        val log = RxLogBuffer(capacity = 1)
        log.record(0, ffe1, pedalThrottleFrame, utc)
        log.record(1_000, ffe1, pedalThrottleFrame, utc) // descarta 1
        log.setPaused(true)
        log.record(2_000, ffe1, pedalThrottleFrame, utc) // omitida
        log.clear()
        assertEquals(0, log.size)
        assertEquals(0L, log.evictedCount)
        assertEquals(0L, log.omittedWhilePausedCount)
        assertTrue(log.paused)
        assertTrue(log.exportText().contains("(sin notificaciones RX registradas)"))
    }

    @Test
    fun `exportar no lleva mac serie nombre completo ni uuid completo`() {
        val log = RxLogBuffer()
        log.record(3_723_004, ffe1, pedalThrottleFrame, utc)
        log.record(
            3_724_004,
            UUID.fromString("12345678-9abc-def0-1234-56789abcdef0"),
            byteArrayOf(0x01, 0x02),
            utc,
        )
        val text = log.exportText()
        assertTrue(text.startsWith("# Log RX BLE Moza R3"))
        assertTrue(text.contains("01:02:03.004 RX FFE1 (8 B) 7E 03 A5 91"))
        assertFalse(text.contains("0000ffe1-0000-1000-8000-00805f9b34fb"))
        assertFalse(text.contains("12345678-9abc-def0-1234-56789abcdef0"))
        assertFalse(
            Regex("(?i)\\b(?:[0-9A-F]{2}[:-]){5}[0-9A-F]{2}\\b").containsMatchIn(text),
        )
        assertFalse(text.contains("MOZA R3-"))
        assertFalse(text.contains("serie", ignoreCase = true))
    }

    @Test
    fun `el saneador general no rompe las lineas rx y oculta identificadores`() {
        val log = RxLogBuffer()
        log.record(3_723_004, ffe1, pedalThrottleFrame, utc)
        // Segunda capa (copiar/exportar en MainActivity): las líneas
        // RX pasan intactas, hex incluido.
        assertEquals(log.exportText(), sanitizeDiagnosticLog(log.exportText()))
        // Y si algo ajeno trajera identificadores, quedan ocultos.
        val dirty = "MAC AA:BB:CC:DD:EE:FF uuid " +
            "0000ffe1-0000-1000-8000-00805f9b34fb serie: ABC123"
        val clean = sanitizeDiagnosticLog(dirty)
        assertFalse(clean.contains("AA:BB:CC:DD:EE:FF"))
        assertFalse(clean.contains("0000ffe1-0000-1000-8000-00805f9b34fb"))
        assertFalse(clean.contains("ABC123"))
    }
}
