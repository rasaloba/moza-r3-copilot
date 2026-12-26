package com.alberto.mozar3.safety

import com.alberto.mozar3.ble.BleManager
import com.alberto.mozar3.protocol.MozaCodec
import com.alberto.mozar3.protocol.MozaCommands
import com.alberto.mozar3.protocol.MozaFrame
import com.alberto.mozar3.protocol.MozaParser
import com.alberto.mozar3.protocol.PedalLive
import kotlinx.coroutines.CancellableContinuation
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Adaptador [ParameterTransport] (SafeApply) sobre BLE real:
 * [BleManager] (FFE0/FFE1, cola GATT serializada) + [MozaCommands]
 * (lista blanca base device 19) + [MozaCodec]/[MozaParser].
 *
 * Seguridad (hardware FFB), en este orden:
 *  - Lecturas primero: [read] está permitida en modo solo lectura y es la
 *    vía para validar el R3 real (p. ej. leer el ángulo y compararlo con
 *    la app oficial) antes de habilitar nada más.
 *  - Escritura rechazada si no validada: [write] devuelve `false` sin
 *    construir ni enviar trama mientras [writesValidated] sea falso.
 *    Por defecto sigue el flag de [BleManager.isWriteEnabled], que a su
 *    vez rechaza en la capa BLE: doble cerrojo. SafeApply añade el
 *    tercero con `Config.writesEnabled`.
 *  - Solo lista blanca: ids desconocidos, en lista negra o sin comando
 *    confirmado (filtro FFB, LED ESX, pedales, dash...) devuelven
 *    null/false sin enviar bytes. El ángulo con
 *    `angle_send_mode=pending` tampoco se escribe (lo impone
 *    [MozaCommands.writeAngleDegreesTotal]).
 *  - Una petición en vuelo: un [Mutex] serializa lectura/escritura y la
 *    respuesta se empareja por espejo (grupo+0x80, device 0x31, mismo
 *    cmd). Las tramas espontáneas 0x0E/0x21 se ignoran.
 *  - Ack de escritura no garantizado: si no llega ack espejo con el valor
 *    esperado, la escritura solo se da por buena si la lectura posterior
 *    devuelve el valor destino (criterio M3 de wave2-parser-spec).
 *
 * Integración: [BleManager] tiene un único `Listener`; quien lo cree debe
 * reenviar aquí `onNotification` -> [handleNotification] y
 * `onStateChanged` -> [handleStateChanged]. Sin ese reenvío, toda lectura
 * agotará el timeout y devolverá null (nunca un valor inventado).
 */
