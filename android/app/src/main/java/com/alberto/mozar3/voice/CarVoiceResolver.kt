package com.alberto.mozar3.voice

import java.text.Normalizer

/**
 * Resolución por voz de coches de Assetto Corsa (AC) y Assetto Corsa
 * Competizione (ACC). Principio rector: **nunca adivinar**. Ante ambigüedad
 * se pregunta con un máximo de 4 opciones; el contexto de juego solo
 * desempata alias cortos y nunca pisa un nombre exacto del otro juego.
 *
 * Reglas P0 de `wave3-alias-validacion.md` implementadas aquí:
 *  1. Caso McLaren 570S: «McLaren cinco setenta ese» es canónico del 570S de
 *     AC y a la vez alternativa/corto seguro del 570S GT4 de ACC. Nunca se
 *     carga el de ACC en silencio: sin contexto AC explícito se pregunta.
 *  2. Precedencia: una coincidencia exacta con un alias ambiguo pregunta
 *     ANTES de aceptar el canónico/corto seguro de otro coche (21 casos
 *     canónico = ambiguo, p. ej. «Ferrari F cuarenta» frente al Stage 3).
 *     Una alternativa compartida por más de un coche nunca carga en silencio.
 *  3. El prompt de desambiguación se genera por grupo de candidatos, no por
 *     fila, así el mismo alias corto siempre produce la misma pregunta.
 *
 * B7-4 (copiloto): muletillas («oye, porfa, venga…»), correcciones
 * («no, mejor el Porsche…», «perdón, el otro» solo con anterior conocido)
 * y juego dicho en la frase («ponme el Ferrari de Competizione»,
 * «estoy en Competizione, ponme el Ferrari…»). El juego explícito filtra
 * candidatos pero nunca adivina el modelo: si quedan varios Ferraris de
 * Competizione, se pregunta solo entre esos. El caso P0 McLaren 570S no
 * se afloja ni con juego explícito ACC: sigue preguntando.
 */
enum class CarGame { AC, ACC }

/** Una fila del catálogo de alias (wave2-alias-v2.csv). */
data class CarVoiceEntry(
    val id: String,
    val game: CarGame,
    val canonicalAliasEs: String,
    val alternativeAliasesEs: List<String> = emptyList(),
    val shortSafeAliasEs: String? = null,
    val ambiguousAliasesEs: List<String> = emptyList(),
    val asrVariantsEs: List<String> = emptyList(),
    val spokenConfirmationEs: String,
    val seedFavorite: Boolean = false,
)

sealed interface CarVoiceResult {
    /** Coche identificado sin ambigüedad. [viaGameContext] si desempató el contexto. */
    data class Resolved(
        val entry: CarVoiceEntry,
        val viaGameContext: Boolean = false,
        val viaFavorite: Boolean = false,
    ) : CarVoiceResult

    /**
     * Hay que preguntar. [options] lleva como máximo 4 coches;
     * [totalCandidates] puede ser mayor (prompt escalonado: clase/año/sufijo).
     */
    data class NeedsDisambiguation(
        val options: List<CarVoiceEntry>,
        val promptEs: String,
        val totalCandidates: Int,
    ) : CarVoiceResult

    /** No se ha reconocido ningún coche; pedir marca y modelo. */
    data class NotFound(val promptEs: String) : CarVoiceResult
}

object CarVoiceResolver {

    private const val MAX_OPTIONS = 4
    private const val MIN_SCORE = 40
    private const val MARGIN = 20

    /** Forma hablada colisionada del caso P0-1, ya normalizada. */
    private const val MCLAREN_570S_FORM = "mclaren cinco setenta ese"

    /**
     * Sufijos distintivos que nunca se descartan: si el usuario los dice,
     * solo son elegibles coches que los llevan; si el coche los lleva y el
     * usuario no los dice, penaliza (no se asume la versión base).
     */
    private val DISTINCTIVE_SUFFIXES = listOf(
        "evo dos", "evo", "cup", "drift", "step", "stage", "clubsport",
        "gt dos", "gt tres", "gt cuatro", "performante", "super trofeo",
        "challenge", "rs", "r",
    )

