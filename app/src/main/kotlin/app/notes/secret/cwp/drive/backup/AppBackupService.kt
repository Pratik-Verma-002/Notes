package app.notes.secret.cwp.drive.backup

import android.content.Context
import android.os.Build
import app.notes.secret.cwp.chat.ArchivedChat
import app.notes.secret.cwp.chat.ChatArchive
import app.notes.secret.cwp.chat.ChatMessage
import app.notes.secret.cwp.chat.ChatRepository
import app.notes.secret.cwp.chat.toArchived
import app.notes.secret.cwp.notes.Note
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.coroutines.coroutineContext

/** What the person chose to back up. */
data class BackupOptions(
    val notes: Boolean = true,
    val chats: Boolean = true,
    val photos: Boolean = true,
    val videos: Boolean = true,
    val audio: Boolean = true,
    val files: Boolean = true,
) {
    val anyMedia: Boolean get() = photos || videos || audio || files
    val anything: Boolean get() = notes || chats || anyMedia
}

data class RestoreSummary(val notes: Int, val attachments: Int, val chats: Int, val messages: Int, val media: Int)

/** Order in which media is backed up after the text is safe. */
private enum class Kind(val label: String) { VIDEO("videos"), AUDIO("audio"), PHOTO("photos"), FILE("files") }

private class Item(val kind: Kind, val path: String, val size: Long, val load: suspend () -> ByteArray?)

private fun kindOf(typeOrMime: String): Kind = when {
    typeOrMime == "video" || typeOrMime.startsWith("video/") -> Kind.VIDEO
    typeOrMime == "audio" || typeOrMime.startsWith("audio/") -> Kind.AUDIO
    typeOrMime == "image" || typeOrMime.startsWith("image/") -> Kind.PHOTO
    else -> Kind.FILE
}

private fun BackupOptions.wants(kind: Kind) = when (kind) {
    Kind.VIDEO -> videos
    Kind.AUDIO -> audio
    Kind.PHOTO -> photos
    Kind.FILE -> files
}

/**
 * Builds Drive backups and puts them back. A backup is a set of one or more encrypted parts that share a creation
 * time: part 0 holds the notes and chat messages and is uploaded first; videos, audio, photos and files follow in
 * further parts, so a large library never delays the important text and never has to fit in memory at once.
 */
