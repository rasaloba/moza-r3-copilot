package com.alberto.mozar3.ui

import com.alberto.mozar3.ui.strings.EnDictCarsVoice
import com.alberto.mozar3.ui.strings.UiLanguage
import com.alberto.mozar3.ui.strings.t
import com.alberto.mozar3.voice.VoiceLanguage

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alberto.mozar3.data.CarDescription
import com.alberto.mozar3.data.CarDescriptions
import com.alberto.mozar3.data.ProfileApplyPlan
import java.text.Normalizer

/**
 * Modelo de presentación para la lista y el detalle de coches.
 *
 * Es deliberadamente independiente del formato CSV/JSON y del protocolo BLE:
 * la capa de datos debe mapear los 232 perfiles a este modelo y la capa de
 * aplicación decide si un perfil puede aplicarse. Esta pantalla nunca envía
 * comandos ni presenta como aplicado algo que solo está propuesto.
 */
data class CarUiItem(
    val id: String,
    val game: String,
    val name: String,
    val carClass: String,
    val content: String? = null,
    val lockDegreesTotal: Int,
    val appliedDegreesTotal: Int,
    val effortLabel: String,
    val effortLevel1To6: Int,
    val lockConfidence: String,
    val isFavorite: Boolean = false,
    val isRecent: Boolean = false,
    val aliases: List<String> = emptyList(),
    val explanationEs: String = "",
    val mozaSettings: List<CarSettingUi> = emptyList(),
    val inGameSettings: List<CarSettingUi> = emptyList(),
    /** Ajuste personal de dureza en puntos porcentuales; 0 = recomendado. */
    val userHardnessOffsetPct: Int = 0,
)

data class CarSettingUi(
    val label: String,
    val value: String,
    val note: String? = null,
)

/** Comparación opcional entre el estado leído del R3 y el perfil propuesto. */
data class CarSettingComparisonUi(
    val label: String,
    val currentValue: String?,
    val proposedValue: String,
)

/** Una entrada del historial de ajustes propios de un coche (B7-7). */
data class CarMemoryEntryUi(
    val what: String,
    val whenLabel: String,
    val why: String,
    val symptomLabel: String? = null,
    val feedbackLabel: String? = null,
    val undone: Boolean = false,
)

/**
 * Memoria de un coche para el detalle: resumen de ajustes propios e
 * historial. La pantalla solo pinta; aplicar/deshacer lo hace el
 * coordinador vía SafeApply.
 */
data class CarMemoryUi(
    /** «amortiguación +5, fricción -5»; vacío = perfil original. */
    val summary: String = "",
    val entries: List<CarMemoryEntryUi> = emptyList(),
    /** Hay un último ajuste de síntomas que deshacer. */
    val canUndoLast: Boolean = false,
    /** Se puede pedir feedback del último ajuste aplicado. */
    val canGiveFeedback: Boolean = false,
) {
    val isOriginal: Boolean get() = summary.isBlank() && entries.isEmpty()
}

enum class CarGameFilter(val label: String) {
    ALL("Todos"),
    ASSETTO_CORSA("Assetto Corsa"),
    COMPETIZIONE("Competizione"),
    FAVORITES("Favoritos"),
    RECENT("Recientes"),
}

enum class CarSort(val label: String) {
    NAME("Nombre"),
    CLASS("Clase"),
    RECENT("Recientes"),
}

/** Normaliza para buscar sin acentos ni mayúsculas: «Huracan» encuentra «Huracán». */
fun normalizeCarSearchText(text: String): String =
    Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()

/**
 * Filtrado puro y comprobable de la lista de coches.
 *
 * La búsqueda exige que aparezcan todas las palabras escritas, en cualquier
 * orden, en nombre, juego, clase, contenido o alias. Así «911 competizione»
 * y «competizione 911» funcionan igual sin adivinar un coche concreto.
 */
fun filterCars(
    cars: List<CarUiItem>,
    query: String,
    gameFilter: CarGameFilter,
    carClass: String?,
    sort: CarSort,
): List<CarUiItem> {
    val words = normalizeCarSearchText(query).split(' ').filter { it.isNotBlank() }

    val filtered = cars.filter { car ->
        val matchesFilter = when (gameFilter) {
            CarGameFilter.ALL -> true
            CarGameFilter.ASSETTO_CORSA ->
                normalizeCarSearchText(car.game) == "assetto corsa"
            CarGameFilter.COMPETIZIONE ->
                normalizeCarSearchText(car.game).contains("competizione")
            CarGameFilter.FAVORITES -> car.isFavorite
            CarGameFilter.RECENT -> car.isRecent
        }
        val matchesClass = carClass == null || car.carClass == carClass
        val haystack = normalizeCarSearchText(
            buildString {
                append(car.name).append(' ')
                append(car.game).append(' ')
                append(car.carClass).append(' ')
                append(car.content.orEmpty()).append(' ')
                append(car.aliases.joinToString(" "))
            },
        )
        matchesFilter && matchesClass && words.all { it in haystack }
    }

    return when (sort) {
        CarSort.NAME -> filtered.sortedWith(
            compareByDescending<CarUiItem> { it.isFavorite }
                .thenByDescending { it.isRecent }
                .thenBy { normalizeCarSearchText(it.name) },
        )
        CarSort.CLASS -> filtered.sortedWith(
            compareBy<CarUiItem> { normalizeCarSearchText(it.carClass) }
                .thenBy { normalizeCarSearchText(it.name) },
        )
        CarSort.RECENT -> filtered.sortedWith(
            compareByDescending<CarUiItem> { it.isRecent }
                .thenByDescending { it.isFavorite }
                .thenBy { normalizeCarSearchText(it.name) },
        )
    }
}

