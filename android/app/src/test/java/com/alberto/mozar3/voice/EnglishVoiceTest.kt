package com.alberto.mozar3.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Inglés completo (v1.2): misma seguridad que en español. */
class EnglishVoiceTest {

    private val en = VoiceLanguage.EN

    private fun listo(
        texto: String,
        contexto: VoiceParseContext = VoiceParseContext(),
    ): ParameterVoiceResult.ListoParaAplicar {
        val result = ParameterVoiceParser.parse(texto, contexto, en)
        assertTrue("«$texto» should be ready, was $result",
            result is ParameterVoiceResult.ListoParaAplicar)
        return result as ParameterVoiceResult.ListoParaAplicar
    }

    @Test fun absoluteFrictionInWords() {
        val a = listo("friction to fifteen").acciones.single()
        assertEquals("friccion", a.parametroId)
        assertEquals(15.0, a.valorObjetivo!!, 0.0)
    }

    @Test fun steeringAngleDegrees() {
        val a = listo("steering angle to five hundred forty degrees").acciones.single()
        assertEquals("angulo_limite", a.parametroId)
        assertEquals(540.0, a.valorObjetivo!!, 0.0)
    }

    @Test fun forceFeedbackAndTorque() {
        val a = listo("set force feedback to seventy percent").acciones.single()
        assertEquals(70.0, a.valorObjetivo!!, 0.0)
        val t = listo("maximum torque to ninety").acciones.single()
        assertEquals(90.0, t.valorObjetivo!!, 0.0)
    }

    @Test fun relativeDampingAndFrictionPoints() {
        val ctx = VoiceParseContext(valoresActuales = mapOf("amortiguacion" to 20.0))
        val a = listo("increase damping a little", ctx).acciones.single()
        assertEquals(VoiceActionKind.RELATIVO, a.tipo)
        val ctx2 = VoiceParseContext(valoresActuales = mapOf("friccion" to 15.0))
        val b = listo("decrease friction by five points", ctx2).acciones.single()
        assertEquals(-5.0, b.delta!!, 0.0)
    }

    @Test fun multipleParameters() {
        val acciones = listo("friction to fifteen and damping to twenty").acciones
        assertEquals(listOf("friccion", "amortiguacion"), acciones.map { it.parametroId })
    }

    @Test fun inertiaAmbiguousAsks() {
        val result = ParameterVoiceParser.parse("inertia to three hundred", language = en)
        assertTrue(result is ParameterVoiceResult.Ambiguo)
    }

    @Test fun naturalInertiaUnambiguous() {
        val a = listo("natural inertia to three hundred").acciones.single()
        assertEquals("inercia_natural", a.parametroId)
        assertEquals(300.0, a.valorObjetivo!!, 0.0)
    }

    @Test fun outOfRangeNotSilentlyCapped() {
        val result = ParameterVoiceParser.parse("friction to one hundred fifty", language = en)
        assertTrue(result is ParameterVoiceResult.FueraDeRango)
    }

    @Test fun confirmations() {
        assertEquals(VoiceConfirmationAnswer.SI,
            ParameterVoiceParser.parseConfirmation("yes", en))
        assertEquals(VoiceConfirmationAnswer.SI,
            ParameterVoiceParser.parseConfirmation("go ahead", en))
        assertEquals(VoiceConfirmationAnswer.NO,
            ParameterVoiceParser.parseConfirmation("no", en))
        assertEquals(VoiceConfirmationAnswer.CANCELAR,
            ParameterVoiceParser.parseConfirmation("cancel", en))
        assertEquals(VoiceConfirmationAnswer.NO_ENTENDIDO,
            ParameterVoiceParser.parseConfirmation("yes and no", en))
    }

    @Test fun generalCommands() {
        assertTrue(ParameterVoiceParser.parse("undo", language = en)
            is ParameterVoiceResult.ComandoGeneral)
        assertTrue(ParameterVoiceParser.parse("stiffer", language = en)
            is ParameterVoiceResult.ComandoGeneral)
        assertTrue(ParameterVoiceParser.parse("softer", language = en)
            is ParameterVoiceResult.ComandoGeneral)
        assertTrue(CopilotCallMachine.esFraseDeColgar("hang up", en))
        assertTrue(CopilotCallMachine.esFraseDeColgar("goodbye copilot", en))
    }

    @Test fun forbiddenStillForbidden() {
        val r = ParameterVoiceParser.parse("calibrate the wheel", language = en)
        assertTrue(r !is ParameterVoiceResult.ListoParaAplicar)
        val f = ParameterVoiceParser.parse("update the firmware", language = en)
        assertTrue(f !is ParameterVoiceResult.ListoParaAplicar)
    }

