package com.alberto.mozar3.data

import android.content.Context

/**
 * Descripciones de presentación de los 232 coches (AC + ACC), en español.
 *
 * Fuente: asset `descripciones-v1.csv` (columnas profile_id,dificultad,
 * descripcion), generado por `app/tools/gen_descripciones.py` desde
 * perfiles-v3 + cars-catalog. La dificultad es fácil|media|difícil según
 * clase, esfuerzo, ángulo y servo; el texto es solo presentación para
 * pantalla/voz: no contiene ajustes ni se aplica al R3.
 */
data class CarDescription(
    val profileId: String,
    val dificultad: String,
    val descripcion: String,
)

object CarDescriptions {

    private const val ASSET_NAME = "descripciones-v1.csv"
    private val DIFICULTADES = setOf("fácil", "media", "difícil")

    /** Lee el asset empaquetado y lo parsea. */
    fun load(context: Context): Map<String, CarDescription> =
        context.assets.open(ASSET_NAME).bufferedReader(Charsets.UTF_8).use {
            parse(it.readText())
        }

    /**
     * Parsea el CSV (RFC 4180: comillas, comillas escapadas "" y saltos de
     * línea dentro de celda). Exige la cabecera exacta, dificultad válida,
     * descripción no vacía e ids únicos; cualquier desviación es error,
     * no se corrige en silencio.
     */
    fun parse(csv: String): Map<String, CarDescription> {
        val rows = parseCsvRows(csv).filter { row -> row.any { it.isNotBlank() } }
        require(rows.size >= 2) { "descripciones-v1.csv sin filas de datos" }
        val header = rows.first().map { it.trim() }
        require(header == listOf("profile_id", "dificultad", "descripcion")) {
            "Cabecera inesperada en descripciones-v1.csv: $header"
        }
        val result = linkedMapOf<String, CarDescription>()
        rows.drop(1).forEachIndexed { index, row ->
            val linea = index + 2
            require(row.size == 3) { "Línea $linea: ${row.size} celdas, esperadas 3" }
            val profileId = row[0].trim()
            val dificultad = row[1].trim()
            val descripcion = row[2].trim()
            require(profileId.isNotEmpty()) { "Línea $linea: profile_id vacío" }
            require(dificultad in DIFICULTADES) {
                "Línea $linea ($profileId): dificultad inválida '$dificultad'"
            }
            require(descripcion.isNotEmpty()) {
                "Línea $linea ($profileId): descripción vacía"
            }
            require(!result.containsKey(profileId)) {
                "Línea $linea: profile_id duplicado '$profileId'"
            }
            result[profileId] = CarDescription(profileId, dificultad, descripcion)
        }
        return result
    }

    /** Parser CSV RFC 4180 mínimo, sin dependencias externas. */
    private fun parseCsvRows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        val s = text.removePrefix("\uFEFF")
        while (i < s.length) {
            val ch = s[i]
            when {
                inQuotes && ch == '"' && i + 1 < s.length && s[i + 1] == '"' -> {
                    cell.append('"'); i += 2
                }
                ch == '"' -> { inQuotes = !inQuotes; i++ }
                !inQuotes && ch == ',' -> { row.add(cell.toString()); cell.clear(); i++ }
                !inQuotes && (ch == '\n' || ch == '\r') -> {
                    row.add(cell.toString()); cell.clear(); rows.add(row); row = mutableListOf()
                    if (ch == '\r' && i + 1 < s.length && s[i + 1] == '\n') i++
                    i++
                }
                else -> { cell.append(ch); i++ }
            }
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row.add(cell.toString()); rows.add(row) }
        require(!inQuotes) { "CSV con comillas sin cerrar" }
        return rows
    }
}
