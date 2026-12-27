package com.alberto.mozar3.ui

import com.alberto.mozar3.ui.strings.UiLanguage
import com.alberto.mozar3.ui.strings.t
import com.alberto.mozar3.voice.VoiceLanguage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.alberto.mozar3.safety.BaseManualPlan
import com.alberto.mozar3.safety.BaseManualScale
import com.alberto.mozar3.safety.BaseManualSpec
import com.alberto.mozar3.safety.CentradoVolanteDiferido
import com.alberto.mozar3.safety.KnownConfigRestore
import kotlin.math.roundToInt

/**
 * Pantallas Inicio y Base: edición manual segura (B5-1).
 *
 * La UI NO escribe BLE ni marca nada como aplicado. El deslizador/editor
 * solo propone un valor en unidades UI/oficiales; «Aplicar» por parámetro
 * (tras confirmación si el cambio es grande) delega en
 * `onApplyParam(id, valorUi)`. Quien integre debe cablearlo a SafeApply:
 * snapshot previo leído, escritura en crudo según [BaseManualPlan] y
 * verificación **leyendo** (no hay ack espejo fiable: FFB 700->710 se
 * verificó por lectura). El resultado se refleja de vuelta con
 * `readValue` actualizado y `applyStateById` (aplicando/verificado/error);
 * «Deshacer último cambio» delega en `onUndoLast()`.
 *
 * Sin conexión, en solo lectura, sin lectura previa o con el parámetro
 * pendiente de validar, ningún control propone cambios. Nunca se inventa
 * un valor actual: sin lectura se muestra «Sin leer».
 * Lista blanca estricta ([BaseManualPlan]): nada de calibración, reset,
 * firmware, modo ni filtro cmd12 en escritura; cmd12, muelle y
 * amortiguación por velocidad (escala sin confirmar) son solo lectura.
 */
enum class HomeBaseConnectionState {
    Disconnected, Searching, Connecting, Connected, Reconnecting, Error,
    BluetoothOff, PermissionNeeded
}

enum class HomeBaseAvailability {
    Validated, ReadOnly, PendingValidation, Applying
}

enum class HomeBaseSection { Basic, Professional }

data class HomeBaseSessionState(
    val connection: HomeBaseConnectionState = HomeBaseConnectionState.Disconnected,
    val deviceName: String = "MOZA R3",
    /** true hasta validar la lectura real del ángulo en el R3. */
    val readOnlyMode: Boolean = true,
    val lastReadLabel: String? = null,
    val lastError: String? = null,
    /** Solo si se aplicó un perfil en esta sesión; null = ninguno. */
    val activeProfileLabel: String? = null,
    val backupAvailable: Boolean = false,
)

data class HomeBaseParam(
    val id: String,
    val labelEs: String,
    val helpEs: String,
    val unit: String,
    /** Rango en crudo (ángulo: grados totales, como llega del transporte). */
    val safeMin: Int,
    val safeMax: Int,
    /** Paso en crudo (ángulo: grados totales). El paso UI vive en BaseManualPlan. */
    val step: Int = 1,
    /**
     * Valor leído: crudo en cable, salvo ángulo que el transporte ya
     * devuelve en grados totales. null = sin leer (nunca un defecto).
     */
    val readValue: Int? = null,
    val availability: HomeBaseAvailability = HomeBaseAvailability.PendingValidation,
    val section: HomeBaseSection = HomeBaseSection.Basic,
    /** Salto (en unidades del parámetro) a partir del cual se pide confirmación. */
    val largeJumpThreshold: Int = 20,
    /**
     * Divisor cable→interpretado (10 = crudo 700 → 70) para mostrar.
     * La conversión de escritura vive en BaseManualPlan.
     */
    val rawScaleDivisor: Int = 1,
    /** true si la escala se confirmó contra la app oficial (fotos 2026-12-26). */
    val scaleConfirmed: Boolean = false,
    /** Rótulo de rango a medida cuando el genérico engañaría (escala pendiente). */
    val rangeLabelEs: String? = null,
) {
    /**
     * Valor crudo + interpretado. Confirmado: «700 crudo · 70 %».
     * Sin confirmar: «700 crudo · ≈70 % provisional».
     */
    fun formatRawValue(raw: Int): String {
        if (rawScaleDivisor <= 1) return "$raw$unit"
        val interpreted = raw.toDouble() / rawScaleDivisor
        val interpretedText = if (interpreted % 1.0 == 0.0) {
            interpreted.toInt().toString()
        } else if (UiLanguage.current == VoiceLanguage.EN) {
            "%.1f".format(interpreted)
        } else {
            "%.1f".format(interpreted).replace('.', ',')
        }
        return if (scaleConfirmed) {
            "$raw " + t("crudo") + " · $interpretedText$unit"
        } else {
            "$raw " + t("crudo") + " · ≈$interpretedText$unit " + t("provisional")
        }
    }

    /** Rango en unidades de cable; nunca rotula 0–100 si el crudo llega a 700. */
    fun rangeLabel(): String = rangeLabelEs?.let { t(it) } ?: when {
        rawScaleDivisor <= 1 -> t("Rango seguro: ") + "$safeMin–$safeMax$unit"
        scaleConfirmed ->
            t("Rango oficial: ") +
                "${safeMin / rawScaleDivisor}–${safeMax / rawScaleDivisor}$unit " +
                "($safeMin–$safeMax " + t("crudo") + ", " +
                t("escala") + " ×$rawScaleDivisor " + t("confirmada") + ")"
        else ->
            t("Rango en cable: ") + "$safeMin–$safeMax " + t("crudo") + " " +
                "(≈${safeMin / rawScaleDivisor}–${safeMax / rawScaleDivisor}$unit " +
                t("provisional, escala sin confirmar") + ")"
    }
}

/**
 * Parámetros de base por defecto: todo pendiente de validar hasta la prueba
 * real. Escalas confirmadas contra la app oficial (fotos de Alberto,
 * 2026-12-26): FFB ×10 (700=70 %), amortiguación ×10 (200=20), fricción
 * ×10 (150=15), velocidad máxima ×10 (200=20, rango oficial 10–200 %),
 * par ×1 (100=100 %, rango oficial 50–100 %), ángulo oficial 900°.
 * Inercia natural cmd4 ×10 (3000 crudo = 300 oficial) e inercia
 * cmd19 ×1 (100 = Steering Wheel Inertia oficial).
 */
