package com.alberto.mozar3.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Memoria por coche (B7-7): ajustes acumulados acotados, historial,
 * feedback, deshacer, restablecer y serialización pura ida/vuelta.
 * Solo archivos temporales; nada de red ni de hardware.
 */
class CarMemoryStoreTest {

    private val ferrari = "acc:ferrari-296-gt3"
    private val porsche = "ac:porsche-992-gt3"

    private fun tempStore(clock: () -> Long = { 1_700_000_000_000L }): CarMemoryStore {
        val dir = Files.createTempDirectory("car-memory-test").toFile()
        dir.deleteOnExit()
        return CarMemoryStore(dir, clock)
    }

    // ---------------------------------------------------------- básico

    @Test
    fun sinMemoriaEsPerfilOriginal() {
        val store = tempStore()
        assertNull(store.memory(ferrari))
        assertTrue(store.adjustments(ferrari).isOriginal)
        assertEquals(emptyList<CarMemoryEntry>(), store.history(ferrari))
        assertEquals(emptySet<String>(), store.carIdsWithMemory())
        assertNull(store.undoLast(ferrari))
        assertFalse(store.resetCar(ferrari))
        assertFalse(store.setFeedbackOnLast(ferrari, CarFeedback.FUNCIONO))
    }

    @Test
    fun registrarAcumulaAjustesEHistorial() {
        var now = 1000L
        val store = tempStore { now }
        val e1 = store.record(
            carId = ferrari,
            what = "Amortiguación +5, fricción -5",
            why = "Consejo del copiloto aplicado",
            symptom = "SOBREVIRAJE_SALIDA",
            deltas = mapOf("damperPercent" to 5, "frictionPercent" to -5),
        )
        now = 2000L
        store.record(
            carId = ferrari,
            what = "Fuerza FFB -5",
            why = "Volante pesado",
            symptom = "VOLANTE_PESADO",
            ffbOffsetDelta = -5,
        )

        val adj = store.adjustments(ferrari)
        assertEquals(-5, adj.ffbOffsetPoints)
        assertEquals(mapOf("damperPercent" to 5, "frictionPercent" to -5), adj.deltas)
        assertFalse(adj.isOriginal)
        // Deltas efectivos con el FFB ya integrado para el integrador.
        assertEquals(-5, adj.effectiveDeltas()["gameFfbPercent"])

        val history = store.history(ferrari)
        assertEquals(2, history.size)
        assertEquals(e1.id, history[0].id)
        assertEquals(1000L, history[0].timestampMillis)
        assertEquals("SOBREVIRAJE_SALIDA", history[0].symptom)
        assertEquals(2000L, history[1].timestampMillis)
        assertEquals(setOf(ferrari), store.carIdsWithMemory())
    }

    @Test
    fun cochesIndependientes() {
        val store = tempStore()
        store.record(ferrari, "Amortiguación +5", "prueba",
            deltas = mapOf("damperPercent" to 5))
        store.record(porsche, "Amortiguación -5", "prueba",
            deltas = mapOf("damperPercent" to -5))
        assertEquals(5, store.adjustments(ferrari).deltas["damperPercent"])
        assertEquals(-5, store.adjustments(porsche).deltas["damperPercent"])
        assertEquals(setOf(ferrari, porsche), store.carIdsWithMemory())
    }

    @Test
    fun persisteEntreInstancias() {
        val dir = Files.createTempDirectory("car-memory-persist").toFile()
        CarMemoryStore(dir).record(
            ferrari, "Fricción +5", "vago", symptom = "VOLANTE_VAGO",
            deltas = mapOf("frictionPercent" to 5),
        )
        val reopened = CarMemoryStore(dir)
        assertEquals(5, reopened.adjustments(ferrari).deltas["frictionPercent"])
        assertEquals(1, reopened.history(ferrari).size)
        assertTrue(File(dir, CarMemoryStore.FILE_NAME).exists())
    }

    // ---------------------------------------------------------- consejo del copiloto

    @Test
    fun recordAdviceSeparaElFfbAlOffset() {
        val store = tempStore()
        val entry = store.recordAdvice(
            carId = ferrari,
            symptom = "VOLANTE_PESADO",
            what = "fuerza FFB -5, fricción -5",
            why = "Consejo del copiloto aplicado",
            baseDeltas = mapOf("gameFfbPercent" to -5, "frictionPercent" to -5),
        )
        assertEquals(-5, entry.appliedFfbOffsetDelta)
        assertEquals(mapOf("frictionPercent" to -5), entry.appliedDeltas)
        val adj = store.adjustments(ferrari)
        assertEquals(-5, adj.ffbOffsetPoints)
        assertFalse("gameFfbPercent" in adj.deltas)
    }

