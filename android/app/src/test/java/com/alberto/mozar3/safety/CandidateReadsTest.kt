package com.alberto.mozar3.safety

import com.alberto.mozar3.protocol.MozaCommands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Lista blanca de lecturas candidatas: solo huecos/vecinos documentados,
 * sin comandos conocidos duplicados ni peligrosos, y con una
 * interpretación que nunca da un comando por confirmado.
 */
class CandidateReadsTest {

    @Test
    fun `contiene los candidatos pedidos y vecinos documentados`() {
        // Pedidos expresamente + huecos tempranos y vecinos con semántica
        // parcial documentada (22 enable, 26 punto, 28 retain).
        assertEquals(
            setOf(3, 5, 6, 11, 21, 22, 26, 28, 29, 32, 33),
            CandidateReads.CMDS,
        )
        assertEquals(
            CandidateReads.CANDIDATES.map { it.cmd }.sorted(),
            CandidateReads.CANDIDATES.map { it.cmd },
        )
    }

    @Test
    fun `sin duplicados y cada candidato con hipotesis fuente y esperado`() {
        val cmds = CandidateReads.CANDIDATES.map { it.cmd }
        assertEquals(cmds.size, cmds.toSet().size)
        CandidateReads.CANDIDATES.forEach { candidate ->
            assertTrue(candidate.sourceEs.isNotBlank())
            assertTrue(candidate.expectedLabelEs.isNotBlank())
            assertTrue(candidate.noteEs.isNotBlank())
        }
    }

    @Test
    fun `no duplica comandos conocidos de la base`() {
        val known = MozaCommands.BaseParameter.values().map { it.cmd }.toSet()
        assertTrue(
            "Candidatos que ya son conocidos: ${CandidateReads.CMDS intersect known}",
            (CandidateReads.CMDS intersect known).isEmpty(),
        )
        // cmd12 (probable filtro, crudo 46) ya se lee por la vía normal.
        assertFalse(CandidateReads.isAllowed(12))
        // Curva FFB [34] tampoco es candidata: ya tiene lectura provisional.
        assertFalse(CandidateReads.isAllowed(34))
    }

    @Test
    fun `sin comandos peligrosos ni fuera de device 19 grupo 40`() {
        // Desactivar FFB, hueco amplio sin hipótesis, zona 46+ sin cota,
        // e interpolación/modo BLE/modo trabajo «main» (device 18):
        // ninguno entra en esta tanda de solo lectura.
        listOf(
            254, 35, 36, 37, 38, 39, 40, 41, 42, 43, 46, 47, 100,
            51, 52, 70, 71, 76, 77, 0, -1,
        ).forEach { cmd ->
            assertFalse("cmd $cmd no debería estar permitido", CandidateReads.isAllowed(cmd))
            assertNull(CandidateReads.interpret(cmd, 0))
        }
    }

    @Test
    fun `hipotesis cubren road interpolacion y limite suave`() {
        val byHypothesis = CandidateReads.CANDIDATES.groupBy { it.hypothesis }
        assertTrue(byHypothesis.containsKey(CandidateReads.Hypothesis.ROAD_SENSITIVITY))
        assertTrue(byHypothesis.containsKey(CandidateReads.Hypothesis.INTERPOLATION))
        assertTrue(byHypothesis.containsKey(CandidateReads.Hypothesis.SOFT_LIMIT))
        // Esperados oficiales: Road 9 (x1/x10), interpolación 0.
        byHypothesis.getValue(CandidateReads.Hypothesis.ROAD_SENSITIVITY).forEach {
            assertEquals(setOf(9, 90), it.expectedRawValues)
        }
        byHypothesis.getValue(CandidateReads.Hypothesis.INTERPOLATION).forEach {
            assertEquals(setOf(0), it.expectedRawValues)
        }
    }

