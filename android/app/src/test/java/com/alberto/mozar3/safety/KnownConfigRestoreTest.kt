package com.alberto.mozar3.safety

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

/**
 * B6-4: configuración conocida de Alberto + centrado diferido.
 * Sin BLE ni hardware: SafeApply contra transporte falso, igual que
 * [SafeApplyTest]. No se compila/ejecuta en esta fase por instrucción
 * de la oleada; queda para la pasada de build.
 */
class KnownConfigRestoreTest {

    // ------------------------------------------------------------ falso

    private class FakeTransport(
        initial: Map<String, Int>,
    ) : ParameterTransport {
        val values = initial.toMutableMap()
        var connected = true
        val writes = mutableListOf<Pair<String, Int>>()
        val failReads = mutableSetOf<String>()

        override suspend fun read(parameterId: String): Int? =
            if (!connected || parameterId in failReads) null else values[parameterId]

        override suspend fun write(parameterId: String, value: Int): Boolean {
            if (!connected) return false
            writes += parameterId to value
            values[parameterId] = value
            return true
        }

        override fun isConnected(): Boolean = connected
    }

    /** Espejo de los descriptores de MainActivity para estos ids. */
    private val descriptors = listOf(
        ParameterDescriptor("steeringAngleDegreesTotal", 180, 1440,
            OrderGroup.ANGLE_LIMIT, Risk.HIGH, isAngleDegreesTotal = true),
        ParameterDescriptor("gameSteeringAngleDegreesTotal", 180, 1440,
            OrderGroup.GAME_ANGLE, Risk.HIGH, isAngleDegreesTotal = true),
        ParameterDescriptor("gameFfbPercent", 0, 100,
            OrderGroup.OTHER, Risk.MEDIUM, isForcePercent = true),
        ParameterDescriptor("maximumTorquePercent", 50, 100,
            OrderGroup.OTHER, Risk.HIGH, isForcePercent = true),
        ParameterDescriptor("naturalInertia", 0, 500, OrderGroup.MECHANICS),
        ParameterDescriptor("damperPercent", 0, 100, OrderGroup.MECHANICS),
        ParameterDescriptor("frictionPercent", 0, 100, OrderGroup.MECHANICS),
        ParameterDescriptor("maxSteeringSpeed", 10, 200, OrderGroup.MECHANICS),
        ParameterDescriptor("eqBand1", 0, 260, OrderGroup.EQUALIZER_CURVE),
        ParameterDescriptor("eqBand2", 0, 260, OrderGroup.EQUALIZER_CURVE),
        ParameterDescriptor("eqBand3", 0, 260, OrderGroup.EQUALIZER_CURVE),
        ParameterDescriptor("eqBand4", 0, 260, OrderGroup.EQUALIZER_CURVE),
        ParameterDescriptor("eqBand5", 0, 260, OrderGroup.EQUALIZER_CURVE),
        ParameterDescriptor("eqBand6", 0, 260, OrderGroup.EQUALIZER_CURVE),
        ParameterDescriptor("ffbReversed", 0, 1, OrderGroup.INVERT_FFB, Risk.HIGH),
        ParameterDescriptor("safeDriving", 0, 1,
            OrderGroup.OTHER, Risk.HIGH, isHandProtection = true),
        // Muelle: presente pero sin comando confirmado, como en la app.
        ParameterDescriptor("springPercent", 0, 100, OrderGroup.MECHANICS,
            commandConfirmed = false),
    ).associateBy { it.id }

    private fun safeApply(
        transport: FakeTransport,
        confirmer: (suspend (ConfirmationRequest) -> Boolean)? = { true },
    ) = SafeApply(
        transport, descriptors,
        Config(writesEnabled = true, angleSemanticsConfirmed = true),
        confirmer,
    )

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

    /** Estado distinto del conocido en todo, para forzar el diff completo. */
    private fun estadoDistinto(): Map<String, Int> = mapOf(
        "steeringAngleDegreesTotal" to 540,
        "gameSteeringAngleDegreesTotal" to 540,
        "gameFfbPercent" to 50,
        "maximumTorquePercent" to 80,
        "damperPercent" to 40,
        "frictionPercent" to 30,
        "naturalInertia" to 100,
        "maxSteeringSpeed" to 50,
        "eqBand1" to 100, "eqBand2" to 100, "eqBand3" to 100,
        "eqBand4" to 100, "eqBand5" to 100, "eqBand6" to 100,
        "ffbReversed" to 1,
        "safeDriving" to 0,
    )