fun defaultHomeBaseParams(): List<HomeBaseParam> = listOf(
    HomeBaseParam("angle", "Ángulo máximo de giro",
        "Tope físico de giro en grados totales. Confirmado en tu R3: " +
            "crudo 450 por lado = 900° totales oficiales.",
        "°", 180, 1440, step = 10, largeJumpThreshold = 180),
    HomeBaseParam("game_angle", "Ángulo del juego (cmd23)",
        "Maximum Steering Angle oficial en grados totales: crudo 450 por " +
            "lado = 900° totales, como el ángulo límite.",
        "°", 180, 1440, step = 10, largeJumpThreshold = 180),
    HomeBaseParam("ffb", "Fuerza FFB del juego",
        "Cuánta fuerza de las que envía el juego llega a la base. " +
            "Escala ×10 confirmada: crudo 700 = 70 % oficial.",
        "%", 0, 1000, step = 10, largeJumpThreshold = 200,
        rawScaleDivisor = 10, scaleConfirmed = true),
    HomeBaseParam("torque", "Par máximo",
        "Límite de intensidad mecánica de la base. No es lo mismo que la " +
            "fuerza del juego. Escala ×1 confirmada; oficial 50–100 %.",
        "%", 50, 100),
    HomeBaseParam("damper", "Amortiguación natural",
        "Resistencia al movimiento rápido del volante. Más valor, giro más " +
            "pesado y calmado. Escala ×10 confirmada: crudo 200 = 20 oficial.",
        "%", 0, 1000, step = 10, largeJumpThreshold = 200,
        rawScaleDivisor = 10, scaleConfirmed = true),
    HomeBaseParam("friction", "Fricción natural",
        "Resistencia constante al girar, como un volante más mecánico. " +
            "Escala ×10 confirmada: crudo 150 = 15 oficial.",
        "%", 0, 1000, step = 10, largeJumpThreshold = 200,
        rawScaleDivisor = 10, scaleConfirmed = true),
    HomeBaseParam("inertia_cmd4", "Inercia natural",
        "Natural Inertia oficial. Confirmado en tu R3: cmd4 crudo 3000 " +
            "con escala ×10 = 300 oficial.",
        "", 0, 5000, step = 100, largeJumpThreshold = 1000,
        rawScaleDivisor = 10, scaleConfirmed = true),
    HomeBaseParam("inertia", "Inercia (cmd19)",
        "Steering Wheel Inertia oficial. Confirmado: cmd19 crudo 100 " +
            "con escala ×1 = 100 oficial.",
        "", 0, 500, step = 10, largeJumpThreshold = 100),
    HomeBaseParam("spring", "Muelle / centrado",
        "Fuerza que empuja el volante hacia el centro. Solo lectura en " +
            "esta versión: oficial 0 y escala sin confirmar (probable ×10).",
        "", 0, 100,
        rangeLabelEs = "Solo lectura (escala del muelle sin confirmar)"),
    HomeBaseParam("max_speed", "Velocidad máxima",
        "Limita lo rápido que puede girar el volante por la fuerza del " +
            "juego. Escala ×10 confirmada: crudo 200 = 20 % oficial.",
        "%", 100, 2000, step = 10, largeJumpThreshold = 200,
        rawScaleDivisor = 10, scaleConfirmed = true),
    HomeBaseParam("road_sensitivity", "Filtro FFB probable (cmd12)",
        "Probable filtro de fuerza: cmd12 leyó 46, el valor del preset, " +
            "mientras la sensibilidad de carretera oficial es 9 y no cuadra. " +
            "Solo lectura: no se escribe.",
        "", 0, 100,
        rangeLabelEs = "Solo lectura (probable filtro, sin escribir)"),
    HomeBaseParam("eq1", "Ecualizador de fuerza · 7,5 Hz",
        "Realza o reduce bandas de detalle de la fuerza.", "", 0, 260,
        step = 5, section = HomeBaseSection.Professional, largeJumpThreshold = 50),
    HomeBaseParam("eq2", "Ecualizador de fuerza · 13 Hz",
        "Realza o reduce bandas de detalle de la fuerza.", "", 0, 260,
        step = 5, section = HomeBaseSection.Professional, largeJumpThreshold = 50),
    HomeBaseParam("eq3", "Ecualizador de fuerza · 22,5 Hz",
        "Realza o reduce bandas de detalle de la fuerza.", "", 0, 260,
        step = 5, section = HomeBaseSection.Professional, largeJumpThreshold = 50),
    HomeBaseParam("eq4", "Ecualizador de fuerza · 39 Hz",
        "Realza o reduce bandas de detalle de la fuerza.", "", 0, 260,
        step = 5, section = HomeBaseSection.Professional, largeJumpThreshold = 50),
    HomeBaseParam("eq5", "Ecualizador de fuerza · 60 Hz",
        "Realza o reduce bandas de detalle de la fuerza.", "", 0, 260,
        step = 5, section = HomeBaseSection.Professional, largeJumpThreshold = 50),
    HomeBaseParam("eq6", "Ecualizador de fuerza · 100 Hz (cmd44)",
        "Sexta banda del ecualizador; en la oficial aparece casi a 0.", "", 0, 260,
        step = 5, section = HomeBaseSection.Professional, largeJumpThreshold = 50),
    HomeBaseParam("speed_damper", "Amortiguación por velocidad",
        "Añade amortiguación cuando el volante gira deprisa. Solo lectura " +
            "en esta versión: oficial 0 y escala sin confirmar.", "", 0, 100,
        section = HomeBaseSection.Professional,
        rangeLabelEs = "Solo lectura (escala sin confirmar)"),
)

/**
 * Traduce textos dinámicos que llegan ya compuestos en español desde
 * fuera de estas pantallas (MainActivity, SafeApply, BaseManualPlan,
 * BleManager, diagnóstico de pedales): patrones con números/ids por
 * regex y, para el resto, [t] por fragmentos del diccionario. En
 * español devuelve el texto tal cual. Los nombres de coche no pasan
 * por aquí.
 */
