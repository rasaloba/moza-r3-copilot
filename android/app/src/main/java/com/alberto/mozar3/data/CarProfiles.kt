package com.alberto.mozar3.data

import java.text.Normalizer

/**
 * Perfiles de coche v2 para el Moza R3 (AC / ACC en Xbox).
 *
 * Invariantes (research-20/wave2-perfiles-v2.md, wave2-json-schema.md,
 * wave3-perfiles-validacion.md):
 *  - Ángulos siempre en grados TOTALES; el aplicado se deriva, no se confía
 *    en el archivo: AC = min(lock, 900), ACC = 900 (soft-lock del juego).
 *  - `angleSendMode = PENDING` hasta validar en el R3 real si el cable
 *    espera total o por lado; cambiarlo es ajuste global, no de cada perfil.
 *  - Moza FFB/par al 100 % en perfiles por coche: la dureza relativa vive
 *    una sola vez en la ganancia del juego. La personalización
 *    "más duro / más blando" desplaza esa ganancia, nunca reescribe la base.
 *  - `inGame` es guía para Alberto en Xbox: se muestra/lee, no se escribe.
 *  - Campos sin comando confirmado (filtro FFB, sensibilidad de carretera)
 *    van en [InformativeSettings] con `apply = false` y jamás entran en un
 *    plan de escritura BLE.
 *  - Sin dependencias externas: CSV (RFC 4180) y JSON v2 se parsean aquí,
 *    así el código vale igual en Android y en tests JVM puros.
 */

// ---------------------------------------------------------------------------
// Enumeraciones
// ---------------------------------------------------------------------------

enum class Game(val code: String, val displayNameEs: String) {
    AC("AC", "Assetto Corsa"),
    ACC("ACC", "Assetto Corsa Competizione");

    companion object {
        /** Acepta "AC"/"ACC" (JSON) y los nombres largos del CSV v2. */
        fun fromRaw(raw: String): Game = when (raw.trim()) {
            "AC", "Assetto Corsa" -> AC
            "ACC", "Assetto Corsa Competizione" -> ACC
            else -> throw ProfileFormatException("Juego desconocido: '$raw'")
        }
    }
}

enum class AngleMode(val raw: String) {
    CAR_CAPPED_900_UNVALIDATED("car_capped_900_unvalidated"),
    SOFT_LOCK_GAME_900("soft_lock_game_900");

    companion object {
        fun fromRaw(raw: String): AngleMode =
            entries.firstOrNull { it.raw == raw.trim() }
                ?: throw ProfileFormatException("angle_mode desconocido: '$raw'")
    }
}

enum class AngleSendMode(val raw: String) {
    PENDING("pending"), PER_SIDE("per_side"), TOTAL("total");

    companion object {
        fun fromRaw(raw: String): AngleSendMode =
            entries.firstOrNull { it.raw == raw.trim() }
                ?: throw ProfileFormatException("angle_send_mode desconocido: '$raw'")
    }
}

enum class Confidence(val raw: String) {
    ALTA("alta"), MEDIA("media"), MEDIA_CORROBORADA("media_corroborada"), BAJA("baja");

    companion object {
        fun fromRaw(raw: String): Confidence =
            entries.firstOrNull { it.raw == raw.trim() }
                ?: throw ProfileFormatException("Confianza desconocida: '$raw'")
    }
}

enum class SteeringEffort(val rawEs: String) {
    BLANDO("blando"), MEDIO("medio"), MEDIO_DURO("medio-duro"),
    DURO("duro"), MUY_DURO("muy duro");

    companion object {
        fun fromRaw(raw: String): SteeringEffort =
            entries.firstOrNull { it.rawEs == raw.trim() }
                ?: throw ProfileFormatException("Esfuerzo desconocido: '$raw'")
    }
}

enum class OffsetScope(val raw: String) {
    CAR("car"), CLASS("class"), GLOBAL("global");

    companion object {
        fun fromRaw(raw: String): OffsetScope =
            entries.firstOrNull { it.raw == raw.trim() }
                ?: throw ProfileFormatException("Alcance desconocido: '$raw'")
    }
}

enum class PendingCode(val raw: String) {
    ANGLE_SEMANTICS("angle_semantics"),
    AC_1TO1_UNVALIDATED("ac_1to1_unvalidated"),
    ACC_SOFTLOCK_UNVALIDATED("acc_softlock_unvalidated"),
    LOCK_LOW_CONFIDENCE("lock_low_confidence");

    companion object {
        fun fromRaw(raw: String): PendingCode =
            entries.firstOrNull { it.raw == raw.trim() }
                ?: throw ProfileFormatException("Código pendiente desconocido: '$raw'")
    }
}

enum class AccGainMode(val raw: String) {
    PER_CLASS("per_class"), GLOBAL_80("global_80");

    companion object {
        fun fromRaw(raw: String): AccGainMode =
            entries.firstOrNull { it.raw == raw.trim() }
                ?: throw ProfileFormatException("acc_gain_mode desconocido: '$raw'")
    }
}

class ProfileFormatException(message: String) : IllegalArgumentException(message)

