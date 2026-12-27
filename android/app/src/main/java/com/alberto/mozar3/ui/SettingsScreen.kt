package com.alberto.mozar3.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.alberto.mozar3.ui.strings.t
import com.alberto.mozar3.voice.VoiceLanguageSetting

/**
 * Pantalla de Ajustes de la app (v1).
 *
 * Es una pantalla tonta a propósito: recibe el estado ya resuelto y solo
 * avisa mediante callbacks. No guarda preferencias, no accede a Bluetooth,
 * no lee ni sanea el registro de diagnóstico y no aplica ningún cambio al
 * Moza R3. Quien integre decide persistencia y efectos reales.
 *
 * Seguridad: ninguna opción de esta pantalla puede desactivar las
 * confirmaciones de cambios de riesgo ni habilitar calibración, reset,
 * firmware o modo BLE/USB. Esas funciones siguen fuera de la v1.
 */

enum class SettingsThemeMode(
    val labelEs: String,
    val descriptionEs: String,
) {
    System(
        labelEs = "Como el sistema",
        descriptionEs = "Sigue el tema claro u oscuro del móvil.",
    ),
    Light(
        labelEs = "Claro",
        descriptionEs = "Fondo claro siempre.",
    ),
    Dark(
        labelEs = "Oscuro",
        descriptionEs = "Fondo oscuro siempre, más cómodo de noche.",
    ),
}

enum class SettingsVoiceConfirmation(
    val labelEs: String,
    val descriptionEs: String,
) {
    ImportantOnly(
        labelEs = "Solo cambios importantes",
        descriptionEs = "Pregunta antes de saltos grandes o cambios de riesgo. " +
            "Los cambios pequeños se anuncian al aplicarlos.",
    ),
    All(
        labelEs = "Confirmar todos los cambios",
        descriptionEs = "Pregunta antes de aplicar cualquier cambio pedido por voz.",
    ),
    SmallWithoutConfirmation(
        labelEs = "Sin confirmación en cambios pequeños",
        descriptionEs = "Aplica directamente los cambios pequeños. " +
            "Los importantes y los de riesgo siempre piden confirmación.",
    ),
}

/**
 * Margen que se deja para poder decir «más duro» sin saturar enseguida.
 *
 * [Reserve90] aplica los perfiles con la fuerza del Moza al 90 % para que
 * «más duro» tenga recorrido; [Full100] usa el 100 % de los perfiles y
 * «más duro» puede saturar, en cuyo caso la app debe avisar y no fingir
 * que ha subido más.
 */
enum class SettingsHarderMargin(
    val labelEs: String,
    val descriptionEs: String,
) {
    Reserve90(
        labelEs = "Reservar margen: 90 %",
        descriptionEs = "Los perfiles se aplican al 90 % para que «más duro» " +
            "tenga recorrido sin saturar. Fuerza máxima algo menor.",
    ),
    Full100(
        labelEs = "Fuerza completa: 100 %",
        descriptionEs = "Los perfiles se aplican al 100 %. «Más duro» puede " +
            "llegar al tope; si satura, la app te avisará.",
    ),
}

/** Alcance por defecto al decir «guarda mi ajuste». */
enum class SettingsSaveScope(
    val labelEs: String,
    val descriptionEs: String,
) {
    AskEachTime(
        labelEs = "Preguntar cada vez",
        descriptionEs = "Al guardar, la app pregunta si es para este coche, " +
            "su clase o todos los coches.",
    ),
    Car(
        labelEs = "Solo este coche",
        descriptionEs = "El ajuste guardado se aplica únicamente al coche actual.",
    ),
    CarClass(
        labelEs = "Toda la clase del coche",
        descriptionEs = "El ajuste guardado se aplica a los coches de la misma clase.",
    ),
    Global(
        labelEs = "Todos los coches",
        descriptionEs = "El ajuste guardado se aplica como preferencia general. " +
            "Un ajuste de coche o de clase sigue teniendo prioridad.",
    ),
}