internal fun tDynamic(es: String): String {
    if (UiLanguage.current == VoiceLanguage.ES || es.isBlank()) return es
    var out = es
    // Plurales y patrones cortos que el reemplazo por fragmentos (>= 12
    // caracteres en UiLanguage.t) no alcanzaría.
    out = Regex("""^(\d+) perfiles$""").replace(out) { m ->
        m.groupValues[1] + " " + t("perfiles")
    }
    out = Regex("""^(\d+) perfil$""").replace(out) { m ->
        m.groupValues[1] + " " + t("perfil")
    }
    out = Regex("""ángulo leído \((\d+)° totales\)""").replace(out) { m ->
        t("ángulo leído") + " (" + m.groupValues[1] + "° " + t("totales") + ")"
    }
    out = Regex("""FFB restaurado \((\d+) crudo\)""").replace(out) { m ->
        t("FFB restaurado") + " (" + m.groupValues[1] + " " + t("crudo") + ")"
    }
    out = Regex("""\((\d+) cambio\(s\)\)""").replace(out) { m ->
        val n = m.groupValues[1].toInt()
        "(" + n + " " + t(if (n == 1) "cambio" else "cambios") + ")"
    }
    out = Regex("""tras (\d+) intentos""").replace(out) { m ->
        t("tras") + " " + m.groupValues[1] + " " + t("intentos")
    }
    out = Regex("""payload de (\d+) B sin formato conocido""").replace(out) { m ->
        t("payload de") + " " + m.groupValues[1] + " B " +
            t("sin formato conocido")
    }
    out = Regex("""; (\d+)° no lo es\.""").replace(out) { m ->
        "; " + m.groupValues[1] + "° " + t("no lo es") + "."
    }
    out = Regex("""cambia (\d+) puntos""").replace(out) { m ->
        t("cambia") + " " + m.groupValues[1] + " " + t("puntos")
    }
    out = Regex(""", más de (\d+)\.""").replace(out) { m ->
        ", " + t("más de") + " " + m.groupValues[1] + "."
    }
    out = Regex("""\(código (-?\d+)\)""").replace(out) { m ->
        "(" + t("código") + " " + m.groupValues[1] + ")"
    }
    out = Regex("""\(estado (\w+)\)""").replace(out) { m ->
        "(" + t("estado") + " " + m.groupValues[1] + ")"
    }
    out = Regex("""\(de (\d+)([%°]?) a (\d+)([%°]?)\)""").replace(out) { m ->
        "(" + t("de") + " " + m.groupValues[1] + m.groupValues[2] + " " +
            t("a") + " " + m.groupValues[3] + m.groupValues[4] + ")"
    }
    out = Regex("""más de (\d+)°\.""").replace(out) { m ->
        t("más de") + " " + m.groupValues[1] + "°."
    }
    out = Regex("""Responde solo (acelerador|freno|embrague);""").replace(out) { m ->
        t("Responde solo") + " " + t(m.groupValues[1]) + ";"
    }
    out = Regex("""(^| · |: )(Acelerador|Freno|Embrague) """).replace(out) { m ->
        m.groupValues[1] + t(m.groupValues[2]) + " "
    }
    out = Regex("""^Perfil """).replace(out) { t("Perfil") + " " }
    out = Regex("""(\d+)° totales""").replace(out) { m ->
        m.groupValues[1] + "° " + t("totales")
    }
    // Frases completas que contienen una clave más corta anterior en el
    // diccionario: el reemplazo por fragmentos las rompería.
    out = Regex("""Sin conexión Bluetooth con el R3\.""").replace(out) {
        t("Sin conexión Bluetooth con el R3.")
    }
    out = Regex("""fuera del rango seguro""").replace(out) {
        t("fuera del rango seguro")
    }
    return t(out)
}

private fun connectionLabel(state: HomeBaseConnectionState): String = when (state) {
    HomeBaseConnectionState.Disconnected -> "Sin conectar"
    HomeBaseConnectionState.Searching -> "Buscando tu R3…"
    HomeBaseConnectionState.Connecting -> "Conectando con tu R3…"
    HomeBaseConnectionState.Connected -> "Conectado"
    HomeBaseConnectionState.Reconnecting -> "Reconectando…"
    HomeBaseConnectionState.Error -> "No se ha podido conectar"
    HomeBaseConnectionState.BluetoothOff -> "Bluetooth está apagado"
    HomeBaseConnectionState.PermissionNeeded -> "Permiso de Bluetooth necesario"
}

private fun availabilityLabel(a: HomeBaseAvailability): String? = when (a) {
    HomeBaseAvailability.Validated -> null
    HomeBaseAvailability.ReadOnly -> "Solo lectura"
    HomeBaseAvailability.PendingValidation -> "Pendiente de validar"
    HomeBaseAvailability.Applying -> "Aplicando…"
}


