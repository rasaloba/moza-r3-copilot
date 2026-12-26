package com.alberto.mozar3.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlin.math.min

/**
 * Miniatura ilustrada de un coche: silueta vectorial propia dibujada con
 * [Canvas]/[Path], sin fotos, sin red y sin bitmaps (ligera para la lista de
 * 232 perfiles: solo se componen las filas visibles y cada dibujo son unas
 * pocas decenas de primitivas).
 *
 * La carrocería se deduce de [classCategory] (con matices por [carName]:
 * época en monoplazas, prototipo abierto/cerrado, SUV/hatch/sedán/roadster
 * en calle…) y el color, de la marca —con algún guiño de librea histórica
 * solo en color, sin logotipos— o de un hash estable del nombre si la marca
 * no está en la tabla.
 *
 * @param game juego del perfil («Assetto Corsa», «Assetto Corsa
 *   Competizione»…); solo desempata si la clase viene vacía.
 * @param classCategory clase del perfil tal como viene en los datos
 *   («GT3», «F1/monoplaza», «clásico», «copa monomarca»…).
 * @param carName nombre del coche; de él salen marca y variantes.
 * @param modifier si no fija tamaño, se usa 88×54 dp (176×104 dp en grande);
 *   si el llamante fija tamaño, manda el suyo y el coche se encaja centrado
 *   sin deformarse.
 * @param large versión de detalle (ficha): más tamaño por defecto y detalles
 *   finos (radios de llanta, difusor, línea de puerta).
 */
@Composable
fun CarThumbnail(
    game: String,
    classCategory: String,
    carName: String,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    /** En la lista la fila ya describe el coche: la miniatura no debe
     *  ser una parada extra de TalkBack por cada uno de los 232. */
    decorative: Boolean = false,
) {
    val spec = remember(game, classCategory, carName) {
        specFor(game, classCategory, carName)
    }
    val palette = remember(carName) { paletteFor(carName) }
    val surface = MaterialTheme.colorScheme.surfaceVariant
    val outline = MaterialTheme.colorScheme.onSurfaceVariant
    val description = remember(game, classCategory, carName) {
        buildString {
            append("Miniatura ilustrada")
            if (carName.isNotBlank()) append(" de ").append(carName)
            if (classCategory.isNotBlank()) append(", clase ").append(classCategory)
            if (game.isNotBlank()) append(", ").append(game)
        }
    }
    Canvas(
        modifier = modifier
            .size(if (large) 176.dp else 88.dp, if (large) 104.dp else 54.dp)
            .then(
                if (decorative) {
                    Modifier.clearAndSetSemantics { }
                } else {
                    Modifier.semantics {
                        role = Role.Image
                        contentDescription = description
                    }
                },
            ),
    ) {
        val g = Geom(size.width, size.height)
        val detail = large || size.minDimension > 240f
        // Todo el dibujo recortado al fondo redondeado (halo, humo, alas).
        val corner = CornerRadius(size.minDimension * 0.18f, size.minDimension * 0.18f)
        val clip = Path().apply {
            addRoundRect(RoundRect(0f, 0f, size.width, size.height, corner))
        }
        clipPath(clip) {
            drawBackground(g, palette, surface, outline)
            drawSilhouette(g, spec, palette, outline, detail)
        }
        drawRoundRect(
            color = outline.copy(alpha = 0.28f),
            cornerRadius = corner,
            style = Stroke(width = 0.9f * g.u),
        )
    }
}

// ---------------------------------------------------------------------------
// Clasificación: clase + nombre -> silueta
// ---------------------------------------------------------------------------

private enum class Silhouette {
    GT3, GT4, GT2, GTC, TCX,
    F1_VINTAGE, F1_SEVENTIES, F1_TURBO, F1_MODERN,
    PROTO_MODERN, PROTO_CLASSIC, PROTO_OPEN,
    CLASSIC_BOXY, CLASSIC_SLEEK, CLASSIC_ROADSTER,
    RALLY, DRIFT, KART,
    CUP_HATCH, CUP_COUPE, CUP_ROADSTER,
    TOURING, TRACKDAY, TRACKDAY_OPEN,
    SUPERCAR, STREET_COUPE, STREET_HATCH, STREET_SEDAN, STREET_SUV, STREET_ROADSTER,
}

private enum class Wing { NONE, LIP, SMALL, MEDIUM, LARGE, HUGE, RALLY_BOX }

private data class Spec(val silhouette: Silhouette, val wing: Wing)

private fun specFor(game: String, classCategory: String, carName: String): Spec {
    val c = normalize(classCategory)
    val n = normalize(carName)
    return when {
        "kart" in c || n.startsWith("kart") -> Spec(Silhouette.KART, Wing.NONE)
        "rally" in c -> Spec(Silhouette.RALLY, Wing.RALLY_BOX)
        "drift" in c -> Spec(Silhouette.DRIFT, Wing.HUGE)
        "f1" in c || "monoplaza" in c || "formula" in c -> f1Spec(n)
        "prototipo" in c || "lmp" in c || "lmh" in c || "hypercar" in c -> protoSpec(n)
        "tcx" in c -> Spec(Silhouette.TCX, Wing.SMALL)
        "gtc" in c -> Spec(Silhouette.GTC, Wing.MEDIUM)
        "gt3" in c -> Spec(Silhouette.GT3, Wing.LARGE)
        "gt4" in c ->
            if (isOpenTrackToy(n)) Spec(Silhouette.TRACKDAY_OPEN, Wing.MEDIUM)
            else Spec(Silhouette.GT4, Wing.MEDIUM)
        "gt2" in c || "gte" in c || "gt1" in c -> Spec(Silhouette.GT2, Wing.HUGE)
        "copa" in c || "cup" in c || "challenge" in c || "trofeo" in c -> cupSpec(n)
        "touring" in c || "tcr" in c || "turismo" in c ->
            Spec(Silhouette.TOURING, Wing.LARGE)
        "track" in c ->
            if (isOpenTrackToy(n)) Spec(Silhouette.TRACKDAY_OPEN, Wing.HUGE)
            else Spec(Silhouette.TRACKDAY, Wing.HUGE)
        "clasico" in c || "historico" in c || "classic" in c -> classicSpec(n)
        "supercoche" in c || "superdeportivo" in c || "hyper" in c ->
            Spec(Silhouette.SUPERCAR, Wing.LIP)
        // Sin clase: en ACC todo es GT; en el resto manda la carrocería.
        c.isBlank() && "competizione" in normalize(game) ->
            Spec(Silhouette.GT3, Wing.LARGE)
        else -> streetSpec(n)
    }
}

/** Época del monoplaza según el modelo: puro, años 70, turbo u moderno. */
private fun f1Spec(n: String): Spec = when {
    "250f" in n || "type 25" in n || "type 49" in n || "312/67" in n || "312 67" in n ->
        Spec(Silhouette.F1_VINTAGE, Wing.NONE)
    "312t" in n || "type 72" in n || "72d" in n ->
        Spec(Silhouette.F1_SEVENTIES, Wing.LARGE)
    "98t" in n -> Spec(Silhouette.F1_TURBO, Wing.HUGE)
    else -> Spec(Silhouette.F1_MODERN, Wing.LARGE)
}

private fun protoSpec(n: String): Spec = when {
    "spyder" in n || "spider" in n || "barchetta" in n ->
        Spec(Silhouette.PROTO_OPEN, if ("917" in n) Wing.HUGE else Wing.SMALL)
    "919" in n || "ts040" in n || "r18" in n || "praga" in n || "hyper" in n ->
        Spec(Silhouette.PROTO_MODERN, Wing.LARGE)
    else -> Spec(Silhouette.PROTO_CLASSIC, Wing.MEDIUM)
}

