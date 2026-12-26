package com.alberto.mozar3.voice

/**
 * Frases de salida del copiloto (B7-5): texto breve y natural en español
 * para que lo lea el TTS, como hablaría un copiloto, no una máquina.
 *
 * Solo genera texto: no habla, no guarda estado y no decide nada. Quien
 * llama (SpeechController/UI) decide si se dice según los ajustes de voz;
 * si la voz está desactivada, simplemente no se usa el texto.
 *
 * Variación determinista: cada función acepta [variant] (contador o
 * semilla del llamante, 0 por defecto) y rota entre 2-3 formulaciones
 * con módulo positivo. Sin aleatoriedad: misma entrada, misma frase,
 * así que todo es testeable. Un contador que crece da variedad sin
 * repetir siempre la misma coletilla.
 *
 * Cada frase confirma qué cambió y, solo donde encaja, sugiere el
 * siguiente paso corto («¿salimos?», «pruébalo»). Nada de «Operación
 * completada» ni jerga de sistema.
 */
object CopilotPhrases {

    /** Saludo al abrir la escucha. Invita a pedir coche o ajuste. */
    fun greeting(variant: Int = 0): String = pick(
        variant,
        "Hola. ¿Qué coche llevamos hoy?",
        "Buenas. ¿Coche o ajuste? Lo dejo listo.",
        "Aquí estoy. ¿El de siempre o cambiamos?",
    )

    /**
     * Perfil de coche aplicado. [game] puede venir vacío si no se sabe
     * el juego; entonces no se menciona.
     */
    fun appliedCar(carName: String, game: String, variant: Int = 0): String {
        val car = clean(carName).ifBlank { "tu coche" }
        val juego = clean(game)
        return if (juego.isBlank()) {
            pick(
                variant,
                "Listo: $car. ¿Salimos?",
                "$car cargado. Cuando quieras.",
                "Ya tienes el $car. A pista.",
            )
        } else {
            pick(
                variant,
                "Listo: $car en $juego. ¿Salimos?",
                "$car cargado para $juego. Cuando quieras.",
                "Ya tienes el $car de $juego. A pista.",
            )
        }
    }

    /**
     * Parámetro aplicado. [valueText] ya viene formateado para oírlo
     * (p. ej. «70 por ciento», «900 grados»), no un número crudo.
     */
    fun appliedParam(paramName: String, valueText: String, variant: Int = 0): String {
        val param = clean(paramName).ifBlank { "El ajuste" }
        val value = clean(valueText).ifBlank { "como pediste" }
        return pick(
            variant,
            "${capFirst(param)} a $value. Pruébalo.",
            "Hecho: $param en $value.",
            "${capFirst(param)}, $value. ¿Mejor así?",
        )
    }

    /** Cambio deshecho: se vuelve a lo de antes. */
    fun undone(variant: Int = 0): String = pick(
        variant,
        "Deshecho. Volvemos a lo de antes.",
        "Vale, lo dejo como estaba.",
        "Marcha atrás hecha. Como antes.",
    )

    /**
     * Fuerza (FFB) subida; [newFfb] es el nuevo valor en porcentaje.
     * Se acota a 0-100 y se dice «por ciento» para que el TTS lo lea bien.
     */
    fun harder(newFfb: Int, variant: Int = 0): String {
        val ffb = newFfb.coerceIn(0, 100)
        return pick(
            variant,
            "Más duro: fuerza al $ffb por ciento. Pruébalo.",
            "Subo la fuerza al $ffb por ciento.",
            "Volante más firme, $ffb por ciento. ¿Así?",
        )
    }

    /** Fuerza (FFB) bajada; [newFfb] es el nuevo valor en porcentaje. */
    fun softer(newFfb: Int, variant: Int = 0): String {
        val ffb = newFfb.coerceIn(0, 100)
        return pick(
            variant,
            "Más suave: fuerza al $ffb por ciento. Pruébalo.",
            "Bajo la fuerza al $ffb por ciento.",
            "Volante más ligero, $ffb por ciento. ¿Así?",
        )
    }

    /**
     * Pide confirmación antes de un cambio serio. [action] describe lo
     * que se haría, en infinitivo si puede ser («subir la fuerza al 90
     * por ciento»); la pregunta funciona también con un sintagma corto.
     */
    fun askConfirm(action: String, variant: Int = 0): String {
        val accion = clean(action).ifBlank { "hacer ese cambio" }
        return pick(
            variant,
            "¿${capFirst(accion)}? Di sí o no.",
            "¿Lo hago: $accion?",
            "Antes de tocar nada: ¿$accion?",
        )
    }

    /**
     * Desambiguación de coche: enumera las [options] tal cual vienen
     * (el llamante pasa la lista corta de candidatos). Sin opciones,
     * pregunta en abierto; con una, la propone para confirmar.
     */
    fun askWhichCar(options: List<String>, variant: Int = 0): String {
        val coches = options.map { clean(it) }.filter { it.isNotBlank() }
        return when (coches.size) {
            0 -> pick(
                variant,
                "¿Qué coche quieres?",
                "Dime qué coche buscas.",
                "¿Con qué coche salimos?",
            )
            1 -> pick(
                variant,
                "¿El ${coches[0]}?",
                "¿Te refieres al ${coches[0]}?",
                "¿${coches[0]}, verdad?",
            )
            else -> {
                val lista = coches.dropLast(1).joinToString(", ") +
                    " o " + coches.last()
                pick(
                    variant,
                    "¿Cuál: $lista?",
                    "Tengo $lista. ¿Cuál?",
                    "¿${capFirst(lista)}?",
                )
            }
        }
    }

    /** No se entendió el comando: pide repetir, más corto. */
    fun notUnderstood(variant: Int = 0): String = pick(
        variant,
        "No te he pillado. Repítelo más corto, porfa.",
        "Perdona, eso no lo he entendido. ¿Otra vez?",
        "¿Cómo? Dime coche o ajuste y lo hago.",
    )

    /** Se perdió la conexión con el volante: avisa y da el siguiente paso. */
    fun disconnected(variant: Int = 0): String = pick(
        variant,
        "Se ha cortado la conexión con el volante. Revisa que esté encendido.",
        "Sin conexión con el R3. Cuando vuelva, seguimos.",
        "He perdido el volante. Acércalo y lo reintentamos.",
    )

    /**
     * Resumen del ajuste actual. [summary] ya viene en texto para oír
     * (p. ej. «Ferrari 296, fuerza al 70 por ciento»).
     */
    fun currentSetup(summary: String, variant: Int = 0): String {
        val resumen = clean(summary).ifBlank { "sin cambios, como lo dejaste" }
        return pick(
            variant,
            "Ahora llevas $resumen.",
            "Tal como está: $resumen.",
            "Tu ajuste actual: $resumen. ¿Tocamos algo?",
        )
    }

    // ------------------------------------------------------------------

    /** Rota formulaciones de forma determinista, también con negativos. */
    private fun pick(variant: Int, vararg phrases: String): String =
        phrases[Math.floorMod(variant, phrases.size)]

    /** Recorta espacios y el punto final para no duplicar puntuación. */
    private fun clean(text: String): String =
        text.trim().trimEnd('.', ' ').trim()

    private fun capFirst(text: String): String =
        text.replaceFirstChar { it.uppercaseChar() }
}
