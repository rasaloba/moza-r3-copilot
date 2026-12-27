package com.alberto.mozar3.ui

import com.alberto.mozar3.ui.strings.t

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Foto fotorrealista de estudio de un coche (sustituye a la antigua
 * silueta vectorial dibujada con Canvas, que se veía «de dibujo»).
 *
 * Las imágenes van empaquetadas en `assets/carphotos/` (WebP generados,
 * fondo negro de estudio, tres cuartos delantera, sin logotipos): la app
 * sigue 100 % offline, sin red ni librerías de imágenes — se decodifican
 * con [BitmapFactory] desde el AssetManager en un hilo de fondo y se
 * cachean en memoria (la lista de 232 solo compone las filas visibles).
 *
 * Qué foto toca a cada perfil lo decide [CarPhoto]: foto propia del
 * modelo → variante base → modelo hermano → foto fotorrealista de su
 * clase. Nunca se muestra un dibujo: mientras la foto decodifica (o en
 * el Preview de Android Studio, sin assets) se pinta el fondo oscuro de
 * estudio del tema.
 *
 * La API pública es la misma que tenía la miniatura vectorial para no
 * tocar los llamantes ([CarsScreens] y demás):
 *
 * @param game juego del perfil; desempata el fallback si la clase viene
 *   vacía y forma parte de la descripción accesible.
 * @param classCategory clase del perfil tal como viene en los datos.
 * @param carName nombre del coche; de él salen la foto (vía id de perfil
 *   cuando el llamante lo aporta) y la descripción accesible.
 * @param modifier si no fija tamaño, se usa 88×54 dp (176×104 dp en
 *   grande); si el llamante fija tamaño, la foto lo rellena con
 *   [ContentScale.Crop], como una foto de catálogo.
 * @param large versión de detalle (ficha): usa el WebP grande (≈1024 px).
 * @param decorative en la lista la fila ya describe el coche: la foto no
 *   debe ser una parada extra de TalkBack por cada uno de los 232.
 * @param profileId id del perfil en los datos (`ac:…` / `acc:…`); es la
 *   clave primaria de la foto. Opcional para no romper llamantes: sin él
 *   se resuelve por clase y nombre.
 */
@Composable
fun CarThumbnail(
    game: String,
    classCategory: String,
    carName: String,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    decorative: Boolean = false,
    profileId: String? = null,
) {
    val context = LocalContext.current
    val profileKey = profileId?.replace(':', '_')
    val description = t("Foto de") + " $carName" +
        (if (classCategory.isNotBlank()) ", " + t("clase") + " " + t(classCategory) else "") +
        (if (game.isNotBlank()) ", $game" else "")

    val bitmap by produceState<ImageBitmap?>(
        initialValue = cachedPhoto(profileKey, classCategory, carName, large),
        game, classCategory, carName, profileKey, large,
    ) {
        value = withContext(Dispatchers.IO) {
            loadPhoto(context.assets, game, classCategory, carName, profileKey, large)
        }
    }

    Box(
        modifier = modifier
            .size(if (large) 176.dp else 88.dp, if (large) 104.dp else 54.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant)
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
        bitmap?.let {
            Image(
                bitmap = it,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Carga y caché de fotos desde assets (sin librerías de imágenes)
// ---------------------------------------------------------------------------

/** Caché en memoria: clave de asset → bitmap decodificado. */
private val photoCache = object : LinkedHashMap<String, ImageBitmap>(32, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>): Boolean =
        size > 48
}

private fun cachedPhoto(
    profileKey: String?,
    classCategory: String,
    carName: String,
    large: Boolean,
): ImageBitmap? = synchronized(photoCache) {
    // Solo acierta si la primera candidata ya se cargó antes; si no, el
    // produceState carga en segundo plano y rellena la caché.
    val first = CarPhoto.candidatesFor("", classCategory, carName, profileKey).firstOrNull()
        ?: return null
    photoCache[CarPhoto.fileName(first, large)]
}

private fun loadPhoto(
    assets: android.content.res.AssetManager,
    game: String,
    classCategory: String,
    carName: String,
    profileKey: String?,
    large: Boolean,
): ImageBitmap? {
    for (key in CarPhoto.candidatesFor(game, classCategory, carName, profileKey)) {
        val path = CarPhoto.fileName(key, large)
        synchronized(photoCache) { photoCache[path] }?.let { return it }
        val bitmap = runCatching {
            assets.open(path).use { stream ->
                BitmapFactory.decodeStream(stream)?.asImageBitmap()
            }
        }.getOrNull() ?: continue
        synchronized(photoCache) { photoCache[path] = bitmap }
        return bitmap
    }
    return null
}

@Preview(showBackground = true)
@Composable
private fun CarThumbnailPreview() {
    MozaR3Theme {
        // Sin assets en el Preview: se ve el fondo de estudio del tema.
        CarThumbnail(
            "Assetto Corsa Competizione", "GT3", "Ferrari 296 GT3",
            profileId = "acc:ferrari-296-gt3", large = true,
        )
    }
}
