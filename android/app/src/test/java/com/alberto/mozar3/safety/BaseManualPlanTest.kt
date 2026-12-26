package com.alberto.mozar3.safety

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Lógica pura de la edición manual de Base: escalas confirmadas
 * (ángulo total/2 cmd1/23, x10 cmd2/4/7/8/10, x1 par/cmd19/EQ),
 * cmd12 solo lectura, lista blanca estricta, confirmación en cambios
 * grandes y plan snapshot/undo en crudo exacto.
 */
class BaseManualPlanTest {

    @Test
    fun `angulo total a por lado cmd1 y cmd23`() {
        assertEquals(450, BaseManualPlan.uiToRaw("angle", 900).getOrThrow())
        assertEquals(450, BaseManualPlan.uiToRaw("game_angle", 900).getOrThrow())
        assertEquals(900, BaseManualPlan.rawToUi("angle", 450))
        assertEquals(900, BaseManualPlan.rawToUi("game_angle", 450))
        assertEquals(1, BaseManualPlan.spec("angle")!!.cmd)
        assertEquals(23, BaseManualPlan.spec("game_angle")!!.cmd)
        // Total impar: no convertible a por lado.
        assertTrue(BaseManualPlan.uiToRaw("angle", 901).isFailure)
        // Fuera del rango seguro total 180-1440.
        assertTrue(BaseManualPlan.uiToRaw("angle", 90).isFailure)
        assertTrue(BaseManualPlan.uiToRaw("angle", 2700).isFailure)
    }

    @Test
    fun `escala x10 ffb damper friccion velocidad e inercia natural cmd4`() {
        // Caso real validado: FFB 70 % = 700 crudo, 71 % = 710 crudo.
        assertEquals(700, BaseManualPlan.uiToRaw("ffb", 70).getOrThrow())
        assertEquals(710, BaseManualPlan.uiToRaw("ffb", 71).getOrThrow())
        assertEquals(70, BaseManualPlan.rawToUi("ffb", 700))
        assertEquals(200, BaseManualPlan.uiToRaw("damper", 20).getOrThrow())
        assertEquals(150, BaseManualPlan.uiToRaw("friction", 15).getOrThrow())
        assertEquals(200, BaseManualPlan.uiToRaw("max_speed", 20).getOrThrow())
        assertEquals(3000, BaseManualPlan.uiToRaw("inertia_cmd4", 300).getOrThrow())
        assertEquals(300, BaseManualPlan.rawToUi("inertia_cmd4", 3000))
        assertEquals(4, BaseManualPlan.spec("inertia_cmd4")!!.cmd)
        // Velocidad oficial 10-200 %: 5 % no es destino válido.
        assertTrue(BaseManualPlan.uiToRaw("max_speed", 5).isFailure)
        assertTrue(BaseManualPlan.uiToRaw("ffb", 101).isFailure)
    }

    @Test
    fun `escala x1 par cmd19 eq muelle y speed damper`() {
        assertEquals(100, BaseManualPlan.uiToRaw("torque", 100).getOrThrow())
        assertTrue(BaseManualPlan.uiToRaw("torque", 49).isFailure) // oficial 50-100
        assertEquals(100, BaseManualPlan.uiToRaw("inertia", 100).getOrThrow())
        assertEquals(19, BaseManualPlan.spec("inertia")!!.cmd)
        listOf("eq1", "eq2", "eq3", "eq4", "eq5", "eq6").forEach { id ->
            assertEquals(id, 130, BaseManualPlan.uiToRaw(id, 130).getOrThrow())
            assertTrue(id, BaseManualPlan.uiToRaw(id, 261).isFailure)
        }
        assertEquals(44, BaseManualPlan.spec("eq6")!!.cmd)
        // Muelle y speed damper: lectura existente (0) pero escala sin
        // confirmar; solo lectura en v0.5, no escribibles.
        assertFalse(BaseManualPlan.isWritable("spring"))
        assertFalse(BaseManualPlan.isWritable("speed_damper"))
        assertTrue(BaseManualPlan.uiToRaw("spring", 20).isFailure)
        assertTrue(BaseManualPlan.uiToRaw("speed_damper", 20).isFailure)
        assertTrue(BaseManualPlan.planChange("spring", 0, 20).isFailure)
        assertFalse(BaseManualPlan.spec("spring")!!.scaleConfirmed)
        assertFalse(BaseManualPlan.spec("speed_damper")!!.scaleConfirmed)
        assertEquals(0, BaseManualPlan.rawToUi("spring", 0))
    }