    private val LOAD_VERBS = listOf(
        "quiero correr con el", "quiero correr con la", "quiero correr con",
        "voy a correr con el", "voy a correr con la", "voy a correr con",
        "correr con el", "correr con la", "correr con",
        "corre con el", "corre con la", "corre con",
        "vamos con el", "vamos con la", "vamos con",
        "cambiamos al", "cambiamos a la", "cambiamos a",
        "cambia al", "cambia a la", "cambia a",
        "pasame al", "pasame a la", "pasame a",
        "me pones el", "me pones la", "me pones",
        "cargame el", "cargame la", "cargame",
        "carga el", "carga la", "carga", "pon el", "pon la", "ponme el",
        "ponme la", "ponme", "quiero el", "quiero la", "quiero", "elige el",
        "elige la", "elige", "selecciona el", "selecciona la", "selecciona",
        "dame el", "dame la", "dame",
    )

    fun resolve(
        rawInput: String,
        catalog: List<CarVoiceEntry>,
        gameContext: CarGame? = null,
        language: VoiceLanguage = VoiceLanguage.ES,
    ): CarVoiceResult {
        if (language == VoiceLanguage.EN) {
            return resolve(EnglishVoice.toSpanish(rawInput), catalog, gameContext)
        }
        val corregido = applyCorrection(stripFillers(normalize(rawInput)))
            ?: return CarVoiceResult.NotFound(
                "¿Mejor cuál? Dime la marca y el modelo completo."
            )
        val (sinJuego, juegoExplicito, conflictoJuego) =
            extractExplicitGame(corregido)
        if (conflictoJuego) {
            return CarVoiceResult.NotFound(
                "¿De Assetto Corsa o de Competizione? Dime solo un juego y el coche."
            )
        }
        val input = stripLoadVerb(sinJuego)
        if (input.isBlank()) {
            return CarVoiceResult.NotFound(
                if (juegoExplicito != null) {
                    "¿Qué coche de ${nombreJuego(juegoExplicito)}? " +
                        "Dime la marca y el modelo completo."
                } else {
                    PROMPT_NOT_FOUND
                }
            )
        }
        // El juego dicho en la frase manda sobre el contexto de pantalla.
        val effectiveContext = juegoExplicito ?: gameContext

        // --- P0-1: McLaren 570S, antes que cualquier coincidencia exacta. ---
        if (input == MCLAREN_570S_FORM) {
            val owners = catalog.filter { entry ->
                exactForms(entry).any { it == input }
            }
            val ac = owners.firstOrNull { it.game == CarGame.AC }
            if (effectiveContext == CarGame.AC && ac != null) {
                return CarVoiceResult.Resolved(ac, viaGameContext = true)
            }
            // Sin contexto AC (incluido ACC explícito en la frase) se
            // pregunta: jamás cargar el 570S GT4 de ACC con la forma desnuda.
            return disambiguate(owners, effectiveContext)
        }

        // --- Coincidencias exactas y precedencia P0-2. ---
        val ambiguousOwners = catalog.filter { entry ->
            entry.ambiguousAliasesEs.any { normalize(it) == input }
        }
        val exactOwners = catalog.filter { entry -> exactForms(entry).any { it == input } }

        if (ambiguousOwners.isNotEmpty()) {
            // Alias ambiguo exacto: pregunta antes de aceptar canónico/corto.
            // El grupo se completa con los coches cuyo canónico contiene
            // todos los tokens dichos (base frente a Step/Drift/Stage),
            // aunque su fila no repita el alias ambiguo.
            val inputTokens = input.split(' ').toSet()
            val tokenSuperset = catalog.filter { entry ->
                normalize(entry.canonicalAliasEs).split(' ').toSet()
                    .containsAll(inputTokens)
            }
            val group = (ambiguousOwners + exactOwners + tokenSuperset)
                .distinctBy { it.id }
            if (juegoExplicito != null) {
                // Juego dicho en la frase: solo candidatos de ese juego.
                // Si queda uno y es el nombre exacto, el juego era la única
                // ambigüedad y queda resuelta; si quedan varios (p. ej.
                // 488 GT3 frente a Evo en ACC), se pregunta entre ellos.
                val filtered = group.filter { it.game == juegoExplicito }
                if (filtered.isEmpty()) return notFoundEnJuego(juegoExplicito)
                if (filtered.size == 1 && filtered.single() in exactOwners) {
                    return CarVoiceResult.Resolved(
                        filtered.single(), viaGameContext = group.size > 1
                    )
                }
                return disambiguate(filtered, effectiveContext)
            }
            if (group.size == 1) {
                // Solo una fila lo marca ambiguo: sigue sin adivinarse.
                return disambiguate(group, effectiveContext)
            }
            // El contexto solo resuelve si deja un único coche y la forma no
            // es canónica exacta de un coche del otro juego.
            contextWinner(group, input, effectiveContext)?.let { return it }
            return disambiguate(group, effectiveContext)
        }

        if (juegoExplicito != null && exactOwners.isNotEmpty()) {
            val filtered = exactOwners.filter { it.game == juegoExplicito }
            if (filtered.isEmpty()) return notFoundEnJuego(juegoExplicito)
            if (filtered.size == 1) {
                return CarVoiceResult.Resolved(
                    filtered.single(), viaGameContext = exactOwners.size > 1
                )
            }
            return disambiguate(filtered, effectiveContext)
        }
        if (exactOwners.size == 1) {
            return CarVoiceResult.Resolved(exactOwners.single())
        }
        if (exactOwners.size > 1) {
            // Canónico compartido AC/ACC o alternativa compartida: nunca en
            // silencio; el contexto explícito de juego sí puede desempatar.
            contextWinner(exactOwners, input, effectiveContext)?.let { return it }
            return disambiguate(exactOwners, effectiveContext)
        }

        // --- Puntuación por tokens (sin coincidencia exacta). ---
        // Con juego explícito, la puntuación solo mira ese juego: «el
        // Ferrari de Competizione» pregunta entre Ferraris de ACC, no
        // mezcla los de AC ni carga uno al azar.
        val catalogoPuntuacion = if (juegoExplicito != null) {
            catalog.filter { it.game == juegoExplicito }
        } else {
            catalog
        }
        if (catalogoPuntuacion.isEmpty()) return notFoundEnJuego(juegoExplicito!!)
        return resolveByScore(input, catalogoPuntuacion, effectiveContext)
    }