// ---------------------------------------------------------------------------
// Modelo
// ---------------------------------------------------------------------------

/** Ajustes candidatos a BLE en la base. Ángulo en grados totales. */
data class BaseSettings(
    val steeringAngleDegreesTotal: Int,
    val gameSteeringAngleDegreesTotal: Int = steeringAngleDegreesTotal,
    val ffbPercent: Int = 100,
    val maximumTorquePercent: Int = 100,
    val naturalInertia: Int,
    val damperPercent: Int,
    val frictionPercent: Int,
    val springPercent: Int = 0,
    val equalizer: List<Int>,
    val maxSteeringSpeed: Int? = null,
    val speedDependentDampingPercent: Int? = null,
    val ffbCurve: List<Int>? = null,
    val ffbReversed: Boolean = false,
    val safeDriving: Boolean = true,
    val softLimitStiffnessPercent: Int? = null,
    val softLimitGameForcePercent: Int? = null,
) {
    init {
        require(steeringAngleDegreesTotal in 90..900) { "Ángulo base fuera de 90..900: $steeringAngleDegreesTotal" }
        require(gameSteeringAngleDegreesTotal in 90..900) { "Ángulo de juego fuera de 90..900" }
        require(ffbPercent in 0..100 && maximumTorquePercent in 0..100) { "FFB/par fuera de 0..100" }
        require(naturalInertia in 100..500) { "Inercia natural fuera de 100..500: $naturalInertia" }
        require(damperPercent in 0..40 && frictionPercent in 0..35 && springPercent in 0..100) {
            "Damper/fricción de perfil fuera de cap seguro 40/35"
        }
        require(equalizer.size in 5..6 && equalizer.all { it in 0..250 }) {
            "Ecualizador: 5-6 bandas en 0..250, recibido $equalizer"
        }
        require(ffbCurve == null || (ffbCurve.size == 9 && ffbCurve.all { it in 0..100 })) {
            "Curva FFB: 9 puntos en 0..100"
        }
    }
}

data class AccInGameSettings(
    val steerLinearity: Double = 1.0,
    val minimumForcePercent: Int = 0,
    val dynamicDampingPercent: Int = 100,
    val roadEffectsPercent: Int = 5,
    val damperPercent: Int = 0,
    /** Sugerido, no dato del coche: "400 Hz si el menú Xbox lo ofrece". */
    val frequencyHzSuggested: Int? = 400,
    val gainMode: AccGainMode = AccGainMode.PER_CLASS,
) {
    init {
        require(steerLinearity in 0.5..2.0) { "Linealidad ACC fuera de 0,5..2,0" }
        require(minimumForcePercent in 0..100 && dynamicDampingPercent in 0..100 &&
            roadEffectsPercent in 0..100) { "Porcentajes ACC fuera de 0..100" }
        require(damperPercent in 0..2) { "Damper ACC fuera de 0..2" }
    }
}

/**
 * Ajustes DENTRO del juego: guía para poner a mano en Xbox.
 * La app los muestra y los lee por voz; nunca los escribe en la consola.
 */
data class InGameSettings(
    val gainPercent: Int,
    val steerLockDegrees: Int,
    val brakeGamma: Double = 1.50,
    // Solo AC (null en ACC):
    val kerbPercent: Int? = null,
    val roadPercent: Int? = null,
    val slipPercent: Int? = null,
    val understeerOn: Boolean? = null,
    // Solo ACC (null en AC):
    val acc: AccInGameSettings? = null,
) {
    init {
        require(gainPercent in 0..100) { "Gain fuera de 0..100: $gainPercent" }
        require(steerLockDegrees in 90..900) { "Steer lock fuera de 90..900" }
        require(brakeGamma in 1.0..3.5) { "Brake Gamma fuera de 1,0..3,5: $brakeGamma" }
        listOf(kerbPercent, roadPercent, slipPercent).forEach {
            require(it == null || it in 0..100) { "Kerb/Road/Slip fuera de 0..100" }
        }
    }
}

/** Personalización "más duro / más blando": desplazamiento de ganancia. */
data class Personalization(
    val gainOffsetPoints: Int = 0,
    val scope: OffsetScope = OffsetScope.CAR,
) {
    init {
        // Rango fijado por el schema JSON v2 (-30..+20). Ojo: 19-perfiles-v2
        // decía -20..+20; manda el schema (ver informe 06). Un solo rango.
        require(gainOffsetPoints in MIN_OFFSET..MAX_OFFSET) {
            "Offset fuera de $MIN_OFFSET..$MAX_OFFSET: $gainOffsetPoints"
        }
    }

    companion object {
        const val MIN_OFFSET = -30
        const val MAX_OFFSET = 20
    }
}

data class Provenance(
    val profileConfidence: Confidence,
    val basisEs: String,
    val pendingCodes: List<PendingCode> = emptyList(),
)

/** Datos sin comando confirmado: informativos, jamás aplicables por BLE. */
data class InformativeSettings(
    val gameForceFeedbackFilter: Int? = null,
    val roadSensitivity0To10: Int? = null,
) {
    val apply: Boolean = false
}

