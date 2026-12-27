package com.alberto.mozar3.voice

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * Voz real para la app Moza R3: reconocimiento `es-ES` con
 * [SpeechRecognizer] y confirmaciones habladas con [TextToSpeech].
 *
 * Principios:
 * - El micrófono solo se usa cuando el usuario toca el botón: el permiso
 *   `RECORD_AUDIO` se pide en contexto (nunca al arrancar) y no se escucha
 *   en segundo plano.
 * - Los resultados parciales solo se muestran; nunca se parsean ni se
 *   aplican. Solo el resultado final llega a los parsers existentes
 *   ([ParameterVoiceParser] y [CarVoiceResolver]), que ya garantizan
 *   «nunca adivinar» y las confirmaciones por riesgo.
 * - Este controlador no escribe en el hardware: entrega un
 *   [SpeechOutcome] a la capa de aplicación, que decide (y verifica por
 *   lectura) cualquier cambio en el R3.
 * - Todo ocurre en el hilo principal, como exige [SpeechRecognizer].
 */
class SpeechController(
    context: Context,
    config: SpeechConfig = SpeechConfig(),
    /** Contexto actual para el parser de parámetros (valores, BLE, flags). */
    private val parseContextProvider: () -> VoiceParseContext = { VoiceParseContext() },
    /** Catálogo de alias de coches; vacío = solo comandos de parámetros. */
    private val carCatalogProvider: () -> List<CarVoiceEntry> = { emptyList() },
    /** Juego en el que está el usuario, si se conoce (desempata alias cortos). */
    private val gameContextProvider: () -> CarGame? = { null },
    /** Pruebas pasadas del coche activo, para vetar lo que ya falló (B10). */
    private val symptomHistoryProvider: () -> List<PastTrial> = { emptyList() },
    /** Idioma efectivo de voz/UI (español por defecto, inglés opcional). */
    private val languageProvider: () -> VoiceLanguage = { VoiceLanguage.ES },
    private val listener: Listener,
) {

    data class SpeechConfig(
        /** Leer en voz alta confirmaciones, preguntas y errores. */
        val hablarRespuestas: Boolean = true,
        /** Preferir reconocimiento en el dispositivo / sin conexión. */
        val preferirOffline: Boolean = false,
        val maxResultados: Int = 5,
    )

    enum class State {
        INACTIVO, ESPERANDO_PERMISO, ESCUCHANDO, PROCESANDO, HABLANDO, ERROR, NO_DISPONIBLE
    }

    /** Error de reconocimiento o de TTS, ya traducido para el usuario. */
    data class SpeechError(
        val codigo: Int,
        val mensajeEs: String,
        /** true si tiene sentido ofrecer «Intentarlo de nuevo». */
        val reintentable: Boolean,
        val esPermiso: Boolean = false,
    ) {
        /** En llamada: solo estos cuelgan; el resto reintenta. */
        val esGrave: Boolean
            get() = esPermiso || !reintentable

        /** English version for English mode (v1.2); ES stays the source. */
        val mensajeEn: String get() = EnglishVoice.fromSpanish(mensajeEs)

        fun mensaje(language: VoiceLanguage): String =
            if (language == VoiceLanguage.EN) mensajeEn else mensajeEs
    }

    /**
     * Qué se espera que responda el usuario a la siguiente escucha. La capa
     * de aplicación lo fija tras mostrar una pregunta; así un «sí» o un
     * «el segundo» se resuelven contra lo pendiente y no como comando nuevo.
     */
    sealed interface Expectation {
        data object Ninguna : Expectation
        data object Confirmacion : Expectation
        data class OpcionesParametro(val opciones: List<VoiceOption>) : Expectation
        data class Coches(val opciones: List<CarVoiceEntry>) : Expectation
    }

    /** Resultado final ya enrutado a los parsers existentes. */
    sealed interface SpeechOutcome {
        val textoEscuchado: String
        val confianza: Double?

        data class Parametros(
            val resultado: ParameterVoiceResult,
            override val textoEscuchado: String,
            override val confianza: Double?,
        ) : SpeechOutcome

        data class Coche(
            val resultado: CarVoiceResult,
            override val textoEscuchado: String,
            override val confianza: Double?,
        ) : SpeechOutcome

        data class Confirmacion(
            val respuesta: VoiceConfirmationAnswer,
            override val textoEscuchado: String,
            override val confianza: Double?,
        ) : SpeechOutcome

        /** [opcion] null = no casó ninguna; volver a preguntar, no adivinar. */
        data class OpcionParametro(
            val opcion: VoiceOption?,
            override val textoEscuchado: String,
            override val confianza: Double?,
        ) : SpeechOutcome

        /** Síntoma reconocido por el copiloto (B7-7): consejo sin aplicar. */
        data class Sintoma(
            val consejo: SymptomAdvice,
            override val textoEscuchado: String,
            override val confianza: Double?,
            /** Feedback oído en la misma frase larga, si lo hubo (B10). */
            val feedbackPrevio: SymptomFeedback? = null,
        ) : SpeechOutcome

        /** «Funcionó / no funcionó / igual» tras un consejo aplicado. */
        data class Feedback(
            val feedback: SymptomFeedback,
            override val textoEscuchado: String,
            override val confianza: Double?,
        ) : SpeechOutcome

        /** [coche] null = no casó ninguna opción; volver a preguntar. */
        data class CocheDesambiguado(
            val coche: CarVoiceEntry?,
            override val textoEscuchado: String,
            override val confianza: Double?,
        ) : SpeechOutcome
    }

    /** Diagnóstico visible en pantalla Voz (B8): qué pasa con el micro. */
    data class VoiceDiagnostics(
        val permisoConcedido: Boolean = false,
        val reconocedorDisponible: Boolean = false,
        val enDispositivoDisponible: Boolean = false,
        val listoParaHablar: Boolean = false,
        val vozDetectada: Boolean = false,
        val nivelMicrofono: Float = 0f,
        val textoParcial: String? = null,
        val textoFinal: String? = null,
        val ultimoErrorCodigo: Int? = null,
        val ultimoErrorEs: String? = null,
        val motor: String = "sin iniciar",
    ) {
        fun resumenEs(): List<String> = listOf(
            "Permiso de micrófono: " + if (permisoConcedido) "concedido" else "sin conceder",
            "Reconocedor del sistema: " + if (reconocedorDisponible) "disponible" else "no disponible",
            "Motor: $motor",
            "Listo para hablar: " + if (listoParaHablar) "sí" else "todavía no",
            "Voz detectada: " + if (vozDetectada) "sí" else "no",
            "Nivel de micrófono: ${(nivelMicrofono * 100).toInt()} %",
            "Texto parcial: " + (textoParcial ?: "—"),
            "Texto final: " + (textoFinal ?: "—"),
            "Último error: " + (ultimoErrorEs?.let { "$it (código $ultimoErrorCodigo)" } ?: "ninguno"),
        )

        /** English twin of [resumenEs] for English mode (v1.2). */
        fun resumenEn(): List<String> = listOf(
            "Microphone permission: " + if (permisoConcedido) "granted" else "not granted",
            "System recogniser: " + if (reconocedorDisponible) "available" else "not available",
            "Engine: " + EnglishVoice.fromSpanish(motor),
            "Ready to speak: " + if (listoParaHablar) "yes" else "not yet",
            "Voice detected: " + if (vozDetectada) "yes" else "no",
            "Microphone level: ${(nivelMicrofono * 100).toInt()}%",
            "Partial text: " + (textoParcial ?: "—"),
            "Final text: " + (textoFinal ?: "—"),
            "Last error: " + (ultimoErrorEs?.let {
                "${EnglishVoice.fromSpanish(it)} (code $ultimoErrorCodigo)"
            } ?: "none"),
        )

        fun resumen(language: VoiceLanguage): List<String> =
            if (language == VoiceLanguage.EN) resumenEn() else resumenEs()
    }

    interface Listener {
        fun onStateChanged(state: State) {}
        /** Texto provisional para pintar «Escuchando…»; nunca aplicar. */
        fun onPartialResult(texto: String) {}
        fun onFinalResult(outcome: SpeechOutcome) {}
        fun onError(error: SpeechError) {}
        /** Nivel de voz 0..1 aproximado, para animar el micrófono. */
        fun onRmsChanged(nivel: Float) {}
        fun onDiagnosticsChanged(diagnostico: VoiceDiagnostics) {}
        /** TTS terminó de hablar (o falló): en llamada toca re-escuchar. */
        fun onSpeechFinished() {}
    }

    companion object {
        const val REQUEST_CODE_MICROFONO = 4104
        val LOCALE_ES: Locale = Locale.forLanguageTag("es-ES")
        val LOCALE_EN: Locale = Locale.US
    }

    /** Mutable: el ajuste «Respuestas habladas» puede cambiar en sesión. */
    private var config: SpeechConfig = config

    /** Contador de variantes para las frases de copiloto (B7-5). */
    private var varianteVoz = 0

    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    var state: State = State.INACTIVO
        private set

    private var recognizer: SpeechRecognizer? = null
    private var recognizerRoto = false
    private var escuchando = false
    private var pendienteTrasPermiso = false
    private var expectation: Expectation = Expectation.Ninguna
    private var destruido = false
    private var diagnostico = VoiceDiagnostics()
    private var watchdog: Runnable? = null

    /** En llamada los errores los gestiona la máquina de llamada. */
    var modoLlamada: Boolean = false

    fun language(): VoiceLanguage = languageProvider()
    fun locale(): Locale = if (language() == VoiceLanguage.EN) LOCALE_EN else LOCALE_ES
    private fun localeTag(): String = if (language() == VoiceLanguage.EN) "en-US" else "es-ES"
    /** Localiza un texto español del copiloto al idioma elegido. */
    fun localize(texto: String): String =
        if (language() == VoiceLanguage.EN) EnglishVoice.fromSpanish(texto) else texto

    fun diagnosticoActual(): VoiceDiagnostics = diagnostico.copy(
        permisoConcedido = tienePermisoMicrofono(),
        reconocedorDisponible = SpeechRecognizer.isRecognitionAvailable(appContext),
        enDispositivoDisponible = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext),
    )

    private fun actualizarDiagnostico(transform: (VoiceDiagnostics) -> VoiceDiagnostics) {
        diagnostico = transform(diagnosticoActual())
        listener.onDiagnosticsChanged(diagnostico)
    }

    private var tts: TextToSpeech? = null
    private var ttsListo = false
    private var ttsFallo = false
    private val ttsPendientes = ArrayDeque<String>()
    private var utteranceSeq = 0

    // ------------------------------------------------------------ permiso

    fun tienePermisoMicrofono(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    /** true si conviene explicar antes por qué se pide el micrófono. */
    fun debeExplicarPermiso(activity: Activity): Boolean =
        ActivityCompat.shouldShowRequestPermissionRationale(
            activity, Manifest.permission.RECORD_AUDIO
        )

    /**
     * Pide el permiso en contexto. La Activity debe reenviar el resultado a
     * [onResultadoPermiso] desde `onRequestPermissionsResult`.
     */
    fun solicitarPermisoMicrofono(activity: Activity) {
        if (tienePermisoMicrofono()) return
        setState(State.ESPERANDO_PERMISO)
        ActivityCompat.requestPermissions(
            activity,
            arrayOf(Manifest.permission.RECORD_AUDIO),
            REQUEST_CODE_MICROFONO,
        )
    }

    /**
     * Procesa la respuesta del permiso. Devuelve true si era nuestra
     * petición. Si se concede y había una escucha pendiente, la inicia.
     */
    fun onResultadoPermiso(requestCode: Int, grantResults: IntArray): Boolean {
        if (requestCode != REQUEST_CODE_MICROFONO) return false
        val concedido = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        if (concedido) {
            setState(State.INACTIVO)
            if (pendienteTrasPermiso) {
                pendienteTrasPermiso = false
                startListening()
            }
        } else {
            pendienteTrasPermiso = false
            emitirError(
                SpeechError(
                    codigo = SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
                    mensajeEs = "Micrófono no permitido. Puedes seguir usando la app " +
                        "a mano o permitir el micrófono en ajustes.",
                    reintentable = false,
                    esPermiso = true,
                )
            )
        }
        return true
    }

    // ------------------------------------------------------------ escucha

    /** Actualiza el ajuste de respuestas habladas sin recrear el controlador. */
    fun setHablarRespuestas(hablar: Boolean) {
        config = config.copy(hablarRespuestas = hablar)
        if (!hablar) stopSpeaking()
    }

    fun setExpectation(expectation: Expectation) {
        this.expectation = expectation
    }

    fun clearExpectation() {
        expectation = Expectation.Ninguna
    }

    /**
     * Empieza a escuchar un comando. Si falta el permiso y se pasa la
     * [activity], lo pide en contexto y escucha al concederse; sin activity
     * emite el error de permiso para que la UI lo gestione.
     */
    fun startListening(activity: Activity? = null) {
        runOnMain {
            if (destruido || escuchando) return@runOnMain
            if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
                setState(State.NO_DISPONIBLE)
                emitirError(
                    SpeechError(
                        codigo = SpeechRecognizer.ERROR_CLIENT,
                        mensajeEs = "Este móvil no tiene reconocimiento de voz disponible. " +
                            "Puedes usar la app a mano.",
                        reintentable = false,
                    )
                )
                return@runOnMain
            }
            if (!tienePermisoMicrofono()) {
                pendienteTrasPermiso = true
                if (activity != null) {
                    solicitarPermisoMicrofono(activity)
                } else {
                    emitirError(
                        SpeechError(
                            codigo = SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
                            mensajeEs = "Falta el permiso de micrófono. Se usa solo cuando " +
                                "tocas el micrófono; la app no escucha en segundo plano.",
                            reintentable = false,
                            esPermiso = true,
                        )
                    )
                }
                return@runOnMain
            }
            stopSpeaking()
            val rec = obtenerRecognizer() ?: return@runOnMain
            escuchando = true
            actualizarDiagnostico {
                it.copy(
                    listoParaHablar = false, vozDetectada = false,
                    nivelMicrofono = 0f, textoParcial = null,
                    ultimoErrorCodigo = null, ultimoErrorEs = null,
                )
            }
            programarWatchdog()
            setState(State.ESCUCHANDO)
            try {
                rec.startListening(crearIntentReconocimiento())
            } catch (e: SecurityException) {
                escuchando = false
                emitirError(
                    SpeechError(
                        codigo = SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
                        mensajeEs = "Micrófono no permitido. Puedes seguir usando la app " +
                            "a mano o permitir el micrófono en ajustes.",
                        reintentable = false,
                        esPermiso = true,
                    )
                )
            } catch (e: RuntimeException) {
                escuchando = false
                recognizerRoto = true
                emitirError(errorGenerico())
            }
        }
    }

    /**
     * Si el motor no avisa de listo/voz/resultado en 9 s, no quedarse en
     * «Escuchando…» para siempre (bug v0.7): cancelar, recrear y avisar
     * con error visible + alternativa manual/dictado del sistema.
     */
    private fun programarWatchdog() {
        cancelarWatchdog()
        val tarea = Runnable {
            if (!escuchando || destruido) return@Runnable
            escuchando = false
            recognizerRoto = true
            recognizer?.cancel()
            emitirError(
                SpeechError(
                    codigo = SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                    mensajeEs = "El micrófono no ha dado señal en 9 segundos. " +
                        "Prueba «Dictado del sistema» o escribe el comando abajo.",
                    reintentable = true,
                )
            )
        }
        watchdog = tarea
        mainHandler.postDelayed(tarea, 9_000L)
    }

    private fun cancelarWatchdog() {
        watchdog?.let { mainHandler.removeCallbacks(it) }
        watchdog = null
    }

    /** Entrada manual: mismo pipeline copiloto que la voz, sin navegar. */
    fun submitText(texto: String) {
        val limpio = texto.trim()
        if (limpio.isEmpty() || destruido) return
        runOnMain {
            cancelListening()
            actualizarDiagnostico { it.copy(textoFinal = limpio, textoParcial = null) }
            setState(State.PROCESANDO)
            val outcome = enrutar(listOf(limpio), null)
            setState(State.INACTIVO)
            listener.onFinalResult(outcome)
        }
    }

    /** Intent de dictado del sistema (fallback RecognizerIntent). */
    fun crearIntentDictadoSistema(): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag())
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, config.maxResultados)
            putExtra(RecognizerIntent.EXTRA_PROMPT, if (language() == VoiceLanguage.EN) "Say a command for your R3" else "Di un comando para tu R3")
        }

    /** Termina la escucha y procesa lo oído hasta ahora, si hay algo. */
    fun stopListening() {
        runOnMain {
            if (!escuchando) return@runOnMain
            setState(State.PROCESANDO)
            recognizer?.stopListening()
        }
    }

    /** Cancela la escucha sin entregar resultado. */
    fun cancelListening() {
        runOnMain {
            if (!escuchando) return@runOnMain
            escuchando = false
            cancelarWatchdog()
            recognizer?.cancel()
            setState(State.INACTIVO)
        }
    }

    fun isListening(): Boolean = escuchando

    private fun obtenerRecognizer(): SpeechRecognizer? {
        if (recognizerRoto) {
            recognizer?.destroy()
            recognizer = null
            recognizerRoto = false
        }
        recognizer?.let { return it }
        val creado = try {
            if (config.preferirOffline &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
            ) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
            } else {
                SpeechRecognizer.createSpeechRecognizer(appContext)
            }
        } catch (e: RuntimeException) {
            null
        }
        if (creado == null) {
            setState(State.NO_DISPONIBLE)
            emitirError(
                SpeechError(
                    codigo = SpeechRecognizer.ERROR_CLIENT,
                    mensajeEs = "No he podido iniciar el reconocimiento de voz. " +
                        "Puedes usar la app a mano.",
                    reintentable = true,
                )
            )
            return null
        }
        actualizarDiagnostico {
            it.copy(
                motor = if (config.preferirOffline) "en el dispositivo (offline)"
                else "del sistema (Google/servicio de voz)",
            )
        }
        creado.setRecognitionListener(recognitionListener)
        recognizer = creado
        return creado
    }

    private fun crearIntentReconocimiento(): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag())
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, config.maxResultados)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, config.preferirOffline)
            putExtra(
                RecognizerIntent.EXTRA_CALLING_PACKAGE,
                appContext.packageName,
            )
            // Margen para pensar a mitad de comando; algunos motores lo ignoran.
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                1_500L,
            )
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                1_200L,
            )
        }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            actualizarDiagnostico { it.copy(listoParaHablar = true) }
            if (escuchando) setState(State.ESCUCHANDO)
        }

        override fun onBeginningOfSpeech() {
            actualizarDiagnostico { it.copy(vozDetectada = true, listoParaHablar = true) }
        }

        override fun onRmsChanged(rmsdB: Float) {
            // rmsdB típico -2..10; normalizar a 0..1 para la UI.
            val nivel = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            actualizarDiagnostico {
                it.copy(nivelMicrofono = nivel, vozDetectada = it.vozDetectada || nivel > 0.25f)
            }
            listener.onRmsChanged(nivel)
        }

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            if (escuchando) setState(State.PROCESANDO)
        }

        override fun onError(error: Int) {
            escuchando = false
            cancelarWatchdog()
            // Recrear siempre tras error: un reconocedor reutilizado puede
            // quedarse ocupado/mudo entre sesiones (bug v0.7).
            recognizerRoto = true
            emitirError(traducirError(error))
        }

        override fun onResults(results: Bundle?) {
            escuchando = false
            cancelarWatchdog()
            val textos = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.filter { it.isNotBlank() }
                .orEmpty()
            val confianzas = results
                ?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
            if (textos.isEmpty()) {
                emitirError(
                    SpeechError(
                        codigo = SpeechRecognizer.ERROR_NO_MATCH,
                        mensajeEs = "No te he entendido. Toca el micrófono e inténtalo " +
                            "de nuevo, por ejemplo: «más duro».",
                        reintentable = true,
                    )
                )
                return
            }
            actualizarDiagnostico {
                it.copy(textoFinal = textos.first(), textoParcial = null)
            }
            recognizerRoto = true
            setState(State.PROCESANDO)
            val outcome = enrutar(textos, confianzas)
            setState(State.INACTIVO)
            // No se habla aquí: la capa de aplicación conoce el resultado
            // real (aplicado/confirmación/error) y habla una sola frase
            // de copiloto. Hablar también aquí duplicaba la respuesta.
            listener.onFinalResult(outcome)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val texto = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull { it.isNotBlank() }
            if (texto != null) {
                actualizarDiagnostico {
                    it.copy(textoParcial = texto, vozDetectada = true)
                }
                listener.onPartialResult(texto)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    /**
     * Enruta el texto final a los parsers existentes.
     *
     * Orden: primero lo que se espera (confirmación/desambiguación
     * pendiente); si no, parámetros, y solo si el parser de parámetros no
     * entiende nada se prueba el de coches. Las hipótesis alternativas del
     * ASR solo se usan si la principal no produce nada útil, para no pisar
     * lo que el motor creyó más probable.
     */
    private fun enrutar(textos: List<String>, confianzas: FloatArray?): SpeechOutcome {
        fun confianzaDe(indice: Int): Double? =
            confianzas?.getOrNull(indice)?.takeIf { it >= 0f }?.toDouble()

        val principal = textos.first()
        val confianzaPrincipal = confianzaDe(0)

        when (val esperado = expectation) {
            is Expectation.Confirmacion -> {
                clearExpectation()
                return SpeechOutcome.Confirmacion(
                    respuesta = ParameterVoiceParser.parseConfirmation(principal, language()),
                    textoEscuchado = principal,
                    confianza = confianzaPrincipal,
                )
            }
            is Expectation.OpcionesParametro -> {
                clearExpectation()
                return SpeechOutcome.OpcionParametro(
                    opcion = ParameterVoiceParser.resolverOpcion(if (language() == VoiceLanguage.EN) EnglishVoice.toSpanish(principal) else principal, esperado.opciones),
                    textoEscuchado = principal,
                    confianza = confianzaPrincipal,
                )
            }
            is Expectation.Coches -> {
                clearExpectation()
                return SpeechOutcome.CocheDesambiguado(
                    coche = CarVoiceResolver.resolveDisambiguationAnswer(
                        principal, esperado.opciones, language = language(),
                    ),
                    textoEscuchado = principal,
                    confianza = confianzaPrincipal,
                )
            }
            Expectation.Ninguna -> Unit
        }

        val catalogo = carCatalogProvider()
        var ultimoNoEntendido: SpeechOutcome.Parametros? = null
        for ((indice, texto) in textos.withIndex()) {
            val confianza = confianzaDe(indice)
            // Sin puntuación del motor no se fuerza confirmación por ASR dudoso.
            // Copiloto por síntomas (B7-7): «se me va al final de las
            // curvas» no es un comando de parámetro ni un coche. Si casa
            // un síntoma manda el consejo; el feedback suelto («funcionó»)
            // solo se recoge si no hay síntoma nuevo en la misma frase.
            // Copiloto natural (B10): extrae la intención de conducción
            // de habla larga con ruido (una receta y, en medio, un
            // síntoma), con memoria de lo que ya no funcionó.
            NaturalCopilot.understand(texto, symptomHistoryProvider(), language())
                ?.let { entendido ->
                    entendido.advice?.let { consejo ->
                        return SpeechOutcome.Sintoma(
                            consejo, texto, confianza, entendido.feedback,
                        )
                    }
                    entendido.feedback?.let { feedback ->
                        return SpeechOutcome.Feedback(feedback, texto, confianza)
                    }
                }
            val contexto = parseContextProvider().copy(
                confianzaAsr = confianza ?: 1.0,
            )
            var resultadoParametros = ParameterVoiceParser.parse(texto, contexto, language())
            if (resultadoParametros is ParameterVoiceResult.NoEntendido) {
                // Comando enterrado entre ruido: prueba los tramos de
                // conducción extraídos de la frase larga (B10).
                for (tramo in NaturalCopilot.drivingSegments(if (language() == VoiceLanguage.EN) EnglishVoice.toSpanish(texto) else texto)) {
                    val parcial = ParameterVoiceParser.parse(tramo, contexto)
                    if (parcial !is ParameterVoiceResult.NoEntendido) {
                        resultadoParametros = parcial
                        break
                    }
                }
            }
            if (resultadoParametros !is ParameterVoiceResult.NoEntendido) {
                return SpeechOutcome.Parametros(resultadoParametros, texto, confianza)
            }
            if (catalogo.isNotEmpty()) {
                val resultadoCoche = CarVoiceResolver.resolve(
                    texto, catalogo, gameContextProvider(), language(),
                )
                if (resultadoCoche !is CarVoiceResult.NotFound) {
                    return SpeechOutcome.Coche(resultadoCoche, texto, confianza)
                }
            }
            if (ultimoNoEntendido == null) {
                ultimoNoEntendido =
                    SpeechOutcome.Parametros(resultadoParametros, texto, confianza)
            }
        }
        return ultimoNoEntendido
            ?: SpeechOutcome.Parametros(
                ParameterVoiceResult.NoEntendido(), principal, confianzaPrincipal
            )
    }

    // ------------------------------------------------------------ TTS

    /** Lee un texto en español de España (confirmaciones, preguntas). */
    fun speak(textoOriginal: String, forzar: Boolean = false) {
        val texto = localize(textoOriginal)
        // El ajuste «Respuestas habladas» manda, salvo en modo llamada:
        // ahí Alberto pidió explícitamente escuchar y responder por voz.
        if (texto.isBlank() || destruido || (!config.hablarRespuestas && !forzar)) return
        runOnMain {
            if (escuchando) {
                // En llamada (forzar) el micro se pausa para hablar;
                // nunca dejar la frase sin decir ni la llamada muda.
                if (!forzar) return@runOnMain
                cancelListening()
            }
            val motor = obtenerTts()
            if (motor == null || ttsFallo) {
                // Sin TTS no habrá onDone: avisar ya para que la
                // llamada reabra el micrófono (bug v0.9).
                listener.onSpeechFinished()
                return@runOnMain
            }
            if (!ttsListo) {
                ttsPendientes.addLast(texto)
                return@runOnMain
            }
            decir(motor, texto)
        }
    }

    fun stopSpeaking() {
        runOnMain {
            ttsPendientes.clear()
            tts?.stop()
            if (state == State.HABLANDO) setState(State.INACTIVO)
        }
    }

    fun isSpeaking(): Boolean = tts?.isSpeaking == true

    private fun obtenerTts(): TextToSpeech? {
        tts?.let { return it }
        var creado: TextToSpeech? = null
        creado = TextToSpeech(appContext) { status ->
            runOnMain {
                val motor = creado
                if (status != TextToSpeech.SUCCESS || motor == null) {
                    ttsFallo = true
                    ttsPendientes.clear()
                    emitirError(
                        SpeechError(
                            codigo = status,
                            mensajeEs = "No puedo responder por voz en este móvil; " +
                                "te lo muestro en pantalla.",
                            reintentable = false,
                        )
                    )
                    return@runOnMain
                }
                when (motor.setLanguage(locale())) {
                    TextToSpeech.LANG_MISSING_DATA,
                    TextToSpeech.LANG_NOT_SUPPORTED -> {
                        ttsFallo = true
                        ttsPendientes.clear()
                        emitirError(
                            SpeechError(
                                codigo = TextToSpeech.LANG_NOT_SUPPORTED,
                                mensajeEs = "Falta la voz en el idioma elegido en este móvil; " +
                                    "te respondo en pantalla.",
                                reintentable = false,
                            )
                        )
                    }
                    else -> {
                        motor.setSpeechRate(1.0f)
                        motor.setOnUtteranceProgressListener(utteranceListener)
                        ttsListo = true
                        while (ttsPendientes.isNotEmpty()) {
                            decir(motor, ttsPendientes.removeFirst())
                        }
                    }
                }
            }
        }
        tts = creado
        return creado
    }

    private fun decir(motor: TextToSpeech, texto: String) {
        motor.setLanguage(locale())
        val id = "mozarr3-${utteranceSeq++}"
        val resultado = motor.speak(texto, TextToSpeech.QUEUE_ADD, null, id)
        if (resultado == TextToSpeech.SUCCESS) {
            setState(State.HABLANDO)
        } else {
            // No habrá onDone: que la llamada reabra el micro (B10).
            listener.onSpeechFinished()
        }
    }

    private val utteranceListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            runOnMain { if (!escuchando) setState(State.HABLANDO) }
        }

        override fun onDone(utteranceId: String?) {
            runOnMain {
                if (state == State.HABLANDO && tts?.isSpeaking != true) {
                    setState(State.INACTIVO)
                    listener.onSpeechFinished()
                }
            }
        }

        @Deprecated("Sustituido por onError(String, Int)")
        override fun onError(utteranceId: String?) {
            runOnMain {
                if (state == State.HABLANDO) {
                    setState(State.INACTIVO)
                    listener.onSpeechFinished()
                }
            }
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            runOnMain {
                if (state == State.HABLANDO) {
                    setState(State.INACTIVO)
                    listener.onSpeechFinished()
                }
            }
        }
    }

    // ------------------------------------------------------------ errores

    private fun traducirError(codigo: Int): SpeechError = when (codigo) {
        SpeechRecognizer.ERROR_AUDIO -> SpeechError(
            codigo,
            "Ha fallado el micrófono. Revisa que ninguna otra app lo esté usando " +
                "e inténtalo de nuevo.",
            reintentable = true,
        )
        SpeechRecognizer.ERROR_CLIENT -> SpeechError(
            codigo,
            "Algo ha fallado al escuchar. Inténtalo de nuevo.",
            reintentable = true,
        )
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SpeechError(
            codigo,
            "Micrófono no permitido. Puedes seguir usando la app a mano o " +
                "permitir el micrófono en ajustes.",
            reintentable = false,
            esPermiso = true,
        )
        SpeechRecognizer.ERROR_NETWORK -> SpeechError(
            codigo,
            "Sin conexión para reconocer la voz. Revisa internet o inténtalo " +
                "de nuevo; también puedes usar la app a mano.",
            reintentable = true,
        )
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> SpeechError(
            codigo,
            "La conexión ha tardado demasiado reconociendo la voz. Inténtalo de nuevo.",
            reintentable = true,
        )
        SpeechRecognizer.ERROR_NO_MATCH -> SpeechError(
            codigo,
            "No te he entendido. Toca el micrófono e inténtalo de nuevo, " +
                "por ejemplo: «más duro».",
            reintentable = true,
        )
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> SpeechError(
            codigo,
            "El reconocimiento de voz está ocupado. Espera un momento e inténtalo de nuevo.",
            reintentable = true,
        )
        SpeechRecognizer.ERROR_SERVER,
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> SpeechError(
            codigo,
            "El servicio de voz ha fallado. Inténtalo de nuevo en un momento.",
            reintentable = true,
        )
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> SpeechError(
            codigo,
            "No he oído nada. Toca el micrófono y di el comando, " +
                "por ejemplo: «fricción al quince».",
            reintentable = true,
        )
        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> SpeechError(
            codigo,
            "Demasiados intentos seguidos. Espera un momento e inténtalo de nuevo.",
            reintentable = true,
        )
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> SpeechError(
            codigo,
            "Este móvil no reconoce voz en español de España. Puedes usar la app a mano.",
            reintentable = false,
        )
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> SpeechError(
            codigo,
            "La voz en español no está descargada en este móvil. Descárgala en " +
                "los ajustes de reconocimiento de voz o usa la app a mano.",
            reintentable = false,
        )
        else -> errorGenerico(codigo)
    }

    private fun errorGenerico(codigo: Int = SpeechRecognizer.ERROR_CLIENT): SpeechError =
        SpeechError(
            codigo,
            "Algo ha fallado con la voz. No he cambiado nada; inténtalo de nuevo " +
                "o usa la app a mano.",
            reintentable = true,
        )

    private fun emitirError(errorOriginal: SpeechError) {
        val error = errorOriginal.copy(mensajeEs = localize(errorOriginal.mensajeEs))
        actualizarDiagnostico {
            it.copy(ultimoErrorCodigo = error.codigo, ultimoErrorEs = error.mensajeEs)
        }
        setState(if (error.esPermiso) State.INACTIVO else State.ERROR)
        listener.onError(error)
        if (!error.esPermiso && !modoLlamada) {
            speak(
                if (error.codigo == SpeechRecognizer.ERROR_NO_MATCH ||
                    error.codigo == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                ) {
                    CopilotPhrases.notUnderstood(varianteVoz++, language())
                } else {
                    error.mensajeEs
                },
            )
        }
    }

    // ------------------------------------------------------------ ciclo de vida

    /** Libera reconocedor y TTS. Llamar desde `onDestroy` de la Activity. */
    fun destroy() {
        runOnMain {
            destruido = true
            cancelarWatchdog()
            escuchando = false
            pendienteTrasPermiso = false
            recognizer?.cancel()
            recognizer?.destroy()
            recognizer = null
            ttsPendientes.clear()
            tts?.stop()
            tts?.shutdown()
            tts = null
            ttsListo = false
            setState(State.INACTIVO)
        }
    }

    private fun setState(nuevo: State) {
        if (state == nuevo) return
        state = nuevo
        listener.onStateChanged(nuevo)
    }

    private fun runOnMain(bloque: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) bloque()
        else mainHandler.post(bloque)
    }
}
