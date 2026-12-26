package com.alberto.mozar3.data

import java.io.InputStream

/**
 * Presets oficiales del Moza R3 (14), generados desde `apk-presets.csv`
 * a `app/data/presets-r3.json` con valores exactos, sin conversión.
 *
 * Seguridad:
 * - `gameForceFeedbackFilter` es solo informativo (`apply = false`):
 *   su comando BLE no está confirmado y nunca debe escribirse.
 * - Los ángulos se guardan tal cual vienen en el preset (grados por
 *   lado según la recopilación); la conversión al enviar sigue
 *   pendiente de validar en el R3 real (`angle_send_mode = pending`).
 * - Cargar un preset nunca escribe en el hardware: solo devuelve el
 *   modelo para que la capa segura decida qué aplicar.
 *
 * Sin dependencias externas: parser JSON mínimo propio, igual que
 * [PresetStore], para poder probar la lógica fuera de Android.
 * En Android: copiar `presets-r3.json` a `assets/` y llamar a
 * [OfficialPresets.load] con `context.assets.open("presets-r3.json")`.
 */

data class OfficialPresetSettings(
    /** 6 bandas del ecualizador, valores exactos del preset. */
    val equalizerGains: List<Int>,
    val gameForceFeedbackReversal: Boolean,
    val gameForceFeedbackStrength: Int,
    val initialSpeedDependentDamping: Int,
    /** Grados por lado, tal cual en el preset; no convertir aún. */
    val maximumGameSteeringAngle: Int,
    /** Grados por lado, tal cual en el preset; no convertir aún. */
    val maximumSteeringAngle: Int,
    val maximumSteeringSpeed: Int,
    val maximumTorque: Int,
    val mechanicalDamper: Int,
    val mechanicalFriction: Int,
    val mechanicalSpringStrength: Int,
    val naturalInertia: Int,
    val safeDrivingEnabled: Boolean,
    val softLimitGameForceStrength: Int,
    val softLimitStiffness: Int,
    val speedDependentDamping: Int,
) {
    init {
        require(equalizerGains.size == 6) {
            "equalizerGains debe tener 6 bandas, tiene ${equalizerGains.size}"
        }
    }
}

/** Valor informativo que la app muestra pero nunca aplica. */
data class InformativeValue(
    val value: Int,
    val apply: Boolean,
    val reason: String,
) {
    init {
        require(!apply) { "Un valor informativo nunca puede llevar apply=true" }
    }
}

data class OfficialPreset(
    val id: String,
    val file: String,
    val author: String,
    val name: String,
    val presetMode: String,
    val appFirmwareVersion: String,
    val controllerType: String,
    val hardwareVersion: String,
    val version: String,
    val settings: OfficialPresetSettings,
    /** Filtro FFB oficial: informativo, `apply = false` siempre. */
    val gameForceFeedbackFilter: InformativeValue,
)

object OfficialPresets {

    const val EXPECTED_COUNT = 14
    const val EXPECTED_BASE_FOLDER = "R3_Base"

    fun load(input: InputStream): List<OfficialPreset> =
        parse(input.readBytes().toString(Charsets.UTF_8))

