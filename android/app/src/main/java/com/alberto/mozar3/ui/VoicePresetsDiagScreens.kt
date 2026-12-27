package com.alberto.mozar3.ui

import com.alberto.mozar3.ui.strings.UiLanguage
import com.alberto.mozar3.ui.strings.t

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

// ---------------------------------------------------------------------------
// Voz
// ---------------------------------------------------------------------------

enum class VoiceUiState {
    Idle, Listening, Processing, NeedsConfirmation,
    NeedsDisambiguation, NotUnderstood, Error, Done
}

data class VoiceOptionUi(
    val id: String,
    val label: String,
    val detail: String? = null
)

data class VoiceUiModel(
    val state: VoiceUiState = VoiceUiState.Idle,
    val transcript: String? = null,
    val interpretation: String? = null,
    val message: String? = null,
    val options: List<VoiceOptionUi> = emptyList(),
    val examples: List<String> = listOf(
        "carga el Porsche nueve once GT3 de Competizione",
        "pon la fricción al quince por ciento",
        "se me va al final de las curvas",
        "al frenar no me gira",
        "funcionó"
    ),
    val isConnected: Boolean = false,
    val readOnlyMode: Boolean = true,
    /** Diagnóstico voz B8, líneas ya en español. */
    val diagnostics: List<String> = emptyList(),
    val micLevel: Float = 0f,
    /** Modo llamada copiloto (B9). */
    val callActive: Boolean = false,
    val callPhaseLabel: String = "Sin llamada",
    val callTurns: List<Pair<Boolean, String>> = emptyList(),
)

/**
 * Pantalla/hoja de voz. Nunca adivina: si hay ambigüedad muestra opciones
 * numeradas (también seleccionables por voz diciendo el número, el juego,
 * el año o la clase; eso lo resuelve el parser, aquí solo se pinta).
 * No escucha en segundo plano: cada comando se inicia con el botón.
 */
