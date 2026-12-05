package app.notes.secret.cwp.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Colours taken from the app logo: deep blue glass with a gold accent.
private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB300),
    onPrimary = Color(0xFF1A1200),
    secondary = Color(0xFF5FA8FF),
    background = Color(0xFF050D2E),
    onBackground = Color(0xFFEAF0FF),
    surface = Color(0xFF0B1647),
    onSurface = Color(0xFFEAF0FF),
    surfaceVariant = Color(0xFF14246B),
    onSurfaceVariant = Color(0xFFC3D0FF),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF1B3FD1),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFFB77900),
    background = Color(0xFFF4F7FF),
    onBackground = Color(0xFF0B1647),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0B1647),
    surfaceVariant = Color(0xFFE3EAFF),
    onSurfaceVariant = Color(0xFF33407A),
)

@Composable
fun NotesTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors, content = content)
}
