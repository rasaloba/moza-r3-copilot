package com.alberto.mozar3.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B7-4: entrada copiloto en español natural (muletillas, correcciones,
 * matices, deshacer/consultar coloquiales, coche con juego en la frase y
 * confirmaciones cortas) sin aflojar la seguridad existente: prohibidos
 * rechazados, ambiguo pregunta, confirmación si el cambio es grande y
 * nunca adivinar el coche.
 */
class CopilotInputTest {

    // ------------------------------------------------------------ helpers

    private fun listo(
        texto: String,
        contexto: VoiceParseContext = VoiceParseContext(),
    ): ParameterVoiceResult.ListoParaAplicar {
        val result = ParameterVoiceParser.parse(texto, contexto)
        assertTrue("«$texto» debería estar listo, fue $result", result is ParameterVoiceResult.ListoParaAplicar)
        return result as ParameterVoiceResult.ListoParaAplicar
    }

    private fun entry(
        id: String,
        game: CarGame,
        canonical: String,
        shortSafe: String? = null,
    ) = CarVoiceEntry(
        id = id,
        game = game,
        canonicalAliasEs = canonical,
        shortSafeAliasEs = shortSafe,
        spokenConfirmationEs = canonical,
    )

    private val ferrari488 = listOf(
        entry("ac-488-gt3", CarGame.AC, "ferrari cuatro ochenta y ocho gt tres"),
        entry("acc-488-gt3", CarGame.ACC, "ferrari cuatro ochenta y ocho gt tres"),
    )

    // ---------------------------------------------------------- muletillas

    @Test
    fun muletillasNoCambianElComando() {
        val contexto = VoiceParseContext(valoresActuales = mapOf("friccion" to 15.0))
        val accion = listo("oye, porfa, venga, a ver, sube la fricción un pelín", contexto)
            .acciones.single()
        assertEquals("friccion", accion.parametroId)
        assertEquals(2.0, accion.delta!!, 0.0)
        assertEquals(17.0, accion.valorObjetivo!!, 0.0)
    }

    @Test
    fun vengaVaYBastanteEsPasoMucho() {
        val contexto = VoiceParseContext(valoresActuales = mapOf("amortiguacion" to 20.0))
        val accion = listo("venga va, baja bastante la amortiguación, porfa", contexto)
            .acciones.single()
        assertEquals(-10.0, accion.delta!!, 0.0)
        assertEquals(10.0, accion.valorObjetivo!!, 0.0)
    }

    // --------------------------------------------------------- correcciones

    @Test
    fun correccionDeValorConservaElParametro() {
        val accion = listo("fricción al quince, no, mejor al veinte").acciones.single()
        assertEquals("friccion", accion.parametroId)
        assertEquals(20.0, accion.valorObjetivo!!, 0.0)
    }

    @Test
    fun correccionDeParametroMandaLoUltimo() {
        val contexto = VoiceParseContext(valoresActuales = mapOf("amortiguacion" to 20.0))
        val accion = listo(
            "sube la fricción, no, mejor baja la amortiguación un pelín", contexto
        ).acciones.single()
        assertEquals("amortiguacion", accion.parametroId)
        assertEquals(-2.0, accion.delta!!, 0.0)
    }

    @Test
    fun correccionDeMagnitudConservaDireccion() {
        val contexto = VoiceParseContext(valoresActuales = mapOf("friccion" to 15.0))
        val accion = listo("sube la fricción un poco, no, mejor bastante", contexto)
            .acciones.single()
        assertEquals("friccion", accion.parametroId)
        assertEquals(10.0, accion.delta!!, 0.0)
    }

    @Test
    fun correccionIncompletaPreguntaYNoAplicaLoCorregido() {
        val result = ParameterVoiceParser.parse("fricción al quince, no, mejor")
        assertTrue(result is ParameterVoiceResult.Ambiguo)
    }

    @Test
    fun perdonElOtroSoloConAnteriorConocido() {
        val ambiguo = ParameterVoiceParser.parse("inercia a trescientos")
            as ParameterVoiceResult.Ambiguo
        // Sin anterior conocido no se adivina cuál es «el otro».
        assertNull(ParameterVoiceParser.resolverOpcion("perdón, el otro", ambiguo.opciones))
        // Con anterior conocido y dos opciones, sí.
        val otra = ParameterVoiceParser.resolverOpcion(
            "perdón, el otro", ambiguo.opciones, ambiguo.opciones.first()
        )
        assertEquals("inercia_mecanica", otra?.parametroId)
        // Y la corrección con ordinal funciona sin anterior.
        assertEquals(
            "inercia_mecanica",
            ParameterVoiceParser.resolverOpcion("no, mejor la segunda", ambiguo.opciones)
                ?.parametroId,
        )
        // En el parser sin lista de opciones, «el otro» pregunta.
        assertTrue(ParameterVoiceParser.parse("perdón, el otro") is ParameterVoiceResult.Ambiguo)
    }

