package com.alberto.mozar3

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PedalBike
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsMotorsports
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.alberto.mozar3.ble.BleManager
import com.alberto.mozar3.ble.RxLogBuffer
import com.alberto.mozar3.data.AssetDataLoader
import com.alberto.mozar3.data.CarFeedback
import com.alberto.mozar3.data.CarMemoryStore
import com.alberto.mozar3.data.CarProfile
import com.alberto.mozar3.data.EffectiveGain
import com.alberto.mozar3.data.InGameGuide
import com.alberto.mozar3.data.OfficialPreset
import com.alberto.mozar3.data.OfficialPresets
import com.alberto.mozar3.data.ProfileApplyPlan
import com.alberto.mozar3.data.ProfileApplyPlanner
import com.alberto.mozar3.data.PresetBaseSettings
import com.alberto.mozar3.data.PresetCollisionStrategy
import com.alberto.mozar3.data.PresetComponent
import com.alberto.mozar3.data.PresetItem
import com.alberto.mozar3.data.PresetKind
import com.alberto.mozar3.data.PresetPersonalScope
import com.alberto.mozar3.data.PresetSource
import com.alberto.mozar3.data.PresetStore
import com.alberto.mozar3.safety.ApplyOrigin
import com.alberto.mozar3.safety.ApplyResult
import com.alberto.mozar3.safety.BaseManualPlan
import com.alberto.mozar3.protocol.PedalLive
import com.alberto.mozar3.safety.BleParameterTransport
import com.alberto.mozar3.safety.CandidateReads
import com.alberto.mozar3.safety.ConfirmationRequest
import com.alberto.mozar3.safety.KnownConfigRestore
import com.alberto.mozar3.safety.OrderGroup
import com.alberto.mozar3.safety.ParameterDescriptor
import com.alberto.mozar3.safety.Risk
import com.alberto.mozar3.safety.SafeApply
import com.alberto.mozar3.ui.BaseApplyStatus
import com.alberto.mozar3.ui.BaseParamApplyState
import com.alberto.mozar3.ui.BaseScreen
import com.alberto.mozar3.ui.CandidateRowUi
import com.alberto.mozar3.ui.CarDetailScreen
import com.alberto.mozar3.ui.CarMemoryEntryUi
import com.alberto.mozar3.ui.CarMemoryUi
import com.alberto.mozar3.ui.CarSettingComparisonUi
import com.alberto.mozar3.ui.CarSettingUi
import com.alberto.mozar3.ui.CarUiItem
import com.alberto.mozar3.ui.CarsScreen
import com.alberto.mozar3.ui.CurvasPedal
import com.alberto.mozar3.ui.DiagnosticsScreen
import com.alberto.mozar3.ui.DiagnosticsUiModel
import com.alberto.mozar3.ui.HomeBaseAvailability
import com.alberto.mozar3.ui.HomeBaseConnectionState
import com.alberto.mozar3.ui.HomeBaseSessionState
import com.alberto.mozar3.ui.HomeScreen
import com.alberto.mozar3.ui.JuegoGamma
import com.alberto.mozar3.ui.MozaR3Theme
import com.alberto.mozar3.ui.PedalesEnVivo
import com.alberto.mozar3.ui.PedalsScreen
import com.alberto.mozar3.ui.PresetComponentUi
import com.alberto.mozar3.ui.PresetUi
import com.alberto.mozar3.ui.PresetsScreen
import com.alberto.mozar3.ui.SettingsHarderMargin
import com.alberto.mozar3.ui.SettingsSaveScope
import com.alberto.mozar3.ui.SettingsScreen
import com.alberto.mozar3.ui.SettingsThemeMode
import com.alberto.mozar3.ui.SettingsUiState
import com.alberto.mozar3.ui.SettingsVoiceConfirmation
import com.alberto.mozar3.ui.VoiceOptionUi
import com.alberto.mozar3.ui.VoiceScreen
import com.alberto.mozar3.ui.VoiceUiModel
import com.alberto.mozar3.ui.VoiceUiState
import com.alberto.mozar3.ui.WheelScreen
import com.alberto.mozar3.ui.defaultHomeBaseParams
import com.alberto.mozar3.ui.sanitizeDiagnosticLog
import com.alberto.mozar3.voice.CarGame
import com.alberto.mozar3.voice.CallAction
import com.alberto.mozar3.voice.CallEvent
import com.alberto.mozar3.voice.CallPhase
import com.alberto.mozar3.voice.CallState
import com.alberto.mozar3.voice.CallTurn
import com.alberto.mozar3.voice.CopilotCallMachine
import com.alberto.mozar3.voice.CopilotPhrases
import com.alberto.mozar3.voice.SymptomAdvice
import com.alberto.mozar3.voice.SymptomCopilot
import com.alberto.mozar3.voice.SymptomFeedback
import com.alberto.mozar3.voice.PastTrial
import com.alberto.mozar3.voice.CarVoiceEntry
import com.alberto.mozar3.voice.CarVoiceResult
import com.alberto.mozar3.voice.ParameterVoiceResult
import com.alberto.mozar3.voice.SpeechController
import com.alberto.mozar3.voice.VoiceConfirmationAnswer
import com.alberto.mozar3.voice.VoiceOption
import com.alberto.mozar3.voice.VoiceAction
import com.alberto.mozar3.voice.VoiceApplyContext
import com.alberto.mozar3.voice.VoiceApplyIntent
import com.alberto.mozar3.voice.VoiceApplyPlan
import com.alberto.mozar3.voice.VoiceCarProfileTarget
import com.alberto.mozar3.voice.VoiceParseContext
import com.alberto.mozar3.voice.EnglishVoice
import com.alberto.mozar3.voice.VoiceLanguage
import com.alberto.mozar3.voice.VoiceLanguageSetting
import com.alberto.mozar3.ui.strings.UiLanguage
import com.alberto.mozar3.ui.strings.t
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Integración F3: cableado real de la app.
 *
 * Conectado de verdad: datos empaquetados (232 perfiles + alias v3 y los
 * 14 presets oficiales R3 desde assets), BLE en solo lectura (buscar y
 * conectar al canal FFE0/FFE1), diagnóstico «Leer ángulo» vía
 * [BleParameterTransport], reconocimiento de voz es-ES con
 * [SpeechController], pantalla de Ajustes con preferencias persistidas y
 * guardado local de presets con [PresetStore].
 *
 * Seguridad: toda escritura pasa por SafeApply (copia previa leída,
 * orden seguro, verificación por lectura y deshacer). Ningún botón ni
 * frase simula haber aplicado nada: si no se verificó leyendo, se dice.
 * v0.7 copiloto: voz de salida con frases naturales, síntomas por voz
 * con memoria por coche y coche activo persistido.
 */
class MainActivity : ComponentActivity() {

