package app.notes.secret.cwp.drive.api

import app.notes.secret.cwp.drive.util.RetryPolicy
import app.notes.secret.cwp.drive.util.withRetry
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest

/** Folder layout inside the user's Drive. Everything lives under one app-created "Notes App" root. */
enum class DriveFolder(val folderName: String) {
    Backups("Backups"), Attachments("Attachments"), Images("Images"), Videos("Videos"),
    Audio("Audio"), Documents("Documents"), Exports("Exports"), ChatMedia("Chat media"),
}

data class RemoteBackup(val fileId: String, val name: String, val sizeBytes: Long?, val createdAtEpochMs: Long, val formatVersion: Int?)

/**
 * App-level Drive operations with retry/backoff. Only `drive.file` is used, so listing can only ever return
 * files this app created; unrelated user files are invisible and untouchable.
 */
class DriveRepository(
    private val api: DriveApiService,
    private val retry: RetryPolicy = RetryPolicy(),
    private val sleep: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    private val folderCache: FolderIdCache = FolderIdCache.InMemory(),
) {
    private val folderLock = Mutex()

    private suspend fun <T> r(block: suspend () -> T): T = withRetry(retry, sleep) { block() }

    /** Finds or creates "Notes App/" and its subfolders. Safe to call repeatedly; serialized to avoid duplicates. */
    suspend fun ensureFolder(folder: DriveFolder?): String = folderLock.withLock {
        val key = folder?.name ?: ROOT_KEY
        folderCache.get(key)?.let { cached -> if (r { api.exists(cached) }) return cached }
        val parent = if (folder == null) null else ensureFolderLocked(null)
        val id = findOrCreate(folder?.folderName ?: ROOT_NAME, parent, key)
        folderCache.put(key, id)
        id
    }

    private suspend fun ensureFolderLocked(folder: DriveFolder?): String {
        val key = folder?.name ?: ROOT_KEY
        folderCache.get(key)?.let { cached -> if (r { api.exists(cached) }) return cached }
        val id = findOrCreate(ROOT_NAME, null, ROOT_KEY)
        folderCache.put(key, id)
        return id
    }

    private suspend fun findOrCreate(name: String, parentId: String?, role: String): String {
        val q = buildString {
            append("mimeType='${DriveApiService.FOLDER_MIME}' and trashed=false")
            append(" and name='${escape(name)}'")
            append(" and appProperties has { key='$PROP_ROLE' and value='$role' }")
            if (parentId != null) append(" and '$parentId' in parents")
        }
        r { api.list(q, pageSize = 1) }.files.firstOrNull()?.let { return it.id }
        return r { api.createFolder(name, parentId, mapOf(PROP_ROLE to role)) }.id
    }

    // ---- backups --------------------------------------------------------------------------------------------

    /** Uploads an already-encrypted backup and verifies it (size and MD5) before returning. */
    suspend fun uploadBackup(name: String, encrypted: ByteArray, createdAtEpochMs: Long, formatVersion: Int): RemoteBackup {
        val parent = ensureFolder(DriveFolder.Backups)
        val props = mapOf(PROP_KIND to KIND_BACKUP, PROP_CREATED to createdAtEpochMs.toString(), PROP_FORMAT to formatVersion.toString())
        val file = r { api.uploadSmallOrResumable(name, encrypted, parent, props) }
        verify(file, encrypted)
        return file.toBackup()
    }

    suspend fun listBackups(): List<RemoteBackup> {
        val parent = ensureFolder(DriveFolder.Backups)
        return r { api.listAll("'$parent' in parents and trashed=false and appProperties has { key='$PROP_KIND' and value='$KIND_BACKUP' }") }
            .map { it.toBackup() }.sortedByDescending { it.createdAtEpochMs }
    }

    suspend fun downloadBackup(fileId: String): ByteArray = r { api.downloadBytes(fileId) }

    /** Caller must have obtained user confirmation. */
    suspend fun deleteBackup(fileId: String) = r { api.delete(fileId) }

    // ---- attachments ----------------------------------------------------------------------------------------

    suspend fun uploadAttachment(
        folder: DriveFolder, name: String, mimeType: String, file: File, attachmentId: String,
        existingFileId: String? = null, onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): DriveFile {
        val parent = ensureFolder(folder)
        val props = mapOf(PROP_KIND to KIND_ATTACHMENT, PROP_ATTACHMENT_ID to attachmentId)
        return r { api.uploadResumable(name, mimeType, file, parent, props, existingFileId, onProgress) }
    }

    suspend fun downloadAttachment(fileId: String, sink: OutputStream, onProgress: (Long, Long) -> Unit = { _, _ -> }) =
        r { api.download(fileId, sink, onProgress) }

    suspend fun fileExists(fileId: String): Boolean = r { api.exists(fileId) }
    suspend fun shareByLink(fileId: String) = r { api.makePublic(fileId) }
    suspend fun deleteFile(fileId: String) = r { api.delete(fileId) }
    suspend fun storageQuota() = r { api.storageQuota() }

    // ---- helpers --------------------------------------------------------------------------------------------

    private suspend fun DriveApiService.uploadSmallOrResumable(name: String, data: ByteArray, parent: String, props: Map<String, String>): DriveFile =
        if (data.size <= DriveApiService.SIMPLE_UPLOAD_LIMIT) uploadSmall(name, OCTET, data, parent, props)
        else {
            val tmp = File.createTempFile("backup-upload", ".bin").apply { writeBytes(data) }
            try { uploadResumable(name, OCTET, tmp, parent, props) } finally { tmp.delete() }
        }

    private fun verify(file: DriveFile, sent: ByteArray) {
        val sizeOk = file.size == null || file.size == sent.size.toLong()
        val md5 = MessageDigest.getInstance("MD5").digest(sent).joinToString("") { "%02x".format(it) }
        val md5Ok = file.md5Checksum == null || file.md5Checksum.equals(md5, ignoreCase = true)
        if (!sizeOk || !md5Ok) throw app.notes.secret.cwp.drive.DriveException.Api(0, "Upload verification failed. The backup was not saved correctly.")
    }

    private fun DriveFile.toBackup() = RemoteBackup(
        fileId = id, name = name, sizeBytes = size,
        createdAtEpochMs = appProperties[PROP_CREATED]?.toLongOrNull() ?: 0L,
        formatVersion = appProperties[PROP_FORMAT]?.toIntOrNull(),
    )

    private fun escape(s: String) = s.replace("\\", "\\\\").replace("'", "\\'")

    companion object {
        const val ROOT_NAME = "Notes App"
        const val ROOT_KEY = "root"
        const val PROP_ROLE = "notesAppRole"
        const val PROP_KIND = "notesAppKind"
        const val PROP_CREATED = "notesAppCreatedAt"
        const val PROP_FORMAT = "notesAppFormat"
        const val PROP_ATTACHMENT_ID = "notesAppAttachmentId"
        const val KIND_BACKUP = "backup"
        const val KIND_ATTACHMENT = "attachment"
        private const val OCTET = "application/octet-stream"
    }
}

/** Folder IDs are not secret. Persist them (prefs/Room) in the app to skip lookups; the default is in-memory. */
interface FolderIdCache {
    fun get(key: String): String?
    fun put(key: String, id: String)
    class InMemory : FolderIdCache {
        private val map = HashMap<String, String>()
        override fun get(key: String) = map[key]
        override fun put(key: String, id: String) { map[key] = id }
    }
}
