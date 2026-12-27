package com.alberto.mozar3.voice

import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Parser determinista de voz en español para parámetros del Moza R3.
 *
 * No escribe en el hardware: convierte texto ASR en acciones validadas o en
 * una pregunta/rechazo explícito. Principios (gramática 08 y ola 3):
 * nunca adivinar, fuera de rango no se capa en silencio, confirmación previa
 * proporcional al riesgo y prohibidos por voz rechazados siempre.
 *
 * B7-4 (copiloto): se aceptan muletillas («oye», «porfa», «venga», «a ver»),
 * correcciones («no, mejor…», «perdón, el otro» con opción anterior conocida),
 * matices («un pelín», «bastante», «a tope» con confirmación si el salto es
 * grande o desconocido), «déjalo como estaba» = deshacer y «¿cómo lo llevo?»
 * = consultar. Nada de eso afloja la seguridad: un prohibido dicho antes de
 * corregirse sigue rechazado, lo ambiguo pregunta y una confirmación con
 * contenido extra o con sí+no a la vez no confirma nada.
 */

enum class VoiceUnit { PORCENTAJE, GRADOS, INDICE, NIVEL, ON_OFF, FORMA, COLOR, CELSIUS, SIN_UNIDAD }

enum class VoiceActionKind { FIJAR, RELATIVO, CONSULTAR, ACTIVAR, DESACTIVAR, RESTABLECER, FORMA }

enum class VoiceAvailability { CONFIRMADO, PROBABLE_PENDIENTE_VALIDAR, NO_DISPONIBLE, NO_APLICA, SOLO_LECTURA }

enum class VoiceGeneralCommand { DESHACER, GUARDAR, AYUDA, CANCELAR, MAS_DURO, MAS_BLANDO }

enum class VoiceConfirmationAnswer { SI, NO, CANCELAR, NO_ENTENDIDO }

data class VoiceParameterDef(
    val id: String,
    val nombreCanonico: String,
    val sinonimos: List<String>,
    val unidad: VoiceUnit,
    val min: Double,
    val max: Double,
    val pasoPoco: Double,
    val pasoNormal: Double,
    val pasoMucho: Double,
    val disponibilidad: VoiceAvailability = VoiceAvailability.CONFIRMADO,
    val esOnOff: Boolean = false,
    val esForma: Boolean = false,
    val confirmarSiempre: Boolean = false
)

data class VoiceAction(
    val parametroId: String,
    val nombreCanonico: String,
    val tipo: VoiceActionKind,
    val valorObjetivo: Double? = null,
    val delta: Double? = null,
    val valorTexto: String? = null,
    val unidad: VoiceUnit,
    val valorActual: Double? = null,
    val disponibilidad: VoiceAvailability = VoiceAvailability.CONFIRMADO
)

data class VoiceOption(
    val etiqueta: String,
    val parametroId: String? = null,
    val accion: VoiceAction? = null
)

data class VoiceParseContext(
    val valoresActuales: Map<String, Double> = emptyMap(),
    val conectadoBle: Boolean = true,
    val confianzaAsr: Double = 1.0,
    val ultimoParametroId: String? = null,
    val mapeoGravesMediosAgudosConfirmado: Boolean = false,
    /** Activar solo tras validar en hardware los IDs LED del aro ESX. */
    val ledEsxValidado: Boolean = false,
    /** Activar solo tras validar interpolación/ganancias main. */
    val mainProbableValidado: Boolean = false,
    /** Activar solo tras resolver por lectura el conflicto 0 vs 20-100. */
    val fuerzaLimiteSuaveValidada: Boolean = false,
    val confirmacionPreviaAceptada: Boolean = false
)

sealed interface ParameterVoiceResult {
    val mensaje: String

    /** Acciones listas para aplicar y verificar por lectura. */
    data class ListoParaAplicar(
        val acciones: List<VoiceAction>,
        override val mensaje: String,
        /** El llamador debe leer el valor actual y revalidar el salto antes de escribir. */
        val verificarSaltoAntesDeAplicar: Boolean = false
    ) : ParameterVoiceResult

    data class NecesitaConfirmacion(
        val acciones: List<VoiceAction>,
        val pregunta: String,
        val motivo: String,
        override val mensaje: String = pregunta
    ) : ParameterVoiceResult

    data class Ambiguo(
        val pregunta: String,
        val opciones: List<VoiceOption>,
        val accionesValidas: List<VoiceAction> = emptyList(),
        override val mensaje: String = pregunta
    ) : ParameterVoiceResult

    /** No se ha capado nada: [accionOfrecida] solo se aplica si el usuario acepta el extremo. */
    data class FueraDeRango(
        val parametroId: String,
        val nombreCanonico: String,
        val valorPedido: Double,
        val min: Double,
        val max: Double,
        val unidad: VoiceUnit,
        val accionOfrecida: VoiceAction,
        val accionesValidas: List<VoiceAction> = emptyList(),
        override val mensaje: String
    ) : ParameterVoiceResult

    data class Consulta(
        val acciones: List<VoiceAction>,
        override val mensaje: String
    ) : ParameterVoiceResult

    data class PendienteSinBle(
        val acciones: List<VoiceAction>,
        override val mensaje: String =
            "No estoy conectado al volante; dejo el cambio pendiente y no lo doy por aplicado."
    ) : ParameterVoiceResult

    data class NoDisponible(
        val parametroId: String?,
        val accionesValidas: List<VoiceAction> = emptyList(),
        override val mensaje: String
    ) : ParameterVoiceResult

    data class Rechazado(
        val motivo: String,
        override val mensaje: String
    ) : ParameterVoiceResult

    data class NoEntendido(
        override val mensaje: String =
            "No he entendido qué ajuste quieres cambiar. Puedes decir, por ejemplo, " +
                "«fricción al quince» o «giro a quinientos cuarenta grados»."
    ) : ParameterVoiceResult

    /** Comandos que resuelve otra capa (perfiles/deshacer/guardar), reconocidos sin fingirlos. */
    data class ComandoGeneral(
        val comando: VoiceGeneralCommand,
        override val mensaje: String
    ) : ParameterVoiceResult
}

object ParameterVoiceParser {

    private const val UMBRAL_CONFIANZA_BAJA = 0.35
    private const val UMBRAL_CONFIRMAR_ASR = 0.60

    // ------------------------------------------------------------------ API

    fun parse(texto: String, contexto: VoiceParseContext = VoiceParseContext(), language: VoiceLanguage = VoiceLanguage.ES): ParameterVoiceResult {
        if (language == VoiceLanguage.EN) return parse(EnglishVoice.toSpanish(texto), contexto)
        val tokensCrudos = tokenizar(texto)
        if (tokensCrudos.isEmpty()) return ParameterVoiceResult.NoEntendido()

        // Prohibidos sobre la frase entera, antes de muletillas/correcciones:
        // «calibra…, no, mejor la fricción» sigue rechazado (no se aplica
        // ni lo corregido sin que lo repita limpio).
        prohibido(tokensCrudos)?.let { return it }

        val sinMuletillas = quitarMuletillas(tokensCrudos)
        if (sinMuletillas.isEmpty()) return ParameterVoiceResult.NoEntendido()

        // Confirmación corta sin nada pendiente en esta capa: no confirma
        // nada a ciegas («dale», «venga», «claro» incluidos).
        if (sinMuletillas.all {
                it in setOf(
                    "si", "vale", "hazlo", "confirmo", "ok", "dale", "venga",
                    "claro", "perfecto", "exacto", "eso", "hecho", "adelante",
                    "correcto", "bueno", "que", "es", "de", "acuerdo", "vamos"
                )
            } && (sinMuletillas.any { it !in setOf("que", "es", "de", "acuerdo") } ||
                contieneSecuencia(sinMuletillas, listOf("de", "acuerdo")))
        ) {
            return ParameterVoiceResult.NoEntendido("¿Qué confirmo? No hay ningún cambio esperando confirmación.")
        }
        if (sinMuletillas.all {
                it in setOf("cancela", "cancelar", "dejalo", "olvidalo", "anula", "eso", "esto")
            } && sinMuletillas.any { it in setOf("cancela", "cancelar", "olvidalo", "anula") }
        ) {
            return ParameterVoiceResult.ComandoGeneral(VoiceGeneralCommand.CANCELAR, "Cancelado. Sin cambios.")
        }

        val correccion = aplicarCorreccion(sinMuletillas)
        if (correccion.incompleta) {
            return ParameterVoiceResult.Ambiguo(
                pregunta = "¿Mejor qué? Termíname la corrección, por ejemplo «no, mejor la fricción al veinte».",
                opciones = emptyList()
            )
        }
        val tokens = correccion.tokens
        if (tokens.isEmpty()) return ParameterVoiceResult.NoEntendido()
        // «Perdón, el otro» sin lista de opciones en esta capa: preguntar,
        // nunca elegir el otro a ciegas (con anterior conocido lo resuelve
        // resolverOpcion / CarVoiceResolver.resolveDisambiguationAnswer).
        if (tokens.all { it in setOf("otro", "otra", "ese", "esa") }) {
            return ParameterVoiceResult.Ambiguo(
                pregunta = "¿El otro cuál? Dime el nombre o el número de la opción.",
                opciones = emptyList()
            )
        }

        consultaGeneral(tokens, contexto)?.let { return it }

        comandoGeneral(tokens)?.let { return it }

        val segmentos = dividirSegmentos(tokens)
        if (segmentos.size > 3) {
            return ParameterVoiceResult.Ambiguo(
                pregunta = "Son demasiados ajustes en una frase. Dímelos por partes, máximo tres.",
                opciones = emptyList()
            )
        }

        val acciones = mutableListOf<VoiceAction>()
        for (segmento in segmentos) {
            when (val r = interpretarSegmento(segmento, contexto)) {
                is SegmentoOk -> acciones += r.acciones
                is SegmentoProblema -> return adjuntarValidas(r.resultado, acciones.toList())
            }
        }
        if (acciones.isEmpty()) return ParameterVoiceResult.NoEntendido()
        return validarAcciones(acciones, contexto)
    }