    /** Para reenviar el resultado del permiso de micrófono (I4). */
    internal var speechControllerRef: SpeechController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val prefs = remember { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
            var settings by remember { mutableStateOf(loadSettings(prefs)) }
            UiLanguage.current = settings.languageSetting.resolve()
            val darkTheme = when (settings.themeMode) {
                SettingsThemeMode.System -> isSystemInDarkTheme()
                SettingsThemeMode.Light -> false
                SettingsThemeMode.Dark -> true
            }
            MozaR3Theme(darkTheme = darkTheme) {
                MozaR3App(
                    activity = this@MainActivity,
                    settings = settings,
                    onSettingsChange = { nuevo ->
                        settings = nuevo
                        saveSettings(prefs, nuevo)
                    },
                )
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        speechControllerRef?.onResultadoPermiso(requestCode, grantResults)
    }

    companion object {
        private const val PREFS = "moza_r3"
    }
}

private fun loadSettings(prefs: android.content.SharedPreferences): SettingsUiState =
    SettingsUiState(
        themeMode = enumOrDefault(prefs.getString("theme", null), SettingsThemeMode.System),
        voiceConfirmation = enumOrDefault(
            prefs.getString("voice_confirmation", null),
            SettingsVoiceConfirmation.ImportantOnly,
        ),
        spokenResponses = prefs.getBoolean("spoken_responses", true),
        harderMargin = enumOrDefault(
            prefs.getString("harder_margin", null), SettingsHarderMargin.Full100,
        ),
        saveScope = enumOrDefault(
            prefs.getString("save_scope", null), SettingsSaveScope.AskEachTime,
        ),
        languageSetting = enumOrDefault(
            prefs.getString("language_setting", null),
            VoiceLanguageSetting.SPANISH,
        ),
    )

private fun saveSettings(
    prefs: android.content.SharedPreferences,
    settings: SettingsUiState,
) {
    prefs.edit()
        .putString("theme", settings.themeMode.name)
        .putString("voice_confirmation", settings.voiceConfirmation.name)
        .putBoolean("spoken_responses", settings.spokenResponses)
        .putString("harder_margin", settings.harderMargin.name)
        .putString("save_scope", settings.saveScope.name)
        .putString("language_setting", settings.languageSetting.name)
        .apply()
}

private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: default

enum class Pantalla(
    val ruta: String,
    val titulo: String,
    val icono: ImageVector,
    val descripcion: String,
) {
    INICIO("inicio", "Inicio", Icons.Filled.Home, "Estado de la conexión con tu Moza R3."),
    BASE("base", "Base", Icons.Filled.SportsMotorsports, "Parámetros de la base R3."),
    VOLANTE("volante", "Volante", Icons.Filled.Lightbulb, "Aro ESX y LED RPM."),
    PEDALES("pedales", "Pedales", Icons.Filled.PedalBike, "SR-P Lite con Performance Kit."),
    COCHES("coches", "Coches", Icons.Filled.DirectionsCar, "Perfiles por coche AC y ACC."),
    PRESETS("presets", "Presets", Icons.Filled.Tune, "Presets oficiales y guardados."),
    VOZ("voz", "Voz", Icons.Filled.Mic, "Control por voz en español."),
    DIAGNOSTICO("diagnostico", "Diagnóstico", Icons.Filled.Build, "Lectura segura del R3."),
    AJUSTES("ajustes", "Ajustes", Icons.Filled.Settings, "Preferencias de la app."),
}

/** Ids de la pantalla Base -> ids de lista blanca del transporte. */
private val PARAM_TRANSPORT_IDS = mapOf(
    "angle" to "steeringAngleDegreesTotal",
    "game_angle" to "gameSteeringAngleDegreesTotal",
    "ffb" to "gameFfbPercent",
    "torque" to "maximumTorquePercent",
    "damper" to "damperPercent",
    "friction" to "frictionPercent",
    // Inercia sin resolver: se leen cmd4 y cmd19 y se comparan con la
    // oficial (Natural Inertia 300, Steering Wheel Inertia 100).
    "inertia_cmd4" to "naturalInertia",
    "inertia" to "steeringWheelInertia",
    "spring" to "springPercent",
    "max_speed" to "maxSteeringSpeed",
    "road_sensitivity" to "roadSensitivity",
    "eq1" to "eqBand1",
    "eq2" to "eqBand2",
    "eq3" to "eqBand3",
    "eq4" to "eqBand4",
    "eq5" to "eqBand5",
    "eq6" to "eqBand6",
    "speed_damper" to "speedDependentDampingPercent",
)

/**
 * Descriptores SafeApply en unidades UI, solo parámetros con escala
 * confirmada en el R3 real. Muelle/speed damper/rigidez límite suave:
 * commandConfirmed=false (escala sin confirmar) -> nunca se escriben.
 */
private val SAFE_DESCRIPTORS: Map<String, ParameterDescriptor> = listOf(
    ParameterDescriptor("steeringAngleDegreesTotal", 180, 1440, OrderGroup.ANGLE_LIMIT, Risk.HIGH, isAngleDegreesTotal = true),
    ParameterDescriptor("gameSteeringAngleDegreesTotal", 180, 1440, OrderGroup.GAME_ANGLE, Risk.HIGH, isAngleDegreesTotal = true),
    ParameterDescriptor("gameFfbPercent", 0, 100, OrderGroup.OTHER, Risk.MEDIUM, isForcePercent = true),
    ParameterDescriptor("maximumTorquePercent", 50, 100, OrderGroup.OTHER, Risk.HIGH, isForcePercent = true),
    ParameterDescriptor("naturalInertia", 0, 500, OrderGroup.MECHANICS),
    ParameterDescriptor("steeringWheelInertia", 0, 500, OrderGroup.MECHANICS),
    ParameterDescriptor("damperPercent", 0, 100, OrderGroup.MECHANICS),
    ParameterDescriptor("frictionPercent", 0, 100, OrderGroup.MECHANICS),
    ParameterDescriptor("maxSteeringSpeed", 10, 200, OrderGroup.MECHANICS),
    ParameterDescriptor("eqBand1", 0, 260, OrderGroup.EQUALIZER_CURVE),
    ParameterDescriptor("eqBand2", 0, 260, OrderGroup.EQUALIZER_CURVE),
    ParameterDescriptor("eqBand3", 0, 260, OrderGroup.EQUALIZER_CURVE),
    ParameterDescriptor("eqBand4", 0, 260, OrderGroup.EQUALIZER_CURVE),
    ParameterDescriptor("eqBand5", 0, 260, OrderGroup.EQUALIZER_CURVE),
    ParameterDescriptor("eqBand6", 0, 260, OrderGroup.EQUALIZER_CURVE),
    ParameterDescriptor("ffbReversed", 0, 1, OrderGroup.INVERT_FFB, Risk.HIGH),
    ParameterDescriptor("safeDriving", 0, 1, OrderGroup.OTHER, Risk.HIGH, isHandProtection = true),
    ParameterDescriptor("springPercent", 0, 100, OrderGroup.MECHANICS, commandConfirmed = false),
    ParameterDescriptor("speedDependentDampingPercent", 0, 100, OrderGroup.MECHANICS, commandConfirmed = false),
    ParameterDescriptor("softLimitStiffness", 0, 500, OrderGroup.SOFT_LIMIT, commandConfirmed = false),
).associateBy { it.id }

/** Ids base_* del plan de perfiles -> id canónico SafeApply (UI). */
private val PROFILE_ID_TO_SAFE = mapOf(
    "base_angle_max" to "steeringAngleDegreesTotal",
    "base_angle_game" to "gameSteeringAngleDegreesTotal",
    "base_ffb_force" to "gameFfbPercent",
    "base_max_torque" to "maximumTorquePercent",
    "base_mechanical_inertia" to "naturalInertia",
    "base_natural_inertia" to "steeringWheelInertia",
    "base_damping" to "damperPercent",
    "base_friction" to "frictionPercent",
    "base_max_speed" to "maxSteeringSpeed",
    "base_eq_band_1" to "eqBand1",
    "base_eq_band_2" to "eqBand2",
    "base_eq_band_3" to "eqBand3",
    "base_eq_band_4" to "eqBand4",
    "base_eq_band_5" to "eqBand5",
    "base_eq_band_6" to "eqBand6",
)

/** Id de pantalla Base -> id canónico SafeApply (UI). */
private val BASE_ID_TO_SAFE = mapOf(
    "angle" to "steeringAngleDegreesTotal",
    "game_angle" to "gameSteeringAngleDegreesTotal",
    "ffb" to "gameFfbPercent",
    "torque" to "maximumTorquePercent",
    "damper" to "damperPercent",
    "friction" to "frictionPercent",
    "inertia_cmd4" to "naturalInertia",
    "inertia" to "steeringWheelInertia",
    "max_speed" to "maxSteeringSpeed",
    "eq1" to "eqBand1", "eq2" to "eqBand2", "eq3" to "eqBand3",
    "eq4" to "eqBand4", "eq5" to "eqBand5", "eq6" to "eqBand6",
    "invert_ffb" to "ffbReversed",
    "hand_protection" to "safeDriving",
)

/** Cerrojo de aplicación: una escritura cada vez + confirmación previa consumible. */
private val SafeApplyConfigV05 = com.alberto.mozar3.safety.Config(
    writesEnabled = true,
    angleSemanticsConfirmed = true,
)

private class ApplyGate {
    val mutex = Mutex()
    var preConfirmed: Boolean = false
    var confirmationDeferred: CompletableDeferred<Boolean>? = null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MozaR3App(
    activity: MainActivity,
    settings: SettingsUiState,
    onSettingsChange: (SettingsUiState) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val entradaActual by navController.currentBackStackEntryAsState()
    val rutaActual = entradaActual?.destination?.route ?: Pantalla.INICIO.ruta
    val pantallaActual = Pantalla.entries.firstOrNull { it.ruta == rutaActual } ?: Pantalla.INICIO

    fun navegarA(ruta: String) {
        navController.navigate(ruta) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    val prefs = remember {
        context.getSharedPreferences("moza_r3", Context.MODE_PRIVATE)
    }

    // --- Estado BLE / sesión (solo lectura siempre en este corte) ---
    var bleState by remember { mutableStateOf(BleManager.State.IDLE) }
    var deviceName by remember { mutableStateOf("MOZA R3") }
    var lastError by remember { mutableStateOf<String?>(null) }
    // Última lectura persistida: visible tras desconectar/navegar/reabrir,
    // siempre marcada como última lectura (no como estado en vivo).
    var lastReadLabel by remember {
        mutableStateOf(prefs.getString("last_read_label", null))
    }
    var angleLabel by remember {
        mutableStateOf(prefs.getString("last_angle_label", null))
    }
    var readingAngle by remember { mutableStateOf(false) }
    var runningFfbTest by remember { mutableStateOf(false) }
    var ffbTestResult by remember { mutableStateOf<String?>(null) }
    var connectingToFound by remember { mutableStateOf(false) }
    val logLines = remember { mutableStateListOf<String>() }
    fun addLog(line: String) {
        // El registro se guarda ya en el idioma actual: se muestra y se
        // exporta tal cual, sin re-traducir (hex/valores intactos).
        logLines += t(line)
        while (logLines.size > 200) logLines.removeAt(0)
    }

    // Log RX BLE crudo (B6-5): buffer separado del registro principal
    // (500 líneas, hora + UUID corto + hex, sin MAC/serie/nombre).
    // Se rellena en el listener BLE, en el hilo de la pila Bluetooth,
    // antes de que el transporte empareje o ignore cada trama; por
    // eso también quedan las respuestas del polling de pedales
    // grupo 37 y cualquier trama espontánea. `rxLogVersion` solo
    // avisa a la UI como mucho cada 250 ms para no recomponer con
    // cada notificación; copiar/exportar lee el buffer directamente,
    // así que el texto copiado siempre va completo aunque la vista
    // vaya un instante por detrás. Pausar también fuerza el refresco.
    val rxLog = remember { RxLogBuffer() }
    var rxLogPaused by remember { mutableStateOf(false) }
    var rxLogVersion by remember { mutableStateOf(0) }
    val lastRxUiRefreshMs = remember { longArrayOf(0L) }

    /** Valores leídos de la base por id de pantalla; ausente = sin leer. */
    var readValues by remember {
        mutableStateOf<Map<String, Int>>(
            // v0.4: ángulo confirmado por lado; lo persistido en v0.3 era
            // crudo por lado (450) y ahora se guarda en total (900).
            (prefs.getString("last_read_values", null)
                ?.split(';')
                ?.mapNotNull { entry ->
                    val parts = entry.split('=', limit = 2)
                    val value = parts.getOrNull(1)?.toIntOrNull()
                    if (parts.size == 2 && value != null) parts[0] to value else null
                }
                ?.toMap()
                ?: emptyMap()).let { valores ->
                if (prefs.getBoolean("angle_total_migrated", false)) {
                    valores
                } else {
                    prefs.edit().putBoolean("angle_total_migrated", true).apply()
                    valores.mapValues { (id, valor) ->
                        if ((id == "angle" || id == "game_angle") && valor in 45..1350) {
                            valor * 2
                        } else {
                            valor
                        }
                    }
                }
            },
        )
    }
    var invertFfb by remember {
        mutableStateOf<Boolean?>(
            when (prefs.getInt("last_invert_ffb", -1)) {
                0 -> false
                1 -> true
                else -> null
            },
        )
    }
    var handProtection by remember {
        mutableStateOf<Boolean?>(
            when (prefs.getInt("last_hand_protection", -1)) {
                0 -> false
                1 -> true
                else -> null
            },
        )
    }

    /** Persiste la última lectura (valores crudos, sin MAC/serie). */
    fun persistLastRead() {
        prefs.edit()
            .putString(
                "last_read_values",
                readValues.entries.joinToString(";") { "${it.key}=${it.value}" },
            )
            .putString("last_read_label", lastReadLabel)
            .putString("last_angle_label", angleLabel)
            .putInt("last_invert_ffb", invertFfb?.let { if (it) 1 else 0 } ?: -1)
            .putInt("last_hand_protection", handProtection?.let { if (it) 1 else 0 } ?: -1)
            .apply()
    }

    // --- Datos empaquetados y biblioteca local ---
    var assets by remember { mutableStateOf<AssetDataLoader.LoadedAssets?>(null) }
    var officialPresets by remember { mutableStateOf<List<OfficialPreset>>(emptyList()) }
    var userPresets by remember { mutableStateOf<List<PresetItem>>(emptyList()) }
    var dataError by remember { mutableStateOf<String?>(null) }
    var avisoPresets by remember { mutableStateOf<String?>(null) }
    val presetStore = remember {
        PresetStore(File(context.filesDir, "presets"))
    }
    var favorites by remember {
        mutableStateOf(prefs.getStringSet("favorites", emptySet())?.toSet() ?: emptySet())
    }
    var hardnessOffsets by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var cocheSeleccionadoId by remember { mutableStateOf<String?>(null) }
    var juegoContexto by remember { mutableStateOf<CarGame?>(null) }
    // Coche activo (B7): el último perfil aplicado y verificado, persistido.
    // No es el coche que se está mirando en el detalle (cocheSeleccionadoId).
    var activeCarId by remember {
        mutableStateOf(prefs.getString("active_car_id", null))
    }
    var activeCarLabel by remember {
        mutableStateOf(prefs.getString("active_car_label", null))
    }
    val carMemoryStore = remember { CarMemoryStore(context.filesDir) }
    /** Sube tras tocar la memoria para recomponer detalle/Inicio. */
    var carMemoryVersion by remember { mutableStateOf(0) }
    /** Contador de variantes de frases de copiloto (B7-5). */
    val varianteVoz = remember { intArrayOf(0) }
    fun siguienteVariante(): Int = varianteVoz[0]++
    /** Espejo vivo del ajuste de respuestas habladas (settings se captura). */
    var respuestasHabladas by remember { mutableStateOf(settings.spokenResponses) }
    /** Idioma efectivo vivo (UI + voz), espejo del ajuste persistido. */
    var idioma by remember { mutableStateOf(settings.languageSetting.resolve()) }
    LaunchedEffect(settings.languageSetting) {
        idioma = settings.languageSetting.resolve()
        UiLanguage.current = idioma
    }
    fun loc(texto: String): String =
        if (idioma == VoiceLanguage.EN) t(texto) else texto

    // --- Voz ---
    var modeloVoz by remember {
        mutableStateOf(VoiceUiModel(message = CopilotPhrases.greeting(0)))
    }
    var pendingCarOptions by remember { mutableStateOf<List<CarVoiceEntry>>(emptyList()) }
    var pendingParamOptions by remember { mutableStateOf<List<VoiceOption>>(emptyList()) }
    var pendingConfirmationText by remember { mutableStateOf<String?>(null) }
    /** Consejo de síntomas esperando el «sí» de Alberto (B7-7). */
    var pendingSymptom by remember { mutableStateOf<SymptomAdvice?>(null) }
    /** Deshacer ofrecido tras feedback «peor/no funcionó» (B10). */
    var pendingUndoFeedback by remember { mutableStateOf(false) }
    /** Comando oído sin volante: queda pendiente, no se pierde (B10). */
    var pendienteSinBle by remember { mutableStateOf<VoiceApplyIntent?>(null) }
    var voiceDiagnostics by remember {
        mutableStateOf<List<String>>(emptyList())
    }
    var voiceMicLevel by remember { mutableStateOf(0f) }
    // --- Llamada con el copiloto (B9) ---
    var callState by remember { mutableStateOf(CallState()) }
    var callTurns by remember { mutableStateOf<List<CallTurn>>(emptyList()) }
    val callToken = remember { intArrayOf(0) }

    // --- Controladores (BLE -> transporte; voz con providers vivos) ---
    var transportRef: BleParameterTransport? = null
    val bleManager = remember {
        BleManager(
            context,
            object : BleManager.Listener {
                override fun onStateChanged(state: BleManager.State) {
                    transportRef?.handleStateChanged(state)
                    scope.launch(Dispatchers.Main) {
                        bleState = state
                        if (state == BleManager.State.READY) {
                            connectingToFound = false
                            lastError = null
                            addLog("Conectado al R3 (canal FFE0/FFE1). Escrituras validadas con verificación por lectura.")
                        }
                        if (state == BleManager.State.IDLE ||
                            state == BleManager.State.ERROR
                        ) {
                            connectingToFound = false
                        }
                    }
                }

                override fun onDeviceFound(found: BleManager.FoundDevice) {
                    scope.launch(Dispatchers.Main) {
                        deviceName = found.name
                        addLog(t("Encontrado ") + found.name + " (RSSI " + found.rssi + ").")
                    }
                    // Conectar al primer R3 encontrado; solo lectura.
                    if (!connectingToFound) {
                        connectingToFound = true
                        bleManagerRef?.connect(found.device)
                    }
                }

                override fun onNotification(
                    bytes: ByteArray,
                    characteristicUuid: java.util.UUID,
                ) {
                    // Primero el log RX crudo (toda notificación, sin
                    // nombre/MAC/serie) y después el transporte, que
                    // solo debe parsear el canal FFE1: una notificación
                    // de otra característica queda registrada pero
                    // nunca se interpreta como trama Moza.
                    val nowMs = System.currentTimeMillis()
                    rxLog.record(nowMs, characteristicUuid, bytes)
                    if (nowMs - lastRxUiRefreshMs[0] >= 250) {
                        lastRxUiRefreshMs[0] = nowMs
                        scope.launch(Dispatchers.Main) { rxLogVersion++ }
                    }
                    if (characteristicUuid == BleManager.CHARACTERISTIC_UUID) {
                        transportRef?.handleNotification(bytes)
                    }
                }

                override fun onError(messageEs: String) {
                    scope.launch(Dispatchers.Main) {
                        lastError = messageEs
                        addLog("Error BLE: $messageEs")
                    }
                }

                override fun onLog(message: String) {
                    scope.launch(Dispatchers.Main) { addLog(message) }
                }
            },
        )
    }
    // Referencia para el listener (se crea antes que el manager).
    bleManagerRef = bleManager
    // Escritura validada en real (FFB 700->710->700 verificado leyendo).
    bleManager.setWritesValidated(true)
    val transport = remember {
        BleParameterTransport(
            ble = bleManager,
            log = { line -> scope.launch(Dispatchers.Main) { addLog(line) } },
        ).also { transportRef = it }
    }

    fun voiceModelBase(): VoiceUiModel = VoiceUiModel(
        isConnected = bleState == BleManager.State.READY,
        readOnlyMode = false,
    )

    // --- Aplicación segura real (v0.5): escritura validada en el R3 ---
    // FFB 700->710 verificado leyendo y restaurado; sin ack espejo, así
    // que SafeApply/transporte verifican siempre por lectura de vuelta.
    var applyStateById by remember {
        mutableStateOf<Map<String, BaseParamApplyState>>(emptyMap())
    }
    var canUndoApply by remember { mutableStateOf(false) }
    var undoLabel by remember { mutableStateOf<String?>(null) }
    var carApplyPlan by remember { mutableStateOf<ProfileApplyPlan?>(null) }
    var carApplyResult by remember { mutableStateOf<String?>(null) }
    var carApplying by remember { mutableStateOf(false) }
    var readingCandidates by remember { mutableStateOf(false) }
    var candidateRows by remember { mutableStateOf<List<CandidateRowUi>>(emptyList()) }
    var candidateResult by remember { mutableStateOf<String?>(null) }
    var confirmRequest by remember { mutableStateOf<ConfirmationRequest?>(null) }
    var pendingVoiceConfirmation by remember {
        mutableStateOf<VoiceApplyIntent.PendienteConfirmacion?>(null)
    }
    var pendingParamActions by remember { mutableStateOf<List<VoiceAction>>(emptyList()) }
    val applyGate = remember { ApplyGate() }

    val safeApply = remember(transport) {
        SafeApply(
            transport = transport,
            descriptors = SAFE_DESCRIPTORS,
            config = SafeApplyConfigV05,
            confirmer = { request ->
                if (applyGate.preConfirmed) {
                    applyGate.preConfirmed = false
                    true
                } else {
                    val deferred = CompletableDeferred<Boolean>()
                    applyGate.confirmationDeferred = deferred
                    scope.launch(Dispatchers.Main) { confirmRequest = request }
                    deferred.await()
                }
            },
        )
    }

    fun mensajeResultado(result: ApplyResult): String {
        val en = idioma == VoiceLanguage.EN
        return when (result) {
            is ApplyResult.Applied -> if (en) {
                "Applied and verified by read-back (${result.changes.size} change(s))."
            } else {
                "Aplicado y verificado por lectura (${result.changes.size} cambio(s))."
            }
            is ApplyResult.AlreadyApplied -> if (en) {
                "It was already like that; nothing was written."
            } else {
                "Ya estaba así; no se ha escrito nada."
            }
            is ApplyResult.Rejected ->
                (if (en) "Not applied: " else "No aplicado: ") +
                    result.reasons.joinToString(" ") { loc(it) }
            is ApplyResult.NotConfirmed -> if (en) {
                "Cancelled at confirmation; nothing was changed."
            } else {
                "Cancelado en la confirmación; no se ha cambiado nada."
            }
            is ApplyResult.RolledBack -> if (en) {
                "Verification failed and your previous setting was restored: " +
                    loc(result.failure)
            } else {
                "Falló la verificación y se restauró tu ajuste anterior: ${result.failure}"
            }
            is ApplyResult.PartialUnknown -> if (en) {
                "Disconnected halfway: it is unknown what was applied. " +
                    "Reconnect and read the values."
            } else {
                "Desconexión a mitad: no se sabe qué quedó aplicado. Reconecta y lee valores."
            }
            is ApplyResult.NeedsOfficialApp -> if (en) {
                "The rollback could not be verified: check the state in the " +
                    "official app before continuing."
            } else {
                "El rollback no se pudo verificar: revisa el estado en la app oficial antes de seguir."
            }
        }
    }

    /** Relee la base en crudo (pantalla) y persiste la última lectura. */
    fun leerValoresBase() {
        if (bleState != BleManager.State.READY) return
        scope.launch {
            val nuevos = readValues.toMutableMap()
            var leidos = 0
            for ((uiId, transportId) in PARAM_TRANSPORT_IDS) {
                val raw = transport.readRaw(transportId)
                if (raw != null) {
                    // Ángulo en pantalla = grados totales; resto, crudo.
                    nuevos[uiId] = if (uiId == "angle" || uiId == "game_angle") raw * 2 else raw
                    leidos++
                    addLog("RX «$uiId» = $raw " + t("crudo"))
                }
            }
            transport.readRaw("ffbReversed")?.let {
                invertFfb = it != 0
                addLog("RX «" + t("invertir FFB") + "» = $it " + t("crudo"))
            }
            transport.readRaw("safeDriving")?.let {
                handProtection = it != 0
                addLog("RX «" + t("protección de manos") + "» = $it " + t("crudo"))
            }
            readValues = nuevos
            if (leidos > 0) {
                lastReadLabel = "$leidos valores de base leídos"
                addLog(t("Valores de base leídos: ") + leidos + t(" de ") + PARAM_TRANSPORT_IDS.size + ".")
                persistLastRead()
            } else {
                lastError = "El R3 no ha respondido a las lecturas. " +
                    "No se ha cambiado ningún ajuste."
            }
        }
    }

    /**
     * Ejecuta un destino UI vía SafeApply (snapshot, orden seguro,
     * verificación por lectura, rollback). [preConfirmed] solo cuando la
     * UI/voz ya mostró el diff exacto y Alberto confirmó.
     *
     * [origin] por defecto genérico (B6-1): perfiles, presets y voz de
     * perfil/dureza nunca escriben invertir FFB ni protección de manos,
     * aunque se colaran en [target] (SafeApply rechaza el conjunto).
     * Solo el switch manual, la frase de voz que solo pide el
     * interruptor y la restauración de configuración conocida (diálogo
     * que lista invertir/protección) pasan
     * [ApplyOrigin.EXPLICIT_CONFIRMED], tras su confirmación específica.
     */
    fun ejecutarAplicacion(
        target: Map<String, Int>,
        titulo: String,
        preConfirmed: Boolean,
        origin: ApplyOrigin = ApplyOrigin.GENERIC,
        onDone: (ApplyResult) -> Unit = {},
    ) {
        if (bleState != BleManager.State.READY) {
            onDone(ApplyResult.Rejected(listOf("Sin conexión Bluetooth con el R3.")))
            return
        }
        val filtrado = target.filterKeys {
            SAFE_DESCRIPTORS[it]?.commandConfirmed == true
        }
        if (filtrado.isEmpty()) {
            onDone(
                ApplyResult.Rejected(
                    listOf("Nada escribible: escala sin confirmar o fuera de lista blanca."),
                ),
            )
            return
        }
        scope.launch {
            val result = applyGate.mutex.withLock {
                applyGate.preConfirmed = preConfirmed
                try {
                    safeApply.apply(filtrado, titulo, origin)
                } finally {
                    applyGate.preConfirmed = false
                }
            }
            canUndoApply = safeApply.lastSnapshotBefore != null
            // Solo una aplicación verificada crea un deshacer nuevo: si
            // ya estaba aplicado (o falló), el snapshot anterior sigue
            // siendo el de antes y su etiqueta no debe cambiar.
            undoLabel = when {
                !canUndoApply -> null
                result is ApplyResult.Applied -> titulo
                else -> undoLabel
            }
            addLog("$titulo: ${mensajeResultado(result)}")
            leerValoresBase()
            onDone(result)
        }
    }

    fun deshacerUltimo(preConfirmed: Boolean, onDone: (ApplyResult) -> Unit = {}) {
        if (bleState != BleManager.State.READY) {
            onDone(ApplyResult.Rejected(listOf("Sin conexión Bluetooth con el R3.")))
            return
        }
        scope.launch {
            val result = applyGate.mutex.withLock {
                applyGate.preConfirmed = preConfirmed
                try {
                    safeApply.undo()
                } finally {
                    applyGate.preConfirmed = false
                }
            }
            canUndoApply = safeApply.lastSnapshotBefore != null
            if (!canUndoApply) undoLabel = null
            addLog(t("Deshacer: ") + mensajeResultado(result))
            leerValoresBase()
            onDone(result)
        }
    }

    /** Snapshot en crudo de los ids del plan de perfiles (ángulo por lado). */
    suspend fun snapshotCrudo(): Map<String, Int> {
        val snapshot = mutableMapOf<String, Int>()
        for (id in ProfileApplyPlanner.idsParaSnapshot) {
            transport.readRaw(id)?.let { snapshot[id] = it }
        }
        return snapshot
    }

    /** Marca el coche cuyo perfil quedó aplicado y verificado (persistido). */
    fun marcarCocheActivo(carId: String, label: String) {
        activeCarId = carId
        activeCarLabel = label
        prefs.edit()
            .putString("active_car_id", carId)
            .putString("active_car_label", label)
            .apply()
    }

    /** Deltas de memoria de un coche; archivo corrupto = sin memoria, con aviso. */
    fun ajustesMemoria(carId: String?): Map<String, Int> {
        if (carId == null) return emptyMap()
        return runCatching {
            carMemoryStore.adjustments(carId).effectiveDeltas()
        }.getOrElse {
            addLog(t("Memoria de ") + carId + t(" no legible: ") + it.message)
            emptyMap()
        }
    }

    /**
     * Destino con un delta aplicado y acotado: rango del descriptor y,
     * al subir, topes de perfil de amortiguación/fricción (B7-7). Si el
     * valor ya supera el tope, un delta negativo baja desde donde está,
     * sin saltos.
     */
    fun valorConDelta(id: String, base: Int, delta: Int): Int {
        val descriptor = SAFE_DESCRIPTORS[id] ?: return base
        var destino = (base + delta).coerceIn(descriptor.minValue, descriptor.maxValue)
        val topePerfil = when (id) {
            "damperPercent" -> 40
            "frictionPercent" -> 35
            else -> null
        }
        if (topePerfil != null && delta > 0) {
            destino = minOf(destino, maxOf(base, topePerfil))
        }
        return destino
    }

    /**
     * Suma la memoria del coche a un destino de perfil. [valoresBase] son
     * los valores del perfil por id SafeApply: si un parámetro con memoria
     * no estaba en el diff (ya coincidía con el perfil), entra ahora con
     * perfil+delta para que el ajuste propio no se pierda al reaplicar.
     */
    fun targetConMemoria(
        target: Map<String, Int>,
        valoresBase: Map<String, Int>,
        carId: String?,
    ): Map<String, Int> {
        val deltas = ajustesMemoria(carId)
        if (deltas.isEmpty()) return target
        val resultado = target.toMutableMap()
        for ((id, delta) in deltas) {
            val base = valoresBase[id] ?: resultado[id] ?: continue
            resultado[id] = valorConDelta(id, base, delta)
        }
        return resultado
    }

    /** Memoria de un coche lista para el detalle (IO: llamar con remember). */
    fun memoriaUiDe(carId: String): CarMemoryUi? = runCatching {
        val memoria = carMemoryStore.memory(carId) ?: return null
        val formato = java.text.SimpleDateFormat(
            "d MMM, HH:mm",
            if (idioma == VoiceLanguage.EN) {
                java.util.Locale.US
            } else {
                java.util.Locale("es", "ES")
            },
        )
        val historial = memoria.history.reversed()
        CarMemoryUi(
            summary = SymptomCopilot.describeDeltas(
                memoria.adjustments.effectiveDeltas(), idioma,
            ),
            entries = historial.map { entrada ->
                CarMemoryEntryUi(
                    what = entrada.what,
                    whenLabel = formato.format(java.util.Date(entrada.timestampMillis)),
                    why = entrada.why,
                    symptomLabel = entrada.symptom?.let { nombreSintomaEs(it) },
                    feedbackLabel = when (entrada.feedback) {
                        CarFeedback.FUNCIONO -> "funcionó"
                        CarFeedback.NO_FUNCIONO -> "no funcionó"
                        CarFeedback.IGUAL -> "igual"
                        CarFeedback.PEOR -> "peor"
                        null -> null
                    },
                    undone = entrada.undone,
                )
            },
            canUndoLast = historial.any { !it.undone },
            canGiveFeedback = historial.firstOrNull { !it.undone }
                ?.let { it.feedback == null } == true,
        )
    }.getOrElse {
        addLog(t("Memoria de ") + carId + t(" no legible: ") + it.message)
        null
    }

    fun aplicarPlanPerfil(plan: ProfileApplyPlan, onDone: (ApplyResult) -> Unit) {
        val cambios = plan.cambios.mapNotNull { cambio ->
            PROFILE_ID_TO_SAFE[cambio.id]?.let { it to cambio.valorUi }
        }.toMap()
        // Si el plan es de un coche, sus ajustes guardados van encima.
        val profile = assets?.profiles?.firstOrNull { it.id == plan.origenId }
        val target = if (profile == null) {
            cambios
        } else {
            val b = profile.base
            val valoresBase = buildMap {
                put("steeringAngleDegreesTotal", b.steeringAngleDegreesTotal)
                put("gameSteeringAngleDegreesTotal", b.gameSteeringAngleDegreesTotal)
                put("gameFfbPercent", b.ffbPercent)
                put("maximumTorquePercent", b.maximumTorquePercent)
                put("naturalInertia", b.naturalInertia)
                put("damperPercent", b.damperPercent)
                put("frictionPercent", b.frictionPercent)
                b.equalizer.forEachIndexed { i, v -> put("eqBand${i + 1}", v) }
                b.maxSteeringSpeed?.let { put("maxSteeringSpeed", it) }
            }
            targetConMemoria(cambios, valoresBase, profile.id)
        }
        ejecutarAplicacion(target, plan.tituloEs, preConfirmed = true) { result ->
            if (profile != null &&
                (result is ApplyResult.Applied || result is ApplyResult.AlreadyApplied)
            ) {
                marcarCocheActivo(
                    profile.id,
                    "${profile.carName} · ${profile.game.displayNameEs}",
                )
            }
            onDone(result)
        }
    }

    // --- Voz que aplica (VoiceApplyPlan -> SafeApply) ---
    fun contextoVoz(): VoiceApplyContext {
        // pantalla (crudo, ángulo total) -> UI por id SafeApply y por id voz
        val porSafe = mutableMapOf<String, Int>()
        fun put(screenId: String, safeId: String, divisor: Int) {
            readValues[screenId]?.let { porSafe[safeId] = it / divisor }
        }
        put("angle", "steeringAngleDegreesTotal", 1)
        put("game_angle", "gameSteeringAngleDegreesTotal", 1)
        put("ffb", "gameFfbPercent", 10)
        put("torque", "maximumTorquePercent", 1)
        put("inertia_cmd4", "naturalInertia", 10)
        put("inertia", "steeringWheelInertia", 1)
        put("damper", "damperPercent", 10)
        put("friction", "frictionPercent", 10)
        put("max_speed", "maxSteeringSpeed", 10)
        put("eq1", "eqBand1", 1); put("eq2", "eqBand2", 1)
        put("eq3", "eqBand3", 1); put("eq4", "eqBand4", 1)
        put("eq5", "eqBand5", 1); put("eq6", "eqBand6", 1)
        invertFfb?.let { porSafe["ffbReversed"] = if (it) 1 else 0 }
        handProtection?.let { porSafe["safeDriving"] = if (it) 1 else 0 }
        val porVoz = VoiceApplyPlan.ID_SAFE_APPLY_POR_ID_VOZ.entries
            .mapNotNull { (voz, safe) -> porSafe[safe]?.let { voz to it } }
            .toMap()
        return VoiceApplyContext(
            valoresActualesUiPorIdVoz = porVoz,
            valoresActualesUiPorIdSafeApply = porSafe,
            ffbActualUi = porSafe["gameFfbPercent"],
            conectadoBle = bleState == BleManager.State.READY,
            hayDeshacer = canUndoApply,
            offsetDurezaActualPuntos = (activeCarId ?: cocheSeleccionadoId)
                ?.let { hardnessOffsets[it] },
        )
    }

    fun perfilVozDe(entry: CarVoiceEntry): VoiceCarProfileTarget? {
        val profile = assets?.profiles?.firstOrNull {
            it.id == entry.id.replaceFirst("-", ":")
        } ?: return null
        val b = profile.base
        return VoiceCarProfileTarget(
            perfilId = profile.id,
            nombreEs = profile.carName,
            juego = entry.game,
            valoresUiPorIdSafeApply = buildMap {
                put("steeringAngleDegreesTotal", b.steeringAngleDegreesTotal)
                put("gameSteeringAngleDegreesTotal", b.gameSteeringAngleDegreesTotal)
                put("gameFfbPercent", b.ffbPercent)
                put("maximumTorquePercent", b.maximumTorquePercent)
                put("naturalInertia", b.naturalInertia)
                put("damperPercent", b.damperPercent)
                put("frictionPercent", b.frictionPercent)
                b.equalizer.forEachIndexed { i, v -> put("eqBand${i + 1}", v) }
                b.maxSteeringSpeed?.let { put("maxSteeringSpeed", it) }
            },
            excluidosInformativos = listOfNotNull(
                profile.informative.gameForceFeedbackFilter?.let {
                    loc("filtro FFB ") + it + " (solo lectura, no se escribe)"
                },
                profile.informative.roadSensitivity0To10?.let {
                    "sensibilidad de carretera $it (sin comando confirmado)"
                },
                "muelle, protección e invertir no se tocan desde el perfil",
            ),
        )
    }

    /**
     * Si el TTS o un proceso async no avisan, la llamada no se queda
     * muda para siempre: pasado el plazo se vuelve a escuchar.
     */
    fun vigilarLlamada(ms: Long) {
        val token = ++callToken[0]
        scope.launch {
            kotlinx.coroutines.delay(ms)
            if (token != callToken[0] || !callState.enLlamada) {
                return@launch
            }
            if (callState.phase == CallPhase.ESCUCHANDO &&
                speechControllerRef?.isListening() == true
            ) {
                return@launch
            }
            if (speechControllerRef?.isSpeaking() == true ||
                confirmRequest != null
            ) {
                // Aún hablando o esperando confirmación en pantalla:
                // rearmar en vez de perder la reanudación (B10).
                vigilarLlamada(5_000)
                return@launch
            }
            // Reabrir el micrófono siempre, también tras el error
            // «sin volante»: la llamada sigue conversando.
            callState = callState.copy(phase = CallPhase.ESCUCHANDO)
            speechControllerRef?.startListening(activity)
        }
    }

    /** Habla si el ajuste está activado; en llamada siempre por voz. */
    fun hablar(textoOriginal: String) {
        val texto = loc(textoOriginal)
        if (texto.isBlank()) return
        if (callState.enLlamada) {
            // Siempre HABLANDO al decir algo en llamada, venga de la
            // fase que venga: si no, el fin del TTS no reabría el
            // micro y había que tocar el botón (bug v0.9).
            callState = callState.copy(phase = CallPhase.HABLANDO)
            speechControllerRef?.cancelListening()
            speechControllerRef?.speak(texto, forzar = true)
            // Watchdog por si onSpeechFinished no llega: plazo según
            // la longitud de la frase, con margen.
            vigilarLlamada(
                (4_000L + texto.length * 90L).coerceIn(6_000L, 30_000L),
            )
        } else if (respuestasHabladas) {
            speechControllerRef?.speak(texto)
        }
    }

    fun registrarTurno(esUsuario: Boolean, texto: String) {
        if (texto.isBlank()) return
        callTurns = (callTurns + CallTurn(esUsuario, texto)).takeLast(30)
    }

    fun limpiarPendientesVoz() {
        speechControllerRef?.clearExpectation()
        pendingCarOptions = emptyList()
        pendingParamOptions = emptyList()
        pendingParamActions = emptyList()
        pendingConfirmationText = null
        pendingSymptom = null
        pendingVoiceConfirmation = null
    }

    /** Aplica un evento a la máquina de llamada y ejecuta su acción. */
    fun eventoLlamada(event: CallEvent) {
        val (nuevo, accion) = CopilotCallMachine.reduce(callState, event)
        callState = nuevo
        when (accion) {
            CallAction.Saludar -> {
                speechControllerRef?.modoLlamada = true
                val saludo = "Hola, Alberto. Soy tu copiloto. Te escucho: " +
                    "dime qué coche ponemos o qué notas en pista. " +
                    "Di «cuelga» cuando quieras terminar."
                registrarTurno(false, loc(saludo))
                hablar(saludo)
                vigilarLlamada(12_000)
            }
            CallAction.Escuchar -> speechControllerRef?.startListening(activity)
            CallAction.PausarEscucha -> speechControllerRef?.cancelListening()
            CallAction.Procesar -> vigilarLlamada(20_000)
            CallAction.DespedirseYColgar -> {
                callToken[0]++
                limpiarPendientesVoz()
                speechControllerRef?.cancelListening()
                speechControllerRef?.modoLlamada = false
                val despedida = "Vale, cuelgo. Buena tanda, Alberto."
                registrarTurno(false, loc(despedida))
                speechControllerRef?.speak(despedida, forzar = true)
                modeloVoz = voiceModelBase().copy(
                    state = VoiceUiState.Done,
                    message = "Llamada terminada.",
                )
            }
            CallAction.ColgarSinHablar -> {
                callToken[0]++
                limpiarPendientesVoz()
                speechControllerRef?.cancelListening()
                speechControllerRef?.modoLlamada = false
            }
            is CallAction.ReintentarEn -> {
                val token = ++callToken[0]
                scope.launch {
                    kotlinx.coroutines.delay(accion.ms)
                    if (token == callToken[0] &&
                        callState.phase == CallPhase.REINTENTANDO
                    ) {
                        eventoLlamada(CallEvent.RespuestaTerminada)
                    }
                }
            }
            CallAction.Nada -> Unit
        }
    }

    fun iniciarLlamada() {
        if (callState.enLlamada) return
        callTurns = emptyList()
        eventoLlamada(CallEvent.Iniciar)
    }

    fun colgarLlamada() {
        eventoLlamada(CallEvent.Colgar)
    }

    /**
     * Muestra el resultado en pantalla y, si toca, lo dice con una frase
     * de copiloto ([hablado], por defecto el mismo texto visible).
     */
    fun mostrarVoz(
        texto: String,
        mensaje: String,
        estado: VoiceUiState = VoiceUiState.Done,
        hablado: String = mensaje,
    ) {
        val habladoLoc = loc(hablado)
        modeloVoz = voiceModelBase().copy(
            state = estado,
            transcript = texto,
            message = mensaje,
        )
        if (callState.enLlamada) {
            if (habladoLoc.isNotBlank()) {
                registrarTurno(false, habladoLoc)
                eventoLlamada(CallEvent.Respondiendo)
                hablar(habladoLoc)
                vigilarLlamada(15_000)
            } else {
                // Proceso async en marcha (aplicar/verificar): seguir
                // pensando sin abrir el micro hasta la respuesta final.
                callState = callState.copy(phase = CallPhase.PENSANDO)
                vigilarLlamada(25_000)
            }
        } else {
            hablar(habladoLoc)
        }
    }

    // --- Copiloto por síntomas (B7-7) ---

    /**
     * Aplica los deltas de un consejo sobre valores recién leídos del R3,
     * solo vía SafeApply. Guarda en la memoria del coche activo solo tras
     * aplicado/verificado; sin coche activo se aplica genérico y no se
     * guarda en ningún coche (se dice claramente).
     */
    fun aplicarConsejoSintoma(consejo: SymptomAdvice, texto: String) {
        if (bleState != BleManager.State.READY) {
            mostrarVoz(
                texto,
                consejo.diagnosis + "\n" + consejo.gameSetupHint +
                    "\nSin conexión con tu R3 no aplico el ajuste de la base " +
                    "(${SymptomCopilot.describeDeltas(consejo.baseDeltas, idioma)}). " +
                    "Conéctalo y repítemelo.",
                hablado = CopilotPhrases.disconnected(siguienteVariante(), idioma),
            )
            return
        }
        mostrarVoz(
            texto,
            consejo.diagnosis + "\n" + consejo.gameSetupHint +
                "\nLeo tu ajuste actual y aplico: " +
                SymptomCopilot.describeDeltas(consejo.baseDeltas, idioma) + ".",
            estado = VoiceUiState.Processing,
            hablado = consejo.spokenSummary,
        )
        scope.launch {
            // Valores leídos ahora, no la última lectura guardada.
            val actuales = mutableMapOf<String, Int>()
            for (id in consejo.baseDeltas.keys) {
                val valor = transport.read(id)
                if (valor == null) {
                    mostrarVoz(
                        texto,
                        "No he podido leer tu ajuste actual de " +
                            "${(if (idioma == VoiceLanguage.EN) SymptomCopilot.DELTA_LABELS_EN else SymptomCopilot.DELTA_LABELS_ES)[id] ?: id}; " +
                            "no he cambiado nada.",
                    )
                    return@launch
                }
                actuales[id] = valor
            }
            val destino = consejo.baseDeltas.mapValues { (id, delta) ->
                valorConDelta(id, actuales.getValue(id), delta)
            }
            val deltasReales = destino.mapValues { (id, valor) ->
                valor - actuales.getValue(id)
            }.filterValues { it != 0 }
            if (deltasReales.isEmpty()) {
                mostrarVoz(
                    texto,
                    "Ya estás en el límite seguro de ese ajuste " +
                        "(${SymptomCopilot.describeDeltas(consejo.baseDeltas, idioma)} " +
                        "no cabe); no he cambiado nada. " + consejo.gameSetupHint,
                )
                return@launch
            }
            val carId = activeCarId
            ejecutarAplicacion(
                destino,
                "Copiloto: ${nombreSintomaEs(consejo.symptom.name)}",
                // La confirmación de síntomas ya se pidió si tocaba; los
                // deltas pequeños no confirmados van directos y SafeApply
                // sigue pudiendo pedir la suya si el riesgo lo exige.
                preConfirmed = consejo.needsConfirmation,
            ) { result ->
                when (result) {
                    is ApplyResult.Applied, is ApplyResult.AlreadyApplied -> {
                        val guardado = if (carId != null) {
                            runCatching {
                                carMemoryStore.recordAdvice(
                                    carId = carId,
                                    symptom = consejo.symptom.name,
                                    what = SymptomCopilot.describeDeltas(deltasReales, idioma),
                                    why = "Consejo del copiloto: " +
                                        nombreSintomaEs(consejo.symptom.name)
                                            .lowercase(),
                                    baseDeltas = deltasReales,
                                )
                            }.isSuccess
                        } else {
                            false
                        }
                        carMemoryVersion++
                        val donde = when {
                            carId != null && guardado ->
                                "Guardado para ${activeCarLabel ?: "tu coche"}: " +
                                    "dime «funcionó», «igual» o «no funcionó» " +
                                    "tras probarlo."
                            carId != null ->
                                "Aplicado, pero no he podido guardarlo en la " +
                                    "memoria del coche."
                            else ->
                                "Sin coche activo lo he aplicado como ajuste " +
                                    "genérico y no lo guardo en ningún coche. " +
                                    "Aplica un perfil y la próxima vez lo recuerdo."
                        }
                        mostrarVoz(
                            texto,
                            "Aplicado y verificado: " +
                                SymptomCopilot.describeDeltas(deltasReales, idioma) +
                                ".\n" + consejo.gameSetupHint + "\n" + donde,
                            hablado = "Hecho: " +
                                SymptomCopilot.describeDeltas(deltasReales, idioma) +
                                ". Pruébalo y dime si funcionó.",
                        )
                    }
                    else -> mostrarVoz(
                        texto,
                        mensajeResultado(result) +
                            " No guardo nada en la memoria del coche.",
                    )
                }
            }
        }
    }

    /**
     * Entrada de un síntoma reconocido (B10: habla natural con ruido,
     * plan de un cambio cada vez y vetos de memoria). Si en la misma
     * frase venía feedback de la prueba anterior, se guarda primero.
     */
    fun manejarSintoma(
        consejo: SymptomAdvice,
        texto: String,
        feedbackPrevio: SymptomFeedback? = null,
    ) {
        if (feedbackPrevio != null && activeCarId != null) {
            runCatching {
                carMemoryStore.setFeedbackOnLast(
                    activeCarId!!, CarFeedback.valueOf(feedbackPrevio.name),
                )
            }
            carMemoryVersion++
        }
        if (consejo.baseDeltas.isEmpty()) {
            // Todo lo prudente ya se probó y falló en este coche:
            // no repetir, explicar y dejar la parte del juego.
            mostrarVoz(
                texto,
                consejo.diagnosis + "\n" + consejo.gameSetupHint,
                hablado = consejo.spokenSummary,
            )
            return
        }
        val propuesta = SymptomCopilot.describeDeltas(consejo.baseDeltas, idioma)
        val pantalla = consejo.diagnosis + "\n" + consejo.gameSetupHint +
            "\nPrueba 1 (un solo cambio): $propuesta."
        if (consejo.needsConfirmation) {
            pendingSymptom = consejo
            pendingConfirmationText = consejo.spokenSummary
            speechControllerRef?.setExpectation(
                SpeechController.Expectation.Confirmacion,
            )
            mostrarVoz(
                texto,
                pantalla + "\n¿Lo aplico? Di «sí» o «aplícalo», o «no» " +
                    "para dejarlo como está.",
                estado = VoiceUiState.NeedsConfirmation,
                hablado = consejo.spokenSummary,
            )
        } else {
            // Delta pequeño y sin fuerza: se aplica ya, verificando.
            aplicarConsejoSintoma(consejo, texto)
        }
    }

    /** «Funcionó / igual / no funcionó / peor»: feedback del coche activo. */
    fun manejarFeedback(feedback: SymptomFeedback, texto: String) {
        val carId = activeCarId
        if (carId == null) {
            mostrarVoz(
                texto,
                "Apuntado, pero sin coche activo no tengo dónde guardarlo. " +
                    "Aplica el perfil de tu coche y lo recuerdo la próxima vez.",
            )
            return
        }
        val guardado = runCatching {
            carMemoryStore.setFeedbackOnLast(
                carId, CarFeedback.valueOf(feedback.name),
            )
        }.getOrDefault(false)
        carMemoryVersion++
        if (!guardado) {
            mostrarVoz(
                texto,
                "No había ningún ajuste guardado para " +
                    "${activeCarLabel ?: "tu coche"} al que ponerle esa respuesta.",
            )
            return
        }
        when (feedback) {
            SymptomFeedback.FUNCIONO -> mostrarVoz(
                texto,
                "Perfecto, lo dejo guardado para " +
                    "${activeCarLabel ?: "tu coche"}. La próxima vez que " +
                    "pase esto, sé qué te funciona.",
            )
            SymptomFeedback.IGUAL -> mostrarVoz(
                texto,
                "Apuntado: igual que antes. No repetiré ese ajuste para " +
                    "este síntoma en este coche; la próxima vez pruebo otra cosa.",
            )
            SymptomFeedback.NO_FUNCIONO, SymptomFeedback.PEOR -> {
                // No repetirlo nunca y ofrecer deshacerlo ahora (B10).
                pendingUndoFeedback = true
                pendingConfirmationText =
                    "¿Deshago ese ajuste y lo dejo como estaba?"
                speechControllerRef?.setExpectation(
                    SpeechController.Expectation.Confirmacion,
                )
                mostrarVoz(
                    texto,
                    (if (feedback == SymptomFeedback.PEOR) {
                        "Vale, fue a peor: queda vetado para este coche, " +
                            "no lo repito."
                    } else {
                        "Vale, no funcionó: queda vetado para este coche, " +
                            "no lo repito."
                    }) + "\n¿Deshago ese ajuste y lo dejo como estaba? " +
                        "Di «sí» o «no».",
                    estado = VoiceUiState.NeedsConfirmation,
                    hablado = "Apuntado, no lo repito. " +
                        "¿Deshago ese ajuste y lo dejo como estaba?",
                )
            }
        }
    }

    /**
     * Deshace en el R3 unos deltas ya aplicados (inverso sobre lectura
     * fresca) y solo entonces toca la memoria. Sin conexión, la memoria
     * se actualiza y se dice que el R3 sigue como estaba.
     */
    fun deshacerDeltasMemoria(
        carId: String,
        deltas: Map<String, Int>,
        titulo: String,
        alTerminarMemoria: () -> Boolean,
        mensajeOk: String,
    ) {
        if (bleState != BleManager.State.READY || deltas.isEmpty()) {
            val hecho = alTerminarMemoria()
            carMemoryVersion++
            carApplyResult = if (hecho) {
                mensajeOk + " Tu R3 no está conectado: sigue como estaba " +
                    "y el cambio se verá al reaplicar el perfil."
            } else {
                "No había nada que deshacer en la memoria de este coche."
            }
            return
        }
        scope.launch {
            val destino = mutableMapOf<String, Int>()
            for ((id, delta) in deltas) {
                val actual = transport.read(id)
                if (actual == null) {
                    carApplyResult = "No he podido leer tu ajuste actual; " +
                        "no he cambiado nada ni en el R3 ni en la memoria."
                    return@launch
                }
                destino[id] = valorConDelta(id, actual, -delta)
            }
            ejecutarAplicacion(destino, titulo, preConfirmed = true) { result ->
                if (result is ApplyResult.Applied ||
                    result is ApplyResult.AlreadyApplied
                ) {
                    alTerminarMemoria()
                    carMemoryVersion++
                    carApplyResult = mensajeOk + " " + mensajeResultado(result)
                } else {
                    carApplyResult = mensajeResultado(result) +
                        " La memoria del coche no se ha tocado."
                }
            }
        }
    }

    /** Deshace el último ajuste de memoria del coche activo (B10). */
    fun deshacerUltimoAjusteVoz(texto: String) {
        val carId = activeCarId
        val ultima = carId?.let {
            runCatching { carMemoryStore.history(it) }.getOrNull()
                ?.lastOrNull { e -> !e.undone }
        }
        if (carId == null || ultima == null) {
            mostrarVoz(texto, "No había ningún ajuste que deshacer.")
            return
        }
        val deltas = ultima.appliedDeltas +
            if (ultima.appliedFfbOffsetDelta != 0) {
                mapOf("gameFfbPercent" to ultima.appliedFfbOffsetDelta)
            } else {
                emptyMap()
            }
        deshacerDeltasMemoria(
            carId = carId,
            deltas = deltas,
            titulo = "Deshacer ajuste: " + ultima.what,
            alTerminarMemoria = {
                runCatching { carMemoryStore.undoLast(carId) != null }
                    .getOrDefault(false)
            },
            mensajeOk = "Último ajuste deshecho (${ultima.what}).",
        )
        mostrarVoz(
            texto,
            "Deshago ${ultima.what} y lo dejo como estaba. " +
                "Ese ajuste queda vetado para este coche.",
            hablado = "Hecho, deshecho y vetado. No lo repito.",
        )
    }

    fun manejarIntencionVoz(intent: VoiceApplyIntent, texto: String) {
        when (intent) {
            is VoiceApplyIntent.PendienteConfirmacion -> {
                pendingVoiceConfirmation = intent
                pendingConfirmationText = intent.pregunta
                speechControllerRef?.setExpectation(
                    SpeechController.Expectation.Confirmacion,
                )
                mostrarVoz(texto, intent.pregunta, VoiceUiState.NeedsConfirmation)
            }
            is VoiceApplyIntent.PreguntarParametros -> {
                pendingParamOptions = intent.opciones
                pendingParamActions = intent.accionesValidasPendientes
                speechControllerRef?.setExpectation(
                    SpeechController.Expectation.OpcionesParametro(intent.opciones),
                )
                modeloVoz = voiceModelBase().copy(
                    state = VoiceUiState.NeedsDisambiguation,
                    transcript = texto,
                    message = intent.pregunta,
                    options = intent.opciones.mapIndexed { i, op ->
                        VoiceOptionUi("$i", op.etiqueta)
                    },
                )
                hablar(intent.pregunta)
            }
            is VoiceApplyIntent.PreguntarCoches -> {
                pendingCarOptions = intent.opciones
                speechControllerRef?.setExpectation(
                    SpeechController.Expectation.Coches(intent.opciones),
                )
                modeloVoz = voiceModelBase().copy(
                    state = VoiceUiState.NeedsDisambiguation,
                    transcript = texto,
                    message = intent.pregunta,
                    options = intent.opciones.map {
                        VoiceOptionUi(
                            it.id,
                            it.spokenConfirmationEs,
                            if (it.game == CarGame.ACC) "Competizione" else "Assetto Corsa",
                        )
                    },
                )
                hablar(
                    CopilotPhrases.askWhichCar(
                        intent.opciones.map { it.spokenConfirmationEs },
                        siguienteVariante(), idioma,
                    ),
                )
            }
            is VoiceApplyIntent.NecesitaLecturaPrevia -> {
                mostrarVoz(texto, "Leo tu ajuste actual antes de cambiarlo…")
                scope.launch {
                    leerValoresBase()
                    // Espera breve a que la lectura actualice el estado.
                    kotlinx.coroutines.delay(600)
                    if (intent.accionesPendientes.isNotEmpty()) {
                        val replan = VoiceApplyPlan.planParametros(
                            ParameterVoiceResult.ListoParaAplicar(
                                intent.accionesPendientes, "",
                            ),
                            null,
                            contextoVoz(),
                        )
                        manejarIntencionVoz(replan, texto)
                    } else {
                        mostrarVoz(
                            texto,
                            "Ya leí tu ajuste actual. Repíteme el cambio, por favor.",
                        )
                    }
                }
            }
            is VoiceApplyIntent.AplicarParametros -> {
                if (!intent.esAplicable) {
                    mostrarVoz(texto, intent.mensaje)
                } else {
                    mostrarVoz(texto, intent.mensaje, hablado = "")
                    ejecutarAplicacion(
                        intent.targetSafeApply, "Voz: parámetros",
                        preConfirmed = false,
                        // B6-1: explícito solo si la frase pide únicamente
                        // invertir/protección (ya confirmó con «sí» en
                        // VoiceApplyPlan; SafeApply vuelve a confirmar).
                        origin = if (intent.cambios.isNotEmpty() &&
                            intent.cambios.all {
                                it.idSafeApply in setOf("ffbReversed", "safeDriving")
                            }
                        ) {
                            ApplyOrigin.EXPLICIT_CONFIRMED
                        } else {
                            ApplyOrigin.GENERIC
                        },
                    ) { result ->
                        val unico = intent.cambios.singleOrNull()
                        mostrarVoz(
                            texto,
                            mensajeResultado(result),
                            hablado = if (unico != null &&
                                (result is ApplyResult.Applied ||
                                    result is ApplyResult.AlreadyApplied)
                            ) {
                                CopilotPhrases.appliedParam(
                                    unico.nombreCanonico,
                                    unico.valorTexto
                                        ?: unico.valorUi?.let { "$it" }
                                        ?: "como pediste",
                                    siguienteVariante(), idioma,
                                )
                            } else {
                                mensajeResultado(result)
                            },
                        )
                    }
                }
            }
            is VoiceApplyIntent.AplicarPerfilCoche -> {
                juegoContexto = intent.entry.game
                cocheSeleccionadoId = intent.perfil.perfilId
                if (!intent.esAplicable) {
                    mostrarVoz(texto, intent.mensaje)
                } else {
                    val memoria = ajustesMemoria(intent.perfil.perfilId)
                    mostrarVoz(
                        texto,
                        intent.mensaje + if (memoria.isNotEmpty()) {
                            " Incluye tus ajustes guardados: " +
                                SymptomCopilot.describeDeltas(memoria, idioma) + "."
                        } else {
                            ""
                        },
                        hablado = "",
                    )
                    ejecutarAplicacion(
                        targetConMemoria(
                            intent.targetSafeApply,
                            intent.perfil.valoresUiPorIdSafeApply,
                            intent.perfil.perfilId,
                        ),
                        "Perfil ${intent.perfil.nombreEs}",
                        preConfirmed = false,
                    ) { result ->
                        carApplyResult = mensajeResultado(result)
                        val ok = result is ApplyResult.Applied ||
                            result is ApplyResult.AlreadyApplied
                        if (ok) {
                            marcarCocheActivo(
                                intent.perfil.perfilId,
                                intent.perfil.nombreEs + " · " +
                                    if (intent.entry.game == CarGame.ACC) {
                                        "Assetto Corsa Competizione"
                                    } else {
                                        "Assetto Corsa"
                                    },
                            )
                        }
                        mostrarVoz(
                            texto,
                            mensajeResultado(result) +
                                " Revisa la guía de ajustes en el juego en Coches.",
                            hablado = if (ok) {
                                CopilotPhrases.appliedCar(
                                    intent.perfil.nombreEs,
                                    if (intent.entry.game == CarGame.ACC) {
                                        "Competizione"
                                    } else {
                                        "Assetto Corsa"
                                    },
                                    siguienteVariante(), idioma,
                                )
                            } else {
                                mensajeResultado(result)
                            },
                        )
                    }
                }
            }
            is VoiceApplyIntent.AjustarDureza -> {
                if (!intent.esAplicable) {
                    mostrarVoz(texto, intent.mensaje)
                } else {
                    mostrarVoz(texto, intent.mensaje, hablado = "")
                    ejecutarAplicacion(
                        intent.targetSafeApply, "Voz: dureza",
                        preConfirmed = false,
                    ) { result ->
                        if (result is ApplyResult.Applied ||
                            result is ApplyResult.AlreadyApplied
                        ) {
                            val profileId = activeCarId ?: cocheSeleccionadoId
                            val offset = intent.offsetNuevoPuntos
                            if (profileId != null && offset != null) {
                                hardnessOffsets = hardnessOffsets + (profileId to offset)
                                scope.launch(Dispatchers.IO) {
                                    val profile = assets?.profiles
                                        ?.firstOrNull { it.id == profileId }
                                    if (profile != null) {
                                        presetStore.setGainOffset(
                                            PresetPersonalScope.CAR, profileId, offset,
                                        )
                                    }
                                }
                            }
                        }
                        val ok = result is ApplyResult.Applied ||
                            result is ApplyResult.AlreadyApplied
                        mostrarVoz(
                            texto,
                            mensajeResultado(result),
                            hablado = if (ok) {
                                if (intent.deltaPuntos >= 0) {
                                    CopilotPhrases.harder(
                                        intent.ffbObjetivoUi, siguienteVariante(), idioma,
                                    )
                                } else {
                                    CopilotPhrases.softer(
                                        intent.ffbObjetivoUi, siguienteVariante(), idioma,
                                    )
                                }
                            } else {
                                mensajeResultado(result)
                            },
                        )
                    }
                }
            }
            is VoiceApplyIntent.Deshacer -> {
                if (!intent.esAplicable) {
                    mostrarVoz(texto, intent.mensaje)
                } else {
                    deshacerUltimo(preConfirmed = false) { result ->
                        mostrarVoz(
                            texto,
                            mensajeResultado(result),
                            hablado = if (result is ApplyResult.Applied ||
                                result is ApplyResult.AlreadyApplied
                            ) {
                                CopilotPhrases.undone(siguienteVariante(), idioma)
                            } else {
                                mensajeResultado(result)
                            },
                        )
                    }
                }
            }
            is VoiceApplyIntent.Consultar -> {
                scope.launch {
                    val leidos = intent.idsSafeApply.map { id ->
                        id to transport.read(id)
                    }
                    val partes = leidos.map { (id, valor) ->
                        "$id: ${valor?.toString() ?: "sin respuesta"}"
                    }
                    val resumen = leidos.map { (id, valor) ->
                        ((if (idioma == VoiceLanguage.EN) SymptomCopilot.DELTA_LABELS_EN else SymptomCopilot.DELTA_LABELS_ES)[id] ?: id) +
                            " " + (valor?.toString() ?: "sin respuesta")
                    }
                    mostrarVoz(
                        texto,
                        if (partes.isEmpty()) intent.mensaje
                        else "Leído de tu R3: " + partes.joinToString(", ") + ".",
                        hablado = if (resumen.isEmpty()) {
                            intent.mensaje
                        } else {
                            CopilotPhrases.currentSetup(
                                resumen.joinToString(", "),
                                siguienteVariante(), idioma,
                            )
                        },
                    )
                }
            }
            is VoiceApplyIntent.NoEntendido -> mostrarVoz(
                texto,
                intent.mensaje,
                estado = VoiceUiState.NotUnderstood,
                hablado = CopilotPhrases.notUnderstood(siguienteVariante(), idioma),
            )
            is VoiceApplyIntent.PendienteSinConexion -> {
                // Sin volante no se corta la conversación: el comando
                // queda pendiente y al reconectar se ofrece aplicarlo.
                pendienteSinBle = intent.intencionPendiente
                mostrarVoz(
                    texto,
                    intent.mensaje +
                        "\nLo dejo pendiente: cuando conectes el volante " +
                        "te lo ofrezco. Seguimos hablando, te escucho.",
                    hablado = CopilotPhrases.disconnected(siguienteVariante(), idioma) +
                        " Lo dejo pendiente y seguimos hablando.",
                )
            }
            else -> mostrarVoz(texto, intent.mensaje)
        }
    }

    fun prepararCoche(entry: CarVoiceEntry, texto: String) {
        juegoContexto = entry.game
        val profileId = entry.id.replaceFirst("-", ":")
        cocheSeleccionadoId = profileId
        pendingCarOptions = emptyList()
        modeloVoz = voiceModelBase().copy(
            state = VoiceUiState.Done,
            transcript = texto,
            interpretation = entry.spokenConfirmationEs,
            message = "Perfil preparado en Coches. Di «aplica el perfil» o " +
                "pulsa «Aplicar perfil al R3» para escribirlo con verificación.",
        )
    }

    val speechController = remember {
        SpeechController(
            context = context,
            config = SpeechController.SpeechConfig(
                hablarRespuestas = settings.spokenResponses,
            ),
            parseContextProvider = {
                VoiceParseContext(
                    valoresActuales = readValues.mapValues { it.value.toDouble() },
                    conectadoBle = bleState == BleManager.State.READY,
                )
            },
            carCatalogProvider = { assets?.voiceEntries ?: emptyList() },
            gameContextProvider = { juegoContexto },
            languageProvider = { idioma },
            symptomHistoryProvider = {
                val carId = activeCarId
                if (carId == null) {
                    emptyList()
                } else {
                    runCatching { carMemoryStore.history(carId) }
                        .getOrDefault(emptyList())
                        .map { entrada ->
                            PastTrial(
                                symptom = entrada.symptom,
                                deltas = entrada.appliedDeltas +
                                    if (entrada.appliedFfbOffsetDelta != 0) {
                                        mapOf(
                                            "gameFfbPercent" to
                                                entrada.appliedFfbOffsetDelta,
                                        )
                                    } else {
                                        emptyMap()
                                    },
                                feedback = entrada.feedback?.let {
                                    SymptomFeedback.valueOf(it.name)
                                },
                                undone = entrada.undone,
                            )
                        }
                }
            },
            listener = object : SpeechController.Listener {
                override fun onStateChanged(state: SpeechController.State) {
                    scope.launch(Dispatchers.Main) {
                        modeloVoz = when (state) {
                            SpeechController.State.ESCUCHANDO ->
                                modeloVoz.copy(state = VoiceUiState.Listening, message = null)
                            SpeechController.State.PROCESANDO ->
                                modeloVoz.copy(state = VoiceUiState.Processing)
                            SpeechController.State.ESPERANDO_PERMISO ->
                                modeloVoz.copy(
                                    state = VoiceUiState.Idle,
                                    message = "Permite el micrófono para usar la voz. " +
                                        "Solo se usa cuando tocas «Hablar».",
                                )
                            else -> modeloVoz
                        }
                    }
                }

                override fun onPartialResult(texto: String) {
                    scope.launch(Dispatchers.Main) {
                        modeloVoz = modeloVoz.copy(
                            state = VoiceUiState.Listening,
                            transcript = texto,
                        )
                    }
                }

                override fun onFinalResult(outcome: SpeechController.SpeechOutcome) {
                    scope.launch(Dispatchers.Main) {
                        if (callState.enLlamada) {
                            registrarTurno(true, outcome.textoEscuchado)
                            if (CopilotCallMachine.esFraseDeColgar(
                                    outcome.textoEscuchado, idioma
                                )
                            ) {
                                eventoLlamada(
                                    CallEvent.Oido(outcome.textoEscuchado)
                                )
                                return@launch
                            }
                            eventoLlamada(CallEvent.Oido(outcome.textoEscuchado))
                        }
                        when (outcome) {
                            is SpeechController.SpeechOutcome.Parametros ->
                                manejarIntencionVoz(
                                    VoiceApplyPlan.planParametros(
                                        outcome.resultado,
                                        outcome.textoEscuchado,
                                        contextoVoz(),
                                    ),
                                    outcome.textoEscuchado,
                                )
                            is SpeechController.SpeechOutcome.Coche -> {
                                val perfil = (outcome.resultado as?
                                    CarVoiceResult.Resolved)?.let { perfilVozDe(it.entry) }
                                manejarIntencionVoz(
                                    VoiceApplyPlan.planCoche(
                                        outcome.resultado, perfil, contextoVoz(),
                                    ),
                                    outcome.textoEscuchado,
                                )
                            }
                            is SpeechController.SpeechOutcome.Sintoma ->
                                manejarSintoma(
                                    outcome.consejo,
                                    outcome.textoEscuchado,
                                    outcome.feedbackPrevio,
                                )
                            is SpeechController.SpeechOutcome.Feedback ->
                                manejarFeedback(outcome.feedback, outcome.textoEscuchado)
                            is SpeechController.SpeechOutcome.Confirmacion -> {
                                val pendiente = pendingVoiceConfirmation
                                val sintomaPendiente = pendingSymptom
                                val deshacerPendiente = pendingUndoFeedback
                                pendingConfirmationText = null
                                if (deshacerPendiente) {
                                    pendingUndoFeedback = false
                                    speechControllerRef?.clearExpectation()
                                    when (outcome.respuesta) {
                                        VoiceConfirmationAnswer.SI ->
                                            deshacerUltimoAjusteVoz(
                                                outcome.textoEscuchado,
                                            )
                                        VoiceConfirmationAnswer.NO,
                                        VoiceConfirmationAnswer.CANCELAR ->
                                            mostrarVoz(
                                                outcome.textoEscuchado,
                                                "Vale, lo dejo como está, " +
                                                    "pero vetado: no lo repito.",
                                            )
                                        VoiceConfirmationAnswer.NO_ENTENDIDO -> {
                                            pendingUndoFeedback = true
                                            speechControllerRef?.setExpectation(
                                                SpeechController.Expectation
                                                    .Confirmacion,
                                            )
                                            mostrarVoz(
                                                outcome.textoEscuchado,
                                                "¿Deshago el ajuste? Di «sí» o «no».",
                                                estado = VoiceUiState
                                                    .NeedsConfirmation,
                                            )
                                        }
                                    }
                                } else if (sintomaPendiente != null) {
                                    when (outcome.respuesta) {
                                        VoiceConfirmationAnswer.SI -> {
                                            pendingSymptom = null
                                            speechControllerRef?.clearExpectation()
                                            aplicarConsejoSintoma(
                                                sintomaPendiente,
                                                outcome.textoEscuchado,
                                            )
                                        }
                                        VoiceConfirmationAnswer.NO,
                                        VoiceConfirmationAnswer.CANCELAR -> {
                                            pendingSymptom = null
                                            speechControllerRef?.clearExpectation()
                                            mostrarVoz(
                                                outcome.textoEscuchado,
                                                "Vale, lo dejo como está. " +
                                                    sintomaPendiente.gameSetupHint,
                                            )
                                        }
                                        VoiceConfirmationAnswer.NO_ENTENDIDO -> {
                                            speechControllerRef?.setExpectation(
                                                SpeechController.Expectation
                                                    .Confirmacion,
                                            )
                                            mostrarVoz(
                                                outcome.textoEscuchado,
                                                "¿Lo aplico? Di «sí» o «no».",
                                                estado = VoiceUiState
                                                    .NeedsConfirmation,
                                                hablado = CopilotPhrases.askConfirm(
                                                    "aplicar el ajuste propuesto",
                                                    siguienteVariante(), idioma,
                                                ),
                                            )
                                        }
                                    }
                                } else if (pendiente == null) {
                                    mostrarVoz(
                                        outcome.textoEscuchado,
                                        "No había nada pendiente de confirmar. " +
                                            "No he cambiado nada.",
                                    )
                                } else {
                                    val intent = VoiceApplyPlan.confirmar(
                                        pendiente, outcome.respuesta, contextoVoz(),
                                    )
                                    if (intent !is
                                        VoiceApplyIntent.PendienteConfirmacion
                                    ) {
                                        pendingVoiceConfirmation = null
                                        speechControllerRef?.clearExpectation()
                                    }
                                    manejarIntencionVoz(intent, outcome.textoEscuchado)
                                }
                            }
                            is SpeechController.SpeechOutcome.OpcionParametro -> {
                                val acciones = pendingParamActions
                                pendingParamOptions = emptyList()
                                pendingParamActions = emptyList()
                                speechControllerRef?.clearExpectation()
                                manejarIntencionVoz(
                                    VoiceApplyPlan.planOpcionParametro(
                                        outcome.opcion,
                                        VoiceParseContext(
                                            conectadoBle =
                                                bleState == BleManager.State.READY,
                                        ),
                                        contextoVoz(),
                                        acciones,
                                    ),
                                    outcome.textoEscuchado,
                                )
                            }
                            is SpeechController.SpeechOutcome.CocheDesambiguado -> {
                                val coche = outcome.coche
                                speechControllerRef?.clearExpectation()
                                if (coche != null) {
                                    pendingCarOptions = emptyList()
                                    manejarIntencionVoz(
                                        VoiceApplyPlan.planCocheResuelto(
                                            coche, perfilVozDe(coche), contextoVoz(),
                                        ),
                                        outcome.textoEscuchado,
                                    )
                                } else {
                                    mostrarVoz(
                                        outcome.textoEscuchado,
                                        "No ha casado ninguna opción. " +
                                            "No he cambiado nada.",
                                        VoiceUiState.NotUnderstood,
                                    )
                                }
                            }
                        }
                    }
                }

                override fun onRmsChanged(nivel: Float) {
                    scope.launch(Dispatchers.Main) { voiceMicLevel = nivel }
                }

                override fun onDiagnosticsChanged(
                    diagnostico: SpeechController.VoiceDiagnostics,
                ) {
                    scope.launch(Dispatchers.Main) {
                        voiceDiagnostics = diagnostico.resumenEs()
                        voiceMicLevel = diagnostico.nivelMicrofono
                    }
                }

                override fun onSpeechFinished() {
                    scope.launch(Dispatchers.Main) {
                        if (!callState.enLlamada) return@launch
                        if (modeloVoz.state == VoiceUiState.Processing ||
                            confirmRequest != null
                        ) {
                            // Proceso async o confirmación en pantalla:
                            // no perder el fin del TTS; el watchdog
                            // reabrirá el micro si no llega respuesta.
                            vigilarLlamada(8_000)
                        } else {
                            eventoLlamada(CallEvent.RespuestaTerminada)
                        }
                    }
                }

                override fun onError(error: SpeechController.SpeechError) {
                    scope.launch(Dispatchers.Main) {
                        if (callState.enLlamada) {
                            if (error.esGrave) {
                                registrarTurno(false, error.mensajeEs)
                                modeloVoz = voiceModelBase().copy(
                                    state = VoiceUiState.Error,
                                    message = error.mensajeEs +
                                        " Llamada terminada; puedes usar " +
                                        "la entrada manual.",
                                )
                                eventoLlamada(
                                    CallEvent.FalloGrave(error.mensajeEs)
                                )
                            } else {
                                // Silencio/no entendido/red: reintentar
                                // sin colgar y sin repetir el error en voz.
                                eventoLlamada(
                                    CallEvent.FalloRecuperable(error.codigo)
                                )
                            }
                        } else {
                            modeloVoz = voiceModelBase().copy(
                                state = VoiceUiState.Error,
                                message = error.mensajeEs,
                            )
                        }
                    }
                }
            },
        ).also {
            speechControllerRef = it
            activity.speechControllerRef = it
        }
    }

    LaunchedEffect(settings.spokenResponses) {
        respuestasHabladas = settings.spokenResponses
        speechController.setHablarRespuestas(settings.spokenResponses)
        voiceDiagnostics = speechController.diagnosticoActual().resumenEs()
    }

    // Fallback RecognizerIntent: dictado del sistema -> mismo pipeline.
    val dictadoSistemaLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val texto = result.data
            ?.getStringArrayListExtra(
                android.speech.RecognizerIntent.EXTRA_RESULTS
            )?.firstOrNull { it.isNotBlank() }
        if (texto != null) {
            speechController.submitText(texto)
        } else {
            modeloVoz = voiceModelBase().copy(
                state = VoiceUiState.Error,
                message = "El dictado del sistema no devolvió texto. " +
                    "Escribe el comando en el campo de abajo.",
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            speechController.destroy()
            bleManager.disconnect()
        }
    }

    // Pantalla encendida solo durante la llamada (B9).
    // Comando oído sin volante: al conectar se retoma (B10), con sus
    // confirmaciones de riesgo otra vez; nada se aplica a ciegas.
    LaunchedEffect(bleState) {
        if (bleState == BleManager.State.READY) {
            val pendiente = pendienteSinBle
            if (pendiente != null) {
                pendienteSinBle = null
                mostrarVoz(
                    loc("al reconectar el volante"),
                    "Ya hay conexión con tu volante. Tenías pendiente: " +
                        pendiente.mensaje,
                    hablado = "Ya hay conexión con tu volante. " +
                        "Retomo lo que me pediste.",
                )
                manejarIntencionVoz(pendiente, loc("al reconectar el volante"))
            }
        }
    }

    DisposableEffect(callState.enLlamada) {
        if (callState.enLlamada) {
            activity.window.addFlags(
                android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }
        onDispose {
            activity.window.clearFlags(
                android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }
    }

    // --- Carga de datos fuera del hilo UI ---
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            try {
                val loaded = AssetDataLoader.load(context)
                val oficiales = context.assets.open("presets-r3.json").use {
                    OfficialPresets.load(it)
                }
                val biblioteca = presetStore.loadLibrary()
                val offsets = loaded.profiles.associate { profile ->
                    profile.id to presetStore.resolveGainOffset(
                        profile.id, profile.classCategory,
                    ).first
                }.filterValues { it != 0 }
                withContext(Dispatchers.Main) {
                    assets = loaded
                    officialPresets = oficiales
                    userPresets = biblioteca
                    hardnessOffsets = offsets
                    addLog(
                        t("Datos cargados: ") + loaded.profiles.size +
                            t(" coches (") + loaded.acCount + " AC + " +
                            loaded.accCount + " ACC), " + oficiales.size +
                            t(" presets oficiales R3."),
                    )
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    dataError = "No se han podido cargar los datos de coches: " +
                        "${e.message}. No se ha cambiado ningún ajuste."
                    addLog("Error de datos: ${e.message}")
                }
            }
        }
    }

    // --- Permisos BLE en contexto ---
    fun permisosBle(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun tienePermisosBle(): Boolean = permisosBle().all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    fun buscarR3() {
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE)
            as? BluetoothManager)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            lastError = "Bluetooth está apagado. Actívalo y vuelve a buscar tu R3."
            try {
                context.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            } catch (e: Exception) {
                addLog("No se pudo pedir activar Bluetooth: ${e.message}")
            }
            return
        }
        lastError = null
        connectingToFound = false
        addLog("Buscando tu R3 por Bluetooth…")
        bleManager.startScan()
    }

