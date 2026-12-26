package com.alberto.mozar3.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CopilotCallTest {

    @Test
    fun cicloCompletoSaludaEscuchaPiensaRespondeYReescucha() {
        var (state, action) = CopilotCallMachine.reduce(
            CallState(), CallEvent.Iniciar,
        )
        assertEquals(CallPhase.HABLANDO, state.phase)
        assertEquals(CallAction.Saludar, action)

        val r2 = CopilotCallMachine.reduce(state, CallEvent.RespuestaTerminada)
        state = r2.first
        assertEquals(CallPhase.ESCUCHANDO, state.phase)
        assertEquals(CallAction.Escuchar, r2.second)

        val r3 = CopilotCallMachine.reduce(
            state, CallEvent.Oido("más duro un poco"),
        )
        state = r3.first
        assertEquals(CallPhase.PENSANDO, state.phase)
        assertEquals(CallAction.Procesar, r3.second)

        val r4 = CopilotCallMachine.reduce(state, CallEvent.Respondiendo)
        state = r4.first
        assertEquals(CallPhase.HABLANDO, state.phase)
        assertEquals(CallAction.PausarEscucha, r4.second)

        val r5 = CopilotCallMachine.reduce(state, CallEvent.RespuestaTerminada)
        assertEquals(CallPhase.ESCUCHANDO, r5.first.phase)
        assertEquals(CallAction.Escuchar, r5.second)
    }

    @Test
    fun silencioYErroresRecuperablesReintentanSinColgar() {
        var state = CallState(CallPhase.ESCUCHANDO)
        repeat(3) {
            val (nuevo, accion) = CopilotCallMachine.reduce(
                state, CallEvent.FalloRecuperable(7),
            )
            state = nuevo
            assertTrue(state.enLlamada)
            assertEquals(CallPhase.REINTENTANDO, state.phase)
            assertTrue(accion is CallAction.ReintentarEn)
            state = CopilotCallMachine.reduce(
                state, CallEvent.RespuestaTerminada,
            ).first
            assertEquals(CallPhase.ESCUCHANDO, state.phase)
        }
        assertEquals(3, state.fallosSeguidos)
        // Al oír algo se resetea el contador.
        state = CopilotCallMachine.reduce(state, CallEvent.Oido("hola")).first
        assertEquals(0, state.fallosSeguidos)
    }

    @Test
    fun errorGraveCuelga() {
        val (state, accion) = CopilotCallMachine.reduce(
            CallState(CallPhase.ESCUCHANDO),
            CallEvent.FalloGrave("sin permiso"),
        )
        assertFalse(state.enLlamada)
        assertEquals(CallPhase.ERROR_GRAVE, state.phase)
        assertEquals(CallAction.ColgarSinHablar, accion)
    }

    @Test
    fun cuelgaPorVozYBoton() {
        for (frase in listOf(
            "cuelga", "para", "termina la llamada", "¡Cuelga, por favor!",
            "deja de escuchar",
        )) {
            assertTrue(frase, CopilotCallMachine.esFraseDeColgar(frase))
            val (state, accion) = CopilotCallMachine.reduce(
                CallState(CallPhase.ESCUCHANDO), CallEvent.Oido(frase),
            )
            assertEquals(CallPhase.COLGADA, state.phase)
            assertEquals(CallAction.DespedirseYColgar, accion)
        }
        val (state, accion) = CopilotCallMachine.reduce(
            CallState(CallPhase.HABLANDO), CallEvent.Colgar,
        )
        assertEquals(CallPhase.COLGADA, state.phase)
        assertEquals(CallAction.DespedirseYColgar, accion)
    }

    @Test
    fun paraDentroDeComandoNoCuelga() {
        assertFalse(
            CopilotCallMachine.esFraseDeColgar(
                "pon el muelle para centrar el volante",
            ),
        )
        assertFalse(CopilotCallMachine.esFraseDeColgar("más duro"))
        assertFalse(CopilotCallMachine.esFraseDeColgar("sí"))
    }

    @Test
    fun respuestaTerminadaReabreMicroDesdeCualquierFase() {
        // Regresión v0.9: sin volante, tras decir «se ha cortado la
        // conexión» el micro no se reanudaba solo si la fase no era
        // HABLANDO. Ahora reabre siempre dentro de la llamada.
        for (fase in listOf(
            CallPhase.HABLANDO, CallPhase.PENSANDO,
            CallPhase.ESCUCHANDO, CallPhase.REINTENTANDO,
        )) {
            val (state, accion) = CopilotCallMachine.reduce(
                CallState(fase), CallEvent.RespuestaTerminada,
            )
            assertEquals(fase.name, CallPhase.ESCUCHANDO, state.phase)
            assertEquals(fase.name, CallAction.Escuchar, accion)
            assertTrue(state.enLlamada)
        }
        // Fuera de llamada sigue sin hacer nada.
        val (state, accion) = CopilotCallMachine.reduce(
            CallState(), CallEvent.RespuestaTerminada,
        )
        assertEquals(CallPhase.COLGADA, state.phase)
        assertEquals(CallAction.Nada, accion)
    }

    @Test
    fun eventosFueraDeLlamadaNoHacenNada() {
        val (state, accion) = CopilotCallMachine.reduce(
            CallState(), CallEvent.Oido("más duro"),
        )
        assertEquals(CallPhase.COLGADA, state.phase)
        assertEquals(CallAction.Nada, accion)
    }
}
