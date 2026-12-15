package app.notes.secret.cwp.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.notes.secret.cwp.settings.FontSize
import app.notes.secret.cwp.settings.ThemeMode
import app.notes.secret.cwp.uiconfig.Palette

// Default palette = the app's built-in look. At runtime the colours come from the remote UI configuration (see UiConfig).
val BrandAmber = Color(0xFFFFB800)
val SuccessGreen = Color(0xFF1FA971)
val DangerRed = Color(0xFFE5364B)

/** The accent colour, kept in observable state so code that still refers to BrandBlue follows remote changes. */
object Accent {
    private val state = mutableStateOf(Color(0xFF1B5FEA))
    val color: Color get() = state.value
    fun set(c: Color) { state.value = c }
}
val BrandBlue: Color get() = Accent.color

private fun mix(a: Color, b: Color, f: Float) = lerp(a, b, f)

/** Builds a complete Material colour scheme from the eight configurable palette colours. */
fun colorSchemeFor(p: Palette, dark: Boolean): ColorScheme {
    val primary = parseColor(p.primary, Color(0xFF1B5FEA))
    val secondary = parseColor(p.secondary, BrandAmber)
    val bg = parseColor(p.background, if (dark) Color.Black else Color.White)
    val surface = parseColor(p.surface, bg)
    val variant = parseColor(p.surfaceVariant, mix(bg, primary, 0.06f))
    val onBg = parseColor(p.onBackground, if (dark) Color.White else Color.Black)
    val onVariant = parseColor(p.onSurfaceVariant, onBg)
    val error = parseColor(p.error, DangerRed)
    val onPrimary = if (primary.luminance() > 0.55f) Color(0xFF0B1235) else Color.White
    return if (dark) {
        darkColorScheme(
            primary = primary, onPrimary = onPrimary,
            primaryContainer = mix(variant, primary, 0.12f), onPrimaryContainer = mix(primary, Color.White, 0.4f),
            secondary = secondary, background = bg, onBackground = onBg, surface = surface, onSurface = onBg,
            surfaceVariant = variant, onSurfaceVariant = onVariant, outlineVariant = mix(bg, onBg, 0.16f),
            surfaceContainerLowest = bg, surfaceContainerLow = surface, surfaceContainer = mix(surface, variant, 0.5f),
            surfaceContainerHigh = variant, surfaceContainerHighest = mix(variant, onBg, 0.08f), error = error,
        )
    } else {
        lightColorScheme(
            primary = primary, onPrimary = onPrimary,
            primaryContainer = mix(bg, primary, 0.12f), onPrimaryContainer = primary,
            secondary = secondary, background = bg, onBackground = onBg, surface = surface, onSurface = onBg,
            surfaceVariant = variant, onSurfaceVariant = onVariant, outlineVariant = mix(bg, onBg, 0.10f),
            surfaceContainerLowest = surface, surfaceContainerLow = surface, surfaceContainer = surface,
            surfaceContainerHigh = surface, surfaceContainerHighest = variant, error = error,
        )
    }
}

/** App theme. Colours, type scale, font family, corner scale and animation settings come from the remote UI config. */
@Composable
fun NotesTheme(mode: ThemeMode, fontSize: FontSize, content: @Composable () -> Unit) {
    val ui = LocalUiConfig.current
    val dark = mode == ThemeMode.Dark
    val scheme = remember(ui.theme, dark) { colorSchemeFor(if (dark) ui.theme.dark else ui.theme.light, dark) }
    val c = ui.shapes.cornerScale
    val shapes = remember(c) {
        Shapes(
            extraSmall = RoundedCornerShape((4 * c).dp), small = RoundedCornerShape((8 * c).dp), medium = RoundedCornerShape((12 * c).dp),
            large = RoundedCornerShape((16 * c).dp), extraLarge = RoundedCornerShape((28 * c).dp),
        )
    }
    val family = when (ui.typography.fontFamily) {
        "serif" -> FontFamily.Serif
        "monospace" -> FontFamily.Monospace
        "cursive" -> FontFamily.Cursive
        else -> FontFamily.Default
    }
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, density.fontScale * fontSize.scale * ui.typography.fontScale),
    ) {
        MaterialTheme(colorScheme = scheme, shapes = shapes) {
            ProvideTextStyle(TextStyle(fontFamily = family), content)
        }
    }
}

val isDarkColors: Boolean
    @Composable get() = MaterialTheme.colorScheme.background.luminance() < 0.5f

/** Very light wash behind every screen: white stays dominant in light mode. */
@Composable
fun screenBrush(): Brush {
    val bg = MaterialTheme.colorScheme.background
    val tint = MaterialTheme.colorScheme.primary
    return if (isDarkColors) Brush.verticalGradient(listOf(lerp(bg, tint, 0.05f), bg))
    else Brush.verticalGradient(listOf(bg, lerp(bg, tint, 0.04f)))
}

/** Subtle card shadow used across the app. */
fun Modifier.softShadow(shape: Shape, elevation: Dp = 3.dp): Modifier =
    if (elevation.value <= 0f) this
    else shadow(elevation = elevation, shape = shape, ambientColor = Color(0x261E3A8A), spotColor = Color(0x261E3A8A))

val NoteDotColors = listOf(Color(0xFFFFC83D), Color(0xFF2F7BFF), Color(0xFFFF5FA8), Color(0xFF3DD6A5), Color(0xFF8E5BFF))

/** Card tint for a note colour index (0 = white). */
@Composable
fun noteContainerColor(index: Int): Color {
    val dark = isDarkColors
    return when (index) {
        1 -> if (dark) Color(0xFF3A3315) else Color(0xFFFFF4D6)
        2 -> if (dark) Color(0xFF1D2733) else Color(0xFFE5F1FF)
        3 -> if (dark) Color(0xFF3A1F2A) else Color(0xFFFFE6EE)
        4 -> if (dark) Color(0xFF17302A) else Color(0xFFE0F7EC)
        5 -> if (dark) Color(0xFF2B2440) else Color(0xFFEEE8FF)
        else -> MaterialTheme.colorScheme.surface
    }
}

/** (background, text) pair for tag chips: blue, yellow, pink, lavender, cyan. */
@Composable
fun tagColors(index: Int): Pair<Color, Color> {
    val dark = isDarkColors
    return when (index % 5) {
        0 -> if (dark) Color(0xFF1F2A3A) to Color(0xFFBFD8FF) else Color(0xFFDCEEFF) to Color(0xFF0B3A7A)
        1 -> if (dark) Color(0xFF5A4A12) to Color(0xFFFFE08A) else Color(0xFFFFE9A8) to Color(0xFF7A4B00)
        2 -> if (dark) Color(0xFF5A1F2A) to Color(0xFFFFC2CA) else Color(0xFFFFD9DC) to Color(0xFF8A1F2D)
        3 -> if (dark) Color(0xFF2B2B45) to Color(0xFFD8DAFF) else Color(0xFFE3E4FF) to Color(0xFF2A2F7A)
        else -> if (dark) Color(0xFF173238) to Color(0xFFBDEFFA) else Color(0xFFCFF3FA) to Color(0xFF0B4A5A)
    }
}
