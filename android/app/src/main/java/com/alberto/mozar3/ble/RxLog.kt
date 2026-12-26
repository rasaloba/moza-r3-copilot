package com.alberto.mozar3.ble

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/**
 * Log general de notificaciones RX BLE (B6-5), separado del registro
 * principal de la sesión para no inundarlo con el polling de pedales.
 *
 * Registra TODA notificación que llega al listener de [BleManager]
 * (también las espontáneas y las de otra característica, si alguna
 * llegara), antes de que el transporte la empareje o la ignore. Así,
 * las respuestas del polling de pedales grupo 37 (B6-3) quedan en
 * crudo aunque el transporte las consuma o no sepa convertirlas a %.
 *
 * Saneado por construcción: una línea solo lleva hora local, UUID
 * corto de la característica y el hex crudo de los bytes. Nunca se
 * acepta ni se guarda nombre de dispositivo, dirección Bluetooth
 * (MAC) ni número de serie: la API ni siquiera los recibe. El UUID
 * completo tampoco sale nunca (ver [shortUuid]).
 *
 * Buffer acotado: como máximo [capacity] líneas (500 por defecto);
 * al llenarse se descartan las más antiguas y se cuenta cuántas.
 * Se puede pausar (las notificaciones en pausa no se guardan, pero
 * se cuentan como omitidas) y limpiar. Todo el estado está
 * sincronizado: las notificaciones llegan en un hilo de la pila
 * Bluetooth y la UI lee desde el hilo principal.
 *
 * Esto es solo registro: no envía nada, no habilita NOTIFY en
 * ninguna característica nueva y no toca calibración ni pedales.
 */
class RxLogBuffer(
    val capacity: Int = DEFAULT_CAPACITY,
) {
    init {
        require(capacity > 0) { "capacity debe ser positiva" }
    }

    /** Una notificación registrada; [line] es su texto ya formateado. */
    data class Entry(
        val timestampMillis: Long,
        val characteristicShortUuid: String,
        val byteCount: Int,
        val line: String,
    )

    private val lock = Any()
    private val entries = ArrayDeque<Entry>()

    /** Pausado: no se guarda nada nuevo (se cuenta como omitido). */
    @Volatile
    var paused: Boolean = false
        private set

    /** Líneas antiguas descartadas por llenar el buffer. */
    @Volatile
    var evictedCount: Long = 0
        private set

    /** Notificaciones recibidas mientras el log estaba en pausa. */
    @Volatile
    var omittedWhilePausedCount: Long = 0
        private set

    val size: Int get() = synchronized(lock) { entries.size }

    /**
     * Registra una notificación. Devuelve true si quedó guardada;
     * false si el log estaba en pausa (queda contada como omitida).
     */
    fun record(
        timestampMillis: Long,
        characteristicUuid: UUID?,
        bytes: ByteArray,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        synchronized(lock) {
            if (paused) {
                omittedWhilePausedCount++
                return false
            }
            entries.addLast(
                Entry(
                    timestampMillis = timestampMillis,
                    characteristicShortUuid = shortUuid(characteristicUuid),
                    byteCount = bytes.size,
                    line = formatLine(timestampMillis, characteristicUuid, bytes, zoneId),
                ),
            )
            while (entries.size > capacity) {
                entries.removeFirst()
                evictedCount++
            }
            return true
        }
    }

    fun setPaused(value: Boolean) {
        synchronized(lock) { paused = value }
    }

    /** Vacía el buffer y los contadores; conserva el estado de pausa. */
    fun clear() {
        synchronized(lock) {
            entries.clear()
            evictedCount = 0
            omittedWhilePausedCount = 0
        }
    }

    /** Líneas actuales, de la más antigua a la más reciente. */
    fun lines(): List<String> = synchronized(lock) { entries.map { it.line } }

    /** Resumen corto para la UI, sin ningún identificador. */
    fun summaryEs(): String = synchronized(lock) {
        buildString {
            append("${entries.size}/$capacity líneas")
            if (paused) append(" · en pausa")
            if (evictedCount > 0) append(" · $evictedCount antiguas descartadas")
            if (omittedWhilePausedCount > 0) {
                append(" · $omittedWhilePausedCount omitidas en pausa")
            }
        }
    }

    /**
     * Texto completo para copiar/exportar: cabecera sin nombre, MAC
     * ni serie, y una línea por notificación. Si no hay nada, lo dice
     * en vez de entregar un texto vacío ambiguo.
     */
    fun exportText(): String = synchronized(lock) {
        buildString {
            appendLine("# Log RX BLE Moza R3 (hora · característica · hex crudo)")
            appendLine(
                "# ${entries.size}/$capacity líneas" +
                    (if (paused) " · en pausa" else "") +
                    (if (evictedCount > 0) {
                        " · $evictedCount antiguas descartadas"
                    } else {
                        ""
                    }) +
                    (if (omittedWhilePausedCount > 0) {
                        " · $omittedWhilePausedCount omitidas en pausa"
                    } else {
                        ""
                    }),
            )
            if (entries.isEmpty()) {
                appendLine("(sin notificaciones RX registradas)")
            } else {
                entries.forEach { appendLine(it.line) }
            }
        }.trimEnd()
    }

    companion object {
        const val DEFAULT_CAPACITY: Int = 500

        /** Tope de bytes por línea; el resto se marca como truncado. */
        const val MAX_BYTES_PER_ENTRY: Int = 256

        private val TIME_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS", Locale.ROOT)

        private const val BLUETOOTH_BASE_SUFFIX = "-0000-1000-8000-00805f9b34fb"

        /**
         * UUID corto de una característica: `FFE1` para el UUID base
         * Bluetooth `0000ffe1-0000-1000-8000-00805f9b34fb`. Un UUID
         * personalizado se recorta a su primer grupo (8 hex): el
         * UUID completo nunca aparece en el log. Sin UUID: `????`.
         */
        fun shortUuid(uuid: UUID?): String {
            if (uuid == null) return "????"
            val full = uuid.toString().lowercase(Locale.ROOT)
            return if (full.startsWith("0000") && full.endsWith(BLUETOOTH_BASE_SUFFIX)) {
                full.substring(4, 8).uppercase(Locale.ROOT)
            } else {
                full.substringBefore('-').uppercase(Locale.ROOT)
            }
        }

        /** Hex crudo en mayúsculas, bytes separados por un espacio. */
        fun hex(bytes: ByteArray): String {
            if (bytes.isEmpty()) return "(vacío)"
            val shown = minOf(bytes.size, MAX_BYTES_PER_ENTRY)
            val text = (0 until shown).joinToString(" ") { index ->
                "%02X".format(Locale.ROOT, bytes[index].toInt() and 0xFF)
            }
            return if (bytes.size > shown) {
                "$text … (+${bytes.size - shown} B truncados)"
            } else {
                text
            }
        }

        /**
         * Línea del log: `02:35:18.123 RX FFE1 (8 B) 7E 03 A5 91 …`.
         * Solo hora, UUID corto y hex: nada de nombre/MAC/serie.
         */
        fun formatLine(
            timestampMillis: Long,
            characteristicUuid: UUID?,
            bytes: ByteArray,
            zoneId: ZoneId = ZoneId.systemDefault(),
        ): String {
            val time = Instant.ofEpochMilli(timestampMillis)
                .atZone(zoneId)
                .format(TIME_FORMAT)
            return "$time RX ${shortUuid(characteristicUuid)} " +
                "(${bytes.size} B) ${hex(bytes)}"
        }
    }
}
