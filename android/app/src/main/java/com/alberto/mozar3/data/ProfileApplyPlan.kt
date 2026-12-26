package com.alberto.mozar3.data

/**
 * Plan de aplicación de un preset oficial o un perfil de coche al R3.
 *
 * Lógica pura: no conoce BLE, no construye tramas y no escribe nada.
 * Dado el destino (preset/perfil) y el **snapshot actual leído** del R3,
 * genera la lista ordenada y segura de cambios (solo el diff), los
 * ajustes excluidos con su motivo, la guía de ajustes dentro del juego
 * (texto: gain etc. no son escribibles) y el plan de deshacer, que es
 * volver al snapshot.
 *
 * Hechos validados en el R3 real (2026-12-26) que este plan asume:
 *  - Escritura FFB 700 -> 710 verificada **leyendo** y restaurada a 700.
 *    **No hay ack espejo**: quien ejecute el plan debe verificar cada
 *    escritura releyendo el valor crudo, nunca esperar un ack.
 *  - Ángulo en cable = grados **por lado** (cmd 1 límite y cmd 23 del
 *    juego): crudo 450 = 900° totales. El perfil de coche guarda el
 *    ángulo **total** y aquí se convierte total/2; el preset oficial ya
 *    trae el ángulo **por lado** y no se vuelve a dividir.
 *  - Escala ×10 (crudo = UI × 10): FFB (cmd 2), amortiguación natural
 *    (cmd 7), fricción natural (cmd 8), velocidad máxima (cmd 10) e
 *    inercia natural (cmd 4, crudo 3000 = 300).
 *  - Escala ×1: par máximo (cmd 18), inercia del volante (cmd 19) y
 *    ecualizador (cmd 14, 15, 16, 17, 20 y 44).
 *  - cmd 12 = 46 es el **filtro FFB probable**: solo lectura. Nunca se
 *    aplica el filtro ni la sensibilidad de carretera sin confirmar.
 *
 * Lista blanca por construcción: el destino solo puede contener los ids
 * de [ProfileApplyPlanner.listaBlanca]. Todo lo demás del preset/perfil
 * (filtro, road sensitivity, muelle, protección de manos, inversión de
 * FFB, amortiguación por velocidad, límite suave...) va a
 * [ProfileApplyPlan.excluidos] con motivo, y jamás entra en el diff.
 * Nada de calibración, reset, firmware ni modos: no existen aquí.
 *
 * Snapshot: mapa id -> **valor crudo tal cual se lee en cable**
 * (ángulo por lado, FFB ×10...). Ojo al integrarlo: la lectura actual
 * del transporte devuelve el ángulo ya convertido a grados totales;
 * quien construya el snapshot debe dividir el ángulo entre 2 (o leer
 * en crudo) para que el diff compare crudo contra crudo.
 */

/** Un cambio concreto del plan, ya convertido a crudo de cable. */
data class ProfileChange(
    /** Id canónico del catálogo (`base_*`), aceptado por el transporte. */
    val id: String,
    /** Comando BLE de base (device 19) del parámetro. */
    val cmd: Int,
    val nombreEs: String,
    /** Valor actual en unidad de pantalla (ángulo = grados totales). */
    val valorUiAnterior: Int,
    /** Valor destino en unidad de pantalla (ángulo = grados totales). */
    val valorUi: Int,
    /** Valor crudo leído en el snapshot. */
    val valorCrudoAnterior: Int,
    /** Valor crudo a escribir y a verificar releyendo. */
    val valorCrudo: Int,
    val unidadEs: String,
) {
    /** Línea de diff para confirmación en pantalla/voz. */
    fun descripcionEs(): String =
        "$nombreEs: $valorUiAnterior -> $valorUi $unidadEs " +
            "(crudo $valorCrudoAnterior -> $valorCrudo)"
}

