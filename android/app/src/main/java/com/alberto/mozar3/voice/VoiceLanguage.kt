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

    /**
     * Español del copiloto -> inglés natural (nombres de coche intactos).
     *
     * Capas, de más específica a más genérica:
     *  1. Si el texto ya es inglés (frases nativas EN que vuelven a pasar
     *     por `loc()`/`speak()`), se devuelve tal cual: retraducirlo lo
     *     rompía («a» -> «to», «no» -> «not»).
     *  2. Plantillas conocidas con valores (errores BLE/SafeApply,
     *     confirmaciones, historial, diagnósticos): regex con capturas
     *     que conservan números, ids y nombres.
     *  3. Frases y nombres de parámetro conocidos.
     *  4. Palabras sueltas con frontera de palabra (nunca dentro de un
     *     nombre propio capitalizado a mitad de frase).
     */
    fun fromSpanish(raw: String): String {
        if (raw.isBlank()) return raw
        if (isProbablyEnglish(raw)) return raw
        var t = raw
        for ((pattern, replacement) in OUTPUT_TEMPLATES) {
            // Expansión propia: un grupo opcional que no casa (unidad
            // ausente) se sustituye por vacío, nunca rompe.
            t = pattern.replace(t) { match -> expandTemplate(replacement, match) }
        }
        for ((es, en) in OUTPUT_PHRASES_SORTED) {
            t = t.replace(es, en, ignoreCase = true)
        }
        for ((regex, en) in OUTPUT_WORD_REGEXES) {
            t = replaceWord(t, regex, en)
        }
        return t.replace("¿", "").replace("¡", "")
            .replace("«", "“").replace("»", "”")
            .replace(Regex("(\\d),(\\d)"), "$1.$2")
            .replace(Regex("(\\d) %"), "$1%")
    }

    /**
     * ¿Ya es inglés? Marcadores ingleses inconfundibles y ningún
     * marcador español. Un texto mixto (mitad traducido por el
     * diccionario UI) sigue pasando por el traductor.
     */
    private fun isProbablyEnglish(raw: String): Boolean {
        val tokens = normalizeEn(raw).split(" ").filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false
        val en = tokens.count { it in EN_MARKERS }
        val es = tokens.count { it in ES_MARKERS }
        return (en >= 3 && es == 0) || (en >= 6 && es <= 1 && en > es * 3)
    }

    private val EN_MARKERS = setOf(
        "the", "and", "you", "your", "yours", "shall", "say", "try",
        "wheel", "car", "cars", "force", "ready", "apply", "applied",
        "change", "changes", "setting", "settings", "profile", "loaded",
        "connected", "connection", "without", "with", "for", "from",
        "this", "that", "what", "which", "when", "tell", "check",
        "reading", "written", "nothing", "already", "before", "after",
        "because", "please", "thanks", "hello", "hang", "listening",
        "understand", "worked", "worse", "better", "same", "corner",
        "track", "game", "base", "value", "percent", "degrees",
        "points", "maximum", "minimum", "damping", "friction",
        "steering", "angle", "torque", "inertia", "spring", "speed",
        "gain", "brake", "throttle", "clutch", "curve", "band",
        "equalizer", "filter", "sensitivity", "road", "hands",
        "temperature", "brightness", "button", "buttons", "screen",
        "microphone", "permission", "voice", "error", "code",
        "history", "memory", "symptom", "diagnosis", "test", "plan",
        "step", "laps", "session", "user", "official", "app",
        "isnt", "dont", "wont", "cant", "didnt", "havent", "lets",
        "we", "weve", "ill", "im", "its", "it", "is", "are", "was",
        "will", "would", "can", "could", "should", "not", "only",
        "one", "two", "three", "first", "second", "now", "then",
        "again", "still", "more", "less", "much", "little", "stiffer",
        "softer", "heavy", "light", "vague", "detail", "grip",
        "understeer", "oversteer", "entry", "exit", "mid",
    )

    private val ES_MARKERS = setOf(
        "el", "la", "los", "las", "de", "del", "que", "una", "uno",
        "unas", "unos", "con", "para", "por", "sin", "al", "es",
        "esta", "este", "esto", "ese", "esa", "eso", "he", "ha",
        "te", "lo", "le", "su", "tu", "mi", "mas", "pero", "porque",
        "cuando", "como", "ajuste", "ajustes", "coche", "coches",
        "volante", "fuerza", "perfil", "juego", "curva", "curvas",
        "pista", "quiero", "puedes", "dime", "pruebalo", "aplicar",
        "aplica", "aplico", "cambiar", "guardar", "deshacer", "leer",
        "escribir", "conectado", "conexion", "lectura", "escritura",
        "permiso", "microfono", "voz", "errores", "codigo", "estado",
        "historial", "memoria", "sintoma", "diagnostico", "consejo",
        "prueba", "paso", "vuelta", "vueltas", "sesion", "usuario",
        "oficial", "nada", "ya", "antes", "despues", "tambien",
        "siempre", "nunca", "solo", "cada", "vez", "si", "no",
        "grados", "puntos", "ciento", "friccion", "amortiguacion",
        "inercia", "muelle", "velocidad", "angulo", "giro", "par",
        "limite", "suave", "rigidez", "filtro", "sensibilidad",
        "carretera", "proteccion", "manos", "temperatura", "brillo",
        "botones", "pantalla", "marcha", "revoluciones", "zona",
        "muerta", "salida", "entrada", "nivel", "indice", "unidad",
        "valor", "rango", "seguro", "lista", "blanca", "negra",
        "comando", "freno", "acelerador", "embrague", "banda",
        "ganancia", "centrado", "ecualizador", "pantalla",
    )

    /** Palabra suelta: minúscula siempre; capitalizada solo a inicio de frase. */
    private fun replaceWord(text: String, regex: Regex, en: String): String {
        return regex.replace(text) { match ->
            val word = match.value
            when {
                word.first().isLowerCase() -> en
                isSentenceStart(text, match.range.first) ->
                    en.replaceFirstChar { it.uppercaseChar() }
                else -> word // nombre propio a mitad de frase: intacto
            }
        }
    }

    /** Sustituye $1..$9 por las capturas; grupo ausente = vacío. */
    private fun expandTemplate(replacement: String, match: MatchResult): String =
        Regex("\\$(\\d)").replace(replacement) { ref ->
            val group = ref.groupValues[1].toInt()
            match.groups.elementAtOrNull(group)?.value ?: ""
        }

    private fun isSentenceStart(text: String, index: Int): Boolean {
        var i = index - 1
        while (i >= 0 && text[i] == ' ') i--
        if (i < 0) return true
        return text[i] in ".!?:;\n«“\"'(-—·•"
    }

    private val OUTPUT_PHRASES_SORTED: List<Pair<String, String>> by lazy {
        OUTPUT_PHRASES.sortedByDescending { it.first.length }
    }

    private val OUTPUT_WORD_REGEXES: List<Pair<Regex, String>> by lazy {
        OUTPUT_WORDS.sortedByDescending { it.first.length }.map { (es, en) ->
            Regex(
                "(?<![A-Za-zÁÉÍÓÚÑáéíóúñ])" + Regex.escape(es) +
                    "(?![A-Za-zÁÉÍÓÚÑáéíóúñ])",
                RegexOption.IGNORE_CASE,
            ) to en
        }
    }

    /**
     * Plantillas dinámicas conocidas (voz, safety, BLE, historial).
     * El orden importa: primero las más específicas. Las capturas que
     * traen nombres ES se traducen después en la capa de frases.
     */
    private val OUTPUT_TEMPLATES: List<Pair<Regex, String>> = listOf(
        // ---- VoiceApplyPlan / ParameterVoiceParser: perfiles y coches
        Regex("He reconocido (.+?), pero su perfil aún no está cargado; no aplico nada a ciegas\\.") to
            "I recognised $1, but its profile isn't loaded yet; I'm not applying anything blind.",
        Regex("El perfil cargado \\((.+?)\\) no coincide con el coche reconocido \\((.+?)\\); no aplico nada\\.") to
            "The loaded profile ($1) doesn't match the recognised car ($2); I'm not applying anything.",
        Regex("El perfil de (.+?) no trae valores aplicables; no aplico nada\\.") to
            "The $1 profile has no applicable values; I'm not applying anything.",
        Regex("El perfil trae «(.+?)» \\(invertir FFB / protección de manos\\), que nunca se aplica desde un perfil; no aplico el perfil\\. Pídelo solo, por su nombre, si quieres cambiarlo\\.") to
            "The profile contains “$1” (invert FFB / hand protection), which is never applied from a profile; I'm not applying the profile. Ask for it on its own, by name, if you want to change it.",
        Regex("El perfil trae «(.+?)», que no está en la lista blanca de voz \\(filtro, curva o dato informativo\\); no aplico el perfil\\.") to
            "The profile contains “$1”, which isn't on the voice allowlist (filter, curve or informational data); I'm not applying the profile.",
        Regex("Perfil de (.+?) \\((Competizione|Assetto Corsa)\\): (\\d+) ajustes\\.") to
            "$1 profile ($2): $3 settings.",
        Regex(" solo informativo, no se escribe: (.+?)\\.") to
            " informational only, not written: $1.",
        Regex("Hay (\\d+) coches con ese nombre\\. Dime la clase, el año o el sufijo, por ejemplo: (.+?)\\.") to
            "There are $1 cars with that name. Tell me the class, year or suffix, for example: $2.",
        Regex("¿Qué coche de (.+?)\\? Dime la marca y el modelo completo\\.") to
            "Which car from $1? Tell me the make and full model.",
        Regex("Ese coche no lo tengo en (.+?); no te cargo el del otro juego\\. Dime la marca y el modelo completo\\.") to
            "I don't have that car in $1; I won't load the one from the other game. Tell me the make and full model.",
        Regex("¿Cuál: (.+?)\\?") to "Which one: $1?",
        // ---- dureza / saturación
        Regex("Primero leo la fuerza actual del R3 y luego la subo; sin lectura no adivino el punto de partida\\.") to
            "First I'll read the current force from the R3 and then increase it; without a reading I won't guess the starting point.",
        Regex("Primero leo la fuerza actual del R3 y luego la bajo; sin lectura no adivino el punto de partida\\.") to
            "First I'll read the current force from the R3 and then decrease it; without a reading I won't guess the starting point.",
        Regex("La fuerza leída \\((\\d+) %\\) no es válida; no aplico nada\\.") to
            "The force read back ($1%) isn't valid; I'm not applying anything.",
        Regex("Ya estás a tope: la fuerza está al (\\d+) % y no escribo nada\\.") to
            "You're already flat out: the force is at $1% and I'm not writing anything.",
        Regex("a tope es un cambio grande: fuerza de (\\d+) % a (\\d+) %") to
            "flat out is a big change: force from $1% to $2%",
        Regex("tu ajuste acumulado pediría (-?\\d+) puntos y su rango es -30\\.\\.\\+20") to
            "your accumulated adjustment would ask for $1 points and its range is -30..+20",
        Regex("Tu ajuste acumulado quedaría en ([+-]?\\d+) puntos\\.") to
            "Your accumulated adjustment would end up at $1 points.",
        Regex("(Más duro|Más blando) a tope: fuerza FFB de (\\d+) % a (\\d+) %\\.") to
            "$1 flat out: FFB force from $2% to $3%.",
        Regex("(Más duro|Más blando) \\((un poco|normal|mucho)\\): fuerza FFB de (\\d+) % a (\\d+) %\\.") to
            "$1 ($2): FFB force from $3% to $4%.",
        Regex("fuerza FFB de (\\d+) % a (\\d+) %") to "FFB force from $1% to $2%",
        Regex("Eso pediría (\\d+) % y saturaría: el tope es 100 %\\. ¿Lo dejo en 100 %\\? Di sí o no\\.") to
            "That would ask for $1% and saturate: the limit is 100%. Shall I leave it at 100%? Say yes or no.",
        Regex("Eso pediría (-?\\d+) % y el mínimo es 0 %\\. ¿Lo dejo a 0 %\\? Di sí o no\\.") to
            "That would ask for $1% and the minimum is 0%. Shall I leave it at 0%? Say yes or no.",
        Regex("saturación: pediría (\\d+) % y el tope es 100 %") to
            "saturation: it would ask for $1% and the limit is 100%",
        Regex("pediría (-?\\d+) % y el mínimo es 0 %") to
            "it would ask for $1% and the minimum is 0%",
        // ---- motivos de confirmación
        Regex("(?i)se cambian (\\d+) parámetros a la vez\\.?") to
            "Changing $1 parameters at once.",
        Regex("dejar (.+?) a tope es un cambio grande") to
            "leaving $1 flat out is a big change",
        Regex("dejar (.+?) al mínimo es un cambio grande") to
            "leaving $1 at minimum is a big change",
        Regex("dejar (.+?) al máximo") to "leaving $1 at maximum",
        Regex("subida de (.+?) de más de 20 puntos") to
            "increase of $1 by more than 20 points",
        Regex("cambio grande de (.+?) \\((\\d+) a (\\d+)\\)") to
            "big change to $1 ($2 to $3)",
        Regex("desactivar (.+?) es un cambio de seguridad") to
            "switching $1 off is a safety change",
        Regex("(.+?) siempre se confirma") to "$1 is always confirmed",
        Regex("falta el valor actual leído de (.+)") to
            "the current read-back value of $1 is missing",
        // ---- lecturas previas / consultas
        Regex("Primero leo (.+?) del R3 y luego calculo el cambio; sin lectura no adivino\\.") to
            "First I'll read $1 from the R3 and then work out the change; without a reading I won't guess.",
        Regex("Primero leo (.+?) del R3 y compruebo el salto antes de cambiarlo\\.") to
            "First I'll read $1 from the R3 and check the jump before changing it.",
        Regex("Primero leo (.+?) del R3 sin cambiar nada y te lo digo\\.") to
            "First I'll read $1 from the R3 without changing anything and tell you.",
        Regex("Leo (.+?) del R3 sin cambiar nada y te lo digo\\.") to
            "I'll read $1 from the R3 without changing anything and tell you.",
        // ---- rechazos con nombre de parámetro
        Regex("(.+?) aún no tiene comando confirmado para cambiarlo desde aquí\\. No aplico nada\\.") to
            "$1 doesn't have a confirmed command to change it from here yet. I'm not applying anything.",
        Regex("(.+?) aún no tiene comando confirmado en la lista blanca para cambiarlo por voz\\. No aplico nada\\.") to
            "$1 doesn't have a confirmed command on the allowlist to change it by voice yet. I'm not applying anything.",
        Regex("Restablecer (.+?) necesita el valor del perfil activo; dime un valor concreto\\. No aplico nada\\.") to
            "Resetting $1 needs the active profile's value; tell me a specific value. I'm not applying anything.",
        Regex("(.+?) por formas con nombre aún no tiene comando confirmado en la lista blanca\\. No aplico nada\\.") to
            "$1 by named shapes doesn't have a confirmed command on the allowlist yet. I'm not applying anything.",
        Regex("(.+?) se ajusta en números enteros de (.+?)\\. Dime un entero\\.") to
            "$1 is adjusted in whole numbers of $2. Tell me a whole number.",
        Regex("(.+?) se ajusta en números enteros\\. No aplico nada\\.") to
            "$1 is adjusted in whole numbers. I'm not applying anything.",
        Regex("(.+?) va de (-?[\\d.,]+) a (-?[\\d.,]+)( por ciento| grados)? y pediste (-?[\\d.,]+)\\. No lo capo en silencio ni aplico nada\\.") to
            "$1 goes from $2 to $3$4 and you asked for $5. I won't silently cap it or apply anything.",
        Regex("(.+?) va de (-?[\\d.,]+) a (-?[\\d.,]+)( por ciento| grados)?\\. No lo aplico así; ¿lo dejo en (-?[\\d.,]+)( por ciento| grados)?\\?") to
            "$1 goes from $2 to $3$4. I won't apply it like that; shall I leave it at $5$6?",
        Regex("El par máximo oficial va de 50 a 100 por ciento y pediste (\\d+)\\. No lo capo en silencio ni aplico nada\\.") to
            "Official maximum torque goes from 50 to 100 percent and you asked for $1. I won't silently cap it or apply anything.",
        Regex("(.+?) solo puede estar activado o desactivado\\. No aplico nada\\.") to
            "$1 can only be on or off. I'm not applying anything.",
        Regex("El ángulo total debe ser par \\(en cable va por lado\\) y el perfil trae (\\d+)\\. No lo redondeo en silencio ni aplico nada\\.") to
            "The total angle must be even (on the wire it's per side) and the profile has $1. I won't silently round it or apply anything.",
        Regex("El ángulo total debe ser par \\(en cable va por lado\\)\\. ¿(\\d+) o (\\d+) grados\\?") to
            "The total angle must be even (on the wire it's per side). $1 or $2 degrees?",
        Regex("(.+?) existe en la app oficial, pero aún no lo puedo cambiar desde aquí sin validar su comando\\. No aplico nada\\.") to
            "$1 exists in the official app, but I can't change it from here yet without validating its command. I'm not applying anything.",
        Regex("Tu equipo no tiene eso: (.+?) no aplica a tu R3, aro ESX y pedales SR-P Lite\\.") to
            "Your kit doesn't have that: $1 doesn't apply to your R3, ESX rim and SR-P Lite pedals.",
        Regex("El valor de (.+?) según el preset lo aplica la capa de perfiles; dime un valor o di «restablece (.+?)»\\.") to
            "The preset value of $1 is applied by the profiles layer; tell me a value or say “reset $2”.",
        Regex("He oído dos valores para (.+?) y no elijo ninguno\\. Repítemelo con un solo valor\\.") to
            "I heard two values for $1 and I'm not choosing either. Say it again with a single value.",
        Regex("(.+?) no se mide en grados\\. Repítemelo en (.+?)\\.") to
            "$1 isn't measured in degrees. Say it again in $2.",
        Regex("(.+?) no se mide en por ciento\\. Repítemelo en (.+?)\\.") to
            "$1 isn't measured in percent. Say it again in $2.",
        // ---- preguntas del parser
        Regex("¿Activo o desactivo (.+?)\\?") to "Shall I switch $1 on or off?",
        Regex("¿A cuánto dejo (.+?)\\? También puedes decir «sube» o «baja»\\.") to
            "What shall I set $1 to? You can also say “increase” or “decrease”.",
        Regex("¿A cuánto dejo (.+?)\\?") to "What shall I set $1 to?",
        Regex("¿Subo o bajo (.+?) (\\d+) puntos\\?") to
            "Shall I increase or decrease $1 by $2 points?",
        Regex("¿Subo o bajo (.+?)\\?") to "Shall I increase or decrease $1?",
        Regex("¿Te refieres a (.+?)\\?") to "Do you mean $1?",
        Regex("¿(.+?) lineal, suave, dura o progresiva\\? Por voz uso formas con nombre, no puntos de curva\\.") to
            "$1 linear, soft, hard or progressive? By voice I use named shapes, not curve points.",
        Regex("¿(.+?) nula, pequeña o media\\? Las cuentas exactas van en pantalla\\.") to
            "$1 none, small or medium? Exact values go on screen.",
        Regex("¿Qué forma quieres para (.+?)\\?") to "Which shape do you want for $1?",
        // ---- resumen de cambios (label de A a B / label a B / subir-bajar)
        Regex("([A-Za-zÁÉÍÓÚÑáéíóúñ /]+?) de (\\d+) a (\\d+)( por ciento| grados)") to
            "$1 from $2 to $3$4",
        Regex("(^|[:.,?;] )([A-ZÁÉÍÓÚÑ][A-Za-zÁÉÍÓÚÑáéíóúñ /]+?) a (\\d+)( por ciento| grados)") to
            "$1$2 to $3$4",
        Regex("subir (.+?) (\\d+) puntos") to "increase $1 by $2 points",
        Regex("bajar (.+?) (\\d+) puntos") to "decrease $1 by $2 points",
        Regex("(^|[,.:] )Consultar ([a-záéíóúñ /]+)") to "$1Check $2",
        // ---- SafeApply
        Regex("No se pudo leer «(.+?)»; no se ha escrito nada\\.") to
            "Couldn't read “$1”; nothing has been written.",
        Regex("«(.+?)» está en la lista negra y nunca se aplica desde esta app\\.") to
            "“$1” is blacklisted and is never applied from this app.",
        Regex("Parámetro desconocido: «(.+?)»\\.") to "Unknown parameter: “$1”.",
        Regex("«(.+?)» no tiene comando confirmado; es solo informativo\\.") to
            "“$1” has no confirmed command; it's informational only.",
        Regex("«(.+?)» \\(invertir FFB / protección de manos\\) no se escribe desde un perfil, preset o lote genérico; solo con una acción explícita confirmada que lo nombre \\(interruptor manual o voz explícita\\)\\. No se ha escrito nada\\.") to
            "“$1” (invert FFB / hand protection) is never written from a profile, preset or generic batch; only with an explicit confirmed action that names it (manual switch or explicit voice). Nothing has been written.",
        Regex("«(.+?)» = (-?\\d+) fuera de rango \\((-?\\d+)–(-?\\d+)\\); no se recorta en silencio\\.") to
            "“$1” = $2 is out of range ($3–$4); it won't be silently trimmed.",
        Regex("Se cambia invertir FFB \\((-?\\d+) -> (-?\\d+)\\)\\.") to
            "Invert FFB changes ($1 -> $2).",
        Regex("La fuerza sube de (\\d+) % a (\\d+) %\\.") to
            "The force rises from $1% to $2%.",
        Regex("El ángulo aún no está validado en el R3 real \\((\\d+)° → (\\d+)° totales\\)\\.") to
            "The angle isn't validated on the real R3 yet ($1° → $2° total).",
        Regex("El ángulo cambia de (\\d+)° a (\\d+)°\\.") to
            "The angle changes from $1° to $2°.",
        Regex("«(.+?)» es un ajuste de riesgo alto\\.") to
            "“$1” is a high-risk setting.",
        Regex("Sin confirmación al escribir «(.+?)»\\.") to
            "No confirmation when writing “$1”.",
        Regex("Además falló el rollback en «(.+?)»\\.") to
            "The rollback of “$1” also failed.",
        Regex("El rollback de «(.+?)» no se pudo verificar\\.") to
            "The rollback of “$1” couldn't be verified.",
        // ---- BaseManualPlan / KnownConfigRestore
        Regex("«(.+?)» no está en la lista blanca de la Base; no se escribe\\.") to
            "“$1” isn't on the Base allowlist; it won't be written.",
        Regex("«(.+?)» no está en la lista blanca de Base\\.") to
            "“$1” isn't on the Base allowlist.",
        Regex("«(.+?)» no está en la lista blanca de la Base\\.") to
            "“$1” isn't on the Base allowlist.",
        Regex("«(.+?)» no está en la lista blanca\\.") to
            "“$1” isn't on the allowlist.",
        Regex("«(.+?)» es de solo lectura en esta versión: su escala aún no está confirmada y no se escribe\\.") to
            "“$1” is read-only in this version: its scale isn't confirmed yet and it won't be written.",
        Regex("«(.+?)» es de solo lectura; no se escribe nunca desde aquí\\.") to
            "“$1” is read-only; it's never written from here.",
        Regex("«(.+?)» es de solo lectura; fuera del snapshot\\.") to
            "“$1” is read-only; left out of the snapshot.",
        Regex("«(.+?)» es de solo lectura; fuera de la restauración\\.") to
            "“$1” is read-only; left out of the restore.",
        Regex("«(.+?)» es de solo lectura; no se restaura\\.") to
            "“$1” is read-only; it won't be restored.",
        Regex("«(.+?)» = (-?[\\d.,]+)(°|%)? fuera del rango seguro (-?[\\d.,]+)–(-?[\\d.,]+)(°|%)?\\.") to
            "“$1” = $2$3 is outside the safe range $4–$5$6.",
        Regex("El ángulo total debe ser par para convertirlo a grados por lado \\(total/2\\); (\\d+)° no lo es\\.") to
            "The total angle must be even to convert it to degrees per side (total/2); $1° isn't.",
        Regex("El ángulo cambia (\\d+)° totales \\(de (\\d+)° a (\\d+)°\\), más de (\\d+)°\\.") to
            "The angle changes by $1° total (from $2° to $3°), more than $4°.",
        Regex("«(.+?)» cambia (\\d+) puntos \\(de (-?\\d+)(°|%)? a (-?\\d+)(°|%)?\\), más de (\\d+)\\.") to
            "“$1” changes by $2 points (from $3$4 to $5$6), more than $7.",
        Regex("La escala de «(.+?)» aún no está confirmada contra la app oficial \\(se supone ×1\\)\\.") to
            "The scale of “$1” isn't confirmed against the official app yet (assumed ×1).",
        Regex("Sin lectura previa de «(.+?)» no se escribe nada\\.") to
            "Without a prior reading of “$1” nothing is written.",
        Regex("«(.+?)» ya está en (-?\\d+)(°|%)?; sin cambio\\.") to
            "“$1” is already at $2$3; no change.",
        Regex("Falta la lectura previa de «(.+?)»; no se escribe nada\\.") to
            "The prior reading of “$1” is missing; nothing is written.",
        Regex("El snapshot de «(.+?)» \\(crudo (-?\\d+)\\) está fuera del rango seguro (-?\\d+)–(-?\\d+); no se restaura\\.") to
            "The snapshot of “$1” (raw $2) is outside the safe range $3–$4; it won't be restored.",
        Regex("Falta la lectura actual de «(.+?)» para deshacer\\.") to
            "The current reading of “$1” is missing, so it can't be undone.",
        Regex("«(.+?)» tiene la escala sin confirmar\\.") to
            "“$1” has an unconfirmed scale.",
        Regex("«(.+?)» está en la lista negra\\.") to "“$1” is blacklisted.",
        // ---- CandidateReads
        Regex("cmd (\\d+): sin respuesta \\(timeout o comando no implementado\\)\\. No concluye nada; no se ha escrito nada\\.") to
            "cmd $1: no response (timeout or unimplemented command). It proves nothing; nothing has been written.",
        Regex("cmd (\\d+): crudo (-?\\d+), hipótesis (.+?), esperado (.+?)\\. ") to
            "cmd $1: raw $2, hypothesis $3, expected $4. ",
        Regex("cmd (\\d+) · crudo (.+?) · (.+?) · esperado (.+?) · (.+)") to
            "cmd $1 · raw $2 · $3 · expected $4 · $5",
        Regex("Ojo: (\\d+) encaja con Road Sensitivity oficial 9 \\(×1/×10\\), aunque la hipótesis de este cmd era otra\\.") to
            "Note: $1 fits official Road Sensitivity 9 (×1/×10), even though this cmd's hypothesis was different.",
        // ---- BleParameterTransport / FfbWriteTest (logs y resultados)
        Regex("Lectura rechazada: «(.+?)» fuera de la lista blanca\\.") to
            "Read rejected: “$1” is off the allowlist.",
        Regex("Lectura de «(.+?)» sin conexión \\(estado (.+?)\\)\\.") to
            "Read of “$1” with no connection (state $2).",
        Regex("Lectura candidata rechazada: cmd (\\d+) fuera de la lista blanca\\.") to
            "Candidate read rejected: cmd $1 is off the allowlist.",
        Regex("Lectura candidata cmd (\\d+) sin conexión \\(estado (.+?)\\)\\.") to
            "Candidate read cmd $1 with no connection (state $2).",
        Regex("Escritura de «(.+?)» RECHAZADA: aún no validada en el R3 real\\.") to
            "Write of “$1” REJECTED: not validated on the real R3 yet.",
        Regex("Escritura rechazada: «(.+?)» fuera de la lista blanca\\.") to
            "Write rejected: “$1” is off the allowlist.",
        Regex("Escritura de «(.+?)» sin conexión \\(estado (.+?)\\)\\.") to
            "Write of “$1” with no connection (state $2).",
        Regex("Escritura de «(.+?)»=(-?\\d+) rechazada: sin conversión UI->cable confirmada\\.") to
            "Write of “$1”=$2 rejected: no confirmed UI-to-wire conversion.",
        Regex("Escritura de «(.+?)»=(-?\\d+) rechazada: (.+)") to
            "Write of “$1”=$2 rejected: $3",
        Regex("Prueba FFB rechazada: sin conexión READY \\(estado (.+?)\\)\\.") to
            "FFB test rejected: no READY connection (state $1).",
        Regex("Escritura de «(.+?)» no llegó a enviarse\\.") to
            "Write of “$1” was never sent.",
        Regex("Escritura de «(.+?)»=(-?\\d+) confirmada por ack espejo\\.") to
            "Write of “$1”=$2 confirmed by mirror ack.",
        Regex("Sin ack válido de «(.+?)»; verificando por lectura…") to
            "No valid ack for “$1”; verifying by read-back…",
        Regex("Verificación de «(.+?)»: leído=(-?\\d+), destino=(-?\\d+) -> (OK|NO coincide)\\.") to
            "Verification of “$1”: read=$2, target=$3 -> $4.",
        Regex("Trama no emparejada ignorada: (.+)") to "Unmatched frame ignored: $1",
        Regex("Petición en vuelo cancelada por estado BLE (.+?)\\.") to
            "In-flight request cancelled by BLE state $1.",
        Regex("Sin respuesta válida leyendo «(.+?)»\\.") to
            "No valid response reading “$1”.",
        Regex("Envío fallido \\(cmd (\\d+)\\): (.+)") to "Send failed (cmd $1): $2",
        Regex("TX (escritura|lectura) cmd=(\\d+): ") to "TX $1 cmd=$2: ",
        Regex("FFB actual: (\\d+) crudo \\((\\d+) %\\)\\.") to
            "Current FFB: $1 raw ($2%).",
        Regex("Prueba FFB abortada: FFB en (\\d+) crudo, sin margen para \\+1 %\\.") to
            "FFB test aborted: FFB at $1 raw, no headroom for +1%.",
        Regex("FFB ya al máximo \\((\\d+) crudo\\): no se ha escrito nada\\.") to
            "FFB already at maximum ($1 raw): nothing has been written.",
        Regex("Escribiendo FFB (\\d+) crudo \\((\\d+) %, \\+1 %\\)…") to
            "Writing FFB $1 raw ($2%, +1%)…",
        Regex("Escritura FFB no confirmada; intentando restaurar (\\d+) crudo…") to
            "FFB write unconfirmed; trying to restore $1 raw…",
        Regex("Verificación tras escribir: leído=(-?\\d+) crudo, esperado=(\\d+)\\.") to
            "Verification after writing: read=$1 raw, expected=$2.",
        Regex("Restaurando FFB original (\\d+) crudo \\((\\d+) %\\)…") to
            "Restoring original FFB $1 raw ($2%)…",
        Regex("Prueba correcta: FFB subió a (\\d+) % y volvió a (\\d+) % verificado\\.") to
            "Test passed: FFB rose to $1% and returned to $2%, verified.",
        Regex("No se pudo verificar la restauración a (\\d+) %\\. Revisa el FFB en la app oficial antes de jugar\\.") to
            "Couldn't verify the restore to $1%. Check the FFB in the official app before playing.",
        Regex("La prueba se detuvo porque (.+?); el FFB original \\((\\d+) %\\) quedó restaurado y verificado\\.") to
            "The test stopped because $1; the original FFB ($2%) was restored and verified.",
        Regex("La prueba se detuvo porque (.+?) y no se pudo verificar la restauración a (\\d+) %\\. Revisa el FFB en la app oficial antes de jugar\\.") to
            "The test stopped because $1 and the restore to $2% couldn't be verified. Check the FFB in the official app before playing.",
        Regex("Restauración intento (\\d+): escrito=(true|false), leído=(-?\\d+) crudo, esperado=(\\d+)\\.") to
            "Restore attempt $1: written=$2, read=$3 raw, expected=$4.",
        // ---- BleManager (errores, motivos y log)
        Regex("La búsqueda Bluetooth falló \\(código (-?\\d+)\\)\\. Espera unos segundos y reintenta\\.") to
            "The Bluetooth scan failed (code $1). Wait a few seconds and retry.",
        Regex("Se perdió la conexión con el Moza R3 \\((.+?)\\)\\. Comprueba que la app oficial esté cerrada y que la base esté encendida y cerca\\.") to
            "The connection to the Moza R3 was lost ($1). Check the official app is closed and the base is on and nearby.",
        Regex("Desconexión inesperada \\((.+?)\\)\\. Reintento (\\d+)/(\\d+) en (\\d+) ms; sin reaplicar escrituras\\.") to
            "Unexpected disconnection ($1). Retry $2/$3 in $4 ms; writes won't be reapplied.",
        Regex("Sin permiso BLE en (.+?): (.+)") to "No BLE permission in $1: $2",
        Regex("no se pudo iniciar (.+)") to "couldn't start $1",
        Regex("Operación fallida: (.+?) \\((.+?)\\)") to "Operation failed: $1 ($2)",
        Regex("Encontrado (.+?) \\(RSSI (-?\\d+)\\)") to "Found $1 (RSSI $2)",
        Regex("Escaneo terminado por timeout \\((\\d+) ms\\)") to
            "Scan ended by timeout ($1 ms)",
        Regex("Conectando \\(sin bonding\\) a (.+?)…") to
            "Connecting (no bonding) to $1…",
        Regex("Timeout de conexión \\((\\d+) ms\\)") to "Connection timeout ($1 ms)",
        Regex("no conectado \\(estado (.+?)\\)") to "not connected (state $1)",
        Regex("(escritura|lectura) trozo (\\d+)/(\\d+)") to "$1 chunk $2/$3",
        Regex("trama enviada \\((\\d+) B\\)") to "frame sent ($1 B)",
        Regex("Conectado \\(status (-?\\d+)\\)\\. Descubriendo servicios…") to
            "Connected (status $1). Discovering services…",
        Regex("descubrimiento: (.+)") to "discovery: $1",
        Regex("desconexión: (.+)") to "disconnection: $1",
        Regex("timeout en (.+)") to "timeout in $1",
        Regex("pedir MTU (\\d+)") to "request MTU $1",
        Regex("requestMtu devolvió false; se continúa con MTU (\\d+)") to
            "requestMtu returned false; continuing with MTU $1",
        Regex("Listo \\(solo lectura(, escrituras validadas)?, MTU (\\d+)\\)\\. Sin handshake inventado\\.") to
            "Ready (read-only$1, MTU $2). No invented handshake.",
        Regex("MTU: concedido (\\d+) \\(status (-?\\d+)\\); en uso (\\d+)") to
            "MTU: granted $1 (status $2); in use $3",
        // ---- RxLog / diagnósticos de voz
        Regex("(\\d+)/(\\d+) líneas") to "$1/$2 lines",
        Regex(" · (\\d+) antiguas descartadas") to " · $1 old ones discarded",
        Regex(" · (\\d+) omitidas en pausa") to " · $1 omitted while paused",
        Regex("\\(\\+(\\d+) B truncados\\)") to "(+$1 B truncated)",
        Regex("Último error: (.+?) \\(código (-?\\d+)\\)") to
            "Last error: $1 (code $2)",
        Regex("Nivel de micrófono: (\\d+) %") to "Microphone level: $1%",
        // ---- CopilotPhrases (formas ES si un llamante olvida el idioma)
        Regex("Listo: (.+?) en (.+?)\\. ¿Salimos\\?") to "Ready: $1 in $2. Shall we go out?",
        Regex("Listo: (.+?)\\. ¿Salimos\\?") to "Ready: $1. Shall we go out?",
        Regex("(.+?) cargado para (.+?)\\. Cuando quieras\\.") to "$1 loaded for $2. Whenever you're ready.",
        Regex("(.+?) cargado\\. Cuando quieras\\.") to "$1 loaded. Whenever you're ready.",
        Regex("Ya tienes el (.+?) de (.+?)\\. A pista\\.") to "You've got the $1 from $2. Out on track.",
        Regex("Ya tienes el (.+?)\\. A pista\\.") to "You've got the $1. Out on track.",
        Regex("¿Lo hago: (.+?)\\?") to "Shall I do it: $1?",
        Regex("Antes de tocar nada: ¿(.+?)\\?") to "Before I touch anything: $1?",
        Regex("¿Te refieres al (.+?)\\?") to "Do you mean the $1?",
        Regex("¿El ((?!de siempre|otro cuál).+?)\\?") to "The $1?",
        Regex("¿(.+?), verdad\\?") to "$1, right?",
        Regex("Tengo (.+?)\\. ¿Cuál\\?") to "I have $1. Which one?",
        Regex("Ahora llevas (.+?)\\.") to "Right now you have $1.",
        Regex("Tal como está: (.+?)\\.") to "As it stands: $1.",
        Regex("Tu ajuste actual: (.+?)\\. ¿Tocamos algo\\?") to "Your current setup: $1. Shall we tweak anything?",
        // ---- historial / memoria (fragmentos compuestos en pantalla)
        Regex("(?i)aplicado y verificado") to "applied and verified",
        Regex("(?i)cargado y verificado") to "loaded and verified",
    )

    private val OUTPUT_PHRASES = listOf(
        // ---- nombres de parámetro (parser, Base, KnownConfig, protocolo)
        "Fuerza FFB del juego" to "Game force feedback",
        "fuerza FFB del juego" to "game force feedback",
        "Fuerza FFB" to "Force feedback",
        "fuerza FFB" to "force feedback",
        "Ángulo máximo de giro" to "Maximum steering angle",
        "ángulo máximo de giro" to "maximum steering angle",
        "Ángulo límite de giro" to "Steering angle limit",
        "ángulo límite de giro" to "steering angle limit",
        "Ángulo máximo del juego" to "Maximum game steering angle",
        "ángulo máximo del juego" to "maximum game steering angle",
        "Ángulo del juego" to "Game steering angle",
        "ángulo del juego" to "game steering angle",
        "Par máximo" to "Maximum torque",
        "par máximo" to "maximum torque",
        "Inercia natural" to "Natural inertia",
        "inercia natural" to "natural inertia",
        "Inercia mecánica" to "Mechanical inertia",
        "inercia mecánica" to "mechanical inertia",
        "Inercia (cmd19)" to "Inertia (cmd19)",
        "Amortiguación mecánica" to "Mechanical damping",
        "amortiguación mecánica" to "mechanical damping",
        "Amortiguación natural" to "Natural damping",
        "amortiguación natural" to "natural damping",
        "Amortiguación por velocidad" to "Speed-dependent damping",
        "amortiguación por velocidad" to "speed-dependent damping",
        "Amortiguación" to "Damping",
        "amortiguación" to "damping",
        "Fricción mecánica" to "Mechanical friction",
        "fricción mecánica" to "mechanical friction",
        "Fricción natural" to "Natural friction",
        "fricción natural" to "natural friction",
        "Fricción" to "Friction",
        "fricción" to "friction",
        "Muelle de centrado" to "Centering spring",
        "muelle de centrado" to "centering spring",
        "Muelle / centrado" to "Spring / centering",
        "muelle / centrado" to "spring / centering",
        "Velocidad máxima del volante" to "Maximum steering speed",
        "velocidad máxima del volante" to "maximum steering speed",
        "velocidad máxima de giro" to "maximum steering speed",
        "Velocidad máxima" to "Maximum speed",
        "velocidad máxima" to "maximum speed",
        "Filtro FFB del juego" to "Game FFB filter",
        "filtro FFB del juego" to "game FFB filter",
        "Filtro FFB probable (cmd12)" to "Probable FFB filter (cmd12)",
        "filtro FFB probable" to "probable FFB filter",
        "Filtro FFB" to "FFB filter",
        "filtro FFB" to "FFB filter",
        "Filtro de fuerza" to "Force filter",
        "filtro de fuerza" to "force filter",
        "Sensibilidad de carretera" to "Road sensitivity",
        "sensibilidad de carretera" to "road sensitivity",
        "Fuerza del límite suave" to "Soft limit force",
        "fuerza del límite suave" to "soft limit force",
        "Fuerza límite suave" to "Soft limit force",
        "fuerza límite suave" to "soft limit force",
        "Rigidez del límite suave" to "Soft limit stiffness",
        "rigidez del límite suave" to "soft limit stiffness",
        "Rigidez límite suave" to "Soft limit stiffness",
        "rigidez límite suave" to "soft limit stiffness",
        "Límite suave" to "Soft limit",
        "límite suave" to "soft limit",
        "Protección de manos fuera" to "Hands-off protection",
        "protección de manos fuera" to "hands-off protection",
        "Protección manos fuera" to "Hands-off protection",
        "protección manos fuera" to "hands-off protection",
        "Protección de manos" to "Hand protection",
        "protección de manos" to "hand protection",
        "Modo protección" to "Protection mode",
        "modo protección" to "protection mode",
        "Invertir fuerza del juego" to "Invert game force",
        "invertir fuerza del juego" to "invert game force",
        "Invertir FFB" to "Invert FFB",
        "invertir FFB" to "invert FFB",
        "invertir la fuerza" to "inverting the force",
        "Curva de fuerza" to "Force curve",
        "curva de fuerza" to "force curve",
        "Force feedback desactivado" to "Force feedback off",
        "force feedback desactivado" to "force feedback off",
        "Temperatura del motor" to "Motor temperature",
        "temperatura del motor" to "motor temperature",
        "Estrategia de temperatura" to "Temperature strategy",
        "estrategia de temperatura" to "temperature strategy",
        "LED de estado" to "Status LED",
        "led de estado" to "status LED",
        "FFB por defecto" to "Default FFB",
        "ffb por defecto" to "default FFB",
        "Interpolación FFB" to "FFB interpolation",
        "interpolación FFB" to "FFB interpolation",
        "Interpolación" to "Interpolation",
        "interpolación" to "interpolation",
        "Ganancia de muelle" to "Spring gain",
        "ganancia de muelle" to "spring gain",
        "Ganancia de amortiguación" to "Damping gain",
        "ganancia de amortiguación" to "damping gain",
        "Ganancia de inercia" to "Inertia gain",
        "ganancia de inercia" to "inertia gain",
        "Ganancia de fricción" to "Friction gain",
        "ganancia de fricción" to "friction gain",
        "Curva del freno" to "Brake curve",
        "curva del freno" to "brake curve",
        "Curva del acelerador" to "Throttle curve",
        "curva del acelerador" to "throttle curve",
        "Corte de acelerador" to "Throttle cut",
        "corte de acelerador" to "throttle cut",
        "Zona muerta del freno" to "Brake deadzone",
        "zona muerta del freno" to "brake deadzone",
        "Zona muerta del acelerador" to "Throttle deadzone",
        "zona muerta del acelerador" to "throttle deadzone",
        "zona muerta" to "deadzone",
        "Salida del freno" to "Brake output",
        "salida del freno" to "brake output",
        "Salida del acelerador" to "Throttle output",
        "salida del acelerador" to "throttle output",
        "Brillo de los LED del aro" to "Rim LED brightness",
        "brillo de los LED del aro" to "rim LED brightness",
        "Modo de luz de cambio" to "Shift light mode",
        "modo de luz de cambio" to "shift light mode",
        "Color de los LED de revoluciones" to "Rev LED colour",
        "color de los LED de revoluciones" to "rev LED colour",
        "Parpadeo al cambiar de marcha" to "Flash on gear change",
        "parpadeo al cambiar de marcha" to "flash on gear change",
        "Brillo de los botones" to "Button brightness",
        "brillo de los botones" to "button brightness",
        "Pantalla y telemetría del dash" to "Dash screen and telemetry",
        "pantalla y telemetría del dash" to "dash screen and telemetry",
        "Efectos mBooster" to "mBooster effects",
        "efectos mBooster" to "mBooster effects",
        "Ecualizador de fuerza" to "Force equalizer",
        "ecualizador de fuerza" to "force equalizer",
        "Banda 1 del ecualizador" to "Equalizer band 1",
        "Banda 2 del ecualizador" to "Equalizer band 2",
        "Banda 3 del ecualizador" to "Equalizer band 3",
        "Banda 4 del ecualizador" to "Equalizer band 4",
        "Banda 5 del ecualizador" to "Equalizer band 5",
        "Banda 6 del ecualizador" to "Equalizer band 6",
        "banda 1 del ecualizador" to "equalizer band 1",
        "banda 2 del ecualizador" to "equalizer band 2",
        "banda 3 del ecualizador" to "equalizer band 3",
        "banda 4 del ecualizador" to "equalizer band 4",
        "banda 5 del ecualizador" to "equalizer band 5",
        "banda 6 del ecualizador" to "equalizer band 6",
        "Ecualizador banda 1" to "Equalizer band 1",
        "Ecualizador banda 2" to "Equalizer band 2",
        "Ecualizador banda 3" to "Equalizer band 3",
        "Ecualizador banda 4" to "Equalizer band 4",
        "Ecualizador banda 5" to "Equalizer band 5",
        "Ecualizador banda 6" to "Equalizer band 6",
        "ecualizador banda" to "equalizer band",
        "banda del ecualizador" to "equalizer band",
        "del ecualizador" to "of the equalizer",
        "ecualizador" to "equalizer",
        "Ecualizador" to "Equalizer",
        "por ciento" to "percent",
        "grados" to "degrees",
        "puntos" to "points",
        // ---- confirmaciones y respuestas del copiloto
        "Di «sí» o «aplícalo», o «no» para dejarlo como está" to
            "Say “yes” or “apply it”, or “no” to leave it as it is",
        "Di sí o no" to "Say yes or no",
        "di «sí» o «no»" to "say “yes” or “no”",
        "¿Lo aplico?" to "Shall I apply it?",
        "¿Seguro?" to "Are you sure?",
        "No he cambiado nada" to "I haven't changed anything",
        "no he cambiado nada" to "I haven't changed anything",
        "No aplico nada" to "I'm not applying anything",
        "no aplico nada" to "I'm not applying anything",
        "No escribo nada" to "I'm not writing anything",
        "no escribo nada" to "I'm not writing anything",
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
        "Llamada terminada por un error" to "Call ended due to an error",
        "Llamada terminada" to "Call ended",
        "Vale, cuelgo. Buena tanda, Alberto" to "OK, hanging up. Good stint, Alberto",
        "Hola, Alberto. Soy tu copiloto. Te escucho: dime qué coche ponemos o qué notas en pista. Di «cuelga» cuando quieras terminar" to
            "Hi Alberto, I'm your copilot. I'm listening: tell me which car to load or what you're feeling on track. Say “hang up” whenever you want to finish",
        "Sin llamada" to "No call",
        "Escuchando…" to "Listening…",
        "Pensando…" to "Thinking…",
        "Hablando…" to "Speaking…",
        "Reintentando…" to "Retrying…",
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
        "restablecido al valor del perfil" to "reset to the profile value",
        "de Competizione" to "from Competizione",
        "de Assetto Corsa" to "from Assetto Corsa",
        "coches con ese nombre. Dime la clase, el año o el sufijo, por ejemplo:" to
            "cars with that name. Tell me the class, year or suffix, for example:",
        "No lo he reconocido. Dime la marca y el modelo completo" to
            "I didn't recognise it. Tell me the make and full model",
        "Dime la marca y el modelo completo" to "Tell me the make and full model",
        "¿De Assetto Corsa o de Competizione?" to "From Assetto Corsa or Competizione?",
        "¿De Assetto Corsa o de Competizione? Dime solo un juego y el coche." to
            "Assetto Corsa or Competizione? Tell me just one game and the car.",
        "¿Mejor cuál? Dime la marca y el modelo completo." to
            "Better which one? Tell me the make and full model.",
        "subviraje" to "understeer",
        "Subviraje" to "Understeer",
        "sobreviraje" to "oversteer",
        "Sobreviraje" to "Oversteer",
        "Cancelado. No he cambiado nada." to "Cancelled. I haven't changed anything.",
        "Cancelado. Sin cambios." to "Cancelled. No changes.",
        "Confirmado." to "Confirmed.",
        "Se verificará leyendo el R3; sin lectura que coincida no se da por aplicado." to
            "It will be verified by reading the R3 back; without a matching read-back it won't count as applied.",
        "Listo para aplicar:" to "Ready to apply:",
        "No hay ningún cambio verificado que deshacer." to
            "There is no verified change to undo.",
        "Deshago el último cambio verificado y lo compruebo leyendo el R3." to
            "Undoing the last verified change and checking it by reading the R3.",
        "Deshago el último cambio verificado." to
            "Undoing the last verified change.",
        "Deshago el último cambio verificado" to "Undoing the last verified change",
        "y lo compruebo leyendo el R3" to "and checking it by reading the R3",
        "No he entendido la respuesta." to "I didn't understand the answer.",
        "No he entendido qué ajuste quieres cambiar. No aplico nada." to
            "I didn't understand which setting you want to change. I'm not applying anything.",
        "No estoy conectado al volante; no aplico nada ni lo doy por aplicado." to
            "I'm not connected to the wheel; I'm not applying anything or pretending it's applied.",
        "Al conectar, pídemelo otra vez y lo leo antes de cambiarlo." to
            "When it's connected, ask me again and I'll read it before changing it.",
        "Eso no se puede aplicar aunque confirmes; no he cambiado nada." to
            "That can't be applied even if you confirm; I haven't changed anything.",
        "La calibración y el recentrado no van por voz; están en la app oficial. No aplico nada." to
            "Calibration and recentering don't go by voice; they're in the official app. I'm not applying anything.",
        "El firmware no se toca por voz; está en la app oficial. No aplico nada." to
            "Firmware isn't touched by voice; it's in the official app. I'm not applying anything.",
        "El modo BLE no se toca por voz: podría cortar la conexión. No aplico nada." to
            "BLE mode isn't touched by voice: it could cut the connection. I'm not applying anything.",
        "El reset a valores de fábrica no va por voz; está en la app oficial. No aplico nada." to
            "Factory reset doesn't go by voice; it's in the official app. I'm not applying anything.",
        "El modo de trabajo Xbox/PC/USB no se toca por voz; está en la app oficial. No aplico nada." to
            "Xbox/PC/USB work mode isn't touched by voice; it's in the official app. I'm not applying anything.",
        "El filtro FFB es el probable cmd12 y solo se puede leer: no lo cambio por voz ni lo escribo. No aplico nada." to
            "The FFB filter is the probable cmd12 and can only be read: I won't change it by voice or write it. I'm not applying anything.",
        "Consulto el filtro FFB sin cambiar nada: es el probable cmd12 y solo se puede leer, no escribir." to
            "I'll check the FFB filter without changing anything: it's the probable cmd12 and can only be read, not written.",
        "oficial o en pantalla con confirmación fuerte" to
            "official app or on screen with a strong confirmation",
        "Guardar el ajuste lo hace la capa de perfiles: te preguntará si es para este coche, su clase o todos. No escribo en el R3." to
            "Saving the setting is done by the profiles layer: it will ask you whether it's for this car, its class or all of them. I'm not writing to the R3.",
        "Guardar el ajuste lo resuelve la capa de perfiles." to
            "Saving the setting is handled by the profiles layer.",
        "Más duro lo aplica la capa de perfiles sobre la dureza efectiva." to
            "Stiffer is applied by the profiles layer on top of the effective stiffness.",
        "Más blando lo aplica la capa de perfiles sobre la dureza efectiva." to
            "Softer is applied by the profiles layer on top of the effective stiffness.",
        "Puedes decir, por ejemplo, «fricción al quince», «sube la amortiguación un pelín» o «giro a quinientos cuarenta grados»." to
            "You can say, for example, “friction to fifteen”, “increase damping a little” or “steering angle to five hundred forty degrees”.",
        "¿Qué confirmo? No hay ningún cambio esperando confirmación." to
            "What am I confirming? There's no change waiting for confirmation.",
        "¿Mejor qué? Termíname la corrección, por ejemplo «no, mejor la fricción al veinte»." to
            "Better what? Finish the correction for me, for example “no, better friction to twenty”.",
        "¿El otro cuál? Dime el nombre o el número de la opción." to
            "The other which one? Tell me the name or number of the option.",
        "Son demasiados ajustes en una frase. Dímelos por partes, máximo tres." to
            "That's too many settings in one sentence. Tell me them one at a time, three at most.",
        "No te he oído con suficiente claridad y no aplico nada. Repítemelo, por favor." to
            "I didn't hear you clearly enough and I'm not applying anything. Say it again, please.",
        "Mezclas una consulta con un cambio; dímelos por partes. No aplico nada." to
            "You're mixing a query with a change; tell me one at a time. I'm not applying anything.",
        "No ha casado ninguna opción. Dime el número o el nombre, por ejemplo «la natural» o «la segunda»." to
            "No option matched. Tell me the number or the name, for example “the natural one” or “the second one”.",
        "No ha casado ninguna opción. Dime el número, el juego o el sufijo, por ejemplo «el segundo» o «de Competizione»." to
            "No option matched. Tell me the number, the game or the suffix, for example “the second one” or “from Competizione”.",
        "Invertir la fuerza o la protección de manos se pide solo, sin mezclarlo con otros ajustes, y se confirma aparte. No aplico nada de esta frase." to
            "Inverting the force or hand protection is asked for on its own, without mixing it with other settings, and confirmed separately. I'm not applying anything from this sentence.",
        "Desactivar el force feedback no tiene trama en esta versión; puedes bajar la fuerza a cero. No aplico nada." to
            "Switching force feedback off has no frame in this version; you can lower the force to zero. I'm not applying anything.",
        "El LED de estado es del sistema main y aún no está en la lista blanca de escritura. No aplico nada." to
            "The status LED belongs to the main system and isn't on the write allowlist yet. I'm not applying anything.",
        "La fuerza ya está a 0 %: no puedo bajarla más y no escribo nada." to
            "The force is already at 0%: I can't lower it further and I'm not writing anything.",
        "Ya estás al 100 % de fuerza: no puedo subir más sin saturar (clipping) y no escribo nada. Más dureza sería subir la ganancia en el juego o aplicar el perfil reservando margen al 90 %." to
            "You're already at 100% force: I can't go higher without saturating (clipping) and I'm not writing anything. More stiffness would mean raising the gain in the game or applying the profile keeping headroom at 90%.",
        "¿Lo dejo en 100 %?" to "Shall I leave it at 100%?",
        "¿Lo dejo a 0 %?" to "Shall I leave it at 0%?",
        "No lo capo en silencio ni aplico nada." to
            "I won't silently cap it or apply anything.",
        "sin cambiar nada" to "without changing anything",
        "necesita confirmación" to "needs confirmation",
        "valor fuera de rango: se ofrece el extremo" to
            "value out of range: the end of the range is offered",
        "falta el FFB actual leído" to "the current read-back FFB is missing",
        "hay que leer el valor actual y revalidar el salto" to
            "the current value must be read and the jump revalidated",
        "subida de más de 20 puntos" to "increase of more than 20 points",
        "cambio de giro de más de 180 grados" to
            "steering change of more than 180 degrees",
        "giro por encima de 900 grados, fuera de lo validado en perfiles" to
            "steering above 900 degrees, outside what's validated in profiles",
        "velocidad por encima de los presets oficiales del R3" to
            "speed above the official R3 presets",
        "banda del ecualizador por encima de los presets oficiales" to
            "equalizer band above the official presets",
        "invertir la fuerza siempre se confirma" to
            "inverting the force is always confirmed",
        "desactivar la protección de manos es un cambio de seguridad" to
            "switching hand protection off is a safety change",
        "activar la protección de manos siempre se confirma" to
            "switching hand protection on is always confirmed",
        "desactivar la fuerza siempre se confirma" to
            "switching the force off is always confirmed",
        "confirmar el número resultante de «a la mitad»" to
            "confirming the resulting number from “halfway”",
        "no estoy seguro de haberte oído bien" to
            "I'm not sure I heard you right",
        "¿Quieres la fuerza a cero o desactivar el force feedback? Di «a cero» o «desactivar»." to
            "Do you want the force at zero or force feedback switched off? Say “zero” or “switch it off”.",
        "Fuerza a cero" to "Force at zero",
        "Desactivar el force feedback" to "Switch force feedback off",
        "Ese nombre aún no está confirmado para una banda concreta. ¿Banda uno, tres o cinco?" to
            "That name isn't confirmed for a specific band yet. Band one, three or five?",
        "¿Qué ajuste quieres cambiar? Dime el nombre, por ejemplo «fricción a cuarenta»." to
            "Which setting do you want to change? Tell me the name, for example “friction to forty”.",
        "¿Qué quieres subir? Dime el ajuste, por ejemplo «sube la fricción»." to
            "What do you want to increase? Tell me the setting, for example “increase friction”.",
        "¿Qué quieres bajar? Dime el ajuste, por ejemplo «sube la fricción»." to
            "What do you want to decrease? Tell me the setting, for example “increase friction”.",
        "¿Inercia natural o inercia mecánica?" to
            "Natural inertia or mechanical inertia?",
        "¿Fuerza del límite suave o rigidez del límite suave?" to
            "Soft limit force or soft limit stiffness?",
        "¿Filtro de fuerza o interpolación? Son capas distintas." to
            "Force filter or interpolation? They're different layers.",
        "¿Ganancia de muelle, de amortiguación, de inercia o de fricción?" to
            "Spring, damping, inertia or friction gain?",
        "¿Qué banda del ecualizador: de la uno a la seis?" to
            "Which equalizer band: one to six?",
        "¿Curva del freno, del acelerador o de fuerza?" to
            "Brake, throttle or force curve?",
        "¿Zona muerta del freno o del acelerador?" to
            "Brake or throttle deadzone?",
        "¿LED de estado, brillo de los LED del aro o modo de luz de cambio?" to
            "Status LED, rim LED brightness or shift light mode?",
        "«Por lado» solo tiene sentido en el ángulo de giro." to
            "“Per side” only makes sense for the steering angle.",
        "El nivel de brillo va de cero a quince; también puedes decirlo en por ciento." to
            "Brightness level goes from zero to fifteen; you can also say it in percent.",
        "No mezcles «baja» con un número negativo; dime cuánto bajo en positivo." to
            "Don't mix “decrease” with a negative number; tell me how much to decrease by, as a positive.",
        "¿LED de revoluciones, siempre encendidos, parpadeo o apagados?" to
            "Rev LEDs, always on, flashing or off?",
        "¿De qué color quieres los LED de revoluciones?" to
            "What colour do you want the rev LEDs?",
        " Lo demás sí está entendido: " to " The rest I did understand: ",
        " o a " to " or ",
        "Más duro" to "Stiffer",
        "más duro" to "stiffer",
        "Más blando" to "Softer",
        "más blando" to "softer",
        "un poco" to "a little",
        "Un poco" to "A little",
        // ---- SpeechController: errores y diagnósticos
        "Micrófono no permitido. Puedes seguir usando la app a mano o permitir el micrófono en ajustes." to
            "Microphone not allowed. You can keep using the app by hand or allow the microphone in settings.",
        "Este móvil no tiene reconocimiento de voz disponible. Puedes usar la app a mano." to
            "This phone has no speech recognition available. You can use the app by hand.",
        "Falta el permiso de micrófono. Se usa solo cuando tocas el micrófono; la app no escucha en segundo plano." to
            "Microphone permission is missing. It's only used when you tap the microphone; the app doesn't listen in the background.",
        "El micrófono no ha dado señal en 9 segundos. Prueba «Dictado del sistema» o escribe el comando abajo." to
            "The microphone gave no signal for 9 seconds. Try “System dictation” or type the command below.",
        "No he podido iniciar el reconocimiento de voz. Puedes usar la app a mano." to
            "I couldn't start speech recognition. You can use the app by hand.",
        "No te he entendido. Toca el micrófono e inténtalo de nuevo, por ejemplo: «más duro»." to
            "I didn't understand you. Tap the microphone and try again, for example: “stiffer”.",
        "No puedo responder por voz en este móvil; te lo muestro en pantalla." to
            "I can't reply by voice on this phone; I'll show it on screen.",
        "Falta la voz en el idioma elegido en este móvil; te respondo en pantalla." to
            "The voice for the chosen language is missing on this phone; I'll reply on screen.",
        "Ha fallado el micrófono. Revisa que ninguna otra app lo esté usando e inténtalo de nuevo." to
            "The microphone failed. Check no other app is using it and try again.",
        "Algo ha fallado al escuchar. Inténtalo de nuevo." to
            "Something went wrong while listening. Try again.",
        "Sin conexión para reconocer la voz. Revisa internet o inténtalo de nuevo; también puedes usar la app a mano." to
            "No connection to recognise speech. Check the internet or try again; you can also use the app by hand.",
        "La conexión ha tardado demasiado reconociendo la voz. Inténtalo de nuevo." to
            "The connection took too long recognising speech. Try again.",
        "El reconocimiento de voz está ocupado. Espera un momento e inténtalo de nuevo." to
            "Speech recognition is busy. Wait a moment and try again.",
        "El servicio de voz ha fallado. Inténtalo de nuevo en un momento." to
            "The voice service failed. Try again in a moment.",
        "No he oído nada. Toca el micrófono y di el comando, por ejemplo: «fricción al quince»." to
            "I didn't hear anything. Tap the microphone and say the command, for example: “friction to fifteen”.",
        "Demasiados intentos seguidos. Espera un momento e inténtalo de nuevo." to
            "Too many attempts in a row. Wait a moment and try again.",
        "Este móvil no reconoce voz en español de España. Puedes usar la app a mano." to
            "This phone doesn't recognise speech in the chosen language. You can use the app by hand.",
        "La voz en español no está descargada en este móvil. Descárgala en los ajustes de reconocimiento de voz o usa la app a mano." to
            "The voice for the chosen language isn't downloaded on this phone. Download it in the speech recognition settings or use the app by hand.",
        "Algo ha fallado con la voz. No he cambiado nada; inténtalo de nuevo o usa la app a mano." to
            "Something went wrong with voice. I haven't changed anything; try again or use the app by hand.",
        "Permiso de micrófono: concedido" to "Microphone permission: granted",
        "Permiso de micrófono: sin conceder" to "Microphone permission: not granted",
        "Reconocedor del sistema: disponible" to "System recogniser: available",
        "Reconocedor del sistema: no disponible" to "System recogniser: not available",
        "Motor: sin iniciar" to "Engine: not started",
        "Motor: en el dispositivo (offline)" to "Engine: on-device (offline)",
        "Motor: del sistema (Google/servicio de voz)" to
            "Engine: system (Google/voice service)",
        "sin iniciar" to "not started",
        "en el dispositivo (offline)" to "on-device (offline)",
        "del sistema (Google/servicio de voz)" to "system (Google/voice service)",
        "Listo para hablar: todavía no" to "Ready to speak: not yet",
        "Listo para hablar: sí" to "Ready to speak: yes",
        "Voz detectada: sí" to "Voice detected: yes",
        "Voz detectada: no" to "Voice detected: no",
        "Texto parcial:" to "Partial text:",
        "Texto final:" to "Final text:",
        "Último error: ninguno" to "Last error: none",
        "Último error:" to "Last error:",
        // ---- AppState / estados
        "Sin conectar" to "Not connected",
        "Buscando tu Moza R3…" to "Searching for your Moza R3…",
        "Conectando…" to "Connecting…",
        "Leyendo servicios…" to "Reading services…",
        "Activando notificaciones…" to "Enabling notifications…",
        "Negociando tamaño de trama…" to "Negotiating frame size…",
        "Reconectando…" to "Reconnecting…",
        "Desconectando…" to "Disconnecting…",
        "Error de conexión" to "Connection error",
        "Sin juego fijado" to "No game set",
        "Escritura validada" to "Writes validated",
        "Solo lectura" to "Read-only",
        "solo lectura" to "read-only",
        // ---- SafeApply / BaseManual / KnownConfig (exactas)
        "Escritura bloqueada: revisa el estado en la app oficial." to
            "Writes blocked: check the state in the official app.",
        "Modo solo lectura: la escritura aún no está validada en el R3 real." to
            "Read-only mode: writing isn't validated on the real R3 yet.",
        "Sin conexión Bluetooth con el R3." to "No Bluetooth connection to the R3.",
        "No hay nada que deshacer." to "There's nothing to undo.",
        "No hay parámetros que aplicar." to "There are no parameters to apply.",
        "Se desactiva la protección de manos." to "Hand protection is switched off.",
        "Se activa la protección de manos." to "Hand protection is switched on.",
        "Desconexión Bluetooth a mitad de la aplicación." to
            "Bluetooth disconnection halfway through applying.",
        "La verificación por lectura no coincide." to
            "The read-back verification doesn't match.",
        "Se invierte el sentido de la fuerza del juego." to
            "The direction of the game force is inverted.",
        "Snapshot vacío." to "Empty snapshot.",
        "Ids de pantalla duplicados en la configuración conocida." to
            "Duplicate screen ids in the known configuration.",
        "Ids SafeApply duplicados en la configuración conocida." to
            "Duplicate SafeApply ids in the known configuration.",
        "Restaurar configuración conocida de Alberto" to
            "Restore Alberto's known configuration",
        "900° totales (450 por lado)" to "900° total (450 per side)",
        "Todavía no se puede centrar desde aquí: la escala del muelle (cmd9) no está confirmada. En tu R3 la oficial muestra Wheel Spring 0 y leemos crudo 0, y un 0 vale igual si la escala es ×1 o ×10. Escribir a ciegas podría poner el muelle al 100 % en vez de al 10 %, así que no se envía ningún comando de muelle." to
            "Centering can't be done from here yet: the spring scale (cmd9) isn't confirmed. On your R3 the official app shows Wheel Spring 0 and we read raw 0, and a 0 means the same whether the scale is ×1 or ×10. Writing blind could set the spring to 100% instead of 10%, so no spring command is sent.",
        "En la app oficial de Moza, pon Wheel Spring a 25 %." to
            "In the official Moza app, set Wheel Spring to 25%.",
        "Vuelve aquí, conecta el R3 y pulsa «Leer valores». Mira el crudo de «Muelle / centrado»: si lee 25, la escala es ×1; si lee 250, la escala es ×10." to
            "Come back here, connect the R3 and tap “Read values”. Look at the raw value of “Spring / centering”: if it reads 25, the scale is ×1; if it reads 250, the scale is ×10.",
        "En la oficial, deja Wheel Spring otra vez a 0 % y relee aquí hasta ver crudo 0, para no dejar el muelle puesto." to
            "In the official app, set Wheel Spring back to 0% and read again here until you see raw 0, so the spring isn't left on.",
        "Con la escala confirmada así, el centrado se podrá habilitar en una versión siguiente, con copia previa y verificación por lectura." to
            "With the scale confirmed this way, centering can be enabled in a later version, with a prior copy and read-back verification.",
        // ---- CandidateReads (etiquetas, notas y fuentes)
        "Otro / control" to "Other / control",
        "sin esperado firme (punto/inicio, valor desconocido)" to
            "no firm expected value (point/start, unknown value)",
        "sin esperado firme (retain: 0/1 según semántica)" to
            "no firm expected value (retain: 0/1 depending on semantics)",
        "Sin esperado firme: solo registrado" to
            "No firm expected value: only recorded",
        "sin esperado firme" to "no firm expected value",
        "Sin esperado firme" to "No firm expected value",
        "Coincide con lo esperado (no confirma solo)" to
            "Matches the expected value (doesn't confirm on its own)",
        "Coincide con 0 (evidencia débil, no confirma)" to
            "Matches 0 (weak evidence, doesn't confirm)",
        "No coincide con lo esperado" to "Doesn't match the expected value",
        "Sin respuesta" to "No response",
        "sin respuesta" to "no response",
        "0 (interpolación oficial)" to "0 (official interpolation)",
        "1 si la inercia natural está activada (probable)" to
            "1 if natural inertia is on (likely)",
        "0 (límite suave apagado)" to "0 (soft limit off)",
        "9 (×1) o 90 (×10)" to "9 (×1) or 90 (×10)",
        "hueco temprano" to "early gap",
        "candidato" to "candidate",
        "entre velocidad máxima [10] y cmd12 (probable filtro, crudo 46)" to
            "between maximum speed [10] and cmd12 (probable filter, raw 46)",
        "tras ecualizador banda 5 [20] y antes de enable inercia [22]" to
            "after equalizer band 5 [20] and before inertia enable [22]",
        "enable de inercia natural (+enable de [19])" to
            "natural inertia enable (+enable of [19])",
        "amortiguación por velocidad [25] (+punto [26])" to
            "speed-dependent damping [25] (+point [26])",
        "fuerza límite suave [27] (+retain [28])" to
            "soft limit force [27] (+retain [28])",
        "tras límite suave [27/28] y antes de temperatura [30]" to
            "after soft limit [27/28] and before temperature [30]",
        "tras rigidez límite suave [31] y antes de la curva FFB [34]" to
            "after soft limit stiffness [31] and before the FFB curve [34]",
        "Entre FFB [2] e inercia [4]; puede ser un parámetro retirado o de otro subsistema. Solo registrar." to
            "Between FFB [2] and inertia [4]; it may be a retired parameter or from another subsystem. Only record it.",
        "Entre inercia [4] y amortiguación [7]. Solo registrar." to
            "Between inertia [4] and damping [7]. Only record it.",
        "Zona de suavizado/detalle de la señal. Si da 0, también podría ser la interpolación: no decide solo." to
            "Signal smoothing/detail zone. If it reads 0, it could also be interpolation: it doesn't decide on its own.",
        "Un 0 es evidencia débil: muchos parámetros valen 0. Si da 46, ojo: parecería filtro, no interpolación." to
            "A 0 is weak evidence: many parameters are 0. If it reads 46, note: it would look like the filter, not interpolation.",
        "Vecino documentado, no hueco: sirve de control de que las lecturas desconocidas responden con sentido." to
            "Documented neighbour, not a gap: it serves as a control that unknown reads respond sensibly.",
        "Vecino documentado de [25] (que vale 0 en el preset). Solo registrar; no es objetivo de esta búsqueda." to
            "Documented neighbour of [25] (which is 0 in the preset). Only record it; it isn't a target of this search.",
        "Que el límite suave esté apagado no predice el retain: puede valer 0 o 1. Solo registrar." to
            "The soft limit being off doesn't predict the retain: it can be 0 or 1. Only record it.",
        "Un 0 es evidencia débil: también encaja con la interpolación a 0 y con cualquier parámetro apagado." to
            "A 0 is weak evidence: it also fits interpolation at 0 and any parameter that's off.",
        "Un 0 es evidencia débil. Si da 9/90, parecería Road Sensitivity y habría que reordenar hipótesis." to
            "A 0 is weak evidence. If it reads 9/90, it would look like Road Sensitivity and the hypotheses would need reordering.",
        "Último hueco antes de la curva FFB. Si da 0, también podría ser interpolación o límite suave apagado." to
            "Last gap before the FFB curve. If it reads 0, it could also be interpolation or the soft limit off.",
        "Ojo: 46 es el crudo del probable filtro FFB ya visto en cmd12; aquí podría ser otra cosa con el mismo valor." to
            "Note: 46 is the raw value of the probable FFB filter already seen on cmd12; here it could be something else with the same value.",
        "Un 0 también encajaría con interpolación a 0 o límite suave apagado, pero es un valor demasiado común para concluir nada." to
            "A 0 would also fit interpolation at 0 or the soft limit off, but it's too common a value to conclude anything.",
        "Para confirmarlo: cambia solo ese ajuste en la app oficial, relee y comprueba que se mueve igual." to
            "To confirm it: change only that setting in the official app, read again and check it moves the same way.",
        // ---- transporte / prueba FFB / BLE (exactas)
        "Prueba FFB rechazada: falta confirmación explícita en pantalla." to
            "FFB test rejected: explicit on-screen confirmation is missing.",
        "Prueba cancelada sin confirmación: no se ha escrito nada." to
            "Test cancelled without confirmation: nothing has been written.",
        "Conecta tu R3 antes de la prueba: no se ha escrito nada." to
            "Connect your R3 before the test: nothing has been written.",
        "No se pudo abrir el permiso acotado: no se ha escrito nada." to
            "Couldn't open the scoped permission: nothing has been written.",
        "Prueba de escritura FFB: leyendo valor actual…" to
            "FFB write test: reading current value…",
        "Prueba FFB abortada: sin lectura inicial, no se escribe nada." to
            "FFB test aborted: no initial reading, nothing is written.",
        "Sin lectura inicial del FFB: no se ha escrito nada." to
            "No initial FFB reading: nothing has been written.",
        "Prueba FFB completada: +1 % verificado y original restaurado." to
            "FFB test complete: +1% verified and original restored.",
        "Original restaurado y verificado tras el fallo. Prueba detenida." to
            "Original restored and verified after the failure. Test stopped.",
        "la escritura no se confirmó" to "the write wasn't confirmed",
        "la lectura tras escribir no coincide" to
            "the read-back after writing doesn't match",
        "Permiso acotado de escritura abierto (solo prueba FFB reversible)." to
            "Scoped write permission open (reversible FFB test only).",
        "Permiso acotado de escritura cerrado." to "Scoped write permission closed.",
        "Escrituras de parámetros HABILITADAS (validado)" to
            "Parameter writes ENABLED (validated)",
        "Escrituras de parámetros deshabilitadas" to "Parameter writes disabled",
        "Este móvil no tiene Bluetooth." to "This phone has no Bluetooth.",
        "El Bluetooth está apagado. Actívalo para buscar tu Moza R3." to
            "Bluetooth is off. Turn it on to search for your Moza R3.",
        "Faltan permisos de Bluetooth para buscar y conectar tu Moza R3." to
            "Bluetooth permissions are missing to search for and connect your Moza R3.",
        "Escáner Bluetooth no disponible." to "Bluetooth scanner not available.",
        "No se pudo iniciar la conexión con el Moza R3." to
            "Couldn't start the connection to the Moza R3.",
        "timeout de conexión" to "connection timeout",
        "desconexión manual" to "manual disconnection",
        "Escritura RECHAZADA: flag de validación apagado (solo lectura)." to
            "Write REJECTED: validation flag off (read-only).",
        "escrituras deshabilitadas hasta validar la lectura en el R3 real" to
            "writes disabled until reading is validated on the real R3",
        "enviado sin respuesta" to "sent with no response",
        "descubrir servicios" to "discover services",
        "sin FFE0/FFE1 válido" to "no valid FFE0/FFE1",
        "Este dispositivo no parece un Moza R3 (sin canal FFE0/FFE1)." to
            "This device doesn't look like a Moza R3 (no FFE0/FFE1 channel).",
        "FFE0/FFE1 confirmado. Activando NOTIFY (CCCD)…" to
            "FFE0/FFE1 confirmed. Enabling NOTIFY (CCCD)…",
        "servicios descubiertos" to "services discovered",
        "activar NOTIFY (CCCD)" to "enable NOTIFY (CCCD)",
        "MTU omitido, se continúa" to "MTU skipped, continuing",
        ", escrituras validadas" to ", writes validated",
        "Sin permiso para detener el escaneo:" to "No permission to stop the scan:",
        "Sin permiso para desconectar:" to "No permission to disconnect:",
        // ---- RxLog
        "# Log RX BLE Moza R3 (hora · característica · hex crudo)" to
            "# Moza R3 BLE RX log (time · characteristic · raw hex)",
        " · en pausa" to " · paused",
        "(sin notificaciones RX registradas)" to "(no RX notifications recorded)",
        "(vacío)" to "(empty)",
        // ---- CopilotPhrases estáticas (formas ES)
        "Hola. ¿Qué coche llevamos hoy?" to "Hi. Which car are we taking today?",
        "Buenas. ¿Coche o ajuste? Lo dejo listo." to "Hey. Car or setup? I'll get it ready.",
        "Aquí estoy. ¿El de siempre o cambiamos?" to "I'm here. The usual one, or shall we change?",
        "¿Mejor así?" to "Better like that?",
        "Deshecho. Volvemos a lo de antes." to "Undone. Back to how it was.",
        "Vale, lo dejo como estaba." to "OK, leaving it as it was.",
        "Marcha atrás hecha. Como antes." to "Rolled back. As before.",
        "Volante más firme," to "Firmer wheel,",
        "Volante más ligero," to "Lighter wheel,",
        "¿Así?" to "Like that?",
        "¿Qué coche quieres?" to "Which car do you want?",
        "Dime qué coche buscas." to "Tell me which car you're looking for.",
        "¿Con qué coche salimos?" to "Which car shall we take out?",
        "No te he pillado. Repítelo más corto, porfa." to "I didn't catch that. Say it again, shorter please.",
        "Perdona, eso no lo he entendido. ¿Otra vez?" to "Sorry, I didn't understand that. Once more?",
        "¿Cómo? Dime coche o ajuste y lo hago." to "How's that? Tell me a car or a setting and I'll do it.",
        "Se ha cortado la conexión con el volante. Revisa que esté encendido." to "The connection to the wheel dropped. Check it's switched on.",
        "Sin conexión con el R3. Cuando vuelva, seguimos." to "No connection to the R3. We'll carry on when it's back.",
        "He perdido el volante. Acércalo y lo reintentamos." to "I've lost the wheel. Bring it closer and we'll retry.",
        "Subo la fuerza al" to "Increasing the force to",
        "Bajo la fuerza al" to "Reducing the force to",
        "como pediste" to "as you asked",
        "no puede estar vacío" to "must not be empty",
        "capacity debe ser positiva" to "capacity must be positive",
        // ---- formas, colores y etiquetas de opción
        "suave al principio" to "soft at the start",
        "siempre encendidos" to "always on",
        "más dura" to "harder",
        "más suave" to "softer",
        "Activar" to "Switch on",
        "Desactivar" to "Switch off",
        "Subir" to "Increase",
        "Bajar" to "Decrease",
        // ---- síntomas (etiquetas cortas; el consejo completo va nativo)
        "Sobreviraje a la entrada" to "Oversteer on entry",
        "Sobreviraje en mitad de curva" to "Oversteer mid-corner",
        "Sobreviraje a la salida" to "Oversteer on exit",
        "Subviraje a la entrada" to "Understeer on entry",
        "Subviraje en mitad de curva" to "Understeer mid-corner",
        "Subviraje a la salida" to "Understeer on exit",
        "Falta de tracción a la salida" to "Lack of traction on exit",
        "Baches y rebotes" to "Bumps and bouncing",
        "Volante pesado" to "Heavy wheel",
        "Volante ligero" to "Light wheel",
        "Volante vago" to "Vague wheel",
        "Sin detalle" to "No detail",
        "Saturación (clipping)" to "Saturation (clipping)",
        "Latigazos" to "Kicks",
        "Giro excesivo" to "Excessive steering",
        "verificado leyendo el R3" to "verified by reading the R3",
        "sin verificar" to "unverified",
        "rango seguro" to "safe range",
        "fuera del rango" to "outside the range",
        "fuera de rango" to "out of range",
        "NO coincide" to "does NOT match",
        "no coincide" to "doesn't match",
        // excepciones de protocolo que afloran vía e.message en logs
        "es de solo lectura; no se construye escritura" to
            "is read-only; no write is built",
        "es de solo lectura en v1; no se construye escritura" to
            "is read-only in v1; no write is built",
        "crudo fuera de rango" to "raw value out of range",
        "no es un parámetro de ángulo" to "isn't an angle parameter",
        "Punto de curva FFB fuera de" to "FFB curve point outside",
        "Ángulo total fuera de" to "Total angle outside",
        "Ángulo total impar" to "Odd total angle",
        "no convertible a grados por lado" to
            "not convertible to degrees per side",
        "FFB crudo fuera de" to "Raw FFB outside",
        "FFB fuera de" to "FFB outside",
        "usa writeAngleDegreesTotal()" to "use writeAngleDegreesTotal()",
        "usa writeAngleDegreesTotal() con angle_send_mode resuelto" to
            "use writeAngleDegreesTotal() with angle_send_mode resolved",
        "demasiado alto" to "too high",
        "demasiado bajo" to "too low",
        "Perfil de" to "Profile for",
        "perfil de" to "profile for",
    )

    /**
     * Último recurso: palabras sueltas frecuentes. Solo minúsculas o
     * inicio de frase (ver [replaceWord]); los nombres propios
     * capitalizados a mitad de frase quedan intactos. Sin palabras que
     * también sean inglés o modelos de coche (corsa, media, actual…).
     */
    private val OUTPUT_WORDS = listOf(
        "vale" to "OK",
        "listo" to "ready",
        "hecho" to "done",
        "perfecto" to "perfect",
        "gracias" to "thanks",
        "hola" to "hello",
        "buenas" to "hello",
        "coche" to "car",
        "coches" to "cars",
        "volante" to "wheel",
        "curva" to "corner",
        "curvas" to "corners",
        "ajuste" to "setting",
        "ajustes" to "settings",
        "fuerza" to "force",
        "duro" to "stiff",
        "dura" to "hard",
        "blando" to "soft",
        "blanda" to "soft",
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
        "perfil" to "profile",
        "guardado" to "saved",
        "guardada" to "saved",
        "vetado" to "vetoed",
        "repito" to "repeat it",
        "funcionó" to "worked",
        "funciono" to "worked",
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
        "síntomas" to "symptoms",
        "memoria" to "memory",
        "paso" to "step",
        "pasos" to "steps",
        "vueltas" to "laps",
        "vuelta" to "lap",
        "misma" to "same",
        "mismo" to "same",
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
        "cuatro" to "four",
        "cinco" to "five",
        "seis" to "six",
        "siete" to "seven",
        "ocho" to "eight",
        "nueve" to "nine",
        "diez" to "ten",
        "once" to "eleven",
        "doce" to "twelve",
        "trece" to "thirteen",
        "catorce" to "fourteen",
        "quince" to "fifteen",
        "veinte" to "twenty",
        "treinta" to "thirty",
        "cuarenta" to "forty",
        "cincuenta" to "fifty",
        "sesenta" to "sixty",
        "setenta" to "seventy",
        "ochenta" to "eighty",
        "noventa" to "ninety",
        "cien" to "one hundred",
        "ciento" to "hundred",
        "doscientos" to "two hundred",
        "trescientos" to "three hundred",
        "quinientos" to "five hundred",
        "novecientos" to "nine hundred",
        "cero" to "zero",
        "primero" to "first",
        "primera" to "first",
        "segundo" to "second",
        "segunda" to "second",
        "tercero" to "third",
        "tercera" to "third",
        "cuarto" to "fourth",
        "cuarta" to "fourth",
        "quinto" to "fifth",
        "quinta" to "fifth",
        "sexto" to "sixth",
        "sexta" to "sixth",
        "el" to "the",
        "la" to "the",
        "de" to "of",
        "en" to "in",
        "y" to "and",
        "o" to "or",
        "sí" to "yes",
        "al" to "to the",
        "del" to "of the",
        "por" to "by",
        // estados y participios de historial/confirmaciones
        "aplicado" to "applied",
        "aplicada" to "applied",
        "verificado" to "verified",
        "verificada" to "verified",
        "cargado" to "loaded",
        "cargada" to "loaded",
        "conectado" to "connected",
        "conectada" to "connected",
        "desconectado" to "disconnected",
        "leído" to "read",
        "escrito" to "written",
        "restaurado" to "restored",
        "confirmado" to "confirmed",
        "cancelado" to "cancelled",
        "rechazado" to "rejected",
        "bloqueado" to "blocked",
        "validado" to "validated",
        "activado" to "on",
        "activada" to "on",
        "desactivado" to "off",
        "desactivada" to "off",
        "encendido" to "on",
        "encendidos" to "on",
        "apagado" to "off",
        "apagada" to "off",
        "apagados" to "off",
        "abierto" to "open",
        "cerrado" to "closed",
        "disponible" to "available",
        "pendiente" to "pending",
        "nuevo" to "new",
        "nueva" to "new",
        "anterior" to "previous",
        "último" to "last",
        "última" to "last",
        "siguiente" to "next",
        "deshecho" to "undone",
        "deshacer" to "undo",
        "guardar" to "save",
        "aplicar" to "apply",
        "aplica" to "apply",
        "aplico" to "I apply",
        "cambiar" to "change",
        "cambia" to "changes",
        "leer" to "read",
        "escribir" to "write",
        "conectar" to "connect",
        "subir" to "increase",
        "bajar" to "decrease",
        "sube" to "increase",
        "baja" to "decrease",
        "subo" to "I increase",
        "bajo" to "I decrease",
        "activar" to "switch on",
        "desactivar" to "switch off",
        "restablecer" to "reset",
        "restablece" to "reset",
        "consultar" to "check",
        "consulta" to "query",
        "pregunta" to "question",
        "respuesta" to "answer",
        "historial" to "history",
        "registro" to "log",
        "errores" to "errors",
        "código" to "code",
        "estado" to "state",
        "conexión" to "connection",
        "lectura" to "reading",
        "escritura" to "writing",
        "escrituras" to "writes",
        "permiso" to "permission",
        "permisos" to "permissions",
        "micrófono" to "microphone",
        "reconocimiento" to "recognition",
        "voz" to "voice",
        "comando" to "command",
        "comandos" to "commands",
        "parámetro" to "parameter",
        "parámetros" to "parameters",
        "valor" to "value",
        "valores" to "values",
        "rango" to "range",
        "seguro" to "safe",
        "oficial" to "official",
        "lista" to "list",
        "blanca" to "allowlist",
        "negra" to "blacklist",
        "crudo" to "raw",
        "trama" to "frame",
        "servicios" to "services",
        "notificaciones" to "notifications",
        "tamaño" to "size",
        "búsqueda" to "scan",
        "escaneo" to "scan",
        "desconexión" to "disconnection",
        "reintento" to "retry",
        "prueba" to "test",
        "resultado" to "result",
        "resultados" to "results",
        "consejo" to "advice",
        "sesión" to "session",
        "usuario" to "user",
        "pantalla" to "screen",
        "freno" to "brake",
        "acelerador" to "throttle",
        "embrague" to "clutch",
        "pedales" to "pedals",
        "aro" to "rim",
        "marcha" to "gear",
        "revoluciones" to "revs",
        "parpadeo" to "flashing",
        "brillo" to "brightness",
        "botones" to "buttons",
        "telemetría" to "telemetry",
        "banderas" to "flags",
        "ganancia" to "gain",
        "muelle" to "spring",
        "centrado" to "centering",
        "inercia" to "inertia",
        "velocidad" to "speed",
        "ángulo" to "angle",
        "giro" to "steering",
        "límite" to "limit",
        "rigidez" to "stiffness",
        "filtro" to "filter",
        "sensibilidad" to "sensitivity",
        "carretera" to "road",
        "protección" to "protection",
        "manos" to "hands",
        "temperatura" to "temperature",
        "nivel" to "level",
        "índice" to "index",
        "unidad" to "unit",
        "banda" to "band",
        "bandas" to "bands",
        "lineal" to "linear",
        "progresiva" to "progressive",
        "progresivo" to "progressive",
        "nula" to "none",
        "pequeña" to "small",
        "rojo" to "red",
        "azul" to "blue",
        "verde" to "green",
        "amarillo" to "yellow",
        "blanco" to "white",
        "naranja" to "orange",
        "morado" to "purple",
        "rosa" to "pink",
        "cian" to "cyan",
        "mucho" to "a lot",
        "poco" to "a little",
        "más" to "more",
        "menos" to "less",
        "muy" to "very",
        "demasiado" to "too much",
        "bastante" to "quite a lot",
        "siempre" to "always",
        "nunca" to "never",
        "todavía" to "still",
        "aún" to "still",
        "ya" to "already",
        "nada" to "nothing",
        "todo" to "everything",
        "todos" to "all",
        "todas" to "all",
        "otro" to "other",
        "otra" to "other",
        "otros" to "others",
        "clase" to "class",
        "año" to "year",
        "sufijo" to "suffix",
        "marca" to "make",
        "modelo" to "model",
        "nombre" to "name",
        "número" to "number",
        "opción" to "option",
        "opciones" to "options",
        "lado" to "side",
        "total" to "total",
        "totales" to "total",
        "máximo" to "maximum",
        "máxima" to "maximum",
        "mínimo" to "minimum",
        "mínima" to "minimum",
        "alto" to "high",
        "alta" to "high",
        "medio" to "medium",
        "fácil" to "easy",
        "difícil" to "hard",
        "riesgo" to "risk",
        "fallo" to "failure",
        "falló" to "failed",
        "verificación" to "verification",
        "confirmación" to "confirmation",
        "restauración" to "restore",
        "configuración" to "configuration",
        "conocida" to "known",
        "centrar" to "centre",
        "escala" to "scale",
        "hipótesis" to "hypothesis",
        "esperado" to "expected",
        "evidencia" to "evidence",
        "débil" to "weak",
        "coincide" to "matches",
        "líneas" to "lines",
        "pausa" to "pause",
        "hora" to "time",
        "característica" to "characteristic",
        "vacío" to "empty",
        "truncados" to "truncated",
        "antiguas" to "old",
        "descartadas" to "discarded",
        "omitidas" to "omitted",
        "registradas" to "recorded",
        "parcial" to "partial",
        "detectada" to "detected",
        "concedido" to "granted",
        "ninguno" to "none",
        "ninguna" to "none",
        "llamada" to "call",
        "escuchando" to "listening",
        "pensando" to "thinking",
        "hablando" to "speaking",
        "reintentando" to "retrying",
        "buscando" to "searching",
        "conectando" to "connecting",
        "leyendo" to "reading",
        "activando" to "enabling",
        "negociando" to "negotiating",
        "reconectando" to "reconnecting",
        "desconectando" to "disconnecting",
        "fijado" to "set",
        "validada" to "validated",
        "subvira" to "understeers",
        "sobrevira" to "oversteers",
        "destino" to "target",
        "fuera" to "outside",
        "dentro" to "inside",
        "impar" to "odd",
        "par" to "even",
        "convertible" to "convertible",
        "construye" to "builds",
        "reversible" to "reversible",
        "acotado" to "scoped",
        "acotada" to "scoped",
        "inventado" to "invented",
        "válido" to "valid",
        "válida" to "valid",
        "inválido" to "invalid",
        "desconocido" to "unknown",
        "desconocida" to "unknown",
        "conocido" to "known",
        "segura" to "safe",
        "firme" to "firm",
        "común" to "common",
        "suficiente" to "enough",
        "claridad" to "clarity",
        "ejemplo" to "example",
        "momento" to "moment",
        "segundos" to "seconds",
        "minutos" to "minutes",
        "idioma" to "language",
        "español" to "Spanish",
        "inglés" to "English",
        "móvil" to "phone",
        "fábrica" to "factory",
        "trabajo" to "work",
        "seguridad" to "safety",
        "fuerte" to "strong",
        "esperando" to "waiting",
        "corrección" to "correction",
        "frase" to "sentence",
        "partes" to "parts",
        "entero" to "whole number",
        "enteros" to "whole numbers",
        "negativo" to "negative",
        "positivo" to "positive",
        "sentido" to "sense",
        "mezcles" to "mix",
        "mezclarlo" to "mixing it",
        "aparte" to "separately",
        "sola" to "only",
        "propio" to "own",
        "ningún" to "no",
        "algún" to "some",
        "veces" to "times",
        "hoy" to "today",
        "ayer" to "yesterday",
        "mañana" to "tomorrow",
        "jamás" to "never",
        "tampoco" to "neither",
        "quizá" to "maybe",
        "quizás" to "maybe",
        "claro" to "of course",
        "exacto" to "exactly",
        "correcto" to "correct",
        "perdón" to "sorry",
        "porfa" to "please",
        "favor" to "favour",
    )
}
