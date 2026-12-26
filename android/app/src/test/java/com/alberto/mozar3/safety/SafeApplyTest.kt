package com.alberto.mozar3.safety

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

/**
 * Tests de [SafeApply] con transporte falso (informe 14-seguridad.md §pruebas).
 * Sin BLE ni hardware: el falso guarda valores en memoria y permite inyectar
 * fallos de lectura/ack, escrituras que no se aplican y desconexiones.
 */
class SafeApplyTest {

    // ------------------------------------------------------------ falso

    private class FakeTransport(
        initial: Map<String, Int>,
    ) : ParameterTransport {
        val values = initial.toMutableMap()
        var connected = true
        val writes = mutableListOf<Pair<String, Int>>()
        val attempts = mutableMapOf<String, Int>()
        val failReads = mutableSetOf<String>()

        /** Si devuelve true, la escritura no da ack (timeout). */
        var failWriteIf: (String, Int) -> Boolean = { _, _ -> false }

        /** Si devuelve true, da ack pero no guarda el valor (verificación falla). */
        var ignoreWriteIf: (String, Int) -> Boolean = { _, _ -> false }

        /** Transformación al guardar, para simular rollback no verificable. */
        var storeTransform: (String, Int) -> Int = { _, v -> v }

        /** Desconectar tras N escrituras con ack. */
        var disconnectAfterWrites: Int? = null
        private var ackedWrites = 0

        override suspend fun read(parameterId: String): Int? =
            if (!connected || parameterId in failReads) null else values[parameterId]

        override suspend fun write(parameterId: String, value: Int): Boolean {
            attempts[parameterId] = (attempts[parameterId] ?: 0) + 1
            if (!connected || failWriteIf(parameterId, value)) return false
            writes += parameterId to value
            if (!ignoreWriteIf(parameterId, value)) {
                values[parameterId] = storeTransform(parameterId, value)
            }
            ackedWrites++
            if (disconnectAfterWrites == ackedWrites) connected = false
            return true
        }

        override fun isConnected(): Boolean = connected
    }

    private val descriptors = mapOf(
        "gameFfbPercent" to ParameterDescriptor(
            "gameFfbPercent", 0, 100, isForcePercent = true,
        ),
        "handProtection" to ParameterDescriptor(
            "handProtection", 0, 1, isHandProtection = true,
        ),
        "ffbReversed" to ParameterDescriptor(
            "ffbReversed", 0, 1, orderGroup = OrderGroup.INVERT_FFB,
            risk = Risk.HIGH,
        ),
        "angleLimitDegrees" to ParameterDescriptor(
            "angleLimitDegrees", 180, 900,
            orderGroup = OrderGroup.ANGLE_LIMIT, isAngleDegreesTotal = true,
        ),
        "frictionPercent" to ParameterDescriptor(
            "frictionPercent", 0, 100, orderGroup = OrderGroup.MECHANICS,
        ),
        "eqBand1" to ParameterDescriptor(
            "eqBand1", 0, 260, orderGroup = OrderGroup.EQUALIZER_CURVE,
        ),
        "ffbFilter" to ParameterDescriptor(
            "ffbFilter", 26, 46, commandConfirmed = false,
        ),
    )

    private fun safeApply(
        transport: FakeTransport,
        config: Config = Config(writesEnabled = true, angleSemanticsConfirmed = true),
        confirmer: (suspend (ConfirmationRequest) -> Boolean)? = { true },
    ) = SafeApply(transport, descriptors, config, confirmer)

    private fun <T> runBlockingTest(block: suspend () -> T): T {
        var outcome: Result<T>? = null
        val latch = CountDownLatch(1)
        block.startCoroutine(
            Continuation(EmptyCoroutineContext) { result ->
                outcome = result
                latch.countDown()
            },
        )
        latch.await()
        return outcome!!.getOrThrow()
    }

    // ------------------------------------------------------------ casos