private fun cupSpec(n: String): Spec = when {
    "mx-5" in n || "miata" in n -> Spec(Silhouette.CUP_ROADSTER, Wing.SMALL)
    isHatchName(n) -> Spec(Silhouette.CUP_HATCH, Wing.SMALL)
    else -> Spec(Silhouette.CUP_COUPE, Wing.MEDIUM)
}

private fun classicSpec(n: String): Spec = when {
    "cobra" in n -> Spec(Silhouette.CLASSIC_ROADSTER, Wing.NONE)
    "250 gto" in n || "miura" in n || "stradale" in n || "carrera rsr" in n ->
        Spec(Silhouette.CLASSIC_SLEEK, Wing.NONE)
    else -> Spec(Silhouette.CLASSIC_BOXY, Wing.NONE)
}

private fun streetSpec(n: String): Spec = when {
    isSuvName(n) -> Spec(Silhouette.STREET_SUV, Wing.NONE)
    isHatchName(n) -> Spec(Silhouette.STREET_HATCH, Wing.NONE)
    isSedanName(n) -> Spec(Silhouette.STREET_SEDAN, Wing.NONE)
    isRoadsterName(n) -> Spec(Silhouette.STREET_ROADSTER, Wing.NONE)
    else -> Spec(Silhouette.STREET_COUPE, Wing.LIP)
}

private fun isOpenTrackToy(n: String): Boolean =
    "x-bow" in n || "2-eleven" in n || "3-eleven" in n || "atom" in n

private fun isSuvName(n: String): Boolean = listOf(
    "cayenne", "macan", "levante", "urus", "suv", "x5", "x6", "q7", "q8",
    "gle", "range rover", "tiguan",
).any { it in n }

private fun isHatchName(n: String): Boolean = listOf(
    "abarth 500", "mito", "giulietta", "audi s1", "golf", "focus", "hatch",
    "a45", "civic", "i30", "megane", "clio", "polo", "fiesta", "208 gti",
    "308 gti", "yaris", "mini cooper",
).any { it in n }

private fun isSedanName(n: String): Boolean = listOf(
    "panamera", "quattroporte", "giulia", "avant", "wagon", "estate",
    "sedan", "berlina", "model 3", "bmw m5", "rs6", "c63", "e63",
).any { it in n }

private fun isRoadsterName(n: String): Boolean = listOf(
    "boxster", "roadster", "spyder", "mx-5", "miata", "cabrio",
    "convertible", "bmw z4", "s2000", "slk", "slc",
).any { it in n }

/** Minúsculas sin acentos, para comparar clases y nombres sin sorpresas. */
private fun normalize(text: String): String = buildString(text.length) {
    for (ch in text.lowercase()) {
        append(
            when (ch) {
                'á', 'à', 'ä' -> 'a'
                'é', 'è', 'ë' -> 'e'
                'í', 'ì', 'ï' -> 'i'
                'ó', 'ò', 'ö' -> 'o'
                'ú', 'ù', 'ü' -> 'u'
                'ñ' -> 'n'
                else -> ch
            },
        )
    }
}

// ---------------------------------------------------------------------------
// Color por marca (y guiños de librea histórica solo en color)
// ---------------------------------------------------------------------------

private data class Palette(val body: Color, val accent: Color, val dark: Color)

private fun paletteFor(carName: String): Palette {
    val n = normalize(carName)
    fun p(body: Long, accent: Long, dark: Long = 0xFF1C1E22) =
        Palette(Color(body), Color(accent), Color(dark))
    return when {
        // Libreas históricas reconocibles solo por el color, sin logotipos.
        "787" in n -> p(0xFF1E7A46, 0xFFF2762E)                 // verde/naranja
        "917/30" in n -> p(0xFF1D4E9E, 0xFFF2C230)              // azul/amarillo
        "917" in n || "gt40" in n -> p(0xFF9CC8E8, 0xFFF2762E) // celeste/naranja
        "962" in n -> p(0xFF24478F, 0xFFFFFFFF)                 // azul/blanco
        "919" in n || "ts040" in n -> p(0xFFF4F4F2, 0xFFD21F2C) // blanco/rojo
        "r18" in n -> p(0xFFC9CCD1, 0xFFD21F2C)                 // plata/rojo
        "type 72" in n || "98t" in n -> p(0xFF17181C, 0xFFC9A227) // negro/dorado
        "type 25" in n || "type 49" in n -> p(0xFF14532D, 0xFFF2C230)
        "250f" in n -> p(0xFFC8102E, 0xFFFFFFFF)                 // rojo de época
        "sport quattro" in n -> p(0xFFF4F4F2, 0xFFD21F2C)
        "celica" in n -> p(0xFFF4F4F2, 0xFF1E7A46)
        "yellowbird" in n -> p(0xFFF2C230, 0xFF17181C)
        // Marcas.
        "ferrari" in n || "scuderia" in n -> p(0xFFC8102E, 0xFFFFFFFF, 0xFF5E0A18)
        "porsche" in n -> p(0xFFD7D9DC, 0xFF17181C)             // plata/negro
        "bmw" in n -> p(0xFF1D4E9E, 0xFFFFFFFF)                 // azul/blanco
        "audi" in n -> p(0xFF8E939B, 0xFFD21F2C)                // gris/rojo
        "mercedes" in n -> p(0xFFC9CCD1, 0xFF00A19A)            // plata/turquesa
        "mclaren" in n -> p(0xFFF2762E, 0xFF1B2A4A)             // naranja/azul oscuro
        "lamborghini" in n || "reiter" in n ->
            // Verde o amarillo según el modelo, estable entre recomposiciones.
            if (Math.floorMod(carName.hashCode(), 2) == 0) p(0xFF7AC74F, 0xFF17181C)
            else p(0xFFF2C230, 0xFF17181C)
        "lotus" in n -> p(0xFF14532D, 0xFFF2C230)               // verde/amarillo
        "alfa" in n -> p(0xFFA6192E, 0xFFFFFFFF)                // rojo/blanco
        "nissan" in n -> p(0xFFF4F4F2, 0xFFC8102E)              // blanco/rojo
        "toyota" in n -> p(0xFFF4F4F2, 0xFFD21F2C)
        "ford" in n || "shelby" in n -> p(0xFF1D4E9E, 0xFFFFFFFF)
        "maserati" in n -> p(0xFF24478F, 0xFFC9CCD1)
        "mazda" in n -> p(0xFF9E1B32, 0xFFFFFFFF)
        "chevrolet" in n || "corvette" in n || "camaro" in n ->
            p(0xFFF2C230, 0xFF17181C)
        "ktm" in n -> p(0xFFF2762E, 0xFF17181C)
        "pagani" in n -> p(0xFF3A3F46, 0xFF00A19A)
        "ruf" in n -> p(0xFF2E3238, 0xFFF2C230)
        "aston" in n || "bentley" in n || "jaguar" in n -> p(0xFF14532D, 0xFFC9CCD1)
        "honda" in n -> p(0xFFF4F4F2, 0xFFD21F2C)
        "lexus" in n -> p(0xFFF4F4F2, 0xFF1D4E9E)
        "alpine" in n -> p(0xFF1D6FB8, 0xFFFFFFFF)
        "abarth" in n -> p(0xFFF4F4F2, 0xFFC8102E)
        "ginetta" in n -> p(0xFFD21F2C, 0xFF17181C)
        "praga" in n -> p(0xFF2E3238, 0xFF00A19A)
        "tatuus" in n -> p(0xFF24478F, 0xFFF2762E)
        else -> fallbackPalette(carName)
    }
}

