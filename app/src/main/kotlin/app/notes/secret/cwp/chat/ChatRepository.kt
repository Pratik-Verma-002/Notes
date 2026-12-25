package app.notes.secret.cwp.chat

import android.net.Uri
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.io.File
import java.util.UUID

/**
 * All chat reads and writes. Messages live in `chats/{chatId}/messages` and are read in pages of [CHAT_PAGE_SIZE]:
 * a live listener on the newest page, and one-shot queries for older pages. Firestore's offline cache keeps recent
 * chats readable without a connection, and messages sent offline are delivered when the phone reconnects.
 */
class ChatRepository(private val myUid: String, private val media: ChatMediaTransfer? = null) {
    private val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()
    private fun chatRef(chatId: String) = db.collection("chats").document(chatId)
    private fun messages(chatId: String) = chatRef(chatId).collection("messages")

    // ---- profiles / search ----------------------------------------------------------------------------------

    suspend fun profile(uid: String): PublicProfile? {
        val d = db.collection("profiles").document(uid).get().await()
        if (!d.exists()) return null
        return PublicProfile(uid, d.getString("fullName").orEmpty(), d.getString("username").orEmpty(), d.getString("photoUrl").orEmpty())
    }

    /** Exact username only. Prefix search is deliberately not offered, so the user list cannot be harvested. */
    suspend fun findByUsername(raw: String): PublicProfile? {
        val u = raw.trim().lowercase().removePrefix("@")
        if (!USERNAME.matches(u)) return null
        val uid = db.collection("usernames").document(u).get().await().getString("uid") ?: return null
        return profile(uid)
    }

    // ---- chat list --------------------------------------------------------------------------------------------

