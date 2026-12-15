package app.notes.secret.cwp.uiconfig

import kotlinx.serialization.Serializable

/** Highest configuration schema this build understands. Newer configurations are ignored until the app is updated. */
const val SUPPORTED_SCHEMA_VERSION = 1

/**
 * The remotely editable design of the app. It is plain data (colours, numbers, switches, short texts): there is no
 * code, script or layout language in it, so a configuration can only choose between looks the app already contains.
 * Every default below is the app's built-in look, and mirrors backend/shared/default-ui-config.json.
 */
@Serializable
data class UiConfig(
    val schemaVersion: Int = SUPPORTED_SCHEMA_VERSION,
    val theme: ThemeCfg = ThemeCfg(),
    val typography: TypographyCfg = TypographyCfg(),
    val shapes: ShapesCfg = ShapesCfg(),
    val spacing: SpacingCfg = SpacingCfg(),
    val navigation: NavigationCfg = NavigationCfg(),
    val home: HomeCfg = HomeCfg(),
    val visibility: VisibilityCfg = VisibilityCfg(),
    val banners: List<BannerCfg> = emptyList(),
    val animations: AnimationsCfg = AnimationsCfg(),
    val splash: SplashCfg = SplashCfg(),
    val flags: FlagsCfg = FlagsCfg(),
)

@Serializable
data class Palette(
    val primary: String = "#1B5FEA",
    val secondary: String = "#FFB800",
    val background: String = "#FFFFFF",
    val surface: String = "#FFFFFF",
    val surfaceVariant: String = "#F1F4FA",
    val onBackground: String = "#0B1235",
    val onSurfaceVariant: String = "#5A6482",
    val error: String = "#E5364B",
) {
    companion object {
        val DARK = Palette(
            primary = "#4C8DFF", secondary = "#FFB800", background = "#000000", surface = "#111111",
            surfaceVariant = "#1C1C1E", onBackground = "#F2F2F2", onSurfaceVariant = "#A8A8AD", error = "#FF6B7D",
        )
    }
}

@Serializable data class ThemeCfg(val light: Palette = Palette(), val dark: Palette = Palette.DARK)
@Serializable data class TypographyCfg(val fontScale: Float = 1f, val fontFamily: String = "default")
@Serializable data class ShapesCfg(val cornerScale: Float = 1f, val cardElevation: Int = 3)
@Serializable data class SpacingCfg(val scale: Float = 1f)

@Serializable
data class NavTab(val id: String, val label: String, val icon: String, val visible: Boolean = true)

@Serializable
data class NavigationCfg(
    val style: String = "glass",
    val showLabels: Boolean = true,
    val tabs: List<NavTab> = listOf(
        NavTab("home", "Home", "home"),
        NavTab("folders", "Folders", "folder"),
        NavTab("favorites", "Favorites", "star"),
        NavTab("more", "More", "menu"),
    ),
)

@Serializable
data class HomeCfg(
    val title: String = "Notes",
    val showLogo: Boolean = true,
    val showSearch: Boolean = true,
    val showFolderChips: Boolean = true,
    val showFab: Boolean = true,
    val layout: String = "masonry",
    val cardStyle: String = "elevated",
    val searchPlaceholder: String = "Search notes\u2026",
)

@Serializable
data class VisibilityCfg(
    val drawerFingerprint: Boolean = true,
    val drawerCloudBackup: Boolean = true,
    val drawerHelp: Boolean = true,
    val drawerAbout: Boolean = true,
    val settingsSearch: Boolean = true,
    val settingsCloudBackup: Boolean = true,
    val settingsAbout: Boolean = true,
)

@Serializable
data class BannerCfg(
    val id: String,
    val message: String,
    val style: String = "info",
    val dismissible: Boolean = true,
    val startAt: String? = null,
    val endAt: String? = null,
    val actionLabel: String? = null,
    val actionUrl: String? = null,
)

@Serializable data class AnimationsCfg(val enabled: Boolean = true, val speed: Float = 1f)

@Serializable
data class SplashCfg(
    val enabled: Boolean = true,
    val background: String = "#FFFFFF",
    val title: String = "Notes App",
    val tagline: String = "Capture \u2022 Organize \u2022 Sync \u2022 Secure",
    val durationMs: Int = 900,
)

@Serializable data class FlagsCfg(val privateSpace: Boolean = true, val driveBackup: Boolean = true, val sharing: Boolean = true)
