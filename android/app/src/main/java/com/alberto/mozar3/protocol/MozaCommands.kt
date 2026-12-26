package com.alberto.mozar3.protocol

/**
 * Lista blanca de comandos de la base Moza R3 (device 19).
 *
 * Seguridad (v1):
 * - Solo lectura por defecto: construir una trama no la envía; la capa BLE
 *   debe mantener las escrituras bloqueadas hasta validar la lectura básica.
 * - Solo existen constructores para grupo 40 (lectura) y grupo 41
 *   (escritura) de la base. No hay forma de construir tramas de filtro FFB,
 *   calibración, reset, firmware, modo BLE/trabajo ni dash (ver
 *   [ExcludedCommand]): esos comandos no tienen cmd confirmado o son
 *   peligrosos y quedan fuera de la v1.
 * - El ángulo se guarda siempre en grados totales y su escritura exige
 *   resolver [AngleSendMode]; con `PENDING` no se construye ninguna trama
 *   de escritura de ángulo.
 *
 * Formato: 7E | len(cmd+payload) | group | device | cmd… | payload |
 * checksum=(13+suma de bytes sin escapar) mod 256, duplicando cualquier
 * 0x7E posterior al delimitador inicial.
 */
object MozaCommands {

    const val DEVICE_BASE: Int = 19 // 0x13
    const val GROUP_READ: Int = 40 // 0x28
    const val GROUP_WRITE: Int = 41 // 0x29

    /** Respuesta esperada: grupo + 0x80 y device con nibbles intercambiados. */
    const val GROUP_READ_RESPONSE: Int = GROUP_READ + 0x80 // 0xA8
    const val GROUP_WRITE_RESPONSE: Int = GROUP_WRITE + 0x80 // 0xA9
    const val DEVICE_BASE_RESPONSE: Int = 0x31

    /**
     * Parámetros de base en lista blanca. [writeRange] es `null` cuando el
     * parámetro es de solo lectura en v1 (sin valor de preset claro, escala
     * en cable sin confirmar o semántica sin confirmar).
     */
    /** Escala UI->cable confirmada contra la app oficial (v0.5). */
    enum class Scale { ANGLE_PER_SIDE, TIMES_10, TIMES_1, READ_ONLY }

