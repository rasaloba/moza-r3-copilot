package com.alberto.mozar3.safety

/**
 * Restauración de la configuración conocida de Alberto (B6-4) y centrado
 * de volante diferido. Lógica pura: aquí no se envía nada al hardware.
 *
 * Configuración conocida (app oficial / lecturas reales 2026-12-26):
 * ángulo 900° totales, FFB 70 %, par 100 %, damper 20, fricción 15,
 * inercia natural (cmd4) 300, velocidad máxima 20, ecualizador
 * 130/140/160/170/150/0, invertir FFB desactivado y protección de
 * manos activada. El ángulo va en los dos parámetros que la oficial
 * mostraba a 900° (límite cmd1 y ángulo del juego cmd23, ambos crudo
 * 450 por lado): restaurar solo uno dejaría el otro donde lo hubiera
 * dejado un perfil.
 *
 * La aplicación real la hace SafeApply con [targetSafeApply]: snapshot
 * previo leído de los 16 parámetros (si una lectura falla, no se
 * escribe nada), orden seguro, verificación por lectura de vuelta de
 * todo el conjunto, rollback si algo no coincide y deshacer posterior
 * con el snapshot (`SafeApply.undo`). La UI exige confirmación expresa
 * mostrando [resumenEs] antes de llamar; SafeApply además pediría
 * confirmación por cambio en bloque (>= 6 parámetros).
 *
 * Fuera a propósito: muelle (cmd9, escala sin confirmar, ver
 * [CentradoVolanteDiferido]), inercia cmd19, filtro cmd12, speed
 * damper, soft-limit, pedales y cualquier dato de perfiles.
 */
object KnownConfigRestore {

    const val TITULO_ES: String = "Restaurar configuración conocida de Alberto"

    data class Entry(
        /** Id de pantalla Base / [BaseManualPlan], p. ej. "ffb". */
        val screenId: String,
        /** Id canónico SafeApply/transporte, p. ej. "gameFfbPercent". */
        val safeId: String,
        val labelEs: String,
        /** Valor destino en unidades UI/oficiales. */
        val valorUi: Int,
        /** Valor tal como se muestra en la confirmación. */
        val valorLabelEs: String,
    )

    val entries: List<Entry> = listOf(
        Entry("angle", "steeringAngleDegreesTotal",
            "Ángulo máximo de giro", 900, "900° totales (450 por lado)"),
        Entry("game_angle", "gameSteeringAngleDegreesTotal",
            "Ángulo del juego", 900, "900° totales (450 por lado)"),
        Entry("ffb", "gameFfbPercent", "Fuerza FFB del juego", 70, "70 %"),
        Entry("torque", "maximumTorquePercent", "Par máximo", 100, "100 %"),
        Entry("damper", "damperPercent", "Amortiguación natural", 20, "20"),
        Entry("friction", "frictionPercent", "Fricción natural", 15, "15"),
        Entry("inertia_cmd4", "naturalInertia", "Inercia natural", 300, "300"),
        Entry("max_speed", "maxSteeringSpeed", "Velocidad máxima", 20, "20 %"),
        Entry("eq1", "eqBand1", "Ecualizador · 7,5 Hz", 130, "130"),
        Entry("eq2", "eqBand2", "Ecualizador · 13 Hz", 140, "140"),
        Entry("eq3", "eqBand3", "Ecualizador · 22,5 Hz", 160, "160"),
        Entry("eq4", "eqBand4", "Ecualizador · 39 Hz", 170, "170"),
        Entry("eq5", "eqBand5", "Ecualizador · 60 Hz", 150, "150"),
        Entry("eq6", "eqBand6", "Ecualizador · 100 Hz", 0, "0"),
        Entry("invert_ffb", "ffbReversed",
            "Invertir fuerza del juego", 0, "desactivado"),
        Entry("hand_protection", "safeDriving",
            "Protección de manos", 1, "activada"),
    )

    /** Destino para `SafeApply.apply` (unidades UI, ids canónicos). */
    val targetSafeApply: Map<String, Int> =
        entries.associate { it.safeId to it.valorUi }

    /** Destino por id de pantalla Base (unidades UI). */
    val targetScreen: Map<String, Int> =
        entries.associate { it.screenId to it.valorUi }

    /** Líneas exactas para el diálogo de confirmación. */
    val resumenEs: List<String> =
        entries.map { "${it.labelEs}: ${it.valorLabelEs}" }

    /**
     * Crudo de cable esperado por id de pantalla, según las escalas
     * confirmadas de [BaseManualPlan] (ángulo total/2; FFB, damper,
     * fricción, inercia natural y velocidad ×10; resto ×1).
     */
    fun crudoEsperadoPorScreenId(): Map<String, Int> =
        entries.associate { entry ->
            entry.screenId to BaseManualPlan.uiToRaw(entry.screenId, entry.valorUi)
                .getOrThrow()
        }

