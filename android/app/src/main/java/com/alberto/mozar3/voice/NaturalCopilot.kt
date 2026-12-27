package com.alberto.mozar3.voice

import java.text.Normalizer

/**
 * Copiloto inteligente natural (B10): comprensión local amplia en
 * español sobre [SymptomCopilot], sin red ni modelo externo.
 *
 * Alberto habla como habla: puede contar una receta de cocina y en
 * medio preguntar cómo girar más, girar menos o que no derrape
 * tanto. Esta capa:
 *  1. segmenta el habla larga y se queda con los tramos de
 *     conducción, ignorando el ruido irrelevante (la receta);
 *  2. traduce sinónimos coloquiales y objetivos («quiero girar
 *     más», «que no derrape tanto», «culea») a síntomas, respetando
 *     negaciones («no es que no gire, es que se va de atrás»);
 *  3. extrae también el feedback («esto va peor que antes») aunque
 *     venga dentro de una frase larga;
 *  4. convierte el consejo en un plan de prueba paso a paso, UN
 *     cambio cada vez, con qué hacer si funciona y si no;
 *  5. consulta la memoria del coche: si un ajuste ya no funcionó
 *     (o quedó igual, o fue a peor) para ese síntoma, lo veta, lo
 *     explica («no me parece buena idea porque ya no funcionó») y
 *     propone la siguiente alternativa segura.
 *
 * Seguridad intacta: los deltas salen de [SymptomCopilot] y de la
 * tabla de alternativas de aquí, siempre dentro de
 * [SymptomCopilot.ALLOWED_DELTA_IDS] y sus topes; el plan pide
 * confirmación antes de aplicar y la aplicación real sigue siendo
 * SafeApply con verificación por lectura. Esto solo entiende y
 * propone; nunca escribe en el R3.
 */

/** Una prueba pasada guardada en la memoria del coche. */
data class PastTrial(
    /** Nombre del enum [Symptom] que motivó la prueba. */
    val symptom: String?,
    /** Deltas realmente aplicados (id SafeApply -> delta UI). */
    val deltas: Map<String, Int>,
    val feedback: SymptomFeedback?,
    val undone: Boolean = false,
)

/** Un paso del plan: un solo cambio, con su criterio de éxito. */
data class TrialStep(
    val delta: Map<String, Int>,
    val instruction: String,
)

/** Plan de prueba con vetos de memoria ya aplicados. */
data class TrialPlan(
    /** Pasos en orden; se propone solo el primero cada vez. */
    val steps: List<TrialStep>,
    /** Ajustes vetados por la memoria, con su explicación. */
    val vetoed: List<String>,
    /** Texto del plan para pantalla. */
    val explanation: String,
)

/** Resultado de entender una frase larga y natural. */
data class NaturalUnderstanding(
    /** Consejo listo para confirmar/aplicar (un solo delta), o null. */
    val advice: SymptomAdvice?,
    /** Feedback detectado en la misma frase, si lo hay. */
    val feedback: SymptomFeedback?,
    /** Tramos de conducción extraídos (sin el ruido). */
    val drivingSegments: List<String>,
    /** Otros síntomas oídos, para tratarlos después, de uno en uno. */
    val secondarySymptoms: List<Symptom>,
    val plan: TrialPlan?,
)

object NaturalCopilot {

    /**
     * Entiende [text] (corto o larguísimo, con ruido) teniendo en
     * cuenta las pruebas pasadas [history] del coche activo.
     * Devuelve null si no hay ni síntoma ni feedback de conducción:
     * una receta sola no es un comando.
     */
    fun understand(
        text: String,
        history: List<PastTrial> = emptyList(),
        language: VoiceLanguage = VoiceLanguage.ES,
    ): NaturalUnderstanding? {
        // Inglés: la comprensión corre sobre la forma canónica ES (misma
        // seguridad), pero todo texto que sale se compone en inglés
        // completo más abajo; nada de traducir párrafos palabra a palabra.
        val input = if (language == VoiceLanguage.EN) EnglishVoice.toSpanish(text) else text
        return understandCanonical(input, history, language)
    }