    // ------------------------------------------- tabla de valores exactos

    @Test
    fun `valores exactos de la configuracion conocida`() {
        assertEquals(
            mapOf(
                "steeringAngleDegreesTotal" to 900,
                "gameSteeringAngleDegreesTotal" to 900,
                "gameFfbPercent" to 70,
                "maximumTorquePercent" to 100,
                "damperPercent" to 20,
                "frictionPercent" to 15,
                "naturalInertia" to 300,
                "maxSteeringSpeed" to 20,
                "eqBand1" to 130, "eqBand2" to 140, "eqBand3" to 160,
                "eqBand4" to 170, "eqBand5" to 150, "eqBand6" to 0,
                "ffbReversed" to 0,
                "safeDriving" to 1,
            ),
            KnownConfigRestore.targetSafeApply,
        )
        assertEquals(16, KnownConfigRestore.entries.size)
        assertEquals(16, KnownConfigRestore.resumenEs.size)
        assertTrue(KnownConfigRestore.problemas().isEmpty())
    }

    @Test
    fun `crudo esperado segun escalas confirmadas`() {
        assertEquals(
            mapOf(
                "angle" to 450, "game_angle" to 450,
                "ffb" to 700, "torque" to 100,
                "damper" to 200, "friction" to 150,
                "inertia_cmd4" to 3000, "max_speed" to 200,
                "eq1" to 130, "eq2" to 140, "eq3" to 160,
                "eq4" to 170, "eq5" to 150, "eq6" to 0,
                "invert_ffb" to 0, "hand_protection" to 1,
            ),
            KnownConfigRestore.crudoEsperadoPorScreenId(),
        )
    }

    @Test
    fun `todo escribible con escala confirmada y sin muelle ni pedales`() {
        for (entry in KnownConfigRestore.entries) {
            val spec = BaseManualPlan.spec(entry.screenId)!!
            assertTrue(entry.screenId, spec.writable)
            assertTrue(entry.screenId, spec.scaleConfirmed)
            assertTrue(
                entry.screenId,
                BaseManualPlan.validateUi(entry.screenId, entry.valorUi).isEmpty(),
            )
            assertFalse(entry.safeId, Blacklist.isBlacklisted(entry.safeId))
            // Cada id SafeApply tiene descriptor confirmado en la app.
            assertTrue(entry.safeId, descriptors[entry.safeId]!!.commandConfirmed)
        }
        // Fuera: muelle, filtro, speed damper, inercia cmd19.
        for (fuera in listOf("spring", "road_sensitivity", "speed_damper", "inertia")) {
            assertFalse(fuera, fuera in KnownConfigRestore.targetScreen)
        }
        assertFalse("springPercent" in KnownConfigRestore.targetSafeApply)
    }

    // --------------------------------- SafeApply: snapshot/verificar/undo

    @Test
    fun `restaurar aplica verifica y deja deshacer al estado previo`() =
        runBlockingTest {
            val previo = estadoDistinto()
            val transport = FakeTransport(previo)
            val apply = safeApply(transport)

            // B6-1: restauración explícita confirmada (el diálogo lista
            // invertir/protección); un origen genérico la rechazaría.
            val result = apply.apply(
                KnownConfigRestore.targetSafeApply, KnownConfigRestore.TITULO_ES,
                ApplyOrigin.EXPLICIT_CONFIRMED,
            )

            assertTrue(result is ApplyResult.Applied)
            result as ApplyResult.Applied
            // Snapshot previo completo (los 16) y verificación de todo.
            assertEquals(previo, result.snapshotBefore)
            assertEquals(16, result.reports.size)
            assertTrue(result.reports.all { it.outcome == ParamOutcome.OK })
            assertEquals(KnownConfigRestore.targetSafeApply, transport.values)
            // Protección ON lo primero; el muelle jamás se escribe.
            assertEquals("safeDriving", transport.writes.first().first)
            assertFalse(transport.writes.any { it.first == "springPercent" })

            // Deshacer vuelve exactamente al estado previo.
            val undone = apply.undo()
            assertTrue(undone is ApplyResult.Applied)
            assertEquals(previo, transport.values)
            assertNull(apply.lastSnapshotBefore)
        }

