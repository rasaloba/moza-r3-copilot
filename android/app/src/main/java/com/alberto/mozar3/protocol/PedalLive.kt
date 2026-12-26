package com.alberto.mozar3.protocol

/**
 * Salida en vivo de pedales: SOLO LECTURA (B6-3).
 *
 * Confirmado en docs del proyecto (`apk-pedals-wheel.md` §1,
 * `apk-analysis.md`, `research-20/07`): pedales = device 25, salida en
 * vivo = grupo 37, cmd [1] acelerador, [2] freno, [3] embrague, en %.
 * Es el grupo seguro: leerlo no escribe rangos (35/36), curvas ni
 * calibración (38), y aquí NO existe constructor de escritura de pedales.
 *
 * Lo que los docs NO confirman: el payload exacto de petición ni la
 * escala del valor en la respuesta. Se aplica la convención ya validada
 * en la base (lectura = mismo cmd con payload int16 `00 01`; respuesta
 * espejo grupo+0x80 = 0xA5, device con nibbles intercambiados
 * 0x19 -> 0x91) y la decodificación es defensiva: se expone siempre el
 * crudo (hex + int16/float interpretado) para diagnóstico, y el % solo
 * se calcula con escalas plausibles conocidas. Si el hardware responde
 * con otra escala, las barras pueden no cuadrar pero el crudo en
 * pantalla permite cerrarla sin adivinar ni escribir nada.
 */
object PedalLive {

    const val DEVICE_PEDALS: Int = 25 // 0x19
    const val GROUP_LIVE: Int = 37 // 0x25, solo lectura
    const val GROUP_LIVE_RESPONSE: Int = GROUP_LIVE + 0x80 // 0xA5
    const val DEVICE_PEDALS_RESPONSE: Int = 0x91 // nibbles de 0x19

    /** Canal de salida en vivo; el SR-P Lite trae acelerador y freno. */
    enum class Channel(val cmd: Int, val displayNameEs: String) {
        THROTTLE(1, "Acelerador"),
        BRAKE(2, "Freno"),
        CLUTCH(3, "Embrague"),
    }

    /**
     * Lectura decodificada de un canal. [percent] null = respondió pero
     * con un formato/escala que no se sabe convertir a % (no inventar);
     * [rawHex] y [rawDetailEs] quedan para diagnóstico en pantalla/log.
     */
    data class Reading(
        val channel: Channel,
        val percent: Float?,
        val rawHex: String,
        val rawDetailEs: String,
    )

    /** Trama de lectura grupo 37 (payload `00 01`, como la base). */
    fun readFrame(channel: Channel): ByteArray = MozaCodec.encode(
        GROUP_LIVE,
        DEVICE_PEDALS,
        byteArrayOf(channel.cmd.toByte()),
        byteArrayOf(0x00, 0x01),
    )

    /** ¿Es [frame] la respuesta espejo esperada para [channel]? */
    fun isResponse(frame: MozaFrame, channel: Channel): Boolean =
        MozaCodec.isResponseTo(
            frame,
            GROUP_LIVE,
            DEVICE_PEDALS,
            byteArrayOf(channel.cmd.toByte()),
        )

    /**
     * Decodifica la respuesta de [channel]; null si no es su espejo.
     *
     * Escalas aceptadas (provisionales, ver cabecera):
     * - payload 2 B int16 BE: 0..100 = % directo; 101..1000 = % x10
     *   (misma escala x10 confirmada en parámetros % de la base).
     * - payload 4 B float32 BE: 0..1 = fracción; >1..100 = % directo
     *   (las curvas de pedal ya viajan como float32 según los docs).
     * - payload 1 B: 0..100 = % directo; 101..255 = escala 0..255.
     * Fuera de eso (negativos, >1000, tamaños raros): % null y crudo.
     */
    fun decode(frame: MozaFrame, channel: Channel): Reading? {
        if (!isResponse(frame, channel)) return null
        val payload = frame.payload(cmdLength = 1)
        val rawHex = with(MozaCodec) { frame.raw.toHex() }
        val (percent, detail) = when (payload.size) {
            1 -> {
                val v = payload[0].toInt() and 0xFF
                val pct = if (v <= 100) v.toFloat() else v * 100f / 255f
                pct to "uint8=$v"
            }
            2 -> {
                val v = MozaCodec.int16Be(payload)
                val pct = when {
                    v in 0..100 -> v.toFloat()
                    v in 101..1000 -> v / 10f
                    else -> null
                }
                pct to "int16=$v"
            }
            4 -> {
                val bits = payload.fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xFF) }
                val v = Float.fromBits(bits)
                val pct = when {
                    v.isNaN() || v.isInfinite() -> null
                    v in 0f..1f -> v * 100f
                    v > 1f && v <= 100f -> v
                    else -> null
                }
                pct to "float32=$v"
            }
            else -> null to "payload de ${payload.size} B sin formato conocido"
        }
        return Reading(
            channel = channel,
            percent = percent?.coerceIn(0f, 100f),
            rawHex = rawHex,
            rawDetailEs = detail,
        )
    }
}