/** Marca desconocida: color estable derivado del nombre completo. */
private fun fallbackPalette(carName: String): Palette {
    val options = listOf(
        Palette(Color(0xFF1D6FB8), Color.White, Color(0xFF1C1E22)),
        Palette(Color(0xFFB02A30), Color.White, Color(0xFF1C1E22)),
        Palette(Color(0xFF1E7A46), Color(0xFFF2C230), Color(0xFF1C1E22)),
        Palette(Color(0xFFF2762E), Color(0xFF1B2A4A), Color(0xFF1C1E22)),
        Palette(Color(0xFF5B4B8A), Color.White, Color(0xFF1C1E22)),
        Palette(Color(0xFF0E7C86), Color.White, Color(0xFF1C1E22)),
        Palette(Color(0xFFC9A227), Color(0xFF17181C), Color(0xFF1C1E22)),
        Palette(Color(0xFF8E939B), Color(0xFF17181C), Color(0xFF1C1E22)),
    )
    return options[Math.floorMod(carName.hashCode(), options.size)]
}

// ---------------------------------------------------------------------------
// Geometría: lienzo lógico de 100×60 encajado y centrado en el tamaño real
// ---------------------------------------------------------------------------

private class Geom(width: Float, height: Float) {
    val scale: Float = min(width / 100f, height / 60f)
    private val ox: Float = (width - 100f * scale) / 2f
    private val oy: Float = (height - 60f * scale) / 2f

    /** Unidad de trazo proporcional al lienzo. */
    val u: Float get() = scale

    fun x(v: Float): Float = ox + v * scale
    fun y(v: Float): Float = oy + v * scale
    fun o(x: Float, y: Float): Offset = Offset(x(x), y(y))
    fun s(w: Float, h: Float): Size = Size(w * scale, h * scale)
    fun path(block: Path.(Geom) -> Unit): Path = Path().apply { block(this@Geom) }
}

private fun Path.move(g: Geom, x: Float, y: Float) = moveTo(g.x(x), g.y(y))
private fun Path.line(g: Geom, x: Float, y: Float) = lineTo(g.x(x), g.y(y))
private fun Path.quad(g: Geom, cx: Float, cy: Float, x: Float, y: Float) =
    quadraticBezierTo(g.x(cx), g.y(cy), g.x(x), g.y(y))

private fun Path.cubic(
    g: Geom,
    c1x: Float, c1y: Float,
    c2x: Float, c2y: Float,
    x: Float, y: Float,
) = cubicTo(g.x(c1x), g.y(c1y), g.x(c2x), g.y(c2y), g.x(x), g.y(y))

private val Tire = Color(0xFF16181A)
private val Rim = Color(0xFFB9BDC4)
private val Glass = Color(0xFF22303C)
private val Headlight = Color(0xFFFFE9A8)
private val Taillight = Color(0xFFD21F2C)

// ---------------------------------------------------------------------------
// Fondo suave redondeado + suelo
// ---------------------------------------------------------------------------

private fun DrawScope.drawBackground(
    g: Geom,
    palette: Palette,
    surface: Color,
    outline: Color,
) {
    val corner = CornerRadius(size.minDimension * 0.18f, size.minDimension * 0.18f)
    drawRoundRect(
        color = lerp(surface, palette.body, 0.16f),
        cornerRadius = corner,
    )
    // Halo suave del color de la marca, arriba a la derecha.
    drawCircle(
        color = palette.body.copy(alpha = 0.14f),
        radius = 26f * g.scale,
        center = g.o(88f, 6f),
    )
    // Sombra bajo el coche y línea de suelo.
    drawOval(
        color = Color.Black.copy(alpha = 0.16f),
        topLeft = g.o(6f, 50.5f),
        size = g.s(88f, 4.5f),
    )
    drawLine(
        color = outline.copy(alpha = 0.22f),
        start = g.o(4f, 53f),
        end = g.o(96f, 53f),
        strokeWidth = 0.8f * g.u,
    )
    // El borde se dibuja fuera del recorte, en CarThumbnail.
}

// ---------------------------------------------------------------------------
// Reparto por silueta
// ---------------------------------------------------------------------------

private fun DrawScope.drawSilhouette(
    g: Geom,
    spec: Spec,
    palette: Palette,
    outline: Color,
    detail: Boolean,
) {
    when (spec.silhouette) {
        Silhouette.KART -> drawKart(g, palette, outline, detail)
        Silhouette.F1_VINTAGE, Silhouette.F1_SEVENTIES,
        Silhouette.F1_TURBO, Silhouette.F1_MODERN ->
            drawOpenWheel(g, spec, palette, outline, detail)
        else -> drawClosedCar(g, spec, palette, outline, detail)
    }
}

/** Parámetros de perfil de un coche cerrado (o descapotable) de perfil. */
private data class ClosedParams(
    val noseY: Float,
    val hoodX: Float,
    val hoodY: Float,
    val roofFrontX: Float,
    val roofY: Float,
    val roofRearX: Float,
    val tailTopX: Float,
    val tailY: Float,
    val bottomY: Float = 46f,
    val glassRearX: Float = 0f, // 0 = roofRearX + 8
    val frontWheelX: Float = 24f,
    val rearWheelX: Float = 76f,
    val wheelR: Float = 6.2f,
    val rearWheelR: Float = 0f, // 0 = wheelR
)

private enum class Stripe { NONE, THIN, SIDE, BOLD }

private data class ClosedOptions(
    val splitter: Boolean = false,
    val diffuser: Boolean = false,
    val roundel: Boolean = false,
    val numberPanel: Boolean = false,
    val intake: Boolean = false,
    val stripe: Stripe = Stripe.NONE,
    val fin: Boolean = false,
    val openCockpit: Boolean = false,
    val classicLights: Boolean = false,
    val chrome: Boolean = false,
    val flares: Boolean = false,
    val cladding: Boolean = false,
    val roofRails: Boolean = false,
    val auxLights: Boolean = false,
    val mudFlaps: Boolean = false,
    val smoke: Boolean = false,
    val dust: Boolean = false,
    val banner: Boolean = false,
    val whitewall: Boolean = false,
)