    /** Revalidación pública: útil tras elegir una opción o leer valores actuales por BLE. */
    fun validarAcciones(
        acciones: List<VoiceAction>,
        contexto: VoiceParseContext = VoiceParseContext()
    ): ParameterVoiceResult {
        if (acciones.isEmpty()) return ParameterVoiceResult.NoEntendido()

        for (accion in acciones) {
            val def = definicion(accion.parametroId)
            when (accion.disponibilidad) {
                VoiceAvailability.NO_DISPONIBLE, VoiceAvailability.PROBABLE_PENDIENTE_VALIDAR ->
                    return ParameterVoiceResult.NoDisponible(
                        parametroId = accion.parametroId,
                        accionesValidas = acciones.filter { it != accion },
                        mensaje = mensajeNoDisponible(accion.nombreCanonico)
                    )
                VoiceAvailability.NO_APLICA ->
                    return ParameterVoiceResult.Rechazado(
                        motivo = "no_aplica",
                        mensaje = "Tu equipo no tiene eso: ${accion.nombreCanonico.lowercase()} no aplica a tu R3, aro ESX y pedales SR-P Lite."
                    )
                else -> Unit
            }

            val objetivo = accion.valorObjetivo
            if (def != null && objetivo != null && accion.tipo != VoiceActionKind.CONSULTAR &&
                (objetivo < def.min || objetivo > def.max)
            ) {
                val extremo = objetivo.coerceIn(def.min, def.max)
                val ofrecida = accion.copy(
                    valorObjetivo = extremo,
                    delta = accion.valorActual?.let { extremo - it }
                )
                return ParameterVoiceResult.FueraDeRango(
                    parametroId = def.id,
                    nombreCanonico = def.nombreCanonico,
                    valorPedido = objetivo,
                    min = def.min,
                    max = def.max,
                    unidad = def.unidad,
                    accionOfrecida = ofrecida,
                    accionesValidas = acciones.filter { it != accion },
                    mensaje = "${def.nombreCanonico} va de ${fmt(def.min)} a ${fmt(def.max)}${sufijoUnidad(def.unidad)}. " +
                        "No lo aplico así; ¿lo dejo en ${fmt(extremo)}${sufijoUnidad(def.unidad)}?"
                )
            }
        }

        val soloConsultas = acciones.all { it.tipo == VoiceActionKind.CONSULTAR }
        if (!contexto.conectadoBle) {
            return ParameterVoiceResult.PendienteSinBle(acciones)
        }
        if (soloConsultas) {
            return ParameterVoiceResult.Consulta(acciones, resumen(acciones))
        }

        if (contexto.confianzaAsr < UMBRAL_CONFIANZA_BAJA) {
            return ParameterVoiceResult.NoEntendido(
                "No te he oído con suficiente claridad y no aplico nada. Repítemelo, por favor."
            )
        }

        val motivos = mutableListOf<String>()
        var verificarSalto = false
        for (accion in acciones) {
            val def = definicion(accion.parametroId) ?: continue
            if (def.confirmarSiempre) motivos += "${def.nombreCanonico.lowercase()} siempre se confirma"
            if (accion.tipo == VoiceActionKind.DESACTIVAR &&
                accion.parametroId in setOf("proteccion_manos", "ffb_desactivado")
            ) motivos += "desactivar ${def.nombreCanonico.lowercase()} es un cambio de seguridad"
            if (accion.parametroId == "ffb_desactivado" && accion.valorObjetivo == 1.0) {
                motivos += "desactivar la fuerza siempre se confirma"
            }
            val objetivo = accion.valorObjetivo
            val actual = accion.valorActual
            val salto = when {
                objetivo != null && actual != null -> objetivo - actual
                accion.delta != null -> accion.delta
                else -> null
            }
            if (accion.parametroId in setOf("ffb_juego", "par_maximo")) {
                if (objetivo == 100.0) motivos += "dejar ${def.nombreCanonico.lowercase()} al máximo"
                if (salto != null && salto > 20.0) motivos += "subida de más de 20 puntos"
                if (salto == null && objetivo != null && objetivo > 20.0) verificarSalto = true
            }
            if (def.unidad == VoiceUnit.GRADOS) {
                if (salto != null && abs(salto) > 180.0) motivos += "cambio de giro de más de 180 grados"
                if (salto == null && accion.tipo != VoiceActionKind.CONSULTAR) verificarSalto = true
                if (objetivo != null && objetivo > 900.0) {
                    motivos += "giro por encima de 900 grados, fuera de lo validado en perfiles"
                }
            }
            if (accion.parametroId == "velocidad_maxima" && objetivo != null && objetivo > 100.0) {
                motivos += "velocidad por encima de los presets oficiales del R3"
            }
            if (accion.parametroId.startsWith("eq_banda_") && objetivo != null && objetivo > 200.0) {
                motivos += "banda del ecualizador por encima de los presets oficiales"
            }
            if (accion.valorTexto == "mitad_confirmar") motivos += "confirmar el número resultante de «a la mitad»"
            // «A tope» / «al máximo» / «al mínimo»: confirmación si el salto
            // es grande (más de la mitad del rango o más de 20 puntos en %)
            // o si aún no se conoce el valor actual y podría serlo.
            if (accion.valorTexto in setOf("tope_confirmar", "minimo_confirmar")) {
                val rango = def.max - def.min
                val grande = salto == null || abs(salto) > rango / 2 ||
                    (def.unidad == VoiceUnit.PORCENTAJE && abs(salto) > 20.0)
                if (grande) {
                    motivos += if (accion.valorTexto == "tope_confirmar") {
                        "dejar ${def.nombreCanonico.lowercase()} a tope es un cambio grande"
                    } else {
                        "dejar ${def.nombreCanonico.lowercase()} al mínimo es un cambio grande"
                    }
                }
            }
        }
        if (contexto.confianzaAsr < UMBRAL_CONFIRMAR_ASR) {
            motivos += "no estoy seguro de haberte oído bien"
        }

        val limpias = acciones.map {
            if (it.valorTexto in setOf("mitad_confirmar", "tope_confirmar", "minimo_confirmar")) {
                it.copy(valorTexto = null)
            } else {
                it
            }
        }
        if (motivos.isNotEmpty() && !contexto.confirmacionPreviaAceptada) {
            val pregunta = "¿Seguro? ${resumen(limpias)}. Di sí o no."
            return ParameterVoiceResult.NecesitaConfirmacion(
                acciones = limpias,
                pregunta = pregunta,
                motivo = motivos.distinct().joinToString("; ")
            )
        }
        return ParameterVoiceResult.ListoParaAplicar(
            acciones = limpias,
            mensaje = resumen(limpias),
            verificarSaltoAntesDeAplicar = verificarSalto
        )
    }

    /**
     * Respuesta a un «¿seguro?». Cortas naturales: sí/vale/dale/venga/claro/
     * eso es/de acuerdo confirman; no/déjalo/para niegan; cancela/olvídalo
     * cancelan. Seguridad: un «sí» con contenido extra («vale, sube la
     * fricción») o con un «no» a la vez no confirma nada: repreguntar.
     * Un «no» con corrección («no, mejor el otro») niega lo pendiente y el
     * usuario repite la corrección ya sin nada que confirmar a ciegas.
     */
    fun parseConfirmation(texto: String, language: VoiceLanguage = VoiceLanguage.ES): VoiceConfirmationAnswer {
        if (language == VoiceLanguage.EN) return parseConfirmation(EnglishVoice.toSpanish(texto))
        val tokens = quitarMuletillas(tokenizar(texto))
        if (tokens.isEmpty()) return VoiceConfirmationAnswer.NO_ENTENDIDO
        if (tokens.any { it in setOf("cancela", "cancelar", "olvidalo", "anula", "anulalo") }) {
            return VoiceConfirmationAnswer.CANCELAR
        }
        val si = setOf(
            "si", "vale", "dale", "venga", "claro", "perfecto", "exacto",
            "eso", "hecho", "hazlo", "confirmo", "adelante", "ok",
            "correcto", "bueno", "vamos", "aplicalo", "aplica"
        )
        val no = setOf("no", "dejalo", "para", "alto", "nunca", "jamas")
        val haySi = tokens.any { it in si } ||
            contieneSecuencia(tokens, listOf("de", "acuerdo"))
        val hayNo = tokens.any { it in no } ||
            contieneSecuencia(tokens, listOf("ni", "hablar"))
        if (haySi && hayNo) return VoiceConfirmationAnswer.NO_ENTENDIDO
        if (hayNo) return VoiceConfirmationAnswer.NO
        if (!haySi) return VoiceConfirmationAnswer.NO_ENTENDIDO
        // Solo confirma si la frase es la confirmación y nada más
        // (muletillas y «que/es/de/acuerdo» de «claro que sí», «eso es»).
        val resto = tokens.filter { it !in si && it !in setOf("que", "es", "de", "acuerdo") }
        return if (resto.isEmpty()) VoiceConfirmationAnswer.SI
        else VoiceConfirmationAnswer.NO_ENTENDIDO
    }

    /**
     * Resuelve «el primero», «la segunda» o el discriminante («la natural»)
     * entre opciones. Acepta muletillas y correcciones («perdón, mejor la
     * segunda»). «El otro» solo se resuelve si se conoce la [opcionAnterior]
     * y quedan exactamente dos opciones; sin anterior devuelve null
     * (preguntar, nunca adivinar cuál es «el otro»).
     */
    fun resolverOpcion(
        texto: String,
        opciones: List<VoiceOption>,
        opcionAnterior: VoiceOption? = null
    ): VoiceOption? {
        if (opciones.isEmpty()) return null
        val correccion = aplicarCorreccion(quitarMuletillas(tokenizar(texto)))
        if (correccion.incompleta) return null
        val tokens = correccion.tokens
        val ordinales = mapOf(
            "primero" to 0, "primera" to 0, "segundo" to 1, "segunda" to 1,
            "tercero" to 2, "tercera" to 2, "cuarto" to 3, "cuarta" to 3,
            "quinto" to 4, "quinta" to 4, "sexto" to 5, "sexta" to 5,
            "uno" to 0, "dos" to 1, "tres" to 2, "cuatro" to 3,
            "cinco" to 4, "seis" to 5
        )
        tokens.firstNotNullOfOrNull { ordinales[it] }?.let { idx ->
            return opciones.getOrNull(idx)
        }
        val puntuadas = opciones.map { opcion ->
            val palabras = tokenizar(opcion.etiqueta).filter { it.length > 2 }
            opcion to palabras.count { it in tokens }
        }.filter { it.second > 0 }
        if (puntuadas.isNotEmpty()) {
            val mejor = puntuadas.maxByOrNull { it.second } ?: return null
            if (puntuadas.count { it.second == mejor.second } == 1) return mejor.first
            return null
        }
        if (tokens.any { it in setOf("otro", "otra") } &&
            opcionAnterior != null && opciones.size == 2 &&
            opcionAnterior in opciones
        ) {
            return opciones.first { it != opcionAnterior }
        }
        return null
    }

    fun confirmarPrevia(
        resultado: ParameterVoiceResult,
        conectadoBle: Boolean = true
    ): ParameterVoiceResult = when (resultado) {
        is ParameterVoiceResult.NecesitaConfirmacion ->
            if (!conectadoBle) ParameterVoiceResult.PendienteSinBle(resultado.acciones)
            else ParameterVoiceResult.ListoParaAplicar(resultado.acciones, resumen(resultado.acciones))
        else -> resultado
    }

    /** Solo tras un «sí» explícito al extremo ofrecido en un [ParameterVoiceResult.FueraDeRango]. */
    fun aceptarExtremo(
        resultado: ParameterVoiceResult.FueraDeRango,
        contexto: VoiceParseContext = VoiceParseContext()
    ): ParameterVoiceResult =
        validarAcciones(resultado.accionesValidas + resultado.accionOfrecida, contexto)

    fun normalizar(texto: String): String = tokenizar(texto).joinToString(" ")