    private fun nombreJuego(game: CarGame): String =
        if (game == CarGame.ACC) "Competizione" else "Assetto Corsa"

    private fun notFoundEnJuego(game: CarGame): CarVoiceResult.NotFound =
        CarVoiceResult.NotFound(
            "Ese coche no lo tengo en ${nombreJuego(game)}; no te cargo el " +
                "del otro juego. Dime la marca y el modelo completo."
        )

    /**
     * Respuesta a una pregunta de desambiguación pendiente: ordinal
     * («el segundo»), juego («de competizione») o discriminante único
     * («el evo», «el cup»). Acepta muletillas y correcciones («perdón,
     * mejor el segundo»). «El otro» solo se resuelve si se conoce el
     * coche [previous] y quedan exactamente dos opciones; sin anterior
     * devuelve null (preguntar, nunca adivinar). Devuelve null si no
     * casa exactamente una opción.
     */
    fun resolveDisambiguationAnswer(
        rawInput: String,
        options: List<CarVoiceEntry>,
        previous: CarVoiceEntry? = null,
        language: VoiceLanguage = VoiceLanguage.ES,
    ): CarVoiceEntry? {
        if (language == VoiceLanguage.EN) {
            return resolveDisambiguationAnswer(
                EnglishVoice.toSpanish(rawInput), options, previous,
            )
        }
        if (options.isEmpty()) return null
        val input = applyCorrection(stripFillers(normalize(rawInput)))
            ?: return null
        if (input.isBlank()) return null
        // «competizione» antes que «assetto corsa»: la forma larga de ACC
        // contiene el nombre de AC y no debe casar con el juego equivocado.
        // El juego filtra primero; dentro de él aún pueden decidir el
        // sufijo, el ordinal o «el otro» («el segundo de competizione»).
        val juegoDicho = when {
            input.contains("competizione") || input.contains("a ce ce") ||
                containsPhrase(input, "acc") -> CarGame.ACC
            input.contains("assetto corsa") -> CarGame.AC
            else -> null
        }
        val candidates = if (juegoDicho != null) {
            options.filter { it.game == juegoDicho }
        } else {
            options
        }
        if (candidates.isEmpty()) return null
        if (juegoDicho != null && candidates.size == 1 &&
            input.split(' ').all {
                it in setOf(
                    "el", "la", "de", "del", "en", "competizione",
                    "assetto", "corsa", "a", "ce", "acc", "otro", "otra"
                )
            } && !input.contains("otro") && !input.contains("otra")
        ) {
            return candidates.single()
        }
        // Discriminante/sufijo ANTES que ordinal: en «el stage tres» o
        // «el evo dos» el número es parte del nombre del coche, no la
        // posición en la lista (bug I6-3). Solo si el sufijo no decide
        // exactamente una opción se cae al ordinal.
        // Gana el sufijo más largo: «evo» casa también dentro de «evo dos»,
        // así que sin esto ambas opciones empatarían y no decidiría ninguna.
        val suffixScore = candidates.map { entry ->
            val canonical = normalize(entry.canonicalAliasEs)
            DISTINCTIVE_SUFFIXES
                .filter { suffix -> containsPhrase(input, suffix) && containsPhrase(canonical, suffix) }
                .maxOfOrNull { it.length } ?: 0
        }
        val bestSuffix = suffixScore.maxOrNull() ?: 0
        if (bestSuffix > 0) {
            val bySuffix = candidates.filterIndexed { i, _ -> suffixScore[i] == bestSuffix }
            if (bySuffix.size == 1) return bySuffix.single()
        }
        val ordinals = mapOf(
            "primero" to 0, "primera" to 0, "uno" to 0,
            "segundo" to 1, "segunda" to 1, "dos" to 1,
            "tercero" to 2, "tercera" to 2, "tres" to 2,
            "cuarto" to 3, "cuarta" to 3, "cuatro" to 3,
        )
        val inputTokens = input.split(' ').toSet()
        ordinals.entries.firstOrNull { it.key in inputTokens }?.let { (_, idx) ->
            // Con juego dicho, el ordinal puede contar en la lista entera
            // o solo dentro del juego: si ambas lecturas no coinciden,
            // no se adivina.
            val enCandidatos = candidates.getOrNull(idx)
            val enLista = options.getOrNull(idx)
            return if (juegoDicho == null || enCandidatos == enLista) {
                enCandidatos
            } else {
                null
            }
        }
        if (inputTokens.any { it in setOf("otro", "otra") } &&
            previous != null && candidates.size == 2 && previous in candidates
        ) {
            return candidates.first { it != previous }
        }
        val palabras = input.split(' ').filter {
            it.length > 2 && it !in setOf(
                "competizione", "assetto", "corsa", "otro", "otra", "mejor"
            )
        }
        if (palabras.isEmpty()) return null
        val byTokens = candidates.filter { entry ->
            val canonicalTokens = normalize(entry.canonicalAliasEs).split(' ').toSet()
            palabras.all { it in canonicalTokens }
        }
        return byTokens.singleOrNull()
    }

