package com.alberto.mozar3.protocol

/**
 * Códec puro de tramas BLE Moza (sin dependencias, sin Android).
 *
 * Formato sin escapar:
 *   7E | len | group | device | cmd... | payload... | checksum
 *   len      = len(cmd) + len(payload)
 *   checksum = (13 + suma de todos los bytes anteriores sin escapar) mod 256
 *
 * En cable, el primer 7E es el delimitador y cualquier 7E posterior se
 * duplica (escape), incluido el checksum si vale 7E.
 *
 * Especificación y vectores: research-20/wave2-parser-spec.md.
 * Este códec no envía nada a hardware; solo codifica/decodifica bytes.
 */
object MozaCodec {

    const val DELIMITER: Int = 0x7E
    const val CHECKSUM_SEED: Int = 13

    /** Tope defensivo de `len` (las tramas de parámetros miden 8-15 B). */
    const val MAX_LEN: Int = 250

    // Grupos/dispositivos conocidos (base R3).
    const val GROUP_BASE_READ: Int = 0x28 // 40
    const val GROUP_BASE_WRITE: Int = 0x29 // 41
    const val DEVICE_BASE: Int = 0x13 // 19

    /** Tramas espontáneas observadas (probable temperatura/estado): ignorar. */
    const val GROUP_SPONTANEOUS: Int = 0x0E
    const val DEVICE_SPONTANEOUS: Int = 0x21

    /** Checksum sobre los [length] primeros bytes de [bytes] sin escapar. */
    fun checksum(bytes: ByteArray, length: Int = bytes.size): Int {
        var sum = CHECKSUM_SEED
        for (i in 0 until length) sum += bytes[i].toInt() and 0xFF
        return sum and 0xFF
    }

    /**
     * Codifica una trama lista para el cable (con escape de 7E).
     * [cmd] y [payload] se concatenan; su longitud total es el campo `len`.
     */
    fun encode(group: Int, device: Int, cmd: ByteArray, payload: ByteArray = ByteArray(0)): ByteArray {
        require(group in 0..0xFF) { "group fuera de rango: $group" }
        require(device in 0..0xFF) { "device fuera de rango: $device" }
        val len = cmd.size + payload.size
        require(len in 1..MAX_LEN) { "len fuera de rango: $len" }

        val raw = ByteArray(len + 5)
        raw[0] = DELIMITER.toByte()
        raw[1] = len.toByte()
        raw[2] = group.toByte()
        raw[3] = device.toByte()
        cmd.copyInto(raw, destinationOffset = 4)
        payload.copyInto(raw, destinationOffset = 4 + cmd.size)
        raw[raw.size - 1] = checksum(raw, raw.size - 1).toByte()
        return escape(raw)
    }

    /** Atajo: comando de 1 byte con valor int16 big-endian (escritura base típica). */
    fun encodeInt16(group: Int, device: Int, cmd: Int, value: Int): ByteArray {
        require(cmd in 0..0xFF) { "cmd fuera de rango: $cmd" }
        require(value in -0x8000..0x7FFF) { "valor int16 fuera de rango: $value" }
        val payload = byteArrayOf(((value shr 8) and 0xFF).toByte(), (value and 0xFF).toByte())
        return encode(group, device, byteArrayOf(cmd.toByte()), payload)
    }

    /** Atajo: lectura base típica (payload 00 01). Ej.: ángulo límite cmd 1. */
    fun encodeBaseRead(cmd: Int): ByteArray {
        require(cmd in 0..0xFF) { "cmd fuera de rango: $cmd" }
        return encode(GROUP_BASE_READ, DEVICE_BASE, byteArrayOf(cmd.toByte()), byteArrayOf(0, 1))
    }

    /** Duplica todo 7E posterior al delimitador inicial. */
    fun escape(raw: ByteArray): ByteArray {
        if (raw.isEmpty()) return raw
        val out = ArrayList<Byte>(raw.size + 4)
        out.add(raw[0])
        for (i in 1 until raw.size) {
            out.add(raw[i])
            if ((raw[i].toInt() and 0xFF) == DELIMITER) out.add(DELIMITER.toByte())
        }
        return ByteArray(out.size) { out[it] }
    }

    /** Intercambia los nibbles de un byte (device respuesta: 0x13 -> 0x31). */
    fun swapNibbles(value: Int): Int {
        val v = value and 0xFF
        return ((v shl 4) or (v shr 4)) and 0xFF
    }

    /**
     * ¿Es [frame] la respuesta espejo de una petición con ese group/device/cmd?
     * group_resp = group_req + 0x80, device_resp = nibbles intercambiados,
     * y el cuerpo debe empezar por el cmd de la petición.
     */
    fun isResponseTo(frame: MozaFrame, requestGroup: Int, requestDevice: Int, requestCmd: ByteArray): Boolean {
        if (frame.group != ((requestGroup + 0x80) and 0xFF)) return false
        if (frame.device != swapNibbles(requestDevice)) return false
        if (frame.body.size < requestCmd.size) return false
        for (i in requestCmd.indices) if (frame.body[i] != requestCmd[i]) return false
        return true
    }

    /** Trama espontánea conocida (0x0E/0x21): registrar e ignorar, nunca es respuesta. */
    fun isSpontaneous(frame: MozaFrame): Boolean =
        frame.group == GROUP_SPONTANEOUS && frame.device == DEVICE_SPONTANEOUS

    /** Lee un int16 big-endian con signo en [offset] de [bytes]. */
    fun int16Be(bytes: ByteArray, offset: Int = 0): Int {
        require(offset >= 0 && offset + 1 < bytes.size) { "offset int16 inválido: $offset" }
        val v = ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
        return if (v >= 0x8000) v - 0x10000 else v
    }