@Composable
fun CarsScreen(
    cars: List<CarUiItem>,
    onCarClick: (CarUiItem) -> Unit,
    onToggleFavorite: (CarUiItem) -> Unit,
    modifier: Modifier = Modifier,
    /** Elevado por el coordinador para no perder el scroll al volver del detalle. */
    listState: LazyListState? = null,
) {
    val lazyListState = listState ?: rememberLazyListState()
    var query by rememberSaveable { mutableStateOf("") }
    var gameFilter by rememberSaveable { mutableStateOf(CarGameFilter.ALL) }
    var selectedClass by rememberSaveable { mutableStateOf<String?>(null) }
    var sort by rememberSaveable { mutableStateOf(CarSort.NAME) }

    // Descripciones/dificultad: se cargan una vez; si el asset aún no
    // existe o falla, la lista funciona igual sin ese dato.
    val descriptions = rememberCarDescriptions()
    val classes = remember(cars) {
        cars.map { it.carClass }.distinct().sortedBy { normalizeCarSearchText(it) }
    }
    val visibleCars = remember(cars, query, gameFilter, selectedClass, sort) {
        filterCars(cars, query, gameFilter, selectedClass, sort)
    }

    LazyColumn(
        state = lazyListState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      item(key = "cabecera") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                t("Coches"),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                "${visibleCars.size}" + t(" de ") + "${cars.size}" + t(" coches"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(t("Buscar marca, modelo o alias")) },
                placeholder = { Text(t("Por ejemplo: Porsche 911 Competizione")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        TextButton(
                            onClick = { query = "" },
                            modifier = Modifier.semantics {
                                contentDescription = t("Limpiar búsqueda")
                            }.heightIn(min = 48.dp),
                        ) { Text(t("Limpiar")) }
                    }
                },
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CarGameFilter.values().forEach { filter ->
                    SelectableChip(
                        label = filter.label,
                        selected = gameFilter == filter,
                        onClick = { gameFilter = filter },
                    )
                }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SelectableChip(
                    label = "Todas las clases",
                    selected = selectedClass == null,
                    onClick = { selectedClass = null },
                )
                classes.forEach { carClass ->
                    SelectableChip(
                        label = carClass,
                        selected = selectedClass == carClass,
                        onClick = {
                            selectedClass = if (selectedClass == carClass) null else carClass
                        },
                    )
                }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(t("Ordenar por"), style = MaterialTheme.typography.labelLarge)
                CarSort.values().forEach { option ->
                    SelectableChip(
                        label = option.label,
                        selected = sort == option,
                        onClick = { sort = option },
                    )
                }
            }
        }
      }

        if (visibleCars.isEmpty()) {
          item(key = "vacio") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    if (cars.isEmpty()) {
                        t("Todavía no hay coches cargados")
                    } else {
                        t("Ningún coche coincide")
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    when {
                        cars.isEmpty() ->
                            t("Espera a que carguen los perfiles; si el aviso de ") +
                                t("arriba marca un error, los datos no se han ") +
                                t("podido leer y no hay nada que buscar todavía.")
                        gameFilter == CarGameFilter.FAVORITES && query.isBlank() ->
                            t("Sin favoritos todavía. Marca un coche como favorito para encontrarlo rápido.")
                        gameFilter == CarGameFilter.RECENT && query.isBlank() ->
                            t("Sin coches recientes. Los coches que apliques aparecerán aquí.")
                        else ->
                            t("Prueba con la marca, parte del modelo o quita algún filtro.")
                    },
                )
                if (cars.isNotEmpty()) {
                    OutlinedButton(
modifier = Modifier.heightIn(min = 48.dp),
                        onClick = {
                            query = ""
                            gameFilter = CarGameFilter.ALL
                            selectedClass = null
                        },
                    ) {
                        Text(t("Limpiar filtros"))
                    }
                }
            }
          }
        } else {
                items(
                    visibleCars,
                    key = { it.id },
                    contentType = { "coche" },
                ) { car ->
                    CarRow(
                        car = car,
                        description = descriptions.forCar(car),
                        onClick = { onCarClick(car) },
                        onToggleFavorite = { onToggleFavorite(car) },
                    )
                }
        }
    }
}

