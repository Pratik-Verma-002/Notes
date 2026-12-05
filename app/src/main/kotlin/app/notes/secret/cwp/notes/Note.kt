package app.notes.secret.cwp.notes

import kotlinx.serialization.Serializable
import java.util.UUID

/** A single note. `id` is a stable UUID so sync/backup can reference it later. */
@Serializable
data class Note(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val content: String = "",
    val pinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)