/** Ajuste del preset/perfil que el plan deliberadamente no aplica. */
data class ExcludedSetting(
    val id: String,
    val nombreEs: String,
    val motivoEs: String,
)

/**
 * Plan completo y revisable antes de escribir nada.
 *
 * [snapshotRaw] y [objetivoRaw] van en crudo de cable y solo contienen
 * ids de la lista blanca presentes en el destino. [cambios] es el diff
 * en orden seguro de escritura. Deshacer = aplicar el snapshot: ver
 * [planDeshacer].
 */
data class ProfileApplyPlan(
    val tituloEs: String,
    /** Id del preset oficial o del perfil de coche de origen. */
    val origenId: String,
    val cambios: List<ProfileChange>,
    val excluidos: List<ExcludedSetting>,
    /** Ids del destino sin lectura en el snapshot: no se escriben. */
    val sinLectura: List<ExcludedSetting>,
    /** Ajustes dentro del juego, solo texto guía (no escribibles). */
    val guiaEnJuegoEs: List<String>,
    val avisosEs: List<String>,
    val snapshotRaw: Map<String, Int>,
    val objetivoRaw: Map<String, Int>,
) {
    /** True si el R3 ya coincide con el destino: no hay nada que escribir. */
    val esVacio: Boolean get() = cambios.isEmpty()

    /**
     * True si se leyó todo el destino. Si es false, aplicar dejaría el
     * perfil a medias: la UI debe avisarlo y el coordinador, releer.
     */
    val completo: Boolean get() = sinLectura.isEmpty()

    /**
     * Plan de deshacer: volver al [snapshotRaw] de antes de aplicar.
     *
     * [snapshotActualRaw] es lo leído ahora (tras aplicar); por defecto
     * se asume que el R3 quedó en [objetivoRaw]. Solo entran en el diff
     * los parámetros que de verdad difieren del snapshot original, en
     * el mismo orden seguro. La guía de juego no se deshace (es texto).
     */
    fun planDeshacer(
        snapshotActualRaw: Map<String, Int> = objetivoRaw,
    ): ProfileApplyPlan = ProfileApplyPlanner.construir(
        tituloEs = "Deshacer: $tituloEs",
        origenId = origenId,
        destino = objetivoRaw.keys.mapNotNull { id ->
            val crudo = snapshotRaw[id] ?: return@mapNotNull null
            ProfileApplyPlanner.DestinoCrudo(id, crudo)
        },
        snapshotRaw = snapshotActualRaw,
        excluidos = excluidos,
        guiaEnJuegoEs = emptyList(),
        avisosExtraEs = listOf(
            "Deshacer restaura el snapshot leído antes de aplicar; " +
                "verifica cada valor releyendo, sin esperar ack.",
        ),
    )
}

object ProfileApplyPlanner {

    /**
     * Descriptor de lista blanca. [factorCrudoPorUi] convierte pantalla
     * a cable (ángulo aparte: UI = grados totales, crudo = total/2).
     */
    data class WhitelistedParam(
        val id: String,
        val cmd: Int,
        val nombreEs: String,
        val unidadEs: String,
        val factorCrudoPorUi: Int,
        val rangoUi: IntRange,
        val esAngulo: Boolean = false,
        val esFuerza: Boolean = false,
        /** Orden base dentro de su grupo (ver [grupoSeguro]). */
        val orden: Int,
    ) {
        fun uiACrudo(valorUi: Int): Int? = when {
            valorUi !in rangoUi -> null
            esAngulo -> if (valorUi % 2 == 0) valorUi / 2 else null
            else -> valorUi * factorCrudoPorUi
        }

        fun crudoAUi(valorCrudo: Int): Int =
            if (esAngulo) valorCrudo * 2 else valorCrudo / factorCrudoPorUi
    }