    @Test
    fun soloLecturaRechazaSinEscribir() = runBlockingTest {
        val transport = FakeTransport(mapOf("frictionPercent" to 10))
        val result = safeApply(transport, Config(writesEnabled = false))
            .apply(mapOf("frictionPercent" to 20), "prueba")
        assertTrue(result is ApplyResult.Rejected)
        assertTrue(transport.writes.isEmpty())
        assertEquals(10, transport.values["frictionPercent"])
    }

    @Test
    fun sinConexionRechazaSinEscribir() = runBlockingTest {
        val transport = FakeTransport(mapOf("frictionPercent" to 10)).apply { connected = false }
        val result = safeApply(transport).apply(mapOf("frictionPercent" to 20), "prueba")
        assertTrue(result is ApplyResult.Rejected)
        assertTrue(transport.writes.isEmpty())
    }

    @Test
    fun snapshotIncompletoAbortaConCeroEscrituras() = runBlockingTest {
        val transport = FakeTransport(
            mapOf("gameFfbPercent" to 80, "frictionPercent" to 10),
        ).apply { failReads += "frictionPercent" }
        val result = safeApply(transport).apply(
            mapOf("gameFfbPercent" to 60, "frictionPercent" to 20), "prueba",
        )
        assertTrue(result is ApplyResult.Rejected)
        assertTrue(transport.writes.isEmpty())
        assertEquals(80, transport.values["gameFfbPercent"])
    }

    @Test
    fun diffVacioYaAplicadoSinEscribir() = runBlockingTest {
        val transport = FakeTransport(mapOf("frictionPercent" to 10))
        val result = safeApply(transport).apply(mapOf("frictionPercent" to 10), "prueba")
        assertTrue(result is ApplyResult.AlreadyApplied)
        assertTrue(transport.writes.isEmpty())
    }

    @Test
    fun aplicadoVerificadoConOrdenSeguro() = runBlockingTest {
        // Protección ON primero, bajada de fuerza después, mecánica al final.
        val transport = FakeTransport(
            mapOf("handProtection" to 0, "gameFfbPercent" to 80, "frictionPercent" to 10),
        )
        val result = safeApply(transport).apply(
            mapOf("frictionPercent" to 20, "gameFfbPercent" to 50, "handProtection" to 1),
            "prueba", ApplyOrigin.EXPLICIT_CONFIRMED,
        )
        assertTrue(result is ApplyResult.Applied)
        assertEquals(
            listOf("handProtection", "gameFfbPercent", "frictionPercent"),
            transport.writes.map { it.first },
        )
        assertEquals(50, transport.values["gameFfbPercent"])
        assertEquals(
            mapOf("handProtection" to 0, "gameFfbPercent" to 80, "frictionPercent" to 10),
            (result as ApplyResult.Applied).snapshotBefore,
        )
        assertTrue(result.reports.all { it.outcome == ParamOutcome.OK })
    }

    @Test
    fun subidaDeFuerzaYDesactivarProteccionConfirmanYVanAlFinal() = runBlockingTest {
        val transport = FakeTransport(
            mapOf("handProtection" to 1, "gameFfbPercent" to 50, "frictionPercent" to 10),
        )
        var request: ConfirmationRequest? = null
        val result = safeApply(transport, confirmer = { request = it; true }).apply(
            mapOf("handProtection" to 0, "gameFfbPercent" to 90, "frictionPercent" to 20),
            "drift", ApplyOrigin.EXPLICIT_CONFIRMED,
        )
        assertTrue(result is ApplyResult.Applied)
        assertTrue(request!!.reasons.any { it.contains("protección") })
        assertTrue(request!!.reasons.any { it.contains("fuerza sube") })
        // Mecánica, subida de fuerza y desactivar protección lo último.
        assertEquals(
            listOf("frictionPercent", "gameFfbPercent", "handProtection"),
            transport.writes.map { it.first },
        )
    }

    @Test
    fun sinConfirmacionNoEscribe() = runBlockingTest {
        val transport = FakeTransport(mapOf("gameFfbPercent" to 50))
        val result = safeApply(transport, confirmer = null)
            .apply(mapOf("gameFfbPercent" to 90), "prueba")
        assertTrue(result is ApplyResult.NotConfirmed)
        assertTrue(transport.writes.isEmpty())
        assertEquals(50, transport.values["gameFfbPercent"])
    }