    // -------------------------------------------------------------- matices

    @Test
    fun maticesSobreParametroNombrado() {
        val contexto = VoiceParseContext(
            valoresActuales = mapOf("friccion" to 15.0, "amortiguacion" to 20.0)
        )
        assertEquals(
            2.0,
            listo("fricción un pelín más", contexto).acciones.single().delta!!, 0.0,
        )
        assertEquals(
            -10.0,
            listo("fricción bastante menos", contexto).acciones.single().delta!!, 0.0,
        )
        // «Amortiguación más dura» sube la amortiguación, no la fuerza FFB.
        val amortiguacion = listo("amortiguación más dura", contexto).acciones.single()
        assertEquals("amortiguacion", amortiguacion.parametroId)
        assertEquals(5.0, amortiguacion.delta!!, 0.0)
        // «Fricción más suave» la baja.
        assertEquals(
            -5.0,
            listo("fricción más suave", contexto).acciones.single().delta!!, 0.0,
        )
    }

    @Test
    fun masDuroConMatices() {
        val contexto = VoiceApplyContext(
            valoresActualesUiPorIdVoz = mapOf("ffb_juego" to 70)
        )
        val pelin = VoiceApplyPlan.planTexto("oye, un pelín más duro, porfa", contexto = contexto)
        assertTrue(pelin is VoiceApplyIntent.AjustarDureza)
        pelin as VoiceApplyIntent.AjustarDureza
        assertEquals(VoiceHardnessStep.UN_POCO, pelin.paso)
        assertEquals(73, pelin.ffbObjetivoUi)
        assertTrue(pelin.esAplicable)

        val bastante = VoiceApplyPlan.planTexto("bastante más blando", contexto = contexto)
        assertTrue(bastante is VoiceApplyIntent.AjustarDureza)
        bastante as VoiceApplyIntent.AjustarDureza
        assertEquals(VoiceHardnessStep.MUCHO, bastante.paso)
        assertEquals(60, bastante.ffbObjetivoUi)
    }

    @Test
    fun masDuroATopeExigeConfirmacion() {
        val contexto = VoiceApplyContext(
            valoresActualesUiPorIdVoz = mapOf("ffb_juego" to 70)
        )
        val pendiente = VoiceApplyPlan.planTexto("más duro a tope", contexto = contexto)
        assertTrue(pendiente is VoiceApplyIntent.PendienteConfirmacion)
        pendiente as VoiceApplyIntent.PendienteConfirmacion
        assertFalse(pendiente.esAplicable)
        val dureza = pendiente.intencionPendiente as VoiceApplyIntent.AjustarDureza
        assertEquals(VoiceHardnessStep.A_TOPE, dureza.paso)
        assertEquals(100, dureza.ffbObjetivoUi)
        assertEquals(30, dureza.deltaPuntos)

        // Solo tras el «sí» corto se vuelve aplicable.
        val confirmado = VoiceApplyPlan.confirmarTexto(pendiente, "dale", contexto)
        assertTrue(confirmado is VoiceApplyIntent.AjustarDureza)
        assertTrue(confirmado.esAplicable)
        assertEquals(100, (confirmado as VoiceApplyIntent.AjustarDureza).ffbObjetivoUi)

        val blando = VoiceApplyPlan.planTexto("más blando a tope", contexto = contexto)
        assertTrue(blando is VoiceApplyIntent.PendienteConfirmacion)
        val durezaBlanda = (blando as VoiceApplyIntent.PendienteConfirmacion)
            .intencionPendiente as VoiceApplyIntent.AjustarDureza
        assertEquals(0, durezaBlanda.ffbObjetivoUi)

        // Ya a tope: no se escribe nada.
        val saturado = VoiceApplyPlan.planMasDuroBlando(
            VoiceHardnessDirection.MAS_DURO,
            VoiceHardnessStep.A_TOPE,
            VoiceApplyContext(ffbActualUi = 100),
        )
        assertTrue(saturado is VoiceApplyIntent.Saturado)
        assertFalse(saturado.esAplicable)
    }

