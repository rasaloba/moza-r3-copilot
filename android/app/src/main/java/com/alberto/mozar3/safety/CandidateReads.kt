package com.alberto.mozar3.safety

/**
 * Lista blanca SOLO LECTURA de comandos candidatos de la base (device 19,
 * grupo 40) para localizar ajustes que la app oficial muestra pero cuyo
 * cmd aún no está confirmado:
 *
 * - Road Sensitivity oficial = 9 (escala 0–10).
 * - Interpolación oficial = 0 (escala 0–10 en la UI del R3).
 * - Límite suave apagado (OFF) en la oficial.
 * - El filtro FFB ya tiene un probable: cmd12 leído = 46, que coincide con
 *   el preset oficial (46). Por eso cmd12 NO está aquí: ya es conocido y
 *   se lee por la vía normal de parámetros, no como candidato.
 *
 * Seguridad:
 * - Este objeto es solo datos e interpretación. No construye tramas, no
 *   envía nada y no ofrece ninguna vía de escritura: escribir un candidato
 *   sin confirmar está prohibido (research-20/02-filtro-ffb.md).
 * - Solo entran huecos/vecinos documentados de la numeración de base
 *   (ver [Candidate.sourceEs] por comando). Quedan fuera a propósito:
 *   los cmd ya conocidos de `MozaCommands.BaseParameter`, la curva FFB
 *   [34], el hueco amplio [35–43] y [46+] (sin vecindad semántica que
 *   acote una hipótesis), desactivar FFB [254], y todo lo que no sea
 *   device 19 / grupo 40 — en particular la interpolación «main»
 *   documentada (device 18, grupo 31, get [77]/set [76], payload sin
 *   confirmar), que no se lee en esta tanda.
 * - Un crudo que coincide con lo esperado NO confirma el comando: puede
 *   ser otro parámetro con el mismo valor (un 0, en especial, vale para
 *   casi todo). La confirmación exige cambiar solo ese ajuste en la app
 *   oficial y comprobar que esta lectura se mueve igual, y solo después
 *   plantear una escritura ±1 reversible.
 *
 * Integración (la hace el coordinador, fuera de este archivo): el
 * transporte debe exponer una lectura cruda que rechace todo cmd que no
 * pase [isAllowed], envíe la trama de lectura grupo 40/device 19 con
 * payload `00 01` por la cola de lectura (nunca la de escritura ni el
 * permiso acotado FFB), espere la respuesta espejo (grupo 0xA8, device
 * 0x31, mismo cmd) y devuelva el int16 BE o null si hay timeout. Ver
 * informe B5-4 para el cableado exacto.
 */
object CandidateReads {

    /** Valores oficiales actuales contra los que se compara (fotos/app oficial). */
    const val OFFICIAL_ROAD_SENSITIVITY: Int = 9 // escala UI 0–10
    const val OFFICIAL_INTERPOLATION: Int = 0 // escala UI 0–10
    /** Crudo ya leído en cmd12: probable filtro FFB (preset oficial 46). */
    const val KNOWN_CMD12_RAW: Int = 46

    enum class Hypothesis(val labelEs: String) {
        ROAD_SENSITIVITY("Road Sensitivity"),
        INTERPOLATION("Interpolación"),
        SOFT_LIMIT("Límite suave"),
        FFB_FILTER("Filtro FFB"),
        OTHER_CONTROL("Otro / control"),
    }

    data class Candidate(
        val cmd: Int,
        val hypothesis: Hypothesis,
        /** Qué debería leerse si la hipótesis y la escala supuesta aciertan. */
        val expectedLabelEs: String,
        /**
         * Crudos que contarían como «coincide». Vacío = sin esperado firme:
         * la lectura solo se registra, no se juzga. Incluir varias escalas
         * (×1/×10) refleja que la escala en cable no está confirmada.
         */
        val expectedRawValues: Set<Int>,
        /** Fuente documental del hueco/vecindad (research-20/ o apk-*.md). */
        val sourceEs: String,
        val noteEs: String,
    )

