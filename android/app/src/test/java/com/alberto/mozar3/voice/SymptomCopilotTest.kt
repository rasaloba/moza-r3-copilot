package com.alberto.mozar3.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Copiloto por síntomas (B7-7): frases reales en español, fases,
 * deltas acotados, confirmación, feedback y que el setup del juego
 * sea siempre solo sugerencia de texto.
 */
class SymptomCopilotTest {

    private fun advice(text: String): SymptomAdvice {
        val a = SymptomCopilot.analyze(text)
        assertNotNull("Sin consejo para: $text", a)
        return a!!
    }

    // ---------------------------------------------------------- ejemplos pedidos

    @Test
    fun seMeVaAlFinalDeLasCurvasEsSobrevirajeSalida() {
        val a = advice("se me va al final de las curvas")
        assertEquals(Symptom.SOBREVIRAJE_SALIDA, a.symptom)
        assertEquals(5, a.baseDeltas["damperPercent"])
        assertEquals(-5, a.baseDeltas["frictionPercent"])
        assertFalse(a.needsConfirmation)
    }

    @Test
    fun alFrenarNoMeGiraEsSubvirajeEntrada() {
        val a = advice("al frenar no me gira")
        assertEquals(Symptom.SUBVIRAJE_ENTRADA, a.symptom)
        assertEquals(-5, a.baseDeltas["frictionPercent"])
        assertTrue(a.gameSetupHint.contains("reparto de frenada"))
    }

    // ---------------------------------------------------------- fases

    @Test
    fun sobrevirajePorFases() {
        assertEquals(
            Symptom.SOBREVIRAJE_ENTRADA,
            advice("sobrevira a la entrada, al girar se me va de atrás").symptom,
        )
        assertEquals(
            Symptom.SOBREVIRAJE_MEDIO,
            advice("en mitad de curva, apoyado, derrapa de atrás").symptom,
        )
        assertEquals(
            Symptom.SOBREVIRAJE_SALIDA,
            advice("al salir se me cruza").symptom,
        )
        assertEquals(
            Symptom.SOBREVIRAJE,
            advice("el coche sobrevira mucho").symptom,
        )
    }

    @Test
    fun subvirajePorFases() {
        assertEquals(
            Symptom.SUBVIRAJE_ENTRADA,
            advice("al entrar no entra, sigue recto").symptom,
        )
        assertEquals(
            Symptom.SUBVIRAJE_MEDIO,
            advice("en mitad de curva empuja de morro").symptom,
        )
        assertEquals(
            Symptom.SUBVIRAJE_SALIDA,
            advice("subvira a la salida, al dar gas se abre").symptom,
        )
        assertEquals(Symptom.SUBVIRAJE, advice("subvira un montón").symptom)
    }

    @Test
    fun sinFasePreguntaLaFase() {
        assertTrue(advice("sobrevira").spokenSummary.contains("¿al entrar"))
        assertTrue(advice("subvira").spokenSummary.contains("¿al entrar"))
    }

    // ---------------------------------------------------------- resto de síntomas

    @Test
    fun traccionAlAcelerar() {
        val a = advice("patina al acelerar y pierdo tracción")
        assertEquals(Symptom.TRACCION_SALIDA, a.symptom)
        assertTrue(a.gameSetupHint.contains("diferencial"))
        assertEquals(
            Symptom.TRACCION_SALIDA,
            advice("al dar gas se me va de cola").symptom,
        )
    }

    @Test
    fun bachesYRebotes() {
        val a = advice("los baches me descolocan y rebota mucho")
        assertEquals(Symptom.BACHES_REBOTES, a.symptom)
        assertEquals(-10, a.baseDeltas["eqBand6"])
        assertTrue("EQ -10 es relevante", a.needsConfirmation)
    }

    @Test
    fun volantePesadoYLigeroTocanFuerzaConConfirmacion() {
        val pesado = advice("el volante está muy pesado, me cansan los brazos")
        assertEquals(Symptom.VOLANTE_PESADO, pesado.symptom)
        assertEquals(-5, pesado.baseDeltas["gameFfbPercent"])
        assertTrue(pesado.needsConfirmation)

        val ligero = advice("volante muy ligero, sin peso")
        assertEquals(Symptom.VOLANTE_LIGERO, ligero.symptom)
        assertEquals(5, ligero.baseDeltas["gameFfbPercent"])
        assertTrue("Subir fuerza siempre se confirma", ligero.needsConfirmation)
    }