@Composable
private fun CarRow(
    car: CarUiItem,
    description: CarDescription?,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val difficulty = difficultyLabel(description?.dificultad?.toString())
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = t("Ver detalle de ") + car.name,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                contentDescription =
                    car.name + ", " + car.game + t(", clase ") +
                        t(car.carClass) + ", " +
                        t("giro total ") + "${car.lockDegreesTotal}" +
                        t(" grados, ") + t("dureza ") + t(car.effortLabel) +
                        (difficulty?.let { t(", dificultad ") + it.lowercase() } ?: "") +
                        if (car.isFavorite) t(", favorito") else ""
            },
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 12.dp, end = 4.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Miniatura pequeña y fija: la LazyColumn solo compone las
            // filas visibles, así que no ralentiza la lista de 232.
            CarThumbnail(
                car.game,
                car.carClass,
                car.name,
                Modifier
                    .size(width = 84.dp, height = 60.dp)
                    .clip(RoundedCornerShape(12.dp)),
                false,
                decorative = true,
                profileId = car.id,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    car.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    shortGameCode(car) + t(" · Clase ") + t(car.carClass) +
                        (car.content?.let { " · " + t(it) } ?: ""),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    t("Giro ") + "${car.lockDegreesTotal}°" + t(" · Dureza ") +
                        t(car.effortLabel) +
                        (difficulty?.let { t(" · Dificultad ") + it.lowercase() } ?: "") +
                        if (car.lockConfidence.equals("baja", ignoreCase = true)) {
                            t(" · Ángulo estimado")
                        } else {
                            ""
                        },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (car.isRecent) {
                    Text(
                        t("Usado recientemente"),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            TextButton(
                onClick = onToggleFavorite,
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics {
                        contentDescription = if (car.isFavorite) {
                            t("Quitar ") + car.name + t(" de favoritos")
                        } else {
                            t("Guardar ") + car.name + t(" como favorito")
                        }
                    }.heightIn(min = 48.dp),
            ) {
                Text(
                    text = if (car.isFavorite) "★" else "☆",
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
        }
    }
}

/**
 * Detalle de coche con aplicación del perfil al R3.
 *
 * Esta pantalla **no escribe BLE**: solo muestra el [applyPlan] que el
 * coordinador calculó desde el snapshot leído y expone callbacks.
 * Flujo que debe cablear el coordinador:
 *  1. Con [canApplyProfile] y sin plan, «Aplicar perfil al R3» llama a
 *     [onApplyProfile]: ahí se lee el snapshot (crudo) y se construye el
 *     plan con `ProfileApplyPlanner.planForCarProfile`.
 *  2. Con plan, el botón abre la confirmación con el diff y la guía en
 *     juego; confirmar llama a [onConfirmApplyPlan] con ese plan (si es
 *     null, se cae a [onApplyProfile] por compatibilidad).
 *  3. El coordinador ejecuta los cambios en orden, verificando cada
 *     escritura **releyendo** (sin ack espejo), y refleja el desenlace
 *     en [applyResultText] y [isApplying].
 *  4. Tras aplicar, [canUndo] muestra «Deshacer», que llama a
 *     [onUndoApply]: el coordinador aplica `plan.planDeshacer(...)`.
 */
@Composable
fun CarDetailScreen(
    car: CarUiItem,
    onBack: () -> Unit,
    onToggleFavorite: (CarUiItem) -> Unit,
    onApplyProfile: (CarUiItem) -> Unit,
    onSofter: (CarUiItem) -> Unit,
    onHarder: (CarUiItem) -> Unit,
    onResetHardness: (CarUiItem) -> Unit,
    modifier: Modifier = Modifier,
    canApplyProfile: Boolean = false,
    applyBlockedReason: String? =
        "Modo solo lectura: puedes consultar el perfil, pero la app no escribirá ajustes.",
    currentComparisons: List<CarSettingComparisonUi> = emptyList(),
    /** Plan ya calculado contra el snapshot leído; null = aún sin leer. */
    applyPlan: ProfileApplyPlan? = null,
    /** Confirmación del plan mostrado; null = usar [onApplyProfile]. */
    onConfirmApplyPlan: ((ProfileApplyPlan) -> Unit)? = null,
    /** Deshacer la última aplicación (restaurar el snapshot). */
    onUndoApply: () -> Unit = {},
    canUndo: Boolean = false,
    isApplying: Boolean = false,
    /** Estado/resultado de la aplicación, en texto para Alberto. */
    applyResultText: String? = null,
    /** Ajustes propios guardados para este coche (B7-7); null = sin memoria. */
    carMemory: CarMemoryUi? = null,
    /** Deshacer el último ajuste de síntomas (memoria + R3 si conectado). */
    onUndoLastMemoryAdjustment: () -> Unit = {},
    /** Restablecer el coche a su perfil original (con confirmación aquí). */
    onResetCarMemory: () -> Unit = {},
    /** Feedback del último ajuste: "FUNCIONO" / "NO_FUNCIONO" / "IGUAL" / "PEOR". */
    onMemoryFeedback: (String) -> Unit = {},
) {
    val isCompetizione = normalizeCarSearchText(car.game).contains("competizione")
    var showApplyConfirmation by rememberSaveable(car.id) { mutableStateOf(false) }
    // Descripción/dificultad cargadas una vez; sin asset, detalle normal.
    val descriptions = rememberCarDescriptions()
    val description = remember(descriptions, car.id) { descriptions.forCar(car) }
    val descriptionText = description?.descripcion?.toString()?.trim()
        ?.takeIf { it.isNotBlank() }
    val difficulty = difficultyLabel(description?.dificultad?.toString())
    val suggestedGainPct = remember(car.id, car.inGameSettings) {
        suggestedGainPercent(car)
    }
    val mozaFfb = remember(car.id, car.mozaSettings) {
        car.mozaSettings.firstOrNull {
            normalizeCarSearchText(it.label).contains("ffb")
        }?.value
    }
    val alreadyMatches = applyPlan?.let { it.esVacio && it.completo } == true

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = onBack) { Text(t("‹ Volver")) }
            TextButton(
                onClick = { onToggleFavorite(car) },
                modifier = Modifier.weight(1f).semantics {
                    contentDescription = if (car.isFavorite) {
                        t("Quitar ") + car.name + t(" de favoritos")
                    } else {
                        t("Guardar ") + car.name + t(" como favorito")
                    }
                }.heightIn(min = 48.dp),
            ) {
                Text(
                    if (car.isFavorite) t("★ Favorito") else t("☆ Favorito"),
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.End,
                )
            }
        }

        CarThumbnail(
            car.game,
            car.carClass,
            car.name,
            Modifier
                .fillMaxWidth()
                .height(190.dp)
                .clip(RoundedCornerShape(16.dp)),
            true,
            profileId = car.id,
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                car.name,
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                car.game + t(" · Clase ") + t(car.carClass) +
                    (car.content?.let { " · " + t(it) } ?: ""),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (difficulty != null) {
                DifficultyChip(difficulty)
            }
            if (descriptionText != null) {
                // Ya cargada en el idioma activo (descripciones-en en English):
                // pasarla por t() la estropearía (p. ej. "no" -> "not").
                Text(descriptionText, style = MaterialTheme.typography.bodyLarge)
            }
        }

        DetailSection(title = "Datos clave") {
            KeyDataGrid(
                listOf(
                    KeyDatum(
                        label = "Juego",
                        value = shortGameCode(car),
                        sub = car.game,
                    ),
                    KeyDatum(
                        label = "Clase",
                        value = t(car.carClass),
                        sub = car.content?.let { t(it) },
                    ),
                    KeyDatum(
                        label = "Ángulo total",
                        value = "${car.lockDegreesTotal}°",
                        sub = if (car.lockConfidence.equals("baja", ignoreCase = true)) {
                            t("Ángulo estimado")
                        } else {
                            t("Confianza ") +
                                t(car.lockConfidence.replace('_', ' '))
                        },
                    ),
                    KeyDatum(
                        label = "Ángulo a aplicar",
                        value = "${car.appliedDegreesTotal}°",
                        sub = when {
                            isCompetizione -> t("Base y juego a 900°")
                            car.lockDegreesTotal > 900 -> t("Capado a 900° por seguridad")
                            else -> t("Giro del coche")
                        },
                    ),
                    KeyDatum(
                        label = "Esfuerzo",
                        value = t(car.effortLabel)
                            .replaceFirstChar { it.uppercase() },
                        sub = effortDots(car.effortLevel1To6) +
                            "  " + t("nivel ") +
                            "${car.effortLevel1To6.coerceIn(1, 6)}" + t(" de 6"),
                    ),
                    KeyDatum(
                        label = "FFB / ganancia sugerida",
                        value = listOfNotNull(
                            mozaFfb?.let { t("Base ") + it },
                            suggestedGainPct?.let { t("Juego ") + "$it %" },
                        ).joinToString(" · ").ifBlank { t("Ver guía del juego") },
                        sub = if (car.userHardnessOffsetPct != 0 && suggestedGainPct != null) {
                            t("Con tu ajuste: ") +
                                "${(suggestedGainPct + car.userHardnessOffsetPct).coerceIn(0, 100)}" +
                                t(" % en el juego")
                        } else {
                            t("La dureza vive en la ganancia del juego")
                        },
                    ),
                ),
            )
            if (car.lockDegreesTotal > 900 && !isCompetizione) {
                NoticeText(
                    t("Se aplicará 900° como máximo hasta validar en tu Xbox que un giro ") +
                        t("mayor mantiene la relación 1:1. El dato completo del coche es ") +
                        "${car.lockDegreesTotal}°.",
                )
            }
            NoticeText(
                if (isCompetizione) {
                    t("En Competizione deja la base y el juego a 900°; el juego aplicará ") +
                        t("el tope de este coche (") + "${car.lockDegreesTotal}°)."
                } else {
                    t("En Assetto Corsa se propone el giro del coche con el límite seguro ") +
                        t("indicado. Comprueba la relación 1:1 antes de salir a pista.")
                },
            )
            DetailLine("Confianza del ángulo", confidenceText(car.lockConfidence))
            if (car.explanationEs.isNotBlank()) {
                Text(
                    t("Base del perfil: ") + tDyn(car.explanationEs),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Aplicar/deshacer arriba y bien visibles, sin tapar la navegación:
        // la confirmación con el diff exacto sigue saliendo antes de escribir.
        DetailSection(title = "Aplicar a tu R3", highlight = true) {
            Text(
                t("Aplica el ángulo y el FFB de este perfil a la base. Antes verás ") +
                    t("las diferencias exactas y podrás cancelar; después, deshacerlo."),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (!canApplyProfile && !applyBlockedReason.isNullOrBlank()) {
                NoticeText(tDyn(applyBlockedReason))
            }
            if (canApplyProfile && applyPlan == null) {
                NoticeText(
                    t("Al pulsar se leerá primero tu R3 y verás las diferencias ") +
                        t("exactas antes de confirmar. No se escribe nada sin tu confirmación."),
                )
            }
            if (alreadyMatches) {
                NoticeText(t("Tu R3 ya coincide con este perfil: no hay nada que aplicar."))
            }
            Button(
                onClick = {
                    if (applyPlan == null) onApplyProfile(car)
                    else showApplyConfirmation = true
                },
                enabled = canApplyProfile && !isApplying && !alreadyMatches,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                Text(
                    when {
                        isApplying -> t("Aplicando y verificando por lectura…")
                        alreadyMatches -> t("Ya aplicado en tu R3")
                        else -> t("Aplicar perfil al R3")
                    },
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            if (canUndo) {
                OutlinedButton(
                    onClick = onUndoApply,
                    enabled = !isApplying,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    Text(
                        t("Deshacer última aplicación"),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
            if (!applyResultText.isNullOrBlank()) {
                Text(
                    tDyn(applyResultText),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics {
                        liveRegion = LiveRegionMode.Polite
                    },
                )
            }
        }

        DetailSection(title = "Dureza para este coche") {
            Text(
                if (car.userHardnessOffsetPct == 0) {
                    t("Perfil recomendado")
                } else {
                    t("Tu ajuste: ") + signedPct(car.userHardnessOffsetPct) +
                        t(" frente al recomendado")
                },
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                t("«Más duro» y «más blando» guardan tu preferencia para este coche. ") +
                    t("No cambian la dureza física de los pedales."),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onSofter(car) },
                    enabled = car.userHardnessOffsetPct > -30,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(t("Más blando"))
                }
                OutlinedButton(
                    onClick = { onHarder(car) },
                    enabled = car.userHardnessOffsetPct < 20,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(t("Más duro"))
                }
            }
            when {
                car.userHardnessOffsetPct >= 20 -> NoticeText(
                    t("Ya estás en el máximo seguro de dureza para este perfil. No se ha subido más."),
                )
                car.userHardnessOffsetPct <= -30 -> NoticeText(
                    t("Ya estás en el mínimo seguro de dureza para este perfil. No se ha bajado más."),
                )
            }
            if (car.userHardnessOffsetPct != 0) {
                TextButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = { onResetHardness(car) }) {
                    Text(t("Restablecer mi ajuste"))
                }
            }
        }

        DetailSection(title = "Perfil para tu Moza") {
            Text(
                t("Esto es lo que la app escribirá en la base al aplicar el perfil. ") +
                    t("Antes verás las diferencias exactas frente a tu R3, podrás ") +
                    t("cancelar y, después, deshacerlo. El filtro y la sensibilidad ") +
                    t("de carretera no se aplican: siguen sin confirmar."),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (car.mozaSettings.isEmpty()) {
                Text(t("Sin ajustes Moza cargados para este coche."))
            } else {
                car.mozaSettings.forEach { setting -> SettingLine(setting) }
            }
        }

        DetailSection(title = "Ajustes dentro del juego") {
            NoticeText(t("Ponlos en el juego; la app no puede cambiarlos en Xbox."))
            if (car.inGameSettings.isEmpty()) {
                Text(t("Sin ajustes del juego cargados para este coche."))
            } else {
                car.inGameSettings.forEach { setting -> SettingLine(setting) }
            }
        }

        DetailSection(title = "Cambios frente a tu estado actual") {
            if (currentComparisons.isEmpty()) {
                Text(t("Pulsa «Aplicar perfil al R3» para leer tu R3 y ver las diferencias exactas antes de confirmar."))
            } else {
                currentComparisons.forEach { comparison ->
                    DetailLine(
                        label = comparison.label,
                        value = (comparison.currentValue?.let { tDyn(it) }
                            ?: t("Sin leer")) + " → " +
                            tDyn(comparison.proposedValue),
                    )
                }
            }
        }

        if (carMemory != null && !carMemory.isOriginal) {
            CarMemorySection(
                carId = car.id,
                memory = carMemory,
                onUndoLast = onUndoLastMemoryAdjustment,
                onReset = onResetCarMemory,
                onFeedback = onMemoryFeedback,
            )
        }

        Spacer(Modifier.height(8.dp))
    }

    if (showApplyConfirmation && applyPlan != null) {
        ApplyPlanConfirmationDialog(
            plan = applyPlan,
            onDismiss = { showApplyConfirmation = false },
            onConfirm = {
                showApplyConfirmation = false
                if (onConfirmApplyPlan != null) onConfirmApplyPlan(applyPlan)
                else onApplyProfile(car)
            },
        )
    }
}

/**
 * «Tus ajustes para este coche» (B7-7): plegable y al final del detalle
 * para no sobrecargar. Muestra qué se cambió, cuándo, por qué y el
 * feedback, con deshacer el último ajuste y restablecer a original.
 * No escribe nada: entrega callbacks al coordinador.
 */
@Composable
private fun CarMemorySection(
    carId: String,
    memory: CarMemoryUi,
    onUndoLast: () -> Unit,
    onReset: () -> Unit,
    onFeedback: (String) -> Unit,
) {
    var expanded by rememberSaveable(carId) { mutableStateOf(false) }
    var showResetConfirm by rememberSaveable(carId) { mutableStateOf(false) }
    DetailSection(title = "Tus ajustes para este coche") {
        Text(
            if (memory.summary.isBlank()) {
                t("Sin ajustes propios activos; queda el historial.")
            } else {
                t("Con tus ajustes: ") + tDyn(memory.summary) +
                    t(". Se suman al perfil ") + t("cada vez que lo aplicas.")
            },
            style = MaterialTheme.typography.bodyLarge,
        )
        TextButton(
            onClick = { expanded = !expanded },
            modifier = Modifier.sizeIn(minHeight = 48.dp),
        ) {
            Text(if (expanded) t("Ocultar historial") else t("Ver historial"))
        }
        if (expanded) {
            if (memory.entries.isEmpty()) {
                Text(
                    t("Todavía no hay cambios guardados para este coche."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            memory.entries.forEach { entry ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        tDyn(entry.what) + if (entry.undone) t(" (deshecho)") else "",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        listOfNotNull(
                            enDateLabel(entry.whenLabel),
                            entry.symptomLabel?.let { t(it) },
                            entry.feedbackLabel?.let { t("Tu respuesta: ") + t(it) },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (entry.why.isNotBlank()) {
                        Text(
                            tDyn(entry.why),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (memory.canGiveFeedback) {
                Text(
                    t("¿Cómo fue el último ajuste?"),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onFeedback("FUNCIONO") },
                        modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp)
                            .semantics {
                                contentDescription =
                                    t("El último ajuste funcionó")
                            },
                    ) { Text(t("Funcionó")) }
                    OutlinedButton(
                        onClick = { onFeedback("IGUAL") },
                        modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp)
                            .semantics {
                                contentDescription =
                                    t("El último ajuste igual")
                            },
                    ) { Text(t("Igual")) }
                    OutlinedButton(
                        onClick = { onFeedback("NO_FUNCIONO") },
                        modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp)
                            .semantics {
                                contentDescription =
                                    t("El último ajuste no funcionó")
                            },
                    ) { Text(t("No funcionó")) }
                    OutlinedButton(
                        onClick = { onFeedback("PEOR") },
                        modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp)
                            .semantics {
                                contentDescription =
                                    t("El último ajuste fue a peor")
                            },
                    ) { Text(t("Peor")) }
                }
            }
            if (memory.canUndoLast) {
                OutlinedButton(
                    onClick = onUndoLast,
                    modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 52.dp),
                ) { Text(t("Deshacer último ajuste")) }
            }
            TextButton(
                onClick = { showResetConfirm = true },
                modifier = Modifier.sizeIn(minHeight = 48.dp),
            ) { Text(t("Restablecer a perfil original")) }
        }
    }
    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text(t("¿Restablecer a perfil original?")) },
            text = {
                Text(
                    t("Se borran tus ajustes guardados y el historial de este ") +
                        t("coche. Si tu R3 está conectado, también se deshacen ") +
                        t("esos ajustes en la base, con verificación por lectura."),
                )
            },
            confirmButton = {
                Button(
modifier = Modifier.heightIn(min = 48.dp),onClick = {
                    showResetConfirm = false
                    onReset()
                }) { Text(t("Restablecer")) }
            },
            dismissButton = {
                TextButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = { showResetConfirm = false }) {
                    Text(t("Cancelar"))
                }
            },
        )
    }
}

/**
 * Confirmación previa a escribir: diff exacto (pantalla y crudo), lo que
 * no se aplicará y la guía de ajustes dentro del juego. Confirmar no
 * escribe aquí: entrega el plan al coordinador vía callback.
 */
@Composable
private fun ApplyPlanConfirmationDialog(
    plan: ProfileApplyPlan,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Aplicar al R3: ") + tDyn(plan.tituloEs)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (plan.cambios.isEmpty()) {
                    Text(t("Sin cambios: tu R3 ya coincide con el destino."))
                } else {
                    Text(
                        (if (plan.cambios.size == 1) {
                            t("Se cambiará 1 ajuste, en este orden. ")
                        } else {
                            t("Se cambiarán ") + "${plan.cambios.size}" +
                                t(" ajustes, en este orden. ")
                        }) + t("Cada escritura se verificará releyendo el valor."),
                        fontWeight = FontWeight.SemiBold,
                    )
                    plan.cambios.forEach { cambio ->
                        Text(
                            "• " + t(cambio.nombreEs) + ": " +
                                "${cambio.valorUiAnterior} -> ${cambio.valorUi}" +
                                (if (cambio.unidadEs.isBlank()) "" else
                                    " " + t(cambio.unidadEs)) +
                                t(" (crudo ") +
                                "${cambio.valorCrudoAnterior} -> ${cambio.valorCrudo})",
                        )
                    }
                }
                if (plan.sinLectura.isNotEmpty()) {
                    Text(
                        t("Sin lectura previa (no se tocarán): ") +
                            plan.sinLectura.joinToString(", ") { t(it.nombreEs) },
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (plan.excluidos.isNotEmpty()) {
                    Text(t("No se aplicará:"), fontWeight = FontWeight.SemiBold)
                    plan.excluidos.forEach { excluido ->
                        Text("• " + tDyn(excluido.nombreEs) + ": " + tDyn(excluido.motivoEs))
                    }
                }
                if (plan.guiaEnJuegoEs.isNotEmpty()) {
                    Text(t("Pon a mano en el juego:"), fontWeight = FontWeight.SemiBold)
                    plan.guiaEnJuegoEs.forEach { linea -> Text("• " + enDecimals(tDyn(linea))) }
                }
                plan.avisosEs.forEach { aviso -> NoticeText(tDyn(aviso)) }
                Text(
                    t("Se guarda el estado actual para poder deshacer. ") +
                        t("Volante quieto y sin partida en curso."),
                )
            }
        },
        confirmButton = {
            Button(
modifier = Modifier.heightIn(min = 48.dp),onClick = onConfirm, enabled = plan.cambios.isNotEmpty()) {
                Text(t("Aplicar al R3"))
            }
        },
        dismissButton = {
            TextButton(
modifier = Modifier.heightIn(min = 48.dp),onClick = onDismiss) { Text(t("Cancelar")) }
        },
    )
}