    @Test
    fun parametroATopeConfirmaSoloSiElSaltoEsGrandeODesconocido() {
        val grande = ParameterVoiceParser.parse(
            "pon la fricción a tope",
            VoiceParseContext(valoresActuales = mapOf("friccion" to 10.0)),
        )
        assertTrue(grande is ParameterVoiceResult.NecesitaConfirmacion)
        assertEquals(
            100.0,
            (grande as ParameterVoiceResult.NecesitaConfirmacion)
                .acciones.single().valorObjetivo!!, 0.0,
        )

        val desconocido = ParameterVoiceParser.parse("venga, fricción a tope porfa")
        assertTrue(desconocido is ParameterVoiceResult.NecesitaConfirmacion)

        val cerca = listo(
            "pon la fricción a tope",
            VoiceParseContext(valoresActuales = mapOf("friccion" to 95.0)),
        )
        assertEquals(100.0, cerca.acciones.single().valorObjetivo!!, 0.0)
    }

    // ---------------------------------------------- deshacer y consultar

    @Test
    fun dejaloComoEstabaEsDeshacer() {
        for (frase in listOf(
            "déjalo como estaba", "oye porfa, déjalo como antes",
            "ponlo como estaba", "vuelve atrás",
        )) {
            val result = ParameterVoiceParser.parse(frase)
            assertTrue("«$frase» fue $result", result is ParameterVoiceResult.ComandoGeneral)
            assertEquals(
                VoiceGeneralCommand.DESHACER,
                (result as ParameterVoiceResult.ComandoGeneral).comando,
            )
        }
        val deshacer = VoiceApplyPlan.planTexto(
            "déjalo como estaba",
            contexto = VoiceApplyContext(hayDeshacer = true),
        )
        assertTrue(deshacer is VoiceApplyIntent.Deshacer)
        assertTrue(deshacer.esAplicable)

        val sinSnapshot = VoiceApplyPlan.planTexto(
            "déjalo como estaba",
            contexto = VoiceApplyContext(hayDeshacer = false),
        )
        assertTrue(sinSnapshot is VoiceApplyIntent.Rechazado)
        assertFalse(sinSnapshot.esAplicable)
    }

    @Test
    fun comoLoLlevoEsConsultarSinEscribir() {
        val contexto = VoiceParseContext(
            valoresActuales = mapOf("ffb_juego" to 70.0, "friccion" to 15.0)
        )
        val result = ParameterVoiceParser.parse("oye, ¿cómo lo llevo?", contexto)
        assertTrue(result is ParameterVoiceResult.Consulta)
        val consulta = result as ParameterVoiceResult.Consulta
        assertTrue(consulta.acciones.all { it.tipo == VoiceActionKind.CONSULTAR })
        assertTrue(consulta.acciones.any { it.parametroId == "ffb_juego" })
        assertTrue(consulta.mensaje.contains("70"))
        assertTrue(consulta.mensaje.contains("No he cambiado nada"))

        val intent = VoiceApplyPlan.planTexto(
            "¿cómo lo llevo?",
            contexto = VoiceApplyContext(
                valoresActualesUiPorIdVoz = mapOf("ffb_juego" to 70)
            ),
        )
        assertTrue(intent is VoiceApplyIntent.Consultar)
        assertFalse(intent.esAplicable)
        assertFalse(intent.escribe)

        // Con parámetro nombrado, consulta solo ese.
        val friccion = ParameterVoiceParser.parse("¿cómo va la fricción?", contexto)
        assertTrue(friccion is ParameterVoiceResult.Consulta)
        assertEquals(
            listOf("friccion"),
            (friccion as ParameterVoiceResult.Consulta).acciones.map { it.parametroId },
        )
    }

    // ------------------------------------------------------- confirmaciones

    @Test
    fun confirmacionesCortasNaturales() {
        for (frase in listOf("sí", "vale", "dale", "venga", "claro", "eso es", "de acuerdo", "perfecto", "vale, dale")) {
            assertEquals(
                "«$frase»", VoiceConfirmationAnswer.SI,
                ParameterVoiceParser.parseConfirmation(frase),
            )
        }
        for (frase in listOf("no", "no, déjalo", "para", "no, mejor el otro")) {
            assertEquals(
                "«$frase»", VoiceConfirmationAnswer.NO,
                ParameterVoiceParser.parseConfirmation(frase),
            )
        }
        for (frase in listOf("cancela", "olvídalo", "oye, cancela porfa")) {
            assertEquals(
                "«$frase»", VoiceConfirmationAnswer.CANCELAR,
                ParameterVoiceParser.parseConfirmation(frase),
            )
        }
    }