    @Test
    fun volanteVagoYSinDetalle() {
        val vago = advice("el volante está vago en el centro, con zona muerta")
        assertEquals(Symptom.VOLANTE_VAGO, vago.symptom)
        assertEquals(20, vago.baseDeltas["naturalInertia"])
        assertTrue(vago.needsConfirmation)

        val plano = advice("no siento la carretera, sin detalle")
        assertEquals(Symptom.SIN_DETALLE, plano.symptom)
        assertEquals(10, plano.baseDeltas["eqBand4"])
        assertTrue(plano.needsConfirmation)
    }

    @Test
    fun clippingYLatigazos() {
        val clipping = advice("hay clipping, se satura y todo igual de duro")
        assertEquals(Symptom.CLIPPING, clipping.symptom)
        assertEquals(-10, clipping.baseDeltas["gameFfbPercent"])
        assertTrue(clipping.needsConfirmation)
        assertTrue(clipping.gameSetupHint.contains("gain"))

        val latigazos = advice("me da latigazos y me arranca el volante")
        assertEquals(Symptom.LATIGAZOS, latigazos.symptom)
        assertEquals(10, latigazos.baseDeltas["damperPercent"])
        assertEquals(-10, latigazos.baseDeltas["maxSteeringSpeed"])
        assertTrue(latigazos.needsConfirmation)
    }

    // ---------------------------------------------------------- invariantes

    /** Todas las frases de síntoma conocidas, para barrer invariantes. */
    private val frases = listOf(
        "se me va al final de las curvas", "al frenar no me gira",
        "sobrevira a la entrada", "derrapa en mitad de curva",
        "se me cruza al salir", "sobrevira", "subvira a la entrada",
        "empuja de morro en mitad de curva", "subvira a la salida",
        "subvira", "patina al acelerar", "los baches me descolocan",
        "volante pesado", "volante ligero", "volante vago en el centro",
        "sin detalle, muy plano", "clipping, saturado", "latigazos",
    )

    @Test
    fun deltasSiempreAcotadosYSeguros() {
        for (frase in frases) {
            val a = advice(frase)
            assertTrue("$frase: demasiados parámetros", a.baseDeltas.size <= 2)
            for ((id, delta) in a.baseDeltas) {
                assertTrue("$frase: id no permitido $id",
                    id in SymptomCopilot.ALLOWED_DELTA_IDS)
                val cap = if (id == "naturalInertia")
                    SymptomCopilot.MAX_ABS_INERTIA_DELTA
                else SymptomCopilot.MAX_ABS_DELTA
                assertTrue("$frase: $id=$delta fuera de ±$cap", abs(delta) <= cap)
                assertTrue("$frase: delta cero $id", delta != 0)
            }
            // Nunca ángulo, par, muelle ni interruptores protegidos.
            assertFalse(a.baseDeltas.keys.any {
                it.contains("ngle") || it.contains("orque") ||
                    it.contains("pring") || it.contains("eversed") ||
                    it.contains("afeDriving")
            })
        }
    }

    @Test
    fun setupDelJuegoSiempreSoloSugerencia() {
        for (frase in frases) {
            val a = advice(frase)
            assertTrue(
                "$frase: la sugerencia debe decir que la app no lo toca",
                a.gameSetupHint.contains("la app no lo toca"),
            )
            assertTrue("$frase: diagnóstico vacío", a.diagnosis.isNotBlank())
            assertTrue("$frase: resumen hablado vacío", a.spokenSummary.isNotBlank())
            assertTrue(
                "$frase: resumen hablado demasiado largo para TTS",
                a.spokenSummary.length <= 260,
            )
        }
    }