    fun parse(json: String): List<OfficialPreset> {
        val root = OfficialPresetsMiniJson.parse(json) as? Map<*, *>
            ?: throw IllegalArgumentException("presets-r3.json: raíz no es un objeto")
        require(root["baseFolder"] == EXPECTED_BASE_FOLDER) {
            "presets-r3.json: baseFolder inesperado ${root["baseFolder"]}"
        }
        val rawPresets = root["presets"] as? List<*>
            ?: throw IllegalArgumentException("presets-r3.json: falta la lista presets")
        val presets = rawPresets.map { raw ->
            val p = raw as? Map<*, *>
                ?: throw IllegalArgumentException("presets-r3.json: preset no es un objeto")
            val s = p["settings"] as? Map<*, *>
                ?: throw IllegalArgumentException("presets-r3.json: preset sin settings")
            val informative = p["informative"] as? Map<*, *>
                ?: throw IllegalArgumentException("presets-r3.json: preset sin informative")
            val filter = informative["gameForceFeedbackFilter"] as? Map<*, *>
                ?: throw IllegalArgumentException("presets-r3.json: falta gameForceFeedbackFilter")
            OfficialPreset(
                id = p.str("id"),
                file = p.str("file"),
                author = p.str("author"),
                name = p.str("name"),
                presetMode = p.str("presetMode"),
                appFirmwareVersion = p.str("appFirmwareVersion"),
                controllerType = p.str("controllerType"),
                hardwareVersion = p.str("hardwareVersion"),
                version = p.str("version"),
                settings = OfficialPresetSettings(
                    equalizerGains = (s["equalizerGains"] as? List<*>)
                        ?.map { (it as Number).toInt() }
                        ?: throw IllegalArgumentException("presets-r3.json: falta equalizerGains"),
                    gameForceFeedbackReversal = s.bool("gameForceFeedbackReversal"),
                    gameForceFeedbackStrength = s.int("gameForceFeedbackStrength"),
                    initialSpeedDependentDamping = s.int("initialSpeedDependentDamping"),
                    maximumGameSteeringAngle = s.int("maximumGameSteeringAngle"),
                    maximumSteeringAngle = s.int("maximumSteeringAngle"),
                    maximumSteeringSpeed = s.int("maximumSteeringSpeed"),
                    maximumTorque = s.int("maximumTorque"),
                    mechanicalDamper = s.int("mechanicalDamper"),
                    mechanicalFriction = s.int("mechanicalFriction"),
                    mechanicalSpringStrength = s.int("mechanicalSpringStrength"),
                    naturalInertia = s.int("naturalInertia"),
                    safeDrivingEnabled = s.bool("safeDrivingEnabled"),
                    softLimitGameForceStrength = s.int("softLimitGameForceStrength"),
                    softLimitStiffness = s.int("softLimitStiffness"),
                    speedDependentDamping = s.int("speedDependentDamping"),
                ),
                gameForceFeedbackFilter = InformativeValue(
                    value = filter.int("value"),
                    apply = filter.bool("apply"),
                    reason = filter.str("reason"),
                ),
            )
        }
        require(presets.size == EXPECTED_COUNT) {
            "presets-r3.json: se esperaban $EXPECTED_COUNT presets R3, hay ${presets.size}"
        }
        require(presets.map { it.id }.toSet().size == presets.size) {
            "presets-r3.json: ids de preset duplicados"
        }
        return presets
    }

    private fun Map<*, *>.str(key: String): String =
        this[key] as? String
            ?: throw IllegalArgumentException("presets-r3.json: falta texto $key")

    private fun Map<*, *>.int(key: String): Int =
        (this[key] as? Number)?.toInt()
            ?: throw IllegalArgumentException("presets-r3.json: falta entero $key")

    private fun Map<*, *>.bool(key: String): Boolean =
        this[key] as? Boolean
            ?: throw IllegalArgumentException("presets-r3.json: falta booleano $key")
}

/** Parser JSON mínimo (objetos, listas, textos, números, booleanos, null). */
private object OfficialPresetsMiniJson {

    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.value()
        parser.ws()
        require(parser.atEnd()) { "JSON: contenido extra al final" }
        return value
    }

    private class Parser(private val text: String) {
        private var pos = 0

        fun atEnd(): Boolean = pos >= text.length

        fun ws() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }

        fun value(): Any? {
            ws()
            require(pos < text.length) { "JSON: fin inesperado" }
            return when (text[pos]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> number()
            }
        }

        private fun obj(): Map<String, Any?> {
            pos++ // {
            val map = LinkedHashMap<String, Any?>()
            ws()
            if (pos < text.length && text[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                ws()
                val key = string()
                ws()
                require(pos < text.length && text[pos] == ':') { "JSON: se esperaba ':'" }
                pos++
                map[key] = value()
                ws()
                require(pos < text.length) { "JSON: objeto sin cerrar" }
                when (text[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("JSON: se esperaba ',' o '}'")
                }
            }
        }

        private fun arr(): List<Any?> {
            pos++ // [
            val list = mutableListOf<Any?>()
            ws()
            if (pos < text.length && text[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(value())
                ws()
                require(pos < text.length) { "JSON: lista sin cerrar" }
                when (text[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("JSON: se esperaba ',' o ']'")
                }
            }
        }

        private fun string(): String {
            require(pos < text.length && text[pos] == '"') { "JSON: se esperaba texto" }
            pos++
            val sb = StringBuilder()
            while (pos < text.length) {
                val c = text[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(pos < text.length) { "JSON: escape incompleto" }
                        when (val e = text[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                require(pos + 4 <= text.length) { "JSON: escape \\u incompleto" }
                                sb.append(text.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("JSON: escape inválido \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("JSON: texto sin cerrar")
        }

        private fun literal(word: String, value: Any?): Any? {
            require(text.startsWith(word, pos)) { "JSON: literal inválido" }
            pos += word.length
            return value
        }

        private fun number(): Number {
            val start = pos
            while (pos < text.length && text[pos] in "-+0123456789.eE") pos++
            require(pos > start) { "JSON: valor inválido en $pos" }
            val raw = text.substring(start, pos)
            return raw.toLongOrNull() ?: raw.toDouble()
        }
    }
}
