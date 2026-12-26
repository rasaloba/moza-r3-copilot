package com.alberto.mozar3.protocol

import org.junit.Assert.assertEquals
import org.junit.Test

/** Conversión FFB ×10 y trama de escritura grupo 41 / device 19 / cmd 2. */
class MozaCommandsTest {

    private fun ByteArray.hex(): String =
        joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

    @Test
    fun `conversion FFB por ciento a crudo x10`() {
        assertEquals(700, MozaCommands.ffbPercentToRaw(70))
        assertEquals(710, MozaCommands.ffbPercentToRaw(71))
        assertEquals(70, MozaCommands.ffbRawToPercent(700))
    }

    @Test
    fun `trama escritura FFB 710 y restauracion 700`() {
        // 7E | len 03 | grupo 29 (41) | device 13 (19) | cmd 02 | valor BE | checksum
        assertEquals("7E 03 29 13 02 02 C6 94", MozaCommands.writeFfbRaw(710).hex())
        assertEquals("7E 03 29 13 02 02 BC 8A", MozaCommands.writeFfbRaw(700).hex())
        assertEquals(
            MozaCommands.writeFfbRaw(710).hex(),
            MozaCommands.writeFfbPercent(71).hex(),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `FFB crudo fuera de rango no construye trama`() {
        MozaCommands.writeFfbRaw(1001)
    }
}
