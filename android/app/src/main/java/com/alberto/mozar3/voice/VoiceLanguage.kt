package com.alberto.mozar3.voice

import java.text.Normalizer
import java.util.Locale

/** Idioma efectivo de voz/UI. Español es el defecto histórico. */
enum class VoiceLanguage { ES, EN }

/** Ajuste del usuario: español, inglés o automático (sistema). */
enum class VoiceLanguageSetting(val labelEs: String, val labelEn: String) {
    SPANISH("Español", "Spanish"),
    ENGLISH("English", "English"),
    SYSTEM("Automático (sistema)", "Automatic (system)");

    fun resolve(systemLocale: Locale = Locale.getDefault()): VoiceLanguage = when (this) {
        SPANISH -> VoiceLanguage.ES
        ENGLISH -> VoiceLanguage.EN
        SYSTEM -> if (systemLocale.language.equals("en", ignoreCase = true)) {
            VoiceLanguage.EN
        } else {
            VoiceLanguage.ES
        }
    }

    fun locale(systemLocale: Locale = Locale.getDefault()): Locale =
        if (resolve(systemLocale) == VoiceLanguage.EN) Locale.US
        else Locale.forLanguageTag("es-ES")
}

/**
 * Puente de inglés sobre los parsers validados en español (v1.2).
 *
 * Entrada: traduce comandos/síntomas/coches/feedback en inglés natural a
 * la forma canónica española que ya entienden [ParameterVoiceParser],
 * [SymptomCopilot], [NaturalCopilot] y [CarVoiceResolver]. Así la
 * seguridad (confirmaciones por riesgo, prohibidos, nunca adivinar,
 * SafeApply con verificación por lectura) es exactamente la misma en
 * ambos idiomas: no hay una segunda gramática que pueda aflojarla.
 *
 * Salida: traduce las respuestas españolas del copiloto a inglés
 * natural (plantillas y frases conocidas; nombres de coche intactos).
 */
object EnglishVoice {

    // ------------------------------------------------------------ entrada

    /** Inglés -> español canónico para los parsers existentes. */
    fun toSpanish(raw: String): String {
        var t = " " + normalizeEn(raw) + " "
        // Números de coche hablados antes que el cardinal genérico.
        t = replacePhrases(t, CAR_NUMBER_PHRASES)
        t = replacePhrases(t, SYMPTOM_PHRASES)
        t = replacePhrases(t, FEEDBACK_PHRASES)
        t = replacePhrases(t, PARAMETER_PHRASES)
        t = replacePhrases(t, COMMAND_PHRASES)
        t = convertEnglishNumbers(t)
        t = replacePhrases(t, WORD_PHRASES)
        return t.replace(Regex("\\s+"), " ").trim()
    }

    /** ¿Parece inglés? Para dictado manual con idioma automático. */
    fun looksEnglish(raw: String): Boolean {
        val t = " " + normalizeEn(raw) + " "
        val markers = listOf(
            " the ", " set ", " increase ", " decrease ", " turn ", " wheel ",
            " understeer", " oversteer", " hang up", " undo", " stiffer",
            " softer", " please", " load ", " apply", " braking",
        )
        return markers.count { t.contains(it) } >= 2
    }