private fun closedPreset(s: Silhouette): Pair<ClosedParams, ClosedOptions> = when (s) {
    Silhouette.GT3 -> ClosedParams(36f, 34f, 34f, 44f, 24f, 60f, 88f, 33f) to
        ClosedOptions(splitter = true, diffuser = true, numberPanel = true,
            intake = true, stripe = Stripe.SIDE, flares = true)
    Silhouette.GT4 -> ClosedParams(36.5f, 34f, 34.5f, 44f, 24.5f, 60f, 87f, 33.5f) to
        ClosedOptions(splitter = true, numberPanel = true, stripe = Stripe.SIDE)
    Silhouette.GT2 -> ClosedParams(35.5f, 33f, 33.5f, 43f, 23.5f, 59f, 89f, 32.5f,
        wheelR = 6.6f) to
        ClosedOptions(splitter = true, diffuser = true, numberPanel = true,
            intake = true, stripe = Stripe.BOLD, flares = true)
    Silhouette.GTC -> ClosedParams(36f, 35f, 34f, 43f, 24f, 58f, 88f, 33f) to
        ClosedOptions(splitter = true, roundel = true, intake = true,
            stripe = Stripe.BOLD)
    Silhouette.TCX -> ClosedParams(36.5f, 33f, 34.5f, 42f, 24.5f, 60f, 86f, 34f) to
        ClosedOptions(splitter = true, roundel = true, stripe = Stripe.SIDE,
            flares = true)
    Silhouette.PROTO_MODERN -> ClosedParams(37f, 30f, 35f, 40f, 23f, 56f, 90f, 31f,
        wheelR = 6.7f) to
        ClosedOptions(splitter = true, diffuser = true, numberPanel = true,
            stripe = Stripe.BOLD, fin = true, flares = true)
    Silhouette.PROTO_CLASSIC -> ClosedParams(36f, 31f, 34f, 41f, 24f, 57f, 91f, 32f,
        wheelR = 6.6f) to
        ClosedOptions(numberPanel = true, stripe = Stripe.SIDE,
            classicLights = true, flares = true)
    Silhouette.PROTO_OPEN -> ClosedParams(37f, 30f, 35f, 42f, 29f, 58f, 90f, 32f,
        wheelR = 6.7f) to
        ClosedOptions(numberPanel = true, stripe = Stripe.SIDE, openCockpit = true)
    Silhouette.CLASSIC_BOXY -> ClosedParams(35f, 30f, 33f, 38f, 21f, 58f, 86f, 32f,
        bottomY = 45f, wheelR = 5.8f) to
        ClosedOptions(classicLights = true, chrome = true, whitewall = true)
    Silhouette.CLASSIC_SLEEK -> ClosedParams(37f, 33f, 34f, 43f, 25f, 57f, 90f, 33f,
        wheelR = 6f) to
        ClosedOptions(classicLights = true, chrome = true, stripe = Stripe.THIN)
    Silhouette.CLASSIC_ROADSTER -> ClosedParams(37f, 34f, 34.5f, 44f, 30f, 58f, 89f, 34f,
        wheelR = 6.2f, rearWheelR = 6.6f) to
        ClosedOptions(classicLights = true, chrome = true, openCockpit = true,
            stripe = Stripe.SIDE, flares = true)
    Silhouette.RALLY -> ClosedParams(34f, 30f, 32.5f, 38f, 20f, 62f, 86f, 26f,
        bottomY = 43.5f, glassRearX = 74f, wheelR = 6.4f) to
        ClosedOptions(stripe = Stripe.BOLD, auxLights = true, mudFlaps = true,
            dust = true, flares = true, banner = true)
    Silhouette.DRIFT -> ClosedParams(36.5f, 33f, 34.5f, 42f, 24f, 60f, 87f, 33f,
        wheelR = 6.2f, rearWheelR = 7f) to
        ClosedOptions(splitter = true, stripe = Stripe.BOLD, smoke = true,
            banner = true, flares = true)
    Silhouette.CUP_HATCH -> ClosedParams(35f, 29f, 33f, 37f, 20.5f, 63f, 86f, 25f,
        glassRearX = 76f, wheelR = 5.9f) to
        ClosedOptions(splitter = true, roundel = true, stripe = Stripe.BOLD)
    Silhouette.CUP_COUPE -> ClosedParams(36f, 34f, 34f, 43f, 24f, 59f, 88f, 33f) to
        ClosedOptions(splitter = true, roundel = true, stripe = Stripe.BOLD,
            intake = true)
    Silhouette.CUP_ROADSTER -> ClosedParams(37f, 33f, 34.5f, 43f, 30f, 57f, 87f, 34f,
        wheelR = 5.9f) to
        ClosedOptions(splitter = true, roundel = true, stripe = Stripe.SIDE,
            openCockpit = true)
    Silhouette.TOURING -> ClosedParams(35.5f, 31f, 33.5f, 39f, 22f, 59f, 87f, 32f,
        wheelR = 6.1f) to
        ClosedOptions(splitter = true, numberPanel = true, stripe = Stripe.SIDE,
            flares = true, banner = true)
    Silhouette.TRACKDAY -> ClosedParams(36f, 33f, 33.5f, 42f, 23.5f, 57f, 89f, 32f,
        wheelR = 6.6f) to
        ClosedOptions(splitter = true, diffuser = true, intake = true,
            stripe = Stripe.BOLD, flares = true)
    Silhouette.TRACKDAY_OPEN -> ClosedParams(37.5f, 29f, 35.5f, 40f, 29f, 56f, 89f, 32.5f,
        wheelR = 6.4f) to
        ClosedOptions(splitter = true, diffuser = true, openCockpit = true,
            stripe = Stripe.SIDE)
    Silhouette.SUPERCAR -> ClosedParams(38f, 32f, 35.5f, 39f, 24.5f, 54f, 90f, 33.5f,
        wheelR = 6.5f, rearWheelR = 6.9f) to
        ClosedOptions(diffuser = true, intake = true, stripe = Stripe.THIN)
    Silhouette.STREET_COUPE -> ClosedParams(36.5f, 34f, 34.5f, 43f, 24.5f, 60f, 88f, 34f) to
        ClosedOptions(stripe = Stripe.THIN)
    Silhouette.STREET_HATCH -> ClosedParams(35f, 29f, 33f, 37f, 20.5f, 63f, 86f, 25f,
        glassRearX = 76f, wheelR = 5.9f) to ClosedOptions(stripe = Stripe.THIN)
    Silhouette.STREET_SEDAN -> ClosedParams(35.5f, 31f, 33.5f, 40f, 22.5f, 60f, 88f, 33f,
        wheelR = 6f) to ClosedOptions(stripe = Stripe.THIN)
    Silhouette.STREET_SUV -> ClosedParams(33f, 27f, 31f, 35f, 16.5f, 68f, 88f, 22f,
        bottomY = 44f, glassRearX = 80f, frontWheelX = 25f, rearWheelX = 75f,
        wheelR = 7f) to
        ClosedOptions(cladding = true, roofRails = true, stripe = Stripe.THIN)
    Silhouette.STREET_ROADSTER -> ClosedParams(37f, 33f, 34.5f, 43f, 30f, 57f, 88f, 34f,
        wheelR = 6f) to ClosedOptions(openCockpit = true, stripe = Stripe.THIN)
    // Monoplaza y kart se dibujan aparte; nunca llegan aquí.
    else -> ClosedParams(36.5f, 34f, 34.5f, 43f, 24.5f, 60f, 88f, 34f) to ClosedOptions()
}

