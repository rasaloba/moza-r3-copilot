package com.alberto.mozar3.ui

import com.alberto.mozar3.ui.strings.UiLanguage
import com.alberto.mozar3.ui.strings.t
import com.alberto.mozar3.voice.VoiceLanguage

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * Pantallas de Volante (aro ESX) y Pedales (SR-P Lite + Performance Kit).
 *
 * Reglas de seguridad que impone esta UI (ver research-20/03 y 17):
 * - Los LED del ESX NO están confirmados (device wheel 21–24 e IDs del grupo 63
 *   son solo probables; los IDs del dash, device 20, no son del aro). Por tanto
 *   todo control LED se muestra como «No disponible» y deshabilitado: esta
 *   pantalla nunca debe enviar comandos LED hasta validarlos en el hardware.
 * - Pedales: salida en vivo de solo lectura; las curvas se eligen por formas
 *   con nombre, nunca dictando decimales. Sin embrague, sin mBooster, sin
 *   invertir pedal y sin calibración (app oficial).
 * - Una sola progresividad por software en el freno: en ACC la pone el juego
 *   (Brake Gamma 1,50) con curva Moza lineal; en AC Xbox, sin gamma en el
 *   menú, se emula con la curva Moza. Nunca ambas capas a la vez.
 *
 * Composables sin estado propio de negocio: todo llega por parámetros y sale
 * por callbacks, para que la capa BLE/voz decida qué se puede aplicar.
 */

// ---------------------------------------------------------------------------
// Modelo de presentación
// ---------------------------------------------------------------------------

/** Juego activo a efectos de dónde vive la progresividad del freno. */
enum class JuegoGamma(val etiqueta: String) {
    ACC("Competizione"),
    AC("Assetto Corsa"),
}

/** Capa que aporta la progresividad del freno. Solo una puede estar activa. */
enum class CapaGamma(val etiqueta: String) {
    JUEGO("Gamma en el juego"),
    CURVA_MOZA("Curva Moza"),
}

/** Capa recomendada por juego: ACC expone Brake Gamma; AC en Xbox no. */
fun capaGammaRecomendada(juego: JuegoGamma): CapaGamma = when (juego) {
    JuegoGamma.ACC -> CapaGamma.JUEGO
    JuegoGamma.AC -> CapaGamma.CURVA_MOZA
}

/**
 * Curva de pedal con nombre. [puntosY] son las salidas Y1–Y5 en % para
 * entradas supuestas 0/25/50/75/100 % del recorrido (abscisas por confirmar
 * leyendo la curva actual; la UI solo las usa para la vista previa).
 */
data class CurvaPedal(
    val id: String,
    val nombre: String,
    val descripcion: String,
    val puntosY: List<Float>,
) {
    init {
        require(puntosY.size == 5) { "Una curva Moza tiene 5 puntos Y1–Y5" }
        require(puntosY.all { it in 0f..100f }) { "Puntos Y fuera de 0–100 %" }
    }
}

object CurvasPedal {
    val Lineal = CurvaPedal(
        id = "lineal",
        nombre = "Lineal",
        descripcion = "La señal crece igual que el recorrido.",
        puntosY = listOf(0f, 25f, 50f, 75f, 100f),
    )

    // Freno: emulación de gamma 1,50 (y = x^1,5) y forma directa (gamma ~0,8).
    val FrenoMasProgresiva = CurvaPedal(
        id = "freno_mas_progresiva",
        nombre = "Más progresiva",
        descripcion = "Suave al principio y firme al final. Equivale a una gamma de 1,50.",
        puntosY = listOf(0f, 13f, 35f, 65f, 100f),
    )
    val FrenoMasDirecta = CurvaPedal(
        id = "freno_mas_directa",
        nombre = "Más directa",
        descripcion = "Frena antes con poco recorrido. Úsala solo si te falta recorrido útil.",
        puntosY = listOf(0f, 33f, 57f, 79f, 100f),
    )