    /**
     * Autocomprobación de la tabla: cada destino debe estar en la lista
     * blanca escribible de Base, con escala confirmada y dentro de
     * rango. Devuelve los problemas (vacío = tabla sana). Si algún día
     * una entrada dejara de ser escribible, la restauración debe
     * rechazarse entera, no aplicarse a medias en silencio.
     */
    fun problemas(): List<String> {
        val problemas = mutableListOf<String>()
        if (entries.map { it.screenId }.distinct().size != entries.size) {
            problemas += "Ids de pantalla duplicados en la configuración conocida."
        }
        if (entries.map { it.safeId }.distinct().size != entries.size) {
            problemas += "Ids SafeApply duplicados en la configuración conocida."
        }
        for (entry in entries) {
            val spec = BaseManualPlan.spec(entry.screenId)
            when {
                spec == null ->
                    problemas += "«${entry.screenId}» no está en la lista blanca de Base."
                !spec.writable ->
                    problemas += "«${entry.labelEs}» es de solo lectura; fuera de la restauración."
                !spec.scaleConfirmed ->
                    problemas += "«${entry.labelEs}» tiene la escala sin confirmar."
                else -> problemas += BaseManualPlan.validateUi(entry.screenId, entry.valorUi)
            }
            if (Blacklist.isBlacklisted(entry.safeId)) {
                problemas += "«${entry.safeId}» está en la lista negra."
            }
        }
        return problemas
    }
}

/**
 * «Centrar volante» diferido: NO se habilita escritura del muelle.
 *
 * El muelle/centrado es el cmd9 de la base. En el R3 de Alberto la app
 * oficial muestra Wheel Spring 0 y la lectura cruda es 0: un 0 vale en
 * cualquier escala, así que no distingue ×1 de ×10 (probable ×10 como
 * damper/fricción, pero sin confirmar). Escribir un crudo 100 sería
 * 10 % si ×10 o 100 % si ×1: con hardware FFB eso no se adivina.
 * Por eso el botón queda deshabilitado y sin acción, y el descriptor
 * SafeApply del muelle sigue con `commandConfirmed = false`.
 *
 * Prueba que lo desbloquea (solo lectura desde esta app):
 *  1. En la app oficial, poner Wheel Spring a 25 %.
 *  2. Volver aquí, conectar y pulsar «Leer valores»: mirar el crudo
 *     de «Muelle / centrado» (cmd9 se lee, no se escribe).
 *     Crudo 25 => escala ×1; crudo 250 => escala ×10.
 *  3. En la oficial, volver a dejar Wheel Spring a 0 % y releer aquí
 *     hasta ver crudo 0, para no dejar el muelle puesto.
 * Solo con esa escala confirmada se podrá diseñar el centrado
 * (subir muelle, esperar, restaurar el valor previo leído, verificar
 * leyendo), en una fase posterior y con Alberto presente.
 */
object CentradoVolanteDiferido {

    /** false siempre en esta versión: el botón no envía ningún comando. */
    const val HABILITADO: Boolean = false

    /** Cmd del muelle en la base (device 19). Solo se lee. */
    const val CMD_MUELLE: Int = 9

    /** Valor oficial observado y crudo leído: 0/0, no distingue escala. */
    const val OFICIAL_OBSERVADO: Int = 0
    const val CRUDO_OBSERVADO: Int = 0

    /** Valor de la prueba en la oficial: lejos de 0 y de un muelle duro. */
    const val VALOR_PRUEBA_OFICIAL_PORCENTAJE: Int = 25

    const val MOTIVO_ES: String =
        "Todavía no se puede centrar desde aquí: la escala del muelle " +
            "(cmd9) no está confirmada. En tu R3 la oficial muestra " +
            "Wheel Spring 0 y leemos crudo 0, y un 0 vale igual si la " +
            "escala es ×1 o ×10. Escribir a ciegas podría poner el " +
            "muelle al 100 % en vez de al 10 %, así que no se envía " +
            "ningún comando de muelle."

    val pasosPruebaEs: List<String> = listOf(
        "En la app oficial de Moza, pon Wheel Spring a " +
            "$VALOR_PRUEBA_OFICIAL_PORCENTAJE %.",
        "Vuelve aquí, conecta el R3 y pulsa «Leer valores». Mira el " +
            "crudo de «Muelle / centrado»: si lee 25, la escala es ×1; " +
            "si lee 250, la escala es ×10.",
        "En la oficial, deja Wheel Spring otra vez a 0 % y relee aquí " +
            "hasta ver crudo 0, para no dejar el muelle puesto.",
        "Con la escala confirmada así, el centrado se podrá habilitar " +
            "en una versión siguiente, con copia previa y verificación " +
            "por lectura.",
    )

    /**
     * Interpreta el crudo leído tras poner la oficial a
     * [VALOR_PRUEBA_OFICIAL_PORCENTAJE] %. Devuelve el factor de escala
     * confirmado (1 o 10) o null si la lectura no lo confirma (0 sigue
     * sin distinguir; cualquier otro valor no se asume: se repite la
     * prueba, no se adivina).
     */
    fun escalaConfirmadaPorCrudo(crudoLeido: Int): Int? = when (crudoLeido) {
        VALOR_PRUEBA_OFICIAL_PORCENTAJE -> 1
        VALOR_PRUEBA_OFICIAL_PORCENTAJE * 10 -> 10
        else -> null
    }
}
