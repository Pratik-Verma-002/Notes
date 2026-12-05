package app.notes.secret.cwp.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import app.notes.secret.cwp.settings.FontSize
import app.notes.secret.cwp.settings.ThemeMode

// Palette taken from the design mockup: royal blue primary, amber accent, pale blue-lavender backgrounds, navy text.
val BrandBlue = Color(0xFF1E63F0)
val BrandAmber = Color(0xFFFFB800)
val SuccessGreen = Color(0xFF22B573)
val DangerRed = Color(0xFFE5364B)

private val LightColors = lightColorScheme(
    primary = BrandBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE8FF),
    onPrimaryContainer = BrandBlue,
    secondary = BrandAmber,
    background = Color(0xFFF1F5FF),
    onBackground = Color(0xFF0A1A4F),
    surface = Color.White,
    onSurface = Color(0xFF0A1A4F),
    surfaceVariant = Color(0xFFE8EFFF),
    onSurfaceVariant = Color(0xFF55618F),
    outlineVariant = Color(0xFFD5DEF5),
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
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * fontSize.scale)) {
        MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, content = content)
    }
}

val isDarkColors: Boolean
    @Composable get() = MaterialTheme.colorScheme.background.luminance() < 0.5f

/** Soft lavender-to-white wash used behind every screen, like the mockup. */
@Composable
fun screenBrush(): Brush =
    if (isDarkColors) Brush.verticalGradient(listOf(Color(0xFF0B1650), Color(0xFF081029)))
    else Brush.verticalGradient(listOf(Color(0xFFE6EEFF), Color(0xFFF7F9FF)))

val NoteDotColors = listOf(Color(0xFFFFC83D), Color(0xFF2F7BFF), Color(0xFFFF5FA8), Color(0xFF3DD6A5), Color(0xFF8E5BFF))

/** Card tint for a note colour index (0 = none). */
@Composable
fun noteContainerColor(index: Int): Color {
    val dark = isDarkColors
    return when (index) {
        1 -> if (dark) Color(0xFF4A3F12) else Color(0xFFFFF1C9)
        2 -> if (dark) Color(0xFF17306B) else Color(0xFFE1ECFF)
        3 -> if (dark) Color(0xFF5A1F3A) else Color(0xFFFFE3EF)
        4 -> if (dark) Color(0xFF154A38) else Color(0xFFDDF6EA)
        5 -> if (dark) Color(0xFF3A2A6B) else Color(0xFFEBE4FF)
        else -> MaterialTheme.colorScheme.surface
    }
}
