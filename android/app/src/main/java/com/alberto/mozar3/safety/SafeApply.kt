package com.alberto.mozar3.safety

/**
 * Aplicación segura de ajustes al Moza R3 (hardware FFB).
 *
 * Reglas que impone esta capa, sin excepción:
 *  - Solo lectura por defecto: no escribe hasta que la primera sesión real
 *    valide lectura de ángulo + escritura reversible ([Config.writesEnabled]).
 *  - Nada se escribe sin snapshot previo leído del dispositivo; si una
 *    lectura del plan falla, se aborta sin escribir nada.
 *  - Solo se escribe el diff, en orden seguro (protección y bajada de fuerza
 *    primero; subida de fuerza y desactivar protección, al final).
 *  - Lista negra dura: calibración, reset, firmware, modo BLE/trabajo,
 *    torque unlock y parámetros sin comando confirmado nunca se aplican,
 *    vengan de donde vengan (preset importado, voz o UI).
 *  - Verificación por lectura de vuelta de todo el plan; ante cualquier
 *    fallo, rollback al snapshot y verificación del rollback. Si el
 *    rollback falla, estado [ApplyResult.NeedsOfficialApp] y no se sigue
 *    escribiendo.
 *  - Confirmación proporcional al riesgo antes de escribir.
 *  - Invertir FFB (cmd 24) y protección de manos (cmd 13) son
 *    interruptores protegidos: un origen genérico (perfil de coche,
 *    preset oficial/guardado, voz de perfil/dureza o cualquier lote)
 *    jamás los escribe, ni siquiera si se cuelan en el mapa destino;
 *    se rechaza el conjunto entero sin escribir nada. Solo una acción
 *    explícita confirmada que los nombra (switch manual, frase de voz
 *    que solo pide eso, o la restauración de configuración conocida
 *    cuyo diálogo los lista) puede tocarlos
 *    ([ApplyOrigin.EXPLICIT_CONFIRMED]).
 *
 * Esta capa no conoce BLE: habla con [ParameterTransport], que la capa de
 * protocolo implementa sobre FFE0/FFE1 (una trama por parámetro, ack espejo
 * o timeout corto). Así se puede probar con un transporte falso.
 */

/** Grupo de orden de escritura. El orden de declaración es el orden seguro. */
enum class OrderGroup {
    /** Activar protección de manos: siempre lo primero. */
    PROTECTION_ON,
    /** Bajar FFB/par: reduce fuerza antes de tocar nada más. */
    FORCE_DOWN,
    ANGLE_LIMIT,
    GAME_ANGLE,
    SOFT_LIMIT,
    MECHANICS,
    EQUALIZER_CURVE,
    INVERT_FFB,
    /** Subir FFB/par: solo con ángulo y límites ya en su sitio. */
    FORCE_UP,
    /** Desactivar protección (drift): lo último y con confirmación. */
    PROTECTION_OFF,
    OTHER,
}

enum class Risk { LOW, MEDIUM, HIGH }

/**
 * Procedencia de una aplicación, para la salvaguarda de interruptores
 * protegidos (invertir FFB / protección de manos).
 */
enum class ApplyOrigin {
    /**
     * Perfil, preset, voz genérica (perfil/dureza/lote) o cualquier
     * llamada sin procedencia explícita: nunca escribe invertir FFB
     * ni protección de manos. Es el valor por defecto (fail-closed).
     */
    GENERIC,

    /**
     * Acción explícita confirmada que nombra el interruptor: switch
     * manual, frase de voz que solo pide invertir/protección, o
     * restauración de configuración conocida con diálogo que lista
     * invertir/protección. No salta la confirmación: [SafeApply] sigue
     * exigiendo el confirmer (la UI/voz solo puede darla por hecha tras
     * su diálogo/«sí» específico).
     */
    EXPLICIT_CONFIRMED,
}

/**
 * Descriptor de un parámetro aplicable. [id] es el identificador canónico
 * en inglés del esquema de perfiles (p. ej. "gameFfbPercent").
 *
 * [commandConfirmed] debe ser false para parámetros sin cmd confirmado
 * (filtro FFB, sensibilidad de carretera, LED ESX sin validar...): viajan
 * como informativos y esta capa los rechaza si alguien intenta aplicarlos.
 */
