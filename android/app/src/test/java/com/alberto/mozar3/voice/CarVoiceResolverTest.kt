package com.alberto.mozar3.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Desambiguación de coches por voz: nunca adivinar. Incluye los casos P0 de
 * wave3-alias-validacion.md (McLaren 570S, precedencia del alias ambiguo
 * exacto y prompt único por grupo con máximo 4 opciones).
 */
class CarVoiceResolverTest {

    private fun entry(
        id: String,
        game: CarGame,
        canonical: String,
        alternatives: List<String> = emptyList(),
        shortSafe: String? = null,
        ambiguous: List<String> = emptyList(),
        favorite: Boolean = false,
    ) = CarVoiceEntry(
        id = id,
        game = game,
        canonicalAliasEs = canonical,
        alternativeAliasesEs = alternatives,
        shortSafeAliasEs = shortSafe,
        ambiguousAliasesEs = ambiguous,
        spokenConfirmationEs = canonical,
        seedFavorite = favorite,
    )

    /** Pareja canónica AC/ACC con el mismo nombre hablado. */
    private val ferrari488 = listOf(
        entry("ac-488-gt3", CarGame.AC, "ferrari cuatro ochenta y ocho gt tres"),
        entry("acc-488-gt3", CarGame.ACC, "ferrari cuatro ochenta y ocho gt tres"),
    )

    @Test
    fun canonicoCompartidoSinContextoPreguntaElJuego() {
        val result = CarVoiceResolver.resolve(
            "carga el ferrari cuatro ochenta y ocho gt tres", ferrari488,
        )
        assertTrue(result is CarVoiceResult.NeedsDisambiguation)
        val pregunta = result as CarVoiceResult.NeedsDisambiguation
        assertEquals(2, pregunta.totalCandidates)
        assertTrue(pregunta.promptEs.contains("Competizione"))
    }

    @Test
    fun canonicoCompartidoConContextoResuelvePorJuego() {
        val result = CarVoiceResolver.resolve(
            "ferrari cuatro ochenta y ocho gt tres", ferrari488, CarGame.ACC,
        )
        assertTrue(result is CarVoiceResult.Resolved)
        val resuelto = result as CarVoiceResult.Resolved
        assertEquals("acc-488-gt3", resuelto.entry.id)
        assertTrue(resuelto.viaGameContext)
    }

    @Test
    fun respuestaDeCompetizioneNoCasaConAssettoCorsa() {
        val opciones = ferrari488
        assertEquals(
            "acc-488-gt3",
            CarVoiceResolver.resolveDisambiguationAnswer("el de competizione", opciones)?.id,
        )
        assertEquals(
            "ac-488-gt3",
            CarVoiceResolver.resolveDisambiguationAnswer("el de assetto corsa", opciones)?.id,
        )
        assertEquals(
            "ac-488-gt3",
            CarVoiceResolver.resolveDisambiguationAnswer("el primero", opciones)?.id,
        )
        // Dos opciones del mismo juego: «de competizione» no decide.
        val dosAcc = listOf(ferrari488[1], entry("acc-otro", CarGame.ACC, "otro coche"))
        assertNull(CarVoiceResolver.resolveDisambiguationAnswer("de competizione", dosAcc))
    }

    @Test
    fun mclaren570sNuncaCargaAccEnSilencio() {
        // P0-1: canónico en AC y corto seguro del GT4 en ACC.
        val catalogo = listOf(
            entry("ac-570s", CarGame.AC, "mclaren cinco setenta ese"),
            entry(
                "acc-570s-gt4", CarGame.ACC, "mclaren cinco setenta ese gt cuatro",
                shortSafe = "mclaren cinco setenta ese",
            ),
        )
        val sinContexto = CarVoiceResolver.resolve("mclaren cinco setenta ese", catalogo)
        assertTrue(sinContexto is CarVoiceResult.NeedsDisambiguation)
        assertEquals(2, (sinContexto as CarVoiceResult.NeedsDisambiguation).totalCandidates)

        // Ni siquiera con contexto ACC se carga el GT4 con la forma desnuda.
        val contextoAcc = CarVoiceResolver.resolve(
            "mclaren cinco setenta ese", catalogo, CarGame.ACC,
        )
        assertTrue(contextoAcc is CarVoiceResult.NeedsDisambiguation)

        // Con contexto AC explícito sí resuelve el de AC.
        val contextoAc = CarVoiceResolver.resolve(
            "mclaren cinco setenta ese", catalogo, CarGame.AC,
        )
        assertTrue(contextoAc is CarVoiceResult.Resolved)
        assertEquals("ac-570s", (contextoAc as CarVoiceResult.Resolved).entry.id)

        // La forma completa del GT4 resuelve sin preguntar.
        val completo = CarVoiceResolver.resolve(
            "mclaren cinco setenta ese gt cuatro", catalogo,
        )
        assertTrue(completo is CarVoiceResult.Resolved)
        assertEquals("acc-570s-gt4", (completo as CarVoiceResult.Resolved).entry.id)
    }