    val blePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        if (result.values.all { it }) {
            buscarR3()
        } else {
            lastError = "Permiso de Bluetooth no concedido. La app lo usa solo " +
                "para encontrar y conectar tu R3; no se ha cambiado ningún ajuste."
        }
    }

    val conectar: () -> Unit = {
        if (tienePermisosBle()) buscarR3() else blePermissionLauncher.launch(permisosBle())
    }

    // --- Lecturas reales (solo lectura) ---
    fun leerAngulo() {
        if (bleState != BleManager.State.READY || readingAngle) return
        readingAngle = true
        scope.launch {
            val valor = transport.read("steeringAngleDegreesTotal")
            readingAngle = false
            if (valor != null) {
                // Cable por lado confirmado (450 = 900°): valor ya en total.
                angleLabel = "$valor° totales (crudo ${valor / 2} por lado, " +
                    "confirmado contra los 900° oficiales)."
                lastReadLabel = "ángulo leído ($valor° totales)"
                readValues = readValues + ("angle" to valor)
                addLog(t("RX ángulo = ") + valor + t("° totales (crudo ") + (valor / 2) + t(" por lado)"))
                persistLastRead()
            } else {
                lastError = "El R3 no ha respondido a la lectura de ángulo. " +
                    "No se ha cambiado ningún ajuste."
                addLog("Lectura de ángulo sin respuesta.")
            }
        }
    }