data class CarProfile(
    val id: String, // "ac:<slug>" / "acc:<slug>", estable entre versiones
    val game: Game,
    val carName: String,
    val classCategory: String,
    val lockDegreesTotal: Int,
    val lockConfidence: Confidence,
    val lockSourceUrl: String?,
    val angleMode: AngleMode,
    val angleSendMode: AngleSendMode = AngleSendMode.PENDING,
    val steeringEffort: SteeringEffort,
    val effortLevel1To6: Int,
    val relativeFfbLevel: String? = null,
    val base: BaseSettings,
    val inGame: InGameSettings,
    val personal: Personalization = Personalization(),
    val provenance: Provenance,
    val informative: InformativeSettings = InformativeSettings(),
    val voiceAliases: List<String> = emptyList(),
    val favorite: Boolean = false,
    val notes: String? = null,
) {
    /** Ángulo que debe llevar la base, derivado: nunca se fía del archivo. */
    val appliedDegreesTotal: Int
        get() = when (game) {
            Game.AC -> minOf(lockDegreesTotal, 900)
            Game.ACC -> 900
        }

    init {
        require(Regex("^(ac|acc):[a-z0-9][a-z0-9:_-]{1,120}$").matches(id)) { "ID inválido: $id" }
        require(id.startsWith(game.code.lowercase() + ":")) { "ID $id no cuadra con el juego $game" }
        require(carName.isNotBlank() && classCategory.isNotBlank()) { "Coche/clase vacíos en $id" }
        require(lockDegreesTotal in 90..1800) { "Lock fuera de 90..1800 en $id: $lockDegreesTotal" }
        require(effortLevel1To6 in 1..6) { "Nivel de esfuerzo fuera de 1..6 en $id" }
        require(lockSourceUrl == null || lockSourceUrl.startsWith("https://")) {
            "URL de fuente no https en $id"
        }
        // Coherencia juego/ángulo (reglas semánticas del schema v2): se
        // rechaza con motivo, no se corrige en silencio.
        when (game) {
            Game.ACC -> {
                require(angleMode == AngleMode.SOFT_LOCK_GAME_900) { "$id: ACC exige soft_lock_game_900" }
                require(base.steeringAngleDegreesTotal == 900) { "$id: ACC exige base a 900°" }
                require(inGame.acc != null) { "$id: ACC sin bloque acc" }
            }
            Game.AC -> {
                require(angleMode == AngleMode.CAR_CAPPED_900_UNVALIDATED) { "$id: AC exige car_capped_900_unvalidated" }
                require(base.steeringAngleDegreesTotal == appliedDegreesTotal) {
                    "$id: ángulo base ${base.steeringAngleDegreesTotal} != aplicado derivado $appliedDegreesTotal"
                }
                require(inGame.acc == null) { "$id: AC no debe llevar bloque acc" }
            }
        }
        require(!base.ffbReversed) { "$id: FFB invertido no permitido en AC/ACC" }
    }

    val displayNameEs: String get() = "$carName (${game.code})"
}

// ---------------------------------------------------------------------------
// Carga CSV v2 (wave2-perfiles-v2.csv: 232 filas, 42 columnas)
// ---------------------------------------------------------------------------

object CarProfileCsv {
    fun parse(csvText: String): List<CarProfile> {
        val rows = parseCsvRows(csvText).filter { it.any { cell -> cell.isNotBlank() } }
        require(rows.size >= 2) { "CSV sin filas de datos" }
        val header = rows.first().map { it.trim() }
        val profiles = rows.drop(1).mapIndexed { index, row ->
            require(row.size == header.size) {
                "Fila ${index + 2}: ${row.size} celdas, esperadas ${header.size}"
            }
            val cell = header.zip(row).toMap()
            try {
                rowToProfile(cell)
            } catch (e: Exception) {
                throw ProfileFormatException("Fila ${index + 2} (${cell["profile_id"]}): ${e.message}")
            }
        }
        checkUniqueIds(profiles)
        return profiles
    }