    @Test
    fun `ya en la configuracion conocida no escribe nada`() = runBlockingTest {
        val transport = FakeTransport(KnownConfigRestore.targetSafeApply)
        val result = safeApply(transport).apply(
            KnownConfigRestore.targetSafeApply, KnownConfigRestore.TITULO_ES,
            ApplyOrigin.EXPLICIT_CONFIRMED,
        )
        assertTrue(result is ApplyResult.AlreadyApplied)
        assertTrue(transport.writes.isEmpty())
    }

    @Test
    fun `si una lectura del snapshot falla no se escribe nada`() =
        runBlockingTest {
            val transport = FakeTransport(estadoDistinto())
                .apply { failReads += "eqBand6" }
            val result = safeApply(transport).apply(
                KnownConfigRestore.targetSafeApply, KnownConfigRestore.TITULO_ES,
                ApplyOrigin.EXPLICIT_CONFIRMED,
            )
            assertTrue(result is ApplyResult.Rejected)
            assertTrue(transport.writes.isEmpty())
            assertEquals(estadoDistinto(), transport.values)
        }

    @Test
    fun `confirmacion en bloque y denegada no escribe`() = runBlockingTest {
        var request: ConfirmationRequest? = null
        val transport = FakeTransport(estadoDistinto())
        val result = safeApply(transport, confirmer = { request = it; false })
            .apply(
                KnownConfigRestore.targetSafeApply, KnownConfigRestore.TITULO_ES,
                ApplyOrigin.EXPLICIT_CONFIRMED,
            )
        assertTrue(result is ApplyResult.NotConfirmed)
        assertTrue(transport.writes.isEmpty())
        // 16 cambios a la vez: SafeApply pide confirmación aunque la UI
        // ya la haya mostrado (preConfirmed la consume en la app real).
        assertTrue(request!!.reasons.any { it.contains("16 parámetros") })
        assertEquals(16, request!!.changes.size)
    }

    // ------------------------------------------------ centrado diferido

    @Test
    fun `centrar diferido sin escritura de muelle`() {
        assertFalse(CentradoVolanteDiferido.HABILITADO)
        assertEquals(9, CentradoVolanteDiferido.CMD_MUELLE)
        assertEquals(0, CentradoVolanteDiferido.OFICIAL_OBSERVADO)
        assertEquals(0, CentradoVolanteDiferido.CRUDO_OBSERVADO)
        // El muelle sigue solo lectura en la lista blanca de Base…
        assertFalse(BaseManualPlan.isWritable("spring"))
        assertFalse(BaseManualPlan.spec("spring")!!.scaleConfirmed)
        assertTrue(BaseManualPlan.validateUi("spring", 25).isNotEmpty())
        // …y su descriptor SafeApply sigue sin comando confirmado.
        assertFalse(descriptors.getValue("springPercent").commandConfirmed)
        // El texto explica la prueba oficial 25 % y la relectura.
        assertTrue(CentradoVolanteDiferido.MOTIVO_ES.contains("cmd9"))
        assertTrue(
            CentradoVolanteDiferido.pasosPruebaEs.any { it.contains("25 %") },
        )
        assertTrue(
            CentradoVolanteDiferido.pasosPruebaEs.any { it.contains("Leer valores") },
        )
    }

    @Test
    fun `interpretacion de la prueba oficial 25 por ciento`() {
        // Oficial a 25 %: crudo 25 => x1, crudo 250 => x10.
        assertEquals(1, CentradoVolanteDiferido.escalaConfirmadaPorCrudo(25))
        assertEquals(10, CentradoVolanteDiferido.escalaConfirmadaPorCrudo(250))
        // 0/0 no distingue; cualquier otro crudo no se asume.
        assertNull(CentradoVolanteDiferido.escalaConfirmadaPorCrudo(0))
        assertNull(CentradoVolanteDiferido.escalaConfirmadaPorCrudo(100))
        assertNull(CentradoVolanteDiferido.escalaConfirmadaPorCrudo(-25))
    }

    @Test
    fun `safeapply rechaza escribir el muelle aunque se pida`() =
        runBlockingTest {
            val transport = FakeTransport(mapOf("springPercent" to 0))
            val result = safeApply(transport)
                .apply(mapOf("springPercent" to 25), "centrar")
            assertTrue(result is ApplyResult.Rejected)
            assertTrue(transport.writes.isEmpty())
            assertEquals(0, transport.values["springPercent"])
        }
}