    @Test
    fun confirmacionDenegadaNoEscribe() = runBlockingTest {
        val transport = FakeTransport(mapOf("handProtection" to 1))
        val result = safeApply(transport, confirmer = { false })
            .apply(
                mapOf("handProtection" to 0), "prueba",
                ApplyOrigin.EXPLICIT_CONFIRMED,
            )
        assertTrue(result is ApplyResult.NotConfirmed)
        assertTrue(transport.writes.isEmpty())
    }

    @Test
    fun genericoNuncaEscribeInvertirNiProteccionYExplicitoConfirma() =
        runBlockingTest {
            // B6-1: un perfil/preset/lote genérico que traiga los
            // interruptores se rechaza entero, sin escribir ni el resto.
            val transport = FakeTransport(
                mapOf(
                    "ffbReversed" to 0, "handProtection" to 1,
                    "frictionPercent" to 10,
                ),
            )
            val generico = safeApply(transport).apply(
                mapOf(
                    "frictionPercent" to 20, "ffbReversed" to 1,
                    "handProtection" to 0,
                ),
                "perfil",
            )
            assertTrue(generico is ApplyResult.Rejected)
            assertTrue(transport.writes.isEmpty())
            assertEquals(0, transport.values["ffbReversed"])
            assertEquals(1, transport.values["handProtection"])
            assertEquals(10, transport.values["frictionPercent"])

            // Explícito sin confirmer: no escribe (confirmación siempre,
            // también al activar la protección o desactivar invertir).
            val sinConfirmar = safeApply(transport, confirmer = null).apply(
                mapOf("ffbReversed" to 1), "invertir",
                ApplyOrigin.EXPLICIT_CONFIRMED,
            )
            assertTrue(sinConfirmar is ApplyResult.NotConfirmed)
            assertTrue(transport.writes.isEmpty())

            var request: ConfirmationRequest? = null
            val confirmado = safeApply(
                transport, confirmer = { request = it; true },
            ).apply(
                mapOf("ffbReversed" to 1), "invertir",
                ApplyOrigin.EXPLICIT_CONFIRMED,
            )
            assertTrue(confirmado is ApplyResult.Applied)
            assertTrue(request!!.reasons.any { it.contains("invertir FFB") })
            assertEquals(1, transport.values["ffbReversed"])
        }

    @Test
    fun listaNegraRechazaTodoElConjunto() = runBlockingTest {
        val transport = FakeTransport(mapOf("frictionPercent" to 10))
        val result = safeApply(transport).apply(
            mapOf("frictionPercent" to 20, "calibrateBase" to 1), "prueba",
        )
        assertTrue(result is ApplyResult.Rejected)
        assertTrue(transport.writes.isEmpty())
        assertEquals(10, transport.values["frictionPercent"])
    }

    @Test
    fun fueraDeRangoDesconocidoYSinComandoRechazanSinRecortar() = runBlockingTest {
        val transport = FakeTransport(
            mapOf("frictionPercent" to 10, "ffbFilter" to 46),
        )
        val apply = safeApply(transport)
        assertTrue(apply.apply(mapOf("frictionPercent" to 150), "x") is ApplyResult.Rejected)
        assertTrue(apply.apply(mapOf("noExiste" to 1), "x") is ApplyResult.Rejected)
        // Filtro FFB: existe en presets pero sin comando confirmado.
        assertTrue(apply.apply(mapOf("ffbFilter" to 40), "x") is ApplyResult.Rejected)
        assertTrue(transport.writes.isEmpty())
    }

    @Test
    fun anguloSinSemanticaConfirmadaExigeConfirmacion() = runBlockingTest {
        val transport = FakeTransport(mapOf("angleLimitDegrees" to 900))
        val result = safeApply(
            transport,
            Config(writesEnabled = true, angleSemanticsConfirmed = false),
            confirmer = null,
        ).apply(mapOf("angleLimitDegrees" to 540), "prueba")
        assertTrue(result is ApplyResult.NotConfirmed)
        assertTrue(transport.writes.isEmpty())
    }

