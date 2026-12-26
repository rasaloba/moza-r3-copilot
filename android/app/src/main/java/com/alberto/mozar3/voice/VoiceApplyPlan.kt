package com.alberto.mozar3.voice

import kotlin.math.abs

/**
 * Plan de aplicación por voz (frente B5-3): lógica pura, sin BLE ni UI.
 *
 * Convierte el resultado de [ParameterVoiceParser] y de [CarVoiceResolver]
 * en una [VoiceApplyIntent] que el coordinador (MainActivity) ejecuta con
 * SafeApply. Esta capa es una **segunda puerta de seguridad** tras el
 * parser: aunque el parser diga «listo», aquí se vuelve a comprobar que el
 * parámetro tiene comando confirmado en la lista blanca, que el valor UI es
 * entero y está en rango oficial, y que los cambios grandes / invertir FFB /
 * la protección de manos (activarla también) no emiten una intención
 * aplicable hasta que el usuario diga «sí» explícito
 * ([VoiceApplyPlan.confirmar]). B6-1: un perfil de coche por voz jamás
 * trae invertir/protección (si se cuelan, se rechaza el perfil entero),
 * y una frase que mezcle un interruptor protegido con otros ajustes
 * también se rechaza: el interruptor se pide solo y se confirma solo.
 *
 * Reglas que nunca se rompen aquí:
 *  - Prohibidos por voz (calibración/recentrado, reset de fábrica, firmware/
 *    OTA, modo BLE, modo trabajo/Xbox/PC/USB, torque unlock, mapeo de
 *    botones y filtro FFB cmd12) se rechazan con mensaje, vengan del texto,
 *    de una acción construida a mano o dentro de un perfil de coche. El
 *    filtro cmd12 es probable y **solo lectura**: consultarlo sí, cambiarlo no.
 *  - Nunca adivinar: coche ambiguo o parámetro ambiguo = preguntar; la parte
 *    válida de una frase ambigua tampoco se aplica hasta desambiguar.
 *  - Fuera de rango no se capa en silencio: se ofrece el extremo y solo un
 *    «sí» lo convierte en intención aplicable.
 *  - Sin valor actual leído no se calcula un relativo ni se juzga un salto
 *    de fuerza/ángulo: se pide lectura previa ([VoiceApplyIntent.NecesitaLecturaPrevia]).
 *  - Nada se da por aplicado: la escritura real la hace SafeApply con
 *    snapshot, orden seguro y verificación por lectura. La escritura FFB
 *    validada en real (700 → 710 verificado leyendo → 700) no tuvo ack
 *    espejo fiable: verificar siempre leyendo, nunca por ack.
 *
 * Valores: siempre en unidad UI (%, grados totales, valor oficial), nunca en
 * crudo de cable. La conversión UI → cable es del transporte según las
 * escalas confirmadas: ángulo total/2, FFB/damper/fricción/velocidad/
 * inercia natural (cmd4) ×10, par y cmd19 ×1, EQ ×1, cmd12 solo lectura.
 */
enum class VoiceHardnessStep(val puntos: Int, val etiquetaEs: String) {
    UN_POCO(3, "un poco"),
    NORMAL(5, "normal"),
    MUCHO(10, "mucho"),

    /**
     * «A tope»: objetivo el extremo (100 más duro / 0 más blando), no un
     * salto fijo; [puntos] no se usa como delta en este paso y siempre
     * exige confirmación explícita (salvo ya estar en el extremo).
     */
    A_TOPE(100, "a tope"),
}

enum class VoiceHardnessDirection(val signo: Int, val etiquetaEs: String) {
    MAS_DURO(1, "más duro"),
    MAS_BLANDO(-1, "más blando"),
}

/** Un cambio concreto en unidad UI, listo para traducir a SafeApply. */
data class VoiceParamChange(
    val idVoz: String,
    /** Id canónico para SafeApply/transporte; null = sin comando confirmado. */
    val idSafeApply: String?,
    val nombreCanonico: String,
    /** Valor destino en unidad UI; null si es forma/consulta sin valor. */
    val valorUi: Int?,
    val valorTexto: String? = null,
    val valorActualUi: Int? = null,
    val deltaUi: Int? = null,
    val unidad: VoiceUnit = VoiceUnit.SIN_UNIDAD,
    val tipo: VoiceActionKind = VoiceActionKind.FIJAR,
    val requiereConfirmacion: Boolean = false,
    val motivosConfirmacion: List<String> = emptyList(),
) {
    /** Par (id, valor UI) para el mapa destino de SafeApply, si es aplicable. */
    val destinoSafeApply: Pair<String, Int>?
        get() = if (idSafeApply != null && valorUi != null) idSafeApply to valorUi else null
}

/**
 * Perfil de coche ya resuelto a valores UI por id SafeApply. Lo construye el
 * coordinador desde `CarProfile.base`; los datos informativos (filtro FFB,
 * sensibilidad de carretera, curva FFB, fuerza del límite suave) **no** van
 * en [valoresUiPorIdSafeApply]: se listan en [excluidosInformativos] para
 * avisar de que no se escriben. Si un id desconocido o prohibido se cuela
 * en el mapa, el plan rechaza el perfil entero sin aplicar nada.
 */
data class VoiceCarProfileTarget(
    /** Id de perfil estable, p. ej. "ac:ferrari-f40" / "acc:..." */
    val perfilId: String,
    val nombreEs: String,
    val juego: CarGame,
    val valoresUiPorIdSafeApply: Map<String, Int>,
    val excluidosInformativos: List<String> = emptyList(),
)

/** Estado que el coordinador conoce al planificar (lecturas reales, no supuestas). */
data class VoiceApplyContext(
    /** Valores actuales leídos, por id de voz (p. ej. "ffb_juego" → 70). */
    val valoresActualesUiPorIdVoz: Map<String, Int> = emptyMap(),
    /** Valores actuales leídos, por id SafeApply (p. ej. "gameFfbPercent" → 70). */
    val valoresActualesUiPorIdSafeApply: Map<String, Int> = emptyMap(),
    /** FFB actual leído en %; si null se busca en los mapas anteriores. */
    val ffbActualUi: Int? = null,
    val conectadoBle: Boolean = true,
    /** true si SafeApply tiene snapshot que deshacer; false = nada que deshacer. */
    val hayDeshacer: Boolean? = null,
    /** Motivos por los que deshacer también debe confirmarse (si se conocen). */
    val motivosConfirmacionDeshacer: List<String> = emptyList(),
    /** Offset de dureza acumulado del coche/clase/global, en puntos (-30..+20). */
    val offsetDurezaActualPuntos: Int? = null,
    /**
     * Solo true cuando el usuario ya dijo «sí» a esta misma intención por
     * otra vía. El flujo normal es [VoiceApplyPlan.confirmar]; no usar para
     * saltarse la pregunta.
     */
    val confirmacionPreviaAceptada: Boolean = false,
)

sealed interface VoiceApplyIntent {
    val mensaje: String

    /** true solo si el coordinador puede pasarla ya a SafeApply. */
    val esAplicable: Boolean get() = false

    /** true si ejecutarla escribiría en el R3 (vía SafeApply). */
    val escribe: Boolean get() = esAplicable

    data class AplicarParametros(
        val cambios: List<VoiceParamChange>,
        val requiereConfirmacion: Boolean = false,
        val motivosConfirmacion: List<String> = emptyList(),
        override val mensaje: String,
    ) : VoiceApplyIntent {
        override val esAplicable: Boolean
            get() = !requiereConfirmacion && cambios.isNotEmpty() &&
                cambios.all { it.destinoSafeApply != null }

        /** Mapa destino id SafeApply → valor UI para `SafeApply.apply`. */
        val targetSafeApply: Map<String, Int>
            get() = cambios.mapNotNull { it.destinoSafeApply }.toMap()
    }

