package com.alberto.mozar3.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Intenciones de aplicación por voz (B5-3): segunda puerta tras el parser.
 * Nada aplicable sin comando confirmado, sin lectura previa cuando hace
 * falta juzgar el salto, ni sin «sí» explícito en cambios grandes /
 * invertir / desactivar protección. Prohibidos siempre rechazados.
 */
class VoiceApplyPlanTest {

    private fun contexto(
        actualesVoz: Map<String, Int> = emptyMap(),
        actualesSafe: Map<String, Int> = emptyMap(),
        conectado: Boolean = true,
    ) = VoiceApplyContext(
        valoresActualesUiPorIdVoz = actualesVoz,
        valoresActualesUiPorIdSafeApply = actualesSafe,
        conectadoBle = conectado,
    )

    private inline fun <reified T : VoiceApplyIntent> assertIntent(
        intent: VoiceApplyIntent,
    ): T {
        assertTrue("esperaba ${T::class.simpleName}, fue $intent", intent is T)
        return intent as T
    }

    // ---------------------------------------------------------- parámetros

    @Test
    fun friccionListaEsAplicableConIdYValorUi() {
        val intent = assertIntent<VoiceApplyIntent.AplicarParametros>(
            VoiceApplyPlan.planTexto("fricción al quince"),
        )
        assertTrue(intent.esAplicable)
        assertFalse(intent.requiereConfirmacion)
        val cambio = intent.cambios.single()
        assertEquals("friccion", cambio.idVoz)
        assertEquals("frictionPercent", cambio.idSafeApply)
        assertEquals(15, cambio.valorUi)
        assertEquals(mapOf("frictionPercent" to 15), intent.targetSafeApply)
    }

    @Test
    fun variosParametrosEnUnaFrase() {
        val intent = assertIntent<VoiceApplyIntent.AplicarParametros>(
            VoiceApplyPlan.planTexto("fricción al quince y amortiguación al veinte"),
        )
        assertEquals(
            mapOf("frictionPercent" to 15, "damperPercent" to 20),
            intent.targetSafeApply,
        )
    }

    @Test
    fun fuerzaSinLecturaPreviaNoSeAplica() {
        val intent = assertIntent<VoiceApplyIntent.NecesitaLecturaPrevia>(
            VoiceApplyPlan.planTexto("fuerza al setenta"),
        )
        assertFalse(intent.esAplicable)
        assertEquals(listOf("gameFfbPercent"), intent.idsSafeApply)
    }

    @Test
    fun fuerzaConLecturaYSubidaPequenaAplica() {
        val intent = assertIntent<VoiceApplyIntent.AplicarParametros>(
            VoiceApplyPlan.planTexto(
                "fuerza al setenta",
                contexto = contexto(actualesVoz = mapOf("ffb_juego" to 60)),
            ),
        )
        assertTrue(intent.esAplicable)
        assertEquals(10, intent.cambios.single().deltaUi)
    }

    @Test
    fun subidaGrandeExigeSiExplicito() {
        val pendiente = assertIntent<VoiceApplyIntent.PendienteConfirmacion>(
            VoiceApplyPlan.planTexto(
                "fuerza al setenta",
                contexto = contexto(actualesVoz = mapOf("ffb_juego" to 40)),
            ),
        )
        assertFalse(pendiente.esAplicable)
        assertFalse(pendiente.intencionPendiente.esAplicable)

        // Sin respuesta clara se repregunta y sigue sin ser aplicable.
        val repregunta = VoiceApplyPlan.confirmarTexto(pendiente, "eh, repite")
        assertTrue(repregunta is VoiceApplyIntent.PendienteConfirmacion)
        assertFalse(repregunta.esAplicable)

        val cancelado = VoiceApplyPlan.confirmarTexto(pendiente, "no, déjalo")
        assertTrue(cancelado is VoiceApplyIntent.Cancelado)
        assertFalse(cancelado.esAplicable)

        val confirmado = assertIntent<VoiceApplyIntent.AplicarParametros>(
            VoiceApplyPlan.confirmarTexto(pendiente, "sí, hazlo"),
        )
        assertTrue(confirmado.esAplicable)
        assertEquals(mapOf("gameFfbPercent" to 70), confirmado.targetSafeApply)
    }