@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectionCard(
    session: HomeBaseSessionState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onOpenDiagnostics: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(session.deviceName, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold)
            Text(
                t(connectionLabel(session.connection)),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            when (session.connection) {
                HomeBaseConnectionState.PermissionNeeded -> Text(
                    t("La app lo usa solo para encontrar y conectar tu R3. No se usa para localizarte."))
                HomeBaseConnectionState.BluetoothOff -> Text(t("Actívalo para buscar tu R3."))
                HomeBaseConnectionState.Error -> Text(
                    t("Comprueba que la base está encendida, cerca del móvil y que la app oficial ") +
                        t("de Moza está cerrada. No se ha cambiado ningún ajuste."))
                HomeBaseConnectionState.Disconnected -> Text(
                    t("Busca la base por Bluetooth para leer su estado. ") +
                        t("No se cambiará ningún ajuste sin tu confirmación."))
                else -> Unit
            }
            Text(
                if (session.readOnlyMode)
                    t("Modo solo lectura: puedes consultar valores, pero la app no escribirá ajustes.")
                else
                    t("Escritura validada: los cambios reversibles se guardan con copia y opción de deshacer."),
                style = MaterialTheme.typography.bodySmall,
            )
            session.lastReadLabel?.let {
                Text(t("Última lectura correcta: ") + tDynamic(it),
                    style = MaterialTheme.typography.bodySmall)
            } ?: Text(t("Todavía no se ha leído el estado del R3."),
                style = MaterialTheme.typography.bodySmall)
            session.lastError?.let {
                Text(t("Último error: ") + tDynamic(it), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (session.connection) {
                    HomeBaseConnectionState.Connected ->
                        OutlinedButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = onDisconnect) { Text(t("Desconectar")) }
                    HomeBaseConnectionState.Searching,
                    HomeBaseConnectionState.Connecting,
                    HomeBaseConnectionState.Reconnecting ->
                        Button(
modifier = Modifier.heightIn(min = 48.dp),onClick = {}, enabled = false) { Text(t("Espera…")) }
                    HomeBaseConnectionState.Error ->
                        Button(
modifier = Modifier.heightIn(min = 48.dp),onClick = onConnect) { Text(t("Buscar de nuevo")) }
                    HomeBaseConnectionState.PermissionNeeded ->
                        Button(
modifier = Modifier.heightIn(min = 48.dp),onClick = onConnect) { Text(t("Permitir Bluetooth")) }
                    HomeBaseConnectionState.BluetoothOff ->
                        Button(
modifier = Modifier.heightIn(min = 48.dp),onClick = onConnect) { Text(t("Activar Bluetooth")) }
                    HomeBaseConnectionState.Disconnected ->
                        Button(
modifier = Modifier.heightIn(min = 48.dp),onClick = onConnect) { Text(t("Buscar mi R3")) }
                }
                TextButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = onOpenDiagnostics) { Text(t("Ver diagnóstico")) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    session: HomeBaseSessionState,
    /** Miniestado por acceso rápido, p. ej. "Base" -> "Ángulo 900°" o "Sin leer". */
    quickStatus: Map<String, String> = emptyMap(),
    canUndo: Boolean = false,
    onConnect: () -> Unit = {},
    onDisconnect: () -> Unit = {},
    onNavigate: (String) -> Unit = {},
    onVoice: () -> Unit = {},
    onSofter: () -> Unit = {},
    onHarder: () -> Unit = {},
    onUndo: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val connected = session.connection == HomeBaseConnectionState.Connected
    LazyColumn(
        modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Text(
                t("Inicio"),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
        }
        item {
            ConnectionCard(session, onConnect, onDisconnect) { onNavigate("diagnostico") }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (session.activeProfileLabel == null) {
                        Text(t("Sin perfil aplicado"), fontWeight = FontWeight.Bold)
                        Text(t("Todavía no has aplicado ningún perfil de coche."))
                        Button(
modifier = Modifier.heightIn(min = 48.dp),onClick = { onNavigate("coches") }) { Text(t("Elegir coche")) }
                    } else {
                        Text(t("Perfil activo"), fontWeight = FontWeight.Bold)
                        Text(session.activeProfileLabel)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = { onNavigate("coches") }) {
                                Text(t("Cambiar coche"))
                            }
                            // Más duro/blando solo con conexión: sin ella no se finge aplicado.
                            OutlinedButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = onSofter, enabled = connected) {
                                Text(t("Más blando"))
                            }
                            OutlinedButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = onHarder, enabled = connected) {
                                Text(t("Más duro"))
                            }
                        }
                        if (!connected) Text(
                            t("Sin conexión: conecta y lee tu R3 antes de cambiar la dureza."),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = onUndo, enabled = canUndo && connected) {
                        Text(t("Deshacer último cambio"))
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Base" to "base", "Volante" to "volante", "Pedales" to "pedales",
                    "Coches" to "coches", "Presets" to "presets").forEach { (label, route) ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.padding(16.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(t(label), fontWeight = FontWeight.Bold)
                                Text(tDynamic(quickStatus[label] ?: "Sin leer"),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(
                                onClick = { onNavigate(route) },
                                modifier = Modifier.semantics {
                                    contentDescription = t("Abrir") + " " + t(label)
                                }.heightIn(min = 48.dp),
                            ) { Text(t("Abrir")) }
                        }
                    }
                }
                Button(onClick = onVoice, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(t("Voz"))
                }
            }
        }
    }
}

/** Estado de aplicación de un parámetro, reflejado por quien escribe. */
enum class BaseApplyStatus { Idle, Applying, Verified, Error }

/**
 * Estado que el coordinador publica tras cablear `onApplyParam` a
 * SafeApply: [BaseApplyStatus.Applying] mientras escribe/verifica
 * leyendo, [BaseApplyStatus.Verified] solo tras verificar por lectura,
 * [BaseApplyStatus.Error] con el motivo en español si algo falló.
 */
data class BaseParamApplyState(
    val status: BaseApplyStatus = BaseApplyStatus.Idle,
    val messageEs: String? = null,
)

private data class PendingParamConfirm(
    val param: HomeBaseParam,
    val toUi: Int,
    val reasons: List<String>,
)

private data class PendingSwitchConfirm(
    val id: String,
    val labelEs: String,
    val toValue: Boolean,
    val reasons: List<String>,
)

/** Spec de lista blanca del parámetro, o null si no es de Base manual. */
private fun HomeBaseParam.spec(): BaseManualSpec? = BaseManualPlan.spec(id)

/** Crudo en cable del valor leído (ángulo: el transporte da el total). */
private fun HomeBaseParam.readRaw(): Int? {
    val read = readValue ?: return null
    return if (spec()?.isAngle == true) read / 2 else read
}

/** Valor UI leído exacto, o null sin lectura / sin UI entera exacta. */
private fun HomeBaseParam.readUiValue(): Int? =
    readRaw()?.let { BaseManualPlan.rawToUi(id, it) }

/** Valor UI aproximado para posicionar el deslizador si el crudo no es exacto. */
private fun HomeBaseParam.approxUiValue(): Int? {
    readUiValue()?.let { return it }
    val raw = readRaw() ?: return null
    return when (spec()?.scale) {
        BaseManualScale.TIMES_10 -> raw / 10
        BaseManualScale.ANGLE_TOTAL_TO_PER_SIDE -> raw * 2
        else -> raw
    }
}

/** «71% (710 crudo)», «900° (450 por lado)», «130». */
private fun formatUiValue(spec: BaseManualSpec, valorUi: Int): String = when (spec.scale) {
    BaseManualScale.TIMES_10 ->
        "$valorUi${spec.unit} (${valorUi * 10} " + t("crudo") + ")"
    BaseManualScale.ANGLE_TOTAL_TO_PER_SIDE ->
        "$valorUi° (${valorUi / 2} " + t("por lado") + ")"
    else -> "$valorUi${spec.unit}"
}

/** Valor actual leído, en crudo + interpretado; «Sin leer» si no hay lectura. */
private fun HomeBaseParam.formatCurrent(): String {
    val read = readValue ?: return t("Sin leer")
    val spec = spec()
    return if (spec?.isAngle == true) {
        "${read}° " + t("totales") + " (${read / 2} " + t("por lado") + ")"
    } else {
        formatRawValue(read)
    }
}

private fun HomeBaseParam.rangeUiLabel(): String {
    val spec = spec() ?: return rangeLabel()
    if (!spec.writable) return rangeLabel()
    val escala = when (spec.scale) {
        BaseManualScale.TIMES_10 -> t(" · escala ×10 confirmada (crudo = valor × 10)")
        BaseManualScale.ANGLE_TOTAL_TO_PER_SIDE -> t(" · en cable, total/2 por lado")
        else -> t(" · escala ×1 confirmada")
    }
    return t("Rango seguro: ") + "${spec.uiMin}–${spec.uiMax}${spec.unit}$escala"
}

/**
 * Un control solo propone cambios con conexión, escritura habilitada,
 * parámetro validado y escribible en lista blanca, lectura previa y
 * ninguna aplicación en curso (las escrituras van de una en una).
 */