    enum class BaseParameter(
        val cmd: Int,
        /** Rango escribible en CRUDO de cable; null = solo lectura. */
        val writeRange: IntRange?,
        val displayNameEs: String,
        val scale: Scale = Scale.TIMES_1,
    ) {
        // Ángulo: escritura solo vía writeAngleDegreesTotal(), nunca genérica.
        STEERING_ANGLE_LIMIT(1, null, "Ángulo límite de giro", Scale.ANGLE_PER_SIDE),
        // Escala ×10 confirmada contra la oficial (700=70 %): writeRange
        // null hasta que la vía de escritura convierta UI→cable; en v0.3
        // la escritura sigue bloqueada y solo se lee.
        GAME_FFB_PERCENT(2, 0..1000, "Fuerza FFB del juego", Scale.TIMES_10),
        MECHANICAL_INERTIA(4, 0..5000, "Inercia natural", Scale.TIMES_10), // cmd4 ×10: 3000 crudo = 300 oficial
        MECHANICAL_DAMPER(7, 0..1000, "Amortiguación natural", Scale.TIMES_10), // ×10: 200=20
        MECHANICAL_FRICTION(8, 0..1000, "Fricción natural", Scale.TIMES_10), // ×10: 150=15
        SPRING_CENTERING(9, null, "Muelle / centrado", Scale.READ_ONLY),
        MAX_SPEED(10, 100..2000, "Velocidad máxima", Scale.TIMES_10), // ×10: 200=20 %, oficial 10–200 %
        ROAD_SENSITIVITY(12, null, "Filtro FFB probable (cmd12)", Scale.READ_ONLY), // crudo 46 = preset; RoadSens oficial 9 no cuadra
        HANDS_OFF_PROTECTION(13, 0..1, "Protección manos fuera"),
        EQ_BAND_1(14, 0..260, "Ecualizador banda 1"),
        EQ_BAND_2(15, 0..260, "Ecualizador banda 2"),
        EQ_BAND_3(16, 0..260, "Ecualizador banda 3"),
        EQ_BAND_4(17, 0..260, "Ecualizador banda 4"),
        MAX_TORQUE_PERCENT(18, 50..100, "Par máximo"), // ×1, oficial 50–100 %
        NATURAL_INERTIA(19, 0..500, "Inercia (cmd19)", Scale.TIMES_1), // ×1: 100 = Steering Wheel Inertia oficial
        EQ_BAND_5(20, 0..260, "Ecualizador banda 5"),
        GAME_STEERING_ANGLE(23, null, "Ángulo del juego", Scale.ANGLE_PER_SIDE), // como STEERING_ANGLE_LIMIT
        INVERT_FFB(24, 0..1, "Invertir FFB"),
        SPEED_DAMPER(25, null, "Amortiguación por velocidad", Scale.READ_ONLY),
        SOFT_LIMIT_FORCE(27, null, "Fuerza límite suave", Scale.READ_ONLY), // rango en conflicto: solo lectura
        TEMPERATURE_STRATEGY(30, null, "Estrategia de temperatura", Scale.READ_ONLY), // no tocar en v1
        SOFT_LIMIT_RIGIDITY(31, null, "Rigidez límite suave", Scale.READ_ONLY),
        EQ_BAND_6(44, 0..260, "Ecualizador banda 6"),
        PROTECTION_MODE(45, null, "Modo protección", Scale.READ_ONLY), // semántica sin confirmar
        ;

        val isAngle: Boolean
            get() = this == STEERING_ANGLE_LIMIT || this == GAME_STEERING_ANGLE

        /** Escribible por la vía genérica (el ángulo tiene vía propia). */
        val isGenericallyWritable: Boolean
            get() = writeRange != null && !isAngle
    }

    /** Semántica del valor de ángulo en cable; `PENDING` bloquea escribir. */
    enum class AngleSendMode(val wireName: String) {
        PENDING("pending"),
        PER_SIDE("per_side"),
        TOTAL("total"),
        ;

        companion object {
            fun fromWireName(name: String?): AngleSendMode =
                values().firstOrNull { it.wireName == name } ?: PENDING
        }
    }

    /**
     * Comandos deliberadamente excluidos: no existe constructor de trama
     * para ellos. Se enumeran solo para mostrar «no disponible» / derivar
     * a la app oficial, nunca para construir bytes.
     */
    enum class ExcludedCommand(val displayNameEs: String, val reasonEs: String) {
        FFB_FILTER("Filtro FFB", "Probable cmd12 (crudo 46 = preset); solo lectura, no se escribe."),
        BASE_CALIBRATION("Calibración de base", "Fuera de v1; usar la app oficial."),
        RESET("Reset de parámetros / MCU", "Fuera de v1; usar la app oficial."),
        FIRMWARE_OTA("Firmware / OTA / activación", "Fuera de v1; el servicio FF10 no se usa."),
        BLE_MODE("Modo BLE / modo trabajo / USB", "Puede cortar el canal; no tocar."),
        DASH("Dash externo (device 20, grupos 50/51)", "No es el aro ESX; no aplica a este equipo."),
        DISABLE_FFB("Desactivar FFB [254]", "Sin trama en v1 para evitar uso accidental."),
        MAIN_SYSTEM("Main/sistema (device 18)", "Payloads sin confirmar; fuera de la lista blanca de base."),
        PEDALS("Pedales (device 25)", "Escritura fuera de esta lista; solo salida en vivo grupo 37 en PedalLive."),
        TEMPERATURE_STATE("Estado/temperaturas (grupo 43)", "Formato de petición sin confirmar."),
    }