    data class AplicarPerfilCoche(
        val entry: CarVoiceEntry,
        val perfil: VoiceCarProfileTarget,
        val cambios: List<VoiceParamChange>,
        val requiereConfirmacion: Boolean = false,
        val motivosConfirmacion: List<String> = emptyList(),
        override val mensaje: String,
    ) : VoiceApplyIntent {
        override val esAplicable: Boolean
            get() = !requiereConfirmacion && cambios.isNotEmpty() &&
                cambios.all { it.destinoSafeApply != null }

        val targetSafeApply: Map<String, Int>
            get() = cambios.mapNotNull { it.destinoSafeApply }.toMap()
    }

    /** «Más duro/blando»: offset en puntos sobre el FFB leído. */
    data class AjustarDureza(
        val direccion: VoiceHardnessDirection,
        val paso: VoiceHardnessStep,
        val ffbActualUi: Int,
        val ffbObjetivoUi: Int,
        val deltaPuntos: Int,
        /** objetivo/actual si actual > 0; null si se parte de 0 (solo offset). */
        val multiplicador: Double?,
        val offsetAnteriorPuntos: Int? = null,
        /** Offset acumulado que pediría el paso, sin capar. */
        val offsetPedidoPuntos: Int? = null,
        /** Offset acumulado resultante ya dentro de -30..+20. */
        val offsetNuevoPuntos: Int? = null,
        val requiereConfirmacion: Boolean = false,
        val motivosConfirmacion: List<String> = emptyList(),
        override val mensaje: String,
    ) : VoiceApplyIntent {
        override val esAplicable: Boolean get() = !requiereConfirmacion

        val cambio: VoiceParamChange
            get() = VoiceParamChange(
                idVoz = "ffb_juego",
                idSafeApply = "gameFfbPercent",
                nombreCanonico = "Fuerza FFB del juego",
                valorUi = ffbObjetivoUi,
                valorActualUi = ffbActualUi,
                deltaUi = deltaPuntos,
                unidad = VoiceUnit.PORCENTAJE,
                tipo = VoiceActionKind.RELATIVO,
                requiereConfirmacion = requiereConfirmacion,
                motivosConfirmacion = motivosConfirmacion,
            )

        val targetSafeApply: Map<String, Int>
            get() = mapOf("gameFfbPercent" to ffbObjetivoUi)
    }

    data class Deshacer(
        val requiereConfirmacion: Boolean = false,
        val motivosConfirmacion: List<String> = emptyList(),
        override val mensaje: String =
            "Deshago el último cambio verificado y lo compruebo leyendo el R3.",
    ) : VoiceApplyIntent {
        override val esAplicable: Boolean get() = !requiereConfirmacion
    }

    /** Consultar sin escribir: el coordinador lee y responde. */
    data class Consultar(
        val idsVoz: List<String>,
        val idsSafeApply: List<String>,
        val valoresConocidosUi: Map<String, Int> = emptyMap(),
        override val mensaje: String,
    ) : VoiceApplyIntent

    /**
     * Hay intención, pero **no es aplicable** hasta un «sí» explícito vía
     * [VoiceApplyPlan.confirmar]. El coordinador guarda esta intención,
     * pregunta [pregunta] y pone la expectativa de confirmación.
     */
    data class PendienteConfirmacion(
        val intencionPendiente: VoiceApplyIntent,
        val pregunta: String,
        val motivos: List<String>,
        override val mensaje: String = pregunta,
    ) : VoiceApplyIntent

    data class PreguntarParametros(
        val pregunta: String,
        val opciones: List<VoiceOption>,
        /** Parte válida de la frase: se replanifica tras elegir, no se aplica ya. */
        val accionesValidasPendientes: List<VoiceAction> = emptyList(),
        override val mensaje: String = pregunta,
    ) : VoiceApplyIntent

    data class PreguntarCoches(
        val pregunta: String,
        val opciones: List<CarVoiceEntry>,
        val totalCandidatos: Int,
        override val mensaje: String = pregunta,
    ) : VoiceApplyIntent

    /** Falta leer el valor actual para calcular/juzgar el cambio. No escribir. */
    data class NecesitaLecturaPrevia(
        val idsVoz: List<String>,
        val idsSafeApply: List<String>,
        val accionesPendientes: List<VoiceAction> = emptyList(),
        val motivo: String,
        override val mensaje: String,
    ) : VoiceApplyIntent

    /** Sin BLE: no se aplica ni se da por aplicado; al reconectar, replanificar. */
    data class PendienteSinConexion(
        val intencionPendiente: VoiceApplyIntent?,
        override val mensaje: String =
            "No estoy conectado al volante; no aplico nada ni lo doy por aplicado. " +
                "Al conectar, pídemelo otra vez y lo leo antes de cambiarlo.",
    ) : VoiceApplyIntent

    /** «Más duro» en el tope (o «más blando» en 0): no se escribe nada. */
    data class Saturado(
        val direccion: VoiceHardnessDirection,
        val ffbActualUi: Int,
        val ffbPedidoUi: Int,
        override val mensaje: String,
    ) : VoiceApplyIntent

    data class Rechazado(
        val motivo: String,
        override val mensaje: String,
    ) : VoiceApplyIntent

    data class Cancelado(
        override val mensaje: String = "Cancelado. No he cambiado nada.",
    ) : VoiceApplyIntent

    /** Ayuda/guardar: lo resuelve otra capa, sin escribir en el R3. */
    data class Informativo(override val mensaje: String) : VoiceApplyIntent

    data class NoEntendido(override val mensaje: String) : VoiceApplyIntent
}

object VoiceApplyPlan {

    /**
     * Id de voz → id canónico SafeApply/transporte, solo parámetros con
     * comando confirmado en la lista blanca de base. Todo id de voz que no
     * esté aquí (LED ESX, curvas de pedal, estado LED, desactivar FFB [254],
     * límite suave fuerza, ganancias main...) se rechaza en esta capa aunque
     * el parser lo entienda: sin comando confirmado no hay intención aplicable.
     *
     * Ojo inercia: "naturalInertia" es la inercia natural cmd4 ×10
     * (3000 crudo = 300) y "steeringWheelInertia" es cmd19 ×1 (100). El
     * coordinador debe comprobar que el transporte mapea así antes de
     * cablear la voz; los alias históricos mechanicalInertia/naturalInertia
     * del transporte apuntaban al revés.
     */
    val ID_SAFE_APPLY_POR_ID_VOZ: Map<String, String> = mapOf(
        "angulo_limite" to "steeringAngleDegreesTotal",
        "angulo_juego" to "gameSteeringAngleDegreesTotal",
        "ffb_juego" to "gameFfbPercent",
        "par_maximo" to "maximumTorquePercent",
        "inercia_natural" to "naturalInertia",
        "inercia_mecanica" to "steeringWheelInertia",
        "amortiguacion" to "damperPercent",
        "friccion" to "frictionPercent",
        "muelle_centrado" to "springPercent",
        "velocidad_maxima" to "maxSteeringSpeed",
        "amortiguacion_velocidad" to "speedDependentDampingPercent",
        "limite_suave_rigidez" to "softLimitStiffness",
        "invertir_ffb" to "ffbReversed",
        "proteccion_manos" to "safeDriving",
        "eq_banda_1" to "eqBand1",
        "eq_banda_2" to "eqBand2",
        "eq_banda_3" to "eqBand3",
        "eq_banda_4" to "eqBand4",
        "eq_banda_5" to "eqBand5",
        "eq_banda_6" to "eqBand6",
    )

    private val ID_VOZ_POR_ID_SAFE_APPLY: Map<String, String> =
        ID_SAFE_APPLY_POR_ID_VOZ.entries.associate { (voz, safe) -> safe to voz }