data class SettingsUiState(
    val themeMode: SettingsThemeMode = SettingsThemeMode.System,
    val voiceConfirmation: SettingsVoiceConfirmation =
        SettingsVoiceConfirmation.ImportantOnly,
    /** La app responde por voz además de mostrar el texto. */
    val spokenResponses: Boolean = true,
    /**
     * Por defecto 100 %, como los perfiles recopilados. Reservar el 90 %
     * es una elección reversible de Alberto, no un cambio silencioso.
     */
    val harderMargin: SettingsHarderMargin = SettingsHarderMargin.Full100,
    val saveScope: SettingsSaveScope = SettingsSaveScope.AskEachTime,
    /** Idioma de toda la app y la voz; español por defecto. */
    val languageSetting: VoiceLanguageSetting = VoiceLanguageSetting.SPANISH,
    /** true solo si hay registro de diagnóstico exportable en esta sesión. */
    val hasDiagnosticLog: Boolean = false,
    /** Resumen seguro para mostrar, sin identificadores; null si no hay. */
    val diagnosticLogSummaryEs: String? = null,
    val versionLabelEs: String = "Versión de desarrollo",
)

@Composable
fun SettingsScreen(
    state: SettingsUiState = SettingsUiState(),
    onThemeModeChange: (SettingsThemeMode) -> Unit,
    onVoiceConfirmationChange: (SettingsVoiceConfirmation) -> Unit,
    onSpokenResponsesChange: (Boolean) -> Unit,
    onHarderMarginChange: (SettingsHarderMargin) -> Unit,
    onSaveScopeChange: (SettingsSaveScope) -> Unit,
    onLanguageSettingChange: (VoiceLanguageSetting) -> Unit = {},
    onExportSanitizedLog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column {
                Text(
                    text = t("Ajustes de la app"),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = t("Estas opciones son de esta app. Cambiarlas aquí no ") +
                        t("envía ningún ajuste a tu Moza R3."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            SettingsSection(
                titleEs = "Idioma / Language",
                descriptionEs = "Idioma de toda la app y de la voz: pantallas, " +
                    "copiloto, reconocimiento y respuestas habladas. " +
                    "Language for the whole app and voice.",
            ) {
                VoiceLanguageSetting.entries.forEach { option ->
                    SettingsOptionRow(
                        labelEs = option.labelEs,
                        descriptionEs = when (option) {
                            VoiceLanguageSetting.SPANISH ->
                                "Toda la app y la voz en español."
                            VoiceLanguageSetting.ENGLISH ->
                                "The whole app and voice in English."
                            VoiceLanguageSetting.SYSTEM ->
                                "Sigue el idioma del móvil. Follows your phone language."
                        },
                        selected = state.languageSetting == option,
                        onSelect = { onLanguageSettingChange(option) },
                    )
                }
            }
        }

        item {
            SettingsSection(
                titleEs = "Tema",
                descriptionEs = "Aspecto de la app en este móvil.",
            ) {
                SettingsThemeMode.entries.forEach { mode ->
                    SettingsOptionRow(
                        labelEs = mode.labelEs,
                        descriptionEs = mode.descriptionEs,
                        selected = state.themeMode == mode,
                        onSelect = { onThemeModeChange(mode) },
                    )
                }
            }
        }

        item {
            SettingsSection(
                titleEs = "Confirmaciones por voz",
                descriptionEs = "Cuándo debe preguntar la app antes de aplicar " +
                    "un cambio pedido por voz. Los cambios de riesgo siempre " +
                    "piden confirmación, elijas lo que elijas aquí.",
            ) {
                SettingsVoiceConfirmation.entries.forEach { mode ->
                    SettingsOptionRow(
                        labelEs = mode.labelEs,
                        descriptionEs = mode.descriptionEs,
                        selected = state.voiceConfirmation == mode,
                        onSelect = { onVoiceConfirmationChange(mode) },
                    )
                }
                SettingsSwitchRow(
                    labelEs = "Respuestas habladas",
                    descriptionEs = "La app responde por voz además de mostrar el texto.",
                    checked = state.spokenResponses,
                    onCheckedChange = onSpokenResponsesChange,
                )
            }
        }

        item {
            SettingsSection(
                titleEs = "Margen para «más duro»",
                descriptionEs = "Cómo se aplican los perfiles para que el " +
                    "comando «más duro» tenga recorrido.",
            ) {
                SettingsHarderMargin.entries.forEach { margin ->
                    SettingsOptionRow(
                        labelEs = margin.labelEs,
                        descriptionEs = margin.descriptionEs,
                        selected = state.harderMargin == margin,
                        onSelect = { onHarderMarginChange(margin) },
                    )
                }
            }
        }

        item {
            SettingsSection(
                titleEs = "Alcance de «guarda mi ajuste»",
                descriptionEs = "A qué coches se aplica tu ajuste personal " +
                    "cuando lo guardas. Prioridad: coche, después clase y " +
                    "después preferencia general.",
            ) {
                SettingsSaveScope.entries.forEach { scope ->
                    SettingsOptionRow(
                        labelEs = scope.labelEs,
                        descriptionEs = scope.descriptionEs,
                        selected = state.saveScope == scope,
                        onSelect = { onSaveScopeChange(scope) },
                    )
                }
            }
        }

        item {
            SettingsSection(
                titleEs = "Registro de diagnóstico",
                descriptionEs = "Exporta el registro de esta sesión para " +
                    "revisar conexiones y lecturas. El archivo exportado " +
                    "oculta la dirección Bluetooth, el número de serie y " +
                    "otros identificadores.",
            ) {
                if (state.hasDiagnosticLog) {
                    Text(
                        text = t(state.diagnosticLogSummaryEs
                            ?: "Hay un registro de esta sesión listo para exportar."),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = onExportSanitizedLog,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .semantics {
                                contentDescription =
                                    t("Exportar registro de diagnóstico saneado, ") +
                                        t("sin dirección Bluetooth ni número de serie")
                            }.heightIn(min = 48.dp),
                    ) {
                        Text(text = t("Exportar registro saneado"))
                    }
                } else {
                    Text(
                        text = t("Todavía no hay eventos en esta sesión. ") +
                            t("Conecta tu R3 o haz una lectura de diagnóstico ") +
                            t("y vuelve aquí para exportar el registro."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onExportSanitizedLog,
                        enabled = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp),
                    ) {
                        Text(text = t("Exportar registro saneado"))
                    }
                }
            }
        }

        item {
            SettingsSection(
                titleEs = "Acerca de y seguridad",
                descriptionEs = null,
            ) {
                Text(
                    text = t(state.versionLabelEs),
                    style = MaterialTheme.typography.labelLarge,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = t("App no oficial para ajustar tu Moza R3. ") +
                        t("No está afiliada a Moza."),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(12.dp))
                SettingsSafetyLine(
                    "Los cambios se aplican solo tras tu confirmación, con copia " +
                        "previa, verificación por lectura y opción de deshacer.",
                )
                SettingsSafetyLine(
                    "Calibraciones, resets, firmware, recentrado y modo " +
                        "USB/BLE se hacen en la app oficial de Moza. Esta app " +
                        "no los ejecuta, tampoco por voz.",
                )
                SettingsSafetyLine(
                    "Tus perfiles y ajustes se guardan en este móvil, sin " +
                        "cuenta. El registro exportado oculta identificadores.",
                )
            }
        }
    }
}

@Composable
private fun SettingsSection(
    titleEs: String,
    descriptionEs: String?,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = t(titleEs),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() },
            )
            if (descriptionEs != null) {
                Text(
                    text = t(descriptionEs),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
            content()
        }
    }
}

@Composable
private fun SettingsOptionRow(
    labelEs: String,
    descriptionEs: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onSelect,
            )
            .padding(vertical = 8.dp)
            .semantics {
                contentDescription = "${t(labelEs)}. ${t(descriptionEs)}"
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = t(labelEs),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
            Text(
                text = t(descriptionEs),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    labelEs: String,
    descriptionEs: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 8.dp)
            .semantics {
                contentDescription = "${t(labelEs)}. ${t(descriptionEs)}"
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = t(labelEs),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = t(descriptionEs),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
        )
    }
}

@Composable
private fun SettingsSafetyLine(textEs: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Text(
            text = t("•  "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = t(textEs),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun SettingsScreenPreview() {
    MaterialTheme {
        SettingsScreen(
            state = SettingsUiState(
                hasDiagnosticLog = true,
                diagnosticLogSummaryEs = "Registro de esta sesión listo para exportar.",
                versionLabelEs = "Versión de desarrollo",
            ),
            onThemeModeChange = {},
            onVoiceConfirmationChange = {},
            onSpokenResponsesChange = {},
            onHarderMarginChange = {},
            onSaveScopeChange = {},
            onExportSanitizedLog = {},
        )
    }
}