data class ParameterDescriptor(
    val id: String,
    val minValue: Int,
    val maxValue: Int,
    val orderGroup: OrderGroup = OrderGroup.OTHER,
    val risk: Risk = Risk.LOW,
    val commandConfirmed: Boolean = true,
    /** true si el parámetro es un ángulo en grados totales. */
    val isAngleDegreesTotal: Boolean = false,
    /** true si es FFB/par en % (para ordenar subida/bajada y confirmar). */
    val isForcePercent: Boolean = false,
    /** true si es el interruptor de protección de manos (1 = activada). */
    val isHandProtection: Boolean = false,
) {
    /**
     * Interruptor protegido (B6-1): protección de manos o invertir FFB.
     * Solo [ApplyOrigin.EXPLICIT_CONFIRMED] puede escribirlo.
     */
    val isProtectedSwitch: Boolean
        get() = isHandProtection || orderGroup == OrderGroup.INVERT_FFB
}

/** Transporte de un parámetro cada vez. Devuelve null/false si no hay ack. */
interface ParameterTransport {
    /** Lee el valor actual; null si no hay respuesta válida. */
    suspend fun read(parameterId: String): Int?

    /** Escribe y espera ack; false si timeout o error. No reintenta dentro. */
    suspend fun write(parameterId: String, value: Int): Boolean

    fun isConnected(): Boolean
}

data class Config(
    /** false = modo solo lectura (estado inicial hasta validar en real). */
    val writesEnabled: Boolean = false,
    /**
     * false hasta que la primera lectura confirme si el ángulo en cable es
     * giro total o grados por lado. Mientras tanto, cambiar el ángulo exige
     * confirmación expresa mostrando el valor que se enviaría.
     */
    val angleSemanticsConfirmed: Boolean = false,
    /** Subida de fuerza (puntos %) que exige confirmación. */
    val forceIncreaseConfirmThreshold: Int = 20,
    /** Cambio de ángulo (grados totales) que exige confirmación. */
    val angleChangeConfirmThreshold: Int = 180,
    /** Nº de parámetros cambiados a partir del cual se confirma el conjunto. */
    val bulkChangeConfirmThreshold: Int = 6,
    /** Reintentos por escritura sin ack. Máximo 1; nunca ráfagas. */
    val maxWriteRetries: Int = 1,
)

data class ConfirmationRequest(
    val title: String,
    val reasons: List<String>,
    val changes: List<Change>,
)

data class Change(
    val parameterId: String,
    val fromValue: Int,
    val toValue: Int,
)

enum class ParamOutcome { OK, UNCHANGED, NOT_VERIFIED, VALUE_MISMATCH, WRITE_FAILED }

data class ParamReport(
    val parameterId: String,
    val expected: Int,
    val readBack: Int?,
    val outcome: ParamOutcome,
)

sealed interface ApplyResult {
    /** Todo verificado por lectura. [snapshotBefore] permite deshacer. */
    data class Applied(
        val changes: List<Change>,
        val reports: List<ParamReport>,
        val snapshotBefore: Map<String, Int>,
    ) : ApplyResult

    /** El diff era vacío: ya estaba aplicado, no se escribió nada. */
    data class AlreadyApplied(val snapshot: Map<String, Int>) : ApplyResult

    /** Rechazado antes de escribir (validación, lista negra, solo lectura). */
    data class Rejected(val reasons: List<String>) : ApplyResult

    /** Faltaba confirmación o el usuario la denegó. No se escribió nada. */
    data class NotConfirmed(val request: ConfirmationRequest) : ApplyResult

    /** Falló algo escribiendo/verificando y el rollback quedó verificado. */
    data class RolledBack(
        val failure: String,
        val reports: List<ParamReport>,
        val snapshotBefore: Map<String, Int>,
    ) : ApplyResult

    /**
     * Desconexión a mitad: no se sabe qué quedó aplicado. Al reconectar hay
     * que leer el estado real antes de decidir completar o deshacer.
     */
    data class PartialUnknown(
        val failure: String,
        val writtenSoFar: List<Change>,
        val snapshotBefore: Map<String, Int>,
    ) : ApplyResult

    /** El rollback también falló: parar y revisar en la app oficial. */
    data class NeedsOfficialApp(
        val failure: String,
        val snapshotBefore: Map<String, Int>,
    ) : ApplyResult
}

/**
 * Lista negra dura por id. Aunque un descriptor diga lo contrario, estos
 * conceptos jamás se aplican desde esta app en v1.
 */
object Blacklist {
    /** Tokens completos prohibidos (nunca subcadenas: «ota» ≠ «Total»). */
    private val forbiddenExactTokens = setOf(
        "ota", "reset", "firmware", "unlock", "factory",
        "mcu", "bootloader", "identity", "serial",
    )