    /**
     * Prueba de escritura segura FFB: solo desde Diagnóstico y tras la
     * confirmación explícita de su diálogo. El transporte abre el
     * permiso acotado y lo cierra al terminar; nada más puede escribir.
     */
    fun pruebaEscrituraFfb() {
        if (bleState != BleManager.State.READY || runningFfbTest || readingAngle) return
        runningFfbTest = true
        ffbTestResult = null
        scope.launch {
            val resultado = transport.runFfbWriteTest(confirmedByUser = true)
            runningFfbTest = false
            ffbTestResult = resultado.messageEs
            resultado.originalRaw?.let { original ->
                // Tras la prueba el FFB debe ser el original; se refleja
                // como última lectura solo si quedó restaurado.
                if (resultado.outcome.name.endsWith("RESTORED") &&
                    !resultado.outcome.name.contains("NOT")
                ) {
                    readValues = readValues + ("ffb" to original)
                    lastReadLabel = "FFB restaurado ($original crudo)"
                    persistLastRead()
                }
            }
            addLog("Resultado prueba FFB: ${resultado.messageEs}")
        }
    }

    // --- Sesión para Inicio/Base ---
    val sesion = HomeBaseSessionState(
        connection = when (bleState) {
            BleManager.State.IDLE -> HomeBaseConnectionState.Disconnected
            BleManager.State.SCANNING -> HomeBaseConnectionState.Searching
            BleManager.State.CONNECTING, BleManager.State.DISCOVERING,
            BleManager.State.ENABLING_NOTIFY, BleManager.State.REQUESTING_MTU ->
                HomeBaseConnectionState.Connecting
            BleManager.State.READY -> HomeBaseConnectionState.Connected
            BleManager.State.RECONNECTING -> HomeBaseConnectionState.Reconnecting
            BleManager.State.DISCONNECTING -> HomeBaseConnectionState.Disconnected
            BleManager.State.ERROR ->
                if (!tienePermisosBle()) {
                    HomeBaseConnectionState.PermissionNeeded
                } else {
                    HomeBaseConnectionState.Error
                }
        },
        deviceName = deviceName,
        readOnlyMode = false,
        lastReadLabel = lastReadLabel?.let { label ->
            if (bleState == BleManager.State.READY) label
            else "Última lectura: $label"
        },
        lastError = lastError,
        activeProfileLabel = activeCarLabel,
        backupAvailable = canUndoApply,
    )
    val conectado = bleState == BleManager.State.READY

