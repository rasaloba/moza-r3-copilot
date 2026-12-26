package com.alberto.mozar3.data

import java.io.File

/**
 * Memoria por coche (B7-7): ajustes propios de Alberto sobre cada
 * perfil AC/ACC y su historial, solo en local (sin red ni cuenta).
 *
 * Qué guarda por coche (`carId` = id estable del perfil, «ac:<slug>»
 * o «acc:<slug>», el mismo de [CarProfile.id]):
 *  - offset de FFB propio en puntos (-30..+20, mismo rango que
 *    [Personalization]);
 *  - deltas acumulados sobre parámetros seguros de la base, con ids
 *    canónicos SafeApply en unidades UI (`damperPercent`,
 *    `frictionPercent`, `naturalInertia`, `maxSteeringSpeed`,
 *    `eqBand1`..`eqBand6`). El FFB no va en los deltas: va en el
 *    offset, para no contar dos veces lo mismo;
 *  - historial: qué se cambió, cuándo, por qué, con qué síntoma y
 *    qué feedback dio Alberto («funcionó / no funcionó / igual»).
 *
 * Operaciones: registrar un cambio (p. ej. un consejo del copiloto
 * por síntomas ya aplicado vía SafeApply), dar feedback, deshacer el
 * último cambio de un coche y restablecer un coche a su perfil
 * original (borra su memoria entera).
 *
 * Seguridad: esto es solo persistencia y aritmética acotada. Nunca
 * escribe en el R3. El integrador suma [CarAdjustments] al perfil,
 * acota a los rangos de los descriptores SafeApply y aplica con
 * SafeApply (snapshot, confirmación y verificación como siempre).
 * Los topes acumulados de aquí evitan que sesiones de «un poco más»
 * acaben en un ajuste extremo sin darse cuenta.
 *
 * Formato propio, simple y testeable: texto por líneas con campos
 * separados por tabulador y escape con barra invertida. La
 * serialización pura vive en [CarMemoryCodec.encode] /
 * [CarMemoryCodec.decode]; la clase [CarMemoryStore] solo añade el
 * archivo (directorio inyectado, p. ej. `context.filesDir`, como
 * [PresetStore]) con escritura atómica temporal + renombrado.
 * Un archivo corrupto o de otra versión lanza [CarMemoryException]:
 * nunca se borra memoria en silencio.
 */

/** Feedback de Alberto tras probar un cambio guardado. */
enum class CarFeedback { FUNCIONO, NO_FUNCIONO, IGUAL, PEOR }

/**
 * Ajustes propios acumulados de un coche sobre su perfil original.
 * Sin memoria = offset 0 y deltas vacíos (perfil tal cual).
 */
data class CarAdjustments(
    val carId: String,
    /** Offset FFB propio en puntos, -30..+20. */
    val ffbOffsetPoints: Int = 0,
    /** Deltas acumulados por id SafeApply (sin `gameFfbPercent`). */
    val deltas: Map<String, Int> = emptyMap(),
) {
    init {
        require(CAR_ID_REGEX.matches(carId)) { "carId inválido: $carId" }
        require(ffbOffsetPoints in MIN_FFB_OFFSET..MAX_FFB_OFFSET) {
            "Offset FFB fuera de $MIN_FFB_OFFSET..$MAX_FFB_OFFSET: $ffbOffsetPoints"
        }
        deltas.forEach { (id, delta) ->
            val cap = DELTA_CAPS[id]
                ?: throw IllegalArgumentException("Delta no permitido en memoria: $id")
            require(delta in -cap..cap) { "Delta acumulado $id=$delta fuera de ±$cap" }
            require(delta != 0) { "Delta cero no se guarda: $id" }
        }
    }

    /** true si el coche está como su perfil original. */
    val isOriginal: Boolean get() = ffbOffsetPoints == 0 && deltas.isEmpty()

    /**
     * Deltas efectivos para el integrador, con el offset FFB ya como
     * `gameFfbPercent`, listos para sumar al destino del perfil.
     */
    fun effectiveDeltas(): Map<String, Int> =
        if (ffbOffsetPoints == 0) deltas
        else deltas + ("gameFfbPercent" to ffbOffsetPoints)

    companion object {
        const val MIN_FFB_OFFSET = -30
        const val MAX_FFB_OFFSET = 20

        /** Topes acumulados por parámetro (unidades UI). */
        val DELTA_CAPS: Map<String, Int> = mapOf(
            "damperPercent" to 20,
            "frictionPercent" to 20,
            "naturalInertia" to 60,
            "maxSteeringSpeed" to 30,
            "eqBand1" to 30,
            "eqBand2" to 30,
            "eqBand3" to 30,
            "eqBand4" to 30,
            "eqBand5" to 30,
            "eqBand6" to 30,
        )

        internal val CAR_ID_REGEX = Regex("^(ac|acc):[a-z0-9][a-z0-9:_-]{1,120}$")
    }
}