    /**
     * Interruptores protegidos (B6-1): solo una frase explícita que los
     * pida solos, con «sí», puede tocarlos; nunca un perfil ni una
     * frase mezclada con otros ajustes.
     */
    val IDS_VOZ_INTERRUPTORES_PROTEGIDOS: Set<String> =
        setOf("invertir_ffb", "proteccion_manos")
    val IDS_SAFE_INTERRUPTORES_PROTEGIDOS: Set<String> =
        setOf("ffbReversed", "safeDriving")

    /** Ids que jamás se aplican por voz, aunque aparezcan en un perfil. */
    val IDS_PROHIBIDOS_VOZ: Set<String> = setOf(
        "filtro_ffb", "sensibilidad_carretera",
        "calibracion", "reset", "firmware", "modo_ble", "modo_trabajo",
    )

    private const val NOTA_VERIFICACION =
        "Se verificará leyendo el R3; sin lectura que coincida no se da por aplicado."

    // ------------------------------------------------------------------ API

    /**
     * Atajo texto → intención: detecta prohibidos, parsea y planifica.
     * Los valores actuales del [contexto] se fusionan en el contexto de
     * parseo si este no los trae, para que los relativos resuelvan objetivo.
     */
    fun planTexto(
        texto: String,
        contextoParse: VoiceParseContext = VoiceParseContext(),
        contexto: VoiceApplyContext = VoiceApplyContext(),
    ): VoiceApplyIntent {
        val motivoProhibido = detectarProhibido(texto)
        if (motivoProhibido != null) {
            // El filtro cmd12 solo se puede consultar (solo lectura).
            if (motivoProhibido == "filtro_solo_lectura" && esConsultaTexto(texto)) {
                return VoiceApplyIntent.Consultar(
                    idsVoz = listOf("filtro_ffb"),
                    idsSafeApply = emptyList(),
                    mensaje = "Consulto el filtro FFB sin cambiar nada: es el probable " +
                        "cmd12 y solo se puede leer, no escribir.",
                )
            }
            return rechazadoProhibido(motivoProhibido)
        }
        val parseFusionado = contextoParse.copy(
            valoresActuales = contexto.valoresActualesUiPorIdVoz
                .mapValues { it.value.toDouble() } + contextoParse.valoresActuales,
            conectadoBle = contextoParse.conectadoBle && contexto.conectadoBle,
        )
        val resultado = ParameterVoiceParser.parse(texto, parseFusionado)
        return planParametros(resultado, textoOriginal = texto, contexto = contexto)
    }

    /** Resultado del parser de parámetros → intención. */
    fun planParametros(
        resultado: ParameterVoiceResult,
        textoOriginal: String? = null,
        contexto: VoiceApplyContext = VoiceApplyContext(),
    ): VoiceApplyIntent {
        // Segunda puerta también sobre el texto: «filtro a cuarenta» debe
        // rechazarse como prohibido, no quedarse en ambiguo/no disponible.
        if (textoOriginal != null) {
            detectarProhibido(textoOriginal)?.let { motivo ->
                if (!(motivo == "filtro_solo_lectura" &&
                        resultado is ParameterVoiceResult.Consulta)
                ) {
                    return rechazadoProhibido(motivo)
                }
            }
        }
        return when (resultado) {
            is ParameterVoiceResult.ListoParaAplicar -> construirAplicar(
                acciones = resultado.acciones,
                contexto = contexto,
                verificarSalto = resultado.verificarSaltoAntesDeAplicar,
            )
            is ParameterVoiceResult.NecesitaConfirmacion -> construirAplicar(
                acciones = resultado.acciones,
                contexto = contexto,
                motivosExtra = listOf(resultado.motivo),
                preguntaForzada = resultado.pregunta,
            )
            is ParameterVoiceResult.Ambiguo -> VoiceApplyIntent.PreguntarParametros(
                pregunta = resultado.pregunta,
                opciones = resultado.opciones,
                accionesValidasPendientes = resultado.accionesValidas,
                mensaje = resultado.mensaje,
            )
            is ParameterVoiceResult.FueraDeRango -> construirAplicar(
                acciones = resultado.accionesValidas + resultado.accionOfrecida,
                contexto = contexto,
                motivosExtra = listOf("valor fuera de rango: se ofrece el extremo"),
                preguntaForzada = resultado.mensaje,
            )
            is ParameterVoiceResult.Consulta -> consultar(resultado.acciones, contexto)
            is ParameterVoiceResult.PendienteSinBle -> VoiceApplyIntent.PendienteSinConexion(
                intencionPendiente = construirAplicar(
                    acciones = resultado.acciones,
                    contexto = contexto.copy(conectadoBle = true),
                ),
                mensaje = resultado.mensaje,
            )
            is ParameterVoiceResult.NoDisponible ->
                if (resultado.parametroId in setOf("filtro_ffb", "sensibilidad_carretera")) {
                    rechazadoProhibido("filtro_solo_lectura")
                } else {
                    VoiceApplyIntent.Rechazado("no_disponible", resultado.mensaje)
                }
            is ParameterVoiceResult.Rechazado ->
                VoiceApplyIntent.Rechazado(resultado.motivo, resultado.mensaje)
            is ParameterVoiceResult.NoEntendido ->
                VoiceApplyIntent.NoEntendido(resultado.mensaje)
            is ParameterVoiceResult.ComandoGeneral -> when (resultado.comando) {
                VoiceGeneralCommand.DESHACER -> planDeshacer(contexto)
                VoiceGeneralCommand.MAS_DURO -> planMasDuroBlando(
                    VoiceHardnessDirection.MAS_DURO,
                    pasoDesdeTexto(textoOriginal ?: ""),
                    contexto,
                )
                VoiceGeneralCommand.MAS_BLANDO -> planMasDuroBlando(
                    VoiceHardnessDirection.MAS_BLANDO,
                    pasoDesdeTexto(textoOriginal ?: ""),
                    contexto,
                )
                VoiceGeneralCommand.GUARDAR -> VoiceApplyIntent.Informativo(
                    "Guardar el ajuste lo hace la capa de perfiles: te preguntará " +
                        "si es para este coche, su clase o todos. No escribo en el R3."
                )
                VoiceGeneralCommand.AYUDA -> VoiceApplyIntent.Informativo(resultado.mensaje)
                VoiceGeneralCommand.CANCELAR -> VoiceApplyIntent.Cancelado(resultado.mensaje)
            }
        }
    }

    /** Opción elegida tras desambiguar un parámetro (con la parte válida previa). */
    fun planOpcionParametro(
        opcion: VoiceOption?,
        contextoParse: VoiceParseContext = VoiceParseContext(),
        contexto: VoiceApplyContext = VoiceApplyContext(),
        accionesValidasPrevias: List<VoiceAction> = emptyList(),
    ): VoiceApplyIntent {
        val accion = opcion?.accion ?: return VoiceApplyIntent.PreguntarParametros(
            pregunta = "No ha casado ninguna opción. Dime el número o el nombre, " +
                "por ejemplo «la natural» o «la segunda».",
            opciones = emptyList(),
            accionesValidasPendientes = accionesValidasPrevias,
        )
        val validado = ParameterVoiceParser.validarAcciones(
            accionesValidasPrevias + accion,
            contextoParse.copy(
                valoresActuales = contexto.valoresActualesUiPorIdVoz
                    .mapValues { it.value.toDouble() } + contextoParse.valoresActuales,
                conectadoBle = contextoParse.conectadoBle && contexto.conectadoBle,
            ),
        )
        return planParametros(validado, textoOriginal = null, contexto = contexto)
    }