    // Acelerador por clase (research-20/17): formas con nombre, no decimales.
    val AceleradorCasiLineal = CurvaPedal(
        id = "acel_casi_lineal",
        nombre = "Casi lineal",
        descripcion = "Inicio suave. Recomendada en GT3, GT2-GTE, GT1 y GT4.",
        puntosY = listOf(0f, 22f, 47f, 74f, 100f),
    )
    val AceleradorSuave = CurvaPedal(
        id = "acel_suave",
        nombre = "Suave al principio",
        descripcion = "Dosifica la salida de curva. Para coches potentes o sin control de tracción útil.",
        puntosY = listOf(0f, 20f, 45f, 72f, 100f),
    )
    val AceleradorProgresiva = CurvaPedal(
        id = "acel_progresiva",
        nombre = "Progresiva",
        descripcion = "Muy modulable a medio gas. Para históricos, clásicos y rally.",
        puntosY = listOf(0f, 18f, 42f, 70f, 100f),
    )
    val AceleradorDirecta = CurvaPedal(
        id = "acel_directa",
        nombre = "Directa",
        descripcion = "Respuesta inmediata al principio. Pensada para drift.",
        puntosY = listOf(0f, 26f, 52f, 77f, 100f),
    )

    val freno: List<CurvaPedal> = listOf(Lineal, FrenoMasProgresiva, FrenoMasDirecta)
    val acelerador: List<CurvaPedal> = listOf(
        Lineal,
        AceleradorCasiLineal,
        AceleradorSuave,
        AceleradorProgresiva,
        AceleradorDirecta,
    )
}

/**
 * Salida en vivo de pedales en % (solo lectura, device 25 grupo 37);
 * null = todavía sin leer o sin respuesta (nunca inventar un %).
 * [embraguePorcentaje] solo se rellena si el cmd [3] responde (en el
 * SR-P Lite de 2 pedales lo normal es que no responda y no se muestra).
 * [diagnosticoEs] explica el estado (sin conexión / sin respuesta /
 * responde: si aquí se mueve y en el juego no, es el perfil del juego);
 * [detalleCrudoEs] trae el crudo de cable para cerrar la escala.
 */
data class PedalesEnVivo(
    val aceleradorPorcentaje: Float? = null,
    val frenoPorcentaje: Float? = null,
    val embraguePorcentaje: Float? = null,
    val lecturaPausada: Boolean = false,
    val diagnosticoEs: String? = null,
    val detalleCrudoEs: String? = null,
)

// ---------------------------------------------------------------------------
// Pantalla Volante (ESX)
// ---------------------------------------------------------------------------

/**
 * Volante ESX. Todos los controles LED están deshabilitados y marcados
 * «No disponible» porque sus comandos no están confirmados en este aro.
 * [brilloLeido] solo se muestra si algún día se lee de verdad; por defecto
 * se presenta «Sin leer».
 */
@Composable
fun WheelScreen(
    aroDetectado: Boolean,
    modoSoloLectura: Boolean,
    brilloLeido: Int? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            t("Volante"),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() },
        )

        if (modoSoloLectura) {
            AvisoTarjeta(
                titulo = "Modo solo lectura",
                texto = "Puedes consultar valores, pero desde esta pantalla " +
                    "no se escribirá ningún ajuste.",
            )
        }

        if (aroDetectado) {
            Text(t("Aro ESX detectado"), style = MaterialTheme.typography.titleMedium)
        } else {
            AvisoTarjeta(
                titulo = "No se detecta el aro",
                texto = "No se ha confirmado el volante ESX (sin conexión " +
                    "con la base tampoco puede confirmarse). Revisa que " +
                    "está bien encajado. No se enviarán ajustes de LED.",
            )
        }

        // Vista previa: representación, no un control.
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(t("Luz de cambio"), style = MaterialTheme.typography.titleMedium)
                VistaPreviaLed()
                Text(
                    t("Vista previa de 10 LED. Es solo una representación; no cambia el volante."),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    t("En Xbox la telemetría de revoluciones la da la consola al R3; ") +
                        t("esta app no puede inyectarla y no se da por fiable hasta probarla en AC/ACC."),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        // Controles LED: no confirmados => no disponibles, siempre deshabilitados.
        ControlNoDisponible(
            titulo = "Brillo de los LED",
            ayuda = "Intensidad de la luz de cambio.",
            valorTexto = brilloLeido?.let { "$it " + t("de 15") } ?: t("Sin leer"),
        ) {
            Slider(
                value = (brilloLeido ?: 0).toFloat(),
                onValueChange = {},
                valueRange = 0f..15f,
                steps = 14,
                enabled = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = t("Brillo de los LED, no disponible") },
            )
        }

        ControlNoDisponible(
            titulo = "Luz de cambio",
            ayuda = "Indica el momento de subir de marcha con los LED.",
            valorTexto = t("Sin leer"),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(t("Activada"), style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = false,
                    onCheckedChange = null,
                    enabled = false,
                    modifier = Modifier.semantics {
                        contentDescription = t("Luz de cambio, no disponible")
                    },
                )
            }
        }

        ControlNoDisponible(
            titulo = "Modo de luz de cambio",
            ayuda = "Patrón de encendido de los LED al acercarse al corte.",
            valorTexto = t("Sin leer"),
        )

        ControlNoDisponible(
            titulo = "Colores por LED",
            ayuda = "Color de cada LED de la tira de revoluciones.",
            valorTexto = t("Sin leer"),
        )

        AvisoTarjeta(
            titulo = "Calibración y recentrado",
            texto = "Hazlos en la app oficial de Moza. Esta app no los ejecuta por seguridad.",
        )
    }
}