private fun HomeBaseParam.isEditable(
    session: HomeBaseSessionState,
    anyApplying: Boolean,
): Boolean =
    session.connection == HomeBaseConnectionState.Connected &&
        !session.readOnlyMode &&
        availability == HomeBaseAvailability.Validated &&
        spec()?.writable == true &&
        readValue != null &&
        !anyApplying

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun BaseScreen(
    session: HomeBaseSessionState,
    params: List<HomeBaseParam> = defaultHomeBaseParams(),
    invertFfb: Boolean? = null,
    handProtection: Boolean? = null,
    onConnect: () -> Unit = {},
    onDisconnect: () -> Unit = {},
    onReadValues: () -> Unit = {},
    onRestoreBackup: () -> Unit = {},
    onOpenPresets: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    /**
     * Única vía de escritura de la UI (también interruptores, con 0/1).
     * [valorUi] va en unidades UI/oficiales: ángulo en grados totales,
     * FFB/damper/fricción/velocidad/inercia natural sin multiplicar
     * (la conversión a crudo la da [BaseManualPlan.uiToRaw]).
     * Quien lo implemente debe: snapshot previo leído, escribir,
     * verificar leyendo (sin ack espejo) y publicar el resultado en
     * `applyStateById` + `readValue` releído. Nunca dar por aplicado
     * sin verificar.
     */
    onApplyParam: (id: String, valorUi: Int) -> Unit = { _, _ -> },
    /**
     * Obsoleto: los interruptores ya van por [onApplyParam] con 0/1
     * (`invert_ffb`, `hand_protection`). Se conserva el parámetro para
     * no romper la llamada actual; la UI ya no lo invoca.
     */
    onApplySwitch: (id: String, newValue: Boolean) -> Unit = { _, _ -> },
    /** Estado aplicando/verificado/error por id, publicado por el coordinador. */
    applyStateById: Map<String, BaseParamApplyState> = emptyMap(),
    /** true si hay snapshot de la última aplicación verificada que deshacer. */
    canUndo: Boolean = false,
    /** Qué desharía el botón, p. ej. «FFB 71 % → 70 %». */
    undoLabelEs: String? = null,
    /** Deshacer el último cambio verificado (snapshot previo, verificado leyendo). */
    onUndoLast: () -> Unit = {},
    /**
     * Restaurar la configuración conocida de Alberto
     * ([KnownConfigRestore.targetSafeApply]). Solo se invoca tras el
     * diálogo de confirmación de esta pantalla, que lista los valores
     * exactos; quien lo implemente debe pasarlo por SafeApply
     * (snapshot previo de todo el conjunto, orden seguro, verificación
     * por lectura y deshacer con el snapshot).
     */
    onRestoreKnownConfig: () -> Unit = {},
    /** Estado aplicando/verificado/error de la restauración conocida. */
    restoreKnownState: BaseParamApplyState = BaseParamApplyState(),
    modifier: Modifier = Modifier,
) {
    // Valor UI propuesto por parámetro; no es el valor aplicado.
    val proposed = remember { mutableStateMapOf<String, Int>() }
    // Interruptor propuesto mientras se confirma/aplica (aún no leído).
    val pendingSwitch = remember { mutableStateMapOf<String, Boolean>() }
    var pendingConfirm by remember { mutableStateOf<PendingParamConfirm?>(null) }
    var pendingSwitchConfirm by remember { mutableStateOf<PendingSwitchConfirm?>(null) }
    var pendingUndo by remember { mutableStateOf(false) }
    var pendingRestoreKnown by remember { mutableStateOf(false) }
    var section by remember { mutableStateOf(HomeBaseSection.Basic) }
    val connected = session.connection == HomeBaseConnectionState.Connected
    val anyApplying = applyStateById.values.any { it.status == BaseApplyStatus.Applying } ||
        restoreKnownState.status == BaseApplyStatus.Applying

    // Cuando la lectura alcanza lo propuesto (verificado), la propuesta
    // deja de ser «modificado». Igual con los interruptores.
    LaunchedEffect(params, invertFfb, handProtection) {
        params.forEach { param ->
            val p = proposed[param.id]
            if (p != null && p == param.readUiValue()) proposed.remove(param.id)
        }
        if (pendingSwitch["invert_ffb"] == invertFfb) pendingSwitch.remove("invert_ffb")
        if (pendingSwitch["hand_protection"] == handProtection) {
            pendingSwitch.remove("hand_protection")
        }
    }

    fun requestApply(param: HomeBaseParam, toUi: Int) {
        val fromUi = param.approxUiValue() ?: return // sin lectura no se aplica
        if (BaseManualPlan.validateUi(param.id, toUi).isNotEmpty()) return
        if (toUi == param.readUiValue()) {
            proposed.remove(param.id)
            return
        }
        val reasons = BaseManualPlan.confirmationReasons(param.id, fromUi, toUi)
        if (reasons.isEmpty()) {
            onApplyParam(param.id, toUi)
        } else {
            pendingConfirm = PendingParamConfirm(param, toUi, reasons)
        }
    }

    fun requestSwitch(id: String, labelEs: String, current: Boolean?, toValue: Boolean) {
        if (current == null || current == toValue) return
        val reasons = BaseManualPlan.confirmationReasons(
            id, if (current) 1 else 0, if (toValue) 1 else 0,
        )
        if (reasons.isEmpty()) {
            pendingSwitch[id] = toValue
            onApplyParam(id, if (toValue) 1 else 0)
        } else {
            pendingSwitchConfirm = PendingSwitchConfirm(id, labelEs, toValue, reasons)
        }
    }

    LazyColumn(
        modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                t("Base"),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
        }
        item { ConnectionCard(session, onConnect, onDisconnect, onOpenDiagnostics) }
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
modifier = Modifier.heightIn(min = 48.dp),onClick = onReadValues, enabled = connected && !anyApplying) {
                    Text(t("Leer valores"))
                }
                OutlinedButton(
modifier = Modifier.heightIn(min = 48.dp),
                    onClick = onRestoreBackup,
                    enabled = connected && session.backupAvailable &&
                        !session.readOnlyMode && !anyApplying,
                ) { Text(t("Restaurar copia de la sesión")) }
                OutlinedButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = onOpenPresets) { Text(t("Presets de base")) }
            }
            if (!session.backupAvailable) Text(
                t("Todavía no hay copia de esta sesión. Se creará antes de la primera escritura validada."),
                style = MaterialTheme.typography.bodySmall)
            if (!connected) Text(
                t("Sin conexión: conecta el R3 y vuelve a leer los valores antes de aplicar cambios. ") +
                    t("No se ha aplicado nada."),
                style = MaterialTheme.typography.bodySmall)
        }
        item {
            SnapshotCard(
                params = params,
                invertFfb = invertFfb,
                handProtection = handProtection,
                canUndo = canUndo && connected && !session.readOnlyMode && !anyApplying,
                undoLabelEs = undoLabelEs,
                onUndo = { pendingUndo = true },
            )
        }
        item {
            RestoreKnownConfigCard(
                enabled = connected && !session.readOnlyMode && !anyApplying,
                connected = connected,
                state = restoreKnownState,
                onRestore = { pendingRestoreKnown = true },
            )
        }
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
modifier = Modifier.heightIn(min = 48.dp),
                    selected = section == HomeBaseSection.Basic,
                    onClick = { section = HomeBaseSection.Basic },
                    label = { Text(t("Básicos")) },
                )
                FilterChip(
modifier = Modifier.heightIn(min = 48.dp),
                    selected = section == HomeBaseSection.Professional,
                    onClick = { section = HomeBaseSection.Professional },
                    label = { Text(t("Profesionales")) },
                )
            }
            Text(
                t("Mueve el deslizador o escribe el valor y pulsa «Aplicar» en ese ") +
                    t("parámetro. Nada se envía al soltar el deslizador."),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        items(params.filter { it.section == section }, key = { it.id }) { param ->
            ParamSliderRow(
                param = param,
                session = session,
                proposedUi = proposed[param.id],
                applyState = applyStateById[param.id] ?: BaseParamApplyState(),
                anyApplying = anyApplying,
                onPropose = { proposed[param.id] = it },
                onDiscard = { proposed.remove(param.id) },
                onApply = { toUi -> requestApply(param, toUi) },
            )
        }
        if (section == HomeBaseSection.Basic) {
            item {
                SwitchRow(
                    label = "Invertir fuerza del juego",
                    help = "Invierte el sentido de la fuerza. Úsalo solo si un juego lo necesita.",
                    value = invertFfb,
                    pendingValue = pendingSwitch["invert_ffb"],
                    applyState = applyStateById["invert_ffb"] ?: BaseParamApplyState(),
                    enabled = connected && !session.readOnlyMode &&
                        invertFfb != null && !anyApplying,
                    onChange = {
                        requestSwitch("invert_ffb", "Invertir fuerza del juego", invertFfb, it)
                    },
                )
            }
            item {
                SwitchRow(
                    label = "Protección de manos",
                    help = "Reduce la fuerza cuando sueltas el volante para evitar golpes.",
                    value = handProtection,
                    pendingValue = pendingSwitch["hand_protection"],
                    applyState = applyStateById["hand_protection"] ?: BaseParamApplyState(),
                    enabled = connected && !session.readOnlyMode &&
                        handProtection != null && !anyApplying,
                    onChange = {
                        requestSwitch("hand_protection", "Protección de manos", handProtection, it)
                    },
                )
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        // Diferido a propósito (B6-4): sin acción y
                        // deshabilitado siempre. La escritura del muelle
                        // (cmd9) no se habilita hasta confirmar su escala
                        // con la prueba oficial de abajo; ver
                        // CentradoVolanteDiferido. No conectar este botón
                        // a ninguna escritura sin esa confirmación.
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
modifier = Modifier.heightIn(min = 48.dp),
                                onClick = {},
                                enabled = CentradoVolanteDiferido.HABILITADO,
                            ) {
                                Text(t("Centrar volante"))
                            }
                            AssistChip(
                                onClick = {}, enabled = false,
                                label = { Text(t("Diferido · escala sin confirmar")) },
                            )
                        }
                        Text(
                            t(CentradoVolanteDiferido.MOTIVO_ES),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            t("Prueba para confirmarla (solo lectura desde aquí):"),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                        )
                        CentradoVolanteDiferido.pasosPruebaEs.forEachIndexed { i, paso ->
                            Text(
                                "${i + 1}. " + t(paso),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
            item {
                Text(
                    t("Calibración, reset, firmware y modo USB se hacen en la app oficial de Moza. ") +
                        t("Esta app no los ejecuta por seguridad."),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }

    pendingConfirm?.let { pending ->
        val spec = pending.param.spec()
        AlertDialog(
            onDismissRequest = { pendingConfirm = null },
            title = { Text(t("Confirmar cambio importante")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        t(pending.param.labelEs) + " " + t("pasará de") + " " +
                            pending.param.formatCurrent() + " " + t("a") + " " +
                            (spec?.let { formatUiValue(it, pending.toUi) }
                                ?: pending.toUi.toString()) + ".",
                    )
                    pending.reasons.forEach { Text("• " + tDynamic(it)) }
                    Text(
                        t("Antes de escribir se guarda una copia del valor leído y ") +
                            t("podrás deshacerlo. El cambio se verifica leyendo la base."),
                    )
                }
            },
            confirmButton = {
                Button(
modifier = Modifier.heightIn(min = 48.dp),onClick = {
                    pendingConfirm = null
                    onApplyParam(pending.param.id, pending.toUi)
                }) { Text(t("Aplicar cambio")) }
            },
            dismissButton = {
                OutlinedButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = { pendingConfirm = null }) { Text(t("Cancelar")) }
            },
        )
    }
    pendingSwitchConfirm?.let { pending ->
        AlertDialog(
            onDismissRequest = { pendingSwitchConfirm = null },
            title = { Text(t("Confirmar: ") + t(pending.labelEs)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    pending.reasons.forEach { Text("• " + tDynamic(it)) }
                    Text(
                        t("Antes de escribir se guarda una copia del estado leído y ") +
                            t("podrás deshacerlo. El cambio se verifica leyendo la base."),
                    )
                }
            },
            confirmButton = {
                Button(
modifier = Modifier.heightIn(min = 48.dp),onClick = {
                    pendingSwitchConfirm = null
                    pendingSwitch[pending.id] = pending.toValue
                    onApplyParam(pending.id, if (pending.toValue) 1 else 0)
                }) { Text(t("Aplicar cambio")) }
            },
            dismissButton = {
                OutlinedButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = { pendingSwitchConfirm = null }) {
                    Text(t("Cancelar"))
                }
            },
        )
    }
    if (pendingUndo) {
        AlertDialog(
            onDismissRequest = { pendingUndo = false },
            title = { Text(t("¿Deshacer el último cambio?")) },
            text = {
                Text(
                    (undoLabelEs?.let { tDynamic(it) + ". " } ?: "") +
                        t("Se restaurará la copia previa leída y se verificará ") +
                        t("leyendo la base."),
                )
            },
            confirmButton = {
                Button(
modifier = Modifier.heightIn(min = 48.dp),onClick = {
                    pendingUndo = false
                    onUndoLast()
                }) { Text(t("Deshacer")) }
            },
            dismissButton = {
                OutlinedButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = { pendingUndo = false }) { Text(t("Cancelar")) }
            },
        )
    }
    if (pendingRestoreKnown) {
        AlertDialog(
            onDismissRequest = { pendingRestoreKnown = false },
            title = { Text(t("¿Restaurar tu configuración conocida?")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        t("Se aplicarán estos ") +
                            KnownConfigRestore.entries.size + " " +
                            t("valores a la base, con el volante quieto y sin partida:"),
                    )
                    KnownConfigRestore.resumenEs.forEach { Text("• " + t(it)) }
                    Text(
                        t("Antes de escribir se lee y guarda una copia de tu ") +
                            t("ajuste actual completo: si alguna lectura falla, ") +
                            t("no se escribe nada. Después se verifica leyendo ") +
                            t("cada valor; si algo no coincide, se restaura tu ") +
                            t("ajuste anterior. Y podrás deshacer la ") +
                            t("restauración con «Deshacer último cambio»."),
                    )
                    Text(
                        t("No se toca el muelle, el filtro, los pedales ni ") +
                            t("tus perfiles guardados."),
                    )
                }
            },
            confirmButton = {
                Button(
modifier = Modifier.heightIn(min = 48.dp),onClick = {
                    pendingRestoreKnown = false
                    onRestoreKnownConfig()
                }) { Text(t("Restaurar configuración")) }
            },
            dismissButton = {
                OutlinedButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = { pendingRestoreKnown = false }) {
                    Text(t("Cancelar"))
                }
            },
        )
    }
}