    /** Prefijos de token prohibidos: calibrate/calibration, recentrado… */
    private val forbiddenTokenPrefixes = listOf(
        "calibrat", "recalibrat", "recentr",
    )

    /** Pares de tokens consecutivos prohibidos, en cualquier orden. */
    private val forbiddenTokenPairs = setOf(
        setOf("ble", "mode"),
        setOf("work", "mode"),
        setOf("usb", "mode"),
        setOf("torque", "unlock"),
    )

    /** Formas compuestas sin camelCase ni separadores (un solo token). */
    private val forbiddenCompounds = setOf(
        "blemode", "workmode", "usbmode", "torqueunlock", "factoryreset",
    )

    /**
     * Trocea un id camelCase/snake_case/kebab en tokens en minúsculas:
     * «steeringAngleDegreesTotal» → [steering, angle, degrees, total];
     * «base_angle_max» → [base, angle, max]; «OTAUpdate» → [ota, update].
     */
    private fun tokensOf(parameterId: String): List<String> {
        val tokens = mutableListOf<String>()
        val current = StringBuilder()
        fun flush() {
            if (current.isNotEmpty()) {
                tokens += current.toString().lowercase()
                current.clear()
            }
        }
        for ((index, ch) in parameterId.withIndex()) {
            when {
                !ch.isLetterOrDigit() -> flush()
                ch.isUpperCase() && current.isNotEmpty() -> {
                    val prev = parameterId[index - 1]
                    val next = parameterId.getOrNull(index + 1)
                    // Corte minúscula/dígito→mayúscula («angleTotal») y
                    // fin de sigla («OTAUpdate»: corte antes de la U).
                    if (prev.isLowerCase() || prev.isDigit() ||
                        (prev.isUpperCase() && next != null && next.isLowerCase())
                    ) {
                        flush()
                    }
                    current.append(ch)
                }
                ch.isDigit() && current.isNotEmpty() && current.last().isLetter() -> {
                    flush()
                    current.append(ch)
                }
                ch.isLetter() && current.isNotEmpty() && current.last().isDigit() -> {
                    flush()
                    current.append(ch)
                }
                else -> current.append(ch)
            }
        }
        flush()
        return tokens
    }

    fun isBlacklisted(parameterId: String): Boolean {
        val tokens = tokensOf(parameterId)
        if (tokens.any { it in forbiddenExactTokens || it in forbiddenCompounds }) {
            return true
        }
        if (tokens.any { token ->
                forbiddenTokenPrefixes.any { token.startsWith(it) }
            }
        ) {
            return true
        }
        return tokens.zipWithNext().any { (a, b) ->
            setOf(a, b) in forbiddenTokenPairs
        }
    }
}

