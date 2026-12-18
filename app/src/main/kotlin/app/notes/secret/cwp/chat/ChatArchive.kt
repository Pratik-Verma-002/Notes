package app.notes.secret.cwp.chat

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
data class ArchivedMessage(
    val id: String,
    val senderId: String,
    val text: String = "",
    val createdAt: Long,
    val edited: Boolean = false,
    val deleted: Boolean = false,
    val replyText: String? = null,
    val replySenderId: String? = null,
    val type: String = "text",
    val mediaMime: String? = null,
    val mediaName: String? = null,
    val mediaSize: Long = 0L,
    val durationMs: Long = 0L,
    val reactions: Map<String, String> = emptyMap(),
)

@Serializable
data class ArchivedChat(val chatId: String, val otherUid: String, val messages: List<ArchivedMessage>)

fun ChatMessage.toArchived() = ArchivedMessage(
    id = id, senderId = senderId, text = text, createdAt = createdAt, edited = edited, deleted = deleted,
    replyText = replyText, replySenderId = replySenderId, type = type, mediaMime = mediaMime, mediaName = mediaName,
    mediaSize = mediaSize, durationMs = durationMs, reactions = reactions,
)

/**
 * Chat history restored from a Drive backup, kept on this phone. The live chat in Firestore stays the source of
 * truth; the archive only fills in messages (and voice/audio files) that the server no longer returns.
 * Everything is encrypted at rest with a non-exportable Android Keystore key, so no chat text or audio sits on the
 * phone as a readable file. Decrypted audio is only written to the conversation's cache folder, which is wiped when
 * the conversation closes.
 */
class ChatArchive(private val dir: File, private val keyAlias: String) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun chatFile(chatId: String) = File(dir, "$chatId.json.enc")
    private fun mediaDir(chatId: String) = File(dir, "${chatId}_media")

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build()
        )
        return gen.generateKey()
    }

    private fun seal(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return c.iv + c.doFinal(plain)
    }

    private fun open(blob: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob.copyOfRange(0, 12))) }
        return c.doFinal(blob, 12, blob.size - 12)
    }

    fun write(chat: ArchivedChat) {
        dir.mkdirs()
        chatFile(chat.chatId).writeBytes(seal(json.encodeToString(ArchivedChat.serializer(), chat).toByteArray()))
    }

    fun saveMedia(chatId: String, messageId: String, bytes: ByteArray) {
        val d = mediaDir(chatId); d.mkdirs()
        File(d, messageId).writeBytes(seal(bytes))
    }

    /** Decrypts an archived attachment into [tmpDir] and returns it (null if this message has none). */
    fun mediaFile(chatId: String, messageId: String, tmpDir: File): File? {
        val src = File(mediaDir(chatId), messageId)
        if (!src.exists() || src.length() <= 12) return null
        tmpDir.mkdirs()
        val out = File(tmpDir, "archived_$messageId")
        if (out.exists() && out.length() > 0) return out
        return runCatching { out.writeBytes(open(src.readBytes())); out }.getOrNull()
    }

    fun messages(chatId: String): List<ChatMessage> {
        val f = chatFile(chatId)
        if (!f.exists()) return emptyList()
        val chat = runCatching { json.decodeFromString(ArchivedChat.serializer(), open(f.readBytes()).decodeToString()) }.getOrNull()
            ?: return emptyList()
        return chat.messages.map {
            ChatMessage(
                id = it.id, senderId = it.senderId, text = it.text, createdAt = it.createdAt, pending = false,
                edited = it.edited, deleted = it.deleted, replyToId = null, replyText = it.replyText,
                replySenderId = it.replySenderId, reactions = it.reactions, deliveredAt = it.createdAt, readAt = it.createdAt,
                type = it.type, mediaPath = null, mediaMime = it.mediaMime, mediaName = it.mediaName,
                mediaSize = it.mediaSize, durationMs = it.durationMs,
            )
        }
    }
}