/**
 * Tarjeta «Restaurar configuración conocida de Alberto» (B6-4). El
 * botón solo abre la confirmación con los valores exactos
 * ([KnownConfigRestore.resumenEs]); la escritura la hace SafeApply en
 * el coordinador, con snapshot previo, verificación por lectura y
 * deshacer. Sin conexión o en solo lectura, deshabilitado.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RestoreKnownConfigCard(
    enabled: Boolean,
    connected: Boolean,
    state: BaseParamApplyState,
    onRestore: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                t("Configuración conocida de Alberto"),
                fontWeight = FontWeight.Bold,
            )
            Text(
                KnownConfigRestore.resumenEs.joinToString(" · ") { t(it) },
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                t("Vuelve a estos valores de una vez, con copia previa de tu ") +
                    t("ajuste actual, verificación por lectura y opción de ") +
                    t("deshacer. No toca muelle, filtro ni pedales."),
                style = MaterialTheme.typography.bodySmall,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
modifier = Modifier.heightIn(min = 48.dp),onClick = onRestore, enabled = enabled) {
                    Text(t("Restaurar configuración conocida"))
                }
                ApplyStateChip(state)
            }
            if (!connected) Text(
                t("Sin conexión: conecta el R3 para poder restaurar. ") +
                    t("No se ha aplicado nada."),
                style = MaterialTheme.typography.bodySmall,
            )
            if (state.status == BaseApplyStatus.Applying) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator()
                    Text(
                        state.messageEs?.let { tDynamic(it) }
                            ?: t("Restaurando y verificando por lectura…"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            } else state.messageEs?.let {
                Text(
                    tDynamic(it),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.status == BaseApplyStatus.Error) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
        }
    }
}

/**
 * Copia previa visible: valores leídos ahora mismo. Es informativa; el
 * snapshot que protege la escritura lo relee SafeApply justo antes de
 * escribir, y «Deshacer» restaura el de la última aplicación verificada.
 */