    // --- Coches para la UI ---
    val cochesUi: List<CarUiItem> = remember(assets, favorites, hardnessOffsets) {
        assets?.profiles?.map { profile ->
            profile.toUiItem(
                isFavorite = profile.id in favorites,
                offset = hardnessOffsets[profile.id] ?: 0,
            )
        } ?: emptyList()
    }
    val cocheSeleccionado = cochesUi.firstOrNull { it.id == cocheSeleccionadoId }

    fun guardarOffset(profile: CarProfile, nuevoOffset: Int) {
        val limitado = nuevoOffset.coerceIn(-30, 20)
        hardnessOffsets = hardnessOffsets + (profile.id to limitado)
        scope.launch(Dispatchers.IO) {
            presetStore.setGainOffset(PresetPersonalScope.CAR, profile.id, limitado)
        }
    }

    // --- Presets para la UI ---
    val presetsUi: List<PresetUi> = remember(officialPresets, userPresets, idioma) {
        officialPresets.map { preset ->
            PresetUi(
                id = "oficial:${preset.id}",
                name = preset.name,
                component = PresetComponentUi.Base,
                isOfficial = true,
                summary = loc("Modo ") + preset.presetMode +
                    loc(" · ángulo del preset ") +
                    preset.settings.maximumSteeringAngle +
                    loc("° por lado · ") +
                    "FFB ${preset.settings.gameForceFeedbackStrength} % · " +
                    loc("par ") + preset.settings.maximumTorque + " %. " +
                    loc("Filtro ") + preset.gameForceFeedbackFilter.value +
                    loc(": informativo, ") +
                    loc("no se aplica (comando sin confirmar)."),
            )
        } + userPresets.map { item ->
            PresetUi(
                id = item.id,
                name = item.name,
                component = when (item.component) {
                    PresetComponent.BASE -> PresetComponentUi.Base
                    PresetComponent.WHEEL -> PresetComponentUi.Wheel
                    PresetComponent.PEDALS -> PresetComponentUi.Pedals
                },
                isOfficial = item.source == PresetSource.OFFICIAL_R3,
                summary = item.notes ?: "Preset guardado localmente en tu móvil.",
            )
        }
    }