    private fun rowToProfile(c: Map<String, String>): CarProfile {
        fun req(key: String): String =
            c[key]?.trim()?.takeIf { it.isNotEmpty() }
                ?: throw ProfileFormatException("Columna '$key' vacía o ausente")
        fun opt(key: String): String? = c[key]?.trim()?.takeIf { it.isNotEmpty() }
        fun int(key: String): Int = req(key).toIntOrNull()
            ?: throw ProfileFormatException("'$key' no es entero: '${c[key]}'")
        fun optInt(key: String): Int? = opt(key)?.let {
            it.toIntOrNull() ?: throw ProfileFormatException("'$key' no es entero: '$it'")
        }
        // El CSV trae decimales con coma ("1,50"); el importador convierte.
        fun decimal(key: String): Double = req(key).replace(',', '.').toDoubleOrNull()
            ?: throw ProfileFormatException("'$key' no es decimal: '${c[key]}'")
        fun optDecimal(key: String): Double? = opt(key)?.replace(',', '.')?.toDoubleOrNull()

        require(req("schema_version") == "2") { "schema_version != 2" }
        val game = Game.fromRaw(req("game"))
        val lock = int("lock_degrees_total")
        val appliedInFile = int("applied_degrees_total")
        val appliedDerived = if (game == Game.AC) minOf(lock, 900) else 900
        require(appliedInFile == appliedDerived) {
            "applied_degrees_total=$appliedInFile no cuadra con la regla ($appliedDerived)"
        }

        val equalizer = req("ffb_equalizer_1_5").split('/').map {
            it.trim().toIntOrNull() ?: throw ProfileFormatException("Ecualizador inválido: '$it'")
        }

        val acc = if (game == Game.ACC) AccInGameSettings(
            steerLinearity = optDecimal("acc_steer_linearity") ?: 1.0,
            minimumForcePercent = optInt("acc_minimum_force_pct") ?: 0,
            dynamicDampingPercent = optInt("acc_dynamic_damping_pct") ?: 100,
            roadEffectsPercent = optInt("acc_road_effects_pct") ?: 5,
            damperPercent = optInt("acc_damper_pct") ?: 0,
            frequencyHzSuggested = optInt("acc_frequency_hz"),
            gainMode = opt("acc_gain_mode")?.let { AccGainMode.fromRaw(it) } ?: AccGainMode.PER_CLASS,
        ) else null

        return CarProfile(
            id = req("profile_id"),
            game = game,
            carName = req("car_name"),
            classCategory = req("class_category"),
            lockDegreesTotal = lock,
            lockConfidence = Confidence.fromRaw(req("lock_confidence")),
            lockSourceUrl = opt("lock_source_url"),
            angleMode = AngleMode.fromRaw(req("angle_mode")),
            angleSendMode = AngleSendMode.fromRaw(req("angle_send_mode")),
            steeringEffort = SteeringEffort.fromRaw(req("steering_effort_es")),
            effortLevel1To6 = int("effort_level_1_6"),
            relativeFfbLevel = opt("relative_ffb_level"),
            base = BaseSettings(
                steeringAngleDegreesTotal = appliedDerived,
                gameSteeringAngleDegreesTotal = int("ingame_steer_lock_degrees"),
                ffbPercent = int("moza_ffb_pct"),
                maximumTorquePercent = int("moza_torque_pct"),
                naturalInertia = int("natural_inertia"),
                damperPercent = int("damper_pct"),
                frictionPercent = int("friction_pct"),
                springPercent = int("spring_pct"),
                equalizer = equalizer,
            ),
            inGame = InGameSettings(
                gainPercent = int("ingame_gain_pct"),
                steerLockDegrees = int("ingame_steer_lock_degrees"),
                brakeGamma = decimal("brake_gamma"),
                kerbPercent = optInt("ingame_kerb_pct"),
                roadPercent = optInt("ingame_road_pct"),
                slipPercent = optInt("ingame_slip_pct"),
                understeerOn = opt("ingame_understeer")?.let {
                    when (it) { "off" -> false; "on" -> true
                        else -> throw ProfileFormatException("understeer inválido: '$it'") }
                },
                acc = acc,
            ),
            personal = Personalization(
                gainOffsetPoints = int("user_gain_offset_pct"),
                scope = OffsetScope.fromRaw(req("user_offset_scope")),
            ),
            provenance = Provenance(
                profileConfidence = Confidence.fromRaw(req("profile_confidence")),
                basisEs = req("basis_es"),
                pendingCodes = opt("pending_codes")
                    ?.split(';')?.map { PendingCode.fromRaw(it) } ?: emptyList(),
            ),
            informative = InformativeSettings(
                roadSensitivity0To10 = optInt("road_sensitivity_0_10"),
            ),
        )
    }

    /** Parser CSV RFC 4180: comillas, comillas escapadas "" y saltos en celda. */
    internal fun parseCsvRows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        val s = text.removePrefix("\uFEFF")
        while (i < s.length) {
            val ch = s[i]
            when {
                inQuotes && ch == '"' && i + 1 < s.length && s[i + 1] == '"' -> {
                    cell.append('"'); i += 2
                }
                ch == '"' -> { inQuotes = !inQuotes; i++ }
                !inQuotes && ch == ',' -> { row.add(cell.toString()); cell.clear(); i++ }
                !inQuotes && (ch == '\n' || ch == '\r') -> {
                    row.add(cell.toString()); cell.clear(); rows.add(row); row = mutableListOf()
                    if (ch == '\r' && i + 1 < s.length && s[i + 1] == '\n') i++
                    i++
                }
                else -> { cell.append(ch); i++ }
            }
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row.add(cell.toString()); rows.add(row) }
        require(!inQuotes) { "CSV con comillas sin cerrar" }
        return rows
    }
}

internal fun checkUniqueIds(profiles: List<CarProfile>) {
    val duplicated = profiles.groupBy { it.id }.filterValues { it.size > 1 }.keys
    require(duplicated.isEmpty()) { "IDs duplicados: $duplicated" }
}

// ---------------------------------------------------------------------------
// Carga JSON v2 (sobre "moza-r3-export", items car-profile)
// ---------------------------------------------------------------------------

