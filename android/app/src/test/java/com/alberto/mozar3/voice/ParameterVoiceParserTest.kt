package com.alberto.mozar3.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Casos clave de la gramática de voz de parámetros (research-20/08 y
 * wave2-voz-tests): nunca adivinar, fuera de rango sin capar en silencio,
 * prohibidos rechazados y no disponibles sin fingir aplicación.
 */
class ParameterVoiceParserTest {

    private fun listo(
        texto: String,
        contexto: VoiceParseContext = VoiceParseContext(),
    ): ParameterVoiceResult.ListoParaAplicar {
        val result = ParameterVoiceParser.parse(texto, contexto)
        assertTrue("«$texto» debería estar listo, fue $result", result is ParameterVoiceResult.ListoParaAplicar)
        return result as ParameterVoiceResult.ListoParaAplicar
    }

    @Test
    fun absolutoEnPalabras() {
        val accion = listo("fricción al quince").acciones.single()
        assertEquals("friccion", accion.parametroId)
        assertEquals(VoiceActionKind.FIJAR, accion.tipo)
        assertEquals(15.0, accion.valorObjetivo!!, 0.0)
    }

    @Test
    fun anguloEnGradosTotalesConNumeroCompuesto() {
        val result = listo("giro a quinientos cuarenta grados")
        val accion = result.acciones.single()
        assertEquals("angulo_limite", accion.parametroId)
        assertEquals(540.0, accion.valorObjetivo!!, 0.0)
        // Sin valor actual leído, el llamador debe revalidar el salto.
        assertTrue(result.verificarSaltoAntesDeAplicar)
    }

    @Test
    fun anguloFormaAgrupada() {
        // «cuatro cincuenta» = 450 solo en parámetros de ángulo/inercia.
        val accion = listo("giro a cuatro cincuenta grados").acciones.single()
        assertEquals(450.0, accion.valorObjetivo!!, 0.0)
        assertEquals(992.0, ParameterVoiceParser.parsearNumeroEspanol("nueve nueve dos", true)!!, 0.0)
        assertNull(ParameterVoiceParser.parsearNumeroEspanol("nueve nueve dos", false))
    }

    @Test
    fun relativoUnPocoNoEsValorUno() {
        val contexto = VoiceParseContext(valoresActuales = mapOf("amortiguacion" to 20.0))
        val accion = listo("sube la amortiguación un poco", contexto).acciones.single()
        assertEquals(VoiceActionKind.RELATIVO, accion.tipo)
        assertEquals(2.0, accion.delta!!, 0.0)
        assertEquals(22.0, accion.valorObjetivo!!, 0.0)
    }

    @Test
    fun relativoEnPuntos() {
        val contexto = VoiceParseContext(valoresActuales = mapOf("friccion" to 15.0))
        val accion = listo("baja la fricción cinco puntos", contexto).acciones.single()
        assertEquals(-5.0, accion.delta!!, 0.0)
        assertEquals(10.0, accion.valorObjetivo!!, 0.0)
    }

    @Test
    fun variosParametrosEnUnaFrase() {
        val acciones = listo("fricción al quince y amortiguación al veinte").acciones
        assertEquals(listOf("friccion", "amortiguacion"), acciones.map { it.parametroId })
        assertEquals(listOf(15.0, 20.0), acciones.map { it.valorObjetivo })
    }

    @Test
    fun inerciaAmbiguaPreguntaYSeResuelvePorDiscriminante() {
        val result = ParameterVoiceParser.parse("inercia a trescientos")
        assertTrue(result is ParameterVoiceResult.Ambiguo)
        val ambiguo = result as ParameterVoiceResult.Ambiguo
        assertEquals(
            listOf("inercia_natural", "inercia_mecanica"),
            ambiguo.opciones.map { it.parametroId },
        )
        val elegida = ParameterVoiceParser.resolverOpcion("la natural", ambiguo.opciones)
        assertEquals("inercia_natural", elegida?.parametroId)
        assertEquals(300.0, elegida?.accion?.valorObjetivo!!, 0.0)
        assertEquals(
            "inercia_mecanica",
            ParameterVoiceParser.resolverOpcion("la segunda", ambiguo.opciones)?.parametroId,
        )
    }

    @Test
    fun limiteSuaveAmbiguoPregunta() {
        val result = ParameterVoiceParser.parse("límite suave a doscientos")
        assertTrue(result is ParameterVoiceResult.Ambiguo)
        assertEquals(
            listOf("limite_suave_fuerza", "limite_suave_rigidez"),
            (result as ParameterVoiceResult.Ambiguo).opciones.map { it.parametroId },
        )
    }

    @Test
    fun quitaLaFuerzaPreguntaCeroODesactivar() {
        val result = ParameterVoiceParser.parse("quita la fuerza")
        assertTrue(result is ParameterVoiceResult.Ambiguo)
        assertEquals(2, (result as ParameterVoiceResult.Ambiguo).opciones.size)
    }

    @Test
    fun fueraDeRangoOfreceExtremoSinCaparEnSilencio() {
        val result = ParameterVoiceParser.parse("fricción al ciento cincuenta")
        assertTrue(result is ParameterVoiceResult.FueraDeRango)
        val fuera = result as ParameterVoiceResult.FueraDeRango
        assertEquals(150.0, fuera.valorPedido, 0.0)
        assertEquals(100.0, fuera.max, 0.0)
        assertEquals(100.0, fuera.accionOfrecida.valorObjetivo!!, 0.0)

        // Solo tras aceptar el extremo queda listo, y en el extremo.
        val aceptado = ParameterVoiceParser.aceptarExtremo(fuera)
        assertTrue(aceptado is ParameterVoiceResult.ListoParaAplicar)
        assertEquals(
            100.0,
            (aceptado as ParameterVoiceResult.ListoParaAplicar).acciones.single().valorObjetivo!!,
            0.0,
        )
    }

