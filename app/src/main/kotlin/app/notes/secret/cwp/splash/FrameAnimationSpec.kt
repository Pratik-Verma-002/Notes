package app.notes.secret.cwp.splash

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Validated description of a frame animation (the contents of `animation.json`).
 *
 * [framePaths] is in playback order and holds one entry per frame. An entry is `null` when the JSON referenced a
 * frame whose file does not exist; the player holds the previous picture for such a frame instead of failing.
 * Paths are relative to the directory that contains `animation.json`.
 */
data class FrameAnimationSpec(
    val name: String,
    val fps: Float,
    val width: Int,
    val height: Int,
    val framePaths: List<String?>,
) {
    val frameCount: Int get() = framePaths.size
    val durationSeconds: Float get() = frameCount / fps
}

sealed interface SpecResult {
    data class Valid(val spec: FrameAnimationSpec, val warnings: List<String>) : SpecResult
    data class Invalid(val reason: String) : SpecResult
}

/**
 * Parses and validates `animation.json`. Pure Kotlin (no Android classes) so it is unit-testable on the JVM.
 * It never throws: every problem becomes [SpecResult.Invalid] or a warning.
 */
object FrameAnimationParser {
    const val DEFAULT_FPS = 40f
    const val MAX_FPS = 120f
    private const val MAX_FRAMES = 20_000

    private val json = Json { isLenient = false; ignoreUnknownKeys = true }

    /** @param fileExists tells whether a frame path (relative to the animation directory) exists on disk / in assets. */
    fun parse(text: String, fileExists: (String) -> Boolean): SpecResult {
        val root = try {
            json.parseToJsonElement(text).jsonObject
        } catch (e: Exception) {
            return SpecResult.Invalid("animation.json is not valid JSON: ${e.message?.take(120)}")
        }
        val warnings = mutableListOf<String>()

        val fps = (root["fps"] as? JsonPrimitive)?.doubleOrNull?.toFloat()
            ?.takeIf { it > 0f && it <= MAX_FPS }
            ?: DEFAULT_FPS.also { if (root["fps"] != null) warnings += "Invalid fps, using $DEFAULT_FPS" }

        val framesJson = root["frames"] as? JsonArray ?: return SpecResult.Invalid("animation.json has no \"frames\" array")
        if (framesJson.isEmpty()) return SpecResult.Invalid("\"frames\" is empty")
        if (framesJson.size > MAX_FRAMES) return SpecResult.Invalid("Too many frames (${framesJson.size})")

        data class Entry(val order: Int, val index: Int?, val path: String)

        val entries = framesJson.mapIndexedNotNull { order, el ->
            val o = el as? JsonObject
            val file = (o?.get("file") as? JsonPrimitive)?.contentOrNull
            if (file == null || !isSafePath(file)) {
                warnings += "Frame #$order has an invalid \"file\" and was skipped"
                null
            } else {
                Entry(order, (o["index"] as? JsonPrimitive)?.intOrNull, file)
            }
        }
        if (entries.isEmpty()) return SpecResult.Invalid("No frame has a usable \"file\" path")

        // Prefer the declared "index" when it is present and unique on every frame; otherwise keep file order.
        val indexes = entries.map { it.index }
        val ordered = if (indexes.all { it != null } && indexes.toSet().size == indexes.size) entries.sortedBy { it.index } else entries

        var missing = 0
        val paths = ordered.map { e ->
            if (fileExists(e.path)) e.path else { missing++; null }
        }
        if (missing == paths.size) return SpecResult.Invalid("None of the ${paths.size} referenced frames exist")
        if (missing > 0) warnings += "$missing of ${paths.size} frames are missing; the previous picture is held for them"

        val declared = (root["totalFrames"] as? JsonPrimitive)?.intOrNull
        if (declared != null && declared != paths.size) warnings += "totalFrames=$declared but ${paths.size} frames are listed"

        val width = (root["width"] as? JsonPrimitive)?.intOrNull ?: 0
        val height = (root["height"] as? JsonPrimitive)?.intOrNull ?: 0
        val name = (root["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        return SpecResult.Valid(FrameAnimationSpec(name, fps, width.coerceAtLeast(0), height.coerceAtLeast(0), paths), warnings)
    }

    /** Relative, no parent traversal, no absolute path, no scheme. */
    internal fun isSafePath(p: String): Boolean =
        p.isNotBlank() && !p.startsWith("/") && !p.contains("..") && !p.contains("\\") && !p.contains(":")
}
