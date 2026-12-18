package app.notes.secret.cwp.drive.backup

import android.content.Context
import android.os.Build
import app.notes.secret.cwp.chat.ArchivedChat
import app.notes.secret.cwp.chat.ChatArchive
import app.notes.secret.cwp.chat.ChatRepository
import app.notes.secret.cwp.chat.toArchived
import app.notes.secret.cwp.notes.Note
import app.notes.secret.cwp.notes.NotesViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

data class RestoreSummary(val notes: Int, val attachments: Int, val chats: Int, val messages: Int, val audio: Int)

/**
 * Builds what goes into a Drive backup (notes, every attachment including audio, and optionally the chat history
 * with its voice/audio messages) and puts a restored backup back. The backup is encrypted with the person's passphrase
 * before it leaves the phone (see DriveBackupManager).
 */
class AppBackupService(
    private val context: Context,
    private val uid: String,
    private val vm: NotesViewModel,
    private val chatRepo: ChatRepository,
    private val archive: ChatArchive,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val notesSerializer = ListSerializer(Note.serializer())

    /** Collected for the last [source] run: things that could not be included (shown to the person after the backup). */
    val warnings = mutableListOf<String>()

    fun source(includeChats: Boolean, onProgress: (String) -> Unit): BackupSource = BackupSource {
        withContext(Dispatchers.IO) { collect(includeChats, onProgress) }
    }

    private suspend fun collect(includeChats: Boolean, onProgress: (String) -> Unit): BackupPayload {
        warnings.clear()
        val files = linkedMapOf<String, ByteArray>()
        var budget = MAX_MEDIA_BYTES
        var skipped = 0

        val notes = vm.allNotes.value
        files["notes.json"] = json.encodeToString(notesSerializer, notes).toByteArray()

        onProgress("Adding attachments\u2026")
        var attachmentCount = 0
        val attachmentsDir = vm.attachmentsDirectory
        for (n in notes) for (a in n.attachments) {
            val f = File(attachmentsDir, a.id)
            if (!f.exists() || "attachments/${a.id}" in files) continue
            if (f.length() > budget) { skipped++; continue }
            files["attachments/${a.id}"] = f.readBytes()
            budget -= f.length()
            attachmentCount++
        }

        var chatCount = 0; var messageCount = 0; var audioCount = 0
        if (includeChats) {
            onProgress("Reading chats\u2026")
            val chats = try { chatRepo.chatsOnce() } catch (e: Exception) { warnings += "Chats weren't included: couldn't reach the chat server."; emptyList() }
            val tmp = File(context.cacheDir, "backup_tmp").apply { deleteRecursively(); mkdirs() }
            try {
                for ((i, c) in chats.withIndex()) {
                    onProgress("Reading chat ${i + 1} of ${chats.size}\u2026")
                    val msgs = try { chatRepo.allMessages(c.id) } catch (e: Exception) { warnings += "One chat couldn't be read and was left out."; continue }
                    if (msgs.isEmpty()) continue
                    files["chats/${c.id}/messages.json"] =
                        json.encodeToString(ArchivedChat.serializer(), ArchivedChat(c.id, c.otherUid, msgs.map { it.toArchived() })).toByteArray()
                    chatCount++; messageCount += msgs.size
                    // Voice messages and audio files: newest first, as many as fit.
                    for (m in msgs.filter { it.type == "audio" && !it.deleted && it.mediaPath != null }.sortedByDescending { it.createdAt }) {
                        if (m.mediaSize > budget) { skipped++; continue }
                        val f = runCatching { chatRepo.downloadMedia(m, tmp) }.getOrNull()
                        if (f == null) { skipped++; continue }
                        if (f.length() > budget) { f.delete(); skipped++; continue }
                        files["chats/${c.id}/media/${m.id}"] = f.readBytes()
                        budget -= f.length()
                        audioCount++
                        f.delete()
                    }
                }
            } finally {
                tmp.deleteRecursively()
            }
        }
        if (skipped > 0) warnings += "$skipped large file(s) were left out to keep the backup a safe size."

        val manifest = BackupManifest(
            appVersion = runCatching { @Suppress("DEPRECATION") context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "1.0",
            createdAtEpochMs = System.currentTimeMillis(),
            deviceLabel = Build.MODEL.orEmpty(),
            noteCount = notes.size,
            attachmentCount = attachmentCount,
            chatCount = chatCount, messageCount = messageCount, audioCount = audioCount,
        )
        return BackupPayload(manifest, files)
    }

    /** Puts a verified backup back on this phone. Existing newer notes are kept. */
    suspend fun restore(files: Map<String, ByteArray>): RestoreSummary = withContext(Dispatchers.IO) {
        var notesCount = 0; var attachments = 0; var chats = 0; var messages = 0; var audio = 0
        files["notes.json"]?.let { bytes ->
            val list = json.decodeFromString(notesSerializer, bytes.decodeToString())
            vm.mergeRestoredNotes(list)
            notesCount = list.size
        }
        val attachmentsDir = vm.attachmentsDirectory.apply { mkdirs() }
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
                parts.size == 4 && parts[0] == "chats" && parts[2] == "media" -> { archive.saveMedia(parts[1], parts[3], bytes); audio++ }
            }
        }
        RestoreSummary(notesCount, attachments, chats, messages, audio)
    }

    private companion object {
        /** Everything is held in memory while it is zipped and encrypted, so attachments and audio are capped. */
        const val MAX_MEDIA_BYTES = 96L * 1024 * 1024
    }
}