    @Test
    fun fuerzaAlMaximoExigeConfirmacion() {
        val pendiente = assertIntent<VoiceApplyIntent.PendienteConfirmacion>(
            VoiceApplyPlan.planTexto(
                "fuerza al cien",
                contexto = contexto(actualesVoz = mapOf("ffb_juego" to 90)),
            ),
        )
        assertTrue(pendiente.motivos.any { it.contains("máximo") })
    }

    @Test
    fun invertirYDesactivarProteccionExigenConfirmacion() {
        val invertir = assertIntent<VoiceApplyIntent.PendienteConfirmacion>(
            VoiceApplyPlan.planTexto("invierte la fuerza"),
        )
        val cambioInvertir = (invertir.intencionPendiente
            as VoiceApplyIntent.AplicarParametros).cambios.single()
        assertEquals("ffbReversed", cambioInvertir.idSafeApply)
        assertEquals(1, cambioInvertir.valorUi)
        assertTrue(cambioInvertir.requiereConfirmacion)

        val proteccion = assertIntent<VoiceApplyIntent.PendienteConfirmacion>(
            VoiceApplyPlan.planTexto("desactiva la protección de manos"),
        )
        val cambioProteccion = (proteccion.intencionPendiente
            as VoiceApplyIntent.AplicarParametros).cambios.single()
        assertEquals("safeDriving", cambioProteccion.idSafeApply)
        assertEquals(0, cambioProteccion.valorUi)
    }

    @Test
    fun activarProteccionTambienExigeConfirmacion() {
        // B6-1: explícita sí, pero siempre con «sí», en ambos sentidos.
        val pendiente = assertIntent<VoiceApplyIntent.PendienteConfirmacion>(
            VoiceApplyPlan.planTexto("activa la protección de manos"),
        )
        assertFalse(pendiente.esAplicable)
        val intent = assertIntent<VoiceApplyIntent.AplicarParametros>(
            VoiceApplyPlan.confirmar(pendiente, VoiceConfirmationAnswer.SI),
        )
        assertTrue(intent.esAplicable)
        assertEquals(mapOf("safeDriving" to 1), intent.targetSafeApply)
    }

    @Test
    fun anguloSaltoGrandeConfirmaEImparPregunta() {
        val pendiente = assertIntent<VoiceApplyIntent.PendienteConfirmacion>(
            VoiceApplyPlan.planTexto(
                "giro a quinientos cuarenta grados",
                contexto = contexto(actualesVoz = mapOf("angulo_limite" to 900)),
            ),
        )
        assertTrue(pendiente.motivos.any { it.contains("180") })

        val impar = assertIntent<VoiceApplyIntent.PreguntarParametros>(
            VoiceApplyPlan.planTexto(
                "giro a quinientos cuarenta y un grados",
                contexto = contexto(actualesVoz = mapOf("angulo_limite" to 540)),
            ),
        )
        assertFalse(impar.esAplicable)
        assertEquals(listOf("540 grados", "542 grados"), impar.opciones.map { it.etiqueta })
    }

    @Test
    fun parPorDebajoDelRangoOficialSeRechazaSinCapar() {
        val intent = assertIntent<VoiceApplyIntent.Rechazado>(
            VoiceApplyPlan.planTexto(
                "par máximo al cuarenta",
                contexto = contexto(actualesVoz = mapOf("par_maximo" to 80)),
            ),
        )
        assertEquals("fuera_de_rango_oficial", intent.motivo)
        assertFalse(intent.esAplicable)
    }

    @Test
    fun relativoSinActualPideLecturaYConActualCalcula() {
        assertTrue(
            VoiceApplyPlan.planTexto("sube la amortiguación un poco")
                is VoiceApplyIntent.NecesitaLecturaPrevia
        )
        val intent = assertIntent<VoiceApplyIntent.AplicarParametros>(
            VoiceApplyPlan.planTexto(
                "sube la amortiguación un poco",
                contexto = contexto(actualesVoz = mapOf("amortiguacion" to 20)),
            ),
        )
        assertEquals(mapOf("damperPercent" to 22), intent.targetSafeApply)
    }

