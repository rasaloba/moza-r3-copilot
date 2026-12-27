package com.alberto.mozar3.ui

import com.alberto.mozar3.ui.strings.t

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Tema accesible: contraste alto en claro y oscuro, sin depender de color
// dinámico (el estado de conexión también se comunica con texto, no solo color).
private val LightColors = lightColorScheme(
    primary = Color(0xFF0B4F8C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E8F7),
    onPrimaryContainer = Color(0xFF062F52),
    secondary = Color(0xFF3E5C3A),
    onSecondary = Color.White,
    background = Color(0xFFFAFAF7),
    onBackground = Color(0xFF1A1A1A),
    surface = Color.White,
    onSurface = Color(0xFF1A1A1A),
    surfaceVariant = Color(0xFFE6E6DF),
    onSurfaceVariant = Color(0xFF333333),
    error = Color(0xFFB00020),
    onError = Color.White,
    // Resto de roles en neutros propios: sin esto, tarjetas/diálogos/
    // chips caían en los lavanda de serie de Material 3, que no pegan
    // con el fondo cálido de la app.
    secondaryContainer = Color(0xFFDCE8D8),
    onSecondaryContainer = Color(0xFF1E331B),
    tertiary = Color(0xFF7A4A00),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF7E3C2),
    onTertiaryContainer = Color(0xFF4A2E00),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF5F2120),
    outline = Color(0xFF6B6B63),
    outlineVariant = Color(0xFFC9C9BE),
    scrim = Color.Black,
    inverseSurface = Color(0xFF2E2E2E),
    inverseOnSurface = Color(0xFFF2F2F2),
    inversePrimary = Color(0xFF9CC8F0),
    surfaceDim = Color(0xFFE3E3DA),
    surfaceBright = Color(0xFFFAFAF7),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF4F4EE),
    surfaceContainer = Color(0xFFEEEEE6),
    surfaceContainerHigh = Color(0xFFE8E8DE),
    surfaceContainerHighest = Color(0xFFE2E2D6),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9CC8F0),
    onPrimary = Color(0xFF062F52),
    primaryContainer = Color(0xFF0B4F8C),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFFB7D3AE),
    onSecondary = Color(0xFF1E331B),
    background = Color(0xFF121212),
    onBackground = Color(0xFFF2F2F2),
    surface = Color(0xFF1C1C1C),
    onSurface = Color(0xFFF2F2F2),
    surfaceVariant = Color(0xFF2E2E2E),
    onSurfaceVariant = Color(0xFFE0E0E0),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF5F0F08),
    secondaryContainer = Color(0xFF2E4A2A),
    onSecondaryContainer = Color(0xFFDCE8D8),
    tertiary = Color(0xFFF2C98A),
    onTertiary = Color(0xFF4A2E00),
    tertiaryContainer = Color(0xFF5C4300),
    onTertiaryContainer = Color(0xFFF7E3C2),
    errorContainer = Color(0xFF5F2120),
    onErrorContainer = Color(0xFFF9DEDC),
    outline = Color(0xFF9A9A92),
    outlineVariant = Color(0xFF44443E),
    scrim = Color.Black,
    inverseSurface = Color(0xFFE6E6DF),
    inverseOnSurface = Color(0xFF1A1A1A),
    inversePrimary = Color(0xFF0B4F8C),
    surfaceDim = Color(0xFF121212),
    surfaceBright = Color(0xFF333333),
    surfaceContainerLowest = Color(0xFF0D0D0D),
    surfaceContainerLow = Color(0xFF1A1A1A),
    surfaceContainer = Color(0xFF1E1E1E),
    surfaceContainerHigh = Color(0xFF282828),
    surfaceContainerHighest = Color(0xFF333333),
)

// Tipografía un punto mayor que la de serie: se lee de un vistazo junto al volante.
private val AppTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,
        fontSize = 28.sp, lineHeight = 34.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp, lineHeight = 28.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
        fontSize = 18.sp, lineHeight = 26.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
        fontSize = 16.sp, lineHeight = 23.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp, lineHeight = 20.sp,
    ),
    // B7-6 P0: lo más leído era lo más pequeño (bodySmall caía al
    // defecto M3 de 12 sp y es el estilo más usado de la app).
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold,
        fontSize = 24.sp, lineHeight = 30.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp, lineHeight = 24.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp, lineHeight = 22.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
        fontSize = 14.sp, lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp, lineHeight = 18.sp,
    ),
)

@Composable
fun MozaR3Theme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    // Barras del sistema a juego con el tema elegido en la app, no solo
    // con el del móvil: si Alberto fuerza oscuro con el sistema en
    // claro (o al revés), los iconos de estado/navegación deben seguir
    // siendo legibles sobre el fondo que pinta Compose (en Android 15
    // el contenido va de borde a borde).
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? android.app.Activity)?.window
            if (window != null) {
                val scheme = if (darkTheme) DarkColors else LightColors
                @Suppress("DEPRECATION")
                window.statusBarColor = scheme.background.toArgb()
                @Suppress("DEPRECATION")
                window.navigationBarColor = scheme.background.toArgb()
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        content = content,
    )
}