class BleParameterTransport(
    private val ble: BleManager,
    /**
     * Semántica del ángulo en cable: `PER_SIDE` confirmada en el R3 real
     * (crudo 450 con oficial 900°), así que la lectura devuelve grados
     * totales (450 × 2 = 900). Escribir ángulo sigue bloqueado por la
     * vía genérica (cerrojo de escritura).
     */
    private val angleSendMode: () -> MozaCommands.AngleSendMode = {
        MozaCommands.AngleSendMode.PER_SIDE
    },
    /**
     * Cerrojo de escritura. Null = seguir [BleManager.isWriteEnabled]
     * (flag de validación + estado READY). Solo debe dar verdadero tras
     * validar lectura + escritura reversible en el R3 real.
     */
    private val writesValidated: (() -> Boolean)? = null,
    /** Timeout esperando la respuesta espejo de una lectura. */
    private val responseTimeoutMs: Long = 5_000,
    /** Timeout esperando el ack espejo de una escritura antes de releer. */
    private val ackTimeoutMs: Long = 2_000,
    /** Log de diagnóstico sin MAC/serie (tramas en hex y decisiones). */
    private val log: (String) -> Unit = {},
) : ParameterTransport {

    private val mutex = Mutex()
    private val parser = MozaParser()
    private val pendingLock = Any()
    private var pending: Pending? = null

    private class Pending(
        val requestGroup: Int,
        val requestDevice: Int,
        val cmd: Int,
        val continuation: CancellableContinuation<MozaFrame?>,
    )

    override fun isConnected(): Boolean = ble.state == BleManager.State.READY

    private fun writesAllowed(): Boolean =
        writesValidated?.invoke() ?: ble.isWriteEnabled

    /**
     * Lee un parámetro de la lista blanca. Permitida en solo lectura.
     * Devuelve null si no hay conexión, el id no está en lista blanca o
     * no llega respuesta espejo válida antes del timeout.
     *
     * Ángulo: con semántica confirmada devuelve grados totales
     * (`PER_SIDE` multiplica por 2); con `PENDING` devuelve el valor
     * crudo en cable para diagnóstico, NO grados totales.
     */
    /** Lee en unidades UI (ángulo total, x10 dividido). Para SafeApply/voz. */
    override suspend fun read(parameterId: String): Int? {
        val parameter = resolve(parameterId) ?: run {
            log("Lectura rechazada: «$parameterId» fuera de la lista blanca.")
            return null
        }
        val raw = readRaw(parameterId) ?: return null
        return MozaCommands.rawToUi(parameter, raw)
    }

    /** Lee el crudo de cable tal cual (ángulo por lado). Para pantalla/snapshot. */
    suspend fun readRaw(parameterId: String): Int? {
        val parameter = resolve(parameterId) ?: run {
            log("Lectura rechazada: «$parameterId» fuera de la lista blanca.")
            return null
        }
        if (!isConnected()) {
            log("Lectura de «$parameterId» sin conexión (estado ${ble.state}).")
            return null
        }
        return mutex.withLock { readLocked(parameter) }
    }

    /** Lectura cruda SOLO LECTURA de un cmd candidato; null = sin respuesta. */
    suspend fun readCandidateRaw(cmd: Int): Int? {
        if (!CandidateReads.isAllowed(cmd)) {
            log("Lectura candidata rechazada: cmd $cmd fuera de la lista blanca.")
            return null
        }
        if (!isConnected()) {
            log("Lectura candidata cmd $cmd sin conexión (estado ${ble.state}).")
            return null
        }
        return mutex.withLock {
            val (response, sent) = exchange(
                frame = MozaCommands.readBaseCandidate(cmd),
                requestGroup = MozaCommands.GROUP_READ,
                cmd = cmd,
                timeoutMs = 2_000,
                isWrite = false,
            )
            if (!sent) null else response?.valueInt16()
        }
    }

    /** Tanda secuencial de candidatos; sigue aunque uno no responda. */
    suspend fun readAllCandidates(): List<CandidateReads.Result> =
        CandidateReads.CANDIDATES.map { candidate ->
            CandidateReads.Result(candidate.cmd, readCandidateRaw(candidate.cmd))
        }

    /**
     * Salida en vivo de un pedal (device 25, grupo 37): SOLO LECTURA.
     * No existe escritura de pedales en esta app; esto solo pide el %
     * actual (ver [PedalLive]). Comparte el mismo [mutex] que lecturas
     * y escrituras de base, así el polling de la pantalla Pedales se
     * serializa con cualquier aplicación en curso y nunca pelea por el
     * transporte: una petición en vuelo como máximo, y una escritura
     * espera como mucho el timeout corto de esta lectura.
     * Null = sin conexión o sin respuesta espejo en [timeoutMs]
     * (diagnóstico: pedales no responden por BLE; nunca un % inventado).
     */
    suspend fun readPedalLive(
        channel: PedalLive.Channel,
        timeoutMs: Long = 800,
    ): PedalLive.Reading? {
        if (!isConnected()) return null
        return mutex.withLock {
            val (response, sent) = exchange(
                frame = PedalLive.readFrame(channel),
                requestGroup = PedalLive.GROUP_LIVE,
                cmd = channel.cmd,
                timeoutMs = timeoutMs,
                isWrite = false,
                requestDevice = PedalLive.DEVICE_PEDALS,
                quiet = true,
            )
            if (!sent || response == null) null
            else PedalLive.decode(response, channel)
        }
    }

    /**
     * Escribe un parámetro y espera confirmación. Rechazada sin enviar
     * nada si la escritura no está validada, el id está fuera de la lista
     * blanca, el valor sale del rango confirmado o es ángulo con
     * semántica pendiente. No reintenta dentro: de eso se encarga
     * SafeApply (máximo 1) tras snapshot y con rollback.
     */
    override suspend fun write(parameterId: String, value: Int): Boolean {
        if (!writesAllowed()) {
            log("Escritura de «$parameterId» RECHAZADA: aún no validada en el R3 real.")
            return false
        }
        val parameter = resolve(parameterId) ?: run {
            log("Escritura rechazada: «$parameterId» fuera de la lista blanca.")
            return false
        }
        if (!isConnected()) {
            log("Escritura de «$parameterId» sin conexión (estado ${ble.state}).")
            return false
        }
        val raw = MozaCommands.uiToRaw(parameter, value) ?: run {
            log("Escritura de «$parameterId»=$value rechazada: sin conversión UI->cable confirmada.")
            return false
        }
        val frame = try {
            if (parameter.isAngle) {
                MozaCommands.writeAngleDegreesTotal(parameter, value, angleSendMode())
            } else {
                MozaCommands.writeBaseRaw(parameter, raw)
            }
        } catch (e: IllegalArgumentException) {
            log("Escritura de «$parameterId»=$value rechazada: ${e.message}")
            return false
        } catch (e: IllegalStateException) {
            log("Escritura de «$parameterId»=$value rechazada: ${e.message}")
            return false
        }
        val expectedWire = raw
        return mutex.withLock {
            writeLocked(parameter, frame, expectedWire, value, parameterId)
        }
    }

    /**
     * Prueba de escritura segura FFB (v0.4), única escritura permitida:
     * exige confirmación explícita en pantalla ([confirmedByUser]) y
     * conexión READY, abre el permiso acotado de [BleManager] solo
     * durante la secuencia y lo cierra siempre al terminar. Las
     * escrituras generales y de perfiles siguen bloqueadas: [write]
     * continúa exigiendo [writesAllowed], que este permiso no abre.
     */
    suspend fun runFfbWriteTest(confirmedByUser: Boolean): FfbWriteTest.Result {
        if (!confirmedByUser) {
            log("Prueba FFB rechazada: falta confirmación explícita en pantalla.")
            return FfbWriteTest.Result(
                FfbWriteTest.Outcome.ABORTED_NO_WRITE, null,
                "Prueba cancelada sin confirmación: no se ha escrito nada.",
            )
        }
        if (!isConnected()) {
            log("Prueba FFB rechazada: sin conexión READY (estado ${ble.state}).")
            return FfbWriteTest.Result(
                FfbWriteTest.Outcome.ABORTED_NO_WRITE, null,
                "Conecta tu R3 antes de la prueba: no se ha escrito nada.",
            )
        }
        if (!ble.beginScopedWritePermit()) {
            return FfbWriteTest.Result(
                FfbWriteTest.Outcome.ABORTED_NO_WRITE, null,
                "No se pudo abrir el permiso acotado: no se ha escrito nada.",
            )
        }
        try {
            return mutex.withLock {
                FfbWriteTest.run(
                    channel = object : FfbWriteTest.Channel {
                        override suspend fun readFfbRaw(): Int? =
                            readLocked(MozaCommands.BaseParameter.GAME_FFB_PERCENT)

                        override suspend fun writeFfbRaw(raw: Int): Boolean =
                            writeLocked(
                                MozaCommands.BaseParameter.GAME_FFB_PERCENT,
                                MozaCommands.writeFfbRaw(raw),
                                expectedWire = raw,
                                displayValue = raw,
                                parameterId = "ffb_prueba",
                            )
                    },
                    log = log,
                )
            }
        } finally {
            ble.endScopedWritePermit()
        }
    }

    /** Escritura con el [mutex] ya tomado; verifica por ack o relectura. */
    private suspend fun writeLocked(
        parameter: MozaCommands.BaseParameter,
        frame: ByteArray,
        expectedWire: Int,
        displayValue: Int,
        parameterId: String,
    ): Boolean {
        val (ack, sent) = exchange(
            frame = frame,
            requestGroup = MozaCommands.GROUP_WRITE,
            cmd = parameter.cmd,
            timeoutMs = ackTimeoutMs,
            isWrite = true,
        )
        if (!sent) {
            log("Escritura de «$parameterId» no llegó a enviarse.")
            return false
        }
        if (ack?.valueInt16() == expectedWire) {
            log("Escritura de «$parameterId»=$displayValue confirmada por ack espejo.")
            return true
        }
        // Sin ack garantizado: decide la lectura posterior (M3). Para el
        // ángulo PER_SIDE readLocked devuelve totales; se compara en cable.
        log("Sin ack válido de «$parameterId»; verificando por lectura…")
        val readBack = readLocked(parameter)
        val ok = readBack == expectedWire
        log(
            "Verificación de «$parameterId»: leído=$readBack, " +
                "destino=$displayValue -> ${if (ok) "OK" else "NO coincide"}."
        )
        return ok
    }

    /** Reenvío obligatorio desde `BleManager.Listener.onNotification`. */
    fun handleNotification(bytes: ByteArray) {
        val frames = synchronized(parser) { parser.feed(bytes) }
        for (frame in frames) {
            if (frame.isSpontaneous) continue // temperatura/estado: ignorar
            val current = synchronized(pendingLock) { pending } ?: continue
            val matches = MozaCodec.isResponseTo(
                frame,
                current.requestGroup,
                current.requestDevice,
                byteArrayOf(current.cmd.toByte()),
            )
            if (!matches) {
                log("Trama no emparejada ignorada: $frame")
                continue
            }
            synchronized(pendingLock) {
                if (pending === current) pending = null
            }
            if (current.continuation.isActive) current.continuation.resume(frame)
        }
    }

    /** Reenvío obligatorio desde `BleManager.Listener.onStateChanged`. */
    fun handleStateChanged(state: BleManager.State) {
        if (state == BleManager.State.READY) return
        // Desconexión/error a mitad: la petición en vuelo fracasa ya, sin
        // esperar al timeout, y el parser se resetea para la reconexión.
        val current = synchronized(pendingLock) {
            val c = pending
            pending = null
            c
        }
        synchronized(parser) { parser.reset() }
        if (current != null && current.continuation.isActive) {
            log("Petición en vuelo cancelada por estado BLE $state.")
            current.continuation.resume(null)
        }
    }

    /** Lectura con el [mutex] ya tomado (también verifica escrituras). */
    private suspend fun readLocked(parameter: MozaCommands.BaseParameter): Int? {
        val frame = MozaCommands.readBase(parameter)
        val (response, sent) = exchange(
            frame = frame,
            requestGroup = MozaCommands.GROUP_READ,
            cmd = parameter.cmd,
            timeoutMs = responseTimeoutMs,
            isWrite = false,
        )
        if (!sent) return null
        val wire = response?.valueInt16() ?: run {
            log("Sin respuesta válida leyendo «${parameter.displayNameEs}».")
            return null
        }
        return wire // crudo; la conversión a UI la hace read()
    }

    /**
     * Envía [frame] y espera su respuesta espejo. Devuelve la trama de
     * respuesta (o null por timeout/desconexión) y si la trama llegó a
     * enviarse; si no se envió, el llamante no debe dar nada por hecho.
     */
    private suspend fun exchange(
        frame: ByteArray,
        requestGroup: Int,
        cmd: Int,
        timeoutMs: Long,
        isWrite: Boolean,
        requestDevice: Int = MozaCommands.DEVICE_BASE,
        // Polling en vivo: no inundar el log de diagnóstico con cada TX.
        quiet: Boolean = false,
    ): Pair<MozaFrame?, Boolean> {
        var sent = false
        val response = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<MozaFrame?> { continuation ->
                val current = Pending(requestGroup, requestDevice, cmd, continuation)
                synchronized(pendingLock) { pending = current }
                continuation.invokeOnCancellation {
                    synchronized(pendingLock) {
                        if (pending === current) pending = null
                    }
                }
                val onDone: (Boolean, String) -> Unit = { success, detail ->
                    if (success) {
                        sent = true
                    } else if (continuation.isActive) {
                        log("Envío fallido (cmd $cmd): $detail")
                        synchronized(pendingLock) {
                            if (pending === current) pending = null
                        }
                        continuation.resume(null)
                    }
                }
                if (!quiet) {
                    log(
                        "TX ${if (isWrite) "escritura" else "lectura"} cmd=$cmd: " +
                            with(MozaCodec) { frame.toHex() }
                    )
                }
                if (isWrite) {
                    ble.enqueueWriteCommand(frame, onDone)
                } else {
                    ble.enqueueReadCommand(frame, onDone)
                }
            }
        }
        // Una respuesta espejo prueba que se envió, aunque el callback de
        // envío de la cola GATT aún no haya corrido (carrera entre hilos).
        return response to (sent || response != null)
    }

    private fun resolve(parameterId: String): MozaCommands.BaseParameter? {
        if (Blacklist.isBlacklisted(parameterId)) return null
        return PARAMETER_IDS[parameterId]
    }

    companion object {
        /**
         * Ids aceptados -> parámetro de lista blanca. Se aceptan los ids
         * del catálogo (`base_*`, ParameterCatalog), los del esquema de
         * perfiles/presets (camelCase) y el nombre del enum. Todo lo demás
         * (filtro, pedales, LED, main, dash, calibración...) no resuelve
         * y por tanto nunca genera trama.
         */
        private val PARAMETER_IDS: Map<String, MozaCommands.BaseParameter> = buildMap {
            fun alias(parameter: MozaCommands.BaseParameter, vararg ids: String) {
                put(parameter.name, parameter)
                ids.forEach { put(it, parameter) }
            }
            alias(
                MozaCommands.BaseParameter.STEERING_ANGLE_LIMIT,
                "base_angle_max", "steeringAngleDegreesTotal",
            )
            alias(
                MozaCommands.BaseParameter.GAME_STEERING_ANGLE,
                "base_angle_game", "gameSteeringAngleDegreesTotal",
            )
            alias(
                MozaCommands.BaseParameter.GAME_FFB_PERCENT,
                "base_ffb_force", "gameFfbPercent", "ffbPercent",
            )
            alias(
                MozaCommands.BaseParameter.MECHANICAL_INERTIA,
                "base_mechanical_inertia", "mechanicalInertia", "naturalInertia",
            )
            alias(
                MozaCommands.BaseParameter.MECHANICAL_DAMPER,
                "base_damping", "damperPercent", "mechanicalDamper",
            )
            alias(
                MozaCommands.BaseParameter.MECHANICAL_FRICTION,
                "base_friction", "frictionPercent", "mechanicalFriction",
            )
            alias(
                MozaCommands.BaseParameter.SPRING_CENTERING,
                "base_spring", "springPercent", "springCentering",
            )
            alias(
                MozaCommands.BaseParameter.MAX_SPEED,
                "base_max_speed", "maxSteeringSpeed", "maxSpeed",
            )
            alias(
                MozaCommands.BaseParameter.ROAD_SENSITIVITY,
                "base_road_sensitivity", "roadSensitivity",
            )
            alias(
                MozaCommands.BaseParameter.HANDS_OFF_PROTECTION,
                "base_hands_off_protection", "handsOffProtection", "safeDriving",
            )
            alias(MozaCommands.BaseParameter.EQ_BAND_1, "base_eq_band_1", "eqBand1")
            alias(MozaCommands.BaseParameter.EQ_BAND_2, "base_eq_band_2", "eqBand2")
            alias(MozaCommands.BaseParameter.EQ_BAND_3, "base_eq_band_3", "eqBand3")
            alias(MozaCommands.BaseParameter.EQ_BAND_4, "base_eq_band_4", "eqBand4")
            alias(MozaCommands.BaseParameter.EQ_BAND_5, "base_eq_band_5", "eqBand5")
            alias(MozaCommands.BaseParameter.EQ_BAND_6, "base_eq_band_6", "eqBand6")
            alias(
                MozaCommands.BaseParameter.MAX_TORQUE_PERCENT,
                "base_max_torque", "maximumTorquePercent", "maxTorquePercent",
            )
            alias(
                MozaCommands.BaseParameter.NATURAL_INERTIA,
                "base_natural_inertia", "steeringWheelInertia",
            )
            alias(
                MozaCommands.BaseParameter.INVERT_FFB,
                "base_invert_ffb", "invertFfb", "ffbReversed",
            )
            alias(
                MozaCommands.BaseParameter.SPEED_DAMPER,
                "base_speed_damping", "speedDependentDampingPercent", "speedDamper",
            )
            alias(
                MozaCommands.BaseParameter.SOFT_LIMIT_FORCE,
                "base_soft_limit_force", "softLimitForce",
            )
            alias(
                MozaCommands.BaseParameter.TEMPERATURE_STRATEGY,
                "base_temperature_strategy", "temperatureStrategy",
            )
            alias(
                MozaCommands.BaseParameter.SOFT_LIMIT_RIGIDITY,
                "base_soft_limit_stiffness", "softLimitStiffness", "softLimitRigidity",
            )
            alias(
                MozaCommands.BaseParameter.PROTECTION_MODE,
                "base_protection_mode", "protectionMode",
            )
        }
    }
}