class AppBackupService(
    private val context: Context,
    private val uid: String,
    private val notes: () -> List<Note>,
    private val attachmentsDir: File,
    private val chatRepo: ChatRepository,
    private val archive: ChatArchive,
    private val mergeNotes: suspend (List<Note>) -> Unit,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val notesSerializer = ListSerializer(Note.serializer())

    /** Returns warnings about anything that had to be left out. */
    suspend fun backup(
        options: BackupOptions,
        manager: DriveBackupManager,
        passphrase: CharArray,
        onStage: (stage: String, done: Int, total: Int) -> Unit,
    ): List<String> = withContext(Dispatchers.IO) {
        require(options.anything) { "Choose something to back up." }
        val warnings = mutableListOf<String>()
        val setTime = System.currentTimeMillis()
        val noteList = if (options.notes) notes() else emptyList()
        var chatCount = 0
        var messageCount = 0
        val media = mutableListOf<Item>()

        // ---- Part 0: notes and chat messages --------------------------------------------------------------
        onStage("Backing up chats and notes", 0, 0)
        val first = linkedMapOf<String, ByteArray>()
        if (options.notes) first["notes.json"] = json.encodeToString(notesSerializer, noteList).toByteArray()
        for (note in noteList) for (a in note.attachments) {
            val f = File(attachmentsDir, a.id)
            val kind = kindOf(a.mime)
            if (f.exists() && options.wants(kind)) media += Item(kind, "attachments/${a.id}", f.length()) { f.readBytes() }
        }

        val tmp = File(context.cacheDir, "backup_tmp").apply { deleteRecursively(); mkdirs() }
        try {
            if (options.chats || options.anyMedia) {
                val chats = try {
                    chatRepo.chatsOnce()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    warnings += "Chats couldn't be read (no connection to the chat server)."
                    emptyList()
                }
                for ((i, chat) in chats.withIndex()) {
                    onStage("Reading chats", i + 1, chats.size)
                    val messages: List<ChatMessage> = try {
                        chatRepo.allMessages(chat.id)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        warnings += "One chat couldn't be read and was left out."
                        continue
                    }
                    if (messages.isEmpty()) continue
                    if (options.chats) {
                        val archived = ArchivedChat(chat.id, chat.otherUid, messages.map { it.toArchived() })
                        first["chats/${chat.id}/messages.json"] = json.encodeToString(ArchivedChat.serializer(), archived).toByteArray()
                        chatCount++
                        messageCount += messages.size
                    }
                    for (m in messages) {
                        if (m.deleted || m.mediaPath == null) continue
                        val kind = kindOf(m.type)
                        if (!options.wants(kind)) continue
                        media += Item(kind, "chats/${chat.id}/media/${m.id}", m.mediaSize) {
                            val f = chatRepo.downloadMedia(m, tmp)
                            f.readBytes().also { f.delete() }
                        }
                    }
                }
            }
            coroutineContext.ensureActive()

            var part = 0
            suspend fun upload(files: Map<String, ByteArray>, noteCount: Int, attachments: Int, chats: Int, messages: Int, audio: Int) {
                val manifest = BackupManifest(
                    appVersion = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "1.0",
                    createdAtEpochMs = setTime,
                    deviceLabel = Build.MODEL.orEmpty(),
                    noteCount = noteCount,
                    attachmentCount = attachments,
                    chatCount = chats,
                    messageCount = messages,
                    audioCount = audio,
                )
                val payload = BackupPayload(manifest, files)
                manager.backupNow(BackupSource { payload }, passphrase, "notes-backup-$setTime-p$part.nabk")
                part++
            }

            if (first.isNotEmpty()) upload(first, noteList.size, 0, chatCount, messageCount, 0)
            first.clear()

            // ---- Following parts: videos, audio, photos, files ------------------------------------------------
            media.sortBy { it.kind.ordinal }
            var batch = linkedMapOf<String, ByteArray>()
            var batchBytes = 0L
            var skipped = 0
            suspend fun flush() {
                if (batch.isEmpty()) return
                val attachments = batch.keys.count { it.startsWith("attachments/") }
                upload(batch, 0, attachments, 0, 0, batch.size - attachments)
                batch = linkedMapOf()
                batchBytes = 0L
            }
            for ((i, item) in media.withIndex()) {
                coroutineContext.ensureActive()
                onStage("Backing up ${item.kind.label}", i + 1, media.size)
                if (item.size > MAX_ITEM_BYTES) { skipped++; continue }
                if (batchBytes + item.size > PART_BYTES) flush()
                val bytes = try {
                    item.load()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                if (bytes == null) { skipped++; continue }
                batch[item.path] = bytes
                batchBytes += bytes.size
            }
            flush()
            if (skipped > 0) warnings += "$skipped file(s) were too large or couldn't be downloaded."
            if (part == 0) warnings += "There was nothing to back up."
        } finally {
            tmp.deleteRecursively()
        }
        warnings
    }

    /** Puts one verified part back on this phone. Newer notes already here are kept. */
    suspend fun restore(files: Map<String, ByteArray>): RestoreSummary = withContext(Dispatchers.IO) {
        var notesCount = 0; var attachments = 0; var chats = 0; var messages = 0; var media = 0
        files["notes.json"]?.let { bytes ->
            val list = json.decodeFromString(notesSerializer, bytes.decodeToString())
            mergeNotes(list)
            notesCount = list.size
        }
        attachmentsDir.mkdirs()
        for ((path, bytes) in files) {
            val parts = path.split("/")
            when {
                parts.size == 2 && parts[0] == "attachments" && parts[1].isNotBlank() -> {
                    val target = File(attachmentsDir, parts[1])
                    if (!target.exists()) { target.writeBytes(bytes); attachments++ }
                }
                parts.size == 3 && parts[0] == "chats" && parts[2] == "messages.json" -> {
                    val chat = json.decodeFromString(ArchivedChat.serializer(), bytes.decodeToString())
                    if (chat.chatId == parts[1]) { archive.write(chat); chats++; messages += chat.messages.size }
                }
                parts.size == 4 && parts[0] == "chats" && parts[2] == "media" -> { archive.saveMedia(parts[1], parts[3], bytes); media++ }
            }
        }
        RestoreSummary(notesCount, attachments, chats, messages, media)
    }

    private companion object {
        /** Target size of one media part (held in memory while it is encrypted). */
        const val PART_BYTES = 40L * 1024 * 1024
        const val MAX_ITEM_BYTES = 100L * 1024 * 1024
    }
}
