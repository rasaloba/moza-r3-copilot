package com.alberto.mozar3.voice

import com.alberto.mozar3.ui.VoiceUiModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** B8: entrada manual mismo pipeline + diagnóstico de voz visible. */
class VoiceManualDiagTest {

    @Test
    fun diagnosticoResumePermisoMotorNivelYErrorEnEspanol() {
        val lineas = SpeechController.VoiceDiagnostics(
            permisoConcedido = true,
            reconocedorDisponible = true,
            listoParaHablar = true,
            vozDetectada = false,
            nivelMicrofono = 0.42f,
            textoParcial = "se me va",
            ultimoErrorCodigo = 7,
            ultimoErrorEs = "No te he entendido.",
            motor = "del sistema (Google/servicio de voz)",
        ).resumenEs()
        assertTrue(lineas.any { it.contains("Permiso de micrófono: concedido") })
        assertTrue(lineas.any { it.contains("Reconocedor del sistema: disponible") })
        assertTrue(lineas.any { it.contains("Nivel de micrófono: 42 %") })
        assertTrue(lineas.any { it.contains("Texto parcial: se me va") })
        assertTrue(lineas.any { it.contains("código 7") })
    }

    @Test
    fun offlineYaNoEsElMotorPorDefecto() {
        // Bug v0.7: on-device sin modelo es-ES descargado = «Escuchando…»
        // sin reconocer nada. El defecto debe ser el servicio del sistema.
        assertFalse(SpeechController.SpeechConfig().preferirOffline)
    }

    @Test
    fun textoManualSintomaEntraAlMismoPipeline() {
        // submitText() enruta con enrutar(), cuyo primer paso es síntomas:
        // el texto escrito debe producir el mismo consejo que el hablado.
        val consejo = SymptomCopilot.analyze("se me va al final de las curvas")
        assertNotNull(consejo)
        assertEquals(Symptom.SOBREVIRAJE_SALIDA, consejo!!.symptom)
    }

    @Test
    fun textoManualParametroEntraAlMismoPipeline() {
        val r = ParameterVoiceParser.parse(
            "fricción al quince",
            VoiceParseContext(conectadoBle = true),
        )
        assertTrue(r !is ParameterVoiceResult.NoEntendido)
    }

    @Test
    fun modeloVozLlevaDiagnosticoYNivel() {
        val m = VoiceUiModel(diagnostics = listOf("Permiso: concedido"), micLevel = 0.5f)
        assertEquals(1, m.diagnostics.size)
        assertEquals(0.5f, m.micLevel, 0.001f)
    }
}