    // ------------------------------------------------------------------ //

    /** Formas que, dichas tal cual, identifican al coche (sin ambiguos). */
    private fun exactForms(entry: CarVoiceEntry): List<String> =
        (listOf(entry.canonicalAliasEs) + entry.alternativeAliasesEs +
            listOfNotNull(entry.shortSafeAliasEs) + entry.asrVariantsEs)
            .map { normalize(it) }

    /**
     * Desempate legítimo por contexto de juego. No se aplica si la forma
     * dicha es el canónico exacto de un coche del otro juego: el contexto
     * desempata alias cortos, no pisa nombres exactos.
     */
    private fun contextWinner(
        group: List<CarVoiceEntry>,
        input: String,
        gameContext: CarGame?,
    ): CarVoiceResult.Resolved? {
        if (gameContext == null) return null
        val inContext = group.filter { it.game == gameContext }
        if (inContext.size != 1) return null
        val exactOfOtherGame = group.any { entry ->
            entry.game != gameContext && normalize(entry.canonicalAliasEs) == input &&
                group.any { it.game == gameContext && normalize(it.canonicalAliasEs) == input }
                .not()
        }
        // Pareja canónica AC/ACC: el contexto explícito sí decide (la
        // confirmación hablada nombra el juego). Solo se bloquea cuando el
        // nombre exacto pertenece únicamente al otro juego.
        if (exactOfOtherGame) return null
        return CarVoiceResult.Resolved(inContext.single(), viaGameContext = true)
    }

