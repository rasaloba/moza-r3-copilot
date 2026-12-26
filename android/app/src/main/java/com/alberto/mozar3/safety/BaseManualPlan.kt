package com.alberto.mozar3.safety

import kotlin.math.abs

/**
 * Plan puro (sin BLE ni Compose) de la edición manual de la Base R3.
 *
 * Contexto validado en hardware (2026-12-26): escribir FFB crudo
 * 700 -> 710 se verificó **leyendo** (no hay ack espejo fiable) y se
 * restauró a 700. Consecuencia para quien integre: nunca dar un cambio
 * por aplicado por el ack; siempre verificar por lectura de vuelta
 * (eso lo hace SafeApply / el transporte, no esta clase).
 *
 * Escalas confirmadas contra la app oficial:
 *  - Ángulo límite (cmd1) y ángulo del juego (cmd23): la UI trabaja en
 *    grados **totales**; en cable va total/2 por lado (450 = 900°).
 *  - FFB (cmd2), inercia natural (cmd4), amortiguación natural (cmd7),
 *    fricción natural (cmd8) y velocidad máxima (cmd10): crudo = UI x10
 *    (700 crudo = 70 %).
 *  - Par máximo (cmd18) e inercia cmd19: crudo = UI x1.
 *  - Ecualizador (cmd14-17, 20, 44): crudo = UI x1.
 *  - Muelle (cmd9) y amortiguación por velocidad (cmd25): lectura
 *    existente (0) pero escala sin confirmar (0 vale en cualquier
 *    escala; el muelle es probablemente x10). En v0.5 son **solo
 *    lectura**: un crudo 100 sería 10 % si x10 o 100 % si x1, así que
 *    no se escribe ninguno de los dos (ni para «centrar volante») hasta
 *    confirmar la escala con un valor distinto de 0 en la oficial.
 *  - cmd12 (probable filtro FFB, leyó 46): SOLO lectura, jamás escribible.
 *
 * Lista blanca estricta: solo existen los ids de [specs]. Cualquier otro
 * id (calibración, reset, firmware, modo BLE/USB/trabajo, filtro,
 * soft-limit sin resolver, pedales, LED...) se rechaza aquí antes de que
 * exista ninguna trama.
 *
 * Valores: la UI y el callback `onApplyParam(id, valorUi)` hablan en
 * unidades UI/oficiales. El snapshot y el undo hablan en **crudo**, para
 * restaurar el valor exacto leído aunque no sea múltiplo de la escala
 * (p. ej. un FFB crudo 705 no tiene UI entera exacta).
 */
enum class BaseManualScale {
    /** UI = grados totales; crudo = total / 2 por lado. */
    ANGLE_TOTAL_TO_PER_SIDE,

    /** Crudo = UI x10. */
    TIMES_10,

    /** Crudo = UI x1. */
    TIMES_1,

    /** Interruptor 0/1, crudo = UI. */
    SWITCH,

    /** Solo lectura: no existe conversión de escritura. */
    READ_ONLY_RAW,
}

data class BaseManualSpec(
    /** Id de pantalla/callback, p. ej. "ffb", "angle", "invert_ffb". */
    val id: String,
    val labelEs: String,
    /** Cmd de base (device 19) confirmado. */
    val cmd: Int,
    val unit: String,
    /** Rango seguro en unidades UI (no crudo). */
    val uiMin: Int,
    val uiMax: Int,
    /** Paso del deslizador en unidades UI; el editor acepta enteros. */
    val uiStep: Int,
    val scale: BaseManualScale,
    val writable: Boolean = true,
    /** false = escala supuesta (muelle, speed damper): confirmar siempre. */
    val scaleConfirmed: Boolean = true,
) {
    val isAngle: Boolean get() = scale == BaseManualScale.ANGLE_TOTAL_TO_PER_SIDE
    val isSwitch: Boolean get() = scale == BaseManualScale.SWITCH
}

object BaseManualPlan {

    /** Umbral de cambio grande en puntos UI: > 20 exige confirmación. */
    const val LARGE_CHANGE_POINTS: Int = 20