    @Test
    fun cambioGrandeGenericoExigeConfirmacion() {
        val pendiente = assertIntent<VoiceApplyIntent.PendienteConfirmacion>(
            VoiceApplyPlan.planTexto(
                "fricción al ochenta",
                contexto = contexto(actualesVoz = mapOf("friccion" to 0)),
            ),
        )
        assertTrue(pendiente.motivos.any { it.contains("cambio grande") })
    }

    @Test
    fun fueraDeRangoOfreceExtremoSoloTrasSi() {
        val pendiente = assertIntent<VoiceApplyIntent.PendienteConfirmacion>(
            VoiceApplyPlan.planTexto("fricción al ciento cincuenta"),
        )
        assertFalse(pendiente.esAplicable)
        val confirmado = assertIntent<VoiceApplyIntent.AplicarParametros>(
            VoiceApplyPlan.confirmar(pendiente, VoiceConfirmationAnswer.SI),
        )
        assertEquals(mapOf("frictionPercent" to 100), confirmado.targetSafeApply)
    }

    @Test
    fun ambiguoPreguntaYLaOpcionElegidaAplica() {
        val pregunta = assertIntent<VoiceApplyIntent.PreguntarParametros>(
            VoiceApplyPlan.planTexto("inercia a trescientos"),
        )
        assertFalse(pregunta.esAplicable)
        assertEquals(2, pregunta.opciones.size)

        val opcion = ParameterVoiceParser.resolverOpcion("la natural", pregunta.opciones)
        val intent = assertIntent<VoiceApplyIntent.AplicarParametros>(
            VoiceApplyPlan.planOpcionParametro(
                opcion,
                contexto = contexto(actualesVoz = mapOf("inercia_natural" to 250)),
            ),
        )
        // Inercia natural = cmd4; el id canónico no es el alias histórico.
        assertEquals(mapOf("naturalInertia" to 300), intent.targetSafeApply)

        // Respuesta que no casa: repreguntar, nunca adivinar.
        val sinCasar = VoiceApplyPlan.planOpcionParametro(null)
        assertTrue(sinCasar is VoiceApplyIntent.PreguntarParametros)
        assertFalse(sinCasar.esAplicable)
    }

    @Test
    fun ecualizadorPorBandaAplica() {
        val intent = assertIntent<VoiceApplyIntent.AplicarParametros>(
            VoiceApplyPlan.planTexto("banda tres del ecualizador a ciento sesenta"),
        )
        assertEquals(mapOf("eqBand3" to 160), intent.targetSafeApply)
    }

    @Test
    fun sinComandoConfirmadoNoEsAplicableAunqueElParserEntienda() {
        // Curva de freno y LED de estado se entienden, pero no están en la
        // lista blanca de escritura de base: segunda puerta del plan.
        val curva = assertIntent<VoiceApplyIntent.Rechazado>(
            VoiceApplyPlan.planTexto("curva del freno lineal"),
        )
        assertEquals("sin_comando_confirmado", curva.motivo)

        val led = assertIntent<VoiceApplyIntent.Rechazado>(
            VoiceApplyPlan.planTexto("apaga el led de estado"),
        )
        assertEquals("sin_comando_confirmado", led.motivo)
    }

    @Test
    fun sinBleQuedaPendienteSinDarPorAplicado() {
        val intent = assertIntent<VoiceApplyIntent.PendienteSinConexion>(
            VoiceApplyPlan.planTexto(
                "fricción al quince",
                contexto = contexto(conectado = false),
            ),
        )
        assertFalse(intent.esAplicable)
        assertTrue(intent.mensaje.contains("no lo doy por aplicado"))
    }

    // ------------------------------------------------------------ consultar

    @Test
    fun consultarNoEscribe() {
        val intent = assertIntent<VoiceApplyIntent.Consultar>(
            VoiceApplyPlan.planTexto(
                "¿cuánta fricción tengo?",
                contexto = contexto(actualesVoz = mapOf("friccion" to 15)),
            ),
        )
        assertFalse(intent.escribe)
        assertEquals(mapOf("friccion" to 15), intent.valoresConocidosUi)
        assertEquals(listOf("frictionPercent"), intent.idsSafeApply)
    }

