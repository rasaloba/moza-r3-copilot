package com.alberto.mozar3.voice

import java.text.Normalizer
import kotlin.math.abs

/**
 * Copiloto por síntomas (B7-7): núcleo puro, sin Android ni BLE.
 *
 * Entrada: lo que dice Alberto («se me va al final de las curvas»,
 * «al frenar no me gira»). Salida: [SymptomAdvice] con diagnóstico
 * probable, explicación breve de copiloto, sugerencia de setup del
 * juego (SOLO texto: suspensión/alas/diferencial no los toca la app,
 * se ponen a mano en la Xbox) y deltas pequeños y acotados sobre los
 * parámetros seguros de la base R3 que la app sí controla.
 *
 * Honestidad mecánica: la base no cambia el equilibrio del coche.
 * Subvirar/sobrevirar se corrige en el setup del juego (o conduciendo);
 * los deltas de base solo cambian cómo se siente y cómo de fácil es
 * corregir con las manos. Por eso cada consejo lleva las dos patas y
 * el diagnóstico lo dice sin vender humo.
 *
 * Claves de [SymptomAdvice.baseDeltas]: ids canónicos SafeApply en
 * unidades UI, los mismos de los descriptores de MainActivity
 * (`gameFfbPercent`, `damperPercent`, `frictionPercent`,
 * `naturalInertia`, `maxSteeringSpeed`, `eqBand1`..`eqBand6`).
 * El integrador suma el delta al valor actual/perfil, acota al rango
 * del descriptor y aplica vía SafeApply; este objeto nunca escribe.
 *
 * Límites duros de los deltas propuestos (verificados en tests):
 *  - como mucho 2 parámetros por consejo (un cambio cada vez, o dos
 *    que se compensan);
 *  - |delta| <= 10, salvo inercia natural (escala 100-500) <= 20;
 *  - nunca ángulo, par máximo, muelle, protección de manos ni
 *    inversión de FFB: el ángulo se revisa contra el lock del perfil,
 *    no por un síntoma suelto;
 *  - [SymptomAdvice.needsConfirmation] si cambia la fuerza FFB, si un
 *    delta llega a 10 (20 en inercia) o si el conjunto es relevante;
 *    SafeApply puede pedir su propia confirmación además.
 *
 * Determinista y testeable: misma frase, mismo consejo. Sin estado:
 * el historial y el feedback los guarda `data/CarMemoryStore`.
 */

/** Síntoma reconocido. La fase (entrada/medio/salida) manda en el setup. */
enum class Symptom {
    SOBREVIRAJE_ENTRADA,
    SOBREVIRAJE_MEDIO,
    SOBREVIRAJE_SALIDA,
    /** Sobreviraje sin fase clara: consejo prudente y pregunta de fase. */
    SOBREVIRAJE,
    SUBVIRAJE_ENTRADA,
    SUBVIRAJE_MEDIO,
    SUBVIRAJE_SALIDA,
    /** Subviraje sin fase clara. */
    SUBVIRAJE,
    /** Patina / pierde tracción al dar gas. */
    TRACCION_SALIDA,
    /** Baches, pianos y rebotes que descolocan. */
    BACHES_REBOTES,
    VOLANTE_PESADO,
    VOLANTE_LIGERO,
    /** Vago/impreciso, sobre todo en el centro. */
    VOLANTE_VAGO,
    /** Plano, sin información de agarre ni de superficie. */
    SIN_DETALLE,
    /** Saturación: todo igual de duro, se pierde el detalle fino. */
    CLIPPING,
    /** Latigazos/tirones que arrancan el volante de las manos. */
    LATIGAZOS,
    /** Gira demasiado / nervioso de dirección: quiere girar menos. */
    GIRO_EXCESIVO,
}

/** Respuesta de Alberto tras probar un consejo. */
enum class SymptomFeedback { FUNCIONO, NO_FUNCIONO, IGUAL, PEOR }

/**
 * Consejo del copiloto.
 *
 * @param symptom síntoma interpretado.
 * @param diagnosis diagnóstico probable + explicación breve (pantalla).
 * @param gameSetupHint sugerencia de setup DENTRO del juego, solo texto;
 *   la app no la aplica nunca.
 * @param baseDeltas deltas acotados sobre la base, id SafeApply -> delta
 *   en unidades UI. Vacío si no hay nada prudente que tocar en la base.
 * @param needsConfirmation true si el cambio es relevante y hay que
 *   pedir un «sí» antes de aplicar (además de lo que exija SafeApply).
 * @param spokenSummary frase corta para TTS, en tono copiloto.
 */
data class SymptomAdvice(
    val symptom: Symptom,
    val diagnosis: String,
    val gameSetupHint: String,
    val baseDeltas: Map<String, Int>,
    val needsConfirmation: Boolean,
    val spokenSummary: String,
)

object SymptomCopilot {

    /** Tope de |delta| por parámetro (inercia natural aparte). */
    const val MAX_ABS_DELTA = 10

    /** Tope de |delta| de inercia natural (escala 100-500, paso 10). */
    const val MAX_ABS_INERTIA_DELTA = 20

