package com.alberto.mozar3.data

import android.content.Context
import com.alberto.mozar3.voice.CarGame
import com.alberto.mozar3.voice.CarVoiceEntry

/**
 * Carga de los datos empaquetados en `assets/` (integración I3):
 *  - `perfiles-v3.csv`: 232 perfiles por coche (178 AC + 54 ACC), 47 columnas.
 *  - `alias-v3.csv`: 232 alias de voz en español (178 AC + 54 ACC), 21 columnas.
 *
 * Validación dura al cargar (falla con [ProfileFormatException], nunca carga
 * a medias en silencio): conteos exactos 232/178/54 en ambos archivos, IDs
 * únicos, cabeceras esperadas y cruce completo perfil <-> alias
 * (`profile_id` "ac:slug" == `profile_key`/`car_id` "ac-slug").
 *
 * Adaptación v3 -> modelo v2: [CarProfileCsv] espera `schema_version=2` y no
 * conoce el código pendiente `acc_frequency_unconfirmed` de la v3. Aquí se
 * adapta el texto en memoria (versión 3 -> 2 y ese código fuera de
 * `pending_codes`) SOLO para reutilizar su parseo/validación; las columnas
 * nuevas de la v3 no se pierden: quedan en [ProfileV3Extras] por coche.
 */
object AssetDataLoader {

    const val PROFILES_ASSET = "perfiles-v3.csv"
    const val ALIASES_ASSET = "alias-v3.csv"

    const val EXPECTED_TOTAL = 232
    const val EXPECTED_AC = 178
    const val EXPECTED_ACC = 54

    /** Columnas nuevas de la v3 que el modelo v2 no representa. */
    data class ProfileV3Extras(
        val profileId: String,
        /** Códigos pendientes tal cual vienen en la v3, incluido
         *  `acc_frequency_unconfirmed` (no existe en el enum v2). */
        val pendingCodesRaw: List<String>,
        /** Frecuencia ACC sugerida (400 Hz) SOLO si el menú Xbox la ofrece. */
        val accFrequencyHzSuggested: Int?,
        val accFrequencyCondition: String?,
        val userGainOffsetMinPct: Int,
        val userGainOffsetMaxPct: Int,
        val effortLevelRule: String,
    )

    data class LoadedAssets(
        val profiles: List<CarProfile>,
        val voiceEntries: List<CarVoiceEntry>,
        val extrasByProfileId: Map<String, ProfileV3Extras>,
    ) {
        val acCount: Int get() = profiles.count { it.game == Game.AC }
        val accCount: Int get() = profiles.count { it.game == Game.ACC }
    }

    /** Lee ambos CSV desde assets y los valida. Llamar fuera del hilo UI. */
    fun load(context: Context): LoadedAssets {
        val profilesText = context.assets.open(PROFILES_ASSET)
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        val aliasesText = context.assets.open(ALIASES_ASSET)
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        return parse(profilesText, aliasesText)
    }

    /** Parseo puro (probable en tests JVM sin Android). */
    fun parse(profilesCsv: String, aliasesCsv: String): LoadedAssets {
        val profileRows = rowsAsMaps(profilesCsv, "perfiles-v3.csv")
        val aliasRows = rowsAsMaps(aliasesCsv, "alias-v3.csv")

        checkCounts("perfiles-v3.csv", profileRows.map { it.req("game") })
        checkCounts("alias-v3.csv", aliasRows.map { it.req("game") })

        // --- Perfiles: extras v3 + adaptación al parser v2 -----------------
        val extras = profileRows.associate { row ->
            val id = row.req("profile_id")
            require(row.req("schema_version") == "3") {
                "perfiles-v3.csv: schema_version != 3 en $id"
            }
            id to ProfileV3Extras(
                profileId = id,
                pendingCodesRaw = row.opt("pending_codes")
                    ?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() }
                    ?: emptyList(),
                accFrequencyHzSuggested = row.opt("acc_frequency_hz_suggested")?.toIntOrNull(),
                accFrequencyCondition = row.opt("acc_frequency_condition"),
                userGainOffsetMinPct = row.req("user_gain_offset_min_pct").toIntOrNull()
                    ?: throw ProfileFormatException("user_gain_offset_min_pct no entero en $id"),
                userGainOffsetMaxPct = row.req("user_gain_offset_max_pct").toIntOrNull()
                    ?: throw ProfileFormatException("user_gain_offset_max_pct no entero en $id"),
                effortLevelRule = row.req("effort_level_rule"),
            )
        }
        require(extras.size == EXPECTED_TOTAL) {
            "perfiles-v3.csv: profile_id duplicados (${extras.size} únicos de $EXPECTED_TOTAL)"
        }

        val profiles = CarProfileCsv.parse(adaptProfilesV3ToV2(profilesCsv))
        require(profiles.size == EXPECTED_TOTAL) {
            "Perfiles parseados: ${profiles.size}, esperados $EXPECTED_TOTAL"
        }
        require(profiles.count { it.game == Game.AC } == EXPECTED_AC) { "AC != $EXPECTED_AC" }
        require(profiles.count { it.game == Game.ACC } == EXPECTED_ACC) { "ACC != $EXPECTED_ACC" }

