package com.alberto.mozar3.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Frases del copiloto (B7-5): cobertura de todas las funciones,
 * variación determinista por variante, brevedad y nada de lenguaje
 * de máquina. Solo texto: la decisión de hablar es del llamante.
 */
class CopilotPhrasesTest {

    /** Todas las frases con entradas típicas, en sus 3 variantes. */
    private fun todas(variant: Int): List<String> = listOf(
        CopilotPhrases.greeting(variant),
        CopilotPhrases.appliedCar("Ferrari 296 GT3", "Assetto Corsa Competizione", variant),
        CopilotPhrases.appliedParam("la fricción", "15 por ciento", variant),
        CopilotPhrases.undone(variant),
        CopilotPhrases.harder(70, variant),
        CopilotPhrases.softer(45, variant),
        CopilotPhrases.askConfirm("subir la fuerza al 90 por ciento", variant),
        CopilotPhrases.askWhichCar(listOf("Ferrari 296", "Porsche 992", "BMW M4"), variant),
        CopilotPhrases.notUnderstood(variant),
        CopilotPhrases.disconnected(variant),
        CopilotPhrases.currentSetup("Ferrari 296, fuerza al 70 por ciento", variant),
    )

    // ---------------------------------------------------------- contenido

    @Test
    fun appliedCarDiceCocheYJuego() {
        for (v in 0..2) {
            val frase = CopilotPhrases.appliedCar("Ferrari 296 GT3", "ACC", v)
            assertTrue(frase, frase.contains("Ferrari 296 GT3"))
            assertTrue(frase, frase.contains("ACC"))
        }
    }

    @Test
    fun appliedCarSinJuegoNoLoInventa() {
        for (v in 0..2) {
            val frase = CopilotPhrases.appliedCar("Mazda MX-5", "", v)
            assertTrue(frase, frase.contains("Mazda MX-5"))
            assertFalse(frase, frase.contains(" en ."))
            assertFalse(frase, frase.contains("  "))
        }
    }

    @Test
    fun appliedParamDiceParametroYValor() {
        for (v in 0..2) {
            val frase = CopilotPhrases.appliedParam("el ángulo", "900 grados", v)
            assertTrue(frase, frase.contains("ángulo"))
            assertTrue(frase, frase.contains("900 grados"))
        }
    }

    @Test
    fun harderYSofterDicenElNuevoValor() {
        for (v in 0..2) {
            assertTrue(CopilotPhrases.harder(70, v).contains("70 por ciento"))
            assertTrue(CopilotPhrases.softer(45, v).contains("45 por ciento"))
        }
        // Dirección clara: subir no suena a bajar ni al revés.
        assertTrue(CopilotPhrases.harder(70).contains("duro"))
        assertTrue(CopilotPhrases.softer(45).contains("suave"))
    }

    @Test
    fun ffbSeAcotaA0Y100() {
        assertTrue(CopilotPhrases.harder(140).contains("100 por ciento"))
        assertTrue(CopilotPhrases.softer(-5).contains("0 por ciento"))
    }

    @Test
    fun askConfirmPreguntaYRepiteLaAccion() {
        for (v in 0..2) {
            val frase = CopilotPhrases.askConfirm("invertir el eje", v)
            assertTrue(frase, frase.lowercase().contains("invertir el eje"))
            assertTrue(frase, frase.contains("¿") && frase.contains("?"))
        }
    }

    @Test
    fun askWhichCarEnumeraLasOpciones() {
        for (v in 0..2) {
            val frase = CopilotPhrases.askWhichCar(
                listOf("Ferrari 296", "Porsche 992", "BMW M4"), v,
            )
            assertTrue(frase, frase.contains("Ferrari 296"))
            assertTrue(frase, frase.contains("Porsche 992"))
            assertTrue(frase, frase.contains("BMW M4"))
            assertTrue(frase, frase.contains(" o "))
        }
        val dos = CopilotPhrases.askWhichCar(listOf("Ferrari 296", "BMW M4"))
        assertTrue(dos, dos.contains("Ferrari 296 o BMW M4"))
    }

    @Test
    fun askWhichCarConUnaOSinOpciones() {
        val una = CopilotPhrases.askWhichCar(listOf("Ferrari 296"))
        assertTrue(una, una.contains("Ferrari 296") && una.contains("?"))
        for (v in 0..2) {
            val ninguna = CopilotPhrases.askWhichCar(emptyList(), v)
            assertTrue(ninguna, ninguna.lowercase().contains("coche"))
            // Opciones en blanco cuentan como ninguna.
            assertEquals(
                ninguna,
                CopilotPhrases.askWhichCar(listOf(" ", ""), v),
            )
        }
    }