    @Test
    fun confirmacionSoloEnCambiosRelevantes() {
        // Cambios pequeños de mecánica: sin confirmación extra.
        assertFalse(advice("se me va al final de las curvas").needsConfirmation)
        assertFalse(advice("al frenar no me gira").needsConfirmation)
        assertFalse(advice("patina al acelerar").needsConfirmation)
        // Fuerza, deltas de 10 e inercia de 20: con confirmación.
        assertTrue(advice("volante pesado").needsConfirmation)
        assertTrue(advice("latigazos").needsConfirmation)
        assertTrue(advice("volante vago").needsConfirmation)
    }

    @Test
    fun deterministaYAcentosIndiferentes() {
        val a = advice("Se me va al final de las curvas")
        val b = advice("se me va al final de las curvas")
        assertEquals(a, b)
        assertEquals(
            Symptom.TRACCION_SALIDA,
            advice("pierdo traccion al acelerar").symptom,
        )
        assertEquals(
            Symptom.TRACCION_SALIDA,
            advice("pierdo tracción al acelerar").symptom,
        )
    }

    @Test
    fun noSintomaDevuelveNull() {
        assertNull(SymptomCopilot.analyze(""))
        assertNull(SymptomCopilot.analyze("pon el Ferrari 296"))
        assertNull(SymptomCopilot.analyze("sube la fuerza al ochenta"))
        assertNull(SymptomCopilot.analyze("funcionó"))
        assertNull(SymptomCopilot.analyze("igual"))
    }

    @Test
    fun feedbackConSintomaNuevoSiAnaliza() {
        // «Funcionó, pero ahora...» es un síntoma nuevo, no solo feedback.
        val a = SymptomCopilot.analyze("funcionó, pero ahora el volante está pesado")
        assertEquals(Symptom.VOLANTE_PESADO, a?.symptom)
    }

    // ---------------------------------------------------------- feedback

    @Test
    fun feedbackFunciono() {
        assertEquals(SymptomFeedback.FUNCIONO, SymptomCopilot.parseFeedback("funcionó"))
        assertEquals(SymptomFeedback.FUNCIONO, SymptomCopilot.parseFeedback("ha funcionado"))
        assertEquals(SymptomFeedback.FUNCIONO, SymptomCopilot.parseFeedback("mucho mejor así"))
        assertEquals(SymptomFeedback.FUNCIONO, SymptomCopilot.parseFeedback("perfecto"))
    }

    @Test
    fun feedbackNoFuncionoGanaAFunciono() {
        assertEquals(
            SymptomFeedback.NO_FUNCIONO,
            SymptomCopilot.parseFeedback("no funcionó"),
        )
        assertEquals(
            SymptomFeedback.NO_FUNCIONO,
            SymptomCopilot.parseFeedback("no ha funcionado, sigue mal"),
        )
        assertEquals(
            SymptomFeedback.PEOR,
            SymptomCopilot.parseFeedback("peor que antes"),
        )
    }

    @Test
    fun feedbackIgual() {
        assertEquals(SymptomFeedback.IGUAL, SymptomCopilot.parseFeedback("igual"))
        assertEquals(SymptomFeedback.IGUAL, SymptomCopilot.parseFeedback("sigue igual"))
        assertEquals(
            SymptomFeedback.IGUAL,
            SymptomCopilot.parseFeedback("ni mejor ni peor"),
        )
        assertEquals(
            SymptomFeedback.IGUAL,
            SymptomCopilot.parseFeedback("no noto diferencia"),
        )
    }

    @Test
    fun feedbackNoClaroEsNull() {
        assertNull(SymptomCopilot.parseFeedback(""))
        assertNull(SymptomCopilot.parseFeedback("pon el Porsche"))
        assertNull(SymptomCopilot.parseFeedback("se me va al final de las curvas"))
    }

    // ---------------------------------------------------------- descripción

    @Test
    fun describeDeltasEnEspanol() {
        assertEquals(
            "amortiguación +5, fricción -5",
            SymptomCopilot.describeDeltas(
                mapOf("damperPercent" to 5, "frictionPercent" to -5)
            ),
        )
        assertEquals("", SymptomCopilot.describeDeltas(emptyMap()))
        assertEquals("", SymptomCopilot.describeDeltas(mapOf("damperPercent" to 0)))
    }
}
