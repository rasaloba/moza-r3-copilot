package com.alberto.mozar3.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Escalas confirmadas contra la app oficial (fotos 2026-12-26) y lecturas nuevas. */
class HomeBaseParamTest {

    private val params = defaultHomeBaseParams().associateBy { it.id }

    @Test
    fun `escalas x10 confirmadas sin provisional`() {
        assertEquals("700 crudo · 70%", params.getValue("ffb").formatRawValue(700))
        assertEquals("200 crudo · 20%", params.getValue("damper").formatRawValue(200))
        assertEquals("150 crudo · 15%", params.getValue("friction").formatRawValue(150))
        assertEquals("200 crudo · 20%", params.getValue("max_speed").formatRawValue(200))
        listOf("ffb", "damper", "friction", "max_speed").forEach { id ->
            assertTrue(id, params.getValue(id).scaleConfirmed)
            assertFalse(id, params.getValue(id).rangeLabel().contains("provisional"))
        }
        // Rango oficial de velocidad 10–200 % en crudo ×10.
        assertEquals(100, params.getValue("max_speed").safeMin)
        assertEquals(2000, params.getValue("max_speed").safeMax)
    }

    @Test
    fun `par x1 y rango oficial 50 a 100`() {
        assertEquals("100%", params.getValue("torque").formatRawValue(100))
        assertEquals(50, params.getValue("torque").safeMin)
        assertEquals(100, params.getValue("torque").safeMax)
    }

    @Test
    fun `inercia natural cmd4 x10 e inercia cmd19 x1`() {
        assertEquals("Inercia natural", params.getValue("inertia_cmd4").labelEs)
        assertEquals("3000 crudo · 300", params.getValue("inertia_cmd4").formatRawValue(3000))
        assertEquals("Inercia (cmd19)", params.getValue("inertia").labelEs)
        assertEquals("100", params.getValue("inertia").formatRawValue(100))
    }

    @Test
    fun `angulo en grados totales y cmd12 filtro probable solo lectura`() {
        // Cable por lado confirmado: la UI recibe ya el total (450 x 2).
        assertEquals("900°", params.getValue("angle").formatRawValue(900))
        assertTrue(params.getValue("angle").helpEs.contains("900° totales"))
        assertEquals(
            "Filtro FFB probable (cmd12)",
            params.getValue("road_sensitivity").labelEs,
        )
        assertTrue(params.getValue("road_sensitivity").helpEs.contains("46"))
        assertTrue(params.getValue("road_sensitivity").rangeLabel().contains("Solo lectura"))
        assertFalse("ffb_filter" in params)
    }
}