    fun guardarPresetActual() {
        val necesarios = listOf(
            "angle", "ffb", "torque", "inertia", "damper", "friction",
            "eq1", "eq2", "eq3", "eq4", "eq5",
        )
        val faltan = necesarios.filter { it !in readValues }
        if (!conectado || faltan.isNotEmpty()) {
            avisoPresets = "Todavía no hay estado leído completo que guardar. " +
                "Conecta tu R3 y pulsa «Leer valores» en Base; no se ha guardado nada."
            return
        }
        val ahora = System.currentTimeMillis()
        val item = PresetItem(
            id = "usuario-$ahora",
            kind = PresetKind.PRESET,
            name = t("Mi ajuste ") + java.text.SimpleDateFormat(
                if (idioma == VoiceLanguage.EN) "MM/dd HH:mm" else "dd/MM HH:mm",
                if (idioma == VoiceLanguage.EN) {
                    java.util.Locale.US
                } else {
                    java.util.Locale("es", "ES")
                },
            ).format(java.util.Date(ahora)),
            component = PresetComponent.BASE,
            source = PresetSource.USER,
            base = PresetBaseSettings(
                // Ángulo ya en grados totales (cable por lado × 2).
                steeringAngleDegreesTotal = readValues.getValue("angle"),
                gameSteeringAngleDegreesTotal = readValues["game_angle"]
                    ?: readValues.getValue("angle"),
                // Escalas ×10 confirmadas contra la app oficial.
                ffbPercent = readValues.getValue("ffb") / 10,
                maximumTorquePercent = readValues.getValue("torque"),
                // Inercia natural cmd4 ×10 (3000 crudo = 300 oficial).
                naturalInertia = readValues["inertia_cmd4"]?.div(10)
                    ?: readValues.getValue("inertia"),
                damperPercent = readValues.getValue("damper") / 10,
                frictionPercent = readValues.getValue("friction") / 10,
                springPercent = readValues["spring"] ?: 0,
                maxSteeringSpeed = readValues["max_speed"]?.div(10),
                speedDependentDampingPercent = readValues["speed_damper"],
                equalizer = listOf(
                    readValues.getValue("eq1"), readValues.getValue("eq2"),
                    readValues.getValue("eq3"), readValues.getValue("eq4"),
                    readValues.getValue("eq5"), readValues["eq6"] ?: 0,
                ),
                ffbReversed = invertFfb ?: false,
                safeDriving = handProtection ?: true,
            ),
            notes = "Guardado desde el estado leído de tu R3 (solo lectura). " +
                "El ángulo se guarda tal cual se leyó, sin interpretar.",
        )
        scope.launch(Dispatchers.IO) {
            try {
                presetStore.upsert(item, PresetCollisionStrategy.COPY)
                val biblioteca = presetStore.loadLibrary()
                withContext(Dispatchers.Main) {
                    userPresets = biblioteca
                    avisoPresets = "Preset «${item.name}» guardado en tu móvil. " +
                        "No se ha enviado nada al R3."
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    avisoPresets = "No se ha podido guardar el preset: ${e.message}"
                }
            }
        }
    }

    // Log RX crudo (B6-5): copiar/exportar lee el buffer en el momento
    // del toque (completo, aunque la vista se refresque cada 250 ms)
    // y pasa además por el saneador general como segunda capa. El
    // buffer ya nace sin nombre/MAC/serie y con UUID corto; el
    // saneador no toca las líneas RX (hora, FFE1 y hex con espacios).
    /** Resumen del buffer RX ya localizado (conteos y pausa). */
    fun resumenLogRx(): String = buildString {
        append("${rxLog.size}/${rxLog.capacity} ")
        append(t("líneas"))
        if (rxLog.paused) append(" · " + t("en pausa"))
        if (rxLog.evictedCount > 0) {
            append(" · ${rxLog.evictedCount} " + t("antiguas descartadas"))
        }
        if (rxLog.omittedWhilePausedCount > 0) {
            append(
                " · ${rxLog.omittedWhilePausedCount} " +
                    t("omitidas en pausa"),
            )
        }
    }

    fun textoLogRxSaneado(): String = sanitizeDiagnosticLog(
        buildString {
            appendLine(
                "# " + t("Log RX BLE Moza R3 (hora · característica · hex crudo)"),
            )
            appendLine("# " + resumenLogRx())
            val lineas = rxLog.lines()
            if (lineas.isEmpty()) {
                appendLine(t("(sin notificaciones RX registradas)"))
            } else {
                lineas.forEach { appendLine(it) }
            }
        }.trimEnd(),
    )

    fun copiarLogRx() {
        val clipboard = context.getSystemService(
            Context.CLIPBOARD_SERVICE,
        ) as? ClipboardManager
        clipboard?.setPrimaryClip(
            ClipData.newPlainText(t("Log RX BLE Moza R3"), textoLogRxSaneado()),
        )
        addLog("Log RX copiado (${rxLog.size} líneas).")
    }