    /** Ids que un consejo puede proponer. Nada más, nunca. */
    val ALLOWED_DELTA_IDS: Set<String> = setOf(
        "gameFfbPercent", "damperPercent", "frictionPercent",
        "naturalInertia", "maxSteeringSpeed",
        "eqBand1", "eqBand2", "eqBand3", "eqBand4", "eqBand5", "eqBand6",
    )

    private const val SOLO_TEXTO =
        "En el juego (solo sugerencia, la app no lo toca): "

    /**
     * Analiza una frase en español. Devuelve null si no reconoce un
     * síntoma (incluidas frases de feedback o comandos de ajuste:
     * esos van por sus parsers, no por el copiloto).
     */
    fun analyze(text: String, language: VoiceLanguage = VoiceLanguage.ES): SymptomAdvice? {
        // Inglés: misma detección/seguridad sobre la forma canónica ES,
        // pero los textos salen de la tabla EN completa de abajo, no de
        // traducir palabra a palabra un párrafo español.
        if (language == VoiceLanguage.EN) {
            return analyze(EnglishVoice.toSpanish(text))?.let { englishAdvice(it) }
        }
        val t = normalize(text)
        if (t.isBlank()) return null
        // El feedback no es un síntoma nuevo.
        if (parseFeedback(text) != null && !hasSymptomWords(t)) return null

        val phase = phaseOf(t)

        // --- Saturación y latigazos primero: son de la base, no del coche.
        if (hasAny(t, "clipping", "saturad", "satura", "se aplana",
                "todo igual de duro", "pierde el detalle en las curvas fuertes",
                "se queda duro y no siento")) {
            return advice(
                Symptom.CLIPPING,
                diagnosis = "Probable saturación (clipping): la fuerza llega al techo " +
                    "del R3 y todo se siente igual de duro, así que pierdes el detalle " +
                    "justo cuando más lo necesitas. Bajar un poco la fuerza devuelve " +
                    "información, aunque parezca lo contrario.",
                gameSetupHint = SOLO_TEXTO + "baja el gain del juego 5-10 puntos " +
                    "(en ACC, el gain del coche; en AC, el gain general o el del coche) " +
                    "y prueba una vuelta antes de tocar otra cosa.",
                deltas = mapOf("gameFfbPercent" to -10, "eqBand1" to -5),
                spoken = "Eso suena a saturación: fuerza al techo y sin detalle. " +
                    "Te propongo bajar la fuerza de la base 10 puntos y la banda 1 " +
                    "del ecualizador 5. ¿Lo aplico?",
            )
        }
        if (hasAny(t, "latigazo", "me arranca el volante", "se me escapa el volante",
                "tirones", "me da tirones", "oscila solo", "se mueve solo",
                "me pelea el volante", "pelea conmigo")) {
            return advice(
                Symptom.LATIGAZOS,
                diagnosis = "Probables latigazos: la base devuelve la fuerza más rápido " +
                    "de lo que puedes sujetarla y el volante se pelea contigo. Más " +
                    "amortiguación y un tope de velocidad de giro más bajo lo calman " +
                    "sin quitarte la información importante.",
                gameSetupHint = SOLO_TEXTO + "baja los efectos de carretera y pianos " +
                    "(road/kerb) unos puntos y, si sigue, el gain 5 puntos.",
                deltas = mapOf("damperPercent" to 10, "maxSteeringSpeed" to -10),
                spoken = "Latigazos: el volante se te pelea. Subo la amortiguación 10 " +
                    "y bajo la velocidad máxima de giro 10 para calmarlo. ¿Lo aplico?",
            )
        }
        if (hasAny(t, "bache", "rebota", "rebotes", "saltos", "pianos me",
                "bordillo", "kerb", "me descoloca", "vibra mucho", "vibracion")) {
            return advice(
                Symptom.BACHES_REBOTES,
                diagnosis = "Los baches y pianos te llegan demasiado crudos a las manos " +
                    "y te descolocan. Un poco más de amortiguación y menos banda alta " +
                    "del ecualizador suaviza el golpe sin esconder el agarre.",
                gameSetupHint = SOLO_TEXTO + "baja road/kerb unos puntos; en el setup, " +
                    "amortiguadores más blandos en compresión rápida si el coche rebota " +
                    "de verdad y no solo en el volante.",
                deltas = mapOf("damperPercent" to 5, "eqBand6" to -10),
                spoken = "Baches demasiado crudos. Subo la amortiguación 5 y bajo la " +
                    "banda 6 del ecualizador 10. ¿Lo aplico?",
            )
        }

        // --- Tracción al acelerar (antes que sobreviraje genérico).
        if (hasAny(t, "patina", "pierdo traccion", "pierde traccion", "sin traccion",
                "rueda trasera patina", "patinan las traseras") ||
            (hasAny(t, "al acelerar", "dando gas", "al dar gas", "a la salida") &&
                hasAny(t, "se me va", "se va de atras", "se va de cola", "derrapa",
                    "se cruza", "se me cruza"))) {
            return advice(
                Symptom.TRACCION_SALIDA,
                diagnosis = "Probable falta de tracción a la salida: al dar gas la " +
                    "trasera no agarra y el coche se cruza. La base no crea agarre; " +
                    "solo puede ayudarte a notar antes que patina para dosificar el gas.",
                gameSetupHint = SOLO_TEXTO + "gas más progresivo y, en el setup, " +
                    "diferencial con menos bloqueo en aceleración (power), un punto " +
                    "más de control de tracción o un poco más de ala trasera si la hay.",
                deltas = mapOf("damperPercent" to 5, "eqBand4" to 5),
                spoken = "Patina al acelerar: falta tracción a la salida. En la base " +
                    "subo amortiguación 5 y la banda 4 del ecualizador 5 para que lo " +
                    "notes antes. Di «aplícalo» y lo dejo hecho.",
            )
        }

        // --- Giro excesivo / nervioso (quiere girar menos).
        if (hasAny(t, "gira demasiado", "girar menos", "gire menos",
                "demasiado nervioso", "muy nervioso", "nervioso de direccion",
                "demasiado sensible", "reacciona demasiado", "muy reactivo")) {
            return advice(
                Symptom.GIRO_EXCESIVO,
                diagnosis = "Probable dirección demasiado nerviosa: el coche gira " +
                    "más de lo que pides y cada corrección se pasa. Un poco más de " +
                    "amortiguación y un tope de velocidad de giro más bajo lo " +
                    "serenan sin quitarte giro cuando lo necesitas.",
                gameSetupHint = SOLO_TEXTO + "revisa que el ángulo del juego coincida " +
                    "con el del perfil; si el coche sigue nervioso, barra " +
                    "estabilizadora delantera un punto más dura en el setup.",
                deltas = mapOf("damperPercent" to 5, "maxSteeringSpeed" to -5),
                spoken = "Gira demasiado, nervioso de dirección. Amortiguación " +
                    "más 5 y velocidad máxima de giro menos 5. ¿Lo aplico?",
            )
        }

        // --- Sobreviraje.
        if (isOversteer(t)) {
            return when (phase) {
                Phase.ENTRADA -> advice(
                    Symptom.SOBREVIRAJE_ENTRADA,
                    diagnosis = "Probable sobreviraje a la entrada: la trasera se " +
                        "suelta al girar o al soltar el freno. El equilibrio se corrige " +
                        "en el juego; en la base, un poco más de amortiguación y menos " +
                        "fricción te dejan contravolantear rápido sin que el volante " +
                        "se dispare.",
                    gameSetupHint = SOLO_TEXTO + "frena más en línea recta y suelta el " +
                        "freno más suave; en el setup, reparto de frenada un punto hacia " +
                        "delante o barra estabilizadora trasera más blanda.",
                    deltas = mapOf("damperPercent" to 5, "frictionPercent" to -5),
                    spoken = "Sobreviraje a la entrada: se suelta de atrás al girar. " +
                        "Amortiguación más 5 y fricción menos 5 para corregir rápido. " +
                        "Di «aplícalo» y lo dejo hecho.",
                )
                Phase.MEDIO -> advice(
                    Symptom.SOBREVIRAJE_MEDIO,
                    diagnosis = "Probable sobreviraje en mitad de curva, ya apoyado: " +
                        "la trasera no aguanta el apoyo. Es equilibrio del coche, no de " +
                        "la base; el ajuste de base solo te da un volante más sereno " +
                        "para sostenerlo.",
                    gameSetupHint = SOLO_TEXTO + "en el setup, barra estabilizadora " +
                        "trasera más blanda o delantera más dura, y revisa presiones " +
                        "traseras; un punto más de ala trasera si es curva rápida.",
                    deltas = mapOf("damperPercent" to 5, "eqBand3" to 5),
                    spoken = "Sobreviraje en mitad de curva, apoyado. Amortiguación " +
                        "más 5 y banda 3 del ecualizador más 5. Di «aplícalo» y lo " +
                        "dejo hecho.",
                )
                Phase.SALIDA -> advice(
                    Symptom.SOBREVIRAJE_SALIDA,
                    diagnosis = "Probable sobreviraje a la salida: al final de la curva, " +
                        "cuando vuelves al gas, la cola se va. La base no crea tracción; " +
                        "más amortiguación y menos fricción te ayudan a cazarlo sin " +
                        "pasarte de contravolante.",
                    gameSetupHint = SOLO_TEXTO + "abre el gas más tarde y progresivo; " +
                        "en el setup, diferencial con menos bloqueo en aceleración " +
                        "(power) o un punto más de control de tracción.",
                    deltas = mapOf("damperPercent" to 5, "frictionPercent" to -5),
                    spoken = "Sobreviraje a la salida: se te va al final de la curva. " +
                        "Amortiguación más 5 y fricción menos 5. Di «aplícalo» y lo " +
                        "dejo hecho.",
                )
                null -> advice(
                    Symptom.SOBREVIRAJE,
                    diagnosis = "Probable sobreviraje, pero sin fase clara: no es lo " +
                        "mismo a la entrada que a la salida y el arreglo del juego " +
                        "cambia. De momento, un toque de amortiguación para calmar el " +
                        "volante; dime si se va al entrar, en mitad o al salir y afino.",
                    gameSetupHint = SOLO_TEXTO + "dime la fase antes de tocar el setup: " +
                        "entrada suele ser frenada/reparto, medio barras/presiones y " +
                        "salida diferencial/tracción.",
                    deltas = mapOf("damperPercent" to 5),
                    spoken = "Se te va de atrás, pero ¿al entrar, en mitad de curva o " +
                        "al salir? De momento subo la amortiguación 5. Di «aplícalo» " +
                        "y lo dejo hecho.",
                )
            }
        }

        // --- Subviraje.
        if (isUndersteer(t)) {
            return when (phase) {
                Phase.ENTRADA -> advice(
                    Symptom.SUBVIRAJE_ENTRADA,
                    diagnosis = "Probable subviraje a la entrada: al frenar y girar, el " +
                        "morro no entra y el coche sigue recto. Suele ser frenada " +
                        "demasiado fuerte o reparto muy delantero. En la base, menos " +
                        "fricción y amortiguación dejan el volante más libre para " +
                        "apuntar y notar cuándo el morro agarra.",
                    gameSetupHint = SOLO_TEXTO + "frena antes y suelta el freno al " +
                        "girar (trail braking suave); en el setup, reparto de frenada " +
                        "un punto hacia atrás o barra delantera más blanda.",
                    deltas = mapOf("frictionPercent" to -5, "damperPercent" to -5),
                    spoken = "Subviraje a la entrada: al frenar no te gira. Fricción " +
                        "menos 5 y amortiguación menos 5. Di «aplícalo» y lo dejo hecho.",
                )
                Phase.MEDIO -> advice(
                    Symptom.SUBVIRAJE_MEDIO,
                    diagnosis = "Probable subviraje en mitad de curva: ya apoyado, el " +
                        "morro empuja hacia fuera. Es equilibrio del coche; en la base " +
                        "quito fricción y subo un poco el detalle para notar el límite " +
                        "del tren delantero antes de pasarlo.",
                    gameSetupHint = SOLO_TEXTO + "en el setup, barra estabilizadora " +
                        "delantera más blanda o trasera más dura, revisa presiones " +
                        "delanteras y, en curva rápida, un punto más de ala delantera.",
                    deltas = mapOf("frictionPercent" to -5, "eqBand2" to 5),
                    spoken = "Subviraje en mitad de curva: empuja de morro. Fricción " +
                        "menos 5 y banda 2 del ecualizador más 5. Di «aplícalo» y lo " +
                        "dejo hecho.",
                )
                Phase.SALIDA -> advice(
                    Symptom.SUBVIRAJE_SALIDA,
                    diagnosis = "Probable subviraje a la salida: al dar gas el morro se " +
                        "abre y no cierra la curva. Suele ser el diferencial bloqueando " +
                        "de más en aceleración. La base solo puede hacer el volante más " +
                        "ligero para acompañar la salida.",
                    gameSetupHint = SOLO_TEXTO + "en el setup, diferencial con menos " +
                        "bloqueo en aceleración (power); espera a tener el volante más " +
                        "recto antes de dar todo el gas.",
                    deltas = mapOf("frictionPercent" to -5, "damperPercent" to -5),
                    spoken = "Subviraje a la salida: al dar gas se abre de morro. " +
                        "Fricción menos 5 y amortiguación menos 5. Di «aplícalo» y lo " +
                        "dejo hecho.",
                )
                null -> advice(
                    Symptom.SUBVIRAJE,
                    diagnosis = "Probable subviraje, pero sin fase clara: el arreglo del " +
                        "juego cambia según sea entrada, medio o salida. De momento " +
                        "quito un poco de fricción; dime cuándo empuja de morro y afino.",
                    gameSetupHint = SOLO_TEXTO + "dime la fase antes de tocar el setup: " +
                        "entrada suele ser frenada/reparto, medio barras/presiones y " +
                        "salida diferencial.",
                    deltas = mapOf("frictionPercent" to -5),
                    spoken = "Empuja de morro, pero ¿al entrar, en mitad de curva o al " +
                        "salir? De momento fricción menos 5. Di «aplícalo» y lo dejo " +
                        "hecho.",
                )
            }
        }

        // --- Sensación del volante.
        if (hasAny(t, "vago", "impreciso", "muerto en el centro", "zona muerta",
                "holgura", "no siento el centro", "flojo en el centro",
                "sin centro", "flotando")) {
            return advice(
                Symptom.VOLANTE_VAGO,
                diagnosis = "Volante vago, sobre todo en el centro: falta peso e " +
                    "información alrededor del punto medio. Un poco más de fricción e " +
                    "inercia natural le dan cuerpo sin subir la fuerza bruta.",
                gameSetupHint = SOLO_TEXTO + "revisa que el ángulo del juego coincida " +
                    "con el del perfil (900 en ACC) y la fuerza mínima: un punto más " +
                    "de minimum force si el centro está muerto.",
                deltas = mapOf("frictionPercent" to 5, "naturalInertia" to 20),
                spoken = "Volante vago en el centro. Fricción más 5 e inercia natural " +
                    "más 20 para darle cuerpo. ¿Lo aplico?",
            )
        }
        if (hasAny(t, "sin detalle", "no siento la carretera", "no siento el agarre",
                "no noto nada", "muy plano", "esta plano", "insensible",
                "no siento nada", "sin informacion")) {
            return advice(
                Symptom.SIN_DETALLE,
                diagnosis = "Falta detalle: el volante está plano y no te cuenta el " +
                    "agarre ni la superficie. Subir una banda media-alta del " +
                    "ecualizador y quitar fricción destapa la información sin subir " +
                    "la fuerza total (que podría saturar).",
                gameSetupHint = SOLO_TEXTO + "sube un poco road/slip effects si están " +
                    "a cero y revisa que el gain no esté tan bajo que aplaste el " +
                    "detalle fino.",
                deltas = mapOf("eqBand4" to 10, "frictionPercent" to -5),
                spoken = "Sin detalle: volante plano. Banda 4 del ecualizador más 10 " +
                    "y fricción menos 5. ¿Lo aplico?",
            )
        }
        if (hasAny(t, "pesado", "muy duro", "demasiado duro", "cuesta girar",
                "me cansan los brazos", "brazos cansados", "no puedo con el volante")) {
            return advice(
                Symptom.VOLANTE_PESADO,
                diagnosis = "Volante demasiado pesado: peleas con la fuerza en vez de " +
                    "escucharla, y eso cansa y esconde el detalle. Bajo la fuerza de " +
                    "la base y un poco de fricción; si aun así satura, el siguiente " +
                    "paso es el gain del juego.",
                gameSetupHint = SOLO_TEXTO + "si sigue pesado, baja el gain del juego " +
                    "5 puntos en vez de seguir bajando la base.",
                deltas = mapOf("gameFfbPercent" to -5, "frictionPercent" to -5),
                spoken = "Volante pesado. Fuerza de la base menos 5 y fricción menos " +
                    "5. ¿Lo aplico?",
            )
        }
        if (hasAny(t, "ligero", "muy blando", "demasiado blando", "flojo",
                "sin peso", "no pesa", "muy suave", "demasiado suave")) {
            return advice(
                Symptom.VOLANTE_LIGERO,
                diagnosis = "Volante demasiado ligero: falta peso para apoyar las " +
                    "manos y leer el tren delantero. Subo un poco la fuerza y la " +
                    "fricción; paso corto para no pasarnos a saturación.",
                gameSetupHint = SOLO_TEXTO + "si sigue ligero, sube el gain del juego " +
                    "5 puntos; vigila que no aparezca saturación en curvas fuertes.",
                deltas = mapOf("gameFfbPercent" to 5, "frictionPercent" to 5),
                spoken = "Volante ligero. Fuerza de la base más 5 y fricción más 5. " +
                    "¿Lo aplico?",
            )
        }

        return null
    }