    fun ByteArray.toHex(): String = joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
}

/**
 * Trama decodificada y validada (checksum correcto).
 * [body] = cmd + payload (campo `len` bytes). [raw] = trama sin escapar completa.
 */
class MozaFrame(
    val group: Int,
    val device: Int,
    val body: ByteArray,
    val raw: ByteArray,
) {
    /** Primer byte de comando, o -1 si el cuerpo estuviera vacío (no debería). */
    val cmd: Int get() = if (body.isEmpty()) -1 else body[0].toInt() and 0xFF

    /** Payload tras un cmd de [cmdLength] bytes. */
    fun payload(cmdLength: Int = 1): ByteArray =
        if (body.size <= cmdLength) ByteArray(0) else body.copyOfRange(cmdLength, body.size)

    /** Valor int16 BE tras un cmd de [cmdLength] bytes, o null si no cabe. */
    fun valueInt16(cmdLength: Int = 1): Int? =
        if (body.size >= cmdLength + 2) MozaCodec.int16Be(body, cmdLength) else null

    val isSpontaneous: Boolean get() = MozaCodec.isSpontaneous(this)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MozaFrame) return false
        return group == other.group && device == other.device &&
            body.contentEquals(other.body) && raw.contentEquals(other.raw)
    }

    override fun hashCode(): Int {
        var result = group
        result = 31 * result + device
        result = 31 * result + body.contentHashCode()
        result = 31 * result + raw.contentHashCode()
        return result
    }

    override fun toString(): String =
        "MozaFrame(group=0x%02X, device=0x%02X, body=%s)".format(
            group, device, body.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
        )
}

/**
 * Parser receptor streaming, tolerante a fragmentación entre notificaciones
 * BLE (incluido un par escapado partido), varias tramas por notificación,
 * basura inicial y resincronización byte a byte ante checksum malo, `len`
 * inválida o 7E solitario interior.
 *
 * No es thread-safe: alimentar siempre desde la misma cola (la cola GATT
 * serializada de la capa BLE).
 */
class MozaParser {

    /** Buffer de bytes en cable sin procesar (valores 0-255). */
    private val buffer = ArrayList<Int>()

    /** Bytes en cable retenidos a la espera de más datos. */
    val bufferedBytes: Int get() = buffer.size

    fun reset() = buffer.clear()

    /**
     * Alimenta bytes tal como llegan por NOTIFY y devuelve las tramas
     * completas y válidas, en orden. Las incompletas quedan retenidas.
     */
    fun feed(bytes: ByteArray): List<MozaFrame> {
        for (b in bytes) buffer.add(b.toInt() and 0xFF)
        val frames = ArrayList<MozaFrame>()
        while (true) {
            when (val step = tryParse()) {
                is Step.Frame -> frames.add(step.frame)
                Step.Resync -> Unit // ya se descartó un byte; reintentar
                Step.NeedMore -> return frames
            }
        }
    }

    private sealed interface Step {
        class Frame(val frame: MozaFrame) : Step
        object Resync : Step
        object NeedMore : Step
    }

    private fun tryParse(): Step {
        // 1. Buscar delimitador; descartar basura previa.
        val start = buffer.indexOf(MozaCodec.DELIMITER)
        if (start < 0) {
            buffer.clear()
            return Step.NeedMore
        }
        if (start > 0) buffer.subList(0, start).clear()
        // Tope defensivo: una trama válida en cable mide como mucho
        // 1 + 2*(MAX_LEN+4) bytes; más que eso es basura acumulada.
        if (buffer.size > 2 * (MozaCodec.MAX_LEN + 5)) {
            buffer.removeAt(0)
            return Step.Resync
        }

        // 2. Desescapar sobre la marcha hasta completar len+5 bytes.
        val raw = ArrayList<Int>()
        raw.add(MozaCodec.DELIMITER)
        var i = 1 // índice en buffer (cable)
        while (i < buffer.size) {
            val b = buffer[i]
            if (b == MozaCodec.DELIMITER) {
                if (i + 1 >= buffer.size) {
                    // Posible mitad de un par escapado partido: esperar.
                    return Step.NeedMore
                }
                if (buffer[i + 1] != MozaCodec.DELIMITER) {
                    // 7E solitario interior = corrupción/truncada: resincronizar
                    // descartando solo el delimitador inicial.
                    buffer.removeAt(0)
                    return Step.Resync
                }
                raw.add(MozaCodec.DELIMITER)
                i += 2
            } else {
                raw.add(b)
                i += 1
            }

            if (raw.size >= 2) {
                val len = raw[1]
                if (len == 0 || len > MozaCodec.MAX_LEN) {
                    buffer.removeAt(0)
                    return Step.Resync
                }
                if (raw.size == len + 5) {
                    val rawBytes = ByteArray(raw.size) { raw[it].toByte() }
                    val expected = MozaCodec.checksum(rawBytes, rawBytes.size - 1)
                    val actual = raw[raw.size - 1]
                    if (expected != actual) {
                        // Checksum malo: descartar solo el delimitador y
                        // volver a buscar (puede haber una trama real dentro).
                        buffer.removeAt(0)
                        return Step.Resync
                    }
                    buffer.subList(0, i).clear()
                    val body = rawBytes.copyOfRange(4, 4 + len)
                    return Step.Frame(
                        MozaFrame(group = raw[2], device = raw[3], body = body, raw = rawBytes)
                    )
                }
            }
        }
        // Buffer agotado sin completar la trama: esperar más datos.
        return Step.NeedMore
    }
}
