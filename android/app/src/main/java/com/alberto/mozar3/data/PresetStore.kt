package com.alberto.mozar3.data

import java.io.File
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.min

/**
 * Persistencia local de la app Moza R3 (sin cuenta ni nube).
 *
 * Implementa el esquema de intercambio v2 de `research-20/wave2-json-schema.md`
 * y las reglas de guardado de `research-20/06-aplicar-presets.md` §5:
 * biblioteca local por componente, favoritos, historial con snapshot para
 * «deshaz», copia automática antes de importar/reemplazar en bloque y
 * personalización «más duro/más blando» con prioridad coche > clase > global.
 *
 * Seguridad de importación: archivo ≤ 5 MB, ≤ 1000 elementos, sin claves
 * duplicadas, campos desconocidos fuera de `extensions` = rechazo, rangos
 * R3 y reglas semánticas AC/ACC validados antes de tocar la biblioteca.
 * Importar nunca escribe en el R3: solo deja perfiles listos para aplicar.
 *
 * Sin dependencias externas (ni siquiera org.json): parser y serializador
 * JSON propios, deterministas, para poder probar la lógica fuera de Android.
 * El directorio lo inyecta la capa Android (p. ej. `context.filesDir`).
 */

class PresetStoreException(message: String) : Exception(message)

// ---------------------------------------------------------------------------
// Modelo (esquema v2)
// ---------------------------------------------------------------------------

enum class PresetKind { CAR_PROFILE, PRESET }
enum class PresetComponent { BASE, WHEEL, PEDALS }
enum class PresetSource { OFFICIAL_R3, CAR_PROFILE, USER, IMPORTED }
enum class PresetGame { AC, ACC }
enum class PresetPersonalScope { CAR, CLASS, GLOBAL }
enum class PresetCollisionStrategy { FAIL, REPLACE, COPY }

data class PresetCarInfo(
    val name: String,
    val classCategory: String,
    val lockDegreesTotal: Int,
    val lockConfidence: String, // alta | media | media_corroborada | baja
    val lockSourceUrl: String? = null,
    val angleMode: String, // car_capped_900_unvalidated | soft_lock_game_900
    val angleSendMode: String = "pending", // pending | per_side | total
    val steeringEffortEs: String? = null,
    val effortLevel1To6: Int? = null,
)

data class PresetBaseSettings(
    val steeringAngleDegreesTotal: Int,
    val gameSteeringAngleDegreesTotal: Int,
    val ffbPercent: Int,
    val maximumTorquePercent: Int,
    val naturalInertia: Int,
    val damperPercent: Int,
    val frictionPercent: Int,
    val springPercent: Int,
    val maxSteeringSpeed: Int? = null,
    val speedDependentDampingPercent: Int? = null,
    val equalizer: List<Int>,
    val ffbCurve: List<Int>? = null,
    val ffbReversed: Boolean = false,
    val safeDriving: Boolean = true,
    val softLimitStiffness: Int? = null,
    val softLimitGameForceStrength: Int? = null,
)

data class PresetAccInGame(
    val steerLinearity: Double? = null,
    val minimumForcePercent: Int? = null,
    val dynamicDampingPercent: Int? = null,
    val roadEffectsPercent: Int? = null,
    val damperPercent: Int? = null, // 0..2 en ACC
    val frequencyHz: Int? = null,
    val gainMode: String? = null, // per_class | global_80
)

data class PresetInGameSettings(
    val gainPercent: Int,
    val steerLockDegrees: Int,
    val brakeGamma: Double,
    val kerbPercent: Int? = null,
    val roadPercent: Int? = null,
    val slipPercent: Int? = null,
    val understeer: String? = null, // off | on
    val acc: PresetAccInGame? = null,
)

data class PresetPersonalSettings(
    val gainOffsetPoints: Int = 0, // -30..+20
    val scope: PresetPersonalScope = PresetPersonalScope.CAR,
)

data class PresetProvenance(
    val profileConfidence: String, // alta | media | baja
    val basisEs: String,
    val pendingCodes: List<String> = emptyList(),
)

data class PresetItem(
    val id: String,
    val kind: PresetKind,
    val name: String,
    val component: PresetComponent,
    val source: PresetSource,
    val game: PresetGame? = null,
    val favorite: Boolean = false,
    val voiceAliases: List<String> = emptyList(),
    val car: PresetCarInfo? = null,
    val base: PresetBaseSettings,
    val inGame: PresetInGameSettings? = null,
    val personal: PresetPersonalSettings? = null,
    val provenance: PresetProvenance? = null,
    /** Campos sin comando confirmado; siempre con apply=false, nunca se aplican. */
    val informative: Map<String, Any?> = emptyMap(),
    val extensions: Map<String, Any?> = emptyMap(),
    val notes: String? = null,
) {
    /** Ángulo aplicado derivado (nunca manda el archivo): AC min(lock,900), ACC 900. */
    fun appliedDegreesTotal(): Int = when (game) {
        PresetGame.ACC -> 900
        PresetGame.AC -> min(car?.lockDegreesTotal ?: base.steeringAngleDegreesTotal, 900)
        null -> base.steeringAngleDegreesTotal
    }
}

data class PresetHistoryEntry(
    val timestampIso: String,
    val presetId: String?,
    val presetName: String?,
    /** Estado leído del dispositivo antes de aplicar (parámetro -> valor). */
    val snapshotBefore: Map<String, Int>,
    val resultEs: String,
)

data class PresetImportResult(
    val importedIds: List<String>,
    val replacedIds: List<String>,
    val copiedIds: List<String>,
    val warningsEs: List<String>,
)

// ---------------------------------------------------------------------------
// Almacén
// ---------------------------------------------------------------------------

class PresetStore(private val dir: File) {

    private val libraryFile = File(dir, "library.json")
    private val historyFile = File(dir, "history.json")
    private val personalFile = File(dir, "personalization.json")

    init {
        if (!dir.exists()) dir.mkdirs()
    }

    // -- Biblioteca ---------------------------------------------------------

    @Synchronized
    fun loadLibrary(): List<PresetItem> {
        if (!libraryFile.exists()) return emptyList()
        val text = readLimited(libraryFile)
        return parseExport(text).second
    }

    @Synchronized
    fun saveLibrary(items: List<PresetItem>) {
        items.forEach { validatePresetItem(it) }
        requireUniqueIds(items)
        writeAtomic(libraryFile, exportJson(items, nowIso()))
    }