data class JsonImportResult(
    val profiles: List<CarProfile>,
    /** Presets u otros items no-coche: se cuentan, no se aplican ni se pierden en silencio. */
    val skippedNonCarItems: Int,
)

object CarProfileJson {
    private const val MAX_BYTES = 5 * 1024 * 1024
    private const val MAX_ITEMS = 1000

    fun parse(jsonText: String): JsonImportResult {
        require(jsonText.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "JSON mayor de 5 MB" }
        val root = MiniJson.parse(jsonText) as? Map<*, *>
            ?: throw ProfileFormatException("La raíz JSON no es un objeto")
        require(root["schema"] == "moza-r3-export") { "schema != moza-r3-export" }
        val version = (root["schemaVersion"] as? Number)?.toInt()
        require(version == 2) { "schemaVersion no soportada: $version (solo v2)" }
        require(root["kind"] == "library") { "kind != library" }
        val items = root["items"] as? List<*>
            ?: throw ProfileFormatException("Falta 'items'")
        require(items.size in 1..MAX_ITEMS) { "items fuera de 1..$MAX_ITEMS" }

        var skipped = 0
        val profiles = mutableListOf<CarProfile>()
        for (item in items) {
            val obj = item as? Map<*, *> ?: throw ProfileFormatException("Item no es objeto")
            if (obj["kind"] != "car-profile") { skipped++; continue }
            profiles += itemToProfile(obj)
        }
        checkUniqueIds(profiles)
        return JsonImportResult(profiles, skipped)
    }

    private fun itemToProfile(o: Map<*, *>): CarProfile {
        fun obj(key: String): Map<*, *> = o[key] as? Map<*, *>
            ?: throw ProfileFormatException("Falta bloque '$key'")
        fun Map<*, *>.str(key: String): String = this[key] as? String
            ?: throw ProfileFormatException("Falta texto '$key'")
        fun Map<*, *>.optStr(key: String): String? = this[key] as? String
        fun Map<*, *>.int(key: String): Int = (this[key] as? Number)?.toInt()
            ?: throw ProfileFormatException("Falta entero '$key'")
        fun Map<*, *>.optInt(key: String): Int? = (this[key] as? Number)?.toInt()
        fun Map<*, *>.dbl(key: String): Double = (this[key] as? Number)?.toDouble()
            ?: throw ProfileFormatException("Falta número '$key'")
        fun Map<*, *>.bool(key: String, default: Boolean): Boolean =
            this[key] as? Boolean ?: default
        fun Map<*, *>.intList(key: String): List<Int> =
            (this[key] as? List<*>)?.map {
                (it as? Number)?.toInt() ?: throw ProfileFormatException("'$key' con no-enteros")
            } ?: throw ProfileFormatException("Falta lista '$key'")

        val car = obj("car"); val base = obj("base"); val inGame = obj("inGame")
        val personal = o["personal"] as? Map<*, *>
        val provenance = obj("provenance")
        val informative = o["informative"] as? Map<*, *>
        if (informative != null) {
            require(informative["apply"] == false) { "informative.apply debe ser false" }
        }
        val accObj = inGame["acc"] as? Map<*, *>
        val softLimit = base["softLimit"] as? Map<*, *>

        return CarProfile(
            id = o.str("id"),
            game = Game.fromRaw(o.str("game")),
            carName = car.str("name"),
            classCategory = car.str("classCategory"),
            lockDegreesTotal = car.int("lockDegreesTotal"),
            lockConfidence = Confidence.fromRaw(car.str("lockConfidence")),
            lockSourceUrl = car.optStr("lockSourceUrl"),
            angleMode = AngleMode.fromRaw(car.str("angleMode")),
            angleSendMode = AngleSendMode.fromRaw(car.str("angleSendMode")),
            steeringEffort = car.optStr("steeringEffortEs")
                ?.let { SteeringEffort.fromRaw(it) } ?: SteeringEffort.MEDIO,
            effortLevel1To6 = car.optInt("effortLevel1To6") ?: 3,
            base = BaseSettings(
                steeringAngleDegreesTotal = base.int("steeringAngleDegreesTotal"),
                gameSteeringAngleDegreesTotal = base.int("gameSteeringAngleDegreesTotal"),
                ffbPercent = base.int("ffbPercent"),
                maximumTorquePercent = base.int("maximumTorquePercent"),
                naturalInertia = base.int("naturalInertia"),
                damperPercent = base.int("damperPercent"),
                frictionPercent = base.int("frictionPercent"),
                springPercent = base.int("springPercent"),
                equalizer = base.intList("equalizer"),
                maxSteeringSpeed = base.optInt("maxSteeringSpeed"),
                speedDependentDampingPercent = base.optInt("speedDependentDampingPercent"),
                ffbCurve = if (base["ffbCurve"] == null) null else base.intList("ffbCurve"),
                ffbReversed = base.bool("ffbReversed", false),
                safeDriving = base.bool("safeDriving", true),
                softLimitStiffnessPercent = softLimit?.optInt("stiffness"),
                softLimitGameForcePercent = softLimit?.optInt("gameForceStrength"),
            ),
            inGame = InGameSettings(
                gainPercent = inGame.int("gainPercent"),
                steerLockDegrees = inGame.int("steerLockDegrees"),
                brakeGamma = inGame.dbl("brakeGamma"),
                kerbPercent = inGame.optInt("kerbPercent"),
                roadPercent = inGame.optInt("roadPercent"),
                slipPercent = inGame.optInt("slipPercent"),
                understeerOn = inGame.optStr("understeer")?.let { it == "on" },
                acc = accObj?.let {
                    AccInGameSettings(
                        steerLinearity = (it["steerLinearity"] as? Number)?.toDouble() ?: 1.0,
                        minimumForcePercent = it.optInt("minimumForcePercent") ?: 0,
                        dynamicDampingPercent = it.optInt("dynamicDampingPercent") ?: 100,
                        roadEffectsPercent = it.optInt("roadEffectsPercent") ?: 5,
                        damperPercent = it.optInt("damperPercent") ?: 0,
                        frequencyHzSuggested = it.optInt("frequencyHz"),
                        gainMode = it.optStr("gainMode")
                            ?.let { raw -> AccGainMode.fromRaw(raw) } ?: AccGainMode.PER_CLASS,
                    )
                },
            ),
            personal = Personalization(
                gainOffsetPoints = personal?.optInt("gainOffsetPoints") ?: 0,
                scope = personal?.optStr("scope")
                    ?.let { OffsetScope.fromRaw(it) } ?: OffsetScope.CAR,
            ),
            provenance = Provenance(
                profileConfidence = Confidence.fromRaw(provenance.str("profileConfidence")),
                basisEs = provenance.str("basisEs"),
                pendingCodes = (provenance["pendingCodes"] as? List<*>)
                    ?.map { PendingCode.fromRaw(it as String) } ?: emptyList(),
            ),
            informative = InformativeSettings(
                gameForceFeedbackFilter = informative?.optInt("gameForceFeedbackFilter"),
                roadSensitivity0To10 = informative?.optInt("roadSensitivity0To10"),
            ),
            voiceAliases = (o["voiceAliases"] as? List<*>)
                ?.map { it as String } ?: emptyList(),
            favorite = o.bool("favorite", false),
            notes = o.optStr("notes"),
        )
    }
}