    private fun understandCanonical(
        text: String,
        history: List<PastTrial>,
        language: VoiceLanguage,
    ): NaturalUnderstanding? {
        val en = language == VoiceLanguage.EN
        val segments = segment(text)
        if (segments.isEmpty()) return null

        var feedback: SymptomFeedback? = null
        val driving = mutableListOf<String>()
        for (segment in segments) {
            val fb = feedbackOf(segment)
            if (fb != null && feedback == null) {
                feedback = fb
                // Un tramo puede traer feedback Y síntoma nuevo
                // («funcionó, pero ahora se va de atrás»): el resto
                // del tramo sigue contando como conducción.
                val resto = stripFeedbackWords(segment)
                if (isDriving(resto)) driving += resto
                continue
            }
            if (isDriving(segment)) driving += segment
        }
        if (driving.isEmpty() && feedback == null) return null
        if (driving.isEmpty()) {
            return NaturalUnderstanding(null, feedback, emptyList(), emptyList(), null)
        }

        // Síntomas por tramo, sin duplicar; el principal es el más
        // específico (con fase) y, a igualdad, el último mencionado:
        // en habla natural lo último suele ser la petición real.
        val advices = driving.mapNotNull { SymptomCopilot.analyze(rewrite(it)) }
            .distinctBy { it.symptom }
        if (advices.isEmpty()) {
            return if (feedback != null) {
                NaturalUnderstanding(null, feedback, driving, emptyList(), null)
            } else {
                null
            }
        }
        val primaryEs = advices.maxWithOrNull(
            compareBy<SymptomAdvice> { specificity(it.symptom) }
                .thenBy { advices.indexOf(it) }
        ) ?: advices.last()
        val secondary = advices.filter { it.symptom != primaryEs.symptom }
            .map { it.symptom }
        // Textos del consejo ya en el idioma de salida (EN completo).
        val primary = if (en) SymptomCopilot.englishAdvice(primaryEs) else primaryEs

        val plan = planFor(primary, history, language)
        val firstDelta = plan.steps.firstOrNull()?.delta ?: emptyMap()
        val cause = primary.diagnosis.substringBefore(". ") + "."
        val spoken = buildString {
            plan.vetoed.firstOrNull()?.let { append(it).append(' ') }
            if (firstDelta.isEmpty()) {
                if (en) {
                    append("For this symptom we've already tried the sensible ")
                    append("base adjustments and I don't want to repeat what ")
                    append("didn't work. That leaves the in-game part, which ")
                    append("I've put on screen for you.")
                } else {
                    append("Para este síntoma ya probamos lo prudente en la base ")
                    append("y no quiero repetir lo que no funcionó. ")
                    append("Queda la parte del juego, que te la dejo en pantalla.")
                }
            } else if (en) {
                append(cause).append(' ')
                append("Test 1, a single change: ")
                append(SymptomCopilot.describeDeltas(firstDelta, language)).append(". ")
                append("Do two or three laps through the same corner and tell me ")
                append("“worked”, “same” or “worse”. Shall I apply it?")
            } else {
                append(cause).append(' ')
                append("Prueba 1, un solo cambio: ")
                append(SymptomCopilot.describeDeltas(firstDelta)).append(". ")
                append("Da dos o tres vueltas a la misma curva y dime ")
                append("«funcionó», «igual» o «peor». ¿Lo aplico?")
            }
        }
        val advice = primary.copy(
            diagnosis = primary.diagnosis +
                (if (secondary.isNotEmpty()) {
                    if (en) {
                        "\nI also heard another symptom; we'll deal with it " +
                            "afterwards, one change at a time so we know what works."
                    } else {
                        "\nTambién he oído otro síntoma; lo tratamos después, " +
                            "un cambio cada vez para saber qué funciona."
                    }
                } else {
                    ""
                }) +
                "\n" + plan.explanation,
            baseDeltas = firstDelta,
            needsConfirmation = firstDelta.isNotEmpty(),
            spokenSummary = spoken,
        )
        return NaturalUnderstanding(advice, feedback, driving, secondary, plan)
    }