    /**
     * Únicos parámetros que un preset/perfil puede escribir, con la
     * escala ya confirmada en el R3 real. Añadir uno exige confirmar su
     * escala y semántica antes; mientras tanto va a excluidos.
     *
     * Ojo con los nombres: la inercia natural del preset/coche es el
     * cmd 4 (`base_mechanical_inertia`, ×10); el cmd 19
     * (`base_natural_inertia`, ×1) es la inercia del volante y ningún
     * preset/perfil trae valor para él, así que nunca se toca.
     */
    val listaBlanca: List<WhitelistedParam> = listOf(
        WhitelistedParam("base_angle_max", 1, "Ángulo límite de giro", "° totales", 1, 180..1440, esAngulo = true, orden = 10),
        WhitelistedParam("base_angle_game", 23, "Ángulo del juego", "° totales", 1, 180..1440, esAngulo = true, orden = 11),
        WhitelistedParam("base_mechanical_inertia", 4, "Inercia natural", "", 10, 100..500, orden = 20),
        WhitelistedParam("base_damping", 7, "Amortiguación natural", "", 10, 0..40, orden = 21),
        WhitelistedParam("base_friction", 8, "Fricción natural", "", 10, 0..35, orden = 22),
        WhitelistedParam("base_max_speed", 10, "Velocidad máxima", "%", 10, 10..200, orden = 23),
        WhitelistedParam("base_natural_inertia", 19, "Inercia del volante", "", 1, 0..500, orden = 24),
        WhitelistedParam("base_eq_band_1", 14, "Ecualizador banda 1", "%", 1, 0..260, orden = 30),
        WhitelistedParam("base_eq_band_2", 15, "Ecualizador banda 2", "%", 1, 0..260, orden = 31),
        WhitelistedParam("base_eq_band_3", 16, "Ecualizador banda 3", "%", 1, 0..260, orden = 32),
        WhitelistedParam("base_eq_band_4", 17, "Ecualizador banda 4", "%", 1, 0..260, orden = 33),
        WhitelistedParam("base_eq_band_5", 20, "Ecualizador banda 5", "%", 1, 0..260, orden = 34),
        WhitelistedParam("base_eq_band_6", 44, "Ecualizador banda 6", "%", 1, 0..260, orden = 35),
        WhitelistedParam("base_ffb_force", 2, "Fuerza FFB del juego", "%", 10, 0..100, esFuerza = true, orden = 40),
        WhitelistedParam("base_max_torque", 18, "Par máximo", "%", 1, 50..100, esFuerza = true, orden = 41),
    )

    private val porId: Map<String, WhitelistedParam> = listaBlanca.associateBy { it.id }

    /** Ids que el coordinador debe leer (en crudo) para el snapshot. */
    val idsParaSnapshot: List<String> = listaBlanca.map { it.id }

    /** Destino ya convertido a crudo; la UI se deriva del descriptor. */
    internal data class DestinoCrudo(val id: String, val valorCrudo: Int)

    // ------------------------------------------------------------------
    // Preset oficial
    // ------------------------------------------------------------------

