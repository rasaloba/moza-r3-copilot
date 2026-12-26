package com.alberto.mozar3.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests del plan de aplicación (preset oficial / perfil de coche).
 * Lógica pura: sin BLE ni hardware. El snapshot de partida imita la
 * lectura real del R3 de Alberto (ángulo 450 por lado, FFB 700,
 * inercia natural cmd4 3000, cmd19 100, cmd12 46, EQ 130/140/160/170/150/0).
 */
class ProfileApplyPlanTest {

    /** Snapshot crudo realista; cmd12 va dentro a propósito: nunca debe salir. */
    private fun snapshotReal(): Map<String, Int> = mapOf(
        "base_angle_max" to 450,
        "base_angle_game" to 450,
        "base_ffb_force" to 700,
        "base_max_torque" to 100,
        "base_mechanical_inertia" to 3000,
        "base_damping" to 200,
        "base_friction" to 150,
        "base_max_speed" to 200,
        "base_natural_inertia" to 100,
        "base_eq_band_1" to 130,
        "base_eq_band_2" to 140,
        "base_eq_band_3" to 160,
        "base_eq_band_4" to 170,
        "base_eq_band_5" to 150,
        "base_eq_band_6" to 0,
        "base_ffb_filter" to 46,
    )

    private fun presetGt(): OfficialPreset = OfficialPreset(
        id = "gt_ac",
        file = "GT_AC.json",
        author = "Official",
        name = "AC-Offical",
        presetMode = "GT",
        appFirmwareVersion = "1.2.0.78",
        controllerType = "motor",
        hardwareVersion = "RS21-D06-HW BM-CU-V01",
        version = "1.0",
        settings = OfficialPresetSettings(
            equalizerGains = listOf(90, 80, 140, 160, 120, 0),
            gameForceFeedbackReversal = false,
            gameForceFeedbackStrength = 100,
            initialSpeedDependentDamping = 0,
            maximumGameSteeringAngle = 450,
            maximumSteeringAngle = 450,
            maximumSteeringSpeed = 100,
            maximumTorque = 100,
            mechanicalDamper = 40,
            mechanicalFriction = 0,
            mechanicalSpringStrength = 0,
            naturalInertia = 300,
            safeDrivingEnabled = true,
            softLimitGameForceStrength = 0,
            softLimitStiffness = 100,
            speedDependentDamping = 0,
        ),
        gameForceFeedbackFilter = InformativeValue(
            value = 46, apply = false, reason = "Solo informativo.",
        ),
    )

    private fun cocheAc(lockTotal: Int = 828): CarProfile = CarProfile(
        id = "ac:abarth-500-assetto-corse",
        game = Game.AC,
        carName = "Abarth 500 Assetto Corse",
        classCategory = "copa monomarca",
        lockDegreesTotal = lockTotal,
        lockConfidence = Confidence.MEDIA,
        lockSourceUrl = null,
        angleMode = AngleMode.CAR_CAPPED_900_UNVALIDATED,
        steeringEffort = SteeringEffort.MEDIO,
        effortLevel1To6 = 3,
        base = BaseSettings(
            steeringAngleDegreesTotal = minOf(lockTotal, 900),
            gameSteeringAngleDegreesTotal = lockTotal,
            ffbPercent = 100,
            maximumTorquePercent = 100,
            naturalInertia = 250,
            damperPercent = 25,
            frictionPercent = 15,
            springPercent = 0,
            equalizer = listOf(90, 80, 140, 160, 120),
        ),
        inGame = InGameSettings(
            gainPercent = 68,
            steerLockDegrees = lockTotal,
            kerbPercent = 10,
            roadPercent = 10,
            slipPercent = 5,
            understeerOn = false,
        ),
        provenance = Provenance(Confidence.MEDIA, "Fixture de test."),
        informative = InformativeSettings(
            gameForceFeedbackFilter = 46,
            roadSensitivity0To10 = 9,
        ),
    )

    // ------------------------------------------------------------------
    // Escalas y ángulo
    // ------------------------------------------------------------------

    @Test
    fun `coche - angulo total se convierte a por lado y escalas x10 y x1`() {
        val plan = ProfileApplyPlanner.planForCarProfile(cocheAc(), snapshotReal())
        val porId = plan.cambios.associateBy { it.id }

        // 828° totales -> 414 por lado (cmd1 y cmd23).
        assertEquals(414, porId.getValue("base_angle_max").valorCrudo)
        assertEquals(828, porId.getValue("base_angle_max").valorUi)
        assertEquals(900, porId.getValue("base_angle_max").valorUiAnterior)
        assertEquals(1, porId.getValue("base_angle_max").cmd)
        assertEquals(414, porId.getValue("base_angle_game").valorCrudo)
        assertEquals(23, porId.getValue("base_angle_game").cmd)

        // ×10: FFB 100 % -> 1000, inercia natural 250 -> 2500 (cmd4),
        // amortiguación 25 -> 250. Fricción 15 ya coincide (150): sin diff.
        assertEquals(1000, porId.getValue("base_ffb_force").valorCrudo)
        assertEquals(2500, porId.getValue("base_mechanical_inertia").valorCrudo)
        assertEquals(4, porId.getValue("base_mechanical_inertia").cmd)
        assertEquals(250, porId.getValue("base_damping").valorCrudo)
        assertFalse("base_friction" in porId)

        // ×1: par 100 ya coincide; EQ tal cual. La banda 6 del coche no
        // existe (5 bandas): no se toca ni se pone a cero.
        assertFalse("base_max_torque" in porId)
        assertEquals(90, porId.getValue("base_eq_band_1").valorCrudo)
        assertFalse("base_eq_band_6" in plan.objetivoRaw)

        // cmd19 (inercia del volante) nunca es destino de un coche.
        assertFalse("base_natural_inertia" in plan.objetivoRaw)
    }