    /**
     * Candidatos en orden de lectura. El orden de hipótesis es una
     * conjetura por vecindad semántica, no evidencia: por eso
     * [interpret] también avisa si el crudo «parece» otro ajuste
     * (9/90 tipo Road, 46 tipo filtro, 0 genérico).
     */
    val CANDIDATES: List<Candidate> = listOf(
        Candidate(
            cmd = 3,
            hypothesis = Hypothesis.OTHER_CONTROL,
            expectedLabelEs = "sin esperado firme",
            expectedRawValues = emptySet(),
            sourceEs = "research-20/02-filtro-ffb.md: hueco temprano [3]",
            noteEs = "Entre FFB [2] e inercia [4]; puede ser un parámetro " +
                "retirado o de otro subsistema. Solo registrar.",
        ),
        Candidate(
            cmd = 5,
            hypothesis = Hypothesis.OTHER_CONTROL,
            expectedLabelEs = "sin esperado firme",
            expectedRawValues = emptySet(),
            sourceEs = "research-20/02-filtro-ffb.md: hueco temprano [5]",
            noteEs = "Entre inercia [4] y amortiguación [7]. Solo registrar.",
        ),
        Candidate(
            cmd = 6,
            hypothesis = Hypothesis.OTHER_CONTROL,
            expectedLabelEs = "sin esperado firme",
            expectedRawValues = emptySet(),
            sourceEs = "research-20/02-filtro-ffb.md: hueco temprano [6]",
            noteEs = "Entre inercia [4] y amortiguación [7]. Solo registrar.",
        ),
        Candidate(
            cmd = 11,
            hypothesis = Hypothesis.ROAD_SENSITIVITY,
            expectedLabelEs = "9 (×1) o 90 (×10)",
            expectedRawValues = setOf(
                OFFICIAL_ROAD_SENSITIVITY,
                OFFICIAL_ROAD_SENSITIVITY * 10,
            ),
            sourceEs = "research-20/02-filtro-ffb.md: candidato [11], entre " +
                "velocidad máxima [10] y cmd12 (probable filtro, crudo 46)",
            noteEs = "Zona de suavizado/detalle de la señal. Si da 0, " +
                "también podría ser la interpolación: no decide solo.",
        ),
        Candidate(
            cmd = 21,
            hypothesis = Hypothesis.INTERPOLATION,
            expectedLabelEs = "0 (interpolación oficial)",
            expectedRawValues = setOf(OFFICIAL_INTERPOLATION),
            sourceEs = "research-20/02-filtro-ffb.md: candidato [21], tras " +
                "ecualizador banda 5 [20] y antes de enable inercia [22]",
            noteEs = "Un 0 es evidencia débil: muchos parámetros valen 0. " +
                "Si da 46, ojo: parecería filtro, no interpolación.",
        ),
        Candidate(
            cmd = 22,
            hypothesis = Hypothesis.OTHER_CONTROL,
            expectedLabelEs = "1 si la inercia natural está activada (probable)",
            expectedRawValues = setOf(1),
            sourceEs = "apk-parameters.md / research-20/02-filtro-ffb.md: " +
                "[22] enable de inercia natural (+enable de [19])",
            noteEs = "Vecino documentado, no hueco: sirve de control de " +
                "que las lecturas desconocidas responden con sentido.",
        ),
        Candidate(
            cmd = 26,
            hypothesis = Hypothesis.OTHER_CONTROL,
            expectedLabelEs = "sin esperado firme (punto/inicio, valor desconocido)",
            expectedRawValues = emptySet(),
            sourceEs = "apk-parameters.md: amortiguación por velocidad " +
                "[25] (+punto [26]); research-20/wave2-parametros-v2.md",
            noteEs = "Vecino documentado de [25] (que vale 0 en el preset). " +
                "Solo registrar; no es objetivo de esta búsqueda.",
        ),
        Candidate(
            cmd = 28,
            hypothesis = Hypothesis.SOFT_LIMIT,
            expectedLabelEs = "sin esperado firme (retain: 0/1 según semántica)",
            expectedRawValues = emptySet(),
            sourceEs = "apk-parameters.md / apk-analysis.md: fuerza límite " +
                "suave [27] (+retain [28])",
            noteEs = "Que el límite suave esté apagado no predice el " +
                "retain: puede valer 0 o 1. Solo registrar.",
        ),
        Candidate(
            cmd = 29,
            hypothesis = Hypothesis.SOFT_LIMIT,
            expectedLabelEs = "0 (límite suave apagado)",
            expectedRawValues = setOf(0),
            sourceEs = "research-20/02-filtro-ffb.md: candidato [29], tras " +
                "límite suave [27/28] y antes de temperatura [30]",
            noteEs = "Un 0 es evidencia débil: también encaja con la " +
                "interpolación a 0 y con cualquier parámetro apagado.",
        ),
        Candidate(
            cmd = 32,
            hypothesis = Hypothesis.INTERPOLATION,
            expectedLabelEs = "0 (interpolación oficial)",
            expectedRawValues = setOf(OFFICIAL_INTERPOLATION),
            sourceEs = "research-20/02-filtro-ffb.md: candidato [32], tras " +
                "rigidez límite suave [31] y antes de la curva FFB [34]",
            noteEs = "Un 0 es evidencia débil. Si da 9/90, parecería " +
                "Road Sensitivity y habría que reordenar hipótesis.",
        ),
        Candidate(
            cmd = 33,
            hypothesis = Hypothesis.ROAD_SENSITIVITY,
            expectedLabelEs = "9 (×1) o 90 (×10)",
            expectedRawValues = setOf(
                OFFICIAL_ROAD_SENSITIVITY,
                OFFICIAL_ROAD_SENSITIVITY * 10,
            ),
            sourceEs = "research-20/02-filtro-ffb.md: candidato [33], tras " +
                "rigidez límite suave [31] y antes de la curva FFB [34]",
            noteEs = "Último hueco antes de la curva FFB. Si da 0, " +
                "también podría ser interpolación o límite suave apagado.",
        ),
    )

    /** Cmds permitidos, para que el transporte rechace cualquier otro. */
    val CMDS: Set<Int> = CANDIDATES.map { it.cmd }.toSet()