    /**
     * Plan de prueba para un consejo: pasos de un solo delta, en el
     * orden del consejo y luego alternativas seguras, vetando lo
     * que la memoria del coche ya marcó como fallido/igual/peor
     * para este síntoma (o su familia: sobreviraje/subviraje).
     * Si la última vez ese mismo ajuste funcionó, el veto se levanta.
     */
    fun planFor(advice: SymptomAdvice, history: List<PastTrial>, language: VoiceLanguage = VoiceLanguage.ES): TrialPlan {
        val en = language == VoiceLanguage.EN
        val candidates = mutableListOf<Map<String, Int>>()
        for ((id, delta) in advice.baseDeltas) candidates += mapOf(id to delta)
        for (alt in ALTERNATIVES[advice.symptom].orEmpty()) {
            if (candidates.none { it.keys == alt.keys }) candidates += alt
        }

        val vetoed = mutableListOf<String>()
        val steps = mutableListOf<TrialStep>()
        for (candidate in candidates) {
            val (id, delta) = candidate.entries.first()
            val verdict = lastVerdict(advice.symptom, id, delta, history)
            if (verdict != null && verdict != SymptomFeedback.FUNCIONO) {
                vetoed += if (en) {
                    "I don't think repeating " +
                        "${SymptomCopilot.describeDeltas(candidate, language)} is a good idea because it already " +
                        when (verdict) {
                            SymptomFeedback.PEOR -> "made it worse"
                            SymptomFeedback.IGUAL -> "made no difference"
                            else -> "didn't work"
                        } +
                        " on this car for this symptom."
                } else {
                    "No me parece buena idea repetir " +
                        "${SymptomCopilot.describeDeltas(candidate)} porque ya " +
                        when (verdict) {
                            SymptomFeedback.PEOR -> "fue a peor"
                            SymptomFeedback.IGUAL -> "quedó igual"
                            else -> "no funcionó"
                        } +
                        " en este coche para este síntoma."
                }
            } else {
                steps += TrialStep(
                    delta = candidate,
                    instruction = if (en) {
                        "Apply only " +
                            SymptomCopilot.describeDeltas(candidate, language) +
                            ", do two or three laps through the same corner and tell me " +
                            "“worked”, “same” or “worse”."
                    } else {
                        "Aplica solo " +
                            SymptomCopilot.describeDeltas(candidate) +
                            ", da dos o tres vueltas a la misma curva y dime " +
                            "«funcionó», «igual» o «peor»."
                    },
                )
            }
        }

        val explanation = buildString {
            append(if (en) "Test plan, one change at a time:"
                   else "Plan de prueba, un cambio cada vez:")
            if (steps.isEmpty()) {
                append(if (en) {
                    "\n- No new base steps: the sensible options have already " +
                        "been tried on this car. It's the in-game part, or undo."
                } else {
                    "\n- Sin pasos nuevos en la base: lo prudente ya se " +
                        "probó en este coche. Toca la parte del juego o deshacer."
                })
            } else {
                steps.forEachIndexed { i, step ->
                    append("\n${i + 1}. ${step.instruction}")
                    if (i == 0) {
                        append(if (en) {
                            " If it works, we keep it; if not, we undo it and " +
                                "move to the next step without repeating this one."
                        } else {
                            " Si funciona, lo guardamos; si no, lo " +
                                "deshacemos y pasamos al siguiente paso sin " +
                                "repetir este."
                        })
                    }
                }
            }
            vetoed.forEach {
                append(if (en) "\n- Vetoed by your memory: $it"
                       else "\n- Vetado por tu memoria: $it")
            }
        }
        return TrialPlan(steps, vetoed, explanation)
    }

    /**
     * Tramos de conducción de una frase larga, ya normalizados.
     * Útil también para rescatar un comando de parámetro enterrado
     * entre ruido («…y pon la fuerza al setenta, que la tortilla…»).
     */
    fun drivingSegments(text: String): List<String> =
        segment(text).filter { isDriving(it) || isParameterCommand(it) }

    // ------------------------------------------------------------------
    // Segmentación y relevancia
    // ------------------------------------------------------------------

    /** Minúsculas sin acentos y troceado por muletillas/puntuación. */
    private fun segment(text: String): List<String> {
        val t = normalize(text)
        if (t.isBlank()) return emptyList()
        return t.split(Regex(
            "\\b(?:oye|mira|escucha|por cierto|una cosa|ah|bueno|entonces|" +
                "y luego|luego|pero|ademas|tambien|en fin|total que|" +
                "resulta que|y otra cosa|otra cosa|a ver)\\b"
        )).map { it.trim() }.filter { it.length >= 3 }
    }