@Composable
private fun VistaPreviaLed() {
    // Degradado clásico verde→amarillo→rojo solo como representación visual.
    val colores = listOf(
        Color(0xFF2E7D32), Color(0xFF2E7D32), Color(0xFF66BB6A), Color(0xFF9CCC65),
        Color(0xFFFFEB3B), Color(0xFFFFC107), Color(0xFFFF9800), Color(0xFFFF5722),
        Color(0xFFF44336), Color(0xFFD32F2F),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                contentDescription =
                    t("Vista previa de 10 LED, de verde a rojo. No cambia el volante.")
            },
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        colores.forEach { color ->
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .background(color.copy(alpha = 0.45f), CircleShape),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Pantalla Pedales (SR-P Lite + Performance Kit)
// ---------------------------------------------------------------------------

/**
 * Pedales SR-P Lite con Performance Kit.
 *
 * [gammaFreno] es el objetivo global (1,50 de partida, prueba 1,30–1,80).
 * Según [juego], esa progresividad vive en una sola capa:
 * - ACC: Brake Gamma en el juego y curva Moza lineal (selector bloqueado).
 * - AC: curva Moza «Más progresiva» y sin gamma en el juego.
 * Los selectores de curva solo se habilitan si [escriturasValidadas]; en modo
 * solo lectura muestran la forma propuesta sin enviar nada.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PedalsScreen(
    enVivo: PedalesEnVivo,
    juego: JuegoGamma,
    gammaFreno: Float,
    curvaAcelerador: CurvaPedal,
    curvaFreno: CurvaPedal,
    modoSoloLectura: Boolean,
    escriturasValidadas: Boolean,
    onJuegoChange: (JuegoGamma) -> Unit,
    onGammaFrenoChange: (Float) -> Unit,
    onCurvaAceleradorChange: (CurvaPedal) -> Unit,
    onCurvaFrenoChange: (CurvaPedal) -> Unit,
    onPausarLectura: () -> Unit,
    onReanudarLectura: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val capa = capaGammaRecomendada(juego)
    val puedeElegirCurva = escriturasValidadas && !modoSoloLectura

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            t("Pedales"),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() },
        )

        AvisoTarjeta(
            titulo = "SR-P Lite con Performance Kit",
            texto = "Tu freno lleva el Performance Kit. El muelle y el elastómero dan la " +
                "resistencia física; esta app solo cambia la respuesta que recibe el juego.",
        )

        if (modoSoloLectura) {
            AvisoTarjeta(
                titulo = "Modo solo lectura",
                texto = "Puedes consultar valores, pero desde esta pantalla " +
                    "no se escribirá ningún ajuste.",
            )
        }

        // --- Salida en vivo (solo lectura) ---
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        t("Salida en vivo"),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
modifier = Modifier.heightIn(min = 48.dp),
                        onClick = if (enVivo.lecturaPausada) onReanudarLectura else onPausarLectura,
                    ) {
                        Text(if (enVivo.lecturaPausada) t("Reanudar lectura") else t("Pausar lectura"))
                    }
                }
                BarraPedal("Acelerador", enVivo.aceleradorPorcentaje)
                BarraPedal("Freno", enVivo.frenoPorcentaje)
                // Embrague solo si responde: el SR-P Lite es de 2 pedales.
                if (enVivo.embraguePorcentaje != null) {
                    BarraPedal("Embrague", enVivo.embraguePorcentaje)
                }
                AvisoReposoOFondo("acelerador", enVivo.aceleradorPorcentaje)
                AvisoReposoOFondo("freno", enVivo.frenoPorcentaje)
                Text(
                    t("Solo lectura (grupo 37): pisar los pedales no escribe ") +
                        t("ningún ajuste. Si las barras se mueven aquí pero el ") +
                        t("juego no reconoce los pedales, el problema está en ") +
                        t("el perfil del juego (asignación o inversión de ejes), ") +
                        t("no en el hardware."),
                    style = MaterialTheme.typography.bodySmall,
                )
                enVivo.diagnosticoEs?.let { diagnostico ->
                    Text(
                        tDynamic(diagnostico),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (enVivo.aceleradorPorcentaje == null &&
                            enVivo.frenoPorcentaje == null
                        ) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
                enVivo.detalleCrudoEs?.let { crudo ->
                    Text(
                        tDynamic(crudo),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // --- Juego y capa de gamma ---
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(t("Freno: una sola progresividad"), style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    JuegoGamma.entries.forEach { opcion ->
                        FilterChip(
modifier = Modifier.heightIn(min = 48.dp),
                            selected = juego == opcion,
                            onClick = { onJuegoChange(opcion) },
                            label = { Text(t(opcion.etiqueta)) },
                        )
                    }
                }
                Text(
                    when (capa) {
                        CapaGamma.JUEGO ->
                            t("En Competizione la progresividad la pone el juego: deja la curva ") +
                                t("Moza lineal y pon el Brake Gamma en el menú del juego. ") +
                                t("La app no puede cambiarlo en Xbox.")
                        CapaGamma.CURVA_MOZA ->
                            t("En Assetto Corsa el menú de Xbox no expone gamma de freno: la ") +
                                t("progresividad se emula con la curva Moza «Más progresiva» y ") +
                                t("no se toca ninguna gamma en el juego.")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    t("Nunca apiles gamma en el juego y curva progresiva en Moza a la vez: ") +
                        t("el primer tramo apenas frenaría y el final quedaría comprimido."),
                    style = MaterialTheme.typography.bodySmall,
                )

                val gammaTexto = String.format(
                    if (UiLanguage.current == VoiceLanguage.EN) {
                        java.util.Locale.US
                    } else {
                        java.util.Locale("es", "ES")
                    },
                    "%.2f", gammaFreno,
                )
                Text(
                    t("Gamma de freno objetivo: ") + gammaTexto,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Slider(
                    value = gammaFreno,
                    onValueChange = onGammaFrenoChange,
                    valueRange = 1.30f..1.80f,
                    steps = 4, // pasos de 0,10
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics {
                            contentDescription =
                                t("Gamma de freno objetivo, ") + gammaTexto +
                                    t(", rango seguro 1,30 a 1,80")
                        },
                )
                Text(
                    t("Punto de partida 1,50 con el Performance Kit. Prueba entre 1,30 y 1,80, ") +
                        t("de 0,10 en 0,10 y una sola variable cada vez. El freno es global: ") +
                        t("no cambia por coche para cuidar tu memoria muscular."),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        // --- Curva de acelerador (sí varía por clase) ---
        SelectorCurva(
            titulo = "Curva del acelerador",
            ayuda = "Cómo crece la señal al pisar. Esta sí puede cambiar por clase de coche.",
            curvas = CurvasPedal.acelerador,
            seleccionada = curvaAcelerador,
            habilitado = puedeElegirCurva,
            motivoBloqueo = motivoBloqueoCurva(modoSoloLectura, escriturasValidadas),
            onSeleccion = onCurvaAceleradorChange,
        )

        // --- Curva de freno (bloqueada a lineal cuando la gamma va en el juego) ---
        if (capa == CapaGamma.JUEGO) {
            SelectorCurva(
                titulo = "Curva del freno",
                ayuda = "Con la gamma en el juego, la curva Moza debe quedarse lineal.",
                curvas = CurvasPedal.freno,
                seleccionada = CurvasPedal.Lineal,
                habilitado = false,
                motivoBloqueo = "Bloqueada en «Lineal» para no apilar dos progresividades. " +
                    "Con el Performance Kit, empieza con una curva lineal o casi lineal.",
                onSeleccion = onCurvaFrenoChange,
            )
        } else {
            SelectorCurva(
                titulo = "Curva del freno",
                ayuda = "Aquí la curva Moza aporta la progresividad. Recomendada: «Más progresiva».",
                curvas = CurvasPedal.freno,
                seleccionada = curvaFreno,
                habilitado = puedeElegirCurva,
                motivoBloqueo = motivoBloqueoCurva(modoSoloLectura, escriturasValidadas),
                onSeleccion = onCurvaFrenoChange,
            )
        }

        // --- No disponible / fuera de la v1 ---
        ControlNoDisponible(
            titulo = "Corte de acelerador",
            ayuda = "Corta la señal al llegar a un umbral.",
            valorTexto = t("Sin leer"),
        )
        AvisoTarjeta(
            titulo = "Calibración de pedales",
            texto = "Hazla en la app oficial de Moza. Esta app no la ejecuta. " +
                "Invertir un pedal tampoco está disponible en esta versión por seguridad.",
        )
    }
}

private fun motivoBloqueoCurva(modoSoloLectura: Boolean, escriturasValidadas: Boolean): String? =
    when {
        modoSoloLectura ->
            "Modo solo lectura: puedes ver la forma propuesta, pero no se enviará ningún comando."
        !escriturasValidadas ->
            "Pendiente de validar: todavía no se ha confirmado la escritura de curvas en tus pedales."
        else -> null
    }

@Composable
private fun BarraPedal(nombre: String, porcentaje: Float?) {
    val valor = porcentaje?.coerceIn(0f, 100f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                t(nombre),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Text(
                valor?.let { "${it.roundToInt()} %" } ?: t("Sin leer"),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
        LinearProgressIndicator(
            progress = { (valor ?: 0f) / 100f },
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .semantics {
                    contentDescription = valor?.let {
                        t(nombre) + " " + t("al") + " ${it.roundToInt()} " +
                            t("por ciento")
                    } ?: (t(nombre) + " " + t("sin leer"))
                },
        )
        Text(
            t(
                when {
                    valor == null -> "Sin leer"
                    valor <= 1f -> "En reposo"
                    valor >= 99f -> "A fondo"
                    else -> "Recorrido parcial"
                },
            ),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun AvisoReposoOFondo(nombreMinuscula: String, porcentaje: Float?) {
    val valor = porcentaje ?: return
    // Solo avisos informativos; nunca se corrige nada automáticamente.
    if (valor in 3f..20f) {
        Text(
            t("Si no estás pisando, el ") + t(nombreMinuscula) +
                t(" no vuelve a cero ") +
                t("(queda en ") + "${valor.roundToInt()} %). " +
                t("Revisa que el pedal está libre ") +
                t("antes de cambiar rangos. No se ha modificado nada."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun SelectorCurva(
    titulo: String,
    ayuda: String,
    curvas: List<CurvaPedal>,
    seleccionada: CurvaPedal,
    habilitado: Boolean,
    motivoBloqueo: String?,
    onSeleccion: (CurvaPedal) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(t(titulo), style = MaterialTheme.typography.titleMedium)
            Text(t(ayuda), style = MaterialTheme.typography.bodySmall)
            if (!habilitado && motivoBloqueo != null) {
                Text(
                    t(motivoBloqueo),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            curvas.forEach { curva ->
                val elegida = curva.id == seleccionada.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(
                            selected = elegida,
                            enabled = habilitado,
                            role = Role.RadioButton,
                        ) { onSeleccion(curva) }
                        .padding(vertical = 6.dp)
                        .semantics {
                            contentDescription =
                                t(titulo) + ": " + t(curva.nombre) + ". " +
                                    t(curva.descripcion) +
                                    if (elegida) t(" Seleccionada.") else ""
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            t(curva.nombre),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (elegida) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (habilitado || elegida) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        Text(t(curva.descripcion), style = MaterialTheme.typography.bodySmall)
                    }
                    if (elegida) {
                        Text(t("Elegida"), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            VistaPreviaCurva(seleccionada)
            Text(
                t("Vista previa de «") + t(seleccionada.nombre) +
                    t("»: recorrido pisado frente a señal enviada."),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun VistaPreviaCurva(curva: CurvaPedal) {
    val colorLinea = MaterialTheme.colorScheme.primary
    val colorEje = MaterialTheme.colorScheme.outlineVariant
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(110.dp)
            .semantics {
                contentDescription =
                    t("Gráfico de la curva ") + t(curva.nombre) + ": " +
                        curva.puntosY.joinToString(", ") {
                            "${it.roundToInt()} " + t("por ciento")
                        }
            },
    ) {
        // Ejes
        drawLine(colorEje, Offset(0f, size.height), Offset(size.width, size.height), 2f)
        drawLine(colorEje, Offset(0f, 0f), Offset(0f, size.height), 2f)
        // Diagonal lineal de referencia
        drawLine(
            colorEje,
            Offset(0f, size.height),
            Offset(size.width, 0f),
            strokeWidth = 2f,
            cap = StrokeCap.Round,
        )
        val puntos = curva.puntosY.mapIndexed { indice, y ->
            Offset(
                x = size.width * indice / (curva.puntosY.size - 1),
                y = size.height * (1f - y / 100f),
            )
        }
        for (i in 0 until puntos.size - 1) {
            drawLine(colorLinea, puntos[i], puntos[i + 1], strokeWidth = 5f, cap = StrokeCap.Round)
        }
        puntos.forEach { punto -> drawCircle(colorLinea, radius = 7f, center = punto) }
    }
}

// ---------------------------------------------------------------------------
// Piezas comunes
// ---------------------------------------------------------------------------

@Composable
private fun AvisoTarjeta(titulo: String, texto: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(t(titulo), style = MaterialTheme.typography.titleSmall)
            Text(t(texto), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/**
 * Control visible pero no utilizable: el ajuste existe en el equipo, pero su
 * comando no está confirmado, así que se presenta como «No disponible» y
 * cualquier control hijo debe ir deshabilitado.
 */
@Composable
private fun ControlNoDisponible(
    titulo: String,
    ayuda: String,
    valorTexto: String,
    contenido: (@Composable () -> Unit)? = null,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    t(titulo),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    t("No disponible"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(t(ayuda), style = MaterialTheme.typography.bodySmall)
            Text(t("Valor: ") + valorTexto, style = MaterialTheme.typography.bodyMedium)
            Text(
                t("Todavía no se ha confirmado cómo se cambia este ajuste en tu equipo. ") +
                    t("No se enviará ningún comando."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            contenido?.invoke()
            Spacer(modifier = Modifier.height(0.dp))
        }
    }
}

// ---------------------------------------------------------------------------
// Previews
// ---------------------------------------------------------------------------

@Preview(showBackground = true)
@Composable
private fun WheelScreenPreview() {
    MaterialTheme {
        WheelScreen(aroDetectado = true, modoSoloLectura = true)
    }
}

@Preview(showBackground = true)
@Composable
private fun PedalsScreenAccPreview() {
    MaterialTheme {
        PedalsScreen(
            enVivo = PedalesEnVivo(aceleradorPorcentaje = 0f, frenoPorcentaje = 42f),
            juego = JuegoGamma.ACC,
            gammaFreno = 1.50f,
            curvaAcelerador = CurvasPedal.AceleradorCasiLineal,
            curvaFreno = CurvasPedal.Lineal,
            modoSoloLectura = true,
            escriturasValidadas = false,
            onJuegoChange = {},
            onGammaFrenoChange = {},
            onCurvaAceleradorChange = {},
            onCurvaFrenoChange = {},
            onPausarLectura = {},
            onReanudarLectura = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun PedalsScreenAcPreview() {
    MaterialTheme {
        PedalsScreen(
            enVivo = PedalesEnVivo(),
            juego = JuegoGamma.AC,
            gammaFreno = 1.50f,
            curvaAcelerador = CurvasPedal.AceleradorSuave,
            curvaFreno = CurvasPedal.FrenoMasProgresiva,
            modoSoloLectura = false,
            escriturasValidadas = true,
            onJuegoChange = {},
            onGammaFrenoChange = {},
            onCurvaAceleradorChange = {},
            onCurvaFrenoChange = {},
            onPausarLectura = {},
            onReanudarLectura = {},
        )
    }
}
