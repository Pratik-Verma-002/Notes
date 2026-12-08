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
)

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