private fun DrawScope.drawClosedCar(
    g: Geom,
    spec: Spec,
    palette: Palette,
    outline: Color,
    detail: Boolean,
) {
    val (p, o) = closedPreset(spec.silhouette)
    val rearR = if (p.rearWheelR > 0f) p.rearWheelR else p.wheelR
    val wheelY = 52f - p.wheelR
    val rearWheelY = 52f - rearR

    if (o.smoke) drawSmoke(g, p.rearWheelX + rearR, rearWheelY, Color.White)
    if (o.dust) drawSmoke(g, p.rearWheelX + rearR, rearWheelY, Color(0xFFC8A87A))

    // Carrocería.
    val body = g.path {
        move(g, 4.5f, p.bottomY - 2f)
        cubic(g, 4f, p.noseY + 4f, 7f, p.noseY, 14f, p.noseY + 0.5f)
        quad(g, p.hoodX - 8f, p.hoodY - 0.5f, p.hoodX, p.hoodY)
        cubic(g, p.hoodX + 6f, p.hoodY - 4f, p.roofFrontX - 4f, p.roofY + 1f,
            p.roofFrontX + 3f, p.roofY)
        quad(g, (p.roofFrontX + p.roofRearX) / 2f, p.roofY - 0.8f,
            p.roofRearX, p.roofY + 0.8f)
        cubic(g, p.roofRearX + 6f, p.roofY + 3f, p.tailTopX - 8f, p.tailY - 2f,
            p.tailTopX, p.tailY)
        quad(g, 95.5f, p.tailY + 4f, 95f, p.bottomY - 1f)
        line(g, 4.5f, p.bottomY)
        close()
    }
    drawPath(body, palette.body)
    drawPath(body, outline.copy(alpha = 0.35f), style = Stroke(0.9f * g.u))

    // Franja lateral / de competición.
    when (o.stripe) {
        Stripe.NONE -> Unit
        Stripe.THIN -> drawLine(
            palette.accent.copy(alpha = 0.75f), g.o(9f, 41.5f), g.o(92f, 41f),
            strokeWidth = 1.1f * g.u,
        )
        Stripe.SIDE, Stripe.BOLD -> {
            val h = if (o.stripe == Stripe.BOLD) 3.6f else 2.4f
            val band = g.path {
                move(g, 7f, 42f - h)
                quad(g, 50f, 39.5f - h, 93f, 40.5f - h)
                line(g, 93f, 40.5f)
                quad(g, 50f, 39.5f, 7f, 42f)
                close()
            }
            drawPath(band, palette.accent.copy(alpha = 0.92f))
        }
    }

    // Cristales o cockpit abierto con casco.
    if (o.openCockpit) {
        val cx = (p.roofFrontX + p.roofRearX) / 2f
        drawOval(
            Glass, topLeft = g.o(cx - 11f, p.roofY - 1f), size = g.s(24f, 7f),
        )
        // Arco antivuelco y parabrisas corto.
        drawArc(
            palette.dark, startAngle = 180f, sweepAngle = 180f, useCenter = false,
            topLeft = g.o(cx + 2f, p.roofY - 7f), size = g.s(11f, 12f),
            style = Stroke(1.6f * g.u),
        )
        drawLine(
            Glass.copy(alpha = 0.85f), g.o(cx - 12f, p.roofY + 2f),
            g.o(cx - 8f, p.roofY - 4f), strokeWidth = 1.6f * g.u,
        )
        drawHelmet(g, cx + 1f, p.roofY - 2.5f, 4.6f, palette)
    } else {
        val glassRear = if (p.glassRearX > 0f) p.glassRearX else p.roofRearX + 8f
        val beltY = p.hoodY + 1f
        val glass = g.path {
            move(g, p.hoodX + 5f, beltY - 1.2f)
            cubic(g, p.hoodX + 10f, p.roofY + 4f, p.roofFrontX + 1f, p.roofY + 2.4f,
                p.roofFrontX + 6f, p.roofY + 2.6f)
            line(g, p.roofRearX - 2f, p.roofY + 3.2f)
            cubic(g, p.roofRearX + 4f, p.roofY + 5f, glassRear - 2f, beltY - 3f,
                glassRear, beltY)
            close()
        }
        drawPath(glass, Glass)
        // Pilar B y brillo del cristal en detalle.
        drawLine(
            palette.body, g.o((p.roofFrontX + p.roofRearX) / 2f + 3f, p.roofY + 2.8f),
            g.o((p.roofFrontX + p.roofRearX) / 2f + 3f, beltY),
            strokeWidth = 1.8f * g.u,
        )
        if (detail) {
            drawLine(
                Color.White.copy(alpha = 0.35f),
                g.o(p.roofFrontX + 8f, p.roofY + 3.4f),
                g.o(p.roofFrontX + 16f, beltY - 1f),
                strokeWidth = 1.4f * g.u,
            )
        }
        if (o.banner) {
            drawLine(
                palette.accent, g.o(p.roofFrontX + 4f, p.roofY + 3.6f),
                g.o(p.roofRearX - 3f, p.roofY + 4.2f),
                strokeWidth = 2.2f * g.u,
            )
        }
        // Retrovisor.
        drawOval(
            palette.dark, topLeft = g.o(p.hoodX + 6f, beltY - 4.5f),
            size = g.s(4.5f, 2.6f),
        )
    }

    // Toma de aire lateral (motor central) y línea de puerta.
    if (o.intake) {
        drawOval(
            palette.dark.copy(alpha = 0.85f),
            topLeft = g.o(p.roofRearX + 3f, p.hoodY + 2f), size = g.s(13f, 6.5f),
        )
    }
    if (detail) {
        drawLine(
            outline.copy(alpha = 0.35f), g.o(p.roofFrontX + 4f, p.hoodY + 2f),
            g.o(p.roofFrontX + 3f, p.bottomY - 2f), strokeWidth = 0.8f * g.u,
        )
        drawLine(
            outline.copy(alpha = 0.5f), g.o(p.roofRearX - 6f, p.hoodY + 3.4f),
            g.o(p.roofRearX - 1f, p.hoodY + 3.4f), strokeWidth = 1f * g.u,
        )
    }

    // Faros y pilotos; los clásicos, redondos.
    if (o.classicLights) {
        drawCircle(Headlight, 2.5f * g.scale, g.o(9.5f, p.noseY + 3.4f))
        drawCircle(
            outline.copy(alpha = 0.45f), 2.5f * g.scale, g.o(9.5f, p.noseY + 3.4f),
            style = Stroke(0.8f * g.u),
        )
    } else {
        drawOval(
            Headlight, topLeft = g.o(6f, p.noseY + 2.2f), size = g.s(7f, 2.4f),
        )
    }
    drawRoundRect(
        Taillight, topLeft = g.o(91.5f, p.tailY + 3f), size = g.s(3.6f, 2.2f),
        cornerRadius = CornerRadius(1f * g.scale, 1f * g.scale),
    )
    if (o.chrome) {
        drawLine(Rim, g.o(3.5f, p.bottomY - 3.4f), g.o(14f, p.bottomY - 3.4f),
            strokeWidth = 1.6f * g.u)
        drawLine(Rim, g.o(86f, p.bottomY - 3.4f), g.o(96.5f, p.bottomY - 3.4f),
            strokeWidth = 1.6f * g.u)
    }
    if (o.auxLights) {
        // Farera de rally sobre el morro.
        drawRoundRect(
            palette.dark, topLeft = g.o(4f, p.noseY - 1.5f), size = g.s(11f, 5f),
            cornerRadius = CornerRadius(1.6f * g.scale, 1.6f * g.scale),
        )
        for (i in 0..3) {
            drawCircle(Headlight, 1.7f * g.scale, g.o(6.6f + i * 2.7f, p.noseY + 1f))
        }
        // Toma de aire del techo.
        drawRoundRect(
            palette.dark, topLeft = g.o(p.roofFrontX + 8f, p.roofY - 2.4f),
            size = g.s(9f, 2.8f),
            cornerRadius = CornerRadius(1.2f * g.scale, 1.2f * g.scale),
        )
    }
    if (o.roofRails) {
        drawLine(
            palette.dark.copy(alpha = 0.7f), g.o(p.roofFrontX + 4f, p.roofY - 1.6f),
            g.o(p.roofRearX + 8f, p.roofY - 1.2f), strokeWidth = 1.4f * g.u,
        )
    }
    if (o.cladding) {
        drawRoundRect(
            palette.dark.copy(alpha = 0.8f),
            topLeft = g.o(7f, p.bottomY - 3.6f), size = g.s(86f, 3.6f),
            cornerRadius = CornerRadius(1.6f * g.scale, 1.6f * g.scale),
        )
    }

    // Aleta de tiburón del prototipo moderno, del techo al alerón.
    if (o.fin) {
        val fin = g.path {
            move(g, p.roofRearX - 2f, p.roofY + 1f)
            line(g, 90f, p.tailY - 9f)
            line(g, 90f, p.tailY)
            quad(g, p.roofRearX + 10f, p.tailY - 3f, p.roofRearX - 2f, p.roofY + 1f)
            close()
        }
        drawPath(fin, palette.body)
        drawPath(fin, outline.copy(alpha = 0.3f), style = Stroke(0.8f * g.u))
    }

    // Faldón, splitter y difusor.
    drawLine(
        palette.dark.copy(alpha = 0.85f),
        g.o(p.frontWheelX + p.wheelR, p.bottomY - 0.6f),
        g.o(p.rearWheelX - rearR, p.bottomY - 0.6f),
        strokeWidth = 2f * g.u,
    )
    if (o.splitter) {
        val splitter = g.path {
            move(g, 2.5f, 48.6f); line(g, 19f, 48.6f)
            line(g, 15f, 46.4f); line(g, 4.5f, 46.4f); close()
        }
        drawPath(splitter, palette.dark)
    }
    if (o.diffuser) {
        val diffuser = g.path {
            move(g, 82f, 48.8f); line(g, 96.5f, 48.8f)
            line(g, 95f, 45.6f); line(g, 84f, 45.6f); close()
        }
        drawPath(diffuser, palette.dark)
        if (detail) {
            for (i in 0..2) {
                drawLine(
                    Rim.copy(alpha = 0.6f), g.o(87f + i * 3.4f, 48.6f),
                    g.o(86.4f + i * 3.4f, 46f), strokeWidth = 0.8f * g.u,
                )
            }
        }
    }
    if (o.mudFlaps) {
        drawRoundRect(
            palette.dark, topLeft = g.o(p.rearWheelX + rearR - 0.5f, 44f),
            size = g.s(3f, 7.5f),
            cornerRadius = CornerRadius(0.8f * g.scale, 0.8f * g.scale),
        )
        drawRoundRect(
            palette.dark, topLeft = g.o(p.frontWheelX + p.wheelR - 0.5f, 44f),
            size = g.s(3f, 7.5f),
            cornerRadius = CornerRadius(0.8f * g.scale, 0.8f * g.scale),
        )
    }

    // Pasos de rueda marcados y ruedas.
    if (o.flares) {
        drawWheelArch(g, p.frontWheelX, wheelY, p.wheelR + 1.7f, palette.dark)
        drawWheelArch(g, p.rearWheelX, rearWheelY, rearR + 1.7f, palette.dark)
    }
    drawWheel(g, p.frontWheelX, wheelY, p.wheelR, palette, detail, o.whitewall)
    drawWheel(g, p.rearWheelX, rearWheelY, rearR, palette, detail, o.whitewall)

    // Dorsal: círculo en copas, panel rectangular en GT/prototipos/touring.
    if (o.roundel) {
        drawCircle(Color.White.copy(alpha = 0.94f), 5.2f * g.scale, g.o(51f, 37.5f))
        drawCircle(
            palette.accent, 5.2f * g.scale, g.o(51f, 37.5f),
            style = Stroke(1.3f * g.u),
        )
        drawCircle(palette.dark, 1.5f * g.scale, g.o(51f, 37.5f))
    }
    if (o.numberPanel) {
        drawRoundRect(
            Color.White.copy(alpha = 0.94f), topLeft = g.o(45.5f, 34.8f),
            size = g.s(11f, 6.4f),
            cornerRadius = CornerRadius(1.4f * g.scale, 1.4f * g.scale),
        )
        drawRoundRect(
            palette.accent, topLeft = g.o(45.5f, 34.8f), size = g.s(11f, 2f),
            cornerRadius = CornerRadius(1.4f * g.scale, 1.4f * g.scale),
        )
        drawCircle(palette.dark, 1.4f * g.scale, g.o(51f, 38.6f))
    }

    drawWing(g, spec.wing, palette, deckY = p.tailY, tailX = 93f)
}