    /** Resultado del resolver de coches → intención. Nunca adivina el ambiguo. */
    fun planCoche(
        resultado: CarVoiceResult,
        perfil: VoiceCarProfileTarget?,
        contexto: VoiceApplyContext = VoiceApplyContext(),
    ): VoiceApplyIntent = when (resultado) {
        is CarVoiceResult.Resolved -> planCocheResuelto(resultado.entry, perfil, contexto)
        is CarVoiceResult.NeedsDisambiguation -> VoiceApplyIntent.PreguntarCoches(
            pregunta = resultado.promptEs,
            opciones = resultado.options,
            totalCandidatos = resultado.totalCandidates,
        )
        is CarVoiceResult.NotFound -> VoiceApplyIntent.NoEntendido(resultado.promptEs)
    }

    fun planCocheResuelto(
        entry: CarVoiceEntry,
        perfil: VoiceCarProfileTarget?,
        contexto: VoiceApplyContext = VoiceApplyContext(),
    ): VoiceApplyIntent {
        if (perfil == null) {
            return VoiceApplyIntent.Rechazado(
                motivo = "perfil_no_cargado",
                mensaje = "He reconocido ${entry.spokenConfirmationEs}, pero su perfil " +
                    "aún no está cargado; no aplico nada a ciegas.",
            )
        }
        // entry.id usa guion ("ac-...") y el perfil dos puntos ("ac:...").
        val idEsperado = entry.id.replaceFirst("-", ":")
        if (perfil.perfilId != idEsperado || perfil.juego != entry.game) {
            return VoiceApplyIntent.Rechazado(
                motivo = "perfil_no_coincide",
                mensaje = "El perfil cargado (${perfil.perfilId}) no coincide con el " +
                    "coche reconocido ($idEsperado); no aplico nada.",
            )
        }
        if (perfil.valoresUiPorIdSafeApply.isEmpty()) {
            return VoiceApplyIntent.Rechazado(
                motivo = "perfil_vacio",
                mensaje = "El perfil de ${perfil.nombreEs} no trae valores aplicables; no aplico nada.",
            )
        }
        // B6-1: invertir/protección nunca viajan en un perfil, aunque el
        // mapa los traiga y el usuario confirmara el perfil en bloque.
        perfil.valoresUiPorIdSafeApply.keys
            .firstOrNull { it in IDS_SAFE_INTERRUPTORES_PROTEGIDOS }
            ?.let { idProtegido ->
                return VoiceApplyIntent.Rechazado(
                    motivo = "perfil_interruptor_protegido",
                    mensaje = "El perfil trae «$idProtegido» (invertir FFB / " +
                        "protección de manos), que nunca se aplica desde un " +
                        "perfil; no aplico el perfil. Pídelo solo, por su " +
                        "nombre, si quieres cambiarlo.",
                )
            }
        val cambios = mutableListOf<VoiceParamChange>()
        for ((idSafeApply, valorUi) in perfil.valoresUiPorIdSafeApply) {
            val idVoz = ID_VOZ_POR_ID_SAFE_APPLY[idSafeApply]
                ?: return VoiceApplyIntent.Rechazado(
                    motivo = "perfil_id_no_permitido",
                    mensaje = "El perfil trae «$idSafeApply», que no está en la lista " +
                        "blanca de voz (filtro, curva o dato informativo); no aplico el perfil.",
                )
            val def = ParameterVoiceParser.definicion(idVoz)
            val actual = contexto.valoresActualesUiPorIdSafeApply[idSafeApply]
                ?: contexto.valoresActualesUiPorIdVoz[idVoz]
            validarValorUi(idVoz, def?.nombreCanonico ?: idVoz, valorUi)?.let { return it }
            cambios += VoiceParamChange(
                idVoz = idVoz,
                idSafeApply = idSafeApply,
                nombreCanonico = def?.nombreCanonico ?: idVoz,
                valorUi = valorUi,
                valorActualUi = actual,
                deltaUi = actual?.let { valorUi - it },
                unidad = def?.unidad ?: VoiceUnit.SIN_UNIDAD,
            )
        }
        val motivos = motivosConfirmacion(cambios).toMutableList()
        if (cambios.size >= 6) {
            motivos += "se cambian ${cambios.size} parámetros a la vez"
        }
        val excluidos = if (perfil.excluidosInformativos.isEmpty()) "" else
            " solo informativo, no se escribe: ${perfil.excluidosInformativos.joinToString(", ")}."
        val resumen = "Perfil de ${perfil.nombreEs} " +
            "(${if (perfil.juego == CarGame.ACC) "Competizione" else "Assetto Corsa"}): " +
            "${cambios.size} ajustes.$excluidos $NOTA_VERIFICACION"
        val aplicar = VoiceApplyIntent.AplicarPerfilCoche(
            entry = entry,
            perfil = perfil,
            cambios = cambios.map { cambio ->
                val propios = motivosConfirmacion(listOf(cambio))
                cambio.copy(
                    requiereConfirmacion = propios.isNotEmpty(),
                    motivosConfirmacion = propios,
                )
            },
            requiereConfirmacion = motivos.isNotEmpty(),
            motivosConfirmacion = motivos.distinct(),
            mensaje = resumen,
        )
        return envolverSegunContexto(aplicar, contexto) {
            "¿Seguro? $resumen Di sí o no."
        }
    }

    /** Respuesta a «¿cuál?» de coches: si no casa exactamente una, se repregunta. */
    fun planRespuestaCoche(
        texto: String,
        opciones: List<CarVoiceEntry>,
        perfilProvider: (CarVoiceEntry) -> VoiceCarProfileTarget?,
        contexto: VoiceApplyContext = VoiceApplyContext(),
    ): VoiceApplyIntent {
        val elegido = CarVoiceResolver.resolveDisambiguationAnswer(texto, opciones)
            ?: return VoiceApplyIntent.PreguntarCoches(
                pregunta = "No ha casado ninguna opción. Dime el número, el juego " +
                    "o el sufijo, por ejemplo «el segundo» o «de Competizione».",
                opciones = opciones,
                totalCandidatos = opciones.size,
            )
        return planCocheResuelto(elegido, perfilProvider(elegido), contexto)
    }