    @Test
    fun `coincidir no confirma y el cero es evidencia debil`() {
        val road = CandidateReads.interpret(11, 9)!!
        assertEquals(CandidateReads.Verdict.MATCHES, road.verdict)
        assertTrue(road.summaryEs.contains("no confirma solo"))
        assertTrue(road.summaryEs.contains("app oficial"))

        val roadX10 = CandidateReads.interpret(33, 90)!!
        assertEquals(CandidateReads.Verdict.MATCHES, roadX10.verdict)

        val interpolation = CandidateReads.interpret(21, 0)!!
        assertEquals(CandidateReads.Verdict.MATCHES_WEAK_ZERO, interpolation.verdict)
        assertTrue(interpolation.summaryEs.contains("evidencia débil"))

        val softLimitOff = CandidateReads.interpret(29, 0)!!
        assertEquals(CandidateReads.Verdict.MATCHES_WEAK_ZERO, softLimitOff.verdict)
    }

    @Test
    fun `no coincidir avisa si el crudo parece otro ajuste`() {
        // 46 en un candidato de interpolación: parecería filtro (cmd12).
        val filterLike = CandidateReads.interpret(21, 46)!!
        assertEquals(CandidateReads.Verdict.DOES_NOT_MATCH, filterLike.verdict)
        assertTrue(filterLike.summaryEs.contains("cmd12"))

        // 9 en un candidato de interpolación: parecería Road Sensitivity.
        val roadLike = CandidateReads.interpret(32, 9)!!
        assertEquals(CandidateReads.Verdict.DOES_NOT_MATCH, roadLike.verdict)
        assertTrue(roadLike.summaryEs.contains("Road Sensitivity"))

        // 0 donde se esperaba Road 9: aviso genérico, sin concluir.
        val zero = CandidateReads.interpret(11, 0)!!
        assertEquals(CandidateReads.Verdict.DOES_NOT_MATCH, zero.verdict)
        assertTrue(zero.summaryEs.contains("demasiado común"))
    }

    @Test
    fun `sin esperado firme y sin respuesta no concluyen nada`() {
        val recorded = CandidateReads.interpret(3, 123)!!
        assertEquals(CandidateReads.Verdict.NO_EXPECTED, recorded.verdict)

        val retain = CandidateReads.interpret(28, 1)!!
        assertEquals(CandidateReads.Verdict.NO_EXPECTED, retain.verdict)

        val noResponse = CandidateReads.interpret(11, null)!!
        assertEquals(CandidateReads.Verdict.NO_RESPONSE, noResponse.verdict)
        assertTrue(noResponse.summaryEs.contains("No concluye nada"))
        assertTrue(noResponse.summaryEs.contains("no se ha escrito nada"))
    }

    @Test
    fun `interpretAll ordena completa ausentes e ignora fuera de lista`() {
        val rows = CandidateReads.interpretAll(
            listOf(
                CandidateReads.Result(33, 90),
                CandidateReads.Result(11, 9),
                CandidateReads.Result(12, 46), // conocido: se ignora
                CandidateReads.Result(254, 0), // peligroso: se ignora
            ),
        )
        assertEquals(CandidateReads.CANDIDATES.map { it.cmd }, rows.map { it.candidate.cmd })
        assertEquals(CandidateReads.Verdict.MATCHES, rows.first { it.candidate.cmd == 11 }.verdict)
        assertEquals(
            CandidateReads.Verdict.NO_RESPONSE,
            rows.first { it.candidate.cmd == 21 }.verdict,
        )
    }

    @Test
    fun `formato de fila cmd crudo hipotesis esperado veredicto`() {
        val row = CandidateReads.formatRow(CandidateReads.interpret(11, 9)!!)
        assertTrue(row.startsWith("cmd 11 · crudo 9 · Road Sensitivity"))
        assertTrue(row.contains("esperado 9 (×1) o 90 (×10)"))
        assertTrue(row.contains("no confirma solo"))

        val noResponse = CandidateReads.formatRow(CandidateReads.interpret(29, null)!!)
        assertTrue(noResponse.startsWith("cmd 29 · crudo sin respuesta"))
    }
}