    /**
     * Plan para un preset oficial de `presets-r3.json`.
     * Sus ángulos ya vienen **por lado**: crudo = valor del preset y
     * UI = valor × 2. El filtro (apply=false) nunca se aplica.
     */
    fun planForOfficialPreset(
        preset: OfficialPreset,
        snapshotRaw: Map<String, Int>,
    ): ProfileApplyPlan {
        val s = preset.settings
        val destino = mutableListOf<DestinoUi>()
        val excluidos = mutableListOf<ExcludedSetting>()

        destino += DestinoUi("base_angle_max", s.maximumSteeringAngle * 2)
        destino += DestinoUi("base_angle_game", s.maximumGameSteeringAngle * 2)
        destino += DestinoUi("base_ffb_force", s.gameForceFeedbackStrength)
        destino += DestinoUi("base_max_torque", s.maximumTorque)
        destino += DestinoUi("base_mechanical_inertia", s.naturalInertia)
        destino += DestinoUi("base_damping", s.mechanicalDamper)
        destino += DestinoUi("base_friction", s.mechanicalFriction)
        destino += DestinoUi("base_max_speed", s.maximumSteeringSpeed)
        s.equalizerGains.forEachIndexed { i, gain ->
            destino += DestinoUi(eqBandId(i), gain)
        }

        excluidos += ExcludedSetting(
            "base_ffb_filter", "Filtro FFB del juego (${preset.gameForceFeedbackFilter.value})",
            "cmd 12 probable, solo lectura: nunca se escribe sin confirmar.",
        )
        excluidos += ExcludedSetting(
            "base_spring", "Muelle / centrado (${s.mechanicalSpringStrength})",
            "Escala del cmd 9 sin confirmar en esta fase.",
        )
        excluidos += ExcludedSetting(
            "base_hands_off_protection",
            "Protección manos fuera (${if (s.safeDrivingEnabled) "activada" else "desactivada"})",
            "cmd 13 + modo cmd 45 sin confirmar; no se toca desde un preset.",
        )
        excluidos += ExcludedSetting(
            "base_invert_ffb",
            "Invertir FFB (${if (s.gameForceFeedbackReversal) "sí" else "no"})",
            "La inversión de fuerza nunca se aplica desde un preset.",
        )
        excluidos += ExcludedSetting(
            "base_speed_damping",
            "Amortiguación por velocidad (${s.speedDependentDamping}, inicial ${s.initialSpeedDependentDamping})",
            "Escala/semántica de cmd 25/26 sin confirmar.",
        )
        excluidos += ExcludedSetting(
            "base_soft_limit_stiffness", "Rigidez límite suave (${s.softLimitStiffness})",
            "cmd 31 sin escala confirmada en esta fase.",
        )
        excluidos += ExcludedSetting(
            "base_soft_limit_force", "Fuerza límite suave (${s.softLimitGameForceStrength})",
            "cmd 27 con rango en conflicto: solo lectura.",
        )

        return construir(
            tituloEs = "Preset oficial «${preset.name}»",
            origenId = preset.id,
            destino = destino.mapNotNull { it.aCrudo(excluidos) },
            snapshotRaw = snapshotRaw,
            excluidos = excluidos,
            guiaEnJuegoEs = listOf(
                "El preset oficial no trae ajustes dentro del juego: el gain y " +
                    "demás opciones de AC/ACC se ponen a mano en la Xbox; la app " +
                    "no puede escribirlos.",
                "Filtro FFB del preset: ${preset.gameForceFeedbackFilter.value} " +
                    "(informativo, no se aplica).",
            ),
        )
    }

    // ------------------------------------------------------------------
    // Perfil de coche
    // ------------------------------------------------------------------

