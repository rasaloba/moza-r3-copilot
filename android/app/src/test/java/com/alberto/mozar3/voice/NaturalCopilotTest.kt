package com.alberto.mozar3.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B10: habla natural larga con ruido (receta de cocina y, en medio,
 * una petición de conducción), objetivos girar más/menos y que no
 * derrape, negaciones, plan de un cambio cada vez y memoria con
 * veto de lo que ya no funcionó.
 */
class NaturalCopilotTest {

    private val receta =
        "para la tortilla bates seis huevos con sal y luego echas la " +
            "patata confitada en aceite suave y la cebolla pochada y " +
            "cuajas a fuego lento dándole la vuelta con un plato"

    @Test
    fun recetaConSintomaEnMedioSeExtrae() {
        val u = NaturalCopilot.understand(
            "$receta y oye que el coche se me va al final de las curvas " +
                "y luego la dejas reposar cinco minutos antes de cortarla"
        )
        assertNotNull(u)
        assertEquals(Symptom.SOBREVIRAJE_SALIDA, u!!.advice?.symptom)
        // Un solo cambio cada vez y con confirmación.
        assertEquals(1, u.advice!!.baseDeltas.size)
        assertTrue(u.advice!!.needsConfirmation)
        assertTrue(u.drivingSegments.none { it.contains("tortilla") })
    }

    @Test
    fun recetaSolaNoEsComando() {
        assertNull(NaturalCopilot.understand(receta))
        assertNull(
            NaturalCopilot.understand(
                "la tortilla va mejor con un poco de sal y gira la sartén"
            )
        )
    }

    @Test
    fun quieroGirarMasEsSubviraje() {
        val u = NaturalCopilot.understand(
            "mira estaba haciendo la compra y quiero girar más en las " +
                "curvas lentas que no cierra la curva ni queriendo"
        )
        assertNotNull(u?.advice)
        assertTrue(u!!.advice!!.symptom.name.startsWith("SUBVIRAJE"))
    }

    @Test
    fun quieroGirarMenosEsGiroExcesivo() {
        val u = NaturalCopilot.understand(
            "oye que quiero girar menos porque va demasiado nervioso " +
                "y luego seguimos con la receta del cocido"
        )
        assertEquals(Symptom.GIRO_EXCESIVO, u?.advice?.symptom)
    }

    @Test
    fun queNoDerrapeTantoEsSobreviraje() {
        val u = NaturalCopilot.understand(
            "a ver cómo hago para que no derrape tanto al salir de las curvas"
        )
        assertNotNull(u?.advice)
        assertTrue(u!!.advice!!.symptom.name.startsWith("SOBREVIRAJE"))
    }

    @Test
    fun coloquialCuleaYSeAbreDeMorro() {
        assertTrue(
            NaturalCopilot.understand("el coche culea un montón en las rápidas")
                ?.advice?.symptom?.name?.startsWith("SOBREVIRAJE") == true
        )
        assertTrue(
            NaturalCopilot.understand("se abre de morro y no hay manera")
                ?.advice?.symptom?.name?.startsWith("SUBVIRAJE") == true
        )
    }

    @Test
    fun negacionConCorreccionMandaLoSegundo() {
        val u = NaturalCopilot.understand(
            "no es que no me gire es que se me va de atrás en mitad de curva"
        )
        assertNotNull(u?.advice)
        assertTrue(u!!.advice!!.symptom.name.startsWith("SOBREVIRAJE"))
    }

    @Test
    fun feedbackPeorDentroDeFraseLarga() {
        val u = NaturalCopilot.understand(
            "estaba pelando patatas y esto va peor que antes en las curvas"
        )
        assertEquals(SymptomFeedback.PEOR, u?.feedback)
        assertNull(u?.advice)
    }

    @Test
    fun feedbackYSintomaNuevoEnLaMismaFrase() {
        val u = NaturalCopilot.understand(
            "el ajuste funcionó pero ahora el volante está pesado y me " +
                "cansan los brazos"
        )
        assertEquals(SymptomFeedback.FUNCIONO, u?.feedback)
        assertEquals(Symptom.VOLANTE_PESADO, u?.advice?.symptom)
    }