    @Test
    fun confirmacionConContenidoExtraOConflictoNoConfirma() {
        // Un «sí» con un comando detrás no confirma lo pendiente a ciegas.
        assertEquals(
            VoiceConfirmationAnswer.NO_ENTENDIDO,
            ParameterVoiceParser.parseConfirmation("vale, sube la fricción"),
        )
        assertEquals(
            VoiceConfirmationAnswer.NO_ENTENDIDO,
            ParameterVoiceParser.parseConfirmation("sí, no"),
        )
        assertEquals(
            VoiceConfirmationAnswer.NO_ENTENDIDO,
            ParameterVoiceParser.parseConfirmation("espera"),
        )
        // Sin nada pendiente, la confirmación corta no aplica nada.
        assertTrue(ParameterVoiceParser.parse("dale") is ParameterVoiceResult.NoEntendido)
        assertTrue(ParameterVoiceParser.parse("venga") is ParameterVoiceResult.NoEntendido)
    }

    // ---------------------------------------------------------------- coche

    @Test
    fun ponmeElFerrariDeCompetizionePreguntaSoloEntreAcc() {
        val catalogo = ferrari488 + listOf(
            entry("acc-296-gt3", CarGame.ACC, "ferrari dos noventa y seis gt tres"),
            entry("ac-f40", CarGame.AC, "ferrari f cuarenta"),
        )
        val result = CarVoiceResolver.resolve("ponme el Ferrari de Competizione", catalogo)
        // Nunca adivina el modelo: pregunta, y solo entre los de ACC.
        assertTrue(result is CarVoiceResult.NeedsDisambiguation)
        val pregunta = result as CarVoiceResult.NeedsDisambiguation
        assertTrue(pregunta.options.isNotEmpty())
        assertTrue(pregunta.options.all { it.game == CarGame.ACC })
        assertEquals(2, pregunta.totalCandidates)
    }

    @Test
    fun cocheCompletoConJuegoEnLaFraseResuelveEseJuego() {
        val acc = CarVoiceResolver.resolve(
            "oye porfa, ponme el Ferrari cuatro ochenta y ocho gt tres de Competizione",
            ferrari488,
        )
        assertTrue(acc is CarVoiceResult.Resolved)
        assertEquals("acc-488-gt3", (acc as CarVoiceResult.Resolved).entry.id)

        val contextoFrase = CarVoiceResolver.resolve(
            "estoy en Competizione, ponme el Ferrari cuatro ochenta y ocho gt tres",
            ferrari488,
        )
        assertTrue(contextoFrase is CarVoiceResult.Resolved)
        assertEquals("acc-488-gt3", (contextoFrase as CarVoiceResult.Resolved).entry.id)

        val ac = CarVoiceResolver.resolve(
            "venga, quiero correr con el Ferrari cuatro ochenta y ocho gt tres de Assetto Corsa",
            ferrari488,
        )
        assertTrue(ac is CarVoiceResult.Resolved)
        assertEquals("ac-488-gt3", (ac as CarVoiceResult.Resolved).entry.id)

        // Sin juego en la frase ni contexto: sigue preguntando el juego.
        val sinJuego = CarVoiceResolver.resolve(
            "ponme el Ferrari cuatro ochenta y ocho gt tres", ferrari488
        )
        assertTrue(sinJuego is CarVoiceResult.NeedsDisambiguation)

        // El contexto de pantalla sigue desempatando como antes.
        val conContexto = CarVoiceResolver.resolve(
            "venga, el Ferrari cuatro ochenta y ocho gt tres", ferrari488, CarGame.ACC
        )
        assertTrue(conContexto is CarVoiceResult.Resolved)
        assertEquals("acc-488-gt3", (conContexto as CarVoiceResult.Resolved).entry.id)
    }

    @Test
    fun correccionDeCocheMandaLoUltimo() {
        val catalogo = ferrari488 + entry(
            "ac-911", CarGame.AC, "porsche nueve once carrera"
        )
        val result = CarVoiceResolver.resolve(
            "carga el Ferrari cuatro ochenta y ocho gt tres, no, mejor el Porsche nueve once carrera",
            catalogo,
        )
        assertTrue(result is CarVoiceResult.Resolved)
        assertEquals("ac-911", (result as CarVoiceResult.Resolved).entry.id)
    }

    @Test
    fun juegoExplicitoNoSustituyePorElOtroJuego() {
        val catalogo = ferrari488 + entry("ac-f40", CarGame.AC, "ferrari f cuarenta")
        val result = CarVoiceResolver.resolve(
            "ponme el Ferrari f cuarenta de Competizione", catalogo
        )
        assertTrue(result is CarVoiceResult.NotFound)
        assertTrue((result as CarVoiceResult.NotFound).promptEs.contains("Competizione"))
    }