/** Parser JSON mínimo (objetos, listas, textos, números, booleanos, null). */
internal object MiniJson {
    fun parse(text: String): Any? {
        val p = Parser(text)
        val value = p.value()
        p.skipWs()
        require(p.atEnd()) { "JSON con contenido tras el valor raíz" }
        return value
    }

    private class Parser(private val s: String) {
        private var i = 0
        fun atEnd() = i >= s.length
        fun skipWs() { while (i < s.length && s[i].isWhitespace()) i++ }

        fun value(): Any? {
            skipWs()
            require(i < s.length) { "JSON truncado" }
            return when (s[i]) {
                '{' -> obj(); '[' -> arr(); '"' -> string()
                't' -> literal("true", true); 'f' -> literal("false", false)
                'n' -> literal("null", null); else -> number()
            }
        }

        private fun literal(word: String, value: Any?): Any? {
            require(s.startsWith(word, i)) { "Literal JSON inválido en $i" }
            i += word.length; return value
        }

        private fun obj(): Map<String, Any?> {
            val map = linkedMapOf<String, Any?>()
            i++; skipWs()
            if (i < s.length && s[i] == '}') { i++; return map }
            while (true) {
                skipWs()
                val key = string()
                require(!map.containsKey(key)) { "Clave JSON duplicada: $key" }
                skipWs(); require(i < s.length && s[i] == ':') { "Falta ':' en JSON" }; i++
                map[key] = value()
                skipWs()
                when {
                    i < s.length && s[i] == ',' -> i++
                    i < s.length && s[i] == '}' -> { i++; return map }
                    else -> throw ProfileFormatException("Objeto JSON mal cerrado en $i")
                }
            }
        }

        private fun arr(): List<Any?> {
            val list = mutableListOf<Any?>()
            i++; skipWs()
            if (i < s.length && s[i] == ']') { i++; return list }
            while (true) {
                list += value()
                skipWs()
                when {
                    i < s.length && s[i] == ',' -> i++
                    i < s.length && s[i] == ']' -> { i++; return list }
                    else -> throw ProfileFormatException("Lista JSON mal cerrada en $i")
                }
            }
        }

        private fun string(): String {
            require(i < s.length && s[i] == '"') { "Se esperaba texto JSON en $i" }
            i++
            val sb = StringBuilder()
            while (i < s.length) {
                when (val ch = s[i++]) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(i < s.length) { "Escape JSON truncado" }
                        when (val esc = s[i++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b'); 'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 't' -> sb.append('\t')
                            'u' -> {
                                require(i + 4 <= s.length) { "Escape \\u truncado" }
                                sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4
                            }
                            else -> throw ProfileFormatException("Escape JSON inválido: \\$esc")
                        }
                    }
                    else -> {
                        require(ch >= ' ') { "Carácter de control en texto JSON" }
                        sb.append(ch)
                    }
                }
            }
            throw ProfileFormatException("Texto JSON sin cerrar")
        }