class SafeApply(
    private val transport: ParameterTransport,
    private val descriptors: Map<String, ParameterDescriptor>,
    private val config: Config = Config(),
    /** Devuelve true si el usuario confirma. Null = no hay quien confirme. */
    private val confirmer: (suspend (ConfirmationRequest) -> Boolean)? = null,
) {
    /** Snapshot anterior a la última aplicación verificada (para deshacer). */
    var lastSnapshotBefore: Map<String, Int>? = null
        private set

    /** true tras un rollback fallido: no se escribe nada más en la sesión. */
    var blockedUntilOfficialCheck: Boolean = false
        private set

    /**
     * Aplica [target] (id -> valor destino). Los valores de ángulo van en
     * grados totales; la conversión a cable la hace el transporte según la
     * semántica ya confirmada.
     */
    suspend fun apply(
        target: Map<String, Int>,
        title: String,
        origin: ApplyOrigin = ApplyOrigin.GENERIC,
    ): ApplyResult {
        if (blockedUntilOfficialCheck) {
            return ApplyResult.Rejected(
                listOf("Escritura bloqueada: revisa el estado en la app oficial."),
            )
        }
        if (!config.writesEnabled) {
            return ApplyResult.Rejected(
                listOf("Modo solo lectura: la escritura aún no está validada en el R3 real."),
            )
        }
        if (!transport.isConnected()) {
            return ApplyResult.Rejected(listOf("Sin conexión Bluetooth con el R3."))
        }
        validate(target, origin)?.let { return ApplyResult.Rejected(it) }

        // Snapshot: leer todo el plan antes de escribir nada.
        val snapshot = LinkedHashMap<String, Int>()
        for (id in target.keys) {
            val value = try {
                transport.read(id)
            } catch (e: Exception) {
                null
            }
            if (value == null) {
                return ApplyResult.Rejected(
                    listOf("No se pudo leer «$id»; no se ha escrito nada."),
                )
            }
            snapshot[id] = value
        }

        val changes = target.entries
            .filter { (id, to) -> snapshot[id] != to }
            .map { (id, to) -> Change(id, snapshot.getValue(id), to) }
        if (changes.isEmpty()) return ApplyResult.AlreadyApplied(snapshot)

        confirmationReasons(changes).takeIf { it.isNotEmpty() }?.let { reasons ->
            val request = ConfirmationRequest(title, reasons, changes)
            val confirmed = confirmer?.invoke(request) ?: false
            if (!confirmed) return ApplyResult.NotConfirmed(request)
        }

        return execute(changes, target, snapshot)
    }

    /**
     * Deshace la última aplicación verificada restaurando su snapshot.
     * Pasa por la misma validación, orden seguro y confirmaciones.
     */
    suspend fun undo(title: String = "Deshacer"): ApplyResult {
        val snapshot = lastSnapshotBefore
            ?: return ApplyResult.Rejected(listOf("No hay nada que deshacer."))
        // El snapshot solo puede traer un interruptor protegido si la
        // aplicación original fue explícita; deshacerla es también una
        // acción explícita del usuario y la confirmación de abajo (vía
        // confirmer) sigue aplicando a cualquier cambio del interruptor.
        val result = apply(snapshot, title, ApplyOrigin.EXPLICIT_CONFIRMED)
        if (result is ApplyResult.Applied || result is ApplyResult.AlreadyApplied) {
            lastSnapshotBefore = null
        }
        return result
    }

    private fun validate(
        target: Map<String, Int>,
        origin: ApplyOrigin,
    ): List<String>? {
        if (target.isEmpty()) return listOf("No hay parámetros que aplicar.")
        val reasons = mutableListOf<String>()
        for ((id, value) in target) {
            val descriptor = descriptors[id]
            when {
                Blacklist.isBlacklisted(id) ->
                    reasons += "«$id» está en la lista negra y nunca se aplica desde esta app."
                descriptor == null ->
                    reasons += "Parámetro desconocido: «$id»."
                !descriptor.commandConfirmed ->
                    reasons += "«$id» no tiene comando confirmado; es solo informativo."
                descriptor.isProtectedSwitch && origin != ApplyOrigin.EXPLICIT_CONFIRMED ->
                    reasons += "«$id» (invertir FFB / protección de manos) no se " +
                        "escribe desde un perfil, preset o lote genérico; solo " +
                        "con una acción explícita confirmada que lo nombre " +
                        "(interruptor manual o voz explícita). " +
                        "No se ha escrito nada."
                value !in descriptor.minValue..descriptor.maxValue ->
                    reasons += "«$id» = $value fuera de rango " +
                        "(${descriptor.minValue}–${descriptor.maxValue}); no se recorta en silencio."
            }
        }
        return reasons.takeIf { it.isNotEmpty() }
    }

    private fun confirmationReasons(changes: List<Change>): List<String> {
        val reasons = mutableListOf<String>()
        if (changes.size >= config.bulkChangeConfirmThreshold) {
            reasons += "Se cambian ${changes.size} parámetros a la vez."
        }
        for (change in changes) {
            val descriptor = descriptors.getValue(change.parameterId)
            when {
                descriptor.isHandProtection ->
                    reasons += if (change.toValue == 0) {
                        "Se desactiva la protección de manos."
                    } else {
                        "Se activa la protección de manos."
                    }
                descriptor.orderGroup == OrderGroup.INVERT_FFB ->
                    reasons += "Se cambia invertir FFB " +
                        "(${change.fromValue} -> ${change.toValue})."
                descriptor.isForcePercent &&
                    change.toValue - change.fromValue > config.forceIncreaseConfirmThreshold ->
                    reasons += "La fuerza sube de ${change.fromValue} % a ${change.toValue} %."
                descriptor.isAngleDegreesTotal && !config.angleSemanticsConfirmed ->
                    reasons += "El ángulo aún no está validado en el R3 real " +
                        "(${change.fromValue}° → ${change.toValue}° totales)."
                descriptor.isAngleDegreesTotal &&
                    kotlin.math.abs(change.toValue - change.fromValue) >
                    config.angleChangeConfirmThreshold ->
                    reasons += "El ángulo cambia de ${change.fromValue}° a ${change.toValue}°."
                descriptor.risk == Risk.HIGH ->
                    reasons += "«${change.parameterId}» es un ajuste de riesgo alto."
            }
        }
        return reasons.distinct()
    }

    /** Grupo efectivo: protección y fuerza dependen de la dirección. */
    private fun effectiveGroup(change: Change): OrderGroup {
        val descriptor = descriptors.getValue(change.parameterId)
        return when {
            descriptor.isHandProtection ->
                if (change.toValue == 0) OrderGroup.PROTECTION_OFF
                else OrderGroup.PROTECTION_ON
            descriptor.isForcePercent ->
                if (change.toValue < change.fromValue) OrderGroup.FORCE_DOWN
                else OrderGroup.FORCE_UP
            else -> descriptor.orderGroup
        }
    }

    private fun safeOrder(changes: List<Change>): List<Change> =
        changes.sortedWith(
            compareBy<Change> { effectiveGroup(it).ordinal }
                .thenBy { it.parameterId },
        )

    private suspend fun execute(
        changes: List<Change>,
        target: Map<String, Int>,
        snapshot: Map<String, Int>,
    ): ApplyResult {
        val written = mutableListOf<Change>()
        for (change in safeOrder(changes)) {
            if (!transport.isConnected()) {
                return ApplyResult.PartialUnknown(
                    "Desconexión Bluetooth a mitad de la aplicación.",
                    written.toList(),
                    snapshot,
                )
            }
            val acked = writeWithRetry(change.parameterId, change.toValue)
            if (!acked) {
                return rollback(
                    "Sin confirmación al escribir «${change.parameterId}».",
                    snapshot,
                )
            }
            written += change
        }

        // Verificación: leer de vuelta todo el plan, no solo el diff.
        val reports = mutableListOf<ParamReport>()
        var allOk = true
        for ((id, expected) in target) {
            val readBack = try {
                transport.read(id)
            } catch (e: Exception) {
                null
            }
            val outcome = when {
                readBack == null -> ParamOutcome.NOT_VERIFIED
                readBack == expected && snapshot[id] == expected -> ParamOutcome.UNCHANGED
                readBack == expected -> ParamOutcome.OK
                else -> ParamOutcome.VALUE_MISMATCH
            }
            if (outcome == ParamOutcome.NOT_VERIFIED ||
                outcome == ParamOutcome.VALUE_MISMATCH
            ) {
                allOk = false
            }
            reports += ParamReport(id, expected, readBack, outcome)
        }
        if (!allOk) {
            return rollback("La verificación por lectura no coincide.", snapshot, reports)
        }

        lastSnapshotBefore = snapshot
        return ApplyResult.Applied(changes, reports, snapshot)
    }

    private suspend fun writeWithRetry(parameterId: String, value: Int): Boolean {
        var attempts = 0
        while (true) {
            val acked = try {
                transport.write(parameterId, value)
            } catch (e: Exception) {
                false
            }
            if (acked) return true
            if (attempts >= config.maxWriteRetries.coerceIn(0, 1)) return false
            attempts++
            if (!transport.isConnected()) return false
        }
    }

    /**
     * Restaura el snapshot en orden seguro (bajar fuerza y reactivar
     * protección primero; ángulo al final dentro de su grupo) y verifica
     * leyendo. Solo se reescriben los parámetros que difieren del snapshot
     * según la última lectura posible; si no se puede leer, se reescribe
     * el snapshot completo del plan.
     */
    private suspend fun rollback(
        failure: String,
        snapshot: Map<String, Int>,
        reports: List<ParamReport> = emptyList(),
    ): ApplyResult {
        if (!transport.isConnected()) {
            return ApplyResult.PartialUnknown(failure, emptyList(), snapshot)
        }
        val restoreChanges = snapshot.entries.map { (id, value) ->
            // fromValue desconocido con certeza: se usa el destino como
            // referencia solo para ordenar por dirección cuando se conoce.
            val known = reports.firstOrNull { it.parameterId == id }?.readBack
            Change(id, known ?: value, value)
        }
        for (change in safeOrder(restoreChanges)) {
            if (!writeWithRetry(change.parameterId, change.toValue)) {
                blockedUntilOfficialCheck = true
                return ApplyResult.NeedsOfficialApp(
                    "$failure Además falló el rollback en «${change.parameterId}».",
                    snapshot,
                )
            }
        }
        for ((id, expected) in snapshot) {
            val readBack = try {
                transport.read(id)
            } catch (e: Exception) {
                null
            }
            if (readBack != expected) {
                blockedUntilOfficialCheck = true
                return ApplyResult.NeedsOfficialApp(
                    "$failure El rollback de «$id» no se pudo verificar.",
                    snapshot,
                )
            }
        }
        return ApplyResult.RolledBack(failure, reports, snapshot)
    }
}