    @Test
    fun `preset - angulo ya viene por lado y no se divide dos veces`() {
        // Snapshot con otro ángulo para forzar diff: 270 por lado (540°).
        val snapshot = snapshotReal() + mapOf(
            "base_angle_max" to 270, "base_angle_game" to 270,
        )
        val plan = ProfileApplyPlanner.planForOfficialPreset(presetGt(), snapshot)
        val angulo = plan.cambios.first { it.id == "base_angle_max" }
        assertEquals(450, angulo.valorCrudo) // por lado, tal cual el preset
        assertEquals(900, angulo.valorUi) // totales en pantalla
        assertEquals(540, angulo.valorUiAnterior)

        // Velocidad máxima del preset 100 -> crudo ×10 = 1000.
        val velocidad = plan.cambios.first { it.id == "base_max_speed" }
        assertEquals(1000, velocidad.valorCrudo)
        assertEquals(10, velocidad.cmd)
    }

    @Test
    fun `angulo total impar se excluye sin redondear`() {
        val plan = ProfileApplyPlanner.planForCarProfile(cocheAc(lockTotal = 841), snapshotReal())
        assertTrue(plan.cambios.none { it.id.startsWith("base_angle") })
        assertTrue(plan.excluidos.any { it.id == "base_angle_max" })
        assertTrue(plan.excluidos.any { it.id == "base_angle_game" })
    }

    // ------------------------------------------------------------------
    // Orden seguro y diff
    // ------------------------------------------------------------------

    @Test
    fun `orden seguro - bajar fuerza primero y subirla lo ultimo`() {
        // Bajar: FFB 100 % (1000) -> preset 100 % no baja; se usa coche
        // con snapshot FFB al máximo y par... el coche pide 100/100, así
        // que para bajar se parte de un preset flojo vía snapshot alto
        // y destino coche con FFB 100: eso sube. Caso bajada: preset GT
        // con FFB 100 frente a snapshot 1000 no cambia; se fuerza con
        // un preset modificado a 96 %.
        val presetFlojo = presetGt().let {
            it.copy(settings = it.settings.copy(gameForceFeedbackStrength = 96))
        }
        val snapshotAlto = snapshotReal() + ("base_ffb_force" to 1000)
        val planBajada = ProfileApplyPlanner.planForOfficialPreset(presetFlojo, snapshotAlto)
        assertEquals("base_ffb_force", planBajada.cambios.first().id)
        assertEquals(960, planBajada.cambios.first().valorCrudo)

        // Subir: coche (FFB 100) frente a snapshot 700 -> FFB lo último,
        // tras ángulo, mecánica y ecualizador.
        val planSubida = ProfileApplyPlanner.planForCarProfile(cocheAc(), snapshotReal())
        val ids = planSubida.cambios.map { it.id }
        assertEquals("base_ffb_force", ids.last())
        assertTrue(ids.indexOf("base_angle_max") < ids.indexOf("base_mechanical_inertia"))
        assertTrue(ids.indexOf("base_damping") < ids.indexOf("base_eq_band_1"))
        assertTrue(ids.indexOf("base_eq_band_5") < ids.indexOf("base_ffb_force"))
    }

    @Test
    fun `diff vacio si el R3 ya coincide con el destino`() {
        val primero = ProfileApplyPlanner.planForCarProfile(cocheAc(), snapshotReal())
        val snapshotAplicado = snapshotReal() + primero.objetivoRaw
        val plan = ProfileApplyPlanner.planForCarProfile(cocheAc(), snapshotAplicado)
        assertTrue(plan.esVacio)
        assertTrue(plan.cambios.isEmpty())
        assertTrue(plan.completo)
    }

    @Test
    fun `sin lectura previa no se escribe a ciegas`() {
        val snapshot = snapshotReal() - "base_damping"
        val plan = ProfileApplyPlanner.planForCarProfile(cocheAc(), snapshot)
        assertFalse(plan.completo)
        assertTrue(plan.cambios.none { it.id == "base_damping" })
        assertTrue(plan.sinLectura.any { it.id == "base_damping" })
        assertTrue(plan.avisosEs.any { it.contains("a medias") })
    }

    // ------------------------------------------------------------------
    // Exclusiones: filtro, road y no confirmados
    // ------------------------------------------------------------------