        private fun number(): Double {
            val start = i
            while (i < s.length && s[i] in "-+0123456789.eE") i++
            return s.substring(start, i).toDoubleOrNull()
                ?: throw ProfileFormatException("Número JSON inválido en $start")
        }
    }
}

// ---------------------------------------------------------------------------
// Biblioteca: búsqueda y filtros
// ---------------------------------------------------------------------------

data class ProfileFilter(
    val game: Game? = null,
    val classCategory: String? = null,
    val effort: SteeringEffort? = null,
    val effortLevel: Int? = null,
    val favoritesOnly: Boolean = false,
    val query: String = "",
)

class CarProfileLibrary(profiles: List<CarProfile>) {
    val profiles: List<CarProfile> = profiles.toList()
    private val byId: Map<String, CarProfile>

    init {
        checkUniqueIds(this.profiles)
        byId = this.profiles.associateBy { it.id }
    }

    fun byId(id: String): CarProfile? = byId[id]
    fun classes(game: Game? = null): List<String> =
        profiles.filter { game == null || it.game == game }
            .map { it.classCategory }.distinct().sorted()

    fun filter(filter: ProfileFilter): List<CarProfile> {
        val tokens = normalizeForSearch(filter.query).split(' ').filter { it.isNotBlank() }
        return profiles.filter { p ->
            (filter.game == null || p.game == filter.game) &&
                (filter.classCategory == null || p.classCategory == filter.classCategory) &&
                (filter.effort == null || p.steeringEffort == filter.effort) &&
                (filter.effortLevel == null || p.effortLevel1To6 == filter.effortLevel) &&
                (!filter.favoritesOnly || p.favorite) &&
                tokens.all { token -> token in searchHaystack(p) }
        }.sortedWith(compareBy({ it.game.code }, { it.carName.lowercase() }))
    }

    /** Búsqueda libre: insensible a acentos/mayúsculas, todos los términos. */
    fun search(query: String, game: Game? = null): List<CarProfile> =
        filter(ProfileFilter(game = game, query = query))

    private fun searchHaystack(p: CarProfile): String = normalizeForSearch(
        listOf(p.carName, p.classCategory, p.game.code, p.game.displayNameEs,
            p.steeringEffort.rawEs).joinToString(" ") +
            " " + p.voiceAliases.joinToString(" ")
    )

    companion object {
        fun normalizeForSearch(text: String): String =
            Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}+"), "")
                .replace(Regex("[^a-z0-9]+"), " ")
                .trim()
    }
}

// ---------------------------------------------------------------------------
// Personalización "más duro / más blando"
// ---------------------------------------------------------------------------

enum class HardnessStep(val points: Int, val labelEs: String) {
    UN_POCO(3, "un poco"), NORMAL(5, "normal"), MUCHO(10, "mucho")
}

data class EffectiveGain(
    val recommendedPercent: Int,
    val offsetPoints: Int,
    val scopeApplied: OffsetScope?,
    /** Ganancia a poner en el juego, ya capada a 0..100. */
    val effectivePercent: Int,
    /** True si el offset pediría >100 (o <0): avisar, no capar en silencio. */
    val saturated: Boolean,
)

/**
 * Desplazamientos personales con alcance coche > clase > global.
 * Estado en memoria; la persistencia (DataStore/JSON) la pone la capa UI.
 */
class PersonalizationStore {
    private val byCar = mutableMapOf<String, Int>()
    private val byClass = mutableMapOf<String, Int>() // clave "AC|GT3"
    private var globalOffset: Int? = null

    private fun clamp(offset: Int): Int =
        offset.coerceIn(Personalization.MIN_OFFSET, Personalization.MAX_OFFSET)

    fun offsetFor(profile: CarProfile): Pair<Int, OffsetScope?> {
        byCar[profile.id]?.let { return it to OffsetScope.CAR }
        byClass[classKey(profile)]?.let { return it to OffsetScope.CLASS }
        globalOffset?.let { return it to OffsetScope.GLOBAL }
        // Sin ajuste guardado manda el que traiga el perfil importado.
        return profile.personal.gainOffsetPoints to
            if (profile.personal.gainOffsetPoints != 0) profile.personal.scope else null
    }

    /** "Más duro" (direction=+1) / "más blando" (-1). Devuelve el offset nuevo. */
    fun adjust(profile: CarProfile, direction: Int, step: HardnessStep,
               scope: OffsetScope = OffsetScope.CAR): Int {
        require(direction == 1 || direction == -1) { "Dirección debe ser +1 o -1" }
        val current = offsetFor(profile).first
        val updated = clamp(current + direction * step.points)
        setOffset(profile, updated, scope)
        return updated
    }

    fun setOffset(profile: CarProfile, offsetPoints: Int, scope: OffsetScope) {
        val value = clamp(offsetPoints)
        when (scope) {
            OffsetScope.CAR -> byCar[profile.id] = value
            OffsetScope.CLASS -> byClass[classKey(profile)] = value
            OffsetScope.GLOBAL -> globalOffset = value
        }
    }