    /** Umbral de cambio grande de ángulo: > 180° totales exige confirmación. */
    const val LARGE_ANGLE_DEGREES: Int = 180

    /**
     * Lista blanca completa de la edición manual de Base. Rangos UI
     * conservadores (oficiales cuando se conocen; si no, los ya usados
     * por la UI convertidos a unidades UI). Ampliar un rango exige
     * confirmarlo contra la app oficial, no adivinarlo aquí.
     */
    val specs: List<BaseManualSpec> = listOf(
        BaseManualSpec("angle", "Ángulo máximo de giro", 1, "°",
            uiMin = 180, uiMax = 1440, uiStep = 10,
            scale = BaseManualScale.ANGLE_TOTAL_TO_PER_SIDE),
        BaseManualSpec("game_angle", "Ángulo del juego", 23, "°",
            uiMin = 180, uiMax = 1440, uiStep = 10,
            scale = BaseManualScale.ANGLE_TOTAL_TO_PER_SIDE),
        BaseManualSpec("ffb", "Fuerza FFB del juego", 2, "%",
            uiMin = 0, uiMax = 100, uiStep = 1, scale = BaseManualScale.TIMES_10),
        BaseManualSpec("torque", "Par máximo", 18, "%",
            uiMin = 50, uiMax = 100, uiStep = 1, scale = BaseManualScale.TIMES_1),
        BaseManualSpec("damper", "Amortiguación natural", 7, "",
            uiMin = 0, uiMax = 100, uiStep = 1, scale = BaseManualScale.TIMES_10),
        BaseManualSpec("friction", "Fricción natural", 8, "",
            uiMin = 0, uiMax = 100, uiStep = 1, scale = BaseManualScale.TIMES_10),
        BaseManualSpec("inertia_cmd4", "Inercia natural", 4, "",
            uiMin = 0, uiMax = 500, uiStep = 10, scale = BaseManualScale.TIMES_10),
        BaseManualSpec("inertia", "Inercia (cmd19)", 19, "",
            uiMin = 0, uiMax = 500, uiStep = 10, scale = BaseManualScale.TIMES_1),
        // Solo lectura en v0.5: escala sin confirmar (probable x10).
        BaseManualSpec("spring", "Muelle / centrado", 9, "",
            uiMin = 0, uiMax = 100, uiStep = 1, scale = BaseManualScale.TIMES_1,
            writable = false, scaleConfirmed = false),
        BaseManualSpec("max_speed", "Velocidad máxima", 10, "%",
            uiMin = 10, uiMax = 200, uiStep = 1, scale = BaseManualScale.TIMES_10),
        BaseManualSpec("eq1", "Ecualizador de fuerza · 7,5 Hz", 14, "",
            uiMin = 0, uiMax = 260, uiStep = 5, scale = BaseManualScale.TIMES_1),
        BaseManualSpec("eq2", "Ecualizador de fuerza · 13 Hz", 15, "",
            uiMin = 0, uiMax = 260, uiStep = 5, scale = BaseManualScale.TIMES_1),
        BaseManualSpec("eq3", "Ecualizador de fuerza · 22,5 Hz", 16, "",
            uiMin = 0, uiMax = 260, uiStep = 5, scale = BaseManualScale.TIMES_1),
        BaseManualSpec("eq4", "Ecualizador de fuerza · 39 Hz", 17, "",
            uiMin = 0, uiMax = 260, uiStep = 5, scale = BaseManualScale.TIMES_1),
        BaseManualSpec("eq5", "Ecualizador de fuerza · 60 Hz", 20, "",
            uiMin = 0, uiMax = 260, uiStep = 5, scale = BaseManualScale.TIMES_1),
        BaseManualSpec("eq6", "Ecualizador de fuerza · 100 Hz", 44, "",
            uiMin = 0, uiMax = 260, uiStep = 5, scale = BaseManualScale.TIMES_1),
        // Solo lectura en v0.5: escala sin confirmar.
        BaseManualSpec("speed_damper", "Amortiguación por velocidad", 25, "",
            uiMin = 0, uiMax = 100, uiStep = 1, scale = BaseManualScale.TIMES_1,
            writable = false, scaleConfirmed = false),
        BaseManualSpec("invert_ffb", "Invertir fuerza del juego", 24, "",
            uiMin = 0, uiMax = 1, uiStep = 1, scale = BaseManualScale.SWITCH),
        BaseManualSpec("hand_protection", "Protección de manos", 13, "",
            uiMin = 0, uiMax = 1, uiStep = 1, scale = BaseManualScale.SWITCH),
        // cmd12: probable filtro FFB. Visible en lectura, nunca escribible.
        BaseManualSpec("road_sensitivity", "Filtro FFB probable (cmd12)", 12, "",
            uiMin = 0, uiMax = 100, uiStep = 1,
            scale = BaseManualScale.READ_ONLY_RAW, writable = false),
    )