    @Test
    fun consultarFiltroEsSoloLecturaPeroCambiarloEstaProhibido() {
        val consulta = assertIntent<VoiceApplyIntent.Consultar>(
            VoiceApplyPlan.planTexto("¿cuánto filtro tengo?"),
        )
        assertFalse(consulta.escribe)
        assertTrue(consulta.mensaje.contains("solo se puede leer"))

        val cambio = assertIntent<VoiceApplyIntent.Rechazado>(
            VoiceApplyPlan.planTexto("filtro ffb a cuarenta y seis"),
        )
        assertEquals("filtro_solo_lectura", cambio.motivo)
    }

    // ------------------------------------------------------------ prohibidos

    @Test
    fun prohibidosPorVozRechazadosConMensaje() {
        val casos = mapOf(
            "calibra el volante" to "calibracion",
            "recentra el volante" to "recentrado_o_calibracion",
            "restablece todo a valores de fabrica" to "reset_fabrica",
            "actualiza el firmware" to "firmware",
            "pon el modo ble" to "modo_ble",
            "cambia el modo bluetooth" to "modo_ble",
            "pon el modo xbox" to "modo_trabajo",
            "pon el modo pc" to "modo_trabajo",
            "filtro a cuarenta" to "filtro_solo_lectura",
        )
        for ((frase, motivo) in casos) {
            val intent = VoiceApplyPlan.planTexto(frase)
            assertTrue("«$frase» debería rechazarse, fue $intent",
                intent is VoiceApplyIntent.Rechazado)
            assertFalse(intent.esAplicable)
            if (motivo != "recentrado_o_calibracion") {
                assertEquals(motivo, (intent as VoiceApplyIntent.Rechazado).motivo)
            }
        }
    }

    @Test
    fun accionProhibidaConstruidaAManoTambienSeRechaza() {
        val accionFiltro = VoiceAction(
            parametroId = "filtro_ffb",
            nombreCanonico = "Filtro FFB del juego",
            tipo = VoiceActionKind.FIJAR,
            valorObjetivo = 46.0,
            unidad = VoiceUnit.INDICE,
        )
        val intent = assertIntent<VoiceApplyIntent.Rechazado>(
            VoiceApplyPlan.planParametros(
                ParameterVoiceResult.ListoParaAplicar(listOf(accionFiltro), "filtro"),
            ),
        )
        assertEquals("filtro_solo_lectura", intent.motivo)
    }

    @Test
    fun confirmarUnProhibidoColadoNoLoHaceAplicable() {
        val pendiente = VoiceApplyIntent.PendienteConfirmacion(
            intencionPendiente = VoiceApplyIntent.AplicarParametros(
                cambios = listOf(
                    VoiceParamChange(
                        idVoz = "filtro_ffb",
                        idSafeApply = "ffbFilter",
                        nombreCanonico = "Filtro FFB del juego",
                        valorUi = 46,
                    ),
                ),
                requiereConfirmacion = true,
                mensaje = "filtro",
            ),
            pregunta = "¿Seguro?",
            motivos = listOf("prueba"),
        )
        val intent = VoiceApplyPlan.confirmar(pendiente, VoiceConfirmationAnswer.SI)
        assertTrue(intent is VoiceApplyIntent.Rechazado)
        assertFalse(intent.esAplicable)
    }

    // --------------------------------------------------------- más duro/blando

    @Test
    fun masDuroPasosSobreFfbLeido() {
        val poco = assertIntent<VoiceApplyIntent.AjustarDureza>(
            VoiceApplyPlan.planTexto(
                "más duro un poco",
                contexto = contexto(actualesVoz = mapOf("ffb_juego" to 70)),
            ),
        )
        assertEquals(VoiceHardnessStep.UN_POCO, poco.paso)
        assertEquals(73, poco.ffbObjetivoUi)
        assertEquals(3, poco.deltaPuntos)
        assertTrue(poco.esAplicable)
        assertEquals(mapOf("gameFfbPercent" to 73), poco.targetSafeApply)
        assertEquals(73.0 / 70.0, poco.multiplicador!!, 1e-9)

        val normal = assertIntent<VoiceApplyIntent.AjustarDureza>(
            VoiceApplyPlan.planTexto(
                "más duro",
                contexto = contexto(actualesVoz = mapOf("ffb_juego" to 70)),
            ),
        )
        assertEquals(75, normal.ffbObjetivoUi)

        val mucho = assertIntent<VoiceApplyIntent.AjustarDureza>(
            VoiceApplyPlan.planTexto(
                "mucho más duro",
                contexto = contexto(actualesVoz = mapOf("ffb_juego" to 70)),
            ),
        )
        assertEquals(VoiceHardnessStep.MUCHO, mucho.paso)
        assertEquals(80, mucho.ffbObjetivoUi)

        val blando = assertIntent<VoiceApplyIntent.AjustarDureza>(
            VoiceApplyPlan.planTexto(
                "más blando mucho",
                contexto = contexto(actualesVoz = mapOf("ffb_juego" to 70)),
            ),
        )
        assertEquals(60, blando.ffbObjetivoUi)
        assertEquals(-10, blando.deltaPuntos)
    }