    /**
     * Plan para un perfil de coche (AC/ACC). Sus ángulos van en grados
     * **totales** y se convierten a por lado (total/2) al pasar a crudo.
     * La guía en juego (gain, kerb, road, slip, gamma...) es solo texto.
     */
    fun planForCarProfile(
        profile: CarProfile,
        snapshotRaw: Map<String, Int>,
        effectiveGain: EffectiveGain? = null,
    ): ProfileApplyPlan {
        val b = profile.base
        val destino = mutableListOf<DestinoUi>()
        val excluidos = mutableListOf<ExcludedSetting>()

        destino += DestinoUi("base_angle_max", profile.appliedDegreesTotal)
        destino += DestinoUi("base_angle_game", b.gameSteeringAngleDegreesTotal)
        destino += DestinoUi("base_ffb_force", b.ffbPercent)
        destino += DestinoUi("base_max_torque", b.maximumTorquePercent)
        destino += DestinoUi("base_mechanical_inertia", b.naturalInertia)
        destino += DestinoUi("base_damping", b.damperPercent)
        destino += DestinoUi("base_friction", b.frictionPercent)
        b.maxSteeringSpeed?.let { destino += DestinoUi("base_max_speed", it) }
        // El coche trae 5 bandas: la 6ª no se toca (no se pone a cero).
        b.equalizer.forEachIndexed { i, gain -> destino += DestinoUi(eqBandId(i), gain) }

        excluidos += ExcludedSetting(
            "base_spring", "Muelle / centrado (${b.springPercent})",
            "Escala del cmd 9 sin confirmar en esta fase.",
        )
        // B6-1: aunque el dato del perfil los trajera, un perfil de
        // coche nunca escribe invertir FFB ni protección de manos.
        excluidos += ExcludedSetting(
            "base_invert_ffb",
            "Invertir FFB (${if (b.ffbReversed) "sí" else "no"})",
            "La inversión de fuerza nunca se aplica desde un perfil; " +
                "solo con su interruptor manual o voz explícita confirmada.",
        )
        excluidos += ExcludedSetting(
            "base_hands_off_protection",
            "Protección manos fuera (${if (b.safeDriving) "activada" else "desactivada"})",
            "La protección de manos nunca se aplica desde un perfil; " +
                "solo con su interruptor manual o voz explícita confirmada.",
        )
        profile.informative.gameForceFeedbackFilter?.let { filtro ->
            excluidos += ExcludedSetting(
                "base_ffb_filter", "Filtro FFB del juego ($filtro)",
                "cmd 12 probable, solo lectura: nunca se escribe sin confirmar.",
            )
        }
        profile.informative.roadSensitivity0To10?.let { road ->
            excluidos += ExcludedSetting(
                "base_road_sensitivity", "Sensibilidad de carretera ($road)",
                "Sin comando/escala confirmados (cmd 12 es el filtro probable): " +
                    "nunca se escribe sin confirmar.",
            )
        }
        if (b.speedDependentDampingPercent != null) {
            excluidos += ExcludedSetting(
                "base_speed_damping",
                "Amortiguación por velocidad (${b.speedDependentDampingPercent})",
                "Escala/semántica de cmd 25/26 sin confirmar.",
            )
        }
        if (b.softLimitStiffnessPercent != null || b.softLimitGameForcePercent != null) {
            excluidos += ExcludedSetting(
                "base_soft_limit_stiffness", "Límite suave",
                "cmd 27/31 sin escala confirmada en esta fase.",
            )
        }
        if (b.ffbCurve != null) {
            excluidos += ExcludedSetting(
                "base_ffb_curve", "Curva FFB",
                "Sin escritura de curva confirmada en esta fase.",
            )
        }

        return construir(
            tituloEs = "Perfil ${profile.displayNameEs}",
            origenId = profile.id,
            destino = destino.mapNotNull { it.aCrudo(excluidos) },
            snapshotRaw = snapshotRaw,
            excluidos = excluidos,
            guiaEnJuegoEs = InGameGuide.linesEs(profile, effectiveGain),
        )
    }

    // ------------------------------------------------------------------
    // Construcción común: diff, orden seguro, avisos
    // ------------------------------------------------------------------

    private data class DestinoUi(val id: String, val valorUi: Int) {
        /** Convierte a crudo o lo mueve a excluidos (nunca recorta). */
        fun aCrudo(excluidos: MutableList<ExcludedSetting>): DestinoCrudo? {
            val param = porId.getValue(id)
            val crudo = param.uiACrudo(valorUi)
            if (crudo == null) {
                excluidos += ExcludedSetting(
                    id, "${param.nombreEs} ($valorUi ${param.unidadEs})",
                    when {
                        param.esAngulo && valorUi % 2 != 0 ->
                            "Ángulo total impar: no convertible exacto a grados " +
                                "por lado y no se redondea."
                        else ->
                            "Fuera del rango seguro ${param.rangoUi} ${param.unidadEs}: " +
                                "no se recorta en silencio."
                    },
                )
                return null
            }
            return DestinoCrudo(id, crudo)
        }
    }