    @Test fun symptomsEnglish() {
        assertEquals(Symptom.SUBVIRAJE_ENTRADA,
            SymptomCopilot.analyze("it won't turn under braking", en)?.symptom)
        assertEquals(Symptom.SOBREVIRAJE_SALIDA,
            SymptomCopilot.analyze("the rear steps out on exit", en)?.symptom)
        assertNotNull(SymptomCopilot.analyze("lots of understeer mid corner", en))
        assertNotNull(SymptomCopilot.analyze("oversteer on entry", en))
        val advice = SymptomCopilot.analyze("it won't turn under braking", en)!!
        assertTrue(advice.spokenSummary.isNotBlank())
        assertTrue(!advice.diagnosis.contains("subvira", ignoreCase = true))
    }

    @Test fun feedbackEnglish() {
        assertEquals(SymptomFeedback.FUNCIONO,
            SymptomCopilot.parseFeedback("that worked", en))
        assertEquals(SymptomFeedback.IGUAL,
            SymptomCopilot.parseFeedback("still the same", en))
        assertEquals(SymptomFeedback.PEOR,
            SymptomCopilot.parseFeedback("that made it worse", en))
    }

    @Test fun recipeWithSymptomEnglish() {
        val text = "for the recipe you fry the onion with garlic and olive oil, " +
            "then add the rice and hey, the car slides at the end of corners, " +
            "Then you let it rest for five minutes."
        val understood = NaturalCopilot.understand(text, language = en)
        assertNotNull(understood?.advice)
        assertEquals(Symptom.SOBREVIRAJE_SALIDA, understood!!.advice!!.symptom)
    }

    @Test fun memoryVetoAndPlanEnglish() {
        val advice = SymptomCopilot.analyze("the rear steps out on exit", en)!!
        val history = listOf(PastTrial(
            symptom = advice.symptom.name,
            deltas = advice.baseDeltas,
            feedback = SymptomFeedback.PEOR,
        ))
        val plan = NaturalCopilot.planFor(advice, history, en)
        assertTrue(plan.vetoed.isNotEmpty() || plan.steps.isNotEmpty())
        assertTrue(plan.explanation.isNotBlank())
    }

    @Test fun carByEnglishAlias() {
        val catalog = listOf(
            CarVoiceEntry(
                id = "acc-porsche-992-gt3-r", game = CarGame.ACC,
                canonicalAliasEs = "porsche 992 gt3 r",
                alternativeAliasesEs = listOf("porsche nueve nueve dos gt3 r"),
                shortSafeAliasEs = null, ambiguousAliasesEs = emptyList(),
                spokenConfirmationEs = "Porsche 992 GT3 R",
            ),
            CarVoiceEntry(
                id = "ac-porsche-911", game = CarGame.AC,
                canonicalAliasEs = "porsche 911",
                alternativeAliasesEs = emptyList(),
                shortSafeAliasEs = null, ambiguousAliasesEs = emptyList(),
                spokenConfirmationEs = "Porsche 911",
            ),
        )
        val r = CarVoiceResolver.resolve("load the Porsche nine ninety two GT3 R", catalog, language = en)
        assertTrue(r is CarVoiceResult.Resolved)
        val r2 = CarVoiceResolver.resolve("load the Porsche nine eleven", catalog, language = en)
        assertTrue(r2 is CarVoiceResult.Resolved)
    }

    @Test fun phrasesEnglish() {
        assertTrue(CopilotPhrases.greeting(0, en).contains("car", ignoreCase = true))
        assertTrue(CopilotPhrases.harder(80, 0, en).contains("80"))
        assertTrue(CopilotPhrases.askConfirm("increase the force", 0, en)
            .contains("yes or no", ignoreCase = true))
        assertTrue(CopilotPhrases.undone(0, en).isNotBlank())
    }

    @Test fun languageSettingResolve() {
        assertEquals(VoiceLanguage.ES, VoiceLanguageSetting.SPANISH.resolve())
        assertEquals(VoiceLanguage.EN, VoiceLanguageSetting.ENGLISH.resolve())
        assertEquals(VoiceLanguage.EN,
            VoiceLanguageSetting.SYSTEM.resolve(java.util.Locale.US))
        assertEquals(VoiceLanguage.ES,
            VoiceLanguageSetting.SYSTEM.resolve(java.util.Locale.forLanguageTag("es-ES")))
    }

    /** Ningún marcador español inconfundible en la salida EN. */
    private fun assertNoSpanish(text: String) {
        val markers = listOf(
            "fricción", "amortiguación", "volante", "coche", "ajuste",
            "por ciento", "grados", "aplicar", "aplicado", "verificado",
            "lectura", "escritura", "conexión", "protección", "manos",
            "curva", "pista", "juego", "perfil", "¿", "¡", "«",
        )
        for (m in markers) {
            assertTrue("«$m» leaked into EN output: $text",
                !text.contains(m, ignoreCase = true))
        }
    }

