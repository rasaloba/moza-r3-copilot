package com.alberto.mozar3.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mapeo perfil → foto fotorrealista (ver CarPhoto). */
class CarPhotoTest {

    @Test
    fun `la foto propia del modelo va primero`() {
        val c = CarPhoto.candidatesFor(
            "Assetto Corsa Competizione", "GT3", "Ferrari 296 GT3", "acc_ferrari-296-gt3",
        )
        assertEquals("acc_ferrari-296-gt3", c.first())
    }

    @Test
    fun `las variantes step y drift reutilizan la foto del modelo base`() {
        assertEquals("ac_bmw-m3-e92", CarPhoto.baseKey("ac_bmw-m3-e92-step-1"))
        assertEquals("ac_bmw-m3-e30", CarPhoto.baseKey("ac_bmw-m3-e30-drift"))
        assertEquals("ac_lotus-elise-sc", CarPhoto.baseKey("ac_lotus-elise-sc-step-2"))
        assertNull(CarPhoto.baseKey("ac_bmw-m3-e92"))
        val c = CarPhoto.candidatesFor(
            "Assetto Corsa", "calle/deportivo", "BMW M3 E92 Step 1", "ac_bmw-m3-e92-step-1",
        )
        assertEquals(listOf("ac_bmw-m3-e92-step-1", "ac_bmw-m3-e92"), c.take(2))
    }

    @Test
    fun `todo perfil acaba en un fallback fotorrealista de su clase`() {
        val gt3 = CarPhoto.candidatesFor("Assetto Corsa Competizione", "GT3", "Coche X", "acc_coche-x")
        assertTrue(gt3.contains("fallback_gt3"))
        val calle = CarPhoto.candidatesFor("Assetto Corsa", "calle/deportivo", "Coche Y", null)
        assertEquals("fallback_calle", calle.first())
        val f1 = CarPhoto.candidatesFor("Assetto Corsa", "F1/monoplaza", "Ferrari 312T", "ac_ferrari-312t")
        assertTrue(f1.contains("fallback_f1_seventies"))
        val rally = CarPhoto.candidatesFor("Assetto Corsa", "rally", "Toyota Celica ST185", "ac_toyota-celica-st185")
        assertTrue(rally.contains("fallback_rally"))
    }

    @Test
    fun `nombre de archivo segun tamano`() {
        assertEquals("carphotos/acc_ferrari-296-gt3-mini.webp", CarPhoto.fileName("acc_ferrari-296-gt3", false))
        assertEquals("carphotos/acc_ferrari-296-gt3-ficha.webp", CarPhoto.fileName("acc_ferrari-296-gt3", true))
    }
}
