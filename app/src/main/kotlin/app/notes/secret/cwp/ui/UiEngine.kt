package app.notes.secret.cwp.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import app.notes.secret.cwp.uiconfig.UiConfig

/** The current remote design, provided once at the root of the app. Defaults to the built-in look. */
val LocalUiConfig = staticCompositionLocalOf { UiConfig() }

fun parseColor(hex: String, fallback: Color): Color =
    try { Color(android.graphics.Color.parseColor(hex)) } catch (e: IllegalArgumentException) { fallback }

/** Scales a corner radius by the configured corner scale. */
@Composable
fun cornerDp(base: Dp): Dp = base * LocalUiConfig.current.shapes.cornerScale

/** Scales a gap or padding by the configured spacing scale. */
@Composable
fun spaceDp(base: Dp): Dp = base * LocalUiConfig.current.spacing.scale

/** Animation duration in ms after applying the configured speed. 0 when animations are switched off. */
@Composable
fun animMs(base: Int): Int {
    val a = LocalUiConfig.current.animations
    return if (!a.enabled) 0 else (base / a.speed).toInt().coerceAtLeast(1)
}

/** (unselected, selected) icon for a navigation tab icon name from the configuration. */
fun navIcons(name: String): Pair<ImageVector, ImageVector> = when (name) {
    "dashboard" -> Icons.Outlined.Dashboard to Icons.Filled.Dashboard
    "notes" -> Icons.Outlined.Description to Icons.Filled.Description
    "folder" -> Icons.Outlined.Folder to Icons.Filled.Folder
    "folder_open" -> Icons.Outlined.FolderOpen to Icons.Filled.FolderOpen
    "collections" -> Icons.Outlined.Collections to Icons.Filled.Collections
    "star" -> Icons.Outlined.StarBorder to Icons.Filled.Star
    "favorite" -> Icons.Outlined.FavoriteBorder to Icons.Filled.Favorite
    "bookmark" -> Icons.Outlined.BookmarkBorder to Icons.Filled.Bookmark
    "menu" -> Icons.Outlined.Menu to Icons.Filled.Menu
    "settings" -> Icons.Outlined.Settings to Icons.Filled.Settings
    "more_horiz" -> Icons.Outlined.MoreHoriz to Icons.Filled.MoreHoriz
    else -> Icons.Outlined.Home to Icons.Filled.Home
}