    @Synchronized
    fun upsert(item: PresetItem, strategy: PresetCollisionStrategy = PresetCollisionStrategy.FAIL): PresetItem {
        validatePresetItem(item)
        val items = loadLibrary().toMutableList()
        val idx = items.indexOfFirst { it.id == item.id }
        val stored = when {
            idx < 0 -> item.also { items.add(it) }
            strategy == PresetCollisionStrategy.REPLACE -> item.also { items[idx] = it }
            strategy == PresetCollisionStrategy.COPY -> copyWithSuffix(item, items).also { items.add(it) }
            else -> throw PresetStoreException("Ya existe un elemento con id «${item.id}».")
        }
        saveLibrary(items)
        return stored
    }

    @Synchronized
    fun delete(id: String): Boolean {
        val items = loadLibrary()
        val kept = items.filterNot { it.id == id }
        if (kept.size == items.size) return false
        backupLibrary("antes-de-borrar")
        saveLibrary(kept)
        return true
    }

    @Synchronized
    fun byComponent(component: PresetComponent): List<PresetItem> =
        loadLibrary().filter { it.component == component }

    @Synchronized
    fun find(id: String): PresetItem? = loadLibrary().firstOrNull { it.id == id }

    // -- Favoritos ----------------------------------------------------------

    @Synchronized
    fun setFavorite(id: String, favorite: Boolean): PresetItem {
        val items = loadLibrary().toMutableList()
        val idx = items.indexOfFirst { it.id == id }
        if (idx < 0) throw PresetStoreException("No existe el elemento «$id».")
        items[idx] = items[idx].copy(favorite = favorite)
        saveLibrary(items)
        return items[idx]
    }

    @Synchronized
    fun favorites(): List<PresetItem> = loadLibrary().filter { it.favorite }

    // -- Exportar / importar ------------------------------------------------

    /** Exporta toda la biblioteca o un subconjunto por id. Determinista. */
    @Synchronized
    fun export(ids: Collection<String>? = null): String {
        val items = loadLibrary().filter { ids == null || it.id in ids }
        if (items.isEmpty()) throw PresetStoreException("No hay nada que exportar.")
        return exportJson(items, nowIso())
    }

    /**
     * Importa un sobre v2 (o un v1 del frente 06, migrado a v2).
     * Valida todo antes de tocar la biblioteca: nunca importación parcial.
     * Hace copia de seguridad previa. No escribe en el R3.
     */
    @Synchronized
    fun import(json: String, strategy: PresetCollisionStrategy = PresetCollisionStrategy.FAIL): PresetImportResult {
        if (json.toByteArray(Charsets.UTF_8).size > MAX_IMPORT_BYTES)
            throw PresetStoreException("Archivo demasiado grande (máximo 5 MB).")
        val (_, incoming) = parseExport(json) // valida esquema, rangos y semántica
        val current = loadLibrary().toMutableList()
        val warnings = mutableListOf<String>()

        // Brake Gamma es global: si los perfiles importados difieren entre sí,
        // avisar; manda el ajuste global del usuario, no el archivo.
        val gammas = incoming.mapNotNull { it.inGame?.brakeGamma }.distinct()
        if (gammas.size > 1)
            warnings.add("Los perfiles traen Brake Gamma distintos (${gammas.joinToString()}); se conserva tu gamma global.")

        val imported = mutableListOf<String>()
        val replaced = mutableListOf<String>()
        val copied = mutableListOf<String>()
        val merged = current.toMutableList()
        for (item in incoming) {
            val idx = merged.indexOfFirst { it.id == item.id }
            when {
                idx < 0 -> { merged.add(item); imported.add(item.id) }
                strategy == PresetCollisionStrategy.REPLACE -> {
                    // Conservar favorito local si el importado no lo marca.
                    merged[idx] = item.copy(favorite = item.favorite || merged[idx].favorite)
                    replaced.add(item.id)
                }
                strategy == PresetCollisionStrategy.COPY -> {
                    val copy = copyWithSuffix(item, merged)
                    merged.add(copy); copied.add(copy.id)
                }
                else -> throw PresetStoreException(
                    "El id «${item.id}» ya existe. Elige reemplazar o guardar copia."
                )
            }
        }
        backupLibrary("antes-de-importar")
        saveLibrary(merged)
        return PresetImportResult(imported, replaced, copied, warnings)
    }

    /** Vista previa sin tocar la biblioteca: elementos y colisiones. */
    @Synchronized
    fun previewImport(json: String): Pair<List<PresetItem>, List<String>> {
        if (json.toByteArray(Charsets.UTF_8).size > MAX_IMPORT_BYTES)
            throw PresetStoreException("Archivo demasiado grande (máximo 5 MB).")
        val (_, incoming) = parseExport(json)
        val existing = loadLibrary().map { it.id }.toSet()
        return incoming to incoming.filter { it.id in existing }.map { it.id }
    }

    private fun copyWithSuffix(item: PresetItem, existing: List<PresetItem>): PresetItem {
        val ids = existing.map { it.id }.toSet()
        var candidate = "${item.id}-copia"
        var n = 2
        while (candidate in ids) candidate = "${item.id}-copia-${n++}"
        return item.copy(id = candidate, name = "${item.name} (copia)".take(120))
    }

    private fun backupLibrary(tag: String) {
        if (!libraryFile.exists()) return
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
            .withZone(ZoneOffset.UTC).format(Instant.now())
        libraryFile.copyTo(File(dir, "library-$tag-$stamp.json"), overwrite = true)
    }

    // -- Historial y «deshaz» ----------------------------------------------

    @Synchronized
    fun recordApplication(entry: PresetHistoryEntry) {
        val history = (loadHistory() + entry).takeLast(MAX_HISTORY)
        writeAtomic(historyFile, JsonWriter.write(linkedMapOf(
            "schema" to "moza-r3-history", "schemaVersion" to 1,
            "entries" to history.map { historyToMap(it) },
        )))
    }

    @Synchronized
    fun loadHistory(): List<PresetHistoryEntry> {
        if (!historyFile.exists()) return emptyList()
        val root = JsonParser(readLimited(historyFile)).parse() as? Map<*, *>
            ?: throw PresetStoreException("Historial corrupto.")
        val entries = root["entries"] as? List<*> ?: return emptyList()
        return entries.mapNotNull { raw ->
            val m = raw as? Map<*, *> ?: return@mapNotNull null
            val snap = (m["snapshotBefore"] as? Map<*, *>)?.entries
                ?.mapNotNull { (k, v) -> (k as? String)?.let { it to (v as Number).toInt() } }
                ?.toMap() ?: emptyMap()
            PresetHistoryEntry(
                timestampIso = m["timestampIso"] as? String ?: "",
                presetId = m["presetId"] as? String,
                presetName = m["presetName"] as? String,
                snapshotBefore = snap,
                resultEs = m["resultEs"] as? String ?: "",
            )
        }
    }

    /** Último snapshot para «deshaz», o null si no hay historial. */
    @Synchronized
    fun lastSnapshot(): PresetHistoryEntry? = loadHistory().lastOrNull()