    private fun resolveByScore(
        input: String,
        catalog: List<CarVoiceEntry>,
        gameContext: CarGame?,
    ): CarVoiceResult {
        val inputTokens = input.split(' ').filter { it.isNotBlank() }
        val spokenSuffixes = DISTINCTIVE_SUFFIXES.filter { containsPhrase(input, it) }

        val scored = catalog.mapNotNull { entry ->
            val canonical = normalize(entry.canonicalAliasEs)
            val canonicalTokens = canonical.split(' ').toSet()
            // Sufijo dicho y no presente en el coche: no elegible.
            if (spokenSuffixes.any { !containsPhrase(canonical, it) }) return@mapNotNull null

            var score = 0
            if (inputTokens.all { it in canonicalTokens }) score += 40
            score += inputTokens.count { it in canonicalTokens } * 10
            if (inputTokens.firstOrNull() in canonicalTokens) score += 10 // marca
            // Sufijo del coche no dicho: penaliza, no se asume versión base.
            val missingSuffix = DISTINCTIVE_SUFFIXES.any { suffix ->
                containsPhrase(canonical, suffix) && !containsPhrase(input, suffix)
            }
            if (missingSuffix) score -= 50
            // Marca sola («el Ferrari de Competizione»): el sufijo no dicho
            // no debe borrar a los GT3 de la lista de candidatos; se
            // pregunta entre todos los de la marca, nunca se carga uno.
            val marcaSola = inputTokens.size == 1 &&
                inputTokens.single() in canonicalTokens
            if (score < MIN_SCORE && !marcaSola) null else entry to score
        }.sortedWith(
            compareByDescending<Pair<CarVoiceEntry, Int>> { it.second }
                .thenByDescending { it.first.seedFavorite },
        )

        if (scored.isEmpty()) return CarVoiceResult.NotFound(PROMPT_NOT_FOUND)

        if (inputTokens.size == 1 && scored.size > 1) {
            // Solo la marca no identifica modelo: preguntar entre todos
            // (el contexto de juego solo resuelve si deja exactamente uno).
            if (gameContext != null) {
                scored.singleOrNull { it.first.game == gameContext }?.let {
                    return CarVoiceResult.Resolved(it.first, viaGameContext = true)
                }
            }
            return disambiguate(scored.map { it.first }, gameContext)
        }

        val (best, bestScore) = scored.first()
        val secondScore = scored.getOrNull(1)?.second ?: 0
        if (bestScore - secondScore >= MARGIN) {
            return CarVoiceResult.Resolved(best)
        }

        val tied = scored.filter { bestScore - it.second < MARGIN }.map { it.first }
        // Contexto de juego: desempata si deja uno solo (aquí no hay nombre
        // exacto de otro juego que pisar, porque no hubo coincidencia exacta).
        if (gameContext != null) {
            tied.singleOrNull { it.game == gameContext }?.let {
                return CarVoiceResult.Resolved(it, viaGameContext = true)
            }
        }
        // Favoritos solo desempatan empate exacto de puntuación.
        val topScored = scored.filter { it.second == bestScore }
        if (topScored.size > 1) {
            topScored.singleOrNull { it.first.seedFavorite }?.let {
                return CarVoiceResult.Resolved(it.first, viaFavorite = true)
            }
        }
        return disambiguate(tied, gameContext)
    }