    /**
     * «Más duro/blando» como offset en puntos sobre el FFB **leído**
     * (un poco +3, normal +5, mucho +10; mismos pasos que HardnessStep).
     * Sin lectura no se inventa el punto de partida. Si pediría pasar de
     * 100 se avisa de saturación/clipping y el extremo solo se aplica tras
     * «sí»; ya en 100 no se escribe nada.
     */
    fun planMasDuroBlando(
        direccion: VoiceHardnessDirection,
        paso: VoiceHardnessStep = VoiceHardnessStep.NORMAL,
        contexto: VoiceApplyContext = VoiceApplyContext(),
    ): VoiceApplyIntent {
        val actual = contexto.ffbActualUi
            ?: contexto.valoresActualesUiPorIdVoz["ffb_juego"]
            ?: contexto.valoresActualesUiPorIdSafeApply["gameFfbPercent"]
            ?: return VoiceApplyIntent.NecesitaLecturaPrevia(
                idsVoz = listOf("ffb_juego"),
                idsSafeApply = listOf("gameFfbPercent"),
                motivo = "falta el FFB actual leído",
                mensaje = "Primero leo la fuerza actual del R3 y luego la " +
                    "${if (direccion == VoiceHardnessDirection.MAS_DURO) "subo" else "bajo"}; " +
                    "sin lectura no adivino el punto de partida.",
            )
        if (actual !in 0..100) {
            return VoiceApplyIntent.Rechazado(
                motivo = "lectura_ffb_invalida",
                mensaje = "La fuerza leída ($actual %) no es válida; no aplico nada.",
            )
        }
        if (paso == VoiceHardnessStep.A_TOPE) {
            // «Más duro a tope» = extremo, cambio grande: siempre tras
            // «sí» explícito; ya en el extremo no se escribe nada.
            val objetivo = if (direccion == VoiceHardnessDirection.MAS_DURO) 100 else 0
            if (actual == objetivo) {
                return VoiceApplyIntent.Saturado(
                    direccion = direccion,
                    ffbActualUi = actual,
                    ffbPedidoUi = objetivo,
                    mensaje = "Ya estás a tope: la fuerza está al $actual % y " +
                        "no escribo nada.",
                )
            }
            val deltaReal = objetivo - actual
            val offsetAnteriorTope = contexto.offsetDurezaActualPuntos
            val offsetPedidoTope = offsetAnteriorTope?.plus(deltaReal)
            val offsetNuevoTope = offsetPedidoTope?.coerceIn(-30, 20)
            val motivosTope = mutableListOf(
                "a tope es un cambio grande: fuerza de $actual % a $objetivo %"
            )
            if (offsetPedidoTope != null && offsetPedidoTope !in -30..20) {
                motivosTope += "tu ajuste acumulado pediría $offsetPedidoTope " +
                    "puntos y su rango es -30..+20"
            }
            val intencionTope = VoiceApplyIntent.AjustarDureza(
                direccion = direccion,
                paso = paso,
                ffbActualUi = actual,
                ffbObjetivoUi = objetivo,
                deltaPuntos = deltaReal,
                multiplicador = if (actual > 0) objetivo.toDouble() / actual else null,
                offsetAnteriorPuntos = offsetAnteriorTope,
                offsetPedidoPuntos = offsetPedidoTope,
                offsetNuevoPuntos = offsetNuevoTope,
                requiereConfirmacion = true,
                motivosConfirmacion = motivosTope,
                mensaje = "${direccion.etiquetaEs.replaceFirstChar { it.uppercase() }} " +
                    "a tope: fuerza FFB de $actual % a $objetivo %. " +
                    NOTA_VERIFICACION,
            )
            return envolverSegunContexto(intencionTope, contexto) {
                "¿Seguro? ${intencionTope.mensaje} Di sí o no."
            }
        }
        val delta = direccion.signo * paso.puntos
        val pedido = actual + delta
        val offsetAnterior = contexto.offsetDurezaActualPuntos
        val offsetPedido = offsetAnterior?.plus(delta)
        val offsetNuevo = offsetPedido?.coerceIn(-30, 20)

        fun dureza(objetivo: Int, motivos: List<String>): VoiceApplyIntent.AjustarDureza {
            val multiplicador = if (actual > 0) objetivo.toDouble() / actual else null
            val offsetTexto = if (offsetNuevo != null) {
                " Tu ajuste acumulado quedaría en ${if (offsetNuevo >= 0) "+" else ""}$offsetNuevo puntos."
            } else {
                ""
            }
            return VoiceApplyIntent.AjustarDureza(
                direccion = direccion,
                paso = paso,
                ffbActualUi = actual,
                ffbObjetivoUi = objetivo,
                deltaPuntos = objetivo - actual,
                multiplicador = multiplicador,
                offsetAnteriorPuntos = offsetAnterior,
                offsetPedidoPuntos = offsetPedido,
                offsetNuevoPuntos = offsetNuevo,
                requiereConfirmacion = motivos.isNotEmpty(),
                motivosConfirmacion = motivos,
                mensaje = "${direccion.etiquetaEs.replaceFirstChar { it.uppercase() }} " +
                    "(${paso.etiquetaEs}): fuerza FFB de $actual % a $objetivo %." +
                    "$offsetTexto $NOTA_VERIFICACION",
            )
        }

        if (pedido > 100) {
            if (actual >= 100) {
                return VoiceApplyIntent.Saturado(
                    direccion = direccion,
                    ffbActualUi = actual,
                    ffbPedidoUi = pedido,
                    mensaje = "Ya estás al 100 % de fuerza: no puedo subir más sin " +
                        "saturar (clipping) y no escribo nada. Más dureza sería subir " +
                        "la ganancia en el juego o aplicar el perfil reservando margen al 90 %.",
                )
            }
            val motivos = listOf("saturación: pediría $pedido % y el tope es 100 %")
            return envolverSegunContexto(dureza(100, motivos), contexto) {
                "Eso pediría $pedido % y saturaría: el tope es 100 %. " +
                    "¿Lo dejo en 100 %? Di sí o no."
            }
        }
        if (pedido < 0) {
            if (actual <= 0) {
                return VoiceApplyIntent.Saturado(
                    direccion = direccion,
                    ffbActualUi = actual,
                    ffbPedidoUi = pedido,
                    mensaje = "La fuerza ya está a 0 %: no puedo bajarla más y no escribo nada.",
                )
            }
            val motivos = listOf("pediría $pedido % y el mínimo es 0 %")
            return envolverSegunContexto(dureza(0, motivos), contexto) {
                "Eso pediría $pedido % y el mínimo es 0 %. ¿Lo dejo a 0 %? Di sí o no."
            }
        }
        val motivos = mutableListOf<String>()
        if (pedido == 100) motivos += "dejar la fuerza FFB al máximo"
        if (offsetPedido != null && offsetPedido !in -30..20) {
            motivos += "tu ajuste acumulado pediría $offsetPedido puntos " +
                "y su rango es -30..+20"
        }
        return envolverSegunContexto(dureza(pedido, motivos), contexto) {
            "¿Seguro? ${dureza(pedido, motivos).mensaje} Di sí o no."
        }
    }

    fun planDeshacer(
        contexto: VoiceApplyContext = VoiceApplyContext(),
    ): VoiceApplyIntent {
        if (contexto.hayDeshacer == false) {
            return VoiceApplyIntent.Rechazado(
                motivo = "nada_que_deshacer",
                mensaje = "No hay ningún cambio verificado que deshacer.",
            )
        }
        val deshacer = VoiceApplyIntent.Deshacer(
            requiereConfirmacion = contexto.motivosConfirmacionDeshacer.isNotEmpty(),
            motivosConfirmacion = contexto.motivosConfirmacionDeshacer,
        )
        return envolverSegunContexto(deshacer, contexto) {
            "¿Seguro? Deshago el último cambio verificado. Di sí o no."
        }
    }

    /**
     * Respuesta a una [VoiceApplyIntent.PendienteConfirmacion]. Solo un «sí»
     * explícito emite la intención aplicable; «no»/cancelar no cambia nada y
     * no entender repregunta sin aplicar. Un prohibido colado en la intención
     * pendiente se rechaza aunque digan «sí».
     */
    fun confirmar(
        pendiente: VoiceApplyIntent.PendienteConfirmacion,
        respuesta: VoiceConfirmationAnswer,
        contexto: VoiceApplyContext = VoiceApplyContext(),
    ): VoiceApplyIntent = when (respuesta) {
        VoiceConfirmationAnswer.NO, VoiceConfirmationAnswer.CANCELAR ->
            VoiceApplyIntent.Cancelado()
        VoiceConfirmationAnswer.NO_ENTENDIDO -> pendiente.copy(
            pregunta = "No he entendido la respuesta. ${pendiente.pregunta}",
            mensaje = "No he entendido la respuesta. ${pendiente.pregunta}",
        )
        VoiceConfirmationAnswer.SI -> {
            val confirmada = confirmarIntencion(pendiente.intencionPendiente)
                ?: return VoiceApplyIntent.Rechazado(
                    motivo = "confirmacion_no_aplicable",
                    mensaje = "Eso no se puede aplicar aunque confirmes; no he cambiado nada.",
                )
            if (!contexto.conectadoBle) {
                VoiceApplyIntent.PendienteSinConexion(confirmada)
            } else {
                confirmada
            }
        }
    }

    fun confirmarTexto(
        pendiente: VoiceApplyIntent.PendienteConfirmacion,
        texto: String,
        contexto: VoiceApplyContext = VoiceApplyContext(),
    ): VoiceApplyIntent =
        confirmar(pendiente, ParameterVoiceParser.parseConfirmation(texto), contexto)