/** Alerón trasero según clase: del labio discreto al ala enorme de GT2/drift. */
private fun DrawScope.drawWing(
    g: Geom,
    wing: Wing,
    palette: Palette,
    deckY: Float,
    tailX: Float,
) {
    when (wing) {
        Wing.NONE -> Unit
        Wing.LIP -> {
            val lip = g.path {
                move(g, tailX - 9f, deckY + 0.5f)
                quad(g, tailX - 2f, deckY - 2.6f, tailX + 2.5f, deckY - 1.4f)
                line(g, tailX + 2f, deckY + 1.6f)
                quad(g, tailX - 4f, deckY + 1f, tailX - 9f, deckY + 0.5f)
                close()
            }
            drawPath(lip, palette.dark)
        }
        Wing.RALLY_BOX -> {
            // Ala en caja sobre el portón: dos planos y derivas laterales.
            val topY = deckY - 8f
            drawLine(palette.dark, g.o(tailX - 4f, deckY), g.o(tailX - 3f, topY + 3f),
                strokeWidth = 2f * g.u)
            drawLine(palette.dark, g.o(tailX + 1f, deckY + 2f), g.o(tailX + 1f, topY + 3f),
                strokeWidth = 2f * g.u)
            val plane = g.path {
                move(g, tailX - 8f, topY + 2f); line(g, tailX + 4f, topY)
                line(g, tailX + 4f, topY + 2.6f); line(g, tailX - 8f, topY + 4.6f)
                close()
            }
            drawPath(plane, palette.accent)
            drawRoundRect(
                palette.dark, topLeft = g.o(tailX + 2.6f, topY - 1.4f),
                size = g.s(2.6f, 8f),
                cornerRadius = CornerRadius(0.8f * g.scale, 0.8f * g.scale),
            )
        }
        Wing.SMALL, Wing.MEDIUM, Wing.LARGE, Wing.HUGE -> {
            val (rise, reach) = when (wing) {
                Wing.SMALL -> 6f to 13f
                Wing.MEDIUM -> 9f to 16f
                Wing.LARGE -> 12f to 18f
                else -> 15f to 20f
            }
            val wingY = deckY - rise
            // Soportes.
            drawLine(
                palette.dark, g.o(tailX - 5f, deckY + 1f), g.o(tailX - 3f, wingY + 2f),
                strokeWidth = 1.9f * g.u,
            )
            drawLine(
                palette.dark, g.o(tailX, deckY + 2f), g.o(tailX + 1f, wingY + 2f),
                strokeWidth = 1.9f * g.u,
            )
            // Plano inclinado y deriva lateral.
            val plane = g.path {
                move(g, tailX + 3f - reach, wingY + 2.4f)
                line(g, tailX + 4f, wingY - 0.6f)
                line(g, tailX + 4f, wingY + 1.8f)
                line(g, tailX + 3f - reach, wingY + 4.8f)
                close()
            }
            drawPath(plane, palette.dark)
            drawLine(
                palette.accent, g.o(tailX + 3f - reach, wingY + 3.4f),
                g.o(tailX + 4f, wingY + 0.6f), strokeWidth = 1.1f * g.u,
            )
            drawRoundRect(
                palette.dark, topLeft = g.o(tailX + 2.4f, wingY - 2.2f),
                size = g.s(2.8f, 7.5f),
                cornerRadius = CornerRadius(0.8f * g.scale, 0.8f * g.scale),
            )
        }
    }
}

private fun DrawScope.drawWheelArch(
    g: Geom, cx: Float, cy: Float, r: Float, color: Color,
) {
    drawArc(
        color.copy(alpha = 0.75f), startAngle = 180f, sweepAngle = 180f,
        useCenter = false, topLeft = g.o(cx - r, cy - r), size = g.s(r * 2, r * 2),
        style = Stroke(1.7f * g.u),
    )
}