    @Test
    fun `cmd12 solo lectura nunca escribible`() {
        assertFalse(BaseManualPlan.isWritable("road_sensitivity"))
        assertTrue(BaseManualPlan.uiToRaw("road_sensitivity", 46).isFailure)
        assertTrue(BaseManualPlan.validateUi("road_sensitivity", 46).isNotEmpty())
        // En lectura se muestra el crudo sin interpretar.
        assertEquals(46, BaseManualPlan.rawToUi("road_sensitivity", 46))
        assertTrue(BaseManualPlan.planChange("road_sensitivity", 46, 45).isFailure)
        assertTrue(
            BaseManualPlan.planSnapshot(
                listOf("road_sensitivity"), mapOf("road_sensitivity" to 46),
            ).isFailure,
        )
    }

    @Test
    fun `lista blanca estricta rechaza calibracion reset firmware y modos`() {
        listOf(
            "calibration", "base_calibration", "reset", "factory_reset",
            "firmware", "ota_update", "ble_mode", "work_mode", "usb_mode",
            "ffb_filter", "soft_limit", "torque_unlock", "desconocido", "",
        ).forEach { id ->
            assertFalse(id, BaseManualPlan.isWritable(id))
            assertTrue(id, BaseManualPlan.uiToRaw(id, 1).isFailure)
            assertTrue(id, BaseManualPlan.planChange(id, 0, 1).isFailure)
        }
        // La lista blanca es exactamente estos cmds de base.
        assertEquals(
            setOf(1, 23, 2, 18, 7, 8, 4, 19, 9, 10, 14, 15, 16, 17, 20, 44, 25, 24, 13, 12),
            BaseManualPlan.specs.map { it.cmd }.toSet(),
        )
        assertEquals(
            BaseManualPlan.specs.size,
            BaseManualPlan.specs.map { it.id }.distinct().size,
        )
    }

    @Test
    fun `cambio grande mas de 20 puntos o angulo mas de 180`() {
        assertFalse(BaseManualPlan.isLargeChange("ffb", 70, 90)) // justo 20: no
        assertTrue(BaseManualPlan.isLargeChange("ffb", 70, 91)) // 21: sí
        assertTrue(BaseManualPlan.isLargeChange("torque", 100, 79))
        assertTrue(BaseManualPlan.isLargeChange("eq1", 130, 151))
        assertFalse(BaseManualPlan.isLargeChange("angle", 900, 1080)) // justo 180
        assertTrue(BaseManualPlan.isLargeChange("angle", 900, 1090))
        assertTrue(BaseManualPlan.isLargeChange("game_angle", 900, 700))
        assertFalse(BaseManualPlan.isLargeChange("ffb", 70, 70))
    }

    @Test
    fun `confirmacion invertir y proteccion en ambos sentidos`() {
        assertTrue(BaseManualPlan.isLargeChange("invert_ffb", 0, 1))
        assertTrue(BaseManualPlan.isLargeChange("invert_ffb", 1, 0))
        assertTrue(BaseManualPlan.isLargeChange("hand_protection", 1, 0))
        // B6-1: activarla también se confirma en el switch manual.
        assertTrue(BaseManualPlan.isLargeChange("hand_protection", 0, 1))
        // Muelle/speed damper: ni siquiera llegan a confirmación, porque
        // en v0.5 son solo lectura (escala sin confirmar).
        assertTrue(
            BaseManualPlan.validateUi("spring", 5).any { it.contains("escala") },
        )
        assertTrue(
            BaseManualPlan.validateUi("speed_damper", 5).any { it.contains("escala") },
        )
    }