    /**
     * Feedback tras probar un consejo: «funcionó», «no funcionó»,
     * «igual» (y variantes). Null si la frase no es feedback claro.
     * El orden importa: «no funcionó» y «ni mejor ni peor» contienen
     * palabras de «funcionó» y se resuelven antes.
     */
    fun parseFeedback(text: String, language: VoiceLanguage = VoiceLanguage.ES): SymptomFeedback? {
        if (language == VoiceLanguage.EN) return parseFeedback(EnglishVoice.toSpanish(text))
        val t = normalize(text)
        if (t.isBlank()) return null
        if (hasAny(t, "ni mejor ni peor", "sigue igual", "esta igual", "igual que antes",
                "lo mismo", "sin cambio", "sin cambios", "no noto diferencia",
                "no noto cambio", "no ha cambiado")) {
            return SymptomFeedback.IGUAL
        }
        if (hasAny(t, "empeoro", "ha empeorado", "peor que antes", "mucho peor",
                "va peor", "esta peor", "ahora peor") || t == "peor") {
            return SymptomFeedback.PEOR
        }
        if (hasAny(t, "no funciono", "no ha funcionado", "no funciona", "sigue mal",
                "no mejoro", "no ha mejorado", "no sirve", "no me sirve")) {
            return SymptomFeedback.NO_FUNCIONO
        }
        if (hasAny(t, "funciono", "ha funcionado", "mucho mejor", "mejor asi",
                "ahora si", "va bien", "va mejor", "perfecto", "resuelto",
                "se arreglo", "ya gira", "ya no se va")) {
            return SymptomFeedback.FUNCIONO
        }
        if (t == "igual" || hasAny(t, " igual", "igual ")) return SymptomFeedback.IGUAL
        if (t == "mejor") return SymptomFeedback.FUNCIONO
        return null
    }

