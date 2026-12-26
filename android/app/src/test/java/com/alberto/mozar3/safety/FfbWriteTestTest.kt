package com.alberto.mozar3.safety

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Secuencia y rollback de la prueba FFB reversible, sin hardware. */
class FfbWriteTestTest {

    /** Base falsa: guarda el FFB crudo y puede fallar donde se le diga. */
    private class FakeBase(
        var raw: Int?,
        var failWrites: Boolean = false,
        var corruptReadAfterWrite: Boolean = false,
    ) : FfbWriteTest.Channel {
        val writes = mutableListOf<Int>()
        private var wrote = false

        override suspend fun readFfbRaw(): Int? {
            val value = raw ?: return null
            return if (corruptReadAfterWrite && wrote) value + 999 else value
        }

        override suspend fun writeFfbRaw(raw: Int): Boolean {
            writes += raw
            if (failWrites) return false
            this.raw = raw
            wrote = true
            return true
        }
    }

    @Test
    fun `sube 1 por ciento verifica y restaura el original exacto`() = runBlocking {
        val base = FakeBase(raw = 700)
        val result = FfbWriteTest.run(base)
        assertEquals(FfbWriteTest.Outcome.SUCCESS_RESTORED, result.outcome)
        assertEquals(listOf(710, 700), base.writes) // +10 crudo y vuelta
        assertEquals(700, base.raw)
    }

    @Test
    fun `sin lectura inicial no escribe nada`() = runBlocking {
        val base = FakeBase(raw = null)
        val result = FfbWriteTest.run(base)
        assertEquals(FfbWriteTest.Outcome.ABORTED_NO_WRITE, result.outcome)
        assertEquals(emptyList<Int>(), base.writes)
    }

    @Test
    fun `al 100 por ciento aborta sin escribir`() = runBlocking {
        val base = FakeBase(raw = 1000)
        val result = FfbWriteTest.run(base)
        assertEquals(FfbWriteTest.Outcome.ABORTED_NO_WRITE, result.outcome)
        assertEquals(emptyList<Int>(), base.writes)
        assertNull(FfbWriteTest.targetRaw(1000))
        assertEquals(1000, FfbWriteTest.targetRaw(990))
    }

    @Test
    fun `si la verificacion no coincide restaura y para`() = runBlocking {
        val base = FakeBase(raw = 700, corruptReadAfterWrite = true)
        val result = FfbWriteTest.run(base)
        // La lectura corrupta también impide verificar la restauración.
        assertEquals(FfbWriteTest.Outcome.FAILED_NOT_RESTORED, result.outcome)
        assertEquals(710, base.writes.first())
        assertEquals(700, base.writes[1]) // intentó restaurar el original
    }

    @Test
    fun `si la escritura falla intenta restaurar`() = runBlocking {
        val base = FakeBase(raw = 700, failWrites = true)
        val result = FfbWriteTest.run(base)
        assertEquals(FfbWriteTest.Outcome.FAILED_NOT_RESTORED, result.outcome)
        // Subida + intentos de restauración, nunca otra subida.
        assertEquals(listOf(710, 700, 700), base.writes)
    }
}