    /** Número español suelto, para pruebas: «quinientos cuarenta» → 540. */
    fun parsearNumeroEspanol(texto: String, permitirAgrupado: Boolean = false): Double? {
        val tokens = tokenizar(texto)
        val parsed = parseNumeroEn(tokens, 0, permitirAgrupado) ?: return null
        return if (parsed.segundo == tokens.size) parsed.primero else null
    }

    fun definicion(id: String): VoiceParameterDef? = CATALOGO.firstOrNull { it.id == id }

    fun catalogo(): List<VoiceParameterDef> = CATALOGO

    // ------------------------------------------------------------- catálogo

    private fun pct(
        id: String, nombre: String, sinonimos: List<String>,
        min: Double = 0.0, max: Double = 100.0,
        poco: Double = 2.0, normal: Double = 5.0, mucho: Double = 10.0,
        disponibilidad: VoiceAvailability = VoiceAvailability.CONFIRMADO,
        confirmarSiempre: Boolean = false
    ) = VoiceParameterDef(id, nombre, sinonimos, VoiceUnit.PORCENTAJE, min, max, poco, normal, mucho, disponibilidad, confirmarSiempre = confirmarSiempre)

    private fun onOff(
        id: String, nombre: String, sinonimos: List<String>,
        disponibilidad: VoiceAvailability = VoiceAvailability.CONFIRMADO,
        confirmarSiempre: Boolean = false
    ) = VoiceParameterDef(id, nombre, sinonimos, VoiceUnit.ON_OFF, 0.0, 1.0, 1.0, 1.0, 1.0, disponibilidad, esOnOff = true, confirmarSiempre = confirmarSiempre)

    private fun forma(
        id: String, nombre: String, sinonimos: List<String>,
        disponibilidad: VoiceAvailability = VoiceAvailability.CONFIRMADO
    ) = VoiceParameterDef(id, nombre, sinonimos, VoiceUnit.FORMA, 0.0, 0.0, 0.0, 0.0, 0.0, disponibilidad, esForma = true)

    private val CATALOGO: List<VoiceParameterDef> = listOf(
        VoiceParameterDef(
            "angulo_limite", "Ángulo máximo de giro",
            listOf("angulo maximo de giro", "angulo maximo", "tope de giro", "grados de giro", "giro", "rotacion", "angulo", "lock"),
            VoiceUnit.GRADOS, 180.0, 1440.0, 30.0, 90.0, 180.0
        ),
        VoiceParameterDef(
            "angulo_juego", "Ángulo máximo del juego",
            listOf("angulo maximo del juego", "angulo del juego", "giro del juego"),
            VoiceUnit.GRADOS, 90.0, 1440.0, 30.0, 90.0, 180.0
        ),
        pct("ffb_juego", "Fuerza FFB del juego",
            listOf("fuerza ffb del juego", "fuerza ffb", "ffb del juego", "fuerza de retorno", "ffb", "fuerza")),
        pct("par_maximo", "Par máximo",
            listOf("par maximo", "fuerza maxima de base", "fuerza maxima", "par")),
        pct("inercia_natural", "Inercia natural", listOf("inercia natural"),
            min = 100.0, max = 500.0, poco = 10.0, normal = 50.0, mucho = 100.0),
        pct("inercia_mecanica", "Inercia mecánica", listOf("inercia mecanica"),
            min = 0.0, max = 500.0, poco = 10.0, normal = 50.0, mucho = 100.0),
        pct("amortiguacion", "Amortiguación mecánica",
            listOf("amortiguacion mecanica", "resistencia al giro", "amortiguacion")),
        pct("friccion", "Fricción mecánica",
            listOf("friccion mecanica", "rozamiento", "friccion")),
        pct("muelle_centrado", "Muelle de centrado",
            listOf("fuerza de centrado", "muelle de centrado", "centrado", "muelle")),
        pct("velocidad_maxima", "Velocidad máxima del volante",
            listOf("velocidad maxima del volante", "velocidad maxima", "velocidad de giro", "rapidez del volante"),
            min = 10.0, max = 200.0, poco = 5.0, normal = 10.0, mucho = 20.0),
        VoiceParameterDef(
            "filtro_ffb", "Filtro FFB del juego",
            listOf("filtro de fuerza", "filtro ffb"),
            VoiceUnit.INDICE, 26.0, 46.0, 1.0, 2.0, 5.0,
            VoiceAvailability.NO_DISPONIBLE
        ),
        VoiceParameterDef(
            "sensibilidad_carretera", "Sensibilidad de carretera",
            listOf("sensibilidad de carretera", "detalle de carretera"),
            VoiceUnit.INDICE, 0.0, 10.0, 1.0, 2.0, 3.0,
            VoiceAvailability.NO_DISPONIBLE
        ),
        pct("amortiguacion_velocidad", "Amortiguación por velocidad",
            listOf("amortiguacion por velocidad", "amortiguacion dinamica")),
        pct("limite_suave_fuerza", "Fuerza del límite suave",
            listOf("fuerza del limite suave", "fuerza del tope suave"),
            disponibilidad = VoiceAvailability.PROBABLE_PENDIENTE_VALIDAR),
        pct("limite_suave_rigidez", "Rigidez del límite suave",
            listOf("rigidez del limite suave", "rigidez del limite", "dureza del tope", "rigidez del tope"),
            min = 100.0, max = 500.0, poco = 10.0, normal = 50.0, mucho = 100.0),
        onOff("invertir_ffb", "Invertir FFB",
            listOf("invertir ffb", "fuerza invertida", "invertir fuerza"),
            confirmarSiempre = true),
        onOff("proteccion_manos", "Protección de manos fuera",
            listOf("proteccion de manos fuera", "proteccion de manos", "conduccion segura", "manos fuera", "proteccion"),
            confirmarSiempre = true),
        forma("curva_ffb", "Curva de fuerza",
            listOf("curva de fuerza", "curva ffb"),
            VoiceAvailability.NO_DISPONIBLE),
        onOff("ffb_desactivado", "Force feedback desactivado",
            listOf("desactivar ffb", "apagar ffb"),
            confirmarSiempre = true),
        VoiceParameterDef(
            "temperatura_motor", "Temperatura del motor",
            listOf("temperatura del motor", "temperatura de base", "estado de base", "temperatura"),
            VoiceUnit.CELSIUS, -50.0, 200.0, 0.0, 0.0, 0.0,
            VoiceAvailability.SOLO_LECTURA
        ),
        onOff("estado_led", "LED de estado",
            listOf("led de estado", "luz de base", "led estado")),
        pct("ffb_defecto", "FFB por defecto", listOf("fuerza por defecto", "ffb por defecto"),
            disponibilidad = VoiceAvailability.NO_DISPONIBLE),
        pct("interpolacion_ffb", "Interpolación FFB", listOf("interpolacion ffb", "interpolacion"),
            disponibilidad = VoiceAvailability.PROBABLE_PENDIENTE_VALIDAR),
        pct("ganancia_muelle", "Ganancia de muelle", listOf("ganancia de muelle", "ganancia de centrado"),
            disponibilidad = VoiceAvailability.PROBABLE_PENDIENTE_VALIDAR),
        pct("ganancia_amortiguacion", "Ganancia de amortiguación", listOf("ganancia de amortiguacion"),
            disponibilidad = VoiceAvailability.PROBABLE_PENDIENTE_VALIDAR),
        pct("ganancia_inercia", "Ganancia de inercia", listOf("ganancia de inercia"),
            disponibilidad = VoiceAvailability.PROBABLE_PENDIENTE_VALIDAR),
        pct("ganancia_friccion", "Ganancia de fricción", listOf("ganancia de friccion"),
            disponibilidad = VoiceAvailability.PROBABLE_PENDIENTE_VALIDAR),
        forma("curva_freno", "Curva del freno",
            listOf("curva del freno", "curva de freno", "respuesta del freno", "respuesta de freno")),
        forma("curva_acelerador", "Curva del acelerador",
            listOf("curva del acelerador", "curva de acelerador", "curva del gas", "curva de gas", "respuesta del acelerador")),
        onOff("corte_acelerador", "Corte de acelerador",
            listOf("corte de acelerador", "corte del acelerador", "corte de gas"),
            disponibilidad = VoiceAvailability.NO_DISPONIBLE),
        forma("zona_muerta_freno", "Zona muerta del freno",
            listOf("zona muerta del freno", "zona muerta de freno", "rango del freno", "rango de freno")),
        forma("zona_muerta_acelerador", "Zona muerta del acelerador",
            listOf("zona muerta del acelerador", "zona muerta de acelerador", "rango del acelerador", "rango de acelerador")),
        pct("salida_freno", "Salida del freno",
            listOf("cuanto freno estoy metiendo", "cuanto freno", "salida del freno", "salida de freno"),
            disponibilidad = VoiceAvailability.SOLO_LECTURA),
        pct("salida_acelerador", "Salida del acelerador",
            listOf("cuanto acelerador estoy metiendo", "cuanto gas estoy metiendo", "cuanto acelerador", "cuanto gas", "salida del acelerador"),
            disponibilidad = VoiceAvailability.SOLO_LECTURA),
        // Brillo por voz en % (0-100); el llamador mapea a la escala probable 0-15 del aro.
        pct("esx_led_brillo", "Brillo de los LED del aro",
            listOf("brillo de led de revoluciones", "brillo de led", "brillo del aro", "brillo led", "brillo"),
            poco = 7.0, normal = 13.0, mucho = 27.0,
            disponibilidad = VoiceAvailability.PROBABLE_PENDIENTE_VALIDAR),
        forma("esx_led_modo", "Modo de luz de cambio",
            listOf("modo de luz de cambio", "luz de cambio", "modo de led", "modo led"),
            VoiceAvailability.PROBABLE_PENDIENTE_VALIDAR),
        forma("esx_led_color", "Color de los LED de revoluciones",
            listOf("color de led de revoluciones", "color de led", "led de revoluciones", "color led"),
            VoiceAvailability.PROBABLE_PENDIENTE_VALIDAR),
        forma("esx_led_parpadeo", "Parpadeo al cambiar de marcha",
            listOf("parpadeo al cambiar de marcha", "parpadeo de led"),
            VoiceAvailability.NO_DISPONIBLE),
        pct("brillo_botones", "Brillo de los botones", listOf("brillo de botones", "brillo botones"),
            disponibilidad = VoiceAvailability.NO_DISPONIBLE),
        forma("dash_telemetria", "Pantalla y telemetría del dash",
            listOf("led de bandera", "telemetria led", "pantalla del dash", "dash", "banderas"),
            VoiceAvailability.NO_APLICA),
        forma("embrague", "Embrague", listOf("embrague"), VoiceAvailability.NO_APLICA),
        forma("mbooster", "Efectos mBooster", listOf("mbooster", "m booster"), VoiceAvailability.NO_APLICA)
    ) + (1..6).map { banda ->
        pct(
            "eq_banda_$banda", "Banda $banda del ecualizador",
            listOf("banda $banda del ecualizador", "banda $banda ecualizador"),
            min = 0.0, max = 260.0, poco = 5.0, normal = 10.0, mucho = 20.0
        )
    }

