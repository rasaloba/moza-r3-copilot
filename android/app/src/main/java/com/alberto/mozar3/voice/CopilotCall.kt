package com.alberto.mozar3.voice

import java.text.Normalizer

/**
 * Modo «Llamada con el copiloto» (B9): conversación continua manos libres.
 *
 * Máquina de estados pura y testeable. No toca Android ni el hardware:
 * la capa de aplicación traduce cada [CallAction] a SpeechController /
 * SafeApply. La seguridad de ajustes no cambia: todo comando sigue
 * pasando por los parsers y confirmaciones existentes.
 *
 * Ciclo: colgada -> hablando (saludo) -> escuchando -> pensando ->
 * hablando (respuesta) -> escuchando ... El micrófono se pausa mientras
 * el TTS habla para que el copiloto no se oiga a sí mismo.
 */
enum class CallPhase {
    COLGADA, ESCUCHANDO, PENSANDO, HABLANDO, REINTENTANDO, ERROR_GRAVE;

    val etiquetaEs: String
        get() = when (this) {
            COLGADA -> "Sin llamada"
            ESCUCHANDO -> "Escuchando…"
            PENSANDO -> "Pensando…"
            HABLANDO -> "Hablando…"
            REINTENTANDO -> "Reintentando…"
            ERROR_GRAVE -> "Llamada terminada por un error"
        }

    /** English twin of [etiquetaEs] for English mode (v1.2). */
    val etiquetaEn: String
        get() = when (this) {
            COLGADA -> "No call"
            ESCUCHANDO -> "Listening…"
            PENSANDO -> "Thinking…"
            HABLANDO -> "Speaking…"
            REINTENTANDO -> "Retrying…"
            ERROR_GRAVE -> "Call ended due to an error"
        }

    fun etiqueta(language: VoiceLanguage): String =
        if (language == VoiceLanguage.EN) etiquetaEn else etiquetaEs
}

sealed interface CallEvent {
    data object Iniciar : CallEvent
    data object Colgar : CallEvent
    /** TTS terminó (o no había nada que decir): toca escuchar. */
    data object RespuestaTerminada : CallEvent
    /** Texto final del usuario (voz o entrada manual). */
    data class Oido(val texto: String) : CallEvent
    /** La respuesta ya está en pantalla/hablándose. */
    data object Respondiendo : CallEvent
    /** Silencio, no entendido o error recuperable del reconocedor. */
    data class FalloRecuperable(val codigo: Int) : CallEvent
    /** Permiso denegado, sin reconocedor, idioma no disponible… */
    data class FalloGrave(val mensajeEs: String) : CallEvent
}

sealed interface CallAction {
    data object Saludar : CallAction
    data object Escuchar : CallAction
    data object PausarEscucha : CallAction
    data object Procesar : CallAction
    data object DespedirseYColgar : CallAction
    data object ColgarSinHablar : CallAction
    /** Esperar [ms] y volver a escuchar sin colgar. */
    data class ReintentarEn(val ms: Long) : CallAction
    data object Nada : CallAction
}

data class CallState(
    val phase: CallPhase = CallPhase.COLGADA,
    val fallosSeguidos: Int = 0,
) {
    val enLlamada: Boolean get() = phase != CallPhase.COLGADA &&
        phase != CallPhase.ERROR_GRAVE
}

object CopilotCallMachine {

    /** Backoff suave ante silencios/errores recuperables. */
    fun backoffMs(fallosSeguidos: Int): Long = when {
        fallosSeguidos <= 1 -> 500L
        fallosSeguidos == 2 -> 1_200L
        fallosSeguidos == 3 -> 2_500L
        else -> 5_000L
    }

    fun reduce(state: CallState, event: CallEvent): Pair<CallState, CallAction> =
        when (event) {
            CallEvent.Iniciar ->
                if (state.enLlamada) state to CallAction.Nada
                else CallState(CallPhase.HABLANDO) to CallAction.Saludar

            CallEvent.Colgar ->
                if (state.enLlamada) {
                    CallState(CallPhase.COLGADA) to CallAction.DespedirseYColgar
                } else {
                    state to CallAction.Nada
                }

            // B10 (bug v0.9): tras CUALQUIER respuesta TTS en llamada
            // —también el error sin volante— se reabre el micrófono
            // solo, venga de la fase que venga. Antes, si la fase no
            // era HABLANDO (p. ej. PENSANDO o ESCUCHANDO con el micro
            // ya cancelado al hablar), el evento se perdía y Alberto
            // tenía que tocar el botón a mano.
            CallEvent.RespuestaTerminada ->
                if (state.enLlamada) {
                    state.copy(phase = CallPhase.ESCUCHANDO) to CallAction.Escuchar
                } else {
                    state to CallAction.Nada
                }

            is CallEvent.Oido -> when {
                !state.enLlamada -> state to CallAction.Nada
                esFraseDeColgar(event.texto) ->
                    CallState(CallPhase.COLGADA) to CallAction.DespedirseYColgar
                else -> state.copy(
                    phase = CallPhase.PENSANDO, fallosSeguidos = 0,
                ) to CallAction.Procesar
            }

            CallEvent.Respondiendo ->
                if (state.enLlamada) {
                    state.copy(phase = CallPhase.HABLANDO) to
                        CallAction.PausarEscucha
                } else {
                    state to CallAction.Nada
                }

            is CallEvent.FalloRecuperable ->
                if (!state.enLlamada) {
                    state to CallAction.Nada
                } else {
                    val fallos = state.fallosSeguidos + 1
                    state.copy(
                        phase = CallPhase.REINTENTANDO,
                        fallosSeguidos = fallos,
                    ) to CallAction.ReintentarEn(backoffMs(fallos))
                }

            is CallEvent.FalloGrave ->
                CallState(CallPhase.ERROR_GRAVE) to CallAction.ColgarSinHablar
        }

    private val FRASES_COLGAR = listOf(
        "cuelga", "colgar", "corta la llamada", "termina la llamada",
        "acaba la llamada", "finaliza la llamada", "para la llamada",
        "deja de escuchar", "adios copiloto", "hasta luego copiloto",
    )

    /**
     * «Cuelga», «para» a secas o «termina la llamada» cuelgan. Ojo: «para»
     * dentro de un comando («para el coche…») no debe colgar, así que solo
     * cuelga si es prácticamente toda la frase.
     */
    fun esFraseDeColgar(texto: String, language: VoiceLanguage = VoiceLanguage.ES): Boolean {
        if (language == VoiceLanguage.EN) return esFraseDeColgar(EnglishVoice.toSpanish(texto))
        val limpio = normalizar(texto)
        if (limpio.isEmpty()) return false
        if (limpio in setOf("para", "parar", "cuelga", "adios", "chao")) {
            return true
        }
        return FRASES_COLGAR.any { limpio == it || limpio.startsWith("$it ") }
    }

    fun normalizar(texto: String): String {
        val sinAcentos = Normalizer.normalize(texto.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return sinAcentos.replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ").trim()
    }
}

/** Turno visible en la pantalla de llamada. */
data class CallTurn(
    val esUsuario: Boolean,
    val texto: String,
)