    /** "Olvida mi ajuste" en el alcance indicado (por defecto, el coche). */
    fun clear(profile: CarProfile, scope: OffsetScope = OffsetScope.CAR) {
        when (scope) {
            OffsetScope.CAR -> byCar.remove(profile.id)
            OffsetScope.CLASS -> byClass.remove(classKey(profile))
            OffsetScope.GLOBAL -> globalOffset = null
        }
    }

    fun effectiveGain(profile: CarProfile): EffectiveGain {
        val (offset, scope) = offsetFor(profile)
        val raw = profile.inGame.gainPercent + offset
        return EffectiveGain(
            recommendedPercent = profile.inGame.gainPercent,
            offsetPoints = offset,
            scopeApplied = scope,
            effectivePercent = raw.coerceIn(0, 100),
            saturated = raw !in 0..100,
        )
    }

    private fun classKey(profile: CarProfile) = "${profile.game.code}|${profile.classCategory}"
}

// ---------------------------------------------------------------------------
// Guía de ajustes en el juego (texto para pantalla y voz)
// ---------------------------------------------------------------------------

object InGameGuide {
    /**
     * Líneas en español con lo que Alberto debe poner A MANO en Xbox.
     * La app no puede escribir en la consola: esto es guía, no aplicación.
     */
    fun linesEs(profile: CarProfile, effectiveGain: EffectiveGain? = null): List<String> {
        val g = profile.inGame
        val gain = effectiveGain?.effectivePercent ?: g.gainPercent
        val lines = mutableListOf<String>()
        lines += "En ${profile.game.displayNameEs}, para el ${profile.carName}:"
        when (profile.game) {
            Game.ACC -> {
                val acc = g.acc!!
                lines += "Steer Lock 900 grados (el soft-lock del juego aplica los " +
                    "${profile.lockDegreesTotal}° del coche; base también a 900°)."
                lines += "Gain $gain %." + offsetNote(effectiveGain)
                lines += "Dynamic Damping ${acc.dynamicDampingPercent} %, " +
                    "Minimum Force ${acc.minimumForcePercent} %, " +
                    "linealidad ${formatDecimalEs(acc.steerLinearity)}."
                lines += "Road Effects ${acc.roadEffectsPercent} %, Damper ${acc.damperPercent} %."
                acc.frequencyHzSuggested?.let {
                    lines += "Frequency $it Hz si el menú de Xbox lo ofrece."
                }
                // Gamma en el juego + curva Moza lineal: una sola progresividad.
                lines += "Brake Gamma ${formatDecimalEs(g.brakeGamma)} en el juego, " +
                    "con la curva de freno Moza lineal."
            }
            Game.AC -> {
                lines += "Rotación ${profile.appliedDegreesTotal} grados" +
                    if (profile.lockDegreesTotal > 900)
                        " (el coche real gira ${profile.lockDegreesTotal}°, capado a 900°)."
                    else " (giro del coche)."
                lines += "Force Feedback $gain %." + offsetNote(effectiveGain)
                lines += "Curbs ${g.kerbPercent} %, Road ${g.roadPercent} %, " +
                    "Slip ${g.slipPercent} %, Understeer " +
                    if (g.understeerOn == true) "activado." else "desactivado."
                // AC Xbox no expone gamma: se emula en la curva Moza.
                lines += "Sin gamma de freno en el menú: la progresividad " +
                    "${formatDecimalEs(g.brakeGamma)} va en la curva de pedal Moza."
            }
        }
        if (effectiveGain?.saturated == true) {
            lines += "Aviso: tu ajuste pediría más del 100 %; queda capado. " +
                "La base ya va al 100 %, más dureza sería clipping."
        }
        pendingNotesEs(profile).forEach { lines += it }
        return lines
    }

    fun pendingNotesEs(profile: CarProfile): List<String> =
        profile.provenance.pendingCodes.map { code ->
            when (code) {
                PendingCode.ANGLE_SEMANTICS ->
                    "Pendiente de validar: semántica del ángulo en el R3 (total o por lado)."
                PendingCode.AC_1TO1_UNVALIDATED ->
                    "Pendiente de validar en consola: relación 1:1 de AC con este ángulo."
                PendingCode.ACC_SOFTLOCK_UNVALIDATED ->
                    "Pendiente de validar en consola: soft-lock de ACC a 900/900."
                PendingCode.LOCK_LOW_CONFIDENCE ->
                    "Ángulo de giro con confianza baja: tratar como estimación."
            }
        }

    private fun offsetNote(effectiveGain: EffectiveGain?): String {
        val offset = effectiveGain?.offsetPoints ?: 0
        return when {
            offset > 0 -> " (recomendado ${effectiveGain!!.recommendedPercent} % + tu ajuste +$offset)"
            offset < 0 -> " (recomendado ${effectiveGain!!.recommendedPercent} % + tu ajuste $offset)"
            else -> ""
        }
    }

    fun formatDecimalEs(value: Double): String =
        String.format(java.util.Locale("es", "ES"), "%.2f", value)
}