@Composable
private fun SnapshotCard(
    params: List<HomeBaseParam>,
    invertFfb: Boolean?,
    handProtection: Boolean?,
    canUndo: Boolean,
    undoLabelEs: String?,
    onUndo: () -> Unit,
) {
    val leidos = params.filter { it.readValue != null }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(t("Copia previa (valores leídos)"), fontWeight = FontWeight.Bold)
            if (leidos.isEmpty() && invertFfb == null && handProtection == null) {
                Text(
                    t("Todavía no se ha leído ningún valor. Sin lectura previa no ") +
                        t("se aplica ningún cambio."),
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                Text(
                    (leidos.map { t(it.labelEs) + ": " + it.formatCurrent() } +
                        listOfNotNull(
                            invertFfb?.let {
                                t("Invertir fuerza: ") +
                                    t(if (it) "activado" else "desactivado")
                            },
                            handProtection?.let {
                                t("Protección de manos: ") +
                                    t(if (it) "activada" else "desactivada")
                            },
                        )).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    t("Justo antes de escribir se vuelve a leer el parámetro y esa ") +
                        t("copia es la que permite deshacer."),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            OutlinedButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = onUndo, enabled = canUndo) {
                Text(
                    t("Deshacer último cambio") +
                        (undoLabelEs?.let { " (" + tDynamic(it) + ")" } ?: ""),
                )
            }
            if (!canUndo) Text(
                t("Sin cambio verificado que deshacer en esta sesión."),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ApplyStateChip(state: BaseParamApplyState) {
    when (state.status) {
        BaseApplyStatus.Idle -> Unit
        BaseApplyStatus.Applying -> AssistChip(
            onClick = {}, enabled = false, label = { Text(t("Aplicando y verificando…")) },
        )
        BaseApplyStatus.Verified -> AssistChip(
            onClick = {}, enabled = false, label = { Text(t("Verificado por lectura")) },
        )
        BaseApplyStatus.Error -> AssistChip(
            onClick = {}, enabled = false, label = { Text(t("Error al aplicar")) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ParamSliderRow(
    param: HomeBaseParam,
    session: HomeBaseSessionState,
    proposedUi: Int?,
    applyState: BaseParamApplyState,
    anyApplying: Boolean,
    onPropose: (Int) -> Unit,
    onDiscard: () -> Unit,
    onApply: (Int) -> Unit,
) {
    val spec = param.spec()
    val editable = param.isEditable(session, anyApplying)
    val currentUi = param.approxUiValue()
    val shownUi = proposedUi ?: currentUi
    val modified = proposedUi != null && proposedUi != param.readUiValue()
    // Texto del editor: se resincroniza al cambiar propuesta o lectura.
    var editorText by remember(param.id, proposedUi, param.readValue) {
        mutableStateOf(shownUi?.toString() ?: "")
    }
    val editorUi = editorText.toIntOrNull()
    val editorErrors = when {
        editorText.isEmpty() -> listOf("Escribe un valor.")
        editorUi == null -> listOf("Solo números enteros.")
        else -> BaseManualPlan.validateUi(param.id, editorUi)
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(t(param.labelEs), fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f))
                Text(
                    param.formatCurrent(),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                )
            }
            Text(t(param.helpEs), style = MaterialTheme.typography.bodySmall)
            Text(param.rangeUiLabel(), style = MaterialTheme.typography.bodySmall)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (spec != null && !spec.writable) AssistChip(
                    onClick = {}, enabled = false,
                    label = {
                        Text(
                            t(
                                if (spec.scaleConfirmed) "Solo lectura"
                                else "Solo lectura · escala sin confirmar",
                            ),
                        )
                    },
                ) else availabilityLabel(param.availability)?.let { AssistChip(
                    onClick = {}, enabled = false, label = { Text(t(it)) }) }
                if (session.connection != HomeBaseConnectionState.Connected) AssistChip(
                    onClick = {}, enabled = false, label = { Text(t("Sin conexión")) })
                else if (session.readOnlyMode && spec?.writable == true) AssistChip(
                    onClick = {}, enabled = false, label = { Text(t("Solo lectura")) })
                if (modified) AssistChip(
                    onClick = {}, enabled = false, label = { Text(t("Modificado sin aplicar")) })
                ApplyStateChip(applyState)
            }
            if (applyState.status == BaseApplyStatus.Applying) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator()
                    Text(
                        applyState.messageEs?.let { tDynamic(it) }
                            ?: t("Escribiendo y verificando por lectura…"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            } else applyState.messageEs?.let {
                Text(
                    tDynamic(it),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (applyState.status == BaseApplyStatus.Error) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
            if (spec == null || !spec.writable) {
                Text(
                    if (spec?.scaleConfirmed == false) {
                        t("Pendiente de confirmar su escala contra la app oficial; ") +
                            t("de momento solo se lee, no se escribe.")
                    } else {
                        t("Solo lectura: este valor no se escribe desde la app.")
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = {
                        val base = shownUi ?: spec.uiMin
                        onPropose((base - spec.uiStep).coerceIn(spec.uiMin, spec.uiMax))
                    },
                    enabled = editable,
                    modifier = Modifier.semantics {
                        contentDescription = t("Bajar") + " " + t(param.labelEs)
                    }.heightIn(min = 48.dp),
                ) { Text(t("−")) }
                Slider(
                    // Sin lectura el deslizador va al mínimo pero bloqueado y
                    // rotulado «Sin leer»: no representa ningún valor real.
                    value = (shownUi ?: spec.uiMin)
                        .coerceIn(spec.uiMin, spec.uiMax).toFloat(),
                    onValueChange = { raw ->
                        val stepped = (raw / spec.uiStep).roundToInt() * spec.uiStep
                        onPropose(stepped.coerceIn(spec.uiMin, spec.uiMax))
                    },
                    // Al soltar NO se aplica: hace falta pulsar «Aplicar».
                    valueRange = spec.uiMin.toFloat()..spec.uiMax.toFloat(),
                    steps = ((spec.uiMax - spec.uiMin) / spec.uiStep - 1).coerceAtLeast(0),
                    enabled = editable,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp).semantics {
                        contentDescription = t(param.labelEs) + ", " + t("actual") +
                            " " + param.formatCurrent() +
                            (proposedUi?.let {
                                ", " + t("propuesto") + " " + formatUiValue(spec, it)
                            } ?: "") +
                            ", " + t("rango seguro") +
                            " ${spec.uiMin} " + t("a") + " ${spec.uiMax}${spec.unit}"
                    },
                )
                OutlinedButton(
                    onClick = {
                        val base = shownUi ?: spec.uiMin
                        onPropose((base + spec.uiStep).coerceIn(spec.uiMin, spec.uiMax))
                    },
                    enabled = editable,
                    modifier = Modifier.semantics {
                        contentDescription = t("Subir") + " " + t(param.labelEs)
                    }.heightIn(min = 48.dp),
                ) { Text(t("+")) }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = editorText,
                    onValueChange = { text ->
                        editorText = text.filter { it.isDigit() || it == '-' }
                        val parsed = editorText.toIntOrNull()
                        if (parsed != null &&
                            BaseManualPlan.validateUi(param.id, parsed).isEmpty()
                        ) {
                            onPropose(parsed)
                        }
                    },
                    label = {
                        Text(
                            t("Valor") + if (spec.unit.isNotEmpty()) " (${spec.unit})" else "",
                        )
                    },
                    singleLine = true,
                    enabled = editable,
                    isError = editorErrors.isNotEmpty() && editorText.isNotEmpty(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                Button(
modifier = Modifier.heightIn(min = 48.dp),
                    onClick = { proposedUi?.let(onApply) },
                    enabled = editable && modified && editorUi == proposedUi,
                ) { Text(t("Aplicar")) }
                OutlinedButton(
modifier = Modifier.heightIn(min = 48.dp),
                    onClick = onDiscard,
                    enabled = modified && applyState.status != BaseApplyStatus.Applying,
                ) { Text(t("Descartar")) }
            }
            when {
                editorErrors.isNotEmpty() && editorText.isNotEmpty() -> Text(
                    tDynamic(editorErrors.first()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                modified && proposedUi != null -> Text(
                    t("Nuevo valor: ") + formatUiValue(spec, proposedUi) + " " +
                        "(" + t("actual") + ": " + param.formatCurrent() + "). " +
                        t("Pulsa «Aplicar» para enviarlo."),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (param.availability == HomeBaseAvailability.PendingValidation) Text(
                t("Todavía no se ha confirmado cómo se cambia este ajuste en tu R3. ") +
                    t("No se enviará ningún comando."),
                style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(2.dp))
        }
    }
}

@Composable
private fun SwitchRow(
    label: String,
    help: String,
    value: Boolean?,
    pendingValue: Boolean? = null,
    applyState: BaseParamApplyState = BaseParamApplyState(),
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(t(label), fontWeight = FontWeight.Bold)
                    Text(t(help), style = MaterialTheme.typography.bodySmall)
                    if (value == null) Text(
                        t("Sin leer"), style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    // Muestra lo propuesto mientras se confirma/aplica; el
                    // valor bueno es el leído cuando la verificación llega.
                    checked = pendingValue ?: value ?: false,
                    onCheckedChange = onChange,
                    enabled = enabled,
                    modifier = Modifier.semantics {
                        contentDescription = t(label) + ", " +
                            t(
                                when (value) {
                                    true -> "activado"
                                    false -> "desactivado"
                                    null -> "sin leer"
                                },
                            )
                    },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ApplyStateChip(applyState)
            }
            applyState.messageEs?.let {
                Text(
                    tDynamic(it),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (applyState.status == BaseApplyStatus.Error) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
        }
    }
}