    /** Pregunta por grupo (P0-3), máximo 4 opciones, prompt determinista. */
    private fun disambiguate(
        group: List<CarVoiceEntry>,
        gameContext: CarGame?,
    ): CarVoiceResult.NeedsDisambiguation {
        val ordered = group.sortedWith(
            compareByDescending<CarVoiceEntry> { it.game == gameContext }
                .thenByDescending { it.seedFavorite }
                .thenBy { it.canonicalAliasEs },
        )
        val options = ordered.take(MAX_OPTIONS)
        val prompt = when {
            group.size > MAX_OPTIONS ->
                "Hay ${group.size} coches con ese nombre. Dime la clase, el año o el sufijo, " +
                    "por ejemplo: ${options.joinToString(", ") { label(it) }}."
            group.map { normalize(it.canonicalAliasEs) }.distinct().size == 1 &&
                group.map { it.game }.distinct().size > 1 ->
                "¿De Assetto Corsa o de Competizione?"
            else ->
                "¿Cuál: ${options.joinToString(", ") { label(it) }}?"
        }
        return CarVoiceResult.NeedsDisambiguation(options, prompt, group.size)
    }

    private fun label(entry: CarVoiceEntry): String =
        "${entry.canonicalAliasEs}, de ${if (entry.game == CarGame.ACC) "Competizione" else "Assetto Corsa"}"

    private fun stripLoadVerb(normalized: String): String {
        var text = normalized.trim()
        // Repetir: «quiero que me pongas el…» / verbos encadenados tras
        // quitar el juego explícito de en medio de la frase.
        var cambio = true
        while (cambio && text.isNotEmpty()) {
            cambio = false
            for (verb in LOAD_VERBS) {
                if (text == verb) return ""
                if (text.startsWith("$verb ")) {
                    text = text.removePrefix("$verb ").trim()
                    cambio = true
                    break
                }
            }
            if (text.startsWith("el ") || text.startsWith("la ") ||
                text.startsWith("los ") || text.startsWith("las ")
            ) {
                text = text.substringAfter(' ').trim()
                cambio = true
            }
        }
        return text.trim()
    }

    /** Muletillas y contexto de cabina que no nombran ningún coche. */
    private fun stripFillers(normalized: String): String {
        var tokens = normalized.split(' ').filter { it.isNotBlank() }
        val secuencias = listOf(
            listOf("a", "ver"), listOf("por", "favor"), listOf("venga", "va")
        )
        for (secuencia in secuencias) {
            tokens = removePhrase(tokens, secuencia).first
        }
        return tokens.filter {
            it !in setOf(
                "oye", "porfa", "porfis", "venga", "anda", "mira", "eh",
                "pues", "hombre", "bueno", "estoy", "jugando", "coche",
                "coches"
            )
        }.joinToString(" ")
    }

    /**
     * Corrección en la misma frase: manda lo dicho tras el último marcador
     * («carga el Ferrari, no, mejor el Porsche…»). Null si la corrección
     * queda incompleta («…, no, mejor»): preguntar, no cargar lo corregido.
     */
    private fun applyCorrection(normalized: String): String? {
        val tokens = normalized.split(' ').filter { it.isNotBlank() }
        val marcadores = listOf(
            listOf("no", "mejor"), listOf("perdon", "mejor"),
            listOf("no", "espera"), listOf("espera", "mejor"),
            listOf("quiero", "decir"), listOf("no", "era", "eso"),
            listOf("eso", "no"), listOf("ese", "no"), listOf("esa", "no"),
            listOf("perdon"), listOf("digo"), listOf("mejor")
        )
        var mejorIndice = -1
        var mejorLongitud = 0
        for (marcador in marcadores) {
            for (i in 0..tokens.size - marcador.size) {
                if (tokens.subList(i, i + marcador.size) == marcador &&
                    (i > mejorIndice ||
                        (i == mejorIndice && marcador.size > mejorLongitud))
                ) {
                    mejorIndice = i
                    mejorLongitud = marcador.size
                }
            }
        }
        if (mejorIndice < 0) return normalized
        val despues = tokens.subList(mejorIndice + mejorLongitud, tokens.size)
        if (despues.isEmpty()) return null
        return despues.joinToString(" ")
    }