    /** Retira y devuelve la última entrada (tras deshacer con éxito). */
    @Synchronized
    fun popLastHistory(): PresetHistoryEntry? {
        val history = loadHistory()
        if (history.isEmpty()) return null
        val rest = history.dropLast(1)
        writeAtomic(historyFile, JsonWriter.write(linkedMapOf(
            "schema" to "moza-r3-history", "schemaVersion" to 1,
            "entries" to rest.map { historyToMap(it) },
        )))
        return history.last()
    }

    private fun historyToMap(e: PresetHistoryEntry): Map<String, Any?> = linkedMapOf(
        "timestampIso" to e.timestampIso, "presetId" to e.presetId,
        "presetName" to e.presetName, "snapshotBefore" to e.snapshotBefore,
        "resultEs" to e.resultEs,
    )

    // -- Personalización coche > clase > global -----------------------------

    private data class Personalization(
        var globalOffset: Int? = null,
        val byClass: MutableMap<String, Int> = mutableMapOf(),
        val byCar: MutableMap<String, Int> = mutableMapOf(),
    )

    private fun loadPersonalization(): Personalization {
        if (!personalFile.exists()) return Personalization()
        val root = JsonParser(readLimited(personalFile)).parse() as? Map<*, *>
            ?: throw PresetStoreException("Personalización corrupta.")
        fun intMap(key: String): MutableMap<String, Int> =
            ((root[key] as? Map<*, *>)?.entries
                ?.mapNotNull { (k, v) -> (k as? String)?.let { it to (v as Number).toInt() } }
                ?.toMap() ?: emptyMap()).toMutableMap()
        return Personalization(
            globalOffset = (root["globalOffsetPoints"] as? Number)?.toInt(),
            byClass = intMap("byClass"), byCar = intMap("byCar"),
        )
    }

    private fun savePersonalization(p: Personalization) {
        writeAtomic(personalFile, JsonWriter.write(linkedMapOf(
            "schema" to "moza-r3-personalization", "schemaVersion" to 1,
            "globalOffsetPoints" to p.globalOffset,
            "byClass" to p.byClass.toSortedMap(), "byCar" to p.byCar.toSortedMap(),
        )))
    }

    /**
     * Guarda el desplazamiento «más duro/más blando» (−30..+20 puntos).
     * [key]: id del coche (CAR), categoría de clase (CLASS) o ignorada (GLOBAL).
     */
    @Synchronized
    fun setGainOffset(scope: PresetPersonalScope, key: String?, offsetPoints: Int) {
        if (offsetPoints !in -30..20)
            throw PresetStoreException("Desplazamiento fuera de rango (−30 a +20 puntos).")
        val p = loadPersonalization()
        when (scope) {
            PresetPersonalScope.GLOBAL -> p.globalOffset = offsetPoints
            PresetPersonalScope.CLASS -> p.byClass[requireKey(key, "clase")] = offsetPoints
            PresetPersonalScope.CAR -> p.byCar[requireKey(key, "coche")] = offsetPoints
        }
        savePersonalization(p)
    }

    @Synchronized
    fun clearGainOffset(scope: PresetPersonalScope, key: String? = null) {
        val p = loadPersonalization()
        when (scope) {
            PresetPersonalScope.GLOBAL -> p.globalOffset = null
            PresetPersonalScope.CLASS -> p.byClass.remove(requireKey(key, "clase"))
            PresetPersonalScope.CAR -> p.byCar.remove(requireKey(key, "coche"))
        }
        savePersonalization(p)
    }

    /** Desplazamiento efectivo y su alcance: coche > clase > global. */
    @Synchronized
    fun resolveGainOffset(carId: String?, classCategory: String?): Pair<Int, PresetPersonalScope?> {
        val p = loadPersonalization()
        if (carId != null) p.byCar[carId]?.let { return it to PresetPersonalScope.CAR }
        if (classCategory != null) p.byClass[classCategory]?.let { return it to PresetPersonalScope.CLASS }
        p.globalOffset?.let { return it to PresetPersonalScope.GLOBAL }
        return 0 to null
    }

    /**
     * Ganancia efectiva con aviso de saturación: el desplazamiento no
     * reescribe el perfil base; si satura al 100 % se avisa, no se capa
     * en silencio.
     */
    fun effectiveGain(gainPercent: Int, offsetPoints: Int): Pair<Int, Boolean> {
        val raw = gainPercent + offsetPoints
        return raw.coerceIn(0, 100) to (raw > 100 || raw < 0)
    }

    private fun requireKey(key: String?, what: String): String =
        key?.takeIf { it.isNotBlank() }
            ?: throw PresetStoreException("Falta la clave de $what para guardar el ajuste.")

    // -- Utilidades de archivo ----------------------------------------------

    private fun readLimited(file: File): String {
        if (file.length() > MAX_IMPORT_BYTES)
            throw PresetStoreException("Archivo local demasiado grande: ${file.name}.")
        return file.readText(Charsets.UTF_8)
    }