    private fun normalize(text: String): String {
        val noAccents = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return noAccents
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /** Palabras que delatan que un tramo habla de conducir. */
    private val DRIVING_WORDS = listOf(
        "curva", "derrap", "gira", "girar", "volante", "coche", "fren",
        "aceler", "gas", "traccion", "patina", "morro", "cola", "culo",
        "atras", "subvira", "sobrevira", "culea", "coletea", "bache",
        "piano", "bordillo", "latigazo", "clipping", "saturad", "vago",
        "nervioso", "agarre", "recto", "trompo", "contravolante",
        "amortiguacion", "friccion", "inercia", "fuerza", "ffb",
    )

    private fun isDriving(segment: String): Boolean {
        val rewritten = rewrite(segment)
        return DRIVING_WORDS.any { rewritten.contains(it) } &&
            SymptomCopilot.analyze(rewritten) != null
    }

    private fun isParameterCommand(segment: String): Boolean =
        listOf(
            "fuerza", "par maximo", "amortiguacion", "friccion", "inercia",
            "angulo", "ecualizador", "velocidad maxima", "mas duro",
            "mas blando", "deshaz", "deshacer",
        ).any { segment.contains(it) }

    /**
     * Feedback dentro de un tramo, solo si el contexto es de la
     * prueba («esto va peor», «el ajuste funcionó»): «la tortilla va
     * mejor con sal» no es feedback del copiloto.
     */
    private fun feedbackOf(segment: String): SymptomFeedback? {
        val fb = SymptomCopilot.parseFeedback(segment) ?: return null
        val trialContext = listOf(
            "ajuste", "esto", "ahora", "antes", "coche", "volante",
            "curva", "funciono", "funcionado", "igual", "peor", "mejor asi",
        ).any { segment.contains(it) }
        val cooking = listOf(
            "tortilla", "receta", "sarten", "cebolla", "huevo", "sal",
            "aceite", "patata", "cocina", "horno", "salsa",
        ).any { segment.contains(it) }
        val strongTrial = listOf(
            "funciono", "funcionado", "peor que antes", "va peor",
            "sigue igual", "ajuste",
        ).any { segment.contains(it) }
        return if (trialContext && (strongTrial || !cooking)) fb else null
    }

    private fun stripFeedbackWords(segment: String): String = segment
        .replace(
            Regex(
                "\\b(funciono|ha funcionado|no funciono|no ha funcionado|" +
                    "sigue igual|igual que antes|peor que antes|mucho mejor|" +
                    "va mejor|va peor|ha empeorado|empeoro)\\b"
            ),
            " ",
        )
        .replace(Regex("\\s+"), " ")
        .trim()

    // ------------------------------------------------------------------
    // Sinónimos coloquiales, objetivos y negaciones
    // ------------------------------------------------------------------

    /**
     * Reescribe un tramo coloquial a la forma que [SymptomCopilot]
     * entiende, conservando las palabras de fase (entrada/medio/
     * salida) que ya trajera el tramo.
     */
    private fun rewrite(segment: String): String {
        var t = " $segment "

        // Negación con corrección: «no es que no gire, es que se va
        // de atrás» -> manda lo segundo.
        val correccion = Regex("no es que .*? es que ").find(t)
        if (correccion != null) {
            t = " " + t.substring(correccion.range.last + 1)
        }

        // Objetivos en positivo/negativo (antes de soltar negaciones).
        t = t.replace(
            Regex(
                "(que no derrape tanto|no derrape tanto|derrape menos|" +
                    "no quiero que derrape|sin que derrape|que no se vaya de atras|" +
                    "no se vaya de cola|que no se me vaya|no quiero que se vaya)"
            ),
            "se me va de atras derrapa",
        )
        t = t.replace(
            Regex(
                "(quiero girar mas|que gire mas|girar mas|gire mas|" +
                    "que entre mejor|que cierre mejor|no cierra la curva|" +
                    "se abre de morro|se me abre|no agarra de delante|" +
                    "patina de delante|no obedece)"
            ),
            "no me gira empuja de morro",
        )
        t = t.replace(
            Regex(
                "(quiero girar menos|que gire menos|girar menos|gire menos|" +
                    "demasiado nervioso|muy nervioso|nervioso de direccion)"
            ),
            "gira demasiado nervioso",
        )
        // Coloquial de sobreviraje.
        t = t.replace(
            Regex(
                "(culea|coletea|se pone de lado|se escapa de atras|" +
                    "se va de culo|se me va el culo|no agarra de atras|" +
                    "patina de atras|se cruza de atras)"
            ),
            "se me va de atras",
        )
        // Coloquial de subviraje.
        t = t.replace(
            Regex("(se va recto|se sigue recto|no quiere entrar|no entra ni)"),
            "no me gira sigue recto",
        )

        // Negación simple de un síntoma seguida de otro: «no derrapa,
        // empuja de morro» -> fuera el primer síntoma negado.
        t = t.replace(
            Regex(" no (me )?(derrapa|patina|empuja|se va) [^ ]*( [^ ]+){0,3}? (?=empuja|no me gira|se me va)"),
            " ",
        )
        return t.replace(Regex("\\s+"), " ").trim()
    }

    private fun specificity(symptom: Symptom): Int = when (symptom) {
        Symptom.SOBREVIRAJE_ENTRADA, Symptom.SOBREVIRAJE_MEDIO,
        Symptom.SOBREVIRAJE_SALIDA, Symptom.SUBVIRAJE_ENTRADA,
        Symptom.SUBVIRAJE_MEDIO, Symptom.SUBVIRAJE_SALIDA,
        Symptom.TRACCION_SALIDA -> 2
        Symptom.SOBREVIRAJE, Symptom.SUBVIRAJE -> 0
        else -> 1
    }

    /**
     * Último veredicto de la memoria para ese ajuste y síntoma (o su
     * familia sobreviraje/subviraje), mismo parámetro y mismo signo.
     * Null si nunca se probó o no tuvo feedback.
     */
    private fun lastVerdict(
        symptom: Symptom,
        id: String,
        delta: Int,
        history: List<PastTrial>,
    ): SymptomFeedback? {
        var verdict: SymptomFeedback? = null
        for (trial in history) {
            if (trial.undone || trial.feedback == null) continue
            val trialSymptom = trial.symptom ?: continue
            if (!sameFamily(symptom.name, trialSymptom)) continue
            val past = trial.deltas[id] ?: continue
            if ((past > 0) == (delta > 0)) verdict = trial.feedback
        }
        return verdict
    }

    private fun sameFamily(a: String, b: String): Boolean =
        a == b ||
            (a.startsWith("SOBREVIRAJE") && b.startsWith("SOBREVIRAJE")) ||
            (a.startsWith("SUBVIRAJE") && b.startsWith("SUBVIRAJE"))

    /**
     * Alternativas seguras cuando el paso principal está vetado o
     * no basta. Un parámetro cada una, dentro de los topes del
     * copiloto; nunca ángulo, par, muelle, protección ni inversión.
     */
    private val ALTERNATIVES: Map<Symptom, List<Map<String, Int>>> = mapOf(
        Symptom.SOBREVIRAJE_ENTRADA to listOf(
            mapOf("eqBand3" to 5), mapOf("naturalInertia" to 20),
        ),
        Symptom.SOBREVIRAJE_MEDIO to listOf(
            mapOf("frictionPercent" to -5), mapOf("naturalInertia" to 20),
        ),
        Symptom.SOBREVIRAJE_SALIDA to listOf(
            mapOf("eqBand4" to 5), mapOf("naturalInertia" to 20),
        ),
        Symptom.SOBREVIRAJE to listOf(
            mapOf("frictionPercent" to -5), mapOf("eqBand3" to 5),
        ),
        Symptom.SUBVIRAJE_ENTRADA to listOf(
            mapOf("eqBand2" to 5), mapOf("naturalInertia" to -20),
        ),
        Symptom.SUBVIRAJE_MEDIO to listOf(
            mapOf("damperPercent" to -5), mapOf("naturalInertia" to -20),
        ),
        Symptom.SUBVIRAJE_SALIDA to listOf(
            mapOf("eqBand2" to 5), mapOf("naturalInertia" to -20),
        ),
        Symptom.SUBVIRAJE to listOf(
            mapOf("damperPercent" to -5), mapOf("eqBand2" to 5),
        ),
        Symptom.TRACCION_SALIDA to listOf(
            mapOf("frictionPercent" to -5), mapOf("eqBand3" to 5),
        ),
        Symptom.BACHES_REBOTES to listOf(
            mapOf("eqBand5" to -5), mapOf("naturalInertia" to 20),
        ),
        Symptom.VOLANTE_PESADO to listOf(
            mapOf("damperPercent" to -5), mapOf("eqBand1" to -5),
        ),
        Symptom.VOLANTE_LIGERO to listOf(
            mapOf("damperPercent" to 5), mapOf("naturalInertia" to 20),
        ),
        Symptom.VOLANTE_VAGO to listOf(
            mapOf("eqBand2" to 5), mapOf("damperPercent" to 5),
        ),
        Symptom.SIN_DETALLE to listOf(
            mapOf("eqBand5" to 5), mapOf("damperPercent" to -5),
        ),
        Symptom.CLIPPING to listOf(
            mapOf("eqBand2" to -5), mapOf("damperPercent" to 5),
        ),
        Symptom.LATIGAZOS to listOf(
            mapOf("frictionPercent" to 5), mapOf("naturalInertia" to 20),
        ),
        Symptom.GIRO_EXCESIVO to listOf(
            mapOf("frictionPercent" to 5), mapOf("naturalInertia" to 20),
        ),
    )

}