/**
 * Una entrada del historial de un coche.
 *
 * [appliedDeltas] y [appliedFfbOffsetDelta] son lo que de verdad se
 * sumó tras acotar a los topes (puede ser menos de lo pedido si ya
 * estaba en el tope); deshacer resta exactamente eso.
 */
data class CarMemoryEntry(
    val id: Long,
    val carId: String,
    val timestampMillis: Long,
    /** Qué se cambió, en español («Amortiguación +5, fricción -5»). */
    val what: String,
    /** Por qué («Consejo del copiloto aplicado»). */
    val why: String,
    /** Síntoma que lo motivó (nombre del enum de voz) o null. */
    val symptom: String? = null,
    val appliedDeltas: Map<String, Int> = emptyMap(),
    val appliedFfbOffsetDelta: Int = 0,
    val feedback: CarFeedback? = null,
    /** true si se deshizo: queda en el historial, pero ya no suma. */
    val undone: Boolean = false,
) {
    init {
        require(CarAdjustments.CAR_ID_REGEX.matches(carId)) { "carId inválido: $carId" }
        require(what.isNotBlank()) { "Entrada sin descripción (qué)" }
    }
}

/** Memoria completa de un coche: ajustes actuales + historial. */
data class CarMemory(
    val adjustments: CarAdjustments,
    val history: List<CarMemoryEntry> = emptyList(),
) {
    val carId: String get() = adjustments.carId
}

class CarMemoryException(message: String) : Exception(message)

/**
 * Serialización pura (sin archivo): [encode] / [decode] son inversas
 * y deterministas (coches ordenados por id, claves ordenadas).
 * Formato v1, una línea por registro, campos con tabulador:
 *
 * ```
 * MOZA-CAR-MEMORY<TAB>1
 * CAR<TAB><carId><TAB><ffbOffset><TAB><id=delta,id=delta|->
 * ENTRY<TAB><carId><TAB><id><TAB><timestampMillis><TAB><qué><TAB><por qué>
 *       <TAB><síntoma|-><TAB><deltas|-><TAB><ffbOffsetDelta>
 *       <TAB><feedback|-><TAB><undone 0|1>
 * ```
 *
 * Texto libre escapado: `\\`, `\t`, `\n`, `\r`. [decode] valida
 * versión, ids, topes y coherencia; cualquier problema lanza
 * [CarMemoryException] con la línea culpable.
 */
object CarMemoryCodec {

    private const val HEADER = "MOZA-CAR-MEMORY"
    private const val VERSION = 1

    fun encode(memories: Collection<CarMemory>): String {
        val sb = StringBuilder()
        sb.append(HEADER).append('\t').append(VERSION).append('\n')
        for (memory in memories.sortedBy { it.carId }) {
            val adj = memory.adjustments
            sb.append("CAR\t").append(adj.carId).append('\t')
                .append(adj.ffbOffsetPoints).append('\t')
                .append(encodeDeltas(adj.deltas)).append('\n')
            for (e in memory.history) {
                require(e.carId == adj.carId) {
                    "Entrada ${e.id} de ${e.carId} dentro de la memoria de ${adj.carId}"
                }
                sb.append("ENTRY\t").append(e.carId).append('\t')
                    .append(e.id).append('\t')
                    .append(e.timestampMillis).append('\t')
                    .append(escape(e.what)).append('\t')
                    .append(escape(e.why)).append('\t')
                    .append(e.symptom?.let { escape(it) } ?: "-").append('\t')
                    .append(encodeDeltas(e.appliedDeltas)).append('\t')
                    .append(e.appliedFfbOffsetDelta).append('\t')
                    .append(e.feedback?.name ?: "-").append('\t')
                    .append(if (e.undone) '1' else '0').append('\n')
            }
        }
        return sb.toString()
    }