    @Test
    fun falloDeAckEnSegundoParametroRollbackVerificado() = runBlockingTest {
        val transport = FakeTransport(
            mapOf("gameFfbPercent" to 80, "frictionPercent" to 10),
        ).apply {
            // Falla solo al escribir el valor destino de fricción; el
            // snapshot del rollback sí se puede restaurar.
            failWriteIf = { id, value -> id == "frictionPercent" && value == 20 }
        }
        val result = safeApply(transport).apply(
            mapOf("gameFfbPercent" to 60, "frictionPercent" to 20), "prueba",
        )
        assertTrue(result is ApplyResult.RolledBack)
        assertEquals(80, transport.values["gameFfbPercent"])
        assertEquals(10, transport.values["frictionPercent"])
        // Un reintento como máximo: 2 intentos en total para fricción destino.
        assertTrue((transport.attempts["frictionPercent"] ?: 0) >= 2)
    }

    @Test
    fun reintentoUnicoRecuperaAckPerdido() = runBlockingTest {
        var firstAttempt = true
        val transport = FakeTransport(mapOf("frictionPercent" to 10)).apply {
            failWriteIf = { id, _ ->
                if (id == "frictionPercent" && firstAttempt) {
                    firstAttempt = false
                    true
                } else {
                    false
                }
            }
        }
        val result = safeApply(transport).apply(mapOf("frictionPercent" to 20), "prueba")
        assertTrue(result is ApplyResult.Applied)
        assertEquals(2, transport.attempts["frictionPercent"])
        assertEquals(20, transport.values["frictionPercent"])
    }

    @Test
    fun verificacionConValorDistintoRollback() = runBlockingTest {
        val transport = FakeTransport(
            mapOf("gameFfbPercent" to 80, "frictionPercent" to 10),
        ).apply {
            // Ack pero no aplica el destino: la lectura de vuelta no coincide.
            ignoreWriteIf = { id, value -> id == "frictionPercent" && value == 20 }
        }
        val result = safeApply(transport).apply(
            mapOf("gameFfbPercent" to 60, "frictionPercent" to 20), "prueba",
        )
        assertTrue(result is ApplyResult.RolledBack)
        assertEquals(80, transport.values["gameFfbPercent"])
        assertEquals(10, transport.values["frictionPercent"])
        assertTrue(
            (result as ApplyResult.RolledBack).reports.any {
                it.parameterId == "frictionPercent" && it.outcome == ParamOutcome.VALUE_MISMATCH
            },
        )
    }

    @Test
    fun rollbackNoVerificableBloqueaLaSesion() = runBlockingTest {
        val transport = FakeTransport(mapOf("frictionPercent" to 10)).apply {
            // Guarda siempre otro valor: ni aplicar ni rollback verifican.
            storeTransform = { id, value -> if (id == "frictionPercent") value + 5 else value }
        }
        val apply = safeApply(transport)
        val result = apply.apply(mapOf("frictionPercent" to 20), "prueba")
        assertTrue(result is ApplyResult.NeedsOfficialApp)
        assertTrue(apply.blockedUntilOfficialCheck)

        val writesBefore = transport.writes.size
        val second = apply.apply(mapOf("frictionPercent" to 30), "otra")
        assertTrue(second is ApplyResult.Rejected)
        assertEquals(writesBefore, transport.writes.size)
    }

    @Test
    fun desconexionAMitadPartialUnknown() = runBlockingTest {
        val transport = FakeTransport(
            mapOf("handProtection" to 0, "frictionPercent" to 10),
        ).apply { disconnectAfterWrites = 1 }
        val result = safeApply(transport).apply(
            mapOf("handProtection" to 1, "frictionPercent" to 20), "prueba",
            ApplyOrigin.EXPLICIT_CONFIRMED,
        )
        assertTrue(result is ApplyResult.PartialUnknown)
        assertEquals(
            listOf("handProtection"),
            (result as ApplyResult.PartialUnknown).writtenSoFar.map { it.parameterId },
        )
    }