    @Test
    fun currentSetupRepiteElResumen() {
        for (v in 0..2) {
            val frase = CopilotPhrases.currentSetup("fuerza al 70 por ciento", v)
            assertTrue(frase, frase.contains("fuerza al 70 por ciento"))
        }
    }

    @Test
    fun entradasEnBlancoNoRompenNiDejanHuecos() {
        val frases = listOf(
            CopilotPhrases.appliedCar("", ""),
            CopilotPhrases.appliedParam("", ""),
            CopilotPhrases.askConfirm(""),
            CopilotPhrases.currentSetup(""),
        )
        for (frase in frases) {
            assertTrue(frase, frase.isNotBlank())
            assertFalse(frase, frase.contains("  "))
            assertFalse(frase, frase.contains(" ."))
            assertFalse(frase, frase.contains(": ."))
        }
    }

    @Test
    fun puntoFinalDeEntradaNoSeDuplica() {
        val frase = CopilotPhrases.currentSetup("fuerza al 70 por ciento.")
        assertFalse(frase, frase.contains(".."))
        val param = CopilotPhrases.appliedParam("la fricción", "15 por ciento.")
        assertFalse(param, param.contains(".."))
    }

    // ---------------------------------------------------------- variación

    @Test
    fun cadaFuncionRotaFormulaciones() {
        // Las 3 variantes de cada función son frases distintas.
        val porFuncion = (0..2).map { todas(it) }
        for (i in porFuncion[0].indices) {
            val variantes = porFuncion.map { it[i] }.toSet()
            assertEquals("función $i sin rotación: $variantes", 3, variantes.size)
        }
    }

    @Test
    fun variacionEsDeterministaYDaLaVuelta() {
        assertEquals(CopilotPhrases.greeting(0), CopilotPhrases.greeting(3))
        assertEquals(CopilotPhrases.greeting(1), CopilotPhrases.greeting(7))
        assertEquals(CopilotPhrases.undone(2), CopilotPhrases.undone(2))
        // Contadores negativos (semilla rara) no rompen: módulo positivo.
        assertEquals(CopilotPhrases.greeting(2), CopilotPhrases.greeting(-1))
        assertEquals(CopilotPhrases.harder(70, 0), CopilotPhrases.harder(70, -3))
    }

    @Test
    fun variantePorDefectoEsLaCero() {
        assertEquals(CopilotPhrases.greeting(0), CopilotPhrases.greeting())
        assertEquals(CopilotPhrases.undone(0), CopilotPhrases.undone())
        assertEquals(
            CopilotPhrases.appliedCar("BMW M4", "ACC", 0),
            CopilotPhrases.appliedCar("BMW M4", "ACC"),
        )
    }

    // ---------------------------------------------------------- tono

    @Test
    fun frasesBreves() {
        for (v in 0..2) {
            for (frase in todas(v)) {
                assertTrue("demasiado larga (${frase.length}): $frase", frase.length <= 110)
                assertTrue(
                    "demasiadas palabras: $frase",
                    frase.split(" ").size <= 16,
                )
            }
        }
    }

    @Test
    fun nadaDeLenguajeDeMaquina() {
        val prohibidas = listOf(
            "operación completada",
            "procesando",
            "ejecutado",
            "parámetro actualizado",
            "error",
            "dispositivo",
        )
        for (v in 0..2) {
            for (frase in todas(v)) {
                for (prohibida in prohibidas) {
                    assertFalse(
                        "«$prohibida» en: $frase",
                        frase.lowercase().contains(prohibida),
                    )
                }
            }
        }
    }

    @Test
    fun salimosSoloDondeEncaja() {
        // «¿Salimos?» tras aplicar coche sí; en errores o confirmaciones, no.
        assertTrue(CopilotPhrases.appliedCar("BMW M4", "ACC", 0).contains("¿Salimos?"))
        for (v in 0..2) {
            assertFalse(CopilotPhrases.notUnderstood(v).contains("salimos"))
            assertFalse(CopilotPhrases.disconnected(v).contains("salimos"))
            assertFalse(CopilotPhrases.askConfirm("subir la fuerza", v).contains("salimos"))
            assertFalse(CopilotPhrases.undone(v).contains("salimos"))
        }
    }

    @Test
    fun preguntasLlevanSignosDeAperturaYCierre() {
        for (v in 0..2) {
            for (frase in listOf(
                CopilotPhrases.greeting(v),
                CopilotPhrases.askConfirm("subir la fuerza", v),
                CopilotPhrases.askWhichCar(listOf("BMW M4", "Ferrari 296"), v),
            )) {
                assertTrue(frase, frase.contains("¿"))
                assertTrue(frase, frase.contains("?"))
            }
        }
    }
}