    @Test
    fun masDuroSinLecturaPideLeerPrimero() {
        val intent = assertIntent<VoiceApplyIntent.NecesitaLecturaPrevia>(
            VoiceApplyPlan.planTexto("más duro"),
        )
        assertEquals(listOf("gameFfbPercent"), intent.idsSafeApply)
        assertFalse(intent.esAplicable)
    }

    @Test
    fun masDuroSaturadoEnCienNoEscribe() {
        val intent = assertIntent<VoiceApplyIntent.Saturado>(
            VoiceApplyPlan.planTexto(
                "más duro",
                contexto = contexto(actualesVoz = mapOf("ffb_juego" to 100)),
            ),
        )
        assertFalse(intent.esAplicable)
        assertTrue(intent.mensaje.contains("saturar"))
        assertTrue(intent.mensaje.contains("no escribo nada"))
    }

    @Test
    fun masDuroQuePasariaDeCienOfreceElTopeTrasSi() {
        val pendiente = assertIntent<VoiceApplyIntent.PendienteConfirmacion>(
            VoiceApplyPlan.planTexto(
                "más duro",
                contexto = contexto(actualesVoz = mapOf("ffb_juego" to 98)),
            ),
        )
        assertTrue(pendiente.pregunta.contains("103"))
        assertTrue(pendiente.pregunta.contains("100"))
        val confirmado = assertIntent<VoiceApplyIntent.AjustarDureza>(
            VoiceApplyPlan.confirmar(pendiente, VoiceConfirmationAnswer.SI),
        )
        assertEquals(100, confirmado.ffbObjetivoUi)
        assertTrue(confirmado.esAplicable)
    }

    @Test
    fun masDuroOffsetAcumuladoFueraDeRangoConfirma() {
        val pendiente = assertIntent<VoiceApplyIntent.PendienteConfirmacion>(
            VoiceApplyPlan.planMasDuroBlando(
                VoiceHardnessDirection.MAS_DURO,
                VoiceHardnessStep.NORMAL,
                VoiceApplyContext(
                    ffbActualUi = 70,
                    offsetDurezaActualPuntos = 18,
                ),
            ),
        )
        val dureza = pendiente.intencionPendiente as VoiceApplyIntent.AjustarDureza
        assertEquals(23, dureza.offsetPedidoPuntos)
        assertEquals(20, dureza.offsetNuevoPuntos)
    }

    // --------------------------------------------------------------- deshacer

    @Test
    fun deshacerConYSinSnapshot() {
        val intent = assertIntent<VoiceApplyIntent.Deshacer>(
            VoiceApplyPlan.planTexto(
                "deshaz eso",
                contexto = VoiceApplyContext(hayDeshacer = true),
            ),
        )
        assertTrue(intent.esAplicable)

        val sinNada = assertIntent<VoiceApplyIntent.Rechazado>(
            VoiceApplyPlan.planTexto(
                "deshaz eso",
                contexto = VoiceApplyContext(hayDeshacer = false),
            ),
        )
        assertEquals("nada_que_deshacer", sinNada.motivo)
    }

    @Test
    fun guardarAyudaYCancelarNoEscriben() {
        assertTrue(
            VoiceApplyPlan.planTexto("guarda mi ajuste")
                is VoiceApplyIntent.Informativo
        )
        assertTrue(
            VoiceApplyPlan.planTexto("ayuda") is VoiceApplyIntent.Informativo
        )
        val cancelado = VoiceApplyPlan.planTexto("cancela")
        assertTrue(cancelado is VoiceApplyIntent.Cancelado)
        assertFalse(cancelado.escribe)
    }