    /** Frases que casan con varios parámetros: preguntar, nunca elegir. */
    private val AMBIGUOS: Map<String, List<String>> = mapOf(
        "inercia" to listOf("inercia_natural", "inercia_mecanica"),
        "limite suave" to listOf("limite_suave_fuerza", "limite_suave_rigidez"),
        "tope suave" to listOf("limite_suave_fuerza", "limite_suave_rigidez"),
        "suavizado" to listOf("filtro_ffb", "interpolacion_ffb"),
        "filtro" to listOf("filtro_ffb", "interpolacion_ffb"),
        "ganancia" to listOf("ganancia_muelle", "ganancia_amortiguacion", "ganancia_inercia", "ganancia_friccion"),
        "ecualizador" to (1..6).map { "eq_banda_$it" },
        "eq" to (1..6).map { "eq_banda_$it" },
        "curva" to listOf("curva_freno", "curva_acelerador", "curva_ffb"),
        "zona muerta" to listOf("zona_muerta_freno", "zona_muerta_acelerador"),
        "led" to listOf("estado_led", "esx_led_brillo", "esx_led_modo")
    )

    // ------------------------------------------------------------ segmentos

    private sealed interface SegmentoResultado
    private data class SegmentoOk(val acciones: List<VoiceAction>) : SegmentoResultado
    private data class SegmentoProblema(val resultado: ParameterVoiceResult) : SegmentoResultado

    private fun interpretarSegmento(
        tokens: List<String>,
        contexto: VoiceParseContext
    ): SegmentoResultado {
        val texto = tokens.joinToString(" ")

        // Frases especiales antes que el emparejamiento genérico.
        if (texto.contains("quita fuerza") || texto.contains("sin fuerza") ||
            texto == "quita la fuerza" || texto.startsWith("quita fuerza")
        ) {
            val ffb = definicion("ffb_juego")!!
            val des = definicion("ffb_desactivado")!!
            return SegmentoProblema(
                ParameterVoiceResult.Ambiguo(
                    pregunta = "¿Quieres la fuerza a cero o desactivar el force feedback? Di «a cero» o «desactivar».",
                    opciones = listOf(
                        VoiceOption("Fuerza a cero", ffb.id, accionAbsoluta(ffb, 0.0, contexto)),
                        VoiceOption("Desactivar el force feedback", des.id, accionOnOff(des, true, contexto))
                    )
                )
            )
        }
        if (tokens.any { it in setOf("invierte", "invertir", "invierta") } ||
            texto.contains("fuerza invertida")
        ) {
            val def = definicion("invertir_ffb")!!
            return SegmentoOk(listOf(accionOnOff(def, true, contexto)))
        }
        if (texto.contains("fuerza normal") || texto.contains("ffb normal")) {
            val def = definicion("invertir_ffb")!!
            return SegmentoOk(listOf(accionOnOff(def, false, contexto)))
        }
        if ((tokens.any { it in setOf("desactiva", "apaga", "quita") } || texto.contains("sin ffb")) &&
            (tokens.contains("ffb") || texto.contains("apaga fuerza") || texto.contains("desactiva fuerza"))
        ) {
            val def = definicion("ffb_desactivado")!!
            return SegmentoOk(listOf(accionOnOff(def, true, contexto)))
        }
        if (tokens.any { it in setOf("activa", "enciende") } && tokens.contains("ffb") &&
            !texto.contains("invert")
        ) {
            val def = definicion("ffb_desactivado")!!
            return SegmentoOk(listOf(accionOnOff(def, false, contexto)))
        }
        // «Apaga/enciende el led» a secas = LED de estado (tabla corregida).
        if (tokens.contains("led") && tokens.any { it in setOf("apaga", "desactiva", "enciende", "activa") } &&
            !texto.contains("revoluciones") && !texto.contains("brillo") && !texto.contains("modo")
        ) {
            val def = definicion("estado_led")!!
            val encender = tokens.any { it in setOf("enciende", "activa") }
            return SegmentoOk(listOf(accionOnOff(def, encender, contexto)))
        }
        // Color LED: «led en rojo».
        val color = COLOR_PALABRAS.firstOrNull { it in tokens }
        if (color != null && tokens.contains("led")) {
            val def = definicion("esx_led_color")!!
            return construirAccion(def, tokens, contexto)
        }
        // «Freno/acelerador más duro/suave» = forma de curva con nombre.
        if (tokens.firstOrNull() in setOf("freno", "acelerador", "gas") &&
            tokens.any { it in setOf("duro", "dura", "suave", "lineal", "progresivo", "progresiva") }
        ) {
            val def = definicion(if (tokens.first() == "freno") "curva_freno" else "curva_acelerador")!!
            return construirAccion(def, tokens, contexto)
        }

        // Banda del ecualizador: «banda tres del ecualizador a ciento sesenta».
        bandaEcualizador(tokens)?.let { (banda, resto) ->
            val def = definicion("eq_banda_$banda")!!
            return construirAccion(def, resto, contexto)
        }
        // Graves/medios/agudos solo con mapeo confirmado en pantalla.
        val bandaPorNombre = when {
            tokens.contains("graves") -> 1
            tokens.contains("medios") -> 3
            tokens.contains("agudos") -> 5
            else -> null
        }
        if (bandaPorNombre != null && (texto.contains("fuerza") || texto.contains("ecualizador"))) {
            if (contexto.mapeoGravesMediosAgudosConfirmado) {
                return construirAccion(definicion("eq_banda_$bandaPorNombre")!!, tokens, contexto)
            }
            val opciones = listOf(1, 3, 5).map { banda ->
                val def = definicion("eq_banda_$banda")!!
                VoiceOption(def.nombreCanonico, def.id, accionDesdeValorSiHay(def, tokens, contexto))
            }
            return SegmentoProblema(
                ParameterVoiceResult.Ambiguo(
                    pregunta = "Ese nombre aún no está confirmado para una banda concreta. ¿Banda uno, tres o cinco?",
                    opciones = opciones
                )
            )
        }

        // Pronombre con último parámetro: «déjalo a la mitad», «ponlo a cuarenta».
        if (tokens.any { it in setOf("dejalo", "ponlo", "subelo", "bajalo") }) {
            val ultimo = contexto.ultimoParametroId?.let { definicion(it) }
            if (ultimo == null) {
                return SegmentoProblema(
                    ParameterVoiceResult.Ambiguo(
                        pregunta = "¿Qué ajuste quieres cambiar? Dime el nombre, por ejemplo «fricción a cuarenta».",
                        opciones = emptyList()
                    )
                )
            }
            return construirAccion(ultimo, tokens, contexto)
        }

        // Emparejamiento por sinónimo más largo.
        data class Candidato(val def: VoiceParameterDef, val longitud: Int)
        val candidatos = mutableListOf<Candidato>()
        for (def in CATALOGO) {
            for (sinonimo in def.sinonimos) {
                val st = sinonimo.split(" ")
                if (contieneSecuencia(tokens, st)) candidatos += Candidato(def, st.size)
            }
        }
        val ambiguosEncontrados = AMBIGUOS.entries
            .filter { contieneSecuencia(tokens, it.key.split(" ")) }
            .map { it.key to it.value }
        val maxAmbiguo = ambiguosEncontrados.maxOfOrNull { it.first.split(" ").size } ?: 0
        val maxCandidato = candidatos.maxOfOrNull { it.longitud } ?: 0

        if (maxAmbiguo > 0 && maxAmbiguo >= maxCandidato) {
            val (frase, ids) = ambiguosEncontrados.maxByOrNull { it.first.split(" ").size }!!
            val opciones = ids.mapNotNull { definicion(it) }.map { def ->
                VoiceOption(def.nombreCanonico, def.id, accionDesdeValorSiHay(def, tokens, contexto))
            }
            return SegmentoProblema(
                ParameterVoiceResult.Ambiguo(
                    pregunta = preguntaAmbigua(frase, opciones),
                    opciones = opciones
                )
            )
        }
        if (candidatos.isEmpty()) {
            if (tokens.any { it in VERBOS_SUBIR + VERBOS_BAJAR }) {
                return SegmentoProblema(
                    ParameterVoiceResult.Ambiguo(
                        pregunta = "¿Qué quieres ${if (tokens.any { it in VERBOS_SUBIR }) "subir" else "bajar"}? Dime el ajuste, por ejemplo «sube la fricción».",
                        opciones = emptyList()
                    )
                )
            }
            return SegmentoProblema(ParameterVoiceResult.NoEntendido())
        }
        val mejores = candidatos.filter { it.longitud == maxCandidato }.map { it.def }.distinctBy { it.id }
        if (mejores.size > 1) {
            val opciones = mejores.map { def ->
                VoiceOption(def.nombreCanonico, def.id, accionDesdeValorSiHay(def, tokens, contexto))
            }
            return SegmentoProblema(
                ParameterVoiceResult.Ambiguo(
                    pregunta = "¿Te refieres a ${opciones.joinToString(" o a ") { it.etiqueta.lowercase() }}?",
                    opciones = opciones
                )
            )
        }
        return construirAccion(mejores.first(), tokens, contexto)
    }

    private fun preguntaAmbigua(frase: String, opciones: List<VoiceOption>): String = when (frase) {
        "inercia" -> "¿Inercia natural o inercia mecánica?"
        "limite suave", "tope suave" -> "¿Fuerza del límite suave o rigidez del límite suave?"
        "suavizado", "filtro" -> "¿Filtro de fuerza o interpolación? Son capas distintas."
        "ganancia" -> "¿Ganancia de muelle, de amortiguación, de inercia o de fricción?"
        "ecualizador", "eq" -> "¿Qué banda del ecualizador: de la uno a la seis?"
        "curva" -> "¿Curva del freno, del acelerador o de fuerza?"
        "zona muerta" -> "¿Zona muerta del freno o del acelerador?"
        "led" -> "¿LED de estado, brillo de los LED del aro o modo de luz de cambio?"
        else -> "¿Te refieres a ${opciones.joinToString(" o a ") { it.etiqueta.lowercase() }}?"
    }

    // ------------------------------------------------------- construir acción