    @Test
    fun undoRestauraExactamenteElEstadoAnterior() = runBlockingTest {
        val transport = FakeTransport(
            mapOf("gameFfbPercent" to 80, "frictionPercent" to 10),
        )
        val apply = safeApply(transport)
        val applied = apply.apply(
            mapOf("gameFfbPercent" to 60, "frictionPercent" to 25), "prueba",
        )
        assertTrue(applied is ApplyResult.Applied)

        val undone = apply.undo()
        assertTrue(undone is ApplyResult.Applied)
        assertEquals(80, transport.values["gameFfbPercent"])
        assertEquals(10, transport.values["frictionPercent"])

        // Segundo deshacer: ya no hay snapshot.
        assertTrue(apply.undo() is ApplyResult.Rejected)
    }

    @Test
    fun undoSinAplicacionPreviaRechaza() = runBlockingTest {
        val transport = FakeTransport(mapOf("frictionPercent" to 10))
        assertTrue(safeApply(transport).undo() is ApplyResult.Rejected)
        assertTrue(transport.writes.isEmpty())
    }

    // ------------------------------------------- lista negra por tokens

    @Test
    fun listaNegraNoBloqueaAnguloNiSubcadenasInocentes() {
        // Regresión B2: «ota» dentro de «Total» bloqueaba la lectura de
        // ángulo en el R3 real de Alberto (13/14 valores leídos).
        assertFalse(Blacklist.isBlacklisted("steeringAngleDegreesTotal"))
        assertFalse(Blacklist.isBlacklisted("gameSteeringAngleDegreesTotal"))
        assertFalse(Blacklist.isBlacklisted("base_angle_max"))
        assertFalse(Blacklist.isBlacklisted("angleLimitDegrees"))
        // Otras subcadenas inocentes de tokens prohibidos.
        assertFalse(Blacklist.isBlacklisted("rotationSpeed"))
        assertFalse(Blacklist.isBlacklisted("totalTorquePercent"))
        assertFalse(Blacklist.isBlacklisted("recentProfile"))
        assertFalse(Blacklist.isBlacklisted("gameFfbPercent"))
        assertFalse(Blacklist.isBlacklisted("base_max_torque"))
    }

    @Test
    fun listaNegraBloqueaOtaResetFirmwareYModos() {
        // ota solo como token completo.
        assertTrue(Blacklist.isBlacklisted("ota"))
        assertTrue(Blacklist.isBlacklisted("otaUpdate"))
        assertTrue(Blacklist.isBlacklisted("update_ota"))
        assertTrue(Blacklist.isBlacklisted("OTAUpdate"))
        // reset / firmware como token.
        assertTrue(Blacklist.isBlacklisted("reset"))
        assertTrue(Blacklist.isBlacklisted("factoryReset"))
        assertTrue(Blacklist.isBlacklisted("reset_mcu"))
        assertTrue(Blacklist.isBlacklisted("firmware"))
        assertTrue(Blacklist.isBlacklisted("firmwareUpdate"))
        // Pares ble/work/usb + mode, camelCase y snake_case.
        assertTrue(Blacklist.isBlacklisted("bleMode"))
        assertTrue(Blacklist.isBlacklisted("ble_mode"))
        assertTrue(Blacklist.isBlacklisted("workMode"))
        assertTrue(Blacklist.isBlacklisted("usb_mode"))
        // torque + unlock.
        assertTrue(Blacklist.isBlacklisted("torqueUnlock"))
        assertTrue(Blacklist.isBlacklisted("torque_unlock"))
        // Prefijos de token: calibración y recentrado.
        assertTrue(Blacklist.isBlacklisted("calibrateBase"))
        assertTrue(Blacklist.isBlacklisted("calibration_pedals"))
        assertTrue(Blacklist.isBlacklisted("recentrado"))
        assertTrue(Blacklist.isBlacklisted("recentrarVolante"))
        // Identidad/serie/bootloader.
        assertTrue(Blacklist.isBlacklisted("serialNumber"))
        assertTrue(Blacklist.isBlacklisted("bootloader"))
    }
}