    @Test
    fun recordRechazaFfbEnDeltasEIdsNoPermitidos() {
        val store = tempStore()
        assertThrowsIllegalArgument {
            store.record(ferrari, "x", "y", deltas = mapOf("gameFfbPercent" to 5))
        }
        assertThrowsIllegalArgument {
            store.record(ferrari, "x", "y", deltas = mapOf("maximumTorquePercent" to 5))
        }
        assertThrowsIllegalArgument {
            store.record(ferrari, "x", "y", deltas = mapOf("steeringAngleDegreesTotal" to 90))
        }
        assertThrowsIllegalArgument {
            store.record("coche-sin-juego", "x", "y")
        }
    }

    // ---------------------------------------------------------- topes

    @Test
    fun topesAcumuladosAcotanYLaEntradaDiceLoAplicado() {
        val store = tempStore()
        repeat(5) {
            store.record(ferrari, "Amortiguación +5", "prueba",
                deltas = mapOf("damperPercent" to 5))
        }
        // Tope acumulado de amortiguación: +20.
        assertEquals(20, store.adjustments(ferrari).deltas["damperPercent"])
        val last = store.history(ferrari).last()
        assertEquals("Ya en el tope: no se aplicó nada", 0, last.appliedDeltas["damperPercent"] ?: 0)
        assertTrue(last.appliedDeltas.isEmpty())
    }

    @Test
    fun offsetFfbAcotadoAlRangoDePersonalizacion() {
        val store = tempStore()
        repeat(10) { store.record(ferrari, "FFB +5", "prueba", ffbOffsetDelta = 5) }
        assertEquals(CarAdjustments.MAX_FFB_OFFSET, store.adjustments(ferrari).ffbOffsetPoints)
        repeat(20) { store.record(ferrari, "FFB -5", "prueba", ffbOffsetDelta = -5) }
        assertEquals(CarAdjustments.MIN_FFB_OFFSET, store.adjustments(ferrari).ffbOffsetPoints)
    }

    @Test
    fun deltaQueVuelveACeroDesaparece() {
        val store = tempStore()
        store.record(ferrari, "Fricción +5", "prueba", deltas = mapOf("frictionPercent" to 5))
        store.record(ferrari, "Fricción -5", "prueba", deltas = mapOf("frictionPercent" to -5))
        assertTrue(store.adjustments(ferrari).deltas.isEmpty())
        assertTrue(store.adjustments(ferrari).isOriginal)
    }

    // ---------------------------------------------------------- feedback

    @Test
    fun feedbackEnUltimaYEnConcreta() {
        val store = tempStore()
        val e1 = store.record(ferrari, "Amortiguación +5", "prueba",
            deltas = mapOf("damperPercent" to 5))
        store.record(ferrari, "Fricción -5", "prueba",
            deltas = mapOf("frictionPercent" to -5))

        assertTrue(store.setFeedbackOnLast(ferrari, CarFeedback.FUNCIONO))
        assertTrue(store.setFeedback(ferrari, e1.id, CarFeedback.IGUAL))
        assertFalse(store.setFeedback(ferrari, 9999L, CarFeedback.FUNCIONO))
        assertFalse(store.setFeedback(porsche, e1.id, CarFeedback.FUNCIONO))

        val history = store.history(ferrari)
        assertEquals(CarFeedback.IGUAL, history[0].feedback)
        assertEquals(CarFeedback.FUNCIONO, history[1].feedback)
    }

    // ---------------------------------------------------------- deshacer / restablecer

    @Test
    fun deshacerRestaExactamenteLoAplicadoYQuedaEnHistorial() {
        val store = tempStore()
        store.recordAdvice(ferrari, "VOLANTE_PESADO", "fuerza -5, fricción -5",
            "copiloto", mapOf("gameFfbPercent" to -5, "frictionPercent" to -5))
        store.record(ferrari, "Amortiguación +5", "prueba",
            deltas = mapOf("damperPercent" to 5))

        val undone = store.undoLast(ferrari)
        assertEquals("Amortiguación +5", undone?.what)
        assertTrue(undone!!.undone)
        assertEquals(null, store.adjustments(ferrari).deltas["damperPercent"])
        assertEquals(-5, store.adjustments(ferrari).ffbOffsetPoints)

        // Segundo deshacer: el anterior, no otra vez el mismo.
        val undone2 = store.undoLast(ferrari)
        assertEquals("VOLANTE_PESADO", undone2?.symptom)
        assertTrue(store.adjustments(ferrari).isOriginal)
        assertNull(store.undoLast(ferrari))

        // El historial conserva ambas, marcadas.
        val history = store.history(ferrari)
        assertEquals(2, history.size)
        assertTrue(history.all { it.undone })
    }

    @Test
    fun feedbackTrasDeshacerApuntaAlUltimoVivo() {
        val store = tempStore()
        store.record(ferrari, "uno", "prueba", deltas = mapOf("damperPercent" to 5))
        store.record(ferrari, "dos", "prueba", deltas = mapOf("damperPercent" to 5))
        store.undoLast(ferrari)
        assertTrue(store.setFeedbackOnLast(ferrari, CarFeedback.NO_FUNCIONO))
        val history = store.history(ferrari)
        assertEquals(CarFeedback.NO_FUNCIONO, history[0].feedback)
        assertNull(history[1].feedback)
    }