    private fun construirAccion(
        def: VoiceParameterDef,
        tokens: List<String>,
        contexto: VoiceParseContext
    ): SegmentoResultado {
        val disponibilidad = disponibilidadEfectiva(def, contexto)
        val texto = tokens.joinToString(" ")
        val esConsulta = esConsulta(tokens) || disponibilidad == VoiceAvailability.SOLO_LECTURA

        if (disponibilidad == VoiceAvailability.NO_APLICA) {
            return SegmentoProblema(
                ParameterVoiceResult.Rechazado(
                    motivo = "no_aplica",
                    mensaje = "Tu equipo no tiene eso: ${def.nombreCanonico.lowercase()} no aplica a tu R3, aro ESX y pedales SR-P Lite."
                )
            )
        }
        if (disponibilidad == VoiceAvailability.NO_DISPONIBLE ||
            disponibilidad == VoiceAvailability.PROBABLE_PENDIENTE_VALIDAR
        ) {
            return SegmentoProblema(
                ParameterVoiceResult.NoDisponible(
                    parametroId = def.id,
                    mensaje = mensajeNoDisponible(def.nombreCanonico)
                )
            )
        }

        if (esConsulta) {
            return SegmentoOk(
                listOf(
                    VoiceAction(
                        parametroId = def.id,
                        nombreCanonico = def.nombreCanonico,
                        tipo = VoiceActionKind.CONSULTAR,
                        unidad = def.unidad,
                        valorActual = contexto.valoresActuales[def.id],
                        disponibilidad = disponibilidad
                    )
                )
            )
        }

        if (tokens.any { it in setOf("restablece", "restaura") } ||
            texto.contains("vuelve al preset") || texto.contains("como el preset")
        ) {
            // «Como el preset GT» sin valor numérico: lo resuelve la capa de presets.
            if (!texto.contains("como el preset") || tokens.any { it in setOf("restablece", "restaura") }) {
                return SegmentoOk(
                    listOf(
                        VoiceAction(
                            parametroId = def.id,
                            nombreCanonico = def.nombreCanonico,
                            tipo = VoiceActionKind.RESTABLECER,
                            unidad = def.unidad,
                            valorActual = contexto.valoresActuales[def.id],
                            disponibilidad = disponibilidad
                        )
                    )
                )
            }
            return SegmentoProblema(
                ParameterVoiceResult.NoDisponible(
                    parametroId = def.id,
                    mensaje = "El valor de ${def.nombreCanonico.lowercase()} según el preset lo aplica la capa de perfiles; dime un valor o di «restablece ${def.nombreCanonico.lowercase()}»."
                )
            )
        }

        if (def.esOnOff) {
            val encender = when {
                tokens.any { it in setOf("activa", "enciende", "pon", "conecta") } -> true
                tokens.any { it in setOf("desactiva", "apaga", "quita", "desconecta") } ||
                    texto.contains("sin ${def.sinonimos.last()}") -> false
                texto.contains("activada") || texto.contains("activado") ||
                    texto.contains("encendida") || texto.contains("encendido") -> true
                texto.contains("desactivada") || texto.contains("desactivado") ||
                    texto.contains("apagada") || texto.contains("apagado") -> false
                else -> null
            }
            if (encender == null) {
                return SegmentoProblema(
                    ParameterVoiceResult.Ambiguo(
                        pregunta = "¿Activo o desactivo ${def.nombreCanonico.lowercase()}?",
                        opciones = listOf(
                            VoiceOption("Activar", def.id, accionOnOff(def, true, contexto)),
                            VoiceOption("Desactivar", def.id, accionOnOff(def, false, contexto))
                        )
                    )
                )
            }
            return SegmentoOk(listOf(accionOnOff(def, encender, contexto)))
        }

        if (def.esForma) {
            val forma = formaNombrada(def, tokens)
                ?: return SegmentoProblema(
                    ParameterVoiceResult.Ambiguo(
                        pregunta = preguntaForma(def),
                        opciones = formasDe(def).map { nombre ->
                            VoiceOption(nombre, def.id, accionForma(def, nombre, contexto))
                        }
                    )
                )
            return SegmentoOk(listOf(accionForma(def, forma, contexto)))
        }

        // Numérico.
        if (tokens.any { it in setOf("apaga", "desactiva", "quita") }) {
            return SegmentoOk(listOf(accionAbsoluta(def, 0.0, contexto)))
        }
        if (tokens.any { it in setOf("enciende", "activa") } && buscarNumeros(tokens, def).isEmpty()) {
            return SegmentoProblema(
                ParameterVoiceResult.Ambiguo(
                    pregunta = "¿A cuánto dejo ${def.nombreCanonico.lowercase()}?",
                    opciones = emptyList()
                )
            )
        }
        if (texto.startsWith("sin ") || texto.contains(" sin ${def.sinonimos.last()}")) {
            return SegmentoOk(listOf(accionAbsoluta(def, 0.0, contexto)))
        }

        // «A la mitad»: pronombre «déjalo» = mitad del actual; resto = mitad del rango.
        if (tokens.contains("mitad") || texto.contains("al medio")) {
            val actual = contexto.valoresActuales[def.id]
            val objetivo = if (tokens.contains("dejalo") && actual != null) actual / 2.0
            else (def.min + def.max) / 2.0
            val accion = accionAbsoluta(def, redondear(objetivo), contexto)
                .copy(valorTexto = "mitad_confirmar")
            return SegmentoOk(listOf(accion))
        }
        val numeros = buscarNumeros(tokens, def)
        // «par máximo»/«ángulo máximo» llevan «máximo» en el nombre: el
        // atajo al tope solo vale sin número («ponlo al máximo»).
        if (numeros.isEmpty() &&
            (tokens.any { it in setOf("maximo", "tope") } || texto.contains("a tope"))
        ) {
            // Marcador interno: validarAcciones exige confirmación si el
            // salto a tope es grande o aún desconocido.
            return SegmentoOk(
                listOf(accionAbsoluta(def, def.max, contexto).copy(valorTexto = "tope_confirmar"))
            )
        }
        if (numeros.isEmpty() && tokens.contains("minimo")) {
            return SegmentoOk(
                listOf(accionAbsoluta(def, def.min, contexto).copy(valorTexto = "minimo_confirmar"))
            )
        }

        if (numeros.size > 1) {
            return SegmentoProblema(
                ParameterVoiceResult.NoEntendido(
                    "He oído dos valores para ${def.nombreCanonico.lowercase()} y no elijo ninguno. Repítemelo con un solo valor."
                )
            )
        }

        // «Amortiguación más dura» sube ese parámetro; «fricción más suave»
        // lo baja. Sin parámetro nombrado, «más duro/blando» es el comando
        // general de dureza (comandoGeneral), no llega hasta aquí.
        val masSuave = tokens.contains("mas") &&
            tokens.any { it in setOf("suave", "blando", "blanda", "debil") }
        val sube = tokens.any { it in VERBOS_SUBIR } || (tokens.contains("mas") && !masSuave)
        val baja = tokens.any { it in VERBOS_BAJAR } || tokens.contains("menos") || masSuave
        if (sube && baja && numeros.isEmpty()) {
            return SegmentoProblema(
                ParameterVoiceResult.Ambiguo(
                    pregunta = "¿Subo o bajo ${def.nombreCanonico.lowercase()}?",
                    opciones = emptyList()
                )
            )
        }

        if (numeros.isEmpty()) {
            if (!sube && !baja) {
                return SegmentoProblema(
                    ParameterVoiceResult.Ambiguo(
                        pregunta = "¿A cuánto dejo ${def.nombreCanonico.lowercase()}? También puedes decir «sube» o «baja».",
                        opciones = emptyList()
                    )
                )
            }
            val paso = when {
                tokens.any { it in MAGNITUD_POCO } -> def.pasoPoco
                tokens.any { it in MAGNITUD_MUCHO } -> def.pasoMucho
                else -> def.pasoNormal
            }
            return SegmentoOk(listOf(accionRelativa(def, if (baja) -paso else paso, contexto)))
        }

        val numero = numeros.first()
        var valor = numero.valor

        // Unidades incompatibles: no reinterpretar en silencio.
        if (tokens.contains("grados") && def.unidad != VoiceUnit.GRADOS) {
            return SegmentoProblema(
                ParameterVoiceResult.NoEntendido(
                    "${def.nombreCanonico} no se mide en grados. Repítemelo en ${nombreUnidad(def.unidad)}."
                )
            )
        }
        if (texto.contains("por ciento") && def.unidad != VoiceUnit.PORCENTAJE &&
            !tokens.any { it in setOf("puntos", "punto") }
        ) {
            return SegmentoProblema(
                ParameterVoiceResult.NoEntendido(
                    "${def.nombreCanonico} no se mide en por ciento. Repítemelo en ${nombreUnidad(def.unidad)}."
                )
            )
        }
        if (texto.contains("por lado")) {
            if (def.unidad != VoiceUnit.GRADOS) {
                return SegmentoProblema(
                    ParameterVoiceResult.NoEntendido("«Por lado» solo tiene sentido en el ángulo de giro.")
                )
            }
            valor *= 2.0
        }
        // Brillo dicho como nivel 0-15: «brillo nivel diez» → % equivalente.
        if (def.id == "esx_led_brillo" && tokens.contains("nivel")) {
            if (valor < 0.0 || valor > 15.0) {
                return SegmentoProblema(
                    ParameterVoiceResult.NoEntendido("El nivel de brillo va de cero a quince; también puedes decirlo en por ciento.")
                )
            }
            valor = redondear(valor / 15.0 * 100.0)
        }
        if (valor % 1.0 != 0.0) {
            return SegmentoProblema(
                ParameterVoiceResult.NoEntendido(
                    "${def.nombreCanonico} se ajusta en números enteros de ${nombreUnidad(def.unidad)}. Dime un entero."
                )
            )
        }

        val esPuntos = tokens.any { it in setOf("puntos", "punto") }
        val marcadorAbsoluto = numero.indice > 0 &&
            tokens[numero.indice - 1] in setOf("a", "al", "en", "hasta")
        val relativo = when {
            esPuntos -> true
            tokens.getOrNull(numero.fin) in setOf("mas", "menos") -> true
            (sube || baja) && !marcadorAbsoluto -> true
            else -> false
        }
        if (relativo) {
            if (valor < 0.0) {
                return SegmentoProblema(
                    ParameterVoiceResult.NoEntendido("No mezcles «baja» con un número negativo; dime cuánto bajo en positivo.")
                )
            }
            val signo = when {
                masSuave -> -1.0
                tokens.getOrNull(numero.fin) == "menos" -> -1.0
                tokens.getOrNull(numero.fin) == "mas" -> 1.0
                baja -> -1.0
                sube -> 1.0
                else -> 0.0
            }
            if (signo == 0.0) {
                return SegmentoProblema(
                    ParameterVoiceResult.Ambiguo(
                        pregunta = "¿Subo o bajo ${def.nombreCanonico.lowercase()} ${fmt(valor)} puntos?",
                        opciones = listOf(
                            VoiceOption("Subir", def.id, accionRelativa(def, valor, contexto)),
                            VoiceOption("Bajar", def.id, accionRelativa(def, -valor, contexto))
                        )
                    )
                )
            }
            return SegmentoOk(listOf(accionRelativa(def, signo * valor, contexto)))
        }
        return SegmentoOk(listOf(accionAbsoluta(def, valor, contexto)))
    }

    /** Acción con el valor oído si lo hay; para opciones de desambiguación. */
    private fun accionDesdeValorSiHay(
        def: VoiceParameterDef,
        tokens: List<String>,
        contexto: VoiceParseContext
    ): VoiceAction? = when (val r = construirAccion(def, tokens, contexto)) {
        is SegmentoOk -> r.acciones.firstOrNull()
        is SegmentoProblema -> null
    }