    @Test
    fun `planChange exige lectura previa y guarda snapshot crudo`() {
        val plan = BaseManualPlan.planChange("ffb", currentRaw = 700, targetUi = 71)
            .getOrThrow()
        assertEquals(70, plan.fromUi)
        assertEquals(71, plan.toUi)
        assertEquals(700, plan.fromRaw) // snapshot para deshacer
        assertEquals(710, plan.toRaw)
        assertFalse(plan.needsConfirmation)

        val grande = BaseManualPlan.planChange("ffb", 700, 95).getOrThrow()
        assertTrue(grande.needsConfirmation)

        // Sin lectura previa no hay plan; sin cambio tampoco.
        assertTrue(BaseManualPlan.planChange("ffb", null, 71).isFailure)
        assertTrue(BaseManualPlan.planChange("ffb", 700, 70).isFailure)
        // Destino fuera de rango: error, no clamp silencioso.
        assertTrue(BaseManualPlan.planChange("ffb", 700, 150).isFailure)
    }

    @Test
    fun `crudo sin ui exacta no se inventa`() {
        assertNull(BaseManualPlan.rawToUi("ffb", 705))
        val plan = BaseManualPlan.planChange("ffb", 705, 71).getOrThrow()
        assertNull(plan.fromUi)
        assertEquals(705, plan.fromRaw) // el snapshot conserva el crudo exacto
        assertEquals(710, plan.toRaw)
    }

    @Test
    fun `snapshot exige todas las lecturas`() {
        val snapshot = BaseManualPlan.planSnapshot(
            listOf("ffb", "angle"),
            mapOf("ffb" to 700, "angle" to 450, "torque" to 100),
        ).getOrThrow()
        assertEquals(mapOf("ffb" to 700, "angle" to 450), snapshot.valuesRaw)
        assertTrue(
            BaseManualPlan.planSnapshot(listOf("ffb", "angle"), mapOf("ffb" to 700))
                .isFailure,
        )
        assertTrue(BaseManualPlan.planSnapshot(emptyList(), emptyMap()).isFailure)
    }

    @Test
    fun `planUndo solo restaura diferencias y valida el snapshot`() {
        val snapshot = BaseManualPlan.Snapshot(mapOf("ffb" to 700, "angle" to 450))
        val restores = BaseManualPlan.planUndo(
            snapshot,
            mapOf("ffb" to 710, "angle" to 450),
        ).getOrThrow()
        assertEquals(1, restores.size)
        assertEquals("ffb", restores[0].id)
        assertEquals(710, restores[0].fromRaw)
        assertEquals(700, restores[0].toRaw)

        // Ya está como en el snapshot: nada que deshacer.
        assertTrue(
            BaseManualPlan.planUndo(snapshot, mapOf("ffb" to 700, "angle" to 450))
                .getOrThrow().isEmpty(),
        )
        // Crudo exacto sin UI entera sí se restaura (705).
        val inexacto = BaseManualPlan.planUndo(
            BaseManualPlan.Snapshot(mapOf("ffb" to 705)),
            mapOf("ffb" to 710),
        ).getOrThrow()
        assertEquals(705, inexacto[0].toRaw)
        // Snapshot corrupto/fuera de rango o de solo lectura: rechazo.
        assertTrue(
            BaseManualPlan.planUndo(
                BaseManualPlan.Snapshot(mapOf("ffb" to 9999)),
                mapOf("ffb" to 710),
            ).isFailure,
        )
        assertTrue(
            BaseManualPlan.planUndo(
                BaseManualPlan.Snapshot(mapOf("road_sensitivity" to 46)),
                mapOf("road_sensitivity" to 45),
            ).isFailure,
        )
        // Sin lectura actual no se deshace a ciegas.
        assertTrue(BaseManualPlan.planUndo(snapshot, mapOf("ffb" to 710)).isFailure)
    }

    @Test
    fun `interruptores 0 1 y rangos`() {
        assertEquals(1, BaseManualPlan.uiToRaw("invert_ffb", 1).getOrThrow())
        assertEquals(0, BaseManualPlan.uiToRaw("hand_protection", 0).getOrThrow())
        assertTrue(BaseManualPlan.uiToRaw("invert_ffb", 2).isFailure)
    }
}