    fun compartirLogRx() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, t("Log RX BLE Moza R3"))
            putExtra(Intent.EXTRA_TEXT, textoLogRxSaneado())
        }
        try {
            context.startActivity(Intent.createChooser(intent, t("Exportar log RX")))
        } catch (e: Exception) {
            addLog("No se pudo exportar el log RX: ${e.message}")
        }
    }

    fun compartirLogSaneado() {
        val texto = sanitizeDiagnosticLog(logLines.joinToString("\n"))
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, t("Registro Moza R3 (saneado)"))
            putExtra(Intent.EXTRA_TEXT, texto)
        }
        try {
            context.startActivity(Intent.createChooser(intent, t("Exportar registro saneado")))
        } catch (e: Exception) {
            addLog("No se pudo exportar el registro: ${e.message}")
        }
    }

    // Pedales: salida en vivo SOLO LECTURA (device 25, grupo 37,
    // cmd 1/2/3; ver PedalLive). Nunca se escribe en pedales.
    var juegoPedales by remember { mutableStateOf(JuegoGamma.ACC) }
    var gammaObjetivo by remember { mutableStateOf(1.50f) }
    var curvaAcelerador by remember { mutableStateOf(CurvasPedal.AceleradorCasiLineal) }
    var curvaFreno by remember { mutableStateOf(CurvasPedal.FrenoMasProgresiva) }
    var pedalesEnVivo by remember { mutableStateOf(PedalesEnVivo()) }
    var ultimoDiagnosticoPedalesLog by remember { mutableStateOf<String?>(null) }

    // Polling de pedales: con la pantalla Pedales visible o en
    // Diagnóstico (B6-5: así Alberto puede limpiar el log RX, pisar
    // solo el acelerador y copiar el log sin cambiar de pantalla;
    // cada respuesta grupo 37 queda en el log RX crudo vía listener),
    // sin pausa y conectado. Cada lectura pasa por el mutex del
    // transporte (serializada con lecturas/escrituras de base,
    // timeout corto), y se cede entre ciclos; durante una aplicación
    // de perfil, la lectura de candidatos/ángulo o la prueba FFB no
    // se mete ninguna lectura de pedales.
    LaunchedEffect(pantallaActual, conectado, pedalesEnVivo.lecturaPausada) {
        if ((pantallaActual != Pantalla.PEDALES &&
                pantallaActual != Pantalla.DIAGNOSTICO) ||
            pedalesEnVivo.lecturaPausada
        ) {
            return@LaunchedEffect
        }
        var ciclo = 0
        var ciclosSinRespuesta = 0
        var embragueResponde = false
        while (true) {
            if (!conectado) {
                pedalesEnVivo = pedalesEnVivo.copy(
                    aceleradorPorcentaje = null,
                    frenoPorcentaje = null,
                    embraguePorcentaje = null,
                    diagnosticoEs = "Sin conexión con el R3: conecta la base " +
                        "para leer los pedales en vivo (solo lectura).",
                    detalleCrudoEs = null,
                )
                kotlinx.coroutines.delay(1_000)
                continue
            }
            if (carApplying || readingCandidates || readingAngle ||
                runningFfbTest
            ) {
                kotlinx.coroutines.delay(300)
                continue
            }
            val acelerador = transport.readPedalLive(PedalLive.Channel.THROTTLE)
            val freno = transport.readPedalLive(PedalLive.Channel.BRAKE)
            // Embrague: sondeo ocasional; solo se muestra si responde
            // (el SR-P Lite de Alberto es de 2 pedales).
            val embrague = if (embragueResponde || ciclo % 10 == 0) {
                transport.readPedalLive(PedalLive.Channel.CLUTCH)
            } else {
                null
            }
            if (embrague != null) embragueResponde = true
            ciclo++

            val responden = listOfNotNull(acelerador, freno)
            ciclosSinRespuesta = if (responden.isEmpty()) ciclosSinRespuesta + 1 else 0
            val (categoria, diagnostico) = when {
                acelerador != null && freno != null ->
                    "responden" to (
                        "Los pedales responden por BLE. Pisa acelerador y freno: " +
                            "si las barras se mueven aquí pero el juego no los " +
                            "reconoce, revisa la asignación e inversión de ejes " +
                            "en el perfil del juego y que el perfil activo sea " +
                            "el del R3; no es un fallo del hardware." +
                            if (acelerador.percent == null || freno.percent == null) {
                                " Ojo: responden con un formato que aún no se " +
                                    "sabe pasar a %; el crudo va debajo."
                            } else {
                                ""
                            }
                        )
                responden.size == 1 ->
                    "parcial" to (
                        "Responde solo ${responden.first().channel.displayNameEs.lowercase()}; " +
                            "el otro pedal no contesta. Revisa el cable de " +
                            "pedales en la base y prueba en la app oficial. " +
                            "No se ha escrito nada."
                        )
                ciclosSinRespuesta >= 3 ->
                    "sin_respuesta" to (
                        "Sin respuesta de los pedales (grupo 37) tras " +
                            "$ciclosSinRespuesta intentos. Revisa: cable de " +
                            "pedales bien encajado en la base, conector sin " +
                            "holgura, y si en la app oficial las barras se " +
                            "mueven. Si allí tampoco, es cable/conector; si " +
                            "allí sí, dímelo y revisamos el protocolo. " +
                            "No se ha escrito nada."
                        )
                else -> "esperando" to "Esperando respuesta de los pedales…"
            }
            if (categoria != ultimoDiagnosticoPedalesLog) {
                ultimoDiagnosticoPedalesLog = categoria
                addLog("Pedales en vivo (solo lectura grupo 37): $diagnostico")
            }
            pedalesEnVivo = pedalesEnVivo.copy(
                aceleradorPorcentaje = acelerador?.percent,
                frenoPorcentaje = freno?.percent,
                embraguePorcentaje = embrague?.percent
                    ?: if (embragueResponde) pedalesEnVivo.embraguePorcentaje else null,
                diagnosticoEs = diagnostico,
                detalleCrudoEs = responden.takeIf { it.isNotEmpty() }?.joinToString(" · ") {
                    "${it.channel.displayNameEs} ${it.rawDetailEs} [${it.rawHex}]"
                }?.let { "Crudo de cable: $it" },
            )
            kotlinx.coroutines.delay(150)
        }
    }

    confirmRequest?.let { request ->
        AlertDialog(
            onDismissRequest = {
                confirmRequest = null
                applyGate.confirmationDeferred?.complete(false)
                applyGate.confirmationDeferred = null
            },
            title = { Text(t(request.title)) },
            text = {
                Text(
                    t((request.reasons + request.changes.map {
                        "${it.parameterId}: ${it.fromValue} → ${it.toValue}"
                    } + "Se guarda copia previa, se verifica leyendo y se " +
                        "restaura si algo no coincide. Volante quieto y sin partida.")
                        .joinToString("\n")),
                )
            },
            confirmButton = {
                TextButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = {
                    confirmRequest = null
                    applyGate.confirmationDeferred?.complete(true)
                    applyGate.confirmationDeferred = null
                }) { Text(t("Aplicar")) }
            },
            dismissButton = {
                TextButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = {
                    confirmRequest = null
                    applyGate.confirmationDeferred?.complete(false)
                    applyGate.confirmationDeferred = null
                }) { Text(t("Cancelar")) }
            },
        )
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
              Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = t("Moza R3 de Alberto"),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(20.dp),
                )
                Pantalla.entries.forEach { pantalla ->
                    NavigationDrawerItem(
                        label = { Text(t(pantalla.titulo)) },
                        icon = { Icon(imageVector = pantalla.icono, contentDescription = null) },
                        selected = pantalla.ruta == rutaActual,
                        onClick = {
                            scope.launch { drawerState.close() }
                            navegarA(pantalla.ruta)
                        },
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 2.dp)
                            .sizeIn(minHeight = 56.dp),
                        colors = NavigationDrawerItemDefaults.colors(),
                    )
                }
              }
            }
        },
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(t(pantallaActual.titulo)) },
                    navigationIcon = {
                        IconButton(
                            onClick = { scope.launch { drawerState.open() } },
                            modifier = Modifier.semantics {
                                contentDescription = t("Abrir menú de secciones")
                            },
                        ) {
                            Icon(Icons.Filled.Menu, contentDescription = null)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                )
            },
        ) { padding ->
          // En tablet o móvil muy ancho el contenido no se estira de
          // borde a borde: columna centrada de 840 dp como máximo.
          // imePadding: el teclado no tapa el buscador ni el editor
          // de valores (en horizontal tapa media pantalla).
          Box(
              modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
              contentAlignment = Alignment.TopCenter,
          ) {
            NavHost(
                navController = navController,
                startDestination = Pantalla.INICIO.ruta,
                modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
            ) {
                composable(Pantalla.INICIO.ruta) {
                    HomeScreen(
                        session = sesion,
                        quickStatus = mapOf(
                            "Base" to when {
                                readValues["angle"] != null ->
                                    "Ángulo crudo ${readValues["angle"]} · última lectura"
                                readValues.isNotEmpty() ->
                                    "${readValues.size} valores · última lectura"
                                else -> "Sin leer"
                            },
                            "Coches" to (assets?.let { "${it.profiles.size}" + loc(" perfiles") }
                                ?: "Cargando…"),
                            "Presets" to "${presetsUi.size} en biblioteca",
                        ),
                        canUndo = canUndoApply,
                        onConnect = conectar,
                        onDisconnect = { bleManager.disconnect() },
                        onNavigate = ::navegarA,
                        onVoice = { navegarA(Pantalla.VOZ.ruta) },
                        onSofter = {
                            manejarIntencionVoz(
                                VoiceApplyPlan.planMasDuroBlando(
                                    com.alberto.mozar3.voice.VoiceHardnessDirection.MAS_BLANDO,
                                    contexto = contextoVoz(),
                                ), loc("más blando"),
                            )
                            navegarA(Pantalla.VOZ.ruta)
                        },
                        onHarder = {
                            manejarIntencionVoz(
                                VoiceApplyPlan.planMasDuroBlando(
                                    com.alberto.mozar3.voice.VoiceHardnessDirection.MAS_DURO,
                                    contexto = contextoVoz(),
                                ), loc("más duro"),
                            )
                            navegarA(Pantalla.VOZ.ruta)
                        },
                        onUndo = { deshacerUltimo(preConfirmed = false) },
                    )
                }
                composable(Pantalla.BASE.ruta) {
                    BaseScreen(
                        session = sesion,
                        params = defaultHomeBaseParams().map { param ->
                            param.copy(
                                readValue = readValues[param.id],
                                availability = if (
                                    BaseManualPlan.isWritable(param.id)
                                ) {
                                    HomeBaseAvailability.Validated
                                } else {
                                    HomeBaseAvailability.ReadOnly
                                },
                            )
                        },
                        invertFfb = invertFfb,
                        handProtection = handProtection,
                        onConnect = conectar,
                        onDisconnect = { bleManager.disconnect() },
                        onReadValues = { leerValoresBase() },
                        onRestoreBackup = { deshacerUltimo(preConfirmed = true) },
                        onOpenPresets = { navegarA(Pantalla.PRESETS.ruta) },
                        onOpenDiagnostics = { navegarA(Pantalla.DIAGNOSTICO.ruta) },
                        onApplyParam = { id, valorUi ->
                            val safeId = BASE_ID_TO_SAFE[id]
                            if (safeId == null) {
                                applyStateById = applyStateById + (id to
                                    BaseParamApplyState(
                                        BaseApplyStatus.Error,
                                        "Parámetro fuera de la lista blanca.",
                                    ))
                            } else {
                                applyStateById = applyStateById + (id to
                                    BaseParamApplyState(BaseApplyStatus.Applying))
                                ejecutarAplicacion(
                                    mapOf(safeId to valorUi),
                                    "Base: $id",
                                    preConfirmed = true,
                                    // B6-1: switch manual único; la UI ya
                                    // mostró su diálogo de confirmación
                                    // (BaseManualPlan, ambos sentidos).
                                    origin = if (id in setOf(
                                            "invert_ffb", "hand_protection",
                                        )
                                    ) {
                                        ApplyOrigin.EXPLICIT_CONFIRMED
                                    } else {
                                        ApplyOrigin.GENERIC
                                    },
                                ) { result ->
                                    val ok = result is ApplyResult.Applied ||
                                        result is ApplyResult.AlreadyApplied
                                    applyStateById = applyStateById + (id to
                                        BaseParamApplyState(
                                            if (ok) BaseApplyStatus.Verified
                                            else BaseApplyStatus.Error,
                                            mensajeResultado(result),
                                        ))
                                }
                            }
                        },
                        onApplySwitch = { _, _ -> },
                        applyStateById = applyStateById,
                        canUndo = canUndoApply,
                        undoLabelEs = undoLabel,
                        onUndoLast = { deshacerUltimo(preConfirmed = true) },
                        // B6-4: la pantalla ya mostró la confirmación con
                        // los 16 valores exactos; SafeApply lee el snapshot
                        // previo completo, escribe solo el diff en orden
                        // seguro, verifica leyendo y deja deshacer.
                        onRestoreKnownConfig = {
                            val problemas = KnownConfigRestore.problemas()
                            if (problemas.isNotEmpty()) {
                                applyStateById = applyStateById + ("known_config" to
                                    BaseParamApplyState(
                                        BaseApplyStatus.Error,
                                        "No restaurado: " +
                                            problemas.joinToString(" "),
                                    ))
                            } else {
                                applyStateById = applyStateById + ("known_config" to
                                    BaseParamApplyState(BaseApplyStatus.Applying))
                                ejecutarAplicacion(
                                    KnownConfigRestore.targetSafeApply,
                                    KnownConfigRestore.TITULO_ES,
                                    preConfirmed = true,
                                    // B6-1/B6-4: acción explícita cuyo
                                    // diálogo lista invertir desactivado y
                                    // protección activada; no es un perfil.
                                    origin = ApplyOrigin.EXPLICIT_CONFIRMED,
                                ) { result ->
                                    val ok = result is ApplyResult.Applied ||
                                        result is ApplyResult.AlreadyApplied
                                    applyStateById = applyStateById + ("known_config" to
                                        BaseParamApplyState(
                                            if (ok) BaseApplyStatus.Verified
                                            else BaseApplyStatus.Error,
                                            mensajeResultado(result) +
                                                if (result is ApplyResult.Applied) {
                                                    " Puedes deshacerlo con " +
                                                        "«Deshacer último cambio»."
                                                } else {
                                                    ""
                                                },
                                        ))
                                }
                            }
                        },
                        restoreKnownState = applyStateById["known_config"]
                            ?: BaseParamApplyState(),
                    )
                }
                composable(Pantalla.VOLANTE.ruta) {
                    WheelScreen(
                        aroDetectado = conectado,
                        modoSoloLectura = true,
                        brilloLeido = null,
                    )
                }
                composable(Pantalla.PEDALES.ruta) {
                    PedalsScreen(
                        enVivo = pedalesEnVivo,
                        juego = juegoPedales,
                        gammaFreno = gammaObjetivo,
                        curvaAcelerador = curvaAcelerador,
                        curvaFreno = curvaFreno,
                        modoSoloLectura = true,
                        escriturasValidadas = false,
                        onJuegoChange = { juegoPedales = it },
                        onGammaFrenoChange = { gammaObjetivo = it },
                        onCurvaAceleradorChange = { curvaAcelerador = it },
                        onCurvaFrenoChange = { curvaFreno = it },
                        onPausarLectura = {
                            pedalesEnVivo = pedalesEnVivo.copy(lecturaPausada = true)
                        },
                        onReanudarLectura = {
                            pedalesEnVivo = pedalesEnVivo.copy(lecturaPausada = false)
                        },
                    )
                }
                composable(Pantalla.COCHES.ruta) {
                    val coche = cocheSeleccionado
                    // Scroll de la lista vivo mientras se mira el detalle y
                    // botón atrás del sistema de vuelta a la lista (B7-6 P0).
                    val carsListState = rememberLazyListState()
                    BackHandler(enabled = coche != null) {
                        cocheSeleccionadoId = null
                        carApplyPlan = null
                        carApplyResult = null
                    }
                    if (coche == null) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            EstadoBanner(
                                texto = dataError ?: if (assets == null) {
                                    "Cargando los perfiles de coches…"
                                } else {
                                    "${assets?.profiles?.size ?: 0}" +
                                        loc(" perfiles · ") +
                                        "Al aplicar se guarda copia y se " +
                                        "verifica leyendo."
                                },
                            )
                            CarsScreen(
                                cars = cochesUi,
                                listState = carsListState,
                                onCarClick = {
                                    cocheSeleccionadoId = it.id
                                    carApplyPlan = null
                                    carApplyResult = null
                                },
                                onToggleFavorite = { favorito ->
                                    favorites = if (favorito.id in favorites) {
                                        favorites - favorito.id
                                    } else {
                                        favorites + favorito.id
                                    }
                                    prefs.edit()
                                        .putStringSet("favorites", favorites)
                                        .apply()
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else {
                        val profile = assets?.profiles?.firstOrNull { it.id == coche.id }
                        CarDetailScreen(
                            car = coche,
                            onBack = {
                                cocheSeleccionadoId = null
                                carApplyPlan = null
                                carApplyResult = null
                            },
                            onToggleFavorite = { favorito ->
                                favorites = if (favorito.id in favorites) {
                                    favorites - favorito.id
                                } else {
                                    favorites + favorito.id
                                }
                                prefs.edit().putStringSet("favorites", favorites).apply()
                            },
                            onApplyProfile = { _ ->
                                val prof = profile
                                if (prof == null || !conectado) {
                                    carApplyResult = "Conecta tu R3 antes de aplicar " +
                                        "el perfil; no se ha escrito nada."
                                } else {
                                    carApplying = true
                                    scope.launch {
                                        val plan = ProfileApplyPlanner
                                            .planForCarProfile(
                                                prof,
                                                snapshotCrudo(),
                                                (hardnessOffsets[prof.id] ?: 0).let { off ->
                                                    EffectiveGain(
                                                        recommendedPercent =
                                                            prof.inGame.gainPercent,
                                                        offsetPoints = off,
                                                        scopeApplied = null,
                                                        effectivePercent =
                                                            (prof.inGame.gainPercent + off)
                                                                .coerceIn(0, 100),
                                                        saturated =
                                                            prof.inGame.gainPercent + off
                                                                !in 0..100,
                                                    )
                                                },
                                            )
                                        carApplying = false
                                        val memoria = ajustesMemoria(prof.id)
                                        carApplyPlan = if (memoria.isEmpty()) {
                                            plan
                                        } else {
                                            plan.copy(
                                                avisosEs = plan.avisosEs +
                                                    "Incluye tus ajustes guardados " +
                                                    "para este coche: " +
                                                    SymptomCopilot
                                                        .describeDeltas(memoria, idioma) +
                                                    ".",
                                            )
                                        }
                                        carApplyResult = if (plan.esVacio &&
                                            memoria.isEmpty()
                                        ) {
                                            "Tu R3 ya coincide con este perfil."
                                        } else {
                                            "Revisa los cambios y confirma " +
                                                "para aplicar."
                                        }
                                    }
                                }
                            },
                            onSofter = {
                                profile?.let {
                                    guardarOffset(it, (hardnessOffsets[it.id] ?: 0) - 5)
                                }
                            },
                            onHarder = {
                                profile?.let {
                                    guardarOffset(it, (hardnessOffsets[it.id] ?: 0) + 5)
                                }
                            },
                            onResetHardness = { profile?.let { guardarOffset(it, 0) } },
                            canApplyProfile = conectado,
                            applyBlockedReason = if (conectado) null else
                                "Conecta tu R3 para aplicar el perfil.",
                            currentComparisons = remember(
                                coche.id, readValues, carMemoryVersion,
                            ) {
                                val prof = profile
                                if (prof == null || readValues.isEmpty()) {
                                    emptyList()
                                } else {
                                    val actuales =
                                        contextoVoz().valoresActualesUiPorIdSafeApply
                                    val memoria = ajustesMemoria(prof.id)
                                    val b = prof.base
                                    listOf(
                                        Triple(
                                            "Ángulo en base",
                                            "steeringAngleDegreesTotal",
                                            b.steeringAngleDegreesTotal,
                                        ),
                                        Triple(
                                            "Fuerza FFB", "gameFfbPercent",
                                            b.ffbPercent,
                                        ),
                                        Triple(
                                            "Amortiguación", "damperPercent",
                                            b.damperPercent,
                                        ),
                                        Triple(
                                            "Fricción", "frictionPercent",
                                            b.frictionPercent,
                                        ),
                                        Triple(
                                            "Inercia natural", "naturalInertia",
                                            b.naturalInertia,
                                        ),
                                    ).mapNotNull { (etiqueta, id, perfilValor) ->
                                        val actual = actuales[id]
                                            ?: return@mapNotNull null
                                        val propuesto = memoria[id]?.let {
                                            valorConDelta(id, perfilValor, it)
                                        } ?: perfilValor
                                        CarSettingComparisonUi(
                                            label = etiqueta,
                                            currentValue = "$actual" +
                                                if (conectado) "" else
                                                    " (última lectura)",
                                            proposedValue = "$propuesto",
                                        )
                                    }
                                }
                            },
                            applyPlan = carApplyPlan?.takeIf {
                                it.origenId == coche.id
                            },
                            onConfirmApplyPlan = { plan ->
                                carApplying = true
                                aplicarPlanPerfil(plan) { result ->
                                    carApplying = false
                                    carApplyResult = mensajeResultado(result) +
                                        " Guía en el juego: " +
                                        plan.guiaEnJuegoEs.joinToString(" ")
                                    if (result is ApplyResult.Applied ||
                                        result is ApplyResult.AlreadyApplied
                                    ) {
                                        carApplyPlan = null
                                    }
                                }
                            },
                            onUndoApply = {
                                deshacerUltimo(preConfirmed = false) { result ->
                                    carApplyResult = mensajeResultado(result)
                                }
                            },
                            canUndo = canUndoApply,
                            isApplying = carApplying,
                            applyResultText = carApplyResult,
                            carMemory = remember(coche.id, carMemoryVersion) {
                                memoriaUiDe(coche.id)
                            },
                            onUndoLastMemoryAdjustment = {
                                val ultima = runCatching {
                                    carMemoryStore.history(coche.id)
                                        .lastOrNull { !it.undone }
                                }.getOrNull()
                                if (ultima == null) {
                                    carApplyResult =
                                        "No hay ningún ajuste de síntomas " +
                                            "que deshacer en este coche."
                                } else {
                                    val deltas = ultima.appliedDeltas +
                                        if (ultima.appliedFfbOffsetDelta != 0) {
                                            mapOf(
                                                "gameFfbPercent" to
                                                    ultima.appliedFfbOffsetDelta,
                                            )
                                        } else {
                                            emptyMap()
                                        }
                                    deshacerDeltasMemoria(
                                        carId = coche.id,
                                        deltas = deltas,
                                        titulo = "Deshacer ajuste: " +
                                            ultima.what,
                                        alTerminarMemoria = {
                                            runCatching {
                                                carMemoryStore.undoLast(coche.id) != null
                                            }.getOrDefault(false)
                                        },
                                        mensajeOk = "Último ajuste deshecho " +
                                            "(${ultima.what}).",
                                    )
                                }
                            },
                            onResetCarMemory = {
                                deshacerDeltasMemoria(
                                    carId = coche.id,
                                    deltas = ajustesMemoria(coche.id),
                                    titulo = "Restablecer ${coche.name} " +
                                        "a perfil original",
                                    alTerminarMemoria = {
                                        runCatching {
                                            carMemoryStore.resetCar(coche.id)
                                        }.getOrDefault(false)
                                    },
                                    mensajeOk = "Coche restablecido a su " +
                                        "perfil original; memoria borrada.",
                                )
                            },
                            onMemoryFeedback = { nombre ->
                                val ok = runCatching {
                                    carMemoryStore.setFeedbackOnLast(
                                        coche.id, CarFeedback.valueOf(nombre),
                                    )
                                }.getOrDefault(false)
                                carMemoryVersion++
                                carApplyResult = if (ok) {
                                    "Respuesta guardada para este coche."
                                } else {
                                    "No había ajuste al que ponerle respuesta."
                                }
                            },
                        )
                    }
                }
                composable(Pantalla.PRESETS.ruta) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        avisoPresets?.let { aviso ->
                            EstadoBanner(texto = aviso)
                        }
                        PresetsScreen(
                            presets = presetsUi,
                            isConnected = conectado,
                            readOnlyMode = false,
                            onApply = { id ->
                                val preset = officialPresets.firstOrNull {
                                    "oficial:${it.id}" == id
                                }
                                if (preset == null) {
                                    avisoPresets = "Los presets guardados se aplican " +
                                        "desde Base por parámetro en esta versión; " +
                                        "no se ha escrito nada."
                                } else if (!conectado) {
                                    avisoPresets = "Conecta tu R3 antes de aplicar."
                                } else {
                                    avisoPresets = "Leyendo tu R3 y preparando las diferencias…"
                                    scope.launch {
                                        val plan = ProfileApplyPlanner
                                            .planForOfficialPreset(
                                                preset, snapshotCrudo(),
                                            )
                                        if (plan.esVacio) {
                                            avisoPresets = "Tu R3 ya coincide con " +
                                                "«${preset.name}»."
                                        } else {
                                            avisoPresets = loc("Cambios «") +
                                                preset.name + "»: " +
                                                plan.cambios.joinToString("; ") {
                                                    it.descripcionEs()
                                                } + ". Excluidos: " +
                                                plan.excluidos.joinToString("; ") {
                                                    it.nombreEs
                                                }
                                            aplicarPlanPerfil(plan) { result ->
                                                avisoPresets =
                                                    mensajeResultado(result) +
                                                        " Deshacer disponible en Base."
                                            }
                                        }
                                    }
                                }
                            },
                            onViewDifferences = { id ->
                                val preset = officialPresets.firstOrNull {
                                    "oficial:${it.id}" == id
                                }
                                if (preset == null || !conectado) {
                                    avisoPresets = presetsUi.firstOrNull { it.id == id }
                                        ?.summary
                                        ?: "Sin diferencias que mostrar."
                                } else {
                                    scope.launch {
                                        val plan = ProfileApplyPlanner
                                            .planForOfficialPreset(
                                                preset, snapshotCrudo(),
                                            )
                                        avisoPresets = if (plan.esVacio) {
                                            "Sin diferencias con «${preset.name}»."
                                        } else {
                                            "Diferencias «${preset.name}»: " +
                                                plan.cambios.joinToString("; ") {
                                                    it.descripcionEs()
                                                }
                                        }
                                    }
                                }
                            },
                            onSaveCurrent = { guardarPresetActual() },
                            onRename = { id, nuevoNombre ->
                                val original = userPresets.firstOrNull { it.id == id }
                                if (original == null) {
                                    avisoPresets = "Ese preset ya no está en tu biblioteca."
                                } else {
                                    scope.launch(Dispatchers.IO) {
                                        try {
                                            presetStore.upsert(
                                                original.copy(name = nuevoNombre),
                                                PresetCollisionStrategy.REPLACE,
                                            )
                                            val biblioteca = presetStore.loadLibrary()
                                            withContext(Dispatchers.Main) {
                                                userPresets = biblioteca
                                                avisoPresets = "Preset renombrado a " +
                                                    "«$nuevoNombre» en tu móvil. " +
                                                    "Tu R3 no se ha tocado."
                                            }
                                        } catch (e: Exception) {
                                            withContext(Dispatchers.Main) {
                                                avisoPresets =
                                                    "No se ha podido renombrar: ${e.message}"
                                            }
                                        }
                                    }
                                }
                            },
                            onDuplicate = { id ->
                                val original = userPresets.firstOrNull { it.id == id }
                                if (original != null) {
                                    scope.launch(Dispatchers.IO) {
                                        try {
                                            presetStore.upsert(
                                                original.copy(
                                                    id = "usuario-${System.currentTimeMillis()}",
                                                    name = original.name + t(" (copia)"),
                                                ),
                                                PresetCollisionStrategy.COPY,
                                            )
                                            val biblioteca = presetStore.loadLibrary()
                                            withContext(Dispatchers.Main) {
                                                userPresets = biblioteca
                                                avisoPresets = "Preset duplicado en tu móvil."
                                            }
                                        } catch (e: Exception) {
                                            withContext(Dispatchers.Main) {
                                                avisoPresets =
                                                    "No se ha podido duplicar: ${e.message}"
                                            }
                                        }
                                    }
                                }
                            },
                            onReplace = { guardarPresetActual() },
                            onDelete = { id ->
                                scope.launch(Dispatchers.IO) {
                                    presetStore.delete(id)
                                    val biblioteca = presetStore.loadLibrary()
                                    withContext(Dispatchers.Main) {
                                        userPresets = biblioteca
                                        avisoPresets = "Preset borrado de tu móvil. " +
                                            "Tu R3 no se ha tocado."
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                composable(Pantalla.VOZ.ruta) {
                    VoiceScreen(
                        model = modeloVoz.copy(
                            isConnected = conectado,
                            readOnlyMode = false,
                            diagnostics = voiceDiagnostics,
                            micLevel = voiceMicLevel,
                            callActive = callState.enLlamada,
                            callPhaseLabel = callState.phase.etiquetaEs,
                            callTurns = callTurns.map {
                                it.esUsuario to it.texto
                            },
                        ),
                        onStartCall = { iniciarLlamada() },
                        onHangUp = { colgarLlamada() },
                        onStartListening = { speechController.startListening(activity) },
                        onConfirm = {
                            speechController.clearExpectation()
                            pendingConfirmationText = null
                            val pendiente = pendingVoiceConfirmation
                            pendingVoiceConfirmation = null
                            val sintomaPendiente = pendingSymptom
                            pendingSymptom = null
                            if (sintomaPendiente != null) {
                                aplicarConsejoSintoma(sintomaPendiente, loc("sí"))
                            } else if (pendiente == null) {
                                mostrarVoz("", "No había nada pendiente de confirmar.")
                            } else {
                                manejarIntencionVoz(
                                    VoiceApplyPlan.confirmar(
                                        pendiente,
                                        VoiceConfirmationAnswer.SI,
                                        contextoVoz(),
                                    ), loc("sí"),
                                )
                            }
                        },
                        onCorrect = {
                            speechController.clearExpectation()
                            pendingSymptom = null
                            pendingVoiceConfirmation = null
                            pendingConfirmationText = null
                            modeloVoz = voiceModelBase()
                        },
                        onCancel = {
                            speechController.cancelListening()
                            speechController.clearExpectation()
                            pendingCarOptions = emptyList()
                            pendingParamOptions = emptyList()
                            pendingConfirmationText = null
                            pendingSymptom = null
                            pendingVoiceConfirmation = null
                            modeloVoz = voiceModelBase().copy(
                                message = "Cancelado. No he cambiado nada.",
                            )
                            if (callState.enLlamada) {
                                callState = callState.copy(
                                    phase = CallPhase.HABLANDO
                                )
                                eventoLlamada(CallEvent.RespuestaTerminada)
                            }
                        },
                        onRetry = { speechController.startListening(activity) },
                        onManualText = { texto ->
                            speechController.submitText(texto)
                        },
                        onSystemDictation = {
                            try {
                                dictadoSistemaLauncher.launch(
                                    speechController.crearIntentDictadoSistema()
                                )
                            } catch (e: android.content.ActivityNotFoundException) {
                                modeloVoz = voiceModelBase().copy(
                                    state = VoiceUiState.Error,
                                    message = "Este móvil no tiene app de dictado " +
                                        "del sistema. Escribe el comando abajo.",
                                )
                            }
                        },
                        onOptionSelected = { id ->
                            val coche = pendingCarOptions.firstOrNull { it.id == id }
                            val opcionParam = id.toIntOrNull()?.let {
                                pendingParamOptions.getOrNull(it)
                            }
                            speechController.clearExpectation()
                            when {
                                coche != null -> {
                                    pendingCarOptions = emptyList()
                                    manejarIntencionVoz(
                                        VoiceApplyPlan.planCocheResuelto(
                                            coche, perfilVozDe(coche), contextoVoz(),
                                        ), loc("opción tocada"),
                                    )
                                }
                                opcionParam != null -> {
                                    val acciones = pendingParamActions
                                    pendingParamOptions = emptyList()
                                    pendingParamActions = emptyList()
                                    manejarIntencionVoz(
                                        VoiceApplyPlan.planOpcionParametro(
                                            opcionParam,
                                            VoiceParseContext(conectadoBle = conectado),
                                            contextoVoz(),
                                            acciones,
                                        ), loc("opción tocada"),
                                    )
                                }
                                else -> modeloVoz = voiceModelBase().copy(
                                    state = VoiceUiState.Error,
                                    message = "Esa opción ya no está disponible. " +
                                        "No he cambiado nada.",
                                )
                            }
                        },
                    )
                }
                composable(Pantalla.DIAGNOSTICO.ruta) {
                    // Leer la versión suscribe esta pantalla al refresco
                    // del log RX (como mucho cada 250 ms, ver listener).
                    @Suppress("UNUSED_VARIABLE") val rxLogRefresh = rxLogVersion
                    DiagnosticsScreen(
                        model = DiagnosticsUiModel(
                            connectionStateLabel = when (bleState) {
                                BleManager.State.READY -> "Conectado · Escritura verificada"
                                BleManager.State.SCANNING -> "Buscando tu R3…"
                                BleManager.State.CONNECTING,
                                BleManager.State.DISCOVERING,
                                BleManager.State.ENABLING_NOTIFY,
                                BleManager.State.REQUESTING_MTU -> "Conectando…"
                                BleManager.State.RECONNECTING -> "Reconectando…"
                                BleManager.State.ERROR -> "Error de conexión"
                                else -> "Sin conectar"
                            },
                            deviceDisplayName = deviceName,
                            channelLabel = if (conectado) {
                                "FFE0/FFE1 (canal de ajustes)"
                            } else {
                                "Sin detectar"
                            },
                            mtuLabel = if (conectado) {
                                "${bleManager.negotiatedMtu} (negociado)"
                            } else {
                                "Sin conocer todavía"
                            },
                            writeTypeLabel = "Validadas: copia previa + verificación por lectura + deshacer",
                            lastSuccessfulReadLabel = lastReadLabel?.let { label ->
                                if (conectado) label else "Última lectura: $label"
                            },
                            lastErrorLabel = lastError,
                            angleReadValueLabel = angleLabel,
                            isConnected = conectado,
                            isReadingAngle = readingAngle,
                            isRunningFfbTest = runningFfbTest,
                            ffbTestResultLabel = ffbTestResult,
                            isReadingCandidates = readingCandidates,
                            candidateRows = candidateRows,
                            candidateResultLabel = candidateResult,
                            // Las líneas salen del buffer (fuente de
                            // verdad); rxLogRefresh solo marca el refresco.
                            rxLogLines = rxLog.lines(),
                            rxLogPaused = rxLogPaused,
                            rxLogSummaryLabel = resumenLogRx(),
                            logLines = logLines.toList(),
                        ),
                        onReadAngle = { leerAngulo() },
                        onRunFfbWriteTest = { pruebaEscrituraFfb() },
                        onReadCandidates = {
                            if (conectado && !readingCandidates) {
                                readingCandidates = true
                                candidateResult = null
                                scope.launch {
                                    val interpretadas = CandidateReads.interpretAll(
                                        transport.readAllCandidates(),
                                    )
                                    candidateRows = interpretadas.map {
                                        CandidateRowUi(
                                            cmdLabel = "cmd ${it.candidate.cmd}",
                                            rawLabel = it.raw?.toString()
                                                ?: "sin respuesta",
                                            hypothesisLabel =
                                                it.candidate.hypothesis.labelEs,
                                            expectedLabel =
                                                it.candidate.expectedLabelEs,
                                            verdictLabel = it.verdict.labelEs,
                                        )
                                    }
                                    interpretadas.forEach {
                                        addLog(CandidateReads.formatRow(it))
                                    }
                                    val respondieron =
                                        interpretadas.count { it.raw != null }
                                    candidateResult = "Tanda terminada: respondieron " +
                                        "$respondieron de ${interpretadas.size}. " +
                                        "No se ha escrito nada."
                                    readingCandidates = false
                                }
                            }
                        },
                        onToggleRxLogPause = {
                            rxLogPaused = !rxLogPaused
                            rxLog.setPaused(rxLogPaused)
                            // Refresco inmediato: al pausar se ve todo lo
                            // registrado hasta ese momento.
                            rxLogVersion++
                        },
                        onClearRxLog = {
                            rxLog.clear()
                            rxLogVersion++
                        },
                        onCopyRxLog = { copiarLogRx() },
                        onExportRxLog = { compartirLogRx() },
                        onCopySanitizedLog = { texto ->
                            val clipboard = context.getSystemService(
                                Context.CLIPBOARD_SERVICE,
                            ) as? ClipboardManager
                            clipboard?.setPrimaryClip(
                                ClipData.newPlainText(t("Registro Moza R3 saneado"), texto),
                            )
                            addLog("Registro saneado copiado.")
                        },
                        onExportSanitizedLog = { compartirLogSaneado() },
                    )
                }
                composable(Pantalla.AJUSTES.ruta) {
                    SettingsScreen(
                        state = settings.copy(
                            hasDiagnosticLog = logLines.isNotEmpty(),
                            diagnosticLogSummaryEs = if (logLines.isEmpty()) {
                                null
                            } else {
                                "${logLines.size} líneas, sin identificadores completos"
                            },
                            versionLabelEs = "Versión 0.7.0-copiloto · escrituras seguras verificadas",
                        ),
                        onThemeModeChange = {
                            onSettingsChange(settings.copy(themeMode = it))
                        },
                        onVoiceConfirmationChange = {
                            onSettingsChange(settings.copy(voiceConfirmation = it))
                        },
                        onSpokenResponsesChange = {
                            onSettingsChange(settings.copy(spokenResponses = it))
                        },
                        onHarderMarginChange = {
                            onSettingsChange(settings.copy(harderMargin = it))
                        },
                        onSaveScopeChange = {
                            onSettingsChange(settings.copy(saveScope = it))
                        },
                        onLanguageSettingChange = {
                            onSettingsChange(settings.copy(languageSetting = it))
                        },
                        onExportSanitizedLog = { compartirLogSaneado() },
                    )
                }
            }
          }
        }
    }
}

/** Referencia al BleManager para su propio listener (conectar al encontrar). */
private var bleManagerRef: BleManager? = null

/** Referencia al SpeechController para fijar expectativas desde el listener. */
private var speechControllerRef: SpeechController? = null

private fun nombreSintomaEs(nombreEnum: String): String = when (nombreEnum) {
    "SOBREVIRAJE_ENTRADA" -> "Sobreviraje a la entrada"
    "SOBREVIRAJE_MEDIO" -> "Sobreviraje en mitad de curva"
    "SOBREVIRAJE_SALIDA" -> "Sobreviraje a la salida"
    "SOBREVIRAJE" -> "Sobreviraje"
    "SUBVIRAJE_ENTRADA" -> "Subviraje a la entrada"
    "SUBVIRAJE_MEDIO" -> "Subviraje en mitad de curva"
    "SUBVIRAJE_SALIDA" -> "Subviraje a la salida"
    "SUBVIRAJE" -> "Subviraje"
    "TRACCION_SALIDA" -> "Falta de tracción a la salida"
    "BACHES_REBOTES" -> "Baches y rebotes"
    "VOLANTE_PESADO" -> "Volante pesado"
    "VOLANTE_LIGERO" -> "Volante ligero"
    "VOLANTE_VAGO" -> "Volante vago"
    "SIN_DETALLE" -> "Sin detalle"
    "CLIPPING" -> "Saturación (clipping)"
    "LATIGAZOS" -> "Latigazos"
    "GIRO_EXCESIVO" -> "Giro excesivo"
    else -> nombreEnum.lowercase().replace('_', ' ')
}

private fun CarProfile.toUiItem(isFavorite: Boolean, offset: Int): CarUiItem =
    CarUiItem(
        id = id,
        game = game.displayNameEs,
        name = carName,
        carClass = classCategory,
        lockDegreesTotal = lockDegreesTotal,
        appliedDegreesTotal = appliedDegreesTotal,
        effortLabel = steeringEffort.rawEs,
        effortLevel1To6 = effortLevel1To6,
        lockConfidence = lockConfidence.raw,
        isFavorite = isFavorite,
        aliases = voiceAliases,
        explanationEs = provenance.basisEs,
        mozaSettings = listOf(
            CarSettingUi("Ángulo en base", "$appliedDegreesTotal°"),
            CarSettingUi("Fuerza FFB / par", "${base.ffbPercent} % / ${base.maximumTorquePercent} %"),
            CarSettingUi("Inercia natural", "${base.naturalInertia}"),
            CarSettingUi("Amortiguación / fricción", "${base.damperPercent} / ${base.frictionPercent}"),
            CarSettingUi("Ecualizador", base.equalizer.joinToString("/")),
            CarSettingUi(
                "Filtro de fuerza",
                informative.gameForceFeedbackFilter?.let { "$it (informativo, no se aplica)" }
                    ?: "Sin dato",
            ),
        ),
        inGameSettings = InGameGuide.linesEs(this).map { CarSettingUi("En el juego", it) },
        userHardnessOffsetPct = offset,
    )

@Composable
private fun EstadoBanner(texto: String) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = t(texto), style = MaterialTheme.typography.bodyMedium)
            Spacer(modifier = Modifier.height(2.dp))
        }
    }
}