    private fun accionAbsoluta(def: VoiceParameterDef, valor: Double, contexto: VoiceParseContext): VoiceAction {
        val actual = contexto.valoresActuales[def.id]
        return VoiceAction(
            parametroId = def.id,
            nombreCanonico = def.nombreCanonico,
            tipo = VoiceActionKind.FIJAR,
            valorObjetivo = valor,
            delta = actual?.let { valor - it },
            unidad = def.unidad,
            valorActual = actual,
            disponibilidad = disponibilidadEfectiva(def, contexto)
        )
    }

    private fun accionRelativa(def: VoiceParameterDef, delta: Double, contexto: VoiceParseContext): VoiceAction {
        val actual = contexto.valoresActuales[def.id]
        return VoiceAction(
            parametroId = def.id,
            nombreCanonico = def.nombreCanonico,
            tipo = VoiceActionKind.RELATIVO,
            valorObjetivo = actual?.plus(delta),
            delta = delta,
            unidad = def.unidad,
            valorActual = actual,
            disponibilidad = disponibilidadEfectiva(def, contexto)
        )
    }

    private fun accionOnOff(def: VoiceParameterDef, encender: Boolean, contexto: VoiceParseContext): VoiceAction =
        VoiceAction(
            parametroId = def.id,
            nombreCanonico = def.nombreCanonico,
            tipo = if (encender) VoiceActionKind.ACTIVAR else VoiceActionKind.DESACTIVAR,
            valorObjetivo = if (encender) 1.0 else 0.0,
            unidad = def.unidad,
            valorActual = contexto.valoresActuales[def.id],
            disponibilidad = disponibilidadEfectiva(def, contexto)
        )

    private fun accionForma(def: VoiceParameterDef, forma: String, contexto: VoiceParseContext): VoiceAction =
        VoiceAction(
            parametroId = def.id,
            nombreCanonico = def.nombreCanonico,
            tipo = VoiceActionKind.FORMA,
            valorTexto = forma,
            unidad = def.unidad,
            valorActual = contexto.valoresActuales[def.id],
            disponibilidad = disponibilidadEfectiva(def, contexto)
        )

    private fun disponibilidadEfectiva(def: VoiceParameterDef, contexto: VoiceParseContext): VoiceAvailability {
        if (def.disponibilidad != VoiceAvailability.PROBABLE_PENDIENTE_VALIDAR) return def.disponibilidad
        val validado = when {
            def.id.startsWith("esx_led_") -> contexto.ledEsxValidado
            def.id == "limite_suave_fuerza" -> contexto.fuerzaLimiteSuaveValidada
            def.id == "interpolacion_ffb" || def.id.startsWith("ganancia_") -> contexto.mainProbableValidado
            else -> false
        }
        return if (validado) VoiceAvailability.CONFIRMADO else def.disponibilidad
    }

    private fun mensajeNoDisponible(nombre: String): String =
        "$nombre existe en la app oficial, pero aún no lo puedo cambiar desde aquí sin validar su comando. No aplico nada."

    // ---------------------------------------------------------------- formas

    private val COLOR_PALABRAS = listOf(
        "rojo", "azul", "verde", "amarillo", "blanco", "naranja", "morado", "rosa", "cian", "apagado"
    )

    private fun formasDe(def: VoiceParameterDef): List<String> = when (def.id) {
        "curva_freno", "curva_acelerador", "curva_ffb" ->
            listOf("lineal", "suave", "dura", "progresiva", "suave al principio")
        "zona_muerta_freno", "zona_muerta_acelerador" -> listOf("nula", "pequeña", "media")
        "esx_led_modo" -> listOf("revoluciones", "siempre encendidos", "parpadeo", "apagados")
        "esx_led_color" -> COLOR_PALABRAS
        else -> emptyList()
    }

    private fun preguntaForma(def: VoiceParameterDef): String = when (def.id) {
        "curva_freno", "curva_acelerador", "curva_ffb" ->
            "¿${def.nombreCanonico} lineal, suave, dura o progresiva? Por voz uso formas con nombre, no puntos de curva."
        "zona_muerta_freno", "zona_muerta_acelerador" ->
            "¿${def.nombreCanonico} nula, pequeña o media? Las cuentas exactas van en pantalla."
        "esx_led_modo" -> "¿LED de revoluciones, siempre encendidos, parpadeo o apagados?"
        "esx_led_color" -> "¿De qué color quieres los LED de revoluciones?"
        else -> "¿Qué forma quieres para ${def.nombreCanonico.lowercase()}?"
    }

    private fun formaNombrada(def: VoiceParameterDef, tokens: List<String>): String? {
        val texto = tokens.joinToString(" ")
        return when (def.id) {
            "curva_freno", "curva_acelerador", "curva_ffb" -> when {
                texto.contains("suave al principio") -> "suave al principio"
                tokens.any { it in setOf("lineal") } -> "lineal"
                tokens.any { it in setOf("progresiva", "progresivo") } -> "progresiva"
                tokens.any { it in setOf("dura", "duro") } ->
                    if (tokens.contains("mas")) "más dura" else "dura"
                tokens.any { it in setOf("suave") } ->
                    if (tokens.contains("mas")) "más suave" else "suave"
                else -> null
            }
            "zona_muerta_freno", "zona_muerta_acelerador" -> when {
                tokens.any { it in setOf("nula", "nulo", "cero", "ninguna") } -> "nula"
                tokens.any { it in setOf("pequena", "pequeno", "minima") } -> "pequeña"
                tokens.any { it in setOf("media", "mediana") } -> "media"
                else -> null
            }
            "esx_led_modo" -> when {
                texto.contains("siempre encendidos") || texto.contains("fijos") -> "siempre encendidos"
                tokens.contains("parpadeo") -> "parpadeo"
                tokens.any { it in setOf("apagados", "apagado", "apaga") } -> "apagados"
                texto.contains("revoluciones") -> "revoluciones"
                else -> null
            }
            "esx_led_color" -> COLOR_PALABRAS.firstOrNull { it in tokens }
            else -> null
        }
    }

    // ------------------------------------------------------- prohibidos etc.

    private fun prohibido(tokens: List<String>): ParameterVoiceResult.Rechazado? {
        val derivacion = "Eso no lo hago por voz por seguridad; está en la app oficial o en pantalla con confirmación fuerte. No aplico nada."
        // Ojo: tokenizar quita artículos, así que las frases van sin «el/la»
        // («centra volante», no «centra el volante», que nunca casaría).
        val casos = listOf(
            listOf("calibra", "calibracion", "calibrar", "calibrame", "calibrarlo") to "calibracion",
            listOf(
                "recentra", "recentrado", "recentrar", "recentrame",
                "centra volante", "centrar volante", "volante recto"
            ) to "recentrado",
            listOf(
                "firmware", "ota", "actualiza volante", "actualizar volante",
                "actualiza base", "actualizar base"
            ) to "firmware",
            listOf("bluetooth", "modo ble", "ble") to "modo_ble",
            listOf(
                "modo xbox", "modo pc", "modo usb", "modo de trabajo",
                "modo trabajo", "compatibilidad", "a xbox", "en xbox"
            ) to "modo_trabajo",
            listOf(
                "valores de fabrica", "de fabrica", "reset", "resetea",
                "resetear", "restablece todo", "restaura todo"
            ) to "reset_fabrica",
            listOf("mapea", "mapeo de botones", "asigna boton") to "mapeo_botones"
        )
        for ((frases, motivo) in casos) {
            // Límites de palabra: secuencia exacta de tokens, nunca subcadena.
            // Sin esto, «ble» casaba dentro de «restablece» y un reset de
            // fábrica se rechazaba con motivo modo_ble (bug I6-2).
            if (frases.any { frase -> contieneSecuencia(tokens, frase.split(" ")) }) {
                return ParameterVoiceResult.Rechazado(motivo, derivacion)
            }
        }
        // «Cambia el modo» a secas también es modo de trabajo; el único
        // «modo» legítimo por voz es el de luz/LED del aro.
        if (tokens.contains("modo") &&
            tokens.none { it in setOf("led", "luz") }
        ) {
            return ParameterVoiceResult.Rechazado("modo_trabajo", derivacion)
        }
        return null
    }

    /** ¿Se nombra un parámetro concreto (fuera de «fuerza/ffb», que es la dureza general)? */
    private fun hayParametroNombrado(tokens: List<String>): Boolean {
        if (tokens.any { it in setOf("freno", "acelerador", "gas", "curva") }) return true
        val sinonimos = CATALOGO
            .filter { it.id != "ffb_juego" }
            .flatMap { it.sinonimos } + AMBIGUOS.keys
        return sinonimos.any { contieneSecuencia(tokens, it.split(" ")) }
    }

    private fun comandoGeneral(tokens: List<String>): ParameterVoiceResult.ComandoGeneral? {
        val texto = tokens.joinToString(" ")
        val conParametro = hayParametroNombrado(tokens)
        val deshacer = texto.startsWith("deshaz") || tokens.contains("deshacer") ||
            texto.contains("como estaba") || texto.contains("como antes") ||
            texto.contains("vuelve atras") || texto.contains("echalo para atras") ||
            tokens.any { it in setOf("revierte", "revertir", "deshazlo") }
        return when {
            // «Déjalo como estaba» / «ponlo como antes» = deshacer. Con un
            // parámetro nombrado («la fricción como estaba») no se decide
            // aquí: el segmento preguntará en vez de deshacer otra cosa.
            deshacer && !conParametro ->
                ParameterVoiceResult.ComandoGeneral(VoiceGeneralCommand.DESHACER, "Deshago el último cambio verificado.")
            texto.contains("guarda mi ajuste") || texto.contains("guarda este ajuste") || texto.startsWith("guarda") ->
                ParameterVoiceResult.ComandoGeneral(VoiceGeneralCommand.GUARDAR, "Guardar el ajuste lo resuelve la capa de perfiles.")
            texto.contains("que puedo cambiar") || texto.contains("que puedo decir") || tokens.contains("ayuda") ->
                ParameterVoiceResult.ComandoGeneral(
                    VoiceGeneralCommand.AYUDA,
                    "Puedes decir, por ejemplo, «fricción al quince», «sube la amortiguación un pelín» o «giro a quinientos cuarenta grados»."
                )
            // Dureza general solo sin parámetro nombrado: «amortiguación más
            // dura» sube la amortiguación, no la fuerza FFB.
            !conParametro && (texto.contains("mas duro") || texto.contains("mas dura") ||
                texto.contains("mas dureza") ||
                (texto.contains("a tope") && tokens.any { it in setOf("duro", "dura", "dureza") }) ||
                texto.contains("dureza a tope")) ->
                ParameterVoiceResult.ComandoGeneral(VoiceGeneralCommand.MAS_DURO, "Más duro lo aplica la capa de perfiles sobre la dureza efectiva.")
            !conParametro && (texto.contains("mas blando") || texto.contains("mas blanda") ||
                texto.contains("mas suave") || texto.contains("menos dureza") ||
                (texto.contains("a tope") && tokens.any { it in setOf("blando", "blanda", "suave") })) ->
                ParameterVoiceResult.ComandoGeneral(VoiceGeneralCommand.MAS_BLANDO, "Más blando lo aplica la capa de perfiles sobre la dureza efectiva.")
            else -> null
        }
    }