    @Test
    fun aliasAmbiguoExactoPreguntaAntesQueElCanonico() {
        // P0-2: «Ferrari F cuarenta» es canónico del base y ambiguo frente al
        // Stage 3; debe preguntar, no cargar el base en silencio.
        val catalogo = listOf(
            entry(
                "ac-f40", CarGame.AC, "ferrari f cuarenta",
                ambiguous = listOf("ferrari f cuarenta"),
            ),
            entry(
                "ac-f40-stage3", CarGame.AC, "ferrari f cuarenta stage tres",
                ambiguous = listOf("ferrari f cuarenta"),
            ),
        )
        val result = CarVoiceResolver.resolve("ferrari f cuarenta", catalogo)
        assertTrue(result is CarVoiceResult.NeedsDisambiguation)
        val pregunta = result as CarVoiceResult.NeedsDisambiguation
        assertEquals(2, pregunta.totalCandidates)
        // Bug I6-3 corregido: en «el stage tres» el número es del nombre,
        // no el ordinal tercero; el sufijo decide antes que el ordinal.
        assertEquals(
            "ac-f40-stage3",
            CarVoiceResolver.resolveDisambiguationAnswer("el stage tres", pregunta.options)?.id,
        )
        assertEquals(
            "ac-f40-stage3",
            CarVoiceResolver.resolveDisambiguationAnswer("el stage", pregunta.options)?.id,
        )
        // Y el ordinal puro sigue funcionando.
        assertEquals(
            "ac-f40",
            CarVoiceResolver.resolveDisambiguationAnswer("el primero", pregunta.options)?.id,
        )

        // El nombre completo sí resuelve directo.
        val completo = CarVoiceResolver.resolve("ferrari f cuarenta stage tres", catalogo)
        assertTrue(completo is CarVoiceResult.Resolved)
        assertEquals("ac-f40-stage3", (completo as CarVoiceResult.Resolved).entry.id)
    }

    @Test
    fun sufijoEvoNoSeDescarta() {
        val catalogo = listOf(
            entry(
                "acc-huracan-evo", CarGame.ACC, "lamborghini huracan gt tres evo",
                ambiguous = listOf("lamborghini huracan gt tres"),
            ),
            entry(
                "acc-huracan-evo2", CarGame.ACC, "lamborghini huracan gt tres evo dos",
                ambiguous = listOf("lamborghini huracan gt tres"),
            ),
        )
        val corto = CarVoiceResolver.resolve("lamborghini huracan gt tres", catalogo)
        assertTrue(corto is CarVoiceResult.NeedsDisambiguation)
        assertEquals(2, (corto as CarVoiceResult.NeedsDisambiguation).totalCandidates)

        // Responder «el evo dos» elige el Evo2 aunque vaya primero en la
        // lista: «dos» es del nombre, no el ordinal segundo (bug I6-3).
        assertEquals(
            "acc-huracan-evo2",
            CarVoiceResolver.resolveDisambiguationAnswer(
                "el evo dos",
                listOf(catalogo[1], catalogo[0]),
            )?.id,
        )

        // «Evo2» del ASR normaliza a «evo dos» y resuelve el Evo2.
        val evo2 = CarVoiceResolver.resolve("lamborghini huracan gt3 evo2", catalogo)
        assertTrue(evo2 is CarVoiceResult.Resolved)
        assertEquals("acc-huracan-evo2", (evo2 as CarVoiceResult.Resolved).entry.id)
    }

    @Test
    fun aliasCortoConMuchosCandidatosPromptEscalonadoMaximoCuatro() {
        // P0-3: grupo grande -> máximo 4 opciones y total real en el prompt.
        val catalogo = (1..6).map { i ->
            entry(
                "ac-m3-$i", CarGame.AC, "bmw m tres variante $i",
                ambiguous = listOf("bmw m tres"),
            )
        }
        val result = CarVoiceResolver.resolve("bmw m tres", catalogo)
        assertTrue(result is CarVoiceResult.NeedsDisambiguation)
        val pregunta = result as CarVoiceResult.NeedsDisambiguation
        assertEquals(6, pregunta.totalCandidates)
        assertEquals(4, pregunta.options.size)
        assertTrue(pregunta.promptEs.contains("6 coches"))
    }

    @Test
    fun exactoUnicoResuelveConVariantesAsr() {
        val catalogo = listOf(
            entry("acc-992-gt3r", CarGame.ACC, "porsche nueve noventa y dos gt tres r"),
            entry("ac-911", CarGame.AC, "porsche nueve once carrera"),
        )
        // «porche» y «gt3» se normalizan solo para reconocer.
        val result = CarVoiceResolver.resolve(
            "carga el porche nueve noventa y dos gt3 r", catalogo,
        )
        assertTrue(result is CarVoiceResult.Resolved)
        assertEquals("acc-992-gt3r", (result as CarVoiceResult.Resolved).entry.id)
    }

    @Test
    fun contextoNoPisaNombreExactoDelOtroJuego() {
        // Nombre exacto solo de AC con contexto ACC: no se sustituye por otro.
        val catalogo = listOf(
            entry("ac-f40", CarGame.AC, "ferrari f cuarenta"),
            entry("acc-488", CarGame.ACC, "ferrari cuatro ochenta y ocho gt tres"),
        )
        val result = CarVoiceResolver.resolve("ferrari f cuarenta", catalogo, CarGame.ACC)
        assertTrue(result is CarVoiceResult.Resolved)
        assertEquals("ac-f40", (result as CarVoiceResult.Resolved).entry.id)
    }

    @Test
    fun noReconocidoPideMarcaYModelo() {
        val result = CarVoiceResolver.resolve("carga el tractor amarillo", ferrari488)
        assertTrue(result is CarVoiceResult.NotFound)
    }

    @Test
    fun respuestaPorSufijoUnico() {
        val opciones = listOf(
            entry("acc-huracan", CarGame.ACC, "lamborghini huracan gt tres"),
            entry("acc-huracan-evo", CarGame.ACC, "lamborghini huracan gt tres evo"),
        )
        assertEquals(
            "acc-huracan-evo",
            CarVoiceResolver.resolveDisambiguationAnswer("el evo", opciones)?.id,
        )
    }
}