    private fun normalizeEn(raw: String): String {
        val noAccents = Normalizer.normalize(raw.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return noAccents
            .replace("won't", "wont").replace("can't", "cant")
            .replace("doesn't", "doesnt").replace("don't", "dont")
            .replace("it's", "it is").replace("i'm", "i am")
            .replace("%", " percent ").replace("°", " degrees ")
            .replace(Regex("[^a-z0-9. ]"), " ")
            .replace(Regex("\\s+"), " ").trim()
    }

    private fun replacePhrases(text: String, phrases: List<Pair<String, String>>): String {
        var t = text
        for ((en, es) in phrases.sortedByDescending { it.first.length }) {
            t = t.replace(" $en ", " $es ")
        }
        return t
    }

    private val CAR_NUMBER_PHRASES = listOf(
        "nine eleven" to "911",
        "nine ninety two" to "992",
        "nine ninety one" to "991",
        "nine nine two" to "992",
        "gt three" to "gt3",
        "gt four" to "gt4",
        "gt two" to "gt2",
        "gt one" to "gt1",
        "evo two" to "evo dos",
        "m three" to "m tres",
        "m four" to "m cuatro",
        "m two" to "m dos",
        "step one" to "step uno",
        "step two" to "step dos",
        "stage three" to "stage tres",
        "stage two" to "stage dos",
        "stage one" to "stage uno",
    )

    private val SYMPTOM_PHRASES = listOf(
        // Negación con corrección: manda lo segundo.
        "it is not that it wont turn it is that" to "no es que no gire es que",
        "not that it wont turn but" to "no es que no gire es que",
        // Subviraje / sobreviraje con fase.
        "wont turn under braking" to "al frenar no me gira",
        "doesnt turn under braking" to "al frenar no me gira",
        "will not turn under braking" to "al frenar no me gira",
        "understeers on entry" to "subvira a la entrada no me gira",
        "understeer on entry" to "subvira a la entrada no me gira",
        "understeers mid corner" to "subvira en mitad de curva empuja de morro",
        "understeer mid corner" to "subvira en mitad de curva empuja de morro",
        "understeers on exit" to "subvira a la salida se abre de morro",
        "understeer on exit" to "subvira a la salida se abre de morro",
        "pushes wide on exit" to "subvira a la salida se abre de morro",
        "pushes wide" to "empuja de morro",
        "pushing wide" to "empuja de morro",
        "front washes out" to "empuja de morro no me gira",
        "washes out" to "empuja de morro",
        "wont turn" to "no me gira",
        "doesnt turn" to "no me gira",
        "will not turn" to "no me gira",
        "not turning" to "no me gira",
        "goes straight on" to "sigue recto no me gira",
        "understeering" to "subvira empuja de morro",
        "understeers" to "subvira empuja de morro",
        "understeer" to "subvira empuja de morro",
        "rear steps out on exit" to "sobrevira a la salida",
        "rear steps out" to "se me va de atras",
        "steps out on exit" to "sobrevira a la salida",
        "back end steps out" to "se me va de atras",
        "rear slides out" to "se me va de atras derrapa",
        "tail happy on entry" to "se me va de atras a la entrada",
        "tail happy" to "se me va de atras",
        "oversteers on entry" to "sobrevira a la entrada se me va de atras",
        "oversteer on entry" to "sobrevira a la entrada se me va de atras",
        "oversteers mid corner" to "sobrevira en mitad de curva se me va de atras",
        "oversteer mid corner" to "sobrevira en mitad de curva se me va de atras",
        "oversteers on exit" to "sobrevira a la salida",
        "oversteer on exit" to "sobrevira a la salida",
        "oversteering" to "sobrevira se me va de atras",
        "oversteers" to "sobrevira se me va de atras",
        "oversteer" to "sobrevira se me va de atras",
        "spins out" to "se me va de atras trompo",
        "slides at the end of corners" to "se me va al final de las curvas",
        "goes at the end of corners" to "se me va al final de las curvas",
        "slides around" to "derrapa se me va de atras",
        "sliding around" to "derrapa se me va de atras",
        "i want to turn more" to "quiero girar mas",
        "want to turn more" to "quiero girar mas",
        "turn more" to "girar mas",
        "more rotation" to "quiero girar mas",
        "i want to turn less" to "quiero girar menos",
        "want to turn less" to "quiero girar menos",
        "turn less" to "girar menos",
        "too nervous" to "demasiado nervioso gira demasiado",
        "too twitchy" to "demasiado nervioso gira demasiado",
        "too sensitive" to "demasiado nervioso gira demasiado",
        "steering is nervous" to "nervioso de direccion gira demasiado",
        "so it slides less" to "que no derrape tanto",
        "slide less" to "que no derrape tanto",
        "less sliding" to "que no derrape tanto",
        "stop it sliding" to "que no derrape tanto",
        "wheelspins on exit" to "patina a la salida pierdo traccion",
        "wheelspin on exit" to "patina a la salida pierdo traccion",
        "loses traction" to "pierdo traccion patina",
        "no traction" to "sin traccion patina",
        "spins the wheels" to "patina pierdo traccion",
        "bumps throw me around" to "baches me descoloca rebota",
        "kerbs throw me around" to "pianos me descoloca rebota",
        "bouncing over kerbs" to "rebota en los pianos bache",
        "too many bumps" to "baches rebota",
        "wheel is too heavy" to "volante pesado muy duro",
        "steering is too heavy" to "volante pesado muy duro",
        "arms get tired" to "me cansan los brazos pesado",
        "wheel is too light" to "volante ligero muy blando",
        "steering is too light" to "volante ligero muy blando",
        "no weight in the wheel" to "sin peso ligero",
        "vague in the centre" to "vago en el centro",
        "vague in the center" to "vago en el centro",
        "dead in the centre" to "muerto en el centro vago",
        "dead in the center" to "muerto en el centro vago",
        "no feel" to "sin detalle no siento la carretera",
        "no detail" to "sin detalle no siento el agarre",
        "feels flat" to "muy plano sin detalle",
        "clipping" to "clipping saturado",
        "saturating" to "saturado clipping",
        "kicks in my hands" to "latigazos me arranca el volante",
        "wheel kicks" to "latigazos tirones",
        "snatches from my hands" to "me arranca el volante latigazos",
        "on entry" to "a la entrada",
        "on exit" to "a la salida",
        "mid corner" to "en mitad de curva",
        "under braking" to "al frenar",
        "on the brakes" to "al frenar",
        "on throttle" to "al acelerar",
        "getting on the power" to "al acelerar dando gas",
        "at the end of the corner" to "al final de la curva",
        "end of corners" to "final de las curvas",
        "in corners" to "en las curvas",
        "the car" to "el coche",
        "the wheel" to "el volante",
        "steering wheel" to "volante",
        "steering" to "direccion",
    )

    private val FEEDBACK_PHRASES = listOf(
        "that made it worse" to "esto va peor que antes",
        "it made it worse" to "esto va peor que antes",
        "much worse" to "mucho peor",
        "worse than before" to "peor que antes",
        "it is worse" to "esta peor",
        "got worse" to "ha empeorado",
        "worse" to "peor",
        "that worked" to "esto funciono",
        "it worked" to "esto funciono",
        "worked well" to "funciono mucho mejor",
        "much better" to "mucho mejor",
        "feels better" to "va mejor",
        "better now" to "ahora va mejor",
        "that did not work" to "esto no funciono",
        "didnt work" to "no funciono",
        "did not work" to "no funciono",
        "doesnt work" to "no funciona",
        "still the same" to "sigue igual",
        "feels the same" to "esta igual",
        "no difference" to "no noto diferencia",
        "no change" to "sin cambio",
        "the same" to "igual",
        "same" to "igual",
    )

    private val PARAMETER_PHRASES = listOf(
        "maximum steering angle" to "angulo maximo de giro",
        "steering angle" to "angulo de giro",
        "steering lock" to "angulo maximo de giro",
        "wheel rotation" to "grados de giro",
        "rotation" to "rotacion",
        "angle" to "angulo",
        "game force feedback" to "ffb del juego",
        "force feedback strength" to "ffb",
        "force feedback" to "ffb",
        "ffb strength" to "ffb",
        "ffb" to "ffb",
        "maximum torque" to "par maximo",
        "max torque" to "par maximo",
        "torque" to "par",
        "natural inertia" to "inercia natural",
        "mechanical inertia" to "inercia mecanica",
        "inertia" to "inercia",
        "natural damping" to "amortiguacion",
        "damping" to "amortiguacion",
        "damper" to "amortiguacion",
        "natural friction" to "friccion",
        "friction" to "friccion",
        "wheel spring" to "muelle de centrado",
        "centering spring" to "muelle de centrado",
        "spring" to "muelle",
        "maximum steering speed" to "velocidad maxima del volante",
        "max steering speed" to "velocidad maxima",
        "steering speed" to "velocidad de giro",
        "ffb filter" to "filtro ffb",
        "force filter" to "filtro de fuerza",
        "road sensitivity" to "sensibilidad de carretera",
        "speed dependent damping" to "amortiguacion por velocidad",
        "soft limit stiffness" to "rigidez del limite suave",
        "soft limit" to "limite suave",
        "invert ffb" to "invertir ffb",
        "reverse ffb" to "invertir ffb",
        "inverted force" to "fuerza invertida",
        "hands off protection" to "proteccion de manos",
        "hand protection" to "proteccion de manos",
        "ffb curve" to "curva ffb",
        "force curve" to "curva de fuerza",
        "motor temperature" to "temperatura del motor",
        "temperature" to "temperatura",
        "status led" to "led de estado",
        "equalizer band" to "banda del ecualizador",
        "eq band" to "banda ecualizador",
        "equalizer" to "ecualizador",
        "brake curve" to "curva del freno",
        "throttle curve" to "curva del acelerador",
        "brake deadzone" to "zona muerta del freno",
        "throttle deadzone" to "zona muerta del acelerador",
        "deadzone" to "zona muerta",
        "shift light mode" to "modo de luz de cambio",
        "shift light" to "luz de cambio",
        "led brightness" to "brillo led",
        "brightness" to "brillo",
        "led colour" to "color led",
        "led color" to "color led",
        "clutch" to "embrague",
        "brake" to "freno",
        "throttle" to "acelerador",
        "gas pedal" to "acelerador",
        "band" to "banda",
        "gain" to "ganancia",
        "curve" to "curva",
        "filter" to "filtro",
        "leds" to "led",
        "strength" to "fuerza",
        "force" to "fuerza",
    )

    private val COMMAND_PHRASES = listOf(
        // Prohibidos por voz: se traducen para que el rechazo sea el mismo.
        "calibrate the wheel" to "calibra volante",
        "calibrate" to "calibra",
        "calibration" to "calibracion",
        "centre the wheel" to "centra volante",
        "center the wheel" to "centra volante",
        "recenter" to "recentra",
        "recentre" to "recentra",
        "update the firmware" to "firmware",
        "firmware update" to "firmware",
        "factory reset" to "valores de fabrica",
        "reset everything" to "restablece todo",
        "bluetooth mode" to "modo ble",
        "xbox mode" to "modo xbox",
        "pc mode" to "modo pc",
        "usb mode" to "modo usb",
        "map the buttons" to "mapea botones",
        "button mapping" to "mapeo de botones",
        // Llamada / generales.
        "hang up" to "cuelga",
        "end the call" to "termina la llamada",
        "stop the call" to "para la llamada",
        "stop listening" to "deja de escuchar",
        "goodbye copilot" to "adios copiloto",
        "undo that" to "deshaz",
        "undo" to "deshaz",
        "put it back how it was" to "dejalo como estaba",
        "back how it was" to "como estaba",
        "how it was before" to "como antes",
        "save my setting" to "guarda mi ajuste",
        "save this setting" to "guarda este ajuste",
        "save it" to "guarda mi ajuste",
        "what can i say" to "que puedo decir",
        "what can i change" to "que puedo cambiar",
        "help" to "ayuda",
        "make it stiffer" to "mas duro",
        "make it harder" to "mas duro",
        "stiffer" to "mas duro",
        "harder" to "mas duro",
        "more stiffness" to "mas dureza",
        "make it softer" to "mas blando",
        "softer" to "mas blando",
        "lighter steering" to "mas blando",
        "how is it set up" to "como lo llevo",
        "how have i got it" to "como lo llevo",
        "current setup" to "como lo llevo",
        "what is it set to" to "a cuanto lo llevo",
        // Confirmaciones.
        "yes please" to "si",
        "go ahead" to "adelante",
        "do it" to "hazlo",
        "apply it" to "aplica",
        "sounds good" to "vale",
        "of course" to "claro",
        "exactly" to "exacto",
        "correct" to "correcto",
        "cancel that" to "cancela",
        "cancel" to "cancela",
        "forget it" to "olvidalo",
        "never mind" to "dejalo",
        "leave it" to "dejalo",
        "no thanks" to "no",
        // Coches.
        "load the" to "ponme el",
        "load" to "ponme",
        "put me in the" to "ponme el",
        "give me the" to "dame el",
        "i want the" to "quiero el",
        "i want" to "quiero",
        "switch to the" to "cambia al",
        "switch to" to "cambia a",
        "change to the" to "cambia al",
        "lets go with the" to "vamos con el",
        "in competizione" to "de competizione",
        "from competizione" to "de competizione",
        "in assetto corsa" to "de assetto corsa",
        "from assetto corsa" to "de assetto corsa",
        "the other one" to "el otro",
        "the other" to "el otro",
        "first one" to "primero",
        "second one" to "segundo",
        "third one" to "tercero",
        "fourth one" to "cuarto",
        // Verbos y magnitudes.
        "turn up" to "sube",
        "turn down" to "baja",
        "increase" to "sube",
        "raise" to "sube",
        "decrease" to "baja",
        "lower" to "baja",
        "reduce" to "baja",
        "set it to" to "ponlo a",
        "set to" to "a",
        "set" to "pon",
        "put it at" to "ponlo a",
        "leave it at" to "dejalo a",
        "turn it off" to "apaga",
        "switch off" to "apaga",
        "turn off" to "apaga",
        "turn it on" to "enciende",
        "switch on" to "enciende",
        "turn on" to "enciende",
        "enable" to "activa",
        "disable" to "desactiva",
        "reset" to "restablece",
        "restore" to "restaura",
        "a little bit" to "un pelin",
        "a little" to "un poco",
        "a bit" to "un poco",
        "slightly" to "ligeramente",
        "a lot" to "mucho",
        "quite a lot" to "bastante",
        "maximum" to "maximo",
        "max" to "maximo",
        "minimum" to "minimo",
        "full" to "a tope",
        "half" to "mitad",
        "percent" to "",
        "degrees" to "grados",
        "points" to "puntos",
        "point" to "punto",
        "per side" to "por lado",
        "each side" to "por lado",
        "level" to "nivel",
        "how much" to "cuanto",
        "what value" to "que valor",
        "tell me" to "dime",
        "please" to "porfa",
        "hey" to "oye",
        "sorry" to "perdon",
        "no better" to "no mejor",
        "i mean" to "quiero decir",
        "wait" to "espera",
        "and then" to "y luego",
        "then" to "luego",
        "more" to "mas",
        "less" to "menos",
        "yes" to "si",
        "yeah" to "si",
        "yep" to "si",
        "okay" to "vale",
        "ok" to "vale",
        "sure" to "claro",
        "stop" to "para",
        "first" to "primero",
        "second" to "segundo",
        "third" to "tercero",
        "fourth" to "cuarto",
        "fifth" to "quinto",
        "sixth" to "sexto",
        "red" to "rojo",
        "blue" to "azul",
        "green" to "verde",
        "yellow" to "amarillo",
        "white" to "blanco",
        "orange" to "naranja",
        "purple" to "morado",
        "pink" to "rosa",
        "cyan" to "cian",
        "linear" to "lineal",
        "progressive" to "progresiva",
        "soft" to "suave",
        "hard" to "duro",
    )

    private val WORD_PHRASES = listOf(
        "and" to "y",
        "the" to "el",
        "to" to "a",
        "at" to "a",
        "in" to "en",
        "of" to "de",
        "for" to "para",
        "with" to "con",
        "without" to "sin",
        "is" to "es",
        "it" to "eso",
    )

    private val EN_UNITS = mapOf(
        "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4,
        "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9,
        "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13,
        "fourteen" to 14, "fifteen" to 15, "sixteen" to 16,
        "seventeen" to 17, "eighteen" to 18, "nineteen" to 19,
    )
    private val EN_TENS = mapOf(
        "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50,
        "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90,
    )

    /** Cardinales ingleses -> dígitos (los parsers aceptan dígitos). */
    private fun convertEnglishNumbers(text: String): String {
        val tokens = text.trim().split(" ").filter { it.isNotEmpty() }
        val out = mutableListOf<String>()
        var i = 0
        while (i < tokens.size) {
            val parsed = parseEnglishCardinal(tokens, i)
            if (parsed != null) {
                out += parsed.first.toString()
                i = parsed.second
            } else {
                out += tokens[i]
                i++
            }
        }
        return " " + out.joinToString(" ") + " "
    }

    private fun parseEnglishCardinal(tokens: List<String>, start: Int): Pair<Int, Int>? {
        var i = start
        var total = 0
        var consumed = false
        // "two thousand twenty three", "one thousand five hundred"
        val head = parseBelowThousand(tokens, i)
        if (head != null && tokens.getOrNull(head.second) == "thousand") {
            total += head.first * 1000
            i = head.second + 1
            consumed = true
            if (tokens.getOrNull(i) == "and") i++
            parseBelowThousand(tokens, i)?.let { total += it.first; i = it.second }
            return total to i
        }
        if (tokens.getOrNull(i) == "thousand") {
            total += 1000
            i++
            consumed = true
            parseBelowThousand(tokens, i)?.let { total += it.first; i = it.second }
            return total to i
        }
        val below = parseBelowThousand(tokens, i) ?: return null
        total += below.first
        i = below.second
        consumed = true
        return if (consumed) total to i else null
    }

    private fun parseBelowThousand(tokens: List<String>, start: Int): Pair<Int, Int>? {
        var i = start
        var total = 0
        var consumed = false
        val unit = tokens.getOrNull(i)?.let { EN_UNITS[it] }
        if (unit != null && unit in 1..9 && tokens.getOrNull(i + 1) == "hundred") {
            total += unit * 100
            i += 2
            consumed = true
            if (tokens.getOrNull(i) == "and") i++
        } else if (tokens.getOrNull(i) == "hundred") {
            total += 100
            i++
            consumed = true
            if (tokens.getOrNull(i) == "and") i++
        }
        val ten = tokens.getOrNull(i)?.let { EN_TENS[it] }
        if (ten != null) {
            total += ten
            i++
            consumed = true
            val u = tokens.getOrNull(i)?.let { EN_UNITS[it] }
            if (u != null && u in 1..9) {
                total += u
                i++
            }
            return total to i
        }
        val u = tokens.getOrNull(i)?.let { EN_UNITS[it] }
        if (u != null) {
            if (u == 0 && consumed) return total to i
            total += u
            i++
            consumed = true
        }
        return if (consumed) total to i else null
    }

    // ------------------------------------------------------------- salida

    /** Español del copiloto -> inglés natural (nombres de coche intactos). */
    fun fromSpanish(raw: String): String {
        if (raw.isBlank()) return raw
        var t = raw
        for ((es, en) in OUTPUT_PHRASES.sortedByDescending { it.first.length }) {
            t = t.replace(es, en, ignoreCase = true)
        }
        // Palabras sueltas frecuentes que queden, sin tocar mayúsculas
        // internas de nombres propios (solo minúsculas conocidas).
        for ((es, en) in OUTPUT_WORDS) {
            t = t.replace(Regex("(?<![A-Za-zÁÉÍÓÚÑáéíóúñ])$es(?![A-Za-zÁÉÍÓÚÑáéíóúñ])"), en)
        }
        return t.replace("¿", "").replace("¡", "")
            .replace("«", "“").replace("»", "”")
    }

    private val OUTPUT_PHRASES = listOf(
        "Fuerza FFB del juego" to "Game force feedback",
        "fuerza FFB del juego" to "game force feedback",
        "Fuerza FFB" to "Force feedback",
        "fuerza FFB" to "force feedback",
        "Ángulo máximo de giro" to "Maximum steering angle",
        "ángulo máximo de giro" to "maximum steering angle",
        "Ángulo máximo del juego" to "Maximum game steering angle",
        "ángulo máximo del juego" to "maximum game steering angle",
        "Par máximo" to "Maximum torque",
        "par máximo" to "maximum torque",
        "Inercia natural" to "Natural inertia",
        "inercia natural" to "natural inertia",
        "Inercia mecánica" to "Mechanical inertia",
        "inercia mecánica" to "mechanical inertia",
        "Amortiguación mecánica" to "Mechanical damping",
        "amortiguación mecánica" to "mechanical damping",
        "Amortiguación por velocidad" to "Speed-dependent damping",
        "amortiguación por velocidad" to "speed-dependent damping",
        "Amortiguación" to "Damping",
        "amortiguación" to "damping",
        "Fricción mecánica" to "Mechanical friction",
        "fricción mecánica" to "mechanical friction",
        "Fricción" to "Friction",
        "fricción" to "friction",
        "Muelle de centrado" to "Centering spring",
        "muelle de centrado" to "centering spring",
        "Velocidad máxima del volante" to "Maximum steering speed",
        "velocidad máxima del volante" to "maximum steering speed",
        "velocidad máxima de giro" to "maximum steering speed",
        "Filtro FFB del juego" to "Game FFB filter",
        "filtro FFB" to "FFB filter",
        "Sensibilidad de carretera" to "Road sensitivity",
        "sensibilidad de carretera" to "road sensitivity",
        "Protección de manos fuera" to "Hands-off protection",
        "protección de manos" to "hand protection",
        "Invertir FFB" to "Invert FFB",
        "invertir FFB" to "invert FFB",
        "Curva de fuerza" to "Force curve",
        "curva de fuerza" to "force curve",
        "Temperatura del motor" to "Motor temperature",
        "temperatura del motor" to "motor temperature",
        "ecualizador banda" to "equalizer band",
        "banda del ecualizador" to "equalizer band",
        "del ecualizador" to "of the equalizer",
        "ecualizador" to "equalizer",
        "por ciento" to "percent",
        "grados" to "degrees",
        "puntos" to "points",
        "Di sí o no" to "Say yes or no",
        "di «sí» o «no»" to "say “yes” or “no”",
        "Di «sí» o «aplícalo», o «no» para dejarlo como está" to
            "Say “yes” or “apply it”, or “no” to leave it as it is",
        "¿Lo aplico?" to "Shall I apply it?",
        "¿Seguro?" to "Are you sure?",
        "No he cambiado nada" to "I haven't changed anything",
        "no he cambiado nada" to "I haven't changed anything",
        "No aplico nada" to "I'm not applying anything",
        "no aplico nada" to "I'm not applying anything",
        "Sin conexión con tu R3 no aplico el ajuste de la base" to
            "Without a connection to your R3 I won't apply the base adjustment",
        "Conéctalo y repítemelo" to "Connect it and tell me again",
        "En el juego (solo sugerencia, la app no lo toca):" to
            "In the game (suggestion only, the app doesn't touch it):",
        "Plan de prueba, un cambio cada vez:" to "Test plan, one change at a time:",
        "Prueba 1, un solo cambio:" to "Test 1, a single change:",
        "Prueba 1 (un solo cambio):" to "Test 1 (a single change):",
        "Da dos o tres vueltas a la misma curva y dime" to
            "Do two or three laps through the same corner and tell me",
        "da dos o tres vueltas a la misma curva y dime" to
            "do two or three laps through the same corner and tell me",
        "«funcionó», «igual» o «peor»" to "“worked”, “same” or “worse”",
        "No me parece buena idea repetir" to "I don't think repeating",
        "porque ya fue a peor en este coche para este síntoma" to
            "is a good idea because it already made it worse on this car for this symptom",
        "porque ya quedó igual en este coche para este síntoma" to
            "is a good idea because it already made no difference on this car for this symptom",
        "porque ya no funcionó en este coche para este síntoma" to
            "is a good idea because it already didn't work on this car for this symptom",
        "Vetado por tu memoria:" to "Vetoed by your memory:",
        "También he oído otro síntoma; lo tratamos después, un cambio cada vez para saber qué funciona" to
            "I also heard another symptom; we'll deal with it afterwards, one change at a time so we know what works",
        "Para este síntoma ya probamos lo prudente en la base y no quiero repetir lo que no funcionó" to
            "For this symptom we've already tried the sensible base adjustments and I don't want to repeat what didn't work",
        "Queda la parte del juego, que te la dejo en pantalla" to
            "That leaves the in-game part, which I've put on screen for you",
        "Si funciona, lo guardamos; si no, lo deshacemos y pasamos al siguiente paso sin repetir este" to
            "If it works, we keep it; if not, we undo it and move to the next step without repeating this one",
        "Sin pasos nuevos en la base: lo prudente ya se probó en este coche. Toca la parte del juego o deshacer" to
            "No new base steps: the sensible options have already been tried on this car. It's the in-game part, or undo",
        "Aplica solo" to "Apply only",
        "Llamada terminada" to "Call ended",
        "Vale, cuelgo. Buena tanda, Alberto" to "OK, hanging up. Good stint, Alberto",
        "Hola, Alberto. Soy tu copiloto. Te escucho: dime qué coche ponemos o qué notas en pista. Di «cuelga» cuando quieras terminar" to
            "Hi Alberto, I'm your copilot. I'm listening: tell me which car to load or what you're feeling on track. Say “hang up” whenever you want to finish",
        "No te he entendido" to "I didn't catch that",
        "No he entendido qué ajuste quieres cambiar. Puedes decir, por ejemplo, «fricción al quince» o «giro a quinientos cuarenta grados»" to
            "I didn't understand which setting you want to change. You can say, for example, “friction to fifteen” or “steering angle to five hundred forty degrees”",
        "No estoy conectado al volante; dejo el cambio pendiente y no lo doy por aplicado" to
            "I'm not connected to the wheel; I'll leave the change pending and won't pretend it's applied",
        "Eso no lo hago por voz por seguridad; está en la app oficial o en pantalla con confirmación fuerte" to
            "I don't do that by voice for safety; it's in the official app or on screen with a strong confirmation",
        "Tu equipo no tiene eso:" to "Your kit doesn't have that:",
        "no aplica a tu R3, aro ESX y pedales SR-P Lite" to
            "doesn't apply to your R3, ESX rim and SR-P Lite pedals",
        "existe en la app oficial, pero aún no lo puedo cambiar desde aquí sin validar su comando" to
            "exists in the official app, but I can't change it from here yet without validating its command",
        "activado" to "on",
        "desactivado" to "off",
        "restablecido al valor del perfil" to "reset to the profile value",
        "subir" to "increase",
        "bajar" to "decrease",
        "Consultar" to "Check",
        "consultar" to "check",
        "de Competizione" to "from Competizione",
        "de Assetto Corsa" to "from Assetto Corsa",
        "Hay" to "There are",
        "coches con ese nombre. Dime la clase, el año o el sufijo, por ejemplo:" to
            "cars with that name. Tell me the class, year or suffix, for example:",
        "No lo he reconocido. Dime la marca y el modelo completo" to
            "I didn't recognise it. Tell me the make and full model",
        "¿Cuál:" to "Which one:",
        "¿De Assetto Corsa o de Competizione?" to "From Assetto Corsa or Competizione?",
        "¿Qué coche de" to "Which car from",
        "Dime la marca y el modelo completo" to "Tell me the make and full model",
        "Ese coche no lo tengo en" to "I don't have that car in",
        "no te cargo el del otro juego" to "I won't load the one from the other game",
        "subviraje" to "understeer",
        "Subviraje" to "Understeer",
        "sobreviraje" to "oversteer",
        "Sobreviraje" to "Oversteer",
        "subvira" to "understeers",
        "sobrevira" to "oversteers",
        "Cancelado. No he cambiado nada." to "Cancelled. I haven't changed anything.",
        "Confirmado." to "Confirmed.",
        "Se verificará leyendo el R3; sin lectura que coincida no se da por aplicado." to "It will be verified by reading the R3 back; without a matching read-back it won't count as applied.",
        "Listo para aplicar:" to "Ready to apply:",
        "No hay ningún cambio verificado que deshacer." to "There is no verified change to undo.",
        "Deshago el último cambio verificado" to "Undoing the last verified change",
        "y lo compruebo leyendo el R3" to "and checking it by reading the R3",
        "¿Seguro?" to "Are you sure?",
        "Di sí o no." to "Say yes or no.",
        "Di sí o no" to "Say yes or no",
        "No he entendido la respuesta." to "I didn't understand the answer.",
        "No he entendido qué ajuste quieres cambiar. No aplico nada." to "I didn't understand which setting you want to change. I'm not applying anything.",
        "No estoy conectado al volante; no aplico nada ni lo doy por aplicado." to "I'm not connected to the wheel; I'm not applying anything or pretending it's applied.",
        "Al conectar, pídemelo otra vez y lo leo antes de cambiarlo." to "When it's connected, ask me again and I'll read it before changing it.",
        "Eso no se puede aplicar aunque confirmes; no he cambiado nada." to "That can't be applied even if you confirm; I haven't changed anything.",
        "La calibración y el recentrado no van por voz; están en la app" to "Calibration and recentering don't go by voice; they're in the app",
        "El firmware no se toca por voz; está en la app oficial. No aplico nada." to "Firmware isn't touched by voice; it's in the official app. I'm not applying anything.",
        "El modo BLE no se toca por voz: podría cortar la conexión. No aplico nada." to "BLE mode isn't touched by voice: it could cut the connection. I'm not applying anything.",
        "El reset a valores de fábrica no va por voz; está en la app" to "Factory reset doesn't go by voice; it's in the app",
        "oficial. No aplico nada." to "official app. I'm not applying anything.",
        "oficial o en pantalla con confirmación fuerte" to "official app or on screen with a strong confirmation",
        "Micrófono no permitido. Puedes seguir usando la app a mano o permitir el micrófono en ajustes." to "Microphone not allowed. You can keep using the app by hand or allow the microphone in settings.",
        "Este móvil no tiene reconocimiento de voz disponible. Puedes usar la app a mano." to "This phone has no speech recognition available. You can use the app by hand.",
        "Falta el permiso de micrófono. Se usa solo cuando tocas el micrófono; la app no escucha en segundo plano." to "Microphone permission is missing. It's only used when you tap the microphone; the app doesn't listen in the background.",
        "El micrófono no ha dado señal en 9 segundos. Prueba «Dictado del sistema» o escribe el comando abajo." to "The microphone gave no signal for 9 seconds. Try “System dictation” or type the command below.",
        "No puedo responder por voz en este móvil; te lo muestro en pantalla." to "I can't reply by voice on this phone; I'll show it on screen.",
        "Falta la voz en el idioma elegido en este móvil; te respondo en pantalla." to "The voice for the chosen language is missing on this phone; I'll reply on screen.",
        "Ha fallado el micrófono. Revisa que ninguna otra app lo esté usando e inténtalo de nuevo." to "The microphone failed. Check no other app is using it and try again.",
        "Algo ha fallado al escuchar. Inténtalo de nuevo." to "Something went wrong while listening. Try again.",
        "Sin conexión para reconocer la voz. Revisa internet o inténtalo de nuevo; también puedes usar la app a mano." to "No connection to recognise speech. Check the internet or try again; you can also use the app by hand.",
        "La conexión ha tardado demasiado reconociendo la voz. Inténtalo de nuevo." to "The connection took too long recognising speech. Try again.",
        "No te he entendido. Toca el micrófono e inténtalo de nuevo, por ejemplo: «más duro»." to "I didn't understand you. Tap the microphone and try again, for example: “stiffer”.",
        "El reconocimiento de voz está ocupado. Espera un momento e inténtalo de nuevo." to "Speech recognition is busy. Wait a moment and try again.",
        "El servicio de voz ha fallado. Inténtalo de nuevo en un momento." to "The voice service failed. Try again in a moment.",
        "No he oído nada. Toca el micrófono y di el comando, por ejemplo: «fricción al quince»." to "I didn't hear anything. Tap the microphone and say the command, for example: “friction to fifteen”.",
        "Demasiados intentos seguidos. Espera un momento e inténtalo de nuevo." to "Too many attempts in a row. Wait a moment and try again.",
        "Este móvil no reconoce voz en español de España. Puedes usar la app a mano." to "This phone doesn't recognise speech in the chosen language. You can use the app by hand.",
        "La voz en español no está descargada en este móvil. Descárgala en los ajustes de reconocimiento de voz o usa la app a mano." to "The voice for the chosen language isn't downloaded on this phone. Download it in the speech recognition settings or use the app by hand.",
        "Algo ha fallado con la voz. No he cambiado nada; inténtalo de nuevo o usa la app a mano." to "Something went wrong with voice. I haven't changed anything; try again or use the app by hand.",
        "Ya estás al 100 % de fuerza: no puedo subir más sin" to "You're already at 100% force: I can't go higher without",
        "saturar. No aplico nada." to "saturating. I'm not applying anything.",
        "¿Lo dejo en 100 %?" to "Shall I leave it at 100%?",
        "y saturaría: el tope es 100 %." to "and it would saturate: the limit is 100%.",
        "Eso pediría" to "That would ask for",
        "y el mínimo es 0 %. ¿Lo dejo a 0 %?" to "and the minimum is 0%. Shall I leave it at 0%?",
        "No lo capo en silencio ni aplico nada." to "I won't silently cap it or apply anything.",
        "Primero leo" to "First I'll read",
        "del R3 sin cambiar nada y te lo digo." to "from the R3 without changing anything and tell you.",
        "sin cambiar nada" to "without changing anything",
        "necesita confirmación" to "needs confirmation",
        "Mezclas una consulta con un cambio; dímelos por partes." to "You're mixing a query with a change; tell me one at a time.",
        "No ha casado ninguna opción. Dime el número o el nombre," to "No option matched. Tell me the number or the name,",
        "No ha casado ninguna opción. Dime el número, el juego" to "No option matched. Tell me the number, the game",
        "Guardar el ajuste lo hace la capa de perfiles: te preguntará" to "Saving the setting is done by the profiles layer: it will ask you",
        "Invertir la fuerza o la protección de manos se" to "Inverting the force or hand protection is",
        "hace en pantalla con confirmación fuerte" to "done on screen with a strong confirmation",
        "El ángulo total debe ser par (en cable va por lado)" to "The total angle must be even (on the wire it's per side)",
        "El par máximo oficial va de 50 a 100 por ciento y pediste" to "Official maximum torque goes from 50 to 100 percent and you asked for",
        "no trae valores aplicables; no aplico nada." to "has no applicable values; I'm not applying anything.",
        "He reconocido" to "I recognised",
        "pero su perfil" to "but its profile",
        "Perfil de" to "Profile for",
        "cargado y verificado" to "loaded and verified",
        "aplicado y verificado" to "applied and verified",
        "verificado leyendo el R3" to "verified by reading the R3",
        "sin verificar" to "unverified",
        "pendiente" to "pending",
        "actual" to "current",
        "nuevo" to "new",
        "valor" to "value",
        "rango seguro" to "safe range",
        "fuera del rango" to "outside the range",
        "demasiado alto" to "too high",
        "demasiado bajo" to "too low",
    )

    private val OUTPUT_WORDS = listOf(
        "vale" to "OK",
        "listo" to "ready",
        "hecho" to "done",
        "perfecto" to "perfect",
        "gracias" to "thanks",
        "coche" to "car",
        "coches" to "cars",
        "volante" to "wheel",
        "curva" to "corner",
        "curvas" to "corners",
        "ajuste" to "setting",
        "ajustes" to "settings",
        "fuerza" to "force",
        "duro" to "stiff",
        "blando" to "soft",
        "suave" to "smooth",
        "antes" to "before",
        "ahora" to "now",
        "después" to "afterwards",
        "también" to "also",
        "porque" to "because",
        "pero" to "but",
        "cuando" to "when",
        "quiero" to "I want",
        "puedes" to "you can",
        "dime" to "tell me",
        "pruébalo" to "try it",
        "salimos" to "shall we go out",
        "pista" to "track",
        "juego" to "game",
        "base" to "base",
        "perfil" to "profile",
        "guardado" to "saved",
        "vetado" to "vetoed",
        "repito" to "repeat it",
        "funcionó" to "worked",
        "igual" to "the same",
        "peor" to "worse",
        "mejor" to "better",
        "entrada" to "entry",
        "salida" to "exit",
        "mitad" to "middle",
        "frenar" to "braking",
        "acelerar" to "accelerating",
        "tracción" to "traction",
        "agarre" to "grip",
        "morro" to "front end",
        "cola" to "rear",
        "atrás" to "rear",
        "detalle" to "detail",
        "pesado" to "heavy",
        "ligero" to "light",
        "vago" to "vague",
        "centro" to "centre",
        "baches" to "bumps",
        "pianos" to "kerbs",
        "latigazos" to "kicks",
        "saturación" to "saturation",
        "probable" to "likely",
        "diagnóstico" to "diagnosis",
        "síntoma" to "symptom",
        "memoria" to "memory",
        "paso" to "step",
        "vueltas" to "laps",
        "misma" to "same",
        "solo" to "only",
        "cada" to "each",
        "vez" to "time",
        "sin" to "without",
        "con" to "with",
        "para" to "for",
        "este" to "this",
        "esta" to "this",
        "esto" to "this",
        "ese" to "that",
        "esa" to "that",
        "que" to "that",
        "los" to "the",
        "las" to "the",
        "una" to "a",
        "uno" to "one",
        "dos" to "two",
        "tres" to "three",
        "el" to "the",
        "la" to "the",
        "de" to "of",
        "en" to "in",
        "a" to "to",
        "y" to "and",
        "o" to "or",
        "no" to "not",
        "sí" to "yes",
        "si" to "if",
        "se" to "it",
        "me" to "me",
        "te" to "you",
        "lo" to "it",
        "al" to "to the",
        "del" to "of the",
    )
}