    /**
     * «¿Cómo lo llevo?» sin parámetro nombrado: consulta de estado de los
     * ajustes principales, sin escribir nada. Con parámetro nombrado
     * («¿cómo va la fricción?») lo resuelve el segmento como consulta suya.
     */
    private fun consultaGeneral(
        tokens: List<String>,
        contexto: VoiceParseContext
    ): ParameterVoiceResult? {
        val texto = tokens.joinToString(" ")
        val preguntaEstado = listOf(
            "como lo llevo", "como llevo", "que llevo", "como lo tengo",
            "como va todo", "como esta todo", "que tal lo llevo",
            "como tengo volante", "como va volante", "como esta volante",
            "a cuanto lo llevo", "como lo llevamos"
        ).any { texto.contains(it) }
        if (!preguntaEstado || hayParametroNombrado(tokens)) return null
        // «A cuánto lo llevo» con último parámetro conocido: ese, no todos.
        val ids = contexto.ultimoParametroId
            ?.takeIf { texto.contains("a cuanto lo llevo") && definicion(it) != null }
            ?.let { listOf(it) }
            ?: listOf("ffb_juego", "par_maximo", "angulo_limite", "friccion", "amortiguacion")
        val acciones = ids.mapNotNull { definicion(it) }.map { def ->
            VoiceAction(
                parametroId = def.id,
                nombreCanonico = def.nombreCanonico,
                tipo = VoiceActionKind.CONSULTAR,
                unidad = def.unidad,
                valorActual = contexto.valoresActuales[def.id],
                disponibilidad = disponibilidadEfectiva(def, contexto)
            )
        }
        if (acciones.isEmpty()) return null
        if (!contexto.conectadoBle) return ParameterVoiceResult.PendienteSinBle(acciones)
        return ParameterVoiceResult.Consulta(
            acciones,
            resumen(acciones) + ". No he cambiado nada."
        )
    }

    // ------------------------------------------- muletillas y correcciones

    /**
     * Muletillas que no cambian el significado y se quitan en cualquier
     * posición. «Venga» y «bueno» no van aquí: también son confirmación
     * corta y quitarlos rompería parseConfirmation; en un comando quedan
     * como tokens inertes que ningún emparejamiento usa.
     */
    private fun quitarMuletillas(tokens: List<String>): List<String> =
        tokens.filter {
            it !in setOf(
                "oye", "porfa", "porfis", "anda", "mira", "eh", "pues",
                "hombre"
            )
        }

    private data class Correccion(val tokens: List<String>, val incompleta: Boolean = false)

    /**
     * Corrección en la misma frase: manda lo dicho tras el último marcador
     * («no, mejor…», «perdón,…», «quiero decir…», «eso no,…»). Si la parte
     * corregida no nombra parámetro («fricción al quince, no, mejor al
     * veinte»), se conserva el contexto anterior sin su valor/magnitud.
     * Si no hay parte corregida, es incompleta: preguntar, no aplicar lo
     * que el usuario estaba corrigiendo.
     */
    private fun aplicarCorreccion(tokens: List<String>): Correccion {
        val marcadores = listOf(
            listOf("no", "mejor"), listOf("perdon", "mejor"),
            listOf("no", "espera"), listOf("espera", "mejor"),
            listOf("quiero", "decir"), listOf("no", "era", "eso"),
            listOf("eso", "no"), listOf("ese", "no"), listOf("esa", "no"),
            listOf("perdon"), listOf("digo"), listOf("mejor")
        )
        var mejorIndice = -1
        var mejorLongitud = 0
        for (marcador in marcadores) {
            for (i in 0..tokens.size - marcador.size) {
                if (tokens.subList(i, i + marcador.size) == marcador &&
                    (i > mejorIndice || (i == mejorIndice && marcador.size > mejorLongitud))
                ) {
                    mejorIndice = i
                    mejorLongitud = marcador.size
                }
            }
        }
        if (mejorIndice < 0) return Correccion(tokens)
        val antes = tokens.subList(0, mejorIndice)
        val despues = tokens.subList(mejorIndice + mejorLongitud, tokens.size)
        if (despues.isEmpty()) {
            // «Mejor» comparativo suelto sin nada que corregir («ponlo
            // mejor») también pregunta: no se adivina qué mejorar.
            return Correccion(emptyList(), incompleta = true)
        }
        if (antes.isEmpty()) return Correccion(despues)
        val despuesTexto = despues.joinToString(" ")
        val despuesCompleto = hayParametroNombrado(despues) ||
            despues.any { it in VERBOS_SUBIR + VERBOS_BAJAR } ||
            despuesTexto.contains("mas duro") || despuesTexto.contains("mas blando") ||
            despuesTexto.contains("mas suave") || despuesTexto.contains("como estaba") ||
            despuesTexto.contains("como antes") || despues.contains("deshaz") ||
            despues.all { it in setOf("otro", "otra", "ese", "esa") }
        if (despuesCompleto) return Correccion(despues)
        if (!hayParametroNombrado(antes) &&
            antes.none { it in VERBOS_SUBIR + VERBOS_BAJAR }
        ) {
            return Correccion(despues)
        }
        // Contexto anterior sin el valor ni la magnitud corregidos:
        // «sube la fricción un poco, no, mejor bastante» → sube fricción bastante.
        val contextoAntes = antes.filter { token ->
            !esPalabraNumero(token) && !esDigitos(token) &&
                token !in MAGNITUD_POCO && token !in MAGNITUD_MUCHO &&
                token !in setOf("un", "una", "mas", "menos")
        }
        return Correccion(contextoAntes + despues)
    }

    private fun adjuntarValidas(
        resultado: ParameterVoiceResult,
        validas: List<VoiceAction>
    ): ParameterVoiceResult {
        if (validas.isEmpty()) return resultado
        val aviso = " Lo demás sí está entendido: ${resumen(validas)}."
        return when (resultado) {
            is ParameterVoiceResult.Ambiguo ->
                resultado.copy(accionesValidas = validas, mensaje = resultado.mensaje + aviso)
            is ParameterVoiceResult.FueraDeRango ->
                resultado.copy(accionesValidas = validas, mensaje = resultado.mensaje + aviso)
            is ParameterVoiceResult.NoDisponible ->
                resultado.copy(accionesValidas = validas, mensaje = resultado.mensaje + aviso)
            else -> resultado
        }
    }

    // ------------------------------------------------------------ segmentos

    private val VERBOS_SUBIR = setOf(
        "sube", "subir", "aumenta", "incrementa", "eleva", "subelo",
        "subes", "subas", "suba"
    )
    private val VERBOS_BAJAR = setOf(
        "baja", "bajar", "reduce", "disminuye", "rebaja", "bajalo",
        "bajas", "bajes"
    )

    /** Matices de magnitud: «un pelín» = paso poco, «bastante» = paso mucho. */
    private val MAGNITUD_POCO = setOf(
        "poco", "algo", "ligeramente", "pelin", "pelito", "poquito",
        "pizca", "toque"
    )
    private val MAGNITUD_MUCHO = setOf(
        "mucho", "bastante", "muchisimo", "mogollon", "monton"
    )
    private val VERBOS_ACCION = VERBOS_SUBIR + VERBOS_BAJAR +
        setOf("pon", "deja", "ajusta", "cambia", "activa", "desactiva", "enciende", "apaga", "quiero", "restablece")

    private fun dividirSegmentos(tokens: List<String>): List<List<String>> {
        val segmentos = mutableListOf<List<String>>()
        var actual = mutableListOf<String>()
        var i = 0
        while (i < tokens.size) {
            val token = tokens[i]
            if (token in setOf("y", "luego", "despues") && actual.isNotEmpty()) {
                val resto = tokens.subList(i + 1, tokens.size)
                if (resto.isNotEmpty() && empiezaParametroOVerbo(resto) &&
                    !esPalabraNumero(resto.first())
                ) {
                    segmentos += actual
                    actual = mutableListOf()
                    i++
                    continue
                }
            }
            actual += token
            i++
        }
        if (actual.isNotEmpty()) segmentos += actual
        return segmentos
    }

    private fun empiezaParametroOVerbo(tokens: List<String>): Boolean {
        if (tokens.first() in VERBOS_ACCION) return true
        val inicios = (CATALOGO.flatMap { it.sinonimos } + AMBIGUOS.keys)
            .map { it.split(" ").first() }.toSet()
        return tokens.first() in inicios
    }

    // -------------------------------------------------------------- números

    private data class NumeroEncontrado(val valor: Double, val indice: Int, val fin: Int)

    private fun buscarNumeros(tokens: List<String>, def: VoiceParameterDef): List<NumeroEncontrado> {
        val permitirAgrupado = def.unidad == VoiceUnit.GRADOS ||
            def.id in setOf("inercia_natural", "inercia_mecanica")
        val encontrados = mutableListOf<NumeroEncontrado>()
        var i = 0
        while (i < tokens.size) {
            val token = tokens[i]
            // «un poco» / «un pelín» / «un cinco por ciento»: el artículo
            // no es el valor (si no, «un pelín» se leería como fijar a 1).
            if (token in setOf("un", "una") &&
                tokens.getOrNull(i + 1)?.let {
                    it in MAGNITUD_POCO || it in MAGNITUD_MUCHO ||
                        esPalabraNumero(it) || esDigitos(it)
                } == true
            ) {
                i++
                continue
            }
            if (token == "medio" || token == "media" || token == "mitad") {
                i++
                continue
            }
            val parsed = parseNumeroEn(tokens, i, permitirAgrupado)
            if (parsed != null) {
                encontrados += NumeroEncontrado(parsed.primero, i, parsed.segundo)
                i = parsed.segundo
            } else {
                i++
            }
        }
        return encontrados
    }

    private data class ParNumero(val primero: Double, val segundo: Int)