@Composable
fun VoiceScreen(
    model: VoiceUiModel,
    onStartListening: () -> Unit,
    onConfirm: () -> Unit,
    onCorrect: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onManualText: (String) -> Unit,
    onSystemDictation: () -> Unit,
    onOptionSelected: (String) -> Unit,
    onStartCall: () -> Unit = {},
    onHangUp: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                t("Voz"),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                if (model.callActive) {
                    t("Llamada en curso: te escucho y te respondo por voz. ") +
                        t("Di «cuelga» o toca Colgar para terminar.")
                } else {
                    t("El micrófono solo se usa cuando lo tocas o durante ") +
                        t("la llamada con el copiloto. No escucha en segundo plano.")
                },
                style = MaterialTheme.typography.bodyMedium
            )
            if (!model.isConnected) {
                Spacer(Modifier.height(8.dp))
                Text(
                    t("Puedo preparar el comando, pero para aplicarlo primero hay que conectar y leer tu R3."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            } else if (model.readOnlyMode) {
                Spacer(Modifier.height(8.dp))
                Text(
                    t("Modo solo lectura: puedes consultar valores, pero la app no escribirá ajustes."),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        t("Llamada con el copiloto"),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        t(model.callPhaseLabel),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics {
                            liveRegion = LiveRegionMode.Polite
                        },
                    )
                    if (model.callActive) {
                        Text(t("Nivel de micrófono"))
                        LinearProgressIndicator(
                            progress = { model.micLevel.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        model.callTurns.takeLast(8).forEach { (esUsuario, texto) ->
                            Text(
                                (if (esUsuario) t("Tú: ") else t("Copiloto: ")) + texto,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (esUsuario) {
                                    FontWeight.Normal
                                } else {
                                    FontWeight.SemiBold
                                },
                            )
                        }
                        Button(
                            onClick = onHangUp,
                            modifier = Modifier.fillMaxWidth()
                                .heightIn(min = 64.dp),
                        ) { Text(t("Colgar")) }
                    } else {
                        Text(
                            t("Escucha continua: hablas, te respondo por voz ") +
                                t("y sigo escuchando, como una llamada. ") +
                                t("La pantalla se mantiene encendida."),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Button(
                            onClick = onStartCall,
                            modifier = Modifier.fillMaxWidth()
                                .heightIn(min = 64.dp),
                        ) { Text(t("Iniciar llamada")) }
                    }
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(16.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (model.state == VoiceUiState.Listening ||
                            model.state == VoiceUiState.Processing
                        ) {
                            CircularProgressIndicator(Modifier.padding(end = 12.dp))
                        }
                        Text(
                            text = t(when (model.state) {
                                VoiceUiState.Idle -> "Toca el micrófono y di un comando"
                                VoiceUiState.Listening -> "Escuchando…"
                                VoiceUiState.Processing -> "Procesando…"
                                VoiceUiState.NeedsConfirmation -> "Confirmar comando"
                                VoiceUiState.NeedsDisambiguation -> "Hay varias opciones parecidas"
                                VoiceUiState.NotUnderstood -> "No te he entendido"
                                VoiceUiState.Error -> "Algo ha fallado"
                                VoiceUiState.Done -> "Hecho"
                            }),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    model.transcript?.let { Text(t("Has dicho: ") + "“$it”") }
                    model.interpretation?.let { Text(t("He entendido: ") + t(it)) }
                    model.message?.let { Text(t(it)) }
                }
            }
        }

        if (model.state == VoiceUiState.NeedsDisambiguation && model.options.isNotEmpty()) {
            item {
                Text(
                    t("Di el número, el juego, el año o la clase. No voy a adivinar."),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            itemsIndexed(model.options, key = { _, o -> o.id }) { index, option ->
                OutlinedButton(
                    onClick = { onOptionSelected(option.id) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .semantics {
                            contentDescription =
                                t("Opción ") + "${index + 1}: " + t(option.label) +
                                    (option.detail?.let { ", " + t(it) } ?: "")
                        }.heightIn(min = 48.dp)
                ) {
                    Text(
                        "${index + 1}. " + t(option.label) +
                            (option.detail?.let { " (" + t(it) + ")" } ?: "")
                    )
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (model.state) {
                    VoiceUiState.Idle, VoiceUiState.Done -> Button(
                        onClick = onStartListening,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    ) { Text(t("Hablar")) }

                    VoiceUiState.Listening, VoiceUiState.Processing -> OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    ) { Text(t("Cancelar")) }

                    VoiceUiState.NeedsConfirmation -> {
                        Button(
                            onClick = onConfirm,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        ) { Text(t("Confirmar")) }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(onClick = onCorrect, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                                Text(t("Corregir"))
                            }
                            OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                                Text(t("Cancelar"))
                            }
                        }
                    }

                    VoiceUiState.NeedsDisambiguation -> OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    ) { Text(t("Cancelar. No he cambiado nada")) }

                    VoiceUiState.NotUnderstood, VoiceUiState.Error -> {
                        Button(
                            onClick = onRetry,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        ) { Text(t("Intentarlo de nuevo")) }
                        OutlinedButton(
                            onClick = onSystemDictation,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) { Text(t("Probar dictado del sistema")) }
                        Text(
                            t("O escribe el comando en el campo de abajo."),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        item {
            // Entrada manual SIEMPRE visible aquí (B8): antes el botón
            // navegaba a Coches y no dejaba escribir el comando.
            var textoManual by remember { mutableStateOf("") }
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        t("Escribir comando"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    OutlinedTextField(
                        value = textoManual,
                        onValueChange = { textoManual = it },
                        label = { Text(t("Ej.: se me va al final de las curvas")) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = false,
                    )
                    Button(
                        onClick = {
                            val comando = textoManual.trim()
                            if (comando.isNotEmpty()) {
                                textoManual = ""
                                onManualText(comando)
                            }
                        },
                        enabled = textoManual.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(t("Enviar al copiloto")) }
                    OutlinedButton(
                        onClick = onSystemDictation,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(t("Dictado del sistema")) }
                }
            }
        }

        if (model.diagnostics.isNotEmpty()) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            t("Diagnóstico de voz"),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(t("Nivel de micrófono"))
                        LinearProgressIndicator(
                            progress = { model.micLevel.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        model.diagnostics.forEach { Text(t(it), style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }

        if (model.examples.isNotEmpty()) {
            item {
                Text(t("Ejemplos"), style = MaterialTheme.typography.titleSmall)
                model.examples.forEach { Text("• “" + t(it) + "”") }
                Spacer(Modifier.height(4.dp))
                Text(
                    t("Calibración, resets, firmware y modo USB no se hacen por voz: ") +
                        t("hazlos en la app oficial de Moza."),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Presets
// ---------------------------------------------------------------------------

enum class PresetComponentUi(val label: String) {
    Base("Base"), Wheel("Volante"), Pedals("Pedales"), Cars("Coches")
}

data class PresetUi(
    val id: String,
    val name: String,
    val component: PresetComponentUi,
    val isOfficial: Boolean,
    val summary: String,
    val changeCount: Int? = null
)

/**
 * Biblioteca local de presets, sin cuenta. Aplicar escribe en el R3, así que
 * queda deshabilitado en modo solo lectura o sin conexión; consultar,
 * guardar, renombrar, duplicar y borrar son acciones locales.
 * Borrar y reemplazar piden confirmación; borrar nunca toca el R3.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PresetsScreen(
    presets: List<PresetUi>,
    isConnected: Boolean,
    readOnlyMode: Boolean,
    onApply: (String) -> Unit,
    onViewDifferences: (String) -> Unit,
    onSaveCurrent: () -> Unit,
    onRename: (String, String) -> Unit,
    onDuplicate: (String) -> Unit,
    onReplace: (String) -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var filter by remember { mutableStateOf<PresetComponentUi?>(null) }
    var pendingDelete by remember { mutableStateOf<PresetUi?>(null) }
    var pendingReplace by remember { mutableStateOf<PresetUi?>(null) }
    var pendingApply by remember { mutableStateOf<PresetUi?>(null) }
    var pendingRename by remember { mutableStateOf<PresetUi?>(null) }

    val visible = presets.filter { filter == null || it.component == filter }
    val canApply = isConnected && !readOnlyMode

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                t("Presets"),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                t("Biblioteca local, sin cuenta. Los oficiales se marcan como «Oficial Moza» ") +
                    t("y los tuyos como «Mío»."),
                style = MaterialTheme.typography.bodyMedium
            )
            if (!canApply) {
                Spacer(Modifier.height(8.dp))
                Text(
                    if (!isConnected) {
                        t("Sin conexión: puedes consultar presets, pero no aplicarlos. ") +
                            t("Conecta y lee tu R3 antes de aplicar cambios.")
                    } else {
                        t("Modo solo lectura: aplicar presets está bloqueado hasta validar ") +
                            t("la lectura del ángulo. No se enviará ningún comando.")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onSaveCurrent, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(t("Guardar configuración actual"))
            }
        }

        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
modifier = Modifier.heightIn(min = 48.dp),
                    selected = filter == null,
                    onClick = { filter = null },
                    label = { Text(t("Todos")) }
                )
                PresetComponentUi.entries.forEach { component ->
                    FilterChip(
modifier = Modifier.heightIn(min = 48.dp),
                        selected = filter == component,
                        onClick = { filter = component },
                        label = { Text(t(component.label)) }
                    )
                }
            }
        }

        if (visible.isEmpty()) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            t(if (presets.isEmpty()) {
                                "Todavía no tienes presets"
                            } else {
                                "Ningún preset de este tipo"
                            }),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            if (presets.isEmpty()) {
                                t("Guarda la configuración actual para reutilizarla.")
                            } else {
                                t("Prueba con «Todos»: los presets de otros ") +
                                    t("componentes siguen en tu biblioteca.")
                            }
                        )
                    }
                }
            }
        }

        items(visible, key = { it.id }) { preset ->
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(preset.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        t(preset.component.label) + " · " +
                            if (preset.isOfficial) t("Oficial Moza") else t("Mío"),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(t(preset.summary), style = MaterialTheme.typography.bodyMedium)
                    preset.changeCount?.let { count ->
                        Text(
                            if (count == 1) {
                                t("Se cambiará 1 ajuste frente a tu estado actual.")
                            } else {
                                t("Se cambiarán ") + count +
                                    t(" ajustes frente a tu estado actual.")
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { pendingApply = preset },
                            enabled = canApply,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text(t("Aplicar")) }
                        OutlinedButton(
                            onClick = { onViewDifferences(preset.id) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text(t("Ver diferencias")) }
                    }
                    if (!preset.isOfficial) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = { pendingRename = preset },
                                modifier = Modifier.semantics {
                                    contentDescription = t("Renombrar ") + preset.name
                                }.heightIn(min = 48.dp),
                            ) { Text(t("Renombrar")) }
                            TextButton(
                                onClick = { onDuplicate(preset.id) },
                                modifier = Modifier.semantics {
                                    contentDescription = t("Duplicar ") + preset.name
                                }.heightIn(min = 48.dp),
                            ) { Text(t("Duplicar")) }
                            TextButton(
                                onClick = { pendingReplace = preset },
                                modifier = Modifier.semantics {
                                    contentDescription = t("Reemplazar ") + preset.name
                                }.heightIn(min = 48.dp),
                            ) { Text(t("Reemplazar")) }
                            TextButton(
                                onClick = { pendingDelete = preset },
                                modifier = Modifier.semantics {
                                    contentDescription = t("Borrar ") + preset.name
                                }.heightIn(min = 48.dp),
                            ) { Text(t("Borrar")) }
                        }
                    }
                }
            }
        }
    }

    pendingApply?.let { preset ->
        AlertDialog(
            onDismissRequest = { pendingApply = null },
            title = { Text(t("Aplicar preset “") + preset.name + "”") },
            text = {
                Text(
                    (preset.changeCount?.let {
                        if (it == 1) {
                            t("Se cambiará 1 ajuste. ")
                        } else {
                            t("Se cambiarán ") + it + t(" ajustes. ")
                        }
                    } ?: "") +
                        t("Se guardará una copia del estado actual para deshacer.")
                )
            },
            confirmButton = {
                Button(
modifier = Modifier.heightIn(min = 48.dp),onClick = { pendingApply = null; onApply(preset.id) }) {
                    Text(t("Aplicar preset"))
                }
            },
            dismissButton = {
                TextButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = { pendingApply = null }) { Text(t("Cancelar")) }
            }
        )
    }

    pendingRename?.let { preset ->
        var nuevoNombre by remember(preset.id) { mutableStateOf(preset.name) }
        val nombreLimpio = nuevoNombre.trim()
        AlertDialog(
            onDismissRequest = { pendingRename = null },
            title = { Text(t("Renombrar preset")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = nuevoNombre,
                        onValueChange = { nuevoNombre = it.take(120) },
                        label = { Text(t("Nombre del preset")) },
                        singleLine = true,
                        isError = nombreLimpio.isEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (nombreLimpio.isEmpty()) {
                        Text(
                            t("El nombre no puede quedar vacío."),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Text(
                        t("Solo cambia el nombre en tu móvil; tu R3 no se toca."),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                Button(
modifier = Modifier.heightIn(min = 48.dp),
                    onClick = {
                        pendingRename = null
                        onRename(preset.id, nombreLimpio)
                    },
                    enabled = nombreLimpio.isNotEmpty() &&
                        nombreLimpio != preset.name,
                ) { Text(t("Guardar nombre")) }
            },
            dismissButton = {
                TextButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = { pendingRename = null }) { Text(t("Cancelar")) }
            }
        )
    }

    pendingReplace?.let { preset ->
        AlertDialog(
            onDismissRequest = { pendingReplace = null },
            title = { Text(t("¿Reemplazar “") + preset.name + "”?") },
            text = { Text(t("Se guardará la configuración actual con ese nombre.")) },
            confirmButton = {
                Button(
modifier = Modifier.heightIn(min = 48.dp),onClick = { pendingReplace = null; onReplace(preset.id) }) {
                    Text(t("Reemplazar preset"))
                }
            },
            dismissButton = {
                TextButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = { pendingReplace = null }) { Text(t("Cancelar")) }
            }
        )
    }

    pendingDelete?.let { preset ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(t("¿Borrar “") + preset.name + "”?") },
            text = {
                Text(t("Se borrará solo de esta app. No se cambiará ningún ajuste del R3."))
            },
            confirmButton = {
                Button(
modifier = Modifier.heightIn(min = 48.dp),onClick = { pendingDelete = null; onDelete(preset.id) }) {
                    Text(t("Borrar preset"))
                }
            },
            dismissButton = {
                TextButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = { pendingDelete = null }) { Text(t("Cancelar")) }
            }
        )
    }
}

// ---------------------------------------------------------------------------
// Diagnóstico (solo lectura)
// ---------------------------------------------------------------------------

data class DiagnosticsUiModel(
    val connectionStateLabel: String = "Sin conectar",
    val deviceDisplayName: String = "Tu R3",
    val channelLabel: String = "Sin detectar",
    val mtuLabel: String = "Sin conocer todavía",
    val writeTypeLabel: String = "Sin conocer todavía",
    val lastSuccessfulReadLabel: String? = null,
    val lastErrorLabel: String? = null,
    /** Valor tal cual se leyó; no se presenta como giro total hasta validar la semántica. */
    val angleReadValueLabel: String? = null,
    val isConnected: Boolean = false,
    val isReadingAngle: Boolean = false,
    /** Prueba de escritura FFB reversible en curso. */
    val isRunningFfbTest: Boolean = false,
    val ffbTestResultLabel: String? = null,
    /** Tanda de lecturas candidatas (solo lectura) en curso. */
    val isReadingCandidates: Boolean = false,
    /** Filas ya interpretadas por safety/CandidateReads; aquí solo se pintan. */
    val candidateRows: List<CandidateRowUi> = emptyList(),
    /** Resumen o error de la tanda de candidatos, si lo hay. */
    val candidateResultLabel: String? = null,
    /**
     * Log RX BLE crudo (B6-5), sección separada del registro principal:
     * líneas `hora RX FFE1 (n B) hex…` ya formateadas y saneadas por
     * `ble/RxLogBuffer` (sin MAC, serie ni nombre completo).
     */
    val rxLogLines: List<String> = emptyList(),
    /** Log RX en pausa: no se guardan notificaciones nuevas. */
    val rxLogPaused: Boolean = false,
    /** Resumen del buffer RX, p. ej. «123/500 líneas · en pausa». */
    val rxLogSummaryLabel: String? = null,
    val logLines: List<String> = emptyList()
)

/**
 * Fila de la tabla de lecturas candidatas. Los textos los construye el
 * coordinador desde `CandidateReads.interpretAll(...)` (cmd, crudo,
 * hipótesis, esperado y veredicto); esta pantalla no interpreta valores
 * ni decide qué comandos se leen.
 */
data class CandidateRowUi(
    val cmdLabel: String,
    val rawLabel: String,
    val hypothesisLabel: String,
    val expectedLabel: String,
    val verdictLabel: String
)

private val MAC_REGEX = Regex("(?i)\\b(?:[0-9A-F]{2}[:-]){5}[0-9A-F]{2}\\b")
private val UUID_REGEX = Regex(
    "(?i)\\b[0-9A-F]{8}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{12}\\b"
)
private val SERIAL_REGEX = Regex("(?i)\\b(?:serie|serial|sn|s/n)\\s*[:=]?\\s*\\S+")

/**
 * Sanea un registro antes de mostrarlo, copiarlo o exportarlo: nunca debe
 * salir la dirección Bluetooth completa, un UUID ni un número de serie.
 */
fun sanitizeDiagnosticLog(raw: String): String = raw
    .replace(MAC_REGEX, t("[dirección oculta]"))
    .replace(UUID_REGEX, t("[identificador oculto]"))
    .replace(SERIAL_REGEX, t("[serie oculta]"))

/**
 * Diagnóstico: lecturas seguras y, solo aquí, la prueba de escritura
 * FFB reversible con confirmación explícita. Sin campo de bytes libres
 * y sin tocar el servicio que no es el canal de ajustes. El registro se
 * sanea siempre antes de mostrarse o de entregarse a copiar/exportar.
 */
@Composable
fun DiagnosticsScreen(
    model: DiagnosticsUiModel,
    onReadAngle: () -> Unit,
    onRunFfbWriteTest: () -> Unit = {},
    /**
     * Pide la tanda de lecturas candidatas (solo lectura, lista blanca de
     * safety/CandidateReads). La pantalla no envía nada: el coordinador
     * lee cada candidato por el transporte, interpreta con CandidateReads
     * y devuelve las filas en [DiagnosticsUiModel.candidateRows].
     * Por defecto no hace nada, para no romper llamadas existentes.
     */
    onReadCandidates: () -> Unit = {},
    /**
     * Log RX crudo (B6-5): pausar/reanudar, limpiar, copiar y
     * exportar. Copiar/exportar no reciben texto: el coordinador lee
     * el buffer en el momento del toque, así el texto va completo
     * aunque la vista se refresque con un pequeño retardo.
     */
    onToggleRxLogPause: () -> Unit = {},
    onClearRxLog: () -> Unit = {},
    onCopyRxLog: () -> Unit = {},
    onExportRxLog: () -> Unit = {},
    onCopySanitizedLog: (String) -> Unit,
    onExportSanitizedLog: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val sanitizedLog = remember(model.logLines, UiLanguage.current) {
        sanitizeDiagnosticLog(model.logLines.joinToString("\n"))
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                t("Diagnóstico"),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                t("Pruebas seguras de lectura. No se enviarán comandos libres ni se tocará ") +
                    t("calibración, firmware o modo USB."),
                style = MaterialTheme.typography.bodyMedium
            )
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DiagRow("Estado", model.connectionStateLabel)
                    DiagRow("Dispositivo", model.deviceDisplayName)
                    DiagRow("Identificador", "Identificador oculto")
                    DiagRow("Canal de ajustes", model.channelLabel)
                    DiagRow("MTU concedido", model.mtuLabel)
                    DiagRow("Tipo de escritura", model.writeTypeLabel)
                    DiagRow(
                        "Última lectura correcta",
                        model.lastSuccessfulReadLabel ?: "Todavía no se ha leído el estado del R3."
                    )
                    model.lastErrorLabel?.let { DiagRow("Último error", it) }
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(t("Primera prueba segura"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        t("Antes de leer: volante quieto y centrado, manos fuera, pies fuera ") +
                            t("de los pedales, sin partida con fuerza activa y con la app oficial ") +
                            t("cerrada. Anota en privado el ángulo que muestra la app oficial.")
                    )
                    Text(
                        t("Solo lectura: pide el ángulo actual y no cambia ningún ajuste. ") +
                            t("Si la base no responde, no se escribe nada: comprueba las ") +
                            t("notificaciones, reconecta una vez y detén las pruebas.")
                    )
                    Button(
                        onClick = onReadAngle,
                        enabled = model.isConnected && !model.isReadingAngle,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    ) {
                        Text(if (model.isReadingAngle) t("Leyendo ángulo…") else t("Leer ángulo"))
                    }
                    if (!model.isConnected) {
                        Text(
                            t("Conecta tu R3 para poder leer el ángulo. No se ha aplicado nada."),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    model.angleReadValueLabel?.let { value ->
                        Text(
                            t("Valor leído del ángulo: ") + t(value),
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            t("Compáralo con el que muestra la app oficial: si coincide es ") +
                                t("giro total; si es la mitad, son grados por lado.")
                        )
                    }
                    Text(
                        t("Ángulo confirmado en tu R3: crudo 450 por lado = 900° totales."),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        item {
            var showConfirm by remember { mutableStateOf(false) }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        t("Prueba de escritura segura FFB"),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        t("Prueba opcional: sube tu FFB 1 % (por ejemplo 70 % → 71 %), ") +
                            t("lo verifica leyendo y restaura el original. ") +
                            t("No cambia ningún otro ajuste.")
                    )
                    Text(
                        t("Antes: volante quieto y centrado, manos fuera, sin ") +
                            t("partida con fuerza activa y app oficial cerrada.")
                    )
                    Button(
                        onClick = { showConfirm = true },
                        enabled = model.isConnected && !model.isReadingAngle &&
                            !model.isRunningFfbTest,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    ) {
                        Text(
                            t(if (model.isRunningFfbTest) {
                                "Probando escritura FFB…"
                            } else {
                                "Prueba de escritura segura FFB"
                            })
                        )
                    }
                    if (!model.isConnected) {
                        Text(
                            t("Conecta tu R3 para hacer la prueba. No se ha aplicado nada."),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    model.ffbTestResultLabel?.let { result ->
                        Text(
                            t(result),
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.semantics {
                                liveRegion = LiveRegionMode.Polite
                            },
                        )
                    }
                }
            }
            if (showConfirm) {
                AlertDialog(
                    onDismissRequest = { showConfirm = false },
                    title = { Text(t("¿Hacer la prueba de escritura FFB?")) },
                    text = {
                        Text(
                            t("Se leerá tu FFB, se escribirá +1 %, se verificará ") +
                                t("leyendo, se restaurará el valor original exacto ") +
                                t("y se verificará otra vez. Cada paso quedará en ") +
                                t("el registro. Mantén el volante quieto y sin ") +
                                t("partida activa.")
                        )
                    },
                    confirmButton = {
                        Button(
modifier = Modifier.heightIn(min = 48.dp),onClick = {
                            showConfirm = false
                            onRunFfbWriteTest()
                        }) { Text(t("Sí, hacer la prueba")) }
                    },
                    dismissButton = {
                        TextButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = { showConfirm = false }) {
                            Text(t("Cancelar"))
                        }
                    }
                )
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        t("Lecturas candidatas (solo lectura)"),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        t("Buscamos el comando de Road Sensitivity (oficial 9), ") +
                            t("interpolación (oficial 0) y límite suave (apagado). ") +
                            t("El filtro FFB ya tiene un probable: cmd12 leído 46. ") +
                            t("Esta tanda lee solo comandos candidatos documentados ") +
                            t("y no escribe nada: ningún ajuste cambiará.")
                    )
                    Text(
                        t("Un crudo que coincida con lo esperado no confirma el ") +
                            t("comando por sí solo (un 0, en especial, vale para ") +
                            t("casi todo). Para confirmarlo habrá que cambiar solo ") +
                            t("ese ajuste en la app oficial y releer: si esta ") +
                            t("lectura se mueve igual, entonces sí.")
                    )
                    Button(
                        onClick = onReadCandidates,
                        enabled = model.isConnected && !model.isReadingAngle &&
                            !model.isRunningFfbTest && !model.isReadingCandidates,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    ) {
                        Text(
                            t(if (model.isReadingCandidates) {
                                "Leyendo candidatos…"
                            } else {
                                "Leer candidatos (solo lectura)"
                            })
                        )
                    }
                    if (!model.isConnected) {
                        Text(
                            t("Conecta tu R3 para leer los candidatos. No se ha aplicado nada."),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    model.candidateResultLabel?.let { result ->
                        Text(
                            t(result),
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.semantics {
                                liveRegion = LiveRegionMode.Polite
                            },
                        )
                    }
                    if (model.candidateRows.isNotEmpty()) {
                        Text(
                            t("cmd · crudo · hipótesis · esperado"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        model.candidateRows.forEach { row ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    row.cmdLabel + t(" · crudo ") + t(row.rawLabel),
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace
                                )
                                Text(
                                    t("Hipótesis: ") + t(row.hypothesisLabel) +
                                        " · " + t("Esperado: ") +
                                        t(row.expectedLabel),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    t(row.verdictLabel),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        Text(
                            t("Sin respuesta no significa «no existe»: puede ser ") +
                                t("timeout o comando no implementado. Nada de esto ") +
                                t("habilita escribir esos comandos."),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        t("Log RX BLE (crudo)"),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        t("Toda notificación recibida, en una sección separada ") +
                            t("para no inundar el registro principal: hora, ") +
                            t("característica (UUID corto) y hex crudo. Sin ") +
                            t("dirección Bluetooth, sin número de serie y sin ") +
                            t("nombre completo del dispositivo. Buffer de 500 ") +
                            t("líneas: al llenarse se descartan las más antiguas.")
                    )
                    Text(
                        t("Para los pedales: pulsa Limpiar, pisa solo el ") +
                            t("acelerador (en esta pantalla también se leen ") +
                            t("los pedales en vivo, solo lectura grupo 37), ") +
                            t("pulsa Pausar y luego Copiar log RX. No se ") +
                            t("escribe nada en pedales ni en calibración; la ") +
                            t("cuenta atrás de calibración es de la app oficial.")
                    )
                    model.rxLogSummaryLabel?.let { summary ->
                        Text(summary, fontWeight = FontWeight.SemiBold)
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onToggleRxLogPause,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) {
                            Text(if (model.rxLogPaused) t("Reanudar") else t("Pausar"))
                        }
                        OutlinedButton(
                            onClick = onClearRxLog,
                            enabled = model.rxLogLines.isNotEmpty(),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text(t("Limpiar")) }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onCopyRxLog,
                            enabled = model.rxLogLines.isNotEmpty(),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text(t("Copiar log RX")) }
                        OutlinedButton(
                            onClick = onExportRxLog,
                            enabled = model.rxLogLines.isNotEmpty(),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text(t("Exportar log RX")) }
                    }
                    if (model.rxLogLines.isEmpty()) {
                        Text(
                            if (model.rxLogPaused) {
                                t("Log RX en pausa y vacío: pulsa Reanudar para ") +
                                    t("volver a registrar notificaciones.")
                            } else {
                                t("Todavía no se ha recibido ninguna notificación.")
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        // Solo las últimas líneas en pantalla (el buffer
                        // guarda 500 y copiar/exportar las lleva todas):
                        // pintar 500 líneas monoespaciadas en cada
                        // refresco haría la pantalla pesada.
                        val shown = model.rxLogLines.takeLast(100)
                        if (model.rxLogLines.size > shown.size) {
                            Text(
                                t("Mostrando las últimas ") + shown.size +
                                    t(" de ") + model.rxLogLines.size +
                                    t(" líneas; copiar/exportar incluye todas."),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        SelectionContainer {
                            Text(
                                shown.joinToString("\n"),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }

        item {
            Text(t("Registro de la sesión"), style = MaterialTheme.typography.titleMedium)
            Text(
                t("El registro oculta dirección Bluetooth, número de serie e identificadores."),
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onCopySanitizedLog(sanitizedLog) },
                    enabled = sanitizedLog.isNotBlank(),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) { Text(t("Copiar registro")) }
                OutlinedButton(
                    onClick = { onExportSanitizedLog(sanitizedLog) },
                    enabled = sanitizedLog.isNotBlank(),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) { Text(t("Exportar registro")) }
            }
        }

        if (sanitizedLog.isBlank()) {
            item { Text(t("Todavía no hay eventos en esta sesión.")) }
        } else {
            item {
                Card(Modifier.fillMaxWidth()) {
                    SelectionContainer {
                        Text(
                            sanitizedLog,
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(t(label), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text(t(value), modifier = Modifier.weight(1f), textAlign = TextAlign.End)
    }
}
