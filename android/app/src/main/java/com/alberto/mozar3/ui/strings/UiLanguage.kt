package com.alberto.mozar3.ui.strings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.alberto.mozar3.voice.EnglishVoice
import com.alberto.mozar3.voice.VoiceLanguage

/**
 * Internacionalización completa Español/English (v1.2).
 *
 * El español es la fuente (textos históricos intactos); en inglés se
 * traduce en caliente, sin reinstalar ni reiniciar: [current] es estado
 * Compose, así que cambiar el ajuste recompone toda la UI. El mismo
 * idioma manda en voz (reconocimiento, TTS y parsers).
 *
 * [t] busca el literal exacto en los diccionarios por pantalla y, si
 * no está (texto dinámico con valores), cae al traductor de frases del
 * copiloto. Nombres de coche y datos no se traducen.
 */
object UiLanguage {
    var current: VoiceLanguage by mutableStateOf(VoiceLanguage.ES)

    private val dictionary: Map<String, String> by lazy {
        EnDictHomeBase.map + EnDictCarsVoice.map + EnDictMainSettings.map + EXTRA
    }

    private val fragments: List<Pair<String, String>> by lazy {
        dictionary.entries
            .filter { it.key.length >= 4 && !it.key.contains("\${") }
            .map { it.key to it.value }
            .sortedByDescending { it.first.length }
    }

    fun t(spanish: String): String {
        if (current == VoiceLanguage.ES || spanish.isBlank()) return spanish
        dictionary[spanish]?.let { return it }
        // Texto dinámico ya interpolado: las claves plantilla nunca
        // casan, así que se traduce por fragmentos conocidos, del más
        // largo al más corto. Solo si queda español reconocible se cae
        // al traductor de frases, que estropearía el inglés ya hecho
        // («a» -> «to», «no» -> «not»).
        var out = spanish
        for ((es, en) in fragments) {
            if (out.contains(es)) out = out.replace(es, en)
        }
        val quedaEspanol = Regex(
            "[áéíóúñ¡¿]|\\b(el|la|los|las|de|del|para|con|sin|que|por|" +
                "una|uno|este|esta|tu|tus|se|al|en|y|o)\\b",
        ).containsMatchIn(out)
        return if (quedaEspanol) EnglishVoice.fromSpanish(out) else out
    }

    /** Etiquetas cortas de datos (esfuerzo, dificultad, confianza...). */
    fun dataLabel(spanish: String): String = if (current == VoiceLanguage.ES) {
        spanish
    } else {
        DATA_LABELS[spanish.trim().lowercase()] ?: t(spanish)
    }

    private val DATA_LABELS = mapOf(
        "fácil" to "easy", "facil" to "easy",
        "media" to "medium", "difícil" to "hard", "dificil" to "hard",
        "alta" to "high", "baja" to "low",
        "muy ligero" to "very light", "ligero" to "light",
        "medio" to "medium", "duro" to "stiff", "muy duro" to "very stiff",
        "extremo" to "extreme",
        "sin dato" to "no data", "sin leer" to "not read",
        "conectado" to "connected", "sin conectar" to "not connected",
        "activado" to "on", "desactivado" to "off",
        "sí" to "yes", "no" to "no",
    )

    private val EXTRA = mapOf(
        "Inicio" to "Home",
        "Base" to "Base",
        "Volante" to "Wheel",
        "Pedales" to "Pedals",
        "Coches" to "Cars",
        "Presets" to "Presets",
        "Voz" to "Voice",
        "Diagnóstico" to "Diagnostics",
        "Ajustes" to "Settings",
        "Estado de la conexión con tu Moza R3." to "Connection status with your Moza R3.",
        "Parámetros de la base R3." to "R3 base parameters.",
        "Aro ESX y LED RPM." to "ESX rim and RPM LEDs.",
        "SR-P Lite con Performance Kit." to "SR-P Lite with Performance Kit.",
        "Perfiles por coche AC y ACC." to "Per-car profiles for AC and ACC.",
        "Presets oficiales y guardados." to "Official and saved presets.",
        "Control por voz en español." to "Voice control in English.",
        "Lectura segura del R3." to "Safe reading of the R3.",
        "Preferencias de la app." to "App preferences.",
        "Idioma / Language" to "Language / Idioma",
        "Español" to "Spanish",
        "Automático (sistema)" to "Automatic (system)",
        "Versión de desarrollo" to "Development version",
        "En el juego" to "In game",
        "Ángulo en base" to "Base angle",
        "Fuerza FFB / par" to "FFB force / torque",
        "Inercia natural" to "Natural inertia",
        "Amortiguación / fricción" to "Damping / friction",
        "Ecualizador" to "Equalizer",
        "Filtro de fuerza" to "Force filter",
        "Sin dato" to "No data",
        "(informativo, no se aplica)" to "(informational, not applied)",
        "Sobreviraje a la entrada" to "Oversteer on entry",
        "Sobreviraje en mitad de curva" to "Oversteer mid-corner",
        "Sobreviraje a la salida" to "Oversteer on exit",
        "Sobreviraje" to "Oversteer",
        "Subviraje a la entrada" to "Understeer on entry",
        "Subviraje en mitad de curva" to "Understeer mid-corner",
        "Subviraje a la salida" to "Understeer on exit",
        "Subviraje" to "Understeer",
        "Falta de tracción a la salida" to "Lack of traction on exit",
        "Baches y rebotes" to "Bumps and bouncing",
        "Volante pesado" to "Heavy wheel",
        "Volante ligero" to "Light wheel",
        "Volante vago" to "Vague wheel",
        "Sin detalle" to "No detail",
        "Saturación (clipping)" to "Saturation (clipping)",
        "Latigazos" to "Kicks",
        "Giro excesivo" to "Excessive steering",
        "Foto de" to "Photo of",
        "clase" to "class",
        "guardado en tu móvil" to "saved on your phone",
        "en tu móvil" to "on your phone",
        "No he podido leer tu ajuste actual" to "I could not read your current setting",
    )
}

/** Atajo para pantallas: `Text(t("Coches"))`. */
fun t(spanish: String): String = UiLanguage.t(spanish)
