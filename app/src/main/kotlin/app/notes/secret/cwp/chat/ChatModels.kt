package app.notes.secret.cwp.chat

data class PublicProfile(val uid: String, val fullName: String, val username: String, val photoUrl: String = "")

data class ChatSummary(
    val id: String,
    val otherUid: String,
    val lastText: String,
    val lastSenderId: String,
    val updatedAt: Long,
    val unread: Int,
    val pinned: Boolean,
    val muted: Boolean,
    val archived: Boolean,
)

data class ChatMessage(
    val id: String,
    val senderId: String,
    val text: String,
    val createdAt: Long,
    /** Written locally, not yet confirmed by the server. */
    val pending: Boolean,
    val edited: Boolean,
    val deleted: Boolean,
    val replyToId: String?,
    val replyText: String?,
    val replySenderId: String?,
    /** uid -> emoji */
    val reactions: Map<String, String>,
    val deliveredAt: Long?,
    val readAt: Long?,
    /** "text", "image", "video", "audio" or "file". */
    val type: String = "text",
    /** Where the attachment is: chat_media/<chatId>/<Google Drive file id>. */
    val mediaPath: String? = null,
    /** Base64 key that opens the encrypted attachment on Google Drive (only chat members can read this message). */
    val mediaKey: String? = null,
    val mediaMime: String? = null,
    val mediaName: String? = null,
    val mediaSize: Long = 0L,
    /** Length of audio/voice messages. */
    val durationMs: Long = 0L,
) {
    val isMedia: Boolean get() = type != "text"
}

/** Short text for chat lists and reply quotes. */
fun ChatMessage.preview(): String = when {
    deleted -> "Deleted message"
    type == "image" -> "\uD83D\uDCF7 Photo"
    type == "video" -> "\uD83C\uDFA5 Video"
    type == "audio" -> if (durationMs > 0) "\uD83C\uDFA4 Voice message" else "\uD83C\uDFB5 Audio"
    type == "file" -> "\uD83D\uDCCE ${mediaName ?: "File"}"
    else -> text
}

const val MAX_MEDIA_BYTES = 25L * 1024 * 1024

fun mediaKindFor(mime: String): String = when {
    mime.startsWith("image/") -> "image"
    mime.startsWith("video/") -> "video"
    mime.startsWith("audio/") -> "audio"
    else -> "file"
}

enum class MessageStatus { Sending, Sent, Delivered, Read }

fun ChatMessage.status(): MessageStatus = when {
    pending -> MessageStatus.Sending
    readAt != null -> MessageStatus.Read
    deliveredAt != null -> MessageStatus.Delivered
    else -> MessageStatus.Sent
}

/** Two people always share one chat document, whichever of them starts it. */
fun chatIdFor(a: String, b: String): String = if (a < b) "${a}_$b" else "${b}_$a"

const val CHAT_PAGE_SIZE = 30L
val QUICK_REACTIONS = listOf("\uD83D\uDC4D", "\u2764\uFE0F", "\uD83D\uDE02", "\uD83D\uDE2E", "\uD83D\uDE22", "\uD83D\uDE4F")

const val STATUS_LIFETIME_MS = 24L * 60 * 60 * 1000

/** A 24-hour text update shown in the Updates tab. */
data class StatusPost(val id: String, val ownerUid: String, val text: String, val colorIndex: Int, val createdAt: Long)