    /** Paso de dureza dicho en la frase; sin marca = normal. */
    fun pasoDesdeTexto(texto: String): VoiceHardnessStep {
        val normalizado = ParameterVoiceParser.normalizar(texto)
        val tokens = normalizado.split(" ")
        return when {
            normalizado.contains("a tope") || tokens.contains("tope") ||
                normalizado.contains("al maximo") ->
                VoiceHardnessStep.A_TOPE
            tokens.any {
                it in setOf("mucho", "muchisimo", "bastante", "mogollon", "monton")
            } -> VoiceHardnessStep.MUCHO
            tokens.any {
                it in setOf(
                    "poco", "algo", "ligeramente", "pelin", "pelito",
                    "poquito", "pizca", "toque"
                )
            } -> VoiceHardnessStep.UN_POCO
            else -> VoiceHardnessStep.NORMAL
        }
    }

    /**
     * Motivo prohibido si el texto pide algo que nunca va por voz.
     * Límites de palabra (secuencia de tokens), nunca subcadenas.
     */
    fun detectarProhibido(texto: String): String? {
        val tokens = ParameterVoiceParser.normalizar(texto)
            .split(" ").filter { it.isNotEmpty() }
        fun contiene(vararg frases: String): Boolean = frases.any { frase ->
            val secuencia = frase.split(" ")
            secuencia.size <= tokens.size &&
                (0..tokens.size - secuencia.size).any { i ->
                    tokens.subList(i, i + secuencia.size) == secuencia
                }
        }
        return when {
            contiene(
                "calibra", "calibracion", "calibrar", "calibrame", "calibrarlo",
                "recentra", "recentrado", "recentrar", "recentrame",
                // normalizar quita artículos: «centra el volante» llega
                // como «centra volante».
                "centra volante", "centrar volante", "volante recto",
            ) -> "calibracion"
            contiene(
                "valores de fabrica", "de fabrica", "reset", "resetea",
                "resetear", "restablece todo", "restaura todo",
                "ajustes de fabrica",
            ) -> "reset_fabrica"
            contiene(
                "firmware", "ota", "actualiza volante", "actualizar volante",
                "actualiza base", "actualizar base",
            ) -> "firmware"
            contiene("modo ble", "ble", "bluetooth") -> "modo_ble"
            contiene(
                "modo xbox", "modo pc", "modo de trabajo", "modo trabajo",
                "modo usb", "compatibilidad", "a xbox", "en xbox",
            ) -> "modo_trabajo"
            // «Cambia el modo» a secas: modo de trabajo. El único «modo»
            // legítimo por voz es el de luz/LED del aro.
            contiene("modo") && !contiene("led", "luz") -> "modo_trabajo"
            contiene("torque unlock", "desbloquea el par", "desbloquear el par") ->
                "torque_unlock"
            contiene("mapea", "mapeo de botones", "asigna boton") -> "mapeo_botones"
            contiene("filtro") -> "filtro_solo_lectura"
            else -> null
        }
    }

    // ------------------------------------------------------------- internos

    private fun esConsultaTexto(texto: String): Boolean {
        val normalizado = ParameterVoiceParser.normalizar(texto)
        val tokens = normalizado.split(" ")
        return tokens.any {
            it in setOf("cuanto", "cuanta", "cuantos", "cuantas", "dime", "lee", "leer", "consulta")
        } || normalizado.contains("como esta") || normalizado.contains("que valor") ||
            normalizado.contains("a cuanto") || normalizado.contains("como va") ||
            normalizado.contains("como llevo") || normalizado.contains("que tal va") ||
            normalizado.contains("como tengo")
    }

    private fun rechazadoProhibido(motivo: String): VoiceApplyIntent.Rechazado {
        val mensaje = when (motivo) {
            "filtro_solo_lectura" ->
                "El filtro FFB es el probable cmd12 y solo se puede leer: " +
                    "no lo cambio por voz ni lo escribo. No aplico nada."
            "calibracion" ->
                "La calibración y el recentrado no van por voz; están en la app " +
                    "oficial. No aplico nada."
            "reset_fabrica" ->
                "El reset a valores de fábrica no va por voz; está en la app " +
                    "oficial. No aplico nada."
            "firmware" ->
                "El firmware no se toca por voz; está en la app oficial. No aplico nada."
            "modo_ble" ->
                "El modo BLE no se toca por voz: podría cortar la conexión. No aplico nada."
            "modo_trabajo" ->
                "El modo de trabajo Xbox/PC/USB no se toca por voz; está en la app " +
                    "oficial. No aplico nada."
            else ->
                "Eso no lo hago por voz por seguridad; está en la app oficial o en " +
                    "pantalla con confirmación fuerte. No aplico nada."
        }
        return VoiceApplyIntent.Rechazado(motivo, mensaje)
    }

    private fun consultar(
        acciones: List<VoiceAction>,
        contexto: VoiceApplyContext,
    ): VoiceApplyIntent.Consultar {
        val conocidos = acciones.mapNotNull { accion ->
            val valor = accion.valorActual
                ?: contexto.valoresActualesUiPorIdVoz[accion.parametroId]?.toDouble()
            valor?.let { accion.parametroId to it.toInt() }
        }.toMap()
        val nombres = acciones.joinToString(", ") { it.nombreCanonico.lowercase() }
        val mensaje = if (conocidos.size == acciones.size && acciones.isNotEmpty()) {
            acciones.joinToString(", ") { accion ->
                "${accion.nombreCanonico}: ${conocidos[accion.parametroId]}" +
                    sufijoUnidad(accion.unidad)
            } + ". No he cambiado nada."
        } else {
            "Leo $nombres del R3 sin cambiar nada y te lo digo."
        }
        return VoiceApplyIntent.Consultar(
            idsVoz = acciones.map { it.parametroId },
            idsSafeApply = acciones.mapNotNull { ID_SAFE_APPLY_POR_ID_VOZ[it.parametroId] },
            valoresConocidosUi = conocidos,
            mensaje = mensaje,
        )
    }