    /** Trama de lectura (grupo 40) de un parámetro de base. */
    fun readBase(parameter: BaseParameter): ByteArray =
        encode(GROUP_READ, DEVICE_BASE, intArrayOf(parameter.cmd), byteArrayOf(0x00, 0x01))

    /** Cmds candidatos SOLO LECTURA (debe coincidir con CandidateReads.CMDS). */
    val CANDIDATE_READ_CMDS: Set<Int> = setOf(3, 5, 6, 11, 21, 22, 26, 28, 29, 32, 33)

    /** Lectura (grupo 40) de un cmd candidato; no existe escritura de candidatos. */
    fun readBaseCandidate(cmd: Int): ByteArray {
        require(cmd in CANDIDATE_READ_CMDS) { "cmd $cmd fuera de la lista de candidatos" }
        return encode(GROUP_READ, DEVICE_BASE, intArrayOf(cmd), byteArrayOf(0x00, 0x01))
    }

    /** UI -> crudo según escala confirmada; null si no escribible o no exacto. */
    fun uiToRaw(parameter: BaseParameter, uiValue: Int): Int? = when (parameter.scale) {
        Scale.ANGLE_PER_SIDE -> if (uiValue % 2 == 0) uiValue / 2 else null
        Scale.TIMES_10 -> uiValue * 10
        Scale.TIMES_1 -> uiValue
        Scale.READ_ONLY -> null
    }

    /** Crudo -> UI (ángulo en totales; x10 con división entera). */
    fun rawToUi(parameter: BaseParameter, raw: Int): Int = when (parameter.scale) {
        Scale.ANGLE_PER_SIDE -> raw * 2
        Scale.TIMES_10 -> raw / 10
        Scale.TIMES_1, Scale.READ_ONLY -> raw
    }

    /** Escritura en crudo acotada a la lista blanca y su rango crudo. */
    fun writeBaseRaw(parameter: BaseParameter, raw: Int): ByteArray {
        require(!parameter.isAngle) { "${parameter.displayNameEs}: usa writeAngleDegreesTotal()" }
        val range = parameter.writeRange
            ?: throw IllegalArgumentException(
                "${parameter.displayNameEs} es de solo lectura; no se construye escritura"
            )
        require(raw in range) { "${parameter.displayNameEs} crudo fuera de rango $range: $raw" }
        return encode(GROUP_WRITE, DEVICE_BASE, intArrayOf(parameter.cmd), int16Be(raw))
    }

    /**
     * Lectura provisional de un punto de la curva FFB [34, 1..9].
     * Provisional: validar con captura antes de darla por buena.
     * No existe escritura de curva en v1.
     */
    fun readFfbCurvePointProvisional(point: Int): ByteArray {
        require(point in 1..9) { "Punto de curva FFB fuera de 1..9: $point" }
        return encode(GROUP_READ, DEVICE_BASE, intArrayOf(34, point), byteArrayOf(0x00, 0x01))
    }

    /**
     * Trama de escritura (grupo 41) de un parámetro escribible, validando
     * el rango conocido. Rechaza parámetros de solo lectura y el ángulo
     * (que exige [writeAngleDegreesTotal]).
     *
     * La capa BLE sigue siendo responsable de: lectura previa, copia del
     * valor anterior, confirmación en cambios grandes, relectura tras
     * escribir y restauración si difiere.
     */
    fun writeBase(parameter: BaseParameter, value: Int): ByteArray {
        require(!parameter.isAngle) {
            "${parameter.displayNameEs}: usa writeAngleDegreesTotal() con angle_send_mode resuelto"
        }
        val range = parameter.writeRange
            ?: throw IllegalArgumentException(
                "${parameter.displayNameEs} es de solo lectura en v1; no se construye escritura"
            )
        require(value in range) {
            "${parameter.displayNameEs} fuera de rango $range: $value"
        }
        return encode(GROUP_WRITE, DEVICE_BASE, intArrayOf(parameter.cmd), int16Be(value))
    }