    fun isAllowed(cmd: Int): Boolean = cmd in CMDS

    fun candidate(cmd: Int): Candidate? = CANDIDATES.firstOrNull { it.cmd == cmd }

    /** Resultado crudo de una lectura: [raw] null = sin respuesta válida. */
    data class Result(val cmd: Int, val raw: Int?)

    enum class Verdict(val labelEs: String) {
        MATCHES("Coincide con lo esperado (no confirma solo)"),
        MATCHES_WEAK_ZERO("Coincide con 0 (evidencia débil, no confirma)"),
        DOES_NOT_MATCH("No coincide con lo esperado"),
        NO_EXPECTED("Sin esperado firme: solo registrado"),
        NO_RESPONSE("Sin respuesta"),
    }

    data class Interpretation(
        val candidate: Candidate,
        val raw: Int?,
        val verdict: Verdict,
        /** Frase completa para UI/registro, con avisos cruzados incluidos. */
        val summaryEs: String,
    )

    /**
     * Interpreta una lectura. Devuelve null si [cmd] no está en la lista
     * blanca: un cmd fuera de lista no se interpreta ni se presenta como
     * candidato, aunque alguien haya obtenido un valor por otra vía.
     */
    fun interpret(cmd: Int, raw: Int?): Interpretation? {
        val candidate = candidate(cmd) ?: return null
        if (raw == null) {
            return Interpretation(
                candidate, null, Verdict.NO_RESPONSE,
                "cmd $cmd: sin respuesta (timeout o comando no " +
                    "implementado). No concluye nada; no se ha escrito nada.",
            )
        }
        val verdict = when {
            candidate.expectedRawValues.isEmpty() -> Verdict.NO_EXPECTED
            raw in candidate.expectedRawValues && raw == 0 ->
                Verdict.MATCHES_WEAK_ZERO
            raw in candidate.expectedRawValues -> Verdict.MATCHES
            else -> Verdict.DOES_NOT_MATCH
        }
        val summary = buildString {
            append("cmd $cmd: crudo $raw, hipótesis ")
            append(candidate.hypothesis.labelEs)
            append(", esperado ${candidate.expectedLabelEs}. ")
            append(verdict.labelEs).append('.')
            crossFlags(candidate, raw).forEach { append(' ').append(it) }
            if (verdict == Verdict.MATCHES || verdict == Verdict.MATCHES_WEAK_ZERO) {
                append(
                    " Para confirmarlo: cambia solo ese ajuste en la app " +
                        "oficial, relee y comprueba que se mueve igual.",
                )
            }
        }
        return Interpretation(candidate, raw, verdict, summary)
    }

    /**
     * Interpreta la tanda completa en el orden de [CANDIDATES]. Los cmd
     * ausentes en [results] cuentan como sin respuesta; los cmd fuera de
     * la lista blanca se ignoran (nunca se presentan como candidatos).
     */
    fun interpretAll(results: Collection<Result>): List<Interpretation> {
        val byCmd = results.filter { isAllowed(it.cmd) }.associateBy { it.cmd }
        return CANDIDATES.map { candidate ->
            interpret(candidate.cmd, byCmd[candidate.cmd]?.raw)!!
        }
    }

    /** Fila de tabla para UI/registro: cmd / crudo / hipótesis / esperado / veredicto. */
    fun formatRow(interpretation: Interpretation): String {
        val c = interpretation.candidate
        val rawLabel = interpretation.raw?.toString() ?: "sin respuesta"
        return "cmd ${c.cmd} · crudo $rawLabel · ${c.hypothesis.labelEs} · " +
            "esperado ${c.expectedLabelEs} · ${interpretation.verdict.labelEs}"
    }

    /**
     * Avisos cuando el crudo «parece» otro ajuste distinto del hipotetizado.
     * Son pistas para reordenar hipótesis, nunca una identificación.
     */
    private fun crossFlags(candidate: Candidate, raw: Int): List<String> {
        val flags = mutableListOf<String>()
        if (raw == KNOWN_CMD12_RAW &&
            candidate.hypothesis != Hypothesis.FFB_FILTER
        ) {
            flags += "Ojo: 46 es el crudo del probable filtro FFB ya " +
                "visto en cmd12; aquí podría ser otra cosa con el mismo valor."
        }
        if ((raw == OFFICIAL_ROAD_SENSITIVITY ||
                raw == OFFICIAL_ROAD_SENSITIVITY * 10) &&
            candidate.hypothesis != Hypothesis.ROAD_SENSITIVITY
        ) {
            flags += "Ojo: $raw encaja con Road Sensitivity oficial 9 " +
                "(×1/×10), aunque la hipótesis de este cmd era otra."
        }
        if (raw == 0 && candidate.expectedRawValues.isNotEmpty() &&
            0 !in candidate.expectedRawValues
        ) {
            flags += "Un 0 también encajaría con interpolación a 0 o " +
                "límite suave apagado, pero es un valor demasiado común " +
                "para concluir nada."
        }
        return flags
    }
}