    private fun construirAplicar(
        acciones: List<VoiceAction>,
        contexto: VoiceApplyContext,
        verificarSalto: Boolean = false,
        motivosExtra: List<String> = emptyList(),
        preguntaForzada: String? = null,
    ): VoiceApplyIntent {
        if (acciones.isEmpty()) {
            return VoiceApplyIntent.NoEntendido(
                "No he entendido qué ajuste quieres cambiar. No aplico nada."
            )
        }
        if (acciones.all { it.tipo == VoiceActionKind.CONSULTAR }) {
            return consultar(acciones, contexto)
        }
        if (acciones.any { it.tipo == VoiceActionKind.CONSULTAR }) {
            return VoiceApplyIntent.Rechazado(
                motivo = "mezcla_consulta_cambio",
                mensaje = "Mezclas una consulta con un cambio; dímelos por partes. " +
                    "No aplico nada.",
            )
        }

        val cambios = mutableListOf<VoiceParamChange>()
        for (accion in acciones) {
            if (accion.parametroId in IDS_PROHIBIDOS_VOZ || esIdProhibido(accion.parametroId)) {
                return rechazadoProhibido(
                    if (accion.parametroId in setOf("filtro_ffb", "sensibilidad_carretera")) {
                        "filtro_solo_lectura"
                    } else {
                        accion.parametroId
                    }
                )
            }
            if (accion.disponibilidad != VoiceAvailability.CONFIRMADO) {
                return VoiceApplyIntent.Rechazado(
                    motivo = "no_disponible",
                    mensaje = "${accion.nombreCanonico} aún no tiene comando confirmado " +
                        "para cambiarlo desde aquí. No aplico nada.",
                )
            }
            val idSafeApply = ID_SAFE_APPLY_POR_ID_VOZ[accion.parametroId]
                ?: return VoiceApplyIntent.Rechazado(
                    motivo = "sin_comando_confirmado",
                    mensaje = mensajeSinComando(accion),
                )
            if (accion.tipo == VoiceActionKind.RESTABLECER) {
                return VoiceApplyIntent.Rechazado(
                    motivo = "restablecer_sin_valor",
                    mensaje = "Restablecer ${accion.nombreCanonico.lowercase()} necesita " +
                        "el valor del perfil activo; dime un valor concreto. No aplico nada.",
                )
            }
            if (accion.tipo == VoiceActionKind.FORMA || accion.valorTexto != null &&
                accion.valorObjetivo == null
            ) {
                return VoiceApplyIntent.Rechazado(
                    motivo = "forma_sin_comando",
                    mensaje = "${accion.nombreCanonico} por formas con nombre aún no tiene " +
                        "comando confirmado en la lista blanca. No aplico nada.",
                )
            }

            val actualDoble = accion.valorActual
                ?: contexto.valoresActualesUiPorIdVoz[accion.parametroId]?.toDouble()
                ?: contexto.valoresActualesUiPorIdSafeApply[idSafeApply]?.toDouble()
            val objetivoDoble = accion.valorObjetivo
                ?: if (accion.delta != null && actualDoble != null) {
                    actualDoble + accion.delta
                } else {
                    return VoiceApplyIntent.NecesitaLecturaPrevia(
                        idsVoz = listOf(accion.parametroId),
                        idsSafeApply = listOf(idSafeApply),
                        accionesPendientes = acciones,
                        motivo = "falta el valor actual leído de ${accion.nombreCanonico.lowercase()}",
                        mensaje = "Primero leo ${accion.nombreCanonico.lowercase()} del R3 " +
                            "y luego calculo el cambio; sin lectura no adivino.",
                    )
                }
            if (objetivoDoble % 1.0 != 0.0) {
                return VoiceApplyIntent.Rechazado(
                    motivo = "valor_no_entero",
                    mensaje = "${accion.nombreCanonico} se ajusta en números enteros. " +
                        "No aplico nada.",
                )
            }
            val objetivo = objetivoDoble.toInt()
            val def = ParameterVoiceParser.definicion(accion.parametroId)
            if (def != null && (objetivo < def.min || objetivo > def.max)) {
                return VoiceApplyIntent.Rechazado(
                    motivo = "fuera_de_rango",
                    mensaje = "${def.nombreCanonico} va de ${def.min.toInt()} a " +
                        "${def.max.toInt()}${sufijoUnidad(def.unidad)} y pediste $objetivo. " +
                        "No lo capo en silencio ni aplico nada.",
                )
            }
            // El ángulo impar se pregunta abajo (opciones pares), no se rechaza.
            validarValorUi(
                accion.parametroId, accion.nombreCanonico, objetivo,
                rechazarAnguloImpar = false,
            )?.let { return it }
            if (accion.parametroId in setOf("angulo_limite", "angulo_juego") &&
                objetivo % 2 != 0
            ) {
                // Cable = total/2: un total impar no se redondea en silencio.
                val opciones = listOf(objetivo - 1, objetivo + 1).map { par ->
                    VoiceOption(
                        etiqueta = "$par grados",
                        parametroId = accion.parametroId,
                        accion = accion.copy(valorObjetivo = par.toDouble()),
                    )
                }
                return VoiceApplyIntent.PreguntarParametros(
                    pregunta = "El ángulo total debe ser par (en cable va por lado). " +
                        "¿${objetivo - 1} o ${objetivo + 1} grados?",
                    opciones = opciones,
                    accionesValidasPendientes = acciones.filter { it != accion },
                )
            }

            // Sin actual leído no se juzga el salto de fuerza/ángulo.
            val necesitaActual = verificarSalto ||
                accion.parametroId in setOf("angulo_limite", "angulo_juego") ||
                (accion.parametroId in setOf("ffb_juego", "par_maximo") && objetivo > 20)
            if (necesitaActual && actualDoble == null) {
                return VoiceApplyIntent.NecesitaLecturaPrevia(
                    idsVoz = listOf(accion.parametroId),
                    idsSafeApply = listOf(idSafeApply),
                    accionesPendientes = acciones,
                    motivo = "hay que leer el valor actual y revalidar el salto",
                    mensaje = "Primero leo ${accion.nombreCanonico.lowercase()} del R3 " +
                        "y compruebo el salto antes de cambiarlo.",
                )
            }

            val actual = actualDoble?.toInt()
            cambios += VoiceParamChange(
                idVoz = accion.parametroId,
                idSafeApply = idSafeApply,
                nombreCanonico = accion.nombreCanonico,
                valorUi = objetivo,
                valorActualUi = actual,
                deltaUi = actual?.let { objetivo - it } ?: accion.delta?.toInt(),
                unidad = accion.unidad,
                tipo = accion.tipo,
            )
        }

        // B6-1: un interruptor protegido no se cuela en una frase con
        // otros ajustes; se pide solo y se confirma solo.
        if (cambios.any { it.idVoz in IDS_VOZ_INTERRUPTORES_PROTEGIDOS } &&
            cambios.any { it.idVoz !in IDS_VOZ_INTERRUPTORES_PROTEGIDOS }
        ) {
            return VoiceApplyIntent.Rechazado(
                motivo = "interruptor_protegido_mezclado",
                mensaje = "Invertir la fuerza o la protección de manos se " +
                    "pide solo, sin mezclarlo con otros ajustes, y se " +
                    "confirma aparte. No aplico nada de esta frase.",
            )
        }

        val motivos = (motivosExtra + motivosConfirmacion(cambios)).distinct()
        val cambiosMarcados = cambios.map { cambio ->
            val propios = motivosConfirmacion(listOf(cambio))
            cambio.copy(
                requiereConfirmacion = propios.isNotEmpty(),
                motivosConfirmacion = propios,
            )
        }
        val resumen = cambios.joinToString(", ") { cambio ->
            val desde = cambio.valorActualUi?.let { " de $it a" } ?: " a"
            "${cambio.nombreCanonico}$desde ${cambio.valorUi}${sufijoUnidad(cambio.unidad)}"
        }
        val aplicar = VoiceApplyIntent.AplicarParametros(
            cambios = cambiosMarcados,
            requiereConfirmacion = motivos.isNotEmpty(),
            motivosConfirmacion = motivos,
            mensaje = "Listo para aplicar: $resumen. $NOTA_VERIFICACION",
        )
        return envolverSegunContexto(aplicar, contexto) {
            preguntaForzada ?: "¿Seguro? $resumen. Di sí o no."
        }
    }

    /** Reglas de confirmación existentes (parser + SafeApply), sobre cambios UI. */
    private fun motivosConfirmacion(cambios: List<VoiceParamChange>): List<String> {
        val motivos = mutableListOf<String>()
        for (cambio in cambios) {
            val objetivo = cambio.valorUi ?: continue
            val delta = cambio.deltaUi
            when (cambio.idVoz) {
                "invertir_ffb" -> motivos += "invertir la fuerza siempre se confirma"
                "proteccion_manos" -> motivos += if (objetivo == 0) {
                    "desactivar la protección de manos es un cambio de seguridad"
                } else {
                    "activar la protección de manos siempre se confirma"
                }
                "ffb_juego", "par_maximo" -> {
                    if (objetivo == 100) {
                        motivos += "dejar ${cambio.nombreCanonico.lowercase()} al máximo"
                    }
                    if (delta != null && delta > 20) {
                        motivos += "subida de ${cambio.nombreCanonico.lowercase()} " +
                            "de más de 20 puntos"
                    }
                }
                "angulo_limite", "angulo_juego" -> {
                    if (delta != null && abs(delta) > 180) {
                        motivos += "cambio de giro de más de 180 grados"
                    }
                    if (objetivo > 900) {
                        motivos += "giro por encima de 900 grados, fuera de lo " +
                            "validado en perfiles"
                    }
                }
                "velocidad_maxima" -> if (objetivo > 100) {
                    motivos += "velocidad por encima de los presets oficiales del R3"
                }
            }
            if (cambio.idVoz.startsWith("eq_banda_") && objetivo > 200) {
                motivos += "banda del ecualizador por encima de los presets oficiales"
            }
            // Cambio grande genérico: más de la mitad del rango del parámetro.
            val def = ParameterVoiceParser.definicion(cambio.idVoz)
            if (def != null && delta != null && def.max > def.min &&
                cambio.idVoz !in setOf("ffb_juego", "par_maximo", "angulo_limite", "angulo_juego") &&
                abs(delta) > (def.max - def.min) / 2
            ) {
                motivos += "cambio grande de ${cambio.nombreCanonico.lowercase()} " +
                    "(${cambio.valorActualUi} a $objetivo)"
            }
        }
        return motivos.distinct()
    }