private fun DrawScope.drawWheel(
    g: Geom,
    cx: Float,
    cy: Float,
    r: Float,
    palette: Palette,
    detail: Boolean,
    whitewall: Boolean = false,
    rimColor: Color = Rim,
) {
    // Paso de rueda oscuro tras la rueda.
    drawCircle(Color.Black.copy(alpha = 0.55f), (r + 1.1f) * g.scale, g.o(cx, cy))
    drawCircle(Tire, r * g.scale, g.o(cx, cy))
    if (whitewall) {
        drawCircle(Color(0xFFF2EDE0), r * 0.72f * g.scale, g.o(cx, cy))
    }
    drawCircle(rimColor, r * 0.56f * g.scale, g.o(cx, cy))
    if (detail) {
        for (i in 0 until 5) {
            val angle = i * 72f * Math.PI.toFloat() / 180f
            drawLine(
                Tire.copy(alpha = 0.8f), g.o(cx, cy),
                g.o(
                    cx + r * 0.5f * kotlin.math.cos(angle),
                    cy + r * 0.5f * kotlin.math.sin(angle),
                ),
                strokeWidth = 1.1f * g.u,
            )
        }
    }
    drawCircle(palette.accent, r * 0.2f * g.scale, g.o(cx, cy))
}

private fun DrawScope.drawHelmet(
    g: Geom, cx: Float, cy: Float, r: Float, palette: Palette,
) {
    drawCircle(palette.accent, r * g.scale, g.o(cx, cy))
    drawCircle(
        Color.Black.copy(alpha = 0.3f), r * g.scale, g.o(cx, cy),
        style = Stroke(0.8f * g.u),
    )
    // Visera.
    drawRoundRect(
        Glass, topLeft = g.o(cx + r * 0.05f, cy - r * 0.42f),
        size = g.s(r * 0.95f, r * 0.52f),
        cornerRadius = CornerRadius(r * 0.24f * g.scale, r * 0.24f * g.scale),
    )
    drawLine(
        palette.body, g.o(cx - r * 0.85f, cy - r * 0.55f),
        g.o(cx + r * 0.7f, cy - r * 0.55f), strokeWidth = 1.3f * g.u,
    )
}

private fun DrawScope.drawSmoke(g: Geom, x: Float, y: Float, color: Color) {
    // Humo de drift / polvo de rally tras la rueda trasera.
    drawCircle(color.copy(alpha = 0.35f), 4.6f * g.scale, g.o(x + 2f, y + 1f))
    drawCircle(color.copy(alpha = 0.25f), 3.6f * g.scale, g.o(x + 6f, y - 1.5f))
    drawCircle(color.copy(alpha = 0.16f), 2.8f * g.scale, g.o(x + 9.5f, y - 3.5f))
}

// ---------------------------------------------------------------------------
// Monoplazas por época
// ---------------------------------------------------------------------------

private fun DrawScope.drawOpenWheel(
    g: Geom,
    spec: Spec,
    palette: Palette,
    outline: Color,
    detail: Boolean,
) {
    val frontX = 22f
    val rearX = 78f
    when (spec.silhouette) {
        Silhouette.F1_VINTAGE -> {
            // Puro de los 50/60: morro redondeado, sin alas, escapes laterales.
            val body = g.path {
                move(g, 8f, 44f)
                cubic(g, 6f, 38f, 12f, 35.5f, 24f, 35f)
                quad(g, 48f, 33.5f, 66f, 34.5f)
                cubic(g, 80f, 35.5f, 90f, 38f, 91f, 42f)
                quad(g, 91f, 46f, 84f, 46.5f)
                line(g, 14f, 46.5f)
                quad(g, 8f, 46.5f, 8f, 44f)
                close()
            }
            drawSuspension(g, frontX, rearX, palette)
            drawPath(body, palette.body)
            drawPath(body, outline.copy(alpha = 0.35f), style = Stroke(0.9f * g.u))
            drawLine(palette.accent, g.o(12f, 40f), g.o(88f, 40.5f),
                strokeWidth = 1.6f * g.u)
            drawOval(Glass, topLeft = g.o(44f, 30.5f), size = g.s(22f, 6.5f))
            drawLine(Glass.copy(alpha = 0.85f), g.o(45f, 33f), g.o(48f, 27.5f),
                strokeWidth = 1.6f * g.u)
            drawHelmet(g, 57f, 29f, 4.8f, palette)
            if (detail) {
                for (i in 0..2) {
                    drawLine(Rim, g.o(30f, 43.5f + i * 1.5f), g.o(84f, 44f + i * 1.5f),
                        strokeWidth = 0.9f * g.u)
                }
            }
            drawWheel(g, frontX, 45.6f, 6.4f, palette, detail, whitewall = false,
                rimColor = Color(0xFFD8D2C2))
            drawWheel(g, rearX, 44.6f, 7.4f, palette, detail,
                rimColor = Color(0xFFD8D2C2))
        }
        Silhouette.F1_SEVENTIES, Silhouette.F1_TURBO -> {
            val turbo = spec.silhouette == Silhouette.F1_TURBO
            // Morro en cuña, pontones, caja de aire y ala trasera alta.
            val body = g.path {
                move(g, 7f, 45f)
                line(g, 16f, if (turbo) 40f else 38.5f)
                quad(g, 34f, 36f, 44f, 35.5f)
                line(g, 70f, 35f)
                quad(g, 86f, 35.5f, 90f, 40f)
                line(g, 90f, 46f)
                line(g, 10f, 46.5f)
                close()
            }
            drawSuspension(g, frontX, rearX, palette)
            drawPath(body, palette.body)
            drawPath(body, outline.copy(alpha = 0.35f), style = Stroke(0.9f * g.u))
            drawRoundRect(
                palette.accent.copy(alpha = 0.92f), topLeft = g.o(30f, 38.5f),
                size = g.s(46f, 3.4f),
                cornerRadius = CornerRadius(1.4f * g.scale, 1.4f * g.scale),
            )
            // Caja de aire: altísima en los 70, más baja en la era turbo.
            val airboxTop = if (turbo) 21f else 15f
            val airbox = g.path {
                move(g, 58f, 35f)
                quad(g, 59f, airboxTop + 3f, 64f, airboxTop)
                quad(g, 70f, airboxTop + 1f, 71f, 35f)
                close()
            }
            drawPath(airbox, palette.body)
            drawPath(airbox, outline.copy(alpha = 0.35f), style = Stroke(0.9f * g.u))
            drawOval(Glass, topLeft = g.o(43f, 31f), size = g.s(20f, 6f))
            drawHelmet(g, 54f, 29.5f, 4.8f, palette)
            // Ala delantera pequeña y trasera grande.
            drawRoundRect(
                palette.dark, topLeft = g.o(3f, 47.5f), size = g.s(17f, 2.6f),
                cornerRadius = CornerRadius(1f * g.scale, 1f * g.scale),
            )
            drawWing(g, spec.wing, palette, deckY = 35f, tailX = 92f)
            drawWheel(g, frontX, 45.8f, 6.2f, palette, detail)
            drawWheel(g, rearX, 44.4f, 7.6f, palette, detail)
        }
        else -> {
            // Moderno: morro alto y puntiagudo, halo, aleta y ala delantera ancha.
            drawRoundRect(
                palette.dark, topLeft = g.o(2f, 48f), size = g.s(22f, 2.8f),
                cornerRadius = CornerRadius(1f * g.scale, 1f * g.scale),
            )
            val nose = g.path {
                move(g, 9f, 47f)
                quad(g, 22f, 38f, 38f, 35.5f)
                line(g, 44f, 38f)
                quad(g, 24f, 42f, 13f, 48f)
                close()
            }
            val body = g.path {
                move(g, 36f, 44f)
                quad(g, 40f, 35f, 50f, 33.5f)
                line(g, 74f, 34f)
                quad(g, 88f, 35f, 90f, 40f)
                line(g, 90f, 46.5f)
                line(g, 38f, 46.5f)
                close()
            }
            drawSuspension(g, frontX, rearX, palette)
            drawPath(nose, palette.body)
            drawPath(body, palette.body)
            drawPath(body, outline.copy(alpha = 0.35f), style = Stroke(0.9f * g.u))
            drawRoundRect(
                palette.accent.copy(alpha = 0.92f), topLeft = g.o(42f, 39.5f),
                size = g.s(42f, 3.2f),
                cornerRadius = CornerRadius(1.4f * g.scale, 1.4f * g.scale),
            )
            // Cubierta del motor con aleta hasta el ala trasera.
            val fin = g.path {
                move(g, 62f, 27f)
                line(g, 90f, 24f)
                line(g, 90f, 34f)
                quad(g, 74f, 32f, 62f, 33f)
                close()
            }
            drawPath(fin, palette.body)
            drawPath(fin, outline.copy(alpha = 0.3f), style = Stroke(0.8f * g.u))
            drawOval(Glass, topLeft = g.o(44f, 30.5f), size = g.s(20f, 6f))
            drawHelmet(g, 55f, 29f, 4.8f, palette)
            // Halo sobre el cockpit.
            drawArc(
                palette.dark, startAngle = 175f, sweepAngle = 185f, useCenter = false,
                topLeft = g.o(45f, 21.5f), size = g.s(21f, 15f),
                style = Stroke(2f * g.u),
            )
            drawLine(palette.dark, g.o(47f, 29f), g.o(43f, 35f),
                strokeWidth = 1.8f * g.u)
            drawWing(g, spec.wing, palette, deckY = 34f, tailX = 92f)
            drawWheel(g, frontX, 45.4f, 6.6f, palette, detail)
            drawWheel(g, rearX, 45f, 7f, palette, detail)
        }
    }
}