    fun decode(text: String): List<CarMemory> {
        val lines = text.split('\n').filter { it.isNotEmpty() }
        if (lines.isEmpty()) return emptyList()
        val header = lines.first().split('\t')
        if (header.size != 2 || header[0] != HEADER) {
            throw CarMemoryException("Cabecera de memoria no reconocida: ${lines.first()}")
        }
        val version = header[1].toIntOrNull()
            ?: throw CarMemoryException("Versión de memoria ilegible: ${header[1]}")
        if (version != VERSION) {
            throw CarMemoryException(
                "Versión de memoria $version no soportada (esperada $VERSION)"
            )
        }

        val adjustments = linkedMapOf<String, CarAdjustments>()
        val histories = linkedMapOf<String, MutableList<CarMemoryEntry>>()
        lines.drop(1).forEachIndexed { index, line ->
            val lineNo = index + 2
            val f = line.split('\t')
            try {
                when (f[0]) {
                    "CAR" -> {
                        if (f.size != 4) fail(lineNo, "CAR con ${f.size} campos")
                        val adj = CarAdjustments(
                            carId = f[1],
                            ffbOffsetPoints = f[2].toInt(),
                            deltas = decodeDeltas(f[3]),
                        )
                        if (adjustments.put(adj.carId, adj) != null) {
                            fail(lineNo, "coche duplicado ${adj.carId}")
                        }
                        histories[adj.carId] = mutableListOf()
                    }
                    "ENTRY" -> {
                        if (f.size != 11) fail(lineNo, "ENTRY con ${f.size} campos")
                        val carId = f[1]
                        val history = histories[carId]
                            ?: fail(lineNo, "entrada de coche sin CAR previo: $carId")
                        history += CarMemoryEntry(
                            id = f[2].toLong(),
                            carId = carId,
                            timestampMillis = f[3].toLong(),
                            what = unescape(f[4]),
                            why = unescape(f[5]),
                            symptom = if (f[6] == "-") null else unescape(f[6]),
                            appliedDeltas = decodeDeltas(f[7]),
                            appliedFfbOffsetDelta = f[8].toInt(),
                            feedback = if (f[9] == "-") null
                            else CarFeedback.valueOf(f[9]),
                            undone = when (f[10]) {
                                "0" -> false
                                "1" -> true
                                else -> fail(lineNo, "undone debe ser 0 o 1: ${f[10]}")
                            },
                        )
                    }
                    else -> fail(lineNo, "registro desconocido: ${f[0]}")
                }
            } catch (e: CarMemoryException) {
                throw e
            } catch (e: Exception) {
                throw CarMemoryException("Memoria corrupta en línea $lineNo: ${e.message}")
            }
        }
        return adjustments.values.map { adj ->
            CarMemory(adj, histories[adj.carId].orEmpty().toList())
        }
    }

    private fun fail(lineNo: Int, reason: String): Nothing =
        throw CarMemoryException("Memoria corrupta en línea $lineNo: $reason")

    private fun encodeDeltas(deltas: Map<String, Int>): String =
        if (deltas.isEmpty()) "-"
        else deltas.entries.sortedBy { it.key }
            .joinToString(",") { "${it.key}=${it.value}" }

    private fun decodeDeltas(raw: String): Map<String, Int> {
        if (raw == "-") return emptyMap()
        val out = linkedMapOf<String, Int>()
        for (part in raw.split(',')) {
            val eq = part.indexOf('=')
            require(eq > 0) { "delta ilegible: $part" }
            val id = part.substring(0, eq)
            val value = part.substring(eq + 1).toInt()
            require(id in CarAdjustments.DELTA_CAPS) { "delta no permitido: $id" }
            require(out.put(id, value) == null) { "delta duplicado: $id" }
        }
        return out
    }

    private fun escape(text: String): String = buildString(text.length) {
        for (c in text) when (c) {
            '\\' -> append("\\\\")
            '\t' -> append("\\t")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            else -> append(c)
        }
    }