    private val byId: Map<String, BaseManualSpec> = specs.associateBy { it.id }

    fun spec(id: String): BaseManualSpec? = byId[id]

    /** true solo si [id] está en la lista blanca y es escribible. */
    fun isWritable(id: String): Boolean = byId[id]?.writable == true

    /**
     * Valida un valor UI destino. Devuelve los motivos de rechazo en
     * español (vacío = válido). No recorta en silencio: fuera de rango
     * es error, no clamp.
     */
    fun validateUi(id: String, valorUi: Int): List<String> {
        val spec = byId[id]
            ?: return listOf("«$id» no está en la lista blanca de la Base; no se escribe.")
        if (!spec.writable) {
            return listOf(
                if (!spec.scaleConfirmed) {
                    "«${spec.labelEs}» es de solo lectura en esta versión: " +
                        "su escala aún no está confirmada y no se escribe."
                } else {
                    "«${spec.labelEs}» es de solo lectura; no se escribe nunca desde aquí."
                },
            )
        }
        val reasons = mutableListOf<String>()
        if (valorUi !in spec.uiMin..spec.uiMax) {
            reasons += "«${spec.labelEs}» = $valorUi${spec.unit} fuera del rango " +
                "seguro ${spec.uiMin}–${spec.uiMax}${spec.unit}."
        }
        if (spec.isAngle && valorUi % 2 != 0) {
            reasons += "El ángulo total debe ser par para convertirlo a grados " +
                "por lado (total/2); $valorUi° no lo es."
        }
        return reasons
    }

    /** UI -> crudo en cable. Falla si no es válido (ver [validateUi]). */
    fun uiToRaw(id: String, valorUi: Int): Result<Int> {
        val reasons = validateUi(id, valorUi)
        if (reasons.isNotEmpty()) {
            return Result.failure(IllegalArgumentException(reasons.joinToString(" ")))
        }
        val spec = byId.getValue(id)
        val raw = when (spec.scale) {
            BaseManualScale.ANGLE_TOTAL_TO_PER_SIDE -> valorUi / 2
            BaseManualScale.TIMES_10 -> valorUi * 10
            BaseManualScale.TIMES_1, BaseManualScale.SWITCH -> valorUi
            BaseManualScale.READ_ONLY_RAW -> valorUi // inalcanzable: writable=false
        }
        return Result.success(raw)
    }

    /**
     * Crudo leído -> UI exacta, o null si no existe UI entera exacta
     * (p. ej. crudo x10 no múltiplo de 10) o el id no está en la lista.
     * No valida rango: una lectura real fuera del rango seguro se muestra
     * tal cual; lo que se valida es el destino al escribir.
     * Para cmd12 devuelve el crudo (solo lectura, sin interpretar).
     */
    fun rawToUi(id: String, raw: Int): Int? {
        val spec = byId[id] ?: return null
        return when (spec.scale) {
            BaseManualScale.ANGLE_TOTAL_TO_PER_SIDE -> raw * 2
            BaseManualScale.TIMES_10 -> if (raw % 10 == 0) raw / 10 else null
            BaseManualScale.TIMES_1, BaseManualScale.SWITCH,
            BaseManualScale.READ_ONLY_RAW -> raw
        }
    }