    /**
     * Juego dicho en la frase («de Competizione», «en Assetto Corsa»,
     * «de a ce ce»): se extrae y filtra candidatos. Devuelve el texto sin
     * la frase de juego, el juego explícito (o null) y si se nombran los
     * dos juegos a la vez (conflicto: preguntar, no elegir).
     */
    private fun extractExplicitGame(
        normalized: String
    ): Triple<String, CarGame?, Boolean> {
        val frasesAcc = listOf(
            "de assetto corsa competizione", "assetto corsa competizione",
            "en el competizione", "de competizione", "del competizione",
            "en competizione", "para competizione", "al competizione",
            "de a ce ce", "del a ce ce", "en a ce ce",
            "de acc", "en acc", "competizione"
        )
        val frasesAc = listOf(
            "assetto corsa normal", "de assetto corsa", "del assetto corsa",
            "en assetto corsa", "para assetto corsa", "al assetto corsa",
            "de assetto", "en assetto", "assetto corsa"
        )
        var tokens = normalized.split(' ').filter { it.isNotBlank() }
        fun quitar(frases: List<String>): Boolean {
            for (frase in frases) {
                val (sin, estaba) = removePhrase(tokens, frase.split(' '))
                if (estaba) {
                    tokens = sin
                    return true
                }
            }
            return false
        }
        // ACC primero: su forma larga contiene «assetto corsa».
        val hayAcc = quitar(frasesAcc)
        val hayAc = quitar(frasesAc)
        if (hayAcc && hayAc) return Triple(normalized, null, true)
        val juego = when {
            hayAcc -> CarGame.ACC
            hayAc -> CarGame.AC
            else -> null
        }
        return Triple(tokens.joinToString(" "), juego, false)
    }

    /** Quita la primera aparición de la secuencia; devuelve (tokens, estaba). */
    private fun removePhrase(
        tokens: List<String>,
        phrase: List<String>
    ): Pair<List<String>, Boolean> {
        if (phrase.isEmpty() || phrase.size > tokens.size) return tokens to false
        for (i in 0..tokens.size - phrase.size) {
            if (tokens.subList(i, i + phrase.size) == phrase) {
                return (tokens.subList(0, i) +
                    tokens.subList(i + phrase.size, tokens.size)) to true
            }
        }
        return tokens to false
    }

    private fun containsPhrase(text: String, phrase: String): Boolean =
        " $text ".contains(" $phrase ")

    /**
     * Normalización ASR: minúsculas, sin acentos ni puntuación, alias
     * fonéticos cerrados solo para reconocer (la confirmación usa siempre
     * el nombre canónico) y siglas agrupadas a su forma hablada.
     */
    fun normalize(raw: String): String {
        var text = Normalizer.normalize(raw.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val replacements = listOf(
            "maclaren" to "mclaren",
            "porche" to "porsche",
            "guayra" to "huayra",
            "lamborgini uracan" to "lamborghini huracan",
            "lamborgini" to "lamborghini",
            "uracan" to "huracan",
            "be eme uve" to "bmw",
            "keiman" to "cayman",
            "abart" to "abarth",
            "gt2" to "gt dos",
            "gt3" to "gt tres",
            "gt4" to "gt cuatro",
            "evo2" to "evo dos",
        )
        for ((from, to) in replacements) {
            text = text.replace(Regex("\\b${Regex.escape(from)}\\b"), to)
        }
        return text.replace(Regex("\\s+"), " ").trim()
    }

    private const val PROMPT_NOT_FOUND =
        "No lo he reconocido. Dime la marca y el modelo completo."
}