    // ----------------------------------------------------------------- coches

    private fun entry(id: String, game: CarGame, nombre: String) = CarVoiceEntry(
        id = id,
        game = game,
        canonicalAliasEs = nombre,
        spokenConfirmationEs = "$nombre, de ${if (game == CarGame.ACC) "Competizione" else "Assetto Corsa"}",
    )

    private fun perfilCompleto() = VoiceCarProfileTarget(
        perfilId = "ac:ferrari-f40",
        nombreEs = "Ferrari F40",
        juego = CarGame.AC,
        valoresUiPorIdSafeApply = mapOf(
            "steeringAngleDegreesTotal" to 900,
            "gameFfbPercent" to 100,
            "maximumTorquePercent" to 100,
            "naturalInertia" to 300,
            "damperPercent" to 20,
            "frictionPercent" to 15,
            "eqBand1" to 130,
            // B6-1: un perfil nunca trae safeDriving/ffbReversed.
        ),
        excluidosInformativos = listOf("filtro FFB 46 (solo lectura)"),
    )

    @Test
    fun cocheAmbiguoPreguntaYNuncaAdivina() {
        val opciones = listOf(
            entry("ac:mclaren-570s", CarGame.AC, "McLaren 570S"),
            entry("acc:mclaren-570s-gt4", CarGame.ACC, "McLaren 570S GT4"),
        )
        val intent = assertIntent<VoiceApplyIntent.PreguntarCoches>(
            VoiceApplyPlan.planCoche(
                CarVoiceResult.NeedsDisambiguation(
                    options = opciones,
                    promptEs = "¿De Assetto Corsa o de Competizione?",
                    totalCandidates = 2,
                ),
                perfil = null,
            ),
        )
        assertFalse(intent.esAplicable)
        assertEquals(2, intent.opciones.size)

        val noEncontrado = VoiceApplyPlan.planCoche(
            CarVoiceResult.NotFound("No lo he reconocido."),
            perfil = null,
        )
        assertTrue(noEncontrado is VoiceApplyIntent.NoEntendido)
        assertFalse(noEncontrado.esAplicable)
    }

    @Test
    fun perfilCompletoEsCambioGrandeYExigeSi() {
        val coche = entry("ac-ferrari-f40", CarGame.AC, "Ferrari F40")
        val pendiente = assertIntent<VoiceApplyIntent.PendienteConfirmacion>(
            VoiceApplyPlan.planCoche(
                CarVoiceResult.Resolved(coche),
                perfil = perfilCompleto(),
                contexto = contexto(
                    actualesSafe = mapOf(
                        "steeringAngleDegreesTotal" to 900,
                        "gameFfbPercent" to 70,
                    ),
                ),
            ),
        )
        assertFalse(pendiente.esAplicable)
        assertTrue(pendiente.motivos.any { it.contains("parámetros a la vez") })
        assertTrue(pendiente.pregunta.contains("Ferrari F40"))
        assertTrue(pendiente.pregunta.contains("solo informativo"))

        val confirmado = assertIntent<VoiceApplyIntent.AplicarPerfilCoche>(
            VoiceApplyPlan.confirmar(pendiente, VoiceConfirmationAnswer.SI),
        )
        assertTrue(confirmado.esAplicable)
        assertEquals(100, confirmado.targetSafeApply["gameFfbPercent"])
        assertEquals(300, confirmado.targetSafeApply["naturalInertia"])
        assertFalse(confirmado.targetSafeApply.containsKey("ffbFilter"))
        assertFalse(confirmado.targetSafeApply.containsKey("ffbReversed"))
        assertFalse(confirmado.targetSafeApply.containsKey("safeDriving"))
    }

    @Test
    fun perfilPequenoSinRiesgoAplicaDirecto() {
        val coche = entry("ac-ferrari-f40", CarGame.AC, "Ferrari F40")
        val perfil = VoiceCarProfileTarget(
            perfilId = "ac:ferrari-f40",
            nombreEs = "Ferrari F40",
            juego = CarGame.AC,
            valoresUiPorIdSafeApply = mapOf(
                "steeringAngleDegreesTotal" to 900,
                "gameFfbPercent" to 70,
            ),
        )
        val intent = assertIntent<VoiceApplyIntent.AplicarPerfilCoche>(
            VoiceApplyPlan.planCoche(
                CarVoiceResult.Resolved(coche),
                perfil = perfil,
                contexto = contexto(
                    actualesSafe = mapOf(
                        "steeringAngleDegreesTotal" to 900,
                        "gameFfbPercent" to 60,
                    ),
                ),
            ),
        )
        assertTrue(intent.esAplicable)
    }