    @Test
    fun memoriaVetaLoQueYaNoFuncionoYDaAlternativa() {
        // Sobreviraje a la salida: el primer paso sería
        // amortiguación +5; ya falló en este coche.
        val historia = listOf(
            PastTrial(
                symptom = "SOBREVIRAJE_SALIDA",
                deltas = mapOf("damperPercent" to 5),
                feedback = SymptomFeedback.NO_FUNCIONO,
            )
        )
        val u = NaturalCopilot.understand(
            "se me va al final de las curvas otra vez", historia,
        )
        assertNotNull(u?.advice)
        assertTrue(u!!.plan!!.vetoed.any {
            it.contains("No me parece buena idea") &&
                it.contains("ya no funcionó")
        })
        // No repite el vetado: propone el siguiente paso.
        assertTrue("damperPercent" !in u.advice!!.baseDeltas)
        assertTrue(u.advice!!.spokenSummary.contains("No me parece buena idea"))
    }

    @Test
    fun memoriaVetaIgualYPeorEnLaFamilia() {
        val historia = listOf(
            PastTrial(
                symptom = "SUBVIRAJE_ENTRADA",
                deltas = mapOf("frictionPercent" to -5),
                feedback = SymptomFeedback.IGUAL,
            ),
            PastTrial(
                symptom = "SUBVIRAJE",
                deltas = mapOf("damperPercent" to -5),
                feedback = SymptomFeedback.PEOR,
            ),
        )
        val u = NaturalCopilot.understand("al frenar no me gira", historia)
        assertNotNull(u?.advice)
        assertEquals(2, u!!.plan!!.vetoed.size)
        assertTrue(
            u.advice!!.baseDeltas.keys.none {
                it == "frictionPercent" || it == "damperPercent"
            }
        )
    }

    @Test
    fun siLuegoFuncionoElVetoSeLevanta() {
        val historia = listOf(
            PastTrial(
                symptom = "SOBREVIRAJE_SALIDA",
                deltas = mapOf("damperPercent" to 5),
                feedback = SymptomFeedback.NO_FUNCIONO,
            ),
            PastTrial(
                symptom = "SOBREVIRAJE_SALIDA",
                deltas = mapOf("damperPercent" to 5),
                feedback = SymptomFeedback.FUNCIONO,
            ),
        )
        val u = NaturalCopilot.understand(
            "se me va al final de las curvas", historia,
        )
        assertTrue(u!!.plan!!.vetoed.isEmpty())
        assertEquals(mapOf("damperPercent" to 5), u.advice!!.baseDeltas)
    }

    @Test
    fun planEsUnCambioCadaVezConCriterio() {
        val u = NaturalCopilot.understand("al frenar no me gira")
        val plan = u!!.plan!!
        assertTrue(plan.steps.size >= 2)
        assertTrue(plan.steps.all { it.delta.size == 1 })
        assertTrue(plan.explanation.contains("un cambio cada vez"))
        assertTrue(plan.explanation.contains("funcionó"))
        assertTrue(
            plan.steps.all { step ->
                step.delta.keys.all { it in SymptomCopilot.ALLOWED_DELTA_IDS }
            }
        )
    }

    @Test
    fun dosSintomasSeTratanDeUnoEnUno() {
        val u = NaturalCopilot.understand(
            "se me va al final de las curvas y además el volante está " +
                "pesado y me cansan los brazos"
        )
        assertNotNull(u?.advice)
        assertEquals(1, u!!.secondarySymptoms.size)
        assertTrue(u.advice!!.diagnosis.contains("un cambio cada vez"))
    }

    @Test
    fun comandoDeParametroEnterradoSeRescataPorTramos() {
        val tramos = NaturalCopilot.drivingSegments(
            "$receta y oye pon la fuerza al setenta y luego apagas el fuego"
        )
        assertTrue(tramos.any { it.contains("fuerza") })
        assertTrue(tramos.none { it.contains("tortilla") })
    }
}