    private fun unescape(text: String): String {
        if ('\\' !in text) return text
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && i + 1 < text.length) {
                when (text[i + 1]) {
                    '\\' -> sb.append('\\')
                    't' -> sb.append('\t')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    else -> { sb.append(c); sb.append(text[i + 1]) }
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}

/**
 * Almacén en archivo de la memoria por coche.
 *
 * @param dir directorio privado de la app (p. ej. `context.filesDir`);
 *   dentro se crea `car-memory.txt`. Sin red, sin permisos extra.
 * @param clock reloj inyectable para tests; por defecto el del sistema.
 *
 * Cada operación lee el archivo, modifica y reescribe atómicamente:
 * dos instancias sobre el mismo directorio no se pisan estado en
 * memoria (la última escritura gana, como [PresetStore]).
 */
class CarMemoryStore(
    private val dir: File,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val file = File(dir, FILE_NAME)

    init {
        if (!dir.exists()) dir.mkdirs()
    }

    /** Memoria de un coche, o null si nunca se tocó (perfil original). */
    @Synchronized
    fun memory(carId: String): CarMemory? = load().firstOrNull { it.carId == carId }

    /** Ajustes de un coche; sin memoria devuelve los del perfil original. */
    @Synchronized
    fun adjustments(carId: String): CarAdjustments =
        memory(carId)?.adjustments ?: CarAdjustments(carId)

    /** Ids de coches con memoria guardada. */
    @Synchronized
    fun carIdsWithMemory(): Set<String> = load().map { it.carId }.toSet()

    /** Historial de un coche, del más antiguo al más reciente. */
    @Synchronized
    fun history(carId: String): List<CarMemoryEntry> =
        memory(carId)?.history ?: emptyList()

    /**
     * Registra un cambio ya decidido/aplicado y lo suma a los ajustes
     * del coche, acotado a los topes acumulados. [deltas] no puede
     * llevar `gameFfbPercent`: la fuerza va en [ffbOffsetDelta].
     * Devuelve la entrada guardada, con lo realmente aplicado tras
     * acotar (si ya estaba en el tope, puede ser cero: la entrada
     * queda como constancia y deshacerla no mueve nada).
     */
    @Synchronized
    fun record(
        carId: String,
        what: String,
        why: String,
        symptom: String? = null,
        deltas: Map<String, Int> = emptyMap(),
        ffbOffsetDelta: Int = 0,
    ): CarMemoryEntry {
        require("gameFfbPercent" !in deltas) {
            "El FFB va en ffbOffsetDelta, no en deltas (usa recordAdvice si viene de un consejo)"
        }
        deltas.keys.forEach { id ->
            require(id in CarAdjustments.DELTA_CAPS) { "Delta no permitido en memoria: $id" }
        }
        val memories = load().toMutableList()
        val index = memories.indexOfFirst { it.carId == carId }
        val current = if (index >= 0) memories[index]
        else CarMemory(CarAdjustments(carId))
        val adj = current.adjustments

        val newOffset = (adj.ffbOffsetPoints + ffbOffsetDelta)
            .coerceIn(CarAdjustments.MIN_FFB_OFFSET, CarAdjustments.MAX_FFB_OFFSET)
        val appliedOffsetDelta = newOffset - adj.ffbOffsetPoints

        val newDeltas = adj.deltas.toMutableMap()
        val applied = linkedMapOf<String, Int>()
        for ((id, delta) in deltas) {
            if (delta == 0) continue
            val cap = CarAdjustments.DELTA_CAPS.getValue(id)
            val before = newDeltas[id] ?: 0
            val after = (before + delta).coerceIn(-cap, cap)
            if (after == 0) newDeltas.remove(id) else newDeltas[id] = after
            if (after != before) applied[id] = after - before
        }

        val entry = CarMemoryEntry(
            id = nextId(memories),
            carId = carId,
            timestampMillis = clock(),
            what = what,
            why = why,
            symptom = symptom,
            appliedDeltas = applied,
            appliedFfbOffsetDelta = appliedOffsetDelta,
        )
        val updated = CarMemory(
            adjustments = CarAdjustments(carId, newOffset, newDeltas),
            history = (current.history + entry).takeLast(MAX_HISTORY_PER_CAR),
        )
        if (index >= 0) memories[index] = updated else memories += updated
        save(memories)
        return entry
    }

    /**
     * Atajo para un consejo del copiloto por síntomas: separa el delta
     * de `gameFfbPercent` al offset FFB y registra el resto.
     * [baseDeltas] es `SymptomAdvice.baseDeltas` tal cual.
     */
    @Synchronized
    fun recordAdvice(
        carId: String,
        symptom: String,
        what: String,
        why: String,
        baseDeltas: Map<String, Int>,
    ): CarMemoryEntry = record(
        carId = carId,
        what = what,
        why = why,
        symptom = symptom,
        deltas = baseDeltas - "gameFfbPercent",
        ffbOffsetDelta = baseDeltas["gameFfbPercent"] ?: 0,
    )

    /** Marca el feedback de una entrada concreta. false si no existe. */
    @Synchronized
    fun setFeedback(carId: String, entryId: Long, feedback: CarFeedback): Boolean {
        val memories = load().toMutableList()
        val index = memories.indexOfFirst { it.carId == carId }
        if (index < 0) return false
        val memory = memories[index]
        if (memory.history.none { it.id == entryId }) return false
        memories[index] = memory.copy(
            history = memory.history.map {
                if (it.id == entryId) it.copy(feedback = feedback) else it
            }
        )
        save(memories)
        return true
    }

    /**
     * Feedback sobre el último cambio no deshecho del coche (el flujo
     * normal por voz: «funcionó» sin decir de qué). false si no hay.
     */
    @Synchronized
    fun setFeedbackOnLast(carId: String, feedback: CarFeedback): Boolean {
        val last = history(carId).lastOrNull { !it.undone } ?: return false
        return setFeedback(carId, last.id, feedback)
    }

    /**
     * Deshace el último cambio no deshecho del coche: resta de los
     * ajustes exactamente lo que aquella entrada aplicó y la marca
     * como deshecha (queda en el historial). Devuelve la entrada
     * deshecha, o null si no hay nada que deshacer. Ojo: esto solo
     * mueve la memoria; reaplicar el perfil resultante en la base es
     * trabajo del integrador vía SafeApply.
     */
    @Synchronized
    fun undoLast(carId: String): CarMemoryEntry? {
        val memories = load().toMutableList()
        val index = memories.indexOfFirst { it.carId == carId }
        if (index < 0) return null
        val memory = memories[index]
        val entry = memory.history.lastOrNull { !it.undone } ?: return null
        val adj = memory.adjustments

        val newDeltas = adj.deltas.toMutableMap()
        for ((id, delta) in entry.appliedDeltas) {
            val cap = CarAdjustments.DELTA_CAPS.getValue(id)
            val after = ((newDeltas[id] ?: 0) - delta).coerceIn(-cap, cap)
            if (after == 0) newDeltas.remove(id) else newDeltas[id] = after
        }
        val newOffset = (adj.ffbOffsetPoints - entry.appliedFfbOffsetDelta)
            .coerceIn(CarAdjustments.MIN_FFB_OFFSET, CarAdjustments.MAX_FFB_OFFSET)

        val undoneEntry = entry.copy(undone = true)
        memories[index] = CarMemory(
            adjustments = CarAdjustments(carId, newOffset, newDeltas),
            history = memory.history.map { if (it.id == entry.id) undoneEntry else it },
        )
        save(memories)
        return undoneEntry
    }

    /**
     * Restablece un coche a su perfil original: borra ajustes e
     * historial de ese coche (los demás no se tocan). true si había
     * memoria que borrar. Reaplicar el perfil original en la base es
     * trabajo del integrador vía SafeApply.
     */
    @Synchronized
    fun resetCar(carId: String): Boolean {
        val memories = load().toMutableList()
        val removed = memories.removeAll { it.carId == carId }
        if (removed) save(memories)
        return removed
    }

    // ------------------------------------------------------------------

    private fun nextId(memories: List<CarMemory>): Long =
        (memories.flatMap { it.history }.maxOfOrNull { it.id } ?: 0L) + 1L

    private fun load(): List<CarMemory> {
        if (!file.exists()) return emptyList()
        if (file.length() > MAX_FILE_BYTES) {
            throw CarMemoryException("Archivo de memoria demasiado grande: ${file.name}")
        }
        return CarMemoryCodec.decode(file.readText(Charsets.UTF_8))
    }

    /** Escritura atómica: temporal + renombrado, como [PresetStore]. */
    private fun save(memories: List<CarMemory>) {
        val tmp = File(dir, FILE_NAME + ".tmp")
        tmp.writeText(CarMemoryCodec.encode(memories), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(CarMemoryCodec.encode(memories), Charsets.UTF_8)
            tmp.delete()
        }
    }

    companion object {
        const val FILE_NAME = "car-memory.txt"
        const val MAX_HISTORY_PER_CAR = 100
        const val MAX_FILE_BYTES = 1024 * 1024
    }
}