    /**
     * Motivos por los que un cambio UI exige confirmación explícita
     * (vacío = cambio normal). Reglas: salto > 20 puntos UI, ángulo
     * > 180° totales, cualquier cambio de invertir FFB o de la
     * protección de manos (activarla también, B6-1), y cualquier cambio
     * con escala sin confirmar.
     */
    fun confirmationReasons(id: String, fromUi: Int, toUi: Int): List<String> {
        val spec = byId[id] ?: return listOf("«$id» no está en la lista blanca.")
        if (fromUi == toUi) return emptyList()
        val reasons = mutableListOf<String>()
        when {
            id == "invert_ffb" ->
                reasons += "Se invierte el sentido de la fuerza del juego."
            id == "hand_protection" ->
                reasons += if (toUi == 0) {
                    "Se desactiva la protección de manos."
                } else {
                    "Se activa la protección de manos."
                }
            spec.isAngle && abs(toUi - fromUi) > LARGE_ANGLE_DEGREES ->
                reasons += "El ángulo cambia ${abs(toUi - fromUi)}° totales " +
                    "(de $fromUi° a $toUi°), más de $LARGE_ANGLE_DEGREES°."
            !spec.isAngle && !spec.isSwitch &&
                abs(toUi - fromUi) > LARGE_CHANGE_POINTS ->
                reasons += "«${spec.labelEs}» cambia ${abs(toUi - fromUi)} puntos " +
                    "(de $fromUi${spec.unit} a $toUi${spec.unit}), " +
                    "más de $LARGE_CHANGE_POINTS."
        }
        if (!spec.scaleConfirmed) {
            reasons += "La escala de «${spec.labelEs}» aún no está confirmada " +
                "contra la app oficial (se supone ×1)."
        }
        return reasons
    }

    fun isLargeChange(id: String, fromUi: Int, toUi: Int): Boolean =
        confirmationReasons(id, fromUi, toUi).isNotEmpty()

    /** Un cambio manual planificado, con snapshot previo en crudo. */
    data class PlannedChange(
        val id: String,
        val cmd: Int,
        /** Valor UI leído antes (null si el crudo no tiene UI exacta). */
        val fromUi: Int?,
        val toUi: Int,
        /** Snapshot previo: crudo exacto leído, para deshacer/rollback. */
        val fromRaw: Int,
        /** Crudo destino que debe escribirse y verificarse leyendo. */
        val toRaw: Int,
        val confirmationReasons: List<String>,
    ) {
        val needsConfirmation: Boolean get() = confirmationReasons.isNotEmpty()
    }

    /**
     * Planifica aplicar [targetUi] sobre el valor **leído** [currentRaw].
     * Sin lectura previa no hay plan (nunca se inventa el valor actual),
     * y un destino igual al actual en crudo se rechaza como «sin cambio».
     * Quien ejecute debe: guardar [PlannedChange.fromRaw] como snapshot,
     * escribir [PlannedChange.toRaw], verificar **leyendo** (sin ack
     * espejo fiable) y, si no coincide, restaurar el snapshot.
     */
    fun planChange(id: String, currentRaw: Int?, targetUi: Int): Result<PlannedChange> {
        val spec = byId[id]
            ?: return Result.failure(
                IllegalArgumentException("«$id» no está en la lista blanca de la Base."),
            )
        if (currentRaw == null) {
            return Result.failure(
                IllegalStateException(
                    "Sin lectura previa de «${spec.labelEs}» no se escribe nada.",
                ),
            )
        }
        val toRaw = uiToRaw(id, targetUi).getOrElse { return Result.failure(it) }
        if (toRaw == currentRaw) {
            return Result.failure(
                IllegalArgumentException(
                    "«${spec.labelEs}» ya está en $targetUi${spec.unit}; sin cambio.",
                ),
            )
        }
        val fromUi = rawToUi(id, currentRaw)
        // Sin UI exacta previa, el salto se estima en crudo convertido:
        // ante la duda se confirma (fromUi aproximado solo para el umbral).
        val fromUiForThreshold = fromUi ?: when (spec.scale) {
            BaseManualScale.TIMES_10 -> currentRaw / 10
            BaseManualScale.ANGLE_TOTAL_TO_PER_SIDE -> currentRaw * 2
            else -> currentRaw
        }
        return Result.success(
            PlannedChange(
                id = id,
                cmd = spec.cmd,
                fromUi = fromUi,
                toUi = targetUi,
                fromRaw = currentRaw,
                toRaw = toRaw,
                confirmationReasons =
                    confirmationReasons(id, fromUiForThreshold, targetUi),
            ),
        )
    }

