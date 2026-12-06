package app.notes.secret.cwp.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.notes.secret.cwp.settings.FontSize
import app.notes.secret.cwp.settings.ThemeMode

// Palette from the reference design: white surfaces, royal-blue accent (matches the logo), amber secondary, navy text.
val BrandBlue = Color(0xFF1B5FEA)
val BrandAmber = Color(0xFFFFB800)
val SuccessGreen = Color(0xFF1FA971)
val DangerRed = Color(0xFFE5364B)

private val LightColors = lightColorScheme(
    primary = BrandBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6EEFF),
    onPrimaryContainer = BrandBlue,
    secondary = BrandAmber,
    background = Color.White,
    onBackground = Color(0xFF0B1235),
    surface = Color.White,
    onSurface = Color(0xFF0B1235),
    surfaceVariant = Color(0xFFF1F4FA),
    onSurfaceVariant = Color(0xFF5A6482),
    outlineVariant = Color(0xFFE3E8F2),
    error = DangerRed,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF4C8DFF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1B2F7A),
    onPrimaryContainer = Color(0xFFBFD3FF),
    secondary = BrandAmber,
    background = Color(0xFF081029),
    onBackground = Color(0xFFEAF0FF),
    surface = Color(0xFF0F1B45),
    onSurface = Color(0xFFEAF0FF),
    surfaceVariant = Color(0xFF182866),
    onSurfaceVariant = Color(0xFFB3C1F0),
    outlineVariant = Color(0xFF2A3B80),
    error = Color(0xFFFF6B7D),
)

@Composable
fun NotesTheme(mode: ThemeMode, fontSize: FontSize, content: @Composable () -> Unit) {
    val dark = mode == ThemeMode.Dark
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * fontSize.scale)) {
        MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, content = content)
    }
}

val isDarkColors: Boolean
    @Composable get() = MaterialTheme.colorScheme.background.luminance() < 0.5f

/** Very light wash behind every screen: white stays dominant in light mode. */
@Composable
fun screenBrush(): Brush =
    if (isDarkColors) Brush.verticalGradient(listOf(Color(0xFF0B1650), Color(0xFF081029)))
    else Brush.verticalGradient(listOf(Color.White, Color(0xFFF5F8FF)))

/** Subtle card shadow used across the app. */
fun Modifier.softShadow(shape: Shape): Modifier =
    shadow(elevation = 3.dp, shape = shape, ambientColor = Color(0x261E3A8A), spotColor = Color(0x261E3A8A))

val NoteDotColors = listOf(Color(0xFFFFC83D), Color(0xFF2F7BFF), Color(0xFFFF5FA8), Color(0xFF3DD6A5), Color(0xFF8E5BFF))

/** Card tint for a note colour index (0 = white). */
@Composable
fun noteContainerColor(index: Int): Color {
    val dark = isDarkColors
    return when (index) {
        1 -> if (dark) Color(0xFF4A3F12) else Color(0xFFFFF4D6)
        2 -> if (dark) Color(0xFF17306B) else Color(0xFFE5F1FF)
        3 -> if (dark) Color(0xFF5A1F3A) else Color(0xFFFFE6EE)
        4 -> if (dark) Color(0xFF154A38) else Color(0xFFE0F7EC)
        5 -> if (dark) Color(0xFF3A2A6B) else Color(0xFFEEE8FF)
        else -> MaterialTheme.colorScheme.surface
    }
}

/** (background, text) pair for tag chips: blue, yellow, pink, lavender, cyan. */
@Composable
fun tagColors(index: Int): Pair<Color, Color> {
    val dark = isDarkColors
    return when (index % 5) {
        0 -> if (dark) Color(0xFF1B3A6B) to Color(0xFFBFD8FF) else Color(0xFFDCEEFF) to Color(0xFF0B3A7A)
        1 -> if (dark) Color(0xFF5A4A12) to Color(0xFFFFE08A) else Color(0xFFFFE9A8) to Color(0xFF7A4B00)
        2 -> if (dark) Color(0xFF5A1F2A) to Color(0xFFFFC2CA) else Color(0xFFFFD9DC) to Color(0xFF8A1F2D)
        3 -> if (dark) Color(0xFF3A3A7A) to Color(0xFFD8DAFF) else Color(0xFFE3E4FF) to Color(0xFF2A2F7A)
        else -> if (dark) Color(0xFF0F4A5A) to Color(0xFFBDEFFA) else Color(0xFFCFF3FA) to Color(0xFF0B4A5A)
    }
}