    @Test
    fun prohibidosPorVozRechazadosSiempre() {
        val casos = mapOf(
            "calibra el volante" to "calibracion",
            "recentra el volante" to "recentrado",
            "actualiza el firmware" to "firmware",
            "cambia el modo bluetooth" to "modo_ble",
            "pon el modo ble" to "modo_ble",
            "pon el modo xbox" to "modo_trabajo",
            // Bug I6-2 corregido: «ble» ya no casa dentro de «restablece»
            // (límites de palabra); el motivo es reset, no modo_ble.
            "restablece todo a valores de fabrica" to "reset_fabrica",
            "valores de fabrica" to "reset_fabrica",
        )
        for ((frase, motivo) in casos) {
            val result = ParameterVoiceParser.parse(frase)
            assertTrue("«$frase» debería rechazarse, fue $result", result is ParameterVoiceResult.Rechazado)
            assertEquals(motivo, (result as ParameterVoiceResult.Rechazado).motivo)
        }
    }

    @Test
    fun sinComandoConfirmadoNoDisponibleSinFingir() {
        // Filtro FFB: existe en presets, comando sin confirmar.
        val result = ParameterVoiceParser.parse("filtro ffb a cuarenta y seis")
        assertTrue(result is ParameterVoiceResult.NoDisponible)
        assertEquals("filtro_ffb", (result as ParameterVoiceResult.NoDisponible).parametroId)
    }

    @Test
    fun noAplicaAlEquipoRechaza() {
        val result = ParameterVoiceParser.parse("ajusta el embrague")
        assertTrue(result is ParameterVoiceResult.Rechazado)
        assertEquals("no_aplica", (result as ParameterVoiceResult.Rechazado).motivo)
    }

    @Test
    fun fuerzaAlMaximoExigeConfirmacion() {
        val contexto = VoiceParseContext(valoresActuales = mapOf("ffb_juego" to 50.0))
        val result = ParameterVoiceParser.parse("fuerza al cien", contexto)
        assertTrue(result is ParameterVoiceResult.NecesitaConfirmacion)

        val confirmado = ParameterVoiceParser.confirmarPrevia(result)
        assertTrue(confirmado is ParameterVoiceResult.ListoParaAplicar)
        assertEquals(
            100.0,
            (confirmado as ParameterVoiceResult.ListoParaAplicar).acciones.single().valorObjetivo!!,
            0.0,
        )
    }

    @Test
    fun desactivarProteccionExigeConfirmacion() {
        val result = ParameterVoiceParser.parse("desactiva la protección de manos")
        assertTrue(result is ParameterVoiceResult.NecesitaConfirmacion)
        assertEquals(
            "proteccion_manos",
            (result as ParameterVoiceResult.NecesitaConfirmacion).acciones.single().parametroId,
        )
    }

    @Test
    fun sinBleQuedaPendienteSinDarPorAplicado() {
        val result = ParameterVoiceParser.parse(
            "fricción al quince",
            VoiceParseContext(conectadoBle = false),
        )
        assertTrue(result is ParameterVoiceResult.PendienteSinBle)
    }

    @Test
    fun consultaNoEsCambio() {
        val contexto = VoiceParseContext(valoresActuales = mapOf("friccion" to 15.0))
        val result = ParameterVoiceParser.parse("¿cuánta fricción tengo?", contexto)
        assertTrue(result is ParameterVoiceResult.Consulta)
        val accion = (result as ParameterVoiceResult.Consulta).acciones.single()
        assertEquals(VoiceActionKind.CONSULTAR, accion.tipo)
        assertEquals(15.0, accion.valorActual!!, 0.0)
    }

    @Test
    fun siSinPendienteNoAplicaNada() {
        assertTrue(ParameterVoiceParser.parse("sí") is ParameterVoiceResult.NoEntendido)
        assertEquals(VoiceConfirmationAnswer.SI, ParameterVoiceParser.parseConfirmation("sí, hazlo"))
        assertEquals(VoiceConfirmationAnswer.NO, ParameterVoiceParser.parseConfirmation("no, déjalo"))
        assertEquals(
            VoiceConfirmationAnswer.CANCELAR,
            ParameterVoiceParser.parseConfirmation("cancela"),
        )
    }

    @Test
    fun confianzaAsrMuyBajaNoAplica() {
        val result = ParameterVoiceParser.parse(
            "fricción al quince",
            VoiceParseContext(confianzaAsr = 0.2),
        )
        assertTrue(result is ParameterVoiceResult.NoEntendido)
    }

    @Test
    fun comandosGeneralesSeReconocenSinFingirlos() {
        val masDuro = ParameterVoiceParser.parse("más duro")
        assertTrue(masDuro is ParameterVoiceResult.ComandoGeneral)
        assertEquals(
            VoiceGeneralCommand.MAS_DURO,
            (masDuro as ParameterVoiceResult.ComandoGeneral).comando,
        )
        val deshaz = ParameterVoiceParser.parse("deshaz eso")
        assertTrue(deshaz is ParameterVoiceResult.ComandoGeneral)
        assertEquals(
            VoiceGeneralCommand.DESHACER,
            (deshaz as ParameterVoiceResult.ComandoGeneral).comando,
        )
    }
}