    @Test fun symptomAdviceFullyEnglish() {
        val phrases = listOf(
            "it won't turn under braking",
            "the rear steps out on exit",
            "lots of understeer mid corner",
            "oversteer on entry",
            "the wheel is too heavy",
            "the wheel is too light",
            "vague in the centre",
            "no detail",
            "clipping",
            "wheel kicks",
            "bumps throw me around",
            "loses traction",
            "too nervous",
        )
        for (phrase in phrases) {
            val advice = SymptomCopilot.analyze(phrase, en)
            assertNotNull("no advice for «$phrase»", advice)
            assertNoSpanish(advice!!.diagnosis)
            assertNoSpanish(advice.gameSetupHint)
            assertNoSpanish(advice.spokenSummary)
        }
        assertEquals("damping +5, friction -5",
            SymptomCopilot.describeDeltas(
                mapOf("damperPercent" to 5, "frictionPercent" to -5), en))
    }

    @Test fun naturalPlanAndVetoFullyEnglish() {
        val advice = SymptomCopilot.analyze("the rear steps out on exit", en)!!
        val history = listOf(PastTrial(
            symptom = advice.symptom.name,
            deltas = advice.baseDeltas,
            feedback = SymptomFeedback.PEOR,
        ))
        val plan = NaturalCopilot.planFor(advice, history, en)
        assertNoSpanish(plan.explanation)
        plan.vetoed.forEach { assertNoSpanish(it) }
        plan.steps.forEach { assertNoSpanish(it.instruction) }
        val understood = NaturalCopilot.understand(
            "the rear steps out on exit and it understeers on entry",
            history, en,
        )!!
        assertNoSpanish(understood.advice!!.diagnosis)
        assertNoSpanish(understood.advice.gameSetupHint)
        assertNoSpanish(understood.advice.spokenSummary)
    }

    @Test fun fromSpanishCoversSafetyBleAndConfirmations() {
        val samples = listOf(
            "Listo para aplicar: Fricción mecánica de 15 a 40 por ciento. " +
                "Se verificará leyendo el R3; sin lectura que coincida no se da por aplicado.",
            "¿Seguro? Fricción mecánica a 40 por ciento. Di sí o no.",
            "Se cambian 7 parámetros a la vez.",
            "«gameFfbPercent» = 150 fuera de rango (0–100); no se recorta en silencio.",
            "La verificación por lectura no coincide. El rollback de «damperPercent» no se pudo verificar.",
            "Se perdió la conexión con el Moza R3 (timeout de conexión). " +
                "Comprueba que la app oficial esté cerrada y que la base esté encendida y cerca.",
            "Sin conexión Bluetooth con el R3.",
            "cmd 11: crudo 9, hipótesis Road Sensitivity, esperado 9 (×1) o 90 (×10). " +
                "Coincide con lo esperado (no confirma solo).",
            "Perfil de Ferrari 296 GT3 (Competizione): 9 ajustes.",
            "Conectado · Solo lectura",
            "Último error: No te he entendido. Toca el micrófono e inténtalo " +
                "de nuevo, por ejemplo: «más duro». (código 7)",
        )
        for (sample in samples) assertNoSpanish(EnglishVoice.fromSpanish(sample))
        assertTrue(EnglishVoice.fromSpanish(samples[0])
            .contains("Mechanical friction from 15 to 40 percent"))
        assertTrue(EnglishVoice.fromSpanish(samples[8])
            .contains("Ferrari 296 GT3 profile (Competizione): 9 settings"))
    }

    @Test fun englishTextIsNotRetranslated() {
        // Frases EN nativas que vuelven a pasar por loc()/speak().
        val enTexts = listOf(
            "Ready: Porsche 992 GT3 R in Competizione. Shall we go out?",
            "Hi. Which car are we taking today?",
            "Stiffer: force at 80 percent. Try it.",
            "Likely understeer on entry: as you brake and turn, the front " +
                "won't bite and the car goes straight on.",
            "Say “yes” or “apply it”, or “no” to leave it as it is.",
        )
        for (text in enTexts) assertEquals(text, EnglishVoice.fromSpanish(text))
    }

    @Test fun spanishUntouched() {
        val a = ParameterVoiceParser.parse("fricción al quince")
        assertTrue(a is ParameterVoiceResult.ListoParaAplicar)
        assertEquals(VoiceConfirmationAnswer.SI,
            ParameterVoiceParser.parseConfirmation("sí"))
    }
}