    /**
     * Frase corta con los deltas para pantalla/TTS, p. ej.
     * «amortiguación +5, fricción -5». Vacía si no hay deltas.
     */
    fun describeDeltas(deltas: Map<String, Int>, language: VoiceLanguage = VoiceLanguage.ES): String {
        val labels = if (language == VoiceLanguage.EN) DELTA_LABELS_EN else DELTA_LABELS_ES
        return deltas.entries
            .filter { it.value != 0 }
            .joinToString(", ") { (id, delta) ->
                "${labels[id] ?: id} ${if (delta > 0) "+" else ""}$delta"
            }
    }

    /** Etiquetas en inglés de los ids que el copiloto puede proponer. */
    val DELTA_LABELS_EN: Map<String, String> = mapOf(
        "gameFfbPercent" to "FFB force",
        "damperPercent" to "damping",
        "frictionPercent" to "friction",
        "naturalInertia" to "natural inertia",
        "maxSteeringSpeed" to "maximum steering speed",
        "eqBand1" to "equalizer band 1",
        "eqBand2" to "equalizer band 2",
        "eqBand3" to "equalizer band 3",
        "eqBand4" to "equalizer band 4",
        "eqBand5" to "equalizer band 5",
        "eqBand6" to "equalizer band 6",
    )