    /** Devuelve (valor, índice siguiente) o null si en [inicio] no empieza un número. */
    private fun parseNumeroEn(tokens: List<String>, inicio: Int, permitirAgrupado: Boolean): ParNumero? {
        if (inicio >= tokens.size) return null
        var i = inicio
        var signo = 1.0
        if (tokens[i] == "menos" && i + 1 < tokens.size &&
            (esPalabraNumero(tokens[i + 1]) || esDigitos(tokens[i + 1]))
        ) {
            signo = -1.0
            i++
        }
        if (i >= tokens.size) return null

        // Dígitos, con decimal «1.5» si el ASR lo trae así.
        if (esDigitos(tokens[i])) {
            val valor = tokens[i].replace(',', '.').toDoubleOrNull() ?: return null
            return ParNumero(signo * valor, i + 1)
        }
        if (!esPalabraNumero(tokens[i])) return null

        // Forma agrupada: «nueve nueve dos» = 992, «cuatro cincuenta» = 450,
        // «cuatro ochenta y ocho» = 488. Solo ángulo/inercia (o nombre de coche, fuera de aquí).
        if (permitirAgrupado && signo > 0) {
            val primero = UNIDADES[tokens[i]]
            if (primero != null && primero in 1..9) {
                val resto = parseCardinal(tokens, i + 1)
                if (resto != null && resto.primero in 10.0..99.0) {
                    return ParNumero(primero * 100.0 + resto.primero, resto.segundo)
                }
                val segundo = tokens.getOrNull(i + 1)?.let { UNIDADES[it] }
                val tercero = tokens.getOrNull(i + 2)?.let { UNIDADES[it] }
                if (segundo != null && tercero != null) {
                    return ParNumero(primero * 100.0 + segundo * 10.0 + tercero, i + 3)
                }
            }
        }

        val cardinal = parseCardinal(tokens, i) ?: return null
        var valor = cardinal.primero
        var fin = cardinal.segundo
        // Decimal hablado: «uno coma cinco».
        if (tokens.getOrNull(fin) == "coma") {
            val decimales = parseCardinal(tokens, fin + 1)
            if (decimales != null && decimales.primero < 100.0) {
                val digitos = decimales.primero.toInt().toString().length
                valor += decimales.primero / Math.pow(10.0, digitos.toDouble())
                fin = decimales.segundo
            }
        }
        return ParNumero(signo * valor, fin)
    }

    private fun parseCardinal(tokens: List<String>, inicio: Int): ParNumero? {
        if (inicio >= tokens.size) return null
        var i = inicio
        var total = 0.0
        var consumio = false

        // Miles: «mil», «mil quinientos», «dos mil».
        val antesDeMil = parseMenorQueMil(tokens, i)
        if (tokens.getOrNull(antesDeMil?.segundo ?: i) == "mil") {
            val multiplicador = antesDeMil?.primero ?: 1.0
            total += multiplicador * 1000.0
            i = (antesDeMil?.segundo ?: i) + 1
            consumio = true
            val resto = parseMenorQueMil(tokens, i)
            if (resto != null) {
                total += resto.primero
                i = resto.segundo
            }
            return ParNumero(total, i)
        }
        val menor = parseMenorQueMil(tokens, i) ?: return null
        total += menor.primero
        i = menor.segundo
        consumio = true
        return if (consumio) ParNumero(total, i) else null
    }

    private fun parseMenorQueMil(tokens: List<String>, inicio: Int): ParNumero? {
        var i = inicio
        var total = 0.0
        var consumio = false

        val centena = tokens.getOrNull(i)?.let { CENTENAS[it] }
        if (centena != null) {
            total += centena
            i++
            consumio = true
        }
        // Decenas y unidades: «cuarenta y seis», «dieciséis», «veintidós», «seis».
        val decena = tokens.getOrNull(i)?.let { DECENAS[it] }
        if (decena != null) {
            total += decena
            i++
            consumio = true
            if (tokens.getOrNull(i) == "y") {
                val unidad = tokens.getOrNull(i + 1)?.let { UNIDADES[it] }
                if (unidad != null && unidad in 1..9) {
                    total += unidad
                    i += 2
                }
            }
            return ParNumero(total, i)
        }
        val especial = tokens.getOrNull(i)?.let { ESPECIALES[it] }
        if (especial != null) {
            total += especial
            i++
            return ParNumero(total, i)
        }
        val unidad = tokens.getOrNull(i)?.let { UNIDADES[it] }
        if (unidad != null) {
            // «cero» solo vale como número completo, no tras centenas.
            if (unidad == 0 && consumio) return ParNumero(total, i)
            total += unidad
            i++
            consumio = true
        }
        return if (consumio) ParNumero(total, i) else null
    }

    private val UNIDADES = mapOf(
        "cero" to 0, "un" to 1, "uno" to 1, "una" to 1, "dos" to 2, "tres" to 3,
        "cuatro" to 4, "cinco" to 5, "seis" to 6, "siete" to 7, "ocho" to 8, "nueve" to 9
    )
    private val ESPECIALES = mapOf(
        "diez" to 10, "once" to 11, "doce" to 12, "trece" to 13, "catorce" to 14,
        "quince" to 15, "dieciseis" to 16, "diecisiete" to 17, "dieciocho" to 18,
        "diecinueve" to 19, "veinte" to 20, "veintiuno" to 21, "veintidos" to 22,
        "veintitres" to 23, "veinticuatro" to 24, "veinticinco" to 25, "veintiseis" to 26,
        "veintisiete" to 27, "veintiocho" to 28, "veintinueve" to 29
    )
    private val DECENAS = mapOf(
        "treinta" to 30, "cuarenta" to 40, "cincuenta" to 50, "sesenta" to 60,
        "setenta" to 70, "ochenta" to 80, "noventa" to 90
    )
    private val CENTENAS = mapOf(
        "cien" to 100, "ciento" to 100, "doscientos" to 200, "doscientas" to 200,
        "trescientos" to 300, "trescientas" to 300, "cuatrocientos" to 400,
        "cuatrocientas" to 400, "quinientos" to 500, "quinientas" to 500,
        "seiscientos" to 600, "seiscientas" to 600, "setecientos" to 700,
        "setecientas" to 700, "ochocientos" to 800, "ochocientas" to 800,
        "novecientos" to 900, "novecientas" to 900
    )

    private fun esPalabraNumero(token: String): Boolean =
        token in UNIDADES || token in ESPECIALES || token in DECENAS ||
            token in CENTENAS || token == "mil"

    private fun esDigitos(token: String): Boolean =
        token.isNotEmpty() && token.all { it.isDigit() || it == '.' || it == ',' } &&
            token.any { it.isDigit() }

    // ----------------------------------------------------------- normalizar

    private fun tokenizar(texto: String): List<String> {
        var t = Normalizer.normalize(texto.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        t = t.replace("%", " por ciento ").replace("°", " grados ")
        t = t.replace(Regex("(?<=\\d),(?=\\d)"), ".")
        t = t.replace(Regex("[^a-z0-9. ]"), " ")
        t = " ${t.replace(Regex("\\s+"), " ").trim()} "

        // Alias ASR/siglas: solo para reconocer; la confirmación usa el nombre canónico.
        val alias = listOf(
            "efe efe be" to "ffb",
            "force feedback" to "ffb",
            "damper dinamico" to "amortiguacion por velocidad",
            "damper" to "amortiguacion",
            "spring" to "muelle",
            "torque" to "par",
            "shift light" to "luz de cambio",
            "road sensitivity" to "sensibilidad de carretera",
            "soft lock" to "limite suave",
            "leds" to "led",
            "lets" to "led",
            "por favor" to " ",
            "a ver" to " ",
            "me gustaria" to "quiero",
            "ponme" to "pon",
            "dejame" to "deja",
            "ajustame" to "ajusta",
            "subeme" to "sube",
            "bajame" to "baja",
            "quiero que" to "quiero"
        )
        for ((de, a) in alias) {
            t = t.replace(" $de ", " $a ")
        }
        val articulos = setOf("el", "la", "los", "las", "oye", "eh")
        return t.trim().split(" ").filter { it.isNotEmpty() && it !in articulos }
    }

    private fun contieneSecuencia(tokens: List<String>, secuencia: List<String>): Boolean {
        if (secuencia.isEmpty() || secuencia.size > tokens.size) return false
        for (i in 0..tokens.size - secuencia.size) {
            if (tokens.subList(i, i + secuencia.size) == secuencia) return true
        }
        return false
    }

    private fun esConsulta(tokens: List<String>): Boolean {
        val texto = tokens.joinToString(" ")
        return tokens.any { it in setOf("cuanto", "cuanta", "cuantos", "cuantas", "dime", "lee", "leer", "consulta") } ||
            texto.contains("como esta") || texto.contains("que valor") || texto.contains("a cuanto") ||
            texto.contains("como va") || texto.contains("como llevo") ||
            texto.contains("que tal va") || texto.contains("como tengo")
    }

    private fun bandaEcualizador(tokens: List<String>): Pair<Int, List<String>>? {
        val idx = tokens.indexOf("banda")
        if (idx < 0) return null
        val siguiente = tokens.getOrNull(idx + 1) ?: return null
        val ordinales = mapOf(
            "primera" to 1, "segunda" to 2, "tercera" to 3,
            "cuarta" to 4, "quinta" to 5, "sexta" to 6
        )
        val banda = ordinales[siguiente]
            ?: siguiente.toIntOrNull()
            ?: UNIDADES[siguiente]
            ?: return null
        if (banda !in 1..6) return null
        val resto = tokens.toMutableList()
        resto.removeAt(idx + 1)
        resto.removeAt(idx)
        return banda to resto
    }

    // -------------------------------------------------------------- resumen

    private fun resumen(acciones: List<VoiceAction>): String =
        acciones.joinToString(", ") { accion ->
            when (accion.tipo) {
                VoiceActionKind.CONSULTAR ->
                    accion.valorActual?.let {
                        "${accion.nombreCanonico}: ${fmt(it)}${sufijoUnidad(accion.unidad)}"
                    } ?: "Consultar ${accion.nombreCanonico.lowercase()}"
                VoiceActionKind.ACTIVAR -> "${accion.nombreCanonico} activado"
                VoiceActionKind.DESACTIVAR -> "${accion.nombreCanonico} desactivado"
                VoiceActionKind.RESTABLECER -> "${accion.nombreCanonico} restablecido al valor del perfil"
                VoiceActionKind.FORMA -> "${accion.nombreCanonico}: ${accion.valorTexto}"
                VoiceActionKind.FIJAR, VoiceActionKind.RELATIVO -> {
                    val objetivo = accion.valorObjetivo
                    if (objetivo != null) {
                        "${accion.nombreCanonico} a ${fmt(objetivo)}${sufijoUnidad(accion.unidad)}"
                    } else {
                        val delta = accion.delta ?: 0.0
                        val verbo = if (delta >= 0) "subir" else "bajar"
                        "$verbo ${accion.nombreCanonico.lowercase()} ${fmt(abs(delta))} puntos"
                    }
                }
            }
        }

    private fun sufijoUnidad(unidad: VoiceUnit): String = when (unidad) {
        VoiceUnit.PORCENTAJE -> " por ciento"
        VoiceUnit.GRADOS -> " grados"
        VoiceUnit.CELSIUS -> " grados"
        else -> ""
    }

    private fun nombreUnidad(unidad: VoiceUnit): String = when (unidad) {
        VoiceUnit.PORCENTAJE -> "por ciento"
        VoiceUnit.GRADOS -> "grados"
        VoiceUnit.INDICE -> "índice"
        VoiceUnit.NIVEL -> "nivel"
        else -> "su unidad"
    }

    private fun fmt(valor: Double): String =
        if (valor % 1.0 == 0.0) valor.toInt().toString()
        else valor.toString().replace('.', ',')

    private fun redondear(valor: Double): Double = valor.roundToInt().toDouble()
}