        // --- Alias de voz ---------------------------------------------------
        val voiceEntries = aliasRows.map { row ->
            val game = when (row.req("game")) {
                "Assetto Corsa" -> CarGame.AC
                "Assetto Corsa Competizione" -> CarGame.ACC
                else -> throw ProfileFormatException(
                    "alias-v3.csv: juego desconocido '${row["game"]}'"
                )
            }
            CarVoiceEntry(
                id = row.req("car_id"),
                game = game,
                canonicalAliasEs = row.req("canonical_alias_es"),
                alternativeAliasesEs = row.list("alternative_aliases_es"),
                shortSafeAliasEs = row.opt("short_safe_alias_es"),
                ambiguousAliasesEs = row.list("ambiguous_aliases_es"),
                asrVariantsEs = row.list("asr_variants_es"),
                spokenConfirmationEs = row.req("spoken_confirmation_es"),
                seedFavorite = row.opt("seed_favorite")?.lowercase() in setOf("sí", "si", "true", "1"),
            )
        }
        require(voiceEntries.map { it.id }.toSet().size == EXPECTED_TOTAL) {
            "alias-v3.csv: car_id duplicados"
        }
        require(voiceEntries.count { it.game == CarGame.AC } == EXPECTED_AC) { "Alias AC != $EXPECTED_AC" }
        require(voiceEntries.count { it.game == CarGame.ACC } == EXPECTED_ACC) { "Alias ACC != $EXPECTED_ACC" }

        // --- Cruce perfil <-> alias: ni un coche huérfano ------------------
        val profileKeys = profiles.map { it.id.replace(':', '-') }.toSet()
        val aliasKeys = aliasRows.map { it.req("profile_key") }.toSet()
        require(profileKeys == aliasKeys) {
            "Cruce perfil/alias incompleto: sin alias=${(profileKeys - aliasKeys).take(5)}, " +
                "sin perfil=${(aliasKeys - profileKeys).take(5)}"
        }
        require(voiceEntries.map { it.id }.toSet() == aliasKeys) {
            "alias-v3.csv: car_id != profile_key en alguna fila"
        }

        return LoadedAssets(profiles, voiceEntries, extras)
    }

    // -----------------------------------------------------------------------
    // Internos
    // -----------------------------------------------------------------------

    private fun checkCounts(file: String, games: List<String>) {
        require(games.size == EXPECTED_TOTAL) {
            "$file: ${games.size} filas de datos, esperadas $EXPECTED_TOTAL"
        }
        require(games.count { it == "Assetto Corsa" } == EXPECTED_AC) {
            "$file: AC != $EXPECTED_AC"
        }
        require(games.count { it == "Assetto Corsa Competizione" } == EXPECTED_ACC) {
            "$file: ACC != $EXPECTED_ACC"
        }
    }

    private fun rowsAsMaps(csvText: String, file: String): List<Map<String, String>> {
        val rows = CarProfileCsv.parseCsvRows(csvText)
            .filter { row -> row.any { it.isNotBlank() } }
        require(rows.size >= 2) { "$file: sin filas de datos" }
        val header = rows.first().map { it.trim() }
        require(header.none { it.isEmpty() }) { "$file: cabecera con columna vacía" }
        require(header.toSet().size == header.size) { "$file: cabecera con columnas duplicadas" }
        return rows.drop(1).mapIndexed { index, row ->
            require(row.size == header.size) {
                "$file fila ${index + 2}: ${row.size} celdas, esperadas ${header.size}"
            }
            header.zip(row).toMap()
        }
    }

    /**
     * Reescribe el CSV v3 a la forma que entiende [CarProfileCsv] (v2):
     * `schema_version` 3 -> 2 y fuera `acc_frequency_unconfirmed` de
     * `pending_codes` (conservado en [ProfileV3Extras.pendingCodesRaw]).
     * Las demás columnas v3 extra las ignora el parser v2 por nombre.
     */
    private fun adaptProfilesV3ToV2(csvText: String): String {
        val rows = CarProfileCsv.parseCsvRows(csvText)
            .filter { row -> row.any { it.isNotBlank() } }
        val header = rows.first().map { it.trim() }
        val schemaIdx = header.indexOf("schema_version")
        val pendingIdx = header.indexOf("pending_codes")
        require(schemaIdx >= 0 && pendingIdx >= 0) {
            "perfiles-v3.csv: faltan schema_version/pending_codes"
        }
        val adapted = rows.mapIndexed { index, row ->
            if (index == 0) return@mapIndexed row
            row.mapIndexed { col, cell ->
                when (col) {
                    schemaIdx -> "2"
                    pendingIdx -> cell.split(';')
                        .map { it.trim() }
                        .filter { it.isNotEmpty() && it != "acc_frequency_unconfirmed" }
                        .joinToString(";")
                    else -> cell
                }
            }
        }
        return adapted.joinToString("\n") { row -> row.joinToString(",") { csvCell(it) } }
    }

    private fun csvCell(cell: String): String =
        if (cell.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + cell.replace("\"", "\"\"") + "\""
        } else {
            cell
        }

    private fun Map<String, String>.req(key: String): String =
        this[key]?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw ProfileFormatException("Columna '$key' vacía o ausente")

    private fun Map<String, String>.opt(key: String): String? =
        this[key]?.trim()?.takeIf { it.isNotEmpty() }

    /** Listas del CSV de alias separadas por ';'. */
    private fun Map<String, String>.list(key: String): List<String> =
        opt(key)?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
}