    /** Mismo consejo (síntoma, deltas y confirmación) con textos EN. */
    fun englishAdvice(advice: SymptomAdvice): SymptomAdvice {
        val (diagnosis, hint, spoken) = ENGLISH_TEXTS.getValue(advice.symptom)
        return advice.copy(
            diagnosis = diagnosis,
            gameSetupHint = hint,
            spokenSummary = spoken,
        )
    }

    private const val SOLO_TEXTO_EN =
        "In the game (suggestion only, the app doesn't touch it): "

    /**
     * Diagnosis / game hint / spoken summary en inglés completo por
     * síntoma, espejo de los textos ES de [analyze]. Si se toca un
     * consejo en español, tocar también su entrada aquí.
     */
    private val ENGLISH_TEXTS: Map<Symptom, Triple<String, String, String>> = mapOf(
        Symptom.CLIPPING to Triple(
            "Likely saturation (clipping): the force hits the R3's ceiling " +
                "and everything feels equally heavy, so you lose detail just " +
                "when you need it most. Lowering the force a little brings " +
                "information back, even though it sounds backwards.",
            SOLO_TEXTO_EN + "lower the game gain by 5-10 points " +
                "(in ACC, the car gain; in AC, the general gain or the car gain) " +
                "and try one lap before touching anything else.",
            "That sounds like saturation: force at the ceiling and no detail. " +
                "I suggest lowering the base force by 10 points and equalizer " +
                "band 1 by 5. Shall I apply it?",
        ),
        Symptom.LATIGAZOS to Triple(
            "Likely kicks: the base returns force faster than you can hold " +
                "it and the wheel fights you. More damping and a lower " +
                "steering-speed limit calm it down without taking away the " +
                "important information.",
            SOLO_TEXTO_EN + "lower the road and kerb effects a few points " +
                "and, if it persists, the gain by 5 points.",
            "Kicks: the wheel is fighting you. I'll raise damping by 10 " +
                "and lower the maximum steering speed by 10 to calm it. " +
                "Shall I apply it?",
        ),
        Symptom.BACHES_REBOTES to Triple(
            "Bumps and kerbs reach your hands too raw and throw you off. " +
                "A little more damping and less high equalizer band softens " +
                "the hit without hiding grip.",
            SOLO_TEXTO_EN + "lower road/kerb a few points; in the setup, " +
                "softer dampers in fast compression if the car really bounces " +
                "and it isn't only in the wheel.",
            "Bumps too raw. I'll raise damping by 5 and lower equalizer " +
                "band 6 by 10. Shall I apply it?",
        ),
        Symptom.TRACCION_SALIDA to Triple(
            "Likely lack of traction on exit: when you get on the throttle " +
                "the rear won't grip and the car steps sideways. The base " +
                "can't create grip; it can only help you feel the wheelspin " +
                "earlier so you can feed the throttle in.",
            SOLO_TEXTO_EN + "more progressive throttle and, in the setup, " +
                "a differential with less locking under acceleration (power), " +
                "one point more traction control, or a little more rear wing " +
                "if there is one.",
            "It wheelspins under throttle: lack of traction on exit. On the " +
                "base I'll raise damping by 5 and equalizer band 4 by 5 so " +
                "you feel it earlier. Say “apply it” and I'll do it.",
        ),
        Symptom.GIRO_EXCESIVO to Triple(
            "Likely steering that's too nervous: the car turns more than " +
                "you ask and every correction overshoots. A little more " +
                "damping and a lower steering-speed limit settle it without " +
                "taking away lock when you need it.",
            SOLO_TEXTO_EN + "check the game steering angle matches the " +
                "profile's; if the car is still nervous, one point stiffer " +
                "front anti-roll bar in the setup.",
            "It turns too much, nervous steering. Damping plus 5 and " +
                "maximum steering speed minus 5. Shall I apply it?",
        ),
        Symptom.SOBREVIRAJE_ENTRADA to Triple(
            "Likely oversteer on entry: the rear lets go as you turn in or " +
                "release the brake. The balance is fixed in the game; on the " +
                "base, a little more damping and less friction let you " +
                "counter-steer quickly without the wheel running away.",
            SOLO_TEXTO_EN + "brake more in a straight line and release the " +
                "brake more gently; in the setup, brake bias one point " +
                "forwards or a softer rear anti-roll bar.",
            "Oversteer on entry: the rear lets go as you turn in. Damping " +
                "plus 5 and friction minus 5 so you can catch it quickly. " +
                "Say “apply it” and I'll do it.",
        ),
        Symptom.SOBREVIRAJE_MEDIO to Triple(
            "Likely oversteer mid-corner, already loaded: the rear can't " +
                "hold the load. That's car balance, not the base; the base " +
                "adjustment only gives you a calmer wheel to hold it with.",
            SOLO_TEXTO_EN + "in the setup, a softer rear anti-roll bar or " +
                "a stiffer front one, and check rear pressures; one point " +
                "more rear wing if it's a fast corner.",
            "Oversteer mid-corner, loaded up. Damping plus 5 and equalizer " +
                "band 3 plus 5. Say “apply it” and I'll do it.",
        ),
        Symptom.SOBREVIRAJE_SALIDA to Triple(
            "Likely oversteer on exit: at the end of the corner, as you get " +
                "back on the throttle, the rear steps out. The base can't " +
                "create traction; more damping and less friction help you " +
                "catch it without overdoing the counter-steer.",
            SOLO_TEXTO_EN + "open the throttle later and more progressively; " +
                "in the setup, a differential with less locking under " +
                "acceleration (power) or one point more traction control.",
            "Oversteer on exit: it steps out at the end of the corner. " +
                "Damping plus 5 and friction minus 5. Say “apply it” and " +
                "I'll do it.",
        ),
        Symptom.SOBREVIRAJE to Triple(
            "Likely oversteer, but with no clear phase: entry isn't the " +
                "same as exit and the in-game fix changes. For now, a touch " +
                "of damping to calm the wheel; tell me whether it steps out " +
                "on entry, mid-corner or on exit and I'll refine it.",
            SOLO_TEXTO_EN + "tell me the phase before touching the setup: " +
                "entry is usually braking/bias, mid-corner bars/pressures " +
                "and exit differential/traction.",
            "The rear steps out, but is it on entry, mid-corner or on " +
                "exit? For now I'll raise damping by 5. Say “apply it” and " +
                "I'll do it.",
        ),
        Symptom.SUBVIRAJE_ENTRADA to Triple(
            "Likely understeer on entry: as you brake and turn, the front " +
                "won't bite and the car goes straight on. It's usually " +
                "braking too hard or bias too far forwards. On the base, " +
                "less friction and damping leave the wheel freer to point " +
                "the car and feel when the front grips.",
            SOLO_TEXTO_EN + "brake earlier and release the brake as you " +
                "turn in (gentle trail braking); in the setup, brake bias " +
                "one point rearwards or a softer front anti-roll bar.",
            "Understeer on entry: it won't turn under braking. Friction " +
                "minus 5 and damping minus 5. Say “apply it” and I'll do it.",
        ),
        Symptom.SUBVIRAJE_MEDIO to Triple(
            "Likely understeer mid-corner: already loaded, the front pushes " +
                "wide. That's car balance; on the base I'll take friction " +
                "out and raise detail a little so you feel the front axle's " +
                "limit before going past it.",
            SOLO_TEXTO_EN + "in the setup, a softer front anti-roll bar or " +
                "a stiffer rear one, check front pressures and, in fast " +
                "corners, one point more front wing.",
            "Understeer mid-corner: it pushes wide at the front. Friction " +
                "minus 5 and equalizer band 2 plus 5. Say “apply it” and " +
                "I'll do it.",
        ),
        Symptom.SUBVIRAJE_SALIDA to Triple(
            "Likely understeer on exit: as you get on the throttle the " +
                "front opens up and won't close the corner. It's usually " +
                "the differential locking too much under acceleration. The " +
                "base can only make the wheel lighter to follow the exit.",
            SOLO_TEXTO_EN + "in the setup, a differential with less locking " +
                "under acceleration (power); wait until the wheel is " +
                "straighter before using full throttle.",
            "Understeer on exit: under throttle the front opens up. " +
                "Friction minus 5 and damping minus 5. Say “apply it” and " +
                "I'll do it.",
        ),
        Symptom.SUBVIRAJE to Triple(
            "Likely understeer, but with no clear phase: the in-game fix " +
                "changes depending on entry, mid-corner or exit. For now " +
                "I'll take a little friction out; tell me when it pushes " +
                "wide and I'll refine it.",
            SOLO_TEXTO_EN + "tell me the phase before touching the setup: " +
                "entry is usually braking/bias, mid-corner bars/pressures " +
                "and exit the differential.",
            "It pushes wide at the front, but is it on entry, mid-corner " +
                "or on exit? For now, friction minus 5. Say “apply it” and " +
                "I'll do it.",
        ),
        Symptom.VOLANTE_VAGO to Triple(
            "Vague wheel, especially in the centre: there's no weight or " +
                "information around the middle. A little more friction and " +
                "natural inertia give it body without raising brute force.",
            SOLO_TEXTO_EN + "check the game steering angle matches the " +
                "profile's (900 in ACC) and the minimum force: one point " +
                "more minimum force if the centre is dead.",
            "Vague wheel in the centre. Friction plus 5 and natural " +
                "inertia plus 20 to give it body. Shall I apply it?",
        ),
        Symptom.SIN_DETALLE to Triple(
            "Missing detail: the wheel feels flat and doesn't tell you " +
                "about grip or the surface. Raising a mid-high equalizer " +
                "band and taking friction out uncovers the information " +
                "without raising total force (which could saturate).",
            SOLO_TEXTO_EN + "raise road/slip effects a little if they're " +
                "at zero and check the gain isn't so low it crushes the " +
                "fine detail.",
            "No detail: flat wheel. Equalizer band 4 plus 10 and friction " +
                "minus 5. Shall I apply it?",
        ),
        Symptom.VOLANTE_PESADO to Triple(
            "Wheel too heavy: you're fighting the force instead of " +
                "listening to it, and that tires you out and hides detail. " +
                "I'll lower the base force and a little friction; if it " +
                "still saturates, the next step is the game gain.",
            SOLO_TEXTO_EN + "if it's still heavy, lower the game gain by " +
                "5 points instead of lowering the base further.",
            "Heavy wheel. Base force minus 5 and friction minus 5. " +
                "Shall I apply it?",
        ),
        Symptom.VOLANTE_LIGERO to Triple(
            "Wheel too light: there's no weight to rest your hands on or " +
                "read the front axle with. I'll raise the force and friction " +
                "a little; a short step so we don't overshoot into saturation.",
            SOLO_TEXTO_EN + "if it's still light, raise the game gain by " +
                "5 points; watch that saturation doesn't appear in fast corners.",
            "Light wheel. Base force plus 5 and friction plus 5. " +
                "Shall I apply it?",
        ),
    )