    @Test
    fun restablecerBorraSoloEseCoche() {
        val store = tempStore()
        store.record(ferrari, "Amortiguación +5", "prueba",
            deltas = mapOf("damperPercent" to 5))
        store.record(porsche, "Amortiguación +5", "prueba",
            deltas = mapOf("damperPercent" to 5))

        assertTrue(store.resetCar(ferrari))
        assertNull(store.memory(ferrari))
        assertTrue(store.adjustments(ferrari).isOriginal)
        assertEquals(5, store.adjustments(porsche).deltas["damperPercent"])
        assertFalse(store.resetCar(ferrari))
    }

    @Test
    fun historialAcotadoPorCoche() {
        val store = tempStore()
        repeat(CarMemoryStore.MAX_HISTORY_PER_CAR + 5) { i ->
            store.record(ferrari, "cambio $i", "prueba")
        }
        val history = store.history(ferrari)
        assertEquals(CarMemoryStore.MAX_HISTORY_PER_CAR, history.size)
        assertEquals("cambio 5", history.first().what)
    }

    // ---------------------------------------------------------- codec puro

    @Test
    fun codecIdaYVueltaConTextoDificil() {
        val memories = listOf(
            CarMemory(
                adjustments = CarAdjustments(
                    ferrari, ffbOffsetPoints = -5,
                    deltas = mapOf("damperPercent" to 10, "eqBand4" to -5),
                ),
                history = listOf(
                    CarMemoryEntry(
                        id = 7, carId = ferrari, timestampMillis = 123456789L,
                        what = "Amortiguación +5\tcon tabulador\ny salto \\ barra",
                        why = "Consejo del copiloto: «se me va»",
                        symptom = "SOBREVIRAJE_SALIDA",
                        appliedDeltas = mapOf("damperPercent" to 5),
                        appliedFfbOffsetDelta = -5,
                        feedback = CarFeedback.FUNCIONO,
                    ),
                    CarMemoryEntry(
                        id = 8, carId = ferrari, timestampMillis = 123456790L,
                        what = "Fricción -5", why = "prueba", undone = true,
                    ),
                ),
            ),
            CarMemory(CarAdjustments(porsche)),
        )
        val encoded = CarMemoryCodec.encode(memories)
        val decoded = CarMemoryCodec.decode(encoded)
        // Orden determinista por carId: ac:... antes que acc:...
        assertEquals(listOf(porsche, ferrari), decoded.map { it.carId })
        assertEquals(memories[0], decoded.first { it.carId == ferrari })
        assertEquals(memories[1], decoded.first { it.carId == porsche })
        // Codificar lo decodificado da el mismo texto.
        assertEquals(encoded, CarMemoryCodec.encode(decoded))
    }

    @Test
    fun codecVacio() {
        assertEquals(emptyList<CarMemory>(), CarMemoryCodec.decode(""))
        assertEquals(
            emptyList<CarMemory>(),
            CarMemoryCodec.decode(CarMemoryCodec.encode(emptyList())),
        )
    }

    @Test
    fun codecRechazaCorrupcionSinBorrarNada() {
        assertThrowsCarMemory { CarMemoryCodec.decode("OTRA-COSA\t1\n") }
        assertThrowsCarMemory { CarMemoryCodec.decode("MOZA-CAR-MEMORY\t99\n") }
        assertThrowsCarMemory {
            CarMemoryCodec.decode("MOZA-CAR-MEMORY\t1\nCAR\t$ferrari\t0\tmaximumTorquePercent=5\n")
        }
        assertThrowsCarMemory {
            CarMemoryCodec.decode("MOZA-CAR-MEMORY\t1\nCAR\t$ferrari\t50\t-\n")
        }
        assertThrowsCarMemory {
            CarMemoryCodec.decode(
                "MOZA-CAR-MEMORY\t1\nENTRY\t$ferrari\t1\t0\tqué\tpor qué\t-\t-\t0\t-\t0\n"
            )
        }
        assertThrowsCarMemory {
            CarMemoryCodec.decode("MOZA-CAR-MEMORY\t1\nCAR\t$ferrari\t0\t-\nCAR\t$ferrari\t0\t-\n")
        }
    }

    @Test
    fun archivoCorruptoLanzaYNoSeSobreescribe() {
        val dir = Files.createTempDirectory("car-memory-corrupt").toFile()
        val file = File(dir, CarMemoryStore.FILE_NAME)
        file.writeText("basura", Charsets.UTF_8)
        val store = CarMemoryStore(dir)
        assertThrowsCarMemory { store.adjustments(ferrari) }
        assertEquals("basura", file.readText(Charsets.UTF_8))
    }

    // ---------------------------------------------------------- utilidades

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        try {
            block()
            fail("Se esperaba IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            // esperado
        }
    }

    private fun assertThrowsCarMemory(block: () -> Unit) {
        try {
            block()
            fail("Se esperaba CarMemoryException")
        } catch (e: CarMemoryException) {
            // esperado
        }
    }
}