    /** Escritura atómica: temporal + renombrado, sin dejar archivos a medias. */
    private fun writeAtomic(file: File, content: String) {
        val tmp = File(dir, file.name + ".tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(content, Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun nowIso(): String =
        DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(OffsetDateTime.now())

    companion object {
        const val MAX_IMPORT_BYTES = 5 * 1024 * 1024
        const val MAX_ITEMS = 1000
        const val MAX_HISTORY = 100
        const val SUPPORTED_SCHEMA_VERSION = 2
    }
}

// ---------------------------------------------------------------------------
// Serialización v2 (orden de claves fijo, indentación 2)
// ---------------------------------------------------------------------------

private fun exportJson(items: List<PresetItem>, exportedAt: String): String =
    JsonWriter.write(linkedMapOf(
        "schema" to "moza-r3-export",
        "schemaVersion" to 2,
        "kind" to "library",
        "exportedAt" to exportedAt,
        "app" to linkedMapOf("name" to "Moza R3 de Alberto", "version" to "0.1.0"),
        "items" to items.map { itemToMap(it) },
    ))

private fun itemToMap(i: PresetItem): Map<String, Any?> {
    val m = linkedMapOf<String, Any?>(
        "id" to i.id,
        "kind" to if (i.kind == PresetKind.CAR_PROFILE) "car-profile" else "preset",
        "name" to i.name,
        "component" to i.component.name.lowercase(),
        "source" to when (i.source) {
            PresetSource.OFFICIAL_R3 -> "official-r3"; PresetSource.CAR_PROFILE -> "car-profile"
            PresetSource.USER -> "user"; PresetSource.IMPORTED -> "imported"
        },
    )
    i.game?.let { m["game"] = it.name }
    m["favorite"] = i.favorite
    if (i.voiceAliases.isNotEmpty()) m["voiceAliases"] = i.voiceAliases
    i.car?.let { c ->
        m["car"] = linkedMapOf<String, Any?>(
            "name" to c.name, "classCategory" to c.classCategory,
            "lockDegreesTotal" to c.lockDegreesTotal, "lockConfidence" to c.lockConfidence,
            "lockSourceUrl" to c.lockSourceUrl, "angleMode" to c.angleMode,
            "angleSendMode" to c.angleSendMode, "steeringEffortEs" to c.steeringEffortEs,
            "effortLevel1To6" to c.effortLevel1To6,
        ).filterValues { it != null }
    }
    val b = i.base
    m["base"] = linkedMapOf<String, Any?>(
        "steeringAngleDegreesTotal" to b.steeringAngleDegreesTotal,
        "gameSteeringAngleDegreesTotal" to b.gameSteeringAngleDegreesTotal,
        "ffbPercent" to b.ffbPercent, "maximumTorquePercent" to b.maximumTorquePercent,
        "naturalInertia" to b.naturalInertia, "damperPercent" to b.damperPercent,
        "frictionPercent" to b.frictionPercent, "springPercent" to b.springPercent,
        "maxSteeringSpeed" to b.maxSteeringSpeed,
        "speedDependentDampingPercent" to b.speedDependentDampingPercent,
        "equalizer" to b.equalizer, "ffbCurve" to b.ffbCurve,
        "ffbReversed" to b.ffbReversed, "safeDriving" to b.safeDriving,
        "softLimit" to if (b.softLimitStiffness == null && b.softLimitGameForceStrength == null) null
            else linkedMapOf("stiffness" to b.softLimitStiffness,
                             "gameForceStrength" to b.softLimitGameForceStrength)
                .filterValues { it != null },
    ).filter { (k, v) -> v != null || k == "ffbCurve" }
    i.inGame?.let { g ->
        m["inGame"] = linkedMapOf<String, Any?>(
            "gainPercent" to g.gainPercent, "steerLockDegrees" to g.steerLockDegrees,
            "brakeGamma" to g.brakeGamma, "kerbPercent" to g.kerbPercent,
            "roadPercent" to g.roadPercent, "slipPercent" to g.slipPercent,
            "understeer" to g.understeer,
            "acc" to g.acc?.let { a ->
                linkedMapOf<String, Any?>(
                    "steerLinearity" to a.steerLinearity,
                    "minimumForcePercent" to a.minimumForcePercent,
                    "dynamicDampingPercent" to a.dynamicDampingPercent,
                    "roadEffectsPercent" to a.roadEffectsPercent,
                    "damperPercent" to a.damperPercent, "frequencyHz" to a.frequencyHz,
                    "gainMode" to a.gainMode,
                ).filterValues { it != null }
            },
        ).filterValues { it != null }
    }
    i.personal?.let {
        m["personal"] = linkedMapOf(
            "gainOffsetPoints" to it.gainOffsetPoints, "scope" to it.scope.name.lowercase())
    }
    i.provenance?.let {
        m["provenance"] = linkedMapOf(
            "profileConfidence" to it.profileConfidence, "basisEs" to it.basisEs,
            "pendingCodes" to it.pendingCodes)
    }
    if (i.informative.isNotEmpty())
        m["informative"] = linkedMapOf<String, Any?>("apply" to false) +
            i.informative.filterKeys { it != "apply" }
    if (i.extensions.isNotEmpty()) m["extensions"] = i.extensions
    i.notes?.let { m["notes"] = it }
    return m
}

// ---------------------------------------------------------------------------
// Parseo y validación (esquema + reglas semánticas)
// ---------------------------------------------------------------------------

private val ID_REGEX = Regex("^(ac|acc|preset):[a-z0-9][a-z0-9:_-]{1,120}$")

private fun parseExport(json: String): Pair<Int, List<PresetItem>> {
    val root = JsonParser(json).parse() as? Map<*, *>
        ?: throw PresetStoreException("El archivo no es un objeto JSON.")
    @Suppress("UNCHECKED_CAST")
    val obj = root as Map<String, Any?>
    return when (obj["schema"]) {
        "moza-r3-export" -> parseV2(obj)
        "moza-r3-preset" -> 2 to listOf(migrateV1(obj)) // v1 frente 06 -> v2
        else -> throw PresetStoreException("Esquema desconocido: «${obj["schema"]}».")
    }
}

private fun parseV2(obj: Map<String, Any?>): Pair<Int, List<PresetItem>> {
    rejectUnknown(obj, setOf("schema", "schemaVersion", "kind", "exportedAt", "app", "items"), "sobre")
    val version = reqInt(obj, "schemaVersion", "sobre")
    if (version > PresetStore.SUPPORTED_SCHEMA_VERSION)
        throw PresetStoreException("Versión de esquema $version no soportada; actualiza la app.")
    if (version != 2) throw PresetStoreException("schemaVersion debe ser 2.")
    if (obj["kind"] != "library") throw PresetStoreException("kind debe ser «library».")
    reqString(obj, "exportedAt", "sobre", maxLen = 64)
    (obj["app"] as? Map<*, *>)?.let {
        @Suppress("UNCHECKED_CAST") rejectUnknown(it as Map<String, Any?>,
            setOf("name", "version"), "app")
    }
    val rawItems = obj["items"] as? List<*>
        ?: throw PresetStoreException("Falta la lista «items».")
    if (rawItems.isEmpty() || rawItems.size > PresetStore.MAX_ITEMS)
        throw PresetStoreException("Número de elementos fuera de rango (1..1000).")
    val items = rawItems.map { raw ->
        val m = raw as? Map<*, *> ?: throw PresetStoreException("Elemento no válido en «items».")
        @Suppress("UNCHECKED_CAST") itemFromMap(m as Map<String, Any?>)
    }
    requireUniqueIds(items)
    return version to items
}

private fun requireUniqueIds(items: List<PresetItem>) {
    val dup = items.groupBy { it.id }.entries.firstOrNull { it.value.size > 1 }?.key
    if (dup != null) throw PresetStoreException("Id duplicado en el archivo: «$dup».")
}

private fun itemFromMap(m: Map<String, Any?>): PresetItem {
    rejectUnknown(m, setOf("id", "kind", "name", "component", "source", "game", "favorite",
        "voiceAliases", "car", "base", "inGame", "personal", "provenance",
        "informative", "extensions", "notes"), "elemento")
    val id = reqString(m, "id", "elemento", maxLen = 128)
    val kind = when (reqString(m, "kind", "elemento")) {
        "car-profile" -> PresetKind.CAR_PROFILE
        "preset" -> PresetKind.PRESET
        else -> throw PresetStoreException("kind no válido en «$id».")
    }
    val component = when (reqString(m, "component", "elemento")) {
        "base" -> PresetComponent.BASE; "wheel" -> PresetComponent.WHEEL; "pedals" -> PresetComponent.PEDALS
        else -> throw PresetStoreException("component no válido en «$id».")
    }
    val source = when (reqString(m, "source", "elemento")) {
        "official-r3" -> PresetSource.OFFICIAL_R3; "car-profile" -> PresetSource.CAR_PROFILE
        "user" -> PresetSource.USER; "imported" -> PresetSource.IMPORTED
        else -> throw PresetStoreException("source no válido en «$id».")
    }
    val game = when (val g = m["game"]) {
        null -> null; "AC" -> PresetGame.AC; "ACC" -> PresetGame.ACC
        else -> throw PresetStoreException("game no válido en «$id».")
    }
    val aliases = (m["voiceAliases"] as? List<*>)?.map {
        (it as? String)?.takeIf { s -> s.isNotEmpty() && s.length <= 120 }
            ?: throw PresetStoreException("Alias de voz no válido en «$id».")
    } ?: emptyList()
    if (aliases.size > 12) throw PresetStoreException("Demasiados alias de voz en «$id».")

    val item = PresetItem(
        id = id, kind = kind, name = reqString(m, "name", "elemento", maxLen = 120),
        component = component, source = source, game = game,
        favorite = m["favorite"] as? Boolean ?: false,
        voiceAliases = aliases,
        car = (m["car"] as? Map<*, *>)?.let { @Suppress("UNCHECKED_CAST") carFromMap(it as Map<String, Any?>, id) },
        base = baseFromMap(reqObject(m, "base", id), id),
        inGame = (m["inGame"] as? Map<*, *>)?.let { @Suppress("UNCHECKED_CAST") inGameFromMap(it as Map<String, Any?>, id) },
        personal = (m["personal"] as? Map<*, *>)?.let { raw ->
            @Suppress("UNCHECKED_CAST") val p = raw as Map<String, Any?>
            rejectUnknown(p, setOf("gainOffsetPoints", "scope"), "personal")
            PresetPersonalSettings(
                gainOffsetPoints = optInt(p, "gainOffsetPoints", -30, 20, id) ?: 0,
                scope = when (p["scope"]) {
                    null, "car" -> PresetPersonalScope.CAR; "class" -> PresetPersonalScope.CLASS
                    "global" -> PresetPersonalScope.GLOBAL
                    else -> throw PresetStoreException("scope no válido en «$id».")
                })
        },
        provenance = (m["provenance"] as? Map<*, *>)?.let { raw ->
            @Suppress("UNCHECKED_CAST") val p = raw as Map<String, Any?>
            rejectUnknown(p, setOf("profileConfidence", "basisEs", "pendingCodes"), "provenance")
            val codes = (p["pendingCodes"] as? List<*>)?.map { it as? String
                ?: throw PresetStoreException("pendingCodes no válido en «$id».") } ?: emptyList()
            val allowed = setOf("angle_semantics", "ac_1to1_unvalidated",
                "acc_softlock_unvalidated", "lock_low_confidence")
            if (!allowed.containsAll(codes))
                throw PresetStoreException("pendingCodes desconocido en «$id».")
            PresetProvenance(reqEnum(p, "profileConfidence", setOf("alta", "media", "baja"), id),
                reqString(p, "basisEs", "provenance", maxLen = 2000), codes)
        },
        informative = (m["informative"] as? Map<*, *>)?.let { raw ->
            @Suppress("UNCHECKED_CAST") val inf = raw as Map<String, Any?>
            if (inf["apply"] != false)
                throw PresetStoreException("informative.apply debe ser false en «$id».")
            inf.filterKeys { it != "apply" }.also { values ->
                if (values.values.any { it !is String && it !is Number && it !is Boolean && it != null })
                    throw PresetStoreException("informative solo admite valores simples en «$id».")
            }
        } ?: emptyMap(),
        extensions = (m["extensions"] as? Map<*, *>)?.let {
            @Suppress("UNCHECKED_CAST") it as Map<String, Any?> } ?: emptyMap(),
        notes = optString(m, "notes", maxLen = 2000, id),
    )
    validatePresetItem(item)
    return item
}

private fun carFromMap(m: Map<String, Any?>, id: String): PresetCarInfo {
    rejectUnknown(m, setOf("name", "classCategory", "lockDegreesTotal", "lockConfidence",
        "lockSourceUrl", "angleMode", "angleSendMode", "steeringEffortEs", "effortLevel1To6"), "car")
    val url = optString(m, "lockSourceUrl", maxLen = 500, id)
    if (url != null && !url.startsWith("https://"))
        throw PresetStoreException("lockSourceUrl debe ser https en «$id».")
    return PresetCarInfo(
        name = reqString(m, "name", "car", maxLen = 120),
        classCategory = reqString(m, "classCategory", "car", maxLen = 60),
        lockDegreesTotal = reqInt(m, "lockDegreesTotal", "car", 90, 1800),
        lockConfidence = reqEnum(m, "lockConfidence",
            setOf("alta", "media", "media_corroborada", "baja"), id),
        lockSourceUrl = url,
        angleMode = reqEnum(m, "angleMode",
            setOf("car_capped_900_unvalidated", "soft_lock_game_900"), id),
        angleSendMode = optEnum(m, "angleSendMode", setOf("pending", "per_side", "total"), id) ?: "pending",
        steeringEffortEs = optEnum(m, "steeringEffortEs",
            setOf("blando", "medio", "medio-duro", "duro", "muy duro"), id),
        effortLevel1To6 = optInt(m, "effortLevel1To6", 1, 6, id),
    )
}

private fun baseFromMap(m: Map<String, Any?>, id: String): PresetBaseSettings {
    rejectUnknown(m, setOf("steeringAngleDegreesTotal", "gameSteeringAngleDegreesTotal",
        "ffbPercent", "maximumTorquePercent", "naturalInertia", "damperPercent",
        "frictionPercent", "springPercent", "maxSteeringSpeed",
        "speedDependentDampingPercent", "equalizer", "ffbCurve", "ffbReversed",
        "safeDriving", "softLimit"), "base")
    val eq = intList(m["equalizer"], "equalizer", id)
    if (eq.size !in 5..6 || eq.any { it !in 0..250 })
        throw PresetStoreException("equalizer fuera de rango en «$id» (5-6 valores, 0..250).")
    val curve = m["ffbCurve"]?.let { intList(it, "ffbCurve", id) }
    if (curve != null && (curve.size != 9 || curve.any { it !in 0..100 }))
        throw PresetStoreException("ffbCurve fuera de rango en «$id» (9 valores, 0..100).")
    val soft = (m["softLimit"] as? Map<*, *>)?.let {
        @Suppress("UNCHECKED_CAST") val s = it as Map<String, Any?>
        rejectUnknown(s, setOf("stiffness", "gameForceStrength"), "softLimit")
        optInt(s, "stiffness", 0, 100, id) to optInt(s, "gameForceStrength", 0, 100, id)
    }
    return PresetBaseSettings(
        steeringAngleDegreesTotal = reqInt(m, "steeringAngleDegreesTotal", "base", 90, 900),
        gameSteeringAngleDegreesTotal = reqInt(m, "gameSteeringAngleDegreesTotal", "base", 90, 900),
        ffbPercent = reqInt(m, "ffbPercent", "base", 0, 100),
        maximumTorquePercent = reqInt(m, "maximumTorquePercent", "base", 0, 100),
        naturalInertia = reqInt(m, "naturalInertia", "base", 100, 500),
        damperPercent = reqInt(m, "damperPercent", "base", 0, 100),
        frictionPercent = reqInt(m, "frictionPercent", "base", 0, 100),
        springPercent = reqInt(m, "springPercent", "base", 0, 100),
        maxSteeringSpeed = optInt(m, "maxSteeringSpeed", 10, 200, id),
        speedDependentDampingPercent = optInt(m, "speedDependentDampingPercent", 0, 100, id),
        equalizer = eq, ffbCurve = curve,
        ffbReversed = m["ffbReversed"] as? Boolean
            ?: throw PresetStoreException("Falta ffbReversed en «$id»."),
        safeDriving = m["safeDriving"] as? Boolean
            ?: throw PresetStoreException("Falta safeDriving en «$id»."),
        softLimitStiffness = soft?.first, softLimitGameForceStrength = soft?.second,
    )
}

private fun inGameFromMap(m: Map<String, Any?>, id: String): PresetInGameSettings {
    rejectUnknown(m, setOf("gainPercent", "steerLockDegrees", "brakeGamma", "kerbPercent",
        "roadPercent", "slipPercent", "understeer", "acc"), "inGame")
    val gamma = (m["brakeGamma"] as? Number)?.toDouble()
        ?: throw PresetStoreException("Falta brakeGamma en «$id».")
    if (gamma !in 1.0..3.5) throw PresetStoreException("brakeGamma fuera de rango en «$id».")
    return PresetInGameSettings(
        gainPercent = reqInt(m, "gainPercent", "inGame", 0, 100),
        steerLockDegrees = reqInt(m, "steerLockDegrees", "inGame", 90, 900),
        brakeGamma = gamma,
        kerbPercent = optInt(m, "kerbPercent", 0, 100, id),
        roadPercent = optInt(m, "roadPercent", 0, 100, id),
        slipPercent = optInt(m, "slipPercent", 0, 100, id),
        understeer = optEnum(m, "understeer", setOf("off", "on"), id),
        acc = (m["acc"] as? Map<*, *>)?.let { raw ->
            @Suppress("UNCHECKED_CAST") val a = raw as Map<String, Any?>
            rejectUnknown(a, setOf("steerLinearity", "minimumForcePercent",
                "dynamicDampingPercent", "roadEffectsPercent", "damperPercent",
                "frequencyHz", "gainMode"), "inGame.acc")
            val lin = (a["steerLinearity"] as? Number)?.toDouble()
            if (lin != null && lin !in 0.5..2.0)
                throw PresetStoreException("steerLinearity fuera de rango en «$id».")
            PresetAccInGame(lin, optInt(a, "minimumForcePercent", 0, 100, id),
                optInt(a, "dynamicDampingPercent", 0, 100, id),
                optInt(a, "roadEffectsPercent", 0, 100, id),
                optInt(a, "damperPercent", 0, 2, id),
                optInt(a, "frequencyHz", 50, 1000, id),
                optEnum(a, "gainMode", setOf("per_class", "global_80"), id))
        },
    )
}

/** Validación semántica común a importar y a guardar desde la UI/voz. */
fun validatePresetItem(item: PresetItem) {
    if (!ID_REGEX.matches(item.id))
        throw PresetStoreException("Id no válido: «${item.id}».")
    if (item.name.isBlank() || item.name.length > 120 || item.name.any { it.isISOControl() })
        throw PresetStoreException("Nombre no válido en «${item.id}».")
    if (item.kind == PresetKind.CAR_PROFILE &&
        (item.game == null || item.car == null || item.inGame == null || item.provenance == null))
        throw PresetStoreException("Perfil de coche incompleto en «${item.id}» (game/car/inGame/provenance).")
    // Coherencia juego/ángulo: se rechaza, no se corrige en silencio.
    when (item.game) {
        PresetGame.ACC -> {
            if (item.car?.angleMode != "soft_lock_game_900" ||
                item.base.steeringAngleDegreesTotal != 900 ||
                item.base.gameSteeringAngleDegreesTotal != 900)
                throw PresetStoreException(
                    "ACC exige soft-lock con base y juego a 900° en «${item.id}».")
        }
        PresetGame.AC -> {
            val expected = min(item.car?.lockDegreesTotal ?: 900, 900)
            if (item.car?.angleMode != "car_capped_900_unvalidated" ||
                item.base.steeringAngleDegreesTotal != expected)
                throw PresetStoreException(
                    "AC exige ángulo de base min(lock,900)=$expected° en «${item.id}».")
        }
        null -> Unit
    }
    if (item.game != null && item.base.ffbReversed)
        throw PresetStoreException("ffbReversed debe ser false en AC/ACC («${item.id}»).")
    // safeDriving=false es válido en archivo; aplicarlo exige confirmación
    // explícita en la capa de aplicación, no aquí.
    item.personal?.let {
        if (it.gainOffsetPoints !in -30..20)
            throw PresetStoreException("gainOffsetPoints fuera de rango en «${item.id}».")
    }
}

/** Migración pura v1 (frente 06) -> v2, sin tocar biblioteca ni hardware. */
private fun migrateV1(m: Map<String, Any?>): PresetItem {
    if ((m["schemaVersion"] as? Number)?.toInt() != 1)
        throw PresetStoreException("Versión v1 no reconocida.")
    val game = when (m["game"]) { "AC" -> PresetGame.AC; "ACC" -> PresetGame.ACC; else -> null }
    val rawId = m["id"] as? String ?: throw PresetStoreException("Falta id en el preset v1.")
    val id = when {
        ID_REGEX.matches(rawId) -> rawId
        game != null -> "${game.name.lowercase()}:$rawId"
        else -> "preset:base:$rawId"
    }
    val carRaw = m["car"] as? Map<*, *>
    @Suppress("UNCHECKED_CAST") val carMap = carRaw as? Map<String, Any?>
    val lock = (carMap?.get("steeringLockDegreesTotal") as? Number)?.toInt()
    val baseRaw = m["base"] as? Map<*, *> ?: throw PresetStoreException("Falta base en el preset v1.")
    @Suppress("UNCHECKED_CAST") val b = baseRaw as Map<String, Any?>
    fun bi(key: String, def: Int? = null): Int? = (b[key] as? Number)?.toInt() ?: def
    val inGameRaw = m["inGame"] as? Map<*, *>
    @Suppress("UNCHECKED_CAST") val g = inGameRaw as? Map<String, Any?> ?: emptyMap()
    val personalRaw = m["personal"] as? Map<*, *>
    @Suppress("UNCHECKED_CAST") val p = personalRaw as? Map<String, Any?>
    val informativeRaw = m["informative"] as? Map<*, *>
    @Suppress("UNCHECKED_CAST") val inf = informativeRaw as? Map<String, Any?> ?: emptyMap()

    val item = PresetItem(
        id = id,
        kind = if (game != null && carMap != null) PresetKind.CAR_PROFILE else PresetKind.PRESET,
        name = m["name"] as? String ?: throw PresetStoreException("Falta name en el preset v1."),
        component = PresetComponent.BASE, source = PresetSource.IMPORTED, game = game,
        voiceAliases = (m["voiceAliases"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
        car = if (carMap != null && lock != null) PresetCarInfo(
            name = carMap["name"] as? String ?: "",
            classCategory = carMap["class"] as? String ?: "GT",
            lockDegreesTotal = lock,
            lockConfidence = carMap["lockConfidence"] as? String ?: "media",
            angleMode = if (game == PresetGame.ACC) "soft_lock_game_900" else "car_capped_900_unvalidated",
            angleSendMode = "pending",
        ) else null,
        base = PresetBaseSettings(
            steeringAngleDegreesTotal = bi("steeringAngleDegreesTotal")
                ?: throw PresetStoreException("Falta ángulo en el preset v1."),
            gameSteeringAngleDegreesTotal = bi("gameSteeringAngleDegreesTotal")
                ?: bi("steeringAngleDegreesTotal")!!,
            ffbPercent = bi("gameFfbPercent") ?: bi("ffbPercent") ?: 100,
            maximumTorquePercent = bi("maximumTorquePercent") ?: 100,
            naturalInertia = bi("naturalInertia") ?: 300,
            damperPercent = bi("damper") ?: bi("damperPercent") ?: 20,
            frictionPercent = bi("friction") ?: bi("frictionPercent") ?: 15,
            springPercent = bi("spring") ?: bi("springPercent") ?: 0,
            maxSteeringSpeed = bi("maxSteeringSpeed"),
            equalizer = intList(b["equalizer"] ?: listOf(100, 100, 100, 100, 100), "equalizer", id),
            ffbReversed = b["ffbReversed"] as? Boolean ?: false,
            safeDriving = b["safeDriving"] as? Boolean ?: true,
        ),
        inGame = if (game != null) PresetInGameSettings(
            gainPercent = bi("gameGainPercent") ?: 80,
            steerLockDegrees = (g["steerLockDegrees"] as? Number)?.toInt()
                ?: if (game == PresetGame.ACC) 900 else min(lock ?: 900, 900),
            brakeGamma = (g["brakeGamma"] as? Number)?.toDouble() ?: 1.5,
            acc = if (game == PresetGame.ACC) PresetAccInGame(
                steerLinearity = (g["linearity"] as? Number)?.toDouble(),
                minimumForcePercent = (g["minimumForcePercent"] as? Number)?.toInt(),
                dynamicDampingPercent = (g["dynamicDampingPercent"] as? Number)?.toInt(),
                roadEffectsPercent = (g["roadEffectsPercent"] as? Number)?.toInt(),
            ) else null,
        ) else null,
        personal = p?.let {
            PresetPersonalSettings(
                gainOffsetPoints = (it["hardnessOffsetPoints"] as? Number)?.toInt() ?: 0,
                scope = when (it["scope"]) {
                    "class" -> PresetPersonalScope.CLASS; "global" -> PresetPersonalScope.GLOBAL
                    else -> PresetPersonalScope.CAR
                })
        },
        provenance = if (game != null) PresetProvenance("media",
            "Migrado desde formato v1 (frente 06).", listOf("angle_semantics")) else null,
        informative = inf.filterKeys { it != "apply" },
        notes = m["notes"] as? String,
    )
    validatePresetItem(item)
    return item
}

// -- Ayudantes de validación -------------------------------------------------

private fun rejectUnknown(m: Map<String, Any?>, allowed: Set<String>, where: String) {
    val unknown = m.keys - allowed
    if (unknown.isNotEmpty())
        throw PresetStoreException("Campo desconocido en $where: «${unknown.first()}».")
}

private fun reqObject(m: Map<String, Any?>, key: String, id: String): Map<String, Any?> {
    val v = m[key] as? Map<*, *> ?: throw PresetStoreException("Falta «$key» en «$id».")
    @Suppress("UNCHECKED_CAST") return v as Map<String, Any?>
}

private fun reqString(m: Map<String, Any?>, key: String, where: String, maxLen: Int = 200): String {
    val v = m[key] as? String ?: throw PresetStoreException("Falta «$key» en $where.")
    if (v.isEmpty() || v.length > maxLen || v.any { it.isISOControl() })
        throw PresetStoreException("«$key» no válido en $where.")
    return v
}

private fun optString(m: Map<String, Any?>, key: String, maxLen: Int, id: String): String? {
    val v = m[key] ?: return null
    val s = v as? String ?: throw PresetStoreException("«$key» debe ser texto en «$id».")
    if (s.length > maxLen || s.any { it.isISOControl() })
        throw PresetStoreException("«$key» no válido en «$id».")
    return s
}

private fun reqInt(m: Map<String, Any?>, key: String, where: String,
                   minV: Int = Int.MIN_VALUE, maxV: Int = Int.MAX_VALUE): Int {
    val v = (m[key] as? Number)?.toDouble()
        ?: throw PresetStoreException("Falta «$key» en $where.")
    if (v % 1.0 != 0.0 || v < minV || v > maxV)
        throw PresetStoreException("«$key» fuera de rango en $where ($minV..$maxV).")
    return v.toInt()
}

private fun optInt(m: Map<String, Any?>, key: String, minV: Int, maxV: Int, id: String): Int? {
    if (m[key] == null) return null
    return reqInt(m, key, "«$id»", minV, maxV)
}

private fun reqEnum(m: Map<String, Any?>, key: String, allowed: Set<String>, id: String): String {
    val v = m[key] as? String ?: throw PresetStoreException("Falta «$key» en «$id».")
    if (v !in allowed) throw PresetStoreException("«$key» no válido en «$id»: «$v».")
    return v
}

private fun optEnum(m: Map<String, Any?>, key: String, allowed: Set<String>, id: String): String? {
    if (m[key] == null) return null
    return reqEnum(m, key, allowed, id)
}

private fun intList(v: Any?, key: String, id: String): List<Int> {
    val list = v as? List<*> ?: throw PresetStoreException("«$key» debe ser una lista en «$id».")
    return list.map {
        val n = (it as? Number)?.toDouble()
            ?: throw PresetStoreException("«$key» contiene un valor no numérico en «$id».")
        if (n % 1.0 != 0.0) throw PresetStoreException("«$key» debe contener enteros en «$id».")
        n.toInt()
    }
}

// ---------------------------------------------------------------------------
// JSON mínimo: parser estricto + serializador determinista
// ---------------------------------------------------------------------------

private class JsonParser(private val text: String) {
    private var pos = 0

    fun parse(): Any? {
        val value = readValue(0)
        skipWs()
        if (pos != text.length) fail("contenido extra tras el JSON")
        return value
    }

    private fun fail(msg: String): Nothing =
        throw PresetStoreException("JSON no válido ($msg, posición $pos).")

    private fun skipWs() { while (pos < text.length && text[pos] in " \t\n\r") pos++ }

    private fun readValue(depth: Int): Any? {
        if (depth > 64) fail("demasiada anidación")
        skipWs()
        if (pos >= text.length) fail("fin inesperado")
        return when (text[pos]) {
            '{' -> readObject(depth)
            '[' -> readArray(depth)
            '"' -> readString()
            't' -> readLiteral("true", true)
            'f' -> readLiteral("false", false)
            'n' -> readLiteral("null", null)
            else -> readNumber()
        }
    }

    private fun readObject(depth: Int): Map<String, Any?> {
        pos++ // {
        val map = LinkedHashMap<String, Any?>()
        skipWs()
        if (pos < text.length && text[pos] == '}') { pos++; return map }
        while (true) {
            skipWs()
            if (pos >= text.length || text[pos] != '"') fail("se esperaba una clave")
            val key = readString()
            if (map.containsKey(key)) fail("clave duplicada «$key»")
            skipWs()
            if (pos >= text.length || text[pos] != ':') fail("se esperaba ':'")
            pos++
            map[key] = readValue(depth + 1)
            skipWs()
            when {
                pos < text.length && text[pos] == ',' -> pos++
                pos < text.length && text[pos] == '}' -> { pos++; return map }
                else -> fail("se esperaba ',' o '}'")
            }
        }
    }

    private fun readArray(depth: Int): List<Any?> {
        pos++ // [
        val list = mutableListOf<Any?>()
        skipWs()
        if (pos < text.length && text[pos] == ']') { pos++; return list }
        while (true) {
            list.add(readValue(depth + 1))
            skipWs()
            when {
                pos < text.length && text[pos] == ',' -> pos++
                pos < text.length && text[pos] == ']' -> { pos++; return list }
                else -> fail("se esperaba ',' o ']'")
            }
        }
    }

    private fun readString(): String {
        pos++ // "
        val sb = StringBuilder()
        while (true) {
            if (pos >= text.length) fail("cadena sin cerrar")
            val c = text[pos++]
            when {
                c == '"' -> return sb.toString()
                c == '\\' -> {
                    if (pos >= text.length) fail("escape incompleto")
                    when (val e = text[pos++]) {
                        '"', '\\', '/' -> sb.append(e)
                        'b' -> sb.append('\b'); 'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > text.length) fail("escape unicode incompleto")
                            val hex = text.substring(pos, pos + 4); pos += 4
                            sb.append(hex.toIntOrNull(16)?.toChar() ?: fail("unicode no válido"))
                        }
                        else -> fail("escape no válido")
                    }
                }
                c.isISOControl() -> fail("carácter de control en cadena")
                else -> sb.append(c)
            }
        }
    }

    private fun readLiteral(word: String, value: Any?): Any? {
        if (!text.startsWith(word, pos)) fail("literal no válido")
        pos += word.length
        return value
    }

    private fun readNumber(): Double {
        val start = pos
        if (pos < text.length && text[pos] == '-') pos++
        while (pos < text.length && text[pos].isDigit()) pos++
        if (pos < text.length && text[pos] == '.') {
            pos++
            while (pos < text.length && text[pos].isDigit()) pos++
        }
        if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
            pos++
            if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
            while (pos < text.length && text[pos].isDigit()) pos++
        }
        return text.substring(start, pos).toDoubleOrNull() ?: fail("número no válido")
    }
}

private object JsonWriter {
    fun write(value: Any?): String {
        val sb = StringBuilder()
        writeValue(sb, value, 0)
        sb.append('\n')
        return sb.toString()
    }

    private fun writeValue(sb: StringBuilder, value: Any?, indent: Int) {
        when (value) {
            null -> sb.append("null")
            is Boolean -> sb.append(value)
            is Int, is Long -> sb.append(value)
            is Double -> sb.append(formatDouble(value))
            is Number -> sb.append(formatDouble(value.toDouble()))
            is String -> writeString(sb, value)
            is Map<*, *> -> {
                if (value.isEmpty()) { sb.append("{}"); return }
                sb.append("{\n")
                val entries = value.entries.toList()
                entries.forEachIndexed { idx, (k, v) ->
                    sb.append("  ".repeat(indent + 1))
                    writeString(sb, k.toString()); sb.append(": ")
                    writeValue(sb, v, indent + 1)
                    if (idx < entries.lastIndex) sb.append(',')
                    sb.append('\n')
                }
                sb.append("  ".repeat(indent)).append('}')
            }
            is List<*> -> {
                if (value.isEmpty()) { sb.append("[]"); return }
                if (value.all { it is Number }) { // listas numéricas en una línea (EQ, curva)
                    sb.append(value.joinToString(", ", "[", "]") {
                        if (it is Double) formatDouble(it) else it.toString() })
                    return
                }
                sb.append("[\n")
                value.forEachIndexed { idx, v ->
                    sb.append("  ".repeat(indent + 1))
                    writeValue(sb, v, indent + 1)
                    if (idx < value.lastIndex) sb.append(',')
                    sb.append('\n')
                }
                sb.append("  ".repeat(indent)).append(']')
            }
            else -> writeString(sb, value.toString())
        }
    }

    private fun formatDouble(d: Double): String =
        if (d == d.toLong().toDouble()) "${d.toLong()}.0" else d.toString()

    private fun writeString(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) when (c) {
            '"' -> sb.append("\\\""); '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n"); '\r' -> sb.append("\\r"); '\t' -> sb.append("\\t")
            '\b' -> sb.append("\\b"); '\u000C' -> sb.append("\\f")
            else -> if (c.isISOControl()) sb.append("\\u%04x".format(c.code)) else sb.append(c)
        }
        sb.append('"')
    }
}