    /** Etiquetas en español de los ids que el copiloto puede proponer. */
    val DELTA_LABELS_ES: Map<String, String> = mapOf(
        "gameFfbPercent" to "fuerza FFB",
        "damperPercent" to "amortiguación",
        "frictionPercent" to "fricción",
        "naturalInertia" to "inercia natural",
        "maxSteeringSpeed" to "velocidad máxima de giro",
        "eqBand1" to "ecualizador banda 1",
        "eqBand2" to "ecualizador banda 2",
        "eqBand3" to "ecualizador banda 3",
        "eqBand4" to "ecualizador banda 4",
        "eqBand5" to "ecualizador banda 5",
        "eqBand6" to "ecualizador banda 6",
    )

    // ------------------------------------------------------------------
    // Internos
    // ------------------------------------------------------------------

    private enum class Phase { ENTRADA, MEDIO, SALIDA }

    /** Construye el consejo acotando deltas y decidiendo confirmación. */
    private fun advice(
        symptom: Symptom,
        diagnosis: String,
        gameSetupHint: String,
        deltas: Map<String, Int>,
        spoken: String,
    ): SymptomAdvice {
        val bounded = deltas
            .filterKeys { it in ALLOWED_DELTA_IDS }
            .mapValues { (id, delta) ->
                val cap = if (id == "naturalInertia") MAX_ABS_INERTIA_DELTA
                else MAX_ABS_DELTA
                delta.coerceIn(-cap, cap)
            }
            .filterValues { it != 0 }
        val relevant = bounded.any { (id, delta) ->
            val cap = if (id == "naturalInertia") MAX_ABS_INERTIA_DELTA
            else MAX_ABS_DELTA
            id == "gameFfbPercent" || abs(delta) >= cap
        } || bounded.size >= 3
        return SymptomAdvice(
            symptom = symptom,
            diagnosis = diagnosis,
            gameSetupHint = gameSetupHint,
            baseDeltas = bounded,
            needsConfirmation = relevant,
            spokenSummary = spoken,
        )
    }

