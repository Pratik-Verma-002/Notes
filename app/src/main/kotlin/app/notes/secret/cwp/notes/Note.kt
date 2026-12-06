package app.notes.secret.cwp.notes

import kotlinx.serialization.Serializable
import java.util.UUID

const val DEFAULT_FOLDER = "Personal"

/** These two always exist and cannot be renamed or deleted. */
val BUILT_IN_FOLDERS = listOf(DEFAULT_FOLDER, "Work")
fun isBuiltInFolder(name: String) = BUILT_IN_FOLDERS.any { it.equals(name, ignoreCase = true) }
const val CHECK_OFF = "\u2610 "
const val CHECK_ON = "\u2611 "

/** A file attached to a note. The bytes live in the app's private `attachments/` folder under [id]. */
@Serializable
data class Attachment(
    val id: String,
    val name: String,
    val mime: String,
    val sizeBytes: Long = 0L,
) {
    val isImage: Boolean get() = mime.startsWith("image/")
}

/** A single note. `id` is a stable UUID so backup/sync can reference it. All new fields have defaults, so old files still load. */
@Serializable
data class Note(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val content: String = "",
    val pinned: Boolean = false,
    val favorite: Boolean = false,
    val archived: Boolean = false,
    /** Epoch millis when moved to Recently Deleted; null = not deleted. */
    val deletedAt: Long? = null,
    /** 0 = none, 1..5 = yellow, blue, pink, green, purple. */
    val colorIndex: Int = 0,
    val folder: String = DEFAULT_FOLDER,
    val tags: List<String> = emptyList(),
    val attachments: List<Attachment> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)