    @Test
    fun respuestaDeCocheConCorreccionYElOtro() {
        val opciones = ferrari488
        assertEquals(
            "acc-488-gt3",
            CarVoiceResolver.resolveDisambiguationAnswer(
                "perdón, el otro", opciones, previous = opciones.first()
            )?.id,
        )
        // Sin anterior conocido, «el otro» no se adivina.
        assertNull(CarVoiceResolver.resolveDisambiguationAnswer("perdón, el otro", opciones))
        assertEquals(
            "acc-488-gt3",
            CarVoiceResolver.resolveDisambiguationAnswer("no, mejor el segundo", opciones)?.id,
        )
        assertEquals(
            "acc-488-gt3",
            CarVoiceResolver.resolveDisambiguationAnswer("venga, el de competizione", opciones)?.id,
        )
    }

    // ------------------------------------------- regresión de seguridad

    @Test
    fun prohibidosConMuletillasYCorreccionesSiguenRechazados() {
        val casos = mapOf(
            "oye porfa, calibra el volante" to "calibracion",
            "venga, pon el modo xbox" to "modo_trabajo",
            "cambia el modo porfa" to "modo_trabajo",
            "resetea el volante" to "reset_fabrica",
            "actualiza el firmware porfa" to "firmware",
            "centra el volante" to "recentrado",
        )
        for ((frase, motivo) in casos) {
            val result = ParameterVoiceParser.parse(frase)
            assertTrue("«$frase» fue $result", result is ParameterVoiceResult.Rechazado)
            assertEquals(motivo, (result as ParameterVoiceResult.Rechazado).motivo)
        }
        // Corregirse no blanquea un prohibido ya dicho.
        val corregido = ParameterVoiceParser.parse(
            "calibra el volante, no, mejor la fricción al quince"
        )
        assertTrue(corregido is ParameterVoiceResult.Rechazado)

        // Segunda puerta (VoiceApplyPlan) con las mismas frases naturales.
        val firmware = VoiceApplyPlan.planTexto("oye, actualiza el volante")
        assertTrue(firmware is VoiceApplyIntent.Rechazado)
        assertEquals("firmware", (firmware as VoiceApplyIntent.Rechazado).motivo)
        val modo = VoiceApplyPlan.planTexto("ponlo en xbox porfa")
        assertTrue(modo is VoiceApplyIntent.Rechazado)
        assertEquals("modo_trabajo", (modo as VoiceApplyIntent.Rechazado).motivo)

        // El «modo» de luz del aro no es el modo de trabajo prohibido.
        val modoLed = ParameterVoiceParser.parse("modo de luz de cambio")
        assertTrue(modoLed is ParameterVoiceResult.NoDisponible)
    }

    @Test
    fun ambiguoSiguePreguntandoConMuletillas() {
        val inercia = ParameterVoiceParser.parse("oye, inercia a trescientos porfa")
        assertTrue(inercia is ParameterVoiceResult.Ambiguo)
        assertEquals(2, (inercia as ParameterVoiceResult.Ambiguo).opciones.size)

        // «Sube un pelín» sin decir qué: pregunta, no sube nada a ciegas.
        assertTrue(
            ParameterVoiceParser.parse("venga, sube un pelín") is ParameterVoiceResult.Ambiguo
        )
    }

    @Test
    fun mclaren570sConCompetizioneExplicitoSiguePreguntando() {
        val catalogo = listOf(
            entry("ac-570s", CarGame.AC, "mclaren cinco setenta ese"),
            entry(
                "acc-570s-gt4", CarGame.ACC, "mclaren cinco setenta ese gt cuatro",
                shortSafe = "mclaren cinco setenta ese",
            ),
        )
        val result = CarVoiceResolver.resolve(
            "ponme el McLaren cinco setenta ese de Competizione", catalogo
        )
        assertTrue(result is CarVoiceResult.NeedsDisambiguation)
        assertEquals(2, (result as CarVoiceResult.NeedsDisambiguation).totalCandidates)
    }

    @Test
    fun riesgoYFueraDeRangoNoSeAflojanConFrasesNaturales() {
        val fuerza = ParameterVoiceParser.parse(
            "venga, fuerza al cien porfa",
            VoiceParseContext(valoresActuales = mapOf("ffb_juego" to 50.0)),
        )
        assertTrue(fuerza is ParameterVoiceResult.NecesitaConfirmacion)

        val fuera = ParameterVoiceParser.parse(
            "fricción al quince, no, mejor al ciento cincuenta"
        )
        assertTrue(fuera is ParameterVoiceResult.FueraDeRango)
        assertEquals(150.0, (fuera as ParameterVoiceResult.FueraDeRango).valorPedido, 0.0)
    }
}