    @Test
    fun perfilSinCargarONoCoincidenteOConFiltroSeRechaza() {
        val coche = entry("ac-ferrari-f40", CarGame.AC, "Ferrari F40")

        val sinPerfil = assertIntent<VoiceApplyIntent.Rechazado>(
            VoiceApplyPlan.planCoche(CarVoiceResult.Resolved(coche), perfil = null),
        )
        assertEquals("perfil_no_cargado", sinPerfil.motivo)

        val otro = perfilCompleto().copy(perfilId = "acc:ferrari-f40", juego = CarGame.ACC)
        val noCoincide = assertIntent<VoiceApplyIntent.Rechazado>(
            VoiceApplyPlan.planCoche(CarVoiceResult.Resolved(coche), perfil = otro),
        )
        assertEquals("perfil_no_coincide", noCoincide.motivo)

        val conFiltro = perfilCompleto().copy(
            valoresUiPorIdSafeApply = perfilCompleto().valoresUiPorIdSafeApply +
                ("ffbFilter" to 46),
        )
        val rechazado = assertIntent<VoiceApplyIntent.Rechazado>(
            VoiceApplyPlan.planCoche(CarVoiceResult.Resolved(coche), perfil = conFiltro),
        )
        assertEquals("perfil_id_no_permitido", rechazado.motivo)
        assertFalse(rechazado.esAplicable)
    }

    @Test
    fun perfilConInvertirOProteccionSeRechazaEntero() {
        // B6-1 regresión: antes el fixture de perfil traía ambos
        // interruptores y el plan los dejaba pasar con la confirmación
        // genérica del perfil.
        val coche = entry("ac-ferrari-f40", CarGame.AC, "Ferrari F40")
        for (idProtegido in listOf("ffbReversed", "safeDriving")) {
            val conInterruptor = perfilCompleto().copy(
                valoresUiPorIdSafeApply =
                    perfilCompleto().valoresUiPorIdSafeApply + (idProtegido to 1),
            )
            val rechazado = assertIntent<VoiceApplyIntent.Rechazado>(
                VoiceApplyPlan.planCoche(
                    CarVoiceResult.Resolved(coche), perfil = conInterruptor,
                ),
            )
            assertEquals("perfil_interruptor_protegido", rechazado.motivo)
            assertFalse(rechazado.esAplicable)
        }
    }

    @Test
    fun respuestaDesambiguacionCoche() {
        val opciones = listOf(
            entry("ac-ferrari-f40", CarGame.AC, "Ferrari F40"),
            entry("acc-ferrari-296-gt3", CarGame.ACC, "Ferrari 296 GT3"),
        )
        val perfiles = mapOf(
            "ac:ferrari-f40" to perfilCompleto(),
            "acc:ferrari-296-gt3" to VoiceCarProfileTarget(
                perfilId = "acc:ferrari-296-gt3",
                nombreEs = "Ferrari 296 GT3",
                juego = CarGame.ACC,
                valoresUiPorIdSafeApply = mapOf("gameFfbPercent" to 70),
            ),
        )
        fun provider(e: CarVoiceEntry) = perfiles[e.id.replaceFirst("-", ":")]

        val elegido = VoiceApplyPlan.planRespuestaCoche(
            "de competizione", opciones, ::provider,
            contexto = contexto(actualesSafe = mapOf("gameFfbPercent" to 60)),
        )
        val aplicar = assertIntent<VoiceApplyIntent.AplicarPerfilCoche>(elegido)
        assertEquals("acc:ferrari-296-gt3", aplicar.perfil.perfilId)

        val sinCasar = VoiceApplyPlan.planRespuestaCoche(
            "el rojo", opciones, ::provider,
        )
        assertTrue(sinCasar is VoiceApplyIntent.PreguntarCoches)
        assertFalse(sinCasar.esAplicable)
    }
}
