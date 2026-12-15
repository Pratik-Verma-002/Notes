package app.notes.secret.cwp.uiconfig

import kotlinx.serialization.json.Json
import java.time.Instant

/**
 * Turns remote JSON into a [UiConfig], or explains why it must be refused. A refused configuration is never applied,
 * so the app keeps its last good design. The checks mirror backend/shared/ui-config.schema.json and validate.js.
 */
object UiConfigCodec {
    private val json = Json { ignoreUnknownKeys = true }
    private val COLOR = Regex("^#[0-9A-Fa-f]{6}$")
    private val BANNER_ID = Regex("^[a-z0-9_-]{1,32}$")
    private val HTTPS = Regex("^https://\\S{1,190}$")

    val TAB_ICONS = mapOf(
        "home" to setOf("home", "dashboard", "notes"),
        "folders" to setOf("folder", "folder_open", "collections"),
        "favorites" to setOf("star", "favorite", "bookmark"),
        "more" to setOf("menu", "settings", "more_horiz"),
    )

    sealed interface Result {
        data class Ok(val config: UiConfig) : Result
        data class Rejected(val reasons: List<String>) : Result
    }

    fun decode(text: String): Result {
        val cfg = try {
            json.decodeFromString(UiConfig.serializer(), text)
        } catch (e: Exception) {
            return Result.Rejected(listOf("unreadable: ${e.message?.take(120)}"))
        }
        val problems = validate(cfg)
        return if (problems.isEmpty()) Result.Ok(cfg) else Result.Rejected(problems)
    }

    fun encode(config: UiConfig): String = json.encodeToString(UiConfig.serializer(), config)

    fun validate(c: UiConfig): List<String> {
        val e = mutableListOf<String>()
        if (c.schemaVersion != SUPPORTED_SCHEMA_VERSION) e += "schemaVersion ${c.schemaVersion} is not supported"
        for ((name, p) in listOf("light" to c.theme.light, "dark" to c.theme.dark)) {
            listOf(p.primary, p.secondary, p.background, p.surface, p.surfaceVariant, p.onBackground, p.onSurfaceVariant, p.error)
                .forEach { if (!COLOR.matches(it)) e += "theme.$name: bad colour $it" }
        }
        if (c.typography.fontScale !in 0.85f..1.3f) e += "typography.fontScale out of range"
        if (c.typography.fontFamily !in setOf("default", "serif", "monospace", "cursive")) e += "typography.fontFamily unknown"
        if (c.shapes.cornerScale !in 0f..2f) e += "shapes.cornerScale out of range"
        if (c.shapes.cardElevation !in 0..12) e += "shapes.cardElevation out of range"
        if (c.spacing.scale !in 0.8f..1.4f) e += "spacing.scale out of range"
        if (c.navigation.style !in setOf("glass", "solid")) e += "navigation.style unknown"
        if (c.navigation.tabs.size !in 1..4) e += "navigation.tabs must have 1 to 4 tabs"
        val ids = c.navigation.tabs.map { it.id }
        if (ids.toSet().size != ids.size) e += "navigation.tabs: duplicate tab"
        val home = c.navigation.tabs.firstOrNull { it.id == "home" }
        if (home == null) e += "navigation.tabs: Home is required" else if (!home.visible) e += "navigation.tabs: Home cannot be hidden"
        c.navigation.tabs.forEach { t ->
            val allowed = TAB_ICONS[t.id]
            if (allowed == null) e += "navigation.tabs: unknown tab ${t.id}"
            else if (t.icon !in allowed) e += "navigation.tabs: icon ${t.icon} not allowed for ${t.id}"
            if (t.label.length !in 1..12) e += "navigation.tabs: label length"
        }
        if (c.home.title.length !in 1..24) e += "home.title length"
        if (c.home.searchPlaceholder.length !in 1..40) e += "home.searchPlaceholder length"
        if (c.home.layout !in setOf("masonry", "list", "compact")) e += "home.layout unknown"
        if (c.home.cardStyle !in setOf("elevated", "outlined", "flat")) e += "home.cardStyle unknown"
        if (c.banners.size > 3) e += "banners: at most 3"
        if (c.banners.map { it.id }.toSet().size != c.banners.size) e += "banners: duplicate id"
        c.banners.forEach { b ->
            if (!BANNER_ID.matches(b.id)) e += "banner id"
            if (b.message.length !in 1..160) e += "banner message length"
            if (b.style !in setOf("info", "success", "warning")) e += "banner style"
            if (b.actionUrl != null && !HTTPS.matches(b.actionUrl)) e += "banner actionUrl must be https"
            if (b.actionUrl != null && b.actionLabel.isNullOrBlank()) e += "banner actionLabel"
            if (b.actionLabel != null && b.actionLabel.length !in 1..20) e += "banner actionLabel length"
            val start = b.startAt?.let { parseTime(it) }
            val end = b.endAt?.let { parseTime(it) }
            if (b.startAt != null && start == null) e += "banner startAt format"
            if (b.endAt != null && end == null) e += "banner endAt format"
            if (start != null && end != null && !end.isAfter(start)) e += "banner endAt before startAt"
        }
        if (c.animations.speed !in 0.5f..2f) e += "animations.speed out of range"
        if (!COLOR.matches(c.splash.background)) e += "splash.background colour"
        if (c.splash.title.length !in 1..30) e += "splash.title length"
        if (c.splash.tagline.length > 60) e += "splash.tagline length"
        if (c.splash.durationMs !in 300..3000) e += "splash.durationMs out of range"
        return e
    }

    fun parseTime(text: String): Instant? = try { Instant.parse(text) } catch (e: Exception) { null }
}