    private fun phaseOf(t: String): Phase? = when {
        // Salida antes que entrada: «al final»/«al acelerar» son salida
        // aunque la frase mencione también la curva en general.
        hasAny(t, "a la salida", "al salir", "saliendo", "al acelerar",
            "acelerando", "dando gas", "al dar gas", "al final", "final de",
            "finales de", "en la salida") -> Phase.SALIDA
        hasAny(t, "en mitad", "mitad de", "en el medio", "medio de la curva",
            "apoyado", "apoyada", "en pleno apoyo", "centro de la curva") -> Phase.MEDIO
        hasAny(t, "a la entrada", "al entrar", "entrando", "al frenar",
            "frenando", "en frenada", "la frenada", "al girar", "al principio",
            "inicio de la curva", "en la entrada") -> Phase.ENTRADA
        else -> null
    }

    private fun isOversteer(t: String): Boolean = hasAny(
        t, "sobrevira", "sobrevirador", "se me va de atras", "se va de atras",
        "se me va la cola", "se va de cola", "se me va el culo", "se va de culo",
        "derrapa", "derrapando", "trompo", "se cruza", "se me cruza",
        "gira demasiado", "se me va", "se va solo de atras",
    )

    private fun isUndersteer(t: String): Boolean = hasAny(
        t, "subvira", "subvirador", "no me gira", "no gira", "no entra en la curva",
        "no entra", "se va de morro", "se me va de morro", "empuja de morro",
        "empuja hacia fuera", "sigue recto", "se sigue recto", "no quiere girar",
        "le cuesta girar al coche",
    )

    /** Palabras que delatan síntoma aunque también haya feedback. */
    private fun hasSymptomWords(t: String): Boolean =
        isOversteer(t) || isUndersteer(t) || hasAny(
            t, "patina", "bache", "rebota", "clipping", "latigazo", "pesado", "nervioso",
            "ligero", "vago", "sin detalle", "saturad",
        )

    /** Minúsculas, sin acentos ni puntuación, espacios simples. */
    private fun normalize(text: String): String {
        val noAccents = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return noAccents
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun hasAny(t: String, vararg needles: String): Boolean =
        needles.any { t.contains(it) }
}