    internal fun construir(
        tituloEs: String,
        origenId: String,
        destino: List<DestinoCrudo>,
        snapshotRaw: Map<String, Int>,
        excluidos: List<ExcludedSetting>,
        guiaEnJuegoEs: List<String>,
        avisosExtraEs: List<String> = emptyList(),
    ): ProfileApplyPlan {
        // Lista blanca dura: un id fuera de la tabla jamás entra, venga
        // de donde venga (calibración/reset/firmware/modo ni existen).
        val destinoSeguro = destino.filter { it.id in porId }
        val objetivoRaw = destinoSeguro.associate { it.id to it.valorCrudo }
        val snapshotUtil = objetivoRaw.keys
            .mapNotNull { id -> snapshotRaw[id]?.let { id to it } }
            .toMap()

        val sinLectura = objetivoRaw.keys
            .filter { it !in snapshotRaw }
            .map { id ->
                ExcludedSetting(
                    id, porId.getValue(id).nombreEs,
                    "Sin lectura previa en el snapshot: no se escribe a ciegas " +
                        "ni se podría deshacer.",
                )
            }

        val cambios = destinoSeguro
            .filter { it.id in snapshotUtil && snapshotUtil[it.id] != it.valorCrudo }
            .map { d ->
                val param = porId.getValue(d.id)
                val anteriorCrudo = snapshotUtil.getValue(d.id)
                ProfileChange(
                    id = d.id,
                    cmd = param.cmd,
                    nombreEs = param.nombreEs,
                    valorUiAnterior = param.crudoAUi(anteriorCrudo),
                    valorUi = param.crudoAUi(d.valorCrudo),
                    valorCrudoAnterior = anteriorCrudo,
                    valorCrudo = d.valorCrudo,
                    unidadEs = param.unidadEs,
                )
            }
            .sortedWith(
                compareBy<ProfileChange> { grupoSeguro(it) }
                    .thenBy { porId.getValue(it.id).orden },
            )

        val avisos = mutableListOf<String>()
        avisos += "Sin ack espejo: cada escritura se verifica releyendo el " +
            "valor crudo; si no coincide, parar y deshacer con el snapshot."
        if (cambios.any { porId.getValue(it.id).esFuerza && it.valorCrudo > it.valorCrudoAnterior }) {
            avisos += "La fuerza sube: se aplica al final, con ángulo y " +
                "mecánica ya en su sitio. Volante quieto y sin partida."
        }
        if (sinLectura.isNotEmpty()) {
            avisos += "Faltan lecturas (${sinLectura.size}): el perfil " +
                "quedaría a medias. Relee el R3 antes de aplicar."
        }
        if (cambios.isEmpty() && sinLectura.isEmpty()) {
            avisos += "Tu R3 ya coincide con el destino: no se escribirá nada."
        }
        avisos += avisosExtraEs

        return ProfileApplyPlan(
            tituloEs = tituloEs,
            origenId = origenId,
            cambios = cambios,
            excluidos = excluidos,
            sinLectura = sinLectura,
            guiaEnJuegoEs = guiaEnJuegoEs,
            avisosEs = avisos,
            snapshotRaw = snapshotUtil,
            objetivoRaw = objetivoRaw,
        )
    }

    /**
     * Orden seguro de escritura: bajar fuerza primero, ángulo, mecánica,
     * ecualizador y subir fuerza lo último (con todo lo demás en sitio).
     */
    private fun grupoSeguro(cambio: ProfileChange): Int {
        val param = porId.getValue(cambio.id)
        return when {
            param.esFuerza && cambio.valorCrudo < cambio.valorCrudoAnterior -> 0
            param.esAngulo -> 1
            param.orden in 20..29 -> 2
            param.orden in 30..39 -> 3
            param.esFuerza -> 4
            else -> 5
        }
    }

    private fun eqBandId(index: Int): String = "base_eq_band_${index + 1}"
}