@Composable
private fun DetailSection(
    title: String,
    highlight: Boolean = false,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = if (highlight) {
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        } else {
            CardDefaults.cardColors()
        },
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                t(title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() },
            )
            content()
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            t(label),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(16.dp))
        Text(
            value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun SettingLine(setting: CarSettingUi) {
    // La guía en juego llega como líneas con la misma etiqueta repetida
    // («En el juego»): se muestran como viñetas, sin repetir la etiqueta.
    if (setting.label.equals("En el juego", ignoreCase = true)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("•", style = MaterialTheme.typography.bodyLarge)
            Text(
                enDecimals(tDyn(setting.value)),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        DetailLine(setting.label, enDecimals(tDyn(setting.value)))
        if (!setting.note.isNullOrBlank()) {
            Text(
                tDyn(setting.note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NoticeText(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                MaterialTheme.colorScheme.surfaceVariant,
                RoundedCornerShape(10.dp),
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SelectableChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val chipModifier = Modifier.semantics { this.selected = selected }
    if (selected) {
        Button(
            onClick = onClick,
            modifier = chipModifier.heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 14.dp),
        ) {
            Text(t(label))
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = chipModifier.heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 14.dp),
        ) {
            Text(t(label))
        }
    }
}

/**
 * Descripciones y dificultad por coche (asset descripciones-v1.csv vía
 * [CarDescriptions]). Se cargan una sola vez por pantalla con remember y
 * cualquier fallo (asset ausente, formato) deja el mapa vacío: lista y
 * detalle siguen funcionando sin descripción ni chip.
 */
@Composable
private fun rememberCarDescriptions(): CarDescriptionIndex {
    val context = LocalContext.current
    val english = com.alberto.mozar3.ui.strings.UiLanguage.current == com.alberto.mozar3.voice.VoiceLanguage.EN
    return remember(context, english) {
        val loaded = runCatching { CarDescriptions.load(context, english) }
            .getOrDefault(emptyMap())
        CarDescriptionIndex(loaded)
    }
}

/**
 * Índice tolerante a la clave del mapa: prueba el id del perfil, el nombre
 * y variantes normalizadas (sin acentos/mayúsculas, con código de juego),
 * en ese orden. Así un cambio de clave no rompe la UI.
 */
private class CarDescriptionIndex(
    private val exact: Map<String, CarDescription>,
) {
    private val normalized: Map<String, CarDescription> =
        exact.entries.associate { normalizeCarSearchText(it.key) to it.value }

    fun forCar(car: CarUiItem): CarDescription? {
        exact[car.id]?.let { return it }
        exact[car.name]?.let { return it }
        val code = shortGameCode(car)
        val candidates = listOf(
            car.id,
            car.name,
            car.id.substringAfter(':'),
            "$code ${car.name}",
            "${car.game} ${car.name}",
            "${car.name} $code",
        )
        return candidates.firstNotNullOfOrNull {
            normalized[normalizeCarSearchText(it)]
        }
    }
}

/** Etiqueta canónica de dificultad, o null si no hay dato. */
private fun difficultyLabel(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val normalized = normalizeCarSearchText(value)
    return when {
        "dificil" in normalized || normalized == "alta" || normalized == "hard" -> t("Difícil")
        "facil" in normalized || normalized == "baja" || normalized == "easy" -> t("Fácil")
        "media" in normalized || "medio" in normalized || normalized == "medium" -> t("Media")
        else -> value.replaceFirstChar { it.uppercase() }
    }
}

/**
 * Chip de dificultad: color (verde/ámbar/rojo) **y** texto, nunca solo
 * color. Pares fondo/texto con contraste en tema claro y oscuro.
 */
@Composable
private fun DifficultyChip(label: String) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val (container, content) = when (label) {
        "Fácil", "Easy" -> if (dark) {
            Color(0xFF1E4620) to Color(0xFFCDEBCF)
        } else {
            Color(0xFFDFF2E1) to Color(0xFF14532D)
        }
        "Media", "Medium" -> if (dark) {
            Color(0xFF5C4300) to Color(0xFFFFE1A8)
        } else {
            Color(0xFFFDE8B0) to Color(0xFF6B4A00)
        }
        "Difícil", "Hard" -> if (dark) {
            Color(0xFF5F2120) to Color(0xFFFFDAD6)
        } else {
            Color(0xFFFADBD8) to Color(0xFF8B1A1A)
        }
        else -> MaterialTheme.colorScheme.surfaceVariant to
            MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = container,
        contentColor = content,
        modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = t("Dificultad ") + label.lowercase()
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .background(content, CircleShape),
            )
            Text(
                t("Dificultad: ") + label,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

private data class KeyDatum(
    val label: String,
    val value: String,
    val sub: String? = null,
)

/** Rejilla ligera de datos clave: dos celdas por fila. */
@Composable
private fun KeyDataGrid(data: List<KeyDatum>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        data.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { datum ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(12.dp),
                            )
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            t(datum.label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            datum.value,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (!datum.sub.isNullOrBlank()) {
                            Text(
                                datum.sub,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (row.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** Código corto del juego para filas y celdas: AC / ACC. */
private fun shortGameCode(car: CarUiItem): String {
    val game = normalizeCarSearchText(car.game)
    return when {
        "competizione" in game -> "ACC"
        game == "assetto corsa" -> "AC"
        else -> car.game
    }
}

private fun effortDots(level1To6: Int): String {
    val level = level1To6.coerceIn(1, 6)
    return "●".repeat(level) + "○".repeat(6 - level)
}

/**
 * Ganancia sugerida en el juego, leída de la guía ya existente
 * («Gain 65 %.» en ACC, «Force Feedback 65 %.» en AC). Sin dato, null.
 */
private fun suggestedGainPercent(car: CarUiItem): Int? {
    val pattern = Regex("""(?:Gain|Force Feedback)\s+(\d{1,3})\s*%""")
    return car.inGameSettings.firstNotNullOfOrNull { setting ->
        pattern.find(setting.value)?.groupValues?.get(1)?.toIntOrNull()
    }?.takeIf { it in 0..100 }
}

internal fun confidenceText(confidence: String): String = when (
    normalizeCarSearchText(confidence)
) {
    "alta" -> t("Alta · ángulo con fuente por coche")
    "media" -> t("Media · ángulo con fuente comunitaria por modelo")
    "media corroborada" ->
        t("Media corroborada · ángulo confirmado por más de una fuente")
    "baja" -> t("Baja · ángulo estimado por clase; puede necesitar ajuste")
    else -> confidence.replace('_', ' ').ifBlank { t("Sin indicar") }
        .let { if (it == t("Sin indicar")) it else t(it) }
}

/**
 * Texto dinámico en español que llega ya compuesto (resultado de aplicar,
 * memoria, guía en juego, plan): [t] solo sustituye fragmentos de 12+
 * caracteres y las claves con plantilla nunca casan, así que aquí se
 * aplican los fragmentos del diccionario de coches, del más largo al más
 * corto, y [t] remata lo que quede. Nombres de coche intactos.
 */
private fun tDyn(spanish: String): String {
    if (UiLanguage.current != VoiceLanguage.EN || spanish.isBlank()) return spanish
    var out = spanish
    for ((es, en) in EnDictCarsVoice.map.entries
        .filter { it.key.length >= 4 && !it.key.contains("\${") }
        .sortedByDescending { it.key.length }) {
        if (out.contains(es)) out = out.replace(es, en)
    }
    // Solo si queda español reconocible se cae a t(): su traductor por
    // palabras estropearía el inglés ya traducido ("a" -> "to",
    // "no" -> "not").
    val quedaEspanol = Regex(
        "[áéíóúñ¡¿]|\\b(el|la|los|las|de|del|para|con|sin|que|por|" +
            "una|uno|este|esta|tu|tus|se|al|en)\\b",
    ).containsMatchIn(out)
    return if (quedaEspanol) t(out) else out
}

/** Fecha del historial («27 dic, 13:47»): mes en inglés en modo English. */
private fun enDateLabel(label: String): String {
    if (UiLanguage.current != VoiceLanguage.EN) return label
    val months = mapOf(
        "ene" to "Jan", "feb" to "Feb", "mar" to "Mar", "abr" to "Apr",
        "may" to "May", "jun" to "Jun", "jul" to "Jul", "ago" to "Aug",
        "sept" to "Sep", "sep" to "Sep", "oct" to "Oct", "nov" to "Nov",
        "dic" to "Dec",
    )
    var out = label
    for ((es, en) in months) out = out.replace(" $es", " $en")
    return out
}

/** Decimales con coma («1,50») a punto en modo English. */
private fun enDecimals(text: String): String =
    if (UiLanguage.current != VoiceLanguage.EN) text
    else text.replace(Regex("(\\d),(\\d)")) {
        "${it.groupValues[1]}.${it.groupValues[2]}"
    }

private fun signedPct(value: Int): String = if (value > 0) "+$value %" else "$value %"