    @Test
    fun `filtro road y no confirmados quedan excluidos siempre`() {
        val planCoche = ProfileApplyPlanner.planForCarProfile(cocheAc(), snapshotReal())
        val excluidosCoche = planCoche.excluidos.map { it.id }.toSet()
        assertTrue("base_ffb_filter" in excluidosCoche)
        assertTrue("base_road_sensitivity" in excluidosCoche)
        assertTrue("base_spring" in excluidosCoche)

        val planPreset = ProfileApplyPlanner.planForOfficialPreset(presetGt(), snapshotReal())
        val excluidosPreset = planPreset.excluidos.map { it.id }.toSet()
        assertTrue(
            excluidosPreset.containsAll(
                setOf(
                    "base_ffb_filter", "base_spring", "base_hands_off_protection",
                    "base_invert_ffb", "base_speed_damping",
                    "base_soft_limit_stiffness", "base_soft_limit_force",
                ),
            ),
        )

        // Ningún plan toca cmd12 ni sale de la lista blanca.
        val idsBlancos = ProfileApplyPlanner.listaBlanca.map { it.id }.toSet()
        for (plan in listOf(planCoche, planPreset)) {
            assertTrue(plan.cambios.none { it.cmd == 12 })
            assertTrue(plan.objetivoRaw.keys.all { it in idsBlancos })
            assertTrue(plan.cambios.all { it.id in idsBlancos })
        }
    }

    @Test
    fun `perfil y preset nunca escriben invertir ni proteccion`() {
        // B6-1: aunque el preset oficial pida invertir y el coche
        // trajera protección desactivada, cmd 13/24 no entran jamás.
        val preset = presetGt().let {
            it.copy(
                settings = it.settings.copy(
                    gameForceFeedbackReversal = true,
                    safeDrivingEnabled = false,
                ),
            )
        }
        val coche = cocheAc().let {
            it.copy(base = it.base.copy(safeDriving = false)) // ffbReversed=true ni se puede construir (require en CarProfile)
        }
        val planes = listOf(
            ProfileApplyPlanner.planForOfficialPreset(preset, snapshotReal()),
            ProfileApplyPlanner.planForCarProfile(coche, snapshotReal()),
        )
        for (plan in planes) {
            assertTrue(plan.cambios.none { it.cmd == 13 || it.cmd == 24 })
            assertFalse("base_invert_ffb" in plan.objetivoRaw)
            assertFalse("base_hands_off_protection" in plan.objetivoRaw)
            val excluidos = plan.excluidos.map { it.id }.toSet()
            assertTrue("base_invert_ffb" in excluidos)
            assertTrue("base_hands_off_protection" in excluidos)
            // Deshacer tampoco los toca.
            assertTrue(plan.planDeshacer().cambios.none { it.cmd == 13 || it.cmd == 24 })
        }
    }

    @Test
    fun `valor fuera de rango se excluye y no se recorta`() {
        val preset = presetGt().let {
            it.copy(settings = it.settings.copy(maximumTorque = 30, mechanicalDamper = 120))
        }
        val plan = ProfileApplyPlanner.planForOfficialPreset(preset, snapshotReal())
        assertTrue(plan.cambios.none { it.id == "base_max_torque" })
        assertTrue(plan.cambios.none { it.id == "base_damping" })
        assertTrue(plan.excluidos.any { it.id == "base_max_torque" })
        assertTrue(plan.excluidos.any { it.id == "base_damping" })
    }

    // ------------------------------------------------------------------
    // Guía en juego y deshacer
    // ------------------------------------------------------------------

    @Test
    fun `la guia en juego es texto y el gain no entra en el diff`() {
        val plan = ProfileApplyPlanner.planForCarProfile(cocheAc(), snapshotReal())
        assertTrue(plan.guiaEnJuegoEs.any { it.contains("68") })
        assertTrue(plan.cambios.none { it.nombreEs.contains("gain", ignoreCase = true) })
        assertTrue(plan.avisosEs.any { it.contains("Sin ack espejo") })
    }

    @Test
    fun `deshacer restaura el snapshot en orden seguro`() {
        val plan = ProfileApplyPlanner.planForCarProfile(cocheAc(), snapshotReal())
        val deshacer = plan.planDeshacer()

        // Cada cambio de deshacer vuelve al crudo del snapshot original.
        val snapshot = snapshotReal()
        for (cambio in deshacer.cambios) {
            assertEquals(snapshot.getValue(cambio.id), cambio.valorCrudo)
            assertEquals(plan.objetivoRaw.getValue(cambio.id), cambio.valorCrudoAnterior)
        }
        assertEquals(plan.cambios.map { it.id }.toSet(), deshacer.cambios.map { it.id }.toSet())

        // Al deshacer, el FFB baja (1000 -> 700): va primero.
        assertEquals("base_ffb_force", deshacer.cambios.first().id)
        assertEquals(700, deshacer.cambios.first().valorCrudo)

        // Si algo ya volvió solo al snapshot, no se reescribe.
        val actualParcial = plan.objetivoRaw + ("base_damping" to 200)
        val deshacerParcial = plan.planDeshacer(actualParcial)
        assertTrue(deshacerParcial.cambios.none { it.id == "base_damping" })
    }
}