    fun chats(): Flow<List<ChatSummary>> = callbackFlow {
        val reg = db.collection("chats").whereArrayContains("participants", myUid).limit(100)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    close(err)
                    return@addSnapshotListener
                }
                trySend(snap?.documents.orEmpty().mapNotNull { parseChat(it) })
            }
        awaitClose { reg.remove() }
    }

    /** Creates the chat document the first time two people talk. Returns its id. */
    suspend fun ensureChat(otherUid: String): String {
        val id = chatIdFor(myUid, otherUid)
        val ref = chatRef(id)
        if (!ref.get().await().exists()) {
            ref.set(
                mapOf(
                    "participants" to listOf(myUid, otherUid),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "unread" to mapOf(myUid to 0, otherUid to 0),
                    "pinnedBy" to emptyList<String>(),
                    "mutedBy" to emptyList<String>(),
                    "archivedBy" to emptyList<String>(),
                )
            ).await()
        }
        return id
    }

    suspend fun setFlag(chatId: String, field: String, on: Boolean) {
        chatRef(chatId).update(field, if (on) FieldValue.arrayUnion(myUid) else FieldValue.arrayRemove(myUid)).await()
    }

    suspend fun resetUnread(chatId: String) {
        chatRef(chatId).update("unread.$myUid", 0).await()
    }

    // ---- messages ---------------------------------------------------------------------------------------------

    /** Live newest page, newest message first. */
    fun latestMessages(chatId: String): Flow<List<ChatMessage>> = callbackFlow {
        val reg = messages(chatId).orderBy("createdAt", Query.Direction.DESCENDING).limit(CHAT_PAGE_SIZE)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    close(err)
                    return@addSnapshotListener
                }
                trySend(snap?.documents.orEmpty().mapNotNull { parseMessage(it) })
            }
        awaitClose { reg.remove() }
    }

    /**
     * The page of messages older than [oldest]. The cursor is the message's timestamp (no extra document read), and a
     * freshly started app that has not reached the server yet gets a few automatic retries instead of an error.
     */
    suspend fun older(chatId: String, oldest: ChatMessage): List<ChatMessage> {
        val cursor = com.google.firebase.Timestamp(java.util.Date(oldest.createdAt))
        val query = messages(chatId).orderBy("createdAt", Query.Direction.DESCENDING).startAfter(cursor).limit(CHAT_PAGE_SIZE)
        val snap = retrying {
            try {
                query.get(Source.SERVER).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Offline: fall back to whatever this phone has cached.
                val cached = runCatching { query.get(Source.CACHE).await() }.getOrNull()
                if (cached != null && !cached.isEmpty) cached else throw e
            }
        }
        return snap.documents.mapNotNull { parseMessage(it) }
    }

    /** Every message of a chat, oldest first, for backups (up to [max]). */
    suspend fun allMessages(chatId: String, max: Int = 20_000): List<ChatMessage> {
        val out = ArrayList<ChatMessage>()
        var page = retrying { messages(chatId).orderBy("createdAt", Query.Direction.DESCENDING).limit(CHAT_PAGE_SIZE * 10).get(Source.SERVER).await() }
            .documents.mapNotNull { parseMessage(it) }
        while (page.isNotEmpty() && out.size < max) {
            out += page
            if (page.size < CHAT_PAGE_SIZE * 10) break
            page = older(chatId, page.last())
        }
        return out.sortedBy { it.createdAt }
    }

    /** One-shot read of the chat list (for backups and the calls tab). */
    suspend fun chatsOnce(): List<ChatSummary> =
        retrying { db.collection("chats").whereArrayContains("participants", myUid).limit(100).get(Source.SERVER).await() }
            .documents.mapNotNull { parseChat(it) }

    private suspend fun <T> retrying(times: Int = 3, block: suspend () -> T): T {
        var last: Exception? = null
        for (i in 0 until times) {
            try {
                return block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                if (i < times - 1) delay(800L * (i + 1))
            }
        }
        throw last ?: IllegalStateException("Request failed")
    }

    // ---- updates (24-hour text statuses) ------------------------------------------------------------------------

    private fun statusItems(uid: String) = db.collection("statuses").document(uid).collection("items")

    suspend fun postStatus(text: String, colorIndex: Int) {
        val now = System.currentTimeMillis()
        statusItems(myUid).document().set(
            mapOf(
                "text" to text.take(500),
                "color" to colorIndex.toLong(),
                "createdAt" to FieldValue.serverTimestamp(),
                "expiresAt" to com.google.firebase.Timestamp(java.util.Date(now + STATUS_LIFETIME_MS)),
            )
        ).await()
    }

    suspend fun deleteStatus(id: String) {
        statusItems(myUid).document(id).delete().await()
    }

    /** Live (not yet expired) statuses of one person, oldest first. */
    suspend fun statusesOf(uid: String): List<StatusPost> {
        val now = com.google.firebase.Timestamp(java.util.Date())
        val snap = statusItems(uid).whereGreaterThan("expiresAt", now).get().await()
        return snap.documents.mapNotNull { d ->
            val text = d.getString("text") ?: return@mapNotNull null
            StatusPost(
                id = d.id, ownerUid = uid, text = text, colorIndex = (d.getLong("color") ?: 0L).toInt(),
                createdAt = ts(d, "createdAt") ?: System.currentTimeMillis(),
            )
        }.sortedBy { it.createdAt }
    }

    suspend fun send(chatId: String, otherUid: String, text: String, reply: ChatMessage?) {
        val ref = messages(chatId).document()
        val data = mutableMapOf<String, Any>(
            "senderId" to myUid,
            "type" to "text",
            "text" to text,
            "createdAt" to FieldValue.serverTimestamp(),
            "edited" to false,
            "deleted" to false,
            "reactions" to emptyMap<String, String>(),
        )
        if (reply != null) {
            data["replyToId"] = reply.id
            data["replyText"] = reply.preview().take(120)
            data["replySenderId"] = reply.senderId
        }
        val batch = db.batch()
        batch.set(ref, data)
        batch.update(
            chatRef(chatId),
            mapOf(
                "lastMessage" to mapOf("text" to text.take(120), "senderId" to myUid),
                "updatedAt" to FieldValue.serverTimestamp(),
                "unread.$otherUid" to FieldValue.increment(1),
            ),
        )
        batch.commit().await()
    }


    /**
     * Uploads a file to Firebase Storage (chat_media/<chatId>/..., readable only by the two members) and then posts the
     * message. If the upload fails nothing is posted.
     */
    suspend fun sendMedia(
        chatId: String, otherUid: String, file: File, kind: String, mime: String, name: String,
        sizeBytes: Long, durationMs: Long, reply: ChatMessage?,
        onProgress: (Float) -> Unit = {},
    ) {
        val transfer = media ?: throw app.notes.secret.cwp.drive.DriveException.NotAuthorized()
        // The encrypted file goes to the sender's Google Drive; Firebase only carries the chat message.
        val up = transfer.upload(file, onProgress)
        val path = "chat_media/$chatId/${up.fileId}"
        val msg = messages(chatId).document()
        val data = mutableMapOf<String, Any>(
            "senderId" to myUid, "type" to kind, "text" to "", "createdAt" to FieldValue.serverTimestamp(),
            "edited" to false, "deleted" to false, "reactions" to emptyMap<String, String>(),
            "mediaPath" to path, "mediaKey" to up.keyBase64, "mediaMime" to mime, "mediaName" to name.take(120), "mediaSize" to sizeBytes, "durationMs" to durationMs,
        )
        if (reply != null) {
            data["replyToId"] = reply.id
            data["replyText"] = reply.preview().take(120)
            data["replySenderId"] = reply.senderId
        }
        val label = when (kind) {
            "image" -> "\uD83D\uDCF7 Photo"
            "video" -> "\uD83C\uDFA5 Video"
            "audio" -> if (durationMs > 0) "\uD83C\uDFA4 Voice message" else "\uD83C\uDFB5 Audio"
            else -> "\uD83D\uDCCE ${name.take(60)}"
        }
        val batch = db.batch()
        batch.set(msg, data)
        batch.update(
            chatRef(chatId),
            mapOf(
                "lastMessage" to mapOf("text" to label, "senderId" to myUid),
                "updatedAt" to FieldValue.serverTimestamp(),
                "unread.$otherUid" to FieldValue.increment(1),
            ),
        )
        batch.commit().await()
    }

    suspend fun deleteDriveCopy(fileId: String) { media?.deleteQuietly(fileId) }

    /** Downloads an attachment from Google Drive into [dir] (once), decrypts it and returns the local file. */
    suspend fun downloadMedia(m: ChatMessage, dir: File): File {
        val path = m.mediaPath ?: throw IllegalArgumentException("No attachment")
        val key = m.mediaKey ?: throw java.io.IOException("This attachment was sent with an older version of the app and can't be opened.")
        val transfer = media ?: throw java.io.IOException("Connect Google Drive to open attachments.")
        dir.mkdirs()
        val file = File(dir, m.id)
        if (file.exists() && file.length() > 0) return file
        val tmp = File(dir, m.id + ".part")
        transfer.download(path.substringAfterLast('/'), key, tmp)
        if (!tmp.renameTo(file)) throw java.io.IOException("Could not save attachment")
        return file
    }

    suspend fun edit(chatId: String, messageId: String, text: String) {
        messages(chatId).document(messageId).update(mapOf("text" to text, "edited" to true)).await()
    }

    /** Soft delete: everyone sees "This message was deleted". */
    suspend fun delete(chatId: String, messageId: String) {
        messages(chatId).document(messageId).update(mapOf("text" to "", "deleted" to true)).await()
    }

    /** Pass null to remove your reaction. */
    suspend fun react(chatId: String, messageId: String, emoji: String?) {
        messages(chatId).document(messageId).update("reactions.$myUid", emoji ?: FieldValue.delete()).await()
    }

    /** Marks incoming messages as delivered (and read when the conversation is open). */
    suspend fun markIncoming(chatId: String, list: List<ChatMessage>, read: Boolean) {
        val targets = list.filter { it.senderId != myUid && !it.pending && (it.deliveredAt == null || (read && it.readAt == null)) }.take(25)
        if (targets.isEmpty()) return
        val batch = db.batch()
        for (m in targets) {
            val u = mutableMapOf<String, Any>()
            if (m.deliveredAt == null) u["deliveredAt"] = FieldValue.serverTimestamp()
            if (read && m.readAt == null) u["readAt"] = FieldValue.serverTimestamp()
            batch.update(messages(chatId).document(m.id), u)
        }
        batch.commit().await()
    }

    /** From the chat list: the phone has received the newest messages, so mark them delivered. */
    suspend fun markDeliveredLatest(chatId: String) {
        val snap = messages(chatId).orderBy("createdAt", Query.Direction.DESCENDING).limit(20).get().await()
        markIncoming(chatId, snap.documents.mapNotNull { parseMessage(it) }, read = false)
    }

    // ---- parsing ----------------------------------------------------------------------------------------------

    private fun ts(doc: DocumentSnapshot, field: String): Long? =
        doc.getTimestamp(field, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time

    private fun parseChat(doc: DocumentSnapshot): ChatSummary? {
        val participants = (doc.get("participants") as? List<*>)?.filterIsInstance<String>() ?: return null
        val other = participants.firstOrNull { it != myUid } ?: return null
        val last = doc.get("lastMessage") as? Map<*, *>
        val unread = ((doc.get("unread") as? Map<*, *>)?.get(myUid) as? Number)?.toInt() ?: 0
        fun flag(field: String) = (doc.get(field) as? List<*>)?.contains(myUid) == true
        return ChatSummary(
            id = doc.id,
            otherUid = other,
            lastText = last?.get("text") as? String ?: "",
            lastSenderId = last?.get("senderId") as? String ?: "",
            updatedAt = ts(doc, "updatedAt") ?: 0L,
            unread = unread,
            pinned = flag("pinnedBy"),
            muted = flag("mutedBy"),
            archived = flag("archivedBy"),
        )
    }

    private fun parseMessage(doc: DocumentSnapshot): ChatMessage? {
        val sender = doc.getString("senderId") ?: return null
        val reactions = (doc.get("reactions") as? Map<*, *>)
            ?.mapNotNull { (k, v) -> if (k is String && v is String) k to v else null }?.toMap().orEmpty()
        return ChatMessage(
            id = doc.id,
            senderId = sender,
            text = doc.getString("text").orEmpty(),
            createdAt = ts(doc, "createdAt") ?: System.currentTimeMillis(),
            pending = doc.metadata.hasPendingWrites(),
            edited = doc.getBoolean("edited") == true,
            deleted = doc.getBoolean("deleted") == true,
            replyToId = doc.getString("replyToId"),
            replyText = doc.getString("replyText"),
            replySenderId = doc.getString("replySenderId"),
            reactions = reactions,
            deliveredAt = ts(doc, "deliveredAt"),
            readAt = ts(doc, "readAt"),
            type = doc.getString("type") ?: "text",
            mediaPath = doc.getString("mediaPath"),
            mediaKey = doc.getString("mediaKey"),
            mediaMime = doc.getString("mediaMime"),
            mediaName = doc.getString("mediaName"),
            mediaSize = doc.getLong("mediaSize") ?: 0L,
            durationMs = doc.getLong("durationMs") ?: 0L,
        )
    }

    private companion object {
        val USERNAME = Regex("^[a-z][a-z0-9_.]{2,19}$")
    }
}
