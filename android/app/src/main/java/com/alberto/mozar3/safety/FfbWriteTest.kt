package com.alberto.mozar3.safety

/**
 * Primera escritura reversible acotada (v0.4): SOLO FFB del juego.
 *
 * Secuencia fija, sin parámetros libres:
 * 1. Leer FFB crudo (×10 del % oficial). Sin lectura, no se escribe nada.
 * 2. Escribir original + 10 crudo (= +1 %).
 * 3. Leer y verificar el valor nuevo.
 * 4. Restaurar el valor original exacto.
 * 5. Leer y verificar la restauración.
 *
 * Si cualquier paso tras la primera escritura falla, se intenta restaurar
 * el original (hasta [MAX_RESTORE_ATTEMPTS] intentos de escribir+leer) y
 * se para. Nunca se sigue con otro parámetro ni se reintenta la subida.
 */
object FfbWriteTest {

    const val STEP_RAW: Int = 10 // +1 % en escala ×10
    const val MAX_RAW: Int = 1000 // 100 %
    const val MAX_RESTORE_ATTEMPTS: Int = 2

    /** Canal mínimo: en producción lo implementa BleParameterTransport. */
    interface Channel {
        /** FFB crudo actual, o null si no responde. */
        suspend fun readFfbRaw(): Int?

        /** Envía la escritura FFB cruda; true si se envió/confirmó. */
        suspend fun writeFfbRaw(raw: Int): Boolean
    }

    enum class Outcome {
        /** Subió +1 %, verificó, restauró y verificó. */
        SUCCESS_RESTORED,

        /** No se escribió nada (sin lectura inicial o FFB ya al 100 %). */
        ABORTED_NO_WRITE,

        /** Falló un paso, pero el original quedó restaurado y verificado. */
        FAILED_RESTORED,

        /** Falló y no se pudo verificar la restauración: revisar en la oficial. */
        FAILED_NOT_RESTORED,
    }

    data class Result(
        val outcome: Outcome,
        val originalRaw: Int?,
        val messageEs: String,
    )

    fun targetRaw(originalRaw: Int): Int? =
        if (originalRaw in 0..(MAX_RAW - STEP_RAW)) originalRaw + STEP_RAW else null

    suspend fun run(channel: Channel, log: (String) -> Unit = {}): Result {
        log("Prueba de escritura FFB: leyendo valor actual…")
        val original = channel.readFfbRaw()
        if (original == null) {
            log("Prueba FFB abortada: sin lectura inicial, no se escribe nada.")
            return Result(
                Outcome.ABORTED_NO_WRITE, null,
                "Sin lectura inicial del FFB: no se ha escrito nada.",
            )
        }
        log("FFB actual: $original crudo (${original / 10} %).")
        val target = targetRaw(original)
        if (target == null) {
            log("Prueba FFB abortada: FFB en $original crudo, sin margen para +1 %.")
            return Result(
                Outcome.ABORTED_NO_WRITE, original,
                "FFB ya al máximo ($original crudo): no se ha escrito nada.",
            )
        }

        log("Escribiendo FFB $target crudo (${target / 10} %, +1 %)…")
        val written = channel.writeFfbRaw(target)
        if (!written) {
            log("Escritura FFB no confirmada; intentando restaurar $original crudo…")
            return restore(channel, original, log, "la escritura no se confirmó")
        }
        val readBack = channel.readFfbRaw()
        log("Verificación tras escribir: leído=$readBack crudo, esperado=$target.")
        if (readBack != target) {
            return restore(
                channel, original, log,
                "la lectura tras escribir no coincide ($readBack ≠ $target)",
            )
        }

        log("Restaurando FFB original $original crudo (${original / 10} %)…")
        val restored = restoreAttempts(channel, original, log)
        return if (restored) {
            log("Prueba FFB completada: +1 % verificado y original restaurado.")
            Result(
                Outcome.SUCCESS_RESTORED, original,
                "Prueba correcta: FFB subió a ${target / 10} % y volvió a " +
                    "${original / 10} % verificado.",
            )
        } else {
            Result(
                Outcome.FAILED_NOT_RESTORED, original,
                "No se pudo verificar la restauración a ${original / 10} %. " +
                    "Revisa el FFB en la app oficial antes de jugar.",
            )
        }
    }

    private suspend fun restore(
        channel: Channel,
        original: Int,
        log: (String) -> Unit,
        reasonEs: String,
    ): Result {
        val restored = restoreAttempts(channel, original, log)
        return if (restored) {
            log("Original restaurado y verificado tras el fallo. Prueba detenida.")
            Result(
                Outcome.FAILED_RESTORED, original,
                "La prueba se detuvo porque $reasonEs; el FFB original " +
                    "(${original / 10} %) quedó restaurado y verificado.",
            )
        } else {
            Result(
                Outcome.FAILED_NOT_RESTORED, original,
                "La prueba se detuvo porque $reasonEs y no se pudo verificar " +
                    "la restauración a ${original / 10} %. Revisa el FFB en " +
                    "la app oficial antes de jugar.",
            )
        }
    }

    /** Escribir original + leer, hasta [MAX_RESTORE_ATTEMPTS] veces. */
    private suspend fun restoreAttempts(
        channel: Channel,
        original: Int,
        log: (String) -> Unit,
    ): Boolean {
        repeat(MAX_RESTORE_ATTEMPTS) { attempt ->
            val written = channel.writeFfbRaw(original)
            val readBack = if (written) channel.readFfbRaw() else null
            log(
                "Restauración intento ${attempt + 1}: escrito=$written, " +
                    "leído=$readBack crudo, esperado=$original."
            )
            if (written && readBack == original) return true
        }
        return false
    }
}