    /** FFB en cable: crudo ×10 del porcentaje oficial (700 = 70 %). */
    fun ffbPercentToRaw(percent: Int): Int {
        require(percent in 0..100) { "FFB fuera de 0..100 %: $percent" }
        return percent * 10
    }

    fun ffbRawToPercent(raw: Int): Int {
        require(raw in 0..1000) { "FFB crudo fuera de 0..1000: $raw" }
        return raw / 10
    }

    /**
     * Única escritura FFB construible: grupo 41, device 19, cmd 2, valor
     * crudo ×10. Solo la usa la prueba reversible de Diagnóstico; la vía
     * genérica sigue rechazando GAME_FFB_PERCENT (writeRange null).
     */
    fun writeFfbRaw(raw: Int): ByteArray {
        require(raw in 0..1000) { "FFB crudo fuera de 0..1000: $raw" }
        return encode(
            GROUP_WRITE, DEVICE_BASE,
            intArrayOf(BaseParameter.GAME_FFB_PERCENT.cmd), int16Be(raw),
        )
    }

    fun writeFfbPercent(percent: Int): ByteArray = writeFfbRaw(ffbPercentToRaw(percent))

    /**
     * Escritura de ángulo a partir de grados **totales** guardados.
     *
     * Con [AngleSendMode.PENDING] (estado actual) lanza y no construye
     * trama: la conversión total/por lado se decide solo tras la lectura
     * comparada con la app oficial. No hay fórmula `total/2` fija.
     */
    fun writeAngleDegreesTotal(
        parameter: BaseParameter,
        degreesTotal: Int,
        angleSendMode: AngleSendMode,
    ): ByteArray {
        require(parameter.isAngle) { "${parameter.displayNameEs} no es un parámetro de ángulo" }
        require(degreesTotal in MIN_DEGREES_TOTAL..MAX_DEGREES_TOTAL) {
            "Ángulo total fuera de $MIN_DEGREES_TOTAL..$MAX_DEGREES_TOTAL: $degreesTotal"
        }
        val wireValue = when (angleSendMode) {
            AngleSendMode.PENDING -> throw IllegalStateException(
                "angle_send_mode=pending: no escribir ángulo hasta validar la semántica en cable"
            )
            AngleSendMode.TOTAL -> degreesTotal
            AngleSendMode.PER_SIDE -> {
                require(degreesTotal % 2 == 0) {
                    "Ángulo total impar ($degreesTotal) no convertible a grados por lado"
                }
                degreesTotal / 2
            }
        }
        return encode(GROUP_WRITE, DEVICE_BASE, intArrayOf(parameter.cmd), int16Be(wireValue))
    }

    // Presets R3: 90..720 por lado en JSON => 180..1440 totales como cota
    // de construcción; el aplicado seguro (900) lo decide la capa de perfiles.
    const val MIN_DEGREES_TOTAL: Int = 180
    const val MAX_DEGREES_TOTAL: Int = 1440

    private fun int16Be(value: Int): ByteArray =
        byteArrayOf(((value shr 8) and 0xFF).toByte(), (value and 0xFF).toByte())

    private fun encode(group: Int, device: Int, cmd: IntArray, payload: ByteArray): ByteArray {
        val raw = ByteArray(4 + cmd.size + payload.size + 1)
        raw[0] = 0x7E
        raw[1] = (cmd.size + payload.size).toByte()
        raw[2] = group.toByte()
        raw[3] = device.toByte()
        cmd.forEachIndexed { i, c -> raw[4 + i] = c.toByte() }
        payload.copyInto(raw, 4 + cmd.size)
        val checksum = (13 + raw.dropLast(1).sumOf { it.toInt() and 0xFF }) % 256
        raw[raw.lastIndex] = checksum.toByte()
        // Escape: duplicar cualquier 0x7E posterior al delimitador inicial.
        val out = ArrayList<Byte>(raw.size + 2)
        out.add(raw[0])
        for (i in 1 until raw.size) {
            out.add(raw[i])
            if (raw[i] == 0x7E.toByte()) out.add(raw[i])
        }
        return out.toByteArray()
    }
}