    /** Rangos oficiales que el parser no impone (par 50-100) y on/off 0-1. */
    private fun validarValorUi(
        idVoz: String,
        nombre: String,
        valorUi: Int,
        rechazarAnguloImpar: Boolean = true,
    ): VoiceApplyIntent.Rechazado? = when {
        idVoz == "par_maximo" && valorUi !in 50..100 -> VoiceApplyIntent.Rechazado(
            motivo = "fuera_de_rango_oficial",
            mensaje = "El par máximo oficial va de 50 a 100 por ciento y pediste " +
                "$valorUi. No lo capo en silencio ni aplico nada.",
        )
        idVoz in setOf("invertir_ffb", "proteccion_manos") && valorUi !in 0..1 ->
            VoiceApplyIntent.Rechazado(
                motivo = "fuera_de_rango",
                mensaje = "$nombre solo puede estar activado o desactivado. No aplico nada.",
            )
        rechazarAnguloImpar && idVoz in setOf("angulo_limite", "angulo_juego") &&
            valorUi % 2 != 0 ->
            VoiceApplyIntent.Rechazado(
                motivo = "angulo_total_impar",
                mensaje = "El ángulo total debe ser par (en cable va por lado) y el " +
                    "perfil trae $valorUi. No lo redondeo en silencio ni aplico nada.",
            )
        else -> null
    }

    private fun mensajeSinComando(accion: VoiceAction): String = when (accion.parametroId) {
        "ffb_desactivado" ->
            "Desactivar el force feedback no tiene trama en esta versión; " +
                "puedes bajar la fuerza a cero. No aplico nada."
        "estado_led" ->
            "El LED de estado es del sistema main y aún no está en la lista " +
                "blanca de escritura. No aplico nada."
        else ->
            "${accion.nombreCanonico} aún no tiene comando confirmado en la lista " +
                "blanca para cambiarlo por voz. No aplico nada."
    }

    private fun esIdProhibido(id: String): Boolean {
        val tokens = id.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        return tokens.any {
            it in setOf("calibracion", "calibration", "reset", "firmware", "ota", "unlock")
        } || tokens.zipWithNext().any { (a, b) ->
            setOf(a, b) in setOf(
                setOf("ble", "mode"), setOf("work", "mode"), setOf("usb", "mode"),
                setOf("modo", "ble"), setOf("modo", "trabajo"),
            )
        }
    }

    /**
     * Envuelve una intención escribible según confirmación y conexión.
     * Sin BLE manda la conexión (como en el parser): la intención queda
     * pendiente y al reconectar hay que replanificar, no aplicar a ciegas.
     */
    private fun envolverSegunContexto(
        intencion: VoiceApplyIntent,
        contexto: VoiceApplyContext,
        pregunta: () -> String,
    ): VoiceApplyIntent {
        val motivos = when (intencion) {
            is VoiceApplyIntent.AplicarParametros -> intencion.motivosConfirmacion
            is VoiceApplyIntent.AplicarPerfilCoche -> intencion.motivosConfirmacion
            is VoiceApplyIntent.AjustarDureza -> intencion.motivosConfirmacion
            is VoiceApplyIntent.Deshacer -> intencion.motivosConfirmacion
            else -> emptyList()
        }
        val requiere = when (intencion) {
            is VoiceApplyIntent.AplicarParametros -> intencion.requiereConfirmacion
            is VoiceApplyIntent.AplicarPerfilCoche -> intencion.requiereConfirmacion
            is VoiceApplyIntent.AjustarDureza -> intencion.requiereConfirmacion
            is VoiceApplyIntent.Deshacer -> intencion.requiereConfirmacion
            else -> false
        }
        val conConfirmacion = if (requiere && !contexto.confirmacionPreviaAceptada) {
            VoiceApplyIntent.PendienteConfirmacion(
                intencionPendiente = intencion,
                pregunta = pregunta(),
                motivos = motivos,
            )
        } else if (requiere) {
            confirmarIntencion(intencion) ?: intencion
        } else {
            intencion
        }
        return if (!contexto.conectadoBle) {
            VoiceApplyIntent.PendienteSinConexion(conConfirmacion)
        } else {
            conConfirmacion
        }
    }

    /** Quita el requisito de confirmación tras el «sí», revalidando prohibidos. */
    private fun confirmarIntencion(intencion: VoiceApplyIntent): VoiceApplyIntent? =
        when (intencion) {
            is VoiceApplyIntent.AplicarParametros -> {
                if (intencion.cambios.any { cambio ->
                        cambio.idVoz in IDS_PROHIBIDOS_VOZ ||
                            esIdProhibido(cambio.idVoz) ||
                            cambio.destinoSafeApply == null
                    } ||
                    // B6-1: interruptor protegido mezclado no se confirma.
                    (intencion.cambios.any {
                        it.idVoz in IDS_VOZ_INTERRUPTORES_PROTEGIDOS
                    } && intencion.cambios.any {
                        it.idVoz !in IDS_VOZ_INTERRUPTORES_PROTEGIDOS
                    })
                ) {
                    null
                } else {
                    intencion.copy(
                        cambios = intencion.cambios.map {
                            it.copy(requiereConfirmacion = false)
                        },
                        requiereConfirmacion = false,
                        mensaje = "Confirmado. ${intencion.mensaje}",
                    )
                }
            }
            is VoiceApplyIntent.AplicarPerfilCoche -> {
                if (intencion.cambios.any { cambio ->
                        cambio.idVoz in IDS_PROHIBIDOS_VOZ ||
                            // B6-1: un perfil nunca confirma interruptores.
                            cambio.idVoz in IDS_VOZ_INTERRUPTORES_PROTEGIDOS ||
                            cambio.idSafeApply in IDS_SAFE_INTERRUPTORES_PROTEGIDOS ||
                            esIdProhibido(cambio.idVoz) ||
                            cambio.destinoSafeApply == null
                    }
                ) {
                    null
                } else {
                    intencion.copy(
                        cambios = intencion.cambios.map {
                            it.copy(requiereConfirmacion = false)
                        },
                        requiereConfirmacion = false,
                        mensaje = "Confirmado. ${intencion.mensaje}",
                    )
                }
            }
            is VoiceApplyIntent.AjustarDureza -> intencion.copy(
                requiereConfirmacion = false,
                mensaje = "Confirmado. ${intencion.mensaje}",
            )
            is VoiceApplyIntent.Deshacer -> intencion.copy(
                requiereConfirmacion = false,
                mensaje = "Confirmado. ${intencion.mensaje}",
            )
            else -> null
        }

    private fun sufijoUnidad(unidad: VoiceUnit): String = when (unidad) {
        VoiceUnit.PORCENTAJE -> " por ciento"
        VoiceUnit.GRADOS -> " grados"
        VoiceUnit.CELSIUS -> " grados"
        else -> ""
    }
}