    /** Snapshot previo en crudo de un conjunto de parámetros leídos. */
    data class Snapshot(val valuesRaw: Map<String, Int>)

    /**
     * Construye el snapshot previo para [ids] desde lecturas crudas.
     * Falla si falta la lectura de alguno o si algún id no es escribible
     * de la lista blanca (cmd12 y desconocidos nunca entran en un plan
     * de escritura, ni siquiera como snapshot a restaurar).
     */
    fun planSnapshot(ids: Collection<String>, readsRaw: Map<String, Int>): Result<Snapshot> {
        val values = LinkedHashMap<String, Int>()
        for (id in ids) {
            val spec = byId[id]
                ?: return Result.failure(
                    IllegalArgumentException("«$id» no está en la lista blanca de la Base."),
                )
            if (!spec.writable) {
                return Result.failure(
                    IllegalArgumentException(
                        "«${spec.labelEs}» es de solo lectura; fuera del snapshot.",
                    ),
                )
            }
            val raw = readsRaw[id]
                ?: return Result.failure(
                    IllegalStateException(
                        "Falta la lectura previa de «${spec.labelEs}»; " +
                            "no se escribe nada.",
                    ),
                )
            values[id] = raw
        }
        if (values.isEmpty()) {
            return Result.failure(IllegalArgumentException("Snapshot vacío."))
        }
        return Result.success(Snapshot(values))
    }

    /** Escritura cruda de restauración (undo/rollback), ya validada. */
    data class RawRestore(val id: String, val cmd: Int, val fromRaw: Int, val toRaw: Int)

    /**
     * Plan de deshacer: restaurar el [snapshot] sobre el estado leído
     * [currentRaw]. Solo incluye parámetros que difieren; lista vacía =
     * ya está como en el snapshot (nada que deshacer). Valida que cada
     * crudo del snapshot caiga dentro del rango seguro convertido, para
     * no restaurar jamás un crudo corrupto o fuera de rango; un crudo
     * exacto sin UI entera (p. ej. FFB 705) sí se restaura tal cual.
     * Cada restauración debe verificarse leyendo, igual que la escritura.
     */
    fun planUndo(
        snapshot: Snapshot,
        currentRaw: Map<String, Int>,
    ): Result<List<RawRestore>> {
        val restores = mutableListOf<RawRestore>()
        for ((id, snapshotRaw) in snapshot.valuesRaw) {
            val spec = byId[id]
                ?: return Result.failure(
                    IllegalArgumentException("«$id» no está en la lista blanca de la Base."),
                )
            if (!spec.writable) {
                return Result.failure(
                    IllegalArgumentException(
                        "«${spec.labelEs}» es de solo lectura; no se restaura.",
                    ),
                )
            }
            val (rawMin, rawMax) = when (spec.scale) {
                BaseManualScale.ANGLE_TOTAL_TO_PER_SIDE ->
                    (spec.uiMin / 2) to (spec.uiMax / 2)
                BaseManualScale.TIMES_10 -> (spec.uiMin * 10) to (spec.uiMax * 10)
                else -> spec.uiMin to spec.uiMax
            }
            if (snapshotRaw !in rawMin..rawMax) {
                return Result.failure(
                    IllegalArgumentException(
                        "El snapshot de «${spec.labelEs}» (crudo $snapshotRaw) está " +
                            "fuera del rango seguro $rawMin–$rawMax; no se restaura.",
                    ),
                )
            }
            val current = currentRaw[id]
                ?: return Result.failure(
                    IllegalStateException(
                        "Falta la lectura actual de «${spec.labelEs}» para deshacer.",
                    ),
                )
            if (current != snapshotRaw) {
                restores += RawRestore(id, spec.cmd, fromRaw = current, toRaw = snapshotRaw)
            }
        }
        return Result.success(restores)
    }
}