private fun DrawScope.drawSuspension(
    g: Geom, frontX: Float, rearX: Float, palette: Palette,
) {
    drawLine(palette.dark, g.o(frontX, 45.5f), g.o(38f, 40f), strokeWidth = 1.4f * g.u)
    drawLine(palette.dark, g.o(frontX, 47f), g.o(38f, 44f), strokeWidth = 1.4f * g.u)
    drawLine(palette.dark, g.o(rearX, 44.8f), g.o(66f, 39f), strokeWidth = 1.4f * g.u)
    drawLine(palette.dark, g.o(rearX, 46.5f), g.o(66f, 44f), strokeWidth = 1.4f * g.u)
}

// ---------------------------------------------------------------------------
// Kart
// ---------------------------------------------------------------------------

private fun DrawScope.drawKart(
    g: Geom,
    palette: Palette,
    outline: Color,
    detail: Boolean,
) {
    // Respaldo alto del asiento y piloto con casco.
    val seat = g.path {
        move(g, 60f, 44f)
        quad(g, 58f, 24f, 66f, 21f)
        quad(g, 74f, 22f, 74f, 34f)
        line(g, 74f, 44f)
        close()
    }
    drawPath(seat, palette.dark)
    drawHelmet(g, 60f, 20f, 6f, palette)
    // Torso y brazo al volante.
    val torso = g.path {
        move(g, 52f, 44f)
        quad(g, 52f, 30f, 60f, 27f)
        quad(g, 67f, 29f, 66f, 44f)
        close()
    }
    drawPath(torso, palette.body)
    drawPath(torso, outline.copy(alpha = 0.3f), style = Stroke(0.8f * g.u))
    drawLine(palette.body, g.o(56f, 33f), g.o(43f, 36f), strokeWidth = 3.4f * g.u)
    // Volante inclinado y columna.
    drawLine(palette.dark, g.o(43f, 37f), g.o(34f, 45f), strokeWidth = 1.8f * g.u)
    drawOval(
        palette.dark, topLeft = g.o(38f, 31f), size = g.s(9f, 7f),
        style = Stroke(1.9f * g.u),
    )
    // Piernas hacia los pedales.
    drawLine(palette.dark, g.o(54f, 43f), g.o(36f, 45.5f), strokeWidth = 3.6f * g.u)
    // Chasis, pontón lateral y morro.
    drawLine(palette.accent, g.o(18f, 46.5f), g.o(84f, 46.5f),
        strokeWidth = 2.2f * g.u)
    drawRoundRect(
        palette.body, topLeft = g.o(40f, 41f), size = g.s(30f, 6f),
        cornerRadius = CornerRadius(2.6f * g.scale, 2.6f * g.scale),
    )
    val nose = g.path {
        move(g, 8f, 47f)
        quad(g, 10f, 39f, 22f, 38.5f)
        quad(g, 32f, 39f, 33f, 44f)
        line(g, 32f, 47f)
        close()
    }
    drawPath(nose, palette.body)
    drawPath(nose, outline.copy(alpha = 0.35f), style = Stroke(0.9f * g.u))
    drawRoundRect(
        Color.White.copy(alpha = 0.94f), topLeft = g.o(15f, 40f), size = g.s(9f, 6f),
        cornerRadius = CornerRadius(1.4f * g.scale, 1.4f * g.scale),
    )
    drawCircle(palette.dark, 1.5f * g.scale, g.o(19.5f, 43f))
    // Motor y escape tras el asiento, parachoques trasero.
    drawRoundRect(
        palette.dark, topLeft = g.o(74f, 34f), size = g.s(11f, 11f),
        cornerRadius = CornerRadius(2f * g.scale, 2f * g.scale),
    )
    drawLine(Rim, g.o(82f, 36f), g.o(92f, 33f), strokeWidth = 2.2f * g.u)
    drawLine(palette.accent, g.o(86f, 42f), g.o(95f, 42f), strokeWidth = 2.2f * g.u)
    drawLine(palette.accent, g.o(95f, 42f), g.o(95f, 48f), strokeWidth = 2.2f * g.u)
    drawWheel(g, 24f, 47.6f, 4.4f, palette, detail, rimColor = Color(0xFFD8C98A))
    drawWheel(g, 78f, 46.2f, 5.8f, palette, detail, rimColor = Color(0xFFD8C98A))
}

// ---------------------------------------------------------------------------
// Vista previa para el coordinador (no afecta a la app)
// ---------------------------------------------------------------------------

@Preview(showBackground = true)
@Composable
private fun CarThumbnailPreview() {
    MozaR3Theme {
        Column(modifier = Modifier.padding(12.dp)) {
            Row {
                CarThumbnail("Assetto Corsa Competizione", "GT3", "Ferrari 296 GT3")
                CarThumbnail("Assetto Corsa", "F1/monoplaza", "Ferrari SF70H")
                CarThumbnail("Assetto Corsa", "clásico", "Alfa Romeo GTA")
                CarThumbnail("Assetto Corsa", "rally", "Audi Sport quattro S1 E2")
            }
            Row {
                CarThumbnail("Assetto Corsa", "prototipo", "Porsche 919 Hybrid 2016")
                CarThumbnail("Assetto Corsa", "drift", "Toyota Supra MK IV Drift")
                CarThumbnail("Assetto Corsa", "copa monomarca", "Abarth 500 Assetto Corse")
                CarThumbnail("Assetto Corsa", "kart", "Kart de competición")
            }
            CarThumbnail(
                "Assetto Corsa", "supercoche", "McLaren P1", large = true,
            )
        }
    }
}
